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
    MEDIA_EXTENSIONS,
    VIDEO_EXTENSIONS,
    _resolve_safe_media_path,
    get_allowed_media_folders,
)

PLAYABLE_EPISODE_EXTENSIONS = VIDEO_EXTENSIONS | AUDIO_EXTENSIONS
MAX_WATCH_HISTORY_ITEMS = 500
MAX_WATCH_HISTORY_FILE_BYTES = 300 * 1024
_HISTORY_PRUNE_HEADROOM_BYTES = 270 * 1024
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
_BRACKET_TAGS_RE = re.compile(r"\[[^\]]*\]|\([^\)]*\)")
_MEDIA_EXTRA_TAGS_RE = re.compile(
    r"\b(?:1080p|720p|480p|2160p|4k|uhd|bluray|bdrip|brrip|webrip|web-dl|web|dvdrip|hdtv|x264|x265|hevc|h264|aac|ac3|dts|remux|repack|proper)\b",
    re.IGNORECASE,
)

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


def _clean_stem_for_comparison(text):
    if not text:
        return ""
    cleaned = _BRACKET_TAGS_RE.sub(" ", str(text))
    cleaned = _MEDIA_EXTRA_TAGS_RE.sub(" ", cleaned)
    return _PREFIX_CLEAN_RE.sub(" ", cleaned).strip().lower()


def _history_file_path():
    import server.config as cfg

    store = getattr(cfg, "config_store", None)
    settings_file = (
        (getattr(store, "settings_file", "") if store is not None else "")
        or getattr(cfg, "SETTINGS_FILE", "")
        or ""
    )
    base_dir = os.path.dirname(os.path.abspath(settings_file)) if settings_file else ""
    if not base_dir or not os.path.isabs(base_dir):
        user_data = getattr(cfg, "USER_DATA_DIR", "")
        if user_data:
            base_dir = os.path.abspath(user_data)
    if not base_dir:
        base_dir = cfg.get_user_data_dir()

    try:
        os.makedirs(base_dir, exist_ok=True)
    except OSError:
        base_dir = os.path.join(tempfile.gettempdir(), "LazyAssistant")
        try:
            os.makedirs(base_dir, exist_ok=True)
        except OSError:
            pass

    return os.path.join(base_dir, "vlc_watch_history.json")


def _atomic_write_json(path, payload):
    directory = os.path.dirname(os.path.abspath(path)) or "."
    os.makedirs(directory, exist_ok=True)
    fd, tmp_path = tempfile.mkstemp(prefix=".tmp_hist_", suffix=".json", dir=directory)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as fh:
            json.dump(payload, fh, indent=2)
            fh.flush()
            os.fsync(fh.fileno())
        replaced = False
        for attempt in range(5):
            try:
                os.replace(tmp_path, path)
                replaced = True
                break
            except (PermissionError, OSError):
                time.sleep(0.04 * (attempt + 1))
        if not replaced:
            with open(path, "w", encoding="utf-8") as fh:
                json.dump(payload, fh, indent=2)
            try:
                if os.path.exists(tmp_path):
                    os.unlink(tmp_path)
            except OSError:
                pass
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
        entries = _prune_entries_to_size_limit(entries)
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
    entries = _prune_entries_to_size_limit(entries)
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


def _norm_path_key(path):
    raw = str(path or "").strip()
    if not raw:
        return ""
    return os.path.normcase(os.path.realpath(raw))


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


def _has_media_extension(name):
    clean = _normalize_reported_filename(name)
    if not clean or clean.lower() in _IGNORED_MEDIA_NAMES:
        return False
    return os.path.splitext(clean)[1].lower() in MEDIA_EXTENSIONS


def _episodes_compatible(ep_a, ep_b):
    return bool(
        ep_a
        and ep_b
        and ep_a["label"] == ep_b["label"]
        and (not ep_a["prefix"] or not ep_b["prefix"] or ep_a["prefix"] == ep_b["prefix"])
    )


