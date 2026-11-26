import json
import os
from pathlib import Path
import re
import sys
import threading
import time
import urllib.parse
import uuid

from PIL import Image, ImageDraw
import pystray
import webview

import titlebar

if sys.platform == "win32":
    import ctypes
    from ctypes import wintypes
    import winreg
else:
    ctypes = None
    wintypes = None
    winreg = None

RUN_KEY_PATH = r"Software\Microsoft\Windows\CurrentVersion\Run"
RUN_VALUE_NAME = "VDM"

DOWNLOAD_EXTENSIONS = (
    ".zip", ".rar", ".7z", ".exe", ".msi", ".iso", ".pdf",
    ".mp4", ".mkv", ".webm", ".mov", ".avi",
    ".mp3", ".m4a", ".flac", ".wav",
    ".apk", ".dmg",
)

MEDIA_HOSTS = (
    "youtube.com",
    "youtu.be",
    "vimeo.com",
    "x.com",
    "twitter.com",
    "instagram.com",
    "tiktok.com",
    "twitch.tv",
    "dailymotion.com",
    "facebook.com",
    "reddit.com",
    "soundcloud.com",
    "bilibili.com",
)

CF_UNICODETEXT = 13
TH32CS_SNAPPROCESS = 0x00000002
_CLIPBOARD_BUSY = object()
_MAX_CLIPBOARD_BYTES = 65536
_MAX_OFFERS = 5

if sys.platform == "win32":
    INVALID_HANDLE_VALUE = ctypes.c_void_p(-1).value

    class _PROCESSENTRY32W(ctypes.Structure):
        _fields_ = [
            ("dwSize", wintypes.DWORD),
            ("cntUsage", wintypes.DWORD),
            ("th32ProcessID", wintypes.DWORD),
            ("th32DefaultHeapID", ctypes.c_size_t),
            ("th32ModuleID", wintypes.DWORD),
            ("cntThreads", wintypes.DWORD),
            ("th32ParentProcessID", wintypes.DWORD),
            ("pcPriClassBase", wintypes.LONG),
            ("dwFlags", wintypes.DWORD),
            ("szExeFile", wintypes.WCHAR * 260),
        ]

    _user32 = ctypes.WinDLL("user32", use_last_error=True)
    _kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)

    _user32.GetClipboardSequenceNumber.argtypes = []
    _user32.GetClipboardSequenceNumber.restype = wintypes.DWORD

    _user32.IsClipboardFormatAvailable.argtypes = [wintypes.UINT]
    _user32.IsClipboardFormatAvailable.restype = wintypes.BOOL

    _user32.OpenClipboard.argtypes = [wintypes.HWND]
    _user32.OpenClipboard.restype = wintypes.BOOL

    _user32.CloseClipboard.argtypes = []
    _user32.CloseClipboard.restype = wintypes.BOOL

    _user32.GetClipboardData.argtypes = [wintypes.UINT]
    _user32.GetClipboardData.restype = wintypes.HANDLE

    _user32.GetClipboardOwner.argtypes = []
    _user32.GetClipboardOwner.restype = wintypes.HWND

    _user32.GetWindowThreadProcessId.argtypes = [
        wintypes.HWND,
        ctypes.POINTER(wintypes.DWORD),
    ]
    _user32.GetWindowThreadProcessId.restype = wintypes.DWORD

    _kernel32.GlobalLock.argtypes = [wintypes.HGLOBAL]
    _kernel32.GlobalLock.restype = ctypes.c_void_p

    _kernel32.GlobalUnlock.argtypes = [wintypes.HGLOBAL]
    _kernel32.GlobalUnlock.restype = wintypes.BOOL

    _kernel32.GlobalSize.argtypes = [wintypes.HGLOBAL]
    _kernel32.GlobalSize.restype = ctypes.c_size_t

    _kernel32.CreateToolhelp32Snapshot.argtypes = [wintypes.DWORD, wintypes.DWORD]
    _kernel32.CreateToolhelp32Snapshot.restype = wintypes.HANDLE

    _kernel32.Process32FirstW.argtypes = [
        wintypes.HANDLE,
        ctypes.POINTER(_PROCESSENTRY32W),
    ]
    _kernel32.Process32FirstW.restype = wintypes.BOOL

    _kernel32.Process32NextW.argtypes = [
        wintypes.HANDLE,
        ctypes.POINTER(_PROCESSENTRY32W),
    ]
    _kernel32.Process32NextW.restype = wintypes.BOOL

    _kernel32.CloseHandle.argtypes = [wintypes.HANDLE]
    _kernel32.CloseHandle.restype = wintypes.BOOL
