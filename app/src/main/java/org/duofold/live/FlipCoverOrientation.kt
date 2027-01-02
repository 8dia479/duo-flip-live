package org.duofold.live

import android.content.Context
import android.os.Handler
import android.os.Looper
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

    /** [FlipCoverCurtain] phase reported by the panel controller. Written on the main thread. */
    var phase by mutableStateOf(FlipCoverCurtain.NORMAL)
        private set
    private var fromDual by mutableStateOf(false)
    /** The overlay must stay opaque: turned image, curtain, or the curtain's fade-out. */
    var covering by mutableStateOf(false)
        private set
    private var changedAtMs = -1L
    private val main = Handler(Looper.getMainLooper())
    private val uncover = Runnable { covering = false }

    fun markPhase(value: Int, rotation: Int = -1) {
        if (phase == value) return
        fromDual = phase == FlipCoverCurtain.DUAL
        changedAtMs = SystemClock.elapsedRealtime()
        phase = value
        covering = true
        main.removeCallbacks(uncover)
        if (value == FlipCoverCurtain.NORMAL) main.postDelayed(uncover, FlipCoverCurtain.SETTLE_MS + FlipCoverCurtain.OPEN_MS + 30L)
        RecoveryLog.add("Flip cover phase: $value; cover rotation=$rotation")
        GlassFrames.requestFreshCapture()
    }

    /** Cover images captured before the latest switch show the other orientation. */
    fun currentImage(stamp: Long): Boolean = changedAtMs < 0L || stamp >= changedAtMs + when (phase) {
        FlipCoverCurtain.DUAL -> FlipCoverCurtain.CAPTURE_SETTLE_MS
        FlipCoverCurtain.SWITCHING -> if (fromDual) -10_000L else 0L
        else -> FlipCoverCurtain.SETTLE_MS
    }

    fun curtain(display: Display?, imageAtMs: Long): Float {
        if (display == null || display.displayId != 1 || !covering) return 0f
        val now = SystemClock.elapsedRealtime()
        return FlipCoverCurtain.alpha(phase, fromDual, if (changedAtMs < 0L) -1L else now - changedAtMs,
            if (imageAtMs <= 0L) -1L else now - imageAtMs)
    }

    /** Clockwise quarter turns for the image on [display]. */
    fun turns(context: Context, display: Display?): Int {
        val active = phase == FlipCoverCurtain.DUAL || (phase == FlipCoverCurtain.SWITCHING && fromDual)
        if (display == null || display.displayId != 1) return 0
        return FlipPreviewPolicy.contentTurns(active,
            context.getSharedPreferences("standalone", 0).getInt(USER_KEY, DEFAULT_TURNS))
    }
}
