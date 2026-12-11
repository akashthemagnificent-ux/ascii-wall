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
import kotlin.math.max
import kotlin.math.min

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

        assertTrue("frame A is blank", a.mean > 10f && a.lit > 0.01f && a.levels > 40)
        assertTrue("frame B is blank", b.mean > 10f && b.lit > 0.01f && b.levels > 40)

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

    /**
     * A GIF must be cropped and fitted exactly like a photo: the screen shape,
     * centred, no bands. These sources have art on every edge, so a wrong crop
     * shows up at once as a dark border or a short picture.
     */
    @Test
    fun gifFramesFillTheCanvasLikeAPhoto() {
        for (name in listOf("gif_square.gif", "gif_landscape.gif")) {
            val gif = decodeResource(name)
            assertEquals("$name frame count", 8, gif.frames.size)
            // Frame 0 has its cross arm horizontal, so the picture reaches the
            // left and right edges as well as the top and bottom.
            val bmp = renderAnimated(gif.frames, gif.delays, 0)
            val box = litBox(bmp)
            val wCover = box.width.toFloat() / bmp.width
            val hCover = box.height.toFloat() / bmp.height
            println("FILL $name cover w=${"%.3f".format(wCover)} h=${"%.3f".format(hCover)} box=$box")
            assertTrue("$name does not fill the width ($wCover)", wCover > 0.97f)
            assertTrue("$name does not fill the height ($hCover)", hCover > 0.97f)
            assertTrue("$name has no ink at the left edge", borderInk(bmp, 0) > 0)
            assertTrue("$name has no ink at the right edge", borderInk(bmp, 1) > 0)
            assertTrue("$name has no ink at the top edge", borderInk(bmp, 2) > 0)
            assertTrue("$name has no ink at the bottom edge", borderInk(bmp, 3) > 0)
            bmp.captureRoboImage(shot("preview-gif-fill-${name.removeSuffix(".gif")}-1080x2400.png"))
        }
    }

    /** A round shape must stay round, and the GIF path must give the same
     *  pixels as the photo path for the same picture. */
    @Test
    fun aGifIsCroppedExactlyLikeAPhoto() {
        val source = circleBitmap(400, 70f)
        val fromPhoto = renderStill(source)
        val frames = listOf(circleBitmap(400, 70f), circleBitmap(400, 70f))
        val fromGif = renderAnimated(frames, intArrayOf(120, 120), 0)

        val boxPhoto = litBox(fromPhoto)
        val boxGif = litBox(fromGif)
        val aspectPhoto = boxPhoto.width.toFloat() / boxPhoto.height
        val aspectGif = boxGif.width.toFloat() / boxGif.height
        println("CIRCLE photo box=$boxPhoto aspect=${"%.3f".format(aspectPhoto)}")
        println("CIRCLE gif   box=$boxGif aspect=${"%.3f".format(aspectGif)}")

        assertTrue("the photo crop stretches a circle ($aspectPhoto)", kotlin.math.abs(aspectPhoto - 1f) < 0.10f)
        assertTrue("the GIF crop stretches a circle ($aspectGif)", kotlin.math.abs(aspectGif - 1f) < 0.10f)
        assertTrue(
            "the GIF is not fitted like the photo: ${boxGif.width}x${boxGif.height} vs " +
                "${boxPhoto.width}x${boxPhoto.height}",
            kotlin.math.abs(boxGif.width - boxPhoto.width) <= 4 &&
                kotlin.math.abs(boxGif.height - boxPhoto.height) <= 4
        )

        fromPhoto.captureRoboImage(shot("preview-gif-crop-photo-1080x2400.png"))
        fromGif.captureRoboImage(shot("preview-gif-crop-gif-1080x2400.png"))
    }

    /** The art that ships in the app must reach the top and bottom of the phone:
     *  no empty bands above and below. */
    @Test
    fun theShippedSampleReachesTheTopAndBottom() {
        val gif = sample()
        val bmp = renderAnimated(gif.frames, gif.delays, 0)
        val box = litBox(bmp)
        val hCover = box.height.toFloat() / bmp.height
        println("SAMPLE cover h=${"%.3f".format(hCover)} box=$box w=${box.width}")
        assertTrue("the sample leaves empty bands above or below ($hCover)", hCover > 0.90f)
        assertTrue("the sample has no ink near the top", borderInk(bmp, 2) > 0)
        assertTrue("the sample has no ink near the bottom", borderInk(bmp, 3) > 0)
        bmp.captureRoboImage(shot("preview-gif-sample-fill-1080x2400.png"))
    }

    // ------------------------------------------------------------- helpers

    private fun newView(): AsciiPreviewView {
        val view = AsciiPreviewView(context)
        view.renderer.columns = Prefs.DEFAULT_COLUMNS
        view.renderer.color = AsciiColor.MONO.rgb
        view.renderer.intensity = Intensity.of(1)
        view.renderer.focusX = Prefs.DEFAULT_FOCUS_X
        view.renderer.focusY = Prefs.DEFAULT_FOCUS_Y
        // No clock, so the scrim at the bottom cannot hide the picture.
        view.renderer.showClock = false
        return view
    }

    private fun renderStill(source: Bitmap): Bitmap {
        val view = newView()
        view.renderer.setSource(source)
        return draw(view.renderer, 6f)
    }

    private fun renderAnimated(frames: List<Bitmap>, delays: IntArray, frame: Int): Bitmap {
        val view = newView()
        view.renderer.setAnimatedSource(frames, delays)
        // The loop starts after the 2.4 s intro.
        var delayBefore = 0
        for (i in 0 until frame) delayBefore += delays[i]
        val t = 2.4f + (delayBefore + delays.getOrElse(frame) { 100 } / 2) / 1000f
        return draw(view.renderer, t)
    }

    /** A black square with a white disc in the middle. */
    private fun circleBitmap(size: Int, radius: Float): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.BLACK)
        val paint = android.graphics.Paint().apply { color = Color.WHITE; isAntiAlias = true }
        canvas.drawCircle(size / 2f, size / 2f, radius, paint)
        return bmp
    }

    private fun decodeResource(name: String): GifDecoder.Frames {
        val bytes = javaClass.classLoader!!.getResourceAsStream(name)!!.use { it.readBytes() }
        val gif = GifDecoder.decode(bytes)
        assertTrue("$name did not decode", gif != null)
        return gif!!
    }

    private class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = right - left
        val height get() = bottom - top
        override fun toString() = "($left,$top)-($right,$bottom) ${width}x$height"
    }

    /** Bounding box of the lit pixels, ignoring the near-black background. */
    private fun litBox(bmp: Bitmap): Box {
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        var left = bmp.width
        var top = bmp.height
        var right = 0
        var bottom = 0
        for (y in 0 until bmp.height) {
            val row = y * bmp.width
            for (x in 0 until bmp.width) {
                val p = px[row + x]
                val l = (Color.red(p) * 54 + Color.green(p) * 183 + Color.blue(p) * 19) / 256
                if (l > 45) {
                    if (x < left) left = x
                    if (x > right) right = x
                    if (y < top) top = y
                    if (y > bottom) bottom = y
                }
            }
        }
        return Box(left, top, right, bottom)
    }

    /** Lit pixels in the outer 2% band: 0 left, 1 right, 2 top, 3 bottom. */
    private fun borderInk(bmp: Bitmap, side: Int): Int {
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        val band = max(2, (min(bmp.width, bmp.height) * 0.02f).toInt())
        var lit = 0
        when (side) {
            0, 1 -> {
                val x0 = if (side == 0) 0 else bmp.width - band
                for (y in 0 until bmp.height) {
                    for (x in x0 until x0 + band) {
                        val p = px[y * bmp.width + x]
                        if ((Color.red(p) * 54 + Color.green(p) * 183 + Color.blue(p) * 19) / 256 > 45) lit++
                    }
                }
            }
            else -> {
                val y0 = if (side == 2) 0 else bmp.height - band
                for (y in y0 until y0 + band) {
                    for (x in 0 until bmp.width) {
                        val p = px[y * bmp.width + x]
                        if ((Color.red(p) * 54 + Color.green(p) * 183 + Color.blue(p) * 19) / 256 > 45) lit++
                    }
                }
            }
        }
        return lit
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
