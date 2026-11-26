(() => {
  "use strict";

  const SVG_NS = "http://www.w3.org/2000/svg";

  const EXT_MAP = {
    video: new Set([
      "mp4", "mkv", "webm", "mov", "avi", "flv", "wmv", "m4v", "ts", "mpeg", "mpg", "3gp",
    ]),
    audio: new Set([
      "mp3", "m4a", "opus", "flac", "wav", "aac", "ogg", "oga", "wma", "alac", "aiff",
    ]),
    documents: new Set([
      "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv",
      "epub", "rtf", "odt", "ods", "odp", "json", "xml",
    ]),
    programs: new Set([
      "exe", "msi", "dmg", "pkg", "apk", "appimage", "deb", "rpm", "bat", "ps1", "sh", "iso", "msix",
    ]),
    archives: new Set([
      "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "tgz", "zst", "cab",
    ]),
  };

  const PLAYABLE_VIDEO_EXTS = new Set(["mp4", "m4v", "webm", "mkv", "mov"]);
  const PLAYABLE_AUDIO_EXTS = new Set(["mp3", "m4a", "aac", "opus", "ogg", "oga", "wav", "flac"]);
  const PLAYABLE_MIME_MAP = {
    mp4: "video/mp4",
    m4v: "video/mp4",
    webm: "video/webm",
    mkv: "video/x-matroska",
    mov: "video/quicktime",
    mp3: "audio/mpeg",
    m4a: "audio/mp4",
    aac: "audio/aac",
    opus: "audio/ogg",
    ogg: "audio/ogg",
    oga: "audio/ogg",
    wav: "audio/wav",
    flac: "audio/flac",
  };

  const CATEGORY_META = {
    all: { label: "Tümü", icon: "ic-grid" },
    video: { label: "Video", icon: "ic-film" },
    audio: { label: "Ses", icon: "ic-music" },
    documents: { label: "Belgeler", icon: "ic-doc" },
    programs: { label: "Programlar", icon: "ic-cpu" },
    archives: { label: "Arşivler", icon: "ic-archive" },
    other: { label: "Diğer", icon: "ic-file" },
  };

  const ACCENT_THEMES = {
    green: {
      name: "Neon Yeşil",
      neon: "#00ff88",
      rgb: "0, 255, 136",
      dim: "#18c973",
      dimRgb: "24, 201, 115",
      secondary: "#00e5ff",
      secondaryRgb: "0, 229, 255",
      onPrimary: "#021208",
    },
    cyan: {
      name: "Cyan",
      neon: "#00e5ff",
      rgb: "0, 229, 255",
      dim: "#0ea5e9",
      dimRgb: "14, 165, 233",
      secondary: "#00ff88",
      secondaryRgb: "0, 255, 136",
      onPrimary: "#021016",
    },
    purple: {
      name: "Mor",
      neon: "#c084fc",
      rgb: "192, 132, 252",
      dim: "#9333ea",
      dimRgb: "147, 51, 234",
      secondary: "#00e5ff",
      secondaryRgb: "0, 229, 255",
      onPrimary: "#0d0418",
    },
    orange: {
      name: "Turuncu",
      neon: "#ff8a2b",
      rgb: "255, 138, 43",
      dim: "#ea580c",
      dimRgb: "234, 88, 12",
      secondary: "#fbbf24",
      secondaryRgb: "251, 191, 36",
      onPrimary: "#180a02",
    },
  };

  const STORAGE_KEYS = {
    prefs: "vdm_download_prefs_v1",
    sound: "vdm_sound_enabled_v1",
    thumbs: "vdm_thumb_cache_v1",
    recentUrls: "vdm_recent_urls_v1",
    appearance: "vdm_appearance_v1",
    playbackPos: "vdm_playback_pos_v1",
    mediaDur: "vdm_media_dur_v1",
    onboarding: "vdm_onboarding_done_v1",
  };

  function readStorage(key, fallback) {
    try {
      const raw = window.localStorage.getItem(key);
      if (raw === null) return fallback;
      return JSON.parse(raw);
    } catch (_) {
      return fallback;
    }
  }

  function writeStorage(key, value) {
    try {
      window.localStorage.setItem(key, JSON.stringify(value));
    } catch (_) {
      // ignore storage quota / private mode errors
    }
  }

  function getSoundEnabled() {
    const val = readStorage(STORAGE_KEYS.sound, true);
    return val !== false;
  }

  function setSoundEnabled(enabled) {
    writeStorage(STORAGE_KEYS.sound, Boolean(enabled));
  }

  function loadDownloadPrefs() {
    const raw = readStorage(STORAGE_KEYS.prefs, null);
    if (!raw || typeof raw !== "object") return {};
    return {
      mode: raw.mode === "audio" ? "audio" : raw.mode === "video" ? "video" : undefined,
      height:
        raw.height === null
          ? null
          : typeof raw.height === "number" && Number.isFinite(raw.height)
          ? raw.height
          : undefined,
      container:
        raw.container === "mp4" || raw.container === "mkv" || raw.container === "webm"
          ? raw.container
          : undefined,
      audio_format:
        raw.audio_format === "mp3" || raw.audio_format === "m4a" || raw.audio_format === "opus"
          ? raw.audio_format
          : undefined,
    };
  }

  function saveDownloadPrefs(patch) {
    const current = loadDownloadPrefs();
    writeStorage(STORAGE_KEYS.prefs, { ...current, ...patch });
  }

  function getAppearancePrefs() {
    const raw = readStorage(STORAGE_KEYS.appearance, null);
    const base = {
      accent: "green",
      animations: true,
      compact: false,
      viewMode: "list",
    };
    if (!raw || typeof raw !== "object") return base;
    return {
      accent: ACCENT_THEMES[raw.accent] ? raw.accent : "green",
      animations: raw.animations !== false,
      compact: Boolean(raw.compact),
      viewMode: raw.viewMode === "grid" ? "grid" : "list",
    };
  }

  function saveAppearancePrefs(patch) {
    const next = { ...getAppearancePrefs(), ...patch };
    writeStorage(STORAGE_KEYS.appearance, next);
    return next;
  }

  function getRecentUrls() {
    const raw = readStorage(STORAGE_KEYS.recentUrls, []);
    if (!Array.isArray(raw)) return [];
    return raw
      .filter((x) => x && typeof x.url === "string" && isSafeHttpUrl(x.url))
      .slice(0, 8);
  }

  function addRecentUrl(url, title) {
    if (!isSafeHttpUrl(url)) return;
    const list = getRecentUrls().filter((x) => x.url !== url);
    list.unshift({
      url,
      title: typeof title === "string" ? title.slice(0, 140) : "",
      at: Date.now(),
    });
    writeStorage(STORAGE_KEYS.recentUrls, list.slice(0, 8));
  }

  function clearRecentUrls() {
    writeStorage(STORAGE_KEYS.recentUrls, []);
  }

  function getPlaybackPos(key) {
    if (!key) return 0;
    const map = readStorage(STORAGE_KEYS.playbackPos, {});
    const val = map && typeof map === "object" ? map[key] : 0;
    return typeof val === "number" && isFinite(val) && val > 0 ? val : 0;
  }

  function setPlaybackPos(key, seconds, duration) {
    if (!key) return;
    const map = readStorage(STORAGE_KEYS.playbackPos, {});
    const safe = map && typeof map === "object" ? { ...map } : {};
    if (
      typeof seconds !== "number" ||
      !isFinite(seconds) ||
      seconds < 4 ||
      (typeof duration === "number" && isFinite(duration) && duration > 0 && seconds >= duration - 4)
    ) {
      delete safe[key];
    } else {
      safe[key] = Math.floor(seconds);
      const keys = Object.keys(safe);
      if (keys.length > 150) {
        delete safe[keys[0]];
      }
    }
    writeStorage(STORAGE_KEYS.playbackPos, safe);
  }

  function clearPlaybackPos(key) {
    if (!key) return;
    const map = readStorage(STORAGE_KEYS.playbackPos, {});
    if (map && typeof map === "object" && key in map) {
      const next = { ...map };
      delete next[key];
      writeStorage(STORAGE_KEYS.playbackPos, next);
    }
  }

  function getMediaDuration(key) {
    if (!key) return null;
    const map = readStorage(STORAGE_KEYS.mediaDur, {});
    const val = map && typeof map === "object" ? map[key] : null;
    return typeof val === "number" && isFinite(val) && val > 0 ? val : null;
  }

  function setMediaDuration(key, duration) {
    if (!key || typeof duration !== "number" || !isFinite(duration) || duration <= 0) return;
    const map = readStorage(STORAGE_KEYS.mediaDur, {});
    const safe = map && typeof map === "object" ? { ...map } : {};
    safe[key] = Math.round(duration);
    const keys = Object.keys(safe);
    if (keys.length > 250) {
      delete safe[keys[0]];
    }
    writeStorage(STORAGE_KEYS.mediaDur, safe);
  }

  function isOnboardingDone() {
    return Boolean(readStorage(STORAGE_KEYS.onboarding, false));
  }

  function setOnboardingDone() {
    writeStorage(STORAGE_KEYS.onboarding, true);
  }

  // Bounded thumbnail cache so video jobs retain their analyzed thumbnail across reloads
  const thumbMemory = new Map();
  let thumbLoaded = false;

  function ensureThumbCache() {
    if (thumbLoaded) return;
    thumbLoaded = true;
    const saved = readStorage(STORAGE_KEYS.thumbs, null);
    if (saved && typeof saved === "object") {
      for (const [k, v] of Object.entries(saved)) {
        if (typeof v === "string" && isSafeHttpUrl(v)) {
          thumbMemory.set(k, v);
        }
      }
    }
  }

  function persistThumbCache() {
    const entries = Array.from(thumbMemory.entries()).slice(-120);
    const obj = {};
    for (const [k, v] of entries) obj[k] = v;
    writeStorage(STORAGE_KEYS.thumbs, obj);
  }

  function rememberThumbnail(key, thumbUrl) {
    if (!key || !isSafeHttpUrl(thumbUrl)) return;
    ensureThumbCache();
    thumbMemory.set(key, thumbUrl);
    if (thumbMemory.size > 140) {
      const oldest = thumbMemory.keys().next().value;
      if (oldest !== undefined) thumbMemory.delete(oldest);
    }
    persistThumbCache();
  }

  function getRememberedThumbnail(id, url) {
    ensureThumbCache();
    return (id && thumbMemory.get(`id:${id}`)) || (url && thumbMemory.get(`url:${url}`)) || null;
  }

  function isSafeHttpUrl(url) {
    return typeof url === "string" && (url.startsWith("https://") || url.startsWith("http://"));
  }

  function extractDomain(url) {
    if (!isSafeHttpUrl(url)) return "";
    try {
      const host = new URL(url).hostname || "";
      return host.replace(/^www\./i, "");
    } catch (_) {
      return "";
    }
  }

  function extractExtension(str) {
    if (typeof str !== "string" || !str) return "";
    let clean = str.split(/[?#]/)[0].trim();
    const slashIdx = Math.max(clean.lastIndexOf("/"), clean.lastIndexOf("\\"));
    if (slashIdx >= 0) clean = clean.slice(slashIdx + 1);
    const dotIdx = clean.lastIndexOf(".");
    if (dotIdx <= 0 || dotIdx === clean.length - 1) return "";
    const ext = clean.slice(dotIdx + 1).toLowerCase();
    return ext.length <= 10 ? ext : "";
  }

  function getPlayableExt(item) {
    if (!item || typeof item !== "object") return "";
    const p = item.filename || item.path || "";
    const ext = extractExtension(p);
    if (ext) return PLAYABLE_MIME_MAP[ext] ? ext : "";
    if (item.kind !== "file") {
      const fallback = item.mode === "audio" ? item.audio_format : item.container;
      if (fallback && PLAYABLE_MIME_MAP[fallback.toLowerCase()]) {
        return fallback.toLowerCase();
      }
    }
    return "";
  }

  function isPlayableMedia(item) {
    if (!item || typeof item !== "object" || !item.id) return false;
    if ("status" in item && item.status !== "finished") return false;
    if (!item.filename && !item.path) return false;
    return Boolean(getPlayableExt(item));
  }

  function isAudioMedia(item) {
    const ext = getPlayableExt(item);
    if (ext) return PLAYABLE_AUDIO_EXTS.has(ext);
    return item && item.mode === "audio";
  }

  function getMediaMime(item) {
    const ext = getPlayableExt(item);
    return PLAYABLE_MIME_MAP[ext] || "";
  }

  function normalizePathKey(p) {
    if (typeof p !== "string") return "";
    return p.trim().replace(/\//g, "\\").toLowerCase();
  }

  function classifyByExt(ext) {
    if (!ext) return null;
    for (const [cat, set] of Object.entries(EXT_MAP)) {
      if (set.has(ext)) return cat;
    }
    return null;
  }

  function classifyJob(job) {
    if (!job || typeof job !== "object") return "other";
    if (job.kind !== "file") {
      if (job.mode === "audio") return "audio";
      if (job.mode === "video") return "video";
    }
    const candidates = [job.filename, job.path, job.title, job.url];
    for (const src of candidates) {
      const cat = classifyByExt(extractExtension(src));
      if (cat) return cat;
    }
    if (job.mode === "audio") return "audio";
    if (job.mode === "video" && job.kind !== "file") return "video";
    return "other";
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

  function formatSizePair(downloaded, total) {
    if (!total || !isFinite(total)) return formatBytes(downloaded || 0);
    if (total >= 1024 * 1024 && total < 1024 * 1024 * 1024) {
      const dlMb = ((downloaded || 0) / (1024 * 1024)).toFixed(1);
      const totMb = (total / (1024 * 1024)).toFixed(1);
      return `${dlMb} / ${totMb} MB`;
    }
    return `${formatBytes(downloaded || 0)} / ${formatBytes(total)}`;
  }

  function formatDate(iso) {
    if (!iso) return "";
    const d = new Date(iso);
    if (isNaN(d.getTime())) return iso;
    return d.toLocaleString("tr-TR");
  }

  function createIcon(id, className = "icon") {
    const svg = document.createElementNS(SVG_NS, "svg");
    svg.setAttribute("class", className);
    svg.setAttribute("aria-hidden", "true");
    svg.setAttribute("focusable", "false");
    const use = document.createElementNS(SVG_NS, "use");
    use.setAttribute("href", `#${id}`);
    svg.appendChild(use);
    return svg;
  }

  function createSparklineSvg(width, height, className) {
    const svg = document.createElementNS(SVG_NS, "svg");
    svg.setAttribute("viewBox", `0 0 ${width} ${height}`);
    svg.setAttribute("width", String(width));
    svg.setAttribute("height", String(height));
    svg.setAttribute("class", className || "sparkline-svg");
    svg.setAttribute("aria-hidden", "true");

    const area = document.createElementNS(SVG_NS, "path");
    area.setAttribute("class", "spark-area");
    svg.appendChild(area);

    const line = document.createElementNS(SVG_NS, "polyline");
    line.setAttribute("class", "spark-line");
    line.setAttribute("fill", "none");
    svg.appendChild(line);

    const dot = document.createElementNS(SVG_NS, "circle");
    dot.setAttribute("class", "spark-dot");
    dot.setAttribute("r", "2.2");
    dot.setAttribute("cx", "-10");
    dot.setAttribute("cy", "-10");
    svg.appendChild(dot);

    return { svg, area, line, dot, width, height };
  }

  function updateSparkline(spark, samples, maxPoints = 30) {
    if (!spark) return;
    const { area, line, dot, width, height } = spark;
    const padTop = 3;
    const padBottom = 2;
    const usableH = height - padTop - padBottom;
    const baseY = height - padBottom;

    if (!samples || samples.length === 0) {
      line.setAttribute("points", `0,${baseY} ${width},${baseY}`);
      area.setAttribute("d", "");
      dot.setAttribute("cx", "-10");
      dot.setAttribute("cy", "-10");
      return;
    }

    let maxVal = 0;
    for (let i = 0; i < samples.length; i++) {
      if (samples[i] > maxVal) maxVal = samples[i];
    }

    if (maxVal <= 0) {
      line.setAttribute("points", `0,${baseY} ${width},${baseY}`);
      area.setAttribute("d", "");
      dot.setAttribute("cx", "-10");
      dot.setAttribute("cy", "-10");
      return;
    }

    const len = samples.length;
    const step = width / Math.max(1, maxPoints - 1);
    const startX = width - (len - 1) * step;
    const pts = [];
    let lastX = width;
    let lastY = baseY;

    for (let i = 0; i < len; i++) {
      const x = Math.max(0, startX + i * step);
      const ratio = Math.min(1, Math.max(0, samples[i] / maxVal));
      const y = baseY - ratio * usableH;
      pts.push(`${x.toFixed(1)},${y.toFixed(1)}`);
      lastX = x;
      lastY = y;
    }

    const pointsStr = pts.join(" ");
    line.setAttribute("points", pointsStr);
    const firstX = Math.max(0, startX).toFixed(1);
    area.setAttribute(
      "d",
      `M ${firstX},${baseY} L ${pts.join(" L ")} L ${lastX.toFixed(1)},${baseY} Z`
    );
    dot.setAttribute("cx", lastX.toFixed(1));
    dot.setAttribute("cy", lastY.toFixed(1));
  }

  let audioCtx = null;

  function playCompletionChime(force = false) {
    if (!force && !getSoundEnabled()) return;
    try {
      const Ctx = window.AudioContext || window.webkitAudioContext;
      if (!Ctx) return;
      if (!audioCtx) audioCtx = new Ctx();
      if (audioCtx.state === "suspended") {
        audioCtx.resume().catch(() => {});
      }
      const now = audioCtx.currentTime;
      const notes = [
        { freq: 659.25, start: 0, dur: 0.16 },
        { freq: 987.77, start: 0.11, dur: 0.28 },
      ];
      for (const n of notes) {
        const osc = audioCtx.createOscillator();
        const gain = audioCtx.createGain();
        osc.type = "sine";
        osc.frequency.setValueAtTime(n.freq, now + n.start);

        gain.gain.setValueAtTime(0.0001, now + n.start);
        gain.gain.exponentialRampToValueAtTime(0.075, now + n.start + 0.018);
        gain.gain.exponentialRampToValueAtTime(0.0001, now + n.start + n.dur);

        osc.connect(gain);
        gain.connect(audioCtx.destination);
        osc.start(now + n.start);
        osc.stop(now + n.start + n.dur + 0.02);
      }
    } catch (_) {
      // AudioContext may be blocked before first gesture
    }
  }

  function extractUrlFromText(raw) {
    if (typeof raw !== "string") return "";
    const lines = raw.split(/\r?\n/);
    for (const line of lines) {
      const trimmed = line.trim();
      if (!trimmed || trimmed.startsWith("#")) continue;
      const match = trimmed.match(/https?:\/\/[^\s"'<>]+/i);
      if (match) return match[0];
    }
    return "";
  }

  window.VDMHelpers = {
    CATEGORY_META,
    ACCENT_THEMES,
    PLAYABLE_VIDEO_EXTS,
    PLAYABLE_AUDIO_EXTS,
    PLAYABLE_MIME_MAP,
    readStorage,
    writeStorage,
    getSoundEnabled,
    setSoundEnabled,
    loadDownloadPrefs,
    saveDownloadPrefs,
    getAppearancePrefs,
    saveAppearancePrefs,
    getRecentUrls,
    addRecentUrl,
    clearRecentUrls,
    getPlaybackPos,
    setPlaybackPos,
    clearPlaybackPos,
    getMediaDuration,
    setMediaDuration,
    isOnboardingDone,
    setOnboardingDone,
    rememberThumbnail,
    getRememberedThumbnail,
    isSafeHttpUrl,
    extractDomain,
    extractExtension,
    getPlayableExt,
    isPlayableMedia,
    isAudioMedia,
    getMediaMime,
    normalizePathKey,
    classifyJob,
    formatDuration,
    formatBytes,
    formatSpeed,
    formatSizePair,
    formatDate,
    createIcon,
    createSparklineSvg,
    updateSparkline,
    playCompletionChime,
    extractUrlFromText,
  };
})();
