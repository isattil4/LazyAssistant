# Watch-history JSON persistence, O(K) 300KB size pruning, and cached indexed record lookups.
import json
import os
import tempfile
import threading
import time

from server.vlc_episodes import (
    _IGNORED_MEDIA_NAMES,
    _episodes_compatible,
    _is_path_for_media,
    _names_refer_to_same_media,
    _norm_path_key,
    _normalize_reported_filename,
    _parse_episode_info,
)

MAX_WATCH_HISTORY_ITEMS = 500
MAX_WATCH_HISTORY_FILE_BYTES = 300 * 1024
_HISTORY_PRUNE_HEADROOM_BYTES = 270 * 1024
_MIN_TRACKED_DURATION_SECONDS = 30
_MIN_RESUME_TIME_SECONDS = 10
_COMPLETION_FRACTION = 0.95
_COMPLETION_TAIL_SECONDS = 15
_DISK_FLUSH_INTERVAL_SECONDS = 5.0

_history_lock = threading.RLock()
_history_cache = None
_history_cache_path = None
_history_cache_mtime = None
_history_dirty = False
_history_revision = 0
_history_index_cache = None  # (entries_obj_id, revision, indexed_records)
_last_disk_flush_by_key = {}

_EMPTY_ENTRIES_BYTES = len(json.dumps({"entries": {}}, indent=2).encode("utf-8"))


def _invalidate_history_index_unlocked():
    global _history_revision, _history_index_cache
    _history_revision += 1
    _history_index_cache = None


def _is_completed_position(time_s, length_s):
    if length_s < _MIN_TRACKED_DURATION_SECONDS:
        return False
    tail_cutoff = min(
        int(length_s * _COMPLETION_FRACTION),
        max(int(length_s * 0.90), length_s - _COMPLETION_TAIL_SECONDS),
    )
    return time_s >= tail_cutoff


def _is_active_resume_record(rec, fallback_length=0):
    if not isinstance(rec, dict):
        return False
    try:
        rec_time = int(rec.get("time_seconds") or 0)
        rec_len = int(rec.get("length_seconds") or fallback_length or 0)
    except Exception:
        return False
    return rec_time >= _MIN_RESUME_TIME_SECONDS and not _is_completed_position(rec_time, rec_len)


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


def _estimate_history_bytes(entries):
    try:
        return len(json.dumps({"version": 1, "entries": entries}, indent=2).encode("utf-8"))
    except Exception:
        return 0


def _estimate_entry_byte_delta(key, rec):
    try:
        chunk_bytes = len(json.dumps({"entries": {key: rec}}, indent=2).encode("utf-8"))
        # Account for indent/comma inside "entries" map (~2 bytes + 2 spaces per line)
        return max(16, chunk_bytes - _EMPTY_ENTRIES_BYTES + 2)
    except Exception:
        return 128


def _prune_entries_to_size_limit(
    entries,
    max_bytes=MAX_WATCH_HISTORY_FILE_BYTES,
    target_bytes=_HISTORY_PRUNE_HEADROOM_BYTES,
):
    """Ensure the watch history dictionary stays strictly within the disk size limit in O(K) time."""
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

    cur_bytes = _estimate_history_bytes(cleaned)
    if cur_bytes <= max_bytes:
        return cleaned

    completed_items = []
    unfinished_items = []
    for k, rec in cleaned.items():
        t_sec = int(rec.get("time_seconds") or 0)
        l_sec = int(rec.get("length_seconds") or 0)
        up_at = float(rec.get("updated_at") or 0.0)
        delta_b = _estimate_entry_byte_delta(k, rec)
        item = (k, up_at, delta_b)
        if t_sec == 0 or _is_completed_position(t_sec, l_sec):
            completed_items.append(item)
        else:
            unfinished_items.append(item)

    completed_items.sort(key=lambda item: item[1])
    unfinished_items.sort(key=lambda item: item[1])

    pruned = dict(cleaned)
    est_bytes = cur_bytes

    def _pop_until_under(queue_items, limit_bytes):
        nonlocal est_bytes
        idx = 0
        while idx < len(queue_items) and est_bytes > limit_bytes:
            key, _, delta_b = queue_items[idx]
            idx += 1
            if key in pruned:
                pruned.pop(key, None)
                est_bytes -= delta_b
        return idx

    comp_idx = _pop_until_under(completed_items, target_bytes)
    unfin_idx = 0
    if est_bytes > target_bytes:
        unfin_idx = _pop_until_under(unfinished_items, target_bytes)

    # Single exact verification pass (and at most 1-2 corrective pops if estimate drifted slightly)
    actual_bytes = _estimate_history_bytes(pruned)
    while actual_bytes > target_bytes and comp_idx < len(completed_items):
        key, _, _ = completed_items[comp_idx]
        comp_idx += 1
        pruned.pop(key, None)
        actual_bytes = _estimate_history_bytes(pruned)
    while actual_bytes > target_bytes and unfin_idx < len(unfinished_items):
        key, _, _ = unfinished_items[unfin_idx]
        unfin_idx += 1
        pruned.pop(key, None)
        actual_bytes = _estimate_history_bytes(pruned)

    return pruned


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
        _invalidate_history_index_unlocked()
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
        _invalidate_history_index_unlocked()
        return _history_cache
    except Exception:
        _history_cache = {}
        _history_cache_path = path
        _history_cache_mtime = None
        _history_dirty = False
        _invalidate_history_index_unlocked()
        return _history_cache


