# Allowlisted media folder management, native OS folder picker, recent media history, and stream/file launcher.
import os
import pathlib
import shutil
import subprocess
import sys
import threading
import time
import urllib.parse

from server.config import (
    load_settings,
    logger,
    notify_web_subscribers,
    save_settings,
)

VIDEO_EXTENSIONS = frozenset({
    ".mp4", ".mkv", ".avi", ".mov", ".webm", ".wmv", ".m4v", ".ts", ".flv", ".mpg", ".mpeg", ".3gp", ".ogv",
})
AUDIO_EXTENSIONS = frozenset({
    ".mp3", ".flac", ".wav", ".aac", ".ogg", ".m4a", ".opus", ".wma", ".alac",
})
PLAYLIST_EXTENSIONS = frozenset({".m3u", ".m3u8", ".pls"})
SUBTITLE_EXTENSIONS = frozenset({".srt", ".ass", ".ssa", ".sub", ".vtt", ".idx", ".smi"})
MEDIA_EXTENSIONS = VIDEO_EXTENSIONS | AUDIO_EXTENSIONS | PLAYLIST_EXTENSIONS
BROWSEABLE_EXTENSIONS = MEDIA_EXTENSIONS | SUBTITLE_EXTENSIONS
ALLOWED_STREAM_SCHEMES = frozenset({"http", "https", "rtsp", "rtsps", "rtp", "udp", "mms", "mmsh"})
MAX_RECENT_MEDIA_ITEMS = 4


def classify_media_kind(ext):
    norm = str(ext or "").strip().lower()
    if norm and not norm.startswith("."):
        norm = f".{norm}"
    if norm in SUBTITLE_EXTENSIONS:
        return "subtitle"
    if norm in AUDIO_EXTENSIONS:
        return "audio"
    if norm in PLAYLIST_EXTENSIONS:
        return "playlist"
    if norm in VIDEO_EXTENSIONS:
        return "video"
    return "file"
_MEDIA_LIST_LOCK = threading.Lock()
_FOLDER_PICK_LOCK = threading.Lock()


def _path_match_keys(raw_path):
    cleaned = str(raw_path or "").strip().strip('"').strip("'")
    if not cleaned:
        return set()
    keys = {os.path.normcase(cleaned.rstrip("\\/") or cleaned)}
    for fn in (os.path.abspath, os.path.realpath):
        try:
            keys.add(os.path.normcase(fn(cleaned)))
        except Exception:
            pass
    return keys


def _normalize_unique_folder_paths(raw_items, exclude_key=None, existing_only=False):
    exclude_keys = set(exclude_key) if isinstance(exclude_key, (set, frozenset, list, tuple)) else ({exclude_key} if exclude_key else set())
    result = []
    seen = set()
    for item in raw_items or []:
        if not isinstance(item, str) or not item.strip():
            continue
        real_p = os.path.realpath(item.strip())
        norm_key = os.path.normcase(real_p)
        if exclude_keys and (norm_key in exclude_keys or bool(_path_match_keys(item) & exclude_keys)):
            continue
        if norm_key in seen:
            continue
        if existing_only and not os.path.isdir(real_p):
            continue
        seen.add(norm_key)
        result.append(real_p)
    return result, seen


def get_allowed_media_folders():
    st = load_settings()
    folders, _ = _normalize_unique_folder_paths(st.get("vlc_media_folders"), existing_only=True)
    return folders


def add_allowed_media_folder(raw_path):
    candidate = str(raw_path or "").strip().strip('"').strip("'")
    if not candidate:
        raise ValueError("Folder path cannot be empty.")
    real_p = os.path.realpath(candidate)
    if not os.path.isdir(real_p):
        raise ValueError(f"Directory does not exist on this PC: {candidate}")
    with _MEDIA_LIST_LOCK:
        st = load_settings()
        cleaned, seen = _normalize_unique_folder_paths(st.get("vlc_media_folders"))
        if os.path.normcase(real_p) not in seen:
            cleaned.append(real_p)
        st["vlc_media_folders"] = cleaned
        save_settings(st)
    notify_web_subscribers("vlc_folders_changed", {"folders": cleaned})
    return cleaned


