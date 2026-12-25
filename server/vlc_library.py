# Allowlisted PC media folders, recent media history, file extension classification, and path safety checks.
import os
import threading
import time
import urllib.parse

from server.config import load_settings, notify_web_subscribers, save_settings

VIDEO_EXTENSIONS = frozenset({
    ".mp4", ".mkv", ".avi", ".mov", ".webm", ".wmv", ".m4v", ".ts", ".flv", ".mpg", ".mpeg", ".3gp", ".ogv",
})
AUDIO_EXTENSIONS = frozenset({
    ".mp3", ".flac", ".wav", ".aac", ".ogg", ".m4a", ".opus", ".wma", ".alac",
})
PLAYLIST_EXTENSIONS = frozenset({".m3u", ".m3u8", ".pls"})
SUBTITLE_EXTENSIONS = frozenset({".srt", ".ass", ".ssa", ".sub", ".vtt", ".idx", ".smi"})
MEDIA_EXTENSIONS = VIDEO_EXTENSIONS | AUDIO_EXTENSIONS | PLAYLIST_EXTENSIONS
BROWSEABLE_EXTENSIONS = MEDIA_EXTENSIONS | SUBTITLE_EXTENSIONS
ALLOWED_STREAM_SCHEMES = frozenset({"http", "https", "rtsp", "rtsps", "rtp", "udp", "mms", "mmsh"})
MAX_RECENT_MEDIA_ITEMS = 4

_MEDIA_LIST_LOCK = threading.Lock()
_FOLDER_HEALTH_TTL_SECONDS = 20.0
_FOLDER_HEALTH_MAX_ENTRIES = 1000
_folder_health_cache = {}  # real_path -> (monotonic_ts, stats_dict)


def invalidate_folder_health_cache():
    with _MEDIA_LIST_LOCK:
        _folder_health_cache.clear()


def _scan_folder_health(folder_path, max_entries=_FOLDER_HEALTH_MAX_ENTRIES):
    """Bounded non-blocking walk collecting video/audio/subtitle/playlist counts up to max_entries."""
    exists = os.path.isdir(folder_path)
    if not exists:
        return {
            "exists": False,
            "video_count": 0,
            "audio_count": 0,
            "subtitle_count": 0,
            "playlist_count": 0,
            "dir_count": 0,
            "total_media_count": 0,
            "truncated": False,
        }

    now_mono = time.monotonic()
    with _MEDIA_LIST_LOCK:
        cached = _folder_health_cache.get(folder_path)
        if cached and (now_mono - cached[0]) < _FOLDER_HEALTH_TTL_SECONDS:
            return dict(cached[1])

    video_count = 0
    audio_count = 0
    subtitle_count = 0
    playlist_count = 0
    dir_count = 0
    scanned_entries = 0
    truncated = False

    stack = [folder_path]
    while stack and not truncated:
        cur_dir = stack.pop()
        try:
            with os.scandir(cur_dir) as it:
                for entry in it:
                    if entry.name.startswith("."):
                        continue
                    scanned_entries += 1
                    if scanned_entries > max_entries:
                        truncated = True
                        break
                    try:
                        if entry.is_dir(follow_symlinks=False):
                            dir_count += 1
                            stack.append(entry.path)
                        elif entry.is_file(follow_symlinks=False):
                            _, ext = os.path.splitext(entry.name)
                            ext_lower = ext.lower()
                            if ext_lower in VIDEO_EXTENSIONS:
                                video_count += 1
                            elif ext_lower in AUDIO_EXTENSIONS:
                                audio_count += 1
                            elif ext_lower in SUBTITLE_EXTENSIONS:
                                subtitle_count += 1
                            elif ext_lower in PLAYLIST_EXTENSIONS:
                                playlist_count += 1
                    except OSError:
                        continue
        except OSError:
            continue

    stats = {
        "exists": True,
        "video_count": video_count,
        "audio_count": audio_count,
        "subtitle_count": subtitle_count,
        "playlist_count": playlist_count,
        "dir_count": dir_count,
        "total_media_count": video_count + audio_count + playlist_count,
        "truncated": truncated,
    }
    with _MEDIA_LIST_LOCK:
        _folder_health_cache[folder_path] = (time.monotonic(), stats)
    return dict(stats)


