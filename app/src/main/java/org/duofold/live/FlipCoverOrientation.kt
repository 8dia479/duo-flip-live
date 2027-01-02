package org.duofold.live

import android.content.Context
import android.content.pm.ActivityInfo
import android.view.Display

/**
 * Samsung shows the cover upright when it is the primary display, but may drive it in its
 * native mounting angle as the second display while folding. Learn the upright rotation
 * from the closed phone and report how far the second-display image must be turned.
 */
internal object FlipCoverOrientation {
    private const val KEY = "flip_cover_upright_rotation"
    const val USER_KEY = "flip_cover_screen_trim"
    const val DEFAULT_TURNS = 0

    fun isCover(display: Display): Boolean {
        val mode = display.mode
        val long = maxOf(mode.physicalWidth, mode.physicalHeight)
        return long > 0 && minOf(mode.physicalWidth, mode.physicalHeight).toFloat() / long >= .7f
    }

    fun observe(context: Context, primary: Display?) {
        val angle = LiveAngles.currentAngle()
        if (primary == null || primary.state != Display.STATE_ON || !isCover(primary) || !angle.isFinite() || angle > 3f) return
        val prefs = context.getSharedPreferences("standalone", 0)
        if (prefs.getInt(KEY, -1) == primary.rotation) return
        prefs.edit().putInt(KEY, primary.rotation).apply()
        RecoveryLog.add("Flip cover upright rotation learned: ${primary.rotation}")
    }

    /**
     * Ask the window manager to turn the real second-display cover. Unlike a redrawn image this
     * also covers the lock screen and protected apps, and it ends by itself with the overlay.
     */
    fun requestedOrientation(context: Context, display: Display): Int {
        if (display.displayId != 1 || !isCover(display)) return ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        val prefs = context.getSharedPreferences("standalone", 0)
        val target = FlipPreviewPolicy.coverTargetRotation(prefs.getInt(KEY, -1), prefs.getInt(USER_KEY, DEFAULT_TURNS))
        return FlipPreviewPolicy.orientationFor(display.mode.physicalWidth, display.mode.physicalHeight, target)
    }

    /** Clockwise quarter turns for the image on [display]; the primary cover is already upright. */
    fun turns(context: Context, display: Display?): Int {
        if (display == null || display.displayId != 1) return 0
        val prefs = context.getSharedPreferences("standalone", 0)
        return FlipPreviewPolicy.contentTurns(prefs.getInt(KEY, -1), display.rotation, prefs.getInt(USER_KEY, DEFAULT_TURNS))
    }
}
