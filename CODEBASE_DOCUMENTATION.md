# Lazy Assistant (Lazy Ass) — Codebase Documentation & Architecture Guide

## 1. Executive Summary & Architecture Overview

**Lazy Assistant (Lazy Ass)** is a native Android application built using **Kotlin** and **Jetpack Compose (Material Design 3)**, paired with a cross-platform Python PC companion daemon (`lazy_assistant_server.py`), designed for secure local network (LAN) remote control and telemetry of computers running Windows, Linux, or macOS.

### Key Capabilities
- **Local Network Auto-Discovery**: Automatic detection of companion-enabled PCs over LAN using UDP broadcast pings (port `5001` discovery beacon), detecting IP addresses, hostnames, and ports without manual configuration.
- **HTTPS (TLS 1.2+) with TOFU Pinning**: The companion server auto-generates a self-signed SAN certificate (`cert.pem`/`key.pem`) with automatic expiry renewal and serves both HTTP and TLS over the same port via socket peek (`DualProtocolWSGIServer`). The Android client verifies server identity using Trust-On-First-Use (TOFU) certificate pinning (`TofuCertStore`).
- **HMAC-SHA256 & Multi-Device Role Pairing**:
  - Supports **Bearer Token + Timestamped HMAC-SHA256** request signing with replay protection (`300s` window) and per-device tokens (`clients.json`).
  - Supports **4-Digit PIN Pairing** and **Scan & Go QR Pairing** (`Admin` and `Guest` profiles) generated directly in the PC companion's localhost-only Web Management Dashboard.
- **Embedded Localhost Web Management Dashboard**:
  - Served at `http://localhost:5000` (strictly restricted to localhost with per-session CSRF & Origin validation).
  - Displays live Admin/Guest SVG pairing QR codes, physical Wi-Fi-first network adapter selection (virtual/VPN adapters excluded), master auth token rotation, 4-digit PIN randomization, 1-click VLC HTTP auto-configuration, paired client revocation, and `/favicon.ico`.
- **Remote Power Management**: Immediate or delayed Shutdown, Restart, Sleep, Hibernate, Lock, and Cancel Scheduled Shutdown actions (Admin role).
- **Wake-on-LAN (WoL)**: Magic Packet broadcast over UDP port `9` to remotely wake suspended or powered-down computers.
- **System Audio, Media & Display Controls**: Real-time master volume/mute controls, universal OS media key controls, and multi-monitor display brightness adjustments with debounced slider updates.
- **VLC Media Player Remote & Companion Proxying**: Real-time track metadata, timeline scrubbing, seek jumps, volume boost (up to 200%), audio/subtitle/aspect-ratio switching, and full playlist navigation—proxied securely through the companion server (`/vlc/...`) or queried directly.
- **Real-Time Multi-Client Sync (SSE)**: Server-Sent Events (`/events`) synchronize state updates, client revocations, and token rotation events across connected devices.
- **Modular Dashboard & Quick Settings Tiles**: Reorderable dashboard modules persisted in DataStore, plus 5 Android Quick Settings tiles (Sleep, Mute, Hibernate, Lock, Shutdown).

