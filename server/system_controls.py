# Cross-platform PC hardware controls for system audio volume/mute, monitor brightness, media keys, and power actions.
import re
import shutil
import threading
import time

from flask import has_request_context, request

from server.config import (
    OS_NAME,
    _check_output_quiet,
    _run_cmd_quiet,
    broadcast_system_event,
    logger,
)

# =============================================================================
# System Hardware Controller (Audio, Brightness, Media Keys, Power)
# =============================================================================

HAS_PYCAW = False
if "windows" in OS_NAME:
    try:
        from comtypes import CLSCTX_ALL
        from ctypes import POINTER, cast
        from pycaw.pycaw import AudioUtilities, IAudioEndpointVolume

        HAS_PYCAW = True
        logger.info("[Audio] Windows Core Audio (Pycaw) loaded.")
    except Exception:
        logger.info("[Audio Notice] Pycaw not detected. For native Windows volume control: pip install pycaw")


def _get_pycaw_volume():
    if not HAS_PYCAW:
        return None
    try:
        devices = AudioUtilities.GetSpeakers()
        if hasattr(devices, "EndpointVolume"):
            return devices.EndpointVolume
        if hasattr(devices, "Activate"):
            interface = devices.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None)
            return cast(interface, POINTER(IAudioEndpointVolume))
        if hasattr(devices, "_dev") and hasattr(devices._dev, "Activate"):
            interface = devices._dev.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None)
            return cast(interface, POINTER(IAudioEndpointVolume))
    except Exception as e:
        logger.warning("[Audio Error] Pycaw get endpoint failed: %s", e)
    return None


def set_windows_volume(vol_percent):
    clamped = max(0, min(100, int(vol_percent)))
    if HAS_PYCAW:
        try:
            vol = _get_pycaw_volume()
            if vol:
                vol.SetMasterVolumeLevelScalar(clamped / 100.0, None)
                return True
        except Exception as e:
            logger.warning("[Audio Error] Pycaw set volume failed: %s", e)
    if shutil.which("nircmd"):
        try:
            raw_vol = int((clamped / 100.0) * 65535)
            _run_cmd_quiet(["nircmd", "setsysvolume", str(raw_vol)])
            return True
        except Exception:
            pass
    return False


def set_windows_mute(mute_bool):
    if HAS_PYCAW:
        try:
            vol = _get_pycaw_volume()
            if vol:
                vol.SetMute(1 if mute_bool else 0, None)
                return True
        except Exception as e:
            logger.warning("[Audio Error] Pycaw mute failed: %s", e)
    if shutil.which("nircmd"):
        try:
            _run_cmd_quiet(["nircmd", "mutesysvolume", "1" if mute_bool else "0"])
            return True
        except Exception:
            pass
    return False


def get_windows_audio():
    if HAS_PYCAW:
        try:
            vol = _get_pycaw_volume()
            if vol:
                v = max(0, min(100, int(round(vol.GetMasterVolumeLevelScalar() * 100))))
                m = bool(vol.GetMute())
                return v, m
        except Exception as e:
            logger.warning("[Audio Error] Pycaw get audio failed: %s", e)
    return 50, False


def get_system_audio():
    if "windows" in OS_NAME:
        return get_windows_audio()
    if "darwin" in OS_NAME:
        try:
            out = _check_output_quiet(["osascript", "-e", "output volume of (get volume settings)"], timeout=2.0).strip()
            muted_out = _check_output_quiet(
                ["osascript", "-e", "output muted of (get volume settings)"], timeout=2.0
            ).strip()
            return max(0, min(100, int(out))), (muted_out == "true")
        except Exception:
            return 50, False
    # Linux: amixer / pactl best-effort readout
    try:
        out = _check_output_quiet(["amixer", "sget", "Master"], timeout=2.0)
        vol_match = re.search(r"\[(\d{1,3})%\]", out)
        mute_match = re.search(r"\[(on|off)\]", out)
        vol = max(0, min(100, int(vol_match.group(1)))) if vol_match else 50
        muted = (mute_match.group(1) == "off") if mute_match else False
        return vol, muted
    except Exception:
        return 50, False


