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
    mercury: {
      name: "Sıvı Gümüş",
      neon: "#e2e8f4",
      rgb: "226, 232, 244",
      dim: "#b8c4db",
      dimRgb: "184, 196, 219",
      secondary: "#7aa7ff",
      secondaryRgb: "122, 167, 255",
      onPrimary: "#06080d",
    },
    cobalt: {
      name: "Safir Cam",
      neon: "#5b9aff",
      rgb: "91, 154, 255",
      dim: "#3b82f6",
      dimRgb: "59, 130, 246",
      secondary: "#a5c8ff",
      secondaryRgb: "165, 200, 255",
      onPrimary: "#050914",
    },
    rose: {
      name: "Kuvars Gül",
      neon: "#f472b6",
      rgb: "244, 114, 182",
      dim: "#db2777",
      dimRgb: "219, 39, 119",
      secondary: "#fda4af",
      secondaryRgb: "253, 164, 175",
      onPrimary: "#180610",
    },
    solar: {
      name: "Şampanya",
      neon: "#f5c26b",
      rgb: "245, 194, 107",
      dim: "#d99b38",
      dimRgb: "217, 155, 56",
      secondary: "#fde68a",
      secondaryRgb: "253, 230, 138",
      onPrimary: "#140d04",
    },
    jade: {
      name: "Silika Yeşim",
      neon: "#34d399",
      rgb: "52, 211, 153",
      dim: "#10b981",
      dimRgb: "16, 185, 129",
      secondary: "#99f6e4",
      secondaryRgb: "153, 246, 228",
      onPrimary: "#041c13",
    },
    iris: {
      name: "Ametist",
      neon: "#a78bfa",
      rgb: "167, 139, 250",
      dim: "#7c3aed",
      dimRgb: "124, 58, 237",
      secondary: "#c4b5fd",
      secondaryRgb: "196, 181, 253",
      onPrimary: "#0c071c",
    },
  };

  const ACCENT_ALIASES = {
    ruby: "rose",
    amber: "solar",
    emerald: "jade",
    violet: "iris",
    titanium: "mercury",
    green: "jade",
    cyan: "cobalt",
    purple: "iris",
    orange: "solar",
    ember: "solar",
    crimson: "rose",
    aurora: "mercury",
  };

  const SURFACE_MOODS = {
    obsidian: {
      name: "Obsidyen",
      isLight: false,
      bg0: "#05060a",
      bgDeep: "#030407",
      bg1: "rgba(18, 20, 28, 0.56)",
      bg1Solid: "#10121a",
      bg2: "rgba(28, 32, 44, 0.58)",
      bg2Solid: "#181c26",
      bg3: "rgba(42, 48, 66, 0.62)",
      titlebarBg: "#05060a",
    },
    porcelain: {
      name: "Porselen",
      isLight: true,
      bg0: "#f3f5f9",
      bgDeep: "#e9edf5",
      bg1: "rgba(255, 255, 255, 0.66)",
      bg1Solid: "#ffffff",
      bg2: "rgba(255, 255, 255, 0.82)",
      bg2Solid: "#f7f8fb",
      bg3: "rgba(232, 236, 244, 0.9)",
      titlebarBg: "#f3f5f9",
    },
    midnight: {
      name: "Derin Gece",
      isLight: false,
      bg0: "#050814",
      bgDeep: "#03050d",
      bg1: "rgba(14, 21, 42, 0.56)",
      bg1Solid: "#0d1428",
      bg2: "rgba(22, 32, 62, 0.58)",
      bg2Solid: "#141e3a",
      bg3: "rgba(34, 48, 86, 0.64)",
      titlebarBg: "#050814",
    },
  };

  const SURFACE_ALIASES = {
    carbon: "obsidian",
    oled: "obsidian",
    chalk: "porcelain",
    slate: "midnight",
  };

  function hexToRgbTuple(hex) {
    const m = /^#?([0-9a-f]{6})$/i.exec(String(hex || "").trim());
    if (!m) return null;
    const n = parseInt(m[1], 16);
    return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
  }

  function rgbToHsl(r, g, b) {
    r /= 255; g /= 255; b /= 255;
    const max = Math.max(r, g, b), min = Math.min(r, g, b);
    let h = 0, s = 0;
    const l = (max + min) / 2;
    if (max !== min) {
      const d = max - min;
      s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
      switch (max) {
        case r: h = (g - b) / d + (g < b ? 6 : 0); break;
        case g: h = (b - r) / d + 2; break;
        case b: h = (r - g) / d + 4; break;
      }
      h /= 6;
    }
    return [h, s, l];
  }

  function hslToRgb(h, s, l) {
    const hue2rgb = (p, q, t) => {
      if (t < 0) t += 1;
      if (t > 1) t -= 1;
      if (t < 1 / 6) return p + (q - p) * 6 * t;
      if (t < 1 / 2) return q;
      if (t < 2 / 3) return p + (q - p) * (2 / 3 - t) * 6;
      return p;
    };
    let r, g, b;
    if (s === 0) {
      r = g = b = l;
    } else {
      const q = l < 0.5 ? l * (1 + s) : l + s - l * s;
      const p = 2 * l - q;
      r = hue2rgb(p, q, h + 1 / 3);
      g = hue2rgb(p, q, h);
      b = hue2rgb(p, q, h - 1 / 3);
    }
    return [Math.round(r * 255), Math.round(g * 255), Math.round(b * 255)];
  }

  function rgbToHex(r, g, b) {
    return "#" + [r, g, b].map((x) => Math.max(0, Math.min(255, x)).toString(16).padStart(2, "0")).join("");
  }

  function resolveAccentTheme(accentKey, customHex) {
    if (accentKey === "custom") {
      const rgb = hexToRgbTuple(customHex) || [0, 255, 136];
      const [h, s, l] = rgbToHsl(rgb[0], rgb[1], rgb[2]);
      const dimRgb = hslToRgb(h, Math.min(1, s * 0.92), Math.max(0.28, l * 0.72));
      const secRgb = hslToRgb((h + 0.11) % 1, Math.min(1, Math.max(0.55, s)), Math.min(0.68, Math.max(0.5, l)));
      const lum = (0.299 * rgb[0] + 0.587 * rgb[1] + 0.114 * rgb[2]) / 255;
      return {
        name: "Özel Renk",
        neon: rgbToHex(rgb[0], rgb[1], rgb[2]),
        rgb: rgb.join(", "),
        dim: rgbToHex(dimRgb[0], dimRgb[1], dimRgb[2]),
        dimRgb: dimRgb.join(", "),
        secondary: rgbToHex(secRgb[0], secRgb[1], secRgb[2]),
        secondaryRgb: secRgb.join(", "),
        onPrimary: lum > 0.56 ? "#06090f" : "#f8fafc",
      };
    }
    const normalized = ACCENT_ALIASES[accentKey] || accentKey;
    return ACCENT_THEMES[normalized] || ACCENT_THEMES.mercury;
  }

  const STORAGE_KEYS = {
    prefs: "vdm_download_prefs_v1",
    sound: "vdm_sound_enabled_v1",
    thumbs: "vdm_thumb_cache_v1",
    recentUrls: "vdm_recent_urls_v1",
    appearance: "vdm_appearance_v6",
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
      audio_bitrate:
        raw.audio_bitrate === "128" || raw.audio_bitrate === "192" || raw.audio_bitrate === "256" || raw.audio_bitrate === "320"
          ? raw.audio_bitrate
          : undefined,
      download_subtitles: typeof raw.download_subtitles === "boolean" ? raw.download_subtitles : undefined,
      subtitle_langs: typeof raw.subtitle_langs === "string" ? raw.subtitle_langs : undefined,
      embed_metadata: typeof raw.embed_metadata === "boolean" ? raw.embed_metadata : undefined,
      embed_thumbnail: typeof raw.embed_thumbnail === "boolean" ? raw.embed_thumbnail : undefined,
    };
  }

  function saveDownloadPrefs(patch) {
    const current = loadDownloadPrefs();
    writeStorage(STORAGE_KEYS.prefs, { ...current, ...patch });
  }

  function getAppearancePrefs() {
    const raw = readStorage(STORAGE_KEYS.appearance, null);
    const base = {
      accent: "mercury",
      customColor: "#7aa7ff",
      surface: "obsidian",
      backdrop: "minimal",
      motion: "vivid",
      animations: true,
      compact: false,
      viewMode: "list",
    };
    if (!raw || typeof raw !== "object") return base;
    const rawAccent = ACCENT_ALIASES[raw.accent] || raw.accent;
    const validAccent = rawAccent === "custom" || ACCENT_THEMES[rawAccent] ? rawAccent : "mercury";
    const normSurf = SURFACE_ALIASES[raw.surface] || raw.surface;
    const validSurface = SURFACE_MOODS[normSurf] ? normSurf : "obsidian";
    const validBackdrop = ["minimal", "aurora", "prism"].includes(raw.backdrop) ? raw.backdrop : "minimal";
    const validMotion = ["vivid", "balanced", "off"].includes(raw.motion)
      ? raw.motion
      : raw.animations === false
      ? "off"
      : "vivid";
    return {
      accent: validAccent,
      customColor: hexToRgbTuple(raw.customColor) ? raw.customColor : "#7aa7ff",
      surface: validSurface,
      backdrop: validBackdrop,
      motion: validMotion,
      animations: validMotion !== "off",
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
    SURFACE_MOODS,
    resolveAccentTheme,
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
