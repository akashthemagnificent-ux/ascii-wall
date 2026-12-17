package com.ash.asciiwall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Turns one bitmap into a slowly living ASCII frame.
 *
 * Picture quality is the point of this class, so the conversion is careful:
 *
 *  1. cover-crop the photo to the screen shape, centred on the subject
 *  2. downscale with a good filter to a supersampled grid (3 x 3 samples a cell)
 *  3. tone: auto levels weighted to the middle of the frame, a shadow lift, an
 *     unsharp mask for local contrast, a soft S curve, a highlight roll-off
 *  4. per cell: the mean tone and the local edge direction
 *  5. glyph: the character whose measured ink weight is closest to the tone.
 *     On an edge the stroke direction of the glyph breaks the tie. In a flat
 *     area only round, direction-free glyphs are used, so nothing turns into a
 *     long line.
 *
 * The resting picture is rasterised once into a bitmap. Each frame only draws
 * the moving parts, so 30 fps stays cheap.
 */
class AsciiRenderer(@Suppress("unused") private val context: Context) {

    // ---- knobs -----------------------------------------------------------
    /**
     * Characters that read as texture. Sorted by measured ink at build time.
     *
     * The light half of the ramp has extra characters (B, 8, &, W, M) so a lit
     * face steps up in small jumps instead of jumping from # straight to @.
     */
    var glyphPool: String = " .`':-=+*oxX#%@|/\\8B&W"
        set(value) { if (field != value) { field = value; dirty = true } }

    /** How the picture sits in the screen: 0 fill, 1 fit, 2 top. */
    var fit: Int = FIT_FILL
        set(value) { val v = value.coerceIn(0, 2); if (field != v) { field = v; dirty = true } }

    /** Effects. Scanlines and glow are drawn per frame; the vignette is a mask. */
    var scanOn: Boolean = true
    var scanAmount: Float = 55f
        set(value) { field = value.coerceIn(0f, 100f) }
    var glowOn: Boolean = true
    var glowAmount: Float = 40f
        set(value) { field = value.coerceIn(0f, 100f) }
    var vignetteOn: Boolean = false
    var vignetteAmount: Float = 50f
        set(value) { field = value.coerceIn(0f, 100f) }
    var color: Int = AsciiColor.MONO.rgb
        set(value) { if (field != value) { field = value; dirty = true } }
    /** Grid width in characters. 140 is the default, 200 is "fine". */
    var columns: Int = 140
        set(value) { val v = value.coerceIn(60, 240); if (field != v) { field = v; dirty = true } }
    var contrast: Float = 1f
        set(value) { val v = value.coerceIn(0.5f, 2f); if (field != v) { field = v; dirty = true } }
    var brightness: Float = 1f
        set(value) { val v = value.coerceIn(0.6f, 1.6f); if (field != v) { field = v; dirty = true } }
    var intensity: Float = 1f
    /** How dense the darkest cells may get. Lower keeps more air in the art. */
    var inkCeiling: Float = INK_CEILING
        set(value) { val v = value.coerceIn(0.45f, 1f); if (field != v) { field = v; dirty = true } }
    /** How much the chosen glyph may be pushed away from the nearest one. */
    var dither: Float = DITHER
        set(value) { val v = value.coerceIn(0f, 1.2f); if (field != v) { field = v; dirty = true } }
    /** Weight of small detail against the broad tone. */
    var detail: Float = DETAIL
        set(value) { val v = value.coerceIn(0.4f, 1.3f); if (field != v) { field = v; dirty = true } }
    /** Multiplier on the local contrast pass: the "sharpness" control. */
    var sharpness: Float = 1f
        set(value) { val v = value.coerceIn(0.3f, 2f); if (field != v) { field = v; dirty = true } }
    /** Frame rate cap for the loop. 0 means "as fast as the phone likes". */
    var fpsCap: Int = 0
    /** GIF playback rate: 0.5 is half speed, 2 is double. */
    var animSpeed: Float = 1f
    var showClock: Boolean = true
    /** Motion added to still art: OFF, DRIFT, WAVE or GLITCH. */
    var motion: Motion = Motion.OFF
    /** Motion strength, 0..100. */
    var motionIntensity: Int = 40
        set(value) { field = value.coerceIn(0, 100) }
    /** Battery saver: the loop runs at most 10 fps and motion freezes. */
    var saverOn: Boolean = false

    /** Reduce motion: the preview freezes on the same pixels. */
    var reduceMotion: Boolean = false
    /** Where the crop looks: 0..1 across and down the source picture. */
    var focusX: Float = 0.5f
        set(value) { if (field != value) { field = value; dirty = true } }
    var focusY: Float = 0.42f
        set(value) { if (field != value) { field = value; dirty = true } }
    // ---------------------------------------------------------------------

    private var source: Bitmap? = null
    private var dirty = true
    private var w = 0
    private var h = 0
    private var rows = 0
    private var cellW = 1f
    private var cellH = 1f
    private var textSize = 8f
    private var cols = 140
    private var levels = 18
    private var cells = ByteArray(0)
    private var tones = FloatArray(0)
    private var darkColumns = IntArray(0)
    private var glyphs: Array<Glyph> = emptyArray()

    private class Glyph(val ch: String, val cov: Float, val ux: Float, val uy: Float, val aniso: Float)

    /** One frame of a picture, after the tone pass. */
    private class Grid(val cells: ByteArray, val tones: FloatArray, val dark: IntArray)

    // ---- animation (GIF) -------------------------------------------------
    private var animFrames: List<Bitmap>? = null
    private var animDelays: IntArray = IntArray(0)
    private var animTotalMs = 0
    private var animGrids: Array<ByteArray?> = emptyArray()
    private var animIndex = -1
    @Volatile private var animGen = 0
    private var animThread: Thread? = null
    // ----------------------------------------------------------------------

