# Security Summary

**Reviewed Files**: 32
**Issues Resolved**: 10

### Issues Resolved
| Area | File | Line | What Was Happening | Impact | Status | How It Was Fixed |
|---|---|---|---|---|---|---|
| Guest Auto-Pairing & Token Exposure | `server/routes_mobile.py` | 326 | `/pair` accepted unauthenticated guest logins with default PINs or no QR signature, and QR payloads embedded the reusable master token. | High | Fixed | Removed unauthenticated guest auto-pair fallback in `/pair` (`401` without valid PIN or signed QR) and stripped reusable `token` fields from server and Android QR payloads (`server/routes_web.py:155`, `QrCodeUtil.kt:136`). |
| Weak QR Signing Key & Non-Expiring QR | `server/auth.py` | 283 | QR invite signatures could fall back to the 4-digit Admin PIN as an HMAC key and never expired. | High | Fixed | Removed the Admin PIN fallback from `verify_qr_signature` and `QrConnectionPayload.fromProfile` (`QrCodeUtil.kt:116`), and enforced a 10-minute `QR_MAX_AGE_SECONDS` expiry window (`server/auth.py:270`). |
| Remote Cleartext Transport & Missing Cert Pinning | `server/auth.py` | 194 | Non-localhost API calls were accepted over plain HTTP even when TLS was active, Android allowed cleartext HTTP traffic and artwork fetches, and QR pairing lacked certificate fingerprint binding. | High | Fixed | Added `check_remote_tls_requirement` (`426` on remote cleartext when TLS is active), set `android:usesCleartextTraffic="false"` (`AndroidManifest.xml:27`), restricted external artwork URLs to `https://` (`VlcArtworkRepository.kt:126`), and bound `v=2` QR signatures and pre-pairing pins to the server's `cert_fp` (`DevicePairingCoordinator.kt:144`). |
| Missing Nonce Replay Protection & Optional Signing | `server/auth.py` | 611 | Authenticated requests did not require per-request nonces or HMAC signatures consistently, and query parameter order was not canonicalized before signing. | High | Fixed | Required `X-LazyAssistant-Signature`, `X-LazyAssistant-Timestamp`, and `X-LazyAssistant-Nonce` on all authenticated mobile requests backed by a bounded `RequestNonceCache` (`server/auth.py:92`), plus matching RFC 3986 sorted query canonicalization across Python (`server/auth.py:210`) and Android (`CryptoUtil.kt:123`, `CompanionHttpHelper.kt:65`). |
| Unlimited Pairing PIN Brute-Force | `server/auth.py` | 39 | `/pair` allowed unlimited consecutive guesses against the 4-digit Admin PIN. | High | Fixed | Added per-IP `PairRateLimiter` blocking further attempts with HTTP `429` and `Retry-After` after 5 failed pairing attempts within 5 minutes (`server/routes_mobile.py:275`). |
| VLC HTTP Target Override & CLI Password Leak | `server/vlc_state.py` | 22 | Mobile clients could override the target VLC port and password via HTTP headers or query parameters, and launching VLC passed `--http-password=` in process command-line arguments. | High | Fixed | Removed client request override handling from `_resolve_vlc_target` and stripped forwarded query parameters on `/vlc/*` proxy routes, while configuring VLC HTTP credentials directly in `vlcrc` via `autoconfig_vlc_lua_http` instead of CLI arguments (`server/vlc_desktop.py:513`). |
| Localhost Dashboard DNS Rebinding | `server/auth.py` | 451 | The localhost-only web dashboard checked `request.remote_addr` without validating the HTTP `Host` header. | Medium | Fixed | Added `is_localhost_host_header` (`server/auth.py:157`) inside `guard_web_dashboard` to reject non-loopback `Host` headers with `403`. |
| Server Credential & Secret Exposure on Disk/Logs | `server/config_store.py` | 183 | `settings.json` lacked restrictive POSIX permissions, and startup/web logs or responses printed the raw Admin PIN and generated VLC HTTP password. | Medium | Fixed | Enforced `0o600` POSIX permissions via `private_perms=True` when saving or migrating settings (`server/config_store.py:66`, `server/config.py:309`) and redacted Admin PINs and VLC passwords from server logs and status messages (`lazy_assistant_server.py:267`, `server/routes_web.py:264`). |
| Cleartext Credential Storage & Backups on Android | `app/src/main/java/satti/ibraheem/util/LocalSecretBox.kt` | 20 | Auth tokens, VLC passwords, discovery keys, and exported JSON backups were stored in plaintext. | Medium | Fixed | Added `LocalSecretBox` (AndroidKeyStore AES-256-GCM) to encrypt credentials stored in Room (`PcProfileEntity.kt:77`) and DataStore (`LazyAssPreferencesRepository.kt:247`), and updated `ProfileBackupUtil.kt:67` and `ProfileExportImportDialog.kt:111` to export either PBKDF2-encrypted v2 backups or secret-redacted JSON. |
| Lock-Screen Quick Tile Power Execution | `app/src/main/java/satti/ibraheem/service/LazyAssTileService.kt` | 38 | Quick Settings tiles defaulted to allowing remote PC power and mute actions while the phone was locked. | Medium | Fixed | Changed the default unlock gate (`quickTilesRequireUnlock` / `cachedRequireUnlock`) to `true` across `UserSettings` (`LazyAssPreferencesRepository.kt:70`), DataStore fallback, `BasePcTileService` (`LazyAssTileService.kt:102`), and UI state (`LazyAssUiState.kt:85`). |

