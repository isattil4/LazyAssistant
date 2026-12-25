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
    load_settings,
    logger,
    notify_web_subscribers,
    runtime_state,
    save_settings,
)
from server.vlc_window import (  # noqa: F401
    _bring_vlc_window_to_front_windows_impl,
    _collect_vlc_pids,
    _count_vlc_processes_and_owner,
    _iter_vlc_processes,
    bring_vlc_window_to_front as _bring_vlc_window_to_front_impl,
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


def _bring_vlc_window_to_front_windows(preferred_pid=None):
    return _bring_vlc_window_to_front_windows_impl(preferred_pid=preferred_pid, collect_pids_fn=_collect_vlc_pids)


def bring_vlc_window_to_front(preferred_pid=None, wait_timeout=1.5):
    return _bring_vlc_window_to_front_impl(
        preferred_pid=preferred_pid,
        wait_timeout=wait_timeout,
        win_raise_fn=_bring_vlc_window_to_front_windows,
    )


def check_vlc_http_running(port=8080):
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
            s.settimeout(0.6)
            return s.connect_ex(("127.0.0.1", int(port))) == 0
    except Exception as exc:
        logger.debug("[VLC] Port %s HTTP probe failed: %s", port, exc)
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
            _VLC_INSTANCE_CACHE[port_num] = {"count": count, "owner_pid": owner_pid, "ts": now}

    if http_reachable is None:
        http_reachable = check_vlc_http_running(port_num)

    warning = ""
    if http_reachable and count > 1:
        pid_note = f" (PID {owner_pid})" if owner_pid is not None else ""
        warning = f"{count} VLC windows detected — remote controls only apply to the first window{pid_note} on port {port_num}."
    elif not http_reachable and count > 1:
        warning = (
            f"{count} VLC windows are open, but none is listening on HTTP port {port_num}. "
            f"The first window (which owned port {port_num}) was likely closed — close extra VLC windows and reopen VLC."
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


def is_vlc_process_running(vlc_port=None):
    port = int(vlc_port) if vlc_port is not None else runtime_state.get_vlc_config()[0]
    count, _ = _count_vlc_processes_and_owner(port)
    return count > 0


def focus_http_vlc_window(vlc_port=None):
    """Bring the primary HTTP-listening VLC window to the foreground."""
    port = int(vlc_port) if vlc_port is not None else runtime_state.get_vlc_config()[0]
    info = get_vlc_instance_info(vlc_port=port, force=True)
    owner_pid = info.get("http_owner_pid")
    focused = bring_vlc_window_to_front(preferred_pid=owner_pid, wait_timeout=1.0)
    return {
        "focused": bool(focused),
        "http_owner_pid": owner_pid,
        "vlc_port": info["vlc_port"],
        "vlc_instance_count": info["vlc_instance_count"],
        "vlc_http_reachable": info["vlc_http_reachable"],
    }


def close_extra_vlc_windows(vlc_port=None):
    """Safely terminate duplicate VLC processes while preserving the HTTP-listening owner PID."""
    port = int(vlc_port) if vlc_port is not None else runtime_state.get_vlc_config()[0]
    info = get_vlc_instance_info(vlc_port=port, force=True)
    owner_pid = info.get("http_owner_pid")
    if not info.get("vlc_http_reachable") or owner_pid is None:
        raise ValueError(
            f"Cannot safely identify the primary VLC window on HTTP port {port}. Close extra VLC windows manually and restart VLC."
        )

    closed_pids = []
    procs_to_wait = []
    for proc in _iter_vlc_processes():
        pid = getattr(proc, "pid", None)
        if pid is None or pid == owner_pid:
            continue
        try:
            proc.terminate()
            closed_pids.append(pid)
            procs_to_wait.append(proc)
        except Exception as exc:
            logger.debug("[VLC] Failed terminating extra VLC PID %s: %s", pid, exc)
            continue

    if procs_to_wait:
        try:
            import psutil  # type: ignore

            _gone, alive = psutil.wait_procs(procs_to_wait, timeout=1.5)
            for proc in alive:
                try:
                    proc.kill()
                except Exception as exc:
                    logger.debug("[VLC] Failed killing remaining VLC process: %s", exc)
        except Exception as exc:
            logger.debug("[VLC] psutil wait_procs cleanup error: %s", exc)

    invalidate_vlc_caches()
    updated = get_vlc_instance_info(vlc_port=port, force=True)
    try:
        from server.vlc import vlc_event_broker

        vlc_event_broker.notify_command(port)
    except Exception as exc:
        logger.debug("[VLC] Could not notify VLC broker after closing extras: %s", exc)
    notify_web_subscribers("vlc_changed", {"port": port, "closed_extra_pids": closed_pids})
    if closed_pids:
        logger.info("[VLC] Closed extra VLC process(es) %s; preserved HTTP owner PID %s.", closed_pids, owner_pid)
    return {
        "closed_pids": closed_pids,
        "kept_pid": owner_pid,
        "vlc_port": port,
        "vlc_instance_count": updated["vlc_instance_count"],
        "vlc_instance_warning": updated["vlc_instance_warning"],
    }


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
        except OSError as exc:
            logger.debug("[VLC] Could not read existing vlcrc (%s): %s", vlcrc_path, exc)
            lines = []

    has_extraintf = False
    has_password = False
    has_port = False
    has_one_instance = False
    has_one_instance_file = False
    new_lines = []
    current_section = ""
    core_header_idx = None
    has_any_section = False

    for line in lines:
        stripped = line.strip()
        sec_match = re.match(r"^\[([^\]]+)\]$", stripped)
        if sec_match:
            has_any_section = True
            current_section = sec_match.group(1).strip().lower()
            new_lines.append(line)
            if current_section == "core" and core_header_idx is None:
                core_header_idx = len(new_lines) - 1
            continue

        in_core_scope = current_section in ("", "core")
        if in_core_scope and re.match(r"^#?\s*extraintf\s*=", stripped, re.IGNORECASE):
            new_lines.append("extraintf=http\n")
            has_extraintf = True
        elif in_core_scope and re.match(r"^#?\s*http-password\s*=", stripped, re.IGNORECASE):
            new_lines.append(f"http-password={password}\n")
            has_password = True
        elif in_core_scope and re.match(r"^#?\s*http-port\s*=", stripped, re.IGNORECASE):
            new_lines.append(f"http-port={port}\n")
            has_port = True
        elif in_core_scope and one_instance and re.match(r"^#?\s*one-instance\s*=", stripped, re.IGNORECASE):
            new_lines.append("one-instance=1\n")
            has_one_instance = True
        elif in_core_scope and one_instance and re.match(r"^#?\s*one-instance-when-started-from-file\s*=", stripped, re.IGNORECASE):
            new_lines.append("one-instance-when-started-from-file=1\n")
            has_one_instance_file = True
        else:
            new_lines.append(line)

    missing_lines = []
    if not has_extraintf:
        missing_lines.append("extraintf=http\n")
    if not has_password:
        missing_lines.append(f"http-password={password}\n")
    if not has_port:
        missing_lines.append(f"http-port={port}\n")
    if one_instance and not has_one_instance:
        missing_lines.append("one-instance=1\n")
    if one_instance and not has_one_instance_file:
        missing_lines.append("one-instance-when-started-from-file=1\n")

    if missing_lines:
        comment = "# --- Added automatically by Lazy Assistant Universal Server ---\n"
        if core_header_idx is not None:
            insert_block = [comment] + missing_lines
            new_lines[core_header_idx + 1 : core_header_idx + 1] = insert_block
        else:
            new_lines.append(f"\n{comment}")
            if has_any_section:
                new_lines.append("[core]\n")
            new_lines.extend(missing_lines)

    with open(vlcrc_path, "w", encoding="utf-8") as f:
        f.writelines(new_lines)

    runtime_state.set_vlc_config(port, password)
    st = load_settings()
    st["vlc_password"] = password
    st["vlc_port"] = port
    st["vlc_skipped"] = False
    save_settings(st)

    return password, port, vlcrc_path, is_vlc_process_running(vlc_port=port)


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
        "--rate=1.0",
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
            si.wShowWindow = 3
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
