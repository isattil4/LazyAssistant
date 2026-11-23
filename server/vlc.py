# VLC Media Player local HTTP proxy, connection pooling, runtime track/scale state, and shared SSE polling broker.
import base64
import http.client
import json
import os
import pathlib
import queue
import re
import secrets
import shutil
import socket
import subprocess
import sys
import threading
import time
import urllib.parse

from flask import has_request_context, request

from server.config import (
    OS_NAME,
    _check_output_quiet,
    broadcast_system_event,
    load_settings,
    logger,
    notify_web_subscribers,
    runtime_state,
    save_settings,
)

# =============================================================================
# VLC Detection, Configuration & Shared Event Broker
# =============================================================================

_VLC_INSTALLED_CACHE = {"value": None, "ts": 0.0}
_VLC_INSTALLED_LOCK = threading.Lock()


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
    user32.SetWindowPos.argtypes = [wintypes.HWND, wintypes.HWND, ctypes.c_int, ctypes.c_int, ctypes.c_int, ctypes.c_int, wintypes.UINT]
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


def launch_vlc(vlc_port=None, vlc_pass=None, target_uri=None, wait_timeout=4.5):
    """Launch VLC on the PC with HTTP interface flags (and optional file/stream URI)."""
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

    # Ensure vlcrc exists / has HTTP configured if no password is configured yet
    vlcrc_path = get_vlcrc_path()
    if not resolved_pass and not os.path.exists(vlcrc_path):
        try:
            resolved_pass, resolved_port, _, _ = autoconfig_vlc_lua_http(port=resolved_port)
        except Exception as exc:
            logger.warning("[VLC Launch] Could not auto-configure vlcrc: %s", exc)

    args = list(exe_cmd) + [
        "--extraintf=http",
        f"--http-port={resolved_port}",
        "--one-instance",
    ]
    if resolved_pass:
        args.append(f"--http-password={resolved_pass}")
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


_VLC_INSTANCE_CACHE = {}
_VLC_INSTANCE_LOCK = threading.Lock()
_VLC_INSTANCE_CACHE_TTL = 2.5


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


def _resolve_vlc_target(params=None, port=None, password=None):
    default_port, default_pass = runtime_state.get_vlc_config()
    req_headers = request.headers if has_request_context() else {}

    raw_port = (
        port
        or req_headers.get("X-VLC-Port")
        or (params.get("vlc_port") if params else None)
        or default_port
    )
    try:
        vlc_port = max(1, min(65535, int(raw_port)))
    except Exception:
        vlc_port = default_port or 8080

    if password is not None:
        vlc_pass = str(password)
    else:
        hdr_pass = req_headers.get("X-VLC-Password")
        param_pass = params.get("vlc_password") if params else None
        vlc_pass = hdr_pass if hdr_pass is not None else (param_pass if param_pass is not None else default_pass)

    return vlc_port, str(vlc_pass or "")


_VLC_POOL_LOCK = threading.Lock()
_VLC_CONN_POOLS = {}
_VLC_POOL_MAX_PER_PORT = 4


def _set_tcp_nodelay(conn):
    sock = getattr(conn, "sock", None)
    if sock is not None:
        try:
            sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        except Exception:
            pass


def _borrow_vlc_conn(vlc_port):
    port_key = int(vlc_port)
    with _VLC_POOL_LOCK:
        q = _VLC_CONN_POOLS.get(port_key)
        if q is not None:
            try:
                return q.get_nowait()
            except queue.Empty:
                pass
    return http.client.HTTPConnection("127.0.0.1", port_key, timeout=3.5)


def _return_vlc_conn(vlc_port, conn):
    port_key = int(vlc_port)
    with _VLC_POOL_LOCK:
        q = _VLC_CONN_POOLS.get(port_key)
        if q is None:
            q = queue.LifoQueue(maxsize=_VLC_POOL_MAX_PER_PORT)
            _VLC_CONN_POOLS[port_key] = q
        try:
            q.put_nowait(conn)
            return
        except queue.Full:
            pass
    try:
        conn.close()
    except Exception:
        pass


