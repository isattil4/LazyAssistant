# VLC desktop executable discovery, window focus promotion, HTTP interface autoconfig, and instance diagnostics.
import os
import re
import secrets
import shutil
import socket
import subprocess
import sys
import threading
import time

from server.config import (
    OS_NAME,
    _check_output_quiet,
    load_settings,
    logger,
    runtime_state,
    save_settings,
)

_VLC_INSTALLED_CACHE = {"value": None, "ts": 0.0}
_VLC_INSTALLED_LOCK = threading.Lock()

_VLC_INSTANCE_CACHE = {}
_VLC_INSTANCE_LOCK = threading.Lock()
_VLC_INSTANCE_CACHE_TTL = 2.5


def _find_vlc_executable():
    """Return executable path/command list for VLC if installed, else None."""
    if "windows" in OS_NAME:
        for p in (
            r"C:\Program Files\VideoLAN\VLC\vlc.exe",
            r"C:\Program Files (x86)\VideoLAN\VLC\vlc.exe",
        ):
            if os.path.exists(p):
                return [p]
        which_vlc = shutil.which("vlc")
        return [which_vlc] if which_vlc else None
    if "darwin" in OS_NAME:
        app_bin = "/Applications/VLC.app/Contents/MacOS/VLC"
        if os.path.exists(app_bin):
            return [app_bin]
        if os.path.exists("/Applications/VLC.app"):
            return ["open", "-a", "VLC", "--args"]
        which_vlc = shutil.which("vlc")
        return [which_vlc] if which_vlc else None
    which_vlc = shutil.which("vlc")
    return [which_vlc] if which_vlc else None


def check_vlc_installed(force=False):
    with _VLC_INSTALLED_LOCK:
        now = time.monotonic()
        if not force and _VLC_INSTALLED_CACHE["value"] is not None and (now - _VLC_INSTALLED_CACHE["ts"]) < 15.0:
            return _VLC_INSTALLED_CACHE["value"]

        found = _find_vlc_executable() is not None
        _VLC_INSTALLED_CACHE["value"] = found
        _VLC_INSTALLED_CACHE["ts"] = now
        return found


def invalidate_vlc_caches():
    with _VLC_INSTALLED_LOCK:
        _VLC_INSTALLED_CACHE["ts"] = 0.0
    with _VLC_INSTANCE_LOCK:
        _VLC_INSTANCE_CACHE.clear()


def _collect_vlc_pids(preferred_pid=None):
    pids = set()
    if isinstance(preferred_pid, int) and preferred_pid > 0:
        pids.add(preferred_pid)
    try:
        import psutil  # type: ignore

        for proc in psutil.process_iter(["pid", "name"]):
            try:
                pname = (proc.info.get("name") or "").lower()
                if pname in ("vlc.exe", "vlc"):
                    pid = proc.info.get("pid")
                    if isinstance(pid, int) and pid > 0:
                        pids.add(pid)
            except Exception:
                continue
    except Exception:
        pass
    return pids


