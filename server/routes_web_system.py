# Web dashboard system management routes (autostart, power timer cancel, diagnostics logs, updates, shutdown).
import os

from flask import Response, jsonify, request

from server.autostart import set_autostart_enabled
from server.config import LOG_FILE
from server.system_controls import _dispatch_power_action, get_scheduled_power_state
from server.tray_utils import open_folder_in_file_manager
from server.updates import update_checker


def register_web_system_routes(app, resolve_dep, schedule_shutdown_fn, read_logs_fn):
    """Register autostart, power timer cancel, logs, updates, and shutdown routes."""

    @app.route("/api/web/autostart", methods=["POST"])
    def api_web_autostart():
        data = request.get_json(silent=True) or {}
        if not isinstance(data, dict) or "enabled" not in data:
            return jsonify({"error": "Missing 'enabled' boolean field"}), 400
        try:
            autostart_fn = resolve_dep("set_autostart_enabled", set_autostart_enabled)
            res = autostart_fn(bool(data.get("enabled")))
            return jsonify({"status": "ok", "autostart": res})
        except Exception as e:
            return jsonify({"error": str(e)}), 400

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

    @app.route("/api/web/logs", methods=["GET"])
    def api_web_logs():
        raw_tail = request.args.get("tail", "150")
        try:
            tail = int(raw_tail)
        except (TypeError, ValueError):
            tail = 150
        lines = read_logs_fn(tail_lines=tail)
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
        log_file = resolve_dep("LOG_FILE", LOG_FILE)
        return jsonify(
            {
                "lines": lines,
                "total_returned": len(lines),
                "log_file": os.path.basename(log_file) if log_file else "",
                "log_dir": os.path.dirname(os.path.abspath(log_file)) if log_file else "",
            }
        )

    @app.route("/api/web/logs/open-folder", methods=["POST"])
    def api_web_logs_open_folder():
        log_file = resolve_dep("LOG_FILE", LOG_FILE)
        if not log_file:
            return jsonify({"error": "Log directory path is unavailable."}), 400
        log_dir = os.path.dirname(os.path.abspath(log_file))
        try:
            open_fn = resolve_dep("open_folder_in_file_manager", open_folder_in_file_manager)
            open_fn(log_dir)
            return jsonify({"status": "ok", "log_dir": log_dir})
        except Exception as exc:
            return jsonify({"error": f"Could not open logs folder: {exc}"}), 500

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
                shutdown_cb=lambda: schedule_shutdown_fn(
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
        schedule_shutdown_fn(reason="Web Management Dashboard", delay_sec=0.35)
        return jsonify({"status": "shutting_down", "message": "Server is shutting down safely."})
