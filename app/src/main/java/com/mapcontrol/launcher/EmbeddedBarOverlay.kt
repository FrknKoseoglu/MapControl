package com.mapcontrol.launcher

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout

/**
 * Seçili uygulama ([EmbeddedApps]) öndeyken launcher'ın alt çubuğu: erişilebilirlik hizmetinin katman penceresi
 * (`TYPE_ACCESSIBILITY_OVERLAY`). Bu pencere türü sistem gezinme çubuğunun (OEM çubuğu) da üstünde çizilir; katman yüksekliği
 * gezinme çubuğununki kadar olduğu için uygulamanın içeriğini örtmez, yalnız OEM çubuğunun yerini alır. Sonuç: uygulama
 * launcher'ın içinde, bizim çubuğumuzun üstünde açılmış gibi görünür.
 *
 * Görünürlük öndeki pencereye göre ([EmbeddedBarPolicy.decide]); olaylar [com.mapcontrol.service.GlobalBackService]'ten gelir
 * (ana iş parçacığı). Hizmet kapalıysa özellik çalışmaz (ayar sayfası bunu söyler).
 *
 * Bilinen sınır: uygulama gezinme çubuğunu kendisi gizliyorsa (tam ekran video, bazı yansıtma ekranları) katman içeriğin alt
 * şeridini örter.
 */
internal object EmbeddedBarOverlay {
    private const val TAG = "EmbeddedBar"
    private const val WINDOW_TITLE = "MapControlEmbeddedBar"
    /** Launcher'daki gibi yanlarda pay; üst/alt pay çubuğun yüzeyini OEM çubuğu çizgisinden ayırır. */
    private const val SIDE_DP = 24
    private const val VERTICAL_DP = 4
    /** Çubuk düğmeleri 80 dp; altında kalmasın diye doğal yükseklik bu kadar alınır. */
    private const val NATURAL_BAR_DP = 88

    private var root: View? = null
    private var bar: OurBottomBar? = null
    private var windowManager: WindowManager? = null
    private val main = Handler(Looper.getMainLooper())
    /**
     * Gizleme kısa gecikmeyle: seçili uygulama açılırken araya giren pencere (açılış ekranı, launcher'ın kapanan penceresi)
     * çubuğu kapatıp hemen yeniden açtırıyordu (öykünücü, 17 Aralık: shown → hidden → shown). Arada gösterme gelirse iptal edilir.
     */
    private val pendingHide = Runnable { hide() }
    private const val HIDE_DELAY_MS = 250L

    /** Erişilebilirlik hizmetinden: `TYPE_WINDOW_STATE_CHANGED` (ana iş parçacığı). */
    @JvmStatic
    fun onWindowStateChanged(service: AccessibilityService, pkg: CharSequence?, className: CharSequence?, windowId: Int) {
        val name = pkg?.toString() ?: return
        // Kendi katmanımızın olayı: görünürlük değişmez.
        if (className?.toString() == EmbeddedBarRoot::class.java.name) return
        val selected = EmbeddedApps.load(service)
        val launcherMode = LauncherEdition.launcherModeOn(service)
        // Seçim yoksa pencere listesine hiç bakılmaz (her pencere olayında Binder çağrısı olmasın).
        val appWindow = launcherMode && selected.isNotEmpty() && HomeKey.isAppWindow(service, windowId)
        when (EmbeddedBarPolicy.decide(name, service.packageName, appWindow, launcherMode, selected)) {
            true -> { main.removeCallbacks(pendingHide); show(service) }
            // Launcher modu kapandıysa ya da seçim boşaldıysa beklemeden.
            false -> if (!launcherMode || selected.isEmpty()) hide() else {
                main.removeCallbacks(pendingHide)
                main.postDelayed(pendingHide, HIDE_DELAY_MS)
            }
            null -> Unit
        }
    }

