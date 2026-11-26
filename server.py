from datetime import datetime
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import json
import math
import mimetypes
import os
import re
import shutil
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

import webview
import yt_dlp

import desktop
import engine_aria2
import titlebar

HOST = "127.0.0.1"
PORT = 8765
MAX_BODY_BYTES = 64 * 1024
HISTORY_LIMIT = 200
PLAYLIST_HEIGHTS = [2160, 1440, 1080, 720, 480, 360, 240, 144]
PERSIST_STATUSES = ("queued", "scheduled", "downloading", "paused", "processing")
USER_AGENT = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
    "AppleWebKit/537.36 (KHTML, like Gecko) "
    "Chrome/124.0.0.0 Safari/537.36"
)
SCHEDULE_TIME_RE = re.compile(r"^([01]\d|2[0-3]):[0-5]\d$")
WINDOWS_RESERVED_NAMES = {
    "CON", "PRN", "AUX", "NUL",
    *(f"COM{i}" for i in range(1, 10)),
    *(f"LPT{i}" for i in range(1, 10)),
}
ARIA_STATUS_MAP = {
    "active": "downloading",
    "waiting": "queued",
    "paused": "paused",
    "complete": "finished",
    "error": "error",
    "removed": "cancelled",
}

# frozen exe: data files live next to the exe, bundled static/ is unpacked to _MEIPASS
FROZEN = getattr(sys, "frozen", False)
BASE_DIR = Path(sys.executable if FROZEN else __file__).resolve().parent
STATIC_DIR = (Path(getattr(sys, "_MEIPASS", BASE_DIR)) / "static").resolve()
BIN_DIR = Path(getattr(sys, "_MEIPASS", BASE_DIR)) / "bin"
EXTENSION_DIR = (BASE_DIR / "extension").resolve()


def find_tool(name):
    return str(BIN_DIR / (name + ".exe")) if (BIN_DIR / (name + ".exe")).is_file() else shutil.which(name)


FFMPEG = find_tool("ffmpeg")
FFPROBE = find_tool("ffprobe")
ARIA2C = find_tool("aria2c")
if sys.stdout is None:  # windowed exe has no console; print/yt-dlp would crash
    sys.stdout = sys.stderr = open(os.devnull, "w", encoding="utf-8")
SETTINGS_FILE = BASE_DIR / "settings.json"
HISTORY_FILE = BASE_DIR / "history.json"
JOBS_FILE = BASE_DIR / "jobs.json"

MIME_OVERRIDES = {
    ".html": "text/html; charset=utf-8",
    ".css": "text/css; charset=utf-8",
    ".js": "application/javascript; charset=utf-8",
    ".json": "application/json; charset=utf-8",
    ".svg": "image/svg+xml",
    ".png": "image/png",
    ".ico": "image/x-icon",
}

MEDIA_MIME_TYPES = {
    ".mp4": "video/mp4",
    ".m4v": "video/mp4",
    ".webm": "video/webm",
    ".mkv": "video/x-matroska",
    ".mov": "video/quicktime",
    ".mp3": "audio/mpeg",
    ".m4a": "audio/mp4",
    ".aac": "audio/aac",
    ".opus": "audio/ogg",
    ".ogg": "audio/ogg",
    ".oga": "audio/ogg",
    ".wav": "audio/wav",
    ".flac": "audio/flac",
}
MEDIA_CHUNK_SIZE = 256 * 1024
RANGE_HEADER_RE = re.compile(r"^bytes=(\d*)-(\d*)$", re.IGNORECASE)

settings_lock = threading.Lock()
history_lock = threading.Lock()
jobs_lock = threading.Lock()
jobs_save_lock = threading.Lock()
scheduler_lock = threading.Lock()
queue_cond = threading.Condition()

settings = {
    "download_dir": str(Path.home() / "Downloads" / "VDM"),
    "max_concurrent": 2,
    "use_aria2": True,
    "speed_limit_kbps": 0,
    "schedule_enabled": False,
    "schedule_time": "02:00",
    "shutdown_when_done": False,
    "minimize_to_tray": True,
    "clipboard_watch": True,
    "start_with_windows": False,
}
history = []
jobs = {}
active_downloads = 0
app_window = None
desktop_ctrl = None
_http_server = None
_exiting = threading.Event()
_last_jobs_save = 0.0
shutdown_pending = False
last_schedule_fire_date = None
scheduled_run_active = False


def validate_schedule_time(value):
    return isinstance(value, str) and bool(SCHEDULE_TIME_RE.match(value))


def load_settings():
    global settings
    default_dir = str(Path.home() / "Downloads" / "VDM")
    loaded = {
        "download_dir": default_dir,
        "max_concurrent": 2,
        "use_aria2": True,
        "speed_limit_kbps": 0,
        "schedule_enabled": False,
        "schedule_time": "02:00",
        "shutdown_when_done": False,
        "minimize_to_tray": True,
        "clipboard_watch": True,
        "start_with_windows": False,
    }
    if SETTINGS_FILE.is_file():
        try:
            data = json.loads(SETTINGS_FILE.read_text(encoding="utf-8"))
            if isinstance(data, dict):
                d = data.get("download_dir")
                mc = data.get("max_concurrent")
                ua = data.get("use_aria2")
                sl = data.get("speed_limit_kbps")
                se = data.get("schedule_enabled")
                st = data.get("schedule_time")
                swd = data.get("shutdown_when_done")
                mtt = data.get("minimize_to_tray")
                cw = data.get("clipboard_watch")
                sww = data.get("start_with_windows")
                if isinstance(d, str) and d.strip():
                    loaded["download_dir"] = d.strip()
                if isinstance(mc, int) and not isinstance(mc, bool) and 1 <= mc <= 5:
                    loaded["max_concurrent"] = mc
                if isinstance(ua, bool):
                    loaded["use_aria2"] = ua
                if isinstance(sl, int) and not isinstance(sl, bool) and 0 <= sl <= 1000000:
                    loaded["speed_limit_kbps"] = sl
                if isinstance(se, bool):
                    loaded["schedule_enabled"] = se
                if validate_schedule_time(st):
                    loaded["schedule_time"] = st
                if isinstance(swd, bool):
                    loaded["shutdown_when_done"] = swd
                if isinstance(mtt, bool):
                    loaded["minimize_to_tray"] = mtt
                if isinstance(cw, bool):
                    loaded["clipboard_watch"] = cw
                if isinstance(sww, bool):
                    loaded["start_with_windows"] = sww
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
    if any(ord(c) < 32 or ord(c) == 127 for c in url):
        return None
    parsed = urllib.parse.urlsplit(url)
    if parsed.scheme.lower() not in ("http", "https") or not parsed.netloc:
        return None
    return url


def sanitize_filename(name):
    if not isinstance(name, str):
        return "dosya"
    cleaned = re.sub(r'[<>:"/\\|?*\x00-\x1f\x7f]', "", name)
    cleaned = cleaned.strip().rstrip(". ")
    if cleaned in ("", ".", ".."):
        return "dosya"
    stem = cleaned.split(".", 1)[0].upper()
    if stem in WINDOWS_RESERVED_NAMES:
        cleaned = "_" + cleaned
    if len(cleaned) > 180:
        base, ext = os.path.splitext(cleaned)
        if ext and len(ext) <= 20:
            cleaned = base[: 180 - len(ext)].rstrip(". ") + ext
        else:
            cleaned = cleaned[:180].rstrip(". ")
    return cleaned if cleaned not in ("", ".", "..") else "dosya"


def serialize_job(job):
    return {k: v for k, v in job.items() if not k.startswith("_")}


def _job_to_disk(job):
    rec = serialize_job(job)
    for k in ("_dir", "_out", "_referer"):
        if job.get(k) is not None:
            rec[k] = job[k]
    return rec


def save_jobs(force=False):
    global _last_jobs_save
    with jobs_save_lock:
        now = time.monotonic()
        if not force and (now - _last_jobs_save) < 2.0:
            return
        with jobs_lock:
            snapshot = [
                _job_to_disk(j)
                for j in jobs.values()
                if j.get("status") in PERSIST_STATUSES
            ]
        tmp = JOBS_FILE.with_suffix(".tmp")
        try:
            tmp.write_text(
                json.dumps(snapshot, ensure_ascii=False, indent=2),
                encoding="utf-8",
            )
            os.replace(tmp, JOBS_FILE)
            _last_jobs_save = now
        except OSError:
            pass