### System Architecture Topology
```
+-----------------------------------------------------------------------+
|                        Android Application                            |
|                    (Jetpack Compose UI + M3)                          |
+-----------------------------------------------------------------------+
       |                        |                         |
       v                        v                         v
+-------------------+  +------------------+  +--------------------------+
| LazyAssViewModel  |  | AppDatabase      |  | LazyAssPreferencesRepo   |
| (StateFlow UI)    |  | (Room Profiles)  |  | (DataStore Settings)     |
+-------------------+  +------------------+  +--------------------------+
       |
       +-------------------+--------------------+-----------------------+
       |                   |                    |                       |
       v                   v                    v                       v
+------------+  +--------------------+  +----------------+  +------------------+
| WoL Utility|  | Discovery Manager  |  | PcSystemRepo / |  | VlcMediaRepo /   |
| (UDP :9)   |  | (UDP :5001)        |  | PcCompanionCli |  | VlcClient        |
+------------+  +--------------------+  +----------------+  +------------------+
                                                |
                   +----------------------------+ (HTTPS TLS 1.2+ / HMAC-SHA256)
                   v
+-----------------------------------------------------------------------+
|                       Host PC (Target Device)                         |
|                                                                       |
|  +-----------------------------------------------------------------+  |
|  |       Python Companion Server (lazy_assistant_server.py)        |  |
|  |  - Single-instance port detection & browser auto-launch         |  |
|  |  - Dual HTTP/TLS WSGI Server (TLS 1.2+ SAN auto-cert)           |  |
|  |  - Physical Adapter Discovery (Wi-Fi prioritized, virtuals hid) |  |
|  |  - UDP Auto-Discovery Beacon (:5001, idle 3h watchdog)          |  |
|  |  - HMAC-SHA256 + Bearer Token Auth & Role Enforcement           |  |
|  |  - Localhost Web Dashboard (:5000/) + SVG QR & /favicon.ico     |  |
|  |  - VLC HTTP Reverse Proxy (/vlc/*) & SSE Event Broker (/events) |  |
|  |  - OS Drivers: pycaw/ctypes (Win), pactl (Lin), osascript (Mac) |  |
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
  - Configures the top-level `Scaffold`, theme modes (`SYSTEM`, `DARK`, `LIGHT`, `PITCH_BLACK`), navigation bar, snackbars, and modals (`SettingsDialog`, `ConnectionStatusDialog`, `QrScanDialog`, `QrShareDialog`, `LoggingDialog`, `ProfileExportImportDialog`).
  - Routes across 4 main destinations: **Dashboard**, **VLC Remote**, **PC Profiles**, and **Setup Guide**.

---

### 2.2. Data Persistence & Repository Layer (`satti.ibraheem.data`)

- **`AppDatabase.kt` / `PcProfileEntity.kt` / `PcProfileDao.kt`**: Room SQLite storage for saved `PcProfile` records (`host`, `agentPort`, `vlcPort`, `vlcPassword`, `macAddress`, `isWolEnabled`, `osType`, `isDefault`, `authToken`, `isE2eeEnabled`, `encryptionKey`, `useHttps`, `role`).
- **`LazyAssPreferencesRepository.kt`**: Jetpack DataStore repository persisting theme mode, haptic intensity, custom dashboard module ordering, default VLC seek interval, monitoring interval, and per-installation device identity (`deviceId`).
- **`PcSystemRepository.kt`**: Coordinates host system API calls (status, audio, brightness, media keys, power actions, pairing, client management, SSE event stream) through `PcCompanionClient`.
- **`PcDiscoveryRepository.kt`**: Wraps `NetworkDiscoveryManager` UDP scanning into clean flows for the ViewModel/UI.
- **`VlcMediaRepository.kt` & `VlcPlaybackRepository.kt`**: Manages VLC telemetry polling, playback/seek/volume/track actions, playlist fetching, and `VlcMediaNotificationManager` media notification synchronization.

---

### 2.3. Domain Models (`satti.ibraheem.model`)

- **`PcProfile.kt`**: Target PC configuration including `useHttps`, `role` (`"admin"` or `"guest"`), `authToken`, `agentPort`, `vlcPort`, and WoL MAC address.
- **`DiscoveredPc.kt`**: LAN-discovered PC entry from UDP beacon responses.
- **`DashboardControlElement.kt`**: Reorderable dashboard modules (`POWER_CONTROLS`, `SYSTEM_VOLUME`, `UNIVERSAL_MEDIA`, `DISPLAY_BRIGHTNESS`, `VLC_PLAYER`).
- **`PowerAction.kt`**: `SHUTDOWN`, `RESTART`, `SLEEP`, `HIBERNATE`, `LOCK`, `CANCEL_SHUTDOWN`.
- **`SystemAudioStatus.kt`**, **`SystemMediaAction.kt`**, **`DisplayBrightnessState.kt`**: Typed telemetry and control models (including multi-monitor support).
- **`VlcStatus.kt`**: VLC playback state, track metadata, progress percentage, formatted durations, audio/subtitle tracks, and playlist items.
- **`ConnectedClient.kt`**: Paired client entry (`deviceId`, `name`, `role`, `lastIp`, `isActive`) and SSE event envelope (`SystemBroadcastEvent`).
- **`ReconnectionState.kt`**, **`AppThemeMode.kt`**, **`AppLogEntry.kt`**.

---

### 2.4. Networking Layer (`satti.ibraheem.network`)

- **`NetworkClientProvider.kt` (`TofuCertStore`)**:
  - Provides shared `OkHttpClient` instances (`sharedClient`, `sharedSseClient`) with connection pooling and timeouts tailored for LAN usage.
  - Implements **Trust-On-First-Use (TOFU)** TLS certificate verification (`TofuCertStore`), pinning each host's self-signed SHA-256 certificate fingerprint on initial connection and alerting on unexpected certificate changes.
- **`CompanionHttpHelper.kt`**:
  - Builds `http://` / `https://` base URLs (`useHttps` defaults to `true`).
  - Attaches `Authorization: Bearer <token>`, `X-Device-Id`, `X-Device-Name`, `X-Timestamp` (epoch ms), and `X-Signature` (HMAC-SHA256 over `METHOD|PATH|TIMESTAMP|BODY`) headers.
  - Extracts structured HTTP error messages for diagnostics.