def remove_allowed_media_folder(raw_path):
    candidate = str(raw_path or "").strip().strip('"').strip("'")
    if not candidate:
        return get_allowed_media_folders()
    exclude_keys = _path_match_keys(candidate)
    with _MEDIA_LIST_LOCK:
        st = load_settings()
        cleaned, _ = _normalize_unique_folder_paths(
            st.get("vlc_media_folders"),
            exclude_key=exclude_keys,
        )
        st["vlc_media_folders"] = cleaned
        save_settings(st)
    notify_web_subscribers("vlc_folders_changed", {"folders": cleaned})
    return cleaned


def _pick_folder_via_tk_subprocess(timeout_seconds=90):
    """Run tkinter.filedialog.askdirectory in a separate process so Tk runs on its own main thread."""
    if getattr(sys, "frozen", False):
        cmd = [sys.executable, "--pick-folder"]
    else:
        tk_script = (
            "import sys, tkinter as tk; from tkinter import filedialog; "
            "r = tk.Tk(); r.withdraw(); "
            "\ntry:\n r.attributes('-topmost', True); r.lift(); r.focus_force()\nexcept Exception:\n pass\n"
            "p = filedialog.askdirectory(parent=r, title='Select a media folder for Lazy Assistant', mustexist=True); "
            "\ntry:\n r.destroy()\nexcept Exception:\n pass\n"
            "p = str(p or '').strip(); "
            "sys.stdout.buffer.write(p.encode('utf-8')) if p else None; "
            "sys.exit(0 if p else 1)"
        )
        cmd = [sys.executable, "-c", tk_script]

    run_kwargs = {
        "stdin": subprocess.DEVNULL,
        "capture_output": True,
        "text": True,
        "encoding": "utf-8",
        "errors": "replace",
        "timeout": timeout_seconds,
    }
    if os.name == "nt":
        run_kwargs["creationflags"] = getattr(subprocess, "CREATE_NO_WINDOW", 0)

    proc = subprocess.run(cmd, **run_kwargs)
    if proc.returncode == 0:
        return (proc.stdout or "").strip() or None
    if proc.returncode == 1:
        return None
    err_detail = (proc.stderr or "").strip() or f"exit code {proc.returncode}"
    raise RuntimeError(f"Tk folder dialog unavailable ({err_detail})")


