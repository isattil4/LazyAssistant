# Lazy Assistant (Lazy Ass) — Codebase Documentation & Architecture Guide

## 1. Executive Summary & Architecture Overview

**Lazy Assistant (Lazy Ass)** is a native Android application built using **Kotlin** and **Jetpack Compose (Material Design 3)**, paired with a cross-platform modular Python PC companion server (`lazy_assistant_server.py` + `server/` package), designed for secure local network (LAN) remote control and telemetry of computers running Windows, Linux, or macOS.

### Key Capabilities
- **Silent Encrypted Auto-Reconnect Discovery**: Paired devices recover moved PCs across DHCP IP changes using AES-256-GCM encrypted UDP probes and unicast replies on port `5001` (`server/discovery_crypto.py`) with rotating `lookup_id`s, per-IP rate limiting, and nonce replay filtering (no cleartext LAN broadcasts).
- **HTTPS (TLS 1.3/1.2) with TOFU & `cert_fp` Pinning**: The companion server auto-generates a self-signed SAN certificate (`cert.pem`/`key.pem` using ECDSA P-256 with RSA-2048 fallback) with automatic expiry renewal, serves HTTP and TLS over the same port via socket peek (`DualProtocolWSGIServer`), and rejects remote cleartext calls with `426`. The Android client pins host & `server_id` SHA-256 fingerprints (`TofuCertStore`).
- **Mandatory Nonce + HMAC-SHA256 & Role-Based QR / Admin Code Pairing**:
  - Requires **Bearer/Device Token + Timestamp (`±120s`) + Nonce (`RequestNonceCache`) + HMAC-SHA256** over canonicalized paths/queries on every authenticated mobile call, with per-device tokens (`clients.json`).
  - Supports rate-limited **6-character alphanumeric Admin code pairing** (`429` after 5 failures/5 min; legacy 4-digit PINs rejected) and **Scan & Go `v=2` QR Pairing** (`Admin` and `Guest` profiles strictly enforcing `cert_fp` when TLS is active, 10-minute expiry, no embedded tokens/passwords or unpinned `v=1` fallback). `GET /clients` is Admin-only (`403` for Guests).
- **Embedded Localhost Web Management Dashboard & System Tray**:
  - Served at `http://localhost:5000` (strictly restricted to loopback IP + loopback `Host` header + `Origin` + per-session `X-CSRF-Token`, with no credentials injected in HTML) alongside a cross-platform `pystray` system tray controller (`server/tray.py`) and OS Login Autostart toggle (`server/autostart.py`).
  - Displays live Admin/Guest `<canvas>` pairing QR codes with bundled offline fonts, physical Wi-Fi-first network adapter selection (virtual/VPN adapters excluded), master auth token rotation, 6-char Admin code randomization, server config backup export/import, redacted in-dashboard log viewer, Guest policy controls (rename, role change, revoke all Guests), 1-click VLC HTTP auto-configuration, multi-instance VLC focus/close-extra actions, allowlisted PC media folders with native OS folder picker, active power timer & VLC finish-timer banners with **Cancel** actions, paired client revocation, one-click update install, and `/favicon.ico`.
