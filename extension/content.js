(() => {
  "use strict";

  try {
    if (!document.documentElement) return;
    if (document.getElementById("vdm-ext-video-host")) return;

    const MIN_WIDTH = 200;
    const MIN_HEIGHT = 120;
    const HIDE_DELAY_MS = 1500;

    const host = document.createElement("div");
    host.id = "vdm-ext-video-host";
    host.style.cssText =
      "all:initial;position:absolute;top:0;left:0;width:0;height:0;z-index:2147483647;pointer-events:none;";
    document.documentElement.appendChild(host);

    const shadow = host.attachShadow({ mode: "closed" });

    const style = document.createElement("style");
    style.textContent = `
      :host {
        all: initial;
        font-family: "Segoe UI", system-ui, -apple-system, sans-serif;
      }
      .vdm-btn {
        position: absolute;
        top: 0;
        left: 0;
        transform: translateX(-100%);
        display: inline-flex;
        align-items: center;
        gap: 6px;
        padding: 6px 12px;
        border: 1px solid #021409;
        border-radius: 999px;
        background: linear-gradient(135deg, #00ff88, #22c55e);
        color: #021409;
        font-size: 12px;
        font-weight: 700;
        font-family: "Segoe UI", system-ui, -apple-system, sans-serif;
        line-height: 1.2;
        white-space: nowrap;
        cursor: pointer;
        pointer-events: auto;
        box-shadow: 0 4px 16px rgba(0, 255, 136, 0.38), 0 2px 8px rgba(0, 0, 0, 0.6);
        user-select: none;
        transition: filter 0.12s ease;
      }
      .vdm-btn:hover {
        filter: brightness(1.08);
      }
      .vdm-btn.hidden {
        display: none;
      }
      .vdm-arrow {
        font-size: 13px;
        font-weight: 800;
        line-height: 1;
      }
    `;
    shadow.appendChild(style);

    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = "vdm-btn hidden";

    const arrowSpan = document.createElement("span");
    arrowSpan.className = "vdm-arrow";
    arrowSpan.textContent = "↓";

    const labelSpan = document.createElement("span");
    labelSpan.textContent = "VDM ile indir";

    btn.appendChild(arrowSpan);
    btn.appendChild(labelSpan);
    shadow.appendChild(btn);

    const boundVideos = new WeakSet();
    let activeVideo = null;
    let hideTimer = null;
    let feedbackTimer = null;

    function clearHideTimer() {
      if (hideTimer !== null) {
        clearTimeout(hideTimer);
        hideTimer = null;
      }
    }

    function scheduleHide() {
      clearHideTimer();
      hideTimer = setTimeout(() => {
        hideTimer = null;
        btn.classList.add("hidden");
        activeVideo = null;
      }, HIDE_DELAY_MS);
    }

    function isEligibleVideo(video) {
      try {
        if (!video || !video.isConnected) return false;
        const rect = video.getBoundingClientRect();
        if (rect.width < MIN_WIDTH || rect.height < MIN_HEIGHT) return false;
        const cs = window.getComputedStyle(video);
        if (cs.display === "none" || cs.visibility === "hidden" || parseFloat(cs.opacity) === 0) {
          return false;
        }
        return true;
      } catch (_) {
        return false;
      }
    }

    function positionButton(video) {
      try {
        if (!host.isConnected && document.documentElement) {
          document.documentElement.appendChild(host);
        }
        if (!isEligibleVideo(video)) {
          btn.classList.add("hidden");
          return false;
        }
        const rect = video.getBoundingClientRect();
        const top = Math.max(4, rect.top + window.scrollY + 10);
        const rightX = Math.max(120, rect.right + window.scrollX - 10);
        btn.style.top = `${Math.round(top)}px`;
        btn.style.left = `${Math.round(rightX)}px`;
        return true;
      } catch (_) {
        return false;
      }
    }

    function showForVideo(video) {
      clearHideTimer();
      if (!positionButton(video)) return;
      activeVideo = video;
      btn.classList.remove("hidden");
    }

    btn.addEventListener("mouseenter", () => {
      clearHideTimer();
    });

    btn.addEventListener("mouseleave", () => {
      scheduleHide();
    });

    btn.addEventListener("click", (e) => {
      try {
        e.preventDefault();
        e.stopPropagation();
        if (!activeVideo) return;

        const src =
          typeof activeVideo.currentSrc === "string" ? activeVideo.currentSrc.trim() : "";
        const isDirectHttp = /^https?:\/\//i.test(src) && !/^blob:/i.test(src);
        const targetUrl = isDirectHttp ? src : location.href;

        chrome.runtime.sendMessage(
          {
            action: "send",
            url: targetUrl,
            referer: location.href,
            title: document.title || "",
            preferCaptured: !isDirectHttp,
          },
          () => {
            void chrome.runtime.lastError;
          }
        );

        if (feedbackTimer !== null) clearTimeout(feedbackTimer);
        labelSpan.textContent = "Gönderildi";
        feedbackTimer = setTimeout(() => {
          feedbackTimer = null;
          labelSpan.textContent = "VDM ile indir";
        }, 1200);
      } catch (_) {}
    });

    function bindVideo(video) {
      if (!video || boundVideos.has(video)) return;
      boundVideos.add(video);

      video.addEventListener("mouseenter", () => {
        showForVideo(video);
      });
      video.addEventListener("mouseleave", () => {
        scheduleHide();
      });
    }

    function scanVideos() {
      try {
        const videos = document.querySelectorAll("video");
        for (const v of videos) {
          bindVideo(v);
        }
      } catch (_) {}
    }

    scanVideos();

    let mutationTimer = null;
    const observer = new MutationObserver(() => {
      if (mutationTimer !== null) return;
      mutationTimer = setTimeout(() => {
        mutationTimer = null;
        scanVideos();
      }, 500);
    });
    observer.observe(document.documentElement, {
      childList: true,
      subtree: true,
    });

    let repositionScheduled = false;
    function onViewportChange() {
      if (!activeVideo || btn.classList.contains("hidden") || repositionScheduled) return;
      repositionScheduled = true;
      requestAnimationFrame(() => {
        repositionScheduled = false;
        if (activeVideo && !btn.classList.contains("hidden")) {
          positionButton(activeVideo);
        }
      });
    }

    window.addEventListener("scroll", onViewportChange, { passive: true });
    window.addEventListener("resize", onViewportChange, { passive: true });
  } catch (_) {}
})();