def _save_history_unlocked(entries):
    global _history_cache, _history_cache_path, _history_cache_mtime, _history_dirty
    path = _history_file_path()
    entries = _prune_entries_to_size_limit(entries)
    _atomic_write_json(path, {"version": 1, "entries": entries})
    _history_cache = entries
    _history_cache_path = path
    _history_dirty = False
    _invalidate_history_index_unlocked()
    try:
        _history_cache_mtime = os.path.getmtime(path)
    except OSError:
        _history_cache_mtime = time.time()


def flush_pending_watch_history():
    """Write any dirty in-memory watch history updates to disk immediately."""
    with _history_lock:
        if _history_dirty and isinstance(_history_cache, dict):
            _save_history_unlocked(_history_cache)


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


def _build_history_lookup_index(entries):
    """Build (and cache for active store) normalized path, filename, and parsed episode metadata per history entry."""
    global _history_index_cache
    if entries is _history_cache and _history_index_cache is not None:
        cached_id, cached_rev, cached_records = _history_index_cache
        if cached_id == id(entries) and cached_rev == _history_revision:
            return cached_records

    all_records = []
    for key, rec in entries.items():
        if not isinstance(rec, dict):
            continue
        try:
            saved_t = int(rec.get("time_seconds") or 0)
        except Exception:
            saved_t = 0
        try:
            saved_len = int(rec.get("length_seconds") or 0)
        except Exception:
            saved_len = 0
        updated_at = float(rec.get("updated_at") or 0.0)
        rec_norm_path = _norm_path_key(rec.get("path") or "")
        rec_raw_name = _normalize_reported_filename(rec.get("filename") or "")
        rec_name = rec_raw_name.lower() if rec_raw_name.lower() not in _IGNORED_MEDIA_NAMES else ""
        rec_raw_title = str(rec.get("title") or "").strip()
        rec_title = rec_raw_title.lower() if rec_raw_title.lower() not in _IGNORED_MEDIA_NAMES else ""

        rec_ep_infos = []
        base_path = os.path.basename(rec_norm_path) if rec_norm_path else ""
        for r_hint in (rec_raw_name, rec_raw_title, base_path):
            if r_hint and r_hint.strip().lower() not in _IGNORED_MEDIA_NAMES:
                r_ep = _parse_episode_info(r_hint)
                if r_ep:
                    rec_ep_infos.append(r_ep)
        primary_ep = rec_ep_infos[0] if rec_ep_infos else None
        all_records.append((
            key,
            rec,
            saved_t,
            saved_len,
            updated_at,
            rec_norm_path,
            rec_name,
            rec_title,
            tuple(rec_ep_infos),
            primary_ep,
            rec_raw_name,
            rec_raw_title,
            base_path,
        ))

    if entries is _history_cache:
        _history_index_cache = (id(entries), _history_revision, all_records)
    return all_records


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

    query_base_path = os.path.basename(norm_path) if norm_path else ""
    query_ep_infos = []
    for cand_hint in (norm_filename, title, query_base_path):
        if cand_hint and cand_hint.strip().lower() not in _IGNORED_MEDIA_NAMES:
            info = _parse_episode_info(cand_hint)
            if info:
                query_ep_infos.append(info)

    indexed_records = _build_history_lookup_index(entries)
    candidates = []
    q_hints = tuple(h for h in (norm_filename, title, query_base_path) if h)

    for (
        key,
        rec,
        _saved_t,
        rec_len,
        updated_at,
        rec_norm_path,
        rec_fname_lower,
        rec_title_lower,
        rec_ep_infos,
        _primary_ep,
        rec_fname,
        rec_title,
        rec_base_path,
    ) in indexed_records:
        if length_seconds >= _MIN_TRACKED_DURATION_SECONDS and rec_len >= _MIN_TRACKED_DURATION_SECONDS:
            if abs(rec_len - length_seconds) > 2:
                continue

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
            if any(_episodes_compatible(rec_ep, q_ep) for rec_ep in rec_ep_infos for q_ep in query_ep_infos):
                score = 2

        if score < 0 and (length_seconds < _MIN_TRACKED_DURATION_SECONDS or rec_len >= _MIN_TRACKED_DURATION_SECONDS):
            r_hints = (rec_fname, rec_title, rec_base_path)
            if any(
                _names_refer_to_same_media(q_hint, r_hint)
                for q_hint in q_hints
                for r_hint in r_hints
                if r_hint
            ):
                score = 1

        if score < 0:
            continue
        exact_bonus = 1 if (exact_key and key == exact_key) else 0
        candidates.append((score, exact_bonus, updated_at, key, rec))

    return _pick_preferred_record(candidates)


