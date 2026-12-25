# Rate limiting, replay nonce protection, localhost origin checks, and HMAC signing primitives.
from collections import OrderedDict
import hashlib
import hmac
import threading
import time
import urllib.parse

from flask import request

from server.config import REPLAY_WINDOW_SECONDS


class PairRateLimiter:
    """Thread-safe /pair brute-force rate limiter keyed by remote client IP."""

    def __init__(self, max_failures=5, window_seconds=300.0, lockout_seconds=300.0, max_tracked=1024):
        self.max_failures = int(max_failures)
        self.window_seconds = float(window_seconds)
        self.lockout_seconds = float(lockout_seconds)
        self.max_tracked = int(max_tracked)
        self._lock = threading.Lock()
        self._failures = {}
        self._locked_until = {}

    def _key(self, remote_ip):
        return str(remote_ip or "unknown").strip() or "unknown"

    def is_blocked(self, remote_ip, now=None):
        ts = time.time() if now is None else float(now)
        key = self._key(remote_ip)
        with self._lock:
            until = self._locked_until.get(key, 0.0)
            if until > ts:
                return True, max(1, int(until - ts + 0.999))
            if until and until <= ts:
                self._locked_until.pop(key, None)
        return False, 0

    def record_failure(self, remote_ip, now=None):
        ts = time.time() if now is None else float(now)
        key = self._key(remote_ip)
        cutoff = ts - self.window_seconds
        with self._lock:
            if len(self._failures) >= self.max_tracked and key not in self._failures:
                # Purge expired failure windows and expired lockouts first so active lockouts survive LAN churn.
                stale_keys = [
                    k
                    for k, times in self._failures.items()
                    if (not times or max(times) < cutoff) and self._locked_until.get(k, 0.0) <= ts
                ]
                for stale_k in stale_keys:
                    self._failures.pop(stale_k, None)
                    self._locked_until.pop(stale_k, None)
                if len(self._failures) >= self.max_tracked:
                    evict_key = next(
                        (k for k in self._failures if self._locked_until.get(k, 0.0) <= ts),
                        next(iter(self._failures)),
                    )
                    self._failures.pop(evict_key, None)
                    self._locked_until.pop(evict_key, None)
            attempts = [t for t in self._failures.get(key, []) if t >= cutoff]
            attempts.append(ts)
            self._failures[key] = attempts
            if len(attempts) >= self.max_failures:
                self._locked_until[key] = ts + self.lockout_seconds

    def record_success(self, remote_ip):
        key = self._key(remote_ip)
        with self._lock:
            self._failures.pop(key, None)
            self._locked_until.pop(key, None)

    def reset(self):
        with self._lock:
            self._failures.clear()
            self._locked_until.clear()


class RequestNonceCache:
    """Bounded thread-safe nonce cache preventing HTTP request replay within REPLAY_WINDOW_SECONDS."""

    def __init__(self, max_entries=4096):
        self.max_entries = int(max_entries)
        self._lock = threading.Lock()
        self._entries = OrderedDict()

    def check_and_mark(self, scope, nonce, ttl=REPLAY_WINDOW_SECONDS, now=None):
        clean_nonce = str(nonce or "").strip()
        if not clean_nonce or len(clean_nonce) > 128:
            return False
        ts = time.time() if now is None else float(now)
        scope_hash = hashlib.sha256(str(scope or "").encode("utf-8")).hexdigest()[:16]
        key = (scope_hash, clean_nonce)
        with self._lock:
            while self._entries:
                _, oldest_exp = next(iter(self._entries.items()))
                if oldest_exp <= ts:
                    self._entries.popitem(last=False)
                else:
                    break
            existing_exp = self._entries.get(key)
            if existing_exp is not None and existing_exp > ts:
                return False
            self._entries[key] = ts + float(ttl)
            self._entries.move_to_end(key)
            while len(self._entries) > self.max_entries:
                self._entries.popitem(last=False)
        return True

    def reset(self):
        with self._lock:
            self._entries.clear()


def is_localhost_ip(remote_ip):
    if not remote_ip:
        return False
    ip_str = str(remote_ip).strip().lower()
    return (
        ip_str in ("127.0.0.1", "::1", "localhost", "::ffff:127.0.0.1")
        or ip_str.startswith("127.")
        or ip_str.startswith("::ffff:127.")
    )


def is_localhost_host_header(host_header):
    """Verify the HTTP Host header names loopback/localhost to block DNS rebinding attacks."""
    raw = str(host_header or "").strip()
    if not raw:
        return False
    try:
        parsed = urllib.parse.urlparse(f"http://{raw}")
        hostname = (parsed.hostname or "").strip().lower()
    except Exception:
        return False
    return is_localhost_ip(hostname)


def is_localhost_origin(origin_or_referer):
    if not origin_or_referer:
        return True
    try:
        parsed = urllib.parse.urlparse(origin_or_referer)
        host = (parsed.hostname or "").lower()
        return host in ("localhost", "127.0.0.1", "::1")
    except Exception:
        return False


def canonical_query_string(args_obj):
    if not args_obj:
        return ""
    if hasattr(args_obj, "lists"):
        pairs = [
            (str(k), str(v))
            for k, vals in args_obj.lists()
            for v in vals
        ]
    else:
        pairs = [(str(k), str(v)) for k, v in dict(args_obj).items()]
    pairs.sort(key=lambda kv: (kv[0], kv[1]))
    return "&".join(
        f"{urllib.parse.quote(k, safe='')}={urllib.parse.quote(v, safe='')}"
        for k, v in pairs
    )


def canonical_request_path(req=None):
    target = req if req is not None else request
    q = canonical_query_string(getattr(target, "args", None))
    return f"{target.path}?{q}" if q else target.path


def compute_request_hmac(secret, ts, nonce, method, canonical_path, body_str=""):
    payload = f"{ts}\n{nonce}\n{method.upper()}\n{canonical_path}\n{body_str}"
    return hmac.new(secret.encode("utf-8"), payload.encode("utf-8"), hashlib.sha256).hexdigest()


def compute_qr_hmac(host, port, role, ts, secret, cert_fp=""):
    if not secret:
        return ""
    clean_fp = str(cert_fp or "").strip().lower()
    if clean_fp:
        data_str = f"v=2&host={host}&port={port}&role={role.lower()}&ts={ts}&cert_fp={clean_fp}"
    else:
        data_str = f"v=1&host={host}&port={port}&role={role.lower()}&ts={ts}"
    return hmac.new(secret.encode("utf-8"), data_str.encode("utf-8"), hashlib.sha256).hexdigest()
