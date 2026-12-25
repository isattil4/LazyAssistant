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


class TestUpdatesTests(BaseServerTestCase):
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


if __name__ == "__main__":
    unittest.main()
