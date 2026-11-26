"""Dark, neon-bordered native title bar on Windows 11 (no-op elsewhere)."""
import ctypes
import re
import sys
import threading
import time

DWMWA_USE_IMMERSIVE_DARK_MODE = 20
DWMWA_BORDER_COLOR = 34
DWMWA_CAPTION_COLOR = 35
DWMWA_TEXT_COLOR = 36

_HEX_RE = re.compile(r"^#[0-9a-fA-F]{6}$")
_hwnd = None


def _rgb(r, g, b):
    return ctypes.c_uint(r | (g << 8) | (b << 16))  # COLORREF is 0x00BBGGRR


def _parse_hex(s):
    """'#RRGGBB' -> (r, g, b), anything else -> None."""
    if not isinstance(s, str) or not _HEX_RE.match(s):
        return None
    return int(s[1:3], 16), int(s[3:5], 16), int(s[5:7], 16)


def _set_attrs(hwnd, pairs):
    dwm = ctypes.windll.dwmapi
    for attr, val in pairs:
        # older Windows rejects 34-36; failure just keeps the default look
        dwm.DwmSetWindowAttribute(ctypes.c_void_p(hwnd), attr, ctypes.byref(val), ctypes.sizeof(val))


def _apply(hwnd):
    _set_attrs(hwnd, (
        (DWMWA_USE_IMMERSIVE_DARK_MODE, ctypes.c_int(1)),
        (DWMWA_CAPTION_COLOR, _rgb(5, 6, 10)),
        (DWMWA_BORDER_COLOR, _rgb(24, 28, 38)),
        (DWMWA_TEXT_COLOR, _rgb(246, 247, 251)),
    ))


def apply_theme(bg_hex, accent_hex):
    """Recolor the live title bar; invalid colors, no window yet or non-Windows are ignored."""
    bg, accent = _parse_hex(bg_hex), _parse_hex(accent_hex)
    if sys.platform != "win32" or not _hwnd or not bg or not accent:
        return
    try:
        lum = (0.299 * bg[0] + 0.587 * bg[1] + 0.114 * bg[2]) / 255.0
        is_dark = 0 if lum > 0.6 else 1
        txt = (15, 23, 42) if not is_dark else (246, 247, 251)
        _set_attrs(_hwnd, (
            (DWMWA_USE_IMMERSIVE_DARK_MODE, ctypes.c_int(is_dark)),
            (DWMWA_CAPTION_COLOR, _rgb(*bg)),
            (DWMWA_BORDER_COLOR, _rgb(*bg)),
            (DWMWA_TEXT_COLOR, _rgb(*txt)),
        ))
    except Exception:
        pass


def style_window(title, timeout=10.0):
    """Find the top-level window by its title (pywebview creates it async) and style it."""
    if sys.platform != "win32":
        return

    def worker():
        find = ctypes.windll.user32.FindWindowW
        find.restype = ctypes.c_void_p
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            hwnd = find(None, title)
            if hwnd:
                global _hwnd
                _hwnd = hwnd
                try:
                    _apply(hwnd)
                except Exception:
                    pass
                return
            time.sleep(0.2)

    threading.Thread(target=worker, daemon=True).start()
