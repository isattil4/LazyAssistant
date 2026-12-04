# Paired device management, serialization, discovery key provisioning, revocation, and token matching.
from concurrent.futures import ThreadPoolExecutor
import hmac
import time

from server.config import (
    CLIENT_ACTIVE_TTL_SECONDS,
    broadcast_system_event,
    get_clients_snapshot,
    logger,
    notify_web_subscribers,
    runtime_state,
    update_clients_data,
)
from server.discovery_crypto import decode_discovery_key, generate_discovery_key
from server.vlc import vlc_event_broker

_CLIENT_PERSIST_EXECUTOR = ThreadPoolExecutor(max_workers=1, thread_name_prefix="clients-persist")


def _serialize_clients(devices_dict):
    now = time.time()
    result = []
    for did, dinfo in devices_dict.items():
        stored_last_seen = float(dinfo.get("last_seen", 0) or 0)
        live_last_seen = float(runtime_state.get_client_last_seen(did) or 0)
        effective_last_seen = max(stored_last_seen, live_last_seen)
        is_active = runtime_state.is_client_active(did) or (
            effective_last_seen > 0 and (now - effective_last_seen) < CLIENT_ACTIVE_TTL_SECONDS
        )
        result.append(
            {
                "device_id": did,
                "name": dinfo.get("name", did),
                "role": dinfo.get("role", "guest"),
                "paired_at": dinfo.get("paired_at", 0),
                "last_seen": effective_last_seen,
                "last_ip": dinfo.get("last_ip", ""),
                "is_active": is_active,
            }
        )
    return result


def ensure_device_discovery_key(dev_id, dev_name, dev_role, is_master_match, remote_ip):
    """Return existing or newly generated per-device UDP discovery key if authenticated and active."""
    if not dev_id or dev_id == "default_device":
        return ""
    cdata_snap = get_clients_snapshot()
    if dev_id in cdata_snap.get("revoked_devices", {}):
        return ""
    dev_entry = cdata_snap.get("devices", {}).get(dev_id)
    existing_dkey = dev_entry.get("discovery_key", "") if isinstance(dev_entry, dict) else ""
    if decode_discovery_key(existing_dkey) is not None:
        return existing_dkey
    if dev_entry is None and not is_master_match:
        return ""

    generated_dkey = generate_discovery_key()
    now_ts = time.time()

    def _ensure_key(live_cdata):
        live_devices = live_cdata.setdefault("devices", {})
        if dev_id in live_cdata.get("revoked_devices", {}):
            return ""
        existing = live_devices.get(dev_id)
        if isinstance(existing, dict):
            cur = existing.get("discovery_key", "")
            if decode_discovery_key(cur) is not None:
                return cur
            existing["discovery_key"] = generated_dkey
            return generated_dkey
        if is_master_match:
            live_devices[dev_id] = {
                "device_id": dev_id,
                "name": dev_name,
                "role": dev_role,
                "token": "",
                "discovery_key": generated_dkey,
                "paired_at": now_ts,
                "last_seen": now_ts,
                "last_ip": remote_ip,
            }
            return generated_dkey
        return ""

    return update_clients_data(_ensure_key) or ""


def revoke_client_by_id(target_id, source_device_id=None):
    target_id = str(target_id or "").strip()
    if not target_id:
        return None

    def _revoke_mutator(cdata):
        devices = cdata.setdefault("devices", {})
        revoked_devices = cdata.setdefault("revoked_devices", {})
        found = target_id if target_id in devices else next(
            (
                did
                for did, dinfo in devices.items()
                if did.lower() == target_id.lower() or dinfo.get("name", "").lower() == target_id.lower()
            ),
            None,
        )
        if found:
            removed = devices.pop(found)
            revoked_devices[found] = time.time()
            return found, removed.get("name", found)
        return None, None

    found_key, device_name = update_clients_data(_revoke_mutator)
    device_name = device_name or target_id

    act = runtime_state.pop_active_client(found_key or target_id)
    if act:
        device_name = act.get("name", device_name)
        if not found_key:
            found_key = target_id
            update_clients_data(lambda cdata: cdata.setdefault("revoked_devices", {}).__setitem__(found_key, time.time()))

    if found_key:
        runtime_state.bump_device_generation(found_key)
        broadcast_system_event(
            "client_revoked",
            {"device_id": found_key, "name": device_name},
            source_device_id=source_device_id,
        )
        vlc_event_broker.wake_all_subscribers()
        notify_web_subscribers("client_revoked", {"device_id": found_key})
        logger.info("[Pairing] Revoked access for device '%s' (%s).", device_name, found_key)
        return found_key
    return None


def _resolve_device_token_and_id(raw_device_id, token, known_devices, revoked_devices):
    is_valid_device_token = False
    matched_did = None
    auto_register_alias = False
    matched_alias_info = None
    if token:
        if raw_device_id and raw_device_id in known_devices and hmac.compare_digest(
            known_devices[raw_device_id].get("token", ""), token
        ):
            is_valid_device_token = True
            matched_did = raw_device_id
        else:
            for did, dinfo in known_devices.items():
                if dinfo.get("token") and hmac.compare_digest(dinfo["token"], token):
                    is_valid_device_token = True
                    matched_did = did
                    if (
                        raw_device_id
                        and raw_device_id != "default_device"
                        and raw_device_id != did
                        and raw_device_id not in revoked_devices
                    ):
                        auto_register_alias = True
                        matched_alias_info = dict(dinfo)
                        matched_did = raw_device_id
                    break
    return is_valid_device_token, matched_did, auto_register_alias, matched_alias_info