- **Remote Power Management & Scheduled Timers**: Immediate or delayed Shutdown & Restart (`1–1440` min custom slider/steppers with 60-second high-priority pre-expiration warning notifications), Sleep, Hibernate, Lock, and Cancel actions in Android, PC tray, and PC web dashboard (Admin role).
- **Wake-on-LAN (WoL)**: Magic Packet broadcast over UDP port `9` targeting arbitrary CIDR directed subnet broadcasts (persisted per profile from discovery/QR/manual edit), active OS interface broadcasts, and `255.255.255.255`.
- **System Audio, Media & Display Controls**: Real-time master volume/mute controls, universal OS media key controls, and multi-monitor display brightness adjustments with debounced slider updates.
- **VLC Media Player Remote, Resume, Allowlisted Browser & Finish Timers**: Real-time track metadata, timeline scrubbing, seek jumps, volume boost (up to 200%), audio/subtitle/delay/scale/aspect-ratio/crop controls, maximized 1-tap launch, safe allowlisted folder browsing + whole-folder queueing + external subtitle loading + stream opening, watch history resume/next-episode prompts (`vlc_watch_history.json`, capped at 300 KB) + compact sticky mini player, armable end-of-playback power actions (`After Track` / `After Playlist`), and multiplexed SSE streaming via `/vlc/*`.
- **Real-Time Multi-Client Sync (SSE)**: Server-Sent Events (`/events`, `/vlc/events`, `/api/web/events`) synchronize state updates, scheduled power timers, client revocations, and token rotation events across connected devices.
- **Full Interactive Demo Mode**: Built-in simulated workstation (`DemoSimulationDefaults` + `VlcSimulationController`) accessible directly from onboarding (**Try Interactive Demo**) or Settings, allowing full showcase of Admin/Guest roles, 6-char Admin code pairing (`A7K9M2`/`G2U4E8`), Admin QR sharing, LAN discovery, PC Standby/Wake-on-LAN recovery, 65s scheduled power timers, multi-monitor vs. unsupported display states, and Video/Music/Offline VLC playback + mutable playlist/media browser flows.
- **Modular Dashboard & Quick Settings Tiles**: Reorderable dashboard control modules persisted in DataStore (with Power Controls pinned at top), pull-to-refresh on Dashboard and VLC screens, hardware volume-key control (`RemoteVolumeKeyHandler`), Ed25519-verified in-app update checking, plus **6 Android Quick Settings tiles** (`Sleep`, `Mute`, `Hibernate`, `Restart`, `Lock`, `Shutdown`).

### System Architecture Topology
```text
+-----------------------------------------------------------------------+
|                        Android Application                            |
|                    (Jetpack Compose UI + M3)                          |
+-----------------------------------------------------------------------+
       |                        |                         |
       v                        v                         v
+-------------------+  +------------------+  +--------------------------+
| LazyAssViewModel  |  | AppDatabase      |  | LazyAssPreferencesRepo   |
| + Coordinators    |  | (Room Profiles)  |  | (DataStore Settings)     |
+-------------------+  +------------------+  +--------------------------+
       |
       +-------------------+--------------------+-----------------------+
       |                   |                    |                       |
       v                   v                    v                       v
+------------+  +--------------------+  +----------------+  +------------------+
| WoL Utility|  | Discovery Manager  |  | PcSystemRepo / |  | VlcPlaybackRepo/ |
| (UDP :9)   |  | (UDP :5001)        |  | PowerSchedRepo |  | VlcMediaRepo     |
+------------+  +--------------------+  +----------------+  +------------------+
                                                |
                   +----------------------------+ (HTTPS TLS 1.2+ / HMAC-SHA256)
                   v
+-----------------------------------------------------------------------+
|                       Host PC (Target Device)                         |
|                                                                       |
|  +-----------------------------------------------------------------+  |
|  |  Python Companion Server (lazy_assistant_server.py + server/)   |  |
|  |  - config.py / config_store.py / config_backup.py / runtime_state |  |
|  |  - network.py / network_adapters / network_diagnostics / tls_cert   |  |
|  |  - discovery_crypto.py / event_broker.py / web_helpers.py         |  |
|  |  - auth.py / auth_clients.py / auth_guards.py                     |  |
|  |  - system_controls.py / power_controls.py                         |  |
|  |  - vlc*.py (pool, broker, state, desktop, window, media, library, |  |
|  |    subtitles, picker, episodes, next_up, history*, end_action)    |  |
|  |  - autostart.py / tray*.py / updates.py / update_manifest.py      |  |
|  |  - routes_mobile*.py / routes_web*.py / dashboard_ui.py + static/*|  |
|  +-----------------------------------------------------------------+  |
|                                                                       |
|  +-----------------------------------------------------------------+  |
|  |             VLC Media Player HTTP Interface (:8080)             |  |
|  +-----------------------------------------------------------------+  |
+-----------------------------------------------------------------------+
```

---

## 2. Package & Module Reference

### 2.1. Root Application Package (`satti.ibraheem`)

