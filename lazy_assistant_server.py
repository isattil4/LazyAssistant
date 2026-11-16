#!/usr/bin/env python3
"""
Lazy Assistant Universal PC Companion Server
--------------------------------------------
Lightweight cross-platform companion server for the Lazy Assistant Android App.
Works on Windows, macOS, and Linux.

Supported Features:
- System Volume & Mute control (Pycaw on Windows, osascript on macOS, amixer/pactl on Linux)
- Display Brightness control (screen_brightness_control + OS native fallbacks)
- Power Control: Shutdown, Hibernate, Sleep, Restart, Lock, and Cancel Scheduled Shutdown
- Security:
  - HTTPS (TLS 1.2+) enabled by default with auto-generated self-signed SAN certificates.
  - Token Authentication: Bearer Token + HMAC-SHA256 timestamped request signing with replay protection.
  - Multi-Device Pairing: 4-digit PIN & QR pairing with role-based access (admin / guest).
  - Localhost-only Web Management Dashboard with per-session CSRF & Origin protection.

Quick Start:
  pip install flask pycaw cryptography screen_brightness_control
  python lazy_assistant_server.py

Run with Custom Master Auth Token:
  Windows (CMD):
    set LAZY_ASSISTANT_AUTH_TOKEN=your_token
    python lazy_assistant_server.py
  Linux/macOS:
    export LAZY_ASSISTANT_AUTH_TOKEN="your_token"
    python3 lazy_assistant_server.py
  CLI Argument:
    python lazy_assistant_server.py --token your_token
"""

import argparse
import base64
import copy
import datetime
import hashlib
import hmac
import html
import http.client
import ipaddress
import json
import logging
from logging.handlers import RotatingFileHandler
import os
import platform
import queue
import re
import secrets
import shutil
import socket
import ssl
import subprocess
import sys
import tempfile
import threading
import time
import urllib.parse
from functools import wraps


# =============================================================================
# Pre-Flask Single-Instance Launcher
# =============================================================================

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


def open_dashboard_and_exit(port, reason=None, no_browser=None):
    if no_browser is None:
        no_browser = "--no-browser" in sys.argv
    msg = reason or f"Lazy Assistant Companion Server is already active on port {port}."
    if sys.stdout is not None:
        try:
            print("=" * 60)
            print(f" [Launcher] {msg}")
            print(f" [Launcher] Opening management dashboard at http://localhost:{port} and exiting.")
            print("=" * 60)
        except Exception:
            pass
    if not no_browser:
        try:
            import webbrowser
            webbrowser.open(f"http://localhost:{port}")
        except Exception:
            pass
    sys.exit(0)


def check_already_running_early():
    """Detect before heavy imports if an instance is already listening on the configured port."""
    port = parse_port_from_argv(5000)
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
            s.settimeout(0.5)
            if s.connect_ex(("127.0.0.1", port)) == 0:
                open_dashboard_and_exit(
                    port,
                    reason=f"Lazy Assistant Companion Server is already active on port {port}.",
                )
    except SystemExit:
        raise
    except Exception:
        pass


check_already_running_early()

from flask import Flask, Response, has_request_context, jsonify, request, stream_with_context


# =============================================================================
# Paths, Constants, Logging & CLI Configuration
# =============================================================================

if getattr(sys, "frozen", False):
    BASE_DIR = os.path.dirname(sys.executable)
else:
    BASE_DIR = os.path.dirname(os.path.abspath(__file__))

DEFAULT_PORT = 5000
DEFAULT_TOKEN = ""
DEFAULT_USE_HTTPS = True
DEFAULT_VLC_PORT = 8080
DEFAULT_VLC_PASSWORD = ""
DISCOVERY_PORT = 5001
OS_NAME = platform.system().lower()
IDLE_RESTART_THRESHOLD = int(
    os.environ.get("LAZY_ASSISTANT_IDLE_RESTART_SEC", os.environ.get("LAZYASS_IDLE_RESTART_SEC", 3 * 3600))
)
REPLAY_WINDOW_SECONDS = 300.0
CLIENT_ACTIVE_TTL_SECONDS = 120.0
CERT_RENEW_BEFORE_DAYS = 7


def setup_logging(base_dir):
    log = logging.getLogger("lazy_assistant")
    if log.handlers:
        return log
    log.setLevel(logging.INFO)
    log.propagate = False
    formatter = logging.Formatter("%(asctime)s [%(levelname)s] %(message)s", datefmt="%H:%M:%S")

    try:
        os.makedirs(base_dir, exist_ok=True)
        file_handler = RotatingFileHandler(
            os.path.join(base_dir, "lazy_assistant_server.log"),
            maxBytes=1_000_000,
            backupCount=3,
            encoding="utf-8",
        )
        file_handler.setFormatter(logging.Formatter("%(asctime)s [%(levelname)s] %(message)s"))
        log.addHandler(file_handler)
    except Exception:
        pass

    if sys.stdout is not None:
        try:
            stream_handler = logging.StreamHandler(sys.stdout)
            stream_handler.setFormatter(formatter)
            log.addHandler(stream_handler)
        except Exception:
            pass

    if not log.handlers:
        log.addHandler(logging.NullHandler())
    return log


logger = setup_logging(BASE_DIR)


def _subprocess_kwargs():
    """Return platform-specific subprocess kwargs (suppresses console flash in --noconsole .exe builds)."""
    if "windows" in OS_NAME:
        create_no_window = getattr(subprocess, "CREATE_NO_WINDOW", 0x08000000)
        return {"creationflags": create_no_window}
    return {}


def _run_cmd_quiet(args, timeout=3.0):
    return subprocess.run(
        args,
        shell=False,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
        timeout=timeout,
        **_subprocess_kwargs(),
    )


def _check_output_quiet(args, timeout=3.0):
    return subprocess.check_output(
        args,
        shell=False,
        stderr=subprocess.DEVNULL,
        text=True,
        timeout=timeout,
        **_subprocess_kwargs(),
    )


def parse_cli_args():
    parser = argparse.ArgumentParser(description="Lazy Assistant Universal PC Companion Server")
    parser.add_argument("--no-browser", action="store_true", help="Do not automatically launch web dashboard")
    parser.add_argument("--token", "-t", default="", help="Authentication token for HMAC-SHA256 request signing")
    parser.add_argument("--pin", default="", help="4-digit pairing PIN (defaults to auto-generated or clients.json)")
    parser.add_argument(
        "--port",
        "-p",
        type=int,
        default=int(os.environ.get("LAZY_ASSISTANT_PORT", os.environ.get("LAZYASS_PORT", DEFAULT_PORT))),
        help="Server port (default: 5000)",
    )
    parser.add_argument("--adapter", "-a", default="", help="Network adapter name, IP, or index for UDP broadcast")
    parser.add_argument("--cert", default="cert.pem", help="SSL certificate file path (default: cert.pem)")
    parser.add_argument("--keyfile", default="key.pem", help="SSL private key file path (default: key.pem)")
    parser.add_argument("--vlc-port", type=int, default=None, help="VLC media player HTTP port (default: 8080)")
    parser.add_argument("--vlc-password", "--vlc-pass", default=None, help="VLC media player HTTP password")
    parsed, _ = parser.parse_known_args()
    parsed.port = max(1, min(65535, int(parsed.port)))
    if parsed.vlc_port is not None:
        parsed.vlc_port = max(1, min(65535, int(parsed.vlc_port)))
    return parsed


cli_args = parse_cli_args()
app = Flask(__name__)


# =============================================================================
# Atomic & Cached Configuration Store (clients.json & settings.json)
# =============================================================================

CLIENTS_FILE = os.path.join(BASE_DIR, "clients.json")
SETTINGS_FILE = os.path.join(BASE_DIR, "settings.json")


class ConfigStore:
    """Thread-safe JSON config persistence with mtime caching and atomic writes."""

    def __init__(self, clients_file, settings_file):
        self.clients_file = clients_file
        self.settings_file = settings_file
        self._clients_lock = threading.RLock()
        self._settings_lock = threading.RLock()
        self._clients_cache = None
        self._clients_mtime = None
        self._settings_cache = None
        self._settings_mtime = None

    @staticmethod
    def _default_clients():
        return {"admin_pin": "", "devices": {}, "revoked_devices": {}}

    @staticmethod
    def _default_settings():
        return {
            "selected_adapter_ip": "",
            "vlc_skipped": False,
            "vlc_port": DEFAULT_VLC_PORT,
            "vlc_password": DEFAULT_VLC_PASSWORD,
            "master_token": "",
        }

    @staticmethod
    def _atomic_write_json(path, data, private_perms=False):
        directory = os.path.dirname(path) or BASE_DIR
        os.makedirs(directory, exist_ok=True)
        fd, tmp_path = tempfile.mkstemp(prefix=".tmp_", suffix=".json", dir=directory)
        try:
            with os.fdopen(fd, "w", encoding="utf-8") as f:
                json.dump(data, f, indent=2)
                f.flush()
                os.fsync(f.fileno())
            if private_perms and os.name == "posix":
                try:
                    os.chmod(tmp_path, 0o600)
                except Exception:
                    pass
            os.replace(tmp_path, path)
        except Exception:
            try:
                if os.path.exists(tmp_path):
                    os.unlink(tmp_path)
            except Exception:
                pass
            raise

    def load_clients(self):
        with self._clients_lock:
            if os.path.exists(self.clients_file):
                try:
                    mtime = os.path.getmtime(self.clients_file)
                    if self._clients_cache is not None and mtime == self._clients_mtime:
                        return copy.deepcopy(self._clients_cache)
                    with open(self.clients_file, "r", encoding="utf-8") as f:
                        loaded = json.load(f)
                    if not isinstance(loaded, dict):
                        loaded = self._default_clients()
                    loaded.setdefault("admin_pin", "")
                    if not isinstance(loaded.get("devices"), dict):
                        loaded["devices"] = {}
                    if not isinstance(loaded.get("revoked_devices"), dict):
                        loaded["revoked_devices"] = {}
                    self._clients_cache = loaded
                    self._clients_mtime = mtime
                    return copy.deepcopy(loaded)
                except Exception as e:
                    logger.warning("Could not read clients.json: %s", e)
                    if self._clients_cache is not None:
                        return copy.deepcopy(self._clients_cache)
            return self._default_clients()

    def save_clients(self, data):
        with self._clients_lock:
            try:
                self._atomic_write_json(self.clients_file, data, private_perms=True)
                self._clients_cache = copy.deepcopy(data)
                try:
                    self._clients_mtime = os.path.getmtime(self.clients_file)
                except Exception:
                    self._clients_mtime = time.time()
            except Exception as e:
                logger.warning("Could not save clients.json: %s", e)

    def update_clients(self, mutator):
        with self._clients_lock:
            data = self.load_clients()
            result = mutator(data)
            self.save_clients(data)
            return result

    def load_settings(self):
        with self._settings_lock:
            defaults = self._default_settings()
            if os.path.exists(self.settings_file):
                try:
                    mtime = os.path.getmtime(self.settings_file)
                    if self._settings_cache is not None and mtime == self._settings_mtime:
                        return copy.deepcopy(self._settings_cache)
                    with open(self.settings_file, "r", encoding="utf-8") as f:
                        loaded = json.load(f)
                    if isinstance(loaded, dict):
                        merged = dict(defaults)
                        merged.update(loaded)
                    else:
                        merged = defaults
                    self._settings_cache = merged
                    self._settings_mtime = mtime
                    return copy.deepcopy(merged)
                except Exception as e:
                    logger.warning("Could not read settings.json: %s", e)
                    if self._settings_cache is not None:
                        return copy.deepcopy(self._settings_cache)
            return defaults

    def save_settings(self, data):
        with self._settings_lock:
            try:
                self._atomic_write_json(self.settings_file, data, private_perms=False)
                self._settings_cache = copy.deepcopy(data)
                try:
                    self._settings_mtime = os.path.getmtime(self.settings_file)
                except Exception:
                    self._settings_mtime = time.time()
            except Exception as e:
                logger.warning("Could not save settings.json: %s", e)


config_store = ConfigStore(CLIENTS_FILE, SETTINGS_FILE)


def load_clients_data():
    return config_store.load_clients()


def save_clients_data(data):
    config_store.save_clients(data)


def update_clients_data(mutator):
    return config_store.update_clients(mutator)


def load_settings():
    return config_store.load_settings()


def save_settings(data):
    config_store.save_settings(data)


# =============================================================================
# Thread-Safe Runtime State & Event Broker
# =============================================================================

class RuntimeState:
    """Centralized, thread-safe runtime state replacing ad-hoc globals."""

    def __init__(self, args, store):
        self._lock = threading.RLock()
        self.port = args.port
        self.active_use_https = DEFAULT_USE_HTTPS
        self.dashboard_csrf_token = secrets.token_urlsafe(24)

        clients_init = store.load_clients()
        settings_init = store.load_settings()

        env_token = os.environ.get("LAZY_ASSISTANT_AUTH_TOKEN", "") or os.environ.get("LAZYASS_AUTH_TOKEN", "")
        raw_token = args.token or env_token or settings_init.get("master_token") or DEFAULT_TOKEN or ""
        token = str(raw_token).strip()
        if not token:
            token = secrets.token_hex(24)
            settings_init["master_token"] = token
            store.save_settings(settings_init)
        self.auth_token = token

        env_pin = os.environ.get("LAZY_ASSISTANT_PIN", "") or os.environ.get("LAZYASS_PIN", "")
        pin = (getattr(args, "pin", "") or env_pin or clients_init.get("admin_pin", "")).strip()
        if not pin:
            pin = f"{secrets.randbelow(9000) + 1000}"
            clients_init["admin_pin"] = pin
            store.save_clients(clients_init)
        self.admin_pin = pin

        env_vlc_port = os.environ.get("VLC_PORT")
        if args.vlc_port is not None:
            self.vlc_port = args.vlc_port
        elif env_vlc_port:
            try:
                self.vlc_port = max(1, min(65535, int(env_vlc_port)))
            except Exception:
                self.vlc_port = DEFAULT_VLC_PORT
        else:
            try:
                self.vlc_port = max(1, min(65535, int(settings_init.get("vlc_port") or DEFAULT_VLC_PORT)))
            except Exception:
                self.vlc_port = DEFAULT_VLC_PORT

        env_vlc_pass = os.environ.get("VLC_PASSWORD")
        if args.vlc_password is not None:
            self.vlc_password = args.vlc_password
        elif env_vlc_pass is not None:
            self.vlc_password = env_vlc_pass
        else:
            saved_pass = settings_init.get("vlc_password")
            self.vlc_password = str(saved_pass if saved_pass is not None else DEFAULT_VLC_PASSWORD)

        self.current_active_ip = ""
        self.current_adapter_name = ""
        self.selected_adapter = None
        self.ip_changed = False
        self.new_detected_ip = ""
        self.state_version = 1
        self.is_connected = False
        self.last_connection_time = 0.0
        self.qr_cache = {"key": None, "ts": 0}
        self.active_clients = {}
        self.active_sse_clients = {}
        self.device_generations = {}

    def next_state_version(self):
        with self._lock:
            self.state_version += 1
            return self.state_version

    def get_state_version(self):
        with self._lock:
            return self.state_version

    def set_adapter(self, adapter_dict):
        with self._lock:
            self.selected_adapter = dict(adapter_dict) if adapter_dict else None
            if adapter_dict:
                self.current_active_ip = adapter_dict.get("ip", "")
                self.current_adapter_name = adapter_dict.get("name", "")

    def get_network_snapshot(self):
        with self._lock:
            return {
                "selected_adapter": dict(self.selected_adapter) if self.selected_adapter else None,
                "active_ip": self.current_active_ip,
                "adapter_name": self.current_adapter_name,
                "ip_changed": self.ip_changed,
                "new_detected_ip": self.new_detected_ip,
            }

    def record_connection(self):
        with self._lock:
            self.last_connection_time = time.time()
            first_connect = not self.is_connected
            if first_connect:
                self.is_connected = True
            return first_connect

    def check_idle_and_reset_beacon(self, threshold_sec):
        with self._lock:
            if self.is_connected and self.last_connection_time > 0:
                idle_duration = time.time() - self.last_connection_time
                if idle_duration >= threshold_sec:
                    self.is_connected = False
                    return True, idle_duration
            return self.is_connected, 0.0

    def is_beacon_suppressed(self):
        with self._lock:
            return self.is_connected

    def record_client_activity(self, device_id, device_name, ip):
        now = time.time()
        with self._lock:
            existing = self.active_clients.get(device_id, {})
            resolved_name = device_name or existing.get("name") or ip or "Unknown"
            resolved_ip = ip or existing.get("ip") or ""
            self.active_clients[device_id] = {
                "device_id": device_id,
                "name": resolved_name,
                "ip": resolved_ip,
                "last_seen": now,
            }
            if device_id and device_id != "default_device" and resolved_ip:
                fallback = self.active_clients.get("default_device")
                if fallback and fallback.get("ip") == resolved_ip:
                    self.active_clients.pop("default_device", None)
            cutoff = now - CLIENT_ACTIVE_TTL_SECONDS
            expired = [
                did
                for did, info in self.active_clients.items()
                if info["last_seen"] < cutoff and self.active_sse_clients.get(did, 0) <= 0
            ]
            for did in expired:
                self.active_clients.pop(did, None)

    def find_active_device_by_ip(self, ip):
        if not ip:
            return None
        cutoff = time.time() - CLIENT_ACTIVE_TTL_SECONDS
        with self._lock:
            best = None
            for did, info in self.active_clients.items():
                if did == "default_device":
                    continue
                if info.get("ip") == ip and (
                    info["last_seen"] >= cutoff or self.active_sse_clients.get(did, 0) > 0
                ):
                    if best is None or info["last_seen"] > best["last_seen"]:
                        best = info
            return dict(best) if best else None

    def increment_sse_client(self, device_id, device_name, ip):
        if not device_id:
            return
        now = time.time()
        with self._lock:
            self.active_sse_clients[device_id] = self.active_sse_clients.get(device_id, 0) + 1
            existing = self.active_clients.get(device_id, {})
            resolved_ip = ip or existing.get("ip") or ""
            self.active_clients[device_id] = {
                "device_id": device_id,
                "name": device_name or existing.get("name") or resolved_ip or "Unknown",
                "ip": resolved_ip,
                "last_seen": now,
            }
            if device_id != "default_device" and resolved_ip:
                fallback = self.active_clients.get("default_device")
                if fallback and fallback.get("ip") == resolved_ip:
                    self.active_clients.pop("default_device", None)

    def decrement_sse_client(self, device_id):
        if not device_id:
            return
        now = time.time()
        with self._lock:
            count = self.active_sse_clients.get(device_id, 0)
            if count <= 1:
                self.active_sse_clients.pop(device_id, None)
            else:
                self.active_sse_clients[device_id] = count - 1
            if device_id in self.active_clients:
                self.active_clients[device_id]["last_seen"] = now

    def is_client_active(self, device_id):
        cutoff = time.time() - CLIENT_ACTIVE_TTL_SECONDS
        with self._lock:
            if self.active_sse_clients.get(device_id, 0) > 0:
                return True
            info = self.active_clients.get(device_id)
            return bool(info and info.get("last_seen", 0) >= cutoff)

    def get_client_last_seen(self, device_id):
        now = time.time()
        with self._lock:
            if self.active_sse_clients.get(device_id, 0) > 0:
                return now
            info = self.active_clients.get(device_id)
            return info.get("last_seen", 0) if info else 0

    def get_active_clients(self):
        now = time.time()
        cutoff = now - CLIENT_ACTIVE_TTL_SECONDS
        with self._lock:
            result = []
            seen_ids = set()
            for did, info in self.active_clients.items():
                sse_count = self.active_sse_clients.get(did, 0)
                if info["last_seen"] >= cutoff or sse_count > 0:
                    entry = dict(info)
                    if sse_count > 0:
                        entry["last_seen"] = max(entry["last_seen"], now)
                    result.append(entry)
                    seen_ids.add(did)
            for did, sse_count in self.active_sse_clients.items():
                if sse_count > 0 and did not in seen_ids:
                    result.append(
                        {
                            "device_id": did,
                            "name": did,
                            "ip": "",
                            "last_seen": now,
                        }
                    )
            return result

    def pop_active_client(self, device_id):
        with self._lock:
            self.active_sse_clients.pop(device_id, None)
            popped = self.active_clients.pop(device_id, None)
            popped_ip = (popped or {}).get("ip")
            if popped_ip:
                has_other = any(
                    did != "default_device" and info.get("ip") == popped_ip
                    for did, info in self.active_clients.items()
                )
                if not has_other:
                    fallback = self.active_clients.get("default_device")
                    if fallback and fallback.get("ip") == popped_ip:
                        self.active_clients.pop("default_device", None)
                        self.active_sse_clients.pop("default_device", None)
            return popped

    def get_device_generation(self, device_id):
        if not device_id:
            return 0
        with self._lock:
            return self.device_generations.get(device_id, 0)

    def bump_device_generation(self, device_id):
        if not device_id:
            return 0
        with self._lock:
            next_gen = self.device_generations.get(device_id, 0) + 1
            self.device_generations[device_id] = next_gen
            self.qr_cache = {"key": None, "ts": 0}
            return next_gen

    def get_or_refresh_qr_ts(self, active_ip, force_refresh=False):
        with self._lock:
            key = (active_ip, self.port, self.vlc_port, self.auth_token, self.admin_pin)
            if force_refresh or self.qr_cache["key"] != key or not self.qr_cache["ts"]:
                self.qr_cache["key"] = key
                self.qr_cache["ts"] = int(time.time() * 1000)
            return self.qr_cache["ts"]

    def set_auth_token(self, new_token):
        with self._lock:
            self.auth_token = new_token

    def set_admin_pin(self, new_pin):
        with self._lock:
            self.admin_pin = new_pin

    def set_vlc_config(self, port, password):
        with self._lock:
            self.vlc_port = max(1, min(65535, int(port)))
            self.vlc_password = str(password)

    def get_vlc_config(self):
        with self._lock:
            return self.vlc_port, self.vlc_password


runtime_state = RuntimeState(cli_args, config_store)

_subscribers_lock = threading.Lock()
_system_event_subscribers = []


def next_state_version():
    return runtime_state.next_state_version()


def broadcast_system_event(event_type, payload, source_device_id=None):
    version = runtime_state.next_state_version()
    event_envelope = {
        "version": version,
        "event": event_type,
        "data": payload,
        "source_device_id": source_device_id,
        "timestamp": time.time(),
    }
    msg_text = json.dumps(event_envelope)
    with _subscribers_lock:
        stale = []
        for q in _system_event_subscribers:
            try:
                q.put_nowait(msg_text)
            except queue.Full:
                pass
            except Exception:
                stale.append(q)
        for sq in stale:
            if sq in _system_event_subscribers:
                _system_event_subscribers.remove(sq)
    return version


