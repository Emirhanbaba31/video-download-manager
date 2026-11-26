import json
import os
from pathlib import Path
import secrets
import shutil
import socket
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.request

_FROZEN = getattr(sys, "frozen", False)
_BASE_DIR = Path(sys.executable if _FROZEN else __file__).resolve().parent
_BIN_DIR = Path(getattr(sys, "_MEIPASS", _BASE_DIR)) / "bin"


def _find_aria2c():
    bundled = _BIN_DIR / "aria2c.exe"
    return str(bundled) if bundled.is_file() else shutil.which("aria2c")


ARIA2C = _find_aria2c()

_lock = threading.RLock()
_proc = None
_port = None
_secret = None
_ready = False
_req_id = 0
_opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))

_STATUS_KEYS = [
    "status",
    "totalLength",
    "completedLength",
    "downloadSpeed",
    "connections",
    "files",
    "errorMessage",
    "errorCode",
]


class Aria2Error(RuntimeError):
    pass


def available():
    with _lock:
        return bool(_ready and _proc is not None and _proc.poll() is None)


def _rpc_call(method, params=None, timeout=10):
    global _req_id
    with _lock:
        if _port is None or _secret is None:
            raise Aria2Error("aria2c RPC çalışmıyor.")
        _req_id += 1
        req_id = str(_req_id)
        url = f"http://127.0.0.1:{_port}/jsonrpc"
        full_params = [f"token:{_secret}"]
        if params:
            full_params.extend(params)
        body = json.dumps(
            {
                "jsonrpc": "2.0",
                "id": req_id,
                "method": method,
                "params": full_params,
            }
        ).encode("utf-8")
        req = urllib.request.Request(
            url,
            data=body,
            headers={"Content-Type": "application/json"},
            method="POST",
        )
        try:
            with _opener.open(req, timeout=timeout) as resp:
                raw = resp.read()
        except urllib.error.HTTPError as exc:
            raw = exc.read() or b""
            try:
                err_data = json.loads(raw.decode("utf-8", errors="replace"))
                err = err_data.get("error") if isinstance(err_data, dict) else None
                if isinstance(err, dict):
                    raise Aria2Error(err.get("message") or str(err)) from exc
            except Aria2Error:
                raise
            except Exception:
                pass
            raise Aria2Error(f"aria2c HTTP {exc.code}") from exc
        except Exception as exc:
            raise Aria2Error(str(exc)) from exc

        try:
            data = json.loads(raw.decode("utf-8"))
        except Exception as exc:
            raise Aria2Error("Geçersiz aria2c JSON yanıtı.") from exc

        if isinstance(data, dict) and "error" in data and data["error"] is not None:
            err = data["error"]
            msg = err.get("message") if isinstance(err, dict) else str(err)
            raise Aria2Error(msg or "aria2c RPC hatası.")
        return data.get("result") if isinstance(data, dict) else None


def start(max_concurrent=2, speed_limit_bps=0):
    global _proc, _port, _secret, _ready
    with _lock:
        if available():
            return True
        if not ARIA2C:
            _ready = False
            return False

        try:
            with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sock:
                sock.bind(("127.0.0.1", 0))
                port = sock.getsockname()[1]
        except OSError:
            _ready = False
            return False

        secret = secrets.token_hex(16)
        mc = max(1, int(max_concurrent or 1))
        limit = max(0, int(speed_limit_bps or 0))

        cmd = [
            ARIA2C,
            "--enable-rpc",
            "--rpc-listen-all=false",
            f"--rpc-listen-port={port}",
            f"--rpc-secret={secret}",
            "--continue=true",
            # 16 trips per-IP rate limits (HTTP 429) on many hosts, especially on resume
            "--max-connection-per-server=8",
            "--split=8",
            "--max-tries=10",
            "--retry-wait=3",
            "--min-split-size=1M",
            "--file-allocation=none",
            "--auto-file-renaming=true",
            "--allow-overwrite=false",
            f"--max-concurrent-downloads={mc}",
            f"--max-overall-download-limit={limit}",
            f"--stop-with-process={os.getpid()}",
            "--console-log-level=warn",
        ]

        creationflags = subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0
        try:
            proc = subprocess.Popen(
                cmd,
                stdin=subprocess.DEVNULL,
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
                creationflags=creationflags,
            )
        except OSError:
            _ready = False
            return False

        _proc = proc
        _port = port
        _secret = secret
        _ready = False

        deadline = time.monotonic() + 5.0
        while time.monotonic() < deadline:
            if proc.poll() is not None:
                break
            try:
                res = _rpc_call("aria2.getVersion", timeout=1.5)
                if isinstance(res, dict) and "version" in res:
                    _ready = True
                    return True
            except Exception:
                time.sleep(0.1)

        stop()
        return False


def add(url, directory, out=None, headers=None, paused=False):
    opts = {
        "dir": str(directory),
        "pause": "true" if paused else "false",
    }
    if out:
        opts["out"] = str(out)
    if headers:
        opts["header"] = [str(h) for h in headers]
    return _rpc_call("aria2.addUri", [[str(url)], opts])


def pause(gid):
    return _rpc_call("aria2.forcePause", [str(gid)])


def unpause(gid):
    return _rpc_call("aria2.unpause", [str(gid)])


def remove(gid):
    gid_str = str(gid)
    try:
        _rpc_call("aria2.forceRemove", [gid_str])
    except Exception:
        pass
    try:
        _rpc_call("aria2.removeDownloadResult", [gid_str])
    except Exception:
        pass


def status(gid):
    return _rpc_call("aria2.tellStatus", [str(gid), _STATUS_KEYS])


def set_global(speed_limit_bps=None, max_concurrent=None):
    opts = {}
    if speed_limit_bps is not None:
        opts["max-overall-download-limit"] = str(max(0, int(speed_limit_bps)))
    if max_concurrent is not None:
        opts["max-concurrent-downloads"] = str(max(1, int(max_concurrent)))
    if not opts:
        return None
    return _rpc_call("aria2.changeGlobalOption", [opts])


def stop():
    global _proc, _port, _secret, _ready
    with _lock:
        proc = _proc
        was_ready = _ready
        if was_ready and proc is not None and proc.poll() is None:
            try:
                _rpc_call("aria2.shutdown", timeout=2)
            except Exception:
                pass
        _ready = False
        _port = None
        _secret = None
        _proc = None

    if proc is not None and proc.poll() is None:
        if was_ready:
            try:
                proc.wait(timeout=2)
                return
            except subprocess.TimeoutExpired:
                pass
        try:
            proc.terminate()
            proc.wait(timeout=2)
        except Exception:
            try:
                proc.kill()
            except Exception:
                pass
