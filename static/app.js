(() => {
  "use strict";

  const STATUS_LABELS = {
    queued: "Sırada",
    downloading: "İndiriliyor",
    processing: "İşleniyor",
    finished: "Tamamlandı",
    error: "Hata",
    cancelled: "İptal",
  };

  const state = {
    analyzedUrl: "",
    info: null,
    mode: "video",
    selectedHeight: null,
    activeTab: "downloads",
    jobs: [],
    prevStatuses: new Map(),
    polling: false,
  };

  const els = {
    statActive: document.getElementById("stat-active"),
    statSpeed: document.getElementById("stat-speed"),
    statCompleted: document.getElementById("stat-completed"),
    urlInput: document.getElementById("url-input"),
    pasteBtn: document.getElementById("paste-btn"),
    analyzeBtn: document.getElementById("analyze-btn"),
    analyzeSpinner: document.getElementById("analyze-spinner"),
    analyzeBtnText: document.getElementById("analyze-btn-text"),
    previewCard: document.getElementById("preview-card"),
    previewThumb: document.getElementById("preview-thumb"),
    previewThumbPlaceholder: document.getElementById("preview-thumb-placeholder"),
    previewTitle: document.getElementById("preview-title"),
    previewClose: document.getElementById("preview-close"),
    previewUploader: document.getElementById("preview-uploader"),
    previewDuration: document.getElementById("preview-duration"),
    previewSite: document.getElementById("preview-site"),
    previewPlaylistBadge: document.getElementById("preview-playlist-badge"),
    modeVideoBtn: document.getElementById("mode-video-btn"),
    modeAudioBtn: document.getElementById("mode-audio-btn"),
    videoContainerBlock: document.getElementById("video-container-block"),
    audioFormatBlock: document.getElementById("audio-format-block"),
    videoHeightsBlock: document.getElementById("video-heights-block"),
    containerSelect: document.getElementById("container-select"),
    audioFormatSelect: document.getElementById("audio-format-select"),
    heightChips: document.getElementById("height-chips"),
    playlistToggleWrap: document.getElementById("playlist-toggle-wrap"),
    playlistCheckbox: document.getElementById("playlist-checkbox"),
    downloadBtn: document.getElementById("download-btn"),
    tabBtns: document.querySelectorAll(".tab-btn"),
    tabDownloadsCount: document.getElementById("tab-downloads-count"),
    panelDownloads: document.getElementById("panel-downloads"),
    panelHistory: document.getElementById("panel-history"),
    panelSettings: document.getElementById("panel-settings"),
    clearJobsBtn: document.getElementById("clear-jobs-btn"),
    clearHistoryBtn: document.getElementById("clear-history-btn"),
    jobsList: document.getElementById("jobs-list"),
    historyList: document.getElementById("history-list"),
    settingDir: document.getElementById("setting-dir"),
    settingConcurrent: document.getElementById("setting-concurrent"),
    settingAria2: document.getElementById("setting-aria2"),
    settingAria2Hint: document.getElementById("setting-aria2-hint"),
    saveSettingsBtn: document.getElementById("save-settings-btn"),
    openFolderBtn: document.getElementById("open-folder-btn"),
    toastContainer: document.getElementById("toast-container"),
  };

  function showToast(message, isError = false) {
    const div = document.createElement("div");
    div.className = isError ? "toast error" : "toast";
    div.textContent = message;
    els.toastContainer.appendChild(div);
    setTimeout(() => {
      div.remove();
    }, 3600);
  }

  async function apiRequest(path, options = {}) {
    const opts = {
      method: options.method || "GET",
      // server requires this header on writes (blocks cross-site requests)
      headers: { "Content-Type": "application/json" },
    };
    if (options.body !== undefined) {
      opts.body = JSON.stringify(options.body);
    }
    const res = await fetch(path, opts);
    let data = {};
    try {
      data = await res.json();
    } catch (_) {
      data = {};
    }
    if (!res.ok) {
      throw new Error(data.error || `HTTP ${res.status}`);
    }
    return data;
  }

  function formatDuration(sec) {
    if (typeof sec !== "number" || !isFinite(sec) || sec < 0) return "";
    const total = Math.floor(sec);
    const h = Math.floor(total / 3600);
    const m = Math.floor((total % 3600) / 60);
    const s = total % 60;
    const pad = (n) => String(n).padStart(2, "0");
    return h > 0 ? `${h}:${pad(m)}:${pad(s)}` : `${pad(m)}:${pad(s)}`;
  }

  function formatBytes(bytes) {
    if (typeof bytes !== "number" || !isFinite(bytes) || bytes < 0) return "";
    if (bytes === 0) return "0 B";
    const units = ["B", "KB", "MB", "GB", "TB"];
    const idx = Math.min(units.length - 1, Math.floor(Math.log(bytes) / Math.log(1024)));
    const val = bytes / Math.pow(1024, idx);
    return `${val >= 100 || idx === 0 ? val.toFixed(0) : val.toFixed(1)} ${units[idx]}`;
  }

  function formatSpeed(bps) {
    if (typeof bps !== "number" || !isFinite(bps) || bps <= 0) return "0 B/s";
    return `${formatBytes(bps)}/s`;
  }

  function formatHeightLabel(h) {
    if (h === null || h === undefined) return "En İyi";
    if (h === 2160) return "4K";
    if (h === 1440) return "2K";
    return `${h}p`;
  }

  function formatDate(iso) {
    if (!iso) return "";
    const d = new Date(iso);
    if (isNaN(d.getTime())) return iso;
    return d.toLocaleString("tr-TR");
  }

  function isSafeHttpUrl(url) {
    return typeof url === "string" && (url.startsWith("https://") || url.startsWith("http://"));
  }

  function setAnalyzing(loading) {
    els.analyzeBtn.disabled = loading;
    els.urlInput.disabled = loading;
    els.analyzeSpinner.classList.toggle("hidden", !loading);
    els.analyzeBtnText.textContent = loading ? "Analiz ediliyor..." : "Analiz Et";
  }

  function setMode(mode) {
    state.mode = mode;
    const isVideo = mode === "video";
    els.modeVideoBtn.classList.toggle("active", isVideo);
    els.modeAudioBtn.classList.toggle("active", !isVideo);
    els.videoContainerBlock.classList.toggle("hidden", !isVideo);
    els.videoHeightsBlock.classList.toggle("hidden", !isVideo);
    els.audioFormatBlock.classList.toggle("hidden", isVideo);
  }

  function renderHeightChips(heights, filesizes) {
    els.heightChips.replaceChildren();
    const list = [null, ...(Array.isArray(heights) ? heights : [])];
    state.selectedHeight = null;

    for (const h of list) {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = h === state.selectedHeight ? "height-chip active" : "height-chip";

      const main = document.createElement("span");
      main.className = "chip-main";
      main.textContent = formatHeightLabel(h);
      btn.appendChild(main);

      if (h !== null && filesizes && filesizes[String(h)]) {
        const sub = document.createElement("span");
        sub.className = "chip-sub";
        sub.textContent = `~${formatBytes(filesizes[String(h)])}`;
        btn.appendChild(sub);
      }

      btn.addEventListener("click", () => {
        state.selectedHeight = h;
        for (const child of els.heightChips.children) {
          child.classList.remove("active");
        }
        btn.classList.add("active");
      });

      els.heightChips.appendChild(btn);
    }
  }

  function renderPreview(info) {
    els.previewTitle.textContent = info.title || "Başlıksız";
    els.previewUploader.textContent = info.uploader || "";
    els.previewDuration.textContent = formatDuration(info.duration);
    els.previewSite.textContent = info.extractor || "";

    if (isSafeHttpUrl(info.thumbnail)) {
      els.previewThumb.src = info.thumbnail;
      els.previewThumb.classList.remove("hidden");
      els.previewThumbPlaceholder.classList.add("hidden");
    } else {
      els.previewThumb.removeAttribute("src");
      els.previewThumb.classList.add("hidden");
      els.previewThumbPlaceholder.classList.remove("hidden");
    }

    if (info.is_playlist) {
      const count = info.entry_count || 0;
      els.previewPlaylistBadge.textContent = `Oynatma Listesi • ${count} video`;
      els.previewPlaylistBadge.classList.remove("hidden");
      els.playlistToggleWrap.classList.remove("hidden");
      els.playlistCheckbox.checked = true;
    } else {
      els.previewPlaylistBadge.classList.add("hidden");
      els.playlistToggleWrap.classList.add("hidden");
      els.playlistCheckbox.checked = false;
    }

    renderHeightChips(info.heights, info.filesizes);
    setMode(state.mode);
    els.previewCard.classList.remove("hidden");
  }

  async function handleAnalyze() {
    const url = els.urlInput.value.trim();
    if (!url) {
      showToast("Lütfen bir video bağlantısı girin.", true);
      return;
    }
    setAnalyzing(true);
    try {
      const info = await apiRequest("/api/info", {
        method: "POST",
        body: { url },
      });
      state.analyzedUrl = url;
      state.info = info;
      renderPreview(info);
    } catch (err) {
      showToast(err.message || "Analiz başarısız oldu.", true);
    } finally {
      setAnalyzing(false);
    }
  }

  async function handleDownload() {
    if (!state.info || !state.analyzedUrl) return;

    if ("Notification" in window && Notification.permission === "default") {
      Notification.requestPermission().catch(() => {});
    }

    els.downloadBtn.disabled = true;
    try {
      await apiRequest("/api/download", {
        method: "POST",
        body: {
          url: state.analyzedUrl,
          title: state.info.title || state.analyzedUrl,
          mode: state.mode,
          height: state.mode === "video" ? state.selectedHeight : null,
          container: els.containerSelect.value,
          audio_format: els.audioFormatSelect.value,
          playlist: Boolean(state.info.is_playlist && els.playlistCheckbox.checked),
        },
      });
      showToast("İndirme kuyruğa eklendi.");
      switchTab("downloads");
      pollJobs();
    } catch (err) {
      showToast(err.message || "İndirme başlatılamadı.", true);
    } finally {
      els.downloadBtn.disabled = false;
    }
  }

  function updateStats(jobs) {
    let active = 0;
    let totalSpeed = 0;
    let completed = 0;

    for (const j of jobs) {
      if (j.status === "queued" || j.status === "downloading" || j.status === "processing") {
        active++;
        if (typeof j.speed === "number" && isFinite(j.speed)) {
          totalSpeed += j.speed;
        }
      } else if (j.status === "finished") {
        completed++;
      }
    }

    els.statActive.textContent = String(active);
    els.statSpeed.textContent = formatSpeed(totalSpeed);
    els.statCompleted.textContent = String(completed);
    els.tabDownloadsCount.textContent = String(jobs.length);
  }

  function renderJobs(jobs) {
    els.jobsList.replaceChildren();
    if (!jobs.length) {
      const empty = document.createElement("div");
      empty.className = "empty-state";
      empty.textContent = "Henüz aktif veya tamamlanmış indirme yok.";
      els.jobsList.appendChild(empty);
      return;
    }

    for (const job of jobs) {
      const card = document.createElement("div");
      card.className = "job-card";

      const top = document.createElement("div");
      top.className = "job-top";

      const titleWrap = document.createElement("div");
      titleWrap.className = "job-title-wrap";

      const title = document.createElement("div");
      title.className = "job-title";
      const prefix =
        job.playlist_index && job.playlist_count
          ? `[${job.playlist_index}/${job.playlist_count}] `
          : "";
      title.textContent = `${prefix}${job.title || job.url}`;
      titleWrap.appendChild(title);

      const sub = document.createElement("div");
      sub.className = "job-sub";
      const fmtText =
        job.mode === "audio"
          ? `Ses • ${(job.audio_format || "mp3").toUpperCase()}`
          : `${formatHeightLabel(job.height)} • ${(job.container || "mp4").toUpperCase()}`;
      sub.textContent = job.playlist ? `${fmtText} • Oynatma Listesi` : fmtText;
      titleWrap.appendChild(sub);

      const badge = document.createElement("span");
      badge.className = `status-badge status-${job.status}`;
      badge.textContent = STATUS_LABELS[job.status] || job.status;

      top.appendChild(titleWrap);
      top.appendChild(badge);
      card.appendChild(top);

      const track = document.createElement("div");
      track.className = "progress-track";
      const fill = document.createElement("div");
      const pct = Math.max(0, Math.min(100, Number(job.percent) || 0));
      const isIndeterminate =
        job.status === "downloading" && pct === 0 && job.total_bytes == null;
      let fillClass = "progress-fill";
      if (job.status === "downloading" || job.status === "processing") {
        fillClass += " animated";
        if (isIndeterminate) {
          fillClass += " indeterminate";
        }
      } else if (job.status === "error") {
        fillClass += " error";
      } else if (job.status === "cancelled") {
        fillClass += " cancelled";
      }
      fill.className = fillClass;
      if (!isIndeterminate) {
        fill.style.width = `${job.status === "finished" ? 100 : pct}%`;
      }
      track.appendChild(fill);
      card.appendChild(track);

      const metrics = document.createElement("div");
      metrics.className = "job-metrics";

      const mPct = document.createElement("span");
      mPct.textContent = isIndeterminate
        ? "İndiriliyor..."
        : `${(job.status === "finished" ? 100 : pct).toFixed(1)}%`;
      metrics.appendChild(mPct);

      if (job.status === "downloading" && job.speed) {
        const mSpeed = document.createElement("span");
        mSpeed.className = "accent";
        mSpeed.textContent = formatSpeed(job.speed);
        metrics.appendChild(mSpeed);
      }

      if (job.status === "downloading" && typeof job.eta === "number") {
        const mEta = document.createElement("span");
        mEta.textContent = `Kalan: ${formatDuration(job.eta)}`;
        metrics.appendChild(mEta);
      }

      if (job.total_bytes || job.downloaded_bytes) {
        const mSize = document.createElement("span");
        if (job.total_bytes && job.status !== "finished") {
          mSize.textContent = `${formatBytes(job.downloaded_bytes || 0)} / ${formatBytes(job.total_bytes)}`;
        } else {
          mSize.textContent = formatBytes(job.total_bytes || job.downloaded_bytes);
        }
        metrics.appendChild(mSize);
      }

      card.appendChild(metrics);

      if (job.status === "error" && job.error) {
        const errBox = document.createElement("div");
        errBox.className = "job-error";
        errBox.textContent = job.error;
        card.appendChild(errBox);
      }

      const actions = document.createElement("div");
      actions.className = "job-actions";

      const isActive =
        job.status === "queued" ||
        job.status === "downloading" ||
        job.status === "processing";

      if (isActive) {
        const cancelBtn = document.createElement("button");
        cancelBtn.type = "button";
        cancelBtn.className = "btn btn-danger-ghost btn-sm";
        cancelBtn.textContent = "İptal";
        cancelBtn.addEventListener("click", () => cancelJob(job.id));
        actions.appendChild(cancelBtn);
      } else {
        if (job.status === "finished") {
          const openBtn = document.createElement("button");
          openBtn.type = "button";
          openBtn.className = "btn btn-secondary btn-sm";
          openBtn.textContent = "Klasörde Göster";
          openBtn.addEventListener("click", () => openInExplorer(job.id));
          actions.appendChild(openBtn);
        }

        if (job.status === "error" || job.status === "cancelled") {
          const retryBtn = document.createElement("button");
          retryBtn.type = "button";
          retryBtn.className = "btn btn-secondary btn-sm";
          retryBtn.textContent = "Tekrar Dene";
          retryBtn.addEventListener("click", () => retryJob(job.id));
          actions.appendChild(retryBtn);
        }

        const delBtn = document.createElement("button");
        delBtn.type = "button";
        delBtn.className = "btn btn-ghost btn-sm";
        delBtn.textContent = "Kaldır";
        delBtn.addEventListener("click", () => deleteJob(job.id));
        actions.appendChild(delBtn);
      }

      card.appendChild(actions);
      els.jobsList.appendChild(card);
    }
  }

  async function pollJobs() {
    if (state.polling) return;
    state.polling = true;
    try {
      const jobs = await apiRequest("/api/jobs");
      let anyNewlyFinished = false;

      for (const job of jobs) {
        const prev = state.prevStatuses.get(job.id);
        if (prev && prev !== "finished" && job.status === "finished") {
          anyNewlyFinished = true;
          if ("Notification" in window && Notification.permission === "granted") {
            try {
              new Notification("İndirme Tamamlandı", {
                body: job.title || job.url,
              });
            } catch (_) {}
          }
        }
        state.prevStatuses.set(job.id, job.status);
      }

      state.jobs = jobs;
      updateStats(jobs);
      renderJobs(jobs);

      if (anyNewlyFinished && state.activeTab === "history") {
        loadHistory();
      }
    } catch (_) {
      // ignore transient poll errors
    } finally {
      state.polling = false;
    }
  }

  async function cancelJob(id) {
    try {
      await apiRequest(`/api/jobs/${encodeURIComponent(id)}/cancel`, { method: "POST" });
      showToast("İndirme iptal ediliyor.");
      pollJobs();
    } catch (err) {
      showToast(err.message || "İptal edilemedi.", true);
    }
  }

  async function retryJob(id) {
    try {
      await apiRequest(`/api/jobs/${encodeURIComponent(id)}/retry`, { method: "POST" });
      showToast("İndirme yeniden kuyruğa eklendi.");
      pollJobs();
    } catch (err) {
      showToast(err.message || "Yeniden denenemedi.", true);
    }
  }

  async function deleteJob(id) {
    try {
      await apiRequest(`/api/jobs/${encodeURIComponent(id)}`, { method: "DELETE" });
      pollJobs();
    } catch (err) {
      showToast(err.message || "Kaldırılamadı.", true);
    }
  }

  async function clearJobs() {
    try {
      await apiRequest("/api/jobs/clear", { method: "POST" });
      pollJobs();
    } catch (err) {
      showToast(err.message || "Temizlenemedi.", true);
    }
  }

  async function openInExplorer(id) {
    try {
      await apiRequest("/api/open", { method: "POST", body: { id } });
    } catch (err) {
      showToast(err.message || "Dosya açılamadı.", true);
    }
  }

  async function loadHistory() {
    try {
      const items = await apiRequest("/api/history");
      renderHistory(items);
    } catch (err) {
      showToast(err.message || "Geçmiş yüklenemedi.", true);
    }
  }

  function renderHistory(items) {
    els.historyList.replaceChildren();
    if (!items.length) {
      const empty = document.createElement("div");
      empty.className = "empty-state";
      empty.textContent = "İndirme geçmişi boş.";
      els.historyList.appendChild(empty);
      return;
    }

    for (const item of items) {
      const card = document.createElement("div");
      card.className = "history-card";

      const top = document.createElement("div");
      top.className = "history-top";

      const titleWrap = document.createElement("div");
      titleWrap.className = "job-title-wrap";

      const title = document.createElement("div");
      title.className = "job-title";
      title.textContent = item.title || item.url;
      titleWrap.appendChild(title);

      const sub = document.createElement("div");
      sub.className = "job-sub";
      const parts = [
        item.mode === "audio" ? "Ses" : formatHeightLabel(item.height),
        item.size ? formatBytes(item.size) : null,
        formatDate(item.date),
      ].filter(Boolean);
      sub.textContent = parts.join(" • ");
      titleWrap.appendChild(sub);

      top.appendChild(titleWrap);
      card.appendChild(top);

      const actions = document.createElement("div");
      actions.className = "history-actions";

      if (item.id && item.path) {
        const openBtn = document.createElement("button");
        openBtn.type = "button";
        openBtn.className = "btn btn-secondary btn-sm";
        openBtn.textContent = "Klasörde Göster";
        openBtn.addEventListener("click", () => openInExplorer(item.id));
        actions.appendChild(openBtn);
      }

      card.appendChild(actions);
      els.historyList.appendChild(card);
    }
  }

  async function clearHistory() {
    try {
      await apiRequest("/api/history", { method: "DELETE" });
      showToast("Geçmiş temizlendi.");
      loadHistory();
    } catch (err) {
      showToast(err.message || "Geçmiş temizlenemedi.", true);
    }
  }

  async function loadSettings() {
    try {
      const cfg = await apiRequest("/api/settings");
      els.settingDir.value = cfg.download_dir || "";
      els.settingConcurrent.value = String(cfg.max_concurrent || 2);
      const aria2Available = cfg.aria2_available !== false;
      els.settingAria2.checked = cfg.use_aria2 !== false;
      els.settingAria2.disabled = !aria2Available;
      els.settingAria2Hint.classList.toggle("hidden", aria2Available);
    } catch (err) {
      showToast(err.message || "Ayarlar yüklenemedi.", true);
    }
  }

  async function saveSettings() {
    const download_dir = els.settingDir.value.trim();
    const max_concurrent = parseInt(els.settingConcurrent.value, 10);
    const use_aria2 = Boolean(els.settingAria2.checked);

    if (!download_dir) {
      showToast("İndirme klasörü boş olamaz.", true);
      return;
    }
    if (!Number.isInteger(max_concurrent) || max_concurrent < 1 || max_concurrent > 5) {
      showToast("Eşzamanlı indirme sayısı 1 ile 5 arasında olmalıdır.", true);
      return;
    }

    try {
      await apiRequest("/api/settings", {
        method: "POST",
        body: { download_dir, max_concurrent, use_aria2 },
      });
      showToast("Ayarlar kaydedildi.");
    } catch (err) {
      showToast(err.message || "Ayarlar kaydedilemedi.", true);
    }
  }

  async function openDownloadFolder() {
    try {
      await apiRequest("/api/open-folder", { method: "POST" });
    } catch (err) {
      showToast(err.message || "Klasör açılamadı.", true);
    }
  }

  function switchTab(tab) {
    state.activeTab = tab;
    for (const btn of els.tabBtns) {
      const active = btn.dataset.tab === tab;
      btn.classList.toggle("active", active);
      btn.setAttribute("aria-selected", active ? "true" : "false");
    }
    els.panelDownloads.classList.toggle("hidden", tab !== "downloads");
    els.panelHistory.classList.toggle("hidden", tab !== "history");
    els.panelSettings.classList.toggle("hidden", tab !== "settings");

    if (tab === "history") loadHistory();
    if (tab === "settings") loadSettings();
  }

  // Event bindings
  els.pasteBtn.addEventListener("click", async () => {
    try {
      if (!navigator.clipboard || !navigator.clipboard.readText) {
        throw new Error("Pano erişimi desteklenmiyor.");
      }
      const text = await navigator.clipboard.readText();
      if (text) {
        els.urlInput.value = text.trim();
        els.urlInput.focus();
      } else {
        showToast("Pano boş.", true);
      }
    } catch (_) {
      showToast("Panodan okuma başarısız. Ctrl+V ile yapıştırabilirsiniz.", true);
    }
  });

  els.analyzeBtn.addEventListener("click", handleAnalyze);
  els.urlInput.addEventListener("keydown", (e) => {
    if (e.key === "Enter") {
      e.preventDefault();
      handleAnalyze();
    }
  });

  els.previewClose.addEventListener("click", () => {
    els.previewCard.classList.add("hidden");
  });

  els.modeVideoBtn.addEventListener("click", () => setMode("video"));
  els.modeAudioBtn.addEventListener("click", () => setMode("audio"));
  els.downloadBtn.addEventListener("click", handleDownload);

  for (const btn of els.tabBtns) {
    btn.addEventListener("click", () => switchTab(btn.dataset.tab));
  }

  els.clearJobsBtn.addEventListener("click", clearJobs);
  els.clearHistoryBtn.addEventListener("click", clearHistory);
  els.saveSettingsBtn.addEventListener("click", saveSettings);
  els.openFolderBtn.addEventListener("click", openDownloadFolder);

  // Init
  loadSettings();
  pollJobs();
  setInterval(pollJobs, 1000);
})();
