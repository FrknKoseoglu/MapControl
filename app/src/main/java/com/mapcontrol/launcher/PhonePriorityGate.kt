package com.mapcontrol.launcher

/**
 * Telefon önceliğinin (Bluetooth'a otomatik geçiş) tek kapısı: yalnız launcher modu açıkken ve kullanıcı ayarı açıkken çalışır.
 * Launcher modunu hiç açmamış kullanıcıda ses kaynağı kendiliğinden değişmez.
 */
internal object PhonePriorityGate {
    /**
     * [yieldToProjection]: Android Auto/CarPlay bağlı ve "Android Auto öncelikli" açık. O zaman medya ve arama sesi
     * projeksiyonundur; BT müzik odağı / MUSIC_PLAY göndermek arama sesini ve mikrofonu bozabilir.
     */
    fun allowed(launcherMode: Boolean, prefOn: Boolean, yieldToProjection: Boolean = false): Boolean =
        launcherMode && prefOn && !yieldToProjection
}