def _bring_vlc_window_to_front_windows(preferred_pid=None):
    """Find visible VLC top-level window(s) and raise them to the top of Z-order on Windows."""
    import ctypes
    from ctypes import wintypes

    user32 = ctypes.windll.user32
    kernel32 = ctypes.windll.kernel32
    enum_proc_type = ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HWND, wintypes.LPARAM)

    user32.IsWindowVisible.argtypes = [wintypes.HWND]
    user32.IsWindowVisible.restype = wintypes.BOOL
    user32.GetWindow.argtypes = [wintypes.HWND, wintypes.UINT]
    user32.GetWindow.restype = wintypes.HWND
    user32.GetWindowThreadProcessId.argtypes = [wintypes.HWND, ctypes.POINTER(wintypes.DWORD)]
    user32.GetWindowThreadProcessId.restype = wintypes.DWORD
    user32.GetWindowTextLengthW.argtypes = [wintypes.HWND]
    user32.GetWindowTextLengthW.restype = ctypes.c_int
    user32.GetWindowTextW.argtypes = [wintypes.HWND, wintypes.LPWSTR, ctypes.c_int]
    user32.GetWindowTextW.restype = ctypes.c_int
    user32.EnumWindows.argtypes = [enum_proc_type, wintypes.LPARAM]
    user32.EnumWindows.restype = wintypes.BOOL
    user32.GetForegroundWindow.argtypes = []
    user32.GetForegroundWindow.restype = wintypes.HWND
    user32.AttachThreadInput.argtypes = [wintypes.DWORD, wintypes.DWORD, wintypes.BOOL]
    user32.AttachThreadInput.restype = wintypes.BOOL
    user32.IsIconic.argtypes = [wintypes.HWND]
    user32.IsIconic.restype = wintypes.BOOL
    user32.ShowWindow.argtypes = [wintypes.HWND, ctypes.c_int]
    user32.ShowWindow.restype = wintypes.BOOL
    user32.BringWindowToTop.argtypes = [wintypes.HWND]
    user32.BringWindowToTop.restype = wintypes.BOOL
    user32.SetWindowPos.argtypes = [
        wintypes.HWND,
        wintypes.HWND,
        ctypes.c_int,
        ctypes.c_int,
        ctypes.c_int,
        ctypes.c_int,
        wintypes.UINT,
    ]
    user32.SetWindowPos.restype = wintypes.BOOL
    user32.SetForegroundWindow.argtypes = [wintypes.HWND]
    user32.SetForegroundWindow.restype = wintypes.BOOL
    kernel32.GetCurrentThreadId.argtypes = []
    kernel32.GetCurrentThreadId.restype = wintypes.DWORD

    target_pids = _collect_vlc_pids(preferred_pid=preferred_pid)
    matched_hwnds = []

    def _enum_cb(hwnd, _lparam):
        try:
            if not user32.IsWindowVisible(hwnd):
                return True
            if user32.GetWindow(hwnd, 4):  # GW_OWNER == 4; skip owned popups/tooltips
                return True
            pid_val = wintypes.DWORD(0)
            user32.GetWindowThreadProcessId(hwnd, ctypes.byref(pid_val))
            length = user32.GetWindowTextLengthW(hwnd)
            title = ""
            if length > 0:
                buf = ctypes.create_unicode_buffer(length + 1)
                user32.GetWindowTextW(hwnd, buf, length + 1)
                title = buf.value or ""
            is_vlc_pid = bool(target_pids and pid_val.value in target_pids)
            is_vlc_title = "vlc media player" in title.lower()
            if (is_vlc_pid and (length > 0 or not target_pids)) or is_vlc_title:
                matched_hwnds.append(hwnd)
        except Exception:
            pass
        return True

    user32.EnumWindows(enum_proc_type(_enum_cb), 0)
    if not matched_hwnds:
        return False

    SW_SHOWMAXIMIZED = 3
    SW_RESTORE = 9
    HWND_TOPMOST = wintypes.HWND(-1)
    HWND_NOTOPMOST = wintypes.HWND(-2)
    SWP_NOMOVE = 0x0002
    SWP_NOSIZE = 0x0001
    SWP_SHOWWINDOW = 0x0040

    fg_hwnd = user32.GetForegroundWindow()
    fg_tid = user32.GetWindowThreadProcessId(fg_hwnd, None) if fg_hwnd else 0
    cur_tid = kernel32.GetCurrentThreadId()

    raised = False
    for hwnd in matched_hwnds:
        target_tid = user32.GetWindowThreadProcessId(hwnd, None)
        attached_fg = False
        attached_target = False
        try:
            if fg_tid and fg_tid != cur_tid:
                attached_fg = bool(user32.AttachThreadInput(cur_tid, fg_tid, True))
            if target_tid and target_tid != cur_tid and target_tid != fg_tid:
                attached_target = bool(user32.AttachThreadInput(cur_tid, target_tid, True))

            if user32.IsIconic(hwnd):
                user32.ShowWindow(hwnd, SW_RESTORE)
            user32.ShowWindow(hwnd, SW_SHOWMAXIMIZED)

            user32.BringWindowToTop(hwnd)
            user32.SetWindowPos(hwnd, HWND_TOPMOST, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_SHOWWINDOW)
            user32.SetWindowPos(hwnd, HWND_NOTOPMOST, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_SHOWWINDOW)
            user32.SetForegroundWindow(hwnd)
            raised = True
        except Exception:
            pass
        finally:
            if attached_target:
                try:
                    user32.AttachThreadInput(cur_tid, target_tid, False)
                except Exception:
                    pass
            if attached_fg:
                try:
                    user32.AttachThreadInput(cur_tid, fg_tid, False)
                except Exception:
                    pass
    return raised


