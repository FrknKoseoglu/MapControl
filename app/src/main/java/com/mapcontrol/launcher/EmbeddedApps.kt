package com.mapcontrol.launcher

import android.content.Context
import android.content.SharedPreferences

/**
 * "Alt çubukla açılan uygulamalar": kullanıcının seçtiği uygulamalar öndeyken launcher'ın alt çubuğu ([OurBottomBar]) ekranın
 * altında kalır ([EmbeddedBarOverlay]); böylece uygulama launcher'ın içinde açılmış gibi görünür, çubuktaki ana ekran,
 * uygulamalar, klima, ayarlar ve telefon düğmeleri kullanılmaya devam eder. Seçim `|` ile ayrılmış paket listesidir, profilden
 * bağımsızdır (aynı araçta herkes için aynı uygulamalar).
 */
internal object EmbeddedApps {
    private const val PREFS_NAME = "launcher_settings"
    private const val KEY = "embedded_apps"
    private const val SEPARATOR = "|"

    /** Katmandan launcher'a dönerken açılacak sayfa (ör. uygulama tepsisi); [MapLaunch.launchHome]. */
    const val EXTRA_BAR_ACTION = "launcher_bar_action"
    const val BAR_ACTION_APPS = "apps"
    const val BAR_ACTION_PHONE = "phone"

    fun parse(raw: String?): Set<String> =
        raw.orEmpty().split(SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }.toCollection(LinkedHashSet())

    fun encode(packages: Set<String>): String = packages.joinToString(SEPARATOR)

    /** Seçiliyse çıkarır, değilse ekler. */
    fun toggle(packages: Set<String>, pkg: String): Set<String> =
        if (pkg in packages) packages - pkg else packages + pkg

    fun load(context: Context): Set<String> = parse(prefs(context).getString(KEY, null))

    fun save(context: Context, packages: Set<String>) {
        prefs(context).edit().putString(KEY, encode(packages)).apply()
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}

/** Katmanın görünürlük kuralı (Android'e bağlı değil; JVM'de sınanır). */
internal object EmbeddedBarPolicy {

    /**
     * Öne pencere geldi: katman gösterilsin mi (true), gizlensin mi (false), değişmesin mi (null).
     *  - Launcher modu kapalıysa ya da seçili uygulama yoksa her zaman gizli.
     *  - Uygulama penceresi değilse (klavye, sistem paneli, açılır pencere, bizim katmanımız) değişmez.
     *  - Bizim paketimiz (launcher, MapControl ekranları) öndeyse gizli: launcher'ın kendi çubuğu var.
     *  - Başka uygulama: seçiliyse görünür, değilse gizli.
     */
    fun decide(pkg: String, ownPackage: String, appWindow: Boolean, launcherMode: Boolean, selected: Set<String>): Boolean? {
        if (!launcherMode || selected.isEmpty()) return false
        if (!appWindow) return null
        if (pkg == ownPackage) return false
        return pkg in selected
    }

    /**
     * Katman yüksekliği (px): sistem gezinme çubuğunun yüksekliği (seçili uygulama onun üstünde biter; katman tam onu örter, içerik
     * kaplanmaz). Bilinmiyorsa launcher çubuğunun yüksekliği.
     */
    fun heightPx(navBarPx: Int, fallbackPx: Int): Int = if (navBarPx > 0) navBarPx else fallbackPx

    /** Çubuk içeriği katmana sığmazsa küçültme oranı (en çok 1; çok küçük katmanda bile okunur kalsın diye alt sınır). */
    fun scale(availablePx: Int, naturalPx: Int): Float {
        if (availablePx <= 0 || naturalPx <= 0) return 1f
        return (availablePx.toFloat() / naturalPx).coerceIn(MIN_SCALE, 1f)
    }

    const val MIN_SCALE = 0.5f
}
