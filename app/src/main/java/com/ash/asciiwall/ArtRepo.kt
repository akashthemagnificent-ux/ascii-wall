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
    val vignetteAmount: Float = 50f,
    val motion: Motion = Motion.OFF,
    val motionIntensity: Int = 40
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
        renderer.motion = motion
        renderer.motionIntensity = motionIntensity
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
        put("motion", motion.name)
        put("motionIntensity", motionIntensity)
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
            vignetteAmount = o.optDouble("vignetteAmount", base.vignetteAmount.toDouble()).toFloat(),
            motion = Motion.fromKey(o.optString("motion", base.motion.name)),
            motionIntensity = o.optInt("motionIntensity", base.motionIntensity).coerceIn(0, 100)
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
        // A copy shares its picture (and its spec) with the original. While
        // the playlist runs, the name is the item it picked last. Otherwise a
        // built-in sample wins over any copy that shares its spec.
        if (playlistOn) {
            val last = entryById(playlistLast)
            if (last != null && last.spec == spec) return last.name
        }
        builtInEntries.firstOrNull { it.spec == spec }?.let { return it.name }
        val entry = artLibrary().firstOrNull { it.spec == spec }
        if (entry != null) return entry.name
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
            vignetteAmount = prefs.getFloat(Prefs.KEY_VIG, d.vignetteAmount),
            motion = Motion.fromKey(prefs.getString(Prefs.KEY_MOTION, d.motion.name)),
            motionIntensity = prefs.getInt(Prefs.KEY_MOTION_INTENSITY, d.motionIntensity)
                .coerceIn(0, 100)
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
            .putString(Prefs.KEY_MOTION, style.motion.name)
            .putInt(Prefs.KEY_MOTION_INTENSITY, style.motionIntensity)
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
     * Everything the Library holds: the built-in samples first, then every
     * imported, duplicated or generated item. Home counts the same list, so
     * the two agree.
     */
    fun allEntries(): List<LibraryEntry> =
        builtInEntries.map { it.copy(kind = "SAMPLE") } + imported()

    /** True when the entry ships inside the app. */
    fun isBuiltIn(entry: LibraryEntry): Boolean = entry.id.startsWith("builtin-")

    // ---- order and pins --------------------------------------------------

    private fun splitList(raw: String): List<String> =
        if (raw.isEmpty()) emptyList() else raw.split("\n").filter { it.isNotEmpty() }

    private fun savedOrder(): List<String> = splitList(prefs.getString(Prefs.KEY_ORDER, "") ?: "")

    private fun saveOrder(ids: List<String>) {
        prefs.edit().putString(Prefs.KEY_ORDER, ids.distinct().joinToString("\n")).apply()
    }

    fun pinnedIds(): List<String> = splitList(prefs.getString(Prefs.KEY_PINNED, "") ?: "")

    fun isPinned(id: String): Boolean = pinnedIds().contains(id)

    private fun savePinned(ids: List<String>) {
        prefs.edit().putString(Prefs.KEY_PINNED, ids.distinct().joinToString("\n")).apply()
    }

    /**
     * The Library in the order the user set: pinned items first, then the saved
     * order, then anything the order does not know yet, so an old order list
     * can never hide art.
     */
    fun ordered(): List<LibraryEntry> {
        val all = allEntries()
        val byId = all.associateBy { it.id }
        val out = ArrayList<LibraryEntry>()
        (pinnedIds() + savedOrder() + all.map { it.id }).forEach { id ->
            val entry = byId[id]
            if (entry != null && !out.contains(entry)) out.add(entry)
        }
        return out
    }

    private fun orderIds(): List<String> = ordered().map { it.id }

    fun entryById(id: String): LibraryEntry? = allEntries().firstOrNull { it.id == id }

    fun entryForSpec(spec: String): LibraryEntry? = allEntries().firstOrNull { it.spec == spec }

    /** Moves an item one place up (-1) or down (+1) and keeps the new order. */
    fun move(entry: LibraryEntry, delta: Int): Boolean {
        val list = orderIds().toMutableList()
        val i = list.indexOf(entry.id)
        val j = i + delta
        if (i < 0 || j < 0 || j >= list.size) return false
        list[i] = list[j]
        list[j] = entry.id
        // An item that leaves the pinned group is no longer pinned.
        savePinned(pinnedIds().filterNot { it == entry.id })
        saveOrder(list)
        return true
    }

    /** Puts an item first and marks it, so it stays on top after a restart. */
    fun pinToTop(entry: LibraryEntry) {
        savePinned(listOf(entry.id) + pinnedIds().filterNot { it == entry.id })
        saveOrder(listOf(entry.id) + orderIds().filterNot { it == entry.id })
    }

    fun unpin(entry: LibraryEntry) {
        savePinned(pinnedIds().filterNot { it == entry.id })
    }

    // ---- add, rename, duplicate, delete ----------------------------------

    private fun nextId(prefix: String): String =
        "$prefix-${System.currentTimeMillis()}-${imported().size}"

    /**
     * Every name the Library already shows, so a new user item can pick one
     * that no other item shares. Built-in samples count too.
     */
    private fun takenNames(exceptId: String? = null): Set<String> =
        (builtInEntries.map { it.name } + imported().filter { it.id != exceptId }.map { it.name }).toSet()

    /** `<NAME>`, then `<NAME> 2`, `<NAME> 3`, until the name is free. */
    private fun uniqueName(base: String, exceptId: String? = null): String {
        val taken = takenNames(exceptId)
        if (base !in taken) return base
        var n = 2
        while ("$base $n" in taken) n++
        return "$base $n"
    }

    /**
     * The truth about a user copy: it is never a SAMPLE. Generated art keeps
     * its kind, and a copied GIF says so.
     */
    private fun copyKind(spec: String, kind: String): String = when {
        kind == "GENERATED" || kind == "GENERATED COPY" || Art.isGenerated(spec) -> "GENERATED COPY"
        kind == "GIF" || kind == "GIF COPY" ||
            builtInEntries.firstOrNull { it.spec == spec }?.kind == "GIF" -> "GIF COPY"
        else -> "COPY"
    }

    fun addImport(spec: String, name: String, kind: String): LibraryEntry {
        val realKind = if (kind == "SAMPLE") copyKind(spec, kind) else kind
        val entry = LibraryEntry(nextId("import"), uniqueName(name), spec, realKind)
        saveImported(imported() + entry)
        saveOrder(orderIds() + entry.id)
        return entry
    }

    /** A pattern the app draws itself, so a new item needs no file. */
    fun addGenerated(): LibraryEntry {
        val existing = imported()
        val n = existing.count { Art.isGenerated(it.spec) } + 1
        val seed = (System.currentTimeMillis() % 90000L) + n
        val entry = LibraryEntry(
            nextId("gen"),
            uniqueName(String.format(java.util.Locale.US, "PATTERN %02d", n)),
            "gen:$seed",
            "GENERATED"
        )
        saveImported(existing + entry)
        saveOrder(orderIds() + entry.id)
        return entry
    }

    /** Adds an entry once. Used when a sample is chosen from Home. */
    fun ensureInLibrary(spec: String, name: String, kind: String) {
        if (imported().any { it.spec == spec }) return
        addImport(spec, name, kind)
    }

    /** Only user items can be renamed; a built-in sample keeps its name. */
    fun rename(entry: LibraryEntry, name: String) {
        if (isBuiltIn(entry)) return
        val clean = name.trim()
        if (clean.isEmpty()) return
        val unique = uniqueName(clean, exceptId = entry.id)
        val list = imported().map { if (it.id == entry.id) it.copy(name = unique) else it }
        saveImported(list)
    }

    /**
     * Copies the reference, not the bytes: the copy shares the picture. The
     * copy is always a user item: its kind says COPY, never SAMPLE, and its
     * name is `<NAME> COPY`, then `<NAME> COPY 2`, and so on.
     */
    fun duplicate(entry: LibraryEntry): LibraryEntry {
        val copy = LibraryEntry(
            nextId("import"),
            uniqueName("${entry.name} COPY"),
            entry.spec,
            copyKind(entry.spec, entry.kind)
        )
        saveImported(imported() + copy)
        val ids = orderIds().toMutableList()
        val at = ids.indexOf(entry.id)
        if (at >= 0) ids.add(at + 1, copy.id) else ids.add(copy.id)
        saveOrder(ids)
        return copy
    }

    /**
     * Removes a user item and every place that pointed at it: the order, the
     * pin list, the recents, the playlist and the schedule. A built-in sample
     * cannot be deleted. When it was the current art, Home goes back to empty.
     */
    fun delete(entry: LibraryEntry) {
        if (isBuiltIn(entry)) return
        saveImported(imported().filterNot { it.id == entry.id })
        savePinned(pinnedIds().filterNot { it == entry.id })
        saveOrder(ordered().filterNot { it.id == entry.id }.map { it.id })
        if (artSpec == entry.spec) artSpec = ""
        saveRecent(recentSpecs().filterNot { it == entry.spec })
        if (playlistLast == entry.id) playlistLast = ""
        val fallback = ordered().firstOrNull()?.spec ?: Prefs.DEFAULT_ART
        if (schedDayArt == entry.spec) schedDayArt = fallback
        if (schedNightArt == entry.spec) schedNightArt = fallback
    }

    // ---- playlist --------------------------------------------------------

    var playlistOn: Boolean
        get() = prefs.getBoolean(Prefs.KEY_PLAYLIST_ON, false)
        set(value) = prefs.edit().putBoolean(Prefs.KEY_PLAYLIST_ON, value).apply()

    var playlistEvery: Int
        get() = prefs.getInt(Prefs.KEY_PLAYLIST_EVERY, Prefs.DEFAULT_PLAYLIST_EVERY)
        set(value) = prefs.edit().putInt(Prefs.KEY_PLAYLIST_EVERY, value).apply()

    var playlistMode: String
        get() = prefs.getString(Prefs.KEY_PLAYLIST_MODE, "shuffle") ?: "shuffle"
        set(value) = prefs.edit().putString(Prefs.KEY_PLAYLIST_MODE, value).apply()

    var playlistStep: Int
        get() = prefs.getInt(Prefs.KEY_PLAYLIST_STEP, 0)
        set(value) = prefs.edit().putInt(Prefs.KEY_PLAYLIST_STEP, value).apply()

    var playlistLast: String
        get() = prefs.getString(Prefs.KEY_PLAYLIST_LAST, "") ?: ""
        set(value) = prefs.edit().putString(Prefs.KEY_PLAYLIST_LAST, value).apply()

    // ---- schedule --------------------------------------------------------

    var schedOn: Boolean
        get() = prefs.getBoolean(Prefs.KEY_SCHED_ON, false)
        set(value) = prefs.edit().putBoolean(Prefs.KEY_SCHED_ON, value).apply()

    var schedDayStart: Int
        get() = prefs.getInt(Prefs.KEY_SCHED_DAY_START, Prefs.DEFAULT_DAY_START)
        set(value) = prefs.edit().putInt(Prefs.KEY_SCHED_DAY_START, value).apply()

    var schedDayEnd: Int
        get() = prefs.getInt(Prefs.KEY_SCHED_DAY_END, Prefs.DEFAULT_DAY_END)
        set(value) = prefs.edit().putInt(Prefs.KEY_SCHED_DAY_END, value).apply()

    var schedDayArt: String
        get() = prefs.getString(Prefs.KEY_SCHED_DAY_ART, Art.specFor(0)) ?: Art.specFor(0)
        set(value) = prefs.edit().putString(Prefs.KEY_SCHED_DAY_ART, value).apply()

    var schedNightArt: String
        get() = prefs.getString(Prefs.KEY_SCHED_NIGHT_ART, Art.specFor(2)) ?: Art.specFor(2)
        set(value) = prefs.edit().putString(Prefs.KEY_SCHED_NIGHT_ART, value).apply()

    /** Set by the debug hour broadcast only; -1 means use the real clock. */
    var debugHour: Int
        get() = prefs.getInt(Prefs.KEY_DEBUG_HOUR, -1)
        set(value) = prefs.edit().putInt(Prefs.KEY_DEBUG_HOUR, value).apply()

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

    var batterySaver: Boolean
        get() = prefs.getBoolean(Prefs.KEY_BATTERY_SAVER, false)
        set(value) = prefs.edit().putBoolean(Prefs.KEY_BATTERY_SAVER, value).apply()

    var onboarded: Boolean
        get() = prefs.getBoolean(Prefs.KEY_ONBOARDED, false)
        set(value) = prefs.edit().putBoolean(Prefs.KEY_ONBOARDED, value).apply()

    var reduceMotion: Boolean
        get() = prefs.getBoolean(Prefs.KEY_REDUCE_MOTION, false)
        set(value) = prefs.edit().putBoolean(Prefs.KEY_REDUCE_MOTION, value).apply()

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
