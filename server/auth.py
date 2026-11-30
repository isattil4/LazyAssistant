# Request authentication, HMAC-SHA256 verification, QR pairing signature validation, and role-based access control hooks.
import hashlib
import hmac
import html
import threading
import time
import urllib.parse
from functools import wraps

from flask import Response, has_request_context, jsonify, request

from server.config import (
    CLIENT_ACTIVE_TTL_SECONDS,
    REPLAY_WINDOW_SECONDS,
    get_clients_snapshot,
    get_device_role,
    load_clients_data,
    logger,
    notify_web_subscribers,
    record_client_activity,
    broadcast_system_event,
    runtime_state,
    update_clients_data,
)
from server.network import detect_adapters
from server.vlc import vlc_event_broker

# =============================================================================
# Security Helpers, Request Guards & Flask Hooks
# =============================================================================


def get_multi_header(*names, default=""):
    for name in names:
        val = request.headers.get(name)
        if val:
            return val
    return default


def is_localhost_ip(remote_ip):
    if not remote_ip:
        return False
    ip_str = str(remote_ip).strip().lower()
    return ip_str in ("127.0.0.1", "::1", "localhost", "::ffff:127.0.0.1") or ip_str.startswith("127.") or ip_str.startswith("::ffff:127.")


def is_localhost_origin(origin_or_referer):
    if not origin_or_referer:
        return True
    try:
        parsed = urllib.parse.urlparse(origin_or_referer)
        host = (parsed.hostname or "").lower()
        return host in ("localhost", "127.0.0.1", "::1")
    except Exception:
        return False


def require_admin(action_label="This action"):
    def decorator(fn):
        @wraps(fn)
        def wrapper(*args, **kwargs):
            if getattr(request, "_client_role", "guest") != "admin":
                return (
                    jsonify(
                        {
                            "error": f"Forbidden: {action_label} is restricted to Admin devices. Your device is connected as Guest."
                        }
                    ),
                    403,
                )
            return fn(*args, **kwargs)

        return wrapper

    return decorator


def compute_qr_hmac(host, port, role, ts, secret):
    if not secret:
        return ""
    data_str = f"v=1&host={host}&port={port}&role={role.lower()}&ts={ts}"
    return hmac.new(secret.encode("utf-8"), data_str.encode("utf-8"), hashlib.sha256).hexdigest()


def verify_qr_signature(role, ts, sig, host="", port=0):
    if not sig or not ts:
        return False
    with runtime_state._lock:
        master_token = runtime_state.auth_token
        admin_pin = runtime_state.admin_pin
        server_port = runtime_state.port

    candidate_secrets = set()
    if master_token:
        candidate_secrets.add(master_token)
    if admin_pin:
        candidate_secrets.add(admin_pin)

    cdata = load_clients_data()
    for dev in cdata.get("devices", {}).values():
        if dev.get("role") == "admin" and dev.get("token"):
            candidate_secrets.add(dev["token"])

    candidate_ports = [port] if port else []
    if server_port not in candidate_ports:
        candidate_ports.append(server_port)

    candidate_hosts = []
    if host:
        candidate_hosts.append(host)
    if has_request_context() and request and request.host:
        h = request.host.split(":")[0]
        if h and h not in candidate_hosts:
            candidate_hosts.append(h)
    try:
        for adapter in detect_adapters():
            ip = adapter.get("ip")
            if ip and ip not in candidate_hosts:
                candidate_hosts.append(ip)
    except Exception:
        pass

    sig_lower = sig.strip().lower()
    for secret in candidate_secrets:
        for chost in candidate_hosts:
            for cport in candidate_ports:
                expected = compute_qr_hmac(chost, cport, role, ts, secret).lower()
                if expected and hmac.compare_digest(expected, sig_lower):
                    return True
    return False


def _validate_hmac_timestamp(ts_raw):
    try:
        ts_val = float(ts_raw)
    except (ValueError, TypeError):
        return False
    # Android sends epoch milliseconds (13 digits); tolerate seconds (10 digits) as well
    ts_seconds = ts_val / 1000.0 if ts_val > 1e12 else ts_val
    return abs(time.time() - ts_seconds) <= REPLAY_WINDOW_SECONDS


