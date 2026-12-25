# Active VLC playback session state, stop/offline reset, and opened-path tracking.
import os
import threading
import time

import server.vlc_history_store as _store
from server.vlc_episodes import (
    _has_media_extension,
    _is_path_for_media,
)
from server.vlc_history_store import (
    _MIN_RESUME_TIME_SECONDS,
    _history_lock,
    _is_completed_position,
    _load_history_unlocked,
    _lookup_history_record_unlocked,
    _upsert_history_record_unlocked,
    flush_pending_watch_history,
)

_session_lock = threading.RLock()
_session_state_by_port = {}


def _get_session_unlocked(vlc_port):
    port_key = int(vlc_port)
    sess = _session_state_by_port.get(port_key)
    if sess is None:
        sess = {
            "media_key": None,
            "opened_path": None,
            "opened_name": None,
            "opened_ts": 0.0,
            "playlist_uri_path": None,
            "playlist_uri_checked_key": None,
            "playlist_uri_checked_ts": 0.0,
            "awaiting_resume_key": None,
            "dismissed_resume_key": None,
            "resume_candidate": None,
            "active_track_override": False,
            "last_seen_time": 0,
            "last_seen_length": 0,
            "last_seen_state": "stopped",
            "last_episode_next": None,
            "finished_next_episode": None,
            "finished_next_ts": 0.0,
        }
        _session_state_by_port[port_key] = sess
    return sess


def reset_active_playback_session_on_stop_or_offline(vlc_port, preserve_recent_open=False):
    """Flush unsaved progress and clear active media/resume suppression flags when VLC stops or goes offline."""
    flush_pending_watch_history()
    with _session_lock:
        sess = _get_session_unlocked(vlc_port)
        keep_open = bool(
            preserve_recent_open
            and (sess.get("opened_path") or sess.get("opened_name"))
            and (time.monotonic() - float(sess.get("opened_ts") or 0.0)) < 5.0
        )
        sess["media_key"] = None
        if not keep_open:
            sess["opened_path"] = None
            sess["opened_name"] = None
            sess["opened_ts"] = 0.0
            sess["playlist_uri_path"] = None
        sess["playlist_uri_checked_key"] = None
        sess["playlist_uri_checked_ts"] = 0.0
        sess["awaiting_resume_key"] = None
        sess["dismissed_resume_key"] = None
        sess["resume_candidate"] = None
        sess["active_track_override"] = False
        sess["last_seen_time"] = 0
        sess["last_seen_length"] = 0
        sess["last_seen_state"] = "stopped"
        sess["last_episode_next"] = None


def _commit_last_seen_progress_on_stop(prev_key, prev_time, prev_len, resolved_path, session_name=""):
    """Ensure the latest active timestamp before a Stop transition is persisted even if disk flush had not fired yet."""
    if (
        not prev_key
        or prev_time < _MIN_RESUME_TIME_SECONDS
        or _is_completed_position(prev_time, prev_len)
    ):
        return
    with _history_lock:
        entries = _load_history_unlocked()
        hint_name = session_name or prev_key.rsplit("::", 1)[0]
        valid_path = resolved_path if _is_path_for_media(resolved_path, hint_name) else None
        rec_key, existing = _lookup_history_record_unlocked(
            entries,
            hint_name,
            prev_len,
            resolved_path=valid_path,
        )
        active_key = rec_key or prev_key
        record = dict(existing) if isinstance(existing, dict) else {}
        existing_time = int(record.get("time_seconds") or 0)
        if existing_time > 0 and prev_time <= existing_time and not _store._history_dirty:
            return
        best_name = session_name if _has_media_extension(session_name) else (record.get("filename") or hint_name)
        record["filename"] = best_name
        record.setdefault("title", best_name)
        if prev_len > 0:
            record["length_seconds"] = prev_len
        if prev_time > existing_time or existing_time == 0:
            record["time_seconds"] = prev_time
        _upsert_history_record_unlocked(
            entries=entries,
            active_key=active_key,
            record=record,
            filename=best_name,
            title=record.get("title", ""),
            resolved_path=valid_path,
            flush_to_disk=True,
        )


def note_opened_media_path(vlc_port, file_path, display_name=""):
    """Remember recently opened allowlisted file path so resume & next-episode detection resolve immediately."""
    real_path = os.path.realpath(str(file_path or "").strip()) if file_path else None
    with _session_lock:
        sess = _get_session_unlocked(vlc_port)
        prev_key = sess.get("media_key")
        prev_time = int(sess.get("last_seen_time") or 0)
        prev_len = int(sess.get("last_seen_length") or 0)
        prev_state = sess.get("last_seen_state")
        old_path = sess.get("playlist_uri_path") or sess.get("opened_path")
        old_name = sess.get("opened_name") or (os.path.basename(old_path) if old_path else "")
        if (
            prev_key
            and prev_state in ("playing", "paused")
            and sess.get("awaiting_resume_key") != prev_key
            and prev_time >= _MIN_RESUME_TIME_SECONDS
        ):
            prev_hint = prev_key.rsplit("::", 1)[0]
            best_hint = old_name if _is_path_for_media(old_name, prev_hint) else prev_hint
            valid_old_path = old_path if _is_path_for_media(old_path, best_hint, prev_hint) else None
            _commit_last_seen_progress_on_stop(
                prev_key,
                prev_time,
                prev_len,
                valid_old_path,
                session_name=best_hint,
            )

        sess["opened_path"] = real_path
        sess["opened_name"] = display_name or (os.path.basename(real_path) if real_path else None)
        sess["opened_ts"] = time.monotonic()
        sess["playlist_uri_path"] = real_path
        sess["playlist_uri_checked_key"] = None
        sess["dismissed_resume_key"] = None
        sess["awaiting_resume_key"] = None
        sess["resume_candidate"] = None
        sess["active_track_override"] = False
        sess["finished_next_episode"] = None
        sess["finished_next_ts"] = 0.0
