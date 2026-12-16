package com.mapcontrol.util;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class EseOverlayGuardTest {

    @Test
    public void parseEseState_readsOnlyEseNotification() {
        assertEquals(1, EseOverlayGuard.parseEseState(8199, 2, "{\"EseState\":1}"));
        assertEquals(0, EseOverlayGuard.parseEseState(8199, 2, "{\"EseState\":0}"));
        assertEquals(-1, EseOverlayGuard.parseEseState(8199, 1, "{\"EseState\":1}"));
        assertEquals(-1, EseOverlayGuard.parseEseState(4103, 2, "{\"EseEnterExitState\":0}"));
        assertEquals(-1, EseOverlayGuard.parseEseState(8199, 2, "{\"AvasState\":1}"));
        assertEquals(-1, EseOverlayGuard.parseEseState(8199, 2, "bozuk"));
        assertEquals(-1, EseOverlayGuard.parseEseState(8199, 2, null));
    }

    @Test
    public void exitMessage_matchesOemFormat() {
        assertEquals("{\"EseEnterExitState\":0}", EseOverlayGuard.exitJson());
    }

    @Test
    public void methods_cycleAndDelay() {
        assertEquals(1, EseOverlayGuard.nextMethod(0));
        assertEquals(0, EseOverlayGuard.nextMethod(EseOverlayGuard.METHOD_COUNT - 1));
        assertEquals(EseOverlayGuard.METHOD_CABIN_NOW, EseOverlayGuard.clampMethod(99));
        assertEquals(0L, EseOverlayGuard.delayFor(EseOverlayGuard.METHOD_CABIN_NOW));
        assertEquals(1500L, EseOverlayGuard.delayFor(EseOverlayGuard.METHOD_CABIN_DELAYED));
        assertEquals(4000L, EseOverlayGuard.delayFor(EseOverlayGuard.METHOD_BOTH_LATE));
    }
}
