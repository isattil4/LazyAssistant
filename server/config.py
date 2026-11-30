# Central configuration, CLI parsing, thread-safe runtime state, and cached JSON config storage for clients and settings.
import argparse
import copy
from datetime import datetime
import json
import logging
from logging.handlers import TimedRotatingFileHandler
import os
import platform
import queue
import re
import secrets
import shutil
import subprocess
import sys
import tempfile
import threading
import time
import uuid

# =============================================================================
# Paths, Constants, Logging & CLI Configuration
# =============================================================================

_PACKAGE_DIR = os.path.dirname(os.path.abspath(__file__))
_PROJECT_ROOT = os.path.dirname(_PACKAGE_DIR)

if getattr(sys, "frozen", False):
    BASE_DIR = os.path.dirname(sys.executable)
else:
    BASE_DIR = _PROJECT_ROOT

_DEFAULT_SERVER_VERSION = "1.0.4"


def resolve_server_version(fallback=_DEFAULT_SERVER_VERSION):
    """Load the server version string from root/bundled version.json with safe fallback."""
    candidates = []
    meipass = getattr(sys, "_MEIPASS", None)
    if meipass:
        candidates.append(os.path.join(meipass, "version.json"))
    if getattr(sys, "frozen", False):
        exe_dir = os.path.dirname(sys.executable)
        candidates.append(os.path.join(exe_dir, "version.json"))
        candidates.append(os.path.join(exe_dir, "_internal", "version.json"))
    candidates.append(os.path.join(_PROJECT_ROOT, "version.json"))

    for candidate in candidates:
        if not os.path.isfile(candidate):
            continue
        try:
            with open(candidate, "r", encoding="utf-8") as fh:
                payload = json.load(fh)
            srv_ver = str((payload.get("server") or {}).get("version", "")).strip()
            if srv_ver:
                return srv_ver
        except Exception:
            pass
    return fallback


SERVER_VERSION = resolve_server_version()
API_VERSION = 1
DEFAULT_PORT = 5000
DEFAULT_TOKEN = ""
DEFAULT_USE_HTTPS = True
DEFAULT_VLC_PORT = 8080
DEFAULT_VLC_PASSWORD = ""
DISCOVERY_PORT = 5001
OS_NAME = platform.system().lower()
HOST_NAME = platform.node()
OS_PLATFORM = platform.platform()
IDLE_RESTART_THRESHOLD = int(
    os.environ.get("LAZY_ASSISTANT_IDLE_RESTART_SEC", os.environ.get("LAZYASS_IDLE_RESTART_SEC", 3 * 3600))
)
REPLAY_WINDOW_SECONDS = 300.0
CLIENT_ACTIVE_TTL_SECONDS = 120.0
CERT_RENEW_BEFORE_DAYS = 7


def parse_cli_args():
    parser = argparse.ArgumentParser(description="Lazy Assistant Universal PC Companion Server")
    parser.add_argument("--no-browser", action="store_true", help="Do not automatically launch web dashboard")
    parser.add_argument("--no-tray", action="store_true", help="Disable desktop system tray icon and run headless")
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
    parser.add_argument("--cert", default="cert.pem", help="SSL certificate file path (default: cert.pem in user data dir)")
    parser.add_argument("--keyfile", default="key.pem", help="SSL private key file path (default: key.pem in user data dir)")
    parser.add_argument("--data-dir", default="", help="Override user data directory for settings, paired clients, certs, and logs")
    parser.add_argument("--vlc-port", type=int, default=None, help="VLC media player HTTP port (default: 8080)")
    parser.add_argument("--vlc-password", "--vlc-pass", default=None, help="VLC media player HTTP password")
    parsed, _ = parser.parse_known_args()
    parsed.port = max(1, min(65535, int(parsed.port)))
    if parsed.vlc_port is not None:
        parsed.vlc_port = max(1, min(65535, int(parsed.vlc_port)))
    return parsed


cli_args = parse_cli_args()


