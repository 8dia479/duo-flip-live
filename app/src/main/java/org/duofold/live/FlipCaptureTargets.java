package org.duofold.live;

import java.util.Collection;

/** Fair turn-taking for the single capture worker when both Flip panels host a renderer. */
final class FlipCaptureTargets {
    private FlipCaptureTargets() {}

    /** Next powered panel after {@code last}, or -1 when no panel can be captured. */
    static int next(int last, Collection<Integer> available) {
        int lowest = -1;
        int following = -1;
        for (int id : available) {
            if (id < 0 || id > 1) continue;
            if (lowest < 0 || id < lowest) lowest = id;
            if (id > last && (following < 0 || id < following)) following = id;
        }
        return following >= 0 ? following : lowest;
    }
}
