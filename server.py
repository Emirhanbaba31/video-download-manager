from datetime import datetime
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import json
import mimetypes
import os
import shutil
import subprocess
import sys
import threading
import time
import urllib.parse
import uuid

import webview
import yt_dlp

HOST = "127.0.0.1"
PORT = 8765
MAX_BODY_BYTES = 64 * 1024
HISTORY_LIMIT = 200
PLAYLIST_HEIGHTS = [2160, 1440, 1080, 720, 480, 360, 240, 144]

# frozen exe: data files live next to the exe, bundled static/ is unpacked to _MEIPASS
FROZEN = getattr(sys, "frozen", False)
BASE_DIR = Path(sys.executable if FROZEN else __file__).resolve().parent
STATIC_DIR = (Path(getattr(sys, "_MEIPASS", BASE_DIR)) / "static").resolve()
BIN_DIR = Path(getattr(sys, "_MEIPASS", BASE_DIR)) / "bin"


def find_tool(name):
    return str(BIN_DIR / (name + ".exe")) if (BIN_DIR / (name + ".exe")).is_file() else shutil.which(name)


FFMPEG = find_tool("ffmpeg")
ARIA2C = find_tool("aria2c")
if sys.stdout is None:  # windowed exe has no console; print/yt-dlp would crash
    sys.stdout = sys.stderr = open(os.devnull, "w", encoding="utf-8")
SETTINGS_FILE = BASE_DIR / "settings.json"
HISTORY_FILE = BASE_DIR / "history.json"

MIME_OVERRIDES = {
    ".html": "text/html; charset=utf-8",
    ".css": "text/css; charset=utf-8",
    ".js": "application/javascript; charset=utf-8",
    ".json": "application/json; charset=utf-8",
    ".svg": "image/svg+xml",
    ".png": "image/png",
    ".ico": "image/x-icon",
}

settings_lock = threading.Lock()
history_lock = threading.Lock()
jobs_lock = threading.Lock()
queue_cond = threading.Condition()

settings = {
    "download_dir": str(Path.home() / "Downloads" / "VDM"),
    "max_concurrent": 2,
    "use_aria2": True,
}
history = []
jobs = {}
active_downloads = 0
app_window = None


def load_settings():
    global settings
    default_dir = str(Path.home() / "Downloads" / "VDM")
    loaded = {"download_dir": default_dir, "max_concurrent": 2, "use_aria2": True}
    if SETTINGS_FILE.is_file():
        try:
            data = json.loads(SETTINGS_FILE.read_text(encoding="utf-8"))
            if isinstance(data, dict):
                d = data.get("download_dir")
                mc = data.get("max_concurrent")
                ua = data.get("use_aria2")
                if isinstance(d, str) and d.strip():
                    loaded["download_dir"] = d.strip()
                if isinstance(mc, int) and not isinstance(mc, bool) and 1 <= mc <= 5:
                    loaded["max_concurrent"] = mc
                if isinstance(ua, bool):
                    loaded["use_aria2"] = ua
        except Exception:
            pass
    os.makedirs(loaded["download_dir"], exist_ok=True)
    with settings_lock:
        settings = loaded
    save_settings_file(loaded)


def save_settings_file(data):
    SETTINGS_FILE.write_text(
        json.dumps(data, ensure_ascii=False, indent=2),
        encoding="utf-8",
    )


def get_settings():
    with settings_lock:
        return dict(settings)


def load_history():
    global history
    loaded = []
    if HISTORY_FILE.is_file():
        try:
            data = json.loads(HISTORY_FILE.read_text(encoding="utf-8"))
            if isinstance(data, list):
                loaded = data[-HISTORY_LIMIT:]
        except Exception:
            pass
    with history_lock:
        history = loaded


def append_history(entry):
    with history_lock:
        history.append(entry)
        if len(history) > HISTORY_LIMIT:
            del history[:-HISTORY_LIMIT]
        HISTORY_FILE.write_text(
            json.dumps(history, ensure_ascii=False, indent=2),
            encoding="utf-8",
        )


