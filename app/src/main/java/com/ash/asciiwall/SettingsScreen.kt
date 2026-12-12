package com.ash.asciiwall

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * Settings: four sections, each row a real control. The values sit on the
 * right in mono, the way the design draws them, and a tap opens the choices.
 */
class SettingsScreen(context: Context, host: AppShell) : Screen(context, host) {

    private val body = LinearLayout(context).apply { orientation = VERTICAL }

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
        perf.note("Draft is lighter on the battery. Fine uses the most cells.")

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
    }

    private fun qualityName(): String = when {
        repo.style().columns <= 105 -> "Draft"
        repo.style().columns >= 170 -> "Fine"
        else -> "High"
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

    private fun Section.note(text: String) {
        column.addView(Ui.muted(context, text).apply {
            setPadding(
                Ui.dp(context, Theme.S16), Ui.dp(context, Theme.S4),
                Ui.dp(context, Theme.S16), Ui.dp(context, Theme.S12)
            )
        })
    }

    // ---------------------------------------------------------------- sheets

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
