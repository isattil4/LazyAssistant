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
    get_guest_auto_expire_days,
    prune_expired_guest_clients,
    rename_client_by_id,
    resolve_request_device_identity,
    revoke_all_guest_clients,
    revoke_client_by_id,
    schedule_persist_client_seen,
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


def is_guest_vlc_only(settings=None):
    try:
        st = settings if isinstance(settings, dict) else load_settings()
        return bool(st.get("guest_vlc_only", False))
    except Exception as exc:
        logger.warning("[Security] Could not read guest_vlc_only setting; failing closed to VLC-only: %s", exc)
        return True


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
    server_port, _admin_pin, master_token = runtime_state.get_pairing_config()

    # Accept only the PC server master token as the QR HMAC signing secret.
    candidate_secrets = {master_token} if master_token else set()
    if not candidate_secrets:
        return False

    candidate_ports = [port] if port else []
    if server_port not in candidate_ports:
        candidate_ports.append(server_port)

    candidate_hosts = [host] if host else []
    if has_request_context() and request and request.host:
        h = request.host.split(":")[0]
        if h and h not in candidate_hosts:
            candidate_hosts.append(h)

    server_fp = str(get_cert_sha256_fingerprint(getattr(cli_args, "cert", None)) or "").strip().lower()
    clean_req_fp = str(cert_fp or "").strip().lower()
    # Strictly enforce pinned v2 QR signatures whenever TLS cert fingerprint is active.
    if server_fp:
        if not clean_req_fp or not hmac.compare_digest(clean_req_fp, server_fp):
            return False
        candidate_fps = (server_fp,)
    else:
        candidate_fps = (clean_req_fp,) if clean_req_fp else ("",)

    sig_lower = sig.strip().lower()

    def _matches_hosts(hosts_to_check):
        for secret in candidate_secrets:
            for chost in hosts_to_check:
                for cport in candidate_ports:
                    for cfp in candidate_fps:
                        expected = compute_qr_hmac(chost, cport, role, ts, secret, cert_fp=cfp).lower()
                        if expected and hmac.compare_digest(expected, sig_lower):
                            return True
        return False

    if _matches_hosts(candidate_hosts):
        return True

    fallback_hosts = []
    try:
        for adapter in detect_adapters():
            ip = adapter.get("ip")
            if ip and ip not in candidate_hosts and ip not in fallback_hosts:
                fallback_hosts.append(ip)
    except Exception as exc:
        logger.debug("[QR Verify] Adapter fallback scan failed: %s", exc)
    return bool(fallback_hosts and _matches_hosts(fallback_hosts))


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
        return jsonify({"error": getattr(e, "description", "Unauthorized: Valid token or Admin code required.")}), 401

    @app.errorhandler(404)
    def handle_not_found_error(_e):
        return jsonify({"error": "Endpoint not found."}), 404

    @app.errorhandler(405)
    def handle_method_not_allowed_error(_e):
        return jsonify({"error": "HTTP method not allowed for this endpoint."}), 405

    @app.errorhandler(413)
    def handle_payload_too_large_error(_e):
        return jsonify({"error": "Request payload too large."}), 413

    @app.errorhandler(500)
    def handle_internal_error(e):
        return jsonify({"error": "Internal server error occurred on PC companion."}), 500

    @app.after_request
    def apply_security_headers(response):
        response.headers.setdefault("X-Content-Type-Options", "nosniff")
        response.headers.setdefault("X-Frame-Options", "DENY")
        response.headers.setdefault("Referrer-Policy", "no-referrer")
        return response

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

        master_token = runtime_state.get_master_token()

        cdata = get_clients_snapshot()
        known_devices = cdata.get("devices", {})
        revoked_devices = cdata.get("revoked_devices", {})
        is_valid_device_token, matched_did, token_device_mismatch = _resolve_device_token_and_id(
            raw_device_id, token, known_devices, revoked_devices
        )
        if token_device_mismatch:
            return (
                jsonify(
                    {
                        "error": "Unauthorized: Paired device token does not match the supplied device ID. Re-pair this device.",
                    }
                ),
                401,
            )

        device_id, device_name = resolve_request_device_identity(
            raw_device_id, raw_device_name, matched_did, known_devices, request.remote_addr
        )

        if (raw_device_id and raw_device_id != "default_device" and raw_device_id in revoked_devices) or (
            device_id and device_id != "default_device" and device_id in revoked_devices
        ):
            return (
                jsonify(
                    {
                        "error": "Access revoked: This device was revoked by the PC host. Re-pair with the 6-character Admin code or QR code to reconnect.",
                        "revoked": True,
                    }
                ),
                401,
            )

        is_master_match = bool(master_token and token and hmac.compare_digest(master_token, token))
        is_authenticated = is_master_match or is_valid_device_token
        if not is_authenticated:
            return (
                jsonify(
                    {
                        "error": "Authentication required: PC server requires an Auth Token or paired device Admin code, "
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
            body_str = request.get_data(cache=True, as_text=True) or ""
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

        schedule_persist_client_seen(
            device_id=device_id,
            device_name=device_name,
            raw_device_name=raw_device_name,
            remote_ip=request.remote_addr,
            known_entry=known_entry,
        )
        return None
