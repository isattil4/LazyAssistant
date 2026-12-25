# Lazy Assistant — API & Protocol Reference

This document catalogs every HTTP, HTTPS, Server-Sent Events (SSE), and UDP endpoint exposed by the **Lazy Assistant PC Companion Server** (`lazy_assistant_server.py` / `server/`).

---

## 1. Transport, Ports & Base URLs

| Service | Protocol | Default Port | Bind Scope | Purpose |
|---|---|---|---|---|
| Companion Server Gateway | HTTPS (TLS 1.2+, negotiates TLS 1.3 with TLS 1.2 fallback) / HTTP (`MSG_PEEK`) | `5000` (`--port` / `LAZY_ASSISTANT_PORT`) | `0.0.0.0` (mobile API) / `127.0.0.1` (web dashboard) | Mobile REST/SSE APIs & Localhost Web Management Dashboard |
| LAN Auto-Reconnect | Encrypted UDP (AES-256-GCM + rotating `lookup_id`) | `5001` | `0.0.0.0` | Silent responder listening for paired device probes and replying via unicast with `server_id`, `port`, `https`, and `subnet_prefix` |
| Wake-on-LAN | UDP Broadcast | `9` | Directed `/cidr` Subnet + OS Broadcasts + `255.255.255.255` | Magic Packet (`6 x 0xFF` + `16 x MAC`) sent from Android to wake PC using persisted profile `subnetPrefixLength` |
| VLC HTTP Interface | HTTP (Localhost) | `8080` (`--vlc-port`) | `127.0.0.1` | Upstream VLC Lua HTTP interface proxied safely through `/vlc/*` |

> **Dual-Protocol Multiplexing & TLS Enforcement**: `DualProtocolWSGIServer` inspects the first byte of every incoming TCP connection via `MSG_PEEK`. TLS ClientHello bytes (`0x16`) are wrapped with `ssl.PROTOCOL_TLS_SERVER` (`TLSv1.2` minimum; negotiates TLS 1.3 with modern Android clients), while localhost browser requests over plain HTTP work on the same port. Non-localhost API requests over cleartext HTTP are rejected with `426 Upgrade Required` whenever TLS is active.

---

## 2. Authentication, Headers & Security Guards

### 2.1 Mobile API Headers (`server/routes_mobile.py`)

Public/unauthenticated exemptions (`authenticate_request` in `server/auth.py`):
- `GET /health` (still enforces `check_remote_tls_requirement` -> `426` on remote cleartext when TLS is active)
- `POST /pair` (uses 6-character alphanumeric Admin code or HMAC-signed `v=2` QR payload; enforces TLS requirement and `PairRateLimiter`)

All other mobile endpoints fail closed (`401`) without a valid token and require:

| Header | Accepted Aliases | Required | Description |
|---|---|---|---|
| `Authorization` | `Authorization: Bearer <token>`, `X-LazyAssistant-Token`, `X-LazyAss-Token` | Yes | Either the server's `master_token` or a paired device's per-device token (`clients.json`). |
| `X-LazyAssistant-Device-Id` | `X-LazyAss-Device-Id`, `X-Device-Id` | Recommended | Persistent UUID per app install. Used for role lookup, revocation tracking, and SSE session generation. |
| `X-LazyAssistant-Device-Name` | `X-LazyAss-Device-Name`, `X-Device-Name` | Optional | Friendly mobile device name shown in the PC dashboard & `/clients`. |
| `X-LazyAssistant-Timestamp` | `X-LazyAss-Timestamp` | **Yes** | Epoch milliseconds (13 digits) or seconds (10 digits). Must be within `±120s` (`REPLAY_WINDOW_SECONDS`). |
| `X-LazyAssistant-Nonce` | `X-LazyAss-Nonce` | **Yes** | Per-request 128-bit random hex nonce tracked in bounded `RequestNonceCache` to reject replays (`403`). |
| `X-LazyAssistant-Signature` | `X-LazyAss-Signature` | **Yes** | Lowercase hex `HMAC-SHA256(key, payload)` (see below). |

