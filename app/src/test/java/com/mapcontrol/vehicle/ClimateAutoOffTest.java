package com.mapcontrol.vehicle;

import static org.junit.Assert.assertEquals;

import com.desaysv.ivi.extra.project.carinfo.HvacID;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

public class ClimateAutoOffTest {

    private final List<String> fired = new ArrayList<>();
    private boolean enabled = true;

    private ClimateAutoOff idle() {
        ClimateAutoOff a = new ClimateAutoOff(new ClimateAutoOff.Actions() {
            @Override
            public boolean enabled() {
                return enabled;
            }

            @Override
            public void schedulePowerOff(String reason, long delayMs) {
                fired.add(reason);
            }
        });
        a.onHvac(0, HvacID.ID_AC_WORKING, 0);
        a.onHvac(0, HvacID.ID_AC_MAX_FRONT_DEFOREST, 2);
        a.onHvac(0, HvacID.ID_AC_STATE, 2);
        return a;
    }

    @Test
    public void defrostOnOffWithClimateOffTurnsFanOff() {
        ClimateAutoOff a = idle();
        a.onHvac(10_000, HvacID.ID_AC_MAX_FRONT_DEFOREST, 1);
        a.onHvac(10_050, HvacID.ID_AC_STATE, 1);
        a.onHvac(10_100, HvacID.ID_AC_WORKING, 1);
        a.onHvac(10_100, HvacID.ID_AC_WORKING, 1); // tekrar eden bildirim
        a.onHvac(60_000, HvacID.ID_AC_MAX_FRONT_DEFOREST, 2);
        a.onHvac(60_050, HvacID.ID_AC_STATE, 2);
        // İkisi de tetikler; ikinci kapatma gücü kapalı okuyup yazmaz.
        assertEquals(java.util.Arrays.asList("defrost", "ac"), fired);
    }

    @Test
    public void acKeyWithClimateOffTurnsFanOff() {
        ClimateAutoOff a = idle();
        a.onHvac(10_000, HvacID.ID_AC_STATE, 1);
        a.onHvac(10_100, HvacID.ID_AC_WORKING, 1);
        a.onHvac(60_000, HvacID.ID_AC_STATE, 2);
        assertEquals(java.util.Collections.singletonList("ac"), fired);
    }

    @Test
    public void disabledSettingWritesNothing() {
        enabled = false;
        ClimateAutoOff a = idle();
        a.onHvac(10_000, HvacID.ID_AC_STATE, 1);
        a.onHvac(10_100, HvacID.ID_AC_WORKING, 1);
        a.onHvac(60_000, HvacID.ID_AC_STATE, 2);
        assertEquals(java.util.Collections.<String>emptyList(), fired);
    }

    @Test
    public void unrelatedIdsAreIgnored() {
        ClimateAutoOff a = idle();
        a.onHvac(10_000, HvacID.ID_AC_BLOW_SPEED_LEVEL, 5);
        assertEquals(java.util.Collections.<String>emptyList(), fired);
    }
}
