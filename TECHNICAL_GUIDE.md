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
|    - Persistence: Room (AppDatabase v1) + DataStore (AES-256-GCM secrets)    |
|    - Networking: OkHttp (TLS 1.3/1.2 + TOFU / system CA), UDP :5001, WoL :9|
+-----------------------------------------------------------------------------+
                                      |
             HTTPS + Bearer Token + Nonce + HMAC-SHA256 + SSE (/events, /vlc/events)
                                      v
+-----------------------------------------------------------------------------+
|                    PC Companion Server (lazy_assistant_server.py)           |
|  - Pre-import Single-Instance & Folder-Picker Subprocess Entry (--pick-folder)
|  - DualProtocolWSGIServer: Socket MSG_PEEK -> HTTP (localhost) / TLS 1.2+   |
|  - Security Middleware (server/auth*.py): Localhost/Host/CSRF + Nonce + HMAC|
|  - Modules (50 focused Python files under server/):                         |
|      config.py / config_store.py / config_backup.py / runtime_state.py      |
|      event_broker.py / web_helpers.py                                       |
|      network.py / network_adapters.py / network_diagnostics.py / tls_cert.py|
|      discovery_crypto.py (AES-256-GCM UDP Auto-Reconnect & Replay)          |
|      system_controls.py / power_controls.py (Audio, Brightness, Media, Pwr) |
|      vlc*.py (pool, broker, state, desktop, window, media, library,         |
|               subtitles, picker, episodes, next_up, history*, end_action)   |
|      autostart.py / tray*.py / updates.py / update_manifest.py              |
|      dashboard_ui.py (+ 14 static assets: split JS, CSS, fonts, qrcode)     |
|      routes_mobile*.py / routes_web*.py (REST + SSE + Static + Backups/Logs)|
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
- **Atomic Writes & Caching (`server/config_store.py`)**: `ConfigStore` uses `tempfile.mkstemp` + `os.fsync` + `os.replace`, `0600` POSIX permissions (`private_perms=True`) for both `clients.json` and `settings.json`, `threading.RLock` mutation guards, and `os.path.getmtime` cache invalidation.
- **30-Day Log Retention**: `setup_logging()` configures `TimedRotatingFileHandler(when="D", interval=1, backupCount=30)` and runs `prune_old_server_logs(retention_days=30)` on startup to delete rotated logs older than 30 days and trim timestamped lines older than 30 days from the active `lazy_assistant_server.log`. Server logs redact Admin codes and VLC HTTP passwords.

### 2.3 Networking, TLS & Encrypted LAN Rebind (`server/network.py` & `server/discovery_crypto.py`)
- **Physical Wi-Fi-First Adapter Ranking & Subnet Prefix Detection (`AdapterManager`)**:
  - Scans via `psutil.net_if_addrs()` with fallback to PowerShell `Get-NetIPAddress`, `ipconfig /all`, `ifconfig`, or `ip addr`.
  - Extracts each adapter's IPv4 CIDR `subnet_prefix` (`1..32`, fallback `24`) and exposes it across encrypted discovery replies, `/status`, `/api/web/state`, and QR payloads.
  - Penalizes virtual/VPN interfaces (`vEthernet`, `Hyper-V`, `VMware`, `VirtualBox`, `WSL`, `Docker`, `Tailscale`, `ZeroTier`, `WireGuard`, `OpenVPN`, `CloudflareWARP`, `utun`, `veth`, etc.) and APIPA (`169.254.x.x`).
  - Ranks physical Wi-Fi (`+100`) above Ethernet (`+25`) and RFC1918 subnets (`192.168.x.x`).
