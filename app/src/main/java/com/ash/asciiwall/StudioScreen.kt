package com.ash.asciiwall

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Studio: a pinned preview and a sheet of real controls under it. One row of
 * four pills picks the group, the sheet folds down to a peek, and everything
 * the engine can change is one tap or one drag away.
 */
class StudioScreen(context: Context, host: AppShell) : Screen(context, host) {

    val preview = AsciiPreviewView(context)

    /** The rounded preview card, also the target of the preview morph. */
    val previewCard = Ui.card(context, Theme.CARD, Theme.R_CARD)
    private val caption = Ui.text(context, "", Theme.CAPTION, Theme.MUTED, mono = true, spacing = Theme.TRACK)
    private val actionLabel = Ui.text(context, "", 10f, Theme.ACCENT, mono = true, spacing = Theme.TRACK)
    private val sheetHint = Ui.text(context, "", 10f, Theme.MUTED, mono = true, spacing = Theme.TRACK)

    private val undoButton = Ui.textButton(
        context, "Undo", Theme.MUTED, desc = "Undo", enabled = false
    ) { host.undo() }
    private val redoButton = Ui.textButton(
        context, "Redo", Theme.MUTED, desc = "Redo", enabled = false
    ) { host.redo() }

    // Four equal cells in one well, so all four names fit at 360 dp.
    private val switcher = Ui.Segmented(
        context, listOf("Style", "Colour", "Motion", "Effect"), 0, "Show"
    ) { showGroup(it) }
    private val columns = ArrayList<LinearLayout>()
    private val resets = ArrayList<() -> Unit>()
    private var currentGroup = 0

    private val resetButton = Ui.textButton(
        context, "Reset group", Theme.MUTED, mono = false, size = Theme.BODY_S,
        desc = "Reset group"
    ) { resets.getOrNull(currentGroup)?.invoke() }

    private val saveButton = Ui.textButton(
        context, "Save preset", Theme.ACCENT, mono = false, size = Theme.BODY_S,
        desc = "Save preset"
    ) { savePresetSheet() }

    // Style
    private val density: Ui.SliderRow
    private val ink: Ui.SliderRow
    private val dither: Ui.SliderRow
    private val detail: Ui.SliderRow
    private val fit: Ui.Segmented
    private val ramp: Ui.Segmented
    private val colourStyle: Ui.ColourChips
    private val intensity: Ui.Segmented
    // Colour
    private val colourGroupChips: Ui.ColourChips
    // Motion
    private val motionPills: Ui.Segmented
    private val motionIntensity: Ui.SliderRow
    private val speed: Ui.Segmented
    private val fps: Ui.Segmented
    private val clock: Ui.Segmented
    // Effect
    private val scanSwitch: Ui.Segmented
    private val scanStrength: Ui.SliderRow
    private val glowSwitch: Ui.Segmented
    private val glowStrength: Ui.SliderRow
    private val vignetteSwitch: Ui.Segmented
    private val vignetteStrength: Ui.SliderRow

    private lateinit var sheet: LinearLayout
    private lateinit var scroller: ScrollView
    private lateinit var previewHolder: View
    private var expandedHeight = 0
    private var collapsed = false
    private var pendingScroll = 0

    private var loadedSpec = ""

    private val repo get() = host.repo

