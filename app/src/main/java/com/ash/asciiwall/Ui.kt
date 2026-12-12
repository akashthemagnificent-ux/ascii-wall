package com.ash.asciiwall

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

/**
 * The look of the app in one place: colours, type, spacing and the small set of
 * widgets every screen is built from. No XML, no UI library: plain views so the
 * whole shell stays light and the JVM screenshots can draw it.
 */
object Ui {

    // ---- colours ---------------------------------------------------------
    const val BG = 0xFF07070A.toInt()
    const val SURFACE = 0xFF101116.toInt()
    const val SURFACE_HI = 0xFF181920.toInt()
    const val LINE = 0xFF26272F.toInt()
    const val TEXT = 0xFFF2F3F5.toInt()
    const val DIM = 0xFF8A8D99.toInt()
    const val FAINT = 0xFF55575F.toInt()
    const val LIME = 0xFFB6FF3C.toInt()
    const val ON_LIME = 0xFF0A0B0D.toInt()

    // ---- metrics ---------------------------------------------------------
    const val MARGIN = 20
    const val RADIUS = 16

    fun dp(context: Context, value: Float): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics
    ).toInt()

    fun dp(context: Context, value: Int): Int = dp(context, value.toFloat())

    /** Clean sans for controls. */
    val sans: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    val sansMedium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    /** Mono for art names, numbers and labels. */
    val mono: Typeface = Typeface.MONOSPACE

    fun round(context: Context, fill: Int, stroke: Int? = null, radius: Int = RADIUS): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, radius).toFloat()
            setColor(fill)
            if (stroke != null) setStroke(dp(context, 1), stroke)
        }

    /** Rounded background that shows a ripple when tapped. */
    fun pressable(context: Context, fill: Int, stroke: Int? = null, radius: Int = RADIUS): RippleDrawable =
        RippleDrawable(
            ColorStateList.valueOf(0x2EFFFFFF),
            round(context, fill, stroke, radius),
            null
        )

    fun screen(context: Context): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(BG)
    }

    /** A 20 dp page with the shared side margins. */
    fun page(context: Context): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(context, MARGIN), dp(context, 16), dp(context, MARGIN), dp(context, 24))
    }

    // ---- text ------------------------------------------------------------

    fun text(
        context: Context,
        value: String,
        size: Float = 14f,
        colour: Int = TEXT,
        mono: Boolean = false,
        medium: Boolean = false,
        spacing: Float = 0f
    ): TextView = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(colour)
        typeface = when {
            mono -> Ui.mono
            medium -> sansMedium
            else -> sans
        }
        letterSpacing = spacing
        includeFontPadding = false
    }

    /** Small mono caption: ARTWORK, STYLE, 30 FPS. */
    fun caption(context: Context, value: String, colour: Int = DIM): TextView =
        text(context, value, 11f, colour, mono = true, spacing = 0.16f)

    fun screenTitle(context: Context, value: String): TextView =
        text(context, value, 26f, TEXT, medium = true).apply {
            letterSpacing = -0.01f
        }

    fun screenSubtitle(context: Context, value: String): TextView =
        text(context, value, 12.5f, DIM).apply { setPadding(0, dp(context, 4), 0, 0) }

    // ---- building blocks --------------------------------------------------

    /** Rounded card with the shared fill, hairline stroke and 16 dp corners. */
    fun card(context: Context, fill: Int = SURFACE, radius: Int = RADIUS): FrameLayout =
        FrameLayout(context).apply {
            background = round(context, fill, LINE, radius)
            clipToOutline = true
            outlineProvider = RoundOutline(dp(context, radius).toFloat())
        }

    /** Clips a child to a rounded rect of a fixed radius. */
    class RoundOutline(private val radius: Float) : android.view.ViewOutlineProvider() {
        override fun getOutline(view: View, outline: android.graphics.Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radius)
        }
    }

    fun hairline(context: Context): View = View(context).apply {
        setBackgroundColor(LINE)
    }

    /** Solid lime button, the one strong action on a screen. */
    fun primaryButton(context: Context, value: String, onClick: () -> Unit): TextView =
        text(context, value, 15f, ON_LIME, medium = true).apply {
            gravity = Gravity.CENTER
            background = pressable(context, LIME, null, 14)
            isClickable = true
            setOnClickListener { onClick() }
        }

    /** Quiet button: surface fill, hairline stroke. */
    fun ghostButton(context: Context, value: String, onClick: () -> Unit): TextView =
        text(context, value, 14f, TEXT, medium = true).apply {
            gravity = Gravity.CENTER
            background = pressable(context, SURFACE, LINE, 14)
            isClickable = true
            setOnClickListener { onClick() }
        }

    fun smallButton(context: Context, value: String, onClick: () -> Unit): TextView =
        text(context, value, 12f, TEXT, medium = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(context, 12), dp(context, 7), dp(context, 12), dp(context, 7))
            background = pressable(context, SURFACE_HI, LINE, 10)
            isClickable = true
            setOnClickListener { onClick() }
        }

    /** Text button in the accent colour, for "Reset group" and the like. */
    fun linkButton(context: Context, value: String, colour: Int = LIME, onClick: () -> Unit): TextView =
        text(context, value, 11.5f, colour, mono = true, spacing = 0.06f).apply {
            isClickable = true
            setPadding(dp(context, 6), dp(context, 6), dp(context, 6), dp(context, 6))
            setOnClickListener { onClick() }
        }

    fun lp(
        width: Int,
        height: Int,
        weight: Float = 0f
    ): LinearLayout.LayoutParams = LinearLayout.LayoutParams(width, height, weight)

    fun margins(
        params: ViewGroup.MarginLayoutParams,
        left: Int = 0,
        top: Int = 0,
        right: Int = 0,
        bottom: Int = 0
    ): ViewGroup.MarginLayoutParams = params.apply {
        setMargins(left, top, right, bottom)
    }

    fun add(parent: LinearLayout, child: View, params: LinearLayout.LayoutParams) {
        parent.addView(child, params)
    }

    fun spacer(context: Context, height: Int): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(context, height))
    }

    fun scroll(context: Context, content: View): ScrollView = ScrollView(context).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(
            content,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
    }

    /**
     * Segmented control: a row of options, one lit in lime. Used for tabs and
     * for small lists of choices such as the frame rate cap.
     */
    class Segmented(
        context: Context,
        private val options: List<String>,
        private var selected: Int,
        private val onPick: (Int) -> Unit
    ) : LinearLayout(context) {

        private val items = ArrayList<TextView>()

        init {
            orientation = HORIZONTAL
            background = round(context, SURFACE, LINE, 12)
            setPadding(dp(context, 3), dp(context, 3), dp(context, 3), dp(context, 3))
            options.forEachIndexed { index, name ->
                val cell = text(
                    context, name, 12.5f, DIM, medium = true
                ).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(context, 8), 0, dp(context, 8))
                    isClickable = true
                    background = round(context, Color.TRANSPARENT, null, 10)
                    setOnClickListener {
                        if (selected != index) {
                            selected = index
                            paintCells()
                            onPick(index)
                        }
                    }
                }
                items.add(cell)
                addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            paintCells()
        }

        fun select(index: Int) {
            selected = index
            paintCells()
        }

        val chosen: Int get() = selected

        private fun paintCells() {
            items.forEachIndexed { index, cell ->
                val on = index == selected
                cell.setTextColor(if (on) ON_LIME else DIM)
                cell.background = round(context, if (on) LIME else Color.TRANSPARENT, null, 10)
            }
        }
    }

    /** Colour chip row for the four ink colours. */
    class ColourChips(
        context: Context,
        private var selected: Int,
        private val onPick: (Int) -> Unit
    ) : LinearLayout(context) {

        private val items = ArrayList<View>()

        init {
            orientation = HORIZONTAL
            AsciiColor.entries.forEachIndexed { index, colour ->
                val dot = View(context).apply {
                    background = round(context, colour.rgb, null, 12)
                    isClickable = true
                    setOnClickListener {
                        selected = index
                        paint()
                        onPick(index)
                    }
                }
                val wrap = FrameLayout(context).apply {
                    background = round(context, Color.TRANSPARENT, null, 14)
                    setPadding(dp(context, 5), dp(context, 5), dp(context, 5), dp(context, 5))
                    contentDescription = "Colour ${colour.label}"
                    isClickable = true
                    setOnClickListener {
                        selected = index
                        paint()
                        onPick(index)
                    }
                    addView(dot, FrameLayout.LayoutParams(dp(context, 46), dp(context, 46)))
                }
                items.add(wrap)
                addView(wrap, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            paint()
        }

        fun select(index: Int) {
            selected = index
            paint()
        }

        private fun paint() {
            items.forEachIndexed { index, wrap ->
                wrap.background = round(
                    context,
                    if (index == selected) SURFACE_HI else Color.TRANSPARENT,
                    if (index == selected) LIME else LINE,
                    14
                )
            }
        }
    }

    /**
     * One control row: a mono label, its value in lime, a reset arrow, and a
     * slider under it. The arrow only lights up when the value moved away from
     * its default.
     */
    class SliderRow(
        context: Context,
        private val name: String,
        private val from: Float,
        private val to: Float,
        private var value: Float,
        private val step: Float,
        private val format: (Float) -> String,
        private val onChange: (Float) -> Unit
    ) : LinearLayout(context) {

        private val valueLabel = text(context, format(value), 12f, LIME, mono = true)
        private val reset = text(context, "↺", 14f, FAINT, mono = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(context, 6), 0, 0, dp(context, 6))
            isClickable = true
        }
        private val bar = SeekBar(context).apply {
            // The slider is only an index into the range; the value text above
            // it always shows the real number.
            val steps = ((to - from) / step).toInt().coerceAtLeast(1)
            this.max = steps
            progress = (((value - from) / step).toInt()).coerceIn(0, steps)
            progressTintList = ColorStateList.valueOf(LIME)
            thumbTintList = ColorStateList.valueOf(LIME)
            progressBackgroundTintList = ColorStateList.valueOf(LINE)
            setPadding(0, dp(context, 6), 0, dp(context, 6))
        }
        private var defaultValue = value

        /** True while a finger is on the bar, so a refresh does not fight it. */
        var dragging: Boolean = false

        init {
            orientation = VERTICAL
            val head = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            head.addView(
                text(context, name, 13.5f, TEXT),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            head.addView(valueLabel)
            head.addView(reset)
            addView(head, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 30)))
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 30)))
            bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    value = (from + progress * step).coerceIn(from, to)
                    valueLabel.text = format(value)
                    paintReset()
                    if (fromUser) onChange(value)
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {
                    dragging = true
                }

                override fun onStopTrackingTouch(sb: SeekBar?) {
                    dragging = false
                }
            })
            reset.setOnClickListener { set(value0 = defaultValue, notify = true) }
            paintReset()
        }

        /** Paints the current value without calling back. */
        fun set(value0: Float, notify: Boolean = false) {
            if (dragging) return
            value = value0.coerceIn(from, to)
            bar.progress = ((value - from) / step).toInt().coerceIn(0, bar.max)
            valueLabel.text = format(value)
            paintReset()
            if (notify) onChange(value)
        }

        fun setDefault(value0: Float) {
            defaultValue = value0
            paintReset()
        }

        fun debugState(): String =
            "$name max=${bar.max} progress=${bar.progress} width=${bar.width}"

        private fun paintReset() {
            reset.setTextColor(if (kotlin.math.abs(value - defaultValue) < step / 2) FAINT else LIME)
        }
    }

    /**
     * An expandable group inside the Studio sheet: a header with a chevron and
     * a "Reset group" link, and a body that folds away.
     */
    class Group(
        context: Context,
        private val title: String,
        private val onResetGroup: () -> Unit
    ) : LinearLayout(context) {

        private val body = LinearLayout(context).apply { orientation = VERTICAL }
        private val chevron = text(context, "▾", 13f, DIM, mono = true)
        private val head = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 4), dp(context, 14), dp(context, 4), dp(context, 10))
            isClickable = true
        }
        private var open = true

        init {
            orientation = VERTICAL
            head.addView(
                text(context, title.uppercase(), 12f, TEXT, mono = true, spacing = 0.14f),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            head.addView(linkButton(context, "Reset group") { onResetGroup() })
            head.addView(chevron)
            addView(head)
            addView(body)
            head.setOnClickListener { open = !open; body.visibility = if (open) VISIBLE else GONE; chevron.text = if (open) "▾" else "▸" }
        }

        fun content(): LinearLayout = body

        fun row(view: View) {
            body.addView(view, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }

        fun divider() {
            body.addView(hairline(context), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 1)
            ))
        }

        fun isOpen(): Boolean = open

        fun setOpen(value: Boolean) {
            open = value
            body.visibility = if (value) VISIBLE else GONE
            chevron.text = if (value) "▾" else "▸"
        }
    }
}