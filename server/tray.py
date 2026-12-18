# Desktop system tray icon, quick actions menu, desktop notifications, and server lifecycle coordinator.
import os
import threading
import time
import webbrowser

from server.autostart import is_autostart_enabled, is_autostart_supported, set_autostart_enabled
from server.config import LOG_FILE, OS_NAME, cli_args, get_active_clients, logger, runtime_state
from server.tray_utils import (  # noqa: F401
    _create_fallback_tray_icon_image,
    _preload_tray_freeze_hints,
    _safe_find_spec,
    copy_text_to_clipboard,
    create_tray_icon_image,
    get_missing_tray_dependencies as _get_missing_tray_deps_impl,
    is_tray_dependencies_available as _is_tray_deps_available_impl,
    open_folder_in_file_manager,
)

_active_tray_lock = threading.Lock()
_active_tray_controller = None


def get_missing_tray_dependencies(os_name=None):
    return _get_missing_tray_deps_impl(os_name=os_name, find_spec_fn=_safe_find_spec)


def is_tray_dependencies_available(os_name=None):
    return len(get_missing_tray_dependencies(os_name=os_name)) == 0


def should_run_tray(args=None, os_name=None, env=None):
    """Determine whether the desktop system tray should be started in the current environment."""
    parsed = cli_args if args is None else args
    if getattr(parsed, "no_tray", False):
        return False
    plat = (OS_NAME if os_name is None else os_name).lower()
    environ = os.environ if env is None else env
    if "linux" in plat and not (environ.get("DISPLAY") or environ.get("WAYLAND_DISPLAY")):
        return False
    return is_tray_dependencies_available(os_name=plat)


def notify_tray(title, message):
    """Send a desktop notification via the active tray icon when available (no-op if headless)."""
    with _active_tray_lock:
        ctrl = _active_tray_controller
    if ctrl is not None:
        ctrl.notify(title, message)


def stop_active_tray():
    """Stop the active system tray icon cleanly during dashboard/CLI shutdown without recursion."""
    with _active_tray_lock:
        ctrl = _active_tray_controller
    if ctrl is not None:
        ctrl.stop_icon()


def notify_tray_state_changed():
    """Wake the active tray controller to refresh icon/tooltip immediately on state changes."""
    with _active_tray_lock:
        ctrl = _active_tray_controller
    if ctrl is not None:
        ctrl.notify_visual_change()


