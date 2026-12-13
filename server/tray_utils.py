# Dependency checks, fallback/ICO icon rendering, and native OS clipboard/explorer utilities for the system tray.
import importlib
import importlib.util
import os
import subprocess

from server.config import OS_NAME, logger


def _preload_tray_freeze_hints():
    """Explicitly import dynamic pystray backends and Pillow plugins so PyInstaller bundles them."""
    try:
        import PIL  # noqa: F401
        import PIL.BmpImagePlugin  # noqa: F401
        import PIL.IcoImagePlugin  # noqa: F401
        import PIL.Image  # noqa: F401
        import PIL.ImageDraw  # noqa: F401
        import PIL.PngImagePlugin  # noqa: F401
        import pystray  # noqa: F401
        import pystray._base  # noqa: F401
        import pystray._util  # noqa: F401
    except Exception:
        pass

    if "windows" in OS_NAME:
        try:
            import pystray._util.win32  # noqa: F401
            import pystray._win32  # noqa: F401
        except Exception:
            pass
    elif "darwin" in OS_NAME:
        try:
            import pystray._darwin  # noqa: F401
        except Exception:
            pass
    else:
        for _linux_mod in ("pystray._appindicator", "pystray._xorg", "pystray._gtk"):
            try:
                importlib.import_module(_linux_mod)
            except Exception:
                pass


def _safe_find_spec(module_name):
    try:
        return importlib.util.find_spec(module_name) is not None
    except Exception:
        return False


def get_missing_tray_dependencies(os_name=None, find_spec_fn=_safe_find_spec):
    """Return missing pystray/Pillow packages or OS backend submodules."""
    missing = []
    has_pystray = find_spec_fn("pystray")
    has_pil = find_spec_fn("PIL")
    if not has_pystray:
        missing.append("pystray")
    if not has_pil:
        missing.append("PIL")

    plat = (OS_NAME if os_name is None else os_name).lower()
    if has_pystray and "windows" in plat:
        for mod in ("pystray._win32", "pystray._util.win32"):
            if not find_spec_fn(mod):
                missing.append(mod)
    if has_pil:
        for mod in ("PIL.Image", "PIL.ImageDraw", "PIL.IcoImagePlugin"):
            if not find_spec_fn(mod):
                missing.append(mod)
    return missing


def is_tray_dependencies_available(os_name=None, find_spec_fn=_safe_find_spec):
    """Return True if optional pystray, Pillow, and required platform backends are installed."""
    return len(get_missing_tray_dependencies(os_name=os_name, find_spec_fn=find_spec_fn)) == 0


def _create_fallback_tray_icon_image(size=64):
    """Fallback lightning-bolt icon rendered via Pillow if app_icon.ico is unavailable."""
    from PIL import Image, ImageDraw  # type: ignore

    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)

    radius = max(4, int(size * 0.25))
    bg = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    bg_draw = ImageDraw.Draw(bg)
    for y in range(size):
        ratio = y / max(1, size - 1)
        r = int(6 + (59 - 6) * ratio)
        g = int(182 + (130 - 182) * ratio)
        b = int(212 + (246 - 212) * ratio)
        bg_draw.line([(0, y), (size, y)], fill=(r, g, b, 255))

    mask = Image.new("L", (size, size), 0)
    mask_draw = ImageDraw.Draw(mask)
    mask_draw.rounded_rectangle([0, 0, size - 1, size - 1], radius=radius, fill=255)
    img.paste(bg, (0, 0), mask)

    s = size / 64.0
    bolt = [
        (36 * s, 12 * s),
        (18 * s, 36 * s),
        (31 * s, 36 * s),
        (28 * s, 52 * s),
        (46 * s, 28 * s),
        (33 * s, 28 * s),
    ]
    draw.polygon(bolt, fill=(255, 255, 255, 255))
    return img


def create_tray_icon_image(size=64, badge_color=None):
    """Load the Lazy Assistant system tray icon from app_icon.ico (with Pillow fallback)."""
    from PIL import Image, ImageDraw  # type: ignore

    from server.dashboard_ui import resolve_app_icon_path

    img = None
    icon_path = resolve_app_icon_path()
    if icon_path:
        try:
            with Image.open(icon_path) as ico_img:
                target_size = (size, size)
                ico_container = getattr(ico_img, "ico", None)
                if ico_container is not None and target_size in ico_container.sizes():
                    img = ico_container.getimage(target_size).convert("RGBA")
                else:
                    rgba = ico_img.convert("RGBA")
                    if rgba.size != target_size:
                        resampling = getattr(getattr(Image, "Resampling", Image), "LANCZOS", Image.BICUBIC)
                        img = rgba.resize(target_size, resampling)
                    else:
                        img = rgba.copy()
        except Exception as exc:
            logger.warning("[Tray] Could not load %s (%s); using fallback icon.", icon_path, exc)
            img = None

    if img is None:
        img = _create_fallback_tray_icon_image(size=size)

    if badge_color:
        draw = ImageDraw.Draw(img)
        dot_r = max(4, int(size * 0.14))
        pad = max(2, int(size * 0.05))
        cx, cy = size - dot_r - pad, size - dot_r - pad
        draw.ellipse(
            [cx - dot_r - 1, cy - dot_r - 1, cx + dot_r + 1, cy + dot_r + 1],
            fill=(15, 23, 42, 255),
        )
        draw.ellipse([cx - dot_r, cy - dot_r, cx + dot_r, cy + dot_r], fill=badge_color)

    return img


def copy_text_to_clipboard(text, os_name=None):
    """Copy plain text to the desktop clipboard using native OS tools without extra dependencies."""
    value = str(text or "")
    if not value:
        return False
    plat = (OS_NAME if os_name is None else os_name).lower()
    if "windows" in plat or (os_name is None and os.name == "nt"):
        candidates = (["clip"],)
    elif "darwin" in plat:
        candidates = (["pbcopy"],)
    else:
        candidates = (["wl-copy"], ["xclip", "-selection", "clipboard"], ["xsel", "--clipboard", "--input"])

    kwargs = {"input": value.encode("utf-8"), "stdout": subprocess.DEVNULL, "stderr": subprocess.DEVNULL, "timeout": 2.0}
    if "windows" in plat:
        kwargs["creationflags"] = getattr(subprocess, "CREATE_NO_WINDOW", 0x08000000)

    for cmd in candidates:
        try:
            res = subprocess.run(cmd, shell=False, **kwargs)
            if res.returncode == 0:
                return True
        except Exception:
            continue
    return False


def open_folder_in_file_manager(folder_path, os_name=None):
    """Open a local directory in the OS file explorer."""
    target = os.path.abspath(folder_path)
    os.makedirs(target, exist_ok=True)
    plat = (OS_NAME if os_name is None else os_name).lower()
    if ("windows" in plat or (os_name is None and os.name == "nt")) and hasattr(os, "startfile"):
        os.startfile(target)  # type: ignore[attr-defined]
        return True
    cmd = ["open", target] if "darwin" in plat else ["xdg-open", target]
    subprocess.Popen(cmd, shell=False, stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    return True