def pick_media_folder_dialog():
    """Open a native OS folder selection dialog on the PC and return the chosen folder path, or None if cancelled."""
    if not _FOLDER_PICK_LOCK.acquire(blocking=False):
        raise ValueError("A folder selection dialog is already open on this PC. Check your taskbar or Alt+Tab.")

    try:
        if sys.platform.startswith("win") or os.name == "nt":
            ps_script = (
                "$ErrorActionPreference = 'Stop'; "
                "try { [Console]::OutputEncoding = [System.Text.Encoding]::UTF8 } catch {}; "
                "Add-Type -AssemblyName System.Windows.Forms; "
                "Add-Type -AssemblyName System.Drawing; "
                "[System.Windows.Forms.Application]::SetUnhandledExceptionMode([System.Windows.Forms.UnhandledExceptionMode]::ThrowException); "
                "[System.Windows.Forms.Application]::EnableVisualStyles(); "
                "$owner = New-Object System.Windows.Forms.Form; "
                "$owner.Text = 'Lazy Assistant - Select Folder'; "
                "$owner.Size = New-Object System.Drawing.Size(1, 1); "
                "$owner.StartPosition = 'CenterScreen'; "
                "$owner.FormBorderStyle = 'FixedToolWindow'; "
                "$owner.ShowInTaskbar = $true; "
                "$owner.TopMost = $true; "
                "$owner.Opacity = 0.01; "
                "$script:chosenPath = $null; "
                "$owner.Add_Shown({ "
                "$this.Activate(); "
                "$this.BringToFront(); "
                "$dlg = New-Object System.Windows.Forms.FolderBrowserDialog; "
                "$dlg.Description = 'Select a media folder for Lazy Assistant'; "
                "$dlg.ShowNewFolderButton = $false; "
                "try { "
                "if ($dlg.ShowDialog($this) -eq [System.Windows.Forms.DialogResult]::OK) { $script:chosenPath = $dlg.SelectedPath } "
                "} finally { $dlg.Dispose(); $this.Close() } "
                "}); "
                "[System.Windows.Forms.Application]::Run($owner); "
                "$owner.Dispose(); "
                "if ($script:chosenPath) { [System.Console]::Out.Write($script:chosenPath) }"
            )
            ps_exe = shutil.which("powershell") or shutil.which("pwsh")
            if not ps_exe:
                sys_root = os.environ.get("SystemRoot", r"C:\Windows")
                candidate_ps = os.path.join(sys_root, "System32", "WindowsPowerShell", "v1.0", "powershell.exe")
                ps_exe = candidate_ps if os.path.exists(candidate_ps) else "powershell"
            create_no_window = getattr(subprocess, "CREATE_NO_WINDOW", 0)
            ps_err = None
            try:
                proc = subprocess.run(
                    [ps_exe, "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-STA", "-Command", ps_script],
                    stdin=subprocess.DEVNULL,
                    capture_output=True,
                    text=True,
                    encoding="utf-8",
                    errors="replace",
                    timeout=90,
                    creationflags=create_no_window,
                )
                if proc.returncode == 0:
                    chosen = (proc.stdout or "").strip()
                    return chosen or None
                ps_err = (proc.stderr or "").strip() or f"exit code {proc.returncode}"
                logger.warning("[VLC] PowerShell folder picker exited %s: %s", proc.returncode, ps_err)
            except FileNotFoundError as exc:
                ps_err = str(exc)
            except subprocess.TimeoutExpired:
                logger.warning("[VLC] PowerShell folder picker timed out after 90s.")
                return None
            except Exception as exc:
                ps_err = str(exc)
                logger.warning("[VLC] PowerShell folder picker failed: %s", exc)

            try:
                return _pick_folder_via_tk_subprocess(timeout_seconds=90)
            except subprocess.TimeoutExpired:
                return None
            except Exception as tk_exc:
                raise RuntimeError(
                    f"Native folder selection dialog is unavailable (PowerShell: {ps_err}; Tk: {tk_exc})"
                ) from tk_exc

        if sys.platform == "darwin":
            try:
                proc = subprocess.run(
                    ["osascript", "-e", 'POSIX path of (choose folder with prompt "Select a media folder for Lazy Assistant")'],
                    stdin=subprocess.DEVNULL,
                    capture_output=True,
                    text=True,
                    encoding="utf-8",
                    errors="replace",
                    timeout=90,
                )
                if proc.returncode == 0:
                    chosen = (proc.stdout or "").strip().rstrip("/")
                    return chosen or None
                if "user canceled" in (proc.stderr or "").lower():
                    return None
            except FileNotFoundError:
                pass
            except subprocess.TimeoutExpired:
                return None
            except Exception:
                pass
            try:
                return _pick_folder_via_tk_subprocess(timeout_seconds=90)
            except subprocess.TimeoutExpired:
                return None
            except Exception as exc:
                raise RuntimeError(f"Native folder selection dialog is unavailable: {exc}") from exc

        for cmd in (
            ["zenity", "--file-selection", "--directory", "--title=Select a media folder for Lazy Assistant"],
            ["kdialog", "--getexistingdirectory", os.path.expanduser("~"), "--title", "Select a media folder for Lazy Assistant"],
        ):
            try:
                proc = subprocess.run(
                    cmd,
                    stdin=subprocess.DEVNULL,
                    capture_output=True,
                    text=True,
                    encoding="utf-8",
                    errors="replace",
                    timeout=90,
                )
                if proc.returncode == 0:
                    chosen = (proc.stdout or "").strip()
                    return chosen or None
                if proc.returncode == 1:
                    return None
            except FileNotFoundError:
                continue
            except subprocess.TimeoutExpired:
                return None
            except Exception:
                continue

        if not (os.environ.get("DISPLAY") or os.environ.get("WAYLAND_DISPLAY")):
            raise RuntimeError("Native folder selection dialog is unavailable in a headless session.")

        try:
            return _pick_folder_via_tk_subprocess(timeout_seconds=90)
        except subprocess.TimeoutExpired:
            return None
        except Exception as exc:
            raise RuntimeError(f"Native folder selection dialog is unavailable: {exc}") from exc
    finally:
        _FOLDER_PICK_LOCK.release()