def set_system_volume(vol_percent):
    clamped = max(0, min(100, int(vol_percent)))
    if "windows" in OS_NAME:
        set_windows_volume(clamped)
    elif "darwin" in OS_NAME:
        try:
            _run_cmd_quiet(["osascript", "-e", f"set volume output volume {clamped}"], timeout=2.5)
        except Exception as e:
            logger.warning("[Audio Error] macOS volume set failed: %s", e)
    else:
        for cmd in (
            ["amixer", "-D", "pulse", "sset", "Master", f"{clamped}%"],
            ["amixer", "sset", "Master", f"{clamped}%"],
            ["pactl", "set-sink-volume", "@DEFAULT_SINK@", f"{clamped}%"],
        ):
            try:
                res = _run_cmd_quiet(cmd, timeout=2.5)
                if res.returncode == 0:
                    break
            except Exception:
                continue
    return clamped


def set_system_mute(muted):
    muted_bool = bool(muted)
    if "windows" in OS_NAME:
        set_windows_mute(muted_bool)
    elif "darwin" in OS_NAME:
        try:
            _run_cmd_quiet(["osascript", "-e", f"set volume output muted {str(muted_bool).lower()}"], timeout=2.5)
        except Exception as e:
            logger.warning("[Audio Error] macOS mute set failed: %s", e)
    else:
        state_arg = "mute" if muted_bool else "unmute"
        for cmd in (
            ["amixer", "-D", "pulse", "sset", "Master", state_arg],
            ["amixer", "sset", "Master", state_arg],
            ["pactl", "set-sink-mute", "@DEFAULT_SINK@", "1" if muted_bool else "0"],
        ):
            try:
                res = _run_cmd_quiet(cmd, timeout=2.5)
                if res.returncode == 0:
                    break
            except Exception:
                continue
    return muted_bool


CURRENT_BRIGHTNESS = 80
MONITORS_CACHE = []
_BRIGHTNESS_LOCK = threading.Lock()


def get_monitors_brightness():
    global CURRENT_BRIGHTNESS, MONITORS_CACHE
    monitors = []

    try:
        import screen_brightness_control as sbc

        try:
            detailed = sbc.get_brightness(detailed=True)
            if isinstance(detailed, list) and detailed:
                for idx, m in enumerate(detailed):
                    m_name = m.get("name") or m.get("model") or f"Display {idx + 1}"
                    m_val = m.get("brightness", 80)
                    monitors.append(
                        {"id": str(idx), "name": str(m_name), "brightness": max(0, min(100, int(m_val)))}
                    )
                if monitors:
                    with _BRIGHTNESS_LOCK:
                        CURRENT_BRIGHTNESS = monitors[0]["brightness"]
                        MONITORS_CACHE = monitors
                    return {"supported": True, "brightness": monitors[0]["brightness"], "monitors": monitors}
        except Exception:
            pass

        b = sbc.get_brightness()
        if isinstance(b, list) and b:
            for idx, val in enumerate(b):
                monitors.append(
                    {"id": str(idx), "name": f"Display {idx + 1}", "brightness": max(0, min(100, int(val)))}
                )
            with _BRIGHTNESS_LOCK:
                CURRENT_BRIGHTNESS = monitors[0]["brightness"]
                MONITORS_CACHE = monitors
            return {"supported": True, "brightness": monitors[0]["brightness"], "monitors": monitors}
        if isinstance(b, (int, float)):
            clamped = max(0, min(100, int(b)))
            monitors = [{"id": "0", "name": "Primary Display", "brightness": clamped}]
            with _BRIGHTNESS_LOCK:
                CURRENT_BRIGHTNESS = clamped
                MONITORS_CACHE = monitors
            return {"supported": True, "brightness": clamped, "monitors": monitors}
    except Exception:
        pass

    if "windows" in OS_NAME:
        try:
            out = _check_output_quiet(
                [
                    "powershell",
                    "-NoProfile",
                    "-NonInteractive",
                    "-Command",
                    "Get-CimInstance -Namespace root/wmi -ClassName WmiMonitorBrightness | Select-Object -ExpandProperty CurrentBrightness",
                ],
                timeout=3.0,
            ).strip()
            lines = [ln.strip() for ln in out.splitlines() if ln.strip().isdigit()]
            if lines:
                for idx, line in enumerate(lines):
                    monitors.append(
                        {"id": str(idx), "name": f"Monitor {idx + 1}", "brightness": max(0, min(100, int(line)))}
                    )
                with _BRIGHTNESS_LOCK:
                    CURRENT_BRIGHTNESS = monitors[0]["brightness"]
                    MONITORS_CACHE = monitors
                return {"supported": True, "brightness": monitors[0]["brightness"], "monitors": monitors}
        except Exception:
            pass

    elif "darwin" in OS_NAME:
        try:
            out = _check_output_quiet(["brightness", "-l"], timeout=3.0)
            display_count = 0
            for line in out.splitlines():
                line_lower = line.lower()
                if "brightness" in line_lower and ("=" in line or ":" in line):
                    val_str = line.split("=" if "=" in line else ":")[-1].strip()
                    try:
                        val = float(val_str)
                        monitors.append(
                            {
                                "id": str(display_count),
                                "name": f"Display {display_count + 1}",
                                "brightness": max(0, min(100, int(val * 100))),
                            }
                        )
                        display_count += 1
                    except Exception:
                        pass
                elif "display" in line_lower and "brightness" in line_lower:
                    try:
                        val = float(line.split()[-1].strip())
                        monitors.append(
                            {
                                "id": str(display_count),
                                "name": f"Display {display_count + 1}",
                                "brightness": max(0, min(100, int(val * 100))),
                            }
                        )
                        display_count += 1
                    except Exception:
                        pass
            if monitors:
                with _BRIGHTNESS_LOCK:
                    CURRENT_BRIGHTNESS = monitors[0]["brightness"]
                    MONITORS_CACHE = monitors
                return {"supported": True, "brightness": monitors[0]["brightness"], "monitors": monitors}
        except Exception:
            pass

    else:
        try:
            out = _check_output_quiet(["brightnessctl", "g"], timeout=2.5).strip()
            max_b = _check_output_quiet(["brightnessctl", "m"], timeout=2.5).strip()
            if out.isdigit() and max_b.isdigit() and int(max_b) > 0:
                val = max(0, min(100, int((int(out) / int(max_b)) * 100)))
                monitors = [{"id": "0", "name": "Built-in Display", "brightness": val}]
                with _BRIGHTNESS_LOCK:
                    CURRENT_BRIGHTNESS = val
                    MONITORS_CACHE = monitors
                return {"supported": True, "brightness": val, "monitors": monitors}
        except Exception:
            pass

    return {
        "supported": False,
        "brightness": 0,
        "monitors": [],
        "error": "Display brightness is not supported by this PC's hardware or display drivers.",
    }


