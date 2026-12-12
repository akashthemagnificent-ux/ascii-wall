package com.ash.asciiwall

import android.content.Context
import android.graphics.Bitmap
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Home: the whole wallpaper, live, with one clear action under it and a strip
 * of recent art. The preview gets every pixel between the title and the strip,
 * so what the user sees is what the phone will show.
 */
class HomeScreen(context: Context, host: AppShell) : Screen(context, host) {

    val preview = AsciiPreviewView(context)

    private val previewCard = Ui.card(context)
    private val emptyCard = LinearLayout(context).apply {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        visibility = View.GONE
        setBackgroundColor(Ui.SURFACE)
    }
    private val status = Ui.text(context, "", 10.5f, Ui.DIM, mono = true, spacing = 0.08f)
    private val liveDot = View(context).apply {
        background = Ui.round(context, Ui.LIME, null, 4)
    }
    private val primary = Ui.primaryButton(context, "Set as wallpaper") {
        host.onSetWallpaper?.invoke()
    }
    private val strip = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private var loadedSpec = ""

    init {
        val page = Ui.page(context)
        addView(page, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // ---- title row
        val head = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(
            Ui.text(context, "ASCII WALL", 15f, Ui.TEXT, mono = true, spacing = 0.22f),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        val live = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        live.addView(liveDot, LinearLayout.LayoutParams(Ui.dp(context, 8), Ui.dp(context, 8)))
        live.addView(Ui.text(context, "LIVE", 10f, Ui.LIME, mono = true, spacing = 0.16f).apply {
            setPadding(Ui.dp(context, 6), 0, 0, 0)
        })
        head.addView(live)
        page.addView(head, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        // ---- the wallpaper itself
        previewCard.setPadding(Ui.dp(context, 1), Ui.dp(context, 1), Ui.dp(context, 1), Ui.dp(context, 1))
        previewCard.addView(preview, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        buildEmptyState()
        previewCard.addView(emptyCard, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        page.addView(previewCard, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ).apply { topMargin = Ui.dp(context, 14) })

        // ---- status line
        page.addView(status, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(context, 10) })

        // ---- the one action
        page.addView(primary, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 54)
        ).apply { topMargin = Ui.dp(context, 10) })

        // ---- recent art
        val recentHead = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(context, 20), 0, Ui.dp(context, 8))
        }
        recentHead.addView(
            Ui.caption(context, "RECENT"),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        recentHead.addView(Ui.linkButton(context, "LIBRARY") { host.selectTab(1) })
        page.addView(recentHead)

        val scroller = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            addView(strip, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        page.addView(scroller, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 112)
        ))