def _fetch_vlc_http(subpath, params=None, vlc_port=8080, vlc_pass="", conn=None):
    query = ""
    if params:
        filtered = {k: v for k, v in params.items() if k not in ("vlc_port", "vlc_password")}
        if filtered:
            query = "?" + urllib.parse.urlencode(filtered)

    headers = {"Connection": "keep-alive"}
    if vlc_pass:
        auth_bytes = f":{vlc_pass}".encode("utf-8")
        headers["Authorization"] = f"Basic {base64.b64encode(auth_bytes).decode('ascii')}"

    path = f"/requests/{subpath}{query}"
    own_conn = conn is None

    def _run_once(active_conn):
        if getattr(active_conn, "sock", None) is None:
            active_conn.connect()
            _set_tcp_nodelay(active_conn)
        active_conn.request("GET", path, headers=headers)
        _set_tcp_nodelay(active_conn)
        resp = active_conn.getresponse()
        status = resp.status
        body = resp.read().decode("utf-8", errors="replace")
        will_close = bool(getattr(resp, "will_close", True))
        return status, body, will_close

    if not own_conn:
        try:
            status, body, _ = _run_once(conn)
            if status >= 400:
                return {"error": f"VLC HTTP {status}: Check VLC web password in settings", "details": body}, status
            try:
                return json.loads(body), status
            except Exception:
                return {"raw": body}, status
        except Exception as e:
            if conn is not None:
                try:
                    conn.close()
                except Exception:
                    pass
            return {"error": f"Cannot reach VLC at 127.0.0.1:{vlc_port} ({e})"}, 502

    last_err = None
    for attempt in range(2):
        pooled_conn = _borrow_vlc_conn(vlc_port)
        try:
            status, body, will_close = _run_once(pooled_conn)
            if will_close:
                try:
                    pooled_conn.close()
                except Exception:
                    pass
            else:
                _return_vlc_conn(vlc_port, pooled_conn)

            if status >= 400:
                return {"error": f"VLC HTTP {status}: Check VLC web password in settings", "details": body}, status
            try:
                return json.loads(body), status
            except Exception:
                return {"raw": body}, status
        except (http.client.HTTPException, OSError) as e:
            last_err = e
            try:
                pooled_conn.close()
            except Exception:
                pass
            if attempt == 0:
                continue
        except Exception as e:
            last_err = e
            try:
                pooled_conn.close()
            except Exception:
                pass
            break
    return {"error": f"Cannot reach VLC at 127.0.0.1:{vlc_port} ({last_err})"}, 502


def _proxy_to_vlc(subpath, params=None, port=None, password=None):
    vlc_port, vlc_pass = _resolve_vlc_target(params=params, port=port, password=password)
    return _fetch_vlc_http(subpath, params=params, vlc_port=vlc_port, vlc_pass=vlc_pass)


_vlc_runtime_lock = threading.Lock()
_vlc_runtime_state = {}
_CROP_CYCLE_LABELS = ("Default", "16:10", "16:9", "4:3", "1.85:1", "2.21:1", "2.35:1", "2.39:1", "5:3", "1:1", "5:4")


def _vlc_media_key(data):
    if not isinstance(data, dict):
        return ("", "", 0)
    meta = data.get("information", {}).get("category", {}).get("meta", {})
    if not isinstance(meta, dict):
        meta = {}
    filename = str(meta.get("filename", "") or "")
    title = str(meta.get("title", "") or data.get("title", "") or "")
    try:
        length = int(data.get("length", 0) or 0)
    except Exception:
        length = 0
    return (filename, title, length)


