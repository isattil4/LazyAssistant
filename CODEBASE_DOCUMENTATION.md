# Lazy Assistant (Lazy Ass) — Codebase Documentation & Architecture Guide

## 1. Executive Summary & Architecture Overview

**Lazy Assistant (Lazy Ass)** is a native Android application built using **Kotlin** and **Jetpack Compose (Material Design 3)**, paired with a cross-platform modular Python PC companion server (`lazy_assistant_server.py` + `server/` package), designed for secure local network (LAN) remote control and telemetry of computers running Windows, Linux, or macOS.

### Key Capabilities
- **Local Network Auto-Discovery**: Automatic detection of companion-enabled PCs over LAN using UDP broadcast pings (port `5001` discovery beacon), detecting IP addresses, hostnames, and ports without manual configuration.
- **HTTPS (TLS 1.2+) with TOFU Pinning**: The companion server auto-generates a self-signed SAN certificate (`cert.pem`/`key.pem` using ECDSA P-256 with RSA-2048 fallback) with automatic expiry renewal and serves both HTTP and TLS over the same port via socket peek (`DualProtocolWSGIServer`). The Android client verifies server identity using Trust-On-First-Use (TOFU) certificate pinning (`TofuCertStore`).
- **HMAC-SHA256 & Multi-Device Role Pairing**:
  - Supports **Bearer Token + Timestamped HMAC-SHA256** request signing with replay protection (`300s` window) and per-device tokens (`clients.json`).
  - Supports **4-Digit PIN Pairing** and **Scan & Go QR Pairing** (`Admin` and `Guest` profiles) generated directly in the PC companion's localhost-only Web Management Dashboard.
- **Embedded Localhost Web Management Dashboard & System Tray**:
  - Served at `http://localhost:5000` (strictly restricted to localhost with per-session CSRF token auto-resync & Origin validation) alongside a cross-platform `pystray` system tray controller (`server/tray.py`) and OS Login Autostart toggle (`server/autostart.py`).
  - Displays live Admin/Guest SVG pairing QR codes, physical Wi-Fi-first network adapter selection (virtual/VPN adapters excluded), master auth token rotation, 4-digit PIN randomization, 1-click VLC HTTP auto-configuration, allowlisted PC media folders with native OS folder picker, active power timer & VLC finish-timer banners with **Cancel** actions, paired client revocation, and `/favicon.ico`.
