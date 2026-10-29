# Lazy Assistant (Lazy Ass) — Codebase Documentation & Architecture Guide

## 1. Executive Summary & Architecture Overview

**Lazy Assistant (Lazy Ass)** is a native Android application built using **Kotlin** and **Jetpack Compose (Material Design 3)**, designed for local network (LAN) remote control and telemetry of desktop computers running Windows, Linux, or macOS.

### Key Capabilities
- **Local Network Auto-Discovery**: Automatic detection of companion-enabled PCs over LAN using UDP broadcast pings (ports `5001`/`5353`), detecting IP addresses, hostnames, and operating systems without manual network configuration.
- **Remote Power Management**: Immediate or delayed Shutdown, Restart, Sleep, and Hibernate commands with customizable safety timers and cancellation options.
- **Wake-on-LAN (WoL)**: Magic Packet broadcast over UDP port 9 to remotely wake suspended or powered-down computers.
- **System Audio & Display Controls**: Real-time master volume and mute controls, universal media playback controls (Play/Pause, Previous, Next, Stop), and hardware display brightness adjustments. Debounced slider controls prevent network flooding while maintaining 60/120fps UI fluidity.
- **Full & Quick VLC Media Player Remote**: Real-time track metadata (title, artist, album, duration), track scrubbing, volume adjustments (including VLC volume boost up to 125%/200%), jump forwards/backwards by configurable second intervals, and full playlist navigation via VLC's HTTP API.
- **End-to-End AES-256-GCM Security**: Symmetric AEAD encryption using SHA-256 derived keys and random 12-byte IVs.
- **Connection Mode Mismatch & Rejection Notifications**: Proactive detection and real-time alert banners whenever the Android app's security mode (E2EE Encrypted, Token Authenticated, or Open LAN) differs from the host PC companion server's running mode. Unencrypted requests to an E2EE server or encrypted requests to an unencrypted server immediately trigger user notifications and in-app diagnostics.
- **Modular Dashboard Customization**: Reorderable dashboard modules (drag-and-drop or dropdown menus) persisted locally in Room SQLite.

### System Architecture Topology
```
+---------------------------------------------------------------+
|                      Android Application                      |
|                  (Jetpack Compose UI + M3)                    |
+---------------------------------------------------------------+
       |                                   |
       v                                   v
+-----------------------+       +-------------------------------+
|  DeskPulseViewModel   |       |       AppDatabase (Room)      |
|  (StateFlow UI State) |       |  (Profiles, Dashboard Order)  |
+-----------------------+       +-------------------------------+
       |
       +------------+-----------------------+
       |            |                       |
       v            v                       v
+------------+ +--------------------+ +-------------------+
| WoL Utility| |  Discovery Manager | |   Network Client  |
|  (UDP :9)  | | (UDP :5001 / :5353)| | (OkHttp3 Shared)  |
+------------+ +--------------------+ +-------------------+
                                                |
                 +------------------------------+
                 | (Encrypted HTTP / JSON)
                 v
+---------------------------------------------------------------+
|                    Host PC (Target Device)                    |
|                                                               |
|  +---------------------------------------------------------+  |
|  |     Python Companion Server (deskpulse_server.py)       |  |
|  |  - Adapter Selection & Bind                             |  |
|  |  - UDP Auto-Discovery Beacon (Auto-pauses on connect,   |  |
|  |    restarts after 3-hour idle timeout)                  |  |
|  |  - AES-256-CBC Decryption & Signature Verification      |  |
|  |  - OS Execution: pycaw (Win), pactl (Lin), osascript    |  |
|  +---------------------------------------------------------+  |
|                                                               |
|  +---------------------------------------------------------+  |
|  |             VLC Media Player HTTP API (:8080)           |  |
|  +---------------------------------------------------------+  |
+---------------------------------------------------------------+
```

---

## 2. Package & Class Detailed Reference

### 2.1. Root Application Package (`satti.ibraheem`)

#### `MainActivity.kt`
- **Class**: `MainActivity : ComponentActivity`
- **Role**: Entry point for the Android runtime.
- **Functionality**:
  - Sets up edge-to-edge window insets (`enableEdgeToEdge()`).
  - Initializes the single ViewModel instance using a custom `ViewModelProvider.Factory` that injects the Room `AppDatabase`, `PcProfileDao`, `WakeOnLanUtil`, `PcCompanionClient`, `VlcClient`, and `NetworkDiscoveryManager`.
  - Enforces dark theme lock / custom theme mode (`AppThemeMode.PITCH_BLACK`, `DARK`, `LIGHT`, `SYSTEM`).
  - Configures the top-level `Scaffold` and bottom navigation bar (`NavigationBar`), routing between:
    - **Dashboard** (`DashboardScreen`)
    - **VLC Remote** (`VlcScreen`)
    - **PC Profiles** (`ProfilesScreen`)
    - **Setup Guide** (`GuideScreen`)
  - Listens to active UI notifications and displays high-contrast Material 3 `Snackbar` alerts with custom haptic feedback triggers.