class TrayController:
    """Manages the pystray icon, dynamic status labels, quick actions, and clean server quit."""

    def __init__(self, server_port, shutdown_callback=None):
        self.server_port = int(server_port)
        self.shutdown_callback = shutdown_callback or runtime_state.request_server_shutdown
        self._icon = None
        self._stopping = False
        self._icon_image_cache = {}
        self._last_visual_state = None
        self._visual_wake = threading.Event()
        self._update_check_lock = threading.Lock()
        self._update_checking = False

    def notify_visual_change(self):
        self._visual_wake.set()

    def _status_header(self, _item=None):
        net = runtime_state.get_network_snapshot()
        ip = net.get("active_ip") or "127.0.0.1"
        return f"Lazy Assistant • {ip}:{self.server_port}"

    def _pin_and_clients_label(self, _item=None):
        pin = runtime_state.get_admin_pin() or "----"
        active_cnt = len(get_active_clients())
        return f"Admin PIN: {pin} • {active_cnt} active"

    def _vlc_status_label(self, _item=None):
        from server.vlc import check_vlc_http_running, check_vlc_installed, get_vlc_instance_info

        vlc_port, _ = runtime_state.get_vlc_config()
        if not check_vlc_installed():
            return "VLC: Not Installed"
        running = check_vlc_http_running(vlc_port)
        diag = get_vlc_instance_info(vlc_port=vlc_port, http_reachable=running)
        count = diag.get("vlc_instance_count", 0)
        if running and count > 1:
            return f"VLC: Active :{vlc_port} ({count} windows open)"
        if running:
            return f"VLC: Active on port {vlc_port}"
        if count > 0:
            return f"VLC: {count} window(s), HTTP off"
        return f"VLC: Idle (port {vlc_port})"

    def _vlc_end_action_label(self, _item=None):
        from server.vlc import get_vlc_end_action_state

        st = get_vlc_end_action_state()
        if not st.get("armed"):
            return "No Sleep/Shutdown Timer Armed"
        action_name = (st.get("action") or "sleep").capitalize()
        cd = st.get("countdown_remaining")
        if cd is not None:
            return f"Cancel {action_name} ({cd}s left)"
        mode_lbl = "After Track" if st.get("mode") == "after_track" else "After Playlist"
        return f"Cancel {action_name} ({mode_lbl})"

    def _is_vlc_end_action_armed(self, _item=None):
        from server.vlc import get_vlc_end_action_state

        return bool(get_vlc_end_action_state().get("armed"))

    def _is_power_timer_active(self, _item=None):
        from server.system_controls import get_scheduled_power_state

        return get_scheduled_power_state() is not None

    def _power_timer_label(self, _item=None):
        from server.system_controls import get_scheduled_power_state

        st = get_scheduled_power_state()
        if not st:
            return "No Power Timer Scheduled"
        action_name = str(st.get("action") or "shutdown").capitalize()
        rem = max(0, int(st.get("seconds_remaining") or 0))
        mins, secs = divmod(rem, 60)
        return f"Cancel {action_name} ({mins:02d}:{secs:02d} left)"

    def _launch_dashboard_url(self, anchor=""):
        url = f"http://localhost:{self.server_port}{anchor}"
        try:
            webbrowser.open(url)
        except Exception as e:
            logger.warning("[Tray] Could not open browser: %s", e)

    def open_dashboard(self, _icon=None, _item=None):
        self._launch_dashboard_url()

    def show_qr_and_pin(self, _icon=None, _item=None):
        net = runtime_state.get_network_snapshot()
        ip = net.get("active_ip") or "127.0.0.1"
        pin = runtime_state.get_admin_pin() or "----"
        self._launch_dashboard_url(anchor="/#pairing")
        self.notify(
            "Lazy Assistant Pairing",
            f"Host: {ip}:{self.server_port} | Admin PIN: {pin}",
        )

    def copy_admin_pin(self, _icon=None, _item=None):
        pin = runtime_state.get_admin_pin() or ""
        if copy_text_to_clipboard(pin):
            self.notify("Admin PIN Copied", f"Admin PIN {pin} copied to clipboard.")
        else:
            self.notify("Admin PIN", f"Clipboard unavailable — Admin PIN: {pin or '----'}")

    def open_logs_folder(self, _icon=None, _item=None):
        try:
            log_dir = os.path.dirname(LOG_FILE)
            open_folder_in_file_manager(log_dir)
        except Exception as e:
            logger.warning("[Tray] Could not open logs folder: %s", e)
            self.notify("Open Logs Folder Failed", str(e))

    def autoconfig_vlc(self, _icon=None, _item=None):
        from server.vlc import autoconfig_vlc_lua_http

        vlc_port, _ = runtime_state.get_vlc_config()
        try:
            _, port, _, vlc_running = autoconfig_vlc_lua_http(port=vlc_port)
            msg = f"VLC Lua HTTP configured on port {port}."
            if vlc_running:
                msg += " Restart VLC to apply changes."
            self.notify("VLC Auto-Configured", msg)
        except Exception as e:
            logger.warning("[Tray] VLC auto-config failed: %s", e)
            self.notify("VLC Auto-Config Failed", str(e))

    def cancel_vlc_end_action(self, _icon=None, _item=None):
        from server.vlc import cancel_vlc_end_action

        cancel_vlc_end_action(source_device_id="pc_tray")
        self.notify("Lazy Assistant", "End-of-playback timer cancelled.")

    def cancel_power_timer(self, _icon=None, _item=None):
        from server.system_controls import _dispatch_power_action

        _dispatch_power_action("cancel", source_device_id="pc_tray")
        self.notify("Lazy Assistant", "Scheduled power timer cancelled.")

    def _updates_menu_label(self, _item=None):
        from server.updates import update_checker

        st = update_checker.get_status()
        if self._update_checking or st.get("status") == "checking":
            return "Checking for Updates..."
        avail = st.get("available_update") if st.get("update_available") else None
        if avail and avail.get("version"):
            return f"Update Ready: v{avail['version']} (Recheck)"
        return "Check for Updates"

    def _run_update_check_sync(self):
        from server.updates import update_checker

        with self._update_check_lock:
            if self._update_checking:
                return None
            self._update_checking = True
        self._refresh_visual_state()
        try:
            snap = update_checker.check_for_updates(force=True)
            status = snap.get("status")
            avail = snap.get("available_update") if snap.get("update_available") else None
            if status == "update_available" and avail and avail.get("version"):
                self.notify(
                    "Update Available",
                    f"Lazy Assistant v{avail['version']} is ready. Open Dashboard to install.",
                )
            elif status == "up_to_date":
                cur = snap.get("current_version") or ""
                self.notify("Up to Date", f"Running latest version v{cur}.")
            elif status == "unconfigured":
                self.notify("Updates", "Configure manifest URL and Ed25519 key in the Dashboard.")
            elif snap.get("error"):
                self.notify("Update Check", str(snap["error"]))
            return snap
        except Exception as exc:
            logger.warning("[Tray] Update check failed: %s", exc)
            self.notify("Update Check Failed", str(exc))
            return None
        finally:
            with self._update_check_lock:
                self._update_checking = False
            self._refresh_visual_state()

    def check_for_updates(self, _icon=None, _item=None):
        with self._update_check_lock:
            if self._update_checking:
                return
        threading.Thread(target=self._run_update_check_sync, daemon=True, name="TrayUpdateCheck").start()

    def toggle_autostart(self, _icon=None, _item=None):
        try:
            current = is_autostart_enabled()
            res = set_autostart_enabled(not current)
            state_str = "enabled" if res.get("enabled") else "disabled"
            self.notify("Launch at Login", f"Start with OS login {state_str}.")
        except Exception as e:
            logger.warning("[Tray] Autostart toggle failed: %s", e)
            self.notify("Launch at Login Error", str(e))

    def stop_icon(self):
        self._stopping = True
        self._visual_wake.set()
        target_icon = self._icon
        if target_icon is not None and hasattr(target_icon, "stop"):
            try:
                target_icon.stop()
            except Exception as exc:
                logger.debug("[Tray] Ignoring stop_icon error: %s", exc)

    def quit_app(self, icon=None, _item=None):
        if self._stopping:
            return
        self._stopping = True
        self._visual_wake.set()
        logger.info("[Tray] Quit requested from system tray. Shutting down safely...")
        target_icon = icon or self._icon
        if target_icon is not None and hasattr(target_icon, "stop"):
            try:
                target_icon.stop()
            except Exception as exc:
                logger.debug("[Tray] Ignoring icon stop error during quit: %s", exc)
        try:
            self.shutdown_callback()
        except Exception as e:
            logger.warning("[Tray] Shutdown callback error: %s", e)

    def notify(self, title, message):
        if self._icon is None:
            return
        try:
            self._icon.notify(str(message), str(title))
        except Exception as exc:
            logger.debug("[Tray] Desktop notification failed: %s", exc)

    def _build_menu(self):
        import pystray  # type: ignore

        Item = pystray.MenuItem
        vlc_submenu = pystray.Menu(
            Item(self._vlc_status_label, None, enabled=False),
            Item("Auto-Configure VLC HTTP", self.autoconfig_vlc),
            Item(
                self._vlc_end_action_label,
                self.cancel_vlc_end_action,
                enabled=self._is_vlc_end_action_armed,
                visible=self._is_vlc_end_action_armed,
            ),
        )

        items = [
            Item(self._status_header, None, enabled=False),
            Item(self._pin_and_clients_label, None, enabled=False),
            pystray.Menu.SEPARATOR,
            Item(
                self._power_timer_label,
                self.cancel_power_timer,
                enabled=self._is_power_timer_active,
                visible=self._is_power_timer_active,
            ),
            Item("Open Dashboard", self.open_dashboard, default=True),
            Item("Show QR & PIN", self.show_qr_and_pin),
            Item("Copy Admin PIN", self.copy_admin_pin),
            Item("Open Logs Folder", self.open_logs_folder),
            Item("VLC Status", vlc_submenu),
            Item(self._updates_menu_label, self.check_for_updates),
        ]
        if is_autostart_supported():
            items.append(
                Item(
                    "Launch at Login",
                    self.toggle_autostart,
                    checked=lambda _item: is_autostart_enabled(),
                )
            )
        items.extend(
            [
                pystray.Menu.SEPARATOR,
                Item("Quit", self.quit_app),
            ]
        )
        return pystray.Menu(*items)

    def _compute_visual_state(self):
        from server.system_controls import get_scheduled_power_state
        from server.updates import update_checker
        from server.vlc import get_vlc_end_action_state

        power_st = get_scheduled_power_state()
        vlc_end = get_vlc_end_action_state()
        active_cnt = len(get_active_clients())
        upd = update_checker.get_status()
        avail = upd.get("available_update") if upd.get("update_available") else None
        avail_ver = str((avail or {}).get("version") or "").strip()

        if power_st is not None:
            act = str(power_st.get("action") or "timer").capitalize()
            return (245, 158, 11, 255), f"Lazy Assistant • {act} Scheduled"
        if vlc_end.get("armed"):
            act = str(vlc_end.get("action") or "timer").capitalize()
            return (245, 158, 11, 255), f"Lazy Assistant • VLC Finish {act} Armed"
        if active_cnt > 0:
            suffix = "client" if active_cnt == 1 else "clients"
            upd_note = f" • Update v{avail_ver} ready" if avail_ver else ""
            return (16, 185, 129, 255), f"Lazy Assistant • {active_cnt} {suffix} active{upd_note}"
        if avail_ver:
            return (59, 130, 246, 255), f"Lazy Assistant • Update v{avail_ver} available"
        return None, f"Lazy Assistant Companion (Port {self.server_port})"

    def _get_cached_icon_image(self, badge_color):
        if badge_color not in self._icon_image_cache:
            self._icon_image_cache[badge_color] = create_tray_icon_image(size=64, badge_color=badge_color)
        return self._icon_image_cache[badge_color]

    def _refresh_visual_state(self):
        icon = self._icon
        if icon is None or self._stopping:
            return
        state = self._compute_visual_state()
        if state == self._last_visual_state:
            return
        self._last_visual_state = state
        badge_color, title = state
        try:
            icon.icon = self._get_cached_icon_image(badge_color)
            icon.title = title
            if hasattr(icon, "update_menu"):
                icon.update_menu()
        except Exception as exc:
            logger.debug("[Tray] Visual state refresh failed: %s", exc)

    def _start_visual_monitor(self):
        def _worker():
            while not self._stopping and not runtime_state.shutdown_event.is_set():
                self._visual_wake.wait(timeout=10.0)
                self._visual_wake.clear()
                if self._stopping or runtime_state.shutdown_event.is_set() or self._icon is None:
                    break
                try:
                    self._refresh_visual_state()
                except Exception as exc:
                    logger.debug("[Tray] Visual monitor refresh failed: %s", exc)

        threading.Thread(target=_worker, daemon=True, name="TrayStatusMonitor").start()

    def _on_tray_setup(self, icon):
        for attempt in range(5):
            if self._stopping:
                return
            try:
                icon.visible = True
                logger.info(
                    "[Tray] System tray icon is active (on Windows 10/11, check the '^' Show hidden icons popup near the clock if not pinned)."
                )
                return
            except Exception as exc:
                if attempt == 4:
                    logger.warning("[Tray] Could not make tray icon visible after retries: %s", exc)
                else:
                    time.sleep(1.5)

    def run(self):
        global _active_tray_controller
        _preload_tray_freeze_hints()
        import pystray  # type: ignore

        logger.info("[Tray] Initializing system tray icon...")
        badge_color, title = self._compute_visual_state()
        self._last_visual_state = (badge_color, title)
        image = self._get_cached_icon_image(badge_color)
        self._icon = pystray.Icon(
            "LazyAssistantCompanion",
            image,
            title,
            menu=self._build_menu(),
        )
        with _active_tray_lock:
            _active_tray_controller = self
        self._start_visual_monitor()
        try:
            self._icon.run(setup=self._on_tray_setup)
        finally:
            self._stopping = True
            with _active_tray_lock:
                if _active_tray_controller is self:
                    _active_tray_controller = None
            self._icon = None


