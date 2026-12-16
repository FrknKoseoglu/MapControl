package com.mapcontrol.util;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityWindowInfo;

import com.mapcontrol.BuildConfig;

import java.util.List;

/**
 * Super Mode düğmesinden sonra açılan tam ekran hız/turbo "tünel" ekranını (OEM Track Mode,
 * {@code com.desaysv.svtrackmode.TrackModeActivity}, launcher'da paket {@code com.desaysv.trackmode}) öne çıktığı anda
 * geri plana iter. Ekrandaki X, Super Mode'dan çıkıp aracı önceki moda döndürüyor; bu sınıf X'e dokunmaz,
 * araca hiçbir değer yazmaz.
 *
 * <p>Araçta hangi yolun modu koruduğu henüz bilinmiyor; bu yüzden yöntem seçilebilir ({@link #PREF_METHOD}),
 * test APK'ları farklı varsayılanla derlenir ({@code BuildConfig.SUPER_MODE_DEFAULT_METHOD}):
 * <ul>
 *   <li>{@link #METHOD_DIALOG_ONLY}: yalnız sürüş modu videosu penceresi kapatılır (eski PR davranışı).</li>
 *   <li>{@link #METHOD_PREVIOUS_APP}: tünel ekranından önce öndeki uygulama yeniden öne alınır.</li>
 *   <li>{@link #METHOD_HOME}: sistem Ana ekran eylemi.</li>
 *   <li>{@link #METHOD_BACK}: sistem Geri eylemi (X ile aynı sonucu verebilir; karşılaştırma için).</li>
 *   <li>{@link #METHOD_OBSERVE}: hiçbir şey yapmaz, yalnız teşhis kaydı yazar.</li>
 * </ul>
 * Her yöntemde OEM pencere/etkinlik olayları {@link DiagJournal}'a ({@code supermode} alanı) yazılır; araçtaki gerçek
 * paket/sınıf adı farklıysa kayıttan görülür.
 */
public final class TrackModeScreenGuard {

    public static final String PREF_METHOD = "superModeHideMethod";

    public static final int METHOD_DIALOG_ONLY = 0;
    public static final int METHOD_PREVIOUS_APP = 1;
    public static final int METHOD_HOME = 2;
    public static final int METHOD_BACK = 3;
    public static final int METHOD_OBSERVE = 4;
    public static final int METHOD_COUNT = 5;

    static final String[] TRACK_PACKAGES = {"com.desaysv.trackmode", "com.desaysv.svtrackmode"};

    private static final String AREA = "supermode";
    private static final long ACT_DELAY_MS = 120L;
    private static final long VERIFY_MS = 900L;
    private static final int MAX_ATTEMPTS = 3;
    private static final long COOLDOWN_MS = 2500L;
    private static final long PREVIOUS_MAX_AGE_MS = 10 * 60_000L;

    private static Handler handler;
    private static volatile long previousAtMs;
    private static volatile String currentPackage;
    private static volatile String currentClass;
    private static volatile int attempts;
    private static volatile long cooldownUntil;
    private static volatile boolean actionScheduled;

    private TrackModeScreenGuard() {
    }

    private static synchronized Handler handler() {
        if (handler == null) {
            handler = new Handler(Looper.getMainLooper());
        }
        return handler;
    }

    public static int method(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("MapControlPrefs", Context.MODE_PRIVATE);
        int m = prefs.getInt(PREF_METHOD, BuildConfig.SUPER_MODE_DEFAULT_METHOD);
        return m >= 0 && m < METHOD_COUNT ? m : METHOD_PREVIOUS_APP;
    }

    public static int nextMethod(int method) {
        return (method + 1) % METHOD_COUNT;
    }

    public static String methodLabel(int method) {
        switch (method) {
            case METHOD_DIALOG_ONLY: return "Yöntem 0: yalnız mod videosu";
            case METHOD_PREVIOUS_APP: return "Yöntem 1: önceki uygulamaya dön";
            case METHOD_HOME: return "Yöntem 2: Ana ekran";
            case METHOD_BACK: return "Yöntem 3: Geri";
            case METHOD_OBSERVE: return "Yöntem 4: yalnız kayıt";
            default: return "Yöntem ?";
        }
    }

    static boolean isTrackModeWindow(CharSequence pkg, CharSequence cls) {
        if (pkg != null) {
            String p = pkg.toString();
            for (String t : TRACK_PACKAGES) {
                if (t.equals(p)) {
                    return true;
                }
            }
            if (p.toLowerCase(java.util.Locale.ROOT).contains("trackmode")) {
                return true;
            }
        }
        return cls != null && cls.toString().contains("TrackMode");
    }

