# Lazy Assistant (Lazy Ass) - Plugin System Architecture Plan

Because Lazy Assistant is a dual-tier system (**Android App** + **Python PC Companion Server**), extending functionality requires two complementary layers:
1. **Host-Side Plugin Engine (PC Companion)**: Runs custom logic on the PC (e.g., controlling OBS, launching games, querying GPU sensors, Spotify playback, running PowerShell/bash scripts).
2. **Client-Side Dynamic UI Engine (Android App)**: Discovers available plugins from the connected PC, renders interactive controls dynamically, and manages plugin state without needing to recompile the Android APK for every new capability.

---

## 1. Plugin Specification & Contract (JSON Schema)

Every plugin exposes a manifest describing its identity, capabilities, and declarative UI layout.

### Example Manifest (`manifest.json`):
```json
{
  "id": "obs_studio",
  "name": "OBS Studio Remote",
  "version": "1.0.0",
  "author": "Community",
  "description": "Start/Stop recording, toggle streaming, and switch scenes.",
  "category": "Broadcasting",
  "icon": "videocam",
  "endpoints": {
    "status": "/plugins/obs_studio/status",
    "action": "/plugins/obs_studio/action"
  },
  "ui": {
    "layout": "card",
    "components": [
      {
        "type": "toggle",
        "id": "streaming",
        "label": "Stream Live",
        "actionId": "toggle_stream",
        "stateKey": "is_streaming"
      },
      {
        "type": "button_grid",
        "columns": 2,
        "items": [
          { "id": "scene_cam", "label": "Webcam Scene", "actionId": "set_scene", "params": { "name": "Cam" } },
          { "id": "scene_game", "label": "Gaming Scene", "actionId": "set_scene", "params": { "name": "Game" } }
        ]
      },
      {
        "type": "metric",
        "label": "Dropped Frames",
        "stateKey": "dropped_frames",
        "unit": "fps"
      }
    ]
  }
}
```

---

## 2. Server-Side Plugin Architecture (Python Companion)

### Directory Structure on PC
```
lazy_assistant_server/
│── lazy_assistant_server.py       # Core HTTP daemon
│── plugins/                       # User plugin directory
│   ├── obs_remote/
│   │   ├── manifest.json
│   │   └── plugin.py              # Hook implementations
│   ├── spotify_player/
│   │   ├── manifest.json
│   │   └── plugin.py
│   └── hardware_monitor/
│       ├── manifest.json
│       └── plugin.py
```

### Plugin Lifecycle Interface (`BasePlugin` class):
- `on_load(context)`: Initialized when the server starts. Verifies prerequisites (e.g., checks if third-party software or libraries like `pynput` or `psutil` are present).
- `get_status() -> dict`: Returns the live state polled by Lazy Assistant.
- `execute_action(action_id: str, params: dict) -> dict`: Executes the requested action safely and returns `{ "success": bool, "message": str }`.
- `on_unload()`: Cleans up background threads, sockets, or listeners.

### Auto-Discovery Endpoint:
- **`GET /api/v1/plugins`**: Scans the `plugins/` directory, validates manifests, checks security signatures, and returns the list of active plugins and their UI definitions to the Android app during handshake/heartbeat.
- **`POST /api/v1/plugins/{id}/action`**: Routes action calls directly to the target plugin's `execute_action` method under the existing token/HMAC-SHA256 authentication envelope.

---

## 3. Client-Side Dynamic UI Engine (Android / Jetpack Compose)

Instead of hardcoding a screen for every possible tool, the Android app interprets the plugin UI components declaratively:

### 1. Data Layer:
- **`PluginManifest` Model**: Represents metadata, endpoints, and component trees.
- **`PluginRepository`**:
  - Fetches installed plugins during connection checks.
  - Caches manifests locally (in Room or DataStore) for offline viewing and instant rendering.
  - Subscribes to periodic telemetry per active plugin.

### 2. Declarative Component Renderer:
Create composables mapping component types to Material 3 elements:
- `"toggle"` &rarr; `Switch` / `FilledIconToggleButton`
- `"slider"` &rarr; `Slider` (e.g., custom fan speed, LED brightness)
- `"button"` / `"button_grid"` &rarr; `FilledTonalButton` or `CompactPowerButton`
- `"metric"` / `"gauge"` &rarr; Live numerical badge / progress indicator
- `"dropdown"` / `"selector"` &rarr; Segmented buttons or drop-down menu

### 3. Navigation & Presentation:
- **Dashboard Section**: Add an expandable **"Installed Plugins"** card row on the main Dashboard.
- **Plugin Marketplace / Manager Tab**:
  - Displays loaded plugins with toggle switches to enable/disable them on the phone.
  - "Scan for New Plugins" button to sync additions made on the PC.
  - Shows diagnostic information (e.g., dependencies missing on PC, permission warnings).

---

## 4. Security & Sandbox Guardrails

Because plugins can execute arbitrary code on the host PC:

1. **Authentication Enforcement**:
   - All plugin calls (`/plugins/...`) **must** pass through the same HMAC-SHA256 signature and bearer token checks as power and volume APIs.
2. **Permission Scopes**:
   - Plugins must declare required capabilities in their manifest:
     - `SCOPE_PROCESS_LAUNCH` (launching `.exe` or shell commands)
     - `SCOPE_MEDIA` (music / video players)
     - `SCOPE_FILESYSTEM` (file reading/writing)
     - `SCOPE_NETWORK` (making outbound HTTP requests)
   - The user must approve scopes on first launch or in the PC server console.
3. **Graceful Fallbacks & Crash Isolation**:
   - Each plugin runs in a protected try-catch block inside the Python handler; an error in a community plugin will never crash the core companion server or disable core power controls.

---

## 5. Potential First-Party Reference Plugins

To seed the plugin ecosystem:
1. **Media & Streaming**:
   - *Spotify Desktop Remote* (Next, Previous, Shuffle, Like, Playlist Switch).
   - *OBS Studio Control* (Scene Switcher, Mic Mute, Record / Stream toggle via OBS WebSocket).
2. **System & Hardware Utilities**:
   - *Hardware Monitor* (CPU %, GPU temperature, RAM usage, network bandwidth graph via `psutil`).
   - *Quick App Launcher* (One-tap launcher for favorite games, browsers, or dev IDEs).
3. **Gaming & Macro Deck**:
   - *Custom Hotkeys & Keystroke Macros* (Simulate key combinations like `Win+D`, `Alt+F4`, or game macros).

---

## 6. Implementation Milestones

| Milestone | Deliverables |
|---|---|
| **Phase 1: Server Plugin Loader** | Create `BasePlugin` abstract class in Python; implement auto-loading from `plugins/` directory; add `/api/v1/plugins` manifest endpoint. |
| **Phase 2: Android Dynamic Engine** | Define Kotlin data classes for Plugin UI schemas; build `DynamicPluginCard` and `DynamicComponent` Compose factories. |
| **Phase 3: Action Dispatch & Sync** | Wire dynamic actions back through the HMAC/auth network client; incorporate plugin telemetry into the background refresh loop. |
| **Phase 4: Management & Polish** | Add a Plugins management screen in the app with enable/disable toggles, refresh triggers, and error diagnostics; bundle 1–2 starter plugins (e.g. App Launcher, Hardware Stats). |
