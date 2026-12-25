# VLC status.json identity and stream metadata extraction helpers.
import re

from server.vlc_episodes import _IGNORED_MEDIA_NAMES, _normalize_reported_filename

_NEAR_START_WINDOW_SECONDS = 45
_RESUME_OFFER_MAX_TIME_SECONDS = 90
_MIN_RESUME_DELTA_SECONDS = 15
_STREAM_KEY_RE = re.compile(r"^stream\s*(\d+)$", re.IGNORECASE)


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
