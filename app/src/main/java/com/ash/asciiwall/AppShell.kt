package com.ash.asciiwall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.PowerManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * The frame the four screens live in: a floating nav bar, the tab cross-fade,
 * and the sheet that slides over everything. The four tab views stay attached,
 * so each keeps its scroll position and its state.
 */
class AppShell(context: Context) : FrameLayout(context) {

    val repo = Repo(context)

    var onSetWallpaper: (() -> Unit)? = null
    var onPickArt: ((String) -> Unit)? = null      // "image/*" or "image/gif"
    var onExportBackup: (() -> Unit)? = null
    var onImportBackup: (() -> Unit)? = null
    var onShareImage: (() -> Unit)? = null

    private val undoStack = ArrayList<Style>()
    private val redoStack = ArrayList<Style>()
    private val undoLabels = ArrayList<String>()
    private val redoLabels = ArrayList<String>()
    private var undoLabel = ""
    private var lastMotionLog: String? = null
    private var lastSaverLog: String? = null
    private var lastReduceLog: String? = null

    /** What the last undo or redo did, for the small label in the Studio. */
    var lastAction: String = ""
        private set

    /** Twenty steps, as the design asks. */
    private val historyLimit = 20

    private lateinit var nav: BottomNav
    private var sheet: View? = null
    private var tabIndex = 0

    /**
     * True when the app was opened with "still": the previews draw one frame
     * and stop, and nothing moves. The emulator walkthrough uses this, because
     * a screen that keeps animating never lets the view tree go idle.
     */
    var still: Boolean = (context as? android.app.Activity)
        ?.intent?.getBooleanExtra("still", false) ?: false

    /** The JVM screenshots draw the end state, so they turn the tab motion off. */
    var animateTabs: Boolean = true

    val home = HomeScreen(context, this)
    val library = LibraryScreen(context, this)
    val studio = StudioScreen(context, this)
    val settings = SettingsScreen(context, this)
    val onboarding = OnboardingScreen(context, this)

    private val screens = listOf(home, library, studio, settings)

    init {
        setBackgroundColor(Theme.SCREEN)
        screens.forEach { addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }

        nav = BottomNav(context) { index -> selectTab(index) }
        addView(
            nav,
            LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(context, Theme.NAV_H)).apply {
                gravity = Gravity.BOTTOM
                val side = Ui.dp(context, Theme.MARGIN)
                setMargins(side, 0, side, Ui.dp(context, Theme.NAV_GAP))
            }
        )
        addView(onboarding, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        onboarding.visibility = View.GONE
        selectTab(0, animate = false)
        updatePowerSaver()
        updateReduceMotion()
    }

    // ------------------------------------------------------------- onboarding

    /** Shows the three-page intro over the shell. */
    fun showOnboarding() {
        onboarding.open()
        onboarding.visibility = View.VISIBLE
        onboarding.bringToFront()
    }

    fun isOnboardingVisible(): Boolean = onboarding.isVisible

    /** Skip and Start close the intro and go to Home; Back closes it in place. */
    fun finishOnboarding(goHome: Boolean = true) {
        if (!onboarding.isVisible) return
        onboarding.visibility = View.GONE
        repo.onboarded = true
        android.util.Log.i("AsciiWall", "onboard done")
        if (goHome) {
            selectTab(0, animate = false)
            home.refresh()
        }
    }

    // ------------------------------------------------------- reduce motion

    /** Reduce motion freezes both previews and logs the state when it changes. */
    fun updateReduceMotion() {
        val on = repo.reduceMotion
        home.setReduceMotion(on)
        studio.setReduceMotion(on)
        val key = if (on) "on" else "off"
        if (key != lastReduceLog) {
            lastReduceLog = key
            android.util.Log.i("AsciiWall", "reduce motion $key")
        }
    }

    // ---------------------------------------------------------- power saver

