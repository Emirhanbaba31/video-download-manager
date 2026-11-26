(() => {
  "use strict";

  const H = window.VDMHelpers;
  const SVG_NS = "http://www.w3.org/2000/svg";

  let callbacks = {};
  let currentPrefs = H.getAppearancePrefs();

  const reducedMotionQuery = window.matchMedia("(prefers-reduced-motion: reduce)");

  function animationsAllowed() {
    return currentPrefs.animations && !reducedMotionQuery.matches;
  }

  // ===== Appearance / Accent Theme =====
  function applyAppearance(prefs) {
    currentPrefs = prefs || H.getAppearancePrefs();
    const theme = H.ACCENT_THEMES[currentPrefs.accent] || H.ACCENT_THEMES.green;
    const root = document.documentElement;

    root.style.setProperty("--neon", theme.neon);
    root.style.setProperty("--neon-rgb", theme.rgb);
    root.style.setProperty("--neon-dim", theme.dim);
    root.style.setProperty("--neon-dim-rgb", theme.dimRgb);
    root.style.setProperty("--accent-2", theme.secondary);
    root.style.setProperty("--accent-2-rgb", theme.secondaryRgb);
    root.style.setProperty("--on-primary", theme.onPrimary);
    root.style.setProperty("--neon-soft", `rgba(${theme.rgb}, 0.12)`);
    root.style.setProperty("--neon-glow", `rgba(${theme.rgb}, 0.24)`);
    root.style.setProperty("--border-strong", `rgba(${theme.rgb}, 0.36)`);

    const sparkGrad = document.getElementById("spark-grad");
    if (sparkGrad) {
      const stops = sparkGrad.querySelectorAll("stop");
      for (const s of stops) s.setAttribute("stop-color", theme.neon);
    }

    document.body.classList.toggle("no-animations", !currentPrefs.animations);
    document.body.classList.toggle("compact-mode", Boolean(currentPrefs.compact));

    for (const btn of document.querySelectorAll("[data-accent]")) {
      const active = btn.dataset.accent === currentPrefs.accent;
      btn.classList.toggle("active", active);
      btn.setAttribute("aria-pressed", String(active));
    }
    const animEl = document.getElementById("setting-animations");
    if (animEl) animEl.checked = Boolean(currentPrefs.animations);
    const compactEl = document.getElementById("setting-compact");
    if (compactEl) compactEl.checked = Boolean(currentPrefs.compact);

    ambient.onThemeOrMotionChange();
  }

  // ===== Ambient Aurora & Particle Canvas (Low-Res, Visibility-Paused) =====
  const ambient = (() => {
    let canvas = null;
    let ctx = null;
    let rafId = 0;
    let lastTs = 0;
    let t = 0;
    const W = 360;
    const H_PX = 200;

    const particles = [];
    for (let i = 0; i < 24; i++) {
      particles.push({
        x: Math.random() * W,
        y: Math.random() * H_PX,
        vx: (Math.random() - 0.5) * 8,
        vy: -2 - Math.random() * 6,
        r: 0.7 + Math.random() * 1.4,
        alpha: 0.15 + Math.random() * 0.35,
        secondary: i % 5 === 0,
      });
    }

    function drawFrame(dt) {
      if (!ctx) return;
      const theme = H.ACCENT_THEMES[currentPrefs.accent] || H.ACCENT_THEMES.green;
      t += dt;

      ctx.clearRect(0, 0, W, H_PX);

      // Slow organic aurora blobs
      const blobs = [
        {
          x: W * (0.28 + 0.14 * Math.sin(t * 0.17)),
          y: H_PX * (0.16 + 0.12 * Math.cos(t * 0.13)),
          r: 165,
          rgb: theme.rgb,
          a: 0.13,
        },
        {
          x: W * (0.76 + 0.12 * Math.cos(t * 0.14 + 1.2)),
          y: H_PX * (0.24 + 0.15 * Math.sin(t * 0.11)),
          r: 145,
          rgb: theme.secondaryRgb,
          a: 0.065,
        },
        {
          x: W * (0.52 + 0.18 * Math.sin(t * 0.09 + 2.4)),
          y: H_PX * (0.88 + 0.08 * Math.cos(t * 0.12)),
          r: 170,
          rgb: theme.dimRgb,
          a: 0.09,
        },
      ];

      for (const b of blobs) {
        const g = ctx.createRadialGradient(b.x, b.y, 0, b.x, b.y, b.r);
        g.addColorStop(0, `rgba(${b.rgb}, ${b.a})`);
        g.addColorStop(0.55, `rgba(${b.rgb}, ${b.a * 0.35})`);
        g.addColorStop(1, `rgba(${b.rgb}, 0)`);
        ctx.fillStyle = g;
        ctx.fillRect(0, 0, W, H_PX);
      }

      // Drifting subtle particles
      for (const p of particles) {
        p.x += p.vx * dt;
        p.y += p.vy * dt;
        if (p.y < -4) {
          p.y = H_PX + 4;
          p.x = Math.random() * W;
        }
        if (p.x < -4) p.x = W + 4;
        if (p.x > W + 4) p.x = -4;

        ctx.fillStyle = `rgba(${p.secondary ? theme.secondaryRgb : theme.rgb}, ${p.alpha})`;
        ctx.beginPath();
        ctx.arc(p.x, p.y, p.r, 0, Math.PI * 2);
        ctx.fill();
      }
    }

    function loop(ts) {
      if (document.visibilityState === "hidden" || !animationsAllowed()) {
        rafId = 0;
        return;
      }
      if (!lastTs) lastTs = ts;
      const dt = Math.min(0.05, Math.max(0.001, (ts - lastTs) / 1000));
      lastTs = ts;
      drawFrame(dt);
      rafId = requestAnimationFrame(loop);
    }

    function start() {
      if (!canvas || !ctx) return;
      if (!animationsAllowed() || document.visibilityState === "hidden") {
        stop();
        drawFrame(0);
        return;
      }
      if (!rafId) {
        lastTs = 0;
        rafId = requestAnimationFrame(loop);
      }
    }

    function stop() {
      if (rafId) {
        cancelAnimationFrame(rafId);
        rafId = 0;
      }
    }

    function init() {
      canvas = document.getElementById("ambient-canvas");
      if (!canvas) return;
      canvas.width = W;
      canvas.height = H_PX;
      ctx = canvas.getContext("2d", { alpha: true });
      drawFrame(0);
      start();
      document.addEventListener("visibilitychange", () => {
        if (document.visibilityState === "hidden") stop();
        else start();
      });
      if (reducedMotionQuery.addEventListener) {
        reducedMotionQuery.addEventListener("change", start);
      }
    }

    return { init, onThemeOrMotionChange: start };
  })();

  // ===== 600ms Completion Neon Particle Burst =====
  const burst = (() => {
    let canvas = null;
    let ctx = null;
    let particles = [];
    let rafId = 0;

    function ensureCanvas() {
      if (canvas) return true;
      canvas = document.getElementById("fx-burst-canvas");
      if (!canvas) return false;
      ctx = canvas.getContext("2d");
      return Boolean(ctx);
    }

    function trigger(targetEl) {
      if (!animationsAllowed() || !ensureCanvas()) return;
      const dpr = Math.min(window.devicePixelRatio || 1, 2);
      const vw = window.innerWidth;
      const vh = window.innerHeight;
      canvas.width = Math.floor(vw * dpr);
      canvas.height = Math.floor(vh * dpr);
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);

      let cx = vw - 140;
      let cy = 96;
      if (targetEl && targetEl.getBoundingClientRect) {
        const r = targetEl.getBoundingClientRect();
        if (r.width > 0 && r.bottom > 0 && r.top < vh) {
          cx = r.left + r.width * 0.5;
          cy = r.top + r.height * 0.5;
        }
      }

      const theme = H.ACCENT_THEMES[currentPrefs.accent] || H.ACCENT_THEMES.green;
      const now = performance.now();
      const count = 24;
      for (let i = 0; i < count; i++) {
        const angle = (Math.PI * 2 * i) / count + (Math.random() - 0.5) * 0.35;
        const speed = 70 + Math.random() * 145;
        particles.push({
          x: cx,
          y: cy,
          vx: Math.cos(angle) * speed,
          vy: Math.sin(angle) * speed - 25,
          size: 2 + Math.random() * 2.6,
          born: now,
          life: 600,
          color: i % 4 === 0 ? theme.secondary : i % 6 === 0 ? "#ffffff" : theme.neon,
          rot: Math.random() * Math.PI,
          vrot: (Math.random() - 0.5) * 10,
        });
      }

      if (!rafId) {
        let prev = now;
        const step = (ts) => {
          const dt = Math.min(0.05, (ts - prev) / 1000);
          prev = ts;
          ctx.clearRect(0, 0, vw, vh);

          const alive = [];
          for (const p of particles) {
            const age = ts - p.born;
            if (age >= p.life) continue;
            const prog = age / p.life;
            p.x += p.vx * dt;
            p.y += p.vy * dt;
            p.vx *= 0.94;
            p.vy = p.vy * 0.94 + 210 * dt;
            p.rot += p.vrot * dt;

            ctx.save();
            ctx.globalAlpha = Math.max(0, 1 - prog * prog);
            ctx.translate(p.x, p.y);
            ctx.rotate(p.rot);
            ctx.fillStyle = p.color;
            ctx.fillRect(-p.size * 0.5, -p.size * 0.5, p.size * 1.4, p.size * 0.8);
            ctx.restore();
            alive.push(p);
          }

          particles = alive;
          if (particles.length > 0 && document.visibilityState !== "hidden") {
            rafId = requestAnimationFrame(step);
          } else {
            ctx.clearRect(0, 0, vw, vh);
            rafId = 0;
          }
        };
        rafId = requestAnimationFrame(step);
      }
    }

    return { trigger };
  })();

  // ===== Button Ripple Micro-Interaction =====
  function initRipples() {
    document.addEventListener("pointerdown", (e) => {
      if (e.button !== 0 || !animationsAllowed()) return;
      const target = e.target.closest(".btn, .height-chip, .quick-link-chip");
      if (!target || target.disabled) return;
      const rect = target.getBoundingClientRect();
      const size = Math.max(rect.width, rect.height) * 1.6;
      const rip = document.createElement("span");
      rip.className = "vdm-ripple";
      rip.style.width = `${size}px`;
      rip.style.height = `${size}px`;
      rip.style.left = `${e.clientX - rect.left - size / 2}px`;
      rip.style.top = `${e.clientY - rect.top - size / 2}px`;
      target.appendChild(rip);
      const cleanup = () => rip.remove();
      rip.addEventListener("animationend", cleanup, { once: true });
      setTimeout(cleanup, 520);
    });
  }

  // ===== Recent URLs Dropdown =====
  const recentMenu = (() => {
    let btn = null;
    let menu = null;
    let list = null;
    let clearBtn = null;
    let open = false;

    function render() {
      if (!list) return;
      list.replaceChildren();
      const items = H.getRecentUrls();
      if (clearBtn) clearBtn.classList.toggle("hidden", items.length === 0);

      if (items.length === 0) {
        const empty = document.createElement("div");
        empty.className = "recent-empty";
        empty.textContent = "Henüz analiz edilen bağlantı yok.";
        list.appendChild(empty);
        return;
      }

      const frag = document.createDocumentFragment();
      for (const item of items) {
        const row = document.createElement("button");
        row.type = "button";
        row.className = "recent-item";

        const dom = H.extractDomain(item.url);
        const chip = document.createElement("span");
        chip.className = "recent-domain mono";
        chip.textContent = dom || "URL";

        const textWrap = document.createElement("span");
        textWrap.className = "recent-text";
        const titleEl = document.createElement("span");
        titleEl.className = "recent-title";
        titleEl.textContent = item.title || item.url;
        const urlEl = document.createElement("span");
        urlEl.className = "recent-url mono";
        urlEl.textContent = item.url;
        textWrap.append(titleEl, urlEl);

        row.append(chip, textWrap);
        row.addEventListener("click", () => {
          setOpen(false);
          if (callbacks.onSelectRecentUrl) callbacks.onSelectRecentUrl(item.url);
        });
        frag.appendChild(row);
      }
      list.appendChild(frag);
    }

    function setOpen(next) {
      if (!menu || !btn) return;
      open = Boolean(next);
      if (open) render();
      menu.classList.toggle("hidden", !open);
      btn.setAttribute("aria-expanded", String(open));
    }

    function init() {
      btn = document.getElementById("recent-urls-btn");
      menu = document.getElementById("recent-urls-menu");
      list = document.getElementById("recent-urls-list");
      clearBtn = document.getElementById("recent-urls-clear");
      if (!btn || !menu) return;

      btn.addEventListener("click", (e) => {
        e.stopPropagation();
        setOpen(!open);
      });

      if (clearBtn) {
        clearBtn.addEventListener("click", (e) => {
          e.stopPropagation();
          H.clearRecentUrls();
          render();
        });
      }

      document.addEventListener("click", (e) => {
        if (open && !menu.contains(e.target) && e.target !== btn && !btn.contains(e.target)) {
          setOpen(false);
        }
      });

      document.addEventListener("keydown", (e) => {
        if (open && e.key === "Escape") {
          setOpen(false);
        }
      });
    }

    return { init, refresh: render, close: () => setOpen(false), isOpen: () => open };
  })();

  // ===== Command Palette (Ctrl+K) =====
  const palette = (() => {
    let overlay = null;
    let input = null;
    let resultsEl = null;
    let isOpen = false;
    let activeIdx = 0;
    let renderedItems = [];
    let prevFocus = null;

    function fuzzyMatch(query, target) {
      const q = query.trim().toLowerCase();
      if (!q) return { score: 1, indices: [] };
      const t = (target || "").toLowerCase();
      let qi = 0;
      let score = 0;
      let streak = 0;
      const indices = [];

      for (let ti = 0; ti < t.length && qi < q.length; ti++) {
        if (t[ti] === q[qi]) {
          indices.push(ti);
          streak++;
          score += 10 + streak * 4;
          if (ti === 0 || t[ti - 1] === " " || t[ti - 1] === "-" || t[ti - 1] === "/" || t[ti - 1] === ".") {
            score += 14;
          }
          qi++;
        } else {
          streak = 0;
        }
      }
      if (qi < q.length) return null;
      score -= Math.max(0, t.length - q.length) * 0.15;
      return { score, indices };
    }

    function appendHighlighted(parent, text, indices) {
      if (!indices || indices.length === 0) {
        parent.textContent = text;
        return;
      }
      const set = new Set(indices);
      let buf = "";
      let inMark = false;
      const flush = () => {
        if (!buf) return;
        if (inMark) {
          const m = document.createElement("mark");
          m.textContent = buf;
          parent.appendChild(m);
        } else {
          parent.appendChild(document.createTextNode(buf));
        }
        buf = "";
      };
      for (let i = 0; i < text.length; i++) {
        const hit = set.has(i);
        if (hit !== inMark) {
          flush();
          inMark = hit;
        }
        buf += text[i];
      }
      flush();
    }

    function buildItems() {
      const actions = [
        {
          group: "Eylemler",
          title: "İndirmelere git",
          sub: "İndirme kuyruğu",
          icon: "ic-download",
          kbd: "1",
          run: () => callbacks.switchTab && callbacks.switchTab("downloads"),
        },
        {
          group: "Eylemler",
          title: "Oynatıcı / Medya Kütüphanesi",
          sub: "Tamamlanan videolar ve sesler",
          icon: "ic-library",
          kbd: "2",
          run: () => callbacks.switchTab && callbacks.switchTab("library"),
        },
        {
          group: "Eylemler",
          title: "Uygulama içi tarayıcı",
          sub: "Web'de gezin ve indir",
          icon: "ic-globe",
          kbd: "3",
          run: () => callbacks.switchTab && callbacks.switchTab("browser"),
        },
        {
          group: "Eylemler",
          title: "İndirme geçmişi",
          sub: "Tamamlanan kayıtlar",
          icon: "ic-history",
          kbd: "4",
          run: () => callbacks.switchTab && callbacks.switchTab("history"),
        },
        {
          group: "Eylemler",
          title: "Ayarları aç",
          sub: "İndirme, görünüm ve eklenti ayarları",
          icon: "ic-settings",
          kbd: "5",
          run: () => callbacks.switchTab && callbacks.switchTab("settings"),
        },
        {
          group: "Eylemler",
          title: "Son indirilen medyayı oynat",
          sub: "Dahili oynatıcıda aç",
          icon: "ic-play",
          run: () => callbacks.playLatest && callbacks.playLatest(),
        },
        {
          group: "Eylemler",
          title: "Tüm indirmeleri duraklat",
          sub: "Aktif kuyruğu duraklat",
          icon: "ic-pause",
          run: () => callbacks.pauseAll && callbacks.pauseAll(),
        },
        {
          group: "Eylemler",
          title: "Tüm indirmeleri devam ettir",
          sub: "Duraklatılanları başlat",
          icon: "ic-play",
          run: () => callbacks.resumeAll && callbacks.resumeAll(),
        },
        {
          group: "Eylemler",
          title: "İndirme klasörünü aç",
          sub: "Windows Gezgini",
          icon: "ic-folder",
          run: () => callbacks.openFolder && callbacks.openFolder(),
        },
        {
          group: "Eylemler",
          title: "Bağlantı çubuğuna odaklan",
          sub: "Yeni URL yapıştır",
          icon: "ic-link",
          kbd: "Ctrl+L",
          run: () => callbacks.focusUrl && callbacks.focusUrl(),
        },
        {
          group: "Eylemler",
          title: "Liste / Izgara görünümünü değiştir",
          sub: "İndirme kartı yerleşimi",
          icon: "ic-grid",
          run: () => callbacks.toggleViewMode && callbacks.toggleViewMode(),
        },
      ];

      const downloads = callbacks.getDownloadsForPalette ? callbacks.getDownloadsForPalette() : [];
      return [...actions, ...downloads];
    }

    function renderResults() {
      if (!resultsEl) return;
      resultsEl.replaceChildren();
      const q = input.value;
      const all = buildItems();
      const scored = [];

      for (const item of all) {
        const mTitle = fuzzyMatch(q, item.title);
        const mSub = !mTitle && item.sub ? fuzzyMatch(q, item.sub) : null;
        if (mTitle) {
          scored.push({ item, score: mTitle.score + (item.group === "Eylemler" ? 5 : 0), indices: mTitle.indices });
        } else if (mSub) {
          scored.push({ item, score: mSub.score * 0.5, indices: [] });
        }
      }

      if (q.trim()) {
        scored.sort((a, b) => b.score - a.score);
      }
      renderedItems = scored.slice(0, 24);
      activeIdx = Math.min(activeIdx, Math.max(0, renderedItems.length - 1));

      if (renderedItems.length === 0) {
        const empty = document.createElement("div");
        empty.className = "cmd-empty";
        empty.textContent = "Eşleşen komut veya indirme bulunamadı.";
        resultsEl.appendChild(empty);
        return;
      }

      let lastGroup = "";
      const frag = document.createDocumentFragment();
      renderedItems.forEach((entry, idx) => {
        if (!q.trim() && entry.item.group !== lastGroup) {
          lastGroup = entry.item.group;
          const grp = document.createElement("div");
          grp.className = "cmd-group-label mono";
          grp.textContent = lastGroup;
          frag.appendChild(grp);
        }

        const btn = document.createElement("button");
        btn.type = "button";
        btn.className = `cmd-item${idx === activeIdx ? " active" : ""}`;
        btn.setAttribute("role", "option");
        btn.setAttribute("aria-selected", String(idx === activeIdx));

        const ic = document.createElement("span");
        ic.className = "cmd-item-icon";
        ic.appendChild(H.createIcon(entry.item.icon || "ic-bolt"));

        const body = document.createElement("span");
        body.className = "cmd-item-body";
        const titleEl = document.createElement("span");
        titleEl.className = "cmd-item-title";
        appendHighlighted(titleEl, entry.item.title, entry.indices);
        body.appendChild(titleEl);

        if (entry.item.sub) {
          const subEl = document.createElement("span");
          subEl.className = "cmd-item-sub mono";
          subEl.textContent = entry.item.sub;
          body.appendChild(subEl);
        }

        btn.append(ic, body);
        if (entry.item.kbd) {
          const k = document.createElement("kbd");
          k.textContent = entry.item.kbd;
          btn.appendChild(k);
        }

        btn.addEventListener("mouseenter", () => setActiveIndex(idx));
        btn.addEventListener("click", () => executeIndex(idx));
        frag.appendChild(btn);
      });
      resultsEl.appendChild(frag);
    }

    function setActiveIndex(idx) {
      if (!renderedItems.length) return;
      activeIdx = (idx + renderedItems.length) % renderedItems.length;
      const btns = resultsEl.querySelectorAll(".cmd-item");
      btns.forEach((b, i) => {
        const active = i === activeIdx;
        b.classList.toggle("active", active);
        b.setAttribute("aria-selected", String(active));
        if (active) b.scrollIntoView({ block: "nearest" });
      });
    }

    function executeIndex(idx) {
      const entry = renderedItems[idx];
      if (!entry) return;
      close();
      if (typeof entry.item.run === "function") entry.item.run();
    }

    function openPalette() {
      if (!overlay || isOpen) return;
      prevFocus = document.activeElement;
      isOpen = true;
      activeIdx = 0;
      input.value = "";
      overlay.classList.remove("hidden");
      renderResults();
      input.focus();
    }

    function close() {
      if (!overlay || !isOpen) return;
      isOpen = false;
      overlay.classList.add("hidden");
      if (prevFocus && typeof prevFocus.focus === "function") prevFocus.focus();
    }

    function init() {
      overlay = document.getElementById("cmd-palette-overlay");
      input = document.getElementById("cmd-palette-input");
      resultsEl = document.getElementById("cmd-palette-results");
      if (!overlay || !input || !resultsEl) return;

      const triggerBtn = document.getElementById("cmd-palette-trigger");
      if (triggerBtn) triggerBtn.addEventListener("click", openPalette);

      overlay.addEventListener("click", (e) => {
        if (e.target === overlay) close();
      });

      input.addEventListener("input", () => {
        activeIdx = 0;
        renderResults();
      });

      input.addEventListener("keydown", (e) => {
        if (e.key === "ArrowDown") {
          e.preventDefault();
          setActiveIndex(activeIdx + 1);
        } else if (e.key === "ArrowUp") {
          e.preventDefault();
          setActiveIndex(activeIdx - 1);
        } else if (e.key === "Enter") {
          e.preventDefault();
          executeIndex(activeIdx);
        } else if (e.key === "Escape") {
          e.preventDefault();
          close();
        }
      });

      document.addEventListener("keydown", (e) => {
        if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "k") {
          if (window.VDMPlayer && window.VDMPlayer.isOpen()) return;
          e.preventDefault();
          if (isOpen) close();
          else openPalette();
        } else if (isOpen && e.key === "Escape") {
          e.preventDefault();
          close();
        }
      });
    }

    return { init, open: openPalette, close, isOpen: () => isOpen };
  })();

  // ===== First-Run 3-Step Onboarding =====
  const onboarding = (() => {
    const STEPS = [
      {
        title: "VDM Kontrol Merkezine Hoş Geldiniz",
        desc: "Çok bağlantılı aria2c motoru, yüksek çözünürlüklü video/ses indirme ve dahili sinematik medya oynatıcı tek pencerede.",
        badge: "ADIM 1 / 3",
        art: "engine",
      },
      {
        title: "Bağlantı Yapıştırın veya Sürükleyip Bırakın",
        desc: "Herhangi bir ekranda Ctrl+V ile bağlantı yapıştırın, pencereye sürükleyin ya da Ctrl+K ile komut paletinden her şeye anında ulaşın.",
        badge: "ADIM 2 / 3",
        art: "drop",
      },
      {
        title: "Chrome Eklentisi ve Uygulama İçi Tarayıcı",
        desc: "Tarayıcı sekmesinden doğrudan sitelerde gezinin veya Ayarlar bölümünden Chrome eklentisini yükleyip tek tıkla indirme yakalayın.",
        badge: "ADIM 3 / 3",
        art: "browser",
      },
    ];

    let overlay = null;
    let stepIdx = 0;

    function buildStepArt(kind) {
      const svg = document.createElementNS(SVG_NS, "svg");
      svg.setAttribute("viewBox", "0 0 200 110");
      svg.setAttribute("width", "200");
      svg.setAttribute("height", "110");
      svg.setAttribute("class", "onb-art-svg");
      svg.setAttribute("aria-hidden", "true");

      const add = (tag, attrs) => {
        const n = document.createElementNS(SVG_NS, tag);
        for (const [k, v] of Object.entries(attrs)) n.setAttribute(k, v);
        svg.appendChild(n);
      };

      if (kind === "engine") {
        add("polygon", {
          points: "100,10 144,35 144,75 100,100 56,75 56,35",
          fill: "currentColor",
          "fill-opacity": "0.09",
          stroke: "currentColor",
          "stroke-width": "1.8",
        });
        add("path", {
          d: "M100 32v34m0 0l-14-14m14 14l14-14M78 76h44",
          fill: "none",
          stroke: "currentColor",
          "stroke-width": "2.6",
          "stroke-linecap": "round",
          "stroke-linejoin": "round",
        });
        add("circle", { cx: "36", cy: "55", r: "4", fill: "currentColor", opacity: "0.7" });
        add("circle", { cx: "164", cy: "55", r: "4", fill: "currentColor", opacity: "0.7" });
      } else if (kind === "drop") {
        add("rect", {
          x: "26",
          y: "18",
          width: "148",
          height: "74",
          rx: "12",
          fill: "currentColor",
          "fill-opacity": "0.06",
          stroke: "currentColor",
          "stroke-width": "1.6",
          "stroke-dasharray": "6 4",
        });
        add("rect", {
          x: "48",
          y: "36",
          width: "104",
          height: "18",
          rx: "5",
          fill: "currentColor",
          "fill-opacity": "0.14",
          stroke: "currentColor",
          "stroke-width": "1.2",
        });
        add("path", {
          d: "M64 68h72M78 78h44",
          stroke: "currentColor",
          "stroke-width": "2",
          "stroke-linecap": "round",
          opacity: "0.75",
        });
      } else {
        add("rect", {
          x: "24",
          y: "16",
          width: "152",
          height: "78",
          rx: "10",
          fill: "currentColor",
          "fill-opacity": "0.06",
          stroke: "currentColor",
          "stroke-width": "1.6",
        });
        add("line", { x1: "24", y1: "34", x2: "176", y2: "34", stroke: "currentColor", "stroke-width": "1.2", opacity: "0.45" });
        add("circle", { cx: "38", cy: "25", r: "3", fill: "currentColor" });
        add("circle", { cx: "50", cy: "25", r: "3", fill: "currentColor", opacity: "0.6" });
        add("polygon", { points: "92,50 116,64 92,78", fill: "currentColor" });
      }
      return svg;
    }

    function renderStep() {
      const step = STEPS[stepIdx];
      document.getElementById("onb-badge").textContent = step.badge;
      document.getElementById("onb-title").textContent = step.title;
      document.getElementById("onb-desc").textContent = step.desc;
      document.getElementById("onb-art").replaceChildren(buildStepArt(step.art));

      const dotsWrap = document.getElementById("onb-dots");
      dotsWrap.replaceChildren();
      STEPS.forEach((_, i) => {
        const d = document.createElement("span");
        d.className = `onb-dot${i === stepIdx ? " active" : ""}`;
        dotsWrap.appendChild(d);
      });

      const prevBtn = document.getElementById("onb-prev-btn");
      const nextBtn = document.getElementById("onb-next-btn");
      prevBtn.classList.toggle("hidden", stepIdx === 0);
      nextBtn.textContent = stepIdx === STEPS.length - 1 ? "Başla" : "İleri";
    }

    function finish() {
      H.setOnboardingDone();
      if (overlay) overlay.classList.add("hidden");
    }

    function open() {
      if (!overlay) return;
      stepIdx = 0;
      renderStep();
      overlay.classList.remove("hidden");
      document.getElementById("onb-next-btn").focus();
    }

    function init() {
      overlay = document.getElementById("onboarding-overlay");
      if (!overlay) return;

      document.getElementById("onb-skip-btn").addEventListener("click", finish);
      document.getElementById("onb-prev-btn").addEventListener("click", () => {
        if (stepIdx > 0) {
          stepIdx--;
          renderStep();
        }
      });
      document.getElementById("onb-next-btn").addEventListener("click", () => {
        if (stepIdx < STEPS.length - 1) {
          stepIdx++;
          renderStep();
        } else {
          finish();
        }
      });

      document.addEventListener("keydown", (e) => {
        if (!overlay.classList.contains("hidden") && e.key === "Escape") {
          e.preventDefault();
          finish();
        }
      });

      if (!H.isOnboardingDone()) {
        open();
      }
    }

    return { init, open, isOpen: () => Boolean(overlay && !overlay.classList.contains("hidden")) };
  })();

  function bindAppearanceSettings() {
    for (const btn of document.querySelectorAll("[data-accent]")) {
      btn.addEventListener("click", () => {
        const next = H.saveAppearancePrefs({ accent: btn.dataset.accent });
        applyAppearance(next);
      });
    }
    const animEl = document.getElementById("setting-animations");
    if (animEl) {
      animEl.addEventListener("change", () => {
        const next = H.saveAppearancePrefs({ animations: Boolean(animEl.checked) });
        applyAppearance(next);
      });
    }
    const compactEl = document.getElementById("setting-compact");
    if (compactEl) {
      compactEl.addEventListener("change", () => {
        const next = H.saveAppearancePrefs({ compact: Boolean(compactEl.checked) });
        applyAppearance(next);
      });
    }
  }

  function runViewTransition(updateFn) {
    if (animationsAllowed() && typeof document.startViewTransition === "function") {
      try {
        document.startViewTransition(() => updateFn());
        return;
      } catch (_) {}
    }
    updateFn();
  }

  function init(opts) {
    callbacks = opts || {};
    applyAppearance(H.getAppearancePrefs());
    ambient.init();
    initRipples();
    recentMenu.init();
    palette.init();
    onboarding.init();
    bindAppearanceSettings();
  }

  window.VDMUI = {
    init,
    applyAppearance,
    animationsAllowed,
    triggerCompletionBurst: burst.trigger,
    refreshRecentUrls: recentMenu.refresh,
    closeRecentUrls: recentMenu.close,
    openCommandPalette: palette.open,
    isCommandPaletteOpen: palette.isOpen,
    isOnboardingOpen: onboarding.isOpen,
    runViewTransition,
  };
})();
