# REST and SSE API routes consumed by the Lazy Assistant Android app (status, events, audio, brightness, power, VLC).
import json
import queue
import sys
import time

from flask import Response, jsonify, request, stream_with_context

from server.auth import (
    check_remote_tls_requirement,
    ensure_device_discovery_key,
    is_guest_vlc_only,
    require_admin,
    require_guest_system_control_allowed,
)
from server.config import (
    API_VERSION,
    HOST_NAME,
    OS_NAME,
    OS_PLATFORM,
    SERVER_VERSION,
    broadcast_system_event,
    get_active_clients,
    get_clients_snapshot,
    runtime_state,
    subscribe_system,
    unsubscribe_system,
)
from server.network import detect_adapters
from server.routes_mobile_clients import register_mobile_client_routes
from server.routes_mobile_vlc import register_mobile_vlc_routes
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
from server.vlc import cancel_vlc_end_action, get_vlc_end_action_state


def _resolve_mobile_dep(attr_name, fallback):
    mod = sys.modules.get(__name__)
    return getattr(mod, attr_name, fallback) if mod is not None else fallback


def register_mobile_routes(app):
    """Register all mobile API routes on the Flask application."""
    register_mobile_vlc_routes(app)
    register_mobile_client_routes(app)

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
            adapters = _resolve_mobile_dep("detect_adapters", detect_adapters)()
            matched_ad = next((ad for ad in adapters if ad.get("ip") == req_ip), None)
            if not matched_ad and net_snap.get("active_ip"):
                matched_ad = next((ad for ad in adapters if ad.get("ip") == net_snap.get("active_ip")), None)
            if not matched_ad and adapters:
                matched_ad = adapters[0]
            subnet_prefix = matched_ad.get("subnet_prefix", 24) if matched_ad else 24

        dev_id = getattr(request, "_device_id", "default_device")
        dev_name = getattr(request, "_device_name", request.remote_addr or "Mobile Device")
        dev_role = getattr(request, "_client_role", "admin")
        discovery_key = ""
        if getattr(request, "_is_authenticated", False):
            discovery_key = ensure_device_discovery_key(
                dev_id=dev_id,
                dev_name=dev_name,
                dev_role=dev_role,
                is_master_match=getattr(request, "_is_master_match", False),
                remote_ip=request.remote_addr or "",
            )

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
            "device_role": dev_role,
            "device_id": dev_id,
            "guest_vlc_only": is_guest_vlc_only(),
            "supports_repeat_mode": True,
            "supports_resume_history": True,
            "supports_next_episode": True,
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

    @app.route("/events", methods=["GET"])
    def system_events_stream():
        client_queue = subscribe_system(maxsize=50)

        client_role = getattr(request, "_client_role", "guest")
        sse_dev_id = getattr(request, "_device_id", "default_device")
        sse_dev_name = getattr(request, "_device_name", request.remote_addr or "Unknown")
        sse_ip = request.remote_addr
        connect_gen = runtime_state.get_device_generation(sse_dev_id)

        def event_stream():
            runtime_state.increment_sse_client(sse_dev_id, sse_dev_name, sse_ip)
            try:
                init_vol, init_mute = _resolve_mobile_dep("get_system_audio", get_system_audio)()
                b_info = _resolve_mobile_dep("get_monitors_brightness", get_monitors_brightness)()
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
                        "guest_vlc_only": is_guest_vlc_only(),
                        "vlc_end_action": get_vlc_end_action_state(),
                        "scheduled_power": get_scheduled_power_state(),
                    },
                    "timestamp": time.time(),
                }
                yield f"data: {json.dumps(snapshot)}\n\n"

                while not runtime_state.shutdown_event.is_set():
                    if runtime_state.get_device_generation(sse_dev_id) != connect_gen:
                        while True:
                            try:
                                pending_msg = client_queue.get_nowait()
                                if pending_msg is not None:
                                    yield f"data: {pending_msg}\n\n"
                            except queue.Empty:
                                break
                        break
                    try:
                        raw_msg = client_queue.get(timeout=15.0)
                        if runtime_state.shutdown_event.is_set():
                            break
                        if raw_msg is not None:
                            yield f"data: {raw_msg}\n\n"
                        if runtime_state.get_device_generation(sse_dev_id) != connect_gen:
                            break
                    except queue.Empty:
                        if runtime_state.shutdown_event.is_set() or runtime_state.get_device_generation(sse_dev_id) != connect_gen:
                            break
                        yield ": keep-alive\n\n"
            finally:
                runtime_state.decrement_sse_client(sse_dev_id)
                unsubscribe_system(client_queue)

        return Response(
            stream_with_context(event_stream()),
            mimetype="text/event-stream",
            headers={
                "Cache-Control": "no-cache",
                "X-Accel-Buffering": "no",
                "Connection": "keep-alive",
            },
        )

    @app.route("/audio/status", methods=["GET"])
    def audio_status():
        vol, muted = _resolve_mobile_dep("get_system_audio", get_system_audio)()
        return jsonify({"volume": vol, "muted": muted, "state_version": runtime_state.get_state_version()})

    def _record_mobile_action(label):
        dev_id = getattr(request, "_device_id", None)
        if dev_id:
            runtime_state.record_client_action(dev_id, label)

    @app.route("/audio/volume", methods=["POST"])
    @require_guest_system_control_allowed("System volume control")
    def set_volume():
        data = request.get_json(silent=True) or {}
        vol = _resolve_mobile_dep("set_system_volume", set_system_volume)(int(data.get("volume", 50)))
        _record_mobile_action(f"Volume {vol}%")
        ver = broadcast_system_event(
            "volume_change",
            {"volume": vol, "muted": False},
            source_device_id=getattr(request, "_device_id", None),
        )
        return jsonify({"volume": vol, "muted": False, "state_version": ver})

    @app.route("/audio/mute", methods=["POST"])
    @require_guest_system_control_allowed("System mute control")
    def set_mute():
        data = request.get_json(silent=True) or {}
        muted = _resolve_mobile_dep("set_system_mute", set_system_mute)(bool(data.get("muted", False)))
        _record_mobile_action("Muted PC" if muted else "Unmuted PC")
        ver = broadcast_system_event(
            "mute_change",
            {"muted": muted},
            source_device_id=getattr(request, "_device_id", None),
        )
        return jsonify({"muted": muted, "state_version": ver})

    @app.route("/display/brightness", methods=["GET"])
    def get_brightness_route():
        result = _resolve_mobile_dep("get_monitors_brightness", get_monitors_brightness)()
        result["state_version"] = runtime_state.get_state_version()
        return jsonify(result)

    @app.route("/display/brightness", methods=["POST"])
    @require_guest_system_control_allowed("Display brightness control")
    def set_brightness_route():
        data = request.get_json(silent=True) or {}
        b = max(0, min(100, int(data.get("brightness", 80))))
        _resolve_mobile_dep("set_system_brightness", set_system_brightness)(b, display_id=data.get("display"))
        _record_mobile_action(f"Brightness {b}%")
        result = _resolve_mobile_dep("get_monitors_brightness", get_monitors_brightness)()
        ver = broadcast_system_event(
            "brightness_change",
            result,
            source_device_id=getattr(request, "_device_id", None),
        )
        result["state_version"] = ver
        return jsonify(result)

    def _handle_media_action(action_name, win_vk, mac_cmds, linux_cmds):
        _resolve_mobile_dep("send_system_media_key", send_system_media_key)(win_vk, mac_cmds, linux_cmds)
        label_map = {
            "play_pause": "Media: Play/Pause",
            "next": "Media: Next",
            "previous": "Media: Previous",
            "stop": "Media: Stop",
        }
        _record_mobile_action(label_map.get(action_name, f"Media: {action_name}"))
        ver = broadcast_system_event(
            "media_action", {"action": action_name}, source_device_id=getattr(request, "_device_id", None)
        )
        return jsonify({"action": action_name, "status": "ok", "state_version": ver})

    @app.route("/media/play_pause", methods=["POST"])
    @require_guest_system_control_allowed("System media keys")
    def media_play_pause():
        return _handle_media_action(
            "play_pause",
            0xB3,
            [["osascript", "-e", 'tell application "System Events" to key code 16']],
            [["playerctl", "play-pause"], ["xdotool", "key", "XF86AudioPlay"]],
        )

    @app.route("/media/next", methods=["POST"])
    @require_guest_system_control_allowed("System media keys")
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
    @require_guest_system_control_allowed("System media keys")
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
    @require_guest_system_control_allowed("System media keys")
    def media_stop():
        return _handle_media_action(
            "stop",
            0xB2,
            [["osascript", "-e", 'tell application "Spotify" to pause']],
            [["playerctl", "stop"], ["xdotool", "key", "XF86AudioStop"]],
        )

    @app.route("/power/shutdown", methods=["POST"])
    @require_admin("Destructive power actions (Shutdown)")
    def shutdown():
        data = request.get_json(silent=True) or {}
        _record_mobile_action("Power: Shutdown")
        return jsonify(_dispatch_power_action("shutdown", delay=int(data.get("delay", 0))))

    @app.route("/power/restart", methods=["POST"])
    @require_admin("Destructive power actions (Restart)")
    def restart():
        data = request.get_json(silent=True) or {}
        _record_mobile_action("Power: Restart")
        return jsonify(_dispatch_power_action("restart", delay=int(data.get("delay", 0))))

    @app.route("/power/hibernate", methods=["POST"])
    @require_admin("Destructive power actions (Hibernate)")
    def hibernate():
        _record_mobile_action("Power: Hibernate")
        return jsonify(_dispatch_power_action("hibernate"))

    @app.route("/power/sleep", methods=["POST"])
    @require_admin("Power actions (Sleep)")
    def sleep():
        _record_mobile_action("Power: Sleep")
        return jsonify(_dispatch_power_action("sleep"))

    @app.route("/power/lock", methods=["POST"])
    @require_admin("Power actions (Lock)")
    def lock():
        _record_mobile_action("Power: Lock")
        return jsonify(_dispatch_power_action("lock"))

    @app.route("/power/cancel", methods=["POST"])
    @require_admin("Power actions (Cancel)")
    def cancel_shutdown():
        _record_mobile_action("Power: Cancel Timer")
        cancel_vlc_end_action(source_device_id=getattr(request, "_device_id", None))
        return jsonify(_dispatch_power_action("cancel"))
