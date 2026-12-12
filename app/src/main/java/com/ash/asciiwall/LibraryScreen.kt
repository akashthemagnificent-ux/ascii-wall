package com.ash.asciiwall

import android.content.Context
import android.graphics.Bitmap
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Library: the art the user can wear, as a two column grid of real renders.
 * The grid holds the four built-in samples (tagged SAMPLE) and every imported
 * item, so it always matches the count Home shows. A long press opens rename,
 * duplicate, delete and set as wallpaper; a built-in sample gets only the last
 * two, because it cannot be renamed or deleted.
 */
class LibraryScreen(context: Context, host: AppShell) : Screen(context, host) {

    private val tabs = Ui.Segmented(context, listOf("Art", "Presets"), 0, "Show") { index ->
        tab = index
        rebuild()
    }
    private val bodyScroll: ScrollView
    private val body = LinearLayout(context).apply { orientation = VERTICAL }
    private val error = Ui.text(context, "", Theme.CAPTION, Theme.ACCENT, mono = true, spacing = Theme.TRACK).apply {
        visibility = View.GONE
        setPadding(0, Ui.dp(context, Theme.S12), 0, 0)
    }
    private var tab = 0

    private val repo get() = host.repo

    init {
        val page = Ui.page(context)
        addView(page, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val head = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(context, Theme.S4), 0, 0)
        }
        head.addView(Ui.header(context, "Library"), LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        ))
        head.addView(Ui.fab(context, "Add art") { addSheet() })
        page.addView(head, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        page.addView(tabs, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, Theme.SEG_H)
        ).apply { topMargin = Ui.dp(context, Theme.S16) })
        page.addView(error)

        bodyScroll = ScrollView(context).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = true
            setPadding(0, Ui.dp(context, Theme.S16), 0, 0)
            addView(body, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        page.addView(bodyScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        rebuild()
    }

    fun showError(message: String) {
        error.text = "!  $message"
        error.visibility = View.VISIBLE
    }

    fun clearError() {
        error.visibility = View.GONE
    }

    override fun refresh() = rebuild()

    private fun rebuild() {
        body.removeAllViews()
        if (tab == 0) buildArt() else buildPresets()
    }

    // ------------------------------------------------------------------- art

    private fun buildArt() {
        val entries = repo.allEntries()
        val usable = resources.displayMetrics.widthPixels -
            2 * Ui.dp(context, Theme.MARGIN) - Ui.dp(context, Theme.GRID_GAP)
        val tileW = usable / 2
        var row: LinearLayout? = null
        entries.forEachIndexed { index, entry ->
            if (index % 2 == 0) {
                row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                body.addView(row, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = Ui.dp(context, Theme.GRID_GAP) })
            }
            row!!.addView(tile(entry, tileW), LinearLayout.LayoutParams(
                tileW, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = if (index % 2 == 0) Ui.dp(context, Theme.GRID_GAP) else 0 })
            if (index == entries.lastIndex && index % 2 == 0) {
                row!!.addView(View(context), LinearLayout.LayoutParams(tileW, 1))
            }
        }
        body.addView(Ui.muted(context, "Hold an item to rename, duplicate or delete").apply {
            setPadding(0, Ui.dp(context, Theme.S4), 0, Ui.dp(context, 8))
        })
    }

    private fun tile(entry: LibraryEntry, width: Int): View {
        val on = entry.spec == repo.artSpec
        val pad = Ui.dp(context, Theme.S12)
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.round(
                context, Theme.CARD,
                if (on) Theme.ACCENT else Theme.HAIRLINE,
                Theme.R_CARD,
                strokeWidth = if (on) 2 else 1
            )
            isClickable = true
            setPadding(pad, pad, pad, pad)
            contentDescription = entry.name
            setOnClickListener {
                host.setArt(entry.spec)
                host.selectTab(0)
            }
            setOnLongClickListener {
                cellSheet(entry)
                true
            }
            Ui.pressEffect(this)
        }
        val artSize = width - 2 * pad
        val art = FrameLayout(context).apply {
            background = Ui.round(context, Theme.SCREEN, null, Theme.R_ART)
            clipToOutline = true
            outlineProvider = Ui.RoundOutline(Ui.dp(context, Theme.R_ART).toFloat())
        }
        val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        art.addView(image, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        card.addView(art, LinearLayout.LayoutParams(artSize, artSize))

        val name = Ui.text(context, entry.name, Theme.BODY_S, Theme.TEXT, mono = true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, Ui.dp(context, Theme.S12), 0, 0)
        }
        card.addView(name)
        card.addView(Ui.caption(context, entry.kind), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(context, Theme.S4) })
        card.layoutParams = LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        paint(image, entry.spec, artSize, artSize)
        return card
    }

    private fun paint(image: ImageView, spec: String, w: Int, h: Int) {
        val style = repo.style()
        val bmp: Bitmap? = MiniArt.render(context, spec, w, h, AsciiColor.of(style.colour).rgb, 40)
        if (bmp != null) image.setImageBitmap(bmp) else image.setImageBitmap(Art.load(context, spec))
    }

    // --------------------------------------------------------------- presets

    private fun buildPresets() {
        repo.allPresets().forEach { preset ->
            body.addView(presetRow(preset), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = Ui.dp(context, Theme.S12) })
        }
        // The hint only makes sense while the user has no preset of their own.
        if (repo.userPresets().isEmpty()) {
            body.addView(Ui.muted(context, "Save a look in the Studio to keep it here.").apply {
                setPadding(0, Ui.dp(context, Theme.S8), 0, Ui.dp(context, Theme.SCROLL_END_PAD))
            })
        } else {
            body.addView(View(context).apply {
                layoutParams = LinearLayout.LayoutParams(1, Ui.dp(context, Theme.SCROLL_END_PAD))
            })
        }
    }

    private fun presetRow(preset: Preset): View {
        val card = Ui.card(context)
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(
                Ui.dp(context, Theme.S12), Ui.dp(context, Theme.S12),
                Ui.dp(context, Theme.S16), Ui.dp(context, Theme.S12)
            )
            isClickable = true
            contentDescription = preset.name
            setOnClickListener {
                host.applyPreset(preset)
                host.selectTab(0)
            }
            setOnLongClickListener {
                if (!preset.builtIn) presetSheet(preset)
                !preset.builtIn
            }
            Ui.pressEffect(this)
        }
        // A live mini render of the look, so two presets never look the same.
        val thumb = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        val thumbCard = Ui.card(context, Theme.SCREEN, Theme.R_ART)
        thumbCard.addView(thumb, FrameLayout.LayoutParams(
            Ui.dp(context, 48), Ui.dp(context, 56)
        ))
        row.addView(thumbCard, LinearLayout.LayoutParams(Ui.dp(context, 48), Ui.dp(context, 56)))
        val spec = repo.artSpec.ifEmpty { Art.specFor(0) }
        val bmp = MiniArt.renderStyled(
            context, spec, Ui.dp(context, 48), Ui.dp(context, 56), preset.style, 24
        )
        if (bmp != null) thumb.setImageBitmap(bmp) else thumb.setImageBitmap(Art.load(context, spec))

        val texts = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(Ui.dp(context, Theme.S16), 0, 0, 0)
        }
        texts.addView(Ui.text(context, preset.name, Theme.BODY, Theme.TEXT, medium = true))
        texts.addView(Ui.caption(context, presetSummary(preset)).apply {
            setPadding(0, Ui.dp(context, Theme.S4), 0, 0)
        })
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(Ui.text(context, "APPLY", Theme.CAPTION, Theme.ACCENT, mono = true, spacing = Theme.TRACK))
        card.addView(row, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        return card
    }

    private fun presetSummary(preset: Preset): String {
        val parts = ArrayList<String>()
        parts.add("${preset.style.columns} COL")
        parts.add(AsciiColor.of(preset.style.colour).label)
        parts.add(Ramp.names[preset.style.ramp.coerceIn(0, Ramp.names.lastIndex)])
        if (preset.builtIn) parts.add("BUILT IN")
        return parts.joinToString(" · ")
    }

    // ---------------------------------------------------------------- sheets

    private fun addSheet() {
        host.showSheet("Add art", "Photos and GIFs use the same crop as the wallpaper.") { body ->
            body.addView(menuRow(context, "Photo", "from the phone") {
                host.dismissSheet()
                host.onPickArt?.invoke("image/*")
            })
            body.addView(menuRow(context, "GIF", "up to ${Limits.MAX_FRAMES} frames") {
                host.dismissSheet()
                host.onPickArt?.invoke("image/gif")
            })
            body.addView(menuRow(context, "Samples", "${Art.builtIn.size} built in") {
                sampleSheet()
            })
        }
    }

    private fun sampleSheet() {
        host.showSheet("Samples", "These ship inside the app.") { body ->
            repo.builtInEntries.forEach { entry ->
                body.addView(menuRow(context, entry.name, entry.kind) {
                    host.dismissSheet()
                    host.setArt(entry.spec)
                    clearError()
                    host.selectTab(0)
                })
            }
        }
    }

    /** A built-in sample has no rename and no delete, because it ships in the app. */
    private fun cellSheet(entry: LibraryEntry) {
        val builtIn = repo.isBuiltIn(entry)
        host.showSheet(entry.name, if (builtIn) "SAMPLE · built in" else entry.kind) { body ->
            if (!builtIn) {
                body.addView(menuRow(context, "Rename") { renameSheet(entry) })
            }
            body.addView(menuRow(context, "Duplicate") {
                host.dismissSheet()
                if (builtIn) {
                    repo.addImport(entry.spec, "${entry.name} COPY", "SAMPLE")
                } else {
                    repo.duplicate(entry)
                }
                rebuild()
            })
            if (!builtIn) {
                body.addView(menuRow(context, "Delete", "cannot be undone") {
                    host.dismissSheet()
                    repo.delete(entry)
                    rebuild()
                    host.home.refresh()
                })
            }
            body.addView(Ui.primaryButton(context, "Set as wallpaper") {
                host.dismissSheet()
                host.setArt(entry.spec)
                host.onSetWallpaper?.invoke()
            }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, Theme.BTN_H)
            ).apply { topMargin = Ui.dp(context, Theme.S16) })
        }
    }

    private fun presetSheet(preset: Preset) {
        host.showSheet(preset.name, "Saved look") { body ->
            body.addView(menuRow(context, "Rename") { renamePresetSheet(preset) })
            body.addView(menuRow(context, "Delete", "cannot be undone") {
                host.dismissSheet()
                repo.deletePreset(preset.name)
                rebuild()
            })
            body.addView(menuRow(context, "Apply") {
                host.dismissSheet()
                host.applyPreset(preset)
                host.selectTab(0)
            })
        }
    }

    private fun renameSheet(entry: LibraryEntry) {
        host.showSheet("Rename", entry.name) { body ->
            val field = nameField(entry.name, "Art name")
            body.addView(field, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            body.addView(Ui.primaryButton(context, "Save name") {
                val name = field.text.toString().trim()
                if (name.isNotEmpty()) repo.rename(entry, name)
                host.dismissSheet()
                rebuild()
                host.home.refresh()
            }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, Theme.BTN_H)
            ).apply { topMargin = Ui.dp(context, Theme.S16) })
        }
    }

    private fun renamePresetSheet(preset: Preset) {
        host.showSheet("Rename preset", preset.name) { body ->
            val field = nameField(preset.name, "Preset name")
            body.addView(field, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            body.addView(Ui.primaryButton(context, "Save name") {
                val name = field.text.toString().trim()
                if (name.isNotEmpty()) repo.renamePreset(preset.name, name)
                host.dismissSheet()
                rebuild()
            }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, Theme.BTN_H)
            ).apply { topMargin = Ui.dp(context, Theme.S16) })
        }
    }

    private fun nameField(value: String, desc: String): EditText = EditText(context).apply {
        setText(value)
        setSingleLine()
        setTextColor(Theme.TEXT)
        textSize = Theme.BODY
        setBackgroundColor(Theme.RAISED)
        setPadding(
            Ui.dp(context, Theme.S12), Ui.dp(context, Theme.S12),
            Ui.dp(context, Theme.S12), Ui.dp(context, Theme.S12)
        )
        contentDescription = desc
    }

    override fun onShow(visible: Boolean) {
        if (visible) rebuild()
    }

    /** Used by the tests and by the error banner. */
    val errorText: TextView get() = error

    // ---- small hooks, also used by the emulator walkthrough ------------

    /** The grid always holds the samples, so it is never empty. */
    fun isEmptyState(): Boolean = repo.allEntries().isEmpty()

    fun showArt() {
        tab = 0
        tabs.select(0)
        rebuild()
    }

    fun showPresets() {
        tab = 1
        tabs.select(1)
        rebuild()
    }

    fun presetCount(): Int = repo.allPresets().size

    fun entryCount(): Int = repo.allEntries().size

    fun openCellSheet(index: Int) {
        repo.allEntries().getOrNull(index)?.let { cellSheet(it) }
    }

    fun openPresetSheet(index: Int) {
        repo.allPresets().getOrNull(index)?.let { if (!it.builtIn) presetSheet(it) }
    }

    fun openAddSheet() = addSheet()
}
