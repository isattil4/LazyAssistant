# Request authentication, HMAC-SHA256 verification, QR pairing signature validation, and role-based access control hooks.
from functools import wraps
import hmac
import html
import time

from flask import Response, has_request_context, jsonify, request

from server.auth_clients import (  # noqa: F401
    _CLIENT_PERSIST_EXECUTOR,
    _resolve_device_token_and_id,
    _serialize_clients,
    ensure_device_discovery_key,
    flush_client_persist_executor,
    rename_client_by_id,
    revoke_client_by_id,
    set_client_role_by_id,
)
from server.auth_guards import (  # noqa: F401
    PairRateLimiter,
    RequestNonceCache,
    canonical_query_string,
    canonical_request_path,
    compute_qr_hmac,
    compute_request_hmac,
    is_localhost_host_header,
    is_localhost_ip,
    is_localhost_origin,
)
from server.config import (
    QR_MAX_AGE_SECONDS,
    REPLAY_WINDOW_SECONDS,
    cli_args,
    get_clients_snapshot,
    get_device_role,
    load_clients_data,
    load_settings,
    logger,
    record_client_activity,
    runtime_state,
    update_clients_data,
)
from server.network import detect_adapters, get_cert_sha256_fingerprint

pair_rate_limiter = PairRateLimiter()
request_nonce_cache = RequestNonceCache()


def reset_security_state_for_tests():
    pair_rate_limiter.reset()
    request_nonce_cache.reset()


def get_multi_header(*names, default=""):
    for name in names:
        val = request.headers.get(name)
        if val:
            return val
    return default


def _is_request_tls():
    environ = getattr(request, "environ", None) or {}
    if environ.get("LAZYASS_TLS") == "1":
        return True
    if environ.get("wsgi.url_scheme", "").lower() == "https":
        return True
    if str(getattr(request, "scheme", "") or "").lower() == "https":
        return True
    return bool(getattr(request, "is_secure", False))


def check_remote_tls_requirement():
    """Enforce HTTPS/TLS for non-localhost API requests whenever TLS serving is active."""
    environ = getattr(request, "environ", None) or {}
    tls_required = runtime_state.is_tls_serving() or environ.get("LAZYASS_TLS_REQUIRED") == "1"
    if not tls_required or is_localhost_ip(request.remote_addr) or _is_request_tls():
        return None
    return (
        jsonify({"error": "TLS required for remote API access. Reconnect using HTTPS."}),
        426,
    )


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


def is_guest_vlc_only():
    try:
        return bool(load_settings().get("guest_vlc_only", False))
    except Exception:
        return False


def require_guest_system_control_allowed(action_label="System controls"):
    def decorator(fn):
        @wraps(fn)
        def wrapper(*args, **kwargs):
            if getattr(request, "_client_role", "guest") != "admin" and is_guest_vlc_only():
                return (
                    jsonify(
                        {
                            "error": f"Forbidden: {action_label} is disabled for Guest devices by the PC host (VLC Playback Only mode).",
                            "guest_vlc_only": True,
                        }
                    ),
                    403,
                )
            return fn(*args, **kwargs)

        return wrapper

    return decorator


def _is_qr_timestamp_valid(ts_raw, now=None):
    try:
        ts_val = float(ts_raw)
    except (ValueError, TypeError):
        return False
    if ts_val <= 0:
        return False
    ts_seconds = ts_val / 1000.0 if ts_val > 1e12 else ts_val
    cur = time.time() if now is None else float(now)
    return -60.0 <= (cur - ts_seconds) <= QR_MAX_AGE_SECONDS