    /** Önceki uygulama sayılmayacak olaylar: OEM pencereleri, sistem arayüzü, klavye, düz görünüm sınıfları. */
    static boolean isCandidatePrevious(String pkg, String cls) {
        if (pkg == null || pkg.isEmpty() || isTrackModeWindow(pkg, cls)) {
            return false;
        }
        if (pkg.equals("com.android.systemui") || pkg.equals("com.iqqijni.car.keyboard")
                || pkg.equals(SuperModeAnimationBlocker.OEM_PACKAGE) && SuperModeAnimationBlocker.isDialogClassName(cls)) {
            return false;
        }
        return cls == null || !(cls.startsWith("android.widget.") || cls.startsWith("android.view.")
                || cls.startsWith("android.app.Dialog") || cls.startsWith("android.inputmethodservice."));
    }

    /** {@code GlobalBackService.onAccessibilityEvent} içinden çağrılır. */
    public static void onWindowEvent(AccessibilityService service, AccessibilityEvent event) {
        if (service == null || event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return;
        }
        String pkg = event.getPackageName() == null ? null : event.getPackageName().toString();
        String cls = event.getClassName() == null ? null : event.getClassName().toString();
        boolean track = isTrackModeWindow(pkg, cls);
        boolean enabled = SuperModeAnimationBlocker.isEnabled(service);

        if (enabled && pkg != null && (pkg.startsWith("com.desaysv.") || pkg.startsWith("com.chery.") || track)) {
            DiagJournal.event(AREA, "pencere: " + pkg + " / " + cls);
        }
        if (!track) {
            if (isCandidatePrevious(pkg, cls)) {
                currentPackage = pkg;
                currentClass = cls;
                previousAtMs = SystemClock.uptimeMillis();
            }
            return;
        }
        if (!enabled) {
            return;
        }
        int method = method(service);
        long now = SystemClock.uptimeMillis();
        if (attempts == 0) {
            DiagJournal.event(AREA, "Track Mode ekrani: " + pkg + " / " + cls + "; " + methodLabel(method)
                    + "; onceki=" + currentPackage + "; " + describeWindows(service));
        }
        if (method == METHOD_DIALOG_ONLY || method == METHOD_OBSERVE || now < cooldownUntil || actionScheduled) {
            return;
        }
        actionScheduled = true;
        handler().postDelayed(() -> act(service, method), ACT_DELAY_MS);
    }

    private static void act(AccessibilityService service, int method) {
        actionScheduled = false;
        attempts++;
        String result;
        try {
            switch (method) {
                case METHOD_PREVIOUS_APP:
                    result = bringBackPrevious(service);
                    break;
                case METHOD_HOME:
                    result = "HOME=" + service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
                    break;
                case METHOD_BACK:
                    result = "BACK=" + service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
                    break;
                default:
                    result = "yok";
            }
        } catch (Throwable t) {
            result = "hata " + t.getClass().getSimpleName();
        }
        DiagJournal.event(AREA, "deneme " + attempts + ": " + result);
        handler().postDelayed(() -> verify(service, method), VERIFY_MS);
    }

    private static void verify(AccessibilityService service, int method) {
        boolean still = isTrackModeOnScreen(service);
        if (still && attempts < MAX_ATTEMPTS) {
            act(service, method);
            return;
        }
        DiagJournal.event(AREA, still ? "Track Mode ekrani " + attempts + " denemede kalkmadi"
                : "Track Mode ekrani kalkti (" + attempts + " deneme)");
        attempts = 0;
        cooldownUntil = SystemClock.uptimeMillis() + COOLDOWN_MS;
    }

    /** Tünel ekranından önceki uygulamayı öne alır; bilinmiyorsa MapControl'ü. */
    private static String bringBackPrevious(Context context) {
        String target = currentPackage;
        if (target == null || SystemClock.uptimeMillis() - previousAtMs > PREVIOUS_MAX_AGE_MS) {
            target = context.getPackageName();
        }
        Intent intent = context.getPackageManager().getLaunchIntentForPackage(target);
        if (intent == null) {
            intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            target = "HOME intent (" + target + ")";
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        context.startActivity(intent);
        return "onceki uygulama: " + target;
    }

    private static boolean isTrackModeOnScreen(AccessibilityService service) {
        try {
            List<AccessibilityWindowInfo> windows = service.getWindows();
            if (windows == null) {
                return false;
            }
            for (AccessibilityWindowInfo w : windows) {
                android.view.accessibility.AccessibilityNodeInfo root = w.getRoot();
                if (root != null) {
                    boolean hit = isTrackModeWindow(root.getPackageName(), root.getClassName());
                    root.recycle();
                    if (hit) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static String describeWindows(AccessibilityService service) {
        StringBuilder sb = new StringBuilder("pencereler[");
        try {
            List<AccessibilityWindowInfo> windows = service.getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo w : windows) {
                    android.view.accessibility.AccessibilityNodeInfo root = w.getRoot();
                    sb.append(w.getType()).append(':').append(w.getLayer()).append(':')
                            .append(root == null ? "?" : root.getPackageName()).append(w.isActive() ? "*" : "").append(' ');
                    if (root != null) {
                        root.recycle();
                    }
                }
            }
        } catch (Throwable t) {
            sb.append(t.getClass().getSimpleName());
        }
        return sb.append(']').toString();
    }
}
