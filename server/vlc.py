# VLC Media Player local HTTP proxy, connection pooling, runtime track/scale state, and shared SSE polling broker.
import base64
import http.client
import json
import os
import queue
import re
import secrets
import shutil
import socket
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


def check_vlc_installed(force=False):
    with _VLC_INSTALLED_LOCK:
        now = time.monotonic()
        if not force and _VLC_INSTALLED_CACHE["value"] is not None and (now - _VLC_INSTALLED_CACHE["ts"]) < 15.0:
            return _VLC_INSTALLED_CACHE["value"]

        found = False
        if "windows" in OS_NAME:
            for p in (
                r"C:\Program Files\VideoLAN\VLC\vlc.exe",
                r"C:\Program Files (x86)\VideoLAN\VLC\vlc.exe",
            ):
                if os.path.exists(p):
                    found = True
                    break
            if not found and shutil.which("vlc"):
                found = True
        elif "darwin" in OS_NAME:
            found = os.path.exists("/Applications/VLC.app") or bool(shutil.which("vlc"))
        else:
            found = bool(shutil.which("vlc"))

        _VLC_INSTALLED_CACHE["value"] = found
        _VLC_INSTALLED_CACHE["ts"] = now
        return found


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
    """Attach vlc_instance_count, vlc_port, and any multi-instance warning to a JSON payload."""
    if not isinstance(payload, dict):
        return payload
    info = get_vlc_instance_info(vlc_port=vlc_port, http_reachable=http_reachable, force=force)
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
        elif cmd == "key" and val is not None:
            val_s = str(val).strip()
            if val_s == "subtitle-text-scale-normal":
                entry["sub_text_scale"] = 100
            elif val_s == "subtitle-text-scale-up":
                entry["sub_text_scale"] = min(500, int(entry["sub_text_scale"]) + 10)
            elif val_s == "subtitle-text-scale-down":
                entry["sub_text_scale"] = max(10, int(entry["sub_text_scale"]) - 10)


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
