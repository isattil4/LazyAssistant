# Mobile VLC REST and SSE routes, media browser/subtitle actions, and end-of-playback power scheduling.
import queue

from flask import Response, jsonify, request, stream_with_context

from server.auth import require_admin
from server.config import runtime_state
from server.vlc import (
    _execute_vlc_aspect_ratio,
    _execute_vlc_crop_reset,
    _execute_vlc_delay_ms,
    _execute_vlc_repeat_mode,
    _execute_vlc_subtitle_scale,
    _fetch_vlc_binary,
    _proxy_to_vlc,
    _resolve_vlc_target,
    arm_vlc_end_action,
    arm_vlc_rate_reset,
    browse_allowed_media,
    cancel_vlc_end_action,
    check_vlc_installed,
    clear_resume_entry,
    clear_vlc_rate_reset,
    dismiss_resume_state,
    enqueue_folder_media,
    execute_vlc_resume,
    finalize_vlc_status_payload,
    get_vlc_end_action_state,
    launch_vlc,
    load_subtitle_file,
    open_media_or_stream,
    remove_recent_media,
    vlc_event_broker,
)

_ALLOWED_VLC_COMMANDS = frozenset({
    "pl_pause",
    "pl_play",
    "pl_stop",
    "pl_next",
    "pl_previous",
    "pl_loop",
    "pl_repeat",
    "pl_random",
    "pl_empty",
    "pl_delete",
    "fullscreen",
    "volume",
    "seek",
    "rate",
    "audio_track",
    "subtitle_track",
    "audiodelay",
    "subdelay",
    "snapshot",
})

_ALLOWED_VLC_HOTKEYS = frozenset({
    "subtitle-text-scale-up",
    "subtitle-text-scale-down",
    "subtitle-text-scale-normal",
    "crop",
    "aspect-ratio",
    "audiodelay-up",
    "audiodelay-down",
    "subdelay-up",
    "subdelay-down",
})


def _fetch_active_vlc_http(subpath, params=None, vlc_port=8080, vlc_pass=""):
    from server.vlc_pool import _resolve_active_fetch_vlc_http

    fetch_fn = _resolve_active_fetch_vlc_http()
    return fetch_fn(subpath, params=params, vlc_port=vlc_port, vlc_pass=vlc_pass)


def _run_vlc_media_action(fn):
    try:
        data, code = fn()
        return jsonify(data), code
    except PermissionError as pe:
        return jsonify({"error": str(pe)}), 403
    except FileNotFoundError as fnf:
        return jsonify({"error": str(fnf)}), 404
    except ValueError as ve:
        return jsonify({"error": str(ve)}), 400


