# Thread-safe companion runtime state and device role resolution.
import hmac
import logging
import os
import re
import secrets
import threading
import time
import uuid

from server.client_presence import CLIENT_ACTIVE_TTL_SECONDS, ClientPresenceTracker
from server.event_broker import (
    wake_all_system_subscribers,
    wake_all_web_subscribers,
)

_logger = logging.getLogger("lazy_assistant")

DEFAULT_USE_HTTPS = True
DEFAULT_TOKEN = ""
DEFAULT_VLC_PORT = 8080
DEFAULT_VLC_PASSWORD = ""
QR_MAX_AGE_SECONDS = 600.0
ADMIN_PIN_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
ADMIN_PIN_LENGTH = 6
_ADMIN_PIN_RE = re.compile(r"^[A-Z0-9]{6}$")


def generate_admin_pin():
    """Generate a 6-character unambiguous uppercase alphanumeric Admin pairing code."""
    return "".join(secrets.choice(ADMIN_PIN_ALPHABET) for _ in range(ADMIN_PIN_LENGTH))


def normalize_admin_pin(raw_pin):
    return str(raw_pin or "").strip().upper()


def is_valid_admin_pin(raw_pin):
    return bool(_ADMIN_PIN_RE.match(normalize_admin_pin(raw_pin)))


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
        raw_pin = normalize_admin_pin(getattr(args, "pin", "") or env_pin or clients_init.get("admin_pin", ""))
        if not is_valid_admin_pin(raw_pin):
            if raw_pin:
                _logger.warning("[Security] Legacy/invalid Admin pairing code rejected; generating a new 6-character code.")
            raw_pin = generate_admin_pin()
            clients_init["admin_pin"] = raw_pin
            store.save_clients(clients_init)
        self.admin_pin = raw_pin

        env_vlc_port = os.environ.get("VLC_PORT")
        if args.vlc_port is not None:
            self.vlc_port = args.vlc_port
        elif env_vlc_port:
            try:
                self.vlc_port = max(1, min(65535, int(env_vlc_port)))
            except (TypeError, ValueError) as exc:
                _logger.debug("[State] Invalid VLC_PORT %r; using default: %s", env_vlc_port, exc)
                self.vlc_port = DEFAULT_VLC_PORT
        else:
            try:
                self.vlc_port = max(1, min(65535, int(settings_init.get("vlc_port") or DEFAULT_VLC_PORT)))
            except (TypeError, ValueError) as exc:
                _logger.debug("[State] Invalid saved vlc_port; using default: %s", exc)
                self.vlc_port = DEFAULT_VLC_PORT

        env_vlc_pass = os.environ.get("VLC_PASSWORD")
        if args.vlc_password is not None:
            self.vlc_password = args.vlc_password
        elif env_vlc_pass is not None:
            self.vlc_password = env_vlc_pass
        else:
            saved_pass = settings_init.get("vlc_password")
            self.vlc_password = str(saved_pass if saved_pass is not None else DEFAULT_VLC_PASSWORD)

        env_server_id = (
            os.environ.get("LAZY_ASSISTANT_SERVER_ID", "") or os.environ.get("LAZYASS_SERVER_ID", "")
        ).strip()
        saved_server_id = str(settings_init.get("server_id", "") or "").strip()
        if env_server_id:
            self.server_id = env_server_id
        elif saved_server_id:
            self.server_id = saved_server_id
        else:
            self.server_id = uuid.uuid4().hex
            settings_init["server_id"] = self.server_id
            store.save_settings(settings_init)

        self.current_active_ip = ""
        self.current_adapter_name = ""
        self.selected_adapter = None
        self.ip_changed = False
        self.new_detected_ip = ""
        self.state_version = 1
        self.is_connected = False
        self.last_connection_time = 0.0
        self.qr_cache = {"key": None, "ts": 0}
        self._presence = ClientPresenceTracker(lock=self._lock, active_ttl_seconds=CLIENT_ACTIVE_TTL_SECONDS)
        self.device_generations = {}
        self._wsgi_server = None
        self.tls_serving = False
        self.udp_discovery_listening = None
        self.shutdown_event = threading.Event()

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

    def get_discovery_identity(self):
        with self._lock:
            return {
                "server_id": self.server_id,
                "port": self.port,
                "use_https": self.active_use_https,
                "authenticated": bool(self.auth_token),
            }

    @property
    def active_clients(self):
        return self._presence.active_clients

    @active_clients.setter
    def active_clients(self, value):
        with self._lock:
            self._presence.active_clients = value

    @property
    def active_sse_clients(self):
        return self._presence.active_sse_clients

    @active_sse_clients.setter
    def active_sse_clients(self, value):
        with self._lock:
            self._presence.active_sse_clients = value

    @property
    def client_last_actions(self):
        return self._presence.client_last_actions

    @client_last_actions.setter
    def client_last_actions(self, value):
        with self._lock:
            self._presence.client_last_actions = value

    def record_client_activity(self, device_id, device_name, ip):
        self._presence.record_activity(device_id, device_name, ip)

    def find_active_device_by_ip(self, ip):
        return self._presence.find_active_by_ip(ip)

    def increment_sse_client(self, device_id, device_name, ip):
        self._presence.increment_sse_client(device_id, device_name, ip)

    def decrement_sse_client(self, device_id):
        self._presence.decrement_sse_client(device_id)

    def is_client_active(self, device_id):
        return self._presence.is_active(device_id)

    def get_client_last_seen(self, device_id):
        return self._presence.get_last_seen(device_id)

    def get_live_client_entry(self, device_id):
        return self._presence.get_live_entry(device_id)

    def get_active_clients(self):
        return self._presence.get_active_clients()

    def pop_active_client(self, device_id):
        return self._presence.pop_client(device_id)

    def record_client_action(self, device_id, action_label):
        self._presence.record_action(device_id, action_label)

    def get_client_last_action(self, device_id):
        return self._presence.get_last_action(device_id)

    def update_active_client_name(self, device_id, new_name):
        self._presence.update_name(device_id, new_name)

    def invalidate_qr_cache(self):
        with self._lock:
            self.qr_cache = {"key": None, "ts": 0}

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

    def get_or_refresh_qr_ts(self, active_ip, force_refresh=False, cert_fp=""):
        with self._lock:
            now_ms = int(time.time() * 1000)
            max_cached_age_ms = int((QR_MAX_AGE_SECONDS * 0.5) * 1000)
            key = (active_ip, self.port, self.vlc_port, self.auth_token, self.admin_pin, cert_fp)
            expired = not self.qr_cache["ts"] or (now_ms - int(self.qr_cache["ts"])) >= max_cached_age_ms
            if force_refresh or self.qr_cache["key"] != key or expired:
                self.qr_cache["key"] = key
                self.qr_cache["ts"] = now_ms
            return self.qr_cache["ts"]

    def set_tls_serving(self, enabled):
        with self._lock:
            self.tls_serving = bool(enabled)

    def is_tls_serving(self):
        with self._lock:
            return bool(self.tls_serving)

    def set_udp_discovery_listening(self, listening):
        with self._lock:
            self.udp_discovery_listening = None if listening is None else bool(listening)

    def is_udp_discovery_listening(self):
        with self._lock:
            return self.udp_discovery_listening

    def set_auth_token(self, new_token):
        with self._lock:
            self.auth_token = new_token

    def set_admin_pin(self, new_pin):
        normalized = normalize_admin_pin(new_pin)
        if not is_valid_admin_pin(normalized):
            raise ValueError("Admin pairing code must be a 6-character alphanumeric code.")
        with self._lock:
            self.admin_pin = normalized

    def set_vlc_config(self, port, password):
        with self._lock:
            self.vlc_port = max(1, min(65535, int(port)))
            self.vlc_password = str(password)

    def get_vlc_config(self):
        with self._lock:
            return self.vlc_port, self.vlc_password

    def get_master_token(self):
        with self._lock:
            return self.auth_token

    def get_pairing_config(self):
        with self._lock:
            return self.port, self.admin_pin, self.auth_token

    def get_server_runtime_snapshot(self):
        with self._lock:
            return {
                "port": self.port,
                "vlc_port": self.vlc_port,
                "auth_token": self.auth_token,
                "admin_pin": self.admin_pin,
                "server_id": self.server_id,
            }

    def get_port_config(self):
        with self._lock:
            return self.port, self.vlc_port

    def get_admin_pin(self):
        with self._lock:
            return self.admin_pin

    def get_redact_secrets(self):
        with self._lock:
            return self.auth_token, self.vlc_password, self.admin_pin

    def apply_monitored_adapter(self, adapter_dict):
        """Update active adapter from network monitor; returns (changed, shifted_from_prev_ip)."""
        if not adapter_dict:
            return False, False
        new_ip = adapter_dict.get("ip", "")
        with self._lock:
            prev_ip = self.current_active_ip
            if prev_ip and new_ip != prev_ip:
                self.ip_changed = True
                self.new_detected_ip = new_ip
                self.set_adapter(adapter_dict)
                return True, True
            if not prev_ip:
                self.set_adapter(adapter_dict)
                return True, False
        return False, False

    def dismiss_ip_alert(self):
        with self._lock:
            self.ip_changed = False

    def has_wsgi_server(self):
        with self._lock:
            return self._wsgi_server is not None

    def set_wsgi_server(self, server):
        with self._lock:
            self._wsgi_server = server

    def request_server_shutdown(self):
        with self._lock:
            srv = self._wsgi_server
            self._wsgi_server = None
        self.shutdown_event.set()
        wake_all_web_subscribers()
        wake_all_system_subscribers()
        try:
            from server.vlc_broker import vlc_event_broker
            from server.vlc_end_action import wake_vlc_end_countdown

            wake_vlc_end_countdown()
            vlc_event_broker.wake_all_subscribers()
        except (ImportError, RuntimeError, AttributeError) as exc:
            _logger.debug("[State] Failed waking VLC shutdown waiters: %s", exc)
        if srv is not None:
            for fn in (srv.shutdown, srv.server_close):
                try:
                    fn()
                except (OSError, RuntimeError, ValueError) as exc:
                    _logger.debug("[State] WSGI shutdown step failed: %s", exc)


def resolve_device_role(state_obj, snapshot_fn, device_id, provided_token="", cdata=None):
    if cdata is None:
        cdata = snapshot_fn()
    if device_id and device_id != "default_device" and device_id in cdata.get("revoked_devices", {}):
        return "guest"
    with state_obj._lock:
        master_token = state_obj.auth_token
    provided_str = str(provided_token or "")
    if master_token and provided_str and hmac.compare_digest(str(master_token), provided_str):
        return "admin"
    devs = cdata.get("devices", {})
    if device_id in devs:
        dev = devs[device_id]
        dev_token = str(dev.get("token") or "")
        if not provided_str or (dev_token and hmac.compare_digest(dev_token, provided_str)):
            return dev.get("role", "guest")
    if provided_str:
        for dev in devs.values():
            dev_token = str(dev.get("token") or "")
            if dev_token and hmac.compare_digest(dev_token, provided_str):
                return dev.get("role", "guest")
    if master_token:
        return "guest"
    return "admin"
