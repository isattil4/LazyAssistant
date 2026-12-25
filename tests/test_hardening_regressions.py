# Regression tests for security hardening, presence tracking, dashboard secret omission, and server-minted QR invites.
import json
import os
import tempfile
import time
import unittest
from unittest.mock import patch

from tests.test_helpers import (
    BaseServerTestCase,
    config_store,
    lazy_assistant_server,
    runtime_state,
    server_routes_web,
    server_vlc,
)


class HardeningRegressionsTests(BaseServerTestCase):
    def _pair_device(self, dev_id, name, role="admin"):
        pin = runtime_state.get_server_runtime_snapshot()["admin_pin"]
        resp = self.client.post(
            "/pair",
            json={"pin": pin, "device_id": dev_id, "device_name": name, "role": role},
            environ_base={"REMOTE_ADDR": "192.168.1.40"},
        )
        self.assertEqual(resp.status_code, 200)
        return resp.get_json()

    def test_mismatched_device_id_rejected_with_401_without_cloning(self):
        paired = self._pair_device("orig-dev-1", "Original Phone", role="admin")
        tok = paired["token"]

        resp = self.client.get(
            "/status",
            headers={
                "Authorization": f"Bearer {tok}",
                "X-Device-Id": "impostor-dev-2",
                "X-Device-Name": "Clone Phone",
            },
            environ_base={"REMOTE_ADDR": "192.168.1.41"},
        )
        self.assertEqual(resp.status_code, 401)
        devices = config_store.load_clients().get("devices", {})
        self.assertIn("orig-dev-1", devices)
        self.assertNotIn("impostor-dev-2", devices)

    def test_qr_signature_accepts_master_token_only_and_rejects_device_token(self):
        from server.auth import compute_qr_hmac, verify_qr_signature

        paired = self._pair_device("admin-qr-signer", "Admin Phone", role="admin")
        dev_tok = paired["token"]
        master_tok = runtime_state.get_server_runtime_snapshot()["auth_token"]
        ts_now = int(time.time() * 1000)

        master_sig = compute_qr_hmac("192.168.1.10", 5000, "guest", ts_now, master_tok)
        self.assertTrue(verify_qr_signature("guest", ts_now, master_sig, host="192.168.1.10", port=5000))

        dev_sig = compute_qr_hmac("192.168.1.10", 5000, "guest", ts_now, dev_tok)
        self.assertFalse(verify_qr_signature("guest", ts_now, dev_sig, host="192.168.1.10", port=5000))

    def test_clients_qr_endpoint_admin_only_and_minted_payload_pairs(self):
        admin = self._pair_device("qr-admin-dev", "Admin Phone", role="admin")
        # Create a guest device directly via role downgrade or master-signed guest QR
        guest_qr_resp = self.client.post(
            "/clients/qr",
            json={"role": "guest"},
            headers={"Authorization": f"Bearer {admin['token']}", "X-Device-Id": "qr-admin-dev"},
            environ_base={"REMOTE_ADDR": "192.168.1.40"},
        )
        self.assertEqual(guest_qr_resp.status_code, 200)
        guest_qr_data = guest_qr_resp.get_json()
        self.assertEqual(guest_qr_data["role"], "guest")
        parsed_payload = json.loads(guest_qr_data["qr_payload"])
        self.assertEqual(parsed_payload["type"], "lazyass_connection")
        self.assertEqual(parsed_payload["role"], "guest")
        self.assertIn("sig", parsed_payload)

        # Pair a guest device using the server-minted QR payload
        pair_guest = self.client.post(
            "/pair",
            json={
                "device_id": "qr-guest-dev",
                "device_name": "Guest Phone",
                "host": parsed_payload["host"],
                "port": parsed_payload["port"],
                "role": parsed_payload["role"],
                "ts": parsed_payload["ts"],
                "sig": parsed_payload["sig"],
                "cert_fp": parsed_payload.get("cert_fp", ""),
            },
            environ_base={"REMOTE_ADDR": "192.168.1.42"},
        )
        self.assertEqual(pair_guest.status_code, 200)
        guest_tok = pair_guest.get_json()["token"]
        self.assertEqual(pair_guest.get_json()["role"], "guest")

        # Guest must receive 403 when attempting to mint invite QR codes
        forbidden = self.client.post(
            "/clients/qr",
            json={"role": "admin"},
            headers={"Authorization": f"Bearer {guest_tok}", "X-Device-Id": "qr-guest-dev"},
            environ_base={"REMOTE_ADDR": "192.168.1.42"},
        )
        self.assertEqual(forbidden.status_code, 403)

    def test_pair_checks_admin_code_first_without_qr_hmac_check(self):
        pin = runtime_state.get_server_runtime_snapshot()["admin_pin"]
        with patch("server.routes_mobile_clients.verify_qr_signature") as mock_verify:
            resp = self.client.post(
                "/pair",
                json={"pin": pin, "device_id": "pin-first-dev", "device_name": "Pin Phone"},
                environ_base={"REMOTE_ADDR": "192.168.1.45"},
            )
            self.assertEqual(resp.status_code, 200)
            mock_verify.assert_not_called()

    def test_is_guest_vlc_only_fails_closed_on_exception(self):
        from server.auth import is_guest_vlc_only

        with patch("server.auth.load_settings", side_effect=OSError("disk error")):
            self.assertTrue(is_guest_vlc_only())

    def test_pair_rate_limiter_evicts_unlocked_before_active_lockout(self):
        from server.auth_guards import PairRateLimiter

        limiter = PairRateLimiter(max_failures=2, window_seconds=60.0, lockout_seconds=300.0, max_tracked=3)
        limiter.record_failure("10.0.0.1")
        limiter.record_failure("10.0.0.1")
        self.assertTrue(limiter.is_blocked("10.0.0.1")[0])

        limiter.record_failure("10.0.0.2")
        limiter.record_failure("10.0.0.3")
        limiter.record_failure("10.0.0.4")

        # Active lockout entry 10.0.0.1 must survive eviction of older unlocked entry 10.0.0.2
        self.assertTrue(limiter.is_blocked("10.0.0.1")[0])

    def test_vlcrc_autoconfig_avoids_duplicate_core_section(self):
        with tempfile.TemporaryDirectory() as tmp:
            vlcrc_path = os.path.join(tmp, "vlcrc")
            with open(vlcrc_path, "w", encoding="utf-8") as fh:
                fh.write("[core]\nverbose=1\n\n[qt]\nqt-privacy-ask=0\n")

            with (
                patch("server.vlc_desktop.get_vlcrc_path", return_value=vlcrc_path),
                patch("server.vlc_desktop.is_vlc_process_running", return_value=False),
                patch("server.vlc_desktop.load_settings", return_value={}),
                patch("server.vlc_desktop.save_settings"),
            ):
                server_vlc.autoconfig_vlc_lua_http(custom_password="secretpassword123", port=8089)

            with open(vlcrc_path, "r", encoding="utf-8") as fh:
                content = fh.read()
            self.assertEqual(content.count("[core]"), 1)
            core_idx = content.index("[core]")
            qt_idx = content.index("[qt]")
            self.assertLess(core_idx, content.index("extraintf=http"))
            self.assertLess(content.index("extraintf=http"), qt_idx)
            self.assertLess(content.index("http-port=8089"), qt_idx)
            self.assertLess(content.index("http-password=secretpassword123"), qt_idx)

    def test_is_vlc_process_running_uses_configured_port(self):
        from server import vlc_desktop

        with patch.object(vlc_desktop, "_count_vlc_processes_and_owner", return_value=(1, 4321)) as mock_count:
            self.assertTrue(vlc_desktop.is_vlc_process_running(vlc_port=9191))
            mock_count.assert_called_once_with(9191)

    def test_web_state_omits_plaintext_secrets_and_loads_settings_once(self):
        runtime_state.set_vlc_config(8080, "vlc-super-secret")
        load_calls = 0
        orig_load = server_routes_web.load_settings

        def _counting_load():
            nonlocal load_calls
            load_calls += 1
            return orig_load()

        with patch.object(server_routes_web, "load_settings", side_effect=_counting_load):
            resp = self.client.get("/api/web/state", environ_base={"REMOTE_ADDR": "127.0.0.1"})

        self.assertEqual(resp.status_code, 200)
        data = resp.get_json()
        self.assertNotIn("auth_token", data)
        self.assertTrue(data["has_auth_token"])
        self.assertNotIn("password", data["vlc"])
        self.assertTrue(data["vlc"]["has_password"])
        self.assertEqual(load_calls, 1)

    def test_web_secrets_reveal_csrf_and_fields(self):
        runtime_state.set_vlc_config(8080, "vlc-reveal-pass")
        csrf = runtime_state.dashboard_csrf_token

        # Missing CSRF rejected
        r_no_csrf = self.client.post(
            "/api/web/secrets/reveal",
            json={"field": "token"},
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(r_no_csrf.status_code, 403)

        # Invalid field rejected
        r_bad = self.client.post(
            "/api/web/secrets/reveal",
            json={"field": "unknown"},
            headers={"X-CSRF-Token": csrf},
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(r_bad.status_code, 400)

        r_tok = self.client.post(
            "/api/web/secrets/reveal",
            json={"field": "token"},
            headers={"X-CSRF-Token": csrf},
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(r_tok.status_code, 200)
        self.assertEqual(r_tok.get_json()["value"], "test_master_token_123456")

        r_vlc = self.client.post(
            "/api/web/secrets/reveal",
            json={"field": "vlc_password"},
            headers={"X-CSRF-Token": csrf},
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(r_vlc.status_code, 200)
        self.assertEqual(r_vlc.get_json()["value"], "vlc-reveal-pass")

    def test_web_rotate_token_resets_nonce_and_qr_cache(self):
        from server.auth import request_nonce_cache

        csrf = runtime_state.dashboard_csrf_token
        self.assertTrue(request_nonce_cache.check_and_mark("dev-nonce", "n1"))
        with runtime_state._lock:
            runtime_state.qr_cache = {"key": ("k",), "ts": 12345}

        resp = self.client.post(
            "/api/web/token/rotate",
            headers={"X-CSRF-Token": csrf},
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(resp.status_code, 200)
        # Nonce cache was reset so same nonce is accepted again
        self.assertTrue(request_nonce_cache.check_and_mark("dev-nonce", "n1"))
        with runtime_state._lock:
            self.assertIsNone(runtime_state.qr_cache["key"])

    def test_web_vlc_config_preserves_password_when_blank_or_omitted(self):
        csrf = runtime_state.dashboard_csrf_token
        runtime_state.set_vlc_config(8080, "keep-me-secret")

        resp_blank = self.client.post(
            "/api/web/vlc/config",
            json={"port": 8085, "password": "   "},
            headers={"X-CSRF-Token": csrf},
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(resp_blank.status_code, 200)
        body = resp_blank.get_json()
        self.assertTrue(body["has_password"])
        self.assertNotIn("vlc_password", body)
        self.assertEqual(runtime_state.get_vlc_config(), (8085, "keep-me-secret"))

        resp_clear = self.client.post(
            "/api/web/vlc/config",
            json={"port": 8085, "clear_password": True},
            headers={"X-CSRF-Token": csrf},
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(resp_clear.status_code, 200)
        self.assertFalse(resp_clear.get_json()["has_password"])
        self.assertEqual(runtime_state.get_vlc_config(), (8085, ""))

    def test_schedule_persist_client_seen_does_not_mutate_cached_entry(self):
        from server.auth_clients import schedule_persist_client_seen, flush_client_persist_executor

        self._pair_device("cache-safe-dev", "Cache Safe Phone", role="admin")
        before = config_store.load_clients()["devices"]["cache-safe-dev"]
        before_last_seen = before.get("last_seen", 0.0)
        before_copy = dict(before)

        schedule_persist_client_seen(
            "cache-safe-dev",
            "Renamed Caller",
            "Renamed Caller",
            "192.168.1.99",
            before,
        )
        # Cached dict passed by caller must NOT have been mutated in place
        self.assertEqual(before["last_seen"], before_last_seen)
        self.assertEqual(before["last_ip"], before_copy["last_ip"])

        flush_client_persist_executor(timeout=1.0)
        after = config_store.load_clients()["devices"]["cache-safe-dev"]
        self.assertEqual(after["last_ip"], "192.168.1.99")


if __name__ == "__main__":
    unittest.main()
