# Localhost-only web dashboard HTML serving, CSRF-protected management API endpoints, and web SSE stream.
from collections import deque
import html
import json
import logging
import os
import platform
import queue
import secrets
import threading
import time

from flask import Response, jsonify, request, stream_with_context

from server.auth import (
    _serialize_clients,
    compute_qr_hmac,
    flush_client_persist_executor,
    is_guest_vlc_only,
    rename_client_by_id,
    revoke_client_by_id,
    set_client_role_by_id,
)
from server.config import (
    API_VERSION,
    LOG_FILE,
    OS_NAME,
    SERVER_VERSION,
    _web_event_subscribers,
    _web_subscribers_lock,
    broadcast_system_event,
    cli_args,
    get_active_clients,
    load_clients_data,
    load_settings,
    logger,
    notify_web_subscribers,
    runtime_state,
    save_clients_data,
    save_settings,
)
from server.autostart import get_autostart_status, set_autostart_enabled
from server.dashboard_ui import load_favicon_bytes, load_static_asset, render_dashboard_html
from server.network import detect_adapters, get_cert_sha256_fingerprint
from server.system_controls import _dispatch_power_action, get_scheduled_power_state
from server.tray import stop_active_tray
from server.updates import update_checker
from server.vlc import (
    add_allowed_media_folder,
    autoconfig_vlc_lua_http,
    cancel_vlc_end_action,
    check_vlc_http_running,
    check_vlc_installed,
    close_extra_vlc_windows,
    focus_http_vlc_window,
    get_allowed_media_folders,
    get_vlc_end_action_state,
    get_vlc_instance_info,
    pick_media_folder_dialog,
    remove_allowed_media_folder,
)


def _read_sanitized_log_tail(tail_lines=150):
    """Read the last N lines of the server log file with current secrets redacted."""
    clamped = max(10, min(500, int(tail_lines or 150)))
    if not LOG_FILE or not os.path.isfile(LOG_FILE):
        return []
    try:
        with open(LOG_FILE, "r", encoding="utf-8", errors="replace") as fh:
            lines = [ln.rstrip("\r\n") for ln in deque(fh, maxlen=clamped)]
    except OSError:
        return []

    with runtime_state._lock:
        secrets_to_redact = [
            s
            for s in (runtime_state.auth_token, runtime_state.vlc_password, runtime_state.admin_pin)
            if isinstance(s, str) and len(s) >= 4
        ]
    if not secrets_to_redact:
        return lines

    sanitized = []
    for line in lines:
        cleaned = line
        for sec in secrets_to_redact:
            if sec in cleaned:
                cleaned = cleaned.replace(sec, "[REDACTED]")
        sanitized.append(cleaned)
    return sanitized


def perform_graceful_shutdown(reason="Web Management Dashboard", allow_hard_exit=True):
    """Flush pending config writes, close tray & WSGI sockets, flush logs, and exit cleanly."""
    logger.info("[Server] Shutdown initiated (%s). Flushing pending writes...", reason)
    flush_client_persist_executor(timeout=2.0)
    try:
        stop_active_tray()
    except Exception:
        pass
    runtime_state.request_server_shutdown()
    for handler in list(getattr(logger, "handlers", [])):
        try:
            handler.flush()
        except Exception:
            pass
    if allow_hard_exit:
        try:
            logging.shutdown()
        except Exception:
            pass
        time.sleep(0.15)
        os._exit(0)


def schedule_graceful_shutdown(reason="Web Management Dashboard", delay_sec=0.35, allow_hard_exit=True):
    def _worker():
        if delay_sec > 0:
            time.sleep(delay_sec)
        perform_graceful_shutdown(reason=reason, allow_hard_exit=allow_hard_exit)

    threading.Thread(target=_worker, daemon=True, name="GracefulShutdown").start()