- **`PcCompanionClient.kt`**: Handles `/status`, `/pair`, `/power/*`, `/audio/*`, `/display/*`, `/media/*`, `/clients`, `/clients/revoke`, and `/events` SSE streams.
- **`VlcClient.kt`**: Communicates with VLC either directly or proxied via the companion server's `/vlc/` route.
- **`NetworkDiscoveryManager.kt`**: Sends and receives UDP discovery packets on port `5001` (`lazyass` JSON beacons and legacy beacon formats).
- **`WakeOnLanUtil.kt`**: Constructs and broadcasts 102-byte WoL Magic Packets over UDP port `9`.

---

### 2.5. Utilities, Services & ViewModel

- **`QrCodeUtil.kt`**: Parses/validates `lazyass_connection` v1 JSON QR payloads (`host`, `port`, `vlc_port`, `https`, `role`, `token`, `os`, `ts`, `sig`) and generates profile QR codes for sharing between devices.
- **`ProfileBackupUtil.kt`**: JSON import/export backup helper for PC profiles.
- **`HapticFeedbackManager.kt`**: Configurable haptic intensity (`OFF`, `SUBTLE`, `MEDIUM`, `STRONG`).
- **`AppLogger.kt`**: In-app diagnostic ring-buffer logger viewable via `LoggingDialog`.
- **`CryptoUtil.kt`**: Utility cryptographic primitives (HMAC/hashing helpers).
- **`LazyAssTileService.kt`**: 5 Android Quick Settings `TileService` classes (`Sleep`, `Mute`, `Hibernate`, `Lock`, `Shutdown`).
- **`VlcMediaNotificationManager.kt` & `VlcMediaReceiver.kt`**: Foreground/lock-screen media playback notification and action broadcast receiver.
- **`LazyAssViewModel.kt`**: Coordinates repositories, debounced volume/brightness sliders, periodic health polling, TOFU certificate prompts, SSE event subscriptions, and `UiActions`.

---

### 2.6. UI Layer (`satti.ibraheem.ui`)

- **Screens (`ui/screens`)**:
  - `DashboardScreen.kt`: Connection card + reorderable control cards (`PowerControlGrid`, `SystemVolumeCard`, `SystemMediaCard`, `DisplayBrightnessCard`, `VlcQuickPlayerCard`).
  - `VlcScreen.kt`: Dedicated VLC remote (`VlcPlayerControls`, `VlcTimelineScrubber`, `VlcPlaylistSheet`, `VlcTrackSelectorSheet`).
  - `ProfilesScreen.kt`: Saved profiles list + `LanDiscoveryCard` + QR scanning (`QrScanDialog`) and sharing (`QrShareDialog`).
  - `GuideScreen.kt`: Interactive tabbed setup guide (`GuideServerTab`, `GuideSecurityTab`, `GuideVlcTab`, `GuideFeaturesTab`) matching current HTTPS, HMAC-SHA256, QR pairing, and localhost dashboard workflows.
- **Settings (`ui/components/settings`)**: Modular cards for Appearance, Monitoring, Haptics, VLC settings, Multi-Device Pairing, Quick Tiles, and Diagnostics.

---

### 2.7. Host Companion Server (`lazy_assistant_server.py`)

A standalone, cross-platform Python server (`Windows`, `macOS`, `Linux`) designed for direct Python execution or packaging as a Windows `.exe` via PyInstaller:

1. **Pre-Flask Single-Instance Launcher**:
   - Checks early on startup if port `5000` (or configured `--port`) is already listening; if so, opens `http://localhost:<port>` in the default browser and exits immediately.
2. **Thread-Safe Config & Runtime State**:
   - `ConfigStore` persists `clients.json` (admin PIN + paired device records with `0600` POSIX permissions) and `settings.json` (master token, selected adapter IP, VLC port/password/skip state) using atomic file writes and mtime caching.
   - Auto-generates a 4-digit `admin_pin` and 48-character hex `master_token` on first launch so both dashboard fields and QR codes are ready immediately.
3. **Physical-Only, Wi-Fi-First Adapter Management (`AdapterManager`)**:
   - Filters out virtual, hypervisor, VPN, tunnel, loopback, Bluetooth, and Wi-Fi Direct virtual adapters (`vEthernet`, `Hyper-V`, `VMware`/`VMnet`, `VirtualBox`, `WSL`, `Docker`, `Tailscale`, `ZeroTier`, `WireGuard`, `OpenVPN`, `CloudflareWARP`, `Local Area Connection*`, `utun`, `veth`, etc.) completely from the adapter list.
   - Prioritizes physical Wi-Fi adapters ahead of Ethernet and handles dynamic IP shifts via `NetworkDiscoveryService.start_network_monitoring()`.
