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
 * Library: every picture the user can wear, as a grid of real renders, plus the
 * presets that change the look. Long-press a cell for rename, duplicate, delete
 * and set as wallpaper.
 */
class LibraryScreen(context: Context, host: AppShell) : Screen(context, host) {

    private val tabs = Ui.Segmented(context, listOf("Art", "Presets"), 0) { index ->
        tab = index
        rebuild()
    }
    private val bodyScroll: ScrollView
    private val body = LinearLayout(context).apply { orientation = VERTICAL }
    private val error = Ui.text(context, "", 12f, Ui.LIME, mono = true, spacing = 0.04f).apply {
        visibility = View.GONE
        setPadding(0, Ui.dp(context, 10), 0, Ui.dp(context, 2))
    }
    private var tab = 0

    private val repo get() = host.repo

    init {
        val page = Ui.page(context)
        addView(page, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val head = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(
            Ui.screenTitle(context, "Library"),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        head.addView(Ui.smallButton(context, "+  ADD") { addSheet() })
        page.addView(head)

        page.addView(tabs, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(context, 16) })
        page.addView(error)

        bodyScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            addView(body, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        page.addView(bodyScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ).apply { topMargin = Ui.dp(context, 14) })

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
            body.addView(emptyState(
                "NOTHING HERE YET",
                "Add a photo or a GIF.\nSamples work too.",
                "ADD ART"
            ) { addSheet() }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 40) })
            return
        }
        val cellW = (resources.displayMetrics.widthPixels - Ui.dp(context, 40)
            - Ui.dp(context, 24)) / 3
        val gap = Ui.dp(context, 12)
        var row: LinearLayout? = null
        entries.forEachIndexed { index, entry ->
            if (index % 3 == 0) {
                row = LinearLayout(context).apply { orientation = HORIZONTAL }
                body.addView(row, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = gap })
            }
            val cell = artCell(entry, cellW)
            row!!.addView(cell, LinearLayout.LayoutParams(cellW, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                rightMargin = if (index % 3 == 2) 0 else gap
            })
        }
        // The add cell goes right after the last picture.
        val left = entries.size % 3
        if (left != 0) {
            row!!.addView(addCell(cellW), LinearLayout.LayoutParams(
                cellW, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        } else {
            val extra = LinearLayout(context).apply { orientation = HORIZONTAL }
            body.addView(extra)
            extra.addView(addCell(cellW), LinearLayout.LayoutParams(
                cellW, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
    }

    private fun artCell(entry: LibraryEntry, width: Int): View {
        val holder = LinearLayout(context).apply { orientation = VERTICAL }
        val frame = Ui.card(context, Ui.SURFACE, 16)
        val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        frame.addView(image, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, (width * 1.28f).toInt()
        ))
        holder.addView(frame, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        val name = Ui.text(context, entry.name, 10.5f, Ui.TEXT, mono = true).apply {
            setPadding(0, Ui.dp(context, 7), 0, 0)
            maxLines = 1
        }
        holder.addView(name)
        holder.addView(Ui.text(context, entry.kind, 9f, Ui.FAINT, mono = true).apply {
            setPadding(0, Ui.dp(context, 2), 0, 0)
        })
        paint(image, entry.spec, width, (width * 1.28f).toInt())
        frame.isClickable = true
        frame.setOnClickListener {
            host.setArt(entry.spec)
            host.selectTab(0)
        }
        frame.setOnLongClickListener {
            cellSheet(entry)
            true
        }
        holder.setOnLongClickListener {
            cellSheet(entry)
            true
        }
        return holder
    }

    private fun addCell(width: Int): View {
        val frame = FrameLayout(context).apply {
            background = Ui.round(context, Ui.SURFACE, Ui.LINE, 16)
            isClickable = true
            setOnClickListener { addSheet() }
            contentDescription = "Add art"
        }
        frame.addView(Ui.text(context, "+", 26f, Ui.LIME, mono = true).apply {
            gravity = Gravity.CENTER
        }, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, (width * 1.28f).toInt()
        ))
        return frame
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
            ).apply { bottomMargin = Ui.dp(context, 10) })
        }
        body.addView(Ui.text(
            context,
            "Saving a preset from the Studio keeps the current look for later.",
            11.5f, Ui.DIM
        ).apply { setPadding(0, Ui.dp(context, 8), 0, 0) })
    }

    private fun presetRow(preset: Preset): View {
        val card = Ui.card(context)
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(context, 10), Ui.dp(context, 10), Ui.dp(context, 14), Ui.dp(context, 10))
            isClickable = true
        }
        val thumb = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        val thumbCard = Ui.card(context, Ui.BG, 10)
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
            setPadding(Ui.dp(context, 14), 0, 0, 0)
        }
        texts.addView(Ui.text(context, preset.name, 14.5f, Ui.TEXT, medium = true))
        texts.addView(Ui.text(
            context,
            "${preset.style.columns} COL · ${AsciiColor.of(preset.style.colour).label}" +
                (if (preset.builtIn) " · BUILT IN" else ""),
            9.5f, Ui.FAINT, mono = true
        ).apply { setPadding(0, Ui.dp(context, 3), 0, 0) })
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(Ui.text(context, "APPLY", 10.5f, Ui.LIME, mono = true))
        row.setOnClickListener {
            host.applyPreset(preset)
            host.selectTab(0)
        }
        card.addView(row, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        return card
    }

    // ---------------------------------------------------------------- sheets

    private fun addSheet() {
        host.showSheet("Add art", "Photos and GIFs use the same crop as the wallpaper.") { body ->
            body.addView(menuRow(context, "Photo", "from the phone") {
                host.dismissSheet()
                host.onPickArt?.invoke("image/*")
            })
            body.addView(menuRow(context, "GIF", "up to 120 frames") {
                host.dismissSheet()
                host.onPickArt?.invoke("image/gif")
            })
            body.addView(menuRow(context, "Samples", "4 built in") {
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
            body.addView(menuRow(context, "Set as wallpaper") {
                host.dismissSheet()
                host.setArt(entry.spec)
                host.onSetWallpaper?.invoke()
            })
        }
    }

    private fun renameSheet(entry: LibraryEntry) {
        host.showSheet("Rename", entry.name) { body ->
            val field = EditText(context).apply {
                setText(entry.name)
                setSingleLine()
                setTextColor(Ui.TEXT)
                textSize = 15f
                setBackgroundColor(Ui.SURFACE)
                setPadding(Ui.dp(context, 12), Ui.dp(context, 10), Ui.dp(context, 12), Ui.dp(context, 10))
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
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 48)
            ).apply { topMargin = Ui.dp(context, 14) })
        }
    }

    private fun emptyState(title: String, bodyText: String, action: String, onAction: () -> Unit): View {
        val holder = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        holder.addView(Ui.text(context, title, 12f, Ui.LIME, mono = true, spacing = 0.18f))
        holder.addView(Ui.text(context, bodyText, 13.5f, Ui.DIM).apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(context, 10), 0, Ui.dp(context, 20))
        })
        holder.addView(Ui.primaryButton(context, action, onAction), LinearLayout.LayoutParams(
            Ui.dp(context, 200), Ui.dp(context, 50)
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
