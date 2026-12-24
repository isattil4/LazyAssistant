# Shared VLC SSE polling broker per (port, password) so N clients share 1 persistent VLC connection.
import http.client
import json
import queue
import sys
import threading
import time

from server.config import logger, runtime_state
from server.vlc_desktop import (
    attach_vlc_instance_metadata,
    check_vlc_installed,
    get_vlc_instance_info,
)
from server.vlc_end_action import (
    _evaluate_vlc_end_action,
    attach_vlc_end_action_metadata,
    get_vlc_end_action_state,
    is_vlc_end_action_armed_for_port,
)
from server.vlc_history import (
    _is_completed_position,
    attach_resume_and_next_metadata,
    record_watch_progress,
)
from server.vlc_state import (
    _apply_vlc_runtime_state,
    _fetch_vlc_http,
    _vlc_stream_signature,
    ensure_vlc_normal_rate,
)


def _vlc_facade(attr_name, fallback):
    """Resolve VLC helpers via server.vlc so test monkeypatches against server.vlc.* always apply."""
    mod = sys.modules.get("server.vlc")
    return getattr(mod, attr_name, fallback) if mod is not None else fallback


def _extract_end_action_sig(end_action):
    if not isinstance(end_action, dict):
        return (None, None, None, None, None)
    return (
        end_action.get("armed"),
        end_action.get("action"),
        end_action.get("mode"),
        end_action.get("countdown_remaining"),
        end_action.get("warning"),
    )


def _poll_vlc_http_conn(conn, vlc_port, vlc_pass, timeout=2.5):
    """Ensure a dedicated polling connection, fetch status.json, and drop on 502."""
    if conn is None:
        conn = http.client.HTTPConnection("127.0.0.1", int(vlc_port), timeout=timeout)
    fetch_fn = _vlc_facade("_fetch_vlc_http", _fetch_vlc_http)
    data, code = fetch_fn("status.json", vlc_port=vlc_port, vlc_pass=vlc_pass, conn=conn)
    if code == 502:
        try:
            conn.close()
        except Exception:
            pass
        conn = None
    return conn, data, code


