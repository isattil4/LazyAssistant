# Natural episode ordering, media filename normalization, and next-episode detection helpers.
import html
import os
import re
import urllib.parse

from server.vlc_library import AUDIO_EXTENSIONS, MEDIA_EXTENSIONS, VIDEO_EXTENSIONS

PLAYABLE_EPISODE_EXTENSIONS = VIDEO_EXTENSIONS | AUDIO_EXTENSIONS

_IGNORED_MEDIA_NAMES = frozenset({
    "",
    "no media loaded",
    "no media playing",
    "active playback",
    "vlc media player",
})

_NATURAL_SPLIT_RE = re.compile(r"(\d+)")
_EPISODE_PATTERNS = (
    ("se", re.compile(r"(?:^|[.\s_\-\[\]()])(S(\d{1,3})E(\d{1,4}))(?:$|[.\s_\-\[\]()])", re.IGNORECASE)),
    ("nxn", re.compile(r"(?:^|[.\s_\-\[\]()])((\d{1,3})x(\d{1,4}))(?:$|[.\s_\-\[\]()])", re.IGNORECASE)),
    ("ep", re.compile(r"(?:^|[.\s_\-\[\]()])(E(?:p|pisode)?[.\s_-]*(\d{1,4}))(?:$|[.\s_\-\[\]()])", re.IGNORECASE)),
    ("part", re.compile(r"(?:^|[.\s_\-\[\]()])(Part[.\s_-]*(\d{1,3}))(?:$|[.\s_\-\[\]()])", re.IGNORECASE)),
)
_LEADING_NUM_RE = re.compile(r"^\d{1,4}(?:[.\s_\-]|$)")
_PREFIX_CLEAN_RE = re.compile(r"[\s._\-]+")
_BRACKET_TAGS_RE = re.compile(r"\[[^\]]*\]|\([^\)]*\)")
_MEDIA_EXTRA_TAGS_RE = re.compile(
    r"\b(?:1080p|720p|480p|2160p|4k|uhd|bluray|bdrip|brrip|webrip|web-dl|web|dvdrip|hdtv|x264|x265|hevc|h264|aac|ac3|dts|remux|repack|proper)\b",
    re.IGNORECASE,
)
_PERCENT_ENCODED_RE = re.compile(r"%[0-9A-Fa-f]{2}")


def _clean_stem_for_comparison(text):
    if not text:
        return ""
    cleaned = _BRACKET_TAGS_RE.sub(" ", str(text))
    cleaned = _MEDIA_EXTRA_TAGS_RE.sub(" ", cleaned)
    return _PREFIX_CLEAN_RE.sub(" ", cleaned).strip().lower()


def _normalize_reported_filename(raw_value):
    text = html.unescape(str(raw_value or "")).strip().strip('"').strip("'")
    if not text:
        return ""
    if text.lower().startswith("file://"):
        parsed = urllib.parse.urlparse(text)
        text = urllib.parse.unquote(parsed.path or "")
    elif _PERCENT_ENCODED_RE.search(text):
        text = urllib.parse.unquote(text)
    if "/" in text or "\\" in text:
        text = text.replace("\\", "/").rsplit("/", 1)[-1].strip()
    return text


def _norm_path_key(path):
    raw = str(path or "").strip()
    if not raw:
        return ""
    return os.path.normcase(os.path.realpath(raw))


def _has_media_extension(name):
    clean = _normalize_reported_filename(name)
    if not clean or clean.lower() in _IGNORED_MEDIA_NAMES:
        return False
    return os.path.splitext(clean)[1].lower() in MEDIA_EXTENSIONS


def natural_sort_key(filename):
    name = str(filename or "").strip()
    stem, ext = os.path.splitext(name)
    parts = [
        (0, int(tok)) if tok.isdigit() else (1, tok)
        for tok in _NATURAL_SPLIT_RE.split(stem.lower())
        if tok
    ]
    return (tuple(parts), ext.lower(), name.lower())


def _parse_episode_info(filename):
    stem, _ = os.path.splitext(str(filename or "").strip())
    for kind, pattern in _EPISODE_PATTERNS:
        m = pattern.search(stem)
        if not m:
            continue
        raw_token = m.group(1)
        prefix = _PREFIX_CLEAN_RE.sub(" ", stem[:m.start()]).strip().lower()
        subtitle = _clean_stem_for_comparison(stem[m.end():])
        if kind == "se":
            label = f"S{int(m.group(2)):02d}E{int(m.group(3)):02d}"
        elif kind == "nxn":
            label = f"{int(m.group(2))}x{int(m.group(3)):02d}"
        elif kind == "ep":
            label = f"Ep {int(m.group(2))}"
        else:
            label = f"Part {int(m.group(2))}"
        return {"kind": kind, "label": label, "prefix": prefix, "subtitle": subtitle, "raw": raw_token}
    return None


def extract_episode_label(filename):
    info = _parse_episode_info(filename)
    return info["label"] if info else ""


def _episodes_compatible(ep_a, ep_b):
    return bool(
        ep_a
        and ep_b
        and ep_a["label"] == ep_b["label"]
        and (not ep_a["prefix"] or not ep_b["prefix"] or ep_a["prefix"] == ep_b["prefix"])
    )