- **Dual HTTP/HTTPS Serving & TLS Negotiation (`DualProtocolWSGIServer`)**:
  - Sets `TCP_NODELAY = 1` on sockets.
  - Peeks 1 byte (`MSG_PEEK`); TLS handshake record (`0x16`) triggers `ssl_context.wrap_socket(...)` configured with `ssl.PROTOCOL_TLS_SERVER`, `minimum_version = ssl.TLSVersion.TLSv1_2`, and session tickets enabled (`~ssl.OP_NO_TICKET`).
  - Modern Android `OkHttp` clients negotiate **TLS 1.3** (with **TLS 1.2** available as fallback). Under RFC 8446 middlebox-compatibility rules, TLS 1.3 still sets the outer TLS record header version to `0x0303` ("TLS 1.2") while negotiating `supported_versions = TLS 1.3 (0x0304)` inside `ServerHello`; TLS 1.3 PSK session resumption (default ~5-minute OpenSSL ticket lifetime) also sends a `ServerHello` on each new socket (`sharedClient` pool, `sharedSseClient` streams, `createProbeClient` unpooled probes, or cancelled calls).
  - Non-localhost API calls over cleartext HTTP are rejected with `426 Upgrade Required` whenever TLS is active.
  - **Wireshark TLS Decryption (`SSLKEYLOGFILE`)**: To inspect decrypted HTTPS payloads locally on the PC during debugging, launch the server with `SSLKEYLOGFILE` set (e.g., PowerShell `$env:SSLKEYLOGFILE="$env:USERPROFILE\sslkeys.log"; python lazy_assistant_server.py` or bash `SSLKEYLOGFILE=~/sslkeys.log python3 lazy_assistant_server.py`) and point Wireshark (**Edit -> Preferences -> Protocols -> TLS -> (Pre)-Master-Secret log filename**) to that log file.
  - Self-signed **ECDSA P-256 (`SECP256R1`, with RSA-2048 fallback)** X.509 certificate (`TlsCertManager`) includes SubjectAltNames for `localhost`, hostname, `127.0.0.1`, detected adapter IPs, and host IP, renewing automatically within `7` days of expiry.
- **Silent Encrypted UDP Auto-Reconnect (`NetworkDiscoveryService` & `server/discovery_crypto.py`)**:
  - Polls adapter IPs every `8s`; on DHCP shift, updates `selected_adapter_ip`, sets `ip_changed = True`, and pushes `network_change` to the web dashboard SSE stream.
  - Listens silently on UDP `:5001` (no unauthenticated plaintext LAN broadcasts). Paired devices whose PC IP changed send AES-256-GCM encrypted probes keyed with their per-device 256-bit `discovery_key` and a 300-second rotating HMAC `lookup_id`; `handle_encrypted_probe_packet()` verifies AAD, timestamp, and replay (`DiscoveryReplayCache`, `DiscoveryRateLimiter`) before returning an AES-256-GCM encrypted unicast reply (`server_id`, `port`, `https`, `subnet_prefix`).

### 2.4 VLC Proxy Architecture (`server/vlc.py`, `vlc_state.py`, `vlc_desktop.py`, `vlc_media.py`, `vlc_end_action.py`)
- **Connection Pooling (`vlc_state.py`)**: `_resolve_vlc_target()` binds strictly to the server-configured `127.0.0.1` VLC port and password (client `vlc_port`/`vlc_pass` request overrides are ignored, and query params are stripped on `/vlc/status`, `/vlc/playlist`, and `/vlc/art`). Maintains per-port persistent `http.client.HTTPConnection("127.0.0.1", port)` sockets protected by `_VLC_POOL_LOCK` with single-retry stale Keep-Alive recovery. `/vlc/command` enforces `_ALLOWED_VLC_COMMANDS` and `_ALLOWED_VLC_HOTKEYS` and blocks `input=` injection.
- **Shared SSE Broker (`server/vlc.py` -> `VlcEventBroker`)**: Spawns at most one polling thread per `(vlc_port, vlc_pass)` channel (`0.5s` poll or immediate `wake_event` wakeup after `/vlc/command` or `/vlc/open`). Broadcasts only when playback state, track, volume, track selection signature (`_vlc_stream_signature`), subtitle scale, aspect/crop state, instance diagnostics, end-action state, or `>= 3s` seek jumps occur.
- **Instance Diagnostics, Credentials & Window Z-Order (`server/vlc_desktop.py`)**:
  - Scans `psutil.process_iter` to count running VLC processes and match local TCP port `vlc_port` ownership (`http_owner_pid`). Surfaces multi-window or orphaned-HTTP warnings in both the Web Dashboard and Android app.
  - `launch_vlc()` ensures HTTP settings are written to `vlcrc` via `autoconfig_vlc_lua_http()` (never passing `--http-password=` on the process command line), configures Windows `STARTUPINFO(STARTF_USESHOWWINDOW, SW_SHOWMAXIMIZED=3)`, and `bring_vlc_window_to_front()` raises and maximizes VLC's visible window across Windows/macOS/Linux.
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
- **Desktop Tray, Signed Updates & Static Dashboard Assets (`tray*.py`, `updates.py`, `dashboard_ui.py`, `server/static/*`)**: Uses `pystray` + Pillow loading `app_icon.ico` (with Pillow bolt fallback); shows live LAN IP, 6-char Admin code, active client count, VLC port/window status, and active power/finish-timer Cancel actions. `UpdateChecker` polls signed `latest.json` manifests (24h interval + manual `/api/web/updates/check`) verifying Ed25519 signatures (with pure-Python RFC 8032 fallback), enforcing `https:` artifact URLs, and rejecting downgrades. Web dashboard assets (`dashboard.html`, `dashboard.css`, `dashboard.js`, split `dashboard_*.js` modules, `qrcode.min.js`, and bundled offline `.ttf` fonts) live in `server/static/` (rendering QR codes safely on `<canvas>`) while `/favicon.ico` and `/static/app_icon.ico` serve `app_icon.ico` (`image/x-icon`). No credentials are embedded in dashboard HTML; `fetchWithCsrfRetry()` resyncs `csrf_token` from `/api/web/state` after server restarts while `is_localhost_ip()` accepts IPv4/IPv6 loopback and `::ffff:127.*`.

