# Web dashboard VLC management API routes (config, autoconfig, folders, multi-window focus/close, end-action cancel).
from flask import jsonify, request

from server.config import (
    load_settings,
    logger,
    notify_web_subscribers,
    runtime_state,
    save_settings,
)
import server.vlc as vlc_mod
from server.vlc import (
    add_allowed_media_folder,
    cancel_vlc_end_action,
    close_extra_vlc_windows,
    focus_http_vlc_window,
    get_allowed_media_folders,
    remove_allowed_media_folder,
)


def register_web_vlc_routes(app, resolve_dep):
    """Register VLC configuration, folder allowlist, and multi-window routes for the web dashboard."""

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
        if not isinstance(data, dict):
            data = {}
        cur_port, cur_pass = runtime_state.get_vlc_config()
        v_port = max(1, min(65535, int(data.get("port", cur_port))))
        if data.get("clear_password") is True:
            v_pwd = ""
        elif "password" in data and str(data.get("password") or "").strip():
            v_pwd = str(data.get("password")).strip()
        else:
            v_pwd = cur_pass
        runtime_state.set_vlc_config(v_port, v_pwd)
        st = load_settings()
        st["vlc_port"] = v_port
        st["vlc_password"] = v_pwd
        st["vlc_skipped"] = False
        save_settings(st)
        notify_web_subscribers("vlc_changed", {"port": v_port})
        return jsonify({"status": "ok", "vlc_port": v_port, "has_password": bool(v_pwd)})

    @app.route("/api/web/vlc/autoconfig", methods=["POST"])
    def api_web_vlc_autoconfig():
        try:
            data = request.get_json(silent=True) or {}
            cur_port, _ = runtime_state.get_vlc_config()
            port = int(data.get("port", cur_port or 8080))
            autoconfig_fn = resolve_dep("autoconfig_vlc_lua_http", vlc_mod.autoconfig_vlc_lua_http)
            pwd, v_port, v_path, v_running = autoconfig_fn(port=port)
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

    @app.route("/api/web/vlc/end-action/cancel", methods=["POST"])
    def api_web_cancel_vlc_end_action():
        snap = cancel_vlc_end_action(source_device_id="web_dashboard")
        return jsonify({"status": "cancelled", "vlc_end_action": snap})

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
            pick_fn = resolve_dep("pick_media_folder_dialog", vlc_mod.pick_media_folder_dialog)
            chosen = pick_fn()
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
