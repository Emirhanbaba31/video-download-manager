(() => {
  "use strict";

  const statusPill = document.getElementById("status-pill");
  const statusText = document.getElementById("status-text");
  const errorBanner = document.getElementById("error-banner");
  const downloadPageBtn = document.getElementById("download-page-btn");
  const mediaCount = document.getElementById("media-count");
  const mediaList = document.getElementById("media-list");

  let currentTab = null;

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
    const origText = btn ? btn.textContent : "";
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
        if (btn) btn.textContent = "Gönderildi";
        setTimeout(() => {
          if (btn) {
            btn.textContent = origText;
            btn.disabled = false;
          }
        }, 1200);
      } else {
        setStatus(false);
        showError((res && res.error) || "VDM çalışmıyor - uygulamayı açın");
        if (btn) btn.disabled = false;
      }
    } catch (_) {
      setStatus(false);
      showError("VDM çalışmıyor - uygulamayı açın");
      if (btn) btn.disabled = false;
    }
  }

  function renderCandidates(items) {
    mediaList.replaceChildren();
    mediaCount.textContent = String(items.length);

    if (!items.length) {
      const empty = document.createElement("div");
      empty.className = "empty-state";
      empty.textContent = "Bu sayfada henüz medya yakalanmadı - videoyu oynatmayı deneyin";
      mediaList.appendChild(empty);
      return;
    }

    const pageUrl = currentTab && isHttpUrl(currentTab.url) ? currentTab.url : "";
    const pageTitle = currentTab && typeof currentTab.title === "string" ? currentTab.title : "";

    for (const item of items) {
      const row = document.createElement("div");
      row.className = "media-item";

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
        sendUrl(item.url, pageUrl || item.referer || "", pageTitle, dlBtn);
      });

      row.appendChild(badge);
      row.appendChild(info);
      row.appendChild(dlBtn);
      mediaList.appendChild(row);
    }
  }

  async function init() {
    const tabs = await chrome.tabs.query({ active: true, currentWindow: true });
    currentTab = tabs && tabs[0] ? tabs[0] : null;

    const canDownloadPage = Boolean(currentTab && isHttpUrl(currentTab.url));
    downloadPageBtn.disabled = !canDownloadPage;

    downloadPageBtn.addEventListener("click", () => {
      if (!currentTab || !isHttpUrl(currentTab.url)) return;
      sendUrl(currentTab.url, currentTab.url, currentTab.title || "", downloadPageBtn);
    });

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
