# Active VLC playback session state machine, resume prompt coordination, and resume command execution.
import copy
import os
import re
import threading
import time

import server.vlc_history_store as _store
from server.vlc_episodes import (  # noqa: F401
    PLAYABLE_EPISODE_EXTENSIONS,
    _IGNORED_MEDIA_NAMES,
    _clean_stem_for_comparison,
    _episodes_compatible,
    _has_media_extension,
    _is_path_for_media,
    _looks_related_episode,
    _names_refer_to_same_media,
    _norm_path_key,
    _normalize_reported_filename,
    _parse_episode_info,
    _uri_to_local_path,
    extract_episode_label,
    find_next_episode,
    natural_sort_key,
)
from server.vlc_history_store import (  # noqa: F401
    MAX_WATCH_HISTORY_FILE_BYTES,
    MAX_WATCH_HISTORY_ITEMS,
    _DISK_FLUSH_INTERVAL_SECONDS,
    _HISTORY_PRUNE_HEADROOM_BYTES,
    _MIN_RESUME_TIME_SECONDS,
    _MIN_TRACKED_DURATION_SECONDS,
    _atomic_write_json,
    _build_history_lookup_index,
    _history_file_path,
    _history_key,
    _history_lock,
    _is_active_resume_record,
    _is_completed_position,
    _load_history_unlocked,
    _lookup_history_record_unlocked,
    _match_history_for_browse_item,
    _pick_preferred_record,
    _prune_entries_to_size_limit,
    _save_history_unlocked,
    _upsert_history_record_unlocked,
    flush_pending_watch_history,
    reset_history_store_caches_for_tests,
)

_NEAR_START_WINDOW_SECONDS = 45
_RESUME_OFFER_MAX_TIME_SECONDS = 90
_MIN_RESUME_DELTA_SECONDS = 15
_STREAM_KEY_RE = re.compile(r"^stream\s*(\d+)$", re.IGNORECASE)

_session_lock = threading.RLock()
_session_state_by_port = {}


def _near_start_limit(length_s):
    try:
        length_int = int(length_s or 0)
    except Exception:
        length_int = 0
    if length_int <= 0:
        return _NEAR_START_WINDOW_SECONDS
    return max(15, min(_NEAR_START_WINDOW_SECONDS, int(length_int * 0.25)))


def _extract_meta_dict(data):
    if not isinstance(data, dict):
        return {}
    info = data.get("information")
    if not isinstance(info, dict):
        return {}
    cat = info.get("category")
    if not isinstance(cat, dict):
        return {}
    meta = cat.get("meta")
    return meta if isinstance(meta, dict) else {}


def _has_explicit_meta_filename(data):
    meta = _extract_meta_dict(data)
    if not meta:
        return False
    cleaned = _normalize_reported_filename(meta.get("filename", ""))
    return bool(cleaned and cleaned.lower() not in _IGNORED_MEDIA_NAMES)


def _extract_stream_track_ids(data):
    """Extract selected Audio and Subtitle stream IDs from VLC category Stream entries when omitted at top-level."""
    if not isinstance(data, dict):
        return None, None
    info = data.get("information")
    categories = info.get("category") if isinstance(info, dict) else None
    if not isinstance(categories, dict):
        return None, None

    audio_id = None
    sub_id = None
    for cat_key, cat_val in categories.items():
        if not isinstance(cat_val, dict):
            continue
        m = _STREAM_KEY_RE.match(str(cat_key).strip())
        if not m:
            continue
        stream_num = int(m.group(1))
        stream_type = str(cat_val.get("Type", "") or "").strip().lower()
        if stream_type not in ("audio", "subtitle"):
            continue
        selected_raw = str(cat_val.get("selected", cat_val.get("active", "")) or "").strip().lower()
        if selected_raw not in ("true", "yes", "1", "active", "selected"):
            continue
        raw_id = cat_val.get("id", cat_val.get("track_id", cat_val.get("es_id")))
        try:
            track_id = int(raw_id) if raw_id is not None and str(raw_id).strip() != "" else stream_num
        except Exception:
            track_id = stream_num
        if stream_type == "audio" and audio_id is None:
            audio_id = track_id
        elif stream_type == "subtitle" and sub_id is None:
            sub_id = track_id
    return audio_id, sub_id


