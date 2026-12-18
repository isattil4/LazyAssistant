# Cross-platform Launch-at-Login configuration helper (Windows Registry Run, macOS LaunchAgent, Linux XDG autostart).
import os
import platform
import shlex
import subprocess
import sys
import threading
import time
from xml.sax.saxutils import escape as xml_escape

from server.config import BASE_DIR, OS_NAME, logger, notify_web_subscribers

AUTOSTART_REG_PATH = r"Software\Microsoft\Windows\CurrentVersion\Run"
AUTOSTART_APPROVED_REG_PATH = r"Software\Microsoft\Windows\CurrentVersion\Explorer\StartupApproved\Run"
AUTOSTART_REG_VALUE = "LazyAssistantCompanion"
MAC_PLIST_LABEL = "com.lazyassistant.server"
LINUX_DESKTOP_FILENAME = "lazy-assistant.desktop"
_STARTUP_APPROVED_ENABLED_BYTES = b"\x02" + b"\x00" * 11
_AUTOSTART_CACHE_TTL_SECONDS = 10.0
_autostart_cache_lock = threading.Lock()
_autostart_status_cache = {"expires_at": 0.0, "status": None}


def invalidate_autostart_cache():
    """Clear the cached Launch-at-Login status so the next query re-reads OS state."""
    with _autostart_cache_lock:
        _autostart_status_cache["expires_at"] = 0.0
        _autostart_status_cache["status"] = None


def _normalize_os(os_name=None):
    return (OS_NAME if os_name is None else str(os_name)).strip().lower()


def _resolve_entry_script(entry_script=None):
    if entry_script:
        return os.path.abspath(entry_script)
    return os.path.abspath(os.path.join(BASE_DIR, "lazy_assistant_server.py"))


def get_launch_args(entry_script=None, no_browser=True, frozen=None, executable=None):
    """Build the command-line argument list used to launch the server at user login."""
    is_frozen = getattr(sys, "frozen", False) if frozen is None else bool(frozen)
    exe = executable or sys.executable
    if is_frozen:
        args = [exe]
    else:
        script_path = _resolve_entry_script(entry_script)
        # Prefer pythonw.exe on Windows script launches so login doesn't pop a console window
        if os.name == "nt" and exe.lower().endswith("python.exe"):
            candidate_w = exe[:-10] + "pythonw.exe"
            if os.path.isfile(candidate_w):
                exe = candidate_w
        args = [exe, script_path]
    if no_browser:
        args.append("--no-browser")
    return args


def get_launch_command_str(os_name=None, entry_script=None, no_browser=True, frozen=None, executable=None):
    args = get_launch_args(
        entry_script=entry_script,
        no_browser=no_browser,
        frozen=frozen,
        executable=executable,
    )
    plat = _normalize_os(os_name)
    if "windows" in plat:
        # Always double-quote executable/script paths in Windows Run registry entries
        quoted = []
        for idx, part in enumerate(args):
            if idx == 0 or (not part.startswith("-") and (os.path.sep in part or "/" in part or ":" in part)):
                quoted.append(f'"{part}"')
            else:
                quoted.append(subprocess.list2cmdline([part]))
        return " ".join(quoted)
    return " ".join(shlex.quote(part) for part in args)


def _extract_windows_target_path(command_str):
    raw = str(command_str or "").strip()
    if not raw:
        return ""
    if raw.startswith('"'):
        end = raw.find('"', 1)
        if end > 1:
            return raw[1:end].strip()
    return raw.split(" ", 1)[0].strip()


def _normalize_win_path_cmp(path_str):
    return os.path.normcase(os.path.normpath(str(path_str or "").strip().strip('"')))


def _is_windows_startup_approved(reg):
    try:
        key = reg.OpenKey(reg.HKEY_CURRENT_USER, AUTOSTART_APPROVED_REG_PATH, 0, reg.KEY_READ)
        try:
            raw, _ = reg.QueryValueEx(key, AUTOSTART_REG_VALUE)
            if isinstance(raw, (bytes, bytearray)) and len(raw) >= 1:
                # Windows StartupApproved binary flag: even byte (0x02/0x06) = enabled, odd (0x03/0x01/0x07) = disabled
                return (raw[0] & 0x01) == 0
            return True
        except FileNotFoundError:
            return True
        finally:
            reg.CloseKey(key)
    except FileNotFoundError:
        return True
    except Exception as exc:
        logger.debug("[Autostart] Could not read StartupApproved registry entry: %s", exc)
        return True


