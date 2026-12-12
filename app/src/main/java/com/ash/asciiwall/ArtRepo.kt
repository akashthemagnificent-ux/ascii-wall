package com.ash.asciiwall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/**
 * One look for the renderer. A preset is a named copy of this, and the undo
 * stack is a list of copies, so everything the Studio changes lives in one
 * small object that is easy to store.
 */
data class Style(
    val columns: Int = Prefs.DEFAULT_COLUMNS,
    val contrast: Float = 1f,
    val brightness: Float = 1f,
    val colour: Int = 0,
    val intensity: Int = 1,
    val ink: Float = 0.85f,
    val dither: Float = 0.45f,
    val detail: Float = 0.90f,
    val sharp: Float = 1f,
    val ramp: Int = 1,
    val fps: Int = 30,
    val speed: Float = 1f,
    val clock: Boolean = true,
    val fit: Int = AsciiRenderer.FIT_FILL,
    val scanOn: Boolean = true,
    val scanAmount: Float = 55f,
    val glowOn: Boolean = true,
    val glowAmount: Float = 40f,
    val vignetteOn: Boolean = false,
    val vignetteAmount: Float = 50f
) {
    fun applyTo(renderer: AsciiRenderer) {
        renderer.columns = columns
        renderer.contrast = contrast
        renderer.brightness = brightness
        renderer.color = AsciiColor.of(colour).rgb
        renderer.intensity = Intensity.of(intensity)
        renderer.inkCeiling = ink
        renderer.dither = dither
        renderer.detail = detail
        renderer.sharpness = sharp
        renderer.glyphPool = Ramp.pool(ramp)
        renderer.fpsCap = fps
        renderer.animSpeed = speed
        renderer.showClock = clock
        renderer.fit = fit
        renderer.scanOn = scanOn
        renderer.scanAmount = scanAmount
        renderer.glowOn = glowOn
        renderer.glowAmount = glowAmount
        renderer.vignetteOn = vignetteOn
        renderer.vignetteAmount = vignetteAmount
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("columns", columns)
        put("contrast", contrast.toDouble())
        put("brightness", brightness.toDouble())
        put("colour", colour)
        put("intensity", intensity)
        put("ink", ink.toDouble())
        put("dither", dither.toDouble())
        put("detail", detail.toDouble())
        put("sharp", sharp.toDouble())
        put("ramp", ramp)
        put("fps", fps)
        put("speed", speed.toDouble())
        put("clock", clock)
        put("fit", fit)
        put("scanOn", scanOn)
        put("scanAmount", scanAmount.toDouble())
        put("glowOn", glowOn)
        put("glowAmount", glowAmount.toDouble())
        put("vignetteOn", vignetteOn)
        put("vignetteAmount", vignetteAmount.toDouble())
    }

    companion object {
        fun fromJson(o: JSONObject, base: Style = Style()): Style = Style(
            columns = o.optInt("columns", base.columns),
            contrast = o.optDouble("contrast", base.contrast.toDouble()).toFloat(),
            brightness = o.optDouble("brightness", base.brightness.toDouble()).toFloat(),
            colour = o.optInt("colour", base.colour),
            intensity = o.optInt("intensity", base.intensity),
            ink = o.optDouble("ink", base.ink.toDouble()).toFloat(),
            dither = o.optDouble("dither", base.dither.toDouble()).toFloat(),
            detail = o.optDouble("detail", base.detail.toDouble()).toFloat(),
            sharp = o.optDouble("sharp", base.sharp.toDouble()).toFloat(),
            ramp = o.optInt("ramp", base.ramp),
            fps = o.optInt("fps", base.fps),
            speed = o.optDouble("speed", base.speed.toDouble()).toFloat(),
            clock = o.optBoolean("clock", base.clock),
            fit = o.optInt("fit", base.fit),
            scanOn = o.optBoolean("scanOn", base.scanOn),
            scanAmount = o.optDouble("scanAmount", base.scanAmount.toDouble()).toFloat(),
            glowOn = o.optBoolean("glowOn", base.glowOn),
            glowAmount = o.optDouble("glowAmount", base.glowAmount.toDouble()).toFloat(),
            vignetteOn = o.optBoolean("vignetteOn", base.vignetteOn),
            vignetteAmount = o.optDouble("vignetteAmount", base.vignetteAmount.toDouble()).toFloat()
        )
    }
}

