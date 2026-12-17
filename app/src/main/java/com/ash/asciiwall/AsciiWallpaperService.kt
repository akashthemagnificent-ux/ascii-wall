package com.ash.asciiwall

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import kotlin.math.roundToInt
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder

/**
 * The live wallpaper. Everything it draws comes from [AsciiRenderer], which is
 * also used by the settings preview, so what Ash sees in the app is what the
 * launcher shows.
 */
class AsciiWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = AsciiEngine()

    private inner class AsciiEngine : Engine(), SharedPreferences.OnSharedPreferenceChangeListener {

        private val renderer = AsciiRenderer(applicationContext)
        private val thread = HandlerThread("ascii-wallpaper")
        private var handler: Handler? = null
        private var visible = false
        private var screenOn = true
        private var surfaceReady = false
        private var loopScheduled = false
        private var prefs: SharedPreferences? = null
        private var currentArt = ""
        private var playlistScheduled = false
        private var lastMotionLog: String? = null
        private var lastSaverLog: String? = null
        private var loggedActive = false
        private var frameTotal = 0L
        private var fpsStart = 0L
        private var fpsFrames = 0

        /** Runs the playlist while the wallpaper is on the screen. */
        private val playlistTick = object : Runnable {
            override fun run() {
                playlistScheduled = false
                val repo = Repo(applicationContext)
                if (!repo.playlistOn) return
                Playlist.next(repo)
                schedulePlaylist()
            }
        }

        private fun schedulePlaylist() {
            val h = handler ?: return
            h.removeCallbacks(playlistTick)
            playlistScheduled = false
            val repo = Repo(applicationContext)
            if (!repo.playlistOn) return
            if (!visible || !screenOn || !surfaceReady) return
            playlistScheduled = true
            h.postDelayed(playlistTick, repo.playlistEvery * 1000L)
        }

        private val tick = object : Runnable {
            override fun run() {
                loopScheduled = false
                if (!visible || !screenOn || !surfaceReady) return
                drawFrame()
                schedule()
            }
        }

        private val screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        screenOn = false
                        handler?.removeCallbacks(tick)
                        handler?.removeCallbacks(playlistTick)
                        loopScheduled = false
                        playlistScheduled = false
                        android.util.Log.i("AsciiWall", "engine paused screen off")
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        screenOn = true
                        android.util.Log.i("AsciiWall", "engine resumed")
                        schedule()
                        schedulePlaylist()
                    }
                    android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                        handler?.post { applySettings(restart = false) }
                    }
                }
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(false)
            thread.start()
            handler = Handler(thread.looper)
            WallpaperBridge.reapply = { handler?.post { applySettings(restart = true) } }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            }
            applicationContext.registerReceiver(screenReceiver, filter)
            prefs = applicationContext.getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE)
            prefs?.registerOnSharedPreferenceChangeListener(this)
            applySettings(restart = false)
        }

        override fun onDestroy() {
            handler?.removeCallbacks(tick)
            handler?.removeCallbacks(playlistTick)
            try {
                applicationContext.unregisterReceiver(screenReceiver)
            } catch (_: Throwable) {
            }
            prefs?.unregisterOnSharedPreferenceChangeListener(this)
            WallpaperBridge.reapply = null
            thread.quitSafely()
            renderer.release()
            super.onDestroy()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            if (visible) {
                renderer.resetAnimation()
                schedule()
                schedulePlaylist()
            } else {
                handler?.removeCallbacks(tick)
                handler?.removeCallbacks(playlistTick)
                loopScheduled = false
                playlistScheduled = false
            }
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            holder.setFormat(PixelFormat.RGBA_8888)
            surfaceReady = true
            renderer.resetAnimation()
            schedule()
            schedulePlaylist()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            surfaceReady = false
            handler?.removeCallbacks(tick)
            handler?.removeCallbacks(playlistTick)
            loopScheduled = false
            playlistScheduled = false
            super.onSurfaceDestroyed(holder)
        }

        override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
            handler?.post { applySettings(restart = true) }
        }

        private fun applySettings(restart: Boolean) {
            val p = prefs ?: return
            // Nothing chosen yet in the app still shows the first sample, so a
            // fresh phone never ends up with an empty wallpaper.
            val stored = p.getString(Prefs.KEY_ART, "") ?: ""
            var artSpec = if (stored.isEmpty()) Prefs.DEFAULT_ART else stored
            val fx = p.getFloat(Prefs.KEY_FOCUS_X, Prefs.DEFAULT_FOCUS_X)
            val fy = p.getFloat(Prefs.KEY_FOCUS_Y, Prefs.DEFAULT_FOCUS_Y)

            // One call, so the wallpaper always matches the Studio. Both read
            // the same preference file.
            val repo = Repo(applicationContext)
            repo.style().applyTo(renderer)
            // Battery saver: the row, or the system power-save mode.
            val pm = applicationContext.getSystemService(Context.POWER_SERVICE)
                as? android.os.PowerManager
            val saver = repo.batterySaver || (pm?.isPowerSaveMode ?: false)
            renderer.saverOn = saver
            val cap = renderer.effectiveFpsCap
            val motionKey = "${renderer.motion.key} ${renderer.motionIntensity}"
            if (motionKey != lastMotionLog) {
                lastMotionLog = motionKey
                android.util.Log.i(
                    "AsciiWall",
                    "motion=${renderer.motion.key} intensity=${renderer.motionIntensity}"
                )
            }
            val saverKey = "${if (saver) "on" else "off"} cap=$cap"
            if (saverKey != lastSaverLog) {
                lastSaverLog = saverKey
                android.util.Log.i("AsciiWall", "battery saver $saverKey")
            }
            // When the schedule is on, the hour decides the art.
            if (repo.schedOn) {
                val hour = Schedule.hourNow(repo)
                val pick = Schedule.artFor(repo, hour)
                if (pick != null) {
                    artSpec = pick.spec
                    android.util.Log.i("AsciiWall", "schedule hour=$hour item=${pick.id}")
                }
            }
            renderer.focusX = fx
            renderer.focusY = fy
            // One line the walkthrough can read, so the wallpaper path is
            // checked and not guessed.
            android.util.Log.i(
                "AsciiWall",
                "applied fit=${renderer.fit} scan=${renderer.scanOn}/${renderer.scanAmount.roundToInt()} " +
                    "glow=${renderer.glowOn}/${renderer.glowAmount.roundToInt()} " +
                    "vignette=${renderer.vignetteOn}/${renderer.vignetteAmount.roundToInt()} " +
                    "art=$artSpec"
            )
            if (!loggedActive) {
                loggedActive = true
                android.util.Log.i("AsciiWall", "wallpaper active")
            }

            val key = "$artSpec@$fx,$fy"
            if (key != currentArt) {
                currentArt = key
                when (val source = Art.loadSource(applicationContext, artSpec)) {
                    is ArtSource.Still -> {
                        renderer.setAnimatedSource(null)
                        renderer.setSource(source.bitmap)
                    }
                    is ArtSource.Anim -> {
                        renderer.setSource(null)
                        renderer.setAnimatedSource(source.frames, source.delays)
                    }
                    null -> renderer.setSource(null)
                }
                renderer.resetAnimation()
            }
            if (restart) renderer.resetAnimation()
            requestRedraw()
            schedulePlaylist()
        }

        private fun requestRedraw() {
            if (visible && screenOn && surfaceReady) schedule()
        }

        private fun schedule() {
            val h = handler ?: return
            if (loopScheduled) return
            if (!visible || !screenOn || !surfaceReady) return
            loopScheduled = true
            h.postDelayed(tick, renderer.frameDelayMs)
        }

        private fun drawFrame() {
            val holder = surfaceHolder
            var canvas: Canvas? = null
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    canvas = holder.lockHardwareCanvas()
                }
            } catch (_: Throwable) {
                canvas = null
            }
            if (canvas == null) {
                canvas = try {
                    holder.lockCanvas()
                } catch (_: Throwable) {
                    null
                }
            }
            if (canvas == null) return
            val now = SystemClock.uptimeMillis()
            try {
                renderer.render(canvas, canvas.width, canvas.height, now)
            } catch (_: Throwable) {
                // A dead surface must not kill the engine.
                return
            } finally {
                try {
                    holder.unlockCanvasAndPost(canvas)
                } catch (_: Throwable) {
                }
            }
            // Cumulative frame count and the rate over about three seconds.
            frameTotal++
            fpsFrames++
            if (fpsStart == 0L) fpsStart = now
            val span = now - fpsStart
            if (span >= 3000L) {
                val fps = fpsFrames * 1000f / span
                android.util.Log.i(
                    "AsciiWall",
                    String.format(
                        java.util.Locale.US, "engine frames=%d fps=%.1f", frameTotal, fps
                    )
                )
                fpsStart = now
                fpsFrames = 0
            }
        }
    }
}