def _resolve_safe_media_path(raw_path, allowed_folders=None):
    """Canonicalize path and guarantee it sits strictly within an allowlisted PC folder."""
    raw_str = str(raw_path or "").strip()
    if not raw_str or "\x00" in raw_str:
        raise PermissionError("Invalid media path.")
    folders = allowed_folders if allowed_folders is not None else get_allowed_media_folders()
    if not folders:
        raise PermissionError("No media folders have been allowlisted in the PC Dashboard yet.")
    real_target = os.path.realpath(raw_str)
    for root in folders:
        real_root = os.path.realpath(root)
        try:
            if os.path.commonpath([real_target, real_root]) == real_root:
                return real_target, real_root
        except ValueError:
            continue
    raise PermissionError("Access denied: path is outside allowlisted PC media folders.")


def get_recent_media():
    st = load_settings()
    allowed = get_allowed_media_folders()
    raw = st.get("vlc_recent_media") or []
    result = []
    for item in raw:
        if not isinstance(item, dict):
            continue
        target = str(item.get("target", "") or "").strip()
        mtype = str(item.get("media_type", "") or "").strip().lower()
        if not target or mtype not in ("file", "stream"):
            continue
        if mtype == "file":
            try:
                real_t, _ = _resolve_safe_media_path(target, allowed_folders=allowed)
                if not os.path.isfile(real_t):
                    continue
                target = real_t
            except PermissionError:
                continue
        result.append(
            {
                "target": target,
                "name": str(item.get("name") or os.path.basename(target) or target),
                "media_type": mtype,
                "played_at": float(item.get("played_at") or 0),
            }
        )
    return result[:MAX_RECENT_MEDIA_ITEMS]


def record_recent_media(target, name, media_type):
    clean_target = str(target or "").strip()
    clean_type = str(media_type or "").strip().lower()
    if not clean_target or clean_type not in ("file", "stream"):
        return
    clean_name = str(name or "").strip() or (os.path.basename(clean_target) if clean_type == "file" else clean_target)
    with _MEDIA_LIST_LOCK:
        st = load_settings()
        existing = [item for item in (st.get("vlc_recent_media") or []) if isinstance(item, dict)]
        filtered = [
            item
            for item in existing
            if not (item.get("target") == clean_target and item.get("media_type") == clean_type)
        ]
        filtered.insert(
            0,
            {
                "target": clean_target,
                "name": clean_name,
                "media_type": clean_type,
                "played_at": time.time(),
            },
        )
        st["vlc_recent_media"] = filtered[:MAX_RECENT_MEDIA_ITEMS]
        save_settings(st)