def bring_vlc_window_to_front(preferred_pid=None, wait_timeout=1.5):
    """Best-effort promote VLC's desktop window above other windows after launch."""
    deadline = time.monotonic() + max(0.0, float(wait_timeout or 0.0))
    if sys.platform.startswith("win") or os.name == "nt":
        while True:
            try:
                if _bring_vlc_window_to_front_windows(preferred_pid=preferred_pid):
                    return True
            except Exception as exc:
                logger.debug("[VLC] Could not raise VLC window: %s", exc)
                return False
            if time.monotonic() >= deadline:
                return False
            time.sleep(0.15)
    elif sys.platform == "darwin":
        try:
            mac_script = (
                'tell application "VLC" to activate\n'
                'try\n'
                'tell application "System Events" to tell process "VLC"\n'
                'set frontmost to true\n'
                'if (count of windows) > 0 then set value of attribute "AXZoomed" of window 1 to true\n'
                'end tell\n'
                'end try'
            )
            proc = subprocess.run(
                ["osascript", "-e", mac_script],
                stdin=subprocess.DEVNULL,
                capture_output=True,
                timeout=2.5,
            )
            return proc.returncode == 0
        except Exception:
            return False
    else:
        for cmd in (
            ["wmctrl", "-a", "VLC"],
            ["xdotool", "search", "--onlyvisible", "--class", "vlc", "windowactivate", "windowsize", "100%", "100%"],
        ):
            try:
                proc = subprocess.run(
                    cmd,
                    stdin=subprocess.DEVNULL,
                    capture_output=True,
                    timeout=2.0,
                )
                if proc.returncode == 0:
                    if cmd[0] == "wmctrl":
                        try:
                            subprocess.run(
                                ["wmctrl", "-r", "VLC", "-b", "add,maximized_vert,maximized_horz"],
                                stdin=subprocess.DEVNULL,
                                capture_output=True,
                                timeout=1.5,
                            )
                        except Exception:
                            pass
                    return True
            except FileNotFoundError:
                continue
            except Exception:
                continue
        return False


def check_vlc_http_running(port=8080):
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
            s.settimeout(0.6)
            return s.connect_ex(("127.0.0.1", int(port))) == 0
    except Exception:
        return False


def get_vlcrc_path():
    if "windows" in OS_NAME:
        appdata = os.environ.get("APPDATA")
        if appdata:
            return os.path.join(appdata, "vlc", "vlcrc")
        return os.path.join(os.path.expanduser("~"), "AppData", "Roaming", "vlc", "vlcrc")
    if "darwin" in OS_NAME:
        return os.path.expanduser("~/Library/Preferences/org.videolan.vlc/vlcrc")
    return os.path.expanduser("~/.config/vlc/vlcrc")


def _count_vlc_processes_and_owner(vlc_port):
    """Return (instance_count, http_owner_pid) using psutil when available, else OS CLI tools."""
    target_port = int(vlc_port)
    try:
        import psutil  # type: ignore

        pids = []
        owner_pid = None
        for proc in psutil.process_iter(["pid", "name"]):
            try:
                pname = (proc.info.get("name") or "").lower()
                if pname in ("vlc.exe", "vlc"):
                    pid = proc.info.get("pid")
                    if pid is not None:
                        pids.append(pid)
                    if owner_pid is None:
                        conn_fn = getattr(proc, "net_connections", None) or getattr(proc, "connections", None)
                        if conn_fn is not None:
                            for conn in conn_fn(kind="inet"):
                                laddr = getattr(conn, "laddr", None)
                                status = str(getattr(conn, "status", "")).upper()
                                if laddr and getattr(laddr, "port", None) == target_port and status == "LISTEN":
                                    owner_pid = pid
                                    break
            except Exception:
                continue
        return len(pids), owner_pid
    except ImportError:
        pass
    except Exception:
        pass

    try:
        if "windows" in OS_NAME:
            out = _check_output_quiet(["tasklist", "/FI", "IMAGENAME eq vlc.exe", "/FO", "CSV", "/NH"], timeout=2.5)
            count = sum(1 for line in out.splitlines() if "vlc.exe" in line.lower())
            return count, None
        out = _check_output_quiet(["pgrep", "-x", "vlc"], timeout=2.5)
        pids = [line.strip() for line in out.splitlines() if line.strip()]
        return len(pids), None
    except Exception:
        return 0, None