### Safeguards Verified
| Area | File | How It's Protected |
|---|---|---|
| UDP Auto-Reconnect Discovery | `server/discovery_crypto.py` | Probes and replies use AES-256-GCM authenticated encryption with per-device 256-bit keys, AAD binding, timestamp checks, and nonce replay filtering. |
| Media Folder & Archive Access | `server/vlc.py` | Browsing media restricts targets to administrator-configured root folders using canonical `os.path.realpath` containment checks (`browse_allowed_media`), blocking directory traversal. |
| Web Dashboard State Mutations | `server/auth.py` | Requires loopback IP, loopback `Host` header, matching localhost `Origin`/`Referer`, and constant-time comparison against `runtime_state.dashboard_csrf_token` (`X-CSRF-Token`). |
| Android TLS Trust-On-First-Use (TOFU) | `app/src/main/java/satti/ibraheem/network/TofuCertStore.kt` | Pins server X.509 SHA-256 certificate fingerprints per host and server ID, failing closed via `SSLPeerUnverifiedException` if an unverified certificate changes. |
| Role-Based Power & Admin Controls | `server/auth.py` | Enforces `@require_admin` on power, update, client revocation, and VLC settings routes so paired guest devices remain restricted to approved controls. |

---

## PoC Verification

### 1. Guest Auto-Pairing Bypass & Master Token Exposure in QR
#### Summary
| Field | Value |
|---|---|
| Issue Type | Broken Pairing Access Control & Reusable Credential Leakage |
| Impact | High |
| Affected File | `server/routes_mobile.py:326` & `app/src/main/java/satti/ibraheem/util/QrCodeUtil.kt:136` |
| Test Scenario | `POST /pair` with `{"pin": "", "role": "guest", "device_id": "rogue-1"}` and inspecting `/api/web/state` `admin_qr` + `QrConnectionPayload.fromProfile(...)`. |

#### How It Was Fixed
Removed unauthenticated guest fallback paths from `/pair` so pairing succeeds only with the verified 4-digit Admin PIN or an HMAC-signed, time-limited QR code, and removed the master `token` from generated QR payloads so devices receive unique, revocable device tokens upon pairing.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Unauthenticated `POST /pair` arrives at `server/routes_mobile.py:268` with empty PIN and no QR signature. | Request enters handler |
| 2 | `verify_qr_signature` returns `False`, and PIN check fails at `server/routes_mobile.py:327`. | Rejected at line 345 with HTTP `401` |
| 3 | Valid `admin_qr` from `server/routes_web.py:155` or `QrCodeUtil.kt:106` omits `token` and pairs via `sig` to mint a per-device token (`secrets.token_hex(16)`). | **Handled Safely** |

#### Conclusion
**Fix Verified** - Arbitrary LAN clients can no longer self-pair without authorization, and scanning a QR code no longer shares a single non-revocable master token.

---

### 2. Weak 4-Digit PIN Used as QR Signing Key & Non-Expiring QR Invites
#### Summary
| Field | Value |
|---|---|
| Issue Type | Weak Cryptographic Key Derivation & Replayable Invite Payload |
| Impact | High |
| Affected File | `server/auth.py:283` & `app/src/main/java/satti/ibraheem/util/QrCodeUtil.kt:116` |
| Test Scenario | Submitting an Admin QR HMAC computed using the 4-digit `admin_pin` (`4242`), or submitting a valid QR signature whose `ts` is 700 seconds old. |

