# Lazy Assistant — API & Protocol Reference

This document catalogs every HTTP, HTTPS, Server-Sent Events (SSE), and UDP endpoint exposed by the **Lazy Assistant PC Companion Server** (`lazy_assistant_server.py` / `server/`).

---

## 1. Transport, Ports & Base URLs

| Service | Protocol | Default Port | Bind Scope | Purpose |
|---|---|---|---|---|
| Companion Server Gateway | HTTPS (TLS 1.2+) / HTTP (`MSG_PEEK`) | `5000` (`--port` / `LAZY_ASSISTANT_PORT`) | `0.0.0.0` (mobile API) / `127.0.0.1` (web dashboard) | Mobile REST/SSE APIs & Localhost Web Management Dashboard |
| LAN Auto-Discovery | UDP Broadcast & Unicast Reply | `5001` | `0.0.0.0` | Broadcasts `{"service":"lazyass","port":5000,"ip":"...","subnet_prefix":24}` every `3s` until a client connects; restarts after `3h` idle (`IDLE_RESTART_THRESHOLD`) |
| Wake-on-LAN | UDP Broadcast | `9` | Directed `/cidr` Subnet + OS Broadcasts + `255.255.255.255` | Magic Packet (`6 x 0xFF` + `16 x MAC`) sent from Android to wake PC using persisted profile `subnetPrefixLength` |
| VLC HTTP Interface | HTTP (Localhost) | `8080` (`--vlc-port`) | `127.0.0.1` | Upstream VLC Lua HTTP interface proxied safely through `/vlc/*` |

> **Dual-Protocol Multiplexing**: `DualProtocolWSGIServer` inspects the first byte of every incoming TCP connection via `MSG_PEEK`. TLS ClientHello bytes (`0x16`) are wrapped with TLS 1.2+ (`cert.pem`/`key.pem`), while localhost browser requests over plain HTTP work on the same port.

---

## 2. Authentication, Headers & Security Guards

### 2.1 Mobile API Headers (`server/routes_mobile.py`)

Public/unauthenticated exemptions (`authenticate_request` in `server/auth.py`):
- `GET /health`
- `POST /pair` (uses PIN or QR HMAC signature instead of Bearer token)
- `GET /status` and `GET /events` allow unauthenticated access **only** if `master_token` is empty; in standard operation a 48-char hex `master_token` is always generated, so authentication is required.

All other mobile endpoints require:

| Header | Accepted Aliases | Required | Description |
|---|---|---|---|
| `Authorization` | `Authorization: Bearer <token>`, `X-LazyAssistant-Token`, `X-LazyAss-Token`, `X-DeskPulse-Token` | Yes | Either the server's `master_token` or a paired device's per-device token (`clients.json`). |
| `X-LazyAssistant-Device-Id` | `X-Device-Id`, `X-LazyAss-Device-Id`, `X-DeskPulse-Device-Id` | Recommended | Persistent UUID per app install. Used for role lookup, revocation tracking, and SSE session generation. |
| `X-LazyAssistant-Device-Name` | `X-Device-Name`, `X-LazyAss-Device-Name`, `X-DeskPulse-Device-Name` | Optional | Friendly mobile device name shown in the PC dashboard & `/clients`. |
| `X-LazyAssistant-Timestamp` | `X-LazyAss-Timestamp`, `X-DeskPulse-Timestamp` | When signing | Epoch milliseconds (13 digits) or seconds (10 digits). Must be within `±300s` (`REPLAY_WINDOW_SECONDS`). |
| `X-LazyAssistant-Signature` | `X-LazyAss-Signature`, `X-DeskPulse-Signature` | When timestamp set | Lowercase hex `HMAC-SHA256(key, payload)` (see below). |

#### HMAC-SHA256 Request Signature Formula
When `X-LazyAssistant-Timestamp` and `X-LazyAssistant-Signature` are provided, the server verifies:
```text
payload = f"{timestamp}\n{METHOD.upper()}\n{request.path}\n{raw_request_body}"
expected_hex = HMAC_SHA256(key=effective_token.encode("utf-8"), msg=payload.encode("utf-8")).hexdigest()
```
- `request.path` does **not** include the query string.
- `raw_request_body` is `""` for requests with `content_length == 0` / empty body.
- `effective_key` is the matched device token (if paired with a per-device token) or `master_token`.

