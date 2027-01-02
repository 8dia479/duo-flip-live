package org.duofold.live;

/** Keeps both built-in Flip panels powered mid-travel, then hands a closing phone to the cover. */
public final class FlipPanelTransitionPolicy {
    public static final int AUTO = 0;
    public static final int DUAL = 1;
    /** Brief hold after closing: going straight from DUAL to automatic lets One UI sleep the phone. */
    public static final int CLOSED = 2;

    // Release well inside each endpoint: a resting hinge may never report exactly 0 or 180.
    // A closed hinge rests at up to about 6; the first unfolding sample is usually 10 to 13.
    private static final float ENGAGE_ABOVE = 9f;
    private static final float ENGAGE_BELOW = 165f;
    private static final float CLOSED_AT = 8f;
    private static final float RELEASE_OPEN_AT = 172f;

    private FlipPanelTransitionPolicy() {}

    /**
     * Whether to give the phone back to the real cover while both panels are forced on.
     * A start from closed also reads "closed" at first, so without a closing movement
     * the hinge must have been still for a moment.
     */
    public static boolean handToCover(boolean systemClosed, boolean closing, long sinceDualMs, long sinceMoveMs) {
        return systemClosed && (closing || (sinceDualMs >= 1_500L && sinceMoveMs >= 800L));
    }

    /** Angle samples this soon after the lid shut belong to the finished fold. */
    public static boolean lateAfterShut(long shutAtMs, long nowMs) {
        return shutAtMs > 0L && nowMs - shutAtMs < 1_000L;
    }

    /** Returns the desired mode; invalid samples never change the current mode. */
    public static int next(int current, float angle) {
        if (!Float.isFinite(angle) || angle < 0f || angle > 180f) return current;
        if (angle >= RELEASE_OPEN_AT) return AUTO;
        if (current == DUAL) return angle <= CLOSED_AT ? CLOSED : DUAL;
        return angle > ENGAGE_ABOVE && angle < ENGAGE_BELOW ? DUAL : current;
    }
}