    private fun systemPowerSave(): Boolean =
        (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode ?: false

    /** True when the row is On or the system power-save mode is on. */
    fun batterySaverEffective(): Boolean = repo.batterySaver || systemPowerSave()

    /**
     * Applies the effective saver to both previews and logs one line when it
     * changes, so the log shows the cap the loop really uses.
     */
    fun updatePowerSaver() {
        val on = batterySaverEffective()
        home.setBatterySaver(on)
        studio.setBatterySaver(on)
        val cap = if (on) 10 else repo.style().fps
        val key = "${if (on) "on" else "off"} cap=$cap"
        if (key != lastSaverLog) {
            lastSaverLog = key
            android.util.Log.i("AsciiWall", "battery saver $key")
        }
    }

    // ------------------------------------------------------------------ tabs

    fun selectTab(index: Int) {
        selectTab(index, animate = true)
    }

    fun selectTab(index: Int, animate: Boolean) {
        val target = index.coerceIn(0, screens.lastIndex)
        dismissSheet()
        val previous = tabIndex
        tabIndex = target
        val canAnimate = animate && animateTabs && !still && isLaidOut
        val fadeOnly = canAnimate && repo.reduceMotion
        val motion = canAnimate && !repo.reduceMotion

        screens.forEachIndexed { i, screen ->
            when {
                i == target -> screen.visibility = View.VISIBLE
                i == previous && (motion || fadeOnly) -> fadeOut(screen)
                else -> {
                    screen.visibility = View.GONE
                    screen.alpha = 1f
                }
            }
        }
        val screen = screens[target]
        screen.onShow(true)
        // Home and Settings show live playlist and schedule lines: refresh the
        // words when the tab opens, without rebuilding the whole screen.
        if (target == 0) home.refreshPlaylistLine()
        if (target == 3) settings.refreshLive()
        if (motion) {
            screen.alpha = 0f
            screen.translationY = Ui.dp(context, Theme.RISE).toFloat()
            screen.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(Theme.TAB_MS)
                .start()
        } else if (fadeOnly) {
            // Reduce motion: a plain fade, with no rise or slide.
            screen.alpha = 0f
            screen.translationY = 0f
            screen.animate().alpha(1f).setDuration(Theme.TAB_MS).start()
        } else {
            screen.alpha = 1f
            screen.translationY = 0f
        }
        screens.forEachIndexed { i, other ->
            if (i != target && i != previous) other.onShow(false)
        }
        if (previous != target) screens[previous].onShow(false)
        nav.select(target, motion)
        if (previous != target) morphPreview(previous, target, motion)
    }

    private fun fadeOut(screen: View) {
        screen.animate().alpha(0f).setDuration(Theme.TAB_MS).withEndAction {
            screen.visibility = View.GONE
            screen.alpha = 1f
        }.start()
    }

    /**
     * The Home preview and the Studio preview are the same picture in two
     * frames, so a copy of it travels from one card to the other and fades.
     */
    private fun morphPreview(from: Int, to: Int, motion: Boolean) {
        if (!motion) return
        val a = screens[from]
        val b = screens[to]
        val sourceCard = when (from) { 0 -> home.previewCard; 2 -> studio.previewCard; else -> null }
        val targetCard = when (to) { 0 -> home.previewCard; 2 -> studio.previewCard; else -> null }
        if (sourceCard == null || targetCard == null) return
        if (sourceCard.width <= 0 || sourceCard.height <= 0) return

        val bitmap = Bitmap.createBitmap(sourceCard.width, sourceCard.height, Bitmap.Config.ARGB_8888)
        sourceCard.draw(Canvas(bitmap))

        val overlay = ImageView(context).apply {
            setImageBitmap(bitmap)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        val startX = a.x + sourceCard.x
        val startY = a.y + sourceCard.y
        addView(overlay, LayoutParams(sourceCard.width, sourceCard.height).apply {
            leftMargin = startX.toInt()
            topMargin = startY.toInt()
        })
        // Where the card will be: both previews share the page margins, so the
        // width matches and only the height and the position change.
        val endX = b.x + targetCard.x
        val endY = b.y + targetCard.y
        overlay.animate()
            .translationX(endX - startX)
            .translationY(endY - startY)
            .scaleX(targetCard.width.toFloat() / sourceCard.width)
            .scaleY(targetCard.height.toFloat() / sourceCard.height)
            .alpha(0f)
            .setDuration(Theme.SHEET_MS)
            .withEndAction { removeView(overlay) }
            .start()
    }

    val currentTab: Int get() = tabIndex

    fun screenAt(index: Int): Screen = screens[index]

    // -------------------------------------------------------------- the art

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

    fun commitStyle(next: Style, label: String) {
        val current = repo.style()
        if (next == current) return
        // Every change is undoable, including the first one and a preset.
        undoStack.add(current)
        undoLabels.add(if (undoLabel.isEmpty()) label else undoLabel)
        if (undoStack.size > historyLimit) {
            undoStack.removeAt(0)
            undoLabels.removeAt(0)
        }
        undoLabel = label
        redoStack.clear()
        redoLabels.clear()
        lastAction = ""
        applyStyle(next)
    }

    private fun applyStyle(style: Style) {
        repo.saveStyle(style)
        MiniArt.clear()
        home.applyStyle(style)
        studio.applyStyle(style)
        val motionKey = "${style.motion.key} ${style.motionIntensity}"
        if (motionKey != lastMotionLog) {
            lastMotionLog = motionKey
            android.util.Log.i("AsciiWall", "motion=${style.motion.key} intensity=${style.motionIntensity}")
        }
        updatePowerSaver()
    }

    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        val label = undoLabels.removeLastOrNull() ?: undoLabel
        redoStack.add(repo.style())
        redoLabels.add(label)
        undoLabel = label
        applyStyle(previous)
        lastAction = "UNDO ${label.uppercase()}"
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        val label = redoLabels.removeLastOrNull() ?: ""
        undoStack.add(repo.style())
        undoLabels.add(label)
        undoLabel = label
        applyStyle(next)
        lastAction = "REDO ${label.uppercase()}"
    }

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun applyPreset(preset: Preset) {
        repo.defaultPreset = preset.name
        // A preset is a change like any other, so it can be undone.
        commitStyle(preset.style, "preset " + preset.name)
    }

    fun resetAll() {
        commitStyle(Style(), "reset all")
    }

    // ---------------------------------------------------------- the playlist

    private val ticker = android.os.Handler(android.os.Looper.getMainLooper())

    private val playlistTick = object : Runnable {
        override fun run() {
            if (!repo.playlistOn) return
            Playlist.next(repo) ?: return
            MiniArt.clear()
            home.refresh()
            library.refresh()
            studio.refresh()
            settings.refreshLive()
            ticker.postDelayed(this, repo.playlistEvery * 1000L)
        }
    }

    /** Runs the playlist timer while the app is in front. */
    fun startPlaylistTicker() {
        ticker.removeCallbacks(playlistTick)
        if (repo.playlistOn) ticker.postDelayed(playlistTick, repo.playlistEvery * 1000L)
    }

    fun stopPlaylistTicker() {
        ticker.removeCallbacks(playlistTick)
    }

    /** Picks the art for the current hour and logs the line CI reads. */
    fun applySchedule(): Boolean {
        val entry = Schedule.apply(repo) ?: return false
        MiniArt.clear()
        home.refresh()
        library.refresh()
        studio.refresh()
        settings.refreshLive()
        return entry.spec.isNotEmpty()
    }

    // ------------------------------------------------------------ the sheet

    /** A bottom sheet over the whole app. The body is built by the caller. */
    fun showSheet(
        title: String,
        subtitle: String? = null,
        build: (LinearLayout) -> Unit
    ) {
        dismissSheet()
        val scrim = View(context).apply {
            setBackgroundColor(Theme.SCRIM)
            isClickable = true
            setOnClickListener { dismissSheet() }
        }
        val panel = SheetPanel(context)
        panel.background = Ui.roundTop(context, Theme.CARD, Theme.R_SHEET)

        // Grab handle: 40 x 4, 40 % muted, and the place a finger can drag.
        val handleBar = View(context).apply { setBackgroundColor(Theme.HANDLE) }
        val handle = FrameLayout(context).apply {
            isClickable = true
            addView(handleBar, FrameLayout.LayoutParams(
                Ui.dp(context, 40), Ui.dp(context, 4)
            ).apply { gravity = Gravity.CENTER })
        }
        panel.addView(handle, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 28)
        ))
        val titleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(context, 2), 0, 0)
        }
        titleRow.addView(
            Ui.text(context, title, Theme.H2, Theme.TEXT, medium = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        val closeSize = Ui.dp(context, Theme.TOUCH)
        val closeVisual = FrameLayout(context).apply {
            background = Ui.pressable(context, Theme.ACCENT, null, Theme.R_PILL)
            Ui.pressEffect(this)
            setOnClickListener { dismissSheet() }
        }
        closeVisual.addView(Ui.text(context, "✕", Theme.BODY, Theme.ON_ACCENT, medium = true).apply {
            gravity = Gravity.CENTER
        }, FrameLayout.LayoutParams(
            Ui.dp(context, 36), Ui.dp(context, 36)
        ).apply { gravity = Gravity.CENTER })
        val close = FrameLayout(context).apply {
            contentDescription = "Close"
            isClickable = true
            addView(closeVisual, FrameLayout.LayoutParams(
                Ui.dp(context, 36), Ui.dp(context, 36)
            ).apply { gravity = Gravity.CENTER })
        }
        titleRow.addView(close, LinearLayout.LayoutParams(closeSize, closeSize))
        panel.addView(titleRow)
        if (subtitle != null) {
            panel.addView(Ui.text(context, subtitle, Theme.BODY_S, Theme.MUTED).apply {
                setPadding(0, Ui.dp(context, Theme.S8), 0, 0)
            })
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, Ui.dp(context, Theme.S12), 0, Ui.dp(context, Theme.S24))
        }
        build(body)
        // The scroll clips its content, so nothing can peek above the fold.
        panel.addView(Ui.scroll(context, body), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        val wrap = FrameLayout(context).apply {
            addView(scrim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            addView(
                panel,
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.BOTTOM
                }
            )
        }
        // Keep the sheet clear of the keyboard: the panel sits at the bottom,
        // so it gets the height of the keyboard as padding while it is up.
        wrap.setOnApplyWindowInsetsListener { view, insets ->
            val ime = if (android.os.Build.VERSION.SDK_INT >= 30) {
                insets.getInsets(android.view.WindowInsets.Type.ime()).bottom
            } else {
                0
            }
            if (view.paddingBottom != ime) {
                view.setPadding(0, 0, 0, ime)
                view.requestLayout()
            }
            insets
        }
        addView(wrap, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        wrap.requestApplyInsets()
        sheet = wrap
        if (repo.reduceMotion) {
            wrap.alpha = 0f
            wrap.animate().alpha(1f).setDuration(Theme.SHEET_MS).start()
        }

        panel.setPadding(
            Ui.dp(context, Theme.S20), 0, Ui.dp(context, Theme.S20), Ui.dp(context, Theme.S8)
        )
        panel.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        )
        panel.layout(0, 0, panel.measuredWidth, panel.measuredHeight)

        // Drag on the handle: the panel follows, and lets go of the page.
        var startY = 0f
        var startRaw = 0f
        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startY = event.rawY
                    startRaw = panel.translationY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    panel.translationY = (startRaw + (event.rawY - startY)).coerceAtLeast(0f)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val gone = panel.translationY > panel.height * 0.25f
                    if (gone) {
                        panel.animate().translationY(panel.height.toFloat())
                            .setDuration(Theme.SHEET_MS / 2)
                            .withEndAction { dismissSheet() }
                            .start()
                    } else {
                        panel.animate().translationY(0f).setDuration(Theme.SHEET_MS / 2).start()
                    }
                    true
                }
                else -> false
            }
        }
    }

    fun dismissSheet() {
        sheet?.let { removeView(it) }
        sheet = null
    }

    val hasSheet: Boolean get() = sheet != null

    fun sheetBody(): LinearLayout? {
        val wrap = sheet as? FrameLayout ?: return null
        val panel = wrap.getChildAt(1) as? SheetPanel ?: return null
        val scroll = panel.getChildAt(panel.childCount - 1) as? ScrollView ?: return null
        return scroll.getChildAt(0) as? LinearLayout
    }

    /** The panel of a sheet: rounds the top corners and clips what it holds. */
    class SheetPanel(context: Context) : LinearLayout(context) {
        init {
            orientation = VERTICAL
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    val r = Ui.dp(context, Theme.R_SHEET).toFloat()
                    val path = Path().apply {
                        addRoundRect(
                            RectF(0f, 0f, view.width.toFloat(), view.height.toFloat()),
                            floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f),
                            Path.Direction.CW
                        )
                    }
                    outline.setPath(path)
                }
            }
        }

        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val ceiling = (resources.displayMetrics.heightPixels * 0.72f).toInt()
            super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(ceiling, MeasureSpec.AT_MOST))
        }
    }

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
        setBackgroundColor(Theme.SCREEN)
    }

    open fun onShow(visible: Boolean) {}
    open fun refresh() {}
}

