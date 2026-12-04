# Cross-platform PC hardware controls for system audio volume/mute, monitor brightness, media keys, and power actions.
import re
import shutil
import threading
import time

from server.config import (
    OS_NAME,
    _check_output_quiet,
    _run_cmd_quiet,
    logger,
)
from server.power_controls import (  # noqa: F401
    _PENDING_POWER_TIMER,
    _POWER_TIMER_GEN,
    _POWER_TIMER_LOCK,
    _SCHEDULED_POWER_STATE,
    _cancel_pending_power_timer,
    _dispatch_power_action,
    _schedule_power_command,
    get_scheduled_power_state,
)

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


def _run_first_command_ok(cmds, timeout=2.5):
    for cmd in cmds:
        try:
            res = _run_cmd_quiet(cmd, timeout=timeout)
            if res.returncode == 0:
                return True
        except Exception:
            continue
    return False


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
            _run_cmd_quiet(["nircmd", "setsysvolume", str(int((clamped / 100.0) * 65535))])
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
        _run_first_command_ok(
            (
                ["amixer", "-D", "pulse", "sset", "Master", f"{clamped}%"],
                ["amixer", "sset", "Master", f"{clamped}%"],
                ["pactl", "set-sink-volume", "@DEFAULT_SINK@", f"{clamped}%"],
            ),
            timeout=2.5,
        )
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
        _run_first_command_ok(
            (
                ["amixer", "-D", "pulse", "sset", "Master", state_arg],
                ["amixer", "sset", "Master", state_arg],
                ["pactl", "set-sink-mute", "@DEFAULT_SINK@", "1" if muted_bool else "0"],
            ),
            timeout=2.5,
        )
    return muted_bool


CURRENT_BRIGHTNESS = 80
MONITORS_CACHE = []
_BRIGHTNESS_LOCK = threading.Lock()


def _cache_monitors_result(monitors):
    global CURRENT_BRIGHTNESS, MONITORS_CACHE
    with _BRIGHTNESS_LOCK:
        CURRENT_BRIGHTNESS = monitors[0]["brightness"]
        MONITORS_CACHE = monitors
    return {"supported": True, "brightness": monitors[0]["brightness"], "monitors": monitors}


def get_monitors_brightness():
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
                    return _cache_monitors_result(monitors)
        except Exception:
            pass

        b = sbc.get_brightness()
        if isinstance(b, list) and b:
            for idx, val in enumerate(b):
                monitors.append(
                    {"id": str(idx), "name": f"Display {idx + 1}", "brightness": max(0, min(100, int(val)))}
                )
            return _cache_monitors_result(monitors)
        if isinstance(b, (int, float)):
            return _cache_monitors_result(
                [{"id": "0", "name": "Primary Display", "brightness": max(0, min(100, int(b)))}]
            )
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
                return _cache_monitors_result(monitors)
        except Exception:
            pass

    elif "darwin" in OS_NAME:
        try:
            out = _check_output_quiet(["brightness", "-l"], timeout=3.0)
            for line in out.splitlines():
                line_lower = line.lower()
                if "brightness" not in line_lower:
                    continue
                val_str = None
                if "=" in line or ":" in line:
                    val_str = line.split("=" if "=" in line else ":")[-1].strip()
                elif "display" in line_lower:
                    val_str = line.split()[-1].strip()
                if val_str is None:
                    continue
                try:
                    val = float(val_str)
                    idx = len(monitors)
                    monitors.append(
                        {"id": str(idx), "name": f"Display {idx + 1}", "brightness": max(0, min(100, int(val * 100)))}
                    )
                except Exception:
                    pass
            if monitors:
                return _cache_monitors_result(monitors)
        except Exception:
            pass

    else:
        try:
            out = _check_output_quiet(["brightnessctl", "g"], timeout=2.5).strip()
            max_b = _check_output_quiet(["brightnessctl", "m"], timeout=2.5).strip()
            if out.isdigit() and max_b.isdigit() and int(max_b) > 0:
                val = max(0, min(100, int((int(out) / int(max_b)) * 100)))
                return _cache_monitors_result([{"id": "0", "name": "Built-in Display", "brightness": val}])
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

    return _run_first_command_ok(mac_cmds if "darwin" in OS_NAME else linux_cmds, timeout=2.0)
