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


class TestWebDashboardTests(BaseServerTestCase):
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


if __name__ == "__main__":
    unittest.main()
