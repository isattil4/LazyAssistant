# Export and validated import/restore of PC companion server configuration and optional secrets.
import os
import time

from server.config import (
    SERVER_VERSION,
    broadcast_system_event,
    load_clients_data,
    load_settings,
    logger,
    notify_web_subscribers,
    runtime_state,
    save_clients_data,
    save_settings,
)
from server.network_adapters import detect_adapters
from server.runtime_state import is_valid_admin_pin, normalize_admin_pin
from server.vlc_library import invalidate_folder_health_cache

CONFIG_BACKUP_SCHEMA = "lazyass_server_config_v1"
_VALID_CHANNELS = frozenset({"stable", "beta"})
_VALID_POLICIES = frozenset({"notify", "manual"})
_VALID_EXPIRE_DAYS = frozenset({0, 7, 30})


def export_server_config(include_secrets=False):
    """Build a portable JSON-serializable server configuration backup."""
    st = load_settings()
    rt = runtime_state.get_server_runtime_snapshot()
    vlc_port, vlc_password = runtime_state.get_vlc_config()
    master_token = rt["auth_token"]
    admin_pin = rt["admin_pin"]

    payload = {
        "schema": CONFIG_BACKUP_SCHEMA,
        "exported_at": time.time(),
        "server_version": SERVER_VERSION,
        "include_secrets": bool(include_secrets),
        "settings": {
            "selected_adapter_ip": str(st.get("selected_adapter_ip") or ""),
            "vlc_port": int(st.get("vlc_port") or vlc_port or 8080),
            "vlc_skipped": bool(st.get("vlc_skipped", False)),
            "vlc_media_folders": [
                str(p) for p in (st.get("vlc_media_folders") or []) if isinstance(p, str) and p.strip()
            ],
            "guest_vlc_only": bool(st.get("guest_vlc_only", False)),
            "guest_auto_expire_days": int(st.get("guest_auto_expire_days", 0) or 0),
            "update_channel": str(st.get("update_channel") or "stable"),
            "update_policy": str(st.get("update_policy") or "notify"),
            "update_manifest_url": str(st.get("update_manifest_url") or ""),
            "update_public_key": str(st.get("update_public_key") or ""),
        },
    }
    if include_secrets:
        payload["secrets"] = {
            "master_token": str(master_token or ""),
            "vlc_password": str(vlc_password or ""),
            "admin_pin": str(admin_pin or ""),
        }
    return payload


