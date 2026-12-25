# Localhost-only web management dashboard HTML, SSE stream, state polling, security, and client routes.
import json
import os
import queue
import secrets
import sys
import threading
import time

from flask import Response, jsonify, request, stream_with_context

from server.auth import (
    _serialize_clients,
    compute_qr_hmac,
    flush_client_persist_executor,
    get_guest_auto_expire_days,
    is_guest_vlc_only,
    prune_expired_guest_clients,
    rename_client_by_id,
    request_nonce_cache,
    revoke_all_guest_clients,
    revoke_client_by_id,
    set_client_role_by_id,
)
from server.autostart import get_autostart_status
from server.config import (
    API_VERSION,
    HOST_NAME,
    LOG_FILE,
    OS_NAME,
    SERVER_VERSION,
    broadcast_system_event,
    cli_args,
    get_active_clients,
    get_clients_snapshot,
    load_clients_data,
    load_settings,
    logger,
    notify_web_subscribers,
    runtime_state,
    save_clients_data,
    save_settings,
    subscribe_web,
    unsubscribe_web,
)
from server.dashboard_ui import load_favicon_bytes, load_static_asset_with_etag, render_dashboard_html
from server.network import detect_adapters, get_cached_network_check, get_cert_sha256_fingerprint
from server.routes_web_system import register_web_system_routes
from server.routes_web_vlc import register_web_vlc_routes
from server.runtime_state import QR_MAX_AGE_SECONDS, generate_admin_pin
from server.system_controls import get_scheduled_power_state
from server.tray import stop_active_tray
from server.updates import update_checker
from server.vlc import (
    check_vlc_http_running,
    check_vlc_installed,
    get_allowed_media_folders,
    get_allowed_media_folders_status,
    get_vlc_end_action_state,
    get_vlc_instance_info,
    vlc_event_broker,
)
from server.web_helpers import (
    build_pairing_qr_payload,
    build_web_state_payload,
    etag_matches,
    perform_graceful_shutdown_impl,
    read_sanitized_log_tail,
)

_QR_CACHE_LOCK = threading.Lock()
_QR_CACHE = {"key": None, "admin_qr": "", "guest_qr": ""}
_GUEST_PRUNE_LOCK = threading.Lock()
_GUEST_PRUNE_INTERVAL_SEC = 60.0
_LAST_GUEST_PRUNE_MONO = 0.0


def _clear_qr_cache():
    with _QR_CACHE_LOCK:
        _QR_CACHE["key"] = None
        _QR_CACHE["admin_qr"] = ""
        _QR_CACHE["guest_qr"] = ""


def _maybe_prune_expired_guests(settings=None, force=False):
    """Throttle automatic guest expiry sweeps on dashboard polls."""
    global _LAST_GUEST_PRUNE_MONO
    now_mono = time.monotonic()
    with _GUEST_PRUNE_LOCK:
        if not force and _LAST_GUEST_PRUNE_MONO > 0.0 and (now_mono - _LAST_GUEST_PRUNE_MONO) < _GUEST_PRUNE_INTERVAL_SEC:
            return []
        _LAST_GUEST_PRUNE_MONO = now_mono
    return prune_expired_guest_clients(settings=settings)


def _resolve_web_dep(attr_name, fallback):
    mod = sys.modules.get(__name__)
    return getattr(mod, attr_name, fallback) if mod is not None else fallback