def _extract_media_identity(data):
    if not isinstance(data, dict):
        return "", "", 0, 0, "stopped", None, None
    meta = _extract_meta_dict(data)
    raw_filename = str(meta.get("filename", "") or "").strip()
    filename = _normalize_reported_filename(raw_filename)
    if filename.lower() in _IGNORED_MEDIA_NAMES:
        filename = ""
    title = str(meta.get("title", "") or data.get("title", "") or "").strip()
    if not filename and title and title.lower() not in _IGNORED_MEDIA_NAMES:
        filename = title
    try:
        length_s = max(0, int(float(data.get("length", 0) or 0)))
    except Exception:
        length_s = 0
    try:
        time_s = max(0, int(float(data.get("time", 0) or 0)))
    except Exception:
        time_s = 0
    state = str(data.get("state", "stopped") or "stopped").strip().lower()

    audio_track = data.get("audio_track")
    subtitle_track = data.get("subtitle_track")
    try:
        audio_track = int(audio_track) if audio_track is not None else None
    except Exception:
        audio_track = None
    try:
        subtitle_track = int(subtitle_track) if subtitle_track is not None else None
    except Exception:
        subtitle_track = None

    if audio_track is None or subtitle_track is None:
        stream_audio, stream_sub = _extract_stream_track_ids(data)
        if audio_track is None:
            audio_track = stream_audio
        if subtitle_track is None:
            subtitle_track = stream_sub

    return filename, title, length_s, time_s, state, audio_track, subtitle_track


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