#### HMAC-SHA256 Request Signature Formula
`authenticate_request` requires timestamp, nonce, and signature headers on every authenticated mobile call (`403` if missing, expired, mismatched, or replayed):
```text
canonical_path = f"{request.path}?{sorted_rfc3986_query}" if query else request.path
payload = f"{timestamp}\n{nonce}\n{METHOD.upper()}\n{canonical_path}\n{raw_request_body}"
expected_hex = HMAC_SHA256(key=effective_token.encode("utf-8"), msg=payload.encode("utf-8")).hexdigest()
```
- Query parameters are sorted by `(key, value)` and percent-encoded per RFC 3986 (`safe=""`) identically in `server/auth.py` and `CryptoUtil.kt`.
- `raw_request_body` is `""` for requests with `content_length == 0` / empty body.
- `effective_key` is the matched per-device token (when paired with a device token) or `master_token`.

#### Roles & Revocation
- **Roles**: `"admin"` (full access) or `"guest"` (read status + volume/brightness/playback/media browse, **blocked `403`** on `@require_admin` power, update check, end-action, and client-revocation routes).
- **Revoked Devices**: Any request from a revoked `device_id` returns `401` with `{"error": "...", "revoked": true}` and immediately terminates its active SSE streams.

---

### 2.2 Localhost Web Dashboard Guards (`/` and `/api/web/*`)

1. **IP Guard**: Remote IP must be `127.0.0.1`, `::1`, `localhost`, `::ffff:127.0.0.1`, or start with `127.` / `::ffff:127.`. Remote IPs receive `403 Forbidden` (HTML page on `/`, JSON on `/api/web/*`).
2. **`Host` Header Guard**: `is_localhost_host_header(request.host)` rejects non-loopback `Host` headers with `403 Forbidden` to prevent DNS rebinding attacks.
3. **Origin / Referer Guard** (mutating `/api/web/*` requests): `Origin` / `Referer` hostname, when present, must resolve to `localhost`, `127.0.0.1`, or `::1`.
4. **CSRF Guard** (mutating `/api/web/*` `POST`/`PUT`/`DELETE`/`PATCH` requests): Must include `X-CSRF-Token` matching the per-launch `runtime_state.dashboard_csrf_token`. (The dashboard client calls `fetchWithCsrfRetry()` to resync `csrf_token` from `/api/web/state` automatically after server restarts.)

---

## 3. Mobile API Endpoints (`server/routes_mobile.py`)

### 3.1 Discovery, Health & Pairing

| Method | Path | Auth | Description |
|---|---|---|---|
| `GET` | `/health` | Public | Lightweight liveness check (`426` on remote cleartext when TLS is active). |
| `GET` | `/status` | Token | Host metadata, HTTPS/auth status, current client role, discovery key, and client counts. |
| `POST` | `/updates/check` | **Admin** | Triggers an immediate signed `latest.json` update check and returns update availability metadata. |
| `GET` | `/events` | Token | Real-time system Server-Sent Events stream (`initial_state`, volume/brightness/power/client/end-action events). |
| `POST` | `/pair` | Code or QR Sig | Pairs an Android device as `admin` or `guest` (rate-limited after 5 failed attempts/5 min) and issues a 32-hex device token + 64-hex `discovery_key`. |
| `GET` | `/clients` | **Admin** | Lists paired/active devices and includes `admin_pin`. Returns `403` for Guests. |
| `POST` | `/clients/revoke` | **Admin** | Revokes a paired device by `device_id` (JSON body or query param). |
| `POST`, `DELETE` | `/clients/<target_dev_id>/revoke` | **Admin** | Revokes a paired device by path parameter. |

#### Endpoint Details
- **`GET /health`**
  - **Response (`200`)**: `{"status": "ok", "app": "Lazy Assistant", "server_id": "...", "server_version": "X.Y.Z", "api_version": 1, "state_version": 12}`
- **`GET /status`**
  - **Response (`200`)**:
    ```json
    {
      "status": "online",
      "app": "Lazy Assistant",
      "server_id": "srv-uuid-...",
      "server_version": "X.Y.Z",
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
      "discovery_key": "<64-char-hex-aes256-key>",
      "update_available": {
        "version": "X.Y.Z",
        "channel": "stable"
      }
    }
    ```
    *(Note: `discovery_key` is included for paired/authenticated devices with a valid `device_id`; `update_available` is included only when a verified newer release manifest has been detected.)*
