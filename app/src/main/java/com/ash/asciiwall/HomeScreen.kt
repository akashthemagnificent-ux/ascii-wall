package com.ash.asciiwall

import android.content.Context
import android.graphics.Bitmap
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Home: the wallpaper in a hero card, one clear action under it, and the strip
 * of art the user can wear. The card holds the live badge, the art name and the
 * readout, so nothing overlaps the picture.
 */
class HomeScreen(context: Context, host: AppShell) : Screen(context, host) {

    val preview = AsciiPreviewView(context)

    /** The rounded hero card, also used as the source of the preview morph. */
    val previewCard = Ui.card(context, Theme.CARD, Theme.R_HERO)
    private val artFrame = Ui.artFrame(context, Theme.R_HERO_ART, Theme.ART_INSET)
    private val livePill = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = Ui.round(context, Theme.RAISED, Theme.HAIRLINE, Theme.R_PILL)
        setPadding(
            Ui.dp(context, Theme.S12), Ui.dp(context, Theme.S8),
            Ui.dp(context, Theme.S12), Ui.dp(context, Theme.S8)
        )
    }
    private val nameLabel = Ui.text(context, "", Theme.BODY_S, Theme.TEXT, mono = true).apply {
        contentDescription = "Current art"
    }
    private val playlistLine = Ui.text(
        context, "", Theme.CAPTION, Theme.ACCENT, mono = true, spacing = Theme.TRACK
    ).apply {
        gravity = Gravity.CENTER
        visibility = View.GONE
        contentDescription = "Playlist live"
    }
    private val readout = Ui.text(context, "", Theme.CAPTION, Theme.MUTED, mono = true, spacing = Theme.TRACK)
    private val emptyCard = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        visibility = View.GONE
        background = Ui.round(context, Theme.CARD, null, Theme.R_HERO_ART)
    }
    private val primary = Ui.primaryButton(context, "Set as wallpaper") {
        host.onSetWallpaper?.invoke()
    }
    private val countLabel = Ui.muted(context, "", Theme.CAPTION)
    private val strip = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private var loadedSpec = ""

    init {
        val page = Ui.page(context)
        addView(page, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        page.addView(Ui.header(context, "Home"), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(context, Theme.S4) })

        // ---- the hero card
        artFrame.addView(preview, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        buildEmptyState()
        artFrame.addView(emptyCard, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        // The art stops above the name row, so no label ever sits on the picture.
        previewCard.addView(artFrame, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ).apply {
            val inset = Ui.dp(context, Theme.ART_INSET)
            setMargins(inset, inset, inset, Ui.dp(context, 48))
        })

        // Live badge, inside the card at the top left.
        val dot = View(context).apply { background = Ui.round(context, Theme.ACCENT, null, Theme.R_PILL) }
        livePill.addView(dot, LinearLayout.LayoutParams(
            Ui.dp(context, 8), Ui.dp(context, 8)
        ))
        livePill.addView(Ui.text(context, "LIVE", Theme.CAPTION, Theme.ACCENT, mono = true, spacing = Theme.TRACK).apply {
            setPadding(Ui.dp(context, Theme.S8), 0, 0, 0)
        })
        previewCard.addView(livePill, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            setMargins(
                Ui.dp(context, Theme.ART_INSET + Theme.S8), Ui.dp(context, Theme.ART_INSET + Theme.S8),
                0, 0
            )
        })

        // Art name bottom left, readout bottom right.
        val foot = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        foot.addView(nameLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        foot.addView(readout)
        previewCard.addView(foot, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 48)
        ).apply {
            gravity = Gravity.BOTTOM
            setMargins(
                Ui.dp(context, Theme.ART_INSET + Theme.S8), 0,
                Ui.dp(context, Theme.ART_INSET + Theme.S8), 0
            )
        })

        page.addView(previewCard, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ).apply { topMargin = Ui.dp(context, Theme.S16) })

        // ---- the one action
        page.addView(primary, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, Theme.BTN_H)
        ).apply { topMargin = Ui.dp(context, Theme.S16) })

        // The live playlist line sits under the action while the playlist runs.
        page.addView(playlistLine, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(context, Theme.S12) })

        // ---- your art
        val artHead = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(context, Theme.S20), 0, Ui.dp(context, Theme.S12))
        }
        artHead.addView(Ui.caption(context, "YOUR ART"), LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        ))
        artHead.addView(countLabel)
        page.addView(artHead)

        page.addView(Ui.hScroll(context, strip), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, Theme.TILE_H)
        ).apply { bottomMargin = Ui.dp(context, Theme.S24) })

        preview.renderer.showClock = repo.style().clock
        refresh()
    }

    private val repo get() = host.repo

    private fun buildEmptyState() {
        emptyCard.addView(Ui.text(
            context, "NO ART YET", Theme.CAPTION, Theme.ACCENT,
            mono = true, spacing = Theme.TRACK
        ).apply { gravity = Gravity.CENTER })
        emptyCard.addView(Ui.text(
            context, "Pick a sample to start.\nYou can change it later.", Theme.BODY_S, Theme.MUTED
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(context, Theme.S12), 0, Ui.dp(context, Theme.S20))
        })
        val start = Ui.primaryButton(context, "Start with a sample") {
            val first = Art.builtIn[0]
            host.repo.ensureInLibrary(Art.specFor(0), first.name, "SAMPLE")
            host.setArt(Art.specFor(0))
            host.library.refresh()
            refresh()
        }
        emptyCard.addView(start, LinearLayout.LayoutParams(
            Ui.dp(context, 220), Ui.dp(context, 50)
        ))
    }

    /** Battery saver freezes the Home preview and holds it at 10 fps. */
    fun setBatterySaver(on: Boolean) {
        preview.setBatterySaver(on)
    }

    /** Style only: no strip rebuild, so a slider drag stays smooth. */
    fun applyStyle(style: Style) {
        preview.showStyle(style)
        refreshStatus(style)
    }

    fun refreshStatus(style: Style = repo.style()) {
        val spec = repo.artSpec
        if (spec.isEmpty()) {
            nameLabel.text = ""
            readout.text = ""
            return
        }
        val preset = repo.defaultPreset.ifEmpty { "Original" }.uppercase()
        nameLabel.text = repo.artName(spec)
        readout.text = "$preset · ${style.fps} FPS"
    }

    override fun refresh() {
        val spec = repo.artSpec
        val style = repo.style()
        preview.showStyle(style)
        preview.renderer.showClock = style.clock

        val empty = spec.isEmpty()
        emptyCard.visibility = if (empty) View.VISIBLE else View.GONE
        preview.visibility = if (empty) View.GONE else View.VISIBLE
        livePill.visibility = if (empty) View.GONE else View.VISIBLE
        primary.isEnabled = !empty
        primary.alpha = if (empty) 0.4f else 1f
        primary.background = Ui.pressable(
            context, if (empty) Theme.RAISED else Theme.ACCENT, null, Theme.R_PILL
        )
        primary.setTextColor(if (empty) Theme.MUTED else Theme.ON_ACCENT)

        if (!empty && spec != loadedSpec) {
            loadedSpec = spec
            preview.loadArt(spec, repo.focusX, repo.focusY)
        }
        refreshStatus(style)
        refreshPlaylistLine()
        buildStrip()
    }

    /** The small line that shows the playlist is running, and where it is. */
    fun refreshPlaylistLine() {
        if (!repo.playlistOn) {
            playlistLine.visibility = View.GONE
            return
        }
        val last = repo.entryById(repo.playlistLast)
        playlistLine.text = "PLAYLIST · STEP ${repo.playlistStep} · ${last?.name ?: "READY"}"
        playlistLine.visibility = View.VISIBLE
    }

    private fun buildStrip() {
        strip.removeAllViews()
        // The strip follows the Library order, so Reorder and Pin show here too.
        val specs = repo.ordered().map { it.spec }.distinct().take(6)
        specs.forEach { spec -> strip.addView(tile(spec)) }
        // A trailing card that opens the add sheet, as in the design.
        strip.addView(addTile())
        // The same list the Library Art tab shows, so the two counts agree.
        countLabel.text = "${repo.allEntries().size} items"
    }

    private fun tile(spec: String): View {
        val artW = Ui.dp(context, Theme.TILE_W) - 2 * Ui.dp(context, Theme.ART_INSET)
        val artH = Ui.dp(context, 64)
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.round(context, Theme.CARD, Theme.HAIRLINE, Theme.R_CARD)
            isClickable = true
            setPadding(
                Ui.dp(context, Theme.ART_INSET), Ui.dp(context, Theme.ART_INSET),
                Ui.dp(context, Theme.ART_INSET), Ui.dp(context, Theme.ART_INSET)
            )
            setOnClickListener {
                host.setArt(spec)
                host.selectTab(0)
            }
            Ui.pressEffect(this)
        }
        val art = FrameLayout(context).apply {
            background = Ui.round(context, Theme.SCREEN, null, Theme.R_ART)
            clipToOutline = true
            outlineProvider = Ui.RoundOutline(Ui.dp(context, Theme.R_ART).toFloat())
        }
        val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        art.addView(image, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        box.addView(art, LinearLayout.LayoutParams(artW, artH))
        val on = spec == repo.artSpec
        box.addView(
            Ui.text(
                context, repo.artName(spec), 10f,
                if (on) Theme.ACCENT else Theme.TEXT, mono = true
            ).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, Ui.dp(context, Theme.S8), 0, 0)
            }
        )
        paintMini(image, spec, artW, artH)
        box.layoutParams = LinearLayout.LayoutParams(
            Ui.dp(context, Theme.TILE_W), Ui.dp(context, Theme.TILE_H)
        ).apply { rightMargin = Ui.dp(context, Theme.S12) }
        return box
    }

    private fun addTile(): View {
        val box = FrameLayout(context).apply {
            background = Ui.round(context, Theme.CARD, Theme.HAIRLINE, Theme.R_CARD)
            contentDescription = "Add art"
            isClickable = true
            setOnClickListener {
                host.selectTab(1)
                host.library.openAddSheet()
            }
            Ui.pressEffect(this)
        }
        box.addView(Ui.text(context, "+", 26f, Theme.ACCENT, medium = true).apply {
            gravity = Gravity.CENTER
        }, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        box.layoutParams = LinearLayout.LayoutParams(
            Ui.dp(context, Theme.TILE_W), Ui.dp(context, Theme.TILE_H)
        )
        return box
    }

    private fun paintMini(image: ImageView, spec: String, w: Int, h: Int) {
        val style = repo.style()
        val columns = (w / 11).coerceIn(20, 40)
        val bmp: Bitmap? = MiniArt.render(context, spec, w, h, AsciiColor.of(style.colour).rgb, columns)
        if (bmp != null) image.setImageBitmap(bmp) else image.setImageBitmap(Art.load(context, spec))
    }

    // ---- small hooks for the screenshot tests --------------------------

    fun statusText(): String {
        val spec = repo.artSpec
        if (spec.isEmpty()) return ""
        val preset = repo.defaultPreset.ifEmpty { "Original" }.uppercase()
        return "$preset · ${repo.artName(spec).uppercase()} · ${repo.style().fps} FPS"
    }

    fun stripCount(): Int = strip.childCount - 1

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
