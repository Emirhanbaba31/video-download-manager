(() => {
  "use strict";

  const H = window.VDMHelpers;
  const SVG_NS = "http://www.w3.org/2000/svg";
  const BASE_TITLE = "VDM // Video Download Manager";
  const SPARK_SAMPLES = 30;
  const TOAST_DURATION_MS = 3800;
  const RING_CIRCUMFERENCE = 2 * Math.PI * 18;

  const STATUS_LABELS = {
    queued: "Sırada",
    downloading: "İndiriliyor",
    processing: "İşleniyor",
    paused: "Duraklatıldı",
    scheduled: "Zamanlandı",
    finished: "Tamamlandı",
    error: "Hata",
    cancelled: "İptal",
  };

  const STATUS_ICONS = {
    queued: "ic-clock",
    downloading: "ic-download",
    processing: "ic-bolt",
    paused: "ic-pause",
    scheduled: "ic-clock",
    finished: "ic-check",
    error: "ic-alert",
    cancelled: "ic-stop",
  };

  const state = {
    analyzedUrl: "",
    pendingRefererUrl: "",
    pendingReferer: null,
    info: null,
    mode: "video",
    selectedHeight: null,
    activeTab: "downloads",
    activeCategory: "all",
    searchDownloads: "",
    searchHistory: "",
    sortBy: "date-desc",
    viewMode: H.getAppearancePrefs().viewMode || "list",
    jobs: [],
    historyItems: [],
    visibleJobIds: [],
    selectedJobIds: new Set(),
    lastSelectedId: null,
    prevStatuses: new Map(),
    jobSpeedHistory: new Map(),
    totalSpeedHistory: [],
    polling: false,
    pollingOffers: false,
    dragDepth: 0,
  };

  const jobRows = new Map();

  const els = {
    srAnnouncer: document.getElementById("sr-announcer"),
    dropOverlay: document.getElementById("drop-overlay"),
    shutdownBanner: document.getElementById("shutdown-banner"),
    abortShutdownBtn: document.getElementById("abort-shutdown-btn"),
    overallRingWrap: document.getElementById("overall-ring-wrap"),
    overallRingCircle: document.getElementById("overall-ring-circle"),
    overallRingText: document.getElementById("overall-ring-text"),
    statActive: document.getElementById("stat-active"),
    statQueued: document.getElementById("stat-queued"),
    statSpeed: document.getElementById("stat-speed"),
    statCompleted: document.getElementById("stat-completed"),
    statToday: document.getElementById("stat-today"),
    diskWidget: document.getElementById("disk-widget"),
    diskFreeText: document.getElementById("disk-free-text"),
    diskBarFill: document.getElementById("disk-bar-fill"),
    totalSpeedSparkWrap: document.getElementById("total-speed-spark-wrap"),
    btnQuit: document.getElementById("btn-quit"),
    urlCard: document.getElementById("url-card"),
    urlInput: document.getElementById("url-input"),
    batchToggleBtn: document.getElementById("batch-toggle-btn"),
    batchDrawer: document.getElementById("batch-drawer"),
    batchCloseBtn: document.getElementById("batch-close-btn"),
    batchUrlsInput: document.getElementById("batch-urls-input"),
    batchModeSelect: document.getElementById("batch-mode-select"),
    batchHeightSelect: document.getElementById("batch-height-select"),
    batchSubsCheck: document.getElementById("batch-subs-check"),
    batchSubmitBtn: document.getElementById("batch-submit-btn"),
    pasteBtn: document.getElementById("paste-btn"),
    analyzeBtn: document.getElementById("analyze-btn"),
    analyzeSpinner: document.getElementById("analyze-spinner"),
    analyzeIcon: document.getElementById("analyze-icon"),
    analyzeBtnText: document.getElementById("analyze-btn-text"),
    previewSkeleton: document.getElementById("preview-skeleton"),
    previewCard: document.getElementById("preview-card"),
    previewThumb: document.getElementById("preview-thumb"),
    previewThumbPlaceholder: document.getElementById("preview-thumb-placeholder"),
    previewFileIcon: document.getElementById("preview-file-icon"),
    previewTitle: document.getElementById("preview-title"),
    previewClose: document.getElementById("preview-close"),
    previewUploader: document.getElementById("preview-uploader"),
    previewDuration: document.getElementById("preview-duration"),
    previewSite: document.getElementById("preview-site"),
    previewViews: document.getElementById("preview-views"),
    previewChapters: document.getElementById("preview-chapters"),
    previewSubsBadge: document.getElementById("preview-subs-badge"),
    previewLiveBadge: document.getElementById("preview-live-badge"),
    previewPlaylistBadge: document.getElementById("preview-playlist-badge"),
    previewResumableBadge: document.getElementById("preview-resumable-badge"),
    mediaOptionsWrap: document.getElementById("media-options-wrap"),
    fileFilenameBlock: document.getElementById("file-filename-block"),
    fileFilenameInput: document.getElementById("file-filename-input"),
    modeVideoBtn: document.getElementById("mode-video-btn"),
    modeAudioBtn: document.getElementById("mode-audio-btn"),
    videoContainerBlock: document.getElementById("video-container-block"),
    audioFormatBlock: document.getElementById("audio-format-block"),
    videoHeightsBlock: document.getElementById("video-heights-block"),
    containerSelect: document.getElementById("container-select"),
    audioFormatSelect: document.getElementById("audio-format-select"),
    audioBitrateSelect: document.getElementById("audio-bitrate-select"),
    heightChips: document.getElementById("height-chips"),
    dlSubtitlesCheck: document.getElementById("dl-subtitles-check"),
    dlSubtitleLangs: document.getElementById("dl-subtitle-langs"),
    dlSubLangChips: document.getElementById("dl-sub-lang-chips"),
    dlMetadataCheck: document.getElementById("dl-metadata-check"),
    dlThumbCheck: document.getElementById("dl-thumb-check"),
    dlClipStart: document.getElementById("dl-clip-start"),
    dlClipEnd: document.getElementById("dl-clip-end"),
    dlPlaylistItemsWrap: document.getElementById("dl-playlist-items-wrap"),
    dlPlaylistItems: document.getElementById("dl-playlist-items"),
    playlistToggleWrap: document.getElementById("playlist-toggle-wrap"),
    playlistCheckbox: document.getElementById("playlist-checkbox"),
    scheduleCheckbox: document.getElementById("schedule-checkbox"),
    downloadBtn: document.getElementById("download-btn"),
    tabBtns: document.querySelectorAll(".tab-btn"),
    tabDownloadsCount: document.getElementById("tab-downloads-count"),
    tabHistoryCount: document.getElementById("tab-history-count"),
    categoryList: document.getElementById("category-list"),
    mobileCategories: document.getElementById("mobile-categories"),
    panelDownloads: document.getElementById("panel-downloads"),
    panelLibrary: document.getElementById("panel-library"),
    panelBrowser: document.getElementById("panel-browser"),
    panelHistory: document.getElementById("panel-history"),
    panelSettings: document.getElementById("panel-settings"),
    downloadsSearch: document.getElementById("downloads-search"),
    downloadsSort: document.getElementById("downloads-sort"),
    viewListBtn: document.getElementById("view-list-btn"),
    viewGridBtn: document.getElementById("view-grid-btn"),
    historySearch: document.getElementById("history-search"),
    bulkBar: document.getElementById("bulk-bar"),
    bulkCount: document.getElementById("bulk-count"),
    bulkPauseBtn: document.getElementById("bulk-pause-btn"),
    bulkResumeBtn: document.getElementById("bulk-resume-btn"),
    bulkCancelBtn: document.getElementById("bulk-cancel-btn"),
    bulkRemoveBtn: document.getElementById("bulk-remove-btn"),
    bulkClearSelBtn: document.getElementById("bulk-clear-sel-btn"),
    browserUrlInput: document.getElementById("browser-url-input"),
    browserGoBtn: document.getElementById("browser-go-btn"),
    browserQuickLinks: document.getElementById("browser-quick-links"),
    pauseAllBtn: document.getElementById("pause-all-btn"),
    resumeAllBtn: document.getElementById("resume-all-btn"),
    startScheduledBtn: document.getElementById("start-scheduled-btn"),
    clearJobsBtn: document.getElementById("clear-jobs-btn"),
    clearHistoryBtn: document.getElementById("clear-history-btn"),
    jobsList: document.getElementById("jobs-list"),
    historyList: document.getElementById("history-list"),
    settingDir: document.getElementById("setting-dir"),
    settingConcurrent: document.getElementById("setting-concurrent"),
    settingSpeedLimit: document.getElementById("setting-speed-limit"),
    settingAria2: document.getElementById("setting-aria2"),
    settingAria2Hint: document.getElementById("setting-aria2-hint"),
    settingScheduleEnabled: document.getElementById("setting-schedule-enabled"),
    settingScheduleTime: document.getElementById("setting-schedule-time"),
    settingShutdownWhenDone: document.getElementById("setting-shutdown-when-done"),
    settingMinimizeToTray: document.getElementById("setting-minimize-to-tray"),
    settingClipboardWatch: document.getElementById("setting-clipboard-watch"),
    settingStartWithWindows: document.getElementById("setting-start-with-windows"),
    settingSoundEffects: document.getElementById("setting-sound-effects"),
    testSoundBtn: document.getElementById("test-sound-btn"),
    saveSettingsBtn: document.getElementById("save-settings-btn"),
    openFolderBtn: document.getElementById("open-folder-btn"),
    settingExtensionDir: document.getElementById("setting-extension-dir"),
    openExtensionFolderBtn: document.getElementById("open-extension-folder-btn"),
    offerContainer: document.getElementById("offer-container"),
    toastContainer: document.getElementById("toast-container"),
  };

  const totalSpark = H.createSparklineSvg(116, 34, "sparkline-svg");
  els.totalSpeedSparkWrap.appendChild(totalSpark.svg);
  H.updateSparkline(totalSpark, [], SPARK_SAMPLES);

  function announce(text) {
    if (!els.srAnnouncer) return;
    els.srAnnouncer.textContent = "";
    requestAnimationFrame(() => {
      els.srAnnouncer.textContent = text;
    });
  }

  function showToast(message, variantOrError = false) {
    const type =
      typeof variantOrError === "string"
        ? variantOrError
        : variantOrError
        ? "error"
        : "success";

    while (els.toastContainer.children.length >= 5) {
      els.toastContainer.firstElementChild.remove();
    }

    const toast = document.createElement("div");
    toast.className = `toast toast-${type}`;
    toast.setAttribute("role", type === "error" ? "alert" : "status");

    const iconName =
      type === "error" || type === "warning"
        ? "ic-alert"
        : type === "info"
        ? "ic-bolt"
        : "ic-check";

    const iconWrap = document.createElement("span");
    iconWrap.className = "toast-icon";
    iconWrap.appendChild(H.createIcon(iconName));
    toast.appendChild(iconWrap);

    const msg = document.createElement("span");
    msg.className = "toast-msg";
    msg.textContent = message;
    toast.appendChild(msg);

    const closeBtn = document.createElement("button");
    closeBtn.type = "button";
    closeBtn.className = "toast-close";
    closeBtn.setAttribute("aria-label", "Bildirimi kapat");
    closeBtn.appendChild(H.createIcon("ic-x"));
    toast.appendChild(closeBtn);

    const prog = document.createElement("div");
    prog.className = "toast-progress";
    const bar = document.createElement("div");
    bar.className = "toast-progress-bar";
    prog.appendChild(bar);
    toast.appendChild(prog);

    els.toastContainer.appendChild(toast);

    let remaining = TOAST_DURATION_MS;
    let startedAt = Date.now();
    let timer = null;
    let dismissed = false;

    const dismiss = () => {
      if (dismissed) return;
      dismissed = true;
      clearTimeout(timer);
      toast.classList.add("toast-out");
      setTimeout(() => toast.remove(), 190);
    };

    const startTimer = () => {
      startedAt = Date.now();
      clearTimeout(timer);
      timer = setTimeout(dismiss, remaining);
    };

    const pauseTimer = () => {
      if (dismissed) return;
      clearTimeout(timer);
      remaining = Math.max(250, remaining - (Date.now() - startedAt));
    };

    closeBtn.addEventListener("click", dismiss);
    toast.addEventListener("mouseenter", pauseTimer);
    toast.addEventListener("mouseleave", startTimer);
    toast.addEventListener("focusin", pauseTimer);
    toast.addEventListener("focusout", startTimer);

    startTimer();
  }

  async function apiRequest(path, options = {}) {
    const opts = {
      method: options.method || "GET",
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

  function formatHeightLabel(h) {
    if (h === null || h === undefined) return "En İyi";
    if (h === 2160) return "2160p";
    if (h === 1440) return "1440p";
    return `${h}p`;
  }

  function getQualityBadge(h) {
    if (h === null || h === undefined) return { text: "OTO", cls: "badge-auto" };
    if (h >= 2160) return { text: "4K", cls: "badge-4k" };
    if (h >= 1440) return { text: "2K", cls: "badge-2k" };
    if (h >= 1080) return { text: "Full HD", cls: "badge-fhd" };
    if (h >= 720) return { text: "HD", cls: "badge-hd" };
    return null;
  }

  function isEditableTarget(el) {
    if (!el) return false;
    const tag = el.tagName;
    return tag === "INPUT" || tag === "TEXTAREA" || tag === "SELECT" || el.isContentEditable;
  }

  function anyOverlayOpen() {
    return Boolean(
      (window.VDMPlayer && window.VDMPlayer.isOpen()) ||
        (window.VDMUI &&
          (window.VDMUI.isCommandPaletteOpen() || window.VDMUI.isOnboardingOpen()))
    );
  }

  function syncMediaLibrary() {
    if (window.VDMPlayer) {
      window.VDMPlayer.syncMedia(state.jobs, state.historyItems);
    }
  }

  function setViewMode(mode, persist = true) {
    state.viewMode = mode === "grid" ? "grid" : "list";
    const isGrid = state.viewMode === "grid";
    els.jobsList.classList.toggle("view-grid", isGrid);
    els.jobsList.classList.toggle("view-list", !isGrid);
    if (els.viewListBtn) {
      els.viewListBtn.classList.toggle("active", !isGrid);
      els.viewListBtn.setAttribute("aria-pressed", String(!isGrid));
    }
    if (els.viewGridBtn) {
      els.viewGridBtn.classList.toggle("active", isGrid);
      els.viewGridBtn.setAttribute("aria-pressed", String(isGrid));
    }
    if (persist) H.saveAppearancePrefs({ viewMode: state.viewMode });
  }

  function updateTodayStats() {
    if (!els.statToday) return;
    const now = new Date();
    const y = now.getFullYear();
    const m = now.getMonth();
    const d = now.getDate();

    let count = 0;
    let totalBytes = 0;
    for (const item of state.historyItems) {
      if (!item || !item.date) continue;
      const dt = new Date(item.date);
      if (isNaN(dt.getTime())) continue;
      if (dt.getFullYear() === y && dt.getMonth() === m && dt.getDate() === d) {
        count++;
        if (typeof item.size === "number" && isFinite(item.size) && item.size > 0) {
          totalBytes += item.size;
        }
      }
    }
    els.statToday.textContent = `${count} dosya • ${H.formatBytes(totalBytes) || "0 B"}`;
  }

  async function pollDisk() {
    if (!els.diskWidget) return;
    try {
      const info = await apiRequest("/api/disk");
      if (typeof info.total === "number" && info.total > 0 && typeof info.free === "number") {
        const usedPct = Math.min(100, Math.max(0, Math.round((info.used / info.total) * 100)));
        els.diskFreeText.textContent = `${H.formatBytes(info.free)} boş`;
        els.diskBarFill.style.width = `${usedPct}%`;
        els.diskBarFill.classList.toggle("warn", usedPct >= 85 && usedPct < 95);
        els.diskBarFill.classList.toggle("crit", usedPct >= 95);
        els.diskWidget.title = `Disk: ${H.formatBytes(info.free)} boş / ${H.formatBytes(info.total)} toplam (%${usedPct} dolu)`;
        els.diskWidget.classList.remove("hidden");
      }
    } catch (_) {
      // keep previous disk indicator or stay hidden
    }
  }

  function updateShutdownBanner(pending) {
    els.shutdownBanner.classList.toggle("hidden", !pending);
  }

  function setAnalyzing(loading) {
    els.analyzeBtn.disabled = loading;
    els.urlInput.disabled = loading;
    if (els.urlCard) els.urlCard.classList.toggle("is-analyzing", loading);
    if (window.VDMUI && window.VDMUI.setDeckAnalyzing) window.VDMUI.setDeckAnalyzing(loading);
    els.analyzeSpinner.classList.toggle("hidden", !loading);
    els.analyzeIcon.classList.toggle("hidden", loading);
    els.analyzeBtnText.textContent = loading ? "Analiz ediliyor..." : "Analiz Et";
    if (loading) {
      els.previewCard.classList.add("hidden");
      els.previewSkeleton.classList.remove("hidden");
      if (window.VDMUI) window.VDMUI.closeRecentUrls();
      announce("Bağlantı analiz ediliyor");
    } else {
      els.previewSkeleton.classList.add("hidden");
    }
  }

  function setMode(mode, persist = true) {
    state.mode = mode === "audio" ? "audio" : "video";
    const isVideo = state.mode === "video";
    els.modeVideoBtn.classList.toggle("active", isVideo);
    els.modeAudioBtn.classList.toggle("active", !isVideo);
    els.modeVideoBtn.setAttribute("aria-pressed", String(isVideo));
    els.modeAudioBtn.setAttribute("aria-pressed", String(!isVideo));
    els.videoContainerBlock.classList.toggle("hidden", !isVideo);
    els.videoHeightsBlock.classList.toggle("hidden", !isVideo);
    els.audioFormatBlock.classList.toggle("hidden", isVideo);
    if (persist) H.saveDownloadPrefs({ mode: state.mode });
  }

  function resolveInitialHeight(availableHeights, savedHeight) {
    if (savedHeight === undefined || savedHeight === null) return null;
    if (availableHeights.includes(savedHeight)) return savedHeight;
    let best = null;
    for (const h of availableHeights) {
      if (h <= savedHeight && (best === null || h > best)) best = h;
    }
    return best;
  }

  function parseTimeInput(raw) {
    const s = String(raw || "").trim();
    if (!s) return null;
    if (/^\d+(\.\d+)?$/.test(s)) return parseFloat(s);
    const parts = s.split(":").map(Number);
    if (parts.some((n) => !isFinite(n) || n < 0)) return NaN;
    if (parts.length === 2) return parts[0] * 60 + parts[1];
    if (parts.length === 3) return parts[0] * 3600 + parts[1] * 60 + parts[2];
    return NaN;
  }

  function renderHeightChips(heights, filesizes, savedHeight, fpsByHeight) {
    els.heightChips.replaceChildren();
    const cleanHeights = Array.isArray(heights) ? heights : [];
    const list = [null, ...cleanHeights];
    state.selectedHeight = resolveInitialHeight(cleanHeights, savedHeight);

    for (const h of list) {
      const isSelected = h === state.selectedHeight;
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = isSelected ? "height-chip active" : "height-chip";
      btn.setAttribute("aria-pressed", String(isSelected));

      const top = document.createElement("span");
      top.className = "chip-top";

      const main = document.createElement("span");
      main.className = "chip-main";
      main.textContent = formatHeightLabel(h);
      top.appendChild(main);

      const badge = getQualityBadge(h);
      if (badge) {
        const b = document.createElement("span");
        b.className = `chip-badge ${badge.cls}`;
        b.textContent = badge.text;
        top.appendChild(b);
      }

      const fps = h !== null && fpsByHeight ? fpsByHeight[String(h)] : null;
      if (typeof fps === "number" && fps >= 48) {
        const fb = document.createElement("span");
        fb.className = "chip-badge badge-fps";
        fb.textContent = `${fps}fps`;
        top.appendChild(fb);
      }

      btn.appendChild(top);

      if (h !== null && filesizes && filesizes[String(h)]) {
        const sub = document.createElement("span");
        sub.className = "chip-sub";
        sub.textContent = `~${H.formatBytes(filesizes[String(h)])}`;
        btn.appendChild(sub);
      }

      btn.addEventListener("click", () => {
        state.selectedHeight = h;
        H.saveDownloadPrefs({ height: h });
        for (const child of els.heightChips.children) {
          const active = child === btn;
          child.classList.toggle("active", active);
          child.setAttribute("aria-pressed", String(active));
        }
      });

      els.heightChips.appendChild(btn);
    }
  }

  function applySavedPrefsToControls() {
    const prefs = H.loadDownloadPrefs();
    if (prefs.container) els.containerSelect.value = prefs.container;
    if (prefs.audio_format) els.audioFormatSelect.value = prefs.audio_format;
    if (prefs.audio_bitrate && els.audioBitrateSelect) els.audioBitrateSelect.value = prefs.audio_bitrate;
    if (typeof prefs.download_subtitles === "boolean" && els.dlSubtitlesCheck) els.dlSubtitlesCheck.checked = prefs.download_subtitles;
    if (prefs.subtitle_langs && els.dlSubtitleLangs) els.dlSubtitleLangs.value = prefs.subtitle_langs;
    if (typeof prefs.embed_metadata === "boolean" && els.dlMetadataCheck) els.dlMetadataCheck.checked = prefs.embed_metadata;
    if (typeof prefs.embed_thumbnail === "boolean" && els.dlThumbCheck) els.dlThumbCheck.checked = prefs.embed_thumbnail;
    if (prefs.mode) setMode(prefs.mode, false);
    return prefs;
  }

  function renderPreview(info) {
    const isFile = info.kind === "file";
    els.scheduleCheckbox.checked = false;
    if (els.dlClipStart) els.dlClipStart.value = "";
    if (els.dlClipEnd) els.dlClipEnd.value = "";
    if (els.dlPlaylistItems) els.dlPlaylistItems.value = "";

    if (isFile) {
      const fname = info.title || "dosya";
      els.previewTitle.textContent = fname;
      els.previewUploader.textContent =
        typeof info.filesize === "number" && info.filesize >= 0
          ? H.formatBytes(info.filesize)
          : "Boyut bilinmiyor";
      els.previewDuration.textContent = info.content_type || "application/octet-stream";
      els.previewSite.textContent = "";
      if (els.previewViews) els.previewViews.classList.add("hidden");
      if (els.previewChapters) els.previewChapters.classList.add("hidden");
      if (els.previewSubsBadge) els.previewSubsBadge.classList.add("hidden");
      if (els.previewLiveBadge) els.previewLiveBadge.classList.add("hidden");

      els.previewThumb.removeAttribute("src");
      els.previewThumb.classList.add("hidden");
      els.previewThumbPlaceholder.classList.add("hidden");
      els.previewFileIcon.classList.remove("hidden");

      els.previewPlaylistBadge.classList.add("hidden");
      els.playlistToggleWrap.classList.add("hidden");
      els.playlistCheckbox.checked = false;
      els.previewResumableBadge.classList.toggle("hidden", !info.resumable);

      els.mediaOptionsWrap.classList.add("hidden");
      els.fileFilenameBlock.classList.remove("hidden");
      els.fileFilenameInput.value = fname;
    } else {
      const prefs = applySavedPrefsToControls();
      els.previewTitle.textContent = info.title || "Başlıksız";
      els.previewUploader.textContent = info.uploader || "";
      els.previewDuration.textContent = H.formatDuration(info.duration);
      els.previewSite.textContent = info.extractor || "";

      if (els.previewViews) {
        if (typeof info.view_count === "number" && info.view_count > 0) {
          els.previewViews.textContent = `${info.view_count.toLocaleString("tr-TR")} izlenme`;
          els.previewViews.classList.remove("hidden");
        } else {
          els.previewViews.classList.add("hidden");
        }
      }
      if (els.previewChapters) {
        if (typeof info.chapters_count === "number" && info.chapters_count > 0) {
          els.previewChapters.textContent = `${info.chapters_count} bölüm`;
          els.previewChapters.classList.remove("hidden");
        } else {
          els.previewChapters.classList.add("hidden");
        }
      }
      if (els.previewLiveBadge) {
        els.previewLiveBadge.classList.toggle("hidden", !info.is_live);
      }

      const availSubs = Array.isArray(info.subtitles) ? info.subtitles : [];
      if (els.previewSubsBadge) {
        if (availSubs.length > 0) {
          els.previewSubsBadge.textContent = `${availSubs.length} altyazı dili`;
          els.previewSubsBadge.classList.remove("hidden");
        } else {
          els.previewSubsBadge.classList.add("hidden");
        }
      }
      if (els.dlSubLangChips) {
        els.dlSubLangChips.replaceChildren();
        const topLangs = availSubs.slice(0, 8);
        for (const lang of topLangs) {
          const c = document.createElement("button");
          c.type = "button";
          c.className = "sub-lang-chip mono";
          c.textContent = lang;
          c.addEventListener("click", () => {
            if (els.dlSubtitlesCheck) els.dlSubtitlesCheck.checked = true;
            const cur = (els.dlSubtitleLangs ? els.dlSubtitleLangs.value : "")
              .split(",")
              .map((x) => x.trim())
              .filter(Boolean);
            if (!cur.includes(lang)) cur.push(lang);
            if (els.dlSubtitleLangs) els.dlSubtitleLangs.value = cur.join(",");
          });
          els.dlSubLangChips.appendChild(c);
        }
      }

      els.previewFileIcon.classList.add("hidden");
      els.previewResumableBadge.classList.add("hidden");
      els.mediaOptionsWrap.classList.remove("hidden");
      els.fileFilenameBlock.classList.add("hidden");

      if (H.isSafeHttpUrl(info.thumbnail)) {
        els.previewThumb.src = info.thumbnail;
        els.previewThumb.classList.remove("hidden");
        els.previewThumbPlaceholder.classList.add("hidden");
        H.rememberThumbnail(`url:${state.analyzedUrl}`, info.thumbnail);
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
        if (els.dlPlaylistItemsWrap) els.dlPlaylistItemsWrap.classList.remove("hidden");
      } else {
        els.previewPlaylistBadge.classList.add("hidden");
        els.playlistToggleWrap.classList.add("hidden");
        els.playlistCheckbox.checked = false;
        if (els.dlPlaylistItemsWrap) els.dlPlaylistItemsWrap.classList.add("hidden");
      }

      renderHeightChips(info.heights, info.filesizes, prefs.height, info.fps_by_height);
      setMode(prefs.mode || state.mode, false);
    }

    els.previewCard.classList.remove("hidden");
    announce(`Analiz tamamlandı: ${info.title || "hazır"}`);
  }

  async function handleAnalyze() {
    const url = els.urlInput.value.trim();
    if (!url) {
      showToast("Lütfen bir bağlantı girin.", "error");
      els.urlInput.focus();
      return;
    }
    const referer = state.pendingRefererUrl === url ? state.pendingReferer : null;
    if (!referer) {
      state.pendingRefererUrl = "";
      state.pendingReferer = null;
    }
    setAnalyzing(true);
    try {
      const info = await apiRequest("/api/info", {
        method: "POST",
        body: referer ? { url, referer } : { url },
      });
      state.analyzedUrl = url;
      state.info = info;
      H.addRecentUrl(url, info.title || "");
      if (window.VDMUI) window.VDMUI.refreshRecentUrls();
      renderPreview(info);
    } catch (err) {
      showToast(err.message || "Analiz başarısız oldu.", "error");
      announce("Analiz başarısız oldu");
    } finally {
      setAnalyzing(false);
    }
  }

  async function handleDownload() {
    if (!state.info || !state.analyzedUrl) return;

    if ("Notification" in window && Notification.permission === "default") {
      Notification.requestPermission().catch(() => {});
    }

    const schedule = Boolean(els.scheduleCheckbox.checked);
    const isFile = state.info.kind === "file";
    const referer = state.pendingRefererUrl === state.analyzedUrl ? state.pendingReferer : null;
    let payload;

    if (isFile) {
      const fname = els.fileFilenameInput.value.trim() || state.info.title || "dosya";
      payload = {
        url: state.analyzedUrl,
        kind: "file",
        filename: fname,
        title: fname,
        schedule,
      };
    } else {
      const audioBitrate = els.audioBitrateSelect ? els.audioBitrateSelect.value : "192";
      const downloadSubtitles = Boolean(els.dlSubtitlesCheck && els.dlSubtitlesCheck.checked);
      const subtitleLangs = (els.dlSubtitleLangs ? els.dlSubtitleLangs.value : "tr,en").trim() || "tr,en";
      const embedMetadata = Boolean(els.dlMetadataCheck && els.dlMetadataCheck.checked);
      const embedThumbnail = Boolean(els.dlThumbCheck && els.dlThumbCheck.checked);
      const playlistItems = els.dlPlaylistItems ? els.dlPlaylistItems.value.trim() : "";

      const clipStart = parseTimeInput(els.dlClipStart ? els.dlClipStart.value : "");
      const clipEnd = parseTimeInput(els.dlClipEnd ? els.dlClipEnd.value : "");
      if (clipStart !== null || clipEnd !== null) {
        if (clipStart === null || clipEnd === null || isNaN(clipStart) || isNaN(clipEnd) || clipEnd <= clipStart) {
          showToast("Kesit indirmek için geçerli Başlangıç ve Bitiş süresi girin (örn. 00:30 → 01:45).", "warning");
          return;
        }
      }

      H.saveDownloadPrefs({
        mode: state.mode,
        height: state.selectedHeight,
        container: els.containerSelect.value,
        audio_format: els.audioFormatSelect.value,
        audio_bitrate: audioBitrate,
        download_subtitles: downloadSubtitles,
        subtitle_langs: subtitleLangs,
        embed_metadata: embedMetadata,
        embed_thumbnail: embedThumbnail,
      });
      payload = {
        url: state.analyzedUrl,
        kind: "media",
        title: state.info.title || state.analyzedUrl,
        mode: state.mode,
        height: state.mode === "video" ? state.selectedHeight : null,
        container: els.containerSelect.value,
        audio_format: els.audioFormatSelect.value,
        audio_bitrate: audioBitrate,
        download_subtitles: downloadSubtitles,
        subtitle_langs: subtitleLangs,
        embed_metadata: embedMetadata,
        embed_thumbnail: embedThumbnail,
        playlist: Boolean(state.info.is_playlist && els.playlistCheckbox.checked),
        schedule,
      };
      if (playlistItems && payload.playlist) payload.playlist_items = playlistItems;
      if (clipStart !== null && clipEnd !== null) {
        payload.clip_start = clipStart;
        payload.clip_end = clipEnd;
      }
    }
    if (referer) {
      payload.referer = referer;
    }

    els.downloadBtn.disabled = true;
    try {
      const created = await apiRequest("/api/download", {
        method: "POST",
        body: payload,
      });
      if (created && created.id && !isFile && H.isSafeHttpUrl(state.info.thumbnail)) {
        H.rememberThumbnail(`id:${created.id}`, state.info.thumbnail);
      }
      showToast(schedule ? "İndirme zamanlandı." : "İndirme kuyruğa eklendi.", "success");
      els.scheduleCheckbox.checked = false;
      switchTab("downloads");
      pollJobs();
    } catch (err) {
      showToast(err.message || "İndirme başlatılamadı.", "error");
    } finally {
      els.downloadBtn.disabled = false;
    }
  }

  function updateOverallProgress(jobs) {
    let dlBytes = 0;
    let totBytes = 0;
    let pctSum = 0;
    let activeCount = 0;

    for (const j of jobs) {
      if (j.status === "downloading" || j.status === "processing") {
        activeCount++;
        const p = Math.max(0, Math.min(100, Number(j.percent) || 0));
        pctSum += p;
        if (typeof j.total_bytes === "number" && j.total_bytes > 0) {
          totBytes += j.total_bytes;
          dlBytes += Math.min(j.total_bytes, Number(j.downloaded_bytes) || 0);
        }
      }
    }

    if (activeCount === 0) {
      document.title = BASE_TITLE;
      if (els.overallRingCircle) {
        els.overallRingCircle.style.strokeDashoffset = String(RING_CIRCUMFERENCE);
      }
      if (els.overallRingText) els.overallRingText.textContent = "0%";
      if (els.overallRingWrap) els.overallRingWrap.classList.remove("live");
      if (window.VDMUI && window.VDMUI.setDeckTelemetry) {
        window.VDMUI.setDeckTelemetry({ progressPct: 28, activeCount: 0 });
      }
      return;
    }

    const overall = Math.max(
      0,
      Math.min(
        100,
        totBytes > 0 ? Math.round((dlBytes * 100) / totBytes) : Math.round(pctSum / activeCount)
      )
    );
    document.title = `(${overall}%) VDM`;
    if (els.overallRingCircle) {
      const offset = RING_CIRCUMFERENCE * (1 - overall / 100);
      els.overallRingCircle.style.strokeDashoffset = offset.toFixed(2);
    }
    if (els.overallRingText) els.overallRingText.textContent = `${overall}%`;
    if (els.overallRingWrap) els.overallRingWrap.classList.add("live");
    if (window.VDMUI && window.VDMUI.setDeckTelemetry) {
      window.VDMUI.setDeckTelemetry({ progressPct: overall, activeCount });
    }
  }

  function updateCategoryCounts(jobs) {
    const counts = {
      all: jobs.length,
      video: 0,
      audio: 0,
      documents: 0,
      programs: 0,
      archives: 0,
      other: 0,
    };
    for (const job of jobs) {
      const cat = H.classifyJob(job);
      if (counts[cat] !== undefined) counts[cat]++;
    }
    for (const el of document.querySelectorAll("[data-cat-count]")) {
      el.textContent = String(counts[el.dataset.catCount] || 0);
    }
  }

  function updateStats(jobs) {
    let active = 0;
    let queued = 0;
    let totalSpeed = 0;
    let completed = 0;

    for (const j of jobs) {
      if (j.status === "downloading" || j.status === "processing") {
        active++;
        if (typeof j.speed === "number" && isFinite(j.speed) && j.speed > 0) {
          totalSpeed += j.speed;
        }
      } else if (j.status === "queued" || j.status === "scheduled") {
        queued++;
      } else if (j.status === "finished") {
        completed++;
      }
    }

    state.totalSpeedHistory.push(totalSpeed);
    if (state.totalSpeedHistory.length > SPARK_SAMPLES) {
      state.totalSpeedHistory.shift();
    }
    H.updateSparkline(totalSpark, state.totalSpeedHistory, SPARK_SAMPLES);

    els.statActive.textContent = String(active);
    els.statQueued.textContent = String(queued);
    els.statSpeed.textContent = H.formatSpeed(totalSpeed);
    els.statSpeed.classList.toggle("live", totalSpeed > 0);
    if (window.VDMUI && window.VDMUI.setLiveSpeed) window.VDMUI.setLiveSpeed(totalSpeed);
    els.statCompleted.textContent = String(completed);
    els.tabDownloadsCount.textContent = String(jobs.length);

    updateCategoryCounts(jobs);
    updateOverallProgress(jobs);
  }

  function setCategory(cat) {
    state.activeCategory = cat;
    for (const btn of document.querySelectorAll("[data-category]")) {
      const isActive = btn.dataset.category === cat;
      btn.classList.toggle("active", isActive);
      btn.setAttribute("aria-pressed", String(isActive));
    }
    if (state.activeTab !== "downloads") {
      switchTab("downloads");
    }
    renderJobs();
  }

  function getFilteredSortedJobs() {
    const q = state.searchDownloads.trim().toLowerCase();
    const filtered = state.jobs.filter((job) => {
      if (state.activeCategory !== "all" && H.classifyJob(job) !== state.activeCategory) {
        return false;
      }
      if (!q) return true;
      const hay = `${job.title || ""} ${job.filename || ""} ${job.url || ""} ${job.container || ""} ${job.audio_format || ""}`.toLowerCase();
      return hay.includes(q);
    });

    const sorted = filtered.slice();
    switch (state.sortBy) {
      case "date-asc":
        sorted.sort((a, b) => (a.created_at || 0) - (b.created_at || 0));
        break;
      case "name-asc":
        sorted.sort((a, b) => (a.title || a.url || "").localeCompare(b.title || b.url || "", "tr"));
        break;
      case "name-desc":
        sorted.sort((a, b) => (b.title || b.url || "").localeCompare(a.title || a.url || "", "tr"));
        break;
      case "size-desc":
        sorted.sort(
          (a, b) =>
            (b.total_bytes || b.downloaded_bytes || 0) -
            (a.total_bytes || a.downloaded_bytes || 0)
        );
        break;
      case "progress-desc":
        sorted.sort((a, b) => {
          const pa = a.status === "finished" ? 100 : Number(a.percent) || 0;
          const pb = b.status === "finished" ? 100 : Number(b.percent) || 0;
          return pb - pa;
        });
        break;
      case "date-desc":
      default:
        sorted.sort((a, b) => (b.created_at || 0) - (a.created_at || 0));
        break;
    }
    return sorted;
  }

  function buildEmptyIllustration(kind) {
    const svg = document.createElementNS(SVG_NS, "svg");
    svg.setAttribute("viewBox", "0 0 140 92");
    svg.setAttribute("width", "140");
    svg.setAttribute("height", "92");
    svg.setAttribute("class", "empty-illustration");
    svg.setAttribute("aria-hidden", "true");

    const addEl = (tag, attrs) => {
      const node = document.createElementNS(SVG_NS, tag);
      for (const [k, v] of Object.entries(attrs)) node.setAttribute(k, v);
      svg.appendChild(node);
    };

    if (kind === "downloads") {
      addEl("polygon", {
        points: "70,8 106,28 106,64 70,84 34,64 34,28",
        fill: "currentColor",
        "fill-opacity": "0.06",
        stroke: "currentColor",
        "stroke-width": "1.6",
        "stroke-dasharray": "5 3",
      });
      addEl("polygon", {
        points: "70,18 96,33 96,59 70,74 44,59 44,33",
        fill: "currentColor",
        "fill-opacity": "0.1",
        stroke: "currentColor",
        "stroke-width": "1.5",
      });
      addEl("path", {
        d: "M70 30v24m0 0l-10-10m10 10l10-10M56 62h28",
        fill: "none",
        stroke: "currentColor",
        "stroke-width": "2.3",
        "stroke-linecap": "round",
        "stroke-linejoin": "round",
      });
    } else if (kind === "search") {
      addEl("circle", {
        cx: "62",
        cy: "44",
        r: "22",
        fill: "currentColor",
        "fill-opacity": "0.08",
        stroke: "currentColor",
        "stroke-width": "1.8",
      });
      addEl("path", {
        d: "M78 60l16 16M54 44h16",
        fill: "none",
        stroke: "currentColor",
        "stroke-width": "2.3",
        "stroke-linecap": "round",
      });
    } else {
      addEl("circle", {
        cx: "70",
        cy: "46",
        r: "26",
        fill: "currentColor",
        "fill-opacity": "0.06",
        stroke: "currentColor",
        "stroke-width": "1.7",
        "stroke-dasharray": "5 3",
      });
      addEl("path", {
        d: "M70 30v17l11 7",
        fill: "none",
        stroke: "currentColor",
        "stroke-width": "2.2",
        "stroke-linecap": "round",
        "stroke-linejoin": "round",
      });
    }

    return svg;
  }

  function createEmptyState(kind) {
    const wrap = document.createElement("div");
    wrap.className = "empty-state";
    wrap.dataset.emptyKind = kind;
    wrap.appendChild(buildEmptyIllustration(kind === "history-search" ? "search" : kind));

    const title = document.createElement("h3");
    title.className = "empty-title";

    const sub = document.createElement("p");
    sub.className = "empty-sub";

    if (kind === "downloads") {
      title.textContent = "İndirme kuyruğu hazır";
      sub.textContent = "Başlamak için yukarıya bir video, oynatma listesi veya dosya bağlantısı yapıştırın.";
      wrap.append(title, sub);

      const hints = document.createElement("div");
      hints.className = "empty-hints";

      const hint1 = document.createElement("span");
      hint1.className = "empty-hint-pill";
      const k1 = document.createElement("kbd");
      k1.textContent = "Ctrl+V";
      hint1.append(k1, document.createTextNode("Herhangi bir yerde yapıştırıp analiz et"));

      const hint2 = document.createElement("span");
      hint2.className = "empty-hint-pill";
      const k2 = document.createElement("kbd");
      k2.textContent = "Ctrl+K";
      hint2.append(k2, document.createTextNode("Komut paleti ile hızlı işlem"));

      hints.append(hint1, hint2);
      wrap.appendChild(hints);
    } else if (kind === "search") {
      title.textContent = "Eşleşen indirme bulunamadı";
      sub.textContent = "Seçili kategori veya arama filtresiyle eşleşen bir kayıt yok.";
      wrap.append(title, sub);

      const resetBtn = document.createElement("button");
      resetBtn.type = "button";
      resetBtn.className = "btn btn-secondary btn-sm";
      resetBtn.textContent = "Filtreleri Temizle";
      resetBtn.addEventListener("click", () => {
        state.searchDownloads = "";
        els.downloadsSearch.value = "";
        setCategory("all");
      });
      wrap.appendChild(resetBtn);
    } else if (kind === "history-search") {
      title.textContent = "Geçmişte eşleşme bulunamadı";
      sub.textContent = "Arama ifadesiyle eşleşen bir indirme kaydı yok.";
      wrap.append(title, sub);

      const resetBtn = document.createElement("button");
      resetBtn.type = "button";
      resetBtn.className = "btn btn-secondary btn-sm";
      resetBtn.textContent = "Aramayı Temizle";
      resetBtn.addEventListener("click", () => {
        state.searchHistory = "";
        els.historySearch.value = "";
        renderHistory();
      });
      wrap.appendChild(resetBtn);
    } else {
      title.textContent = "İndirme geçmişi boş";
      sub.textContent = "Tamamlanan tüm indirmeleriniz burada listelenir.";
      wrap.append(title, sub);
    }

    return wrap;
  }

  function makeActionBtn(iconId, label, className, onClick, iconOnly = false) {
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = className;
    btn.title = label;
    btn.setAttribute("aria-label", label);
    btn.appendChild(H.createIcon(iconId));
    if (!iconOnly) {
      const sp = document.createElement("span");
      sp.textContent = label;
      btn.appendChild(sp);
    }
    btn.addEventListener("click", (e) => {
      e.stopPropagation();
      onClick();
    });
    return btn;
  }

  function createCheckDrawSvg() {
    const svg = document.createElementNS(SVG_NS, "svg");
    svg.setAttribute("viewBox", "0 0 24 24");
    svg.setAttribute("class", "icon");
    svg.setAttribute("aria-hidden", "true");
    const path = document.createElementNS(SVG_NS, "path");
    path.setAttribute("d", "M5 13l4 4L19 7");
    path.setAttribute("fill", "none");
    path.setAttribute("stroke", "currentColor");
    path.setAttribute("stroke-width", "2.4");
    path.setAttribute("stroke-linecap", "round");
    path.setAttribute("stroke-linejoin", "round");
    path.setAttribute("class", "check-draw-path");
    svg.appendChild(path);
    return svg;
  }

  function rebuildJobActions(row, job, playable) {
    const actions = row.actions;
    actions.replaceChildren();
    const id = job.id;

    if (job.status === "downloading" || job.status === "queued") {
      actions.appendChild(makeActionBtn("ic-pause", "Duraklat", "btn btn-secondary btn-sm", () => pauseJob(id)));
      actions.appendChild(makeActionBtn("ic-stop", "İptal", "btn-icon btn-icon-danger", () => cancelJob(id), true));
    } else if (job.status === "processing") {
      actions.appendChild(makeActionBtn("ic-stop", "İptal", "btn btn-danger-ghost btn-sm", () => cancelJob(id)));
    } else if (job.status === "paused") {
      actions.appendChild(makeActionBtn("ic-play", "Devam", "btn btn-secondary btn-sm", () => resumeJob(id)));
      actions.appendChild(makeActionBtn("ic-stop", "İptal", "btn-icon btn-icon-danger", () => cancelJob(id), true));
    } else if (job.status === "scheduled") {
      actions.appendChild(makeActionBtn("ic-play", "Şimdi başlat", "btn btn-secondary btn-sm", () => resumeJob(id)));
      actions.appendChild(makeActionBtn("ic-stop", "İptal", "btn-icon btn-icon-danger", () => cancelJob(id), true));
    } else {
      if (job.status === "finished") {
        if (playable) {
          actions.appendChild(
            makeActionBtn("ic-play", "Oynat", "btn btn-primary btn-sm", () => {
              if (window.VDMPlayer) window.VDMPlayer.openById(id);
            })
          );
        }
        actions.appendChild(makeActionBtn("ic-folder", "Klasörde Göster", "btn btn-secondary btn-sm", () => openInExplorer(id)));
      }
      if (job.status === "error" || job.status === "cancelled") {
        actions.appendChild(makeActionBtn("ic-refresh", "Tekrar Dene", "btn btn-secondary btn-sm", () => retryJob(id)));
      }
      actions.appendChild(makeActionBtn("ic-trash", "Kaldır", "btn-icon", () => deleteJob(id), true));
    }
    row.lastActionStatus = job.status;
    row.lastPlayable = playable;
  }

  function createJobRow(job) {
    const card = document.createElement("div");
    card.className = "job-card row-enter";
    card.setAttribute("role", "listitem");
    card.setAttribute("tabindex", "0");
    card.dataset.jobId = job.id;

    const grid = document.createElement("div");
    grid.className = "job-row-grid";

    const cb = document.createElement("input");
    cb.type = "checkbox";
    cb.className = "job-select-cb";
    cb.setAttribute("aria-label", `Seç: ${job.title || job.url}`);
    cb.addEventListener("click", (e) => {
      e.stopPropagation();
      toggleRowSelection(job.id, true, e.shiftKey);
    });
    grid.appendChild(cb);

    const media = document.createElement("div");
    media.className = "job-media";

    const thumb = document.createElement("img");
    thumb.className = "job-thumb hidden";
    thumb.alt = "";
    thumb.loading = "lazy";
    thumb.decoding = "async";
    thumb.addEventListener("error", () => {
      thumb.classList.add("hidden");
      media.classList.remove("has-thumb");
      catIconWrap.classList.remove("hidden");
    });

    const catIconWrap = document.createElement("span");
    catIconWrap.className = "job-cat-icon";

    const playHint = document.createElement("span");
    playHint.className = "job-media-play-hint";
    playHint.setAttribute("aria-hidden", "true");
    playHint.appendChild(H.createIcon("ic-play"));

    media.append(thumb, catIconWrap, playHint);
    grid.appendChild(media);

    const body = document.createElement("div");
    body.className = "job-body";

    const head = document.createElement("div");
    head.className = "job-head";

    const titleWrap = document.createElement("div");
    titleWrap.className = "job-title-wrap";

    const titleEl = document.createElement("div");
    titleEl.className = "job-title";
    titleWrap.appendChild(titleEl);

    const subRow = document.createElement("div");
    subRow.className = "job-sub-row";

    const domainChip = document.createElement("span");
    domainChip.className = "job-domain-chip hidden";
    const subEl = document.createElement("div");
    subEl.className = "job-sub";
    subRow.append(domainChip, subEl);
    titleWrap.appendChild(subRow);

    const badge = document.createElement("span");
    badge.className = "status-badge";
    const badgeIconWrap = document.createElement("span");
    const badgeText = document.createElement("span");
    badge.append(badgeIconWrap, badgeText);

    head.append(titleWrap, badge);
    body.appendChild(head);

    const track = document.createElement("div");
    track.className = "progress-track";
    const fill = document.createElement("div");
    fill.className = "progress-fill";
    track.appendChild(fill);
    body.appendChild(track);

    const metaRow = document.createElement("div");
    metaRow.className = "job-meta-row";

    const metrics = document.createElement("div");
    metrics.className = "job-metrics";
    const mPct = document.createElement("span");
    mPct.className = "metric-pct";
    const mSpeed = document.createElement("span");
    mSpeed.className = "metric-speed accent hidden";
    const mEta = document.createElement("span");
    mEta.className = "metric-eta hidden";
    const mSize = document.createElement("span");
    mSize.className = "metric-size hidden";

    const mConnWrap = document.createElement("span");
    mConnWrap.className = "metric-conn-wrap hidden";
    const mPips = document.createElement("span");
    mPips.className = "segment-pips";
    mPips.setAttribute("aria-hidden", "true");
    const mConn = document.createElement("span");
    mConn.className = "metric-conn";
    mConnWrap.append(mPips, mConn);

    metrics.append(mPct, mSpeed, mEta, mSize, mConnWrap);

    const right = document.createElement("div");
    right.className = "job-right";

    const sparkWrap = document.createElement("div");
    sparkWrap.className = "job-spark-wrap idle";
    const spark = H.createSparklineSvg(78, 24, "sparkline-svg");
    sparkWrap.appendChild(spark.svg);

    const actions = document.createElement("div");
    actions.className = "job-actions";

    right.append(sparkWrap, actions);
    metaRow.append(metrics, right);
    body.appendChild(metaRow);

    const errBox = document.createElement("div");
    errBox.className = "job-error hidden";
    body.appendChild(errBox);

    grid.appendChild(body);
    card.appendChild(grid);

    card.addEventListener("animationend", (e) => {
      if (e.animationName === "row-enter") card.classList.remove("row-enter");
      if (e.animationName === "celebrate-pulse") card.classList.remove("row-celebrate");
    });

    card.addEventListener("click", (e) => {
      if (e.target.closest("button, a, input")) return;
      toggleRowSelection(job.id, e.ctrlKey || e.metaKey, e.shiftKey);
    });

    card.addEventListener("dblclick", (e) => {
      if (e.target.closest("button, a, input")) return;
      const latest = state.jobs.find((j) => j.id === job.id);
      if (latest && latest.status === "finished") {
        if (H.isPlayableMedia(latest) && window.VDMPlayer) {
          window.VDMPlayer.openById(job.id);
        } else {
          openInExplorer(job.id);
        }
      }
    });

    return {
      id: job.id,
      card,
      cb,
      media,
      thumb,
      catIconWrap,
      titleEl,
      domainChip,
      subEl,
      badge,
      badgeIconWrap,
      badgeText,
      fill,
      mPct,
      mSpeed,
      mEta,
      mSize,
      mConnWrap,
      mPips,
      mConn,
      sparkWrap,
      spark,
      actions,
      errBox,
      lastCategory: null,
      lastStatus: null,
      lastActionStatus: null,
      lastPlayable: null,
      lastThumb: null,
      lastConnCount: -1,
    };
  }

  function updateJobRow(row, job) {
    const category = H.classifyJob(job);
    const playable = H.isPlayableMedia(job);
    const thumbUrl = job.kind !== "file" ? H.getRememberedThumbnail(job.id, job.url) : null;

    if (row.lastCategory !== category) {
      row.media.className = `job-media cat-${category}${row.media.classList.contains("has-thumb") ? " has-thumb" : ""}`;
      const iconId = (H.CATEGORY_META[category] && H.CATEGORY_META[category].icon) || "ic-file";
      row.catIconWrap.replaceChildren(H.createIcon(iconId));
      row.lastCategory = category;
    }

    if (thumbUrl && row.lastThumb !== thumbUrl) {
      row.thumb.src = thumbUrl;
      row.thumb.classList.remove("hidden");
      row.catIconWrap.classList.add("hidden");
      row.media.classList.add("has-thumb");
      row.lastThumb = thumbUrl;
    } else if (!thumbUrl && row.lastThumb) {
      row.thumb.removeAttribute("src");
      row.thumb.classList.add("hidden");
      row.catIconWrap.classList.remove("hidden");
      row.media.classList.remove("has-thumb");
      row.lastThumb = null;
    }

    const prefix =
      job.playlist_index && job.playlist_count
        ? `[${job.playlist_index}/${job.playlist_count}] `
        : "";
    const fullTitle = `${prefix}${job.title || job.url}`;
    if (row.titleEl.textContent !== fullTitle) {
      row.titleEl.textContent = fullTitle;
      row.titleEl.title = fullTitle;
      row.cb.setAttribute("aria-label", `Seç: ${fullTitle}`);
    }

    const domain = H.extractDomain(job.url);
    if (domain) {
      if (row.domainChip.textContent !== domain) row.domainChip.textContent = domain;
      row.domainChip.classList.remove("hidden");
    } else {
      row.domainChip.classList.add("hidden");
    }

    let subText;
    if (job.kind === "file") {
      const catLabel = (H.CATEGORY_META[category] && H.CATEGORY_META[category].label) || "Dosya";
      subText = category === "other" ? "Dosya" : `Dosya • ${catLabel}`;
    } else {
      const fmtText =
        job.mode === "audio"
          ? `Ses • ${(job.audio_format || "mp3").toUpperCase()}`
          : `${formatHeightLabel(job.height)} • ${(job.container || "mp4").toUpperCase()}`;
      subText = job.playlist ? `${fmtText} • Oynatma Listesi` : fmtText;
    }
    if (row.subEl.textContent !== subText) {
      row.subEl.textContent = subText;
    }

    row.card.classList.toggle("is-playable", playable);

    if (row.lastStatus !== job.status || row.lastPlayable !== playable) {
      row.card.classList.remove(
        "status-row-queued",
        "status-row-downloading",
        "status-row-processing",
        "status-row-paused",
        "status-row-scheduled",
        "status-row-finished",
        "status-row-error",
        "status-row-cancelled"
      );
      row.card.classList.add(`status-row-${job.status}`);
      row.card.title =
        job.status === "finished"
          ? playable
            ? "Oynatmak için çift tıklayın"
            : "Klasörde açmak için çift tıklayın"
          : "";
      row.badge.className = `status-badge status-${job.status}`;
      row.badgeIconWrap.replaceChildren(H.createIcon(STATUS_ICONS[job.status] || "ic-file"));
      row.badgeText.textContent = STATUS_LABELS[job.status] || job.status;
      row.lastStatus = job.status;
    }

    const pct = Math.max(0, Math.min(100, Number(job.percent) || 0));
    const isIndeterminate = job.status === "downloading" && pct === 0 && job.total_bytes == null;
    let fillClass = "progress-fill";
    if (job.status === "downloading" || job.status === "processing") {
      fillClass += " active";
      if (isIndeterminate) fillClass += " indeterminate";
    } else if (job.status === "finished") {
      fillClass += " finished";
    } else if (job.status === "paused") {
      fillClass += " paused";
    } else if (job.status === "scheduled") {
      fillClass += " scheduled";
    } else if (job.status === "error") {
      fillClass += " error";
    } else if (job.status === "cancelled") {
      fillClass += " cancelled";
    }
    if (row.fill.className !== fillClass) {
      row.fill.className = fillClass;
    }
    const targetWidth = isIndeterminate ? "100%" : `${job.status === "finished" ? 100 : pct}%`;
    if (row.fill.style.width !== targetWidth) {
      row.fill.style.width = targetWidth;
    }

    const pctText = isIndeterminate
      ? "İndiriliyor..."
      : `${(job.status === "finished" ? 100 : pct).toFixed(1)}%`;
    if (row.mPct.textContent !== pctText) row.mPct.textContent = pctText;

    if (job.status === "downloading" && job.speed) {
      row.mSpeed.textContent = H.formatSpeed(job.speed);
      row.mSpeed.classList.remove("hidden");
    } else {
      row.mSpeed.classList.add("hidden");
    }

    if (job.status === "downloading" && typeof job.eta === "number") {
      row.mEta.textContent = `Kalan: ${H.formatDuration(job.eta)}`;
      row.mEta.classList.remove("hidden");
    } else {
      row.mEta.classList.add("hidden");
    }

    if (job.total_bytes || job.downloaded_bytes) {
      row.mSize.textContent =
        job.total_bytes && job.status !== "finished"
          ? H.formatSizePair(job.downloaded_bytes || 0, job.total_bytes)
          : H.formatBytes(job.total_bytes || job.downloaded_bytes);
      row.mSize.classList.remove("hidden");
    } else {
      row.mSize.classList.add("hidden");
    }

    if (job.kind === "file" && job.status === "downloading" && job.connections > 0) {
      const connCount = Math.min(16, Math.max(1, Number(job.connections) || 0));
      if (row.lastConnCount !== connCount) {
        row.mPips.replaceChildren();
        for (let i = 0; i < connCount; i++) {
          const pip = document.createElement("span");
          pip.className = "seg-pip";
          row.mPips.appendChild(pip);
        }
        row.lastConnCount = connCount;
      }
      row.mConn.textContent = `${job.connections} parça`;
      row.mConnWrap.classList.remove("hidden");
    } else {
      row.mConnWrap.classList.add("hidden");
    }

    const samples = state.jobSpeedHistory.get(job.id);
    const showSpark = job.status === "downloading" && samples && samples.length > 0;
    row.sparkWrap.classList.toggle("idle", !showSpark);
    if (showSpark) {
      H.updateSparkline(row.spark, samples, SPARK_SAMPLES);
    }

    if (job.status === "error" && job.error) {
      row.errBox.textContent = job.error;
      row.errBox.classList.remove("hidden");
    } else {
      row.errBox.classList.add("hidden");
    }

    if (row.lastActionStatus !== job.status || row.lastPlayable !== playable) {
      rebuildJobActions(row, job, playable);
    }

    const isSelected = state.selectedJobIds.has(job.id);
    row.card.classList.toggle("selected", isSelected);
    row.cb.checked = isSelected;
  }

  function updateBulkBar() {
    const selectedJobs = state.jobs.filter((j) => state.selectedJobIds.has(j.id));
    const count = selectedJobs.length;
    els.jobsList.classList.toggle("has-selection", count > 0);
    els.bulkBar.classList.toggle("hidden", count === 0);
    if (count === 0) return;

    els.bulkCount.textContent = `${count} seçili`;
    els.bulkPauseBtn.disabled = !selectedJobs.some(
      (j) => j.status === "downloading" || j.status === "queued"
    );
    els.bulkResumeBtn.disabled = !selectedJobs.some(
      (j) => j.status === "paused" || j.status === "scheduled"
    );
    els.bulkCancelBtn.disabled = !selectedJobs.some(
      (j) =>
        j.status === "downloading" ||
        j.status === "queued" ||
        j.status === "processing" ||
        j.status === "paused" ||
        j.status === "scheduled"
    );
    els.bulkRemoveBtn.disabled = !selectedJobs.some(
      (j) => j.status === "finished" || j.status === "error" || j.status === "cancelled"
    );
  }

  function syncSelectionVisuals() {
    for (const [id, row] of jobRows.entries()) {
      const sel = state.selectedJobIds.has(id);
      row.card.classList.toggle("selected", sel);
      row.cb.checked = sel;
    }
    updateBulkBar();
  }

  function toggleRowSelection(jobId, multi, range) {
    if (range && state.lastSelectedId && state.visibleJobIds.includes(state.lastSelectedId)) {
      const start = state.visibleJobIds.indexOf(state.lastSelectedId);
      const end = state.visibleJobIds.indexOf(jobId);
      if (start >= 0 && end >= 0) {
        const [lo, hi] = start < end ? [start, end] : [end, start];
        if (!multi) state.selectedJobIds.clear();
        for (let i = lo; i <= hi; i++) {
          state.selectedJobIds.add(state.visibleJobIds[i]);
        }
      }
    } else if (multi) {
      if (state.selectedJobIds.has(jobId)) {
        state.selectedJobIds.delete(jobId);
      } else {
        state.selectedJobIds.add(jobId);
      }
      state.lastSelectedId = jobId;
    } else {
      const alreadyOnly = state.selectedJobIds.size === 1 && state.selectedJobIds.has(jobId);
      state.selectedJobIds.clear();
      if (!alreadyOnly) {
        state.selectedJobIds.add(jobId);
        state.lastSelectedId = jobId;
      } else {
        state.lastSelectedId = null;
      }
    }
    syncSelectionVisuals();
  }

  function clearSelection() {
    state.selectedJobIds.clear();
    state.lastSelectedId = null;
    syncSelectionVisuals();
  }

  function renderJobs(newlyFinishedIds = null) {
    const visible = getFilteredSortedJobs();
    state.visibleJobIds = visible.map((j) => j.id);
    const visibleSet = new Set(state.visibleJobIds);
    const allJobIdSet = new Set(state.jobs.map((j) => j.id));

    for (const selId of Array.from(state.selectedJobIds)) {
      if (!allJobIdSet.has(selId)) state.selectedJobIds.delete(selId);
    }
    for (const histId of Array.from(state.jobSpeedHistory.keys())) {
      if (!allJobIdSet.has(histId)) state.jobSpeedHistory.delete(histId);
    }

    for (const [id, row] of Array.from(jobRows.entries())) {
      if (!visibleSet.has(id)) {
        jobRows.delete(id);
        if (!allJobIdSet.has(id)) {
          row.card.classList.add("row-leave");
          setTimeout(() => row.card.remove(), 190);
        } else {
          row.card.remove();
        }
      }
    }

    const existingEmpty = els.jobsList.querySelector(".empty-state");
    if (visible.length === 0) {
      const emptyKind = state.jobs.length === 0 ? "downloads" : "search";
      if (!existingEmpty || existingEmpty.dataset.emptyKind !== emptyKind) {
        if (existingEmpty) existingEmpty.remove();
        els.jobsList.appendChild(createEmptyState(emptyKind));
      }
      updateBulkBar();
      return;
    }

    if (existingEmpty) existingEmpty.remove();

    let cursor = els.jobsList.firstElementChild;
    let burstTarget = null;

    for (const job of visible) {
      while (cursor && cursor.classList.contains("row-leave")) {
        cursor = cursor.nextElementSibling;
      }

      let row = jobRows.get(job.id);
      if (!row) {
        row = createJobRow(job);
        jobRows.set(job.id, row);
      }
      updateJobRow(row, job);

      if (newlyFinishedIds && newlyFinishedIds.has(job.id)) {
        row.card.classList.remove("row-celebrate");
        void row.card.offsetWidth;
        row.card.classList.add("row-celebrate");
        row.badgeIconWrap.replaceChildren(createCheckDrawSvg());
        row.badge.classList.remove("check-draw");
        void row.badge.offsetWidth;
        row.badge.classList.add("check-draw");
        if (!burstTarget) burstTarget = row.card;
      }

      if (row.card !== cursor) {
        els.jobsList.insertBefore(row.card, cursor);
      } else {
        cursor = cursor.nextElementSibling;
      }
    }

    if (newlyFinishedIds && newlyFinishedIds.size > 0 && window.VDMUI) {
      window.VDMUI.triggerCompletionBurst(burstTarget);
      if (window.VDMUI.pulseDeckComplete) window.VDMUI.pulseDeckComplete();
    }

    updateBulkBar();
  }

  async function pollJobs() {
    if (state.polling) return;
    state.polling = true;
    try {
      const jobs = await apiRequest("/api/jobs");
      const newlyFinishedIds = new Set();
      let lastFinishedTitle = "";

      for (const job of jobs) {
        if (job.status === "downloading") {
          let hist = state.jobSpeedHistory.get(job.id);
          if (!hist) {
            hist = [];
            state.jobSpeedHistory.set(job.id, hist);
          }
          const sp = typeof job.speed === "number" && isFinite(job.speed) && job.speed > 0 ? job.speed : 0;
          hist.push(sp);
          if (hist.length > SPARK_SAMPLES) hist.shift();
        }

        const prev = state.prevStatuses.get(job.id);
        if (prev && prev !== "finished" && job.status === "finished") {
          newlyFinishedIds.add(job.id);
          lastFinishedTitle = job.title || job.url;
          if ("Notification" in window && Notification.permission === "granted") {
            try {
              new Notification("İndirme Tamamlandı", { body: lastFinishedTitle });
            } catch (_) {}
          }
        }
        state.prevStatuses.set(job.id, job.status);
      }

      state.jobs = jobs;
      updateStats(jobs);
      renderJobs(newlyFinishedIds.size > 0 ? newlyFinishedIds : null);
      syncMediaLibrary();

      if (newlyFinishedIds.size > 0) {
        H.playCompletionChime();
        const msg =
          newlyFinishedIds.size === 1
            ? `Tamamlandı: ${lastFinishedTitle}`
            : `${newlyFinishedIds.size} indirme tamamlandı.`;
        showToast(msg, "success");
        announce(msg);
        loadHistory();
        pollDisk();
      }
    } catch (_) {
      // ignore transient poll errors
    } finally {
      state.polling = false;
    }
  }

  async function pauseJob(id) {
    try {
      await apiRequest(`/api/jobs/${encodeURIComponent(id)}/pause`, { method: "POST" });
      pollJobs();
    } catch (err) {
      showToast(err.message || "Duraklatılamadı.", "error");
    }
  }

  async function resumeJob(id) {
    try {
      await apiRequest(`/api/jobs/${encodeURIComponent(id)}/resume`, { method: "POST" });
      pollJobs();
    } catch (err) {
      showToast(err.message || "Devam ettirilemedi.", "error");
    }
  }

  async function pauseAllJobs() {
    try {
      await apiRequest("/api/jobs/pause-all", { method: "POST" });
      showToast("Tüm aktif indirmeler duraklatıldı.", "info");
      pollJobs();
    } catch (err) {
      showToast(err.message || "Duraklatılamadı.", "error");
    }
  }

  async function resumeAllJobs() {
    try {
      await apiRequest("/api/jobs/resume-all", { method: "POST" });
      showToast("Duraklatılan indirmeler devam ettirildi.", "success");
      pollJobs();
    } catch (err) {
      showToast(err.message || "Devam ettirilemedi.", "error");
    }
  }

  async function startScheduledJobs() {
    try {
      await apiRequest("/api/jobs/start-scheduled", { method: "POST" });
      showToast("Zamanlanan indirmeler başlatıldı.", "info");
      pollJobs();
    } catch (err) {
      showToast(err.message || "Zamanlananlar başlatılamadı.", "error");
    }
  }

  async function cancelJob(id) {
    try {
      await apiRequest(`/api/jobs/${encodeURIComponent(id)}/cancel`, { method: "POST" });
      showToast("İndirme iptal ediliyor.", "warning");
      pollJobs();
    } catch (err) {
      showToast(err.message || "İptal edilemedi.", "error");
    }
  }

  async function retryJob(id) {
    try {
      await apiRequest(`/api/jobs/${encodeURIComponent(id)}/retry`, { method: "POST" });
      showToast("İndirme yeniden kuyruğa eklendi.", "success");
      pollJobs();
    } catch (err) {
      showToast(err.message || "Yeniden denenemedi.", "error");
    }
  }

  async function deleteJob(id) {
    try {
      await apiRequest(`/api/jobs/${encodeURIComponent(id)}`, { method: "DELETE" });
      state.selectedJobIds.delete(id);
      pollJobs();
    } catch (err) {
      showToast(err.message || "Kaldırılamadı.", "error");
    }
  }

  async function clearJobs() {
    try {
      await apiRequest("/api/jobs/clear", { method: "POST" });
      pollJobs();
    } catch (err) {
      showToast(err.message || "Temizlenemedi.", "error");
    }
  }

  async function openInExplorer(id) {
    try {
      await apiRequest("/api/open", { method: "POST", body: { id } });
    } catch (err) {
      showToast(err.message || "Dosya açılamadı.", "error");
    }
  }

  async function runBulkAction(action) {
    const selected = state.jobs.filter((j) => state.selectedJobIds.has(j.id));
    if (!selected.length) return;

    let targets = [];
    if (action === "pause") {
      targets = selected.filter((j) => j.status === "downloading" || j.status === "queued");
    } else if (action === "resume") {
      targets = selected.filter((j) => j.status === "paused" || j.status === "scheduled");
    } else if (action === "cancel") {
      targets = selected.filter(
        (j) =>
          j.status === "downloading" ||
          j.status === "queued" ||
          j.status === "processing" ||
          j.status === "paused" ||
          j.status === "scheduled"
      );
    } else if (action === "remove") {
      targets = selected.filter(
        (j) => j.status === "finished" || j.status === "error" || j.status === "cancelled"
      );
    }

    if (!targets.length) return;

    const reqs = targets.map((j) => {
      const enc = encodeURIComponent(j.id);
      if (action === "remove") {
        return apiRequest(`/api/jobs/${enc}`, { method: "DELETE" }).catch(() => null);
      }
      return apiRequest(`/api/jobs/${enc}/${action}`, { method: "POST" }).catch(() => null);
    });

    await Promise.all(reqs);
    if (action === "remove") {
      for (const t of targets) state.selectedJobIds.delete(t.id);
    }
    const labels = {
      pause: "duraklatıldı",
      resume: "devam ettirildi",
      cancel: "iptal edildi",
      remove: "kaldırıldı",
    };
    showToast(`${targets.length} indirme ${labels[action]}.`, "info");
    pollJobs();
  }

  async function loadHistory() {
    try {
      const items = await apiRequest("/api/history");
      state.historyItems = Array.isArray(items) ? items : [];
      els.tabHistoryCount.textContent = String(state.historyItems.length);
      els.tabHistoryCount.classList.toggle("hidden", state.historyItems.length === 0);
      updateTodayStats();
      syncMediaLibrary();
      renderHistory();
    } catch (err) {
      if (state.activeTab === "history") {
        showToast(err.message || "Geçmiş yüklenemedi.", "error");
      }
    }
  }

  function renderHistory() {
    els.historyList.replaceChildren();
    const q = state.searchHistory.trim().toLowerCase();
    const items = state.historyItems.filter((item) => {
      if (!q) return true;
      const hay = `${item.title || ""} ${item.url || ""} ${item.path || ""}`.toLowerCase();
      return hay.includes(q);
    });

    if (!items.length) {
      els.historyList.appendChild(
        createEmptyState(state.historyItems.length === 0 ? "history" : "history-search")
      );
      return;
    }

    const frag = document.createDocumentFragment();
    for (const item of items) {
      const playable = H.isPlayableMedia(item);
      const card = document.createElement("div");
      card.className = `history-card${playable ? " is-playable" : ""}`;
      card.setAttribute("role", "listitem");
      if (playable) card.title = "Oynatmak için çift tıklayın";

      const inner = document.createElement("div");
      inner.className = "history-row-inner";

      const category = H.classifyJob(item);
      const media = document.createElement("div");
      media.className = `job-media cat-${category}`;

      const thumbUrl = item.kind !== "file" ? H.getRememberedThumbnail(item.id, item.url) : null;
      const iconWrap = document.createElement("span");
      iconWrap.className = "job-cat-icon";
      const iconId = (H.CATEGORY_META[category] && H.CATEGORY_META[category].icon) || "ic-file";
      iconWrap.appendChild(H.createIcon(iconId));

      if (thumbUrl) {
        const img = document.createElement("img");
        img.className = "job-thumb";
        img.src = thumbUrl;
        img.alt = "";
        img.loading = "lazy";
        img.decoding = "async";
        img.addEventListener("error", () => {
          img.remove();
          media.classList.remove("has-thumb");
          iconWrap.classList.remove("hidden");
        });
        media.classList.add("has-thumb");
        iconWrap.classList.add("hidden");
        media.appendChild(img);
      }

      media.appendChild(iconWrap);
      if (playable) {
        const ph = document.createElement("span");
        ph.className = "job-media-play-hint";
        ph.setAttribute("aria-hidden", "true");
        ph.appendChild(H.createIcon("ic-play"));
        media.appendChild(ph);
      }
      inner.appendChild(media);

      const titleWrap = document.createElement("div");
      titleWrap.className = "job-title-wrap";

      const title = document.createElement("div");
      title.className = "job-title";
      title.textContent = item.title || item.url;
      title.title = item.title || item.url;
      titleWrap.appendChild(title);

      const subRow = document.createElement("div");
      subRow.className = "job-sub-row";

      const dom = H.extractDomain(item.url);
      if (dom) {
        const dChip = document.createElement("span");
        dChip.className = "job-domain-chip";
        dChip.textContent = dom;
        subRow.appendChild(dChip);
      }

      const sub = document.createElement("div");
      sub.className = "job-sub";
      const typeLabel =
        item.kind === "file" || item.mode === "file"
          ? "Dosya"
          : item.mode === "audio"
          ? "Ses"
          : formatHeightLabel(item.height);
      const parts = [
        typeLabel,
        item.size ? H.formatBytes(item.size) : null,
        H.formatDate(item.date),
      ].filter(Boolean);
      sub.textContent = parts.join(" • ");
      subRow.appendChild(sub);
      titleWrap.appendChild(subRow);

      inner.appendChild(titleWrap);

      const actions = document.createElement("div");
      actions.className = "history-actions";

      if (playable) {
        actions.appendChild(
          makeActionBtn("ic-play", "Oynat", "btn btn-primary btn-sm", () => {
            if (window.VDMPlayer) window.VDMPlayer.openById(item.id);
          })
        );
      }

      if (item.id && item.path) {
        actions.appendChild(
          makeActionBtn("ic-folder", "Klasörde Göster", "btn btn-secondary btn-sm", () =>
            openInExplorer(item.id)
          )
        );
      }

      if (H.isSafeHttpUrl(item.url)) {
        actions.appendChild(
          makeActionBtn("ic-refresh", "Tekrar Analiz Et", "btn-icon", () => {
            els.urlInput.value = item.url;
            window.scrollTo({ top: 0, behavior: "smooth" });
            handleAnalyze();
          }, true)
        );
      }

      inner.appendChild(actions);
      card.appendChild(inner);

      if (playable) {
        card.addEventListener("dblclick", (e) => {
          if (e.target.closest("button, a, input")) return;
          if (window.VDMPlayer) window.VDMPlayer.openById(item.id);
        });
      }

      frag.appendChild(card);
    }
    els.historyList.appendChild(frag);
  }

  async function clearHistory() {
    try {
      await apiRequest("/api/history", { method: "DELETE" });
      showToast("Geçmiş temizlendi.", "info");
      loadHistory();
    } catch (err) {
      showToast(err.message || "Geçmiş temizlenemedi.", "error");
    }
  }

  async function loadSettings() {
    els.settingSoundEffects.checked = H.getSoundEnabled();
    try {
      const cfg = await apiRequest("/api/settings");
      els.settingDir.value = cfg.download_dir || "";
      els.settingConcurrent.value = String(cfg.max_concurrent || 2);
      els.settingSpeedLimit.value = String(cfg.speed_limit_kbps || 0);
      const aria2Available = cfg.aria2_available !== false;
      els.settingAria2.checked = cfg.use_aria2 !== false;
      els.settingAria2.disabled = !aria2Available;
      els.settingAria2Hint.classList.toggle("hidden", aria2Available);
      els.settingScheduleEnabled.checked = Boolean(cfg.schedule_enabled);
      els.settingScheduleTime.value = cfg.schedule_time || "02:00";
      els.settingShutdownWhenDone.checked = Boolean(cfg.shutdown_when_done);
      els.settingMinimizeToTray.checked = cfg.minimize_to_tray !== false;
      els.settingClipboardWatch.checked = cfg.clipboard_watch !== false;
      els.settingStartWithWindows.checked = Boolean(cfg.start_with_windows);
      els.settingExtensionDir.value = cfg.extension_dir || "";
      updateShutdownBanner(Boolean(cfg.shutdown_pending));
    } catch (err) {
      showToast(err.message || "Ayarlar yüklenemedi.", "error");
    }
  }

  async function pollShutdownStatus() {
    try {
      const cfg = await apiRequest("/api/settings");
      updateShutdownBanner(Boolean(cfg.shutdown_pending));
    } catch (_) {}
  }

  async function abortShutdown() {
    try {
      await apiRequest("/api/abort-shutdown", { method: "POST" });
      updateShutdownBanner(false);
      showToast("Bilgisayar kapatma iptal edildi.", "success");
    } catch (err) {
      showToast(err.message || "Kapatma iptal edilemedi.", "error");
    }
  }

  async function saveSettings() {
    const download_dir = els.settingDir.value.trim();
    const max_concurrent = parseInt(els.settingConcurrent.value, 10);
    const speed_limit_kbps = parseInt(els.settingSpeedLimit.value || "0", 10);
    const use_aria2 = Boolean(els.settingAria2.checked);
    const schedule_enabled = Boolean(els.settingScheduleEnabled.checked);
    const schedule_time = (els.settingScheduleTime.value || "02:00").trim();
    const shutdown_when_done = Boolean(els.settingShutdownWhenDone.checked);
    const minimize_to_tray = Boolean(els.settingMinimizeToTray.checked);
    const clipboard_watch = Boolean(els.settingClipboardWatch.checked);
    const start_with_windows = Boolean(els.settingStartWithWindows.checked);

    H.setSoundEnabled(Boolean(els.settingSoundEffects.checked));

    if (!download_dir) {
      showToast("İndirme klasörü boş olamaz.", "error");
      return;
    }
    if (!Number.isInteger(max_concurrent) || max_concurrent < 1 || max_concurrent > 5) {
      showToast("Eşzamanlı indirme sayısı 1 ile 5 arasında olmalıdır.", "error");
      return;
    }
    if (!Number.isInteger(speed_limit_kbps) || speed_limit_kbps < 0 || speed_limit_kbps > 1000000) {
      showToast("Hız sınırı 0 ile 1000000 KB/s arasında olmalıdır.", "error");
      return;
    }
    if (!/^([01]\d|2[0-3]):[0-5]\d$/.test(schedule_time)) {
      showToast("Geçerli bir zamanlayıcı saati girin (SS:DD).", "error");
      return;
    }

    try {
      await apiRequest("/api/settings", {
        method: "POST",
        body: {
          download_dir,
          max_concurrent,
          use_aria2,
          speed_limit_kbps,
          schedule_enabled,
          schedule_time,
          shutdown_when_done,
          minimize_to_tray,
          clipboard_watch,
          start_with_windows,
        },
      });
      showToast("Ayarlar kaydedildi.", "success");
      pollDisk();
    } catch (err) {
      showToast(err.message || "Ayarlar kaydedilemedi.", "error");
    }
  }

  function resolveBrowserUrl(raw) {
    const text = (raw || "").trim();
    if (!text) return "";
    if (/^https?:\/\//i.test(text)) return text;
    if (
      !/\s/.test(text) &&
      /^([a-z0-9-]+(\.[a-z0-9-]+)+|localhost)(:\d+)?([/?#].*)?$/i.test(text)
    ) {
      return `https://${text}`;
    }
    return `https://duckduckgo.com/?q=${encodeURIComponent(text)}`;
  }

  async function openInAppBrowser(rawInput) {
    const url = resolveBrowserUrl(rawInput);
    if (!url) {
      showToast("Lütfen bir adres veya arama kelimesi girin.", "error");
      return;
    }
    try {
      await apiRequest("/api/browser/open", {
        method: "POST",
        body: { url },
      });
    } catch (err) {
      showToast(err.message || "Tarayıcı açılamadı.", "error");
    }
  }

  function showOfferToast(offer) {
    if (!offer || typeof offer.url !== "string" || !offer.url) return;
    while (els.offerContainer.children.length >= 5) {
      els.offerContainer.firstElementChild.remove();
    }

    const card = document.createElement("div");
    card.className = "offer-toast";
    card.setAttribute("role", "dialog");
    card.setAttribute("aria-label", "Panoda bağlantı bulundu");

    const title = document.createElement("div");
    title.className = "offer-title";
    title.appendChild(H.createIcon("ic-link"));
    const titleSpan = document.createElement("span");
    titleSpan.textContent = "Panoda indirilebilir bağlantı bulundu";
    title.appendChild(titleSpan);

    const urlEl = document.createElement("div");
    urlEl.className = "offer-url";
    urlEl.textContent = offer.url;
    urlEl.title = offer.url;

    const actions = document.createElement("div");
    actions.className = "offer-actions";

    const dismissBtn = makeActionBtn("ic-x", "Yoksay", "btn btn-ghost btn-sm", () => card.remove());
    const dlBtn = makeActionBtn("ic-download", "İndir", "btn btn-primary btn-sm", () => {
      card.remove();
      els.urlInput.value = offer.url;
      window.scrollTo({ top: 0, behavior: "smooth" });
      handleAnalyze();
    });

    actions.append(dismissBtn, dlBtn);
    card.append(title, urlEl, actions);
    els.offerContainer.appendChild(card);
  }

  async function pollOffers() {
    if (state.pollingOffers) return;
    state.pollingOffers = true;
    try {
      const offers = await apiRequest("/api/offers");
      if (Array.isArray(offers)) {
        for (const offer of offers) showOfferToast(offer);
      }
    } catch (_) {
    } finally {
      state.pollingOffers = false;
    }
  }

  async function openDownloadFolder() {
    try {
      await apiRequest("/api/open-folder", { method: "POST" });
    } catch (err) {
      showToast(err.message || "Klasör açılamadı.", "error");
    }
  }

  async function openExtensionFolder() {
    try {
      await apiRequest("/api/open-extension-folder", { method: "POST" });
    } catch (err) {
      showToast(err.message || "Eklenti klasörü açılamadı.", "error");
    }
  }

  async function handleQuitApp() {
    if (!confirm("VDM kapatılsın mı? Devam eden indirmeler durur.")) return;
    await fetch("/api/shutdown", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
    }).catch(() => {});

    const screen = document.createElement("div");
    screen.className = "shutdown-screen";
    const msg = document.createElement("p");
    msg.textContent = "VDM kapatıldı. Bu pencereyi kapatabilirsiniz.";
    screen.appendChild(msg);
    document.body.replaceChildren(screen);
  }

  function applyTabSwitch(tab) {
    state.activeTab = tab;
    for (const btn of els.tabBtns) {
      const active = btn.dataset.tab === tab;
      btn.classList.toggle("active", active);
      btn.setAttribute("aria-selected", active ? "true" : "false");
    }
    const panels = {
      downloads: els.panelDownloads,
      library: els.panelLibrary,
      browser: els.panelBrowser,
      history: els.panelHistory,
      settings: els.panelSettings,
    };
    for (const [key, panel] of Object.entries(panels)) {
      if (!panel) continue;
      const show = key === tab;
      panel.classList.toggle("hidden", !show);
      if (show) {
        panel.classList.remove("tab-enter");
        void panel.offsetWidth;
        panel.classList.add("tab-enter");
      }
    }
    if (window.VDMUI && window.VDMUI.updateNavPill) {
      requestAnimationFrame(() => window.VDMUI.updateNavPill());
    }
  }

  function switchTab(tab) {
    if (state.activeTab === tab) return;
    const doSwitch = () => applyTabSwitch(tab);
    if (window.VDMUI) window.VDMUI.runViewTransition(doSwitch);
    else doSwitch();
    if (window.VDMUI && window.VDMUI.setDeckTab) window.VDMUI.setDeckTab(tab);
    document.body.dataset.tab = tab;

    if (tab === "history" || tab === "library") loadHistory();
    if (tab === "settings") loadSettings();
  }

  function getDownloadsForPalette() {
    const seen = new Set();
    const out = [];

    for (const job of state.jobs) {
      const key = H.normalizePathKey(job.filename) || job.id;
      seen.add(key);
      const playable = H.isPlayableMedia(job);
      out.push({
        group: "İndirmeler",
        title: job.title || job.url,
        sub: playable
          ? `Oynat • ${H.getPlayableExt(job).toUpperCase()}`
          : STATUS_LABELS[job.status] || job.status,
        icon: playable ? "ic-play" : (H.CATEGORY_META[H.classifyJob(job)] || {}).icon || "ic-file",
        run: () => {
          if (playable && window.VDMPlayer) {
            window.VDMPlayer.openById(job.id);
          } else {
            switchTab("downloads");
            const row = jobRows.get(job.id);
            if (row && row.card) {
              row.card.scrollIntoView({ behavior: "smooth", block: "center" });
              row.card.focus();
            }
          }
        },
      });
    }

    for (const item of state.historyItems) {
      const key = H.normalizePathKey(item.path) || item.id;
      if (seen.has(key)) continue;
      seen.add(key);
      const playable = H.isPlayableMedia(item);
      out.push({
        group: "Geçmiş",
        title: item.title || item.url,
        sub: playable ? `Oynat • ${H.getPlayableExt(item).toUpperCase()}` : "Geçmiş kaydı",
        icon: playable ? "ic-play" : "ic-history",
        run: () => {
          if (playable && window.VDMPlayer) {
            window.VDMPlayer.openById(item.id);
          } else if (item.id && item.path) {
            openInExplorer(item.id);
          }
        },
      });
    }
    return out;
  }

  // External integration hooks called by desktop.py
  window.vdmExternalAnalyze = (url, referer) => {
    if (typeof url !== "string" || !url.trim()) return;
    const trimmed = url.trim();
    els.urlInput.value = trimmed;
    if (typeof referer === "string" && H.isSafeHttpUrl(referer.trim())) {
      state.pendingRefererUrl = trimmed;
      state.pendingReferer = referer.trim();
    } else {
      state.pendingRefererUrl = "";
      state.pendingReferer = null;
    }
    window.scrollTo({ top: 0, behavior: "smooth" });
    handleAnalyze();
  };

  window.vdmAnalyzeUrl = (url) => {
    window.vdmExternalAnalyze(url, null);
  };

  // Global Ctrl+V paste-to-analyze
  document.addEventListener("paste", (e) => {
    if (anyOverlayOpen() || isEditableTarget(document.activeElement)) return;
    const text = e.clipboardData ? e.clipboardData.getData("text") : "";
    const url = H.extractUrlFromText(text);
    if (!url) return;
    e.preventDefault();
    els.urlInput.value = url;
    window.scrollTo({ top: 0, behavior: "smooth" });
    handleAnalyze();
  });

  // Global Drag & Drop
  function hasDropText(dt) {
    if (!dt || !dt.types) return false;
    const types = Array.from(dt.types);
    return types.includes("text/uri-list") || types.includes("text/plain");
  }

  window.addEventListener("dragenter", (e) => {
    if (!hasDropText(e.dataTransfer)) return;
    e.preventDefault();
    state.dragDepth++;
    els.dropOverlay.classList.remove("hidden");
  });

  window.addEventListener("dragover", (e) => {
    if (!hasDropText(e.dataTransfer)) return;
    e.preventDefault();
    if (e.dataTransfer) e.dataTransfer.dropEffect = "copy";
  });

  window.addEventListener("dragleave", (e) => {
    if (state.dragDepth <= 0) return;
    e.preventDefault();
    state.dragDepth = Math.max(0, state.dragDepth - 1);
    if (state.dragDepth === 0) {
      els.dropOverlay.classList.add("hidden");
    }
  });

  window.addEventListener("drop", (e) => {
    state.dragDepth = 0;
    els.dropOverlay.classList.add("hidden");
    if (!hasDropText(e.dataTransfer)) return;
    e.preventDefault();
    const raw =
      e.dataTransfer.getData("text/uri-list") || e.dataTransfer.getData("text/plain") || "";
    const url = H.extractUrlFromText(raw);
    if (!url) {
      showToast("Bırakılan metinde geçerli bir http/https bağlantısı bulunamadı.", "error");
      return;
    }
    els.urlInput.value = url;
    window.scrollTo({ top: 0, behavior: "smooth" });
    handleAnalyze();
  });

  // Global Keyboard Shortcuts
  document.addEventListener("keydown", (e) => {
    if (anyOverlayOpen()) return;
    const mod = e.ctrlKey || e.metaKey;
    const key = e.key.toLowerCase();

    if (mod && key === "l") {
      e.preventDefault();
      els.urlInput.focus();
      els.urlInput.select();
      window.scrollTo({ top: 0, behavior: "smooth" });
      return;
    }

    if (mod && key === "f") {
      e.preventDefault();
      if (state.activeTab === "history") {
        els.historySearch.focus();
        els.historySearch.select();
      } else if (state.activeTab === "library") {
        const libSearch = document.getElementById("library-search");
        if (libSearch) {
          libSearch.focus();
          libSearch.select();
        }
      } else {
        switchTab("downloads");
        els.downloadsSearch.focus();
        els.downloadsSearch.select();
      }
      return;
    }

    if (e.key === "Escape") {
      if (!els.previewCard.classList.contains("hidden")) {
        els.previewCard.classList.add("hidden");
      } else if (state.selectedJobIds.size > 0) {
        clearSelection();
      }
      return;
    }

    if (isEditableTarget(document.activeElement)) return;

    const focusedCard =
      document.activeElement && document.activeElement.closest
        ? document.activeElement.closest(".job-card[data-job-id]")
        : null;

    if (e.key === "Enter" && focusedCard && document.activeElement === focusedCard) {
      const focusedJob = state.jobs.find((j) => j.id === focusedCard.dataset.jobId);
      if (focusedJob && focusedJob.status === "finished") {
        e.preventDefault();
        if (H.isPlayableMedia(focusedJob) && window.VDMPlayer) {
          window.VDMPlayer.openById(focusedJob.id);
        } else {
          openInExplorer(focusedJob.id);
        }
      }
      return;
    }

    if (e.key === " " && state.activeTab === "downloads") {
      if (document.activeElement && document.activeElement.tagName === "BUTTON") return;
      if (state.selectedJobIds.size > 0) {
        e.preventDefault();
        const selected = state.jobs.filter((j) => state.selectedJobIds.has(j.id));
        const canPause = selected.some((j) => j.status === "downloading" || j.status === "queued");
        if (canPause) {
          runBulkAction("pause");
        } else if (selected.some((j) => j.status === "paused" || j.status === "scheduled")) {
          runBulkAction("resume");
        }
        return;
      }
      if (focusedCard) {
        const focusedJob = state.jobs.find((j) => j.id === focusedCard.dataset.jobId);
        if (focusedJob) {
          e.preventDefault();
          if (focusedJob.status === "downloading" || focusedJob.status === "queued") {
            pauseJob(focusedJob.id);
          } else if (focusedJob.status === "paused" || focusedJob.status === "scheduled") {
            resumeJob(focusedJob.id);
          }
        }
        return;
      }
    }

    if (e.key === "Delete" && state.activeTab === "downloads") {
      if (state.selectedJobIds.size > 0) {
        e.preventDefault();
        runBulkAction("remove");
      } else if (focusedCard) {
        const focusedJob = state.jobs.find((j) => j.id === focusedCard.dataset.jobId);
        if (
          focusedJob &&
          (focusedJob.status === "finished" ||
            focusedJob.status === "error" ||
            focusedJob.status === "cancelled")
        ) {
          e.preventDefault();
          deleteJob(focusedJob.id);
        }
      }
    }
  });

  // Event Bindings
  els.btnQuit.addEventListener("click", handleQuitApp);
  els.abortShutdownBtn.addEventListener("click", abortShutdown);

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
        showToast("Pano boş.", "warning");
      }
    } catch (_) {
      showToast("Panodan okuma başarısız. Ctrl+V ile yapıştırabilirsiniz.", "error");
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

  els.previewThumb.addEventListener("error", () => {
    els.previewThumb.classList.add("hidden");
    if (els.previewFileIcon.classList.contains("hidden")) {
      els.previewThumbPlaceholder.classList.remove("hidden");
    }
  });

  els.modeVideoBtn.addEventListener("click", () => setMode("video"));
  els.modeAudioBtn.addEventListener("click", () => setMode("audio"));
  els.containerSelect.addEventListener("change", () => {
    H.saveDownloadPrefs({ container: els.containerSelect.value });
  });
  els.audioFormatSelect.addEventListener("change", () => {
    H.saveDownloadPrefs({ audio_format: els.audioFormatSelect.value });
  });
  els.downloadBtn.addEventListener("click", handleDownload);

  for (const btn of els.tabBtns) {
    btn.addEventListener("click", () => switchTab(btn.dataset.tab));
  }

  function handleCategoryClick(e) {
    const btn = e.target.closest("[data-category]");
    if (!btn) return;
    setCategory(btn.dataset.category);
  }
  els.categoryList.addEventListener("click", handleCategoryClick);
  els.mobileCategories.addEventListener("click", handleCategoryClick);

  els.downloadsSearch.addEventListener("input", () => {
    state.searchDownloads = els.downloadsSearch.value;
    renderJobs();
  });

  els.downloadsSort.addEventListener("change", () => {
    state.sortBy = els.downloadsSort.value;
    renderJobs();
  });

  if (els.viewListBtn) els.viewListBtn.addEventListener("click", () => setViewMode("list"));
  if (els.viewGridBtn) els.viewGridBtn.addEventListener("click", () => setViewMode("grid"));

  els.historySearch.addEventListener("input", () => {
    state.searchHistory = els.historySearch.value;
    renderHistory();
  });

  els.bulkPauseBtn.addEventListener("click", () => runBulkAction("pause"));
  els.bulkResumeBtn.addEventListener("click", () => runBulkAction("resume"));
  els.bulkCancelBtn.addEventListener("click", () => runBulkAction("cancel"));
  els.bulkRemoveBtn.addEventListener("click", () => runBulkAction("remove"));
  els.bulkClearSelBtn.addEventListener("click", clearSelection);

  els.pauseAllBtn.addEventListener("click", pauseAllJobs);
  els.resumeAllBtn.addEventListener("click", resumeAllJobs);
  els.startScheduledBtn.addEventListener("click", startScheduledJobs);
  els.clearJobsBtn.addEventListener("click", clearJobs);
  els.clearHistoryBtn.addEventListener("click", clearHistory);
  els.saveSettingsBtn.addEventListener("click", saveSettings);
  els.openFolderBtn.addEventListener("click", openDownloadFolder);
  els.openExtensionFolderBtn.addEventListener("click", openExtensionFolder);

  els.settingSoundEffects.addEventListener("change", () => {
    const enabled = Boolean(els.settingSoundEffects.checked);
    H.setSoundEnabled(enabled);
    if (enabled) H.playCompletionChime(true);
  });
  els.testSoundBtn.addEventListener("click", () => H.playCompletionChime(true));

  els.browserGoBtn.addEventListener("click", () => {
    openInAppBrowser(els.browserUrlInput.value);
  });
  els.browserUrlInput.addEventListener("keydown", (e) => {
    if (e.key === "Enter") {
      e.preventDefault();
      openInAppBrowser(els.browserUrlInput.value);
    }
  });
  els.browserQuickLinks.addEventListener("click", (e) => {
    const chip = e.target.closest(".quick-link-chip");
    if (!chip || !chip.dataset.url) return;
    els.browserUrlInput.value = chip.dataset.url;
    openInAppBrowser(chip.dataset.url);
  });

  // Batch multi-URL download drawer
  if (els.batchToggleBtn && els.batchDrawer) {
    const toggleBatch = (force) => {
      const open = typeof force === "boolean" ? force : els.batchDrawer.classList.contains("hidden");
      els.batchDrawer.classList.toggle("hidden", !open);
      els.batchToggleBtn.setAttribute("aria-expanded", String(open));
      if (open && els.batchUrlsInput) els.batchUrlsInput.focus();
    };
    els.batchToggleBtn.addEventListener("click", () => toggleBatch());
    if (els.batchCloseBtn) els.batchCloseBtn.addEventListener("click", () => toggleBatch(false));
    if (els.batchSubmitBtn) {
      els.batchSubmitBtn.addEventListener("click", async () => {
        const raw = (els.batchUrlsInput ? els.batchUrlsInput.value : "").split(/\r?\n/).map((l) => l.trim()).filter(Boolean);
        if (raw.length === 0) {
          showToast("En az bir bağlantı yapıştırın.", "warning");
          return;
        }
        const mode = els.batchModeSelect ? els.batchModeSelect.value : "video";
        const hVal = els.batchHeightSelect ? els.batchHeightSelect.value : "";
        els.batchSubmitBtn.disabled = true;
        try {
          const res = await apiRequest("/api/download-batch", {
            method: "POST",
            body: {
              urls: raw,
              mode,
              height: mode === "video" && hVal ? parseInt(hVal, 10) : null,
              container: "mp4",
              audio_format: "mp3",
              audio_bitrate: "320",
              download_subtitles: Boolean(els.batchSubsCheck && els.batchSubsCheck.checked),
              subtitle_langs: "tr,en",
              embed_metadata: true,
            },
          });
          showToast(`${res.count || raw.length} bağlantı kuyruğa eklendi.`, "success");
          if (els.batchUrlsInput) els.batchUrlsInput.value = "";
          toggleBatch(false);
          switchTab("downloads");
          pollJobs();
        } catch (err) {
          showToast(err.message || "Toplu indirme başlatılamadı.", "error");
        } finally {
          els.batchSubmitBtn.disabled = false;
        }
      });
    }
  }

  // Init Player & UI modules
  if (window.VDMPlayer) {
    window.VDMPlayer.init({
      apiRequest,
      showToast,
      openInExplorer,
    });
  }

  if (window.VDMUI) {
    window.VDMUI.init({
      switchTab,
      pauseAll: pauseAllJobs,
      resumeAll: resumeAllJobs,
      openFolder: openDownloadFolder,
      focusUrl: () => {
        els.urlInput.focus();
        els.urlInput.select();
        window.scrollTo({ top: 0, behavior: "smooth" });
      },
      playLatest: () => window.VDMPlayer && window.VDMPlayer.openLatest(),
      toggleViewMode: () => setViewMode(state.viewMode === "grid" ? "list" : "grid"),
      onSelectRecentUrl: (url) => {
        els.urlInput.value = url;
        handleAnalyze();
      },
      getDownloadsForPalette,
    });
  }

  // Boot
  setViewMode(state.viewMode, false);
  applySavedPrefsToControls();
  loadSettings();
  loadHistory();
  pollJobs();
  pollOffers();
  pollDisk();
  setInterval(pollJobs, 1000);
  setInterval(pollOffers, 1500);
  setInterval(pollShutdownStatus, 5000);
  setInterval(pollDisk, 30000);
})();
