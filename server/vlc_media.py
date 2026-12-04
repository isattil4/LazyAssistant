# Native OS folder picker dialog, media directory browser, VLC file/stream launcher, and external subtitle loader.
import os
import pathlib
import shutil  # noqa: F401
import subprocess  # noqa: F401
import sys  # noqa: F401
import time
import urllib.parse
from server.vlc_library import (  # noqa: F401
    ALLOWED_STREAM_SCHEMES,
    AUDIO_EXTENSIONS,
    BROWSEABLE_EXTENSIONS,
    MAX_RECENT_MEDIA_ITEMS,
    MEDIA_EXTENSIONS,
    PLAYLIST_EXTENSIONS,
    SUBTITLE_EXTENSIONS,
    VIDEO_EXTENSIONS,
    _normalize_unique_folder_paths,
    _path_match_keys,
    _resolve_safe_media_path,
    add_allowed_media_folder,
    classify_media_kind,
    get_allowed_media_folders,
    get_recent_media,
    normalize_stream_url,
    record_recent_media,
    remove_allowed_media_folder,
    remove_recent_media,
)
from server.vlc_picker import (  # noqa: F401
    _FOLDER_PICK_LOCK,
    _pick_folder_via_tk_subprocess,
    pick_media_folder_dialog,
)


def browse_allowed_media(folder_path=None):
    from server.vlc import check_vlc_installed

    allowed = get_allowed_media_folders()
    recent = get_recent_media()
    vlc_installed = check_vlc_installed()
    folder_summaries = [{"name": os.path.basename(p) or p, "path": p} for p in allowed]

    if not folder_path or not str(folder_path).strip():
        return {
            "current_folder": None,
            "root_folder": None,
            "parent_folder": None,
            "folders": folder_summaries,
            "entries": [],
            "recent": recent,
            "vlc_installed": vlc_installed,
        }

    real_dir, matched_root = _resolve_safe_media_path(folder_path, allowed_folders=allowed)
    if not os.path.isdir(real_dir):
        raise FileNotFoundError(f"Folder not found: {real_dir}")

    if os.path.normcase(real_dir) == os.path.normcase(matched_root):
        parent_folder = None
    else:
        cand_parent = os.path.dirname(real_dir)
        try:
            _resolve_safe_media_path(cand_parent, allowed_folders=[matched_root])
            parent_folder = cand_parent
        except PermissionError:
            parent_folder = None

    dirs = []
    files = []
    with os.scandir(real_dir) as it:
        for entry in it:
            if entry.name.startswith("."):
                continue
            try:
                if entry.is_dir(follow_symlinks=False):
                    dirs.append({
                        "name": entry.name,
                        "path": os.path.realpath(entry.path),
                        "entry_type": "dir",
                        "media_kind": "dir",
                        "size_bytes": 0,
                        "extension": "",
                    })
                elif entry.is_file(follow_symlinks=False):
                    _, ext = os.path.splitext(entry.name)
                    ext_lower = ext.lower()
                    if ext_lower in BROWSEABLE_EXTENSIONS:
                        st_info = entry.stat(follow_symlinks=False)
                        files.append({
                            "name": entry.name,
                            "path": os.path.realpath(entry.path),
                            "entry_type": "file",
                            "media_kind": classify_media_kind(ext_lower),
                            "size_bytes": int(st_info.st_size),
                            "extension": ext_lower.lstrip("."),
                        })
            except OSError:
                continue

    dirs.sort(key=lambda d: d["name"].lower())
    files.sort(key=lambda f: f["name"].lower())

    return {
        "current_folder": real_dir,
        "root_folder": matched_root,
        "parent_folder": parent_folder,
        "folders": folder_summaries,
        "entries": dirs + files,
        "recent": recent,
        "vlc_installed": vlc_installed,
    }


