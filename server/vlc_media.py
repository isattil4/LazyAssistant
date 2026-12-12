# Native OS folder picker dialog, media directory browser, VLC file/stream launcher, and external subtitle loader.
import html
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


def browse_allowed_media(folder_path=None, vlc_port=8080):
    from server.vlc import check_vlc_installed
    from server.vlc_history import annotate_browse_entries_and_next, natural_sort_key

    allowed = get_allowed_media_folders()
    recent = get_recent_media()
    vlc_installed = check_vlc_installed()
    folder_summaries = [{"name": os.path.basename(p) or p, "path": p} for p in allowed]

    if not folder_path or not str(folder_path).strip():
        annotate_browse_entries_and_next(None, [], recent, vlc_port=vlc_port or 8080)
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

    dirs.sort(key=lambda d: natural_sort_key(d["name"]))
    files.sort(key=lambda f: natural_sort_key(f["name"]))
    next_episode = annotate_browse_entries_and_next(real_dir, files, recent, vlc_port=vlc_port or 8080)

    payload = {
        "current_folder": real_dir,
        "root_folder": matched_root,
        "parent_folder": parent_folder,
        "folders": folder_summaries,
        "entries": dirs + files,
        "recent": recent,
        "vlc_installed": vlc_installed,
    }
    if next_episode is not None:
        payload["next_episode"] = next_episode
    return payload


def open_media_or_stream(path=None, url=None, enqueue=False, vlc_port=None, vlc_pass=None):
    """Play or enqueue an allowlisted PC media file or safe stream URL in VLC (auto-launching VLC if needed)."""
    from server.vlc import (
        _apply_vlc_runtime_state,
        _fetch_vlc_http,
        _resolve_vlc_target,
        arm_vlc_rate_reset,
        attach_vlc_end_action_metadata,
        attach_vlc_instance_metadata,
        check_vlc_http_running,
        ensure_vlc_normal_rate,
        launch_vlc,
        vlc_event_broker,
    )

    resolved_port, resolved_pass = _resolve_vlc_target(port=vlc_port, password=vlc_pass)
    raw_path = str(path or "").strip()
    raw_url = str(url or "").strip()

    if raw_path:
        try:
            real_file, _ = _resolve_safe_media_path(raw_path)
        except PermissionError:
            from server.vlc_history import is_authorized_next_episode_path

            if not is_authorized_next_episode_path(raw_path):
                raise
            real_file = os.path.realpath(raw_path)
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

    from server.vlc_history import (
        attach_resume_and_next_metadata,
        note_opened_media_path,
        record_watch_progress,
    )

    if not enqueue:
        note_opened_media_path(resolved_port, real_file if raw_path else None, display_name)
        arm_vlc_rate_reset(resolved_port)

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
            if not enqueue:
                data = ensure_vlc_normal_rate(
                    resolved_port,
                    resolved_pass,
                    data,
                    fetch_fn=_fetch_vlc_http,
                    from_initial_command=True,
                )
            _apply_vlc_runtime_state(resolved_port, data)
            attach_vlc_instance_metadata(data, vlc_port=resolved_port, http_reachable=True)
            attach_vlc_end_action_metadata(data)
            record_watch_progress(resolved_port, data, force_flush=True)
            attach_resume_and_next_metadata(
                data,
                vlc_port=resolved_port,
                http_reachable=True,
                vlc_pass=resolved_pass,
                fetch_fn=_fetch_vlc_http,
                allow_playlist_lookup=bool(raw_path),
            )
            data["opened_name"] = display_name
            data["opened_type"] = media_type
        vlc_event_broker.notify_command(resolved_port, resolved_pass)
    elif isinstance(data, dict):
        attach_vlc_instance_metadata(data, vlc_port=resolved_port, http_reachable=False)
        attach_vlc_end_action_metadata(data)
        attach_resume_and_next_metadata(data, vlc_port=resolved_port, http_reachable=False)

    return data, code