def load_jobs():
    if not JOBS_FILE.is_file():
        return
    try:
        data = json.loads(JOBS_FILE.read_text(encoding="utf-8"))
    except Exception:
        return
    if not isinstance(data, list):
        return

    default_dir = get_settings()["download_dir"]
    for rec in data:
        if not isinstance(rec, dict):
            continue
        url = validate_url(rec.get("url"))
        if not url:
            continue
        job_id = rec.get("id")
        if not isinstance(job_id, str) or not job_id:
            job_id = str(uuid.uuid4())

        kind = rec.get("kind", "media")
        if kind not in ("file", "media"):
            kind = "media"
        raw_status = rec.get("status")
        if raw_status not in PERSIST_STATUSES:
            continue
        status = "scheduled" if raw_status == "scheduled" else "paused"

        mode = rec.get("mode", "video")
        if mode not in ("video", "audio"):
            mode = "video"
        height = rec.get("height")
        if not (isinstance(height, int) and not isinstance(height, bool) and height > 0):
            height = None
        container = rec.get("container", "mp4")
        if container not in ("mp4", "mkv", "webm"):
            container = "mp4"
        audio_format = rec.get("audio_format", "mp3")
        if audio_format not in ("mp3", "m4a", "opus"):
            audio_format = "mp3"

        raw_dir = rec.get("_dir")
        job_dir = raw_dir.strip() if isinstance(raw_dir, str) and raw_dir.strip() else default_dir
        raw_out = rec.get("_out")
        job_out = sanitize_filename(raw_out) if isinstance(raw_out, str) and raw_out.strip() else None
        if not job_out and isinstance(rec.get("filename"), str) and rec["filename"]:
            job_out = sanitize_filename(os.path.basename(rec["filename"]))
        referer = validate_url(rec.get("_referer")) if rec.get("_referer") else None
        try:
            options = parse_download_options(rec)
        except ValueError:
            options = dict(DOWNLOAD_OPTION_DEFAULTS)

        gid = None
        if kind == "file":
            if engine_aria2.available():
                try:
                    os.makedirs(job_dir, exist_ok=True)
                    headers = [f"Referer: {referer}"] if referer else None
                    gid = engine_aria2.add(url, job_dir, out=job_out, headers=headers, paused=True)
                except Exception:
                    gid = None
            else:
                kind = "media"

        job = {
            "id": job_id,
            "kind": kind,
            "url": url,
            "mode": mode,
            "height": height if mode == "video" else None,
            "container": container,
            "audio_format": audio_format,
            "playlist": bool(rec.get("playlist", False)),
            **options,
            "status": status,
            "percent": float(rec.get("percent") or 0.0),
            "speed": None,
            "eta": None,
            "downloaded_bytes": int(rec.get("downloaded_bytes") or 0),
            "total_bytes": rec.get("total_bytes") if isinstance(rec.get("total_bytes"), int) else None,
            "filename": rec.get("filename") if isinstance(rec.get("filename"), str) else None,
            "title": rec.get("title") if isinstance(rec.get("title"), str) and rec["title"] else url,
            "playlist_index": rec.get("playlist_index"),
            "playlist_count": rec.get("playlist_count"),
            "connections": 0,
            "error": None,
            "created_at": float(rec.get("created_at") or time.time()),
            "finished_at": None,
            "_cancelled": False,
            "_paused": status == "paused",
            "_gid": gid,
            "_dir": job_dir,
            "_out": job_out,
            "_referer": referer,
            "_gen": 0,
            "_op_seq": 0,
        }
        with jobs_lock:
            jobs[job_id] = job


def is_job_cancelled(job_id):
    with jobs_lock:
        job = jobs.get(job_id)
        return bool(job and job.get("_cancelled"))


def is_job_paused(job_id):
    with jobs_lock:
        job = jobs.get(job_id)
        return bool(job and job.get("_paused"))


def update_job(job_id, **fields):
    status_changed = False
    with jobs_lock:
        job = jobs.get(job_id)
        if job is not None:
            if "status" in fields and fields["status"] != job.get("status"):
                status_changed = True
            job.update(fields)
    if status_changed:
        save_jobs(force=True)
    elif fields:
        save_jobs(force=False)


def _update_job_if_gen(job_id, gen, **fields):
    status_changed = False
    with jobs_lock:
        job = jobs.get(job_id)
        if job is None or job.get("_gen", 0) != gen:
            return
        if "status" in fields and fields["status"] != job.get("status"):
            status_changed = True
        job.update(fields)
    if status_changed:
        save_jobs(force=True)
    elif fields:
        save_jobs(force=False)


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


DOWNLOAD_OPTION_DEFAULTS = {
    "audio_bitrate": "192",
    "download_subtitles": False,
    "subtitle_langs": "tr,en",
    "embed_metadata": False,
    "embed_thumbnail": False,
    "playlist_items": None,
    "clip_start": None,
    "clip_end": None,
}
PLAYLIST_ITEMS_RE = re.compile(r"^[0-9,\-\s]{1,64}$")
THUMBNAIL_EMBED_EXTS = ("mp4", "mkv", "m4a", "mp3", "opus", "flac")
BATCH_MAX_URLS = 25


def parse_download_options(src):
    """Validate optional yt-dlp extras; missing keys fall back to defaults so old clients keep working."""
    opts = dict(DOWNLOAD_OPTION_DEFAULTS)
    bitrate = src.get("audio_bitrate")
    if bitrate is not None:
        if str(bitrate) not in ("128", "192", "256", "320"):
            raise ValueError("Geçersiz ses bit hızı.")
        opts["audio_bitrate"] = str(bitrate)
    for key in ("download_subtitles", "embed_metadata", "embed_thumbnail"):
        opts[key] = bool(src.get(key, False))
    langs = src.get("subtitle_langs")
    if isinstance(langs, str):
        cleaned = [re.sub(r"[^a-zA-Z0-9_-]", "", part)[:20] for part in langs.split(",")]
        cleaned = [c for c in cleaned if c][:20]
        if cleaned:
            opts["subtitle_langs"] = ",".join(cleaned)
    items = src.get("playlist_items")
    if items not in (None, ""):
        if not isinstance(items, str) or not PLAYLIST_ITEMS_RE.match(items):
            raise ValueError("Geçersiz oynatma listesi öğeleri.")
        opts["playlist_items"] = "".join(items.split()) or None
    start, end = src.get("clip_start"), src.get("clip_end")
    if start not in (None, "") or end not in (None, ""):
        try:
            start, end = float(start), float(end)
        except (TypeError, ValueError):
            raise ValueError("Geçersiz kesit aralığı.")
        if not (math.isfinite(end) and 0 <= start < end):
            raise ValueError("Geçersiz kesit aralığı.")
        opts["clip_start"], opts["clip_end"] = start, end
    return opts


