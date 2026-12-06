# Desktop system tray icon, quick actions menu, desktop notifications, and server lifecycle coordinator.
import importlib.util
import os
import subprocess
import sys
import threading
import time
import webbrowser

from server.autostart import is_autostart_enabled, is_autostart_supported, set_autostart_enabled
from server.config import LOG_FILE, OS_NAME, cli_args, get_active_clients, logger, runtime_state

_active_tray_lock = threading.Lock()
_active_tray_controller = None


def _preload_tray_freeze_hints():
    """Explicitly import dynamic pystray backends and Pillow plugins so PyInstaller bundles them."""
    try:
        import PIL  # noqa: F401
        import PIL.BmpImagePlugin  # noqa: F401
        import PIL.IcoImagePlugin  # noqa: F401
        import PIL.Image  # noqa: F401
        import PIL.ImageDraw  # noqa: F401
        import PIL.PngImagePlugin  # noqa: F401
        import pystray  # noqa: F401
        import pystray._base  # noqa: F401
        import pystray._util  # noqa: F401
    except Exception:
        pass

    if "windows" in OS_NAME:
        try:
            import pystray._util.win32  # noqa: F401
            import pystray._win32  # noqa: F401
        except Exception:
            pass
    elif "darwin" in OS_NAME:
        try:
            import pystray._darwin  # noqa: F401
        except Exception:
            pass
    else:
        for _linux_mod in ("pystray._appindicator", "pystray._xorg", "pystray._gtk"):
            try:
                importlib.import_module(_linux_mod)
            except Exception:
                pass


def _safe_find_spec(module_name):
    try:
        return importlib.util.find_spec(module_name) is not None
    except Exception:
        return False


def get_missing_tray_dependencies(os_name=None):
    """Return missing pystray/Pillow packages or OS backend submodules."""
    missing = []
    has_pystray = _safe_find_spec("pystray")
    has_pil = _safe_find_spec("PIL")
    if not has_pystray:
        missing.append("pystray")
    if not has_pil:
        missing.append("PIL")

    plat = (OS_NAME if os_name is None else os_name).lower()
    if has_pystray and "windows" in plat:
        for mod in ("pystray._win32", "pystray._util.win32"):
            if not _safe_find_spec(mod):
                missing.append(mod)
    if has_pil:
        for mod in ("PIL.Image", "PIL.ImageDraw", "PIL.IcoImagePlugin"):
            if not _safe_find_spec(mod):
                missing.append(mod)
    return missing


def is_tray_dependencies_available(os_name=None):
    """Return True if optional pystray, Pillow, and required platform backends are installed."""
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


def _create_fallback_tray_icon_image(size=64):
    """Fallback lightning-bolt icon rendered via Pillow if app_icon.ico is unavailable."""
    from PIL import Image, ImageDraw  # type: ignore

    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)

    radius = max(4, int(size * 0.25))
    bg = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    bg_draw = ImageDraw.Draw(bg)
    for y in range(size):
        ratio = y / max(1, size - 1)
        r = int(6 + (59 - 6) * ratio)
        g = int(182 + (130 - 182) * ratio)
        b = int(212 + (246 - 212) * ratio)
        bg_draw.line([(0, y), (size, y)], fill=(r, g, b, 255))

    mask = Image.new("L", (size, size), 0)
    mask_draw = ImageDraw.Draw(mask)
    mask_draw.rounded_rectangle([0, 0, size - 1, size - 1], radius=radius, fill=255)
    img.paste(bg, (0, 0), mask)

    s = size / 64.0
    bolt = [
        (36 * s, 12 * s),
        (18 * s, 36 * s),
        (31 * s, 36 * s),
        (28 * s, 52 * s),
        (46 * s, 28 * s),
        (33 * s, 28 * s),
    ]
    draw.polygon(bolt, fill=(255, 255, 255, 255))
    return img


def create_tray_icon_image(size=64, badge_color=None):
    """Load the Lazy Assistant system tray icon from app_icon.ico (with Pillow fallback)."""
    from PIL import Image, ImageDraw  # type: ignore

    from server.dashboard_ui import resolve_app_icon_path

    img = None
    icon_path = resolve_app_icon_path()
    if icon_path:
        try:
            with Image.open(icon_path) as ico_img:
                target_size = (size, size)
                ico_container = getattr(ico_img, "ico", None)
                if ico_container is not None and target_size in ico_container.sizes():
                    img = ico_container.getimage(target_size).convert("RGBA")
                else:
                    rgba = ico_img.convert("RGBA")
                    if rgba.size != target_size:
                        resampling = getattr(getattr(Image, "Resampling", Image), "LANCZOS", Image.BICUBIC)
                        img = rgba.resize(target_size, resampling)
                    else:
                        img = rgba.copy()
        except Exception as exc:
            logger.warning("[Tray] Could not load %s (%s); using fallback icon.", icon_path, exc)
            img = None

    if img is None:
        img = _create_fallback_tray_icon_image(size=size)

    if badge_color:
        draw = ImageDraw.Draw(img)
        dot_r = max(4, int(size * 0.14))
        pad = max(2, int(size * 0.05))
        cx, cy = size - dot_r - pad, size - dot_r - pad
        draw.ellipse(
            [cx - dot_r - 1, cy - dot_r - 1, cx + dot_r + 1, cy + dot_r + 1],
            fill=(15, 23, 42, 255),
        )
        draw.ellipse([cx - dot_r, cy - dot_r, cx + dot_r, cy + dot_r], fill=badge_color)

    return img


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