def _find_newly_loaded_subtitle_id(after_subs, before_subs, subtitle_name, allow_changed_or_selected=False):
    if not after_subs:
        return None
    before_ids = {s["id"] for s in before_subs}
    before_keys = {s["key"] for s in before_subs}
    new_streams = [
        s for s in after_subs
        if s["id"] not in before_ids or s["key"] not in before_keys
    ]
    stem = os.path.splitext(subtitle_name)[0].lower()
    name_lower = subtitle_name.lower()

    if new_streams:
        for s in reversed(new_streams):
            desc = (s.get("description") or "").lower()
            lang = (s.get("language") or "").lower()
            if name_lower in desc or (stem and stem in desc) or (stem and stem in lang):
                return s["id"]
        return new_streams[-1]["id"]

    if not allow_changed_or_selected:
        return None

    before_by_id = {s["id"]: s for s in before_subs}
    for s in reversed(after_subs):
        prev = before_by_id.get(s["id"])
        if prev is None or (s.get("description"), s.get("language")) != (prev.get("description"), prev.get("language")):
            return s["id"]
        desc = (s.get("description") or "").lower()
        lang = (s.get("language") or "").lower()
        if name_lower in desc or (stem and stem in desc) or (stem and stem in lang):
            return s["id"]
    return None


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
    retries=8,
    interval=0.10,
    allow_changed_or_selected=False,
):
    data = initial_data
    target_sub_id = _find_newly_loaded_subtitle_id(
        extract_fn(data), before_subs, subtitle_name, allow_changed_or_selected=allow_changed_or_selected
    )
    if target_sub_id is not None:
        return target_sub_id, data

    for _ in range(retries):
        time.sleep(interval)
        refreshed, refreshed_code = fetch_fn("status.json", vlc_port=vlc_port, vlc_pass=vlc_pass)
        if refreshed_code >= 400 or not isinstance(refreshed, dict):
            break
        data = refreshed
        target_sub_id = _find_newly_loaded_subtitle_id(
            extract_fn(data), before_subs, subtitle_name, allow_changed_or_selected=allow_changed_or_selected
        )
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


def _subtitle_add_candidates(real_file):
    candidates = [real_file]
    fwd_file = real_file.replace("\\", "/")
    if fwd_file not in candidates:
        candidates.append(fwd_file)
    file_uri = pathlib.Path(real_file).as_uri()
    if file_uri not in candidates:
        candidates.append(file_uri)
    return candidates


def _is_playlist_node_current(playlist_node):
    if not isinstance(playlist_node, dict) or "current" not in playlist_node:
        return False
    val = playlist_node.get("current")
    if val is False or val == 0:
        return False
    if isinstance(val, str) and val.strip().lower() in ("false", "0", "no"):
        return False
    return True


def _find_current_playlist_uri(playlist_node, filename="", title=""):
    if not isinstance(playlist_node, dict):
        return None
    if _is_playlist_node_current(playlist_node) and playlist_node.get("uri"):
        return str(playlist_node["uri"])

    leaves = []

    def _walk(node):
        if not isinstance(node, dict):
            return None
        if _is_playlist_node_current(node) and node.get("uri"):
            return str(node["uri"])
        uri = node.get("uri")
        if uri:
            leaves.append((str(node.get("name") or "").strip(), str(uri)))
        for child in node.get("children") or []:
            hit = _walk(child)
            if hit:
                return hit
        return None

    direct = _walk(playlist_node)
    if direct:
        return direct
    if not leaves:
        return None

    hints = {html.unescape(str(h or "")).strip().lower() for h in (filename, title) if str(h or "").strip()}
    if hints:
        for leaf_name, leaf_uri in leaves:
            decoded_name = html.unescape(leaf_name).strip()
            if decoded_name.lower() in hints:
                return html.unescape(leaf_uri)
            decoded_uri = html.unescape(leaf_uri)
            parsed_path = urllib.parse.unquote(urllib.parse.urlparse(decoded_uri).path or "")
            leaf_base = os.path.basename(parsed_path.replace("\\", "/")).strip().lower()
            if leaf_base and leaf_base in hints:
                return decoded_uri

        from server.vlc_history import _parse_episode_info

        hint_infos = [info for info in (_parse_episode_info(h) for h in hints) if info]
        if hint_infos:
            for leaf_name, leaf_uri in leaves:
                decoded_uri = html.unescape(leaf_uri)
                parsed_path = urllib.parse.unquote(urllib.parse.urlparse(decoded_uri).path or "")
                leaf_base = os.path.basename(parsed_path.replace("\\", "/")).strip()
                for cand_text in (leaf_base, html.unescape(leaf_name).strip()):
                    leaf_info = _parse_episode_info(cand_text) if cand_text else None
                    if not leaf_info:
                        continue
                    for h_info in hint_infos:
                        if leaf_info["label"] == h_info["label"] and (
                            not leaf_info["prefix"]
                            or not h_info["prefix"]
                            or leaf_info["prefix"] == h_info["prefix"]
                        ):
                            return decoded_uri

    file_leaves = [html.unescape(u) for _, u in leaves if u.lower().startswith("file://")]
    if len(file_leaves) == 1:
        sole_uri = file_leaves[0]
        if not hints:
            return sole_uri
        from server.vlc_history import _parse_episode_info, _episodes_compatible

        parsed_p = urllib.parse.unquote(urllib.parse.urlparse(sole_uri).path or "")
        sole_base = os.path.basename(parsed_p.replace("\\", "/")).strip()
        sole_ep = _parse_episode_info(sole_base) if sole_base else None
        if sole_ep and hint_infos:
            if not any(_episodes_compatible(sole_ep, h_info) for h_info in hint_infos):
                return None
        return sole_uri
    return None