    /** Hizmet kapanırken ya da ayar kapatılınca. */
    @JvmStatic
    fun hide() {
        main.removeCallbacks(pendingHide)
        val view = root ?: return
        bar?.onHidden()
        bar?.release()
        bar = null
        root = null
        try {
            windowManager?.removeViewImmediate(view)
        } catch (e: RuntimeException) {
            Log.w(TAG, "remove failed: ${e.javaClass.simpleName}")
        }
        windowManager = null
        Log.i(TAG, "hidden")
    }

    @SuppressLint("RtlHardcoded")
    private fun show(service: AccessibilityService) {
        if (root != null) return
        val wm = service.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        // Launcher hiç açılmamışsa (süreç hizmetle başladı) profil ve tema burada çözülür; açıksa aynı değerler.
        VehicleProfile.resolve(service)
        LauncherTheme.applyFrom(service.resources.configuration, ThemeMode.read(service))

        val height = EmbeddedBarPolicy.heightPx(navBarPx(service, wm), service.dp(OurBottomBar.heightDp(service)))
        val ourBar = try {
            OurBottomBar(service, onPhoneTap = { MapLaunch.launchHome(service, EmbeddedApps.BAR_ACTION_PHONE) })
        } catch (e: RuntimeException) {
            Log.w(TAG, "bar could not be built: ${e.javaClass.simpleName}")
            return
        }
        val width = service.resources.displayMetrics.widthPixels
        val side = service.dp(SIDE_DP)
        val vertical = service.dp(VERTICAL_DP)
        val available = height - 2 * vertical
        val scale = EmbeddedBarPolicy.scale(available, service.dp(NATURAL_BAR_DP))
        val view = EmbeddedBarRoot(service).apply {
            setBackgroundColor(LauncherTheme.GROUND)
            clipChildren = true
            ourBar.view.pivotX = 0f
            ourBar.view.pivotY = 0f
            ourBar.view.scaleX = scale
            ourBar.view.scaleY = scale
            addView(ourBar.view, FrameLayout.LayoutParams(
                ((width - 2 * side) / scale).toInt(), (available / scale).toInt(), Gravity.TOP or Gravity.LEFT,
            ).apply { leftMargin = side; topMargin = vertical })
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            height,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.OPAQUE,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.LEFT
            title = WINDOW_TITLE
            // Android 11 varsayılanı pencereyi sistem çubuklarının içine sığdırır: katman gezinme çubuğunun ÜSTÜNE oturup uygulamanın
            // alt şeridini örtüyordu (öykünücü, 17 Aralık: katman 624-672, çubuk 672-720). Tam çubuğun üstüne binsin.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = 0
                fitInsetsSides = 0
            }
        }
        try {
            wm.addView(view, params)
        } catch (e: RuntimeException) {
            Log.w(TAG, "add failed: ${e.javaClass.simpleName}")
            ourBar.release()
            return
        }
        root = view
        bar = ourBar
        windowManager = wm
        ourBar.onVisible()
        Log.i(TAG, "shown height=$height scale=$scale")
    }

    /**
     * Sistem gezinme çubuğunun yüksekliği (px): önce ekranın en büyük pencere ölçüsündeki inset (Android 11), sonra çerçevenin
     * kaynak değeri; okunamazsa 0.
     */
    private fun navBarPx(context: Context, wm: WindowManager): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val bottom = wm.maximumWindowMetrics.windowInsets.getInsets(WindowInsets.Type.navigationBars()).bottom
                if (bottom > 0) return bottom
            } catch (e: RuntimeException) {
                Log.w(TAG, "metrics unavailable: ${e.javaClass.simpleName}")
            }
        }
        val landscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val names = if (landscape) listOf("navigation_bar_height_landscape", "navigation_bar_height") else listOf("navigation_bar_height")
        for (n in names) {
            @SuppressLint("DiscouragedApi", "InternalInsetResource")
            val id = context.resources.getIdentifier(n, "dimen", "android")
            if (id != 0) {
                val px = context.resources.getDimensionPixelSize(id)
                if (px > 0) return px
            }
        }
        return 0
    }
}

/** Katmanın kök görünümü; kendi pencere olayları sınıf adından tanınır ([EmbeddedBarOverlay.onWindowStateChanged]). */
internal class EmbeddedBarRoot(context: Context) : FrameLayout(context)