def _get_cached_pairing_qrs(
    *,
    server_id,
    hostname_val,
    active_ip,
    subnet_prefix,
    server_port,
    vlc_port,
    auth_token,
    cert_fp,
    ts_now,
):
    cache_key = (
        server_id,
        hostname_val,
        active_ip,
        subnet_prefix,
        server_port,
        vlc_port,
        auth_token,
        cert_fp,
        ts_now,
    )
    with _QR_CACHE_LOCK:
        if _QR_CACHE["key"] == cache_key:
            return _QR_CACHE["admin_qr"], _QR_CACHE["guest_qr"]

    admin_sig = compute_qr_hmac(active_ip, server_port, "admin", ts_now, auth_token, cert_fp=cert_fp)
    guest_sig = compute_qr_hmac(active_ip, server_port, "guest", ts_now, auth_token, cert_fp=cert_fp)
    admin_payload = build_pairing_qr_payload(
        server_id=server_id,
        hostname=hostname_val,
        active_ip=active_ip,
        subnet_prefix=subnet_prefix,
        server_port=server_port,
        vlc_port=vlc_port,
        role="admin",
        os_name=OS_NAME,
        ts_now=ts_now,
        sig=admin_sig,
        cert_fp=cert_fp,
    )
    guest_payload = build_pairing_qr_payload(
        server_id=server_id,
        hostname=hostname_val,
        active_ip=active_ip,
        subnet_prefix=subnet_prefix,
        server_port=server_port,
        vlc_port=vlc_port,
        role="guest",
        os_name=OS_NAME,
        ts_now=ts_now,
        sig=guest_sig,
        cert_fp=cert_fp,
    )
    admin_qr = json.dumps(admin_payload, separators=(",", ":"))
    guest_qr = json.dumps(guest_payload, separators=(",", ":"))

    with _QR_CACHE_LOCK:
        _QR_CACHE["key"] = cache_key
        _QR_CACHE["admin_qr"] = admin_qr
        _QR_CACHE["guest_qr"] = guest_qr
    return admin_qr, guest_qr


def _read_sanitized_log_tail(tail_lines=150):
    """Read the last N lines of the server log file with current secrets redacted."""
    secrets_to_redact = runtime_state.get_redact_secrets()
    return read_sanitized_log_tail(
        _resolve_web_dep("LOG_FILE", LOG_FILE),
        tail_lines=tail_lines,
        secrets_to_redact=secrets_to_redact,
    )


def perform_graceful_shutdown(reason="Web Management Dashboard", allow_hard_exit=True):
    """Flush pending config writes, close tray & WSGI sockets, flush logs, and exit cleanly."""
    perform_graceful_shutdown_impl(
        reason=reason,
        allow_hard_exit=allow_hard_exit,
        flush_cb=_resolve_web_dep("flush_client_persist_executor", flush_client_persist_executor),
        stop_tray_cb=_resolve_web_dep("stop_active_tray", stop_active_tray),
        runtime_state_obj=runtime_state,
        logger_obj=logger,
    )


def schedule_graceful_shutdown(reason="Web Management Dashboard", delay_sec=0.35, allow_hard_exit=True):
    def _worker():
        if delay_sec > 0:
            time.sleep(delay_sec)
        perform_graceful_shutdown(reason=reason, allow_hard_exit=allow_hard_exit)

    threading.Thread(target=_worker, daemon=True, name="GracefulShutdown").start()


