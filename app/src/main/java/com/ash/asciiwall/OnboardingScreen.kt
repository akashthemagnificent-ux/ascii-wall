package com.ash.asciiwall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * First-launch intro: three short pages, each with a built-in art visual,
 * accent dots, Skip on pages 1-2, Next on 1-2 and Start on page 3.
 */
class OnboardingScreen(context: Context, private val host: AppShell) : LinearLayout(context) {

    private val titles = listOf(
        "Your photos, as live ASCII art.",
        "Studio: fit, colour, glyphs, effects, motion.",
        "Set it as your live wallpaper. It runs on your home and lock screen."
    )
    private val lines = listOf(
        "Built-in art and your own photos, drawn in glyphs that move on your screen.",
        "Every look is live on the preview before you set it.",
        "Change the look any time in Studio. The wallpaper follows your prefs."
    )
    private val specs = listOf(
        Art.specFor(0),
        Art.specFor(1),
        Art.specFor(2)
    )
    private val names = Art.builtIn.take(3).map { it.name }

    private val visual = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
    }
    private val dots = ArrayList<View>()
    private val dotsRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
    }
    private val title = Ui.text(context, titles[0], 30f, Theme.TEXT, bold = true).apply {
        gravity = Gravity.CENTER
    }
    private val line = Ui.text(context, lines[0], Theme.BODY_S, Theme.MUTED).apply {
        gravity = Gravity.CENTER
    }
    private val skip = Ui.text(context, "Skip", Theme.BODY_S, Theme.MUTED, medium = true).apply {
        gravity = Gravity.CENTER
        contentDescription = "Skip intro"
        isClickable = true
        background = Ui.pressable(context, android.graphics.Color.TRANSPARENT, null, Theme.R_PILL)
        setPadding(Ui.dp(context, Theme.S16), 0, Ui.dp(context, Theme.S16), 0)
        setOnClickListener { host.finishOnboarding() }
    }
    private val next = Ui.primaryButton(context, "Next") {
        if (current < 2) showPage(current + 1) else host.finishOnboarding()
    }
    private val titleWrap = FrameLayout(context)
    private val cached = arrayOfNulls<Bitmap>(3)
    private var current = 0

    val isVisible: Boolean get() = visibility == View.VISIBLE

    init {
        orientation = VERTICAL
        background = Ui.round(context, Theme.SCREEN, null, 0)
        setPadding(
            Ui.dp(context, Theme.MARGIN), Ui.dp(context, Theme.S24),
            Ui.dp(context, Theme.MARGIN), Ui.dp(context, Theme.S24)
        )

        val top = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(Ui.text(context, "ASCII WALL", Theme.CAPTION, Theme.ACCENT, mono = true, spacing = Theme.EYEBROW_TRACK), LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        ))
        top.addView(skip, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(context, Theme.TOUCH)
        ))
        addView(top, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, Theme.TOUCH)
        ))

        val artCard = FrameLayout(context).apply {
            background = Ui.round(context, Theme.CARD, Theme.HAIRLINE, Theme.R_CARD)
            clipToOutline = true
            outlineProvider = Ui.RoundOutline(Ui.dp(context, Theme.R_CARD).toFloat())
            setPadding(
                Ui.dp(context, Theme.S16), Ui.dp(context, Theme.S16),
                Ui.dp(context, Theme.S16), Ui.dp(context, Theme.S16)
            )
        }
        artCard.addView(visual, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        addView(artCard, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ).apply { topMargin = Ui.dp(context, Theme.S24) })

        dotsRow.setPadding(0, Ui.dp(context, Theme.S20), 0, Ui.dp(context, Theme.S12))
        repeat(3) {
            val dot = View(context)
            dots.add(dot)
            dotsRow.addView(dot, LinearLayout.LayoutParams(Ui.dp(context, 8), Ui.dp(context, 8)).apply {
                leftMargin = Ui.dp(context, Theme.S4)
                rightMargin = Ui.dp(context, Theme.S4)
            })
        }
        addView(dotsRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        titleWrap.addView(title, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        addView(titleWrap, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        addView(line, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(context, Theme.S12) })
        addView(next, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, Theme.BTN_H)
        ).apply { topMargin = Ui.dp(context, Theme.S24) })

        next.contentDescription = "Next onboarding page"
        showPage(0)
    }

    /** Opens the intro at page 0 and logs the page. */
    fun open() {
        current = 0
        showPage(0, forceLog = true)
    }

    private fun showPage(index: Int, forceLog: Boolean = false) {
        val changed = index != current || forceLog
        current = index.coerceIn(0, 2)
        val p = current
        title.text = titles[p]
        line.text = lines[p]
        val art = cached[p] ?: renderArt(p).also { cached[p] = it }
        if (art != null) visual.setImageBitmap(art) else visual.setImageDrawable(null)
        visual.contentDescription = "Onboarding art ${p + 1}, ${names[p]}"
        dots.forEachIndexed { i, dot ->
            val on = i == p
            dot.background = Ui.round(
                context,
                if (on) Theme.ACCENT else Theme.HAIRLINE,
                null,
                Theme.R_PILL
            )
            val lp = dot.layoutParams as LinearLayout.LayoutParams
            lp.width = Ui.dp(context, if (on) 24 else 8)
            lp.height = Ui.dp(context, 8)
            dot.layoutParams = lp
        }
        skip.visibility = if (p < 2) View.VISIBLE else View.INVISIBLE
        next.text = if (p < 2) "Next" else "Start"
        next.contentDescription = if (p < 2) "Next onboarding page" else "Start onboarding"
        if (changed) {
            android.util.Log.i("AsciiWall", "onboard page=${p + 1}")
        }
    }

    private fun renderArt(index: Int): Bitmap? {
        val source = Art.load(context, specs[index]) ?: return null
        val w = Ui.dp(context, 280).coerceAtLeast(240)
        val h = Ui.dp(context, 280).coerceAtLeast(240)
        val renderer = AsciiRenderer(context)
        try {
            val style = Style(columns = 44, clock = false)
            style.applyTo(renderer)
            renderer.columns = 44
            renderer.color = Theme.ACCENT
            renderer.focusX = Prefs.DEFAULT_FOCUS_X
            renderer.focusY = Prefs.DEFAULT_FOCUS_Y
            renderer.setAnimatedSource(null)
            renderer.setSource(source)
            renderer.saverOn = true
            renderer.resetAnimation()
            renderer.skipIntro()
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(Theme.SCREEN)
            renderer.drawFrame(canvas, w, h, 3.5f)
            return bmp
        } catch (_: Throwable) {
            return null
        } finally {
            renderer.release()
        }
    }
}
