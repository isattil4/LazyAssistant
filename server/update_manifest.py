# Semver parsing, canonical Ed25519 manifest signature verification, SHA-256 verification, and asset URL helpers.
import hashlib
import hmac
import json
import platform
import re
import sys

from server.config import SERVER_VERSION
from server.ed25519_pure import (  # noqa: F401
    _decode_key_or_sig_bytes,
    _ed25519_verify_pure,
    _load_ed25519_public_bytes,
)

DEFAULT_RELEASES_REPO_URL = "https://github.com/isattil4/LazyAssistant_Updates"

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