4. **Security & TLS (`TlsCertManager` + `DualProtocolWSGIServer`)**:
   - Auto-generates a self-signed SAN certificate (`cert.pem`/`key.pem`) covering `localhost`, hostname, and active LAN IPs, renewing automatically before expiration.
   - Uses `MSG_PEEK` TLS detection so HTTP (localhost dashboard) and HTTPS (mobile API clients) seamlessly share port `5000`.
   - Authenticates mobile endpoints using Bearer Token + HMAC-SHA256 timestamped signatures (`X-Timestamp`, `X-Signature`), enforcing `admin` vs `guest` permissions (`@require_admin`).
5. **Embedded Localhost Web Dashboard (`/` & `/api/web/*` & `/favicon.ico`)**:
   - Restricted strictly to `127.0.0.1` / `::1` with CSRF token + Origin checks and `Cache-Control: no-store`.
   - Renders stable Admin and Guest QR codes (updated on IP change, token/PIN rotation, VLC port update, or manual **Refresh QR**), pre-fills token/PIN inputs server-side, serves `/favicon.ico` (`200 OK` SVG), provides 1-click VLC `vlcrc` HTTP auto-configuration, and allows revoking paired mobile clients or cleanly shutting down the server.

---

## 3. Maintenance & Developer Workflows

### Android Build & Verification
```bash
# Compile debug APK
gradle :app:assembleDebug

# Run JVM Unit & Robolectric Tests
gradle :app:testDebugUnitTest
```

### Running the Python Companion Server
```bash
# Install dependencies
pip install flask psutil pycaw comtypes cryptography screen_brightness_control

# Start server (opens http://localhost:5000 automatically)
python lazy_assistant_server.py
```

#### CLI Command-Line Arguments Reference
| Argument | Short | Default | Description |
|---|---|---|---|
| `--port <PORT>` | `-p` | `5000` | Companion HTTP/HTTPS listening port. |
| `--token <TOKEN>` | `-t` | Auto-generated | Override master authentication token. |
| `--pin <PIN>` | — | Auto-generated | Override 4-digit admin pairing PIN. |
| `--adapter <NAME\|IP>` | `-a` | Auto (Wi-Fi first) | Preferred physical network adapter name or IP. |
| `--cert <PATH>` | — | `cert.pem` | TLS certificate path. |
| `--keyfile <PATH>` | — | `key.pem` | TLS private key path. |
| `--vlc-port <PORT>` | — | `8080` | VLC HTTP interface port. |
| `--vlc-password <PASS>` | `--vlc-pass` | `""` | VLC HTTP password. |
| `--no-browser` | — | `False` | Do not auto-open `http://localhost:<port>` on launch. |

### Building & Signing the Windows `.exe`
See [BUILD_WINDOWS_EXE.md](BUILD_WINDOWS_EXE.md) for the complete PyInstaller build, icon/favicon notes, `version_info.txt` metadata template, and Microsoft Authenticode (`signtool.exe`) code-signing instructions.

---

## 4. Operational Setup Notes

1. **QR Code & PIN Pairing**:
   - Open `http://localhost:5000` on the host PC, choose **Admin (Full Access)** or **Guest (Media Only)**, and scan the QR code in the Android app (**PC Profiles > Scan QR**).
   - QR codes remain stable across polling ticks and only regenerate when the host IP changes, VLC port changes, credentials rotate, or you click **Refresh QR**.
2. **VLC Media Player Setup**:
   - Click **Auto-Configure VLC (1-Click)** in the companion dashboard (updates `vlcrc` with a random password and configures Lua HTTP on port `8080`), or manually enable **Web** under *Tools > Preferences (All) > Interface > Main interfaces* and set a password under *Lua > Lua HTTP*.
3. **Wake-on-LAN (WoL)**:
   - Enable **Wake on Magic Packet / Wake on LAN** in motherboard BIOS/UEFI and Windows Device Manager adapter Power Management settings, then save the PC's MAC address in your Lazy Assistant profile.
4. **Android Quick Settings Notification Shade Tiles**:
   - Pull down Quick Settings twice, tap **Edit**, and drag **Sleep PC**, **Mute PC**, **Hibernate PC**, **Lock PC**, or **Shutdown PC** into your active tiles bar. Long-pressing any tile opens Lazy Assistant directly (`QS_TILE_PREFERENCES`).