#### `MainActivity.kt`
- **Class**: `MainActivity : ComponentActivity`
- **Role**: Entry point for the Android runtime.
- **Functionality**:
  - Enables edge-to-edge display (`enableEdgeToEdge()`) and attaches `LazyAssViewModel`.
  - Tracks foreground/background lifecycle state to pause background polling when inactive.
  - Configures the top-level `Scaffold`, theme modes (`SYSTEM`, `DARK`, `LIGHT`, `PITCH_BLACK`), adaptive navigation bar/rail, snackbars, and modals (`SettingsDialog`, `ConnectionStatusDialog`, `QrScanDialog`, `QrShareDialog`, `LoggingDialog`, `ProfileExportImportDialog`).
  - Routes across 4 main destinations: **Dashboard**, **VLC Remote**, **PC Profiles**, and **Setup Guide**.

---

### 2.2. Data Persistence & Repository Layer (`satti.ibraheem.data`)

- **`AppDatabase.kt` / `PcProfileEntity.kt` / `PcProfileDao.kt`**: Room SQLite storage (schema **v1**) for saved `PcProfile` records (`host`, `agentPort`, `vlcPort`, `vlcPassword`, `macAddress`, `isWolEnabled`, `osType`, `isDefault`, `authToken`, `useHttps`, `role`, `subnetPrefixLength`, `serverId`, `discoveryKey`). Sensitive fields (`authToken`, `vlcPassword`, `discoveryKey`) are encrypted at rest via `LocalSecretBox` (`AndroidKeyStore` AES-256-GCM). Android Auto Backup remains enabled with `backup_rules.xml` / `data_extraction_rules.xml` excluding `lazyass_db*`, `datastore/lazyass_settings.preferences_pb`, and `lazyass_tofu_certs.xml`.
- **`LazyAssPreferencesRepository.kt`**: Jetpack DataStore repository persisting theme mode, haptic intensity, custom dashboard module ordering, default VLC seek interval, monitoring interval, portrait-lock setting, Quick Tile unlock gate (`quickTilesRequireUnlock` defaulting to `true`), encrypted `deviceToken`, and per-installation device identity (`deviceId`).
- **`PcSystemRepository.kt`**: Coordinates host system API calls (status, audio, brightness, media keys, power actions, pairing, client management, SSE event stream) through `PcCompanionClient`.
- **`PcDiscoveryRepository.kt`**: Wraps `NetworkDiscoveryManager` encrypted UDP rebind probes into clean flows for `HostRebindCoordinator`/UI.
- **`PowerScheduleRepository.kt`**: Tracks active delayed Shutdown/Restart countdowns, syncs with `PowerScheduleNotificationManager`, triggers 60-second pre-expiration warning notifications/haptics, and handles cancellation from UI or notification actions (including simulated Demo profile fallback).
- **`VlcMediaRepository.kt`, `VlcPlaybackRepository.kt` (+ `VlcCommandDispatcher`, `VlcEpisodeUtils`, `VlcNextEpisodeResolver`, `VlcResumeCoordinator`, `VlcStreamManager`, `VlcStatusMerger`, `VlcMediaSessionActions`, `VlcTrackToolsActions`, `VlcTransportActions`, `VlcVolumeSynchronizer`, `VlcPlaybackTicker`, `VlcNotificationSync`, `VlcPlaybackSessionHost`, `VlcSessionHost`), `VlcSimulationController.kt` (+ `VlcSimulationLibraryHelper`, `VlcSimulationPresets`) & `DemoSimulationDefaults.kt`**: Manages VLC telemetry polling/SSE streaming, playback/seek/volume/track/AV-tool actions, allowlisted PC media browsing/folder queueing/external subtitles/opening, resume & next-episode coordination, end-of-playback finish timers, stateful Interactive Demo orchestration, and `VlcMediaNotificationManager` notification synchronization.

---

### 2.3. Domain Models (`satti.ibraheem.model`)