def validate_url(url):
    if not isinstance(url, str):
        return None
    url = url.strip()
    if not url or len(url) > 4096:
        return None
    parsed = urllib.parse.urlsplit(url)
    if parsed.scheme.lower() not in ("http", "https") or not parsed.netloc:
        return None
    return url


def serialize_job(job):
    return {k: v for k, v in job.items() if not k.startswith("_")}


def is_job_cancelled(job_id):
    with jobs_lock:
        job = jobs.get(job_id)
        return bool(job and job.get("_cancelled"))


def update_job(job_id, **fields):
    with jobs_lock:
        job = jobs.get(job_id)
        if job is not None:
            job.update(fields)


def extract_final_path(info):
    if not isinstance(info, dict):
        return None
    req = info.get("requested_downloads")
    if isinstance(req, list) and req:
        fp = req[0].get("filepath") or req[0].get("_filename")
        if fp:
            return fp
    fp = info.get("filepath") or info.get("_filename")
    if fp:
        return fp
    entries = info.get("entries")
    if isinstance(entries, list):
        for entry in entries:
            fp = extract_final_path(entry)
            if fp:
                return fp
    return None


def run_download_job(job_id):
    global active_downloads

    with queue_cond:
        while True:
            if is_job_cancelled(job_id):
                update_job(job_id, status="cancelled", speed=None, eta=None)
                return
            max_conc = get_settings()["max_concurrent"]
            if active_downloads < max_conc:
                active_downloads += 1
                break
            queue_cond.wait()

    try:
        with jobs_lock:
            job = jobs.get(job_id)
            if not job or job.get("_cancelled"):
                if job:
                    job["status"] = "cancelled"
                return
            params = dict(job)

        cfg = get_settings()
        download_dir = cfg["download_dir"]
        os.makedirs(download_dir, exist_ok=True)

        if params["playlist"]:
            outtmpl = os.path.join(
                download_dir,
                "%(playlist_title).100B",
                "%(title).150B [%(id)s].%(ext)s",
            )
        else:
            outtmpl = os.path.join(
                download_dir,
                "%(title).150B [%(id)s].%(ext)s",
            )

        captured_path = {"path": None}

        def progress_hook(d):
            if is_job_cancelled(job_id):
                raise yt_dlp.utils.DownloadCancelled("İptal edildi")

            info_dict = d.get("info_dict") or {}
            title = info_dict.get("title")
            pl_index = info_dict.get("playlist_index")
            pl_count = info_dict.get("n_entries") or info_dict.get("playlist_count")
            filename = d.get("filename")
            if filename:
                captured_path["path"] = filename

            st = d.get("status")
            updates = {}
            if title:
                updates["title"] = title
            if pl_index is not None:
                updates["playlist_index"] = pl_index
            if pl_count is not None:
                updates["playlist_count"] = pl_count
            if filename:
                updates["filename"] = filename

            if st == "downloading":
                downloaded = d.get("downloaded_bytes") or 0
                total = d.get("total_bytes") or d.get("total_bytes_estimate")
                if total and total > 0:
                    percent = min(100.0, round(downloaded * 100.0 / total, 1))
                elif d.get("fragment_index") and d.get("fragment_count"):
                    percent = min(
                        100.0,
                        round(d["fragment_index"] * 100.0 / d["fragment_count"], 1),
                    )
                else:
                    percent = 0.0
                updates.update(
                    {
                        "status": "downloading",
                        "percent": percent,
                        "speed": d.get("speed"),
                        "eta": d.get("eta"),
                        "downloaded_bytes": downloaded,
                        "total_bytes": total,
                    }
                )
            elif st == "finished":
                total = d.get("total_bytes") or d.get("downloaded_bytes")
                updates.update(
                    {
                        "status": "processing",
                        "percent": 100.0,
                        "speed": None,
                        "eta": 0,
                        "downloaded_bytes": total or 0,
                        "total_bytes": total,
                    }
                )

            if updates:
                update_job(job_id, **updates)

        def postprocessor_hook(d):
            if is_job_cancelled(job_id):
                raise yt_dlp.utils.DownloadCancelled("İptal edildi")

            info_dict = d.get("info_dict") or {}
            fp = info_dict.get("filepath") or info_dict.get("_filename")
            if fp:
                captured_path["path"] = fp

            st = d.get("status")
            if st in ("started", "processing"):
                update_job(job_id, status="processing", speed=None, eta=None)
            elif st == "finished" and fp:
                update_job(job_id, filename=fp)

        ydl_opts = {
            "outtmpl": outtmpl,
            "noplaylist": not params["playlist"],
            "quiet": True,
            "no_warnings": True,
            "progress_hooks": [progress_hook],
            "postprocessor_hooks": [postprocessor_hook],
            "windowsfilenames": True,
            "concurrent_fragment_downloads": 8,  # HLS/DASH parts in parallel
            "http_chunk_size": 10 * 1024 * 1024,  # sidesteps YouTube per-connection throttling
        }
        if FFMPEG:
            ydl_opts["ffmpeg_location"] = os.path.dirname(FFMPEG)
        if cfg.get("use_aria2") and ARIA2C:
            ydl_opts["external_downloader"] = {"http": ARIA2C, "https": ARIA2C}
            ydl_opts["external_downloader_args"] = {
                "aria2c": [
                    "-x16",
                    "-s16",
                    "-k1M",
                    "--file-allocation=none",
                    "--summary-interval=1",
                    "--console-log-level=warn",
                ]
            }

        if params["mode"] == "audio":
            ydl_opts["format"] = "bestaudio/best"
            ydl_opts["postprocessors"] = [
                {
                    "key": "FFmpegExtractAudio",
                    "preferredcodec": params["audio_format"],
                    "preferredquality": "192",
                }
            ]
        else:
            h = params["height"]
            if h:
                ydl_opts["format"] = (
                    f"bestvideo[height<={h}]+bestaudio/best[height<={h}]/best"
                )
            else:
                ydl_opts["format"] = "bestvideo+bestaudio/best"
            ydl_opts["merge_output_format"] = params["container"]

        update_job(job_id, status="downloading")

        with yt_dlp.YoutubeDL(ydl_opts) as ydl:
            info = ydl.extract_info(params["url"], download=True)

        if is_job_cancelled(job_id):
            update_job(job_id, status="cancelled", speed=None, eta=None)
            return

        final_path = extract_final_path(info) or captured_path["path"]
        final_title = (
            (info.get("title") if isinstance(info, dict) else None)
            or params["title"]
        )
        file_size = None
        if final_path and os.path.isfile(final_path):
            try:
                file_size = os.path.getsize(final_path)
            except OSError:
                file_size = None

        now_ts = time.time()
        with jobs_lock:
            job = jobs.get(job_id)
            if job is not None:
                job["status"] = "finished"
                job["percent"] = 100.0
                job["speed"] = None
                job["eta"] = 0
                job["finished_at"] = now_ts
                if final_title:
                    job["title"] = final_title
                if final_path:
                    job["filename"] = final_path
                if file_size is not None:
                    job["total_bytes"] = file_size
                    job["downloaded_bytes"] = file_size
                final_size = file_size or job.get("total_bytes") or job.get("downloaded_bytes")
            else:
                final_size = file_size

        append_history(
            {
                "id": job_id,
                "title": final_title,
                "url": params["url"],
                "path": final_path,
                "mode": params["mode"],
                "height": params["height"],
                "date": datetime.now().isoformat(timespec="seconds"),
                "size": final_size,
            }
        )
    except yt_dlp.utils.DownloadCancelled:
        update_job(job_id, status="cancelled", speed=None, eta=None, error=None)
    except Exception as exc:
        if is_job_cancelled(job_id):
            update_job(job_id, status="cancelled", speed=None, eta=None, error=None)
        else:
            update_job(
                job_id,
                status="error",
                speed=None,
                eta=None,
                error=str(exc) or "Bilinmeyen indirme hatası",
            )
    finally:
        with queue_cond:
            active_downloads = max(0, active_downloads - 1)
            queue_cond.notify_all()