def get_user_data_dir(app_name="LazyAssistant", os_name=None, env=None, explicit_dir=None):
    """Resolve the OS-standard per-user data directory for mutable server state."""
    env = os.environ if env is None else env
    override = (
        explicit_dir
        or env.get("LAZY_ASSISTANT_DATA_DIR")
        or env.get("LAZYASS_DATA_DIR")
        or ""
    ).strip()
    if override:
        return os.path.abspath(os.path.expanduser(override))

    plat = (platform.system() if os_name is None else os_name).lower()
    home = os.path.expanduser("~")
    if "windows" in plat or (os_name is None and os.name == "nt"):
        base = env.get("LOCALAPPDATA") or env.get("APPDATA") or os.path.join(home, "AppData", "Local")
        return os.path.join(base, app_name)
    if "darwin" in plat:
        return os.path.join(home, "Library", "Application Support", app_name)
    xdg_data = env.get("XDG_DATA_HOME") or os.path.join(home, ".local", "share")
    return os.path.join(xdg_data, "lazy-assistant")


def _resolve_writable_data_dir():
    candidate = get_user_data_dir(explicit_dir=getattr(cli_args, "data_dir", ""))
    try:
        os.makedirs(candidate, exist_ok=True)
        return candidate
    except OSError:
        return BASE_DIR


USER_DATA_DIR = _resolve_writable_data_dir()
CLIENTS_FILE = os.path.join(USER_DATA_DIR, "clients.json")
SETTINGS_FILE = os.path.join(USER_DATA_DIR, "settings.json")
CERT_FILE = os.path.join(USER_DATA_DIR, "cert.pem")
KEY_FILE = os.path.join(USER_DATA_DIR, "key.pem")
LOG_FILE = os.path.join(USER_DATA_DIR, "lazy_assistant_server.log")
LOG_RETENTION_DAYS = 30
_LOG_LINE_TS_RE = re.compile(r"^(\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2})")


def prune_old_server_logs(log_dir, retention_days=LOG_RETENTION_DAYS, now_ts=None):
    """Remove rotated server logs and in-file log entries older than retention_days (default 30 days)."""
    if not log_dir or not os.path.isdir(log_dir):
        return 0
    now = time.time() if now_ts is None else float(now_ts)
    cutoff = now - (max(1, int(retention_days)) * 86400.0)
    removed_files = 0

    try:
        entries = os.listdir(log_dir)
    except OSError:
        entries = []

    for name in entries:
        if not name.startswith("lazy_assistant_server.log."):
            continue
        full_path = os.path.join(log_dir, name)
        if not os.path.isfile(full_path):
            continue
        try:
            if os.path.getmtime(full_path) < cutoff:
                os.unlink(full_path)
                removed_files += 1
        except OSError:
            pass

    active_log = os.path.join(log_dir, "lazy_assistant_server.log")
    if os.path.isfile(active_log):
        try:
            file_mtime = os.path.getmtime(active_log)
            with open(active_log, "r", encoding="utf-8", errors="replace") as f:
                lines = f.readlines()

            kept = []
            keep_continuation = file_mtime >= cutoff
            dropped_any = False
            for line in lines:
                match = _LOG_LINE_TS_RE.match(line)
                if match:
                    try:
                        entry_ts = datetime.strptime(match.group(1), "%Y-%m-%d %H:%M:%S").timestamp()
                        keep_continuation = entry_ts >= cutoff
                    except ValueError:
                        pass
                if keep_continuation:
                    kept.append(line)
                else:
                    dropped_any = True

            if dropped_any:
                fd, tmp_path = tempfile.mkstemp(prefix=".log_prune_", dir=log_dir)
                try:
                    with os.fdopen(fd, "w", encoding="utf-8") as out_f:
                        out_f.writelines(kept)
                    os.replace(tmp_path, active_log)
                except Exception:
                    try:
                        if os.path.exists(tmp_path):
                            os.unlink(tmp_path)
                    except OSError:
                        pass
        except OSError:
            pass

    return removed_files


