package com.ash.asciiwall

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The parts every screen is built from. Plain views, so the shell stays light
 * and the JVM screenshots draw the same thing the phone draws. Every colour,
 * radius and size comes from [Theme].
 */
object Ui {

    // ---- units -----------------------------------------------------------

    fun dp(context: Context, value: Float): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics
    ).roundToInt()

    fun dp(context: Context, value: Int): Int = dp(context, value.toFloat())

    // ---- type ------------------------------------------------------------

    val sans: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    val sansMedium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val sansBold: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    val mono: Typeface = Typeface.MONOSPACE

    // ---- shapes ----------------------------------------------------------

    fun round(
        context: Context,
        fill: Int,
        stroke: Int? = null,
        radius: Int = Theme.R_CARD,
        strokeWidth: Int = 1
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(context, radius).toFloat()
        setColor(fill)
        if (stroke != null) setStroke(dp(context, strokeWidth), stroke)
    }

    /** Rounded on the top two corners only, for the Studio sheet. */
    fun roundTop(context: Context, fill: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(fill)
            cornerRadii = floatArrayOf(
                dp(context, radius).toFloat(), dp(context, radius).toFloat(),
                dp(context, radius).toFloat(), dp(context, radius).toFloat(),
                0f, 0f,
                0f, 0f
            )
        }

    fun pressable(
        context: Context,
        fill: Int,
        stroke: Int? = null,
        radius: Int = Theme.R_CARD
    ): RippleDrawable = RippleDrawable(
        ColorStateList.valueOf(0x33FFFFFF),
        round(context, fill, stroke, radius),
        null
    )

    /** Clips a child to a rounded rect of a fixed radius. */
    class RoundOutline(private val radius: Float) : android.view.ViewOutlineProvider() {
        override fun getOutline(view: View, outline: android.graphics.Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radius)
        }
    }

    /** A card: fill, hairline and rounded corners, with its children clipped. */
    fun card(
        context: Context,
        fill: Int = Theme.CARD,
        radius: Int = Theme.R_CARD,
        stroke: Int? = Theme.HAIRLINE
    ): FrameLayout = FrameLayout(context).apply {
        background = round(context, fill, stroke, radius)
        clipToOutline = true
        outlineProvider = RoundOutline(dp(context, radius).toFloat())
    }

    /** A picture inside a card: fixed inset, its own smaller radius. */
    fun artFrame(context: Context, radius: Int = Theme.R_ART, inset: Int = Theme.ART_INSET): FrameLayout =
        FrameLayout(context).apply {
            background = round(context, Theme.SCREEN, null, radius)
            clipToOutline = true
            outlineProvider = RoundOutline(dp(context, radius).toFloat())
            setPadding(dp(context, inset), dp(context, inset), dp(context, inset), dp(context, inset))
        }

    fun hairline(context: Context): View = View(context).apply { setBackgroundColor(Theme.HAIRLINE) }

    // ---- text ------------------------------------------------------------

    fun text(
        context: Context,
        value: String,
        size: Float = Theme.BODY_S,
        colour: Int = Theme.TEXT,
        mono: Boolean = false,
        medium: Boolean = false,
        bold: Boolean = false,
        spacing: Float = 0f
    ): TextView = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(colour)
        typeface = when {
            mono -> Ui.mono
            bold -> sansBold
            medium -> sansMedium
            else -> sans
        }
        letterSpacing = spacing
        includeFontPadding = false
    }

    /** Mono caption in caps: YOUR ART, 30 FPS, PHOTO. */
    fun caption(context: Context, value: String, colour: Int = Theme.MUTED): TextView =
        text(context, value.uppercase(), Theme.CAPTION, colour, mono = true, spacing = Theme.TRACK)

    /** The small line above every screen title. */
    fun eyebrow(context: Context, value: String = "ASCII WALL"): TextView =
        text(
            context, value.uppercase(), Theme.CAPTION, Theme.MUTED,
            mono = true, spacing = Theme.EYEBROW_TRACK
        )

    fun h1(context: Context, value: String): TextView =
        text(context, value, Theme.H1, Theme.TEXT, bold = true).apply {
            setPadding(0, dp(context, 2), 0, 0)
        }

    fun body(context: Context, value: String, colour: Int = Theme.TEXT): TextView =
        text(context, value, Theme.BODY_S, colour)

    fun muted(context: Context, value: String, size: Float = Theme.CAPTION): TextView =
        text(context, value, size, Theme.MUTED)

    /** Eyebrow plus title: the same header on all four screens. */
    fun header(context: Context, title: String): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(eyebrow(context))
            addView(h1(context, title))
        }

    // ---- layout helpers --------------------------------------------------

    fun lp(width: Int, height: Int, weight: Float = 0f): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(width, height, weight)

    fun screenPage(context: Context): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Theme.SCREEN)
    }

    /** A screen page: 20 dp side margins and room for the floating nav. */
    fun page(context: Context, bottom: Int = Theme.SCROLL_END_PAD): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                dp(context, Theme.MARGIN), dp(context, Theme.S16),
                dp(context, Theme.MARGIN), dp(context, bottom)
            )
        }

    fun scroll(context: Context, content: View, endPad: Int = Theme.S24): ScrollView =
        ScrollView(context).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = true
            // The room at the end goes on the content, not on the viewport, so
            // the last row can be scrolled out of the way of the nav bar.
            if (endPad > 0 && content is ViewGroup) {
                content.setPadding(
                    content.paddingLeft, content.paddingTop,
                    content.paddingRight, dp(context, endPad)
                )
            }
            addView(
                content,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

    fun hScroll(context: Context, content: View): HorizontalScrollView =
        HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = true
            clipChildren = true
            addView(
                content,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

    fun spacer(context: Context, height: Int): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(context, height))
    }

    // ---- press feel ------------------------------------------------------

    /**
     * Scales a view to 0.97 while a finger is on it. The ripple comes from the
     * view's own background, so this only adds the small squash.
     */
    fun pressEffect(view: View) {
        view.isClickable = true
        view.setOnTouchListener { v, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                v.animate().scaleX(Theme.PRESS_SCALE).scaleY(Theme.PRESS_SCALE)
                    .setDuration(Theme.PRESS_MS).start()
                v.postDelayed({
                    v.animate().scaleX(1f).scaleY(1f).setDuration(Theme.PRESS_MS).start()
                }, 140)
            }
            false
        }
    }

    // ---- buttons ---------------------------------------------------------

    /** The one strong action on a screen: accent fill, dark text. */
    fun primaryButton(
        context: Context,
        label: String,
        enabled: Boolean = true,
        onClick: () -> Unit
    ): TextView = text(
        context, label, Theme.BODY, if (enabled) Theme.ON_ACCENT else Theme.MUTED,
        medium = true
    ).apply {
        gravity = Gravity.CENTER
        background = pressable(context, if (enabled) Theme.ACCENT else Theme.RAISED, null, Theme.R_PILL)
        isEnabled = enabled
        isClickable = enabled
        setOnClickListener { if (enabled) onClick() }
        pressEffect(this)
    }

    /** Quiet button: card fill, hairline. */
    fun ghostButton(context: Context, label: String, onClick: () -> Unit): TextView =
        text(context, label, Theme.BODY_S, Theme.TEXT, medium = true).apply {
            gravity = Gravity.CENTER
            background = pressable(context, Theme.CARD, Theme.HAIRLINE, Theme.R_PILL)
            setOnClickListener { onClick() }
            pressEffect(this)
        }

    /** Text only, for "Reset group" and "Undo". */
    fun textButton(
        context: Context,
        label: String,
        colour: Int = Theme.ACCENT,
        mono: Boolean = true,
        size: Float = Theme.CAPTION,
        enabled: Boolean = true,
        desc: String? = null,
        onClick: () -> Unit
    ): TextView = text(context, label, size, colour, mono = mono, spacing = if (mono) Theme.TRACK else 0f)
        .apply {
            gravity = Gravity.CENTER
            setPadding(dp(context, Theme.S12), dp(context, Theme.S12), dp(context, Theme.S12), dp(context, Theme.S12))
            if (desc != null) contentDescription = desc
            isEnabled = enabled
            // The view's own isEnabled blocks touches, so the listener must not
            // keep the value it was built with: Undo and Redo start disabled.
            setOnClickListener { onClick() }
        }

    /** The round accent "+" at the top right of the Library. */
    fun fab(context: Context, desc: String, onClick: () -> Unit): FrameLayout {
        val size = dp(context, Theme.ADD_BTN)
        val box = FrameLayout(context).apply {
            background = pressable(context, Theme.ACCENT, null, Theme.R_PILL)
            contentDescription = desc
            isClickable = true
            setOnClickListener { onClick() }
            pressEffect(this)
        }
        val plus = text(context, "+", 24f, Theme.ON_ACCENT, medium = true).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        box.addView(plus, FrameLayout.LayoutParams(size, size).apply { gravity = Gravity.CENTER })
        box.layoutParams = LinearLayout.LayoutParams(size, size)
        return box
    }

    // ---- slider ----------------------------------------------------------

    /**
     * A thin slider: a 4 dp track, an accent run and a round knob. The knob
     * grows to 1.15 while a finger is on it and the phone gives a small tick.
     */
    class Slider(
        context: Context,
        private val label: String,
        private val from: Float,
        private val to: Float,
        private var value: Float,
        private val step: Float,
        private val format: (Float) -> String,
        private val onChange: (Float) -> Unit
    ) : View(context) {

        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = dp(context, 4).toFloat()
        }
        private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Theme.ACCENT
        }
        private var knobScale = 1f
        private var defaultValue = value

        /** True while a finger is on the bar, so a repaint does not fight it. */
        var dragging: Boolean = false
            private set

        init {
            isClickable = true
            updateDescription()
            setOnTouchListener { _, event -> touch(event) }
        }

        private fun updateDescription() {
            contentDescription = if (label == "Intensity") {
                "Intensity ${format(value)} percent"
            } else {
                "$label slider"
            }
        }

        private fun radius(): Float = dp(context, 9).toFloat()

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            setMeasuredDimension(
                MeasureSpec.getSize(widthMeasureSpec),
                dp(context, Theme.TOUCH)
            )
        }

        private fun knobX(): Float {
            val r = radius()
            val usable = width - 2 * r
            val fraction = if (to == from) 0f else (value - from) / (to - from)
            return r + usable * fraction.coerceIn(0f, 1f)
        }

        override fun onDraw(canvas: Canvas) {
            val y = height / 2f
            val x = knobX()
            track.color = Theme.HAIRLINE
            canvas.drawLine(radius(), y, width - radius(), y, track)
            track.color = Theme.ACCENT
            canvas.drawLine(radius(), y, x, y, track)
            canvas.drawCircle(x, y, radius() * knobScale, knobPaint)
        }

        private fun touch(event: MotionEvent): Boolean {
            if (!isEnabled) return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    dragging = true
                    knobScale = Theme.KNOB_SCALE
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    moveTo(event.x)
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    moveTo(event.x)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    dragging = false
                    knobScale = 1f
                    invalidate()
                    return true
                }
            }
            return false
        }

        private fun moveTo(x: Float) {
            val r = radius()
            val usable = (width - 2 * r).coerceAtLeast(1f)
            val fraction = ((x - r) / usable).coerceIn(0f, 1f)
            val raw = from + fraction * (to - from)
            val snapped = ((raw / step).roundToInt() * step).coerceIn(from, to)
            if (abs(snapped - value) < step / 100f) return
            value = snapped
            updateDescription()
            invalidate()
            onChange(value)
        }

        /** Paints a value without telling anyone. */
        fun set(newValue: Float) {
            if (dragging) return
            value = newValue.coerceIn(from, to)
            updateDescription()
            invalidate()
        }

        fun setDefault(newValue: Float) {
            defaultValue = newValue
        }

        fun isDefault(): Boolean = abs(value - defaultValue) < step / 2

        fun formatValue(): String = format(value)

        fun valueNow(): Float = value

        fun debugState(): String = "$label value=$value width=$width"
    }

    /** One slider row: label, value in accent mono, the reset arrow, the bar. */
    class SliderRow(
        context: Context,
        val name: String,
        from: Float,
        to: Float,
        value: Float,
        step: Float,
        format: (Float) -> String,
        onChange: (Float) -> Unit
    ) : LinearLayout(context) {

        private lateinit var valueText: TextView
        private lateinit var reset: TextView
        private val defaultValue = value
        private val fmt: (Float) -> String = format
        lateinit var slider: Slider
            private set

        init {
            orientation = VERTICAL
            slider = Slider(context, name, from, to, value, step, format) { v ->
                valueText.text = format(v)
                paintReset()
                onChange(v)
            }
            valueText = text(context, format(value), Theme.BODY_S, Theme.ACCENT, mono = true)
            reset = text(context, "↺", 15f, Theme.MUTED, mono = true).apply {
                gravity = Gravity.CENTER
                contentDescription = "Reset $name"
                isClickable = true
                setPadding(dp(context, Theme.S8), dp(context, Theme.S4), 0, dp(context, Theme.S4))
                setOnClickListener {
                    slider.set(defaultValue)
                    valueText.text = fmt(slider.valueNow())
                    paintReset()
                    onChange(slider.valueNow())
                }
            }
            val head = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            head.addView(text(context, name, Theme.BODY, Theme.TEXT), lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            head.addView(valueText)
            head.addView(reset)
            addView(head, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(slider, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 40)))
            paintReset()
        }

        fun set(value: Float) {
            slider.set(value)
            valueText.text = fmt(slider.valueNow())
            paintReset()
        }

        fun setDefault(value: Float) = slider.setDefault(value)

        /** A control that is off is shown muted and does not take a finger. */
        fun setEnabledUi(on: Boolean) {
            slider.isEnabled = on
            slider.alpha = if (on) 1f else 0.35f
            valueText.alpha = if (on) 1f else 0.35f
            reset.alpha = if (on) 1f else 0.35f
            setOnClickListener(null)
        }

        fun debugState(): String = slider.debugState()

        private fun paintReset() {
            reset.setTextColor(if (slider.isDefault()) Theme.MUTED else Theme.ACCENT)
        }
    }

    // ---- segmented control ----------------------------------------------

    /**
     * A row of equal pills. The selected one is an accent fill with dark text;
     * the rest are muted text on the card fill. Two shapes are offered: the
     * "well" used by the Library tabs, and separate pills.
     */
    class Segmented(
        context: Context,
        private val options: List<String>,
        private var selected: Int,
        private val descPrefix: String = "",
        private val separate: Boolean = false,
        private val equalSeparate: Boolean = false,
        private val onPick: (Int) -> Unit = {}
    ) : LinearLayout(context) {

        private val cells = ArrayList<TextView>()

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            if (!separate) {
                background = InsetDrawable(
                    round(context, Theme.CARD, Theme.HAIRLINE, Theme.R_PILL),
                    0, dp(context, Theme.S4), 0, dp(context, Theme.S4)
                )
                setPadding(dp(context, Theme.S4), 0, dp(context, Theme.S4), 0)
            }
            options.forEachIndexed { index, name ->
                val cell = text(
                    context, name, 13f,
                    if (index == selected) Theme.ON_ACCENT else Theme.MUTED,
                    medium = true
                ).apply {
                    gravity = Gravity.CENTER
                    contentDescription = if (descPrefix.isEmpty()) name else "$descPrefix $name"
                    isClickable = true
                    setPadding(
                        dp(context, Theme.S8), dp(context, Theme.S4),
                        dp(context, Theme.S8), dp(context, Theme.S4)
                    )
                    if (separate) {
                        setPadding(
                            dp(context, Theme.S16), dp(context, Theme.S8),
                            dp(context, Theme.S16), dp(context, Theme.S8)
                        )
                    }
                    setOnClickListener { pick(index) }
                }
                cells.add(cell)
                if (separate && equalSeparate) {
                    addView(cell, lp(0, dp(context, Theme.SEG_H), 1f).apply {
                        if (index < options.size - 1) rightMargin = dp(context, Theme.S8)
                    })
                } else if (separate) {
                    addView(cell, lp(ViewGroup.LayoutParams.WRAP_CONTENT, dp(context, Theme.SEG_H)).apply {
                        rightMargin = dp(context, Theme.S8)
                    })
                } else {
                    addView(cell, lp(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
                }
            }
            paint()
        }

        fun select(index: Int) {
            selected = index
            paint()
        }

        fun pick(index: Int, notify: Boolean = true) {
            selected = index
            paint()
            if (notify) onPick(index)
        }

        val chosen: Int get() = selected

        private fun paint() {
            cells.forEachIndexed { index, cell ->
                val on = index == selected
                // isSelected is what a screen reader and the CI walkthrough read.
                cell.isSelected = on
                cell.setTextColor(if (on) Theme.ON_ACCENT else Theme.MUTED)
                val shape = when {
                    separate && on -> round(context, Theme.ACCENT, null, Theme.R_PILL)
                    separate -> round(context, Theme.CARD, Theme.HAIRLINE, Theme.R_PILL)
                    on -> round(context, Theme.ACCENT, null, Theme.R_PILL)
                    else -> round(context, Color.TRANSPARENT, null, Theme.R_PILL)
                }
                // The touch target is 48 dp; the visible pill keeps its 40 dp height.
                cell.background = InsetDrawable(
                    shape, 0, dp(context, Theme.S4), 0, dp(context, Theme.S4)
                )
            }
        }
    }

    // ---- colour chips ----------------------------------------------------

    /**
     * One ink colour: a 56 dp square with a 12 dp radius. The chosen chip gets
     * a 2 dp accent ring with a 2 dp gap, and never changes size.
     */
    class ColourChips(
        context: Context,
        private var selected: Int,
        private val onPick: (Int) -> Unit
    ) : LinearLayout(context) {

        private val chips = ArrayList<Chip>()

        private inner class Chip(
            val index: Int,
            val rgb: Int
        ) : View(context) {
            private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
            private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = dp(context, 2).toFloat()
            }

            init {
                contentDescription = "Colour ${AsciiColor.of(index).label}"
                isClickable = true
                setOnClickListener {
                    selected = index
                    paint()
                    onPick(index)
                }
                pressEffect(this)
            }

            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val size = dp(context, Theme.CHIP)
                setMeasuredDimension(size, size)
            }

            override fun onDraw(canvas: Canvas) {
                val gap = dp(context, 2).toFloat()
                val stroke = dp(context, 2).toFloat()
                val inner = RectF(
                    stroke + gap, stroke + gap,
                    width - stroke - gap, height - stroke - gap
                )
                fill.color = rgb
                canvas.drawRoundRect(inner, dp(context, Theme.R_CHIP).toFloat(), dp(context, Theme.R_CHIP).toFloat(), fill)
                if (index == selected) {
                    ring.color = Theme.ACCENT
                    canvas.drawRoundRect(
                        RectF(stroke / 2f, stroke / 2f, width - stroke / 2f, height - stroke / 2f),
                        dp(context, Theme.R_CHIP + 4).toFloat(),
                        dp(context, Theme.R_CHIP + 4).toFloat(),
                        ring
                    )
                }
            }
        }

        init {
            orientation = HORIZONTAL
            AsciiColor.entries.forEachIndexed { index, colour ->
                val chip = Chip(index, colour.rgb)
                chips.add(chip)
                addView(chip, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = dp(context, Theme.S12)
                })
            }
            paint()
        }

        fun select(index: Int) {
            selected = index
            paint()
        }

        private fun paint() {
            chips.forEach { it.invalidate() }
        }
    }

    /** A label above a control: "Ink", "Glyph ramp". */
    fun fieldLabel(context: Context, value: String): TextView =
        text(context, value, Theme.BODY, Theme.TEXT).apply {
            setPadding(0, dp(context, Theme.S4), 0, dp(context, Theme.S8))
        }

    /** A quiet horizontal rule between rows. */
    fun rule(context: Context): View = View(context).apply {
        setBackgroundColor(Theme.HAIRLINE)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 1))
            .apply { topMargin = dp(context, Theme.S4); bottomMargin = dp(context, Theme.S4) }
    }
}