def run_download_job(job_id, gen=0):
    global active_downloads

    with queue_cond:
        while True:
            if is_job_cancelled(job_id):
                _update_job_if_gen(job_id, gen, status="cancelled", speed=None, eta=None)
                return
            if is_job_paused(job_id):
                _update_job_if_gen(job_id, gen, status="paused", speed=None, eta=None)
                return
            max_conc = get_settings()["max_concurrent"]
            if active_downloads < max_conc:
                active_downloads += 1
                break
            queue_cond.wait()

    try:
        with jobs_lock:
            job = jobs.get(job_id)
            if not job or job.get("_gen", 0) != gen:
                return
            if job.get("_cancelled"):
                job["status"] = "cancelled"
                job["speed"] = None
                job["eta"] = None
                return
            if job.get("_paused"):
                job["status"] = "paused"
                job["speed"] = None
                job["eta"] = None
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
            if is_job_cancelled(job_id) or is_job_paused(job_id):
                raise yt_dlp.utils.DownloadCancelled("Durduruldu")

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
                _update_job_if_gen(job_id, gen, **updates)

        def postprocessor_hook(d):
            if is_job_cancelled(job_id) or is_job_paused(job_id):
                raise yt_dlp.utils.DownloadCancelled("Durduruldu")

            info_dict = d.get("info_dict") or {}
            fp = info_dict.get("filepath") or info_dict.get("_filename")
            if fp:
                captured_path["path"] = fp

            st = d.get("status")
            if st in ("started", "processing"):
                _update_job_if_gen(job_id, gen, status="processing", speed=None, eta=None)
            elif st == "finished" and fp:
                _update_job_if_gen(job_id, gen, filename=fp)

        speed_limit_bps = int(cfg.get("speed_limit_kbps", 0) or 0) * 1024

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
        if params.get("_referer"):
            ydl_opts["http_headers"] = {"Referer": params["_referer"]}
        if speed_limit_bps > 0:
            ydl_opts["ratelimit"] = speed_limit_bps
        if FFMPEG:
            ydl_opts["ffmpeg_location"] = os.path.dirname(FFMPEG)
        clipping = params.get("clip_start") is not None and params.get("clip_end") is not None
        # aria2 fetches whole files, so ranged (clip) downloads go through yt-dlp/ffmpeg
        using_aria2 = bool(cfg.get("use_aria2") and ARIA2C) and not clipping
        if using_aria2:
            aria_args = [
                "-c",
                "-x8",
                "-s8",
                "-j8",
                "-k1M",
                "--max-tries=5",
                "--retry-wait=2",
                "--file-allocation=none",
                "--summary-interval=1",
                "--console-log-level=warn",
            ]
            if speed_limit_bps > 0:
                aria_args.append(f"--max-download-limit={speed_limit_bps}")
            ydl_opts["external_downloader"] = {"http": ARIA2C, "https": ARIA2C}
            ydl_opts["external_downloader_args"] = {"aria2c": aria_args}

        if params["mode"] == "audio":
            ydl_opts["format"] = "bestaudio/best"
            ydl_opts["postprocessors"] = [
                {
                    "key": "FFmpegExtractAudio",
                    "preferredcodec": params["audio_format"],
                    "preferredquality": params.get("audio_bitrate") or "192",
                }
            ]
            out_ext = params["audio_format"]
        else:
            h = params["height"]
            if h:
                ydl_opts["format"] = (
                    f"bestvideo[height<={h}]+bestaudio/best[height<={h}]/best"
                )
            else:
                ydl_opts["format"] = "bestvideo+bestaudio/best"
            ydl_opts["merge_output_format"] = params["container"]
            out_ext = params["container"]

        postprocessors = ydl_opts.setdefault("postprocessors", [])
        if params.get("download_subtitles"):
            ydl_opts["writesubtitles"] = True
            ydl_opts["writeautomaticsub"] = True
            ydl_opts["subtitleslangs"] = (params.get("subtitle_langs") or "tr,en").split(",")
        if params.get("embed_metadata"):
            postprocessors.append({"key": "FFmpegMetadata"})
        if params.get("embed_thumbnail") and out_ext in THUMBNAIL_EMBED_EXTS:
            ydl_opts["writethumbnail"] = True
            postprocessors.append({"key": "EmbedThumbnail"})
        if params.get("playlist_items"):
            ydl_opts["playlist_items"] = params["playlist_items"]
        if clipping:
            ydl_opts["download_ranges"] = yt_dlp.utils.download_range_func(
                None, [(params["clip_start"], params["clip_end"])]
            )
            ydl_opts["force_keyframes_at_cuts"] = True

        _update_job_if_gen(job_id, gen, status="downloading")

        try:
            with yt_dlp.YoutubeDL(ydl_opts) as ydl:
                info = ydl.extract_info(params["url"], download=True)
        except yt_dlp.utils.DownloadError as exc:
            if (
                using_aria2
                and "aria2c" in str(exc).lower()
                and not is_job_cancelled(job_id)
                and not is_job_paused(job_id)
            ):
                fallback_opts = dict(ydl_opts)
                fallback_opts.pop("external_downloader", None)
                fallback_opts.pop("external_downloader_args", None)
                _update_job_if_gen(job_id, gen, status="downloading", speed=None, eta=None, error=None)
                with yt_dlp.YoutubeDL(fallback_opts) as ydl:
                    info = ydl.extract_info(params["url"], download=True)
            else:
                raise

        if is_job_cancelled(job_id):
            _update_job_if_gen(job_id, gen, status="cancelled", speed=None, eta=None)
            return
        if is_job_paused(job_id):
            _update_job_if_gen(job_id, gen, status="paused", speed=None, eta=None)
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
            if job is not None and job.get("_gen", 0) == gen:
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

        save_jobs(force=True)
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
                "kind": "media",
            }
        )
    except yt_dlp.utils.DownloadCancelled:
        if is_job_paused(job_id) and not is_job_cancelled(job_id):
            _update_job_if_gen(job_id, gen, status="paused", speed=None, eta=None, error=None)
        else:
            _update_job_if_gen(job_id, gen, status="cancelled", speed=None, eta=None, error=None)
    except Exception as exc:
        if is_job_cancelled(job_id):
            _update_job_if_gen(job_id, gen, status="cancelled", speed=None, eta=None, error=None)
        elif is_job_paused(job_id):
            _update_job_if_gen(job_id, gen, status="paused", speed=None, eta=None, error=None)
        else:
            _update_job_if_gen(
                job_id,
                gen,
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
    requested_kind = params.get("kind", "media")
    use_file_engine = requested_kind == "file" and engine_aria2.available()
    kind = "file" if use_file_engine else "media"
    schedule = bool(params.get("schedule", False))

    cfg = get_settings()
    download_dir = cfg["download_dir"]
    os.makedirs(download_dir, exist_ok=True)

    gid = None
    out_name = params.get("filename") if kind == "file" else None
    referer = params.get("referer")
    if kind == "file":
        headers = [f"Referer: {referer}"] if referer else None
        gid = engine_aria2.add(
            params["url"],
            download_dir,
            out=out_name,
            headers=headers,
            paused=schedule,
        )

    job = {
        "id": job_id,
        "kind": kind,
        "url": params["url"],
        "mode": params.get("mode", "video"),
        "height": params.get("height"),
        "container": params.get("container", "mp4"),
        "audio_format": params.get("audio_format", "mp3"),
        "playlist": bool(params.get("playlist", False)),
        **{k: params.get(k, v) for k, v in DOWNLOAD_OPTION_DEFAULTS.items()},
        "status": "scheduled" if schedule else "queued",
        "percent": 0.0,
        "speed": None,
        "eta": None,
        "downloaded_bytes": 0,
        "total_bytes": None,
        "filename": None,
        "title": params.get("title") or out_name or params["url"],
        "playlist_index": None,
        "playlist_count": None,
        "connections": 0,
        "error": None,
        "created_at": time.time(),
        "finished_at": None,
        "_cancelled": False,
        "_paused": False,
        "_gid": gid,
        "_dir": download_dir,
        "_out": out_name,
        "_referer": referer,
        "_gen": 0,
        "_op_seq": 0,
    }
    with jobs_lock:
        jobs[job_id] = job

    save_jobs(force=True)

    if kind == "media" and not schedule:
        worker = threading.Thread(target=run_download_job, args=(job_id, 0), daemon=True)
        worker.start()
    return job_id


def pause_job(job_id):
    with jobs_lock:
        job = jobs.get(job_id)
        if not job:
            return None
        if job["status"] not in ("queued", "downloading", "processing"):
            return True
        kind = job.get("kind", "media")
        gid = job.get("_gid")
        job["_op_seq"] = job.get("_op_seq", 0) + 1
        if kind == "media":
            job["_paused"] = True
            job["status"] = "paused"
            job["speed"] = None
            job["eta"] = None

    if kind == "file":
        if gid and engine_aria2.available():
            try:
                engine_aria2.pause(gid)
            except Exception:
                pass
        with jobs_lock:
            job = jobs.get(job_id)
            if job and not job.get("_cancelled") and job["status"] not in ("finished", "error", "cancelled"):
                job["status"] = "paused"
                job["speed"] = None
                job["eta"] = None
                job["_op_seq"] = job.get("_op_seq", 0) + 1
    else:
        with queue_cond:
            queue_cond.notify_all()

    save_jobs(force=True)
    return True


def resume_job(job_id):
    with jobs_lock:
        job = jobs.get(job_id)
        if not job:
            return None
        if job["status"] not in ("paused", "scheduled"):
            return True
        kind = job.get("kind", "media")
        gid = job.get("_gid")
        url = job["url"]
        dl_dir = job.get("_dir") or get_settings()["download_dir"]
        out_name = job.get("_out")
        referer = job.get("_referer")
        job["_paused"] = False
        job["_cancelled"] = False
        job["error"] = None
        job["status"] = "queued"
        job["_op_seq"] = job.get("_op_seq", 0) + 1
        job["_gen"] = job.get("_gen", 0) + 1
        gen = job["_gen"]

    if kind == "media":
        worker = threading.Thread(target=run_download_job, args=(job_id, gen), daemon=True)
        worker.start()
    elif engine_aria2.available():
        if gid:
            try:
                engine_aria2.unpause(gid)
            except Exception:
                pass
            with jobs_lock:
                job = jobs.get(job_id)
                if job and not job.get("_cancelled"):
                    job["_op_seq"] = job.get("_op_seq", 0) + 1
        else:
            try:
                os.makedirs(dl_dir, exist_ok=True)
                headers = [f"Referer: {referer}"] if referer else None
                new_gid = engine_aria2.add(url, dl_dir, out=out_name, headers=headers, paused=False)
                with jobs_lock:
                    if job_id in jobs:
                        jobs[job_id]["_gid"] = new_gid
                        jobs[job_id]["_op_seq"] = jobs[job_id].get("_op_seq", 0) + 1
            except Exception as exc:
                update_job(job_id, status="error", error=str(exc) or "Devam ettirilemedi.")

    save_jobs(force=True)
    return True


def start_all_scheduled_jobs():
    with jobs_lock:
        ids = [jid for jid, j in jobs.items() if j["status"] == "scheduled"]
    count = 0
    for jid in ids:
        if resume_job(jid):
            count += 1
    return count


def pause_all_jobs():
    with jobs_lock:
        ids = [jid for jid, j in jobs.items() if j["status"] in ("queued", "downloading", "processing")]
    count = 0
    for jid in ids:
        if pause_job(jid):
            count += 1
    return count


def resume_all_jobs():
    with jobs_lock:
        ids = [jid for jid, j in jobs.items() if j["status"] == "paused"]
    count = 0
    for jid in ids:
        if resume_job(jid):
            count += 1
    return count


def _safe_delete_in_dir(path_str, allowed_dir):
    if not path_str or not isinstance(path_str, str):
        return
    try:
        dl_dir = Path(allowed_dir).resolve()
        target = (dl_dir / path_str).resolve()
        if target == dl_dir or not target.is_relative_to(dl_dir):
            return
        if not target.is_file():
            return
    except OSError:
        return
    for _ in range(5):
        try:
            target.unlink(missing_ok=True)
            return
        except OSError:
            time.sleep(0.1)


def aria2_poller_loop():
    while True:
        time.sleep(1)
        if not engine_aria2.available():
            continue

        with jobs_lock:
            targets = [
                (jid, j["_gid"], j.get("_op_seq", 0))
                for jid, j in jobs.items()
                if j.get("kind") == "file"
                and j.get("_gid")
                and j["status"] not in ("finished", "error", "cancelled")
            ]

        if not targets:
            continue

        any_changed = False
        any_updated = False
        pending_history = []

        for jid, gid, op_seq in targets:
            try:
                st = engine_aria2.status(gid)
            except Exception:
                continue
            if not isinstance(st, dict):
                continue

            aria_status = st.get("status", "")
            mapped = ARIA_STATUS_MAP.get(aria_status)
            if not mapped:
                continue

            try:
                total = int(st.get("totalLength") or 0)
            except (TypeError, ValueError):
                total = 0
            try:
                completed = int(st.get("completedLength") or 0)
            except (TypeError, ValueError):
                completed = 0
            try:
                speed = int(st.get("downloadSpeed") or 0)
            except (TypeError, ValueError):
                speed = 0
            try:
                connections = int(st.get("connections") or 0)
            except (TypeError, ValueError):
                connections = 0

            files = st.get("files")
            fpath = None
            if isinstance(files, list) and files and isinstance(files[0], dict):
                p = files[0].get("path")
                if isinstance(p, str) and p:
                    fpath = p
            error_msg = st.get("errorMessage") or ""

            percent = min(100.0, round(completed * 100.0 / total, 1)) if total > 0 else 0.0
            if aria_status == "active" and speed > 0 and total > 0 and completed <= total:
                eta = int((total - completed) / speed)
            elif aria_status == "complete":
                eta = 0
            else:
                eta = None

            with jobs_lock:
                job = jobs.get(jid)
                if (
                    not job
                    or job.get("_cancelled")
                    or job.get("_op_seq", 0) != op_seq
                    or job["status"] in ("finished", "error", "cancelled")
                ):
                    continue

                new_status = "scheduled" if (mapped == "paused" and job["status"] == "scheduled") else mapped
                if new_status != job["status"]:
                    any_changed = True
                any_updated = True

                job["status"] = new_status
                if fpath and job.get("title") == job.get("url"):
                    job["title"] = os.path.basename(fpath)
                job["downloaded_bytes"] = completed
                if total > 0:
                    job["total_bytes"] = total
                job["percent"] = 100.0 if new_status == "finished" else percent
                job["speed"] = speed if new_status == "downloading" else None
                job["eta"] = 0 if new_status == "finished" else eta
                job["connections"] = connections
                if fpath:
                    job["filename"] = fpath

                if new_status == "finished":
                    job["finished_at"] = time.time()
                    final_path = fpath or job.get("filename")
                    file_size = None
                    if final_path and os.path.isfile(final_path):
                        try:
                            file_size = os.path.getsize(final_path)
                        except OSError:
                            file_size = None
                    if file_size is not None:
                        job["total_bytes"] = file_size
                        job["downloaded_bytes"] = file_size
                    final_size = file_size or job.get("total_bytes") or job.get("downloaded_bytes")
                    pending_history.append(
                        {
                            "id": jid,
                            "title": job.get("title") or (os.path.basename(final_path) if final_path else job["url"]),
                            "url": job["url"],
                            "path": final_path,
                            "mode": "file",
                            "height": None,
                            "date": datetime.now().isoformat(timespec="seconds"),
                            "size": final_size,
                            "kind": "file",
                        }
                    )
                elif new_status == "error":
                    job["error"] = error_msg or "Bilinmeyen indirme hatası"
                    job["speed"] = None
                    job["eta"] = None
                elif new_status == "cancelled":
                    job["speed"] = None
                    job["eta"] = None

        for entry in pending_history:
            append_history(entry)
        if any_changed:
            save_jobs(force=True)
        elif any_updated:
            save_jobs(force=False)


def scheduler_loop():
    global last_schedule_fire_date, scheduled_run_active, shutdown_pending
    while True:
        time.sleep(15)
        cfg = get_settings()
        now = datetime.now()
        today = now.date().isoformat()
        hm = now.strftime("%H:%M")

        should_start = False
        with scheduler_lock:
            if (
                cfg.get("schedule_enabled")
                and hm == cfg.get("schedule_time")
                and last_schedule_fire_date != today
            ):
                last_schedule_fire_date = today
                should_start = True

        if should_start:
            started = start_all_scheduled_jobs()
            if started > 0:
                with scheduler_lock:
                    scheduled_run_active = True

        with scheduler_lock:
            check_shutdown = (
                scheduled_run_active
                and bool(cfg.get("shutdown_when_done"))
                and not shutdown_pending
            )

        if check_shutdown:
            with jobs_lock:
                still_running = any(
                    j["status"] in ("queued", "downloading", "processing", "scheduled")
                    for j in jobs.values()
                )
            if not still_running:
                with scheduler_lock:
                    scheduled_run_active = False
                    shutdown_pending = True
                try:
                    creationflags = subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0
                    subprocess.Popen(
                        ["shutdown", "/s", "/t", "120", "/c", "VDM indirmeler tamamlandi"],
                        stdout=subprocess.DEVNULL,
                        stderr=subprocess.DEVNULL,
                        creationflags=creationflags,
                    )
                except Exception:
                    pass


def parse_content_disposition_filename(cd):
    if not cd:
        return None
    m_ext = re.search(r"filename\*\s*=\s*([^;]+)", cd, flags=re.IGNORECASE)
    if m_ext:
        raw = m_ext.group(1).strip().strip('"').strip("'")
        if "''" in raw:
            charset, _, encoded = raw.partition("''")
            return urllib.parse.unquote(encoded, encoding=charset or "utf-8", errors="replace")
        parts = raw.split("'", 2)
        if len(parts) == 3:
            return urllib.parse.unquote(parts[2], encoding=parts[0] or "utf-8", errors="replace")
        return urllib.parse.unquote(raw)
    m_quoted = re.search(r'filename\s*=\s*"([^"]+)"', cd, flags=re.IGNORECASE)
    if m_quoted:
        return m_quoted.group(1)
    m_plain = re.search(r"filename\s*=\s*([^;\s]+)", cd, flags=re.IGNORECASE)
    if m_plain:
        return m_plain.group(1).strip('"').strip("'")
    return None


def probe_file_info(url, referer=None):
    def _request(method, extra_headers=None):
        headers = {"User-Agent": USER_AGENT}
        if referer:
            headers["Referer"] = referer
        if extra_headers:
            headers.update(extra_headers)
        req = urllib.request.Request(url, headers=headers, method=method)
        with urllib.request.urlopen(req, timeout=10) as resp:
            return resp.status, resp.headers, resp.geturl()

    try:
        status, headers, final_url = _request("HEAD")
    except Exception:
        try:
            status, headers, final_url = _request("GET", {"Range": "bytes=0-0"})
        except Exception:
            return None

    raw_ct = (headers.get("Content-Type") or "").strip()
    content_type = raw_ct.split(";", 1)[0].strip().lower()

    if content_type in ("text/html", "application/xhtml", "application/xhtml+xml") or "xhtml" in content_type:
        return None

    url_paths = (
        urllib.parse.urlsplit(url).path.lower(),
        urllib.parse.urlsplit(final_url or url).path.lower(),
    )
    if any(p.endswith(".m3u8") or p.endswith(".mpd") for p in url_paths):
        return None
    if "mpegurl" in content_type or "dash" in content_type:
        return None

    cd_name = parse_content_disposition_filename(headers.get("Content-Disposition"))
    if cd_name:
        cd_base = cd_name.replace("\\", "/").rsplit("/", 1)[-1]
        filename = sanitize_filename(cd_base)
    else:
        seg = urllib.parse.urlsplit(final_url or url).path.rstrip("/").rsplit("/", 1)[-1]
        seg = urllib.parse.unquote(seg)
        filename = sanitize_filename(seg) if seg else "dosya"

    filesize = None
    content_range = headers.get("Content-Range") or ""
    m_range = re.search(r"/(\d+)\s*$", content_range)
    if m_range:
        filesize = int(m_range.group(1))
    elif status != 206:
        cl = (headers.get("Content-Length") or "").strip()
        if cl.isdigit():
            filesize = int(cl)

    accept_ranges = (headers.get("Accept-Ranges") or "").lower()
    resumable = (status == 206) or ("bytes" in accept_ranges)

    return {
        "kind": "file",
        "title": filename,
        "filesize": filesize,
        "content_type": content_type or "application/octet-stream",
        "resumable": resumable,
    }


def fetch_video_info(url, referer=None):
    ydl_opts = {
        "quiet": True,
        "no_warnings": True,
        "noplaylist": False,
        "extract_flat": "in_playlist",
        "skip_download": True,
    }
    if referer:
        ydl_opts["http_headers"] = {"Referer": referer}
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

    fps_by_height = {}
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
            fps = fmt.get("fps")
            if isinstance(fps, (int, float)) and fps > 0:
                fps_by_height[str(h)] = max(fps_by_height.get(str(h), 0), int(fps))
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
        "kind": "media",
        "title": info.get("title") or "Başlıksız",
        "thumbnail": thumbnail,
        "duration": info.get("duration"),
        "uploader": info.get("uploader") or info.get("channel") or info.get("uploader_id") or "",
        "extractor": info.get("extractor_key") or info.get("extractor") or "",
        "is_playlist": is_playlist,
        "entry_count": entry_count,
        "heights": heights,
        "filesizes": filesizes,
        "fps_by_height": fps_by_height,
        "subtitles": sorted(
            set(info.get("subtitles") or {}) | set(info.get("automatic_captions") or {})
        )[:30],
        "chapters_count": len(info.get("chapters") or []),
        "view_count": info.get("view_count"),
        "is_live": bool(info.get("is_live")),
    }