def remove_recent_media(target=None, media_type=None, clear_all=False):
    clean_target = str(target or "").strip()
    clean_type = str(media_type or "").strip().lower()
    norm_target = os.path.normcase(os.path.realpath(clean_target)) if (clean_target and clean_type == "file") else ""
    with _MEDIA_LIST_LOCK:
        st = load_settings()
        if clear_all:
            st["vlc_recent_media"] = []
        elif clean_target:
            existing = [item for item in (st.get("vlc_recent_media") or []) if isinstance(item, dict)]
            kept = []
            for item in existing:
                item_target = str(item.get("target") or "").strip()
                item_type = str(item.get("media_type") or "").strip().lower()
                type_matches = (not clean_type) or (item_type == clean_type)
                exact_match = item_target == clean_target
                file_match = bool(
                    norm_target
                    and item_type == "file"
                    and os.path.normcase(os.path.realpath(item_target)) == norm_target
                )
                if type_matches and (exact_match or file_match):
                    continue
                kept.append(item)
            st["vlc_recent_media"] = kept[:MAX_RECENT_MEDIA_ITEMS]
        save_settings(st)
    return get_recent_media()


def normalize_stream_url(raw_url):
    url = str(raw_url or "").strip()
    if not url or any(c in url for c in ("\r", "\n", "\x00")):
        raise ValueError("Invalid stream URL.")
    parsed = urllib.parse.urlparse(url)
    scheme = (parsed.scheme or "").lower()
    if scheme not in ALLOWED_STREAM_SCHEMES or not parsed.netloc:
        raise ValueError("Only http(s), rtsp, rtp, udp, and mms stream URLs are allowed.")
    return url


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
                    dirs.append(
                        {
                            "name": entry.name,
                            "path": os.path.realpath(entry.path),
                            "entry_type": "dir",
                            "media_kind": "dir",
                            "size_bytes": 0,
                            "extension": "",
                        }
                    )
                elif entry.is_file(follow_symlinks=False):
                    _, ext = os.path.splitext(entry.name)
                    ext_lower = ext.lower()
                    if ext_lower in BROWSEABLE_EXTENSIONS:
                        st_info = entry.stat(follow_symlinks=False)
                        files.append(
                            {
                                "name": entry.name,
                                "path": os.path.realpath(entry.path),
                                "entry_type": "file",
                                "media_kind": classify_media_kind(ext_lower),
                                "size_bytes": int(st_info.st_size),
                                "extension": ext_lower.lstrip("."),
                            }
                        )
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


def load_subtitle_file(path=None, vlc_port=None, vlc_pass=None):
    """Attach an allowlisted subtitle file to the media currently playing in VLC."""
    from server.vlc import (
        _apply_vlc_runtime_state,
        _fetch_vlc_http,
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
    status_data, status_code = _fetch_vlc_http(
        "status.json",
        vlc_port=resolved_port,
        vlc_pass=resolved_pass,
    )
    if status_code >= 400 or not isinstance(status_data, dict):
        return {"error": "There is no media playing in VLC.", "vlc_offline": True}, 409

    vlc_state = str(status_data.get("state", "") or "").strip().lower()
    if vlc_state not in ("playing", "paused"):
        return {"error": "There is no media playing in VLC."}, 409

    subtitle_uri = pathlib.Path(real_file).as_uri()
    data, code = _fetch_vlc_http(
        "status.json",
        params={"command": "addsubtitle", "val": subtitle_uri},
        vlc_port=resolved_port,
        vlc_pass=resolved_pass,
    )

    if code < 400:
        refreshed, refreshed_code = _fetch_vlc_http(
            "status.json",
            vlc_port=resolved_port,
            vlc_pass=resolved_pass,
        )
        if refreshed_code < 400 and isinstance(refreshed, dict):
            data = refreshed
        if isinstance(data, dict):
            _apply_vlc_runtime_state(resolved_port, data)
            attach_vlc_instance_metadata(data, vlc_port=resolved_port, http_reachable=True)
            attach_vlc_end_action_metadata(data)
            data["loaded_subtitle"] = os.path.basename(real_file)
        vlc_event_broker.notify_command(resolved_port, resolved_pass)
    elif isinstance(data, dict):
        attach_vlc_instance_metadata(data, vlc_port=resolved_port, http_reachable=False)
        attach_vlc_end_action_metadata(data)

    return data, code