def _match_history_for_browse_item(item_name, item_path, indexed_records):
    norm_p = _norm_path_key(item_path)
    clean_name = _normalize_reported_filename(item_name).lower()
    if clean_name in _IGNORED_MEDIA_NAMES:
        clean_name = ""
    stem = os.path.splitext(clean_name)[0].strip() if clean_name else ""
    ep_info = _parse_episode_info(clean_name) if clean_name else None

    candidates = []
    for (
        key,
        rec,
        _saved_t,
        _saved_len,
        updated_at,
        rec_norm_path,
        rec_name,
        rec_title,
        _rec_ep_infos,
        rec_primary_ep,
        _rec_raw_name,
        _rec_raw_title,
        _rec_base_path,
    ) in indexed_records:
        score = -1
        if norm_p and rec_norm_path and norm_p == rec_norm_path:
            score = 5
        elif clean_name and rec_name == clean_name:
            score = 4
        elif (clean_name and rec_title == clean_name) or (stem and (rec_name == stem or rec_title == stem)):
            score = 3
        elif ep_info and rec_primary_ep and _episodes_compatible(ep_info, rec_primary_ep):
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


def _apply_verified_record_path(record, filename, title, resolved_path):
    """Remove any mismatched path on record and attach resolved_path only when verified for this media."""
    existing_path = record.get("path")
    if existing_path and not _is_path_for_media(existing_path, filename, title):
        record.pop("path", None)
        existing_path = None
    if resolved_path and _is_path_for_media(resolved_path, filename, title):
        if not existing_path:
            record["path"] = resolved_path


def _upsert_history_record_unlocked(
    entries,
    active_key,
    record,
    filename,
    title,
    resolved_path,
    flush_to_disk=False,
):
    global _history_dirty
    _apply_verified_record_path(record, filename, title, resolved_path)
    now = time.time()
    record["updated_at"] = now
    entries[active_key] = record
    _history_dirty = True
    _invalidate_history_index_unlocked()
    if flush_to_disk:
        _save_history_unlocked(entries)
        _last_disk_flush_by_key[active_key] = now
    return now


def reset_history_store_caches_for_tests():
    global _history_cache, _history_cache_path, _history_cache_mtime, _history_dirty
    with _history_lock:
        _history_cache = None
        _history_cache_path = None
        _history_cache_mtime = None
        _history_dirty = False
        _invalidate_history_index_unlocked()
        _last_disk_flush_by_key.clear()
