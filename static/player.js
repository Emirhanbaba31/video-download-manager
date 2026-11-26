(() => {
  "use strict";

  const H = window.VDMHelpers;
  const SVG_NS = "http://www.w3.org/2000/svg";
  const AUTO_HIDE_MS = 2500;

  let apiRequestFn = null;
  let showToastFn = null;
  let openInExplorerFn = null;

  const state = {
    isOpen: false,
    playlist: [],
    currentIndex: -1,
    currentItem: null,
    libraryFilter: "all",
    librarySearch: "",
    isScrubbing: false,
    controlsVisible: true,
    hideTimer: null,
    clickTimer: null,
    resumeTimer: null,
    lastSavedPosAt: 0,
    pendingResumeSec: 0,
    playlistOpen: false,
    hasError: false,
    prevFocus: null,
    lastVolume: 0.9,
  };

  // WebAudio visualizer (initialized lazily on user gesture only)
  const audio = {
    ctx: null,
    source: null,
    analyser: null,
    data: null,
    peaks: null,
    rafId: 0,
    failed: false,
  };

  let els = null;

  function queryEls() {
    return {
      overlay: document.getElementById("player-overlay"),
      shell: document.getElementById("player-shell"),
      stage: document.getElementById("player-stage"),
      video: document.getElementById("player-video"),
      audioStage: document.getElementById("player-audio-stage"),
      vizCanvas: document.getElementById("player-viz-canvas"),
      audioTitle: document.getElementById("player-audio-title"),
      audioSub: document.getElementById("player-audio-sub"),
      flash: document.getElementById("player-flash"),
      flashIcon: document.getElementById("player-flash-icon"),
      flashText: document.getElementById("player-flash-text"),
      title: document.getElementById("player-title"),
      badge: document.getElementById("player-format-badge"),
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
      seekFill: document.getElementById("player-seek-fill"),
      seekThumb: document.getElementById("player-seek-thumb"),
      seekTooltip: document.getElementById("player-seek-tooltip"),
      playBtn: document.getElementById("player-play-btn"),
      prevBtn: document.getElementById("player-prev-btn"),
      nextBtn: document.getElementById("player-next-btn"),
      timeCurrent: document.getElementById("player-time-current"),
      timeTotal: document.getElementById("player-time-total"),
      muteBtn: document.getElementById("player-mute-btn"),
      volume: document.getElementById("player-volume"),
      speed: document.getElementById("player-speed"),
      loopBtn: document.getElementById("player-loop-btn"),
      pipBtn: document.getElementById("player-pip-btn"),
      fsBtn: document.getElementById("player-fs-btn"),
      playlistPanel: document.getElementById("player-playlist-panel"),
      playlistList: document.getElementById("player-playlist-list"),
      playlistCount: document.getElementById("player-playlist-count"),
      playlistCloseBtn: document.getElementById("player-playlist-close"),
      libraryGrid: document.getElementById("library-grid"),
      librarySearch: document.getElementById("library-search"),
      libraryFilters: document.getElementById("library-filters"),
      tabLibraryCount: document.getElementById("tab-library-count"),
    };
  }

  function itemPosKey(item) {
    if (!item) return "";
    return H.normalizePathKey(item.path) || item.id || "";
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

    const list = Array.from(map.values());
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
      renderLibraryGrid();
    }
    if (state.isOpen && els && els.playlistList) {
      renderPlaylistPanel();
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

    add("rect", {
      x: "18",
      y: "14",
      width: "104",
      height: "64",
      rx: "10",
      fill: "currentColor",
      "fill-opacity": "0.07",
      stroke: "currentColor",
      "stroke-width": "1.6",
    });
    add("circle", {
      cx: "70",
      cy: "46",
      r: "16",
      fill: "currentColor",
      "fill-opacity": "0.12",
      stroke: "currentColor",
      "stroke-width": "1.6",
    });
    add("polygon", {
      points: "66,39 78,46 66,53",
      fill: "currentColor",
    });
    add("path", {
      d: "M28 66h18M94 66h18M28 26h8M104 26h8",
      stroke: "currentColor",
      "stroke-width": "1.5",
      "stroke-linecap": "round",
      opacity: "0.55",
    });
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

    if (items.length === 0) {
      const wrap = document.createElement("div");
      wrap.className = "empty-state library-empty";
      wrap.appendChild(buildLibraryEmptySvg());
      const title = document.createElement("h3");
      title.className = "empty-title";
      title.textContent =
        state.playlist.length === 0 ? "Medya kütüphanesi boş" : "Eşleşen medya bulunamadı";
      const sub = document.createElement("p");
      sub.className = "empty-sub";
      sub.textContent =
        state.playlist.length === 0
          ? "Tamamlanan video ve ses indirmeleriniz burada poster kartları olarak görünür ve tek tıkla oynatılır."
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
      const firstChar = (item.title || "V").trim().charAt(0).toUpperCase() || "V";
      initial.textContent = firstChar;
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

      if (item.thumb && !item.isAudio) {
        const img = document.createElement("img");
        img.className = "poster-img";
        img.src = item.thumb;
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
      visual.appendChild(topBadges);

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
      const metaParts = [
        item.isAudio ? "Ses" : "Video",
        item.size ? H.formatBytes(item.size) : null,
      ].filter(Boolean);
      metaText.textContent = metaParts.join(" • ");
      metaRow.appendChild(metaText);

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

    const frag = document.createDocumentFragment();
    state.playlist.forEach((item, idx) => {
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
      sub.textContent = [item.ext, item.size ? H.formatBytes(item.size) : null]
        .filter(Boolean)
        .join(" • ");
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
    if (!persist && state.isOpen && !els.video.paused && !state.playlistOpen && !state.hasError) {
      state.hideTimer = setTimeout(() => {
        if (
          state.isOpen &&
          !els.video.paused &&
          !state.isScrubbing &&
          !state.playlistOpen &&
          !state.hasError &&
          !els.controls.matches(":hover")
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
    if (els && els.errorPanel) {
      els.errorPanel.classList.remove("hidden");
    }
    showControls(true);
  }

  function clearFormatError() {
    state.hasError = false;
    if (els && els.errorPanel) {
      els.errorPanel.classList.add("hidden");
    }
  }

  function ensureAudioContext() {
    if (audio.failed || !els || !els.video) return false;
    try {
      const Ctx = window.AudioContext || window.webkitAudioContext;
      if (!Ctx) return false;
      if (!audio.ctx) {
        audio.ctx = new Ctx();
      }
      if (!audio.source) {
        audio.source = audio.ctx.createMediaElementSource(els.video);
        audio.analyser = audio.ctx.createAnalyser();
        audio.analyser.fftSize = 128;
        audio.analyser.smoothingTimeConstant = 0.8;
        audio.source.connect(audio.analyser);
        audio.analyser.connect(audio.ctx.destination);
        audio.data = new Uint8Array(audio.analyser.frequencyBinCount);
        audio.peaks = new Float32Array(audio.analyser.frequencyBinCount);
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

  function startVisualizer() {
    if (!state.isOpen || !state.currentItem || !state.currentItem.isAudio) return;
    if (!els || !els.vizCanvas) return;
    if (audio.rafId) return;

    const canvas = els.vizCanvas;
    const ctx = canvas.getContext("2d");
    if (!ctx) return;

    const reduced =
      window.matchMedia("(prefers-reduced-motion: reduce)").matches ||
      document.body.classList.contains("no-animations");

    const draw = () => {
      if (
        !state.isOpen ||
        !state.currentItem ||
        !state.currentItem.isAudio ||
        document.visibilityState === "hidden"
      ) {
        audio.rafId = 0;
        return;
      }

      const dpr = Math.min(window.devicePixelRatio || 1, 2);
      const rect = canvas.getBoundingClientRect();
      const w = Math.max(240, Math.floor(rect.width));
      const h = Math.max(120, Math.floor(rect.height));
      if (canvas.width !== Math.floor(w * dpr) || canvas.height !== Math.floor(h * dpr)) {
        canvas.width = Math.floor(w * dpr);
        canvas.height = Math.floor(h * dpr);
      }

      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      ctx.clearRect(0, 0, w, h);

      const cs = getComputedStyle(document.documentElement);
      const neon = cs.getPropertyValue("--neon").trim() || "#00ff88";
      const neon2 = cs.getPropertyValue("--accent-2").trim() || "#00e5ff";

      const barCount = 42;
      const gap = 5;
      const barW = Math.max(3, (w - gap * (barCount - 1)) / barCount);
      const baseLine = h - 18;
      const maxBarH = baseLine - 14;

      let hasSignal = false;
      if (audio.analyser && audio.data && !els.video.paused) {
        audio.analyser.getByteFrequencyData(audio.data);
        hasSignal = true;
      }

      const grad = ctx.createLinearGradient(0, baseLine, 0, 10);
      grad.addColorStop(0, neon);
      grad.addColorStop(0.7, neon);
      grad.addColorStop(1, neon2);

      const now = performance.now() * 0.002;
      for (let i = 0; i < barCount; i++) {
        let norm = 0.06;
        if (hasSignal && !reduced) {
          const bin = Math.min(audio.data.length - 1, Math.floor((i / barCount) * (audio.data.length * 0.78)));
          norm = audio.data[bin] / 255;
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
          audio.peaks[i] = bh >= prevPeak ? bh : Math.max(4, prevPeak - 1.4);
        }

        ctx.fillStyle = grad;
        ctx.shadowColor = neon;
        ctx.shadowBlur = els.video.paused ? 0 : 10;
        ctx.beginPath();
        if (typeof ctx.roundRect === "function") {
          ctx.roundRect(x, y, barW, bh, [3, 3, 1, 1]);
        } else {
          ctx.rect(x, y, barW, bh);
        }
        ctx.fill();

        if (audio.peaks && !els.video.paused && !reduced) {
          ctx.shadowBlur = 0;
          ctx.fillStyle = neon2;
          ctx.fillRect(x, baseLine - audio.peaks[i] - 4, barW, 2.5);
        }

        // Subtle reflection
        ctx.shadowBlur = 0;
        ctx.globalAlpha = 0.16;
        ctx.fillStyle = neon;
        ctx.fillRect(x, baseLine + 3, barW, Math.min(14, bh * 0.22));
        ctx.globalAlpha = 1;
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
  }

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
  }

  function updateSeekUi() {
    if (!els || !els.video) return;
    const dur = els.video.duration;
    const cur = els.video.currentTime || 0;
    els.timeCurrent.textContent = H.formatDuration(cur) || "00:00";
    els.timeTotal.textContent = isFinite(dur) && dur > 0 ? H.formatDuration(dur) : "--:--";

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

  function loadItemAtIndex(idx) {
    if (idx < 0 || idx >= state.playlist.length) return;
    saveCurrentPosition();
    hideResumePrompt();
    clearFormatError();
    stopVisualizer();

    const item = state.playlist[idx];
    state.currentIndex = idx;
    state.currentItem = item;

    els.title.textContent = item.title;
    els.badge.textContent = item.ext || (item.isAudio ? "SES" : "VİDEO");

    const isAudio = item.isAudio;
    els.audioStage.classList.toggle("hidden", !isAudio);
    els.video.classList.toggle("is-audio-hidden", isAudio);
    if (isAudio) {
      els.audioTitle.textContent = item.title;
      els.audioSub.textContent = [item.ext, item.size ? H.formatBytes(item.size) : null]
        .filter(Boolean)
        .join(" • ");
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

    const mediaUrl = `/media/${encodeURIComponent(item.id)}`;
    const mime = item.mime;
    const canPlay = mime ? els.video.canPlayType(mime) : "maybe";

    // Clearly unsupported container/mime outside Chromium's loose mkv/mov handling
    const knownLoose = item.ext === "MKV" || item.ext === "MOV";
    els.video.src = mediaUrl;
    els.video.load();

    if (canPlay === "" && !knownLoose) {
      showFormatError();
      return;
    }

    const saved = H.getPlaybackPos(itemPosKey(item));
    if (saved >= 5) {
      showResumePrompt(saved);
    }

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
    const idx = state.playlist.findIndex(
      (x) => x.id === id || (x.altIds && x.altIds.has(id))
    );
    if (idx < 0) return;

    state.prevFocus = document.activeElement;
    state.isOpen = true;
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
    stopVisualizer();
    clearTimeout(state.hideTimer);
    clearTimeout(state.clickTimer);

    if (document.fullscreenElement === els.shell) {
      document.exitFullscreen().catch(() => {});
    }
    if (document.pictureInPictureElement === els.video) {
      document.exitPictureInPicture().catch(() => {});
    }

    els.video.pause();
    els.video.removeAttribute("src");
    els.video.load();

    state.isOpen = false;
    state.currentItem = null;
    state.currentIndex = -1;
    els.overlay.classList.add("hidden");
    document.body.classList.remove("player-open");

    if (els.libraryGrid) renderLibraryGrid();
    if (state.prevFocus && typeof state.prevFocus.focus === "function") {
      state.prevFocus.focus();
    }
  }

  function togglePlay() {
    if (!els || !els.video || state.hasError) return;
    if (state.currentItem && state.currentItem.isAudio) {
      ensureAudioContext();
    }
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
    const next = Math.min(dur, Math.max(0, (els.video.currentTime || 0) + deltaSec));
    els.video.currentTime = next;
    hideResumePrompt();
    updateSeekUi();
    showFlash(deltaSec < 0 ? "ic-skip-back" : "ic-skip-fwd", `${deltaSec > 0 ? "+" : ""}${deltaSec} sn`);
    showControls(false);
  }

  function stepVolume(delta) {
    if (!els || !els.video) return;
    els.video.muted = false;
    const next = Math.min(1, Math.max(0, Math.round((els.video.volume + delta) * 20) / 20));
    els.video.volume = next;
    if (next > 0) state.lastVolume = next;
    updateVolumeUi();
    showFlash(next === 0 ? "ic-volume-mute" : "ic-volume", `${Math.round(next * 100)}%`);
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
    showFlash(els.video.muted ? "ic-volume-mute" : "ic-volume", els.video.muted ? "Sessiz" : `${Math.round(els.video.volume * 100)}%`);
  }

  function toggleFullscreen() {
    if (!els || !els.shell) return;
    if (document.fullscreenElement === els.shell) {
      document.exitFullscreen().catch(() => {});
    } else if (els.shell.requestFullscreen) {
      els.shell.requestFullscreen().catch(() => {});
    }
  }

  async function togglePip() {
    if (!els || !els.video || !document.pictureInPictureEnabled) return;
    try {
      if (document.pictureInPictureElement === els.video) {
        await document.exitPictureInPicture();
      } else {
        await els.video.requestPictureInPicture();
      }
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
    const nextIdx = (state.currentIndex + 1) % state.playlist.length;
    loadItemAtIndex(nextIdx);
  }

  function togglePlaylistPanel(force) {
    if (!els || !els.playlistPanel) return;
    state.playlistOpen = typeof force === "boolean" ? force : !state.playlistOpen;
    els.playlistPanel.classList.toggle("open", state.playlistOpen);
    els.playlistToggleBtn.classList.toggle("active", state.playlistOpen);
    els.playlistToggleBtn.setAttribute("aria-expanded", String(state.playlistOpen));
    if (state.playlistOpen) {
      renderPlaylistPanel();
      showControls(true);
    } else {
      showControls(false);
    }
  }

  function seekFromPointer(clientX) {
    const rect = els.seek.getBoundingClientRect();
    if (rect.width <= 0) return 0;
    const ratio = Math.min(1, Math.max(0, (clientX - rect.left) / rect.width));
    return ratio;
  }

  function bindEvents() {
    const v = els.video;
    v.volume = state.lastVolume;
    updateVolumeUi();

    v.addEventListener("play", () => {
      updatePlayIcons();
      if (state.currentItem && state.currentItem.isAudio) startVisualizer();
      showControls(false);
    });

    v.addEventListener("pause", () => {
      updatePlayIcons();
      saveCurrentPosition();
      stopVisualizer();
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
      }
      updateSeekUi();
    });

    v.addEventListener("loadeddata", () => {
      // Detect video containers whose video codec (e.g. HEVC) cannot be decoded by WebView2
      if (state.currentItem && !state.currentItem.isAudio && v.videoWidth === 0 && v.videoHeight === 0) {
        v.pause();
        showFormatError();
      }
    });

    v.addEventListener("error", () => {
      if (!state.isOpen || !state.currentItem) return;
      showFormatError();
    });

    v.addEventListener("timeupdate", () => {
      if (!state.isScrubbing) updateSeekUi();
      const now = Date.now();
      if (now - state.lastSavedPosAt > 2500) {
        state.lastSavedPosAt = now;
        saveCurrentPosition();
      }
    });

    v.addEventListener("progress", updateSeekUi);

    v.addEventListener("ended", () => {
      if (state.currentItem) H.clearPlaybackPos(state.currentItem.posKey);
      if (!v.loop && state.playlist.length > 1 && state.currentIndex < state.playlist.length - 1) {
        playNext();
      } else {
        updatePlayIcons();
        showControls(true);
      }
    });

    // Stage single click = play/pause, dblclick = fullscreen
    els.stage.addEventListener("click", (e) => {
      if (e.target.closest("button, input, select, .player-error-panel, .player-resume-bar")) return;
      clearTimeout(state.clickTimer);
      state.clickTimer = setTimeout(() => {
        togglePlay();
      }, 190);
    });

    els.stage.addEventListener("dblclick", (e) => {
      if (e.target.closest("button, input, select, .player-error-panel, .player-resume-bar")) return;
      clearTimeout(state.clickTimer);
      toggleFullscreen();
    });

    els.shell.addEventListener("pointermove", () => showControls(false));
    els.controls.addEventListener("pointerenter", () => showControls(true));
    els.controls.addEventListener("pointerleave", () => showControls(false));

    // Seek bar pointer scrubbing + hover tooltip
    els.seek.addEventListener("pointermove", (e) => {
      const ratio = seekFromPointer(e.clientX);
      const dur = v.duration;
      if (isFinite(dur) && dur > 0) {
        els.seekTooltip.textContent = H.formatDuration(ratio * dur);
        els.seekTooltip.style.left = `${ratio * 100}%`;
        els.seekTooltip.classList.remove("hidden");
      }
      if (state.isScrubbing && isFinite(dur) && dur > 0) {
        v.currentTime = ratio * dur;
        updateSeekUi();
      }
    });

    els.seek.addEventListener("pointerleave", () => {
      if (!state.isScrubbing) els.seekTooltip.classList.add("hidden");
    });

    els.seek.addEventListener("pointerdown", (e) => {
      if (e.button !== 0) return;
      state.isScrubbing = true;
      els.seek.setPointerCapture(e.pointerId);
      const ratio = seekFromPointer(e.clientX);
      if (isFinite(v.duration) && v.duration > 0) {
        v.currentTime = ratio * v.duration;
        hideResumePrompt();
        updateSeekUi();
      }
    });

    els.seek.addEventListener("pointerup", (e) => {
      if (!state.isScrubbing) return;
      state.isScrubbing = false;
      try {
        els.seek.releasePointerCapture(e.pointerId);
      } catch (_) {}
      els.seekTooltip.classList.add("hidden");
      saveCurrentPosition();
    });

    els.playBtn.addEventListener("click", togglePlay);
    els.prevBtn.addEventListener("click", playPrev);
    els.nextBtn.addEventListener("click", playNext);
    els.muteBtn.addEventListener("click", toggleMute);
    els.volume.addEventListener("input", () => {
      const val = Math.min(1, Math.max(0, Number(els.volume.value) / 100));
      v.muted = val === 0;
      v.volume = val;
      if (val > 0) state.lastVolume = val;
      updateVolumeUi();
    });

    els.speed.addEventListener("change", () => {
      const r = parseFloat(els.speed.value);
      if (isFinite(r) && r >= 0.5 && r <= 2) {
        v.playbackRate = r;
      }
    });

    els.loopBtn.addEventListener("click", () => {
      v.loop = !v.loop;
      els.loopBtn.classList.toggle("active", v.loop);
      els.loopBtn.setAttribute("aria-pressed", String(v.loop));
    });

    els.pipBtn.addEventListener("click", togglePip);
    els.fsBtn.addEventListener("click", toggleFullscreen);
    els.playlistToggleBtn.addEventListener("click", () => togglePlaylistPanel());
    els.playlistCloseBtn.addEventListener("click", () => togglePlaylistPanel(false));
    els.closeBtn.addEventListener("click", close);

    els.extBtn.addEventListener("click", () => {
      if (state.currentItem) openInExternalApp(state.currentItem.id);
    });
    els.errorOpenExtBtn.addEventListener("click", () => {
      if (state.currentItem) openInExternalApp(state.currentItem.id);
    });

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

    document.addEventListener("fullscreenchange", () => {
      const isFs = document.fullscreenElement === els.shell;
      els.shell.classList.toggle("is-fullscreen", isFs);
      els.fsBtn.replaceChildren(H.createIcon(isFs ? "ic-minimize" : "ic-maximize"));
      els.fsBtn.setAttribute("aria-label", isFs ? "Tam ekrandan çık" : "Tam ekran");
    });

    document.addEventListener("visibilitychange", () => {
      if (document.visibilityState === "hidden") {
        stopVisualizer();
      } else if (state.isOpen && state.currentItem && state.currentItem.isAudio) {
        startVisualizer();
      }
    });

    // Player keyboard shortcuts (capture phase so they take priority when overlay is open)
    document.addEventListener(
      "keydown",
      (e) => {
        if (!state.isOpen) return;
        const tag = document.activeElement ? document.activeElement.tagName : "";
        if (tag === "INPUT" && document.activeElement.type !== "range") return;
        if (
          tag === "INPUT" &&
          document.activeElement.type === "range" &&
          (e.key === "ArrowLeft" || e.key === "ArrowRight")
        ) {
          return;
        }

        const key = e.key.toLowerCase();
        if (e.key === "Escape") {
          e.preventDefault();
          e.stopPropagation();
          if (document.fullscreenElement === els.shell) {
            document.exitFullscreen().catch(() => {});
          } else {
            close();
          }
          return;
        }
        if (tag === "SELECT") return;

        if (e.key === " " || key === "k") {
          e.preventDefault();
          e.stopPropagation();
          togglePlay();
        } else if (key === "j" || e.key === "ArrowLeft") {
          e.preventDefault();
          e.stopPropagation();
          seekBy(-5);
        } else if (key === "l" || e.key === "ArrowRight") {
          e.preventDefault();
          e.stopPropagation();
          seekBy(5);
        } else if (e.key === "ArrowUp") {
          e.preventDefault();
          e.stopPropagation();
          stepVolume(0.05);
        } else if (e.key === "ArrowDown") {
          e.preventDefault();
          e.stopPropagation();
          stepVolume(-0.05);
        } else if (key === "f") {
          e.preventDefault();
          e.stopPropagation();
          toggleFullscreen();
        } else if (key === "m") {
          e.preventDefault();
          e.stopPropagation();
          toggleMute();
        } else if (key === "n") {
          e.preventDefault();
          e.stopPropagation();
          playNext();
        } else if (key === "p") {
          e.preventDefault();
          e.stopPropagation();
          playPrev();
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
  }

  function init(opts) {
    apiRequestFn = opts.apiRequest;
    showToastFn = opts.showToast;
    openInExplorerFn = opts.openInExplorer;
    els = queryEls();
    if (!els.overlay || !els.video) return;
    bindEvents();
  }

  window.VDMPlayer = {
    init,
    syncMedia: buildPlaylist,
    openById,
    openLatest,
    close,
    openInExternalApp,
    isOpen: () => state.isOpen,
    getPlaylist: () => state.playlist,
  };
})();
