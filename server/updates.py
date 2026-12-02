# Signed latest.json release manifest verification, semantic version comparison, and offline-safe background update checker.
import base64
import hashlib
import hmac
import json
import os
import platform
import re
import ssl
import sys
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
    pre_parts = []
    for part in pre_raw.split("."):
        if part.isdigit():
            pre_parts.append((0, int(part)))
        else:
            pre_parts.append((1, part.lower()))
    return core, tuple(pre_parts)


def is_newer_version(candidate_version, current_version=SERVER_VERSION):
    """Return True strictly when candidate_version > current_version (rejects downgrades and equal builds)."""
    cand_core, cand_pre = parse_semver(candidate_version)
    curr_core, curr_pre = parse_semver(current_version)
    if cand_core != curr_core:
        return cand_core > curr_core
    # Equal core: stable release (None) is newer than any pre-release.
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


def _decode_key_or_sig_bytes(raw_value):
    if not raw_value or not isinstance(raw_value, str):
        return b""
    cleaned = raw_value.strip()
    if re.fullmatch(r"[0-9a-fA-F]+", cleaned) and len(cleaned) % 2 == 0:
        return bytes.fromhex(cleaned)
    padded = cleaned + "=" * ((4 - len(cleaned) % 4) % 4)
    try:
        return base64.b64decode(padded, validate=True)
    except Exception:
        return base64.urlsafe_b64decode(padded)


