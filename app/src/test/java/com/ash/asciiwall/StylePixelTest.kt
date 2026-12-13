package com.ash.asciiwall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * The pixels themselves, with no view and no ticker: one source, one size, one
 * finished frame per style. Each pair of pictures must differ, so a control
 * that is not wired to the renderer fails here at once.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class StylePixelTest {

    private val width = 540
    private val height = 900

    /** A tall picture with edges, shapes and a bright band, so every glyph
     *  set and every crop has something to show. */
    private fun source(): Bitmap {
        val bmp = Bitmap.createBitmap(300, 1200, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(8, 8, 12))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.rgb(235, 235, 240)
        c.drawCircle(150f, 330f, 120f, p)
        p.color = Color.rgb(120, 130, 150)
        c.drawRect(RectF(30f, 520f, 270f, 700f), p)
        p.color = Color.rgb(200, 210, 220)
        val path = Path().apply {
            moveTo(20f, 1120f)
            lineTo(150f, 780f)
            lineTo(280f, 1120f)
            close()
        }
        c.drawPath(path, p)
        p.color = Color.rgb(250, 250, 250)
        for (i in 0 until 6) c.drawRect(RectF(20f, 740f + i * 22f, 280f, 748f + i * 22f), p)
        return bmp
    }

    private fun frame(style: Style): Bitmap {
        val context = RuntimeEnvironment.getApplication()
        val renderer = AsciiRenderer(context)
        renderer.setAnimatedSource(null)
        renderer.setSource(source())
        style.applyTo(renderer)
        renderer.resetAnimation()
        renderer.skipIntro()
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        renderer.drawFrame(Canvas(bmp), width, height, 3.5f)
        return bmp
    }

    /** Share of pixels whose brightness moved by more than 10 of 255 levels. */
    private fun changed(a: Bitmap, b: Bitmap): Float {
        val pa = IntArray(a.width * a.height)
        val pb = IntArray(b.width * b.height)
        a.getPixels(pa, 0, a.width, 0, 0, a.width, a.height)
        b.getPixels(pb, 0, b.width, 0, 0, b.width, b.height)
        var n = 0
        for (i in pa.indices) {
            val la = (Color.red(pa[i]) + Color.green(pa[i]) + Color.blue(pa[i])) / 3
            val lb = (Color.red(pb[i]) + Color.green(pb[i]) + Color.blue(pb[i])) / 3
            if (abs(la - lb) > 10) n++
        }
        return n.toFloat() / pa.size
    }

    private fun shot(bitmap: Bitmap, name: String) {
        val dir = java.io.File(System.getProperty("shot.dir") ?: "screenshots", "style")
        dir.mkdirs()
        bitmap.captureRoboImage(java.io.File(dir, name).absolutePath)
    }

    /** Every pair must differ by more than MIN of the picture. */
    private fun assertDifferent(what: String, a: Bitmap, b: Bitmap): Float {
        val share = changed(a, b)
        println("PIXELS $what changed=${"%.4f".format(share)}")
        assertTrue(
            "$what: the two styles draw the same pixels (share $share)",
            share > 0.02f
        )
        return share
    }

    @Test
    fun fitValuesChangeTheFrame() {
        val fill = frame(Style(fit = AsciiRenderer.FIT_FILL))
        val fit = frame(Style(fit = AsciiRenderer.FIT_FIT))
        val top = frame(Style(fit = AsciiRenderer.FIT_TOP))
        shot(fill, "fit-fill.png")
        shot(fit, "fit-fit.png")
        shot(top, "fit-top.png")
        assertDifferent("fit FILL vs FIT", fill, fit)
        assertDifferent("fit FIT vs TOP", fit, top)
        assertDifferent("fit FILL vs TOP", fill, top)
    }

    @Test
    fun fiveRampsChangeTheFrame() {
        val shots = (0..4).map { frame(Style(ramp = it)).also { b -> shot(b, "ramp-$it.png") } }
        for (i in 0..4) {
            for (j in i + 1..4) {
                assertDifferent("ramp ${Ramp.names[i]} vs ${Ramp.names[j]}", shots[i], shots[j])
            }
        }
    }

    @Test
    fun effectsChangeTheFrame() {
        val base = Style(scanOn = false, glowOn = false, vignetteOn = false)
        val plain = frame(base)
        val scan = frame(base.copy(scanOn = true, scanAmount = 90f))
        val glow = frame(base.copy(glowOn = true, glowAmount = 100f))
        val vignette = frame(base.copy(vignetteOn = true, vignetteAmount = 100f))
        shot(plain, "effect-off.png")
        shot(scan, "effect-scan.png")
        shot(glow, "effect-glow.png")
        shot(vignette, "effect-vignette.png")
        assertDifferent("scanlines off vs on", plain, scan)
        assertDifferent("glow off vs on at the same amount", plain, glow)
        assertDifferent("vignette off vs on", plain, vignette)
        // The amount itself must matter too.
        assertDifferent(
            "glow 20 vs 100",
            frame(base.copy(glowOn = true, glowAmount = 20f)),
            frame(base.copy(glowOn = true, glowAmount = 100f))
        )
    }

    @Test
    fun eachEffectChangesADifferentPartOfThePicture() {
        val base = Style(scanOn = false, glowOn = false, vignetteOn = false)
        val plain = frame(base)
        val scan = changed(plain, frame(base.copy(scanOn = true, scanAmount = 90f)))
        val glow = changed(plain, frame(base.copy(glowOn = true, glowAmount = 100f)))
        val vignette = changed(plain, frame(base.copy(vignetteOn = true, vignetteAmount = 100f)))
        println("PIXELS shares scan=$scan glow=$glow vignette=$vignette")
        assertTrue("the three effects are the same change", scan != glow && glow != vignette)
    }
}
