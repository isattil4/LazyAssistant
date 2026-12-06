# Signed latest.json release manifest verification, semantic version comparison, and offline-safe background update checker.
import hashlib
import hmac
import json
import os
import platform
import re
import ssl
import subprocess
import sys
import tempfile
import threading
import time
import urllib.error
import urllib.request

from server.config import (
    API_VERSION,
    SERVER_VERSION,
    load_settings,
    logger,
    notify_web_subscribers,
    runtime_state,
    save_settings,
)
from server.ed25519_pure import (  # noqa: F401
    _ED25519_B,
    _ED25519_L,
    _decode_key_or_sig_bytes,
    _ed25519_verify_pure,
    _ed_encode_point,
    _ed_scalarmult,
    _load_ed25519_public_bytes,
)

# Configurable default release feed & embedded Ed25519 verifying key.
# Distributors shipping public builds should embed their release Ed25519 public key here
# (or override via LAZY_ASSISTANT_UPDATE_URL / LAZY_ASSISTANT_UPDATE_PUBKEY / settings.json).
DEFAULT_UPDATE_MANIFEST_URL = "https://raw.githubusercontent.com/isattil4/LazyAssistant_Updates/main/latest.json"
DEFAULT_UPDATE_PUBLIC_KEY_B64 = "Js1Au2lDjquldU9+N+42EcIvchEEax2cNjuSuUuuHiw="
DEFAULT_RELEASES_REPO_URL = "https://github.com/isattil4/LazyAssistant_Updates"

DEFAULT_CHECK_INTERVAL_SECONDS = 24 * 60 * 60
DEFAULT_REQUEST_TIMEOUT_SECONDS = 4.0
VALID_CHANNELS = ("stable", "beta")
VALID_POLICIES = ("notify", "manual")

_GITHUB_REPO_RE = re.compile(r"^(https://github\.com/[^/]+/[^/]+)(?:/.*)?$", re.IGNORECASE)
_SEMVER_RE = re.compile(
    r"^\s*v?(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.-]+))?(?:\+[0-9A-Za-z.-]+)?\s*$"
)


def parse_semver(version_str):
    """Parse a semantic version string into ((major, minor, patch), prerelease_tuple)."""
    if not isinstance(version_str, str):
        raise ValueError("Version must be a string")
    match = _SEMVER_RE.match(version_str)
    if not match:
        raise ValueError(f"Invalid semantic version: {version_str!r}")
    core = (int(match.group(1)), int(match.group(2)), int(match.group(3)))
    pre_raw = match.group(4)
    if not pre_raw:
        return core, None
    pre_parts = [
        (0, int(part)) if part.isdigit() else (1, part.lower())
        for part in pre_raw.split(".")
    ]
    return core, tuple(pre_parts)


def is_newer_version(candidate_version, current_version=SERVER_VERSION):
    """Return True strictly when candidate_version > current_version (rejects downgrades and equal builds)."""
    cand_core, cand_pre = parse_semver(candidate_version)
    curr_core, curr_pre = parse_semver(current_version)
    if cand_core != curr_core:
        return cand_core > curr_core
    if cand_pre is None and curr_pre is None:
        return False
    if cand_pre is None:
        return True
    if curr_pre is None:
        return False
    return cand_pre > curr_pre


def canonical_manifest_bytes(manifest_dict):
    """Serialize manifest deterministically excluding signature fields for Ed25519 signing/verification."""
    if not isinstance(manifest_dict, dict):
        raise ValueError("Manifest must be a JSON object")
    stripped = {
        k: v
        for k, v in manifest_dict.items()
        if k not in ("signature", "sig")
    }
    return json.dumps(stripped, sort_keys=True, separators=(",", ":"), ensure_ascii=False).encode("utf-8")


def verify_manifest_signature(manifest_dict, public_key_str):
    """Verify Ed25519 signature over canonical_manifest_bytes(manifest_dict). Raises ValueError on failure."""
    if not isinstance(manifest_dict, dict):
        raise ValueError("Update manifest must be a JSON object")
    sig_raw = manifest_dict.get("signature") or manifest_dict.get("sig") or ""
    if not isinstance(sig_raw, str) or not sig_raw.strip():
        raise ValueError("Update manifest missing required Ed25519 signature")

    pub_bytes = _load_ed25519_public_bytes(public_key_str)
    sig_bytes = _decode_key_or_sig_bytes(sig_raw)
    if len(sig_bytes) != 64:
        raise ValueError("Invalid Ed25519 signature length")

    payload_bytes = canonical_manifest_bytes(manifest_dict)
    try:
        from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PublicKey

        pub_key = Ed25519PublicKey.from_public_bytes(pub_bytes)
        pub_key.verify(sig_bytes, payload_bytes)
    except ImportError:
        try:
            _ed25519_verify_pure(pub_bytes, sig_bytes, payload_bytes)
        except Exception as exc:
            raise ValueError(f"Manifest Ed25519 signature verification failed: {exc}") from exc
    except Exception as exc:
        raise ValueError(f"Manifest Ed25519 signature verification failed: {exc}") from exc


