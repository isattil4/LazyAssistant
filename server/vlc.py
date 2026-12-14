# VLC Media Player shared SSE polling broker and unified module facade for desktop, state, end-action, and media submodules.
import http.client
import json
import queue
import threading
import time

from server.config import runtime_state
from server.vlc_desktop import (  # noqa: F401
    _VLC_INSTALLED_CACHE,
    _VLC_INSTALLED_LOCK,
    _VLC_INSTANCE_CACHE,
    _VLC_INSTANCE_CACHE_TTL,
    _VLC_INSTANCE_LOCK,
    _bring_vlc_window_to_front_windows,
    _collect_vlc_pids,
    _count_vlc_processes_and_owner,
    _find_vlc_executable,
    attach_vlc_instance_metadata,
    autoconfig_vlc_lua_http,
    bring_vlc_window_to_front,
    check_vlc_http_running,
    check_vlc_installed,
    close_extra_vlc_windows,
    focus_http_vlc_window,
    get_vlc_instance_info,
    get_vlcrc_path,
    invalidate_vlc_caches,
    is_vlc_process_running,
    launch_vlc,
)
from server.vlc_end_action import (  # noqa: F401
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
from server.vlc_media import (  # noqa: F401
    ALLOWED_STREAM_SCHEMES,
    AUDIO_EXTENSIONS,
    BROWSEABLE_EXTENSIONS,
    MAX_RECENT_MEDIA_ITEMS,
    MEDIA_EXTENSIONS,
    PLAYLIST_EXTENSIONS,
    SUBTITLE_EXTENSIONS,
    VIDEO_EXTENSIONS,
    _FOLDER_PICK_LOCK,
    _find_current_playlist_uri,
    _pick_folder_via_tk_subprocess,
    _resolve_safe_media_path,
    add_allowed_media_folder,
    browse_allowed_media,
    classify_media_kind,
    enqueue_folder_media,
    get_allowed_media_folders,
    get_allowed_media_folders_status,
    get_recent_media,
    load_subtitle_file,
    normalize_stream_url,
    open_media_or_stream,
    pick_media_folder_dialog,
    record_recent_media,
    remove_allowed_media_folder,
    remove_recent_media,
)
from server.vlc_history import (  # noqa: F401
    _extract_media_identity,
    _history_key,
    _is_completed_position,
    attach_resume_and_next_metadata,
    clear_resume_entry,
    dismiss_resume_state,
    execute_vlc_resume,
    extract_episode_label,
    find_next_episode,
    flush_pending_watch_history,
    get_active_resume_state,
    get_next_episode_for_status,
    natural_sort_key,
    note_opened_media_path,
    record_watch_progress,
    reset_active_playback_session_on_stop_or_offline,
    reset_watch_history_caches_for_tests,
)
from server.vlc_state import (  # noqa: F401
    _CROP_CYCLE_LABELS,
    _VLC_CONN_POOLS,
    _VLC_POOL_LOCK,
    _VLC_POOL_MAX_PER_PORT,
    _apply_vlc_runtime_state,
    _borrow_vlc_conn,
    _clear_vlc_subtitle_override,
    _execute_vlc_aspect_ratio,
    _execute_vlc_crop_reset,
    _execute_vlc_delay_ms,
    _execute_vlc_repeat_mode,
    _execute_vlc_subtitle_scale,
    _extract_vlc_subtitle_streams,
    _fetch_vlc_binary,
    _fetch_vlc_http,
    _get_vlc_runtime_entry,
    _proxy_to_vlc,
    _record_vlc_command,
    _reset_vlc_media_fields_unlocked,
    _resolve_vlc_target,
    _return_vlc_conn,
    _set_tcp_nodelay,
    _vlc_media_key,
    _vlc_runtime_lock,
    _vlc_runtime_state,
    _vlc_stream_signature,
    _with_pooled_vlc_conn,
    _with_vlc_conn,
    arm_vlc_rate_reset,
    clear_vlc_rate_reset,
    ensure_vlc_normal_rate,
)


def finalize_vlc_status_payload(
    data,
    code,
    vlc_port,
    vlc_pass="",
    fetch_fn=None,
    record_params=None,
    rate_check=True,
    from_initial_command=False,
    force_flush_history=False,
    explicit_track_cmd=False,
    allow_playlist_lookup=True,
    attach_resume_and_next=True,
    skip_history=False,
    notify_sse=True,
):
    """Apply post-command VLC normalization, metadata attachment, watch-history tracking, and SSE wakeup."""
    ok = code < 400
    active_fetch = fetch_fn or _fetch_vlc_http
    if isinstance(data, dict):
        if ok:
            if not rate_check:
                clear_vlc_rate_reset(vlc_port)
            else:
                data = ensure_vlc_normal_rate(
                    vlc_port,
                    vlc_pass,
                    data,
                    fetch_fn=active_fetch,
                    from_initial_command=from_initial_command,
                )
            if record_params is not None:
                _record_vlc_command(vlc_port, record_params, data=data)
            _apply_vlc_runtime_state(vlc_port, data)
            if not skip_history:
                record_watch_progress(
                    vlc_port,
                    data,
                    force_flush=force_flush_history,
                    explicit_track_cmd=explicit_track_cmd,
                )
        attach_vlc_instance_metadata(data, vlc_port=vlc_port, http_reachable=ok)
        attach_vlc_end_action_metadata(data)
        if attach_resume_and_next:
            attach_resume_and_next_metadata(
                data,
                vlc_port=vlc_port,
                http_reachable=ok,
                vlc_pass=vlc_pass,
                fetch_fn=active_fetch,
                allow_playlist_lookup=allow_playlist_lookup,
            )
        if not ok and data.get("vlc_instance_warning"):
            data["error"] = data["vlc_instance_warning"]
    if ok and notify_sse:
        vlc_event_broker.notify_command(vlc_port, vlc_pass)
    return data, code


def _poll_vlc_http_conn(conn, vlc_port, vlc_pass, timeout=2.5):
    """Ensure a dedicated polling connection, fetch status.json, and drop on 502."""
    if conn is None:
        conn = http.client.HTTPConnection("127.0.0.1", int(vlc_port), timeout=timeout)
    data, code = _fetch_vlc_http("status.json", vlc_port=vlc_port, vlc_pass=vlc_pass, conn=conn)
    if code == 502:
        try:
            conn.close()
        except Exception:
            pass
        conn = None
    return conn, data, code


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

    def has_active_poller(self, vlc_port):
        target_port = int(vlc_port)
        with self._lock:
            return any(
                port == target_port and bool(ch.get("running"))
                for (port, _), ch in self._channels.items()
            )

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
        last_filename = None
        last_length = None
        last_time = -1
        last_volume = -1
        last_rate = None
        last_audio = None
        last_sub = None
        last_sub_scale = None
        last_stream_sig = None
        last_instance_count = None
        last_instance_warning = None
        last_random = None
        last_repeat = None
        last_loop = None
        last_artwork = None
        last_av_tools_sig = None
        last_end_action_sig = None
        last_resume_sig = None
        last_next_ep_sig = None
        last_push_time = 0.0
        cached_next_ep = None
        cached_next_ep_valid = False
        cached_next_ep_ts = 0.0
        cached_next_ep_finished = False
        conn = None

        try:
            while not runtime_state.shutdown_event.is_set():
                with self._lock:
                    keep_alive = bool(ch["subscribers"]) or is_vlc_end_action_armed_for_port(vlc_port)
                    if not ch["running"] or not keep_alive:
                        ch["running"] = False
                        self._channels.pop(key, None)
                        break

                now = time.time()
                conn, data, code = _poll_vlc_http_conn(conn, vlc_port, vlc_pass, timeout=2.5)

                if code == 200 and isinstance(data, dict):
                    data = ensure_vlc_normal_rate(
                        vlc_port,
                        vlc_pass,
                        data,
                        fetch_fn=_fetch_vlc_http,
                        conn=conn,
                    )
                    _apply_vlc_runtime_state(vlc_port, data)
                    attach_vlc_instance_metadata(data, vlc_port=vlc_port, http_reachable=True)
                    _evaluate_vlc_end_action(vlc_port, vlc_pass, data, code, dispatch_countdown=True)
                    attach_vlc_end_action_metadata(data)
                    curr_state = data.get("state")
                    meta_obj = data.get("information", {}).get("category", {}).get("meta", {})
                    if not isinstance(meta_obj, dict):
                        meta_obj = {}
                    curr_title = meta_obj.get("title") or data.get("title")
                    curr_filename = str(meta_obj.get("filename", "") or "")
                    curr_length = data.get("length", 0)
                    curr_time = data.get("time", 0)
                    curr_vol = data.get("volume", 0)
                    curr_rate = data.get("rate")
                    curr_audio = data.get("audio_track")
                    curr_sub = data.get("subtitle_track")
                    curr_sub_scale = data.get("sub_text_scale")
                    curr_stream_sig = _vlc_stream_signature(data)
                    curr_instance_count = data.get("vlc_instance_count", 0)
                    curr_instance_warning = data.get("vlc_instance_warning", "")
                    curr_random = bool(data.get("random", False))
                    curr_repeat = bool(data.get("repeat", False))
                    curr_loop = bool(data.get("loop", False))
                    curr_artwork = str(
                        data.get("information", {}).get("category", {}).get("meta", {}).get("artwork_url", "")
                        or data.get("artwork_url", "")
                        or ""
                    )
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
                    track_changed = (
                        curr_title != last_title
                        or curr_filename != last_filename
                        or curr_length != last_length
                        or curr_artwork != last_artwork
                    )
                    vol_changed = curr_vol != last_volume
                    rate_changed = curr_rate != last_rate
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
                        curr_random != last_random
                        or curr_repeat != last_repeat
                        or curr_loop != last_loop
                        or curr_end_action_sig != last_end_action_sig
                    )
                    first_push = last_push_time == 0.0

                    record_watch_progress(
                        vlc_port,
                        data,
                        force_flush=(state_changed or track_changed or streams_changed or time_jump),
                    )
                    curr_finished_flag = _is_completed_position(curr_time, curr_length) and curr_state != "playing"
                    next_ep_recheck_due = (
                        first_push
                        or state_changed
                        or track_changed
                        or not cached_next_ep_valid
                        or curr_finished_flag != cached_next_ep_finished
                        or (now - cached_next_ep_ts) >= 5.0
                    )
                    attach_resume_and_next_metadata(
                        data,
                        vlc_port=vlc_port,
                        http_reachable=True,
                        vlc_pass=vlc_pass,
                        fetch_fn=_fetch_vlc_http,
                        include_next_episode=next_ep_recheck_due,
                    )
                    if next_ep_recheck_due:
                        cached_next_ep = data.get("next_episode")
                        cached_next_ep_valid = True
                        cached_next_ep_ts = now
                        cached_next_ep_finished = curr_finished_flag
                    elif cached_next_ep is not None and "next_episode" not in data:
                        data["next_episode"] = dict(cached_next_ep)
                    curr_resume = data.get("resume_state") or {}
                    curr_resume_sig = (
                        curr_resume.get("filename"),
                        curr_resume.get("time_seconds"),
                        curr_resume.get("audio_track_id"),
                        curr_resume.get("subtitle_track_id"),
                    )
                    curr_next_ep = data.get("next_episode") or {}
                    curr_next_ep_sig = (
                        curr_next_ep.get("path"),
                        curr_next_ep.get("is_finished"),
                    )
                    history_changed = (
                        curr_resume_sig != last_resume_sig
                        or curr_next_ep_sig != last_next_ep_sig
                    )

                    if (
                        first_push
                        or state_changed
                        or track_changed
                        or vol_changed
                        or rate_changed
                        or streams_changed
                        or instances_changed
                        or end_action_changed
                        or history_changed
                        or time_jump
                    ):
                        last_state = curr_state
                        last_title = curr_title
                        last_filename = curr_filename
                        last_length = curr_length
                        last_time = curr_time
                        last_volume = curr_vol
                        last_rate = curr_rate
                        last_audio = curr_audio
                        last_sub = curr_sub
                        last_sub_scale = curr_sub_scale
                        last_stream_sig = curr_stream_sig
                        last_av_tools_sig = curr_av_tools_sig
                        last_instance_count = curr_instance_count
                        last_instance_warning = curr_instance_warning
                        last_random = curr_random
                        last_repeat = curr_repeat
                        last_loop = curr_loop
                        last_artwork = curr_artwork
                        last_end_action_sig = curr_end_action_sig
                        last_resume_sig = curr_resume_sig
                        last_next_ep_sig = curr_next_ep_sig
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
                    }
                    cached_next_ep = None
                    cached_next_ep_valid = False
                    cached_next_ep_ts = 0.0
                    cached_next_ep_finished = False
                    attach_resume_and_next_metadata(err_dict, vlc_port=vlc_port, http_reachable=False)
                    curr_next_ep = err_dict.get("next_episode") or {}
                    curr_next_ep_sig = (curr_next_ep.get("path"), curr_next_ep.get("is_finished"))
                    if (
                        last_state != "offline"
                        or curr_instance_count != last_instance_count
                        or curr_instance_warning != last_instance_warning
                        or curr_end_action_sig != last_end_action_sig
                        or curr_next_ep_sig != last_next_ep_sig
                    ):
                        last_state = "offline"
                        last_time = -1
                        last_rate = None
                        last_instance_count = curr_instance_count
                        last_instance_warning = curr_instance_warning
                        last_end_action_sig = curr_end_action_sig
                        last_resume_sig = ()
                        last_next_ep_sig = curr_next_ep_sig
                        last_push_time = now
                        err_msg = data.get("error", "VLC not reachable") if isinstance(data, dict) else "VLC not reachable"
                        err_dict["error"] = curr_instance_warning or err_msg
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


