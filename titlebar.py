"""Dark, neon-bordered native title bar on Windows 11 (no-op elsewhere)."""
import ctypes
import sys
import threading
import time

DWMWA_USE_IMMERSIVE_DARK_MODE = 20
DWMWA_BORDER_COLOR = 34
DWMWA_CAPTION_COLOR = 35
DWMWA_TEXT_COLOR = 36


def _rgb(r, g, b):
    return ctypes.c_uint(r | (g << 8) | (b << 16))  # COLORREF is 0x00BBGGRR


def _apply(hwnd):
    dwm = ctypes.windll.dwmapi
    for attr, val in (
        (DWMWA_USE_IMMERSIVE_DARK_MODE, ctypes.c_int(1)),
        (DWMWA_CAPTION_COLOR, _rgb(3, 5, 4)),
        (DWMWA_BORDER_COLOR, _rgb(0, 255, 136)),
        (DWMWA_TEXT_COLOR, _rgb(0, 255, 136)),
    ):
        # older Windows rejects 34-36; failure just keeps the default look
        dwm.DwmSetWindowAttribute(ctypes.c_void_p(hwnd), attr, ctypes.byref(val), ctypes.sizeof(val))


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
                try:
                    _apply(hwnd)
                except Exception:
                    pass
                return
            time.sleep(0.2)

    threading.Thread(target=worker, daemon=True).start()