def verify_artifact_sha256(file_path, expected_sha256_hex):
    """Stream-hash a downloaded update archive/installer and verify it matches expected SHA-256 hex digest."""
    expected = (expected_sha256_hex or "").strip().lower()
    if not re.fullmatch(r"[0-9a-f]{64}", expected):
        raise ValueError("Artifact metadata missing valid 64-char SHA-256 digest")
    digest = hashlib.sha256()
    with open(file_path, "rb") as f:
        while True:
            chunk = f.read(65536)
            if not chunk:
                break
            digest.update(chunk)
    actual = digest.hexdigest().lower()
    if not hmac.compare_digest(actual, expected):
        raise ValueError(f"SHA-256 mismatch: expected {expected}, got {actual}")
    return actual


def get_platform_artifact_key():
    """Map runtime OS and CPU architecture to latest.json artifacts map key."""
    if sys.platform.startswith("win"):
        return "win-x64"
    if sys.platform == "darwin":
        machine = platform.machine().lower()
        return "macos-arm64" if machine in ("arm64", "aarch64") else "macos-x64"
    return "linux-x64"


def _resolve_release_asset_url(raw_url, version, extension, asset_filename, error_label):
    """Resolve a signed manifest URL to a direct HTTPS binary asset URL when hosted on GitHub."""
    cleaned = str(raw_url or "").strip()
    if cleaned and not cleaned.lower().startswith("https://"):
        raise ValueError(f"{error_label} must use HTTPS")
    clean_ver = str(version or "").strip().lstrip("vV")
    path_only = cleaned.split("?", 1)[0].split("#", 1)[0]
    if path_only.lower().endswith(extension):
        return cleaned
    if clean_ver:
        other_ext = ".apk" if extension == ".exe" else ".exe"
        match = _GITHUB_REPO_RE.match(path_only)
        if match:
            repo_base = match.group(1)
            if (
                repo_base.lower() == DEFAULT_RELEASES_REPO_URL.lower()
                or "/releases/" in path_only.lower()
                or path_only.lower().endswith(other_ext)
            ):
                return f"{repo_base}/releases/download/v{clean_ver}/{asset_filename}"
        if not cleaned or path_only.lower().endswith(other_ext):
            return f"{DEFAULT_RELEASES_REPO_URL}/releases/download/v{clean_ver}/{asset_filename}"
    return cleaned


def _resolve_windows_exe_url(raw_url, version):
    return _resolve_release_asset_url(
        raw_url=raw_url,
        version=version,
        extension=".exe",
        asset_filename="LazyAssistantSetup.exe",
        error_label="Artifact download URL",
    )


def _resolve_android_apk_url(raw_url, version):
    clean_ver = str(version or "").strip().lstrip("vV")
    return _resolve_release_asset_url(
        raw_url=raw_url,
        version=clean_ver,
        extension=".apk",
        asset_filename=f"LazyAssistant-v{clean_ver}.apk" if clean_ver else "LazyAssistant.apk",
        error_label="Android download URL",
    )