- **Remote Power Management & Scheduled Timers**: Immediate or delayed Shutdown & Restart (`1–1440` min custom slider/steppers with 60-second high-priority pre-expiration warning notifications), Sleep, Hibernate, Lock, and Cancel actions in Android, PC tray, and PC web dashboard (Admin role).
- **Wake-on-LAN (WoL)**: Magic Packet broadcast over UDP port `9` targeting arbitrary CIDR directed subnet broadcasts (persisted per profile from discovery/QR/manual edit), active OS interface broadcasts, and `255.255.255.255`.
- **System Audio, Media & Display Controls**: Real-time master volume/mute controls, universal OS media key controls, and multi-monitor display brightness adjustments with debounced slider updates.
- **VLC Media Player Remote, Allowlisted Browser & Finish Timers**: Real-time track metadata, timeline scrubbing, seek jumps, volume boost (up to 200%), audio/subtitle/delay/scale/aspect-ratio/crop controls, maximized 1-tap launch, safe allowlisted folder browsing + stream opening, armable end-of-playback power actions (`After Track` / `After Playlist`), and multiplexed SSE streaming via `/vlc/*`.
- **Real-Time Multi-Client Sync (SSE)**: Server-Sent Events (`/events`, `/vlc/events`, `/api/web/events`) synchronize state updates, scheduled power timers, client revocations, and token rotation events across connected devices.
- **Full Interactive Demo Mode**: Built-in simulated workstation (`DemoSimulationDefaults` + `VlcSimulationController`) accessible directly from onboarding (**Try Interactive Demo**) or Settings, allowing full showcase of Admin/Guest roles, PIN pairing (`4242`/`0000`), Admin QR sharing, LAN discovery, PC Standby/Wake-on-LAN recovery, 65s scheduled power timers, multi-monitor vs. unsupported display states, and Video/Music/Offline VLC playback + mutable playlist/media browser flows.
- **Modular Dashboard & Quick Settings Tiles**: Reorderable dashboard control modules persisted in DataStore (with Power Controls pinned at top), pull-to-refresh on Dashboard and VLC screens, plus **6 Android Quick Settings tiles** (`Sleep`, `Mute`, `Hibernate`, `Restart`, `Lock`, `Shutdown`).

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
|  |  - config.py: CLI, USER_DATA_DIR migration, 30-day log pruning  |  |
|  |  - network.py: Dual HTTP/TLS WSGI, SAN certs, Wi-Fi-first LAN   |  |
|  |  - auth.py: Localhost/CSRF guard, Bearer + HMAC-SHA256, roles   |  |
|  |  - system_controls.py: Audio, Brightness, Media Keys, Power     |  |
|  |  - vlc.py / vlc_media.py / vlc_end_action.py: Proxy, SSE, Timer |  |
|  |  - autostart.py / tray.py / updates.py: Startup, tray, signed upd|  |
|  |  - routes_mobile.py / routes_web.py / dashboard_ui.py + static/* |  |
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

- **`AppDatabase.kt` / `PcProfileEntity.kt` / `PcProfileDao.kt`**: Room SQLite storage (schema v5 with `MIGRATION_4_5`) for saved `PcProfile` records (`host`, `agentPort`, `vlcPort`, `vlcPassword`, `macAddress`, `isWolEnabled`, `osType`, `isDefault`, `authToken`, `useHttps`, `role`, `subnetPrefixLength`).
- **`LazyAssPreferencesRepository.kt`**: Jetpack DataStore repository persisting theme mode, haptic intensity, custom dashboard module ordering, default VLC seek interval, monitoring interval, portrait-lock setting, and per-installation device identity (`deviceId`).
- **`PcSystemRepository.kt`**: Coordinates host system API calls (status, audio, brightness, media keys, power actions, pairing, client management, SSE event stream) through `PcCompanionClient`.
- **`PcDiscoveryRepository.kt`**: Wraps `NetworkDiscoveryManager` UDP scanning into clean flows for the ViewModel/UI.
- **`PowerScheduleRepository.kt`**: Tracks active delayed Shutdown/Restart countdowns, syncs with `PowerScheduleNotificationManager`, triggers 60-second pre-expiration warning notifications/haptics, and handles cancellation from UI or notification actions (including simulated Demo profile fallback).
- **`VlcMediaRepository.kt`, `VlcPlaybackRepository.kt`, `VlcSimulationController.kt` & `DemoSimulationDefaults.kt`**: Manages VLC telemetry polling/SSE streaming, playback/seek/volume/track/AV-tool actions, allowlisted PC media browsing/opening, end-of-playback finish timers, stateful Interactive Demo orchestration (`VlcSimulationController` + `DemoSimulationDefaults` supporting Video/Music/Offline cycling, persistent playlist/recent mutations, LAN discovery sample, and Admin/Guest pairing credentials), and `VlcMediaNotificationManager` notification synchronization.

---

### 2.3. Domain Models (`satti.ibraheem.model`)

- **`PcProfile.kt`**: Target PC configuration including `useHttps`, `role` (`"admin"` or `"guest"`), `authToken`, `agentPort`, `vlcPort`, `subnetPrefixLength` (`1..32`, default `24`), and WoL MAC address.
- **`DiscoveredPc.kt`**: LAN-discovered PC entry from UDP beacon responses.
- **`DashboardControlElement.kt`**: 4 reorderable dashboard control cards (`SYSTEM_VOLUME`, `UNIVERSAL_MEDIA`, `DISPLAY_BRIGHTNESS`, `VLC_PLAYER`). `POWER_CONTROLS` is rendered as a fixed top card on the Dashboard.
- **`PowerAction.kt`**: `SHUTDOWN`, `HIBERNATE`, `SLEEP`, `RESTART`, `LOCK`, `WAKE_ON_LAN` (plus timer cancellation handled via dedicated `/power/cancel` control).
- **`SystemAudioStatus.kt`**, **`SystemMediaAction.kt`**, **`DisplayBrightnessState.kt`**: Typed telemetry and control models (including multi-monitor support).
- **`VlcStatus.kt`**: VLC playback state, track metadata, progress percentage, formatted durations, audio/subtitle tracks, subtitle scale, A/V sync delays, aspect/crop state, instance diagnostics, armed `VlcEndActionState`, and playlist items.
- **`ConnectedClient.kt`**: Paired client entry (`deviceId`, `name`, `role`, `lastIp`, `isActive`) and SSE event envelope (`SystemBroadcastEvent`).
- **`ReconnectionState.kt`**, **`AppThemeMode.kt`**, **`AppLogEntry.kt`**.

---

### 2.4. Networking Layer (`satti.ibraheem.network`)

- **`NetworkClientProvider.kt` (`TofuCertStore`)**:
  - Provides shared `OkHttpClient` instances (`sharedClient`, `sharedSseClient`) with connection pooling and timeouts tailored for LAN usage.
  - Implements **Trust-On-First-Use (TOFU)** TLS certificate verification (`TofuCertStore`), pinning each host's self-signed SHA-256 certificate fingerprint on initial connection and alerting on unexpected certificate changes.
- **`CompanionHttpHelper.kt`**:
  - Builds `http://` / `https://` base URLs (`useHttps` defaults to `true`).
  - Attaches `Authorization: Bearer <token>`, `X-LazyAssistant-Token`, `X-Device-Id`, `X-Device-Name`, `X-LazyAssistant-Timestamp` (epoch ms), and `X-LazyAssistant-Signature` (HMAC-SHA256 over `f"{ts}\n{METHOD}\n{PATH}\n{BODY}"`).
  - Extracts structured HTTP error messages for diagnostics.
- **`PcCompanionClient.kt`**: Handles `/status`, `/pair`, `/power/*`, `/audio/*`, `/display/*`, `/media/*`, `/clients`, `/clients/revoke`, and `/events` SSE streams.
- **`VlcClient.kt`**: Communicates exclusively through the companion server's authenticated `/vlc/*` proxy (`/vlc/status`, `/vlc/command`, `/vlc/launch`, `/vlc/media/*`, `/vlc/open`, `/vlc/playlist`, `/vlc/end-action*`, `/vlc/events`).
- **`NetworkDiscoveryManager.kt`**: Sends and receives UDP discovery packets on port `5001` (`lazyass` JSON beacons and legacy beacon formats).
- **`WakeOnLanUtil.kt`**: Constructs 102-byte WoL Magic Packets and broadcasts over UDP port `9` to arbitrary CIDR directed subnet broadcasts (`subnetPrefixLength`), active OS interface broadcast addresses, and `255.255.255.255`.

---

### 2.5. Utilities, Services & ViewModel

- **`QrCodeUtil.kt`**: Parses/validates `lazyass_connection` v1 JSON QR payloads (`host`, `subnet_prefix`, `port`, `vlc_port`, `https`, `role`, `token`, `os`, `ts`, `sig`) and generates profile QR codes for sharing between devices.
- **`ProfileBackupUtil.kt`**: JSON import/export backup helper for PC profiles (including `subnetPrefixLength` with legacy `24` fallback).
- **`HapticFeedbackManager.kt`**: Configurable haptic intensity (`OFF`, `SUBTLE`, `MEDIUM`, `STRONG`).
- **`AppLogger.kt`**: In-app diagnostic ring-buffer logger viewable via `LoggingDialog`.
- **`CryptoUtil.kt`**: Utility cryptographic primitives (HMAC-SHA256 request signing, Base64/random token helpers; legacy AES-GCM removed in favor of TLS 1.2+ + TOFU pinning).
- **`LazyAssTileService.kt`**: **6 Android Quick Settings `TileService` classes** (`Sleep`, `Mute`, `Hibernate`, `Restart`, `Lock`, `Shutdown`).
- **`VlcMediaNotificationManager.kt` & `VlcMediaReceiver.kt`**: Foreground/lock-screen media playback notification and action broadcast receiver.
- **`PowerScheduleNotificationManager.kt` & `PowerScheduleReceiver.kt`**: Ongoing power-timer countdown notification, 1-minute high-priority pre-expiration warning notification, VLC finish-timer notification, and notification **Cancel** action receiver.
- **`LazyAssViewModel.kt`**, **`LazyAssUiState.kt`**, **`ConnectionCoordinator.kt`**, **`SystemControlCoordinator.kt`**: Coordinate repositories, `effectiveProfile` resolution (seamlessly supporting both real Room profiles and Interactive Demo mode), debounced volume/brightness sliders, periodic health polling, TOFU certificate prompts, SSE event subscriptions, power timers, Demo showcase controls, and `UiActions`.

---

### 2.6. UI Layer (`satti.ibraheem.ui`)

- **Screens (`ui/screens`)**:
  - `DashboardScreen.kt`: Onboarding card with **Try Interactive Demo** CTA, collapsible `DemoShowcaseBanner` when active, connection status card + pull-to-refresh + `PowerControlGrid` (fixed top, with `PowerConfirmationDialog` custom 1–1440m timer picker) + reorderable control cards (`SystemVolumeCard`, `SystemMediaCard`, `DisplayBrightnessCard`, `VlcQuickPlayerCard`).
  - `VlcScreen.kt`: Dedicated VLC remote with pull-to-refresh, `VlcDemoShowcaseStrip` switcher (`Video` / `Music` / `Offline`), `VlcOfflineLaunchCard`, and sheets (`VlcPlayerControls`, `VlcTimelineScrubber`, `VlcPlaylistSheet`, `VlcTrackSelectorSheet`, `VlcToolsSheet`, `VlcMediaBrowserSheet`, `VlcEndActionSheet`).
  - `ProfilesScreen.kt`: Saved profiles list, **Try Interactive Demo** / **Exit Demo Mode** onboarding card, `LanDiscoveryCard` (with simulated LAN discovery in Demo Mode), and QR scanning (`QrScanDialog`) and sharing (`QrShareDialog`).
  - `GuideScreen.kt` (`ui/screens/guide/`): Interactive tabbed setup guide (`GuideTab`: `START`, `VLC`, `SHORTCUTS`, `HELP` backed by `GuideServerTab`, `GuideVlcTab`, `GuideFeaturesTab`, `GuideSecurityTab`).
- **Settings (`ui/components/settings`)**: Modular cards for Appearance, Monitoring, Haptics, VLC settings, Multi-Device Pairing (with live Demo PIN hints), Quick Tiles, and Diagnostics.

---

### 2.7. Host Companion Server (`lazy_assistant_server.py` + `server/`)

A standalone, cross-platform Python server (`Windows`, `macOS`, `Linux`) structured into focused `server/` modules for direct Python execution or packaging into a Windows installer via PyInstaller + Inno Setup (`installer.iss`):

1. **Pre-Flask Single-Instance & Folder Picker Subprocess Entry (`lazy_assistant_server.py`)**:
   - Handles `--pick-folder` cleanly on a standalone process main thread when frozen.
   - Probes `127.0.0.1:<port>` early on startup; if already listening, opens `http://localhost:<port>` in the default browser and exits immediately.
   - Registers a Windows named mutex (`LazyAssistantSingleInstanceMutex`) for Inno Setup upgrade coordination.
2. **Thread-Safe Config, User Data Dir & Log Retention (`server/config.py`)**:
   - Stores mutable files (`clients.json`, `settings.json`, `cert.pem`, `key.pem`, `lazy_assistant_server.log`) in `USER_DATA_DIR` (`%LOCALAPPDATA%\LazyAssistant\` on Windows) with automatic startup migration from legacy sidecar files (`migrate_legacy_user_files`) and 30-day log pruning (`prune_old_server_logs`).
   - `ConfigStore` persists `clients.json` (`0600` POSIX permissions) and `settings.json` using atomic temp writes (`os.fsync` + `os.replace`) and `os.path.getmtime` caching.
3. **Physical-Only, Wi-Fi-First Adapter Management & TLS (`server/network.py`)**:
   - `AdapterManager` filters virtual/VPN interfaces (`vEthernet`, `Hyper-V`, `VMware`, `VirtualBox`, `WSL`, `Docker`, `Tailscale`, `ZeroTier`, `WireGuard`, `OpenVPN`, `CloudflareWARP`, `utun`, `veth`, etc.), prioritizes physical Wi-Fi ahead of Ethernet, and tracks DHCP IP shifts.
   - `TlsCertManager` + `DualProtocolWSGIServer` serve HTTP (localhost dashboard) and TLS 1.2+ (ECDSA P-256 SAN auto-cert) over the same port via `MSG_PEEK`.
4. **Auth, System Controls, VLC Proxy & Tray (`server/auth.py`, `system_controls.py`, `vlc*.py`, `autostart.py`, `tray.py`)**:
   - `auth.py`: Enforces Bearer + HMAC-SHA256 replay-protected auth, `@require_admin` RBAC, and localhost + Origin + `X-CSRF-Token` dashboard isolation.
   - `system_controls.py`: OS volume/mute, brightness, media keys, and power actions (including `scheduled_power` timer state & Windows `shutdown /a` abort support).
   - `vlc.py` / `vlc_media.py` / `vlc_end_action.py`: HTTP keep-alive connection pooling, shared `VlcEventBroker` SSE stream, window maximization/z-order raising, allowlisted folder browsing + native OS folder dialog, and end-of-playback power scheduler.
   - `tray.py`, `autostart.py` & `updates.py`: Native `pystray` tray menu (using `app_icon.ico`, showing live IP, PIN, VLC status, active power/finish timer **Cancel** options, and Login Autostart toggle), OS autostart registration, and Ed25519 + SHA-256 signed `latest.json` update checking (`UpdateChecker`).
5. **Extracted Localhost Web Dashboard (`server/dashboard_ui.py` + `server/static/*`, `/`, `/static/*`, `/api/web/*`, `/favicon.ico`)**:
   - HTML, CSS, JS, and QR generator live in `server/static/` while `/favicon.ico` and `/static/app_icon.ico` serve `app_icon.ico` (`PyInstaller` `_MEIPASS` aware), served strictly to `127.0.0.1` / `::1` / `::ffff:127.*` with per-session CSRF token exposed in `/api/web/state` for seamless `fetchWithCsrfRetry()` recovery.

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
| `--pin <PIN>` | — | Auto-generated | Override 4-digit admin pairing PIN. |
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

1. **QR Code & PIN Pairing**:
   - Open `http://localhost:5000` on the host PC, choose **Admin (Full Access)** or **Guest (Media Only)**, and scan the QR code in the Android app (**PC Profiles > Scan QR**).
   - QR codes remain stable across polling ticks and only regenerate when the host IP changes, VLC port changes, credentials rotate, or you click **Refresh QR**.
2. **VLC Media Player & Folder Allowlist Setup**:
   - Click **Auto-Configure VLC (1-Click)** in the companion dashboard (updates `vlcrc` with a random password and configures Lua HTTP + single-instance mode), and pin media folders via **Select Folder...** to browse/open files safely from Android.
3. **Wake-on-LAN (WoL)**:
   - Enable **Wake on Magic Packet / Wake on LAN** in motherboard BIOS/UEFI and Windows Device Manager adapter Power Management settings, then save the PC's MAC address in your Lazy Assistant profile.
4. **Android Quick Settings Notification Shade Tiles**:
   - Pull down Quick Settings twice, tap **Edit**, and drag **Sleep PC**, **Mute PC**, **Hibernate PC**, **Restart PC**, **Lock PC**, or **Shutdown PC** into your active tiles bar. Long-pressing any tile opens Lazy Assistant directly (`QS_TILE_PREFERENCES`).