    private var bg: Bitmap? = null
    private var art: Bitmap? = null
    private var motionArt: Bitmap? = null
    private var motionCanvas: Canvas? = null
    private var rowEdge = IntArray(0)
    private val glitchRnd = java.util.Random(1L)
    private var glitchSlot = Int.MIN_VALUE
    private var glitchFrame = 0
    private val tmpSrc = Rect()
    private val tmpDst = Rect()
    private val glyphSrc = Rect()
    private val glyphDst = Rect()
    private val clearPaint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }
    private val revealPaint = Paint().apply { strokeWidth = 2f }
    private var glow: Bitmap? = null
    private var scanTile: Bitmap? = null
    private var vignette: Bitmap? = null
    private var atlas: Bitmap? = null
    private var atlasW = 1
    private var atlasH = 1

    private var animStart = SystemClock.uptimeMillis()
    private var lastFrameMs = 0L
    private var avgFrameMs = 8f
    private var clockText = ""
    private var clockStamp = -1L

    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val atlasPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isFilterBitmap = true
        alpha = 255
    }
    private val bloomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isFilterBitmap = true
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }
    private val shimmerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isFilterBitmap = true
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }
    private val glitchPaint = Paint().apply { isFilterBitmap = false }
    private val scanPaint = Paint().apply { isFilterBitmap = false }
    private val scrimPaint = Paint()
    private val vignettePaint = Paint()
    private val clockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.LEFT
    }
    private val timeDay = SimpleDateFormat("dd MMM yy", Locale.US)
    private val timeClock = SimpleDateFormat("HH:mm", Locale.US)

    private val rain = ArrayList<Drop>()
    private val rainRnd = java.util.Random(11)
    private var rainAcc = 0f

    private class Drop(val col: Int, var y: Float, val speed: Float, val len: Int)

    fun setSource(bitmap: Bitmap?) {
        animGen++
        clearAnimation(keep = bitmap)
        if (source !== null && source !== bitmap) source?.recycle()
        source = bitmap
        dirty = true
    }

    /**
     * Plays [frames] as the picture. The renderer takes ownership of the
     * bitmaps and recycles them when the picture changes.
     */
    fun setAnimatedSource(frames: List<Bitmap>?, delays: IntArray? = null) {
        animGen++
        clearAnimation(keep = null)
        if (frames == null || frames.isEmpty()) return
        if (delays == null || delays.isEmpty()) return
        if (frames.size == 1) {
            // A one frame GIF is a still picture.
            setSource(frames[0])
            return
        }
        source?.recycle()
        source = null
        animFrames = frames
        animDelays = IntArray(frames.size) { idx ->
            (if (idx < delays.size) delays[idx] else GifDecoder.DEFAULT_DELAY_MS)
                .coerceIn(GifDecoder.MIN_DELAY_MS, 1000)
        }
        animTotalMs = animDelays.sum().coerceAtLeast(GifDecoder.MIN_DELAY_MS)
        dirty = true
    }

    val isAnimated: Boolean get() = animFrames != null

    /** Frames in the current animation, or 0. */
    val frameCount: Int get() = animFrames?.size ?: 0

    private fun clearAnimation(keep: Bitmap?) {
        val old = animFrames
        animFrames = null
        animGrids = emptyArray()
        animIndex = -1
        animTotalMs = 0
        if (old != null) for (b in old) if (b !== keep && !b.isRecycled) b.recycle()
    }

    /** Milliseconds spent on the last picture build, for the settings screen. */
    var lastBuildMs = 0L
        private set

    fun resetAnimation() {
        animStart = SystemClock.uptimeMillis()
        lastFrameMs = 0L
        rain.clear()
        rainAcc = 0f
        glitchSlot = Int.MIN_VALUE
        glitchFrame = 0
    }

    /**
     * Jumps past the print-in intro, so the picture is on screen on the very
     * first frame. The settings preview uses this; the wallpaper keeps the
     * intro.
     */
    fun skipIntro() {
        animStart = SystemClock.uptimeMillis() - (REVEAL_SECONDS * 1000f).toLong() - 1000L
        lastFrameMs = 0L
    }

    /** The cap that really applies: battery saver holds the loop at 10 fps. */
    val effectiveFpsCap: Int
        get() = if (saverOn) 10 else fpsCap

    val frameDelayMs: Long
        get() {
            val auto = when {
                avgFrameMs > 26f -> 66L
                avgFrameMs > 17f -> 50L
                else -> 33L
            }
            val delay = if (fpsCap <= 0) auto else max(auto, 1000L / fpsCap)
            return if (saverOn) max(delay, 100L) else delay
        }

    fun release() {
        animGen++
        clearAnimation(keep = null)
        bg?.recycle(); art?.recycle(); glow?.recycle(); scanTile?.recycle(); atlas?.recycle()
        vignette?.recycle(); motionArt?.recycle()
        bg = null; art = null; glow = null; scanTile = null; atlas = null; vignette = null
        motionArt = null; motionCanvas = null
        source?.recycle(); source = null
    }

    // ------------------------------------------------------------------ build

    private fun rebuild(width: Int, height: Int) {
        val started = SystemClock.uptimeMillis()
        w = width.coerceAtLeast(1)
        h = height.coerceAtLeast(1)
        dirty = false
        if (motionArt == null || motionArt?.width != w || motionArt?.height != h) {
            motionArt?.recycle()
            motionArt = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            motionCanvas = Canvas(motionArt!!)
        }
        // Anything still being prepared for the old settings is now stale.
        animGen++
        cols = columns
        layout()
        glyphs = measureGlyphs()
        levels = glyphs.size
        val frames = animFrames
        val bmp = frames?.firstOrNull() ?: source
        if (bmp == null) {
            bg = solidBackground()
            art = null
            cells = ByteArray(0)
            tones = FloatArray(0)
            darkColumns = IntArray(0)
            animGrids = emptyArray()
            animIndex = -1
            lastBuildMs = SystemClock.uptimeMillis() - started
            return
        }
        buildBackground()
        val first = sampleGrid(bmp)
        cells = first.cells
        tones = first.tones
        darkColumns = first.dark
        animIndex = if (frames != null) 0 else -1
        animGrids = if (frames != null) {
            arrayOfNulls<ByteArray>(frames.size).also { it[0] = first.cells }
        } else {
            emptyArray()
        }
        buildArt()
        buildBloom()
        buildScanTile()
        buildVignette()
        buildAtlas()
        lastBuildMs = SystemClock.uptimeMillis() - started
        if (frames != null) prefetch(1)
    }

    // ------------------------------------------------------------- animation

    /** Picks the GIF frame that belongs to [t] seconds after the start. */
    private fun advanceAnimation(t: Float) {
        val frames = animFrames ?: return
        if (frames.size < 2 || animTotalMs <= 0) return
        // The print-in runs once, then the loop starts.
        val elapsed = ((t - REVEAL_SECONDS) * 1000f * animSpeed).toLong()
        if (elapsed < 0L) return
        var pos = (elapsed % animTotalMs).toInt()
        var idx = 0
        while (idx < animDelays.size - 1 && pos >= animDelays[idx]) {
            pos -= animDelays[idx]
            idx++
        }
        switchFrame(idx)
    }

    private fun switchFrame(index: Int) {
        val frames = animFrames ?: return
        if (index == animIndex || index >= frames.size) return
        animIndex = index
        val cached = animGrids.getOrNull(index)
        val gridCells = if (cached != null) {
            cached
        } else {
            val built = sampleGrid(frames[index])
            tones = built.tones
            darkColumns = built.dark
            if (index < animGrids.size) animGrids[index] = built.cells
            built.cells
        }
        cells = gridCells
        buildArt()
        prefetch(index + 1)
    }

    /**
     * Works through the frames that are not ready yet on a low priority thread,
     * so the first pass of a loop does not stutter the picture.
     */
    private fun prefetch(from: Int) {
        val frames = animFrames ?: return
        if (animGrids.size < frames.size) return
        if (animThread?.isAlive == true) return
        if (animGrids.all { it != null }) return
        val gen = animGen
        val grids = animGrids
        val thread = Thread {
            for (i in from until frames.size) {
                if (animGen != gen) return@Thread
                if (grids[i] == null) {
                    runCatching { grids[i] = sampleGrid(frames[i]).cells }
                }
            }
            for (i in 0 until from) {
                if (animGen != gen) return@Thread
                if (grids[i] == null) {
                    runCatching { grids[i] = sampleGrid(frames[i]).cells }
                }
            }
        }
        thread.priority = Thread.MIN_PRIORITY
        thread.isDaemon = true
        animThread = thread
        thread.start()
    }

    private fun layout() {
        cellW = w.toFloat() / cols
        glyphPaint.typeface = Typeface.MONOSPACE
        glyphPaint.letterSpacing = 0f
        glyphPaint.textAlign = Paint.Align.LEFT
        glyphPaint.textSize = 100f
        val advance = glyphPaint.measureText("M") / 100f
        glyphPaint.textSize = cellW / max(0.3f, advance)
        textSize = glyphPaint.textSize
        // Tight line pitch, so the rows of characters join into a picture
        // instead of lying in stripes.
        cellH = textSize * LINE_SPACING
        rows = max(1, (h / cellH).roundToInt())
        cellH = h.toFloat() / rows
        rowEdge = IntArray(rows + 1) { i ->
            if (i == rows) h else (i * cellH).roundToInt().coerceIn(0, h)
        }
    }

    private fun sampleGrid(bmp: Bitmap): Grid {
        val s = SUPERSAMPLE
        val ww = cols * s
        val wh = rows * s
        val work = scaleCover(bmp, ww, wh)
        val px = IntArray(ww * wh)
        work.getPixels(px, 0, ww, 0, 0, ww, wh)

        val n = ww * wh
        val lum = FloatArray(n)
        for (i in 0 until n) {
            val p = px[i]
            val a = ((p ushr 24) and 0xFF) / 255f
            val r = ((p shr 16) and 0xFF) / 255f
            val g = ((p shr 8) and 0xFF) / 255f
            val b = (p and 0xFF) / 255f
            lum[i] = (0.2126f * r + 0.7152f * g + 0.0722f * b) * a
        }
        if (work !== bmp) work.recycle()
        px.fill(0)

        // Auto levels, weighted towards the middle of the frame, so the subject
        // sets the range and a bright window cannot crush the face.
        val fxc = focusX * ww
        val fyc = focusY * wh
        val invSx = 1f / (2f * (0.34f * ww) * (0.34f * ww))
        val invSy = 1f / (2f * (0.34f * wh) * (0.34f * wh))
        val wx = FloatArray(ww) { x -> val d = x - fxc; exp(-(d * d) * invSx) }
        val wy = FloatArray(wh) { y -> val d = y - fyc; exp(-(d * d) * invSy) }
        val hist = FloatArray(256)
        var total = 0f
        for (y in 0 until wh) {
            val rowW = wy[y]
            val rowOff = y * ww
            for (x in 0 until ww) {
                val bin = (lum[rowOff + x] * 255f).roundToInt().coerceIn(0, 255)
                val wt = rowW * wx[x]
                hist[bin] += wt
                total += wt
            }
        }
        var acc = 0f
        var lo = -1
        var mid = -1
        var hi = -1
        for (b in 0 until 256) {
            acc += hist[b]
            if (lo < 0 && acc >= total * BLACK_PCT) lo = b
            if (mid < 0 && acc >= total * 0.40f) mid = b
            if (hi < 0 && acc >= total * WHITE_PCT) hi = b
        }
        val black = (if (lo < 0) 0 else lo) / 255f
        val white = (if (hi < 0) 255 else hi) / 255f
        val span = max(0.04f, white - black)

        val v = FloatArray(n)
        for (i in 0 until n) v[i] = ((lum[i] - black) / span).coerceIn(0f, 1f)

        // Shadow-aware lift: bring the subject's middle up to half of the ramp,
        // but leave true black alone so the background stays empty.
        val medV = (((if (mid < 0) 128 else mid) / 255f) - black) / span
        if (medV > 0.02f && medV < 0.98f) {
            val lift = (ln(0.46f.toDouble()) / ln(medV.toDouble()))
                .toFloat().coerceIn(0.62f, 1.7f)
            if (abs(lift - 1f) > 0.02f) {
                for (i in 0 until n) {
                    val lv = v[i]
                    var w2 = ((lv - 0.03f) / 0.19f).coerceIn(0f, 1f)
                    w2 = w2 * w2 * (3f - 2f * w2)
                    if (w2 > 0f) v[i] = lv + (lv.pow(lift) - lv) * w2
                }
            }
        }

        // Local contrast, so small features do not vanish.
        val radius = max(1, (LOCAL_RADIUS * s).roundToInt())
        val blur = boxBlur(v, ww, wh, radius)
        val amount = LOCAL_AMOUNT * contrast * sharpness
        for (i in 0 until n) v[i] = (v[i] + amount * (v[i] - blur[i])).coerceIn(0f, 1f)

        // Black shelf, soft S curve, brightness, then a soft shoulder.
        // The shoulder bends the light end towards white instead of clipping
        // it, so a lit face keeps its shape and never fills in solid.
        for (i in 0 until n) {
            var t = (v[i] - SHELF) / (1f - SHELF)
            if (t < 0f) t = 0f
            t = (0.5f + (t - 0.5f) * contrast).coerceIn(0f, 1f)
            val sm = t * t * (3f - 2f * t)
            t = t * (1f - S_CURVE) + sm * S_CURVE
            v[i] = shoulder(t * brightness)
        }

        // Glyph table for this cell size (built once per rebuild).
        val maxCov = glyphs[max(0, levels - 1)].cov
        val step = maxCov / max(1, levels - 1)
        val tieRadius = step * 0.75f
        val iso = ArrayList<Int>()
        for (i in 0 until levels) if (glyphs[i].aniso < 0.35f) iso.add(i)
        if (iso.size < 4) for (i in 0 until levels) iso.add(i)

        val count = cols * rows
        val outCells = ByteArray(count)
        val outTones = FloatArray(count)
        val block = FloatArray(count)
        val inv = 1f / (s * s)
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                var sum = 0f
                for (sy in 0 until s) {
                    val base = (row * s + sy) * ww + col * s
                    for (sx in 0 until s) sum += v[base + sx]
                }
                block[row * cols + col] = sum * inv
            }
        }

        // The edge direction comes from a smoothed copy of the block field, so
        // grain on a wall does not count as an edge. Only real shapes do.
        val smooth = boxBlur(block, cols, rows, 1)
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                val c0 = row * cols + col
                val xm = if (col > 0) smooth[c0 - 1] else smooth[c0]
                val xp = if (col < cols - 1) smooth[c0 + 1] else smooth[c0]
                val ym = if (row > 0) smooth[c0 - cols] else smooth[c0]
                val yp = if (row < rows - 1) smooth[c0 + cols] else smooth[c0]
                val gx = (xp - xm) * 0.5f
                val gy = (yp - ym) * 0.5f
                val mag = sqrt(gx * gx + gy * gy)
                var ex = 0f
                var ey = 0f
                if (mag > 1e-5f) { ex = -gy / mag; ey = gx / mag }
                val edgeW = min(1f, mag * 5f)
                val tone = block[c0]
                outTones[c0] = tone
                // Cell-scale detail: what this cell has that its neighbours do
                // not. Mixing some back in is what keeps a lit face from
                // turning into one flat block of the same glyph. It counts for
                // more in the light end, where the eye reads shape.
                val fine = tone - smooth[c0]
                val detailW = detail * (0.40f + 0.60f * min(1f, tone * 1.6f))
                val shaped = (tone + fine * detailW).coerceIn(0f, 1f)
                outTones[c0] = shaped
                val dith = (hash01(col, row) - 0.5f) * step * dither
                // Ink never goes past INK_CEILING of the densest glyph, so the
                // top of the ramp is headroom, not a flat block.
                val target = shaped.pow(BODY) * inkCeiling * maxCov + dith

                var best = 0
                if (edgeW < 0.3f) {
                    var bestScore = Float.MAX_VALUE
                    for (i in iso) {
                        val sc = abs(glyphs[i].cov - target)
                        if (sc < bestScore) { bestScore = sc; best = i }
                    }
                } else {
                    var bestCov = Float.MAX_VALUE
                    var k0 = 0
                    for (i in 0 until levels) {
                        val d = abs(glyphs[i].cov - target)
                        if (d < bestCov) { bestCov = d; k0 = i }
                    }
                    best = k0
                    var bestScore = Float.MAX_VALUE
                    for (i in 0 until levels) {
                        val g = glyphs[i]
                        if (abs(g.cov - target) > bestCov + tieRadius) continue
                        var sc = abs(g.cov - target) / step
                        if (g.aniso > 0.08f) {
                            val align = abs(g.ux * ex + g.uy * ey)
                            sc += ORIENT_W * g.aniso * (1f - align) * edgeW
                        }
                        if (sc < bestScore) { bestScore = sc; best = i }
                    }
                }
                outCells[c0] = best.toByte()
            }
        }

        // Columns that stay dark: where glyph rain may fall.
        val colSum = FloatArray(cols)
        for (row in 0 until rows) {
            for (col in 0 until cols) colSum[col] += outCells[row * cols + col]
        }
        val dark = ArrayList<Int>()
        for (col in 0 until cols) if (colSum[col] / rows < 1.2f) dark.add(col)
        return Grid(outCells, outTones, dark.toIntArray())
    }

    /**
     * Cover-crop to the *screen* shape around the focus point, then downscale to
     * the sample grid.
     *
     * The crop shape must be the screen's, not the grid's. A grid cell is wider
     * than it is tall (about 1 : 1.53 here), so cropping to the grid shape and
     * then drawing those cells on the screen stretches the picture downwards.
     */
    private fun scaleCover(src: Bitmap, tw: Int, th: Int): Bitmap {
        if (fit == FIT_FIT) return scaleFit(src, tw, th)
        val targetAspect = if (h > 0) w.toFloat() / h else tw.toFloat() / th
        var cropW = src.width.toFloat()
        var cropH = src.width / targetAspect
        if (cropH > src.height) {
            cropH = src.height.toFloat()
            cropW = src.height * targetAspect
        }
        var cx = (src.width - cropW) * focusX
        // TOP pins the crop to the top of a tall picture.
        var cy = (src.height - cropH) * if (fit == FIT_TOP) 0f else focusY
        cx = cx.coerceIn(0f, max(0f, src.width - cropW))
        cy = cy.coerceIn(0f, max(0f, src.height - cropH))
        val cropped = if (cropW < src.width - 1f || cropH < src.height - 1f) {
            Bitmap.createBitmap(
                src,
                cx.roundToInt().coerceIn(0, max(0, src.width - cropW.roundToInt().coerceAtLeast(1))),
                cy.roundToInt().coerceIn(0, max(0, src.height - cropH.roundToInt().coerceAtLeast(1))),
                cropW.roundToInt().coerceAtLeast(1).coerceAtMost(src.width),
                cropH.roundToInt().coerceAtLeast(1).coerceAtMost(src.height)
            )
        } else {
            src
        }
        return scaleFiltered(cropped, tw, th)
    }

    /**
     * FIT: the whole picture, centred, with the page colour around it. Nothing
     * of the artwork is cut away.
     */
    private fun scaleFit(src: Bitmap, tw: Int, th: Int): Bitmap {
        val out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.rgb(6, 6, 10))
        val s = min(tw.toFloat() / src.width, th.toFloat() / src.height)
        val dw = (src.width * s).roundToInt().coerceIn(1, tw)
        val dh = (src.height * s).roundToInt().coerceIn(1, th)
        val left = (tw - dw) / 2
        val top = (th - dh) / 2
        canvas.drawBitmap(
            src, null, Rect(left, top, left + dw, top + dh),
            Paint(Paint.FILTER_BITMAP_FLAG)
        )
        return out
    }

    /** Two-step downscale: halve until close, then one filtered step. */
    private fun scaleFiltered(src: Bitmap, tw: Int, th: Int): Bitmap {
        var cur = src
        while (cur.width / 2 >= tw * 2 && cur.height / 2 >= th * 2) {
            val half = Bitmap.createScaledBitmap(
                cur, max(tw, cur.width / 2), max(th, cur.height / 2), true
            )
            if (cur !== src) cur.recycle()
            cur = half
        }
        if (cur.width == tw && cur.height == th) return cur
        val out = Bitmap.createScaledBitmap(cur, tw, th, true)
        if (cur !== src) cur.recycle()
        return out
    }

    private fun boxBlur(src: FloatArray, ww: Int, wh: Int, r: Int): FloatArray {
        if (r < 1) return src.copyOf()
        val tmp = FloatArray(ww * wh)
        val out = FloatArray(ww * wh)
        val inv = 1f / (2 * r + 1)
        for (y in 0 until wh) {
            val row = y * ww
            var acc = 0f
            for (k in -r..r) acc += src[row + (k).coerceIn(0, ww - 1)]
            for (x in 0 until ww) {
                tmp[row + x] = acc * inv
                acc -= src[row + (x - r).coerceIn(0, ww - 1)]
                acc += src[row + (x + r + 1).coerceIn(0, ww - 1)]
            }
        }
        for (x in 0 until ww) {
            var acc = 0f
            for (k in -r..r) acc += tmp[(k).coerceIn(0, wh - 1) * ww + x]
            for (y in 0 until wh) {
                out[y * ww + x] = acc * inv
                acc -= tmp[(y - r).coerceIn(0, wh - 1) * ww + x]
                acc += tmp[(y + r + 1).coerceIn(0, wh - 1) * ww + x]
            }
        }
        return out
    }

    /**
     * Measures the ink each glyph puts on screen, at the real cell size, and the
     * direction of its stroke. The ink weight drives the ramp; the stroke
     * direction breaks ties on edges.
     */
    private fun measureGlyphs(): Array<Glyph> {
        val gw = max(2, ceil(cellW).toInt())
        val gh = max(2, ceil(cellH).toInt())
        val bmp = Bitmap.createBitmap(gw, gh, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            textSize = textSize
            color = Color.WHITE
        }
        val baseline = cellH * 0.5f + textSize * 0.34f
        val out = ArrayList<Glyph>()
        val px = IntArray(gw * gh)
        for (i in glyphPool.indices) {
            bmp.eraseColor(0)
            canvas.drawText(glyphPool, i, i + 1, 0f, baseline, paint)
            bmp.getPixels(px, 0, gw, 0, 0, gw, gh)
            val a = FloatArray(gw * gh)
            var sum = 0f
            for (k in 0 until gw * gh) {
                a[k] = ((px[k] ushr 24) and 0xFF) / 255f
                sum += a[k]
            }
            val cov = sum / (gw * gh)
            var jxx = 0f
            var jyy = 0f
            var jxy = 0f
            for (y in 1 until gh - 1) {
                for (x in 1 until gw - 1) {
                    val p = y * gw + x
                    val dx = (a[p + 1] - a[p - 1]) * 0.5f
                    val dy = (a[p + gw] - a[p - gw]) * 0.5f
                    jxx += dx * dx; jyy += dy * dy; jxy += dx * dy
                }
            }
            val tr = jxx + jyy
            val det = jxx * jyy - jxy * jxy
            val disc = sqrt(max(0f, tr * tr * 0.25f - det))
            val l1 = tr * 0.5f + disc
            val l2 = tr * 0.5f - disc
            val aniso = if (l1 > 1e-9f) (l1 - l2) / (l1 + l2) else 0f
            val ang = 0.5f * kotlin.math.atan2(2f * jxy, jxx - jyy)
            out.add(
                Glyph(
                    glyphPool.substring(i, i + 1),
                    cov,
                    cos(ang + (PI / 2).toFloat()),
                    sin(ang + (PI / 2).toFloat()),
                    aniso
                )
            )
        }
        bmp.recycle()
        return out.sortedBy { it.cov }.toTypedArray()
    }

    private fun buildBackground() {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawRect(
            0f, 0f, w.toFloat(), h.toFloat(),
            Paint().apply {
                shader = LinearGradient(
                    0f, 0f, 0f, h.toFloat(),
                    Color.rgb(5, 8, 12), Color.rgb(9, 15, 21),
                    Shader.TileMode.CLAMP
                )
            }
        )
        c.drawRect(
            0f, 0f, w.toFloat(), h.toFloat(),
            Paint().apply {
                shader = RadialGradient(
                    w * 0.5f, h * 0.40f, h * 0.78f,
                    intArrayOf(Color.TRANSPARENT, Color.argb(150, 0, 0, 0)),
                    floatArrayOf(0.45f, 1f), Shader.TileMode.CLAMP
                )
            }
        )
        scrimPaint.shader = LinearGradient(
            w * 0.15f, h * 0.90f, w * 0.15f, h.toFloat(),
            Color.TRANSPARENT, Color.argb(248, 3, 5, 8), Shader.TileMode.CLAMP
        )
        bg = bmp
    }

    private fun solidBackground(): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(Color.rgb(5, 8, 12))
        return bmp
    }

    private fun buildArt() {
        if (glyphs.isEmpty()) { art = null; return }
        atlasW = ceil(cellW).toInt() + 1
        atlasH = ceil(cellH).toInt() + 1
        val table = Bitmap.createBitmap(atlasW * levels, atlasH, Bitmap.Config.ARGB_8888)
        val tc = Canvas(table)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            textSize = this@AsciiRenderer.textSize
            // Inside `apply` a bare `color` means Paint.color, so name the
            // renderer's colour in full. Getting this wrong draws black
            // glyphs on a near-black background: an empty looking preview.
            color = this@AsciiRenderer.color
        }
        val baseline = atlasH * 0.5f + textSize * 0.34f
        for (i in 1 until levels) {
            tc.drawText(glyphs[i].ch, 0, 1, i * atlasW.toFloat(), baseline, p)
        }
        atlas = table

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val src = Rect()
        val dst = Rect()
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 255 }
        val cw = cellW.roundToInt() + 1
        val chh = cellH.roundToInt() + 1
        for (row in 0 until rows) {
            val top = (row * cellH).roundToInt()
            for (col in 0 until cols) {
                val i = cells[row * cols + col].toInt()
                if (i <= 0) continue
                src.set(i * atlasW, 0, (i + 1) * atlasW, atlasH)
                val left = (col * cellW).roundToInt()
                dst.set(left, top, left + cw, top + chh)
                c.drawBitmap(table, src, dst, paint)
            }
        }
        atlasPaint.xfermode = null
        art = bmp
    }

    private fun buildBloom() {
        val artBitmap = art ?: return
        val scale = 5
        val bw = max(1, w / scale)
        val bh = max(1, h / scale)
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawBitmap(artBitmap, null, Rect(0, 0, bw, bh), Paint(Paint.FILTER_BITMAP_FLAG))
        glow = bmp
    }

    /** A round mask that darkens the corners; the strength sets its alpha. */
    private fun buildVignette() {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawRect(
            0f, 0f, w.toFloat(), h.toFloat(),
            Paint().apply {
                shader = RadialGradient(
                    w * 0.5f, h * 0.5f, max(w, h) * 0.62f,
                    intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(255, 0, 0, 0)),
                    floatArrayOf(0.25f, 0.55f, 1f), Shader.TileMode.CLAMP
                )
            }
        )
        vignette = bmp
    }

    private fun buildScanTile() {
        val tile = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        Canvas(tile).drawRect(0f, 0f, 4f, 2f, Paint().apply { color = Color.argb(48, 0, 0, 0) })
        scanTile = tile
        scanPaint.shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    private fun buildAtlas() {
        atlasW = ceil(cellW).toInt() + 1
        atlasH = ceil(cellH).toInt() + 1
        if (levels <= 0) return
        val bmp = Bitmap.createBitmap(atlasW * levels, atlasH, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val ink = color
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            textSize = this@AsciiRenderer.textSize
            color = ink
        }
        val baseline = atlasH * 0.5f + textSize * 0.34f
        for (i in 0 until levels) {
            c.drawText(glyphs[i].ch, 0, 1, i * atlasW.toFloat(), baseline, p)
        }
        atlas = bmp
    }

    // ----------------------------------------------------------------- render

    fun render(canvas: Canvas, width: Int, height: Int, nowMs: Long) {
        val dt = if (lastFrameMs == 0L) 0f else ((nowMs - lastFrameMs) / 1000f).coerceIn(0f, 0.12f)
        lastFrameMs = nowMs
        drawScene(canvas, width, height, (nowMs - animStart) / 1000f, dt)
    }

    /**
     * Draws one finished frame at [timeSec] seconds after the animation start,
     * with no animation clock of its own. The preview and the tests both use
     * this, so a test frame is the same pixels the phone shows.
     */
    fun drawFrame(canvas: Canvas, width: Int, height: Int, timeSec: Float) {
        drawScene(canvas, width, height, timeSec, 0f)
    }

    private fun drawScene(canvas: Canvas, width: Int, height: Int, t: Float, dt: Float) {
        val start = SystemClock.uptimeMillis()
        if (dirty || width != w || height != h) rebuild(width, height)
        // Battery saver freezes the GIF clock too, so the pixels stay still.
        if (!saverOn) advanceAnimation(t)
        val bgBitmap = bg ?: return
        val amp = intensity
        val frozen = saverOn || reduceMotion || motion == Motion.OFF

        canvas.drawBitmap(bgBitmap, 0f, 0f, null)
        val artBitmap = art ?: return
        val shown = if (!frozen && atlas != null && glyphs.isNotEmpty()) {
            buildMotionFrame(t) ?: artBitmap
        } else {
            artBitmap
        }

        // Intro: a scan line prints the picture top to bottom. OFF and battery
        // saver show the finished picture at once, so the pixels never move.
        val reveal = if (frozen) 1f else (t / REVEAL_SECONDS).coerceIn(0f, 1f)
        val eased = 1f - (1f - reveal).pow(3f)
        val revealY = h * eased
        val revealSettling = if (frozen) 0f else 1f - (t / 3.2f).coerceIn(0f, 1f)

        if (revealY > 0f) {
            canvas.save()
            canvas.clipRect(0f, 0f, w.toFloat(), revealY)
            canvas.drawBitmap(shown, 0f, 0f, null)
            canvas.restore()
        }

        // Bloom: a soft upscaled copy, plus the intro flash.
        if (glowOn) glow?.let { g ->
            val extra = (revealSettling * 130f).toInt()
            val base = 20f + 14f * amp
            bloomPaint.alpha = (base * (glowAmount / 40f) + extra).toInt().coerceIn(0, 255)
            tmpDst.set(0, 0, w, h)
            canvas.drawBitmap(g, null, tmpDst, bloomPaint)
        }

        // Vignette: corners go dark, the strength sets how much.
        if (vignetteOn) vignette?.let { v ->
            vignettePaint.alpha = (vignetteAmount * 2.55f).toInt().coerceIn(0, 255)
            canvas.drawBitmap(v, 0f, 0f, vignettePaint)
        }

        // Static scanlines: no drift, so OFF and battery saver stay still.
        if (scanOn && scanAmount > 0f) scanTile?.let {
            scanPaint.alpha = ((70 + 40 * amp) * (scanAmount / 55f)).toInt().coerceIn(0, 255)
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), scanPaint)
        }

        if (showClock && reveal >= 1f) {
            canvas.drawRect(0f, h * 0.88f, w.toFloat(), h.toFloat(), scrimPaint)
            drawClock(canvas, t)
        }

        if (reveal < 1f) {
            revealPaint.color = color
            revealPaint.alpha = (150 * (1f - reveal)).toInt().coerceIn(0, 255)
            canvas.drawLine(0f, revealY, w.toFloat(), revealY, revealPaint)
        }

        val cost = SystemClock.uptimeMillis() - start
        avgFrameMs = avgFrameMs * 0.9f + cost * 0.1f
    }

    /**
     * Builds the moving copy of the art for this frame. Buffers and rects are
     * reused, so the motion path allocates nothing per frame.
     */
    private fun buildMotionFrame(t: Float): Bitmap? {
        val bmp = motionArt ?: return null
        val c = motionCanvas ?: return null
        // A GIF keeps its own frames; DRIFT is a still-art motion only.
        if (animFrames != null && motion == Motion.DRIFT) return null
        bmp.eraseColor(0)
        when (motion) {
            Motion.DRIFT -> {
                // Glyphs move up: destination row r shows source row r + offset.
                val speed = 3.5f + motionIntensity * 0.075f
                var offset = floor(t * speed).toInt() % rows
                if (offset < 0) offset += rows
                for (r in 0 until rows) {
                    val srcRow = (r + offset) % rows
                    tmpSrc.set(0, rowEdge[srcRow], w, rowEdge[srcRow + 1])
                    tmpDst.set(0, rowEdge[r], w, rowEdge[r + 1])
                    c.drawBitmap(art!!, tmpSrc, tmpDst, null)
                }
            }
            Motion.WAVE -> {
                c.drawBitmap(art!!, 0f, 0f, null)
                val atlasBitmap = atlas ?: return bmp
                val bandW = (cols * (0.22f + motionIntensity * 0.0030f))
                    .coerceAtLeast(4f).coerceAtMost(cols.toFloat())
                val speed = cols * (0.40f + 0.0040f * motionIntensity)
                val center = ((t * speed) % cols + cols) % cols
                val half = bandW * 0.5f
                for (row in 0 until rows) {
                    val top = rowEdge[row]
                    val bottom = rowEdge[row + 1]
                    val baseRow = row * cols
                    for (col in 0 until cols) {
                        val raw = abs(col + 0.5f - center)
                        val dist = if (raw > cols * 0.5f) cols - raw else raw
                        if (dist > half) continue
                        val base = cells[baseRow + col].toInt()
                        val lifted = min(levels - 1, base + 1)
                        if (lifted == base) continue
                        val leftPx = (col * cellW).roundToInt()
                        val rightPx = ((col + 1) * cellW).roundToInt().coerceIn(leftPx, w)
                        c.drawRect(
                            leftPx.toFloat(), top.toFloat(),
                            rightPx.toFloat(), bottom.toFloat(), clearPaint
                        )
                        drawGlyph(c, atlasBitmap, lifted, col, row, 255)
                    }
                }
            }
            Motion.GLITCH -> {
                c.drawBitmap(art!!, 0f, 0f, null)
                if (rows > 4 && cols > 4) {
                    // Eight seeded blocks per two seconds: each one glitches for
                    // about two frames, one after the other.
                    val period = 0.25f
                    val slot = floor(t / period).toInt()
                    // Hold each block for two real rendered frames, so a slow
                    // emulator frame still shows it and a fast phone flashes.
                    if (slot != glitchSlot) {
                        glitchSlot = slot
                        glitchFrame = 0
                    }
                    val active = glitchFrame < 2
                    glitchFrame++
                    if (active) {
                        glitchRnd.setSeed(slot * 7919L + 17L)
                        // Keep the block near the middle of the art, where the
                        // glyphs are dense, so a 2-frame swap reads clearly.
                        val bw = max(10, (cols * (0.68f + 0.0010f * motionIntensity)).toInt())
                            .coerceAtMost(cols)
                        val bh = max(8, (rows * (0.68f + 0.0010f * motionIntensity)).toInt())
                            .coerceAtMost(rows)
                        val spreadX = max(1, ((cols - bw) * 0.35f).toInt())
                        val spreadY = max(1, ((rows - bh) * 0.35f).toInt())
                        val cx = (cols - bw) / 2 + glitchRnd.nextInt(spreadX * 2 + 1) - spreadX
                        val cy = (rows - bh) / 2 + glitchRnd.nextInt(spreadY * 2 + 1) - spreadY
                        val c0 = cx.coerceIn(0, max(0, cols - bw))
                        val r0 = cy.coerceIn(0, max(0, rows - bh))
                        val dir = if (glitchRnd.nextBoolean()) 1 else -1
                        val shift = dir * (4 + glitchRnd.nextInt(4) + motionIntensity / 25)
                        val leftPx = (c0 * cellW).roundToInt()
                        val topPx = rowEdge[r0]
                        val rightPx = (min(cols, c0 + bw) * cellW).roundToInt().coerceIn(leftPx, w)
                        val bottomPx = rowEdge[min(rows, r0 + bh)]
                        c.save()
                        c.clipRect(leftPx, topPx, rightPx, bottomPx)
                        c.drawRect(
                            leftPx.toFloat(), topPx.toFloat(),
                            rightPx.toFloat(), bottomPx.toFloat(), clearPaint
                        )
                        c.translate((shift * cellW).roundToInt().toFloat(), 0f)
                        c.drawBitmap(art!!, 0f, 0f, null)
                        c.restore()
                    }
                }
            }
            else -> c.drawBitmap(art!!, 0f, 0f, null)
        }
        return bmp
    }

    /** Plain text of the current grid, one row per line. */
    fun asciiText(): String {
        if (cells.isEmpty() || cols <= 0 || rows <= 0) return ""
        val sb = StringBuilder(rows * (cols + 1))
        for (r in 0 until rows) {
            for (col in 0 until cols) {
                val idx = cells[r * cols + col].toInt().coerceIn(0, max(0, glyphs.size - 1))
                val ch = glyphs.getOrNull(idx)?.ch?.firstOrNull() ?: ' '
                sb.append(ch)
            }
            if (r < rows - 1) sb.append('\n')
        }
        return sb.toString()
    }

    /**
     * Measured ink of the current picture, 0..1 of a cell: mean over the whole
     * grid, mean over the brightest tenth of the cells, and the share of cells
     * that sit on the densest glyph. Used by the tests and the report.
     */
    internal fun debugInk(): String {
        if (cells.isEmpty() || glyphs.isEmpty()) return "ink: no picture"
        val n = cells.size
        val cov = FloatArray(n) { glyphs[cells[it].toInt().coerceIn(0, glyphs.size - 1)].cov }
        var sum = 0f
        var top = 0
        for (i in 0 until n) {
            sum += cov[i]
            if (cells[i].toInt() >= glyphs.size - 1) top++
        }
        val sortedTones = tones.copyOf()
        sortedTones.sort()
        val cut = sortedTones[(n * 0.90f).toInt().coerceIn(0, n - 1)]
        var brightSum = 0f
        var brightCount = 0
        for (i in 0 until n) {
            if (tones[i] >= cut) { brightSum += cov[i]; brightCount++ }
        }
        var sat = 0
        for (c in cells) if (c.toInt() >= (glyphs.size * 0.9f).toInt()) sat++
        return String.format(
            Locale.US,
            "ink: mean=%.3f bright10=%.3f brightN=%d topGlyph=%.1f%% nearTop=%.1f%% max=%.3f glyphs=%d",
            sum / n,
            if (brightCount > 0) brightSum / brightCount else 0f,
            brightCount,
            100f * top / n,
            100f * sat / n,
            glyphs.last().cov,
            glyphs.size
        )
    }

    /** What the last picture build actually produced. Used by the tests. */
    internal fun debugSummary(): String {
        if (cells.isEmpty()) return "no cells built (art=${art != null})"
        var space = 0
        var maxIdx = 0
        var idxSum = 0L
        for (c in cells) {
            if (c.toInt() == 0) space++
            if (c > maxIdx) maxIdx = c.toInt()
            idxSum += c
        }
        var tMin = 1f
        var tMax = 0f
        var tSum = 0f
        for (v in tones) {
            if (v < tMin) tMin = v
            if (v > tMax) tMax = v
            tSum += v
        }
        val covs = glyphs.joinToString(",") { String.format(Locale.US, "%.2f", it.cov) }
        return "grid=$cols x $rows cells=${cells.size} space=$space " +
            "maxGlyph=$maxIdx meanGlyph=${String.format(Locale.US, "%.2f", idxSum.toFloat() / cells.size)} " +
            "tone=$tMin..$tMax mean=${tSum / tones.size} " +
            "glyphs=${glyphs.size} cov=[$covs] atlasW=$atlasW atlasH=$atlasH " +
            "textSize=$textSize cellW=$cellW cellH=$cellH art=${art != null}"
    }

    private fun drawGlyph(
        canvas: Canvas,
        atlasBitmap: Bitmap,
        index: Int,
        col: Int,
        row: Int,
        alpha: Int,
        paint: Paint = atlasPaint
    ) {
        paint.alpha = alpha
        glyphSrc.set(index * atlasW, 0, (index + 1) * atlasW, atlasH)
        val left = (col * cellW).roundToInt()
        val top = (row * cellH).roundToInt()
        glyphDst.set(left, top, left + cellW.roundToInt() + 1, top + cellH.roundToInt() + 1)
        canvas.drawBitmap(atlasBitmap, glyphSrc, glyphDst, paint)
    }

    private fun updateRain(dt: Float, t: Float) {
        if (t < REVEAL_SECONDS + 0.4f) return
        val rate = 0.7f + intensity * 0.9f
        rainAcc += dt * rate
        while (rainAcc >= 1f) {
            rainAcc -= 1f
            spawnDrop()
        }
        val it = rain.iterator()
        while (it.hasNext()) {
            val d = it.next()
            d.y += d.speed * dt
            if (d.y - d.len > rows + 1f) it.remove()
        }
    }

    private fun spawnDrop() {
        if (darkColumns.isEmpty() || rain.size > 26) return
        val col = darkColumns[rainRnd.nextInt(darkColumns.size)]
        rain.add(
            Drop(
                col,
                -rainRnd.nextFloat() * 6f,
                3f + rainRnd.nextFloat() * 5f,
                4 + rainRnd.nextInt(6)
            )
        )
    }

    private fun drawRain(canvas: Canvas, atlasBitmap: Bitmap?) {
        if (atlasBitmap == null || glyphs.isEmpty()) return
        for (d in rain) {
            val head = floor(d.y).toInt()
            for (k in 0 until d.len) {
                val row = head - k
                if (row < 0 || row >= rows) continue
                if (cells[row * cols + d.col].toInt() > 2) continue
                val glyph = (abs((d.col * 31 + row * 17 + k * 7) % (levels - 2)) + 1)
                    .coerceIn(1, levels - 1)
                val fade = 1f - k.toFloat() / d.len
                val alpha = (36f + 120f * fade * (0.6f + 0.4f * intensity)).toInt().coerceIn(0, 255)
                drawGlyph(canvas, atlasBitmap, glyph, d.col, row, alpha)
            }
        }
    }

    private fun drawClock(canvas: Canvas, t: Float) {
        val minute = System.currentTimeMillis() / 60000L
        if (minute != clockStamp) {
            clockStamp = minute
            val now = Date()
            clockText = "[ " + timeDay.format(now).uppercase(Locale.US) +
                "  //  " + timeClock.format(now) + " ]"
        }
        clockPaint.textSize = textSize * 1.12f
        clockPaint.letterSpacing = 0.14f
        // Steady alpha: the clock must not move when motion is OFF or frozen.
        clockPaint.color = color
        clockPaint.alpha = 215
        val textW = clockPaint.measureText(clockText)
        val y = h - textSize * 3.0f
        canvas.drawText(clockText, (w - textW) * 0.5f, y, clockPaint)
    }

    private fun drawGlitch(canvas: Canvas, artBitmap: Bitmap, t: Float, amp: Float, revealY: Float) {
        if (revealY < h * 0.6f) return
        val cycle = 8.4f - amp * 2.1f
        val phase = (t + 2.3f) % cycle
        if (phase > 0.17f) return
        val seed = ((t + 2.3f) / cycle).toInt() * 7919
        val rnd = java.util.Random(seed.toLong())
        glitchPaint.alpha = (150 + 60 * amp).toInt().coerceIn(0, 255)
        glitchPaint.color = color
        canvas.save()
        canvas.clipRect(0f, 0f, w.toFloat(), revealY)
        repeat(3 + (amp * 2.5f).toInt()) {
            val sliceH = (cellH * (0.6f + rnd.nextFloat())).roundToInt().coerceAtLeast(2)
            val sy = rnd.nextInt(max(1, h - sliceH))
            val dx = ((rnd.nextFloat() - 0.5f) * cellW * (3f + 5f * amp)).roundToInt()
            canvas.drawBitmap(
                artBitmap,
                Rect(0, sy, w, sy + sliceH),
                Rect(dx, sy, dx + w, sy + sliceH),
                glitchPaint
            )
        }
        val ty = rnd.nextInt(max(1, h)).toFloat()
        glitchPaint.alpha = 90
        canvas.drawRect(0f, ty, w.toFloat(), ty + max(1f, cellH * 0.12f), glitchPaint)
        canvas.restore()
    }

    companion object {
        private const val REVEAL_SECONDS = 2.4f
        private const val SUPERSAMPLE = 3
        private const val LINE_SPACING = 0.92f
        private const val BLACK_PCT = 0.02f
        private const val WHITE_PCT = 0.995f
        private const val LOCAL_RADIUS = 1.2f
        private const val LOCAL_AMOUNT = 0.45f
        private const val SHELF = 0.06f
        private const val BODY = 0.85f
        private const val S_CURVE = 0.12f
        /** Where the shoulder starts to bend. Under this, tone is untouched. */
        private const val KNEE = 0.72f
        /** Ceiling for ink, as a share of the densest glyph. */
        private const val INK_CEILING = 0.85f
        private const val DITHER = 0.45f
        /** How much cell-scale detail is mixed back into the ink. */
        private const val DETAIL = 0.90f

        /**
         * Soft highlight shoulder. Continuous and smooth at [KNEE], slope 1
         * there, and it approaches 1 without ever clamping, so no two bright
         * cells get squashed onto the same value.
         */
        private fun shoulder(x: Float): Float {
            if (x <= KNEE) return x.coerceIn(0f, 1f)
            val over = (x - KNEE) / (1f - KNEE)
            return (KNEE + (1f - KNEE) * (1f - exp(-over))).coerceIn(0f, 1f)
        }
        const val FIT_FILL = 0
        const val FIT_FIT = 1
        const val FIT_TOP = 2

        private const val ORIENT_W = 0.7f
        /** How much light the shimmer band adds to the glyphs it passes. */
        private const val SHIMMER_INK = 120f

        /** Deterministic per-cell noise. An ordered pattern lines up into
         *  visible stripes on a flat wall; noise does not. */
        private fun hash01(x: Int, y: Int): Float {
            var h = (x + 1) * 0x27d4eb2d xor (y + 1) * 0x165667b1
            h = (h xor (h ushr 15)) * 0x2545f491
            h = h xor (h ushr 13)
            return (h and 0xFFFFFF) / 0xFFFFFF.toFloat()
        }
    }
}