def register_web_routes(app):
    """Register localhost-only web management dashboard HTML, push SSE, and admin APIs."""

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
        content, mimetype = load_static_asset(asset_name)
        if content is None:
            return Response("Not found", status=404, mimetype="text/plain")
        return Response(
            content,
            status=200,
            mimetype=mimetype,
            headers={"Cache-Control": "no-cache"},
        )

    @app.route("/", methods=["GET"])
    def web_dashboard_index():
        with runtime_state._lock:
            cur_pin = runtime_state.admin_pin
            cur_token = runtime_state.auth_token
        rendered = render_dashboard_html(
            csrf_token=runtime_state.dashboard_csrf_token,
            initial_pin=cur_pin,
            initial_token=cur_token,
        )
        return Response(
            rendered,
            mimetype="text/html",
            headers={"Cache-Control": "no-store, no-cache, must-revalidate, max-age=0"},
        )

    @app.route("/api/web/events", methods=["GET"])
    def api_web_events():
        sub_queue = queue.Queue(maxsize=32)
        with _web_subscribers_lock:
            _web_event_subscribers.append(sub_queue)

        def event_stream():
            try:
                init_payload = json.dumps({"event": "connected", "timestamp": time.time()})
                yield f"data: {init_payload}\n\n"
                while True:
                    try:
                        raw_msg = sub_queue.get(timeout=15.0)
                        yield f"data: {raw_msg}\n\n"
                    except queue.Empty:
                        yield ": keep-alive\n\n"
            finally:
                with _web_subscribers_lock:
                    if sub_queue in _web_event_subscribers:
                        _web_event_subscribers.remove(sub_queue)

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
        adapters = detect_adapters()
        st = load_settings()
        vlc_port, vlc_pass = runtime_state.get_vlc_config()
        vlc_inst = check_vlc_installed()
        vlc_run = check_vlc_http_running(vlc_port)
        vlc_diag = get_vlc_instance_info(vlc_port=vlc_port, http_reachable=vlc_run)
        cdata = load_clients_data()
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

        with runtime_state._lock:
            server_port = runtime_state.port
            auth_token = runtime_state.auth_token
            admin_pin = runtime_state.admin_pin
            server_id = runtime_state.server_id

        admin_sig = compute_qr_hmac(active_ip, server_port, "admin", ts_now, auth_token, cert_fp=cert_fp)
        guest_sig = compute_qr_hmac(active_ip, server_port, "guest", ts_now, auth_token, cert_fp=cert_fp)
        qr_version = 2 if cert_fp else 1

        admin_payload = {
            "type": "lazyass_connection",
            "v": qr_version,
            "server_id": server_id,
            "name": platform.node() or "PC",
            "host": active_ip,
            "subnet_prefix": subnet_prefix,
            "port": server_port,
            "vlc_port": vlc_port,
            "https": True,
            "role": "admin",
            "os": OS_NAME.upper(),
            "ts": ts_now,
            "sig": admin_sig,
        }
        if cert_fp:
            admin_payload["cert_fp"] = cert_fp
        guest_payload = {
            "type": "lazyass_connection",
            "v": qr_version,
            "server_id": server_id,
            "name": platform.node() or "PC",
            "host": active_ip,
            "subnet_prefix": subnet_prefix,
            "port": server_port,
            "https": True,
            "role": "guest",
            "os": OS_NAME.upper(),
            "ts": ts_now,
            "sig": guest_sig,
        }
        if cert_fp:
            guest_payload["cert_fp"] = cert_fp

        resp = jsonify(
            {
                "server_id": server_id,
                "server_version": SERVER_VERSION,
                "api_version": API_VERSION,
                "hostname": platform.node(),
                "os": OS_NAME,
                "port": server_port,
                "active_ip": active_ip,
                "subnet_prefix": subnet_prefix,
                "active_adapter": net["adapter_name"],
                "adapters": adapters,
                "ip_changed": net["ip_changed"],
                "new_ip": net["new_detected_ip"],
                "vlc": {
                    "installed": vlc_inst,
                    "running": vlc_run,
                    "skipped": st.get("vlc_skipped", False),
                    "port": vlc_port,
                    "has_password": bool(vlc_pass),
                    "password": vlc_pass,
                    "instance_count": vlc_diag["vlc_instance_count"],
                    "http_owner_pid": vlc_diag["http_owner_pid"],
                    "instance_warning": vlc_diag["vlc_instance_warning"],
                },
                "admin_pin": admin_pin,
                "auth_token": auth_token,
                "guest_vlc_only": is_guest_vlc_only(),
                "admin_qr": json.dumps(admin_payload, separators=(",", ":")),
                "guest_qr": json.dumps(guest_payload, separators=(",", ":")),
                "clients": _serialize_clients(cdata.get("devices", {})),
                "active_clients_count": len(get_active_clients()),
                "autostart": get_autostart_status(),
                "scheduled_power": get_scheduled_power_state(),
                "vlc_end_action": get_vlc_end_action_state(),
                "vlc_media_folders": get_allowed_media_folders(),
                "updates": update_checker.get_status(),
                "csrf_token": runtime_state.dashboard_csrf_token,
            }
        )
        resp.headers["Cache-Control"] = "no-store, no-cache, must-revalidate, max-age=0"
        return resp

    @app.route("/api/web/adapter", methods=["POST"])
    def api_web_adapter():
        data = request.get_json(silent=True) or {}
        chosen_ip = str(data.get("ip", "")).strip()
        matched = next((ad for ad in detect_adapters(force=True) if ad["ip"] == chosen_ip), None)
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
        st = load_settings()
        st["master_token"] = new_token
        save_settings(st)
        broadcast_system_event("token_rotated", {"timestamp": time.time()})
        logger.info("[Security] Master Auth Token rotated via Web Dashboard.")
        return jsonify({"status": "ok", "token": new_token})

    @app.route("/api/web/pin/randomize", methods=["POST"])
    def api_web_randomize_pin():
        new_pin = f"{secrets.randbelow(9000) + 1000}"
        runtime_state.set_admin_pin(new_pin)
        cdata = load_clients_data()
        cdata["admin_pin"] = new_pin
        save_clients_data(cdata)
        notify_web_subscribers("pin_randomized", {"timestamp": time.time()})
        logger.info("[Security] Admin PIN randomized via Web Dashboard.")
        return jsonify({"status": "ok", "pin": new_pin})

    @app.route("/api/web/clients/revoke", methods=["POST"])
    def api_web_revoke_client():
        data = request.get_json(silent=True) or {}
        target_id = str(data.get("device_id", "")).strip()
        found_key = revoke_client_by_id(target_id, source_device_id="web_dashboard")
        if found_key:
            return jsonify({"status": "revoked", "device_id": found_key})
        return jsonify({"error": "Device not found"}), 404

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
        if not isinstance(data, dict) or "guest_vlc_only" not in data:
            return jsonify({"error": "Missing 'guest_vlc_only' boolean field"}), 400
        enabled = bool(data.get("guest_vlc_only"))
        st = load_settings()
        st["guest_vlc_only"] = enabled
        save_settings(st)
        ver = broadcast_system_event(
            "guest_policy_changed",
            {"guest_vlc_only": enabled},
            source_device_id="web_dashboard",
        )
        logger.info("[Security] Guest VLC-Only policy set to %s via Web Dashboard.", enabled)
        return jsonify({"status": "ok", "guest_vlc_only": enabled, "state_version": ver})

    @app.route("/api/web/vlc/skip", methods=["POST"])
    def api_web_vlc_skip():
        st = load_settings()
        st["vlc_skipped"] = True
        save_settings(st)
        notify_web_subscribers("vlc_changed", {"skipped": True})
        return jsonify({"status": "ok", "vlc_skipped": True})

    @app.route("/api/web/vlc/config", methods=["POST"])
    def api_web_vlc_config():
        data = request.get_json(silent=True) or {}
        cur_port, cur_pass = runtime_state.get_vlc_config()
        v_port = max(1, min(65535, int(data.get("port", cur_port))))
        v_pwd = str(data.get("password", cur_pass)).strip()
        runtime_state.set_vlc_config(v_port, v_pwd)
        st = load_settings()
        st["vlc_port"] = v_port
        st["vlc_password"] = v_pwd
        st["vlc_skipped"] = False
        save_settings(st)
        notify_web_subscribers("vlc_changed", {"port": v_port})
        return jsonify({"status": "ok", "vlc_port": v_port, "vlc_password": v_pwd})

    @app.route("/api/web/vlc/autoconfig", methods=["POST"])
    def api_web_vlc_autoconfig():
        try:
            data = request.get_json(silent=True) or {}
            cur_port, _ = runtime_state.get_vlc_config()
            port = int(data.get("port", cur_port or 8080))
            pwd, v_port, v_path, v_running = autoconfig_vlc_lua_http(port=port)
            msg = "VLC Lua HTTP successfully configured."
            if v_running:
                msg += " Note: VLC is currently running. Please restart VLC for new settings to take effect."
            logger.info("[VLC Autoconfig] VLC Lua HTTP configured on port %s (running=%s).", v_port, v_running)
            notify_web_subscribers("vlc_changed", {"port": v_port})
            return jsonify(
                {
                    "status": "ok",
                    "password": pwd,
                    "port": v_port,
                    "vlcrc_path": v_path,
                    "vlc_running": v_running,
                    "message": msg,
                }
            )
        except Exception as e:
            return jsonify({"error": f"Failed to configure VLC: {e}"}), 500

    @app.route("/api/web/dismiss-ip-alert", methods=["POST"])
    def api_web_dismiss_ip():
        with runtime_state._lock:
            runtime_state.ip_changed = False
        notify_web_subscribers("ip_alert_dismissed")
        return jsonify({"status": "ok"})

    @app.route("/api/web/autostart", methods=["POST"])
    def api_web_autostart():
        data = request.get_json(silent=True) or {}
        if not isinstance(data, dict) or "enabled" not in data:
            return jsonify({"error": "Missing 'enabled' boolean field"}), 400
        try:
            res = set_autostart_enabled(bool(data.get("enabled")))
            return jsonify({"status": "ok", "autostart": res})
        except Exception as e:
            return jsonify({"error": str(e)}), 400

    @app.route("/api/web/vlc/end-action/cancel", methods=["POST"])
    def api_web_cancel_vlc_end_action():
        snap = cancel_vlc_end_action(source_device_id="web_dashboard")
        return jsonify({"status": "cancelled", "vlc_end_action": snap})

    @app.route("/api/web/power/cancel", methods=["POST"])
    def api_web_cancel_power_timer():
        res = _dispatch_power_action("cancel", source_device_id="web_dashboard")
        return jsonify(
            {
                "status": "cancelled",
                "scheduled_power": get_scheduled_power_state(),
                "state_version": res.get("state_version"),
            }
        )

    def _handle_vlc_folder_mutation(mutator_fn):
        data = request.get_json(silent=True) or {}
        if not isinstance(data, dict):
            data = {}
        try:
            folders = mutator_fn(data.get("path", ""))
            return jsonify({"status": "ok", "vlc_media_folders": folders})
        except ValueError as ve:
            return jsonify({"error": str(ve)}), 400
        except Exception as exc:
            return jsonify({"error": str(exc)}), 500

    @app.route("/api/web/vlc/folders/add", methods=["POST"])
    def api_web_vlc_folders_add():
        return _handle_vlc_folder_mutation(add_allowed_media_folder)

    @app.route("/api/web/vlc/folders/pick", methods=["POST"])
    def api_web_vlc_folders_pick():
        try:
            chosen = pick_media_folder_dialog()
            if not chosen:
                return jsonify(
                    {
                        "status": "cancelled",
                        "cancelled": True,
                        "vlc_media_folders": get_allowed_media_folders(),
                    }
                )
            folders = add_allowed_media_folder(chosen)
            return jsonify(
                {
                    "status": "ok",
                    "cancelled": False,
                    "path": chosen,
                    "vlc_media_folders": folders,
                }
            )
        except RuntimeError as exc:
            return jsonify({"error": str(exc), "picker_unavailable": True}), 501
        except ValueError as ve:
            return jsonify({"error": str(ve)}), 400
        except Exception as exc:
            return jsonify({"error": str(exc)}), 500

    @app.route("/api/web/vlc/folders/remove", methods=["POST"])
    def api_web_vlc_folders_remove():
        return _handle_vlc_folder_mutation(remove_allowed_media_folder)

    @app.route("/api/web/vlc/focus-http", methods=["POST"])
    def api_web_vlc_focus_http():
        res = focus_http_vlc_window()
        if not res.get("focused") and res.get("vlc_instance_count", 0) == 0:
            return jsonify({"error": "No running VLC window found.", **res}), 404
        return jsonify({"status": "ok", **res})

    @app.route("/api/web/vlc/close-extra", methods=["POST"])
    def api_web_vlc_close_extra():
        try:
            res = close_extra_vlc_windows()
            return jsonify({"status": "ok", **res})
        except ValueError as ve:
            return jsonify({"error": str(ve)}), 409

    @app.route("/api/web/logs", methods=["GET"])
    def api_web_logs():
        raw_tail = request.args.get("tail", "150")
        try:
            tail = int(raw_tail)
        except (TypeError, ValueError):
            tail = 150
        lines = _read_sanitized_log_tail(tail_lines=tail)
        if request.args.get("download") == "1":
            body = "\n".join(lines) + ("\n" if lines else "")
            return Response(
                body,
                status=200,
                mimetype="text/plain; charset=utf-8",
                headers={
                    "Content-Disposition": 'attachment; filename="lazy_assistant_server.log"',
                    "Cache-Control": "no-store",
                },
            )
        return jsonify(
            {
                "lines": lines,
                "total_returned": len(lines),
                "log_file": os.path.basename(LOG_FILE) if LOG_FILE else "",
                "log_dir": os.path.dirname(LOG_FILE) if LOG_FILE else "",
            }
        )

    @app.route("/api/web/updates/check", methods=["POST"])
    def api_web_updates_check():
        snap = update_checker.check_for_updates(force=True)
        return jsonify({"status": "ok", "updates": snap})

    @app.route("/api/web/updates/config", methods=["POST"])
    def api_web_updates_config():
        data = request.get_json(silent=True) or {}
        if not isinstance(data, dict):
            return jsonify({"error": "Invalid JSON object"}), 400
        try:
            snap = update_checker.configure(
                channel=data.get("channel"),
                policy=data.get("policy"),
                manifest_url=data.get("manifest_url"),
                public_key=data.get("public_key"),
            )
            return jsonify({"status": "ok", "updates": snap})
        except ValueError as ve:
            return jsonify({"error": str(ve)}), 400

    @app.route("/api/web/updates/install", methods=["POST"])
    def api_web_updates_install():
        try:
            res = update_checker.download_and_install_update(
                shutdown_cb=lambda: schedule_graceful_shutdown(
                    reason="Applying Verified Update",
                    delay_sec=0.45,
                )
            )
            return jsonify(res)
        except ValueError as ve:
            return jsonify({"error": str(ve)}), 400
        except RuntimeError as re_err:
            return jsonify({"error": str(re_err)}), 409
        except Exception as exc:
            return jsonify({"error": f"Update installation failed: {exc}"}), 500

    @app.route("/api/web/shutdown", methods=["POST"])
    def api_web_shutdown():
        schedule_graceful_shutdown(reason="Web Management Dashboard", delay_sec=0.35)
        return jsonify({"status": "shutting_down", "message": "Server is shutting down safely."})
