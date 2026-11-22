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

    SW_SHOW = 5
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
            else:
                user32.ShowWindow(hwnd, SW_SHOW)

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
            proc = subprocess.run(
                ["osascript", "-e", 'tell application "VLC" to activate'],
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
            ["xdotool", "search", "--onlyvisible", "--class", "vlc", "windowactivate"],
        ):
            try:
                proc = subprocess.run(
                    cmd,
                    stdin=subprocess.DEVNULL,
                    capture_output=True,
                    timeout=2.0,
                )
                if proc.returncode == 0:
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


# =============================================================================
# Allowlisted Media Folder Browser, Recent Media & Safe Stream Opener
# =============================================================================

MEDIA_EXTENSIONS = frozenset({
    ".mp4", ".mkv", ".avi", ".mov", ".webm", ".wmv", ".m4v", ".ts", ".flv", ".mpg", ".mpeg", ".3gp", ".ogv",
    ".mp3", ".flac", ".wav", ".aac", ".ogg", ".m4a", ".opus", ".wma", ".alac",
    ".m3u", ".m3u8", ".pls",
})
ALLOWED_STREAM_SCHEMES = frozenset({"http", "https", "rtsp", "rtsps", "rtp", "udp", "mms", "mmsh"})
MAX_RECENT_MEDIA_ITEMS = 4
_MEDIA_LIST_LOCK = threading.Lock()


def get_allowed_media_folders():
    st = load_settings()
    raw = st.get("vlc_media_folders") or []
    result = []
    seen = set()
    for item in raw:
        if not isinstance(item, str) or not item.strip():
            continue
        real_p = os.path.realpath(item.strip())
        norm_key = os.path.normcase(real_p)
        if norm_key not in seen and os.path.isdir(real_p):
            seen.add(norm_key)
            result.append(real_p)
    return result


def add_allowed_media_folder(raw_path):
    candidate = str(raw_path or "").strip().strip('"').strip("'")
    if not candidate:
        raise ValueError("Folder path cannot be empty.")
    real_p = os.path.realpath(candidate)
    if not os.path.isdir(real_p):
        raise ValueError(f"Directory does not exist on this PC: {candidate}")
    with _MEDIA_LIST_LOCK:
        st = load_settings()
        existing = list(st.get("vlc_media_folders") or [])
        norm_target = os.path.normcase(real_p)
        cleaned = []
        seen = set()
        for item in existing:
            if isinstance(item, str) and item.strip():
                rp = os.path.realpath(item.strip())
                nk = os.path.normcase(rp)
                if nk not in seen:
                    seen.add(nk)
                    cleaned.append(rp)
        if norm_target not in seen:
            cleaned.append(real_p)
        st["vlc_media_folders"] = cleaned
        save_settings(st)
    notify_web_subscribers("vlc_folders_changed", {"folders": cleaned})
    return cleaned


def remove_allowed_media_folder(raw_path):
    candidate = str(raw_path or "").strip()
    if not candidate:
        return get_allowed_media_folders()
    norm_target = os.path.normcase(os.path.realpath(candidate))
    with _MEDIA_LIST_LOCK:
        st = load_settings()
        existing = list(st.get("vlc_media_folders") or [])
        cleaned = []
        seen = set()
        for item in existing:
            if isinstance(item, str) and item.strip():
                rp = os.path.realpath(item.strip())
                nk = os.path.normcase(rp)
                if nk != norm_target and nk not in seen:
                    seen.add(nk)
                    cleaned.append(rp)
        st["vlc_media_folders"] = cleaned
        save_settings(st)
    notify_web_subscribers("vlc_folders_changed", {"folders": cleaned})
    return cleaned


_FOLDER_PICK_LOCK = threading.Lock()


