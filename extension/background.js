"use strict";

const VDM_BASE = "http://127.0.0.1:8765";
const MENU_ID = "vdm-download";
const MAX_CANDIDATES = 50;
const BADGE_GREEN = "#00c46a";
const BADGE_RED = "#e53935";
const ERR_NOT_RUNNING = "VDM çalışmıyor - uygulamayı açın";

const MEDIA_EXTS = new Set([
  "mp4", "webm", "m4a", "mp3", "m3u8", "mpd", "mov", "mkv", "flac", "ogg",
]);
const AUDIO_EXTS = new Set(["m4a", "mp3", "flac", "ogg"]);
const SEGMENT_EXTS = new Set(["ts", "m4s", "aac"]);
const STREAM_MIME_TYPES = new Set([
  "application/vnd.apple.mpegurl",
  "application/x-mpegurl",
  "application/dash+xml",
]);

const tabQueues = new Map();

function tabKey(tabId) {
  return `tab_${tabId}`;
}

function enqueueTabOp(tabId, fn) {
  const prev = tabQueues.get(tabId) || Promise.resolve();
  const next = prev.then(fn, fn).finally(() => {
    if (tabQueues.get(tabId) === next) {
      tabQueues.delete(tabId);
    }
  });
  tabQueues.set(tabId, next);
  return next;
}

function isHttpUrl(raw) {
  if (typeof raw !== "string") return false;
  const trimmed = raw.trim();
  if (!trimmed || /^blob:/i.test(trimmed) || /^data:/i.test(trimmed)) return false;
  try {
    const u = new URL(trimmed);
    return u.protocol === "http:" || u.protocol === "https:";
  } catch (_) {
    return false;
  }
}

function isLocalVdmUrl(urlObj) {
  return (
    (urlObj.hostname === "127.0.0.1" || urlObj.hostname === "localhost") &&
    urlObj.port === "8765"
  );
}

function getPathExt(pathname) {
  const seg = pathname.slice(pathname.lastIndexOf("/") + 1);
  const dot = seg.lastIndexOf(".");
  if (dot <= 0 || dot === seg.length - 1) return "";
  return seg.slice(dot + 1);
}

function isSegmentRequest(pathname, search) {
  const ext = getPathExt(pathname);
  if (SEGMENT_EXTS.has(ext)) return true;
  if (search.includes("range=") || search.includes("bytestart=")) return true;
  if (
    pathname.includes("/seg-") ||
    pathname.includes("/segment") ||
    pathname.includes("/chunk") ||
    pathname.includes("/fragment") ||
    pathname.includes("-frag")
  ) {
    return true;
  }
  return false;
}

function getHeader(headers, name) {
  if (!Array.isArray(headers)) return "";
  const target = name.toLowerCase();
  for (const h of headers) {
    if (h && typeof h.name === "string" && h.name.toLowerCase() === target) {
      return typeof h.value === "string" ? h.value : "";
    }
  }
  return "";
}

function classifyMedia(ext, contentType) {
  const isHls =
    ext === "m3u8" ||
    contentType === "application/vnd.apple.mpegurl" ||
    contentType === "application/x-mpegurl";
  if (isHls) return "HLS";

  const isDash = ext === "mpd" || contentType === "application/dash+xml";
  if (isDash) return "DASH";

  const isAudio = AUDIO_EXTS.has(ext) || contentType.startsWith("audio/");
  if (isAudio) return "Ses";

  const isVideo = MEDIA_EXTS.has(ext) || contentType.startsWith("video/");
  if (isVideo) return "Video";

  return null;
}

function setTabBadge(tabId, count) {
  const text = count > 0 ? String(count) : "";
  chrome.action.setBadgeText({ tabId, text }).catch(() => {});
  if (count > 0) {
    chrome.action.setBadgeBackgroundColor({ tabId, color: BADGE_GREEN }).catch(() => {});
  }
}

function setErrorBadge(tabId) {
  const opts = typeof tabId === "number" && tabId >= 0 ? { tabId } : {};
  chrome.action.setBadgeText({ ...opts, text: "!" }).catch(() => {});
  chrome.action.setBadgeBackgroundColor({ ...opts, color: BADGE_RED }).catch(() => {});
}

async function restoreTabBadge(tabId) {
  chrome.action.setBadgeText({ text: "" }).catch(() => {});
  if (typeof tabId === "number" && tabId >= 0) {
    const key = tabKey(tabId);
    const data = await chrome.storage.session.get(key);
    const list = Array.isArray(data[key]) ? data[key] : [];
    setTabBadge(tabId, list.length);
  }
}

