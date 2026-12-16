package com.ash.asciiwall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * P3 motion engine: OFF stays still, DRIFT/WAVE/GLITCH really move, intensity
 * changes the amount, battery saver freezes the picture and caps the loop at
 * 10 fps, and the style survives a save and reload.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class MotionTest {

    private val context get() = RuntimeEnvironment.getApplication()
    private val width = 540
    private val height = 900

    /** A picture with edges, shapes and a bright band, so every glyph row has ink. */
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

    /** A single bright disc in the middle, clear of the top and bottom edges. */
    private fun discSource(): Bitmap {
        val bmp = Bitmap.createBitmap(300, 1200, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.BLACK)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        c.drawCircle(150f, 600f, 130f, p)
        return bmp
    }

    private fun draw(renderer: AsciiRenderer, t: Float): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.BLACK)
        renderer.drawFrame(canvas, width, height, t)
        return bmp
    }

    /** Two frames 400 ms apart from one renderer, so the build is shared. */
    private fun pair(
        style: Style,
        t1: Float = 3.5f,
        t2: Float = 3.9f,
        saver: Boolean = false,
        src: () -> Bitmap = { source() }
    ): Pair<Bitmap, Bitmap> {
        val renderer = AsciiRenderer(context)
        renderer.setAnimatedSource(null)
        renderer.setSource(src())
        style.applyTo(renderer)
        renderer.saverOn = saver
        renderer.resetAnimation()
        renderer.skipIntro()
        return draw(renderer, t1) to draw(renderer, t2)
    }

    /** Share of pixels whose brightness moved by more than 10 of 255 levels. */
    private fun changed(a: Bitmap, b: Bitmap): Float {
        val pa = IntArray(a.width * a.height)
        val pb = IntArray(b.width * b.height)
        a.getPixels(pa, 0, a.width, 0, 0, a.width, a.height)
        b.getPixels(pb, 0, b.width, 0, 0, b.width, b.height)
        var n = 0
        for (i in pa.indices) {
            val la = (Color.red(pa[i]) * 54 + Color.green(pa[i]) * 183 + Color.blue(pa[i]) * 19) / 256
            val lb = (Color.red(pb[i]) * 54 + Color.green(pb[i]) * 183 + Color.blue(pb[i]) * 19) / 256
            if (abs(la - lb) > 10) n++
        }
        return n.toFloat() / pa.size
    }

    private fun identical(a: Bitmap, b: Bitmap): Boolean {
        val pa = IntArray(a.width * a.height)
        val pb = IntArray(b.width * b.height)
        a.getPixels(pa, 0, a.width, 0, 0, a.width, a.height)
        b.getPixels(pb, 0, b.width, 0, 0, b.width, b.height)
        return pa.contentEquals(pb)
    }

    /** Mean y of the lit pixels, used to prove DRIFT moves the art up. */
    private fun litCentroidY(bmp: Bitmap): Float {
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        var sum = 0.0
        var count = 0L
        for (y in 0 until bmp.height) {
            val row = y * bmp.width
            for (x in 0 until bmp.width) {
                val p = px[row + x]
                val l = (Color.red(p) * 54 + Color.green(p) * 183 + Color.blue(p) * 19) / 256
                if (l > 40) {
                    sum += y
                    count++
                }
            }
        }
        return if (count == 0L) 0f else (sum / count).toFloat()
    }

    @Test
    fun motionOffIsStill() {
        val style = Style(motion = Motion.OFF, clock = false)
        val (a, b) = pair(style)
        val share = changed(a, b)
        println("MOTION off share=${"%.4f".format(share)} exact=${identical(a, b)}")
        assertTrue(
            "OFF moved: two frames 400 ms apart differ (share $share)",
            share < 0.0001f && identical(a, b)
        )
    }

    @Test
    fun driftWaveGlitchEachMove() {
        val styles = mapOf(
            Motion.DRIFT to Style(motion = Motion.DRIFT, motionIntensity = 40, clock = false),
            Motion.WAVE to Style(motion = Motion.WAVE, motionIntensity = 40, clock = false),
            Motion.GLITCH to Style(motion = Motion.GLITCH, motionIntensity = 40, clock = false)
        )
        for ((mode, style) in styles) {
            val (a, b) = when (mode) {
                Motion.DRIFT -> pair(style, src = { discSource() })
                Motion.GLITCH -> pair(style, src = { Art.load(context, "builtin:3")!! })
                else -> pair(style)
            }
            val share = changed(a, b)
            println("MOTION ${mode.key} share=${"%.4f".format(share)}")
            assertTrue(
                "${mode.key} did not move: share $share is under 0.02",
                share > 0.02f
            )
            if (mode == Motion.DRIFT) {
                val ya = litCentroidY(a)
                val yb = litCentroidY(b)
                println("MOTION drift centroid y=${"%.1f".format(ya)} -> ${"%.1f".format(yb)}")
                assertTrue(
                    "DRIFT did not move the art upward (centroid $ya -> $yb)",
                    yb < ya - 1.5f
                )
            }
        }
    }

    @Test
    fun intensityChangesTheAmount() {
        val low = Style(motion = Motion.WAVE, motionIntensity = 10, clock = false)
        val high = Style(motion = Motion.WAVE, motionIntensity = 90, clock = false)
        val (la, lb) = pair(low)
        val (ha, hb) = pair(high)
        val lowShare = changed(la, lb)
        val highShare = changed(ha, hb)
        println("MOTION intensity low=${"%.4f".format(lowShare)} high=${"%.4f".format(highShare)}")
        assertTrue("low intensity did not move (share $lowShare)", lowShare > 0.02f)
        assertTrue("high intensity did not move (share $highShare)", highShare > 0.02f)
        assertTrue(
            "intensity 10 and 90 move the same amount ($lowShare vs $highShare)",
            abs(highShare - lowShare) > 0.01f
        )
    }

    @Test
    fun batterySaverFreezesMotion() {
        val style = Style(motion = Motion.DRIFT, motionIntensity = 40, clock = false)
        val renderer = AsciiRenderer(context)
        renderer.setAnimatedSource(null)
        renderer.setSource(discSource())
        style.applyTo(renderer)
        renderer.saverOn = true
        renderer.resetAnimation()
        renderer.skipIntro()
        val a = draw(renderer, 3.5f)
        val b = draw(renderer, 3.9f)
        val share = changed(a, b)
        println(
            "MOTION saver share=${"%.4f".format(share)} exact=${identical(a, b)} " +
                "cap=${renderer.effectiveFpsCap} delay=${renderer.frameDelayMs}"
        )
        assertTrue(
            "battery saver did not freeze the motion (share $share)",
            share < 0.0001f && identical(a, b)
        )
        assertEquals("battery saver cap", 10, renderer.effectiveFpsCap)
        assertTrue(
            "battery saver loop delay is under 100 ms: ${renderer.frameDelayMs}",
            renderer.frameDelayMs >= 100L
        )
    }

    @Test
    fun motionStyleSurvivesReload() {
        val prefs = context.getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val repo = Repo(context)
        repo.batterySaver = true
        repo.saveStyle(Style(motion = Motion.GLITCH, motionIntensity = 73))
        val reloaded = Repo(context).style()
        println("MOTION reload mode=${reloaded.motion} intensity=${reloaded.motionIntensity}")
        assertEquals(Motion.GLITCH, reloaded.motion)
        assertEquals(73, reloaded.motionIntensity)
        assertTrue("battery saver pref did not survive", Repo(context).batterySaver)

        val json = Style(motion = Motion.WAVE, motionIntensity = 12).toJson()
        val round = Style.fromJson(json)
        assertEquals(Motion.WAVE, round.motion)
        assertEquals(12, round.motionIntensity)
    }
}