def resolve_url_info(url, referer=None):
    file_info = probe_file_info(url, referer=referer)
    if file_info is not None:
        return file_info
    return fetch_video_info(url, referer=referer)


def request_shutdown():
    if _exiting.is_set():
        return
    _exiting.set()

    ctrl = desktop_ctrl
    if ctrl is not None:
        ctrl.stop_background()
        ctrl.close_browser()

    save_jobs(force=True)
    engine_aria2.stop()

    win = app_window
    if win is not None:
        try:
            win.destroy()
        except Exception:
            pass

    srv = _http_server
    if srv is not None:
        try:
            srv.shutdown()
        except Exception:
            pass


def resolve_media_path(item_id):
    if not isinstance(item_id, str) or not item_id or "\x00" in item_id:
        return None, None, (400, "Geçersiz kimlik.")

    target_path = None
    with jobs_lock:
        job = jobs.get(item_id)
        if job and job.get("status") == "finished":
            target_path = job.get("filename")

    if not target_path:
        with history_lock:
            for item in reversed(history):
                if item.get("id") == item_id:
                    target_path = item.get("path")
                    break

    if not target_path or not isinstance(target_path, str):
        return None, None, (404, "Medya dosyası bulunamadı.")

    try:
        dl_dir = Path(get_settings()["download_dir"]).resolve()
        resolved = Path(target_path).resolve()
    except OSError:
        return None, None, (404, "Dosya yolu çözümlenemedi.")

    if resolved == dl_dir or not resolved.is_relative_to(dl_dir):
        return None, None, (403, "Dosya indirme klasörü dışında.")

    if not resolved.exists() or not resolved.is_file():
        return None, None, (404, "Medya dosyası diskte bulunamadı.")

    ctype = MEDIA_MIME_TYPES.get(resolved.suffix.lower())
    if not ctype:
        return None, None, (403, "Desteklenmeyen medya uzantısı.")

    return resolved, ctype, None