def _serialize_clients(devices_dict):
    now = time.time()
    result = []
    for did, dinfo in devices_dict.items():
        stored_last_seen = float(dinfo.get("last_seen", 0) or 0)
        live_last_seen = float(runtime_state.get_client_last_seen(did) or 0)
        effective_last_seen = max(stored_last_seen, live_last_seen)
        is_active = runtime_state.is_client_active(did) or (
            effective_last_seen > 0 and (now - effective_last_seen) < CLIENT_ACTIVE_TTL_SECONDS
        )
        result.append(
            {
                "device_id": did,
                "name": dinfo.get("name", did),
                "role": dinfo.get("role", "guest"),
                "paired_at": dinfo.get("paired_at", 0),
                "last_seen": effective_last_seen,
                "last_ip": dinfo.get("last_ip", ""),
                "is_active": is_active,
            }
        )
    return result


def revoke_client_by_id(target_id, source_device_id=None):
    target_id = str(target_id or "").strip()
    if not target_id:
        return None

    def _revoke_mutator(cdata):
        devices = cdata.setdefault("devices", {})
        revoked_devices = cdata.setdefault("revoked_devices", {})
        found = None
        if target_id in devices:
            found = target_id
        else:
            for did, dinfo in devices.items():
                if did.lower() == target_id.lower() or dinfo.get("name", "").lower() == target_id.lower():
                    found = did
                    break

        if found:
            removed = devices.pop(found)
            revoked_devices[found] = time.time()
            return found, removed.get("name", found)
        return None, None

    found_key, device_name = update_clients_data(_revoke_mutator)
    if not device_name:
        device_name = target_id

    act = runtime_state.pop_active_client(found_key or target_id)
    if act:
        device_name = act.get("name", device_name)
        if not found_key:
            found_key = target_id

            def _record_active_revoke(cdata):
                cdata.setdefault("revoked_devices", {})[found_key] = time.time()

            update_clients_data(_record_active_revoke)

    if found_key:
        runtime_state.bump_device_generation(found_key)
        broadcast_system_event(
            "client_revoked",
            {"device_id": found_key, "name": device_name},
            source_device_id=source_device_id,
        )
        vlc_event_broker.wake_all_subscribers()
        notify_web_subscribers("client_revoked", {"device_id": found_key})
        logger.info("[Pairing] Revoked access for device '%s' (%s).", device_name, found_key)
        return found_key
    return None


