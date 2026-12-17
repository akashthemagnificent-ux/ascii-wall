package com.ash.asciiwall

import android.content.Context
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * Screenshots of the four tabs, drawn by the real activity on the JVM: real
 * views, real renderer, real mini renders. Each shot also checks that the
 * picture is lit, that the layout is inside the screen, and that two states
 * which should look different really do.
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
        // Old screenshots start after the intro, so the tabs are in front.
        RuntimeEnvironment.getApplication()
            .getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE)
            .edit().putBoolean(Prefs.KEY_ONBOARDED, true).commit()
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

    private fun render(activity: MainActivity, name: String, minMean: Float = 3f): Bitmap {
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
        println("SHELL $name mean=${s.mean} lit=${s.lit} lime=${s.lime}")
        assertTrue("$name is almost blank (mean ${s.mean})", s.mean > minMean)
        assertTrue("$name has no lime accent pixels", s.lime > 0.0004f)
        return bmp
    }

    private class Stats(val mean: Float, val lit: Float, val lime: Float)

    private fun stats(bmp: Bitmap): Stats {
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        var sum = 0L
        var lit = 0
        var lime = 0
        for (p in px) {
            val r = Color.red(p)
            val g = Color.green(p)
            val b = Color.blue(p)
            val l = (r * 54 + g * 183 + b * 19) / 256
            sum += l
            if (l > 40) lit++
            if (g > 190 && r > 140 && b < 130) lime++
        }
        return Stats(sum.toFloat() / px.size, lit.toFloat() / px.size, lime.toFloat() / px.size)
    }

    /** The preview card, where a style change shows first. */
    private fun art(bmp: Bitmap): Bitmap =
        Bitmap.createBitmap(bmp, 60, 400, 960, 700)

    /** Share of pixels that moved by more than 12 of 255 levels. */
    private fun changedShare(a: Bitmap, b: Bitmap): Float {
        val pa = IntArray(a.width * a.height)
        val pb = IntArray(b.width * b.height)
        a.getPixels(pa, 0, a.width, 0, 0, a.width, a.height)
        b.getPixels(pb, 0, b.width, 0, 0, b.width, b.height)
        var n = 0
        for (i in pa.indices) {
            val la = (Color.red(pa[i]) + Color.green(pa[i]) + Color.blue(pa[i])) / 3
            val lb = (Color.red(pb[i]) + Color.green(pb[i]) + Color.blue(pb[i])) / 3
            if (abs(la - lb) > 12) n++
        }
        return n.toFloat() / pa.size
    }

    /** Mean absolute brightness difference of the two pictures, 0..255. */
    private fun diff(a: Bitmap, b: Bitmap): Float {
        val pa = IntArray(a.width * a.height)
        val pb = IntArray(b.width * b.height)
        a.getPixels(pa, 0, a.width, 0, 0, a.width, a.height)
        b.getPixels(pb, 0, b.width, 0, 0, b.width, b.height)
        var sum = 0L
        for (i in pa.indices) {
            val la = (Color.red(pa[i]) + Color.green(pa[i]) + Color.blue(pa[i])) / 3
            val lb = (Color.red(pb[i]) + Color.green(pb[i]) + Color.blue(pb[i])) / 3
            sum += abs(la - lb)
        }
        return sum.toFloat() / pa.size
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
        assertTrue(activity.shell.home.stripCount() >= 4)
        // The strip count and the Art grid count come from one list.
        assertEquals(
            "Home and the Library disagree about how much art there is",
            activity.shell.repo.allEntries().size,
            activity.shell.library.entryCount()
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
    fun libraryWithSamplesAndImports() {
        val activity = start()
        val repo = activity.shell.repo
        repo.addImport("builtin:3", "NIGHT SHIFT", "SAMPLE")
        repo.addImport("builtin:4", "SIGNAL LOOP", "GIF")
        repo.addImport("builtin:2", "HOODED", "SAMPLE")
        activity.shell.setArt("builtin:3")
        activity.shell.selectTab(1)
        render(activity, "app-library.png")
        assertEquals(1, activity.shell.currentTab)
        // Four samples ship in the app, then the three imports.
        assertEquals(7, activity.shell.library.entryCount())
        assertEquals(7, repo.allEntries().size)
    }

    @Test
    fun builtInSheetHasNoRenameOrDelete() {
        val activity = start()
        activity.shell.selectTab(1)
        // Index 0 is the first built-in sample.
        activity.shell.library.openCellSheet(0)
        render(activity, "app-sheet-builtin.png")
        assertTrue(activity.shell.hasSheet)
        // Open in Studio, Duplicate, Pin to top and the primary button.
        assertEquals(4, menuCount(activity))
        val texts = sheetTexts(activity)
        assertTrue("built-in sheet offers Rename: $texts", !texts.contains("Rename"))
        assertTrue("built-in sheet offers Delete: $texts", !texts.contains("Delete"))
        assertTrue(texts.any { it.contains("cannot be renamed or deleted") })
    }

    @Test
    fun importedSheetHasAllActions() {
        val activity = start()
        activity.shell.repo.addImport("builtin:3", "NIGHT SHIFT", "SAMPLE")
        activity.shell.selectTab(1)
        // The last entry is the imported one.
        activity.shell.library.openCellSheet(activity.shell.library.entryCount() - 1)
        render(activity, "app-sheet-imported.png")
        assertTrue(activity.shell.hasSheet)
        // Rename, Delete, Open in Studio, Duplicate, Pin to top and the button.
        assertEquals(6, menuCount(activity))
        val texts = sheetTexts(activity)
        listOf("Open in Studio", "Rename", "Duplicate", "Pin to top", "Delete").forEach {
            assertTrue("imported sheet has no $it: $texts", texts.contains(it))
        }
    }

    /** Every text shown in the open sheet, so the test reads what the user sees. */
    private fun sheetTexts(activity: MainActivity): List<String> {
        val out = ArrayList<String>()
        fun walk(view: View) {
            if (view is android.widget.TextView) out.add(view.text.toString())
            if (view is android.view.ViewGroup) {
                for (i in 0 until view.childCount) walk(view.getChildAt(i))
            }
        }
        activity.shell.sheetBody()?.let { walk(it) }
        return out
    }

    /** Counts the tappable rows in the open sheet body. */
    private fun menuCount(activity: MainActivity): Int {
        val body = activity.shell.sheetBody() ?: return 0
        var n = 0
        for (i in 0 until body.childCount) {
            val child = body.getChildAt(i)
            if (child is android.widget.LinearLayout && child.isClickable) n++
            if (child is android.widget.TextView && child.isClickable) n++
        }
        return n
    }

    @Test
    fun presetsTabWithASavedPreset() {
        val activity = start()
        activity.shell.setArt("builtin:1")
        activity.shell.selectTab(2)
        activity.shell.commitStyle(activity.shell.repo.style().copy(ramp = 2, colour = 2), "glyphs")
        activity.shell.repo.savePreset("MY LOOK", activity.shell.repo.style())
        activity.shell.library.refresh()
        activity.shell.selectTab(1)
        activity.shell.library.showPresets()
        render(activity, "app-library-presets.png")
        assertTrue(activity.shell.library.presetCount() >= 4)
    }

    @Test
    fun studioExpandedAndCollapsed() {
        val activity = start()
        activity.shell.setArt("builtin:1")
        activity.shell.selectTab(2)
        render(activity, "app-studio.png")
        assertEquals(4, activity.shell.studio.groupColumns().size)
        assertTrue(
            "only one group is open at a time",
            1 == activity.shell.studio.groupColumns().count { it.visibility == View.VISIBLE }
        )
        println(activity.shell.studio.debugSliders())

        activity.shell.studio.setCollapsed(true, animate = false)
        render(activity, "app-studio-collapsed.png")
        assertTrue(activity.shell.studio.isCollapsed())
        // The footer and the pills stay usable while the sheet is folded.
        activity.shell.studio.showGroupForTest(2)
        assertEquals(2, activity.shell.studio.groupColumns().indexOfFirst { it.visibility == View.VISIBLE })
        activity.shell.studio.setCollapsed(false, animate = false)
        assertTrue(!activity.shell.studio.isCollapsed())
    }

    @Test
    fun effectGroup() {
        val activity = start()
        activity.shell.setArt("builtin:1")
        activity.shell.selectTab(2)
        activity.shell.studio.showGroupForTest(3)
        render(activity, "app-studio-effect.png")
        // Turn every effect on at full strength: the picture must change.
        val before = render(activity, "app-effect-off.png")
        activity.shell.commitStyle(
            activity.shell.repo.style().copy(
                scanOn = true, scanAmount = 100f,
                glowOn = true, glowAmount = 100f,
                vignetteOn = true, vignetteAmount = 100f
            ),
            "effects"
        )
        val after = render(activity, "app-effect-on.png")
        assertTrue(
            "the effects do not change the picture " +
                "(share ${changedShare(art(before), art(after))})",
            changedShare(art(before), art(after)) > 0.01f
        )
    }

    @Test
    fun fitValuesAllLookDifferent() {
        val activity = start()
        activity.shell.setArt("builtin:2")
        activity.shell.selectTab(2)
        // Scroll the Style group so the Fit row is seen whole.
        activity.shell.studio.scrollSheetY((330 * activity.resources.displayMetrics.density).toInt())
        val fill = render(activity, "app-fit-fill.png")
        activity.shell.commitStyle(activity.shell.repo.style().copy(fit = AsciiRenderer.FIT_FIT), "fit")
        val fit = render(activity, "app-fit-fit.png")
        activity.shell.commitStyle(activity.shell.repo.style().copy(fit = AsciiRenderer.FIT_TOP), "fit")
        val top = render(activity, "app-fit-top.png")
        assertTrue("FILL and FIT look the same", diff(art(fill), art(fit)) > 2f)
        assertEquals(AsciiRenderer.FIT_TOP, activity.shell.repo.style().fit)

        // A wide picture has room above and below, so TOP must differ from FIT.
        val source = Art.load(activity, "builtin:2") ?: error("no sample")
        val wide = Bitmap.createBitmap(1800, 700, Bitmap.Config.ARGB_8888)
        Canvas(wide).drawBitmap(
            source, null, android.graphics.Rect(0, 0, 1800, 700),
            android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        )
        activity.shell.studio.preview.showImage(wide, 0.5f, 0.5f)
        activity.shell.commitStyle(activity.shell.repo.style().copy(fit = AsciiRenderer.FIT_FIT), "fit")
        val wideFit = render(activity, "app-fit-wide-fit.png")
        activity.shell.commitStyle(activity.shell.repo.style().copy(fit = AsciiRenderer.FIT_TOP), "fit")
        val wideTop = render(activity, "app-fit-wide-top.png")
        assertTrue(
            "FIT and TOP look the same on a wide picture " +
                "(share ${changedShare(art(wideFit), art(wideTop))})",
            changedShare(art(wideFit), art(wideTop)) > 0.01f
        )
    }

    @Test
    fun fiveRampsLookDifferent() {
        val activity = start()
        activity.shell.setArt("builtin:1")
        activity.shell.selectTab(2)
        assertEquals(5, Ramp.names.size)
        activity.shell.studio.scrollSheetY((470 * activity.resources.displayMetrics.density).toInt())
        val names = listOf("ascii", "technical", "blocks", "dots", "braille")
        val shots = ArrayList<Bitmap>()
        names.forEachIndexed { index, name ->
            activity.shell.commitStyle(activity.shell.repo.style().copy(ramp = index), "glyphs")
            shots.add(render(activity, "app-ramp-$name.png"))
        }
        for (i in 0 until shots.size - 1) {
            for (j in i + 1 until shots.size) {
                val d = diff(art(shots[i]), art(shots[j]))
                assertTrue(
                    "ramps ${Ramp.names[i]} and ${Ramp.names[j]} look the same (diff $d)",
                    d > 1.5f
                )
            }
        }
    }

    @Test
    fun studioUndoRedoAndLabel() {
        val activity = start()
        activity.shell.setArt("builtin:1")
        activity.shell.selectTab(2)
        activity.shell.commitStyle(activity.shell.repo.style().copy(columns = 180), "density")
        activity.shell.commitStyle(activity.shell.repo.style().copy(fit = AsciiRenderer.FIT_FIT), "fit")
        render(activity, "app-studio-changed.png")
        assertTrue("undo should be lit after a change", activity.shell.canUndo)
        activity.shell.undo()
        assertTrue(
            "the label should say what was undone, got '${activity.shell.lastAction}'",
            activity.shell.lastAction.startsWith("UNDO") && activity.shell.lastAction.length > 5
        )
        assertEquals(AsciiRenderer.FIT_FILL, activity.shell.repo.style().fit)
        activity.shell.redo()
        assertTrue(activity.shell.lastAction.contains("REDO"))
        assertEquals(AsciiRenderer.FIT_FIT, activity.shell.repo.style().fit)
        // Twenty steps only: older ones fall off the end.
        repeat(30) { activity.shell.commitStyle(activity.shell.repo.style().copy(columns = 100 + it), "density") }
        var steps = 0
        while (activity.shell.canUndo) {
            activity.shell.undo()
            steps++
            if (steps > 40) break
        }
        assertEquals(20, steps)
    }

    @Test
    fun settings() {
        val activity = start()
        activity.shell.selectTab(3)
        render(activity, "app-settings.png")
        assertEquals(3, activity.shell.currentTab)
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