/**
 * The floating bar: a rounded container with a tinted pill that slides under
 * the selected item.
 */
class BottomNav(context: Context, private val onPick: (Int) -> Unit) : FrameLayout(context) {

    private val names = listOf("Home", "Library", "Studio", "Settings")
    private val icons = ArrayList<NavIcon>()
    private val labels = ArrayList<TextView>()
    private val pill = View(context).apply { background = Ui.round(context, Theme.ACCENT_WASH, null, Theme.R_PILL) }
    private val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private var selected = 0

    init {
        background = Ui.round(context, Theme.CARD, Theme.HAIRLINE, Theme.R_PILL)
        addView(pill)
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        names.forEachIndexed { index, name ->
            val icon = NavIcon(context, index).apply { tint = Theme.MUTED }
            val label = Ui.text(context, name, Theme.CAPTION, Theme.MUTED, medium = true)
            val item = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                contentDescription = name
                setOnClickListener { onPick(index) }
            }
            item.addView(icon, LinearLayout.LayoutParams(
                Ui.dp(context, Theme.ICON), Ui.dp(context, Theme.ICON)
            ))
            item.addView(label, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(context, 3) })
            icons.add(icon)
            labels.add(label)
            row.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (width == 0) return
        // The pill keeps its size here; only its slide is animated.
        val itemW = width / names.size
        val inset = Ui.dp(context, Theme.S4)
        pill.layout(inset, inset, inset + itemW - 2 * inset, height - inset)
    }

    fun select(index: Int, motion: Boolean = true) {
        selected = index
        val itemW = (width / names.size).toFloat()
        val shift = index * itemW
        if (motion) {
            pill.animate().translationX(shift).setDuration(Theme.NAV_PILL_MS).start()
        } else {
            pill.translationX = shift
        }
        icons.forEachIndexed { i, icon -> icon.tint = if (i == selected) Theme.ACCENT else Theme.MUTED }
        labels.forEachIndexed { i, label ->
            label.setTextColor(if (i == selected) Theme.ACCENT else Theme.MUTED)
        }
    }

    val index: Int get() = selected
}

