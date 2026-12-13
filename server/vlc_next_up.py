# Folder scanning, active-file resolution, next-up episode detection, and browse history annotation.
import copy
import os
import time

from server.vlc_episodes import (
    PLAYABLE_EPISODE_EXTENSIONS,
    _IGNORED_MEDIA_NAMES,
    _episodes_compatible,
    _has_media_extension,
    _is_path_for_media,
    _norm_path_key,
    _normalize_reported_filename,
    _parse_episode_info,
    _uri_to_local_path,
    find_next_episode,
    natural_sort_key,
)
from server.vlc_history import (
    _extract_media_identity,
    _extract_meta_dict,
    _get_session_unlocked,
    _session_lock,
    get_active_resume_state,
    record_watch_progress,
    reset_active_playback_session_on_stop_or_offline,
)
from server.vlc_history_store import (
    _MIN_RESUME_TIME_SECONDS,
    _build_history_lookup_index,
    _history_key,
    _history_lock,
    _is_completed_position,
    _load_history_unlocked,
    _lookup_history_record_unlocked,
    _match_history_for_browse_item,
)
from server.vlc_library import (
    _resolve_safe_media_path,
    get_allowed_media_folders,
    get_recent_media,
)

_DIR_CACHE_TTL_SECONDS = 5.0
_FINISHED_NEXT_EPISODE_TTL_SECONDS = 600.0
_MAX_AUTHORIZED_NEXT_PATHS = 64

_dir_scan_cache = {}
_path_resolve_cache = {}
_authorized_next_episode_paths = {}


def reset_next_up_caches_for_tests():
    with _session_lock:
        _dir_scan_cache.clear()
        _path_resolve_cache.clear()
        _authorized_next_episode_paths.clear()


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

    if allow_playlist_lookup and fetch_fn is not None:
        try:
            pl_data, pl_code = fetch_fn("playlist.json", vlc_port=vlc_port, vlc_pass=vlc_pass)
            if pl_code < 400 and isinstance(pl_data, dict):
                from server.vlc_subtitles import _find_current_playlist_uri

                uri = _find_current_playlist_uri(pl_data, filename=filename, title=title)
                local_p = _uri_to_local_path(uri) if uri else None
                if local_p and os.path.isfile(local_p):
                    resolved = os.path.realpath(local_p)
        except Exception:
            resolved = None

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

    if resolved is None and (filename or title):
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
    include_next_episode=True,
):
    if not isinstance(data, dict):
        return data
    if http_reachable:
        next_ep = (
            get_next_episode_for_status(
                vlc_port,
                vlc_pass=vlc_pass,
                data=data,
                fetch_fn=fetch_fn,
                allow_playlist_lookup=allow_playlist_lookup,
            )
            if include_next_episode
            else None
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