def setup_logging(log_dir):
    log = logging.getLogger("lazy_assistant")
    if log.handlers:
        return log
    log.setLevel(logging.INFO)
    log.propagate = False
    formatter = logging.Formatter("%(asctime)s [%(levelname)s] %(message)s", datefmt="%H:%M:%S")

    try:
        os.makedirs(log_dir, exist_ok=True)
        prune_old_server_logs(log_dir, retention_days=LOG_RETENTION_DAYS)
        file_handler = TimedRotatingFileHandler(
            os.path.join(log_dir, "lazy_assistant_server.log"),
            when="D",
            interval=1,
            backupCount=LOG_RETENTION_DAYS,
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


logger = setup_logging(USER_DATA_DIR)


def _copy_file_atomic(src, dst, private_perms=False):
    target_dir = os.path.dirname(dst)
    os.makedirs(target_dir, exist_ok=True)
    fd, tmp_path = tempfile.mkstemp(prefix=".mig_", dir=target_dir)
    try:
        with os.fdopen(fd, "wb") as out_f:
            with open(src, "rb") as in_f:
                shutil.copyfileobj(in_f, out_f)
            out_f.flush()
            os.fsync(out_f.fileno())
        if private_perms and os.name == "posix":
            try:
                os.chmod(tmp_path, 0o600)
            except Exception:
                pass
        os.replace(tmp_path, dst)
    except Exception:
        try:
            if os.path.exists(tmp_path):
                os.unlink(tmp_path)
        except Exception:
            pass
        raise


def migrate_legacy_user_files(legacy_dir=BASE_DIR, target_dir=USER_DATA_DIR, remove_legacy=None):
    """One-time migration of mutable state from legacy binary directory to OS user data directory."""
    if not legacy_dir or not target_dir:
        return []
    if os.path.abspath(legacy_dir) == os.path.abspath(target_dir):
        return []
    if remove_legacy is None:
        remove_legacy = getattr(sys, "frozen", False)

    migrated = []
    os.makedirs(target_dir, exist_ok=True)

    # Single JSON config files
    for filename, is_private in (("settings.json", False), ("clients.json", True)):
        src = os.path.join(legacy_dir, filename)
        dst = os.path.join(target_dir, filename)
        if os.path.isfile(src) and not os.path.exists(dst):
            try:
                _copy_file_atomic(src, dst, private_perms=is_private)
                migrated.append(filename)
                if remove_legacy:
                    try:
                        os.unlink(src)
                    except OSError:
                        pass
            except Exception as e:
                logger.warning("[Migration] Could not migrate %s to %s: %s", src, target_dir, e)

    # Migrate TLS cert.pem + key.pem together as an atomic pair
    src_cert = os.path.join(legacy_dir, "cert.pem")
    src_key = os.path.join(legacy_dir, "key.pem")
    dst_cert = os.path.join(target_dir, "cert.pem")
    dst_key = os.path.join(target_dir, "key.pem")
    if (
        os.path.isfile(src_cert)
        and os.path.isfile(src_key)
        and not os.path.exists(dst_cert)
        and not os.path.exists(dst_key)
    ):
        try:
            _copy_file_atomic(src_key, dst_key, private_perms=True)
            _copy_file_atomic(src_cert, dst_cert, private_perms=False)
            migrated.extend(["cert.pem", "key.pem"])
            if remove_legacy:
                for p in (src_cert, src_key):
                    try:
                        os.unlink(p)
                    except OSError:
                        pass
        except Exception as e:
            for p in (dst_cert, dst_key):
                try:
                    if os.path.exists(p):
                        os.unlink(p)
                except OSError:
                    pass
            logger.warning("[Migration] Could not migrate TLS certificate pair to %s: %s", target_dir, e)

    if migrated:
        logger.info("[Migration] Migrated %s from %s -> %s", ", ".join(migrated), legacy_dir, target_dir)
    return migrated


migrate_legacy_user_files()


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


# =============================================================================
# Atomic & Cached Configuration Store (clients.json & settings.json)
# =============================================================================

class ConfigStore:
    """Thread-safe JSON config persistence with mtime caching and atomic writes."""

    def __init__(self, clients_file, settings_file):
        self.clients_file = clients_file
        self.settings_file = settings_file
        self._clients_lock = threading.RLock()
        self._settings_lock = threading.RLock()
        self._clients_cache = None
        self._clients_mtime = None
        self._clients_revision = 0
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
            "vlc_media_folders": [],
            "vlc_recent_media": [],
            "update_channel": "stable",
            "update_policy": "notify",
            "update_manifest_url": "",
            "update_public_key": "",
            "server_id": "",
        }

    @staticmethod
    def _atomic_write_json(path, data, private_perms=False):
        directory = os.path.dirname(path) or USER_DATA_DIR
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

    def _load_clients_cached_unlocked(self):
        if os.path.exists(self.clients_file):
            try:
                mtime = os.path.getmtime(self.clients_file)
                if self._clients_cache is not None and mtime == self._clients_mtime:
                    return self._clients_cache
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
                self._clients_revision += 1
                return self._clients_cache
            except Exception as e:
                logger.warning("Could not read clients.json: %s", e)
                if self._clients_cache is not None:
                    return self._clients_cache
        return self._default_clients()

    def get_clients_snapshot(self):
        with self._clients_lock:
            return self._load_clients_cached_unlocked()

    def get_clients_revision(self):
        with self._clients_lock:
            self._load_clients_cached_unlocked()
            return self._clients_revision

    def load_clients(self):
        with self._clients_lock:
            return copy.deepcopy(self._load_clients_cached_unlocked())

    def save_clients(self, data):
        with self._clients_lock:
            try:
                self._atomic_write_json(self.clients_file, data, private_perms=True)
                self._clients_cache = copy.deepcopy(data)
                self._clients_revision += 1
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


