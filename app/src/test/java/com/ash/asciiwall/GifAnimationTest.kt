package com.ash.asciiwall

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The GIF path, end to end on the JVM: read the sample GIF, check the decoded
 * frames against a reference made by the image tool that wrote the file, then
 * draw two different frames of the animation and look at the pixels.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class GifAnimationTest {

    private val context get() = RuntimeEnvironment.getApplication()

    private fun shot(name: String): String =
        java.io.File(System.getProperty("shot.dir") ?: "screenshots", name).absolutePath

    private fun sample(): GifDecoder.Frames {
        val bytes = context.resources.openRawResource(R.raw.sample_loop).use { it.readBytes() }
        val gif = GifDecoder.decode(bytes)
        assertTrue("the sample GIF did not decode", gif != null)
        return gif!!
    }

    /** Every decoded frame must look like the frame the maker of the file drew. */
    @Test
    fun decodedFramesMatchTheReference() {
        val gif = sample()
        assertEquals("frame count", 16, gif.frames.size)
        assertTrue("delays: ${gif.delays.toList()}", gif.delays.all { it == 90 })
        assertEquals("the sample loops forever", 0, gif.loops)

        val reference = readReference()
        assertEquals("reference frame count", gif.frames.size, reference.size)
        var worst = 0
        for (i in gif.frames.indices) {
            val blocks = blockMeans(gif.frames[i])
            for (k in 0 until 64) {
                val d = kotlin.math.abs(blocks[k] - reference[i][k])
                if (d > worst) worst = d
            }
        }
        println("GIF decode: worst block difference ${worst}/255")
        assertTrue("decoded frames do not match the reference (worst $worst)", worst < 16)
    }

    /** Two frames of the animation, drawn for real, and they differ. */
    @Test
    fun twoFramesOfTheAnimationDiffer() {
        val gif = sample()
        val view = AsciiPreviewView(context)
        view.renderer.columns = Prefs.DEFAULT_COLUMNS
        view.renderer.color = AsciiColor.MONO.rgb
        view.renderer.intensity = Intensity.of(1)
        view.renderer.focusX = Prefs.DEFAULT_FOCUS_X
        view.renderer.focusY = Prefs.DEFAULT_FOCUS_Y
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, 1080, 2400)
        view.renderer.setAnimatedSource(gif.frames, gif.delays)

        assertTrue("the renderer did not take the animation", view.renderer.isAnimated)
        assertEquals("frame count in the renderer", 16, view.renderer.frameCount)

        // The intro runs for 2.4 s. These two times land on frame 6 and frame 12
        // of a 90 ms loop that starts when the intro ends.
        val first = draw(view.renderer, 3.00f)
        val second = draw(view.renderer, 3.50f)

        val a = stats(first)
        val b = stats(second)
        println("GIF frame A mean=${a.mean} lit=${a.lit} levels=${a.levels} ${view.renderer.debugInk()}")
        println("GIF frame B mean=${b.mean} lit=${b.lit} levels=${b.levels}")

        assertTrue("frame A is blank", a.mean > 12f && a.lit > 0.02f && a.levels > 40)
        assertTrue("frame B is blank", b.mean > 12f && b.lit > 0.02f && b.levels > 40)

        val diff = pixelDiff(first, second)
        println("GIF frame difference: ${"%.4f".format(diff)} of pixels")
        assertTrue("the two frames are the same picture ($diff)", diff > 0.01f)

        first.captureRoboImage(shot("preview-gif-frame1-1080x2400.png"))
        second.captureRoboImage(shot("preview-gif-frame2-1080x2400.png"))
    }

    /** Mean luminance of each of the 8 x 8 tiles, the same measure the maker
     *  of the sample file writes out. */
    private fun blockMeans(bmp: Bitmap): IntArray {
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        val bw = bmp.width / 8
        val bh = bmp.height / 8
        val out = IntArray(64)
        for (by in 0 until 8) {
            for (bx in 0 until 8) {
                var sum = 0L
                var count = 0
                for (y in by * bh until (by + 1) * bh) {
                    val row = y * bmp.width
                    for (x in bx * bw until (bx + 1) * bw) {
                        val p = px[row + x]
                        sum += (Color.red(p) * 54 + Color.green(p) * 183 + Color.blue(p) * 19) / 256
                        count++
                    }
                }
                out[by * 8 + bx] = (sum / count).toInt()
            }
        }
        return out
    }

    private fun draw(renderer: AsciiRenderer, t: Float): Bitmap {
        val bmp = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.BLACK)
        renderer.drawFrame(canvas, 1080, 2400, t)
        return bmp
    }

    private class Stats(val mean: Float, val lit: Float, val levels: Int)

    private fun stats(bmp: Bitmap): Stats {
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        var sum = 0L
        var lit = 0
        val used = BooleanArray(256)
        for (p in px) {
            val l = (Color.red(p) * 54 + Color.green(p) * 183 + Color.blue(p) * 19) / 256
            sum += l
            if (l > 40) lit++
            used[l.coerceIn(0, 255)] = true
        }
        var levels = 0
        for (i in 41..255) if (used[i]) levels++
        return Stats(sum.toFloat() / px.size, lit.toFloat() / px.size, levels)
    }

    /** Share of pixels that changed by more than a visible step. */
    private fun pixelDiff(a: Bitmap, b: Bitmap): Float {
        val pa = IntArray(a.width * a.height)
        val pb = IntArray(b.width * b.height)
        a.getPixels(pa, 0, a.width, 0, 0, a.width, a.height)
        b.getPixels(pb, 0, b.width, 0, 0, b.width, b.height)
        var changed = 0
        for (i in pa.indices) {
            if (kotlin.math.abs(Color.red(pa[i]) - Color.red(pb[i])) > 24) changed++
        }
        return changed.toFloat() / pa.size
    }

    /** 8 x 8 luminance blocks per frame, written by tools/make_sample_gif.py. */
    private fun readReference(): List<IntArray> {
        val stream = javaClass.classLoader!!.getResourceAsStream("sample_loop_luma.txt")
            ?: throw IllegalStateException("sample_loop_luma.txt missing")
        val out = ArrayList<IntArray>()
        stream.bufferedReader().forEachLine { line ->
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size == 66) {
                out.add(IntArray(64) { parts[it + 2].toInt() })
            }
        }
        return out
    }
}
