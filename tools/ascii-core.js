/* ASCII Wall — picture converter.
 *
 * Shared by the offline demo and (ported 1:1) by the Android renderer.
 *
 * Pipeline:
 *   1. cover-crop the photo to the screen aspect, centred on the subject
 *   2. downscale with a good filter to a supersampled grid (S x S per cell)
 *   3. tone: percentile auto-levels, local contrast (unsharp), gamma, S-curve
 *   4. per cell: mean tone + edge direction
 *   5. glyph: the character whose measured ink weight is closest to the tone,
 *      ties broken by how well its stroke direction matches the local edge
 */
(function (global) {
  "use strict";

  // Characters that read as texture, not as words. Sorted at runtime by the
  // ink each one actually puts on screen, so the ramp is exact for the font.
  var GLYPHS = " .`':-=+*oxX#%@|/\\8B&W";

  var LINE_SPACING = 0.92;   // line pitch / font size (tight, so rows join up)
  var SUPERSAMPLE = 3;       // samples per cell, each way
  var BLACK_PCT = 0.02;
  var WHITE_PCT = 0.995;
  var LOCAL_RADIUS = 1.2;    // unsharp radius, in cells
  var LOCAL_AMOUNT = 0.45;   // unsharp strength
  var GAMMA = 1.0;           // fixed trim on top of the auto curve
  var TOE = 0.03;            // hard floor under the ramp
  var DITHER = 0.45;         // fraction of one ramp step, breaks flat bands
  var S_CURVE = 0.12;        // how much of a soft S is mixed in
  var ORIENT_W = 0.7;        // edge-direction tie-break, in ramp steps
  var SHELF = 0.06;          // black shelf: the dark background goes empty
  var BODY = 0.85;           // tone -> ink gain, gives the face body
  var KNEE = 0.72;           // where the highlight shoulder starts to bend
  var DETAIL = 0.90;         // how much cell-scale detail is mixed back in
  var INK_CEILING = 0.85;    // ink never goes past this share of the ramp

  /* Soft highlight shoulder: continuous at KNEE with slope 1, and it bends
   * towards white instead of clipping, so bright areas keep their shape. */
  function shoulder(x) {
    if (x <= KNEE) return clamp01(x);
    var over = (x - KNEE) / (1 - KNEE);
    return clamp01(KNEE + (1 - KNEE) * (1 - Math.exp(-over)));
  }

  /* Deterministic per-cell noise. An ordered pattern lines up into visible
   * stripes on a flat wall; noise does not. */
  function hash01(x, y) {
    var h = Math.imul(x + 1, 0x27d4eb2d) ^ Math.imul(y + 1, 0x165667b1);
    h = Math.imul(h ^ (h >>> 15), 0x2545f491);
    h ^= h >>> 13;
    return (h & 0xFFFFFF) / 0xFFFFFF;
  }

  function fontFor(px) {
    return px.toFixed(2) + 'px ui-monospace, "SFMono-Regular", Menlo, Consolas, monospace';
  }

  function clamp01(v) { return v < 0 ? 0 : v > 1 ? 1 : v; }

  function percentile(sorted, p) {
    var i = Math.floor(sorted.length * p);
    if (i < 0) i = 0;
    if (i > sorted.length - 1) i = sorted.length - 1;
    return sorted[i];
  }

  /* Measure the ink weight and stroke direction of every glyph at the real
   * cell size. Coverage is the mean alpha of the drawn cell, so it is exactly
   * "how much ink this character puts on screen". */
  function measureGlyphs(cellW, cellH, fontPx) {
    var W = Math.max(2, Math.ceil(cellW));
    var H = Math.max(2, Math.ceil(cellH));
    var c = document.createElement("canvas");
    c.width = W; c.height = H;
    var g = c.getContext("2d", { willReadFrequently: true });
    var base = cellH * 0.5 + fontPx * 0.34;
    var font = fontFor(fontPx);
    var out = [];
    for (var k = 0; k < GLYPHS.length; k++) {
      var ch = GLYPHS[k];
      g.clearRect(0, 0, W, H);
      g.fillStyle = "#fff";
      g.font = font;
      g.textBaseline = "alphabetic";
      g.fillText(ch, 0, base);
      var d = g.getImageData(0, 0, W, H).data;
      var a = new Float32Array(W * H);
      var sum = 0;
      for (var i = 0; i < W * H; i++) { a[i] = d[i * 4 + 3] / 255; sum += a[i]; }
      var cov = sum / (W * H);
      var Jxx = 0, Jyy = 0, Jxy = 0;
      for (var y = 1; y < H - 1; y++) {
        for (var x = 1; x < W - 1; x++) {
          var p = y * W + x;
          var gx = (a[p + 1] - a[p - 1]) * 0.5;
          var gy = (a[p + W] - a[p - W]) * 0.5;
          Jxx += gx * gx; Jyy += gy * gy; Jxy += gx * gy;
        }
      }
      var tr = Jxx + Jyy;
      var det = Jxx * Jyy - Jxy * Jxy;
      var disc = Math.sqrt(Math.max(0, tr * tr * 0.25 - det));
      var l1 = tr * 0.5 + disc, l2 = tr * 0.5 - disc;
      var aniso = l1 > 1e-9 ? (l1 - l2) / (l1 + l2) : 0;
      var ang = 0.5 * Math.atan2(2 * Jxy, Jxx - Jyy);
      out.push({
        ch: ch,
        cov: cov,
        ux: Math.cos(ang + Math.PI / 2),
        uy: Math.sin(ang + Math.PI / 2),
        aniso: aniso
      });
    }
    out.sort(function (p, q) { return p.cov - q.cov; });
    return out;
  }

  /* Separable box blur over a float image, sliding window. */
  function boxBlur(src, w, h, r) {
    if (r < 1) return src.slice();
    var tmp = new Float32Array(w * h);
    var out = new Float32Array(w * h);
    var inv = 1 / (2 * r + 1);
    for (var y = 0; y < h; y++) {
      var row = y * w;
      var acc = 0;
      for (var k = -r; k <= r; k++) acc += src[row + Math.min(w - 1, Math.max(0, k))];
      for (var x = 0; x < w; x++) {
        tmp[row + x] = acc * inv;
        acc -= src[row + Math.min(w - 1, Math.max(0, x - r))];
        acc += src[row + Math.min(w - 1, Math.max(0, x + r + 1))];
      }
    }
    for (var x2 = 0; x2 < w; x2++) {
      var acc2 = 0;
      for (var k2 = -r; k2 <= r; k2++) acc2 += tmp[Math.min(h - 1, Math.max(0, k2)) * w + x2];
      for (var y2 = 0; y2 < h; y2++) {
        out[y2 * w + x2] = acc2 * inv;
        acc2 -= tmp[Math.min(h - 1, Math.max(0, y2 - r)) * w + x2];
        acc2 += tmp[Math.min(h - 1, Math.max(0, y2 + r + 1)) * w + x2];
      }
    }
    return out;
  }

  /* Build the character grid for one image. */
  function buildGrid(img, opt) {
    var w = opt.w, h = opt.h;
    var cols = Math.max(24, Math.round(opt.cols));
    var cellW = w / cols;

    var probe = document.createElement("canvas").getContext("2d");
    probe.font = fontFor(100);
    var adv = (probe.measureText("M").width / 100) || 0.6;
    var fontPx = cellW / adv;
    var lineH = fontPx * LINE_SPACING;
    var rows = Math.max(1, Math.round(h / lineH));
    var cellH = h / rows;

    var S = SUPERSAMPLE;
    var ww = cols * S, wh = rows * S;

    // --- cover crop to the screen aspect, centred on the subject
    var targetAspect = w / h;
    var cropW = img.width, cropH = img.width / targetAspect;
    if (cropH > img.height) { cropH = img.height; cropW = img.height * targetAspect; }
    var fx = opt.focusX == null ? 0.5 : opt.focusX;
    var fy = opt.focusY == null ? 0.42 : opt.focusY;
    var cropX = (img.width - cropW) * fx;
    var cropY = (img.height - cropH) * fy;
    cropX = Math.min(Math.max(0, cropX), img.width - cropW);
    cropY = Math.min(Math.max(0, cropY), img.height - cropH);

    var work = document.createElement("canvas");
    work.width = ww; work.height = wh;
    var wctx = work.getContext("2d", { willReadFrequently: true });
    wctx.imageSmoothingEnabled = true;
    wctx.imageSmoothingQuality = "high";
    wctx.drawImage(img, cropX, cropY, cropW, cropH, 0, 0, ww, wh);
    var data = wctx.getImageData(0, 0, ww, wh).data;

    var n = ww * wh;
    var lum = new Float32Array(n);
    for (var i = 0; i < n; i++) {
      var r = data[i * 4] / 255, g = data[i * 4 + 1] / 255, b = data[i * 4 + 2] / 255;
      var al = data[i * 4 + 3] / 255;
      lum[i] = (0.2126 * r + 0.7152 * g + 0.0722 * b) * al;
    }

    // --- auto levels, weighted towards the middle of the frame so the
    //     subject sets the range and a bright window cannot crush the face
    var fxc = (opt.focusX == null ? 0.5 : opt.focusX) * ww;
    var fyc = (opt.focusY == null ? 0.42 : opt.focusY) * wh;
    var sx2 = 2 * (0.34 * ww) * (0.34 * ww);
    var sy2 = 2 * (0.34 * wh) * (0.34 * wh);
    var hist = new Float64Array(256);
    var total = 0;
    for (var yy = 0; yy < wh; yy++) {
      var dy = yy - fyc;
      var wy = Math.exp(-(dy * dy) / sy2);
      for (var xx = 0; xx < ww; xx++) {
        var dx = xx - fxc;
        var wt = wy * Math.exp(-(dx * dx) / sx2);
        var bin = Math.min(255, Math.max(0, Math.round(lum[yy * ww + xx] * 255)));
        hist[bin] += wt;
        total += wt;
      }
    }
    var accW = 0, lo = -1, hi = -1, mid = -1;
    for (var b2 = 0; b2 < 256; b2++) {
      accW += hist[b2];
      if (lo < 0 && accW >= total * BLACK_PCT) lo = b2;
      if (mid < 0 && accW >= total * 0.40) mid = b2;
      if (hi < 0 && accW >= total * WHITE_PCT) hi = b2;
    }
    var black = (lo < 0 ? 0 : lo) / 255;
    var white = (hi < 0 ? 255 : hi) / 255;
    var span = Math.max(0.04, white - black);
    var v = new Float32Array(n);
    for (i = 0; i < n; i++) v[i] = clamp01((lum[i] - black) / span);

    // --- shadow-aware lift: bring the subject's middle up to half of the
    //     ramp, but leave true black alone, so the background stays empty
    var medV = clamp01((((mid < 0 ? 128 : mid) / 255) - black) / span);
    var lift = medV > 0.02 && medV < 0.98
      ? Math.min(1.7, Math.max(0.62, Math.log(0.46) / Math.log(medV)))
      : 1;
    if (Math.abs(lift - 1) > 0.02) {
      for (i = 0; i < n; i++) {
        var lv = v[i];
        var w2 = clamp01((lv - 0.03) / 0.19);
        w2 = w2 * w2 * (3 - 2 * w2);
        if (w2 > 0) v[i] = lv + (Math.pow(lv, lift) - lv) * w2;
      }
    }

    // --- local contrast: unsharp mask before the grid sample
    var r2 = Math.max(1, Math.round(LOCAL_RADIUS * S));
    var blur = boxBlur(v, ww, wh, r2);
    var amount = LOCAL_AMOUNT * (opt.contrast == null ? 1 : opt.contrast);
    for (i = 0; i < n; i++) v[i] = clamp01(v[i] + amount * (v[i] - blur[i]));

    // --- gamma toe, then the contrast S-curve, then brightness
    var gamma = GAMMA;
    var contrast = opt.contrast == null ? 1 : opt.contrast;
    var bright = opt.brightness == null ? 1 : opt.brightness;
    for (i = 0; i < n; i++) {
      var t = Math.pow(clamp01((v[i] - SHELF) / (1 - SHELF)), gamma);
      t = clamp01(0.5 + (t - 0.5) * contrast);
      // soft S: lifts the lit face, keeps the dark background empty
      var s = t * t * (3 - 2 * t);
      t = t * (1 - S_CURVE) + s * S_CURVE;
      // soft shoulder instead of a hard clip at the light end
      v[i] = shoulder(t * bright);
    }

    // --- glyph table for this cell size
    var glyphs = measureGlyphs(cellW, cellH, fontPx);
    var maxCov = glyphs[glyphs.length - 1].cov;
    var step = maxCov / Math.max(1, glyphs.length - 1);
    var tieRadius = step * 0.75;
    // Glyphs with a clear stroke direction belong on edges only. In a flat
    // area a repeated "-" turns into a long line, so flat areas get the
    // round, direction-free glyphs.
    var iso = [];
    for (var gi = 0; gi < glyphs.length; gi++) {
      if (glyphs[gi].aniso < 0.35) iso.push(gi);
    }
    if (iso.length < 4) for (gi = 0; gi < glyphs.length; gi++) iso.push(gi);

    // --- per cell: mean tone, edge direction, glyph
    var count = cols * rows;
    var cells = new Uint8Array(count);
    var tones = new Float32Array(count);
    var block = new Float32Array(count);
    var inv = 1 / (S * S);
    for (var row = 0; row < rows; row++) {
      for (var col = 0; col < cols; col++) {
        var sum2 = 0;
        for (var sy = 0; sy < S; sy++) {
          var base2 = (row * S + sy) * ww + col * S;
          for (var sx = 0; sx < S; sx++) sum2 += v[base2 + sx];
        }
        block[row * cols + col] = sum2 * inv;
      }
    }
    // The edge direction comes from a smoothed copy of the block field, so
    // grain on a wall does not count as an edge. Only real shapes do.
    var smooth = boxBlur(block, cols, rows, 1);
    for (row = 0; row < rows; row++) {
      for (col = 0; col < cols; col++) {
        var c0 = row * cols + col;
        var xm = col > 0 ? smooth[c0 - 1] : smooth[c0];
        var xp = col < cols - 1 ? smooth[c0 + 1] : smooth[c0];
        var ym = row > 0 ? smooth[c0 - cols] : smooth[c0];
        var yp = row < rows - 1 ? smooth[c0 + cols] : smooth[c0];
        var gx2 = (xp - xm) * 0.5, gy2 = (yp - ym) * 0.5;
        var mag = Math.sqrt(gx2 * gx2 + gy2 * gy2);
        var ex = 0, ey = 0;
        if (mag > 1e-5) { ex = -gy2 / mag; ey = gx2 / mag; }
        var edgeW = Math.min(1, mag * 5);
        var tone = block[c0];
        // cell-scale detail: what this cell has that its neighbours do not,
        // mixed back in so a lit face is not one flat block of one glyph
        var fine = tone - smooth[c0];
        var detailW = DETAIL * (0.40 + 0.60 * Math.min(1, tone * 1.6));
        var shaped = clamp01(tone + fine * detailW);
        tones[c0] = shaped;
        var dith = (hash01(col, row) - 0.5) * step * DITHER;
        var target = Math.pow(shaped, BODY) * INK_CEILING * maxCov + dith;
        // candidates whose ink weight is within one ramp step of the target:
        // among those, the local edge direction decides.
        var best = 0, bestScore = 1e9, k, gl, score, i2;
        if (edgeW < 0.3) {
          // flat area: ink weight only, and no stroke-shaped glyphs
          for (i2 = 0; i2 < iso.length; i2++) {
            k = iso[i2];
            score = Math.abs(glyphs[k].cov - target);
            if (score < bestScore) { bestScore = score; best = k; }
          }
        } else {
          // on an edge: nearby ink weights, then the stroke that fits the edge
          var bestCov = 1e9, k0 = 0;
          for (k = 0; k < glyphs.length; k++) {
            var d0 = Math.abs(glyphs[k].cov - target);
            if (d0 < bestCov) { bestCov = d0; k0 = k; }
          }
          best = k0; bestScore = 1e9;
          for (k = 0; k < glyphs.length; k++) {
            gl = glyphs[k];
            if (Math.abs(gl.cov - target) > bestCov + tieRadius) continue;
            score = Math.abs(gl.cov - target) / step;
            if (gl.aniso > 0.08) {
              var align = Math.abs(gl.ux * ex + gl.uy * ey);
              score += ORIENT_W * gl.aniso * (1 - align) * edgeW;
            }
            if (score < bestScore) { bestScore = score; best = k; }
          }
        }
        cells[c0] = best;
      }
    }

    // columns that stay dark: where glyph rain may fall
    var colSum = new Float32Array(cols);
    for (row = 0; row < rows; row++) {
      for (col = 0; col < cols; col++) colSum[col] += cells[row * cols + col];
    }
    var darkCols = [];
    for (col = 0; col < cols; col++) if (colSum[col] / rows < 1.2) darkCols.push(col);

    return {
      cols: cols, rows: rows, cellW: cellW, cellH: cellH, fontPx: fontPx,
      cells: cells, tones: tones, glyphs: glyphs, darkCols: darkCols,
      maxCov: maxCov
    };
  }

  /* Draw the resting picture. */
  function drawStatic(ctx, grid, color) {
    var cols = grid.cols, rows = grid.rows;
    var cellW = grid.cellW, cellH = grid.cellH, fontPx = grid.fontPx;
    ctx.fillStyle = color;
    ctx.font = fontFor(fontPx);
    ctx.textBaseline = "alphabetic";
    var base = cellH * 0.5 + fontPx * 0.34;
    for (var row = 0; row < rows; row++) {
      var y = row * cellH + base;
      for (var col = 0; col < cols; col++) {
        var i = grid.cells[row * cols + col];
        if (i <= 0) continue;
        ctx.fillText(grid.glyphs[i].ch, col * cellW, y);
      }
    }
  }

  global.AsciiCore = {
    GLYPHS: GLYPHS,
    buildGrid: buildGrid,
    drawStatic: drawStatic,
    measureGlyphs: measureGlyphs,
    fontFor: fontFor,
    LINE_SPACING: LINE_SPACING
  };
})(window);

