package com.ash.asciiwall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * The Playlist: every [Repo.playlistEvery] seconds the wallpaper takes the
 * next item. It writes the art pref, so the app and the wallpaper service
 * agree, and it logs one line per change that CI can read.
 */
object Playlist {
    fun next(repo: Repo, rnd: java.util.Random = java.util.Random()): LibraryEntry? {
        val items = repo.ordered()
        if (items.isEmpty()) return null
        val last = repo.playlistLast
        val entry = if (repo.playlistMode == "order") {
            val i = items.indexOfFirst { it.id == last }
            items[(i + 1) % items.size]
        } else {
            val pool = items.filter { it.id != last }.ifEmpty { items }
            pool[rnd.nextInt(pool.size)]
        }
        val step = repo.playlistStep + 1
        repo.playlistStep = step
        repo.playlistLast = entry.id
        repo.artSpec = entry.spec
        android.util.Log.i(
            "AsciiWall", "playlist step=$step item=${entry.id} name=${entry.name}"
        )
        return entry
    }

    fun label(every: Int): String = when (every) {
        15 -> "15 s"
        30 -> "30 s"
        60 -> "1 min"
        300 -> "5 min"
        1800 -> "30 min"
        else -> "$every s"
    }
}

/** Which art the schedule shows for an hour of the day. */
object Schedule {
    fun hourNow(repo: Repo): Int {
        val over = repo.debugHour
        if (over in 0..23) return over
        return java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    }

    fun isDay(repo: Repo, hour: Int): Boolean {
        val start = repo.schedDayStart
        val end = repo.schedDayEnd
        return if (start <= end) hour >= start && hour < end else hour >= start || hour < end
    }

    fun artFor(repo: Repo, hour: Int): LibraryEntry? {
        val spec = if (isDay(repo, hour)) repo.schedDayArt else repo.schedNightArt
        return repo.entryForSpec(spec) ?: repo.ordered().firstOrNull()
    }

    /** Picks the art for the hour, sets it and logs the line CI reads. */
    fun apply(repo: Repo, hour: Int = hourNow(repo)): LibraryEntry? {
        if (!repo.schedOn) return null
        val entry = artFor(repo, hour) ?: return null
        if (repo.artSpec != entry.spec) repo.artSpec = entry.spec
        android.util.Log.i("AsciiWall", "schedule hour=$hour item=${entry.id}")
        return entry
    }

    fun range(start: Int, end: Int): String =
        String.format(java.util.Locale.US, "%02d:00 – %02d:00", start, end)
}

/**
 * Small ASCII renders for the cards and the grid. One renderer is reused, and
 * finished bitmaps are kept in a small cache, so scrolling does not repeat work.
 */
object MiniArt {

    private val cache = object : LinkedHashMap<String, Bitmap>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean =
            size > 48
    }

    private var renderer: AsciiRenderer? = null

    @Synchronized
    fun clear() {
        cache.clear()
    }

    fun render(
        context: Context,
        spec: String,
        width: Int,
        height: Int,
        colour: Int,
        columns: Int
    ): Bitmap? = renderStyled(
        context, spec, width, height,
        Style(columns = columns, colour = AsciiColor.entries.indexOfFirst { it.rgb == colour }
            .coerceAtLeast(0)),
        columns
    )

    /** The finished render, if it is already in the cache. Never draws. */
    @Synchronized
    fun cached(
        spec: String,
        width: Int,
        height: Int,
        colour: Int,
        columns: Int
    ): Bitmap? {
        val style = Style(
            columns = columns,
            colour = AsciiColor.entries.indexOfFirst { it.rgb == colour }.coerceAtLeast(0)
        )
        return cache["$spec|$width x$height|${style.hashCode()}|$columns"]
    }

    /** The same render, with a whole saved style: fit, ramp and effects too. */
    @Synchronized
    fun renderStyled(
        context: Context,
        spec: String,
        width: Int,
        height: Int,
        style: Style,
        columns: Int
    ): Bitmap? {
        if (width <= 0 || height <= 0 || spec.isEmpty()) return null
        val key = "$spec|$width x$height|${style.hashCode()}|$columns"
        cache[key]?.let { return it }
        val source = Art.loadSource(context, spec) ?: return null
        val r = renderer ?: AsciiRenderer(context).also { renderer = it }
        style.applyTo(r)
        r.columns = columns
        r.focusX = Prefs.DEFAULT_FOCUS_X
        r.focusY = Prefs.DEFAULT_FOCUS_Y
        r.showClock = false
        when (source) {
            is ArtSource.Still -> {
                r.setAnimatedSource(null)
                r.setSource(source.bitmap)
            }
            is ArtSource.Anim -> {
                r.setSource(null)
                r.setAnimatedSource(source.frames, source.delays)
            }
        }
        r.resetAnimation()
        r.skipIntro()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Theme.SCREEN)
        r.drawFrame(canvas, width, height, 6f)
        cache[key] = bitmap
        return bitmap
    }
}

