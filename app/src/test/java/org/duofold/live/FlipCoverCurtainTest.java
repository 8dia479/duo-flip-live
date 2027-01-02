package org.duofold.live;

import org.junit.Test;
import static org.junit.Assert.*;

public class FlipCoverCurtainTest {
    private static final int NORMAL = FlipCoverCurtain.NORMAL, DUAL = FlipCoverCurtain.DUAL, SWITCHING = FlipCoverCurtain.SWITCHING;

    @Test public void untouchedCoverIsNeverHidden() { assertEquals(0f, FlipCoverCurtain.alpha(NORMAL, false, -1L, -1L), 0f); }

    @Test public void closesBeforeTheSwitchAndStaysShutDuringIt() {
        assertEquals(0f, FlipCoverCurtain.alpha(SWITCHING, true, 0L, 500L), 0f);
        assertEquals(1f, FlipCoverCurtain.alpha(SWITCHING, true, FlipCoverCurtain.CLOSE_MS, 500L), 0f);
        assertEquals(1f, FlipCoverCurtain.alpha(SWITCHING, false, 0L, -1L), 0f);
    }

    @Test public void opensOnlyOnceTheTurnedImageExists() {
        assertEquals(1f, FlipCoverCurtain.alpha(DUAL, false, 900L, -1L), 0f);
        assertEquals(1f, FlipCoverCurtain.alpha(DUAL, false, 900L, 0L), 0f);
        assertEquals(0f, FlipCoverCurtain.alpha(DUAL, false, 900L, FlipCoverCurtain.OPEN_MS), 0f);
    }

    @Test public void alwaysRevealsTheRealCoverAfterClosing() {
        assertEquals(1f, FlipCoverCurtain.alpha(NORMAL, false, FlipCoverCurtain.SETTLE_MS, -1L), 0f);
        assertEquals(0f, FlipCoverCurtain.alpha(NORMAL, false, FlipCoverCurtain.SETTLE_MS + FlipCoverCurtain.OPEN_MS, -1L), 0f);
    }
}
