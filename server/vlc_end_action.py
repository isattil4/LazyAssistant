# VLC end-of-playback power action scheduler (Sleep, Shutdown, Hibernate, Lock after track or playlist).
import threading

from server.config import (
    broadcast_system_event,
    logger,
    notify_web_subscribers,
    runtime_state,
)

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
    "countdown_event": None,
}


def wake_vlc_end_countdown():
    """Signal any active VLC end-action countdown thread to wake up and exit immediately."""
    with _vlc_end_action_lock:
        ev = _vlc_end_action_state.get("countdown_event")
    if ev is not None:
        ev.set()


def _reset_end_action_fields_unlocked():
    prev_ev = _vlc_end_action_state.get("countdown_event")
    if prev_ev is not None:
        prev_ev.set()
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
            "countdown_event": None,
        }
    )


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
    from server.vlc import vlc_event_broker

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
        return _dispatch_power_action(action, delay=0, cancel_vlc_end_action_flag=False)
    except Exception as exc:
        logger.warning("[VLC End-Action] Failed to execute '%s': %s", action, exc)
        return None


def _run_end_action_countdown(gen, action, mode, grace_seconds, vlc_port, vlc_pass, cancel_event=None):
    from server.tray import notify_tray

    wait_event = cancel_event
    if wait_event is None:
        with _vlc_end_action_lock:
            wait_event = _vlc_end_action_state.get("countdown_event") or threading.Event()

    action_label = str(action).capitalize()
    notify_tray(
        "Lazy Assistant • Playback Finished",
        f"{action_label} in {grace_seconds}s. Open Tray or App to cancel.",
    )
    _emit_vlc_end_action_update("countdown", vlc_port=vlc_port)

    remaining = int(grace_seconds)
    while remaining > 0:
        if wait_event.wait(timeout=1.0) or runtime_state.shutdown_event.is_set():
            return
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
        _reset_end_action_fields_unlocked()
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
    from server.vlc import _fetch_vlc_http, _resolve_vlc_target, _vlc_media_key, vlc_event_broker

    global _vlc_end_countdown_gen
    norm_action = str(action or "").strip().lower()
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

    from server.system_controls import _dispatch_power_action, get_scheduled_power_state

    if get_scheduled_power_state() is not None:
        _dispatch_power_action("cancel", source_device_id=armed_by, cancel_vlc_end_action_flag=False)

    with _vlc_end_action_lock:
        _vlc_end_countdown_gen += 1
        prev_ev = _vlc_end_action_state.get("countdown_event")
        if prev_ev is not None:
            prev_ev.set()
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
                "countdown_event": None,
            }
        )

    if start_watcher:
        vlc_event_broker.ensure_watching(resolved_port, resolved_pass)
    snapshot = _emit_vlc_end_action_update("armed", source_device_id=armed_by, vlc_port=resolved_port)
    logger.info("[VLC End-Action] Armed %s (%s) on VLC port %s (grace=%ss)", norm_action, norm_mode, resolved_port, clamped_grace)
    return snapshot


def cancel_vlc_end_action(source_device_id=None, quiet_if_idle=False):
    from server.vlc import vlc_event_broker

    global _vlc_end_countdown_gen
    with _vlc_end_action_lock:
        prev_port = _vlc_end_action_state.get("vlc_port")
        was_armed = bool(_vlc_end_action_state["armed"])
        if quiet_if_idle and not was_armed:
            return get_vlc_end_action_state()
        _vlc_end_countdown_gen += 1
        _reset_end_action_fields_unlocked()
    snapshot = _emit_vlc_end_action_update("cancelled", source_device_id=source_device_id, vlc_port=prev_port)
    if prev_port is not None:
        vlc_event_broker.cleanup_unsubscribed_for_port(prev_port)
    if was_armed:
        logger.info("[VLC End-Action] Cancelled by %s.", source_device_id or "user")
    return snapshot


def _evaluate_vlc_end_action(vlc_port, vlc_pass, data, code, dispatch_countdown=True):
    """Inspect latest VLC status snapshot and trigger end-of-playback action when conditions match."""
    from server.vlc import _fetch_vlc_http, _vlc_media_key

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
            cancel_event = None
            _reset_end_action_fields_unlocked()
        else:
            cancel_event = threading.Event()
            _vlc_end_action_state["countdown_remaining"] = trigger_grace
            _vlc_end_action_state["countdown_event"] = cancel_event

    if pause_vlc_first:
        try:
            _fetch_vlc_http("status.json", params={"command": "pl_pause"}, vlc_port=vlc_port, vlc_pass=vlc_pass)
        except Exception as exc:
            logger.debug("[VLC End-Action] Pause before countdown failed: %s", exc)

    if dispatch_countdown:
        if trigger_grace <= 0:
            _emit_vlc_end_action_update("executing", vlc_port=vlc_port)
            _execute_vlc_end_power_action(trigger_action)
        else:
            threading.Thread(
                target=_run_end_action_countdown,
                args=(trigger_gen, trigger_action, trigger_mode, trigger_grace, vlc_port, vlc_pass, cancel_event),
                daemon=True,
            ).start()
    return True
