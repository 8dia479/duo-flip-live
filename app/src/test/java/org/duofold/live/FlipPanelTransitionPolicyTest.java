package org.duofold.live;

import org.junit.Test;
import static org.junit.Assert.*;

public class FlipPanelTransitionPolicyTest {
    private static final int AUTO = FlipPanelTransitionPolicy.AUTO;
    private static final int DUAL = FlipPanelTransitionPolicy.DUAL;
    private static final int CLOSED = FlipPanelTransitionPolicy.CLOSED;

    private static int sweep(int mode, float... angles) {
        for (float angle : angles) mode = FlipPanelTransitionPolicy.next(mode, angle);
        return mode;
    }

    @Test public void midTravelRequestsBothPanelsInEitherDirection() {
        assertEquals(DUAL, sweep(AUTO, 0f, 5f, 20f));
        assertEquals(DUAL, sweep(AUTO, 180f, 170f, 150f));
    }

    @Test public void restingEndpointsReleaseEvenWhenSensorStopsShort() {
        assertEquals(AUTO, sweep(AUTO, 90f, 150f, 176f));
        assertEquals(CLOSED, sweep(AUTO, 90f, 30f, 7.5f));
        assertEquals(AUTO, sweep(AUTO, 2.5f, 0f));
        assertEquals(DUAL, sweep(CLOSED, 0f, 12f, 15f));
        assertEquals(AUTO, sweep(CLOSED, 180f));
        assertEquals(AUTO, sweep(AUTO, 176f, 178f));
    }

    @Test public void hysteresisPreventsChatterAroundTheEndpoints() {
        assertEquals(DUAL, sweep(DUAL, 170f));
        assertEquals(AUTO, sweep(AUTO, 170f));
        assertEquals(DUAL, sweep(DUAL, 9f));
        assertEquals(AUTO, sweep(AUTO, 9f));
    }

    @Test public void invalidSamplesDoNotChangeTheCurrentState() {
        assertEquals(DUAL, sweep(DUAL, Float.NaN, 181f, -1f));
        assertEquals(AUTO, sweep(AUTO, Float.NaN, 181f, -1f));
    }

    @Test public void overrideAndStateOutputIsParsed() {
        assertEquals(4, FlipPanelStateController.activeOverride("Committed state: 4\nBase state: 0\nOverride state: 4"));
        assertEquals(4, FlipPanelStateController.activeOverride("Override state: DeviceState{identifier=4, name='X'}"));
        assertEquals(0, FlipPanelStateController.baseState("Committed state: 4\nBase state: 0\nOverride state: 4"));
        assertEquals(-1, FlipPanelStateController.activeOverride("Committed state: 0\nBase state: 0"));
        assertEquals(5, FlipPanelStateController.findDualState(
                "DeviceState{identifier=0, name='CLOSED'}\nDeviceState{identifier=5, name='CONCURRENT_INNER_DEFAULT'}"));
        assertEquals(-1, FlipPanelStateController.findDualState("DeviceState{identifier=0, name='CLOSED'}"));
    }
}