#### How It Was Fixed
Restricted QR HMAC signing and verification strictly to high-entropy server/admin tokens (eliminating all 4-digit PIN key fallbacks on both server and Android) and added a 600-second maximum QR lifetime (`QR_MAX_AGE_SECONDS`).

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Signed `/pair` payload reaches `verify_qr_signature` in `server/auth.py:283`. | Enters QR signature check |
| 2 | `_is_qr_timestamp_valid(ts)` checks age against `QR_MAX_AGE_SECONDS` (`server/auth.py:270`). | 700s-old timestamp rejected immediately |
| 3 | `candidate_secrets` only loads `runtime_state.auth_token` and stored admin device tokens (`server/auth.py:291`). | PIN-signed HMAC fails verification |

#### Conclusion
**Fix Verified** - Captured QR payloads expire after 10 minutes and attackers cannot offline-crack QR signatures against 10,000 possible 4-digit PINs.

---

### 3. Remote Cleartext HTTP & Missing Certificate Pinning in QR Pairing
#### Summary
| Field | Value |
|---|---|
| Issue Type | Insecure Transport & Certificate Pinning Gap |
| Impact | High |
| Affected File | `server/auth.py:194`, `app/src/main/AndroidManifest.xml:27`, & `DevicePairingCoordinator.kt:144` |
| Test Scenario | Sending remote `GET /health` or `GET /status` over HTTP when TLS is active, launching an unencrypted fallback artwork URL `http://insecure.local/poster.jpg`, or scanning a `v=2` QR with mismatched `cert_fp`. |

#### How It Was Fixed
Added `check_remote_tls_requirement` to reject non-localhost cleartext requests with HTTP `426`, disabled Android cleartext traffic globally (`android:usesCleartextTraffic="false"`), enforced `https://` for external fallback artwork fetches, and bound `v=2` QR signatures and pre-pairing TOFU pins to the server's SHA-256 certificate fingerprint (`cert_fp`).

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Remote HTTP request hits `/health` (`routes_mobile.py:79`), `/pair` (`routes_mobile.py:270`), or `authenticate_request` (`auth.py:494`). | Reaches `check_remote_tls_requirement` |
| 2 | `runtime_state.is_tls_serving()` is true, `is_localhost_ip` is false, and `_is_request_tls()` is false (`server/auth.py:197-207`). | Rejected with HTTP `426 Upgrade Required` |
| 3 | On Android, `DevicePairingCoordinator.kt:144` pre-pins `cert_fp`, and `VlcArtworkRepository.kt:126` drops non-HTTPS URLs before dialing. | **Handled Safely** |

#### Conclusion
**Fix Verified** - Remote companion API traffic and external artwork fetches require encrypted TLS, and QR-paired connections verify the server's exact certificate fingerprint prior to first request.

---

### 4. Missing Request Nonce Replay Protection, Optional HMAC, & Unsigned Query Order
#### Summary
| Field | Value |
|---|---|
| Issue Type | Request Replay & Signature Coverage Bypass |
| Impact | High |
| Affected File | `server/auth.py:611` & `app/src/main/java/satti/ibraheem/util/CryptoUtil.kt:123` |
| Test Scenario | Sending an authenticated request missing `X-LazyAssistant-Nonce` / `X-LazyAssistant-Signature`, replaying the same signed request nonce, or altering a query parameter from the signed path. |

#### How It Was Fixed
Made `X-LazyAssistant-Signature`, `X-LazyAssistant-Timestamp`, and a 128-bit `X-LazyAssistant-Nonce` mandatory for all authenticated mobile routes, tracked nonces in `RequestNonceCache` for the 120-second replay window, and sorted/RFC 3986 percent-encoded query parameters identically on client and server before computing HMAC-SHA256.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Request with Bearer token arrives at `authenticate_request` (`server/auth.py:611`). | Headers checked for signature, timestamp, nonce |
| 2 | Missing headers return `403` at line 620; sorted `canonical_request_path(request)` verifies HMAC at lines 624-629. | Tampered query fails HMAC check (`403`) |
| 3 | `request_nonce_cache.check_and_mark(effective_key, nonce)` checks prior use at line 630. | Duplicate nonce returns `403` replay error |

#### Conclusion
**Fix Verified** - Captured signed API calls cannot be replayed or stripped of signatures, and query parameter tampering invalidates the request HMAC.

---

### 5. Missing Pairing PIN Brute-Force Rate Limiting
#### Summary
| Field | Value |
|---|---|
| Issue Type | Missing Brute-Force Rate Limiting |
| Impact | High |
| Affected File | `server/auth.py:39` & `server/routes_mobile.py:275` |
| Test Scenario | Sending 5 consecutive incorrect `POST /pair` PIN attempts from `192.168.1.222` followed by a 6th request with the real Admin PIN `4242`. |