def get_vlc_instance_info(vlc_port=8080, http_reachable=None, force=False):
    """Detect running VLC windows/processes and build multi-instance warning diagnostics."""
    port_num = max(1, min(65535, int(vlc_port or 8080)))
    now = time.monotonic()
    with _VLC_INSTANCE_LOCK:
        cached = _VLC_INSTANCE_CACHE.get(port_num)
        if not force and cached is not None and (now - cached["ts"]) < _VLC_INSTANCE_CACHE_TTL:
            count = cached["count"]
            owner_pid = cached["owner_pid"]
        else:
            count, owner_pid = _count_vlc_processes_and_owner(port_num)
            _VLC_INSTANCE_CACHE[port_num] = {
                "count": count,
                "owner_pid": owner_pid,
                "ts": now,
            }

    if http_reachable is None:
        http_reachable = check_vlc_http_running(port_num)

    warning = ""
    if http_reachable and count > 1:
        if owner_pid is not None:
            warning = (
                f"{count} VLC windows detected — remote controls only apply to "
                f"the first window (PID {owner_pid}) on port {port_num}."
            )
        else:
            warning = (
                f"{count} VLC windows detected — remote controls only apply to "
                f"the first window on port {port_num}."
            )
    elif not http_reachable and count > 1:
        warning = (
            f"{count} VLC windows are open, but none is listening on HTTP port {port_num}. "
            f"The first window (which owned port {port_num}) was likely closed — close extra "
            f"VLC windows and reopen VLC."
        )
    elif not http_reachable and count == 1:
        warning = (
            f"VLC is running, but its HTTP interface is not listening on port {port_num}. "
            f"Run VLC HTTP auto-config in the PC dashboard or restart VLC."
        )

    return {
        "vlc_instance_count": count,
        "http_owner_pid": owner_pid,
        "vlc_port": port_num,
        "vlc_http_reachable": bool(http_reachable),
        "vlc_instance_warning": warning,
    }


def attach_vlc_instance_metadata(payload, vlc_port=8080, http_reachable=True, force=False):
    """Attach vlc_installed, vlc_instance_count, vlc_port, and any multi-instance warning to a JSON payload."""
    if not isinstance(payload, dict):
        return payload
    info = get_vlc_instance_info(vlc_port=vlc_port, http_reachable=http_reachable, force=force)
    payload["vlc_installed"] = check_vlc_installed()
    payload["vlc_instance_count"] = info["vlc_instance_count"]
    payload["vlc_port"] = info["vlc_port"]
    if info["vlc_instance_warning"]:
        payload["vlc_instance_warning"] = info["vlc_instance_warning"]
    else:
        payload.pop("vlc_instance_warning", None)
    return payload


def is_vlc_process_running():
    count, _ = _count_vlc_processes_and_owner(8080)
    return count > 0


def autoconfig_vlc_lua_http(custom_password=None, port=8080, one_instance=True):
    port = max(1, min(65535, int(port)))
    password = custom_password or secrets.token_hex(6)
    vlcrc_path = get_vlcrc_path()
    os.makedirs(os.path.dirname(vlcrc_path), exist_ok=True)

    lines = []
    if os.path.exists(vlcrc_path):
        try:
            with open(vlcrc_path, "r", encoding="utf-8", errors="ignore") as f:
                lines = f.readlines()
        except Exception:
            lines = []

    has_extraintf = False
    has_password = False
    has_port = False
    has_one_instance = False
    has_one_instance_file = False
    new_lines = []

    for line in lines:
        stripped = line.strip()
        if re.match(r"^#?\s*extraintf\s*=", stripped, re.IGNORECASE):
            new_lines.append("extraintf=http\n")
            has_extraintf = True
        elif re.match(r"^#?\s*http-password\s*=", stripped, re.IGNORECASE):
            new_lines.append(f"http-password={password}\n")
            has_password = True
        elif re.match(r"^#?\s*http-port\s*=", stripped, re.IGNORECASE):
            new_lines.append(f"http-port={port}\n")
            has_port = True
        elif one_instance and re.match(r"^#?\s*one-instance\s*=", stripped, re.IGNORECASE):
            new_lines.append("one-instance=1\n")
            has_one_instance = True
        elif one_instance and re.match(r"^#?\s*one-instance-when-started-from-file\s*=", stripped, re.IGNORECASE):
            new_lines.append("one-instance-when-started-from-file=1\n")
            has_one_instance_file = True
        else:
            new_lines.append(line)

    missing_core = (
        (not has_extraintf)
        or (not has_password)
        or (not has_port)
        or (one_instance and (not has_one_instance or not has_one_instance_file))
    )
    if missing_core:
        new_lines.append("\n# --- Added automatically by Lazy Assistant Universal Server ---\n")
        if any(re.match(r"^\s*\[.+\]\s*$", ln) for ln in new_lines):
            new_lines.append("[core]\n")
        if not has_extraintf:
            new_lines.append("extraintf=http\n")
        if not has_password:
            new_lines.append(f"http-password={password}\n")
        if not has_port:
            new_lines.append(f"http-port={port}\n")
        if one_instance and not has_one_instance:
            new_lines.append("one-instance=1\n")
        if one_instance and not has_one_instance_file:
            new_lines.append("one-instance-when-started-from-file=1\n")

    with open(vlcrc_path, "w", encoding="utf-8") as f:
        f.writelines(new_lines)

    runtime_state.set_vlc_config(port, password)
    st = load_settings()
    st["vlc_password"] = password
    st["vlc_port"] = port
    st["vlc_skipped"] = False
    save_settings(st)

    running = is_vlc_process_running()
    return password, port, vlcrc_path, running


