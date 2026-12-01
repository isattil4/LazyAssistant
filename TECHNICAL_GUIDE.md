# Lazy Assistant — Technical Architecture & Engineering Guide

> This document is intended for developers, maintainers, and release builders working on the **Lazy Assistant** Android application and Python PC Companion Server.

---

## 1. System Architecture Overview

Lazy Assistant connects an Android controller app (**Kotlin + Jetpack Compose + Material 3**) to a lightweight cross-platform desktop companion daemon (**Python + Flask**) over local Wi-Fi / LAN with **no cloud backend**.

```text
+-----------------------------------------------------------------------------+
|                        Android Client (satti.ibraheem)                      |
|  Jetpack Compose UI  <-->  LazyAssViewModel  <-->  Coordinators / Repos     |
|    - Dashboard / VLC Remote / Computers / Settings / Setup Guide            |
|    - 6 Quick Settings Tiles (LazyAssTileService) + Media/Power Notifications|
|    - Persistence: Room (AppDatabase) + DataStore (PreferencesRepository)    |
|    - Networking: OkHttp (TLS 1.2+ + TOFU pinning), UDP :5001, WoL UDP :9    |
+-----------------------------------------------------------------------------+
                                      |
             HTTPS + Bearer Token + HMAC-SHA256 + SSE (/events, /vlc/events)
                                      v
+-----------------------------------------------------------------------------+
|                    PC Companion Server (lazy_assistant_server.py)           |
|  - Pre-import Single-Instance & Folder-Picker Subprocess Entry (--pick-folder)
|  - DualProtocolWSGIServer: Socket MSG_PEEK -> HTTP (localhost) / TLS 1.2+   |
|  - Security Middleware (server/auth.py): Localhost/CSRF + Bearer + HMAC     |
|  - Modules:                                                                 |
|      server/config.py         (CLI, User Data Dir, Atomic JSON, 30d Logs)   |
|      server/network.py        (Adapter Ranking, SAN TLS Certs, UDP Beacon)  |
|      server/system_controls.py(Audio/pycaw, Brightness/sbc, Media, Power)   |
|      server/vlc.py            (HTTP Pool, State Sync, SSE Broker, Z-Order)  |
|      server/vlc_media.py      (Folder Allowlist, Native Picker, Safe Browse)|
|      server/vlc_end_action.py (After-Track/Playlist Power Timer & Grace)    |
|      server/autostart.py      (Win Registry + StartupApproved, Mac, Linux)  |
|      server/tray.py           (pystray Menu, app_icon.ico Icon, Notify)   |
|      server/updates.py        (Signed latest.json Ed25519 + SHA-256)      |
|      server/dashboard_ui.py   (+ server/static/* HTML/CSS/JS & favicon)   |
|      server/routes_mobile.py  (Mobile REST + SSE)                           |
|      server/routes_web.py     (Localhost Dashboard API + Static + SSE)      |
+-----------------------------------------------------------------------------+
                                      |
                         HTTP Keep-Alive (127.0.0.1:8080)
                                      v
+-----------------------------------------------------------------------------+
|                          VLC Media Player (Lua HTTP)                        |
+-----------------------------------------------------------------------------+
```

---

## 2. Python Companion Server (`lazy_assistant_server.py` & `server/`)

### 2.1 Process Startup & Single-Instance Lifecycle
1. **`--pick-folder` Fast Path**: In PyInstaller frozen builds, `sys.executable` is `LazyAssistantServer.exe`, not `python.exe`. Before starting Flask, if `--pick-folder` is in `sys.argv`, `_maybe_run_folder_picker_helper()` runs `tkinter.filedialog.askdirectory` on a clean process main thread, writes UTF-8 to stdout, and exits.
2. **Early Single-Instance Port Check**: `check_already_running_early()` probes `127.0.0.1:<port>` before Flask initialization. If already bound, `open_dashboard_and_exit()` opens `http://localhost:<port>` (unless `--no-browser`) and terminates cleanly (`exit 0`).
3. **Windows Upgrade Mutex**: `_acquire_windows_app_mutex()` registers `LazyAssistantSingleInstanceMutex` so Inno Setup (`installer.iss`) cleanly closes any running tray server before upgrading/uninstalling.
4. **COM Initialization on Thread Bootstrap**: On Windows with `comtypes`, `threading.Thread._bootstrap` is wrapped with `CoInitialize()` / `CoUninitialize()` so `pycaw` audio calls never fail inside Werkzeug/background worker threads.

