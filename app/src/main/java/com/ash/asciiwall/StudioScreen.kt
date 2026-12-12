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
 * Studio: the preview is pinned at the top and keeps drawing while the sheet
 * below is dragged. The sheet holds four groups of real renderer controls, each
 * row with its value and a reset arrow, plus undo and redo in the top bar.
 */
class StudioScreen(context: Context, host: AppShell) : Screen(context, host) {

    val preview = AsciiPreviewView(context)

    private val undoButton = Ui.text(context, "↶", 18f, Ui.FAINT, mono = true).apply {
        gravity = Gravity.CENTER
        contentDescription = "Undo"
        isClickable = true
        setOnClickListener { host.undo() }
    }
    private val redoButton = Ui.text(context, "↷", 18f, Ui.FAINT, mono = true).apply {
        gravity = Gravity.CENTER
        contentDescription = "Redo"
        isClickable = true
        setOnClickListener { host.redo() }
    }

    private val density: Ui.SliderRow
    private val ink: Ui.SliderRow
    private val sharp: Ui.SliderRow
    private val contrast: Ui.SliderRow
    private val brightness: Ui.SliderRow
    private val dither: Ui.SliderRow
    private val detail: Ui.SliderRow
    private val ramp: Ui.Segmented
    private val intensity: Ui.Segmented
    private val colours: Ui.ColourChips
    private val speed: Ui.Segmented
    private val fps: Ui.Segmented
    private val clock: Ui.Segmented

    private val groups = ArrayList<Ui.Group>()
    private val sheetBody = LinearLayout(context).apply { orientation = VERTICAL }
    private var loadedSpec = ""

    private val repo get() = host.repo