    init {
        val page = Ui.page(context, 72)
        addView(page, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // ---- header with undo, redo and the last action
        val head = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(context, Theme.S4), 0, 0)
        }
        head.addView(Ui.header(context, "Studio"), LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        ))
        head.addView(actionLabel)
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

        // The preview takes every pixel the sheet does not, so it grows when
        // the sheet folds away.
        previewHolder = FrameLayout(context).apply {
            addView(previewCard, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ))
        }
        page.addView(previewHolder, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ).apply { topMargin = Ui.dp(context, Theme.S12) })

        // ---- the sheet
        sheet = LinearLayout(context).apply {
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
                Ui.dp(context, Theme.S16), 0, Ui.dp(context, Theme.S16), Ui.dp(context, Theme.S8)
            )
        }
        val handleBar = View(context).apply { setBackgroundColor(Theme.HANDLE) }
        val handle = FrameLayout(context).apply {
            isClickable = true
            contentDescription = "Sheet handle"
            addView(handleBar, FrameLayout.LayoutParams(
                Ui.dp(context, 40), Ui.dp(context, 4)
            ).apply { gravity = Gravity.CENTER })
        }
        sheet.addView(handle, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 24)
        ))

        // The handle is real: drag down to fold the sheet to a peek, up to open
        // it again, or tap it to switch.
        var startY = 0f
        var moved = false
        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    startY = event.rawY
                    moved = false
                    true
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dy = event.rawY - startY
                    if (kotlin.math.abs(dy) > Ui.dp(context, 6)) moved = true
                    true
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    val dy = event.rawY - startY
                    when {
                        !moved -> setCollapsed(!collapsed, animate = true)
                        dy > Ui.dp(context, 24) -> setCollapsed(true, animate = true)
                        dy < -Ui.dp(context, 24) -> setCollapsed(false, animate = true)
                    }
                    true
                }
                else -> false
            }
        }

        sheet.addView(switcher, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, Theme.SEG_H)
        ).apply { bottomMargin = Ui.dp(context, Theme.S12) })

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
        fit = Ui.Segmented(context, listOf("FILL", "FIT", "TOP"), 0, "Fit") {
            host.commitStyle(repo.style().copy(fit = it), "fit")
        }
        ramp = Ui.Segmented(context, Ramp.names, Ramp.TECHNICAL, "Glyphs", separate = true) {
            host.commitStyle(repo.style().copy(ramp = it), "glyphs")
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
        motionPills = Ui.Segmented(
            context, Motion.labels, 0, "Motion:", separate = true, equalSeparate = true
        ) {
            host.commitStyle(repo.style().copy(motion = Motion.of(it)), "motion")
        }
        motionIntensity = Ui.SliderRow(
            context, "Intensity", 0f, 100f, 40f, 1f, { "${it.roundToInt()}" }
        ) {
            host.commitStyle(repo.style().copy(motionIntensity = it.roundToInt()), "intensity")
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
        scanSwitch = Ui.Segmented(context, listOf("Off", "On"), 1, "Scanlines") {
            host.commitStyle(repo.style().copy(scanOn = it == 1), "scanlines")
        }
        scanStrength = Ui.SliderRow(
            context, "Scanlines strength", 0f, 100f, 55f, 1f, { "${it.roundToInt()}" }
        ) { host.commitStyle(repo.style().copy(scanAmount = it), "scanlines") }
        glowSwitch = Ui.Segmented(context, listOf("Off", "On"), 1, "Glow") {
            host.commitStyle(repo.style().copy(glowOn = it == 1), "glow")
        }
        glowStrength = Ui.SliderRow(
            context, "Glow strength", 0f, 100f, 40f, 1f, { "${it.roundToInt()}" }
        ) { host.commitStyle(repo.style().copy(glowAmount = it), "glow") }
        vignetteSwitch = Ui.Segmented(context, listOf("Off", "On"), 0, "Vignette") {
            host.commitStyle(repo.style().copy(vignetteOn = it == 1), "vignette")
        }
        vignetteStrength = Ui.SliderRow(
            context, "Vignette strength", 0f, 100f, 50f, 1f, { "${it.roundToInt()}" }
        ) { host.commitStyle(repo.style().copy(vignetteAmount = it), "vignette") }

        val styleColumn = column(
            0,
            listOf(
                density, ink,
                fieldBlock("Ink") { colourStyle },
                fieldBlock("Fit") { fit },
                fieldBlock("Glyphs") { Ui.hScroll(context, ramp) },
                dither,
                detail
            )
        ) {
            host.commitStyle(
                repo.style().copy(
                    columns = Style().columns, ink = Style().ink,
                    dither = Style().dither, detail = Style().detail,
                    colour = Style().colour, fit = Style().fit, ramp = Style().ramp
                ),
                "style group"
            )
        }
        val colourColumn = column(
            1,
            listOf(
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
            listOf(
                fieldBlock("Motion") { motionPills },
                motionIntensity,
                fieldBlock("GIF speed") { speed },
                fieldBlock("Frame rate cap") { fps },
                fieldBlock("Clock line") { clock }
            )
        ) {
            host.commitStyle(
                repo.style().copy(
                    motion = Style().motion, motionIntensity = Style().motionIntensity,
                    speed = Style().speed, fps = Style().fps, clock = Style().clock
                ),
                "motion group"
            )
        }
        val effectColumn = column(
            3,
            listOf(
                fieldBlock("Scanlines") { scanSwitch },
                scanStrength,
                fieldBlock("Glow") { glowSwitch },
                glowStrength,
                fieldBlock("Vignette") { vignetteSwitch },
                vignetteStrength
            )
        ) {
            host.commitStyle(
                repo.style().copy(
                    scanOn = Style().scanOn, scanAmount = Style().scanAmount,
                    glowOn = Style().glowOn, glowAmount = Style().glowAmount,
                    vignetteOn = Style().vignetteOn, vignetteAmount = Style().vignetteAmount
                ),
                "effect group"
            )
        }

        val holder = LinearLayout(context).apply { orientation = VERTICAL }
        listOf(styleColumn, colourColumn, motionColumn, effectColumn).forEachIndexed { i, view ->
            columns.add(view)
            holder.addView(view, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { visibility = if (i == 0) View.VISIBLE else View.GONE })
        }
        scroller = Ui.scroll(context, holder, Theme.S8)
        sheet.addView(scroller, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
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
        footer.addView(sheetHint, LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        ))
        footer.addView(saveButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(context, Theme.TOUCH)
        ))
        sheet.addView(footer, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, Theme.TOUCH)
        ))
        page.addView(sheet, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 400)
        ).apply { topMargin = Ui.dp(context, Theme.S12) })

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
    private fun column(index: Int, rows: List<View>, onReset: () -> Unit): LinearLayout {
        while (resets.size <= index) resets.add { }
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
        pendingScroll = 0
        if (this::scroller.isInitialized) scroller.scrollTo(0, 0)
        columns.forEachIndexed { i, view ->
            view.visibility = if (i == index) View.VISIBLE else View.GONE
        }
    }

    // ------------------------------------------------------- fold the sheet

    /**
     * Folds the sheet down to the pills and the footer, and lets the preview
     * take the room back. The pills keep working while it is folded.
     */
    fun setCollapsed(fold: Boolean, animate: Boolean = true) {
        collapsed = fold
        val from = sheet.height
        val to = if (fold) collapsedHeight() else expandedHeight()
        if (to <= 0) return
        if (!animate || from <= 0) {
            setSheetHeight(to)
            return
        }
        val anim = android.animation.ValueAnimator.ofInt(from, to).apply {
            duration = Theme.SHEET_MS
            addUpdateListener { setSheetHeight(it.animatedValue as Int) }
        }
        anim.start()
    }

    private fun collapsedHeight(): Int =
        Ui.dp(context, 24 + Theme.SEG_H + Theme.S12 + Theme.TOUCH + Theme.S8)

    /** Half the page, and never less than the peek plus two rows. */
    private fun expandedHeight(): Int {
        val half = (height * 0.56f).toInt()
        return half.coerceAtLeast(collapsedHeight() + Ui.dp(context, 140))
    }

    private fun setSheetHeight(px: Int) {
        val lp = sheet.layoutParams as LinearLayout.LayoutParams
        if (lp.height != px) {
            lp.height = px
            lp.weight = 0f
            sheet.layoutParams = lp
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (expandedHeight == 0 && height > 0) {
            expandedHeight = expandedHeight()
            setSheetHeight(if (collapsed) collapsedHeight() else expandedHeight)
        }
        // A scroll asked for before the content had a height is applied here.
        if (pendingScroll > 0 && this::scroller.isInitialized && scroller.scrollY != pendingScroll) {
            scroller.scrollTo(0, pendingScroll)
        }
    }

    /** Used by the tests and the walkthrough. */
    fun isCollapsed(): Boolean = collapsed

    // --------------------------------------------------------------- state

    /** Paints every control from the saved style, without calling back. */
    fun syncControls() {
        val style = repo.style()
        density.set(style.columns.toFloat())
        ink.set(style.ink)
        dither.set(style.dither)
        detail.set(style.detail)
        fit.select(style.fit)
        ramp.select(style.ramp)
        colourStyle.select(style.colour)
        colourGroupChips.select(style.colour)
        intensity.select(style.intensity)
        motionPills.select(style.motion.ordinal)
        motionIntensity.set(style.motionIntensity.toFloat())
        speed.select(if (style.speed <= 0.75f) 0 else if (style.speed >= 1.5f) 2 else 1)
        fps.select(intArrayOf(15, 24, 30, 60).indexOf(style.fps).coerceAtLeast(0))
        clock.select(if (style.clock) 0 else 1)
        scanSwitch.select(if (style.scanOn) 1 else 0)
        scanStrength.set(style.scanAmount)
        scanStrength.setEnabledUi(style.scanOn)
        glowSwitch.select(if (style.glowOn) 1 else 0)
        glowStrength.set(style.glowAmount)
        glowStrength.setEnabledUi(style.glowOn)
        vignetteSwitch.select(if (style.vignetteOn) 1 else 0)
        vignetteStrength.set(style.vignetteAmount)
        vignetteStrength.setEnabledUi(style.vignetteOn)
        undoButton.setTextColor(if (host.canUndo) Theme.ACCENT else Theme.MUTED)
        undoButton.isEnabled = host.canUndo
        redoButton.setTextColor(if (host.canRedo) Theme.ACCENT else Theme.MUTED)
        redoButton.isEnabled = host.canRedo
        actionLabel.text = host.lastAction
        paintCaption()
    }

    private fun paintCaption() {
        val spec = repo.artSpec.ifEmpty { Art.specFor(0) }
        caption.text = "${repo.artName(spec).lowercase()} · frame ${preview.frameLabel()}"
    }

    /** Battery saver freezes the Studio preview and holds it at 10 fps. */
    fun setBatterySaver(on: Boolean) {
        preview.setBatterySaver(on)
    }

    /** Reduce motion freezes the Studio preview on the same pixels. */
    fun setReduceMotion(on: Boolean) {
        preview.setReduceMotion(on)
    }

    private fun paintPreviewDescription(style: Style) {
        val spec = repo.artSpec.ifEmpty { Art.specFor(0) }
        preview.contentDescription = "Preview of ${repo.artName(spec)}, live, ${style.fps} fps"
    }

    /** Style only: repaints the preview and the controls, does not reload the art. */
    fun applyStyle(style: Style) {
        preview.showStyle(style)
        syncControls()
        paintPreviewDescription(style)
    }

    override fun refresh() {
        val style = repo.style()
        preview.showStyle(style)
        syncControls()
        val spec = repo.artSpec.ifEmpty { Art.specFor(0) }
        paintPreviewDescription(style)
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
                savePresetSheet()
            })
            body.addView(menuRow(context, "Reset all", "back to the original look") {
                host.dismissSheet()
                host.resetAll()
            })
        }
    }

    private fun savePresetSheet() {
        val suggestion = "Look ${repo.userPresets().size + 1}"
        host.showSheet("Save preset", "The current look, with its fit and effects.") { body ->
            val field = EditText(context).apply {
                setText(suggestion)
                setSingleLine()
                setTextColor(Theme.TEXT)
                textSize = Theme.BODY
                setBackgroundColor(Theme.RAISED)
                setPadding(
                    Ui.dp(context, Theme.S12), Ui.dp(context, Theme.S12),
                    Ui.dp(context, Theme.S12), Ui.dp(context, Theme.S12)
                )
                contentDescription = "Preset name"
            }
            // The keyboard or `adb shell input text` needs this field focused.
            field.post {
                field.requestFocus()
                field.setSelection(field.text.length)
            }
            body.addView(field, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            val save = Ui.primaryButton(context, "Save") {
                val name = field.text.toString().trim().ifEmpty { suggestion }
                repo.savePreset(name, repo.style())
                hideKeyboard(field)
                host.dismissSheet()
                host.library.refresh()
                sheetHint.text = "SAVED $name".uppercase()
            }.apply { contentDescription = "Confirm save preset" }
            body.addView(save, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, Theme.BTN_H)
            ).apply { topMargin = Ui.dp(context, Theme.S16) })
        }
    }

    private fun hideKeyboard(view: View) {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE)
            as? android.view.inputmethod.InputMethodManager ?: return
        imm.hideSoftInputFromWindow(view.windowToken, 0)
    }

    override fun onShow(visible: Boolean) {
        if (visible) {
            refresh()
            if (!host.still) preview.start()
        } else {
            preview.stop()
        }
    }

    /** Scrolls the open group, in raw pixels, so a row can be seen whole. */
    fun scrollSheetY(px: Int) {
        pendingScroll = px
        scroller.scrollTo(0, px)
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
