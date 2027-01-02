package org.duofold.live;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.*;

public class FlipCaptureTargetsTest {
    @Test public void twoPanelsAlternateSoNeitherStarves() {
        int last = -1;
        int[] turns = new int[2];
        for (int i = 0; i < 20; i++) {
            last = FlipCaptureTargets.next(last, Arrays.asList(1, 0));
            turns[last]++;
        }
        assertArrayEquals(new int[]{10, 10}, turns);
    }

    @Test public void onePoweredPanelGetsEveryTurn() {
        assertEquals(1, FlipCaptureTargets.next(1, Collections.singleton(1)));
        assertEquals(0, FlipCaptureTargets.next(1, Collections.singleton(0)));
    }

    @Test public void noPanelOrUnsupportedDisplayIsNotCaptured() {
        assertEquals(-1, FlipCaptureTargets.next(0, Collections.emptyList()));
        assertEquals(-1, FlipCaptureTargets.next(0, Collections.singleton(2)));
    }
}