#### Roles & Revocation
- **Roles**: `"admin"` (full access) or `"guest"` (read status + volume/brightness/playback/media browse, **blocked `403`** on `@require_admin` power, end-action, and client-revocation routes).
- **Revoked Devices**: Any request from a revoked `device_id` returns `401` with `{"error": "...", "revoked": true}` and immediately terminates its active SSE streams.

---

### 2.2 Localhost Web Dashboard Guards (`/` and `/api/web/*`)

1. **IP Guard**: Remote IP must be `127.0.0.1`, `::1`, `localhost`, `::ffff:127.0.0.1`, or start with `127.` / `::ffff:127.`. Remote IPs receive `403 Forbidden` (HTML page on `/`, JSON on `/api/web/*`).
2. **Origin / Referer Guard** (mutating `/api/web/*` requests): `Origin` / `Referer` hostname, when present, must resolve to `localhost`, `127.0.0.1`, or `::1`.
3. **CSRF Guard** (mutating `/api/web/*` `POST`/`PUT`/`DELETE`/`PATCH` requests): Must include `X-CSRF-Token` matching the per-launch `runtime_state.dashboard_csrf_token`. (The dashboard client calls `fetchWithCsrfRetry()` to resync `csrf_token` from `/api/web/state` automatically after server restarts.)

---

## 3. Mobile API Endpoints (`server/routes_mobile.py`)

### 3.1 Discovery, Health & Pairing

| Method | Path | Auth | Description |
|---|---|---|---|
| `GET` | `/health` | Public | Lightweight liveness check. |
| `GET` | `/status` | Token | Host metadata, HTTPS/auth status, current client role, and client counts. |
| `GET` | `/events` | Token | Real-time system Server-Sent Events stream (`initial_state`, volume/brightness/power/client/end-action events). |
| `POST` | `/pair` | PIN or QR Sig | Pairs an Android device as `admin` or `guest` and issues a unique 32-hex device token. |
| `GET` | `/clients` | Token | Lists paired/active devices. Returns `admin_pin` only if caller is `admin`. |
| `POST` | `/clients/revoke` | **Admin** | Revokes a paired device by `device_id` (JSON body or query param). |
| `POST`, `DELETE` | `/clients/<target_dev_id>/revoke` | **Admin** | Revokes a paired device by path parameter. |

#### Endpoint Details
- **`GET /health`**
  - **Response (`200`)**: `{"status": "ok", "app": "Lazy Assistant", "server_version": "1.0.4", "api_version": 1, "state_version": 12}`
- **`GET /status`**
  - **Response (`200`)**:
    ```json
    {
      "status": "online",
      "app": "Lazy Assistant",
      "server_version": "1.0.4",
      "api_version": 1,
      "hostname": "MY-PC",
      "os": "windows",
      "platform": "Windows-10-...",
      "authenticated": true,
      "use_https": true,
      "subnet_prefix": 24,
      "state_version": 12,
      "device_role": "admin",
      "device_id": "uuid-...",
      "active_clients": 1,
      "paired_clients": 2,
      "scheduled_power": null,
      "update_available": {
        "version": "1.0.5",
        "channel": "stable"
      }
    }
    ```
    *(Note: `update_available` is included only when a verified newer release manifest has been detected.)*
- **`POST /pair`**
  - **Request JSON**:
    ```json
    {
      "pin": "4242",
      "device_id": "android-uuid",
      "device_name": "Pixel 8",
      "role": "admin",
      "host": "192.168.1.50",
      "port": 5000,
      "ts": 1700000000,
      "sig": "<hmac_hex_from_qr>"
    }
    ```
  - **Authorization logic**:
    - Valid `admin` QR signature (`verify_qr_signature("admin", ...)`) or exact match with `admin_pin` grants `"admin"`.
    - Requesting `role: "admin"` with only a `guest` QR signature or wrong PIN fails with `403`.
    - Valid `guest` QR signature or `pin` in `("0000", "guest", "")` (when `role != "admin"`) grants `"guest"`.
    - Other incorrect PINs return `401`.
  - **Response (`200`)**:
    ```json
    {
      "status": "paired",
      "device_id": "android-uuid",
      "device_name": "Pixel 8",
      "role": "admin",
      "token": "<32-char-hex-device-token>",
      "state_version": 13,
      "use_https": true
    }
    ```
- **`GET /events`** (SSE, `text/event-stream`)
  - Emits immediate `initial_state` frame, then real-time event frames (`volume_change`, `mute_change`, `brightness_change`, `media_action`, `power_action`, `client_paired`, `client_revoked`, `token_rotated`, `vlc_end_action`), plus `: keep-alive\n\n` every `15s`.
  - Envelope format:
    ```json
    {"version": 14, "event": "volume_change", "data": {"volume": 65, "muted": false}, "source_device_id": "...", "timestamp": 1700000001.2}
    ```