#### How It Was Fixed
Added thread-safe `PairRateLimiter` tracking failed pairing attempts per client IP with a 5-failure threshold over a 300-second window and a 300-second cooldown returning HTTP `429` with a `Retry-After` header.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Failed PIN attempts reach `server/routes_mobile.py:344`. | `pair_rate_limiter.record_failure(remote_ip)` records attempt |
| 2 | On the 5th failure, `server/auth.py:77` sets `_locked_until[key] = ts + 300`. | IP enters 5-minute lockout |
| 3 | 6th request hits `pair_rate_limiter.is_blocked(remote_ip)` at `server/routes_mobile.py:275`. | Immediately rejected with HTTP `429` + `Retry-After` |

#### Conclusion
**Fix Verified** - Automated PIN guessing across the 10,000-combination 4-digit PIN space is blocked after 5 failures per IP.

---

### 6. VLC Target SSRF via Client Overrides & Process CLI Password Exposure
#### Summary
| Field | Value |
|---|---|
| Issue Type | Local Proxy Target Manipulation & Process Argument Secret Leakage |
| Impact | High |
| Affected File | `server/vlc_state.py:24` & `server/vlc_desktop.py:513` |
| Test Scenario | Sending `GET /vlc/status?vlc_port=5000&vlc_password=attacker` with headers `X-VLC-Port: 6379` and `X-VLC-Password: ssrf`, and calling `launch_vlc(vlc_port=8080, vlc_pass="super_secret_vlc")`. |

#### How It Was Fixed
Removed client-controlled VLC port and password override logic from `_resolve_vlc_target` and stripped `params=...` forwarding across `/vlc/status`, `/vlc/playlist`, and `/vlc/art` (with `/vlc/command` strictly enforcing command/hotkey allowlists), so the proxy only connects to the server-configured `127.0.0.1` VLC port/password, and updated `launch_vlc` to configure `vlcrc` via `autoconfig_vlc_lua_http` instead of passing `--http-password=` on the VLC command line.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | `/vlc/status` calls `_resolve_vlc_target()` (`server/vlc_state.py:22`) with `params=None`. | Ignores `X-VLC-Port`, `X-VLC-Password`, and query params |
| 2 | `_fetch_vlc_http` strips `vlc_port`/`vlc_password` query keys (`server/vlc_state.py:99`) and dials configured `127.0.0.1` port only. | Attacker cannot redirect local requests |
| 3 | `launch_vlc` (`server/vlc_desktop.py:513-524`) writes credentials to `vlcrc` and spawns VLC without `--http-password`. | **Handled Safely** |

#### Conclusion
**Fix Verified** - Paired mobile clients cannot pivot VLC proxy requests to arbitrary local services, and the VLC HTTP password is never exposed in OS process listings.

---

### 7. Web Management Dashboard DNS Rebinding Vulnerability
#### Summary
| Field | Value |
|---|---|
| Issue Type | Insufficient Host Validation (DNS Rebinding) |
| Impact | Medium |
| Affected File | `server/auth.py:157` & `server/auth.py:451` |
| Test Scenario | Browser script on a malicious domain sending `GET /` or `GET /api/web/state` from `REMOTE_ADDR=127.0.0.1` with `Host: evil.attacker.com:5000`. |

#### How It Was Fixed
Added `is_localhost_host_header` to `guard_web_dashboard` so localhost dashboard and `/api/web/*` requests are rejected with `403` unless the HTTP `Host` header resolves strictly to `localhost`, `127.x.x.x`, or `::1`.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Request for `/` or `/api/web/state` enters `guard_web_dashboard` (`server/auth.py:443`). | Enters dashboard filter |
| 2 | `is_localhost_host_header(request.host)` parses hostname (`server/auth.py:163`) and rejects `evil.attacker.com`. | Fails check at line 451 |
| 3 | Handler immediately returns `403 Forbidden` JSON/HTML error (`server/auth.py:452-474`). | **Handled Safely** |

#### Conclusion
**Fix Verified** - Rebound attacker hostnames targeting `127.0.0.1` are blocked before reaching dashboard HTML or sensitive state endpoints.

---

### 8. Server Credential Exposure in Config File Permissions, Logs, & Responses
#### Summary
| Field | Value |
|---|---|
| Issue Type | Overly Permissive Credential File Mode & Cleartext Secret Logging |
| Impact | Medium |
| Affected File | `server/config_store.py:66`, `lazy_assistant_server.py:267`, & `server/routes_web.py:264` |
| Test Scenario | Calling `config_store.save_settings(...)` on POSIX, invoking `POST /api/web/pin/randomize`, and invoking `POST /api/web/vlc/autoconfig`. |

