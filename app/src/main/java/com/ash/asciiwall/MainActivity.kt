package com.ash.asciiwall

import android.app.Activity
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.widget.Toast
import androidx.core.content.FileProvider

/**
 * One activity, four tabs. The shell does the drawing; this class only does the
 * things that need the system: the wallpaper picker, the file pickers and the
 * share intent.
 */
class MainActivity : Activity() {

    lateinit var shell: AppShell
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        shell = AppShell(this)
        shell.still = intent?.getBooleanExtra("still", false) ?: false
        setContentView(shell)

        shell.onSetWallpaper = { openWallpaperPicker() }
        shell.onPickArt = { mime -> pickArt(mime) }
        shell.onExportBackup = { exportBackup() }
        shell.onImportBackup = { importBackup() }
        shell.onShareImage = { shareImage() }

        applyInsets()
        applyFirstRunDefaults()
        registerDebugHour()
        registerPowerSave()
        handleShare(intent)
        if (!shell.repo.onboarded) shell.showOnboarding()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (shell.isOnboardingVisible()) {
            shell.finishOnboarding(goHome = false)
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    private var debugReceiver: BroadcastReceiver? = null
    private var powerReceiver: BroadcastReceiver? = null

    /**
     * The system power-save mode turns battery saver on even when the Settings
     * row is Off, and off again when it ends.
     */
    private fun registerPowerSave() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED) return
                shell.updatePowerSaver()
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(
                    receiver,
                    IntentFilter(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                    Context.RECEIVER_EXPORTED
                )
            } else {
                registerReceiver(
                    receiver, IntentFilter(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
                )
            }
            powerReceiver = receiver
        } catch (_: Throwable) {
        }
    }

    private fun isDebugBuild(): Boolean =
        (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    /**
     * Debug builds only: `adb shell am broadcast -a com.ash.asciiwall.DEBUG_HOUR
     * --ei hour 21` sets the hour the schedule sees, so CI can prove both
     * ranges at any time of day. A release build never listens.
     */
    private fun registerDebugHour() {
        if (!isDebugBuild()) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != ACTION_DEBUG_HOUR) return
                val hour = intent.getIntExtra("hour", -1)
                if (hour !in 0..23) return
                shell.repo.debugHour = hour
                shell.applySchedule()
                Toast.makeText(this@MainActivity, "Debug hour $hour", Toast.LENGTH_SHORT).show()
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(receiver, IntentFilter(ACTION_DEBUG_HOUR), Context.RECEIVER_EXPORTED)
            } else {
                registerReceiver(receiver, IntentFilter(ACTION_DEBUG_HOUR))
            }
            debugReceiver = receiver
        } catch (_: Throwable) {
        }
    }

    override fun onDestroy() {
        debugReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (_: Throwable) {
            }
        }
        debugReceiver = null
        powerReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (_: Throwable) {
            }
        }
        powerReceiver = null
        super.onDestroy()
    }

    /** Android 15 draws the app under the bars, so the shell adds its own padding. */
    private fun applyInsets() {
        shell.setOnApplyWindowInsetsListener { view, insets ->
            val top: Int
            val bottom: Int
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                top = bars.top
                bottom = bars.bottom
            } else {
                @Suppress("DEPRECATION")
                top = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                bottom = insets.systemWindowInsetBottom
            }
            view.setPadding(0, top, 0, bottom)
            insets
        }
        shell.requestApplyInsets()
    }

    /**
     * A first launch with nothing chosen uses the defaults from Settings, so
     * "Start art" and "Default preset" mean something.
     */
    private fun applyFirstRunDefaults() {
        if (shell.repo.artSpec.isNotEmpty()) return
        val presetName = shell.repo.defaultPreset
        if (presetName.isNotEmpty()) {
            shell.repo.allPresets().firstOrNull { it.name == presetName }?.let { preset ->
                shell.applyPreset(preset)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShare(intent)
    }

    override fun onResume() {
        super.onResume()
        shell.updatePowerSaver()
        shell.updateReduceMotion()
        shell.screenAt(shell.currentTab).onShow(true)
        shell.home.refreshWallpaperStatus()
        // The wallpaper service can bind a moment after the app resumes.
        shell.home.postDelayed({ shell.home.refreshWallpaperStatus() }, 800)
        shell.home.postDelayed({ shell.home.refreshWallpaperStatus() }, 2400)
        // The schedule picks the art for the hour; the playlist runs while the
        // app is in front, and the wallpaper service runs its own timer too.
        if (shell.repo.schedOn) shell.applySchedule()
        shell.startPlaylistTicker()
    }

    override fun onPause() {
        shell.stopPlaylistTicker()
        shell.screenAt(shell.currentTab).onShow(false)
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && ::shell.isInitialized) shell.home.refreshWallpaperStatus()
    }

    // ------------------------------------------------------------- share

    /** Exports the current art as a 1080x1920 PNG and opens the system chooser. */
    private fun shareImage() {
        val file = Export.writePng(this, shell.repo)
        if (file == null) {
            Toast.makeText(this, "Could not make the image.", Toast.LENGTH_LONG).show()
            return
        }
        android.util.Log.i(
            "AsciiWall", "export png ${Export.PNG_W}x${Export.PNG_H} bytes=${file.length()}"
        )
        val uri = try {
            FileProvider.getUriForFile(this, FILES_AUTHORITY, file)
        } catch (_: Throwable) {
            Toast.makeText(this, "Could not share the image.", Toast.LENGTH_LONG).show()
            return
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(
                Intent.createChooser(send, "Share image").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
        } catch (_: Throwable) {
            Toast.makeText(this, "No app can share this image.", Toast.LENGTH_LONG).show()
        }
    }

    // ------------------------------------------------------------ the art

    /** A picture or GIF shared from another app opens straight in the Library. */
    private fun handleShare(intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_VIEW) return
        val uri: Uri? = if (action == Intent.ACTION_SEND) {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        } else {
            intent.data
        }
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Throwable) {
            }
            importFrom(uri, null)
        }
    }

    private fun pickArt(mime: String) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mime
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try {
            startActivityForResult(intent, REQUEST_ART)
        } catch (t: Throwable) {
            Toast.makeText(this, "No file app found on this phone.", Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            REQUEST_ART -> {
                try {
                    contentResolver.takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Throwable) {
                }
                importFrom(uri, data.type)
            }
            REQUEST_EXPORT -> writeBackup(uri)
            REQUEST_IMPORT -> readBackup(uri)
        }
    }

    /**
     * Checks the size first, so a huge file gives a clear message instead of a
     * stall, copies the file into app-private storage so it survives a restart,
     * then reads the copy and shows it in the Library.
     */
    private fun importFrom(uri: Uri, mime: String?) {
        shell.selectTab(1)
        shell.library.clearError()
        val tooBig = Limits.check(this, uri)
        if (tooBig != null) {
            shell.library.showError(tooBig)
            return
        }
        Toast.makeText(this, "Reading your picture…", Toast.LENGTH_SHORT).show()
        val type = mime ?: contentResolver.getType(uri)
        Thread {
            val file = try {
                ImportStore.copy(applicationContext, uri, type)
            } catch (t: ImportStore.TooBig) {
                runOnUiThread {
                    shell.library.showError(
                        "That file is ${Limits.mb(t.bytes)}. The limit is ${Limits.mb(Limits.MAX_FILE_BYTES)}."
                    )
                }
                return@Thread
            } catch (_: Throwable) {
                null
            }
            if (file == null) {
                runOnUiThread { shell.library.showError("That file could not be read.") }
                return@Thread
            }
            val spec = "uri:${Uri.fromFile(file)}"
            val source = Art.loadSource(applicationContext, spec)
            if (source == null) {
                file.delete()
                runOnUiThread { shell.library.showError("That file could not be read.") }
                return@Thread
            }
            val kind = when (source) {
                is ArtSource.Anim -> "GIF"
                is ArtSource.Still -> if (type?.contains("gif", ignoreCase = true) == true) "GIF" else "PHOTO"
            }
            val size = when (source) {
                is ArtSource.Anim -> "${source.frames.size} FRAMES"
                is ArtSource.Still -> "${source.bitmap.width}×${source.bitmap.height}"
            }
            val name = nameFor(uri)
            runOnUiThread {
                if (source is ArtSource.Anim && source.frames.size > Limits.MAX_FRAMES) {
                    file.delete()
                    shell.library.showError(
                        "That GIF has ${source.frames.size} frames. The limit is ${Limits.MAX_FRAMES}."
                    )
                    return@runOnUiThread
                }
                val entry = shell.repo.addImport(spec, name, kind)
                shell.setArt(entry.spec)
                shell.library.clearError()
                Toast.makeText(this, "$name · $size", Toast.LENGTH_SHORT).show()
                shell.selectTab(0)
            }
        }.start()
    }

    private fun nameFor(uri: Uri): String {
        var display: String? = null
        try {
            contentResolver.query(
                uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null
            )?.use { c ->
                if (c.moveToFirst()) {
                    val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (i >= 0) display = c.getString(i)
                }
            }
        } catch (_: Throwable) {
        }
        val raw = display?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment ?: "Imported"
        val base = raw.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ').trim()
        return base.ifEmpty { "Imported" }.uppercase().take(18)
    }

    // ------------------------------------------------------------- backup

    private fun exportBackup() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "ascii-wall-settings.json")
        }
        try {
            startActivityForResult(intent, REQUEST_EXPORT)
        } catch (t: Throwable) {
            Toast.makeText(this, "No file app found on this phone.", Toast.LENGTH_LONG).show()
        }
    }

    private fun writeBackup(uri: Uri) {
        try {
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(Backup.export(shell.repo).toByteArray())
            }
            Toast.makeText(this, "Settings saved.", Toast.LENGTH_SHORT).show()
        } catch (t: Throwable) {
            Toast.makeText(this, "That file could not be written.", Toast.LENGTH_LONG).show()
        }
    }

    private fun importBackup() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivityForResult(intent, REQUEST_IMPORT)
        } catch (t: Throwable) {
            Toast.makeText(this, "No file app found on this phone.", Toast.LENGTH_LONG).show()
        }
    }

    private fun readBackup(uri: Uri) {
        val text = try {
            contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        } catch (_: Throwable) {
            null
        }
        if (text == null) {
            shell.library.showError("That file could not be read.")
            shell.selectTab(1)
            return
        }
        val problem = Backup.import(shell.repo, text)
        if (problem != null) {
            shell.library.showError(problem)
            shell.selectTab(1)
            return
        }
        MiniArt.clear()
        shell.home.refresh()
        shell.library.refresh()
        shell.studio.refresh()
        shell.settings.refresh()
        Toast.makeText(this, "Settings restored.", Toast.LENGTH_SHORT).show()
        shell.selectTab(0)
    }

    // ---------------------------------------------------------- wallpaper

    private fun openWallpaperPicker() {
        val component = ComponentName(this, AsciiWallpaperService::class.java)
        val direct = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
            putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component)
        }
        try {
            startActivity(direct)
            return
        } catch (_: Throwable) {
        }
        try {
            startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
        } catch (t: Throwable) {
            Toast.makeText(this, "This phone has no live wallpaper picker.", Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        const val ACTION_DEBUG_HOUR = "com.ash.asciiwall.DEBUG_HOUR"
        const val FILES_AUTHORITY = "com.ash.asciiwall.files"
        private const val REQUEST_ART = 41
        private const val REQUEST_EXPORT = 42
        private const val REQUEST_IMPORT = 43
    }
}
