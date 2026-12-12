package com.ash.asciiwall

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * The one screen the app has: four tabs in a frame, a bottom bar and a sheet
 * that slides over everything. The tab views stay attached, so each tab keeps
 * its scroll position and its state when the user switches.
 */
class AppShell(context: Context) : FrameLayout(context) {

    val repo = Repo(context)

    var onSetWallpaper: (() -> Unit)? = null
    var onPickArt: ((String) -> Unit)? = null      // "image/*" or "image/gif"
    var onExportBackup: (() -> Unit)? = null
    var onImportBackup: (() -> Unit)? = null

    private val content = FrameLayout(context)
    private val nav: BottomNav

    /** Style history for the Studio undo and redo buttons. */
    private val undoStack = ArrayList<Style>()
    private val redoStack = ArrayList<Style>()
    private var undoLabel = ""

    private var sheet: View? = null
    private var tabIndex = 0

    /**
     * True when the app was opened with "still": the previews draw one frame
     * and stop. The emulator walkthrough uses this, because a screen that keeps
     * animating never lets the view tree go idle for `uiautomator dump`.
     */
    var still: Boolean = false

    // Built after the history, because a screen reads it on creation.
    val home = HomeScreen(context, this)
    val library = LibraryScreen(context, this)
    val studio = StudioScreen(context, this)
    val settings = SettingsScreen(context, this)

    private val screens = listOf<Screen>(home, library, studio, settings)

    init {
        setBackgroundColor(Ui.BG)
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        screens.forEach { addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }
        content.visibility = View.GONE

        nav = BottomNav(context) { index -> selectTab(index) }
        addView(
            nav,
            LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(context, 64)).apply {
                gravity = Gravity.BOTTOM
            }
        )
        // Leave room for the bar at the bottom of each page.
        screens.forEach { it.setPadding(0, 0, 0, Ui.dp(context, 64)) }
        selectTab(0)
    }

    // ------------------------------------------------------------------ tabs

    fun selectTab(index: Int) {
        val target = index.coerceIn(0, screens.lastIndex)
        tabIndex = target
        dismissSheet()
        screens.forEachIndexed { i, screen ->
            screen.visibility = if (i == target) View.VISIBLE else View.GONE
            screen.onShow(i == target)
        }
        nav.select(target)
    }

    val currentTab: Int get() = tabIndex

    fun screenAt(index: Int): Screen = screens[index]

    // -------------------------------------------------------------- the art

    /** Applies a now-current art and tells every screen. */
    fun setArt(spec: String) {
        repo.artSpec = spec
        home.refresh()
        library.refresh()
        studio.refresh()
    }

    fun openSample(context: Context, spec: String) {
        setArt(spec)
        selectTab(0)
    }

    // ------------------------------------------------------------- the look

    /** Every Studio change goes through here, so undo has one history. */
    fun commitStyle(next: Style, label: String) {
        val current = repo.style()
        if (next == current) return
        if (undoLabel.isNotEmpty()) {
            undoStack.add(current)
            if (undoStack.size > 40) undoStack.removeAt(0)
        }
        undoLabel = label
        redoStack.clear()
        applyStyle(next)
    }

    private fun applyStyle(style: Style) {
        repo.saveStyle(style)
        MiniArt.clear()
        // No full rebuild here: the mini renders would be redone on every step
        // of a slider drag. Both previews just take the new values.
        home.applyStyle(style)
        studio.applyStyle(style)
    }

    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack.add(repo.style())
        applyStyle(previous)
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.add(repo.style())
        applyStyle(next)
    }

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun applyPreset(preset: Preset) {
        undoStack.clear()
        redoStack.clear()
        applyStyle(preset.style)
        repo.defaultPreset = preset.name
    }

    fun resetAll() {
        commitStyle(Style(), "reset all")
    }

    // ------------------------------------------------------------ the sheet

    /** Bottom sheet over the whole app. The body is built by the caller. */
    fun showSheet(
        title: String,
        subtitle: String? = null,
        build: (LinearLayout) -> Unit
    ) {
        dismissSheet()
        val scrim = View(context).apply {
            setBackgroundColor(0xB3000000.toInt())
            isClickable = true
            setOnClickListener { dismissSheet() }
        }
        // The panel is as tall as its rows, with a 72 % ceiling so the preview
        // above it always stays visible.
        val panel = object : LinearLayout(context) {
            override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                val ceiling = (resources.displayMetrics.heightPixels * 0.72f).toInt()
                super.onMeasure(
                    widthSpec,
                    MeasureSpec.makeMeasureSpec(ceiling, MeasureSpec.AT_MOST)
                )
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.round(context, Ui.SURFACE_HI, null, 20)
            setPadding(Ui.dp(context, 20), Ui.dp(context, 10), Ui.dp(context, 20), Ui.dp(context, 28))
            isClickable = true
        }
        panel.addView(View(context).apply {
            background = Ui.round(context, Ui.LIME, null, 3)
        }, LinearLayout.LayoutParams(Ui.dp(context, 40), Ui.dp(context, 4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = Ui.dp(context, 4)
            bottomMargin = Ui.dp(context, 14)
        })
        panel.addView(Ui.text(context, title, 18f, Ui.TEXT, medium = true))
        if (subtitle != null) {
            panel.addView(Ui.text(context, subtitle, 12.5f, Ui.DIM).apply {
                setPadding(0, Ui.dp(context, 4), 0, 0)
            })
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, Ui.dp(context, 12), 0, 0)
        }
        build(body)
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(body, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        panel.addView(scroll, LinearLayout.LayoutParams(
            LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT
        ))

        val wrap = FrameLayout(context).apply {
            addView(scrim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
        wrap.addView(
            panel,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.BOTTOM
            }
        )
        addView(wrap, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        sheet = wrap
    }

    fun dismissSheet() {
        sheet?.let { removeView(it) }
        sheet = null
    }

    val hasSheet: Boolean get() = sheet != null

    fun sheetBody(): LinearLayout? {
        val wrap = sheet as? FrameLayout ?: return null
        val panel = wrap.getChildAt(1) as? LinearLayout ?: return null
        val scroll = panel.getChildAt(panel.childCount - 1) as? ScrollView ?: return null
        return scroll.getChildAt(0) as? LinearLayout
    }

    // ------------------------------------------------------------ navigation

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        screens[tabIndex].onShow(true)
    }

    override fun onDetachedFromWindow() {
        screens.forEach { it.onShow(false) }
        super.onDetachedFromWindow()
    }
}

/** A tab: a page that can redraw itself when the shared state changes. */
abstract class Screen(context: Context, val host: AppShell) : LinearLayout(context) {
    init {
        orientation = VERTICAL
        setBackgroundColor(Ui.BG)
    }

    open fun onShow(visible: Boolean) {}
    open fun refresh() {}
}

/** The four-item bar at the bottom. */
class BottomNav(context: Context, private val onPick: (Int) -> Unit) : LinearLayout(context) {

    private val names = listOf("Home", "Library", "Studio", "Settings")
    private val items = ArrayList<LinearLayout>()
    private val icons = ArrayList<NavIcon>()
    private val labels = ArrayList<TextView>()
    private var selected = 0

    init {
        orientation = HORIZONTAL
        setBackgroundColor(Ui.BG)
        setPadding(Ui.dp(context, 12), 0, Ui.dp(context, 12), Ui.dp(context, 4))
        names.forEachIndexed { index, name ->
            val icon = NavIcon(context, index).apply { tint = Ui.DIM }
            val label = Ui.text(context, name, 10.5f, Ui.DIM, mono = false, medium = true)
                .apply { setPadding(0, Ui.dp(context, 3), 0, 0) }
            val item = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                contentDescription = name
                setOnClickListener {
                    onPick(index)
                }
            }
            item.addView(icon, LinearLayout.LayoutParams(Ui.dp(context, 22), Ui.dp(context, 22)))
            item.addView(label)
            items.add(item)
            icons.add(icon)
            labels.add(label)
            addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }
    }

    fun select(index: Int) {
        selected = index
        items.forEachIndexed { i, item ->
            val on = i == selected
            icons[i].tint = if (on) Ui.LIME else Ui.DIM
            labels[i].setTextColor(if (on) Ui.LIME else Ui.DIM)
            item.isSelected = on
        }
        invalidate()
    }

    val index: Int get() = selected
}

