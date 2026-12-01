# Encrypted UDP auto-reconnect helpers (Option B time-bucketed rotating lookup_id + AES-256-GCM).
import hashlib
import hmac
import json
import os
import secrets
import threading
import time
from collections import deque

try:
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM as _CryptoAESGCM
except ImportError:  # pragma: no cover - fallback used when cryptography is absent
    _CryptoAESGCM = None


# Pure-Python FIPS 197 AES-256 + NIST SP 800-38D GCM fallback (used only if cryptography is absent)
_SBOX = (
    0x63, 0x7C, 0x77, 0x7B, 0xF2, 0x6B, 0x6F, 0xC5, 0x30, 0x01, 0x67, 0x2B, 0xFE, 0xD7, 0xAB, 0x76,
    0xCA, 0x82, 0xC9, 0x7D, 0xFA, 0x59, 0x47, 0xF0, 0xAD, 0xD4, 0xA2, 0xAF, 0x9C, 0xA4, 0x72, 0xC0,
    0xB7, 0xFD, 0x93, 0x26, 0x36, 0x3F, 0xF7, 0xCC, 0x34, 0xA5, 0xE5, 0xF1, 0x71, 0xD8, 0x31, 0x15,
    0x04, 0xC7, 0x23, 0xC3, 0x18, 0x96, 0x05, 0x9A, 0x07, 0x12, 0x80, 0xE2, 0xEB, 0x27, 0xB2, 0x75,
    0x09, 0x83, 0x2C, 0x1A, 0x1B, 0x6E, 0x5A, 0xA0, 0x52, 0x3B, 0xD6, 0xB3, 0x29, 0xE3, 0x2F, 0x84,
    0x53, 0xD1, 0x00, 0xED, 0x20, 0xFC, 0xB1, 0x5B, 0x6A, 0xCB, 0xBE, 0x39, 0x4A, 0x4C, 0x58, 0xCF,
    0xD0, 0xEF, 0xAA, 0xFB, 0x43, 0x4D, 0x33, 0x85, 0x45, 0xF9, 0x02, 0x7F, 0x50, 0x3C, 0x9F, 0xA8,
    0x51, 0xA3, 0x40, 0x8F, 0x92, 0x9D, 0x38, 0xF5, 0xBC, 0xB6, 0xDA, 0x21, 0x10, 0xFF, 0xF3, 0xD2,
    0xCD, 0x0C, 0x13, 0xEC, 0x5F, 0x97, 0x44, 0x17, 0xC4, 0xA7, 0x7E, 0x3D, 0x64, 0x5D, 0x19, 0x73,
    0x60, 0x81, 0x4F, 0xDC, 0x22, 0x2A, 0x90, 0x88, 0x46, 0xEE, 0xB8, 0x14, 0xDE, 0x5E, 0x0B, 0xDB,
    0xE0, 0x32, 0x3A, 0x0A, 0x49, 0x06, 0x24, 0x5C, 0xC2, 0xD3, 0xAC, 0x62, 0x91, 0x95, 0xE4, 0x79,
    0xE7, 0xC8, 0x37, 0x6D, 0x8D, 0xD5, 0x4E, 0xA9, 0x6C, 0x56, 0xF4, 0xEA, 0x65, 0x7A, 0xAE, 0x08,
    0xBA, 0x78, 0x25, 0x2E, 0x1C, 0xA6, 0xB4, 0xC6, 0xE8, 0xDD, 0x74, 0x1F, 0x4B, 0xBD, 0x8B, 0x8A,
    0x70, 0x3E, 0xB5, 0x66, 0x48, 0x03, 0xF6, 0x0E, 0x61, 0x35, 0x57, 0xB9, 0x86, 0xC1, 0x1D, 0x9E,
    0xE1, 0xF8, 0x98, 0x11, 0x69, 0xD9, 0x8E, 0x94, 0x9B, 0x1E, 0x87, 0xE9, 0xCE, 0x55, 0x28, 0xDF,
    0x8C, 0xA1, 0x89, 0x0D, 0xBF, 0xE6, 0x42, 0x68, 0x41, 0x99, 0x2D, 0x0F, 0xB0, 0x54, 0xBB, 0x16,
)
_RCON = (0x01, 0x02, 0x04, 0x08, 0x10, 0x20, 0x40, 0x80, 0x1B, 0x36)