def _vlc_stream_signature(data):
    """Return a deterministic signature of all Stream categories and selection flags."""
    if not isinstance(data, dict):
        return ()
    categories = data.get("information", {}).get("category", {})
    if not isinstance(categories, dict):
        return ()
    sig_items = []
    for cat_name in sorted(categories.keys(), key=lambda k: str(k).lower()):
        cat_val = categories.get(cat_name)
        if not isinstance(cat_val, dict):
            continue
        is_stream = str(cat_name).strip().lower().startswith("stream") or any(
            str(k).strip().lower() in ("type", "selected", "language", "codec") for k in cat_val.keys()
        )
        if not is_stream:
            continue
        normalized_fields = tuple(
            sorted((str(k).strip().lower(), str(v).strip()) for k, v in cat_val.items())
        )
        sig_items.append((str(cat_name).strip().lower(), normalized_fields))
    return tuple(sig_items)


def _get_vlc_runtime_entry(vlc_port):
    port_key = int(vlc_port)
    entry = _vlc_runtime_state.get(port_key)
    if entry is None:
        entry = {
            "media_key": None,
            "audio_track": None,
            "subtitle_track": None,
            "sub_text_scale": 100,
            "audio_delay_ms": 0,
            "subtitle_delay_ms": 0,
            "aspect_ratio": "default",
            "crop_step": 0,
        }
        _vlc_runtime_state[port_key] = entry
    return entry


def _apply_vlc_runtime_state(vlc_port, data):
    if not isinstance(data, dict):
        return data
    media_key = _vlc_media_key(data)
    with _vlc_runtime_lock:
        entry = _get_vlc_runtime_entry(vlc_port)
        if entry["media_key"] is not None and entry["media_key"] != media_key:
            entry["audio_track"] = None
            entry["subtitle_track"] = None
            entry["audio_delay_ms"] = 0
            entry["subtitle_delay_ms"] = 0
            entry["aspect_ratio"] = "default"
            entry["crop_step"] = 0
        entry["media_key"] = media_key

        if "audio_track" in data and data["audio_track"] is not None:
            try:
                entry["audio_track"] = int(data["audio_track"])
            except Exception:
                pass
        elif entry["audio_track"] is not None:
            data["audio_track"] = entry["audio_track"]

        if "subtitle_track" in data and data["subtitle_track"] is not None:
            try:
                entry["subtitle_track"] = int(data["subtitle_track"])
            except Exception:
                pass
        elif entry["subtitle_track"] is not None:
            data["subtitle_track"] = entry["subtitle_track"]

        if "sub_text_scale" in data and data["sub_text_scale"] is not None:
            try:
                entry["sub_text_scale"] = max(10, min(500, int(data["sub_text_scale"])))
            except Exception:
                pass
        else:
            data["sub_text_scale"] = entry["sub_text_scale"]

        # Audio / Subtitle delay (VLC status.json reports seconds in audiodelay / subtitledelay)
        if "audiodelay" in data and data["audiodelay"] is not None:
            try:
                entry["audio_delay_ms"] = max(-10000, min(10000, int(round(float(data["audiodelay"]) * 1000))))
            except Exception:
                pass
        data["audio_delay_ms"] = int(entry["audio_delay_ms"])

        if "subtitledelay" in data and data["subtitledelay"] is not None:
            try:
                entry["subtitle_delay_ms"] = max(-10000, min(10000, int(round(float(data["subtitledelay"]) * 1000))))
            except Exception:
                pass
        data["subtitle_delay_ms"] = int(entry["subtitle_delay_ms"])

        if "aspectratio" in data:
            raw_ar = str(data.get("aspectratio") or "").strip()
            entry["aspect_ratio"] = "default" if raw_ar.lower() in ("", "default", "reset", "none", "0:0") else raw_ar
        data["aspect_ratio"] = entry["aspect_ratio"]
        data["crop_ratio"] = _CROP_CYCLE_LABELS[entry["crop_step"] % len(_CROP_CYCLE_LABELS)]
    return data