---

### 2.2. Data Persistence Layer (`satti.ibraheem.data`)

#### `AppDatabase.kt`
- **Class**: `abstract class AppDatabase : RoomDatabase`
- **Role**: Room SQLite database definition.
- **Functionality**:
  - Provides access to `PcProfileDao`.
  - Implements the singleton pattern via `AppDatabase.getInstance(context)` to prevent opening multiple SQLite database connections across activity recreations.
  - Handles schema migrations and export schema management.

#### `PcProfileEntity.kt`
- **Class**: `@Entity(tableName = "pc_profiles") data class PcProfileEntity`
- **Role**: Database table representation for a saved target PC profile.
- **Fields**:
  - `id: String` (Primary Key, UUID)
  - `name: String` (Display name, e.g. "Workstation Pro")
  - `ipAddress: String` (IPv4 or hostname)
  - `port: Int` (Default: `5000` for Python companion)
  - `macAddress: String` (MAC address string for Wake-on-LAN)
  - `vlcPort: Int` (Default: `8080` for VLC web interface)
  - `vlcPassword: String` (VLC HTTP password)
  - `authKey: String` (Shared secret key for AES-256-CBC encryption)
  - `useEncryption: Boolean` (Whether requests require payload encryption)
  - `isDefault: Boolean` (Active profile on startup)
  - `dashboardOrder: String` (Comma-separated element IDs persisting user layout)
  - `osType: String` (e.g., "WINDOWS", "LINUX", "MACOS")
- **Helper Methods**:
  - `toDomainModel(): PcProfile`: Maps database entity to domain model.
  - `Companion.fromDomainModel(profile: PcProfile): PcProfileEntity`: Converts domain model into database entity.

#### `PcProfileDao.kt`
- **Interface**: `@Dao interface PcProfileDao`
- **Role**: Data Access Object for Room database.
- **Methods**:
  - `getAllProfiles(): Flow<List<PcProfileEntity>>`: Emits real-time reactive streams of all saved profiles.
  - `getProfileById(id: String): PcProfileEntity?`: Synchronous lookup by primary key.
  - `insertProfile(profile: PcProfileEntity)`: Inserts or replaces a profile.
  - `updateProfile(profile: PcProfileEntity)`: Updates an existing profile.
  - `deleteProfile(profile: PcProfileEntity)`: Deletes profile from SQLite.
  - `clearDefaultProfiles()`: Unsets the default flag across all profiles before setting a new default.
  - `setDefaultProfile(id: String)`: Atomically sets a profile as the default.

---

### 2.3. Domain Models (`satti.ibraheem.model`)

#### `PcProfile.kt`
- **Data Class**: `data class PcProfile`
- **Role**: Business logic representation of a target PC connection profile.
- **Key Methods**:
  - `getOrderedControlElements(): List<DashboardControlElement>`: Parses the persisted comma-delimited `dashboardOrder` string into a list of dashboard cards, falling back to default ordering.

#### `DiscoveredPc.kt`
- **Data Class**: `data class DiscoveredPc`
- **Role**: Represents a PC detected on the LAN via UDP beacon broadcast.
- **Fields**:
  - `ip: String`: Host IPv4 address.
  - `hostname: String`: Network computer name.
  - `os: String`: Detected OS (Windows, Linux, Darwin/macOS).
  - `port: Int`: Companion HTTP port.
  - `discoveryTimestamp: Long`: Epoch timestamp when beacon was received.

#### `DashboardControlElement.kt`
- **Enum Class**: `enum class DashboardControlElement(val id: String, val title: String, val description: String)`
- **Role**: Identifies customizable dashboard modules.
- **Values**:
  - `POWER_CONTROLS`: Power grid (Shutdown, Restart, Sleep, Hibernate). Locked in top position for safety.
  - `SYSTEM_VOLUME`: Master audio level and mute controls.
  - `UNIVERSAL_MEDIA`: OS-level keyboard media simulation.
  - `DISPLAY_BRIGHTNESS`: Monitor brightness control.
  - `VLC_PLAYER`: Mini VLC player card.