def get_system_brightness():
    return get_monitors_brightness().get("brightness", 0)


def set_system_brightness(percent, display_id=None):
    global CURRENT_BRIGHTNESS
    clamped = max(0, min(100, int(percent)))
    with _BRIGHTNESS_LOCK:
        CURRENT_BRIGHTNESS = clamped

    try:
        import screen_brightness_control as sbc

        if display_id is not None and str(display_id).lower() != "all":
            try:
                sbc.set_brightness(clamped, display=int(display_id))
                return True
            except Exception:
                sbc.set_brightness(clamped, display=str(display_id))
                return True
        sbc.set_brightness(clamped)
        return True
    except Exception:
        pass

    if "windows" in OS_NAME:
        try:
            _run_cmd_quiet(
                [
                    "powershell",
                    "-NoProfile",
                    "-NonInteractive",
                    "-Command",
                    f"(Get-CimInstance -Namespace root/wmi -ClassName WmiMonitorBrightnessMethods).WmiSetBrightness(1, {clamped})",
                ],
                timeout=3.0,
            )
            return True
        except Exception:
            pass
    elif "darwin" in OS_NAME:
        try:
            if display_id is not None and str(display_id).isdigit():
                _run_cmd_quiet(["brightness", "-d", str(display_id), str(clamped / 100.0)], timeout=2.5)
            else:
                _run_cmd_quiet(["brightness", str(clamped / 100.0)], timeout=2.5)
            return True
        except Exception:
            pass
    else:
        try:
            _run_cmd_quiet(["brightnessctl", "set", f"{clamped}%"], timeout=2.5)
            return True
        except Exception:
            pass

    return False