def open_media_or_stream(path=None, url=None, enqueue=False, vlc_port=None, vlc_pass=None):
    """Play or enqueue an allowlisted PC media file or safe stream URL in VLC (auto-launching VLC if needed)."""
    from server.vlc import (
        _apply_vlc_runtime_state,
        _fetch_vlc_http,
        _resolve_vlc_target,
        attach_vlc_end_action_metadata,
        attach_vlc_instance_metadata,
        check_vlc_http_running,
        launch_vlc,
        vlc_event_broker,
    )

    resolved_port, resolved_pass = _resolve_vlc_target(port=vlc_port, password=vlc_pass)
    raw_path = str(path or "").strip()
    raw_url = str(url or "").strip()

    if raw_path:
        real_file, _ = _resolve_safe_media_path(raw_path)
        if not os.path.isfile(real_file):
            raise FileNotFoundError(f"Media file not found: {real_file}")
        _, ext = os.path.splitext(real_file)
        if ext.lower() in SUBTITLE_EXTENSIONS:
            raise ValueError("Subtitle files cannot be played directly; select them while media is playing.")
        target_uri = pathlib.Path(real_file).as_uri()
        display_name = os.path.basename(real_file)
        media_type = "file"
        recent_key = real_file
    elif raw_url:
        normalized_url = normalize_stream_url(raw_url)
        target_uri = normalized_url
        parsed = urllib.parse.urlparse(normalized_url)
        display_name = parsed.netloc + (parsed.path if parsed.path and parsed.path != "/" else "")
        media_type = "stream"
        recent_key = normalized_url
    else:
        raise ValueError("Provide a file path or a stream URL.")

    launched_now = False
    if not check_vlc_http_running(resolved_port):
        launch_res = launch_vlc(
            vlc_port=resolved_port,
            vlc_pass=resolved_pass,
            target_uri=None if enqueue else target_uri,
            wait_timeout=4.5,
        )
        if not launch_res.get("launched"):
            return {"error": launch_res.get("error", "Could not launch VLC"), "vlc_installed": False}, 502
        launched_now = True

    if launched_now and not enqueue:
        data, code = _fetch_vlc_http("status.json", vlc_port=resolved_port, vlc_pass=resolved_pass)
        if code >= 400:
            data = {"state": "playing", "title": display_name, "launched": True}
            code = 200
    else:
        cmd = "in_enqueue" if enqueue else "in_play"
        data, code = _fetch_vlc_http(
            "status.json",
            params={"command": cmd, "input": target_uri},
            vlc_port=resolved_port,
            vlc_pass=resolved_pass,
        )

    if code < 400:
        record_recent_media(recent_key, display_name, media_type)
        if isinstance(data, dict):
            _apply_vlc_runtime_state(resolved_port, data)
            attach_vlc_instance_metadata(data, vlc_port=resolved_port, http_reachable=True)
            attach_vlc_end_action_metadata(data)
            data["opened_name"] = display_name
            data["opened_type"] = media_type
        vlc_event_broker.notify_command(resolved_port, resolved_pass)
    elif isinstance(data, dict):
        attach_vlc_instance_metadata(data, vlc_port=resolved_port, http_reachable=False)
        attach_vlc_end_action_metadata(data)

    return data, code


def _find_newly_loaded_subtitle_id(after_subs, before_subs, subtitle_name):
    if not after_subs:
        return None
    before_ids = {s["id"] for s in before_subs}
    before_keys = {s["key"] for s in before_subs}
    new_streams = [
        s for s in after_subs
        if s["id"] not in before_ids or s["key"] not in before_keys
    ]
    if not new_streams:
        return None

    stem = os.path.splitext(subtitle_name)[0].lower()
    name_lower = subtitle_name.lower()
    for s in reversed(new_streams):
        desc = (s.get("description") or "").lower()
        lang = (s.get("language") or "").lower()
        if name_lower in desc or (stem and stem in desc) or (stem and stem in lang):
            return s["id"]

    return new_streams[-1]["id"]


def _mark_selected_subtitle_in_payload(data, target_sub_id, extract_fn):
    if not isinstance(data, dict) or target_sub_id is None:
        return
    data["subtitle_track"] = target_sub_id
    data["loaded_subtitle_track_id"] = target_sub_id
    categories = data.get("information", {}).get("category")
    if not isinstance(categories, dict):
        return
    for stream in extract_fn(data):
        cat_obj = categories.get(stream["key"])
        if isinstance(cat_obj, dict):
            cat_obj["selected"] = "true" if stream["id"] == target_sub_id else "false"


def _detect_added_subtitle_track_id(
    before_subs,
    initial_data,
    subtitle_name,
    vlc_port,
    vlc_pass,
    extract_fn,
    fetch_fn,
):
    data = initial_data
    target_sub_id = _find_newly_loaded_subtitle_id(extract_fn(data), before_subs, subtitle_name)
    if target_sub_id is not None:
        return target_sub_id, data

    for _ in range(5):
        time.sleep(0.08)
        refreshed, refreshed_code = fetch_fn("status.json", vlc_port=vlc_port, vlc_pass=vlc_pass)
        if refreshed_code >= 400 or not isinstance(refreshed, dict):
            break
        data = refreshed
        target_sub_id = _find_newly_loaded_subtitle_id(extract_fn(data), before_subs, subtitle_name)
        if target_sub_id is not None:
            break

    return target_sub_id, data


