"""Smoke test: run while server.py is running. python selfcheck.py"""
import json, os, time, urllib.request, urllib.error

BASE = "http://127.0.0.1:8765"
URL = "https://www.youtube.com/watch?v=jNQXAC9IVRw"  # 19 s public video
FILE_1MB = "https://speed.cloudflare.com/__down?bytes=1048576"
FILE_100MB = "https://www.python.org/ftp/python/3.12.8/python-3.12.8-amd64.exe"  # ~25 MB, supports Range


def call(path, body=None, method=None, headers=None):
    h = {"Content-Type": "application/json"} if headers is None else headers
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, headers=h, method=method or ("POST" if data else "GET"))
    try:
        with urllib.request.urlopen(req, timeout=120) as r:
            return r.status, json.loads(r.read())
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read() or b"{}")


# cross-site style write (text/plain) and rebinding Host must be refused
assert call("/api/settings", {"download_dir": "C:/x", "max_concurrent": 1}, headers={"Content-Type": "text/plain"})[0] == 403
assert call("/api/jobs", headers={"Host": "evil.com"})[0] == 403
assert call("/api/info", {"url": "file:///c:/windows"})[0] == 400

st, info = call("/api/info", {"url": URL})
assert st == 200 and info["heights"], info
print("info:", info["title"], info["heights"])

st, r = call("/api/download", {"url": URL, "mode": "video", "height": min(info["heights"]), "container": "mp4"})
jid = r["id"]
for _ in range(120):
    job = next(j for j in call("/api/jobs")[1] if j["id"] == jid)
    if job["status"] in ("finished", "error", "cancelled"):
        break
    time.sleep(1)
assert job["status"] == "finished", job
print("OK:", job["filename"], job["total_bytes"], "bytes")

# Direct file info + 1MB download
st, finfo = call("/api/info", {"url": FILE_1MB})
assert st == 200 and finfo.get("kind") == "file", finfo
print("file info:", finfo["title"], finfo.get("filesize"), finfo.get("content_type"))

st, r = call("/api/download", {"url": FILE_1MB, "kind": "file", "filename": finfo["title"]})
assert st == 200 and "id" in r, r
fjid = r["id"]
for _ in range(120):
    fjob = next(j for j in call("/api/jobs")[1] if j["id"] == fjid)
    if fjob["status"] in ("finished", "error", "cancelled"):
        break
    time.sleep(1)
assert fjob["status"] == "finished", fjob
assert fjob["filename"] and os.path.getsize(fjob["filename"]) == 1048576, fjob
print("OK file:", fjob["filename"], os.path.getsize(fjob["filename"]), "bytes")

# big download, throttled to 2 MB/s so it stays active: downloading -> pause -> resume (continues) -> cancel
cfg = call("/api/settings")[1]
for leftover in ("python-3.12.8-amd64.exe", "python-3.12.8-amd64.exe.aria2"):  # a complete earlier copy would finish instantly
    p = os.path.join(cfg["download_dir"], leftover)
    if os.path.exists(p):
        os.remove(p)
assert call("/api/settings", {"download_dir": cfg["download_dir"], "max_concurrent": cfg["max_concurrent"], "speed_limit_kbps": 2048})[0] == 200
st, r = call("/api/download", {"url": FILE_100MB, "kind": "file"})
assert st == 200 and "id" in r, r
big_id = r["id"]
for _ in range(30):
    bjob = next(j for j in call("/api/jobs")[1] if j["id"] == big_id)
    if bjob["status"] in ("downloading", "finished", "error", "cancelled"):
        break
    time.sleep(0.5)
assert bjob["status"] == "downloading", bjob

time.sleep(9)  # aria2 bursts at start, then throttles until the average settles at the limit
bjob = next(j for j in call("/api/jobs")[1] if j["id"] == big_id)
assert bjob["speed"] and bjob["speed"] < 2.6 * 1024 * 1024, ("speed limit not applied", bjob["speed"])
st, _ = call(f"/api/jobs/{big_id}/pause", {}, method="POST")
assert st == 200
deadline = time.monotonic() + 5.0
while time.monotonic() < deadline:
    bjob = next(j for j in call("/api/jobs")[1] if j["id"] == big_id)
    if bjob["status"] == "paused":
        break
    time.sleep(0.25)
assert bjob["status"] == "paused", bjob
paused_at = bjob["downloaded_bytes"]

st, _ = call(f"/api/jobs/{big_id}/resume", {}, method="POST")
assert st == 200
for _ in range(30):
    bjob = next(j for j in call("/api/jobs")[1] if j["id"] == big_id)
    if bjob["status"] in ("downloading", "finished", "error", "cancelled") and bjob["downloaded_bytes"]:
        break
    time.sleep(0.5)
assert bjob["status"] == "downloading", bjob
assert bjob["downloaded_bytes"] >= paused_at, ("resume restarted from zero", paused_at, bjob["downloaded_bytes"])

st, _ = call(f"/api/jobs/{big_id}/cancel", {}, method="POST")
assert st == 200
for _ in range(20):
    bjob = next(j for j in call("/api/jobs")[1] if j["id"] == big_id)
    if bjob["status"] == "cancelled":
        break
    time.sleep(0.25)
assert bjob["status"] == "cancelled", bjob
call("/api/settings", {"download_dir": cfg["download_dir"], "max_concurrent": cfg["max_concurrent"], "speed_limit_kbps": 0})
print("OK speed limit + pause/resume(continued from", paused_at, "bytes) + cancel")