def send_system_media_key(key_code_win, mac_cmds, linux_cmds):
    if "windows" in OS_NAME:
        try:
            import ctypes

            keyeventf_extended = 0x0001
            keyeventf_keyup = 0x0002
            ctypes.windll.user32.keybd_event(key_code_win, 0, keyeventf_extended, 0)
            time.sleep(0.05)
            ctypes.windll.user32.keybd_event(key_code_win, 0, keyeventf_extended | keyeventf_keyup, 0)
            return True
        except Exception as e:
            logger.warning("[Media] Windows keybd_event error: %s", e)
            return False

    cmd_list = mac_cmds if "darwin" in OS_NAME else linux_cmds
    for cmd in cmd_list:
        try:
            res = _run_cmd_quiet(cmd, timeout=2.0)
            if res.returncode == 0:
                return True
        except Exception:
            continue
    return False


_DISPLAY_STATE_LOCK = threading.Lock()
_DISPLAY_POWER_STATE = True
_LAST_SCREEN_OFF_MONOTONIC = 0.0
_LAST_WIN_INPUT_TICK_AT_OFF = None
_WIN_DISPLAY_WATCHER_STARTED = False
_WIN_DISPLAY_WATCHER_READY = False
_WIN_WNDPROC_REF = None


def _get_windows_last_input_tick():
    """Return GetLastInputInfo dwTime on Windows, or None if unavailable."""
    try:
        import ctypes
        from ctypes import wintypes

        class _LASTINPUTINFO(ctypes.Structure):
            _fields_ = [
                ("cbSize", wintypes.UINT),
                ("dwTime", wintypes.DWORD),
            ]

        lii = _LASTINPUTINFO()
        lii.cbSize = ctypes.sizeof(_LASTINPUTINFO)
        if ctypes.windll.user32.GetLastInputInfo(ctypes.byref(lii)):
            return int(lii.dwTime)
    except Exception:
        pass
    return None


def _set_display_power_state(is_on, broadcast=False, source_device_id=None):
    """Update cached PC display power state and optionally notify connected SSE clients."""
    global _DISPLAY_POWER_STATE, _LAST_SCREEN_OFF_MONOTONIC, _LAST_WIN_INPUT_TICK_AT_OFF
    target = bool(is_on)
    with _DISPLAY_STATE_LOCK:
        changed = _DISPLAY_POWER_STATE != target
        _DISPLAY_POWER_STATE = target
        if not target:
            _LAST_SCREEN_OFF_MONOTONIC = time.monotonic()
            if "windows" in OS_NAME:
                _LAST_WIN_INPUT_TICK_AT_OFF = _get_windows_last_input_tick()
        else:
            _LAST_WIN_INPUT_TICK_AT_OFF = None

    if broadcast and changed:
        try:
            broadcast_system_event(
                "display_power_change",
                {"display_on": target},
                source_device_id=source_device_id,
            )
        except Exception as exc:
            logger.debug("[Display] Could not broadcast display_power_change: %s", exc)
    return changed, target


