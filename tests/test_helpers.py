# Shared Flask test shim, auto-signing test client, and base integration test case for server test suites.
import copy
import html  # noqa: F401
import importlib.util
import io
import json
import logging  # noqa: F401
import os
import pathlib  # noqa: F401
import secrets
import sys
import tempfile
import threading  # noqa: F401
import time
import types
import unittest
import urllib.parse
from unittest.mock import MagicMock, patch  # noqa: F401


def _install_flask_test_shim_if_missing():
    """Provide a lightweight stdlib Flask test shim when Flask is absent in minimal CI/build containers."""
    if "flask" in sys.modules or importlib.util.find_spec("flask") is not None:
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
from server import autostart as server_autostart  # noqa: E402, F401
from server import routes_web as server_routes_web  # noqa: E402
from server import tray as server_tray  # noqa: E402, F401
from server import vlc as server_vlc  # noqa: E402
from server import vlc_end_action as server_vlc_end_action  # noqa: E402
from server import vlc_media as server_vlc_media  # noqa: E402, F401
from server.config import (  # noqa: E402, F401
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
from server.network import TlsCertManager  # noqa: E402, F401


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


class BaseServerTestCase(unittest.TestCase):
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
        server_routes_web._LAST_GUEST_PRUNE_MONO = 0.0
        server_routes_web._clear_qr_cache()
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
        server_routes_web._LAST_GUEST_PRUNE_MONO = 0.0
        server_routes_web._clear_qr_cache()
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
