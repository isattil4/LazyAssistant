# VLC HTTP runtime track/scale/delay/crop state tracking and specialized command executors.
import http.client
import threading
import time

from server.config import logger

from server.vlc_pool import (  # noqa: F401
    _VLC_CONN_POOLS,
    _VLC_POOL_LOCK,
    _VLC_POOL_MAX_PER_PORT,
    _borrow_vlc_conn,
    _build_vlc_headers,
    _build_vlc_query,
    _close_quiet,
    _execute_pooled_vlc_request,
    _fetch_vlc_binary,
    _fetch_vlc_http,
    _proxy_to_vlc,
    _resolve_active_fetch_vlc_http,
    _resolve_vlc_target,
    _return_vlc_conn,
    _send_on_conn,
    _set_tcp_nodelay,
)

from server.vlc_state_parse import (  # noqa: F401
    _CROP_CYCLE_LABELS,
    _STREAM_KEY_RE,
    _VALID_REPEAT_MODES,
    _clamp_delay_ms,
    _clamp_sub_scale,
    _extract_vlc_subtitle_streams,
    _is_non_normal_rate,
    _normalize_aspect_ratio,
    _parse_vlc_rate,
    _vlc_media_key,
    _vlc_stream_signature,
)

_vlc_runtime_lock = threading.Lock()
_vlc_runtime_state = {}


def _clear_vlc_subtitle_override(vlc_port):
    """Clear cached subtitle_track runtime override before loading a new external subtitle."""
    with _vlc_runtime_lock:
        _get_vlc_runtime_entry(vlc_port)["subtitle_track"] = None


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
            "pending_rate_reset_until": 0.0,
            "pending_rate_reset_prev_key": None,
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


def arm_vlc_rate_reset(vlc_port, prev_media_key=None, duration_s=4.0):
    """Arm a short post-selection guard ensuring newly opened/selected VLC media plays at 1.0x speed."""
    deadline = time.monotonic() + max(0.5, float(duration_s or 4.0))
    with _vlc_runtime_lock:
        entry = _get_vlc_runtime_entry(vlc_port)
        entry["pending_rate_reset_until"] = deadline
        entry["pending_rate_reset_prev_key"] = (
            prev_media_key if prev_media_key is not None else entry.get("media_key")
        )


def clear_vlc_rate_reset(vlc_port):
    with _vlc_runtime_lock:
        entry = _get_vlc_runtime_entry(vlc_port)
        entry["pending_rate_reset_until"] = 0.0
        entry["pending_rate_reset_prev_key"] = None


def ensure_vlc_normal_rate(
    vlc_port,
    vlc_pass,
    data,
    fetch_fn=None,
    conn=None,
    from_initial_command=False,
):
    """Reset VLC playback rate back to 1.0x if newly selected media inherited a non-1.0x rate (e.g. 0.67x)."""
    if not isinstance(data, dict):
        return data

    now = time.monotonic()
    with _vlc_runtime_lock:
        entry = _get_vlc_runtime_entry(vlc_port)
        until = float(entry.get("pending_rate_reset_until") or 0.0)
        if until <= 0.0 or now >= until:
            if until > 0.0:
                entry["pending_rate_reset_until"] = 0.0
                entry["pending_rate_reset_prev_key"] = None
            return data
        prev_media_key = entry.get("pending_rate_reset_prev_key")

    state = str(data.get("state", "") or "").strip().lower()
    if state not in ("playing", "paused"):
        return data

    rate = _parse_vlc_rate(data)
    if rate is None or rate <= 0.0:
        return data

    if abs(rate - 1.0) <= 0.01:
        if not from_initial_command:
            curr_key = _vlc_media_key(data)
            if prev_media_key is None or curr_key != prev_media_key:
                clear_vlc_rate_reset(vlc_port)
        return data

    active_fetch = fetch_fn or _resolve_active_fetch_vlc_http()
    req_kwargs = {
        "params": {"command": "rate", "val": "1"},
        "vlc_port": vlc_port,
        "vlc_pass": vlc_pass,
    }
    if conn is not None:
        try:
            reset_data, reset_code = active_fetch("status.json", **req_kwargs, conn=conn)
        except TypeError:
            reset_data, reset_code = active_fetch("status.json", **req_kwargs)
    else:
        reset_data, reset_code = active_fetch("status.json", **req_kwargs)

    if reset_code < 400 and isinstance(reset_data, dict):
        if "state" in reset_data or "information" in reset_data:
            merged = dict(reset_data)
            if _is_non_normal_rate(merged):
                merged["rate"] = 1
            return merged
        updated = dict(data)
        updated["rate"] = 1
        return updated
    return data