def classify_media_kind(ext):
    norm = str(ext or "").strip().lower()
    if norm and not norm.startswith("."):
        norm = f".{norm}"
    if norm in SUBTITLE_EXTENSIONS:
        return "subtitle"
    if norm in AUDIO_EXTENSIONS:
        return "audio"
    if norm in PLAYLIST_EXTENSIONS:
        return "playlist"
    if norm in VIDEO_EXTENSIONS:
        return "video"
    return "file"


def _path_match_keys(raw_path):
    cleaned = str(raw_path or "").strip().strip('"').strip("'")
    if not cleaned:
        return set()
    keys = {os.path.normcase(cleaned.rstrip("\\/") or cleaned)}
    for fn in (os.path.abspath, os.path.realpath):
        try:
            keys.add(os.path.normcase(fn(cleaned)))
        except (OSError, ValueError) as exc:
            logger.debug("[VLC Library] Failed normalizing path %r via %s: %s", cleaned, fn.__name__, exc)
    return keys


def _normalize_unique_folder_paths(raw_items, exclude_key=None, existing_only=False):
    exclude_keys = (
        set(exclude_key)
        if isinstance(exclude_key, (set, frozenset, list, tuple))
        else ({exclude_key} if exclude_key else set())
    )
    result = []
    seen = set()
    for item in raw_items or []:
        if not isinstance(item, str) or not item.strip():
            continue
        real_p = os.path.realpath(item.strip())
        norm_key = os.path.normcase(real_p)
        if exclude_keys and (norm_key in exclude_keys or bool(_path_match_keys(item) & exclude_keys)):
            continue
        if norm_key in seen:
            continue
        if existing_only and not os.path.isdir(real_p):
            continue
        seen.add(norm_key)
        result.append(real_p)
    return result, seen


def get_allowed_media_folders():
    st = load_settings()
    folders, _ = _normalize_unique_folder_paths(st.get("vlc_media_folders"), existing_only=True)
    return folders


def get_allowed_media_folders_status():
    st = load_settings()
    folders, _ = _normalize_unique_folder_paths(st.get("vlc_media_folders"), existing_only=False)
    statuses = []
    for p in folders:
        health = _scan_folder_health(p)
        health["path"] = p
        statuses.append(health)
    return statuses


def add_allowed_media_folder(raw_path):
    candidate = str(raw_path or "").strip().strip('"').strip("'")
    if not candidate:
        raise ValueError("Folder path cannot be empty.")
    real_p = os.path.realpath(candidate)
    if not os.path.isdir(real_p):
        raise ValueError(f"Directory does not exist on this PC: {candidate}")
    with _MEDIA_LIST_LOCK:
        st = load_settings()
        cleaned, seen = _normalize_unique_folder_paths(st.get("vlc_media_folders"))
        if os.path.normcase(real_p) not in seen:
            cleaned.append(real_p)
        st["vlc_media_folders"] = cleaned
        save_settings(st)
        _folder_health_cache.pop(real_p, None)
    notify_web_subscribers("vlc_folders_changed", {"folders": cleaned})
    return cleaned


def remove_allowed_media_folder(raw_path):
    candidate = str(raw_path or "").strip().strip('"').strip("'")
    if not candidate:
        return get_allowed_media_folders()
    exclude_keys = _path_match_keys(candidate)
    with _MEDIA_LIST_LOCK:
        st = load_settings()
        cleaned, _ = _normalize_unique_folder_paths(st.get("vlc_media_folders"), exclude_key=exclude_keys)
        st["vlc_media_folders"] = cleaned
        save_settings(st)
        _folder_health_cache.clear()
    notify_web_subscribers("vlc_folders_changed", {"folders": cleaned})
    return cleaned


