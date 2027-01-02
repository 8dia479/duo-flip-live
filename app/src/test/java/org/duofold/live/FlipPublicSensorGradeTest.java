package org.duofold.live;

import org.junit.Test;
import static org.junit.Assert.*;

public class FlipPublicSensorGradeTest {
    private static final long MS = 1_000_000L;

    @Test public void postureOnlySensorNeverCountsAsFine() {
        FlipPublicSensorGrade grade = new FlipPublicSensorGrade();
        long t = MS;
        for (float angle : new float[]{180f, 90f, 0f, 90f, 180f, 90f}) assertFalse(grade.add(angle, t += 200 * MS));
    }

    @Test public void continuousSensorIsRecognisedAndRemembered() {
        FlipPublicSensorGrade grade = new FlipPublicSensorGrade();
        assertFalse(grade.add(180f, 10 * MS));
        assertFalse(grade.add(178f, 30 * MS));
        assertTrue(grade.add(175f, 50 * MS));
        assertTrue(grade.add(120f, 5_000 * MS));
    }
}
