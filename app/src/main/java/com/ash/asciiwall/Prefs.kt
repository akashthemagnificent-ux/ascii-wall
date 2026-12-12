package com.ash.asciiwall

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import kotlin.math.max

/**
 * Small holder for everything the wallpaper needs to know.
 * Values live in one SharedPreferences file so the settings screen and the
 * wallpaper service always agree.
 */
object Prefs {
    const val FILE = "ascii_wall"
    const val KEY_ART = "art"             // "builtin:1" .. "builtin:3" or "uri:<content uri>"
    const val KEY_COLOR = "color"         // index into AsciiColor
    const val KEY_INTENSITY = "intensity" // 0 subtle, 1 balanced, 2 bold
    const val KEY_COLUMNS = "columns"     // character grid width, 90..200
    const val KEY_CONTRAST = "contrast"   // 0.6..1.8
    const val KEY_BRIGHTNESS = "bright"   // 0.7..1.4
    const val KEY_FOCUS_X = "focus_x"     // where the crop looks, 0..1
    const val KEY_FOCUS_Y = "focus_y"
    const val KEY_CLOCK = "clock"         // show the time line
    const val KEY_INK = "ink"             // ink ceiling, 0.45..1
    const val KEY_DITHER = "dither"       // dither amount, 0..1.2
    const val KEY_DETAIL = "detail"       // detail weight, 0.4..1.3
    const val KEY_SHARP = "sharp"         // sharpness, 0.3..2
    const val KEY_RAMP = "ramp"           // glyph ramp index
    const val KEY_FPS = "fps"             // frame rate cap, 0 = auto
    const val KEY_SPEED = "speed"         // GIF playback rate
    const val KEY_LIBRARY = "library"     // JSON list of imported art
    const val KEY_PRESETS = "presets"     // JSON list of user presets
    const val KEY_RECENT = "recent"       // newline list of art specs
    const val KEY_FIT = "fit"                 // 0 fill, 1 fit, 2 top
    const val KEY_SCAN_ON = "scan_on"
    const val KEY_SCAN = "scan_amount"
    const val KEY_GLOW_ON = "glow_on"
    const val KEY_GLOW = "glow_amount"
    const val KEY_VIG_ON = "vignette_on"
    const val KEY_VIG = "vignette_amount"
    const val KEY_START_ART = "start_art"
    const val KEY_DEFAULT_PRESET = "default_preset"
    const val DEFAULT_ART = "builtin:1"

    const val DEFAULT_COLUMNS = 140
    const val MIN_COLUMNS = 90
    const val MAX_COLUMNS = 200
    const val DEFAULT_CONTRAST = 1f
    const val MIN_CONTRAST = 0.6f
    const val MAX_CONTRAST = 1.8f
    const val DEFAULT_BRIGHTNESS = 1f
    const val MIN_BRIGHTNESS = 0.7f
    const val MAX_BRIGHTNESS = 1.4f
    const val DEFAULT_FOCUS_X = 0.5f
    const val DEFAULT_FOCUS_Y = 0.40f
}

enum class AsciiColor(val label: String, val rgb: Int) {
    MONO("MONO", 0xFFE8EEF4.toInt()),
    AMBER("AMBER", 0xFFFFB45A.toInt()),
    MINT("MINT", 0xFF7DF1C6.toInt()),
    PINK("PINK", 0xFFFF86BE.toInt());

    companion object {
        fun of(index: Int): AsciiColor = entries.getOrElse(index) { MONO }
    }
}

object Intensity {
    val values = floatArrayOf(0.55f, 1.0f, 1.6f)
    val labels = arrayOf("SUBTLE", "BALANCED", "BOLD")
    fun of(index: Int): Float = values[index.coerceIn(0, values.size - 1)]
    fun label(index: Int): String = labels[index.coerceIn(0, labels.size - 1)]
}

/** What the app should show: one picture, or a run of GIF frames. */
sealed class ArtSource {
    class Still(val bitmap: Bitmap) : ArtSource()
    class Anim(val frames: List<Bitmap>, val delays: IntArray, val loops: Int) : ArtSource()
}

/** The art that ships inside the APK. */
object Art {
    /** [animated] means the resource is a GIF and plays frame by frame. */
    data class BuiltIn(val name: String, val resId: Int, val animated: Boolean = false)

    val builtIn = listOf(
        BuiltIn("AFTER HOURS", R.drawable.art_1),
        BuiltIn("HOODED", R.drawable.art_2),
        BuiltIn("NIGHT SHIFT", R.drawable.art_3),
        BuiltIn("SIGNAL LOOP", R.raw.sample_loop, animated = true)
    )

