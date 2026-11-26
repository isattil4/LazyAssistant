# Seamless Server Update Strategy (Public Distribution)

Recommendations for updating the **Lazy Assistant PC Companion Server** (`lazy_assistant_server.py` / `server/`) smoothly once distributed publicly, without breaking paired Android clients, losing credentials/TOFU pins, or interrupting users.

---

## 1. Separate Mutable User Data from Application Binaries *(Implemented Foundation)*

`server/config.py` stores configuration, credentials, certificates, and logs in OS-standard per-user data directories (`USER_DATA_DIR`, overridable via `--data-dir` or `LAZY_ASSISTANT_DATA_DIR`) so replacing binaries never overwrites paired devices or TLS identity:
- **Windows:** `%LOCALAPPDATA%\LazyAssistant\`
- **macOS:** `~/Library/Application Support/LazyAssistant/`
- **Linux:** `${XDG_DATA_HOME:-~/.local/share}/lazy-assistant/`

Stored artifacts (`settings.json`, `clients.json`, `cert.pem`, `key.pem`, `lazy_assistant_server.log`) are automatically migrated at startup (`migrate_legacy_user_files()`) if legacy sidecar files exist next to the script/executable. Preserving `cert.pem` across upgrades ensures paired Android phones reconnect without triggering TOFU certificate-mismatch warnings.

---

## 2. Signed Release Manifest (`latest.json`) *(Implemented)*

`server/updates.py` checks a configured `latest.json` manifest (on startup when a feed URL is configured, every `24` hours in the background via `UpdateChecker`, and manually via **Check Now** in the Web Dashboard):

```json
{
  "version": "1.2.0",
  "api_version": 1,
  "min_android_version_code": 10,
  "channel": "stable",
  "published_at": "2026-11-18T12:00:00Z",
  "release_notes": "Improved TLS startup and VLC connection pooling.",
  "artifacts": {
    "win-x64": {
      "url": "https://github.com/<org>/<repo>/releases/download/v1.2.0/LazyAssistantServer-win-x64.zip",
      "sha256": "..."
    },
    "macos-arm64": {
      "url": "https://github.com/<org>/<repo>/releases/download/v1.2.0/LazyAssistantServer-macos-arm64.zip",
      "sha256": "..."
    },
    "linux-x64": {
      "url": "https://github.com/<org>/<repo>/releases/download/v1.2.0/LazyAssistantServer-linux-x64.tar.gz",
      "sha256": "..."
    }
  },
  "signature": "<base64_ed25519_signature_over_canonical_json>"
}
```

**Implemented security rules (`server/updates.py`):**
- Verifies **Ed25519** signatures (`cryptography` when installed, with a pure-Python RFC 8032 Ed25519 verifier fallback) against the canonical sorted JSON payload (excluding `signature`/`sig`) using the configured verifying public key, alongside artifact `sha256` format validation and artifact checksum verification helper (`verify_artifact_sha256`).
- Rejects version downgrades and equal versions (`is_newer_version()` requires strict `candidate_version > SERVER_VERSION` semver ordering).
- Enforces minimum `api_version` compatibility checks and matches the host's platform artifact (`win-x64`, `macos-arm64`, `macos-x64`, `linux-x64`).

---

## 3. OS-Safe Binary Replacement & Graceful Restart

On Windows (and locked shared libraries in general), a running `.exe` or loaded `.pyd`/DLL cannot overwrite itself in place. Choose one of these distribution models depending on target users:

### Option A: Packaged Desktop Bundle + Two-Stage Updater (Recommended for Windows/macOS End Users)
- **Packaging *(Implemented for Windows)*:** Built with PyInstaller `--onedir --windowed --noupx` and packaged via Inno Setup (`installer.iss`) with `AppMutex=LazyAssistantSingleInstanceMutex` + `CloseApplications=yes` so upgrades cleanly close a running tray server before replacing binaries. For macOS, ship a signed `.app` bundle + **Sparkle**.
- **Two-stage self-update flow *(Next Phase)*:**
  1. **Background stage:** While the server keeps running normally, download the new archive to a `staging/` folder under `USER_DATA_DIR`, verify the Ed25519 signature + SHA-256, and extract to `staging/app/`.
  2. **Trigger:** Notify the user in the Web Dashboard (**"Restart to Update to v1.2.0"**) or auto-apply when idle (if the user enabled auto-updates).
  3. **Handoff:** Spawn a small external updater/launcher executable (`updater.exe` / `updater`) passing `--pid <server_pid>`, `--target <install_dir>`, `--source <staging_dir>`, and `--relaunch <executable>`.
  4. **Graceful shutdown:** Close active WSGI listeners (`server.shutdown()` / `server.server_close()`) and UDP discovery sockets so ports `5000`/`5001` are released immediately, then exit cleanly.
  5. **Atomic swap + health check + automatic rollback:**
     - Updater waits for `<server_pid>` to exit.
     - Moves current `app/` to `app.bak/` and moves `staging/app/` into `app/`.
     - Launches the new server and polls local `/health` (or checks the process stays alive for ~10 seconds).
     - On success: removes `app.bak/`. On startup failure/timeout: restores `app.bak/` automatically and relaunches the previous working version.

### Option B: Native Store / Package Managers (Lowest Maintenance)
- **Windows:** Package as **MSIX** or publish to **winget**; Windows App Installer handles delta updates and restarts cleanly.
- **macOS:** Distribute via **Homebrew Cask** or signed `.app` with **Sparkle**.
- **Linux / Python power users:** Publish to PyPI and run via `pipx` (`pipx upgrade lazy-assistant`) or provide a `systemd --user` service that restarts cleanly on upgrade.

---

## 4. Code Signing to Prevent AV / SmartScreen Quarantine

Unsigned binaries downloaded by an auto-updater are frequently quarantined by Windows Defender SmartScreen or macOS Gatekeeper:
- **Windows:** Sign `LazyAssistantServer.exe`, `LazyAssistantSetup.exe`, and any future `updater.exe` with **Microsoft Authenticode** (self-signed LAN or commercial OV/EV / Azure Trusted Signing — see `BUILD_WINDOWS_EXE.md`).
- **macOS:** Code-sign with Developer ID and notarize via `notarytool`.

---

## 5. Android App & Server Protocol Compatibility *(Implemented Status Surface)*

Keep Android and PC server updates decoupled so updating one does not break the other:
- `GET /status` exposes `server_version`, `api_version`, and optional `update_available` metadata (`version`, `channel`, `published_at`, `release_notes`, `artifact_url`, `sha256`, `min_android_version_code`) when a verified newer release is detected.
- Follow **additive-only** JSON responses for endpoints within the same `api_version` (old Android builds ignore unknown fields; new Android builds tolerate missing optional fields with defaults).
- Only bump `min_android_version_code` or `api_version` for breaking protocol changes, and surface a clear prompt in the Android app if the user needs to update the app or PC server.

---

## 6. Safe UX Defaults & Channels *(Implemented)*

- **Update channels:** `stable` (default) and `beta` persisted in `settings.json` and configurable via Web Dashboard (`/api/web/updates/config`).
- **User control:** Configurable update policy (`notify` automatic background 24h checks vs. `manual` check-only mode) plus manual `POST /api/web/updates/check`.
- **Never interrupt active actions:** Future automatic restart/install applies updates only when active requests, scheduled shutdowns, and streaming SSE actions are idle.
- **Offline / LAN-only resilience:** `UpdateChecker` treats checks as best-effort with a short `4.0s` network timeout and fails gracefully when offline or when no update feed URL is configured.