/** One JSON file with every setting, for the Backup section. */
object Backup {

    fun export(repo: Repo): String {
        val o = JSONObject()
        o.put("app", "ascii-wall")
        o.put("version", 2)
        o.put("art", repo.artSpec)
        o.put("focusX", repo.focusX.toDouble())
        o.put("focusY", repo.focusY.toDouble())
        o.put("style", repo.style().toJson())
        o.put("startArt", repo.startArt)
        o.put("defaultPreset", repo.defaultPreset)
        val presets = JSONArray()
        repo.userPresets().forEach {
            presets.put(JSONObject().put("name", it.name).put("style", it.style.toJson()))
        }
        o.put("presets", presets)
        return o.toString(2)
    }

    /** Returns null on success, or a short reason for the failure. */
    fun import(repo: Repo, json: String): String? {
        val o = try {
            JSONObject(json)
        } catch (_: Throwable) {
            return "That file is not an ASCII Wall backup."
        }
        if (o.optString("app") != "ascii-wall") return "That file is not an ASCII Wall backup."
        return try {
            val style = o.optJSONObject("style")
            if (style != null) repo.saveStyle(Style.fromJson(style, repo.style()))
            val art = o.optString("art", "")
            if (art.isNotEmpty()) repo.artSpec = art
            repo.focusX = o.optDouble("focusX", repo.focusX.toDouble()).toFloat()
            repo.focusY = o.optDouble("focusY", repo.focusY.toDouble()).toFloat()
            repo.startArt = o.optString("startArt", repo.startArt)
            repo.defaultPreset = o.optString("defaultPreset", repo.defaultPreset)
            val presets = o.optJSONArray("presets")
            if (presets != null) {
                val list = (0 until presets.length()).mapNotNull { i ->
                    try {
                        val p = presets.getJSONObject(i)
                        Preset(p.getString("name"), Style.fromJson(p.getJSONObject("style")))
                    } catch (_: Throwable) {
                        null
                    }
                }
                repo.saveUserPresets(list)
            }
            null
        } catch (_: Throwable) {
            "That backup file could not be read."
        }
    }
}

/** The import limits, in one place, so the message and the check agree. */
object Limits {
    const val MAX_FRAMES = 120
    const val MAX_FILE_BYTES = 64L * 1024 * 1024
    const val MAX_LONG_EDGE = 512
    const val MAX_MEMORY_BYTES = 24L * 1024 * 1024

    fun mb(bytes: Long): String = String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576f)

    /**
     * Checks a file before it is read. Returns null when it can be used, or a
     * sentence for the user when it cannot.
     */
    fun check(context: Context, uri: Uri): String? {
        val size = try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        } catch (_: Throwable) {
            -1L
        }
        if (size > MAX_FILE_BYTES) {
            return "That file is ${mb(size)}. The limit is ${mb(MAX_FILE_BYTES)}."
        }
        return null
    }
}

/**
 * Copies a shared or picked picture into app-private storage. A share or VIEW
 * intent only gives a temporary read grant, so the Library reads its own copy
 * after the app restarts.
 */
object ImportStore {
    class TooBig(val bytes: Long) : Exception()
    class Unreadable : Exception()

    /** Extension for the private copy, taken from the MIME type. */
    fun extensionFor(mime: String?): String = when (mime?.lowercase(java.util.Locale.US)) {
        "image/gif" -> "gif"
        "image/png" -> "png"
        "image/jpeg", "image/jpg" -> "jpg"
        "image/webp" -> "webp"
        "image/bmp" -> "bmp"
        else -> "img"
    }

    /** Copies all bytes, and throws [TooBig] as soon as the limit is passed. */
    fun copyLimited(input: InputStream, out: OutputStream, maxBytes: Long): Long {
        val buf = ByteArray(32 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) throw TooBig(total)
            out.write(buf, 0, read)
        }
        return total
    }

    /** Copies [uri] into filesDir/imports and returns the new private file. */
    fun copy(context: Context, uri: Uri, mime: String?): File {
        val dir = File(context.filesDir, "imports")
        if (!dir.exists() && !dir.mkdirs()) throw Unreadable()
        val file = File(dir, java.util.UUID.randomUUID().toString() + "." + extensionFor(mime))
        val input = context.contentResolver.openInputStream(uri) ?: throw Unreadable()
        try {
            input.use { source ->
                java.io.FileOutputStream(file).use { target ->
                    copyLimited(source, target, Limits.MAX_FILE_BYTES)
                }
            }
        } catch (t: Throwable) {
            file.delete()
            throw t
        }
        return file
    }
}