def record_client_activity(device_id, device_name, ip):
    runtime_state.record_client_activity(device_id, device_name, ip)


def get_active_clients():
    return runtime_state.get_active_clients()


def get_device_role(device_id, provided_token=""):
    cdata = load_clients_data()
    if device_id and device_id != "default_device" and device_id in cdata.get("revoked_devices", {}):
        return "guest"
    with runtime_state._lock:
        master_token = runtime_state.auth_token
    if master_token and provided_token == master_token:
        return "admin"
    devs = cdata.get("devices", {})
    if device_id in devs:
        dev = devs[device_id]
        if not provided_token or dev.get("token") == provided_token:
            return dev.get("role", "guest")
    if provided_token:
        for dev in devs.values():
            if dev.get("token") == provided_token:
                return dev.get("role", "guest")
    if master_token:
        return "guest"
    return "admin"


# =============================================================================
# Network Adapter Discovery (Cached + shell=False)
# =============================================================================

class AdapterManager:
    """Detects and ranks IPv4 network adapters with a short TTL cache."""

    def __init__(self, ttl_seconds=8.0):
        self.ttl_seconds = ttl_seconds
        self._lock = threading.Lock()
        self._cache = []
        self._last_scan = 0.0

    @staticmethod
    def _is_wifi_name(name_lower):
        if any(k in name_lower for k in ("wi-fi", "wifi", "wireless", "wlan", "802.11", "airport")):
            return True
        return name_lower.startswith(("wl", "wlan", "wlp", "wlo", "wlx"))

    @staticmethod
    def _is_virtual_adapter(ad):
        name = (ad.get("name") or "").lower()
        virtual_keywords = (
            "vethernet",
            "hyper-v",
            "virtual",
            "vmware",
            "vmnet",
            "vbox",
            "wsl",
            "loopback",
            "pseudo",
            "teredo",
            "isatap",
            "docker",
            "tailscale",
            "zerotier",
            "wireguard",
            "openvpn",
            "nordlynx",
            "protonvpn",
            "mullvad",
            "cloudflare",
            "warp",
            "anyconnect",
            "pangp",
            "globalprotect",
            "fortinet",
            "hamachi",
            "radmin",
            "softether",
            "bluetooth",
            "npcap",
            "wi-fi direct",
            "hosted network",
            "wintun",
            "tap-windows",
            "tun-windows",
            "tunnel",
            "virbr",
            "br-",
            "veth",
            "utun",
        )
        if any(v in name for v in virtual_keywords):
            return True
        if name.startswith(("local area connection*", "tun", "tap", "wg", "zt", "awdl", "llw", "feth")):
            return True
        if re.search(r"\b(tun|tap|wg|zt|veth|virbr)\d*\b", name):
            return True
        return False

    @classmethod
    def _adapter_rank(cls, ad):
        name = ad["name"].lower()
        ip = ad["ip"]
        score = 100

        if cls._is_virtual_adapter(ad):
            score -= 120
        elif cls._is_wifi_name(name):
            score += 100
        elif "ethernet" in name or re.search(r"\blan\b", name) or name.startswith(("eth", "enp", "eno", "ens", "en")):
            score += 25

        if ip.startswith("169.254."):
            score -= 150
        elif ip.startswith("192.168."):
            score += 15
        elif ip.startswith("10.") or re.match(r"^172\.(1[6-9]|2\d|3[0-1])\.", ip):
            score += 10
        return -score

    def _scan_adapters(self):
        adapters = []
        try:
            import psutil
            for iface_name, addrs in psutil.net_if_addrs().items():
                for addr in addrs:
                    if addr.family == socket.AF_INET and addr.address != "127.0.0.1":
                        bcast = addr.broadcast or "255.255.255.255"
                        adapters.append({"name": iface_name, "ip": addr.address, "broadcast": bcast})
            if adapters:
                return self._finalize(adapters)
        except Exception:
            pass

        if "windows" in OS_NAME:
            try:
                raw = _check_output_quiet(
                    [
                        "powershell",
                        "-NoProfile",
                        "-NonInteractive",
                        "-Command",
                        "Get-NetIPAddress -AddressFamily IPv4 | Select-Object -Property InterfaceAlias, IPAddress, PrefixLength | ConvertTo-Json",
                    ],
                    timeout=3.0,
                ).strip()
                if raw:
                    items = json.loads(raw)
                    if isinstance(items, dict):
                        items = [items]
                    for item in items:
                        ip = item.get("IPAddress")
                        alias = item.get("InterfaceAlias", "Adapter")
                        prefix = item.get("PrefixLength", 24)
                        if ip and ip != "127.0.0.1" and "loopback" not in alias.lower():
                            try:
                                net = ipaddress.IPv4Network(f"{ip}/{prefix}", strict=False)
                                bcast = str(net.broadcast_address)
                            except Exception:
                                bcast = "255.255.255.255"
                            adapters.append({"name": alias, "ip": ip, "broadcast": bcast})
            except Exception:
                pass

            if not adapters:
                try:
                    out = _check_output_quiet(["ipconfig", "/all"], timeout=3.0)
                    current_adapter = "Ethernet/Wi-Fi"
                    current_ip = None
                    current_mask = "255.255.255.0"
                    for line in out.splitlines():
                        line_s = line.strip()
                        if line and not line.startswith(" ") and ":" in line:
                            current_adapter = line.split(":")[0].strip()
                            current_ip = None
                        elif "IPv4 Address" in line_s or "IP Address" in line_s:
                            m = re.search(r"(\d+\.\d+\.\d+\.\d+)", line_s)
                            if m:
                                current_ip = m.group(1)
                        elif "Subnet Mask" in line_s:
                            m = re.search(r"(\d+\.\d+\.\d+\.\d+)", line_s)
                            if m:
                                current_mask = m.group(1)
                        if current_ip and current_ip != "127.0.0.1":
                            try:
                                net = ipaddress.IPv4Network(f"{current_ip}/{current_mask}", strict=False)
                                bcast = str(net.broadcast_address)
                            except Exception:
                                bcast = "255.255.255.255"
                            adapters.append({"name": current_adapter, "ip": current_ip, "broadcast": bcast})
                            current_ip = None
                except Exception:
                    pass

        elif "darwin" in OS_NAME:
            try:
                out = _check_output_quiet(["ifconfig"], timeout=3.0)
                current_iface = "en0"
                for line in out.splitlines():
                    if line and not line.startswith("\t") and not line.startswith(" "):
                        current_iface = line.split(":")[0]
                    elif "inet " in line:
                        parts = line.strip().split()
                        if len(parts) >= 2:
                            ip = parts[1]
                            bcast = "255.255.255.255"
                            if "broadcast" in parts and parts.index("broadcast") + 1 < len(parts):
                                bcast = parts[parts.index("broadcast") + 1]
                            if ip != "127.0.0.1":
                                adapters.append({"name": current_iface, "ip": ip, "broadcast": bcast})
            except Exception:
                pass

        else:
            try:
                out = _check_output_quiet(["ip", "-4", "-o", "addr", "show"], timeout=3.0)
                for line in out.splitlines():
                    parts = line.strip().split()
                    if len(parts) >= 4:
                        iface = parts[1]
                        ip = parts[3].split("/")[0]
                        bcast = "255.255.255.255"
                        if "brd" in parts and parts.index("brd") + 1 < len(parts):
                            bcast = parts[parts.index("brd") + 1]
                        if iface != "lo" and ip != "127.0.0.1":
                            adapters.append({"name": iface, "ip": ip, "broadcast": bcast})
            except Exception:
                pass

        if not adapters:
            try:
                host_ips = socket.gethostbyname_ex(socket.gethostname())[2]
                for i, ip in enumerate(host_ips):
                    if ip != "127.0.0.1":
                        adapters.append({"name": f"Interface {i + 1}", "ip": ip, "broadcast": "255.255.255.255"})
            except Exception:
                pass

        return self._finalize(adapters)

    def _finalize(self, adapters):
        seen_ips = set()
        filtered = []
        for ad in adapters:
            if ad["ip"] in seen_ips:
                continue
            seen_ips.add(ad["ip"])
            if not self._is_virtual_adapter(ad):
                filtered.append(ad)
        filtered.sort(key=self._adapter_rank)
        return filtered

    def get_adapters(self, force=False):
        with self._lock:
            now = time.monotonic()
            if not force and self._cache and (now - self._last_scan) < self.ttl_seconds:
                return copy.deepcopy(self._cache)
            scanned = self._scan_adapters()
            self._cache = scanned
            self._last_scan = now
            return copy.deepcopy(scanned)


adapter_manager = AdapterManager(ttl_seconds=8.0)


def detect_adapters(force=False):
    return adapter_manager.get_adapters(force=force)


def select_network_adapter():
    adapters = detect_adapters(force=True)
    st = load_settings()
    saved_ip = st.get("selected_adapter_ip", "")
    if saved_ip:
        for ad in adapters:
            if ad["ip"] == saved_ip:
                return ad
    cli_ad = (
        cli_args.adapter
        or os.environ.get("LAZY_ASSISTANT_BROADCAST_ADAPTER", os.environ.get("LAZYASS_BROADCAST_ADAPTER", ""))
    ).strip()
    if cli_ad:
        for ad in adapters:
            if cli_ad.lower() in ad["name"].lower() or cli_ad == ad["ip"]:
                return ad
    return adapters[0] if adapters else None


# =============================================================================
# Self-Signed TLS Certificate Manager (with Expiry Renewal)
# =============================================================================

class TlsCertManager:
    """Manages self-signed TLS SAN certificate generation and expiration renewal."""

    @staticmethod
    def _resolve_paths(cert_path=None, key_path=None):
        resolved_cert = os.path.join(BASE_DIR, "cert.pem") if (not cert_path or cert_path == "cert.pem") else cert_path
        resolved_key = os.path.join(BASE_DIR, "key.pem") if (not key_path or key_path == "key.pem") else key_path
        return resolved_cert, resolved_key

    @staticmethod
    def _is_cert_valid(cert_path):
        try:
            from cryptography import x509
            with open(cert_path, "rb") as f:
                cert = x509.load_pem_x509_certificate(f.read())
            now = datetime.datetime.now(datetime.timezone.utc)
            not_after = getattr(cert, "not_valid_after_utc", None)
            if not_after is None:
                not_after = cert.not_valid_after.replace(tzinfo=datetime.timezone.utc)
            remaining = not_after - now
            if remaining < datetime.timedelta(days=CERT_RENEW_BEFORE_DAYS):
                logger.info("[HTTPS] Existing certificate expired or expiring soon; regenerating.")
                return False
            return True
        except ImportError:
            return os.path.getsize(cert_path) > 0
        except Exception as e:
            logger.warning("[HTTPS] Could not validate existing cert.pem (%s); regenerating.", e)
            return False

    @classmethod
    def ensure_self_signed_cert(cls, cert_path=None, key_path=None):
        cert_path, key_path = cls._resolve_paths(cert_path, key_path)
        if os.path.exists(cert_path) and os.path.exists(key_path) and cls._is_cert_valid(cert_path):
            return cert_path, key_path

        logger.info("[HTTPS] Creating self-signed TLS certificate (%s, %s)...", cert_path, key_path)
        san_dns = ["localhost"]
        try:
            hname = socket.gethostname()
            if hname and hname not in san_dns:
                san_dns.append(hname)
        except Exception:
            pass

        seen_ips = {"127.0.0.1"}
        try:
            for ad in detect_adapters():
                a_ip = ad.get("ip")
                if a_ip:
                    seen_ips.add(a_ip)
        except Exception:
            pass
        try:
            local_ip = socket.gethostbyname(socket.gethostname())
            if local_ip:
                seen_ips.add(local_ip)
        except Exception:
            pass

        try:
            from cryptography import x509
            from cryptography.hazmat.primitives import hashes, serialization
            from cryptography.hazmat.primitives.asymmetric import rsa
            from cryptography.x509.oid import ExtendedKeyUsageOID, NameOID

            key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
            subject = issuer = x509.Name(
                [
                    x509.NameAttribute(NameOID.COUNTRY_NAME, "US"),
                    x509.NameAttribute(NameOID.ORGANIZATION_NAME, "Lazy Assistant"),
                    x509.NameAttribute(NameOID.COMMON_NAME, "LazyAssistant"),
                ]
            )
            san_list = [x509.DNSName(d) for d in san_dns]
            for ip in seen_ips:
                try:
                    san_list.append(x509.IPAddress(ipaddress.IPv4Address(ip)))
                except Exception:
                    pass

            now = datetime.datetime.now(datetime.timezone.utc)
            cert = (
                x509.CertificateBuilder()
                .subject_name(subject)
                .issuer_name(issuer)
                .public_key(key.public_key())
                .serial_number(x509.random_serial_number())
                .not_valid_before(now - datetime.timedelta(days=1))
                .not_valid_after(now + datetime.timedelta(days=365))
                .add_extension(x509.BasicConstraints(ca=True, path_length=None), critical=True)
                .add_extension(x509.ExtendedKeyUsage([ExtendedKeyUsageOID.SERVER_AUTH]), critical=False)
                .add_extension(
                    x509.KeyUsage(
                        digital_signature=True,
                        key_encipherment=True,
                        key_cert_sign=True,
                        content_commitment=False,
                        data_encipherment=False,
                        key_agreement=False,
                        crl_sign=False,
                        encipher_only=False,
                        decipher_only=False,
                    ),
                    critical=True,
                )
                .add_extension(x509.SubjectAlternativeName(san_list), critical=False)
                .sign(key, hashes.SHA256())
            )

            key_bytes = key.private_bytes(
                encoding=serialization.Encoding.PEM,
                format=serialization.PrivateFormat.TraditionalOpenSSL,
                encryption_algorithm=serialization.NoEncryption(),
            )
            fd = os.open(key_path, os.O_CREAT | os.O_WRONLY | os.O_TRUNC, 0o600)
            with os.fdopen(fd, "wb") as f:
                f.write(key_bytes)
            with open(cert_path, "wb") as f:
                f.write(cert.public_bytes(serialization.Encoding.PEM))
            logger.info("[HTTPS] Self-signed certificate created successfully: %s", cert_path)
            return cert_path, key_path
        except Exception as e:
            try:
                san_entries = [f"DNS:{d}" for d in san_dns] + [f"IP:{ip}" for ip in seen_ips]
                cmd = [
                    "openssl",
                    "req",
                    "-x509",
                    "-newkey",
                    "rsa:2048",
                    "-nodes",
                    "-out",
                    cert_path,
                    "-keyout",
                    key_path,
                    "-days",
                    "365",
                    "-subj",
                    "/CN=LazyAssistant",
                    "-addext",
                    f"subjectAltName={','.join(san_entries)}",
                ]
                _run_cmd_quiet(cmd, timeout=10.0)
                if os.name == "posix":
                    try:
                        os.chmod(key_path, 0o600)
                    except Exception:
                        pass
                logger.info("[HTTPS] OpenSSL CLI generated certificate successfully: %s", cert_path)
                return cert_path, key_path
            except Exception as sub_err:
                logger.warning("[HTTPS Warning] Could not auto-generate certificate (%s / %s).", e, sub_err)
                return None, None


def ensure_self_signed_cert(cert_path=None, key_path=None):
    return TlsCertManager.ensure_self_signed_cert(cert_path, key_path)


# =============================================================================
# VLC Detection, Configuration & Shared Event Broker
# =============================================================================

_VLC_INSTALLED_CACHE = {"value": None, "ts": 0.0}
_VLC_INSTALLED_LOCK = threading.Lock()


def check_vlc_installed(force=False):
    with _VLC_INSTALLED_LOCK:
        now = time.monotonic()
        if not force and _VLC_INSTALLED_CACHE["value"] is not None and (now - _VLC_INSTALLED_CACHE["ts"]) < 15.0:
            return _VLC_INSTALLED_CACHE["value"]

        found = False
        if "windows" in OS_NAME:
            for p in (
                r"C:\Program Files\VideoLAN\VLC\vlc.exe",
                r"C:\Program Files (x86)\VideoLAN\VLC\vlc.exe",
            ):
                if os.path.exists(p):
                    found = True
                    break
            if not found and shutil.which("vlc"):
                found = True
        elif "darwin" in OS_NAME:
            found = os.path.exists("/Applications/VLC.app") or bool(shutil.which("vlc"))
        else:
            found = bool(shutil.which("vlc"))

        _VLC_INSTALLED_CACHE["value"] = found
        _VLC_INSTALLED_CACHE["ts"] = now
        return found


def check_vlc_http_running(port=8080):
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
            s.settimeout(0.6)
            return s.connect_ex(("127.0.0.1", int(port))) == 0
    except Exception:
        return False


def get_vlcrc_path():
    if "windows" in OS_NAME:
        appdata = os.environ.get("APPDATA")
        if appdata:
            return os.path.join(appdata, "vlc", "vlcrc")
        return os.path.join(os.path.expanduser("~"), "AppData", "Roaming", "vlc", "vlcrc")
    if "darwin" in OS_NAME:
        return os.path.expanduser("~/Library/Preferences/org.videolan.vlc/vlcrc")
    return os.path.expanduser("~/.config/vlc/vlcrc")


def is_vlc_process_running():
    try:
        if "windows" in OS_NAME:
            out = _check_output_quiet(["tasklist", "/FI", "IMAGENAME eq vlc.exe"], timeout=2.5)
            return "vlc.exe" in out.lower()
        out = _check_output_quiet(["pgrep", "-x", "vlc"], timeout=2.5)
        return bool(out.strip())
    except Exception:
        return False


def autoconfig_vlc_lua_http(custom_password=None, port=8080):
    port = max(1, min(65535, int(port)))
    password = custom_password or secrets.token_hex(6)
    vlcrc_path = get_vlcrc_path()
    os.makedirs(os.path.dirname(vlcrc_path), exist_ok=True)

    lines = []
    if os.path.exists(vlcrc_path):
        try:
            with open(vlcrc_path, "r", encoding="utf-8", errors="ignore") as f:
                lines = f.readlines()
        except Exception:
            lines = []

    has_extraintf = False
    has_password = False
    has_port = False
    new_lines = []

    for line in lines:
        stripped = line.strip()
        if re.match(r"^#?\s*extraintf\s*=", stripped, re.IGNORECASE):
            new_lines.append("extraintf=http\n")
            has_extraintf = True
        elif re.match(r"^#?\s*http-password\s*=", stripped, re.IGNORECASE):
            new_lines.append(f"http-password={password}\n")
            has_password = True
        elif re.match(r"^#?\s*http-port\s*=", stripped, re.IGNORECASE):
            new_lines.append(f"http-port={port}\n")
            has_port = True
        else:
            new_lines.append(line)

    if not has_extraintf or not has_password or not has_port:
        new_lines.append("\n# --- Added automatically by Lazy Assistant Universal Server ---\n")
        if not has_extraintf:
            new_lines.append("extraintf=http\n")
        if not has_password:
            new_lines.append(f"http-password={password}\n")
        if not has_port:
            new_lines.append(f"http-port={port}\n")

    with open(vlcrc_path, "w", encoding="utf-8") as f:
        f.writelines(new_lines)

    runtime_state.set_vlc_config(port, password)
    st = load_settings()
    st["vlc_password"] = password
    st["vlc_port"] = port
    st["vlc_skipped"] = False
    save_settings(st)

    running = is_vlc_process_running()
    return password, port, vlcrc_path, running


def _resolve_vlc_target(params=None, port=None, password=None):
    default_port, default_pass = runtime_state.get_vlc_config()
    req_headers = request.headers if has_request_context() else {}

    raw_port = (
        port
        or req_headers.get("X-VLC-Port")
        or (params.get("vlc_port") if params else None)
        or default_port
    )
    try:
        vlc_port = max(1, min(65535, int(raw_port)))
    except Exception:
        vlc_port = default_port or 8080

    if password is not None:
        vlc_pass = str(password)
    else:
        hdr_pass = req_headers.get("X-VLC-Password")
        param_pass = params.get("vlc_password") if params else None
        vlc_pass = hdr_pass if hdr_pass is not None else (param_pass if param_pass is not None else default_pass)

    return vlc_port, str(vlc_pass or "")


def _fetch_vlc_http(subpath, params=None, vlc_port=8080, vlc_pass="", conn=None):
    query = ""
    if params:
        filtered = {k: v for k, v in params.items() if k not in ("vlc_port", "vlc_password")}
        if filtered:
            query = "?" + urllib.parse.urlencode(filtered)

    headers = {}
    if vlc_pass:
        auth_bytes = f":{vlc_pass}".encode("utf-8")
        headers["Authorization"] = f"Basic {base64.b64encode(auth_bytes).decode('ascii')}"

    path = f"/requests/{subpath}{query}"
    own_conn = conn is None
    try:
        if own_conn:
            conn = http.client.HTTPConnection("127.0.0.1", vlc_port, timeout=3.5)
        conn.request("GET", path, headers=headers)
        resp = conn.getresponse()
        status = resp.status
        body = resp.read().decode("utf-8", errors="replace")
        if status >= 400:
            return {"error": f"VLC HTTP {status}: Check VLC web password in settings", "details": body}, status
        try:
            return json.loads(body), status
        except Exception:
            return {"raw": body}, status
    except Exception as e:
        if conn is not None:
            try:
                conn.close()
            except Exception:
                pass
        return {"error": f"Cannot reach VLC at 127.0.0.1:{vlc_port} ({e})"}, 502
    finally:
        if own_conn and conn is not None:
            try:
                conn.close()
            except Exception:
                pass


def _proxy_to_vlc(subpath, params=None, port=None, password=None):
    vlc_port, vlc_pass = _resolve_vlc_target(params=params, port=port, password=password)
    return _fetch_vlc_http(subpath, params=params, vlc_port=vlc_port, vlc_pass=vlc_pass)


_vlc_runtime_lock = threading.Lock()
_vlc_runtime_state = {}


def _vlc_media_key(data):
    if not isinstance(data, dict):
        return ("", "", 0)
    meta = data.get("information", {}).get("category", {}).get("meta", {})
    if not isinstance(meta, dict):
        meta = {}
    filename = str(meta.get("filename", "") or "")
    title = str(meta.get("title", "") or data.get("title", "") or "")
    try:
        length = int(data.get("length", 0) or 0)
    except Exception:
        length = 0
    return (filename, title, length)