def copy_text_to_clipboard(text, os_name=None):
    """Copy plain text to the desktop clipboard using native OS tools without extra dependencies."""
    value = str(text or "")
    if not value:
        return False
    plat = (OS_NAME if os_name is None else os_name).lower()
    if "windows" in plat or (os_name is None and os.name == "nt"):
        candidates = (["clip"],)
    elif "darwin" in plat:
        candidates = (["pbcopy"],)
    else:
        candidates = (["wl-copy"], ["xclip", "-selection", "clipboard"], ["xsel", "--clipboard", "--input"])

    kwargs = {"input": value.encode("utf-8"), "stdout": subprocess.DEVNULL, "stderr": subprocess.DEVNULL, "timeout": 2.0}
    if "windows" in plat:
        kwargs["creationflags"] = getattr(subprocess, "CREATE_NO_WINDOW", 0x08000000)

    for cmd in candidates:
        try:
            res = subprocess.run(cmd, shell=False, **kwargs)
            if res.returncode == 0:
                return True
        except Exception:
            continue
    return False


def open_folder_in_file_manager(folder_path, os_name=None):
    """Open a local directory in the OS file explorer."""
    target = os.path.abspath(folder_path)
    os.makedirs(target, exist_ok=True)
    plat = (OS_NAME if os_name is None else os_name).lower()
    if ("windows" in plat or (os_name is None and os.name == "nt")) and hasattr(os, "startfile"):
        os.startfile(target)  # type: ignore[attr-defined]
        return True
    cmd = ["open", target] if "darwin" in plat else ["xdg-open", target]
    subprocess.Popen(cmd, shell=False, stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    return True


class TrayController:
    """Manages the pystray icon, dynamic status labels, quick actions, and clean server quit."""

    def __init__(self, server_port, shutdown_callback=None):
        self.server_port = int(server_port)
        self.shutdown_callback = shutdown_callback or runtime_state.request_server_shutdown
        self._icon = None
        self._stopping = False
        self._icon_image_cache = {}
        self._last_visual_state = None

    def _status_header(self, _item=None):
        net = runtime_state.get_network_snapshot()
        ip = net.get("active_ip") or "127.0.0.1"
        return f"Lazy Assistant • {ip}:{self.server_port}"

    def _pin_and_clients_label(self, _item=None):
        with runtime_state._lock:
            pin = runtime_state.admin_pin or "----"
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
        with runtime_state._lock:
            pin = runtime_state.admin_pin or "----"
        self._launch_dashboard_url(anchor="/#pairing")
        self.notify(
            "Lazy Assistant Pairing",
            f"Host: {ip}:{self.server_port} | Admin PIN: {pin}",
        )

    def copy_admin_pin(self, _icon=None, _item=None):
        with runtime_state._lock:
            pin = runtime_state.admin_pin or ""
        if copy_text_to_clipboard(pin):
            self.notify("Admin PIN Copied", f"PIN {pin} copied to clipboard.")
        else:
            self.notify("Admin PIN", f"Current Admin PIN: {pin or '----'}")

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
        target_icon = self._icon
        if target_icon is not None and hasattr(target_icon, "stop"):
            try:
                target_icon.stop()
            except Exception:
                pass

    def quit_app(self, icon=None, _item=None):
        if self._stopping:
            return
        self._stopping = True
        logger.info("[Tray] Quit requested from system tray. Shutting down safely...")
        target_icon = icon or self._icon
        if target_icon is not None and hasattr(target_icon, "stop"):
            try:
                target_icon.stop()
            except Exception:
                pass
        try:
            self.shutdown_callback()
        except Exception as e:
            logger.warning("[Tray] Shutdown callback error: %s", e)

    def notify(self, title, message):
        if self._icon is None:
            return
        try:
            self._icon.notify(str(message), str(title))
        except Exception:
            pass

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
        from server.vlc import get_vlc_end_action_state

        power_st = get_scheduled_power_state()
        vlc_end = get_vlc_end_action_state()
        active_cnt = len(get_active_clients())

        if power_st is not None:
            act = str(power_st.get("action") or "timer").capitalize()
            return (245, 158, 11, 255), f"Lazy Assistant • {act} Scheduled"
        if vlc_end.get("armed"):
            act = str(vlc_end.get("action") or "timer").capitalize()
            return (245, 158, 11, 255), f"Lazy Assistant • VLC Finish {act} Armed"
        if active_cnt > 0:
            suffix = "client" if active_cnt == 1 else "clients"
            return (16, 185, 129, 255), f"Lazy Assistant • {active_cnt} {suffix} active"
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
        except Exception:
            pass

    def _start_visual_monitor(self):
        def _worker():
            while not self._stopping and not runtime_state.shutdown_event.wait(timeout=2.0):
                if self._icon is None:
                    break
                try:
                    self._refresh_visual_state()
                except Exception:
                    pass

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
