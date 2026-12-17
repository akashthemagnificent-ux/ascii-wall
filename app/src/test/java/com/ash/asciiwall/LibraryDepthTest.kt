package com.ash.asciiwall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog

/**
 * P2 Library depth: many items, reorder mode, the long-press sheet, the delete
 * confirm, the playlist line and the schedule hour. Every test draws the real
 * activity on the JVM and keeps a PNG in screenshots/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi")
class LibraryDepthTest {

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
        activity.shell.animateTabs = false
        return activity
    }

    /** Waits until the background thumbnails are drawn and posted. */
    private fun settleThumbs(activity: MainActivity) {
        val looper = Shadows.shadowOf(Looper.getMainLooper())
        val end = System.currentTimeMillis() + 20000
        while (System.currentTimeMillis() < end) {
            looper.idle()
            if (activity.shell.library.pendingThumbs == 0) {
                Thread.sleep(30)
                looper.idle()
                if (activity.shell.library.pendingThumbs == 0) return
            }
            Thread.sleep(15)
        }
    }

    private fun settle(activity: MainActivity) {
        val looper = Shadows.shadowOf(Looper.getMainLooper())
        repeat(400) {
            looper.idle()
            if (!activity.shell.home.preview.loading && !activity.shell.studio.preview.loading) {
                looper.idle()
                settleThumbs(activity)
                return
            }
            Thread.sleep(15)
        }
        looper.idle()
        settleThumbs(activity)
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
        var sum = 0L
        var lime = 0
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        for (p in px) {
            val r = Color.red(p)
            val g = Color.green(p)
            val b = Color.blue(p)
            sum += (r * 54 + g * 183 + b * 19) / 256
            if (g > 190 && r > 140 && b < 130) lime++
        }
        val mean = sum.toFloat() / px.size
        val limeShare = lime.toFloat() / px.size
        println("LIBRARY $name mean=$mean lime=$limeShare")
        assertTrue("$name is almost blank (mean $mean)", mean > minMean)
        assertTrue("$name has no lime accent pixels", limeShare > 0.0004f)
        return bmp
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

    private fun textsOf(root: View): List<String> {
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (v is TextView && v.visibility == View.VISIBLE) out.add(v.text.toString())
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out
    }

    private fun countText(activity: MainActivity): String =
        textsOf(activity.shell.library).firstOrNull { it.endsWith("ITEMS") } ?: ""

    @Test
    fun fiftyItemsCountAndGridAgree() {
        val activity = start()
        val repo = activity.shell.repo
        // Four samples plus 46 generated patterns: 50 items in the grid.
        repeat(46) { repo.addGenerated() }
        activity.shell.setArt("builtin:1")
        activity.shell.selectTab(1)
        render(activity, "app-library-many.png")
        assertEquals(50, repo.allEntries().size)
        assertEquals(50, activity.shell.library.entryCount())
        assertEquals(50, repo.ordered().size)
        assertEquals("50 ITEMS", countText(activity))
        // The count label and the tiles come from one list, so they agree.
        assertEquals(repo.ordered().map { it.id }.toSet(), repo.allEntries().map { it.id }.toSet())
        assertTrue("thumbnails are still drawing", activity.shell.library.pendingThumbs == 0)
    }

    @Test
    fun reorderModeMovesAnItemAndPersists() {
        val activity = start()
        val repo = activity.shell.repo
        activity.shell.setArt("builtin:1")
        activity.shell.selectTab(1)
        activity.shell.library.setReorder(true)
        render(activity, "app-library-reorder.png")
        assertTrue(activity.shell.library.isReorderMode())
        val before = repo.ordered().map { it.name }
        assertEquals(listOf("AFTER HOURS", "HOODED", "NIGHT SHIFT", "SIGNAL LOOP"), before)
        val moved = findView(activity.shell.library, "Move AFTER HOURS down")
        assertNotNull("no move button for the first row", moved)
        moved!!.performClick()
        activity.shell.library.refresh()
        render(activity, "app-library-reordered.png")
        val after = repo.ordered().map { it.name }
        assertEquals(listOf("HOODED", "AFTER HOURS", "NIGHT SHIFT", "SIGNAL LOOP"), after)
        // The new order is saved in prefs, so a fresh Repo reads the same list.
        val fresh = Repo(activity).ordered().map { it.name }
        assertEquals(after, fresh)
        // Home reads the same order for its strip.
        activity.shell.selectTab(0)
        render(activity, "app-home-reordered.png")
        assertEquals(after.first(), fresh.first())
    }

    @Test
    fun longPressSheetOnGeneratedItemHasAllActions() {
        val activity = start()
        val repo = activity.shell.repo
        val created = repo.addGenerated()
        assertEquals("PATTERN 01", created.name)
        assertEquals(5, repo.ordered().size)
        activity.shell.selectTab(1)
        activity.shell.library.openCellSheet(repo.ordered().indexOfFirst { it.id == created.id })
        render(activity, "app-library-item-sheet.png")
        assertTrue(activity.shell.hasSheet)
        val body = activity.shell.sheetBody()
        val texts = textsOf(body!!)
        listOf("Open in Studio", "Rename", "Duplicate", "Pin to top", "Delete").forEach {
            assertTrue("item sheet has no $it: $texts", texts.contains(it))
        }
    }

    @Test
    fun deleteAsksFirstAndDropsPinnedItemCleanly() {
        val activity = start()
        val repo = activity.shell.repo
        val created = repo.addGenerated()
        repo.pinToTop(created)
        assertTrue(repo.isPinned(created.id))
        assertEquals(created.id, repo.ordered().first().id)
        activity.shell.setArt(created.spec)
        activity.shell.selectTab(1)
        activity.shell.library.openDeleteSheet(repo.ordered().indexOfFirst { it.id == created.id })
        render(activity, "app-library-delete-confirm.png")
        assertTrue(activity.shell.hasSheet)
        val confirm = findView(activity.shell, "Confirm delete")
        assertNotNull("no confirm button on the delete sheet", confirm)
        confirm!!.performClick()
        assertFalse(activity.shell.hasSheet)
        assertEquals(null, repo.entryById(created.id))
        assertFalse("a deleted item stayed pinned", repo.isPinned(created.id))
        assertEquals("", repo.artSpec)
        assertEquals(4, repo.allEntries().size)
        assertEquals(4, activity.shell.library.entryCount())
        render(activity, "app-library-after-delete.png")
    }

    @Test
    fun duplicateAndRenameAUserItem() {
        val activity = start()
        val repo = activity.shell.repo
        val created = repo.addGenerated()
        val copy = repo.duplicate(created)
        assertEquals("PATTERN 01 COPY", copy.name)
        assertEquals("GENERATED COPY", copy.kind)
        assertEquals(6, repo.ordered().size)
        // The copy sits right after its original.
        val names = repo.ordered().map { it.name }
        assertEquals(created.name, names[names.indexOf(created.name) + 1].removeSuffix(" COPY"))
        repo.rename(copy, "RENAMED")
        assertEquals("RENAMED", repo.entryById(copy.id)?.name)
        // A built-in sample cannot be renamed or deleted.
        val sample = repo.builtInEntries[0]
        repo.rename(sample, "NOPE")
        repo.delete(sample)
        assertEquals("AFTER HOURS", repo.entryById(sample.id)?.name)
        assertNotNull(repo.entryById(sample.id))
        activity.shell.selectTab(1)
        render(activity, "app-library-renamed.png")
    }

    @Test
    fun duplicateOfBuiltInShowsCopyBadgeAndCanBeRenamedAndDeleted() {
        val activity = start()
        val repo = activity.shell.repo
        activity.shell.setArt("builtin:1")
        val sample = repo.entryById("builtin-1")!!
        assertEquals("SAMPLE", sample.kind)
        val copy = repo.duplicate(sample)
        // A copy of a built-in is a user item: the badge says COPY, not SAMPLE.
        assertEquals("AFTER HOURS COPY", copy.name)
        assertEquals("COPY", copy.kind)
        assertFalse(repo.isBuiltIn(copy))
        // A copy of the built-in GIF says GIF COPY, a generated copy keeps its kind.
        val gif = repo.duplicate(repo.entryById("builtin-4")!!)
        assertEquals("GIF COPY", gif.kind)
        val pattern = repo.addGenerated()
        assertEquals("GENERATED COPY", repo.duplicate(pattern).kind)
        // The grid tile shows the COPY badge.
        activity.shell.selectTab(1)
        activity.shell.library.refresh()
        val grid = textsOf(activity.shell.library)
        assertTrue("the grid has no COPY badge: $grid", grid.contains("COPY"))
        // The long-press sheet offers Rename and Delete, with no built-in note.
        val index = repo.ordered().indexOfFirst { it.id == copy.id }
        activity.shell.library.openCellSheet(index)
        assertTrue(activity.shell.hasSheet)
        val sheet = textsOf(activity.shell.sheetBody()!!)
        assertTrue("the copy sheet has no Rename: $sheet", sheet.contains("Rename"))
        assertTrue("the copy sheet has no Delete: $sheet", sheet.contains("Delete"))
        assertFalse("the copy sheet calls it a sample: $sheet", sheet.any { it.contains("SAMPLE") })
        val whole = textsOf(activity.shell)
        assertTrue("the copy sheet shows no COPY badge: $whole", whole.contains("COPY"))
        render(activity, "app-library-copy-sheet.png")
        // Rename and delete both work on the copy.
        repo.rename(copy, "MY COPY")
        assertEquals("MY COPY", repo.entryById(copy.id)?.name)
        repo.delete(copy)
        assertEquals(null, repo.entryById(copy.id))
    }

    @Test
    fun everyUserItemHasAUniqueName() {
        val activity = start()
        val repo = activity.shell.repo
        // A sample chosen from Home gets the next free name, not a second AFTER HOURS.
        repo.ensureInLibrary("builtin:1", "AFTER HOURS", "SAMPLE")
        val picked = repo.imported().first { it.spec == "builtin:1" }
        assertEquals("AFTER HOURS 2", picked.name)
        assertEquals("COPY", picked.kind)
        // Choosing the same sample again adds nothing.
        repo.ensureInLibrary("builtin:1", "AFTER HOURS", "SAMPLE")
        assertEquals(1, repo.imported().count { it.spec == "builtin:1" })
        // The name pattern holds for the second and third new user item.
        val third = repo.addImport("uri:one", "AFTER HOURS", "PHOTO")
        val fourth = repo.addImport("uri:two", "AFTER HOURS", "PHOTO")
        assertEquals("AFTER HOURS 3", third.name)
        assertEquals("AFTER HOURS 4", fourth.name)
        // The duplicate pattern: <NAME> COPY, then COPY 2, then COPY 3.
        val sample = repo.entryById("builtin-1")!!
        val copy1 = repo.duplicate(sample)
        val copy2 = repo.duplicate(sample)
        val copy3 = repo.duplicate(sample)
        assertEquals("AFTER HOURS COPY", copy1.name)
        assertEquals("AFTER HOURS COPY 2", copy2.name)
        assertEquals("AFTER HOURS COPY 3", copy3.name)
        // A generated item can never take a name another item already has.
        val pattern1 = repo.addGenerated()
        repo.rename(pattern1, "AFTER HOURS")
        val pattern2 = repo.addGenerated()
        repo.rename(pattern2, "AFTER HOURS")
        assertTrue(repo.entryById(pattern1.id)!!.name != "AFTER HOURS")
        assertTrue(repo.entryById(pattern2.id)!!.name != "AFTER HOURS")
        // No two items in the Library share a name.
        val names = repo.allEntries().map { it.name }
        assertEquals("two library items share a name: $names", names.size, names.toSet().size)
        activity.shell.selectTab(1)
        render(activity, "app-library-unique-names.png")
    }

    @Test
    fun emptyUserStateAndOneItem() {
        val activity = start()
        val repo = activity.shell.repo
        // Fresh install: four samples, no art of the user's own.
        assertTrue(repo.imported().isEmpty())
        activity.shell.selectTab(1)
        render(activity, "app-library-empty-user.png")
        val texts = textsOf(activity.shell.library)
        assertTrue(texts.any { it.contains("No art of your own yet") })
        assertEquals(4, activity.shell.library.entryCount())
        // One user item: still no crash, count follows.
        repo.addGenerated()
        activity.shell.library.refresh()
        render(activity, "app-library-one-item.png")
        assertTrue(textsOf(activity.shell.library).none { it.contains("No art of your own yet") })
        assertEquals("5 ITEMS", countText(activity))
    }

    @Test
    fun playlistRunningShowsLiveLineOnHomeAndSettings() {
        val activity = start()
        val repo = activity.shell.repo
        activity.shell.setArt("builtin:1")
        repo.playlistOn = true
        repo.playlistEvery = 15
        repo.playlistMode = "order"
        repo.playlistLast = ""
        val first = Playlist.next(repo)
        val second = Playlist.next(repo)
        assertNotNull(first)
        assertNotNull(second)
        assertTrue("two steps picked the same item", first!!.id != second!!.id)
        assertEquals(2, repo.playlistStep)
        // The log line CI reads: one line per change, with the step and the item.
        val logs = ShadowLog.getLogs().filter { it.tag == "AsciiWall" }.map { it.msg }
        assertTrue("no playlist log line in $logs", logs.any { it.startsWith("playlist step=2 item=${second.id} name=${second.name}") })

        activity.shell.selectTab(0)
        render(activity, "app-home-playlist.png")
        val homeLine = findView(activity.shell.home, "Playlist live")
        assertNotNull(homeLine)
        assertTrue((homeLine as TextView).visibility == View.VISIBLE)
        assertTrue(homeLine.text.contains("PLAYLIST · STEP 2"))

        activity.shell.selectTab(3)
        render(activity, "app-settings-playlist.png")
        val setLine = findView(activity.shell.settings, "Playlist live")
        assertNotNull(setLine)
        assertTrue((setLine as TextView).visibility == View.VISIBLE)
        assertTrue(setLine.text.contains("PLAYLIST · STEP 2"))
        // Playlist off hides both lines again.
        repo.playlistOn = false
        activity.shell.home.refresh()
        activity.shell.settings.refreshLive()
        assertFalse((homeLine as TextView).visibility == View.VISIBLE)
    }

    @Test
    fun schedulePicksDayAndNightArtAndLogsTheHour() {
        val activity = start()
        val repo = activity.shell.repo
        assertNotNull(repo.schedDayArt)
        assertEquals("builtin:1", repo.schedDayArt)
        assertEquals("builtin:3", repo.schedNightArt)
        assertTrue(Schedule.isDay(repo, 6))
        assertTrue(Schedule.isDay(repo, 12))
        assertFalse(Schedule.isDay(repo, 18))
        assertFalse(Schedule.isDay(repo, 21))
        assertTrue(Schedule.isDay(repo, 2) == false)
        repo.schedOn = true
        // The debug hour override stands in for the clock.
        repo.debugHour = 21
        assertEquals(21, Schedule.hourNow(repo))
        val night = Schedule.apply(repo)
        assertEquals("NIGHT SHIFT", night?.name)
        assertEquals("builtin:3", repo.artSpec)
        repo.debugHour = 9
        val day = Schedule.apply(repo)
        assertEquals("AFTER HOURS", day?.name)
        assertEquals("builtin:1", repo.artSpec)
        val logs = ShadowLog.getLogs().filter { it.tag == "AsciiWall" }.map { it.msg }
        assertTrue("no schedule log line in $logs", logs.contains("schedule hour=21 item=builtin-3"))
        assertTrue("no schedule log line in $logs", logs.contains("schedule hour=9 item=builtin-1"))

        activity.shell.selectTab(3)
        render(activity, "app-settings-schedule.png")
        val line = findView(activity.shell.settings, "Schedule live")
        assertNotNull(line)
        assertTrue((line as TextView).text.contains("SCHEDULE · HOUR 9 · AFTER HOURS"))

        // A deleted art item leaves the schedule on a real item, never a blank.
        val created = repo.addGenerated()
        repo.schedNightArt = created.spec
        repo.delete(created)
        assertTrue(repo.schedNightArt != created.spec)
        repo.schedOn = true
        repo.debugHour = -1
        assertNotNull(Schedule.apply(repo))
    }

    @Test
    fun settingsSheetsShowPlaylistAndScheduleControls() {
        val activity = start()
        activity.shell.selectTab(3)
        val playlistRow = findView(activity.shell.settings, "Playlist")
        assertNotNull("no Playlist row in Settings", playlistRow)
        playlistRow!!.performClick()
        render(activity, "app-settings-playlist-sheet.png")
        assertTrue(activity.shell.hasSheet)
        val sheetTexts = textsOf(activity.shell.sheetBody()!!)
        listOf("15 s", "30 s", "1 min", "5 min", "30 min", "Shuffle", "In order").forEach {
            assertTrue("playlist sheet has no $it: $sheetTexts", sheetTexts.contains(it))
        }
        val on = findView(activity.shell.sheetBody()!!, "Playlist On")
        assertNotNull("no Playlist On control", on)
        on!!.performClick()
        assertTrue(activity.shell.repo.playlistOn)
        val every = findView(activity.shell.sheetBody()!!, "Every 15 s")
        assertNotNull("no 15 s choice", every)
        every!!.performClick()
        assertEquals(15, activity.shell.repo.playlistEvery)
    }
}
