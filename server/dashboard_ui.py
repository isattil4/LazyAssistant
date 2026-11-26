# Static asset loader for the localhost PC companion web dashboard (PyInstaller + source-tree safe).
"""Static file loader for the localhost PC companion web dashboard."""
import html
import os
import sys

STATIC_ASSET_MIME_TYPES = {
    "dashboard.css": "text/css; charset=utf-8",
    "dashboard.js": "application/javascript; charset=utf-8",
    "qrcode.min.js": "application/javascript; charset=utf-8",
    "favicon.svg": "image/svg+xml",
}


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


def load_static_asset(filename):
    """Read an allowlisted static asset file from STATIC_DIR and return (content, mimetype) or (None, None)."""
    clean_name = os.path.basename((filename or "").strip())
    if not clean_name or clean_name != (filename or "").strip():
        return None, None
    mimetype = STATIC_ASSET_MIME_TYPES.get(clean_name)
    if not mimetype:
        return None, None
    full_path = os.path.join(STATIC_DIR, clean_name)
    if not os.path.isfile(full_path):
        return None, None
    with open(full_path, "r", encoding="utf-8") as f:
        return f.read(), mimetype


def _read_template(name, fallback=""):
    full_path = os.path.join(STATIC_DIR, name)
    try:
        with open(full_path, "r", encoding="utf-8") as f:
            return f.read()
    except OSError:
        return fallback


FAVICON_SVG = _read_template(
    "favicon.svg",
    '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64"><rect width="64" height="64" rx="16" fill="#06b6d4"/></svg>',
)

DASHBOARD_HTML_TEMPLATE = _read_template("dashboard.html", "")


def render_dashboard_html(csrf_token, initial_pin="", initial_token=""):
    template = _read_template("dashboard.html", DASHBOARD_HTML_TEMPLATE)
    return (
        template
        .replace("__CSRF_TOKEN__", html.escape(csrf_token or "", quote=True))
        .replace("__INITIAL_PIN__", html.escape(initial_pin or "", quote=True))
        .replace("__INITIAL_TOKEN__", html.escape(initial_token or "", quote=True))
    )
