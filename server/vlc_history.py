# Per-media watch history persistence, natural episode ordering, and next-up episode detection.
import copy
import html
import json
import os
import pathlib
import re
import tempfile
import threading
import time
import urllib.parse

from server.vlc_library import (
    AUDIO_EXTENSIONS,
    VIDEO_EXTENSIONS,
    _resolve_safe_media_path,
    get_allowed_media_folders,
)

PLAYABLE_EPISODE_EXTENSIONS = VIDEO_EXTENSIONS | AUDIO_EXTENSIONS
MAX_WATCH_HISTORY_ITEMS = 120
_MIN_TRACKED_DURATION_SECONDS = 30
_MIN_RESUME_TIME_SECONDS = 10
_NEAR_START_WINDOW_SECONDS = 45
_RESUME_OFFER_MAX_TIME_SECONDS = 90
_MIN_RESUME_DELTA_SECONDS = 15
_COMPLETION_FRACTION = 0.95
_COMPLETION_TAIL_SECONDS = 15
_DISK_FLUSH_INTERVAL_SECONDS = 5.0
_DIR_CACHE_TTL_SECONDS = 5.0
_FINISHED_NEXT_EPISODE_TTL_SECONDS = 600.0

_IGNORED_MEDIA_NAMES = frozenset({
    "",
    "no media loaded",
    "no media playing",
    "active playback",
    "vlc media player",
})

_NATURAL_SPLIT_RE = re.compile(r"(\d+)")
_EPISODE_PATTERNS = (
    ("se", re.compile(r"(?:^|[.\s_\-\[\]()])(S(\d{1,3})E(\d{1,4}))(?:$|[.\s_\-\[\]()])", re.IGNORECASE)),
    ("nxn", re.compile(r"(?:^|[.\s_\-\[\]()])((\d{1,3})x(\d{1,4}))(?:$|[.\s_\-\[\]()])", re.IGNORECASE)),
    ("ep", re.compile(r"(?:^|[.\s_\-\[\]()])(E(?:p|pisode)?[.\s_-]*(\d{1,4}))(?:$|[.\s_\-\[\]()])", re.IGNORECASE)),
    ("part", re.compile(r"(?:^|[.\s_\-\[\]()])(Part[.\s_-]*(\d{1,3}))(?:$|[.\s_\-\[\]()])", re.IGNORECASE)),
)
_LEADING_NUM_RE = re.compile(r"^\d{1,4}(?:[.\s_\-]|$)")
_PREFIX_CLEAN_RE = re.compile(r"[\s._\-]+")
_STREAM_KEY_RE = re.compile(r"^stream\s*(\d+)$", re.IGNORECASE)

_history_lock = threading.RLock()
_history_cache = None
_history_cache_path = None
_history_cache_mtime = None
_history_dirty = False
_last_disk_flush_by_key = {}

_session_lock = threading.RLock()
_session_state_by_port = {}
_dir_scan_cache = {}
_path_resolve_cache = {}
_authorized_next_episode_paths = {}
_MAX_AUTHORIZED_NEXT_PATHS = 64
_PERCENT_ENCODED_RE = re.compile(r"%[0-9A-Fa-f]{2}")


def _history_file_path():
    import server.config as cfg

    store = getattr(cfg, "config_store", None)
    settings_file = (getattr(store, "settings_file", "") if store is not None else "") or getattr(cfg, "SETTINGS_FILE", "") or ""
    base_dir = os.path.dirname(settings_file) if settings_file else getattr(cfg, "USER_DATA_DIR", ".")
    return os.path.join(base_dir or ".", "vlc_watch_history.json")


def _atomic_write_json(path, payload):
    directory = os.path.dirname(path) or "."
    os.makedirs(directory, exist_ok=True)
    fd, tmp_path = tempfile.mkstemp(prefix=".tmp_hist_", suffix=".json", dir=directory)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as fh:
            json.dump(payload, fh, indent=2)
            fh.flush()
            os.fsync(fh.fileno())
        os.replace(tmp_path, path)
    except Exception:
        try:
            if os.path.exists(tmp_path):
                os.unlink(tmp_path)
        except OSError:
            pass
        raise


def _load_history_unlocked():
    global _history_cache, _history_cache_path, _history_cache_mtime, _history_dirty
    path = _history_file_path()
    try:
        mtime = os.path.getmtime(path)
    except FileNotFoundError:
        if _history_dirty and _history_cache is not None and _history_cache_path == path:
            return _history_cache
        _history_cache = {}
        _history_cache_path = path
        _history_cache_mtime = None
        return _history_cache
    except OSError:
        if _history_cache is not None and _history_cache_path == path:
            return _history_cache
        return {}

    if _history_cache is not None and _history_cache_path == path and (
        _history_dirty or _history_cache_mtime == mtime
    ):
        return _history_cache

    try:
        with open(path, "r", encoding="utf-8") as fh:
            raw = json.load(fh)
        entries = raw.get("entries") if isinstance(raw, dict) else None
        if not isinstance(entries, dict):
            entries = {}
        _history_cache = entries
        _history_cache_path = path
        _history_cache_mtime = mtime
        _history_dirty = False
        return _history_cache
    except Exception:
        _history_cache = {}
        _history_cache_path = path
        _history_cache_mtime = None
        _history_dirty = False
        return _history_cache


