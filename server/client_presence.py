# Thread-safe in-memory client presence, SSE session counts, and recent action tracking.
import threading
import time

from server.event_broker import notify_web_subscribers

CLIENT_ACTIVE_TTL_SECONDS = 120.0


class ClientPresenceTracker:
    """Tracks live connected devices, SSE ref-counts, and recent client actions under a single lock."""

    def __init__(self, lock=None, active_ttl_seconds=CLIENT_ACTIVE_TTL_SECONDS):
        self._lock = lock if lock is not None else threading.RLock()
        self._active_ttl_seconds = float(active_ttl_seconds)
        self.active_clients = {}
        self.active_sse_clients = {}
        self.client_last_actions = {}

    def _clear_default_device_fallback_unlocked(self, device_id, resolved_ip):
        if device_id and device_id != "default_device" and resolved_ip:
            fallback = self.active_clients.get("default_device")
            if fallback and fallback.get("ip") == resolved_ip:
                self.active_clients.pop("default_device", None)

    def record_activity(self, device_id, device_name, ip):
        now = time.time()
        with self._lock:
            prev_active = set(self.active_clients.keys())
            existing = self.active_clients.get(device_id, {})
            resolved_name = device_name or existing.get("name") or ip or "Unknown"
            resolved_ip = ip or existing.get("ip") or ""
            is_new = (
                device_id not in existing
                or existing.get("ip") != resolved_ip
                or existing.get("name") != resolved_name
            )
            self.active_clients[device_id] = {
                "device_id": device_id,
                "name": resolved_name,
                "ip": resolved_ip,
                "last_seen": now,
            }
            self._clear_default_device_fallback_unlocked(device_id, resolved_ip)
            cutoff = now - self._active_ttl_seconds
            expired = [
                did
                for did, info in self.active_clients.items()
                if info["last_seen"] < cutoff and self.active_sse_clients.get(did, 0) <= 0
            ]
            for did in expired:
                self.active_clients.pop(did, None)
            changed = is_new or set(self.active_clients.keys()) != prev_active
        if changed:
            notify_web_subscribers("client_activity", {"device_id": device_id})

    def find_active_by_ip(self, ip):
        if not ip:
            return None
        cutoff = time.time() - self._active_ttl_seconds
        with self._lock:
            best = None
            for did, info in self.active_clients.items():
                if did == "default_device":
                    continue
                if info.get("ip") == ip and (
                    info["last_seen"] >= cutoff or self.active_sse_clients.get(did, 0) > 0
                ):
                    if best is None or info["last_seen"] > best["last_seen"]:
                        best = info
            return dict(best) if best else None

    def increment_sse_client(self, device_id, device_name, ip):
        if not device_id:
            return
        now = time.time()
        with self._lock:
            self.active_sse_clients[device_id] = self.active_sse_clients.get(device_id, 0) + 1
            existing = self.active_clients.get(device_id, {})
            resolved_ip = ip or existing.get("ip") or ""
            self.active_clients[device_id] = {
                "device_id": device_id,
                "name": device_name or existing.get("name") or resolved_ip or "Unknown",
                "ip": resolved_ip,
                "last_seen": now,
            }
            self._clear_default_device_fallback_unlocked(device_id, resolved_ip)
        notify_web_subscribers("client_activity", {"device_id": device_id, "sse": "connected"})

    def decrement_sse_client(self, device_id):
        if not device_id:
            return
        now = time.time()
        with self._lock:
            count = self.active_sse_clients.get(device_id, 0)
            if count <= 1:
                self.active_sse_clients.pop(device_id, None)
            else:
                self.active_sse_clients[device_id] = count - 1
            if device_id in self.active_clients:
                self.active_clients[device_id]["last_seen"] = now
        notify_web_subscribers("client_activity", {"device_id": device_id, "sse": "disconnected"})

    def is_active(self, device_id):
        cutoff = time.time() - self._active_ttl_seconds
        with self._lock:
            if self.active_sse_clients.get(device_id, 0) > 0:
                return True
            info = self.active_clients.get(device_id)
            return bool(info and info.get("last_seen", 0) >= cutoff)

    def get_last_seen(self, device_id):
        now = time.time()
        with self._lock:
            if self.active_sse_clients.get(device_id, 0) > 0:
                return now
            info = self.active_clients.get(device_id)
            return info.get("last_seen", 0) if info else 0

    def get_live_entry(self, device_id):
        if not device_id:
            return None
        with self._lock:
            info = self.active_clients.get(device_id)
            return dict(info) if isinstance(info, dict) else None

    def get_active_clients(self):
        now = time.time()
        cutoff = now - self._active_ttl_seconds
        with self._lock:
            result = []
            seen_ids = set()
            for did, info in self.active_clients.items():
                sse_count = self.active_sse_clients.get(did, 0)
                if info["last_seen"] >= cutoff or sse_count > 0:
                    entry = dict(info)
                    if sse_count > 0:
                        entry["last_seen"] = max(entry["last_seen"], now)
                    result.append(entry)
                    seen_ids.add(did)
            for did, sse_count in self.active_sse_clients.items():
                if sse_count > 0 and did not in seen_ids:
                    result.append({"device_id": did, "name": did, "ip": "", "last_seen": now})
            return result

    def pop_client(self, device_id):
        with self._lock:
            self.active_sse_clients.pop(device_id, None)
            self.client_last_actions.pop(device_id, None)
            popped = self.active_clients.pop(device_id, None)
            popped_ip = (popped or {}).get("ip")
            if popped_ip:
                has_other = any(
                    did != "default_device" and info.get("ip") == popped_ip
                    for did, info in self.active_clients.items()
                )
                if not has_other:
                    fallback = self.active_clients.get("default_device")
                    if fallback and fallback.get("ip") == popped_ip:
                        self.active_clients.pop("default_device", None)
                        self.active_sse_clients.pop("default_device", None)
            return popped

    def record_action(self, device_id, action_label):
        clean_id = str(device_id or "").strip()
        clean_action = str(action_label or "").strip()[:80]
        if not clean_id or clean_id == "default_device" or not clean_action:
            return
        now = time.time()
        should_notify = False
        with self._lock:
            prev = self.client_last_actions.get(clean_id)
            if not prev or prev.get("action") != clean_action or (now - float(prev.get("ts") or 0.0)) >= 2.0:
                should_notify = True
            self.client_last_actions[clean_id] = {"action": clean_action, "ts": now}
        if should_notify:
            notify_web_subscribers("client_activity", {"device_id": clean_id, "action": clean_action})

    def get_last_action(self, device_id):
        if not device_id:
            return "", 0.0
        with self._lock:
            entry = self.client_last_actions.get(device_id)
            if not isinstance(entry, dict):
                return "", 0.0
            return str(entry.get("action") or ""), float(entry.get("ts") or 0.0)

    def update_name(self, device_id, new_name):
        if not device_id or not new_name:
            return
        with self._lock:
            entry = self.active_clients.get(device_id)
            if isinstance(entry, dict):
                entry["name"] = new_name