def _get_vlc_runtime_entry(vlc_port):
    port_key = int(vlc_port)
    entry = _vlc_runtime_state.get(port_key)
    if entry is None:
        entry = {
            "media_key": None,
            "audio_track": None,
            "subtitle_track": None,
            "sub_text_scale": 100,
        }
        _vlc_runtime_state[port_key] = entry
    return entry


def _apply_vlc_runtime_state(vlc_port, data):
    if not isinstance(data, dict):
        return data
    media_key = _vlc_media_key(data)
    with _vlc_runtime_lock:
        entry = _get_vlc_runtime_entry(vlc_port)
        if entry["media_key"] is not None and entry["media_key"] != media_key:
            entry["audio_track"] = None
            entry["subtitle_track"] = None
        entry["media_key"] = media_key

        if "audio_track" in data and data["audio_track"] is not None:
            try:
                entry["audio_track"] = int(data["audio_track"])
            except Exception:
                pass
        elif entry["audio_track"] is not None:
            data["audio_track"] = entry["audio_track"]

        if "subtitle_track" in data and data["subtitle_track"] is not None:
            try:
                entry["subtitle_track"] = int(data["subtitle_track"])
            except Exception:
                pass
        elif entry["subtitle_track"] is not None:
            data["subtitle_track"] = entry["subtitle_track"]

        if "sub_text_scale" in data and data["sub_text_scale"] is not None:
            try:
                entry["sub_text_scale"] = max(10, min(500, int(data["sub_text_scale"])))
            except Exception:
                pass
        else:
            data["sub_text_scale"] = entry["sub_text_scale"]
    return data


def _record_vlc_command(vlc_port, req_params, data=None):
    cmd = str((req_params or {}).get("command", "") or "").strip()
    val = (req_params or {}).get("val")
    media_key = _vlc_media_key(data) if isinstance(data, dict) else None
    with _vlc_runtime_lock:
        entry = _get_vlc_runtime_entry(vlc_port)
        if media_key is not None:
            if entry["media_key"] is not None and entry["media_key"] != media_key:
                entry["audio_track"] = None
                entry["subtitle_track"] = None
            entry["media_key"] = media_key

        if cmd == "audio_track" and val is not None:
            try:
                entry["audio_track"] = int(val)
            except Exception:
                pass
        elif cmd == "subtitle_track" and val is not None:
            try:
                entry["subtitle_track"] = int(val)
            except Exception:
                pass
        elif cmd == "key" and val is not None:
            val_s = str(val).strip()
            if val_s == "subtitle-text-scale-normal":
                entry["sub_text_scale"] = 100
            elif val_s == "subtitle-text-scale-up":
                entry["sub_text_scale"] = min(500, int(entry["sub_text_scale"]) + 10)
            elif val_s == "subtitle-text-scale-down":
                entry["sub_text_scale"] = max(10, int(entry["sub_text_scale"]) - 10)


def _execute_vlc_subtitle_scale(target_percent, vlc_port, vlc_pass):
    try:
        target = max(10, min(500, int(target_percent)))
    except Exception:
        target = 100

    # Reset cleanly to 100% first so consecutive preset changes never drift
    data, code = _fetch_vlc_http(
        "status.json",
        params={"command": "key", "val": "subtitle-text-scale-normal"},
        vlc_port=vlc_port,
        vlc_pass=vlc_pass,
    )
    if code >= 400:
        return data, code

    steps = int(round((target - 100) / 10.0))
    if steps != 0:
        step_key = "subtitle-text-scale-up" if steps > 0 else "subtitle-text-scale-down"
        for _ in range(min(40, abs(steps))):
            time.sleep(0.02)
            data, code = _fetch_vlc_http(
                "status.json",
                params={"command": "key", "val": step_key},
                vlc_port=vlc_port,
                vlc_pass=vlc_pass,
            )
            if code >= 400:
                break

    with _vlc_runtime_lock:
        entry = _get_vlc_runtime_entry(vlc_port)
        entry["sub_text_scale"] = target

    if isinstance(data, dict):
        _apply_vlc_runtime_state(vlc_port, data)
    return data, code


def _vlc_stream_signature(data):
    category = data.get("information", {}).get("category", {}) if isinstance(data, dict) else {}
    if not isinstance(category, dict):
        return ()
    sig = []
    for k in sorted(category.keys()):
        if k.lower().startswith("stream"):
            v = category.get(k)
            if isinstance(v, dict):
                sig.append((
                    k,
                    v.get("Type"),
                    v.get("Language"),
                    v.get("Decoded format"),
                    v.get("selected"),
                ))
    return tuple(sig)


class VlcEventBroker:
    """Shared VLC poller per (port, password) so N SSE clients share 1 persistent socket to VLC."""

    def __init__(self):
        self._lock = threading.Lock()
        self._channels = {}

    def subscribe(self, vlc_port, vlc_pass):
        key = (int(vlc_port), str(vlc_pass or ""))
        q = queue.Queue(maxsize=25)
        with self._lock:
            ch = self._channels.get(key)
            if ch is None:
                ch = {
                    "subscribers": [],
                    "last_snapshot": None,
                    "running": True,
                    "wake_event": threading.Event(),
                }
                self._channels[key] = ch
                t = threading.Thread(target=self._poll_loop, args=(key, ch), daemon=True)
                ch["thread"] = t
                t.start()
            ch["subscribers"].append(q)
            last_snap = ch.get("last_snapshot")
        if last_snap is not None:
            try:
                q.put_nowait(last_snap)
            except Exception:
                pass
        return key, q

    def unsubscribe(self, key, q):
        with self._lock:
            ch = self._channels.get(key)
            if not ch:
                return
            if q in ch["subscribers"]:
                ch["subscribers"].remove(q)
            if not ch["subscribers"]:
                ch["running"] = False
                ch["wake_event"].set()
                self._channels.pop(key, None)

    def notify_command(self, vlc_port, vlc_pass=""):
        target_port = int(vlc_port)
        with self._lock:
            for (port, _), ch in self._channels.items():
                if port == target_port:
                    ch["wake_event"].set()

    def wake_all_subscribers(self):
        with self._lock:
            subs = [sq for ch in self._channels.values() for sq in ch["subscribers"]]
        for sq in subs:
            try:
                sq.put_nowait(None)
            except Exception:
                pass

    def _broadcast(self, ch, json_str):
        with self._lock:
            ch["last_snapshot"] = json_str
            subs = list(ch["subscribers"])
        for sq in subs:
            try:
                sq.put_nowait(json_str)
            except queue.Full:
                try:
                    sq.get_nowait()
                    sq.put_nowait(json_str)
                except Exception:
                    pass
            except Exception:
                pass

    def _poll_loop(self, key, ch):
        vlc_port, vlc_pass = key
        last_state = None
        last_title = None
        last_length = None
        last_time = -1
        last_volume = -1
        last_audio = None
        last_sub = None
        last_sub_scale = None
        last_stream_sig = None
        last_push_time = 0.0
        conn = None

        try:
            while True:
                with self._lock:
                    if not ch["running"] or not ch["subscribers"]:
                        break

                if conn is None:
                    conn = http.client.HTTPConnection("127.0.0.1", vlc_port, timeout=2.5)

                now = time.time()
                data, code = _fetch_vlc_http("status.json", vlc_port=vlc_port, vlc_pass=vlc_pass, conn=conn)
                if code == 502:
                    try:
                        conn.close()
                    except Exception:
                        pass
                    conn = None

                if code == 200 and isinstance(data, dict):
                    _apply_vlc_runtime_state(vlc_port, data)
                    curr_state = data.get("state")
                    curr_title = (
                        data.get("information", {}).get("category", {}).get("meta", {}).get("title")
                        or data.get("title")
                    )
                    curr_length = data.get("length", 0)
                    curr_time = data.get("time", 0)
                    curr_vol = data.get("volume", 0)
                    curr_audio = data.get("audio_track")
                    curr_sub = data.get("subtitle_track")
                    curr_sub_scale = data.get("sub_text_scale")
                    curr_stream_sig = _vlc_stream_signature(data)

                    elapsed = now - last_push_time if last_push_time > 0 else 0
                    expected_time = (last_time + int(elapsed)) if last_state == "playing" else last_time
                    time_jump = abs(curr_time - expected_time) >= 3 if last_time >= 0 else True

                    state_changed = curr_state != last_state
                    track_changed = curr_title != last_title or curr_length != last_length
                    vol_changed = curr_vol != last_volume
                    streams_changed = (
                        curr_audio != last_audio
                        or curr_sub != last_sub
                        or curr_sub_scale != last_sub_scale
                        or curr_stream_sig != last_stream_sig
                    )
                    first_push = last_push_time == 0.0

                    if first_push or state_changed or track_changed or vol_changed or streams_changed or time_jump:
                        last_state = curr_state
                        last_title = curr_title
                        last_length = curr_length
                        last_time = curr_time
                        last_volume = curr_vol
                        last_audio = curr_audio
                        last_sub = curr_sub
                        last_sub_scale = curr_sub_scale
                        last_stream_sig = curr_stream_sig
                        last_push_time = now
                        self._broadcast(ch, json.dumps(data))
                else:
                    if last_state != "offline":
                        last_state = "offline"
                        last_time = -1
                        last_push_time = now
                        err_msg = data.get("error", "VLC not reachable") if isinstance(data, dict) else "VLC not reachable"
                        err_dict = {
                            "state": "stopped",
                            "time": 0,
                            "length": 0,
                            "volume": 0,
                            "error": err_msg,
                        }
                        self._broadcast(ch, json.dumps(err_dict))

                ch["wake_event"].wait(timeout=0.5)
                ch["wake_event"].clear()
        finally:
            if conn is not None:
                try:
                    conn.close()
                except Exception:
                    pass


vlc_event_broker = VlcEventBroker()


# =============================================================================
# System Hardware Controller (Audio, Brightness, Media Keys, Power)
# =============================================================================

HAS_PYCAW = False
if "windows" in OS_NAME:
    try:
        from comtypes import CLSCTX_ALL
        from ctypes import POINTER, cast
        from pycaw.pycaw import AudioUtilities, IAudioEndpointVolume

        HAS_PYCAW = True
        logger.info("[Audio] Windows Core Audio (Pycaw) loaded.")
    except Exception:
        logger.info("[Audio Notice] Pycaw not detected. For native Windows volume control: pip install pycaw")


def _get_pycaw_volume():
    if not HAS_PYCAW:
        return None
    try:
        devices = AudioUtilities.GetSpeakers()
        if hasattr(devices, "EndpointVolume"):
            return devices.EndpointVolume
        if hasattr(devices, "Activate"):
            interface = devices.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None)
            return cast(interface, POINTER(IAudioEndpointVolume))
        if hasattr(devices, "_dev") and hasattr(devices._dev, "Activate"):
            interface = devices._dev.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None)
            return cast(interface, POINTER(IAudioEndpointVolume))
    except Exception as e:
        logger.warning("[Audio Error] Pycaw get endpoint failed: %s", e)
    return None


def set_windows_volume(vol_percent):
    clamped = max(0, min(100, int(vol_percent)))
    if HAS_PYCAW:
        try:
            vol = _get_pycaw_volume()
            if vol:
                vol.SetMasterVolumeLevelScalar(clamped / 100.0, None)
                return True
        except Exception as e:
            logger.warning("[Audio Error] Pycaw set volume failed: %s", e)
    if shutil.which("nircmd"):
        try:
            raw_vol = int((clamped / 100.0) * 65535)
            _run_cmd_quiet(["nircmd", "setsysvolume", str(raw_vol)])
            return True
        except Exception:
            pass
    return False


def set_windows_mute(mute_bool):
    if HAS_PYCAW:
        try:
            vol = _get_pycaw_volume()
            if vol:
                vol.SetMute(1 if mute_bool else 0, None)
                return True
        except Exception as e:
            logger.warning("[Audio Error] Pycaw mute failed: %s", e)
    if shutil.which("nircmd"):
        try:
            _run_cmd_quiet(["nircmd", "mutesysvolume", "1" if mute_bool else "0"])
            return True
        except Exception:
            pass
    return False


def get_windows_audio():
    if HAS_PYCAW:
        try:
            vol = _get_pycaw_volume()
            if vol:
                v = max(0, min(100, int(round(vol.GetMasterVolumeLevelScalar() * 100))))
                m = bool(vol.GetMute())
                return v, m
        except Exception as e:
            logger.warning("[Audio Error] Pycaw get audio failed: %s", e)
    return 50, False


def get_system_audio():
    if "windows" in OS_NAME:
        return get_windows_audio()
    if "darwin" in OS_NAME:
        try:
            out = _check_output_quiet(["osascript", "-e", "output volume of (get volume settings)"], timeout=2.0).strip()
            muted_out = _check_output_quiet(
                ["osascript", "-e", "output muted of (get volume settings)"], timeout=2.0
            ).strip()
            return max(0, min(100, int(out))), (muted_out == "true")
        except Exception:
            return 50, False
    # Linux: amixer / pactl best-effort readout
    try:
        out = _check_output_quiet(["amixer", "sget", "Master"], timeout=2.0)
        vol_match = re.search(r"\[(\d{1,3})%\]", out)
        mute_match = re.search(r"\[(on|off)\]", out)
        vol = max(0, min(100, int(vol_match.group(1)))) if vol_match else 50
        muted = (mute_match.group(1) == "off") if mute_match else False
        return vol, muted
    except Exception:
        return 50, False


def set_system_volume(vol_percent):
    clamped = max(0, min(100, int(vol_percent)))
    if "windows" in OS_NAME:
        set_windows_volume(clamped)
    elif "darwin" in OS_NAME:
        try:
            _run_cmd_quiet(["osascript", "-e", f"set volume output volume {clamped}"], timeout=2.5)
        except Exception as e:
            logger.warning("[Audio Error] macOS volume set failed: %s", e)
    else:
        for cmd in (
            ["amixer", "-D", "pulse", "sset", "Master", f"{clamped}%"],
            ["amixer", "sset", "Master", f"{clamped}%"],
            ["pactl", "set-sink-volume", "@DEFAULT_SINK@", f"{clamped}%"],
        ):
            try:
                res = _run_cmd_quiet(cmd, timeout=2.5)
                if res.returncode == 0:
                    break
            except Exception:
                continue
    return clamped


def set_system_mute(muted):
    muted_bool = bool(muted)
    if "windows" in OS_NAME:
        set_windows_mute(muted_bool)
    elif "darwin" in OS_NAME:
        try:
            _run_cmd_quiet(["osascript", "-e", f"set volume output muted {str(muted_bool).lower()}"], timeout=2.5)
        except Exception as e:
            logger.warning("[Audio Error] macOS mute set failed: %s", e)
    else:
        state_arg = "mute" if muted_bool else "unmute"
        for cmd in (
            ["amixer", "-D", "pulse", "sset", "Master", state_arg],
            ["amixer", "sset", "Master", state_arg],
            ["pactl", "set-sink-mute", "@DEFAULT_SINK@", "1" if muted_bool else "0"],
        ):
            try:
                res = _run_cmd_quiet(cmd, timeout=2.5)
                if res.returncode == 0:
                    break
            except Exception:
                continue
    return muted_bool


CURRENT_BRIGHTNESS = 80
MONITORS_CACHE = []
_BRIGHTNESS_LOCK = threading.Lock()


def get_monitors_brightness():
    global CURRENT_BRIGHTNESS, MONITORS_CACHE
    monitors = []

    try:
        import screen_brightness_control as sbc

        try:
            detailed = sbc.get_brightness(detailed=True)
            if isinstance(detailed, list) and detailed:
                for idx, m in enumerate(detailed):
                    m_name = m.get("name") or m.get("model") or f"Display {idx + 1}"
                    m_val = m.get("brightness", 80)
                    monitors.append(
                        {"id": str(idx), "name": str(m_name), "brightness": max(0, min(100, int(m_val)))}
                    )
                if monitors:
                    with _BRIGHTNESS_LOCK:
                        CURRENT_BRIGHTNESS = monitors[0]["brightness"]
                        MONITORS_CACHE = monitors
                    return {"supported": True, "brightness": monitors[0]["brightness"], "monitors": monitors}
        except Exception:
            pass

        b = sbc.get_brightness()
        if isinstance(b, list) and b:
            for idx, val in enumerate(b):
                monitors.append(
                    {"id": str(idx), "name": f"Display {idx + 1}", "brightness": max(0, min(100, int(val)))}
                )
            with _BRIGHTNESS_LOCK:
                CURRENT_BRIGHTNESS = monitors[0]["brightness"]
                MONITORS_CACHE = monitors
            return {"supported": True, "brightness": monitors[0]["brightness"], "monitors": monitors}
        if isinstance(b, (int, float)):
            clamped = max(0, min(100, int(b)))
            monitors = [{"id": "0", "name": "Primary Display", "brightness": clamped}]
            with _BRIGHTNESS_LOCK:
                CURRENT_BRIGHTNESS = clamped
                MONITORS_CACHE = monitors
            return {"supported": True, "brightness": clamped, "monitors": monitors}
    except Exception:
        pass

    if "windows" in OS_NAME:
        try:
            out = _check_output_quiet(
                [
                    "powershell",
                    "-NoProfile",
                    "-NonInteractive",
                    "-Command",
                    "Get-CimInstance -Namespace root/wmi -ClassName WmiMonitorBrightness | Select-Object -ExpandProperty CurrentBrightness",
                ],
                timeout=3.0,
            ).strip()
            lines = [ln.strip() for ln in out.splitlines() if ln.strip().isdigit()]
            if lines:
                for idx, line in enumerate(lines):
                    monitors.append(
                        {"id": str(idx), "name": f"Monitor {idx + 1}", "brightness": max(0, min(100, int(line)))}
                    )
                with _BRIGHTNESS_LOCK:
                    CURRENT_BRIGHTNESS = monitors[0]["brightness"]
                    MONITORS_CACHE = monitors
                return {"supported": True, "brightness": monitors[0]["brightness"], "monitors": monitors}
        except Exception:
            pass

    elif "darwin" in OS_NAME:
        try:
            out = _check_output_quiet(["brightness", "-l"], timeout=3.0)
            display_count = 0
            for line in out.splitlines():
                line_lower = line.lower()
                if "brightness" in line_lower and ("=" in line or ":" in line):
                    val_str = line.split("=" if "=" in line else ":")[-1].strip()
                    try:
                        val = float(val_str)
                        monitors.append(
                            {
                                "id": str(display_count),
                                "name": f"Display {display_count + 1}",
                                "brightness": max(0, min(100, int(val * 100))),
                            }
                        )
                        display_count += 1
                    except Exception:
                        pass
                elif "display" in line_lower and "brightness" in line_lower:
                    try:
                        val = float(line.split()[-1].strip())
                        monitors.append(
                            {
                                "id": str(display_count),
                                "name": f"Display {display_count + 1}",
                                "brightness": max(0, min(100, int(val * 100))),
                            }
                        )
                        display_count += 1
                    except Exception:
                        pass
            if monitors:
                with _BRIGHTNESS_LOCK:
                    CURRENT_BRIGHTNESS = monitors[0]["brightness"]
                    MONITORS_CACHE = monitors
                return {"supported": True, "brightness": monitors[0]["brightness"], "monitors": monitors}
        except Exception:
            pass

    else:
        try:
            out = _check_output_quiet(["brightnessctl", "g"], timeout=2.5).strip()
            max_b = _check_output_quiet(["brightnessctl", "m"], timeout=2.5).strip()
            if out.isdigit() and max_b.isdigit() and int(max_b) > 0:
                val = max(0, min(100, int((int(out) / int(max_b)) * 100)))
                monitors = [{"id": "0", "name": "Built-in Display", "brightness": val}]
                with _BRIGHTNESS_LOCK:
                    CURRENT_BRIGHTNESS = val
                    MONITORS_CACHE = monitors
                return {"supported": True, "brightness": val, "monitors": monitors}
        except Exception:
            pass

    return {
        "supported": False,
        "brightness": 0,
        "monitors": [],
        "error": "Display brightness is not supported by this PC's hardware or display drivers.",
    }


def get_system_brightness():
    return get_monitors_brightness().get("brightness", 0)


def set_system_brightness(percent, display_id=None):
    global CURRENT_BRIGHTNESS
    clamped = max(0, min(100, int(percent)))
    with _BRIGHTNESS_LOCK:
        CURRENT_BRIGHTNESS = clamped

    try:
        import screen_brightness_control as sbc

        if display_id is not None and str(display_id).lower() != "all":
            try:
                sbc.set_brightness(clamped, display=int(display_id))
                return True
            except Exception:
                sbc.set_brightness(clamped, display=str(display_id))
                return True
        sbc.set_brightness(clamped)
        return True
    except Exception:
        pass

    if "windows" in OS_NAME:
        try:
            _run_cmd_quiet(
                [
                    "powershell",
                    "-NoProfile",
                    "-NonInteractive",
                    "-Command",
                    f"(Get-CimInstance -Namespace root/wmi -ClassName WmiMonitorBrightnessMethods).WmiSetBrightness(1, {clamped})",
                ],
                timeout=3.0,
            )
            return True
        except Exception:
            pass
    elif "darwin" in OS_NAME:
        try:
            if display_id is not None and str(display_id).isdigit():
                _run_cmd_quiet(["brightness", "-d", str(display_id), str(clamped / 100.0)], timeout=2.5)
            else:
                _run_cmd_quiet(["brightness", str(clamped / 100.0)], timeout=2.5)
            return True
        except Exception:
            pass
    else:
        try:
            _run_cmd_quiet(["brightnessctl", "set", f"{clamped}%"], timeout=2.5)
            return True
        except Exception:
            pass

    return False


def send_system_media_key(key_code_win, mac_cmds, linux_cmds):
    if "windows" in OS_NAME:
        try:
            import ctypes

            keyeventf_extended = 0x0001
            keyeventf_keyup = 0x0002
            ctypes.windll.user32.keybd_event(key_code_win, 0, keyeventf_extended, 0)
            time.sleep(0.05)
            ctypes.windll.user32.keybd_event(key_code_win, 0, keyeventf_extended | keyeventf_keyup, 0)
            return True
        except Exception as e:
            logger.warning("[Media] Windows keybd_event error: %s", e)
            return False

    cmd_list = mac_cmds if "darwin" in OS_NAME else linux_cmds
    for cmd in cmd_list:
        try:
            res = _run_cmd_quiet(cmd, timeout=2.0)
            if res.returncode == 0:
                return True
        except Exception:
            continue
    return False