def _names_refer_to_same_media(name_a, name_b):
    norm_a = _normalize_reported_filename(name_a).lower()
    norm_b = _normalize_reported_filename(name_b).lower()
    if not norm_a or not norm_b or norm_a in _IGNORED_MEDIA_NAMES or norm_b in _IGNORED_MEDIA_NAMES:
        return False
    if norm_a == norm_b:
        return True
    stem_a = os.path.splitext(norm_a)[0].strip()
    stem_b = os.path.splitext(norm_b)[0].strip()
    if stem_a and stem_a == stem_b:
        return True
    clean_a = _clean_stem_for_comparison(stem_a)
    clean_b = _clean_stem_for_comparison(stem_b)
    if clean_a and clean_a == clean_b:
        return True
    ep_a = _parse_episode_info(norm_a)
    ep_b = _parse_episode_info(norm_b)
    if ep_a and ep_b:
        return _episodes_compatible(ep_a, ep_b)
    if ep_a and clean_b:
        return bool(ep_a.get("subtitle") and ep_a["subtitle"] == clean_b)
    if ep_b and clean_a:
        return bool(ep_b.get("subtitle") and ep_b["subtitle"] == clean_a)
    return False


def _is_path_for_media(cand_path, filename, title=""):
    """Verify that cand_path refers to the same media file as filename/title without cross-media bleed."""
    if not cand_path or not isinstance(cand_path, str):
        return False
    cand_base = _normalize_reported_filename(os.path.basename(cand_path))
    if not cand_base or cand_base.lower() in _IGNORED_MEDIA_NAMES:
        return False

    cand_ep = _parse_episode_info(cand_base)
    targets = []
    for raw_target in (filename, title):
        target_clean = _normalize_reported_filename(raw_target)
        if not target_clean or target_clean.lower() in _IGNORED_MEDIA_NAMES:
            continue
        target_ep = _parse_episode_info(target_clean)
        if cand_ep and target_ep and not _episodes_compatible(cand_ep, target_ep):
            return False
        targets.append(target_clean)

    if not targets:
        return False

    return any(_names_refer_to_same_media(cand_base, t) for t in targets)


def _prune_entries_to_size_limit(
    entries,
    max_bytes=MAX_WATCH_HISTORY_FILE_BYTES,
    target_bytes=_HISTORY_PRUNE_HEADROOM_BYTES,
):
    """Ensure the watch history dictionary stays strictly within the disk size limit."""
    if not isinstance(entries, dict) or not entries:
        return {}

    cleaned = {}
    for k, rec in entries.items():
        if not isinstance(rec, dict):
            continue
        rec_copy = dict(rec)
        if rec_copy.get("path"):
            fn = rec_copy.get("filename", "")
            ti = rec_copy.get("title", "")
            if not _is_path_for_media(rec_copy["path"], fn, ti):
                rec_copy.pop("path", None)
        cleaned[k] = rec_copy

    if len(cleaned) > MAX_WATCH_HISTORY_ITEMS:
        ordered = sorted(
            cleaned.items(),
            key=lambda kv: float(kv[1].get("updated_at") or 0.0),
            reverse=True,
        )[:MAX_WATCH_HISTORY_ITEMS]
        cleaned = dict(ordered)

    def _estimate_bytes(d):
        try:
            return len(json.dumps({"version": 1, "entries": d}, indent=2).encode("utf-8"))
        except Exception:
            return 0

    cur_bytes = _estimate_bytes(cleaned)
    if cur_bytes <= max_bytes:
        return cleaned

    completed_items = []
    unfinished_items = []
    for k, rec in cleaned.items():
        t_sec = int(rec.get("time_seconds") or 0)
        l_sec = int(rec.get("length_seconds") or 0)
        up_at = float(rec.get("updated_at") or 0.0)
        if t_sec == 0 or _is_completed_position(t_sec, l_sec):
            completed_items.append((k, up_at))
        else:
            unfinished_items.append((k, up_at))

    completed_items.sort(key=lambda item: item[1])
    unfinished_items.sort(key=lambda item: item[1])

    pruned = dict(cleaned)
    for k, _ in completed_items:
        if cur_bytes <= target_bytes:
            break
        pruned.pop(k, None)
        cur_bytes = _estimate_bytes(pruned)

    if cur_bytes > target_bytes:
        for k, _ in unfinished_items:
            if cur_bytes <= target_bytes:
                break
            pruned.pop(k, None)
            cur_bytes = _estimate_bytes(pruned)

    return pruned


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


def _is_active_resume_record(rec, fallback_length=0):
    if not isinstance(rec, dict):
        return False
    try:
        rec_time = int(rec.get("time_seconds") or 0)
        rec_len = int(rec.get("length_seconds") or fallback_length or 0)
    except Exception:
        return False
    return rec_time >= _MIN_RESUME_TIME_SECONDS and not _is_completed_position(rec_time, rec_len)