SUBTITLE_EXTS = (".vtt", ".srt")
SRT_TIME_RE = re.compile(r"(\d{2}:\d{2}:\d{2}),(\d{3})")


def list_library():
    with jobs_lock:
        ids = [jid for jid, j in jobs.items() if j.get("status") == "finished"]
    with history_lock:
        ids += [h.get("id") for h in reversed(history)]
        titles = {h.get("id"): h.get("title") for h in history}
    items, seen = [], set()
    for item_id in ids:
        if item_id in seen:
            continue
        seen.add(item_id)
        resolved, ctype, err = resolve_media_path(item_id)
        if err:
            continue
        try:
            st = resolved.stat()
        except OSError:
            continue
        items.append({
            "id": item_id,
            "title": titles.get(item_id) or resolved.stem,
            "name": resolved.name,
            "size": st.st_size,
            "mtime": st.st_mtime,
            "type": ctype,
            "url": f"/media/{urllib.parse.quote(item_id, safe='')}",
        })
    return items


def find_subtitles(media_path):
    # yt-dlp writes sidecars as "<stem>.<lang>.vtt" next to the media file
    prefix = media_path.stem + "."
    try:
        return sorted(
            p for p in media_path.parent.iterdir()
            if p.is_file() and p.suffix.lower() in SUBTITLE_EXTS and p.name.startswith(prefix)
        )
    except OSError:
        return []


def sidecar_subtitles(media_path):
    lang_start = len(media_path.stem) + 1
    return [
        {"index": i, "name": p.name, "lang": p.name[lang_start:-len(p.suffix)] or "und"}
        for i, p in enumerate(find_subtitles(media_path))
    ]


def run_tool(args, timeout):
    # returns CompletedProcess (bytes stdout) or None when the tool could not run / timed out
    try:
        return subprocess.run(
            args,
            stdin=subprocess.DEVNULL,
            stdout=subprocess.PIPE,
            stderr=subprocess.DEVNULL,
            creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0,
            timeout=timeout,
        )
    except (OSError, subprocess.TimeoutExpired):
        return None


media_cache_lock = threading.Lock()
meta_cache = {}
thumb_cache = {}


def cache_get(cache, key):
    with media_cache_lock:
        if key in cache:
            cache[key] = cache.pop(key)  # move to newest
            return cache[key]
    return None


def cache_put(cache, key, value, limit):
    with media_cache_lock:
        cache.pop(key, None)
        cache[key] = value
        while len(cache) > limit:
            del cache[next(iter(cache))]


def _num(value, cast=float):
    try:
        out = cast(value)
    except (TypeError, ValueError):
        return None
    return out if math.isfinite(out) else None


def _fps(rate):
    num, _, den = (rate or "").partition("/")
    num, den = _num(num), _num(den or 1)
    return round(num / den, 3) if num and den else None


def probe_media(path, size):
    meta = {
        "duration": None, "width": None, "height": None, "fps": None, "bitrate": None,
        "video_codec": None, "audio_codec": None, "audio_channels": None, "sample_rate": None,
        "format_name": None, "size": size, "chapters": [], "subtitle_tracks": [],
    }
    if not FFPROBE:
        return meta
    proc = run_tool(
        [FFPROBE, "-v", "quiet", "-print_format", "json",
         "-show_format", "-show_streams", "-show_chapters", str(path)],
        timeout=10,
    )
    try:
        data = json.loads(proc.stdout) if proc and proc.returncode == 0 else {}
    except ValueError:
        data = {}
    fmt = data.get("format") or {}
    meta["duration"] = _num(fmt.get("duration"))
    meta["bitrate"] = _num(fmt.get("bit_rate"), int)
    meta["format_name"] = fmt.get("format_name")
    for s in data.get("streams") or []:
        kind, tags = s.get("codec_type"), s.get("tags") or {}
        if kind == "video" and meta["video_codec"] is None and not (s.get("disposition") or {}).get("attached_pic"):
            meta["video_codec"] = s.get("codec_name")
            meta["width"], meta["height"] = s.get("width"), s.get("height")
            meta["fps"] = _fps(s.get("avg_frame_rate")) or _fps(s.get("r_frame_rate"))
        elif kind == "audio" and meta["audio_codec"] is None:
            meta["audio_codec"] = s.get("codec_name")
            meta["audio_channels"] = s.get("channels")
            meta["sample_rate"] = _num(s.get("sample_rate"), int)
        elif kind == "subtitle":
            meta["subtitle_tracks"].append({
                "index": s.get("index"),
                "language": tags.get("language"),
                "title": tags.get("title"),
                "codec": s.get("codec_name"),
            })
    for c in data.get("chapters") or []:
        meta["chapters"].append({
            "title": (c.get("tags") or {}).get("title"),
            "start": _num(c.get("start_time")),
            "end": _num(c.get("end_time")),
        })
    return meta


