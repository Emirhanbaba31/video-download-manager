(() => {
  "use strict";

  /**
   * VDM AETHER // Real-Time WebGL GLSL 3D Raymarched Refractive Liquid-Glass Engine
   * Physically-inspired Fresnel glass, RGB chromatic dispersion, studio softbox
   * environment reflections, 3 switchable 3D sculptures (Liquid Metaballs,
   * Twisted Crystal Torus, Fluid Wave Monolith), 360-deg interactive orbit drag,
   * cursor gravitational warp, per-tab 3D camera choreography, and live download
   * speed fluid dynamics. Runs 100% offline in WebView2 / Chromium WebGL.
   */
  const WebGL3D = (() => {
    let canvas = null;
    let gl = null;
    let program = null;
    let uniforms = {};
    let rafId = 0;
    let startTime = 0;
    let simTime = 0;
    let lastTs = 0;
    let compileOk = false;

    // Interactive 3D camera & physics state
    let orbitYaw = 0.25;
    let orbitPitch = 0.14;
    let velYaw = 0;
    let velPitch = 0;
    let dragging = false;
    let lastX = 0;
    let lastY = 0;

    let mouseX = 0;
    let mouseY = 0;
    let smoothMouseX = 0;
    let smoothMouseY = 0;

    // Per-tab camera choreography targets (sculpted framing above omnibar)
    const TAB_CAMERAS = {
      downloads: { x: 0.0, y: -0.34, z: 3.72, dim: 1.0 },
      library:   { x: 0.0, y: 0.05, z: 4.55, dim: 0.48 },
      browser:   { x: 0.65, y: 0.08, z: 4.35, dim: 0.46 },
      history:   { x: -0.65, y: 0.08, z: 4.35, dim: 0.44 },
      settings:  { x: 0.7, y: 0.05, z: 4.45, dim: 0.42 },
    };

    let camX = 0.0, targetCamX = 0.0;
    let camY = -0.34, targetCamY = -0.34;
    let camZ = 3.72, targetCamZ = 3.72;
    let camDim = 1.0, targetDim = 1.0;

    // Live telemetry & theme shader uniforms
    let energy = 0.0;
    let targetEnergy = 0.0;
    let analyzePulse = 0.0;
    let isAnalyzing = false;
    let completeFlash = 0.0;
    let shapeMode = 0; // 0: Liquid Metaballs, 1: Crystal Torus, 2: Fluid Wave
    let lightMode = 0.0;
    let smoothLight = 0.0;
    let accentR = 0.78, accentG = 0.86, accentB = 1.0;
    let secR = 0.52, secG = 0.68, secB = 0.98;

    const VERT_SRC = `
      attribute vec2 aPos;
      varying vec2 vUv;
      void main() {
        vUv = aPos * 0.5 + 0.5;
        gl_Position = vec4(aPos, 0.0, 1.0);
      }
    `;

    const FRAG_SRC = `
      precision highp float;

      varying vec2 vUv;

      uniform vec2 uRes;
      uniform float uTime;
      uniform vec2 uMouse;
      uniform vec2 uOrbit;
      uniform vec3 uCamOffset;
      uniform float uDim;
      uniform float uEnergy;
      uniform float uAnalyze;
      uniform float uFlash;
      uniform float uShape;
      uniform float uLight;
      uniform vec3 uAccent;
      uniform vec3 uAccent2;

      mat2 rot2(float a) {
        float c = cos(a), s = sin(a);
        return mat2(c, -s, s, c);
      }

      float smin(float a, float b, float k) {
        float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
        return mix(b, a, h) - k * h * (1.0 - h);
      }

      float sdSphere(vec3 p, float r) {
        return length(p) - r;
      }

      float sdTorus(vec3 p, vec2 t) {
        vec2 q = vec2(length(p.xz) - t.x, p.y);
        return length(q) - t.y;
      }

      // 3 Switchable Real-Time 3D Sculptures
      float mapScene(vec3 p) {
        // Apply user 360-deg orbit + gentle studio rotation
        p.xz *= rot2(uOrbit.x + uTime * 0.16);
        p.yz *= rot2(uOrbit.y + sin(uTime * 0.21) * 0.14);

        float t = uTime * (0.72 + uEnergy * 0.85);
        vec3 cursorPull = vec3(uMouse.x * 0.55, uMouse.y * 0.42, 0.25);

        if (uShape < 0.5) {
          // 0: Zero-Gravity Refractive Liquid Glass Metaballs
          float coreR = 0.62 + 0.04 * sin(t * 1.4) + uAnalyze * 0.05;
          float d = sdSphere(p, coreR);

          vec3 p1 = vec3(sin(t * 0.85) * 0.72, cos(t * 0.62) * 0.44, cos(t * 0.78) * 0.52);
          vec3 p2 = vec3(cos(t * 0.71 + 2.1) * 0.68, sin(t * 0.91 + 1.2) * 0.48, sin(t * 0.64) * 0.56);
          vec3 p3 = vec3(sin(t * 0.55 + 4.0) * 0.52, -cos(t * 0.79) * 0.58, cos(t * 0.88 + 2.0) * 0.46);
          vec3 p4 = mix(vec3(-0.66 * cos(t * 0.6), 0.34 * sin(t * 0.8), 0.45), cursorPull, 0.52);
          vec3 p5 = vec3(0.42 * sin(t * 1.15), 0.52 * cos(t * 0.95), -0.58 * sin(t * 0.7));

          d = smin(d, sdSphere(p - p1, 0.36 + uEnergy * 0.04), 0.44);
          d = smin(d, sdSphere(p - p2, 0.32), 0.42);
          d = smin(d, sdSphere(p - p3, 0.29), 0.38);
          d = smin(d, sdSphere(p - p4, 0.27), 0.46);
          d = smin(d, sdSphere(p - p5, 0.22), 0.34);

          // Subtle liquid surface tension ripples
          float wave = sin(p.x * 4.5 + t * 1.6) * cos(p.y * 4.5 - t * 1.3) * sin(p.z * 4.5 + t);
          d += wave * (0.014 + uEnergy * 0.022 + uAnalyze * 0.018);
          return d;
        } else if (uShape < 1.5) {
          // 1: Sculpted Twisted Optical Torus Knot
          vec3 q = p;
          q.xy *= rot2(t * 0.35);
          float angle = atan(q.z, q.x);
          float twist = sin(angle * 3.0 + t * 1.3) * 0.16;
          float twist2 = cos(angle * 2.0 - t * 0.9) * 0.11;
          vec3 tp = q;
          tp.y += twist;
          float d = sdTorus(tp, vec2(0.76 + twist2 * 0.45, 0.25 + 0.045 * sin(angle * 5.0 + t * 2.0)));
          // Floating inner liquid pearl reacting to cursor
          float pearl = sdSphere(p - cursorPull * 0.38, 0.24 + uEnergy * 0.04);
          d = smin(d, pearl, 0.24);
          // Fluted glass micro-ribs
          d += sin(angle * 12.0 + p.y * 9.0) * 0.008;
          return d;
        } else {
          // 2: Sculpted 3D Optical Liquid Wave Ribbon
          vec3 q = p;
          q.xz *= rot2(0.35);
          float bend = sin(q.x * 2.2 + t * 1.15) * 0.28 + cos(q.z * 2.4 - t * 0.95) * 0.22;
          float thickness = 0.22 + 0.06 * sin(length(q.xz) * 4.0 - t * 2.2);
          float ribbon = length(vec2(max(0.0, length(q.xz) - 0.95), q.y - bend)) - thickness;
          float orb1 = sdSphere(p - vec3(sin(t) * 0.55, 0.48 + cos(t * 1.2) * 0.1, cos(t) * 0.4), 0.22);
          float orb2 = sdSphere(p - cursorPull * 0.55, 0.19);
          float d = smin(ribbon, orb1, 0.32);
          d = smin(d, orb2, 0.35);
          return d;
        }
      }

      // Fast tetrahedron normal (4 taps)
      vec3 calcNormal(vec3 p) {
        vec2 e = vec2(0.0022, -0.0022);
        return normalize(
          e.xyy * mapScene(p + e.xyy) +
          e.yyx * mapScene(p + e.yyx) +
          e.yxy * mapScene(p + e.yxy) +
          e.xxx * mapScene(p + e.xxx)
        );
      }

      // Crisp Architectural Studio Softbox Environment Map
      vec3 sampleEnv(vec3 rd) {
        float y = rd.y;
        // Base studio gallery dome (Obsidian Velvet vs Apple Porcelain Daylight)
        vec3 darkTop = vec3(0.045, 0.055, 0.085);
        vec3 darkHoriz = mix(vec3(0.025, 0.03, 0.045), uAccent * 0.22, 0.38);
        vec3 darkBot = vec3(0.012, 0.014, 0.02);
        vec3 envDark = y > 0.0 ? mix(darkHoriz, darkTop, pow(y, 0.7)) : mix(darkHoriz, darkBot, pow(-y, 0.7));

        vec3 lightTop = vec3(0.96, 0.97, 0.99);
        vec3 lightHoriz = mix(vec3(0.88, 0.90, 0.94), uAccent * 0.35 + vec3(0.65), 0.35);
        vec3 lightBot = vec3(0.80, 0.82, 0.87);
        vec3 envLight = y > 0.0 ? mix(lightHoriz, lightTop, pow(y, 0.65)) : mix(lightHoriz, lightBot, pow(-y, 0.7));

        vec3 env = mix(envDark, envLight, uLight);

        // Overhead studio softbox strip 1 (crisp sculptural key light)
        float strip1 = smoothstep(0.76, 0.96, dot(rd, normalize(vec3(-0.48, 0.78, 0.40))));
        // Side studio softbox strip 2 (tinted prismatic rim light)
        float strip2 = smoothstep(0.68, 0.94, dot(rd, normalize(vec3(0.78, 0.24, -0.32))));
        // Lower bounce fill
        float strip3 = smoothstep(0.72, 0.95, dot(rd, normalize(vec3(-0.25, -0.72, 0.58))));

        vec3 keyCol = mix(vec3(0.95, 0.97, 1.0), vec3(1.0), uLight);
        vec3 rimCol = mix(uAccent * 1.35 + vec3(0.18, 0.26, 0.42), uAccent * 0.95 + vec3(0.32), uLight);
        vec3 fillCol = mix(uAccent2 * 1.25 + vec3(0.12), uAccent2 * 0.7 + vec3(0.42), uLight);

        env += keyCol * strip1 * mix(2.2, 1.25, uLight);
        env += rimCol * strip2 * mix(1.55, 1.0, uLight);
        env += fillCol * strip3 * mix(0.8, 0.55, uLight);
        return env;
      }

      // Soft studio backdrop behind the floating 3D sculpture
      vec3 sampleBackdrop(vec2 uv) {
        vec2 c = uv - vec2(0.5 + uCamOffset.x * 0.14, 0.56 - uCamOffset.y * 0.12);
        float d = length(c * vec2(uRes.x / max(1.0, uRes.y), 1.0));

        vec3 darkBg = vec3(0.022, 0.025, 0.036);
        darkBg += uAccent * 0.085 * exp(-d * 2.1);
        darkBg += uAccent2 * 0.055 * exp(-length(c - vec2(0.24, -0.18)) * 2.6);

        vec3 lightBg = vec3(0.955, 0.96, 0.975);
        lightBg = mix(lightBg, mix(vec3(0.92, 0.94, 0.98), uAccent * 0.22 + vec3(0.78), 0.35), exp(-d * 1.8) * 0.45);

        return mix(darkBg, lightBg, uLight);
      }

      void main() {
        vec2 uv = (gl_FragCoord.xy - 0.5 * uRes) / min(uRes.x, uRes.y);
        vec3 bg = sampleBackdrop(vUv);

        // Camera setup with smooth per-tab choreography & cursor parallax
        vec3 ro = vec3(
          uCamOffset.x + uMouse.x * 0.22,
          uCamOffset.y + uMouse.y * 0.16,
          uCamOffset.z
        );
        vec3 ta = vec3(uCamOffset.x * 0.35, uCamOffset.y * 0.35, 0.0);
        vec3 ww = normalize(ta - ro);
        vec3 uu = normalize(cross(ww, vec3(0.0, 1.0, 0.0)));
        vec3 vv = cross(uu, ww);
        vec3 rd = normalize(uv.x * uu + uv.y * vv + 1.85 * ww);

        // Raymarch
        float t = 0.0;
        float hit = 0.0;
        float closest = 10.0;
        for (int i = 0; i < 64; i++) {
          vec3 p = ro + rd * t;
          float d = mapScene(p);
          closest = min(closest, d);
          if (d < 0.0022) {
            hit = 1.0;
            break;
          }
          if (t > 9.0) break;
          t += d * 0.88;
        }

        vec3 col = bg;

        if (hit > 0.5) {
          vec3 p = ro + rd * t;
          vec3 n = calcNormal(p);
          vec3 v = -rd;
          float ndv = clamp(dot(n, v), 0.0, 1.0);

          // Fresnel Schlick (optical glass / liquid crystal curve)
          float fresnel = pow(1.0 - ndv, 3.4);

          // Chromatic dispersion: R, G, B refract at distinct IOR values!
          float disp = 0.045 + uEnergy * 0.03 + uAnalyze * 0.025;
          vec3 refrR = refract(rd, n, 1.0 / (1.16 - disp));
          vec3 refrG = refract(rd, n, 1.0 / 1.16);
          vec3 refrB = refract(rd, n, 1.0 / (1.16 + disp));

          vec3 envRefr = vec3(
            sampleEnv(refrR).r,
            sampleEnv(refrG).g,
            sampleEnv(refrB).b
          );

          // Mirror studio reflection
          vec3 reflDir = reflect(rd, n);
          vec3 envRefl = sampleEnv(reflDir);

          // Subtle physical iridescent prism film along grazing angles
          float iridPhase = (1.0 - ndv) * 4.2 + uTime * 0.35;
          vec3 irid = 0.5 + 0.5 * cos(iridPhase + vec3(0.0, 2.094, 4.188));
          vec3 prismTint = mix(uAccent, irid, 0.42);

          // Deep optical glass absorption & internal core luminance
          float thickness = smoothstep(0.0, 1.0, ndv);
          vec3 glassBody = mix(
            envRefr * mix(vec3(0.85, 0.90, 0.98), uAccent * 0.55 + vec3(0.55), 0.42),
            envRefr * mix(vec3(0.92, 0.94, 0.99), uAccent * 0.35 + vec3(0.72), 0.35),
            uLight
          );

          // Crisp specular studio highlights
          vec3 l1 = normalize(vec3(-0.45, 0.78, 0.55));
          vec3 l2 = normalize(vec3(0.72, 0.22, 0.42));
          float spec1 = pow(max(dot(reflect(-l1, n), v), 0.0), 64.0);
          float spec2 = pow(max(dot(reflect(-l2, n), v), 0.0), 32.0);

          vec3 surf = mix(glassBody, envRefl, clamp(0.24 + fresnel * 0.72, 0.0, 0.95));
          surf += prismTint * fresnel * mix(0.68, 0.44, uLight);
          surf += vec3(1.0) * spec1 * mix(1.25, 0.85, uLight);
          surf += uAccent2 * spec2 * mix(0.65, 0.35, uLight);
          surf += uAccent * (uFlash * 0.45 + uAnalyze * 0.14 * (0.5 + 0.5 * sin(uTime * 8.0)));

          // Subtle subsurface rim depth in dark mode
          if (uLight < 0.5) {
            surf *= mix(0.72, 1.05, 1.0 - thickness * 0.32);
          }

          col = mix(bg, surf, uDim);
        } else {
          // Whisper optical halo around the silhouette (never harsh neon!)
          float halo = exp(-closest * 4.5) * mix(0.22, 0.12, uLight) * uDim;
          col += mix(uAccent, uAccent2, 0.4) * halo;
        }

        // ACES-like gentle filmic tone curve (prevents harsh clipping)
        col = (col * (2.51 * col + 0.03)) / (col * (2.43 * col + 0.59) + 0.14);
        col = clamp(col, 0.0, 1.0);

        // Subtle vignette for dark mode focus
        float vig = 1.0 - dot((vUv - 0.5) * 1.1, (vUv - 0.5) * 1.1) * mix(0.32, 0.08, uLight);
        col *= vig;

        gl_FragColor = vec4(col, 1.0);
      }
    `;

    function compileShader(type, src) {
      const sh = gl.createShader(type);
      gl.shaderSource(sh, src);
      gl.compileShader(sh);
      if (!gl.getShaderParameter(sh, gl.COMPILE_STATUS)) {
        const log = gl.getShaderInfoLog(sh);
        console.error("VDM WebGL3D shader compile error:", log);
        gl.deleteShader(sh);
        return null;
      }
      return sh;
    }

    function initGL() {
      if (!canvas) return false;
      gl = canvas.getContext("webgl", {
        alpha: false,
        antialias: false,
        depth: false,
        stencil: false,
        powerPreference: "high-performance",
      }) || canvas.getContext("experimental-webgl");
      if (!gl) return false;

      const vs = compileShader(gl.VERTEX_SHADER, VERT_SRC);
      const fs = compileShader(gl.FRAGMENT_SHADER, FRAG_SRC);
      if (!vs || !fs) return false;

      program = gl.createProgram();
      gl.attachShader(program, vs);
      gl.attachShader(program, fs);
      gl.linkProgram(program);
      if (!gl.getProgramParameter(program, gl.LINK_STATUS)) {
        console.error("VDM WebGL3D program link error:", gl.getProgramInfoLog(program));
        return false;
      }

      gl.useProgram(program);

      const buf = gl.createBuffer();
      gl.bindBuffer(gl.ARRAY_BUFFER, buf);
      gl.bufferData(
        gl.ARRAY_BUFFER,
        new Float32Array([-1, -1, 1, -1, -1, 1, -1, 1, 1, -1, 1, 1]),
        gl.STATIC_DRAW
      );
      const posLoc = gl.getAttribLocation(program, "aPos");
      gl.enableVertexAttribArray(posLoc);
      gl.vertexAttribPointer(posLoc, 2, gl.FLOAT, false, 0, 0);

      const names = [
        "uRes", "uTime", "uMouse", "uOrbit", "uCamOffset",
        "uDim", "uEnergy", "uAnalyze", "uFlash", "uShape",
        "uLight", "uAccent", "uAccent2",
      ];
      uniforms = {};
      for (const n of names) {
        uniforms[n] = gl.getUniformLocation(program, n);
      }

      compileOk = true;
      return true;
    }

    function parseRgbStr(rgbStr, fallback) {
      if (typeof rgbStr !== "string") return fallback;
      const parts = rgbStr.split(",").map((v) => parseFloat(v.trim()) / 255);
      if (parts.length === 3 && parts.every((n) => isFinite(n))) return parts;
      return fallback;
    }

    function syncTheme() {
      const H = window.VDMHelpers;
      if (!H) return;
      const prefs = H.getAppearancePrefs();
      const theme = H.resolveAccentTheme(prefs.accent, prefs.customColor);
      const a1 = parseRgbStr(theme.rgb, [0.78, 0.86, 1.0]);
      const a2 = parseRgbStr(theme.secondaryRgb, [0.52, 0.68, 0.98]);
      accentR = a1[0]; accentG = a1[1]; accentB = a1[2];
      secR = a2[0]; secG = a2[1]; secB = a2[2];
      lightMode = prefs.surface === "porcelain" ? 1.0 : 0.0;

      if (prefs.backdrop === "prism") shapeMode = 1;
      else if (prefs.backdrop === "aurora") shapeMode = 2;
      else shapeMode = 0;

      for (const btn of document.querySelectorAll("[data-shape-pick]")) {
        const active = btn.dataset.shapePick === (prefs.backdrop || "minimal");
        btn.classList.toggle("active", active);
        btn.setAttribute("aria-pressed", String(active));
      }
    }

    function animationsAllowed() {
      if (window.VDMUI && typeof window.VDMUI.animationsAllowed === "function") {
        return window.VDMUI.animationsAllowed();
      }
      return !document.body.classList.contains("no-animations");
    }

    function resize() {
      if (!canvas || !gl) return;
      // Render at crisp balanced resolution scale (up to 1.25x DPR) for silky 60fps on every GPU
      const dpr = Math.min(window.devicePixelRatio || 1, 1.25);
      const w = Math.max(320, Math.floor(window.innerWidth * dpr));
      const h = Math.max(240, Math.floor(window.innerHeight * dpr));
      if (canvas.width !== w || canvas.height !== h) {
        canvas.width = w;
        canvas.height = h;
        gl.viewport(0, 0, w, h);
      }
    }

    function drawFrame() {
      if (!compileOk || !gl || !program) return;
      resize();
      gl.useProgram(program);
      gl.uniform2f(uniforms.uRes, canvas.width, canvas.height);
      gl.uniform1f(uniforms.uTime, simTime);
      gl.uniform2f(uniforms.uMouse, smoothMouseX, smoothMouseY);
      gl.uniform2f(uniforms.uOrbit, orbitYaw, orbitPitch);
      gl.uniform3f(uniforms.uCamOffset, camX, camY, camZ);
      gl.uniform1f(uniforms.uDim, camDim);
      gl.uniform1f(uniforms.uEnergy, energy);
      gl.uniform1f(uniforms.uAnalyze, analyzePulse);
      gl.uniform1f(uniforms.uFlash, completeFlash);
      gl.uniform1f(uniforms.uShape, shapeMode);
      gl.uniform1f(uniforms.uLight, smoothLight);
      gl.uniform3f(uniforms.uAccent, accentR, accentG, accentB);
      gl.uniform3f(uniforms.uAccent2, secR, secG, secB);
      gl.drawArrays(gl.TRIANGLES, 0, 6);
    }

    function loop(ts) {
      if (!animationsAllowed() || document.visibilityState === "hidden") {
        rafId = 0;
        drawFrame();
        return;
      }
      if (!lastTs) lastTs = ts;
      const dt = Math.min(0.05, Math.max(0.001, (ts - lastTs) / 1000));
      lastTs = ts;

      simTime += dt;

      // Smooth camera flight between tabs
      const lerpCam = Math.min(1, dt * 4.2);
      camX += (targetCamX - camX) * lerpCam;
      camY += (targetCamY - camY) * lerpCam;
      camZ += (targetCamZ - camZ) * lerpCam;
      camDim += (targetDim - camDim) * lerpCam;
      smoothLight += (lightMode - smoothLight) * Math.min(1, dt * 5.0);

      // Smooth mouse gravity
      smoothMouseX += (mouseX - smoothMouseX) * Math.min(1, dt * 6.5);
      smoothMouseY += (mouseY - smoothMouseY) * Math.min(1, dt * 6.5);

      // Orbit inertia
      if (!dragging) {
        orbitYaw += velYaw * dt;
        orbitPitch = Math.max(-1.1, Math.min(1.1, orbitPitch + velPitch * dt));
        velYaw *= Math.pow(0.06, dt);
        velPitch *= Math.pow(0.06, dt);
      }

      // Live energy & scan smoothing
      energy += (targetEnergy - energy) * Math.min(1, dt * 3.5);
      analyzePulse += ((isAnalyzing ? 1.0 : 0.0) - analyzePulse) * Math.min(1, dt * 5.0);
      if (completeFlash > 0) completeFlash = Math.max(0, completeFlash - dt * 1.1);

      drawFrame();
      rafId = requestAnimationFrame(loop);
    }

    function start() {
      if (!compileOk) return;
      syncTheme();
      drawFrame();
      if (animationsAllowed() && document.visibilityState !== "hidden" && !rafId) {
        lastTs = 0;
        rafId = requestAnimationFrame(loop);
      }
    }

    function init() {
      canvas = document.getElementById("webgl-3d-canvas");
      if (!canvas) return;
      if (!initGL()) {
        canvas.classList.add("hidden");
        return;
      }

      syncTheme();
      startTime = performance.now();

      window.addEventListener("pointermove", (e) => {
        mouseX = (e.clientX / Math.max(1, window.innerWidth)) * 2 - 1;
        mouseY = -((e.clientY / Math.max(1, window.innerHeight)) * 2 - 1);
        if (dragging) {
          const dx = e.clientX - lastX;
          const dy = e.clientY - lastY;
          lastX = e.clientX;
          lastY = e.clientY;
          orbitYaw += dx * 0.009;
          orbitPitch = Math.max(-1.1, Math.min(1.1, orbitPitch + dy * 0.008));
          velYaw = dx * 0.16;
          velPitch = dy * 0.12;
          if (!rafId) drawFrame();
        }
      }, { passive: true });

      const stageHandle = document.getElementById("stage-3d-handle");
      const bindDragTarget = (el) => {
        if (!el) return;
        el.addEventListener("pointerdown", (e) => {
          if (e.target.closest("button, input, a, select, textarea")) return;
          dragging = true;
          lastX = e.clientX;
          lastY = e.clientY;
          el.classList.add("is-dragging");
          try { el.setPointerCapture(e.pointerId); } catch (_) {}
        });
        const stopDrag = () => {
          dragging = false;
          el.classList.remove("is-dragging");
        };
        el.addEventListener("pointerup", stopDrag);
        el.addEventListener("pointercancel", stopDrag);
        el.addEventListener("dblclick", (e) => {
          if (e.target.closest("button")) return;
          velYaw = 4.6;
          completeFlash = 0.6;
          start();
        });
      };
      bindDragTarget(stageHandle);

      // Quick 3D Sculpture shape switchers right on the open stage
      for (const btn of document.querySelectorAll("[data-shape-pick]")) {
        btn.addEventListener("click", () => {
          const H = window.VDMHelpers;
          if (!H) return;
          const next = H.saveAppearancePrefs({ backdrop: btn.dataset.shapePick });
          if (window.VDMUI) window.VDMUI.applyAppearance(next);
        });
      }

      window.addEventListener("resize", () => {
        if (!rafId) drawFrame();
      });

      document.addEventListener("visibilitychange", () => {
        if (document.visibilityState === "hidden") {
          if (rafId) { cancelAnimationFrame(rafId); rafId = 0; }
        } else {
          start();
        }
      });

      start();
    }

    function setTab(tabName) {
      const cfg = TAB_CAMERAS[tabName] || TAB_CAMERAS.downloads;
      targetCamX = cfg.x;
      targetCamY = cfg.y;
      targetCamZ = cfg.z;
      targetDim = cfg.dim;
      velYaw += 0.9; // gentle choreographed camera swing
      if (!rafId) drawFrame();
    }

    function setTelemetry({ speedBps, activeCount } = {}) {
      if (typeof speedBps === "number" && isFinite(speedBps)) {
        targetEnergy = speedBps > 0 ? Math.min(1.5, 0.25 + Math.log10(1 + speedBps / 50000) * 0.48) : (activeCount > 0 ? 0.22 : 0.0);
      } else if (typeof activeCount === "number") {
        targetEnergy = activeCount > 0 ? Math.max(targetEnergy, 0.22) : 0.0;
      }
    }

    function setAnalyzing(flag) {
      isAnalyzing = Boolean(flag);
      if (isAnalyzing) {
        velYaw += 1.8;
        start();
      }
    }

    function pulseComplete() {
      completeFlash = 1.0;
      velYaw += 3.2;
      start();
    }

    return {
      init,
      onThemeOrMotionChange: start,
      setTab,
      setTelemetry,
      setAnalyzing,
      pulseComplete,
      isReady: () => compileOk,
    };
  })();

  window.VDMWebGL3D = WebGL3D;
})();
