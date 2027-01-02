package org.duofold.live

import android.content.Context
import android.view.Display

/**
 * Samsung shows the cover upright when it is the primary display, but may drive it in its
 * native mounting angle as the second display while folding. Learn the upright rotation
 * from the closed phone and report how far the second-display image must be turned.
 */
internal object FlipCoverOrientation {
    private const val KEY = "flip_cover_upright_rotation"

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

    /** Clockwise quarter turns for the image on [display]; zero until an upright pose is known. */
    fun turns(context: Context, display: Display?): Int {
        if (display == null || display.displayId != 1) return 0
        return FlipPreviewPolicy.contentTurns(
            context.getSharedPreferences("standalone", 0).getInt(KEY, -1), display.rotation)
    }
}