def _pick_folder_via_tk_subprocess(timeout_seconds=90):
    """Run tkinter.filedialog.askdirectory in a separate process so Tk runs on its own main thread."""
    if getattr(sys, "frozen", False):
        cmd = [sys.executable, "--pick-folder"]
    else:
        tk_script = (
            "import sys, tkinter as tk; from tkinter import filedialog; "
            "r = tk.Tk(); r.withdraw(); "
            "\ntry:\n r.attributes('-topmost', True); r.lift(); r.focus_force()\nexcept Exception:\n pass\n"
            "p = filedialog.askdirectory(parent=r, title='Select a media folder for Lazy Assistant', mustexist=True); "
            "\ntry:\n r.destroy()\nexcept Exception:\n pass\n"
            "p = str(p or '').strip(); "
            "sys.stdout.buffer.write(p.encode('utf-8')) if p else None; "
            "sys.exit(0 if p else 1)"
        )
        cmd = [sys.executable, "-c", tk_script]

    run_kwargs = {
        "stdin": subprocess.DEVNULL,
        "capture_output": True,
        "text": True,
        "encoding": "utf-8",
        "errors": "replace",
        "timeout": timeout_seconds,
    }
    if os.name == "nt":
        run_kwargs["creationflags"] = getattr(subprocess, "CREATE_NO_WINDOW", 0)

    proc = subprocess.run(cmd, **run_kwargs)
    if proc.returncode == 0:
        return (proc.stdout or "").strip() or None
    if proc.returncode == 1:
        return None
    err_detail = (proc.stderr or "").strip() or f"exit code {proc.returncode}"
    raise RuntimeError(f"Tk folder dialog unavailable ({err_detail})")