def verify_qr_signature(role, ts, sig, host="", port=0, cert_fp="", now=None):
    if not sig or not _is_qr_timestamp_valid(ts, now=now):
        return False
    with runtime_state._lock:
        master_token = runtime_state.auth_token
        server_port = runtime_state.port

    # Never accept the low-entropy 4-digit admin_pin as an HMAC signing secret.
    candidate_secrets = {master_token} if master_token else set()
    cdata = load_clients_data()
    for dev in cdata.get("devices", {}).values():
        if dev.get("role") == "admin" and dev.get("token"):
            candidate_secrets.add(dev["token"])

    candidate_ports = [port] if port else []
    if server_port not in candidate_ports:
        candidate_ports.append(server_port)

    candidate_hosts = [host] if host else []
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

    server_fp = get_cert_sha256_fingerprint(getattr(cli_args, "cert", None))
    clean_req_fp = str(cert_fp or "").strip().lower()
    candidate_fps = []
    for cfp in (clean_req_fp, server_fp, ""):
        if cfp not in candidate_fps:
            candidate_fps.append(cfp)

    sig_lower = sig.strip().lower()
    for secret in candidate_secrets:
        for chost in candidate_hosts:
            for cport in candidate_ports:
                for cfp in candidate_fps:
                    expected = compute_qr_hmac(chost, cport, role, ts, secret, cert_fp=cfp).lower()
                    if expected and hmac.compare_digest(expected, sig_lower):
                        return True
    return False