else:
    INVALID_HANDLE_VALUE = -1
    _user32 = None
    _kernel32 = None


def create_tray_icon_image(static_dir=None):
    if static_dir is not None:
        logo_path = Path(static_dir) / "logo.png"
        if logo_path.is_file():
            try:
                with Image.open(logo_path) as im:
                    return im.convert("RGBA").resize((64, 64), Image.Resampling.LANCZOS)
            except Exception:
                pass
    img = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)
    draw.rounded_rectangle(
        [2, 2, 61, 61],
        radius=14,
        fill=(12, 12, 16, 255),
        outline=(225, 29, 72, 255),
        width=2,
    )
    draw.polygon([(22, 18), (48, 32), (22, 46)], fill=(225, 29, 72, 255))
    return img


def build_startup_command(server_file):
    if getattr(sys, "frozen", False):
        exe_path = str(Path(sys.executable).resolve())
        return f'"{exe_path}" --minimized'
    pythonw = Path(sys.executable).resolve().with_name("pythonw.exe")
    server_path = Path(server_file).resolve()
    return f'"{pythonw}" "{server_path}" --minimized'


def set_start_with_windows(enabled, server_file):
    if winreg is None:
        return
    if enabled:
        cmd = build_startup_command(server_file)
        with winreg.CreateKeyEx(
            winreg.HKEY_CURRENT_USER, RUN_KEY_PATH, 0, winreg.KEY_SET_VALUE
        ) as key:
            winreg.SetValueEx(key, RUN_VALUE_NAME, 0, winreg.REG_SZ, cmd)
    else:
        try:
            with winreg.OpenKey(
                winreg.HKEY_CURRENT_USER, RUN_KEY_PATH, 0, winreg.KEY_SET_VALUE
            ) as key:
                winreg.DeleteValue(key, RUN_VALUE_NAME)
        except FileNotFoundError:
            pass


def is_downloadable_url(url):
    parsed = urllib.parse.urlsplit(url)
    path = urllib.parse.unquote(parsed.path or "").lower()
    if any(path.endswith(ext) for ext in DOWNLOAD_EXTENSIONS):
        return True
    host = (parsed.hostname or "").lower().rstrip(".")
    if host and any(host == d or host.endswith("." + d) for d in MEDIA_HOSTS):
        return True
    return False


def _is_descendant_pid(pid, ancestor_pid):
    if _kernel32 is None or not pid:
        return False
    snap = _kernel32.CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0)
    if not snap or snap == INVALID_HANDLE_VALUE:
        return False
    parents = {}
    try:
        entry = _PROCESSENTRY32W()
        entry.dwSize = ctypes.sizeof(_PROCESSENTRY32W)
        if _kernel32.Process32FirstW(snap, ctypes.byref(entry)):
            while True:
                parents[entry.th32ProcessID] = entry.th32ParentProcessID
                if not _kernel32.Process32NextW(snap, ctypes.byref(entry)):
                    break
    finally:
        _kernel32.CloseHandle(snap)

    cur = pid
    for _ in range(8):
        parent = parents.get(cur)
        if not parent or parent == cur:
            return False
        if parent == ancestor_pid:
            return True
        cur = parent
    return False


def _is_own_clipboard_owner():
    if _user32 is None:
        return False
    hwnd = _user32.GetClipboardOwner()
    if not hwnd:
        return False
    pid = wintypes.DWORD(0)
    _user32.GetWindowThreadProcessId(hwnd, ctypes.byref(pid))
    owner_pid = pid.value
    if not owner_pid:
        return False
    my_pid = os.getpid()
    if owner_pid == my_pid:
        return True
    return _is_descendant_pid(owner_pid, my_pid)


