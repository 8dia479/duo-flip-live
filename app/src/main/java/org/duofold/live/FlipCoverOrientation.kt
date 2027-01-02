package org.duofold.live

import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * On Flip 6 the cover is always display 1. Closed and at rest it uses rotation 0; while both panels
 * are on, and for up to two seconds after closing, Samsung keeps it at rotation 2, upside down for
 * a folded phone. The overlay asks for a fixed rotation 0. Where that is not honoured, a turned
 * image covers the screen for exactly as long as the reported rotation is wrong.
 */
internal object FlipCoverOrientation {
    const val USER_KEY = "flip_cover_screen_trim"
    const val DEFAULT_TURNS = 0
    private const val LINGER_MS = 2_500L

    /** [FlipCoverCurtain] phase reported by the panel controller. Written on the main thread. */
    var phase by mutableIntStateOf(FlipCoverCurtain.NORMAL)
        private set
    /** A panel switch is in progress or has just ended; outside it Duo never covers the screen. */
    var covering by mutableStateOf(false)
        private set
    private var rotation by mutableIntStateOf(0)
    private var dark = false
    private var changedAtMs = -1L
    private val main = Handler(Looper.getMainLooper())
    private val uncover = Runnable { covering = false }

    fun isCover(display: Display): Boolean {
        val mode = display.mode
        val long = maxOf(mode.physicalWidth, mode.physicalHeight)
        return long > 0 && minOf(mode.physicalWidth, mode.physicalHeight).toFloat() / long >= .7f
    }

    /** Applies to the cover only while the overlay is attached; nothing is stored in the system. */
    fun requestedOrientation(display: Display): Int =
        if (display.displayId == 1 && isCover(display))
            FlipPreviewPolicy.uprightOrientation(display.mode.physicalWidth, display.mode.physicalHeight)
        else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

    fun observeRotation(display: Display) {
        if (display.displayId != 1 || !isCover(display) || rotation == display.rotation) return
        rotation = display.rotation
        RecoveryLog.add("Flip cover rotation changed: $rotation; phase=$phase")
        GlassFrames.requestFreshCapture()
    }

    fun markPhase(value: Int, cover: Display? = null) {
        if (phase == value) return
        if (value == FlipCoverCurtain.SWITCHING && phase == FlipCoverCurtain.NORMAL)
            dark = cover != null && cover.state != Display.STATE_ON
        if (value == FlipCoverCurtain.NORMAL) dark = false
        changedAtMs = SystemClock.elapsedRealtime()
        phase = value
        covering = true
        main.removeCallbacks(uncover)
        if (value == FlipCoverCurtain.NORMAL) main.postDelayed(uncover, LINGER_MS)
        RecoveryLog.add("Flip cover phase: $value; cover rotation=${cover?.rotation ?: -1}; dark=$dark")
        GlassFrames.requestFreshCapture()
    }

    fun curtain(context: Context, display: Display?, imageAtMs: Long): Float {
        if (display == null || display.displayId != 1 || !covering) return 0f
        val now = SystemClock.elapsedRealtime()
        return FlipCoverCurtain.alpha(phase, dark, turns(context, display) != 0,
            if (changedAtMs < 0L) -1L else now - changedAtMs, if (imageAtMs <= 0L) -1L else now - imageAtMs)
    }

    /** Clockwise quarter turns for the image on [display], from its actual current rotation. */
    fun turns(context: Context, display: Display?): Int {
        rotation // Observed, so a system rotation also triggers a redraw.
        if (!covering || display == null || display.displayId != 1) return 0
        return FlipPreviewPolicy.contentTurns(display.rotation,
            context.getSharedPreferences("standalone", 0).getInt(USER_KEY, DEFAULT_TURNS))
    }
}
