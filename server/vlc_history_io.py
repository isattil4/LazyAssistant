# Watch-history JSON persistence primitives, O(K) 300KB size pruning, and record predicates.
import json
import os
import tempfile
import time

from server.vlc_episodes import _IGNORED_MEDIA_NAMES, _is_path_for_media

MAX_WATCH_HISTORY_ITEMS = 500
MAX_WATCH_HISTORY_FILE_BYTES = 300 * 1024
_HISTORY_PRUNE_HEADROOM_BYTES = 270 * 1024
_MIN_TRACKED_DURATION_SECONDS = 30
_MIN_RESUME_TIME_SECONDS = 10
_COMPLETION_FRACTION = 0.95
_COMPLETION_TAIL_SECONDS = 15
_DISK_FLUSH_INTERVAL_SECONDS = 5.0

_EMPTY_ENTRIES_BYTES = len(json.dumps({"entries": {}}, indent=2).encode("utf-8"))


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