#### `PowerAction.kt`
- **Enum Class**: `enum class PowerAction(val actionName: String, val endpoint: String)`
- **Role**: Defines supported host machine power states.
- **Values**: `SHUTDOWN`, `RESTART`, `SLEEP`, `HIBERNATE`, `CANCEL_SHUTDOWN`.

#### `SystemAudioStatus.kt`
- **Data Class**: `data class SystemAudioStatus`
- **Role**: Encapsulates host master volume (0–100%) and mute state (`isMuted: Boolean`).

#### `SystemMediaAction.kt`
- **Enum Class**: `enum class SystemMediaAction(val actionName: String)`
- **Role**: Universal keyboard media keys triggered via companion API.
- **Values**: `PLAY_PAUSE`, `NEXT_TRACK`, `PREV_TRACK`, `STOP`, `VOLUME_UP`, `VOLUME_DOWN`, `MUTE`.

#### `VlcStatus.kt`
- **Data Classes**: `VlcStatus`, `PlaybackState`
- **Role**: Models VLC playback state, current position, total duration, volume (0-200%), title, artist, and album.
- **Helper Properties**:
  - `formattedTime`: Displays `mm:ss` or `hh:mm:ss`.
  - `formattedLength`: Displays total duration formatted cleanly.
  - `positionPercent`: Computes float 0.0f–1.0f for progress indicators.

#### `AppThemeMode.kt`
- **Enum Class**: `enum class AppThemeMode`
- **Values**: `SYSTEM`, `DARK`, `LIGHT`, `PITCH_BLACK` (OLED battery saving black `#000000`).

---

### 2.4. Networking Layer (`satti.ibraheem.network`)

#### `NetworkClientProvider.kt`
- **Object**: `object NetworkClientProvider`
- **Role**: Centralized HTTP client singleton managing connection pooling and thread allocation.
- **Functionality**:
  - Configures a shared `OkHttpClient` instance with:
    - Connection pool: max 8 idle connections, 2-minute keep-alive.
    - Dispatcher: max 32 concurrent requests, max 8 per host.
    - Custom connect (4s), read (5s), and write (5s) timeouts tailored for local Wi-Fi networks.
  - Prevents thread starvation and memory leaks caused by creating individual `OkHttpClient` instances per API call.

#### `NetworkDiscoveryManager.kt`
- **Class**: `class NetworkDiscoveryManager`
- **Role**: Listens for and discovers target computers on the LAN.
- **Functionality**:
  - Opens a `DatagramSocket` listening on UDP ports `5001` and `5353`.
  - Broadcasts active ping discovery packets (`DESKPULSE_DISCOVERY_PING`) across all local network interface broadcast addresses (e.g. `192.168.1.255`).
  - Listens for companion beacons in format: `LAZYASS_BEACON|hostname|port|os` or JSON payloads.
  - Exposes `discoveredPcs: StateFlow<List<DiscoveredPc>>` to the UI for one-tap profile creation.

#### `PcCompanionClient.kt`
- **Class**: `class PcCompanionClient(private val client: OkHttpClient)`
- **Role**: HTTP client communication with the Python companion server.
- **Functionality**:
  - Interacts with companion endpoints: `/status`, `/power`, `/audio`, `/display`, `/media`.
  - Supports transparent AES-256-CBC encryption via `CryptoUtil`:
    - Wraps request payload: `{"encrypted": true, "iv": "...", "data": "..."}`.
    - Rejects unencrypted communication when encryption mode is active.
  - Provides fallback error diagnostics (Host Unreachable, Authentication Failure, Connection Refused).

#### `VlcClient.kt`
- **Class**: `class VlcClient(private val client: OkHttpClient)`
- **Role**: Communicates directly with VLC's built-in HTTP Web Interface (`/requests/status.xml`).
- **Functionality**:
  - Injects Basic Authentication using empty username and configured VLC password.
  - Parses XML responses using an optimized regex/XML pull parser into `VlcStatus`.
  - Executes playback commands (`pl_play`, `pl_pause`, `pl_stop`, `pl_next`, `pl_previous`, `seek`, `volume`).

#### `WakeOnLanUtil.kt`
- **Object**: `object WakeOnLanUtil`
- **Role**: Generates and broadcasts Wake-on-LAN (WoL) Magic Packets.
- **Functionality**:
  - Validates MAC address format (supports `:`, `-`, or unseparated 12-char hex).
  - Assembles standard 102-byte Magic Packet (6 bytes of `0xFF` followed by 16 repetitions of the target MAC address).
  - Broadcasts UDP packet over port `9` across `255.255.255.255` and local subnet broadcast IPs.

