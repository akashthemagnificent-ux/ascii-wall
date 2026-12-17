package com.ash.asciiwall

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Settings: four sections, each row a real control. The values sit on the
 * right in mono, the way the design draws them, and a tap opens the choices.
 */
class SettingsScreen(context: Context, host: AppShell) : Screen(context, host) {

    private val body = LinearLayout(context).apply { orientation = VERTICAL }

    private var playlistLive: TextView? = null
    private var scheduleLive: TextView? = null

    private val repo get() = host.repo

    init {
        val page = Ui.page(context)
        addView(page, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        page.addView(Ui.header(context, "Settings"), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(context, Theme.S4) })
        page.addView(Ui.scroll(context, body, Theme.SCROLL_END_PAD), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ).apply { topMargin = Ui.dp(context, Theme.S8) })
        rebuild()
    }

    override fun refresh() = rebuild()

    private fun rebuild() {
        body.removeAllViews()

        // ---- Performance
        val perf = section("Performance")
        perf.row("Frame rate", "${repo.style().fps} fps") { fpsSheet() }
        perf.row("Quality", qualityName()) { qualitySheet() }
        perf.row("Battery saver", batterySaverValue()) { batterySaverSheet() }
        perf.note("Draft is lighter on the battery. Fine uses the most cells.")
        perf.note(
            "At most 10 fps and motion freezes. The system power-save mode does the same, " +
                "even when this row is Off."
        )

        // ---- Accessibility
        val a11y = section("Accessibility")
        a11y.toggle("Reduce motion", repo.reduceMotion) {
            repo.reduceMotion = !repo.reduceMotion
            host.updateReduceMotion()
            rebuild()
            host.home.refresh()
            host.studio.refresh()
        }
        a11y.row("Show intro again", "Open") {
            repo.onboarded = false
            host.showOnboarding()
        }
        a11y.note("Reduce motion freezes the preview on the same pixels and cuts tab and sheet animations to a fade.")

        // ---- Playback
        val play = section("Playback")
        play.row(
            "Playlist",
            if (repo.playlistOn) {
                "${Playlist.label(repo.playlistEvery)} · " +
                    if (repo.playlistMode == "order") "In order" else "Shuffle"
            } else "Off"
        ) { playlistSheet() }
        playlistLive = play.liveLine("Playlist live")
        play.row(
            "Schedule",
            if (repo.schedOn) Schedule.range(repo.schedDayStart, repo.schedDayEnd) else "Off"
        ) { scheduleSheet() }
        scheduleLive = play.liveLine("Schedule live")
        play.note("The playlist and the schedule change which art the wallpaper shows.")

        // ---- Defaults
        val defaults = section("Defaults")
        defaults.row(
            "Start art",
            repo.startArt.let { if (it.isEmpty()) "Last used" else repo.artName(it) }
        ) { startArtSheet() }
        defaults.row(
            "Default preset",
            repo.defaultPreset.ifEmpty { "Original" }
        ) { presetSheet() }

        // ---- Backup
        val backup = section("Backup")
        backup.row("Export settings", "ascii-wall.json") { host.onExportBackup?.invoke() }
        backup.row("Import settings", "File") { host.onImportBackup?.invoke() }
        backup.note("One file holds the look, the presets and the current art.")

        // ---- About
        val about = section("About")
        about.info("Version", versionName())
        about.row("Sample pack", "${Art.builtIn.size} samples") { restoreSamples() }
        about.row("Reset app", "Erase all") { resetSheet() }
        refreshLive()
    }

    /** The small live line under the Playlist and Schedule rows. Text only. */
    fun refreshLive() {
        playlistLive?.let { line ->
            if (repo.playlistOn) {
                val last = repo.entryById(repo.playlistLast)
                line.text = "PLAYLIST · STEP ${repo.playlistStep} · ${last?.name ?: "READY"}"
                line.visibility = View.VISIBLE
            } else {
                line.visibility = View.GONE
            }
        }
        scheduleLive?.let { line ->
            if (repo.schedOn) {
                val hour = Schedule.hourNow(repo)
                val art = Schedule.artFor(repo, hour)
                line.text = "SCHEDULE · HOUR $hour · ${art?.name ?: "NONE"}"
                line.visibility = View.VISIBLE
            } else {
                line.visibility = View.GONE
            }
        }
    }

    private fun qualityName(): String = when {
        repo.style().columns <= 105 -> "Draft"
        repo.style().columns >= 170 -> "Fine"
        else -> "High"
    }

    private fun batterySaverValue(): String = when {
        repo.batterySaver -> "On · 10 fps"
        host.batterySaverEffective() -> "On · system"
        else -> "Off"
    }

    private fun batterySaverSheet() {
        host.showSheet(
            "Battery saver",
            "At most 10 fps and motion freezes. The system power-save mode turns it on too."
        ) { body ->
            body.addView(Ui.caption(context, "Battery saver").apply {
                setPadding(0, Ui.dp(context, Theme.S8), 0, Ui.dp(context, Theme.S8))
            })
            body.addView(
                Ui.Segmented(
                    context, listOf("Off", "On"), if (repo.batterySaver) 1 else 0, "Battery saver"
                ) { index ->
                    repo.batterySaver = index == 1
                    host.updatePowerSaver()
                    rebuild()
                    host.home.refresh()
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, Theme.SEG_H)
                )
            )
        }
    }

    private class Section(val column: LinearLayout)

    private fun section(title: String): Section {
        val holder = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(0, Ui.dp(context, Theme.S20), 0, 0)
        }
        holder.addView(Ui.caption(context, title).apply {
            setPadding(0, 0, 0, Ui.dp(context, Theme.S8))
        })
        val card = Ui.card(context)
        val column = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(0, Ui.dp(context, Theme.S4), 0, Ui.dp(context, Theme.S4))
        }
        card.addView(column, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        holder.addView(card)
        body.addView(holder)
        return Section(column)
    }

    private fun Section.row(label: String, value: String, onClick: () -> Unit) {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(
                Ui.dp(context, Theme.S16), 0, Ui.dp(context, Theme.S16), 0
            )
            isClickable = true
            contentDescription = label
            background = Ui.pressable(context, android.graphics.Color.TRANSPARENT, null, Theme.R_CARD)
            setOnClickListener { onClick() }
        }
        row.addView(Ui.text(context, label, Theme.BODY, Theme.TEXT), LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        ))
        row.addView(Ui.text(context, value, Theme.CAPTION, Theme.MUTED, mono = true))
        // A chevron says the row opens something.
        row.addView(Ui.text(context, "›", Theme.BODY, Theme.MUTED).apply {
            setPadding(Ui.dp(context, Theme.S8), 0, 0, 0)
        })
        column.addView(row, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 52)
        ))
    }

    /** A row that only reports something: no ripple, no chevron and no action. */
    private fun Section.info(label: String, value: String) {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(context, Theme.S16), 0, Ui.dp(context, Theme.S16), 0)
        }
        row.addView(Ui.text(context, label, Theme.BODY, Theme.TEXT), LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        ))
        row.addView(Ui.text(context, value, Theme.CAPTION, Theme.MUTED, mono = true))
        column.addView(row, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 52)
        ))
    }

    /** A switch row: the whole 52 dp row toggles, with the switch on the right. */
    private fun Section.toggle(label: String, on: Boolean, onClick: () -> Unit) {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(context, Theme.S16), 0, Ui.dp(context, Theme.S16), 0)
            isClickable = true
            isSelected = on
            contentDescription = label
            background = Ui.pressable(context, android.graphics.Color.TRANSPARENT, null, Theme.R_CARD)
            setOnClickListener { onClick() }
        }
        row.addView(Ui.text(context, label, Theme.BODY, Theme.TEXT), LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        ))
        val track = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = if (on) Gravity.END else Gravity.START
            background = Ui.round(
                context,
                if (on) Theme.ACCENT else Theme.RAISED,
                if (on) null else Theme.HAIRLINE,
                Theme.R_PILL
            )
            setPadding(Ui.dp(context, 4), Ui.dp(context, 4), Ui.dp(context, 4), Ui.dp(context, 4))
        }
        val knob = View(context).apply {
            background = Ui.round(context, if (on) Theme.ON_ACCENT else Theme.MUTED, null, Theme.R_PILL)
        }
        track.addView(knob, LinearLayout.LayoutParams(
            Ui.dp(context, 18), Ui.dp(context, 18)
        ))
        row.addView(track, LinearLayout.LayoutParams(
            Ui.dp(context, 46), Ui.dp(context, 26)
        ))
        column.addView(row, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 52)
        ))
    }

    /** A small accent line inside a section, hidden until it has something to say. */
    private fun Section.liveLine(desc: String): TextView {
        val line = Ui.text(context, "", Theme.CAPTION, Theme.ACCENT, mono = true, spacing = Theme.TRACK).apply {
            contentDescription = desc
            visibility = View.GONE
            setPadding(
                Ui.dp(context, Theme.S16), 0, Ui.dp(context, Theme.S16), Ui.dp(context, Theme.S12)
            )
        }
        column.addView(line, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        return line
    }

    private fun Section.note(text: String) {
        column.addView(Ui.muted(context, text).apply {
            setPadding(
                Ui.dp(context, Theme.S16), Ui.dp(context, Theme.S4),
                Ui.dp(context, Theme.S16), Ui.dp(context, Theme.S12)
            )
        })
    }

    // ---------------------------------------------------------------- sheets

    /** One tappable choice row with a check on the chosen one. */
    private fun choiceRow(label: String, chosen: Boolean, desc: String, onClick: () -> Unit): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(
                Ui.dp(context, Theme.S4), 0, Ui.dp(context, Theme.S8), 0
            )
            isClickable = true
            contentDescription = desc
            background = Ui.pressable(context, android.graphics.Color.TRANSPARENT, null, Theme.R_CARD)
            setOnClickListener { onClick() }
        }
        row.addView(
            Ui.text(context, label, Theme.BODY, if (chosen) Theme.ACCENT else Theme.TEXT),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        if (chosen) row.addView(Ui.text(context, "✓", Theme.BODY, Theme.ACCENT, medium = true))
        return row
    }

    private fun playlistSheet() {
        host.showSheet("Playlist", "Change the wallpaper art on a timer.") { body ->
            body.addView(Ui.caption(context, "Playlist").apply {
                setPadding(0, Ui.dp(context, Theme.S8), 0, Ui.dp(context, Theme.S8))
            })
            body.addView(
                Ui.Segmented(
                    context, listOf("Off", "On"), if (repo.playlistOn) 1 else 0, "Playlist"
                ) { index ->
                    repo.playlistOn = index == 1
                    if (repo.playlistOn) {
                        repo.playlistLast = ""
                        host.startPlaylistTicker()
                    } else {
                        host.stopPlaylistTicker()
                    }
                    rebuild()
                    host.home.refresh()
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, Theme.SEG_H)
                )
            )
            body.addView(Ui.caption(context, "Every").apply {
                setPadding(0, Ui.dp(context, Theme.S16), 0, Ui.dp(context, Theme.S4))
            })
            Prefs.PLAYLIST_EVERY.forEach { seconds ->
                body.addView(choiceRow(
                    Playlist.label(seconds), repo.playlistEvery == seconds, "Every ${Playlist.label(seconds)}"
                ) {
                    repo.playlistEvery = seconds
                    host.startPlaylistTicker()
                    rebuild()
                    playlistSheet()
                }, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, Theme.TOUCH)
                ))
            }
            body.addView(Ui.caption(context, "Order").apply {
                setPadding(0, Ui.dp(context, Theme.S16), 0, Ui.dp(context, Theme.S8))
            })
            body.addView(
                Ui.Segmented(
                    context, listOf("Shuffle", "In order"),
                    if (repo.playlistMode == "order") 1 else 0, "Mode"
                ) { index ->
                    repo.playlistMode = if (index == 0) "shuffle" else "order"
                    rebuild()
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, Theme.SEG_H)
                )
            )
        }
    }

    private fun scheduleSheet() {
        host.showSheet("Schedule", "One art for the day, one for the night.") { body ->
            body.addView(Ui.caption(context, "Schedule").apply {
                setPadding(0, Ui.dp(context, Theme.S8), 0, Ui.dp(context, Theme.S8))
            })
            body.addView(
                Ui.Segmented(
                    context, listOf("Off", "On"), if (repo.schedOn) 1 else 0, "Schedule"
                ) { index ->
                    repo.schedOn = index == 1
                    if (repo.schedOn) host.applySchedule()
                    rebuild()
                    host.home.refresh()
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, Theme.SEG_H)
                )
            )
            body.addView(menuRow(context, "Day art", repo.artName(repo.schedDayArt)) {
                artPickSheet("Day art", true)
            })
            body.addView(menuRow(context, "Night art", repo.artName(repo.schedNightArt)) {
                artPickSheet("Night art", false)
            })
            body.addView(menuRow(context, "Day starts", hourText(repo.schedDayStart)) {
                repo.schedDayStart = (repo.schedDayStart + 1) % 24
                if (repo.schedOn) host.applySchedule()
                rebuild()
                scheduleSheet()
            })
            body.addView(menuRow(context, "Day ends", hourText(repo.schedDayEnd)) {
                repo.schedDayEnd = (repo.schedDayEnd + 1) % 24
                if (repo.schedOn) host.applySchedule()
                rebuild()
                scheduleSheet()
            })
        }
    }

    private fun artPickSheet(title: String, day: Boolean) {
        host.showSheet(title, "The art the schedule shows in this range.") { body ->
            repo.ordered().forEach { entry ->
                val chosen = if (day) repo.schedDayArt == entry.spec else repo.schedNightArt == entry.spec
                body.addView(choiceRow(entry.name, chosen, "Pick ${entry.name}") {
                    if (day) repo.schedDayArt = entry.spec else repo.schedNightArt = entry.spec
                    host.dismissSheet()
                    if (repo.schedOn) host.applySchedule()
                    rebuild()
                    host.library.refresh()
                }, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, Theme.TOUCH)
                ))
            }
        }
    }

    private fun hourText(hour: Int): String = String.format(java.util.Locale.US, "%02d:00", hour)

    private fun fpsSheet() {
        host.showSheet("Frame rate", "The most frames the wallpaper draws each second.") { body ->
            intArrayOf(15, 24, 30, 60).forEach { value ->
                body.addView(menuRow(context, "$value fps") {
                    host.dismissSheet()
                    host.commitStyle(repo.style().copy(fps = value), "fps")
                    rebuild()
                    host.home.refresh()
                })
            }
        }
    }

    private fun qualitySheet() {
        host.showSheet("Quality", "How many cells the picture is drawn with.") { body ->
            listOf("Draft" to 90, "High" to 140, "Fine" to 190).forEach { (label, columns) ->
                body.addView(menuRow(context, label, "$columns col") {
                    host.dismissSheet()
                    host.commitStyle(repo.style().copy(columns = columns), "quality")
                    rebuild()
                    host.home.refresh()
                })
            }
        }
    }

    private fun startArtSheet() {
        host.showSheet("Start art", "What Home shows when you open the app.") { body ->
            body.addView(menuRow(context, "Last used") {
                repo.startArt = ""
                host.dismissSheet()
                rebuild()
            })
            val entries = repo.builtInEntries + repo.artLibrary()
            entries.forEach { entry ->
                body.addView(menuRow(context, entry.name, entry.kind) {
                    repo.startArt = entry.spec
                    host.dismissSheet()
                    rebuild()
                })
            }
        }
    }

    private fun presetSheet() {
        host.showSheet("Default preset", "Applied when you open the app.") { body ->
            repo.allPresets().forEach { preset ->
                body.addView(menuRow(context, preset.name) {
                    repo.defaultPreset = preset.name
                    host.dismissSheet()
                    host.applyPreset(preset)
                    rebuild()
                })
            }
        }
    }

    private fun resetSheet() {
        host.showSheet("Reset app", "Settings and presets go back to the start. Your files stay.") { body ->
            body.addView(menuRow(context, "Reset settings") {
                host.dismissSheet()
                repo.resetAllSettings()
                MiniArt.clear()
                host.resetAll()
                rebuild()
                host.library.refresh()
                host.selectTab(0)
            })
            body.addView(menuRow(context, "Cancel") { host.dismissSheet() })
        }
    }

    private fun restoreSamples() {
        repo.builtInEntries.forEach { entry ->
            if (repo.artLibrary().none { it.spec == entry.spec }) {
                repo.addImport(entry.spec, entry.name, entry.kind)
            }
        }
        host.library.refresh()
        host.showSheet("Sample pack", "The four samples are in your Library now.") { body ->
            body.addView(menuRow(context, "Go to Library") {
                host.dismissSheet()
                host.selectTab(1)
            })
        }
    }

    private fun versionName(): String = try {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        "v${info.versionName}"
    } catch (_: Throwable) {
        "v2.0.0"
    }
}