def _delayed_exec(args, delay_sec=1.5):
    clamped_delay = max(0.0, min(86400.0, float(delay_sec)))

    def worker():
        try:
            time.sleep(clamped_delay)
            _run_cmd_quiet(args, timeout=5.0)
        except Exception as e:
            logger.warning("[Power Error] Delayed command execution failed: %s", e)

    threading.Thread(target=worker, daemon=True).start()


def _dispatch_power_action(action, delay=0):
    clamped_delay = max(0, min(86400, int(delay)))

    if action == "shutdown":
        if "windows" in OS_NAME:
            if clamped_delay > 0:
                _run_cmd_quiet(["shutdown", "/s", "/t", str(clamped_delay)])
            else:
                _delayed_exec(["shutdown", "/s", "/t", "0"], 1.5)
        elif "darwin" in OS_NAME:
            _delayed_exec(["sudo", "shutdown", "-h", "now"], 1.5 if clamped_delay == 0 else clamped_delay)
        else:
            _delayed_exec(["systemctl", "poweroff"], 1.5 if clamped_delay == 0 else clamped_delay)
        ver = broadcast_system_event(
            "power_action",
            {"action": "shutdown", "delay": clamped_delay},
            source_device_id=getattr(request, "_device_id", None),
        )
        return {"result": "shutdown initiated", "delay": clamped_delay, "status": "scheduled", "state_version": ver}

    if action == "restart":
        if "windows" in OS_NAME:
            if clamped_delay > 0:
                _run_cmd_quiet(["shutdown", "/r", "/t", str(clamped_delay)])
            else:
                _delayed_exec(["shutdown", "/r", "/t", "0"], 1.5)
        elif "darwin" in OS_NAME:
            _delayed_exec(["sudo", "shutdown", "-r", "now"], 1.5 if clamped_delay == 0 else clamped_delay)
        else:
            _delayed_exec(["systemctl", "reboot"], 1.5 if clamped_delay == 0 else clamped_delay)
        ver = broadcast_system_event(
            "power_action",
            {"action": "restart", "delay": clamped_delay},
            source_device_id=getattr(request, "_device_id", None),
        )
        return {"result": "restart initiated", "delay": clamped_delay, "status": "scheduled", "state_version": ver}

    if action == "hibernate":
        if "windows" in OS_NAME:
            _delayed_exec(["shutdown", "/h"], 1.5)
        elif "darwin" in OS_NAME:
            _delayed_exec(["pmset", "sleepnow"], 1.5)
        else:
            _delayed_exec(["systemctl", "hibernate"], 1.5)
        ver = broadcast_system_event(
            "power_action",
            {"action": "hibernate"},
            source_device_id=getattr(request, "_device_id", None),
        )
        return {"result": "hibernate initiated", "status": "scheduled", "state_version": ver}

    if action == "sleep":
        if "windows" in OS_NAME:
            _delayed_exec(["rundll32.exe", "powrprof.dll,SetSuspendState", "0,1,0"], 1.5)
        elif "darwin" in OS_NAME:
            _delayed_exec(["pmset", "sleepnow"], 1.5)
        else:
            _delayed_exec(["systemctl", "suspend"], 1.5)
        ver = broadcast_system_event(
            "power_action",
            {"action": "sleep"},
            source_device_id=getattr(request, "_device_id", None),
        )
        return {"result": "sleep initiated", "status": "scheduled", "state_version": ver}

    if action == "lock":
        if "windows" in OS_NAME:
            _run_cmd_quiet(["rundll32.exe", "user32.dll,LockWorkStation"])
        elif "darwin" in OS_NAME:
            _run_cmd_quiet(["pmset", "displaysleepnow"])
        else:
            _run_cmd_quiet(["loginctl", "lock-session"])
        ver = broadcast_system_event(
            "power_action",
            {"action": "lock"},
            source_device_id=getattr(request, "_device_id", None),
        )
        return {"result": "lock initiated", "state_version": ver}

    if action == "cancel":
        if "windows" in OS_NAME:
            _run_cmd_quiet(["shutdown", "/a"])
        ver = broadcast_system_event(
            "power_action",
            {"action": "cancel"},
            source_device_id=getattr(request, "_device_id", None),
        )
        return {"result": "cancelled", "state_version": ver}

    raise ValueError(f"Unsupported power action: {action}")


# =============================================================================
# Security Helpers, Request Guards & Flask Error Handlers
# =============================================================================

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


def get_multi_header(*names, default=""):
    for name in names:
        val = request.headers.get(name)
        if val:
            return val
    return default


def is_localhost_ip(remote_ip):
    if not remote_ip:
        return False
    return remote_ip in ("127.0.0.1", "::1", "localhost") or str(remote_ip).startswith("127.")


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


@app.before_request
def guard_web_dashboard():
    if not (request.path == "/" or request.path.startswith("/api/web/")):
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
    if request.path in ("/", "/favicon.ico", "/health", "/pair") or request.path.startswith("/api/web/"):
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

    cdata = load_clients_data()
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
        body_str = request.get_data(as_text=True)
        payload = f"{ts}\n{request.method.upper()}\n{request.path}\n{body_str}"
        effective_key = token if is_valid_device_token else master_token
        if effective_key:
            expected = hmac.new(effective_key.encode("utf-8"), payload.encode("utf-8"), hashlib.sha256).hexdigest()
            if not hmac.compare_digest(sig.strip().lower(), expected.lower()):
                return jsonify({"error": "Forbidden: HMAC signature mismatch"}), 403

    first_connect = runtime_state.record_connection()
    if first_connect:
        logger.info(
            "[Auto-Discovery] Connection established with client %s (%s %s). Stopping UDP beacon.",
            request.remote_addr,
            request.method,
            request.path,
        )

    record_client_activity(device_id, device_name, request.remote_addr)
    request._device_id = device_id
    request._device_name = device_name
    request._client_role = get_device_role(device_id, provided_token=token)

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

        update_clients_data(_persist_client_seen)
    return None


# =============================================================================
# Mobile API Routes (/health, /status, /events, /pair, /clients, /audio, /display, /media, /vlc, /power)
# =============================================================================

@app.route("/health", methods=["GET"])
def health():
    return jsonify(
        {
            "status": "ok",
            "app": "Lazy Assistant",
            "state_version": runtime_state.get_state_version(),
        }
    )


@app.route("/status", methods=["GET"])
def status():
    cdata = load_clients_data()
    return jsonify(
        {
            "status": "online",
            "app": "Lazy Assistant",
            "hostname": platform.node(),
            "os": OS_NAME,
            "platform": platform.platform(),
            "authenticated": True,
            "e2ee_enabled": False,
            "only_e2ee": False,
            "use_https": runtime_state.active_use_https,
            "state_version": runtime_state.get_state_version(),
            "device_role": getattr(request, "_client_role", "admin"),
            "device_id": getattr(request, "_device_id", "default_device"),
            "active_clients": len(get_active_clients()),
            "paired_clients": len(cdata.get("devices", {})),
        }
    )


@app.route("/events", methods=["GET"])
def system_events_stream():
    client_queue = queue.Queue(maxsize=50)
    with _subscribers_lock:
        _system_event_subscribers.append(client_queue)

    client_role = getattr(request, "_client_role", "guest")
    sse_dev_id = getattr(request, "_device_id", "default_device")
    sse_dev_name = getattr(request, "_device_name", request.remote_addr or "Unknown")
    sse_ip = request.remote_addr
    connect_gen = runtime_state.get_device_generation(sse_dev_id)

    def event_stream():
        runtime_state.increment_sse_client(sse_dev_id, sse_dev_name, sse_ip)
        try:
            init_vol, init_mute = get_system_audio()
            b_info = get_monitors_brightness()
            snapshot = {
                "version": runtime_state.get_state_version(),
                "event": "initial_state",
                "data": {
                    "volume": init_vol,
                    "muted": init_mute,
                    "brightness": b_info.get("brightness", 80),
                    "brightness_supported": b_info.get("supported", False),
                    "monitors": b_info.get("monitors", []),
                    "active_clients": len(get_active_clients()),
                    "role": client_role,
                },
                "timestamp": time.time(),
            }
            yield f"data: {json.dumps(snapshot)}\n\n"

            while True:
                if runtime_state.get_device_generation(sse_dev_id) != connect_gen:
                    while True:
                        try:
                            pending_msg = client_queue.get_nowait()
                            yield f"data: {pending_msg}\n\n"
                        except queue.Empty:
                            break
                    break
                try:
                    raw_msg = client_queue.get(timeout=15.0)
                    yield f"data: {raw_msg}\n\n"
                    if runtime_state.get_device_generation(sse_dev_id) != connect_gen:
                        break
                except queue.Empty:
                    if runtime_state.get_device_generation(sse_dev_id) != connect_gen:
                        break
                    yield ": keep-alive\n\n"
        finally:
            runtime_state.decrement_sse_client(sse_dev_id)
            with _subscribers_lock:
                if client_queue in _system_event_subscribers:
                    _system_event_subscribers.remove(client_queue)

    return Response(
        stream_with_context(event_stream()),
        mimetype="text/event-stream",
        headers={
            "Cache-Control": "no-cache",
            "X-Accel-Buffering": "no",
            "Connection": "keep-alive",
        },
    )


@app.route("/pair", methods=["POST"])
def pair_device():
    data = request.get_json(silent=True) or {}
    if not isinstance(data, dict):
        data = {}

    req_pin = str(data.get("pin", "")).strip()
    dev_id = str(data.get("device_id", "")).strip() or getattr(request, "_device_id", "client")
    dev_name = str(data.get("device_name", "")).strip() or getattr(
        request, "_device_name", request.remote_addr or "Mobile Device"
    )
    req_role = str(data.get("role", "")).strip().lower()
    req_sig = str(data.get("sig", "")).strip()
    try:
        req_ts = int(data.get("ts", 0))
    except (ValueError, TypeError):
        req_ts = 0

    with runtime_state._lock:
        server_port = runtime_state.port
        admin_pin = runtime_state.admin_pin

    req_host = str(data.get("host", "")).strip()
    try:
        req_port = int(data.get("port", server_port))
    except (ValueError, TypeError):
        req_port = server_port

    cdata = load_clients_data()
    devices = cdata.get("devices", {})

    is_valid_admin_sig = verify_qr_signature("admin", req_ts, req_sig, req_host, req_port)
    is_valid_guest_sig = verify_qr_signature("guest", req_ts, req_sig, req_host, req_port)

    if req_role == "admin" and is_valid_guest_sig and not is_valid_admin_sig:
        return (
            jsonify(
                {
                    "error": "Forbidden: Unauthorized admin escalation attempt. Valid 4-digit Admin PIN or verified Admin QR signature required."
                }
            ),
            403,
        )

    is_admin = False
    if req_pin and admin_pin and hmac.compare_digest(req_pin, admin_pin):
        is_admin = True
    elif is_valid_admin_sig:
        is_admin = True
    elif req_role == "admin":
        return (
            jsonify(
                {
                    "error": "Forbidden: Unauthorized admin escalation attempt. Valid 4-digit Admin PIN or verified Admin QR signature required."
                }
            ),
            403,
        )
    elif is_valid_guest_sig or req_role == "guest" or req_pin in ("0000", "guest", ""):
        is_admin = False
    else:
        return jsonify({"error": "Invalid pairing PIN. Please enter the 4-digit PIN shown on the PC server."}), 401

    role = "admin" if is_admin else "guest"
    dev_token = secrets.token_hex(16)
    now = time.time()
    remote_ip = request.remote_addr

    def _pair_mutator(live_cdata):
        live_devices = live_cdata.setdefault("devices", {})
        live_revoked = live_cdata.setdefault("revoked_devices", {})
        live_revoked.pop(dev_id, None)
        live_devices[dev_id] = {
            "device_id": dev_id,
            "name": dev_name,
            "role": role,
            "token": dev_token,
            "paired_at": now,
            "last_seen": now,
            "last_ip": remote_ip,
        }

    update_clients_data(_pair_mutator)
    record_client_activity(dev_id, dev_name, request.remote_addr)

    broadcast_system_event(
        "client_paired",
        {"device_id": dev_id, "name": dev_name, "role": role, "active_clients": len(get_active_clients())},
        source_device_id=dev_id,
    )

    logger.info("[Pairing] Paired device '%s' (%s...) as [%s].", dev_name, dev_id[:8], role.upper())
    return jsonify(
        {
            "status": "paired",
            "device_id": dev_id,
            "device_name": dev_name,
            "role": role,
            "token": dev_token,
            "state_version": runtime_state.get_state_version(),
            "use_https": runtime_state.active_use_https,
            "e2ee_enabled": False,
        }
    )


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
        logger.info("[Pairing] Revoked access for device '%s' (%s).", device_name, found_key)
        return found_key
    return None