_ED25519_P = (1 << 255) - 19
_ED25519_L = (1 << 252) + 27742317777372353535851937790883648493
_ED25519_D = (-121665 * pow(121666, -1, _ED25519_P)) % _ED25519_P
_ED25519_I = pow(2, (_ED25519_P - 1) // 4, _ED25519_P)


def _ed_xrecover(y):
    p = _ED25519_P
    xx = ((y * y - 1) * pow((_ED25519_D * y * y + 1) % p, -1, p)) % p
    x = pow(xx, (p + 3) // 8, p)
    if (x * x - xx) % p != 0:
        x = (x * _ED25519_I) % p
    if (x * x - xx) % p != 0:
        raise ValueError("Invalid Ed25519 point: not on curve")
    if x % 2 != 0:
        x = p - x
    return x


_ED25519_BY = (4 * pow(5, -1, _ED25519_P)) % _ED25519_P
_ED25519_BX = _ed_xrecover(_ED25519_BY)
_ED25519_B = (_ED25519_BX, _ED25519_BY, 1, (_ED25519_BX * _ED25519_BY) % _ED25519_P)
_ED25519_ZERO = (0, 1, 1, 0)


def _ed_add(pt1, pt2):
    p = _ED25519_P
    x1, y1, z1, t1 = pt1
    x2, y2, z2, t2 = pt2
    a = ((y1 - x1) * (y2 - x2)) % p
    b = ((y1 + x1) * (y2 + x2)) % p
    c = (t1 * 2 * _ED25519_D * t2) % p
    d = (z1 * 2 * z2) % p
    e = (b - a) % p
    f = (d - c) % p
    g = (d + c) % p
    h = (b + a) % p
    return ((e * f) % p, (g * h) % p, (f * g) % p, (e * h) % p)


def _ed_scalarmult(pt, e):
    res = _ED25519_ZERO
    cur = pt
    while e > 0:
        if e & 1:
            res = _ed_add(res, cur)
        cur = _ed_add(cur, cur)
        e >>= 1
    return res


def _ed_encode_point(pt):
    p = _ED25519_P
    x, y, z, _ = pt
    inv_z = pow(z, -1, p)
    xp = (x * inv_z) % p
    yp = (y * inv_z) % p
    bits = yp | ((xp & 1) << 255)
    return bits.to_bytes(32, "little")


def _ed_decode_point(raw_bytes):
    if len(raw_bytes) != 32:
        raise ValueError("Invalid Ed25519 point length")
    p = _ED25519_P
    bits = int.from_bytes(raw_bytes, "little")
    y = bits & ((1 << 255) - 1)
    if y >= p:
        raise ValueError("Invalid Ed25519 y coordinate")
    x_sign = (bits >> 255) & 1
    x = _ed_xrecover(y)
    if (x & 1) != x_sign:
        if x == 0:
            raise ValueError("Invalid Ed25519 negative zero x")
        x = p - x
    return (x, y, 1, (x * y) % p)


def _ed25519_verify_pure(pub_bytes, sig_bytes, message_bytes):
    if len(pub_bytes) != 32 or len(sig_bytes) != 64:
        raise ValueError("Invalid Ed25519 key or signature length")
    a_pt = _ed_decode_point(pub_bytes)
    r_bytes = sig_bytes[:32]
    r_pt = _ed_decode_point(r_bytes)
    s = int.from_bytes(sig_bytes[32:], "little")
    if s >= _ED25519_L:
        raise ValueError("Ed25519 signature scalar out of range")
    h = hashlib.sha512(r_bytes + pub_bytes + message_bytes).digest()
    k = int.from_bytes(h, "little") % _ED25519_L
    lhs = _ed_encode_point(_ed_scalarmult(_ED25519_B, s))
    rhs = _ed_encode_point(_ed_add(r_pt, _ed_scalarmult(a_pt, k)))
    if not hmac.compare_digest(lhs, rhs):
        raise ValueError("Ed25519 signature mismatch")


def _load_ed25519_public_bytes(public_key_str):
    """Extract raw 32-byte Ed25519 public key from base64, hex, PEM, or DER."""
    key_str = (public_key_str or "").strip()
    if not key_str:
        raise ValueError("Ed25519 public key is not configured")
    try:
        from cryptography.hazmat.primitives import serialization
        from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PublicKey

        if "BEGIN PUBLIC KEY" in key_str:
            loaded = serialization.load_pem_public_key(key_str.encode("utf-8"))
            if not isinstance(loaded, Ed25519PublicKey):
                raise ValueError("Configured PEM public key is not Ed25519")
            return loaded.public_bytes(
                encoding=serialization.Encoding.Raw,
                format=serialization.PublicFormat.Raw,
            )
    except ImportError:
        if "BEGIN PUBLIC KEY" in key_str:
            lines = [ln.strip() for ln in key_str.splitlines() if ln.strip() and "BEGIN PUBLIC KEY" not in ln and "END PUBLIC KEY" not in ln]
            der = base64.b64decode("".join(lines), validate=True)
            # X.509 SubjectPublicKeyInfo for Ed25519 is fixed 12-byte header + 32-byte raw key
            if len(der) == 44 and der[:12] == bytes.fromhex("302a300506032b6570032100"):
                return der[12:]
            raise ValueError("Unsupported PEM Ed25519 key without cryptography package")

    raw = _decode_key_or_sig_bytes(key_str)
    if len(raw) == 32:
        return raw
    if len(raw) == 44 and raw[:12] == bytes.fromhex("302a300506032b6570032100"):
        return raw[12:]
    raise ValueError("Configured public key is not a valid 32-byte Ed25519 key")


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
        self._current_version = current_version
        self._status = "unconfigured"
        self._last_checked_at = None
        self._available_update = None
        self._error = None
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
        manifest_url, public_key, channel, policy = self._resolve_config()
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

    def _process_manifest(self, manifest, public_key, configured_channel):
        verify_manifest_signature(manifest, public_key)

        release_channel = str(manifest.get("channel", "stable") or "stable").strip().lower()
        if configured_channel == "stable" and release_channel != "stable":
            with self._lock:
                self._status = "up_to_date"
                self._last_checked_at = time.time()
                self._available_update = None
                self._error = None
            return self.get_status()

        candidate_version = str(manifest.get("version", "") or "").strip()
        if not candidate_version:
            raise ValueError("Update manifest missing 'version' field")

        if not is_newer_version(candidate_version, self._current_version):
            with self._lock:
                self._status = "up_to_date"
                self._last_checked_at = time.time()
                self._available_update = None
                self._error = None
            return self.get_status()

        plat_key = get_platform_artifact_key()
        artifacts = manifest.get("artifacts")
        if not isinstance(artifacts, dict):
            if plat_key != "win-x64":
                raise ValueError("Update manifest missing 'artifacts' object")
            artifacts = {}

        artifact = artifacts.get(plat_key)
        if artifact is None and plat_key == "win-x64":
            artifact = artifacts.get("windows")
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


update_checker = UpdateChecker(current_version=SERVER_VERSION)