def register_web_routes(app):
    """Register localhost-only web management dashboard HTML, push SSE, and admin APIs."""
    register_web_vlc_routes(app, _resolve_web_dep)
    register_web_system_routes(app, _resolve_web_dep, schedule_graceful_shutdown, _read_sanitized_log_tail)

    @app.route("/favicon.ico", methods=["GET"])
    def favicon():
        icon_bytes, mimetype = load_favicon_bytes()
        return Response(
            icon_bytes,
            status=200,
            mimetype=mimetype,
            headers={"Cache-Control": "public, max-age=86400"},
        )

    @app.route("/static/<path:asset_name>", methods=["GET"])
    def web_static_asset(asset_name):
        content, mimetype, etag = load_static_asset_with_etag(asset_name)
        if content is None:
            return Response("Not found", status=404, mimetype="text/plain")
        is_immutable_font = str(asset_name).strip().lower().endswith(".ttf")
        cache_control = "public, max-age=604800, immutable" if is_immutable_font else "no-cache"
        headers = {"Cache-Control": cache_control, "ETag": etag}
        if etag_matches(request.headers.get("If-None-Match", ""), etag):
            return Response(status=304, headers=headers)
        return Response(
            content,
            status=200,
            mimetype=mimetype,
            headers=headers,
        )

    @app.route("/", methods=["GET"])
    def web_dashboard_index():
        rendered = render_dashboard_html(
            csrf_token=runtime_state.dashboard_csrf_token,
        )
        return Response(
            rendered,
            mimetype="text/html",
            headers={
                "Cache-Control": "no-store, no-cache, must-revalidate, max-age=0",
                "Content-Security-Policy": (
                    "default-src 'self'; script-src 'self'; style-src 'self'; "
                    "img-src 'self' data:; connect-src 'self'; object-src 'none'; "
                    "base-uri 'self'; frame-ancestors 'none'"
                ),
            },
        )

    @app.route("/api/web/events", methods=["GET"])
    def api_web_events():
        sub_queue = subscribe_web(maxsize=32)

        def event_stream():
            try:
                init_payload = json.dumps({"event": "connected", "timestamp": time.time()})
                yield f"data: {init_payload}\n\n"
                while not runtime_state.shutdown_event.is_set():
                    try:
                        raw_msg = sub_queue.get(timeout=15.0)
                        if raw_msg is None:
                            continue
                        yield f"data: {raw_msg}\n\n"
                    except queue.Empty:
                        yield ": keep-alive\n\n"
            finally:
                unsubscribe_web(sub_queue)

        return Response(
            stream_with_context(event_stream()),
            mimetype="text/event-stream",
            headers={
                "Cache-Control": "no-cache",
                "X-Accel-Buffering": "no",
                "Connection": "keep-alive",
            },
        )

    @app.route("/api/web/state", methods=["GET"])
    def api_web_state():
        st = load_settings()
        _maybe_prune_expired_guests(settings=st)
        adapters = _resolve_web_dep("detect_adapters", detect_adapters)()
        vlc_port, vlc_pass = runtime_state.get_vlc_config()
        vlc_inst = check_vlc_installed()
        cached_vlc_run = vlc_event_broker.get_cached_http_status(vlc_port)
        vlc_run = (
            cached_vlc_run
            if cached_vlc_run is not None
            else _resolve_web_dep("check_vlc_http_running", check_vlc_http_running)(vlc_port)
        )
        vlc_diag = get_vlc_instance_info(vlc_port=vlc_port, http_reachable=vlc_run)
        cdata = get_clients_snapshot()
        net = runtime_state.get_network_snapshot()

        active_ip = net["active_ip"]
        if not active_ip and adapters:
            active_ip = adapters[0]["ip"]
        matched_ad = next((ad for ad in adapters if ad.get("ip") == active_ip), None)
        if not matched_ad and net.get("selected_adapter"):
            matched_ad = net["selected_adapter"]
        subnet_prefix = int((matched_ad or {}).get("subnet_prefix", 24) or 24)

        cert_fp = get_cert_sha256_fingerprint(getattr(cli_args, "cert", None))
        force_qr = request.args.get("refresh_qr") == "1"
        ts_now = runtime_state.get_or_refresh_qr_ts(active_ip, force_refresh=force_qr, cert_fp=cert_fp)

        rt = runtime_state.get_server_runtime_snapshot()
        server_port = rt["port"]
        auth_token = rt["auth_token"]
        admin_pin = rt["admin_pin"]
        server_id = rt["server_id"]

        hostname_val = HOST_NAME or "PC"
        admin_qr, guest_qr = _get_cached_pairing_qrs(
            server_id=server_id,
            hostname_val=hostname_val,
            active_ip=active_ip,
            subnet_prefix=subnet_prefix,
            server_port=server_port,
            vlc_port=vlc_port,
            auth_token=auth_token,
            cert_fp=cert_fp,
            ts_now=ts_now,
        )

        resolved_log_file = _resolve_web_dep("LOG_FILE", LOG_FILE)
        log_dir = os.path.dirname(os.path.abspath(resolved_log_file)) if resolved_log_file else ""

        payload = build_web_state_payload(
            server_id=server_id,
            server_version=SERVER_VERSION,
            api_version=API_VERSION,
            hostname=HOST_NAME,
            os_name=OS_NAME,
            server_port=server_port,
            active_ip=active_ip,
            subnet_prefix=subnet_prefix,
            net_snapshot=net,
            adapters=adapters,
            settings=st,
            vlc_inst=vlc_inst,
            vlc_run=vlc_run,
            vlc_port=vlc_port,
            has_vlc_password=bool(vlc_pass),
            vlc_diag=vlc_diag,
            admin_pin=admin_pin,
            has_auth_token=bool(auth_token),
            guest_vlc_only=is_guest_vlc_only(settings=st),
            guest_auto_expire_days=get_guest_auto_expire_days(settings=st),
            admin_qr=admin_qr,
            guest_qr=guest_qr,
            ts_now=ts_now,
            qr_ttl_seconds=QR_MAX_AGE_SECONDS,
            clients=_serialize_clients(cdata.get("devices", {})),
            active_clients_count=len(get_active_clients()),
            autostart_status=get_autostart_status(),
            scheduled_power=get_scheduled_power_state(),
            vlc_end_action=get_vlc_end_action_state(),
            vlc_media_folders=get_allowed_media_folders(),
            vlc_media_folders_status=get_allowed_media_folders_status(),
            network_check=get_cached_network_check(),
            log_dir=log_dir,
            updates_status=update_checker.get_status(settings=st),
            csrf_token=runtime_state.dashboard_csrf_token,
        )
        resp = jsonify(payload)
        resp.headers["Cache-Control"] = "no-store, no-cache, must-revalidate, max-age=0"
        return resp

    @app.route("/api/web/secrets/reveal", methods=["POST"])
    def api_web_reveal_secret():
        data = request.get_json(silent=True) or {}
        field = str(data.get("field", "")).strip() if isinstance(data, dict) else ""
        if field == "token":
            value = runtime_state.get_server_runtime_snapshot()["auth_token"]
        elif field == "vlc_password":
            _, value = runtime_state.get_vlc_config()
        else:
            return jsonify({"error": "Invalid secret field"}), 400
        resp = jsonify({"field": field, "value": value or ""})
        resp.headers["Cache-Control"] = "no-store, no-cache, must-revalidate, max-age=0"
        return resp

    @app.route("/api/web/adapter", methods=["POST"])
    def api_web_adapter():
        data = request.get_json(silent=True) or {}
        chosen_ip = str(data.get("ip", "")).strip()
        detect_fn = _resolve_web_dep("detect_adapters", detect_adapters)
        matched = next((ad for ad in detect_fn(force=True) if ad["ip"] == chosen_ip), None)
        if matched:
            runtime_state.set_adapter(matched)
            st = load_settings()
            st["selected_adapter_ip"] = matched["ip"]
            save_settings(st)
            notify_web_subscribers("adapter_changed", {"ip": matched["ip"]})
            return jsonify({"status": "ok", "adapter": matched})
        return jsonify({"error": "Adapter not found"}), 400

    @app.route("/api/web/token/rotate", methods=["POST"])
    def api_web_rotate_token():
        new_token = secrets.token_hex(24)
        runtime_state.set_auth_token(new_token)
        runtime_state.invalidate_qr_cache()
        _clear_qr_cache()
        request_nonce_cache.reset()
        st = load_settings()
        st["master_token"] = new_token
        save_settings(st)
        broadcast_system_event("token_rotated", {"timestamp": time.time()})
        logger.info("[Security] Master Auth Token rotated via Web Dashboard.")
        return jsonify({"status": "ok", "token": new_token})

    @app.route("/api/web/pin/randomize", methods=["POST"])
    def api_web_randomize_pin():
        new_pin = generate_admin_pin()
        runtime_state.set_admin_pin(new_pin)
        cdata = load_clients_data()
        cdata["admin_pin"] = new_pin
        save_clients_data(cdata)
        notify_web_subscribers("pin_randomized", {"timestamp": time.time()})
        logger.info("[Security] Admin pairing code randomized via Web Dashboard.")
        return jsonify({"status": "ok", "pin": new_pin})

    @app.route("/api/web/clients/revoke", methods=["POST"])
    def api_web_revoke_client():
        data = request.get_json(silent=True) or {}
        target_id = str(data.get("device_id", "")).strip()
        found_key = revoke_client_by_id(target_id, source_device_id="web_dashboard")
        if found_key:
            return jsonify({"status": "revoked", "device_id": found_key})
        return jsonify({"error": "Device not found"}), 404

    @app.route("/api/web/clients/revoke-guests", methods=["POST"])
    def api_web_revoke_all_guests():
        result = revoke_all_guest_clients(source_device_id="web_dashboard")
        return jsonify({"status": "ok", **result})

    @app.route("/api/web/clients/role", methods=["POST"])
    def api_web_client_role():
        data = request.get_json(silent=True) or {}
        if not isinstance(data, dict):
            return jsonify({"error": "Invalid JSON object"}), 400
        try:
            updated = set_client_role_by_id(
                data.get("device_id", ""),
                data.get("role", ""),
                source_device_id="web_dashboard",
            )
            if not updated:
                return jsonify({"error": "Device not found"}), 404
            return jsonify({"status": "ok", "client": updated})
        except ValueError as ve:
            return jsonify({"error": str(ve)}), 400

    @app.route("/api/web/clients/rename", methods=["POST"])
    def api_web_client_rename():
        data = request.get_json(silent=True) or {}
        if not isinstance(data, dict):
            return jsonify({"error": "Invalid JSON object"}), 400
        try:
            updated = rename_client_by_id(
                data.get("device_id", ""),
                data.get("name", ""),
                source_device_id="web_dashboard",
            )
            if not updated:
                return jsonify({"error": "Device not found"}), 404
            return jsonify({"status": "ok", "client": updated})
        except ValueError as ve:
            return jsonify({"error": str(ve)}), 400

    @app.route("/api/web/security/guest-policy", methods=["POST"])
    def api_web_guest_policy():
        data = request.get_json(silent=True) or {}
        if not isinstance(data, dict) or (
            "guest_vlc_only" not in data and "guest_auto_expire_days" not in data
        ):
            return jsonify({"error": "Missing 'guest_vlc_only' or 'guest_auto_expire_days' field"}), 400
        st = load_settings()
        if "guest_vlc_only" in data:
            st["guest_vlc_only"] = bool(data.get("guest_vlc_only"))
        if "guest_auto_expire_days" in data:
            try:
                days = int(data.get("guest_auto_expire_days") or 0)
            except (TypeError, ValueError):
                return jsonify({"error": "Invalid 'guest_auto_expire_days' value"}), 400
            if days not in (0, 7, 30):
                return jsonify({"error": "'guest_auto_expire_days' must be 0, 7, or 30"}), 400
            st["guest_auto_expire_days"] = days
        save_settings(st)
        pruned_ids = _maybe_prune_expired_guests(settings=st, force=True)
        enabled = bool(st.get("guest_vlc_only", False))
        expire_days = int(st.get("guest_auto_expire_days", 0) or 0)
        ver = broadcast_system_event(
            "guest_policy_changed",
            {"guest_vlc_only": enabled, "guest_auto_expire_days": expire_days},
            source_device_id="web_dashboard",
        )
        logger.info(
            "[Security] Guest policy updated via Web Dashboard (vlc_only=%s, auto_expire_days=%s).",
            enabled,
            expire_days,
        )
        return jsonify(
            {
                "status": "ok",
                "guest_vlc_only": enabled,
                "guest_auto_expire_days": expire_days,
                "pruned_count": len(pruned_ids),
                "state_version": ver,
            }
        )

    @app.route("/api/web/dismiss-ip-alert", methods=["POST"])
    def api_web_dismiss_ip():
        runtime_state.dismiss_ip_alert()
        notify_web_subscribers("ip_alert_dismissed")
        return jsonify({"status": "ok"})