def pick_media_folder_dialog():
    """Open a native OS folder selection dialog on the PC and return the chosen folder path, or None if cancelled."""
    if not _FOLDER_PICK_LOCK.acquire(blocking=False):
        raise ValueError("A folder selection dialog is already open on this PC. Check your taskbar or Alt+Tab.")

    try:
        if sys.platform.startswith("win") or os.name == "nt":
            ps_script = (
                "$ErrorActionPreference = 'Stop'; "
                "try { [Console]::OutputEncoding = [System.Text.Encoding]::UTF8 } catch {}; "
                "Add-Type -AssemblyName System.Windows.Forms; "
                "Add-Type -AssemblyName System.Drawing; "
                "[System.Windows.Forms.Application]::SetUnhandledExceptionMode([System.Windows.Forms.UnhandledExceptionMode]::ThrowException); "
                "[System.Windows.Forms.Application]::EnableVisualStyles(); "
                "$owner = New-Object System.Windows.Forms.Form; "
                "$owner.Text = 'Lazy Assistant - Select Folder'; "
                "$owner.Size = New-Object System.Drawing.Size(1, 1); "
                "$owner.StartPosition = 'CenterScreen'; "
                "$owner.FormBorderStyle = 'FixedToolWindow'; "
                "$owner.ShowInTaskbar = $true; "
                "$owner.TopMost = $true; "
                "$owner.Opacity = 0.01; "
                "$script:chosenPath = $null; "
                "$owner.Add_Shown({ "
                "$this.Activate(); "
                "$this.BringToFront(); "
                "$dlg = New-Object System.Windows.Forms.FolderBrowserDialog; "
                "$dlg.Description = 'Select a media folder for Lazy Assistant'; "
                "$dlg.ShowNewFolderButton = $false; "
                "try { "
                "if ($dlg.ShowDialog($this) -eq [System.Windows.Forms.DialogResult]::OK) { $script:chosenPath = $dlg.SelectedPath } "
                "} finally { $dlg.Dispose(); $this.Close() } "
                "}); "
                "[System.Windows.Forms.Application]::Run($owner); "
                "$owner.Dispose(); "
                "if ($script:chosenPath) { [System.Console]::Out.Write($script:chosenPath) }"
            )
            ps_exe = shutil.which("powershell") or shutil.which("pwsh")
            if not ps_exe:
                sys_root = os.environ.get("SystemRoot", r"C:\Windows")
                candidate_ps = os.path.join(sys_root, "System32", "WindowsPowerShell", "v1.0", "powershell.exe")
                ps_exe = candidate_ps if os.path.exists(candidate_ps) else "powershell"
            create_no_window = getattr(subprocess, "CREATE_NO_WINDOW", 0)
            ps_err = None
            try:
                proc = subprocess.run(
                    [ps_exe, "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-STA", "-Command", ps_script],
                    stdin=subprocess.DEVNULL,
                    capture_output=True,
                    text=True,
                    encoding="utf-8",
                    errors="replace",
                    timeout=90,
                    creationflags=create_no_window,
                )
                if proc.returncode == 0:
                    chosen = (proc.stdout or "").strip()
                    return chosen or None
                ps_err = (proc.stderr or "").strip() or f"exit code {proc.returncode}"
                logger.warning("[VLC] PowerShell folder picker exited %s: %s", proc.returncode, ps_err)
            except FileNotFoundError as exc:
                ps_err = str(exc)
            except subprocess.TimeoutExpired:
                logger.warning("[VLC] PowerShell folder picker timed out after 90s.")
                return None
            except Exception as exc:
                ps_err = str(exc)
                logger.warning("[VLC] PowerShell folder picker failed: %s", exc)

            # Safe subprocess tkinter fallback (never call tk.Tk() directly inside a Flask worker thread)
            try:
                return _pick_folder_via_tk_subprocess(timeout_seconds=90)
            except subprocess.TimeoutExpired:
                return None
            except Exception as tk_exc:
                raise RuntimeError(
                    f"Native folder selection dialog is unavailable (PowerShell: {ps_err}; Tk: {tk_exc})"
                ) from tk_exc

        if sys.platform == "darwin":
            try:
                proc = subprocess.run(
                    ["osascript", "-e", 'POSIX path of (choose folder with prompt "Select a media folder for Lazy Assistant")'],
                    stdin=subprocess.DEVNULL,
                    capture_output=True,
                    text=True,
                    encoding="utf-8",
                    errors="replace",
                    timeout=90,
                )
                if proc.returncode == 0:
                    chosen = (proc.stdout or "").strip().rstrip("/")
                    return chosen or None
                if "user canceled" in (proc.stderr or "").lower():
                    return None
            except FileNotFoundError:
                pass
            except subprocess.TimeoutExpired:
                return None
            except Exception:
                pass
            try:
                return _pick_folder_via_tk_subprocess(timeout_seconds=90)
            except subprocess.TimeoutExpired:
                return None
            except Exception as exc:
                raise RuntimeError(f"Native folder selection dialog is unavailable: {exc}") from exc

        for cmd in (
            ["zenity", "--file-selection", "--directory", "--title=Select a media folder for Lazy Assistant"],
            ["kdialog", "--getexistingdirectory", os.path.expanduser("~"), "--title", "Select a media folder for Lazy Assistant"],
        ):
            try:
                proc = subprocess.run(
                    cmd,
                    stdin=subprocess.DEVNULL,
                    capture_output=True,
                    text=True,
                    encoding="utf-8",
                    errors="replace",
                    timeout=90,
                )
                if proc.returncode == 0:
                    chosen = (proc.stdout or "").strip()
                    return chosen or None
                if proc.returncode == 1:
                    return None
            except FileNotFoundError:
                continue
            except subprocess.TimeoutExpired:
                return None
            except Exception:
                continue

        if not (os.environ.get("DISPLAY") or os.environ.get("WAYLAND_DISPLAY")):
            raise RuntimeError("Native folder selection dialog is unavailable in a headless session.")

        try:
            return _pick_folder_via_tk_subprocess(timeout_seconds=90)
        except subprocess.TimeoutExpired:
            return None
        except Exception as exc:
            raise RuntimeError(f"Native folder selection dialog is unavailable: {exc}") from exc
    finally:
        _FOLDER_PICK_LOCK.release()


def _resolve_safe_media_path(raw_path, allowed_folders=None):
    """Canonicalize path and guarantee it sits strictly within an allowlisted PC folder."""
    raw_str = str(raw_path or "").strip()
    if not raw_str or "\x00" in raw_str:
        raise PermissionError("Invalid media path.")
    folders = allowed_folders if allowed_folders is not None else get_allowed_media_folders()
    if not folders:
        raise PermissionError("No media folders have been allowlisted in the PC Dashboard yet.")
    real_target = os.path.realpath(raw_str)
    for root in folders:
        real_root = os.path.realpath(root)
        try:
            if os.path.commonpath([real_target, real_root]) == real_root:
                return real_target, real_root
        except ValueError:
            continue
    raise PermissionError("Access denied: path is outside allowlisted PC media folders.")