/**
 * The five glyph sets the Studio offers, in the order the row shows them. All
 * are real pools of characters, and each looks clearly different on one picture.
 */
object Ramp {
    val names = listOf("ASCII", "TECHNICAL", "BLOCKS", "DOTS", "BRAILLE")
    val labels = listOf("ASCII", "TECHNICAL", "BLOCKS", "DOTS", "BRAILLE")
    private val pools = listOf(
        " .:-=+*#%@",
        " .`':-=+*oxX#%@|/\\8B&W",
        " ░▒▓█",
        " .·:•○●",
        " ⠁⠃⠇⠏⠗⠟⠿⣿"
    )

    fun pool(index: Int): String = pools[index.coerceIn(0, pools.size - 1)]

    /** The default look: TECHNICAL. */
    const val TECHNICAL = 1
}

/** A picture or GIF the user can pick, from the APK or from the phone. */
data class LibraryEntry(
    val id: String,
    val name: String,
    val spec: String,
    val kind: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("spec", spec)
        put("kind", kind)
    }

    companion object {
        fun fromJson(o: JSONObject): LibraryEntry = LibraryEntry(
            o.getString("id"), o.getString("name"), o.getString("spec"), o.optString("kind", "PHOTO")
        )
    }
}

data class Preset(val name: String, val style: Style, val builtIn: Boolean = false)

/**
 * Everything the four screens read and write. One SharedPreferences file, so
 * the wallpaper service sees the same values as the app.
 */
class Repo(context: Context) {