def record_watch_progress(vlc_port, data, force_flush=False, explicit_track_cmd=False):
    """Track per-media playback position and audio/subtitle track IDs cleanly in watch history."""
    if not isinstance(data, dict):
        return
    has_meta_filename = _has_explicit_meta_filename(data)
    meta_obj = _extract_meta_dict(data)
    raw_meta_file = _normalize_reported_filename(meta_obj.get("filename", ""))
    meta_has_extension = _has_media_extension(raw_meta_file)
    filename, title, length_s, time_s, state, audio_track, subtitle_track = _extract_media_identity(data)

    with _session_lock:
        sess = _get_session_unlocked(vlc_port)
        prev_key = sess["media_key"]
        prev_time = sess["last_seen_time"]
        prev_len = sess["last_seen_length"]
        prev_state = sess["last_seen_state"]
        session_name = _normalize_reported_filename(
            sess.get("opened_name") or (os.path.basename(sess["playlist_uri_path"]) if sess.get("playlist_uri_path") else "")
        )
        session_resolved_path = sess.get("playlist_uri_path") or sess.get("opened_path")

        if (not has_meta_filename or not meta_has_extension) and length_s >= _MIN_TRACKED_DURATION_SECONDS:
            if session_name and session_name.lower() not in _IGNORED_MEDIA_NAMES:
                raw_key = _history_key(filename, length_s)
                verified_playlist_match = bool(
                    sess.get("playlist_uri_path")
                    and raw_key is not None
                    and sess.get("playlist_uri_checked_key") == raw_key
                )
                verified_name_match = bool(
                    _is_path_for_media(session_resolved_path or session_name, filename, title)
                    or _names_refer_to_same_media(session_name, filename)
                    or _names_refer_to_same_media(session_name, title)
                )
                if verified_playlist_match or verified_name_match:
                    filename = session_name

        media_key = _history_key(filename, length_s)

        if (
            state == "stopped"
            and (prev_state in ("playing", "paused") or media_key is None)
            and sess.get("last_episode_next") is not None
            and prev_len >= _MIN_TRACKED_DURATION_SECONDS
            and (prev_time >= int(prev_len * 0.80) or (prev_len - prev_time) <= 120)
        ):
            finished = dict(sess["last_episode_next"])
            finished["is_finished"] = True
            sess["finished_next_episode"] = finished
            sess["finished_next_ts"] = time.time()

        if state == "stopped" and (
            media_key is None
            or (
                time_s <= 5
                and (
                    prev_state in ("playing", "paused")
                    or sess["media_key"] is not None
                    or sess["dismissed_resume_key"] is not None
                    or sess["awaiting_resume_key"] is not None
                )
            )
        ):
            if prev_state in ("playing", "paused") and prev_key and sess.get("awaiting_resume_key") != prev_key:
                prev_hint = prev_key.rsplit("::", 1)[0]
                best_prev_hint = session_name if _is_path_for_media(session_name, prev_hint) else prev_hint
                valid_prev_path = session_resolved_path if _is_path_for_media(session_resolved_path, best_prev_hint, prev_hint) else None
                _commit_last_seen_progress_on_stop(
                    prev_key,
                    prev_time,
                    prev_len,
                    valid_prev_path,
                    session_name=best_prev_hint,
                )
            reset_active_playback_session_on_stop_or_offline(
                vlc_port,
                preserve_recent_open=(media_key is None),
            )
            return

        restarted_from_start = bool(
            prev_time >= (_MIN_RESUME_TIME_SECONDS + _MIN_RESUME_DELTA_SECONDS)
            and time_s <= 5
        )
        if media_key is not None and media_key != prev_key:
            prev_name = prev_key.rsplit("::", 1)[0] if prev_key else ""
            same_media_upgrade = bool(
                prev_key is not None
                and not restarted_from_start
                and (
                    _names_refer_to_same_media(prev_name, filename)
                    or (
                        not _has_media_extension(prev_name)
                        and sess.get("playlist_uri_path")
                        and sess.get("playlist_uri_checked_key") == prev_key
                        and _is_path_for_media(sess["playlist_uri_path"], filename, title)
                    )
                )
            )
            prev_dismissed = sess["dismissed_resume_key"]
            if same_media_upgrade:
                sess["media_key"] = media_key
                if prev_dismissed == prev_key:
                    sess["dismissed_resume_key"] = media_key
                elif prev_dismissed != media_key:
                    sess["dismissed_resume_key"] = None
                if sess.get("awaiting_resume_key") == prev_key:
                    sess["awaiting_resume_key"] = media_key
            else:
                if prev_state in ("playing", "paused") and prev_key and sess.get("awaiting_resume_key") != prev_key:
                    valid_prev_path = (
                        session_resolved_path if _is_path_for_media(session_resolved_path, prev_name) else None
                    )
                    _commit_last_seen_progress_on_stop(
                        prev_key,
                        prev_time,
                        prev_len,
                        valid_prev_path,
                        session_name=prev_name,
                    )
                sess["media_key"] = media_key
                sess["awaiting_resume_key"] = None
                sess["resume_candidate"] = None
                sess["dismissed_resume_key"] = None
                sess["active_track_override"] = False
                sess["playlist_uri_checked_key"] = None
                sess["finished_next_episode"] = None
                sess["finished_next_ts"] = 0.0
                if sess.get("opened_path") and not _is_path_for_media(sess["opened_path"], filename, title):
                    sess["opened_path"] = None
                    sess["opened_name"] = None
                    sess["opened_ts"] = 0.0
                if sess.get("playlist_uri_path") and not _is_path_for_media(sess["playlist_uri_path"], filename, title):
                    sess["playlist_uri_path"] = None
        elif (
            media_key is not None
            and media_key == prev_key
            and restarted_from_start
            and sess["dismissed_resume_key"] == media_key
        ):
            sess["dismissed_resume_key"] = None
            sess["awaiting_resume_key"] = None
            sess["resume_candidate"] = None
            sess["active_track_override"] = False

        if explicit_track_cmd:
            sess["active_track_override"] = True

        if media_key is not None:
            sess["last_seen_time"] = time_s
            sess["last_seen_length"] = length_s
            sess["last_seen_state"] = state

        if media_key is None:
            return

        cand_session_path = sess.get("playlist_uri_path") or sess.get("opened_path")
        resolved_path = cand_session_path if _is_path_for_media(cand_session_path, filename, title) else None
        with _history_lock:
            entries = _load_history_unlocked()
            rec_key, existing = _lookup_history_record_unlocked(
                entries,
                filename,
                length_s,
                title=title,
                resolved_path=resolved_path,
            )
            existing_fname = str(existing.get("filename") or "").strip() if isinstance(existing, dict) else ""
            existing_has_ext = _has_media_extension(existing_fname)
            new_has_ext = _has_media_extension(filename)

            if rec_key and rec_key != media_key and new_has_ext and not existing_has_ext:
                entries.pop(rec_key, None)
                active_key = media_key
            else:
                active_key = rec_key or media_key

            near_limit = _near_start_limit(length_s)
            manual_forward_jump = (
                prev_key == media_key
                and (time_s - prev_time) >= 12
                and time_s > near_limit
            )

            if (
                existing is not None
                and int(existing.get("time_seconds") or 0) >= _MIN_RESUME_TIME_SECONDS
                and not _is_completed_position(int(existing.get("time_seconds") or 0), length_s)
                and sess["dismissed_resume_key"] != media_key
            ):
                saved_time = int(existing.get("time_seconds") or 0)
                offer_ceiling = min(
                    _RESUME_OFFER_MAX_TIME_SECONDS,
                    max(near_limit, saved_time - _MIN_RESUME_DELTA_SECONDS),
                )
                within_resume_offer = (
                    time_s <= near_limit
                    or (
                        sess["awaiting_resume_key"] == media_key
                        and time_s <= offer_ceiling
                        and not manual_forward_jump
                    )
                )
                if (
                    within_resume_offer
                    and (saved_time - time_s) >= _MIN_RESUME_DELTA_SECONDS
                    and not explicit_track_cmd
                ):
                    sess["awaiting_resume_key"] = media_key
                    sess["resume_candidate"] = {
                        "filename": existing.get("filename") or filename,
                        "title": existing.get("title") or title or filename,
                        "time_seconds": saved_time,
                        "length_seconds": length_s,
                        "audio_track_id": existing.get("audio_track_id"),
                        "subtitle_track_id": existing.get("subtitle_track_id"),
                        "updated_at": float(existing.get("updated_at") or 0.0),
                    }
                    return

            if (
                sess["awaiting_resume_key"] == media_key
                and (
                    manual_forward_jump
                    or time_s > _RESUME_OFFER_MAX_TIME_SECONDS
                    or explicit_track_cmd
                    or sess["dismissed_resume_key"] == media_key
                )
            ):
                sess["awaiting_resume_key"] = None
                sess["resume_candidate"] = None

            if not existing_fname:
                stored_filename = filename
            elif new_has_ext and (not existing_has_ext or meta_has_extension or resolved_path):
                stored_filename = filename
            elif not existing_has_ext and has_meta_filename:
                stored_filename = filename
            else:
                stored_filename = existing_fname

            is_completed = _is_completed_position(time_s, length_s) and state in ("playing", "paused", "stopped")
            if not is_completed and time_s < _MIN_RESUME_TIME_SECONDS and not explicit_track_cmd:
                return

            record = dict(existing) if isinstance(existing, dict) else {}
            record["filename"] = stored_filename
            record["title"] = title or record.get("title") or stored_filename
            record["length_seconds"] = length_s
            if is_completed:
                record["time_seconds"] = 0
            elif time_s >= _MIN_RESUME_TIME_SECONDS:
                record["time_seconds"] = time_s
            else:
                record.setdefault("time_seconds", 0)
            if audio_track is not None:
                record["audio_track_id"] = audio_track
            if subtitle_track is not None:
                record["subtitle_track_id"] = subtitle_track

            last_flush = _store._last_disk_flush_by_key.get(active_key, 0.0)
            should_flush = (
                is_completed
                or force_flush
                or state in ("paused", "stopped")
                or (time.time() - last_flush) >= _DISK_FLUSH_INTERVAL_SECONDS
            )
            _upsert_history_record_unlocked(
                entries=entries,
                active_key=active_key,
                record=record,
                filename=stored_filename,
                title=title,
                resolved_path=resolved_path,
                flush_to_disk=should_flush,
            )