def _pick_preferred_record(candidates):
    """Choose best record among `(score, exact_bonus, updated_at, key, rec)` tuples without letting stale 0s records shadow newer progress."""
    if not candidates:
        return None, None
    latest_ts = max(float(item[2] or 0.0) for item in candidates)
    has_newer_completed = any(
        not _is_active_resume_record(item[4]) and float(item[2] or 0.0) >= latest_ts - 1.0
        for item in candidates
    )
    active_cands = [item for item in candidates if _is_active_resume_record(item[4])]
    if active_cands and not (
        has_newer_completed
        and latest_ts > max(float(item[2] or 0.0) for item in active_cands) + 1.0
    ):
        pool = active_cands
    else:
        pool = candidates
    best = max(pool, key=lambda item: (item[0], item[1], float(item[2] or 0.0)))
    return best[3], best[4]


def _lookup_history_record_unlocked(entries, filename, length_seconds, title="", resolved_path=None):
    exact_key = _history_key(filename, length_seconds)
    norm_filename = _normalize_reported_filename(filename)
    clean_lower = norm_filename.lower()
    if clean_lower in _IGNORED_MEDIA_NAMES:
        clean_lower = ""

    clean_title_lower = str(title or "").strip().lower()
    if clean_title_lower in _IGNORED_MEDIA_NAMES:
        clean_title_lower = ""

    norm_path = _norm_path_key(resolved_path)
    if not clean_lower and not clean_title_lower and not norm_path:
        return (exact_key, entries[exact_key]) if exact_key and exact_key in entries else (None, None)

    query_ep_infos = []
    for cand_hint in (norm_filename, title, os.path.basename(norm_path) if norm_path else ""):
        if cand_hint and cand_hint.strip().lower() not in _IGNORED_MEDIA_NAMES:
            info = _parse_episode_info(cand_hint)
            if info:
                query_ep_infos.append(info)

    candidates = []
    for key, rec in entries.items():
        if not isinstance(rec, dict):
            continue
        try:
            rec_len = int(rec.get("length_seconds") or 0)
        except Exception:
            rec_len = 0
        if length_seconds >= _MIN_TRACKED_DURATION_SECONDS and rec_len >= _MIN_TRACKED_DURATION_SECONDS:
            if abs(rec_len - length_seconds) > 2:
                continue

        rec_norm_path = _norm_path_key(rec.get("path") or "")
        rec_fname = _normalize_reported_filename(rec.get("filename") or "")
        rec_fname_lower = rec_fname.lower() if rec_fname.lower() not in _IGNORED_MEDIA_NAMES else ""
        rec_title = str(rec.get("title") or "").strip()
        rec_title_lower = rec_title.lower() if rec_title.lower() not in _IGNORED_MEDIA_NAMES else ""

        rec_ep_infos = []
        for r_hint in (rec_fname, rec_title, os.path.basename(rec_norm_path) if rec_norm_path else ""):
            if r_hint and r_hint.strip().lower() not in _IGNORED_MEDIA_NAMES:
                r_ep = _parse_episode_info(r_hint)
                if r_ep:
                    rec_ep_infos.append(r_ep)
        if query_ep_infos and rec_ep_infos:
            if not any(_episodes_compatible(q_ep, r_ep) for q_ep in query_ep_infos for r_ep in rec_ep_infos):
                continue

        score = -1
        if norm_path and rec_norm_path and norm_path == rec_norm_path:
            score = 5
        elif clean_lower and rec_fname_lower and rec_fname_lower == clean_lower:
            score = 4
        elif (clean_lower and rec_title_lower and clean_lower == rec_title_lower) or (
            clean_title_lower and clean_title_lower in (rec_fname_lower, rec_title_lower)
        ):
            score = 3
        elif query_ep_infos and length_seconds >= _MIN_TRACKED_DURATION_SECONDS and rec_len >= _MIN_TRACKED_DURATION_SECONDS:
            for rec_ep in rec_ep_infos:
                if any(_episodes_compatible(rec_ep, q_ep) for q_ep in query_ep_infos):
                    score = 2
                    break

        if score < 0 and (length_seconds < _MIN_TRACKED_DURATION_SECONDS or rec_len >= _MIN_TRACKED_DURATION_SECONDS):
            if any(
                _names_refer_to_same_media(q_hint, r_hint)
                for q_hint in (norm_filename, title, os.path.basename(norm_path) if norm_path else "")
                for r_hint in (rec_fname, rec_title, os.path.basename(rec_norm_path) if rec_norm_path else "")
            ):
                score = 1

        if score < 0:
            continue
        exact_bonus = 1 if (exact_key and key == exact_key) else 0
        updated_at = float(rec.get("updated_at") or 0.0)
        candidates.append((score, exact_bonus, updated_at, key, rec))

    return _pick_preferred_record(candidates)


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


