# Static asset loader for the localhost PC companion web dashboard (PyInstaller + source-tree safe).
"""Static file loader for the localhost PC companion web dashboard."""
import html
import os
import sys
import threading

from server.web_helpers import compute_etag

STATIC_ASSET_MIME_TYPES = {
    "dashboard.css": "text/css; charset=utf-8",
    "dashboard.js": "application/javascript; charset=utf-8",
    "dashboard_clients.js": "application/javascript; charset=utf-8",
    "dashboard_diagnostics.js": "application/javascript; charset=utf-8",
    "dashboard_help.js": "application/javascript; charset=utf-8",
    "dashboard_modal_api.js": "application/javascript; charset=utf-8",
    "dashboard_qr.js": "application/javascript; charset=utf-8",
    "dashboard_render.js": "application/javascript; charset=utf-8",
    "dashboard_render_panels.js": "application/javascript; charset=utf-8",
    "dashboard_vlc.js": "application/javascript; charset=utf-8",
    "qrcode.min.js": "application/javascript; charset=utf-8",
    "app_icon.ico": "image/x-icon",
    "plus_jakarta_sans.ttf": "font/ttf",
    "jetbrains_mono.ttf": "font/ttf",
}

_BINARY_ASSET_EXTENSIONS = (".ico", ".ttf")

_FALLBACK_FAVICON_SVG = (
    '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">'
    '<rect width="64" height="64" rx="16" fill="#06b6d4"/>'
    "</svg>"
)


def resolve_static_dir():
    """Locate bundled server/static directory under source checkout or PyInstaller (_MEIPASS / exe dir)."""
    candidates = []
    meipass = getattr(sys, "_MEIPASS", None)
    if meipass:
        candidates.append(os.path.join(meipass, "server", "static"))
        candidates.append(os.path.join(meipass, "static"))
    if getattr(sys, "frozen", False):
        exe_dir = os.path.dirname(sys.executable)
        candidates.append(os.path.join(exe_dir, "server", "static"))
        candidates.append(os.path.join(exe_dir, "_internal", "server", "static"))
    candidates.append(os.path.join(os.path.dirname(os.path.abspath(__file__)), "static"))

    for path in candidates:
        if os.path.isdir(path):
            return path
    return os.path.join(os.path.dirname(os.path.abspath(__file__)), "static")


STATIC_DIR = resolve_static_dir()


def resolve_app_icon_path():
    """Locate app_icon.ico under source checkout or PyInstaller (_MEIPASS / exe dir)."""
    project_root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    candidates = []
    meipass = getattr(sys, "_MEIPASS", None)
    if meipass:
        candidates.append(os.path.join(meipass, "app_icon.ico"))
        candidates.append(os.path.join(meipass, "server", "static", "app_icon.ico"))
    if getattr(sys, "frozen", False):
        exe_dir = os.path.dirname(sys.executable)
        candidates.append(os.path.join(exe_dir, "app_icon.ico"))
        candidates.append(os.path.join(exe_dir, "_internal", "app_icon.ico"))
        candidates.append(os.path.join(exe_dir, "server", "static", "app_icon.ico"))
    candidates.append(os.path.join(project_root, "app_icon.ico"))
    candidates.append(os.path.join(STATIC_DIR, "app_icon.ico"))

    for path in candidates:
        if os.path.isfile(path):
            return path
    return None


_ASSET_CACHE_LOCK = threading.Lock()
_STATIC_ASSET_CACHE = {}
_FAVICON_CACHE = {"key": None, "data": None}


def _file_cache_key(path):
    try:
        st = os.stat(path)
        return (os.path.abspath(path), getattr(st, "st_mtime_ns", int(st.st_mtime * 1e9)), st.st_size)
    except OSError:
        return None


def load_favicon_bytes():
    """Load app_icon.ico bytes for /favicon.ico with mtime-aware caching and SVG fallback."""
    icon_path = resolve_app_icon_path()
    if icon_path:
        key = _file_cache_key(icon_path)
        if key is not None:
            with _ASSET_CACHE_LOCK:
                if _FAVICON_CACHE["key"] == key and _FAVICON_CACHE["data"] is not None:
                    return _FAVICON_CACHE["data"]
        try:
            with open(icon_path, "rb") as f:
                data = (f.read(), "image/x-icon")
            if key is not None:
                with _ASSET_CACHE_LOCK:
                    _FAVICON_CACHE["key"] = key
                    _FAVICON_CACHE["data"] = data
            return data
        except OSError:
            pass
    return _FALLBACK_FAVICON_SVG.encode("utf-8"), "image/svg+xml"


def load_static_asset_with_etag(filename):
    """Read an allowlisted static asset with mtime-aware caching, returning (content, mimetype, etag) or (None, None, None)."""
    clean_name = os.path.basename((filename or "").strip())
    if not clean_name or clean_name != (filename or "").strip():
        return None, None, None
    mimetype = STATIC_ASSET_MIME_TYPES.get(clean_name)
    if not mimetype:
        return None, None, None
    if clean_name == "app_icon.ico":
        full_path = resolve_app_icon_path()
        if not full_path:
            return None, None, None
    else:
        full_path = os.path.join(STATIC_DIR, clean_name)
        if not os.path.isfile(full_path):
            return None, None, None

    cache_key = _file_cache_key(full_path)
    if cache_key is not None:
        with _ASSET_CACHE_LOCK:
            cached = _STATIC_ASSET_CACHE.get(clean_name)
            if cached is not None and cached[0] == cache_key:
                return cached[1], cached[2], cached[3]

    if clean_name.lower().endswith(_BINARY_ASSET_EXTENSIONS):
        with open(full_path, "rb") as f:
            content = f.read()
    else:
        with open(full_path, "r", encoding="utf-8") as f:
            content = f.read()
    etag = compute_etag(content)
    if cache_key is not None:
        with _ASSET_CACHE_LOCK:
            _STATIC_ASSET_CACHE[clean_name] = (cache_key, content, mimetype, etag)
    return content, mimetype, etag


def load_static_asset(filename):
    """Read an allowlisted static asset file and return (content, mimetype) or (None, None)."""
    content, mimetype, _etag = load_static_asset_with_etag(filename)
    return content, mimetype


def clear_static_asset_cache():
    """Clear in-memory static asset and favicon caches (primarily for tests)."""
    with _ASSET_CACHE_LOCK:
        _STATIC_ASSET_CACHE.clear()
        _FAVICON_CACHE["key"] = None
        _FAVICON_CACHE["data"] = None


def _read_template(name, fallback=""):
    full_path = os.path.join(STATIC_DIR, name)
    try:
        with open(full_path, "r", encoding="utf-8") as f:
            return f.read()
    except OSError:
        return fallback


DASHBOARD_HTML_TEMPLATE = _read_template("dashboard.html", "")


def render_dashboard_html(csrf_token):
    template = _read_template("dashboard.html", DASHBOARD_HTML_TEMPLATE)
    return template.replace("__CSRF_TOKEN__", html.escape(csrf_token or "", quote=True))