def register_auth_hooks(app):
    """Attach global Flask error handlers, localhost dashboard guard, and mobile auth middleware."""

    @app.errorhandler(ValueError)
    def handle_value_error(e):
        return jsonify({"error": str(e)}), 400

    @app.errorhandler(403)
    def handle_forbidden_error(e):
        return jsonify({"error": getattr(e, "description", "Forbidden: Access denied.")}), 403

    @app.errorhandler(401)
    def handle_unauthorized_error(e):
        return jsonify({"error": getattr(e, "description", "Unauthorized: Valid token or PIN required.")}), 401

    @app.errorhandler(500)
    def handle_internal_error(e):
        return jsonify({"error": "Internal server error occurred on PC companion."}), 500

    @app.before_request
    def guard_web_dashboard():
        if not (
            request.path == "/"
            or request.path.startswith("/api/web/")
            or request.path.startswith("/static/")
        ):
            return None

        if not is_localhost_ip(request.remote_addr):
            if request.path.startswith("/api/web/"):
                return jsonify({"error": "Forbidden: Localhost administration only."}), 403
            safe_ip = html.escape(str(request.remote_addr or "unknown"))
            denied_html = (
                "<!DOCTYPE html><html><head><meta charset='utf-8'>"
                "<title>403 Forbidden - Localhost Only</title>"
                "<style>body { background: #0b1120; color: #f8fafc; font-family: system-ui, -apple-system, sans-serif; "
                "display: flex; align-items: center; justify-content: center; height: 100vh; margin: 0; }"
                ".card { background: #151f32; border: 1px solid #ef4444; border-radius: 16px; padding: 36px; max-width: 500px; text-align: center; "
                "box-shadow: 0 25px 50px -12px rgba(0,0,0,0.5); }"
                "h1 { color: #ef4444; margin-top: 0; font-size: 24px; font-weight: 700; }"
                "p { color: #94a3b8; font-size: 14px; line-height: 1.6; margin: 12px 0; }"
                ".ip { font-family: monospace; background: #0b1120; padding: 4px 8px; border-radius: 6px; color: #f59e0b; border: 1px solid #2e3d56; }"
                "</style></head><body>"
                "<div class='card'>"
                "<h1>Access Denied (403)</h1>"
                "<p>The Lazy Assistant Web Management Dashboard is strictly restricted to local administration on the host PC "
                "(<span class='ip'>localhost</span>) for security.</p>"
                f"<p>Detected Remote IP: <span class='ip'>{safe_ip}</span></p>"
                "<p>Mobile devices should connect using the Lazy Assistant Android application.</p>"
                "</div></body></html>"
            )
            return Response(denied_html, status=403, mimetype="text/html")

        if request.path.startswith("/api/web/") and request.method in ("POST", "PUT", "DELETE", "PATCH"):
            origin = request.headers.get("Origin") or request.headers.get("Referer") or ""
            if origin and not is_localhost_origin(origin):
                return jsonify({"error": "Forbidden: Cross-origin request rejected."}), 403
            csrf_header = request.headers.get("X-CSRF-Token", "")
            if not csrf_header or not hmac.compare_digest(csrf_header, runtime_state.dashboard_csrf_token):
                return jsonify({"error": "Forbidden: Missing or invalid dashboard CSRF token."}), 403
        return None

    @app.before_request
    def authenticate_request():
        if (
            request.path in ("/", "/favicon.ico", "/health", "/pair")
            or request.path.startswith("/api/web/")
            or request.path.startswith("/static/")
        ):
            return None

        raw_device_id = get_multi_header(
            "X-LazyAss-Device-Id",
            "X-LazyAssistant-Device-Id",
            "X-DeskPulse-Device-Id",
            "X-Device-Id",
            default="",
        ).strip()
        raw_device_name = get_multi_header(
            "X-LazyAss-Device-Name",
            "X-LazyAssistant-Device-Name",
            "X-DeskPulse-Device-Name",
            "X-Device-Name",
            default="",
        ).strip()

        auth_header = request.headers.get("Authorization", "")
        custom_token = get_multi_header("X-LazyAssistant-Token", "X-LazyAss-Token", "X-DeskPulse-Token")
        token = ""
        if auth_header.startswith("Bearer "):
            token = auth_header[7:].strip()
        elif custom_token:
            token = custom_token.strip()

        with runtime_state._lock:
            master_token = runtime_state.auth_token

        cdata = get_clients_snapshot()
        known_devices = cdata.get("devices", {})
        revoked_devices = cdata.get("revoked_devices", {})
        is_valid_device_token = False
        matched_did = None
        auto_register_alias = False
        matched_alias_info = None
        if token:
            if raw_device_id and raw_device_id in known_devices and hmac.compare_digest(
                known_devices[raw_device_id].get("token", ""), token
            ):
                is_valid_device_token = True
                matched_did = raw_device_id
            else:
                for did, dinfo in known_devices.items():
                    if dinfo.get("token") and hmac.compare_digest(dinfo["token"], token):
                        is_valid_device_token = True
                        matched_did = did
                        if (
                            raw_device_id
                            and raw_device_id != "default_device"
                            and raw_device_id != did
                            and raw_device_id not in revoked_devices
                        ):
                            auto_register_alias = True
                            matched_alias_info = dict(dinfo)
                            matched_did = raw_device_id
                        break

        device_id = raw_device_id
        device_name = raw_device_name
        if not device_id or device_id == "default_device":
            if matched_did:
                device_id = matched_did
                if not device_name:
                    device_name = known_devices.get(matched_did, {}).get("name", "")
            else:
                active_by_ip = runtime_state.find_active_device_by_ip(request.remote_addr)
                if active_by_ip:
                    device_id = active_by_ip["device_id"]
                    if not device_name:
                        device_name = active_by_ip.get("name", "")
                else:
                    same_ip_paired = [
                        (did, dinfo)
                        for did, dinfo in known_devices.items()
                        if dinfo.get("last_ip") == request.remote_addr
                    ]
                    if len(same_ip_paired) == 1:
                        device_id = same_ip_paired[0][0]
                        if not device_name:
                            device_name = same_ip_paired[0][1].get("name", "")
        if not device_id:
            device_id = "default_device"

        if (
            (raw_device_id and raw_device_id != "default_device" and raw_device_id in revoked_devices)
            or (device_id and device_id != "default_device" and device_id in revoked_devices)
        ):
            return (
                jsonify(
                    {
                        "error": "Access revoked: This device was revoked by the PC host. Re-pair with PIN or QR code to reconnect.",
                        "revoked": True,
                    }
                ),
                401,
            )

        if not device_name:
            if device_id in known_devices and known_devices[device_id].get("name"):
                device_name = known_devices[device_id]["name"]
            else:
                device_name = request.remote_addr or "Unknown"

        is_master_match = bool(master_token and token and hmac.compare_digest(master_token, token))
        is_authenticated = is_master_match or is_valid_device_token
        if not is_authenticated:
            if master_token or request.path not in ("/status", "/events"):
                return (
                    jsonify(
                        {
                            "error": "Authentication required: PC server requires an Auth Token or paired device PIN, "
                            "but your app profile has an invalid or missing token."
                        }
                    ),
                    401,
                )

        sig = get_multi_header("X-LazyAssistant-Signature", "X-LazyAss-Signature", "X-DeskPulse-Signature")
        ts = get_multi_header("X-LazyAssistant-Timestamp", "X-LazyAss-Timestamp", "X-DeskPulse-Timestamp")
        if sig and ts:
            if not _validate_hmac_timestamp(ts):
                return jsonify({"error": "Forbidden: Request timestamp expired or outside replay window."}), 403
            body_str = request.get_data(as_text=True) if request.content_length else ""
            payload = f"{ts}\n{request.method.upper()}\n{request.path}\n{body_str}"
            effective_key = token if is_valid_device_token else master_token
            if effective_key:
                expected = hmac.new(effective_key.encode("utf-8"), payload.encode("utf-8"), hashlib.sha256).hexdigest()
                if not hmac.compare_digest(sig.strip().lower(), expected.lower()):
                    return jsonify({"error": "Forbidden: HMAC signature mismatch"}), 403

        first_connect = runtime_state.record_connection()
        if first_connect:
            logger.info(
                "[Connection] Client connected from %s (%s %s).",
                request.remote_addr,
                request.method,
                request.path,
            )

        record_client_activity(device_id, device_name, request.remote_addr)
        request._device_id = device_id
        request._device_name = device_name
        request._is_authenticated = is_authenticated
        request._is_master_match = is_master_match
        request._client_role = get_device_role(device_id, provided_token=token, cdata=cdata)
        request._paired_clients_count = len(known_devices)

        need_persist = auto_register_alias
        if not need_persist and device_id in known_devices:
            now = time.time()
            dinfo = known_devices[device_id]
            prev_seen = float(dinfo.get("last_seen", 0) or 0)
            prev_ip = dinfo.get("last_ip", "")
            prev_name = dinfo.get("name", "")
            new_name = raw_device_name or prev_name or device_name
            if (now - prev_seen) >= 20.0 or prev_ip != request.remote_addr or new_name != prev_name:
                need_persist = True

        if need_persist:
            now = time.time()
            remote_ip = request.remote_addr
            if device_id in known_devices:
                # Optimistically update in-memory snapshot immediately so concurrent polls don't duplicate disk writes
                dinfo_mem = known_devices[device_id]
                dinfo_mem["last_seen"] = now
                dinfo_mem["last_ip"] = remote_ip
                if raw_device_name:
                    dinfo_mem["name"] = raw_device_name

            def _persist_client_seen(live_cdata):
                live_devices = live_cdata.setdefault("devices", {})
                live_revoked = live_cdata.get("revoked_devices", {})
                if device_id in live_revoked:
                    return False
                if auto_register_alias and device_id not in live_devices and matched_alias_info is not None:
                    alias_copy = dict(matched_alias_info)
                    alias_copy["device_id"] = device_id
                    live_devices[device_id] = alias_copy
                if device_id in live_devices:
                    target = live_devices[device_id]
                    new_name = raw_device_name or target.get("name", "") or device_name
                    target["last_seen"] = now
                    target["last_ip"] = remote_ip
                    if new_name:
                        target["name"] = new_name
                    return True
                return False

            if auto_register_alias:
                update_clients_data(_persist_client_seen)
            else:
                threading.Thread(
                    target=update_clients_data,
                    args=(_persist_client_seen,),
                    daemon=True,
                ).start()
        return None