/* ------------------------------------------------------------------ GIF
 *
 * A small GIF reader, the same one the app uses (ported line for line). The
 * demo needs it because a browser can pause or throttle an animated <img>,
 * and because the frames must go through the converter with their real
 * delays, exactly as the wallpaper does.
 */
(function (global) {
  "use strict";

  var MAX_FRAMES = 120;

  function isGif(bytes) {
    return bytes.length > 6 && bytes[0] === 0x47 && bytes[1] === 0x49 &&
      bytes[2] === 0x46 && bytes[3] === 0x38;
  }

  function u16(b, p) { return b[p] | (b[p + 1] << 8); }

  function readTable(b, p, entries) {
    var out = new Uint32Array(entries);
    for (var i = 0; i < entries; i++) {
      var q = p + i * 3;
      if (q + 2 >= b.length) break;
      out[i] = (255 << 24) | (b[q] << 16) | (b[q + 1] << 8) | b[q + 2];
    }
    return out;
  }

  function skipBlocks(b, p) {
    while (p < b.length) {
      var len = b[p++];
      if (len === 0) return p;
      p += len;
    }
    return b.length;
  }

  function collectBlocks(b, p) {
    var size = 0, q = p;
    while (q < b.length) {
      var len = b[q++];
      if (len === 0) break;
      size += len;
      q += len;
    }
    var out = new Uint8Array(size), o = 0;
    while (p < b.length) {
      var n = b[p++];
      if (n === 0) break;
      out.set(b.subarray(p, p + n), o);
      o += n;
      p += n;
    }
    return { data: out, next: p };
  }

  /* GIF LZW: codes are packed least significant bit first. */
  function lzw(minCode, data, pixelCount) {
    var clear = 1 << minCode, end = clear + 1;
    var out = new Uint8Array(pixelCount), outPos = 0;
    var prefix = new Int32Array(4096), suffix = new Int32Array(4096);
    var stack = new Int32Array(4097);
    for (var i = 0; i < clear; i++) { prefix[i] = -1; suffix[i] = i; }
    var size = minCode + 1, next = end + 1, old = -1, first = 0;
    var bitPos = 0, totalBits = data.length * 8;
    while (outPos < pixelCount) {
      if (bitPos + size > totalBits) break;
      var code = 0;
      for (var k = 0; k < size; k++) {
        var at = bitPos + k;
        code |= ((data[at >> 3] >> (at & 7)) & 1) << k;
      }
      bitPos += size;
      if (code === clear) { size = minCode + 1; next = end + 1; old = -1; continue; }
      if (code === end) break;
      if (old === -1) {
        if (code >= clear) break;
        out[outPos++] = code;
        old = code; first = code;
        continue;
      }
      var c = code, sp = 0, guard = 0;
      if (code >= next) { stack[sp++] = first; c = old; }
      while (c >= clear && guard++ < 4090) {
        stack[sp++] = suffix[c];
        c = prefix[c];
        if (c < 0) break;
      }
      if (c < 0) break;
      first = c;
      stack[sp++] = c;
      while (sp > 0 && outPos < pixelCount) out[outPos++] = stack[--sp];
      if (next < 4096) {
        prefix[next] = old;
        suffix[next] = first;
        next++;
        if (next > (1 << size) - 1 && size < 12) size++;
      }
      old = code;
    }
    return out;
  }

  function interlacedRows(h) {
    var rows = new Int32Array(h), i = 0;
    var starts = [0, 4, 2, 1], steps = [8, 8, 4, 2];
    for (var pass = 0; pass < 4; pass++) {
      for (var y = starts[pass]; y < h && i < h; y += steps[pass]) rows[i++] = y;
    }
    return rows;
  }

  /* Returns { frames: [canvas], delays: [ms], loops } or null. */
  function decodeGif(bytes) {
    if (!isGif(bytes)) return null;
    var p = 6;
    var sw = u16(bytes, p), sh = u16(bytes, p + 2);
    var packed = bytes[p + 4];
    p += 7;
    if (!sw || !sh) return null;
    var globalTable = null;
    if (packed & 0x80) {
      var gsize = 2 << (packed & 7);
      globalTable = readTable(bytes, p, gsize);
      p += 3 * gsize;
    }
    var canvas = new Uint32Array(sw * sh);
    var saved = new Uint32Array(sw * sh);
    var frames = [], delays = [];
    var delay = 100, transparent = -1, disposal = 1, loops = 1;

    while (p < bytes.length && frames.length < MAX_FRAMES) {
      var intro = bytes[p];
      if (intro === 0x3b) break;
      if (intro === 0x21) {
        var label = bytes[p + 1];
        p += 2;
        if (label === 0xf9) {
          var size = bytes[p];
          if (size >= 4) {
            var gce = bytes[p + 1];
            disposal = (gce >> 2) & 7;
            transparent = (gce & 1) ? bytes[p + 4] : -1;
            var raw = u16(bytes, p + 2) * 10;
            delay = raw < 20 ? 100 : Math.min(raw, 1000);
          }
          p = skipBlocks(bytes, p);
        } else if (label === 0xff) {
          var appSize = bytes[p];
          var id = "";
          for (var k = 0; k < Math.min(appSize, 11); k++) id += String.fromCharCode(bytes[p + 1 + k]);
          var q = p + 1 + appSize;
          if (id.indexOf("NETSCAPE") === 0 && bytes[q] >= 3 && bytes[q + 1] === 1) {
            loops = u16(bytes, q + 2);
          }
          p = skipBlocks(bytes, q);
        } else {
          p = skipBlocks(bytes, p);
        }
      } else if (intro === 0x2c) {
        var left = u16(bytes, p + 1), top = u16(bytes, p + 3);
        var iw = u16(bytes, p + 5), ih = u16(bytes, p + 7);
        var ip = bytes[p + 9];
        p += 10;
        var table = globalTable;
        if (ip & 0x80) {
          var lsize = 2 << (ip & 7);
          table = readTable(bytes, p, lsize);
          p += 3 * lsize;
        }
        var rows = (ip & 0x40) ? interlacedRows(ih) : null;
        var minCode = bytes[p++];
        var blocks = collectBlocks(bytes, p);
        p = blocks.next;
        var indices = lzw(minCode, blocks.data, iw * ih);
        if (disposal === 3) saved.set(canvas);
        if (table) {
          for (var row = 0; row < ih; row++) {
            var y = top + (rows ? rows[row] : row);
            if (y < 0 || y >= sh) continue;
            var rowStart = y * sw, srcRow = row * iw;
            for (var col = 0; col < iw; col++) {
              var x = left + col;
              if (x < 0 || x >= sw) continue;
              var idx = indices[srcRow + col];
              if (idx === transparent || idx >= table.length) continue;
              canvas[rowStart + x] = table[idx];
            }
          }
        }
        var out = document.createElement("canvas");
        out.width = sw;
        out.height = sh;
        var octx = out.getContext("2d");
        var image = octx.createImageData(sw, sh);
        var d = image.data;
        for (var i2 = 0; i2 < canvas.length; i2++) {
          var v = canvas[i2];
          d[i2 * 4] = (v >> 16) & 255;
          d[i2 * 4 + 1] = (v >> 8) & 255;
          d[i2 * 4 + 2] = v & 255;
          d[i2 * 4 + 3] = (v >>> 24) & 255;
        }
        octx.putImageData(image, 0, 0);
        frames.push(out);
        delays.push(delay);
        if (disposal === 2) {
          for (var r2 = 0; r2 < ih; r2++) {
            var y2 = top + (rows ? rows[r2] : r2);
            if (y2 < 0 || y2 >= sh) continue;
            for (var c2 = 0; c2 < iw; c2++) {
              var x2 = left + c2;
              if (x2 < 0 || x2 >= sw) continue;
              canvas[y2 * sw + x2] = 0;
            }
          }
        } else if (disposal === 3) {
          canvas.set(saved);
        }
        delay = 100; transparent = -1; disposal = 1;
      } else {
        break;
      }
    }
    if (!frames.length) return null;
    return { frames: frames, delays: delays, loops: loops };
  }

  global.AsciiCore = global.AsciiCore || {};
  global.AsciiCore.decodeGif = decodeGif;
  global.AsciiCore.isGif = isGif;
})(window);