---

### 2.5. Utility Layer (`satti.ibraheem.util`)

#### `CryptoUtil.kt`
- **Object**: `object CryptoUtil`
- **Role**: End-to-end symmetric encryption and decryption.
- **Functionality**:
  - Uses `AES/CBC/PKCS5Padding`.
  - Derives a 256-bit key using `PBKDF2WithHmacSHA256` with 10,000 iterations and a static application salt.
  - Generates secure random 16-byte IVs for each encryption operation.
  - Encrypts and decrypts UTF-8 JSON payloads with Base64 encoding.

#### `CompanionScriptConstants.kt`
- **Object**: `object CompanionScriptConstants`
- **Role**: Embeds the full Python companion script (`PYTHON_COMPANION_SCRIPT`) inside the Android APK.
- **Functionality**:
  - Allows users to copy the companion script to clipboard or share as a `.py` file with one tap from the Setup Guide screen.
  - Contains complete, dependency-minimal Python server supporting Windows, macOS, and Linux.

#### `HapticFeedbackManager.kt`
- **Class**: `class HapticFeedbackManager(private val context: Context)`
- **Role**: Device haptic vibration feedback abstraction.
- **Functionality**:
  - Uses `Vibrator` or `VibratorManager` (Android 12+ API 31+).
  - Delivers distinct haptic sensations:
    - `lightTick()`: For slider adjustments and small toggles.
    - `confirmClick()`: For successful power actions and button presses.
    - `errorWarning()`: For failed requests or unreachable host errors.

---

### 2.6. ViewModel & State Layer (`satti.ibraheem.viewmodel`)

#### `DeskPulseUiState.kt`
- **Data Class**: `data class DeskPulseUiState`
- **Role**: Single source of truth immutable state container consumed by Jetpack Compose.
- **Key State Properties**:
  - `profiles: List<PcProfile>`
  - `selectedProfile: PcProfile?`
  - `connectionStatus: OverallConnectionStatus` (`DISCONNECTED`, `CONNECTING`, `CONNECTED`, `ERROR`)
  - `systemAudio: SystemAudioStatus`
  - `displayBrightness: Int`
  - `vlcStatus: VlcStatus`
  - `vlcSeekSeconds: Int`
  - `isRefreshing: Boolean`
  - `themeMode: AppThemeMode`
  - `discoveredPcs: List<DiscoveredPc>`
  - `isDiscovering: Boolean`
  - `activeNotification: UiNotification?`
- **Enums/Auxiliary Classes**:
  - `OverallConnectionStatus`: PC & VLC connection state indicator.
  - `UiNotification`: Transient snackbar messages with error/success styling.

#### `DeskPulseViewModel.kt`
- **Class**: `class DeskPulseViewModel(...) : ViewModel()`
- **Role**: Core application coordinator and business logic engine.
- **Key Responsibilities**:
  - **StateFlow Exposure**: Exposes `uiState: StateFlow<DeskPulseUiState>`.
  - **Debounced Sliders**:
    - `volumeJob: Job?` cancels in-flight network requests and debounces audio adjustments by 50ms while UI state updates instantaneously.
    - `brightnessJob: Job?` cancels in-flight brightness requests and debounces monitor updates by 50ms.
  - **Auto-Discovery Management**: Starts and stops UDP scanning; binds discovered PCs to profiles.
  - **Polling & Telemetry**: Refreshes audio status, display brightness, and VLC playback in coroutines without blocking the main UI thread.
  - **Dashboard Layout Reordering**: Reorders and persists custom element sequences in Room SQLite.

---

### 2.7. User Interface Layer (`satti.ibraheem.ui`)

#### Screens (`satti.ibraheem.ui.screens`)

##### `DashboardScreen.kt`
- **Function**: `@Composable fun DashboardScreen(...)`
- **Role**: Main landing hub displaying connected PC telemetry and controls.
- **Features**:
  - Renders reorderable dashboard elements according to user-defined preference.
  - Integrates animated drag-and-drop handles and dropdown reordering.
  - Opens power confirmation dialogs with customizable execution timers.

