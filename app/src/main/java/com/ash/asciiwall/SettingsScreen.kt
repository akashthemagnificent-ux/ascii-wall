package com.ash.asciiwall

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView

/**
 * Settings: four sections, each with only controls that do something today.
 * Anything that needs new engine work waits for the next piece.
 */
class SettingsScreen(context: Context, host: AppShell) : Screen(context, host) {

    private val body = LinearLayout(context).apply { orientation = VERTICAL }
    private var fpsControl: Ui.Segmented? = null
    private var qualityControl: Ui.Segmented? = null

    private val repo get() = host.repo

    init {
        val page = Ui.page(context)
        addView(page, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        page.addView(Ui.screenTitle(context, "Settings"))
        page.addView(Ui.screenSubtitle(context, "Saved to this phone straight away."))
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(body, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        page.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ).apply { topMargin = Ui.dp(context, 10) })
        rebuild()
    }

    override fun refresh() = rebuild()

    private fun rebuild() {
        body.removeAllViews()
        val style = repo.style()

        // ---- Performance
        val perf = section("Performance")
        val fpsRow = Ui.Segmented(
            context, listOf("15", "24", "30", "60"),
            intArrayOf(15, 24, 30, 60).indexOf(style.fps).coerceAtLeast(0)
        ) { index ->
            host.commitStyle(repo.style().copy(fps = intArrayOf(15, 24, 30, 60)[index]), "fps")
            host.home.refreshStatus()
        }
        fpsControl = fpsRow
        perf.row("Frame rate cap", fpsRow)
        val qualityRow = Ui.Segmented(
            context, listOf("Draft", "Balanced", "Fine"),
            intArrayOf(90, 140, 200).indexOf(style.columns).coerceAtLeast(0)
        ) { index ->
            host.commitStyle(repo.style().copy(columns = intArrayOf(90, 140, 200)[index]), "quality")
        }
        qualityControl = qualityRow
        perf.row("Quality", qualityRow)
        perf.note("Draft is lighter on the battery. Fine uses the most cells.")

        // ---- Defaults
        val defaults = section("Defaults")
        defaults.row(
            "Start art",
            value = repo.startArt.let { if (it.isEmpty()) "Last used" else repo.artName(it) }
        ) { startArtSheet() }
        defaults.row(
            "Default preset",
            value = repo.defaultPreset.ifEmpty { "Original" }
        ) { presetSheet() }

        // ---- Backup
        val backup = section("Backup")
        backup.row("Export settings", value = "JSON file") { host.onExportBackup?.invoke() }
        backup.row("Import settings", value = "from a file") { host.onImportBackup?.invoke() }
        backup.note("One file holds the look, the presets and the current art.")

        // ---- About
        val about = section("About")
        about.info("Version", versionName())
        about.row("Sample pack", value = "${Art.builtIn.size} SAMPLES") { restoreSamples() }
        about.row("Reset app", value = "keeps your files") { resetSheet() }

        body.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(1, Ui.dp(context, 8)) })
    }

    private class Section(val card: FrameLayout, val column: LinearLayout)

    private fun section(title: String): Section {
        val holder = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(0, Ui.dp(context, 16), 0, 0)
        }
        holder.addView(Ui.caption(context, title.uppercase()).apply {
            setPadding(0, 0, 0, Ui.dp(context, 8))
        })
        val card = Ui.card(context)
        val column = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(0, Ui.dp(context, 4), 0, Ui.dp(context, 4))
        }
        card.addView(column, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        holder.addView(card)
        body.addView(holder)
        return Section(card, column).also { section ->
            section.column.setTag(title)
        }
    }

    private fun Section.row(label: String, value: String, onClick: () -> Unit) {
        column.addView(rowView(label, value, onClick), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 52)
        ))
    }

    private fun Section.row(label: String, control: View) {
        column.addView(controlLayout(label, control), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
    }

    /** A row that only reports something: no ripple and no chevron. */
    private fun Section.info(label: String, value: String) {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(context, 16), 0, Ui.dp(context, 16), 0)
        }
        row.addView(Ui.text(context, label, 14.5f, Ui.TEXT),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(Ui.text(context, value, 12f, Ui.DIM, mono = true))
        column.addView(row, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 52)
        ))
    }

    private fun Section.note(text: String) {
        column.addView(Ui.text(context, text, 11f, Ui.DIM).apply {
            setPadding(Ui.dp(context, 16), Ui.dp(context, 2), Ui.dp(context, 16), Ui.dp(context, 10))
        })
    }

    private fun rowView(label: String, value: String, onClick: () -> Unit): View {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(context, 16), 0, Ui.dp(context, 12), 0)
            isClickable = true
            background = Ui.pressable(context, 0x00000000, null, 12)
            setOnClickListener { onClick() }
        }
        row.addView(Ui.text(context, label, 14.5f, Ui.TEXT),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(Ui.text(context, value, 12f, Ui.DIM, mono = true))
        row.addView(Ui.text(context, "›", 16f, Ui.FAINT).apply {
            setPadding(Ui.dp(context, 8), 0, 0, 0)
        })
        return row
    }

    private fun controlLayout(label: String, control: View): View {
        val holder = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(Ui.dp(context, 16), Ui.dp(context, 10), Ui.dp(context, 16), Ui.dp(context, 12))
        }
        holder.addView(Ui.text(context, label, 14.5f, Ui.TEXT))
        holder.addView(control, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(context, 8) })
        return holder
    }

    // ---------------------------------------------------------------- sheets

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
        "v1.1"
    }
}
