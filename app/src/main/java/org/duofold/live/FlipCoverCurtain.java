package org.duofold.live;

/**
 * Samsung flips the cover by half a turn when the dual-panel state starts or ends, slightly out of
 * step with Duo's turned image. A short black curtain hides the cover until both agree.
 */
public final class FlipCoverCurtain {
    public static final int NORMAL = 0;
    public static final int DUAL = 1;
    /** The state request is about to be sent or is running. */
    public static final int SWITCHING = 2;

    static final long CLOSE_MS = 70L;
    static final long SETTLE_MS = 250L;
    static final long OPEN_MS = 120L;
    /** Captures right after the switch can still show the previous orientation. */
    static final long CAPTURE_SETTLE_MS = 80L;

    private FlipCoverCurtain() {}

    /**
     * @param sinceMs time since the phase last changed; negative if it never did
     * @param imageMs time since the turned image became available; negative without one
     */
    public static float alpha(int phase, boolean fromDual, long sinceMs, long imageMs) {
        if (sinceMs < 0L) return 0f;
        if (phase == SWITCHING) return fromDual ? clamp(sinceMs / (float) CLOSE_MS) : 1f;
        if (phase == DUAL) return imageMs < 0L ? 1f : 1f - clamp(imageMs / (float) OPEN_MS);
        return 1f - clamp((sinceMs - SETTLE_MS) / (float) OPEN_MS);
    }

    private static float clamp(float value) { return Math.max(0f, Math.min(1f, value)); }
}