##### `ProfilesScreen.kt`
- **Function**: `@Composable fun ProfilesScreen(...)`
- **Role**: Management of multiple PC configurations.
- **Features**:
  - List of saved profiles with default status indicators and IP/OS details.
  - "Scan for Local PCs" trigger showing live-discovered network machines.
  - Quick actions: Wake-on-LAN, Edit, Test Connection, Delete.

##### `VlcScreen.kt`
- **Function**: `@Composable fun VlcScreen(...)`
- **Role**: Dedicated full-screen VLC remote control.
- **Features**:
  - High-precision playback timeline scrubbing.
  - Volume booster slider (0% to 200%).
  - Configurable seek jump buttons (±5s, ±10s, ±30s, ±60s).
  - Aspect ratio, subtitle track, and audio track switching toggles.

##### `GuideScreen.kt`
- **Function**: `@Composable fun GuideScreen(...)`
- **Role**: Interactive onboarding and companion setup instructions.
- **Features**:
  - Step-by-step setup walkthrough for Windows, macOS, and Linux.
  - One-tap "Copy Python Script" and "Share Script File" actions.
  - VLC HTTP interface configuration guide (enabling Lua HTTP web interface and setting `.hosts` file permissions).

---

#### Dashboard Components (`satti.ibraheem.ui.components.dashboard`)

##### `ConnectionStatusCard.kt`
- Displays the currently selected profile, host IP, connection status badge, and manual refresh button.

##### `PowerControlGrid.kt`
- 2x2 grid of power buttons: Shutdown, Sleep, Restart, Hibernate.
- Supports long-press quick triggers and click-to-open safety confirmation dialogs with scheduled delay countdowns.

##### `SystemVolumeCard.kt`
- Master volume slider with instant haptic ticks, percentage indicator, quick-step buttons (0%, 25%, 50%, 75%, 100%), and mute toggle.

##### `SystemMediaCard.kt`
- Universal media playback row (Play/Pause, Previous, Next, Stop) sending virtual keycodes to the host operating system.

##### `DisplayBrightnessCard.kt`
- Monitor brightness slider with 50ms debouncing and step chips (20%, 50%, 80%, 100%).

##### `VlcQuickPlayerCard.kt`
- Compact VLC media widget embedded on the dashboard with live track title, artist, progress bar, play/pause, seek jump, and shortcut button to the full VLC screen.

##### `DashboardReorderComponents.kt`
- Contains reusable UI elements: `SectionHeader`, `ReorderDragHandle`, and `DropIndicatorLine` for reordering dashboard tiles.

---

#### Dialogs & Modals (`satti.ibraheem.ui.components`)

##### `PowerConfirmationDialog.kt`
- Safety modal preventing accidental shutdowns. Includes delay timer options (Immediate, 1 min, 5 min, 15 min, 30 min, 60 min) with scheduled cancellation support.

##### `ProfileEditDialog.kt`
- Full-featured modal for creating or editing PC profiles:
  - Profile Name, Host IP, Port (default 5000), MAC Address.
  - VLC Port (default 8080) and VLC Password.
  - AES-256 Secret Key and Encryption toggle.
  - Default profile switch.

##### `SettingsDialog.kt`
- App-wide preferences modal:
  - Theme mode selection (Pitch Black OLED, Dark, Light, System).
  - Default seek step interval (5s, 10s, 15s, 30s).
  - Haptic feedback enablement toggle.

##### `ConnectionStatusDialog.kt`
- Diagnostic modal displaying detailed ping latency, companion handshake response, and troubleshooting tips when a connection fails.

##### `SeekJumpIcon.kt`
- Custom Canvas-drawn vector icon displaying curved rewind/fast-forward arrows with the seek second interval rendered in the center.

---

#### Theming (`satti.ibraheem.ui.theme`)

##### `Color.kt`
- Defines modern dark-first futuristic palette:
  - `PulseCyan` (`#06B6D4` / `#22D3EE`): Primary accent.
  - `PulseAmber` (`#F59E0B`): VLC and media accent.
  - `PulseRose` (`#F43F5E`): Power actions and warnings.
  - `PulseGreen` (`#10B981`): Connected indicators.
  - `PulseDarkBg` (`#0A0F1D`): Surface background.
  - `PitchBlack` (`#000000`): OLED battery saver.

##### `Theme.kt`
- Custom `DeskPulseTheme` Composable handling dynamic color switches, custom color palettes, and window edge-to-edge system bar coloring.

##### `Type.kt`
- Material 3 typography definitions utilizing clean, legible sans-serif font weights and letter spacings.

---

### 2.8. Host Companion Server (`deskpulse_server.py`)

A standalone, cross-platform Python server running on the target desktop PC.

