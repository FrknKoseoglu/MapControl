package com.mapcontrol.vehicle;

/**
 * "Tuş kapanınca fanı da kapat" kararı (SAF, birim testli; VDBus'a dokunmaz). Tetik başına bir örnek kullanılır:
 * ön cam buğu çözücü (HVAC 24) ve A/C tuşu (HVAC 1).
 *
 * <p>Sorun (araçta görüldü): klima kapalıyken buğu çözücüye ya da A/C tuşuna basınca ECU klima gücünü (HVAC 18) açar.
 * Tuş tekrar basılıp kapanınca buğu / kompresör kapanır ama klima gücü açık kalır: fan, son yönde (ayak / yüz)
 * üflemeye devam eder.
 *
 * <p>Kural: tetik açıldığında klima kapalıydıysa ya da klimayı o tuş açtıysa (güç {@link #PAIR_MS} içinde açıldı), tetik
 * kapanınca klima da kapatılır (18 ← 2). Klima tuştan önce zaten açıksa (kullanıcı güç düğmesiyle / AUTO ile açmış)
 * dokunulmaz. Arada klima kapandıysa yapacak iş yoktur.
 */
public final class ClimateAutoOffPolicy {

    /** Tuş ile klima gücü değişimi arasında tanınan süre (bildirim sırası her iki yönde de olabilir). */
    public static final long PAIR_MS = 3_000L;

    /** Tetik kapandıktan sonra güç tekrar okunup ancak hâlâ açıksa kapatılır (ECU kendi kapattıysa yazılmaz). */
    public static final long CHECK_DELAY_MS = 1_500L;

    /** HVAC 24 / HVAC 1 / HVAC 18 okuması: 1 açık; 0 ve 2 kapalı. */
    public static boolean isOn(int raw) {
        return raw == 1;
    }

    private Boolean power;
    private long powerOnAt = -1;
    private Boolean trigger;
    private long triggerOnAt = -1;
    private boolean armed;

    public boolean isArmed() {
        return armed;
    }

    /** HVAC 18 bildirimi. */
    public void onPower(long t, boolean on) {
        Boolean was = power;
        power = on;
        if (on && Boolean.FALSE.equals(was)) {
            powerOnAt = t;
            // Tetik bildirimi güçten önce geldi: güç tuşla birlikte açıldı.
            if (Boolean.TRUE.equals(trigger) && triggerOnAt >= 0 && t - triggerOnAt <= PAIR_MS) {
                armed = true;
            }
        } else if (!on) {
            // Klima zaten kapandı (kullanıcı ya da ECU): yapacak iş kalmadı.
            armed = false;
        }
    }

    /**
     * Tetik bildirimi (HVAC 24 ya da 1).
     *
     * @return tetik kapandı ve klima kapatılmalı mı ({@link #CHECK_DELAY_MS} sonra güç hâlâ açıksa)
     */
    public boolean onTrigger(long t, boolean on) {
        Boolean was = trigger;
        trigger = on;
        if (on && Boolean.FALSE.equals(was)) {
            triggerOnAt = t;
            boolean poweredByKey = powerOnAt >= 0 && t - powerOnAt <= PAIR_MS;
            armed = Boolean.FALSE.equals(power) || poweredByKey;
            return false;
        }
        if (!on && Boolean.TRUE.equals(was)) {
            boolean fire = armed && Boolean.TRUE.equals(power);
            armed = false;
            return fire;
        }
        return false;
    }

    /** Bağlantı koptu / yeniden abonelik: eski kenarlar yeni bir basış sayılmasın. */
    public void reset() {
        power = null;
        powerOnAt = -1;
        trigger = null;
        triggerOnAt = -1;
        armed = false;
    }
}
