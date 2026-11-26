(() => {
  "use strict";

  const THEMES = {
    mercury: { neon: "#e2e8f4", rgb: "226, 232, 244", dim: "#b8c4db", onPrimary: "#06080d" },
    cobalt: { neon: "#5b9aff", rgb: "91, 154, 255", dim: "#3b82f6", onPrimary: "#050914" },
    rose: { neon: "#f472b6", rgb: "244, 114, 182", dim: "#db2777", onPrimary: "#180610" },
    solar: { neon: "#f5c26b", rgb: "245, 194, 107", dim: "#d99b38", onPrimary: "#140d04" },
    jade: { neon: "#34d399", rgb: "52, 211, 153", dim: "#10b981", onPrimary: "#041c13" },
    iris: { neon: "#a78bfa", rgb: "167, 139, 250", dim: "#7c3aed", onPrimary: "#0c071c" },
  };

  const statusPill = document.getElementById("status-pill");
  const statusText = document.getElementById("status-text");
  const errorBanner = document.getElementById("error-banner");
  const downloadPageBtn = document.getElementById("download-page-btn");
  const pageDomain = document.getElementById("page-domain");
  const pageTitle = document.getElementById("page-title");
  const pageHero = document.getElementById("page-hero");
  const mediaCount = document.getElementById("media-count");
  const mediaList = document.getElementById("media-list");
  const sendAllBtn = document.getElementById("send-all-btn");
  const themeDots = document.getElementById("ext-theme-dots");
  const surfaceBtn = document.getElementById("ext-surface-btn");

  let currentTab = null;
  let lastCandidates = [];
  let currentSurface = "obsidian";

  function applyExtSurface(surf) {
    currentSurface = surf === "porcelain" ? "porcelain" : "obsidian";
    document.body.classList.toggle("theme-light", currentSurface === "porcelain");
    if (surfaceBtn) surfaceBtn.textContent = currentSurface === "porcelain" ? "Porselen" : "Obsidyen";
    try {
      window.localStorage.setItem("vdm_ext_surface_v6", currentSurface);
    } catch (_) {}
  }

  function applyExtTheme(key) {
    const t = THEMES[key] || THEMES.mercury;
    const isLightMono = currentSurface === "porcelain" && (!THEMES[key] || key === "mercury");
    const root = document.documentElement;
    root.style.setProperty("--neon", isLightMono ? "#0f172a" : t.neon);
    root.style.setProperty("--neon-rgb", isLightMono ? "15, 23, 42" : t.rgb);
    root.style.setProperty("--neon-dim", isLightMono ? "#020617" : t.dim);
    root.style.setProperty("--on-primary", isLightMono ? "#ffffff" : t.onPrimary);
    root.style.setProperty("--border-strong", `rgba(${isLightMono ? "15, 23, 42" : t.rgb}, 0.35)`);
    if (themeDots) {
      for (const b of themeDots.querySelectorAll("[data-ext-theme]")) {
        b.classList.toggle("active", b.dataset.extTheme === (THEMES[key] ? key : "mercury"));
      }
    }
    try {
      window.localStorage.setItem("vdm_ext_theme_v6", key);
    } catch (_) {}
  }

  function init3DTilt() {
    if (!pageHero) return;
    pageHero.addEventListener("pointermove", (e) => {
      const r = pageHero.getBoundingClientRect();
      const x = (e.clientX - r.left) / Math.max(1, r.width);
      const y = (e.clientY - r.top) / Math.max(1, r.height);
      const rx = (0.5 - y) * 7;
      const ry = (x - 0.5) * 9;
      pageHero.style.setProperty("--mx", `${(x * 100).toFixed(1)}%`);
      pageHero.style.setProperty("--my", `${(y * 100).toFixed(1)}%`);
      pageHero.style.transform = `perspective(650px) rotateX(${rx.toFixed(2)}deg) rotateY(${ry.toFixed(2)}deg)`;
    });
    pageHero.addEventListener("pointerleave", () => {
      pageHero.style.transform = "";
    });
  }

  function isHttpUrl(url) {
    return typeof url === "string" && (url.startsWith("http://") || url.startsWith("https://"));
  }

  function formatBytes(bytes) {
    if (typeof bytes !== "number" || !isFinite(bytes) || bytes <= 0) return "";
    const units = ["B", "KB", "MB", "GB", "TB"];
    const idx = Math.min(units.length - 1, Math.floor(Math.log(bytes) / Math.log(1024)));
    const val = bytes / Math.pow(1024, idx);
    return `${val >= 100 || idx === 0 ? val.toFixed(0) : val.toFixed(1)} ${units[idx]}`;
  }

  function getFileName(urlStr) {
    try {
      const u = new URL(urlStr);
      const parts = u.pathname.split("/").filter(Boolean);
      if (parts.length) {
        const last = parts[parts.length - 1];
        try { return decodeURIComponent(last); } catch (_) { return last; }
      }
      return u.hostname || urlStr;
    } catch (_) {
      return urlStr;
    }
  }

  function showError(msg) {
    if (msg) {
      errorBanner.textContent = msg;
      errorBanner.classList.remove("hidden");
    } else {
      errorBanner.textContent = "";
      errorBanner.classList.add("hidden");
    }
  }

  function setStatus(online) {
    statusPill.classList.toggle("online", online);
    statusPill.classList.toggle("offline", !online);
    statusText.textContent = online ? "VDM bağlı" : "Bağlı değil";
  }

  function sendMessage(payload) {
    return new Promise((resolve) => {
      chrome.runtime.sendMessage(payload, (resp) => {
        if (chrome.runtime.lastError) {
          resolve({ ok: false, error: chrome.runtime.lastError.message });
          return;
        }
        resolve(resp || { ok: false });
      });
    });
  }

  async function sendUrl(url, referer, title, btn) {
    if (btn) btn.disabled = true;
    const origHtml = btn ? btn.innerHTML : "";
    try {
      const res = await sendMessage({
        action: "send",
        url,
        referer,
        title,
        tabId: currentTab ? currentTab.id : undefined,
      });
      if (res && res.ok) {
        setStatus(true);
        showError("");
        if (btn) btn.textContent = "✓ Gönderildi";
        setTimeout(() => {
          if (btn) {
            btn.innerHTML = origHtml;
            btn.disabled = false;
          }
        }, 1200);
        return true;
      } else {
        setStatus(false);
        showError((res && res.error) || "VDM çalışmıyor - uygulamayı açın");
        if (btn) btn.disabled = false;
        return false;
      }
    } catch (_) {
      setStatus(false);
      showError("VDM çalışmıyor - uygulamayı açın");
      if (btn) btn.disabled = false;
      return false;
    }
  }

  function renderCandidates(items) {
    lastCandidates = items;
    mediaList.replaceChildren();
    mediaCount.textContent = String(items.length);
    if (sendAllBtn) sendAllBtn.classList.toggle("hidden", items.length < 2);

    if (!items.length) {
      const empty = document.createElement("div");
      empty.className = "empty-state";
      empty.textContent = "Bu sayfada henüz medya yakalanmadı — videoyu oynatmayı deneyin.";
      mediaList.appendChild(empty);
      return;
    }

    const pageUrl = currentTab && isHttpUrl(currentTab.url) ? currentTab.url : "";
    const pTitle = currentTab && typeof currentTab.title === "string" ? currentTab.title : "";

    items.forEach((item, idx) => {
      const row = document.createElement("div");
      row.className = "media-item";
      row.style.animationDelay = `${Math.min(idx * 35, 220)}ms`;

      const badge = document.createElement("span");
      badge.className = "type-badge";
      badge.textContent = item.type || "Video";

      const info = document.createElement("div");
      info.className = "media-info";

      const name = document.createElement("div");
      name.className = "media-name";
      name.textContent = getFileName(item.url);
      name.title = item.url;
      info.appendChild(name);

      if (typeof item.size === "number" && item.size > 0) {
        const sizeEl = document.createElement("div");
        sizeEl.className = "media-size";
        sizeEl.textContent = formatBytes(item.size);
        info.appendChild(sizeEl);
      }

      const dlBtn = document.createElement("button");
      dlBtn.type = "button";
      dlBtn.className = "btn-dl";
      dlBtn.textContent = "İndir";
      dlBtn.addEventListener("click", () => {
        sendUrl(item.url, pageUrl || item.referer || "", pTitle, dlBtn);
      });

      row.append(badge, info, dlBtn);
      mediaList.appendChild(row);
    });
  }

  async function init() {
    let savedTheme = "mercury";
    let savedSurface = "obsidian";
    try {
      savedTheme = window.localStorage.getItem("vdm_ext_theme_v6") || "mercury";
      savedSurface = window.localStorage.getItem("vdm_ext_surface_v6") || "obsidian";
    } catch (_) {}
    applyExtSurface(savedSurface);
    applyExtTheme(savedTheme);
    init3DTilt();

    if (surfaceBtn) {
      surfaceBtn.addEventListener("click", () => {
        applyExtSurface(currentSurface === "porcelain" ? "obsidian" : "porcelain");
        let curTheme = "mercury";
        try { curTheme = window.localStorage.getItem("vdm_ext_theme_v6") || "mercury"; } catch (_) {}
        applyExtTheme(curTheme);
      });
    }

    if (themeDots) {
      themeDots.addEventListener("click", (e) => {
        const b = e.target.closest("[data-ext-theme]");
        if (b) applyExtTheme(b.dataset.extTheme);
      });
    }

    const tabs = await chrome.tabs.query({ active: true, currentWindow: true });
    currentTab = tabs && tabs[0] ? tabs[0] : null;

    const canDownloadPage = Boolean(currentTab && isHttpUrl(currentTab.url));
    downloadPageBtn.disabled = !canDownloadPage;

    if (canDownloadPage) {
      try {
        pageDomain.textContent = new URL(currentTab.url).hostname.replace(/^www\./i, "");
      } catch (_) {
        pageDomain.textContent = "Web Sayfası";
      }
      pageTitle.textContent = currentTab.title || currentTab.url;
    } else {
      pageDomain.textContent = "Sistem Sayfası";
      pageTitle.textContent = "Bu sekmede indirilebilir adres yok";
    }

    downloadPageBtn.addEventListener("click", () => {
      if (!currentTab || !isHttpUrl(currentTab.url)) return;
      sendUrl(currentTab.url, currentTab.url, currentTab.title || "", downloadPageBtn);
    });

    if (sendAllBtn) {
      sendAllBtn.addEventListener("click", async () => {
        const pUrl = currentTab && isHttpUrl(currentTab.url) ? currentTab.url : "";
        const pTitle = currentTab && typeof currentTab.title === "string" ? currentTab.title : "";
        sendAllBtn.disabled = true;
        sendAllBtn.textContent = "Gönderiliyor...";
        for (const item of lastCandidates) {
          await sendUrl(item.url, pUrl || item.referer || "", pTitle, null);
        }
        sendAllBtn.textContent = "✓ Tümü Gönderildi";
        setTimeout(() => {
          sendAllBtn.textContent = "Tümünü Gönder";
          sendAllBtn.disabled = false;
        }, 1400);
      });
    }

    const tabId = currentTab ? currentTab.id : -1;
    const [pingRes, candRes] = await Promise.all([
      sendMessage({ action: "ping", tabId }),
      sendMessage({ action: "getCandidates", tabId }),
    ]);

    const online = Boolean(pingRes && pingRes.ok);
    setStatus(online);

    if (!online) {
      showError(
        (candRes && candRes.lastError) ||
          (pingRes && pingRes.error) ||
          "VDM çalışmıyor - uygulamayı açın"
      );
    } else {
      showError("");
    }

    const candidates = candRes && Array.isArray(candRes.candidates) ? candRes.candidates : [];
    renderCandidates(candidates);
  }

  init();
})();