def _set_windows_startup_approved(reg, enabled):
    reg_binary = getattr(reg, "REG_BINARY", 3)
    try:
        key = reg.CreateKeyEx(
            reg.HKEY_CURRENT_USER,
            AUTOSTART_APPROVED_REG_PATH,
            0,
            reg.KEY_SET_VALUE | reg.KEY_READ,
        )
        try:
            if enabled:
                reg.SetValueEx(key, AUTOSTART_REG_VALUE, 0, reg_binary, _STARTUP_APPROVED_ENABLED_BYTES)
            else:
                try:
                    reg.DeleteValue(key, AUTOSTART_REG_VALUE)
                except FileNotFoundError:
                    pass
        finally:
            reg.CloseKey(key)
    except Exception as exc:
        logger.debug("[Autostart] Could not update StartupApproved registry entry: %s", exc)


def _inspect_windows_autostart(winreg_module=None, executable=None, frozen=None, entry_script=None):
    details = {
        "registered_command": "",
        "approved": True,
        "target_exists": False,
        "path_matches_current": False,
        "diagnostic": "",
    }
    try:
        reg = winreg_module
        if reg is None:
            import winreg as reg  # type: ignore
        key = reg.OpenKey(reg.HKEY_CURRENT_USER, AUTOSTART_REG_PATH, 0, reg.KEY_READ)
        try:
            val, _ = reg.QueryValueEx(key, AUTOSTART_REG_VALUE)
            details["registered_command"] = str(val or "").strip()
        except FileNotFoundError:
            details["registered_command"] = ""
        finally:
            reg.CloseKey(key)

        if not details["registered_command"]:
            return details

        target_path = _extract_windows_target_path(details["registered_command"])
        details["target_exists"] = bool(target_path and os.path.isfile(target_path))
        details["approved"] = _is_windows_startup_approved(reg)

        current_args = get_launch_args(entry_script=entry_script, no_browser=True, frozen=frozen, executable=executable)
        if current_args and target_path:
            details["path_matches_current"] = (
                _normalize_win_path_cmp(target_path) == _normalize_win_path_cmp(current_args[0])
            )

        if not details["approved"]:
            details["diagnostic"] = (
                "Blocked in Windows Task Manager / Startup Settings. Re-enable Launch at Login to restore."
            )
        elif not details["target_exists"]:
            details["diagnostic"] = (
                f"Startup points to missing file ({target_path}). Click Enable Startup to update it."
            )
        elif not details["path_matches_current"]:
            details["diagnostic"] = (
                f"Startup currently points to a different build ({target_path}). Toggle off and on to update."
            )
    except Exception as exc:
        logger.debug("[Autostart] Failed inspecting Windows Run registry entry: %s", exc)
    return details


def _get_autostart_path(os_name=None, home_dir=None, xdg_config_home=None):
    plat = _normalize_os(os_name)
    home = os.path.expanduser("~") if home_dir is None else home_dir
    if "windows" in plat:
        return f"HKCU\\{AUTOSTART_REG_PATH}\\{AUTOSTART_REG_VALUE}"
    if "darwin" in plat:
        return os.path.join(home, "Library", "LaunchAgents", f"{MAC_PLIST_LABEL}.plist")
    if "linux" in plat:
        xdg = xdg_config_home or os.environ.get("XDG_CONFIG_HOME") or os.path.join(home, ".config")
        return os.path.join(xdg, "autostart", LINUX_DESKTOP_FILENAME)
    return ""


def is_autostart_supported(os_name=None):
    plat = _normalize_os(os_name)
    return "windows" in plat or "darwin" in plat or "linux" in plat


def is_autostart_enabled(os_name=None, winreg_module=None, home_dir=None, xdg_config_home=None):
    plat = _normalize_os(os_name)
    if "windows" in plat:
        details = _inspect_windows_autostart(winreg_module=winreg_module)
        return bool(details["registered_command"] and details["approved"] and details["target_exists"])

    target_path = _get_autostart_path(plat, home_dir=home_dir, xdg_config_home=xdg_config_home)
    if not target_path:
        return False
    return os.path.isfile(target_path)


def _build_macos_plist(args, working_dir):
    program_args = "\n".join(f"        <string>{xml_escape(a)}</string>" for a in args)
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" '
        '"http://www.apple.com/DTDs/PropertyList-1.0.dtd">\n'
        '<plist version="1.0">\n'
        "<dict>\n"
        "    <key>Label</key>\n"
        f"    <string>{xml_escape(MAC_PLIST_LABEL)}</string>\n"
        "    <key>ProgramArguments</key>\n"
        "    <array>\n"
        f"{program_args}\n"
        "    </array>\n"
        "    <key>WorkingDirectory</key>\n"
        f"    <string>{xml_escape(working_dir)}</string>\n"
        "    <key>RunAtLoad</key>\n"
        "    <true/>\n"
        "    <key>KeepAlive</key>\n"
        "    <false/>\n"
        "</dict>\n"
        "</plist>\n"
    )