def _resolve_safe_media_path(raw_path, allowed_folders=None):
    """Canonicalize path and guarantee it sits strictly within an allowlisted PC folder."""
    raw_str = str(raw_path or "").strip()
    if not raw_str or "\x00" in raw_str:
        raise PermissionError("Invalid media path.")
    folders = allowed_folders if allowed_folders is not None else get_allowed_media_folders()
    if not folders:
        raise PermissionError("No media folders have been allowlisted in the PC Dashboard yet.")
    real_target = os.path.realpath(raw_str)
    for root in folders:
        real_root = os.path.realpath(root)
        try:
            if os.path.commonpath([real_target, real_root]) == real_root:
                return real_target, real_root
        except ValueError:
            continue
    raise PermissionError("Access denied: path is outside allowlisted PC media folders.")


def get_recent_media():
    st = load_settings()
    allowed = get_allowed_media_folders()
    raw = st.get("vlc_recent_media") or []
    result = []
    for item in raw:
        if not isinstance(item, dict):
            continue
        target = str(item.get("target", "") or "").strip()
        mtype = str(item.get("media_type", "") or "").strip().lower()
        if not target or mtype not in ("file", "stream"):
            continue
        if mtype == "file":
            try:
                real_t, _ = _resolve_safe_media_path(target, allowed_folders=allowed)
                if not os.path.isfile(real_t):
                    continue
                target = real_t
            except PermissionError:
                continue
        result.append(
            {
                "target": target,
                "name": str(item.get("name") or os.path.basename(target) or target),
                "media_type": mtype,
                "played_at": float(item.get("played_at") or 0),
            }
        )
    return result[:MAX_RECENT_MEDIA_ITEMS]


def record_recent_media(target, name, media_type):
    clean_target = str(target or "").strip()
    clean_type = str(media_type or "").strip().lower()
    if not clean_target or clean_type not in ("file", "stream"):
        return
    clean_name = str(name or "").strip() or (os.path.basename(clean_target) if clean_type == "file" else clean_target)
    with _MEDIA_LIST_LOCK:
        st = load_settings()
        existing = [item for item in (st.get("vlc_recent_media") or []) if isinstance(item, dict)]
        filtered = [
            item
            for item in existing
            if not (item.get("target") == clean_target and item.get("media_type") == clean_type)
        ]
        filtered.insert(
            0,
            {
                "target": clean_target,
                "name": clean_name,
                "media_type": clean_type,
                "played_at": time.time(),
            },
        )
        st["vlc_recent_media"] = filtered[:MAX_RECENT_MEDIA_ITEMS]
        save_settings(st)


def remove_recent_media(target=None, media_type=None, clear_all=False):
    clean_target = str(target or "").strip()
    clean_type = str(media_type or "").strip().lower()
    norm_target = os.path.normcase(os.path.realpath(clean_target)) if (clean_target and clean_type == "file") else ""
    with _MEDIA_LIST_LOCK:
        st = load_settings()
        if clear_all:
            st["vlc_recent_media"] = []
        elif clean_target:
            existing = [item for item in (st.get("vlc_recent_media") or []) if isinstance(item, dict)]
            kept = []
            for item in existing:
                item_target = str(item.get("target") or "").strip()
                item_type = str(item.get("media_type") or "").strip().lower()
                type_matches = (not clean_type) or (item_type == clean_type)
                exact_match = item_target == clean_target
                file_match = bool(
                    norm_target
                    and item_type == "file"
                    and os.path.normcase(os.path.realpath(item_target)) == norm_target
                )
                if type_matches and (exact_match or file_match):
                    continue
                kept.append(item)
            st["vlc_recent_media"] = kept[:MAX_RECENT_MEDIA_ITEMS]
        save_settings(st)
    return get_recent_media()


def normalize_stream_url(raw_url):
    url = str(raw_url or "").strip()
    if not url or any(c in url for c in ("\r", "\n", "\x00")):
        raise ValueError("Invalid stream URL.")
    parsed = urllib.parse.urlparse(url)
    scheme = (parsed.scheme or "").lower()
    if scheme not in ALLOWED_STREAM_SCHEMES or not parsed.netloc:
        raise ValueError("Only http(s), rtsp, rtp, udp, and mms stream URLs are allowed.")
    return url