def launch_vlc(vlc_port=None, vlc_pass=None, target_uri=None, wait_timeout=4.5):
    """Launch VLC on the PC with HTTP interface flags (and optional file/stream URI)."""
    from server.vlc_state import _resolve_vlc_target
    from server.vlc import vlc_event_broker

    resolved_port, resolved_pass = _resolve_vlc_target(port=vlc_port, password=vlc_pass)
    exe_cmd = _find_vlc_executable()
    if not exe_cmd:
        return {
            "launched": False,
            "running": False,
            "vlc_installed": False,
            "vlc_port": resolved_port,
            "error": "VLC Media Player is not installed on this PC.",
        }

    vlcrc_path = get_vlcrc_path()
    if resolved_pass or not os.path.exists(vlcrc_path):
        try:
            configured_pass = resolved_pass or None
            resolved_pass, resolved_port, _, _ = autoconfig_vlc_lua_http(
                custom_password=configured_pass,
                port=resolved_port,
            )
        except Exception as exc:
            logger.warning("[VLC Launch] Could not auto-configure vlcrc: %s", exc)

    args = list(exe_cmd) + [
        "--extraintf=http",
        f"--http-port={resolved_port}",
        "--one-instance",
    ]
    if target_uri:
        args.append(str(target_uri))

    popen_kwargs = {
        "shell": False,
        "stdin": subprocess.DEVNULL,
        "stdout": subprocess.DEVNULL,
        "stderr": subprocess.DEVNULL,
    }
    if os.name == "nt":
        popen_kwargs["creationflags"] = getattr(subprocess, "DETACHED_PROCESS", 0x00000008) | getattr(
            subprocess, "CREATE_NEW_PROCESS_GROUP", 0x00000200
        )
        if hasattr(subprocess, "STARTUPINFO"):
            si = subprocess.STARTUPINFO()
            si.dwFlags |= getattr(subprocess, "STARTF_USESHOWWINDOW", 0x00000001)
            si.wShowWindow = 3  # SW_SHOWMAXIMIZED
            popen_kwargs["startupinfo"] = si
    else:
        popen_kwargs["close_fds"] = True
        popen_kwargs["start_new_session"] = True

    proc = subprocess.Popen(args, **popen_kwargs)
    launched_pid = proc.pid if isinstance(getattr(proc, "pid", None), int) else None
    invalidate_vlc_caches()

    deadline = time.monotonic() + max(0.0, float(wait_timeout or 0.0))
    http_ready = check_vlc_http_running(resolved_port)
    while not http_ready and time.monotonic() < deadline:
        time.sleep(0.25)
        http_ready = check_vlc_http_running(resolved_port)

    bring_vlc_window_to_front(preferred_pid=launched_pid, wait_timeout=1.5 if http_ready else 0.5)

    invalidate_vlc_caches()
    vlc_event_broker.notify_command(resolved_port, resolved_pass)
    return {
        "launched": True,
        "running": http_ready,
        "vlc_installed": True,
        "vlc_port": resolved_port,
    }