def get_recent_media():
    st = load_settings()
    allowed = get_allowed_media_folders()
    raw = st.get("vlc_recent_media") or []
    result = []
    for item in raw:
        if not isinstance(item, dict):
            continue
        target = str(item.get("target", "") or "").strip()
        mtype = str(item.get("media_type", "") or "").strip().lower()
        if not target or mtype not in ("file", "stream"):
            continue
        if mtype == "file":
            try:
                real_t, _ = _resolve_safe_media_path(target, allowed_folders=allowed)
                if not os.path.isfile(real_t):
                    continue
                target = real_t
            except PermissionError:
                continue
        result.append(
            {
                "target": target,
                "name": str(item.get("name") or os.path.basename(target) or target),
                "media_type": mtype,
                "played_at": float(item.get("played_at") or 0),
            }
        )
    return result[:MAX_RECENT_MEDIA_ITEMS]


def record_recent_media(target, name, media_type):
    clean_target = str(target or "").strip()
    clean_type = str(media_type or "").strip().lower()
    if not clean_target or clean_type not in ("file", "stream"):
        return
    clean_name = str(name or "").strip() or (os.path.basename(clean_target) if clean_type == "file" else clean_target)
    with _MEDIA_LIST_LOCK:
        st = load_settings()
        existing = [item for item in (st.get("vlc_recent_media") or []) if isinstance(item, dict)]
        filtered = [
            item
            for item in existing
            if not (item.get("target") == clean_target and item.get("media_type") == clean_type)
        ]
        filtered.insert(
            0,
            {
                "target": clean_target,
                "name": clean_name,
                "media_type": clean_type,
                "played_at": time.time(),
            },
        )
        st["vlc_recent_media"] = filtered[:MAX_RECENT_MEDIA_ITEMS]
        save_settings(st)


def remove_recent_media(target=None, media_type=None, clear_all=False):
    clean_target = str(target or "").strip()
    clean_type = str(media_type or "").strip().lower()
    norm_target = os.path.normcase(os.path.realpath(clean_target)) if (clean_target and clean_type == "file") else ""
    with _MEDIA_LIST_LOCK:
        st = load_settings()
        if clear_all:
            st["vlc_recent_media"] = []
        elif clean_target:
            existing = [item for item in (st.get("vlc_recent_media") or []) if isinstance(item, dict)]
            kept = []
            for item in existing:
                item_target = str(item.get("target") or "").strip()
                item_type = str(item.get("media_type") or "").strip().lower()
                type_matches = (not clean_type) or (item_type == clean_type)
                exact_match = item_target == clean_target
                file_match = bool(norm_target and item_type == "file" and os.path.normcase(os.path.realpath(item_target)) == norm_target)
                if type_matches and (exact_match or file_match):
                    continue
                kept.append(item)
            st["vlc_recent_media"] = kept[:MAX_RECENT_MEDIA_ITEMS]
        save_settings(st)
    return get_recent_media()


def normalize_stream_url(raw_url):
    url = str(raw_url or "").strip()
    if not url or any(c in url for c in ("\r", "\n", "\x00")):
        raise ValueError("Invalid stream URL.")
    parsed = urllib.parse.urlparse(url)
    scheme = (parsed.scheme or "").lower()
    if scheme not in ALLOWED_STREAM_SCHEMES or not parsed.netloc:
        raise ValueError("Only http(s), rtsp, rtp, udp, and mms stream URLs are allowed.")
    return url


