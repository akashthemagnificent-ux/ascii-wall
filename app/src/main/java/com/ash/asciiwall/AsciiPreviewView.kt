package com.ash.asciiwall

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.graphics.Canvas

/** Live preview of the wallpaper inside the app. Same renderer, same look. */
class AsciiPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    val renderer = AsciiRenderer(context)
    private var running = false
    private var saverOn = false
    private var reduceMotion = false

    /** True between asking for art and the frame that shows it. */
    @Volatile
    var loading = false
        private set

    private val ticker = object : Runnable {
        override fun run() {
            if (!running) return
            invalidate()
            postDelayed(this, renderer.frameDelayMs)
        }
    }

    fun start() {
        if (running) return
        running = true
        post(ticker)
    }

    fun stop() {
        running = false
        removeCallbacks(ticker)
    }

    /** Restarts the motion. The preview skips the print-in intro, so the art
     *  is visible at once instead of after two seconds of black. */
    fun restartAnimation() {
        renderer.resetAnimation()
        renderer.skipIntro()
    }

    /**
     * Applies a whole saved style and paints it at once. The ticker may be
     * stopped (the CI walkthrough stops it), so this must not rely on it: the
     * invalidate() below asks for a frame there and then.
     */
    fun showStyle(style: Style) {
        style.applyTo(renderer)
        renderer.saverOn = saverOn
        renderer.reduceMotion = reduceMotion
        restartAnimation()
        invalidate()
        // A view that is not attached yet gets its frame after the layout pass.
        post { invalidate() }
        onFrame?.invoke(frameCount)
    }

    /** Battery saver freezes motion and holds the ticker at 10 fps. */
    fun setBatterySaver(on: Boolean) {
        if (saverOn == on) return
        saverOn = on
        renderer.saverOn = on
        invalidate()
        post { invalidate() }
    }

    /** Reduce motion freezes the preview on the same pixels. */
    fun setReduceMotion(on: Boolean) {
        if (reduceMotion == on) return
        reduceMotion = on
        renderer.reduceMotion = on
        invalidate()
        post { invalidate() }
    }

    fun loadArt(spec: String, focusX: Float, focusY: Float) {
        loading = true
        Thread {
            val source = Art.loadSource(context, spec)
                ?: Art.loadSource(context, Prefs.DEFAULT_ART)
            post {
                loading = false
                show(source, focusX, focusY)
                if (source != null) {
                    renderer.resetAnimation()
                    renderer.skipIntro()
                    invalidate()
                }
            }
        }.start()
    }

    /** Shows a photo straight away, before it is accepted. */
    fun showImage(bitmap: Bitmap, focusX: Float, focusY: Float) {
        show(ArtSource.Still(bitmap), focusX, focusY)
    }

    /** Shows a whole GIF straight away, before it is accepted. */
    fun showAnimation(frames: List<Bitmap>, delays: IntArray, focusX: Float, focusY: Float) {
        show(ArtSource.Anim(frames, delays, 0), focusX, focusY)
    }

    private fun show(source: ArtSource?, focusX: Float, focusY: Float) {
        if (source == null) return
        renderer.focusX = focusX
        renderer.focusY = focusY
        when (source) {
            is ArtSource.Still -> {
                renderer.setAnimatedSource(null)
                renderer.setSource(source.bitmap)
            }
            is ArtSource.Anim -> {
                renderer.setSource(null)
                renderer.setAnimatedSource(source.frames, source.delays)
            }
        }
        renderer.resetAnimation()
        renderer.skipIntro()
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // The current tab starts its preview in onShow(true); this must not
        // start a hidden preview or break the still mode of the walkthrough.
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    /** How many frames this preview has drawn since the app started. */
    var frameCount: Int = 0
        private set

    /** True while the ticker is posting frames. */
    fun isRunning(): Boolean = running

    /** Told every so often, so a caption can follow the frame number. */
    var onFrame: ((Int) -> Unit)? = null

    fun frameLabel(): String = java.util.Locale.US.let { String.format(it, "%04d", frameCount) }

    private var fpsStart = 0L
    private var fpsFrames = 0

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        renderer.render(canvas, width, height, now)
        frameCount++
        if (frameCount % 15 == 0) onFrame?.invoke(frameCount)
        // One line every three seconds, so the frame rate can be measured on a
        // phone without guessing.
        if (fpsStart == 0L) fpsStart = now
        fpsFrames++
        val span = now - fpsStart
        if (span >= 3000) {
            val fps = fpsFrames * 1000f / span
            android.util.Log.i(
                "AsciiWall",
                String.format(java.util.Locale.US, "preview fps=%.1f cap=%d", fps, renderer.effectiveFpsCap)
            )
            fpsStart = now
            fpsFrames = 0
        }
    }
}