#### Core Modules & Features:
1. **Network Adapter Binding**:
   - Enumerates available network adapters and IP addresses on startup.
   - Prompts user to select the preferred interface or auto-binds to active LAN adapter.
2. **Smart UDP Auto-Discovery Beacon**:
   - Broadcasts discovery beacons on port `5001`/`5353`.
   - **Auto-pause**: Automatically halts broadcasting once an active Android client establishes connection.
   - **Idle Watchdog**: Restarts discovery broadcast if no client requests are received for more than 3 hours.
3. **Strict AES-256-GCM AEAD Decryption & E2EE-Only Mode**:
   - Uses `cryptography.hazmat.primitives.ciphers.aead.AESGCM` with a 256-bit SHA-256 derived key.
   - Supports starting in **Strict E2EE-Only Mode**:
     - CLI Flag: `python deskpulse_server.py --only-e2ee --key <YOUR_SECRET_KEY>`
     - Interactive Prompt: `python deskpulse_server.py --only-e2ee`
     - Environment Variable: `DESKPULSE_ENCRYPTION_KEY=<key> python3 deskpulse_server.py`
   - In E2EE mode, all operational endpoints (`/power`, `/audio`, `/display`, `/media`) strictly require an encrypted payload envelope. Any unencrypted requests are rejected with an HTTP `403 Forbidden` response.
   - Refuses to start insecurely if the required `cryptography` library is missing when E2EE mode is requested.
4. **OS Power & Telemetry Drivers**:
   - **Windows**: `pycaw` / ctypes for volume, `screen_brightness_control` for display, `shutdown.exe` for power.
   - **Linux**: `pactl` / `amixer` for audio, `xrandr` / `/sys/class/backlight` for display, `systemctl` for power.
   - **macOS**: `osascript` AppleScript execution for volume, display, and power commands.

---

### 2.9. Unit & Robolectric Tests (`app/src/test/java/satti/ibraheem`)

- **`DiscoveryTest.kt`**: Tests UDP broadcast packet parsing, beacon string parsing (`LAZYASS_BEACON`), and JSON payload decoding.
- **`ExampleRobolectricTest.kt`**: Verifies Android Room SQLite persistence, entity mapping, and DAO queries in a simulated JVM Android environment.
- **`ExampleUnitTest.kt`**: Validates `CryptoUtil` AES-256 encryption roundtrips and Wake-on-LAN Magic Packet byte generation.

---

## 3. Maintenance & Developer Workflows

### Build & Compilation
```bash
# Compile debug APK
gradle :app:assembleDebug

# Run JVM Unit & Robolectric Tests
gradle :app:testDebugUnitTest
```

### Adding New Dashboard Modules
1. Add an entry to `DashboardControlElement.kt`.
2. Create the composable card under `satti.ibraheem.ui.components.dashboard`.
3. Add the corresponding branch to the `when (element)` block in `DashboardScreen.kt`.
4. Add any required endpoints to `PcCompanionClient.kt` and `DeskPulseViewModel.kt`.

---

## 4. Setup Guides & Operational Procedures

### 4.1. PC Companion Server Setup

#### Prerequisites
Install required Python dependencies:
```bash
# Windows:
pip install flask pycaw cryptography screen_brightness_control

# Linux / macOS:
pip3 install flask cryptography screen_brightness_control
```

#### Running the Server
Choose your preferred security mode:

1. **Non-Secure (Open LAN - Default)**:
   ```bash
   python deskpulse_server.py
   ```
2. **Token Authentication (HMAC-SHA256)**:
   ```bash
   python deskpulse_server.py --token your_secret_token
   # Or via environment variable:
   export DESKPULSE_AUTH_TOKEN="your_secret_token" && python3 deskpulse_server.py
   ```
3. **End-to-End Encryption (AES-256-GCM AEAD)**:
   ```bash
   python deskpulse_server.py --key your_aes_passphrase
   ```
4. **Strict E2EE-Only Mode (Blocks all unencrypted commands)**:
   ```bash
   python deskpulse_server.py --only-e2ee --key your_aes_passphrase
   # Or run without exposing the key in shell history (prompts securely):
   python deskpulse_server.py --only-e2ee
   ```

