# Specialized VLC HTTP command executors (delay, subtitle scale, aspect ratio, crop reset, repeat mode).
import threading

from server.vlc_state_parse import (
    _CROP_CYCLE_LABELS,
    _VALID_REPEAT_MODES,
    _clamp_delay_ms,
    _clamp_sub_scale,
    _normalize_aspect_ratio,
)

_SUB_SCALE_COALESCE_LOCK = threading.Lock()
_SUB_SCALE_ACTIVE = {}


def execute_vlc_delay_ms(
    cmd_type,
    req_params,
    vlc_port,
    vlc_pass,
    *,
    runtime_lock,
    get_entry_fn,
    fetch_fn,
    apply_state_fn,
):
    """Apply absolute or relative audio/subtitle sync delay in milliseconds cleanly via VLC HTTP."""
    is_audio = cmd_type == "audiodelay_ms"
    vlc_cmd = "audiodelay" if is_audio else "subdelay"
    state_field = "audio_delay_ms" if is_audio else "subtitle_delay_ms"

    with runtime_lock:
        current_ms = int(get_entry_fn(vlc_port)[state_field])

    if "delta" in req_params:
        try:
            delta_ms = int(req_params["delta"])
        except (TypeError, ValueError):
            delta_ms = 0
        target_ms = current_ms + delta_ms
    else:
        try:
            target_ms = int(req_params.get("val", 0))
        except (TypeError, ValueError):
            target_ms = 0

    target_ms = _clamp_delay_ms(target_ms)
    data, code = fetch_fn(
        "status.json",
        params={"command": vlc_cmd, "val": f"{target_ms / 1000.0:.3f}"},
        vlc_port=vlc_port,
        vlc_pass=vlc_pass,
    )
    if code < 400:
        with runtime_lock:
            get_entry_fn(vlc_port)[state_field] = target_ms
        if isinstance(data, dict):
            apply_state_fn(vlc_port, data)
            data[state_field] = target_ms
    return data, code


def execute_vlc_subtitle_scale(
    target_percent,
    vlc_port,
    vlc_pass,
    *,
    runtime_lock,
    get_entry_fn,
    with_conn_fn,
    apply_state_fn,
    sleep_fn,
):
    try:
        target = _clamp_sub_scale(target_percent)
    except (TypeError, ValueError):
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
        with runtime_lock:
            get_entry_fn(port_key)["sub_text_scale"] = target
        return apply_state_fn(port_key, {"sub_text_scale": target}), 200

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
            sleep_fn(0.02)
            data, code = send_req({"command": "key", "val": step_key})
            if code >= 400:
                break
            current_steps += step_delta
            steps_executed += 1
        return data, code

    try:
        data, code = with_conn_fn(port_key, vlc_pass, _run, pooled=False)
    finally:
        with _SUB_SCALE_COALESCE_LOCK:
            entry = _SUB_SCALE_ACTIVE.get(port_key)
            if entry is not None:
                final_target = int(entry["desired"])
                entry["active"] = False

    with runtime_lock:
        get_entry_fn(port_key)["sub_text_scale"] = final_target

    if isinstance(data, dict):
        apply_state_fn(port_key, data)
        data["sub_text_scale"] = final_target
    return data, code


def execute_vlc_aspect_ratio(
    raw_val,
    vlc_port,
    vlc_pass,
    *,
    runtime_lock,
    get_entry_fn,
    with_pooled_fn,
    record_command_fn,
    apply_state_fn,
    sleep_fn,
):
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
                    sleep_fn(0.025)
                    step_data, step_code = send_req({"command": "key", "val": "aspect-ratio"})
                    if step_code >= 400 or not isinstance(step_data, dict):
                        break
                    data, code = step_data, step_code
                    if str(data.get("aspectratio") or "").strip().lower() in ("", "default", "0:0"):
                        break
        return data, code

    data, code = with_pooled_fn(vlc_port, vlc_pass, _run)
    if code < 400 and isinstance(data, dict):
        if is_default:
            with runtime_lock:
                get_entry_fn(vlc_port)["aspect_ratio"] = "default"
            apply_state_fn(vlc_port, data)
            data["aspect_ratio"] = "default"
        else:
            record_command_fn(vlc_port, {"command": "aspectratio", "val": val_str}, data=data)
            apply_state_fn(vlc_port, data)
    return data, code


def execute_vlc_crop_reset(
    vlc_port,
    vlc_pass,
    *,
    runtime_lock,
    get_entry_fn,
    with_pooled_fn,
    apply_state_fn,
    sleep_fn,
):
    """Step VLC's crop hotkey back to index 0 (Default) and synchronize tracked state."""
    total_steps = len(_CROP_CYCLE_LABELS)
    with runtime_lock:
        curr_step = int(get_entry_fn(vlc_port).get("crop_step", 0)) % total_steps
        steps_needed = (total_steps - curr_step) % total_steps

    def _run(send_req):
        if steps_needed == 0:
            return send_req(None)
        res_data, res_code = {}, 200
        for idx in range(steps_needed):
            if idx > 0:
                sleep_fn(0.025)
            res_data, res_code = send_req({"command": "key", "val": "crop"})
            if res_code >= 400:
                break
        return res_data, res_code

    data, code = with_pooled_fn(vlc_port, vlc_pass, _run)

    if code < 400:
        with runtime_lock:
            get_entry_fn(vlc_port)["crop_step"] = 0
        if isinstance(data, dict):
            apply_state_fn(vlc_port, data)
            data["crop_ratio"] = _CROP_CYCLE_LABELS[0]
    return data, code


def execute_vlc_repeat_mode(
    raw_val,
    vlc_port,
    vlc_pass,
    *,
    with_pooled_fn,
    apply_state_fn,
    sleep_fn,
):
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
                sleep_fn(0.02)
            step_data, step_code = send_req({"command": toggle_cmd})
            if step_code >= 400:
                return step_data, step_code
            data, code = step_data, step_code
        return data, code

    data, code = with_pooled_fn(vlc_port, vlc_pass, _run)
    if code < 400 and isinstance(data, dict):
        apply_state_fn(vlc_port, data)
    return data, code
