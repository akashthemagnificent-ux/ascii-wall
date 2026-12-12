package com.ash.asciiwall

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Studio: a pinned preview and a sheet of real controls under it. One row of
 * three pills picks the group, so the sheet never becomes a long scroll, and
 * everything the engine can change is one tap or one drag away.
 */
class StudioScreen(context: Context, host: AppShell) : Screen(context, host) {

    val preview = AsciiPreviewView(context)

    /** The rounded preview card, also the target of the preview morph. */
    val previewCard = Ui.card(context, Theme.CARD, Theme.R_CARD)
    private val caption = Ui.text(context, "", Theme.CAPTION, Theme.MUTED, mono = true, spacing = Theme.TRACK)

    private val undoButton = Ui.textButton(
        context, "Undo", Theme.MUTED, desc = "Undo", enabled = false
    ) { host.undo() }
    private val redoButton = Ui.textButton(
        context, "Redo", Theme.MUTED, desc = "Redo", enabled = false
    ) { host.redo() }

    private val switcher = Ui.Segmented(
        context, listOf("Style", "Colour", "Motion"), 0, "Show", separate = true
    ) { showGroup(it) }
    private val columns = ArrayList<LinearLayout>()
    private val resets = ArrayList<() -> Unit>()
    private var currentGroup = 0

    /** "Reset group" sits in a fixed footer, so it is always in reach. */
    private val resetButton = Ui.textButton(
        context, "Reset group", Theme.MUTED, mono = false, size = Theme.BODY_S,
        desc = "Reset group"
    ) { resets.getOrNull(currentGroup)?.invoke() }

    // Style
    private val density: Ui.SliderRow
    private val ink: Ui.SliderRow
    private val dither: Ui.SliderRow
    private val detail: Ui.SliderRow
    private val ramp: Ui.Segmented
    private val intensity: Ui.Segmented
    private val colourStyle: Ui.ColourChips
    private val speed: Ui.Segmented
    private val fps: Ui.Segmented
    private val clock: Ui.Segmented
    // Colour
    private val colourGroupChips: Ui.ColourChips

    private var loadedSpec = ""

    private val repo get() = host.repo

