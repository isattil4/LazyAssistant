# VLC HTTP connection pooling, target resolution, runtime track/scale/delay/crop state, and specialized command executors.
import base64
import http.client
import json
import queue
import socket
import threading
import time
import urllib.parse

from flask import has_request_context, request

from server.config import runtime_state

_VLC_POOL_LOCK = threading.Lock()
_VLC_CONN_POOLS = {}
_VLC_POOL_MAX_PER_PORT = 4

_vlc_runtime_lock = threading.Lock()
_vlc_runtime_state = {}
_CROP_CYCLE_LABELS = ("Default", "16:10", "16:9", "4:3", "1.85:1", "2.21:1", "2.35:1", "2.39:1", "5:3", "1:1", "5:4")


def _resolve_vlc_target(params=None, port=None, password=None, allow_request_overrides=False):
    default_port, default_pass = runtime_state.get_vlc_config()

    if port is not None:
        raw_port = port
    elif allow_request_overrides:
        req_headers = request.headers if has_request_context() else {}
        raw_port = (
            req_headers.get("X-VLC-Port")
            or (params.get("vlc_port") if params else None)
            or default_port
        )
    else:
        raw_port = default_port

    try:
        vlc_port = max(1, min(65535, int(raw_port)))
    except Exception:
        vlc_port = default_port or 8080

    if password is not None:
        vlc_pass = str(password)
    elif allow_request_overrides:
        req_headers = request.headers if has_request_context() else {}
        hdr_pass = req_headers.get("X-VLC-Password")
        param_pass = params.get("vlc_password") if params else None
        vlc_pass = hdr_pass if hdr_pass is not None else (param_pass if param_pass is not None else default_pass)
    else:
        vlc_pass = default_pass

    return vlc_port, str(vlc_pass or "")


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


def _fetch_vlc_binary(subpath="art", params=None, vlc_port=8080, vlc_pass="", max_bytes=5 * 1024 * 1024):
    query = ""
    if params:
        filtered = {k: v for k, v in params.items() if k not in ("vlc_port", "vlc_password")}
        if filtered:
            query = "?" + urllib.parse.urlencode(filtered)

    headers = {"Connection": "keep-alive"}
    if vlc_pass:
        auth_bytes = f":{vlc_pass}".encode("utf-8")
        headers["Authorization"] = f"Basic {base64.b64encode(auth_bytes).decode('ascii')}"

    path = f"/{str(subpath).lstrip('/')}{query}"
    last_err = None
    for attempt in range(2):
        pooled_conn = _borrow_vlc_conn(vlc_port)
        try:
            if getattr(pooled_conn, "sock", None) is None:
                pooled_conn.connect()
                _set_tcp_nodelay(pooled_conn)
            pooled_conn.request("GET", path, headers=headers)
            _set_tcp_nodelay(pooled_conn)
            resp = pooled_conn.getresponse()
            status = resp.status
            content_type = resp.getheader("Content-Type") or "image/jpeg"
            raw_bytes = resp.read(max_bytes + 1)
            will_close = bool(getattr(resp, "will_close", True))
            if will_close:
                try:
                    pooled_conn.close()
                except Exception:
                    pass
            else:
                _return_vlc_conn(vlc_port, pooled_conn)

            if status >= 400:
                return None, f"VLC HTTP {status}", status
            if len(raw_bytes) > max_bytes:
                return None, "Artwork exceeds size limit", 413
            if not raw_bytes:
                return None, "Empty artwork response", 404
            return raw_bytes, content_type, status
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
    return None, f"Cannot reach VLC at 127.0.0.1:{vlc_port} ({last_err})", 502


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


def _reset_vlc_media_fields_unlocked(entry, clear_media_key=False):
    if clear_media_key:
        entry["media_key"] = None
    entry["audio_track"] = None
    entry["subtitle_track"] = None
    entry["audio_delay_ms"] = 0
    entry["subtitle_delay_ms"] = 0
    entry["aspect_ratio"] = "default"
    entry["crop_step"] = 0


def _apply_vlc_runtime_state(vlc_port, data):
    if not isinstance(data, dict):
        return data
    media_key = _vlc_media_key(data)
    with _vlc_runtime_lock:
        entry = _get_vlc_runtime_entry(vlc_port)
        if entry["media_key"] is not None and entry["media_key"] != media_key:
            _reset_vlc_media_fields_unlocked(entry)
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
                _reset_vlc_media_fields_unlocked(entry)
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
            _reset_vlc_media_fields_unlocked(entry, clear_media_key=True)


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