@app.route("/clients", methods=["GET"])
def list_clients():
    cdata = load_clients_data()
    client_role = getattr(request, "_client_role", "guest")
    with runtime_state._lock:
        admin_pin = runtime_state.admin_pin
    return jsonify(
        {
            "clients": _serialize_clients(cdata.get("devices", {})),
            "active_count": len(get_active_clients()),
            "state_version": runtime_state.get_state_version(),
            "your_role": client_role,
            "admin_pin": admin_pin if client_role == "admin" else None,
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


@app.route("/audio/status", methods=["GET"])
def audio_status():
    vol, muted = get_system_audio()
    return jsonify({"volume": vol, "muted": muted, "state_version": runtime_state.get_state_version()})


@app.route("/audio/volume", methods=["POST"])
def set_volume():
    data = request.get_json(silent=True) or {}
    vol = set_system_volume(int(data.get("volume", 50)))
    ver = broadcast_system_event(
        "volume_change",
        {"volume": vol, "muted": False},
        source_device_id=getattr(request, "_device_id", None),
    )
    return jsonify({"volume": vol, "muted": False, "state_version": ver})


@app.route("/audio/mute", methods=["POST"])
def set_mute():
    data = request.get_json(silent=True) or {}
    muted = set_system_mute(bool(data.get("muted", False)))
    ver = broadcast_system_event(
        "mute_change",
        {"muted": muted},
        source_device_id=getattr(request, "_device_id", None),
    )
    return jsonify({"muted": muted, "state_version": ver})


@app.route("/display/brightness", methods=["GET"])
def get_brightness_route():
    result = get_monitors_brightness()
    result["state_version"] = runtime_state.get_state_version()
    return jsonify(result)


@app.route("/display/brightness", methods=["POST"])
def set_brightness_route():
    data = request.get_json(silent=True) or {}
    b = max(0, min(100, int(data.get("brightness", 80))))
    display_id = data.get("display")
    set_system_brightness(b, display_id=display_id)
    result = get_monitors_brightness()
    ver = broadcast_system_event(
        "brightness_change",
        result,
        source_device_id=getattr(request, "_device_id", None),
    )
    result["state_version"] = ver
    return jsonify(result)


@app.route("/media/play_pause", methods=["POST"])
def media_play_pause():
    send_system_media_key(
        0xB3,
        [["osascript", "-e", 'tell application "System Events" to key code 16']],
        [["playerctl", "play-pause"], ["xdotool", "key", "XF86AudioPlay"]],
    )
    ver = broadcast_system_event(
        "media_action", {"action": "play_pause"}, source_device_id=getattr(request, "_device_id", None)
    )
    return jsonify({"action": "play_pause", "status": "ok", "state_version": ver})


@app.route("/media/next", methods=["POST"])
def media_next():
    send_system_media_key(
        0xB0,
        [
            ["osascript", "-e", 'tell application "Spotify" to next track'],
            ["osascript", "-e", 'tell application "Music" to next track'],
        ],
        [["playerctl", "next"], ["xdotool", "key", "XF86AudioNext"]],
    )
    ver = broadcast_system_event(
        "media_action", {"action": "next"}, source_device_id=getattr(request, "_device_id", None)
    )
    return jsonify({"action": "next", "status": "ok", "state_version": ver})


@app.route("/media/previous", methods=["POST"])
def media_previous():
    send_system_media_key(
        0xB1,
        [
            ["osascript", "-e", 'tell application "Spotify" to previous track'],
            ["osascript", "-e", 'tell application "Music" to previous track'],
        ],
        [["playerctl", "previous"], ["xdotool", "key", "XF86AudioPrev"]],
    )
    ver = broadcast_system_event(
        "media_action", {"action": "previous"}, source_device_id=getattr(request, "_device_id", None)
    )
    return jsonify({"action": "previous", "status": "ok", "state_version": ver})


@app.route("/media/stop", methods=["POST"])
def media_stop():
    send_system_media_key(
        0xB2,
        [["osascript", "-e", 'tell application "Spotify" to pause']],
        [["playerctl", "stop"], ["xdotool", "key", "XF86AudioStop"]],
    )
    ver = broadcast_system_event(
        "media_action", {"action": "stop"}, source_device_id=getattr(request, "_device_id", None)
    )
    return jsonify({"action": "stop", "status": "ok", "state_version": ver})


@app.route("/vlc/status", methods=["GET"])
def vlc_proxy_status():
    req_params = dict(request.args)
    vlc_port, vlc_pass = _resolve_vlc_target(params=req_params)
    data, code = _fetch_vlc_http("status.json", params=req_params, vlc_port=vlc_port, vlc_pass=vlc_pass)
    if code == 200 and isinstance(data, dict):
        _apply_vlc_runtime_state(vlc_port, data)
    return jsonify(data), code


@app.route("/vlc/command", methods=["GET", "POST"])
def vlc_proxy_command():
    req_params = dict(request.args)
    if request.is_json:
        body = request.get_json(silent=True) or {}
        if isinstance(body, dict):
            req_params.update(body)
    vlc_port, vlc_pass = _resolve_vlc_target(params=req_params)
    cmd = str(req_params.get("command", "") or "").strip()
    if cmd == "subtitle_scale":
        data, code = _execute_vlc_subtitle_scale(req_params.get("val", 100), vlc_port, vlc_pass)
        if code < 400:
            vlc_event_broker.notify_command(vlc_port, vlc_pass)
        return jsonify(data), code

    data, code = _fetch_vlc_http("status.json", params=req_params, vlc_port=vlc_port, vlc_pass=vlc_pass)
    if code == 200 and isinstance(data, dict):
        _record_vlc_command(vlc_port, req_params, data=data)
        _apply_vlc_runtime_state(vlc_port, data)
        vlc_event_broker.notify_command(vlc_port, vlc_pass)
    return jsonify(data), code


@app.route("/vlc/playlist", methods=["GET"])
def vlc_proxy_playlist():
    data, code = _proxy_to_vlc("playlist.json", params=dict(request.args))
    return jsonify(data), code


@app.route("/vlc/events", methods=["GET"])
def vlc_proxy_events():
    vlc_port, vlc_pass = _resolve_vlc_target(params=dict(request.args))
    key, client_queue = vlc_event_broker.subscribe(vlc_port, vlc_pass)
    sse_dev_id = getattr(request, "_device_id", "default_device")
    sse_dev_name = getattr(request, "_device_name", request.remote_addr or "Unknown")
    sse_ip = request.remote_addr
    connect_gen = runtime_state.get_device_generation(sse_dev_id)

    def event_stream():
        runtime_state.increment_sse_client(sse_dev_id, sse_dev_name, sse_ip)
        try:
            while True:
                if runtime_state.get_device_generation(sse_dev_id) != connect_gen:
                    break
                try:
                    payload_str = client_queue.get(timeout=15.0)
                    if runtime_state.get_device_generation(sse_dev_id) != connect_gen:
                        break
                    if payload_str is None:
                        continue
                    yield f"data: {payload_str}\n\n"
                except queue.Empty:
                    if runtime_state.get_device_generation(sse_dev_id) != connect_gen:
                        break
                    yield ": keep-alive\n\n"
        finally:
            runtime_state.decrement_sse_client(sse_dev_id)
            vlc_event_broker.unsubscribe(key, client_queue)

    return Response(
        stream_with_context(event_stream()),
        mimetype="text/event-stream",
        headers={
            "Cache-Control": "no-cache",
            "Connection": "keep-alive",
            "X-Accel-Buffering": "no",
        },
    )


@app.route("/power/shutdown", methods=["POST"])
@require_admin("Destructive power actions (Shutdown)")
def shutdown():
    data = request.get_json(silent=True) or {}
    delay = int(data.get("delay", 0))
    return jsonify(_dispatch_power_action("shutdown", delay=delay))


@app.route("/power/restart", methods=["POST"])
@require_admin("Destructive power actions (Restart)")
def restart():
    data = request.get_json(silent=True) or {}
    delay = int(data.get("delay", 0))
    return jsonify(_dispatch_power_action("restart", delay=delay))


@app.route("/power/hibernate", methods=["POST"])
@require_admin("Destructive power actions (Hibernate)")
def hibernate():
    return jsonify(_dispatch_power_action("hibernate"))


@app.route("/power/sleep", methods=["POST"])
@require_admin("Power actions (Sleep)")
def sleep():
    return jsonify(_dispatch_power_action("sleep"))


@app.route("/power/lock", methods=["POST"])
@require_admin("Power actions (Lock)")
def lock():
    return jsonify(_dispatch_power_action("lock"))


@app.route("/power/cancel", methods=["POST"])
@require_admin("Power actions (Cancel)")
def cancel_shutdown():
    return jsonify(_dispatch_power_action("cancel"))


# =============================================================================
# Embedded Web Management Dashboard & Localhost Administration APIs
# =============================================================================

DASHBOARD_HTML_TEMPLATE = r"""<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="color-scheme" content="dark">
<title>Lazy Assistant - PC Companion Dashboard</title>
<link rel="icon" type="image/svg+xml" href="/favicon.ico">
<style>
:root {
  --bg: #060b14;
  --bg-glow: radial-gradient(900px 420px at 15% -5%, rgba(6, 182, 212, 0.14), transparent 65%),
             radial-gradient(750px 380px at 88% 0%, rgba(59, 130, 246, 0.12), transparent 60%);
  --card: rgba(15, 23, 42, 0.86);
  --card-solid: #0f172a;
  --card-elevated: #172238;
  --input-bg: #0b1322;
  --border: rgba(148, 163, 184, 0.16);
  --border-strong: rgba(148, 163, 184, 0.28);
  --border-focus: #22d3ee;
  --text-main: #f1f5f9;
  --text-sub: #94a3b8;
  --text-muted: #64748b;
  --primary: #06b6d4;
  --primary-bright: #22d3ee;
  --primary-hover: #0891b2;
  --emerald: #10b981;
  --emerald-soft: rgba(16, 185, 129, 0.14);
  --amber: #f59e0b;
  --amber-soft: rgba(245, 158, 11, 0.14);
  --rose: #ef4444;
  --rose-soft: rgba(239, 68, 68, 0.14);
  --radius-lg: 18px;
  --radius-md: 12px;
  --radius-sm: 9px;
  --shadow-card: 0 18px 40px -18px rgba(0, 0, 0, 0.72), inset 0 1px 0 rgba(255, 255, 255, 0.04);
}
* { box-sizing: border-box; margin: 0; padding: 0; }
body {
  min-height: 100vh;
  background-color: var(--bg);
  background-image: var(--bg-glow);
  background-attachment: fixed;
  color: var(--text-main);
  font-family: 'Inter', -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Helvetica, Arial, sans-serif;
  -webkit-font-smoothing: antialiased;
  line-height: 1.5;
  padding: 28px 22px 48px;
}
.container { max-width: 1180px; margin: 0 auto; }

/* Header */
header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px 20px;
  background: rgba(15, 23, 42, 0.78);
  backdrop-filter: blur(14px);
  -webkit-backdrop-filter: blur(14px);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  margin-bottom: 20px;
  flex-wrap: wrap;
  gap: 16px;
  box-shadow: var(--shadow-card);
}
.header-left { display: flex; align-items: center; gap: 14px; }
.logo-icon {
  width: 44px; height: 44px; border-radius: 13px;
  background: linear-gradient(135deg, #06b6d4 0%, #3b82f6 100%);
  display: flex; align-items: center; justify-content: center;
  color: #fff;
  box-shadow: 0 8px 20px -4px rgba(6, 182, 212, 0.45);
  flex-shrink: 0;
}
h1 {
  font-size: 18px;
  font-weight: 700;
  letter-spacing: -0.02em;
  color: #fff;
  margin: 0;
}
.subtitle {
  font-size: 12.5px;
  color: var(--text-sub);
  margin-top: 2px;
  font-variant-numeric: tabular-nums;
}
.header-badges { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.pill {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 6px 12px;
  border-radius: 9999px;
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
}
.status-pill {
  background: var(--emerald-soft);
  border: 1px solid rgba(16, 185, 129, 0.34);
  color: #34d399;
}
.status-dot {
  width: 8px; height: 8px; border-radius: 50%;
  background: #34d399;
  box-shadow: 0 0 0 0 rgba(52, 211, 153, 0.65);
  animation: pulseDot 2.2s infinite;
}
@keyframes pulseDot {
  0% { box-shadow: 0 0 0 0 rgba(52, 211, 153, 0.65); }
  70% { box-shadow: 0 0 0 7px rgba(52, 211, 153, 0); }
  100% { box-shadow: 0 0 0 0 rgba(52, 211, 153, 0); }
}
.localhost-badge {
  background: rgba(6, 182, 212, 0.11);
  border: 1px solid rgba(34, 211, 238, 0.28);
  color: var(--primary-bright);
}

/* Telemetry Summary Strip */
.stats-strip {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 14px;
  margin-bottom: 20px;
}
@media (max-width: 920px) { .stats-strip { grid-template-columns: repeat(2, 1fr); } }
@media (max-width: 520px) { .stats-strip { grid-template-columns: 1fr; } }
.stat-tile {
  background: var(--card);
  border: 1px solid var(--border);
  border-radius: 14px;
  padding: 14px 16px;
  display: flex;
  align-items: center;
  gap: 12px;
  box-shadow: var(--shadow-card);
}
.stat-icon {
  width: 36px; height: 36px; border-radius: 10px;
  background: rgba(34, 211, 238, 0.1);
  border: 1px solid rgba(34, 211, 238, 0.2);
  color: var(--primary-bright);
  display: flex; align-items: center; justify-content: center;
  flex-shrink: 0;
}
.stat-icon.emerald { background: var(--emerald-soft); border-color: rgba(16,185,129,0.28); color: #34d399; }
.stat-icon.amber { background: var(--amber-soft); border-color: rgba(245,158,11,0.28); color: #fbbf24; }
.stat-icon.blue { background: rgba(59,130,246,0.14); border-color: rgba(59,130,246,0.28); color: #60a5fa; }
.stat-label { font-size: 11px; text-transform: uppercase; letter-spacing: 0.06em; color: var(--text-muted); font-weight: 600; }
.stat-value {
  font-size: 14.5px; font-weight: 700; color: #fff;
  margin-top: 1px; font-variant-numeric: tabular-nums;
  white-space: nowrap; overflow: hidden; text-overflow: ellipsis;
}

/* Alert Banners */
.banner {
  border-radius: 14px;
  padding: 14px 18px;
  margin-bottom: 18px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  font-size: 13.5px;
  flex-wrap: wrap;
}
.banner-content { display: flex; align-items: center; gap: 10px; }
.banner-amber { background: var(--amber-soft); border: 1px solid rgba(245, 158, 11, 0.36); color: #fde68a; }
.banner-rose { background: var(--rose-soft); border: 1px solid rgba(239, 68, 68, 0.38); color: #fecaca; }
.banner-actions { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; }

/* Main Grid */
.grid { display: grid; grid-template-columns: 1fr 1.08fr; gap: 20px; align-items: start; }
.col-stack { display: flex; flex-direction: column; gap: 20px; min-width: 0; }
@media (max-width: 920px) { .grid { grid-template-columns: 1fr; } }

.card {
  background: var(--card);
  backdrop-filter: blur(12px);
  -webkit-backdrop-filter: blur(12px);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  padding: 22px;
  box-shadow: var(--shadow-card);
  transition: border-color 0.2s ease;
  min-width: 0;
}
.card:hover { border-color: var(--border-strong); }

.card-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 18px;
  padding-bottom: 14px;
  border-bottom: 1px solid rgba(148, 163, 184, 0.1);
}
.card-title-row { display: flex; align-items: center; gap: 10px; }
.card-icon {
  width: 32px; height: 32px; border-radius: 9px;
  background: rgba(148, 163, 184, 0.1);
  border: 1px solid rgba(148, 163, 184, 0.16);
  color: var(--primary-bright);
  display: flex; align-items: center; justify-content: center;
  flex-shrink: 0;
}
.card-title { font-size: 15.5px; font-weight: 700; color: #fff; letter-spacing: -0.01em; }
.card-subtitle { font-size: 12.5px; color: var(--text-sub); margin-top: 2px; }

/* QR Section */
.qr-tab-bar {
  display: grid;
  grid-template-columns: 1fr 1fr;
  background: var(--input-bg);
  border: 1px solid var(--border);
  border-radius: 11px;
  padding: 4px;
  gap: 4px;
  margin-bottom: 16px;
}
.qr-tab {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  padding: 9px 12px;
  border-radius: 8px;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  border: none;
  background: transparent;
  color: var(--text-sub);
  transition: all 0.18s ease;
  white-space: nowrap;
}
.qr-tab:hover { color: #fff; }
.qr-tab.active {
  background: linear-gradient(135deg, #06b6d4 0%, #22d3ee 100%);
  color: #04101d;
  box-shadow: 0 4px 14px rgba(6, 182, 212, 0.35);
}

.qr-stage {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 18px;
  border-radius: 18px;
  background: radial-gradient(circle at center, rgba(6, 182, 212, 0.09), rgba(11, 19, 34, 0.65));
  border: 1px dashed rgba(34, 211, 238, 0.25);
  margin-bottom: 14px;
}
.qr-container {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  background: #ffffff;
  padding: 16px;
  border-radius: 16px;
  max-width: 100%;
  box-shadow: 0 20px 40px -12px rgba(0, 0, 0, 0.7), 0 0 0 1px rgba(255, 255, 255, 0.15);
}
#qrcode {
  width: 340px;
  max-width: 100%;
  aspect-ratio: 1 / 1;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #ffffff;
}
#qrcode svg {
  width: 100%;
  height: 100%;
  display: block;
}
.info-chips { display: flex; flex-wrap: wrap; gap: 8px; justify-content: center; }
.chip {
  background: var(--input-bg);
  border: 1px solid var(--border);
  padding: 5px 10px;
  border-radius: 8px;
  font-size: 12px;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  color: var(--text-sub);
}
.chip strong { color: #f8fafc; font-weight: 600; }
.helper-note {
  text-align: center;
  margin-top: 12px;
  font-size: 12.5px;
  color: var(--text-sub);
}

/* Forms & Inputs */
.form-group { margin-bottom: 16px; }
.form-group:last-of-type { margin-bottom: 12px; }
label {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 11.5px;
  font-weight: 700;
  color: var(--text-sub);
  text-transform: uppercase;
  letter-spacing: 0.06em;
  margin-bottom: 7px;
}
.label-hint { font-weight: 500; text-transform: none; letter-spacing: 0; color: var(--text-muted); font-size: 11.5px; }

select, input[type="text"], input[type="password"], input[type="number"] {
  width: 100%;
  min-width: 0;
  flex: 1;
  background: var(--input-bg);
  border: 1px solid var(--border);
  border-radius: var(--radius-sm);
  padding: 10px 13px;
  color: #f8fafc;
  font-size: 13.5px;
  outline: none;
  transition: border-color 0.18s ease, box-shadow 0.18s ease;
}
input[type="password"], input[type="text"].mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  letter-spacing: 0.03em;
}
select:focus, input:focus {
  border-color: var(--border-focus);
  box-shadow: 0 0 0 3px rgba(34, 211, 238, 0.14);
}
.input-with-button {
  display: flex;
  gap: 8px;
  align-items: stretch;
  flex-wrap: nowrap;
}
@media (max-width: 560px) {
  .input-with-button { flex-wrap: wrap; }
  .input-with-button input, .input-with-button select { flex: 1 1 100%; }
}

/* Buttons */
.btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 9px 14px;
  border-radius: var(--radius-sm);
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
  border: 1px solid transparent;
  transition: all 0.15s ease;
  white-space: nowrap;
  flex-shrink: 0;
  text-decoration: none;
}
.btn:active { transform: translateY(1px); }
.btn:disabled { opacity: 0.6; cursor: not-allowed; }
.btn-primary {
  background: linear-gradient(135deg, #06b6d4 0%, #22d3ee 100%);
  color: #04101d;
  box-shadow: 0 4px 14px -2px rgba(6, 182, 212, 0.38);
}
.btn-primary:hover { filter: brightness(1.07); }
.btn-secondary {
  background: var(--card-elevated);
  color: var(--text-main);
  border-color: var(--border);
}
.btn-secondary:hover { background: #21304d; border-color: var(--border-strong); }
.btn-danger {
  background: var(--rose-soft);
  color: #fda4af;
  border-color: rgba(239, 68, 68, 0.34);
}
.btn-danger:hover { background: rgba(239, 68, 68, 0.24); color: #fff; }
.btn-sm { padding: 7px 11px; font-size: 12px; }

/* VLC Callout */
.vlc-spotlight {
  background: linear-gradient(135deg, rgba(6, 182, 212, 0.12), rgba(59, 130, 246, 0.08));
  border: 1px solid rgba(34, 211, 238, 0.26);
  border-radius: var(--radius-md);
  padding: 14px;
  margin-bottom: 16px;
}
.vlc-spotlight-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.vlc-grid {
  display: grid;
  grid-template-columns: 110px 1fr;
  gap: 10px;
  margin-bottom: 12px;
}
@media (max-width: 560px) { .vlc-grid { grid-template-columns: 1fr; } }

details.manual-guide {
  font-size: 12.5px;
  color: var(--text-sub);
  border-top: 1px solid rgba(148, 163, 184, 0.12);
  padding-top: 12px;
  margin-top: 8px;
}
details.manual-guide summary {
  cursor: pointer;
  color: var(--primary-bright);
  font-weight: 600;
  list-style: none;
  display: flex;
  align-items: center;
  gap: 6px;
}
details.manual-guide summary::-webkit-details-marker { display: none; }
details.manual-guide ol { margin-left: 18px; margin-top: 8px; line-height: 1.7; }

.live-indicator {
  font-size: 12px;
  color: var(--text-sub);
  display: flex;
  align-items: center;
  gap: 8px;
}
.live-indicator-dot {
  width: 7px; height: 7px; border-radius: 50%;
  background: var(--emerald);
  box-shadow: 0 0 8px var(--emerald);
  flex-shrink: 0;
}

/* Table */
.table-wrap {
  overflow-x: auto;
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: rgba(11, 19, 34, 0.55);
}
table { width: 100%; border-collapse: collapse; font-size: 13px; }
th {
  text-align: left;
  padding: 11px 14px;
  color: var(--text-muted);
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.06em;
  text-transform: uppercase;
  border-bottom: 1px solid var(--border);
  background: rgba(23, 34, 56, 0.65);
}
td { padding: 12px 14px; border-bottom: 1px solid rgba(148, 163, 184, 0.08); color: var(--text-main); }
tr:last-child td { border-bottom: none; }
tbody tr:hover td { background: rgba(30, 41, 59, 0.35); }
.badge {
  display: inline-flex; align-items: center;
  padding: 3px 9px; border-radius: 9999px;
  font-size: 11px; font-weight: 700; text-transform: uppercase; letter-spacing: 0.04em;
}
.badge-admin { background: rgba(6, 182, 212, 0.16); color: #38bdf8; border: 1px solid rgba(6, 182, 212, 0.35); }
.badge-guest { background: rgba(148, 163, 184, 0.14); color: #cbd5e1; border: 1px solid rgba(148, 163, 184, 0.28); }
.text-success { color: #34d399; font-weight: 600; }
.text-muted { color: var(--text-muted); }

/* Toast Stack */
.toast-container {
  position: fixed;
  right: 20px;
  bottom: 20px;
  z-index: 9999;
  display: flex;
  flex-direction: column;
  gap: 8px;
  pointer-events: none;
}
.toast {
  pointer-events: auto;
  display: flex;
  align-items: center;
  gap: 9px;
  min-width: 240px;
  max-width: 360px;
  padding: 11px 15px;
  border-radius: 12px;
  background: rgba(15, 23, 42, 0.96);
  border: 1px solid rgba(34, 211, 238, 0.35);
  color: #f8fafc;
  font-size: 13px;
  font-weight: 500;
  box-shadow: 0 18px 36px rgba(0, 0, 0, 0.6);
  animation: toastIn 0.2s ease-out;
}
.toast.toast-error { border-color: rgba(239, 68, 68, 0.5); color: #fecaca; }
@keyframes toastIn {
  from { opacity: 0; transform: translateY(8px) scale(0.98); }
  to { opacity: 1; transform: translateY(0) scale(1); }
}
</style>
</head>
<body>
<div class="container">
  <header>
    <div class="header-left">
      <div class="logo-icon" aria-hidden="true">
        <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"><polygon points="13 2 3 14 12 14 11 22 21 10 12 10 13 2"/></svg>
      </div>
      <div>
        <h1>Lazy Assistant Companion</h1>
        <div class="subtitle" id="headerSubtitle">Initializing companion runtime...</div>
      </div>
    </div>
    <div class="header-badges">
      <div class="pill status-pill"><span class="status-dot"></span> Active &amp; Listening</div>
      <div class="pill localhost-badge">
        <svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="11" width="18" height="11" rx="2"/><path d="M7 11V7a5 5 0 0 1 10 0v4"/></svg>
        Localhost Admin
      </div>
      <button class="btn btn-danger btn-sm" onclick="shutdownServer()">
        <svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M18.36 6.64a9 9 0 1 1-12.73 0"/><line x1="12" y1="2" x2="12" y2="12"/></svg>
        Shut Down
      </button>
    </div>
  </header>

  <div class="stats-strip">
    <div class="stat-tile">
      <div class="stat-icon" aria-hidden="true">
        <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M5 12.55a11 11 0 0 1 14.08 0"/><path d="M1.42 9a16 16 0 0 1 21.16 0"/><path d="M8.53 16.11a6 6 0 0 1 6.95 0"/><line x1="12" y1="20" x2="12.01" y2="20"/></svg>
      </div>
      <div style="min-width:0;">
        <div class="stat-label">Host Endpoint</div>
        <div class="stat-value" id="metricEndpoint">-</div>
      </div>
    </div>
    <div class="stat-tile">
      <div class="stat-icon emerald" aria-hidden="true">
        <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z"/></svg>
      </div>
      <div style="min-width:0;">
        <div class="stat-label">Transport &amp; Auth</div>
        <div class="stat-value">TLS 1.2+ &bull; HMAC</div>
      </div>
    </div>
    <div class="stat-tile">
      <div class="stat-icon amber" aria-hidden="true">
        <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polygon points="5 3 19 12 5 21 5 3"/></svg>
      </div>
      <div style="min-width:0;">
        <div class="stat-label">VLC Bridge</div>
        <div class="stat-value" id="metricVlc">Checking...</div>
      </div>
    </div>
    <div class="stat-tile">
      <div class="stat-icon blue" aria-hidden="true">
        <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="5" y="2" width="14" height="20" rx="2"/><line x1="12" y1="18" x2="12.01" y2="18"/></svg>
      </div>
      <div style="min-width:0;">
        <div class="stat-label">Connected Clients</div>
        <div class="stat-value"><span id="activeDeviceCount">0</span> active</div>
      </div>
    </div>
  </div>

  <div id="ipAlertBanner" class="banner banner-amber" style="display:none;">
    <div class="banner-content">
      <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M10.29 3.86L1.82 18a2 2 0 0 0 1.71 3h16.94a2 2 0 0 0 1.71-3L13.71 3.86a2 2 0 0 0-3.42 0z"/><line x1="12" y1="9" x2="12" y2="13"/><line x1="12" y1="17" x2="12.01" y2="17"/></svg>
      <div>
        <strong>Network IP Shift Detected:</strong>
        <span id="ipAlertText">Your host IP address changed. The pairing QR code and configuration have automatically updated.</span>
      </div>
    </div>
    <div class="banner-actions">
      <button class="btn btn-secondary btn-sm" onclick="dismissIpAlert()">Dismiss</button>
    </div>
  </div>

  <div id="vlcAlertBanner" class="banner banner-rose" style="display:none;">
    <div class="banner-content">
      <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="10"/><line x1="12" y1="8" x2="12" y2="12"/><line x1="12" y1="16" x2="12.01" y2="16"/></svg>
      <div>
        <strong>VLC Media Player Not Detected:</strong>
        <span>VLC is required for remote media playback control. Install VLC or skip setup.</span>
      </div>
    </div>
    <div class="banner-actions">
      <a href="https://www.videolan.org/vlc/" target="_blank" rel="noopener noreferrer" class="btn btn-primary btn-sm">Download VLC</a>
      <button class="btn btn-secondary btn-sm" onclick="skipVlcSetup()">Skip VLC Setup</button>
      <button class="btn btn-danger btn-sm" onclick="shutdownServer()">Shut Down</button>
    </div>
  </div>

  <div class="grid">
    <div class="col-stack">
      <div class="card">
        <div class="card-header">
          <div class="card-title-row">
            <div class="card-icon" aria-hidden="true">
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="3" width="7" height="7"/><rect x="14" y="3" width="7" height="7"/><rect x="3" y="14" width="7" height="7"/><path d="M14 14h3v3h-3z"/><path d="M17 17h4v4h-4z"/></svg>
            </div>
            <div>
              <div class="card-title">Scan &amp; Go Pairing QR</div>
              <div class="card-subtitle">Auto-configures Host IP, Port, HTTPS, Tokens &amp; Role</div>
            </div>
          </div>
          <button class="btn btn-secondary btn-sm" onclick="refreshQrCode()" title="Generate a fresh QR signature now">
            <svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><polyline points="23 4 23 10 17 10"/><path d="M20.49 15a9 9 0 1 1-2.12-9.36L23 10"/></svg>
            Refresh QR
          </button>
        </div>

        <div class="qr-tab-bar">
          <button class="qr-tab active" id="tabAdmin" onclick="setQrRole('admin')">
            <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z"/></svg>
            Admin (Full Access)
          </button>
          <button class="qr-tab" id="tabGuest" onclick="setQrRole('guest')">
            <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M23 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/></svg>
            Guest (Media Only)
          </button>
        </div>

        <div class="qr-stage">
          <div class="qr-container">
            <div id="qrcode"></div>
          </div>
        </div>

        <div class="info-chips">
          <div class="chip">Host: <strong id="chipHost">-</strong></div>
          <div class="chip">Port: <strong id="chipPort">-</strong></div>
          <div class="chip">Transport: <strong>HTTPS</strong></div>
          <div class="chip">Auth: <strong>HMAC-SHA256</strong></div>
        </div>

        <div class="helper-note">
          Open the Lazy Assistant mobile app and tap <strong>Scan QR</strong> to import this profile instantly.
        </div>
      </div>

      <div class="card">
        <div class="card-header">
          <div class="card-title-row">
            <div class="card-icon" aria-hidden="true">
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="10"/><line x1="2" y1="12" x2="22" y2="12"/><path d="M12 2a15.3 15.3 0 0 1 4 10 15.3 15.3 0 0 1-4 10 15.3 15.3 0 0 1-4-10 15.3 15.3 0 0 1 4-10z"/></svg>
            </div>
            <div>
              <div class="card-title">Network Adapter Selection</div>
              <div class="card-subtitle">Physical interfaces prioritized with Wi-Fi first</div>
            </div>
          </div>
        </div>

        <div class="form-group">
          <label for="adapterSelect">Active Host Interface / IP</label>
          <div class="input-with-button">
            <select id="adapterSelect"></select>
            <button class="btn btn-primary" onclick="applyAdapter()">Apply</button>
          </div>
        </div>

        <div class="live-indicator">
          <span class="live-indicator-dot"></span>
          <span>Dynamic IP Monitor is actively polling for network changes.</span>
        </div>
      </div>
    </div>

    <div class="col-stack">
      <div class="card">
        <div class="card-header">
          <div class="card-title-row">
            <div class="card-icon" aria-hidden="true">
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M21 2l-2 2m-7.61 7.61a5.5 5.5 0 1 1-7.778 7.778 5.5 5.5 0 0 1 7.777-7.777zm0 0L15.5 7.5m0 0l3 3L22 7l-3-3m-3.5 3.5L19 4"/></svg>
            </div>
            <div>
              <div class="card-title">Security &amp; Access Controls</div>
              <div class="card-subtitle">HMAC token rotation and 4-digit admin pairing PIN</div>
            </div>
          </div>
        </div>

        <div class="form-group">
          <label for="pinInput">
            <span>4-Digit Admin Pairing PIN</span>
            <span class="label-hint">Used for PIN pairing</span>
          </label>
          <div class="input-with-button">
            <input type="password" id="pinInput" class="mono" value="__INITIAL_PIN__" readonly>
            <button class="btn btn-secondary btn-sm" id="btnRevealPin" onclick="togglePinVisibility()">Reveal</button>
            <button class="btn btn-secondary btn-sm" onclick="copyFieldValue('pinInput', 'Admin PIN')">Copy</button>
            <button class="btn btn-secondary btn-sm" onclick="randomizePin()">Randomize</button>
          </div>
        </div>

        <div class="form-group">
          <label for="tokenInput">
            <span>Master Authentication Token</span>
            <span class="label-hint">48-char hex secret</span>
          </label>
          <div class="input-with-button">
            <input type="password" id="tokenInput" class="mono" value="__INITIAL_TOKEN__" readonly>
            <button class="btn btn-secondary btn-sm" id="btnRevealToken" onclick="toggleTokenVisibility()">Reveal</button>
            <button class="btn btn-secondary btn-sm" onclick="copyFieldValue('tokenInput', 'Master Token')">Copy</button>
            <button class="btn btn-primary btn-sm" onclick="rotateToken()">Rotate Token</button>
          </div>
        </div>

        <div style="font-size: 12px; color: var(--text-muted);">
          All mobile client requests require valid bearer tokens and timestamped HMAC-SHA256 signatures.
        </div>
      </div>

      <div class="card">
        <div class="card-header">
          <div class="card-title-row">
            <div class="card-icon" aria-hidden="true">
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="2" y="2" width="20" height="20" rx="2.18"/><line x1="7" y1="2" x2="7" y2="22"/><line x1="17" y1="2" x2="17" y2="22"/><line x1="2" y1="12" x2="22" y2="12"/></svg>
            </div>
            <div>
              <div class="card-title">VLC Remote Connection Setup</div>
              <div class="card-subtitle" id="vlcStatusSubtitle">Detecting VLC status...</div>
            </div>
          </div>
        </div>

        <div class="vlc-spotlight">
          <div class="vlc-spotlight-row">
            <div>
              <div style="font-weight: 700; color: var(--primary-bright); font-size: 13px;">Automatic 1-Click VLC Setup</div>
              <div style="font-size: 12px; color: var(--text-sub); margin-top: 2px;">
                Generates a secure password and configures VLC Lua HTTP automatically.
              </div>
            </div>
            <button class="btn btn-primary btn-sm" onclick="autoconfigVlc()" id="btnAutoconfigVlc">Auto-Configure VLC</button>
          </div>
          <div id="vlcAutoconfigAlert" style="display: none; margin-top: 10px; font-size: 12px; padding: 8px 10px; border-radius: 8px; background: var(--emerald-soft); border: 1px solid rgba(16,185,129,0.4); color: #6ee7b7;"></div>
        </div>

        <div class="vlc-grid">
          <div class="form-group" style="margin-bottom: 0;">
            <label for="vlcPortInput">HTTP Port</label>
            <input type="number" id="vlcPortInput" value="8080">
          </div>
          <div class="form-group" style="margin-bottom: 0;">
            <label for="vlcPasswordInput">HTTP Password</label>
            <div class="input-with-button">
              <input type="password" id="vlcPasswordInput" placeholder="Password from VLC / Auto-config">
              <button class="btn btn-secondary btn-sm" id="btnRevealVlc" onclick="toggleVlcPasswordVisibility()">Reveal</button>
              <button class="btn btn-secondary btn-sm" onclick="copyVlcPassword()">Copy</button>
            </div>
          </div>
        </div>

        <div style="display: flex; justify-content: flex-end; margin-bottom: 4px; gap: 8px;">
          <button class="btn btn-secondary btn-sm" onclick="saveVlcConfig()">Save Custom Settings</button>
        </div>

        <details class="manual-guide">
          <summary>
            <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><polyline points="9 18 15 12 9 6"/></svg>
            Manual setup instructions (if not using 1-Click)
          </summary>
          <ol>
            <li>In VLC, go to <strong>Tools &gt; Preferences</strong> (Ctrl+P).</li>
            <li>At bottom-left, select <strong>All</strong> under &ldquo;Show settings&rdquo;.</li>
            <li>Navigate to <strong>Interface &gt; Main interfaces</strong> and check <strong>Web</strong>.</li>
            <li>Click <strong>Main interfaces &gt; Lua</strong>, and set a password in <strong>Lua HTTP</strong>.</li>
            <li>Click <strong>Save</strong> and restart VLC.</li>
          </ol>
        </details>
      </div>
      <div class="card">
        <div class="card-header">
          <div class="card-title-row">
            <div class="card-icon" aria-hidden="true">
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="2" y="3" width="20" height="14" rx="2"/><line x1="8" y1="21" x2="16" y2="21"/><line x1="12" y1="17" x2="12" y2="21"/></svg>
            </div>
            <div>
              <div class="card-title">Paired Mobile Devices</div>
              <div class="card-subtitle">Authorized clients paired via PIN or QR scan</div>
            </div>
          </div>
        </div>

        <div class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Device</th>
                <th>Role</th>
                <th>IP Address</th>
                <th>Status</th>
                <th>Action</th>
              </tr>
            </thead>
            <tbody id="devicesTableBody">
              <tr><td colspan="5" style="text-align:center; color:var(--text-muted);">No devices paired yet.</td></tr>
            </tbody>
          </table>
        </div>
      </div>
    </div>
  </div>
</div>

<div id="toastContainer" class="toast-container" aria-live="polite"></div>

<script>
/* Kazuhiko Arase qrcode-generator v1.4.4 */
var qrcode=(function(){var P=function(x,w){var g=236,l=17,n=x,s=O[w],t=null,r=0,h=null,i=[],v={},_=function(a,f){r=n*4+17,t=(function(e){for(var u=new Array(e),o=0;o<e;o+=1){u[o]=new Array(e);for(var d=0;d<e;d+=1)u[o][d]=null}return u})(r),B(0,0),B(r-7,0),B(0,r-7),E(),T(),m(a,f),n>=7&&N(a),h==null&&(h=nr(n,s,i)),U(h,f)},B=function(a,f){for(var e=-1;e<=7;e+=1)if(!(a+e<=-1||r<=a+e))for(var u=-1;u<=7;u+=1)f+u<=-1||r<=f+u||(0<=e&&e<=6&&(u==0||u==6)||0<=u&&u<=6&&(e==0||e==6)||2<=e&&e<=4&&2<=u&&u<=4?t[a+e][f+u]=!0:t[a+e][f+u]=!1)},y=function(){for(var a=0,f=0,e=0;e<8;e+=1){_(!0,e);var u=k.getLostPoint(v);(e==0||a>u)&&(a=u,f=e)}return f},T=function(){for(var a=8;a<r-8;a+=1)t[a][6]==null&&(t[a][6]=a%2==0);for(var f=8;f<r-8;f+=1)t[6][f]==null&&(t[6][f]=f%2==0)},E=function(){for(var a=k.getPatternPosition(n),f=0;f<a.length;f+=1)for(var e=0;e<a.length;e+=1){var u=a[f],o=a[e];if(t[u][o]==null)for(var d=-2;d<=2;d+=1)for(var c=-2;c<=2;c+=1)d==-2||d==2||c==-2||c==2||d==0&&c==0?t[u+d][o+c]=!0:t[u+d][o+c]=!1}},N=function(a){for(var f=k.getBCHTypeNumber(n),e=0;e<18;e+=1){var u=!a&&(f>>e&1)==1;t[Math.floor(e/3)][e%3+r-8-3]=u}for(var e=0;e<18;e+=1){var u=!a&&(f>>e&1)==1;t[e%3+r-8-3][Math.floor(e/3)]=u}},m=function(a,f){for(var e=s<<3|f,u=k.getBCHTypeInfo(e),o=0;o<15;o+=1){var d=!a&&(u>>o&1)==1;o<6?t[o][8]=d:o<8?t[o+1][8]=d:t[r-15+o][8]=d}for(var o=0;o<15;o+=1){var d=!a&&(u>>o&1)==1;o<8?t[8][r-o-1]=d:o<9?t[8][15-o-1+1]=d:t[8][15-o-1]=d}t[r-8][8]=!a},U=function(a,f){for(var e=-1,u=r-1,o=7,d=0,c=k.getMaskFunction(f),p=r-1;p>0;p-=2)for(p==6&&(p-=1);;){for(var b=0;b<2;b+=1)if(t[u][p-b]==null){var C=!1;d<a.length&&(C=(a[d]>>>o&1)==1);var A=c(u,p-b);A&&(C=!C),t[u][p-b]=C,o-=1,o==-1&&(d+=1,o=7)}if(u+=e,u<0||r<=u){u-=e,e=-e;break}}},H=function(a,f){for(var e=0,u=0,o=0,d=new Array(f.length),c=new Array(f.length),p=0;p<f.length;p+=1){var b=f[p].dataCount,C=f[p].totalCount-b;u=Math.max(u,b),o=Math.max(o,C),d[p]=new Array(b);for(var A=0;A<d[p].length;A+=1)d[p][A]=255&a.getBuffer()[A+e];e+=b;var R=k.getErrorCorrectPolynomial(C),I=K(d[p],R.getLength()-1),S=I.mod(R);c[p]=new Array(R.getLength()-1);for(var A=0;A<c[p].length;A+=1){var X=A+S.getLength()-c[p].length;c[p][A]=X>=0?S.getAt(X):0}}for(var Z=0,A=0;A<f.length;A+=1)Z+=f[A].totalCount;for(var J=new Array(Z),Q=0,A=0;A<u;A+=1)for(var p=0;p<f.length;p+=1)A<d[p].length&&(J[Q]=d[p][A],Q+=1);for(var A=0;A<o;A+=1)for(var p=0;p<f.length;p+=1)A<c[p].length&&(J[Q]=c[p][A],Q+=1);return J},nr=function(a,f,e){for(var u=Y.getRSBlocks(a,f),o=G(),d=0;d<e.length;d+=1){var c=e[d];o.put(c.getMode(),4),o.put(c.getLength(),k.getLengthInBits(c.getMode(),a)),c.write(o)}for(var p=0,d=0;d<u.length;d+=1)p+=u[d].dataCount;if(o.getLengthInBits()>p*8)throw"code length overflow. ("+o.getLengthInBits()+">"+p*8+")";for(o.getLengthInBits()+4<=p*8&&o.put(0,4);o.getLengthInBits()%8!=0;)o.putBit(!1);for(;!(o.getLengthInBits()>=p*8||(o.put(g,8),o.getLengthInBits()>=p*8));)o.put(l,8);return H(o,u)};v.addData=function(a,f){f=f||"Byte";var e=null;switch(f){case"Numeric":e=$(a);break;case"Alphanumeric":e=W(a);break;case"Byte":e=V(a);break;case"Kanji":e=q(a);break;default:throw"mode:"+f}i.push(e),h=null},v.isDark=function(a,f){if(a<0||r<=a||f<0||r<=f)throw a+","+f;return t[a][f]},v.getModuleCount=function(){return r},v.make=function(){if(n<1){for(var a=1;a<40;a++){for(var f=Y.getRSBlocks(a,s),e=G(),u=0;u<i.length;u++){var o=i[u];e.put(o.getMode(),4),e.put(o.getLength(),k.getLengthInBits(o.getMode(),a)),o.write(e)}for(var d=0,u=0;u<f.length;u++)d+=f[u].dataCount;if(e.getLengthInBits()<=d*8)break}n=a}_(!1,y())},v.createTableTag=function(a,f){a=a||2,f=typeof f>"u"?a*4:f;var e="";e+='<table style="',e+=" border-width: 0px; border-style: none;",e+=" border-collapse: collapse;",e+=" padding: 0px; margin: "+f+"px;",e+='">',e+="<tbody>";for(var u=0;u<v.getModuleCount();u+=1){e+="<tr>";for(var o=0;o<v.getModuleCount();o+=1)e+='<td style="',e+=" border-width: 0px; border-style: none;",e+=" border-collapse: collapse;",e+=" padding: 0px; margin: 0px;",e+=" width: "+a+"px;",e+=" height: "+a+"px;",e+=" background-color: ",e+=v.isDark(u,o)?"#000000":"#ffffff",e+=";",e+='"/>';e+="</tr>"}return e+="</tbody>",e+="</table>",e},v.createSvgTag=function(a,f,e,u){var o={};typeof arguments[0]=="object"&&(o=arguments[0],a=o.cellSize,f=o.margin,e=o.alt,u=o.title),a=a||2,f=typeof f>"u"?a*4:f,e=typeof e=="string"?{text:e}:e||{},e.text=e.text||null,e.id=e.text?e.id||"qrcode-description":null,u=typeof u=="string"?{text:u}:u||{},u.text=u.text||null,u.id=u.text?u.id||"qrcode-title":null;var d=v.getModuleCount()*a+f*2,c,p,b,C,A="",R;for(R="l"+a+",0 0,"+a+" -"+a+",0 0,-"+a+"z ",A+='<svg version="1.1" xmlns="http://www.w3.org/2000/svg"',A+=o.scalable?"":' width="'+d+'px" height="'+d+'px"',A+=' viewBox="0 0 '+d+" "+d+'" ',A+=' preserveAspectRatio="xMinYMin meet"',A+=u.text||e.text?' role="img" aria-labelledby="'+F([u.id,e.id].join(" ").trim())+'"':"",A+=">",A+=u.text?'<title id="'+F(u.id)+'">'+F(u.text)+"</title>":"",A+=e.text?'<description id="'+F(e.id)+'">'+F(e.text)+"</description>":"",A+='<rect width="100%" height="100%" fill="white" cx="0" cy="0"/>',A+='<path d="',b=0;b<v.getModuleCount();b+=1)for(C=b*a+f,c=0;c<v.getModuleCount();c+=1)v.isDark(b,c)&&(p=c*a+f,A+="M"+p+","+C+R);return A+='" stroke="transparent" fill="black"/>',A+="</svg>",A},v.createDataURL=function(a,f){a=a||2,f=typeof f>"u"?a*4:f;var e=v.getModuleCount()*a+f*2,u=f,o=e-f;return er(e,e,function(d,c){if(u<=d&&d<o&&u<=c&&c<o){var p=Math.floor((d-u)/a),b=Math.floor((c-u)/a);return v.isDark(b,p)?0:1}else return 1})},v.createImgTag=function(a,f,e){a=a||2,f=typeof f>"u"?a*4:f;var u=v.getModuleCount()*a+f*2,o="";return o+="<img",o+=' src="',o+=v.createDataURL(a,f),o+='"',o+=' width="',o+=u,o+='"',o+=' height="',o+=u,o+='"',e&&(o+=' alt="',o+=F(e),o+='"'),o+="/>",o};var F=function(a){for(var f="",e=0;e<a.length;e+=1){var u=a.charAt(e);switch(u){case"<":f+="&lt;";break;case">":f+="&gt;";break;case"&":f+="&amp;";break;case'"':f+="&quot;";break;default:f+=u;break}}return f},ar=function(a){var f=1;a=typeof a>"u"?f*2:a;var e=v.getModuleCount()*f+a*2,u=a,o=e-a,d,c,p,b,C,A={"\u2588\u2588":"\u2588","\u2588 ":"\u2580"," \u2588":"\u2584","  ":" "},R={"\u2588\u2588":"\u2580","\u2588 ":"\u2580"," \u2588":" ","  ":" "},I="";for(d=0;d<e;d+=2){for(p=Math.floor((d-u)/f),b=Math.floor((d+1-u)/f),c=0;c<e;c+=1)C="\u2588",u<=c&&c<o&&u<=d&&d<o&&v.isDark(p,Math.floor((c-u)/f))&&(C=" "),u<=c&&c<o&&u<=d+1&&d+1<o&&v.isDark(b,Math.floor((c-u)/f))?C+=" ":C+="\u2588",I+=a<1&&d+1>=o?R[C]:A[C];I+=`
`}return e%2&&a>0?I.substring(0,I.length-e-1)+Array(e+1).join("\u2580"):I.substring(0,I.length-1)};return v.createASCII=function(a,f){if(a=a||1,a<2)return ar(f);a-=1,f=typeof f>"u"?a*2:f;var e=v.getModuleCount()*a+f*2,u=f,o=e-f,d,c,p,b,C=Array(a+1).join("\u2588\u2588"),A=Array(a+1).join("  "),R="",I="";for(d=0;d<e;d+=1){for(p=Math.floor((d-u)/a),I="",c=0;c<e;c+=1)b=1,u<=c&&c<o&&u<=d&&d<o&&v.isDark(p,Math.floor((c-u)/a))&&(b=0),I+=b?C:A;for(p=0;p<a;p+=1)R+=I+`
`}return R.substring(0,R.length-1)},v.renderTo2dContext=function(a,f){f=f||2;for(var e=v.getModuleCount(),u=0;u<e;u++)for(var o=0;o<e;o++)a.fillStyle=v.isDark(u,o)?"black":"white",a.fillRect(u*f,o*f,f,f)},v};P.stringToBytesFuncs={default:function(x){for(var w=[],g=0;g<x.length;g+=1){var l=x.charCodeAt(g);w.push(l&255)}return w}},P.stringToBytes=P.stringToBytesFuncs.default,P.createStringToBytes=function(x,w){var g=(function(){for(var n=rr(x),s=function(){var T=n.read();if(T==-1)throw"eof";return T},t=0,r={};;){var h=n.read();if(h==-1)break;var i=s(),v=s(),_=s(),B=String.fromCharCode(h<<8|i),y=v<<8|_;r[B]=y,t+=1}if(t!=w)throw t+" != "+w;return r})(),l=63;return function(n){for(var s=[],t=0;t<n.length;t+=1){var r=n.charCodeAt(t);if(r<128)s.push(r);else{var h=g[n.charAt(t)];typeof h=="number"?(h&255)==h?s.push(h):(s.push(h>>>8),s.push(h&255)):s.push(l)}}return s}};var D={MODE_NUMBER:1,MODE_ALPHA_NUM:2,MODE_8BIT_BYTE:4,MODE_KANJI:8},O={L:1,M:0,Q:3,H:2},L={PATTERN000:0,PATTERN001:1,PATTERN010:2,PATTERN011:3,PATTERN100:4,PATTERN101:5,PATTERN110:6,PATTERN111:7},k=(function(){var x=[[],[6,18],[6,22],[6,26],[6,30],[6,34],[6,22,38],[6,24,42],[6,26,46],[6,28,50],[6,30,54],[6,32,58],[6,34,62],[6,26,46,66],[6,26,48,70],[6,26,50,74],[6,30,54,78],[6,30,56,82],[6,30,58,86],[6,34,62,90],[6,28,50,72,94],[6,26,50,74,98],[6,30,54,78,102],[6,28,54,80,106],[6,32,58,84,110],[6,30,58,86,114],[6,34,62,90,118],[6,26,50,74,98,122],[6,30,54,78,102,126],[6,26,52,78,104,130],[6,30,56,82,108,134],[6,34,60,86,112,138],[6,30,58,86,114,142],[6,34,62,90,118,146],[6,30,54,78,102,126,150],[6,24,50,76,102,128,154],[6,28,54,80,106,132,158],[6,32,58,84,110,136,162],[6,26,54,82,110,138,166],[6,30,58,86,114,142,170]],w=1335,g=7973,l=21522,n={},s=function(t){for(var r=0;t!=0;)r+=1,t>>>=1;return r};return n.getBCHTypeInfo=function(t){for(var r=t<<10;s(r)-s(w)>=0;)r^=w<<s(r)-s(w);return(t<<10|r)^l},n.getBCHTypeNumber=function(t){for(var r=t<<12;s(r)-s(g)>=0;)r^=g<<s(r)-s(g);return t<<12|r},n.getPatternPosition=function(t){return x[t-1]},n.getMaskFunction=function(t){switch(t){case L.PATTERN000:return function(r,h){return(r+h)%2==0};case L.PATTERN001:return function(r,h){return r%2==0};case L.PATTERN010:return function(r,h){return h%3==0};case L.PATTERN011:return function(r,h){return(r+h)%3==0};case L.PATTERN100:return function(r,h){return(Math.floor(r/2)+Math.floor(h/3))%2==0};case L.PATTERN101:return function(r,h){return r*h%2+r*h%3==0};case L.PATTERN110:return function(r,h){return(r*h%2+r*h%3)%2==0};case L.PATTERN111:return function(r,h){return(r*h%3+(r+h)%2)%2==0};default:throw"bad maskPattern:"+t}},n.getErrorCorrectPolynomial=function(t){for(var r=K([1],0),h=0;h<t;h+=1)r=r.multiply(K([1,M.gexp(h)],0));return r},n.getLengthInBits=function(t,r){if(1<=r&&r<10)switch(t){case D.MODE_NUMBER:return 10;case D.MODE_ALPHA_NUM:return 9;case D.MODE_8BIT_BYTE:return 8;case D.MODE_KANJI:return 8;default:throw"mode:"+t}else if(r<27)switch(t){case D.MODE_NUMBER:return 12;case D.MODE_ALPHA_NUM:return 11;case D.MODE_8BIT_BYTE:return 16;case D.MODE_KANJI:return 10;default:throw"mode:"+t}else if(r<41)switch(t){case D.MODE_NUMBER:return 14;case D.MODE_ALPHA_NUM:return 13;case D.MODE_8BIT_BYTE:return 16;case D.MODE_KANJI:return 12;default:throw"mode:"+t}else throw"type:"+r},n.getLostPoint=function(t){for(var r=t.getModuleCount(),h=0,i=0;i<r;i+=1)for(var v=0;v<r;v+=1){for(var _=0,B=t.isDark(i,v),y=-1;y<=1;y+=1)if(!(i+y<0||r<=i+y))for(var T=-1;T<=1;T+=1)v+T<0||r<=v+T||y==0&&T==0||B==t.isDark(i+y,v+T)&&(_+=1);_>5&&(h+=3+_-5)}for(var i=0;i<r-1;i+=1)for(var v=0;v<r-1;v+=1){var E=0;t.isDark(i,v)&&(E+=1),t.isDark(i+1,v)&&(E+=1),t.isDark(i,v+1)&&(E+=1),t.isDark(i+1,v+1)&&(E+=1),(E==0||E==4)&&(h+=3)}for(var i=0;i<r;i+=1)for(var v=0;v<r-6;v+=1)t.isDark(i,v)&&!t.isDark(i,v+1)&&t.isDark(i,v+2)&&t.isDark(i,v+3)&&t.isDark(i,v+4)&&!t.isDark(i,v+5)&&t.isDark(i,v+6)&&(h+=40);for(var v=0;v<r;v+=1)for(var i=0;i<r-6;i+=1)t.isDark(i,v)&&!t.isDark(i+1,v)&&t.isDark(i+2,v)&&t.isDark(i+3,v)&&t.isDark(i+4,v)&&!t.isDark(i+5,v)&&t.isDark(i+6,v)&&(h+=40);for(var N=0,v=0;v<r;v+=1)for(var i=0;i<r;i+=1)t.isDark(i,v)&&(N+=1);var m=Math.abs(100*N/r/r-50)/5;return h+=m*10,h},n})(),M=(function(){for(var x=new Array(256),w=new Array(256),g=0;g<8;g+=1)x[g]=1<<g;for(var g=8;g<256;g+=1)x[g]=x[g-4]^x[g-5]^x[g-6]^x[g-8];for(var g=0;g<255;g+=1)w[x[g]]=g;var l={};return l.glog=function(n){if(n<1)throw"glog("+n+")";return w[n]},l.gexp=function(n){for(;n<0;)n+=255;for(;n>=256;)n-=255;return x[n]},l})();function K(x,w){if(typeof x.length>"u")throw x.length+"/"+w;var g=(function(){for(var n=0;n<x.length&&x[n]==0;)n+=1;for(var s=new Array(x.length-n+w),t=0;t<x.length-n;t+=1)s[t]=x[t+n];return s})(),l={};return l.getAt=function(n){return g[n]},l.getLength=function(){return g.length},l.multiply=function(n){for(var s=new Array(l.getLength()+n.getLength()-1),t=0;t<l.getLength();t+=1)for(var r=0;r<n.getLength();r+=1)s[t+r]^=M.gexp(M.glog(l.getAt(t))+M.glog(n.getAt(r)));return K(s,0)},l.mod=function(n){if(l.getLength()-n.getLength()<0)return l;for(var s=M.glog(l.getAt(0))-M.glog(n.getAt(0)),t=new Array(l.getLength()),r=0;r<l.getLength();r+=1)t[r]=l.getAt(r);for(var r=0;r<n.getLength();r+=1)t[r]^=M.gexp(M.glog(n.getAt(r))+s);return K(t,0).mod(n)},l}var Y=(function(){var x=[[1,26,19],[1,26,16],[1,26,13],[1,26,9],[1,44,34],[1,44,28],[1,44,22],[1,44,16],[1,70,55],[1,70,44],[2,35,17],[2,35,13],[1,100,80],[2,50,32],[2,50,24],[4,25,9],[1,134,108],[2,67,43],[2,33,15,2,34,16],[2,33,11,2,34,12],[2,86,68],[4,43,27],[4,43,19],[4,43,15],[2,98,78],[4,49,31],[2,32,14,4,33,15],[4,39,13,1,40,14],[2,121,97],[2,60,38,2,61,39],[4,40,18,2,41,19],[4,40,14,2,41,15],[2,146,116],[3,58,36,2,59,37],[4,36,16,4,37,17],[4,36,12,4,37,13],[2,86,68,2,87,69],[4,69,43,1,70,44],[6,43,19,2,44,20],[6,43,15,2,44,16],[4,101,81],[1,80,50,4,81,51],[4,50,22,4,51,23],[3,36,12,8,37,13],[2,116,92,2,117,93],[6,58,36,2,59,37],[4,46,20,6,47,21],[7,42,14,4,43,15],[4,133,107],[8,59,37,1,60,38],[8,44,20,4,45,21],[12,33,11,4,34,12],[3,145,115,1,146,116],[4,64,40,5,65,41],[11,36,16,5,37,17],[11,36,12,5,37,13],[5,109,87,1,110,88],[5,65,41,5,66,42],[5,54,24,7,55,25],[11,36,12,7,37,13],[5,122,98,1,123,99],[7,73,45,3,74,46],[15,43,19,2,44,20],[3,45,15,13,46,16],[1,135,107,5,136,108],[10,74,46,1,75,47],[1,50,22,15,51,23],[2,42,14,17,43,15],[5,150,120,1,151,121],[9,69,43,4,70,44],[17,50,22,1,51,23],[2,42,14,19,43,15],[3,141,113,4,142,114],[3,70,44,11,71,45],[17,47,21,4,48,22],[9,39,13,16,40,14],[3,135,107,5,136,108],[3,67,41,13,68,42],[15,54,24,5,55,25],[15,43,15,10,44,16],[4,144,116,4,145,117],[17,68,42],[17,50,22,6,51,23],[19,46,16,6,47,17],[2,139,111,7,140,112],[17,74,46],[7,54,24,16,55,25],[34,37,13],[4,151,121,5,152,122],[4,75,47,14,76,48],[11,54,24,14,55,25],[16,45,15,14,46,16],[6,147,117,4,148,118],[6,73,45,14,74,46],[11,54,24,16,55,25],[30,46,16,2,47,17],[8,132,106,4,133,107],[8,75,47,13,76,48],[7,54,24,22,55,25],[22,45,15,13,46,16],[10,142,114,2,143,115],[19,74,46,4,75,47],[28,50,22,6,51,23],[33,46,16,4,47,17],[8,152,122,4,153,123],[22,73,45,3,74,46],[8,53,23,26,54,24],[12,45,15,28,46,16],[3,147,117,10,148,118],[3,73,45,23,74,46],[4,54,24,31,55,25],[11,45,15,31,46,16],[7,146,116,7,147,117],[21,73,45,7,74,46],[1,53,23,37,54,24],[19,45,15,26,46,16],[5,145,115,10,146,116],[19,75,47,10,76,48],[15,54,24,25,55,25],[23,45,15,25,46,16],[13,145,115,3,146,116],[2,74,46,29,75,47],[42,54,24,1,55,25],[23,45,15,28,46,16],[17,145,115],[10,74,46,23,75,47],[10,54,24,35,55,25],[19,45,15,35,46,16],[17,145,115,1,146,116],[14,74,46,21,75,47],[29,54,24,19,55,25],[11,45,15,46,46,16],[13,145,115,6,146,116],[14,74,46,23,75,47],[44,54,24,7,55,25],[59,46,16,1,47,17],[12,151,121,7,152,122],[12,75,47,26,76,48],[39,54,24,14,55,25],[22,45,15,41,46,16],[6,151,121,14,152,122],[6,75,47,34,76,48],[46,54,24,10,55,25],[2,45,15,64,46,16],[17,152,122,4,153,123],[29,74,46,14,75,47],[49,54,24,10,55,25],[24,45,15,46,46,16],[4,152,122,18,153,123],[13,74,46,32,75,47],[48,54,24,14,55,25],[42,45,15,32,46,16],[20,147,117,4,148,118],[40,75,47,7,76,48],[43,54,24,22,55,25],[10,45,15,67,46,16],[19,148,118,6,149,119],[18,75,47,31,76,48],[34,54,24,34,55,25],[20,45,15,61,46,16]],w=function(n,s){var t={};return t.totalCount=n,t.dataCount=s,t},g={},l=function(n,s){switch(s){case O.L:return x[(n-1)*4+0];case O.M:return x[(n-1)*4+1];case O.Q:return x[(n-1)*4+2];case O.H:return x[(n-1)*4+3];default:return}};return g.getRSBlocks=function(n,s){var t=l(n,s);if(typeof t>"u")throw"bad rs block @ typeNumber:"+n+"/errorCorrectionLevel:"+s;for(var r=t.length/3,h=[],i=0;i<r;i+=1)for(var v=t[i*3+0],_=t[i*3+1],B=t[i*3+2],y=0;y<v;y+=1)h.push(w(_,B));return h},g})(),G=function(){var x=[],w=0,g={};return g.getBuffer=function(){return x},g.getAt=function(l){var n=Math.floor(l/8);return(x[n]>>>7-l%8&1)==1},g.put=function(l,n){for(var s=0;s<n;s+=1)g.putBit((l>>>n-s-1&1)==1)},g.getLengthInBits=function(){return w},g.putBit=function(l){var n=Math.floor(w/8);x.length<=n&&x.push(0),l&&(x[n]|=128>>>w%8),w+=1},g},$=function(x){var w=D.MODE_NUMBER,g=x,l={};l.getMode=function(){return w},l.getLength=function(t){return g.length},l.write=function(t){for(var r=g,h=0;h+2<r.length;)t.put(n(r.substring(h,h+3)),10),h+=3;h<r.length&&(r.length-h==1?t.put(n(r.substring(h,h+1)),4):r.length-h==2&&t.put(n(r.substring(h,h+2)),7))};var n=function(t){for(var r=0,h=0;h<t.length;h+=1)r=r*10+s(t.charAt(h));return r},s=function(t){if("0"<=t&&t<="9")return t.charCodeAt(0)-48;throw"illegal char :"+t};return l},W=function(x){var w=D.MODE_ALPHA_NUM,g=x,l={};l.getMode=function(){return w},l.getLength=function(s){return g.length},l.write=function(s){for(var t=g,r=0;r+1<t.length;)s.put(n(t.charAt(r))*45+n(t.charAt(r+1)),11),r+=2;r<t.length&&s.put(n(t.charAt(r)),6)};var n=function(s){if("0"<=s&&s<="9")return s.charCodeAt(0)-48;if("A"<=s&&s<="Z")return s.charCodeAt(0)-65+10;switch(s){case" ":return 36;case"$":return 37;case"%":return 38;case"*":return 39;case"+":return 40;case"-":return 41;case".":return 42;case"/":return 43;case":":return 44;default:throw"illegal char :"+s}};return l},V=function(x){var w=D.MODE_8BIT_BYTE,g=x,l=P.stringToBytes(x),n={};return n.getMode=function(){return w},n.getLength=function(s){return l.length},n.write=function(s){for(var t=0;t<l.length;t+=1)s.put(l[t],8)},n},q=function(x){var w=D.MODE_KANJI,g=x,l=P.stringToBytesFuncs.SJIS;if(!l)throw"sjis not supported.";(function(t,r){var h=l(t);if(h.length!=2||(h[0]<<8|h[1])!=r)throw"sjis not supported."})("\u53CB",38726);var n=l(x),s={};return s.getMode=function(){return w},s.getLength=function(t){return~~(n.length/2)},s.write=function(t){for(var r=n,h=0;h+1<r.length;){var i=(255&r[h])<<8|255&r[h+1];if(33088<=i&&i<=40956)i-=33088;else if(57408<=i&&i<=60351)i-=49472;else throw"illegal char at "+(h+1)+"/"+i;i=(i>>>8&255)*192+(i&255),t.put(i,13),h+=2}if(h<r.length)throw"illegal char at "+(h+1)},s},j=function(){var x=[],w={};return w.writeByte=function(g){x.push(g&255)},w.writeShort=function(g){w.writeByte(g),w.writeByte(g>>>8)},w.writeBytes=function(g,l,n){l=l||0,n=n||g.length;for(var s=0;s<n;s+=1)w.writeByte(g[s+l])},w.writeString=function(g){for(var l=0;l<g.length;l+=1)w.writeByte(g.charCodeAt(l))},w.toByteArray=function(){return x},w.toString=function(){var g="";g+="[";for(var l=0;l<x.length;l+=1)l>0&&(g+=","),g+=x[l];return g+="]",g},w},z=function(){var x=0,w=0,g=0,l="",n={},s=function(r){l+=String.fromCharCode(t(r&63))},t=function(r){if(!(r<0)){if(r<26)return 65+r;if(r<52)return 97+(r-26);if(r<62)return 48+(r-52);if(r==62)return 43;if(r==63)return 47}throw"n:"+r};return n.writeByte=function(r){for(x=x<<8|r&255,w+=8,g+=1;w>=6;)s(x>>>w-6),w-=6},n.flush=function(){if(w>0&&(s(x<<6-w),x=0,w=0),g%3!=0)for(var r=3-g%3,h=0;h<r;h+=1)l+="="},n.toString=function(){return l},n},rr=function(x){var w=x,g=0,l=0,n=0,s={};s.read=function(){for(;n<8;){if(g>=w.length){if(n==0)return-1;throw"unexpected end of file./"+n}var r=w.charAt(g);if(g+=1,r=="=")return n=0,-1;if(r.match(/^\s$/))continue;l=l<<6|t(r.charCodeAt(0)),n+=6}var h=l>>>n-8&255;return n-=8,h};var t=function(r){if(65<=r&&r<=90)return r-65;if(97<=r&&r<=122)return r-97+26;if(48<=r&&r<=57)return r-48+52;if(r==43)return 62;if(r==47)return 63;throw"c:"+r};return s},tr=function(x,w){var g=x,l=w,n=new Array(x*w),s={};s.setPixel=function(i,v,_){n[v*g+i]=_},s.write=function(i){i.writeString("GIF87a"),i.writeShort(g),i.writeShort(l),i.writeByte(128),i.writeByte(0),i.writeByte(0),i.writeByte(0),i.writeByte(0),i.writeByte(0),i.writeByte(255),i.writeByte(255),i.writeByte(255),i.writeString(","),i.writeShort(0),i.writeShort(0),i.writeShort(g),i.writeShort(l),i.writeByte(0);var v=2,_=r(v);i.writeByte(v);for(var B=0;_.length-B>255;)i.writeByte(255),i.writeBytes(_,B,255),B+=255;i.writeByte(_.length-B),i.writeBytes(_,B,_.length-B),i.writeByte(0),i.writeString(";")};var t=function(i){var v=i,_=0,B=0,y={};return y.write=function(T,E){if(T>>>E)throw"length over";for(;_+E>=8;)v.writeByte(255&(T<<_|B)),E-=8-_,T>>>=8-_,B=0,_=0;B=T<<_|B,_=_+E},y.flush=function(){_>0&&v.writeByte(B)},y},r=function(i){for(var v=1<<i,_=(1<<i)+1,B=i+1,y=h(),T=0;T<v;T+=1)y.add(String.fromCharCode(T));y.add(String.fromCharCode(v)),y.add(String.fromCharCode(_));var E=j(),N=t(E);N.write(v,B);var m=0,U=String.fromCharCode(n[m]);for(m+=1;m<n.length;){var H=String.fromCharCode(n[m]);m+=1,y.contains(U+H)?U=U+H:(N.write(y.indexOf(U),B),y.size()<4095&&(y.size()==1<<B&&(B+=1),y.add(U+H)),U=H)}return N.write(y.indexOf(U),B),N.write(_,B),N.flush(),E.toByteArray()},h=function(){var i={},v=0,_={};return _.add=function(B){if(_.contains(B))throw"dup key:"+B;i[B]=v,v+=1},_.size=function(){return v},_.indexOf=function(B){return i[B]},_.contains=function(B){return typeof i[B]<"u"},_};return s},er=function(x,w,g){for(var l=tr(x,w),n=0;n<w;n+=1)for(var s=0;s<x;s+=1)l.setPixel(s,n,g(s,n));var t=j();l.write(t);for(var r=z(),h=t.toByteArray(),i=0;i<h.length;i+=1)r.writeByte(h[i]);return r.flush(),"data:image/gif;base64,"+r};return P})();(function(){qrcode.stringToBytesFuncs["UTF-8"]=function(P){function D(O){for(var L=[],k=0;k<O.length;k++){var M=O.charCodeAt(k);M<128?L.push(M):M<2048?L.push(192|M>>6,128|M&63):M<55296||M>=57344?L.push(224|M>>12,128|M>>6&63,128|M&63):(k++,M=65536+((M&1023)<<10|O.charCodeAt(k)&1023),L.push(240|M>>18,128|M>>12&63,128|M>>6&63,128|M&63))}return L}return D(P)}})(),(function(P){typeof define=="function"&&define.amd?define([],P):typeof exports=="object"&&(module.exports=P())})(function(){return qrcode});
</script>

<script>
const CSRF_TOKEN = "__CSRF_TOKEN__";
let currentRole = 'admin';
let currentState = null;
let qrInstance = null;
let pinRevealed = false;
let tokenRevealed = false;
let vlcPasswordRevealed = false;
let pollTimer = null;

function showToast(message, isError = false) {
  const container = document.getElementById('toastContainer');
  if (!container) return;
  const toast = document.createElement('div');
  toast.className = 'toast' + (isError ? ' toast-error' : '');
  toast.textContent = message;
  container.appendChild(toast);
  setTimeout(() => {
    toast.style.opacity = '0';
    toast.style.transform = 'translateY(6px)';
    toast.style.transition = 'all 0.2s ease';
    setTimeout(() => toast.remove(), 220);
  }, 2600);
}

function copyTextWithFallback(text, label) {
  if (!text) {
    showToast(`No ${label} available to copy.`, true);
    return;
  }
  if (navigator.clipboard && navigator.clipboard.writeText) {
    navigator.clipboard.writeText(text).then(() => {
      showToast(`${label} copied to clipboard.`);
    }).catch(() => {
      legacyCopyText(text, label);
    });
  } else {
    legacyCopyText(text, label);
  }
}

function legacyCopyText(text, label) {
  const ta = document.createElement('textarea');
  ta.value = text;
  ta.style.position = 'fixed';
  ta.style.opacity = '0';
  document.body.appendChild(ta);
  ta.select();
  try {
    document.execCommand('copy');
    showToast(`${label} copied to clipboard.`);
  } catch (e) {
    showToast(`Failed to copy ${label}.`, true);
  } finally {
    ta.remove();
  }
}

function copyFieldValue(inputId, label) {
  const inp = document.getElementById(inputId);
  copyTextWithFallback(inp ? inp.value : '', label);
}

function csrfHeaders(extra = {}) {
  return Object.assign({ 'X-CSRF-Token': CSRF_TOKEN }, extra);
}

function setQrRole(role) {
  currentRole = role;
  document.getElementById('tabAdmin').className = 'qr-tab' + (role === 'admin' ? ' active' : '');
  document.getElementById('tabGuest').className = 'qr-tab' + (role === 'guest' ? ' active' : '');
  renderQrCode();
}

function renderQrCode() {
  if (!currentState) return;
  const payloadStr = currentRole === 'admin' ? currentState.admin_qr : currentState.guest_qr;
  const qrDiv = document.getElementById('qrcode');
  qrDiv.innerHTML = '';
  try {
    const qr = qrcode(0, 'M');
    qr.addData(payloadStr, 'Byte');
    qr.make();
    let svgTag = qr.createSvgTag({ cellSize: 8, margin: 4, scalable: true });
    svgTag = svgTag.replace('<svg ', '<svg shape-rendering="crispEdges" ');
    qrDiv.innerHTML = svgTag;
    qrInstance = qr;
  } catch (e) {
    console.error("QR render error:", e);
    qrDiv.textContent = 'Failed to generate QR code';
  }
}

function refreshQrCode() {
  fetchState(true);
  showToast('Pairing QR signature refreshed.');
}

async function fetchState(forceQr = false) {
  if (document.hidden && !forceQr) return;
  try {
    const url = forceQr ? '/api/web/state?refresh_qr=1' : '/api/web/state';
    const res = await fetch(url, { cache: 'no-store' });
    if (!res.ok) return;
    const data = await res.json();
    const prevIp = currentState ? currentState.active_ip : null;
    const prevToken = currentState ? currentState.auth_token : null;
    const prevVlcPort = (currentState && currentState.vlc) ? currentState.vlc.port : null;
    const currentVlcPort = data.vlc ? data.vlc.port : null;
    currentState = data;

    document.getElementById('headerSubtitle').textContent = `${data.hostname} (${data.os.toUpperCase()}) • Port ${data.port}`;
    document.getElementById('chipHost').textContent = data.active_ip || '0.0.0.0';
    document.getElementById('chipPort').textContent = data.port;
    const metricEndpoint = document.getElementById('metricEndpoint');
    if (metricEndpoint) metricEndpoint.textContent = `${data.active_ip || '0.0.0.0'}:${data.port}`;
    document.getElementById('activeDeviceCount').textContent = data.active_clients_count || 0;

    document.getElementById('pinInput').value = data.admin_pin || '';
    document.getElementById('tokenInput').value = data.auth_token || '';
    if (!vlcPasswordRevealed && data.vlc && data.vlc.password !== undefined) {
      document.getElementById('vlcPasswordInput').value = data.vlc.password;
    }

    const ipBanner = document.getElementById('ipAlertBanner');
    if (data.ip_changed) {
      document.getElementById('ipAlertText').textContent = `Host IP shifted to ${data.new_ip}. Dynamic configuration updated.`;
      ipBanner.style.display = 'flex';
    } else {
      ipBanner.style.display = 'none';
    }

    const vlcBanner = document.getElementById('vlcAlertBanner');
    const vlcSubtitle = document.getElementById('vlcStatusSubtitle');
    const metricVlc = document.getElementById('metricVlc');
    if (!data.vlc.installed && !data.vlc.skipped) {
      vlcBanner.style.display = 'flex';
      vlcSubtitle.textContent = 'VLC Not Detected (Remote features disabled)';
      vlcSubtitle.style.color = 'var(--rose)';
      if (metricVlc) metricVlc.textContent = 'Not Installed';
    } else {
      vlcBanner.style.display = 'none';
      if (data.vlc.running) {
        vlcSubtitle.textContent = `VLC HTTP Interface Active on port ${data.vlc.port}`;
        vlcSubtitle.style.color = 'var(--emerald)';
        if (metricVlc) metricVlc.textContent = `Active :${data.vlc.port}`;
      } else if (data.vlc.installed) {
        vlcSubtitle.textContent = `VLC Installed • HTTP Interface Stopped on port ${data.vlc.port}`;
        vlcSubtitle.style.color = 'var(--amber)';
        if (metricVlc) metricVlc.textContent = `Idle :${data.vlc.port}`;
      } else {
        vlcSubtitle.textContent = 'VLC Setup Skipped';
        vlcSubtitle.style.color = 'var(--text-muted)';
        if (metricVlc) metricVlc.textContent = 'Skipped';
      }
    }

    document.getElementById('vlcPortInput').value = data.vlc.port;

    const select = document.getElementById('adapterSelect');
    const adapterSig = (data.adapters || []).map(a => a.ip).join(',') + '|' + (data.active_ip || '');
    if (select.dataset.adapterSig !== adapterSig) {
      select.innerHTML = '';
      const adaptersList = data.adapters || [];
      if (adaptersList.length === 0) {
        const opt = document.createElement('option');
        opt.value = '';
        opt.textContent = 'No physical network adapters detected';
        opt.disabled = true;
        opt.selected = true;
        select.appendChild(opt);
      } else {
        adaptersList.forEach(ad => {
          const opt = document.createElement('option');
          opt.value = ad.ip;
          opt.textContent = `${ad.name} (${ad.ip})`;
          if (ad.ip === data.active_ip) opt.selected = true;
          select.appendChild(opt);
        });
      }
      select.dataset.adapterSig = adapterSig;
    }

    if (forceQr || !qrInstance || prevIp !== data.active_ip || prevToken !== data.auth_token || prevVlcPort !== currentVlcPort) {
      renderQrCode();
    }

    renderClients(data.clients);
  } catch (err) {
    console.error("State polling error:", err);
  }
}

function renderClients(clients) {
  const tbody = document.getElementById('devicesTableBody');
  tbody.innerHTML = '';
  if (!clients || clients.length === 0) {
    const tr = document.createElement('tr');
    const td = document.createElement('td');
    td.colSpan = 5;
    td.style.textAlign = 'center';
    td.style.color = 'var(--text-muted)';
    td.textContent = 'No devices paired yet.';
    tr.appendChild(td);
    tbody.appendChild(tr);
    return;
  }

  clients.forEach(c => {
    const tr = document.createElement('tr');

    const tdName = document.createElement('td');
    const strong = document.createElement('strong');
    strong.textContent = c.name || c.device_id || 'Device';
    tdName.appendChild(strong);

    const tdRole = document.createElement('td');
    const roleBadge = document.createElement('span');
    roleBadge.className = c.role === 'admin' ? 'badge badge-admin' : 'badge badge-guest';
    roleBadge.textContent = c.role === 'admin' ? 'Admin' : 'Guest';
    tdRole.appendChild(roleBadge);

    const tdIp = document.createElement('td');
    const ipSpan = document.createElement('span');
    ipSpan.style.fontFamily = 'ui-monospace, SFMono-Regular, Menlo, Consolas, monospace';
    ipSpan.textContent = c.last_ip || '-';
    tdIp.appendChild(ipSpan);

    const tdStatus = document.createElement('td');
    const stSpan = document.createElement('span');
    if (c.is_active) {
      stSpan.className = 'text-success';
      stSpan.textContent = '\u25CF Active';
    } else {
      stSpan.className = 'text-muted';
      stSpan.textContent = 'Idle';
    }
    tdStatus.appendChild(stSpan);

    const tdAction = document.createElement('td');
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'btn btn-danger btn-sm';
    btn.textContent = 'Revoke';
    btn.addEventListener('click', () => revokeClient(c.device_id));
    tdAction.appendChild(btn);

    tr.appendChild(tdName);
    tr.appendChild(tdRole);
    tr.appendChild(tdIp);
    tr.appendChild(tdStatus);
    tr.appendChild(tdAction);
    tbody.appendChild(tr);
  });
}

function togglePinVisibility() {
  const inp = document.getElementById('pinInput');
  const btn = document.getElementById('btnRevealPin');
  pinRevealed = !pinRevealed;
  inp.type = pinRevealed ? 'text' : 'password';
  if (btn) btn.textContent = pinRevealed ? 'Hide' : 'Reveal';
}

function toggleTokenVisibility() {
  const inp = document.getElementById('tokenInput');
  const btn = document.getElementById('btnRevealToken');
  tokenRevealed = !tokenRevealed;
  inp.type = tokenRevealed ? 'text' : 'password';
  if (btn) btn.textContent = tokenRevealed ? 'Hide' : 'Reveal';
}

async function rotateToken() {
  if (!confirm('Rotate Master Auth Token? Mobile clients will need to scan the new QR code.')) return;
  const res = await fetch('/api/web/token/rotate', {
    method: 'POST',
    headers: csrfHeaders()
  });
  if (res.ok) {
    fetchState(true);
    showToast('Master Auth Token rotated.');
  }
}

async function randomizePin() {
  const res = await fetch('/api/web/pin/randomize', {
    method: 'POST',
    headers: csrfHeaders()
  });
  if (res.ok) {
    fetchState();
    showToast('Admin pairing PIN randomized.');
  }
}

async function applyAdapter() {
  const ip = document.getElementById('adapterSelect').value;
  if (!ip) {
    showToast('No physical network adapter selected.', true);
    return;
  }
  const res = await fetch('/api/web/adapter', {
    method: 'POST',
    headers: csrfHeaders({ 'Content-Type': 'application/json' }),
    body: JSON.stringify({ ip })
  });
  if (res.ok) {
    fetchState(true);
    showToast(`Active adapter set to ${ip}.`);
  } else {
    showToast('Failed to apply network adapter.', true);
  }
}

function toggleVlcPasswordVisibility() {
  const inp = document.getElementById('vlcPasswordInput');
  const btn = document.getElementById('btnRevealVlc');
  vlcPasswordRevealed = !vlcPasswordRevealed;
  inp.type = vlcPasswordRevealed ? 'text' : 'password';
  if (btn) btn.textContent = vlcPasswordRevealed ? 'Hide' : 'Reveal';
}

function copyVlcPassword() {
  const inp = document.getElementById('vlcPasswordInput');
  copyTextWithFallback(inp ? inp.value : '', 'VLC password');
}

async function autoconfigVlc() {
  const btn = document.getElementById('btnAutoconfigVlc');
  const originalText = btn.textContent;
  btn.disabled = true;
  btn.textContent = 'Configuring...';
  try {
    const port = parseInt(document.getElementById('vlcPortInput').value, 10) || 8080;
    const res = await fetch('/api/web/vlc/autoconfig', {
      method: 'POST',
      headers: csrfHeaders({ 'Content-Type': 'application/json' }),
      body: JSON.stringify({ port })
    });
    const result = await res.json();
    if (res.ok) {
      const alertDiv = document.getElementById('vlcAutoconfigAlert');
      alertDiv.style.display = 'block';
      alertDiv.textContent = result.message || 'VLC successfully configured!';
      document.getElementById('vlcPasswordInput').value = result.password;
      document.getElementById('vlcPasswordInput').type = 'text';
      vlcPasswordRevealed = true;
      const revBtn = document.getElementById('btnRevealVlc');
      if (revBtn) revBtn.textContent = 'Hide';
      fetchState();
      showToast('VLC HTTP configured automatically.');
    } else {
      showToast(result.error || 'Failed to auto-configure VLC.', true);
    }
  } catch (e) {
    showToast('Request failed: ' + e, true);
  } finally {
    btn.disabled = false;
    btn.textContent = originalText;
  }
}

async function saveVlcConfig() {
  const port = parseInt(document.getElementById('vlcPortInput').value, 10) || 8080;
  const pwd = document.getElementById('vlcPasswordInput').value;
  const res = await fetch('/api/web/vlc/config', {
    method: 'POST',
    headers: csrfHeaders({ 'Content-Type': 'application/json' }),
    body: JSON.stringify({ port, password: pwd })
  });
  if (res.ok) {
    showToast('VLC settings saved.');
    fetchState(true);
  } else {
    showToast('Failed to save VLC settings.', true);
  }
}

async function skipVlcSetup() {
  const res = await fetch('/api/web/vlc/skip', {
    method: 'POST',
    headers: csrfHeaders()
  });
  if (res.ok) {
    document.getElementById('vlcAlertBanner').style.display = 'none';
    fetchState();
    showToast('VLC setup skipped.');
  }
}

async function dismissIpAlert() {
  const res = await fetch('/api/web/dismiss-ip-alert', {
    method: 'POST',
    headers: csrfHeaders()
  });
  if (res.ok) {
    document.getElementById('ipAlertBanner').style.display = 'none';
  }
}

async function shutdownServer() {
  if (!confirm('Are you sure you want to shut down the Lazy Assistant PC server?')) return;
  await fetch('/api/web/shutdown', {
    method: 'POST',
    headers: csrfHeaders()
  });
  document.body.innerHTML = '<div style="display:flex;align-items:center;justify-content:center;height:100vh;background:#060b14;color:#f8fafc;font-family:sans-serif;text-align:center;padding:24px;"><div><h2 style="margin-bottom:8px;">Server shut down safely</h2><p style="color:#94a3b8;font-size:14px;">You may close this browser tab.</p></div></div>';
}

async function revokeClient(devId) {
  if (!confirm('Revoke access for this device?')) return;
  try {
    const res = await fetch('/api/web/clients/revoke', {
      method: 'POST',
      headers: csrfHeaders({ 'Content-Type': 'application/json' }),
      body: JSON.stringify({ device_id: devId })
    });
    if (res.ok) {
      await fetchState();
      showToast('Device access revoked.');
    } else {
      let errMsg = 'Failed to revoke device.';
      try {
        const data = await res.json();
        if (data && data.error) errMsg = data.error;
      } catch (_) {}
      if (res.status === 403 && errMsg.toLowerCase().includes('csrf')) {
        showToast('Dashboard session expired — reloading...', true);
        setTimeout(() => window.location.reload(), 800);
        return;
      }
      showToast(errMsg, true);
    }
  } catch (e) {
    showToast('Request failed: ' + e, true);
  }
}

function startPolling() {
  if (pollTimer) clearInterval(pollTimer);
  pollTimer = setInterval(() => {
    if (!document.hidden) fetchState();
  }, 3000);
}

document.addEventListener('visibilitychange', () => {
  if (!document.hidden) fetchState();
});

fetchState();
startPolling();
</script>
</body>
</html>
"""


FAVICON_SVG = (
    '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">'
    '<defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1">'
    '<stop offset="0%" stop-color="#06b6d4"/><stop offset="100%" stop-color="#3b82f6"/>'
    '</linearGradient></defs>'
    '<rect width="64" height="64" rx="16" fill="url(#g)"/>'
    '<path d="M36 12L18 36h13l-3 16 18-24H33z" fill="#ffffff"/>'
    '</svg>'
)


@app.route("/favicon.ico", methods=["GET"])
def favicon():
    return Response(
        FAVICON_SVG,
        status=200,
        mimetype="image/svg+xml",
        headers={"Cache-Control": "public, max-age=86400"},
    )


@app.route("/", methods=["GET"])
def web_dashboard_index():
    with runtime_state._lock:
        cur_pin = runtime_state.admin_pin
        cur_token = runtime_state.auth_token
    rendered = (
        DASHBOARD_HTML_TEMPLATE
        .replace("__CSRF_TOKEN__", runtime_state.dashboard_csrf_token)
        .replace("__INITIAL_PIN__", html.escape(cur_pin or "", quote=True))
        .replace("__INITIAL_TOKEN__", html.escape(cur_token or "", quote=True))
    )
    return Response(
        rendered,
        mimetype="text/html",
        headers={"Cache-Control": "no-store, no-cache, must-revalidate, max-age=0"},
    )


@app.route("/api/web/state", methods=["GET"])
def api_web_state():
    adapters = detect_adapters()
    st = load_settings()
    vlc_port, vlc_pass = runtime_state.get_vlc_config()
    vlc_inst = check_vlc_installed()
    vlc_run = check_vlc_http_running(vlc_port)
    cdata = load_clients_data()
    net = runtime_state.get_network_snapshot()

    active_ip = net["active_ip"]
    if not active_ip and adapters:
        active_ip = adapters[0]["ip"]

    force_qr = request.args.get("refresh_qr") == "1"
    ts_now = runtime_state.get_or_refresh_qr_ts(active_ip, force_refresh=force_qr)

    with runtime_state._lock:
        server_port = runtime_state.port
        auth_token = runtime_state.auth_token
        admin_pin = runtime_state.admin_pin

    secret = auth_token or admin_pin
    admin_sig = compute_qr_hmac(active_ip, server_port, "admin", ts_now, secret)
    guest_sig = compute_qr_hmac(active_ip, server_port, "guest", ts_now, secret)

    admin_payload = {
        "type": "lazyass_connection",
        "v": 1,
        "name": platform.node() or "PC",
        "host": active_ip,
        "port": server_port,
        "vlc_port": vlc_port,
        "https": True,
        "role": "admin",
        "token": auth_token,
        "os": OS_NAME.upper(),
        "ts": ts_now,
        "sig": admin_sig,
    }
    guest_payload = {
        "type": "lazyass_connection",
        "v": 1,
        "name": platform.node() or "PC",
        "host": active_ip,
        "port": server_port,
        "https": True,
        "role": "guest",
        "os": OS_NAME.upper(),
        "ts": ts_now,
        "sig": guest_sig,
    }

    resp = jsonify(
        {
            "hostname": platform.node(),
            "os": OS_NAME,
            "port": server_port,
            "active_ip": active_ip,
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
            },
            "admin_pin": admin_pin,
            "auth_token": auth_token,
            "admin_qr": json.dumps(admin_payload, separators=(",", ":")),
            "guest_qr": json.dumps(guest_payload, separators=(",", ":")),
            "clients": _serialize_clients(cdata.get("devices", {})),
            "active_clients_count": len(get_active_clients()),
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
    logger.info("[Security] Admin PIN randomized to [%s] via Web Dashboard.", new_pin)
    return jsonify({"status": "ok", "pin": new_pin})


@app.route("/api/web/clients/revoke", methods=["POST"])
def api_web_revoke_client():
    data = request.get_json(silent=True) or {}
    target_id = str(data.get("device_id", "")).strip()
    found_key = revoke_client_by_id(target_id, source_device_id="web_dashboard")
    if found_key:
        return jsonify({"status": "revoked", "device_id": found_key})
    return jsonify({"error": "Device not found"}), 404


@app.route("/api/web/vlc/skip", methods=["POST"])
def api_web_vlc_skip():
    st = load_settings()
    st["vlc_skipped"] = True
    save_settings(st)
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
    return jsonify({"status": "ok", "vlc_port": v_port, "vlc_password": v_pwd})


@app.route("/api/web/vlc/autoconfig", methods=["POST"])
def api_web_vlc_autoconfig():
    try:
        data = request.get_json(silent=True) or {}
        cur_port, _ = runtime_state.get_vlc_config()
        port = int(data.get("port", cur_port or 8080))
        pwd, v_port, v_path, v_running = autoconfig_vlc_lua_http(port=port)
        msg = f"VLC Lua HTTP successfully configured with password [{pwd}]."
        if v_running:
            msg += " Note: VLC is currently running. Please restart VLC for new settings to take effect."
        logger.info("[VLC Autoconfig] %s", msg)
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
    return jsonify({"status": "ok"})


@app.route("/api/web/shutdown", methods=["POST"])
def api_web_shutdown():
    def do_exit():
        time.sleep(0.5)
        logger.info("[Server] Shutdown initiated via Web Management Dashboard. Goodbye!")
        os._exit(0)

    threading.Thread(target=do_exit, daemon=True).start()
    return jsonify({"status": "shutting_down", "message": "Server is shutting down safely."})


# =============================================================================
# Network Discovery Service (Monitor Worker & UDP Auto-Discovery Beacon)
# =============================================================================

class NetworkDiscoveryService:
    """Keeps active network interface current and broadcasts UDP discovery beacons when idle."""

    @staticmethod
    def start_network_monitoring():
        def monitor_worker():
            while True:
                time.sleep(4.0)
                try:
                    adapters = detect_adapters(force=True)
                    if not adapters:
                        continue
                    st = load_settings()
                    sel_ip = st.get("selected_adapter_ip", "")
                    net = runtime_state.get_network_snapshot()

                    found = None
                    if sel_ip:
                        found = next((ad for ad in adapters if ad["ip"] == sel_ip), None)
                    if not found and net["adapter_name"]:
                        found = next((ad for ad in adapters if ad["name"] == net["adapter_name"]), None)
                    if not found:
                        found = adapters[0]

                    if found:
                        new_ip = found["ip"]
                        with runtime_state._lock:
                            prev_ip = runtime_state.current_active_ip
                            if prev_ip and new_ip != prev_ip:
                                runtime_state.ip_changed = True
                                runtime_state.new_detected_ip = new_ip
                                runtime_state.set_adapter(found)
                                logger.info("[Network Shift] Detected IP change: %s -> %s", prev_ip, new_ip)
                                st["selected_adapter_ip"] = new_ip
                                save_settings(st)
                            elif not prev_ip:
                                runtime_state.set_adapter(found)
                except Exception:
                    pass

        threading.Thread(target=monitor_worker, daemon=True).start()

    @staticmethod
    def start_discovery_beacon(initial_adapter=None):
        def beacon_worker():
            sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            try:
                sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            except Exception:
                pass
            try:
                sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
            except Exception:
                pass

            bound = False
            try:
                sock.bind(("", DISCOVERY_PORT))
                bound = True
            except Exception as e:
                logger.warning("[Discovery Warning] Could not bind UDP socket to port %s: %s", DISCOVERY_PORT, e)

            sock.settimeout(1.0)
            last_broadcast_time = 0.0

            while True:
                now = time.time()
                net = runtime_state.get_network_snapshot()
                ad = net["selected_adapter"]

                if ad and ad.get("broadcast"):
                    broadcast_targets = [ad["broadcast"]]
                    if ad["broadcast"] != "255.255.255.255":
                        broadcast_targets.append("255.255.255.255")
                    adapter_ip = ad.get("ip", "")
                else:
                    broadcast_targets = ["255.255.255.255", "<broadcast>"]
                    cached_ads = detect_adapters()
                    adapter_ip = net["active_ip"] or (cached_ads[0]["ip"] if cached_ads else "")

                restarted, idle_sec = runtime_state.check_idle_and_reset_beacon(IDLE_RESTART_THRESHOLD)
                if restarted and idle_sec > 0:
                    logger.info(
                        "[Auto-Discovery] No connection activity for %.1f hours. Restarting UDP beacon.",
                        idle_sec / 3600.0,
                    )

                with runtime_state._lock:
                    port = runtime_state.port

                payload_dict = {"service": "lazyass", "port": port}
                if adapter_ip:
                    payload_dict["ip"] = adapter_ip
                payload_bytes = json.dumps(payload_dict).encode("utf-8")

                if not runtime_state.is_beacon_suppressed():
                    if now - last_broadcast_time >= 3.0:
                        for target_ip in broadcast_targets:
                            try:
                                sock.sendto(payload_bytes, (target_ip, DISCOVERY_PORT))
                            except Exception:
                                pass
                        last_broadcast_time = now

                if bound:
                    try:
                        data, addr = sock.recvfrom(2048)
                        if data:
                            sock.sendto(payload_bytes, addr)
                    except socket.timeout:
                        pass
                    except Exception:
                        time.sleep(0.2)
                else:
                    time.sleep(1.0)

        threading.Thread(target=beacon_worker, daemon=True).start()
        target_desc = (
            f"{initial_adapter['name']} ({initial_adapter['ip']}) -> {initial_adapter['broadcast']}"
            if initial_adapter
            else "All Interfaces (255.255.255.255)"
        )
        logger.info("[Discovery] UDP auto-discovery beacon running on port %s [%s]", DISCOVERY_PORT, target_desc)


# =============================================================================
# Dual HTTP/HTTPS WSGI Server (Worker-Thread TLS Peek)
# =============================================================================

def auto_open_browser(port):
    if getattr(cli_args, "no_browser", False):
        return

    def opener():
        time.sleep(1.2)
        try:
            import webbrowser

            url = f"http://localhost:{port}"
            logger.info("[Dashboard] Opening Web Management Dashboard: %s", url)
            webbrowser.open(url)
        except Exception as e:
            logger.warning("[Dashboard] Could not auto-open browser: %s", e)

    threading.Thread(target=opener, daemon=True).start()


def run_dual_server(flask_app, host, port, ssl_ctx=None):
    try:
        from werkzeug.serving import ThreadedWSGIServer, WSGIRequestHandler

        class CustomWSGIRequestHandler(WSGIRequestHandler):
            def get_environ(self):
                env = super().get_environ()
                if isinstance(self.connection, ssl.SSLSocket):
                    env["wsgi.url_scheme"] = "https"
                return env

        class DualProtocolWSGIServer(ThreadedWSGIServer):
            def __init__(self, server_address, app_arg, tls_context=None):
                self._tls_context = tls_context
                super().__init__(
                    server_address[0],
                    server_address[1],
                    app_arg,
                    handler=CustomWSGIRequestHandler,
                )

            def process_request_thread(self, client_socket, client_address):
                active_sock = client_socket
                if self._tls_context is not None:
                    try:
                        active_sock.settimeout(2.0)
                        peek = active_sock.recv(1, socket.MSG_PEEK)
                        active_sock.settimeout(None)
                        if peek == b"\x16":
                            active_sock = self._tls_context.wrap_socket(active_sock, server_side=True)
                    except Exception:
                        try:
                            active_sock.close()
                        except Exception:
                            pass
                        return
                super().process_request_thread(active_sock, client_address)

        server = DualProtocolWSGIServer((host, port), flask_app, tls_context=ssl_ctx)
        logger.info("[Server] Companion server active on %s:%s (PID: %s). Press Ctrl+C to stop.", host, port, os.getpid())
        server.serve_forever()
    except OSError as e:
        if getattr(e, "errno", None) in (98, 10048) or "address already in use" in str(e).lower():
            open_dashboard_and_exit(port, reason=f"Port {port} is already in use by another running instance.")
        raise
    except Exception as e:
        logger.warning("[Server Warning] Dual WSGI server fallback (%s); launching standard runner.", e)
        try:
            if ssl_ctx:
                flask_app.run(host=host, port=port, ssl_context=ssl_ctx, threaded=True)
            else:
                flask_app.run(host=host, port=port, threaded=True)
        except OSError as e2:
            if getattr(e2, "errno", None) in (98, 10048) or "address already in use" in str(e2).lower():
                open_dashboard_and_exit(port, reason=f"Port {port} is already in use by another running instance.")
            raise


# =============================================================================
# Application Entrypoint
# =============================================================================

def main():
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
    logger.info(" Multi-Device Pairing: Active | 4-Digit Admin PIN: [ %s ]", runtime_state.admin_pin)
    logger.info(" Multi-Client Sync: SSE Pub/Sub broker enabled at %s://0.0.0.0:%s/events", protocol_str, server_port)
    vlc_auth_str = "password configured" if vlc_pass else "no password"
    logger.info(" VLC Proxying: Active on %s://0.0.0.0:%s/vlc/ (VLC port %s, %s)", protocol_str, server_port, vlc_port, vlc_auth_str)
    logger.info(" Local Auto-Discovery: UDP beacon active on port %s", DISCOVERY_PORT)
    logger.info(" Broadcast Policy: Stops when connected | Restarts after 3h idle")
    if selected_adapter:
        logger.info(" Selected Adapter: %s (%s) -> %s", selected_adapter["name"], selected_adapter["ip"], selected_adapter["broadcast"])
    else:
        logger.info(" Selected Adapter: All Network Interfaces (Global Broadcast)")
    logger.info(" Web Dashboard: http://localhost:%s (Localhost Only)", server_port)
    logger.info(" Mobile API Gateway: %s://0.0.0.0:%s", protocol_str, server_port)
    logger.info("=" * 60)

    NetworkDiscoveryService.start_network_monitoring()
    NetworkDiscoveryService.start_discovery_beacon(selected_adapter)
    auto_open_browser(server_port)

    run_dual_server(app, "0.0.0.0", server_port, ssl_context)


if __name__ == "__main__":
    main()