def _apply_vlc_runtime_state(vlc_port, data):
    if not isinstance(data, dict):
        return data
    media_key = _vlc_media_key(data)
    with _vlc_runtime_lock:
        entry = _get_vlc_runtime_entry(vlc_port)
        if entry["media_key"] is not None and entry["media_key"] != media_key:
            _reset_vlc_media_fields_unlocked(entry)
        entry["media_key"] = media_key

        for key in ("audio_track", "subtitle_track"):
            if key in data and data[key] is not None:
                try:
                    entry[key] = int(data[key])
                except (TypeError, ValueError) as exc:
                    logger.debug("[VLC State] Ignoring invalid %s=%r: %s", key, data[key], exc)
            elif entry[key] is not None:
                data[key] = entry[key]

        if "sub_text_scale" in data and data["sub_text_scale"] is not None:
            try:
                entry["sub_text_scale"] = _clamp_sub_scale(data["sub_text_scale"])
            except (TypeError, ValueError) as exc:
                logger.debug("[VLC State] Ignoring invalid sub_text_scale=%r: %s", data["sub_text_scale"], exc)
        else:
            data["sub_text_scale"] = entry["sub_text_scale"]

        for wire_key, state_key in (("audiodelay", "audio_delay_ms"), ("subtitledelay", "subtitle_delay_ms")):
            if wire_key in data and data[wire_key] is not None:
                try:
                    entry[state_key] = _clamp_delay_ms(round(float(data[wire_key]) * 1000))
                except (TypeError, ValueError) as exc:
                    logger.debug("[VLC State] Ignoring invalid %s=%r: %s", wire_key, data[wire_key], exc)
            data[state_key] = int(entry[state_key])

        if "aspectratio" in data:
            entry["aspect_ratio"] = _normalize_aspect_ratio(data.get("aspectratio"))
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

        if cmd in ("audio_track", "subtitle_track") and val is not None:
            try:
                entry[cmd] = int(val)
            except (TypeError, ValueError) as exc:
                logger.debug("[VLC State] Ignoring invalid command %s=%r: %s", cmd, val, exc)
        elif cmd in ("audiodelay", "subdelay") and val is not None:
            state_key = "audio_delay_ms" if cmd == "audiodelay" else "subtitle_delay_ms"
            try:
                entry[state_key] = _clamp_delay_ms(round(float(val) * 1000))
            except (TypeError, ValueError) as exc:
                logger.debug("[VLC State] Ignoring invalid delay %s=%r: %s", cmd, val, exc)
        elif cmd == "aspectratio" and val is not None:
            entry["aspect_ratio"] = _normalize_aspect_ratio(val)
        elif cmd == "key" and val is not None:
            val_s = str(val).strip()
            if val_s == "subtitle-text-scale-normal":
                entry["sub_text_scale"] = 100
            elif val_s == "subtitle-text-scale-up":
                entry["sub_text_scale"] = _clamp_sub_scale(int(entry["sub_text_scale"]) + 10)
            elif val_s == "subtitle-text-scale-down":
                entry["sub_text_scale"] = _clamp_sub_scale(int(entry["sub_text_scale"]) - 10)
            elif val_s == "audiodelay-up":
                entry["audio_delay_ms"] = _clamp_delay_ms(int(entry["audio_delay_ms"]) + 50)
            elif val_s == "audiodelay-down":
                entry["audio_delay_ms"] = _clamp_delay_ms(int(entry["audio_delay_ms"]) - 50)
            elif val_s == "subdelay-up":
                entry["subtitle_delay_ms"] = _clamp_delay_ms(int(entry["subtitle_delay_ms"]) + 50)
            elif val_s == "subdelay-down":
                entry["subtitle_delay_ms"] = _clamp_delay_ms(int(entry["subtitle_delay_ms"]) - 50)
            elif val_s == "crop":
                entry["crop_step"] = (int(entry["crop_step"]) + 1) % len(_CROP_CYCLE_LABELS)
        elif cmd == "rate":
            entry["pending_rate_reset_until"] = 0.0
            entry["pending_rate_reset_prev_key"] = None
        elif cmd == "pl_empty":
            _reset_vlc_media_fields_unlocked(entry, clear_media_key=True)
            entry["pending_rate_reset_until"] = 0.0
            entry["pending_rate_reset_prev_key"] = None