def browse_allowed_media(folder_path=None):
    allowed = get_allowed_media_folders()
    recent = get_recent_media()
    vlc_installed = check_vlc_installed()
    folder_summaries = [{"name": os.path.basename(p) or p, "path": p} for p in allowed]

    if not folder_path or not str(folder_path).strip():
        return {
            "current_folder": None,
            "root_folder": None,
            "parent_folder": None,
            "folders": folder_summaries,
            "entries": [],
            "recent": recent,
            "vlc_installed": vlc_installed,
        }

    real_dir, matched_root = _resolve_safe_media_path(folder_path, allowed_folders=allowed)
    if not os.path.isdir(real_dir):
        raise FileNotFoundError(f"Folder not found: {real_dir}")

    if os.path.normcase(real_dir) == os.path.normcase(matched_root):
        parent_folder = None
    else:
        cand_parent = os.path.dirname(real_dir)
        try:
            _resolve_safe_media_path(cand_parent, allowed_folders=[matched_root])
            parent_folder = cand_parent
        except PermissionError:
            parent_folder = None

    dirs = []
    files = []
    with os.scandir(real_dir) as it:
        for entry in it:
            if entry.name.startswith("."):
                continue
            try:
                if entry.is_dir(follow_symlinks=False):
                    dirs.append(
                        {
                            "name": entry.name,
                            "path": os.path.realpath(entry.path),
                            "entry_type": "dir",
                            "size_bytes": 0,
                            "extension": "",
                        }
                    )
                elif entry.is_file(follow_symlinks=False):
                    _, ext = os.path.splitext(entry.name)
                    if ext.lower() in MEDIA_EXTENSIONS:
                        st_info = entry.stat(follow_symlinks=False)
                        files.append(
                            {
                                "name": entry.name,
                                "path": os.path.realpath(entry.path),
                                "entry_type": "file",
                                "size_bytes": int(st_info.st_size),
                                "extension": ext.lower().lstrip("."),
                            }
                        )
            except OSError:
                continue

    dirs.sort(key=lambda d: d["name"].lower())
    files.sort(key=lambda f: f["name"].lower())

    return {
        "current_folder": real_dir,
        "root_folder": matched_root,
        "parent_folder": parent_folder,
        "folders": folder_summaries,
        "entries": dirs + files,
        "recent": recent,
        "vlc_installed": vlc_installed,
    }


def open_media_or_stream(path=None, url=None, enqueue=False, vlc_port=None, vlc_pass=None):
    """Play or enqueue an allowlisted PC media file or safe stream URL in VLC (auto-launching VLC if needed)."""
    resolved_port, resolved_pass = _resolve_vlc_target(port=vlc_port, password=vlc_pass)
    raw_path = str(path or "").strip()
    raw_url = str(url or "").strip()

    if raw_path:
        real_file, _ = _resolve_safe_media_path(raw_path)
        if not os.path.isfile(real_file):
            raise FileNotFoundError(f"Media file not found: {real_file}")
        target_uri = pathlib.Path(real_file).as_uri()
        display_name = os.path.basename(real_file)
        media_type = "file"
        recent_key = real_file
    elif raw_url:
        normalized_url = normalize_stream_url(raw_url)
        target_uri = normalized_url
        parsed = urllib.parse.urlparse(normalized_url)
        display_name = parsed.netloc + (parsed.path if parsed.path and parsed.path != "/" else "")
        media_type = "stream"
        recent_key = normalized_url
    else:
        raise ValueError("Provide a file path or a stream URL.")

    launched_now = False
    if not check_vlc_http_running(resolved_port):
        launch_res = launch_vlc(
            vlc_port=resolved_port,
            vlc_pass=resolved_pass,
            target_uri=None if enqueue else target_uri,
            wait_timeout=4.5,
        )
        if not launch_res.get("launched"):
            return {"error": launch_res.get("error", "Could not launch VLC"), "vlc_installed": False}, 502
        launched_now = True

    if launched_now and not enqueue:
        # Target was passed on VLC CLI; fetch current status once HTTP is ready
        data, code = _fetch_vlc_http("status.json", vlc_port=resolved_port, vlc_pass=resolved_pass)
        if code >= 400:
            data = {"state": "playing", "title": display_name, "launched": True}
            code = 200
    else:
        cmd = "in_enqueue" if enqueue else "in_play"
        data, code = _fetch_vlc_http(
            "status.json",
            params={"command": cmd, "input": target_uri},
            vlc_port=resolved_port,
            vlc_pass=resolved_pass,
        )

    if code < 400:
        record_recent_media(recent_key, display_name, media_type)
        if isinstance(data, dict):
            _apply_vlc_runtime_state(resolved_port, data)
            attach_vlc_instance_metadata(data, vlc_port=resolved_port, http_reachable=True)
            attach_vlc_end_action_metadata(data)
            data["opened_name"] = display_name
            data["opened_type"] = media_type
        vlc_event_broker.notify_command(resolved_port, resolved_pass)
    elif isinstance(data, dict):
        attach_vlc_instance_metadata(data, vlc_port=resolved_port, http_reachable=False)
        attach_vlc_end_action_metadata(data)

    return data, code


