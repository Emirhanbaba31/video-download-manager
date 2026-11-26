(() => {
  "use strict";
  if (window.__VDM_INJECTED__) return;
  window.__VDM_INJECTED__ = true;

  const DOWNLOAD_EXTS = new Set([
    "zip", "rar", "7z", "exe", "msi", "iso", "pdf",
    "mp4", "mkv", "webm", "mov", "avi",
    "mp3", "m4a", "flac", "wav",
    "apk", "dmg",
  ]);
  const RESOURCE_EXTS = new Set([
    "mp4", "webm", "m4a", "mp3", "m3u8", "mpd", "mov", "mkv", "flac",
  ]);
  const VIDEO_EXTS = new Set(["mp4", "mkv", "webm", "mov", "avi"]);
  const AUDIO_EXTS = new Set(["mp3", "m4a", "flac", "wav"]);
  const HLS_EXTS = new Set(["m3u8", "mpd"]);

  const host = document.createElement("div");
  host.id = "vdm-browser-overlay-host";
  host.style.cssText =
    "all:initial;position:fixed;top:0;left:0;width:0;height:0;z-index:2147483647;pointer-events:none;";
  (document.documentElement || document.body).appendChild(host);

  const shadow = host.attachShadow({ mode: "closed" });

  const style = document.createElement("style");
  style.textContent = `
    :host {
      all: initial;
      font-family: "Segoe UI", system-ui, -apple-system, sans-serif;
    }
    * {
      box-sizing: border-box;
    }
    .vdm-bar {
      position: fixed;
      top: 0;
      left: 0;
      right: 0;
      height: 40px;
      background: rgba(5, 10, 6, 0.96);
      border-bottom: 1px solid #1f3b26;
      display: flex;
      align-items: center;
      gap: 6px;
      padding: 0 10px;
      z-index: 2147483647;
      pointer-events: auto;
      box-shadow: 0 4px 16px rgba(0, 0, 0, 0.65);
      color: #eef7f0;
      font-size: 13px;
    }
    .vdm-bar.hidden {
      display: none;
    }
    .vdm-btn {
      background: #101b12;
      color: #eef7f0;
      border: 1px solid #264a2d;
      border-radius: 6px;
      height: 28px;
      padding: 0 9px;
      font-size: 12px;
      font-weight: 600;
      font-family: inherit;
      cursor: pointer;
      white-space: nowrap;
      flex-shrink: 0;
    }
    .vdm-btn:hover:not(:disabled) {
      border-color: #00ff88;
      color: #00ff88;
    }
    .vdm-btn:disabled {
      opacity: 0.55;
      cursor: not-allowed;
    }
    .vdm-btn-accent {
      background: #00ff88;
      color: #021409;
      border-color: #00ff88;
    }
    .vdm-btn-accent:hover:not(:disabled) {
      filter: brightness(1.08);
      color: #021409;
    }
    .vdm-addr {
      flex: 1;
      min-width: 80px;
      height: 28px;
      background: #000000;
      color: #eef7f0;
      border: 1px solid #1b2e1f;
      border-radius: 6px;
      padding: 0 10px;
      font-size: 12px;
      font-family: "Cascadia Code", "Consolas", monospace;
      outline: none;
    }
    .vdm-addr:focus {
      border-color: #00ff88;
    }
    .vdm-expand-btn {
      position: fixed;
      top: 6px;
      right: 12px;
      height: 26px;
      padding: 0 10px;
      background: rgba(5, 10, 6, 0.92);
      color: #00ff88;
      border: 1px solid #00ff88;
      border-radius: 999px;
      font-size: 11px;
      font-weight: 700;
      font-family: "Cascadia Code", "Consolas", monospace;
      cursor: pointer;
      z-index: 2147483647;
      pointer-events: auto;
      box-shadow: 0 2px 12px rgba(0, 0, 0, 0.6);
    }
    .vdm-expand-btn.hidden {
      display: none;
    }
    .vdm-fab {
      position: fixed;
      right: 20px;
      bottom: 20px;
      width: 62px;
      height: 62px;
      border-radius: 50%;
      background: linear-gradient(135deg, #00ff88, #22c55e);
      color: #021409;
      border: 2px solid #021409;
      box-shadow: 0 6px 24px rgba(0, 255, 136, 0.42), 0 2px 10px rgba(0, 0, 0, 0.7);
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      gap: 1px;
      font-size: 12px;
      font-weight: 800;
      font-family: inherit;
      cursor: pointer;
      z-index: 2147483647;
      pointer-events: auto;
      user-select: none;
    }
    .vdm-fab:hover {
      filter: brightness(1.08);
      transform: scale(1.04);
    }
    .vdm-fab-arrow {
      font-size: 15px;
      line-height: 1;
    }
    .vdm-badge {
      position: absolute;
      top: -4px;
      right: -4px;
      min-width: 22px;
      height: 22px;
      padding: 0 5px;
      border-radius: 999px;
      background: #000000;
      color: #00ff88;
      border: 1.5px solid #00ff88;
      font-size: 11px;
      font-weight: 700;
      font-family: "Cascadia Code", "Consolas", monospace;
      display: flex;
      align-items: center;
      justify-content: center;
    }
    .vdm-panel {
      position: fixed;
      right: 20px;
      bottom: 92px;
      width: 390px;
      max-width: calc(100vw - 32px);
      max-height: 62vh;
      background: #070d08;
      border: 1px solid #264a2d;
      border-radius: 12px;
      box-shadow: 0 12px 36px rgba(0, 0, 0, 0.8), 0 0 20px rgba(0, 255, 136, 0.14);
      display: flex;
      flex-direction: column;
      overflow: hidden;
      z-index: 2147483647;
      pointer-events: auto;
      color: #eef7f0;
    }
    .vdm-panel.hidden {
      display: none;
    }
    .vdm-panel-head {
      display: flex;
      align-items: center;
      justify-content: space-between;
      padding: 10px 12px;
      background: #0c160e;
      border-bottom: 1px solid #1b2e1f;
      font-size: 13px;
      font-weight: 700;
      color: #00ff88;
    }
    .vdm-panel-close {
      background: transparent;
      border: 1px solid #264a2d;
      color: #9cb5a1;
      width: 24px;
      height: 24px;
      border-radius: 6px;
      font-size: 15px;
      line-height: 1;
      cursor: pointer;
    }
    .vdm-panel-close:hover {
      color: #eef7f0;
      border-color: #00ff88;
    }
    .vdm-list {
      overflow-y: auto;
      padding: 8px;
      display: flex;
      flex-direction: column;
      gap: 6px;
    }
    .vdm-item {
      display: flex;
      align-items: center;
      gap: 8px;
      padding: 8px 10px;
      background: #0d160f;
      border: 1px solid #1b2e1f;
      border-radius: 8px;
    }
    .vdm-type {
      flex-shrink: 0;
      font-size: 10px;
      font-weight: 700;
      font-family: "Cascadia Code", "Consolas", monospace;
      padding: 2px 6px;
      border-radius: 999px;
      background: rgba(0, 255, 136, 0.12);
      color: #00ff88;
      border: 1px solid rgba(0, 255, 136, 0.35);
    }
    .vdm-name {
      flex: 1;
      min-width: 0;
      font-size: 12px;
      color: #eef7f0;
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }
  `;
  shadow.appendChild(style);

  // Top bar
  const bar = document.createElement("div");
  bar.className = "vdm-bar";

  const backBtn = document.createElement("button");
  backBtn.type = "button";
  backBtn.className = "vdm-btn";
  backBtn.textContent = "Geri";
  backBtn.addEventListener("click", () => window.history.back());

  const fwdBtn = document.createElement("button");
  fwdBtn.type = "button";
  fwdBtn.className = "vdm-btn";
  fwdBtn.textContent = "İleri";
  fwdBtn.addEventListener("click", () => window.history.forward());

  const reloadBtn = document.createElement("button");
  reloadBtn.type = "button";
  reloadBtn.className = "vdm-btn";
  reloadBtn.textContent = "Yenile";
  reloadBtn.addEventListener("click", () => window.location.reload());

  const addrInput = document.createElement("input");
  addrInput.type = "text";
  addrInput.className = "vdm-addr";
  addrInput.value = location.href;
  addrInput.spellcheck = false;
  addrInput.autocomplete = "off";
  addrInput.addEventListener("keydown", (e) => {
    if (e.key !== "Enter") return;
    e.preventDefault();
    let val = addrInput.value.trim();
    if (!val) return;
    if (!/^https?:\/\//i.test(val)) {
      val = "https://" + val;
    }
    try {
      const parsed = new URL(val);
      if (parsed.protocol === "http:" || parsed.protocol === "https:") {
        window.location.href = parsed.href;
      }
    } catch (_) {}
  });

  const mainBtn = document.createElement("button");
  mainBtn.type = "button";
  mainBtn.className = "vdm-btn";
  mainBtn.textContent = "Ana pencere";
  mainBtn.addEventListener("click", () => {
    if (window.pywebview && window.pywebview.api && window.pywebview.api.focus_main) {
      window.pywebview.api.focus_main();
    }
  });

  const collapseBtn = document.createElement("button");
  collapseBtn.type = "button";
  collapseBtn.className = "vdm-btn";
  collapseBtn.textContent = "▲";
  collapseBtn.title = "Çubuğu gizle";

  bar.appendChild(backBtn);
  bar.appendChild(fwdBtn);
  bar.appendChild(reloadBtn);
  bar.appendChild(addrInput);
  bar.appendChild(mainBtn);
  bar.appendChild(collapseBtn);
  shadow.appendChild(bar);

  const expandBtn = document.createElement("button");
  expandBtn.type = "button";
  expandBtn.className = "vdm-expand-btn hidden";
  expandBtn.textContent = "VDM ▼";
  expandBtn.title = "Çubuğu göster";
  shadow.appendChild(expandBtn);

  collapseBtn.addEventListener("click", () => {
    bar.classList.add("hidden");
    expandBtn.classList.remove("hidden");
  });
  expandBtn.addEventListener("click", () => {
    bar.classList.remove("hidden");
    expandBtn.classList.add("hidden");
  });

  // Floating download button + panel
  const fab = document.createElement("button");
  fab.type = "button";
  fab.className = "vdm-fab";
  fab.title = "Bulunan dosyaları göster";

  const fabArrow = document.createElement("span");
  fabArrow.className = "vdm-fab-arrow";
  fabArrow.textContent = "↓";
  const fabLabel = document.createElement("span");
  fabLabel.textContent = "İndir";
  const badge = document.createElement("span");
  badge.className = "vdm-badge";
  badge.textContent = "1";

  fab.appendChild(fabArrow);
  fab.appendChild(fabLabel);
  fab.appendChild(badge);
  shadow.appendChild(fab);

  const panel = document.createElement("div");
  panel.className = "vdm-panel hidden";

  const panelHead = document.createElement("div");
  panelHead.className = "vdm-panel-head";
  const panelTitle = document.createElement("span");
  panelTitle.textContent = "VDM // Algılanan Öğeler";
  const panelClose = document.createElement("button");
  panelClose.type = "button";
  panelClose.className = "vdm-panel-close";
  panelClose.textContent = "×";
  panelClose.addEventListener("click", () => panel.classList.add("hidden"));
  panelHead.appendChild(panelTitle);
  panelHead.appendChild(panelClose);

  const listEl = document.createElement("div");
  listEl.className = "vdm-list";

  panel.appendChild(panelHead);
  panel.appendChild(listEl);
  shadow.appendChild(panel);

  fab.addEventListener("click", () => {
    const opening = panel.classList.contains("hidden");
    panel.classList.toggle("hidden");
    if (opening) scan();
  });

  function toHttpUrl(raw) {
    if (typeof raw !== "string") return null;
    const trimmed = raw.trim();
    if (!trimmed || /^blob:/i.test(trimmed) || /^data:/i.test(trimmed)) return null;
    try {
      const u = new URL(trimmed, location.href);
      if (u.protocol !== "http:" && u.protocol !== "https:") return null;
      return u.href;
    } catch (_) {
      return null;
    }
  }

  function getPathExt(urlStr) {
    try {
      const rawPath = new URL(urlStr).pathname || "";
      let p = rawPath.toLowerCase();
      try {
        p = decodeURIComponent(rawPath).toLowerCase();
      } catch (_) {}
      const seg = p.slice(p.lastIndexOf("/") + 1);
      const dot = seg.lastIndexOf(".");
      if (dot <= 0 || dot === seg.length - 1) return "";
      return seg.slice(dot + 1);
    } catch (_) {
      return "";
    }
  }

  function getFileName(urlStr) {
    try {
      const u = new URL(urlStr);
      const parts = u.pathname.split("/").filter(Boolean);
      if (parts.length) {
        const last = parts[parts.length - 1];
        try {
          return decodeURIComponent(last);
        } catch (_) {
          return last;
        }
      }
      return u.hostname || urlStr;
    } catch (_) {
      return urlStr;
    }
  }

  function typeForExt(ext, fallback) {
    if (HLS_EXTS.has(ext)) return "HLS";
    if (AUDIO_EXTS.has(ext)) return "Ses";
    if (VIDEO_EXTS.has(ext)) return "Video";
    return fallback;
  }

  let lastSignature = "";

  function collectItems() {
    const seen = new Map();
    const add = (urlStr, type) => {
      if (!urlStr || seen.has(urlStr)) return;
      seen.set(urlStr, {
        isPage: false,
        url: urlStr,
        type,
        name: getFileName(urlStr),
      });
    };

    try {
      const mediaEls = document.querySelectorAll("video, audio");
      for (const el of mediaEls) {
        const isAudio = el.tagName.toLowerCase() === "audio";
        const defaultType = isAudio ? "Ses" : "Video";
        const candidates = [el.currentSrc, el.getAttribute("src"), el.src];
        const sources = el.querySelectorAll("source");
        for (const srcEl of sources) {
          candidates.push(srcEl.getAttribute("src"), srcEl.src);
        }
        for (const raw of candidates) {
          const u = toHttpUrl(raw);
          if (!u) continue;
          const ext = getPathExt(u);
          add(u, typeForExt(ext, defaultType));
        }
      }
    } catch (_) {}

    try {
      const anchors = document.querySelectorAll("a[href]");
      for (const a of anchors) {
        const u = toHttpUrl(a.getAttribute("href") || a.href);
        if (!u) continue;
        const ext = getPathExt(u);
        if (DOWNLOAD_EXTS.has(ext)) {
          add(u, typeForExt(ext, "Dosya"));
        }
      }
    } catch (_) {}

    try {
      if (window.performance && typeof performance.getEntriesByType === "function") {
        const entries = performance.getEntriesByType("resource");
        for (const entry of entries) {
          const u = toHttpUrl(entry && entry.name);
          if (!u) continue;
          const ext = getPathExt(u);
          if (RESOURCE_EXTS.has(ext)) {
            add(u, typeForExt(ext, "Video"));
          }
        }
      }
    } catch (_) {}

    const items = [
      {
        isPage: true,
        url: location.href,
        type: "Sayfa",
        name: "Bu sayfayı analiz et (çözünürlük seç)",
      },
    ];
    for (const item of seen.values()) {
      items.push(item);
    }
    return items;
  }

  function renderList(items) {
    listEl.replaceChildren();
    for (const item of items) {
      const row = document.createElement("div");
      row.className = "vdm-item";

      const tag = document.createElement("span");
      tag.className = "vdm-type";
      tag.textContent = item.type;

      const name = document.createElement("span");
      name.className = "vdm-name";
      name.textContent = item.name;
      name.title = item.url;

      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "vdm-btn vdm-btn-accent";
      btn.textContent = "İndir";
      btn.addEventListener("click", () => {
        if (!window.pywebview || !window.pywebview.api) return;
        if (item.isPage) {
          if (window.pywebview.api.analyze) {
            window.pywebview.api.analyze(location.href);
          }
        } else if (window.pywebview.api.download) {
          btn.disabled = true;
          Promise.resolve(
            window.pywebview.api.download(item.url, location.href, document.title || "")
          )
            .catch(() => {})
            .finally(() => {
              btn.disabled = false;
            });
        }
      });

      row.appendChild(tag);
      row.appendChild(name);
      row.appendChild(btn);
      listEl.appendChild(row);
    }
  }

  function scan() {
    if (!host.isConnected && document.documentElement) {
      document.documentElement.appendChild(host);
    }
    if (shadow.activeElement !== addrInput && addrInput.value !== location.href) {
      addrInput.value = location.href;
    }
    const items = collectItems();
    badge.textContent = String(items.length);
    const sig = items.map((it) => `${it.type}|${it.url}`).join("\n");
    if (sig !== lastSignature) {
      lastSignature = sig;
      renderList(items);
    }
  }

  scan();
  setInterval(scan, 2000);

  let mutationTimer = null;
  try {
    const observer = new MutationObserver(() => {
      if (mutationTimer !== null) return;
      mutationTimer = setTimeout(() => {
        mutationTimer = null;
        scan();
      }, 400);
    });
    observer.observe(document.documentElement || document.body, {
      childList: true,
      subtree: true,
      attributes: true,
      attributeFilter: ["src", "href"],
    });
  } catch (_) {}
})();