- **`PcProfile.kt`**: Target PC configuration including `useHttps`, `role` (`"admin"` or `"guest"`), `authToken`, `agentPort`, `vlcPort`, `subnetPrefixLength` (`1..32`, default `24`), `serverId`, `discoveryKey`, and WoL MAC address.
- **`DiscoveredPc.kt`**: Verified LAN-rebound PC entry returned from encrypted UDP `:5001` probe responses.
- **`DashboardControlElement.kt`**: 4 reorderable dashboard control cards (`SYSTEM_VOLUME`, `UNIVERSAL_MEDIA`, `DISPLAY_BRIGHTNESS`, `VLC_PLAYER`). `POWER_CONTROLS` is rendered as a fixed top card on the Dashboard.
- **`PowerAction.kt`**: `SHUTDOWN`, `HIBERNATE`, `SLEEP`, `RESTART`, `LOCK`, `WAKE_ON_LAN` (plus timer cancellation handled via dedicated `/power/cancel` control).
- **`SystemAudioStatus.kt`**, **`SystemMediaAction.kt`**, **`DisplayBrightnessState.kt`**: Typed telemetry and control models (including multi-monitor support).
- **`VlcStatus.kt`**: VLC playback state, track metadata, progress percentage, formatted durations, audio/subtitle tracks, subtitle scale, A/V sync delays, aspect/crop state, instance diagnostics, armed `VlcEndActionState`, and playlist items.
- **`ConnectedClient.kt`**: Paired client entry (`deviceId`, `name`, `role`, `lastIp`, `isActive`) and SSE event envelope (`SystemBroadcastEvent`).
- **`ReconnectionState.kt`**, **`AppThemeMode.kt`**, **`AppLogEntry.kt`**.

---

### 2.4. Networking Layer (`satti.ibraheem.network`)

- **`NetworkClientProvider.kt` (`TofuCertStore`)**:
  - Provides shared `OkHttpClient` instances (`sharedClient`, `sharedSseClient`) with connection pooling and timeouts tailored for LAN usage, plus `publicHttpsClient` (standard system-CA verification) for external `https://` artwork URLs.
  - Implements **Trust-On-First-Use (TOFU)** TLS certificate verification (`TofuCertStore`), pinning each host's and `server_id`'s self-signed SHA-256 certificate fingerprint and failing closed on unexpected certificate changes.
- **`CompanionHttpHelper.kt`**:
  - Builds `http://` / `https://` base URLs (`useHttps` defaults to `true`).
  - Attaches `Authorization: Bearer <token>`, `X-LazyAssistant-Token`, `X-Device-Id`, `X-Device-Name`, `X-LazyAssistant-Timestamp` (epoch ms), `X-LazyAssistant-Nonce` (128-bit random hex), and `X-LazyAssistant-Signature` (HMAC-SHA256 over `f"{ts}\n{nonce}\n{METHOD}\n{canonical_path}\n{BODY}"`).
  - Extracts structured HTTP error messages for diagnostics.
- **`PcCompanionClient.kt` (+ `CompanionJsonParser.kt`)**: Handles `/status`, `/pair`, `/power/*`, `/audio/*`, `/display/*`, `/media/*`, `/clients` (Admin-only; `403` handled silently for Guests), `/clients/revoke`, `/updates/check`, and `/events` SSE streams.
- **`AppUpdateRepository.kt`**: Checks signed `latest.json` releases with `Ed25519Verifier` and `https:` URL validation (`ReleaseUrlResolver`).
- **`VlcClient.kt` (+ `VlcJsonParser.kt`, `VlcBrowseJsonParser.kt`, `VlcStreamJsonParser.kt`) & `VlcArtworkRepository.kt`**: Communicates exclusively through the companion server's authenticated `/vlc/*` proxy (`/vlc/status`, `/vlc/command`, `/vlc/launch`, `/vlc/media/*`, `/vlc/open`, `/vlc/subtitle/load`, `/vlc/resume*`, `/vlc/playlist`, `/vlc/art`, `/vlc/end-action*`, `/vlc/events`), restricting external artwork fetches to `https://` via `publicHttpsClient`.
- **`NetworkDiscoveryManager.kt`**: Sends AES-256-GCM encrypted UDP probes on port `5001` (`findMovedPairedPc`) and verifies encrypted `server_id`-bound unicast replies.
- **`WakeOnLanUtil.kt`**: Constructs 102-byte WoL Magic Packets and broadcasts over UDP port `9` to arbitrary CIDR directed subnet broadcasts (`subnetPrefixLength`), active OS interface broadcast addresses, and `255.255.255.255`.