def _xtime(a):
    return ((a << 1) ^ 0x1B) & 0xFF if (a & 0x80) else (a << 1)


def _aes256_expand_key(key_bytes):
    if len(key_bytes) != 32:
        raise ValueError("AES-256 requires a 32-byte key")
    w = [int.from_bytes(key_bytes[4 * i : 4 * (i + 1)], "big") for i in range(8)]
    for i in range(8, 60):
        temp = w[i - 1]
        if i % 8 == 0:
            temp = (
                (_SBOX[(temp >> 16) & 0xFF] << 24)
                | (_SBOX[(temp >> 8) & 0xFF] << 16)
                | (_SBOX[temp & 0xFF] << 8)
                | _SBOX[(temp >> 24) & 0xFF]
            ) ^ (_RCON[(i // 8) - 1] << 24)
        elif i % 8 == 4:
            temp = (
                (_SBOX[(temp >> 24) & 0xFF] << 24)
                | (_SBOX[(temp >> 16) & 0xFF] << 16)
                | (_SBOX[(temp >> 8) & 0xFF] << 8)
                | _SBOX[temp & 0xFF]
            )
        w.append(w[i - 8] ^ temp)
    return [
        b"".join(w[r * 4 + c].to_bytes(4, "big") for c in range(4))
        for r in range(15)
    ]


def _aes256_encrypt_block(round_keys, block):
    s = [b ^ rk for b, rk in zip(block, round_keys[0])]
    for r in range(1, 15):
        s = [_SBOX[b] for b in s]
        # ShiftRows (column-major 4x4 state)
        s = [
            s[0], s[5], s[10], s[15],
            s[4], s[9], s[14], s[3],
            s[8], s[13], s[2], s[7],
            s[12], s[1], s[6], s[11],
        ]
        if r < 14:
            for c in range(0, 16, 4):
                a0, a1, a2, a3 = s[c], s[c + 1], s[c + 2], s[c + 3]
                t = a0 ^ a1 ^ a2 ^ a3
                s[c] = a0 ^ t ^ _xtime(a0 ^ a1)
                s[c + 1] = a1 ^ t ^ _xtime(a1 ^ a2)
                s[c + 2] = a2 ^ t ^ _xtime(a2 ^ a3)
                s[c + 3] = a3 ^ t ^ _xtime(a3 ^ a0)
        rk = round_keys[r]
        s = [s[i] ^ rk[i] for i in range(16)]
    return bytes(s)


def _gf_mul_128(x, y):
    z = 0
    v = y
    for i in range(127, -1, -1):
        if (x >> i) & 1:
            z ^= v
        lsb = v & 1
        v >>= 1
        if lsb:
            v ^= 0xE1000000000000000000000000000000
    return z


def _ghash(h_int, aad, ct):
    y = 0
    for data in (aad, ct):
        for off in range(0, len(data), 16):
            chunk = data[off : off + 16]
            if len(chunk) < 16:
                chunk = chunk + b"\x00" * (16 - len(chunk))
            y = _gf_mul_128(y ^ int.from_bytes(chunk, "big"), h_int)
    lengths = ((len(aad) * 8) << 64) | (len(ct) * 8)
    return _gf_mul_128(y ^ lengths, h_int).to_bytes(16, "big")


def _gctr(round_keys, icb, data):
    if not data:
        return b""
    out = bytearray()
    prefix = icb[:12]
    counter = int.from_bytes(icb[12:16], "big")
    for off in range(0, len(data), 16):
        cb = prefix + counter.to_bytes(4, "big")
        keystream = _aes256_encrypt_block(round_keys, cb)
        block = data[off : off + 16]
        out.extend(b ^ k for b, k in zip(block, keystream))
        counter = (counter + 1) & 0xFFFFFFFF
    return bytes(out)


class _PureAes256Gcm:
    def __init__(self, key_bytes):
        self._rk = _aes256_expand_key(key_bytes)
        self._h_int = int.from_bytes(_aes256_encrypt_block(self._rk, b"\x00" * 16), "big")

    def encrypt(self, nonce, plaintext, aad):
        if len(nonce) != 12:
            raise ValueError("Nonce must be 12 bytes")
        j0 = nonce + b"\x00\x00\x00\x01"
        icb = nonce + b"\x00\x00\x00\x02"
        ct = _gctr(self._rk, icb, plaintext)
        s = _ghash(self._h_int, aad or b"", ct)
        tag = _gctr(self._rk, j0, s)
        return ct + tag

    def decrypt(self, nonce, ct_and_tag, aad):
        if len(nonce) != 12 or len(ct_and_tag) < 16:
            raise ValueError("Invalid GCM input")
        ct = ct_and_tag[:-16]
        tag = ct_and_tag[-16:]
        j0 = nonce + b"\x00\x00\x00\x01"
        icb = nonce + b"\x00\x00\x00\x02"
        s = _ghash(self._h_int, aad or b"", ct)
        expected_tag = _gctr(self._rk, j0, s)
        if not hmac.compare_digest(expected_tag, tag):
            raise ValueError("GCM authentication tag mismatch")
        return _gctr(self._rk, icb, ct)


AESGCM = _CryptoAESGCM if _CryptoAESGCM is not None else _PureAes256Gcm

BUCKET_SECONDS = 300
PROBE_REPLAY_WINDOW_SECONDS = 300.0
LOOKUP_ID_LEN = 8
NONCE_LEN = 12
GCM_TAG_LEN = 16
MIN_PROBE_BYTES = LOOKUP_ID_LEN + NONCE_LEN + GCM_TAG_LEN + 2
MAX_PROBE_BYTES = 512

PROBE_AAD_PREFIX = b"lazyass-udp-v1-probe:"
REPLY_AAD_PREFIX = b"lazyass-udp-v1-reply:"


def is_discovery_crypto_available():
    return AESGCM is not None


def generate_discovery_key():
    """Generate a fresh 256-bit (64 lowercase hex chars) per-device UDP discovery key."""
    return secrets.token_hex(32)


def decode_discovery_key(key_hex):
    """Decode a 64-char hex discovery key into 32 raw bytes, or return None if invalid."""
    if not isinstance(key_hex, str):
        return None
    cleaned = key_hex.strip().lower()
    if len(cleaned) != 64:
        return None
    try:
        raw = bytes.fromhex(cleaned)
    except ValueError:
        return None
    return raw if len(raw) == 32 else None


def time_bucket(epoch_seconds=None):
    ts = time.time() if epoch_seconds is None else float(epoch_seconds)
    return int(ts // BUCKET_SECONDS)


def compute_lookup_id(key_bytes, bucket):
    msg = f"lazyass-lookup-v1:{int(bucket)}".encode("utf-8")
    return hmac.new(key_bytes, msg, hashlib.sha256).digest()[:LOOKUP_ID_LEN]


def encrypt_probe(key_bytes, ts_ms=None, nonce=None):
    """Create a client UDP discovery probe: [8B lookup_id][12B nonce][AES-256-GCM ciphertext+tag]."""
    if AESGCM is None:
        raise RuntimeError("cryptography AESGCM is unavailable")
    now_ms = int(time.time() * 1000) if ts_ms is None else int(ts_ms)
    bucket = int((now_ms // 1000) // BUCKET_SECONDS)
    lookup_id = compute_lookup_id(key_bytes, bucket)
    probe_nonce = os.urandom(NONCE_LEN) if nonce is None else bytes(nonce)
    if len(probe_nonce) != NONCE_LEN:
        raise ValueError("probe nonce must be 12 bytes")
    plaintext = json.dumps({"op": "probe", "ts": now_ms}, separators=(",", ":")).encode("utf-8")
    ct_tag = AESGCM(key_bytes).encrypt(probe_nonce, plaintext, PROBE_AAD_PREFIX + lookup_id)
    return lookup_id + probe_nonce + ct_tag


def encrypt_reply(
    key_bytes,
    lookup_id,
    probe_nonce,
    server_id,
    port,
    use_https,
    subnet_prefix=24,
    reply_nonce=None,
    ts_ms=None,
):
    """Create a unicast encrypted server reply: [12B reply_nonce][AES-256-GCM ciphertext+tag]."""
    if AESGCM is None:
        raise RuntimeError("cryptography AESGCM is unavailable")
    rnonce = os.urandom(NONCE_LEN) if reply_nonce is None else bytes(reply_nonce)
    if len(rnonce) != NONCE_LEN:
        raise ValueError("reply nonce must be 12 bytes")
    now_ms = int(time.time() * 1000) if ts_ms is None else int(ts_ms)
    payload = {
        "op": "pong",
        "server_id": str(server_id or ""),
        "port": int(port),
        "https": bool(use_https),
        "subnet_prefix": max(1, min(32, int(subnet_prefix))),
        "probe_nonce": bytes(probe_nonce).hex(),
        "ts": now_ms,
    }
    plaintext = json.dumps(payload, separators=(",", ":")).encode("utf-8")
    ct_tag = AESGCM(key_bytes).encrypt(rnonce, plaintext, REPLY_AAD_PREFIX + bytes(lookup_id))
    return rnonce + ct_tag


def decrypt_reply(packet, key_bytes, lookup_id, expected_probe_nonce):
    """Decrypt and verify a unicast server discovery reply (used by tests/clients)."""
    if AESGCM is None or not isinstance(packet, (bytes, bytearray)):
        return None
    raw = bytes(packet)
    if len(raw) < NONCE_LEN + GCM_TAG_LEN + 2:
        return None
    rnonce = raw[:NONCE_LEN]
    ct_tag = raw[NONCE_LEN:]
    try:
        pt = AESGCM(key_bytes).decrypt(rnonce, ct_tag, REPLY_AAD_PREFIX + bytes(lookup_id))
        obj = json.loads(pt.decode("utf-8"))
    except Exception:
        return None
    if not isinstance(obj, dict) or obj.get("op") != "pong":
        return None
    echo_hex = str(obj.get("probe_nonce", "")).strip().lower()
    if not echo_hex or not hmac.compare_digest(echo_hex, bytes(expected_probe_nonce).hex()):
        return None
    return obj


class DiscoveryReplayCache:
    """Bounded TTL cache rejecting duplicate (device_id, probe_nonce) probes within replay window."""

    def __init__(self, ttl_seconds=PROBE_REPLAY_WINDOW_SECONDS + 30.0, max_entries=4096):
        self.ttl_seconds = float(ttl_seconds)
        self.max_entries = int(max_entries)
        self._lock = threading.Lock()
        self._seen = {}

    def check_and_record(self, device_id, nonce_bytes, now=None):
        ts = time.time() if now is None else float(now)
        key = (str(device_id), bytes(nonce_bytes))
        cutoff = ts - self.ttl_seconds
        with self._lock:
            if len(self._seen) >= self.max_entries:
                expired = [k for k, seen_at in self._seen.items() if seen_at < cutoff]
                for ek in expired:
                    self._seen.pop(ek, None)
                if len(self._seen) >= self.max_entries:
                    oldest_key = min(self._seen, key=self._seen.get)
                    self._seen.pop(oldest_key, None)
            prev = self._seen.get(key)
            if prev is not None and prev >= cutoff:
                return False
            self._seen[key] = ts
            return True


class DiscoveryRateLimiter:
    """Bounded per-IP and global sliding-window rate limiter for UDP discovery port 5001."""

    def __init__(self, per_ip_limit=5, global_limit=60, window_seconds=1.0, max_ips=1024):
        self.per_ip_limit = int(per_ip_limit)
        self.global_limit = int(global_limit)
        self.window_seconds = float(window_seconds)
        self.max_ips = int(max_ips)
        self._lock = threading.Lock()
        self._global_hits = deque()
        self._ip_hits = {}

    def allow(self, source_ip, now=None):
        ts = time.time() if now is None else float(now)
        cutoff = ts - self.window_seconds
        ip_str = str(source_ip or "")
        with self._lock:
            while self._global_hits and self._global_hits[0] < cutoff:
                self._global_hits.popleft()
            if len(self._global_hits) >= self.global_limit:
                return False

            hits = self._ip_hits.get(ip_str)
            if hits is None:
                if len(self._ip_hits) >= self.max_ips:
                    stale_ips = [
                        k for k, q in self._ip_hits.items()
                        if not q or q[-1] < cutoff
                    ]
                    for sk in stale_ips:
                        self._ip_hits.pop(sk, None)
                    if len(self._ip_hits) >= self.max_ips:
                        self._ip_hits.pop(next(iter(self._ip_hits)))
                hits = deque()
                self._ip_hits[ip_str] = hits
            else:
                while hits and hits[0] < cutoff:
                    hits.popleft()

            if len(hits) >= self.per_ip_limit:
                return False

            hits.append(ts)
            self._global_hits.append(ts)
            return True


class DiscoveryLookupCache:
    """Caches O(1) lookup_id -> (device_id, key_bytes) across [bucket - 1, bucket, bucket + 1]."""

    def __init__(self):
        self._lock = threading.Lock()
        self._cached_bucket = None
        self._cached_revision = None
        self._index = {}

    def get_index(self, clients_snapshot, clients_revision, now=None):
        bucket = time_bucket(now)
        with self._lock:
            if self._cached_bucket == bucket and self._cached_revision == clients_revision:
                return self._index

            devices = (clients_snapshot or {}).get("devices", {})
            revoked = (clients_snapshot or {}).get("revoked_devices", {})
            new_index = {}
            for dev_id, dinfo in devices.items():
                if not dev_id or dev_id in revoked or not isinstance(dinfo, dict):
                    continue
                key_bytes = decode_discovery_key(dinfo.get("discovery_key", ""))
                if key_bytes is None:
                    continue
                for b in (bucket - 1, bucket, bucket + 1):
                    lid = compute_lookup_id(key_bytes, b)
                    new_index[lid] = (dev_id, key_bytes)

            self._index = new_index
            self._cached_bucket = bucket
            self._cached_revision = clients_revision
            return self._index


def decrypt_and_verify_probe(packet, lookup_index, replay_cache=None, now=None):
    """
    Validate an incoming encrypted UDP probe in O(1) via lookup_id.
    Returns (device_id, key_bytes, lookup_id, probe_nonce) on success, else None.
    """
    if AESGCM is None or not isinstance(packet, (bytes, bytearray)):
        return None
    raw = bytes(packet)
    if len(raw) < MIN_PROBE_BYTES or len(raw) > MAX_PROBE_BYTES:
        return None

    lookup_id = raw[:LOOKUP_ID_LEN]
    probe_nonce = raw[LOOKUP_ID_LEN : LOOKUP_ID_LEN + NONCE_LEN]
    ct_tag = raw[LOOKUP_ID_LEN + NONCE_LEN :]

    entry = lookup_index.get(lookup_id)
    if entry is None:
        return None

    device_id, key_bytes = entry
    try:
        plaintext = AESGCM(key_bytes).decrypt(
            probe_nonce, ct_tag, PROBE_AAD_PREFIX + lookup_id
        )
        obj = json.loads(plaintext.decode("utf-8"))
    except Exception:
        return None

    if not isinstance(obj, dict) or obj.get("op") != "probe":
        return None
    try:
        ts_ms = int(obj.get("ts"))
    except (TypeError, ValueError):
        return None

    now_sec = time.time() if now is None else float(now)
    now_ms = int(now_sec * 1000)
    if abs(now_ms - ts_ms) > int(PROBE_REPLAY_WINDOW_SECONDS * 1000):
        return None

    if replay_cache is not None and not replay_cache.check_and_record(device_id, probe_nonce, now=now_sec):
        return None

    return device_id, key_bytes, lookup_id, probe_nonce