    init {
        // Room for the floating nav, so the sheet footer never hides under it.
        val page = Ui.page(context, 88)
        addView(page, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // ---- header with undo and redo
        val head = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(context, Theme.S4), 0, 0)
        }
        head.addView(Ui.header(context, "Studio"), LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        ))
        head.addView(undoButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(context, Theme.TOUCH)
        ))
        head.addView(redoButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(context, Theme.TOUCH)
        ))
        page.addView(head, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        // ---- pinned preview card
        val art = Ui.artFrame(context, Theme.R_ART, Theme.ART_INSET)
        art.addView(preview, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        previewCard.addView(art, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ).apply {
            val inset = Ui.dp(context, Theme.ART_INSET)
            setMargins(inset, inset, inset, Ui.dp(context, 40))
        })
        val capWrap = FrameLayout(context).apply {
            setPadding(
                Ui.dp(context, Theme.S16), Ui.dp(context, Theme.S12),
                Ui.dp(context, Theme.S16), Ui.dp(context, Theme.S12)
            )
            addView(caption, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.CENTER_HORIZONTAL })
        }
        previewCard.addView(capWrap, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { gravity = Gravity.BOTTOM })

        val previewHeight = (resources.displayMetrics.heightPixels * 0.30f)
            .toInt().coerceAtLeast(Ui.dp(context, 220))
        page.addView(previewCard, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, previewHeight
        ).apply { topMargin = Ui.dp(context, Theme.S12) })

        // ---- the sheet
        val sheet = object : LinearLayout(context) {
            override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                // Clip everything to the rounded top, so no row can peek out.
                super.onMeasure(widthSpec, heightSpec)
            }
        }.apply {
            orientation = VERTICAL
            background = Ui.roundTop(context, Theme.CARD, Theme.R_SHEET)
            clipToOutline = true
            clipChildren = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    val r = Ui.dp(context, Theme.R_SHEET).toFloat()
                    val path = android.graphics.Path().apply {
                        addRoundRect(
                            android.graphics.RectF(0f, 0f, view.width.toFloat(), view.height.toFloat()),
                            floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f),
                            android.graphics.Path.Direction.CW
                        )
                    }
                    outline.setPath(path)
                }
            }
            setPadding(
                Ui.dp(context, Theme.S16), 0, Ui.dp(context, Theme.S16), Ui.dp(context, Theme.S16)
            )
        }
        val handleBar = View(context).apply { setBackgroundColor(Theme.HANDLE) }
        val handle = FrameLayout(context).apply {
            isClickable = true
            addView(handleBar, FrameLayout.LayoutParams(
                Ui.dp(context, 40), Ui.dp(context, 4)
            ).apply { gravity = Gravity.CENTER })
        }
        sheet.addView(handle, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 24)
        ))

        // Drag the handle: the sheet follows a finger and springs back.
        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_MOVE ->
                    sheet.translationY = (event.y - handle.height / 2f).coerceAtLeast(0f)
                android.view.MotionEvent.ACTION_UP,
                android.view.MotionEvent.ACTION_CANCEL ->
                    sheet.animate().translationY(0f).setDuration(Theme.SHEET_MS / 2).start()
            }
            true
        }

        sheet.addView(switcher, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, Theme.SEG_H)
        ).apply { bottomMargin = Ui.dp(context, Theme.S16) })

        // ---- rows
        density = Ui.SliderRow(context, "Density", 90f, 200f, 140f, 5f, { "${it.roundToInt()}" }) {
            host.commitStyle(repo.style().copy(columns = it.roundToInt()), "density")
        }
        ink = Ui.SliderRow(context, "Ink ceiling", 0.45f, 1f, 0.85f, 0.01f, { "${(it * 100).roundToInt()}%" }) {
            host.commitStyle(repo.style().copy(ink = it), "ink")
        }
        dither = Ui.SliderRow(context, "Dither", 0f, 1.2f, 0.45f, 0.05f, { fmt2(it) }) {
            host.commitStyle(repo.style().copy(dither = it), "dither")
        }
        detail = Ui.SliderRow(context, "Detail", 0.4f, 1.3f, 0.9f, 0.05f, { fmt2(it) }) {
            host.commitStyle(repo.style().copy(detail = it), "detail")
        }
        ramp = Ui.Segmented(context, Ramp.names, 1, "Glyph ramp") {
            host.commitStyle(repo.style().copy(ramp = it), "ramp")
        }
        colourStyle = Ui.ColourChips(context, 0) {
            host.commitStyle(repo.style().copy(colour = it), "colour")
        }
        colourGroupChips = Ui.ColourChips(context, 0) {
            host.commitStyle(repo.style().copy(colour = it), "colour")
        }
        intensity = Ui.Segmented(context, Intensity.labels.toList(), 1, "Density of ink") {
            host.commitStyle(repo.style().copy(intensity = it), "intensity")
        }
        speed = Ui.Segmented(context, listOf("0.5×", "1×", "2×"), 1, "GIF speed") {
            host.commitStyle(repo.style().copy(speed = floatArrayOf(0.5f, 1f, 2f)[it]), "speed")
        }
        fps = Ui.Segmented(context, listOf("15", "24", "30", "60"), 2, "Frame rate cap") {
            host.commitStyle(repo.style().copy(fps = intArrayOf(15, 24, 30, 60)[it]), "fps")
        }
        clock = Ui.Segmented(context, listOf("On", "Off"), 0, "Clock line") {
            host.commitStyle(repo.style().copy(clock = it == 0), "clock")
        }

        val styleColumn = column(
            0,
            "Style",
            listOf<View>(
                density, ink,
                fieldBlock("Ink") { colourStyle },
                dither,
                fieldBlock("Glyph ramp") { ramp }
            )
        ) {
            host.commitStyle(
                repo.style().copy(
                    columns = Style().columns, contrast = Style().contrast,
                    brightness = Style().brightness, ink = Style().ink,
                    sharp = Style().sharp, ramp = Style().ramp,
                    dither = Style().dither, colour = Style().colour
                ),
                "style group"
            )
        }
        val colourColumn = column(
            1,
            "Colour",
            listOf<View>(
                fieldBlock("Ink colour") { colourGroupChips },
                fieldBlock("Density of ink") { intensity }
            )
        ) {
            host.commitStyle(
                repo.style().copy(colour = Style().colour, intensity = Style().intensity),
                "colour group"
            )
        }
        val motionColumn = column(
            2,
            "Motion",
            listOf<View>(
                fieldBlock("GIF speed") { speed },
                fieldBlock("Frame rate cap") { fps },
                fieldBlock("Clock line") { clock }
            )
        ) {
            host.commitStyle(
                repo.style().copy(speed = Style().speed, fps = Style().fps, clock = Style().clock),
                "motion group"
            )
        }

        val holder = LinearLayout(context).apply { orientation = VERTICAL }
        listOf(styleColumn, colourColumn, motionColumn).forEachIndexed { i, view ->
            columns.add(view)
            holder.addView(view, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { visibility = if (i == 0) View.VISIBLE else View.GONE })
        }
        sheet.addView(Ui.scroll(context, holder, Theme.S8), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        // A quiet rule, then the reset for the group in view. The footer is
        // opaque, so a row cut at the fold can never peek out below it.
        sheet.addView(Ui.hairline(context), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 1)
        ))
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        footer.addView(resetButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(context, Theme.TOUCH)
        ))
        sheet.addView(footer, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, Theme.TOUCH)
        ))
        page.addView(sheet, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ).apply { topMargin = Ui.dp(context, Theme.S12) })

        // The caption follows the frame number as the preview draws.
        preview.onFrame = { paintCaption() }
        showGroup(0)
        syncControls()
    }

    private fun fmt2(value: Float): String =
        String.format(java.util.Locale.US, "%.2f", value)

    private fun fieldBlock(label: String, control: () -> View): View {
        val holder = LinearLayout(context).apply { orientation = VERTICAL }
        holder.addView(Ui.fieldLabel(context, label))
        holder.addView(control(), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = Ui.dp(context, Theme.S8) })
        holder.addView(Ui.rule(context))
        return holder
    }

    /** One group of rows. The reset for it lives in the sheet footer. */
    private fun column(index: Int, title: String, rows: List<View>, onReset: () -> Unit): LinearLayout {
        while (resets.size <= index) resets.add {}
        resets[index] = onReset
        val column = LinearLayout(context).apply { orientation = VERTICAL }
        rows.forEach { row ->
            column.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, Theme.S8) })
        }
        return column
    }

    private fun showGroup(index: Int) {
        currentGroup = index
        columns.forEachIndexed { i, view ->
            view.visibility = if (i == index) View.VISIBLE else View.GONE
        }
    }

    /** Paints every control from the saved style, without calling back. */
    fun syncControls() {
        val style = repo.style()
        density.set(style.columns.toFloat())
        ink.set(style.ink)
        dither.set(style.dither)
        detail.set(style.detail)
        ramp.select(style.ramp)
        colourStyle.select(style.colour)
        colourGroupChips.select(style.colour)
        intensity.select(style.intensity)
        speed.select(if (style.speed <= 0.75f) 0 else if (style.speed >= 1.5f) 2 else 1)
        fps.select(intArrayOf(15, 24, 30, 60).indexOf(style.fps).coerceAtLeast(0))
        clock.select(if (style.clock) 0 else 1)
        undoButton.setTextColor(if (host.canUndo) Theme.ACCENT else Theme.MUTED)
        undoButton.isEnabled = host.canUndo
        redoButton.setTextColor(if (host.canRedo) Theme.ACCENT else Theme.MUTED)
        redoButton.isEnabled = host.canRedo
        paintCaption()
    }

    private fun paintCaption() {
        val spec = repo.artSpec.ifEmpty { Art.specFor(0) }
        caption.text = "${repo.artName(spec).lowercase()} · frame ${preview.frameLabel()}"
    }

    /** Style only: repaints the controls, does not reload the art. */
    fun applyStyle(style: Style) {
        style.applyTo(preview.renderer)
        preview.restartAnimation()
        syncControls()
    }

    override fun refresh() {
        val style = repo.style()
        style.applyTo(preview.renderer)
        preview.restartAnimation()
        syncControls()
        val spec = repo.artSpec.ifEmpty { Art.specFor(0) }
        if (spec != loadedSpec) {
            loadedSpec = spec
            preview.loadArt(spec, repo.focusX, repo.focusY)
            paintCaption()
        }
    }

    fun overflow() {
        host.showSheet("Studio") { body ->
            body.addView(menuRow(context, "Save as preset") {
                host.dismissSheet()
                savePreset()
            })
            body.addView(menuRow(context, "Reset all", "back to the original look") {
                host.dismissSheet()
                host.resetAll()
            })
        }
    }

    private fun savePreset() {
        val name = "Look ${repo.userPresets().size + 1}"
        repo.saveUserPresets(repo.userPresets() + Preset(name, repo.style()))
        host.library.refresh()
    }

    override fun onShow(visible: Boolean) {
        if (visible) {
            refresh()
            if (!host.still) preview.start()
        } else {
            preview.stop()
        }
    }

    fun showGroupForTest(index: Int) {
        switcher.select(index)
        showGroup(index)
    }

    fun groupColumns(): List<LinearLayout> = columns

    fun debugSliders(): String = listOf(density, ink, dither, detail)
        .joinToString("\n") { it.debugState() }

    val undoView: TextView get() = undoButton
    val redoView: TextView get() = redoButton
}
