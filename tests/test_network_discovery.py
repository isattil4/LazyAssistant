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


class TestNetworkDiscoveryTests(BaseServerTestCase):
    def test_tls_cert_manager_resolves_default_paths_in_user_data_dir(self):
        cert_path, key_path = TlsCertManager._resolve_paths("cert.pem", "key.pem")
        self.assertEqual(cert_path, CERT_FILE)
        self.assertEqual(key_path, KEY_FILE)
        self.assertEqual(os.path.dirname(cert_path), USER_DATA_DIR)

        custom_cert, custom_key = TlsCertManager._resolve_paths("/tmp/custom_c.pem", "/tmp/custom_k.pem")
        self.assertEqual((custom_cert, custom_key), ("/tmp/custom_c.pem", "/tmp/custom_k.pem"))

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


if __name__ == "__main__":
    unittest.main()