def _record_vlc_command(vlc_port, req_params, data=None):
    cmd = str((req_params or {}).get("command", "") or "").strip()
    val = (req_params or {}).get("val")
    media_key = _vlc_media_key(data) if isinstance(data, dict) else None
    with _vlc_runtime_lock:
        entry = _get_vlc_runtime_entry(vlc_port)
        if media_key is not None:
            if entry["media_key"] is not None and entry["media_key"] != media_key:
                entry["audio_track"] = None
                entry["subtitle_track"] = None
                entry["audio_delay_ms"] = 0
                entry["subtitle_delay_ms"] = 0
                entry["aspect_ratio"] = "default"
                entry["crop_step"] = 0
            entry["media_key"] = media_key

        if cmd == "audio_track" and val is not None:
            try:
                entry["audio_track"] = int(val)
            except Exception:
                pass
        elif cmd == "subtitle_track" and val is not None:
            try:
                entry["subtitle_track"] = int(val)
            except Exception:
                pass
        elif cmd == "audiodelay" and val is not None:
            try:
                entry["audio_delay_ms"] = max(-10000, min(10000, int(round(float(val) * 1000))))
            except Exception:
                pass
        elif cmd == "subdelay" and val is not None:
            try:
                entry["subtitle_delay_ms"] = max(-10000, min(10000, int(round(float(val) * 1000))))
            except Exception:
                pass
        elif cmd == "aspectratio" and val is not None:
            raw_ar = str(val).strip()
            entry["aspect_ratio"] = "default" if raw_ar.lower() in ("", "default", "reset", "none", "0:0") else raw_ar
        elif cmd == "key" and val is not None:
            val_s = str(val).strip()
            if val_s == "subtitle-text-scale-normal":
                entry["sub_text_scale"] = 100
            elif val_s == "subtitle-text-scale-up":
                entry["sub_text_scale"] = min(500, int(entry["sub_text_scale"]) + 10)
            elif val_s == "subtitle-text-scale-down":
                entry["sub_text_scale"] = max(10, int(entry["sub_text_scale"]) - 10)
            elif val_s == "audiodelay-up":
                entry["audio_delay_ms"] = min(10000, int(entry["audio_delay_ms"]) + 50)
            elif val_s == "audiodelay-down":
                entry["audio_delay_ms"] = max(-10000, int(entry["audio_delay_ms"]) - 50)
            elif val_s == "subdelay-up":
                entry["subtitle_delay_ms"] = min(10000, int(entry["subtitle_delay_ms"]) + 50)
            elif val_s == "subdelay-down":
                entry["subtitle_delay_ms"] = max(-10000, int(entry["subtitle_delay_ms"]) - 50)
            elif val_s == "crop":
                entry["crop_step"] = (int(entry["crop_step"]) + 1) % len(_CROP_CYCLE_LABELS)
        elif cmd == "pl_empty":
            entry["media_key"] = None
            entry["audio_track"] = None
            entry["subtitle_track"] = None
            entry["audio_delay_ms"] = 0
            entry["subtitle_delay_ms"] = 0
            entry["aspect_ratio"] = "default"
            entry["crop_step"] = 0


def _execute_vlc_delay_ms(cmd_type, req_params, vlc_port, vlc_pass):
    """Apply absolute or relative audio/subtitle sync delay in milliseconds cleanly via VLC HTTP."""
    is_audio = cmd_type == "audiodelay_ms"
    vlc_cmd = "audiodelay" if is_audio else "subdelay"
    state_field = "audio_delay_ms" if is_audio else "subtitle_delay_ms"

    with _vlc_runtime_lock:
        entry = _get_vlc_runtime_entry(vlc_port)
        current_ms = int(entry[state_field])

    if "delta" in req_params:
        try:
            delta_ms = int(req_params["delta"])
        except Exception:
            delta_ms = 0
        target_ms = current_ms + delta_ms
    else:
        try:
            target_ms = int(req_params.get("val", 0))
        except Exception:
            target_ms = 0

    target_ms = max(-10000, min(10000, target_ms))
    target_sec_str = f"{target_ms / 1000.0:.3f}"
    data, code = _fetch_vlc_http(
        "status.json",
        params={"command": vlc_cmd, "val": target_sec_str},
        vlc_port=vlc_port,
        vlc_pass=vlc_pass,
    )
    if code < 400:
        with _vlc_runtime_lock:
            entry = _get_vlc_runtime_entry(vlc_port)
            entry[state_field] = target_ms
        if isinstance(data, dict):
            _apply_vlc_runtime_state(vlc_port, data)
            data[state_field] = target_ms
    return data, code


