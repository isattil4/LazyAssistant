# Helpers for O(1) EOF log tailing/redaction, static ETag caching, QR payloads, and graceful server shutdown.
import hashlib
import logging
import os
import re
import time


def read_sanitized_log_tail(log_file, tail_lines=150, secrets_to_redact=()):
    """Seek from EOF in 8KB chunks to return the last N log lines with secrets redacted in one regex pass."""
    clamped = max(10, min(500, int(tail_lines or 150)))
    if not log_file or not os.path.isfile(log_file):
        return []

    chunk_size = 8192
    raw_chunks = []
    newline_count = 0
    try:
        with open(log_file, "rb") as fh:
            fh.seek(0, os.SEEK_END)
            pos = fh.tell()
            if pos <= 0:
                return []
            while pos > 0 and newline_count <= clamped:
                read_len = min(chunk_size, pos)
                pos -= read_len
                fh.seek(pos)
                block = fh.read(read_len)
                if not block:
                    break
                newline_count += block.count(b"\n")
                raw_chunks.append(block)
    except OSError:
        return []

    raw_bytes = b"".join(reversed(raw_chunks))
    text = raw_bytes.decode("utf-8", errors="replace")
    lines = [ln.rstrip("\r\n") for ln in text.splitlines()[-clamped:]]

    unique_secrets = sorted(
        {s for s in secrets_to_redact if isinstance(s, str) and len(s) >= 4},
        key=len,
        reverse=True,
    )
    if not unique_secrets:
        return lines

    redaction_re = re.compile("|".join(re.escape(s) for s in unique_secrets))
    return [redaction_re.sub("[REDACTED]", ln) for ln in lines]


def compute_etag(content):
    """Compute a quoted strong SHA-256 ETag prefix for text or binary static assets."""
    raw = content.encode("utf-8") if isinstance(content, str) else bytes(content)
    return f'"{hashlib.sha256(raw).hexdigest()[:16]}"'


def etag_matches(if_none_match_header, current_etag):
    """Return True when the request If-None-Match header matches current_etag."""
    if not if_none_match_header:
        return False
    target = current_etag.strip()
    for candidate in if_none_match_header.split(","):
        cleaned = candidate.strip()
        if cleaned.startswith("W/"):
            cleaned = cleaned[2:].strip()
        if cleaned == "*" or cleaned == target:
            return True
    return False


def build_pairing_qr_payload(
    *,
    server_id,
    hostname,
    active_ip,
    subnet_prefix,
    server_port,
    vlc_port,
    role,
    os_name,
    ts_now,
    sig,
    cert_fp="",
):
    """Build the JSON dictionary encoded into Admin or Guest Scan & Go pairing QR codes."""
    payload = {
        "type": "lazyass_connection",
        "v": 2 if cert_fp else 1,
        "server_id": server_id,
        "name": hostname or "PC",
        "host": active_ip,
        "subnet_prefix": subnet_prefix,
        "port": server_port,
        "https": True,
        "role": role,
        "os": os_name.upper(),
        "ts": ts_now,
        "sig": sig,
    }
    if role == "admin":
        payload["vlc_port"] = vlc_port
    if cert_fp:
        payload["cert_fp"] = cert_fp
    return payload


def build_web_state_payload(
    *,
    server_id,
    server_version,
    api_version,
    hostname,
    os_name,
    server_port,
    active_ip,
    subnet_prefix,
    net_snapshot,
    adapters,
    settings,
    vlc_inst,
    vlc_run,
    vlc_port,
    has_vlc_password,
    vlc_diag,
    admin_pin,
    has_auth_token,
    guest_vlc_only,
    guest_auto_expire_days,
    admin_qr,
    guest_qr,
    ts_now,
    qr_ttl_seconds,
    clients,
    active_clients_count,
    autostart_status,
    scheduled_power,
    vlc_end_action,
    vlc_media_folders,
    vlc_media_folders_status,
    network_check,
    log_dir,
    updates_status,
    csrf_token,
):
    """Assemble the /api/web/state response dict without embedding plaintext auth token or VLC password."""
    qr_expires_at = ts_now + int(qr_ttl_seconds * 1000)
    qr_expires_in_sec = max(0, int((qr_expires_at - int(time.time() * 1000)) // 1000))
    return {
        "server_id": server_id,
        "server_version": server_version,
        "api_version": api_version,
        "hostname": hostname,
        "os": os_name,
        "port": server_port,
        "active_ip": active_ip,
        "subnet_prefix": subnet_prefix,
        "active_adapter": net_snapshot["adapter_name"],
        "adapters": adapters,
        "ip_changed": net_snapshot["ip_changed"],
        "new_ip": net_snapshot["new_detected_ip"],
        "vlc": {
            "installed": vlc_inst,
            "running": vlc_run,
            "skipped": settings.get("vlc_skipped", False),
            "port": vlc_port,
            "has_password": bool(has_vlc_password),
            "instance_count": vlc_diag["vlc_instance_count"],
            "http_owner_pid": vlc_diag["http_owner_pid"],
            "instance_warning": vlc_diag["vlc_instance_warning"],
        },
        "admin_pin": admin_pin,
        "has_auth_token": bool(has_auth_token),
        "guest_vlc_only": bool(guest_vlc_only),
        "guest_auto_expire_days": int(guest_auto_expire_days),
        "admin_qr": admin_qr,
        "guest_qr": guest_qr,
        "qr_issued_at": ts_now,
        "qr_expires_at": qr_expires_at,
        "qr_ttl_seconds": int(qr_ttl_seconds),
        "qr_expires_in_sec": qr_expires_in_sec,
        "clients": clients,
        "active_clients_count": active_clients_count,
        "autostart": autostart_status,
        "scheduled_power": scheduled_power,
        "vlc_end_action": vlc_end_action,
        "vlc_media_folders": vlc_media_folders,
        "vlc_media_folders_status": vlc_media_folders_status,
        "network_check": network_check,
        "log_dir": log_dir,
        "updates": updates_status,
        "csrf_token": csrf_token,
    }


def perform_graceful_shutdown_impl(
    reason="Web Management Dashboard",
    allow_hard_exit=True,
    *,
    flush_cb,
    stop_tray_cb,
    runtime_state_obj,
    logger_obj,
):
    """Flush pending config writes, close tray & WSGI sockets, flush logs, and exit cleanly."""
    logger_obj.info("[Server] Shutdown initiated (%s). Flushing pending writes...", reason)
    flush_cb(timeout=2.0)
    try:
        stop_tray_cb()
    except Exception as exc:
        logger_obj.debug("[Server] Tray shutdown cleanup failed: %s", exc)
    runtime_state_obj.request_server_shutdown()
    for handler in list(getattr(logger_obj, "handlers", [])):
        try:
            handler.flush()
        except Exception as exc:
            logger_obj.debug("[Server] Log handler flush failed: %s", exc)
    if allow_hard_exit:
        try:
            logging.shutdown()
        except Exception as exc:
            logger_obj.debug("[Server] logging.shutdown() failed: %s", exc)
        time.sleep(0.15)
        os._exit(0)