def import_server_config(payload):
    """Validate and apply an exported server configuration JSON backup."""
    if not isinstance(payload, dict):
        raise ValueError("Configuration backup must be a JSON object.")
    if payload.get("schema") != CONFIG_BACKUP_SCHEMA:
        raise ValueError(f"Unsupported or missing backup schema (expected '{CONFIG_BACKUP_SCHEMA}').")

    incoming_settings = payload.get("settings")
    if not isinstance(incoming_settings, dict):
        raise ValueError("Missing or invalid 'settings' object in configuration backup.")

    st = load_settings()
    applied_keys = []
    warnings = []

    if "vlc_port" in incoming_settings:
        try:
            vlc_port = int(incoming_settings["vlc_port"])
        except (TypeError, ValueError) as exc:
            raise ValueError("Invalid 'vlc_port' in configuration backup.") from exc
        if vlc_port < 1 or vlc_port > 65535:
            raise ValueError("'vlc_port' must be between 1 and 65535.")
        st["vlc_port"] = vlc_port
        applied_keys.append("vlc_port")

    if "vlc_skipped" in incoming_settings:
        if not isinstance(incoming_settings["vlc_skipped"], bool):
            raise ValueError("'vlc_skipped' must be a boolean.")
        st["vlc_skipped"] = incoming_settings["vlc_skipped"]
        applied_keys.append("vlc_skipped")

    if "guest_vlc_only" in incoming_settings:
        if not isinstance(incoming_settings["guest_vlc_only"], bool):
            raise ValueError("'guest_vlc_only' must be a boolean.")
        st["guest_vlc_only"] = incoming_settings["guest_vlc_only"]
        applied_keys.append("guest_vlc_only")

    if "guest_auto_expire_days" in incoming_settings:
        try:
            expire_days = int(incoming_settings["guest_auto_expire_days"])
        except (TypeError, ValueError) as exc:
            raise ValueError("Invalid 'guest_auto_expire_days' value.") from exc
        if expire_days not in _VALID_EXPIRE_DAYS:
            raise ValueError("'guest_auto_expire_days' must be 0, 7, or 30.")
        st["guest_auto_expire_days"] = expire_days
        applied_keys.append("guest_auto_expire_days")

    if "update_channel" in incoming_settings:
        ch = str(incoming_settings["update_channel"] or "").strip().lower()
        if ch not in _VALID_CHANNELS:
            raise ValueError("'update_channel' must be 'stable' or 'beta'.")
        st["update_channel"] = ch
        applied_keys.append("update_channel")

    if "update_policy" in incoming_settings:
        pol = str(incoming_settings["update_policy"] or "").strip().lower()
        if pol not in _VALID_POLICIES:
            raise ValueError("'update_policy' must be 'notify' or 'manual'.")
        st["update_policy"] = pol
        applied_keys.append("update_policy")

    if "update_manifest_url" in incoming_settings:
        murl = str(incoming_settings["update_manifest_url"] or "").strip()
        if murl and not murl.lower().startswith(("http://", "https://")):
            raise ValueError("'update_manifest_url' must be empty or an http(s) URL.")
        st["update_manifest_url"] = murl
        applied_keys.append("update_manifest_url")

    if "update_public_key" in incoming_settings:
        st["update_public_key"] = str(incoming_settings["update_public_key"] or "").strip()
        applied_keys.append("update_public_key")

    if "vlc_media_folders" in incoming_settings:
        raw_folders = incoming_settings["vlc_media_folders"]
        if not isinstance(raw_folders, list) or any(not isinstance(item, str) for item in raw_folders):
            raise ValueError("'vlc_media_folders' must be a list of folder paths.")
        cleaned_folders = []
        seen = set()
        for raw_f in raw_folders:
            cleaned = raw_f.strip()
            if not cleaned:
                continue
            key = os.path.normcase(os.path.realpath(cleaned))
            if key in seen:
                continue
            seen.add(key)
            cleaned_folders.append(cleaned)
            if not os.path.isdir(cleaned):
                warnings.append(f"Media folder does not exist on this PC: {cleaned}")
        st["vlc_media_folders"] = cleaned_folders
        applied_keys.append("vlc_media_folders")

    if "selected_adapter_ip" in incoming_settings:
        sel_ip = str(incoming_settings["selected_adapter_ip"] or "").strip()
        if sel_ip:
            adapters = detect_adapters(force=True)
            matched = next((ad for ad in adapters if ad.get("ip") == sel_ip), None)
            if matched:
                st["selected_adapter_ip"] = sel_ip
                runtime_state.set_adapter(matched)
                applied_keys.append("selected_adapter_ip")
            else:
                warnings.append(f"Saved adapter IP '{sel_ip}' is not present on this PC; kept current interface.")
        else:
            st["selected_adapter_ip"] = ""
            applied_keys.append("selected_adapter_ip")

    incoming_secrets = payload.get("secrets")
    if incoming_secrets is not None:
        if not isinstance(incoming_secrets, dict):
            raise ValueError("'secrets' must be an object when present.")
        if incoming_secrets.get("master_token"):
            tok = str(incoming_secrets["master_token"]).strip()
            if len(tok) < 16:
                raise ValueError("Imported 'master_token' must be at least 16 characters.")
            st["master_token"] = tok
            runtime_state.set_auth_token(tok)
            applied_keys.append("master_token")
        if "vlc_password" in incoming_secrets and incoming_secrets["vlc_password"] is not None:
            st["vlc_password"] = str(incoming_secrets["vlc_password"])
            applied_keys.append("vlc_password")
        if incoming_secrets.get("admin_pin"):
            pin = normalize_admin_pin(incoming_secrets["admin_pin"])
            if not is_valid_admin_pin(pin):
                raise ValueError("Imported 'admin_pin' must be a 6-character alphanumeric code.")
            cdata = load_clients_data()
            cdata["admin_pin"] = pin
            save_clients_data(cdata)
            runtime_state.set_admin_pin(pin)
            applied_keys.append("admin_pin")

    save_settings(st)
    runtime_state.set_vlc_config(
        st.get("vlc_port", runtime_state.vlc_port),
        st.get("vlc_password", runtime_state.vlc_password),
    )
    invalidate_folder_health_cache()
    broadcast_system_event(
        "guest_policy_changed",
        {
            "guest_vlc_only": bool(st.get("guest_vlc_only", False)),
            "guest_auto_expire_days": int(st.get("guest_auto_expire_days", 0) or 0),
        },
        source_device_id="web_dashboard",
    )
    notify_web_subscribers("config_restored", {"applied_keys": applied_keys})
    logger.info("[Backup] Restored server configuration keys=%s", applied_keys)
    return {
        "status": "ok",
        "applied_keys": applied_keys,
        "warnings": warnings,
    }
