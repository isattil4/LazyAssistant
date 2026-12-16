# Pure VLC state payload parsing, clamping, stream signature, and rate helpers.
import re

_CROP_CYCLE_LABELS = ("Default", "16:10", "16:9", "4:3", "1.85:1", "2.21:1", "2.35:1", "2.39:1", "5:3", "5:4", "1:1")
_VALID_REPEAT_MODES = ("off", "queue", "one")
_STREAM_KEY_RE = re.compile(r"^stream\s*(\d+)$", re.IGNORECASE)


def _clamp_delay_ms(ms_val):
    return max(-10000, min(10000, int(ms_val)))


def _clamp_sub_scale(scale_val):
    return max(10, min(500, int(scale_val)))


def _normalize_aspect_ratio(raw_val):
    cleaned = str(raw_val or "").strip()
    return "default" if cleaned.lower() in ("", "default", "reset", "none", "0:0") else cleaned


def _vlc_media_key(data):
    if not isinstance(data, dict):
        return ("", "", 0)
    meta = data.get("information", {}).get("category", {}).get("meta", {})
    if not isinstance(meta, dict):
        meta = {}
    filename = str(meta.get("filename", "") or "")
    title = str(meta.get("title", "") or data.get("title", "") or "")
    try:
        length = int(data.get("length", 0) or 0)
    except Exception:
        length = 0
    return (filename, title, length)


def _vlc_stream_signature(data):
    """Return a deterministic signature of all Stream categories and selection flags."""
    if not isinstance(data, dict):
        return ()
    categories = data.get("information", {}).get("category", {})
    if not isinstance(categories, dict):
        return ()
    sig_items = []
    for cat_name, cat_val in categories.items():
        if not isinstance(cat_val, dict):
            continue
        cat_lower = str(cat_name).strip().lower()
        is_stream = cat_lower.startswith("stream")
        pairs = []
        for k, v in cat_val.items():
            k_lower = str(k).strip().lower()
            if not is_stream and k_lower in ("type", "selected", "language", "codec"):
                is_stream = True
            pairs.append((k_lower, str(v).strip()))
        if not is_stream:
            continue
        pairs.sort()
        sig_items.append((cat_lower, tuple(pairs)))
    sig_items.sort(key=lambda item: item[0])
    return tuple(sig_items)


def _extract_vlc_subtitle_streams(data):
    """Extract ordered subtitle stream entries from VLC status.json information.category."""
    if not isinstance(data, dict):
        return []
    categories = data.get("information", {}).get("category", {})
    if not isinstance(categories, dict):
        return []

    parsed = []
    for cat_key, cat_val in categories.items():
        if not isinstance(cat_val, dict):
            continue
        match = _STREAM_KEY_RE.match(str(cat_key).strip())
        if not match or str(cat_val.get("Type", "") or "").strip().lower() != "subtitle":
            continue
        stream_num = int(match.group(1))
        raw_id = cat_val.get("id", cat_val.get("track_id", cat_val.get("es_id")))
        try:
            stream_id = int(raw_id) if raw_id is not None and str(raw_id).strip() != "" else stream_num
        except Exception:
            stream_id = stream_num
        selected_raw = str(cat_val.get("selected", cat_val.get("active", "")) or "").strip().lower()
        parsed.append({
            "key": cat_key,
            "stream_num": stream_num,
            "id": stream_id,
            "selected": selected_raw in ("true", "yes", "1", "active", "selected"),
            "description": str(cat_val.get("Description", "") or ""),
            "language": str(cat_val.get("Language", "") or ""),
        })
    parsed.sort(key=lambda item: item["stream_num"])
    return parsed


def _parse_vlc_rate(data):
    if not isinstance(data, dict) or "rate" not in data or data["rate"] is None:
        return None
    try:
        return float(data["rate"])
    except Exception:
        return None


def _is_non_normal_rate(data):
    rate = _parse_vlc_rate(data)
    return rate is not None and rate > 0.0 and abs(rate - 1.0) > 0.01
