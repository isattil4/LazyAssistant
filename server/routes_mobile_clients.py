# Mobile REST API routes for pairing, paired client listing/revocation, and companion update checks.
import hmac
import json
import secrets
import time

from flask import Response, jsonify, request

from server.auth import (
    _serialize_clients,
    check_remote_tls_requirement,
    compute_qr_hmac,
    pair_rate_limiter,
    require_admin,
    revoke_client_by_id,
    verify_qr_signature,
)
from server.config import (
    API_VERSION,
    HOST_NAME,
    OS_NAME,
    QR_MAX_AGE_SECONDS,
    SERVER_VERSION,
    broadcast_system_event,
    cli_args,
    get_active_clients,
    get_clients_snapshot,
    logger,
    record_client_activity,
    runtime_state,
    update_clients_data,
)
from server.discovery_crypto import generate_discovery_key
from server.network import detect_adapters, get_cert_sha256_fingerprint
from server.runtime_state import is_valid_admin_pin, normalize_admin_pin
from server.updates import update_checker
from server.web_helpers import build_pairing_qr_payload


def register_mobile_client_routes(app):
    """Register mobile pairing, client management, and companion update check routes."""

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

    @app.route("/pair", methods=["POST"])
    def pair_device():
        tls_err = check_remote_tls_requirement()
        if tls_err is not None:
            return tls_err

        remote_ip = request.remote_addr
        blocked, retry_after = pair_rate_limiter.is_blocked(remote_ip)
        if blocked:
            body_json = json.dumps({
                "error": f"Too many failed pairing attempts. Try again in {retry_after}s.",
                "retry_after": retry_after,
            })
            return Response(
                body_json,
                status=429,
                mimetype="application/json",
                headers={"Retry-After": str(retry_after)},
            )

        data = request.get_json(silent=True) or {}
        if not isinstance(data, dict):
            data = {}

        req_pin = normalize_admin_pin(data.get("pin", ""))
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

        server_port, admin_pin, _master_tok = runtime_state.get_pairing_config()
        norm_admin_pin = normalize_admin_pin(admin_pin)

        req_host = str(data.get("host", "")).strip()
        try:
            req_port = int(data.get("port", server_port))
        except (ValueError, TypeError):
            req_port = server_port

        paired_via_admin_code = bool(
            req_pin
            and is_valid_admin_pin(req_pin)
            and is_valid_admin_pin(norm_admin_pin)
            and hmac.compare_digest(req_pin, norm_admin_pin)
        )
        admin_err = "Forbidden: Unauthorized admin escalation attempt. Valid 6-character Admin code or verified Admin QR signature required."
        if paired_via_admin_code:
            is_admin = True
        elif not req_sig:
            if req_role == "admin":
                pair_rate_limiter.record_failure(remote_ip)
                return jsonify({"error": admin_err}), 403
            pair_rate_limiter.record_failure(remote_ip)
            return jsonify({"error": "Invalid pairing credentials. Enter the 6-character Admin code or scan a valid Guest/Admin QR code."}), 401
        else:
            is_valid_admin_sig = verify_qr_signature("admin", req_ts, req_sig, req_host, req_port, cert_fp=req_cert_fp)
            if is_valid_admin_sig:
                is_admin = True
            else:
                is_valid_guest_sig = verify_qr_signature("guest", req_ts, req_sig, req_host, req_port, cert_fp=req_cert_fp)
                if req_role == "admin":
                    pair_rate_limiter.record_failure(remote_ip)
                    return jsonify({"error": admin_err}), 403
                if is_valid_guest_sig:
                    is_admin = False
                else:
                    pair_rate_limiter.record_failure(remote_ip)
                    return jsonify({"error": "Invalid pairing credentials. Enter the 6-character Admin code or scan a valid Guest/Admin QR code."}), 401

        role = "admin" if is_admin else "guest"
        snapshot = get_clients_snapshot()
        existing_entry = snapshot.get("devices", {}).get(dev_id)
        if not is_admin and isinstance(existing_entry, dict) and str(existing_entry.get("role", "guest")).lower() == "admin":
            pair_rate_limiter.record_failure(remote_ip)
            return jsonify({"error": "Forbidden: Cannot overwrite an existing Admin device using Guest pairing credentials."}), 403
        if not paired_via_admin_code and dev_id and dev_id != "default_device" and dev_id in snapshot.get("revoked_devices", {}):
            pair_rate_limiter.record_failure(remote_ip)
            return jsonify({"error": "Forbidden: This device was revoked by the PC host. Enter the 6-character Admin code to re-admit it."}), 403

        pair_rate_limiter.record_success(remote_ip)
        dev_token = secrets.token_hex(16)
        discovery_key = generate_discovery_key()
        now = time.time()

        conflict_error = [None]

        def _pair_mutator(live_cdata):
            live_devices = live_cdata.setdefault("devices", {})
            live_revoked = live_cdata.setdefault("revoked_devices", {})
            live_existing = live_devices.get(dev_id)
            if not is_admin and isinstance(live_existing, dict) and str(live_existing.get("role", "guest")).lower() == "admin":
                conflict_error[0] = "Forbidden: Cannot overwrite an existing Admin device using Guest pairing credentials."
                return
            if not paired_via_admin_code and dev_id and dev_id != "default_device" and dev_id in live_revoked:
                conflict_error[0] = "Forbidden: This device was revoked by the PC host. Enter the 6-character Admin code to re-admit it."
                return
            if paired_via_admin_code:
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
        if conflict_error[0]:
            pair_rate_limiter.record_failure(remote_ip)
            return jsonify({"error": conflict_error[0]}), 403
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
    @require_admin("Listing paired devices")
    def list_clients():
        cdata = get_clients_snapshot()
        client_role = getattr(request, "_client_role", "guest")
        admin_pin = runtime_state.get_admin_pin()
        return jsonify(
            {
                "clients": _serialize_clients(cdata.get("devices", {})),
                "active_count": len(get_active_clients()),
                "state_version": runtime_state.get_state_version(),
                "your_role": client_role,
                "admin_pin": admin_pin,
            }
        )

    @app.route("/clients/qr", methods=["GET", "POST"])
    @require_admin("Generating invite QR codes")
    def mint_client_invite_qr():
        data = request.get_json(silent=True) if request.method == "POST" else {}
        if not isinstance(data, dict):
            data = {}
        raw_role = data.get("role") if data.get("role") is not None else request.args.get("role", "guest")
        role = str(raw_role or "guest").strip().lower()
        if role not in ("admin", "guest"):
            return jsonify({"error": "Invalid role; expected 'admin' or 'guest'."}), 400

        rt = runtime_state.get_server_runtime_snapshot()
        server_port = rt["port"]
        vlc_port = rt["vlc_port"]
        master_token = rt["auth_token"]
        server_id = rt["server_id"]

        net = runtime_state.get_network_snapshot()
        adapters = detect_adapters()
        active_ip = net["active_ip"] or (adapters[0]["ip"] if adapters else request.host.split(":")[0])
        matched_ad = next((ad for ad in adapters if ad.get("ip") == active_ip), None) or net.get("selected_adapter")
        subnet_prefix = int((matched_ad or {}).get("subnet_prefix", 24) or 24)
        cert_fp = get_cert_sha256_fingerprint(getattr(cli_args, "cert", None))
        ts_now = int(time.time() * 1000)
        sig = compute_qr_hmac(active_ip, server_port, role, ts_now, master_token, cert_fp=cert_fp)
        payload = build_pairing_qr_payload(
            server_id=server_id,
            hostname=HOST_NAME or "PC",
            active_ip=active_ip,
            subnet_prefix=subnet_prefix,
            server_port=server_port,
            vlc_port=vlc_port,
            role=role,
            os_name=OS_NAME,
            ts_now=ts_now,
            sig=sig,
            cert_fp=cert_fp,
        )
        ttl_seconds = int(QR_MAX_AGE_SECONDS)
        return jsonify(
            {
                "status": "ok",
                "role": role,
                "payload": payload,
                "qr_payload": json.dumps(payload, separators=(",", ":")),
                "issued_at": ts_now,
                "expires_at": ts_now + (ttl_seconds * 1000),
                "ttl_seconds": ttl_seconds,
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
