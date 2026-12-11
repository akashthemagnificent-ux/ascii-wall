(function () {
  "use strict";

  const COLORS = { MONO: "#e8eef4", AMBER: "#ffb45a", MINT: "#7df1c6", PINK: "#ff86be" };
  const COLOR_KEYS = ["MONO", "AMBER", "MINT", "PINK"];
  const INTENSITY = [0.55, 1.0, 1.6];
  const INTENSITY_LABELS = ["SUBTLE", "BALANCED", "BOLD"];
  const REVEAL_SECONDS = 2.4;
  const SHIMMER_INK = 120;   // how much light the shimmer band adds

  const ARTS = [
    { name: "AFTER HOURS", src: __ART0__ },
    { name: "HOODED", src: __ART1__ },
    { name: "NIGHT SHIFT", src: __ART2__ },
    // The same animated GIF that ships in the app. The browser plays it, and
    // every new frame goes through the same converter.
    { name: "SIGNAL LOOP", src: __ART3__, animated: true }
  ];

  const cfg = {
    art: 0, custom: null, color: "MONO", intensity: 1,
    columns: 140, contrast: 1, brightness: 1, clock: true
  };

  const canvas = document.getElementById("screen");
  const ctx = canvas.getContext("2d", { alpha: false });
  const phone = document.getElementById("phone");

  let cw = 0, ch = 0, dpr = 1;
  let artCanvas = null, glowCanvas = null, bgCanvas = null, scanPattern = null, scrimGradient = null;
  let grid = null;
  let startTime = performance.now();
  let lastFrame = 0;
  let rain = [];
  let rebuildQueued = false;

  function mulberry32(seed) {
    let a = seed >>> 0;
    return function () {
      a |= 0; a = (a + 0x6D2B79F5) | 0;
      let t = Math.imul(a ^ (a >>> 15), 1 | a);
      t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
      return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    };
  }

  function fontFor(px) { return AsciiCore.fontFor(px); }

  function loadImage(src) {
    return new Promise((resolve, reject) => {
      const img = new Image();
      img.onload = () => resolve(img);
      img.onerror = reject;
      img.src = src;
    });
  }

  // ------------------------------------------------------------------ build

  function resize() {
    animCache.clear();
    gifIndex = -1;
    const rect = phone.getBoundingClientRect();
    dpr = Math.min(3, window.devicePixelRatio || 1);
    cw = Math.max(120, Math.round(rect.width * dpr));
    ch = Math.max(200, Math.round(rect.height * dpr));
    canvas.width = cw;
    canvas.height = ch;
    build();
  }

  // ---------------------------------------------------------------- GIF

  // The GIF is decoded here, frame by frame, with the same reader the app uses.
  // A browser can pause an animated <img>, and the frames must keep their real
  // delays, so the demo steps them itself.
  let gif = null;          // { frames: [canvas], delays: [ms], total }
  let customGif = null;    // the same, for a GIF the user picked
  let gifIndex = -1;

  function activeGif() {
    if (cfg.custom) return customGif;
    const art = ARTS[cfg.art];
    return art && art.animated ? gif : null;
  }

  function currentImage() {
    const g = activeGif();
    if (g) return g.frames[Math.max(0, Math.min(g.frames.length - 1, gifIndex))];
    if (cfg.custom) return cfg.custom.img;
    return ART_IMAGES[cfg.art];
  }

  // Small hook for the tests and for anyone poking at the page.
  window.__asciiState = () => ({
    gif: gif ? gif.frames.length : 0,
    customGif: customGif ? customGif.frames.length : 0,
    frame: gifIndex,
    art: cfg.art,
    columns: cfg.columns
  });

  function gifFrom(bytes) {
    const decoded = AsciiCore.decodeGif(bytes);
    if (!decoded || !decoded.frames.length) return null;
    let total = 0;
    for (let i = 0; i < decoded.delays.length; i++) total += decoded.delays[i];
    return { frames: decoded.frames, delays: decoded.delays, total: Math.max(20, total) };
  }

  // Converted frames are kept, so the second time round the loop is instant.
  const animCache = new Map();

  function cacheKey() {
    const g = activeGif();
    const frame = g ? "gif" + gifIndex : "still";
    return frame + "|" + cw + "x" + ch + "|" + cfg.columns + "|" +
      cfg.contrast.toFixed(2) + "|" + cfg.brightness.toFixed(2) + "|" + cfg.color;
  }

  function showGridInfo(animated) {
    document.getElementById("gridInfo").textContent =
      grid.cols + " \u00d7 " + grid.rows + " characters" + (animated ? "  \u00b7  live GIF" : "");
  }

  function build() {
    const img = currentImage();
    if (!img || !cw) return;

    const key = cacheKey();
    const hit = animCache.get(key);
    if (hit) {
      grid = hit.grid;
      artCanvas = hit.artCanvas;
      glowCanvas = hit.glowCanvas;
      showGridInfo(!!activeGif());
      return;
    }

    grid = AsciiCore.buildGrid(img, {
      w: cw, h: ch,
      cols: cfg.columns,
      contrast: cfg.contrast,
      brightness: cfg.brightness,
      focusX: cfg.focusX == null ? 0.5 : cfg.focusX,
      focusY: cfg.focusY == null ? 0.40 : cfg.focusY
    });

    // static ASCII layer: drawn once, blitted every frame
    artCanvas = document.createElement("canvas");
    artCanvas.width = cw;
    artCanvas.height = ch;
    const actx = artCanvas.getContext("2d");
    AsciiCore.drawStatic(actx, grid, COLORS[cfg.color]);

    // bloom: soft, downscaled copy
    glowCanvas = document.createElement("canvas");
    glowCanvas.width = Math.max(1, Math.round(cw / 5));
    glowCanvas.height = Math.max(1, Math.round(ch / 5));
    const gctx = glowCanvas.getContext("2d");
    gctx.imageSmoothingEnabled = true;
    gctx.drawImage(artCanvas, 0, 0, glowCanvas.width, glowCanvas.height);

    buildBackground();
    buildScanPattern();
    rain = [];
    document.getElementById("gridInfo").textContent =
      grid.cols + " × " + grid.rows + " characters";
  }

  function buildBackground() {
    bgCanvas = document.createElement("canvas");
    bgCanvas.width = cw;
    bgCanvas.height = ch;
    const b = bgCanvas.getContext("2d");
    const grad = b.createLinearGradient(0, 0, 0, ch);
    grad.addColorStop(0, "#05080c");
    grad.addColorStop(1, "#090f15");
    b.fillStyle = grad;
    b.fillRect(0, 0, cw, ch);
    const vg = b.createRadialGradient(cw * 0.5, ch * 0.4, 0, cw * 0.5, ch * 0.4, ch * 0.78);
    vg.addColorStop(0.45, "rgba(0,0,0,0)");
    vg.addColorStop(1, "rgba(0,0,0,0.59)");
    b.fillStyle = vg;
    b.fillRect(0, 0, cw, ch);
    scrimGradient = b.createLinearGradient(0, ch * 0.90, 0, ch);
    scrimGradient.addColorStop(0, "rgba(3,5,8,0)");
    scrimGradient.addColorStop(1, "rgba(3,5,8,0.97)");
  }

  function buildScanPattern() {
    const tile = document.createElement("canvas");
    tile.width = 1;
    tile.height = 4;
    const t = tile.getContext("2d");
    t.fillStyle = "rgba(0,0,0,0.19)";
    t.fillRect(0, 0, 1, 2);
    scanPattern = ctx.createPattern(tile, "repeat");
  }

  // ----------------------------------------------------------------- render

  function spawnDrop() {
    if (!grid || !grid.darkCols.length || rain.length > 26) return;
    const cols = grid.darkCols;
    rain.push({
      col: cols[Math.floor(Math.random() * cols.length)],
      y: -Math.random() * 6,
      speed: 3 + Math.random() * 5,
      len: 4 + Math.floor(Math.random() * 6)
    });
  }

  function drawRain(dt, t) {
    if (!grid) return;
    if (t < REVEAL_SECONDS + 0.4) return;
    const rate = 0.7 + INTENSITY[cfg.intensity] * 0.9;
    if (Math.random() < rate * dt) spawnDrop();
    const { cols, rows, cellW, cellH, fontPx, cells, glyphs } = grid;
    const levels = glyphs.length;
    ctx.font = fontFor(fontPx);
    ctx.fillStyle = COLORS[cfg.color];
    for (let d = rain.length - 1; d >= 0; d--) {
      const drop = rain[d];
      drop.y += drop.speed * dt;
      if (drop.y - drop.len > rows + 1) { rain.splice(d, 1); continue; }
      const head = Math.floor(drop.y);
      for (let k = 0; k < drop.len; k++) {
        const row = head - k;
        if (row < 0 || row >= rows) continue;
        if (cells[row * cols + drop.col] > 2) continue;
        const gi = Math.min(levels - 1, Math.abs((drop.col * 31 + row * 17 + k * 7) % (levels - 2)) + 1);
        const fade = 1 - k / drop.len;
        ctx.globalAlpha = Math.min(1, (0.14 + 0.47 * fade * (0.6 + 0.4 * INTENSITY[cfg.intensity])));
        ctx.fillText(glyphs[gi].ch, drop.col * cellW, row * cellH + cellH * 0.5 + fontPx * 0.34);
      }
    }
    ctx.globalAlpha = 1;
  }

  function drawClock(t) {
    if (!grid) return;
    const now = new Date();
    const day = now.toLocaleDateString("en-GB", { day: "2-digit", month: "short", year: "2-digit" })
      .toUpperCase();
    const time = now.toLocaleTimeString("en-GB", { hour: "2-digit", minute: "2-digit" });
    const text = "[ " + day + "  //  " + time + " ]";
    const size = grid.fontPx * 1.12;
    ctx.font = fontFor(size);
    const breathe = 0.85 + 0.15 * Math.sin(t * 0.9);
    ctx.fillStyle = COLORS[cfg.color];
    ctx.globalAlpha = Math.min(1, 0.84 * breathe);
    const width = ctx.measureText(text).width;
    ctx.fillText(text, (cw - width) * 0.5, ch - grid.fontPx * 3.0);
    ctx.globalAlpha = 1;
  }

  function drawGlitch(t, amp, revealY) {
    if (!grid || !artCanvas || revealY < ch * 0.6) return;
    const cycle = 8.4 - amp * 2.1;
    const phase = (t + 2.3) % cycle;
    if (phase > 0.17) return;
    const rnd = mulberry32(Math.floor((t + 2.3) / cycle) * 7919 + 13);
    const slices = 3 + Math.floor(amp * 2.5);
    ctx.save();
    ctx.beginPath();
    ctx.rect(0, 0, cw, revealY);
    ctx.clip();
    ctx.globalAlpha = Math.min(1, 0.59 + 0.24 * amp);
    for (let i = 0; i < slices; i++) {
      const sliceH = Math.max(2, Math.round(grid.cellH * (0.6 + rnd())));
      const sy = Math.floor(rnd() * Math.max(1, ch - sliceH));
      const dx = Math.round((rnd() - 0.5) * grid.cellW * (3 + 5 * amp));
      ctx.drawImage(artCanvas, 0, sy, cw, sliceH, dx, sy, cw, sliceH);
    }
    ctx.globalAlpha = 0.35;
    const ty = Math.floor(rnd() * ch);
    ctx.fillRect(0, ty, cw, Math.max(1, grid.cellH * 0.12));
    ctx.restore();
    ctx.globalAlpha = 1;
  }

  function render(now) {
    if (!bgCanvas || !artCanvas || !grid) return;
    const t = (now - startTime) / 1000;
    const dt = Math.min(0.12, (now - (lastFrame || now)) / 1000);
    lastFrame = now;
    const amp = INTENSITY[cfg.intensity];
    const { cols, rows, cellW, cellH, fontPx, cells, glyphs } = grid;
    const levels = glyphs.length;

    ctx.drawImage(bgCanvas, 0, 0);

    const reveal = Math.min(1, Math.max(0, t / REVEAL_SECONDS));
    const eased = 1 - Math.pow(1 - reveal, 3);
    const revealY = ch * eased;
    const settling = 1 - Math.min(1, t / 3.2);

    const bandRows = Math.min(18, Math.max(2, Math.round(rows * (0.035 + 0.018 * amp))));
    const travel = (t * rows / 8.5) % (rows + bandRows * 3);
    const bandCenter = travel - bandRows * 1.5;
    if (revealY > 0) {
      ctx.save();
      ctx.beginPath(); ctx.rect(0, 0, cw, revealY); ctx.clip();
      ctx.drawImage(artCanvas, 0, 0);
      ctx.restore();
    }

    // shimmer band: it lights the glyphs that are already there, so the
    // shape of the picture never changes and the band has no seam
    if (reveal > 0) {
      ctx.globalCompositeOperation = "lighter";
      const r0 = Math.max(0, Math.floor(bandCenter - bandRows));
      const r1 = Math.min(rows - 1, Math.ceil(bandCenter + bandRows));
      ctx.font = fontFor(fontPx);
      ctx.fillStyle = COLORS[cfg.color];
      ctx.textBaseline = "alphabetic";
      for (let row = r0; row <= r1; row++) {
        const y = row * cellH + cellH * 0.5 + fontPx * 0.34;
        if (y - cellH > revealY) continue;
        const edge = Math.min(1, Math.max(0, 1 - Math.abs(row - bandCenter) / bandRows));
        const taper = edge * edge * (3 - 2 * edge);
        if (taper <= 0.01) continue;
        const lift = Math.round(SHIMMER_INK * taper * (0.7 + 0.3 * amp));
        if (lift <= 2) continue;
        for (let col = 0; col < cols; col++) {
          const base = cells[row * cols + col];
          if (base <= 0) continue;
          const wave = Math.sin(col * 0.33 + row * 0.14 - t * 2.1);
          ctx.globalAlpha = Math.min(1, (lift * (0.55 + 0.45 * (0.5 + 0.5 * wave))) / 255);
          ctx.fillText(glyphs[base].ch, col * cellW, y);
        }
      }
      ctx.globalAlpha = 1;
      ctx.globalCompositeOperation = "source-over";
    }

    if (glowCanvas) {
      ctx.globalCompositeOperation = "lighter";
      ctx.globalAlpha = Math.min(1, 0.118 + 0.086 * amp + settling * 0.51);
      ctx.drawImage(glowCanvas, 0, 0, cw, ch);
      ctx.globalCompositeOperation = "source-over";
      ctx.globalAlpha = 1;
    }

    if (scanPattern) {
      ctx.save();
      const offset = (t * 7) % 4;
      ctx.translate(0, offset);
      ctx.globalAlpha = Math.min(1, (70 + 40 * amp) / 255);
      ctx.fillStyle = scanPattern;
      ctx.fillRect(0, -offset, cw, ch + offset);
      ctx.restore();
      ctx.globalAlpha = 1;
    }

    drawRain(dt, t);
    if (cfg.clock && reveal >= 1) {
      if (scrimGradient) {
        ctx.fillStyle = scrimGradient;
        ctx.fillRect(0, ch * 0.88, cw, ch * 0.12);
      }
      drawClock(t);
    }
    drawGlitch(t, amp, revealY);

    if (reveal < 1) {
      ctx.strokeStyle = COLORS[cfg.color];
      ctx.globalAlpha = Math.max(0, 0.59 * (1 - reveal));
      ctx.lineWidth = 2;
      ctx.beginPath();
      ctx.moveTo(0, revealY);
      ctx.lineTo(cw, revealY);
      ctx.stroke();
      ctx.globalAlpha = 1;
    }
  }

  function loop(now) {
    requestAnimationFrame(loop);
    if (now - lastFrame < 33) return;
    // Step the GIF with its own delays, then convert the frame that is due.
    const g = activeGif();
    if (g && cw && grid) {
      const elapsed = Math.max(0, (now - startTime) / 1000 - REVEAL_SECONDS) * 1000;
      let pos = elapsed % g.total;
      let idx = 0;
      while (idx < g.delays.length - 1 && pos >= g.delays[idx]) {
        pos -= g.delays[idx];
        idx++;
      }
      if (idx !== gifIndex) {
        gifIndex = idx;
        build();
      }
    }
    render(now);
  }

  // -------------------------------------------------------------------- UI

  const ART_IMAGES = [];

  function buildArtRow() {
    const row = document.getElementById("artRow");
    row.innerHTML = "";
    ARTS.forEach((art, i) => {
      const b = document.createElement("button");
      b.className = "thumbs" + (cfg.custom === null && cfg.art === i ? " on" : "");
      const img = document.createElement("img");
      img.src = art.src;
      img.alt = art.name;
      b.appendChild(img);
      b.onclick = () => { cfg.custom = null; cfg.focusX = 0.5; cfg.focusY = 0.40; cfg.art = i; rebuildAll(); };
      row.appendChild(b);
    });
    const custom = document.createElement("button");
    custom.className = "thumbs" + (cfg.custom ? " on" : "");
    custom.style.display = "flex";
    custom.style.alignItems = "center";
    custom.style.justifyContent = "center";
    custom.style.color = cfg.custom ? "#080a0c" : "#7a8894";
    custom.style.letterSpacing = ".1em";
    if (cfg.custom) {
      const img = document.createElement("img");
      img.src = cfg.custom.src;
      custom.appendChild(img);
      custom.style.padding = "3px";
    } else {
      custom.textContent = "YOUR IMAGE";
    }
    custom.onclick = () => document.getElementById("fileInput").click();
    row.appendChild(custom);
  }

  function buildChips(id, labels, activeIndex, onPick) {
    const row = document.getElementById(id);
    row.innerHTML = "";
    labels.forEach((label, i) => {
      const b = document.createElement("button");
      b.textContent = label;
      if (i === activeIndex) b.className = "on";
      b.onclick = () => { onPick(i); };
      row.appendChild(b);
    });
  }

  function wireSlider(id, outId, min, max, value, fmt, apply) {
    const el = document.getElementById(id);
    const out = document.getElementById(outId);
    el.min = min;
    el.max = max;
    el.value = value;
    out.textContent = fmt(value);
    el.oninput = () => {
      const v = +el.value;
      out.textContent = fmt(v);
      apply(v);
      queueRebuild();
    };
  }

  function queueRebuild() {
    if (rebuildQueued) return;
    rebuildQueued = true;
    requestAnimationFrame(() => {
      rebuildQueued = false;
      build();
      refreshUiState();
    });
  }

  function refreshUiState() {
    document.getElementById("colorRow").querySelectorAll("button").forEach((b, i) => {
      b.className = COLOR_KEYS[i] === cfg.color ? "on" : "";
    });
    document.getElementById("intensityRow").querySelectorAll("button").forEach((b, i) => {
      b.className = i === cfg.intensity ? "on" : "";
    });
    const clockBtn = document.getElementById("clockBtn");
    clockBtn.textContent = cfg.clock ? "ON" : "OFF";
    clockBtn.className = cfg.clock ? "on" : "";
  }

  function refreshControls() {
    buildArtRow();
    buildChips("colorRow", COLOR_KEYS, COLOR_KEYS.indexOf(cfg.color), (i) => {
      cfg.color = COLOR_KEYS[i]; build(); refreshUiState();
    });
    buildChips("intensityRow", INTENSITY_LABELS, cfg.intensity, (i) => {
      cfg.intensity = i; refreshUiState();
    });
    document.getElementById("clockBtn").onclick = () => {
      cfg.clock = !cfg.clock; refreshUiState();
    };
    wireSlider("density", "densityOut", 90, 200, cfg.columns,
      v => v + " columns", v => { cfg.columns = v; });
    wireSlider("contrast", "contrastOut", 60, 180, Math.round(cfg.contrast * 100),
      v => v + "%", v => { cfg.contrast = v / 100; });
    wireSlider("brightness", "brightnessOut", 70, 140, Math.round(cfg.brightness * 100),
      v => v + "%", v => { cfg.brightness = v / 100; });
    refreshUiState();
  }

  function rebuildAll() {
    animCache.clear();
    gifIndex = -1;
    build();
    startTime = performance.now();
    lastFrame = 0;
    rain = [];
    buildArtRow();
    refreshUiState();
  }

  document.getElementById("importBtn").onclick = () => document.getElementById("fileInput").click();
  document.getElementById("replayBtn").onclick = () => rebuildAll();
  document.getElementById("fileInput").addEventListener("change", async (e) => {
    const file = e.target.files && e.target.files[0];
    if (!file) return;
    const url = URL.createObjectURL(file);
    try {
      const buffer = await file.arrayBuffer();
      const bytes = new Uint8Array(buffer);
      const decoded = AsciiCore.isGif(bytes) ? gifFrom(bytes) : null;
      if (decoded) {
        customGif = decoded;
        cfg.custom = { src: url, img: null };
      } else {
        const img = await loadImage(url);
        customGif = null;
        cfg.custom = { src: url, img: img };
      }
      cfg.focusX = 0.5;
      cfg.focusY = 0.40;
      rebuildAll();
    } catch (err) {
      /* ignore bad files */
    }
  });

  // ------------------------------------------------------------------ start

  async function boot() {
    for (let i = 0; i < ARTS.length; i++) {
      try {
        ART_IMAGES[i] = await loadImage(ARTS[i].src);
      } catch (e) {
        ART_IMAGES[i] = null;
      }
    }
    try {
      const res = await fetch(ARTS[3].src);
      gif = gifFrom(new Uint8Array(await res.arrayBuffer()));
    } catch (e) {
      gif = null;
    }
    resize();
    refreshControls();
    requestAnimationFrame(loop);
  }

  if (window.ResizeObserver) {
    new ResizeObserver(() => resize()).observe(phone);
  } else {
    window.addEventListener("resize", resize);
  }
  boot();
})();
