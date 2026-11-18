# Seamless Server Update Strategy (Public Distribution)

Recommendations for updating the **Lazy Assistant PC Companion Server** (`lazy_assistant_server.py` / `server/`) smoothly once distributed publicly, without breaking paired Android clients, losing credentials/TOFU pins, or interrupting users.

---

## 1. Separate Mutable User Data from Application Binaries

Right now, `server/config.py` stores configuration and security artifacts relative to `BASE_DIR`:
- `settings.json`
- `clients.json` (paired device tokens, roles, aliases)
- `cert.pem` & `key.pem` (TLS identity used by Android TOFU pinning)

**Recommendation:** Move mutable state to OS-standard per-user data directories so replacing binaries/files never overwrites paired devices or TLS identity:
- **Windows:** `%LOCALAPPDATA%\LazyAssistant\`
- **macOS:** `~/Library/Application Support/LazyAssistant/`
- **Linux:** `${XDG_DATA_HOME:-~/.local/share}/lazy-assistant/`

Include a one-time startup migration that moves existing `settings.json`, `clients.json`, `cert.pem`, and `key.pem` from `BASE_DIR` into the user data directory if present. Preserving `cert.pem` across upgrades ensures paired Android phones reconnect without triggering TOFU certificate-mismatch warnings.

---

## 2. Publish a Signed Release Manifest (`latest.json`)

Host build artifacts on GitHub Releases (or a CDN) alongside a small JSON manifest checked periodically by the server (e.g., on startup and every 24 hours, with a manual **Check for Updates** button in the web dashboard):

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
  }
}
```

**Security rules:**
- Always verify **both** the artifact's `sha256` hash and a cryptographic signature on `latest.json` (e.g., **Ed25519** signature with the public key embedded in the server binary) before extracting or running anything.
- Reject version downgrades (`new_version <= current_version`) unless the user explicitly opts into a rollback.

---

## 3. OS-Safe Binary Replacement & Graceful Restart

On Windows (and locked shared libraries in general), a running `.exe` or loaded `.pyd`/DLL cannot overwrite itself in place. Choose one of these distribution models depending on target users:

### Option A: Packaged Desktop Bundle + Two-Stage Updater (Recommended for Windows/macOS End Users)
- **Packaging:** Use PyInstaller `--onedir` (faster startup than `--onefile`, no temp extraction delay) or **MSIX / Inno Setup** on Windows and a signed `.app` bundle + **Sparkle** on macOS.
- **Two-stage self-update flow:**
  1. **Background stage:** While the server keeps running normally, download the new archive to a `staging/` folder under user data, verify the Ed25519 signature + SHA-256, and extract to `staging/app/`.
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
- **Windows:** Sign both the main server binary (`LazyAssistantServer.exe`) and the external `updater.exe` with **Microsoft Authenticode** (see `BUILD_WINDOWS_EXE.md`).
- **macOS:** Code-sign with Developer ID and notarize via `notarytool`.

---

## 5. Android App & Server Protocol Compatibility

Keep Android and PC server updates decoupled so updating one does not break the other:
- Expose `server_version`, `api_version`, and optional `update_available` metadata in `/status`.
- Follow **additive-only** JSON responses for endpoints within the same `api_version` (old Android builds ignore unknown fields; new Android builds tolerate missing optional fields with defaults).
- Only bump `min_android_version_code` or `api_version` for breaking protocol changes, and surface a clear prompt in the Android app if the user needs to update the app or PC server.

---

## 6. Safe UX Defaults & Channels

- **Update channels:** Offer `stable` (default) and `beta` in `settings.json` / Web Dashboard.
- **User control:** Provide an update policy toggle (**Auto-install when idle**, **Notify only**, or **Manual**).
- **Never interrupt active actions:** Wait until active requests, scheduled shutdowns, or streaming SSE actions are idle before applying an automatic restart.
- **Offline / LAN-only resilience:** Treat update checks as best-effort with short timeouts and fail silently when the PC has no internet access.
