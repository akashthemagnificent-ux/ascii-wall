package com.ash.asciiwall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import android.view.ViewGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * P4: wallpaper status helper, 1080x1920 PNG export, ASCII rows, main-control
 * content descriptions, and reduce motion freezing the preview.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class P4Test {

    private val context get() = RuntimeEnvironment.getApplication()

    private fun freshRepo(): Repo {
        context.getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE).edit().clear().commit()
        return Repo(context)
    }

    private fun findView(root: View, desc: String): View? {
        if (root.contentDescription == desc) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findView(root.getChildAt(i), desc)?.let { return it }
            }
        }
        return null
    }

    @Test
    fun wallpaperStatusReflectsService() {
        assertTrue(WallpaperStatus.isActive("com.ash.asciiwall", "com.ash.asciiwall"))
        assertFalse(WallpaperStatus.isActive("com.ash.asciiwall", "com.android.wallpaper"))
        assertFalse(WallpaperStatus.isActive("com.ash.asciiwall", null))
        assertFalse(WallpaperStatus.isActive("com.ash.asciiwall", ""))
        assertFalse(WallpaperStatus.isActive("", null))
        println("P4 wallpaper status helper: own package true, other/null/empty false")
    }

    @Test
    fun exportPngIs1080x1920AndNotEmpty() {
        val repo = freshRepo()
        repo.artSpec = "builtin:1"
        repo.saveStyle(Style(clock = false))
        val file = Export.writePng(context, repo)
        assertNotNull("the PNG file was not written", file)
        assertTrue("the PNG file is too small", file!!.length() > 10000L)
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        assertEquals("PNG width", 1080, opts.outWidth)
        assertEquals("PNG height", 1920, opts.outHeight)
        val bmp = BitmapFactory.decodeFile(file.absolutePath)
        assertNotNull("the PNG could not be decoded", bmp)
        assertTrue("the PNG is not 1080x1920", bmp!!.width == 1080 && bmp.height == 1920)
        var lit = 0
        var total = 0
        for (y in 0 until bmp.height step 8) {
            for (x in 0 until bmp.width step 8) {
                val p = bmp.getPixel(x, y)
                val lum = (Color.red(p) * 54 + Color.green(p) * 183 + Color.blue(p) * 19) / 256
                if (lum > 35) lit++
                total++
            }
        }
        println("P4 export png 1080x1920 bytes=${file.length()} lit=$lit/$total")
        assertTrue("the exported PNG is almost black", lit > total / 100)
    }

    @Test
    fun asciiTextHasRows() {
        val repo = freshRepo()
        repo.artSpec = "builtin:1"
        repo.saveStyle(Style(clock = false))
        val text = Export.asciiText(context, repo)
        val lines = text.lines()
        assertTrue("ASCII text has too few rows: ${lines.size}", lines.size > 10)
        val style = repo.style()
        assertTrue("ASCII rows have the wrong width", lines.all { it.length == style.columns })
        assertTrue("ASCII text has no glyphs", text.any { it != ' ' && it != '\n' })
        assertEquals(Export.rows(text), lines.size)
        println("P4 ascii text rows=${lines.size} cols=${style.columns} chars=${text.length}")
    }

    @Test
    fun contentDescriptionsOnMainControls() {
        val prefs = context.getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        prefs.edit().putBoolean(Prefs.KEY_ONBOARDED, true).commit()
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        activity.shell.animateTabs = false
        activity.shell.setArt("builtin:1")
        activity.shell.selectTab(0, animate = false)
        val expected = listOf(
            "Share art",
            "Preview of AFTER HOURS, live, 30 fps",
            "Art: AFTER HOURS",
            "Add art",
            "Motion: Drift",
            "Intensity 40 percent",
            "Reduce motion"
        )
        for (desc in expected) {
            assertNotNull("missing content description: $desc", findView(activity.shell, desc))
        }
        println("P4 content descriptions ok: ${expected.joinToString(" | ")}")
    }

    private fun source(): Bitmap {
        val bmp = Bitmap.createBitmap(300, 1200, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(8, 8, 12))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.rgb(235, 235, 240)
        c.drawCircle(150f, 330f, 120f, p)
        p.color = Color.rgb(120, 130, 150)
        c.drawRect(30f, 520f, 270f, 700f, p)
        p.color = Color.rgb(250, 250, 250)
        for (i in 0 until 6) c.drawRect(20f, 740f + i * 22f, 280f, 748f + i * 22f, p)
        return bmp
    }

    private fun draw(renderer: AsciiRenderer, t: Float): Bitmap {
        val bmp = Bitmap.createBitmap(540, 900, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.BLACK)
        renderer.drawFrame(canvas, 540, 900, t)
        return bmp
    }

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

    @Test
    fun reduceMotionFreezesPreview() {
        val repo = freshRepo()
        repo.reduceMotion = true
        assertTrue("reduce motion pref did not survive", Repo(context).reduceMotion)
        val view = AsciiPreviewView(context)
        view.setReduceMotion(true)
        assertTrue("the preview did not take reduce motion", view.renderer.reduceMotion)

        val renderer = AsciiRenderer(context)
        renderer.setAnimatedSource(null)
        renderer.setSource(source())
        Style(motion = Motion.DRIFT, motionIntensity = 40, clock = false).applyTo(renderer)
        renderer.reduceMotion = true
        renderer.resetAnimation()
        renderer.skipIntro()
        val a = draw(renderer, 3.5f)
        val b = draw(renderer, 3.9f)
        val share = changed(a, b)
        println("P4 reduce motion preview share=${"%.4f".format(share)}")
        assertTrue("reduce motion did not freeze the preview (share $share)", share < 0.0001f)
    }
}