def unique_path(directory, stem, suffix):
    candidate = directory / f"{stem}{suffix}"
    n = 2
    while candidate.exists():
        candidate = directory / f"{stem} ({n}){suffix}"
        n += 1
    return candidate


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

    def serve_static(self, url_path, head_only=False):
        rel = "index.html" if url_path == "/" else urllib.parse.unquote(url_path).lstrip("/")
        if "\x00" in rel or os.path.isabs(rel):
            if head_only:
                self.send_head_only(403)
            else:
                self.send_json(403, {"error": "Erişim reddedildi."})
            return

        target = (STATIC_DIR / rel).resolve()
        if not target.is_relative_to(STATIC_DIR):
            if head_only:
                self.send_head_only(403)
            else:
                self.send_json(403, {"error": "Erişim reddedildi."})
            return
        if not target.is_file():
            if head_only:
                self.send_head_only(404)
            else:
                self.send_json(404, {"error": "Dosya bulunamadı."})
            return

        ext = target.suffix.lower()
        ctype = MIME_OVERRIDES.get(ext) or mimetypes.guess_type(str(target))[0] or "application/octet-stream"
        data = target.read_bytes()
        self.send_response(200)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-cache, no-store, must-revalidate")
        self.end_headers()
        if not head_only:
            self.wfile.write(data)

    def send_head_only(self, status, extra_headers=None):
        self.send_response(status)
        self.send_header("Content-Length", "0")
        self.send_header("Cache-Control", "no-store")
        if extra_headers:
            for k, v in extra_headers.items():
                self.send_header(k, v)
        self.end_headers()

    def handle_media(self, media_id, head_only=False):
        resolved, ctype, err = resolve_media_path(media_id)
        if err:
            status, msg = err
            if head_only:
                self.send_head_only(status)
            else:
                self.send_json(status, {"error": msg})
            return

        try:
            file_size = resolved.stat().st_size
        except OSError:
            if head_only:
                self.send_head_only(404)
            else:
                self.send_json(404, {"error": "Dosya okunamadı."})
            return

        range_header = self.headers.get("Range")
        start = 0
        end = file_size - 1
        status_code = 200

        if range_header is not None:
            m = RANGE_HEADER_RE.match(range_header.strip())
            if not m:
                self.send_head_only(416, {"Content-Range": f"bytes */{file_size}"})
                return
            start_s, end_s = m.groups()
            if (not start_s and not end_s) or file_size == 0:
                self.send_head_only(416, {"Content-Range": f"bytes */{file_size}"})
                return
            if not start_s:
                suffix = int(end_s)
                if suffix <= 0:
                    self.send_head_only(416, {"Content-Range": f"bytes */{file_size}"})
                    return
                start = max(0, file_size - suffix)
                end = file_size - 1
            elif not end_s:
                start = int(start_s)
                if start >= file_size:
                    self.send_head_only(416, {"Content-Range": f"bytes */{file_size}"})
                    return
                end = file_size - 1
            else:
                start = int(start_s)
                end = int(end_s)
                if start > end or start >= file_size:
                    self.send_head_only(416, {"Content-Range": f"bytes */{file_size}"})
                    return
                end = min(end, file_size - 1)
            status_code = 206

        length = 0 if file_size == 0 else (end - start + 1)

        try:
            self.send_response(status_code)
            self.send_header("Content-Type", ctype)
            self.send_header("Accept-Ranges", "bytes")
            if status_code == 206:
                self.send_header("Content-Range", f"bytes {start}-{end}/{file_size}")
            self.send_header("Content-Length", str(length))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()

            if head_only or length == 0:
                return

            remaining = length
            with open(resolved, "rb") as fh:
                if start > 0:
                    fh.seek(start)
                while remaining > 0:
                    chunk = fh.read(min(MEDIA_CHUNK_SIZE, remaining))
                    if not chunk:
                        break
                    self.wfile.write(chunk)
                    remaining -= len(chunk)
        except (ConnectionAbortedError, BrokenPipeError, ConnectionResetError):
            return

    def handle_get_disk(self):
        dl_dir = Path(get_settings()["download_dir"])
        try:
            os.makedirs(dl_dir, exist_ok=True)
            target = dl_dir
        except OSError:
            target = dl_dir
            while not target.exists() and target.parent != target:
                target = target.parent
        try:
            usage = shutil.disk_usage(str(target))
        except OSError as exc:
            self.send_json(500, {"error": f"Disk bilgisi alınamadı: {exc}"})
            return
        self.send_json(200, {"total": usage.total, "used": usage.used, "free": usage.free})

    def do_HEAD(self):
        try:
            path = urllib.parse.urlsplit(self.path).path
            if path.startswith("/media/"):
                media_id = urllib.parse.unquote(path[len("/media/"):])
                if not media_id or "/" in media_id:
                    self.send_head_only(404)
                    return
                self.handle_media(media_id, head_only=True)
            elif path.startswith("/api/"):
                self.send_head_only(404)
            else:
                self.serve_static(path, head_only=True)
        except (ConnectionAbortedError, BrokenPipeError, ConnectionResetError):
            return
        except Exception:
            self.send_head_only(500)

    def do_GET(self):
        try:
            path = urllib.parse.urlsplit(self.path).path
            if path == "/api/ping":
                self.send_json(200, {"ok": True, "app": "VDM", "version": "2.1.0"})
            elif path == "/api/settings":
                payload = get_settings()
                payload["aria2_available"] = bool(ARIA2C)
                payload["extension_dir"] = str(EXTENSION_DIR)
                with scheduler_lock:
                    payload["shutdown_pending"] = shutdown_pending
                self.send_json(200, payload)
            elif path == "/api/disk":
                self.handle_get_disk()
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
            elif path == "/api/offers":
                payload = desktop_ctrl.pop_offers() if desktop_ctrl is not None else []
                self.send_json(200, payload)
            elif path == "/api/library":
                self.send_json(200, list_library())
            elif path.startswith("/api/media/") and len(path.strip("/").split("/")) >= 4:
                self.handle_media_api("GET", path.strip("/").split("/"))
            elif path.startswith("/media/"):
                media_id = urllib.parse.unquote(path[len("/media/"):])
                if not media_id or "/" in media_id:
                    self.send_json(404, {"error": "Medya bulunamadı."})
                    return
                self.handle_media(media_id, head_only=False)
            elif path.startswith("/api/"):
                self.send_json(404, {"error": "Uç nokta bulunamadı."})
            else:
                self.serve_static(path)
        except (ConnectionAbortedError, BrokenPipeError, ConnectionResetError):
            return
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
            elif path == "/api/download-batch":
                self.handle_post_download_batch(body)
            elif path == "/api/window-theme":
                self.handle_post_window_theme(body)
            elif path == "/api/jobs/clear":
                self.handle_clear_jobs()
            elif path == "/api/jobs/pause-all":
                self.send_json(200, {"ok": True, "count": pause_all_jobs()})
            elif path == "/api/jobs/resume-all":
                self.send_json(200, {"ok": True, "count": resume_all_jobs()})
            elif path == "/api/jobs/start-scheduled":
                self.send_json(200, {"ok": True, "count": start_all_scheduled_jobs()})
            elif path == "/api/abort-shutdown":
                self.handle_abort_shutdown()
            elif path == "/api/open":
                self.handle_open_file(body)
            elif path == "/api/open-file":
                self.handle_open_media_file(body)
            elif path.startswith("/api/media/") and len(path.strip("/").split("/")) >= 4:
                self.handle_media_api("POST", path.strip("/").split("/"), body)
            elif path == "/api/open-folder":
                self.handle_open_folder()
            elif path == "/api/open-extension-folder":
                self.handle_open_extension_folder()
            elif path == "/api/external":
                self.handle_post_external(body)
            elif path == "/api/browser/open":
                self.handle_post_browser_open(body)
            elif path == "/api/shutdown":
                self.send_json(200, {"ok": True})
                threading.Thread(target=request_shutdown, daemon=True).start()
            elif path.startswith("/api/jobs/"):
                parts = path.strip("/").split("/")
                if len(parts) == 4 and parts[3] == "cancel":
                    self.handle_cancel_job(parts[2])
                elif len(parts) == 4 and parts[3] == "retry":
                    self.handle_retry_job(parts[2])
                elif len(parts) == 4 and parts[3] == "pause":
                    self.handle_pause_job(parts[2])
                elif len(parts) == 4 and parts[3] == "resume":
                    self.handle_resume_job(parts[2])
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
        global last_schedule_fire_date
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

        if "speed_limit_kbps" in body:
            sl = body["speed_limit_kbps"]
            if not isinstance(sl, int) or isinstance(sl, bool) or not (0 <= sl <= 1000000):
                self.send_json(400, {"error": "Hız sınırı 0 ile 1000000 KB/s arasında olmalıdır."})
                return

        if "schedule_enabled" in body and not isinstance(body["schedule_enabled"], bool):
            self.send_json(400, {"error": "schedule_enabled geçerli bir mantıksal değer olmalıdır."})
            return

        if "schedule_time" in body and not validate_schedule_time(body["schedule_time"]):
            self.send_json(400, {"error": "Zamanlayıcı saati HH:MM (24 saat) biçiminde olmalıdır."})
            return

        if "shutdown_when_done" in body and not isinstance(body["shutdown_when_done"], bool):
            self.send_json(400, {"error": "shutdown_when_done geçerli bir mantıksal değer olmalıdır."})
            return

        if "minimize_to_tray" in body and not isinstance(body["minimize_to_tray"], bool):
            self.send_json(400, {"error": "minimize_to_tray geçerli bir mantıksal değer olmalıdır."})
            return

        if "clipboard_watch" in body and not isinstance(body["clipboard_watch"], bool):
            self.send_json(400, {"error": "clipboard_watch geçerli bir mantıksal değer olmalıdır."})
            return

        if "start_with_windows" in body and not isinstance(body["start_with_windows"], bool):
            self.send_json(400, {"error": "start_with_windows geçerli bir mantıksal değer olmalıdır."})
            return

        try:
            os.makedirs(dl_dir, exist_ok=True)
        except OSError as exc:
            self.send_json(400, {"error": f"Klasör oluşturulamadı: {exc}"})
            return

        if "start_with_windows" in body:
            try:
                desktop.set_start_with_windows(body["start_with_windows"], __file__)
            except OSError as exc:
                self.send_json(400, {"error": f"Windows başlangıç ayarı güncellenemedi: {exc}"})
                return

        with settings_lock:
            prev_schedule_time = settings.get("schedule_time", "02:00")
            new_cfg = {
                "download_dir": dl_dir,
                "max_concurrent": mc,
                "use_aria2": body["use_aria2"] if "use_aria2" in body else settings.get("use_aria2", True),
                "speed_limit_kbps": (
                    body["speed_limit_kbps"]
                    if "speed_limit_kbps" in body
                    else settings.get("speed_limit_kbps", 0)
                ),
                "schedule_enabled": (
                    body["schedule_enabled"]
                    if "schedule_enabled" in body
                    else settings.get("schedule_enabled", False)
                ),
                "schedule_time": (
                    body["schedule_time"]
                    if "schedule_time" in body
                    else settings.get("schedule_time", "02:00")
                ),
                "shutdown_when_done": (
                    body["shutdown_when_done"]
                    if "shutdown_when_done" in body
                    else settings.get("shutdown_when_done", False)
                ),
                "minimize_to_tray": (
                    body["minimize_to_tray"]
                    if "minimize_to_tray" in body
                    else settings.get("minimize_to_tray", True)
                ),
                "clipboard_watch": (
                    body["clipboard_watch"]
                    if "clipboard_watch" in body
                    else settings.get("clipboard_watch", True)
                ),
                "start_with_windows": (
                    body["start_with_windows"]
                    if "start_with_windows" in body
                    else settings.get("start_with_windows", False)
                ),
            }
            settings.update(new_cfg)
            save_settings_file(dict(settings))

        if new_cfg["schedule_time"] != prev_schedule_time:
            with scheduler_lock:
                last_schedule_fire_date = None

        if engine_aria2.available():
            try:
                engine_aria2.set_global(
                    speed_limit_bps=new_cfg["speed_limit_kbps"] * 1024,
                    max_concurrent=new_cfg["max_concurrent"],
                )
            except Exception:
                pass

        with queue_cond:
            queue_cond.notify_all()

        self.send_json(200, new_cfg)

    def handle_post_info(self, body):
        url = validate_url(body.get("url"))
        if not url:
            self.send_json(400, {"error": "Geçerli bir http veya https bağlantısı girin."})
            return
        referer = body.get("referer")
        if referer is not None and referer != "":
            referer = validate_url(referer)
            if not referer:
                self.send_json(400, {"error": "Geçersiz referer bağlantısı."})
                return
        else:
            referer = None
        try:
            info = resolve_url_info(url, referer=referer)
            self.send_json(200, info)
        except Exception as exc:
            self.send_json(400, {"error": str(exc) or "Bağlantı analiz edilemedi."})

    def handle_post_external(self, body):
        url = validate_url(body.get("url"))
        if not url:
            self.send_json(400, {"error": "Geçerli bir http veya https bağlantısı girin."})
            return
        referer = body.get("referer")
        if referer is not None and referer != "":
            referer = validate_url(referer)
            if not referer:
                self.send_json(400, {"error": "Geçersiz referer bağlantısı."})
                return
        else:
            referer = None
        title = body.get("title")
        if title is not None:
            if not isinstance(title, str):
                self.send_json(400, {"error": "Geçersiz başlık."})
                return
            title = title.strip()[:300]
        if desktop_ctrl is None:
            self.send_json(503, {"error": "Uygulama penceresi hazır değil."})
            return
        threading.Thread(
            target=desktop_ctrl.analyze_external,
            args=(url, referer),
            daemon=True,
        ).start()
        self.send_json(200, {"ok": True})

    def handle_post_browser_open(self, body):
        url = validate_url(body.get("url"))
        if not url:
            self.send_json(400, {"error": "Geçerli bir http veya https bağlantısı girin."})
            return
        if desktop_ctrl is None:
            self.send_json(503, {"error": "Tarayıcı şu anda kullanılamıyor."})
            return
        threading.Thread(target=desktop_ctrl.open_browser, args=(url,), daemon=True).start()
        self.send_json(200, {"ok": True})

    @staticmethod
    def build_download_params(body, url):
        """Validate a download request body for an already-validated url; raises ValueError(message)."""
        kind = body.get("kind", "media")
        if kind not in ("file", "media"):
            raise ValueError("Geçersiz indirme türü.")

        schedule = body.get("schedule", False)
        if not isinstance(schedule, bool):
            raise ValueError("Geçersiz zamanlama değeri.")

        referer = body.get("referer")
        if referer is not None and referer != "":
            referer = validate_url(referer)
            if not referer:
                raise ValueError("Geçersiz referer bağlantısı.")
        else:
            referer = None

        filename = body.get("filename")
        if filename is not None:
            if not isinstance(filename, str):
                raise ValueError("Geçersiz dosya adı.")
            filename = sanitize_filename(filename) if filename.strip() else None

        mode = body.get("mode", "video")
        if mode not in ("video", "audio"):
            raise ValueError("Geçersiz indirme modu.")

        height = body.get("height")
        if height is not None:
            if not isinstance(height, int) or isinstance(height, bool) or height <= 0:
                raise ValueError("Geçersiz çözünürlük değeri.")

        container = body.get("container", "mp4")
        if container not in ("mp4", "mkv", "webm"):
            raise ValueError("Geçersiz video kapsayıcısı.")

        audio_format = body.get("audio_format", "mp3")
        if audio_format not in ("mp3", "m4a", "opus"):
            raise ValueError("Geçersiz ses formatı.")

        playlist = bool(body.get("playlist", False))
        title = body.get("title")
        if not isinstance(title, str) or not title.strip():
            title = filename or url
        else:
            title = title.strip()[:300]

        return {
            "kind": kind,
            "url": url,
            "filename": filename,
            "referer": referer,
            "schedule": schedule,
            "mode": mode,
            "height": height if mode == "video" else None,
            "container": container,
            "audio_format": audio_format,
            "playlist": playlist,
            "title": title,
            **parse_download_options(body),
        }

    def handle_post_download(self, body):
        url = validate_url(body.get("url"))
        if not url:
            self.send_json(400, {"error": "Geçerli bir http veya https bağlantısı girin."})
            return
        try:
            params = self.build_download_params(body, url)
        except ValueError as exc:
            self.send_json(400, {"error": str(exc)})
            return

        try:
            job_id = enqueue_job(params)
        except Exception as exc:
            self.send_json(500, {"error": str(exc) or "İndirme başlatılamadı."})
            return
        self.send_json(200, {"id": job_id})

    def handle_post_download_batch(self, body):
        raw_urls = body.get("urls")
        if not isinstance(raw_urls, list) or not raw_urls:
            self.send_json(400, {"error": "URL listesi bekleniyor."})
            return
        urls = []
        for raw in raw_urls:
            url = validate_url(raw)
            if not url:
                self.send_json(400, {"error": "Geçerli bir http veya https bağlantısı girin."})
                return
            if url not in urls:
                urls.append(url)
        if len(urls) > BATCH_MAX_URLS:
            self.send_json(400, {"error": f"En fazla {BATCH_MAX_URLS} bağlantı eklenebilir."})
            return
        # per-url title/filename would collide across the batch; each job is titled by its url
        shared = {k: v for k, v in body.items() if k not in ("urls", "url", "title", "filename")}
        try:
            params_list = [self.build_download_params(shared, url) for url in urls]
        except ValueError as exc:
            self.send_json(400, {"error": str(exc)})
            return

        ids = []
        try:
            for params in params_list:
                ids.append(enqueue_job(params))
        except Exception as exc:
            self.send_json(500, {"error": str(exc) or "İndirme başlatılamadı.", "ids": ids})
            return
        self.send_json(200, {"ok": True, "ids": ids, "count": len(ids)})

    def handle_post_window_theme(self, body):
        bg, accent = body.get("bg"), body.get("accent")
        titlebar.apply_theme(bg, accent)  # ignores invalid colors / non-Windows by design
        self.send_json(200, {"ok": True})

    def handle_pause_job(self, job_id):
        res = pause_job(job_id)
        if res is None:
            self.send_json(404, {"error": "Görev bulunamadı."})
            return
        self.send_json(200, {"ok": True})

    def handle_resume_job(self, job_id):
        res = resume_job(job_id)
        if res is None:
            self.send_json(404, {"error": "Görev bulunamadı."})
            return
        self.send_json(200, {"ok": True})

    def handle_cancel_job(self, job_id):
        with jobs_lock:
            job = jobs.get(job_id)
            if not job:
                self.send_json(404, {"error": "Görev bulunamadı."})
                return
            if job["status"] in ("finished", "error", "cancelled"):
                self.send_json(200, {"ok": True})
                return
            kind = job.get("kind", "media")
            gid = job.get("_gid")
            known_path = job.get("filename")
            job_out = job.get("_out")
            job_dir = job.get("_dir")
            job["_cancelled"] = True
            job["_paused"] = False
            job["_op_seq"] = job.get("_op_seq", 0) + 1
            if kind == "file" or job["status"] in ("queued", "paused", "scheduled"):
                job["status"] = "cancelled"
                job["speed"] = None
                job["eta"] = None

        if kind == "file":
            file_path = known_path
            if gid and engine_aria2.available():
                if not file_path:
                    try:
                        st = engine_aria2.status(gid)
                        files = st.get("files") if isinstance(st, dict) else None
                        if isinstance(files, list) and files and isinstance(files[0], dict):
                            file_path = files[0].get("path")
                    except Exception:
                        pass
                engine_aria2.remove(gid)
            dl_dir = get_settings()["download_dir"]
            if not file_path and job_out:
                file_path = os.path.join(job_dir or dl_dir, job_out)
            if file_path:
                _safe_delete_in_dir(file_path, dl_dir)
                _safe_delete_in_dir(file_path + ".aria2", dl_dir)
        else:
            with queue_cond:
                queue_cond.notify_all()

        save_jobs(force=True)
        self.send_json(200, {"ok": True})

    def handle_retry_job(self, job_id):
        with jobs_lock:
            job = jobs.get(job_id)
            if not job:
                self.send_json(404, {"error": "Görev bulunamadı."})
                return
            params = {
                "kind": job.get("kind", "media"),
                "url": job["url"],
                "filename": job.get("_out"),
                "referer": job.get("_referer"),
                "schedule": False,
                "mode": job["mode"],
                "height": job["height"],
                "container": job["container"],
                "audio_format": job["audio_format"],
                "playlist": job["playlist"],
                "title": job["title"],
            }

        try:
            new_id = enqueue_job(params)
        except Exception as exc:
            self.send_json(500, {"error": str(exc) or "Yeniden başlatılamadı."})
            return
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

    def handle_abort_shutdown(self):
        global shutdown_pending
        try:
            creationflags = subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0
            subprocess.run(
                ["shutdown", "/a"],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
                creationflags=creationflags,
                timeout=10,
            )
        except Exception:
            pass
        with scheduler_lock:
            shutdown_pending = False
        self.send_json(200, {"ok": True})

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

    def handle_open_media_file(self, body):
        resolved, _, err = resolve_media_path(body.get("id"))
        if err:
            status, msg = err
            self.send_json(status, {"error": msg})
            return
        os.startfile(str(resolved))
        self.send_json(200, {"ok": True})

    def send_bytes(self, ctype, data, cache_control="no-store"):
        self.send_response(200)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", cache_control)
        self.end_headers()
        self.wfile.write(data)

    def handle_media_api(self, method, parts, body=None):
        # parts: ["api", "media", <id>, <action>, (<index>)]
        resolved, ctype, err = resolve_media_path(urllib.parse.unquote(parts[2]))
        if err:
            status, msg = err
            self.send_json(status, {"error": msg})
            return
        action = parts[3]
        if method == "POST" and action == "reveal" and len(parts) == 4:
            subprocess.Popen(["explorer", f"/select,{resolved}"])
            self.send_json(200, {"ok": True})
        elif method == "GET" and action == "meta" and len(parts) == 4:
            st = resolved.stat()
            key = (str(resolved), st.st_mtime, st.st_size)
            meta = cache_get(meta_cache, key)
            if meta is None:
                meta = probe_media(resolved, st.st_size)
                if FFPROBE:  # don't pin the empty fallback in cache
                    cache_put(meta_cache, key, meta, 128)
            self.send_json(200, dict(meta, sidecar_subtitles=sidecar_subtitles(resolved)))
        elif method == "GET" and action == "thumb" and len(parts) == 4:
            self.handle_media_thumb(resolved, ctype)
        elif method == "GET" and action == "embedded-subtitle" and len(parts) == 5 and parts[4].isdigit():
            if not FFMPEG:
                self.send_json(503, {"error": "ffmpeg bulunamadı."})
                return
            proc = run_tool(
                [FFMPEG, "-hide_banner", "-loglevel", "error", "-i", str(resolved),
                 "-map", f"0:{int(parts[4])}", "-f", "webvtt", "pipe:1"],
                timeout=15,
            )
            if not proc or proc.returncode != 0 or not proc.stdout:
                self.send_json(404, {"error": "Gömülü altyazı çıkarılamadı."})
                return
            self.send_bytes("text/vtt; charset=utf-8", proc.stdout)
        elif method == "POST" and action == "clip" and len(parts) == 4:
            self.handle_media_clip(resolved, body or {})
        elif method == "GET" and action == "subtitles" and len(parts) == 4:
            self.send_json(200, sidecar_subtitles(resolved))
        elif method == "GET" and action == "subtitles" and len(parts) == 5 and parts[4].isdigit():
            subs = find_subtitles(resolved)
            idx = int(parts[4])
            if idx >= len(subs):
                self.send_json(404, {"error": "Altyazı bulunamadı."})
                return
            try:
                text = subs[idx].read_text(encoding="utf-8-sig", errors="replace")
            except OSError:
                self.send_json(404, {"error": "Altyazı okunamadı."})
                return
            if subs[idx].suffix.lower() == ".srt":
                text = "WEBVTT\n\n" + SRT_TIME_RE.sub(r"\1.\2", text.replace("\r\n", "\n"))
            data = text.encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "text/vtt; charset=utf-8")
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(data)
        else:
            self.send_json(404, {"error": "Uç nokta bulunamadı."})

    def handle_media_thumb(self, resolved, ctype):
        query = urllib.parse.parse_qs(urllib.parse.urlsplit(self.path).query)
        t = _num(query.get("t", ["3.0"])[0])
        w = _num(query.get("w", ["320"])[0], int)
        if t is None or t < 0 or w is None or not 120 <= w <= 640:
            self.send_json(400, {"error": "Geçersiz t veya w parametresi."})
            return
        if ctype.startswith("audio/"):
            self.send_json(404, {"error": "Ses dosyasının küçük resmi yok."})
            return
        if not FFMPEG:
            self.send_json(503, {"error": "ffmpeg bulunamadı."})
            return
        st = resolved.stat()
        key = (str(resolved), st.st_mtime, round(t, 1), w)
        data = cache_get(thumb_cache, key)
        if data is None:
            proc = run_tool(
                [FFMPEG, "-hide_banner", "-loglevel", "error", "-ss", f"{t:.3f}", "-i", str(resolved),
                 "-frames:v", "1", "-vf", f"scale={w}:-2", "-f", "image2", "-vcodec", "mjpeg",
                 "-q:v", "4", "pipe:1"],
                timeout=10,
            )
            data = proc.stdout if proc and proc.returncode == 0 else b""
            if not data:
                self.send_json(404, {"error": "Küçük resim oluşturulamadı."})
                return
            cache_put(thumb_cache, key, data, 160)
        self.send_bytes("image/jpeg", data, "private, max-age=3600")

    def handle_media_clip(self, resolved, body):
        start, end, title = body.get("start"), body.get("end"), body.get("title")
        if isinstance(start, bool) or isinstance(end, bool):
            start = end = None
        start, end = _num(start), _num(end)
        if start is None or end is None or not (0 <= start < end) or end - start > 3600:
            self.send_json(400, {"error": "Geçersiz aralık: 0 <= start < end ve en fazla 3600 sn olmalı."})
            return
        if not FFMPEG:
            self.send_json(503, {"error": "ffmpeg bulunamadı."})
            return
        if not isinstance(title, str) or not title.strip():
            title = f"{resolved.stem} [{start:g}-{end:g}]"
        title = title.strip()[:200]
        dl_dir = Path(get_settings()["download_dir"])
        os.makedirs(dl_dir, exist_ok=True)
        out = unique_path(dl_dir, sanitize_filename(title), resolved.suffix)
        base = [FFMPEG, "-hide_banner", "-loglevel", "error", "-n",
                "-ss", f"{start:.3f}", "-to", f"{end:.3f}", "-i", str(resolved)]
        ok = False
        for extra in (["-c", "copy", "-avoid_negative_ts", "make_zero"], []):
            proc = run_tool(base + extra + [str(out)], timeout=120)
            if proc and proc.returncode == 0 and out.is_file() and out.stat().st_size > 0:
                ok = True
                break
            try:
                out.unlink()
            except OSError:
                pass
        if not ok:
            self.send_json(500, {"error": "Klip oluşturulamadı."})
            return
        size = out.stat().st_size
        clip_id = str(uuid.uuid4())
        append_history({
            "id": clip_id,
            "title": title,
            "url": None,
            "path": str(out),
            "mode": "clip",
            "height": None,
            "date": datetime.now().isoformat(timespec="seconds"),
            "size": size,
            "kind": "media",
        })
        self.send_json(200, {"ok": True, "id": clip_id, "title": title, "filename": out.name,
                             "path": str(out), "size": size})

    def handle_open_folder(self):
        dl_dir = get_settings()["download_dir"]
        os.makedirs(dl_dir, exist_ok=True)
        os.startfile(dl_dir)
        self.send_json(200, {"ok": True})

    def handle_open_extension_folder(self):
        if not EXTENSION_DIR.is_dir():
            self.send_json(404, {"error": "Eklenti klasörü bulunamadı."})
            return
        os.startfile(str(EXTENSION_DIR))
        self.send_json(200, {"ok": True})


