# Cross-platform Launch-at-Login configuration helper (Windows Registry Run, macOS LaunchAgent, Linux XDG autostart).
import os
import platform
import shlex
import subprocess
import sys
from xml.sax.saxutils import escape as xml_escape

from server.config import BASE_DIR, OS_NAME, logger, notify_web_subscribers

AUTOSTART_REG_PATH = r"Software\Microsoft\Windows\CurrentVersion\Run"
AUTOSTART_REG_VALUE = "LazyAssistantCompanion"
MAC_PLIST_LABEL = "com.lazyassistant.server"
LINUX_DESKTOP_FILENAME = "lazy-assistant.desktop"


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
        return subprocess.list2cmdline(args)
    return " ".join(shlex.quote(part) for part in args)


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
        try:
            reg = winreg_module
            if reg is None:
                import winreg as reg  # type: ignore
            key = reg.OpenKey(reg.HKEY_CURRENT_USER, AUTOSTART_REG_PATH, 0, reg.KEY_READ)
            try:
                val, _ = reg.QueryValueEx(key, AUTOSTART_REG_VALUE)
                return bool(str(val or "").strip())
            except FileNotFoundError:
                return False
            finally:
                reg.CloseKey(key)
        except Exception:
            return False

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
    plat = _normalize_os(os_name)
    supported = is_autostart_supported(plat)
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
    return {
        "enabled": bool(enabled),
        "supported": bool(supported),
        "platform": plat or platform.system().lower(),
        "path": _get_autostart_path(plat, home_dir=home_dir, xdg_config_home=xdg_config_home),
        "command": get_launch_command_str(os_name=plat),
    }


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

    status = get_autostart_status(
        os_name=plat,
        winreg_module=winreg_module,
        home_dir=home_dir,
        xdg_config_home=xdg_config_home,
    )
    logger.info("[Autostart] Launch at login %s (%s)", "enabled" if enable_flag else "disabled", status["path"])
    if notify:
        notify_web_subscribers("autostart_changed", status)
    return status
