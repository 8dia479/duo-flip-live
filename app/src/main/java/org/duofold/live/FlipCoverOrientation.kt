package org.duofold.live

import android.content.Context
import android.os.SystemClock
import android.view.Display
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * While Duo forces both panels on, Samsung draws the cover half a turn away from the way a
 * folded phone is read. Only then may Duo cover it with a turned image: the normal closed
 * cover is already upright, and an image on top of it would hide it and misplace touches.
 */
internal object FlipCoverOrientation {
    const val USER_KEY = "flip_cover_screen_trim"
    const val DEFAULT_TURNS = 0

    /** True only while the dual-panel override is actually applied. Written on the main thread. */
    var dualApplied by mutableStateOf(false)
        private set
    /** Cover images captured before this moment show the other orientation. */
    @Volatile var changedAtMs = 0L
        private set

    fun markDualApplied(value: Boolean) {
        if (dualApplied == value) return
        changedAtMs = SystemClock.elapsedRealtime()
        dualApplied = value
        RecoveryLog.add("Flip cover image turned: $value")
        GlassFrames.requestFreshCapture()
    }

    /** Clockwise quarter turns for the image on [display]. */
    fun turns(context: Context, display: Display?): Int {
        val active = dualApplied
        if (display == null || display.displayId != 1) return 0
        return FlipPreviewPolicy.contentTurns(active,
            context.getSharedPreferences("standalone", 0).getInt(USER_KEY, DEFAULT_TURNS))
    }
}