def get_active_resume_state(vlc_port, data=None):
    if isinstance(data, dict):
        filename, _, length_s, time_s, state, _, _ = _extract_media_identity(data)
        media_key = _history_key(filename, length_s)
    else:
        media_key = None
        length_s = 0
        time_s = 0
        state = "stopped"

    with _session_lock:
        sess = _get_session_unlocked(vlc_port)
        if media_key is None or (sess.get("awaiting_resume_key") and sess.get("media_key") == sess.get("awaiting_resume_key")):
            media_key = sess.get("media_key") or media_key
        if not media_key or sess.get("dismissed_resume_key") == media_key:
            return None
        if sess.get("awaiting_resume_key") != media_key:
            return None
        cand = sess.get("resume_candidate")
        if not isinstance(cand, dict):
            return None
        if state == "stopped" and time_s == 0 and isinstance(data, dict) and int(data.get("length", 0) or 0) == 0:
            return None
        saved_time = int(cand.get("time_seconds") or 0)
        cand_len = int(cand.get("length_seconds") or length_s or 0)
        offer_ceiling = min(
            _RESUME_OFFER_MAX_TIME_SECONDS,
            max(_near_start_limit(cand_len), saved_time - _MIN_RESUME_DELTA_SECONDS),
        )
        if time_s > offer_ceiling or (saved_time - time_s) < _MIN_RESUME_DELTA_SECONDS:
            return None
        return copy.deepcopy(cand)