    init {
        val page = Ui.page(context)
        addView(page, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // ---- top bar
        val head = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(
            Ui.screenTitle(context, "Studio"),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        head.addView(undoButton, LinearLayout.LayoutParams(Ui.dp(context, 38), Ui.dp(context, 38)))
        head.addView(redoButton, LinearLayout.LayoutParams(Ui.dp(context, 38), Ui.dp(context, 38)))
        head.addView(Ui.text(context, "⋯", 20f, Ui.TEXT, mono = true).apply {
            gravity = Gravity.CENTER
            contentDescription = "More"
            isClickable = true
            setOnClickListener { overflow() }
        }, LinearLayout.LayoutParams(Ui.dp(context, 34), Ui.dp(context, 38)))
        page.addView(head)

        // ---- pinned preview
        val card = Ui.card(context)
        card.setPadding(Ui.dp(context, 1), Ui.dp(context, 1), Ui.dp(context, 1), Ui.dp(context, 1))
        card.addView(preview, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        val previewHeight = (resources.displayMetrics.heightPixels * 0.30f)
            .toInt().coerceAtLeast(Ui.dp(context, 210))
        page.addView(card, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, previewHeight
        ).apply { topMargin = Ui.dp(context, 12) })

        // ---- the sheet
        val sheet = LinearLayout(context).apply {
            orientation = VERTICAL
            background = Ui.round(context, Ui.SURFACE, Ui.LINE, 20)
            setPadding(Ui.dp(context, 16), Ui.dp(context, 8), Ui.dp(context, 16), 0)
        }
        sheet.addView(View(context).apply { setBackgroundColor(Ui.FAINT) },
            LinearLayout.LayoutParams(Ui.dp(context, 36), Ui.dp(context, 4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = Ui.dp(context, 6)
            })

        // ---- Style
        density = Ui.SliderRow(context, "Density", 90f, 200f, 140f, 5f, { "${it.roundToInt()} COL" }) {
            host.commitStyle(repo.style().copy(columns = it.roundToInt()), "density")
        }
        ink = Ui.SliderRow(context, "Ink ceiling", 0.45f, 1f, 0.85f, 0.01f, { "${(it * 100).roundToInt()}%" }) {
            host.commitStyle(repo.style().copy(ink = it), "ink")
        }
        sharp = Ui.SliderRow(context, "Sharpness", 0.3f, 2f, 1f, 0.05f, { fmt2(it) }) {
            host.commitStyle(repo.style().copy(sharp = it), "sharpness")
        }
        contrast = Ui.SliderRow(context, "Contrast", 0.6f, 1.8f, 1f, 0.02f, { "${(it * 100).roundToInt()}%" }) {
            host.commitStyle(repo.style().copy(contrast = it), "contrast")
        }
        brightness = Ui.SliderRow(context, "Brightness", 0.7f, 1.4f, 1f, 0.01f, { "${(it * 100).roundToInt()}%" }) {
            host.commitStyle(repo.style().copy(brightness = it), "brightness")
        }
        ramp = Ui.Segmented(context, Ramp.names, 1) {
            host.commitStyle(repo.style().copy(ramp = it), "ramp")
        }

        // ---- Colour
        colours = Ui.ColourChips(context, 0) {
            host.commitStyle(repo.style().copy(colour = it), "colour")
        }
        intensity = Ui.Segmented(context, Intensity.labels.toList(), 1) {
            host.commitStyle(repo.style().copy(intensity = it), "intensity")
        }

        // ---- Motion
        speed = Ui.Segmented(context, listOf("0.5×", "1×", "2×"), 1) {
            host.commitStyle(repo.style().copy(speed = floatArrayOf(0.5f, 1f, 2f)[it]), "speed")
        }
        fps = Ui.Segmented(context, listOf("15", "24", "30", "60"), 2) {
            host.commitStyle(repo.style().copy(fps = intArrayOf(15, 24, 30, 60)[it]), "fps")
        }
        clock = Ui.Segmented(context, listOf("ON", "OFF"), 0) {
            host.commitStyle(repo.style().copy(clock = it == 0), "clock")
        }

        // ---- Texture
        dither = Ui.SliderRow(context, "Dither", 0f, 1.2f, 0.45f, 0.05f, { fmt2(it) }) {
            host.commitStyle(repo.style().copy(dither = it), "dither")
        }
        detail = Ui.SliderRow(context, "Detail", 0.4f, 1.3f, 0.9f, 0.05f, { fmt2(it) }) {
            host.commitStyle(repo.style().copy(detail = it), "detail")
        }

        val styleGroup = group("Style") {
            host.commitStyle(
                repo.style().copy(
                    columns = Style().columns, contrast = Style().contrast,
                    brightness = Style().brightness, ink = Style().ink,
                    sharp = Style().sharp, ramp = Style().ramp
                ),
                "style group"
            )
        }
        styleGroup.row(density); styleGroup.divider()
        styleGroup.row(ink); styleGroup.divider()
        styleGroup.row(sharp); styleGroup.divider()
        styleGroup.row(contrast); styleGroup.divider()
        styleGroup.row(brightness); styleGroup.divider()
        styleGroup.row(segRow("Glyph ramp", ramp, 1) { it.copy(ramp = Style().ramp) })

        val colourGroup = group("Colour") {
            host.commitStyle(
                repo.style().copy(colour = Style().colour, intensity = Style().intensity),
                "colour group"
            )
        }
        colourGroup.row(segRow("Ink colour", colours, 0) { it.copy(colour = Style().colour) })
        colourGroup.divider()
        colourGroup.row(segRow("Density of ink", intensity, 1) { it.copy(intensity = Style().intensity) })

        val motionGroup = group("Motion") {
            host.commitStyle(
                repo.style().copy(speed = Style().speed, fps = Style().fps, clock = Style().clock),
                "motion group"
            )
        }
        motionGroup.row(segRow("GIF speed", speed, 1) { it.copy(speed = Style().speed) })
        motionGroup.divider()
        motionGroup.row(segRow("Frame rate cap", fps, 2) { it.copy(fps = Style().fps) })
        motionGroup.divider()
        motionGroup.row(segRow("Clock line", clock, 0) { it.copy(clock = Style().clock) })

        val textureGroup = group("Texture") {
            host.commitStyle(
                repo.style().copy(dither = Style().dither, detail = Style().detail),
                "texture group"
            )
        }
        textureGroup.row(dither); textureGroup.divider()
        textureGroup.row(detail)

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(sheetBody, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        sheet.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        page.addView(sheet, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ).apply { topMargin = Ui.dp(context, 12) })

        syncControls()
    }

    private fun group(title: String, onReset: () -> Unit): Ui.Group {
        val group = Ui.Group(context, title, onReset)
        groups.add(group)
        sheetBody.addView(group, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        return group
    }

    /** A label, its reset arrow and a control under it, for the short lists. */
    private fun segRow(
        label: String,
        control: View,
        resetIndex: Int?,
        reset: (Style) -> Style
    ): View {
        val holder = LinearLayout(context).apply { orientation = VERTICAL }
        val head = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(context, 8), 0, Ui.dp(context, 4))
        }
        head.addView(Ui.text(context, label, 13.5f, Ui.TEXT))
        head.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        if (resetIndex != null) {
            val arrow = Ui.text(context, "↶", 14f, Ui.FAINT, mono = true).apply {
                setPadding(Ui.dp(context, 8), 0, 0, 0)
                isClickable = true
                contentDescription = "Reset $label"
                setOnClickListener {
                    host.commitStyle(reset(repo.style()), label.lowercase())
                }
            }
            head.addView(arrow)
        }
        holder.addView(head, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        holder.addView(control, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = Ui.dp(context, 10) })
        return holder
    }

    private fun fmt2(value: Float): String =
        String.format(java.util.Locale.US, "%.2f", value)

    /** Paints every control from the saved style, without calling back. */
    fun syncControls() {
        val style = repo.style()
        density.set(style.columns.toFloat())
        ink.set(style.ink)
        sharp.set(style.sharp)
        contrast.set(style.contrast)
        brightness.set(style.brightness)
        dither.set(style.dither)
        detail.set(style.detail)
        ramp.select(style.ramp)
        colours.select(style.colour)
        intensity.select(style.intensity)
        speed.select(if (style.speed <= 0.75f) 0 else if (style.speed >= 1.5f) 2 else 1)
        fps.select(intArrayOf(15, 24, 30, 60).indexOf(style.fps).coerceAtLeast(0))
        clock.select(if (style.clock) 0 else 1)
        undoButton.setTextColor(if (host.canUndo) Ui.LIME else Ui.FAINT)
        redoButton.setTextColor(if (host.canRedo) Ui.LIME else Ui.FAINT)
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
        }
    }

    private fun overflow() {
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

    /** The four expandable groups, in order, for the tests. */
    fun groupList(): List<Ui.Group> = groups

    fun debugSliders(): String = listOf(density, ink, sharp, contrast, brightness, dither, detail)
        .joinToString("\n") { it.debugState() }

    val undoView: TextView get() = undoButton
    val redoView: TextView get() = redoButton
}
