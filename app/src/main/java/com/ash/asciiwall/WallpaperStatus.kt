package com.ash.asciiwall

import android.app.WallpaperManager
import android.content.Context

/**
 * Small helpers around the live wallpaper: whether our service is the current
 * wallpaper, and a bridge that re-applies the current settings through the
 * same apply path the wallpaper engine uses.
 */
object WallpaperStatus {

    fun isActive(packageName: String, infoPackage: String?): Boolean =
        !infoPackage.isNullOrEmpty() && infoPackage == packageName

    fun isActive(context: Context): Boolean {
        return try {
            val info = WallpaperManager.getInstance(context).wallpaperInfo
            isActive(context.packageName, info?.packageName)
        } catch (_: Throwable) {
            false
        }
    }
}

object WallpaperBridge {

    /** Set by the live engine while it exists. */
    @Volatile
    var reapply: (() -> Unit)? = null

    /** Re-applies the current style now; falls back to a pref touch. */
    fun reapplyNow(context: Context) {
        val action = reapply
        if (action != null) {
            action()
            return
        }
        context.getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE).edit()
            .putLong("wallpaper_reapply", System.nanoTime())
            .apply()
    }
}