def _read_clipboard_text():
    if _user32 is None or _kernel32 is None:
        return None
    if not _user32.IsClipboardFormatAvailable(CF_UNICODETEXT):
        return None
    if not _user32.OpenClipboard(None):
        return _CLIPBOARD_BUSY
    try:
        handle = _user32.GetClipboardData(CF_UNICODETEXT)
        if not handle:
            return None
        size = _kernel32.GlobalSize(handle)
        if size == 0 or size > _MAX_CLIPBOARD_BYTES:
            return None
        ptr = _kernel32.GlobalLock(handle)
        if not ptr:
            return None
        try:
            return ctypes.wstring_at(ptr)
        finally:
            _kernel32.GlobalUnlock(handle)
    finally:
        _user32.CloseClipboard()


class BrowserApi:
    """Exposed to untrusted pages in VDM Tarayıcı; helpers stay underscore-prefixed."""

    def __init__(self, controller):
        self._controller = controller
        self._dialog_lock = threading.Lock()

    def download(self, url, page_url=None, page_title=None):
        valid_url = self._controller._validate_url(url)
        if not valid_url:
            return {"ok": False, "error": "Geçersiz bağlantı."}

        referer = None
        if page_url is not None and page_url != "":
            if not isinstance(page_url, str) or len(page_url) > 4096:
                return {"ok": False, "error": "Geçersiz sayfa bağlantısı."}
            referer = self._controller._validate_url(page_url)

        clean_title = None
        if isinstance(page_title, str) and page_title.strip():
            clean_title = re.sub(r"[\x00-\x1f\x7f]", "", page_title).strip()[:300]

        win = self._controller._get_browser_window()
        if win is None:
            return {"ok": False, "error": "Tarayıcı penceresi kapalı."}

        if not self._dialog_lock.acquire(blocking=False):
            return {"ok": False, "error": "Onay penceresi zaten açık."}
        try:
            confirmed = bool(
                win.create_confirmation_dialog(
                    "VDM",
                    "Bu dosya indirilsin mi?\n" + valid_url,
                )
            )
        except Exception:
            return {"ok": False, "error": "Onay penceresi açılamadı."}
        finally:
            self._dialog_lock.release()

        if not confirmed:
            return {"ok": False, "cancelled": True}

        threading.Thread(
            target=self._process_download,
            args=(valid_url, referer, clean_title),
            daemon=True,
        ).start()
        return {"ok": True}

    def analyze(self, url):
        valid_url = self._controller._validate_url(url)
        if not valid_url:
            return {"ok": False, "error": "Geçersiz bağlantı."}
        threading.Thread(
            target=self._controller._analyze_in_main,
            args=(valid_url,),
            daemon=True,
        ).start()
        return {"ok": True}

    def focus_main(self):
        threading.Thread(
            target=self._controller.show_main_window,
            daemon=True,
        ).start()
        return {"ok": True}

    def _process_download(self, url, referer, page_title):
        try:
            info = self._controller._resolve_info(url, referer=referer)
        except Exception:
            return
        if not isinstance(info, dict):
            return
        kind = info.get("kind")
        if kind == "file":
            raw_name = info.get("title") or page_title or "dosya"
            fname = self._controller._sanitize_filename(raw_name)
            try:
                self._controller._enqueue_job(
                    {
                        "kind": "file",
                        "url": url,
                        "filename": fname,
                        "referer": referer,
                        "schedule": False,
                        "mode": "video",
                        "height": None,
                        "container": "mp4",
                        "audio_format": "mp3",
                        "playlist": False,
                        "title": fname,
                    }
                )
            except Exception:
                pass
        elif kind == "media":
            self._controller._analyze_in_main(url)


