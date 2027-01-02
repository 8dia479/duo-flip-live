package org.duofold.live;

/** Learns whether the public hinge sensor moves finely or only jumps between a few postures. */
final class FlipPublicSensorGrade {
    private float previous = Float.NaN;
    private long previousNanos;
    private int smallSteps;
    private boolean fine;

    /** Returns true once two consecutive quick samples differed by no more than 5 degrees. */
    boolean add(float angle, long nanos) {
        if (Float.isFinite(previous) && angle != previous) {
            long gap = nanos - previousNanos;
            smallSteps = gap > 0L && gap <= 300_000_000L && Math.abs(angle - previous) <= 5f ? smallSteps + 1 : 0;
            if (smallSteps >= 2) fine = true;
        }
        previous = angle;
        previousNanos = nanos;
        return fine;
    }

    boolean fine() { return fine; }
}
