# Unit and integration tests for server pairing, revocation, web security guards, SSE streams, and VLC proxy behavior.
import copy
import html
import importlib.util
import io
import json
import logging
import os
import pathlib
import secrets
import sys
import tempfile
import threading
import time
import types
import unittest
import urllib.parse
from unittest.mock import MagicMock, patch


def _install_flask_test_shim_if_missing():
    """Provide a lightweight stdlib Flask test shim when Flask is absent in minimal CI/build containers."""
    if importlib.util.find_spec("flask") is not None:
        return

    flask_mod = types.ModuleType("flask")

    class _RequestProxy:
        def __init__(self):
            self._current = None

        def _set(self, req):
            self._current = req

        def __getattr__(self, item):
            if self._current is None:
                raise RuntimeError("Working outside of request context")
            return getattr(self._current, item)

        def __setattr__(self, key, value):
            if key == "_current":
                super().__setattr__(key, value)
            elif self._current is None:
                raise RuntimeError("Working outside of request context")
            else:
                setattr(self._current, key, value)

    request_proxy = _RequestProxy()

    class _FakeHeaders(dict):
        def get(self, key, default=None):
            key_l = key.lower()
            for k, v in self.items():
                if k.lower() == key_l:
                    return v
            return default

    class _FakeArgs(dict):
        def __init__(self, pairs=None):
            super().__init__()
            self._lists = {}
            for k, v in (pairs or []):
                self[k] = v
                self._lists.setdefault(k, []).append(v)

        def lists(self):
            return list(self._lists.items())

    class _FakeRequest:
        def __init__(
            self,
            method,
            path,
            headers=None,
            json_data=None,
            remote_addr="127.0.0.1",
            query_string="",
            environ_base=None,
        ):
            self.method = method.upper()
            self.path = path
            self.headers = _FakeHeaders(headers or {})
            self._json_data = json_data
            self._raw_body = json.dumps(json_data) if json_data is not None else ""
            self.remote_addr = remote_addr
            self.environ = dict(environ_base or {})
            host_override = self.headers.get("Host")
            if host_override:
                self.host = host_override
            elif ":" in str(remote_addr) and not str(remote_addr).startswith("["):
                self.host = f"[{remote_addr}]:5000"
            else:
                self.host = f"{remote_addr}:5000"
            self.scheme = (
                "https"
                if (self.environ.get("wsgi.url_scheme", "").lower() == "https" or self.environ.get("LAZYASS_TLS") == "1")
                else "http"
            )
            self.is_secure = self.scheme == "https"
            self.content_length = len(self._raw_body.encode("utf-8")) if self._raw_body else 0
            pairs = urllib.parse.parse_qsl(query_string, keep_blank_values=True) if query_string else []
            self.args = _FakeArgs(pairs)
            self.is_json = json_data is not None

        def get_json(self, silent=False):
            return self._json_data

        def get_data(self, cache=True, as_text=False):
            return self._raw_body if as_text else self._raw_body.encode("utf-8")

    class Response:
        def __init__(self, response=b"", status=200, mimetype="text/html", headers=None):
            self.status_code = status
            self.mimetype = mimetype
            self.headers = _FakeHeaders(headers or {})
            self._closed = False
            if isinstance(response, str):
                self._data = response.encode("utf-8")
                self.response = iter([self._data])
            elif isinstance(response, (bytes, bytearray)):
                self._data = bytes(response)
                self.response = iter([self._data])
            else:
                self._data = None
                self._gen = response
                self.response = self._iter_chunks()

        def _iter_chunks(self):
            for chunk in self._gen:
                yield chunk.encode("utf-8") if isinstance(chunk, str) else chunk

        def get_json(self):
            if self._data is None:
                raw = b"".join(self.response)
            else:
                raw = self._data
            return json.loads(raw.decode("utf-8"))

        def close(self):
            self._closed = True
            gen = getattr(self, "_gen", None)
            if gen is not None and hasattr(gen, "close"):
                gen.close()

    def jsonify(obj):
        return Response(json.dumps(obj), status=200, mimetype="application/json")

    def stream_with_context(gen):
        return gen

    def has_request_context():
        return request_proxy._current is not None

    class _TestClient:
        def __init__(self, app):
            self.app = app

        def open(self, path, method="GET", json=None, data=None, headers=None, environ_base=None, buffered=True):
            remote_addr = (environ_base or {}).get("REMOTE_ADDR", "127.0.0.1")
            clean_path, _, query_string = path.partition("?")
            req = _FakeRequest(
                method=method,
                path=clean_path,
                headers=headers,
                json_data=json,
                remote_addr=remote_addr,
                query_string=query_string,
                environ_base=environ_base,
            )
            if data is not None:
                raw_bytes = data if isinstance(data, (bytes, bytearray)) else str(data).encode("utf-8")
                req._raw_body = raw_bytes.decode("utf-8", errors="replace")
                req.content_length = len(raw_bytes)
            request_proxy._set(req)
            try:
                def _finalize(resp_obj):
                    resp = _normalize_response(resp_obj)
                    for after_hook in self.app._after_request_funcs:
                        resp = after_hook(resp) or resp
                    return resp

                max_len = self.app.config.get("MAX_CONTENT_LENGTH")
                if max_len is not None and req.content_length > max_len:
                    eh_413 = self.app._errorhandlers.get(413)
                    if eh_413 is not None:
                        return _finalize(eh_413(Exception("Payload too large")))
                    return _finalize((json_err("Payload too large"), 413))
                for hook in self.app._before_request_funcs:
                    hook_res = hook()
                    if hook_res is not None:
                        return _finalize(hook_res)
                handler, kwargs = self.app._match_route(clean_path, req.method)
                if handler is None:
                    if self.app._path_exists(clean_path):
                        eh_405 = self.app._errorhandlers.get(405)
                        if eh_405 is not None:
                            return _finalize(eh_405(Exception("Method not allowed")))
                        return _finalize(Response(json_err("Method not allowed"), status=405, mimetype="application/json"))
                    eh_404 = self.app._errorhandlers.get(404)
                    if eh_404 is not None:
                        return _finalize(eh_404(Exception("Not found")))
                    return _finalize(Response(json_err("Not found"), status=404, mimetype="application/json"))
                result = handler(**kwargs)
                return _finalize(result)
            finally:
                request_proxy._set(None)

        def get(self, path, **kwargs):
            return self.open(path, method="GET", **kwargs)

        def post(self, path, **kwargs):
            return self.open(path, method="POST", **kwargs)

        def delete(self, path, **kwargs):
            return self.open(path, method="DELETE", **kwargs)

    def json_err(msg):
        return json.dumps({"error": msg})

    def _normalize_response(result):
        if isinstance(result, tuple):
            resp_obj = result[0]
            status = result[1]
            if isinstance(resp_obj, Response):
                resp_obj.status_code = status
                return resp_obj
            if isinstance(resp_obj, dict):
                return Response(json.dumps(resp_obj), status=status, mimetype="application/json")
            return Response(str(resp_obj), status=status)
        if isinstance(result, Response):
            return result
        if isinstance(result, dict):
            return Response(json.dumps(result), status=200, mimetype="application/json")
        return Response(str(result), status=200)

    class Flask:
        def __init__(self, import_name, static_folder="static", static_url_path="/static"):
            self.import_name = import_name
            self.static_folder = static_folder
            self.config = {}
            self._before_request_funcs = []
            self._after_request_funcs = []
            self._routes = []
            self._errorhandlers = {}
            if static_folder is not None:
                prefix = (static_url_path or "/static").rstrip("/") or "/static"

                def _default_static_404(filename=""):
                    return Response("Not found", status=404, mimetype="text/plain")

                self._routes.append((f"{prefix}/<path:filename>", {"GET"}, _default_static_404))

        def before_request(self, fn):
            self._before_request_funcs.append(fn)
            return fn

        def after_request(self, fn):
            self._after_request_funcs.append(fn)
            return fn

        def errorhandler(self, code):
            def decorator(fn):
                self._errorhandlers[code] = fn
                return fn

            return decorator

        def route(self, rule, methods=None):
            method_set = {m.upper() for m in (methods or ["GET"])}

            def decorator(fn):
                self._routes.append((rule, method_set, fn))
                return fn

            return decorator

        def _path_exists(self, path):
            for rule, _method_set, _fn in self._routes:
                if rule == path:
                    return True
                if "<path:" in rule:
                    prefix, _, rest = rule.partition("<path:")
                    _param_name, _, suffix = rest.partition(">")
                    if path.startswith(prefix) and path.endswith(suffix):
                        return True
            return False

        def _match_route(self, path, method):
            for rule, method_set, fn in self._routes:
                if method not in method_set:
                    continue
                if rule == path:
                    return fn, {}
                if "<path:" in rule:
                    prefix, _, rest = rule.partition("<path:")
                    param_name, _, suffix = rest.partition(">")
                    if path.startswith(prefix) and path.endswith(suffix):
                        captured = path[len(prefix): len(path) - len(suffix) if suffix else None]
                        return fn, {param_name: captured}
            return None, {}

        def test_client(self):
            return _TestClient(self)

    flask_mod.Flask = Flask
    flask_mod.Response = Response
    flask_mod.jsonify = jsonify
    flask_mod.request = request_proxy
    flask_mod.has_request_context = has_request_context
    flask_mod.stream_with_context = stream_with_context
    sys.modules["flask"] = flask_mod


_install_flask_test_shim_if_missing()

import lazy_assistant_server  # noqa: E402
from server import autostart as server_autostart  # noqa: E402
from server import tray as server_tray  # noqa: E402
from server import vlc as server_vlc  # noqa: E402
from server import vlc_end_action as server_vlc_end_action  # noqa: E402
from server import vlc_media as server_vlc_media  # noqa: E402
from server.config import (  # noqa: E402
    API_VERSION,
    CERT_FILE,
    KEY_FILE,
    SERVER_VERSION,
    USER_DATA_DIR,
    _web_event_subscribers,
    _web_subscribers_lock,
    config_store,
    get_user_data_dir,
    runtime_state,
)
from server.network import TlsCertManager  # noqa: E402


class _FakeHttpResponse:
    def __init__(self, status=200, body_dict=None):
        self.status = status
        payload = json.dumps(body_dict if body_dict is not None else {"state": "playing"}).encode("utf-8")
        self._buf = io.BytesIO(payload)

    def read(self):
        return self._buf.read()


class _AutoSigningClient:
    """Signs authenticated mobile test client requests using HMAC-SHA256 + timestamp + nonce."""

    def __init__(self, inner):
        self._inner = inner

    def _with_hmac(self, method, path, kwargs):
        from server.auth import canonical_query_string, compute_request_hmac

        headers = dict(kwargs.get("headers") or {})
        auth_val = headers.get("Authorization") or headers.get("authorization") or ""
        custom_tok = headers.get("X-LazyAssistant-Token") or headers.get("X-LazyAss-Token") or ""
        token = auth_val[7:].strip() if auth_val.startswith("Bearer ") else custom_tok.strip()

        has_sig = any(k.lower() in ("x-lazyassistant-signature", "x-lazyass-signature") for k in headers)
        if token and not has_sig:
            clean_path, _, query_str = str(path).partition("?")
            args_pairs = urllib.parse.parse_qsl(query_str, keep_blank_values=True) if query_str else []
            args_map = {}
            class _Q:
                def __init__(self, p):
                    self._p = p
                def lists(self):
                    grouped = {}
                    for k, v in self._p:
                        grouped.setdefault(k, []).append(v)
                    return list(grouped.items())
            cq = canonical_query_string(_Q(args_pairs)) if args_pairs else ""
            canon_path = f"{clean_path}?{cq}" if cq else clean_path
            ts = str(int(time.time() * 1000))
            nonce = secrets.token_hex(12)
            body_json = kwargs.get("json")
            body_str = json.dumps(body_json) if body_json is not None else ""
            sig = compute_request_hmac(token, ts, nonce, method.upper(), canon_path, body_str)
            headers["X-LazyAssistant-Timestamp"] = ts
            headers["X-LazyAssistant-Nonce"] = nonce
            headers["X-LazyAssistant-Signature"] = sig
            new_kwargs = dict(kwargs)
            new_kwargs["headers"] = headers
            return new_kwargs
        return kwargs

    def get(self, path, **kwargs):
        return self._inner.get(path, **self._with_hmac("GET", path, kwargs))

    def post(self, path, **kwargs):
        return self._inner.post(path, **self._with_hmac("POST", path, kwargs))

    def delete(self, path, **kwargs):
        return self._inner.delete(path, **self._with_hmac("DELETE", path, kwargs))

    def open(self, path, method="GET", **kwargs):
        return self._inner.open(path, method=method, **self._with_hmac(method, path, kwargs))