class VlcEventBroker:
    """Shared VLC poller per (port, password) so N SSE clients share 1 persistent socket to VLC."""

    def __init__(self):
        self._lock = threading.Lock()
        self._channels = {}

    def _ensure_channel_unlocked(self, vlc_port, vlc_pass):
        key = (int(vlc_port), str(vlc_pass or ""))
        ch = self._channels.get(key)
        if ch is None:
            ch = {
                "subscribers": [],
                "last_snapshot": None,
                "running": True,
                "wake_event": threading.Event(),
                "http_reachable": None,
                "http_probe_ts": 0.0,
            }
            self._channels[key] = ch
            t = threading.Thread(target=self._poll_loop, args=(key, ch), daemon=True)
            ch["thread"] = t
            t.start()
        return key, ch

    def ensure_watching(self, vlc_port, vlc_pass=""):
        with self._lock:
            _, ch = self._ensure_channel_unlocked(vlc_port, vlc_pass)
            ch["wake_event"].set()

    def cleanup_unsubscribed_for_port(self, vlc_port):
        target_port = int(vlc_port)
        armed_fn = _vlc_facade("is_vlc_end_action_armed_for_port", is_vlc_end_action_armed_for_port)
        with self._lock:
            for (port, _), ch in list(self._channels.items()):
                if port == target_port:
                    if not ch["subscribers"] and not armed_fn(port):
                        ch["running"] = False
                        self._channels.pop((port, _), None)
                    ch["wake_event"].set()

    def subscribe(self, vlc_port, vlc_pass):
        q = queue.Queue(maxsize=25)
        with self._lock:
            key, ch = self._ensure_channel_unlocked(vlc_port, vlc_pass)
            ch["subscribers"].append(q)
            last_snap = ch.get("last_snapshot")
        if last_snap is not None:
            try:
                q.put_nowait(last_snap)
            except Exception:
                pass
        return key, q

    def unsubscribe(self, key, q):
        armed_fn = _vlc_facade("is_vlc_end_action_armed_for_port", is_vlc_end_action_armed_for_port)
        with self._lock:
            ch = self._channels.get(key)
            if not ch:
                return
            if q in ch["subscribers"]:
                ch["subscribers"].remove(q)
            if not ch["subscribers"] and not armed_fn(key[0]):
                ch["running"] = False
                ch["wake_event"].set()
                self._channels.pop(key, None)

    def has_active_poller(self, vlc_port):
        target_port = int(vlc_port)
        with self._lock:
            return any(
                port == target_port and bool(ch.get("running"))
                for (port, _), ch in self._channels.items()
            )

    def get_cached_http_status(self, vlc_port, max_age=2.5):
        target_port = int(vlc_port)
        now = time.time()
        with self._lock:
            for (port, _), ch in self._channels.items():
                if port == target_port and bool(ch.get("running")):
                    reachable = ch.get("http_reachable")
                    ts = float(ch.get("http_probe_ts") or 0.0)
                    if reachable is not None and (now - ts) <= max_age:
                        return bool(reachable)
        return None

    def notify_command(self, vlc_port, vlc_pass=""):
        target_port = int(vlc_port)
        with self._lock:
            for (port, _), ch in self._channels.items():
                if port == target_port:
                    ch["wake_event"].set()

    def wake_all_subscribers(self):
        with self._lock:
            subs = [sq for ch in self._channels.values() for sq in ch["subscribers"]]
        for sq in subs:
            try:
                sq.put_nowait(None)
            except Exception:
                pass

    def _broadcast(self, ch, json_str):
        with self._lock:
            ch["last_snapshot"] = json_str
            subs = list(ch["subscribers"])
        for sq in subs:
            try:
                sq.put_nowait(json_str)
            except queue.Full:
                try:
                    sq.get_nowait()
                    sq.put_nowait(json_str)
                except Exception:
                    pass
            except Exception:
                pass

    def _poll_loop(self, key, ch):
        vlc_port, vlc_pass = key
        last_state = None
        last_title = None
        last_filename = None
        last_length = None
        last_time = -1
        last_volume = -1
        last_rate = None
        last_audio = None
        last_sub = None
        last_sub_scale = None
        last_stream_sig = None
        last_instance_count = None
        last_instance_warning = None
        last_random = None
        last_repeat = None
        last_loop = None
        last_artwork = None
        last_av_tools_sig = None
        last_end_action_sig = None
        last_resume_sig = None
        last_next_ep_sig = None
        last_push_time = 0.0
        cached_next_ep = None
        cached_next_ep_valid = False
        cached_next_ep_ts = 0.0
        cached_next_ep_finished = False
        offline_streak = 0
        conn = None

        armed_fn = _vlc_facade("is_vlc_end_action_armed_for_port", is_vlc_end_action_armed_for_port)
        poll_fn = _vlc_facade("_poll_vlc_http_conn", _poll_vlc_http_conn)
        fetch_fn = _vlc_facade("_fetch_vlc_http", _fetch_vlc_http)
        ensure_rate_fn = _vlc_facade("ensure_vlc_normal_rate", ensure_vlc_normal_rate)
        apply_runtime_fn = _vlc_facade("_apply_vlc_runtime_state", _apply_vlc_runtime_state)
        attach_instance_fn = _vlc_facade("attach_vlc_instance_metadata", attach_vlc_instance_metadata)
        evaluate_end_action_fn = _vlc_facade("_evaluate_vlc_end_action", _evaluate_vlc_end_action)
        attach_end_action_fn = _vlc_facade("attach_vlc_end_action_metadata", attach_vlc_end_action_metadata)
        stream_sig_fn = _vlc_facade("_vlc_stream_signature", _vlc_stream_signature)
        record_watch_fn = _vlc_facade("record_watch_progress", record_watch_progress)
        is_completed_fn = _vlc_facade("_is_completed_position", _is_completed_position)
        attach_resume_next_fn = _vlc_facade("attach_resume_and_next_metadata", attach_resume_and_next_metadata)
        get_instance_info_fn = _vlc_facade("get_vlc_instance_info", get_vlc_instance_info)
        get_end_action_state_fn = _vlc_facade("get_vlc_end_action_state", get_vlc_end_action_state)
        check_installed_fn = _vlc_facade("check_vlc_installed", check_vlc_installed)

        try:
            while not runtime_state.shutdown_event.is_set():
                with self._lock:
                    keep_alive = bool(ch["subscribers"]) or armed_fn(vlc_port)
                    if not ch["running"] or not keep_alive:
                        ch["running"] = False
                        self._channels.pop(key, None)
                        break

                now = time.time()
                conn, data, code = poll_fn(conn, vlc_port, vlc_pass, timeout=2.5)

                if code == 200 and isinstance(data, dict):
                    with self._lock:
                        ch["http_reachable"] = True
                        ch["http_probe_ts"] = now
                    offline_streak = 0
                    data = ensure_rate_fn(
                        vlc_port,
                        vlc_pass,
                        data,
                        fetch_fn=fetch_fn,
                        conn=conn,
                    )
                    apply_runtime_fn(vlc_port, data)
                    attach_instance_fn(
                        data, vlc_port=vlc_port, http_reachable=True
                    )
                    evaluate_end_action_fn(
                        vlc_port, vlc_pass, data, code, dispatch_countdown=True
                    )
                    attach_end_action_fn(data)
                    curr_state = data.get("state")
                    meta_obj = data.get("information", {}).get("category", {}).get("meta", {})
                    if not isinstance(meta_obj, dict):
                        meta_obj = {}
                    curr_title = meta_obj.get("title") or data.get("title")
                    curr_filename = str(meta_obj.get("filename", "") or "")
                    curr_length = data.get("length", 0)
                    curr_time = data.get("time", 0)
                    curr_vol = data.get("volume", 0)
                    curr_rate = data.get("rate")
                    curr_audio = data.get("audio_track")
                    curr_sub = data.get("subtitle_track")
                    curr_sub_scale = data.get("sub_text_scale")
                    curr_stream_sig = stream_sig_fn(data)
                    curr_instance_count = data.get("vlc_instance_count", 0)
                    curr_instance_warning = data.get("vlc_instance_warning", "")
                    curr_random = bool(data.get("random", False))
                    curr_repeat = bool(data.get("repeat", False))
                    curr_loop = bool(data.get("loop", False))
                    curr_artwork = str(meta_obj.get("artwork_url", "") or data.get("artwork_url", "") or "")
                    curr_av_tools_sig = (
                        data.get("audio_delay_ms"),
                        data.get("subtitle_delay_ms"),
                        data.get("aspect_ratio"),
                        data.get("crop_ratio"),
                    )
                    curr_end_action = data.get("end_action") or {}
                    curr_end_action_sig = _extract_end_action_sig(curr_end_action)

                    elapsed = now - last_push_time if last_push_time > 0 else 0
                    expected_time = (last_time + int(elapsed)) if last_state == "playing" else last_time
                    time_jump = abs(curr_time - expected_time) >= 3 if last_time >= 0 else True

                    state_changed = curr_state != last_state
                    track_changed = (
                        curr_title != last_title
                        or curr_filename != last_filename
                        or curr_length != last_length
                        or curr_artwork != last_artwork
                    )
                    vol_changed = curr_vol != last_volume
                    rate_changed = curr_rate != last_rate
                    streams_changed = (
                        curr_audio != last_audio
                        or curr_sub != last_sub
                        or curr_sub_scale != last_sub_scale
                        or curr_stream_sig != last_stream_sig
                        or curr_av_tools_sig != last_av_tools_sig
                    )
                    instances_changed = (
                        curr_instance_count != last_instance_count
                        or curr_instance_warning != last_instance_warning
                    )
                    end_action_changed = (
                        curr_random != last_random
                        or curr_repeat != last_repeat
                        or curr_loop != last_loop
                        or curr_end_action_sig != last_end_action_sig
                    )
                    first_push = last_push_time == 0.0

                    record_watch_fn(
                        vlc_port,
                        data,
                        force_flush=(state_changed or track_changed or streams_changed or time_jump),
                    )
                    curr_finished_flag = (
                        is_completed_fn(curr_time, curr_length)
                        and curr_state != "playing"
                    )
                    next_ep_recheck_due = (
                        first_push
                        or state_changed
                        or track_changed
                        or not cached_next_ep_valid
                        or curr_finished_flag != cached_next_ep_finished
                        or (now - cached_next_ep_ts) >= 5.0
                    )
                    attach_resume_next_fn(
                        data,
                        vlc_port=vlc_port,
                        http_reachable=True,
                        vlc_pass=vlc_pass,
                        fetch_fn=fetch_fn,
                        include_next_episode=next_ep_recheck_due,
                    )
                    if next_ep_recheck_due:
                        cached_next_ep = data.get("next_episode")
                        cached_next_ep_valid = True
                        cached_next_ep_ts = now
                        cached_next_ep_finished = curr_finished_flag
                    elif cached_next_ep is not None and "next_episode" not in data:
                        data["next_episode"] = dict(cached_next_ep)
                    curr_resume = data.get("resume_state") or {}
                    curr_resume_sig = (
                        curr_resume.get("filename"),
                        curr_resume.get("time_seconds"),
                        curr_resume.get("audio_track_id"),
                        curr_resume.get("subtitle_track_id"),
                    )
                    curr_next_ep = data.get("next_episode") or {}
                    curr_next_ep_sig = (
                        curr_next_ep.get("path"),
                        curr_next_ep.get("is_finished"),
                    )
                    history_changed = (
                        curr_resume_sig != last_resume_sig
                        or curr_next_ep_sig != last_next_ep_sig
                    )

                    if (
                        first_push
                        or state_changed
                        or track_changed
                        or vol_changed
                        or rate_changed
                        or streams_changed
                        or instances_changed
                        or end_action_changed
                        or history_changed
                        or time_jump
                    ):
                        last_state = curr_state
                        last_title = curr_title
                        last_filename = curr_filename
                        last_length = curr_length
                        last_time = curr_time
                        last_volume = curr_vol
                        last_rate = curr_rate
                        last_audio = curr_audio
                        last_sub = curr_sub
                        last_sub_scale = curr_sub_scale
                        last_stream_sig = curr_stream_sig
                        last_av_tools_sig = curr_av_tools_sig
                        last_instance_count = curr_instance_count
                        last_instance_warning = curr_instance_warning
                        last_random = curr_random
                        last_repeat = curr_repeat
                        last_loop = curr_loop
                        last_artwork = curr_artwork
                        last_end_action_sig = curr_end_action_sig
                        last_resume_sig = curr_resume_sig
                        last_next_ep_sig = curr_next_ep_sig
                        last_push_time = now
                        self._broadcast(ch, json.dumps(data, separators=(",", ":")))
                else:
                    with self._lock:
                        ch["http_reachable"] = False
                        ch["http_probe_ts"] = now
                    inst_info = get_instance_info_fn(
                        vlc_port=vlc_port, http_reachable=False
                    )
                    curr_instance_count = inst_info["vlc_instance_count"]
                    curr_instance_warning = inst_info["vlc_instance_warning"]
                    curr_end_action = get_end_action_state_fn()
                    curr_end_action_sig = _extract_end_action_sig(curr_end_action)
                    err_dict = {
                        "state": "stopped",
                        "time": 0,
                        "length": 0,
                        "volume": 0,
                        "vlc_offline": True,
                        "vlc_installed": check_installed_fn(),
                        "vlc_port": inst_info["vlc_port"],
                        "vlc_instance_count": curr_instance_count,
                        "end_action": curr_end_action,
                    }
                    cached_next_ep = None
                    cached_next_ep_valid = False
                    cached_next_ep_ts = 0.0
                    cached_next_ep_finished = False
                    attach_resume_next_fn(
                        err_dict, vlc_port=vlc_port, http_reachable=False
                    )
                    curr_next_ep = err_dict.get("next_episode") or {}
                    curr_next_ep_sig = (curr_next_ep.get("path"), curr_next_ep.get("is_finished"))
                    if (
                        last_state != "offline"
                        or curr_instance_count != last_instance_count
                        or curr_instance_warning != last_instance_warning
                        or curr_end_action_sig != last_end_action_sig
                        or curr_next_ep_sig != last_next_ep_sig
                    ):
                        last_state = "offline"
                        last_time = -1
                        last_rate = None
                        last_instance_count = curr_instance_count
                        last_instance_warning = curr_instance_warning
                        last_end_action_sig = curr_end_action_sig
                        last_resume_sig = ()
                        last_next_ep_sig = curr_next_ep_sig
                        last_push_time = now
                        err_msg = data.get("error", "VLC not reachable") if isinstance(data, dict) else "VLC not reachable"
                        err_dict["error"] = curr_instance_warning or err_msg
                        if curr_instance_warning:
                            err_dict["vlc_instance_warning"] = curr_instance_warning
                        self._broadcast(ch, json.dumps(err_dict, separators=(",", ":")))
                    offline_streak += 1

                wait_timeout = 0.5 if offline_streak == 0 else min(2.0, 0.5 * (2 ** min(offline_streak, 2)))
                if ch["wake_event"].wait(timeout=wait_timeout):
                    offline_streak = 0
                ch["wake_event"].clear()
        finally:
            if conn is not None:
                try:
                    conn.close()
                except Exception as exc:
                    logger.debug("[VLC Broker] Failed closing polling connection cleanly: %s", exc)


vlc_event_broker = VlcEventBroker()
