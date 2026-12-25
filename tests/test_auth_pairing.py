# Domain test suite split from tests/test_server.py.
import copy  # noqa: F401
import html  # noqa: F401
import io  # noqa: F401
import json  # noqa: F401
import logging  # noqa: F401
import os  # noqa: F401
import pathlib  # noqa: F401
import secrets  # noqa: F401
import sys  # noqa: F401
import tempfile  # noqa: F401
import threading  # noqa: F401
import time  # noqa: F401
import types  # noqa: F401
import unittest
import urllib.parse  # noqa: F401
from unittest.mock import MagicMock, patch  # noqa: F401

from tests.test_helpers import (  # noqa: F401
    API_VERSION,
    CERT_FILE,
    KEY_FILE,
    SERVER_VERSION,
    USER_DATA_DIR,
    BaseServerTestCase,
    TlsCertManager,
    _FakeHttpResponse,
    _web_event_subscribers,
    _web_subscribers_lock,
    config_store,
    get_user_data_dir,
    lazy_assistant_server,
    runtime_state,
    server_autostart,
    server_routes_web,
    server_tray,
    server_vlc,
    server_vlc_end_action,
    server_vlc_media,
)


class TestAuthPairingTests(BaseServerTestCase):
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

    def test_get_clients_snapshot_updates_on_save(self):
        snap1 = config_store.get_clients_snapshot()
        self.assertEqual(snap1["devices"], {})

        updated = copy.deepcopy(snap1)
        updated["devices"]["dev-snap-1"] = {"token": "tok-1", "role": "admin", "name": "SnapPhone"}
        config_store.save_clients(updated)

        snap2 = config_store.get_clients_snapshot()
        self.assertIn("dev-snap-1", snap2["devices"])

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