def _vlc_stream_signature(data):
    category = data.get("information", {}).get("category", {}) if isinstance(data, dict) else {}
    if not isinstance(category, dict):
        return ()
    sig = []
    for k in sorted(category.keys()):
        if k.lower().startswith("stream"):
            v = category.get(k)
            if isinstance(v, dict):
                sig.append(
                    (
                        k,
                        tuple(sorted((str(sk), str(sv)) for sk, sv in v.items())),
                    )
                )
    return tuple(sig)


VALID_VLC_END_ACTIONS = ("sleep", "shutdown", "hibernate", "lock")
VALID_VLC_END_MODES = ("after_track", "after_playlist")

_vlc_end_action_lock = threading.RLock()
_vlc_end_countdown_gen = 0
_vlc_end_action_state = {
    "armed": False,
    "action": None,
    "mode": None,
    "grace_seconds": 30,
    "countdown_remaining": None,
    "warning": "",
    "armed_by": None,
    "vlc_port": None,
    "vlc_pass": "",
    "target_media_key": None,
    "saw_active_playback": False,
}


def _compute_repeat_loop_warning(mode, data):
    if not isinstance(data, dict):
        return ""
    is_repeat = bool(data.get("repeat", False))
    is_loop = bool(data.get("loop", False))
    if mode == "after_track" and is_repeat:
        return "Repeat One is enabled in VLC — the current track will loop instead of finishing."
    if mode == "after_playlist" and (is_repeat or is_loop):
        return "Repeat or Loop is enabled in VLC — playback will repeat instead of stopping."
    return ""


def get_vlc_end_action_state():
    with _vlc_end_action_lock:
        return {
            "armed": bool(_vlc_end_action_state["armed"]),
            "action": _vlc_end_action_state["action"],
            "mode": _vlc_end_action_state["mode"],
            "grace_seconds": int(_vlc_end_action_state["grace_seconds"]),
            "countdown_remaining": _vlc_end_action_state["countdown_remaining"],
            "warning": _vlc_end_action_state["warning"] or "",
            "armed_by": _vlc_end_action_state["armed_by"],
            "vlc_port": _vlc_end_action_state["vlc_port"],
        }


def is_vlc_end_action_armed_for_port(vlc_port):
    with _vlc_end_action_lock:
        if not _vlc_end_action_state["armed"]:
            return False
        armed_port = _vlc_end_action_state["vlc_port"]
        return armed_port is None or int(armed_port) == int(vlc_port)


def attach_vlc_end_action_metadata(payload):
    if not isinstance(payload, dict):
        return payload
    payload["repeat"] = bool(payload.get("repeat", False))
    payload["loop"] = bool(payload.get("loop", False))
    payload["end_action"] = get_vlc_end_action_state()
    return payload


def _emit_vlc_end_action_update(status_label, source_device_id=None, vlc_port=None):
    snapshot = get_vlc_end_action_state()
    payload = dict(snapshot)
    payload["status"] = status_label
    broadcast_system_event("vlc_end_action", payload, source_device_id=source_device_id)
    notify_web_subscribers("vlc_end_action", payload)
    target_port = vlc_port or snapshot.get("vlc_port")
    if target_port is not None:
        vlc_event_broker.notify_command(target_port)
    return snapshot