        preview.renderer.showClock = repo.style().clock
        refresh()
    }

    private val repo get() = host.repo

    private fun buildEmptyState() {
        emptyCard.addView(Ui.text(context, "NO ART YET", 13f, Ui.LIME, mono = true, spacing = 0.18f))
        emptyCard.addView(Ui.text(
            context, "Pick a sample to start.\nYou can change it later.", 13f, Ui.DIM
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(context, 10), 0, Ui.dp(context, 20))
        })
        val start = Ui.primaryButton(context, "Start with a sample") {
            val first = Art.builtIn[0]
            // The sample also goes into the Library, so it is not invisible
            // there after it was chosen on Home.
            host.repo.ensureInLibrary(Art.specFor(0), first.name, "SAMPLE")
            host.setArt(Art.specFor(0))
            host.library.refresh()
            refresh()
        }
        val wrap = FrameLayout(context)
        wrap.addView(start, FrameLayout.LayoutParams(Ui.dp(context, 220), Ui.dp(context, 50)).apply {
            gravity = Gravity.CENTER
        })
        emptyCard.addView(wrap, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
    }

    /** Style only: no strip rebuild, so a slider drag stays smooth. */
    fun applyStyle(style: Style) {
        style.applyTo(preview.renderer)
        preview.restartAnimation()
        refreshStatus(style)
    }

    fun refreshStatus(style: Style = repo.style()) {
        val spec = repo.artSpec
        status.text = if (spec.isEmpty()) {
            "NO PRESET · NO ART"
        } else {
            val preset = repo.defaultPreset.ifEmpty { "Original" }.uppercase()
            "$preset · ${repo.artName(spec).uppercase()} · ${style.fps} FPS"
        }
    }

    override fun refresh() {
        val spec = repo.artSpec
        val style = repo.style()
        style.applyTo(preview.renderer)
        preview.renderer.showClock = style.clock
        preview.restartAnimation()

        val empty = spec.isEmpty()
        emptyCard.visibility = if (empty) View.VISIBLE else View.GONE
        preview.visibility = if (empty) View.GONE else View.VISIBLE
        primary.alpha = if (empty) 0.35f else 1f
        primary.isEnabled = !empty
        primary.setTextColor(if (empty) Ui.DIM else Ui.ON_LIME)

        if (!empty && spec != loadedSpec) {
            loadedSpec = spec
            preview.loadArt(spec, repo.focusX, repo.focusY)
        }
        refreshStatus(style)
        buildStrip()
    }

    private fun buildStrip() {
        strip.removeAllViews()
        val specs = (repo.recents() + Art.builtIn.indices.map { Art.specFor(it) })
            .distinct()
            .take(4)
        // Four cards fit the page exactly, so no name is ever cut in half.
        val gap = Ui.dp(context, 10)
        val usable = resources.displayMetrics.widthPixels - Ui.dp(context, 40) - gap * 3
        val cardW = usable / 4
        val cardH = Ui.dp(context, 112)
        specs.forEachIndexed { index, spec ->
            strip.addView(card(spec, cardW, cardH), LinearLayout.LayoutParams(cardW, cardH).apply {
                rightMargin = if (index == specs.lastIndex) 0 else gap
            })
        }
    }

    private fun card(spec: String, cardW: Int, cardH: Int): View {
        val holder = FrameLayout(context)
        val on = spec == repo.artSpec
        holder.background = Ui.round(
            context,
            if (on) Ui.SURFACE_HI else Ui.SURFACE,
            if (on) Ui.LIME else Ui.LINE,
            14
        )
        holder.clipToOutline = true
        holder.outlineProvider = Ui.RoundOutline(Ui.dp(context, 14).toFloat())
        val image = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = if (on) 1f else 0.82f
        }
        holder.addView(image, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        val name = Ui.text(context, repo.artName(spec), 8.5f, if (on) Ui.LIME else Ui.TEXT, mono = true)
            .apply {
                gravity = Gravity.CENTER
                setPadding(0, Ui.dp(context, 3), 0, Ui.dp(context, 4))
                setBackgroundColor(0xCC07070A.toInt())
            }
        holder.addView(name, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { gravity = Gravity.BOTTOM })
        paintMini(image, spec, cardW, cardH)
        holder.setOnClickListener {
            host.setArt(spec)
            host.selectTab(0)
        }
        return holder
    }

    private fun paintMini(image: ImageView, spec: String, w: Int, h: Int) {
        val style = repo.style()
        val columns = (w / 11).coerceIn(20, 40)
        val bmp: Bitmap? = MiniArt.render(context, spec, w, h, AsciiColor.of(style.colour).rgb, columns)
        if (bmp != null) {
            image.setImageBitmap(bmp)
        } else {
            image.setImageBitmap(Art.load(context, spec))
        }
    }

    // ---- small hooks for the screenshot tests --------------------------

    fun statusText(): String = status.text.toString()

    fun stripCount(): Int = strip.childCount

    fun isEmptyState(): Boolean = emptyCard.visibility == View.VISIBLE

    override fun onShow(visible: Boolean) {
        if (visible) {
            if (!host.still) preview.start()
            preview.restartAnimation()
        } else {
            preview.stop()
        }
    }
}