---

## 3. Android Application Architecture (`app/src/main/java/satti/ibraheem/`)

### 3.1 Package Layout & Responsibilities

| Package | Key Types | Role |
|---|---|---|
| Root (`satti.ibraheem`) | `MainActivity` | Edge-to-edge host Activity, lifecycle foreground/background tracking, portrait lock toggle, permission checks (`CAMERA`, `POST_NOTIFICATIONS`), top-level M3 Scaffold, Navigation Bar/Rail & modal dialogs. |
| `viewmodel` | `LazyAssViewModel`, `LazyAssUiState`, `ConnectionCoordinator`, `ConnectionSyncHelpers`, `DevicePairingCoordinator`, `HostRebindCoordinator`, `LazyAssSettingsHelpers`, `ProfileCoordinator`, `SystemControlCoordinator`, `SystemStreamController`, `UpdateCoordinator`, `VlcControlCoordinator`, `DemoTelemetryCoordinator` | Single unidirectional `StateFlow<LazyAssUiState>` (with computed `effectiveProfile`) plus specialized coordinators for heartbeat/SSE/QR-pairing/DHCP auto-rebind/TOFU/updates/Demo telemetry, profile CRUD, VLC controls, and debounced audio/brightness/power/WoL. |
| `data` | `AppDatabase`, `PcProfileDao`, `PcProfileEntity`, `LazyAssPreferencesRepository`, `PcSystemRepository`, `VlcPlaybackRepository`, `VlcCommandDispatcher`, `VlcEpisodeUtils`, `VlcNextEpisodeResolver`, `VlcResumeCoordinator`, `VlcStreamManager`, `VlcStatusMerger`, `VlcMediaSessionActions`, `VlcTrackToolsActions`, `VlcTransportActions`, `VlcVolumeSynchronizer`, `VlcPlaybackTicker`, `VlcSimulationController`, `DemoSimulationDefaults`, `VlcMediaRepository`, `PcDiscoveryRepository`, `PowerScheduleRepository` | Room database (**schema v1**; credentials encrypted via `LocalSecretBox`, excluded from Auto Backup via XML rules), Jetpack DataStore for user prefs & encrypted `deviceToken`, stateful Interactive Demo controller/defaults, and repository orchestration. |
| `network` | `NetworkClientProvider`, `TofuCertStore`, `CompanionHttpHelper`, `CompanionJsonParser`, `PcCompanionClient`, `AppUpdateRepository`, `VlcClient`, `VlcJsonParser`, `VlcBrowseJsonParser`, `VlcStreamJsonParser`, `VlcArtworkRepository`, `NetworkDiscoveryManager`, `WakeOnLanUtil` | OkHttp singleton pooling (`sharedClient` & `sharedSseClient` with LAN TOFU SHA-256 verification; `publicHttpsClient` with system-CA verification for external `https://` artwork/updates), mandatory Bearer + Nonce + HMAC-SHA256 signing, SSE line readers, encrypted UDP `:5001` rebind probes, and UDP `:9` WoL. |
| `model` | `PcProfile`, `VlcStatus`, `VlcMediaBrowseResult`, `VlcEndActionState`, `DisplayBrightnessState`, `ConnectedClient`, `DashboardControlElement`, `PowerAction`, `DiscoveredPc`, `ReconnectionState`, `AppThemeMode` | Immutable Kotlin domain models and state enums. |
| `service` | `LazyAssTileService` (+ 6 tile subclasses), `PowerSyncForegroundService`, `BackgroundTimerSyncRunner`, `VlcMediaNotificationManager`, `VlcMediaReceiver`, `PowerScheduleNotificationManager`, `PowerNotificationBuilders`, `PowerScheduleReceiver` | Android `TileService` shortcuts (`Sleep`, `Mute`, `Hibernate`, `Lock`, `Restart`, `Shutdown`; lock-screen gate `quickTilesRequireUnlock` defaults to `true`), background power-timer foreground sync service, media notification controls, and persistent countdown/finish-timer notification with Cancel action. |
| `ui` | `DashboardScreen`, `VlcScreen`, `ProfilesScreen`, `GuideScreen`, `ui/components/*`, `ui/screens/vlc/*`, `ui/screens/guide/*`, `ui/theme/*` | Jetpack Compose Material 3 adaptive screens, reorderable dashboard cards, VLC track/tools/browser/playlist/end-action bottom sheets, sticky mini player & resume/next-episode prompts, QR scanner/sharer, encrypted/redacted backup import/export, and concise Setup Guide tabs. |
| `util` | `CryptoUtil`, `LocalSecretBox`, `QrCodeUtil`, `ProfileBackupUtil`, `Ed25519Verifier`, `ReleaseUrlResolver`, `ClipboardUtil`, `RemoteVolumeKeyHandler`, `HapticFeedbackManager`, `AppLogger`, `AppToast` | HMAC-SHA256 + RFC 3986 query canonicalization + AES-GCM discovery helpers, AndroidKeyStore `LocalSecretBox`, QR `v=2` validator/encoder (`cert_fp`, `server_id`, `subnet_prefix`), PBKDF2 + AES-GCM encrypted or redacted profile backups, Ed25519 update verification, `EXTRA_IS_SENSITIVE` clipboard helper, hardware volume key routing, haptic engine, ring-buffer logger. |

