# Thread-safe atomic JSON configuration storage for paired clients and server settings.
import copy
import json
import logging
import os
import tempfile
import threading
import time


class ConfigStore:
    """Thread-safe JSON config persistence with mtime caching and atomic writes."""

    def __init__(
        self,
        clients_file,
        settings_file,
        default_vlc_port=8080,
        default_vlc_password="",
        fallback_dir="",
        log=None,
    ):
        self.clients_file = clients_file
        self.settings_file = settings_file
        self._default_vlc_port = default_vlc_port
        self._default_vlc_password = default_vlc_password
        self._fallback_dir = fallback_dir
        self._logger = log or logging.getLogger("lazy_assistant")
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

    def _default_settings(self):
        return {
            "selected_adapter_ip": "",
            "vlc_skipped": False,
            "vlc_port": self._default_vlc_port,
            "vlc_password": self._default_vlc_password,
            "master_token": "",
            "vlc_media_folders": [],
            "vlc_recent_media": [],
            "update_channel": "stable",
            "update_policy": "notify",
            "update_manifest_url": "",
            "update_public_key": "",
            "server_id": "",
            "guest_vlc_only": False,
            "guest_auto_expire_days": 0,
        }

    def _atomic_write_json(self, path, data, private_perms=False):
        directory = os.path.dirname(path) or self._fallback_dir or "."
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
                except OSError as exc:
                    self._logger.debug("Could not chmod %s: %s", tmp_path, exc)
            os.replace(tmp_path, path)
        except Exception:
            try:
                if os.path.exists(tmp_path):
                    os.unlink(tmp_path)
            except OSError as cleanup_exc:
                self._logger.debug("Could not remove temp file %s: %s", tmp_path, cleanup_exc)
            raise

    def _load_clients_cached_unlocked(self):
        try:
            mtime = os.path.getmtime(self.clients_file)
        except FileNotFoundError:
            return self._default_clients()
        except Exception as e:
            self._logger.warning("Could not read clients.json: %s", e)
            if self._clients_cache is not None:
                return self._clients_cache
            return self._default_clients()

        if self._clients_cache is not None and mtime == self._clients_mtime:
            return self._clients_cache

        try:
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
            self._logger.warning("Could not read clients.json: %s", e)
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
                except OSError as exc:
                    self._logger.debug("Could not stat %s after save: %s", self.clients_file, exc)
                    self._clients_mtime = time.time()
            except Exception as e:
                self._logger.warning("Could not save clients.json: %s", e)

    def update_clients(self, mutator):
        with self._clients_lock:
            data = self.load_clients()
            result = mutator(data)
            self.save_clients(data)
            return result

    def load_settings(self):
        with self._settings_lock:
            defaults = self._default_settings()
            try:
                mtime = os.path.getmtime(self.settings_file)
            except FileNotFoundError:
                return defaults
            except Exception as e:
                self._logger.warning("Could not read settings.json: %s", e)
                if self._settings_cache is not None:
                    return copy.deepcopy(self._settings_cache)
                return defaults

            if self._settings_cache is not None and mtime == self._settings_mtime:
                return copy.deepcopy(self._settings_cache)

            try:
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
                self._logger.warning("Could not read settings.json: %s", e)
                if self._settings_cache is not None:
                    return copy.deepcopy(self._settings_cache)
                return defaults

    def save_settings(self, data):
        with self._settings_lock:
            try:
                self._atomic_write_json(self.settings_file, data, private_perms=True)
                self._settings_cache = copy.deepcopy(data)
                try:
                    self._settings_mtime = os.path.getmtime(self.settings_file)
                except OSError as exc:
                    self._logger.debug("Could not stat %s after save: %s", self.settings_file, exc)
                    self._settings_mtime = time.time()
            except Exception as e:
                self._logger.warning("Could not save settings.json: %s", e)
