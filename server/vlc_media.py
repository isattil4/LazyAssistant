# Native OS folder picker dialog, media directory browser, and VLC file/stream launcher.
import os
import pathlib
import shutil  # noqa: F401
import subprocess  # noqa: F401
import sys  # noqa: F401
import time  # noqa: F401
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
    get_allowed_media_folders_status,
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
from server.vlc_subtitles import (  # noqa: F401
    _find_current_playlist_uri,
    load_subtitle_file,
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
        _fetch_vlc_http,
        _resolve_vlc_target,
        arm_vlc_rate_reset,
        check_vlc_http_running,
        finalize_vlc_status_payload,
        launch_vlc,
    )
    from server.vlc_history import is_authorized_next_episode_path, note_opened_media_path

    resolved_port, resolved_pass = _resolve_vlc_target(port=vlc_port, password=vlc_pass)
    raw_path = str(path or "").strip()
    raw_url = str(url or "").strip()

    if raw_path:
        try:
            real_file, _ = _resolve_safe_media_path(raw_path)
        except PermissionError:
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
            data["opened_name"] = display_name
            data["opened_type"] = media_type

    return finalize_vlc_status_payload(
        data,
        code,
        resolved_port,
        resolved_pass,
        fetch_fn=_fetch_vlc_http,
        rate_check=(not enqueue),
        from_initial_command=(not enqueue),
        force_flush_history=True,
        allow_playlist_lookup=bool(raw_path),
        notify_sse=(code < 400),
    )
