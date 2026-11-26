(() => {
  "use strict";

  const H = window.VDMHelpers;
  const SVG_NS = "http://www.w3.org/2000/svg";
  const AUTO_HIDE_MS = 2600;
  const BOOKMARKS_KEY = "vdm_player_bookmarks_v1";
  const PLAYER_PREFS_KEY = "vdm_player_studio_prefs_v1";

  const EQ_FREQS = [60, 230, 910, 3600, 14000];
  const EQ_PRESETS = {
    flat: [0, 0, 0, 0, 0],
    cinema: [4, 2, -1, 3, 4],
    bass: [8, 5, 0, 1, 2],
    vocal: [-3, -1, 4, 5, 2],
    night: [-4, 1, 3, 2, -3],
    bright: [0, 0, 2, 5, 7],
  };

  const VIDEO_LOOKS = {
    natural: { bright: 100, contrast: 100, sat: 100, hue: 0, sepia: 0 },
    cinema: { bright: 96, contrast: 114, sat: 112, hue: -4, sepia: 8 },
    vivid: { bright: 104, contrast: 118, sat: 138, hue: 0, sepia: 0 },
    night: { bright: 90, contrast: 96, sat: 88, hue: -6, sepia: 28 },
    noir: { bright: 104, contrast: 132, sat: 0, hue: 0, sepia: 0 },
  };

  let apiRequestFn = null;
  let showToastFn = null;
  let openInExplorerFn = null;

  const savedPrefs = H.readStorage(PLAYER_PREFS_KEY, {}) || {};

  const state = {
    isOpen: false,
    isMini: false,
    playlist: [],
    localItems: [],
    currentIndex: -1,
    currentItem: null,
    currentMeta: null,
    libraryFilter: "all",
    librarySearch: "",
    librarySort: "date-desc",
    queueSearch: "",
    isScrubbing: false,
    controlsVisible: true,
    hideTimer: null,
    clickTimer: null,
    resumeTimer: null,
    lastSavedPosAt: 0,
    pendingResumeSec: 0,
    drawerOpen: false,
    drawerTab: "queue",
    hasError: false,
    prevFocus: null,
    lastVolume: typeof savedPrefs.volume === "number" ? savedPrefs.volume : 0.9,
    showRemaining: false,
    repeatMode: "off", // off | all | one
    shuffle: false,
    ambilightOn: savedPrefs.ambilight !== false,
    ambilightRaf: 0,
    ambilightLastDraw: 0,
    hudOpen: false,
    hudTimer: null,
    keysOpen: false,
    speedPopOpen: false,
    vizMode: savedPrefs.vizMode || "orbital",
    // Audio studio
    eqGains: [0, 0, 0, 0, 0],
    eqPreset: "flat",
    boostPct: 100,
    pan: 0,
    compressorOn: false,
    preservePitch: true,
    // Video lab
    vlab: { bright: 100, contrast: 100, sat: 100, hue: 0, sepia: 0, aspect: "contain", zoom: 1, rotate: 0, mirror: false, look: "natural" },
    // Subtitles
    subTracks: [],
    activeSubKey: "",
    subCues: [],
    subEnabled: true,
    subStyle: { size: 20, pos: 12, bg: 72, offset: 0 },
    // A-B Loop
    abA: null,
    abB: null,
    clipBusy: false,
    // Sleep timer
    sleepMode: "0", // "0" | "15" | "30" | "60" | "end"
    sleepEndAt: 0,
    sleepInterval: null,
    // Hover frame preview
    previewTimer: null,
    lastPreviewBucket: -1,
    // Mini player drag
    miniDrag: null,
  };

  // WebAudio chain (lazily wired on first user gesture)
  const audio = {
    ctx: null,
    source: null,
    filters: [],
    compressor: null,
    panner: null,
    gain: null,
    analyser: null,
    freqData: null,
    timeData: null,
    peaks: null,
    rafId: 0,
    failed: false,
  };

  let els = null;

  function queryEls() {
    return {
      overlay: document.getElementById("player-overlay"),
      shell: document.getElementById("player-shell"),
      topbar: document.getElementById("player-topbar"),
      stage: document.getElementById("player-stage"),
      ambilight: document.getElementById("player-ambilight"),
      videoFrame: document.getElementById("player-video-frame"),
      video: document.getElementById("player-video"),
      subLayer: document.getElementById("player-subtitle-layer"),
      subText: document.getElementById("player-subtitle-text"),
      audioStage: document.getElementById("player-audio-stage"),
      audioDisc: document.getElementById("player-audio-disc"),
      vizModes: document.getElementById("player-viz-modes"),
      vizCanvas: document.getElementById("player-viz-canvas"),
      audioTitle: document.getElementById("player-audio-title"),
      audioSub: document.getElementById("player-audio-sub"),
      shutter: document.getElementById("player-shutter"),
      hud: document.getElementById("player-hud"),
      hudGrid: document.getElementById("player-hud-grid"),
      hudClose: document.getElementById("player-hud-close"),
      abBanner: document.getElementById("player-ab-banner"),
      abText: document.getElementById("player-ab-text"),
      abClipQuick: document.getElementById("player-ab-clip-quick"),
      abClearQuick: document.getElementById("player-ab-clear-quick"),
      flash: document.getElementById("player-flash"),
      flashIcon: document.getElementById("player-flash-icon"),
      flashText: document.getElementById("player-flash-text"),
      title: document.getElementById("player-title"),
      badge: document.getElementById("player-format-badge"),
      techPill: document.getElementById("player-tech-pill"),
      sleepBadge: document.getElementById("player-sleep-badge"),
      ambilightBtn: document.getElementById("player-ambilight-btn"),
      snapshotBtn: document.getElementById("player-snapshot-btn"),
      infoBtn: document.getElementById("player-info-btn"),
      miniBtn: document.getElementById("player-mini-btn"),
      keysBtn: document.getElementById("player-keys-btn"),
      keysModal: document.getElementById("player-keys-modal"),
      keysClose: document.getElementById("player-keys-close"),
      extBtn: document.getElementById("player-ext-btn"),
      playlistToggleBtn: document.getElementById("player-playlist-btn"),
      closeBtn: document.getElementById("player-close-btn"),
      resumeBar: document.getElementById("player-resume-bar"),
      resumeText: document.getElementById("player-resume-text"),
      resumeYesBtn: document.getElementById("player-resume-yes"),
      resumeNoBtn: document.getElementById("player-resume-no"),
      errorPanel: document.getElementById("player-error-panel"),
      errorOpenExtBtn: document.getElementById("player-error-open-ext"),
      controls: document.getElementById("player-controls"),
      seek: document.getElementById("player-seek"),
      seekBuffered: document.getElementById("player-seek-buffered"),
      seekAb: document.getElementById("player-seek-ab"),
      seekFill: document.getElementById("player-seek-fill"),
      seekChapters: document.getElementById("player-seek-chapters"),
      seekBookmarks: document.getElementById("player-seek-bookmarks"),
      seekThumb: document.getElementById("player-seek-thumb"),
      seekTooltip: document.getElementById("player-seek-tooltip"),
      seekPreviewWrap: document.getElementById("player-seek-preview-wrap"),
      seekPreviewImg: document.getElementById("player-seek-preview-img"),
      seekTooltipTime: document.getElementById("player-seek-tooltip-time"),
      seekTooltipChap: document.getElementById("player-seek-tooltip-chap"),
      playBtn: document.getElementById("player-play-btn"),
      prevBtn: document.getElementById("player-prev-btn"),
      nextBtn: document.getElementById("player-next-btn"),
      stepBackBtn: document.getElementById("player-step-back-btn"),
      stepFwdBtn: document.getElementById("player-step-fwd-btn"),
      timeToggle: document.getElementById("player-time-toggle"),
      timeCurrent: document.getElementById("player-time-current"),
      timeTotal: document.getElementById("player-time-total"),
      quickBmBtn: document.getElementById("player-quick-bookmark-btn"),
      quickAbBtn: document.getElementById("player-quick-ab-btn"),
      muteBtn: document.getElementById("player-mute-btn"),
      volume: document.getElementById("player-volume"),
      volPct: document.getElementById("player-vol-pct"),
      speedBtn: document.getElementById("player-speed-btn"),
      speedPopover: document.getElementById("player-speed-popover"),
      speedSlider: document.getElementById("player-speed-slider"),
      speedReadout: document.getElementById("player-speed-readout"),
      speedChips: document.getElementById("player-speed-chips"),
      ccBtn: document.getElementById("player-cc-btn"),
      eqBtn: document.getElementById("player-eq-btn"),
      vlabBtn: document.getElementById("player-vlab-btn"),
      loopBtn: document.getElementById("player-loop-btn"),
      pipBtn: document.getElementById("player-pip-btn"),
      fsBtn: document.getElementById("player-fs-btn"),
      // Drawer & Studio tabs
      playlistPanel: document.getElementById("player-playlist-panel"),
      studioTabs: document.getElementById("player-studio-tabs"),
      playlistList: document.getElementById("player-playlist-list"),
      playlistCount: document.getElementById("player-playlist-count"),
      playlistCloseBtn: document.getElementById("player-playlist-close"),
      shuffleBtn: document.getElementById("player-shuffle-btn"),
      addLocalBtn: document.getElementById("player-add-local-btn"),
      queueSearch: document.getElementById("player-queue-search"),
      // Audio Studio
      eqPresets: document.getElementById("player-eq-presets"),
      eqBank: document.getElementById("player-eq-bank"),
      eqReset: document.getElementById("player-eq-reset"),
      boostSlider: document.getElementById("player-boost-slider"),
      boostVal: document.getElementById("player-boost-val"),
      panSlider: document.getElementById("player-pan-slider"),
      panVal: document.getElementById("player-pan-val"),
      compressorToggle: document.getElementById("player-compressor-toggle"),
      pitchToggle: document.getElementById("player-pitch-toggle"),
      sleepPresets: document.getElementById("player-sleep-presets"),
      // Video Lab
      lookPresets: document.getElementById("player-look-presets"),
      videoReset: document.getElementById("player-video-reset"),
      vlabBright: document.getElementById("vlab-bright"),
      vlabBrightVal: document.getElementById("vlab-bright-val"),
      vlabContrast: document.getElementById("vlab-contrast"),
      vlabContrastVal: document.getElementById("vlab-contrast-val"),
      vlabSat: document.getElementById("vlab-sat"),
      vlabSatVal: document.getElementById("vlab-sat-val"),
      vlabHue: document.getElementById("vlab-hue"),
      vlabHueVal: document.getElementById("vlab-hue-val"),
      aspectPresets: document.getElementById("player-aspect-presets"),
      vlabZoom: document.getElementById("vlab-zoom"),
      vlabZoomVal: document.getElementById("vlab-zoom-val"),
      rotateBtn: document.getElementById("player-rotate-btn"),
      mirrorBtn: document.getElementById("player-mirror-btn"),
      // Subtitles
      subFileInput: document.getElementById("player-sub-file-input"),
      subLoadBtn: document.getElementById("player-sub-load-btn"),
      subTracks: document.getElementById("player-sub-tracks"),
      subSizeSlider: document.getElementById("sub-size-slider"),
      subSizeVal: document.getElementById("sub-size-val"),
      subPosSlider: document.getElementById("sub-pos-slider"),
      subPosVal: document.getElementById("sub-pos-val"),
      subBgSlider: document.getElementById("sub-bg-slider"),
      subBgVal: document.getElementById("sub-bg-val"),
      subOffsetSlider: document.getElementById("sub-offset-slider"),
      subOffsetVal: document.getElementById("sub-offset-val"),
      // Markers & Clip
      setABtn: document.getElementById("player-set-a-btn"),
      setBBtn: document.getElementById("player-set-b-btn"),
      aLabel: document.getElementById("player-a-label"),
      bLabel: document.getElementById("player-b-label"),
      clearAbBtn: document.getElementById("player-clear-ab-btn"),
      exportClipBtn: document.getElementById("player-export-clip-btn"),
      exportClipLabel: document.getElementById("player-export-clip-label"),
      addBookmarkBtn: document.getElementById("player-add-bookmark-btn"),
      bookmarksList: document.getElementById("player-bookmarks-list"),
      chaptersSection: document.getElementById("player-chapters-section"),
      chaptersList: document.getElementById("player-chapters-list"),
      // Library Panel
      libraryHero: document.getElementById("library-hero"),
      libraryGrid: document.getElementById("library-grid"),
      librarySearch: document.getElementById("library-search"),
      libraryFilters: document.getElementById("library-filters"),
      librarySort: document.getElementById("library-sort"),
      libraryOpenLocalBtn: document.getElementById("library-open-local-btn"),
      localFileInput: document.getElementById("player-local-file-input"),
      tabLibraryCount: document.getElementById("tab-library-count"),
    };
  }

  function saveStudioPrefs() {
    H.writeStorage(PLAYER_PREFS_KEY, {
      volume: state.lastVolume,
      ambilight: state.ambilightOn,
      vizMode: state.vizMode,
    });
  }

  function itemPosKey(item) {
    if (!item) return "";
    return item.posKey || H.normalizePathKey(item.path) || item.id || "";
  }

  function getBookmarksMap() {
    const raw = H.readStorage(BOOKMARKS_KEY, {});
    return raw && typeof raw === "object" ? raw : {};
  }

  function getBookmarksFor(item) {
    const key = itemPosKey(item);
    if (!key) return [];
    const map = getBookmarksMap();
    const list = map[key];
    return Array.isArray(list) ? list : [];
  }

  function saveBookmarksFor(item, list) {
    const key = itemPosKey(item);
    if (!key) return;
    const map = { ...getBookmarksMap() };
    if (!list || list.length === 0) {
      delete map[key];
    } else {
      map[key] = list.slice(0, 40).sort((a, b) => a.time - b.time);
    }
    H.writeStorage(BOOKMARKS_KEY, map);
  }

  function getServerThumbUrl(item, sec = 3, width = 360) {
    if (!item || item.isAudio || item.isLocal || !item.id) return null;
    return `/api/media/${encodeURIComponent(item.id)}/thumb?t=${sec}&w=${width}`;
  }

  function buildPlaylist(jobs, historyItems) {
    const map = new Map();

    const addCandidate = (raw, isJob) => {
      if (!H.isPlayableMedia(raw)) return;
      const filePath = raw.filename || raw.path || "";
      const key = H.normalizePathKey(filePath) || raw.id;
      const ext = H.getPlayableExt(raw);
      const isAudio = H.isAudioMedia(raw);
      const thumb = H.getRememberedThumbnail(raw.id, raw.url);
      const knownDur = H.getMediaDuration(key);

      const entry = {
        id: raw.id,
        title: raw.title || (filePath ? filePath.split(/[\\/]/).pop() : raw.url) || "Medya",
        path: filePath,
        url: raw.url || "",
        ext: ext.toUpperCase(),
        isAudio,
        isLocal: false,
        mime: H.getMediaMime(raw),
        size: raw.total_bytes || raw.downloaded_bytes || raw.size || 0,
        date: raw.date || (raw.finished_at ? new Date(raw.finished_at * 1000).toISOString() : ""),
        sortTs: raw.finished_at
          ? raw.finished_at * 1000
          : raw.date
          ? Date.parse(raw.date) || 0
          : (raw.created_at || 0) * 1000,
        height: raw.height || null,
        thumb,
        duration: knownDur,
        posKey: key,
        altIds: new Set([raw.id]),
      };

      const existing = map.get(key);
      if (!existing) {
        map.set(key, entry);
      } else {
        existing.altIds.add(raw.id);
        if (!existing.thumb && entry.thumb) existing.thumb = entry.thumb;
        if (!existing.size && entry.size) existing.size = entry.size;
        if (!existing.height && entry.height) existing.height = entry.height;
        if (isJob) existing.id = entry.id;
      }
    };

    if (Array.isArray(jobs)) {
      for (const j of jobs) {
        if (j && j.status === "finished") addCandidate(j, true);
      }
    }
    if (Array.isArray(historyItems)) {
      for (const h of historyItems) {
        addCandidate(h, false);
      }
    }

    const list = [...state.localItems, ...Array.from(map.values())];
    list.sort((a, b) => (b.sortTs || 0) - (a.sortTs || 0));
    state.playlist = list;

    if (state.currentItem) {
      const idx = list.findIndex((x) => x.posKey === state.currentItem.posKey || x.id === state.currentItem.id);
      state.currentIndex = idx;
    }

    if (els && els.tabLibraryCount) {
      els.tabLibraryCount.textContent = String(list.length);
      els.tabLibraryCount.classList.toggle("hidden", list.length === 0);
    }
    if (els && els.libraryGrid) {
      renderLibraryHero();
      renderLibraryGrid();
    }
    if (state.isOpen && els && els.playlistList) {
      renderPlaylistPanel();
    }
  }

  function addLocalFiles(fileList, autoOpen = true) {
    if (!fileList || fileList.length === 0) return;
    let firstAdded = null;
    for (const file of Array.from(fileList)) {
      const ext = H.extractExtension(file.name) || "";
      const isAudio = H.PLAYABLE_AUDIO_EXTS.has(ext) || (file.type && file.type.startsWith("audio/"));
      const blobUrl = URL.createObjectURL(file);
      const id = `local-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`;
      const entry = {
        id,
        title: file.name.replace(/\.[^.]+$/, "") || file.name,
        path: file.name,
        url: blobUrl,
        ext: (ext || (isAudio ? "SES" : "VİDEO")).toUpperCase(),
        isAudio,
        isLocal: true,
        mime: file.type || H.PLAYABLE_MIME_MAP[ext] || "",
        size: file.size || 0,
        date: new Date(file.lastModified || Date.now()).toISOString(),
        sortTs: Date.now() + 1000,
        height: null,
        thumb: null,
        duration: null,
        posKey: `local:${file.name.toLowerCase()}:${file.size}`,
        altIds: new Set([id]),
      };
      state.localItems.unshift(entry);
      state.playlist.unshift(entry);
      if (!firstAdded) firstAdded = entry;
    }

    if (els && els.tabLibraryCount) {
      els.tabLibraryCount.textContent = String(state.playlist.length);
      els.tabLibraryCount.classList.toggle("hidden", state.playlist.length === 0);
    }
    renderLibraryHero();
    renderLibraryGrid();
    if (state.isOpen) renderPlaylistPanel();

    if (firstAdded && autoOpen) {
      openById(firstAdded.id);
    }
  }

  function hashTitle(str) {
    let h = 2166136261;
    const s = String(str || "V");
    for (let i = 0; i < s.length; i++) {
      h ^= s.charCodeAt(i);
      h = Math.imul(h, 16777619);
    }
    return h >>> 0;
  }

  function posterGradient(title, isAudio) {
    const h = hashTitle(title);
    const palettes = isAudio
      ? [
          ["#041a14", "#083d2c", "#00ff88"],
          ["#041720", "#083a4d", "#00e5ff"],
          ["#0f1224", "#1f224d", "#38bdf8"],
          ["#140d21", "#2b1647", "#a855f7"],
        ]
      : [
          ["#04140d", "#0b2e1e", "#00ff88"],
          ["#041418", "#0a333c", "#00e5ff"],
          ["#0a170c", "#18391e", "#4ade80"],
          ["#07121c", "#112b42", "#38bdf8"],
        ];
    const [c1, c2, c3] = palettes[h % palettes.length];
    const angle = 125 + (h % 50);
    return `radial-gradient(circle at 82% 18%, ${c3}2e 0%, transparent 52%), linear-gradient(${angle}deg, ${c1} 0%, ${c2} 100%)`;
  }

  let coverFlowIdx = 0;

  function renderLibraryHero() {
    if (!els || !els.libraryHero) return;
    els.libraryHero.replaceChildren();

    if (state.playlist.length === 0) {
      const empty = document.createElement("div");
      empty.className = "library-hero-empty cf-empty-vault";

      const info = document.createElement("div");
      info.className = "library-hero-info";
      const title = document.createElement("h2");
      title.className = "library-hero-title";
      title.textContent = "3D Medya Kasası Hazır";
      const sub = document.createElement("p");
      sub.className = "empty-sub";
      sub.style.margin = "0";
      sub.textContent = "İndirdiğiniz videolar burada 3D raf görünümünde dizilir. Dilerseniz bilgisayarınızdan doğrudan video veya ses açıp PRISM DECK stüdyosunda oynatabilirsiniz.";
      info.append(title, sub);

      const openBtn = document.createElement("button");
      openBtn.type = "button";
      openBtn.className = "btn btn-primary";
      openBtn.append(H.createIcon("ic-upload"), Object.assign(document.createElement("span"), { textContent: "Bilgisayardan Dosya Aç" }));
      openBtn.addEventListener("click", () => els.localFileInput && els.localFileInput.click());

      empty.append(info, openBtn);
      els.libraryHero.appendChild(empty);
      return;
    }

    const items = state.playlist;
    if (coverFlowIdx >= items.length) coverFlowIdx = 0;
    if (coverFlowIdx < 0) coverFlowIdx = 0;

    // Interactive 3D Spatial Cover-Flow Vault
    const vault = document.createElement("div");
    vault.className = "cf-vault";

    const stage = document.createElement("div");
    stage.className = "cf-stage";
    stage.setAttribute("aria-label", "3D medya rafı — sürükleyin veya tıklayın");

    const floor = document.createElement("div");
    floor.className = "cf-floor";
    stage.appendChild(floor);

    const cards = [];
    items.forEach((item, idx) => {
      const card = document.createElement("div");
      card.className = `cf-case${item.isAudio ? " is-audio" : ""}`;
      card.dataset.idx = String(idx);

      const spine = document.createElement("div");
      spine.className = "cf-case-spine";
      const spineLabel = document.createElement("span");
      spineLabel.className = "mono";
      spineLabel.textContent = item.ext || (item.isAudio ? "AUDIO" : "VIDEO");
      spine.appendChild(spineLabel);

      const face = document.createElement("div");
      face.className = "cf-case-face";
      face.style.background = posterGradient(item.title, item.isAudio);

      const thumbUrl = item.thumb || getServerThumbUrl(item, 4, 480);
      if (thumbUrl && !item.isAudio) {
        const img = document.createElement("img");
        img.src = thumbUrl;
        img.alt = "";
        img.loading = "lazy";
        img.decoding = "async";
        img.draggable = false;
        img.addEventListener("error", () => img.remove());
        face.appendChild(img);
      } else {
        const fb = document.createElement("div");
        fb.className = "cf-case-fallback";
        const disc = document.createElement("div");
        disc.className = "cf-mini-disc";
        disc.appendChild(H.createIcon(item.isAudio ? "ic-music" : "ic-film"));
        fb.appendChild(disc);
        face.appendChild(fb);
      }

      const glare = document.createElement("div");
      glare.className = "cf-case-glare";
      face.appendChild(glare);

      const badge = document.createElement("span");
      badge.className = "cf-case-badge mono";
      badge.textContent = item.height && !item.isAudio ? `${item.height}p` : (item.ext || (item.isAudio ? "SES" : "HD"));
      face.appendChild(badge);

      const savedPos = H.getPlaybackPos(item.posKey);
      if (savedPos > 0 && item.duration > 0) {
        const pct = Math.min(98, Math.max(4, Math.round((savedPos / item.duration) * 100)));
        const prog = document.createElement("div");
        prog.className = "cf-case-prog";
        const fill = document.createElement("div");
        fill.style.width = `${pct}%`;
        prog.appendChild(fill);
        face.appendChild(prog);
      }

      card.append(spine, face);
      card.addEventListener("click", () => {
        if (idx === coverFlowIdx) {
          openById(item.id);
        } else {
          coverFlowIdx = idx;
          syncCoverFlow();
        }
      });

      stage.appendChild(card);
      cards.push(card);
    });

    // Bottom physical deck readout for focused 3D case
    const footer = document.createElement("div");
    footer.className = "cf-deck-bar";

    const navCluster = document.createElement("div");
    navCluster.className = "cf-nav-cluster";
    const prevBtn = document.createElement("button");
    prevBtn.type = "button";
    prevBtn.className = "btn btn-secondary btn-sm cf-nav-btn";
    prevBtn.title = "Önceki medya";
    prevBtn.setAttribute("aria-label", "Önceki medya");
    prevBtn.appendChild(H.createIcon("ic-prev"));

    const counterEl = document.createElement("span");
    counterEl.className = "cf-counter mono";

    const nextBtn = document.createElement("button");
    nextBtn.type = "button";
    nextBtn.className = "btn btn-secondary btn-sm cf-nav-btn";
    nextBtn.title = "Sonraki medya";
    nextBtn.setAttribute("aria-label", "Sonraki medya");
    nextBtn.appendChild(H.createIcon("ic-next"));
    navCluster.append(prevBtn, counterEl, nextBtn);

    const metaCol = document.createElement("div");
    metaCol.className = "cf-focus-meta";
    const titleEl = document.createElement("h2");
    titleEl.className = "cf-focus-title";
    const pillsEl = document.createElement("div");
    pillsEl.className = "cf-focus-pills";
    metaCol.append(titleEl, pillsEl);

    const actionsCol = document.createElement("div");
    actionsCol.className = "cf-focus-actions";
    const playBtn = document.createElement("button");
    playBtn.type = "button";
    playBtn.className = "btn btn-primary";
    const playBtnText = document.createElement("span");
    playBtn.append(H.createIcon("ic-play"), playBtnText);

    const localBtn = document.createElement("button");
    localBtn.type = "button";
    localBtn.className = "btn btn-secondary";
    localBtn.append(H.createIcon("ic-upload"), Object.assign(document.createElement("span"), { textContent: "Dosya Aç" }));
    localBtn.addEventListener("click", () => els.localFileInput && els.localFileInput.click());
    actionsCol.append(playBtn, localBtn);

    footer.append(navCluster, metaCol, actionsCol);
    vault.append(stage, footer);
    els.libraryHero.appendChild(vault);

    function syncCoverFlow() {
      const n = items.length;
      if (coverFlowIdx < 0) coverFlowIdx = 0;
      if (coverFlowIdx >= n) coverFlowIdx = n - 1;

      cards.forEach((card, i) => {
        const diff = i - coverFlowIdx;
        const abs = Math.abs(diff);
        if (abs > 4) {
          card.style.opacity = "0";
          card.style.pointerEvents = "none";
          card.style.transform = `translate3d(${diff > 0 ? 480 : -480}px, 0, -280px) rotateY(${diff > 0 ? -60 : 60}deg) scale(0.65)`;
          card.classList.remove("is-center");
          return;
        }
        const tx = diff === 0 ? 0 : Math.sign(diff) * (138 + (abs - 1) * 86);
        const tz = diff === 0 ? 74 : -54 - abs * 42;
        const ry = diff === 0 ? 0 : (diff > 0 ? -44 : 44);
        const sc = diff === 0 ? 1.04 : Math.max(0.72, 0.88 - (abs - 1) * 0.06);
        const op = diff === 0 ? 1 : Math.max(0.28, 0.86 - (abs - 1) * 0.18);

        card.style.transform = `translate3d(${tx}px, 0, ${tz}px) rotateY(${ry}deg) scale(${sc})`;
        card.style.zIndex = String(30 - abs);
        card.style.opacity = String(op);
        card.style.pointerEvents = "auto";
        card.classList.toggle("is-center", diff === 0);
      });

      const focused = items[coverFlowIdx];
      const savedPos = H.getPlaybackPos(focused.posKey);
      titleEl.textContent = focused.title;
      counterEl.textContent = `${String(coverFlowIdx + 1).padStart(2, "0")} / ${String(n).padStart(2, "0")}`;
      playBtnText.textContent = savedPos >= 5 ? `Devam Et (${H.formatDuration(savedPos)})` : "Stüdyoda Oynat";
      playBtn.onclick = () => openById(focused.id);

      pillsEl.replaceChildren();
      const addPill = (txt, accent) => {
        if (!txt) return;
        const p = document.createElement("span");
        p.className = `poster-pill${accent ? " poster-pill-accent" : ""} mono`;
        p.textContent = txt;
        pillsEl.appendChild(p);
      };
      addPill(focused.ext || (focused.isAudio ? "SES" : "VİDEO"), true);
      if (focused.height && !focused.isAudio) addPill(`${focused.height}p`, false);
      if (focused.duration) addPill(H.formatDuration(focused.duration), false);
      if (focused.size) addPill(H.formatBytes(focused.size), false);
      const bms = getBookmarksFor(focused);
      if (bms.length > 0) addPill(`${bms.length} işaret`, true);

      prevBtn.disabled = coverFlowIdx === 0;
      nextBtn.disabled = coverFlowIdx === n - 1;
    }

    prevBtn.addEventListener("click", () => {
      if (coverFlowIdx > 0) { coverFlowIdx--; syncCoverFlow(); }
    });
    nextBtn.addEventListener("click", () => {
      if (coverFlowIdx < items.length - 1) { coverFlowIdx++; syncCoverFlow(); }
    });

    // Horizontal drag & wheel scrubbing across 3D stage
    let dragStartX = null;
    stage.addEventListener("pointerdown", (e) => {
      if (e.target.closest("button")) return;
      dragStartX = e.clientX;
    });
    stage.addEventListener("pointerup", (e) => {
      if (dragStartX === null) return;
      const dx = e.clientX - dragStartX;
      dragStartX = null;
      if (Math.abs(dx) > 42) {
        if (dx < 0 && coverFlowIdx < items.length - 1) { coverFlowIdx++; syncCoverFlow(); }
        else if (dx > 0 && coverFlowIdx > 0) { coverFlowIdx--; syncCoverFlow(); }
      }
    });
    stage.addEventListener("wheel", (e) => {
      if (items.length <= 1) return;
      const delta = Math.abs(e.deltaX) > Math.abs(e.deltaY) ? e.deltaX : e.deltaY;
      if (Math.abs(delta) < 12) return;
      e.preventDefault();
      if (delta > 0 && coverFlowIdx < items.length - 1) { coverFlowIdx++; syncCoverFlow(); }
      else if (delta < 0 && coverFlowIdx > 0) { coverFlowIdx--; syncCoverFlow(); }
    }, { passive: false });

    syncCoverFlow();
  }

  function buildLibraryEmptySvg() {
    const svg = document.createElementNS(SVG_NS, "svg");
    svg.setAttribute("viewBox", "0 0 140 92");
    svg.setAttribute("width", "140");
    svg.setAttribute("height", "92");
    svg.setAttribute("class", "empty-illustration");
    svg.setAttribute("aria-hidden", "true");
    const add = (tag, attrs) => {
      const n = document.createElementNS(SVG_NS, tag);
      for (const [k, v] of Object.entries(attrs)) n.setAttribute(k, v);
      svg.appendChild(n);
    };
    add("rect", { x: "18", y: "14", width: "104", height: "64", rx: "10", fill: "currentColor", "fill-opacity": "0.07", stroke: "currentColor", "stroke-width": "1.6" });
    add("circle", { cx: "70", cy: "46", r: "16", fill: "currentColor", "fill-opacity": "0.12", stroke: "currentColor", "stroke-width": "1.6" });
    add("polygon", { points: "66,39 78,46 66,53", fill: "currentColor" });
    return svg;
  }

  function renderLibraryGrid() {
    if (!els || !els.libraryGrid) return;
    els.libraryGrid.replaceChildren();

    const q = state.librarySearch.trim().toLowerCase();
    const items = state.playlist.filter((item) => {
      if (state.libraryFilter === "video" && item.isAudio) return false;
      if (state.libraryFilter === "audio" && !item.isAudio) return false;
      if (!q) return true;
      return `${item.title} ${item.ext} ${item.url}`.toLowerCase().includes(q);
    });

    items.sort((a, b) => {
      switch (state.librarySort) {
        case "resume-first": {
          const pa = H.getPlaybackPos(a.posKey) > 0 ? 1 : 0;
          const pb = H.getPlaybackPos(b.posKey) > 0 ? 1 : 0;
          if (pb !== pa) return pb - pa;
          return (b.sortTs || 0) - (a.sortTs || 0);
        }
        case "name-asc":
          return a.title.localeCompare(b.title, "tr");
        case "size-desc":
          return (b.size || 0) - (a.size || 0);
        case "dur-desc":
          return (b.duration || 0) - (a.duration || 0);
        default:
          return (b.sortTs || 0) - (a.sortTs || 0);
      }
    });

    if (items.length === 0) {
      const wrap = document.createElement("div");
      wrap.className = "empty-state library-empty";
      wrap.appendChild(buildLibraryEmptySvg());
      const title = document.createElement("h3");
      title.className = "empty-title";
      title.textContent = state.playlist.length === 0 ? "Medya kütüphanesi boş" : "Eşleşen medya bulunamadı";
      const sub = document.createElement("p");
      sub.className = "empty-sub";
      sub.textContent = state.playlist.length === 0
        ? "Tamamlanan video ve ses indirmeleriniz burada görünür. İsterseniz yukarıdan yerel dosya da açabilirsiniz."
        : "Arama veya filtre ölçütüne uyan medya yok.";
      wrap.append(title, sub);
      els.libraryGrid.appendChild(wrap);
      return;
    }

    const frag = document.createDocumentFragment();
    for (const item of items) {
      const card = document.createElement("article");
      card.className = `poster-card${item.isAudio ? " is-audio" : ""}`;
      card.setAttribute("tabindex", "0");
      card.setAttribute("role", "button");
      card.setAttribute("aria-label", `Oynat: ${item.title}`);

      const visual = document.createElement("div");
      visual.className = "poster-visual";

      const fallback = document.createElement("div");
      fallback.className = "poster-fallback";
      fallback.style.background = posterGradient(item.title, item.isAudio);

      const initial = document.createElement("span");
      initial.className = "poster-initial";
      initial.textContent = (item.title || "V").trim().charAt(0).toUpperCase() || "V";
      fallback.appendChild(initial);

      const glyph = document.createElement("div");
      glyph.className = "poster-glyph";
      if (item.isAudio) {
        const wave = document.createElement("div");
        wave.className = "poster-wave";
        for (let i = 0; i < 5; i++) {
          const b = document.createElement("span");
          b.className = "poster-wave-bar";
          wave.appendChild(b);
        }
        glyph.appendChild(wave);
      } else {
        glyph.appendChild(H.createIcon("ic-film", "poster-film-icon"));
      }
      fallback.appendChild(glyph);
      visual.appendChild(fallback);

      const thumbSrc = item.thumb || getServerThumbUrl(item, 3, 360);
      if (thumbSrc && !item.isAudio) {
        const img = document.createElement("img");
        img.className = "poster-img";
        img.src = thumbSrc;
        img.alt = "";
        img.loading = "lazy";
        img.decoding = "async";
        img.addEventListener("error", () => img.remove());
        visual.appendChild(img);
      }

      const hoverOverlay = document.createElement("div");
      hoverOverlay.className = "poster-overlay";
      const playHalo = document.createElement("span");
      playHalo.className = "poster-play-ring";
      playHalo.appendChild(H.createIcon("ic-play"));
      hoverOverlay.appendChild(playHalo);
      visual.appendChild(hoverOverlay);

      const glareEl = document.createElement("div");
      glareEl.className = "poster-3d-glare";
      glareEl.setAttribute("aria-hidden", "true");
      visual.appendChild(glareEl);

      const topBadges = document.createElement("div");
      topBadges.className = "poster-badges-top";
      const extPill = document.createElement("span");
      extPill.className = "poster-pill mono";
      extPill.textContent = item.ext || (item.isAudio ? "SES" : "VİDEO");
      topBadges.appendChild(extPill);
      if (item.height && !item.isAudio) {
        const qPill = document.createElement("span");
        qPill.className = "poster-pill poster-pill-accent mono";
        qPill.textContent = `${item.height}p`;
        topBadges.appendChild(qPill);
      }
      if (item.isLocal) {
        const lPill = document.createElement("span");
        lPill.className = "poster-pill mono";
        lPill.textContent = "YEREL";
        topBadges.appendChild(lPill);
      }
      visual.appendChild(topBadges);

      const bms = getBookmarksFor(item);
      if (bms.length > 0) {
        const bmBadge = document.createElement("span");
        bmBadge.className = "poster-bm-badge mono";
        bmBadge.append(H.createIcon("ic-bookmark"), document.createTextNode(String(bms.length)));
        visual.appendChild(bmBadge);
      }

      if (item.duration) {
        const durPill = document.createElement("span");
        durPill.className = "poster-duration mono";
        durPill.textContent = H.formatDuration(item.duration);
        visual.appendChild(durPill);
      }

      const savedPos = H.getPlaybackPos(item.posKey);
      if (savedPos > 0 && item.duration && item.duration > 0) {
        const pct = Math.min(98, Math.max(4, Math.round((savedPos / item.duration) * 100)));
        const progTrack = document.createElement("div");
        progTrack.className = "poster-resume-track";
        const progFill = document.createElement("div");
        progFill.className = "poster-resume-fill";
        progFill.style.width = `${pct}%`;
        progTrack.appendChild(progFill);
        visual.appendChild(progTrack);
      }

      card.appendChild(visual);

      const info = document.createElement("div");
      info.className = "poster-info";

      const titleEl = document.createElement("div");
      titleEl.className = "poster-title";
      titleEl.textContent = item.title;
      titleEl.title = item.title;
      info.appendChild(titleEl);

      const metaRow = document.createElement("div");
      metaRow.className = "poster-meta-row";

      const metaText = document.createElement("span");
      metaText.className = "poster-meta mono";
      metaText.textContent = [item.isAudio ? "Ses" : "Video", item.size ? H.formatBytes(item.size) : null]
        .filter(Boolean)
        .join(" • ");
      metaRow.appendChild(metaText);

      if (!item.isLocal) {
        const miniActions = document.createElement("div");
        miniActions.className = "poster-mini-actions";

        const extBtn = document.createElement("button");
        extBtn.type = "button";
        extBtn.className = "btn-icon btn-icon-xs";
        extBtn.title = "Varsayılan oynatıcıda aç";
        extBtn.setAttribute("aria-label", "Varsayılan oynatıcıda aç");
        extBtn.appendChild(H.createIcon("ic-external"));
        extBtn.addEventListener("click", (e) => {
          e.stopPropagation();
          openInExternalApp(item.id);
        });

        const folderBtn = document.createElement("button");
        folderBtn.type = "button";
        folderBtn.className = "btn-icon btn-icon-xs";
        folderBtn.title = "Klasörde Göster";
        folderBtn.setAttribute("aria-label", "Klasörde Göster");
        folderBtn.appendChild(H.createIcon("ic-folder"));
        folderBtn.addEventListener("click", (e) => {
          e.stopPropagation();
          if (openInExplorerFn) openInExplorerFn(item.id);
        });

        miniActions.append(extBtn, folderBtn);
        metaRow.appendChild(miniActions);
      }

      info.appendChild(metaRow);
      card.appendChild(info);

      card.addEventListener("click", () => openById(item.id));
      card.addEventListener("keydown", (e) => {
        if (e.key === "Enter" || e.key === " ") {
          e.preventDefault();
          openById(item.id);
        }
      });

      frag.appendChild(card);
    }

    els.libraryGrid.appendChild(frag);
  }

  function renderPlaylistPanel() {
    if (!els || !els.playlistList) return;
    els.playlistList.replaceChildren();
    if (els.playlistCount) {
      els.playlistCount.textContent = String(state.playlist.length);
    }

    const q = state.queueSearch.trim().toLowerCase();
    const frag = document.createDocumentFragment();
    state.playlist.forEach((item, idx) => {
      if (q && !`${item.title} ${item.ext}`.toLowerCase().includes(q)) return;
      const btn = document.createElement("button");
      btn.type = "button";
      const isCurrent = state.currentItem && item.posKey === state.currentItem.posKey;
      btn.className = `pl-item${isCurrent ? " active" : ""}`;
      btn.setAttribute("aria-current", isCurrent ? "true" : "false");

      const ic = document.createElement("span");
      ic.className = `pl-item-icon${item.isAudio ? " is-audio" : ""}`;
      ic.appendChild(H.createIcon(item.isAudio ? "ic-music" : "ic-film"));

      const meta = document.createElement("span");
      meta.className = "pl-item-meta";
      const t = document.createElement("span");
      t.className = "pl-item-title";
      t.textContent = item.title;
      t.title = item.title;
      const sub = document.createElement("span");
      sub.className = "pl-item-sub mono";
      sub.textContent = [item.ext, item.size ? H.formatBytes(item.size) : null].filter(Boolean).join(" • ");
      meta.append(t, sub);

      const dur = document.createElement("span");
      dur.className = "pl-item-dur mono";
      dur.textContent = item.duration ? H.formatDuration(item.duration) : "--:--";

      btn.append(ic, meta, dur);
      btn.addEventListener("click", () => loadItemAtIndex(idx));
      frag.appendChild(btn);
    });
    els.playlistList.appendChild(frag);
  }

  async function openInExternalApp(id) {
    if (!id || !apiRequestFn) return;
    try {
      await apiRequestFn("/api/open-file", { method: "POST", body: { id } });
    } catch (err) {
      if (showToastFn) showToastFn(err.message || "Varsayılan oynatıcıda açılamadı.", "error");
    }
  }

  function showFlash(iconId, label) {
    if (!els || !els.flash) return;
    els.flashIcon.replaceChildren(H.createIcon(iconId));
    els.flashText.textContent = label || "";
    els.flashText.classList.toggle("hidden", !label);
    els.flash.classList.remove("active");
    void els.flash.offsetWidth;
    els.flash.classList.add("active");
  }

  function showControls(persist) {
    if (!els || !els.shell) return;
    clearTimeout(state.hideTimer);
    state.controlsVisible = true;
    els.shell.classList.remove("controls-hidden");
    if (
      !persist &&
      state.isOpen &&
      !state.isMini &&
      !els.video.paused &&
      !state.drawerOpen &&
      !state.hasError &&
      !state.keysOpen &&
      !state.speedPopOpen
    ) {
      state.hideTimer = setTimeout(() => {
        if (
          state.isOpen &&
          !state.isMini &&
          !els.video.paused &&
          !state.isScrubbing &&
          !state.drawerOpen &&
          !state.hasError &&
          !state.keysOpen &&
          !state.speedPopOpen &&
          !els.controls.matches(":hover") &&
          !els.topbar.matches(":hover")
        ) {
          state.controlsVisible = false;
          els.shell.classList.add("controls-hidden");
        }
      }, AUTO_HIDE_MS);
    }
  }

  function hideResumePrompt() {
    clearTimeout(state.resumeTimer);
    state.pendingResumeSec = 0;
    if (els && els.resumeBar) els.resumeBar.classList.add("hidden");
  }

  function showResumePrompt(seconds) {
    if (!els || !els.resumeBar) return;
    state.pendingResumeSec = seconds;
    els.resumeText.textContent = `Kaldığınız yerden devam et (${H.formatDuration(seconds)})`;
    els.resumeBar.classList.remove("hidden");
    clearTimeout(state.resumeTimer);
    state.resumeTimer = setTimeout(hideResumePrompt, 12000);
  }

  function showFormatError() {
    state.hasError = true;
    stopVisualizer();
    stopAmbilight();
    if (els && els.errorPanel) els.errorPanel.classList.remove("hidden");
    showControls(true);
  }

  function clearFormatError() {
    state.hasError = false;
    if (els && els.errorPanel) els.errorPanel.classList.add("hidden");
  }

  // ===== Web Audio Studio Chain (5-Band EQ + Compressor + Pan + 200% Gain + Analyser) =====
  function ensureAudioContext() {
    if (audio.failed || !els || !els.video) return false;
    try {
      const Ctx = window.AudioContext || window.webkitAudioContext;
      if (!Ctx) return false;
      if (!audio.ctx) audio.ctx = new Ctx();
      if (!audio.source) {
        audio.source = audio.ctx.createMediaElementSource(els.video);

        // 5-band EQ
        audio.filters = EQ_FREQS.map((freq, idx) => {
          const f = audio.ctx.createBiquadFilter();
          f.type = idx === 0 ? "lowshelf" : idx === EQ_FREQS.length - 1 ? "highshelf" : "peaking";
          f.frequency.value = freq;
          f.Q.value = 1.1;
          f.gain.value = state.eqGains[idx] || 0;
          return f;
        });

        audio.compressor = audio.ctx.createDynamicsCompressor();
        applyCompressorParams();

        audio.panner = typeof audio.ctx.createStereoPanner === "function" ? audio.ctx.createStereoPanner() : null;
        if (audio.panner) audio.panner.pan.value = state.pan;

        audio.gain = audio.ctx.createGain();
        audio.gain.gain.value = state.boostPct / 100;

        audio.analyser = audio.ctx.createAnalyser();
        audio.analyser.fftSize = 256;
        audio.analyser.smoothingTimeConstant = 0.8;

        let node = audio.source;
        for (const f of audio.filters) {
          node.connect(f);
          node = f;
        }
        node.connect(audio.compressor);
        node = audio.compressor;
        if (audio.panner) {
          node.connect(audio.panner);
          node = audio.panner;
        }
        node.connect(audio.gain);
        audio.gain.connect(audio.analyser);
        audio.analyser.connect(audio.ctx.destination);

        audio.freqData = new Uint8Array(audio.analyser.frequencyBinCount);
        audio.timeData = new Uint8Array(audio.analyser.fftSize);
        audio.peaks = new Float32Array(64);
      }
      if (audio.ctx.state === "suspended") {
        audio.ctx.resume().catch(() => {});
      }
      return true;
    } catch (_) {
      audio.failed = true;
      return false;
    }
  }

  function applyCompressorParams() {
    if (!audio.compressor) return;
    if (state.compressorOn) {
      audio.compressor.threshold.value = -28;
      audio.compressor.knee.value = 24;
      audio.compressor.ratio.value = 10;
      audio.compressor.attack.value = 0.005;
      audio.compressor.release.value = 0.22;
    } else {
      audio.compressor.threshold.value = 0;
      audio.compressor.knee.value = 0;
      audio.compressor.ratio.value = 1;
    }
  }

  function applyEqBand(idx, db) {
    state.eqGains[idx] = db;
    ensureAudioContext();
    if (audio.filters[idx]) audio.filters[idx].gain.value = db;
    const valEl = els.eqBank && els.eqBank.querySelector(`[data-eq-val="${idx}"]`);
    if (valEl) valEl.textContent = db > 0 ? `+${db}` : String(db);
    const sliderEl = els.eqBank && els.eqBank.querySelector(`[data-eq-band="${idx}"]`);
    if (sliderEl && Number(sliderEl.value) !== db) sliderEl.value = String(db);
  }

  function applyEqPreset(name) {
    const gains = EQ_PRESETS[name] || EQ_PRESETS.flat;
    state.eqPreset = name;
    gains.forEach((g, i) => applyEqBand(i, g));
    if (els.eqPresets) {
      for (const b of els.eqPresets.querySelectorAll("[data-eq]")) {
        b.classList.toggle("active", b.dataset.eq === name);
      }
    }
    updateStudioBadges();
  }

  function applyBoost(pct) {
    state.boostPct = Math.min(200, Math.max(100, pct));
    if (state.boostPct > 100) ensureAudioContext();
    if (audio.gain) audio.gain.gain.value = state.boostPct / 100;
    if (els.boostSlider) els.boostSlider.value = String(state.boostPct);
    if (els.boostVal) els.boostVal.textContent = `${state.boostPct}%`;
    updateVolumeUi();
    updateStudioBadges();
  }

  function applyPan(val) {
    state.pan = Math.min(1, Math.max(-1, val));
    if (state.pan !== 0) ensureAudioContext();
    if (audio.panner) audio.panner.pan.value = state.pan;
    if (els.panSlider) els.panSlider.value = String(state.pan);
    if (els.panVal) {
      if (Math.abs(state.pan) < 0.04) els.panVal.textContent = "Orta";
      else if (state.pan < 0) els.panVal.textContent = `Sol ${Math.round(Math.abs(state.pan) * 100)}%`;
      else els.panVal.textContent = `Sağ ${Math.round(state.pan * 100)}%`;
    }
  }

  function resetAudioStudio() {
    applyEqPreset("flat");
    applyBoost(100);
    applyPan(0);
    state.compressorOn = false;
    if (els.compressorToggle) els.compressorToggle.checked = false;
    applyCompressorParams();
    updateStudioBadges();
  }

  // ===== Video Grading & Transform Lab =====
  function applyVideoTransformAndFilter() {
    if (!els || !els.video) return;
    const vl = state.vlab;
    const filters = [];
    if (vl.bright !== 100) filters.push(`brightness(${vl.bright}%)`);
    if (vl.contrast !== 100) filters.push(`contrast(${vl.contrast}%)`);
    if (vl.sat !== 100) filters.push(`saturate(${vl.sat}%)`);
    if (vl.hue !== 0) filters.push(`hue-rotate(${vl.hue}deg)`);
    if (vl.sepia > 0) filters.push(`sepia(${vl.sepia}%)`);
    els.video.style.filter = filters.join(" ") || "none";

    const transforms = [];
    if (vl.zoom !== 1) transforms.push(`scale(${vl.zoom})`);
    if (vl.rotate !== 0) transforms.push(`rotate(${vl.rotate}deg)`);
    if (vl.mirror) transforms.push("scaleX(-1)");
    els.video.style.transform = transforms.join(" ") || "none";

    els.video.classList.remove("fit-cover", "aspect-16-9", "aspect-21-9", "aspect-4-3");
    if (vl.aspect === "cover") els.video.classList.add("fit-cover");
    else if (vl.aspect === "16:9") els.video.classList.add("aspect-16-9");
    else if (vl.aspect === "21:9") els.video.classList.add("aspect-21-9");
    else if (vl.aspect === "4:3") els.video.classList.add("aspect-4-3");

    if (els.vlabBright) els.vlabBright.value = String(vl.bright);
    if (els.vlabBrightVal) els.vlabBrightVal.textContent = `${vl.bright}%`;
    if (els.vlabContrast) els.vlabContrast.value = String(vl.contrast);
    if (els.vlabContrastVal) els.vlabContrastVal.textContent = `${vl.contrast}%`;
    if (els.vlabSat) els.vlabSat.value = String(vl.sat);
    if (els.vlabSatVal) els.vlabSatVal.textContent = `${vl.sat}%`;
    if (els.vlabHue) els.vlabHue.value = String(vl.hue);
    if (els.vlabHueVal) els.vlabHueVal.textContent = `${vl.hue}°`;
    if (els.vlabZoom) els.vlabZoom.value = String(vl.zoom);
    if (els.vlabZoomVal) els.vlabZoomVal.textContent = `${vl.zoom.toFixed(2)}x`;
    if (els.mirrorBtn) els.mirrorBtn.classList.toggle("active", vl.mirror);
    updateStudioBadges();
  }

  function applyVideoLook(name) {
    const preset = VIDEO_LOOKS[name] || VIDEO_LOOKS.natural;
    state.vlab.look = name;
    state.vlab.bright = preset.bright;
    state.vlab.contrast = preset.contrast;
    state.vlab.sat = preset.sat;
    state.vlab.hue = preset.hue;
    state.vlab.sepia = preset.sepia;
    if (els.lookPresets) {
      for (const b of els.lookPresets.querySelectorAll("[data-look]")) {
        b.classList.toggle("active", b.dataset.look === name);
      }
    }
    applyVideoTransformAndFilter();
  }

  function resetVideoLab() {
    state.vlab = { bright: 100, contrast: 100, sat: 100, hue: 0, sepia: 0, aspect: "contain", zoom: 1, rotate: 0, mirror: false, look: "natural" };
    if (els.lookPresets) {
      for (const b of els.lookPresets.querySelectorAll("[data-look]")) {
        b.classList.toggle("active", b.dataset.look === "natural");
      }
    }
    if (els.aspectPresets) {
      for (const b of els.aspectPresets.querySelectorAll("[data-aspect]")) {
        b.classList.toggle("active", b.dataset.aspect === "contain");
      }
    }
    applyVideoTransformAndFilter();
  }

  function updateStudioBadges() {
    if (!els) return;
    const eqActive = state.eqGains.some((g) => g !== 0) || state.boostPct > 100 || state.compressorOn || Math.abs(state.pan) > 0.04;
    if (els.eqBtn) els.eqBtn.classList.toggle("active", eqActive);
    const vl = state.vlab;
    const vlabActive = vl.bright !== 100 || vl.contrast !== 100 || vl.sat !== 100 || vl.hue !== 0 || vl.sepia !== 0 || vl.zoom !== 1 || vl.rotate !== 0 || vl.mirror || vl.aspect !== "contain";
    if (els.vlabBtn) els.vlabBtn.classList.toggle("active", vlabActive);
    if (els.ccBtn) els.ccBtn.classList.toggle("active", Boolean(state.activeSubKey && state.subEnabled));
    if (els.quickAbBtn) els.quickAbBtn.classList.toggle("active", state.abA !== null || state.abB !== null);
  }

  // ===== Reactive Cinema Ambilight =====
  function startAmbilight() {
    if (state.ambilightRaf || !state.ambilightOn || !state.isOpen || !state.currentItem || state.currentItem.isAudio) return;
    if (!els || !els.ambilight || !els.video) return;
    const reduced = window.matchMedia("(prefers-reduced-motion: reduce)").matches || document.body.classList.contains("no-animations");
    if (reduced) return;

    const canvas = els.ambilight;
    canvas.width = 40;
    canvas.height = 24;
    const ctx = canvas.getContext("2d", { willReadFrequently: false });
    if (!ctx) return;

    const tick = (ts) => {
      if (!state.isOpen || !state.ambilightOn || !state.currentItem || state.currentItem.isAudio || document.visibilityState === "hidden") {
        state.ambilightRaf = 0;
        return;
      }
      if (ts - state.ambilightLastDraw >= 90 && els.video.readyState >= 2 && els.video.videoWidth > 0) {
        state.ambilightLastDraw = ts;
        try {
          ctx.drawImage(els.video, 0, 0, canvas.width, canvas.height);
        } catch (_) {
          // cross-origin guard
        }
      }
      if (els.video.paused) {
        state.ambilightRaf = 0;
        return;
      }
      state.ambilightRaf = requestAnimationFrame(tick);
    };
    state.ambilightRaf = requestAnimationFrame(tick);
  }

  function stopAmbilight() {
    if (state.ambilightRaf) {
      cancelAnimationFrame(state.ambilightRaf);
      state.ambilightRaf = 0;
    }
  }

  function toggleAmbilight() {
    state.ambilightOn = !state.ambilightOn;
    saveStudioPrefs();
    if (els.ambilight) els.ambilight.classList.toggle("off", !state.ambilightOn);
    if (els.ambilightBtn) {
      els.ambilightBtn.classList.toggle("active", state.ambilightOn);
      els.ambilightBtn.setAttribute("aria-pressed", String(state.ambilightOn));
    }
    if (state.ambilightOn) startAmbilight();
    else stopAmbilight();
    showFlash("ic-glow", state.ambilightOn ? "Ortam Işığı Açık" : "Ortam Işığı Kapalı");
  }

  // ===== 3-Mode Audio Observatory Visualizer =====
  function setVizMode(mode) {
    state.vizMode = mode;
    saveStudioPrefs();
    if (els.vizModes) {
      for (const b of els.vizModes.querySelectorAll("[data-viz]")) {
        const active = b.dataset.viz === mode;
        b.classList.toggle("active", active);
        b.setAttribute("aria-pressed", String(active));
      }
    }
    if (els.audioDisc) {
      els.audioDisc.classList.toggle("is-hidden-mode", mode !== "orbital");
    }
    stopVisualizer();
    if (state.isOpen && state.currentItem && state.currentItem.isAudio) startVisualizer();
  }

  function startVisualizer() {
    if (!state.isOpen || !state.currentItem || !state.currentItem.isAudio) return;
    if (!els || !els.vizCanvas) return;
    if (audio.rafId) return;

    const canvas = els.vizCanvas;
    const ctx = canvas.getContext("2d");
    if (!ctx) return;

    const reduced = window.matchMedia("(prefers-reduced-motion: reduce)").matches || document.body.classList.contains("no-animations");
    if (els.audioDisc) {
      els.audioDisc.classList.toggle("is-spinning", !els.video.paused && !reduced);
      els.audioDisc.classList.toggle("is-hidden-mode", state.vizMode !== "orbital");
    }

    const draw = () => {
      if (!state.isOpen || !state.currentItem || !state.currentItem.isAudio || document.visibilityState === "hidden") {
        audio.rafId = 0;
        return;
      }

      const dpr = Math.min(window.devicePixelRatio || 1, 2);
      const rect = canvas.getBoundingClientRect();
      const w = Math.max(260, Math.floor(rect.width));
      const h = Math.max(140, Math.floor(rect.height));
      if (canvas.width !== Math.floor(w * dpr) || canvas.height !== Math.floor(h * dpr)) {
        canvas.width = Math.floor(w * dpr);
        canvas.height = Math.floor(h * dpr);
      }

      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      ctx.clearRect(0, 0, w, h);

      const cs = getComputedStyle(document.documentElement);
      const neon = cs.getPropertyValue("--neon").trim() || "#00ff88";
      const neon2 = cs.getPropertyValue("--accent-2").trim() || "#00e5ff";

      let hasSignal = false;
      if (audio.analyser && audio.freqData && !els.video.paused) {
        audio.analyser.getByteFrequencyData(audio.freqData);
        if (audio.timeData) audio.analyser.getByteTimeDomainData(audio.timeData);
        hasSignal = true;
      }

      const now = performance.now() * 0.002;

      if (state.vizMode === "orbital") {
        const cx = w / 2;
        const cy = h / 2;
        const baseR = Math.min(w, h) * 0.27;
        const rays = 64;

        // Subtle outer telemetry ring
        ctx.strokeStyle = `${neon}28`;
        ctx.lineWidth = 1;
        ctx.beginPath();
        ctx.arc(cx, cy, baseR + 36, 0, Math.PI * 2);
        ctx.stroke();

        for (let i = 0; i < rays; i++) {
          let norm = 0.08;
          if (hasSignal && !reduced) {
            const bin = Math.min(audio.freqData.length - 1, Math.floor((i / rays) * (audio.freqData.length * 0.7)));
            norm = audio.freqData[bin] / 255;
          } else if (!els.video.paused && !reduced) {
            norm = 0.14 + 0.14 * Math.abs(Math.sin(now * 2.4 + i * 0.32));
          }
          const angle = (i / rays) * Math.PI * 2 - Math.PI / 2;
          const r1 = baseR + 4;
          const r2 = baseR + 10 + norm * Math.min(54, h * 0.23);
          ctx.strokeStyle = i % 2 === 0 ? neon : neon2;
          ctx.lineWidth = 2.6;
          ctx.lineCap = "round";
          ctx.shadowColor = neon;
          ctx.shadowBlur = els.video.paused ? 0 : 8;
          ctx.beginPath();
          ctx.moveTo(cx + Math.cos(angle) * r1, cy + Math.sin(angle) * r1);
          ctx.lineTo(cx + Math.cos(angle) * r2, cy + Math.sin(angle) * r2);
          ctx.stroke();
        }
        ctx.shadowBlur = 0;
      } else if (state.vizMode === "scope") {
        // Analog Oscilloscope Ribbon
        const midY = h / 2;
        ctx.strokeStyle = "rgba(255,255,255,0.06)";
        ctx.lineWidth = 1;
        ctx.beginPath();
        ctx.moveTo(0, midY);
        ctx.lineTo(w, midY);
        ctx.stroke();

        const len = hasSignal && audio.timeData ? audio.timeData.length : 128;
        const grad = ctx.createLinearGradient(0, 0, w, 0);
        grad.addColorStop(0, neon2);
        grad.addColorStop(0.5, neon);
        grad.addColorStop(1, neon2);

        ctx.strokeStyle = grad;
        ctx.lineWidth = 2.4;
        ctx.shadowColor = neon;
        ctx.shadowBlur = els.video.paused ? 0 : 12;
        ctx.beginPath();
        for (let i = 0; i < len; i++) {
          const x = (i / (len - 1)) * w;
          let v = 0;
          if (hasSignal && audio.timeData && !reduced) {
            v = (audio.timeData[i] - 128) / 128;
          } else if (!els.video.paused && !reduced) {
            v = Math.sin(now * 4 + i * 0.14) * 0.22 * Math.sin((i / len) * Math.PI);
          }
          const y = midY + v * (h * 0.42);
          if (i === 0) ctx.moveTo(x, y);
          else ctx.lineTo(x, y);
        }
        ctx.stroke();
        ctx.shadowBlur = 0;
      } else {
        // Harmonic Spectrum Bars
        const barCount = 48;
        const gap = 5;
        const barW = Math.max(3, (w - gap * (barCount - 1)) / barCount);
        const baseLine = h - 22;
        const maxBarH = baseLine - 14;

        const grad = ctx.createLinearGradient(0, baseLine, 0, 10);
        grad.addColorStop(0, neon);
        grad.addColorStop(0.68, neon);
        grad.addColorStop(1, neon2);

        for (let i = 0; i < barCount; i++) {
          let norm = 0.06;
          if (hasSignal && !reduced) {
            const bin = Math.min(audio.freqData.length - 1, Math.floor((i / barCount) * (audio.freqData.length * 0.78)));
            norm = audio.freqData[bin] / 255;
          } else if (!els.video.paused && !reduced) {
            norm = 0.14 + 0.12 * Math.abs(Math.sin(now * 2.2 + i * 0.4));
          } else {
            norm = 0.06 + 0.04 * Math.abs(Math.sin(i * 0.35));
          }
          const bh = Math.max(4, norm * maxBarH);
          const x = i * (barW + gap);
          const y = baseLine - bh;

          if (audio.peaks) {
            const prevPeak = audio.peaks[i] || 0;
            audio.peaks[i] = bh >= prevPeak ? bh : Math.max(4, prevPeak - 1.5);
          }

          ctx.fillStyle = grad;
          ctx.shadowColor = neon;
          ctx.shadowBlur = els.video.paused ? 0 : 9;
          ctx.beginPath();
          if (typeof ctx.roundRect === "function") ctx.roundRect(x, y, barW, bh, [3, 3, 1, 1]);
          else ctx.rect(x, y, barW, bh);
          ctx.fill();

          if (audio.peaks && !els.video.paused && !reduced) {
            ctx.shadowBlur = 0;
            ctx.fillStyle = neon2;
            ctx.fillRect(x, baseLine - audio.peaks[i] - 4, barW, 2.5);
          }

          ctx.shadowBlur = 0;
          ctx.globalAlpha = 0.16;
          ctx.fillStyle = neon;
          ctx.fillRect(x, baseLine + 3, barW, Math.min(16, bh * 0.24));
          ctx.globalAlpha = 1;
        }
      }

      if (reduced || els.video.paused) {
        audio.rafId = 0;
        return;
      }
      audio.rafId = requestAnimationFrame(draw);
    };

    audio.rafId = requestAnimationFrame(draw);
  }

  function stopVisualizer() {
    if (audio.rafId) {
      cancelAnimationFrame(audio.rafId);
      audio.rafId = 0;
    }
    if (els && els.audioDisc) els.audioDisc.classList.remove("is-spinning");
  }

  // ===== Subtitles Parser & Custom Overlay Renderer =====
  function parseTimestampSec(str) {
    const clean = str.trim().replace(",", ".");
    const parts = clean.split(":").map(Number);
    if (parts.some((n) => !isFinite(n))) return NaN;
    if (parts.length === 3) return parts[0] * 3600 + parts[1] * 60 + parts[2];
    if (parts.length === 2) return parts[0] * 60 + parts[1];
    return NaN;
  }

  function parseVttOrSrt(rawText) {
    const cues = [];
    const blocks = String(rawText || "").replace(/^\uFEFF/, "").replace(/\r\n/g, "\n").split(/\n\n+/);
    for (const block of blocks) {
      const lines = block.split("\n").map((l) => l.trim()).filter(Boolean);
      if (lines.length === 0) continue;
      const arrowIdx = lines.findIndex((l) => l.includes("-->"));
      if (arrowIdx < 0) continue;
      const [startRaw, endRaw] = lines[arrowIdx].split("-->").map((s) => s.trim().split(/\s+/)[0]);
      const start = parseTimestampSec(startRaw);
      const end = parseTimestampSec(endRaw);
      if (!isFinite(start) || !isFinite(end) || end <= start) continue;
      const text = lines
        .slice(arrowIdx + 1)
        .join("\n")
        .replace(/<[^>]+>/g, "")
        .replace(/\{\\[^}]+\}/g, "")
        .trim();
      if (text) cues.push({ start, end, text });
    }
    cues.sort((a, b) => a.start - b.start);
    return cues;
  }

  function applySubtitleStyle() {
    if (!els || !els.subLayer || !els.subText) return;
    const s = state.subStyle;
    els.subLayer.style.bottom = `${s.pos}%`;
    els.subText.style.fontSize = `${s.size}px`;
    els.subText.style.background = `rgba(2, 6, 4, ${(s.bg / 100).toFixed(2)})`;
    if (els.subSizeVal) els.subSizeVal.textContent = `${s.size}px`;
    if (els.subPosVal) els.subPosVal.textContent = `${s.pos}%`;
    if (els.subBgVal) els.subBgVal.textContent = `${s.bg}%`;
    if (els.subOffsetVal) els.subOffsetVal.textContent = `${s.offset > 0 ? "+" : ""}${s.offset.toFixed(2)}s`;
  }

  function renderCurrentSubtitle() {
    if (!els || !els.subLayer || !els.subText) return;
    if (!state.subEnabled || !state.activeSubKey || state.subCues.length === 0) {
      els.subLayer.classList.add("hidden");
      return;
    }
    const t = (els.video.currentTime || 0) - state.subStyle.offset;
    const active = [];
    for (let i = 0; i < state.subCues.length; i++) {
      const c = state.subCues[i];
      if (c.start > t) break;
      if (t >= c.start && t <= c.end) active.push(c.text);
    }
    if (active.length > 0) {
      els.subText.textContent = active.join("\n");
      els.subLayer.classList.remove("hidden");
    } else {
      els.subLayer.classList.add("hidden");
    }
  }

  function renderSubtitleTracksList() {
    if (!els || !els.subTracks) return;
    els.subTracks.replaceChildren();

    const offBtn = document.createElement("button");
    offBtn.type = "button";
    offBtn.className = `studio-row-item${!state.activeSubKey ? " active" : ""}`;
    offBtn.innerHTML = `<span class="studio-row-main"><span class="studio-row-title">Kapalı</span><span class="studio-row-sub mono">Altyazı gösterme</span></span>`;
    offBtn.addEventListener("click", () => {
      state.activeSubKey = "";
      state.subCues = [];
      renderCurrentSubtitle();
      renderSubtitleTracksList();
      updateStudioBadges();
    });
    els.subTracks.appendChild(offBtn);

    for (const track of state.subTracks) {
      const btn = document.createElement("button");
      btn.type = "button";
      const isActive = state.activeSubKey === track.key;
      btn.className = `studio-row-item${isActive ? " active" : ""}`;
      const main = document.createElement("span");
      main.className = "studio-row-main";
      const t = document.createElement("span");
      t.className = "studio-row-title";
      t.textContent = track.label;
      const s = document.createElement("span");
      s.className = "studio-row-sub mono";
      s.textContent = track.sublabel;
      main.append(t, s);
      btn.appendChild(main);
      btn.addEventListener("click", () => activateSubtitleTrack(track));
      els.subTracks.appendChild(btn);
    }
  }

  async function activateSubtitleTrack(track) {
    if (!track) return;
    try {
      let text = track.rawText;
      if (!text && track.url) {
        const res = await fetch(track.url);
        if (!res.ok) throw new Error("Altyazı yüklenemedi");
        text = await res.text();
        track.rawText = text;
      }
      state.subCues = parseVttOrSrt(text);
      state.activeSubKey = track.key;
      state.subEnabled = true;
      renderCurrentSubtitle();
      renderSubtitleTracksList();
      updateStudioBadges();
      showFlash("ic-subtitles", track.label);
    } catch (err) {
      if (showToastFn) showToastFn(err.message || "Altyazı yüklenemedi.", "error");
    }
  }

  function loadLocalSubtitleFile(file) {
    if (!file) return;
    const reader = new FileReader();
    reader.onload = () => {
      const raw = String(reader.result || "");
      const cues = parseVttOrSrt(raw);
      if (cues.length === 0) {
        if (showToastFn) showToastFn("Geçerli altyazı satırı bulunamadı.", "warning");
        return;
      }
      const key = `local-sub-${Date.now()}`;
      const track = { key, label: file.name, sublabel: `YEREL • ${cues.length} satır`, rawText: raw };
      state.subTracks.push(track);
      state.subCues = cues;
      state.activeSubKey = key;
      state.subEnabled = true;
      renderSubtitleTracksList();
      renderCurrentSubtitle();
      updateStudioBadges();
      showFlash("ic-subtitles", `Altyazı: ${cues.length} satır`);
    };
    reader.readAsText(file, "utf-8");
  }

  // ===== Metadata, Chapters & Technical Inspector HUD =====
  async function fetchItemMeta(item) {
    state.currentMeta = null;
    state.subTracks = [];
    state.activeSubKey = "";
    state.subCues = [];
    renderCurrentSubtitle();
    renderSubtitleTracksList();
    renderChapters();
    updateTechPill();
    renderHud();

    if (!item || item.isLocal || !item.id) return;
    const reqId = item.id;

    try {
      const res = await fetch(`/api/media/${encodeURIComponent(reqId)}/meta`);
      if (!res.ok) return;
      const meta = await res.json();
      if (!state.currentItem || state.currentItem.id !== reqId) return;
      state.currentMeta = meta;

      // Populate discovered subtitle tracks (sidecar + embedded)
      const tracks = [];
      if (Array.isArray(meta.sidecar_subtitles)) {
        for (const s of meta.sidecar_subtitles) {
          tracks.push({
            key: `sidecar:${s.index}`,
            label: s.name || `Altyazı #${s.index + 1}`,
            sublabel: `HARİCİ • ${(s.lang || "und").toUpperCase()}`,
            url: `/api/media/${encodeURIComponent(reqId)}/subtitles/${s.index}`,
          });
        }
      }
      if (Array.isArray(meta.subtitle_tracks)) {
        for (const t of meta.subtitle_tracks) {
          tracks.push({
            key: `emb:${t.index}`,
            label: t.title || `Gömülü #${t.index} (${(t.language || "und").toUpperCase()})`,
            sublabel: `GÖMÜLÜ • ${(t.codec || "sub").toUpperCase()}`,
            url: `/api/media/${encodeURIComponent(reqId)}/embedded-subtitle/${t.index}`,
          });
        }
      }
      state.subTracks = tracks;
      renderSubtitleTracksList();
      renderChapters();
      updateTechPill();
      renderHud();
    } catch (_) {
      // meta endpoint optional fallback
    }
  }

  function updateTechPill() {
    if (!els || !els.techPill) return;
    const m = state.currentMeta;
    const parts = [];
    if (m && m.height) parts.push(`${m.height}p`);
    else if (els.video && els.video.videoHeight) parts.push(`${els.video.videoHeight}p`);
    if (m && m.fps && isFinite(m.fps)) parts.push(`${Math.round(m.fps)}fps`);
    if (m && m.video_codec) parts.push(String(m.video_codec).toUpperCase());
    else if (m && m.audio_codec) parts.push(String(m.audio_codec).toUpperCase());

    els.techPill.textContent = parts.join(" · ");
    els.techPill.classList.toggle("hidden", parts.length === 0);
  }

  function renderHud() {
    if (!els || !els.hudGrid || !state.hudOpen) return;
    const v = els.video;
    const m = state.currentMeta || {};
    const item = state.currentItem || {};
    const q = typeof v.getVideoPlaybackQuality === "function" ? v.getVideoPlaybackQuality() : null;
    let bufAhead = 0;
    if (v.buffered && v.buffered.length > 0) {
      for (let i = 0; i < v.buffered.length; i++) {
        if (v.buffered.start(i) <= v.currentTime + 0.5) {
          bufAhead = Math.max(bufAhead, v.buffered.end(i) - v.currentTime);
        }
      }
    }
    const rows = [
      ["Kapsayıcı", m.format_name || item.ext || "-"],
      ["Çözünürlük", m.width && m.height ? `${m.width}×${m.height}` : v.videoWidth ? `${v.videoWidth}×${v.videoHeight}` : "Ses"],
      ["Video Codec", m.video_codec ? String(m.video_codec).toUpperCase() : "-"],
      ["Kare Hızı", m.fps ? `${Number(m.fps).toFixed(2)} fps` : "-"],
      ["Bit Hızı", m.bitrate ? `${Math.round(m.bitrate / 1000)} kbps` : "-"],
      ["Ses Codec", m.audio_codec ? `${String(m.audio_codec).toUpperCase()} (${m.audio_channels || "?"}ch)` : "-"],
      ["Örnekleme", m.sample_rate ? `${m.sample_rate} Hz` : "-"],
      ["Dosya Boyutu", item.size || m.size ? H.formatBytes(item.size || m.size) : "-"],
      ["Oynatma Hızı", `${v.playbackRate.toFixed(2)}x`],
      ["Ses Kazancı", `${Math.round(v.volume * state.boostPct)}%`],
      ["Önbellek", `${bufAhead.toFixed(1)} sn`],
      ["Düşen Kare", q ? `${q.droppedVideoFrames} / ${q.totalVideoFrames}` : "-"],
    ];
    els.hudGrid.replaceChildren();
    for (const [k, val] of rows) {
      const ke = document.createElement("span");
      ke.className = "player-hud-k";
      ke.textContent = k;
      const ve = document.createElement("span");
      ve.className = "player-hud-v";
      ve.textContent = val;
      els.hudGrid.append(ke, ve);
    }
  }

  function toggleHud(force) {
    state.hudOpen = typeof force === "boolean" ? force : !state.hudOpen;
    if (els.hud) els.hud.classList.toggle("hidden", !state.hudOpen);
    if (els.infoBtn) {
      els.infoBtn.classList.toggle("active", state.hudOpen);
      els.infoBtn.setAttribute("aria-pressed", String(state.hudOpen));
    }
    clearInterval(state.hudTimer);
    if (state.hudOpen) {
      renderHud();
      state.hudTimer = setInterval(renderHud, 750);
    }
  }

  // ===== Chapters, Bookmarks, A-B Loop & FFmpeg Clip Cutter =====
  function renderChapters() {
    if (!els || !els.chaptersList || !els.seekChapters) return;
    els.chaptersList.replaceChildren();
    els.seekChapters.replaceChildren();

    const chaps = state.currentMeta && Array.isArray(state.currentMeta.chapters) ? state.currentMeta.chapters : [];
    if (els.chaptersSection) els.chaptersSection.classList.toggle("hidden", chaps.length === 0);
    const dur = els.video.duration || (state.currentMeta && state.currentMeta.duration) || 0;

    for (const ch of chaps) {
      if (dur > 0 && ch.start > 0 && ch.start < dur) {
        const tick = document.createElement("span");
        tick.className = "seek-chapter-tick";
        tick.style.left = `${(ch.start / dur) * 100}%`;
        els.seekChapters.appendChild(tick);
      }
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "studio-row-item";
      const main = document.createElement("span");
      main.className = "studio-row-main";
      const t = document.createElement("span");
      t.className = "studio-row-title";
      t.textContent = ch.title || "Bölüm";
      const s = document.createElement("span");
      s.className = "studio-row-sub mono";
      s.textContent = H.formatDuration(ch.start);
      main.append(t, s);
      btn.appendChild(main);
      btn.addEventListener("click", () => {
        els.video.currentTime = ch.start;
        updateSeekUi();
      });
      els.chaptersList.appendChild(btn);
    }
  }

  function findChapterAt(sec) {
    const chaps = state.currentMeta && Array.isArray(state.currentMeta.chapters) ? state.currentMeta.chapters : [];
    for (const ch of chaps) {
      if (sec >= ch.start && (ch.end == null || sec < ch.end)) return ch.title;
    }
    return "";
  }

  function renderBookmarks() {
    if (!els || !els.bookmarksList || !els.seekBookmarks) return;
    els.bookmarksList.replaceChildren();
    els.seekBookmarks.replaceChildren();

    const list = getBookmarksFor(state.currentItem);
    const dur = els.video.duration || (state.currentItem && state.currentItem.duration) || 0;

    if (list.length === 0) {
      const empty = document.createElement("div");
      empty.className = "studio-list-empty";
      empty.textContent = "Henüz sahne işareti yok. İzlerken B tuşuna basın.";
      els.bookmarksList.appendChild(empty);
      return;
    }

    list.forEach((bm, idx) => {
      if (dur > 0) {
        const pin = document.createElement("span");
        pin.className = "seek-bm-pin";
        pin.style.left = `${Math.min(100, Math.max(0, (bm.time / dur) * 100))}%`;
        pin.title = `${H.formatDuration(bm.time)} — ${bm.label}`;
        pin.addEventListener("click", (e) => {
          e.stopPropagation();
          els.video.currentTime = bm.time;
          updateSeekUi();
        });
        els.seekBookmarks.appendChild(pin);
      }

      const row = document.createElement("div");
      row.className = "studio-row-item";
      row.addEventListener("click", () => {
        els.video.currentTime = bm.time;
        updateSeekUi();
      });
      const main = document.createElement("span");
      main.className = "studio-row-main";
      const t = document.createElement("span");
      t.className = "studio-row-title";
      t.textContent = bm.label;
      const s = document.createElement("span");
      s.className = "studio-row-sub mono";
      s.textContent = H.formatDuration(bm.time);
      main.append(t, s);

      const del = document.createElement("button");
      del.type = "button";
      del.className = "btn-icon btn-icon-xs";
      del.title = "İşareti sil";
      del.appendChild(H.createIcon("ic-trash"));
      del.addEventListener("click", (e) => {
        e.stopPropagation();
        const next = list.filter((_, i) => i !== idx);
        saveBookmarksFor(state.currentItem, next);
        renderBookmarks();
      });

      row.append(main, del);
      els.bookmarksList.appendChild(row);
    });
  }

  function addCurrentBookmark() {
    if (!state.currentItem || !els || !els.video) return;
    const t = Math.max(0, Math.floor(els.video.currentTime || 0));
    const list = getBookmarksFor(state.currentItem);
    const label = findChapterAt(t) || `Sahne #${list.length + 1}`;
    list.push({ time: t, label });
    saveBookmarksFor(state.currentItem, list);
    renderBookmarks();
    showFlash("ic-bookmark", `İşaretlendi: ${H.formatDuration(t)}`);
  }

  function updateAbUi() {
    if (!els) return;
    const a = state.abA;
    const b = state.abB;
    if (els.aLabel) els.aLabel.textContent = a !== null ? H.formatDuration(a) : "--:--";
    if (els.bLabel) els.bLabel.textContent = b !== null ? H.formatDuration(b) : "--:--";

    const hasBoth = a !== null && b !== null && b > a;
    if (els.abBanner) {
      els.abBanner.classList.toggle("hidden", a === null && b === null);
      if (els.abText) {
        els.abText.textContent = hasBoth
          ? `A-B: ${H.formatDuration(a)} → ${H.formatDuration(b)}`
          : a !== null
          ? `A: ${H.formatDuration(a)} → B bekleniyor`
          : `B: ${H.formatDuration(b)}`;
      }
      if (els.abClipQuick) els.abClipQuick.classList.toggle("hidden", !hasBoth || (state.currentItem && state.currentItem.isLocal));
    }

    if (els.exportClipBtn) {
      const canClip = hasBoth && state.currentItem && !state.currentItem.isLocal && !state.clipBusy;
      els.exportClipBtn.disabled = !canClip;
    }

    const dur = els.video.duration || 0;
    if (els.seekAb) {
      if (hasBoth && dur > 0) {
        els.seekAb.style.left = `${(a / dur) * 100}%`;
        els.seekAb.style.width = `${Math.max(0.5, ((b - a) / dur) * 100)}%`;
        els.seekAb.classList.remove("hidden");
      } else {
        els.seekAb.classList.add("hidden");
      }
    }
    updateStudioBadges();
  }

  function setAbPoint(which) {
    if (!els || !els.video) return;
    const t = Math.max(0, els.video.currentTime || 0);
    if (which === "A") {
      state.abA = t;
      if (state.abB !== null && state.abB <= t) state.abB = null;
      showFlash("ic-repeat", `A: ${H.formatDuration(t)}`);
    } else {
      if (state.abA === null) state.abA = 0;
      if (t <= state.abA + 0.3) {
        if (showToastFn) showToastFn("B noktası A noktasından sonra olmalıdır.", "warning");
        return;
      }
      state.abB = t;
      showFlash("ic-repeat", `A-B: ${H.formatDuration(state.abA)} → ${H.formatDuration(t)}`);
    }
    updateAbUi();
  }

  function clearAbLoop() {
    state.abA = null;
    state.abB = null;
    updateAbUi();
  }

  async function exportAbClip() {
    if (!state.currentItem || state.currentItem.isLocal || state.abA === null || state.abB === null || state.abB <= state.abA) return;
    if (state.clipBusy || !apiRequestFn) return;
    state.clipBusy = true;
    if (els.exportClipLabel) els.exportClipLabel.textContent = "FFmpeg kesiyor...";
    updateAbUi();
    try {
      const res = await apiRequestFn(`/api/media/${encodeURIComponent(state.currentItem.id)}/clip`, {
        method: "POST",
        body: { start: Number(state.abA.toFixed(2)), end: Number(state.abB.toFixed(2)) },
      });
      if (showToastFn) showToastFn(`Klip kaydedildi: ${res.filename || res.title}`, "success");
      showFlash("ic-scissors", "Klip Kaydedildi");
      // Refresh library from history
      try {
        const hist = await apiRequestFn("/api/history");
        if (Array.isArray(hist)) buildPlaylist([], hist);
      } catch (_) {}
    } catch (err) {
      if (showToastFn) showToastFn(err.message || "Klip oluşturulamadı.", "error");
    } finally {
      state.clipBusy = false;
      if (els.exportClipLabel) els.exportClipLabel.textContent = "A-B Aralığını Klip Kaydet";
      updateAbUi();
    }
  }

  // ===== PNG Snapshot Capture =====
  function takeSnapshot() {
    if (!els || !els.video || !state.currentItem || state.currentItem.isAudio || els.video.videoWidth === 0) {
      if (showToastFn) showToastFn("Kare yakalamak için aktif bir video gereklidir.", "info");
      return;
    }
    try {
      const v = els.video;
      const rot = ((state.vlab.rotate % 360) + 360) % 360;
      const swap = rot === 90 || rot === 270;
      const c = document.createElement("canvas");
      c.width = swap ? v.videoHeight : v.videoWidth;
      c.height = swap ? v.videoWidth : v.videoHeight;
      const ctx = c.getContext("2d");
      ctx.filter = v.style.filter && v.style.filter !== "none" ? v.style.filter : "none";
      ctx.translate(c.width / 2, c.height / 2);
      if (rot) ctx.rotate((rot * Math.PI) / 180);
      if (state.vlab.mirror) ctx.scale(-1, 1);
      ctx.drawImage(v, -v.videoWidth / 2, -v.videoHeight / 2);

      if (els.shutter) {
        els.shutter.classList.remove("active");
        void els.shutter.offsetWidth;
        els.shutter.classList.add("active");
      }

      c.toBlob((blob) => {
        if (!blob) return;
        const url = URL.createObjectURL(blob);
        const a = document.createElement("a");
        const stamp = H.formatDuration(v.currentTime || 0).replace(/:/g, "-");
        const safeName = (state.currentItem.title || "frame").replace(/[^a-zA-Z0-9_-]+/g, "_").slice(0, 48);
        a.href = url;
        a.download = `${safeName}_${stamp}.png`;
        document.body.appendChild(a);
        a.click();
        a.remove();
        setTimeout(() => URL.revokeObjectURL(url), 4000);
        showFlash("ic-camera", `Kare Yakalandı (${stamp})`);
      }, "image/png");
    } catch (_) {
      if (showToastFn) showToastFn("Ekran görüntüsü alınamadı.", "error");
    }
  }

  // ===== Sleep Timer =====
  function setSleepTimer(mode) {
    clearInterval(state.sleepInterval);
    state.sleepMode = mode;
    state.sleepEndAt = 0;

    if (els.sleepPresets) {
      for (const b of els.sleepPresets.querySelectorAll("[data-sleep]")) {
        b.classList.toggle("active", b.dataset.sleep === mode);
      }
    }

    if (mode === "0") {
      if (els.sleepBadge) els.sleepBadge.classList.add("hidden");
      return;
    }

    if (mode === "end") {
      if (els.sleepBadge) {
        els.sleepBadge.textContent = "Uyku: Bitişte";
        els.sleepBadge.classList.remove("hidden");
      }
      showFlash("ic-moon", "Uyku: Video Bitince");
      return;
    }

    const mins = parseInt(mode, 10);
    if (!mins) return;
    state.sleepEndAt = Date.now() + mins * 60 * 1000;
    const updateChip = () => {
      const rem = Math.max(0, Math.ceil((state.sleepEndAt - Date.now()) / 1000));
      if (els.sleepBadge) {
        els.sleepBadge.textContent = `Uyku ${H.formatDuration(rem)}`;
        els.sleepBadge.classList.remove("hidden");
      }
      if (rem <= 5 && rem > 0 && els.video && !els.video.paused) {
        els.video.volume = Math.max(0.05, state.lastVolume * (rem / 5));
      }
      if (rem <= 0) {
        clearInterval(state.sleepInterval);
        if (els.video) {
          els.video.pause();
          els.video.volume = state.lastVolume;
        }
        setSleepTimer("0");
        showFlash("ic-moon", "Uyku Zamanlayıcı Durdurdu");
      }
    };
    updateChip();
    state.sleepInterval = setInterval(updateChip, 1000);
    showFlash("ic-moon", `Uyku: ${mins} dk`);
  }

  // ===== Speed Dial =====
  function setPlaybackRate(rate) {
    const clamped = Math.min(4, Math.max(0.25, Math.round(rate * 20) / 20));
    els.video.playbackRate = clamped;
    if ("preservesPitch" in els.video) els.video.preservesPitch = state.preservePitch;
    if (els.speedBtn) els.speedBtn.textContent = `${clamped % 1 === 0 ? clamped : clamped.toFixed(2).replace(/0$/, "")}x`;
    if (els.speedReadout) els.speedReadout.textContent = `${clamped.toFixed(2)}x`;
    if (els.speedSlider) els.speedSlider.value = String(clamped);
    if (els.speedChips) {
      for (const b of els.speedChips.querySelectorAll("[data-speed]")) {
        b.classList.toggle("active", Math.abs(parseFloat(b.dataset.speed) - clamped) < 0.01);
      }
    }
  }

  function toggleSpeedPopover(force) {
    state.speedPopOpen = typeof force === "boolean" ? force : !state.speedPopOpen;
    if (els.speedPopover) els.speedPopover.classList.toggle("hidden", !state.speedPopOpen);
    if (els.speedBtn) els.speedBtn.setAttribute("aria-expanded", String(state.speedPopOpen));
    showControls(state.speedPopOpen);
  }

  // ===== Mini Player Mode =====
  function toggleMiniMode(force) {
    if (!state.isOpen || !els) return;
    if (document.fullscreenElement === els.shell) {
      document.exitFullscreen().catch(() => {});
    }
    state.isMini = typeof force === "boolean" ? force : !state.isMini;
    els.overlay.classList.toggle("is-mini", state.isMini);
    document.body.classList.toggle("player-open", !state.isMini);
    if (els.miniBtn) els.miniBtn.classList.toggle("active", state.isMini);
    if (state.isMini) {
      toggleDrawer(false);
      toggleHud(false);
      toggleSpeedPopover(false);
      els.overlay.style.left = "";
      els.overlay.style.top = "";
      els.overlay.style.right = "20px";
      els.overlay.style.bottom = "20px";
      showControls(true);
    } else {
      els.overlay.style.left = "";
      els.overlay.style.top = "";
      els.overlay.style.right = "";
      els.overlay.style.bottom = "";
      showControls(false);
    }
  }

  // ===== Studio Drawer & Tabs =====
  function switchStudioTab(tabName) {
    state.drawerTab = tabName;
    if (els.studioTabs) {
      for (const b of els.studioTabs.querySelectorAll("[data-studio-tab]")) {
        const active = b.dataset.studioTab === tabName;
        b.classList.toggle("active", active);
        b.setAttribute("aria-selected", String(active));
      }
    }
    if (els.playlistPanel) {
      for (const pane of els.playlistPanel.querySelectorAll("[data-studio-pane]")) {
        pane.classList.toggle("hidden", pane.dataset.studioPane !== tabName);
      }
    }
    if (tabName === "queue") renderPlaylistPanel();
    if (tabName === "markers") {
      renderBookmarks();
      renderChapters();
      updateAbUi();
    }
    if (tabName === "subs") renderSubtitleTracksList();
  }

  function toggleDrawer(force, targetTab) {
    if (!els || !els.playlistPanel) return;
    if (state.isMini) toggleMiniMode(false);
    if (targetTab && state.drawerOpen && state.drawerTab !== targetTab) {
      switchStudioTab(targetTab);
      return;
    }
    state.drawerOpen = typeof force === "boolean" ? force : !state.drawerOpen;
    if (targetTab && state.drawerOpen) switchStudioTab(targetTab);
    els.playlistPanel.classList.toggle("open", state.drawerOpen);
    els.playlistToggleBtn.classList.toggle("active", state.drawerOpen);
    els.playlistToggleBtn.setAttribute("aria-expanded", String(state.drawerOpen));
    showControls(state.drawerOpen);
  }

  // ===== Core Playback Controls =====
  function saveCurrentPosition() {
    if (!state.currentItem || !els || !els.video) return;
    const t = els.video.currentTime;
    const d = els.video.duration;
    if (typeof t === "number" && isFinite(t)) {
      H.setPlaybackPos(itemPosKey(state.currentItem), t, d);
    }
  }

  function updatePlayIcons() {
    if (!els || !els.video) return;
    const paused = els.video.paused;
    els.playBtn.replaceChildren(H.createIcon(paused ? "ic-play" : "ic-pause"));
    els.playBtn.setAttribute("aria-label", paused ? "Oynat" : "Duraklat");
    els.playBtn.title = paused ? "Oynat (Space / K)" : "Duraklat (Space / K)";
  }

  function updateVolumeUi() {
    if (!els || !els.video) return;
    const muted = els.video.muted || els.video.volume === 0;
    els.muteBtn.replaceChildren(H.createIcon(muted ? "ic-volume-mute" : "ic-volume"));
    els.muteBtn.setAttribute("aria-label", muted ? "Sesi aç" : "Sesi kapat");
    els.volume.value = String(muted ? 0 : Math.round(els.video.volume * 100));
    const effective = muted ? 0 : Math.round(els.video.volume * state.boostPct);
    if (els.volPct) {
      els.volPct.textContent = `${effective}%`;
      els.volPct.classList.toggle("boosted", effective > 100);
    }
  }

  function updateSeekUi() {
    if (!els || !els.video) return;
    const dur = els.video.duration;
    const cur = els.video.currentTime || 0;
    els.timeCurrent.textContent = H.formatDuration(cur) || "00:00";
    if (isFinite(dur) && dur > 0) {
      els.timeTotal.textContent = state.showRemaining
        ? `-${H.formatDuration(Math.max(0, dur - cur))}`
        : H.formatDuration(dur);
    } else {
      els.timeTotal.textContent = "--:--";
    }

    const pct = isFinite(dur) && dur > 0 ? Math.min(100, Math.max(0, (cur / dur) * 100)) : 0;
    els.seekFill.style.width = `${pct}%`;
    els.seekThumb.style.left = `${pct}%`;
    els.seek.setAttribute("aria-valuenow", String(Math.round(pct)));

    if (isFinite(dur) && dur > 0 && els.video.buffered && els.video.buffered.length > 0) {
      let bufEnd = 0;
      for (let i = 0; i < els.video.buffered.length; i++) {
        if (els.video.buffered.start(i) <= cur + 0.5) {
          bufEnd = Math.max(bufEnd, els.video.buffered.end(i));
        }
      }
      els.seekBuffered.style.width = `${Math.min(100, (bufEnd / dur) * 100)}%`;
    } else {
      els.seekBuffered.style.width = "0%";
    }
  }

  function updateNavButtons() {
    if (!els) return;
    const hasMulti = state.playlist.length > 1;
    els.prevBtn.disabled = !hasMulti;
    els.nextBtn.disabled = !hasMulti;
  }

  function updateRepeatUi() {
    if (!els || !els.loopBtn) return;
    els.video.loop = state.repeatMode === "one";
    els.loopBtn.classList.toggle("active", state.repeatMode !== "off");
    els.loopBtn.setAttribute("aria-pressed", String(state.repeatMode !== "off"));
    const labels = { off: "Tekrar: Kapalı", all: "Tekrar: Tüm Liste", one: "Tekrar: Tek Parça" };
    els.loopBtn.title = labels[state.repeatMode];
  }

  function cycleRepeatMode() {
    const order = ["off", "all", "one"];
    state.repeatMode = order[(order.indexOf(state.repeatMode) + 1) % order.length];
    updateRepeatUi();
    const names = { off: "Tekrar Kapalı", all: "Listeyi Tekrarla", one: "Tek Parça Döngü" };
    showFlash("ic-repeat", names[state.repeatMode]);
  }

  function loadItemAtIndex(idx) {
    if (idx < 0 || idx >= state.playlist.length) return;
    saveCurrentPosition();
    hideResumePrompt();
    clearFormatError();
    clearAbLoop();
    stopVisualizer();
    stopAmbilight();

    const item = state.playlist[idx];
    state.currentIndex = idx;
    state.currentItem = item;
    state.lastPreviewBucket = -1;

    els.title.textContent = item.title;
    els.badge.textContent = item.ext || (item.isAudio ? "SES" : "VİDEO");
    if (els.extBtn) els.extBtn.classList.toggle("hidden", Boolean(item.isLocal));

    const isAudio = item.isAudio;
    els.audioStage.classList.toggle("hidden", !isAudio);
    els.video.classList.toggle("is-audio-hidden", isAudio);
    if (els.ambilight) els.ambilight.classList.toggle("off", isAudio || !state.ambilightOn);

    if (isAudio) {
      els.audioTitle.textContent = item.title;
      els.audioSub.textContent = [item.ext, item.size ? H.formatBytes(item.size) : null].filter(Boolean).join(" • ");
      ensureAudioContext();
    }

    const canPip = Boolean(document.pictureInPictureEnabled) && !isAudio;
    els.pipBtn.classList.toggle("hidden", !canPip);

    els.seekFill.style.width = "0%";
    els.seekBuffered.style.width = "0%";
    els.seekThumb.style.left = "0%";
    els.timeCurrent.textContent = "00:00";
    els.timeTotal.textContent = item.duration ? H.formatDuration(item.duration) : "--:--";

    updateNavButtons();
    renderPlaylistPanel();
    renderBookmarks();

    const mediaUrl = item.isLocal ? item.url : `/media/${encodeURIComponent(item.id)}`;
    const mime = item.mime;
    const canPlay = mime ? els.video.canPlayType(mime) : "maybe";
    const knownLoose = item.ext === "MKV" || item.ext === "MOV";

    els.video.src = mediaUrl;
    els.video.load();
    setPlaybackRate(els.video.playbackRate || 1);
    applyVideoTransformAndFilter();

    if (canPlay === "" && !knownLoose) {
      showFormatError();
      return;
    }

    const saved = H.getPlaybackPos(itemPosKey(item));
    if (saved >= 5) showResumePrompt(saved);

    fetchItemMeta(item);

    const playPromise = els.video.play();
    if (playPromise && typeof playPromise.catch === "function") {
      playPromise.catch((err) => {
        if (err && err.name === "NotSupportedError") {
          showFormatError();
        } else {
          updatePlayIcons();
          showControls(true);
        }
      });
    }
    showControls(false);
  }

  function openById(id) {
    if (!els) return;
    const idx = state.playlist.findIndex((x) => x.id === id || (x.altIds && x.altIds.has(id)));
    if (idx < 0) return;

    state.prevFocus = document.activeElement;
    state.isOpen = true;
    if (state.isMini) toggleMiniMode(false);
    els.overlay.classList.remove("hidden");
    document.body.classList.add("player-open");
    loadItemAtIndex(idx);
    els.closeBtn.focus();
  }

  function openLatest() {
    if (state.playlist.length === 0) {
      if (showToastFn) showToastFn("Oynatılacak tamamlanmış medya bulunamadı.", "info");
      return;
    }
    openById(state.playlist[0].id);
  }

  function close() {
    if (!state.isOpen || !els) return;
    saveCurrentPosition();
    hideResumePrompt();
    clearAbLoop();
    stopVisualizer();
    stopAmbilight();
    toggleHud(false);
    toggleSpeedPopover(false);
    setSleepTimer("0");
    clearTimeout(state.hideTimer);
    clearTimeout(state.clickTimer);
    clearTimeout(state.previewTimer);

    if (document.fullscreenElement === els.shell) document.exitFullscreen().catch(() => {});
    if (document.pictureInPictureElement === els.video) document.exitPictureInPicture().catch(() => {});

    els.video.pause();
    els.video.removeAttribute("src");
    els.video.load();

    state.isOpen = false;
    state.isMini = false;
    state.keysOpen = false;
    state.currentItem = null;
    state.currentIndex = -1;
    els.overlay.classList.remove("is-mini");
    els.overlay.style.left = "";
    els.overlay.style.top = "";
    els.overlay.style.right = "";
    els.overlay.style.bottom = "";
    els.overlay.classList.add("hidden");
    if (els.keysModal) els.keysModal.classList.add("hidden");
    document.body.classList.remove("player-open");

    if (els.libraryGrid) {
      renderLibraryHero();
      renderLibraryGrid();
    }
    if (state.prevFocus && typeof state.prevFocus.focus === "function") state.prevFocus.focus();
  }

  function togglePlay() {
    if (!els || !els.video || state.hasError) return;
    if (state.currentItem && state.currentItem.isAudio) ensureAudioContext();
    if (els.video.paused) {
      els.video.play().catch((err) => {
        if (err && err.name === "NotSupportedError") showFormatError();
      });
      showFlash("ic-play", "");
    } else {
      els.video.pause();
      showFlash("ic-pause", "");
    }
  }

  function seekBy(deltaSec) {
    if (!els || !els.video || state.hasError) return;
    const dur = els.video.duration;
    if (!isFinite(dur) || dur <= 0) return;
    els.video.currentTime = Math.min(dur, Math.max(0, (els.video.currentTime || 0) + deltaSec));
    hideResumePrompt();
    updateSeekUi();
    renderCurrentSubtitle();
    showFlash(deltaSec < 0 ? "ic-skip-back" : "ic-skip-fwd", `${deltaSec > 0 ? "+" : ""}${deltaSec} sn`);
    showControls(false);
  }

  function stepFrame(dir) {
    if (!els || !els.video || state.hasError) return;
    const dur = els.video.duration;
    if (!isFinite(dur) || dur <= 0) return;
    if (!els.video.paused) els.video.pause();
    const fps = (state.currentMeta && state.currentMeta.fps && state.currentMeta.fps > 10) ? state.currentMeta.fps : 30;
    const step = 1 / fps;
    els.video.currentTime = Math.min(dur, Math.max(0, (els.video.currentTime || 0) + dir * step));
    updateSeekUi();
    renderCurrentSubtitle();
    showFlash(dir < 0 ? "ic-step-back" : "ic-step-fwd", dir < 0 ? "-1 Kare" : "+1 Kare");
  }

  function stepVolume(delta) {
    if (!els || !els.video) return;
    els.video.muted = false;
    const next = Math.min(1, Math.max(0, Math.round((els.video.volume + delta) * 20) / 20));
    els.video.volume = next;
    if (next > 0) {
      state.lastVolume = next;
      saveStudioPrefs();
    }
    updateVolumeUi();
    showFlash(next === 0 ? "ic-volume-mute" : "ic-volume", `${Math.round(next * state.boostPct)}%`);
    showControls(false);
  }

  function toggleMute() {
    if (!els || !els.video) return;
    if (els.video.muted || els.video.volume === 0) {
      els.video.muted = false;
      if (els.video.volume === 0) els.video.volume = state.lastVolume || 0.8;
    } else {
      state.lastVolume = els.video.volume;
      els.video.muted = true;
    }
    updateVolumeUi();
    showFlash(els.video.muted ? "ic-volume-mute" : "ic-volume", els.video.muted ? "Sessiz" : `${Math.round(els.video.volume * state.boostPct)}%`);
  }

  function toggleFullscreen() {
    if (!els || !els.shell) return;
    if (state.isMini) toggleMiniMode(false);
    if (document.fullscreenElement === els.shell) {
      document.exitFullscreen().catch(() => {});
    } else if (els.shell.requestFullscreen) {
      els.shell.requestFullscreen().catch(() => {});
    }
  }

  async function togglePip() {
    if (!els || !els.video || !document.pictureInPictureEnabled) return;
    try {
      if (document.pictureInPictureElement === els.video) await document.exitPictureInPicture();
      else await els.video.requestPictureInPicture();
    } catch (_) {
      if (showToastFn) showToastFn("Pencere içinde pencere başlatılamadı.", "warning");
    }
  }

  function playPrev() {
    if (state.playlist.length < 2) return;
    const nextIdx = (state.currentIndex - 1 + state.playlist.length) % state.playlist.length;
    loadItemAtIndex(nextIdx);
  }

  function playNext() {
    if (state.playlist.length < 2) return;
    let nextIdx;
    if (state.shuffle) {
      do {
        nextIdx = Math.floor(Math.random() * state.playlist.length);
      } while (nextIdx === state.currentIndex && state.playlist.length > 1);
    } else {
      nextIdx = (state.currentIndex + 1) % state.playlist.length;
    }
    loadItemAtIndex(nextIdx);
  }

  function seekFromPointer(clientX) {
    const rect = els.seek.getBoundingClientRect();
    if (rect.width <= 0) return 0;
    return Math.min(1, Math.max(0, (clientX - rect.left) / rect.width));
  }

  function updateSeekPreview(ratio, dur) {
    const sec = ratio * dur;
    els.seekTooltipTime.textContent = H.formatDuration(sec);
    const chap = findChapterAt(sec);
    if (els.seekTooltipChap) {
      els.seekTooltipChap.textContent = chap;
      els.seekTooltipChap.classList.toggle("hidden", !chap);
    }

    // Clamp tooltip horizontally so preview image doesn't clip off edges
    const clampedPct = Math.min(92, Math.max(8, ratio * 100));
    els.seekTooltip.style.left = `${clampedPct}%`;
    els.seekTooltip.classList.remove("hidden");

    if (!state.currentItem || state.currentItem.isAudio || state.currentItem.isLocal) {
      if (els.seekPreviewWrap) els.seekPreviewWrap.classList.add("hidden");
      return;
    }

    const bucket = Math.max(0, Math.round(sec));
    if (bucket === state.lastPreviewBucket) return;
    clearTimeout(state.previewTimer);
    state.previewTimer = setTimeout(() => {
      if (!state.currentItem || state.currentItem.isAudio || state.currentItem.isLocal) return;
      state.lastPreviewBucket = bucket;
      const url = getServerThumbUrl(state.currentItem, bucket, 220);
      if (url && els.seekPreviewImg && els.seekPreviewWrap) {
        els.seekPreviewImg.onload = () => els.seekPreviewWrap.classList.remove("hidden");
        els.seekPreviewImg.onerror = () => els.seekPreviewWrap.classList.add("hidden");
        els.seekPreviewImg.src = url;
      }
    }, 95);
  }

  function bindEvents() {
    const v = els.video;
    v.volume = state.lastVolume;
    updateVolumeUi();
    updateRepeatUi();
    applySubtitleStyle();

    if (els.ambilightBtn) {
      els.ambilightBtn.classList.toggle("active", state.ambilightOn);
      els.ambilightBtn.setAttribute("aria-pressed", String(state.ambilightOn));
    }

    v.addEventListener("play", () => {
      updatePlayIcons();
      if (state.currentItem && state.currentItem.isAudio) startVisualizer();
      else startAmbilight();
      showControls(false);
    });

    v.addEventListener("pause", () => {
      updatePlayIcons();
      saveCurrentPosition();
      stopVisualizer();
      stopAmbilight();
      if (state.currentItem && state.currentItem.isAudio) startVisualizer();
      showControls(true);
    });

    v.addEventListener("loadedmetadata", () => {
      const dur = v.duration;
      if (state.currentItem && isFinite(dur) && dur > 0) {
        state.currentItem.duration = Math.round(dur);
        H.setMediaDuration(state.currentItem.posKey, dur);
        if (state.pendingResumeSec > 0 && state.pendingResumeSec >= dur - 4) {
          hideResumePrompt();
          H.clearPlaybackPos(state.currentItem.posKey);
        }
        renderPlaylistPanel();
        renderChapters();
        renderBookmarks();
      }
      updateTechPill();
      updateSeekUi();
    });

    v.addEventListener("loadeddata", () => {
      if (state.currentItem && !state.currentItem.isAudio && v.videoWidth === 0 && v.videoHeight === 0) {
        v.pause();
        showFormatError();
        return;
      }
      if (state.currentItem && !state.currentItem.isAudio) startAmbilight();
      updateTechPill();
    });

    v.addEventListener("error", () => {
      if (!state.isOpen || !state.currentItem) return;
      showFormatError();
    });

    v.addEventListener("timeupdate", () => {
      // A-B Loop enforcement
      if (state.abA !== null && state.abB !== null && state.abB > state.abA && v.currentTime >= state.abB) {
        v.currentTime = state.abA;
      }
      if (!state.isScrubbing) updateSeekUi();
      renderCurrentSubtitle();
      const now = Date.now();
      if (now - state.lastSavedPosAt > 2500) {
        state.lastSavedPosAt = now;
        saveCurrentPosition();
      }
    });

    v.addEventListener("progress", updateSeekUi);

    v.addEventListener("ended", () => {
      if (state.currentItem) H.clearPlaybackPos(state.currentItem.posKey);
      if (state.sleepMode === "end") {
        setSleepTimer("0");
        showFlash("ic-moon", "Uyku Zamanlayıcı Durdurdu");
        updatePlayIcons();
        showControls(true);
        return;
      }
      if (state.repeatMode === "one") {
        v.currentTime = 0;
        v.play().catch(() => {});
        return;
      }
      if (state.playlist.length > 1 && (state.repeatMode === "all" || state.shuffle || state.currentIndex < state.playlist.length - 1)) {
        playNext();
      } else {
        updatePlayIcons();
        showControls(true);
      }
    });

    // Stage single click = play/pause, dblclick = left/right ±10s or center fullscreen
    els.stage.addEventListener("click", (e) => {
      if (e.target.closest("button, input, select, .player-error-panel, .player-resume-bar, .player-hud, .player-ab-banner, .player-keys-modal, .audio-obs-modebar")) return;
      if (state.speedPopOpen) toggleSpeedPopover(false);
      clearTimeout(state.clickTimer);
      state.clickTimer = setTimeout(() => togglePlay(), 190);
    });

    els.stage.addEventListener("dblclick", (e) => {
      if (e.target.closest("button, input, select, .player-error-panel, .player-resume-bar, .player-hud, .player-ab-banner, .player-keys-modal, .audio-obs-modebar")) return;
      clearTimeout(state.clickTimer);
      const rect = els.stage.getBoundingClientRect();
      const relX = (e.clientX - rect.left) / Math.max(1, rect.width);
      if (!state.isMini && relX < 0.28) seekBy(-10);
      else if (!state.isMini && relX > 0.72) seekBy(10);
      else toggleFullscreen();
    });

    // Drag & drop .srt / .vtt or media onto player stage
    els.stage.addEventListener("dragover", (e) => {
      e.preventDefault();
    });
    els.stage.addEventListener("drop", (e) => {
      e.preventDefault();
      e.stopPropagation();
      const files = e.dataTransfer && e.dataTransfer.files;
      if (!files || files.length === 0) return;
      const first = files[0];
      const ext = H.extractExtension(first.name);
      if (ext === "srt" || ext === "vtt") {
        loadLocalSubtitleFile(first);
      } else {
        addLocalFiles(files, true);
      }
    });

    // Mouse wheel volume on stage (when not over drawer)
    els.stage.addEventListener(
      "wheel",
      (e) => {
        if (!state.isOpen || state.isMini) return;
        e.preventDefault();
        stepVolume(e.deltaY < 0 ? 0.05 : -0.05);
      },
      { passive: false }
    );

    // Mini-player dragging by topbar
    els.topbar.addEventListener("pointerdown", (e) => {
      if (!state.isMini || e.target.closest("button")) return;
      const rect = els.overlay.getBoundingClientRect();
      state.miniDrag = { dx: e.clientX - rect.left, dy: e.clientY - rect.top };
      els.topbar.setPointerCapture(e.pointerId);
    });
    els.topbar.addEventListener("pointermove", (e) => {
      if (!state.miniDrag || !state.isMini) return;
      const x = Math.min(window.innerWidth - 120, Math.max(8, e.clientX - state.miniDrag.dx));
      const y = Math.min(window.innerHeight - 80, Math.max(8, e.clientY - state.miniDrag.dy));
      els.overlay.style.left = `${x}px`;
      els.overlay.style.top = `${y}px`;
      els.overlay.style.right = "auto";
      els.overlay.style.bottom = "auto";
    });
    els.topbar.addEventListener("pointerup", () => {
      state.miniDrag = null;
    });

    els.shell.addEventListener("pointermove", () => showControls(false));
    els.controls.addEventListener("pointerenter", () => showControls(true));
    els.controls.addEventListener("pointerleave", () => showControls(false));

    // Seek bar scrubbing + frame thumbnail tooltip
    els.seek.addEventListener("pointermove", (e) => {
      const ratio = seekFromPointer(e.clientX);
      const dur = v.duration;
      if (isFinite(dur) && dur > 0) {
        updateSeekPreview(ratio, dur);
      }
      if (state.isScrubbing && isFinite(dur) && dur > 0) {
        v.currentTime = ratio * dur;
        updateSeekUi();
        renderCurrentSubtitle();
      }
    });

    els.seek.addEventListener("pointerleave", () => {
      if (!state.isScrubbing) els.seekTooltip.classList.add("hidden");
    });

    els.seek.addEventListener("pointerdown", (e) => {
      if (e.button !== 0 || e.target.closest(".seek-bm-pin")) return;
      state.isScrubbing = true;
      els.seek.setPointerCapture(e.pointerId);
      const ratio = seekFromPointer(e.clientX);
      if (isFinite(v.duration) && v.duration > 0) {
        v.currentTime = ratio * v.duration;
        hideResumePrompt();
        updateSeekUi();
        renderCurrentSubtitle();
      }
    });

    els.seek.addEventListener("pointerup", (e) => {
      if (!state.isScrubbing) return;
      state.isScrubbing = false;
      try { els.seek.releasePointerCapture(e.pointerId); } catch (_) {}
      els.seekTooltip.classList.add("hidden");
      saveCurrentPosition();
    });

    // Transport buttons
    els.playBtn.addEventListener("click", togglePlay);
    els.prevBtn.addEventListener("click", playPrev);
    els.nextBtn.addEventListener("click", playNext);
    if (els.stepBackBtn) els.stepBackBtn.addEventListener("click", () => stepFrame(-1));
    if (els.stepFwdBtn) els.stepFwdBtn.addEventListener("click", () => stepFrame(1));
    if (els.timeToggle) {
      els.timeToggle.addEventListener("click", () => {
        state.showRemaining = !state.showRemaining;
        updateSeekUi();
      });
    }
    if (els.quickBmBtn) els.quickBmBtn.addEventListener("click", addCurrentBookmark);
    if (els.quickAbBtn) {
      els.quickAbBtn.addEventListener("click", () => {
        if (state.abA === null) setAbPoint("A");
        else if (state.abB === null) setAbPoint("B");
        else clearAbLoop();
      });
    }

    // Volume
    els.muteBtn.addEventListener("click", toggleMute);
    els.volume.addEventListener("input", () => {
      const val = Math.min(1, Math.max(0, Number(els.volume.value) / 100));
      v.muted = val === 0;
      v.volume = val;
      if (val > 0) {
        state.lastVolume = val;
        saveStudioPrefs();
      }
      updateVolumeUi();
    });

    // Speed Dial
    if (els.speedBtn) els.speedBtn.addEventListener("click", (e) => { e.stopPropagation(); toggleSpeedPopover(); });
    if (els.speedSlider) els.speedSlider.addEventListener("input", () => setPlaybackRate(parseFloat(els.speedSlider.value)));
    if (els.speedChips) {
      els.speedChips.addEventListener("click", (e) => {
        const b = e.target.closest("[data-speed]");
        if (!b) return;
        setPlaybackRate(parseFloat(b.dataset.speed));
      });
    }

    // Topbar & Right bar buttons
    if (els.ambilightBtn) els.ambilightBtn.addEventListener("click", toggleAmbilight);
    if (els.snapshotBtn) els.snapshotBtn.addEventListener("click", takeSnapshot);
    if (els.infoBtn) els.infoBtn.addEventListener("click", () => toggleHud());
    if (els.hudClose) els.hudClose.addEventListener("click", () => toggleHud(false));
    if (els.miniBtn) els.miniBtn.addEventListener("click", () => toggleMiniMode());
    if (els.keysBtn) {
      els.keysBtn.addEventListener("click", () => {
        state.keysOpen = !state.keysOpen;
        if (els.keysModal) els.keysModal.classList.toggle("hidden", !state.keysOpen);
      });
    }
    if (els.keysClose) {
      els.keysClose.addEventListener("click", () => {
        state.keysOpen = false;
        if (els.keysModal) els.keysModal.classList.add("hidden");
      });
    }

    if (els.ccBtn) els.ccBtn.addEventListener("click", () => toggleDrawer(true, "subs"));
    if (els.eqBtn) els.eqBtn.addEventListener("click", () => toggleDrawer(true, "audio"));
    if (els.vlabBtn) els.vlabBtn.addEventListener("click", () => toggleDrawer(true, "video"));
    els.loopBtn.addEventListener("click", cycleRepeatMode);
    els.pipBtn.addEventListener("click", togglePip);
    els.fsBtn.addEventListener("click", toggleFullscreen);
    els.playlistToggleBtn.addEventListener("click", () => toggleDrawer());
    els.playlistCloseBtn.addEventListener("click", () => toggleDrawer(false));
    els.closeBtn.addEventListener("click", close);

    els.extBtn.addEventListener("click", () => { if (state.currentItem && !state.currentItem.isLocal) openInExternalApp(state.currentItem.id); });
    els.errorOpenExtBtn.addEventListener("click", () => { if (state.currentItem && !state.currentItem.isLocal) openInExternalApp(state.currentItem.id); });

    els.resumeYesBtn.addEventListener("click", () => {
      if (state.pendingResumeSec > 0) {
        v.currentTime = state.pendingResumeSec;
        updateSeekUi();
      }
      hideResumePrompt();
    });
    els.resumeNoBtn.addEventListener("click", () => {
      if (state.currentItem) H.clearPlaybackPos(state.currentItem.posKey);
      v.currentTime = 0;
      hideResumePrompt();
    });

    // Visualizer mode switcher
    if (els.vizModes) {
      els.vizModes.addEventListener("click", (e) => {
        const b = e.target.closest("[data-viz]");
        if (b) setVizMode(b.dataset.viz);
      });
    }

    // Studio Drawer tabs
    if (els.studioTabs) {
      els.studioTabs.addEventListener("click", (e) => {
        const b = e.target.closest("[data-studio-tab]");
        if (b) switchStudioTab(b.dataset.studioTab);
      });
    }

    // Queue controls
    if (els.shuffleBtn) {
      els.shuffleBtn.addEventListener("click", () => {
        state.shuffle = !state.shuffle;
        els.shuffleBtn.classList.toggle("active", state.shuffle);
        els.shuffleBtn.setAttribute("aria-pressed", String(state.shuffle));
        showFlash("ic-shuffle", state.shuffle ? "Karışık Açık" : "Karışık Kapalı");
      });
    }
    if (els.addLocalBtn) els.addLocalBtn.addEventListener("click", () => els.localFileInput && els.localFileInput.click());
    if (els.queueSearch) {
      els.queueSearch.addEventListener("input", () => {
        state.queueSearch = els.queueSearch.value;
        renderPlaylistPanel();
      });
    }

    // Audio Studio events
    if (els.eqPresets) {
      els.eqPresets.addEventListener("click", (e) => {
        const b = e.target.closest("[data-eq]");
        if (b) applyEqPreset(b.dataset.eq);
      });
    }
    if (els.eqBank) {
      els.eqBank.addEventListener("input", (e) => {
        const s = e.target.closest("[data-eq-band]");
        if (!s) return;
        applyEqBand(parseInt(s.dataset.eqBand, 10), parseFloat(s.value));
        if (els.eqPresets) for (const b of els.eqPresets.querySelectorAll("[data-eq]")) b.classList.remove("active");
        updateStudioBadges();
      });
    }
    if (els.eqReset) els.eqReset.addEventListener("click", resetAudioStudio);
    if (els.boostSlider) els.boostSlider.addEventListener("input", () => applyBoost(parseInt(els.boostSlider.value, 10)));
    if (els.panSlider) els.panSlider.addEventListener("input", () => applyPan(parseFloat(els.panSlider.value)));
    if (els.compressorToggle) {
      els.compressorToggle.addEventListener("change", () => {
        state.compressorOn = els.compressorToggle.checked;
        if (state.compressorOn) ensureAudioContext();
        applyCompressorParams();
        updateStudioBadges();
      });
    }
    if (els.pitchToggle) {
      els.pitchToggle.addEventListener("change", () => {
        state.preservePitch = els.pitchToggle.checked;
        if ("preservesPitch" in els.video) els.video.preservesPitch = state.preservePitch;
      });
    }
    if (els.sleepPresets) {
      els.sleepPresets.addEventListener("click", (e) => {
        const b = e.target.closest("[data-sleep]");
        if (b) setSleepTimer(b.dataset.sleep);
      });
    }

    // Video Lab events
    if (els.lookPresets) {
      els.lookPresets.addEventListener("click", (e) => {
        const b = e.target.closest("[data-look]");
        if (b) applyVideoLook(b.dataset.look);
      });
    }
    if (els.videoReset) els.videoReset.addEventListener("click", resetVideoLab);
    const bindVlab = (el, key, parseFn) => {
      if (!el) return;
      el.addEventListener("input", () => {
        state.vlab[key] = parseFn(el.value);
        applyVideoTransformAndFilter();
      });
    };
    bindVlab(els.vlabBright, "bright", Number);
    bindVlab(els.vlabContrast, "contrast", Number);
    bindVlab(els.vlabSat, "sat", Number);
    bindVlab(els.vlabHue, "hue", Number);
    bindVlab(els.vlabZoom, "zoom", parseFloat);

    if (els.aspectPresets) {
      els.aspectPresets.addEventListener("click", (e) => {
        const b = e.target.closest("[data-aspect]");
        if (!b) return;
        state.vlab.aspect = b.dataset.aspect;
        for (const x of els.aspectPresets.querySelectorAll("[data-aspect]")) x.classList.toggle("active", x === b);
        applyVideoTransformAndFilter();
      });
    }
    if (els.rotateBtn) {
      els.rotateBtn.addEventListener("click", () => {
        state.vlab.rotate = (state.vlab.rotate + 90) % 360;
        applyVideoTransformAndFilter();
      });
    }
    if (els.mirrorBtn) {
      els.mirrorBtn.addEventListener("click", () => {
        state.vlab.mirror = !state.vlab.mirror;
        applyVideoTransformAndFilter();
      });
    }

    // Subtitle events
    if (els.subLoadBtn && els.subFileInput) {
      els.subLoadBtn.addEventListener("click", () => els.subFileInput.click());
      els.subFileInput.addEventListener("change", () => {
        if (els.subFileInput.files && els.subFileInput.files[0]) {
          loadLocalSubtitleFile(els.subFileInput.files[0]);
          els.subFileInput.value = "";
        }
      });
    }
    const bindSub = (el, key, parseFn) => {
      if (!el) return;
      el.addEventListener("input", () => {
        state.subStyle[key] = parseFn(el.value);
        applySubtitleStyle();
        renderCurrentSubtitle();
      });
    };
    bindSub(els.subSizeSlider, "size", Number);
    bindSub(els.subPosSlider, "pos", Number);
    bindSub(els.subBgSlider, "bg", Number);
    bindSub(els.subOffsetSlider, "offset", parseFloat);

    // Markers & Clip events
    if (els.setABtn) els.setABtn.addEventListener("click", () => setAbPoint("A"));
    if (els.setBBtn) els.setBBtn.addEventListener("click", () => setAbPoint("B"));
    if (els.clearAbBtn) els.clearAbBtn.addEventListener("click", clearAbLoop);
    if (els.abClearQuick) els.abClearQuick.addEventListener("click", clearAbLoop);
    if (els.exportClipBtn) els.exportClipBtn.addEventListener("click", exportAbClip);
    if (els.abClipQuick) els.abClipQuick.addEventListener("click", exportAbClip);
    if (els.addBookmarkBtn) els.addBookmarkBtn.addEventListener("click", addCurrentBookmark);

    document.addEventListener("fullscreenchange", () => {
      const isFs = document.fullscreenElement === els.shell;
      els.shell.classList.toggle("is-fullscreen", isFs);
      els.fsBtn.replaceChildren(H.createIcon(isFs ? "ic-minimize" : "ic-maximize"));
      els.fsBtn.setAttribute("aria-label", isFs ? "Tam ekrandan çık" : "Tam ekran");
    });

    document.addEventListener("visibilitychange", () => {
      if (document.visibilityState === "hidden") {
        stopVisualizer();
        stopAmbilight();
      } else if (state.isOpen && state.currentItem) {
        if (state.currentItem.isAudio) startVisualizer();
        else startAmbilight();
      }
    });

    // Capture-phase keyboard shortcuts
    document.addEventListener(
      "keydown",
      (e) => {
        if (!state.isOpen || state.isMini) return;
        const tag = document.activeElement ? document.activeElement.tagName : "";
        if (tag === "INPUT" && document.activeElement.type !== "range") return;
        if (tag === "INPUT" && document.activeElement.type === "range" && (e.key === "ArrowLeft" || e.key === "ArrowRight")) return;
        if (tag === "SELECT" || tag === "TEXTAREA") return;

        const key = e.key.toLowerCase();
        if (e.key === "Escape") {
          e.preventDefault();
          e.stopPropagation();
          if (state.keysOpen) {
            state.keysOpen = false;
            if (els.keysModal) els.keysModal.classList.add("hidden");
          } else if (state.speedPopOpen) {
            toggleSpeedPopover(false);
          } else if (document.fullscreenElement === els.shell) {
            document.exitFullscreen().catch(() => {});
          } else {
            close();
          }
          return;
        }

        if (e.key === "?" || (e.shiftKey && e.key === "/")) {
          e.preventDefault();
          e.stopPropagation();
          state.keysOpen = !state.keysOpen;
          if (els.keysModal) els.keysModal.classList.toggle("hidden", !state.keysOpen);
          return;
        }

        if (/^[0-9]$/.test(e.key) && !e.ctrlKey && !e.altKey) {
          const dur = v.duration;
          if (isFinite(dur) && dur > 0) {
            e.preventDefault();
            e.stopPropagation();
            const pct = parseInt(e.key, 10) * 10;
            v.currentTime = (pct / 100) * dur;
            updateSeekUi();
            showFlash("ic-play", `%${pct}`);
          }
          return;
        }

        if (e.key === " " || key === "k") {
          e.preventDefault(); e.stopPropagation(); togglePlay();
        } else if (e.key === "ArrowLeft") {
          e.preventDefault(); e.stopPropagation(); seekBy(e.shiftKey ? -15 : -5);
        } else if (e.key === "ArrowRight") {
          e.preventDefault(); e.stopPropagation(); seekBy(e.shiftKey ? 15 : 5);
        } else if (key === "j") {
          e.preventDefault(); e.stopPropagation(); seekBy(-10);
        } else if (key === "l") {
          e.preventDefault(); e.stopPropagation(); seekBy(10);
        } else if (e.key === ",") {
          e.preventDefault(); e.stopPropagation(); stepFrame(-1);
        } else if (e.key === ".") {
          e.preventDefault(); e.stopPropagation(); stepFrame(1);
        } else if (e.key === "ArrowUp") {
          e.preventDefault(); e.stopPropagation(); stepVolume(0.05);
        } else if (e.key === "ArrowDown") {
          e.preventDefault(); e.stopPropagation(); stepVolume(-0.05);
        } else if (key === "f") {
          e.preventDefault(); e.stopPropagation(); toggleFullscreen();
        } else if (key === "m") {
          e.preventDefault(); e.stopPropagation(); toggleMute();
        } else if (key === "n") {
          e.preventDefault(); e.stopPropagation(); playNext();
        } else if (key === "p") {
          e.preventDefault(); e.stopPropagation(); playPrev();
        } else if (key === "b") {
          e.preventDefault(); e.stopPropagation(); addCurrentBookmark();
        } else if (key === "s") {
          e.preventDefault(); e.stopPropagation(); takeSnapshot();
        } else if (key === "g") {
          e.preventDefault(); e.stopPropagation(); toggleAmbilight();
        } else if (key === "d") {
          e.preventDefault(); e.stopPropagation(); toggleHud();
        } else if (key === "i") {
          e.preventDefault(); e.stopPropagation(); toggleMiniMode();
        } else if (key === "q") {
          e.preventDefault(); e.stopPropagation(); toggleDrawer();
        } else if (key === "c") {
          e.preventDefault(); e.stopPropagation();
          if (state.activeSubKey) {
            state.subEnabled = !state.subEnabled;
            renderCurrentSubtitle();
            updateStudioBadges();
            showFlash("ic-subtitles", state.subEnabled ? "Altyazı Açık" : "Altyazı Kapalı");
          } else {
            toggleDrawer(true, "subs");
          }
        } else if (e.key === "[") {
          e.preventDefault(); e.stopPropagation(); setAbPoint("A");
        } else if (e.key === "]") {
          e.preventDefault(); e.stopPropagation(); setAbPoint("B");
        } else if (e.key === "\\") {
          e.preventDefault(); e.stopPropagation(); clearAbLoop(); showFlash("ic-repeat", "A-B Temizlendi");
        } else if (e.key === "-" || e.key === "_") {
          e.preventDefault(); e.stopPropagation();
          setPlaybackRate((v.playbackRate || 1) - 0.25);
          showFlash("ic-bolt", `${v.playbackRate.toFixed(2)}x`);
        } else if (e.key === "=" || e.key === "+") {
          e.preventDefault(); e.stopPropagation();
          setPlaybackRate((v.playbackRate || 1) + 0.25);
          showFlash("ic-bolt", `${v.playbackRate.toFixed(2)}x`);
        }
      },
      true
    );

    // Library controls
    if (els.librarySearch) {
      els.librarySearch.addEventListener("input", () => {
        state.librarySearch = els.librarySearch.value;
        renderLibraryGrid();
      });
    }
    if (els.libraryFilters) {
      els.libraryFilters.addEventListener("click", (e) => {
        const btn = e.target.closest("[data-lib-filter]");
        if (!btn) return;
        state.libraryFilter = btn.dataset.libFilter;
        for (const b of els.libraryFilters.querySelectorAll("[data-lib-filter]")) {
          const active = b === btn;
          b.classList.toggle("active", active);
          b.setAttribute("aria-pressed", String(active));
        }
        renderLibraryGrid();
      });
    }
    if (els.librarySort) {
      els.librarySort.addEventListener("change", () => {
        state.librarySort = els.librarySort.value;
        renderLibraryGrid();
      });
    }
    if (els.libraryOpenLocalBtn && els.localFileInput) {
      els.libraryOpenLocalBtn.addEventListener("click", () => els.localFileInput.click());
      els.localFileInput.addEventListener("change", () => {
        if (els.localFileInput.files && els.localFileInput.files.length > 0) {
          addLocalFiles(els.localFileInput.files, true);
          els.localFileInput.value = "";
        }
      });
    }
  }

  function init(opts) {
    apiRequestFn = opts.apiRequest;
    showToastFn = opts.showToast;
    openInExplorerFn = opts.openInExplorer;
    els = queryEls();
    if (!els.overlay || !els.video) return;
    setVizMode(state.vizMode);
    bindEvents();
    renderLibraryHero();
  }

  window.VDMPlayer = {
    init,
    syncMedia: buildPlaylist,
    openById,
    openLatest,
    close,
    openInExternalApp,
    isOpen: () => state.isOpen && !state.isMini,
    getPlaylist: () => state.playlist,
  };
})();