def _execute_vlc_subtitle_scale(target_percent, vlc_port, vlc_pass):
    try:
        target = max(10, min(500, int(target_percent)))
    except Exception:
        target = 100

    conn = http.client.HTTPConnection("127.0.0.1", int(vlc_port), timeout=3.5)

    def send_with_reconnect(params):
        nonlocal conn
        data_res, status_code = _fetch_vlc_http(
            "status.json",
            params=params,
            vlc_port=vlc_port,
            vlc_pass=vlc_pass,
            conn=conn,
        )
        if status_code == 502:
            try:
                conn.close()
            except Exception:
                pass
            conn = http.client.HTTPConnection("127.0.0.1", int(vlc_port), timeout=3.5)
            data_res, status_code = _fetch_vlc_http(
                "status.json",
                params=params,
                vlc_port=vlc_port,
                vlc_pass=vlc_pass,
                conn=conn,
            )
        return data_res, status_code

    try:
        # Reset cleanly to 100% first using a single persistent HTTPConnection
        data, code = send_with_reconnect({"command": "key", "val": "subtitle-text-scale-normal"})
        if code >= 400:
            return data, code

        steps = int(round((target - 100) / 10.0))
        if steps != 0:
            step_key = "subtitle-text-scale-up" if steps > 0 else "subtitle-text-scale-down"
            for _ in range(min(40, abs(steps))):
                time.sleep(0.02)
                data, code = send_with_reconnect({"command": "key", "val": step_key})
                if code >= 400:
                    break
    finally:
        if conn is not None:
            try:
                conn.close()
            except Exception:
                pass

    with _vlc_runtime_lock:
        entry = _get_vlc_runtime_entry(vlc_port)
        entry["sub_text_scale"] = target

    if isinstance(data, dict):
        _apply_vlc_runtime_state(vlc_port, data)
    return data, code


def _execute_vlc_aspect_ratio(raw_val, vlc_port, vlc_pass):
    """Apply aspect ratio cleanly; VLC requires empty val='' (not 'default') to reset aspect-ratio to Default."""
    val_str = str(raw_val or "").strip()
    is_default = val_str.lower() in ("", "default", "reset", "none", "0:0")
    wire_val = "" if is_default else val_str

    data, code = _fetch_vlc_http(
        "status.json",
        params={"command": "aspectratio", "val": wire_val},
        vlc_port=vlc_port,
        vlc_pass=vlc_pass,
    )
    if code < 400 and isinstance(data, dict):
        if is_default:
            reported = str(data.get("aspectratio") or "").strip().lower()
            if reported not in ("", "default", "0:0"):
                # Fallback for VLC builds where empty val= wasn't applied: cycle hotkey until default
                for _ in range(12):
                    time.sleep(0.025)
                    step_data, step_code = _fetch_vlc_http(
                        "status.json",
                        params={"command": "key", "val": "aspect-ratio"},
                        vlc_port=vlc_port,
                        vlc_pass=vlc_pass,
                    )
                    if step_code >= 400 or not isinstance(step_data, dict):
                        break
                    data, code = step_data, step_code
                    reported = str(data.get("aspectratio") or "").strip().lower()
                    if reported in ("", "default", "0:0"):
                        break
            with _vlc_runtime_lock:
                entry = _get_vlc_runtime_entry(vlc_port)
                entry["aspect_ratio"] = "default"
            _apply_vlc_runtime_state(vlc_port, data)
            data["aspect_ratio"] = "default"
        else:
            _record_vlc_command(vlc_port, {"command": "aspectratio", "val": val_str}, data=data)
            _apply_vlc_runtime_state(vlc_port, data)
    return data, code