def start_display_power_watcher():
    """Start background Windows GUID_CONSOLE_DISPLAY_STATE listener for real-time screen on/off tracking."""
    global _WIN_DISPLAY_WATCHER_STARTED
    if "windows" not in OS_NAME:
        return False
    with _DISPLAY_STATE_LOCK:
        if _WIN_DISPLAY_WATCHER_STARTED:
            return True
        _WIN_DISPLAY_WATCHER_STARTED = True

    def _watcher_loop():
        global _WIN_DISPLAY_WATCHER_READY, _WIN_WNDPROC_REF
        try:
            import ctypes
            from ctypes import wintypes

            user32 = ctypes.windll.user32
            kernel32 = ctypes.windll.kernel32

            lresult_t = getattr(wintypes, "LRESULT", ctypes.c_ssize_t)
            hcursor_t = getattr(wintypes, "HCURSOR", wintypes.HANDLE)
            hicon_t = getattr(wintypes, "HICON", wintypes.HANDLE)
            hbrush_t = getattr(wintypes, "HBRUSH", wintypes.HANDLE)

            wndproc_type = ctypes.WINFUNCTYPE(
                lresult_t, wintypes.HWND, wintypes.UINT, wintypes.WPARAM, wintypes.LPARAM
            )

            class _GUID(ctypes.Structure):
                _fields_ = [
                    ("Data1", wintypes.DWORD),
                    ("Data2", wintypes.WORD),
                    ("Data3", wintypes.WORD),
                    ("Data4", wintypes.BYTE * 8),
                ]

            class _POWERBROADCAST_SETTING(ctypes.Structure):
                _fields_ = [
                    ("PowerSetting", _GUID),
                    ("DataLength", wintypes.DWORD),
                    ("Data", wintypes.BYTE * 1),
                ]

            class _WNDCLASSEXW(ctypes.Structure):
                _fields_ = [
                    ("cbSize", wintypes.UINT),
                    ("style", wintypes.UINT),
                    ("lpfnWndProc", wndproc_type),
                    ("cbClsExtra", ctypes.c_int),
                    ("cbWndExtra", ctypes.c_int),
                    ("hInstance", wintypes.HINSTANCE),
                    ("hIcon", hicon_t),
                    ("hCursor", hcursor_t),
                    ("hbrBackground", hbrush_t),
                    ("lpszMenuName", wintypes.LPCWSTR),
                    ("lpszClassName", wintypes.LPCWSTR),
                    ("hIconSm", hicon_t),
                ]

            # GUID_CONSOLE_DISPLAY_STATE {6FE69556-704A-47A0-8F24-C28D936FDA47}
            guid_console_display = _GUID(
                0x6FE69556,
                0x704A,
                0x47A0,
                (wintypes.BYTE * 8)(0x8F, 0x24, 0xC2, 0x8D, 0x93, 0x6F, 0xDA, 0x47),
            )
            guid_bytes = bytes(guid_console_display.Data4)

            WM_POWERBROADCAST = 0x0218
            PBT_POWERSETTINGCHANGE = 0x8013
            HWND_MESSAGE = wintypes.HWND(-3)

            user32.DefWindowProcW.argtypes = [wintypes.HWND, wintypes.UINT, wintypes.WPARAM, wintypes.LPARAM]
            user32.DefWindowProcW.restype = lresult_t
            user32.RegisterClassExW.argtypes = [ctypes.POINTER(_WNDCLASSEXW)]
            user32.RegisterClassExW.restype = wintypes.ATOM
            user32.CreateWindowExW.argtypes = [
                wintypes.DWORD, wintypes.LPCWSTR, wintypes.LPCWSTR, wintypes.DWORD,
                ctypes.c_int, ctypes.c_int, ctypes.c_int, ctypes.c_int,
                wintypes.HWND, wintypes.HMENU, wintypes.HINSTANCE, wintypes.LPVOID,
            ]
            user32.CreateWindowExW.restype = wintypes.HWND
            user32.RegisterPowerSettingNotification.argtypes = [
                wintypes.HANDLE, ctypes.POINTER(_GUID), wintypes.DWORD
            ]
            user32.RegisterPowerSettingNotification.restype = wintypes.HANDLE
            user32.GetMessageW.argtypes = [
                ctypes.POINTER(wintypes.MSG), wintypes.HWND, wintypes.UINT, wintypes.UINT
            ]
            user32.GetMessageW.restype = wintypes.BOOL
            kernel32.GetModuleHandleW.argtypes = [wintypes.LPCWSTR]
            kernel32.GetModuleHandleW.restype = wintypes.HINSTANCE

            def _wnd_proc(hwnd, msg, wparam, lparam):
                if msg == WM_POWERBROADCAST and wparam == PBT_POWERSETTINGCHANGE and lparam:
                    try:
                        setting = ctypes.cast(lparam, ctypes.POINTER(_POWERBROADCAST_SETTING)).contents
                        ps = setting.PowerSetting
                        if (
                            ps.Data1 == 0x6FE69556
                            and ps.Data2 == 0x704A
                            and ps.Data3 == 0x47A0
                            and bytes(ps.Data4) == guid_bytes
                        ):
                            if setting.DataLength >= 4:
                                raw_state = ctypes.c_uint32.from_address(
                                    lparam + _POWERBROADCAST_SETTING.Data.offset
                                ).value
                            else:
                                raw_state = int(setting.Data[0])
                            # 0 = off, 1 = on, 2 = dimmed
                            _set_display_power_state(raw_state != 0, broadcast=True)
                    except Exception:
                        pass
                return user32.DefWindowProcW(hwnd, msg, wparam, lparam)

            _WIN_WNDPROC_REF = wndproc_type(_wnd_proc)
            hinstance = kernel32.GetModuleHandleW(None)
            cls_name = "LazyAssistantDisplayPowerWatcher"
            wc = _WNDCLASSEXW()
            wc.cbSize = ctypes.sizeof(_WNDCLASSEXW)
            wc.lpfnWndProc = _WIN_WNDPROC_REF
            wc.hInstance = hinstance
            wc.lpszClassName = cls_name
            user32.RegisterClassExW(ctypes.byref(wc))

            hwnd = user32.CreateWindowExW(
                0, cls_name, "LazyAssistantDisplayWatcher", 0,
                0, 0, 0, 0, HWND_MESSAGE, None, hinstance, None,
            )
            if not hwnd:
                return
            reg_handle = user32.RegisterPowerSettingNotification(
                hwnd, ctypes.byref(guid_console_display), 0  # DEVICE_NOTIFY_WINDOW_HANDLE
            )
            if not reg_handle:
                return
            _WIN_DISPLAY_WATCHER_READY = True

            msg = wintypes.MSG()
            while user32.GetMessageW(ctypes.byref(msg), hwnd, 0, 0) > 0:
                user32.TranslateMessage(ctypes.byref(msg))
                user32.DispatchMessageW(ctypes.byref(msg))
        except Exception as exc:
            logger.debug("[Display] Windows display power watcher unavailable: %s", exc)

    threading.Thread(target=_watcher_loop, daemon=True, name="DisplayPowerWatcher").start()
    return True