#### How It Was Fixed
Enforced atomic `0o600` POSIX permissions when writing `settings.json` and during legacy file migrations (`private_perms=True`), and removed raw Admin PIN and VLC HTTP password values from startup logs, PIN randomization logs, VLC autoconfig logs, and status messages.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | `save_settings` calls `_atomic_write_json(..., private_perms=True)` (`server/config_store.py:183`). | Sets temp file mode `0o600` before `os.replace` |
| 2 | Server startup (`lazy_assistant_server.py:267`) and PIN randomization (`routes_web.py:264`) log status without PIN digits. | PIN omitted from logs |
| 3 | `api_web_vlc_autoconfig` logs only port and running state, omitting generated password (`routes_web.py:306-309`). | **Handled Safely** |

#### Conclusion
**Fix Verified** - Other local system users cannot read `settings.json` on POSIX hosts, and server logs no longer leak pairing PINs or VLC credentials.

---

### 9. Cleartext Credential Storage in Android Database, Preferences, & Backups
#### Summary
| Field | Value |
|---|---|
| Issue Type | Unencrypted Local Secrets & Exported Cleartext Credentials |
| Impact | Medium |
| Affected File | `app/src/main/java/satti/ibraheem/util/LocalSecretBox.kt:20` & `ProfileBackupUtil.kt:67` |
| Test Scenario | Persisting a `PcProfile` via `PcProfileEntity.fromDomainEncrypted(...)`, storing `deviceToken` in DataStore, exporting a profile backup, and verifying tampered ciphertext decryption fails closed. |

#### How It Was Fixed
Implemented hardware-backed `AndroidKeyStore` AES-256-GCM encryption (`LocalSecretBox`) for Room profile secrets (`authToken`, `vlcPassword`, `discoveryKey`) and DataStore `deviceToken`, and updated profile backups (`ProfileBackupUtil.exportEncrypted`) to use PBKDF2WithHmacSHA256 (120,000 iterations) + AES-256-GCM or secret-redacted JSON exports (`includeSecrets = false`).

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Coordinators persist profiles using `PcProfileEntity.fromDomainEncrypted` (`PcProfileEntity.kt:77`). | Sensitive fields written with `enc:v1:` GCM envelope |
| 2 | Modifying encrypted bytes and calling `LocalSecretBox.decryptWithKey` fails GCM tag verification (`LocalSecretBox.kt:101`). | Returns `null` / empty string cleanly |
| 3 | `ProfileExportImportDialog` exports either encrypted v2 envelopes (`ProfileBackupUtil.kt:67`) or secret-redacted JSON (`includeSecrets = false`). | **Handled Safely** |

#### Conclusion
**Fix Verified** - Device tokens, VLC passwords, and discovery keys are encrypted at rest and never exported in cleartext JSON backups.

---

### 10. Quick Settings Tiles Allowing Remote PC Control Without Device Unlock
#### Summary
| Field | Value |
|---|---|
| Issue Type | Unsafe Lock-Screen Control Default |
| Impact | Medium |
| Affected File | `app/src/main/java/satti/ibraheem/service/LazyAssTileService.kt:38` & `LazyAssPreferencesRepository.kt:70` |
| Test Scenario | Inspecting fresh-install defaults in `UserSettings` / `LazyAssUiState` and triggering `BasePcTileService.runWithLockProtection` while the phone screen is locked. |

#### How It Was Fixed
Changed the default for `quickTilesRequireUnlock` / `cachedRequireUnlock` to `true` across `UserSettings`, DataStore defaults, `BasePcTileService`, and `LazyAssUiState`, requiring lock-screen authentication via `unlockAndRun` before executing Sleep, Shutdown, Restart, Hibernate, or Mute actions unless explicitly disabled by the user.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Fresh user preferences instantiate `UserSettings()` (`LazyAssPreferencesRepository.kt:70`) and `LazyAssUiState()` (`LazyAssUiState.kt:85`). | `quickTilesRequireUnlock` defaults to `true` |
| 2 | User taps a Quick Settings tile while device `isLocked == true` (`LazyAssTileService.kt:103`). | Toast shown and `unlockAndRun` invoked |
| 3 | Remote PC power/mute network call is held until the Android lock screen is cleared. | **Handled Safely** |

#### Conclusion
**Fix Verified** - Locked phones can no longer be used to sleep, shut down, restart, or mute a paired PC from the notification shade by default.
