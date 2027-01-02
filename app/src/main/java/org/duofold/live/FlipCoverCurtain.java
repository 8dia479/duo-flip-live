package org.duofold.live;

/**
 * Hides the cover only where there is nothing better to show: while an unlit cover powers on, and
 * briefly when it is upside down and no turned image exists yet. A lit, upright cover is never hidden.
 */
public final class FlipCoverCurtain {
    public static final int NORMAL = 0;
    public static final int DUAL = 1;
    /** The state request is about to be sent or is running. */
    public static final int SWITCHING = 2;

    static final long OPEN_MS = 120L;
    static final long MAX_WAIT_MS = 600L;

    private FlipCoverCurtain() {}

    /**
     * @param dark the cover was off when this switch began
     * @param turned the cover is currently drawn in the wrong direction by the system
     * @param sinceMs time since the phase last changed; negative if it never did
     * @param imageMs time since the turned image became available; negative without one
     */
    public static float alpha(int phase, boolean dark, boolean turned, long sinceMs, long imageMs) {
        if (sinceMs < 0L) return 0f;
        if (phase == SWITCHING) return dark ? 1f : 0f;
        if (turned) {
            if (imageMs < 0L) return sinceMs < MAX_WAIT_MS ? 1f : 0f;
            return dark ? 1f - clamp(imageMs / (float) OPEN_MS) : 0f;
        }
        return phase == DUAL && dark ? 1f - clamp(sinceMs / (float) OPEN_MS) : 0f;
    }

    private static float clamp(float value) { return Math.max(0f, Math.min(1f, value)); }
}