def _get_macos_display_power_state():
    for cmd in (
        ["pmset", "-g", "powerstate", "IODisplayWrangler"],
        ["ioreg", "-n", "IODisplayWrangler", "-r", "-d", "1"],
    ):
        try:
            out = _check_output_quiet(cmd, timeout=2.0)
            m = re.search(r"CurrentPowerState\s*[=:]\s*(\d+)", out, re.IGNORECASE)
            if m:
                return int(m.group(1)) >= 4
            # pmset table line: IODisplayWrangler ... <num> USEABLE
            for line in out.splitlines():
                if "IODisplayWrangler" in line:
                    nums = re.findall(r"\b(\d+)\b", line)
                    if nums:
                        return int(nums[0]) >= 4
        except Exception:
            continue
    with _DISPLAY_STATE_LOCK:
        return _DISPLAY_POWER_STATE


def _get_linux_display_power_state():
    try:
        out = _check_output_quiet(["xset", "q"], timeout=2.0)
        lowered = out.lower()
        if "monitor is off" in lowered or "monitor is standby" in lowered or "monitor is suspend" in lowered:
            return False
        if "monitor is on" in lowered:
            return True
    except Exception:
        pass
    with _DISPLAY_STATE_LOCK:
        return _DISPLAY_POWER_STATE


def get_display_power_state():
    """Return True if the host display/screen is currently on, False if off/asleep."""
    if "windows" in OS_NAME:
        if not _WIN_DISPLAY_WATCHER_STARTED:
            start_display_power_watcher()
        with _DISPLAY_STATE_LOCK:
            cached = _DISPLAY_POWER_STATE
            watcher_ready = _WIN_DISPLAY_WATCHER_READY
            off_tick = _LAST_WIN_INPUT_TICK_AT_OFF
            off_at = _LAST_SCREEN_OFF_MONOTONIC
        # Fallback if RegisterPowerSettingNotification couldn't attach (e.g., restricted session):
        # detect physical mouse/keyboard wake after screen_off via GetLastInputInfo.
        if not watcher_ready and not cached and off_tick is not None and (time.monotonic() - off_at) > 1.0:
            cur_tick = _get_windows_last_input_tick()
            if cur_tick is not None and cur_tick != off_tick:
                _set_display_power_state(True, broadcast=False)
                return True
        return cached

    if "darwin" in OS_NAME:
        detected = _get_macos_display_power_state()
        _set_display_power_state(detected, broadcast=False)
        return detected

    detected = _get_linux_display_power_state()
    _set_display_power_state(detected, broadcast=False)
    return detected


def _delayed_exec(args, delay_sec=1.5):
    clamped_delay = max(0.0, min(86400.0, float(delay_sec)))

    def worker():
        try:
            time.sleep(clamped_delay)
            _run_cmd_quiet(args, timeout=5.0)
        except Exception as e:
            logger.warning("[Power Error] Delayed command execution failed: %s", e)

    threading.Thread(target=worker, daemon=True).start()


def _turn_off_windows_display():
    import ctypes

    ctypes.windll.user32.SendMessageW(0xFFFF, 0x0112, 0xF170, 2)