function onResponseStarted(details) {
  if (details.tabId < 0 || !details.url) return;
  if (!isHttpUrl(details.url)) return;

  let urlObj;
  try {
    urlObj = new URL(details.url);
  } catch (_) {
    return;
  }
  if (isLocalVdmUrl(urlObj)) return;

  let pathname = (urlObj.pathname || "").toLowerCase();
  try {
    pathname = decodeURIComponent(pathname).toLowerCase();
  } catch (_) {}
  const search = (urlObj.search || "").toLowerCase();

  if (isSegmentRequest(pathname, search)) return;

  const rawCt = getHeader(details.responseHeaders, "content-type");
  const contentType = rawCt.split(";")[0].trim().toLowerCase();
  const ext = getPathExt(pathname);

  const matchesExt = MEDIA_EXTS.has(ext);
  const matchesMime =
    contentType.startsWith("video/") ||
    contentType.startsWith("audio/") ||
    STREAM_MIME_TYPES.has(contentType);

  if (!matchesExt && !matchesMime) return;

  const mediaType = classifyMedia(ext, contentType);
  if (!mediaType) return;

  const rawLen = getHeader(details.responseHeaders, "content-length").trim();
  const parsedLen = /^\d+$/.test(rawLen) ? parseInt(rawLen, 10) : NaN;
  const size = Number.isFinite(parsedLen) && parsedLen > 0 ? parsedLen : null;

  const referer = isHttpUrl(details.documentUrl)
    ? details.documentUrl
    : isHttpUrl(details.initiator)
      ? details.initiator
      : "";

  const tabId = details.tabId;
  enqueueTabOp(tabId, async () => {
    const key = tabKey(tabId);
    const data = await chrome.storage.session.get(key);
    let list = Array.isArray(data[key]) ? data[key] : [];

    const existingIdx = list.findIndex((item) => item && item.url === details.url);
    if (existingIdx !== -1) {
      if (size !== null && list[existingIdx].size == null) {
        list[existingIdx].size = size;
        await chrome.storage.session.set({ [key]: list });
      }
      return;
    }

    list.push({
      url: details.url,
      type: mediaType,
      size,
      referer,
      ts: Date.now(),
    });
    if (list.length > MAX_CANDIDATES) {
      list = list.slice(list.length - MAX_CANDIDATES);
    }

    await chrome.storage.session.set({ [key]: list });
    setTabBadge(tabId, list.length);
  });
}

chrome.webRequest.onResponseStarted.addListener(
  onResponseStarted,
  {
    urls: ["<all_urls>"],
    types: ["media", "xmlhttprequest", "other", "object"],
  },
  ["responseHeaders"]
);

chrome.tabs.onUpdated.addListener((tabId, changeInfo) => {
  if (changeInfo.status === "loading" && changeInfo.url) {
    enqueueTabOp(tabId, async () => {
      await chrome.storage.session.remove(tabKey(tabId));
      setTabBadge(tabId, 0);
    });
  }
});

chrome.tabs.onRemoved.addListener((tabId) => {
  enqueueTabOp(tabId, async () => {
    await chrome.storage.session.remove(tabKey(tabId));
  });
});

chrome.runtime.onInstalled.addListener(() => {
  chrome.contextMenus.removeAll(() => {
    chrome.contextMenus.create(
      {
        id: MENU_ID,
        title: "VDM ile indir",
        contexts: ["link", "video", "audio", "page", "selection"],
      },
      () => {
        void chrome.runtime.lastError;
      }
    );
  });
});

chrome.contextMenus.onClicked.addListener((info, tab) => {
  if (info.menuItemId !== MENU_ID) return;

  const pageUrl = isHttpUrl(info.pageUrl)
    ? info.pageUrl
    : tab && isHttpUrl(tab.url)
      ? tab.url
      : "";
  const title = tab && typeof tab.title === "string" ? tab.title : "";

  let targetUrl = "";
  if ((info.mediaType === "video" || info.mediaType === "audio") && isHttpUrl(info.srcUrl)) {
    targetUrl = info.srcUrl;
  } else if (isHttpUrl(info.linkUrl)) {
    targetUrl = info.linkUrl;
  } else if (typeof info.selectionText === "string" && info.selectionText.trim()) {
    const sel = info.selectionText.trim();
    if (!isHttpUrl(sel)) return;
    targetUrl = sel;
  } else if (isHttpUrl(pageUrl)) {
    targetUrl = pageUrl;
  }

  if (!targetUrl) return;
  sendToVdm(targetUrl, pageUrl, title, tab ? tab.id : null);
});

