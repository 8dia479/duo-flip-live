package org.duofold.live;

import org.junit.Test;
import static org.junit.Assert.*;

public class FlipCoverCurtainTest {
    private static final int NORMAL = FlipCoverCurtain.NORMAL, DUAL = FlipCoverCurtain.DUAL, SWITCHING = FlipCoverCurtain.SWITCHING;

    private static float alpha(int phase, boolean dark, boolean turned, long since, long image) {
        return FlipCoverCurtain.alpha(phase, dark, turned, since, image);
    }

    @Test public void litUprightCoverIsNeverHidden() {
        for (int phase : new int[]{NORMAL, DUAL, SWITCHING})
            for (long since : new long[]{-1L, 0L, 100L, 5_000L}) assertEquals(0f, alpha(phase, false, false, since, -1L), 0f);
    }

    @Test public void closingKeepsTheTurnedImageVisibleThroughout() {
        for (int phase : new int[]{DUAL, SWITCHING, NORMAL}) assertEquals(0f, alpha(phase, false, true, 0L, 900L), 0f);
    }

    @Test public void unlitCoverFadesInOnceReady() {
        assertEquals(1f, alpha(SWITCHING, true, false, 0L, -1L), 0f);
        assertEquals(1f, alpha(DUAL, true, true, 50L, -1L), 0f);
        assertEquals(1f, alpha(DUAL, true, true, 90L, 0L), 0f);
        assertEquals(0f, alpha(DUAL, true, true, 300L, FlipCoverCurtain.OPEN_MS), 0f);
        assertEquals(0f, alpha(DUAL, true, false, FlipCoverCurtain.OPEN_MS, -1L), 0f);
    }

    @Test public void neverStaysBlackWithoutAnImage() {
        assertEquals(1f, alpha(NORMAL, false, true, 100L, -1L), 0f);
        for (int phase : new int[]{DUAL, NORMAL}) assertEquals(0f, alpha(phase, true, true, FlipCoverCurtain.MAX_WAIT_MS, -1L), 0f);
    }
}