def _validate_hmac_timestamp(ts_raw):
    try:
        ts_val = float(ts_raw)
    except (ValueError, TypeError):
        return False
    ts_seconds = ts_val / 1000.0 if ts_val > 1e12 else ts_val
    return abs(time.time() - ts_seconds) <= REPLAY_WINDOW_SECONDS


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

        if not is_localhost_ip(request.remote_addr) or not is_localhost_host_header(request.host):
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

        tls_err = check_remote_tls_requirement()
        if tls_err is not None:
            return tls_err

        raw_device_id = get_multi_header("X-LazyAss-Device-Id", "X-LazyAssistant-Device-Id", "X-Device-Id").strip()
        raw_device_name = get_multi_header("X-LazyAss-Device-Name", "X-LazyAssistant-Device-Name", "X-Device-Name").strip()

        auth_header = request.headers.get("Authorization", "")
        custom_token = get_multi_header("X-LazyAssistant-Token", "X-LazyAss-Token")
        token = auth_header[7:].strip() if auth_header.startswith("Bearer ") else (custom_token.strip() if custom_token else "")

        with runtime_state._lock:
            master_token = runtime_state.auth_token

        cdata = get_clients_snapshot()
        known_devices = cdata.get("devices", {})
        revoked_devices = cdata.get("revoked_devices", {})
        is_valid_device_token, matched_did, auto_register_alias, matched_alias_info = _resolve_device_token_and_id(
            raw_device_id, token, known_devices, revoked_devices
        )

        device_id = raw_device_id
        device_name = raw_device_name
        if not device_id or device_id == "default_device":
            if matched_did:
                device_id = matched_did
                device_name = device_name or known_devices.get(matched_did, {}).get("name", "")
            else:
                active_by_ip = runtime_state.find_active_device_by_ip(request.remote_addr)
                if active_by_ip:
                    device_id = active_by_ip["device_id"]
                    device_name = device_name or active_by_ip.get("name", "")
                else:
                    same_ip_paired = [
                        (did, dinfo)
                        for did, dinfo in known_devices.items()
                        if dinfo.get("last_ip") == request.remote_addr
                    ]
                    if len(same_ip_paired) == 1:
                        device_id = same_ip_paired[0][0]
                        device_name = device_name or same_ip_paired[0][1].get("name", "")
        device_id = device_id or "default_device"

        if (raw_device_id and raw_device_id != "default_device" and raw_device_id in revoked_devices) or (
            device_id and device_id != "default_device" and device_id in revoked_devices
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
            device_name = (
                known_devices[device_id]["name"]
                if device_id in known_devices and known_devices[device_id].get("name")
                else (request.remote_addr or "Unknown")
            )

        is_master_match = bool(master_token and token and hmac.compare_digest(master_token, token))
        is_authenticated = is_master_match or is_valid_device_token
        if not is_authenticated:
            return (
                jsonify(
                    {
                        "error": "Authentication required: PC server requires an Auth Token or paired device PIN, "
                        "but your app profile has an invalid or missing token."
                    }
                ),
                401,
            )

        sig = get_multi_header("X-LazyAssistant-Signature", "X-LazyAss-Signature")
        ts = get_multi_header("X-LazyAssistant-Timestamp", "X-LazyAss-Timestamp")
        nonce = get_multi_header("X-LazyAssistant-Nonce", "X-LazyAss-Nonce")
        effective_key = token if is_valid_device_token else master_token
        if effective_key:
            if not sig or not ts or not nonce:
                return (
                    jsonify({"error": "Forbidden: Missing HMAC signature, timestamp, or request nonce headers."}),
                    403,
                )
            if not _validate_hmac_timestamp(ts):
                return jsonify({"error": "Forbidden: Request timestamp expired or outside replay window."}), 403
            body_str = request.get_data(as_text=True) if request.content_length else ""
            expected = compute_request_hmac(
                effective_key, ts, nonce, request.method, canonical_request_path(request), body_str
            )
            if not hmac.compare_digest(sig.strip().lower(), expected.lower()):
                return jsonify({"error": "Forbidden: HMAC signature mismatch"}), 403
            if not request_nonce_cache.check_and_mark(effective_key, nonce):
                return jsonify({"error": "Forbidden: Request nonce missing, invalid, or replayed."}), 403

        if runtime_state.record_connection():
            logger.info("[Connection] Client connected from %s (%s %s).", request.remote_addr, request.method, request.path)

        known_entry = known_devices.get(device_id) if isinstance(known_devices.get(device_id), dict) else None
        effective_display_name = (
            known_entry.get("name") or device_name
            if known_entry and known_entry.get("custom_name") and known_entry.get("name")
            else device_name
        )

        record_client_activity(device_id, effective_display_name, request.remote_addr)
        request._device_id = device_id
        request._device_name = effective_display_name
        request._is_authenticated = is_authenticated
        request._is_master_match = is_master_match
        request._client_role = get_device_role(device_id, provided_token=token, cdata=cdata)
        request._paired_clients_count = len(known_devices)

        need_persist = auto_register_alias
        if not need_persist and known_entry is not None:
            now = time.time()
            prev_seen = float(known_entry.get("last_seen", 0) or 0)
            has_custom = bool(known_entry.get("custom_name"))
            new_name = (known_entry.get("name", "") if has_custom else raw_device_name) or known_entry.get("name", "") or device_name
            if (now - prev_seen) >= 20.0 or known_entry.get("last_ip", "") != request.remote_addr or new_name != known_entry.get("name", ""):
                need_persist = True

        if need_persist:
            now = time.time()
            remote_ip = request.remote_addr
            if known_entry is not None:
                known_entry["last_seen"] = now
                known_entry["last_ip"] = remote_ip
                if raw_device_name and not known_entry.get("custom_name"):
                    known_entry["name"] = raw_device_name

            def _persist_client_seen(live_cdata):
                live_devices = live_cdata.setdefault("devices", {})
                if device_id in live_cdata.get("revoked_devices", {}):
                    return False
                if auto_register_alias and device_id not in live_devices and matched_alias_info is not None:
                    alias_copy = dict(matched_alias_info)
                    alias_copy["device_id"] = device_id
                    live_devices[device_id] = alias_copy
                if device_id in live_devices:
                    target = live_devices[device_id]
                    target["last_seen"] = now
                    target["last_ip"] = remote_ip
                    if not target.get("custom_name"):
                        new_name = raw_device_name or target.get("name", "") or device_name
                        if new_name:
                            target["name"] = new_name
                    return True
                return False

            if auto_register_alias:
                update_clients_data(_persist_client_seen)
            else:
                _CLIENT_PERSIST_EXECUTOR.submit(update_clients_data, _persist_client_seen)
        return None
