# Static asset loader for the localhost PC companion web dashboard (PyInstaller + source-tree safe).
"""Static file loader for the localhost PC companion web dashboard."""
import html
import os
import sys

STATIC_ASSET_MIME_TYPES = {
    "dashboard.css": "text/css; charset=utf-8",
    "dashboard.js": "application/javascript; charset=utf-8",
    "dashboard_clients.js": "application/javascript; charset=utf-8",
    "dashboard_diagnostics.js": "application/javascript; charset=utf-8",
    "dashboard_help.js": "application/javascript; charset=utf-8",
    "dashboard_modal_api.js": "application/javascript; charset=utf-8",
    "dashboard_qr.js": "application/javascript; charset=utf-8",
    "dashboard_render.js": "application/javascript; charset=utf-8",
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


def load_favicon_bytes():
    """Load app_icon.ico bytes for /favicon.ico with SVG fallback if the .ico asset is absent."""
    icon_path = resolve_app_icon_path()
    if icon_path:
        try:
            with open(icon_path, "rb") as f:
                return f.read(), "image/x-icon"
        except OSError:
            pass
    return _FALLBACK_FAVICON_SVG.encode("utf-8"), "image/svg+xml"


def load_static_asset(filename):
    """Read an allowlisted static asset file and return (content, mimetype) or (None, None)."""
    clean_name = os.path.basename((filename or "").strip())
    if not clean_name or clean_name != (filename or "").strip():
        return None, None
    mimetype = STATIC_ASSET_MIME_TYPES.get(clean_name)
    if not mimetype:
        return None, None
    if clean_name == "app_icon.ico":
        icon_path = resolve_app_icon_path()
        if not icon_path:
            return None, None
        with open(icon_path, "rb") as f:
            return f.read(), mimetype
    full_path = os.path.join(STATIC_DIR, clean_name)
    if not os.path.isfile(full_path):
        return None, None
    if clean_name.lower().endswith(_BINARY_ASSET_EXTENSIONS):
        with open(full_path, "rb") as f:
            return f.read(), mimetype
    with open(full_path, "r", encoding="utf-8") as f:
        return f.read(), mimetype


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