### 2.2 Storage, Settings & Log Retention (`server/config.py`)
- **User Data Directory (`USER_DATA_DIR`)**:
  - Windows: `%LOCALAPPDATA%\LazyAssistant\`
  - macOS: `~/Library/Application Support/LazyAssistant/`
  - Linux: `$XDG_DATA_HOME/lazy-assistant/` (fallback `~/.local/share/lazy-assistant/`)
  - Override via `--data-dir` or `LAZY_ASSISTANT_DATA_DIR`.
  - Legacy files (`settings.json`, `clients.json`, `cert.pem`, `key.pem`) next to the script/executable are atomically migrated on startup (`migrate_legacy_user_files`).
- **Atomic Writes & Caching (`ConfigStore`)**: Uses `tempfile.mkstemp` + `os.fsync` + `os.replace`, `0600` POSIX permissions for `clients.json`, `threading.RLock` mutation guards, and `os.path.getmtime` cache invalidation.
- **30-Day Log Retention**: `setup_logging()` configures `TimedRotatingFileHandler(when="D", interval=1, backupCount=30)` and runs `prune_old_server_logs(retention_days=30)` on startup to delete rotated logs older than 30 days and trim timestamped lines older than 30 days from the active `lazy_assistant_server.log`.

### 2.3 Networking, TLS & LAN Discovery (`server/network.py`)
- **Physical Wi-Fi-First Adapter Ranking & Subnet Prefix Detection (`AdapterManager`)**:
  - Scans via `psutil.net_if_addrs()` with fallback to PowerShell `Get-NetIPAddress`, `ipconfig /all`, `ifconfig`, or `ip addr`.
  - Extracts each adapter's IPv4 CIDR `subnet_prefix` (`1..32`, fallback `24`) and exposes it across UDP beacons, `/status`, `/api/web/state`, and QR payloads.
  - Penalizes virtual/VPN interfaces (`vEthernet`, `Hyper-V`, `VMware`, `VirtualBox`, `WSL`, `Docker`, `Tailscale`, `ZeroTier`, `WireGuard`, `OpenVPN`, `CloudflareWARP`, `utun`, `veth`, etc.) and APIPA (`169.254.x.x`).
  - Ranks physical Wi-Fi (`+100`) above Ethernet (`+25`) and RFC1918 subnets (`192.168.x.x`).
- **Dual HTTP/HTTPS Serving (`DualProtocolWSGIServer`)**:
  - Sets `TCP_NODELAY = 1` on sockets.
  - Peeks 1 byte (`MSG_PEEK`); TLS handshake record (`0x16`) triggers `ssl_context.wrap_socket(...)` with `TLSv1.2+` minimum version.
  - Self-signed **ECDSA P-256 (`SECP256R1`, with RSA-2048 fallback)** X.509 certificate (`TlsCertManager`) includes SubjectAltNames for `localhost`, hostname, `127.0.0.1`, detected adapter IPs, and host IP, renewing automatically within `7` days of expiry.
- **Discovery Watchdog & Beacon (`NetworkDiscoveryService`)**:
  - Polls adapter IPs every `8s`; on DHCP shift, updates `selected_adapter_ip`, sets `ip_changed = True`, and pushes `network_change` to the web dashboard SSE stream.
  - Broadcasts UDP JSON beacon (`:5001`) every `3s`, responds to discovery probes on `:5001`, pauses broadcasting once a client authenticates, and resumes automatically after `3h` (`IDLE_RESTART_THRESHOLD`) of inactivity.

### 2.4 VLC Proxy Architecture (`server/vlc.py`, `server/vlc_media.py`, `server/vlc_end_action.py`)
- **Connection Pooling (`_fetch_vlc_http`)**: Maintains per-port persistent `http.client.HTTPConnection("127.0.0.1", port)` sockets protected by `_VLC_POOL_LOCK` with automatic single-retry recovery on stale Keep-Alive (`RemoteDisconnected` / `BadStatusLine`).
- **Shared SSE Broker (`VlcEventBroker`)**: Spawns at most one polling thread per `(vlc_port, vlc_pass)` channel (`0.5s` poll or immediate `wake_event` wakeup after `/vlc/command` or `/vlc/open`). Broadcasts only when playback state, track, volume, track selection signature (`_vlc_stream_signature`), subtitle scale, aspect/crop state, instance diagnostics, end-action state, or `>= 3s` seek jumps occur.
- **Instance Diagnostics & Window Z-Order**:
  - Scans `psutil.process_iter` to count running VLC processes and match local TCP port `vlc_port` ownership (`http_owner_pid`). Surfaces multi-window or orphaned-HTTP warnings in both the Web Dashboard and Android app.
  - `launch_vlc()` configures Windows `STARTUPINFO(STARTF_USESHOWWINDOW, SW_SHOWMAXIMIZED=3)` and `bring_vlc_window_to_front()` raises and maximizes VLC's visible window using Win32 `ShowWindow(SW_SHOWMAXIMIZED)` + `AttachThreadInput` + `SetWindowPos(HWND_TOPMOST/HWND_NOTOPMOST)` + `SetForegroundWindow` (Windows), `osascript` activate + `AXZoomed` (macOS), or `wmctrl -r VLC -b add,maximized_vert,maximized_horz` / `xdotool windowactivate windowsize 100% 100%` (Linux).
- **Allowlisted Media Browser & Folder Picker (`server/vlc_media.py`)**:
  - `_resolve_safe_media_path()` resolves symlinks with `os.path.realpath` and verifies containment using `os.path.commonpath` against `vlc_media_folders` (default deny when list is empty). Folder removal matches canonical/case-normalized keys via `_path_match_keys()` so Windows separator/case variations always match.
  - Stream URLs must match `ALLOWED_STREAM_SCHEMES = {http, https, rtsp, rtsps, rtp, udp, mms, mmsh}` with no CR/LF/NUL characters.
  - `pick_media_folder_dialog()` uses an out-of-process hidden topmost PowerShell WinForms `FolderBrowserDialog` (`-STA`) on Windows with `--pick-folder` Tk subprocess fallback (because UI dialogs must not run on non-main Flask worker threads), serialized via `_FOLDER_PICK_LOCK`.
  - Recent media history is deduplicated and capped at `MAX_RECENT_MEDIA_ITEMS = 4`.
- **End-of-Playback Power Scheduler (`server/vlc_end_action.py`)**:
  - Supports `sleep`, `shutdown`, `hibernate`, and `lock` for modes `after_track` and `after_playlist`.
  - Watches playback via `VlcEventBroker.ensure_watching` even with zero mobile SSE subscribers connected.
  - Computes repeat/loop conflict warnings (`Repeat One` for `after_track`; `Repeat` or `Loop` for `after_playlist`).
  - On trigger (`stopped` state or track-key change in `after_track` mode—which also pauses VLC before the next track plays), starts a cancellable grace countdown (`0..120s`, default `30s`) with live SSE pushes and desktop tray notification.

### 2.5 OS Controls, Autostart & Tray (`system_controls.py`, `autostart.py`, `tray.py`)
- **Audio**: Windows `pycaw` Core Audio (`IAudioEndpointVolume`) with `nircmd` fallback; macOS `osascript`; Linux `amixer`/`pactl`.
- **Display Brightness**: `screen_brightness_control` (per-monitor + global); fallbacks to WMI `WmiMonitorBrightnessMethods` (Windows), `brightness` CLI (macOS), `brightnessctl`/`xrandr` (Linux).
- **Power Timers (`system_controls.py` & Web Dashboard)**: Tracks `scheduled_power` (`shutdown` / `restart` countdown deadline) across `/status`, `/api/web/state`, SSE `power_action` events, Windows `shutdown /a` aborting, tray Cancel action (`TrayController._power_timer_label` / `cancel_power_timer`), and the web dashboard `powerTimerBanner` (`/api/web/power/cancel`).
- **Autostart (`server/autostart.py`)**:
  - Windows writes `HKCU\Software\Microsoft\Windows\CurrentVersion\Run\LazyAssistantCompanion` (with `pythonw.exe` in dev script mode or `.exe` in frozen mode + `--no-browser`) and synchronizes `Explorer\StartupApproved\Run` bytes (`0x02...` enabled).
  - macOS manages `~/Library/LaunchAgents/com.lazyassistant.server.plist`.
  - Linux manages `$XDG_CONFIG_HOME/autostart/lazy-assistant.desktop`.
- **Desktop Tray, Signed Updates & Static Dashboard Assets (`tray.py`, `updates.py`, `dashboard_ui.py`, `server/static/*`)**: Uses `pystray` + Pillow loading `app_icon.ico` (with Pillow bolt fallback); shows live LAN IP, Admin PIN, active client count, VLC port/window status, and active power/finish-timer Cancel actions. `UpdateChecker` polls signed `latest.json` manifests (24h interval + manual `/api/web/updates/check`) verifying Ed25519 signatures (with pure-Python RFC 8032 fallback) and rejecting downgrades. Web dashboard assets (`dashboard.html`, `dashboard.css`, `dashboard.js`, `qrcode.min.js`) live in `server/static/` while `/favicon.ico` and `/static/app_icon.ico` serve `app_icon.ico` (`image/x-icon`), and the UI uses `fetchWithCsrfRetry()` to resync `csrf_token` from `/api/web/state` after server restarts while `is_localhost_ip()` accepts IPv4/IPv6 loopback and `::ffff:127.*`.

---

## 3. Android Application Architecture (`app/src/main/java/satti/ibraheem/`)

### 3.1 Package Layout & Responsibilities

| Package | Key Types | Role |
|---|---|---|
| Root (`satti.ibraheem`) | `MainActivity` | Edge-to-edge host Activity, lifecycle foreground/background tracking, portrait lock toggle, permission checks (`CAMERA`, `POST_NOTIFICATIONS`), top-level M3 Scaffold, Navigation Bar/Rail & modal dialogs. |
| `viewmodel` | `LazyAssViewModel`, `LazyAssUiState`, `ConnectionCoordinator`, `SystemControlCoordinator` | Single unidirectional `StateFlow<LazyAssUiState>` (with computed `effectiveProfile`) plus specialized coordinators for heartbeat/SSE/pairing/TOFU/Demo telemetry (`ConnectionCoordinator`) and debounced audio/brightness/power/WoL (`SystemControlCoordinator`). |
| `data` | `AppDatabase`, `PcProfileDao`, `PcProfileEntity`, `LazyAssPreferencesRepository`, `PcSystemRepository`, `VlcPlaybackRepository`, `VlcSimulationController`, `DemoSimulationDefaults`, `VlcMediaRepository`, `PcDiscoveryRepository`, `PowerScheduleRepository` | Room database (v5, `MIGRATION_4_5` adding `subnetPrefixLength`) for PC profiles, Jetpack DataStore for user prefs & device UUID, stateful Interactive Demo controller/defaults, and repository orchestration. |
| `network` | `NetworkClientProvider`, `TofuCertStore`, `CompanionHttpHelper`, `PcCompanionClient`, `VlcClient`, `NetworkDiscoveryManager`, `WakeOnLanUtil` | OkHttp singleton pooling, TOFU SHA-256 certificate verification, Bearer + HMAC-SHA256 signing, SSE line readers, UDP `:5001` discovery, and UDP `:9` WoL. |
| `model` | `PcProfile`, `VlcStatus`, `VlcMediaBrowseResult`, `VlcEndActionState`, `DisplayBrightnessState`, `ConnectedClient`, `DashboardControlElement`, `PowerAction`, `DiscoveredPc`, `ReconnectionState`, `AppThemeMode` | Immutable Kotlin domain models and state enums. |
| `service` | `LazyAssTileService` (+ 6 tile subclasses), `VlcMediaNotificationManager`, `VlcMediaReceiver`, `PowerScheduleNotificationManager`, `PowerScheduleReceiver` | Android `TileService` shortcuts (`Sleep`, `Mute`, `Hibernate`, `Lock`, `Restart`, `Shutdown`), media notification controls, and persistent countdown/finish-timer notification with Cancel action. |
| `ui` | `DashboardScreen`, `VlcScreen`, `ProfilesScreen`, `GuideScreen`, `ui/components/*`, `ui/screens/vlc/*`, `ui/screens/guide/*`, `ui/theme/*` | Jetpack Compose Material 3 adaptive screens, reorderable dashboard cards, VLC track/tools/browser/playlist/end-action bottom sheets, QR scanner/sharer, backup import/export, and simplified non-technical Guide tabs. |
| `util` | `CryptoUtil`, `QrCodeUtil`, `ProfileBackupUtil`, `HapticFeedbackManager`, `AppLogger`, `AppToast`, `ClipboardUtil` | HMAC-SHA256 + Base64/token helpers, QR JSON validator/encoder (`subnet_prefix`), profile JSON backup/merge/replace, haptic engine, ring-buffer logger. |

### 3.2 Key Client-Side Flows
- **TOFU TLS Pinning (`NetworkClientProvider.kt`)**: Custom `X509TrustManager` + `HostnameVerifier` stores the SHA-256 fingerprint of a PC's self-signed certificate on first TLS handshake (`TofuCertStore` backed by `SharedPreferences`). Subsequent connections verify exact fingerprint match; mismatches raise `SSLPeerUnverifiedException` and prompt the user via `TlsMismatchDialog` (Re-trust or Re-scan QR).
- **QR Payload (`v=1`) Verification**: `QrCodeUtil` decodes `lazyass_connection` v1 JSON payloads (`host`, `subnet_prefix`, `port`, `vlc_port`, `https`, `role`, `token`, `os`, `ts`, `sig`) and forwards `(ts, sig, host, port)` to `POST /pair` so the server validates HMAC authenticity before issuing a device-scoped token.
- **Debounced Telemetry, Power Timers & Directed WoL**:
  - `SystemControlCoordinator` debounces rapid slider changes for volume and brightness while updating local state optimistically.
  - `PowerConfirmationDialog` offers preset and custom power timers (`1..1440` min with `-5m`/`+5m` steppers); `PowerScheduleRepository` + `PowerScheduleNotificationManager` surface ongoing countdowns and fire a 60-second high-priority pre-expiration warning (`CHANNEL_WARNING_ID`, `NOTIFICATION_ID_POWER_WARNING = 2004`) with a Cancel action.
  - `WakeOnLanUtil` broadcasts Magic Packets to arbitrary CIDR directed subnet broadcasts (`deriveDirectedBroadcast(hostIp, subnetPrefixLength)`), active OS interface broadcasts, and fallback `255.255.255.255`.
  - `VlcPlaybackRepository` tracks local 1s elapsed playback ticks while `PLAYING`, uses a `Mutex` + sequence counter (`videoToolsSeq` / `pendingVideoToolsOps`) so rapid Aspect Ratio / Crop taps don't get overwritten by stale SSE poll snapshots, and syncs notification shade media controls.
- **Interactive Demo Simulation Architecture (`DemoSimulationDefaults.kt` & `VlcSimulationController.kt`)**:
  - `LazyAssUiState.effectiveProfile` resolves `selectedProfile ?: DemoSimulationDefaults.demoProfile` whenever `isSimulatedMode` is enabled, allowing Dashboard, VLC, QR Invite, Power Timers, and Settings cards to function identically even with zero Room profiles.
  - `VlcSimulationController` maintains mutable Demo playback mode (`VIDEO`, `AUDIO`, `OFFLINE`), persistent playlist items, recent history (capped at 4), folder navigation (`/Simulated/Movies/Sci-Fi` and `/Simulated/Series`), spinning vinyl metadata, and simulated end-of-playback countdowns without touching live network sockets.
  - `ConnectionCoordinator` & `SystemControlCoordinator` support live role toggling (`4242` Admin / `0000` Guest PINs), simulated client revocation, Standby-to-Online Wake-on-LAN recovery, multi-monitor vs. unsupported display toggles, and clean state reset when exiting Demo Mode.

---

## 4. Cryptography & Security Summary

| Mechanism | Algorithm / Scope | Purpose |
|---|---|---|
| Transport Security | TLS 1.2+ (ECDSA P-256 `SECP256R1` self-signed w/ RSA-2048 fallback + SANs) + Android TOFU pinning | Encrypts all mobile control payloads and authenticates host identity across restarts/IPs. |
| API Authentication | 48-hex Master Token / 32-hex Per-Device Token (`hmac.compare_digest`) | Authenticates mobile requests; supports individual device revocation and 1-click master token rotation. |
| Request Integrity & Anti-Replay | `HMAC-SHA256(key, f"{ts}\n{METHOD}\n{PATH}\n{BODY}")`, `±300s` window | Prevents tampering and delayed packet replay on mutable & read endpoints. |
| QR Pairing Signature | `HMAC-SHA256(secret, f"v=1&host={host}&port={port}&role={role}&ts={ts}")` | Prevents unauthenticated escalation from Guest QR to Admin role. |
| Localhost Web Isolation | Loopback IP allowlist + Origin check + `X-CSRF-Token` | Locks dashboard administration strictly to host console. |
| Media Browser Sandbox | `os.path.realpath` + `os.path.commonpath` allowlist + URL scheme allowlist | Prevents arbitrary filesystem traversal (`../` / symlinks) or dangerous URI schemes (`file://` injection from stream field). |

---

## 5. CLI Arguments, Environment Variables & Windows Packaging

### 5.1 Companion CLI Flags (`server/config.py`)
- `-p, --port <PORT>` (env `LAZY_ASSISTANT_PORT`, default `5000`)
- `-t, --token <TOKEN>` (overrides auto-generated `master_token`)
- `--pin <PIN>` (overrides auto-generated 4-digit `admin_pin`)
- `-a, --adapter <NAME|IP|INDEX>` (preferred network adapter)
- `--cert <PATH>` / `--keyfile <PATH>` (custom PEM cert/key paths)
- `--data-dir <DIR>` (env `LAZY_ASSISTANT_DATA_DIR`, overrides OS user data directory)
- `--vlc-port <PORT>` (default `8080`) / `--vlc-password, --vlc-pass <PASS>`
- `--no-browser` (suppress browser tab open; used automatically by Windows login autostart)
- `--no-tray` (force headless server mode without `pystray`)
- `--pick-folder` (internal helper mode spawned cleanly for cross-thread Tk folder dialog)

### 5.2 Building the Windows Setup Installer (`installer.iss`, `version.json`, `app_icon.ico`, `version_info.txt`, `BUILD_WINDOWS_EXE.md`)
1. *(Optional)* Bump or sync versions across Android and Windows packaging files in one command using `python scripts/bump_version.py --both --patch` (or `--app` / `--server` independently) backed by `version.json`.
2. Package `--onedir --windowed --noupx` with PyInstaller (`--icon=app_icon.ico --version-file=version_info.txt --add-data "server/static;server/static" --add-data "version.json;." --add-data "app_icon.ico;." --collect-submodules pystray --collect-submodules PIL`) into `dist\LazyAssistantServer\`.
   - `app_icon.ico` provides the multi-resolution (`16..256px`) icon shared across the Windows `.exe`/installer, system tray, and web `/favicon.ico`.
   - `version_info.txt` embeds matching PE version metadata (`1.0.4.0`), kept synchronized with `version.json`, `installer.iss` (`MyAppVersion`), and `server.config.SERVER_VERSION` (`1.0.4`).
3. *(Recommended)* Sign `dist\LazyAssistantServer\LazyAssistantServer.exe` with `signtool.exe`.
4. Compile `installer.iss` via Inno Setup 6 (`ISCC.exe installer.iss`) to output `dist\installer\LazyAssistantSetup.exe`.
   - Installs x64 binaries to `{autopf}\Lazy Assistant`, registers `AppMutex=LazyAssistantSingleInstanceMutex`, configures optional HKCU autostart (`--no-browser`), adds program-scoped Windows Firewall inbound rules (`TCP 5000`, `UDP 5001` on `private,domain`, plus optional `public`), launches non-elevated post-install (`runasoriginaluser`), and cleans firewall + registry entries on uninstall.
5. *(Recommended)* Sign `dist\installer\LazyAssistantSetup.exe` with `signtool.exe`.

---

## 6. Build & Test Verification

| Component | Command | Notes |
|---|---|---|
| Python Syntax Check | `python3 -m py_compile lazy_assistant_server.py server/*.py tests/test_server.py` | Verifies syntax across entry point, modular server package, and test suite. |
| Python Unit & Integration Suite | `python3 -m unittest discover -s tests -v` | Uses a stdlib Flask test shim if Flask is absent in minimal CI environments (`tests/test_server.py`). |
| Android Debug Build | `gradle :app:assembleDebug` | Always use `gradle` directly in this build environment (not `./gradlew`). |
| Android JVM + Robolectric Tests | `gradle :app:testDebugUnitTest` | Runs unit tests plus Compose/Robolectric UI tests at `@Config(sdk = [36])`. XML reports reside under `app/build/test-results/testDebugUnitTest/`. |
| GitHub Actions CI | `.github/workflows/ci.yml` | Runs Python syntax/unittest suite (`python-checks`) and Android unit tests + debug APK build (`android-checks`) on pushes and pull requests. |