def _save_history_unlocked(entries):
    global _history_cache, _history_cache_path, _history_cache_mtime, _history_dirty
    path = _history_file_path()
    if len(entries) > MAX_WATCH_HISTORY_ITEMS:
        ordered = sorted(
            entries.items(),
            key=lambda kv: float(kv[1].get("updated_at") or 0.0),
            reverse=True,
        )[:MAX_WATCH_HISTORY_ITEMS]
        entries = dict(ordered)
    _atomic_write_json(path, {"version": 1, "entries": entries})
    _history_cache = entries
    _history_cache_path = path
    _history_dirty = False
    try:
        _history_cache_mtime = os.path.getmtime(path)
    except OSError:
        _history_cache_mtime = time.time()


def flush_pending_watch_history():
    """Write any dirty in-memory watch history updates to disk immediately."""
    with _history_lock:
        if _history_dirty and isinstance(_history_cache, dict):
            _save_history_unlocked(_history_cache)


def _history_key(filename, length_seconds):
    clean_name = str(filename or "").strip()
    if not clean_name or clean_name.lower() in _IGNORED_MEDIA_NAMES:
        return None
    try:
        length_int = int(length_seconds or 0)
    except Exception:
        length_int = 0
    if length_int < _MIN_TRACKED_DURATION_SECONDS:
        return None
    return f"{clean_name.lower()}::{length_int}"


def _normalize_reported_filename(raw_value):
    text = html.unescape(str(raw_value or "")).strip().strip('"').strip("'")
    if not text:
        return ""
    if text.lower().startswith("file://"):
        parsed = urllib.parse.urlparse(text)
        text = urllib.parse.unquote(parsed.path or "")
    elif _PERCENT_ENCODED_RE.search(text):
        text = urllib.parse.unquote(text)
    if "/" in text or "\\" in text:
        text = text.replace("\\", "/").rsplit("/", 1)[-1].strip()
    return text


def _near_start_limit(length_s):
    try:
        length_int = int(length_s or 0)
    except Exception:
        length_int = 0
    if length_int <= 0:
        return _NEAR_START_WINDOW_SECONDS
    return max(15, min(_NEAR_START_WINDOW_SECONDS, int(length_int * 0.25)))


def _has_explicit_meta_filename(data):
    if not isinstance(data, dict):
        return False
    meta = data.get("information", {}).get("category", {}).get("meta", {})
    if not isinstance(meta, dict):
        return False
    cleaned = _normalize_reported_filename(meta.get("filename", ""))
    return bool(cleaned and cleaned.lower() not in _IGNORED_MEDIA_NAMES)


def _extract_stream_track_ids(data):
    """Extract selected Audio and Subtitle stream IDs from VLC category Stream entries when omitted at top-level."""
    if not isinstance(data, dict):
        return None, None
    categories = data.get("information", {}).get("category", {})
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
        is_selected = selected_raw in ("true", "yes", "1", "active", "selected")
        if not is_selected:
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
    meta = data.get("information", {}).get("category", {}).get("meta", {})
    if not isinstance(meta, dict):
        meta = {}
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


def _is_completed_position(time_s, length_s):
    if length_s < _MIN_TRACKED_DURATION_SECONDS:
        return False
    tail_cutoff = min(
        int(length_s * _COMPLETION_FRACTION),
        max(int(length_s * 0.90), length_s - _COMPLETION_TAIL_SECONDS),
    )
    return time_s >= tail_cutoff