#### CLI Command-Line Arguments Reference
| Argument | Short | Default | Description |
|---|---|---|---|
| `--only-e2ee` | `--e2ee` | `False` | Enforce Strict E2EE Mode only. Rejects unencrypted requests with HTTP 403. |
| `--key <KEY>` | `-k` | `""` | AES-256 secret key. Prompts interactively if `--only-e2ee` is set without `--key`. |
| `--token <TOKEN>` | `-t` | `""` | Auth token for HMAC-SHA256 request signing. |
| `--port <PORT>` | `-p` | `5000` | HTTP server listening port. |
| `--adapter <ADAPTER>` | `-a` | `""` | Network adapter name, IP, or index for UDP broadcast discovery. |

---

### 4.2. Local Network Auto-Discovery & Adapter Selection

1. **Startup Network Adapter Prompt**:
   - On launch, `deskpulse_server.py` enumerates all available physical and virtual network adapters with their IP addresses.
   - Enter the number corresponding to your active local Wi-Fi or Ethernet adapter, or press Enter to broadcast across all interfaces.
   - You can automate adapter selection by passing `--adapter <name or IP>`.
2. **Smart Beacon Lifecycle**:
   - The server broadcasts UDP discovery beacons on port `5001` once per second.
   - **Auto-Stop**: When the Android app connects, the server automatically halts the UDP broadcast to preserve local network bandwidth.
   - **Idle Watchdog**: If no requests are received for more than 3 hours, broadcasting automatically resumes so new or existing devices can reconnect without restarting the server.
3. **1-Tap Setup in Android App**:
   - In Lazy Assistant, navigate to **Target PCs** > tap **"Scan for Local PCs"**.
   - Tap your detected PC from the list to automatically populate the IP address, host name, and OS.

---

### 4.3. Connection Mode Mismatch Detection & Notifications

The app and companion server actively monitor security configuration alignment:

- **Server Rejection Responses**:
  - **E2EE Server Receiving Plain HTTP**: Returns HTTP 403 `Connection Mode Mismatch: PC server is running in End-to-End Encrypted (E2EE) mode, but the Android app sent an unencrypted request.`
  - **Open LAN Server Receiving Encrypted Payloads**: Returns HTTP 403 `Connection Mode Mismatch: App is sending encrypted requests, but the PC server is running in unencrypted (Open LAN) mode.`
  - **Key Mismatch / Corrupt Tag**: Returns HTTP 403 `Forbidden: Decryption failed. Encryption key mismatch...`
  - **Auth Token Missing**: Returns HTTP 401 `Authentication Mismatch: PC server requires an Auth Token...`
- **In-App Proactive Detection**:
  - The Android app queries `/status` (which reports `e2ee_enabled`, `only_e2ee`, and `authenticated`).
  - If a mismatch is detected, a glowing warning card (`mode_mismatch_warning_banner`) appears on the Dashboard and in the Connection Diagnostic dialog with an **"Edit PC Profile"** button for 1-tap resolution.
  - Action failures immediately trigger error snackbars with the exact server explanation.

---

### 4.4. Ready-to-Use Double-Click Starter Scripts

#### Windows (`start_lazy_assistant.bat`)
```batch
@echo off
title Lazy Assistant PC Companion
echo ====================================================
echo Select Lazy Assistant Security Mode:
echo [1] Non-Secure (Open LAN - Quick Start)
echo [2] Token Authenticated (HMAC-SHA256)
echo [3] Full End-to-End Encrypted (AES-256-GCM)
echo [4] Strict E2EE Only (Rejects all unencrypted traffic)
echo ====================================================
set /p mode="Enter choice (1-4): "

if "%mode%"=="1" (
    echo Starting in Non-Secure Mode...
    python deskpulse_server.py
)
if "%mode%"=="2" (
    set /p token="Enter Auth Token: "
    python deskpulse_server.py --token %token%
)
if "%mode%"=="3" (
    set /p key="Enter AES Encryption Key: "
    python deskpulse_server.py --key %key%
)
if "%mode%"=="4" (
    set /p key="Enter AES Encryption Key: "
    python deskpulse_server.py --only-e2ee --key %key%
)
pause
```

#### Linux / macOS (`start_lazy_assistant.sh`)
```bash
#!/usr/bin/env bash
echo "===================================================="
echo "Select Lazy Assistant Security Mode:"
echo "[1] Non-Secure (Open LAN - Quick Start)"
echo "[2] Token Authenticated (HMAC-SHA256)"
echo "[3] Full End-to-End Encrypted (AES-256-GCM)"
echo "[4] Strict E2EE Only (Rejects all unencrypted traffic)"
echo "===================================================="
read -p "Enter choice (1-4): " mode

if [ "$mode" = "1" ]; then
    echo "Starting in Non-Secure Mode..."
    python3 deskpulse_server.py
elif [ "$mode" = "2" ]; then
    read -p "Enter Auth Token: " token
    python3 deskpulse_server.py --token "$token"
elif [ "$mode" = "3" ]; then
    read -p "Enter AES Encryption Key: " key
    python3 deskpulse_server.py --key "$key"
elif [ "$mode" = "4" ]; then
    read -p "Enter AES Encryption Key: " key
    python3 deskpulse_server.py --only-e2ee --key "$key"
fi
```