def dismiss_resume_state(vlc_port):
    with _session_lock:
        sess = _get_session_unlocked(vlc_port)
        media_key = sess.get("media_key")
        if media_key:
            sess["dismissed_resume_key"] = media_key
        sess["awaiting_resume_key"] = None
        sess["resume_candidate"] = None


def clear_resume_entry(target="", filename="", title="", vlc_port=8080):
    """Delete saved watch-history resume records matching a file path, filename, or title."""
    norm_target = _norm_path_key(target)
    hint_filename = filename or (os.path.basename(norm_target) if norm_target else "")
    clean_filename = _normalize_reported_filename(hint_filename).lower()
    if clean_filename in _IGNORED_MEDIA_NAMES:
        clean_filename = ""
    clean_title = str(title or "").strip().lower()
    if clean_title in _IGNORED_MEDIA_NAMES:
        clean_title = ""

    if not norm_target and not clean_filename and not clean_title:
        raise ValueError("Provide a target path, filename, or title to clear resume progress.")

    cleared_keys = set()
    with _history_lock:
        entries = _load_history_unlocked()
        matched_key, _ = _lookup_history_record_unlocked(
            entries,
            clean_filename,
            0,
            title=clean_title,
            resolved_path=target or None,
        )
        if matched_key and matched_key in entries:
            cleared_keys.add(matched_key)

        for k, rec in list(entries.items()):
            if not isinstance(rec, dict):
                continue
            rec_path = _norm_path_key(rec.get("path") or "")
            rec_name = _normalize_reported_filename(rec.get("filename") or "")
            rec_title = str(rec.get("title") or "").strip()
            if norm_target and rec_path and rec_path == norm_target:
                cleared_keys.add(k)
            elif clean_filename and (
                rec_name.lower() == clean_filename
                or _names_refer_to_same_media(clean_filename, rec_name)
                or (rec_title and rec_title.lower() == clean_filename)
            ):
                cleared_keys.add(k)
            elif clean_title and rec_title and rec_title.lower() == clean_title:
                cleared_keys.add(k)

        for k in cleared_keys:
            entries.pop(k, None)
            _store._last_disk_flush_by_key.pop(k, None)

        if cleared_keys:
            _save_history_unlocked(entries)

    with _session_lock:
        for port_key, sess in _session_state_by_port.items():
            if vlc_port is not None and int(port_key) != int(vlc_port):
                continue
            sess_media_key = sess.get("media_key")
            sess_path = _norm_path_key(sess.get("playlist_uri_path") or sess.get("opened_path") or "")
            cand = sess.get("resume_candidate") if isinstance(sess.get("resume_candidate"), dict) else {}
            cand_name = str(cand.get("filename") or cand.get("title") or "").strip().lower()
            matches_session = bool(
                (sess_media_key and sess_media_key in cleared_keys)
                or (norm_target and sess_path and sess_path == norm_target)
                or (clean_filename and cand_name and (cand_name == clean_filename or _names_refer_to_same_media(clean_filename, cand_name)))
                or (clean_filename and sess_path and _is_path_for_media(sess_path, clean_filename, clean_title))
            )
            if matches_session:
                if sess_media_key:
                    sess["dismissed_resume_key"] = sess_media_key
                sess["awaiting_resume_key"] = None
                sess["resume_candidate"] = None

    return {
        "status": "ok",
        "cleared_count": len(cleared_keys),
        "target": str(target or filename or title or ""),
    }