---

### 3.2 System Audio, Display & Global Media Keys

| Method | Path | Auth | Request / Query | Response (`200`) |
|---|---|---|---|---|
| `GET` | `/audio/status` | Token | — | `{"volume": 0..100, "muted": bool, "state_version": int}` |
| `POST` | `/audio/volume` | Token | `{"volume": 0..100}` | `{"volume": int, "muted": false, "state_version": int}` |
| `POST` | `/audio/mute` | Token | `{"muted": bool}` | `{"muted": bool, "state_version": int}` |
| `GET` | `/display/brightness` | Token | — | `{"supported": bool, "brightness": int, "monitors": [{"id":"0","name":"...","brightness":int}], "state_version": int}` |
| `POST` | `/display/brightness` | Token | `{"brightness": 0..100, "display": null \| "0" \| "all"}` | Same schema as `GET /display/brightness` |
| `POST` | `/media/play_pause` | Token | — | `{"action": "play_pause", "status": "ok", "state_version": int}` |
| `POST` | `/media/next` | Token | — | `{"action": "next", "status": "ok", "state_version": int}` |
| `POST` | `/media/previous` | Token | — | `{"action": "previous", "status": "ok", "state_version": int}` |
| `POST` | `/media/stop` | Token | — | `{"action": "stop", "status": "ok", "state_version": int}` |

---

### 3.3 System Power Actions (`@require_admin`)

| Method | Path | Auth | Request JSON | Behavior |
|---|---|---|---|---|
| `POST` | `/power/shutdown` | **Admin** | `{"delay": <seconds>}` (optional, default `0`) | Schedules or triggers OS shutdown; broadcasts `power_action` SSE event. |
| `POST` | `/power/restart` | **Admin** | `{"delay": <seconds>}` (optional, default `0`) | Schedules or triggers OS reboot; broadcasts `power_action` SSE event. |
| `POST` | `/power/hibernate` | **Admin** | — | Runs asynchronous OS hibernate (`shutdown /h`, `systemctl hibernate`, `pmset sleepnow`). |
| `POST` | `/power/sleep` | **Admin** | — | Runs asynchronous OS sleep/suspend. |
| `POST` | `/power/lock` | **Admin** | — | Locks desktop workstation immediately (`LockWorkStation`, `CGSession -suspend`, `loginctl lock-session`). |
| `POST` | `/power/cancel` | **Admin** | — | Cancels any pending shutdown/restart timer **and** cancels any armed VLC end-of-playback action. |

---

### 3.4 VLC Media Player Proxy & Control (`/vlc/*`)

All `/vlc/*` endpoints accept optional `vlc_port` / `vlc_pass` (query string or JSON body) to override configured server defaults. Status/command responses are enriched with:
- `sub_text_scale` (`10..500`), `audio_delay_ms`, `subtitle_delay_ms`, `aspect_ratio`, `crop_ratio`
- `vlc_installed`, `vlc_port`, `vlc_instance_count`, `http_owner_pid`, `vlc_instance_warning`
- `repeat` (`bool`), `loop` (`bool`), `end_action` (`{armed, action, mode, grace_seconds, countdown_remaining, warning, armed_by, vlc_port}`)