def _wake_windows_display():
    """Wake Windows monitors reliably via execution state + zero-delta SendInput + SC_MONITORPOWER(-1)."""
    import ctypes
    from ctypes import wintypes

    user32 = ctypes.windll.user32
    kernel32 = ctypes.windll.kernel32

    ES_SYSTEM_REQUIRED = 0x00000001
    ES_DISPLAY_REQUIRED = 0x00000002
    try:
        kernel32.SetThreadExecutionState(ES_DISPLAY_REQUIRED | ES_SYSTEM_REQUIRED)
    except Exception:
        pass

    try:
        class _MOUSEINPUT(ctypes.Structure):
            _fields_ = [
                ("dx", wintypes.LONG),
                ("dy", wintypes.LONG),
                ("mouseData", wintypes.DWORD),
                ("dwFlags", wintypes.DWORD),
                ("time", wintypes.DWORD),
                ("dwExtraInfo", ctypes.c_size_t),
            ]

        class _KEYBDINPUT(ctypes.Structure):
            _fields_ = [
                ("wVk", wintypes.WORD),
                ("wScan", wintypes.WORD),
                ("dwFlags", wintypes.DWORD),
                ("time", wintypes.DWORD),
                ("dwExtraInfo", ctypes.c_size_t),
            ]

        class _HARDWAREINPUT(ctypes.Structure):
            _fields_ = [
                ("uMsg", wintypes.DWORD),
                ("wParamL", wintypes.WORD),
                ("wParamH", wintypes.WORD),
            ]

        class _INPUT_UNION(ctypes.Union):
            _fields_ = [
                ("mi", _MOUSEINPUT),
                ("ki", _KEYBDINPUT),
                ("hi", _HARDWAREINPUT),
            ]

        class _INPUT(ctypes.Structure):
            _anonymous_ = ("_input",)
            _fields_ = [
                ("type", wintypes.DWORD),
                ("_input", _INPUT_UNION),
            ]

        INPUT_MOUSE = 0
        MOUSEEVENTF_MOVE = 0x0001
        inp = _INPUT()
        inp.type = INPUT_MOUSE
        inp.mi.dx = 0
        inp.mi.dy = 0
        inp.mi.dwFlags = MOUSEEVENTF_MOVE
        user32.SendInput(1, ctypes.byref(inp), ctypes.sizeof(_INPUT))
    except Exception:
        pass

    try:
        user32.SendMessageW(0xFFFF, 0x0112, 0xF170, -1)
    except Exception:
        pass


