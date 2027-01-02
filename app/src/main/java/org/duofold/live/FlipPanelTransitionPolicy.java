package org.duofold.live;

/** Opt-in: keeps both built-in Flip panels powered while the hinge is clearly mid-travel. */
public final class FlipPanelTransitionPolicy {
    public static final int AUTO = 0;
    public static final int DUAL = 1;

    // Release well inside each endpoint: a resting hinge may never report exactly 0 or 180.
    private static final float ENGAGE_ABOVE = 6f;
    private static final float ENGAGE_BELOW = 165f;
    private static final float RELEASE_CLOSED_AT = 3f;
    private static final float RELEASE_OPEN_AT = 172f;

    private FlipPanelTransitionPolicy() {}

    /** Returns the desired mode; invalid samples never change the current mode. */
    public static int next(int current, float angle) {
        if (!Float.isFinite(angle) || angle < 0f || angle > 180f) return current;
        if (current == DUAL) {
            return angle <= RELEASE_CLOSED_AT || angle >= RELEASE_OPEN_AT ? AUTO : DUAL;
        }
        return angle > ENGAGE_ABOVE && angle < ENGAGE_BELOW ? DUAL : AUTO;
    }
}