- **`POST /pair`**
  - **Request JSON**:
    ```json
    {
      "pin": "A7K9M2",
      "device_id": "android-uuid",
      "device_name": "Pixel 8",
      "role": "admin",
      "host": "192.168.1.50",
      "port": 5000,
      "ts": 1700000000,
      "cert_fp": "<sha256_hex>",
      "sig": "<hmac_hex_from_qr>"
    }
    ```
  - **Authorization logic**:
    - Rate-limited per IP via `PairRateLimiter`: 5 failed attempts within 5 minutes trigger a 5-minute `429 Too Many Requests` cooldown with `Retry-After`.
    - QR signatures are signed strictly with high-entropy server/admin tokens (never the Admin code), strictly enforce `cert_fp`-bound `v=2` payloads whenever TLS is active (`v=2&host=...&port=...&role=...&ts=...&cert_fp=...`, rejecting unpinned `v=1` payloads), and expire after `600s` (`QR_MAX_AGE_SECONDS`).
    - Admin pairing codes must be **6 uppercase alphanumeric characters** (unambiguous alphabet); legacy 4-digit PINs are rejected on startup, `/pair`, and backup import.
    - Non-Admin callers cannot overwrite an existing Admin `device_id`, and revoked devices cannot re-enter without valid Admin authorization.
    - Valid `admin` QR signature (`verify_qr_signature("admin", ...)`) or exact match with `admin_pin` grants `"admin"`.
    - Requesting `role: "admin"` with only a `guest` QR signature or invalid credentials fails with `403`.
    - Valid `guest` QR signature grants `"guest"`.
    - All other missing/invalid credentials return `401` (no unauthenticated guest fallback).
  - **Response (`200`)**:
    ```json
    {
      "status": "paired",
      "server_id": "srv-uuid-...",
      "device_id": "android-uuid",
      "device_name": "Pixel 8",
      "role": "admin",
      "token": "<32-char-hex-device-token>",
      "discovery_key": "<64-char-hex-aes256-key>",
      "state_version": 13,
      "use_https": true,
      "cert_fp": "<sha256_hex>"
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

All `/vlc/*` endpoints strictly dial the server-configured `127.0.0.1` VLC port and password (client `vlc_port`/`vlc_pass` header/query overrides are ignored, and query params are stripped on `/vlc/status`, `/vlc/playlist`, and `/vlc/art`). Status/command responses are enriched with:
- `sub_text_scale` (`10..500`), `audio_delay_ms`, `subtitle_delay_ms`, `aspect_ratio`, `crop_ratio`
- `vlc_installed`, `vlc_port`, `vlc_instance_count`, `http_owner_pid`, `vlc_instance_warning`
- `repeat` (`bool`), `loop` (`bool`), `end_action` (`{armed, action, mode, grace_seconds, countdown_remaining, warning, armed_by, vlc_port}`)

| Method | Path | Auth | Description |
|---|---|---|---|
| `GET` | `/vlc/status` | Token | Fetches VLC `status.json` enriched with runtime state, instance diagnostics, and `end_action`. Returns `502` if VLC HTTP is unreachable. |
| `GET`, `POST` | `/vlc/command` | Token | Executes allowlisted VLC HTTP commands (via query params and/or JSON body) and broadcasts wake signal to `/vlc/events`. |
| `POST` | `/vlc/launch` | Token | Configures `vlcrc` via `autoconfig_vlc_lua_http` if needed, launches VLC with `--extraintf=http --http-port=... --one-instance` (never passing `--http-password=` in CLI args), and brings VLC's window to the foreground maximized. Returns `404` if VLC is not installed. |
| `GET` | `/vlc/media/browse` | Token | Lists allowlisted PC media folders (when `folder` omitted) or directory contents + filtered media files inside an allowlisted folder (`?folder=<path>`). Always returns up to `4` valid `recent` items. |
| `POST`, `DELETE` | `/vlc/media/recent/remove` | Token | Removes a single recent item (`{"target": "...", "media_type": "file"\|"stream"}`) or clears all (`{"clear_all": true}`). |
| `POST` | `/vlc/media/queue-folder` | Token | Enqueues (or replaces queue with) all supported media files inside an allowlisted folder. |
| `POST` | `/vlc/open` | Token | Opens or enqueues (`enqueue: true`) an allowlisted local `path` or safe `url` (`http`, `https`, `rtsp`, `rtsps`, `rtp`, `udp`, `mms`, `mmsh`), auto-launching VLC if closed and recording to recent history (`max 4`). |
| `POST` | `/vlc/subtitle/load` | Token | Loads an external subtitle file from an allowlisted folder into the active VLC playback session. |
| `POST` | `/vlc/resume` | Token | Resumes a tracked media item or jumps to the next episode from persisted watch history (`vlc_watch_history.json`, capped at 300 KB). |
| `POST` | `/vlc/resume/dismiss` | Token | Dismisses the current resume prompt without deleting saved history. |
| `POST` | `/vlc/resume/clear` | Token | Clears resume/watch history for a specific item or all entries. |
| `GET` | `/vlc/playlist` | Token | Proxies VLC `playlist.json`. |
| `GET` | `/vlc/art` | Token | Proxies VLC current item artwork (`/art`) as binary image bytes (`404` if none). |
| `GET` | `/vlc/end-action` | Token | Returns current armed VLC finish-timer state snapshot. |
| `POST` | `/vlc/end-action` | **Admin** | Arms power action (`sleep`, `shutdown`, `hibernate`, `lock`) for mode `after_track` or `after_playlist` with `grace_seconds` (`0..120`, default `30`). |
| `POST`, `DELETE` | `/vlc/end-action/cancel` (`POST`), `/vlc/end-action` (`DELETE`) | **Admin** | Cancels an armed finish timer or active countdown. |
| `GET` | `/vlc/events` | Token | SSE stream multiplexed from `VlcEventBroker`. Shares 1 persistent socket to VLC across all mobile clients; emits snapshots on state/track/volume/stream/AV-tool/end-action/instance changes or offline transitions. |

#### Allowlisted & Server-Synthesized Commands on `/vlc/command`
`/vlc/command` strictly enforces `_ALLOWED_VLC_COMMANDS` (`pl_pause`, `pl_play`, `pl_stop`, `pl_next`, `pl_previous`, `pl_loop`, `pl_repeat`, `pl_random`, `pl_empty`, `pl_delete`, `fullscreen`, `volume`, `seek`, `rate`, `audio_track`, `subtitle_track`, `audiodelay`, `subdelay`, `snapshot`) and `_ALLOWED_VLC_HOTKEYS` (`subtitle-text-scale-up`, `subtitle-text-scale-down`, `subtitle-text-scale-normal`, `crop`, `aspect-ratio`, `audiodelay-up`, `audiodelay-down`, `subdelay-up`, `subdelay-down` via `command=key&val=...`). Passing `input=` or unallowlisted commands/hotkeys returns `400` (media playback must go through `/vlc/open`). In addition, the server synthesizes:
- `command=subtitle_scale&val=<10..500>`: Resets via `subtitle-text-scale-normal` and steps to target `%` over a single reused HTTP connection.
- `command=audiodelay_ms&val=<ms>` or `delta=<ms>`: Converts milliseconds to VLC seconds (`-10.000..10.000`).
- `command=subdelay_ms&val=<ms>` or `delta=<ms>`: Converts milliseconds to VLC seconds.
- `command=aspectratio&val=<ratio|default>`: Normalizes `"default"`, `""`, `"reset"`, `"none"`, `"0:0"` to VLC wire `""` (with hotkey fallback if VLC build ignores empty `aspectratio`) to restore default aspect ratio reliably.
- `command=crop_reset`: Steps VLC's `crop` hotkey until index `0` (`Default`).

---

## 4. Localhost Web Dashboard Endpoints (`server/routes_web.py`)

> **Access Policy**: Strictly `127.0.0.1` / `::1` with loopback `Host` header (`is_localhost_host_header`). All `POST` routes require `X-CSRF-Token` and localhost `Origin`/`Referer`.

| Method | Path | Description |
|---|---|---|
| `GET` | `/` | Serves the single-page management dashboard HTML (`server/static/dashboard.html`, `Cache-Control: no-store`) with injected `__CSRF_TOKEN__` only (no credentials embedded in HTML; secrets load via authenticated `/api/web/state`). |
| `GET` | `/static/<asset_name>` | Serves allowlisted dashboard assets (`dashboard.css`, `dashboard.js`, `dashboard_clients.js`, `dashboard_diagnostics.js`, `dashboard_help.js`, `dashboard_modal_api.js`, `dashboard_qr.js`, `dashboard_render.js`, `dashboard_render_panels.js`, `dashboard_vlc.js`, `qrcode.min.js`, `app_icon.ico`, `plus_jakarta_sans.ttf`, `jetbrains_mono.ttf`) strictly on localhost (`404` for unallowlisted or traversal paths). |
| `GET` | `/favicon.ico` | Serves `app_icon.ico` (`image/x-icon`, 24h cache; SVG fallback if missing). |
| `GET` | `/api/web/events` | Localhost SSE stream pushing `connected`, `client_activity`, `client_revoked`, `network_change`, `adapter_changed`, `pin_randomized`, `vlc_changed`, `vlc_end_action`, `vlc_folders_changed`, `autostart_changed`, `ip_alert_dismissed`, `update_status`, `server_shutdown`. |
| `GET` | `/api/web/state` | Full dashboard state JSON: `server_id`, `server_version`, `api_version`, `csrf_token`, `subnet_prefix`, adapters (with CIDR `subnet_prefix`), active IP/shift flags, VLC installation/running/instance diagnostics, Admin/Guest `v=2` QR payloads (omitting reusable `token`, including `cert_fp`, `server_id`, `subnet_prefix`) + signatures, paired clients, autostart status, `scheduled_power`, end-action state, allowlisted media folders, guest policy, and `updates` status snapshot. Optional `?refresh_qr=1` rotates QR timestamp. |
| `POST` | `/api/web/adapter` | Sets active physical adapter (`{"ip": "..."}`), persists `selected_adapter_ip` in `settings.json`. Returns `400` if adapter not found. |
| `POST` | `/api/web/token/rotate` | Generates fresh 48-char hex `master_token`, saves to `settings.json`, broadcasts `token_rotated` SSE. |
| `POST` | `/api/web/pin/randomize` | Generates new random 6-character uppercase alphanumeric `admin_pin`, saves to `clients.json`. |
| `POST` | `/api/web/clients/revoke` | Revokes a paired mobile device (`{"device_id": "..."}`). |
| `POST` | `/api/web/clients/revoke-guests` | Revokes all currently paired Guest devices at once. |
| `POST` | `/api/web/clients/role` | Changes a paired device's role between `admin` and `guest`. |
| `POST` | `/api/web/clients/rename` | Updates a paired device's display name. |
| `POST` | `/api/web/security/guest-policy` | Updates Guest access policy settings stored in `settings.json`. |
| `GET`, `POST` | `/api/web/network/check` | Runs network/firewall diagnostics and returns adapter/listener health. |
| `GET` | `/api/web/config/export` | Exports server configuration JSON (`lazyass_server_config_v1`); secrets included only with `?include_secrets=1`. |
| `POST` | `/api/web/config/import` | Restores exported server configuration JSON (rejects non-6-character alphanumeric `admin_pin`). |
| `GET` | `/api/web/logs` | Returns redacted recent lines from `lazy_assistant_server.log` for the in-dashboard log viewer. |
| `POST` | `/api/web/logs/open-folder` | Opens the server log directory in the host OS file manager. |
| `POST` | `/api/web/vlc/skip` | Marks `vlc_skipped = true` in `settings.json` to dismiss missing-VLC banner. |
| `POST` | `/api/web/vlc/config` | Saves custom `vlc_port` and `vlc_password` (`{"port": 8080, "password": "..."}`). |
| `POST` | `/api/web/vlc/autoconfig` | Writes `extraintf=http`, `http-password` (random 12-hex), `http-port`, `one-instance=1`, and `one-instance-when-started-from-file=1` into VLC's `vlcrc` (`[core]` when sectioned); persists credentials to `settings.json`. |
| `POST` | `/api/web/vlc/folders/add` | Validates an existing directory (`{"path": "..."}`), canonicalizes via `os.path.realpath`, deduplicates, and adds to `vlc_media_folders`. |
| `POST` | `/api/web/vlc/folders/pick` | Opens native OS folder picker dialog (Windows PowerShell `FolderBrowserDialog` + `--pick-folder` Tk fallback; macOS `osascript`; Linux `zenity`/`kdialog`/`tkinter`) guarded by `_FOLDER_PICK_LOCK`. Auto-adds selected folder (`501` if headless/unavailable, `400` if dialog already open). |
| `POST` | `/api/web/vlc/folders/remove` | Removes a folder from `vlc_media_folders` (`{"path": "..."}`). |
| `POST` | `/api/web/vlc/focus-http` | Raises and focuses the VLC window owning the configured HTTP control port. |
| `POST` | `/api/web/vlc/close-extra` | Closes duplicate VLC windows while keeping the active HTTP-controlled window open. |
| `POST` | `/api/web/vlc/end-action/cancel` | Cancels active VLC finish timer/countdown from the PC dashboard (`source_device_id="web_dashboard"`). |
| `POST` | `/api/web/power/cancel` | Cancels active scheduled PC Shutdown/Restart timer from the PC dashboard (`source_device_id="web_dashboard"`). |
| `POST` | `/api/web/dismiss-ip-alert` | Clears `runtime_state.ip_changed` alert flag. |
| `POST` | `/api/web/autostart` | Enables or disables OS login autostart (`{"enabled": bool}`). |
| `POST` | `/api/web/updates/check` | Triggers an immediate signed `latest.json` update manifest check (`verify_signed_manifest`) and returns updated `updates` status. |
| `POST` | `/api/web/updates/config` | Updates and persists update `channel` (`stable`\|`beta`), `policy` (`notify`\|`manual`), optional custom `manifest_url`, and Ed25519 `public_key` in `settings.json`. |
| `POST` | `/api/web/updates/install` | Launches verified downloaded server update artifact installation (`https:` URL + SHA-256 + Ed25519 validated). |
| `POST` | `/api/web/shutdown` | Marks shutdown state, notifies SSE subscribers, and exits process cleanly after response flush. |

---

## 5. Standard Error Responses

| Status Code | Meaning | Typical JSON Shape |
|---|---|---|
| `400 Bad Request` | Validation failure (`ValueError`), malformed inputs, disallowed VLC command/hotkey, invalid VLC end-action params, dialog already open | `{"error": "..."}` |
| `401 Unauthorized` | Missing/invalid Bearer token, invalid 6-character Admin code, or revoked device | `{"error": "...", "revoked": true}` *(when revoked)* |
| `403 Forbidden` | Guest calling `@require_admin` route (including `GET /clients`), missing/expired/replayed HMAC nonce/timestamp (`>120s`), HMAC mismatch, non-localhost IP/`Host`/Origin or invalid CSRF on `/` or `/api/web/*`, or path traversal outside allowlisted media folders | `{"error": "Forbidden: ..."}` |
| `404 Not Found` | Unknown device ID on revoke, VLC binary not installed on `/vlc/launch`, or missing file on `/vlc/open` | `{"error": "..."}` |
| `426 Upgrade Required` | Remote cleartext HTTP request received while companion TLS serving is active | `{"error": "TLS required for remote API access. Reconnect using HTTPS."}` |
| `429 Too Many Requests` | Too many failed `/pair` attempts from an IP (5 failures in 5 minutes triggers 300s lockout) | `{"error": "...", "retry_after": 300}` *(+ `Retry-After` header)* |
| `500 Internal Server Error` | Unhandled server exception | `{"error": "..."}` |
| `501 Not Implemented` | Native folder picker unavailable in headless environment (`/api/web/vlc/folders/pick`) | `{"error": "...", "picker_unavailable": true}` |
| `502 Bad Gateway` | Upstream VLC HTTP port (`127.0.0.1:8080`) unreachable or connection dropped | `{"error": "Cannot reach VLC at 127.0.0.1:8080 (...)"}` |