def enqueue_job(params):
    job_id = str(uuid.uuid4())
    job = {
        "id": job_id,
        "url": params["url"],
        "mode": params["mode"],
        "height": params["height"],
        "container": params["container"],
        "audio_format": params["audio_format"],
        "playlist": params["playlist"],
        "status": "queued",
        "percent": 0.0,
        "speed": None,
        "eta": None,
        "downloaded_bytes": 0,
        "total_bytes": None,
        "filename": None,
        "title": params.get("title") or params["url"],
        "playlist_index": None,
        "playlist_count": None,
        "error": None,
        "created_at": time.time(),
        "finished_at": None,
        "_cancelled": False,
    }
    with jobs_lock:
        jobs[job_id] = job

    worker = threading.Thread(target=run_download_job, args=(job_id,), daemon=True)
    worker.start()
    return job_id


def fetch_video_info(url):
    ydl_opts = {
        "quiet": True,
        "no_warnings": True,
        "noplaylist": False,
        "extract_flat": "in_playlist",
        "skip_download": True,
    }
    if FFMPEG:
        ydl_opts["ffmpeg_location"] = os.path.dirname(FFMPEG)
    with yt_dlp.YoutubeDL(ydl_opts) as ydl:
        info = ydl.extract_info(url, download=False)

    if not isinstance(info, dict):
        raise ValueError("Video bilgisi alınamadı.")

    is_playlist = info.get("_type") in ("playlist", "multi_video")
    entries = []
    if is_playlist:
        raw_entries = info.get("entries")
        if raw_entries is not None:
            entries = [e for e in raw_entries if e is not None]

    entry_count = (
        len(entries) or info.get("playlist_count") or 0 if is_playlist else 1
    )

    thumbnail = info.get("thumbnail")
    if not thumbnail:
        thumbs = info.get("thumbnails")
        if isinstance(thumbs, list) and thumbs:
            thumbnail = thumbs[-1].get("url")
    if not thumbnail and entries:
        first = entries[0]
        if isinstance(first, dict):
            thumbnail = first.get("thumbnail")
            if not thumbnail and isinstance(first.get("thumbnails"), list) and first["thumbnails"]:
                thumbnail = first["thumbnails"][-1].get("url")

    if is_playlist:
        heights = list(PLAYLIST_HEIGHTS)
        filesizes = {str(h): None for h in heights}
    else:
        height_sizes = {}
        for fmt in info.get("formats") or []:
            if not isinstance(fmt, dict):
                continue
            vcodec = fmt.get("vcodec")
            h = fmt.get("height")
            if vcodec in (None, "none") or not isinstance(h, int) or h <= 0:
                continue
            sz = fmt.get("filesize") or fmt.get("filesize_approx")
            sz_val = int(sz) if isinstance(sz, (int, float)) and sz > 0 else None
            if h not in height_sizes:
                height_sizes[h] = sz_val
            elif sz_val is not None and (height_sizes[h] is None or sz_val > height_sizes[h]):
                height_sizes[h] = sz_val

        # sites without format metadata: offer standard heights; format string falls back to best
        heights = sorted(height_sizes.keys(), reverse=True) or list(PLAYLIST_HEIGHTS)
        filesizes = {str(h): height_sizes.get(h) for h in heights}

    return {
        "title": info.get("title") or "Başlıksız",
        "thumbnail": thumbnail,
        "duration": info.get("duration"),
        "uploader": info.get("uploader") or info.get("channel") or info.get("uploader_id") or "",
        "extractor": info.get("extractor_key") or info.get("extractor") or "",
        "is_playlist": is_playlist,
        "entry_count": entry_count,
        "heights": heights,
        "filesizes": filesizes,
    }


class VDMHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        pass

    def request_allowed(self, write):
        # Host check stops DNS rebinding; JSON content-type forces a CORS preflight we never answer.
        if self.headers.get("Host") not in (f"127.0.0.1:{PORT}", f"localhost:{PORT}"):
            return False
        if write and not (self.headers.get("Content-Type") or "").startswith("application/json"):
            return False
        return True

    def parse_request(self):
        if not super().parse_request():
            return False
        if not self.request_allowed(self.command not in ("GET", "HEAD")):
            self.close_connection = True
            self.send_json(403, {"error": "İstek reddedildi."})
            return False
        return True

    def send_json(self, status, payload):
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def read_json_body(self):
        raw_len = self.headers.get("Content-Length")
        if raw_len is None:
            return {}
        try:
            length = int(raw_len)
        except ValueError:
            raise ValueError("Geçersiz Content-Length")
        if length < 0:
            raise ValueError("Geçersiz Content-Length")
        if length > MAX_BODY_BYTES:
            raise OverflowError("İstek boyutu 64 KB sınırını aşıyor.")
        if length == 0:
            return {}
        data = self.rfile.read(length)
        try:
            parsed = json.loads(data.decode("utf-8"))
        except Exception:
            raise ValueError("Geçersiz JSON verisi.")
        if not isinstance(parsed, dict):
            raise ValueError("JSON nesnesi bekleniyor.")
        return parsed

    def serve_static(self, url_path):
        rel = "index.html" if url_path == "/" else urllib.parse.unquote(url_path).lstrip("/")
        if "\x00" in rel or os.path.isabs(rel):
            self.send_json(403, {"error": "Erişim reddedildi."})
            return

        target = (STATIC_DIR / rel).resolve()
        if not target.is_relative_to(STATIC_DIR):
            self.send_json(403, {"error": "Erişim reddedildi."})
            return
        if not target.is_file():
            self.send_json(404, {"error": "Dosya bulunamadı."})
            return

        ext = target.suffix.lower()
        ctype = MIME_OVERRIDES.get(ext) or mimetypes.guess_type(str(target))[0] or "application/octet-stream"
        data = target.read_bytes()
        self.send_response(200)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        try:
            path = urllib.parse.urlsplit(self.path).path
            if path == "/api/settings":
                payload = get_settings()
                payload["aria2_available"] = bool(ARIA2C)
                self.send_json(200, payload)
            elif path == "/api/jobs":
                with jobs_lock:
                    ordered = sorted(
                        jobs.values(),
                        key=lambda j: j["created_at"],
                        reverse=True,
                    )
                    payload = [serialize_job(j) for j in ordered]
                self.send_json(200, payload)
            elif path == "/api/history":
                with history_lock:
                    payload = list(reversed(history))
                self.send_json(200, payload)
            elif path.startswith("/api/"):
                self.send_json(404, {"error": "Uç nokta bulunamadı."})
            else:
                self.serve_static(path)
        except Exception as exc:
            self.send_json(500, {"error": f"Sunucu hatası: {exc}"})

    def do_POST(self):
        try:
            path = urllib.parse.urlsplit(self.path).path
            try:
                body = self.read_json_body()
            except OverflowError as exc:
                self.send_json(413, {"error": str(exc)})
                return
            except ValueError as exc:
                self.send_json(400, {"error": str(exc)})
                return

            if path == "/api/settings":
                self.handle_post_settings(body)
            elif path == "/api/info":
                self.handle_post_info(body)
            elif path == "/api/download":
                self.handle_post_download(body)
            elif path == "/api/jobs/clear":
                self.handle_clear_jobs()
            elif path == "/api/open":
                self.handle_open_file(body)
            elif path == "/api/open-folder":
                self.handle_open_folder()
            elif path == "/api/shutdown":
                self.send_json(200, {"ok": True})

                def _shutdown():
                    win = app_window
                    if win is not None:
                        try:
                            win.destroy()
                        except Exception:
                            pass
                    self.server.shutdown()

                threading.Thread(target=_shutdown, daemon=True).start()
            elif path.startswith("/api/jobs/"):
                parts = path.strip("/").split("/")
                if len(parts) == 4 and parts[3] == "cancel":
                    self.handle_cancel_job(parts[2])
                elif len(parts) == 4 and parts[3] == "retry":
                    self.handle_retry_job(parts[2])
                else:
                    self.send_json(404, {"error": "Uç nokta bulunamadı."})
            else:
                self.send_json(404, {"error": "Uç nokta bulunamadı."})
        except Exception as exc:
            self.send_json(500, {"error": f"Sunucu hatası: {exc}"})

    def do_DELETE(self):
        try:
            path = urllib.parse.urlsplit(self.path).path
            if path == "/api/history":
                with history_lock:
                    history.clear()
                    HISTORY_FILE.write_text("[]", encoding="utf-8")
                self.send_json(200, {"ok": True})
            elif path.startswith("/api/jobs/"):
                parts = path.strip("/").split("/")
                if len(parts) == 3:
                    self.handle_delete_job(parts[2])
                else:
                    self.send_json(404, {"error": "Uç nokta bulunamadı."})
            else:
                self.send_json(404, {"error": "Uç nokta bulunamadı."})
        except Exception as exc:
            self.send_json(500, {"error": f"Sunucu hatası: {exc}"})

    def handle_post_settings(self, body):
        dl_dir = body.get("download_dir")
        mc = body.get("max_concurrent")

        if not isinstance(dl_dir, str) or not dl_dir.strip():
            self.send_json(400, {"error": "İndirme klasörü geçerli bir metin olmalıdır."})
            return
        dl_dir = dl_dir.strip()

        if not isinstance(mc, int) or isinstance(mc, bool) or not (1 <= mc <= 5):
            self.send_json(400, {"error": "Eşzamanlı indirme sayısı 1 ile 5 arasında olmalıdır."})
            return

        if "use_aria2" in body and not isinstance(body["use_aria2"], bool):
            self.send_json(400, {"error": "use_aria2 geçerli bir mantıksal değer olmalıdır."})
            return

        try:
            os.makedirs(dl_dir, exist_ok=True)
        except OSError as exc:
            self.send_json(400, {"error": f"Klasör oluşturulamadı: {exc}"})
            return

        with settings_lock:
            use_aria2 = body["use_aria2"] if "use_aria2" in body else settings.get("use_aria2", True)
            new_cfg = {
                "download_dir": dl_dir,
                "max_concurrent": mc,
                "use_aria2": use_aria2,
            }
            settings.update(new_cfg)
            save_settings_file(dict(settings))

        with queue_cond:
            queue_cond.notify_all()

        self.send_json(200, new_cfg)

    def handle_post_info(self, body):
        url = validate_url(body.get("url"))
        if not url:
            self.send_json(400, {"error": "Geçerli bir http veya https bağlantısı girin."})
            return
        try:
            info = fetch_video_info(url)
            self.send_json(200, info)
        except Exception as exc:
            self.send_json(400, {"error": str(exc) or "Video analiz edilemedi."})

    def handle_post_download(self, body):
        url = validate_url(body.get("url"))
        if not url:
            self.send_json(400, {"error": "Geçerli bir http veya https bağlantısı girin."})
            return

        mode = body.get("mode", "video")
        if mode not in ("video", "audio"):
            self.send_json(400, {"error": "Geçersiz indirme modu."})
            return

        height = body.get("height")
        if height is not None:
            if not isinstance(height, int) or isinstance(height, bool) or height <= 0:
                self.send_json(400, {"error": "Geçersiz çözünürlük değeri."})
                return

        container = body.get("container", "mp4")
        if container not in ("mp4", "mkv", "webm"):
            self.send_json(400, {"error": "Geçersiz video kapsayıcısı."})
            return

        audio_format = body.get("audio_format", "mp3")
        if audio_format not in ("mp3", "m4a", "opus"):
            self.send_json(400, {"error": "Geçersiz ses formatı."})
            return

        playlist = bool(body.get("playlist", False))
        title = body.get("title")
        if not isinstance(title, str) or not title.strip():
            title = url
        else:
            title = title.strip()[:300]

        job_id = enqueue_job(
            {
                "url": url,
                "mode": mode,
                "height": height if mode == "video" else None,
                "container": container,
                "audio_format": audio_format,
                "playlist": playlist,
                "title": title,
            }
        )
        self.send_json(200, {"id": job_id})

    def handle_cancel_job(self, job_id):
        with jobs_lock:
            job = jobs.get(job_id)
            if not job:
                self.send_json(404, {"error": "Görev bulunamadı."})
                return
            if job["status"] in ("finished", "error", "cancelled"):
                self.send_json(200, {"ok": True})
                return
            job["_cancelled"] = True
            if job["status"] == "queued":
                job["status"] = "cancelled"
                job["speed"] = None
                job["eta"] = None

        with queue_cond:
            queue_cond.notify_all()

        self.send_json(200, {"ok": True})

    def handle_retry_job(self, job_id):
        with jobs_lock:
            job = jobs.get(job_id)
            if not job:
                self.send_json(404, {"error": "Görev bulunamadı."})
                return
            params = {
                "url": job["url"],
                "mode": job["mode"],
                "height": job["height"],
                "container": job["container"],
                "audio_format": job["audio_format"],
                "playlist": job["playlist"],
                "title": job["title"],
            }

        new_id = enqueue_job(params)
        self.send_json(200, {"id": new_id})

    def handle_delete_job(self, job_id):
        with jobs_lock:
            job = jobs.get(job_id)
            if not job:
                self.send_json(404, {"error": "Görev bulunamadı."})
                return
            if job["status"] not in ("finished", "error", "cancelled"):
                self.send_json(400, {"error": "Aktif indirme silinemez, önce iptal edin."})
                return
            del jobs[job_id]
        self.send_json(200, {"ok": True})

    def handle_clear_jobs(self):
        removed = 0
        with jobs_lock:
            to_remove = [
                jid
                for jid, j in jobs.items()
                if j["status"] in ("finished", "error", "cancelled")
            ]
            for jid in to_remove:
                del jobs[jid]
                removed += 1
        self.send_json(200, {"ok": True, "removed": removed})

    def handle_open_file(self, body):
        job_id = body.get("id")
        if not isinstance(job_id, str) or not job_id:
            self.send_json(400, {"error": "Geçersiz kimlik."})
            return

        target_path = None
        with jobs_lock:
            job = jobs.get(job_id)
            if job:
                target_path = job.get("filename")

        if not target_path:
            with history_lock:
                for item in reversed(history):
                    if item.get("id") == job_id:
                        target_path = item.get("path")
                        break

        if not target_path or not isinstance(target_path, str):
            self.send_json(400, {"error": "Dosya yolu bulunamadı."})
            return

        dl_dir = Path(get_settings()["download_dir"]).resolve()
        resolved = Path(target_path).resolve()
        if not resolved.exists() or not resolved.is_relative_to(dl_dir):
            self.send_json(400, {"error": "Dosya bulunamadı veya indirme klasörü dışında."})
            return

        subprocess.Popen(["explorer", "/select,", str(resolved)])
        self.send_json(200, {"ok": True})

    def handle_open_folder(self):
        dl_dir = get_settings()["download_dir"]
        os.makedirs(dl_dir, exist_ok=True)
        os.startfile(dl_dir)
        self.send_json(200, {"ok": True})


class ReusableThreadingHTTPServer(ThreadingHTTPServer):
    daemon_threads = True


def main():
    global app_window
    load_settings()
    load_history()

    url = f"http://{HOST}:{PORT}"
    try:
        server = ReusableThreadingHTTPServer((HOST, PORT), VDMHandler)
    except OSError:
        return
    print(f"VDM çalışıyor: {url}")

    server_thread = threading.Thread(target=server.serve_forever, daemon=True)
    server_thread.start()

    app_window = webview.create_window(
        "VDM // Video Download Manager",
        url,
        width=1100,
        height=780,
        min_size=(420, 560),
        background_color="#000000",
    )

    try:
        webview.start()
    except KeyboardInterrupt:
        print("\nVDM kapatılıyor...")
    finally:
        app_window = None
        server.shutdown()
        server.server_close()


if __name__ == "__main__":
    main()