def _execute_vlc_end_power_action(action):
    from server.system_controls import _dispatch_power_action

    logger.info("[VLC End-Action] Playback finish timer expired; executing OS action '%s'.", action)
    try:
        return _dispatch_power_action(action, delay=0)
    except Exception as exc:
        logger.warning("[VLC End-Action] Failed to execute '%s': %s", action, exc)
        return None


def _run_end_action_countdown(gen, action, mode, grace_seconds, vlc_port, vlc_pass):
    from server.tray import notify_tray

    action_label = str(action).capitalize()
    notify_tray(
        "Lazy Assistant • Playback Finished",
        f"{action_label} in {grace_seconds}s. Open Tray or App to cancel.",
    )
    _emit_vlc_end_action_update("countdown", vlc_port=vlc_port)

    remaining = int(grace_seconds)
    while remaining > 0:
        time.sleep(1.0)
        with _vlc_end_action_lock:
            if not _vlc_end_action_state["armed"] or _vlc_end_countdown_gen != gen:
                return
            remaining -= 1
            if remaining > 0:
                _vlc_end_action_state["countdown_remaining"] = remaining
        if remaining > 0:
            _emit_vlc_end_action_update("countdown", vlc_port=vlc_port)

    with _vlc_end_action_lock:
        if not _vlc_end_action_state["armed"] or _vlc_end_countdown_gen != gen:
            return
        _vlc_end_action_state.update(
            {
                "armed": False,
                "action": None,
                "mode": None,
                "countdown_remaining": None,
                "warning": "",
                "armed_by": None,
                "target_media_key": None,
                "saw_active_playback": False,
            }
        )
    _emit_vlc_end_action_update("executing", vlc_port=vlc_port)
    _execute_vlc_end_power_action(action)


def arm_vlc_end_action(
    action,
    mode="after_playlist",
    vlc_port=None,
    vlc_pass=None,
    grace_seconds=30,
    armed_by=None,
    current_data=None,
    start_watcher=True,
):
    global _vlc_end_countdown_gen
    norm_action = str(action or "").strip().lower()
    if norm_action == "lock":
        norm_action = "lock"
    if norm_action not in VALID_VLC_END_ACTIONS:
        raise ValueError(f"Unsupported power action '{action}'. Choose sleep, shutdown, hibernate, or lock.")

    norm_mode = str(mode or "after_playlist").strip().lower()
    if norm_mode not in VALID_VLC_END_MODES:
        raise ValueError(f"Unsupported mode '{mode}'. Choose after_track or after_playlist.")

    try:
        clamped_grace = max(0, min(120, int(grace_seconds)))
    except Exception:
        clamped_grace = 30

    resolved_port, resolved_pass = _resolve_vlc_target(port=vlc_port, password=vlc_pass)
    if current_data is None:
        current_data, code = _fetch_vlc_http("status.json", vlc_port=resolved_port, vlc_pass=resolved_pass)
        if code != 200 or not isinstance(current_data, dict):
            raise RuntimeError(
                f"VLC is not reachable on HTTP port {resolved_port}. Start VLC first before arming an end-of-playback action."
            )

    curr_state = str(current_data.get("state", "stopped") or "stopped").strip().lower()
    if curr_state not in ("playing", "paused"):
        raise ValueError("Start playing or pause media in VLC before arming an end-of-playback action.")

    target_key = _vlc_media_key(current_data)
    warning = _compute_repeat_loop_warning(norm_mode, current_data)

    with _vlc_end_action_lock:
        _vlc_end_countdown_gen += 1
        _vlc_end_action_state.update(
            {
                "armed": True,
                "action": norm_action,
                "mode": norm_mode,
                "grace_seconds": clamped_grace,
                "countdown_remaining": None,
                "warning": warning,
                "armed_by": armed_by,
                "vlc_port": resolved_port,
                "vlc_pass": resolved_pass,
                "target_media_key": target_key,
                "saw_active_playback": True,
            }
        )

    if start_watcher:
        vlc_event_broker.ensure_watching(resolved_port, resolved_pass)
    snapshot = _emit_vlc_end_action_update("armed", source_device_id=armed_by, vlc_port=resolved_port)
    logger.info("[VLC End-Action] Armed %s (%s) on VLC port %s (grace=%ss)", norm_action, norm_mode, resolved_port, clamped_grace)
    return snapshot