/** Four small line icons, drawn with a path so the app needs no image files. */
class NavIcon(context: Context, private val kind: Int) : View(context) {

    var tint: Int = Theme.MUTED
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
            0 -> {
                path.moveTo(left, h * 0.48f)
                path.lineTo(w / 2f, top)
                path.lineTo(right, h * 0.48f)
                path.moveTo(left + w * 0.08f, h * 0.46f)
                path.lineTo(left + w * 0.08f, bottom)
                path.lineTo(right - w * 0.08f, bottom)
                path.lineTo(right - w * 0.08f, h * 0.46f)
            }
            1 -> {
                val gap = w * 0.1f
                val cell = (right - left - gap) / 2f
                for (rowX in 0..1) for (col in 0..1) {
                    val x = left + col * (cell + gap)
                    val y = top + rowX * (cell + gap)
                    path.addRoundRect(
                        RectF(x, y, x + cell, y + cell),
                        w * 0.06f, w * 0.06f, Path.Direction.CW
                    )
                }
            }
            2 -> {
                val ys = floatArrayOf(h * 0.32f, h * 0.5f, h * 0.68f)
                val knobs = floatArrayOf(w * 0.62f, w * 0.38f, w * 0.56f)
                ys.forEachIndexed { i, y ->
                    path.moveTo(left, y)
                    path.lineTo(right, y)
                    path.addCircle(knobs[i], y, w * 0.07f, Path.Direction.CW)
                }
            }
            else -> {
                path.addCircle(w / 2f, h / 2f, w * 0.22f, Path.Direction.CW)
                for (i in 0 until 8) {
                    val a = Math.PI * 2 * i / 8
                    val r1 = w * 0.29f
                    val r2 = w * 0.38f
                    val cx = w / 2f
                    val cy = h / 2f
                    path.moveTo(
                        cx + (kotlin.math.cos(a) * r1).toFloat(),
                        cy + (kotlin.math.sin(a) * r1).toFloat()
                    )
                    path.lineTo(
                        cx + (kotlin.math.cos(a) * r2).toFloat(),
                        cy + (kotlin.math.sin(a) * r2).toFloat()
                    )
                }
            }
        }
        canvas.drawPath(path, paint)
    }
}

/** A menu row inside a sheet: label, quiet hint, and a chevron. */
fun menuRow(context: Context, label: String, hint: String? = null, onClick: () -> Unit): LinearLayout {
    val row = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(
            Ui.dp(context, Theme.S4), Ui.dp(context, Theme.S16),
            Ui.dp(context, Theme.S4), Ui.dp(context, Theme.S16)
        )
        isClickable = true
        background = Ui.pressable(context, android.graphics.Color.TRANSPARENT, null, Theme.R_CARD)
        setOnClickListener { onClick() }
    }
    row.addView(
        Ui.text(context, label, Theme.BODY, Theme.TEXT),
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    )
    if (hint != null) {
        row.addView(Ui.text(context, hint, Theme.CAPTION, Theme.MUTED, mono = true))
    }
    return row
}