async function sendToVdm(url, referer, title, tabId = null) {
  if (!isHttpUrl(url)) {
    return { ok: false, error: "Geçersiz bağlantı." };
  }

  const payload = { url: url.trim() };
  if (isHttpUrl(referer)) {
    payload.referer = referer.trim();
  }
  if (typeof title === "string" && title.trim()) {
    payload.title = title.trim().slice(0, 300);
  }

  try {
    const res = await fetch(`${VDM_BASE}/api/external`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(payload),
    });
    let data = {};
    try {
      data = await res.json();
    } catch (_) {}

    if (!res.ok) {
      const errMsg = data.error || `VDM hatası (HTTP ${res.status})`;
      await chrome.storage.session.set({ lastError: errMsg });
      setErrorBadge(tabId);
      return { ok: false, error: errMsg };
    }

    await chrome.storage.session.remove("lastError");
    await restoreTabBadge(tabId);
    return { ok: true };
  } catch (_) {
    await chrome.storage.session.set({ lastError: ERR_NOT_RUNNING });
    setErrorBadge(tabId);
    return { ok: false, error: ERR_NOT_RUNNING };
  }
}

async function pingVdm(tabId = null) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 2500);
  try {
    const res = await fetch(`${VDM_BASE}/api/ping`, {
      method: "GET",
      signal: controller.signal,
    });
    if (!res.ok) {
      return { ok: false, error: ERR_NOT_RUNNING };
    }
    const data = await res.json();
    if (data && data.ok) {
      await chrome.storage.session.remove("lastError");
      await restoreTabBadge(tabId);
      return { ok: true, app: data.app || "VDM", version: data.version || "2.0.0" };
    }
    return { ok: false, error: ERR_NOT_RUNNING };
  } catch (_) {
    return { ok: false, error: ERR_NOT_RUNNING };
  } finally {
    clearTimeout(timer);
  }
}

async function getCandidates(tabId) {
  const keys = ["lastError"];
  if (typeof tabId === "number" && tabId >= 0) {
    keys.push(tabKey(tabId));
  }
  const data = await chrome.storage.session.get(keys);
  const candidates =
    typeof tabId === "number" && tabId >= 0 && Array.isArray(data[tabKey(tabId)])
      ? data[tabKey(tabId)]
      : [];
  return {
    ok: true,
    candidates,
    lastError: typeof data.lastError === "string" ? data.lastError : null,
  };
}

function pickBestCandidate(candidates, referer) {
  if (!Array.isArray(candidates) || !candidates.length) return null;
  let pool = candidates;
  if (isHttpUrl(referer)) {
    const sameRef = candidates.filter((c) => c && c.referer === referer);
    if (sameRef.length) pool = sameRef;
  }
  const score = (c) => {
    if (!c || !isHttpUrl(c.url)) return -1;
    let s = 0;
    if (c.type === "HLS" || c.type === "DASH") s += 100;
    else if (c.type === "Video") s += 50;
    else if (c.type === "Ses") s += 10;
    if (/master|playlist|index/i.test(c.url)) s += 20;
    return s;
  };
  let best = null;
  let bestScore = -1;
  for (const c of pool) {
    const sc = score(c);
    if (sc >= bestScore) {
      bestScore = sc;
      best = c;
    }
  }
  return best;
}

chrome.runtime.onMessage.addListener((msg, sender, sendResponse) => {
  if (!msg || typeof msg !== "object") return false;

  if (msg.action === "getCandidates") {
    const tabId =
      typeof msg.tabId === "number"
        ? msg.tabId
        : sender.tab && typeof sender.tab.id === "number"
          ? sender.tab.id
          : -1;
    getCandidates(tabId).then(sendResponse, () =>
      sendResponse({ ok: false, candidates: [], lastError: null })
    );
    return true;
  }

  if (msg.action === "send") {
    const tabId =
      typeof msg.tabId === "number"
        ? msg.tabId
        : sender.tab && typeof sender.tab.id === "number"
          ? sender.tab.id
          : null;
    (async () => {
      let targetUrl = msg.url;
      let targetReferer = msg.referer;
      if (msg.preferCaptured && typeof tabId === "number" && tabId >= 0) {
        const res = await getCandidates(tabId);
        const best = pickBestCandidate(res.candidates, msg.referer);
        if (best && isHttpUrl(best.url)) {
          targetUrl = best.url;
          if (isHttpUrl(best.referer)) {
            targetReferer = best.referer;
          }
        }
      }
      return sendToVdm(targetUrl, targetReferer, msg.title, tabId);
    })().then(sendResponse, () =>
      sendResponse({ ok: false, error: ERR_NOT_RUNNING })
    );
    return true;
  }

  if (msg.action === "ping") {
    const tabId = typeof msg.tabId === "number" ? msg.tabId : null;
    pingVdm(tabId).then(sendResponse, () =>
      sendResponse({ ok: false, error: ERR_NOT_RUNNING })
    );
    return true;
  }

  return false;
});
