(() => {
  "use strict";

  const SVG_NS = "http://www.w3.org/2000/svg";

  const EXT_MAP = {
    video: new Set([
      "mp4", "mkv", "webm", "mov", "avi", "flv", "wmv", "m4v", "ts", "mpeg", "mpg", "3gp",
    ]),
    audio: new Set([
      "mp3", "m4a", "opus", "flac", "wav", "aac", "ogg", "wma", "alac", "aiff",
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

  const CATEGORY_META = {
    all: { label: "Tümü", icon: "ic-grid" },
    video: { label: "Video", icon: "ic-film" },
    audio: { label: "Ses", icon: "ic-music" },
    documents: { label: "Belgeler", icon: "ic-doc" },
    programs: { label: "Programlar", icon: "ic-cpu" },
    archives: { label: "Arşivler", icon: "ic-archive" },
    other: { label: "Diğer", icon: "ic-file" },
  };

  const STORAGE_KEYS = {
    prefs: "vdm_download_prefs_v1",
    sound: "vdm_sound_enabled_v1",
    thumbs: "vdm_thumb_cache_v1",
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

  // Bounded thumbnail cache so video jobs retain their analyzed thumbnail across reloads
  const thumbMemory = new Map();
  let thumbLoaded = false;

  function ensureThumbCache() {
    if (thumbLoaded) return;
    thumbLoaded = true;
    const saved = readStorage(STORAGE_KEYS.thumbs, null);
    if (saved && typeof saved === "object") {
      for (const [k, v] of Object.entries(saved)) {
        if (typeof v === "string" && (v.startsWith("https://") || v.startsWith("http://"))) {
          thumbMemory.set(k, v);
        }
      }
    }
  }

  function persistThumbCache() {
    const entries = Array.from(thumbMemory.entries()).slice(-100);
    const obj = {};
    for (const [k, v] of entries) obj[k] = v;
    writeStorage(STORAGE_KEYS.thumbs, obj);
  }

  function rememberThumbnail(key, thumbUrl) {
    if (!key || typeof thumbUrl !== "string") return;
    if (!thumbUrl.startsWith("https://") && !thumbUrl.startsWith("http://")) return;
    ensureThumbCache();
    thumbMemory.set(key, thumbUrl);
    if (thumbMemory.size > 120) {
      const oldest = thumbMemory.keys().next().value;
      if (oldest !== undefined) thumbMemory.delete(oldest);
    }
    persistThumbCache();
  }

  function getRememberedThumbnail(id, url) {
    ensureThumbCache();
    return (id && thumbMemory.get(`id:${id}`)) || (url && thumbMemory.get(`url:${url}`)) || null;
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
    dot.setAttribute("r", "2");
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
        { freq: 659.25, start: 0, dur: 0.16 },   // E5
        { freq: 987.77, start: 0.11, dur: 0.28 }, // B5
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
    readStorage,
    writeStorage,
    getSoundEnabled,
    setSoundEnabled,
    loadDownloadPrefs,
    saveDownloadPrefs,
    rememberThumbnail,
    getRememberedThumbnail,
    classifyJob,
    createIcon,
    createSparklineSvg,
    updateSparkline,
    playCompletionChime,
    extractUrlFromText,
  };
})();