def _commit_last_seen_progress_on_stop(prev_key, prev_time, prev_len, resolved_path, session_name=""):
    """Ensure the latest active timestamp before a Stop transition is persisted even if disk flush had not fired yet."""
    global _history_dirty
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
        if existing_time > 0 and prev_time <= existing_time and not _history_dirty:
            return
        best_name = session_name if _has_media_extension(session_name) else (record.get("filename") or hint_name)
        record["filename"] = best_name
        record.setdefault("title", best_name)
        if prev_len > 0:
            record["length_seconds"] = prev_len
        if prev_time > existing_time or existing_time == 0:
            record["time_seconds"] = prev_time
        existing_path = record.get("path")
        if existing_path and not _is_path_for_media(existing_path, best_name, record.get("title", "")):
            record.pop("path", None)
            existing_path = None
        if valid_path and not existing_path:
            record["path"] = valid_path
        now = time.time()
        record["updated_at"] = now
        entries[active_key] = record
        _save_history_unlocked(entries)
        _last_disk_flush_by_key[active_key] = now


def record_watch_progress(vlc_port, data, force_flush=False, explicit_track_cmd=False):
    """Track per-media playback position and audio/subtitle track IDs cleanly in watch history."""
    global _history_dirty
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

        # When VLC omits meta.filename or sends an extensionless title inside meta.filename (common for MKVs),
        # reuse verified session/playlist filename ONLY when it refers to the same playing media or was just verified via playlist.json.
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

            # Canonicalize entry under real extensioned media_key when upgrading an extensionless record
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

            # Completed -> clear resume timestamp while keeping remembered tracks
            if _is_completed_position(time_s, length_s) and state in ("playing", "paused", "stopped"):
                record = dict(existing) if isinstance(existing, dict) else {}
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
                existing_path = record.get("path")
                if existing_path and not _is_path_for_media(existing_path, stored_filename, title):
                    record.pop("path", None)
                    existing_path = None
                if resolved_path and _is_path_for_media(resolved_path, stored_filename, title):
                    if not existing_path:
                        record["path"] = resolved_path
                entries[active_key] = record
                _save_history_unlocked(entries)
                _last_disk_flush_by_key[active_key] = time.time()
                return

            if time_s < _MIN_RESUME_TIME_SECONDS and not explicit_track_cmd:
                return

            record = dict(existing) if isinstance(existing, dict) else {}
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
            existing_path = record.get("path")
            if existing_path and not _is_path_for_media(existing_path, stored_filename, title):
                record.pop("path", None)
                existing_path = None
            if resolved_path and _is_path_for_media(resolved_path, stored_filename, title):
                if not existing_path:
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
        subtitle = _clean_stem_for_comparison(stem[m.end():])
        if kind == "se":
            label = f"S{int(m.group(2)):02d}E{int(m.group(3)):02d}"
        elif kind == "nxn":
            label = f"{int(m.group(2))}x{int(m.group(3)):02d}"
        elif kind == "ep":
            label = f"Ep {int(m.group(2))}"
        else:
            label = f"Part {int(m.group(2))}"
        return {"kind": kind, "label": label, "prefix": prefix, "subtitle": subtitle, "raw": raw_token}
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

    norm_curr_path = _norm_path_key(current_path)
    curr_basename = os.path.basename(str(current_name_or_path or "")).strip().lower()
    curr_idx = -1
    if norm_curr_path:
        for i, item in enumerate(playable):
            if _norm_path_key(item["path"]) == norm_curr_path:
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
                if _episodes_compatible(_parse_episode_info(item["name"]), hint_info):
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
    raw_path_component = parsed.path or ""
    if parsed.fragment:
        raw_path_component = f"{raw_path_component}#{parsed.fragment}"
    path_part = urllib.parse.unquote(raw_path_component)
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
                    if ext in PLAYABLE_EPISODE_EXTENSIONS and _episodes_compatible(_parse_episode_info(f), ep_hint):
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
        opened_p = sess.get("opened_path")
        if opened_p and os.path.isfile(opened_p) and (
            (not filename and not title) or _is_path_for_media(opened_p, filename, title)
        ):
            return opened_p
        if lookup_key is not None and sess.get("playlist_uri_checked_key") == lookup_key:
            cached_path = sess.get("playlist_uri_path")
            if cached_path and os.path.isfile(cached_path) and (
                (not filename and not title) or _is_path_for_media(cached_path, filename, title)
            ):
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
        if cand_path and os.path.isfile(cand_path) and _is_path_for_media(cand_path, filename, title):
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
                name_match = any(_episodes_compatible(r_info, hi) for hi in hint_infos)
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
        raw_meta_file = _extract_meta_dict(data).get("filename", "")
        if resume_state is None and not _has_media_extension(raw_meta_file):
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


