package com.ash.asciiwall

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Draws the real preview view on the JVM with Robolectric native graphics and
 * writes PNGs to <repo>/screenshots. Nothing is mocked: the view, the renderer,
 * the glyph measuring, the tone pipeline and the bitmap drawing all run, so a
 * black or empty preview fails the test.
 *
 * The frame is taken 6 s into the animation with the clock the test controls,
 * so the 2.4 s intro cannot hide the picture.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class PreviewScreenshotTest {

    private val context get() = RuntimeEnvironment.getApplication()

    /** PNGs go to <repo>/screenshots, set by app/build.gradle.kts. */
    private fun shot(name: String): String =
        java.io.File(System.getProperty("shot.dir") ?: "screenshots", name).absolutePath

    private fun buildView(w: Int, h: Int): AsciiPreviewView {
        val view = AsciiPreviewView(context)
        view.renderer.columns = Prefs.DEFAULT_COLUMNS
        view.renderer.intensity = Intensity.of(1)
        view.renderer.showClock = true
        view.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, w, h)
        return view
    }

    /** Draws a settled frame of the preview view and checks the pixels. */
    private fun capture(
        spec: String,
        w: Int,
        h: Int,
        colour: AsciiColor,
        tag: String,
        source: Bitmap? = null
    ): Bitmap {
        val view = buildView(w, h)
        view.renderer.color = colour.rgb
        view.renderer.focusX = Prefs.DEFAULT_FOCUS_X
        view.renderer.focusY = Prefs.DEFAULT_FOCUS_Y
        view.renderer.setSource(source ?: Art.load(context, spec))
        view.renderer.resetAnimation()

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.BLACK)
        view.renderer.drawFrame(canvas, w, h, 6f)

        val s = stats(bmp)
        println("SHOT $tag ${w}x$h mean=${s.mean} lit=${s.lit} levels=${s.levels} max=${s.max}")
        println("  ${view.renderer.debugInk()}")
        println("  ${view.renderer.debugSummary()}")

        assertTrue("$tag is blank (mean ${s.mean}, brightest ${s.max})", s.mean > 12f)
        assertTrue("$tag has too few lit pixels (${s.lit})", s.lit > 0.02f)
        assertTrue("$tag shows no glyph shapes (${s.levels} levels)", s.levels > 40)

        bmp.captureRoboImage(shot("$tag.png"))
        return bmp
    }

    private class Stats(val mean: Float, val lit: Float, val levels: Int, val max: Int)

    private fun stats(bmp: Bitmap): Stats {
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        var sum = 0L
        var lit = 0
        var maxL = 0
        val levels = BooleanArray(256)
        for (p in px) {
            val l = (Color.red(p) * 54 + Color.green(p) * 183 + Color.blue(p) * 19) / 256
            sum += l
            if (l > 40) lit++
            levels[l.coerceIn(0, 255)] = true
            if (l > maxL) maxL = l
        }
        var used = 0
        for (i in 41..255) if (levels[i]) used++
        return Stats(sum.toFloat() / px.size, lit.toFloat() / px.size, used, maxL)
    }

    @Test
    fun builtinArtInMono() {
        capture("builtin:1", 1080, 2400, AsciiColor.MONO, "preview-builtin1-mono-1080x2400")
        capture("builtin:2", 1080, 2400, AsciiColor.MONO, "preview-builtin2-mono-1080x2400")
        capture("builtin:3", 1080, 2400, AsciiColor.MONO, "preview-builtin3-mono-1080x2400")
    }

    @Test
    fun builtinArtInEveryColour() {
        capture("builtin:1", 1080, 2400, AsciiColor.AMBER, "preview-builtin1-amber-1080x2400")
        capture("builtin:1", 1080, 2400, AsciiColor.MINT, "preview-builtin1-mint-1080x2400")
        capture("builtin:1", 1080, 2400, AsciiColor.PINK, "preview-builtin1-pink-1080x2400")
    }

    @Test
    fun importedPhoto() {
        val stream = javaClass.classLoader!!.getResourceAsStream("dim.jpg")
            ?: throw IllegalStateException("dim.jpg missing from test resources")
        val photo = BitmapFactory.decodeStream(stream)
        assertTrue("test photo did not decode", photo != null && photo.width > 100)
        capture(FIRST, 1080, 2400, AsciiColor.MONO, "preview-import-mono-1080x2400", photo)
    }

    @Test
    fun wideScreen() {
        capture("builtin:1", 1440, 2560, AsciiColor.AMBER, "preview-builtin1-amber-1440x2560")
    }

    /** The launch path: no taps, first frame on screen, art already visible. */
    @Test
    fun previewShowsArtOnTheFirstFrame() {
        val view = buildView(1080, 2400)
        view.renderer.color = AsciiColor.MONO.rgb
        view.renderer.setSource(Art.load(context, FIRST))
        view.renderer.resetAnimation()
        view.renderer.skipIntro()

        val bmp = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.BLACK)
        // nowMs is only 50 ms after the start: the intro would still be black.
        view.renderer.render(canvas, 1080, 2400, android.os.SystemClock.uptimeMillis() + 50)
        val s = stats(bmp)
        println("SHOT first-frame mean=${s.mean} lit=${s.lit} max=${s.max}")
        assertTrue("first frame is blank (max ${s.max})", s.max > 150)
        assertTrue("first frame shows almost no art (${s.lit})", s.lit > 0.005f)
        bmp.captureRoboImage(shot("preview-first-frame-1080x2400.png"))
    }

    @Test
    fun buildTimeIsSane() {
        val view = buildView(1080, 2400)
        view.renderer.setSource(Art.load(context, "builtin:1"))
        val bmp = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        val started = System.nanoTime()
        view.renderer.drawFrame(Canvas(bmp), 1080, 2400, 6f)
        val ms = (System.nanoTime() - started) / 1_000_000
        println("build+draw $ms ms, delay ${view.renderer.frameDelayMs} ms")
        assertTrue("picture build is far too slow for a live wallpaper: $ms ms", ms < 4000)
    }

    private companion object {
        const val FIRST = "builtin:1"
    }
}