def poll_vlc_watch_history_once(
    vlc_port,
    vlc_pass="",
    conn=None,
    was_online=False,
    last_resolved_key=None,
):
    """Poll VLC HTTP once outside SSE to persist direct-PC watch history with minimal overhead."""
    if not check_vlc_http_running(vlc_port):
        if conn is not None:
            try:
                conn.close()
            except Exception:
                pass
            conn = None
        if was_online:
            reset_active_playback_session_on_stop_or_offline(vlc_port)
        return None, False, None

    conn, data, code = _poll_vlc_http_conn(conn, vlc_port, vlc_pass, timeout=2.0)

    if code == 200 and isinstance(data, dict):
        data = ensure_vlc_normal_rate(vlc_port, vlc_pass, data, fetch_fn=_fetch_vlc_http, conn=conn)
        _apply_vlc_runtime_state(vlc_port, data)
        filename, _, length_s, _, state, _, _ = _extract_media_identity(data)
        curr_key = _history_key(filename, length_s)
        if curr_key is not None and curr_key != last_resolved_key and state in ("playing", "paused"):
            # Resolve real playlist file path once per media item so MKV title-only items keep exact filenames
            get_next_episode_for_status(
                vlc_port,
                vlc_pass=vlc_pass,
                data=data,
                fetch_fn=_fetch_vlc_http,
                allow_playlist_lookup=True,
            )
            last_resolved_key = curr_key
        elif state == "stopped" and curr_key is None:
            last_resolved_key = None
        record_watch_progress(vlc_port, data)
        return conn, True, last_resolved_key

    if was_online:
        reset_active_playback_session_on_stop_or_offline(vlc_port)
    return conn, False, None