---

### 4.5. VLC Media Player Remote Setup

1. Open VLC Media Player on PC and press `Ctrl+P` (Tools > Preferences).
2. Under **Show settings** at the bottom-left, select **All**.
3. In the left navigation, select **Interface** > **Main interfaces**, and check **Web**.
4. Expand **Main interfaces** > select **Lua**. Under **Lua HTTP**, set a password (e.g. `admin`) and click **Save**.
5. Restart VLC.
6. In Lazy Assistant, ensure the VLC password in your PC profile matches your Lua HTTP password.

---

### 4.6. Wake-on-LAN (WoL) Setup

1. **Motherboard BIOS/UEFI**: Enable "Wake on Magic Packet", "PCIe Power On", or "Wake on LAN" under Power Management / ACPI settings.
2. **Network Card Driver**: In Windows Device Manager > Network Adapters > Properties > Power Management, check "Allow this device to wake the computer" and "Only allow a magic packet to wake the computer".
3. **MAC Address**: Run `ipconfig /all` on Windows or `ip link` on Linux to find your network interface's Physical/MAC Address (e.g. `00:1A:2B:3C:4D:5E`).
4. Enter this MAC address in your Lazy Assistant PC profile. Now you can wake the PC with 1 tap from sleep or shutdown!

---

### 4.7. Server-Side HTTPS (TLS/SSL) Setup

#### Method 1: Generate Self-Signed Certificates & Run with OpenSSL
1. Generate certificate and private key:
   ```bash
   openssl req -x509 -newkey rsa:4096 -nodes -out cert.pem -keyout key.pem -days 365
   ```
2. In `deskpulse_server.py`, pass `ssl_context`:
   ```python
   app.run(host='0.0.0.0', port=server_port, ssl_context=('cert.pem', 'key.pem'))
   ```

#### Method 2: Testing with pyOpenSSL (Ad-hoc)
```bash
pip install pyOpenSSL
# In deskpulse_server.py:
app.run(host='0.0.0.0', port=server_port, ssl_context='adhoc')
```

#### Method 3: Reverse Proxy (Caddy / Nginx)
Run Caddy or Nginx in front of Flask with TLS termination:
```caddy
https://192.168.1.100:5443 {
    tls internal
    reverse_proxy localhost:5000
}
```

*Note on Android Trust*: Android OS rejects self-signed certificates by default unless the CA is installed in *Settings > Security > More security settings > Install from storage > CA Certificate*. Lazy Assistant's built-in **AES-256-GCM E2EE mode** is strongly recommended for local networks as it provides authenticated 256-bit encryption without requiring root certificates or domain names.

---

### 4.8. Android Quick Settings Notification Shade Tiles

Lazy Assistant provides 5 system `TileService` implementations for instant control without unlocking or opening the application:

1. **Sleep PC (`DeskPulseTileService`)**: Sends immediate Sleep / Standby command to the default computer.
2. **Mute PC (`DeskPulseMuteTileService`)**: Toggles master volume mute and unmute with real-time bidirectional state sync and visual indicator.
3. **Hibernate PC (`DeskPulseHibernateTileService`)**: Sends immediate Hibernate command (custom ascending ZZZ icon).
4. **Lock PC (`DeskPulseLockTileService`)**: Instantly locks the remote desktop workstation session.
5. **Shutdown PC (`DeskPulseShutdownTileService`)**: Initiates a clean remote system power down.

#### Long-Press Behavior
Long-pressing any of the Quick Settings tiles launches the app directly into `MainActivity` via `android.service.quicksettings.action.QS_TILE_PREFERENCES` instead of opening the system App Info page.

#### How to Add to Notification Shade
1. Pull down the Android notification shade twice to open full Quick Settings.
2. Tap the **Pencil / Edit** icon.
3. Locate **Sleep PC**, **Mute PC**, **Hibernate PC**, **Lock PC**, or **Shutdown PC** under the Lazy Assistant section.
4. Drag the tiles into your active tiles bar and tap back.