def _build_history_lookup_index(entries):
    all_records = []
    for key, rec in entries.items():
        if not isinstance(rec, dict):
            continue
        saved_t = int(rec.get("time_seconds") or 0)
        saved_len = int(rec.get("length_seconds") or 0)
        updated_at = float(rec.get("updated_at") or 0.0)
        rec_norm_path = _norm_path_key(rec.get("path") or "")
        rec_name = _normalize_reported_filename(rec.get("filename") or "").lower()
        rec_title = str(rec.get("title") or "").strip().lower()
        all_records.append((key, rec, saved_t, saved_len, updated_at, rec_norm_path, rec_name, rec_title))
    return all_records


def _match_history_for_browse_item(item_name, item_path, indexed_records):
    norm_p = _norm_path_key(item_path)
    clean_name = _normalize_reported_filename(item_name).lower()
    if clean_name in _IGNORED_MEDIA_NAMES:
        clean_name = ""
    stem = os.path.splitext(clean_name)[0].strip() if clean_name else ""
    ep_info = _parse_episode_info(clean_name) if clean_name else None

    candidates = []
    for key, rec, saved_t, saved_len, updated_at, rec_norm_path, rec_name, rec_title in indexed_records:
        score = -1
        if norm_p and rec_norm_path and norm_p == rec_norm_path:
            score = 5
        elif clean_name and rec_name == clean_name:
            score = 4
        elif (clean_name and rec_title == clean_name) or (stem and (rec_name == stem or rec_title == stem)):
            score = 3
        else:
            rec_ep = _parse_episode_info(rec_name or rec_title) if (rec_name or rec_title) else None
            if _episodes_compatible(ep_info, rec_ep):
                score = 2
            elif clean_name and any(
                _names_refer_to_same_media(clean_name, cand)
                for cand in (rec_name, rec_title)
                if cand
            ):
                score = 1
        if score >= 0:
            candidates.append((score, 0, updated_at, key, rec))

    _, best_rec = _pick_preferred_record(candidates)
    return best_rec


def annotate_browse_entries_and_next(folder_dir, files, recent_items, vlc_port=8080):
    """Attach saved resume timestamps onto folder/recent entries and compute folder next_episode."""
    with _history_lock:
        entries = _load_history_unlocked()
        indexed_records = _build_history_lookup_index(entries)

    def _apply_resume_annotation(target_dict, item_name, item_path):
        rec = _match_history_for_browse_item(item_name, item_path, indexed_records)
        if not rec:
            return None
        saved_t = int(rec.get("time_seconds") or 0)
        saved_len = int(rec.get("length_seconds") or 0)
        if saved_t >= _MIN_RESUME_TIME_SECONDS and not _is_completed_position(saved_t, saved_len):
            target_dict["resume_time_seconds"] = saved_t
            if saved_len > 0:
                target_dict["length_seconds"] = saved_len
        return rec

    matched_by_entry_path = {}
    for entry in files or []:
        if not isinstance(entry, dict) or entry.get("entry_type") == "dir":
            continue
        rec = _apply_resume_annotation(entry, entry.get("name") or "", entry.get("path") or "")
        if rec and entry.get("path"):
            matched_by_entry_path[entry["path"]] = rec

    for r in recent_items or []:
        if not isinstance(r, dict) or r.get("media_type") != "file":
            continue
        _apply_resume_annotation(r, r.get("name") or "", r.get("target") or "")

    if not folder_dir or not files:
        return None

    # Prefer active session file in this folder; else latest watched/opened file inside this folder.
    folder_norm = _norm_path_key(folder_dir)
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
            rec = matched_by_entry_path.get(entry.get("path") or "")
            if rec:
                ts = float(rec.get("updated_at") or 0.0)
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