def get_clients_snapshot():
    return config_store.get_clients_snapshot()


def get_clients_revision():
    return config_store.get_clients_revision()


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

_web_subscribers_lock = threading.Lock()
_web_event_subscribers = []


def notify_web_subscribers(event_type="state_changed", payload=None):
    msg_text = json.dumps(
        {
            "event": event_type,
            "data": payload if payload is not None else {},
            "timestamp": time.time(),
        }
    )
    with _web_subscribers_lock:
        stale = []
        for q in _web_event_subscribers:
            try:
                q.put_nowait(msg_text)
            except queue.Full:
                try:
                    q.get_nowait()
                    q.put_nowait(msg_text)
                except Exception:
                    pass
            except Exception:
                stale.append(q)
        for sq in stale:
            if sq in _web_event_subscribers:
                _web_event_subscribers.remove(sq)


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
        self._discovery_burst_until = 0.0
        self.qr_cache = {"key": None, "ts": 0}
        self.active_clients = {}
        self.active_sse_clients = {}
        self.device_generations = {}
        self._wsgi_server = None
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

    def check_idle_and_reset_beacon(self, threshold_sec):
        with self._lock:
            if self.is_connected and self.last_connection_time > 0:
                idle_duration = time.time() - self.last_connection_time
                if idle_duration >= threshold_sec:
                    self.is_connected = False
                    return True, idle_duration
            return self.is_connected, 0.0

    def trigger_discovery_burst(self, duration_sec=20.0):
        with self._lock:
            self._discovery_burst_until = max(self._discovery_burst_until, time.time() + float(duration_sec))

    def is_discovery_burst_active(self, now=None):
        ts = time.time() if now is None else float(now)
        with self._lock:
            return ts < self._discovery_burst_until

    def is_beacon_suppressed(self, now=None):
        ts = time.time() if now is None else float(now)
        with self._lock:
            return bool(self.is_connected and ts >= self._discovery_burst_until)

    def get_discovery_identity(self):
        with self._lock:
            return {
                "server_id": self.server_id,
                "port": self.port,
                "use_https": self.active_use_https,
                "authenticated": bool(self.auth_token),
            }

    def record_client_activity(self, device_id, device_name, ip):
        now = time.time()
        changed = False
        with self._lock:
            prev_active = set(self.active_clients.keys())
            existing = self.active_clients.get(device_id, {})
            resolved_name = device_name or existing.get("name") or ip or "Unknown"
            resolved_ip = ip or existing.get("ip") or ""
            is_new = device_id not in existing or existing.get("ip") != resolved_ip or existing.get("name") != resolved_name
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
            changed = is_new or set(self.active_clients.keys()) != prev_active
        if changed:
            notify_web_subscribers("client_activity", {"device_id": device_id})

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
        notify_web_subscribers("client_activity", {"device_id": device_id, "sse": "connected"})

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
        notify_web_subscribers("client_activity", {"device_id": device_id, "sse": "disconnected"})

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

    def set_wsgi_server(self, server):
        with self._lock:
            self._wsgi_server = server

    def request_server_shutdown(self):
        with self._lock:
            srv = self._wsgi_server
            self._wsgi_server = None
        self.shutdown_event.set()
        if srv is not None:
            try:
                srv.shutdown()
            except Exception:
                pass
            try:
                srv.server_close()
            except Exception:
                pass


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
    if event_type in ("client_paired", "client_revoked", "token_rotated"):
        notify_web_subscribers(event_type, payload)
    return version


def record_client_activity(device_id, device_name, ip):
    runtime_state.record_client_activity(device_id, device_name, ip)


def get_active_clients():
    return runtime_state.get_active_clients()


def get_device_role(device_id, provided_token="", cdata=None):
    if cdata is None:
        cdata = get_clients_snapshot()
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
