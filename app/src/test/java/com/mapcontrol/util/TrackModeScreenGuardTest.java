package com.mapcontrol.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TrackModeScreenGuardTest {

    @Test
    public void trackModeWindow_matchesKnownPackagesAndActivity() {
        assertTrue(TrackModeScreenGuard.isTrackModeWindow("com.desaysv.trackmode", "x"));
        assertTrue(TrackModeScreenGuard.isTrackModeWindow("com.desaysv.svtrackmode", null));
        assertTrue(TrackModeScreenGuard.isTrackModeWindow("com.chery.trackmode.app", null));
        assertTrue(TrackModeScreenGuard.isTrackModeWindow("com.unknown", "com.desaysv.svtrackmode.TrackModeActivity"));
        assertFalse(TrackModeScreenGuard.isTrackModeWindow("com.desaysv.vehiclesetting", "SettingActivity"));
        assertFalse(TrackModeScreenGuard.isTrackModeWindow(null, null));
    }

    @Test
    public void previousCandidate_skipsOverlaysAndTrackMode() {
        assertTrue(TrackModeScreenGuard.isCandidatePrevious("com.mapcontrol", "com.mapcontrol.ui.activity.MainActivity"));
        assertTrue(TrackModeScreenGuard.isCandidatePrevious("ru.yandex.yandexmaps", null));
        assertFalse(TrackModeScreenGuard.isCandidatePrevious("com.desaysv.trackmode", "TrackModeActivity"));
        assertFalse(TrackModeScreenGuard.isCandidatePrevious("com.android.systemui", "x"));
        assertFalse(TrackModeScreenGuard.isCandidatePrevious("com.desaysv.vehiclesetting",
                "com.desaysv.vehiclesetting.ui.dialog.DriveModeDialog$VideoContainer"));
        assertFalse(TrackModeScreenGuard.isCandidatePrevious("com.mapcontrol", "android.widget.FrameLayout"));
        assertFalse(TrackModeScreenGuard.isCandidatePrevious(null, null));
    }

    @Test
    public void methodCycle_wrapsAround() {
        assertEquals(1, TrackModeScreenGuard.nextMethod(0));
        assertEquals(0, TrackModeScreenGuard.nextMethod(TrackModeScreenGuard.METHOD_COUNT - 1));
    }
}