def _reload_current_media_with_subtitle(
    real_file,
    status_data,
    before_subs,
    subtitle_name,
    vlc_port,
    vlc_pass,
    extract_fn,
    fetch_fn,
):
    playlist_data, pl_code = fetch_fn("playlist.json", vlc_port=vlc_port, vlc_pass=vlc_pass)
    if pl_code >= 400 or not isinstance(playlist_data, dict):
        return None, status_data, 200
    current_uri = _find_current_playlist_uri(playlist_data)
    if not current_uri:
        return None, status_data, 200

    try:
        saved_time = max(0, int(float(status_data.get("time", 0) or 0)))
    except Exception:
        saved_time = 0
    was_paused = str(status_data.get("state", "") or "").strip().lower() == "paused"
    opts = [f"sub-file={real_file}"]
    if saved_time > 0:
        opts.append(f"start-time={saved_time}")

    data, code = fetch_fn(
        "status.json",
        params={"command": "in_play", "input": current_uri, "option": opts},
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
        retries=12,
        interval=0.10,
        allow_changed_or_selected=True,
    )
    if target_sub_id is not None and was_paused:
        paused_data, paused_code = fetch_fn(
            "status.json",
            params={"command": "pl_forcepause"},
            vlc_port=vlc_port,
            vlc_pass=vlc_pass,
        )
        if paused_code < 400 and isinstance(paused_data, dict):
            data = paused_data
    return target_sub_id, data, code


def load_subtitle_file(path=None, vlc_port=None, vlc_pass=None):
    """Attach an allowlisted subtitle file to the media currently playing in VLC and select it immediately."""
    from server.config import logger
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

    target_sub_id = None
    data = status_data
    code = 200
    for val_arg in _subtitle_add_candidates(real_file):
        target_sub_id, data, code = _attempt_add_subtitle(
            val_arg=val_arg,
            before_subs=before_subs,
            subtitle_name=subtitle_name,
            vlc_port=resolved_port,
            vlc_pass=resolved_pass,
            extract_fn=_extract_vlc_subtitle_streams,
            fetch_fn=_fetch_vlc_http,
        )
        if code >= 400 or target_sub_id is not None:
            break

    if code < 400 and target_sub_id is None:
        target_sub_id, data, code = _reload_current_media_with_subtitle(
            real_file=real_file,
            status_data=status_data,
            before_subs=before_subs,
            subtitle_name=subtitle_name,
            vlc_port=resolved_port,
            vlc_pass=resolved_pass,
            extract_fn=_extract_vlc_subtitle_streams,
            fetch_fn=_fetch_vlc_http,
        )

    if code < 400:
        if target_sub_id is None:
            logger.warning("[VLC Subtitle] Failed to load subtitle '%s' into VLC on port %s", subtitle_name, resolved_port)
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
