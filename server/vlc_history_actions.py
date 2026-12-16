# VLC resume prompt state queries, clearing, and atomic resume command execution.
import copy
import os
import time

import server.vlc_history_store as _store
from server.vlc_episodes import (
    _IGNORED_MEDIA_NAMES,
    _is_path_for_media,
    _names_refer_to_same_media,
    _norm_path_key,
    _normalize_reported_filename,
)
from server.vlc_history_store import (
    _history_key,
    _history_lock,
    _load_history_unlocked,
    _lookup_history_record_unlocked,
    _save_history_unlocked,
)
from server.vlc_payload_utils import (
    _MIN_RESUME_DELTA_SECONDS,
    _RESUME_OFFER_MAX_TIME_SECONDS,
    _extract_media_identity,
    _near_start_limit,
)


def get_active_resume_state(vlc_port, data=None):
    import server.vlc_history as hist

    if isinstance(data, dict):
        filename, _, length_s, time_s, state, _, _ = _extract_media_identity(data)
        media_key = _history_key(filename, length_s)
    else:
        media_key = None
        length_s = 0
        time_s = 0
        state = "stopped"

    with hist._session_lock:
        sess = hist._get_session_unlocked(vlc_port)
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
    import server.vlc_history as hist

    with hist._session_lock:
        sess = hist._get_session_unlocked(vlc_port)
        media_key = sess.get("media_key")
        if media_key:
            sess["dismissed_resume_key"] = media_key
        sess["awaiting_resume_key"] = None
        sess["resume_candidate"] = None


def clear_resume_entry(target="", filename="", title="", vlc_port=8080):
    """Delete saved watch-history resume records matching a file path, filename, or title."""
    import server.vlc_history as hist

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

    with hist._session_lock:
        for port_key, sess in hist._session_state_by_port.items():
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
    import server.vlc_history as hist

    with hist._session_lock:
        sess = hist._get_session_unlocked(vlc_port)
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
    import server.vlc_history as hist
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
        hist.record_watch_progress(vlc_port, data, force_flush=True, explicit_track_cmd=True)
    return data, code