def _build_linux_desktop(cmd_str, working_dir):
    return (
        "[Desktop Entry]\n"
        "Type=Application\n"
        "Version=1.0\n"
        "Name=Lazy Assistant Companion\n"
        "Comment=Control PC audio, brightness, power, and VLC from Android\n"
        f"Exec={cmd_str}\n"
        f"Path={working_dir}\n"
        "Terminal=false\n"
        "X-GNOME-Autostart-enabled=true\n"
    )


def get_autostart_status(os_name=None, winreg_module=None, home_dir=None, xdg_config_home=None):
    use_cache = (
        os_name is None
        and winreg_module is None
        and home_dir is None
        and xdg_config_home is None
    )
    if use_cache:
        now = time.monotonic()
        with _autostart_cache_lock:
            cached = _autostart_status_cache["status"]
            if cached is not None and now < _autostart_status_cache["expires_at"]:
                return dict(cached)

    plat = _normalize_os(os_name)
    supported = is_autostart_supported(plat)
    diagnostic = ""
    registered_command = ""
    if supported and "windows" in plat:
        details = _inspect_windows_autostart(winreg_module=winreg_module)
        enabled = bool(details["registered_command"] and details["approved"] and details["target_exists"])
        diagnostic = details["diagnostic"]
        registered_command = details["registered_command"]
    else:
        enabled = (
            is_autostart_enabled(
                os_name=plat,
                winreg_module=winreg_module,
                home_dir=home_dir,
                xdg_config_home=xdg_config_home,
            )
            if supported
            else False
        )
    status = {
        "enabled": bool(enabled),
        "supported": bool(supported),
        "platform": plat or platform.system().lower(),
        "path": _get_autostart_path(plat, home_dir=home_dir, xdg_config_home=xdg_config_home),
        "command": get_launch_command_str(os_name=plat),
        "registered_command": registered_command,
        "diagnostic": diagnostic,
    }
    if use_cache:
        with _autostart_cache_lock:
            _autostart_status_cache["status"] = dict(status)
            _autostart_status_cache["expires_at"] = time.monotonic() + _AUTOSTART_CACHE_TTL_SECONDS
    return status


def set_autostart_enabled(
    enabled,
    os_name=None,
    winreg_module=None,
    home_dir=None,
    xdg_config_home=None,
    entry_script=None,
    frozen=None,
    executable=None,
    notify=True,
):
    plat = _normalize_os(os_name)
    if not is_autostart_supported(plat):
        raise RuntimeError(f"Launch at login is not supported on platform '{plat}'.")

    enable_flag = bool(enabled)
    args = get_launch_args(
        entry_script=entry_script,
        no_browser=True,
        frozen=frozen,
        executable=executable,
    )
    cmd_str = get_launch_command_str(
        os_name=plat,
        entry_script=entry_script,
        no_browser=True,
        frozen=frozen,
        executable=executable,
    )

    if "windows" in plat:
        reg = winreg_module
        if reg is None:
            import winreg as reg  # type: ignore
        key = reg.CreateKeyEx(reg.HKEY_CURRENT_USER, AUTOSTART_REG_PATH, 0, reg.KEY_SET_VALUE | reg.KEY_READ)
        try:
            if enable_flag:
                reg.SetValueEx(key, AUTOSTART_REG_VALUE, 0, reg.REG_SZ, cmd_str)
            else:
                try:
                    reg.DeleteValue(key, AUTOSTART_REG_VALUE)
                except FileNotFoundError:
                    pass
        finally:
            reg.CloseKey(key)
        _set_windows_startup_approved(reg, enable_flag)
    else:
        target_path = _get_autostart_path(plat, home_dir=home_dir, xdg_config_home=xdg_config_home)
        if enable_flag:
            os.makedirs(os.path.dirname(target_path), exist_ok=True)
            working_dir = os.path.dirname(args[0]) if (getattr(sys, "frozen", False) if frozen is None else frozen) else BASE_DIR
            content = _build_macos_plist(args, working_dir) if "darwin" in plat else _build_linux_desktop(cmd_str, working_dir)
            with open(target_path, "w", encoding="utf-8") as f:
                f.write(content)
        else:
            if os.path.isfile(target_path):
                os.unlink(target_path)

    invalidate_autostart_cache()
    status = get_autostart_status(
        os_name=plat,
        winreg_module=winreg_module,
        home_dir=home_dir,
        xdg_config_home=xdg_config_home,
    )
    logger.info(
        "[Autostart] Launch at login %s (%s -> %s)",
        "enabled" if enable_flag else "disabled",
        status["path"],
        cmd_str if enable_flag else "removed",
    )
    if notify:
        notify_web_subscribers("autostart_changed", status)
    return status