def start_tray_or_serve(run_server_fn, server_port):
    """Run the tray on main thread + WSGI server in background when GUI tray is available; otherwise serve directly."""
    if not should_run_tray():
        if not getattr(cli_args, "no_tray", False):
            missing = get_missing_tray_dependencies()
            if missing:
                logger.warning(
                    "[Tray] Missing tray dependencies (%s); running without system tray icon. "
                    "When building with PyInstaller, include --collect-submodules pystray --collect-submodules PIL.",
                    ", ".join(missing),
                )
        run_server_fn()
        return

    server_exc = []

    def _server_worker():
        try:
            run_server_fn()
        except SystemExit:
            pass
        except Exception as exc:
            server_exc.append(exc)
            logger.error("[Server] Background WSGI server exited unexpectedly: %s", exc)
        finally:
            with _active_tray_lock:
                ctrl = _active_tray_controller
            if ctrl is not None and not ctrl._stopping:
                ctrl.quit_app()

    server_thread = threading.Thread(target=_server_worker, name="wsgi-server", daemon=True)
    server_thread.start()

    try:
        controller = TrayController(server_port=server_port)
        controller.run()
    except KeyboardInterrupt:
        runtime_state.request_server_shutdown()
    except Exception as exc:
        logger.warning(
            "[Tray] System tray failed to start (%s); continuing headless on main thread.",
            exc,
            exc_info=True,
        )
        server_thread.join()

    if runtime_state.shutdown_event.is_set():
        server_thread.join(timeout=2.5)
    if server_exc:
        raise server_exc[0]
