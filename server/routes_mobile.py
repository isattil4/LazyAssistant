# REST and SSE API routes consumed by the Lazy Assistant Android app (status, pairing, audio, brightness, power, VLC).
import hmac
import json
import queue
import secrets
import time

from flask import Response, jsonify, request, stream_with_context

from server.auth import (
    _serialize_clients,
    check_remote_tls_requirement,
    pair_rate_limiter,
    require_admin,
    revoke_client_by_id,
    verify_qr_signature,
)
from server.config import (
    API_VERSION,
    HOST_NAME,
    OS_NAME,
    OS_PLATFORM,
    SERVER_VERSION,
    _subscribers_lock,
    _system_event_subscribers,
    broadcast_system_event,
    cli_args,
    get_active_clients,
    get_clients_snapshot,
    load_clients_data,
    logger,
    record_client_activity,
    runtime_state,
    update_clients_data,
)
from server.discovery_crypto import decode_discovery_key, generate_discovery_key
from server.network import detect_adapters, get_cert_sha256_fingerprint
from server.system_controls import (
    _dispatch_power_action,
    get_monitors_brightness,
    get_scheduled_power_state,
    get_system_audio,
    send_system_media_key,
    set_system_brightness,
    set_system_mute,
    set_system_volume,
)
from server.updates import update_checker
from server.vlc import (
    _apply_vlc_runtime_state,
    _execute_vlc_aspect_ratio,
    _execute_vlc_crop_reset,
    _execute_vlc_delay_ms,
    _execute_vlc_subtitle_scale,
    _fetch_vlc_binary,
    _fetch_vlc_http,
    _proxy_to_vlc,
    _record_vlc_command,
    _resolve_vlc_target,
    arm_vlc_end_action,
    attach_vlc_end_action_metadata,
    attach_vlc_instance_metadata,
    browse_allowed_media,
    cancel_vlc_end_action,
    check_vlc_installed,
    get_vlc_end_action_state,
    launch_vlc,
    load_subtitle_file,
    open_media_or_stream,
    remove_recent_media,
    vlc_event_broker,
)


