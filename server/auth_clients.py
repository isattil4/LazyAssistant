# Paired device management, serialization, discovery key provisioning, revocation, and token matching.
from concurrent.futures import ThreadPoolExecutor
import hmac
import time

from server.config import (
    CLIENT_ACTIVE_TTL_SECONDS,
    broadcast_system_event,
    get_clients_snapshot,
    load_settings,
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
        live_action, live_action_at = runtime_state.get_client_last_action(did)
        stored_action = str(dinfo.get("last_action") or "")
        stored_action_at = float(dinfo.get("last_action_at") or 0.0)
        if live_action and live_action_at >= stored_action_at:
            eff_action = live_action
            eff_action_at = live_action_at
        else:
            eff_action = stored_action
            eff_action_at = stored_action_at
        result.append(
            {
                "device_id": did,
                "name": dinfo.get("name", did),
                "custom_name": bool(dinfo.get("custom_name", False)),
                "role": dinfo.get("role", "guest"),
                "paired_at": dinfo.get("paired_at", 0),
                "last_seen": effective_last_seen,
                "last_ip": dinfo.get("last_ip", ""),
                "is_active": is_active,
                "last_action": eff_action,
                "last_action_at": eff_action_at,
            }
        )
    return result


def _find_device_key(devices, target_id):
    if target_id in devices:
        return target_id
    target_lower = target_id.lower()
    return next(
        (
            did
            for did, dinfo in devices.items()
            if did.lower() == target_lower or dinfo.get("name", "").lower() == target_lower
        ),
        None,
    )


def _serialize_single_client(did, dinfo):
    if not isinstance(dinfo, dict):
        return None
    serialized = _serialize_clients({did: dinfo})
    return serialized[0] if serialized else None


def flush_client_persist_executor(timeout=2.0):
    """Wait for any queued client last_seen persistence writes to finish before shutdown."""
    try:
        fut = _CLIENT_PERSIST_EXECUTOR.submit(lambda: None)
        fut.result(timeout=max(0.1, float(timeout)))
    except Exception:
        pass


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


def set_client_role_by_id(target_id, new_role, source_device_id="web_dashboard"):
    target_id = str(target_id or "").strip()
    norm_role = str(new_role or "").strip().lower()
    if not target_id:
        raise ValueError("Missing device_id")
    if norm_role not in ("admin", "guest"):
        raise ValueError("Invalid role; expected 'admin' or 'guest'.")

    def _role_mutator(cdata):
        devices = cdata.setdefault("devices", {})
        found = _find_device_key(devices, target_id)
        if not found:
            return None, None, None
        old_role = devices[found].get("role", "guest")
        devices[found]["role"] = norm_role
        return found, old_role, dict(devices[found])

    found_key, old_role, updated_entry = update_clients_data(_role_mutator)
    if not found_key:
        return None

    if old_role != norm_role:
        broadcast_system_event(
            "client_role_changed",
            {"device_id": found_key, "role": norm_role, "name": updated_entry.get("name", found_key)},
            source_device_id=source_device_id,
        )
        runtime_state.bump_device_generation(found_key)
        vlc_event_broker.wake_all_subscribers()
        logger.info("[Pairing] Role changed for '%s' (%s): %s -> %s.", updated_entry.get("name", found_key), found_key, old_role, norm_role)
    return _serialize_single_client(found_key, updated_entry)


def rename_client_by_id(target_id, new_name, source_device_id="web_dashboard"):
    target_id = str(target_id or "").strip()
    clean_name = " ".join(str(new_name or "").replace("\r", " ").replace("\n", " ").split()).strip()
    if not target_id:
        raise ValueError("Missing device_id")
    if not clean_name:
        raise ValueError("Device name cannot be empty.")
    if len(clean_name) > 64:
        clean_name = clean_name[:64].strip()

    def _rename_mutator(cdata):
        devices = cdata.setdefault("devices", {})
        found = _find_device_key(devices, target_id)
        if not found:
            return None, None
        devices[found]["name"] = clean_name
        devices[found]["custom_name"] = True
        return found, dict(devices[found])

    found_key, updated_entry = update_clients_data(_rename_mutator)
    if not found_key:
        return None

    runtime_state.update_active_client_name(found_key, clean_name)
    notify_web_subscribers("client_renamed", {"device_id": found_key, "name": clean_name})
    logger.info("[Pairing] Renamed device %s to '%s'.", found_key, clean_name)
    return _serialize_single_client(found_key, updated_entry)


def revoke_client_by_id(target_id, source_device_id=None):
    target_id = str(target_id or "").strip()
    if not target_id:
        return None

    def _revoke_mutator(cdata):
        devices = cdata.setdefault("devices", {})
        revoked_devices = cdata.setdefault("revoked_devices", {})
        found = _find_device_key(devices, target_id)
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


def get_guest_auto_expire_days():
    try:
        days = int(load_settings().get("guest_auto_expire_days", 0) or 0)
    except Exception:
        days = 0
    return days if days in (7, 30) else 0


def revoke_all_guest_clients(source_device_id="web_dashboard"):
    """Revoke every non-admin paired client atomically while preserving admin devices."""
    now = time.time()

    def _revoke_guests_mutator(cdata):
        devices = cdata.setdefault("devices", {})
        revoked_devices = cdata.setdefault("revoked_devices", {})
        revoked_list = []
        for did in list(devices.keys()):
            dinfo = devices.get(did) or {}
            if str(dinfo.get("role", "guest")).lower() != "admin":
                removed = devices.pop(did)
                revoked_devices[did] = now
                revoked_list.append((did, removed.get("name", did)))
        return revoked_list

    revoked_items = update_clients_data(_revoke_guests_mutator) or []
    if not revoked_items:
        return {"revoked_count": 0, "revoked_ids": []}

    revoked_ids = []
    for did, dname in revoked_items:
        revoked_ids.append(did)
        runtime_state.pop_active_client(did)
        runtime_state.bump_device_generation(did)
        broadcast_system_event(
            "client_revoked",
            {"device_id": did, "name": dname},
            source_device_id=source_device_id,
        )
    vlc_event_broker.wake_all_subscribers()
    notify_web_subscribers("client_revoked", {"revoked_ids": revoked_ids, "bulk": True})
    logger.info("[Pairing] Revoked all guest devices (%d removed).", len(revoked_ids))
    return {"revoked_count": len(revoked_ids), "revoked_ids": revoked_ids}


def prune_expired_guest_clients(now_ts=None):
    """Expire idle non-admin guest clients older than configured guest_auto_expire_days."""
    expire_days = get_guest_auto_expire_days()
    if expire_days <= 0:
        return []
    now = time.time() if now_ts is None else float(now_ts)
    cutoff_sec = expire_days * 86400.0
    snap_devices = get_clients_snapshot().get("devices", {})
    expired_candidates = []
    for did, dinfo in snap_devices.items():
        if str(dinfo.get("role", "guest")).lower() == "admin":
            continue
        if runtime_state.is_client_active(did):
            continue
        effective_last_seen = max(
            float(dinfo.get("last_seen", 0) or 0),
            float(runtime_state.get_client_last_seen(did) or 0),
        )
        if effective_last_seen > 0 and (now - effective_last_seen) >= cutoff_sec:
            expired_candidates.append(did)
    if not expired_candidates:
        return []

    candidate_set = set(expired_candidates)

    def _prune_mutator(cdata):
        devices = cdata.setdefault("devices", {})
        revoked_devices = cdata.setdefault("revoked_devices", {})
        pruned = []
        for did in list(devices.keys()):
            if did not in candidate_set:
                continue
            dinfo = devices.get(did) or {}
            if str(dinfo.get("role", "guest")).lower() == "admin":
                continue
            if runtime_state.is_client_active(did):
                continue
            effective_seen = max(
                float(dinfo.get("last_seen", 0) or 0),
                float(runtime_state.get_client_last_seen(did) or 0),
            )
            if effective_seen > 0 and (now - effective_seen) >= cutoff_sec:
                removed = devices.pop(did)
                revoked_devices[did] = now
                pruned.append((did, removed.get("name", did)))
        return pruned

    pruned_items = update_clients_data(_prune_mutator) or []
    for did, dname in pruned_items:
        runtime_state.pop_active_client(did)
        runtime_state.bump_device_generation(did)
        broadcast_system_event(
            "client_revoked",
            {"device_id": did, "name": dname, "reason": "guest_expired"},
            source_device_id="web_dashboard",
        )
    if pruned_items:
        vlc_event_broker.wake_all_subscribers()
        notify_web_subscribers("client_revoked", {"pruned_count": len(pruned_items)})
        logger.info("[Pairing] Auto-expired %d idle guest device(s) (>%dd).", len(pruned_items), expire_days)
    return [did for did, _ in pruned_items]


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


def resolve_request_device_identity(raw_device_id, raw_device_name, matched_did, known_devices, remote_addr):
    """Resolve effective device_id and display device_name with active-session and single-IP fallbacks."""
    device_id = raw_device_id
    device_name = raw_device_name
    if not device_id or device_id == "default_device":
        if matched_did:
            device_id = matched_did
            device_name = device_name or known_devices.get(matched_did, {}).get("name", "")
        else:
            active_by_ip = runtime_state.find_active_device_by_ip(remote_addr)
            if active_by_ip:
                device_id = active_by_ip["device_id"]
                device_name = device_name or active_by_ip.get("name", "")
            else:
                same_ip_paired = [
                    (did, dinfo)
                    for did, dinfo in known_devices.items()
                    if dinfo.get("last_ip") == remote_addr
                ]
                if len(same_ip_paired) == 1:
                    device_id = same_ip_paired[0][0]
                    device_name = device_name or same_ip_paired[0][1].get("name", "")
    device_id = device_id or "default_device"
    if not device_name:
        device_name = (
            known_devices[device_id]["name"]
            if device_id in known_devices and known_devices[device_id].get("name")
            else (remote_addr or "Unknown")
        )
    return device_id, device_name


def schedule_persist_client_seen(
    device_id,
    device_name,
    raw_device_name,
    remote_ip,
    known_entry,
    auto_register_alias,
    matched_alias_info,
):
    """Persist client last_seen/IP/name and latest recorded action when due."""
    now = time.time()
    live_action, live_action_at = runtime_state.get_client_last_action(device_id)
    need_persist = auto_register_alias
    if not need_persist and known_entry is not None:
        prev_seen = float(known_entry.get("last_seen", 0) or 0)
        has_custom = bool(known_entry.get("custom_name"))
        new_name = (known_entry.get("name", "") if has_custom else raw_device_name) or known_entry.get("name", "") or device_name
        has_new_action = bool(
            live_action
            and live_action_at > float(known_entry.get("last_action_at", 0) or 0) + 1.0
            and (live_action != known_entry.get("last_action") or (now - prev_seen) >= 20.0)
        )
        if (
            (now - prev_seen) >= 20.0
            or known_entry.get("last_ip", "") != remote_ip
            or new_name != known_entry.get("name", "")
            or has_new_action
        ):
            need_persist = True

    if not need_persist:
        return

    if known_entry is not None:
        known_entry["last_seen"] = now
        known_entry["last_ip"] = remote_ip
        if raw_device_name and not known_entry.get("custom_name"):
            known_entry["name"] = raw_device_name
        if live_action and live_action_at >= float(known_entry.get("last_action_at", 0) or 0):
            known_entry["last_action"] = live_action
            known_entry["last_action_at"] = live_action_at

    def _persist_client_seen(live_cdata):
        live_devices = live_cdata.setdefault("devices", {})
        if device_id in live_cdata.get("revoked_devices", {}):
            return False
        if auto_register_alias and device_id not in live_devices and matched_alias_info is not None:
            alias_copy = dict(matched_alias_info)
            alias_copy["device_id"] = device_id
            live_devices[device_id] = alias_copy
        if device_id in live_devices:
            target = live_devices[device_id]
            target["last_seen"] = now
            target["last_ip"] = remote_ip
            if not target.get("custom_name"):
                new_name = raw_device_name or target.get("name", "") or device_name
                if new_name:
                    target["name"] = new_name
            cur_action, cur_action_at = runtime_state.get_client_last_action(device_id)
            if cur_action and cur_action_at >= float(target.get("last_action_at", 0) or 0):
                target["last_action"] = cur_action
                target["last_action_at"] = cur_action_at
            return True
        return False

    if auto_register_alias:
        update_clients_data(_persist_client_seen)
    else:
        _CLIENT_PERSIST_EXECUTOR.submit(update_clients_data, _persist_client_seen)