class ServerIntegrationTests(unittest.TestCase):
    def setUp(self):
        self._tmpdir = tempfile.TemporaryDirectory()
        self._orig_clients_file = config_store.clients_file
        self._orig_settings_file = config_store.settings_file
        self._orig_clients_cache = config_store._clients_cache
        self._orig_clients_mtime = config_store._clients_mtime
        self._orig_settings_cache = config_store._settings_cache
        self._orig_settings_mtime = config_store._settings_mtime

        with runtime_state._lock:
            self._orig_auth_token = runtime_state.auth_token
            self._orig_admin_pin = runtime_state.admin_pin
            self._orig_vlc_port = runtime_state.vlc_port
            self._orig_vlc_password = runtime_state.vlc_password
            self._orig_active_clients = copy.deepcopy(runtime_state.active_clients)
            self._orig_active_sse_clients = copy.deepcopy(runtime_state.active_sse_clients)
            self._orig_device_generations = copy.deepcopy(runtime_state.device_generations)
            self._orig_qr_cache = copy.deepcopy(runtime_state.qr_cache)

            runtime_state.auth_token = "test_master_token_123456"
            runtime_state.admin_pin = "A7K9M2"
            runtime_state.vlc_port = 8080
            runtime_state.vlc_password = ""
            runtime_state.active_clients = {}
            runtime_state.active_sse_clients = {}
            runtime_state.device_generations = {}
            runtime_state.qr_cache = {"key": None, "ts": 0}

        with server_vlc._vlc_runtime_lock:
            self._orig_vlc_runtime_state = copy.deepcopy(server_vlc._vlc_runtime_state)
            server_vlc._vlc_runtime_state.clear()

        config_store.clients_file = os.path.join(self._tmpdir.name, "clients.json")
        config_store.settings_file = os.path.join(self._tmpdir.name, "settings.json")
        config_store._clients_cache = None
        config_store._clients_mtime = None
        config_store._settings_cache = None
        config_store._settings_mtime = None

        config_store.save_clients({"admin_pin": "A7K9M2", "devices": {}, "revoked_devices": {}})
        config_store.save_settings(
            {
                "selected_adapter_ip": "",
                "vlc_skipped": False,
                "vlc_port": 8080,
                "vlc_password": "",
                "master_token": "test_master_token_123456",
            }
        )

        from server import updates as server_updates
        from server.auth import reset_security_state_for_tests

        reset_security_state_for_tests()
        server_vlc.reset_watch_history_caches_for_tests()
        with server_updates.update_checker._lock:
            server_updates.update_checker._status = "unconfigured"
            server_updates.update_checker._last_checked_at = None
            server_updates.update_checker._available_update = None
            server_updates.update_checker._error = None
            server_updates.update_checker._install_status = "idle"
            server_updates.update_checker._install_error = None
        self._orig_tls_serving = runtime_state.is_tls_serving()
        runtime_state.set_tls_serving(False)

        self.raw_client = lazy_assistant_server.app.test_client()
        self.client = _AutoSigningClient(self.raw_client)

    def tearDown(self):
        from server.auth import flush_client_persist_executor, reset_security_state_for_tests

        flush_client_persist_executor(timeout=1.0)
        reset_security_state_for_tests()
        server_vlc.reset_watch_history_caches_for_tests()
        runtime_state.set_tls_serving(getattr(self, "_orig_tls_serving", False))
        with server_vlc_end_action._vlc_end_action_lock:
            server_vlc_end_action._vlc_end_countdown_gen += 1
            server_vlc_end_action._vlc_end_action_state.update(
                {
                    "armed": False,
                    "action": None,
                    "mode": None,
                    "grace_seconds": 30,
                    "countdown_remaining": None,
                    "warning": "",
                    "armed_by": None,
                    "vlc_port": None,
                    "vlc_pass": "",
                    "target_media_key": None,
                    "saw_active_playback": False,
                }
            )
        config_store.clients_file = self._orig_clients_file
        config_store.settings_file = self._orig_settings_file
        config_store._clients_cache = self._orig_clients_cache
        config_store._clients_mtime = self._orig_clients_mtime
        config_store._settings_cache = self._orig_settings_cache
        config_store._settings_mtime = self._orig_settings_mtime

        with runtime_state._lock:
            runtime_state.auth_token = self._orig_auth_token
            runtime_state.admin_pin = self._orig_admin_pin
            runtime_state.vlc_port = self._orig_vlc_port
            runtime_state.vlc_password = self._orig_vlc_password
            runtime_state.active_clients = self._orig_active_clients
            runtime_state.active_sse_clients = self._orig_active_sse_clients
            runtime_state.device_generations = self._orig_device_generations
            runtime_state.qr_cache = self._orig_qr_cache

        with server_vlc._vlc_runtime_lock:
            server_vlc._vlc_runtime_state.clear()
            server_vlc._vlc_runtime_state.update(self._orig_vlc_runtime_state)

        self._tmpdir.cleanup()

    def test_pair_admin_and_guest_and_revoke_admin_device(self):
        # 1. Pair Admin device with admin_pin
        admin_pair_resp = self.client.post(
            "/pair",
            json={
                "pin": "A7K9M2",
                "device_id": "admin-dev-1",
                "device_name": "Pixel Admin",
                "role": "admin",
            },
            environ_base={"REMOTE_ADDR": "192.168.1.20"},
        )
        self.assertEqual(admin_pair_resp.status_code, 200)
        admin_payload = admin_pair_resp.get_json()
        self.assertEqual(admin_payload["role"], "admin")
        admin_token = admin_payload["token"]
        self.assertTrue(admin_token)

        # 2. Unauthenticated PIN "0000" / role "guest" is rejected; valid Guest QR signature pairs Guest
        denied_guest_resp = self.client.post(
            "/pair",
            json={
                "pin": "0000",
                "device_id": "guest-dev-unauth",
                "device_name": "Unauthorized Guest",
                "role": "guest",
            },
            environ_base={"REMOTE_ADDR": "192.168.1.21"},
        )
        self.assertEqual(denied_guest_resp.status_code, 401)

        web_state = self.client.get("/api/web/state", environ_base={"REMOTE_ADDR": "127.0.0.1"}).get_json()
        guest_qr = json.loads(web_state["guest_qr"])
        guest_pair_resp = self.client.post(
            "/pair",
            json={
                "pin": "",
                "device_id": "guest-dev-1",
                "device_name": "Pixel Guest",
                "role": "guest",
                "host": guest_qr["host"],
                "port": guest_qr["port"],
                "ts": guest_qr["ts"],
                "sig": guest_qr["sig"],
                "cert_fp": guest_qr.get("cert_fp", ""),
            },
            environ_base={"REMOTE_ADDR": "192.168.1.21"},
        )
        self.assertEqual(guest_pair_resp.status_code, 200)
        guest_payload = guest_pair_resp.get_json()
        self.assertEqual(guest_payload["role"], "guest")
        guest_token = guest_payload["token"]
        self.assertTrue(guest_token)

        # 3. Verify /clients lists both admin and guest
        list_resp = self.client.get(
            "/clients",
            headers={
                "Authorization": f"Bearer {admin_token}",
                "X-LazyAssistant-Device-Id": "admin-dev-1",
            },
            environ_base={"REMOTE_ADDR": "192.168.1.20"},
        )
        self.assertEqual(list_resp.status_code, 200)
        list_json = list_resp.get_json()
        roles_by_id = {c["device_id"]: c["role"] for c in list_json["clients"]}
        self.assertEqual(roles_by_id.get("admin-dev-1"), "admin")
        self.assertEqual(roles_by_id.get("guest-dev-1"), "guest")

        # 4. Revoke Admin device from web dashboard (localhost + CSRF token)
        revoke_resp = self.client.post(
            "/api/web/clients/revoke",
            json={"device_id": "admin-dev-1"},
            headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(revoke_resp.status_code, 200)
        self.assertEqual(revoke_resp.get_json()["status"], "revoked")
        self.assertEqual(revoke_resp.get_json()["device_id"], "admin-dev-1")

        # Verify persisted storage & generation bump
        cdata = config_store.load_clients()
        self.assertNotIn("admin-dev-1", cdata["devices"])
        self.assertIn("admin-dev-1", cdata["revoked_devices"])
        self.assertIn("guest-dev-1", cdata["devices"])
        self.assertGreaterEqual(runtime_state.get_device_generation("admin-dev-1"), 1)

        # 5. Revoked admin token is immediately rejected with 401 + revoked=True
        denied_resp = self.client.get(
            "/status",
            headers={
                "Authorization": f"Bearer {admin_token}",
                "X-LazyAssistant-Device-Id": "admin-dev-1",
            },
            environ_base={"REMOTE_ADDR": "192.168.1.20"},
        )
        self.assertEqual(denied_resp.status_code, 401)
        self.assertTrue(denied_resp.get_json().get("revoked"))

        # 6. Guest device remains authorized
        guest_status = self.client.get(
            "/status",
            headers={
                "Authorization": f"Bearer {guest_token}",
                "X-LazyAssistant-Device-Id": "guest-dev-1",
            },
            environ_base={"REMOTE_ADDR": "192.168.1.21"},
        )
        self.assertEqual(guest_status.status_code, 200)

    def test_execute_vlc_subtitle_scale_reuses_single_http_connection(self):
        mock_conn = MagicMock()
        mock_conn.getresponse.side_effect = [
            _FakeHttpResponse(200, {"state": "playing", "title": "Sample"}),
            _FakeHttpResponse(200, {"state": "playing", "title": "Sample"}),
            _FakeHttpResponse(200, {"state": "playing", "title": "Sample"}),
            _FakeHttpResponse(200, {"state": "playing", "title": "Sample"}),
        ]

        with patch("server.vlc_state.http.client.HTTPConnection", return_value=mock_conn) as mock_http_cls, \
             patch("server.vlc_state.time.sleep") as mock_sleep:
            data, code = server_vlc._execute_vlc_subtitle_scale(130, 8080, "vlcpass")

        self.assertEqual(code, 200)
        self.assertEqual(data["sub_text_scale"], 130)
        # Single persistent HTTPConnection for reset + 3 steps
        mock_http_cls.assert_called_once_with("127.0.0.1", 8080, timeout=3.5)
        self.assertEqual(mock_conn.request.call_count, 4)

        requested_paths = [call.args[1] for call in mock_conn.request.call_args_list]
        self.assertIn("val=subtitle-text-scale-normal", requested_paths[0])
        for step_path in requested_paths[1:]:
            self.assertIn("val=subtitle-text-scale-up", step_path)

        mock_conn.close.assert_called_once()
        self.assertEqual(mock_sleep.call_count, 3)

    def test_web_security_guards_and_sse_events(self):
        # Non-localhost blocked on both /api/web/state and /api/web/events
        remote_state = self.client.get("/api/web/state", environ_base={"REMOTE_ADDR": "192.168.1.50"})
        self.assertEqual(remote_state.status_code, 403)

        remote_events = self.client.get("/api/web/events", environ_base={"REMOTE_ADDR": "192.168.1.50"})
        self.assertEqual(remote_events.status_code, 403)

        # POST from localhost without CSRF token or invalid CSRF token -> 403
        no_csrf = self.client.post("/api/web/pin/randomize", environ_base={"REMOTE_ADDR": "127.0.0.1"})
        self.assertEqual(no_csrf.status_code, 403)

        bad_csrf = self.client.post(
            "/api/web/pin/randomize",
            headers={"X-CSRF-Token": "wrong-token"},
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(bad_csrf.status_code, 403)

        # Valid CSRF token succeeds
        ok_csrf = self.client.post(
            "/api/web/pin/randomize",
            headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(ok_csrf.status_code, 200)
        new_pin = ok_csrf.get_json()["pin"]
        self.assertEqual(len(new_pin), 6)
        self.assertTrue(new_pin.isalnum() and new_pin == new_pin.upper())

        # Localhost SSE stream emits initial connected event and cleans up subscriber on close
        with _web_subscribers_lock:
            before_count = len(_web_event_subscribers)

        sse_resp = self.client.get(
            "/api/web/events",
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
            buffered=False,
        )
        self.assertEqual(sse_resp.status_code, 200)
        self.assertEqual(sse_resp.mimetype, "text/event-stream")
        first_chunk = next(sse_resp.response).decode("utf-8")
        self.assertTrue(first_chunk.startswith("data: "))
        first_json = json.loads(first_chunk[len("data: "):].strip())
        self.assertEqual(first_json["event"], "connected")
        sse_resp.close()

        with _web_subscribers_lock:
            after_count = len(_web_event_subscribers)
        self.assertEqual(after_count, before_count)

    def test_vlc_stream_signature_detects_case_insensitive_stream_selection_changes(self):
        before = {
            "information": {
                "category": {
                    "Stream 2": {"Type": "Subtitle", "Language": "English"}
                }
            }
        }
        after = {
            "information": {
                "category": {
                    "Stream 2": {"Type": "Subtitle", "Language": "English", "Selected": "Yes"}
                }
            }
        }
        self.assertNotEqual(
            server_vlc._vlc_stream_signature(before),
            server_vlc._vlc_stream_signature(after),
        )

    def test_get_clients_snapshot_updates_on_save(self):
        snap1 = config_store.get_clients_snapshot()
        self.assertEqual(snap1["devices"], {})

        updated = copy.deepcopy(snap1)
        updated["devices"]["dev-snap-1"] = {"token": "tok-1", "role": "admin", "name": "SnapPhone"}
        config_store.save_clients(updated)

        snap2 = config_store.get_clients_snapshot()
        self.assertIn("dev-snap-1", snap2["devices"])

    def test_fetch_vlc_http_reuses_pooled_connection_and_recovers_stale(self):
        with server_vlc._VLC_POOL_LOCK:
            server_vlc._VLC_CONN_POOLS.clear()

        conn1 = MagicMock()
        resp1 = _FakeHttpResponse(200, {"state": "playing"})
        resp1.will_close = False
        resp2 = _FakeHttpResponse(200, {"state": "paused"})
        resp2.will_close = False
        conn1.getresponse.side_effect = [resp1, resp2]

        with patch("server.vlc_state.http.client.HTTPConnection", return_value=conn1) as mock_http_cls:
            d1, c1 = server_vlc._fetch_vlc_http("status.json", vlc_port=18080, vlc_pass="")
            d2, c2 = server_vlc._fetch_vlc_http("status.json", vlc_port=18080, vlc_pass="")

        self.assertEqual((c1, d1["state"]), (200, "playing"))
        self.assertEqual((c2, d2["state"]), (200, "paused"))
        mock_http_cls.assert_called_once_with("127.0.0.1", 18080, timeout=3.5)
        self.assertEqual(conn1.request.call_count, 2)
        conn1.close.assert_not_called()

        # Simulate stale pooled socket failing on request -> transparent reconnect
        conn1.request.side_effect = OSError("broken pipe")
        conn_fresh = MagicMock()
        resp3 = _FakeHttpResponse(200, {"state": "stopped"})
        resp3.will_close = True
        conn_fresh.getresponse.return_value = resp3

        with patch("server.vlc_state.http.client.HTTPConnection", return_value=conn_fresh):
            d3, c3 = server_vlc._fetch_vlc_http("status.json", vlc_port=18080, vlc_pass="")

        self.assertEqual((c3, d3["state"]), (200, "stopped"))
        conn1.close.assert_called_once()
        conn_fresh.close.assert_called_once()

    def test_get_user_data_dir_resolves_os_standards_and_overrides(self):
        win_dir = get_user_data_dir(
            os_name="Windows",
            env={"LOCALAPPDATA": "/fake/localappdata"},
        )
        self.assertEqual(win_dir, os.path.join("/fake/localappdata", "LazyAssistant"))

        mac_dir = get_user_data_dir(os_name="Darwin", env={})
        self.assertTrue(
            mac_dir.endswith(os.path.join("Library", "Application Support", "LazyAssistant")),
            f"Unexpected macOS path: {mac_dir}",
        )

        linux_dir = get_user_data_dir(
            os_name="Linux",
            env={"XDG_DATA_HOME": "/fake/xdg_data"},
        )
        self.assertEqual(linux_dir, os.path.join("/fake/xdg_data", "lazy-assistant"))

        env_override = get_user_data_dir(
            os_name="Linux",
            env={"LAZY_ASSISTANT_DATA_DIR": "/custom/lazy_data", "XDG_DATA_HOME": "/ignored"},
        )
        self.assertEqual(env_override, os.path.abspath("/custom/lazy_data"))

    def test_tls_cert_manager_resolves_default_paths_in_user_data_dir(self):
        cert_path, key_path = TlsCertManager._resolve_paths("cert.pem", "key.pem")
        self.assertEqual(cert_path, CERT_FILE)
        self.assertEqual(key_path, KEY_FILE)
        self.assertEqual(os.path.dirname(cert_path), USER_DATA_DIR)

        custom_cert, custom_key = TlsCertManager._resolve_paths("/tmp/custom_c.pem", "/tmp/custom_k.pem")
        self.assertEqual((custom_cert, custom_key), ("/tmp/custom_c.pem", "/tmp/custom_k.pem"))

    def test_autoconfig_enables_one_instance_by_default(self):
        vlcrc_path = os.path.join(self._tmpdir.name, "vlcrc")
        with open(vlcrc_path, "w", encoding="utf-8") as f:
            f.write("[core]\n#extraintf=\n#one-instance=0\n[lua]\n#http-password=\n#http-port=8080\n")

        with patch("server.vlc_desktop.get_vlcrc_path", return_value=vlcrc_path), patch(
            "server.vlc_desktop.is_vlc_process_running", return_value=False
        ):
            pwd, port, written_path, running = server_vlc.autoconfig_vlc_lua_http(
                custom_password="vlcpass123", port=8085
            )

        self.assertEqual((pwd, port, written_path, running), ("vlcpass123", 8085, vlcrc_path, False))
        with open(vlcrc_path, "r", encoding="utf-8") as f:
            content = f.read()
        self.assertIn("extraintf=http\n", content)
        self.assertIn("http-password=vlcpass123\n", content)
        self.assertIn("http-port=8085\n", content)
        self.assertIn("one-instance=1\n", content)
        self.assertIn("one-instance-when-started-from-file=1\n", content)

    def test_vlc_status_reports_multiple_instances_and_orphaned_http_warning(self):
        server_vlc._VLC_INSTANCE_CACHE.clear()
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "vlc-diag-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }

        with patch("server.vlc_desktop._count_vlc_processes_and_owner", return_value=(2, 4321)):
            with patch(
                "server.vlc._fetch_vlc_http",
                return_value=({"state": "playing", "time": 10, "length": 100, "volume": 256}, 200),
            ):
                resp_ok = self.client.get("/vlc/status", headers=auth_headers, environ_base={"REMOTE_ADDR": "192.168.1.30"})
                self.assertEqual(resp_ok.status_code, 200)
                ok_json = resp_ok.get_json()
                self.assertEqual(ok_json["vlc_instance_count"], 2)
                self.assertEqual(ok_json["vlc_port"], 8080)
                self.assertIn("2 VLC windows detected", ok_json["vlc_instance_warning"])
                self.assertIn("PID 4321", ok_json["vlc_instance_warning"])

            with patch(
                "server.vlc._fetch_vlc_http",
                return_value=({"error": "Cannot reach VLC at 127.0.0.1:8080"}, 502),
            ):
                resp_down = self.client.get(
                    "/vlc/status", headers=auth_headers, environ_base={"REMOTE_ADDR": "192.168.1.30"}
                )
                self.assertEqual(resp_down.status_code, 502)
                down_json = resp_down.get_json()
                self.assertEqual(down_json["vlc_instance_count"], 2)
                self.assertIn("none is listening on HTTP port 8080", down_json["vlc_instance_warning"])
                self.assertEqual(down_json["error"], down_json["vlc_instance_warning"])

    def test_autostart_linux_macos_and_windows_registry(self):
        with tempfile.TemporaryDirectory() as home_dir:
            xdg_dir = os.path.join(home_dir, ".config")

            # Linux XDG .desktop enable & disable
            res_on = server_autostart.set_autostart_enabled(
                True, os_name="linux", home_dir=home_dir, xdg_config_home=xdg_dir, notify=False
            )
            self.assertTrue(res_on["supported"])
            self.assertTrue(res_on["enabled"])
            self.assertTrue(os.path.isfile(res_on["path"]))
            with open(res_on["path"], "r", encoding="utf-8") as f:
                desktop_txt = f.read()
            self.assertIn("--no-browser", desktop_txt)
            self.assertIn("Terminal=false", desktop_txt)

            res_off = server_autostart.set_autostart_enabled(
                False, os_name="linux", home_dir=home_dir, xdg_config_home=xdg_dir, notify=False
            )
            self.assertFalse(res_off["enabled"])
            self.assertFalse(os.path.exists(res_on["path"]))

            # macOS LaunchAgent .plist enable & disable
            mac_on = server_autostart.set_autostart_enabled(
                True, os_name="darwin", home_dir=home_dir, notify=False
            )
            self.assertTrue(mac_on["enabled"])
            self.assertTrue(os.path.isfile(mac_on["path"]))
            with open(mac_on["path"], "r", encoding="utf-8") as f:
                plist_txt = f.read()
            self.assertIn("<key>RunAtLoad</key>", plist_txt)
            self.assertIn("--no-browser", plist_txt)

            mac_off = server_autostart.set_autostart_enabled(
                False, os_name="darwin", home_dir=home_dir, notify=False
            )
            self.assertFalse(mac_off["enabled"])
            self.assertFalse(os.path.exists(mac_on["path"]))

            # Mocked Windows Registry HKCU Run key enable & disable
            reg_store = {}

            class _FakeReg:
                HKEY_CURRENT_USER = "HKCU"
                KEY_READ = 1
                KEY_SET_VALUE = 2
                REG_SZ = 1
                REG_BINARY = 3

                @staticmethod
                def OpenKey(_root, subkey, _res=0, _access=0):
                    return subkey

                @staticmethod
                def CreateKeyEx(_root, subkey, _res=0, _access=0):
                    return subkey

                @staticmethod
                def QueryValueEx(subkey, name):
                    key = (subkey, name)
                    if key not in reg_store:
                        raise FileNotFoundError(name)
                    return reg_store[key], 1

                @staticmethod
                def SetValueEx(subkey, name, _res, _typ, value):
                    reg_store[(subkey, name)] = value

                @staticmethod
                def DeleteValue(subkey, name):
                    key = (subkey, name)
                    if key not in reg_store:
                        raise FileNotFoundError(name)
                    del reg_store[key]

                @staticmethod
                def CloseKey(_key):
                    pass

            win_on = server_autostart.set_autostart_enabled(
                True, os_name="windows", winreg_module=_FakeReg, notify=False
            )
            self.assertTrue(win_on["enabled"])
            stored = reg_store[(server_autostart.AUTOSTART_REG_PATH, server_autostart.AUTOSTART_REG_VALUE)]
            self.assertIn("--no-browser", stored)
            self.assertTrue(stored.startswith('"'))

            # Simulate Windows Task Manager disabling startup via StartupApproved binary flag (0x03)
            reg_store[(server_autostart.AUTOSTART_APPROVED_REG_PATH, server_autostart.AUTOSTART_REG_VALUE)] = (
                b"\x03" + b"\x00" * 11
            )
            blocked_status = server_autostart.get_autostart_status(os_name="windows", winreg_module=_FakeReg)
            self.assertFalse(blocked_status["enabled"])
            self.assertIn("Startup Settings", blocked_status["diagnostic"])

            # Re-enabling via app must restore StartupApproved back to enabled (0x02)
            restored = server_autostart.set_autostart_enabled(
                True, os_name="windows", winreg_module=_FakeReg, notify=False
            )
            self.assertTrue(restored["enabled"])
            self.assertEqual(
                reg_store[(server_autostart.AUTOSTART_APPROVED_REG_PATH, server_autostart.AUTOSTART_REG_VALUE)][0],
                0x02,
            )

            # Stale path to missing .exe must report disabled + diagnostic instead of false positive
            reg_store[(server_autostart.AUTOSTART_REG_PATH, server_autostart.AUTOSTART_REG_VALUE)] = (
                '"C:\\nonexistent_dir_12345\\LazyAssistantServer.exe" --no-browser'
            )
            stale_status = server_autostart.get_autostart_status(os_name="windows", winreg_module=_FakeReg)
            self.assertFalse(stale_status["enabled"])
            self.assertIn("missing file", stale_status["diagnostic"])

            win_off = server_autostart.set_autostart_enabled(
                False, os_name="windows", winreg_module=_FakeReg, notify=False
            )
            self.assertFalse(win_off["enabled"])
            self.assertEqual(reg_store, {})

    def test_tray_should_run_respects_no_tray_and_headless_linux(self):
        no_tray_args = types.SimpleNamespace(no_tray=True)
        tray_args = types.SimpleNamespace(no_tray=False)

        self.assertFalse(server_tray.should_run_tray(args=no_tray_args, os_name="windows", env={}))
        self.assertFalse(server_tray.should_run_tray(args=tray_args, os_name="linux", env={}))
        with patch("server.tray.is_tray_dependencies_available", return_value=True):
            self.assertTrue(server_tray.should_run_tray(args=tray_args, os_name="linux", env={"DISPLAY": ":0"}))
            self.assertTrue(server_tray.should_run_tray(args=tray_args, os_name="windows", env={}))

    def test_tray_missing_windows_submodules_and_setup_visibility(self):
        def _partial_find_spec(name):
            # Simulate a broken PyInstaller bundle where top-level packages exist,
            # but dynamic Windows backend and ICO encoder were omitted.
            return name in {"pystray", "PIL", "PIL.Image", "PIL.ImageDraw"}

        with patch("server.tray._safe_find_spec", side_effect=_partial_find_spec):
            missing = server_tray.get_missing_tray_dependencies(os_name="windows")
            self.assertIn("pystray._win32", missing)
            self.assertIn("pystray._util.win32", missing)
            self.assertIn("PIL.IcoImagePlugin", missing)
            self.assertFalse(server_tray.is_tray_dependencies_available(os_name="windows"))

        with patch("server.tray._safe_find_spec", return_value=True):
            self.assertEqual(server_tray.get_missing_tray_dependencies(os_name="windows"), [])
            self.assertTrue(server_tray.is_tray_dependencies_available(os_name="windows"))

        # Verify TrayController.run wires setup callback and sets icon.visible = True
        created_icons = []

        class _FakeIcon:
            def __init__(self, name, image, title, menu=None):
                self.name = name
                self.image = image
                self.title = title
                self.menu = menu
                self.visible = False
                self.setup_called = False
                created_icons.append(self)

            def run(self, setup=None):
                self.setup_called = setup is not None
                if setup is not None:
                    setup(self)

        import inspect

        def _strict_menu_item(text, action, checked=None, enabled=True, visible=True, default=False):
            if callable(text) and len(inspect.signature(text).parameters) not in (0, 1):
                raise ValueError(text)
            if callable(action) and len(inspect.signature(action).parameters) not in (0, 1, 2):
                raise ValueError(action)
            for prop in (checked, enabled, visible):
                if callable(prop) and len(inspect.signature(prop).parameters) not in (0, 1):
                    raise ValueError(prop)
            return (text, action, default)

        fake_pystray = types.SimpleNamespace(
            Icon=_FakeIcon,
            Menu=type("FakeMenu", (), {"SEPARATOR": object(), "__init__": lambda self, *a: None}),
            MenuItem=_strict_menu_item,
        )
        with patch.dict("sys.modules", {"pystray": fake_pystray}), patch(
            "server.tray.create_tray_icon_image", return_value=object()
        ), patch("server.tray._preload_tray_freeze_hints"):
            ctrl = server_tray.TrayController(server_port=5000)
            ctrl.run()

        self.assertEqual(len(created_icons), 1)
        self.assertTrue(created_icons[0].setup_called)
        self.assertTrue(created_icons[0].visible)

        # Verify start_tray_or_serve logs actionable PyInstaller flag hint if deps are missing
        served = []
        with patch("server.tray.should_run_tray", return_value=False), patch(
            "server.tray.get_missing_tray_dependencies", return_value=["pystray._win32", "PIL.IcoImagePlugin"]
        ), patch.object(server_tray.logger, "warning") as mock_warn:
            server_tray.start_tray_or_serve(lambda: served.append(True), 5000)
        self.assertEqual(served, [True])
        self.assertTrue(any("--collect-submodules pystray" in str(c) for c in mock_warn.call_args_list))

    def test_web_state_and_autostart_toggle_endpoint(self):
        state_resp = self.client.get("/api/web/state", environ_base={"REMOTE_ADDR": "127.0.0.1"})
        self.assertEqual(state_resp.status_code, 200)
        state_json = state_resp.get_json()
        self.assertIn("autostart", state_json)
        self.assertIn("vlc_end_action", state_json)

        with patch(
            "server.autostart.set_autostart_enabled",
            return_value={"enabled": True, "supported": True, "platform": "windows", "path": "HKCU", "command": "cmd"},
        ) as mock_set:
            post_resp = self.client.post(
                "/api/web/autostart",
                json={"enabled": True},
                headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
                environ_base={"REMOTE_ADDR": "127.0.0.1"},
            )
            self.assertEqual(post_resp.status_code, 200)
            mock_set.assert_called_once_with(True)
            self.assertTrue(post_resp.get_json()["autostart"]["enabled"])

    def test_vlc_end_action_modes_repeat_warning_and_triggers(self):
        # 1. after_track warns when Repeat One is on and triggers + pauses on track change
        track_one = {
            "state": "playing",
            "length": 120,
            "repeat": True,
            "loop": False,
            "information": {"category": {"meta": {"title": "Episode 1", "filename": "ep1.mkv"}}},
        }
        snap = server_vlc.arm_vlc_end_action(
            action="sleep",
            mode="after_track",
            vlc_port=8080,
            vlc_pass="",
            grace_seconds=30,
            current_data=track_one,
            start_watcher=False,
        )
        self.assertTrue(snap["armed"])
        self.assertEqual(snap["action"], "sleep")
        self.assertEqual(snap["mode"], "after_track")
        self.assertIn("Repeat One", snap["warning"])

        # Same track continuing playback must NOT trigger
        self.assertFalse(server_vlc._evaluate_vlc_end_action(8080, "", track_one, 200, dispatch_countdown=False))

        # Switching to Episode 2 under after_track must trigger and send pl_pause
        track_two = {
            "state": "playing",
            "length": 135,
            "repeat": False,
            "loop": False,
            "information": {"category": {"meta": {"title": "Episode 2", "filename": "ep2.mkv"}}},
        }
        with patch("server.vlc._fetch_vlc_http", return_value=({"state": "paused"}, 200)) as mock_fetch:
            self.assertTrue(server_vlc._evaluate_vlc_end_action(8080, "", track_two, 200, dispatch_countdown=False))
            mock_fetch.assert_called_once_with(
                "status.json", params={"command": "pl_pause"}, vlc_port=8080, vlc_pass=""
            )
        self.assertEqual(server_vlc.get_vlc_end_action_state()["countdown_remaining"], 30)

        # 2. after_playlist must NOT trigger on track change, only when playback stops
        server_vlc.cancel_vlc_end_action()
        server_vlc.arm_vlc_end_action(
            action="shutdown",
            mode="after_playlist",
            vlc_port=8080,
            vlc_pass="",
            grace_seconds=25,
            current_data=track_one,
            start_watcher=False,
        )
        self.assertFalse(server_vlc._evaluate_vlc_end_action(8080, "", track_two, 200, dispatch_countdown=False))
        stopped_payload = {"state": "stopped", "length": 0}
        self.assertTrue(server_vlc._evaluate_vlc_end_action(8080, "", stopped_payload, 200, dispatch_countdown=False))
        self.assertEqual(server_vlc.get_vlc_end_action_state()["countdown_remaining"], 25)

    def test_vlc_end_action_mobile_and_web_routes_admin_guard(self):
        cdata = config_store.load_clients()
        cdata["devices"]["guest-dev-1"] = {
            "device_id": "guest-dev-1",
            "name": "Guest Phone",
            "role": "guest",
            "token": "guest_tok_abc",
            "paired_at": 1.0,
        }
        cdata["devices"]["admin-dev-1"] = {
            "device_id": "admin-dev-1",
            "name": "Admin Phone",
            "role": "admin",
            "token": "admin_tok_xyz",
            "paired_at": 1.0,
        }
        config_store.save_clients(cdata)

        guest_headers = {
            "Authorization": "Bearer guest_tok_abc",
            "X-LazyAssistant-Device-Id": "guest-dev-1",
            "X-LazyAssistant-Device-Name": "Guest Phone",
        }
        admin_headers = {
            "Authorization": "Bearer admin_tok_xyz",
            "X-LazyAssistant-Device-Id": "admin-dev-1",
            "X-LazyAssistant-Device-Name": "Admin Phone",
        }

        guest_resp = self.client.post(
            "/vlc/end-action",
            json={"action": "sleep", "mode": "after_playlist"},
            headers=guest_headers,
            environ_base={"REMOTE_ADDR": "192.168.1.40"},
        )
        self.assertEqual(guest_resp.status_code, 403)

        with patch(
            "server.vlc._fetch_vlc_http",
            return_value=(
                {"state": "playing", "length": 300, "information": {"category": {"meta": {"title": "Movie"}}}},
                200,
            ),
        ), patch.object(server_vlc.vlc_event_broker, "ensure_watching"):
            arm_resp = self.client.post(
                "/vlc/end-action",
                json={"action": "sleep", "mode": "after_track", "grace_seconds": 30},
                headers=admin_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
        self.assertEqual(arm_resp.status_code, 200)
        self.assertTrue(arm_resp.get_json()["end_action"]["armed"])

        get_resp = self.client.get(
            "/vlc/end-action", headers=guest_headers, environ_base={"REMOTE_ADDR": "192.168.1.40"}
        )
        self.assertEqual(get_resp.status_code, 200)
        self.assertEqual(get_resp.get_json()["action"], "sleep")

        web_cancel = self.client.post(
            "/api/web/vlc/end-action/cancel",
            headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(web_cancel.status_code, 200)
        self.assertFalse(web_cancel.get_json()["vlc_end_action"]["armed"])

    def test_vlc_media_folder_allowlist_browse_open_and_traversal_block(self):
        cdata = config_store.load_clients()
        cdata["devices"]["mob-1"] = {
            "device_id": "mob-1",
            "name": "Phone",
            "role": "admin",
            "token": "mob_tok_1",
            "paired_at": 1.0,
        }
        config_store.save_clients(cdata)
        mob_headers = {
            "Authorization": "Bearer mob_tok_1",
            "X-LazyAssistant-Device-Id": "mob-1",
            "X-LazyAssistant-Device-Name": "Phone",
        }

        with tempfile.TemporaryDirectory() as media_root, tempfile.TemporaryDirectory() as forbidden_dir:
            sub_dir = os.path.join(media_root, "SciFi")
            os.makedirs(sub_dir, exist_ok=True)
            movie_path = os.path.join(sub_dir, "Arrival.mkv")
            audio_path = os.path.join(sub_dir, "Soundtrack.flac")
            playlist_path = os.path.join(sub_dir, "Queue.m3u8")
            sub_path = os.path.join(sub_dir, "Arrival.en.srt")
            notes_path = os.path.join(sub_dir, "readme.txt")
            secret_path = os.path.join(forbidden_dir, "secret.mp4")
            secret_sub_path = os.path.join(forbidden_dir, "secret.srt")
            with open(movie_path, "wb") as f:
                f.write(b"fake-mkv")
            with open(audio_path, "wb") as f:
                f.write(b"fake-flac")
            with open(playlist_path, "w", encoding="utf-8") as f:
                f.write("#EXTM3U\n")
            with open(sub_path, "w", encoding="utf-8") as f:
                f.write("1\n00:00:01,000 --> 00:00:03,000\nHello\n")
            with open(notes_path, "w", encoding="utf-8") as f:
                f.write("ignored")
            with open(secret_path, "wb") as f:
                f.write(b"secret")
            with open(secret_sub_path, "w", encoding="utf-8") as f:
                f.write("1\n00:00:01,000 --> 00:00:02,000\nSecret\n")

            # Add allowlisted folder via web dashboard
            add_resp = self.client.post(
                "/api/web/vlc/folders/add",
                json={"path": media_root},
                headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
                environ_base={"REMOTE_ADDR": "127.0.0.1"},
            )
            self.assertEqual(add_resp.status_code, 200)
            self.assertEqual(len(add_resp.get_json()["vlc_media_folders"]), 1)

            # Root browse returns pinned folder
            root_resp = self.client.get(
                "/vlc/media/browse", headers=mob_headers, environ_base={"REMOTE_ADDR": "192.168.1.40"}
            )
            self.assertEqual(root_resp.status_code, 200)
            self.assertEqual(len(root_resp.get_json()["folders"]), 1)

            # Browse inside SciFi filters out .txt and classifies video, audio, subtitle, playlist
            sub_resp = self.client.get(
                f"/vlc/media/browse?folder={urllib.parse.quote(sub_dir)}",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(sub_resp.status_code, 200)
            entries = sub_resp.get_json()["entries"]
            self.assertEqual(
                {e["name"]: e["media_kind"] for e in entries},
                {
                    "Arrival.en.srt": "subtitle",
                    "Arrival.mkv": "video",
                    "Queue.m3u8": "playlist",
                    "Soundtrack.flac": "audio",
                },
            )

            # Opening a subtitle via /vlc/open directly must be rejected cleanly
            open_sub_resp = self.client.post(
                "/vlc/open",
                json={"path": sub_path},
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(open_sub_resp.status_code, 400)

            # Loading a subtitle outside allowlist is blocked with 403
            forbidden_sub_resp = self.client.post(
                "/vlc/subtitle/load",
                json={"path": secret_sub_path},
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(forbidden_sub_resp.status_code, 403)

            # Loading a non-subtitle file on /vlc/subtitle/load is rejected with 400
            bad_sub_ext = self.client.post(
                "/vlc/subtitle/load",
                json={"path": movie_path},
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(bad_sub_ext.status_code, 400)

            # Loading a subtitle when VLC is stopped / no media playing returns 409
            with patch("server.vlc._fetch_vlc_http", return_value=({"state": "stopped"}, 200)):
                no_media_resp = self.client.post(
                    "/vlc/subtitle/load",
                    json={"path": sub_path},
                    headers=mob_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
            self.assertEqual(no_media_resp.status_code, 409)
            self.assertIn("no media playing", no_media_resp.get_json()["error"].lower())

            # Simulate user having previously disabled subtitles (-1), then loading an external subtitle while playing
            server_vlc._record_vlc_command(8080, {"command": "subtitle_track", "val": -1}, data={"state": "playing"})
            initial_with_embedded_sub = {
                "state": "playing",
                "length": 120,
                "information": {
                    "category": {
                        "Stream 3": {"Type": "Subtitle", "id": "3", "Language": "Spanish", "selected": "false"},
                    }
                },
            }
            poll_with_new_sub = {
                "state": "playing",
                "length": 120,
                "information": {
                    "category": {
                        "Stream 3": {"Type": "Subtitle", "id": "3", "Language": "Spanish", "selected": "false"},
                        "Stream 4": {"Type": "Subtitle", "id": "4", "Description": "Arrival.en.srt"},
                    }
                },
            }
            selected_sub_status = {
                "state": "playing",
                "length": 120,
                "information": {
                    "category": {
                        "Stream 3": {"Type": "Subtitle", "id": "3", "Language": "Spanish", "selected": "false"},
                        "Stream 4": {"Type": "Subtitle", "id": "4", "Description": "Arrival.en.srt"},
                    }
                },
            }
            with patch(
                "server.vlc._fetch_vlc_http",
                side_effect=[
                    (initial_with_embedded_sub, 200),
                    ({"state": "playing"}, 200),
                    (poll_with_new_sub, 200),
                    (selected_sub_status, 200),
                ],
            ) as mock_sub_http, patch.object(server_vlc.vlc_event_broker, "notify_command") as mock_notify:
                load_sub_resp = self.client.post(
                    "/vlc/subtitle/load",
                    json={"path": sub_path},
                    headers=mob_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
            self.assertEqual(load_sub_resp.status_code, 200)
            load_json = load_sub_resp.get_json()
            self.assertEqual(load_json["loaded_subtitle"], "Arrival.en.srt")
            self.assertEqual(load_json["loaded_subtitle_track_id"], 4)
            self.assertEqual(load_json["subtitle_track"], 4)
            self.assertEqual(load_json["information"]["category"]["Stream 4"]["selected"], "true")
            self.assertEqual(load_json["information"]["category"]["Stream 3"]["selected"], "false")
            addsub_call = mock_sub_http.call_args_list[1]
            self.assertEqual(addsub_call.kwargs["params"]["command"], "addsubtitle")
            self.assertEqual(addsub_call.kwargs["params"]["val"], os.path.realpath(sub_path))
            select_call = mock_sub_http.call_args_list[3]
            self.assertEqual(select_call.kwargs["params"], {"command": "subtitle_track", "val": "4"})
            mock_notify.assert_called_once()

            # Fallback: if native path yields no new track (e.g. VLC 4.x URI-only), retry with file:/// URI
            with patch("server.vlc_media.time.sleep"), patch(
                "server.vlc._fetch_vlc_http",
                side_effect=[
                    (initial_with_embedded_sub, 200),
                    (initial_with_embedded_sub, 200),
                    *([(initial_with_embedded_sub, 200)] * 8),
                    (poll_with_new_sub, 200),
                    (selected_sub_status, 200),
                ],
            ) as mock_fb_http:
                fb_sub_resp = self.client.post(
                    "/vlc/subtitle/load",
                    json={"path": sub_path},
                    headers=mob_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
            self.assertEqual(fb_sub_resp.status_code, 200)
            self.assertEqual(mock_fb_http.call_args_list[1].kwargs["params"]["val"], os.path.realpath(sub_path))
            self.assertTrue(mock_fb_http.call_args_list[10].kwargs["params"]["val"].startswith("file:///"))

            # VLC query builder must percent-encode spaces as %20 (not '+') and support multi-option params
            from server.vlc_pool import _build_vlc_query

            q_sub = _build_vlc_query({"command": "addsubtitle", "val": r"C:\My Movies\Arrival (2016).srt"})
            self.assertIn("My%20Movies", q_sub)
            self.assertNotIn("+", q_sub)
            q_multi = _build_vlc_query({
                "command": "in_play",
                "input": "file:///C:/My%20Movies/film.mkv",
                "option": ["sub-file=C:\\My Movies\\sub.srt", "start-time=42"],
            })
            self.assertIn("option=sub-file", q_multi)
            self.assertIn("option=start-time%3D42", q_multi)
            self.assertNotIn("+", q_multi)

            # Fallback: if addsubtitle fails across all candidates (e.g. VLC 3.x make_uri bug), reload current playlist item with sub-file
            playlist_with_current = {
                "ro": "rw",
                "children": [
                    {
                        "type": "node",
                        "name": "Playlist",
                        "children": [
                            {
                                "type": "leaf",
                                "id": "5",
                                "name": "Arrival.mkv",
                                "uri": "file:///movies/Arrival.mkv",
                                "current": "current",
                            }
                        ],
                    }
                ],
            }
            paused_before = dict(initial_with_embedded_sub, state="paused", time=125)
            with patch("server.vlc_media.time.sleep"), patch(
                "server.vlc._fetch_vlc_http",
                side_effect=[
                    (paused_before, 200),
                    (paused_before, 200),
                    *([(paused_before, 200)] * 8),
                    (paused_before, 200),
                    *([(paused_before, 200)] * 8),
                    (playlist_with_current, 200),
                    (poll_with_new_sub, 200),
                    (poll_with_new_sub, 200),
                    (selected_sub_status, 200),
                ],
            ) as mock_reload_http:
                reload_resp = self.client.post(
                    "/vlc/subtitle/load",
                    json={"path": sub_path},
                    headers=mob_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
            self.assertEqual(reload_resp.status_code, 200)
            in_play_call = mock_reload_http.call_args_list[20]
            self.assertEqual(in_play_call.kwargs["params"]["command"], "in_play")
            self.assertEqual(in_play_call.kwargs["params"]["input"], "file:///movies/Arrival.mkv")
            self.assertEqual(
                in_play_call.kwargs["params"]["option"],
                [f"sub-file={os.path.realpath(sub_path)}", "start-time=125"],
            )
            self.assertEqual(mock_reload_http.call_args_list[21].kwargs["params"], {"command": "pl_forcepause"})
            self.assertEqual(
                mock_reload_http.call_args_list[22].kwargs["params"],
                {"command": "subtitle_track", "val": "4"},
            )

            # Fail closed with 422 if VLC never adds a new subtitle stream (never claim false success)
            with patch("server.vlc_media.time.sleep"), patch(
                "server.vlc._fetch_vlc_http",
                return_value=(initial_with_embedded_sub, 200),
            ):
                failed_sub_resp = self.client.post(
                    "/vlc/subtitle/load",
                    json={"path": sub_path},
                    headers=mob_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
            self.assertEqual(failed_sub_resp.status_code, 422)
            self.assertIn("did not add subtitle", failed_sub_resp.get_json()["error"].lower())

            # Path traversal outside allowlist must be blocked with 403
            traversal = os.path.join(media_root, "..", os.path.basename(forbidden_dir))
            bad_browse = self.client.get(
                f"/vlc/media/browse?folder={urllib.parse.quote(traversal)}",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(bad_browse.status_code, 403)

            bad_open = self.client.post(
                "/vlc/open",
                json={"path": secret_path},
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(bad_open.status_code, 403)

            # file:// scheme in url field must be rejected with 400
            bad_scheme = self.client.post(
                "/vlc/open",
                json={"url": "file:///etc/passwd"},
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(bad_scheme.status_code, 400)

            # Open HTTP stream URL when VLC HTTP is running -> calls in_play & records recent
            with patch("server.vlc.check_vlc_http_running", return_value=True), patch(
                "server.vlc._fetch_vlc_http", return_value=({"state": "playing"}, 200)
            ) as mock_vlc_http, patch.object(server_vlc.vlc_event_broker, "notify_command"):
                stream_resp = self.client.post(
                    "/vlc/open",
                    json={"url": "https://streams.videolan.org/streams/mp4/sample.mp4"},
                    headers=mob_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
            self.assertEqual(stream_resp.status_code, 200)
            called_params = mock_vlc_http.call_args.kwargs["params"]
            self.assertEqual(called_params["command"], "in_play")
            self.assertEqual(called_params["input"], "https://streams.videolan.org/streams/mp4/sample.mp4")

            # Remove allowlisted folder (also tolerates trailing slash / IPv4-mapped IPv6 localhost)
            rem_resp = self.client.post(
                "/api/web/vlc/folders/remove",
                json={"path": media_root + os.sep},
                headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
                environ_base={"REMOTE_ADDR": "::ffff:127.0.0.1"},
            )
            self.assertEqual(rem_resp.status_code, 200)
            self.assertEqual(rem_resp.get_json()["vlc_media_folders"], [])

            # Removing a deleted/missing folder stored in settings still cleans it out
            st = config_store.load_settings()
            st["vlc_media_folders"] = ["/tmp/nonexistent_media_dir_99999"]
            config_store.save_settings(st)
            rem_missing = self.client.post(
                "/api/web/vlc/folders/remove",
                json={"path": "/tmp/nonexistent_media_dir_99999"},
                headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
                environ_base={"REMOTE_ADDR": "127.0.0.1"},
            )
            self.assertEqual(rem_missing.status_code, 200)
            self.assertEqual(rem_missing.get_json()["vlc_media_folders"], [])

            # /api/web/state exposes fresh csrf_token only on localhost
            state_resp = self.client.get("/api/web/state", environ_base={"REMOTE_ADDR": "127.0.0.1"})
            self.assertEqual(state_resp.status_code, 200)
            self.assertEqual(state_resp.get_json()["csrf_token"], runtime_state.dashboard_csrf_token)

    def test_vlc_launch_and_av_sync_delay_aspect_crop_commands(self):
        cdata = config_store.load_clients()
        cdata["devices"]["mob-2"] = {
            "device_id": "mob-2",
            "name": "Phone2",
            "role": "admin",
            "token": "mob_tok_2",
            "paired_at": 1.0,
        }
        config_store.save_clients(cdata)
        mob_headers = {
            "Authorization": "Bearer mob_tok_2",
            "X-LazyAssistant-Device-Id": "mob-2",
            "X-LazyAssistant-Device-Name": "Phone2",
        }

        mock_proc = unittest.mock.MagicMock(pid=43210)
        with patch("server.vlc_desktop._find_vlc_executable", return_value=[r"C:\Program Files\VideoLAN\VLC\vlc.exe"]), patch(
            "server.vlc_desktop.subprocess.Popen", return_value=mock_proc
        ) as mock_popen, patch("server.vlc_desktop.check_vlc_http_running", return_value=True), patch(
            "server.vlc_desktop.bring_vlc_window_to_front", return_value=True
        ) as mock_bring:
            launch_resp = self.client.post(
                "/vlc/launch",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
        self.assertEqual(launch_resp.status_code, 200)
        self.assertTrue(launch_resp.get_json()["launched"])
        spawned_args = mock_popen.call_args.args[0]
        self.assertIn("--extraintf=http", spawned_args)
        self.assertIn("--one-instance", spawned_args)
        mock_bring.assert_called_once_with(preferred_pid=43210, wait_timeout=1.5)

        # Audio delay step +100ms, subtitle delay step -50ms, aspectratio=16:9, key=crop
        with patch(
            "server.vlc_state._fetch_vlc_http",
            return_value=({"state": "playing", "length": 500, "information": {"category": {"meta": {"title": "Film"}}}}, 200),
        ) as mock_http, patch.object(server_vlc.vlc_event_broker, "notify_command"):
            r_audio = self.client.get(
                "/vlc/command?command=audiodelay_ms&delta=100",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(r_audio.status_code, 200)
            self.assertEqual(r_audio.get_json()["audio_delay_ms"], 100)
            self.assertEqual(mock_http.call_args.kwargs["params"]["command"], "audiodelay")
            self.assertEqual(mock_http.call_args.kwargs["params"]["val"], "0.100")

            r_sub = self.client.get(
                "/vlc/command?command=subdelay_ms&delta=-50",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(r_sub.status_code, 200)
            self.assertEqual(r_sub.get_json()["subtitle_delay_ms"], -50)

            r_aspect = self.client.get(
                "/vlc/command?command=aspectratio&val=16:9",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(r_aspect.status_code, 200)
            self.assertEqual(r_aspect.get_json()["aspect_ratio"], "16:9")

            r_crop = self.client.get(
                "/vlc/command?command=key&val=crop",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(r_crop.status_code, 200)
            self.assertNotEqual(r_crop.get_json()["crop_ratio"], "Default")

    def test_web_vlc_folder_picker_endpoint(self):
        with tempfile.TemporaryDirectory() as picked_dir:
            # 1. Cancelled dialog returns cancelled=True without modifying folders
            with patch("server.vlc.pick_media_folder_dialog", return_value=None):
                cancel_resp = self.client.post(
                    "/api/web/vlc/folders/pick",
                    headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
                    environ_base={"REMOTE_ADDR": "127.0.0.1"},
                )
            self.assertEqual(cancel_resp.status_code, 200)
            self.assertTrue(cancel_resp.get_json()["cancelled"])

            # 2. Chosen folder is automatically added to allowlist
            with patch("server.vlc.pick_media_folder_dialog", return_value=picked_dir):
                ok_resp = self.client.post(
                    "/api/web/vlc/folders/pick",
                    headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
                    environ_base={"REMOTE_ADDR": "127.0.0.1"},
                )
            self.assertEqual(ok_resp.status_code, 200)
            ok_data = ok_resp.get_json()
            self.assertFalse(ok_data["cancelled"])
            self.assertIn(os.path.realpath(picked_dir), ok_data["vlc_media_folders"])

            # 3. Headless unavailable dialog returns 501 with picker_unavailable flag
            with patch("server.vlc.pick_media_folder_dialog", side_effect=RuntimeError("no display")):
                err_resp = self.client.post(
                    "/api/web/vlc/folders/pick",
                    headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
                    environ_base={"REMOTE_ADDR": "127.0.0.1"},
                )
            self.assertEqual(err_resp.status_code, 501)
            self.assertTrue(err_resp.get_json()["picker_unavailable"])

            # 4. Direct call to pick_media_folder_dialog() exercises Windows PowerShell & Linux branches (verifies sys import)
            fake_win_proc = unittest.mock.MagicMock(returncode=0, stdout=f"{picked_dir}\n", stderr="")
            with patch.object(server_vlc_media.sys, "platform", "win32"), patch(
                "server.vlc_media.shutil.which", side_effect=lambda name: "powershell.exe" if name == "powershell" else None
            ), patch("server.vlc_media.subprocess.run", return_value=fake_win_proc) as mock_run:
                win_chosen = server_vlc.pick_media_folder_dialog()
            self.assertEqual(win_chosen, picked_dir)
            ps_args = mock_run.call_args.args[0]
            ps_cmd = ps_args[-1]
            self.assertIn("-NonInteractive", ps_args)
            self.assertEqual(mock_run.call_args.kwargs.get("stdin"), server_vlc_media.subprocess.DEVNULL)
            self.assertIn("System.Windows.Forms", ps_cmd)
            self.assertIn("System.Drawing", ps_cmd)
            self.assertIn("CenterScreen", ps_cmd)
            self.assertIn("ShowInTaskbar = $true", ps_cmd)
            self.assertNotIn("-32000", ps_cmd)

            # PowerShell failure falls back to subprocess tkinter (never in-thread tk.Tk())
            ps_fail = unittest.mock.MagicMock(returncode=1, stdout="", stderr="ps blocked")
            tk_ok = unittest.mock.MagicMock(returncode=0, stdout=f"{picked_dir}\n", stderr="")
            with patch.object(server_vlc_media.sys, "platform", "win32"), patch(
                "server.vlc_media.shutil.which", side_effect=lambda name: "powershell.exe" if name == "powershell" else None
            ), patch("server.vlc_media.subprocess.run", side_effect=[ps_fail, tk_ok]) as mock_fb_run:
                fb_chosen = server_vlc.pick_media_folder_dialog()
            self.assertEqual(fb_chosen, picked_dir)
            self.assertEqual(mock_fb_run.call_count, 2)

            # Concurrent folder picker call while lock is held returns clear 400 error instead of stacking dialogs
            server_vlc_media._FOLDER_PICK_LOCK.acquire()
            try:
                busy_resp = self.client.post(
                    "/api/web/vlc/folders/pick",
                    headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
                    environ_base={"REMOTE_ADDR": "127.0.0.1"},
                )
                self.assertEqual(busy_resp.status_code, 400)
                self.assertIn("already open", busy_resp.get_json()["error"])
            finally:
                server_vlc_media._FOLDER_PICK_LOCK.release()

            fake_linux_cancel = unittest.mock.MagicMock(returncode=1, stdout="", stderr="")
            with patch.object(server_vlc_media.sys, "platform", "linux"), patch(
                "server.vlc_media.os.name", "posix"
            ), patch("server.vlc_media.subprocess.run", return_value=fake_linux_cancel):
                self.assertIsNone(server_vlc.pick_media_folder_dialog())

    def test_server_log_retention_keeps_one_month_only(self):
        from datetime import datetime, timedelta
        from logging.handlers import TimedRotatingFileHandler
        import server.config as cfg

        with tempfile.TemporaryDirectory() as tmp_log_dir:
            now_dt = datetime(2026, 11, 22, 12, 0, 0)
            now_ts = now_dt.timestamp()
            old_ts = (now_dt - timedelta(days=35)).timestamp()
            recent_ts = (now_dt - timedelta(days=5)).timestamp()

            old_rotated = os.path.join(tmp_log_dir, "lazy_assistant_server.log.2026-10-10")
            recent_rotated = os.path.join(tmp_log_dir, "lazy_assistant_server.log.2026-11-17")
            with open(old_rotated, "w", encoding="utf-8") as f:
                f.write("old rotated log\n")
            with open(recent_rotated, "w", encoding="utf-8") as f:
                f.write("recent rotated log\n")
            os.utime(old_rotated, (old_ts, old_ts))
            os.utime(recent_rotated, (recent_ts, recent_ts))

            active_log = os.path.join(tmp_log_dir, "lazy_assistant_server.log")
            old_str = (now_dt - timedelta(days=40)).strftime("%Y-%m-%d %H:%M:%S,000")
            recent_str = (now_dt - timedelta(days=2)).strftime("%Y-%m-%d %H:%M:%S,000")
            with open(active_log, "w", encoding="utf-8") as f:
                f.write(f"{old_str} [INFO] Very old server event\n")
                f.write("Traceback line belonging to old event\n")
                f.write(f"{recent_str} [INFO] Recent server event\n")
                f.write("Continuation line belonging to recent event\n")

            removed = cfg.prune_old_server_logs(tmp_log_dir, retention_days=30, now_ts=now_ts)
            self.assertEqual(removed, 1)
            self.assertFalse(os.path.exists(old_rotated))
            self.assertTrue(os.path.exists(recent_rotated))

            with open(active_log, "r", encoding="utf-8") as f:
                remaining = f.read()
            self.assertNotIn("Very old server event", remaining)
            self.assertNotIn("Traceback line belonging to old event", remaining)
            self.assertIn("Recent server event", remaining)
            self.assertIn("Continuation line belonging to recent event", remaining)

            # Verify setup_logging attaches a daily TimedRotatingFileHandler with 30-day backupCount
            test_logger_name = "lazy_assistant"
            orig_handlers = list(cfg.logging.getLogger(test_logger_name).handlers)
            cfg.logging.getLogger(test_logger_name).handlers.clear()
            try:
                configured = cfg.setup_logging(tmp_log_dir)
                file_handlers = [h for h in configured.handlers if isinstance(h, TimedRotatingFileHandler)]
                self.assertEqual(len(file_handlers), 1)
                self.assertEqual(file_handlers[0].backupCount, 30)
                self.assertEqual(file_handlers[0].when, "D")
                for h in configured.handlers:
                    try:
                        h.close()
                    except Exception:
                        pass
            finally:
                cfg.logging.getLogger(test_logger_name).handlers[:] = orig_handlers

    def test_vlc_aspect_ratio_default_and_crop_reset(self):
        cdata = config_store.load_clients()
        cdata["devices"]["mob-ar"] = {
            "device_id": "mob-ar",
            "name": "PhoneAR",
            "role": "admin",
            "token": "mob_tok_ar",
            "paired_at": 1.0,
        }
        config_store.save_clients(cdata)
        mob_headers = {
            "Authorization": "Bearer mob_tok_ar",
            "X-LazyAssistant-Device-Id": "mob-ar",
            "X-LazyAssistant-Device-Name": "PhoneAR",
        }

        # 1. Setting aspectratio=default must send val="" to VLC HTTP (not "default")
        with patch(
            "server.vlc_state._fetch_vlc_http",
            return_value=({"state": "playing", "aspectratio": "", "information": {"category": {"meta": {"title": "Film"}}}}, 200),
        ) as mock_http, patch.object(server_vlc.vlc_event_broker, "notify_command"):
            resp = self.client.get(
                "/vlc/command?command=aspectratio&val=default",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
        self.assertEqual(resp.status_code, 200)
        self.assertEqual(resp.get_json()["aspect_ratio"], "default")
        self.assertEqual(mock_http.call_args.kwargs["params"], {"command": "aspectratio", "val": ""})

        # 2. If VLC ignores empty val="" and keeps "16:9", fallback steps key=aspect-ratio until default
        with patch(
            "server.vlc_state._fetch_vlc_http",
            side_effect=[
                ({"state": "playing", "aspectratio": "16:9", "information": {"category": {"meta": {"title": "Film"}}}}, 200),
                ({"state": "playing", "aspectratio": "4:3", "information": {"category": {"meta": {"title": "Film"}}}}, 200),
                ({"state": "playing", "aspectratio": "", "information": {"category": {"meta": {"title": "Film"}}}}, 200),
            ],
        ) as mock_http_fb, patch("server.vlc_state.time.sleep"), patch.object(server_vlc.vlc_event_broker, "notify_command"):
            resp_fb = self.client.get(
                "/vlc/command?command=aspectratio&val=default",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
        self.assertEqual(resp_fb.status_code, 200)
        self.assertEqual(resp_fb.get_json()["aspect_ratio"], "default")
        self.assertEqual(mock_http_fb.call_count, 3)
        self.assertEqual(
            mock_http_fb.call_args_list[1].kwargs["params"],
            {"command": "key", "val": "aspect-ratio"},
        )

        # 3. Cycle crop twice (step=2 -> "16:9"), then crop_reset must step remaining 9 times back to "Default"
        with patch(
            "server.vlc_state._fetch_vlc_http",
            return_value=({"state": "playing", "information": {"category": {"meta": {"title": "Film"}}}}, 200),
        ) as mock_crop_http, patch("server.vlc_state.time.sleep"), patch.object(server_vlc.vlc_event_broker, "notify_command"):
            for _ in range(2):
                c_resp = self.client.get(
                    "/vlc/command?command=key&val=crop",
                    headers=mob_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
                self.assertEqual(c_resp.status_code, 200)
            self.assertEqual(c_resp.get_json()["crop_ratio"], "16:9")

            mock_crop_http.reset_mock()
            reset_resp = self.client.get(
                "/vlc/command?command=crop_reset",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(reset_resp.status_code, 200)
            self.assertEqual(reset_resp.get_json()["crop_ratio"], "Default")
            self.assertEqual(mock_crop_http.call_count, len(server_vlc._CROP_CYCLE_LABELS) - 2)
            for call in mock_crop_http.call_args_list:
                self.assertEqual(call.kwargs["params"], {"command": "key", "val": "crop"})
            self.assertEqual(server_vlc._CROP_CYCLE_LABELS[-3:], ("5:3", "5:4", "1:1"))

    def test_vlc_recent_media_cap_and_removal(self):
        cdata = config_store.load_clients()
        cdata["devices"]["mob-rec"] = {
            "device_id": "mob-rec",
            "name": "PhoneRec",
            "role": "admin",
            "token": "mob_tok_rec",
            "paired_at": 1.0,
        }
        config_store.save_clients(cdata)
        mob_headers = {
            "Authorization": "Bearer mob_tok_rec",
            "X-LazyAssistant-Device-Id": "mob-rec",
            "X-LazyAssistant-Device-Name": "PhoneRec",
        }

        for idx in range(1, 7):
            server_vlc.record_recent_media(
                target=f"https://example.com/stream_{idx}.m3u8",
                name=f"Stream {idx}",
                media_type="stream",
            )

        browse_resp = self.client.get(
            "/vlc/media/browse",
            headers=mob_headers,
            environ_base={"REMOTE_ADDR": "192.168.1.40"},
        )
        self.assertEqual(browse_resp.status_code, 200)
        recent = browse_resp.get_json()["recent"]
        self.assertEqual(len(recent), 4)
        self.assertEqual([item["name"] for item in recent], ["Stream 6", "Stream 5", "Stream 4", "Stream 3"])

        # Remove one item
        rem_one = self.client.post(
            "/vlc/media/recent/remove",
            json={"target": "https://example.com/stream_5.m3u8", "media_type": "stream"},
            headers=mob_headers,
            environ_base={"REMOTE_ADDR": "192.168.1.40"},
        )
        self.assertEqual(rem_one.status_code, 200)
        rem_list = rem_one.get_json()["recent"]
        self.assertEqual([item["name"] for item in rem_list], ["Stream 6", "Stream 4", "Stream 3"])

        # Clear all items
        rem_all = self.client.post(
            "/vlc/media/recent/remove",
            json={"clear_all": True},
            headers=mob_headers,
            environ_base={"REMOTE_ADDR": "192.168.1.40"},
        )
        self.assertEqual(rem_all.status_code, 200)
        self.assertEqual(rem_all.get_json()["recent"], [])

    def test_bring_vlc_window_to_front_platforms(self):
        import server.vlc_desktop as server_vlc_desktop

        # Windows retries briefly until VLC window appears and succeeds on match
        with patch.object(server_vlc_desktop.sys, "platform", "win32"), patch(
            "server.vlc_desktop._bring_vlc_window_to_front_windows", side_effect=[False, True]
        ) as mock_win_front, patch("server.vlc_desktop.time.sleep"):
            self.assertTrue(server_vlc.bring_vlc_window_to_front(preferred_pid=9001, wait_timeout=0.5))
        self.assertEqual(mock_win_front.call_count, 2)
        mock_win_front.assert_called_with(preferred_pid=9001)

        # Windows launch_vlc configures STARTF_USESHOWWINDOW + SW_SHOWMAXIMIZED (3)
        fake_si = types.SimpleNamespace(dwFlags=0, wShowWindow=0)
        with patch.object(server_vlc_desktop.os, "name", "nt"), patch.object(
            server_vlc_desktop.subprocess, "STARTUPINFO", return_value=fake_si, create=True
        ), patch.object(
            server_vlc_desktop.subprocess, "STARTF_USESHOWWINDOW", 1, create=True
        ), patch(
            "server.vlc_desktop._find_vlc_executable", return_value=["C:\\VLC\\vlc.exe"]
        ), patch(
            "server.vlc_desktop.subprocess.Popen", return_value=types.SimpleNamespace(pid=4321)
        ) as mock_popen, patch(
            "server.vlc_desktop.check_vlc_http_running", return_value=True
        ), patch(
            "server.vlc_desktop.bring_vlc_window_to_front", return_value=True
        ), patch.object(server_vlc.vlc_event_broker, "notify_command"):
            launch_res = server_vlc.launch_vlc(vlc_port=8080, vlc_pass="pass")
        self.assertTrue(launch_res["launched"])
        self.assertEqual(mock_popen.call_args.kwargs["startupinfo"].wShowWindow, 3)

        # macOS calls osascript to activate & zoom VLC
        with patch.object(server_vlc_desktop.sys, "platform", "darwin"), patch(
            "server.vlc_desktop.subprocess.run", return_value=unittest.mock.MagicMock(returncode=0)
        ) as mock_mac_run:
            self.assertTrue(server_vlc.bring_vlc_window_to_front())
        self.assertEqual(mock_mac_run.call_args.args[0][0], "osascript")
        self.assertIn("AXZoomed", mock_mac_run.call_args.args[0][2])

        # Linux wmctrl raises and maximizes VLC
        with patch.object(server_vlc_desktop.sys, "platform", "linux"), patch(
            "server.vlc_desktop.os.name", "posix"
        ), patch(
            "server.vlc_desktop.subprocess.run",
            return_value=unittest.mock.MagicMock(returncode=0),
        ) as mock_wmctrl_run:
            self.assertTrue(server_vlc.bring_vlc_window_to_front())
        self.assertEqual(mock_wmctrl_run.call_args_list[0].args[0], ["wmctrl", "-a", "VLC"])
        self.assertEqual(
            mock_wmctrl_run.call_args_list[1].args[0],
            ["wmctrl", "-r", "VLC", "-b", "add,maximized_vert,maximized_horz"],
        )

        # Linux falls back from wmctrl to xdotool (with 100% 100% size) when wmctrl is unavailable
        with patch.object(server_vlc_desktop.sys, "platform", "linux"), patch(
            "server.vlc_desktop.os.name", "posix"
        ), patch(
            "server.vlc_desktop.subprocess.run",
            side_effect=[FileNotFoundError("no wmctrl"), unittest.mock.MagicMock(returncode=0)],
        ) as mock_lin_run:
            self.assertTrue(server_vlc.bring_vlc_window_to_front())
        self.assertEqual(mock_lin_run.call_args_list[1].args[0][0], "xdotool")
        self.assertIn("windowsize", mock_lin_run.call_args_list[1].args[0])

    def test_vlc_playlist_delete_and_empty(self):
        cdata = config_store.load_clients()
        cdata["devices"]["mob-pl"] = {
            "device_id": "mob-pl",
            "name": "PhonePl",
            "role": "admin",
            "token": "mob_tok_pl",
            "paired_at": 1.0,
        }
        config_store.save_clients(cdata)
        mob_headers = {
            "Authorization": "Bearer mob_tok_pl",
            "X-LazyAssistant-Device-Id": "mob-pl",
            "X-LazyAssistant-Device-Name": "PhonePl",
        }

        def fake_vlc_http(endpoint, params=None, vlc_port=None, vlc_pass=None, **kwargs):
            return (
                {"state": "playing", "aspectratio": "16:9", "information": {"category": {"meta": {"title": "Film"}}}},
                200,
            )

        with patch("server.vlc_state._fetch_vlc_http", side_effect=fake_vlc_http) as mock_vlc_http, patch(
            "server.vlc._fetch_vlc_http", side_effect=fake_vlc_http
        ) as mock_route_http, patch.object(server_vlc.vlc_event_broker, "notify_command"):
            aspect_resp = self.client.get(
                "/vlc/command?command=aspectratio&val=16:9",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(aspect_resp.status_code, 200)
            self.assertEqual(aspect_resp.get_json()["aspect_ratio"], "16:9")
            self.assertEqual(mock_vlc_http.call_args.kwargs["params"], {"command": "aspectratio", "val": "16:9"})

            del_resp = self.client.get(
                "/vlc/command?command=pl_delete&id=7",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(del_resp.status_code, 200)
            self.assertEqual(mock_route_http.call_args.kwargs["params"], {"command": "pl_delete", "id": "7"})

            mock_route_http.side_effect = None
            mock_route_http.return_value = ({"state": "stopped"}, 200)
            empty_resp = self.client.get(
                "/vlc/command?command=pl_empty",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
        self.assertEqual(empty_resp.status_code, 200)
        self.assertEqual(mock_route_http.call_args.kwargs["params"], {"command": "pl_empty"})
        payload = empty_resp.get_json()
        self.assertEqual(payload["aspect_ratio"], "default")
        self.assertEqual(payload["crop_ratio"], "Default")
        self.assertEqual(payload["audio_delay_ms"], 0)
        self.assertEqual(payload["subtitle_delay_ms"], 0)

    def test_version_fields_across_health_status_and_web_state(self):
        health_resp = self.client.get("/health", environ_base={"REMOTE_ADDR": "192.168.1.40"})
        self.assertEqual(health_resp.status_code, 200)
        health_json = health_resp.get_json()
        self.assertEqual(health_json["server_version"], SERVER_VERSION)
        self.assertEqual(health_json["api_version"], API_VERSION)

        web_state = self.client.get("/api/web/state", environ_base={"REMOTE_ADDR": "127.0.0.1"})
        self.assertEqual(web_state.status_code, 200)
        self.assertEqual(web_state.get_json()["server_version"], SERVER_VERSION)
        self.assertEqual(web_state.get_json()["api_version"], API_VERSION)

        cdata = config_store.load_clients()
        cdata["devices"]["admin-ver"] = {
            "device_id": "admin-ver",
            "name": "Admin",
            "role": "admin",
            "token": "admin_tok_ver",
            "paired_at": 1.0,
        }
        config_store.save_clients(cdata)

        admin_headers = {
            "Authorization": "Bearer admin_tok_ver",
            "X-LazyAssistant-Device-Id": "admin-ver",
        }
        status_resp = self.client.get(
            "/status", headers=admin_headers, environ_base={"REMOTE_ADDR": "192.168.1.40"}
        )
        self.assertEqual(status_resp.status_code, 200)
        status_json = status_resp.get_json()
        self.assertEqual(status_json["server_version"], SERVER_VERSION)
        self.assertEqual(status_json["api_version"], API_VERSION)
        self.assertNotIn("display_on", status_json)

        # Removed screen on/off routes must return 404
        self.assertEqual(
            self.client.get("/display/power", headers=admin_headers, environ_base={"REMOTE_ADDR": "192.168.1.40"}).status_code,
            404,
        )
        self.assertEqual(
            self.client.post("/power/screen_off", headers=admin_headers, environ_base={"REMOTE_ADDR": "192.168.1.40"}).status_code,
            404,
        )
        self.assertEqual(
            self.client.post("/power/screen_on", headers=admin_headers, environ_base={"REMOTE_ADDR": "192.168.1.40"}).status_code,
            404,
        )

    def test_scheduled_restart_tracks_state_and_cancels_across_platforms(self):
        cdata = config_store.load_clients()
        cdata["devices"]["admin-pwr"] = {
            "device_id": "admin-pwr",
            "name": "Admin",
            "role": "admin",
            "token": "admin_tok_pwr",
            "paired_at": 1.0,
        }
        config_store.save_clients(cdata)

        admin_headers = {
            "Authorization": "Bearer admin_tok_pwr",
            "X-LazyAssistant-Device-Id": "admin-pwr",
        }
        try:
            with patch("server.system_controls.OS_NAME", "linux"), \
                 patch("server.system_controls._run_cmd_quiet") as mock_cmd:
                resp = self.client.post(
                    "/power/restart",
                    json={"delay": 900},
                    headers=admin_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
                self.assertEqual(resp.status_code, 200)
                body = resp.get_json()
                self.assertEqual(body["result"], "restart initiated")
                self.assertEqual(body["delay"], 900)
                self.assertEqual(body["status"], "scheduled")
                # Timer should not have executed immediately
                mock_cmd.assert_not_called()

                status_resp = self.client.get(
                    "/status", headers=admin_headers, environ_base={"REMOTE_ADDR": "192.168.1.40"}
                )
                self.assertEqual(status_resp.status_code, 200)
                sched = status_resp.get_json().get("scheduled_power")
                self.assertIsNotNone(sched)
                self.assertEqual(sched["action"], "restart")
                self.assertGreater(sched["seconds_remaining"], 890)
                self.assertLessEqual(sched["seconds_remaining"], 900)

                with patch("server.routes_mobile.get_monitors_brightness", return_value={"supported": False, "brightness": 0, "monitors": []}), \
                     patch("server.routes_mobile.get_system_audio", return_value=(50, False)):
                    events_resp = self.client.get(
                        "/events", headers=admin_headers, environ_base={"REMOTE_ADDR": "192.168.1.40"}
                    )
                    first_chunk = next(iter(events_resp.response))
                    if isinstance(first_chunk, bytes):
                        first_chunk = first_chunk.decode("utf-8")
                    self.assertIn("initial_state", first_chunk)
                    self.assertIn('"action": "restart"', first_chunk)

                cancel_resp = self.client.post(
                    "/power/cancel", headers=admin_headers, environ_base={"REMOTE_ADDR": "192.168.1.40"}
                )
                self.assertEqual(cancel_resp.status_code, 200)
                self.assertEqual(cancel_resp.get_json()["result"], "cancelled")

                status_after = self.client.get(
                    "/status", headers=admin_headers, environ_base={"REMOTE_ADDR": "192.168.1.40"}
                )
                self.assertIsNone(status_after.get_json().get("scheduled_power"))

            # Windows branch aborts native shutdown timer on cancel and dispatches /r /t <delay>
            with patch("server.system_controls.OS_NAME", "windows"), \
                 patch("server.system_controls._run_cmd_quiet") as mock_win_cmd:
                win_resp = self.client.post(
                    "/power/restart",
                    json={"delay": 600},
                    headers=admin_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
                self.assertEqual(win_resp.status_code, 200)
                mock_win_cmd.assert_any_call(["shutdown", "/r", "/t", "600"])

                win_cancel = self.client.post(
                    "/power/cancel", headers=admin_headers, environ_base={"REMOTE_ADDR": "192.168.1.40"}
                )
                self.assertEqual(win_cancel.status_code, 200)
                mock_win_cmd.assert_any_call(["shutdown", "/a"])
        finally:
            from server.system_controls import _cancel_pending_power_timer
            _cancel_pending_power_timer(abort_windows=False)

    def test_web_dashboard_power_timer_and_tray_cancel(self):
        cdata = config_store.load_clients()
        cdata["devices"]["admin-web-pwr"] = {
            "device_id": "admin-web-pwr",
            "name": "Admin",
            "role": "admin",
            "token": "admin_tok_web_pwr",
            "paired_at": 1.0,
        }
        config_store.save_clients(cdata)
        admin_headers = {
            "Authorization": "Bearer admin_tok_web_pwr",
            "X-LazyAssistant-Device-Id": "admin-web-pwr",
        }
        csrf_headers = {"X-CSRF-Token": runtime_state.dashboard_csrf_token}

        # Dashboard HTML references extracted /static/dashboard.js and contains power timer banner
        index_resp = self.client.get("/", environ_base={"REMOTE_ADDR": "127.0.0.1"})
        self.assertEqual(index_resp.status_code, 200)
        index_html = index_resp._data.decode("utf-8") if hasattr(index_resp, "_data") and index_resp._data is not None else index_resp.get_data(as_text=True)
        self.assertIn("powerTimerBanner", index_html)
        self.assertIn("/static/dashboard.js", index_html)
        self.assertIn("updatesCard", index_html)

        js_resp = self.client.get("/static/dashboard.js", environ_base={"REMOTE_ADDR": "127.0.0.1"})
        self.assertEqual(js_resp.status_code, 200)
        js_body = js_resp._data.decode("utf-8") if hasattr(js_resp, "_data") and js_resp._data is not None else js_resp.get_data(as_text=True)
        self.assertIn("cancelWebPowerTimer", js_body)

        # POST /api/web/power/cancel requires CSRF token
        no_csrf = self.client.post("/api/web/power/cancel", environ_base={"REMOTE_ADDR": "127.0.0.1"})
        self.assertEqual(no_csrf.status_code, 403)

        try:
            with patch("server.system_controls.OS_NAME", "linux"), \
                 patch("server.system_controls._run_cmd_quiet"):
                # Initially no timer active
                state0 = self.client.get("/api/web/state", environ_base={"REMOTE_ADDR": "127.0.0.1"}).get_json()
                self.assertIsNone(state0["scheduled_power"])

                ctrl = server_tray.TrayController(server_port=5000)
                self.assertFalse(ctrl._is_power_timer_active())

                # Schedule restart -> exposed in /api/web/state and tray label
                resp_sched = self.client.post(
                    "/power/restart",
                    json={"delay": 900},
                    headers=admin_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
                self.assertEqual(resp_sched.status_code, 200)

                state1 = self.client.get("/api/web/state", environ_base={"REMOTE_ADDR": "127.0.0.1"}).get_json()
                self.assertIsNotNone(state1["scheduled_power"])
                self.assertEqual(state1["scheduled_power"]["action"], "restart")
                self.assertGreater(state1["scheduled_power"]["seconds_remaining"], 890)

                self.assertTrue(ctrl._is_power_timer_active())
                self.assertTrue(ctrl._power_timer_label().startswith("Cancel Restart ("))

                # Cancel via web dashboard endpoint
                web_cancel = self.client.post(
                    "/api/web/power/cancel",
                    headers=csrf_headers,
                    environ_base={"REMOTE_ADDR": "127.0.0.1"},
                )
                self.assertEqual(web_cancel.status_code, 200)
                cancel_json = web_cancel.get_json()
                self.assertEqual(cancel_json["status"], "cancelled")
                self.assertIsNone(cancel_json["scheduled_power"])
                self.assertFalse(ctrl._is_power_timer_active())

                # Re-schedule shutdown and cancel via TrayController
                resp_shut = self.client.post(
                    "/power/shutdown",
                    json={"delay": 600},
                    headers=admin_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
                self.assertEqual(resp_shut.status_code, 200)
                self.assertTrue(ctrl._power_timer_label().startswith("Cancel Shutdown ("))

                with patch.object(ctrl, "notify") as mock_notify:
                    ctrl.cancel_power_timer()
                mock_notify.assert_called_once()
                self.assertFalse(ctrl._is_power_timer_active())
                state2 = self.client.get("/api/web/state", environ_base={"REMOTE_ADDR": "127.0.0.1"}).get_json()
                self.assertIsNone(state2["scheduled_power"])
        finally:
            from server.system_controls import _cancel_pending_power_timer
            _cancel_pending_power_timer(abort_windows=False)

    def test_static_dashboard_assets_and_guards(self):
        from pathlib import Path
        from server.dashboard_ui import resolve_app_icon_path

        self.assertIsNone(getattr(lazy_assistant_server.app, "static_folder", "unset"))
        expected = {
            "dashboard.css": "text/css",
            "dashboard.js": "application/javascript",
            "qrcode.min.js": "application/javascript",
            "app_icon.ico": "image/x-icon",
        }
        for name, mime in expected.items():
            resp = self.client.get(f"/static/{name}", environ_base={"REMOTE_ADDR": "127.0.0.1"})
            self.assertEqual(resp.status_code, 200, f"Failed to serve {name}")
            self.assertTrue(
                resp.mimetype.startswith(mime),
                f"Expected mimetype starting with {mime}, got {resp.mimetype}",
            )

        # /favicon.ico serves app_icon.ico bytes with image/x-icon mimetype
        fav_resp = self.client.get("/favicon.ico", environ_base={"REMOTE_ADDR": "127.0.0.1"})
        self.assertEqual(fav_resp.status_code, 200)
        self.assertEqual(fav_resp.mimetype, "image/x-icon")
        expected_ico = Path(__file__).resolve().parent.parent / "app_icon.ico"
        self.assertEqual(os.path.abspath(resolve_app_icon_path()), os.path.abspath(expected_ico))
        self.assertEqual(fav_resp._data, expected_ico.read_bytes())

        # Remote hosts must be blocked from localhost-only dashboard static assets
        remote_resp = self.client.get("/static/dashboard.js", environ_base={"REMOTE_ADDR": "192.168.1.99"})
        self.assertEqual(remote_resp.status_code, 403)

        # Path traversal or unallowlisted asset names return 404
        for bad in ("../config.py", "dashboard.html", "favicon.svg", "unknown.js"):
            bad_resp = self.client.get(f"/static/{bad}", environ_base={"REMOTE_ADDR": "127.0.0.1"})
            self.assertEqual(bad_resp.status_code, 404)

    def test_e2ee_scaffolding_removed_and_subnet_prefix_exposed(self):
        pair_resp = self.client.post(
            "/pair",
            json={
                "pin": "A7K9M2",
                "device_id": "subnet-dev-1",
                "device_name": "Pixel 9",
                "role": "admin",
            },
            environ_base={"REMOTE_ADDR": "192.168.1.40"},
        )
        self.assertEqual(pair_resp.status_code, 200)
        pair_json = pair_resp.get_json()
        self.assertNotIn("e2ee_enabled", pair_json)
        self.assertNotIn("only_e2ee", pair_json)
        tok = pair_json["token"]

        mocked_adapters = [
            {
                "name": "Wi-Fi",
                "ip": "192.168.4.25",
                "broadcast": "192.168.7.255",
                "subnet_prefix": 22,
            }
        ]
        with patch("server.routes_mobile.detect_adapters", return_value=mocked_adapters), \
             patch("server.routes_web.detect_adapters", return_value=mocked_adapters), \
             patch.object(
                 runtime_state,
                 "get_network_snapshot",
                 return_value={
                     "active_ip": "192.168.4.25",
                     "active_port": 5000,
                     "active_use_https": True,
                     "adapter_name": "Wi-Fi",
                     "ip_changed": False,
                     "new_detected_ip": "",
                     "adapters": mocked_adapters,
                     "selected_adapter": mocked_adapters[0],
                 },
             ):
            status_resp = self.client.get(
                "/status",
                headers={
                    "Authorization": f"Bearer {tok}",
                    "X-LazyAssistant-Device-Id": "subnet-dev-1",
                },
                environ_base={"REMOTE_ADDR": "192.168.4.50"},
            )
            self.assertEqual(status_resp.status_code, 200)
            st = status_resp.get_json()
            self.assertNotIn("e2ee_enabled", st)
            self.assertNotIn("only_e2ee", st)
            self.assertEqual(st["subnet_prefix"], 22)

            web_state = self.client.get("/api/web/state", environ_base={"REMOTE_ADDR": "127.0.0.1"}).get_json()
            self.assertEqual(web_state["subnet_prefix"], 22)
            self.assertEqual(web_state["adapters"][0]["subnet_prefix"], 22)
            admin_qr = json.loads(web_state["admin_qr"])
            self.assertEqual(admin_qr["subnet_prefix"], 22)

        # AdapterManager._clamp_prefix clamps invalid values cleanly
        from server.network import AdapterManager
        self.assertEqual(AdapterManager._clamp_prefix(22), 22)
        self.assertEqual(AdapterManager._clamp_prefix(0), 24)
        self.assertEqual(AdapterManager._clamp_prefix(33), 24)
        self.assertEqual(AdapterManager._clamp_prefix("bad"), 24)

    def test_signed_update_manifest_verification_and_web_api(self):
        import base64
        import hashlib
        import secrets
        import urllib.error
        from server import updates as server_updates

        # Deterministic Ed25519 signer (works even in minimal stdlib-only Python CI/containers)
        seed = secrets.token_bytes(32)
        h_seed = hashlib.sha512(seed).digest()
        a_scalar = int.from_bytes(h_seed[:32], "little")
        a_scalar &= (1 << 254) - 8
        a_scalar |= 1 << 254
        prefix_bytes = h_seed[32:]
        pub_bytes = server_updates._ed_encode_point(
            server_updates._ed_scalarmult(server_updates._ED25519_B, a_scalar)
        )
        pub_b64 = base64.b64encode(pub_bytes).decode("ascii")

        def _sign(manifest_obj):
            payload = dict(manifest_obj)
            msg = server_updates.canonical_manifest_bytes(payload)
            r = int.from_bytes(hashlib.sha512(prefix_bytes + msg).digest(), "little") % server_updates._ED25519_L
            r_bytes = server_updates._ed_encode_point(
                server_updates._ed_scalarmult(server_updates._ED25519_B, r)
            )
            k = int.from_bytes(hashlib.sha512(r_bytes + pub_bytes + msg).digest(), "little") % server_updates._ED25519_L
            s = (r + k * a_scalar) % server_updates._ED25519_L
            sig = r_bytes + s.to_bytes(32, "little")
            payload["signature"] = base64.b64encode(sig).decode("ascii")
            return payload

        # Cross-check pure-Python Ed25519 verifier against RFC 8032 Vector 1
        rfc_sk = bytes.fromhex("9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60")
        rfc_pk = bytes.fromhex("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a")
        rfc_sig = bytes.fromhex(
            "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e06522490155"
            "5fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b"
        )
        self.assertEqual(len(rfc_sk), 32)
        server_updates._ed25519_verify_pure(rfc_pk, rfc_sig, b"")

        plat_key = server_updates.get_platform_artifact_key()
        artifact_bytes = b"lazy-assistant-installer-binary-payload"
        artifact_path = os.path.join(self._tmpdir.name, "installer.bin")
        with open(artifact_path, "wb") as f:
            f.write(artifact_bytes)
        good_sha = hashlib.sha256(artifact_bytes).hexdigest()

        # SHA-256 verification utility
        self.assertEqual(server_updates.verify_artifact_sha256(artifact_path, good_sha), good_sha)
        with self.assertRaises(ValueError):
            server_updates.verify_artifact_sha256(artifact_path, "0" * 64)

        # Semantic version comparisons reject downgrades and equal versions
        self.assertTrue(server_updates.is_newer_version("1.0.5", "1.0.4"))
        self.assertTrue(server_updates.is_newer_version("1.1.0-beta.1", "1.0.4"))
        self.assertTrue(server_updates.is_newer_version("1.1.0", "1.1.0-beta.1"))
        self.assertFalse(server_updates.is_newer_version("1.0.4", "1.0.4"))
        self.assertFalse(server_updates.is_newer_version("1.0.3", "1.0.4"))
        self.assertFalse(server_updates.is_newer_version("1.0.4-rc.1", "1.0.4"))

        csrf_headers = {"X-CSRF-Token": runtime_state.dashboard_csrf_token}
        cfg_resp = self.client.post(
            "/api/web/updates/config",
            json={
                "channel": "stable",
                "policy": "notify",
                "manifest_url": "https://downloads.example.invalid/latest.json",
                "public_key": pub_b64,
            },
            headers=csrf_headers,
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(cfg_resp.status_code, 200)
        self.assertTrue(cfg_resp.get_json()["updates"]["has_public_key"])

        # Non-HTTPS URL rejected
        bad_url_resp = self.client.post(
            "/api/web/updates/config",
            json={"manifest_url": "http://insecure.example.invalid/latest.json"},
            headers=csrf_headers,
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(bad_url_resp.status_code, 400)

        srv_parts = [int(p) for p in SERVER_VERSION.split("-")[0].split(".")]
        next_ver = f"{srv_parts[0]}.{srv_parts[1]}.{srv_parts[2] + 1}"
        split_ver = f"{srv_parts[0]}.{srv_parts[1]}.{srv_parts[2] + 2}"

        # 1. Valid signed newer stable manifest succeeds
        signed_105 = _sign({
            "version": next_ver,
            "api_version": 1,
            "min_android_version_code": 4,
            "channel": "stable",
            "published_at": "2026-11-25T12:00:00Z",
            "release_notes": "Signed update flow.",
            "artifacts": {
                plat_key: {
                    "url": "https://downloads.example.invalid/LazyAssistantServer.exe",
                    "sha256": good_sha,
                }
            },
        })
        with patch.object(
            server_updates.UpdateChecker,
            "_fetch_manifest_bytes",
            return_value=json.dumps(signed_105).encode("utf-8"),
        ):
            chk_resp = self.client.post(
                "/api/web/updates/check",
                headers=csrf_headers,
                environ_base={"REMOTE_ADDR": "127.0.0.1"},
            )
        self.assertEqual(chk_resp.status_code, 200)
        up_state = chk_resp.get_json()["updates"]
        self.assertEqual(up_state["status"], "update_available")
        self.assertTrue(up_state["update_available"])
        self.assertEqual(up_state["available_update"]["version"], next_ver)

        # Paired mobile device sees update_available summary in /status
        cdata = config_store.load_clients()
        cdata["devices"]["upd-dev-1"] = {
            "device_id": "upd-dev-1",
            "name": "PixelUpd",
            "role": "admin",
            "token": "tok_upd_1",
            "paired_at": 1.0,
        }
        cdata["devices"]["upd-guest-1"] = {
            "device_id": "upd-guest-1",
            "name": "GuestUpd",
            "role": "guest",
            "token": "tok_upd_guest",
            "paired_at": 1.0,
        }
        config_store.save_clients(cdata)
        mob_status = self.client.get(
            "/status",
            headers={"Authorization": "Bearer tok_upd_1", "X-LazyAssistant-Device-Id": "upd-dev-1"},
            environ_base={"REMOTE_ADDR": "192.168.1.40"},
        ).get_json()
        self.assertEqual(mob_status["update_available"]["version"], next_ver)

        # Guest device cannot trigger POST /updates/check (403); admin device gets 200 summary
        guest_upd_resp = self.client.post(
            "/updates/check",
            headers={"Authorization": "Bearer tok_upd_guest", "X-LazyAssistant-Device-Id": "upd-guest-1"},
            environ_base={"REMOTE_ADDR": "192.168.1.40"},
        )
        self.assertEqual(guest_upd_resp.status_code, 403)

        with patch.object(
            server_updates.UpdateChecker,
            "_fetch_manifest_bytes",
            return_value=json.dumps(signed_105).encode("utf-8"),
        ):
            admin_upd_resp = self.client.post(
                "/updates/check",
                headers={"Authorization": "Bearer tok_upd_1", "X-LazyAssistant-Device-Id": "upd-dev-1"},
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
        self.assertEqual(admin_upd_resp.status_code, 200)
        admin_upd_json = admin_upd_resp.get_json()
        self.assertEqual(admin_upd_json["status"], "update_available")
        self.assertEqual(admin_upd_json["update_available"]["version"], next_ver)

        # 2. Tampered manifest fails Ed25519 signature verification
        tampered = dict(signed_105)
        tampered["version"] = "9.9.9"
        with patch.object(
            server_updates.UpdateChecker,
            "_fetch_manifest_bytes",
            return_value=json.dumps(tampered).encode("utf-8"),
        ):
            tamper_resp = self.client.post(
                "/api/web/updates/check",
                headers=csrf_headers,
                environ_base={"REMOTE_ADDR": "127.0.0.1"},
            ).get_json()["updates"]
        self.assertEqual(tamper_resp["status"], "error")
        self.assertFalse(tamper_resp["update_available"])
        self.assertIn("signature verification failed", tamper_resp["error"])

        # 3. Signed downgrade is ignored (status=up_to_date)
        signed_downgrade = _sign({
            "version": "0.0.1",
            "channel": "stable",
            "artifacts": {plat_key: {"url": "https://downloads.example.invalid/old.exe", "sha256": good_sha}},
        })
        with patch.object(
            server_updates.UpdateChecker,
            "_fetch_manifest_bytes",
            return_value=json.dumps(signed_downgrade).encode("utf-8"),
        ):
            down_resp = self.client.post(
                "/api/web/updates/check",
                headers=csrf_headers,
                environ_base={"REMOTE_ADDR": "127.0.0.1"},
            ).get_json()["updates"]
        self.assertEqual(down_resp["status"], "up_to_date")
        self.assertFalse(down_resp["update_available"])

        # 4. Offline network error does not raise and sets status='offline'
        with patch.object(
            server_updates.UpdateChecker,
            "_fetch_manifest_bytes",
            side_effect=urllib.error.URLError("offline"),
        ):
            off_resp = self.client.post(
                "/api/web/updates/check",
                headers=csrf_headers,
                environ_base={"REMOTE_ADDR": "127.0.0.1"},
            ).get_json()["updates"]
        self.assertEqual(off_resp["status"], "offline")

        # 5. Windows server artifact_url resolves to .exe while mobile summary URL resolves to .apk
        signed_split = _sign({
            "version": split_ver,
            "api_version": 1,
            "min_android_version_code": 9,
            "channel": "stable",
            "release_notes": "Split platform binaries.",
            "artifacts": {
                "win-x64": {
                    "url": f"https://github.com/isattil4/LazyAssistant_Updates/releases/tag/v{split_ver}",
                    "sha256": good_sha,
                }
            },
            "android": {
                "versionName": split_ver,
                "versionCode": 9,
                "url": f"https://github.com/isattil4/LazyAssistant_Updates/releases/download/v{split_ver}/LazyAssistant-v{split_ver}.apk",
                "sha256": good_sha,
            },
        })
        with patch.object(server_updates, "get_platform_artifact_key", return_value="win-x64"):
            with patch.object(
                server_updates.UpdateChecker,
                "_fetch_manifest_bytes",
                return_value=json.dumps(signed_split).encode("utf-8"),
            ):
                win_resp = self.client.post(
                    "/api/web/updates/check",
                    headers=csrf_headers,
                    environ_base={"REMOTE_ADDR": "127.0.0.1"},
                ).get_json()["updates"]
        self.assertEqual(
            win_resp["available_update"]["artifact_url"],
            f"https://github.com/isattil4/LazyAssistant_Updates/releases/download/v{split_ver}/LazyAssistantSetup.exe",
        )
        mobile_summary = server_updates.update_checker.get_mobile_update_summary()
        self.assertEqual(
            mobile_summary["url"],
            f"https://github.com/isattil4/LazyAssistant_Updates/releases/download/v{split_ver}/LazyAssistant-v{split_ver}.apk",
        )
        self.assertEqual(
            mobile_summary["exe_url"],
            f"https://github.com/isattil4/LazyAssistant_Updates/releases/download/v{split_ver}/LazyAssistantSetup.exe",
        )

    def test_version_files_consistency_and_bump_script(self):
        import re
        import shutil
        from pathlib import Path

        root = Path(__file__).resolve().parent.parent
        version_meta = json.loads((root / "version.json").read_text(encoding="utf-8"))
        android_ver = version_meta["android"]["versionName"]
        android_code = int(version_meta["android"]["versionCode"])
        server_ver = version_meta["server"]["version"]

        self.assertEqual(SERVER_VERSION, server_ver)

        # Verify installer.iss, version_info.txt, server/config.py, and app/build.gradle.kts match version.json
        iss_text = (root / "installer.iss").read_text(encoding="utf-8")
        self.assertIn(f'#define MyAppVersion "{server_ver}"', iss_text)

        vi_text = (root / "version_info.txt").read_text(encoding="utf-8")
        m_parts = server_ver.split("-")[0].split(".")
        self.assertIn(f"filevers=({m_parts[0]}, {m_parts[1]}, {m_parts[2]}, 0)", vi_text)
        self.assertIn(f"StringStruct('FileVersion', '{m_parts[0]}.{m_parts[1]}.{m_parts[2]}.0')", vi_text)

        gradle_text = (root / "app" / "build.gradle.kts").read_text(encoding="utf-8")
        self.assertIn('rootProject.file("version.json")', gradle_text)
        self.assertIsNotNone(re.search(rf'resolvedVersionCode\s*=.*\?:\s*{android_code}\b', gradle_text))
        self.assertIn(f'"{android_ver}"', gradle_text)

        # Exercise scripts/bump_version.py in an isolated temp workspace
        sys.path.insert(0, str(root / "scripts"))
        try:
            import bump_version
        finally:
            sys.path.pop(0)

        with tempfile.TemporaryDirectory() as tmp:
            tmp_root = Path(tmp)
            (tmp_root / "app").mkdir()
            (tmp_root / "server").mkdir()
            for rel in ("version.json", "version_info.txt", "installer.iss", "app/build.gradle.kts", "server/config.py"):
                shutil.copy2(root / rel, tmp_root / rel)

            # 1. Android-only bump increments versionCode and leaves server untouched
            res_app = bump_version.apply_version_updates(tmp_root, android_version="1.1.0")
            self.assertEqual(res_app["android"]["versionName"], "1.1.0")
            self.assertEqual(res_app["android"]["versionCode"], android_code + 1)
            self.assertEqual(res_app["server"]["version"], server_ver)

            # 2. Server-only bump updates config.py, version_info.txt, installer.iss and leaves Android untouched
            res_srv = bump_version.apply_version_updates(tmp_root, server_version="2.3.4")
            self.assertEqual(res_srv["server"]["version"], "2.3.4")
            self.assertEqual(res_srv["android"]["versionName"], "1.1.0")
            self.assertEqual(res_srv["android"]["versionCode"], android_code + 1)
            self.assertIn('#define MyAppVersion "2.3.4"', (tmp_root / "installer.iss").read_text(encoding="utf-8"))
            self.assertIn("filevers=(2, 3, 4, 0)", (tmp_root / "version_info.txt").read_text(encoding="utf-8"))
            self.assertIn('_DEFAULT_SERVER_VERSION = "2.3.4"', (tmp_root / "server" / "config.py").read_text(encoding="utf-8"))
            self.assertIn(f'?: {android_code + 1}', (tmp_root / "app" / "build.gradle.kts").read_text(encoding="utf-8"))
            self.assertIn('?: "1.1.0"', (tmp_root / "app" / "build.gradle.kts").read_text(encoding="utf-8"))

    def test_server_id_persistence_exposure_and_discovery_burst(self):
        import time
        from server.auth import verify_qr_signature
        from server.config import ConfigStore, RuntimeState, cli_args
        from server.network import NetworkDiscoveryService

        # 1. Fresh settings generate a stable server_id that survives reload in a new RuntimeState
        with tempfile.TemporaryDirectory() as tmp:
            store1 = ConfigStore(os.path.join(tmp, "clients.json"), os.path.join(tmp, "settings.json"))
            rs1 = RuntimeState(cli_args, store1)
            self.assertTrue(bool(rs1.server_id))
            self.assertGreaterEqual(len(rs1.server_id), 16)

            store2 = ConfigStore(os.path.join(tmp, "clients.json"), os.path.join(tmp, "settings.json"))
            rs2 = RuntimeState(cli_args, store2)
            self.assertEqual(rs1.server_id, rs2.server_id)

        # 2. /health, /status, /pair, /api/web/state, and QR payloads expose matching server_id;
        #    /pair and authenticated /status issue discovery_key for encrypted UDP auto-reconnect.
        expected_sid = runtime_state.server_id
        self.assertTrue(bool(expected_sid))

        health_json = self.client.get("/health", environ_base={"REMOTE_ADDR": "192.168.1.55"}).get_json()
        self.assertEqual(health_json["server_id"], expected_sid)
        self.assertNotIn("discovery_key", health_json)

        pair_resp = self.client.post(
            "/pair",
            json={"pin": "A7K9M2", "device_id": "sid-dev-1", "device_name": "PixelSid"},
            environ_base={"REMOTE_ADDR": "192.168.1.55"},
        )
        self.assertEqual(pair_resp.status_code, 200)
        pair_json = pair_resp.get_json()
        self.assertEqual(pair_json["server_id"], expected_sid)
        self.assertEqual(len(pair_json.get("discovery_key", "")), 64)

        status_json = self.client.get(
            "/status",
            headers={"Authorization": f"Bearer {pair_json['token']}", "X-LazyAssistant-Device-Id": "sid-dev-1"},
            environ_base={"REMOTE_ADDR": "192.168.1.55"},
        ).get_json()
        self.assertEqual(status_json["server_id"], expected_sid)
        self.assertEqual(status_json["discovery_key"], pair_json["discovery_key"])

        web_state = self.client.get("/api/web/state", environ_base={"REMOTE_ADDR": "127.0.0.1"}).get_json()
        self.assertEqual(web_state["server_id"], expected_sid)
        admin_qr = json.loads(web_state["admin_qr"])
        guest_qr = json.loads(web_state["guest_qr"])
        self.assertEqual(admin_qr["server_id"], expected_sid)
        self.assertEqual(guest_qr["server_id"], expected_sid)
        self.assertTrue(
            verify_qr_signature(
                admin_qr["role"],
                admin_qr["ts"],
                admin_qr["sig"],
                admin_qr["host"],
                admin_qr["port"],
            )
        )
        self.assertTrue(
            verify_qr_signature(
                guest_qr["role"],
                guest_qr["ts"],
                guest_qr["sig"],
                guest_qr["host"],
                guest_qr["port"],
            )
        )

    def test_encrypted_udp_auto_reconnect_lookup_id_replay_revocation_and_ratelimit(self):
        import time
        from server.auth import revoke_client_by_id
        from server.discovery_crypto import (
            BUCKET_SECONDS,
            DiscoveryLookupCache,
            DiscoveryRateLimiter,
            DiscoveryReplayCache,
            compute_lookup_id,
            decode_discovery_key,
            decrypt_reply,
            encrypt_probe,
        )
        from server.network import NetworkDiscoveryService

        pair_resp = self.client.post(
            "/pair",
            json={"pin": "A7K9M2", "device_id": "enc-udp-dev-1", "device_name": "PixelEnc"},
            environ_base={"REMOTE_ADDR": "192.168.1.60"},
        )
        self.assertEqual(pair_resp.status_code, 200)
        pair_json = pair_resp.get_json()
        key_bytes = decode_discovery_key(pair_json["discovery_key"])
        self.assertIsNotNone(key_bytes)

        lcache = DiscoveryLookupCache()
        rcache = DiscoveryReplayCache()
        limiter = DiscoveryRateLimiter(per_ip_limit=10, global_limit=50)

        now_sec = float(int(time.time()))
        nonce1 = b"\x01" * 12
        probe1 = encrypt_probe(key_bytes, ts_ms=int(now_sec * 1000), nonce=nonce1)
        expected_lid = compute_lookup_id(key_bytes, int(now_sec // BUCKET_SECONDS))
        self.assertEqual(probe1[:8], expected_lid)

        # 1. Valid encrypted probe yields valid encrypted unicast reply echoing nonce1 & server_id
        reply1 = NetworkDiscoveryService.handle_encrypted_probe_packet(
            probe1, "10.0.0.50", now=now_sec, lookup_cache=lcache, replay_cache=rcache, rate_limiter=limiter
        )
        self.assertIsNotNone(reply1)
        parsed_reply = decrypt_reply(reply1, key_bytes, expected_lid, nonce1)
        self.assertIsNotNone(parsed_reply)
        self.assertEqual(parsed_reply["server_id"], runtime_state.server_id)
        self.assertEqual(parsed_reply["port"], runtime_state.port)

        # 2. Replay with same (device_id, nonce) is rejected
        self.assertIsNone(
            NetworkDiscoveryService.handle_encrypted_probe_packet(
                probe1, "10.0.0.50", now=now_sec + 1.0, lookup_cache=lcache, replay_cache=rcache, rate_limiter=limiter
            )
        )

        # 3. Bucket boundary clock skew (+/- 1 bucket within replay window) still succeeds
        nonce2 = b"\x02" * 12
        skew_ts = (int(now_sec // BUCKET_SECONDS) - 1) * BUCKET_SECONDS + (BUCKET_SECONDS - 10)
        if abs(now_sec - skew_ts) <= 290:
            probe_prev_bucket = encrypt_probe(key_bytes, ts_ms=int(skew_ts * 1000), nonce=nonce2)
            skew_lid = probe_prev_bucket[:8]
            reply2 = NetworkDiscoveryService.handle_encrypted_probe_packet(
                probe_prev_bucket, "10.0.0.50", now=now_sec, lookup_cache=lcache, replay_cache=rcache, rate_limiter=limiter
            )
            self.assertIsNotNone(reply2)
            self.assertIsNotNone(decrypt_reply(reply2, key_bytes, skew_lid, nonce2))

        # 4. Tampered lookup_id or ciphertext is dropped
        tampered = bytearray(encrypt_probe(key_bytes, ts_ms=int(now_sec * 1000), nonce=b"\x03" * 12))
        tampered[0] ^= 0xFF
        self.assertIsNone(
            NetworkDiscoveryService.handle_encrypted_probe_packet(
                bytes(tampered), "10.0.0.50", now=now_sec, lookup_cache=lcache, replay_cache=rcache, rate_limiter=limiter
            )
        )

        # 5. Stale timestamp (> 300s) is dropped
        stale_probe = encrypt_probe(key_bytes, ts_ms=int((now_sec - 400) * 1000), nonce=b"\x04" * 12)
        self.assertIsNone(
            NetworkDiscoveryService.handle_encrypted_probe_packet(
                stale_probe, "10.0.0.50", now=now_sec, lookup_cache=lcache, replay_cache=rcache, rate_limiter=limiter
            )
        )

        # 6. Plaintext legacy probe is dropped immediately
        self.assertIsNone(
            NetworkDiscoveryService.handle_encrypted_probe_packet(
                b"LAZYASS_DISCOVERY_PING", "10.0.0.50", now=now_sec, lookup_cache=lcache, replay_cache=rcache, rate_limiter=limiter
            )
        )

        # 7. Revoking device invalidates discovery_key immediately
        revoke_client_by_id("enc-udp-dev-1")
        probe_after_revoke = encrypt_probe(key_bytes, ts_ms=int(now_sec * 1000), nonce=b"\x05" * 12)
        self.assertIsNone(
            NetworkDiscoveryService.handle_encrypted_probe_packet(
                probe_after_revoke, "10.0.0.50", now=now_sec, lookup_cache=lcache, replay_cache=rcache, rate_limiter=limiter
            )
        )

        # 8. Rate limiter drops floods from same IP
        tight_limiter = DiscoveryRateLimiter(per_ip_limit=2, global_limit=10)
        self.assertTrue(tight_limiter.allow("10.0.0.99", now=1000.0))
        self.assertTrue(tight_limiter.allow("10.0.0.99", now=1000.1))
        self.assertFalse(tight_limiter.allow("10.0.0.99", now=1000.2))

    def test_security_guest_autopair_blocked_and_admin_qr_excludes_master_token(self):
        # 1. Guest auto-pair with pin "", "0000", "guest", or role="guest" without QR sig is blocked
        for bad_body in (
            {"pin": "", "role": "guest", "device_id": "rogue-1"},
            {"pin": "0000", "role": "guest", "device_id": "rogue-2"},
            {"pin": "guest", "role": "guest", "device_id": "rogue-3"},
        ):
            r = self.raw_client.post("/pair", json=bad_body, environ_base={"REMOTE_ADDR": "192.168.1.77"})
            self.assertEqual(r.status_code, 401)

        # 2. Admin QR does NOT embed master auth_token, but allows pairing via sig for a revocable device token
        state_json = self.raw_client.get("/api/web/state", environ_base={"REMOTE_ADDR": "127.0.0.1"}).get_json()
        admin_qr = json.loads(state_json["admin_qr"])
        self.assertNotIn("token", admin_qr)
        self.assertTrue(admin_qr["sig"])

        pair_res = self.raw_client.post(
            "/pair",
            json={
                "device_id": "qr-admin-dev",
                "device_name": "QR Admin",
                "role": "admin",
                "host": admin_qr["host"],
                "port": admin_qr["port"],
                "ts": admin_qr["ts"],
                "sig": admin_qr["sig"],
                "cert_fp": admin_qr.get("cert_fp", ""),
            },
            environ_base={"REMOTE_ADDR": "192.168.1.78"},
        )
        self.assertEqual(pair_res.status_code, 200)
        paired = pair_res.get_json()
        self.assertEqual(paired["role"], "admin")
        self.assertNotEqual(paired["token"], runtime_state.auth_token)

    def test_security_pair_rate_limiter_blocks_pin_bruteforce(self):
        attacker_ip = "192.168.1.222"
        for i in range(5):
            r = self.raw_client.post(
                "/pair",
                json={"pin": f"999{i}", "device_id": f"bf-{i}"},
                environ_base={"REMOTE_ADDR": attacker_ip},
            )
            self.assertEqual(r.status_code, 401)

        # 6th attempt even with valid admin PIN is blocked with 429 during cooldown
        blocked = self.raw_client.post(
            "/pair",
            json={"pin": "A7K9M2", "device_id": "bf-valid"},
            environ_base={"REMOTE_ADDR": attacker_ip},
        )
        self.assertEqual(blocked.status_code, 429)
        self.assertIn("Retry-After", blocked.headers)

    def test_security_admin_pin_rejected_as_qr_hmac_secret_and_expired_qr_rejected(self):
        from server.auth import compute_qr_hmac, verify_qr_signature

        ts_ms = int(time.time() * 1000)
        forged_with_pin = compute_qr_hmac("192.168.1.10", 5000, "admin", ts_ms, runtime_state.admin_pin)
        self.assertFalse(verify_qr_signature("admin", ts_ms, forged_with_pin, "192.168.1.10", 5000))

        # Expired QR timestamp (older than QR_MAX_AGE_SECONDS = 600s) is rejected even with valid master token
        stale_ts_ms = int((time.time() - 700.0) * 1000)
        stale_sig = compute_qr_hmac("192.168.1.10", 5000, "admin", stale_ts_ms, runtime_state.auth_token)
        self.assertFalse(verify_qr_signature("admin", stale_ts_ms, stale_sig, "192.168.1.10", 5000))

        # Bound cert_fp v=2 signature succeeds when matching and fails when mismatched
        fp = "ab" * 32
        sig_v2 = compute_qr_hmac("192.168.1.10", 5000, "admin", ts_ms, runtime_state.auth_token, cert_fp=fp)
        self.assertTrue(verify_qr_signature("admin", ts_ms, sig_v2, "192.168.1.10", 5000, cert_fp=fp))
        self.assertFalse(verify_qr_signature("admin", ts_ms, sig_v2, "192.168.1.10", 5000, cert_fp="cd" * 32))

    def test_security_remote_tls_required_when_tls_serving(self):
        runtime_state.set_tls_serving(True)

        # Remote cleartext HTTP rejected with 426 on /health, /pair, and /status
        r_health = self.raw_client.get(
            "/health",
            environ_base={"REMOTE_ADDR": "192.168.1.50", "wsgi.url_scheme": "http"},
        )
        self.assertEqual(r_health.status_code, 426)

        r_pair = self.raw_client.post(
            "/pair",
            json={"pin": "A7K9M2"},
            environ_base={"REMOTE_ADDR": "192.168.1.50", "wsgi.url_scheme": "http"},
        )
        self.assertEqual(r_pair.status_code, 426)

        r_status = self.client.get(
            "/status",
            headers={"Authorization": f"Bearer {runtime_state.auth_token}"},
            environ_base={"REMOTE_ADDR": "192.168.1.50", "wsgi.url_scheme": "http"},
        )
        self.assertEqual(r_status.status_code, 426)

        # Remote HTTPS succeeds
        r_https = self.client.get(
            "/status",
            headers={"Authorization": f"Bearer {runtime_state.auth_token}"},
            environ_base={"REMOTE_ADDR": "192.168.1.50", "wsgi.url_scheme": "https", "LAZYASS_TLS": "1"},
        )
        self.assertEqual(r_https.status_code, 200)

        # Localhost web dashboard remains accessible on HTTP
        r_web = self.raw_client.get(
            "/api/web/state",
            environ_base={"REMOTE_ADDR": "127.0.0.1", "wsgi.url_scheme": "http"},
        )
        self.assertEqual(r_web.status_code, 200)

        # Verify CustomWSGIRequestHandler.make_environ (used by Werkzeug) marks TLS connections as HTTPS
        captured_server = {}

        class _FakeBaseWSGIServer:
            def __init__(self, host_arg, port_arg, app_arg, handler=None):
                self.ssl_context = None
                self._handler_cls = handler
                captured_server["server"] = self

            def serve_forever(self):
                pass

        class _FakeWerkzeugHandler:
            def setup(self):
                self.connection = self.request

            def make_environ(self):
                return {"wsgi.url_scheme": "http"}

            def get_environ(self):
                return {"wsgi.url_scheme": "http"}

        fake_werkzeug = types.ModuleType("werkzeug")
        fake_serving = types.ModuleType("werkzeug.serving")
        fake_serving.ThreadedWSGIServer = _FakeBaseWSGIServer
        fake_serving.WSGIRequestHandler = _FakeWerkzeugHandler
        fake_werkzeug.serving = fake_serving

        class _FakeTlsSocket:
            def setsockopt(self, *args):
                pass

            def cipher(self):
                return ("TLS_AES_256_GCM_SHA384", "TLSv1.3", 256)

        class _FakePlainSocket:
            def setsockopt(self, *args):
                pass

        with patch.dict(sys.modules, {"werkzeug": fake_werkzeug, "werkzeug.serving": fake_serving}):
            import server.network as srv_net

            srv_net.run_dual_server(srv_net.runtime_state, "127.0.0.1", 5000, ssl_ctx=object())

        srv_inst = captured_server["server"]
        handler_cls = srv_inst._handler_cls

        tls_handler = handler_cls.__new__(handler_cls)
        tls_handler.server = srv_inst
        tls_handler.request = _FakeTlsSocket()
        tls_handler.setup()
        tls_env = tls_handler.make_environ()
        self.assertEqual(tls_env["wsgi.url_scheme"], "https")
        self.assertEqual(tls_env["LAZYASS_TLS"], "1")
        self.assertEqual(tls_env["LAZYASS_TLS_REQUIRED"], "1")

        plain_handler = handler_cls.__new__(handler_cls)
        plain_handler.server = srv_inst
        plain_handler.request = _FakePlainSocket()
        plain_handler.setup()
        plain_env = plain_handler.make_environ()
        self.assertEqual(plain_env["wsgi.url_scheme"], "http")
        self.assertEqual(plain_env["LAZYASS_TLS"], "0")
        self.assertEqual(plain_env["LAZYASS_TLS_REQUIRED"], "1")

        # Passing the exact Werkzeug make_environ fields into remote /health succeeds over TLS and rejects HTTP
        runtime_state.set_tls_serving(True)
        tls_env["REMOTE_ADDR"] = "192.168.100.32"
        plain_env["REMOTE_ADDR"] = "192.168.100.32"
        self.assertEqual(self.raw_client.get("/health", environ_base=tls_env).status_code, 200)
        self.assertEqual(self.raw_client.get("/health", environ_base=plain_env).status_code, 426)

    def test_security_vlc_ssrf_overrides_ignored_and_cli_password_omitted(self):
        runtime_state.set_vlc_config(8080, "real_vlc_secret")
        captured_calls = []

        def fake_fetch(subpath, params=None, vlc_port=8080, vlc_pass="", conn=None):
            captured_calls.append((subpath, vlc_port, vlc_pass))
            return {"state": "paused"}, 200

        with patch("server.vlc._fetch_vlc_http", side_effect=fake_fetch):
            res = self.client.get(
                "/vlc/status?vlc_port=5000&vlc_password=attacker_pw",
                headers={
                    "Authorization": f"Bearer {runtime_state.auth_token}",
                    "X-VLC-Port": "6379",
                    "X-VLC-Password": "ssrf_pw",
                },
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
        self.assertEqual(res.status_code, 200)
        self.assertEqual(captured_calls, [("status.json", 8080, "real_vlc_secret")])

        # launch_vlc must configure vlcrc instead of passing --http-password= on CLI args
        vlcrc_path = os.path.join(self._tmpdir.name, "vlcrc")
        with patch("server.vlc_desktop.get_vlcrc_path", return_value=vlcrc_path), patch(
            "server.vlc_desktop._find_vlc_executable", return_value=["/usr/bin/vlc"]
        ), patch(
            "server.vlc_desktop.subprocess.Popen", return_value=types.SimpleNamespace(pid=999)
        ) as mock_popen, patch(
            "server.vlc_desktop.check_vlc_http_running", return_value=True
        ), patch(
            "server.vlc_desktop.bring_vlc_window_to_front", return_value=True
        ), patch.object(server_vlc.vlc_event_broker, "notify_command"):
            launch_res = server_vlc.launch_vlc(vlc_port=8080, vlc_pass="super_secret_vlc")
        self.assertTrue(launch_res["launched"])
        popen_args = mock_popen.call_args.args[0]
        self.assertFalse(any("--http-password" in str(a) for a in popen_args))
        with open(vlcrc_path, "r", encoding="utf-8") as vf:
            self.assertIn("http-password=super_secret_vlc", vf.read())

    def test_security_web_dashboard_dns_rebinding_rejected(self):
        # Localhost request with spoofed Host header must be rejected with 403
        r_index = self.raw_client.get(
            "/",
            headers={"Host": "evil.attacker.com:5000"},
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(r_index.status_code, 403)

        r_api = self.raw_client.get(
            "/api/web/state",
            headers={"Host": "rebind.local:5000"},
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(r_api.status_code, 403)

    def test_security_hmac_mandatory_nonce_replay_and_query_signing(self):
        from server.auth import compute_request_hmac

        tok = runtime_state.auth_token
        # 1. Authenticated request without HMAC/Nonce headers is rejected with 403
        r_unsigned = self.raw_client.get(
            "/status",
            headers={"Authorization": f"Bearer {tok}"},
            environ_base={"REMOTE_ADDR": "192.168.1.33"},
        )
        self.assertEqual(r_unsigned.status_code, 403)

        # 2. Signed request with query params in canonical order succeeds, and replay with same nonce fails
        ts = str(int(time.time() * 1000))
        nonce = "nonce-unique-1"
        canon_path = "/vlc/command?command=pl_pause&val=1"
        sig = compute_request_hmac(tok, ts, nonce, "GET", canon_path, "")
        headers = {
            "Authorization": f"Bearer {tok}",
            "X-LazyAssistant-Timestamp": ts,
            "X-LazyAssistant-Nonce": nonce,
            "X-LazyAssistant-Signature": sig,
        }
        with patch("server.vlc._fetch_vlc_http", return_value=({"state": "paused"}, 200)):
            r_ok = self.raw_client.get(
                "/vlc/command?val=1&command=pl_pause",
                headers=headers,
                environ_base={"REMOTE_ADDR": "192.168.1.33"},
            )
            self.assertEqual(r_ok.status_code, 200)

            # Replaying exact same nonce must fail with 403
            r_replay = self.raw_client.get(
                "/vlc/command?val=1&command=pl_pause",
                headers=headers,
                environ_base={"REMOTE_ADDR": "192.168.1.33"},
            )
            self.assertEqual(r_replay.status_code, 403)

        # Tampered query param with unused nonce fails signature verification
        headers_tampered = {
            "Authorization": f"Bearer {tok}",
            "X-LazyAssistant-Timestamp": ts,
            "X-LazyAssistant-Nonce": "nonce-unique-2",
            "X-LazyAssistant-Signature": sig,
        }
        r_tamper = self.raw_client.get(
            "/vlc/command?command=volume&val=999",
            headers=headers_tampered,
            environ_base={"REMOTE_ADDR": "192.168.1.33"},
        )
        self.assertEqual(r_tamper.status_code, 403)

    def test_security_settings_private_permissions_and_logs_redact_secrets(self):
        settings_path = config_store.settings_file
        config_store.save_settings({"master_token": "secret_master", "vlc_password": "secret_vlc_pw"})
        if os.name == "posix":
            mode = os.stat(settings_path).st_mode & 0o777
            self.assertEqual(mode, 0o600)

        captured_logs = []

        class _MemHandler(logging.Handler):
            def emit(self, record):
                captured_logs.append(self.format(record))

        from server.config import logger as srv_logger

        mh = _MemHandler()
        srv_logger.addHandler(mh)
        try:
            r_pin = self.raw_client.post(
                "/api/web/pin/randomize",
                headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
                environ_base={"REMOTE_ADDR": "127.0.0.1"},
            )
            self.assertEqual(r_pin.status_code, 200)
            new_pin = r_pin.get_json()["pin"]

            with patch("server.vlc.autoconfig_vlc_lua_http", return_value=("vlc_secret_99", 8080, "/tmp/vlcrc", False)):
                r_vlc = self.raw_client.post(
                    "/api/web/vlc/autoconfig",
                    json={"port": 8080},
                    headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
                    environ_base={"REMOTE_ADDR": "127.0.0.1"},
                )
            self.assertEqual(r_vlc.status_code, 200)

            joined = "\n".join(captured_logs)
            self.assertNotIn(new_pin, joined)
            self.assertNotIn("vlc_secret_99", joined)
        finally:
            srv_logger.removeHandler(mh)

    def test_security_vlc_command_allowlist_and_fail_closed_auth(self):
        captured_calls = []

        def fake_fetch(subpath, params=None, vlc_port=8080, vlc_pass="", conn=None):
            captured_calls.append((subpath, params))
            return {"state": "playing"}, 200

        with patch("server.vlc._fetch_vlc_http", side_effect=fake_fetch):
            # 1. /vlc/status strips query params so VLC cannot execute commands via /vlc/status?command=...
            r_status = self.client.get(
                "/vlc/status?command=in_play&input=file:///etc/passwd",
                headers={"Authorization": f"Bearer {runtime_state.auth_token}"},
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(r_status.status_code, 200)
            self.assertEqual(captured_calls[-1], ("status.json", None))

            # 2. /vlc/command blocks media injection commands and disallowed hotkeys
            for bad_url in (
                "/vlc/command?command=in_play&input=file:///C:/secret.mp4",
                "/vlc/command?command=in_enqueue&input=http://127.0.0.1:8080/internal",
                "/vlc/command?command=addsubtitle&val=/etc/passwd",
                "/vlc/command?command=pl_play&id=5&input=file:///C:/secret.mp4",
                "/vlc/command?command=key&val=quit",
            ):
                r_bad = self.client.get(
                    bad_url,
                    headers={"Authorization": f"Bearer {runtime_state.auth_token}"},
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
                self.assertEqual(r_bad.status_code, 400, f"Expected 400 for {bad_url}")

            # 3. Valid allowlisted playback command succeeds with stripped unexpected params
            r_good = self.client.get(
                "/vlc/command?command=pl_pause&extra=ignored",
                headers={"Authorization": f"Bearer {runtime_state.auth_token}"},
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(r_good.status_code, 200)
            self.assertEqual(captured_calls[-1], ("status.json", {"command": "pl_pause"}))

        # 4. Unauthenticated /status and /events always fail closed with 401 even if auth_token were empty
        orig_token = runtime_state.auth_token
        try:
            runtime_state.set_auth_token("")
            r_unauth = self.raw_client.get(
                "/status",
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(r_unauth.status_code, 401)
        finally:
            runtime_state.set_auth_token(orig_token)

    def test_web_client_role_switch_and_persistent_rename(self):
        cdata = config_store.load_clients()
        cdata["devices"]["role-dev-1"] = {
            "device_id": "role-dev-1",
            "name": "Galaxy Old",
            "role": "guest",
            "token": "tok_role_dev_1",
            "paired_at": 100.0,
        }
        config_store.save_clients(cdata)

        csrf_headers = {"X-CSRF-Token": runtime_state.dashboard_csrf_token}
        # Invalid role -> 400
        r_bad_role = self.client.post(
            "/api/web/clients/role",
            json={"device_id": "role-dev-1", "role": "superuser"},
            headers=csrf_headers,
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(r_bad_role.status_code, 400)

        # Unknown device -> 404
        r_missing = self.client.post(
            "/api/web/clients/role",
            json={"device_id": "does-not-exist", "role": "admin"},
            headers=csrf_headers,
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(r_missing.status_code, 404)

        gen_before = runtime_state.get_device_generation("role-dev-1")
        # Switch guest -> admin
        r_role = self.client.post(
            "/api/web/clients/role",
            json={"device_id": "role-dev-1", "role": "admin"},
            headers=csrf_headers,
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(r_role.status_code, 200)
        self.assertEqual(r_role.get_json()["client"]["role"], "admin")
        self.assertGreater(runtime_state.get_device_generation("role-dev-1"), gen_before)

        # Rename with blank -> 400
        r_bad_name = self.client.post(
            "/api/web/clients/rename",
            json={"device_id": "role-dev-1", "name": "   "},
            headers=csrf_headers,
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(r_bad_name.status_code, 400)

        # Rename persistently
        r_ren = self.client.post(
            "/api/web/clients/rename",
            json={"device_id": "role-dev-1", "name": "Living Room Phone"},
            headers=csrf_headers,
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(r_ren.status_code, 200)
        self.assertEqual(r_ren.get_json()["client"]["name"], "Living Room Phone")
        self.assertTrue(r_ren.get_json()["client"]["custom_name"])

        # Subsequent mobile request advertising a different X-LazyAssistant-Device-Name must NOT overwrite custom name
        r_mob = self.client.get(
            "/status",
            headers={
                "Authorization": "Bearer tok_role_dev_1",
                "X-LazyAssistant-Device-Id": "role-dev-1",
                "X-LazyAssistant-Device-Name": "SM-S928B",
            },
            environ_base={"REMOTE_ADDR": "192.168.1.55"},
        )
        self.assertEqual(r_mob.status_code, 200)
        self.assertEqual(r_mob.get_json()["device_role"], "admin")
        st_web = self.client.get("/api/web/state", environ_base={"REMOTE_ADDR": "127.0.0.1"}).get_json()
        dev_entry = next(c for c in st_web["clients"] if c["device_id"] == "role-dev-1")
        self.assertEqual(dev_entry["name"], "Living Room Phone")
        self.assertTrue(dev_entry["custom_name"])

    def test_guest_vlc_only_policy_toggle_and_enforcement(self):
        cdata = config_store.load_clients()
        cdata["devices"]["pol-admin-1"] = {
            "device_id": "pol-admin-1",
            "name": "AdminPhone",
            "role": "admin",
            "token": "tok_pol_admin",
            "paired_at": 100.0,
        }
        cdata["devices"]["pol-guest-1"] = {
            "device_id": "pol-guest-1",
            "name": "GuestPhone",
            "role": "guest",
            "token": "tok_pol_guest",
            "paired_at": 100.0,
        }
        config_store.save_clients(cdata)

        csrf_headers = {"X-CSRF-Token": runtime_state.dashboard_csrf_token}
        guest_headers = {"Authorization": "Bearer tok_pol_guest", "X-LazyAssistant-Device-Id": "pol-guest-1"}
        admin_headers = {"Authorization": "Bearer tok_pol_admin", "X-LazyAssistant-Device-Id": "pol-admin-1"}

        # Enable guest_vlc_only
        r_pol = self.client.post(
            "/api/web/security/guest-policy",
            json={"guest_vlc_only": True},
            headers=csrf_headers,
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(r_pol.status_code, 200)
        self.assertTrue(r_pol.get_json()["guest_vlc_only"])

        # Visible in web state & mobile /status
        self.assertTrue(self.client.get("/api/web/state", environ_base={"REMOTE_ADDR": "127.0.0.1"}).get_json()["guest_vlc_only"])
        mob_status = self.client.get("/status", headers=guest_headers, environ_base={"REMOTE_ADDR": "192.168.1.60"}).get_json()
        self.assertTrue(mob_status["guest_vlc_only"])

        # Guest blocked from host audio, display brightness, and system media keys
        with patch("server.routes_mobile.set_system_volume", return_value=50), patch(
            "server.routes_mobile.set_system_mute", return_value=True
        ), patch("server.routes_mobile.set_system_brightness"), patch("server.routes_mobile.send_system_media_key"):
            self.assertEqual(
                self.client.post("/audio/volume", json={"volume": 50}, headers=guest_headers, environ_base={"REMOTE_ADDR": "192.168.1.60"}).status_code,
                403,
            )
            self.assertEqual(
                self.client.post("/audio/mute", json={}, headers=guest_headers, environ_base={"REMOTE_ADDR": "192.168.1.60"}).status_code,
                403,
            )
            self.assertEqual(
                self.client.post("/display/brightness", json={"brightness": 60}, headers=guest_headers, environ_base={"REMOTE_ADDR": "192.168.1.60"}).status_code,
                403,
            )
            self.assertEqual(
                self.client.post("/media/play_pause", headers=guest_headers, environ_base={"REMOTE_ADDR": "192.168.1.60"}).status_code,
                403,
            )
            # Admin still allowed
            self.assertEqual(
                self.client.post("/audio/mute", json={}, headers=admin_headers, environ_base={"REMOTE_ADDR": "192.168.1.61"}).status_code,
                200,
            )

        # Guest still retains VLC status/playback access
        with patch("server.vlc._fetch_vlc_http", return_value=({"state": "playing"}, 200)):
            self.assertEqual(
                self.client.get("/vlc/status", headers=guest_headers, environ_base={"REMOTE_ADDR": "192.168.1.60"}).status_code,
                200,
            )

        # Disable policy -> guest regains host mute access
        self.client.post(
            "/api/web/security/guest-policy",
            json={"guest_vlc_only": False},
            headers=csrf_headers,
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        with patch("server.routes_mobile.set_system_mute", return_value=True):
            self.assertEqual(
                self.client.post("/audio/mute", json={"muted": True}, headers=guest_headers, environ_base={"REMOTE_ADDR": "192.168.1.60"}).status_code,
                200,
            )

    def test_power_timer_and_vlc_end_action_mutual_exclusion(self):
        from server.power_controls import get_scheduled_power_state

        headers = {"Authorization": f"Bearer {runtime_state.auth_token}"}
        playing_snap = ({"state": "playing", "length": 120, "time": 10}, 200)
        with patch("server.vlc._fetch_vlc_http", return_value=playing_snap), patch.object(
            server_vlc.vlc_event_broker, "ensure_watching"
        ):
            r_arm = self.client.post(
                "/vlc/end-action",
                json={"action": "sleep", "mode": "after_track", "grace_seconds": 30},
                headers=headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(r_arm.status_code, 200)
            self.assertTrue(server_vlc.get_vlc_end_action_state()["armed"])

        # Scheduling /power/shutdown cancels any armed VLC end-action
        with patch("server.power_controls._sc_run_cmd"):
            r_pwr = self.client.post(
                "/power/shutdown",
                json={"delay": 120},
                headers=headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(r_pwr.status_code, 200)
            self.assertIsNotNone(get_scheduled_power_state())
            self.assertFalse(server_vlc.get_vlc_end_action_state()["armed"])

            # Arming VLC end-action cancels active scheduled power timer
            with patch("server.vlc._fetch_vlc_http", return_value=playing_snap), patch.object(
                server_vlc.vlc_event_broker, "ensure_watching"
            ):
                r_arm2 = self.client.post(
                    "/vlc/end-action",
                    json={"action": "shutdown", "mode": "after_playlist", "grace_seconds": 25},
                    headers=headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
                self.assertEqual(r_arm2.status_code, 200)
            self.assertTrue(server_vlc.get_vlc_end_action_state()["armed"])
            self.assertIsNone(get_scheduled_power_state())
        server_vlc.cancel_vlc_end_action(source_device_id="test_cleanup", quiet_if_idle=True)

    def test_vlc_focus_http_and_close_extra_windows(self):
        csrf_headers = {"X-CSRF-Token": runtime_state.dashboard_csrf_token}
        # 1. Safety guard: refuse to kill VLC windows when http_owner_pid cannot be confirmed
        with patch(
            "server.vlc_desktop.get_vlc_instance_info",
            return_value={
                "vlc_instance_count": 2,
                "vlc_port": 8080,
                "vlc_http_reachable": True,
                "http_owner_pid": None,
                "vlc_instance_warning": "2 VLC windows",
            },
        ):
            r_unsafe = self.client.post(
                "/api/web/vlc/close-extra",
                headers=csrf_headers,
                environ_base={"REMOTE_ADDR": "127.0.0.1"},
            )
            self.assertEqual(r_unsafe.status_code, 409)

        # 2. With http_owner_pid confirmed, only non-owner PID is terminated
        terminated = []
        fake_procs = [
            types.SimpleNamespace(pid=101, terminate=lambda: terminated.append(101)),
            types.SimpleNamespace(pid=202, terminate=lambda: terminated.append(202)),
        ]
        info_sequence = [
            {
                "vlc_instance_count": 2,
                "vlc_port": 8080,
                "vlc_http_reachable": True,
                "http_owner_pid": 101,
                "vlc_instance_warning": "2 VLC windows",
            },
            {
                "vlc_instance_count": 1,
                "vlc_port": 8080,
                "vlc_http_reachable": True,
                "http_owner_pid": 101,
                "vlc_instance_warning": "",
            },
        ]
        with patch("server.vlc_desktop.get_vlc_instance_info", side_effect=info_sequence), patch(
            "server.vlc_desktop._iter_vlc_processes", return_value=fake_procs
        ):
            r_close = self.client.post(
                "/api/web/vlc/close-extra",
                headers=csrf_headers,
                environ_base={"REMOTE_ADDR": "127.0.0.1"},
            )
            self.assertEqual(r_close.status_code, 200)
            data = r_close.get_json()
            self.assertEqual(data["closed_pids"], [202])
            self.assertEqual(data["kept_pid"], 101)
            self.assertEqual(terminated, [202])

        # 3. Focus HTTP VLC targets owner PID; returns 404 when no VLC is running
        with patch(
            "server.vlc_desktop.get_vlc_instance_info",
            return_value={
                "vlc_instance_count": 1,
                "vlc_port": 8080,
                "vlc_http_reachable": True,
                "http_owner_pid": 101,
                "vlc_instance_warning": "",
            },
        ), patch("server.vlc_desktop.bring_vlc_window_to_front", return_value=True) as mock_front:
            r_focus = self.client.post(
                "/api/web/vlc/focus-http",
                headers=csrf_headers,
                environ_base={"REMOTE_ADDR": "127.0.0.1"},
            )
            self.assertEqual(r_focus.status_code, 200)
            self.assertTrue(r_focus.get_json()["focused"])
            mock_front.assert_called_once_with(preferred_pid=101, wait_timeout=1.0)

        with patch(
            "server.vlc_desktop.get_vlc_instance_info",
            return_value={
                "vlc_instance_count": 0,
                "vlc_port": 8080,
                "vlc_http_reachable": False,
                "http_owner_pid": None,
                "vlc_instance_warning": "",
            },
        ), patch("server.vlc_desktop.bring_vlc_window_to_front", return_value=False):
            r_none = self.client.post(
                "/api/web/vlc/focus-http",
                headers=csrf_headers,
                environ_base={"REMOTE_ADDR": "127.0.0.1"},
            )
            self.assertEqual(r_none.status_code, 404)

    def test_web_logs_redaction_tail_and_download(self):
        log_path = os.path.join(self._tmpdir.name, "test_server.log")
        orig_pin = runtime_state.admin_pin
        orig_vlc_port, orig_vlc_pass = runtime_state.get_vlc_config()
        runtime_state.set_admin_pin("K8M4P2")
        runtime_state.set_vlc_config(8080, "vlc_pw_secret_42")
        try:
            sample_lines = [f"2026-12-06 [INFO] Boot line {i}" for i in range(15)]
            sample_lines.append(
                f"2026-12-06 [DEBUG] token={runtime_state.auth_token} pin=K8M4P2 vlc=vlc_pw_secret_42"
            )
            with open(log_path, "w", encoding="utf-8") as fh:
                fh.write("\n".join(sample_lines) + "\n")

            with patch("server.routes_web.LOG_FILE", log_path):
                r_json = self.client.get("/api/web/logs?tail=12", environ_base={"REMOTE_ADDR": "127.0.0.1"})
                self.assertEqual(r_json.status_code, 200)
                payload = r_json.get_json()
                self.assertEqual(payload["total_returned"], 12)
                joined = "\n".join(payload["lines"])
                self.assertNotIn(runtime_state.auth_token, joined)
                self.assertNotIn("K8M4P2", joined)
                self.assertNotIn("vlc_pw_secret_42", joined)
                self.assertIn("[REDACTED]", joined)

                r_dl = self.client.get("/api/web/logs?tail=20&download=1", environ_base={"REMOTE_ADDR": "127.0.0.1"})
                self.assertEqual(r_dl.status_code, 200)
                self.assertIn("attachment;", r_dl.headers.get("Content-Disposition", ""))
                body_txt = (
                    r_dl.get_data(as_text=True)
                    if hasattr(r_dl, "get_data")
                    else b"".join(r_dl.response).decode("utf-8")
                )
                self.assertNotIn("vlc_pw_secret_42", body_txt)
                self.assertIn("[REDACTED]", body_txt)
        finally:
            runtime_state.set_admin_pin(orig_pin)
            runtime_state.set_vlc_config(orig_vlc_port, orig_vlc_pass)

    def test_signed_update_download_verify_and_install(self):
        import base64
        import hashlib
        from server import updates as server_updates

        seed = secrets.token_bytes(32)
        h_seed = hashlib.sha512(seed).digest()
        a_scalar = int.from_bytes(h_seed[:32], "little")
        a_scalar &= (1 << 254) - 8
        a_scalar |= 1 << 254
        prefix_bytes = h_seed[32:]
        pub_bytes = server_updates._ed_encode_point(
            server_updates._ed_scalarmult(server_updates._ED25519_B, a_scalar)
        )
        pub_b64 = base64.b64encode(pub_bytes).decode("ascii")

        def _sign(manifest_obj):
            payload = dict(manifest_obj)
            msg = server_updates.canonical_manifest_bytes(payload)
            r = int.from_bytes(hashlib.sha512(prefix_bytes + msg).digest(), "little") % server_updates._ED25519_L
            r_bytes = server_updates._ed_encode_point(
                server_updates._ed_scalarmult(server_updates._ED25519_B, r)
            )
            k = int.from_bytes(hashlib.sha512(r_bytes + pub_bytes + msg).digest(), "little") % server_updates._ED25519_L
            s = (r + k * a_scalar) % server_updates._ED25519_L
            sig = r_bytes + s.to_bytes(32, "little")
            payload["signature"] = base64.b64encode(sig).decode("ascii")
            return payload

        installer_bytes = b"MZ-FAKE-SIGNED-INSTALLER-PAYLOAD-V105"
        good_sha = hashlib.sha256(installer_bytes).hexdigest()
        plat_key = server_updates.get_platform_artifact_key()

        manifest = _sign(
            {
                "version": "1.0.5",
                "api_version": 1,
                "channel": "stable",
                "published_at": "2026-12-01T10:00:00Z",
                "release_notes": "1-click self updater test.",
                "artifacts": {
                    plat_key: {
                        "url": "https://downloads.example.invalid/LazyAssistantSetup.exe",
                        "sha256": good_sha,
                    }
                },
            }
        )

        checker = server_updates.UpdateChecker(current_version="1.0.4")
        checker.configure(
            channel="stable",
            policy="notify",
            manifest_url="https://downloads.example.invalid/latest.json",
            public_key=pub_b64,
        )

        # No update available yet -> ValueError
        with self.assertRaises(ValueError):
            checker.download_and_install_update()

        snap = checker.check_for_updates(
            force=True,
            fetcher=lambda _u, _t: json.dumps(manifest).encode("utf-8"),
        )
        self.assertEqual(snap["status"], "update_available")

        # Tampered artifact SHA-256 must fail and unlink temp installer
        created_paths = []
        launched = []
        shut_down = []

        def bad_downloader(_url, dest_path, timeout=30.0):
            created_paths.append(dest_path)
            with open(dest_path, "wb") as f:
                f.write(b"TAMPERED_BYTES")

        with self.assertRaises(ValueError):
            checker.download_and_install_update(
                downloader=bad_downloader,
                launcher=lambda p: launched.append(p),
                shutdown_cb=lambda: shut_down.append(True),
            )
        self.assertEqual(launched, [])
        self.assertEqual(shut_down, [])
        self.assertTrue(created_paths and not os.path.exists(created_paths[0]))

        # Valid SHA-256 downloads, verifies, launches installer, and schedules shutdown
        good_paths = []

        def good_downloader(_url, dest_path, timeout=30.0):
            good_paths.append(dest_path)
            with open(dest_path, "wb") as f:
                f.write(installer_bytes)

        res = checker.download_and_install_update(
            downloader=good_downloader,
            launcher=lambda p: launched.append(p),
            shutdown_cb=lambda: shut_down.append(True),
        )
        try:
            self.assertEqual(res["status"], "installing")
            self.assertEqual(res["version"], "1.0.5")
            self.assertEqual(launched, good_paths)
            self.assertEqual(shut_down, [True])
        finally:
            for p in good_paths:
                if os.path.exists(p):
                    os.unlink(p)

        # Web endpoint returns 400 when update_checker has no available update
        with patch.object(server_updates.update_checker, "download_and_install_update", side_effect=ValueError("No verified update")):
            r_inst_err = self.client.post(
                "/api/web/updates/install",
                headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
                environ_base={"REMOTE_ADDR": "127.0.0.1"},
            )
            self.assertEqual(r_inst_err.status_code, 400)

    def test_tray_visual_state_and_quick_actions(self):
        ctrl = server_tray.TrayController(server_port=5000)
        # Idle -> no badge
        badge_idle, title_idle = ctrl._compute_visual_state()
        self.assertIsNone(badge_idle)
        self.assertIn("Port 5000", title_idle)

        # Active client -> green badge
        runtime_state.record_client_activity("tray-dev-1", "Pixel", "192.168.1.50")
        badge_act, title_act = ctrl._compute_visual_state()
        self.assertEqual(badge_act, (16, 185, 129, 255))
        self.assertIn("1 client active", title_act)

        # Armed VLC end-action -> amber badge
        with patch("server.vlc.get_vlc_end_action_state", return_value={"armed": True, "action": "sleep"}):
            badge_vlc, title_vlc = ctrl._compute_visual_state()
            self.assertEqual(badge_vlc, (245, 158, 11, 255))
            self.assertIn("VLC Finish Sleep Armed", title_vlc)

        # Copy Admin PIN & Open Logs Folder actions
        with patch("server.tray.copy_text_to_clipboard", return_value=True) as mock_clip, patch.object(
            ctrl, "notify"
        ) as mock_notify:
            ctrl.copy_admin_pin()
            mock_clip.assert_called_once_with(runtime_state.admin_pin)
            self.assertTrue(mock_notify.called)

        with patch("server.tray.open_folder_in_file_manager", return_value=True) as mock_open:
            ctrl.open_logs_folder()
            self.assertTrue(mock_open.called)

    def test_perform_graceful_shutdown_sequence(self):
        from server import routes_web

        runtime_state.shutdown_event.clear()
        with patch("server.routes_web.flush_client_persist_executor") as mock_flush, patch(
            "server.routes_web.stop_active_tray"
        ) as mock_tray_stop:
            routes_web.perform_graceful_shutdown(reason="UnitTest", allow_hard_exit=False)
            mock_flush.assert_called_once()
            mock_tray_stop.assert_called_once()
            self.assertTrue(runtime_state.shutdown_event.is_set())
        runtime_state.shutdown_event.clear()

    def test_dashboard_ui_new_elements_and_xss_hygiene(self):
        from server.dashboard_ui import load_static_asset

        html_resp = self.client.get("/", environ_base={"REMOTE_ADDR": "127.0.0.1"})
        self.assertEqual(html_resp.status_code, 200)
        html_txt = (
            html_resp.get_data(as_text=True)
            if hasattr(html_resp, "get_data")
            else b"".join(html_resp.response).decode("utf-8")
        )
        for required_id in (
            'id="sseStatusPill"',
            'id="manualPairingBox"',
            'id="btnInstallUpdate"',
            'id="btnToggleGuestPolicy"',
            'id="vlcInstanceWarningBox"',
            'id="btnFocusHttpVlc"',
            'id="btnCloseExtraVlc"',
            'id="logsCard"',
            'id="serverLogsPre"',
            'id="confirmModal"',
        ):
            self.assertIn(required_id, html_txt)

        js_txt, _ = load_static_asset("dashboard.js")
        if isinstance(js_txt, bytes):
            js_txt = js_txt.decode("utf-8")
        self.assertNotIn("window.confirm(", js_txt)
        self.assertNotIn("= confirm(", js_txt)
        self.assertNotIn("document.body.innerHTML", js_txt)

    def test_static_asset_etag_and_split_js_security(self):
        from server.dashboard_ui import load_static_asset

        for asset_name in (
            "dashboard_modal_api.js",
            "dashboard_clients.js",
            "dashboard_vlc.js",
            "dashboard.js",
        ):
            raw, _ = load_static_asset(asset_name)
            self.assertIsNotNone(raw, f"Missing static asset {asset_name}")
            txt = raw.decode("utf-8") if isinstance(raw, bytes) else raw
            self.assertNotIn("window.confirm(", txt)
            self.assertNotIn("= confirm(", txt)
            self.assertNotIn("document.body.innerHTML", txt)

        resp = self.client.get("/static/dashboard.js", environ_base={"REMOTE_ADDR": "127.0.0.1"})
        self.assertEqual(resp.status_code, 200)
        etag = resp.headers.get("ETag")
        self.assertTrue(etag)

        resp_304 = self.client.get(
            "/static/dashboard.js",
            headers={"If-None-Match": etag},
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(resp_304.status_code, 304)

    def test_dashboard_studio_visual_assets_and_csp(self):
        from server.dashboard_ui import load_static_asset

        for font_name in ("plus_jakarta_sans.ttf", "jetbrains_mono.ttf"):
            resp = self.client.get(
                f"/static/{font_name}",
                environ_base={"REMOTE_ADDR": "127.0.0.1"},
            )
            self.assertEqual(resp.status_code, 200, f"Font {font_name} failed")
            self.assertEqual(resp.mimetype, "font/ttf")
            font_bytes = resp.get_data() if hasattr(resp, "get_data") else b"".join(resp.response)
            self.assertGreater(len(font_bytes), 1024, f"Font {font_name} unexpectedly small")

        html_resp = self.client.get("/", environ_base={"REMOTE_ADDR": "127.0.0.1"})
        self.assertEqual(html_resp.status_code, 200)
        csp = html_resp.headers.get("Content-Security-Policy", "")
        self.assertIn("default-src 'self'", csp)
        html_txt = (
            html_resp.get_data(as_text=True)
            if hasattr(html_resp, "get_data")
            else b"".join(html_resp.response).decode("utf-8")
        )
        for token in (
            'class="btn btn-shutdown-quiet btn-sm"',
            'class="qr-corner qr-corner-tl"',
            'id="qrExpiryFill"',
            'id="statTileNetwork"',
            'id="statTileVlc"',
        ):
            self.assertIn(token, html_txt)
        self.assertNotIn("fonts.googleapis.com", html_txt)

        css_txt, _ = load_static_asset("dashboard.css")
        self.assertNotIn("fonts.googleapis.com", css_txt)
        self.assertIn("@font-face", css_txt)
        self.assertIn("prefers-reduced-motion", css_txt)

        render_js, _ = load_static_asset("dashboard_render_panels.js")
        fn_start = render_js.index("function _buildColoredLogLine")
        fn_end = render_js.index("function formatFolderHealthSummary")
        log_section = render_js[fn_start:fn_end]
        self.assertNotIn("innerHTML", log_section)
        self.assertIn("replaceChildren", log_section)


    def test_read_sanitized_log_tail_eof_seek_and_redaction(self):
        from server.web_helpers import read_sanitized_log_tail

        with tempfile.NamedTemporaryFile("w", encoding="utf-8", delete=False) as tf:
            tmp_path = tf.name
            for i in range(400):
                tf.write(f"line-{i:04d} padding={'x' * 40}\n")
            tf.write("secret-line token=tok123 pass=vlcpass999 pin=987654\n")
            tf.write("final-line ok\n")

        try:
            lines = read_sanitized_log_tail(
                tmp_path,
                tail_lines=10,
                secrets_to_redact=("tok123", "vlcpass999", "987654"),
            )
            self.assertEqual(len(lines), 10)
            self.assertEqual(lines[-1], "final-line ok")
            joined = "\n".join(lines)
            self.assertNotIn("tok123", joined)
            self.assertNotIn("vlcpass999", joined)
            self.assertNotIn("987654", joined)
            self.assertEqual(joined.count("[REDACTED]"), 3)
        finally:
            os.unlink(tmp_path)

    def test_brightness_cache_invalidation_and_tls_fp_cache(self):
        from server import system_controls, tls_cert

        system_controls.invalidate_brightness_cache()
        fake_sbc = types.SimpleNamespace(
            get_brightness=MagicMock(return_value=[{"name": "Monitor 1", "brightness": 72}])
        )
        with patch.dict(sys.modules, {"screen_brightness_control": fake_sbc}):
            first = system_controls.get_monitors_brightness()
            second = system_controls.get_monitors_brightness()
            self.assertTrue(first["supported"])
            self.assertEqual(first["brightness"], 72)
            self.assertEqual(second["brightness"], 72)
            self.assertEqual(fake_sbc.get_brightness.call_count, 1)

            system_controls.invalidate_brightness_cache()
            third = system_controls.get_monitors_brightness()
            self.assertEqual(third["brightness"], 72)
            self.assertEqual(fake_sbc.get_brightness.call_count, 2)

        with tempfile.NamedTemporaryFile("wb", delete=False) as cf:
            cert_path = cf.name
            cf.write(b"first-cert-bytes")
        try:
            fake_ssl = types.SimpleNamespace(PEM_cert_to_DER_cert=lambda pem: pem.encode("utf-8"))
            with patch.dict(sys.modules, {"ssl": fake_ssl}):
                # Write PEM-like header/footer so extractor returns consistent payload
                with open(cert_path, "wb") as fh:
                    fh.write(b"-----BEGIN CERTIFICATE-----\nQUJDRA==\n-----END CERTIFICATE-----\n")
                fp1 = tls_cert.get_cert_sha256_fingerprint(cert_path)
                fp2 = tls_cert.get_cert_sha256_fingerprint(cert_path)
                self.assertTrue(fp1)
                self.assertEqual(fp1, fp2)

                with open(cert_path, "wb") as fh:
                    fh.write(b"-----BEGIN CERTIFICATE-----\nRVhUUlpa\n-----END CERTIFICATE-----\n")
                fp3 = tls_cert.get_cert_sha256_fingerprint(cert_path)
                self.assertTrue(fp3)
                self.assertNotEqual(fp1, fp3)
        finally:
            os.unlink(cert_path)

    def test_event_broker_subscribe_unsubscribe_helpers(self):
        from server import event_broker

        q_web = event_broker.subscribe_web(maxsize=4)
        self.assertIn(q_web, event_broker._web_event_subscribers)
        event_broker.unsubscribe_web(q_web)
        self.assertNotIn(q_web, event_broker._web_event_subscribers)

        q_sys = event_broker.subscribe_system(maxsize=4)
        self.assertIn(q_sys, event_broker._system_event_subscribers)
        event_broker.unsubscribe_system(q_sys)
        self.assertNotIn(q_sys, event_broker._system_event_subscribers)

    def test_vlc_fetch_resolver_respects_all_module_patches(self):
        from server.routes_mobile_vlc import _fetch_active_vlc_http

        for target in (
            "server.vlc._fetch_vlc_http",
            "server.vlc_state._fetch_vlc_http",
        ):
            with patch(target, return_value=({"patched_target": target}, 200)):
                data, code = _fetch_active_vlc_http("status.json", vlc_port=19999)
                self.assertEqual(code, 200)
                self.assertEqual(data["patched_target"], target)

    def test_status_advertises_supports_repeat_mode(self):
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "cap-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }
        resp = self.client.get(
            "/status",
            headers=auth_headers,
            environ_base={"REMOTE_ADDR": "192.168.1.30"},
        )
        self.assertEqual(resp.status_code, 200)
        body = resp.get_json()
        self.assertTrue(body.get("supports_repeat_mode"))

    def test_vlc_repeat_mode_atomic_toggles_and_validation(self):
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "repeat-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }
        state = {"loop": True, "repeat": False}
        seen_commands = []

        def fake_with_pool(_port, _pass, fn):
            def send_req(params=None):
                if params:
                    cmd = params.get("command")
                    seen_commands.append(cmd)
                    if cmd == "pl_loop":
                        state["loop"] = not state["loop"]
                    elif cmd == "pl_repeat":
                        state["repeat"] = not state["repeat"]
                return {"state": "playing", "loop": state["loop"], "repeat": state["repeat"]}, 200

            return fn(send_req)

        with patch("server.vlc_state._with_pooled_vlc_conn", side_effect=fake_with_pool), patch(
            "server.routes_mobile_vlc.vlc_event_broker.notify_command"
        ) as mock_notify:
            # queue -> one toggles both pl_loop (off) and pl_repeat (on) in one request
            resp = self.client.get(
                "/vlc/command?command=repeat_mode&val=one",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp.status_code, 200)
            payload = resp.get_json()
            self.assertFalse(payload["loop"])
            self.assertTrue(payload["repeat"])
            self.assertEqual(seen_commands, ["pl_loop", "pl_repeat"])
            self.assertEqual(mock_notify.call_count, 1)

            # Idempotent one -> one issues zero VLC toggles
            seen_commands.clear()
            resp_same = self.client.get(
                "/vlc/command?command=repeat_mode&val=one",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp_same.status_code, 200)
            self.assertEqual(seen_commands, [])

            # Invalid value returns HTTP 400
            resp_bad = self.client.get(
                "/vlc/command?command=repeat_mode&val=invalid",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp_bad.status_code, 400)

    def test_status_advertises_resume_and_next_episode_capabilities(self):
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "hist-cap-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }
        resp = self.client.get(
            "/status",
            headers=auth_headers,
            environ_base={"REMOTE_ADDR": "192.168.1.30"},
        )
        self.assertEqual(resp.status_code, 200)
        body = resp.get_json()
        self.assertTrue(body.get("supports_resume_history"))
        self.assertTrue(body.get("supports_next_episode"))

    def test_watch_history_resume_and_dismiss_flow(self):
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "resume-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }
        vlc_payload = {
            "state": "paused",
            "time": 1245,
            "length": 3600,
            "audio_track": 2,
            "subtitle_track": 5,
            "information": {
                "category": {
                    "meta": {
                        "filename": "Severance.S01E01.mkv",
                        "title": "Good News About Hell",
                    }
                }
            },
        }

        with patch("server.vlc._fetch_vlc_http", return_value=(dict(vlc_payload), 200)):
            resp_save = self.client.get(
                "/vlc/status",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp_save.status_code, 200)
            self.assertNotIn("resume_state", resp_save.get_json())

        # Reopening near the start preserves saved timestamp and returns resume_state
        reopen_payload = {
            "state": "playing",
            "time": 4,
            "length": 3600,
            "audio_track": 1,
            "subtitle_track": -1,
            "information": {
                "category": {
                    "meta": {
                        "filename": "Severance.S01E01.mkv",
                        "title": "Good News About Hell",
                    }
                }
            },
        }
        with patch("server.vlc._fetch_vlc_http", return_value=(dict(reopen_payload), 200)):
            resp_reopen = self.client.get(
                "/vlc/status",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp_reopen.status_code, 200)
            body = resp_reopen.get_json()
            rs = body.get("resume_state")
            self.assertIsNotNone(rs)
            self.assertEqual(rs["time_seconds"], 1245)
            self.assertEqual(rs["audio_track_id"], 2)
            self.assertEqual(rs["subtitle_track_id"], 5)

        # POST /vlc/resume applies seek + audio_track + subtitle_track atomically
        sent_cmds = []

        def fake_pool(_port, _pass, fn):
            def send_req(params=None):
                sent_cmds.append(dict(params or {}))
                return {
                    "state": "playing",
                    "time": 1245,
                    "length": 3600,
                    "audio_track": 2,
                    "subtitle_track": 5,
                    "information": reopen_payload["information"],
                }, 200

            return fn(send_req)

        with patch("server.vlc_state._with_pooled_vlc_conn", side_effect=fake_pool):
            resp_resume = self.client.post(
                "/vlc/resume",
                json={},
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp_resume.status_code, 200)
            self.assertEqual(
                sent_cmds,
                [
                    {"command": "seek", "val": "1245"},
                    {"command": "audio_track", "val": "2"},
                    {"command": "subtitle_track", "val": "5"},
                ],
            )
            self.assertNotIn("resume_state", resp_resume.get_json())

        # Reopen again cleanly -> test dismiss endpoint
        server_vlc.reset_watch_history_caches_for_tests()
        with patch("server.vlc._fetch_vlc_http", return_value=(dict(reopen_payload), 200)):
            resp_reopen2 = self.client.get(
                "/vlc/status",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp_reopen2.get_json()["resume_state"]["time_seconds"], 1245)

        resp_dismiss = self.client.post(
            "/vlc/resume/dismiss",
            json={},
            headers=auth_headers,
            environ_base={"REMOTE_ADDR": "192.168.1.30"},
        )
        self.assertEqual(resp_dismiss.status_code, 200)
        self.assertEqual(resp_dismiss.get_json().get("status"), "dismissed")

        with patch("server.vlc._fetch_vlc_http", return_value=(dict(reopen_payload), 200)):
            resp_after_dismiss = self.client.get(
                "/vlc/status",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertNotIn("resume_state", resp_after_dismiss.get_json())

        # Completing >= 95% clears saved time_seconds while retaining tracks
        complete_payload = dict(vlc_payload)
        complete_payload["state"] = "paused"
        complete_payload["time"] = 3500
        server_vlc.record_watch_progress(8080, complete_payload, force_flush=True)
        hist_path = os.path.join(self._tmpdir.name, "vlc_watch_history.json")
        with open(hist_path, "r", encoding="utf-8") as fh:
            saved_entries = json.load(fh)["entries"]
        rec = saved_entries["severance.s01e01.mkv::3600"]
        self.assertEqual(rec["time_seconds"], 0)
        self.assertEqual(rec["audio_track_id"], 2)
        self.assertEqual(rec["subtitle_track_id"], 5)

    def test_next_episode_natural_order_eof_retention_and_browse_annotations(self):
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "ep-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }
        series_dir = os.path.join(self._tmpdir.name, "Shows")
        os.makedirs(series_dir, exist_ok=True)
        ep1 = os.path.join(series_dir, "Dark S01E01.mkv")
        ep2 = os.path.join(series_dir, "Dark S01E02.mkv")
        ep10 = os.path.join(series_dir, "Dark S01E10.mkv")
        for p in (ep10, ep1, ep2):
            with open(p, "wb") as fh:
                fh.write(b"video")

        settings = config_store.load_settings()
        settings["vlc_media_folders"] = [series_dir]
        config_store.save_settings(settings)

        # Natural sort must place E02 before E10 and return E02 after E01
        playing_ep1 = {
            "state": "playing",
            "time": 1020,
            "length": 1200,
            "audio_track": 1,
            "information": {
                "category": {
                    "meta": {"filename": "Dark S01E01.mkv", "title": "Secrets"}
                }
            },
        }
        with patch("server.vlc._fetch_vlc_http", return_value=(dict(playing_ep1), 200)):
            resp_status = self.client.get(
                "/vlc/status",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp_status.status_code, 200)
            next_ep = resp_status.get_json().get("next_episode")
            self.assertIsNotNone(next_ep)
            self.assertEqual(next_ep["name"], "Dark S01E02.mkv")
            self.assertEqual(next_ep["episode_label"], "S01E02")
            self.assertFalse(next_ep["is_finished"])

        # Transitioning to stopped at EOF retains finished next_episode
        stopped_eof = {"state": "stopped", "time": 0, "length": 0}
        with patch("server.vlc._fetch_vlc_http", return_value=(dict(stopped_eof), 200)):
            resp_eof = self.client.get(
                "/vlc/status",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp_eof.status_code, 200)
            fin_ep = resp_eof.get_json().get("next_episode")
            self.assertIsNotNone(fin_ep)
            self.assertEqual(fin_ep["name"], "Dark S01E02.mkv")
            self.assertTrue(fin_ep["is_finished"])

        # Browsing folder returns E01, E02, E10 in natural order + resume badge + next_episode
        resp_browse = self.client.get(
            "/vlc/media/browse?folder=" + urllib.parse.quote(series_dir),
            headers=auth_headers,
            environ_base={"REMOTE_ADDR": "192.168.1.30"},
        )
        self.assertEqual(resp_browse.status_code, 200)
        browse_body = resp_browse.get_json()
        names = [e["name"] for e in browse_body["entries"]]
        self.assertEqual(names, ["Dark S01E01.mkv", "Dark S01E02.mkv", "Dark S01E10.mkv"])
        self.assertEqual(browse_body["entries"][0].get("resume_time_seconds"), 1020)
        self.assertEqual(browse_body["next_episode"]["name"], "Dark S01E02.mkv")

    def test_regular_show_direct_playback_mkv_and_deep_allowlist(self):
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "reg-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }
        reg_files = [
            "Regular Show S01E01 The Power.mkv",
            "Regular Show S01E02 Just Set Up The Chairs.mkv",
            "Regular Show S01E03 Caffeinated Concert Tickets.mkv",
            "Regular Show S01E04 Death Punchies.mkv",
            "Regular Show S01E05 Free Cake.mkv",
            "Regular Show S01E06 Meat Your Maker.mkv",
            "Regular Show S01E07 Grilled Cheese Deluxe.mkv",
            "Regular Show S01E08 The Unicorns Have Got to Go.mkv",
            "Regular Show S01E09 Prank Callers.mkv",
            "Regular Show S01E10 Don.mkv",
            "Regular Show S01E11 Rigby's Body.mkv",
            "Regular Show S01E12 Mordecai and the Rigbys.mkv",
        ]
        # 1) Direct PC playback with ZERO allowlisted folders, MKV embedded title ("The Power"),
        #    startup length=0, and playlist.json using `"current": ""` + URL-encoded file URI.
        direct_dir = os.path.join(self._tmpdir.name, "DirectPC", "Regular Show")
        forbidden_other = os.path.join(self._tmpdir.name, "PrivateOther")
        os.makedirs(direct_dir, exist_ok=True)
        os.makedirs(forbidden_other, exist_ok=True)
        for fname in reg_files:
            with open(os.path.join(direct_dir, fname), "wb") as fh:
                fh.write(b"mkv")
        unrelated_secret = os.path.join(forbidden_other, "secret.mp4")
        with open(unrelated_secret, "wb") as fh:
            fh.write(b"secret")

        ep1_path = os.path.join(direct_dir, reg_files[0])
        ep2_path = os.path.join(direct_dir, reg_files[1])
        ep1_uri = pathlib.Path(ep1_path).as_uri()

        status_mkv_startup = {
            "state": "playing",
            "time": 0,
            "length": 0,
            "information": {"category": {"meta": {"title": "The Power"}}},
        }
        playlist_empty_current = {
            "ro": "rw",
            "type": "node",
            "children": [
                {
                    "type": "node",
                    "name": "Playlist",
                    "children": [
                        {
                            "type": "leaf",
                            "id": "5",
                            "name": "The Power",
                            "current": "",
                            "uri": ep1_uri,
                        }
                    ],
                }
            ],
        }

        def fake_vlc_fetch(subpath, params=None, vlc_port=8080, vlc_pass="", conn=None):
            if subpath == "playlist.json":
                return dict(playlist_empty_current), 200
            if params and params.get("command") == "in_play":
                return {
                    "state": "playing",
                    "time": 1,
                    "length": 680,
                    "information": {"category": {"meta": {"filename": reg_files[1]}}},
                }, 200
            return dict(status_mkv_startup), 200

        with (
            patch("server.vlc._fetch_vlc_http", side_effect=fake_vlc_fetch),
            patch("server.vlc.check_vlc_http_running", return_value=True),
        ):
            resp = self.client.get(
                "/vlc/status",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp.status_code, 200)
            next_ep = resp.get_json().get("next_episode")
            self.assertIsNotNone(next_ep)
            self.assertEqual(next_ep["name"], "Regular Show S01E02 Just Set Up The Chairs.mkv")
            self.assertEqual(next_ep["episode_label"], "S01E02")
            self.assertFalse(next_ep["is_finished"])

            # Tapping Play Next Episode succeeds for the server-detected sibling S01E02
            open_next = self.client.post(
                "/vlc/open",
                json={"path": next_ep["path"]},
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(open_next.status_code, 200)

            # Unrelated path outside allowlist MUST still be blocked with 403
            open_forbidden = self.client.post(
                "/vlc/open",
                json={"path": unrelated_secret},
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(open_forbidden.status_code, 403)

        # 2) Deep nested folder (> 2 levels under allowlisted root) + URL-encoded meta.filename
        server_vlc.reset_watch_history_caches_for_tests()
        media_root = os.path.join(self._tmpdir.name, "MediaRoot")
        deep_dir = os.path.join(media_root, "Cartoons", "Regular Show", "Season 1")
        os.makedirs(deep_dir, exist_ok=True)
        for fname in reg_files:
            with open(os.path.join(deep_dir, fname), "wb") as fh:
                fh.write(b"mkv")
        settings = config_store.load_settings()
        settings["vlc_media_folders"] = [media_root]
        config_store.save_settings(settings)

        encoded_name = urllib.parse.quote(reg_files[0])
        status_encoded = {
            "state": "playing",
            "time": 12,
            "length": 680,
            "information": {"category": {"meta": {"filename": encoded_name, "title": "The Power"}}},
        }
        with patch("server.vlc._fetch_vlc_http", return_value=(dict(status_encoded), 200)):
            resp_deep = self.client.get(
                "/vlc/status",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp_deep.status_code, 200)
            deep_next = resp_deep.get_json().get("next_episode")
            self.assertIsNotNone(deep_next)
            self.assertEqual(deep_next["name"], "Regular Show S01E02 Just Set Up The Chairs.mkv")
            self.assertEqual(deep_next["episode_label"], "S01E02")

        # 3) HTML-escaped playlist.json URI (e.g. &amp; / &#39; / [i_c]) + stripped meta.title only
        server_vlc.reset_watch_history_caches_for_tests()
        settings = config_store.load_settings()
        settings["vlc_media_folders"] = []
        config_store.save_settings(settings)

        special_dir = os.path.join(self._tmpdir.name, "Shows & Clips [i_c]")
        os.makedirs(special_dir, exist_ok=True)
        ep11_path = os.path.join(special_dir, reg_files[10])  # Rigby's Body.mkv
        ep12_path = os.path.join(special_dir, reg_files[11])  # Mordecai and the Rigbys.mkv
        for p in (ep11_path, ep12_path):
            with open(p, "wb") as fh:
                fh.write(b"mkv")
        escaped_uri = html.escape(pathlib.Path(ep11_path).as_uri(), quote=True)
        escaped_status = {
            "state": "playing",
            "time": 10,
            "length": 680,
            "information": {"category": {"meta": {"title": "Regular Show S01E11"}}},
        }
        escaped_playlist = {
            "type": "node",
            "children": [
                {
                    "type": "leaf",
                    "name": html.escape("Regular Show S01E11 Rigby's Body.mkv", quote=True),
                    "uri": escaped_uri,
                }
            ],
        }

        def fake_escaped_fetch(subpath, params=None, vlc_port=8080, vlc_pass="", conn=None):
            if subpath == "playlist.json":
                return dict(escaped_playlist), 200
            return dict(escaped_status), 200

        with (
            patch("server.vlc._fetch_vlc_http", side_effect=fake_escaped_fetch),
            patch("server.vlc.check_vlc_http_running", return_value=True),
        ):
            resp_esc = self.client.get(
                "/vlc/status",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp_esc.status_code, 200)
            esc_next = resp_esc.get_json().get("next_episode")
            self.assertIsNotNone(esc_next)
            self.assertEqual(esc_next["name"], "Regular Show S01E12 Mordecai and the Rigbys.mkv")
            self.assertEqual(esc_next["episode_label"], "S01E12")

    def test_resume_offer_survives_past_20s_stop_reopen_and_mkv_title_mismatch(self):
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "resume-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }
        server_vlc.reset_watch_history_caches_for_tests()

        show_dir = os.path.join(self._tmpdir.name, "DirectPC", "Regular Show")
        os.makedirs(show_dir, exist_ok=True)
        ep1_name = "Regular Show S01E01 The Power.mkv"
        ep1_path = os.path.join(show_dir, ep1_name)
        with open(ep1_path, "wb") as fh:
            fh.write(b"mkv")

        # 1) Save progress where track IDs are only exposed inside information.category["Stream N"]
        mid_status = {
            "state": "playing",
            "time": 420,
            "length": 682,
            "information": {
                "category": {
                    "meta": {"filename": ep1_name, "title": "The Power"},
                    "Stream 0": {"Type": "Video", "id": "0"},
                    "Stream 1": {"Type": "Audio", "id": "2", "selected": "true"},
                    "Stream 3": {"Type": "Subtitle", "id": "4", "selected": "true"},
                }
            },
        }
        server_vlc.record_watch_progress(8080, dict(mid_status))
        server_vlc.flush_pending_watch_history()

        # Stop VLC cleanly
        server_vlc.record_watch_progress(8080, {"state": "stopped", "time": 0, "length": 0})

        # 2) Reopen later with stripped MKV title only (no meta.filename) already at t=25s
        reopen_status = {
            "state": "playing",
            "time": 25,
            "length": 682,
            "information": {"category": {"meta": {"title": "Regular Show S01E01"}}},
        }
        server_vlc.record_watch_progress(8080, dict(reopen_status))
        offer = server_vlc.get_active_resume_state(8080, dict(reopen_status))
        self.assertIsNotNone(offer)
        self.assertEqual(offer["time_seconds"], 420)
        self.assertEqual(offer["audio_track_id"], 2)
        self.assertEqual(offer["subtitle_track_id"], 4)

        # 3) Advance normal playback ticks past old 20s window (t=26 -> 34 -> 42 -> 50 -> 55); prompt must remain
        #    active and saved 420s position on disk must NOT be clobbered by early ticks.
        for tick in (26, 34, 42, 50, 55):
            tick_status = {
                "state": "playing",
                "time": tick,
                "length": 682,
                "information": {"category": {"meta": {"title": "Regular Show S01E01"}}},
            }
            server_vlc.record_watch_progress(8080, tick_status)
            still_offered = server_vlc.get_active_resume_state(8080, tick_status)
            self.assertIsNotNone(still_offered, f"Resume disappeared prematurely at t={tick}")
            self.assertEqual(still_offered["time_seconds"], 420)

        # 4) Execute resume via /vlc/resume, then stop/go offline, and verify reopening offers Resume again
        sent_cmds = []

        def fake_pool(_port, _pass, fn):
            def send_req(params=None):
                sent_cmds.append(dict(params or {}))
                return {
                    "state": "playing",
                    "time": 420,
                    "length": 682,
                    "audio_track": 2,
                    "subtitle_track": 4,
                    "information": reopen_status["information"],
                }, 200

            return fn(send_req)

        with patch("server.vlc_state._with_pooled_vlc_conn", side_effect=fake_pool):
            res = self.client.post(
                "/vlc/resume",
                json={},
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(res.status_code, 200)
            self.assertEqual(
                sent_cmds,
                [
                    {"command": "seek", "val": "420"},
                    {"command": "audio_track", "val": "2"},
                    {"command": "subtitle_track", "val": "4"},
                ],
            )

        self.assertIsNone(server_vlc.get_active_resume_state(8080, dict(reopen_status)))

        # Offline or stopped clears active session so reopening the same file offers Resume again
        offline_payload = {"vlc_offline": True}
        server_vlc.attach_resume_and_next_metadata(8080, offline_payload, http_reachable=False)

        reopen_again = {
            "state": "playing",
            "time": 5,
            "length": 682,
            "information": {"category": {"meta": {"filename": ep1_name}}},
        }
        server_vlc.record_watch_progress(8080, dict(reopen_again))
        reoffered = server_vlc.get_active_resume_state(8080, dict(reopen_again))
        self.assertIsNotNone(reoffered)
        self.assertEqual(reoffered["time_seconds"], 420)

    def test_poll_vlc_watch_history_once_saves_direct_pc_progress_and_flushes_offline(self):
        server_vlc.reset_watch_history_caches_for_tests()
        show_dir = os.path.join(self._tmpdir.name, "DirectPoll")
        os.makedirs(show_dir, exist_ok=True)
        ep_name = "Severance S01E02 Half Loop.mkv"
        ep_path = os.path.join(show_dir, ep_name)
        with open(ep_path, "wb") as fh:
            fh.write(b"mkv")
        ep_uri = pathlib.Path(ep_path).as_uri()

        status_playing = {
            "state": "playing",
            "time": 315,
            "length": 2400,
            "information": {
                "category": {
                    "meta": {"title": "Half Loop"},
                    "Stream 1": {"Type": "Audio", "id": "3", "selected": "true"},
                }
            },
        }
        playlist_payload = {
            "type": "node",
            "children": [{"type": "leaf", "name": "Half Loop", "current": "current", "uri": ep_uri}],
        }

        def fake_poll_fetch(subpath, params=None, vlc_port=8080, vlc_pass="", conn=None):
            if subpath == "playlist.json":
                return dict(playlist_payload), 200
            return dict(status_playing), 200

        with (
            patch("server.vlc.check_vlc_http_running", return_value=True),
            patch("server.vlc._fetch_vlc_http", side_effect=fake_poll_fetch),
        ):
            conn, was_online, resolved_key = server_vlc.poll_vlc_watch_history_once(
                8080,
                vlc_pass="",
                conn=None,
                was_online=False,
                last_resolved_key=None,
            )
            self.assertTrue(was_online)
            self.assertIsNotNone(resolved_key)
            if conn is not None:
                conn.close()

        # Simulate VLC closing offline: dirty watch history must be flushed to disk
        with patch("server.vlc.check_vlc_http_running", return_value=False):
            conn2, was_online2, resolved_key2 = server_vlc.poll_vlc_watch_history_once(
                8080,
                vlc_pass="",
                conn=None,
                was_online=True,
                last_resolved_key=resolved_key,
            )
            self.assertIsNone(conn2)
            self.assertFalse(was_online2)
            self.assertIsNone(resolved_key2)

        # Reopening the episode on disk should find the persisted 315s resume state
        reopen_early = {
            "state": "playing",
            "time": 4,
            "length": 2400,
            "information": {"category": {"meta": {"filename": ep_name}}},
        }
        server_vlc.record_watch_progress(8080, reopen_early)
        resumed = server_vlc.get_active_resume_state(8080, reopen_early)
        self.assertIsNotNone(resumed)
        self.assertEqual(resumed["time_seconds"], 315)
        self.assertEqual(resumed["audio_track_id"], 3)

    def test_first_tick_title_only_mkv_resolves_playlist_and_single_instance_reopen(self):
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "tick1-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }
        server_vlc.reset_watch_history_caches_for_tests()
        show_dir = os.path.join(self._tmpdir.name, "FirstTickShow")
        os.makedirs(show_dir, exist_ok=True)
        ep3_name = "Regular Show S01E03 Caffeinated Concert Tickets.mkv"
        ep4_name = "Regular Show S01E04 Death Punchies.mkv"
        ep3_path = os.path.join(show_dir, ep3_name)
        ep4_path = os.path.join(show_dir, ep4_name)
        for p in (ep3_path, ep4_path):
            with open(p, "wb") as fh:
                fh.write(b"mkv")
        ep3_uri = pathlib.Path(ep3_path).as_uri()

        # Save progress under full filename + stripped S01E03 title
        server_vlc.record_watch_progress(
            8080,
            {
                "state": "playing",
                "time": 300,
                "length": 683,
                "information": {"category": {"meta": {"filename": ep3_name, "title": "Regular Show S01E03"}}},
            },
            force_flush=True,
        )
        # Transition through stopped twice at t=0 (verifies stopped->stopped session reset)
        server_vlc.record_watch_progress(8080, {"state": "stopped", "time": 0, "length": 683})
        server_vlc.record_watch_progress(8080, {"state": "stopped", "time": 0, "length": 683})

        # Reopen directly on PC with a completely different embedded title ("Unrelated Tag") and no meta.filename;
        # only playlist.json reveals the file path on Tick 1.
        reopen_tick1 = {
            "state": "playing",
            "time": 1,
            "length": 683,
            "information": {"category": {"meta": {"title": "Unrelated Tag"}}},
        }
        playlist_payload = {
            "type": "node",
            "children": [{"type": "leaf", "name": "Unrelated Tag", "current": "current", "uri": ep3_uri}],
        }

        def fake_fetch(subpath, params=None, vlc_port=8080, vlc_pass="", conn=None):
            if subpath == "playlist.json":
                return dict(playlist_payload), 200
            return dict(reopen_tick1), 200

        with (
            patch("server.vlc._fetch_vlc_http", side_effect=fake_fetch),
            patch("server.vlc.check_vlc_http_running", return_value=True),
        ):
            resp = self.client.get(
                "/vlc/status",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp.status_code, 200)
            body = resp.get_json()
            self.assertIsNotNone(body.get("resume_state"))
            self.assertEqual(body["resume_state"]["time_seconds"], 300)
            self.assertIsNotNone(body.get("next_episode"))
            self.assertEqual(body["next_episode"]["name"], ep4_name)

        # Single-instance VLC reopen: dismiss/resume at t=300, then reopen straight to t=2 without stopped state
        self.client.post(
            "/vlc/resume/dismiss",
            headers=auth_headers,
            environ_base={"REMOTE_ADDR": "192.168.1.30"},
        )
        server_vlc.record_watch_progress(
            8080,
            {
                "state": "playing",
                "time": 300,
                "length": 683,
                "information": {"category": {"meta": {"filename": ep3_name}}},
            },
        )
        reopen_single_instance = {
            "state": "playing",
            "time": 2,
            "length": 683,
            "information": {"category": {"meta": {"filename": ep3_name}}},
        }
        server_vlc.record_watch_progress(8080, reopen_single_instance)
        reoffered = server_vlc.get_active_resume_state(8080, reopen_single_instance)
        self.assertIsNotNone(reoffered)
        self.assertEqual(reoffered["time_seconds"], 300)

    def test_mkv_extensionless_filename_stop_reopen_recents_and_browser_badges(self):
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "reg-resume-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }
        server_vlc.reset_watch_history_caches_for_tests()
        settings = config_store.load_settings()
        show_dir = os.path.join(self._tmpdir.name, "Regular Show Season 1")
        os.makedirs(show_dir, exist_ok=True)
        ep1_name = "Regular Show S01E01 The Power.mkv"
        ep2_name = "Regular Show S01E02 Just Set Up The Chairs.mkv"
        ep1_path = os.path.join(show_dir, ep1_name)
        ep2_path = os.path.join(show_dir, ep2_name)
        for p in (ep1_path, ep2_path):
            with open(p, "wb") as fh:
                fh.write(b"mkv")
        settings["vlc_media_folders"] = [show_dir]
        settings["vlc_recent_media"] = []
        config_store.save_settings(settings)

        # Scenario A: Open from File Browser -> VLC immediately returns stopped/empty before MKV starts,
        # then starts playing with stripped extensionless meta.filename ("Regular Show S01E01").
        with (
            patch("server.vlc.check_vlc_http_running", return_value=True),
            patch(
                "server.vlc._fetch_vlc_http",
                return_value=({"state": "stopped", "time": 0, "length": 0}, 200),
            ),
        ):
            open_res = self.client.post(
                "/vlc/open",
                json={"path": ep1_path},
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(open_res.status_code, 200)

        # Play for ~3 minutes (180s), then press Stop
        playing_180 = {
            "state": "playing",
            "time": 180,
            "length": 682,
            "information": {
                "category": {
                    "meta": {"title": "Regular Show S01E01", "filename": "Regular Show S01E01"},
                    "Stream 1": {"Type": "Audio", "id": "1", "selected": "true"},
                }
            },
        }
        server_vlc.record_watch_progress(8080, playing_180)
        server_vlc.record_watch_progress(8080, {"state": "stopped", "time": 0, "length": 0})

        # Browse folder AND Recents tab: BOTH must show Resume 00:03:00 (180s) badge!
        browse_url = f"/vlc/media/browse?folder={urllib.parse.quote(show_dir, safe='')}"
        browse_res = self.client.get(
            browse_url,
            headers=auth_headers,
            environ_base={"REMOTE_ADDR": "192.168.1.30"},
        )
        self.assertEqual(browse_res.status_code, 200)
        browse_json = browse_res.get_json()
        ep1_entry = next(e for e in browse_json["entries"] if e["name"] == ep1_name)
        self.assertEqual(ep1_entry.get("resume_time_seconds"), 180)
        recent_ep1 = next(r for r in browse_json["recent"] if r["name"] == ep1_name)
        self.assertEqual(recent_ep1.get("resume_time_seconds"), 180)

        # Scenario B: Reopen from Recents / File Browser while VLC emits transient stopped status,
        # then first playing tick arrives with stripped extensionless meta.filename -> Resume banner MUST appear!
        with (
            patch("server.vlc.check_vlc_http_running", return_value=True),
            patch(
                "server.vlc._fetch_vlc_http",
                return_value=({"state": "stopped", "time": 0, "length": 0}, 200),
            ),
        ):
            reopen_res = self.client.post(
                "/vlc/open",
                json={"path": ep1_path},
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(reopen_res.status_code, 200)

        reopen_tick = {
            "state": "playing",
            "time": 2,
            "length": 682,
            "information": {
                "category": {
                    "meta": {"title": "Regular Show S01E01", "filename": "Regular Show S01E01"}
                }
            },
        }
        server_vlc.record_watch_progress(8080, dict(reopen_tick))
        with (
            patch("server.vlc.check_vlc_http_running", return_value=True),
            patch("server.vlc._fetch_vlc_http", return_value=(dict(reopen_tick), 200)),
        ):
            status_res = self.client.get(
                "/vlc/status",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(status_res.status_code, 200)
            status_json = status_res.get_json()
            self.assertIsNotNone(status_json.get("resume_state"))
            self.assertEqual(status_json["resume_state"]["time_seconds"], 180)
            self.assertEqual(status_json["resume_state"]["audio_track_id"], 1)

        # Scenario C: Even if history only had a pathless stripped record ("The Power") and an older 0s exact record,
        # lookup and browse must both prefer the unfinished 180s progress.
        server_vlc.reset_watch_history_caches_for_tests()
        server_vlc.record_watch_progress(
            8080,
            {
                "state": "playing",
                "time": 680,
                "length": 682,
                "information": {"category": {"meta": {"filename": ep1_name}}},
            },
            force_flush=True,
        )
        time.sleep(0.02)
        server_vlc.record_watch_progress(8080, {"state": "stopped", "time": 0, "length": 0})
        server_vlc.record_watch_progress(
            8080,
            {
                "state": "playing",
                "time": 185,
                "length": 682,
                "information": {"category": {"meta": {"title": "The Power", "filename": "The Power"}}},
            },
            force_flush=True,
        )
        server_vlc.record_watch_progress(8080, {"state": "stopped", "time": 0, "length": 0})

        browse_stripped = self.client.get(
            browse_url,
            headers=auth_headers,
            environ_base={"REMOTE_ADDR": "192.168.1.30"},
        ).get_json()
        ep1_stripped_entry = next(e for e in browse_stripped["entries"] if e["name"] == ep1_name)
        self.assertEqual(ep1_stripped_entry.get("resume_time_seconds"), 185)

    def test_seamless_file_switch_never_overwrites_first_file_path(self):
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "switch-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }
        server_vlc.reset_watch_history_caches_for_tests()
        settings = config_store.load_settings()
        show_dir = os.path.join(self._tmpdir.name, "SwitchShow")
        os.makedirs(show_dir, exist_ok=True)
        movie1_name = "Movie.mkv"
        movie2_name = "Movie 2.mkv"
        ep1_name = "Regular Show S01E01 The Power.mkv"
        ep2_name = "Regular Show S01E02 Just Set Up The Chairs.mkv"
        paths = {}
        for name in (movie1_name, movie2_name, ep1_name, ep2_name):
            p = os.path.join(show_dir, name)
            with open(p, "wb") as fh:
                fh.write(b"mkv")
            paths[name] = os.path.realpath(p)
        settings["vlc_media_folders"] = [show_dir]
        config_store.save_settings(settings)

        # 1. Play Movie.mkv via /vlc/open up to t=140s (no stop)
        with (
            patch("server.vlc.check_vlc_http_running", return_value=True),
            patch(
                "server.vlc._fetch_vlc_http",
                return_value=(
                    {
                        "state": "playing",
                        "time": 1,
                        "length": 5400,
                        "information": {"category": {"meta": {"filename": movie1_name}}},
                    },
                    200,
                ),
            ),
        ):
            r1 = self.client.post(
                "/vlc/open",
                json={"path": paths[movie1_name]},
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(r1.status_code, 200)

        server_vlc.record_watch_progress(
            8080,
            {
                "state": "playing",
                "time": 140,
                "length": 5400,
                "information": {"category": {"meta": {"filename": movie1_name, "title": "Movie"}}},
            },
            force_flush=True,
        )

        # 2. Switch directly to Movie 2.mkv WITHOUT stopping Movie.mkv first;
        # simulate VLC returning Movie.mkv's status on the synchronous in_play response.
        with (
            patch("server.vlc.check_vlc_http_running", return_value=True),
            patch(
                "server.vlc._fetch_vlc_http",
                return_value=(
                    {
                        "state": "playing",
                        "time": 142,
                        "length": 5400,
                        "information": {"category": {"meta": {"filename": movie1_name, "title": "Movie"}}},
                    },
                    200,
                ),
            ),
        ):
            r2 = self.client.post(
                "/vlc/open",
                json={"path": paths[movie2_name]},
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(r2.status_code, 200)

        # Then Movie 2.mkv begins playing
        server_vlc.record_watch_progress(
            8080,
            {
                "state": "playing",
                "time": 65,
                "length": 5401,
                "information": {"category": {"meta": {"filename": movie2_name, "title": "Movie 2"}}},
            },
            force_flush=True,
        )

        # 3. Also switch directly between S01E01 (with extensionless title) -> S01E02 without stopping
        with (
            patch("server.vlc.check_vlc_http_running", return_value=True),
            patch(
                "server.vlc._fetch_vlc_http",
                return_value=(
                    {
                        "state": "playing",
                        "time": 1,
                        "length": 682,
                        "information": {"category": {"meta": {"filename": ep1_name, "title": "The Power"}}},
                    },
                    200,
                ),
            ),
        ):
            self.assertEqual(
                self.client.post(
                    "/vlc/open",
                    json={"path": paths[ep1_name]},
                    headers=auth_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.30"},
                ).status_code,
                200,
            )

        server_vlc.record_watch_progress(
            8080,
            {
                "state": "playing",
                "time": 210,
                "length": 682,
                "information": {"category": {"meta": {"filename": "Regular Show S01E01", "title": "The Power"}}},
            },
            force_flush=True,
        )

        with (
            patch("server.vlc.check_vlc_http_running", return_value=True),
            patch(
                "server.vlc._fetch_vlc_http",
                return_value=(
                    {
                        "state": "playing",
                        "time": 212,
                        "length": 682,
                        "information": {"category": {"meta": {"filename": "Regular Show S01E01", "title": "The Power"}}},
                    },
                    200,
                ),
            ),
        ):
            self.assertEqual(
                self.client.post(
                    "/vlc/open",
                    json={"path": paths[ep2_name]},
                    headers=auth_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.30"},
                ).status_code,
                200,
            )

        server_vlc.record_watch_progress(
            8080,
            {
                "state": "playing",
                "time": 95,
                "length": 685,
                "information": {"category": {"meta": {"filename": ep2_name, "title": "Just Set Up The Chairs"}}},
            },
            force_flush=True,
        )

        hist_path = os.path.join(os.path.dirname(config_store.settings_file), "vlc_watch_history.json")
        with open(hist_path, "r", encoding="utf-8") as fh:
            entries = json.load(fh)["entries"]

        self.assertEqual(entries[f"{movie1_name.lower()}::5400"]["path"], paths[movie1_name])
        self.assertEqual(entries[f"{movie2_name.lower()}::5401"]["path"], paths[movie2_name])
        self.assertEqual(entries[f"{ep1_name.lower()}::682"]["path"], paths[ep1_name])
        self.assertEqual(entries[f"{ep2_name.lower()}::685"]["path"], paths[ep2_name])

    def test_watch_history_300kb_size_limit_and_smart_pruning(self):
        from server import vlc_history as vh

        self.assertEqual(vh.MAX_WATCH_HISTORY_FILE_BYTES, 300 * 1024)
        entries = {}
        now = time.time()
        long_dir = "/media/" + ("nested_archive_folder/" * 12)
        # Create 850 completed entries and 50 active unfinished entries exceeding 300KB
        for idx in range(850):
            fname = f"Archive Completed Show S01E{idx:04d} Very Long Episode Subtitle_{idx:04d}.mkv"
            entries[f"{fname.lower()}::1200"] = {
                "filename": fname,
                "title": f"Episode {idx}",
                "length_seconds": 1200,
                "time_seconds": 0,
                "path": f"{long_dir}{fname}",
                "updated_at": now - (10000 - idx),
            }
        for idx in range(50):
            fname = f"Active Unfinished Show S02E{idx:03d} Ongoing Episode_{idx:03d}.mkv"
            entries[f"{fname.lower()}::1500"] = {
                "filename": fname,
                "title": f"Ongoing {idx}",
                "length_seconds": 1500,
                "time_seconds": 420 + idx,
                "path": f"{long_dir}{fname}",
                "updated_at": now - (500 - idx),
            }

        raw_bytes = len(json.dumps({"version": 1, "entries": entries}, indent=2).encode("utf-8"))
        self.assertGreater(raw_bytes, vh.MAX_WATCH_HISTORY_FILE_BYTES)

        pruned = vh._prune_entries_to_size_limit(entries)
        pruned_bytes = len(json.dumps({"version": 1, "entries": pruned}, indent=2).encode("utf-8"))
        self.assertLessEqual(pruned_bytes, vh.MAX_WATCH_HISTORY_FILE_BYTES)
        # Active unfinished entries must be preserved before completed ones are dropped
        active_remaining = [k for k in pruned if k.startswith("active unfinished show")]
        self.assertEqual(len(active_remaining), 50)

    def test_new_media_selection_resets_067x_rate_to_1x(self):
        cdata = config_store.load_clients()
        cdata["devices"]["mob-rate"] = {
            "device_id": "mob-rate",
            "name": "RatePhone",
            "role": "admin",
            "token": "mob_tok_rate",
            "paired_at": 1.0,
        }
        config_store.save_clients(cdata)
        mob_headers = {
            "Authorization": "Bearer mob_tok_rate",
            "X-LazyAssistant-Device-Id": "mob-rate",
            "X-LazyAssistant-Device-Name": "RatePhone",
        }

        with server_vlc._vlc_runtime_lock:
            server_vlc._vlc_runtime_state.clear()

        # 1. launch_vlc always includes --rate=1.0
        with (
            patch("server.vlc_desktop._find_vlc_executable", return_value=["/usr/bin/vlc"]),
            patch("server.vlc_desktop.subprocess.Popen", return_value=types.SimpleNamespace(pid=777)) as mock_popen,
            patch("server.vlc_desktop.check_vlc_http_running", return_value=True),
            patch("server.vlc_desktop.bring_vlc_window_to_front", return_value=True),
            patch.object(server_vlc.vlc_event_broker, "notify_command"),
        ):
            launch_res = server_vlc.launch_vlc(vlc_port=8080, vlc_pass="pw")
        self.assertTrue(launch_res["launched"])
        self.assertIn("--rate=1.0", mock_popen.call_args.args[0])

        # 2. /vlc/open resets immediate 0.67x rate to 1.0x via VLC command=rate&val=1
        with tempfile.TemporaryDirectory() as media_dir:
            ep1 = os.path.join(media_dir, "Show.S01E01.mkv")
            ep2 = os.path.join(media_dir, "Show.S01E02.mkv")
            with open(ep1, "wb") as f1, open(ep2, "wb") as f2:
                f1.write(b"mkv1")
                f2.write(b"mkv2")
            st = config_store.load_settings()
            st["vlc_media_folders"] = [media_dir]
            config_store.save_settings(st)

            seen_cmds = []

            def fake_open_http(subpath, params=None, vlc_port=8080, vlc_pass="", conn=None):
                cmd = (params or {}).get("command")
                if cmd:
                    seen_cmds.append((cmd, (params or {}).get("val")))
                if cmd == "in_play":
                    return {
                        "state": "playing",
                        "time": 1,
                        "length": 600,
                        "rate": 0.67,
                        "information": {"category": {"meta": {"filename": "Show.S01E01.mkv"}}},
                    }, 200
                if cmd == "rate":
                    return {
                        "state": "playing",
                        "time": 1,
                        "length": 600,
                        "rate": 1,
                        "information": {"category": {"meta": {"filename": "Show.S01E01.mkv"}}},
                    }, 200
                return {"state": "playing", "rate": 1}, 200

            with (
                patch("server.vlc.check_vlc_http_running", return_value=True),
                patch("server.vlc._fetch_vlc_http", side_effect=fake_open_http),
                patch.object(server_vlc.vlc_event_broker, "notify_command"),
            ):
                r_open = self.client.post(
                    "/vlc/open",
                    json={"path": ep1},
                    headers=mob_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
            self.assertEqual(r_open.status_code, 200)
            self.assertEqual(r_open.get_json()["rate"], 1)
            self.assertIn(("rate", "1"), seen_cmds)

            # 3. Delayed 0.67x when VLC initializes new input after in_play is caught by follow-up status poll
            seen_cmds.clear()

            def fake_delayed_http(subpath, params=None, vlc_port=8080, vlc_pass="", conn=None):
                cmd = (params or {}).get("command")
                if cmd:
                    seen_cmds.append((cmd, (params or {}).get("val")))
                if cmd == "in_play":
                    return {"state": "stopped", "time": 0, "length": 0, "rate": 1}, 200
                if cmd == "rate":
                    return {
                        "state": "playing",
                        "time": 1,
                        "length": 650,
                        "rate": 1,
                        "information": {"category": {"meta": {"filename": "Show.S01E02.mkv"}}},
                    }, 200
                return {
                    "state": "playing",
                    "time": 1,
                    "length": 650,
                    "rate": 0.67,
                    "information": {"category": {"meta": {"filename": "Show.S01E02.mkv"}}},
                }, 200

            with (
                patch("server.vlc.check_vlc_http_running", return_value=True),
                patch("server.vlc._fetch_vlc_http", side_effect=fake_delayed_http),
                patch.object(server_vlc.vlc_event_broker, "notify_command"),
            ):
                r_open2 = self.client.post(
                    "/vlc/open",
                    json={"path": ep2},
                    headers=mob_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
                self.assertEqual(r_open2.status_code, 200)
                self.assertNotIn(("rate", "1"), seen_cmds)

                r_status = self.client.get(
                    "/vlc/status",
                    headers=mob_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
                self.assertEqual(r_status.status_code, 200)
                self.assertEqual(r_status.get_json()["rate"], 1)
                self.assertIn(("rate", "1"), seen_cmds)

        # 4. Playlist item selection (pl_play) resets 0.67x to 1.0x, while explicit user rate command is preserved
        seen_pl_cmds = []

        def fake_pl_http(subpath, params=None, vlc_port=8080, vlc_pass="", conn=None):
            cmd = (params or {}).get("command")
            if cmd:
                seen_pl_cmds.append((cmd, (params or {}).get("val")))
            if cmd == "pl_play":
                return {
                    "state": "playing",
                    "time": 0,
                    "length": 500,
                    "rate": 0.67,
                    "information": {"category": {"meta": {"filename": "Track2.mkv"}}},
                }, 200
            if cmd == "rate":
                val = float((params or {}).get("val") or 1)
                return {
                    "state": "playing",
                    "time": 10,
                    "length": 500,
                    "rate": val,
                    "information": {"category": {"meta": {"filename": "Track2.mkv"}}},
                }, 200
            return {"state": "playing", "rate": 0.5}, 200

        with (
            patch("server.vlc._fetch_vlc_http", side_effect=fake_pl_http),
            patch.object(server_vlc.vlc_event_broker, "notify_command"),
        ):
            r_pl = self.client.post(
                "/vlc/command",
                json={"command": "pl_play", "id": "4"},
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(r_pl.status_code, 200)
            self.assertEqual(r_pl.get_json()["rate"], 1)
            self.assertIn(("rate", "1"), seen_pl_cmds)

            seen_pl_cmds.clear()
            r_user_rate = self.client.post(
                "/vlc/command",
                json={"command": "rate", "val": "0.5"},
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(r_user_rate.status_code, 200)
            self.assertEqual(r_user_rate.get_json()["rate"], 0.5)
            self.assertEqual(seen_pl_cmds, [("rate", "0.5")])

    def test_web_state_qr_expiry_folder_status_and_open_logs_folder(self):
        with tempfile.TemporaryDirectory() as existing_dir:
            missing_dir = os.path.join(existing_dir, "missing_drive_folder")
            st = config_store.load_settings()
            orig_folders = list(st.get("vlc_media_folders") or [])
            st["vlc_media_folders"] = [existing_dir, missing_dir]
            config_store.save_settings(st)
            try:
                resp = self.client.get("/api/web/state", environ_base={"REMOTE_ADDR": "127.0.0.1"})
                self.assertEqual(resp.status_code, 200)
                data = resp.get_json()
                self.assertIn("qr_issued_at", data)
                self.assertIn("qr_expires_at", data)
                self.assertGreater(data["qr_expires_at"], data["qr_issued_at"])
                self.assertEqual(data["qr_ttl_seconds"], 600)
                self.assertGreaterEqual(data["qr_expires_in_sec"], 0)
                self.assertLessEqual(data["qr_expires_in_sec"], 600)
                self.assertIn("log_dir", data)

                self.assertEqual(data["vlc_media_folders"], [os.path.realpath(existing_dir)])
                status_map = {item["path"]: item["exists"] for item in data["vlc_media_folders_status"]}
                self.assertTrue(status_map[os.path.realpath(existing_dir)])
                self.assertFalse(status_map[os.path.realpath(missing_dir)])
            finally:
                st_restore = config_store.load_settings()
                st_restore["vlc_media_folders"] = orig_folders
                config_store.save_settings(st_restore)

        log_path = os.path.join(self._tmpdir.name, "sub", "test_server.log")
        with patch("server.routes_web.LOG_FILE", log_path), patch(
            "server.routes_web_system.open_folder_in_file_manager", return_value=True
        ) as mock_open_dir:
            r_open = self.client.post(
                "/api/web/logs/open-folder",
                headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
                environ_base={"REMOTE_ADDR": "127.0.0.1"},
            )
            self.assertEqual(r_open.status_code, 200)
            self.assertEqual(r_open.get_json()["log_dir"], os.path.dirname(os.path.abspath(log_path)))
            mock_open_dir.assert_called_once_with(os.path.dirname(os.path.abspath(log_path)))

    def test_dashboard_ux_navigation_countdown_logs_theme_and_tray_updates(self):
        from server import updates as server_updates

        html_resp = self.client.get("/", environ_base={"REMOTE_ADDR": "127.0.0.1"})
        self.assertEqual(html_resp.status_code, 200)
        html_txt = (
            html_resp.get_data(as_text=True)
            if hasattr(html_resp, "get_data")
            else b"".join(html_resp.response).decode("utf-8")
        )
        for expected in (
            'id="quickNav"',
            'id="statsStrip"',
            'id="qrExpiryBadge"',
            'id="logsSearchInput"',
            'id="logsAutoRefreshToggle"',
            'id="btnOpenLogsFolder"',
            'id="themeSwitcher"',
            'id="btnShutdownServer"',
            'role="tablist"',
            'role="tab"',
            'aria-selected="true"',
        ):
            self.assertIn(expected, html_txt)

        quick_nav_segment = html_txt.split('id="quickNav"', 1)[1].split("</nav>", 1)[0]
        self.assertNotIn("quick-nav-link active", quick_nav_segment)
        self.assertNotIn('aria-current="location"', quick_nav_segment)

        header_segment = html_txt.split("</header>", 1)[0]
        self.assertIn('data-action="shutdownServer"', header_segment)
        self.assertNotIn('id="serverPowerFooter"', html_txt)
        vlc_banner_segment = html_txt.split('id="vlcAlertBanner"', 1)[1].split('<div class="grid">', 1)[0]
        self.assertNotIn('data-action="shutdownServer"', vlc_banner_segment)

        # Tray update check & visual state indicator
        ctrl = server_tray.TrayController(server_port=5000)
        fake_upd_avail = {
            "status": "update_available",
            "current_version": "1.2.0",
            "update_available": True,
            "available_update": {"version": "9.9.9"},
        }
        with patch.object(server_updates.update_checker, "get_status", return_value=fake_upd_avail):
            self.assertIn("v9.9.9", ctrl._updates_menu_label())
            # No active clients -> blue update badge
            with patch("server.tray.get_active_clients", return_value=[]):
                badge_upd, title_upd = ctrl._compute_visual_state()
                self.assertEqual(badge_upd, (59, 130, 246, 255))
                self.assertIn("Update v9.9.9 available", title_upd)
            # Active clients -> green badge + update note in tooltip
            with patch("server.tray.get_active_clients", return_value=[{"device_id": "d1"}]):
                badge_act_upd, title_act_upd = ctrl._compute_visual_state()
                self.assertEqual(badge_act_upd, (16, 185, 129, 255))
                self.assertIn("Update v9.9.9 ready", title_act_upd)

        with patch.object(server_updates.update_checker, "check_for_updates", return_value=fake_upd_avail), patch.object(
            ctrl, "notify"
        ) as mock_notify:
            ctrl._run_update_check_sync()
            mock_notify.assert_called_once()
            self.assertIn("v9.9.9", mock_notify.call_args.args[1])

    def test_network_reachability_check_endpoint_and_states(self):
        from server import network_diagnostics

        network_diagnostics.reset_network_diagnostics_cache_for_tests()
        with (
            patch(
                "server.routes_web.detect_adapters",
                return_value=[{"name": "Wi-Fi", "ip": "192.168.1.50", "subnet_prefix": 24}],
            ),
            patch.object(runtime_state, "get_network_snapshot", return_value={"active_ip": "192.168.1.50"}),
            patch("server.network_diagnostics._probe_tcp_port", return_value=True),
            patch(
                "server.network_diagnostics._check_firewall_status",
                return_value=("allowed", "Inbound firewall allow rule active."),
            ),
        ):
            r_ok = self.client.post(
                "/api/web/network/check",
                headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
                environ_base={"REMOTE_ADDR": "127.0.0.1"},
            )
            self.assertEqual(r_ok.status_code, 200)
            nc = r_ok.get_json()["network_check"]
            self.assertEqual(nc["overall"], "ok")
            self.assertTrue(nc["adapter_ok"])
            self.assertTrue(nc["server_port_ok"])
            self.assertTrue(nc["vlc_port_ok"])
            self.assertEqual(nc["firewall_status"], "allowed")

        with (
            patch(
                "server.routes_web.detect_adapters",
                return_value=[{"name": "Wi-Fi", "ip": "192.168.1.50", "subnet_prefix": 24}],
            ),
            patch.object(runtime_state, "get_network_snapshot", return_value={"active_ip": "192.168.1.50"}),
            patch("server.network_diagnostics._probe_tcp_port", return_value=True),
            patch(
                "server.network_diagnostics._check_firewall_status",
                return_value=("not_configured", "No allow rule found."),
            ),
        ):
            r_warn = self.client.get("/api/web/network/check?force=1", environ_base={"REMOTE_ADDR": "127.0.0.1"})
            self.assertEqual(r_warn.status_code, 200)
            self.assertEqual(r_warn.get_json()["network_check"]["overall"], "warn")

        network_diagnostics.reset_network_diagnostics_cache_for_tests()

    def test_guest_auto_expiry_bulk_revoke_and_audit_trail(self):
        old_seen = time.time() - (10 * 86400.0)
        recent_seen = time.time() - 60.0
        cdata = config_store.load_clients()
        cdata["devices"] = {
            "admin-audit": {
                "device_id": "admin-audit",
                "name": "Owner Pixel",
                "role": "admin",
                "token": "admin_audit_tok",
                "paired_at": old_seen,
                "last_seen": old_seen,
                "last_ip": "192.168.1.10",
            },
            "guest-expired": {
                "device_id": "guest-expired",
                "name": "Old Guest",
                "role": "guest",
                "token": "guest_old_tok",
                "paired_at": old_seen,
                "last_seen": old_seen,
                "last_ip": "192.168.1.11",
            },
            "guest-fresh": {
                "device_id": "guest-fresh",
                "name": "Fresh Guest",
                "role": "guest",
                "token": "guest_fresh_tok",
                "paired_at": recent_seen,
                "last_seen": recent_seen,
                "last_ip": "192.168.1.12",
            },
        }
        config_store.save_clients(cdata)

        # Record a real command action for admin-audit and verify it surfaces in client list
        with patch("server.routes_mobile.set_system_volume", return_value=45):
            vol_resp = self.client.post(
                "/audio/volume",
                json={"volume": 45},
                headers={
                    "Authorization": "Bearer admin_audit_tok",
                    "X-LazyAssistant-Device-Id": "admin-audit",
                    "X-LazyAssistant-Device-Name": "Owner Pixel",
                },
                environ_base={"REMOTE_ADDR": "192.168.1.10"},
            )
            self.assertEqual(vol_resp.status_code, 200)

        # Configure 7-day auto-expiry -> guest-expired pruned, admin-audit & guest-fresh kept
        pol_resp = self.client.post(
            "/api/web/security/guest-policy",
            json={"guest_vlc_only": True, "guest_auto_expire_days": 7},
            headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(pol_resp.status_code, 200)
        pol_json = pol_resp.get_json()
        self.assertEqual(pol_json["guest_auto_expire_days"], 7)
        self.assertEqual(pol_json["pruned_count"], 1)

        state_resp = self.client.get("/api/web/state", environ_base={"REMOTE_ADDR": "127.0.0.1"})
        clients_by_id = {c["device_id"]: c for c in state_resp.get_json()["clients"]}
        self.assertIn("admin-audit", clients_by_id)
        self.assertNotIn("guest-expired", clients_by_id)
        self.assertIn("guest-fresh", clients_by_id)
        self.assertIn("45", clients_by_id["admin-audit"]["last_action"])

        # Bulk revoke remaining guest devices while keeping admin intact
        revoke_resp = self.client.post(
            "/api/web/clients/revoke-guests",
            headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(revoke_resp.status_code, 200)
        self.assertEqual(revoke_resp.get_json()["revoked_count"], 1)
        remaining = config_store.load_clients()["devices"]
        self.assertIn("admin-audit", remaining)
        self.assertNotIn("guest-fresh", remaining)

    def test_media_folder_scan_health_and_config_export_import(self):
        from server import vlc_library

        vlc_library.invalidate_folder_health_cache()
        with tempfile.TemporaryDirectory() as media_dir:
            sub = os.path.join(media_dir, "Season1")
            os.makedirs(sub, exist_ok=True)
            for fname in ("ep1.mkv", "ep2.mp4", "ost.flac", "ep1.srt", "list.m3u"):
                with open(os.path.join(sub, fname), "wb") as fh:
                    fh.write(b"x")

            st = config_store.load_settings()
            orig_settings = dict(st)
            st["vlc_media_folders"] = [media_dir]
            st["vlc_port"] = 8089
            st["guest_vlc_only"] = True
            st["guest_auto_expire_days"] = 30
            config_store.save_settings(st)

            try:
                state_resp = self.client.get("/api/web/state", environ_base={"REMOTE_ADDR": "127.0.0.1"})
                self.assertEqual(state_resp.status_code, 200)
                folder_stat = state_resp.get_json()["vlc_media_folders_status"][0]
                self.assertTrue(folder_stat["exists"])
                self.assertEqual(folder_stat["video_count"], 2)
                self.assertEqual(folder_stat["audio_count"], 1)
                self.assertEqual(folder_stat["subtitle_count"], 1)
                self.assertEqual(folder_stat["playlist_count"], 1)
                self.assertEqual(folder_stat["dir_count"], 1)
                self.assertEqual(folder_stat["total_media_count"], 4)

                # Export without secrets & with secrets
                exp_redacted = self.client.get("/api/web/config/export", environ_base={"REMOTE_ADDR": "127.0.0.1"})
                self.assertEqual(exp_redacted.status_code, 200)
                redacted_json = exp_redacted.get_json()
                self.assertEqual(redacted_json["schema"], "lazyass_server_config_v1")
                self.assertNotIn("secrets", redacted_json)

                exp_secrets = self.client.get(
                    "/api/web/config/export?include_secrets=1&download=1",
                    environ_base={"REMOTE_ADDR": "127.0.0.1"},
                )
                self.assertEqual(exp_secrets.status_code, 200)
                self.assertIn("attachment", exp_secrets.headers.get("Content-Disposition", ""))
                secrets_payload = exp_secrets.get_json()
                self.assertEqual(secrets_payload["settings"]["vlc_port"], 8089)
                self.assertEqual(secrets_payload["settings"]["guest_auto_expire_days"], 30)
                self.assertIn("master_token", secrets_payload["secrets"])

                # Mutate settings and verify import restores them
                mutated = config_store.load_settings()
                mutated["vlc_port"] = 8080
                mutated["guest_vlc_only"] = False
                config_store.save_settings(mutated)

                imp_resp = self.client.post(
                    "/api/web/config/import",
                    json=secrets_payload,
                    headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
                    environ_base={"REMOTE_ADDR": "127.0.0.1"},
                )
                self.assertEqual(imp_resp.status_code, 200)
                self.assertIn("vlc_port", imp_resp.get_json()["applied_keys"])
                restored = config_store.load_settings()
                self.assertEqual(restored["vlc_port"], 8089)
                self.assertTrue(restored["guest_vlc_only"])

                # Invalid schema or bad port rejected with 400
                bad_imp = self.client.post(
                    "/api/web/config/import",
                    json={"schema": "unknown_v0", "settings": {}},
                    headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
                    environ_base={"REMOTE_ADDR": "127.0.0.1"},
                )
                self.assertEqual(bad_imp.status_code, 400)
            finally:
                config_store.save_settings(orig_settings)

    def test_vlc_queue_folder_and_clear_resume_endpoints(self):
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "vlc-batch-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }
        server_vlc.reset_watch_history_caches_for_tests()
        with tempfile.TemporaryDirectory() as media_dir:
            vid1 = os.path.join(media_dir, "Ep01.mkv")
            vid2 = os.path.join(media_dir, "Ep10.mp4")
            vid_sub = os.path.join(media_dir, "Ep02.mp4")
            aud1 = os.path.join(media_dir, "Score.flac")
            sub1 = os.path.join(media_dir, "Ep01.srt")
            for p in (vid1, vid2, vid_sub, aud1, sub1):
                with open(p, "wb") as fh:
                    fh.write(b"media")

            st = config_store.load_settings()
            orig_folders = list(st.get("vlc_media_folders") or [])
            st["vlc_media_folders"] = [media_dir]
            config_store.save_settings(st)

            try:
                enqueued_cmds = []

                def fake_enqueue_http(subpath, params=None, vlc_port=8080, vlc_pass="", conn=None):
                    cmd = (params or {}).get("command")
                    if cmd == "in_enqueue":
                        enqueued_cmds.append((params or {}).get("input", ""))
                    return {"state": "playing", "length": 600, "time": 5}, 200

                with (
                    patch("server.vlc.check_vlc_http_running", return_value=True),
                    patch("server.vlc_pool._fetch_vlc_http", side_effect=fake_enqueue_http),
                    patch("server.vlc._fetch_vlc_http", side_effect=fake_enqueue_http),
                    patch.object(server_vlc.vlc_event_broker, "notify_command"),
                ):
                    q_resp = self.client.post(
                        "/vlc/media/queue-folder",
                        json={"path": media_dir, "media_kind": "video"},
                        headers=auth_headers,
                        environ_base={"REMOTE_ADDR": "192.168.1.30"},
                    )
                    self.assertEqual(q_resp.status_code, 200)
                    q_json = q_resp.get_json()
                    self.assertEqual(q_json["queued_count"], 3)
                    # Natural sort order: Ep01, Ep02, Ep10 (not Ep10 before Ep02; audio & srt excluded)
                    queued_names = [urllib.parse.unquote(u).rsplit("/", 1)[-1] for u in enqueued_cmds]
                    self.assertEqual(queued_names, ["Ep01.mkv", "Ep02.mp4", "Ep10.mp4"])

                # Disallowed path returns 403
                bad_q = self.client.post(
                    "/vlc/media/queue-folder",
                    json={"path": self._tmpdir.name, "media_kind": "all"},
                    headers=auth_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.30"},
                )
                self.assertEqual(bad_q.status_code, 403)

                # Record watch progress then clear via /vlc/resume/clear
                server_vlc.record_watch_progress(
                    8080,
                    {
                        "state": "playing",
                        "time": 240,
                        "length": 600,
                        "information": {"category": {"meta": {"filename": "Ep01.mkv", "title": "Ep01"}}},
                    },
                    force_flush=True,
                )
                before_browse = self.client.get(
                    f"/vlc/media/browse?folder={urllib.parse.quote(media_dir)}",
                    headers=auth_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.30"},
                ).get_json()
                ep1_before = next(e for e in before_browse["entries"] if e["name"] == "Ep01.mkv")
                self.assertEqual(ep1_before.get("resume_time_seconds"), 240)

                with patch.object(server_vlc.vlc_event_broker, "notify_command"):
                    clr_resp = self.client.post(
                        "/vlc/resume/clear",
                        json={"target": vid1, "filename": "Ep01.mkv", "title": "Ep01"},
                        headers=auth_headers,
                        environ_base={"REMOTE_ADDR": "192.168.1.30"},
                    )
                self.assertEqual(clr_resp.status_code, 200)
                self.assertGreaterEqual(clr_resp.get_json()["cleared_count"], 1)

                after_browse = self.client.get(
                    f"/vlc/media/browse?folder={urllib.parse.quote(media_dir)}",
                    headers=auth_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.30"},
                ).get_json()
                ep1_after = next(e for e in after_browse["entries"] if e["name"] == "Ep01.mkv")
                self.assertFalse(ep1_after.get("resume_time_seconds"))
            finally:
                st_restore = config_store.load_settings()
                st_restore["vlc_media_folders"] = orig_folders
                config_store.save_settings(st_restore)

    def test_startup_network_check_reports_and_caches_and_public_profile_warns(self):
        from server import network as server_network
        from server import network_diagnostics

        network_diagnostics.reset_network_diagnostics_cache_for_tests()
        try:
            netsh_private_rule = (
                "Rule Name: Lazy Assistant Companion\n"
                "Enabled: Yes\n"
                "Direction: In\n"
                "Profiles: Private\n"
                "Action: Allow\n"
                "LocalPort: 5000\n"
            )
            with (
                patch("server.network_diagnostics._check_output_quiet", side_effect=[netsh_private_rule, "Public"]),
            ):
                fw_status, fw_detail = network_diagnostics._check_windows_firewall_rule(5000)
                self.assertEqual(fw_status, "not_configured")
                self.assertIn("Public", fw_detail)

            with (
                patch(
                    "server.network.detect_adapters",
                    return_value=[{"name": "Wi-Fi", "ip": "192.168.1.50", "subnet_prefix": 24}],
                ),
                patch.object(runtime_state, "get_network_snapshot", return_value={"active_ip": "192.168.1.50"}),
                patch("server.network_diagnostics._probe_tcp_port", return_value=True),
                patch(
                    "server.network_diagnostics._check_firewall_status",
                    return_value=("blocked", "Inbound connections blocked by OS Firewall."),
                ),
                patch("server.tray.notify_tray") as mock_tray_notify,
                patch("server.network.notify_web_subscribers") as mock_sse,
            ):
                res = server_network.run_and_report_network_check(
                    trigger="startup",
                    force=True,
                    notify_tray_on_issue=True,
                )
                self.assertEqual(res["overall"], "error")
                mock_tray_notify.assert_called_once()
                mock_sse.assert_called_once_with(
                    "network_check",
                    {"overall": "error", "trigger": "startup"},
                )

            state_resp = self.client.get("/api/web/state", environ_base={"REMOTE_ADDR": "127.0.0.1"})
            self.assertEqual(state_resp.status_code, 200)
            cached = state_resp.get_json()["network_check"]
            self.assertIsNotNone(cached)
            self.assertEqual(cached["overall"], "error")
            self.assertEqual(cached["firewall_status"], "blocked")

            # Bound UDP discovery false warns even when TCP + firewall pass
            with (
                patch(
                    "server.network.detect_adapters",
                    return_value=[{"name": "Wi-Fi", "ip": "192.168.1.50", "subnet_prefix": 24}],
                ),
                patch.object(runtime_state, "get_network_snapshot", return_value={"active_ip": "192.168.1.50"}),
                patch("server.network_diagnostics._probe_tcp_port", return_value=True),
                patch(
                    "server.network_diagnostics._check_firewall_status",
                    return_value=("allowed", "Inbound firewall allow rule active."),
                ),
                patch.object(runtime_state, "is_udp_discovery_listening", return_value=False),
                patch("server.network.notify_web_subscribers"),
            ):
                udp_warn = server_network.run_and_report_network_check(
                    trigger="test_udp",
                    force=True,
                    notify_tray_on_issue=False,
                )
                self.assertEqual(udp_warn["overall"], "warn")
                self.assertFalse(udp_warn["udp_discovery_ok"])
                self.assertTrue(any("5001" in h for h in udp_warn["hints"]))
        finally:
            network_diagnostics.reset_network_diagnostics_cache_for_tests()

    def test_dashboard_includes_help_modal_and_network_alert_banner(self):
        resp = self.client.get("/", environ_base={"REMOTE_ADDR": "127.0.0.1"})
        self.assertEqual(resp.status_code, 200)
        html_text = (
            resp.get_data(as_text=True)
            if hasattr(resp, "get_data")
            else resp._data.decode("utf-8")
        )
        for token in (
            'id="btnOpenHelpModal"',
            'id="helpBtnAlertDot"',
            'id="navNetworkAlertDot"',
            'id="networkAlertBanner"',
            'id="helpModal"',
            'id="tabHelpGuide"',
            'id="tabHelpFaq"',
            'id="helpGuidePanel"',
            'id="helpFaqPanel"',
            'id="guideStep1Badge"',
            'id="faqFirewallCmdCode"',
            'id="faqSearchInput"',
            'data-action="runReachabilityFromHelpModal"',
        ):
            self.assertIn(token, html_text)

    def test_autostart_cache_ttl_and_invalidation(self):
        from server import autostart

        autostart.invalidate_autostart_cache()
        try:
            with patch("server.autostart.get_launch_command_str", return_value="/usr/bin/python3 app.py") as mock_cmd:
                first = autostart.get_autostart_status()
                second = autostart.get_autostart_status()
                self.assertEqual(first, second)
                self.assertEqual(mock_cmd.call_count, 1)

                autostart.invalidate_autostart_cache()
                third = autostart.get_autostart_status()
                self.assertEqual(third, first)
                self.assertEqual(mock_cmd.call_count, 2)
        finally:
            autostart.invalidate_autostart_cache()

    def test_runtime_state_snapshot_helpers_and_shutdown_wakes_subscribers(self):
        from server import event_broker

        orig_snap = runtime_state.get_network_snapshot()
        orig_port, orig_pin, orig_token = runtime_state.get_pairing_config()
        runtime_state.shutdown_event.clear()

        sub_q = event_broker.subscribe_system()
        web_q = event_broker.subscribe_web()
        try:
            self.assertEqual(runtime_state.get_admin_pin(), orig_pin)
            self.assertEqual(runtime_state.get_master_token(), orig_token)
            self.assertGreater(orig_port, 0)

            runtime_state.apply_monitored_adapter({"name": "EthTest", "ip": "10.20.30.40", "subnet_prefix": 24})
            net_snap = runtime_state.get_network_snapshot()
            self.assertEqual(net_snap["adapter_name"], "EthTest")
            self.assertEqual(net_snap["active_ip"], "10.20.30.40")
            self.assertEqual(net_snap["selected_adapter"]["subnet_prefix"], 24)

            runtime_state.request_server_shutdown()
            self.assertTrue(runtime_state.shutdown_event.is_set())
            self.assertIsNone(sub_q.get_nowait())
            self.assertIsNone(web_q.get_nowait())
        finally:
            event_broker.unsubscribe_system(sub_q)
            event_broker.unsubscribe_web(web_q)
            runtime_state.shutdown_event.clear()
            if orig_snap.get("selected_adapter"):
                runtime_state.set_adapter(orig_snap["selected_adapter"])
            runtime_state.dismiss_ip_alert()

    def test_dashboard_csp_header_no_inline_handlers_and_no_baked_secrets(self):
        import re

        resp = self.client.get("/", environ_base={"REMOTE_ADDR": "127.0.0.1"})
        self.assertEqual(resp.status_code, 200)
        csp = resp.headers.get("Content-Security-Policy", "")
        self.assertIn("default-src 'self'", csp)
        self.assertIn("script-src 'self'", csp)
        self.assertIn("style-src 'self'", csp)

        html_text = (
            resp.get_data(as_text=True)
            if hasattr(resp, "get_data")
            else resp._data.decode("utf-8")
        )
        self.assertIsNone(
            re.search(r'\bon(?:click|change|input|toggle)\s*=', html_text, re.IGNORECASE)
        )
        self.assertNotIn("__INITIAL_PIN__", html_text)
        self.assertNotIn("__INITIAL_TOKEN__", html_text)
        token = runtime_state.get_master_token()
        if token:
            self.assertNotIn(token, html_text)

    def test_vlc_end_action_countdown_wakes_immediately_on_cancel(self):
        from server import vlc_end_action

        cancel_ev = threading.Event()
        with vlc_end_action._vlc_end_action_lock:
            vlc_end_action._vlc_end_countdown_gen += 1
            gen = vlc_end_action._vlc_end_countdown_gen
            vlc_end_action._vlc_end_action_state.update(
                {
                    "armed": True,
                    "action": "sleep",
                    "mode": "after_playlist",
                    "grace_seconds": 10,
                    "countdown_remaining": 10,
                    "vlc_port": 8080,
                    "vlc_pass": "vlcpass",
                    "countdown_event": cancel_ev,
                }
            )

        with (
            patch("server.tray.notify_tray"),
            patch("server.vlc_end_action._emit_vlc_end_action_update"),
            patch("server.vlc_end_action._execute_vlc_end_power_action") as mock_exec,
        ):
            t0 = time.monotonic()
            countdown_thread = threading.Thread(
                target=vlc_end_action._run_end_action_countdown,
                args=(gen, "sleep", "after_playlist", 10, 8080, "vlcpass"),
                kwargs={"cancel_event": cancel_ev},
                daemon=True,
            )
            countdown_thread.start()
            time.sleep(0.05)
            vlc_end_action.cancel_vlc_end_action(source_device_id="unit-test")
            countdown_thread.join(timeout=0.5)
            elapsed = time.monotonic() - t0

        self.assertFalse(countdown_thread.is_alive())
        self.assertLess(elapsed, 0.5)
        mock_exec.assert_not_called()

    def test_api_web_state_uses_cached_vlc_http_status_without_reprobing(self):
        with (
            patch("server.vlc_broker.VlcEventBroker.get_cached_http_status", return_value=True),
            patch("server.vlc.check_vlc_http_running") as mock_probe,
        ):
            resp = self.client.get("/api/web/state", environ_base={"REMOTE_ADDR": "127.0.0.1"})

        self.assertEqual(resp.status_code, 200)
        payload = json.loads(
            resp.get_data(as_text=True) if hasattr(resp, "get_data") else resp._data.decode("utf-8")
        )
        self.assertTrue(payload.get("vlc", {}).get("running"))
        mock_probe.assert_not_called()

    def test_vlc_subtitle_scale_coalesces_concurrent_requests(self):
        from server import vlc_state

        sent_keys = []
        normal_entered = threading.Event()
        allow_continue = threading.Event()

        def fake_with_vlc_conn(vlc_port, vlc_pass, fn, pooled=True):
            def send_req(params=None):
                val = (params or {}).get("val")
                sent_keys.append(val)
                if val == "subtitle-text-scale-normal":
                    normal_entered.set()
                    allow_continue.wait(timeout=1.5)
                return {"sub_text_scale": 100}, 200

            return fn(send_req)

        with vlc_state._SUB_SCALE_COALESCE_LOCK:
            vlc_state._SUB_SCALE_ACTIVE.clear()

        owner_result = {}

        def run_owner():
            owner_result["res"] = vlc_state._execute_vlc_subtitle_scale(120, 8080, "vlcpass")

        with patch("server.vlc_state._with_vlc_conn", side_effect=fake_with_vlc_conn):
            owner_thread = threading.Thread(target=run_owner, daemon=True)
            owner_thread.start()
            self.assertTrue(normal_entered.wait(timeout=1.0))

            coalesced_data, coalesced_code = vlc_state._execute_vlc_subtitle_scale(140, 8080, "vlcpass")
            allow_continue.set()
            owner_thread.join(timeout=2.0)

        self.assertEqual(coalesced_code, 200)
        self.assertEqual(coalesced_data.get("sub_text_scale"), 140)
        self.assertIn("res", owner_result)
        final_data, final_code = owner_result["res"]
        self.assertEqual(final_code, 200)
        self.assertEqual(final_data.get("sub_text_scale"), 140)
        self.assertEqual(sent_keys.count("subtitle-text-scale-normal"), 1)
        self.assertEqual(sent_keys.count("subtitle-text-scale-up"), 4)

    def test_dashboard_modular_qr_and_help_assets_and_csp(self):
        resp = self.client.get("/", environ_base={"REMOTE_ADDR": "127.0.0.1"})
        self.assertEqual(resp.status_code, 200)
        csp = resp.headers.get("Content-Security-Policy", "")
        self.assertIn("script-src 'self'", csp)
        html_text = (
            resp.get_data(as_text=True)
            if hasattr(resp, "get_data")
            else resp._data.decode("utf-8")
        )
        self.assertIn("/static/dashboard_qr.js", html_text)
        self.assertIn("/static/dashboard_help.js", html_text)

        for asset_path in ("/static/dashboard_qr.js", "/static/dashboard_help.js"):
            asset_resp = self.client.get(asset_path, environ_base={"REMOTE_ADDR": "127.0.0.1"})
            self.assertEqual(asset_resp.status_code, 200)
            self.assertIn("javascript", (asset_resp.mimetype or "").lower())

    def test_security_headers_json_errors_and_payload_limit(self):
        self.assertEqual(
            lazy_assistant_server.app.config.get("MAX_CONTENT_LENGTH"),
            lazy_assistant_server.MAX_REQUEST_BODY_BYTES,
        )

        # Global security headers are applied to standard API responses
        health_resp = self.client.get("/health", environ_base={"REMOTE_ADDR": "192.168.1.40"})
        self.assertEqual(health_resp.status_code, 200)
        self.assertEqual(health_resp.headers.get("X-Content-Type-Options"), "nosniff")
        self.assertEqual(health_resp.headers.get("X-Frame-Options"), "DENY")
        self.assertEqual(health_resp.headers.get("Referrer-Policy"), "no-referrer")

        # Remote unauthenticated request to unknown route fails closed (401) with security headers
        unauth_resp = self.client.get("/does/not/exist", environ_base={"REMOTE_ADDR": "192.168.1.40"})
        self.assertEqual(unauth_resp.status_code, 401)
        self.assertEqual(unauth_resp.headers.get("X-Content-Type-Options"), "nosniff")

        # Missing endpoint returns JSON 404 with security headers on localhost
        not_found_resp = self.client.get("/api/web/does_not_exist", environ_base={"REMOTE_ADDR": "127.0.0.1"})
        self.assertEqual(not_found_resp.status_code, 404)
        self.assertEqual(not_found_resp.get_json().get("error"), "Endpoint not found.")
        self.assertEqual(not_found_resp.headers.get("X-Content-Type-Options"), "nosniff")

        # Disallowed method returns JSON 405
        method_resp = self.client.post("/health", environ_base={"REMOTE_ADDR": "127.0.0.1"})
        self.assertEqual(method_resp.status_code, 405)
        self.assertIn("error", method_resp.get_json())

        # Oversized request body returns JSON 413
        oversized = "x" * (lazy_assistant_server.MAX_REQUEST_BODY_BYTES + 128)
        too_large_resp = self.client.post(
            "/pair",
            data=oversized,
            environ_base={"REMOTE_ADDR": "192.168.1.40"},
        )
        self.assertEqual(too_large_resp.status_code, 413)
        self.assertIn("error", too_large_resp.get_json())

    def test_static_asset_caching_and_font_cache_control(self):
        from server import dashboard_ui

        dashboard_ui.clear_static_asset_cache()
        content1, mime1, etag1 = dashboard_ui.load_static_asset_with_etag("dashboard.js")
        self.assertIsNotNone(content1)
        self.assertTrue(mime1.startswith("application/javascript"))
        self.assertTrue(bool(etag1))

        # Second load hits the mtime-aware cache without re-reading from disk
        with patch("builtins.open", side_effect=AssertionError("expected cached static asset")):
            content2, mime2, etag2 = dashboard_ui.load_static_asset_with_etag("dashboard.js")
        self.assertEqual(content1, content2)
        self.assertEqual(mime1, mime2)
        self.assertEqual(etag1, etag2)

        # Font assets are served with long-lived immutable caching; CSS/JS use no-cache + ETag
        font_resp = self.client.get("/static/plus_jakarta_sans.ttf", environ_base={"REMOTE_ADDR": "127.0.0.1"})
        self.assertEqual(font_resp.status_code, 200)
        self.assertEqual(font_resp.headers.get("Cache-Control"), "public, max-age=604800, immutable")
        self.assertTrue(bool(font_resp.headers.get("ETag")))

        css_resp = self.client.get("/static/dashboard.css", environ_base={"REMOTE_ADDR": "127.0.0.1"})
        self.assertEqual(css_resp.status_code, 200)
        self.assertEqual(css_resp.headers.get("Cache-Control"), "no-cache")
        self.assertTrue(bool(css_resp.headers.get("ETag")))

    def test_mobile_sse_queue_full_evicts_oldest_event(self):
        from server import event_broker

        sub_q = event_broker.subscribe_system(maxsize=2)
        try:
            event_broker.broadcast_system_event("volume_changed", {"volume": 10})
            event_broker.broadcast_system_event("volume_changed", {"volume": 20})
            event_broker.broadcast_system_event("volume_changed", {"volume": 30})

            events = [json.loads(sub_q.get_nowait()), json.loads(sub_q.get_nowait())]
            self.assertEqual([e["data"]["volume"] for e in events], [20, 30])
            self.assertTrue(sub_q.empty())
        finally:
            event_broker.unsubscribe_system(sub_q)

    def test_pairing_card_readiness_strip_and_three_step_guide(self):
        resp = self.client.get("/", environ_base={"REMOTE_ADDR": "127.0.0.1"})
        self.assertEqual(resp.status_code, 200)
        html = (
            resp.get_data(as_text=True)
            if hasattr(resp, "get_data")
            else b"".join(resp.response).decode("utf-8")
        )

        for marker in (
            'id="pairingReadinessStrip"',
            'id="pairingReadyServer"',
            'id="pairingReadyFirewall"',
            'id="pairingReadyPaired"',
            'id="pairingStepsGuide"',
            "Same Wi-Fi:",
            "Scan QR:",
            "Confirm or Manual:",
        ):
            self.assertIn(marker, html)

        csp = resp.headers.get("Content-Security-Policy", "")
        self.assertIn("script-src 'self'", csp)
        self.assertNotIn('onclick="', html.lower())

    def test_security_six_char_admin_code_and_reject_four_digit_pin(self):
        from server.runtime_state import ADMIN_PIN_ALPHABET, generate_admin_pin, is_valid_admin_pin, normalize_admin_pin

        code = generate_admin_pin()
        self.assertEqual(len(code), 6)
        self.assertTrue(all(ch in ADMIN_PIN_ALPHABET for ch in code))
        self.assertTrue(is_valid_admin_pin(code))
        self.assertEqual(normalize_admin_pin(" a7k9m2 "), "A7K9M2")
        self.assertFalse(is_valid_admin_pin("4242"))
        self.assertFalse(is_valid_admin_pin("12345"))
        self.assertFalse(is_valid_admin_pin("ABCDEFG"))

        # set_admin_pin rejects legacy 4-digit PIN
        with self.assertRaises(ValueError):
            runtime_state.set_admin_pin("4242")

        # Case-insensitive 6-char Admin code succeeds on /pair
        ok = self.raw_client.post(
            "/pair",
            json={"pin": "a7k9m2", "device_id": "case-dev-1", "device_name": "Lowercase Test"},
            environ_base={"REMOTE_ADDR": "192.168.1.91"},
        )
        self.assertEqual(ok.status_code, 200)
        self.assertEqual(ok.get_json()["role"], "admin")

        # Legacy 4-digit PIN rejected on /pair
        bad = self.raw_client.post(
            "/pair",
            json={"pin": "4242", "device_id": "legacy-dev-1", "device_name": "Legacy 4d"},
            environ_base={"REMOTE_ADDR": "192.168.1.92"},
        )
        self.assertEqual(bad.status_code, 401)

        # Backup import rejects legacy 4-digit PIN
        bad_import = self.client.post(
            "/api/web/config/import",
            json={"schema": "lazy_assistant_backup_v1", "settings": {}, "secrets": {"admin_pin": "4242"}},
            headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(bad_import.status_code, 400)

    def test_security_guest_clients_403_admin_overwrite_and_revoked_reentry_blocked(self):
        # Pair legitimate Admin device
        r_admin = self.raw_client.post(
            "/pair",
            json={"pin": "A7K9M2", "device_id": "protected-admin-1", "device_name": "Owner Phone"},
            environ_base={"REMOTE_ADDR": "192.168.1.30"},
        )
        self.assertEqual(r_admin.status_code, 200)
        admin_tok = r_admin.get_json()["token"]

        # Fetch Guest QR
        web_state = self.client.get("/api/web/state", environ_base={"REMOTE_ADDR": "127.0.0.1"}).get_json()
        guest_qr = json.loads(web_state["guest_qr"])

        # Guest cannot overwrite an existing Admin device_id
        r_overwrite = self.raw_client.post(
            "/pair",
            json={
                "pin": "",
                "device_id": "protected-admin-1",
                "device_name": "Hijacker",
                "role": "guest",
                "host": guest_qr["host"],
                "port": guest_qr["port"],
                "ts": guest_qr["ts"],
                "sig": guest_qr["sig"],
                "cert_fp": guest_qr.get("cert_fp", ""),
            },
            environ_base={"REMOTE_ADDR": "192.168.1.31"},
        )
        self.assertEqual(r_overwrite.status_code, 403)

        # Pair a legitimate Guest device
        r_guest = self.raw_client.post(
            "/pair",
            json={
                "pin": "",
                "device_id": "guest-only-1",
                "device_name": "Guest Phone",
                "role": "guest",
                "host": guest_qr["host"],
                "port": guest_qr["port"],
                "ts": guest_qr["ts"],
                "sig": guest_qr["sig"],
                "cert_fp": guest_qr.get("cert_fp", ""),
            },
            environ_base={"REMOTE_ADDR": "192.168.1.32"},
        )
        self.assertEqual(r_guest.status_code, 200)
        guest_tok = r_guest.get_json()["token"]

        # Guest calling GET /clients gets 403 Forbidden
        r_clients_guest = self.client.get(
            "/clients",
            headers={"Authorization": f"Bearer {guest_tok}", "X-LazyAssistant-Device-Id": "guest-only-1"},
            environ_base={"REMOTE_ADDR": "192.168.1.32"},
        )
        self.assertEqual(r_clients_guest.status_code, 403)

        # Admin calling GET /clients succeeds
        r_clients_admin = self.client.get(
            "/clients",
            headers={"Authorization": f"Bearer {admin_tok}", "X-LazyAssistant-Device-Id": "protected-admin-1"},
            environ_base={"REMOTE_ADDR": "192.168.1.30"},
        )
        self.assertEqual(r_clients_admin.status_code, 200)

        # Revoke guest-only-1; Guest QR cannot self-unrevoke it
        r_revoke = self.client.post(
            "/api/web/clients/revoke",
            json={"device_id": "guest-only-1"},
            headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(r_revoke.status_code, 200)

        r_self_unrevoke = self.raw_client.post(
            "/pair",
            json={
                "pin": "",
                "device_id": "guest-only-1",
                "device_name": "Guest Reentry",
                "role": "guest",
                "host": guest_qr["host"],
                "port": guest_qr["port"],
                "ts": guest_qr["ts"],
                "sig": guest_qr["sig"],
                "cert_fp": guest_qr.get("cert_fp", ""),
            },
            environ_base={"REMOTE_ADDR": "192.168.1.32"},
        )
        self.assertEqual(r_self_unrevoke.status_code, 403)

        # Admin code CAN re-pair and clear revocation
        r_admin_repair = self.raw_client.post(
            "/pair",
            json={"pin": "A7K9M2", "device_id": "guest-only-1", "device_name": "Restored Device"},
            environ_base={"REMOTE_ADDR": "192.168.1.32"},
        )
        self.assertEqual(r_admin_repair.status_code, 200)

    def test_security_strict_cert_fp_when_tls_active_and_static_asset_hardening(self):
        from server.auth import compute_qr_hmac, verify_qr_signature

        fp = "aa" * 32
        ts_ms = int(time.time() * 1000)
        unpinned_v1_sig = compute_qr_hmac("192.168.1.10", 5000, "admin", ts_ms, runtime_state.auth_token, cert_fp="")
        pinned_v2_sig = compute_qr_hmac("192.168.1.10", 5000, "admin", ts_ms, runtime_state.auth_token, cert_fp=fp)

        with patch("server.auth.get_cert_sha256_fingerprint", return_value=fp):
            # Unpinned v=1 signature MUST be rejected when TLS cert fingerprint is active
            self.assertFalse(verify_qr_signature("admin", ts_ms, unpinned_v1_sig, "192.168.1.10", 5000, cert_fp=""))
            # Pinned v=2 signature succeeds with matching fingerprint
            self.assertTrue(verify_qr_signature("admin", ts_ms, pinned_v2_sig, "192.168.1.10", 5000, cert_fp=fp))

        # Static dashboard QR rendering uses canvas/safe DOM rather than innerHTML
        qr_js_path = os.path.join(os.path.dirname(os.path.dirname(__file__)), "server", "static", "dashboard_qr.js")
        with open(qr_js_path, "r", encoding="utf-8") as fh:
            qr_js = fh.read()
        self.assertNotIn("innerHTML", qr_js)
        self.assertIn("replaceChildren", qr_js)

        # Static dashboard render validates update artifact URL protocol as https:
        render_js_path = os.path.join(os.path.dirname(os.path.dirname(__file__)), "server", "static", "dashboard_render.js")
        with open(render_js_path, "r", encoding="utf-8") as fh:
            render_js = fh.read()
        self.assertIn("parsedUrl.protocol === 'https:'", render_js)

        # Dashboard HTML copy no longer references 4-digit PIN
        html_path = os.path.join(os.path.dirname(os.path.dirname(__file__)), "server", "static", "dashboard.html")
        with open(html_path, "r", encoding="utf-8") as fh:
            dash_html = fh.read()
        self.assertNotIn("4-digit", dash_html.lower())


if __name__ == "__main__":
    unittest.main()