def _execute_vlc_crop_reset(vlc_port, vlc_pass):
    """Step VLC's crop hotkey back to index 0 (Default) and synchronize tracked state."""
    total_steps = len(_CROP_CYCLE_LABELS)
    with _vlc_runtime_lock:
        entry = _get_vlc_runtime_entry(vlc_port)
        curr_step = int(entry.get("crop_step", 0)) % total_steps
        steps_needed = (total_steps - curr_step) % total_steps

    if steps_needed == 0:
        data, code = _fetch_vlc_http("status.json", vlc_port=vlc_port, vlc_pass=vlc_pass)
    else:
        data, code = {}, 200
        for idx in range(steps_needed):
            if idx > 0:
                time.sleep(0.025)
            data, code = _fetch_vlc_http(
                "status.json",
                params={"command": "key", "val": "crop"},
                vlc_port=vlc_port,
                vlc_pass=vlc_pass,
            )
            if code >= 400:
                break

    if code < 400:
        with _vlc_runtime_lock:
            entry = _get_vlc_runtime_entry(vlc_port)
            entry["crop_step"] = 0
        if isinstance(data, dict):
            _apply_vlc_runtime_state(vlc_port, data)
            data["crop_ratio"] = _CROP_CYCLE_LABELS[0]
    return data, code


from server.vlc_end_action import (  # noqa: E402, F401
    VALID_VLC_END_ACTIONS,
    VALID_VLC_END_MODES,
    _compute_repeat_loop_warning,
    _emit_vlc_end_action_update,
    _evaluate_vlc_end_action,
    _execute_vlc_end_power_action,
    _run_end_action_countdown,
    _vlc_end_action_lock,
    _vlc_end_action_state,
    _vlc_end_countdown_gen,
    arm_vlc_end_action,
    attach_vlc_end_action_metadata,
    cancel_vlc_end_action,
    get_vlc_end_action_state,
    is_vlc_end_action_armed_for_port,
)
from server.vlc_media import (  # noqa: E402, F401
    ALLOWED_STREAM_SCHEMES,
    MAX_RECENT_MEDIA_ITEMS,
    MEDIA_EXTENSIONS,
    _FOLDER_PICK_LOCK,
    _pick_folder_via_tk_subprocess,
    _resolve_safe_media_path,
    add_allowed_media_folder,
    browse_allowed_media,
    get_allowed_media_folders,
    get_recent_media,
    normalize_stream_url,
    open_media_or_stream,
    pick_media_folder_dialog,
    record_recent_media,
    remove_allowed_media_folder,
    remove_recent_media,
)