class DesktopController:
    def __init__(
        self,
        *,
        static_dir,
        get_settings,
        validate_url,
        sanitize_filename,
        resolve_info,
        enqueue_job,
        pause_all_jobs,
        resume_all_jobs,
        request_shutdown,
        is_exiting,
    ):
        self._static_dir = Path(static_dir)
        self._get_settings = get_settings
        self._validate_url = validate_url
        self._sanitize_filename = sanitize_filename
        self._resolve_info = resolve_info
        self._enqueue_job = enqueue_job
        self._pause_all_jobs = pause_all_jobs
        self._resume_all_jobs = resume_all_jobs
        self._request_shutdown = request_shutdown
        self._is_exiting = is_exiting

        self._main_window = None
        self._main_hidden = False
        self._tray_notified = False
        self._state_lock = threading.Lock()

        self._tray_icon = None
        self._stop_event = threading.Event()

        self._offers_lock = threading.Lock()
        self._offers = []
        self._last_offered_url = None
        self._own_clipboard_text = None

        self._browser_lock = threading.Lock()
        self._browser_window = None
        self._browser_api = BrowserApi(self)

    def attach_main_window(self, window, hidden=False):
        with self._state_lock:
            self._main_window = window
            self._main_hidden = bool(hidden)
        window.events.closing += self._on_main_closing

    def start(self):
        self._start_tray()
        threading.Thread(target=self._clipboard_loop, daemon=True).start()

    def stop_background(self):
        self._stop_event.set()
        self._stop_tray()

    def show_main_window(self):
        with self._state_lock:
            win = self._main_window
            self._main_hidden = False
        if win is None:
            return
        try:
            win.show()
        except Exception:
            pass
        try:
            win.restore()
        except Exception:
            pass

    def note_own_clipboard(self, text):
        with self._offers_lock:
            self._own_clipboard_text = text

    def pop_offers(self):
        with self._offers_lock:
            items = list(self._offers)
            self._offers.clear()
            return items

    def open_browser(self, url):
        valid_url = self._validate_url(url)
        if not valid_url:
            return False
        with self._browser_lock:
            win = self._browser_window
            if win is not None:
                try:
                    win.load_url(valid_url)
                    win.show()
                    win.restore()
                    return True
                except Exception:
                    self._browser_window = None

            win = webview.create_window(
                "VDM Tarayıcı",
                valid_url,
                width=1200,
                height=800,
                min_size=(640, 480),
                background_color="#000000",
                js_api=self._browser_api,
            )
            self._browser_window = win
            win.events.shown += lambda: titlebar.style_window("VDM Tarayıcı")
            win.events.loaded += self._on_browser_loaded
            win.events.closed += self._on_browser_closed
            if hasattr(win.events.loaded, "is_set") and win.events.loaded.is_set():
                self._on_browser_loaded()
            return True

    def close_browser(self):
        with self._browser_lock:
            win = self._browser_window
            self._browser_window = None
        if win is not None:
            try:
                win.destroy()
            except Exception:
                pass

    def _get_browser_window(self):
        with self._browser_lock:
            return self._browser_window

    def _on_browser_loaded(self, *_args):
        threading.Thread(target=self._inject_browser_script, daemon=True).start()

    def _inject_browser_script(self):
        win = self._get_browser_window()
        if win is None:
            return
        try:
            script = (self._static_dir / "browser_inject.js").read_text(encoding="utf-8")
            win.evaluate_js(script)
        except Exception:
            pass

    def _on_browser_closed(self, *_args):
        with self._browser_lock:
            self._browser_window = None

    def analyze_external(self, url, referer=None):
        self._analyze_in_main(url, referer=referer)

    def _analyze_in_main(self, url, referer=None):
        self.show_main_window()
        with self._state_lock:
            win = self._main_window
        if win is None:
            return
        try:
            win.evaluate_js(
                f"window.vdmExternalAnalyze ? window.vdmExternalAnalyze({json.dumps(url)}, {json.dumps(referer)}) : (window.vdmAnalyzeUrl && window.vdmAnalyzeUrl({json.dumps(url)}))"
            )
        except Exception:
            pass

    def _on_main_closing(self, *_args):
        if not self._is_exiting() and self._get_settings().get("minimize_to_tray", True):
            with self._state_lock:
                self._main_hidden = True
                should_notify = not self._tray_notified
                self._tray_notified = True
                win = self._main_window
            threading.Thread(
                target=self._hide_to_tray,
                args=(win, should_notify),
                daemon=True,
            ).start()
            return False

        threading.Thread(target=self.close_browser, daemon=True).start()
        return True

    def _hide_to_tray(self, win, should_notify):
        if win is not None:
            try:
                win.hide()
            except Exception:
                pass
        if should_notify:
            self._notify_tray("VDM arka planda çalışmaya devam ediyor")

    def _start_tray(self):
        try:
            menu = pystray.Menu(
                pystray.MenuItem("VDM'yi göster", self._on_tray_show, default=True),
                pystray.MenuItem("Tümünü duraklat", self._on_tray_pause_all),
                pystray.MenuItem("Tümünü devam ettir", self._on_tray_resume_all),
                pystray.Menu.SEPARATOR,
                pystray.MenuItem("Çıkış", self._on_tray_exit),
            )
            icon = pystray.Icon("VDM", create_tray_icon_image(self._static_dir), "VDM", menu)
            self._tray_icon = icon
            threading.Thread(target=self._run_tray, args=(icon,), daemon=True).start()
        except Exception:
            self._tray_icon = None

    def _run_tray(self, icon):
        try:
            icon.run()
        except Exception:
            pass

    def _stop_tray(self):
        icon = self._tray_icon
        self._tray_icon = None
        if icon is not None:
            try:
                icon.stop()
            except Exception:
                pass

    def _notify_tray(self, message, title="VDM"):
        icon = self._tray_icon
        if icon is None:
            return
        try:
            icon.notify(message, title)
        except Exception:
            pass

    def _on_tray_show(self, _icon, _item):
        threading.Thread(target=self.show_main_window, daemon=True).start()

    def _on_tray_pause_all(self, _icon, _item):
        threading.Thread(target=self._pause_all_jobs, daemon=True).start()

    def _on_tray_resume_all(self, _icon, _item):
        threading.Thread(target=self._resume_all_jobs, daemon=True).start()

    def _on_tray_exit(self, _icon, _item):
        threading.Thread(target=self._request_shutdown, daemon=True).start()

    def _clipboard_loop(self):
        if _user32 is None:
            return
        last_seq = _user32.GetClipboardSequenceNumber()
        busy_retries = 0
        while not self._stop_event.wait(0.7):
            try:
                seq = _user32.GetClipboardSequenceNumber()
                if seq == last_seq:
                    busy_retries = 0
                    continue
                if not self._get_settings().get("clipboard_watch", True):
                    last_seq = seq
                    busy_retries = 0
                    continue
                if _is_own_clipboard_owner():
                    last_seq = seq
                    busy_retries = 0
                    continue
                text = _read_clipboard_text()
                if text is _CLIPBOARD_BUSY:
                    busy_retries += 1
                    if busy_retries >= 5:
                        last_seq = seq
                        busy_retries = 0
                    continue
                last_seq = seq
                busy_retries = 0
                if text:
                    self._handle_clipboard_text(text)
            except Exception:
                pass

    def _handle_clipboard_text(self, text):
        with self._offers_lock:
            if self._own_clipboard_text is not None and text == self._own_clipboard_text:
                self._own_clipboard_text = None
                return

        stripped = text.strip()
        if not stripped or any(ch.isspace() for ch in stripped):
            return
        valid_url = self._validate_url(stripped)
        if not valid_url or not is_downloadable_url(valid_url):
            return

        with self._offers_lock:
            if valid_url == self._last_offered_url:
                return
            self._last_offered_url = valid_url
            self._offers.append(
                {
                    "id": str(uuid.uuid4()),
                    "url": valid_url,
                    "time": time.time(),
                }
            )
            if len(self._offers) > _MAX_OFFERS:
                del self._offers[:-_MAX_OFFERS]

        with self._state_lock:
            was_hidden = self._main_hidden
        if was_hidden:
            self.show_main_window()