### 3.2 Key Client-Side Flows
- **TOFU & Pre-Pinned TLS (`NetworkClientProvider.kt`)**: Custom `X509TrustManager` + `HostnameVerifier` pins the SHA-256 leaf certificate fingerprint per host and `server_id` (`TofuCertStore` backed by `SharedPreferences`). QR pairing (`v=2`) pre-pins `cert_fp` prior to dialing; mismatches raise `SSLPeerUnverifiedException` and prompt the user via `TlsMismatchDialog` (Re-trust or Re-scan QR). External `https://` artwork and update fetches use `publicHttpsClient` (standard system-CA verification, cleartext blocked via `android:usesCleartextTraffic="false"`).
- **QR Payload (`v=2`) Verification**: `QrCodeUtil` encodes/decodes `lazyass_connection` `v=2` JSON payloads (`server_id`, `host`, `subnet_prefix`, `port`, `vlc_port`, `https`, `role`, `os`, `ts`, `cert_fp`, `sig`)—omitting `token`/`vlc_pwd`, rejecting unpinned `v=1` payloads, never using the Admin code as an HMAC key, and returning an empty signature when `cert_fp` is blank—and forwards `(ts, sig, host, port, cert_fp)` to `POST /pair` so the server validates HMAC authenticity and 10-minute freshness before issuing a per-device token and `discovery_key`. Guest clients receive `403` on `GET /clients` (handled silently on Android).
- **Debounced Telemetry, Power Timers & Directed WoL**:
  - `SystemControlCoordinator` debounces rapid slider changes for volume and brightness while updating local state optimistically.
  - `PowerConfirmationDialog` offers preset and custom power timers (`1..1440` min with `-5m`/`+5m` steppers); `PowerScheduleRepository` + `PowerScheduleNotificationManager` surface ongoing countdowns and fire a 60-second high-priority pre-expiration warning (`CHANNEL_WARNING_ID`, `NOTIFICATION_ID_POWER_WARNING = 2004`) with a Cancel action.
  - `WakeOnLanUtil` broadcasts Magic Packets to arbitrary CIDR directed subnet broadcasts (`deriveDirectedBroadcast(hostIp, subnetPrefixLength)`), active OS interface broadcasts, and fallback `255.255.255.255`.
  - `VlcPlaybackRepository` delegates timeline ticks to `VlcPlaybackTicker`, syncs SSE/poll snapshots via `VlcStreamManager` + `VlcStatusMerger`, uses a `Mutex` + sequence counter (`videoToolsSeq` / `pendingVideoToolsOps`) so rapid Aspect Ratio / Crop taps aren't overwritten by stale SSE snapshots, and syncs notification shade media controls.
