# Security Policy

## Supported Versions

Security fixes are applied to the latest minor release line of **Lazy Assistant**. Please update both the Android app and the PC companion server to the most recent release when reporting or testing an issue.

## Reporting a Vulnerability

Please **do not** disclose security vulnerabilities in public GitHub issues.

Instead, report them privately using one of the following channels:
1. Open a private draft via **GitHub Security Advisories** (`Security` tab → `Report a vulnerability` in this repository).
2. If private advisories are unavailable, open a minimal issue asking maintainers for a private contact channel without posting exploit details, tokens, or reproduction payloads.

When submitting a report, please include:
- A clear description of the issue and affected component (Android client, Python server, dashboard, discovery, or updater).
- Steps to reproduce and impacted versions / operating system.
- Any suggested fix or mitigation (optional).

Maintainers aim to acknowledge private reports within **72 hours** and share a remediation timeline once reproduced.

## Security Model Overview

Lazy Assistant is designed for **local network (LAN) operation only** with no cloud backend:
- **Transport security**: The server generates self-signed ECDSA P-256 (RSA-2048 fallback) SAN TLS certificates. Android verifies and pins the certificate via `cert_fp` from `v=2` QR codes or Trust-On-First-Use (`TofuCertStore`). Remote cleartext API calls are rejected when TLS is enabled.
- **Request authentication & replay protection**: Mobile API requests use Bearer/device tokens paired with timestamped (`±120s`) per-request nonce HMAC-SHA256 signatures over canonical paths and queries.
- **Pairing & access control**: `v=2` pairing QR codes expire after 10 minutes without embedding reusable `token` or `vlc_pwd` fields, strictly enforce `cert_fp` signatures when TLS is active (unpinned `v=1` QR payloads rejected), manual pairing requires a rate-limited **6-character alphanumeric Admin code** (legacy 4-digit PINs rejected), non-Admin callers cannot overwrite Admin devices or unrevoke themselves, `GET /clients` is Admin-only (`403` for Guests), and paired clients can be revoked instantly with Admin/Guest role separation.
- **Localhost-only web dashboard**: Management UI routes on port `5000` are restricted to loopback addresses with `Host`, `Origin`, and CSRF checks, inject no secrets into HTML, and render QR codes safely via `<canvas>`.
- **Encrypted local discovery & storage**: UDP auto-reconnect (`:5001`) uses AES-256-GCM authenticated probes and replies. Android stores credentials via `AndroidKeyStore` (`LocalSecretBox`), marks sensitive clipboard copies with `EXTRA_IS_SENSITIVE` (API 33+), keeps `allowBackup="true"` with XML rules excluding the local DB/DataStore/TOFU cert store, and the Python server stores runtime config/certs in per-user data directories outside the repository with restrictive permissions (`0600` on POSIX).
- **Signed updates**: Update manifests (`latest.json`) are verified with Ed25519 signatures, SHA-256 checksums, and `https:` artifact URL validation on both Android and the PC server.

## Hardening Recommendations

- Only run Lazy Assistant on trusted local networks—never port-forward ports `5000` or `5001` directly to the public internet.
- Sign public release APKs with a private release keystore kept outside source control and store CI signing secrets exclusively in repository secrets.