---

### 2.5. Utilities, Services & ViewModel

- **`LocalSecretBox.kt`**: Hardware-backed `AndroidKeyStore` AES-256-GCM encryption wrapper for Room/DataStore credentials (`enc:v1:` envelope).
- **`QrCodeUtil.kt`**: Parses/validates `lazyass_connection` `v=2` JSON QR payloads (`server_id`, `host`, `subnet_prefix`, `port`, `vlc_port`, `https`, `role`, `os`, `ts`, `cert_fp`, `sig`)—omitting reusable `token` and `vlc_pwd` fields, requiring `cert_fp` signatures, and removing unpinned `v=1` fallback—and generates profile QR codes for sharing between devices.
- **`ProfileBackupUtil.kt`**: Exports/imports either PBKDF2 (`120k`) + AES-256-GCM encrypted `v=2` backups or secret-redacted JSON backups (including `subnetPrefixLength`, `serverId`, and `discoveryKey` in encrypted mode).
- **`Ed25519Verifier.kt` & `ReleaseUrlResolver.kt`**: Verifies Ed25519 update manifest signatures and restricts download URLs to `https://`.
- **`ClipboardUtil.kt`**: Copies text with `ClipDescription.EXTRA_IS_SENSITIVE` on API 33+ for sensitive pairing/token values.
- **`RemoteVolumeKeyHandler.kt`**: Routes hardware side volume button presses to PC or VLC volume when enabled in Settings.
- **`HapticFeedbackManager.kt`**: Configurable haptic intensity (`OFF`, `SUBTLE`, `MEDIUM`, `STRONG`).
- **`AppLogger.kt` & `AppToast.kt`**: In-app diagnostic ring-buffer logger viewable via `LoggingDialog`.
- **`CryptoUtil.kt`**: Cryptographic primitives (HMAC-SHA256 request signing, RFC 3986 query canonicalization, 128-bit request nonces, Base64/token helpers, and AES-256-GCM encrypted UDP discovery helpers).
- **`LazyAssTileService.kt`**: **6 Android Quick Settings `TileService` classes** (`Sleep`, `Mute`, `Hibernate`, `Restart`, `Lock`, `Shutdown`), guarded by default device-unlock protection (`quickTilesRequireUnlock = true`).
- **`PowerSyncForegroundService.kt` & `BackgroundTimerSyncRunner.kt`**: Data-sync foreground service keeping scheduled power-timer countdowns accurate in the background.
- **`VlcMediaNotificationManager.kt` & `VlcMediaReceiver.kt`**: Foreground/lock-screen media playback notification and action broadcast receiver.
- **`PowerScheduleNotificationManager.kt`, `PowerNotificationBuilders.kt` & `PowerScheduleReceiver.kt`**: Ongoing power-timer countdown notification, 1-minute high-priority pre-expiration warning notification, VLC finish-timer notification, and notification **Cancel** action receiver.
- **`LazyAssViewModel.kt`**, **`LazyAssUiState.kt`**, **`ConnectionCoordinator.kt`**, **`ConnectionSyncHelpers.kt`**, **`DevicePairingCoordinator.kt`**, **`HostRebindCoordinator.kt`**, **`LazyAssSettingsHelpers.kt`**, **`ProfileCoordinator.kt`**, **`SystemControlCoordinator.kt`**, **`SystemStreamController.kt`**, **`UpdateCoordinator.kt`**, **`VlcControlCoordinator.kt`**, **`DemoTelemetryCoordinator.kt`**: Coordinate repositories, `effectiveProfile` resolution, debounced volume/brightness sliders, periodic health polling, QR/Admin code pairing, DHCP auto-rebind, TOFU certificate prompts, SSE event subscriptions, power timers, update checks, Demo showcase controls, and `UiActions`.

