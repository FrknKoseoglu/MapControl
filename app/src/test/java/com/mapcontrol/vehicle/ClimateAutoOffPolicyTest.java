package com.mapcontrol.vehicle;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ClimateAutoOffPolicyTest {

    private static ClimateAutoOffPolicy idle() {
        ClimateAutoOffPolicy p = new ClimateAutoOffPolicy();
        p.onPower(0, false);
        p.onTrigger(0, false);
        return p;
    }

    @Test
    public void keyThatWokeClimateTurnsItOffAgain() {
        // Klima kapalı; buğuya basıldı (24 önce, 18 hemen ardından), sonra buğu kapatıldı.
        ClimateAutoOffPolicy p = idle();
        assertFalse(p.onTrigger(10_000, true));
        p.onPower(10_150, true);
        assertTrue(p.isArmed());
        assertTrue(p.onTrigger(60_000, false));
    }

    @Test
    public void powerNotifiedBeforeKeyStillCounts() {
        ClimateAutoOffPolicy p = idle();
        p.onPower(10_000, true);
        assertFalse(p.onTrigger(10_200, true));
        assertTrue(p.onTrigger(60_000, false));
    }

    @Test
    public void climateAlreadyOnIsLeftAlone() {
        // Klima güç düğmesiyle açılmıştı; A/C açılıp kapatılınca fan çalışmaya devam etmeli.
        ClimateAutoOffPolicy p = idle();
        p.onPower(1_000, true);
        assertFalse(p.onTrigger(30_000, true));
        p.onPower(30_100, true);
        assertFalse(p.onTrigger(60_000, false));
    }

    @Test
    public void climateTurnedOffMeanwhileDoesNothing() {
        ClimateAutoOffPolicy p = idle();
        p.onTrigger(10_000, true);
        p.onPower(10_100, true);
        p.onPower(40_000, false);
        assertFalse(p.onTrigger(60_000, false));
    }

    @Test
    public void lateUnrelatedPowerOnDoesNotArm() {
        // Tuştan çok sonra güç düğmesiyle açıldı: kullanıcı klimayı ayrıca istedi.
        ClimateAutoOffPolicy p = idle();
        p.onPower(10_000, true);
        p.onPower(12_000, false);
        p.onPower(20_000, true);
        assertFalse(p.onTrigger(40_000, true));
        assertFalse(p.onTrigger(60_000, false));
    }

    @Test
    public void firstNotificationsAreOnlyBaseline() {
        // Abonelikte ilk gelen "açık" değerleri tuşa basış sayılmaz.
        ClimateAutoOffPolicy p = new ClimateAutoOffPolicy();
        p.onTrigger(0, true);
        p.onPower(10, true);
        assertFalse(p.isArmed());
        assertFalse(p.onTrigger(60_000, false));
    }

    @Test
    public void unknownPowerDoesNotFire() {
        ClimateAutoOffPolicy p = new ClimateAutoOffPolicy();
        p.onTrigger(0, false);
        p.onTrigger(1_000, true);
        assertFalse(p.onTrigger(60_000, false));
    }

    @Test
    public void resetForgetsArmedState() {
        ClimateAutoOffPolicy p = idle();
        p.onTrigger(10_000, true);
        p.onPower(10_100, true);
        p.reset();
        p.onTrigger(50_000, true);
        assertFalse(p.onTrigger(60_000, false));
    }

    @Test
    public void readValues() {
        assertTrue(ClimateAutoOffPolicy.isOn(1));
        assertFalse(ClimateAutoOffPolicy.isOn(0));
        assertFalse(ClimateAutoOffPolicy.isOn(2));
    }
}