def _attempt_add_subtitle(
    val_arg,
    before_subs,
    subtitle_name,
    vlc_port,
    vlc_pass,
    extract_fn,
    fetch_fn,
):
    data, code = fetch_fn(
        "status.json",
        params={"command": "addsubtitle", "val": val_arg},
        vlc_port=vlc_port,
        vlc_pass=vlc_pass,
    )
    if code >= 400:
        return None, data, code
    target_sub_id, data = _detect_added_subtitle_track_id(
        before_subs=before_subs,
        initial_data=data,
        subtitle_name=subtitle_name,
        vlc_port=vlc_port,
        vlc_pass=vlc_pass,
        extract_fn=extract_fn,
        fetch_fn=fetch_fn,
    )
    return target_sub_id, data, code


def load_subtitle_file(path=None, vlc_port=None, vlc_pass=None):
    """Attach an allowlisted subtitle file to the media currently playing in VLC and select it immediately."""
    from server.vlc import (
        _apply_vlc_runtime_state,
        _clear_vlc_subtitle_override,
        _extract_vlc_subtitle_streams,
        _fetch_vlc_http,
        _record_vlc_command,
        _resolve_vlc_target,
        attach_vlc_end_action_metadata,
        attach_vlc_instance_metadata,
        vlc_event_broker,
    )

    raw_path = str(path or "").strip()
    if not raw_path:
        raise ValueError("Provide a subtitle file path.")

    real_file, _ = _resolve_safe_media_path(raw_path)
    if not os.path.isfile(real_file):
        raise FileNotFoundError(f"Subtitle file not found: {real_file}")

    _, ext = os.path.splitext(real_file)
    if ext.lower() not in SUBTITLE_EXTENSIONS:
        raise ValueError("Unsupported subtitle file format.")

    resolved_port, resolved_pass = _resolve_vlc_target(port=vlc_port, password=vlc_pass)
    status_data, status_code = _fetch_vlc_http("status.json", vlc_port=resolved_port, vlc_pass=resolved_pass)
    if status_code >= 400 or not isinstance(status_data, dict):
        return {"error": "There is no media playing in VLC.", "vlc_offline": True}, 409

    if str(status_data.get("state", "") or "").strip().lower() not in ("playing", "paused"):
        return {"error": "There is no media playing in VLC."}, 409

    before_subs = _extract_vlc_subtitle_streams(status_data)
    subtitle_name = os.path.basename(real_file)
    _clear_vlc_subtitle_override(resolved_port)

    # VLC 3.x Lua addsubtitle calls vlc.input.add_subtitle(val) -> vlc_path2uri(val), which expects a native path.
    # Fall back to file:/// URI if no new stream is detected (for VLC 4.x vlc.player.add_subtitle).
    target_sub_id, data, code = _attempt_add_subtitle(
        val_arg=real_file,
        before_subs=before_subs,
        subtitle_name=subtitle_name,
        vlc_port=resolved_port,
        vlc_pass=resolved_pass,
        extract_fn=_extract_vlc_subtitle_streams,
        fetch_fn=_fetch_vlc_http,
    )
    if code < 400 and target_sub_id is None:
        file_uri = pathlib.Path(real_file).as_uri()
        if file_uri != real_file:
            target_sub_id, data, code = _attempt_add_subtitle(
                val_arg=file_uri,
                before_subs=before_subs,
                subtitle_name=subtitle_name,
                vlc_port=resolved_port,
                vlc_pass=resolved_pass,
                extract_fn=_extract_vlc_subtitle_streams,
                fetch_fn=_fetch_vlc_http,
            )

    if code < 400:
        if target_sub_id is None:
            err_payload = {
                "error": f"VLC did not add subtitle track '{subtitle_name}'. Verify the subtitle file is valid and try again."
            }
            attach_vlc_instance_metadata(err_payload, vlc_port=resolved_port, http_reachable=True)
            attach_vlc_end_action_metadata(err_payload)
            return err_payload, 422

        sel_data, sel_code = _fetch_vlc_http(
            "status.json",
            params={"command": "subtitle_track", "val": str(target_sub_id)},
            vlc_port=resolved_port,
            vlc_pass=resolved_pass,
        )
        if sel_code < 400 and isinstance(sel_data, dict):
            data = sel_data
        if isinstance(data, dict):
            _mark_selected_subtitle_in_payload(data, target_sub_id, _extract_vlc_subtitle_streams)
            _record_vlc_command(resolved_port, {"command": "subtitle_track", "val": target_sub_id}, data=data)
            _apply_vlc_runtime_state(resolved_port, data)
            attach_vlc_instance_metadata(data, vlc_port=resolved_port, http_reachable=True)
            attach_vlc_end_action_metadata(data)
            data["loaded_subtitle"] = subtitle_name
            data["loaded_subtitle_track_id"] = target_sub_id
        vlc_event_broker.notify_command(resolved_port, resolved_pass)
    elif isinstance(data, dict):
        attach_vlc_instance_metadata(data, vlc_port=resolved_port, http_reachable=False)
        attach_vlc_end_action_metadata(data)

    return data, code
