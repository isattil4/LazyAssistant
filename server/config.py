# Central configuration, CLI parsing, thread-safe runtime state, and cached JSON config storage for clients and settings.
import argparse
from datetime import datetime
import json
import logging
from logging.handlers import TimedRotatingFileHandler
import os
import platform
import re
import subprocess
import sys
import tempfile
import time

from server.config_store import ConfigStore  # noqa: F401
from server.event_broker import (  # noqa: F401
    _subscribers_lock,
    _system_event_subscribers,
    _web_event_subscribers,
    _web_subscribers_lock,
    broadcast_system_event,
    notify_web_subscribers,
    register_state_version_provider,
    subscribe_system,
    subscribe_web,
    unsubscribe_system,
    unsubscribe_web,
)
from server.runtime_state import (  # noqa: F401
    CLIENT_ACTIVE_TTL_SECONDS,
    DEFAULT_TOKEN,
    DEFAULT_USE_HTTPS,
    DEFAULT_VLC_PASSWORD,
    DEFAULT_VLC_PORT,
    QR_MAX_AGE_SECONDS,
    RuntimeState,
    resolve_device_role,
)

# =============================================================================
# Paths, Constants, Logging & CLI Configuration
# =============================================================================

_PACKAGE_DIR = os.path.dirname(os.path.abspath(__file__))
_PROJECT_ROOT = os.path.dirname(_PACKAGE_DIR)
BASE_DIR = os.path.dirname(sys.executable) if getattr(sys, "frozen", False) else _PROJECT_ROOT

_DEFAULT_SERVER_VERSION = "1.2.5"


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
        except (OSError, json.JSONDecodeError, TypeError, ValueError) as exc:
            logging.getLogger("lazy_assistant").debug("[Config] Failed reading %s: %s", candidate, exc)
    return fallback


SERVER_VERSION = resolve_server_version()
API_VERSION = 1
DEFAULT_PORT = 5000
DISCOVERY_PORT = 5001
OS_NAME = platform.system().lower()
HOST_NAME = platform.node()
OS_PLATFORM = platform.platform()
REPLAY_WINDOW_SECONDS = 120.0
CERT_RENEW_BEFORE_DAYS = 7


def parse_cli_args():
    parser = argparse.ArgumentParser(description="Lazy Assistant Universal PC Companion Server")
    parser.add_argument("--no-browser", action="store_true", help="Do not automatically launch web dashboard")
    parser.add_argument("--no-tray", action="store_true", help="Disable desktop system tray icon and run headless")
    parser.add_argument("--token", "-t", default="", help="Authentication token for HMAC-SHA256 request signing")
    parser.add_argument("--pin", default="", help="6-character alphanumeric Admin pairing code (defaults to auto-generated or clients.json)")
    parser.add_argument(
        "--port",
        "-p",
        type=int,
        default=int(os.environ.get("LAZY_ASSISTANT_PORT", os.environ.get("LAZYASS_PORT", DEFAULT_PORT))),
        help="Server port (default: 5000)",
    )
    parser.add_argument("--adapter", "-a", default="", help="Preferred network adapter name, IP, or index")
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


def _is_dir_writable(path):
    try:
        os.makedirs(path, exist_ok=True)
        probe_fd, probe_path = tempfile.mkstemp(prefix=".write_probe_", dir=path)
        os.close(probe_fd)
        os.unlink(probe_path)
        return True
    except OSError:
        return False


def _resolve_writable_data_dir():
    candidate = get_user_data_dir(explicit_dir=getattr(cli_args, "data_dir", ""))
    if _is_dir_writable(candidate):
        return candidate
    if _is_dir_writable(BASE_DIR):
        return BASE_DIR
    temp_fallback = os.path.join(tempfile.gettempdir(), "LazyAssistant")
    try:
        os.makedirs(temp_fallback, exist_ok=True)
    except OSError:
        pass
    return temp_fallback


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
                except OSError as exc:
                    logging.getLogger("lazy_assistant").debug("[Config] Failed replacing pruned log: %s", exc)
                    try:
                        if os.path.exists(tmp_path):
                            os.unlink(tmp_path)
                    except OSError as cleanup_exc:
                        logging.getLogger("lazy_assistant").debug("[Config] Failed cleaning temp log: %s", cleanup_exc)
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
    except OSError as exc:
        logging.getLogger("lazy_assistant").debug("[Config] File log handler setup failed: %s", exc)

    if sys.stdout is not None:
        try:
            stream_handler = logging.StreamHandler(sys.stdout)
            stream_handler.setFormatter(formatter)
            log.addHandler(stream_handler)
        except (OSError, ValueError) as exc:
            logging.getLogger("lazy_assistant").debug("[Config] Stream log handler setup failed: %s", exc)

    if not log.handlers:
        log.addHandler(logging.NullHandler())
    return log


logger = setup_logging(USER_DATA_DIR)


def _subprocess_kwargs():
    """Return platform-specific subprocess kwargs (suppresses console flash in --noconsole .exe builds)."""
    if "windows" in OS_NAME:
        return {"creationflags": getattr(subprocess, "CREATE_NO_WINDOW", 0x08000000)}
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
# Atomic & Cached Configuration Store & Thread-Safe Runtime State
# =============================================================================

config_store = ConfigStore(
    CLIENTS_FILE,
    SETTINGS_FILE,
    default_vlc_port=DEFAULT_VLC_PORT,
    default_vlc_password=DEFAULT_VLC_PASSWORD,
    fallback_dir=USER_DATA_DIR,
    log=logger,
)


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


runtime_state = RuntimeState(cli_args, config_store)
register_state_version_provider(runtime_state.next_state_version)


def next_state_version():
    return runtime_state.next_state_version()


def record_client_activity(device_id, device_name, ip):
    runtime_state.record_client_activity(device_id, device_name, ip)


def get_active_clients():
    return runtime_state.get_active_clients()


def get_device_role(device_id, provided_token="", cdata=None):
    return resolve_device_role(runtime_state, get_clients_snapshot, device_id, provided_token, cdata)