/** Four small line icons, drawn with a path so the app needs no image files. */
class NavIcon(context: Context, private val kind: Int) : View(context) {

    var tint: Int = Ui.DIM
        set(value) {
            field = value
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = Ui.dp(context, 1.6f).toFloat()
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        paint.color = tint
        val w = width.toFloat()
        val h = height.toFloat()
        val pad = w * 0.16f
        val left = pad
        val right = w - pad
        val top = pad
        val bottom = h - pad
        val path = Path()
        when (kind) {
            0 -> { // home
                path.moveTo(left, h * 0.48f)
                path.lineTo(w / 2f, top)
                path.lineTo(right, h * 0.48f)
                path.moveTo(left + w * 0.08f, h * 0.46f)
                path.lineTo(left + w * 0.08f, bottom)
                path.lineTo(right - w * 0.08f, bottom)
                path.lineTo(right - w * 0.08f, h * 0.46f)
            }
            1 -> { // library: a 2 x 2 grid
                val gap = w * 0.1f
                val cell = (right - left - gap) / 2f
                for (row in 0..1) for (col in 0..1) {
                    val x = left + col * (cell + gap)
                    val y = top + row * (cell + gap)
                    path.addRoundRect(RectF(x, y, x + cell, y + cell), w * 0.06f, w * 0.06f, Path.Direction.CW)
                }
            }
            2 -> { // studio: three sliders
                val ys = floatArrayOf(h * 0.32f, h * 0.5f, h * 0.68f)
                val knobs = floatArrayOf(w * 0.62f, w * 0.38f, w * 0.56f)
                ys.forEachIndexed { i, y ->
                    path.moveTo(left, y)
                    path.lineTo(right, y)
                    path.addCircle(knobs[i], y, w * 0.07f, Path.Direction.CW)
                }
            }
            else -> { // settings: a gear made of a circle and teeth
                path.addCircle(w / 2f, h / 2f, w * 0.22f, Path.Direction.CW)
                for (i in 0 until 8) {
                    val a = Math.PI * 2 * i / 8
                    val r1 = w * 0.29f
                    val r2 = w * 0.38f
                    val cx = w / 2f
                    val cy = h / 2f
                    path.moveTo(cx + (kotlin.math.cos(a) * r1).toFloat(), cy + (kotlin.math.sin(a) * r1).toFloat())
                    path.lineTo(cx + (kotlin.math.cos(a) * r2).toFloat(), cy + (kotlin.math.sin(a) * r2).toFloat())
                }
            }
        }
        canvas.drawPath(path, paint)
    }
}

/** A menu row inside a sheet: label on the left, hint on the right. */
fun menuRow(context: Context, label: String, hint: String? = null, onClick: () -> Unit): TextView =
    Ui.text(context, label, 15f, Ui.TEXT).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(Ui.dp(context, 4), Ui.dp(context, 16), Ui.dp(context, 4), Ui.dp(context, 16))
        if (hint != null) text = "$label   ·   $hint"
        isClickable = true
        background = Ui.pressable(context, 0x00000000, null, 12)
        setOnClickListener { onClick() }
    }