class VlcWatchHistoryMonitor:
    """Lightweight background monitor keeping watch history saved even when no mobile SSE client is connected."""

    def __init__(self):
        self._lock = threading.Lock()
        self._thread = None

    def start(self):
        with self._lock:
            if self._thread is not None and self._thread.is_alive():
                return
            t = threading.Thread(target=self._run, name="VlcWatchHistoryMonitor", daemon=True)
            self._thread = t
            t.start()

    def _run(self):
        from server.config import logger

        conn = None
        was_online = False
        last_resolved_key = None
        last_port = None
        last_err_ts = 0.0
        try:
            while not runtime_state.shutdown_event.is_set():
                try:
                    vlc_port, vlc_pass = runtime_state.get_vlc_config()
                    if last_port is not None and last_port != vlc_port and conn is not None:
                        try:
                            conn.close()
                        except Exception:
                            pass
                        conn = None
                        was_online = False
                        last_resolved_key = None
                    last_port = vlc_port

                    if vlc_event_broker.has_active_poller(vlc_port):
                        if conn is not None:
                            try:
                                conn.close()
                            except Exception:
                                pass
                            conn = None
                        was_online = False
                        last_resolved_key = None
                        wait_s = 3.0
                    else:
                        conn, was_online, last_resolved_key = poll_vlc_watch_history_once(
                            vlc_port,
                            vlc_pass=vlc_pass,
                            conn=conn,
                            was_online=was_online,
                            last_resolved_key=last_resolved_key,
                        )
                        wait_s = 2.0 if was_online else 3.0
                except Exception as exc:
                    now_ts = time.monotonic()
                    if (now_ts - last_err_ts) >= 60.0:
                        logger.warning("[VLC History Monitor] Poll error: %s", exc)
                        last_err_ts = now_ts
                    wait_s = 3.0
                runtime_state.shutdown_event.wait(wait_s)
        finally:
            try:
                flush_pending_watch_history()
            except Exception:
                pass
            if conn is not None:
                try:
                    conn.close()
                except Exception:
                    pass


vlc_watch_history_monitor = VlcWatchHistoryMonitor()