    const val MAX_EDGE = 1600
    private const val MAX_FILE_BYTES = 64 * 1024 * 1024

    fun specFor(index: Int): String = "builtin:${index + 1}"

    fun indexOf(spec: String): Int =
        spec.removePrefix("builtin:").toIntOrNull()?.minus(1) ?: 0

    /** Top level entry point: a picture or an animation, or null. */
    fun loadSource(context: android.content.Context, spec: String): ArtSource? {
        return try {
            if (spec.startsWith("uri:")) {
                fromUri(context, Uri.parse(spec.removePrefix("uri:")))
            } else {
                fromBuiltIn(context, indexOf(spec))
            }
        } catch (t: Throwable) {
            null
        }
    }

    private fun fromBuiltIn(context: android.content.Context, index: Int): ArtSource? {
        val art = builtIn.getOrElse(index) { builtIn[0] }
        if (art.animated) {
            val gif = try {
                context.resources.openRawResource(art.resId).use { GifDecoder.decode(it.readBytes()) }
            } catch (_: Throwable) {
                null
            }
            if (gif != null && gif.frames.isNotEmpty()) {
                return ArtSource.Anim(gif.frames, gif.delays, gif.loops)
            }
        }
        return decodeRes(context, art.resId)?.let { ArtSource.Still(it) }
    }

    private fun fromUri(context: android.content.Context, uri: Uri): ArtSource? {
        val head = try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buf = ByteArray(16)
                val read = input.read(buf)
                if (read <= 0) ByteArray(0) else buf.copyOf(read)
            }
        } catch (_: Throwable) {
            null
        }
        if (head != null && GifDecoder.looksLikeGif(head)) {
            val bytes = readBytes(context, uri)
            val gif = if (bytes != null) GifDecoder.decode(bytes) else null
            if (gif != null && gif.frames.isNotEmpty()) {
                return ArtSource.Anim(gif.frames, gif.delays, gif.loops)
            }
        }
        return decodeUri(context, uri)?.let { ArtSource.Still(it) }
    }

    /** Whole file, up to a cap, so a huge file cannot eat the heap. */
    private fun readBytes(context: android.content.Context, uri: Uri): ByteArray? {
        return try {
            val out = java.io.ByteArrayOutputStream()
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buf = ByteArray(32 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_FILE_BYTES) return null
                    out.write(buf, 0, read)
                }
            } ?: return null
            out.toByteArray()
        } catch (_: Throwable) {
            null
        }
    }

    /** Loads whatever the setting points at as one still picture. */
    fun load(context: android.content.Context, spec: String): Bitmap? {
        return try {
            if (spec.startsWith("uri:")) {
                decodeUri(context, Uri.parse(spec.removePrefix("uri:")))
                    ?: decodeRes(context, builtIn[0].resId)
            } else {
                decodeRes(context, builtIn.getOrElse(indexOf(spec)) { builtIn[0] }.resId)
            }
        } catch (t: Throwable) {
            decodeRes(context, builtIn[0].resId)
        }
    }

    private fun decodeRes(context: android.content.Context, resId: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(context.resources, resId, opts)
        val sample = sampleFor(opts.outWidth, opts.outHeight)
        val opts2 = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeResource(context.resources, resId, opts2)
    }

    /**
     * Reads a photo for the wallpaper: EXIF rotation first, then a sensible
     * decode size. The renderer does the crop, the tone and the sharpening.
     */
    fun decodeUri(context: android.content.Context, uri: Uri): Bitmap? {
        val resolver = context.contentResolver
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        } catch (_: Throwable) {
            return null
        }
        val sample = sampleFor(opts.outWidth, opts.outHeight)
        val opts2 = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bitmap = try {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts2) }
        } catch (_: Throwable) {
            null
        } ?: return null
        val rotation = try {
            resolver.openInputStream(uri)?.use { input -> exifRotation(input) } ?: 0
        } catch (_: Throwable) {
            0
        }
        if (rotation != 0) {
            val m = Matrix().apply { postRotate(rotation.toFloat()) }
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
            if (rotated !== bitmap) bitmap.recycle()
            bitmap = rotated
        }
        return bitmap
    }

    fun exifRotation(input: java.io.InputStream): Int =
        when (ExifInterface(input).getAttributeInt(
            ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
        )) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }

    private fun sampleFor(width: Int, height: Int): Int {
        if (width <= 0 || height <= 0) return 1
        var sample = 1
        while (max(width, height) / sample > MAX_EDGE) sample *= 2
        return sample
    }
}
