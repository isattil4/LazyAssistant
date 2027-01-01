# Lazy Assistant (Lazy Ass)

[![License: PolyForm Noncommercial 1.0.0](https://img.shields.io/badge/License-PolyForm%20Noncommercial%201.0.0-orange.svg)](LICENSE)
[![Latest Release](https://img.shields.io/github/v/release/isattil4/LazyAssistant_Updates?label=Download)](https://github.com/isattil4/LazyAssistant_Updates/releases/latest)
![Android 7.0+](https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white)
![PC: Windows | Linux | macOS](https://img.shields.io/badge/PC-Windows%20%7C%20Linux%20%7C%20macOS-0078D6)

**Control your PC's power, volume, monitor brightness, and VLC from your couch — 100% local Wi-Fi, no account, no cloud, no ads.**

**Lazy Assistant** is a native **Android** remote control app built with **Kotlin & Jetpack Compose (Material Design 3)**, paired with a cross-platform **Python** PC companion server for **Windows, Linux, and macOS**. Free for personal and noncommercial use (source-available under [PolyForm Noncommercial 1.0.0](LICENSE)).

## Download

- **Latest Release (Android APK & Windows Installer):** [**Download from GitHub Releases**](https://github.com/isattil4/LazyAssistant_Updates/releases/latest)
- **Linux / macOS PC Companion:** Run from source with Python 3.10+ (see [Quick Start](#quick-start))
- **Auto-Updates on Android:** Both the app and server include **Ed25519 + SHA-256 verified** update checks. Power users can also track `https://github.com/isattil4/LazyAssistant_Updates` in **Obtainium**.
- **Want to try it first?** Install just the Android app and tap **Try Interactive Demo** to explore every feature with no PC setup required.

> **Sideload note:** Because releases are distributed directly via GitHub (no store intermediary), Android or Windows SmartScreen may show a standard unknown-publisher prompt. All update artifacts are verified with SHA-256 checksums and Ed25519 signatures, and full source code is available right here to inspect.

---

## Screenshots

### Power, Volume, Brightness & Live Mini-Player
| Power & System Volume | Universal Media & Brightness | Live VLC Mini-Player |
| :---: | :---: | :---: |
| <img src="docs/screenshots/control-power-volume.jpg" alt="Control tab showing HTTPS connection status, locked power actions, Edit Layout, and PC master volume slider" width="240"> | <img src="docs/screenshots/control-media-brightness.jpg" alt="Control tab scrolled to Universal Media Remote, Display Brightness slider and presets, and idle VLC mini-player" width="240"> | <img src="docs/screenshots/control-vlc-mini-player.jpg" alt="Control tab showing Universal Media Remote, Display Brightness, and VLC mini-player with live playback progress" width="240"> |
| HTTPS status (`47ms`), protected **Shutdown / Hibernate / Sleep / Restart / Lock PC**, **Edit Layout**, and master volume controls. | System-wide media keys for Spotify, YouTube & browsers, **Display Brightness** presets, and compact VLC mini-player. | Real-time playback progress and **VLC volume** right on the Control tab alongside quick media and brightness controls. |

### Full VLC Remote & Connected PC Management
| VLC Remote Hub | 200% Volume Boost & Tuning | Saved PC Profiles |
| :---: | :---: | :---: |
| <img src="docs/screenshots/vlc-remote-hub.jpg" alt="VLC tab with Subtitles, Playlist, On Finish, Browse and Stream, Video Tools, and transport controls" width="240"> | <img src="docs/screenshots/vlc-volume-tuning.jpg" alt="VLC tab scrolled to VLC Player Volume up to 200% and Playback Tuning for seek interval and playback speed" width="240"> | <img src="docs/screenshots/devices-connected.jpg" alt="Devices tab displaying connected MY PC default profile with QR share, edit, and delete actions" width="240"> |
| One-tap **Subtitles**, **Playlist**, **On Finish** automation, **Browse & Stream**, **Video Tools**, and full transport controls. | **VLC Player Volume** boost up to **200%**, custom **Seek Interval** (`5s–60s`), and **Playback Speed** (`0.5×–2.0×`). | Multi-PC profile management with live **Active** status, **Scan QR / Add Manually**, **Share QR**, edit, and delete actions. |

### Onboarding, Interactive Demo & Built-In Guide
| Connect Your PC | First-Run Devices | In-App Setup Guide |
| :---: | :---: | :---: |
| <img src="docs/screenshots/onboarding-connect-pc.png" alt="Connect Your PC onboarding screen with 3-step setup, Scan Server QR Code, Add PC Manually, Try Interactive Demo, and Open Setup Guide" width="240"> | <img src="docs/screenshots/devices-empty.png" alt="Devices tab empty state with Scan Server QR, Add Manually, and Try Interactive Demo options" width="240"> | <img src="docs/screenshots/setup-guide.jpg" alt="Built-in Setup Guide tab showing Quick Start, VLC Media, Shortcuts, Privacy and Help, and 6-character Admin code instructions" width="240"> |
| Guided 3-step onboarding with **Scan Server QR Code**, **Add PC Manually**, and **Try Interactive Demo** (no PC required). | Clean empty state for pairing your first PC via QR or manual entry, or jumping straight into Demo Mode. | Built-in **Quick Start**, **VLC Media**, **Shortcuts**, and **Privacy & Help** guides with **6-character Admin code** tips. |

---

## Features

### System Power, Scheduled Timers & Wake-on-LAN
- **Remote Power Actions (Admin)**: Trigger **Shutdown**, **Restart**, **Sleep**, **Hibernate**, or **Lock Screen** from the app or **6 Android Quick Settings Tiles**.
- **Scheduled Shutdown & Restart Timers**: Choose quick presets or set custom delays (`1–1440` minutes with `-5m`/`+5m` steppers). Active timers display live countdowns across the Android app, ongoing notification shade (with 60-second high-priority pre-expiration warning), PC System Tray, and PC Web Dashboard — and can be cancelled from any of them.
- **Directed Wake-on-LAN (WoL)**: Wakes sleeping/powered-off PCs over UDP port `9` using directed CIDR subnet broadcasts, OS interface broadcasts, and `255.255.255.255`.

### System Audio, Global Media & Multi-Monitor Brightness
- **Master Volume & Mute**: Smooth slider and step controls synced via real-time Server-Sent Events (SSE).
- **Universal Media Keys**: Play/Pause, Next, Previous, and Stop for any active desktop media player.
- **Multi-Monitor Display Brightness**: Detect all internal and external monitors or control all displays simultaneously with optimistic debounced updates.

### Full VLC Media Player Remote
- **Transport & Playback**: Play/Pause, Stop, Next/Previous, interactive timeline scrubbing, customizable seek jump intervals, playback speed (`0.25x–2.0x`), fullscreen toggle, and VLC audio boost up to **200%**.
- **Tracks, Sync & Video Tools**: Switch audio & subtitle tracks, resize subtitles (`10%–500%`), adjust audio/subtitle delay offsets (`ms`), cycle aspect ratios, and cycle/reset crop presets.
- **Playlist, Resume & Safe Folder Browser**: Inspect/play/remove/clear VLC playlists, launch VLC maximized with 1 tap when offline, resume playback and jump to next episodes via floating prompts and a compact sticky mini player, queue entire allowlisted folders, load external subtitles, or open network stream URLs (`http`, `https`, `rtsp`, `udp`, etc.).
- **On-Finish Power Automation**: Arm VLC to Sleep, Shutdown, Hibernate, or Lock after the current track or playlist finishes with a configurable grace countdown and repeat/loop conflict warnings.

### Interactive Demo Mode (No PC Required)
Tap **Try Interactive Demo** from the onboarding screen or toggle **Demo Simulator Mode** in Settings to explore every feature without a desktop server:
- Switch between **Admin** and **Guest** roles to test RBAC permissions & **Invite via QR** generation.
- Toggle **PC Online / Standby** to test offline Wake-on-LAN recovery from the Dashboard.
- Cycle VLC through **Video (MKV with tracks & crop/aspect tools)**, **Music (spinning vinyl FLAC)**, and **Offline (Launch VLC & Media Browser)** states with persistent playlist & recent history edits.
- Preview **2x Multi-Monitor** vs. **Unsupported Desktop Monitor** states, trigger a **65s Scheduled Power Timer**, test **6-char Admin code pairing (`A7K9M2` Admin / `G2U4E8` Guest)** & client revocation, and simulate **LAN Discovery**.

### Security & Multi-Device Pairing
- **TLS 1.3 / 1.2 with TOFU & `cert_fp` Pinning**: Self-signed ECDSA P-256 (RSA-2048 fallback) SAN certificates auto-generated on the host and verified on Android via Trust-On-First-Use (`TofuCertStore`). Remote cleartext API calls are rejected (`426`) when TLS is active, and external artwork/update URLs require `https://`.
- **Mandatory Nonce + HMAC-SHA256 Signed Requests**: Timestamped (`±120s` window) + per-request nonce replay-protected signing over canonicalized paths/queries layered with Bearer/device tokens.
- **Admin & Guest Access Control**: Instant pairing via **Scan & Go `v=2` QR** (10-minute expiry, strict `cert_fp` pinning when TLS is active, no embedded tokens/passwords or unpinned `v=1` fallback) or rate-limited **6-character alphanumeric Admin code** (legacy 4-digit PINs rejected), Admin-only client listing (`403` for Guests), instant client revocation, **AndroidKeyStore** credential encryption (`LocalSecretBox`), sensitive clipboard flagging (`EXTRA_IS_SENSITIVE`), encrypted/redacted profile backups, `allowBackup` credential exclusions, and lock-screen protected Quick Settings tiles by default.

### PC Companion Server & Localhost Web Dashboard
- **Dual-Protocol Single Port (`5000`) & Encrypted UDP Auto-Reconnect (`5001`)**: Serves HTTPS/TLS for mobile clients and localhost-restricted HTTP management UI (`http://localhost:5000`, guarded by loopback IP + `Host` header + Origin + CSRF checks) over port `5000` via socket `MSG_PEEK`, plus silent AES-256-GCM UDP auto-reconnect for paired PCs whose IP changed.
- **Dashboard Management Tools**: Live `<canvas>` QR codes with bundled offline fonts, physical Wi-Fi-first adapter selection, server config backup export/import, in-dashboard redacted log viewer, Guest policy controls (rename, role change, revoke all Guests), and multi-instance VLC controls (focus HTTP window, close extra windows).
- **System Tray & Autostart**: Native `pystray` tray menu showing live LAN IP, Admin code, VLC status, active timer cancellation, and OS Login Autostart toggle (`Windows`, `macOS`, `Linux`).
- **Signed Update Checks**: Both the Android app and PC server verify `latest.json` manifests via Ed25519 signatures and SHA-256 hashes (with one-click server update installation from the dashboard).

---

## Architecture Overview

| Component | Stack | Key Responsibilities |
|---|---|---|
| **Android App** (`app/src/main/java/satti/ibraheem`) | Kotlin, Jetpack Compose, Material 3, Room, DataStore, OkHttp | Adaptive Dashboard/VLC/Devices/Guide screens, Coordinators & ViewModel (`LazyAssViewModel`), `LocalSecretBox` credential encryption, TOFU + `cert_fp` + HMAC networking, WoL, encrypted UDP rebind, notifications, Quick Tiles, Interactive Demo controller (`VlcSimulationController` & `DemoSimulationDefaults`). |
| **PC Companion Server** (`lazy_assistant_server.py` + `server/`) | Python 3.10+, Flask, psutil, pycaw, cryptography, pystray, Pillow | Single-instance lifecycle, atomic `0600` config store in `USER_DATA_DIR`, physical Wi-Fi-first adapter selection, dual HTTP/TLS WSGI server, encrypted UDP `:5001` responder, OS controls, allowlisted VLC HTTP proxy + SSE broker, localhost Web Dashboard (`server/static/`), tray icon, signed updates. |

---

## Quick Start

### 1. Start the PC Companion Server
Requires **Python 3.10+** (64-bit):

```bash
pip install -r requirements.txt
python3 lazy_assistant_server.py
```

The server starts on port `5000`, opens `http://localhost:5000` automatically, and displays QR codes for **Admin** and **Guest** pairing along with your **6-character Admin code** and **1-Click VLC Auto-Configure**.

> You can also package a standalone Windows tray `.exe` and Inno Setup installer (`LazyAssistantSetup.exe`). See [BUILD_WINDOWS_EXE.md](BUILD_WINDOWS_EXE.md).

### 2. Connect the Android App
1. Open **Lazy Assistant** on your Android device (same Wi-Fi/LAN as your PC).
2. Tap **Scan Server QR Code** (or **Add PC Manually** and pair with the **6-character Admin code**) using the QR code on `http://localhost:5000`.
3. QR `v=2` payloads pre-pin your PC's TLS certificate automatically (or confirm the initial TOFU certificate prompt if adding manually) to start controlling your PC.

> Want to test right away without setting up a PC? Tap **Try Interactive Demo** directly on the onboarding card.

---

## Testing & Verification

### Python Server Suite
```bash
python3 -m py_compile lazy_assistant_server.py server/*.py tests/*.py
python3 -m unittest discover -s tests -v
```

### Android Unit & Robolectric Tests
```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

On Windows, run `gradlew.bat` instead of `./gradlew` (or invoke `gradle` directly in environments without the wrapper script).

---

## Documentation Index

- **[CODEBASE_DOCUMENTATION.md](CODEBASE_DOCUMENTATION.md)** — Module-by-module guide for Android packages, server modules, CLI flags, and workflows.
- **[TECHNICAL_GUIDE.md](TECHNICAL_GUIDE.md)** — Deep dive into threading, TLS/HMAC cryptography, VLC HTTP pooling, SSE synchronization, and Demo architecture.
- **[API_ENDPOINTS.md](API_ENDPOINTS.md)** — Complete REST, SSE, and UDP protocol reference for mobile and localhost dashboard APIs.
- **[BUILD_WINDOWS_EXE.md](BUILD_WINDOWS_EXE.md)** — Step-by-step PyInstaller (`--onedir`), Inno Setup (`installer.iss`), and Authenticode code signing instructions.
- **[SERVER_UPDATE_STRATEGY.md](SERVER_UPDATE_STRATEGY.md)** — Signed `latest.json` update architecture and user-data separation.
- **[UPDATES_SETUP_GUIDE.md](UPDATES_SETUP_GUIDE.md)** — Simple step-by-step guide to set up and publish signed releases via `LazyAssistant_Updates`.
- **[CONTRIBUTING.md](CONTRIBUTING.md)** — Local setup, testing checklist, and pull request guidelines.
- **[SECURITY.md](SECURITY.md)** — Responsible vulnerability reporting and security model overview.

## License

This project is licensed under the [PolyForm Noncommercial License 1.0.0](LICENSE) (`SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0`). See the official terms at <https://polyformproject.org/licenses/noncommercial/1.0.0>.

It is free to use, modify, and share for noncommercial purposes only. For commercial licensing or permission to sell or redistribute commercially, contact `lazyassistant1@gmail.com`.