def consume_resume_state(vlc_port, time_seconds=None, audio_track_id=None, subtitle_track_id=None):
    with _session_lock:
        sess = _get_session_unlocked(vlc_port)
        cand = copy.deepcopy(sess.get("resume_candidate")) if isinstance(sess.get("resume_candidate"), dict) else {}
        media_key = sess.get("media_key")
        if media_key:
            sess["dismissed_resume_key"] = media_key
        sess["awaiting_resume_key"] = None
        sess["resume_candidate"] = None
        sess["active_track_override"] = True
        resolved_time = int(time_seconds) if time_seconds is not None else int(cand.get("time_seconds") or 0)
        resolved_audio = audio_track_id if audio_track_id is not None else cand.get("audio_track_id")
        resolved_sub = subtitle_track_id if subtitle_track_id is not None else cand.get("subtitle_track_id")
        return {
            "time_seconds": max(0, resolved_time),
            "audio_track_id": resolved_audio,
            "subtitle_track_id": resolved_sub,
        }


def execute_vlc_resume(vlc_port, vlc_pass, time_seconds=None, audio_track_id=None, subtitle_track_id=None):
    """Atomically seek to saved timestamp and restore remembered audio/subtitle tracks on one pooled connection."""
    from server.vlc_state import (
        _apply_vlc_runtime_state,
        _record_vlc_command,
        _with_pooled_vlc_conn,
    )

    resolved = consume_resume_state(
        vlc_port,
        time_seconds=time_seconds,
        audio_track_id=audio_track_id,
        subtitle_track_id=subtitle_track_id,
    )
    target_time = max(0, int(resolved.get("time_seconds") or 0))
    target_audio = resolved.get("audio_track_id")
    target_sub = resolved.get("subtitle_track_id")

    if target_time <= 0 and target_audio is None and target_sub is None:
        return {"error": "No saved playback position to resume."}, 400

    applied_cmds = []

    def _run(send_req):
        data, code = ({}, 200)
        if target_time > 0:
            data, code = send_req({"command": "seek", "val": str(target_time)})
            if code >= 400:
                return data, code
            applied_cmds.append({"command": "seek", "val": str(target_time)})

        if target_audio is not None:
            try:
                audio_int = int(target_audio)
            except Exception:
                audio_int = None
            if audio_int is not None and audio_int >= 0:
                time.sleep(0.02)
                a_data, a_code = send_req({"command": "audio_track", "val": str(audio_int)})
                if a_code < 400:
                    data, code = a_data, a_code
                    applied_cmds.append({"command": "audio_track", "val": str(audio_int)})

        if target_sub is not None:
            try:
                sub_int = int(target_sub)
            except Exception:
                sub_int = None
            if sub_int is not None and sub_int >= -1:
                time.sleep(0.02)
                s_data, s_code = send_req({"command": "subtitle_track", "val": str(sub_int)})
                if s_code < 400:
                    data, code = s_data, s_code
                    applied_cmds.append({"command": "subtitle_track", "val": str(sub_int)})
        return data, code

    data, code = _with_pooled_vlc_conn(vlc_port, vlc_pass, _run)
    if code < 400 and isinstance(data, dict):
        for rec_cmd in applied_cmds:
            _record_vlc_command(vlc_port, rec_cmd, data=data)
        _apply_vlc_runtime_state(vlc_port, data)
        if target_time > 0 and int(data.get("time", 0) or 0) <= 0:
            data["time"] = target_time
        record_watch_progress(vlc_port, data, force_flush=True, explicit_track_cmd=True)
    return data, code


def reset_watch_history_caches_for_tests():
    """Reset in-memory watch-history and folder scan caches between tests."""
    reset_history_store_caches_for_tests()
    with _session_lock:
        _session_state_by_port.clear()
        reset_next_up_caches_for_tests()


from server.vlc_next_up import (  # noqa: E402, F401
    _find_allowlisted_file_by_name,
    _list_folder_playable_files,
    _resolve_current_file_path,
    annotate_browse_entries_and_next,
    attach_resume_and_next_metadata,
    get_next_episode_for_status,
    is_authorized_next_episode_path,
    register_authorized_next_episode_path,
    reset_next_up_caches_for_tests,
)