| Method | Path | Auth | Description |
|---|---|---|---|
| `GET` | `/vlc/status` | Token | Fetches VLC `status.json` enriched with runtime state, instance diagnostics, and `end_action`. Returns `502` if VLC HTTP is unreachable. |
| `GET`, `POST` | `/vlc/command` | Token | Executes VLC HTTP commands (via query params and/or JSON body) and broadcasts wake signal to `/vlc/events`. |
| `POST` | `/vlc/launch` | Token | Launches VLC with `--extraintf=http --http-port=... --one-instance`, auto-configuring `vlcrc` if unconfigured, and brings VLC's window to the foreground maximized. Returns `404` if VLC is not installed. |
| `GET` | `/vlc/media/browse` | Token | Lists allowlisted PC media folders (when `folder` omitted) or directory contents + filtered media files inside an allowlisted folder (`?folder=<path>`). Always returns up to `4` valid `recent` items. |
| `POST`, `DELETE` | `/vlc/media/recent/remove` | Token | Removes a single recent item (`{"target": "...", "media_type": "file"\|"stream"}`) or clears all (`{"clear_all": true}`). |
| `POST` | `/vlc/open` | Token | Opens or enqueues (`enqueue: true`) an allowlisted local `path` or safe `url` (`http`, `https`, `rtsp`, `rtsps`, `rtp`, `udp`, `mms`, `mmsh`), auto-launching VLC if closed and recording to recent history (`max 4`). |
| `GET` | `/vlc/playlist` | Token | Proxies VLC `playlist.json`. |
| `GET` | `/vlc/art` | Token | Proxies VLC current item artwork (`/art`) as binary image bytes (`404` if none). |
| `GET` | `/vlc/end-action` | Token | Returns current armed VLC finish-timer state snapshot. |
| `POST` | `/vlc/end-action` | **Admin** | Arms power action (`sleep`, `shutdown`, `hibernate`, `lock`) for mode `after_track` or `after_playlist` with `grace_seconds` (`0..120`, default `30`). |
| `POST`, `DELETE` | `/vlc/end-action/cancel` (`POST`), `/vlc/end-action` (`DELETE`) | **Admin** | Cancels an armed finish timer or active countdown. |
| `GET` | `/vlc/events` | Token | SSE stream multiplexed from `VlcEventBroker`. Shares 1 persistent socket to VLC across all mobile clients; emits snapshots on state/track/volume/stream/AV-tool/end-action/instance changes or offline transitions. |

#### Special Server-Synthesized Commands on `/vlc/command`
In addition to standard VLC `status.json` commands (`pl_pause`, `pl_stop`, `pl_next`, `pl_previous`, `pl_random`, `pl_repeat`, `pl_loop`, `pl_play` + `id`, `pl_delete` + `id`, `pl_empty`, `seek` + `val`, `volume` + `val`, `fullscreen`, `rate` + `val`, `audio_track` + `val`, `subtitle_track` + `val`, `key` + `val`), the server handles:
- `command=subtitle_scale&val=<10..500>`: Resets via `subtitle-text-scale-normal` and steps to target `%` over a single reused HTTP connection.
- `command=audiodelay_ms&val=<ms>` or `delta=<ms>`: Converts milliseconds to VLC seconds (`-10.000..10.000`).
- `command=subdelay_ms&val=<ms>` or `delta=<ms>`: Converts milliseconds to VLC seconds.
- `command=aspectratio&val=<ratio|default>`: Normalizes `"default"`, `""`, `"reset"`, `"none"`, `"0:0"` to VLC wire `""` (with hotkey fallback if VLC build ignores empty `aspectratio`) to restore default aspect ratio reliably.
- `command=crop_reset`: Steps VLC's `crop` hotkey until index `0` (`Default`).

---

## 4. Localhost Web Dashboard Endpoints (`server/routes_web.py`)

> **Access Policy**: Strictly `127.0.0.1` / `::1`. All `POST` routes require `X-CSRF-Token` and localhost `Origin`/`Referer`.