def _names_refer_to_same_media(name_a, name_b):
    norm_a = _normalize_reported_filename(name_a).lower()
    norm_b = _normalize_reported_filename(name_b).lower()
    if not norm_a or not norm_b or norm_a in _IGNORED_MEDIA_NAMES or norm_b in _IGNORED_MEDIA_NAMES:
        return False
    if norm_a == norm_b:
        return True
    stem_a = os.path.splitext(norm_a)[0].strip()
    stem_b = os.path.splitext(norm_b)[0].strip()
    if stem_a and stem_a == stem_b:
        return True
    clean_a = _clean_stem_for_comparison(stem_a)
    clean_b = _clean_stem_for_comparison(stem_b)
    if clean_a and clean_a == clean_b:
        return True
    ep_a = _parse_episode_info(norm_a)
    ep_b = _parse_episode_info(norm_b)
    if ep_a and ep_b:
        return _episodes_compatible(ep_a, ep_b)
    if ep_a and clean_b:
        return bool(ep_a.get("subtitle") and ep_a["subtitle"] == clean_b)
    if ep_b and clean_a:
        return bool(ep_b.get("subtitle") and ep_b["subtitle"] == clean_a)
    return False


def _is_path_for_media(cand_path, filename, title=""):
    """Verify that cand_path refers to the same media file as filename/title without cross-media bleed."""
    if not cand_path or not isinstance(cand_path, str):
        return False
    cand_base = _normalize_reported_filename(os.path.basename(cand_path))
    if not cand_base or cand_base.lower() in _IGNORED_MEDIA_NAMES:
        return False

    cand_ep = _parse_episode_info(cand_base)
    targets = []
    for raw_target in (filename, title):
        target_clean = _normalize_reported_filename(raw_target)
        if not target_clean or target_clean.lower() in _IGNORED_MEDIA_NAMES:
            continue
        target_ep = _parse_episode_info(target_clean)
        if cand_ep and target_ep and not _episodes_compatible(cand_ep, target_ep):
            return False
        targets.append(target_clean)

    if not targets:
        return False

    return any(_names_refer_to_same_media(cand_base, t) for t in targets)


def _looks_related_episode(curr_name, next_name):
    curr_info = _parse_episode_info(curr_name)
    next_info = _parse_episode_info(next_name)
    if curr_info and next_info:
        if curr_info["prefix"] and next_info["prefix"]:
            return curr_info["prefix"] == next_info["prefix"]
        return True
    curr_stem = os.path.splitext(curr_name)[0].strip().lower()
    next_stem = os.path.splitext(next_name)[0].strip().lower()
    if _LEADING_NUM_RE.match(curr_stem) and _LEADING_NUM_RE.match(next_stem):
        return True
    curr_skel = _NATURAL_SPLIT_RE.sub("#", curr_stem)
    next_skel = _NATURAL_SPLIT_RE.sub("#", next_stem)
    return "#" in curr_skel and curr_skel == next_skel


def find_next_episode(current_name_or_path, file_entries, current_path=None, reason="playing"):
    playable = []
    for entry in file_entries or []:
        if not isinstance(entry, dict) or entry.get("entry_type", "file") == "dir":
            continue
        name = str(entry.get("name") or "").strip()
        path = str(entry.get("path") or "").strip()
        if not name or not path:
            continue
        ext = os.path.splitext(name)[1].lower()
        if ext in PLAYABLE_EPISODE_EXTENSIONS:
            playable.append({"name": name, "path": path})

    if len(playable) < 2:
        return None
    playable.sort(key=lambda item: natural_sort_key(item["name"]))

    norm_curr_path = _norm_path_key(current_path)
    curr_basename = os.path.basename(str(current_name_or_path or "")).strip().lower()
    curr_idx = -1
    if norm_curr_path:
        for i, item in enumerate(playable):
            if _norm_path_key(item["path"]) == norm_curr_path:
                curr_idx = i
                break
    if curr_idx < 0 and curr_basename:
        for i, item in enumerate(playable):
            if item["name"].lower() == curr_basename:
                curr_idx = i
                break
    if curr_idx < 0 and curr_basename:
        hint_info = _parse_episode_info(curr_basename)
        if hint_info:
            for i, item in enumerate(playable):
                if _episodes_compatible(_parse_episode_info(item["name"]), hint_info):
                    curr_idx = i
                    break

    if curr_idx < 0 or curr_idx + 1 >= len(playable):
        return None

    curr_item = playable[curr_idx]
    next_item = playable[curr_idx + 1]
    if not _looks_related_episode(curr_item["name"], next_item["name"]):
        return None

    return {
        "name": next_item["name"],
        "path": next_item["path"],
        "episode_label": extract_episode_label(next_item["name"]),
        "after_name": curr_item["name"],
        "is_finished": reason == "finished",
    }


def _uri_to_local_path(uri):
    raw = html.unescape(str(uri or "")).strip().strip('"').strip("'")
    if not raw:
        return None
    if not raw.lower().startswith("file://"):
        if os.path.isabs(raw):
            return os.path.realpath(raw)
        return None
    parsed = urllib.parse.urlparse(raw)
    raw_path_component = parsed.path or ""
    if parsed.fragment:
        raw_path_component = f"{raw_path_component}#{parsed.fragment}"
    path_part = urllib.parse.unquote(raw_path_component)
    if parsed.netloc and re.match(r"^[A-Za-z][:|]$", parsed.netloc):
        path_part = f"{parsed.netloc[0]}:{path_part}"
    elif re.match(r"^/[A-Za-z][:|]", path_part):
        path_part = f"{path_part[1]}:{path_part[3:]}"
    elif parsed.netloc and parsed.netloc not in ("", "localhost"):
        path_part = f"//{parsed.netloc}{path_part}"
    if os.sep == "\\" and re.match(r"^[A-Za-z]:/", path_part):
        path_part = path_part.replace("/", "\\")
    return os.path.realpath(path_part) if path_part else None