def _execute_vlc_delay_ms(cmd_type, req_params, vlc_port, vlc_pass):
    """Apply absolute or relative audio/subtitle sync delay in milliseconds cleanly via VLC HTTP."""
    is_audio = cmd_type == "audiodelay_ms"
    vlc_cmd = "audiodelay" if is_audio else "subdelay"
    state_field = "audio_delay_ms" if is_audio else "subtitle_delay_ms"

    with _vlc_runtime_lock:
        current_ms = int(_get_vlc_runtime_entry(vlc_port)[state_field])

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

    target_ms = _clamp_delay_ms(target_ms)
    data, code = _fetch_vlc_http(
        "status.json",
        params={"command": vlc_cmd, "val": f"{target_ms / 1000.0:.3f}"},
        vlc_port=vlc_port,
        vlc_pass=vlc_pass,
    )
    if code < 400:
        with _vlc_runtime_lock:
            _get_vlc_runtime_entry(vlc_port)[state_field] = target_ms
        if isinstance(data, dict):
            _apply_vlc_runtime_state(vlc_port, data)
            data[state_field] = target_ms
    return data, code


def _with_vlc_conn(vlc_port, vlc_pass, fn, pooled=True):
    """Run fn(send_req) over a single VLC HTTP connection (pooled or dedicated), recovering once on 502."""
    port_int = int(vlc_port)
    conn = _borrow_vlc_conn(port_int) if pooled else http.client.HTTPConnection("127.0.0.1", port_int, timeout=3.5)
    failed = False

    def send_with_reconnect(params=None):
        nonlocal conn
        data_res, status_code = _fetch_vlc_http(
            "status.json", params=params, vlc_port=port_int, vlc_pass=vlc_pass, conn=conn
        )
        if status_code == 502:
            _close_quiet(conn)
            conn = http.client.HTTPConnection("127.0.0.1", port_int, timeout=3.5)
            data_res, status_code = _fetch_vlc_http(
                "status.json", params=params, vlc_port=port_int, vlc_pass=vlc_pass, conn=conn
            )
        return data_res, status_code

    try:
        return fn(send_with_reconnect)
    except Exception:
        failed = True
        raise
    finally:
        if failed or not pooled:
            _close_quiet(conn)
        else:
            _return_vlc_conn(port_int, conn)


def _with_pooled_vlc_conn(vlc_port, vlc_pass, fn):
    """Borrow one pooled VLC HTTP connection across multiple sequential commands, recovering once on 502."""
    return _with_vlc_conn(vlc_port, vlc_pass, fn, pooled=True)


_SUB_SCALE_COALESCE_LOCK = threading.Lock()
_SUB_SCALE_ACTIVE = {}


def _execute_vlc_subtitle_scale(target_percent, vlc_port, vlc_pass):
    try:
        target = _clamp_sub_scale(target_percent)
    except Exception:
        target = 100

    port_key = int(vlc_port)
    with _SUB_SCALE_COALESCE_LOCK:
        st = _SUB_SCALE_ACTIVE.get(port_key)
        if st is None:
            st = {"active": True, "desired": target}
            _SUB_SCALE_ACTIVE[port_key] = st
            is_owner = True
        elif st["active"]:
            st["desired"] = target
            is_owner = False
        else:
            st["active"] = True
            st["desired"] = target
            is_owner = True

    if not is_owner:
        with _vlc_runtime_lock:
            _get_vlc_runtime_entry(port_key)["sub_text_scale"] = target
        return _apply_vlc_runtime_state(port_key, {"sub_text_scale": target}), 200

    final_target = target

    def _run(send_req):
        nonlocal final_target
        data, code = send_req({"command": "key", "val": "subtitle-text-scale-normal"})
        if code >= 400:
            return data, code

        current_steps = 0
        steps_executed = 0
        while steps_executed < 80:
            with _SUB_SCALE_COALESCE_LOCK:
                final_target = int(_SUB_SCALE_ACTIVE[port_key]["desired"])
            desired_steps = max(-40, min(40, int(round((final_target - 100) / 10.0))))
            if current_steps == desired_steps:
                break
            step_delta = 1 if desired_steps > current_steps else -1
            step_key = "subtitle-text-scale-up" if step_delta > 0 else "subtitle-text-scale-down"
            time.sleep(0.02)
            data, code = send_req({"command": "key", "val": step_key})
            if code >= 400:
                break
            current_steps += step_delta
            steps_executed += 1
        return data, code

    try:
        data, code = _with_vlc_conn(port_key, vlc_pass, _run, pooled=False)
    finally:
        with _SUB_SCALE_COALESCE_LOCK:
            entry = _SUB_SCALE_ACTIVE.get(port_key)
            if entry is not None:
                final_target = int(entry["desired"])
                entry["active"] = False

    with _vlc_runtime_lock:
        _get_vlc_runtime_entry(port_key)["sub_text_scale"] = final_target

    if isinstance(data, dict):
        _apply_vlc_runtime_state(port_key, data)
        data["sub_text_scale"] = final_target
    return data, code