---

### 2.6. UI Layer (`satti.ibraheem.ui`)

- **Screens (`ui/screens`)**:
  - `DashboardScreen.kt`: Onboarding card with **Try Interactive Demo** CTA, collapsible `DemoShowcaseBanner` when active, connection status card + pull-to-refresh + `PowerControlGrid` (fixed top, with `PowerConfirmationDialog` custom 1–1440m timer picker) + reorderable control cards (`SystemVolumeCard`, `SystemMediaCard`, `DisplayBrightnessCard`, `VlcQuickPlayerCard`).
  - `VlcScreen.kt`: Dedicated VLC remote with pull-to-refresh, `VlcDemoShowcaseStrip` switcher (`Video` / `Music` / `Offline`), `VlcOfflineLaunchCard`, and sheets (`VlcPlayerControls`, `VlcTimelineScrubber`, `VlcPlaylistSheet`, `VlcTrackSelectorSheet`, `VlcToolsSheet`, `VlcMediaBrowserSheet`, `VlcEndActionSheet`).
  - `ProfilesScreen.kt`: Saved profiles list, **Try Interactive Demo** / **Exit Demo Mode** onboarding card, `HostRebindCoordinator`-backed LAN rebind action, and QR scanning (`QrScanDialog`) and sharing (`QrShareDialog`).
  - `GuideScreen.kt` (`ui/screens/guide/`): Interactive tabbed setup guide (`GuideTab`: `START`, `VLC`, `SHORTCUTS`, `HELP` backed by `GuideServerTab`, `GuideVlcTab`, `GuideFeaturesTab`, `GuideSecurityTab`).
- **Settings (`ui/components/settings`)**: Modular cards for Appearance, Monitoring, Haptics, VLC settings, Multi-Device Pairing (with live Demo PIN hints), Quick Tiles, and Diagnostics.

---

### 2.7. Host Companion Server (`lazy_assistant_server.py` + `server/`)

A standalone, cross-platform Python server (`Windows`, `macOS`, `Linux`) structured into focused `server/` modules for direct Python execution or packaging into a Windows installer via PyInstaller + Inno Setup (`installer.iss`):

1. **Pre-Flask Single-Instance & Folder Picker Subprocess Entry (`lazy_assistant_server.py`)**:
   - Handles `--pick-folder` cleanly on a standalone process main thread when frozen.
   - Probes `127.0.0.1:<port>` early on startup; if already listening, opens `http://localhost:<port>` in the default browser and exits immediately.
   - Registers a Windows named mutex (`LazyAssistantSingleInstanceMutex`) for Inno Setup upgrade coordination.
