# VLC Media Player shared SSE polling broker and unified module facade for desktop, state, end-action, and media submodules.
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


from server.vlc_broker import (  # noqa: E402, F401
    VlcEventBroker,
    _poll_vlc_http_conn,
    vlc_event_broker,
)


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

