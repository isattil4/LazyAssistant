#!/usr/bin/env python3
# Entry point for the Lazy Assistant PC Companion Server; initializes Flask, TLS, discovery, and WSGI serving.
"""
Lazy Assistant Universal PC Companion Server
--------------------------------------------
Lightweight cross-platform companion server for the Lazy Assistant Android App.
Works on Windows, macOS, and Linux.

Quick Start:
  pip install flask psutil pycaw cryptography screen_brightness_control
  python lazy_assistant_server.py
"""

import os
import platform
import socket
import ssl
import sys
import threading


def parse_port_from_argv(default_port=5000):
    port = default_port
    try:
        for idx, arg in enumerate(sys.argv):
            if arg in ("--port", "-p") and idx + 1 < len(sys.argv):
                port = int(sys.argv[idx + 1])
                break
            if arg.startswith("--port="):
                port = int(arg.split("=", 1)[1])
                break
        else:
            port = int(os.environ.get("LAZY_ASSISTANT_PORT", os.environ.get("LAZYASS_PORT", str(default_port))))
    except Exception:
        port = default_port
    return max(1, min(65535, port))


def check_already_running_early():
    """Detect before heavy imports if an instance is already listening on the configured port."""
    port = parse_port_from_argv(5000)
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
            s.settimeout(0.5)
            if s.connect_ex(("127.0.0.1", port)) == 0:
                from server.network import open_dashboard_and_exit

                open_dashboard_and_exit(
                    port,
                    reason=f"Lazy Assistant Companion Server is already active on port {port}.",
                )
    except SystemExit:
        raise
    except Exception:
        pass


def _maybe_run_folder_picker_helper():
    """Run native folder selection dialog on a clean main thread when invoked with --pick-folder."""
    if "--pick-folder" not in sys.argv:
        return
    try:
        import tkinter as tk
        from tkinter import filedialog

        root = tk.Tk()
        try:
            root.withdraw()
            try:
                root.attributes("-topmost", True)
                root.lift()
                root.focus_force()
            except Exception:
                pass
            chosen = filedialog.askdirectory(
                parent=root,
                title="Select a media folder for Lazy Assistant",
                mustexist=True,
            )
            chosen_str = str(chosen or "").strip()
            if chosen_str:
                try:
                    sys.stdout.buffer.write(chosen_str.encode("utf-8"))
                    sys.stdout.buffer.flush()
                except Exception:
                    sys.stdout.write(chosen_str)
                    sys.stdout.flush()
                sys.exit(0)
            sys.exit(1)
        finally:
            try:
                root.destroy()
            except Exception:
                pass
    except SystemExit:
        raise
    except Exception as exc:
        try:
            sys.stderr.write(f"tk picker unavailable: {exc}\n")
        except Exception:
            pass
        sys.exit(2)


if __name__ == "__main__":
    _maybe_run_folder_picker_helper()
    check_already_running_early()

from flask import Flask

from server.auth import (  # noqa: F401 (re-exported for compatibility & tests)
    _serialize_clients,
    compute_qr_hmac,
    register_auth_hooks,
    revoke_client_by_id,
    verify_qr_signature,
)
from server.config import (  # noqa: F401
    BASE_DIR,
    CERT_FILE,
    CLIENTS_FILE,
    DISCOVERY_PORT,
    KEY_FILE,
    LOG_FILE,
    OS_NAME,
    SETTINGS_FILE,
    USER_DATA_DIR,
    cli_args,
    config_store,
    load_clients_data,
    load_settings,
    logger,
    notify_web_subscribers,
    runtime_state,
    save_clients_data,
    save_settings,
    update_clients_data,
)
from server.network import (  # noqa: F401
    AdapterManager,
    NetworkDiscoveryService,
    TlsCertManager,
    adapter_manager,
    auto_open_browser,
    detect_adapters,
    ensure_self_signed_cert,
    open_dashboard_and_exit,
    run_dual_server,
    select_network_adapter,
)
from server.autostart import get_autostart_status
from server.routes_mobile import register_mobile_routes
from server.routes_web import register_web_routes
from server.tray import start_tray_or_serve
from server.updates import update_checker
from server.vlc import (  # noqa: F401
    VlcEventBroker,
    _apply_vlc_runtime_state,
    _execute_vlc_subtitle_scale,
    _fetch_vlc_http,
    flush_pending_watch_history,
    vlc_event_broker,
    vlc_watch_history_monitor,
)
from server.vlc_history import MAX_WATCH_HISTORY_FILE_BYTES, _history_file_path  # noqa: F401

_WINDOWS_MUTEX_HANDLE = None


def _acquire_windows_app_mutex():
    """Register a named Windows mutex so Inno Setup upgrades/uninstalls can detect running instances."""
    global _WINDOWS_MUTEX_HANDLE
    if "windows" not in OS_NAME:
        return
    try:
        import ctypes

        _WINDOWS_MUTEX_HANDLE = ctypes.windll.kernel32.CreateMutexW(
            None, False, "LazyAssistantSingleInstanceMutex"
        )
    except Exception:
        pass


