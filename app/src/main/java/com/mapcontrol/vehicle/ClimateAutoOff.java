package com.mapcontrol.vehicle;

import com.desaysv.ivi.extra.project.carinfo.HvacID;

import java.util.HashMap;
import java.util.Map;

/**
 * Buğu çözücü (HVAC 24) ve A/C (HVAC 1) kapanınca, o tuşun açtığı klima gücünü (HVAC 18) kapatır. Kararlar
 * {@link ClimateAutoOffPolicy}'de; burası bildirimleri iki politikaya dağıtır ve gerekirse gecikmeli kapatmayı ister.
 * Tek iş parçacığından (motorun {@code io} yürütücüsü) çağrılır.
 */
final class ClimateAutoOff {

    /** Kapatma: gecikmeden sonra gücü tekrar okuyup hâlâ açıksa 18 ← 2 yazar. */
    interface Actions {
        boolean enabled();

        void schedulePowerOff(String reason, long delayMs);
    }

    private final ClimateAutoOffPolicy defrost = new ClimateAutoOffPolicy();
    private final ClimateAutoOffPolicy ac = new ClimateAutoOffPolicy();
    private final Map<Integer, Integer> last = new HashMap<>();
    private final Actions actions;

    ClimateAutoOff(Actions actions) {
        this.actions = actions;
    }

    /** HVAC bildirimi ya da yoklama değeri. Aynı değerin tekrarı ve ilgisiz kimlikler yok sayılır. */
    void onHvac(long t, int itemId, int raw) {
        if (itemId != HvacID.ID_AC_WORKING && itemId != HvacID.ID_AC_MAX_FRONT_DEFOREST
                && itemId != HvacID.ID_AC_STATE) {
            return;
        }
        Integer previous = last.put(itemId, raw);
        if (previous != null && previous == raw) {
            return;
        }
        boolean on = ClimateAutoOffPolicy.isOn(raw);
        if (itemId == HvacID.ID_AC_WORKING) {
            defrost.onPower(t, on);
            ac.onPower(t, on);
        } else if (itemId == HvacID.ID_AC_MAX_FRONT_DEFOREST) {
            if (defrost.onTrigger(t, on)) {
                fire("defrost");
            }
        } else if (ac.onTrigger(t, on)) {
            fire("ac");
        }
    }

    /** Bağlantı koptu: eski değerler yeni bir basış sayılmasın. */
    void reset() {
        last.clear();
        defrost.reset();
        ac.reset();
    }

    private void fire(String reason) {
        if (actions.enabled()) {
            actions.schedulePowerOff(reason, ClimateAutoOffPolicy.CHECK_DELAY_MS);
        }
    }
}