| Method | Path | Description |
|---|---|---|
| `GET` | `/` | Serves the single-page management dashboard HTML (`server/static/dashboard.html`, `Cache-Control: no-store`) with injected `__CSRF_TOKEN__`, `__INITIAL_PIN__`, and `__INITIAL_TOKEN__`. |
| `GET` | `/static/<asset_name>` | Serves allowlisted dashboard assets (`dashboard.css`, `dashboard.js`, `qrcode.min.js`, `app_icon.ico`) strictly on localhost (`404` for unallowlisted or traversal paths). |
| `GET` | `/favicon.ico` | Serves `app_icon.ico` (`image/x-icon`, 24h cache; SVG fallback if missing). |
| `GET` | `/api/web/events` | Localhost SSE stream pushing `connected`, `client_activity`, `client_revoked`, `network_change`, `adapter_changed`, `pin_randomized`, `vlc_changed`, `vlc_end_action`, `vlc_folders_changed`, `autostart_changed`, `ip_alert_dismissed`, `update_status`, `server_shutdown`. |
| `GET` | `/api/web/state` | Full dashboard state JSON: `server_version`, `api_version`, `csrf_token`, `subnet_prefix`, adapters (with CIDR `subnet_prefix`), active IP/shift flags, VLC installation/running/instance diagnostics, Admin/Guest `v=1` QR payloads (including `subnet_prefix`) + signatures, paired clients, autostart status, `scheduled_power`, end-action state, allowlisted media folders, and `updates` status snapshot. Optional `?refresh_qr=1` rotates QR timestamp. |
| `POST` | `/api/web/adapter` | Sets active physical adapter (`{"ip": "..."}`), persists `selected_adapter_ip` in `settings.json`. Returns `400` if adapter not found. |
| `POST` | `/api/web/token/rotate` | Generates fresh 48-char hex `master_token`, saves to `settings.json`, broadcasts `token_rotated` SSE. |
| `POST` | `/api/web/pin/randomize` | Generates new random 4-digit `admin_pin` (`1000..9999`), saves to `clients.json`. |
| `POST` | `/api/web/clients/revoke` | Revokes a paired mobile device (`{"device_id": "..."}`). |
| `POST` | `/api/web/vlc/skip` | Marks `vlc_skipped = true` in `settings.json` to dismiss missing-VLC banner. |
| `POST` | `/api/web/vlc/config` | Saves custom `vlc_port` and `vlc_password` (`{"port": 8080, "password": "..."}`). |
| `POST` | `/api/web/vlc/autoconfig` | Writes `extraintf=http`, `http-password` (random 12-hex), `http-port`, `one-instance=1`, and `one-instance-when-started-from-file=1` into VLC's `vlcrc` (`[core]` when sectioned); persists credentials to `settings.json`. |
| `POST` | `/api/web/vlc/folders/add` | Validates an existing directory (`{"path": "..."}`), canonicalizes via `os.path.realpath`, deduplicates, and adds to `vlc_media_folders`. |
| `POST` | `/api/web/vlc/folders/pick` | Opens native OS folder picker dialog (Windows PowerShell `FolderBrowserDialog` + `--pick-folder` Tk fallback; macOS `osascript`; Linux `zenity`/`kdialog`/`tkinter`) guarded by `_FOLDER_PICK_LOCK`. Auto-adds selected folder (`501` if headless/unavailable, `400` if dialog already open). |
| `POST` | `/api/web/vlc/folders/remove` | Removes a folder from `vlc_media_folders` (`{"path": "..."}`). |
| `POST` | `/api/web/vlc/end-action/cancel` | Cancels active VLC finish timer/countdown from the PC dashboard (`source_device_id="web_dashboard"`). |
| `POST` | `/api/web/power/cancel` | Cancels active scheduled PC Shutdown/Restart timer from the PC dashboard (`source_device_id="web_dashboard"`). |
| `POST` | `/api/web/dismiss-ip-alert` | Clears `runtime_state.ip_changed` alert flag. |
| `POST` | `/api/web/autostart` | Enables or disables OS login autostart (`{"enabled": bool}`). |
| `POST` | `/api/web/updates/check` | Triggers an immediate signed `latest.json` update manifest check (`verify_signed_manifest`) and returns updated `updates` status. |
| `POST` | `/api/web/updates/config` | Updates and persists update `channel` (`stable`\|`beta`), `policy` (`notify`\|`manual`), optional custom `manifest_url`, and Ed25519 `public_key` in `settings.json`. |
| `POST` | `/api/web/shutdown` | Marks shutdown state, notifies SSE subscribers, and exits process cleanly after response flush. |

---

## 5. Standard Error Responses

| Status Code | Meaning | Typical JSON Shape |
|---|---|---|
| `400 Bad Request` | Validation failure (`ValueError`), malformed inputs, invalid VLC end-action params, dialog already open | `{"error": "..."}` |
| `401 Unauthorized` | Missing/invalid Bearer token, invalid pairing PIN, or revoked device | `{"error": "...", "revoked": true}` *(when revoked)* |
| `403 Forbidden` | Guest calling `@require_admin` route, expired HMAC timestamp (`>300s`), HMAC mismatch, non-localhost access to `/` or `/api/web/*`, invalid CSRF/Origin, or path traversal outside allowlisted media folders | `{"error": "Forbidden: ..."}` |
| `404 Not Found` | Unknown device ID on revoke, VLC binary not installed on `/vlc/launch`, or missing file on `/vlc/open` | `{"error": "..."}` |
| `500 Internal Server Error` | Unhandled server exception | `{"error": "..."}` |
| `501 Not Implemented` | Native folder picker unavailable in headless environment (`/api/web/vlc/folders/pick`) | `{"error": "...", "picker_unavailable": true}` |
| `502 Bad Gateway` | Upstream VLC HTTP port (`127.0.0.1:8080`) unreachable or connection dropped | `{"error": "Cannot reach VLC at 127.0.0.1:8080 (...)"}` |
