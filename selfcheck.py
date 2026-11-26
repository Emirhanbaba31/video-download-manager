"""Smoke test: run while server.py is running. python selfcheck.py"""
import json, time, urllib.request, urllib.error

BASE = "http://127.0.0.1:8765"
URL = "https://www.youtube.com/watch?v=jNQXAC9IVRw"  # 19 s public video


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