2. **Thread-Safe Config, Backup, Runtime State & Log Retention (`server/config.py`, `config_store.py`, `config_backup.py`, `runtime_state.py`, `event_broker.py`)**:
   - Stores mutable files (`clients.json`, `settings.json`, `vlc_watch_history.json`, `cert.pem`, `key.pem`, `lazy_assistant_server.log`) in `USER_DATA_DIR` (`%LOCALAPPDATA%\LazyAssistant\` on Windows) with automatic startup migration from legacy sidecar files (`migrate_legacy_user_files`), 30-day log pruning (`prune_old_server_logs`), and 300 KB watch-history capping.
   - `ConfigStore` persists JSON files with `0600` POSIX permissions (`private_perms=True`), atomic temp writes (`os.fsync` + `os.replace`), and `os.path.getmtime` caching. `runtime_state.py` manages thread-safe settings plus 6-character alphanumeric Admin code generation/validation. `config_backup.py` handles backup export/import (rejecting legacy 4-digit PINs). `event_broker.py` manages system and dashboard SSE subscriber queues.
3. **Physical-Only, Wi-Fi-First Adapter Management, TLS & Encrypted Rebind (`server/network.py`, `network_adapters.py`, `network_diagnostics.py`, `tls_cert.py`, `discovery_crypto.py`)**:
   - `AdapterManager` filters virtual/VPN interfaces (`vEthernet`, `Hyper-V`, `VMware`, `VirtualBox`, `WSL`, `Docker`, `Tailscale`, `ZeroTier`, `WireGuard`, `OpenVPN`, `CloudflareWARP`, `utun`, `veth`, etc.), prioritizes physical Wi-Fi ahead of Ethernet, and tracks DHCP IP shifts.
   - `TlsCertManager` + `DualProtocolWSGIServer` serve HTTP (localhost dashboard) and TLS 1.3/1.2 (ECDSA P-256 SAN auto-cert) over the same port via `MSG_PEEK`. `NetworkDiscoveryService` + `discovery_crypto.py` answer AES-256-GCM encrypted UDP `:5001` rebind probes from paired devices.
4. **Auth, System Controls, VLC Proxy & Tray (`server/auth*.py`, `system_controls.py`, `power_controls.py`, `vlc*.py`, `autostart.py`, `tray*.py`, `update*.py`)**:
   - `auth.py`, `auth_clients.py`, `auth_guards.py`: Enforce fail-closed Bearer/device token + mandatory Nonce + HMAC-SHA256 replay-protected auth (`±120s`), `PairRateLimiter` (`429`), strict `cert_fp`-bound `v=2` QR enforcement when TLS is active, Admin-only `GET /clients` (`403` for Guests), remote TLS enforcement (`426`), `@require_admin` RBAC, and localhost IP + `Host` header + Origin + `X-CSRF-Token` dashboard isolation.
   - `system_controls.py` & `power_controls.py`: OS volume/mute, brightness, media keys, and power actions (including `scheduled_power` timer state & Windows `shutdown /a` abort support).
   - **Modular VLC Stack** (`vlc.py`, `vlc_broker.py`, `vlc_pool.py`, `vlc_state.py`, `vlc_state_commands.py`, `vlc_state_parse.py`, `vlc_desktop.py`, `vlc_window.py`, `vlc_media.py`, `vlc_library.py`, `vlc_subtitles.py`, `vlc_picker.py`, `vlc_episodes.py`, `vlc_next_up.py`, `vlc_history*.py`, `vlc_payload_utils.py`, `vlc_end_action.py`): HTTP keep-alive pooling, shared `VlcEventBroker` SSE stream, window focus/close-extra controls, allowlisted folder browsing + queueing + external subtitles + native OS folder dialog, episode/resume history tracking (300 KB cap), and end-of-playback power scheduler.
   - `tray.py`, `tray_labels.py`, `tray_utils.py`, `autostart.py`, `updates.py`, `update_manifest.py`: Native `pystray` tray menu (using `app_icon.ico`, showing live IP, 6-char Admin code, VLC status, active power/finish timer **Cancel** options, and Login Autostart toggle), OS autostart registration, and Ed25519 + SHA-256 signed `latest.json` update checking & installation (`UpdateChecker`).
5. **Extracted Localhost Web Dashboard (`server/dashboard_ui.py` + `server/static/*`, `routes_mobile*.py`, `routes_web*.py`, `web_helpers.py`)**:
   - **14 allowlisted static assets** under `server/static/` (`dashboard.html`, `dashboard.css`, `dashboard.js`, split modules `dashboard_clients.js`, `dashboard_diagnostics.js`, `dashboard_help.js`, `dashboard_modal_api.js`, `dashboard_qr.js`, `dashboard_render.js`, `dashboard_render_panels.js`, `dashboard_vlc.js`, `qrcode.min.js`, bundled offline fonts `plus_jakarta_sans.ttf` & `jetbrains_mono.ttf`) plus `/favicon.ico` (`app_icon.ico`, PyInstaller `_MEIPASS` aware), served strictly to `127.0.0.1` / `::1` / `::ffff:127.*` with per-session CSRF token exposed via `/api/web/state` (no credentials embedded in HTML).

---

## 3. Maintenance & Developer Workflows

### Android Build & Verification
```bash
# Compile debug APK
gradle :app:assembleDebug

# Run JVM Unit & Robolectric Tests
gradle :app:testDebugUnitTest
```
> Automated GitHub Actions CI (`.github/workflows/ci.yml`) runs both Python (`py_compile` + `unittest`) and Android (`gradle :app:testDebugUnitTest :app:assembleDebug`) checks on pushes and pull requests.

### Running the Python Companion Server
```bash
# Install dependencies
pip install flask psutil pycaw comtypes cryptography screen_brightness_control pystray pillow

# Start server (opens http://localhost:5000 automatically)
python lazy_assistant_server.py
```

#### CLI Command-Line Arguments Reference
| Argument | Short | Default | Description |
|---|---|---|---|
| `--port <PORT>` | `-p` | `5000` | Companion HTTP/HTTPS listening port. |
| `--token <TOKEN>` | `-t` | Auto-generated | Override master authentication token. |
| `--pin <CODE>` | — | Auto-generated | Override 6-character alphanumeric Admin pairing code. |
| `--adapter <NAME\|IP\|INDEX>` | `-a` | Auto (Wi-Fi first) | Preferred physical network adapter name, IP, or index. |
| `--cert <PATH>` | — | `<USER_DATA_DIR>/cert.pem` | TLS certificate path. |
| `--keyfile <PATH>` | — | `<USER_DATA_DIR>/key.pem` | TLS private key path. |
| `--data-dir <DIR>` | — | OS User Data Dir | Override directory for settings, clients, TLS certs, and logs. |
| `--vlc-port <PORT>` | — | `8080` | VLC HTTP interface port. |
| `--vlc-password <PASS>` | `--vlc-pass` | `""` | VLC HTTP password. |
| `--no-browser` | — | `False` | Do not auto-open `http://localhost:<port>` on launch. |
| `--no-tray` | — | `False` | Force headless server mode without system tray icon. |
| `--pick-folder` | — | `False` | Internal helper mode to launch a clean Tk folder picker subprocess. |

### Version Management (`version.json` & `scripts/bump_version.py`)
`version.json` is the single source of truth for both the Android app (`versionName`, `versionCode` read in `app/build.gradle.kts`) and the PC companion server (`SERVER_VERSION` in `server/config.py`). Run `python3 scripts/bump_version.py --both --patch` (or `--app` / `--server` independently) to bump versions and automatically sync `app/build.gradle.kts`, `server/config.py`, `version_info.txt`, and `installer.iss`.

### Building & Signing the Windows `.exe` & Installer
See [BUILD_WINDOWS_EXE.md](BUILD_WINDOWS_EXE.md) for the complete PyInstaller (`--onedir --windowed --noupx`), `app_icon.ico`, `version_info.txt`, `installer.iss` (Inno Setup 6), and Microsoft Authenticode (`signtool.exe`) instructions.

---

## 4. Operational Setup Notes

1. **QR Code & 6-Char Admin Code Pairing**:
   - Open `http://localhost:5000` on the host PC, choose **Admin (Full Access)** or **Guest (Media Only)**, and scan the `<canvas>` QR code in the Android app (**PC Profiles > Scan QR**), or enter the 6-character Admin code manually in App Settings.
   - QR codes remain stable across polling ticks and only regenerate when the host IP changes, VLC port changes, credentials rotate, or you click **Refresh QR**.
2. **VLC Media Player & Folder Allowlist Setup**:
   - Click **Auto-Configure VLC (1-Click)** in the companion dashboard (updates `vlcrc` with a random password and configures Lua HTTP + single-instance mode), and pin media folders via **Select Folder...** to browse/open files safely from Android.
3. **Wake-on-LAN (WoL)**:
   - Enable **Wake on Magic Packet / Wake on LAN** in motherboard BIOS/UEFI and Windows Device Manager adapter Power Management settings, then save the PC's MAC address in your Lazy Assistant profile.
4. **Android Quick Settings Notification Shade Tiles**:
   - Pull down Quick Settings twice, tap **Edit**, and drag **Sleep PC**, **Mute PC**, **Hibernate PC**, **Restart PC**, **Lock PC**, or **Shutdown PC** into your active tiles bar. Long-pressing any tile opens Lazy Assistant directly (`QS_TILE_PREFERENCES`).