class VlcEventBroker:
    """Shared VLC poller per (port, password) so N SSE clients share 1 persistent socket to VLC."""

    def __init__(self):
        self._lock = threading.Lock()
        self._channels = {}

    def _ensure_channel_unlocked(self, vlc_port, vlc_pass):
        key = (int(vlc_port), str(vlc_pass or ""))
        ch = self._channels.get(key)
        if ch is None:
            ch = {
                "subscribers": [],
                "last_snapshot": None,
                "running": True,
                "wake_event": threading.Event(),
            }
            self._channels[key] = ch
            t = threading.Thread(target=self._poll_loop, args=(key, ch), daemon=True)
            ch["thread"] = t
            t.start()
        return key, ch

    def ensure_watching(self, vlc_port, vlc_pass=""):
        with self._lock:
            _, ch = self._ensure_channel_unlocked(vlc_port, vlc_pass)
            ch["wake_event"].set()

    def cleanup_unsubscribed_for_port(self, vlc_port):
        target_port = int(vlc_port)
        with self._lock:
            for (port, _), ch in list(self._channels.items()):
                if port == target_port:
                    if not ch["subscribers"] and not is_vlc_end_action_armed_for_port(port):
                        ch["running"] = False
                        self._channels.pop((port, _), None)
                    ch["wake_event"].set()

    def subscribe(self, vlc_port, vlc_pass):
        q = queue.Queue(maxsize=25)
        with self._lock:
            key, ch = self._ensure_channel_unlocked(vlc_port, vlc_pass)
            ch["subscribers"].append(q)
            last_snap = ch.get("last_snapshot")
        if last_snap is not None:
            try:
                q.put_nowait(last_snap)
            except Exception:
                pass
        return key, q

    def unsubscribe(self, key, q):
        with self._lock:
            ch = self._channels.get(key)
            if not ch:
                return
            if q in ch["subscribers"]:
                ch["subscribers"].remove(q)
            if not ch["subscribers"] and not is_vlc_end_action_armed_for_port(key[0]):
                ch["running"] = False
                ch["wake_event"].set()
                self._channels.pop(key, None)

    def notify_command(self, vlc_port, vlc_pass=""):
        target_port = int(vlc_port)
        with self._lock:
            for (port, _), ch in self._channels.items():
                if port == target_port:
                    ch["wake_event"].set()

    def wake_all_subscribers(self):
        with self._lock:
            subs = [sq for ch in self._channels.values() for sq in ch["subscribers"]]
        for sq in subs:
            try:
                sq.put_nowait(None)
            except Exception:
                pass

    def _broadcast(self, ch, json_str):
        with self._lock:
            ch["last_snapshot"] = json_str
            subs = list(ch["subscribers"])
        for sq in subs:
            try:
                sq.put_nowait(json_str)
            except queue.Full:
                try:
                    sq.get_nowait()
                    sq.put_nowait(json_str)
                except Exception:
                    pass
            except Exception:
                pass

    def _poll_loop(self, key, ch):
        vlc_port, vlc_pass = key
        last_state = None
        last_title = None
        last_length = None
        last_time = -1
        last_volume = -1
        last_audio = None
        last_sub = None
        last_sub_scale = None
        last_stream_sig = None
        last_instance_count = None
        last_instance_warning = None
        last_repeat = None
        last_loop = None
        last_av_tools_sig = None
        last_end_action_sig = None
        last_push_time = 0.0
        conn = None

        try:
            while not runtime_state.shutdown_event.is_set():
                with self._lock:
                    keep_alive = bool(ch["subscribers"]) or is_vlc_end_action_armed_for_port(vlc_port)
                    if not ch["running"] or not keep_alive:
                        ch["running"] = False
                        self._channels.pop(key, None)
                        break

                if conn is None:
                    conn = http.client.HTTPConnection("127.0.0.1", vlc_port, timeout=2.5)

                now = time.time()
                data, code = _fetch_vlc_http("status.json", vlc_port=vlc_port, vlc_pass=vlc_pass, conn=conn)
                if code == 502:
                    try:
                        conn.close()
                    except Exception:
                        pass
                    conn = None

                if code == 200 and isinstance(data, dict):
                    _apply_vlc_runtime_state(vlc_port, data)
                    attach_vlc_instance_metadata(data, vlc_port=vlc_port, http_reachable=True)
                    _evaluate_vlc_end_action(vlc_port, vlc_pass, data, code, dispatch_countdown=True)
                    attach_vlc_end_action_metadata(data)
                    curr_state = data.get("state")
                    curr_title = (
                        data.get("information", {}).get("category", {}).get("meta", {}).get("title")
                        or data.get("title")
                    )
                    curr_length = data.get("length", 0)
                    curr_time = data.get("time", 0)
                    curr_vol = data.get("volume", 0)
                    curr_audio = data.get("audio_track")
                    curr_sub = data.get("subtitle_track")
                    curr_sub_scale = data.get("sub_text_scale")
                    curr_stream_sig = _vlc_stream_signature(data)
                    curr_instance_count = data.get("vlc_instance_count", 0)
                    curr_instance_warning = data.get("vlc_instance_warning", "")
                    curr_repeat = bool(data.get("repeat", False))
                    curr_loop = bool(data.get("loop", False))
                    curr_av_tools_sig = (
                        data.get("audio_delay_ms"),
                        data.get("subtitle_delay_ms"),
                        data.get("aspect_ratio"),
                        data.get("crop_ratio"),
                    )
                    curr_end_action = data.get("end_action") or {}
                    curr_end_action_sig = (
                        curr_end_action.get("armed"),
                        curr_end_action.get("action"),
                        curr_end_action.get("mode"),
                        curr_end_action.get("countdown_remaining"),
                        curr_end_action.get("warning"),
                    )

                    elapsed = now - last_push_time if last_push_time > 0 else 0
                    expected_time = (last_time + int(elapsed)) if last_state == "playing" else last_time
                    time_jump = abs(curr_time - expected_time) >= 3 if last_time >= 0 else True

                    state_changed = curr_state != last_state
                    track_changed = curr_title != last_title or curr_length != last_length
                    vol_changed = curr_vol != last_volume
                    streams_changed = (
                        curr_audio != last_audio
                        or curr_sub != last_sub
                        or curr_sub_scale != last_sub_scale
                        or curr_stream_sig != last_stream_sig
                        or curr_av_tools_sig != last_av_tools_sig
                    )
                    instances_changed = (
                        curr_instance_count != last_instance_count
                        or curr_instance_warning != last_instance_warning
                    )
                    end_action_changed = (
                        curr_repeat != last_repeat
                        or curr_loop != last_loop
                        or curr_end_action_sig != last_end_action_sig
                    )
                    first_push = last_push_time == 0.0

                    if (
                        first_push
                        or state_changed
                        or track_changed
                        or vol_changed
                        or streams_changed
                        or instances_changed
                        or end_action_changed
                        or time_jump
                    ):
                        last_state = curr_state
                        last_title = curr_title
                        last_length = curr_length
                        last_time = curr_time
                        last_volume = curr_vol
                        last_audio = curr_audio
                        last_sub = curr_sub
                        last_sub_scale = curr_sub_scale
                        last_stream_sig = curr_stream_sig
                        last_av_tools_sig = curr_av_tools_sig
                        last_instance_count = curr_instance_count
                        last_instance_warning = curr_instance_warning
                        last_repeat = curr_repeat
                        last_loop = curr_loop
                        last_end_action_sig = curr_end_action_sig
                        last_push_time = now
                        self._broadcast(ch, json.dumps(data))
                else:
                    inst_info = get_vlc_instance_info(vlc_port=vlc_port, http_reachable=False)
                    curr_instance_count = inst_info["vlc_instance_count"]
                    curr_instance_warning = inst_info["vlc_instance_warning"]
                    curr_end_action = get_vlc_end_action_state()
                    curr_end_action_sig = (
                        curr_end_action.get("armed"),
                        curr_end_action.get("action"),
                        curr_end_action.get("mode"),
                        curr_end_action.get("countdown_remaining"),
                        curr_end_action.get("warning"),
                    )
                    if (
                        last_state != "offline"
                        or curr_instance_count != last_instance_count
                        or curr_instance_warning != last_instance_warning
                        or curr_end_action_sig != last_end_action_sig
                    ):
                        last_state = "offline"
                        last_time = -1
                        last_instance_count = curr_instance_count
                        last_instance_warning = curr_instance_warning
                        last_end_action_sig = curr_end_action_sig
                        last_push_time = now
                        err_msg = data.get("error", "VLC not reachable") if isinstance(data, dict) else "VLC not reachable"
                        err_dict = {
                            "state": "stopped",
                            "time": 0,
                            "length": 0,
                            "volume": 0,
                            "vlc_offline": True,
                            "vlc_installed": check_vlc_installed(),
                            "vlc_port": inst_info["vlc_port"],
                            "vlc_instance_count": curr_instance_count,
                            "end_action": curr_end_action,
                            "error": curr_instance_warning or err_msg,
                        }
                        if curr_instance_warning:
                            err_dict["vlc_instance_warning"] = curr_instance_warning
                        self._broadcast(ch, json.dumps(err_dict))

                ch["wake_event"].wait(timeout=0.5)
                ch["wake_event"].clear()
        finally:
            if conn is not None:
                try:
                    conn.close()
                except Exception:
                    pass


vlc_event_broker = VlcEventBroker()
