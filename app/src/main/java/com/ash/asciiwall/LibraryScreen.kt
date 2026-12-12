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
 * Library: the art the user can wear, as a two column grid of real renders,
 * and the presets that change the look. A long press opens rename, duplicate,
 * delete and set as wallpaper.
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
        val entries = repo.artLibrary()
        if (entries.isEmpty()) {
            body.addView(
                emptyState("NOTHING HERE YET", "Add a photo or a GIF.\nSamples work too.", "ADD ART") { addSheet() },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = Ui.dp(context, Theme.S32) }
            )
            return
        }
        val usable = resources.displayMetrics.widthPixels -
            2 * Ui.dp(context, Theme.MARGIN) - Ui.dp(context, Theme.GRID_GAP)
        val tileW = usable / 2
        var row: LinearLayout? = null
        entries.forEachIndexed { index, entry ->
            if (index % 2 == 0) {
                row = LinearLayout(context).apply { orientation = HORIZONTAL }
                body.addView(row, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = Ui.dp(context, Theme.GRID_GAP) })
            }
            row!!.addView(tile(entry, tileW), LinearLayout.LayoutParams(
                tileW, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = if (index % 2 == 0) Ui.dp(context, Theme.GRID_GAP) else 0 })
            if (index == entries.lastIndex && index % 2 == 0) {
                row!!.addView(View(context), LinearLayout.LayoutParams(
                    tileW, 1
                ).apply { rightMargin = 0 })
            }
        }
        body.addView(Ui.muted(context, "Hold an item to rename, duplicate or delete").apply {
            setPadding(0, Ui.dp(context, Theme.S4), 0, Ui.dp(context, Theme.SCROLL_END_PAD))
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
        body.addView(Ui.muted(context, "Saving a preset from the Studio keeps the current look for later.").apply {
            setPadding(0, Ui.dp(context, Theme.S8), 0, Ui.dp(context, Theme.SCROLL_END_PAD))
        })
    }

    private fun presetRow(preset: Preset): View {
        val card = Ui.card(context)
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(
                Ui.dp(context, Theme.S12), Ui.dp(context, Theme.S12),
                Ui.dp(context, Theme.S16), Ui.dp(context, Theme.S12)
            )
            isClickable = true
            setOnClickListener {
                host.applyPreset(preset)
                host.selectTab(0)
            }
            Ui.pressEffect(this)
        }
        val thumb = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        val thumbCard = Ui.card(context, Theme.SCREEN, Theme.R_ART)
        thumbCard.addView(thumb, FrameLayout.LayoutParams(
            Ui.dp(context, 48), Ui.dp(context, 56)
        ))
        row.addView(thumbCard, LinearLayout.LayoutParams(Ui.dp(context, 48), Ui.dp(context, 56)))
        val spec = repo.artSpec.ifEmpty { Art.specFor(0) }
        val bmp = MiniArt.render(
            context, spec, Ui.dp(context, 48), Ui.dp(context, 56),
            AsciiColor.of(preset.style.colour).rgb, 24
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
                    val added = repo.addImport(entry.spec, entry.name, entry.kind)
                    host.setArt(added.spec)
                    clearError()
                    host.selectTab(0)
                })
            }
        }
    }

    private fun cellSheet(entry: LibraryEntry) {
        host.showSheet(entry.name, entry.kind) { body ->
            body.addView(menuRow(context, "Rename") { renameSheet(entry) })
            body.addView(menuRow(context, "Duplicate") {
                host.dismissSheet()
                repo.duplicate(entry)
                rebuild()
            })
            body.addView(menuRow(context, "Delete", "cannot be undone") {
                host.dismissSheet()
                repo.delete(entry)
                rebuild()
                host.home.refresh()
            })
            body.addView(Ui.primaryButton(context, "Set as wallpaper") {
                host.dismissSheet()
                host.setArt(entry.spec)
                host.onSetWallpaper?.invoke()
            }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, Theme.BTN_H)
            ).apply { topMargin = Ui.dp(context, Theme.S16) })
        }
    }

    private fun renameSheet(entry: LibraryEntry) {
        host.showSheet("Rename", entry.name) { body ->
            val field = EditText(context).apply {
                setText(entry.name)
                setSingleLine()
                setTextColor(Theme.TEXT)
                textSize = Theme.BODY
                setBackgroundColor(Theme.RAISED)
                setPadding(
                    Ui.dp(context, Theme.S12), Ui.dp(context, Theme.S12),
                    Ui.dp(context, Theme.S12), Ui.dp(context, Theme.S12)
                )
                contentDescription = "Art name"
            }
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

    private fun emptyState(title: String, bodyText: String, action: String, onAction: () -> Unit): View {
        val holder = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        holder.addView(Ui.text(context, title, Theme.CAPTION, Theme.ACCENT, mono = true, spacing = Theme.TRACK))
        holder.addView(Ui.text(context, bodyText, Theme.BODY_S, Theme.MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(context, Theme.S12), 0, Ui.dp(context, Theme.S20))
        })
        holder.addView(Ui.primaryButton(context, action, onClick = onAction), LinearLayout.LayoutParams(
            Ui.dp(context, 200), Ui.dp(context, Theme.BTN_H)
        ))
        return holder
    }

    override fun onShow(visible: Boolean) {
        if (visible) rebuild()
    }

    /** Used by the tests and by the error banner. */
    val errorText: TextView get() = error

    // ---- small hooks, also used by the emulator walkthrough ------------

    fun isEmptyState(): Boolean = tab == 0 && repo.artLibrary().isEmpty()

    fun showPresets() {
        tab = 1
        tabs.select(1)
        rebuild()
    }

    fun presetCount(): Int = repo.allPresets().size

    fun openCellSheet(index: Int) {
        repo.artLibrary().getOrNull(index)?.let { cellSheet(it) }
    }

    fun openAddSheet() = addSheet()
}
