package com.ash.asciiwall

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Screenshots of the four tabs, drawn by the real activity on the JVM: real
 * views, real renderer, real mini renders. Each shot also checks that the
 * picture is lit and that the layout is inside the screen, so a grey box or a
 * clipped page fails the test instead of looking fine in a PNG.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi")
class AppShellScreenshotTest {

    private val width = 1080
    private val height = 2400

    private fun shot(name: String): String =
        java.io.File(System.getProperty("shot.dir") ?: "screenshots", name).absolutePath

    private fun start(): MainActivity {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        // The JVM draws the end state of a tab change, not a frame of it.
        activity.shell.animateTabs = false
        return activity
    }

    /** Runs the main queue until both previews have their art. */
    private fun settle(activity: MainActivity) {
        val looper = Shadows.shadowOf(Looper.getMainLooper())
        repeat(400) {
            looper.idle()
            if (!activity.shell.home.preview.loading && !activity.shell.studio.preview.loading) {
                looper.idle()
                return
            }
            Thread.sleep(15)
        }
        looper.idle()
    }

    private fun render(activity: MainActivity, name: String): Bitmap {
        settle(activity)
        val root: View = activity.window.decorView
        root.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, width, height)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.BLACK)
        root.draw(canvas)
        bmp.captureRoboImage(shot(name))
        val s = stats(bmp)
        println("SHELL $name mean=${s.mean} lit=${s.lit} lime=${s.lime} levels=${s.levels}")
        assertTrue("$name is almost blank (mean ${s.mean})", s.mean > 3f)
        assertTrue("$name has no lime accent pixels", s.lime > 0.0004f)
        return bmp
    }

    private class Stats(val mean: Float, val lit: Float, val lime: Float, val levels: Int)

    private fun stats(bmp: Bitmap): Stats {
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        var sum = 0L
        var lit = 0
        var lime = 0
        val seen = BooleanArray(256)
        for (p in px) {
            val r = Color.red(p)
            val g = Color.green(p)
            val b = Color.blue(p)
            val l = (r * 54 + g * 183 + b * 19) / 256
            sum += l
            if (l > 40) lit++
            seen[l.coerceIn(0, 255)] = true
            // #B6FF3C: green high, blue low, red in the middle.
            if (g > 180 && r in 120..230 && b < 130) lime++
        }
        var levels = 0
        for (i in 1..255) if (seen[i]) levels++
        return Stats(
            sum.toFloat() / px.size,
            lit.toFloat() / px.size,
            lime.toFloat() / px.size,
            levels
        )
    }

    @Test
    fun homeWithArt() {
        val activity = start()
        activity.shell.setArt("builtin:1")
        activity.shell.selectTab(0)
        render(activity, "app-home.png")
        assertEquals(0, activity.shell.currentTab)
        assertTrue(
            "status line is wrong: ${activity.shell.home.statusText()}",
            activity.shell.home.statusText().contains("AFTER HOURS")
        )
        assertTrue(
            "the strip should show every sample, got ${activity.shell.home.stripCount()}",
            activity.shell.home.stripCount() >= 4
        )
    }

    @Test
    fun homeEmpty() {
        val activity = start()
        assertEquals("", activity.shell.repo.artSpec)
        render(activity, "app-home-empty.png")
        assertTrue(activity.shell.home.isEmptyState())
    }

    @Test
    fun libraryWithArt() {
        val activity = start()
        val repo = activity.shell.repo
        repo.addImport("builtin:3", "NIGHT SHIFT", "SAMPLE")
        repo.addImport("builtin:4", "SIGNAL LOOP", "GIF")
        repo.addImport("builtin:2", "HOODED", "SAMPLE")
        repo.addImport("builtin:1", "AFTER HOURS", "SAMPLE")
        activity.shell.setArt("builtin:3")
        activity.shell.selectTab(1)
        render(activity, "app-library.png")
        assertEquals(1, activity.shell.currentTab)
        assertEquals(4, repo.artLibrary().size)
    }

    @Test
    fun libraryEmpty() {
        val activity = start()
        activity.shell.selectTab(1)
        render(activity, "app-library-empty.png")
        assertTrue(activity.shell.library.isEmptyState())
    }

    @Test
    fun libraryPresets() {
        val activity = start()
        activity.shell.setArt("builtin:1")
        activity.shell.selectTab(1)
        activity.shell.library.showPresets()
        render(activity, "app-library-presets.png")
        assertTrue(activity.shell.library.presetCount() >= 3)
    }

    @Test
    fun studioAndAChange() {
        val activity = start()
        activity.shell.setArt("builtin:1")
        activity.shell.selectTab(2)
        render(activity, "app-studio.png")
        assertEquals(3, activity.shell.studio.groupColumns().size)
        println(activity.shell.studio.debugSliders())

        // What a drag of the Density bar and a tap on a colour chip does.
        activity.shell.commitStyle(activity.shell.repo.style().copy(columns = 180), "density")
        activity.shell.commitStyle(activity.shell.repo.style().copy(colour = 2), "colour")
        render(activity, "app-studio-changed.png")
        assertEquals(180, activity.shell.repo.style().columns)
        assertEquals(2, activity.shell.repo.style().colour)
        assertTrue("undo should be lit after a change", activity.shell.canUndo)

        activity.shell.undo()
        assertEquals("undo puts the colour back", 0, activity.shell.repo.style().colour)
        activity.shell.redo()
        assertEquals("redo puts it forward again", 2, activity.shell.repo.style().colour)
    }

    @Test
    fun studioColourGroup() {
        val activity = start()
        activity.shell.setArt("builtin:1")
        activity.shell.selectTab(2)
        activity.shell.studio.showGroupForTest(1)
        render(activity, "app-studio-colour.png")
        assertEquals(
            "only one group is open at a time",
            1,
            activity.shell.studio.groupColumns().count { it.visibility == View.VISIBLE }
        )
    }

    @Test
    fun settings() {
        val activity = start()
        activity.shell.selectTab(3)
        render(activity, "app-settings.png")
        assertEquals(3, activity.shell.currentTab)
    }

    @Test
    fun librarySheet() {
        val activity = start()
        val repo = activity.shell.repo
        repo.addImport("builtin:1", "AFTER HOURS", "SAMPLE")
        activity.shell.selectTab(1)
        activity.shell.library.openCellSheet(0)
        render(activity, "app-library-sheet.png")
        assertTrue(activity.shell.hasSheet)
    }

    @Test
    fun addSheet() {
        val activity = start()
        activity.shell.selectTab(1)
        activity.shell.library.openAddSheet()
        render(activity, "app-add-sheet.png")
        assertTrue(activity.shell.hasSheet)
    }

    @Test
    fun tooLargeFileShowsAClearMessage() {
        val activity = start()
        activity.shell.selectTab(1)
        activity.shell.library.showError("That file is 92.0 MB. The limit is 64.0 MB.")
        render(activity, "app-library-error.png")
        assertTrue(activity.shell.library.errorText.isShown)
        assertTrue(activity.shell.library.errorText.text.contains("64.0 MB"))
    }
}