class ReusableThreadingHTTPServer(ThreadingHTTPServer):
    daemon_threads = True


def main():
    global app_window, desktop_ctrl, _http_server
    start_minimized = "--minimized" in sys.argv[1:]
    load_settings()
    load_history()

    cfg = get_settings()
    engine_aria2.ARIA2C = ARIA2C
    engine_aria2.start(cfg["max_concurrent"], cfg["speed_limit_kbps"] * 1024)
    load_jobs()

    threading.Thread(target=aria2_poller_loop, daemon=True).start()
    threading.Thread(target=scheduler_loop, daemon=True).start()

    url = f"http://{HOST}:{PORT}"
    try:
        server = ReusableThreadingHTTPServer((HOST, PORT), VDMHandler)
    except OSError:
        engine_aria2.stop()
        return
    _http_server = server
    print(f"VDM çalışıyor: {url}")

    server_thread = threading.Thread(target=server.serve_forever, daemon=True)
    server_thread.start()

    desktop_ctrl = desktop.DesktopController(
        static_dir=STATIC_DIR,
        get_settings=get_settings,
        validate_url=validate_url,
        sanitize_filename=sanitize_filename,
        resolve_info=resolve_url_info,
        enqueue_job=enqueue_job,
        pause_all_jobs=pause_all_jobs,
        resume_all_jobs=resume_all_jobs,
        request_shutdown=request_shutdown,
        is_exiting=_exiting.is_set,
    )

    app_window = webview.create_window(
        "VDM // Video Download Manager",
        url,
        width=1100,
        height=780,
        min_size=(420, 560),
        background_color="#000000",
        hidden=start_minimized,
    )
    app_window.events.shown += lambda: titlebar.style_window("VDM // Video Download Manager")
    desktop_ctrl.attach_main_window(app_window, hidden=start_minimized)
    desktop_ctrl.start()

    try:
        webview.start()
    except KeyboardInterrupt:
        print("\nVDM kapatılıyor...")
    finally:
        _exiting.set()
        if desktop_ctrl is not None:
            desktop_ctrl.stop_background()
            desktop_ctrl.close_browser()
        app_window = None
        save_jobs(force=True)
        engine_aria2.stop()
        server.shutdown()
        server.server_close()
        _http_server = None


if __name__ == "__main__":
    main()