def _execute_vlc_aspect_ratio(raw_val, vlc_port, vlc_pass):
    """Apply aspect ratio cleanly; VLC requires empty val='' (not 'default') to reset aspect-ratio to Default."""
    val_str = str(raw_val or "").strip()
    is_default = _normalize_aspect_ratio(val_str) == "default"
    wire_val = "" if is_default else val_str

    def _run(send_req):
        data, code = send_req({"command": "aspectratio", "val": wire_val})
        if code < 400 and isinstance(data, dict) and is_default:
            reported = str(data.get("aspectratio") or "").strip().lower()
            if reported not in ("", "default", "0:0"):
                for _ in range(12):
                    time.sleep(0.025)
                    step_data, step_code = send_req({"command": "key", "val": "aspect-ratio"})
                    if step_code >= 400 or not isinstance(step_data, dict):
                        break
                    data, code = step_data, step_code
                    if str(data.get("aspectratio") or "").strip().lower() in ("", "default", "0:0"):
                        break
        return data, code

    data, code = _with_pooled_vlc_conn(vlc_port, vlc_pass, _run)
    if code < 400 and isinstance(data, dict):
        if is_default:
            with _vlc_runtime_lock:
                _get_vlc_runtime_entry(vlc_port)["aspect_ratio"] = "default"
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
        curr_step = int(_get_vlc_runtime_entry(vlc_port).get("crop_step", 0)) % total_steps
        steps_needed = (total_steps - curr_step) % total_steps

    def _run(send_req):
        if steps_needed == 0:
            return send_req(None)
        res_data, res_code = {}, 200
        for idx in range(steps_needed):
            if idx > 0:
                time.sleep(0.025)
            res_data, res_code = send_req({"command": "key", "val": "crop"})
            if res_code >= 400:
                break
        return res_data, res_code

    data, code = _with_pooled_vlc_conn(vlc_port, vlc_pass, _run)

    if code < 400:
        with _vlc_runtime_lock:
            _get_vlc_runtime_entry(vlc_port)["crop_step"] = 0
        if isinstance(data, dict):
            _apply_vlc_runtime_state(vlc_port, data)
            data["crop_ratio"] = _CROP_CYCLE_LABELS[0]
    return data, code


def _execute_vlc_repeat_mode(raw_val, vlc_port, vlc_pass):
    """Atomically set VLC repeat mode ('off', 'queue', 'one') over a single pooled VLC connection."""
    mode = str(raw_val or "").strip().lower()
    if mode not in _VALID_REPEAT_MODES:
        return {"error": f"Unsupported VLC repeat_mode: {raw_val or '(empty)'}"}, 400

    want_loop = mode == "queue"
    want_repeat = mode == "one"

    def _run(send_req):
        data, code = send_req(None)
        if code >= 400 or not isinstance(data, dict):
            return data, code

        curr_loop = bool(data.get("loop", False))
        curr_repeat = bool(data.get("repeat", False))
        cmds = []
        if curr_loop != want_loop:
            cmds.append("pl_loop")
        if curr_repeat != want_repeat:
            cmds.append("pl_repeat")

        for idx, toggle_cmd in enumerate(cmds):
            if idx > 0:
                time.sleep(0.02)
            step_data, step_code = send_req({"command": toggle_cmd})
            if step_code >= 400:
                return step_data, step_code
            data, code = step_data, step_code
        return data, code

    data, code = _with_pooled_vlc_conn(vlc_port, vlc_pass, _run)
    if code < 400 and isinstance(data, dict):
        _apply_vlc_runtime_state(vlc_port, data)
    return data, code