def register_mobile_vlc_routes(app):
    """Register all /vlc/* REST and SSE endpoints on the Flask application."""

    def _record_vlc_action(label):
        dev_id = getattr(request, "_device_id", None)
        if dev_id:
            runtime_state.record_client_action(dev_id, label)

    def _finalize_vlc_response(data, code, vlc_port, vlc_pass, record_params=None, notify_sse=True):
        cmd = str((record_params or {}).get("command") or "").strip()
        data, code = finalize_vlc_status_payload(
            data,
            code,
            vlc_port,
            vlc_pass,
            fetch_fn=_fetch_active_vlc_http,
            record_params=record_params,
            rate_check=(cmd != "rate"),
            from_initial_command=(cmd == "pl_play"),
            force_flush_history=cmd in ("audio_track", "subtitle_track", "seek", "pl_pause", "pl_stop", "pl_play"),
            explicit_track_cmd=cmd in ("audio_track", "subtitle_track"),
            allow_playlist_lookup=not notify_sse,
            notify_sse=notify_sse,
        )
        return jsonify(data), code

    @app.route("/vlc/status", methods=["GET"])
    def vlc_proxy_status():
        vlc_port, vlc_pass = _resolve_vlc_target()
        data, code = _fetch_active_vlc_http("status.json", params=None, vlc_port=vlc_port, vlc_pass=vlc_pass)
        return _finalize_vlc_response(data, code, vlc_port, vlc_pass, notify_sse=False)

    @app.route("/vlc/command", methods=["GET", "POST"])
    def vlc_proxy_command():
        req_params = dict(request.args)
        if request.is_json:
            body = request.get_json(silent=True) or {}
            if isinstance(body, dict):
                req_params.update(body)
        vlc_port, vlc_pass = _resolve_vlc_target()
        cmd = str(req_params.get("command", "") or "").strip()

        if cmd == "subtitle_scale":
            data, code = _execute_vlc_subtitle_scale(req_params.get("val", 100), vlc_port, vlc_pass)
            return _finalize_vlc_response(data, code, vlc_port, vlc_pass)
        if cmd in ("audiodelay_ms", "subdelay_ms"):
            data, code = _execute_vlc_delay_ms(cmd, req_params, vlc_port, vlc_pass)
            return _finalize_vlc_response(data, code, vlc_port, vlc_pass)
        if cmd == "aspectratio":
            data, code = _execute_vlc_aspect_ratio(req_params.get("val", ""), vlc_port, vlc_pass)
            return _finalize_vlc_response(data, code, vlc_port, vlc_pass)
        if cmd == "crop_reset":
            data, code = _execute_vlc_crop_reset(vlc_port, vlc_pass)
            return _finalize_vlc_response(data, code, vlc_port, vlc_pass)
        if cmd == "repeat_mode":
            data, code = _execute_vlc_repeat_mode(req_params.get("val", ""), vlc_port, vlc_pass)
            return _finalize_vlc_response(data, code, vlc_port, vlc_pass)

        if cmd == "key":
            hotkey = str(req_params.get("val", "") or "").strip()
            if hotkey not in _ALLOWED_VLC_HOTKEYS:
                return jsonify({"error": f"Unsupported VLC hotkey: {hotkey or '(empty)'}"}), 400
            safe_params = {"command": "key", "val": hotkey}
        elif cmd in _ALLOWED_VLC_COMMANDS:
            if "input" in req_params:
                return jsonify({"error": "Use /vlc/open to open allowlisted media or streams."}), 400
            safe_params = {"command": cmd}
            if "val" in req_params and req_params["val"] is not None:
                safe_params["val"] = str(req_params["val"])
            if "id" in req_params and req_params["id"] is not None:
                safe_params["id"] = str(req_params["id"])
        else:
            return jsonify({"error": f"Unsupported VLC command: {cmd or '(empty)'}. Use /vlc/open for media."}), 400

        if cmd == "pl_play":
            arm_vlc_rate_reset(vlc_port)
        elif cmd == "rate":
            clear_vlc_rate_reset(vlc_port)

        data, code = _fetch_active_vlc_http("status.json", params=safe_params, vlc_port=vlc_port, vlc_pass=vlc_pass)
        if code < 400:
            _record_vlc_action(f"VLC: {cmd}")
        return _finalize_vlc_response(
            data,
            code,
            vlc_port,
            vlc_pass,
            record_params=safe_params if code == 200 else None,
        )

    @app.route("/vlc/launch", methods=["POST"])
    def vlc_launch():
        vlc_port, vlc_pass = _resolve_vlc_target()
        res = launch_vlc(vlc_port=vlc_port, vlc_pass=vlc_pass)
        if res.get("launched"):
            _record_vlc_action("Launched VLC")
        return jsonify(res), 200 if res.get("launched") else 404

    @app.route("/vlc/media/browse", methods=["GET"])
    def vlc_media_browse():
        folder = request.args.get("folder")
        vlc_port, _ = _resolve_vlc_target()
        try:
            return jsonify(browse_allowed_media(folder_path=folder, vlc_port=vlc_port)), 200
        except PermissionError as pe:
            return jsonify({"error": str(pe)}), 403
        except FileNotFoundError as fnf:
            return jsonify({"error": str(fnf)}), 404
        except Exception as exc:
            return jsonify({"error": str(exc)}), 400

    @app.route("/vlc/media/recent/remove", methods=["POST", "DELETE"])
    def vlc_media_recent_remove():
        body = request.get_json(silent=True) or {}
        if not isinstance(body, dict):
            body = {}
        target = body.get("target") or request.args.get("target")
        media_type = body.get("media_type") or request.args.get("media_type")
        clear_all = bool(body.get("clear_all", False))
        recent = remove_recent_media(target=target, media_type=media_type, clear_all=clear_all)
        return jsonify({"status": "ok", "recent": recent, "vlc_installed": check_vlc_installed()}), 200

    @app.route("/vlc/media/queue-folder", methods=["POST"])
    def vlc_queue_folder():
        body = request.get_json(silent=True) or {}
        if not isinstance(body, dict):
            body = {}
        folder_path = body.get("path") or request.args.get("path")
        media_kind = body.get("media_kind") or request.args.get("media_kind") or "all"
        vlc_port, vlc_pass = _resolve_vlc_target()
        _record_vlc_action("Queued VLC Folder")
        return _run_vlc_media_action(
            lambda: enqueue_folder_media(
                folder_path=folder_path,
                media_kind=media_kind,
                vlc_port=vlc_port,
                vlc_pass=vlc_pass,
            )
        )

    @app.route("/vlc/open", methods=["POST"])
    def vlc_open_media():
        body = request.get_json(silent=True) or {}
        if not isinstance(body, dict):
            body = {}
        vlc_port, vlc_pass = _resolve_vlc_target()
        _record_vlc_action("Queued VLC Media" if body.get("enqueue") else "Opened VLC Media")
        return _run_vlc_media_action(
            lambda: open_media_or_stream(
                path=body.get("path"),
                url=body.get("url"),
                enqueue=bool(body.get("enqueue", False)),
                vlc_port=vlc_port,
                vlc_pass=vlc_pass,
            )
        )

    @app.route("/vlc/subtitle/load", methods=["POST"])
    def vlc_load_subtitle():
        body = request.get_json(silent=True) or {}
        if not isinstance(body, dict):
            body = {}
        vlc_port, vlc_pass = _resolve_vlc_target()
        _record_vlc_action("Loaded Subtitle")
        return _run_vlc_media_action(
            lambda: load_subtitle_file(
                path=body.get("path"),
                vlc_port=vlc_port,
                vlc_pass=vlc_pass,
            )
        )

    @app.route("/vlc/resume", methods=["POST"])
    def vlc_resume_playback():
        body = request.get_json(silent=True) or {}
        if not isinstance(body, dict):
            body = {}
        vlc_port, vlc_pass = _resolve_vlc_target()
        data, code = execute_vlc_resume(
            vlc_port,
            vlc_pass,
            time_seconds=body.get("time_seconds"),
            audio_track_id=body.get("audio_track_id"),
            subtitle_track_id=body.get("subtitle_track_id"),
        )
        if code < 400:
            _record_vlc_action("Resumed VLC")
        return _finalize_vlc_response(data, code, vlc_port, vlc_pass)

    @app.route("/vlc/resume/dismiss", methods=["POST"])
    def vlc_dismiss_resume():
        vlc_port, vlc_pass = _resolve_vlc_target()
        dismiss_resume_state(vlc_port)
        vlc_event_broker.notify_command(vlc_port, vlc_pass)
        return jsonify({"status": "dismissed"}), 200

    @app.route("/vlc/resume/clear", methods=["POST"])
    def vlc_clear_resume():
        body = request.get_json(silent=True) or {}
        if not isinstance(body, dict):
            body = {}
        target = body.get("target") or body.get("path") or request.args.get("target") or request.args.get("path") or ""
        filename = body.get("filename") or request.args.get("filename") or ""
        title = body.get("title") or request.args.get("title") or ""
        vlc_port, vlc_pass = _resolve_vlc_target()
        try:
            res = clear_resume_entry(target=target, filename=filename, title=title, vlc_port=vlc_port)
        except ValueError as ve:
            return jsonify({"error": str(ve)}), 400
        _record_vlc_action("Cleared Resume Marker")
        vlc_event_broker.notify_command(vlc_port, vlc_pass)
        return jsonify(res), 200

    @app.route("/vlc/playlist", methods=["GET"])
    def vlc_proxy_playlist():
        data, code = _proxy_to_vlc("playlist.json", params=None)
        return jsonify(data), code

    @app.route("/vlc/art", methods=["GET"])
    def vlc_proxy_art():
        vlc_port, vlc_pass = _resolve_vlc_target()
        raw_bytes, content_type, code = _fetch_vlc_binary("art", params=None, vlc_port=vlc_port, vlc_pass=vlc_pass)
        if code >= 400 or not raw_bytes:
            return jsonify({"error": content_type or "No artwork available"}), code
        return Response(
            raw_bytes,
            status=code,
            mimetype=content_type or "image/jpeg",
            headers={"Cache-Control": "no-store"},
        )

    @app.route("/vlc/end-action", methods=["GET"])
    def get_vlc_end_action():
        return jsonify(get_vlc_end_action_state())

    @app.route("/vlc/end-action", methods=["POST"])
    @require_admin("Scheduling power action when VLC finishes")
    def set_vlc_end_action():
        data = request.get_json(silent=True) or {}
        if not isinstance(data, dict):
            data = {}
        action = str(data.get("action", "sleep") or "sleep").strip().lower()
        mode = str(data.get("mode", "after_playlist") or "after_playlist").strip().lower()
        grace_seconds = data.get("grace_seconds", 30)
        dev_id = getattr(request, "_device_id", None)
        vlc_port, vlc_pass = _resolve_vlc_target()
        try:
            snap = arm_vlc_end_action(
                action=action,
                mode=mode,
                vlc_port=vlc_port,
                vlc_pass=vlc_pass,
                grace_seconds=grace_seconds,
                armed_by=dev_id,
            )
            _record_vlc_action(f"VLC End Action: {action}")
            return jsonify({"status": "armed", "end_action": snap})
        except ValueError as ve:
            return jsonify({"error": str(ve)}), 400
        except RuntimeError as re_err:
            return jsonify({"error": str(re_err)}), 502

    @app.route("/vlc/end-action/cancel", methods=["POST"])
    @app.route("/vlc/end-action", methods=["DELETE"])
    @require_admin("Cancelling VLC end-of-playback action")
    def clear_vlc_end_action():
        dev_id = getattr(request, "_device_id", None)
        _record_vlc_action("Cancelled VLC End Action")
        return jsonify({"status": "cancelled", "end_action": cancel_vlc_end_action(source_device_id=dev_id)})

    @app.route("/vlc/events", methods=["GET"])
    def vlc_proxy_events():
        vlc_port, vlc_pass = _resolve_vlc_target()
        key, client_queue = vlc_event_broker.subscribe(vlc_port, vlc_pass)
        sse_dev_id = getattr(request, "_device_id", "default_device")
        sse_dev_name = getattr(request, "_device_name", request.remote_addr or "Unknown")
        sse_ip = request.remote_addr
        connect_gen = runtime_state.get_device_generation(sse_dev_id)

        def event_stream():
            runtime_state.increment_sse_client(sse_dev_id, sse_dev_name, sse_ip)
            try:
                while not runtime_state.shutdown_event.is_set():
                    if runtime_state.get_device_generation(sse_dev_id) != connect_gen:
                        break
                    try:
                        payload_str = client_queue.get(timeout=15.0)
                        if runtime_state.shutdown_event.is_set() or runtime_state.get_device_generation(sse_dev_id) != connect_gen:
                            break
                        if payload_str is None:
                            continue
                        yield f"data: {payload_str}\n\n"
                    except queue.Empty:
                        if runtime_state.shutdown_event.is_set() or runtime_state.get_device_generation(sse_dev_id) != connect_gen:
                            break
                        yield ": keep-alive\n\n"
            finally:
                runtime_state.decrement_sse_client(sse_dev_id)
                vlc_event_broker.unsubscribe(key, client_queue)

        return Response(
            stream_with_context(event_stream()),
            mimetype="text/event-stream",
            headers={
                "Cache-Control": "no-cache",
                "Connection": "keep-alive",
                "X-Accel-Buffering": "no",
            },
        )