def _dispatch_power_action(action, delay=0):
    clamped_delay = max(0, min(86400, int(delay)))
    source_id = getattr(request, "_device_id", None) if has_request_context() else None

    if action == "shutdown":
        if "windows" in OS_NAME:
            if clamped_delay > 0:
                _run_cmd_quiet(["shutdown", "/s", "/t", str(clamped_delay)])
            else:
                _delayed_exec(["shutdown", "/s", "/t", "0"], 1.5)
        elif "darwin" in OS_NAME:
            _delayed_exec(["sudo", "shutdown", "-h", "now"], 1.5 if clamped_delay == 0 else clamped_delay)
        else:
            _delayed_exec(["systemctl", "poweroff"], 1.5 if clamped_delay == 0 else clamped_delay)
        ver = broadcast_system_event(
            "power_action",
            {"action": "shutdown", "delay": clamped_delay},
            source_device_id=source_id,
        )
        return {"result": "shutdown initiated", "delay": clamped_delay, "status": "scheduled", "state_version": ver}

    if action == "restart":
        if "windows" in OS_NAME:
            if clamped_delay > 0:
                _run_cmd_quiet(["shutdown", "/r", "/t", str(clamped_delay)])
            else:
                _delayed_exec(["shutdown", "/r", "/t", "0"], 1.5)
        elif "darwin" in OS_NAME:
            _delayed_exec(["sudo", "shutdown", "-r", "now"], 1.5 if clamped_delay == 0 else clamped_delay)
        else:
            _delayed_exec(["systemctl", "reboot"], 1.5 if clamped_delay == 0 else clamped_delay)
        ver = broadcast_system_event(
            "power_action",
            {"action": "restart", "delay": clamped_delay},
            source_device_id=source_id,
        )
        return {"result": "restart initiated", "delay": clamped_delay, "status": "scheduled", "state_version": ver}

    if action == "hibernate":
        if "windows" in OS_NAME:
            _delayed_exec(["shutdown", "/h"], 1.5)
        elif "darwin" in OS_NAME:
            _delayed_exec(["pmset", "sleepnow"], 1.5)
        else:
            _delayed_exec(["systemctl", "hibernate"], 1.5)
        ver = broadcast_system_event(
            "power_action",
            {"action": "hibernate"},
            source_device_id=source_id,
        )
        return {"result": "hibernate initiated", "status": "scheduled", "state_version": ver}

    if action == "sleep":
        if "windows" in OS_NAME:
            _delayed_exec(["powershell.exe","-WindowStyle", "Hidden","-Command","Add-Type -AssemblyName System.Windows.Forms; [System.Windows.Forms.Application]::SetSuspendState('Suspend', $false, $false)"], 1.5)
        elif "darwin" in OS_NAME:
            _delayed_exec(["pmset", "sleepnow"], 1.5)
        else:
            _delayed_exec(["systemctl", "suspend"], 1.5)
        ver = broadcast_system_event(
            "power_action",
            {"action": "sleep"},
            source_device_id=source_id,
        )
        return {"result": "sleep initiated", "status": "scheduled", "state_version": ver}

    if action == "lock":
        if "windows" in OS_NAME:
            _run_cmd_quiet(["rundll32.exe", "user32.dll,LockWorkStation"])
        elif "darwin" in OS_NAME:
            _run_cmd_quiet(["pmset", "displaysleepnow"])
        else:
            _run_cmd_quiet(["loginctl", "lock-session"])
        ver = broadcast_system_event(
            "power_action",
            {"action": "lock"},
            source_device_id=source_id,
        )
        return {"result": "lock initiated", "state_version": ver}

    if action == "screen_off":
        _set_display_power_state(False, broadcast=False)
        if "windows" in OS_NAME:
            def _win_screen_off():
                try:
                    time.sleep(0.35)
                    _turn_off_windows_display()
                    _set_display_power_state(False, broadcast=False)
                except Exception as exc:
                    logger.warning("[Power Error] Windows screen_off failed: %s", exc)

            threading.Thread(target=_win_screen_off, daemon=True).start()
        elif "darwin" in OS_NAME:
            _run_cmd_quiet(["pmset", "displaysleepnow"])
        else:
            for cmd in (
                ["xset", "dpms", "force", "off"],
                [
                    "gdbus",
                    "call",
                    "--session",
                    "--dest",
                    "org.gnome.ScreenSaver",
                    "--object-path",
                    "/org/gnome/ScreenSaver",
                    "--method",
                    "org.gnome.ScreenSaver.SetActive",
                    "true",
                ],
            ):
                try:
                    res = _run_cmd_quiet(cmd, timeout=2.5)
                    if res.returncode == 0:
                        break
                except Exception:
                    continue
        ver = broadcast_system_event(
            "power_action",
            {"action": "screen_off", "display_on": False},
            source_device_id=source_id,
        )
        return {"result": "screen off initiated", "display_on": False, "state_version": ver}

    if action == "screen_on":
        _set_display_power_state(True, broadcast=False)
        if "windows" in OS_NAME:
            try:
                _wake_windows_display()
            except Exception as exc:
                logger.warning("[Power Error] Windows screen_on failed: %s", exc)
        elif "darwin" in OS_NAME:
            _run_cmd_quiet(["caffeinate", "-u", "-t", "2"], timeout=2.5)
        else:
            for cmd in (
                ["xset", "dpms", "force", "on"],
                [
                    "gdbus",
                    "call",
                    "--session",
                    "--dest",
                    "org.gnome.ScreenSaver",
                    "--object-path",
                    "/org/gnome/ScreenSaver",
                    "--method",
                    "org.gnome.ScreenSaver.SetActive",
                    "false",
                ],
            ):
                try:
                    res = _run_cmd_quiet(cmd, timeout=2.5)
                    if res.returncode == 0:
                        break
                except Exception:
                    continue
        ver = broadcast_system_event(
            "power_action",
            {"action": "screen_on", "display_on": True},
            source_device_id=source_id,
        )
        return {"result": "screen on initiated", "display_on": True, "state_version": ver}

    if action == "cancel":
        if "windows" in OS_NAME:
            _run_cmd_quiet(["shutdown", "/a"])
        ver = broadcast_system_event(
            "power_action",
            {"action": "cancel"},
            source_device_id=source_id,
        )
        return {"result": "cancelled", "state_version": ver}

    raise ValueError(f"Unsupported power action: {action}")