- **Interactive Demo Simulation Architecture (`DemoSimulationDefaults.kt` & `VlcSimulationController.kt`)**:
  - `LazyAssUiState.effectiveProfile` resolves `selectedProfile ?: DemoSimulationDefaults.demoProfile` whenever `isSimulatedMode` is enabled, allowing Dashboard, VLC, QR Invite, Power Timers, and Settings cards to function identically even with zero Room profiles.
  - `VlcSimulationController` maintains mutable Demo playback mode (`VIDEO`, `AUDIO`, `OFFLINE`), persistent playlist items, recent history (capped at 4), folder navigation (`/Simulated/Movies/Sci-Fi` and `/Simulated/Series`), spinning vinyl metadata, and simulated end-of-playback countdowns without touching live network sockets.
  - `DemoTelemetryCoordinator` & `SystemControlCoordinator` support live role toggling (`A7K9M2` Admin / `G2U4E8` Guest codes), simulated client revocation, Standby-to-Online Wake-on-LAN recovery, multi-monitor vs. unsupported display toggles, and clean state reset when exiting Demo Mode.

---

## 4. Cryptography & Security Summary

| Mechanism | Algorithm / Scope | Purpose |
|---|---|---|
| Transport Security | TLS 1.2+ (negotiates TLS 1.3 w/ TLS 1.2 fallback; ECDSA P-256 SAN cert w/ RSA-2048 fallback) + Android TOFU/`cert_fp` pinning + `426` cleartext rejection | Encrypts all mobile payloads and pins host identity across restarts and DHCP IP shifts. |
| API Authentication | 48-hex Master Token / 32-hex Per-Device Token (`hmac.compare_digest`), fail-closed `401`, Admin-only `GET /clients` (`403` for Guests) | Authenticates mobile requests; supports individual device revocation, RBAC separation, and 1-click master token rotation. |
| Request Integrity & Anti-Replay | Mandatory `HMAC-SHA256(key, f"{ts}\n{nonce}\n{METHOD}\n{canonical_path}\n{body}")`, `±120s` window + `RequestNonceCache` | Prevents tampering (including query param reordering) and packet replay on all authenticated routes. |
| QR Pairing & Rate Limiting | `HMAC-SHA256(high_entropy_token, f"v=2&host={h}&port={p}&role={r}&ts={ts}&cert_fp={fp}")`, `600s` TTL, 6-char alphanumeric Admin code + `PairRateLimiter` (`429`) | Rejects legacy 4-digit PINs and unpinned `v=1` QR payloads; prevents QR escalation, offline cracking, and brute-force guessing against `/pair`. |
| Encrypted UDP Rebind | `AES-256-GCM` + rotating `8`-byte HMAC `lookup_id` (`300s` bucket) + AAD + replay filter | Silently recovers paired PCs after DHCP IP shifts without plaintext LAN broadcasts. |
| Credential Storage & Backups | `AndroidKeyStore` AES-256-GCM (`LocalSecretBox`), `EXTRA_IS_SENSITIVE` clipboard flag (API 33+), `allowBackup="true"` with DB/DataStore/TOFU exclusions, `0o600` POSIX server JSON, PBKDF2-HMAC-SHA256 (`120k`) + AES-GCM backups | Protects tokens, VLC passwords, Admin codes, and discovery keys at rest, in clipboard copies, and in portable exports. |
| Localhost Web Isolation | Loopback IP allowlist + loopback `Host` header check + Origin check + `X-CSRF-Token`, `<canvas>` QR rendering, zero HTML-embedded secrets | Prevents remote access, DNS rebinding, and DOM injection against the host console dashboard. |
| Media & VLC Sandboxing | `os.path.realpath` + `os.path.commonpath` allowlist, URL scheme allowlist, `/vlc/command` allowlist (no `input=` or target overrides), `vlcrc` creds | Prevents filesystem traversal, command/target injection, and OS process-list password leaks. |

---

## 5. CLI Arguments, Environment Variables & Windows Packaging

### 5.1 Companion CLI Flags (`server/config.py`)
- `-p, --port <PORT>` (env `LAZY_ASSISTANT_PORT`, default `5000`)
- `-t, --token <TOKEN>` (overrides auto-generated `master_token`)
- `--pin <CODE>` (overrides auto-generated 6-character alphanumeric `admin_pin`)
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
   - `version_info.txt` embeds matching PE version metadata (`X.Y.Z.0`), kept synchronized with `version.json`, `installer.iss` (`MyAppVersion`), and `server.config.SERVER_VERSION` (`X.Y.Z`).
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
