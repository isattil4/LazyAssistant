# External VLC subtitle loading, track detection, and playlist URI reload fallback.
import html
import os
import pathlib
import urllib.parse

from server.vlc_library import SUBTITLE_EXTENSIONS, _resolve_safe_media_path


def _sleep_vlc_media(seconds):
    import server.vlc_media as _vlc_media

    _vlc_media.time.sleep(seconds)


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
        _sleep_vlc_media(interval)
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
    hint_infos = []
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

        from server.vlc_episodes import _episodes_compatible, _parse_episode_info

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
                        if _episodes_compatible(leaf_info, h_info):
                            return decoded_uri

    file_leaves = [html.unescape(u) for _, u in leaves if u.lower().startswith("file://")]
    if len(file_leaves) == 1:
        sole_uri = file_leaves[0]
        if not hints:
            return sole_uri
        from server.vlc_episodes import _episodes_compatible, _parse_episode_info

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
        _clear_vlc_subtitle_override,
        _extract_vlc_subtitle_streams,
        _fetch_vlc_http,
        _resolve_vlc_target,
        attach_vlc_end_action_metadata,
        attach_vlc_instance_metadata,
        finalize_vlc_status_payload,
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
            data["loaded_subtitle"] = subtitle_name
            data["loaded_subtitle_track_id"] = target_sub_id
        data, code = finalize_vlc_status_payload(
            data,
            code,
            resolved_port,
            resolved_pass,
            record_params={"command": "subtitle_track", "val": target_sub_id},
            rate_check=False,
            skip_history=True,
            attach_resume_and_next=False,
            notify_sse=True,
        )
    else:
        data, code = finalize_vlc_status_payload(
            data,
            code,
            resolved_port,
            resolved_pass,
            rate_check=False,
            skip_history=True,
            attach_resume_and_next=False,
            notify_sse=False,
        )

    return data, code