def create_app():
    flask_app = Flask(__name__, static_folder=None)
    register_auth_hooks(flask_app)
    register_mobile_routes(flask_app)
    register_web_routes(flask_app)
    return flask_app


app = create_app()


def main():
    try:
        if os.path.isdir(BASE_DIR):
            os.chdir(BASE_DIR)
    except Exception:
        pass
    _acquire_windows_app_mutex()

    try:
        import comtypes

        original_bootstrap = threading.Thread._bootstrap

        def patched_bootstrap(self):
            comtypes.CoInitialize()
            try:
                original_bootstrap(self)
            finally:
                comtypes.CoUninitialize()

        threading.Thread._bootstrap = patched_bootstrap
    except ImportError:
        pass

    server_port = runtime_state.port

    # Double-check single-instance port before binding
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
            s.settimeout(0.5)
            if s.connect_ex(("127.0.0.1", server_port)) == 0:
                open_dashboard_and_exit(
                    server_port,
                    reason=f"Lazy Assistant Companion Server is already active on port {server_port}.",
                )
    except SystemExit:
        raise
    except Exception:
        pass

    selected_adapter = select_network_adapter()
    if selected_adapter:
        runtime_state.set_adapter(selected_adapter)
    else:
        adapters = detect_adapters()
        if adapters:
            runtime_state.set_adapter(adapters[0])

    cert_file, key_file = ensure_self_signed_cert(cli_args.cert, cli_args.keyfile)
    ssl_context = None
    if cert_file and key_file:
        try:
            ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
            ctx.minimum_version = ssl.TLSVersion.TLSv1_2
            if hasattr(ssl, "OP_NO_TICKET"):
                ctx.options &= ~ssl.OP_NO_TICKET
            ctx.load_cert_chain(certfile=cert_file, keyfile=key_file)
            ssl_context = ctx
            runtime_state.active_use_https = True
        except Exception as ssl_err:
            logger.warning("[HTTPS Warning] Could not initialize TLS 1.2+ context (%s), running plain HTTP.", ssl_err)
            runtime_state.active_use_https = False
    else:
        logger.warning("[HTTPS Warning] Certificate not available, running plain HTTP.")
        runtime_state.active_use_https = False

    protocol_str = "https" if runtime_state.active_use_https else "http"
    vlc_port, vlc_pass = runtime_state.get_vlc_config()

    logger.info("=" * 60)
    logger.info(" Lazy Assistant Universal PC Companion Server")
    logger.info(" OS: %s | Host: %s", OS_NAME.capitalize(), platform.node())
    logger.info(" Transport Protocol: [%s]", "HTTPS (TLS Enabled by Default)" if runtime_state.active_use_https else "HTTP")
    logger.info(" Security Mode: [TOKEN AUTHENTICATED - HMAC-SHA256]")
    logger.info(" Multi-Device Pairing: Active | 4-Digit Admin PIN configured (view on localhost dashboard)")
    logger.info(" Multi-Client Sync: SSE Pub/Sub broker enabled at %s://0.0.0.0:%s/events", protocol_str, server_port)
    vlc_auth_str = "password configured" if vlc_pass else "no password"
    logger.info(" VLC Proxying: Active on %s://0.0.0.0:%s/vlc/ (VLC port %s, %s)", protocol_str, server_port, vlc_port, vlc_auth_str)
    logger.info(" Local Auto-Reconnect: Silent encrypted UDP responder on port %s", DISCOVERY_PORT)
    if selected_adapter:
        logger.info(" Selected Adapter: %s (%s)", selected_adapter["name"], selected_adapter["ip"])
    else:
        logger.info(" Preferred Adapter: Auto (All Network Interfaces)")
    logger.info(" Web Dashboard: http://localhost:%s (Localhost Only)", server_port)
    logger.info(" Mobile API Gateway: %s://0.0.0.0:%s", protocol_str, server_port)
    logger.info(" User Data Dir: %s", USER_DATA_DIR)
    logger.info(" Watch History: %s (max %d KB)", _history_file_path(), MAX_WATCH_HISTORY_FILE_BYTES // 1024)
    try:
        as_status = get_autostart_status()
        if as_status.get("enabled"):
            logger.info(" Launch at Login: Enabled (%s -> %s)", as_status.get("path"), as_status.get("registered_command") or as_status.get("command"))
        elif as_status.get("diagnostic"):
            logger.warning(" Launch at Login: Inactive (%s)", as_status.get("diagnostic"))
        else:
            logger.info(" Launch at Login: Disabled (%s)", as_status.get("path"))
    except Exception:
        pass
    logger.info("=" * 60)

    NetworkDiscoveryService.start_network_monitoring()
    NetworkDiscoveryService.start_discovery_beacon(selected_adapter)
    update_checker.start_background_monitor()
    vlc_watch_history_monitor.start()
    auto_open_browser(server_port)

    try:
        start_tray_or_serve(
            lambda: run_dual_server(app, "0.0.0.0", server_port, ssl_context),
            server_port,
        )
    finally:
        try:
            flush_pending_watch_history()
        except Exception:
            pass


if __name__ == "__main__":
    main()