def _get_session_unlocked(vlc_port):
    port_key = int(vlc_port)
    sess = _session_state_by_port.get(port_key)
    if sess is None:
        sess = {
            "media_key": None,
            "opened_path": None,
            "opened_name": None,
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


def reset_active_playback_session_on_stop_or_offline(vlc_port):
    """Flush unsaved progress and clear active media/resume suppression flags when VLC stops or goes offline."""
    flush_pending_watch_history()
    with _session_lock:
        sess = _get_session_unlocked(vlc_port)
        sess["media_key"] = None
        sess["opened_path"] = None
        sess["opened_name"] = None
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


def _lookup_history_record_unlocked(entries, filename, length_seconds, title="", resolved_path=None):
    exact_key = _history_key(filename, length_seconds)
    if exact_key and exact_key in entries:
        return exact_key, entries[exact_key]

    norm_filename = _normalize_reported_filename(filename)
    clean_lower = norm_filename.lower()
    if clean_lower in _IGNORED_MEDIA_NAMES:
        clean_lower = ""

    clean_title_lower = str(title or "").strip().lower()
    if clean_title_lower in _IGNORED_MEDIA_NAMES:
        clean_title_lower = ""

    norm_path = (
        os.path.normcase(os.path.realpath(str(resolved_path)))
        if resolved_path and str(resolved_path).strip()
        else ""
    )

    if not clean_lower and not clean_title_lower and not norm_path:
        return None, None

    query_ep_infos = []
    for cand_hint in (norm_filename, title, os.path.basename(norm_path) if norm_path else ""):
        if cand_hint and cand_hint.strip().lower() not in _IGNORED_MEDIA_NAMES:
            info = _parse_episode_info(cand_hint)
            if info:
                query_ep_infos.append(info)

    best_key = None
    best_rec = None
    best_rank = (-1, -1.0)
    for key, rec in entries.items():
        if not isinstance(rec, dict):
            continue
        try:
            rec_len = int(rec.get("length_seconds") or 0)
        except Exception:
            rec_len = 0
        # When both sides report duration, require close match (±2s).
        if length_seconds >= _MIN_TRACKED_DURATION_SECONDS and rec_len >= _MIN_TRACKED_DURATION_SECONDS:
            if abs(rec_len - length_seconds) > 2:
                continue

        rec_path = str(rec.get("path") or "").strip()
        rec_norm_path = os.path.normcase(os.path.realpath(rec_path)) if rec_path else ""
        rec_fname = _normalize_reported_filename(rec.get("filename") or "")
        rec_fname_lower = rec_fname.lower() if rec_fname.lower() not in _IGNORED_MEDIA_NAMES else ""
        rec_title = str(rec.get("title") or "").strip()
        rec_title_lower = rec_title.lower() if rec_title.lower() not in _IGNORED_MEDIA_NAMES else ""

        score = -1
        if norm_path and rec_norm_path and norm_path == rec_norm_path:
            score = 4
        elif clean_lower and rec_fname_lower and rec_fname_lower == clean_lower:
            score = 3
        elif (clean_lower and rec_title_lower and clean_lower == rec_title_lower) or (
            clean_title_lower and clean_title_lower in (rec_fname_lower, rec_title_lower)
        ):
            score = 2
        elif query_ep_infos and length_seconds >= _MIN_TRACKED_DURATION_SECONDS and rec_len >= _MIN_TRACKED_DURATION_SECONDS:
            for rec_hint in (rec_fname, rec_title):
                if not rec_hint or rec_hint.strip().lower() in _IGNORED_MEDIA_NAMES:
                    continue
                rec_ep = _parse_episode_info(rec_hint)
                if not rec_ep:
                    continue
                if any(
                    rec_ep["label"] == q_ep["label"]
                    and (not rec_ep["prefix"] or not q_ep["prefix"] or rec_ep["prefix"] == q_ep["prefix"])
                    for q_ep in query_ep_infos
                ):
                    score = 1
                    break

        if score < 0:
            continue
        updated_at = float(rec.get("updated_at") or 0.0)
        rank = (score, updated_at)
        if rank >= best_rank:
            best_rank = rank
            best_key = key
            best_rec = rec

    return best_key, best_rec


def note_opened_media_path(vlc_port, file_path, display_name=""):
    """Remember recently opened allowlisted file path so resume & next-episode detection resolve immediately."""
    real_path = os.path.realpath(str(file_path or "").strip()) if file_path else None
    with _session_lock:
        sess = _get_session_unlocked(vlc_port)
        sess["opened_path"] = real_path
        sess["opened_name"] = display_name or (os.path.basename(real_path) if real_path else None)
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
    global _history_dirty
    if not isinstance(data, dict):
        return
    has_meta_filename = _has_explicit_meta_filename(data)
    filename, title, length_s, time_s, state, audio_track, subtitle_track = _extract_media_identity(data)

    with _session_lock:
        sess = _get_session_unlocked(vlc_port)
        prev_key = sess["media_key"]
        prev_time = sess["last_seen_time"]
        prev_len = sess["last_seen_length"]
        prev_state = sess["last_seen_state"]

        # When VLC omits meta.filename (common at MKV startup), reuse verified session filename if matching
        if not has_meta_filename and length_s >= _MIN_TRACKED_DURATION_SECONDS:
            session_name = _normalize_reported_filename(
                sess.get("opened_name") or (os.path.basename(sess["playlist_uri_path"]) if sess.get("playlist_uri_path") else "")
            )
            if session_name and session_name.lower() not in _IGNORED_MEDIA_NAMES:
                raw_key = _history_key(filename, length_s)
                session_key = _history_key(session_name, length_s)
                title_ep = _parse_episode_info(title) if title else None
                sess_ep = _parse_episode_info(session_name)
                ep_compatible = bool(
                    title_ep
                    and sess_ep
                    and title_ep["label"] == sess_ep["label"]
                    and (not title_ep["prefix"] or not sess_ep["prefix"] or title_ep["prefix"] == sess_ep["prefix"])
                )
                same_session_file = bool(
                    prev_key is None
                    or prev_key == session_key
                    or prev_key == raw_key
                    or ep_compatible
                    or (title and title.lower() in session_name.lower())
                )
                if same_session_file:
                    filename = session_name

        media_key = _history_key(filename, length_s)

        # Preserve finished next-episode suggestion briefly if VLC transitioned to stopped at EOF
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

        # Stopped / empty playlist resets active session so reopening the same file always prompts Resume again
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
            reset_active_playback_session_on_stop_or_offline(vlc_port)
            return

        if media_key is not None and media_key != prev_key:
            sess["media_key"] = media_key
            sess["awaiting_resume_key"] = None
            sess["resume_candidate"] = None
            sess["dismissed_resume_key"] = None
            sess["active_track_override"] = False
            sess["playlist_uri_checked_key"] = None
            sess["finished_next_episode"] = None
            sess["finished_next_ts"] = 0.0
            meta_obj = data.get("information", {}).get("category", {}).get("meta", {})
            raw_meta_file = _normalize_reported_filename(
                meta_obj.get("filename", "") if isinstance(meta_obj, dict) else ""
            )
            if sess["opened_name"] and raw_meta_file and sess["opened_name"].lower() != raw_meta_file.lower():
                sess["opened_path"] = None
                sess["opened_name"] = None
                sess["playlist_uri_path"] = None
        elif (
            media_key is not None
            and media_key == prev_key
            and prev_time >= (_MIN_RESUME_TIME_SECONDS + _MIN_RESUME_DELTA_SECONDS)
            and time_s <= 5
            and sess["dismissed_resume_key"] == media_key
        ):
            # Reopening the same file in single-instance VLC restarts from t=0 without an intermediate stopped state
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

        resolved_path = sess.get("playlist_uri_path") or sess.get("opened_path")
        with _history_lock:
            entries = _load_history_unlocked()
            rec_key, existing = _lookup_history_record_unlocked(
                entries,
                filename,
                length_s,
                title=title,
                resolved_path=resolved_path,
            )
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

            # Completed -> clear resume timestamp while keeping remembered tracks
            if _is_completed_position(time_s, length_s) and state in ("playing", "paused", "stopped"):
                record = dict(existing) if isinstance(existing, dict) else {}
                stored_filename = (
                    filename
                    if (has_meta_filename or not record.get("filename"))
                    else record["filename"]
                )
                record.update({
                    "filename": stored_filename,
                    "title": title or record.get("title") or stored_filename,
                    "length_seconds": length_s,
                    "time_seconds": 0,
                    "updated_at": time.time(),
                })
                if audio_track is not None:
                    record["audio_track_id"] = audio_track
                if subtitle_track is not None:
                    record["subtitle_track_id"] = subtitle_track
                if resolved_path:
                    record["path"] = resolved_path
                entries[active_key] = record
                _save_history_unlocked(entries)
                _last_disk_flush_by_key[active_key] = time.time()
                return

            if time_s < _MIN_RESUME_TIME_SECONDS and not explicit_track_cmd:
                return

            record = dict(existing) if isinstance(existing, dict) else {}
            stored_filename = (
                filename
                if (has_meta_filename or not record.get("filename"))
                else record["filename"]
            )
            record["filename"] = stored_filename
            record["title"] = title or record.get("title") or stored_filename
            record["length_seconds"] = length_s
            if time_s >= _MIN_RESUME_TIME_SECONDS:
                record["time_seconds"] = time_s
            else:
                record.setdefault("time_seconds", 0)
            if audio_track is not None:
                record["audio_track_id"] = audio_track
            if subtitle_track is not None:
                record["subtitle_track_id"] = subtitle_track
            if resolved_path:
                record["path"] = resolved_path
            now = time.time()
            record["updated_at"] = now
            entries[active_key] = record
            _history_dirty = True

            last_flush = _last_disk_flush_by_key.get(active_key, 0.0)
            if force_flush or state in ("paused", "stopped") or (now - last_flush) >= _DISK_FLUSH_INTERVAL_SECONDS:
                _save_history_unlocked(entries)
                _last_disk_flush_by_key[active_key] = now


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


def natural_sort_key(filename):
    name = str(filename or "").strip()
    stem, ext = os.path.splitext(name)
    parts = [
        (0, int(tok)) if tok.isdigit() else (1, tok)
        for tok in _NATURAL_SPLIT_RE.split(stem.lower())
        if tok
    ]
    return (tuple(parts), ext.lower(), name.lower())


def _parse_episode_info(filename):
    stem, _ = os.path.splitext(str(filename or "").strip())
    for kind, pattern in _EPISODE_PATTERNS:
        m = pattern.search(stem)
        if not m:
            continue
        raw_token = m.group(1)
        prefix = _PREFIX_CLEAN_RE.sub(" ", stem[:m.start()]).strip().lower()
        if kind == "se":
            label = f"S{int(m.group(2)):02d}E{int(m.group(3)):02d}"
        elif kind == "nxn":
            label = f"{int(m.group(2))}x{int(m.group(3)):02d}"
        elif kind == "ep":
            label = f"Ep {int(m.group(2))}"
        else:
            label = f"Part {int(m.group(2))}"
        return {"kind": kind, "label": label, "prefix": prefix, "raw": raw_token}
    return None


def extract_episode_label(filename):
    info = _parse_episode_info(filename)
    return info["label"] if info else ""


def _looks_related_episode(curr_name, next_name):
    curr_info = _parse_episode_info(curr_name)
    next_info = _parse_episode_info(next_name)
    if curr_info and next_info:
        if curr_info["prefix"] and next_info["prefix"]:
            return curr_info["prefix"] == next_info["prefix"]
        return True
    curr_stem = os.path.splitext(curr_name)[0].strip().lower()
    next_stem = os.path.splitext(next_name)[0].strip().lower()
    if _LEADING_NUM_RE.match(curr_stem) and _LEADING_NUM_RE.match(next_stem):
        return True
    curr_skel = _NATURAL_SPLIT_RE.sub("#", curr_stem)
    next_skel = _NATURAL_SPLIT_RE.sub("#", next_stem)
    return "#" in curr_skel and curr_skel == next_skel


def find_next_episode(current_name_or_path, file_entries, current_path=None, reason="playing"):
    playable = []
    for entry in file_entries or []:
        if not isinstance(entry, dict) or entry.get("entry_type", "file") == "dir":
            continue
        name = str(entry.get("name") or "").strip()
        path = str(entry.get("path") or "").strip()
        if not name or not path:
            continue
        ext = os.path.splitext(name)[1].lower()
        if ext in PLAYABLE_EPISODE_EXTENSIONS:
            playable.append({"name": name, "path": path})

    if len(playable) < 2:
        return None
    playable.sort(key=lambda item: natural_sort_key(item["name"]))

    norm_curr_path = os.path.normcase(os.path.realpath(current_path)) if current_path else ""
    curr_basename = os.path.basename(str(current_name_or_path or "")).strip().lower()
    curr_idx = -1
    if norm_curr_path:
        for i, item in enumerate(playable):
            if os.path.normcase(os.path.realpath(item["path"])) == norm_curr_path:
                curr_idx = i
                break
    if curr_idx < 0 and curr_basename:
        for i, item in enumerate(playable):
            if item["name"].lower() == curr_basename:
                curr_idx = i
                break
    if curr_idx < 0 and curr_basename:
        hint_info = _parse_episode_info(curr_basename)
        if hint_info:
            for i, item in enumerate(playable):
                item_info = _parse_episode_info(item["name"])
                if item_info and item_info["label"] == hint_info["label"] and (
                    not item_info["prefix"]
                    or not hint_info["prefix"]
                    or item_info["prefix"] == hint_info["prefix"]
                ):
                    curr_idx = i
                    break

    if curr_idx < 0 or curr_idx + 1 >= len(playable):
        return None

    curr_item = playable[curr_idx]
    next_item = playable[curr_idx + 1]
    if not _looks_related_episode(curr_item["name"], next_item["name"]):
        return None

    return {
        "name": next_item["name"],
        "path": next_item["path"],
        "episode_label": extract_episode_label(next_item["name"]),
        "after_name": curr_item["name"],
        "is_finished": reason == "finished",
    }


def _uri_to_local_path(uri):
    raw = html.unescape(str(uri or "")).strip().strip('"').strip("'")
    if not raw:
        return None
    if not raw.lower().startswith("file://"):
        if os.path.isabs(raw):
            return os.path.realpath(raw)
        return None
    parsed = urllib.parse.urlparse(raw)
    path_part = urllib.parse.unquote(parsed.path or "")
    if parsed.netloc and re.match(r"^[A-Za-z][:|]$", parsed.netloc):
        path_part = f"{parsed.netloc[0]}:{path_part}"
    elif re.match(r"^/[A-Za-z][:|]", path_part):
        path_part = f"{path_part[1]}:{path_part[3:]}"
    elif parsed.netloc and parsed.netloc not in ("", "localhost"):
        path_part = f"//{parsed.netloc}{path_part}"
    if os.sep == "\\" and re.match(r"^[A-Za-z]:/", path_part):
        path_part = path_part.replace("/", "\\")
    return os.path.realpath(path_part) if path_part else None


def register_authorized_next_episode_path(path):
    raw = str(path or "").strip()
    if not raw or "\x00" in raw:
        return
    real_p = os.path.realpath(raw)
    ext = os.path.splitext(real_p)[1].lower()
    if ext not in PLAYABLE_EPISODE_EXTENSIONS or not os.path.isfile(real_p):
        return
    norm_key = os.path.normcase(real_p)
    with _session_lock:
        if norm_key in _authorized_next_episode_paths:
            _authorized_next_episode_paths.pop(norm_key, None)
        _authorized_next_episode_paths[norm_key] = real_p
        while len(_authorized_next_episode_paths) > _MAX_AUTHORIZED_NEXT_PATHS:
            oldest_key = next(iter(_authorized_next_episode_paths))
            _authorized_next_episode_paths.pop(oldest_key, None)


def is_authorized_next_episode_path(raw_path):
    raw = str(raw_path or "").strip()
    if not raw or "\x00" in raw:
        return False
    real_p = os.path.realpath(raw)
    ext = os.path.splitext(real_p)[1].lower()
    if ext not in PLAYABLE_EPISODE_EXTENSIONS or not os.path.isfile(real_p):
        return False
    norm_key = os.path.normcase(real_p)
    with _session_lock:
        return norm_key in _authorized_next_episode_paths


def _list_folder_playable_files(folder_dir):
    try:
        st = os.stat(folder_dir)
        mtime_ns = getattr(st, "st_mtime_ns", int(st.st_mtime * 1e9))
    except OSError:
        return []
    now = time.monotonic()
    with _session_lock:
        cached = _dir_scan_cache.get(folder_dir)
        if cached and cached["mtime_ns"] == mtime_ns and (now - cached["ts"]) < _DIR_CACHE_TTL_SECONDS:
            return cached["files"]

    items = []
    try:
        with os.scandir(folder_dir) as it:
            for entry in it:
                if entry.name.startswith("."):
                    continue
                try:
                    if not entry.is_file(follow_symlinks=False):
                        continue
                    ext = os.path.splitext(entry.name)[1].lower()
                    if ext in PLAYABLE_EPISODE_EXTENSIONS:
                        items.append({
                            "name": entry.name,
                            "path": os.path.realpath(entry.path),
                            "entry_type": "file",
                        })
                except OSError:
                    continue
    except OSError:
        return []

    items.sort(key=lambda item: natural_sort_key(item["name"]))
    with _session_lock:
        _dir_scan_cache[folder_dir] = {"mtime_ns": mtime_ns, "ts": now, "files": items}
    return items


def _find_allowlisted_file_by_name(filename):
    clean = _normalize_reported_filename(filename)
    if not clean or clean.lower() in _IGNORED_MEDIA_NAMES:
        return None
    allowed = tuple(get_allowed_media_folders())
    if not allowed:
        return None
    cache_key = (clean.lower(), allowed)
    now = time.monotonic()
    with _session_lock:
        cached = _path_resolve_cache.get(cache_key)
        if cached and (now - cached["ts"]) < 15.0:
            return cached["path"]

    targets = {clean.lower()}
    raw_trimmed = str(filename or "").strip()
    if raw_trimmed:
        targets.add(os.path.basename(raw_trimmed.replace("\\", "/")).lower())
    ep_hint = _parse_episode_info(clean)
    matched = None
    ep_fallback_match = None
    for root in allowed:
        visited_dirs = 0
        for base, dirs, files in os.walk(root):
            visited_dirs += 1
            rel_depth = os.path.relpath(base, root).count(os.sep) if base != root else 0
            if rel_depth >= 6 or visited_dirs >= 400:
                dirs[:] = []
            for f in files:
                f_lower = f.lower()
                if f_lower in targets:
                    matched = os.path.realpath(os.path.join(base, f))
                    break
                if ep_hint and ep_fallback_match is None:
                    ext = os.path.splitext(f_lower)[1]
                    if ext in PLAYABLE_EPISODE_EXTENSIONS:
                        f_info = _parse_episode_info(f)
                        if f_info and f_info["label"] == ep_hint["label"] and (
                            not f_info["prefix"]
                            or not ep_hint["prefix"]
                            or f_info["prefix"] == ep_hint["prefix"]
                        ):
                            ep_fallback_match = os.path.realpath(os.path.join(base, f))
            if matched or visited_dirs >= 400:
                break
        if matched:
            break
    if matched is None:
        matched = ep_fallback_match

    with _session_lock:
        _path_resolve_cache[cache_key] = {"path": matched, "ts": now}
    return matched


def _resolve_current_file_path(
    vlc_port,
    vlc_pass,
    lookup_key,
    filename,
    title="",
    fetch_fn=None,
    allow_playlist_lookup=True,
):
    with _session_lock:
        sess = _get_session_unlocked(vlc_port)
        if sess.get("opened_path") and os.path.isfile(sess["opened_path"]):
            return sess["opened_path"]
        if lookup_key is not None and sess.get("playlist_uri_checked_key") == lookup_key:
            cached_path = sess.get("playlist_uri_path")
            if cached_path and os.path.isfile(cached_path):
                return cached_path
            if cached_path is None and (time.monotonic() - float(sess.get("playlist_uri_checked_ts") or 0.0)) < 2.0:
                return None

    allowed_folders = get_allowed_media_folders()
    resolved = None

    # 1. Check VLC playlist.json current item URI (works for direct PC playback too)
    if allow_playlist_lookup and fetch_fn is not None:
        try:
            pl_data, pl_code = fetch_fn("playlist.json", vlc_port=vlc_port, vlc_pass=vlc_pass)
            if pl_code < 400 and isinstance(pl_data, dict):
                from server.vlc_media import _find_current_playlist_uri

                uri = _find_current_playlist_uri(pl_data, filename=filename, title=title)
                local_p = _uri_to_local_path(uri) if uri else None
                if local_p and os.path.isfile(local_p):
                    resolved = os.path.realpath(local_p)
        except Exception:
            resolved = None

    # 2. Check watch history stored path (validated against allowlist if present)
    if resolved is None and (filename or title):
        with _history_lock:
            entries = _load_history_unlocked()
            _, rec = _lookup_history_record_unlocked(entries, filename, 0, title=title)
            cand_path = rec.get("path") if isinstance(rec, dict) else None
        if cand_path and os.path.isfile(cand_path):
            if allowed_folders:
                try:
                    resolved, _ = _resolve_safe_media_path(cand_path, allowed_folders=allowed_folders)
                except PermissionError:
                    resolved = None
            else:
                resolved = os.path.realpath(cand_path)

    # 2b. Check recent media items (fast in-memory list for browse-opened files)
    if resolved is None and (filename or title):
        from server.vlc_library import get_recent_media

        hints_lower = {
            _normalize_reported_filename(h).lower()
            for h in (filename, title)
            if _normalize_reported_filename(h)
        }
        hint_infos = [info for info in (_parse_episode_info(h) for h in hints_lower) if info]
        for recent in get_recent_media():
            if not isinstance(recent, dict) or recent.get("media_type") != "file":
                continue
            r_target = str(recent.get("target") or "").strip()
            r_name = str(recent.get("name") or "").strip()
            if not r_target or not os.path.isfile(r_target):
                continue
            name_match = r_name.lower() in hints_lower
            if not name_match and hint_infos:
                r_info = _parse_episode_info(r_name)
                name_match = bool(
                    r_info
                    and any(
                        r_info["label"] == hi["label"]
                        and (not r_info["prefix"] or not hi["prefix"] or r_info["prefix"] == hi["prefix"])
                        for hi in hint_infos
                    )
                )
            if name_match:
                if allowed_folders:
                    try:
                        resolved, _ = _resolve_safe_media_path(r_target, allowed_folders=allowed_folders)
                    except PermissionError:
                        resolved = None
                else:
                    resolved = os.path.realpath(r_target)
                if resolved:
                    break

    # 3. Fallback search within allowlisted folders
    if resolved is None and allowed_folders and (filename or title):
        resolved = _find_allowlisted_file_by_name(filename or title)
        if resolved is None and title and title != filename:
            resolved = _find_allowlisted_file_by_name(title)

    if (resolved is not None or allow_playlist_lookup) and lookup_key is not None:
        with _session_lock:
            sess = _get_session_unlocked(vlc_port)
            sess["playlist_uri_checked_key"] = lookup_key
            sess["playlist_uri_path"] = resolved
            sess["playlist_uri_checked_ts"] = time.monotonic()
    return resolved


def get_next_episode_for_status(vlc_port, vlc_pass="", data=None, fetch_fn=None, allow_playlist_lookup=True):
    if isinstance(data, dict):
        filename, title, length_s, time_s, state, _, _ = _extract_media_identity(data)
    else:
        filename, title, length_s, time_s, state = "", "", 0, 0, "stopped"

    has_media_signal = bool(
        filename
        or title
        or length_s > 0
        or time_s > 0
        or (isinstance(data, dict) and data.get("information"))
    )
    with _session_lock:
        sess = _get_session_unlocked(vlc_port)
        has_opened_path = bool(sess.get("opened_path"))
        finished = sess.get("finished_next_episode")
        finished_ts = float(sess.get("finished_next_ts") or 0.0)

    if state not in ("playing", "paused") or (not has_media_signal and not has_opened_path):
        if finished and (time.time() - finished_ts) <= _FINISHED_NEXT_EPISODE_TTL_SECONDS:
            return copy.deepcopy(finished)
        return None

    lookup_key = _history_key(filename, length_s) or (
        f"name::{filename.lower()}::{length_s}" if filename else f"state::{state}::{length_s}"
    )

    local_path = _resolve_current_file_path(
        vlc_port,
        vlc_pass,
        lookup_key,
        filename,
        title=title,
        fetch_fn=fetch_fn,
        allow_playlist_lookup=allow_playlist_lookup,
    )
    if not local_path or not os.path.isfile(local_path):
        return None
    safe_path = os.path.realpath(local_path)

    parent_dir = os.path.dirname(safe_path)
    entries = _list_folder_playable_files(parent_dir)
    is_finished = _is_completed_position(time_s, length_s) and state != "playing"
    next_ep = find_next_episode(
        current_name_or_path=os.path.basename(safe_path),
        file_entries=entries,
        current_path=safe_path,
        reason="finished" if is_finished else "playing",
    )
    if next_ep and next_ep.get("path"):
        register_authorized_next_episode_path(next_ep["path"])
    with _session_lock:
        sess = _get_session_unlocked(vlc_port)
        sess["last_episode_next"] = copy.deepcopy(next_ep) if next_ep else None
    return next_ep


def attach_resume_and_next_metadata(
    data,
    vlc_port,
    http_reachable=True,
    vlc_pass="",
    fetch_fn=None,
    allow_playlist_lookup=True,
):
    if not isinstance(data, dict):
        return data
    if http_reachable:
        next_ep = get_next_episode_for_status(
            vlc_port,
            vlc_pass=vlc_pass,
            data=data,
            fetch_fn=fetch_fn,
            allow_playlist_lookup=allow_playlist_lookup,
        )
        resume_state = get_active_resume_state(vlc_port, data=data)
        if resume_state is None and not _has_explicit_meta_filename(data):
            with _session_lock:
                has_resolved_path = bool(_get_session_unlocked(vlc_port).get("playlist_uri_path"))
            if has_resolved_path:
                record_watch_progress(vlc_port, data)
                resume_state = get_active_resume_state(vlc_port, data=data)
        if resume_state is not None:
            data["resume_state"] = resume_state
        if next_ep is not None:
            data["next_episode"] = next_ep
    else:
        reset_active_playback_session_on_stop_or_offline(vlc_port)
        with _session_lock:
            sess = _get_session_unlocked(vlc_port)
            finished = sess.get("finished_next_episode")
            if finished and (time.time() - float(sess.get("finished_next_ts") or 0.0)) <= _FINISHED_NEXT_EPISODE_TTL_SECONDS:
                data["next_episode"] = copy.deepcopy(finished)
    return data


def annotate_browse_entries_and_next(folder_dir, files, recent_items, vlc_port=8080):
    """Attach saved resume timestamps onto folder/recent entries and compute folder next_episode."""
    with _history_lock:
        entries = _load_history_unlocked()
        by_path = {}
        by_name = {}
        for rec in entries.values():
            if not isinstance(rec, dict):
                continue
            saved_t = int(rec.get("time_seconds") or 0)
            saved_len = int(rec.get("length_seconds") or 0)
            rec_path = str(rec.get("path") or "").strip()
            rec_name = _normalize_reported_filename(rec.get("filename") or "").lower()
            if rec_path:
                by_path[os.path.normcase(os.path.realpath(rec_path))] = (saved_t, saved_len, rec)
            if rec_name:
                prev = by_name.get(rec_name)
                if prev is None or float(rec.get("updated_at") or 0.0) >= float(prev[2].get("updated_at") or 0.0):
                    by_name[rec_name] = (saved_t, saved_len, rec)

    for entry in files or []:
        if not isinstance(entry, dict) or entry.get("entry_type") == "dir":
            continue
        norm_p = os.path.normcase(os.path.realpath(entry.get("path") or "")) if entry.get("path") else ""
        hit = by_path.get(norm_p) or by_name.get(str(entry.get("name") or "").strip().lower())
        if hit and hit[0] >= _MIN_RESUME_TIME_SECONDS:
            entry["resume_time_seconds"] = hit[0]
            if hit[1] > 0:
                entry["length_seconds"] = hit[1]

    for r in recent_items or []:
        if not isinstance(r, dict) or r.get("media_type") != "file":
            continue
        norm_p = os.path.normcase(os.path.realpath(r.get("target") or "")) if r.get("target") else ""
        hit = by_path.get(norm_p) or by_name.get(str(r.get("name") or "").strip().lower())
        if hit and hit[0] >= _MIN_RESUME_TIME_SECONDS:
            r["resume_time_seconds"] = hit[0]
            if hit[1] > 0:
                r["length_seconds"] = hit[1]

    if not folder_dir or not files:
        return None

    # Prefer active session file in this folder; else latest watched/opened file inside this folder.
    folder_norm = os.path.normcase(os.path.realpath(folder_dir))
    candidate_name = None
    candidate_path = None
    with _session_lock:
        sess = _get_session_unlocked(vlc_port)
        active_p = sess.get("playlist_uri_path") or sess.get("opened_path")
        if active_p and os.path.normcase(os.path.dirname(os.path.realpath(active_p))) == folder_norm:
            candidate_path = active_p
            candidate_name = os.path.basename(active_p)

    if not candidate_path:
        latest_ts = -1.0
        for entry in files:
            if entry.get("entry_type") == "dir":
                continue
            ext = os.path.splitext(entry.get("name", ""))[1].lower()
            if ext not in PLAYABLE_EPISODE_EXTENSIONS:
                continue
            norm_p = os.path.normcase(os.path.realpath(entry["path"]))
            hit = by_path.get(norm_p) or by_name.get(entry["name"].lower())
            if hit:
                ts = float(hit[2].get("updated_at") or 0.0)
                if ts > latest_ts:
                    latest_ts = ts
                    candidate_path = entry["path"]
                    candidate_name = entry["name"]

    if not candidate_path:
        for r in recent_items or []:
            if not isinstance(r, dict) or r.get("media_type") != "file":
                continue
            r_path = str(r.get("target") or "").strip()
            if not r_path:
                continue
            if os.path.normcase(os.path.dirname(os.path.realpath(r_path))) == folder_norm:
                candidate_path = os.path.realpath(r_path)
                candidate_name = os.path.basename(candidate_path)
                break

    if not candidate_name:
        return None
    return find_next_episode(candidate_name, files, current_path=candidate_path, reason="folder")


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
    global _history_cache, _history_cache_path, _history_cache_mtime, _history_dirty
    with _history_lock:
        _history_cache = None
        _history_cache_path = None
        _history_cache_mtime = None
        _history_dirty = False
        _last_disk_flush_by_key.clear()
    with _session_lock:
        _session_state_by_port.clear()
        _dir_scan_cache.clear()
        _path_resolve_cache.clear()
        _authorized_next_episode_paths.clear()