def register_mobile_routes(app):
    """Register all mobile API routes on the Flask application."""

    @app.route("/health", methods=["GET"])
    def health():
        tls_err = check_remote_tls_requirement()
        if tls_err is not None:
            return tls_err
        return jsonify(
            {
                "status": "ok",
                "app": "Lazy Assistant",
                "server_id": runtime_state.server_id,
                "server_version": SERVER_VERSION,
                "api_version": API_VERSION,
                "state_version": runtime_state.get_state_version(),
            }
        )

    @app.route("/status", methods=["GET"])
    def status():
        paired_count = getattr(request, "_paired_clients_count", None)
        if paired_count is None:
            paired_count = len(get_clients_snapshot().get("devices", {}))

        net_snap = runtime_state.get_network_snapshot()
        selected_ad = net_snap.get("selected_adapter")
        subnet_prefix = selected_ad.get("subnet_prefix") if selected_ad else None
        if subnet_prefix is None:
            req_ip = (request.host or "").split(":")[0]
            adapters = detect_adapters()
            matched_ad = next((ad for ad in adapters if ad.get("ip") == req_ip), None)
            if not matched_ad and net_snap.get("active_ip"):
                matched_ad = next((ad for ad in adapters if ad.get("ip") == net_snap.get("active_ip")), None)
            if not matched_ad and adapters:
                matched_ad = adapters[0]
            subnet_prefix = matched_ad.get("subnet_prefix", 24) if matched_ad else 24

        dev_id = getattr(request, "_device_id", "default_device")
        dev_name = getattr(request, "_device_name", request.remote_addr or "Mobile Device")
        discovery_key = ""
        if getattr(request, "_is_authenticated", False) and dev_id and dev_id != "default_device":
            cdata_snap = get_clients_snapshot()
            revoked_snap = cdata_snap.get("revoked_devices", {})
            if dev_id not in revoked_snap:
                dev_entry = cdata_snap.get("devices", {}).get(dev_id)
                existing_dkey = dev_entry.get("discovery_key", "") if isinstance(dev_entry, dict) else ""
                if decode_discovery_key(existing_dkey) is not None:
                    discovery_key = existing_dkey
                elif dev_entry is not None or getattr(request, "_is_master_match", False):
                    generated_dkey = generate_discovery_key()
                    dev_role = getattr(request, "_client_role", "admin")
                    remote_ip = request.remote_addr or ""
                    now_ts = time.time()

                    def _ensure_discovery_key(live_cdata):
                        live_devices = live_cdata.setdefault("devices", {})
                        live_revoked = live_cdata.get("revoked_devices", {})
                        if dev_id in live_revoked:
                            return ""
                        existing = live_devices.get(dev_id)
                        if isinstance(existing, dict):
                            cur = existing.get("discovery_key", "")
                            if decode_discovery_key(cur) is not None:
                                return cur
                            existing["discovery_key"] = generated_dkey
                            return generated_dkey
                        if getattr(request, "_is_master_match", False):
                            live_devices[dev_id] = {
                                "device_id": dev_id,
                                "name": dev_name,
                                "role": dev_role,
                                "token": "",
                                "discovery_key": generated_dkey,
                                "paired_at": now_ts,
                                "last_seen": now_ts,
                                "last_ip": remote_ip,
                            }
                            return generated_dkey
                        return ""

                    discovery_key = update_clients_data(_ensure_discovery_key) or ""

        status_payload = {
            "status": "online",
            "app": "Lazy Assistant",
            "server_id": runtime_state.server_id,
            "server_version": SERVER_VERSION,
            "api_version": API_VERSION,
            "hostname": HOST_NAME,
            "os": OS_NAME,
            "platform": OS_PLATFORM,
            "authenticated": True,
            "use_https": runtime_state.active_use_https,
            "subnet_prefix": int(subnet_prefix),
            "state_version": runtime_state.get_state_version(),
            "device_role": getattr(request, "_client_role", "admin"),
            "device_id": dev_id,
            "active_clients": len(get_active_clients()),
            "paired_clients": paired_count,
            "scheduled_power": get_scheduled_power_state(),
        }
        if discovery_key:
            status_payload["discovery_key"] = discovery_key
        update_summary = update_checker.get_mobile_update_summary()
        if update_summary is not None:
            status_payload["update_available"] = update_summary
        return jsonify(status_payload)

    @app.route("/updates/check", methods=["POST"])
    @require_admin("Checking for PC Companion updates")
    def check_mobile_updates():
        snap = update_checker.check_for_updates(force=True)
        update_summary = update_checker.get_mobile_update_summary()
        payload = {
            "status": snap.get("status", "idle"),
            "current_version": snap.get("current_version", SERVER_VERSION),
            "api_version": snap.get("api_version", API_VERSION),
            "last_checked_at": snap.get("last_checked_at"),
            "error": snap.get("error"),
        }
        if update_summary is not None:
            payload["update_available"] = update_summary
        return jsonify(payload), 200

    @app.route("/events", methods=["GET"])
    def system_events_stream():
        client_queue = queue.Queue(maxsize=50)
        with _subscribers_lock:
            _system_event_subscribers.append(client_queue)

        client_role = getattr(request, "_client_role", "guest")
        sse_dev_id = getattr(request, "_device_id", "default_device")
        sse_dev_name = getattr(request, "_device_name", request.remote_addr or "Unknown")
        sse_ip = request.remote_addr
        connect_gen = runtime_state.get_device_generation(sse_dev_id)

        def event_stream():
            runtime_state.increment_sse_client(sse_dev_id, sse_dev_name, sse_ip)
            try:
                init_vol, init_mute = get_system_audio()
                b_info = get_monitors_brightness()
                snapshot = {
                    "version": runtime_state.get_state_version(),
                    "event": "initial_state",
                    "data": {
                        "volume": init_vol,
                        "muted": init_mute,
                        "brightness": b_info.get("brightness", 80),
                        "brightness_supported": b_info.get("supported", False),
                        "monitors": b_info.get("monitors", []),
                        "active_clients": len(get_active_clients()),
                        "role": client_role,
                        "vlc_end_action": get_vlc_end_action_state(),
                        "scheduled_power": get_scheduled_power_state(),
                    },
                    "timestamp": time.time(),
                }
                yield f"data: {json.dumps(snapshot)}\n\n"

                while True:
                    if runtime_state.get_device_generation(sse_dev_id) != connect_gen:
                        while True:
                            try:
                                pending_msg = client_queue.get_nowait()
                                yield f"data: {pending_msg}\n\n"
                            except queue.Empty:
                                break
                        break
                    try:
                        raw_msg = client_queue.get(timeout=15.0)
                        yield f"data: {raw_msg}\n\n"
                        if runtime_state.get_device_generation(sse_dev_id) != connect_gen:
                            break
                    except queue.Empty:
                        if runtime_state.get_device_generation(sse_dev_id) != connect_gen:
                            break
                        yield ": keep-alive\n\n"
            finally:
                runtime_state.decrement_sse_client(sse_dev_id)
                with _subscribers_lock:
                    if client_queue in _system_event_subscribers:
                        _system_event_subscribers.remove(client_queue)

        return Response(
            stream_with_context(event_stream()),
            mimetype="text/event-stream",
            headers={
                "Cache-Control": "no-cache",
                "X-Accel-Buffering": "no",
                "Connection": "keep-alive",
            },
        )

    @app.route("/pair", methods=["POST"])
    def pair_device():
        tls_err = check_remote_tls_requirement()
        if tls_err is not None:
            return tls_err

        remote_ip = request.remote_addr
        blocked, retry_after = pair_rate_limiter.is_blocked(remote_ip)
        if blocked:
            resp = jsonify(
                {
                    "error": f"Too many failed pairing attempts. Try again in {retry_after}s.",
                    "retry_after": retry_after,
                }
            )
            return Response(resp.get_data() if hasattr(resp, "get_data") else json.dumps({"error": f"Too many failed pairing attempts. Try again in {retry_after}s.", "retry_after": retry_after}), status=429, mimetype="application/json", headers={"Retry-After": str(retry_after)})

        data = request.get_json(silent=True) or {}
        if not isinstance(data, dict):
            data = {}

        req_pin = str(data.get("pin", "")).strip()
        dev_id = str(data.get("device_id", "")).strip() or getattr(request, "_device_id", "client")
        dev_name = str(data.get("device_name", "")).strip() or getattr(
            request, "_device_name", request.remote_addr or "Mobile Device"
        )
        req_role = str(data.get("role", "")).strip().lower()
        req_sig = str(data.get("sig", "")).strip()
        req_cert_fp = str(data.get("cert_fp", "")).strip().lower()
        try:
            req_ts = int(data.get("ts", 0))
        except (ValueError, TypeError):
            req_ts = 0

        with runtime_state._lock:
            server_port = runtime_state.port
            admin_pin = runtime_state.admin_pin

        req_host = str(data.get("host", "")).strip()
        try:
            req_port = int(data.get("port", server_port))
        except (ValueError, TypeError):
            req_port = server_port

        is_valid_admin_sig = verify_qr_signature("admin", req_ts, req_sig, req_host, req_port, cert_fp=req_cert_fp)
        is_valid_guest_sig = verify_qr_signature("guest", req_ts, req_sig, req_host, req_port, cert_fp=req_cert_fp)

        if req_role == "admin" and is_valid_guest_sig and not is_valid_admin_sig:
            pair_rate_limiter.record_failure(remote_ip)
            return (
                jsonify(
                    {
                        "error": "Forbidden: Unauthorized admin escalation attempt. Valid 4-digit Admin PIN or verified Admin QR signature required."
                    }
                ),
                403,
            )

        is_admin = False
        if req_pin and admin_pin and hmac.compare_digest(req_pin, admin_pin):
            is_admin = True
        elif is_valid_admin_sig:
            is_admin = True
        elif req_role == "admin":
            pair_rate_limiter.record_failure(remote_ip)
            return (
                jsonify(
                    {
                        "error": "Forbidden: Unauthorized admin escalation attempt. Valid 4-digit Admin PIN or verified Admin QR signature required."
                    }
                ),
                403,
            )
        elif is_valid_guest_sig:
            is_admin = False
        else:
            pair_rate_limiter.record_failure(remote_ip)
            return jsonify({"error": "Invalid pairing credentials. Enter the 4-digit Admin PIN or scan a valid Guest/Admin QR code."}), 401

        pair_rate_limiter.record_success(remote_ip)
        role = "admin" if is_admin else "guest"
        dev_token = secrets.token_hex(16)
        discovery_key = generate_discovery_key()
        now = time.time()

        def _pair_mutator(live_cdata):
            live_devices = live_cdata.setdefault("devices", {})
            live_revoked = live_cdata.setdefault("revoked_devices", {})
            live_revoked.pop(dev_id, None)
            live_devices[dev_id] = {
                "device_id": dev_id,
                "name": dev_name,
                "role": role,
                "token": dev_token,
                "discovery_key": discovery_key,
                "paired_at": now,
                "last_seen": now,
                "last_ip": remote_ip,
            }

        update_clients_data(_pair_mutator)
        record_client_activity(dev_id, dev_name, request.remote_addr)

        broadcast_system_event(
            "client_paired",
            {"device_id": dev_id, "name": dev_name, "role": role, "active_clients": len(get_active_clients())},
            source_device_id=dev_id,
        )

        logger.info("[Pairing] Paired device '%s' (%s...) as [%s].", dev_name, dev_id[:8], role.upper())
        cert_fp = get_cert_sha256_fingerprint(getattr(cli_args, "cert", None))
        pair_resp = {
            "status": "paired",
            "server_id": runtime_state.server_id,
            "device_id": dev_id,
            "device_name": dev_name,
            "role": role,
            "token": dev_token,
            "discovery_key": discovery_key,
            "state_version": runtime_state.get_state_version(),
            "use_https": runtime_state.active_use_https,
        }
        if cert_fp:
            pair_resp["cert_fp"] = cert_fp
        return jsonify(pair_resp)

    @app.route("/clients", methods=["GET"])
    def list_clients():
        cdata = load_clients_data()
        client_role = getattr(request, "_client_role", "guest")
        with runtime_state._lock:
            admin_pin = runtime_state.admin_pin
        return jsonify(
            {
                "clients": _serialize_clients(cdata.get("devices", {})),
                "active_count": len(get_active_clients()),
                "state_version": runtime_state.get_state_version(),
                "your_role": client_role,
                "admin_pin": admin_pin if client_role == "admin" else None,
            }
        )

    @app.route("/clients/revoke", methods=["POST"])
    @app.route("/clients/<path:target_dev_id>/revoke", methods=["POST", "DELETE"])
    @require_admin("Revoking connected clients")
    def revoke_client(target_dev_id=None):
        data = request.get_json(silent=True) or {}
        target_id = str(target_dev_id or data.get("device_id", "") or request.args.get("device_id", "")).strip()
        found_key = revoke_client_by_id(target_id, source_device_id=getattr(request, "_device_id", None))
        if found_key:
            return jsonify({"status": "revoked", "device_id": found_key})
        return jsonify({"error": "Device not found"}), 404

    @app.route("/audio/status", methods=["GET"])
    def audio_status():
        vol, muted = get_system_audio()
        return jsonify({"volume": vol, "muted": muted, "state_version": runtime_state.get_state_version()})

    @app.route("/audio/volume", methods=["POST"])
    def set_volume():
        data = request.get_json(silent=True) or {}
        vol = set_system_volume(int(data.get("volume", 50)))
        ver = broadcast_system_event(
            "volume_change",
            {"volume": vol, "muted": False},
            source_device_id=getattr(request, "_device_id", None),
        )
        return jsonify({"volume": vol, "muted": False, "state_version": ver})

    @app.route("/audio/mute", methods=["POST"])
    def set_mute():
        data = request.get_json(silent=True) or {}
        muted = set_system_mute(bool(data.get("muted", False)))
        ver = broadcast_system_event(
            "mute_change",
            {"muted": muted},
            source_device_id=getattr(request, "_device_id", None),
        )
        return jsonify({"muted": muted, "state_version": ver})

    @app.route("/display/brightness", methods=["GET"])
    def get_brightness_route():
        result = get_monitors_brightness()
        result["state_version"] = runtime_state.get_state_version()
        return jsonify(result)

    @app.route("/display/brightness", methods=["POST"])
    def set_brightness_route():
        data = request.get_json(silent=True) or {}
        b = max(0, min(100, int(data.get("brightness", 80))))
        display_id = data.get("display")
        set_system_brightness(b, display_id=display_id)
        result = get_monitors_brightness()
        ver = broadcast_system_event(
            "brightness_change",
            result,
            source_device_id=getattr(request, "_device_id", None),
        )
        result["state_version"] = ver
        return jsonify(result)

    def _handle_media_action(action_name, win_vk, mac_cmds, linux_cmds):
        send_system_media_key(win_vk, mac_cmds, linux_cmds)
        ver = broadcast_system_event(
            "media_action", {"action": action_name}, source_device_id=getattr(request, "_device_id", None)
        )
        return jsonify({"action": action_name, "status": "ok", "state_version": ver})

    @app.route("/media/play_pause", methods=["POST"])
    def media_play_pause():
        return _handle_media_action(
            "play_pause",
            0xB3,
            [["osascript", "-e", 'tell application "System Events" to key code 16']],
            [["playerctl", "play-pause"], ["xdotool", "key", "XF86AudioPlay"]],
        )

    @app.route("/media/next", methods=["POST"])
    def media_next():
        return _handle_media_action(
            "next",
            0xB0,
            [
                ["osascript", "-e", 'tell application "Spotify" to next track'],
                ["osascript", "-e", 'tell application "Music" to next track'],
            ],
            [["playerctl", "next"], ["xdotool", "key", "XF86AudioNext"]],
        )

    @app.route("/media/previous", methods=["POST"])
    def media_previous():
        return _handle_media_action(
            "previous",
            0xB1,
            [
                ["osascript", "-e", 'tell application "Spotify" to previous track'],
                ["osascript", "-e", 'tell application "Music" to previous track'],
            ],
            [["playerctl", "previous"], ["xdotool", "key", "XF86AudioPrev"]],
        )

    @app.route("/media/stop", methods=["POST"])
    def media_stop():
        return _handle_media_action(
            "stop",
            0xB2,
            [["osascript", "-e", 'tell application "Spotify" to pause']],
            [["playerctl", "stop"], ["xdotool", "key", "XF86AudioStop"]],
        )

    def _finalize_vlc_response(data, code, vlc_port, vlc_pass, record_params=None, notify_sse=True):
        ok = code < 400
        if isinstance(data, dict):
            if ok:
                if record_params is not None:
                    _record_vlc_command(vlc_port, record_params, data=data)
                _apply_vlc_runtime_state(vlc_port, data)
            attach_vlc_instance_metadata(data, vlc_port=vlc_port, http_reachable=ok)
            attach_vlc_end_action_metadata(data)
            if not ok and data.get("vlc_instance_warning"):
                data["error"] = data["vlc_instance_warning"]
        if ok and notify_sse:
            vlc_event_broker.notify_command(vlc_port, vlc_pass)
        return jsonify(data), code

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

    @app.route("/vlc/status", methods=["GET"])
    def vlc_proxy_status():
        vlc_port, vlc_pass = _resolve_vlc_target()
        data, code = _fetch_vlc_http("status.json", params=None, vlc_port=vlc_port, vlc_pass=vlc_pass)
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

        data, code = _fetch_vlc_http("status.json", params=safe_params, vlc_port=vlc_port, vlc_pass=vlc_pass)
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
        status_code = 200 if res.get("launched") else 404
        return jsonify(res), status_code

    @app.route("/vlc/media/browse", methods=["GET"])
    def vlc_media_browse():
        folder = request.args.get("folder")
        try:
            payload = browse_allowed_media(folder_path=folder)
            return jsonify(payload), 200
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

    @app.route("/vlc/open", methods=["POST"])
    def vlc_open_media():
        body = request.get_json(silent=True) or {}
        if not isinstance(body, dict):
            body = {}
        vlc_port, vlc_pass = _resolve_vlc_target()
        try:
            data, code = open_media_or_stream(
                path=body.get("path"),
                url=body.get("url"),
                enqueue=bool(body.get("enqueue", False)),
                vlc_port=vlc_port,
                vlc_pass=vlc_pass,
            )
            return jsonify(data), code
        except PermissionError as pe:
            return jsonify({"error": str(pe)}), 403
        except FileNotFoundError as fnf:
            return jsonify({"error": str(fnf)}), 404
        except ValueError as ve:
            return jsonify({"error": str(ve)}), 400

    @app.route("/vlc/subtitle/load", methods=["POST"])
    def vlc_load_subtitle():
        body = request.get_json(silent=True) or {}
        if not isinstance(body, dict):
            body = {}
        vlc_port, vlc_pass = _resolve_vlc_target()
        try:
            data, code = load_subtitle_file(
                path=body.get("path"),
                vlc_port=vlc_port,
                vlc_pass=vlc_pass,
            )
            return jsonify(data), code
        except PermissionError as pe:
            return jsonify({"error": str(pe)}), 403
        except FileNotFoundError as fnf:
            return jsonify({"error": str(fnf)}), 404
        except ValueError as ve:
            return jsonify({"error": str(ve)}), 400

    @app.route("/vlc/playlist", methods=["GET"])
    def vlc_proxy_playlist():
        data, code = _proxy_to_vlc("playlist.json", params=None)
        return jsonify(data), code

    @app.route("/vlc/art", methods=["GET"])
    def vlc_proxy_art():
        vlc_port, vlc_pass = _resolve_vlc_target()
        raw_bytes, content_type, code = _fetch_vlc_binary(
            "art",
            params=None,
            vlc_port=vlc_port,
            vlc_pass=vlc_pass,
        )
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
        snap = cancel_vlc_end_action(source_device_id=dev_id)
        return jsonify({"status": "cancelled", "end_action": snap})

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
                while True:
                    if runtime_state.get_device_generation(sse_dev_id) != connect_gen:
                        break
                    try:
                        payload_str = client_queue.get(timeout=15.0)
                        if runtime_state.get_device_generation(sse_dev_id) != connect_gen:
                            break
                        if payload_str is None:
                            continue
                        yield f"data: {payload_str}\n\n"
                    except queue.Empty:
                        if runtime_state.get_device_generation(sse_dev_id) != connect_gen:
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

    @app.route("/power/shutdown", methods=["POST"])
    @require_admin("Destructive power actions (Shutdown)")
    def shutdown():
        data = request.get_json(silent=True) or {}
        delay = int(data.get("delay", 0))
        return jsonify(_dispatch_power_action("shutdown", delay=delay))

    @app.route("/power/restart", methods=["POST"])
    @require_admin("Destructive power actions (Restart)")
    def restart():
        data = request.get_json(silent=True) or {}
        delay = int(data.get("delay", 0))
        return jsonify(_dispatch_power_action("restart", delay=delay))

    @app.route("/power/hibernate", methods=["POST"])
    @require_admin("Destructive power actions (Hibernate)")
    def hibernate():
        return jsonify(_dispatch_power_action("hibernate"))

    @app.route("/power/sleep", methods=["POST"])
    @require_admin("Power actions (Sleep)")
    def sleep():
        return jsonify(_dispatch_power_action("sleep"))

    @app.route("/power/lock", methods=["POST"])
    @require_admin("Power actions (Lock)")
    def lock():
        return jsonify(_dispatch_power_action("lock"))

    @app.route("/power/cancel", methods=["POST"])
    @require_admin("Power actions (Cancel)")
    def cancel_shutdown():
        dev_id = getattr(request, "_device_id", None)
        cancel_vlc_end_action(source_device_id=dev_id)
        return jsonify(_dispatch_power_action("cancel"))