    val prefs = context.getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE)

    // ---- the current picture ---------------------------------------------

    /** "" means nothing has been chosen yet, and Home shows its empty state. */
    var artSpec: String
        get() = prefs.getString(Prefs.KEY_ART, "") ?: ""
        set(value) {
            prefs.edit().putString(Prefs.KEY_ART, value).apply()
            if (value.isNotEmpty()) pushRecent(value)
        }

    var focusX: Float
        get() = prefs.getFloat(Prefs.KEY_FOCUS_X, Prefs.DEFAULT_FOCUS_X)
        set(value) = prefs.edit().putFloat(Prefs.KEY_FOCUS_X, value).apply()

    var focusY: Float
        get() = prefs.getFloat(Prefs.KEY_FOCUS_Y, Prefs.DEFAULT_FOCUS_Y)
        set(value) = prefs.edit().putFloat(Prefs.KEY_FOCUS_Y, value).apply()

    fun artName(spec: String): String {
        if (spec.isEmpty()) return "None"
        val entry = artLibrary().firstOrNull { it.spec == spec }
        if (entry != null) return entry.name
        builtInIndex(spec)?.let { return Art.builtIn[it].name }
        return "Imported"
    }

    private fun builtInIndex(spec: String): Int? {
        if (!spec.startsWith("builtin:")) return null
        val i = spec.removePrefix("builtin:").toIntOrNull()?.minus(1) ?: return null
        return if (i in Art.builtIn.indices) i else null
    }

    // ---- look -------------------------------------------------------------

    fun style(): Style {
        val d = Style()
        return Style(
            columns = prefs.getInt(Prefs.KEY_COLUMNS, d.columns),
            contrast = prefs.getFloat(Prefs.KEY_CONTRAST, d.contrast),
            brightness = prefs.getFloat(Prefs.KEY_BRIGHTNESS, d.brightness),
            colour = prefs.getInt(Prefs.KEY_COLOR, d.colour),
            intensity = prefs.getInt(Prefs.KEY_INTENSITY, d.intensity),
            ink = prefs.getFloat(Prefs.KEY_INK, d.ink),
            dither = prefs.getFloat(Prefs.KEY_DITHER, d.dither),
            detail = prefs.getFloat(Prefs.KEY_DETAIL, d.detail),
            sharp = prefs.getFloat(Prefs.KEY_SHARP, d.sharp),
            ramp = prefs.getInt(Prefs.KEY_RAMP, d.ramp),
            fps = prefs.getInt(Prefs.KEY_FPS, d.fps),
            speed = prefs.getFloat(Prefs.KEY_SPEED, d.speed),
            clock = prefs.getBoolean(Prefs.KEY_CLOCK, d.clock),
            fit = prefs.getInt(Prefs.KEY_FIT, d.fit),
            scanOn = prefs.getBoolean(Prefs.KEY_SCAN_ON, d.scanOn),
            scanAmount = prefs.getFloat(Prefs.KEY_SCAN, d.scanAmount),
            glowOn = prefs.getBoolean(Prefs.KEY_GLOW_ON, d.glowOn),
            glowAmount = prefs.getFloat(Prefs.KEY_GLOW, d.glowAmount),
            vignetteOn = prefs.getBoolean(Prefs.KEY_VIG_ON, d.vignetteOn),
            vignetteAmount = prefs.getFloat(Prefs.KEY_VIG, d.vignetteAmount)
        )
    }

    fun saveStyle(style: Style) {
        prefs.edit()
            .putInt(Prefs.KEY_COLUMNS, style.columns)
            .putFloat(Prefs.KEY_CONTRAST, style.contrast)
            .putFloat(Prefs.KEY_BRIGHTNESS, style.brightness)
            .putInt(Prefs.KEY_COLOR, style.colour)
            .putInt(Prefs.KEY_INTENSITY, style.intensity)
            .putFloat(Prefs.KEY_INK, style.ink)
            .putFloat(Prefs.KEY_DITHER, style.dither)
            .putFloat(Prefs.KEY_DETAIL, style.detail)
            .putFloat(Prefs.KEY_SHARP, style.sharp)
            .putInt(Prefs.KEY_RAMP, style.ramp)
            .putInt(Prefs.KEY_FPS, style.fps)
            .putFloat(Prefs.KEY_SPEED, style.speed)
            .putBoolean(Prefs.KEY_CLOCK, style.clock)
            .putInt(Prefs.KEY_FIT, style.fit)
            .putBoolean(Prefs.KEY_SCAN_ON, style.scanOn)
            .putFloat(Prefs.KEY_SCAN, style.scanAmount)
            .putBoolean(Prefs.KEY_GLOW_ON, style.glowOn)
            .putFloat(Prefs.KEY_GLOW, style.glowAmount)
            .putBoolean(Prefs.KEY_VIG_ON, style.vignetteOn)
            .putFloat(Prefs.KEY_VIG, style.vignetteAmount)
            .apply()
    }

    // ---- library ----------------------------------------------------------

    val builtInEntries: List<LibraryEntry> = Art.builtIn.mapIndexed { index, art ->
        LibraryEntry(
            id = "builtin-${index + 1}",
            name = art.name,
            spec = Art.specFor(index),
            kind = if (art.animated) "GIF" else "SAMPLE"
        )
    }

    fun imported(): List<LibraryEntry> {
        val raw = prefs.getString(Prefs.KEY_LIBRARY, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                try {
                    LibraryEntry.fromJson(array.getJSONObject(i))
                } catch (_: Throwable) {
                    null
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun saveImported(list: List<LibraryEntry>) {
        val array = JSONArray()
        list.forEach { array.put(it.toJson()) }
        prefs.edit().putString(Prefs.KEY_LIBRARY, array.toString()).apply()
    }

    /** Photos and GIFs the user added. */
    fun artLibrary(): List<LibraryEntry> = imported()

    /**
     * Everything the Art tab shows: the built-in samples first, tagged SAMPLE,
     * then every imported item. Home counts the same list, so the two agree.
     */
    fun allEntries(): List<LibraryEntry> =
        builtInEntries.map { it.copy(kind = "SAMPLE") } + imported()

    /** True when the entry ships inside the app. */
    fun isBuiltIn(entry: LibraryEntry): Boolean = entry.id.startsWith("builtin-")

    fun addImport(spec: String, name: String, kind: String): LibraryEntry {
        val entry = LibraryEntry("import-${System.currentTimeMillis()}", name, spec, kind)
        saveImported(imported() + entry)
        return entry
    }

    /** Adds an entry once. Used when a sample is chosen from Home. */
    fun ensureInLibrary(spec: String, name: String, kind: String) {
        if (imported().any { it.spec == spec }) return
        addImport(spec, name, kind)
    }

    fun rename(entry: LibraryEntry, name: String) {
        val list = imported().map { if (it.id == entry.id) it.copy(name = name) else it }
        saveImported(list)
    }

    /** Copies the file reference, not the bytes: the copy shares the picture. */
    fun duplicate(entry: LibraryEntry): LibraryEntry {
        val copy = entry.copy(id = "import-${System.currentTimeMillis()}", name = "${entry.name} COPY")
        saveImported(imported() + copy)
        return copy
    }

    fun delete(entry: LibraryEntry) {
        val list = imported().filterNot { it.id == entry.id }
        saveImported(list)
        if (artSpec == entry.spec) artSpec = ""
        prefs.edit().putString(Prefs.KEY_RECENT, prefs.getString(Prefs.KEY_RECENT, "")).apply()
        val recents = recentSpecs().filterNot { it == entry.spec }
        saveRecent(recents)
    }

    // ---- recent ------------------------------------------------------------

    fun recentSpecs(): List<String> {
        val raw = prefs.getString(Prefs.KEY_RECENT, "") ?: ""
        if (raw.isEmpty()) return emptyList()
        return raw.split("\n").filter { it.isNotEmpty() }
    }

    private fun saveRecent(list: List<String>) {
        prefs.edit().putString(Prefs.KEY_RECENT, list.joinToString("\n")).apply()
    }

    private fun pushRecent(spec: String) {
        val list = (listOf(spec) + recentSpecs().filterNot { it == spec }).take(8)
        saveRecent(list)
    }

    /** Recent cards for Home: newest first, and never empty when art exists. */
    fun recents(): List<String> {
        val bought = recentSpecs().filter { artExists(it) }
        if (bought.isNotEmpty()) return bought.take(6)
        if (artSpec.isNotEmpty()) return listOf(artSpec)
        return emptyList()
    }

    private fun artExists(spec: String): Boolean =
        builtInIndex(spec) != null || imported().any { it.spec == spec }

    // ---- presets -----------------------------------------------------------

    fun builtInPresets(): List<Preset> = listOf(
        Preset("Original", Style(), builtIn = true),
        Preset(
            "High contrast",
            Style(contrast = 1.28f, ink = 0.92f, sharp = 1.35f, dither = 0.30f, columns = 160),
            builtIn = true
        ),
        Preset(
            "Soft film",
            Style(contrast = 0.88f, ink = 0.74f, detail = 0.72f, dither = 0.70f),
            builtIn = true
        )
    )

    fun userPresets(): List<Preset> {
        val raw = prefs.getString(Prefs.KEY_PRESETS, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                try {
                    val o = array.getJSONObject(i)
                    Preset(o.getString("name"), Style.fromJson(o.getJSONObject("style")))
                } catch (_: Throwable) {
                    null
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun allPresets(): List<Preset> = builtInPresets() + userPresets()

    /** Saves the current look under a name the user picks. */
    fun savePreset(name: String, style: Style) {
        saveUserPresets(userPresets() + Preset(name, style))
    }

    fun renamePreset(old: String, name: String) {
        saveUserPresets(userPresets().map { if (it.name == old) it.copy(name = name) else it })
        if (defaultPreset == old) defaultPreset = name
    }

    fun deletePreset(name: String) {
        saveUserPresets(userPresets().filterNot { it.name == name })
        if (defaultPreset == name) defaultPreset = ""
    }

    fun saveUserPresets(list: List<Preset>) {
        val array = JSONArray()
        list.forEach { array.put(JSONObject().put("name", it.name).put("style", it.style.toJson())) }
        prefs.edit().putString(Prefs.KEY_PRESETS, array.toString()).apply()
    }

    // ---- settings ----------------------------------------------------------

    var startArt: String
        get() = prefs.getString(Prefs.KEY_START_ART, "") ?: ""
        set(value) = prefs.edit().putString(Prefs.KEY_START_ART, value).apply()

    var defaultPreset: String
        get() = prefs.getString(Prefs.KEY_DEFAULT_PRESET, "") ?: ""
        set(value) = prefs.edit().putString(Prefs.KEY_DEFAULT_PRESET, value).apply()

    /** Clears everything except the imported files list, which is user data. */
    fun resetAllSettings() {
        val keepLibrary = prefs.getString(Prefs.KEY_LIBRARY, null)
        val keepPresets = prefs.getString(Prefs.KEY_PRESETS, null)
        prefs.edit().clear().apply()
        prefs.edit()
            .putString(Prefs.KEY_LIBRARY, keepLibrary ?: "[]")
            .putString(Prefs.KEY_PRESETS, keepPresets ?: "[]")
            .apply()
    }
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

    /** The same render, with a whole saved style: fit, ramp and effects too. */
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