def cancel_vlc_end_action(source_device_id=None):
    global _vlc_end_countdown_gen
    with _vlc_end_action_lock:
        prev_port = _vlc_end_action_state.get("vlc_port")
        was_armed = bool(_vlc_end_action_state["armed"])
        _vlc_end_countdown_gen += 1
        _vlc_end_action_state.update(
            {
                "armed": False,
                "action": None,
                "mode": None,
                "countdown_remaining": None,
                "warning": "",
                "armed_by": None,
                "target_media_key": None,
                "saw_active_playback": False,
            }
        )
    snapshot = _emit_vlc_end_action_update("cancelled", source_device_id=source_device_id, vlc_port=prev_port)
    if prev_port is not None:
        vlc_event_broker.cleanup_unsubscribed_for_port(prev_port)
    if was_armed:
        logger.info("[VLC End-Action] Cancelled by %s.", source_device_id or "user")
    return snapshot


def _evaluate_vlc_end_action(vlc_port, vlc_pass, data, code, dispatch_countdown=True):
    """Inspect latest VLC status snapshot and trigger end-of-playback action when conditions match."""
    global _vlc_end_countdown_gen
    if code != 200 or not isinstance(data, dict):
        return False

    pause_vlc_first = False
    trigger_action = None
    trigger_mode = None
    trigger_grace = 30
    trigger_gen = None

    with _vlc_end_action_lock:
        if not _vlc_end_action_state["armed"] or _vlc_end_action_state["countdown_remaining"] is not None:
            return False
        armed_port = _vlc_end_action_state.get("vlc_port")
        if armed_port is not None and int(armed_port) != int(vlc_port):
            return False

        curr_state = str(data.get("state", "stopped") or "stopped").strip().lower()
        curr_key = _vlc_media_key(data)
        mode = _vlc_end_action_state["mode"]
        target_key = _vlc_end_action_state["target_media_key"]
        _vlc_end_action_state["warning"] = _compute_repeat_loop_warning(mode, data)

        if curr_state in ("playing", "paused"):
            _vlc_end_action_state["saw_active_playback"] = True

        stopped_trigger = curr_state == "stopped" and bool(_vlc_end_action_state["saw_active_playback"])
        next_track_trigger = (
            mode == "after_track"
            and target_key is not None
            and curr_key != target_key
            and curr_key != ("", "", 0)
            and curr_state in ("playing", "paused")
        )

        if not stopped_trigger and not next_track_trigger:
            return False

        pause_vlc_first = next_track_trigger
        trigger_action = _vlc_end_action_state["action"]
        trigger_mode = mode
        trigger_grace = int(_vlc_end_action_state["grace_seconds"])
        _vlc_end_countdown_gen += 1
        trigger_gen = _vlc_end_countdown_gen

        if trigger_grace <= 0 and dispatch_countdown:
            _vlc_end_action_state.update(
                {
                    "armed": False,
                    "action": None,
                    "mode": None,
                    "countdown_remaining": None,
                    "warning": "",
                    "armed_by": None,
                    "target_media_key": None,
                    "saw_active_playback": False,
                }
            )
        else:
            _vlc_end_action_state["countdown_remaining"] = trigger_grace

    if pause_vlc_first:
        try:
            _fetch_vlc_http("status.json", params={"command": "pl_pause"}, vlc_port=vlc_port, vlc_pass=vlc_pass)
        except Exception:
            pass

    if dispatch_countdown:
        if trigger_grace <= 0:
            _emit_vlc_end_action_update("executing", vlc_port=vlc_port)
            _execute_vlc_end_power_action(trigger_action)
        else:
            threading.Thread(
                target=_run_end_action_countdown,
                args=(trigger_gen, trigger_action, trigger_mode, trigger_grace, vlc_port, vlc_pass),
                daemon=True,
            ).start()
    return True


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