class UpdateChecker:
    """Thread-safe signed release manifest checker with periodic background checks and offline tolerance."""

    def __init__(self, current_version=SERVER_VERSION):
        self._lock = threading.RLock()
        self._install_lock = threading.Lock()
        self._current_version = current_version
        self._status = "unconfigured"
        self._last_checked_at = None
        self._available_update = None
        self._error = None
        self._install_status = "idle"
        self._install_error = None
        self._monitor_started = False

    def _resolve_config(self):
        st = load_settings()
        manifest_url = (
            os.environ.get("LAZY_ASSISTANT_UPDATE_URL")
            or st.get("update_manifest_url")
            or DEFAULT_UPDATE_MANIFEST_URL
            or ""
        ).strip()
        public_key = (
            os.environ.get("LAZY_ASSISTANT_UPDATE_PUBKEY")
            or st.get("update_public_key")
            or DEFAULT_UPDATE_PUBLIC_KEY_B64
            or ""
        ).strip()
        channel = str(st.get("update_channel", "stable") or "stable").strip().lower()
        if channel not in VALID_CHANNELS:
            channel = "stable"
        policy = str(st.get("update_policy", "notify") or "notify").strip().lower()
        if policy not in VALID_POLICIES:
            policy = "notify"
        return manifest_url, public_key, channel, policy

    def configure(self, channel=None, policy=None, manifest_url=None, public_key=None):
        st = load_settings()
        if channel is not None:
            ch = str(channel).strip().lower()
            if ch not in VALID_CHANNELS:
                raise ValueError(f"Invalid update channel {channel!r}; expected one of {VALID_CHANNELS}")
            st["update_channel"] = ch
        if policy is not None:
            pol = str(policy).strip().lower()
            if pol not in VALID_POLICIES:
                raise ValueError(f"Invalid update policy {policy!r}; expected one of {VALID_POLICIES}")
            st["update_policy"] = pol
        if manifest_url is not None:
            cleaned_url = str(manifest_url).strip()
            if cleaned_url and not cleaned_url.lower().startswith("https://"):
                raise ValueError("Update manifest URL must use HTTPS")
            st["update_manifest_url"] = cleaned_url
        if public_key is not None:
            cleaned_key = str(public_key).strip()
            if cleaned_key:
                _load_ed25519_public_bytes(cleaned_key)
            st["update_public_key"] = cleaned_key
        save_settings(st)

        resolved_url, resolved_key, _, _ = self._resolve_config()
        with self._lock:
            if not resolved_url or not resolved_key:
                self._status = "unconfigured"
                self._available_update = None
                self._error = None
        snap = self.get_status()
        notify_web_subscribers("update_status_changed", snap)
        return snap

    def get_status(self):
        manifest_url, public_key, channel, policy = self._resolve_config()
        with self._lock:
            status = self._status
            if not manifest_url or not public_key:
                if status not in ("checking", "error"):
                    status = "unconfigured"
            return {
                "current_version": self._current_version,
                "api_version": API_VERSION,
                "channel": channel,
                "policy": policy,
                "manifest_url": manifest_url,
                "public_key": public_key,
                "has_public_key": bool(public_key),
                "platform_key": get_platform_artifact_key(),
                "status": status,
                "last_checked_at": self._last_checked_at,
                "update_available": self._available_update is not None,
                "available_update": dict(self._available_update) if self._available_update else None,
                "error": self._error,
                "install_status": self._install_status,
                "install_error": self._install_error,
            }

    def get_mobile_update_summary(self):
        with self._lock:
            if not self._available_update:
                return None
            avail = self._available_update
            android_url = avail.get("android_url") or ""
            return {
                "version": avail["version"],
                "channel": avail["channel"],
                "published_at": avail.get("published_at", ""),
                "release_notes": avail.get("release_notes", ""),
                "min_android_version_code": avail.get("min_android_version_code"),
                "url": android_url or avail.get("artifact_url", ""),
                "android_url": android_url,
                "exe_url": avail.get("artifact_url", "") if avail.get("platform_key") == "win-x64" else "",
            }

    def check_for_updates(self, force=False, timeout=DEFAULT_REQUEST_TIMEOUT_SECONDS, fetcher=None):
        manifest_url, public_key, channel, _policy = self._resolve_config()
        if not manifest_url or not public_key:
            with self._lock:
                self._status = "unconfigured"
                self._available_update = None
                self._error = (
                    "Configure manifest URL and Ed25519 public key to enable signed update checks."
                )
            return self.get_status()

        with self._lock:
            if (
                not force
                and self._last_checked_at is not None
                and (time.time() - self._last_checked_at) < 300.0
                and self._status in ("up_to_date", "update_available")
            ):
                return self.get_status()
            self._status = "checking"
            self._error = None

        try:
            raw_bytes = self._fetch_manifest_bytes(manifest_url, timeout=timeout, fetcher=fetcher)
            manifest = json.loads(raw_bytes.decode("utf-8"))
            snap = self._process_manifest(manifest, public_key=public_key, configured_channel=channel)
        except (urllib.error.URLError, TimeoutError, OSError) as net_err:
            with self._lock:
                self._status = "offline"
                self._last_checked_at = time.time()
                self._error = f"Offline or manifest unreachable: {net_err}"
            logger.debug("[Updates] Offline-safe check skipped (%s)", net_err)
            snap = self.get_status()
        except Exception as err:
            with self._lock:
                self._status = "error"
                self._last_checked_at = time.time()
                self._available_update = None
                self._error = str(err)
            logger.warning("[Updates] Update verification failed: %s", err)
            snap = self.get_status()

        notify_web_subscribers("update_status_changed", snap)
        return snap

    @staticmethod
    def _fetch_manifest_bytes(manifest_url, timeout=DEFAULT_REQUEST_TIMEOUT_SECONDS, fetcher=None):
        if fetcher is not None:
            return fetcher(manifest_url, timeout)
        if not manifest_url.lower().startswith("https://"):
            raise ValueError("Update manifest URL must use HTTPS")
        req = urllib.request.Request(
            manifest_url,
            headers={"Accept": "application/json", "User-Agent": f"LazyAssistantServer/{SERVER_VERSION}"},
        )
        ctx = ssl.create_default_context()
        with urllib.request.urlopen(req, timeout=timeout, context=ctx) as resp:
            return resp.read(512 * 1024)

    def _set_up_to_date(self):
        with self._lock:
            self._status = "up_to_date"
            self._last_checked_at = time.time()
            self._available_update = None
            self._error = None
        return self.get_status()

    def _process_manifest(self, manifest, public_key, configured_channel):
        verify_manifest_signature(manifest, public_key)

        release_channel = str(manifest.get("channel", "stable") or "stable").strip().lower()
        if configured_channel == "stable" and release_channel != "stable":
            return self._set_up_to_date()

        candidate_version = str(manifest.get("version", "") or "").strip()
        if not candidate_version:
            raise ValueError("Update manifest missing 'version' field")

        if not is_newer_version(candidate_version, self._current_version):
            return self._set_up_to_date()

        plat_key = get_platform_artifact_key()
        artifacts = manifest.get("artifacts")
        if not isinstance(artifacts, dict):
            if plat_key != "win-x64":
                raise ValueError("Update manifest missing 'artifacts' object")
            artifacts = {}

        artifact = artifacts.get(plat_key) or (artifacts.get("windows") if plat_key == "win-x64" else None)
        artifact_url = ""
        artifact_sha256 = ""
        if isinstance(artifact, dict):
            artifact_url = str(artifact.get("url", "") or "").strip()
            artifact_sha256 = str(artifact.get("sha256", "") or "").strip().lower()
            if artifact_url and not artifact_url.lower().startswith("https://"):
                raise ValueError("Artifact download URL must use HTTPS")
            if artifact_sha256 and not re.fullmatch(r"[0-9a-f]{64}", artifact_sha256):
                raise ValueError("Artifact sha256 must be a 64-char hex digest")
        if plat_key == "win-x64":
            artifact_url = _resolve_windows_exe_url(artifact_url, candidate_version)

        android_obj = manifest.get("android") if isinstance(manifest.get("android"), dict) else {}
        android_ver = str(android_obj.get("versionName", "") or candidate_version).strip()
        android_url = _resolve_android_apk_url(android_obj.get("url", ""), android_ver)

        update_entry = {
            "version": candidate_version,
            "api_version": manifest.get("api_version", API_VERSION),
            "min_android_version_code": manifest.get("min_android_version_code"),
            "channel": release_channel,
            "published_at": str(manifest.get("published_at", "") or ""),
            "release_notes": str(manifest.get("release_notes", "") or ""),
            "platform_key": plat_key,
            "artifact_url": artifact_url,
            "artifact_sha256": artifact_sha256,
            "android_url": android_url,
        }
        with self._lock:
            self._status = "update_available"
            self._last_checked_at = time.time()
            self._available_update = update_entry
            self._error = None
        logger.info("[Updates] Verified update available: v%s (%s)", candidate_version, release_channel)
        return self.get_status()

    def start_background_monitor(self, initial_delay_sec=15.0, interval_sec=DEFAULT_CHECK_INTERVAL_SECONDS):
        with self._lock:
            if self._monitor_started:
                return
            self._monitor_started = True

        def _worker():
            if runtime_state.shutdown_event.wait(timeout=initial_delay_sec):
                return
            while not runtime_state.shutdown_event.is_set():
                try:
                    manifest_url, public_key, _, policy = self._resolve_config()
                    if manifest_url and public_key and policy != "manual":
                        self.check_for_updates(force=True)
                except Exception:
                    pass
                if runtime_state.shutdown_event.wait(timeout=interval_sec):
                    break

        threading.Thread(target=_worker, daemon=True, name="UpdateCheckerMonitor").start()

    @staticmethod
    def _download_artifact_to_file(artifact_url, dest_path, timeout=30.0, max_bytes=268435456):
        if not artifact_url.lower().startswith("https://"):
            raise ValueError("Artifact download URL must use HTTPS")
        req = urllib.request.Request(
            artifact_url,
            headers={"Accept": "application/octet-stream", "User-Agent": f"LazyAssistantServer/{SERVER_VERSION}"},
        )
        ctx = ssl.create_default_context()
        total = 0
        with urllib.request.urlopen(req, timeout=timeout, context=ctx) as resp, open(dest_path, "wb") as out_f:
            while True:
                chunk = resp.read(65536)
                if not chunk:
                    break
                total += len(chunk)
                if total > max_bytes:
                    raise ValueError("Downloaded update artifact exceeds maximum allowed size")
                out_f.write(chunk)
        return dest_path

    @staticmethod
    def _launch_windows_installer(installer_path):
        popen_kwargs = {
            "shell": False,
            "stdin": subprocess.DEVNULL,
            "stdout": subprocess.DEVNULL,
            "stderr": subprocess.DEVNULL,
        }
        if os.name == "nt":
            popen_kwargs["creationflags"] = getattr(subprocess, "DETACHED_PROCESS", 0x00000008) | getattr(
                subprocess, "CREATE_NEW_PROCESS_GROUP", 0x00000200
            )
        else:
            popen_kwargs["close_fds"] = True
            popen_kwargs["start_new_session"] = True
        return subprocess.Popen(
            [installer_path, "/SILENT", "/CLOSEAPPLICATIONS", "/RESTARTAPPLICATIONS"],
            **popen_kwargs,
        )

    def download_and_install_update(self, downloader=None, launcher=None, shutdown_cb=None, timeout=30.0):
        """Download verified HTTPS release installer, validate SHA-256, launch installer, and trigger shutdown."""
        if not self._install_lock.acquire(blocking=False):
            raise RuntimeError("An update installation is already in progress.")

        dest_path = ""
        try:
            with self._lock:
                avail = dict(self._available_update) if self._available_update else None
            if not avail:
                raise ValueError("No verified update is currently available. Check for updates first.")

            artifact_url = str(avail.get("artifact_url", "") or "").strip()
            expected_sha = str(avail.get("artifact_sha256", "") or "").strip().lower()
            ver = str(avail.get("version", "") or "").strip()
            if not artifact_url or not artifact_url.lower().startswith("https://"):
                raise ValueError("Update artifact download URL must use HTTPS.")
            if not re.fullmatch(r"[0-9a-f]{64}", expected_sha):
                raise ValueError("Update artifact cannot be auto-installed without a signed 64-char SHA-256 digest.")
            if launcher is None and not sys.platform.startswith("win"):
                raise RuntimeError("1-click installer is only supported on Windows; download the release artifact manually.")

            safe_ver = re.sub(r"[^0-9A-Za-z._-]", "_", ver or "latest")
            ext = ".exe" if artifact_url.split("?", 1)[0].lower().endswith(".exe") else ".bin"
            fd, dest_path = tempfile.mkstemp(prefix=f"LazyAssistantSetup-{safe_ver}-", suffix=ext)
            os.close(fd)

            with self._lock:
                self._install_status = "downloading"
                self._install_error = None
            notify_web_subscribers("update_status_changed", self.get_status())

            dl_fn = downloader or self._download_artifact_to_file
            dl_fn(artifact_url, dest_path, timeout=timeout)

            with self._lock:
                self._install_status = "verifying"
            notify_web_subscribers("update_status_changed", self.get_status())
            verify_artifact_sha256(dest_path, expected_sha)

            with self._lock:
                self._install_status = "launching"
            notify_web_subscribers("update_status_changed", self.get_status())

            launch_fn = launcher or self._launch_windows_installer
            launch_fn(dest_path)
            logger.info("[Updates] Verified installer launched for v%s (%s).", ver, dest_path)

            if shutdown_cb is not None:
                shutdown_cb()

            return {
                "status": "installing",
                "version": ver,
                "sha256": expected_sha,
                "installer_path": dest_path,
            }
        except Exception as exc:
            if dest_path and os.path.exists(dest_path):
                try:
                    os.unlink(dest_path)
                except OSError:
                    pass
            with self._lock:
                self._install_status = "error"
                self._install_error = str(exc)
            notify_web_subscribers("update_status_changed", self.get_status())
            raise
        finally:
            self._install_lock.release()


update_checker = UpdateChecker(current_version=SERVER_VERSION)
