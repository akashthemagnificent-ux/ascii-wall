package com.ash.asciiwall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import java.io.File
import java.io.FileOutputStream

/**
 * Share helpers: the current art rendered as a 1080x1920 PNG in the cache, and
 * the plain ASCII rows of the current grid.
 */
object Export {

    const val PNG_W = 1080
    const val PNG_H = 1920

    fun renderPng(
        context: Context,
        spec: String,
        style: Style,
        focusX: Float,
        focusY: Float
    ): Bitmap? {
        val realSpec = spec.ifEmpty { Prefs.DEFAULT_ART }
        val source = Art.load(context, realSpec) ?: return null
        val renderer = AsciiRenderer(context)
        try {
            style.applyTo(renderer)
            renderer.focusX = focusX
            renderer.focusY = focusY
            renderer.setAnimatedSource(null)
            renderer.setSource(source)
            // A frozen finished frame, so the export has no intro or motion blur.
            renderer.saverOn = true
            renderer.resetAnimation()
            renderer.skipIntro()
            val out = Bitmap.createBitmap(PNG_W, PNG_H, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(Theme.SCREEN)
            renderer.drawFrame(canvas, PNG_W, PNG_H, 3.5f)
            return out
        } catch (_: Throwable) {
            return null
        } finally {
            renderer.release()
        }
    }

    /** Writes the 1080x1920 PNG into cache/exports and returns the file. */
    fun writePng(context: Context, repo: Repo): File? {
        val bitmap = renderPng(
            context, repo.artSpec, repo.style(), repo.focusX, repo.focusY
        ) ?: return null
        return try {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val file = File(dir, "ascii-wall.png")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            file
        } catch (_: Throwable) {
            null
        } finally {
            bitmap.recycle()
        }
    }

    /** Plain text of the grid rows, one row per line. */
    fun asciiText(context: Context, repo: Repo): String {
        val spec = repo.artSpec.ifEmpty { Prefs.DEFAULT_ART }
        val source = Art.load(context, spec) ?: return ""
        val style = repo.style()
        val renderer = AsciiRenderer(context)
        try {
            style.applyTo(renderer)
            renderer.focusX = repo.focusX
            renderer.focusY = repo.focusY
            renderer.showClock = false
            renderer.setAnimatedSource(null)
            renderer.setSource(source)
            renderer.saverOn = true
            renderer.resetAnimation()
            renderer.skipIntro()
            val w = 540
            val h = 960
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            renderer.drawFrame(canvas, w, h, 3.5f)
            bmp.recycle()
            return renderer.asciiText()
        } catch (_: Throwable) {
            return ""
        } finally {
            renderer.release()
        }
    }

    fun rows(text: String): Int =
        if (text.isEmpty()) 0 else text.count { it == '\n' } + 1
}
