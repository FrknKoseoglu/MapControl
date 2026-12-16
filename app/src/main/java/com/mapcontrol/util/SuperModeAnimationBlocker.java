package com.mapcontrol.util;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import com.desaysv.ivi.extra.project.carinfo.NewEnergyID;
import com.desaysv.ivi.extra.project.carinfo.proxy.CarInfoProxy;
import com.desaysv.ivi.vdb.event.id.carinfo.VDEventCarInfo;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Super Mode / Sport düğmesinden sonra açılan tam ekran OEM animasyonunu (SVVehicleSetting {@code DriveModeDialog})
 * kendiliğinden kapatır. Sürüş moduna hiçbir şey yazmaz.
 *
 * <p>Akış (OEM arşivi, T19C): SystemUI sürüş modu değişimini görür → {@code ACTION_SHOW_DRIVE_MODE_DIALOG} ile
 * {@code CommonService.showDriveModeDialog} → {@code DriveModeDialog.show} (TYPE_SYSTEM_DIALOG pencere, video). Pencere
 * açıkken {@code com.desaysv.systemui.ACTION_DIALOG_CLOSE} yayınını dinler ve yalnız {@code dismiss()} çağırır
 * (pencereyi kaldırır; mod yazımı yok). Bu sınıf pencereyi erişilebilirlik olaylarından tanır ve bu yayını
 * yalnız o pencere ekrandayken, yalnız {@code com.desaysv.vehiclesetting} paketine gönderir. X düğmesine dokunmaz.
 *
 * <p>Teşhis: kapatmadan önce ve 2 sn sonra sürüş modu (NewEnergy 4) okunur, {@link DiagJournal}'a yazılır.
 */
public final class SuperModeAnimationBlocker {

    public static final String PREF_KEY = "superModeAnimationHide";
    public static final int PREF_ON = 1;

    static final String OEM_PACKAGE = "com.desaysv.vehiclesetting";
    static final String CLOSE_ACTION = "com.desaysv.systemui.ACTION_DIALOG_CLOSE";
    static final String ID_VIDEO = OEM_PACKAGE + ":id/view_video";
    static final String ID_ITEMS = OEM_PACKAGE + ":id/layout_items";
    static final String ID_BACK = OEM_PACKAGE + ":id/btn_back";

    private static final String TAG = "SuperModeAnim";
    private static final String AREA = "supermode";
    private static final long SCAN_GAP_MS = 120L;
    private static final long VERIFY_MS = 350L;
    private static final int MAX_CLOSE_ATTEMPTS = 3;
    private static final long COOLDOWN_MS = 1500L;
    private static final long MODE_CHECK_DELAY_MS = 2000L;
    private static final int MAX_NODES = 400;

    private static Handler handler;
    // Pencere kökleri senkron binder çağrısı; ana thread'de yapılmaz.
    private static final ExecutorService SCAN_EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "supermode-scan");
        t.setDaemon(true);
        return t;
    });
    private static final AtomicBoolean SCAN_IN_FLIGHT = new AtomicBoolean(false);
    private static volatile long lastScanMs;
    private static volatile long cooldownUntil;
    private static volatile int attempts;

    private SuperModeAnimationBlocker() {
    }

    private static synchronized Handler handler() {
        if (handler == null) {
            handler = new Handler(Looper.getMainLooper());
        }
        return handler;
    }

    public static boolean isEnabled(Context context) {
        if (context == null) {
            return false;
        }
        SharedPreferences prefs = context.getSharedPreferences("MapControlPrefs", Context.MODE_PRIVATE);
        return prefs.getInt(PREF_KEY, -1) == PREF_ON;
    }

    /** {@code GlobalBackService.onAccessibilityEvent} içinden çağrılır. */
    public static void onWindowEvent(AccessibilityService service, AccessibilityEvent event) {
        if (service == null || event == null || !isRelevantEvent(event.getEventType(), event.getPackageName())) {
            return;
        }
        if (!isEnabled(service) || TrackModeScreenGuard.method(service) == TrackModeScreenGuard.METHOD_OBSERVE) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (now < cooldownUntil || now - lastScanMs < SCAN_GAP_MS) {
            return;
        }
        boolean classHint = isDialogClassName(event.getClassName());
        requestScan(service, classHint);
    }

    /** Pencere listesi değişimi (paket adı olmayabilir) ya da OEM paketinden gelen pencere/içerik olayı. */
    static boolean isRelevantEvent(int type, CharSequence pkg) {
        if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            return pkg == null || OEM_PACKAGE.contentEquals(pkg);
        }
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            return pkg != null && OEM_PACKAGE.contentEquals(pkg);
        }
        return false;
    }

    static boolean isDialogClassName(CharSequence className) {
        return className != null && className.toString().contains("DriveModeDialog");
    }

    /** Video görünümü ya da (geri düğmesi + mod listesi) birlikte: animasyon penceresi. */
    static boolean isDialogSignature(boolean hasVideo, boolean hasBack, boolean hasItems) {
        return hasVideo || (hasBack && hasItems);
    }

    private static void requestScan(AccessibilityService service, boolean classHint) {
        if (!SCAN_IN_FLIGHT.compareAndSet(false, true)) {
            return;
        }
        lastScanMs = SystemClock.uptimeMillis();
        SCAN_EXEC.execute(() -> {
            try {
                boolean found = classHint || findDialog(service);
                if (found) {
                    closeDialog(service, classHint ? "sinif adi" : "pencere agaci");
                }
            } catch (Throwable t) {
                Log.w(TAG, "scan failed", t);
            } finally {
                SCAN_IN_FLIGHT.set(false);
            }
        });
    }

    private static void closeDialog(AccessibilityService service, String how) {
        if (attempts == 0) {
            int before = readDriveMode();
            DiagJournal.event(AREA, "OEM surus modu animasyonu algilandi (" + how + "), mod=" + before
                    + "; kapatma yayini gonderiliyor");
            handler().postDelayed(() -> SCAN_EXEC.execute(() -> {
                int after = readDriveMode();
                DiagJournal.event(AREA, "kapatmadan " + MODE_CHECK_DELAY_MS + " ms sonra mod=" + after
                        + (before >= 0 && after >= 0 && before != after ? " (DEGISTI: " + before + " -> " + after + ")" : ""));
            }), MODE_CHECK_DELAY_MS);
        }
        attempts++;
        sendClose(service);
        handler().postDelayed(() -> SCAN_EXEC.execute(() -> verify(service)), VERIFY_MS);
    }

    private static void verify(AccessibilityService service) {
        boolean stillThere;
        try {
            stillThere = findDialog(service);
        } catch (Throwable t) {
            stillThere = false;
        }
        if (stillThere && attempts < MAX_CLOSE_ATTEMPTS) {
            closeDialog(service, "tekrar");
            return;
        }
        DiagJournal.event(AREA, stillThere
                ? "animasyon " + attempts + " denemede kapanmadi"
                : "animasyon kapandi (" + attempts + " yayin)");
        attempts = 0;
        cooldownUntil = SystemClock.uptimeMillis() + COOLDOWN_MS;
    }

    private static void sendClose(Context context) {
        try {
            Intent intent = new Intent(CLOSE_ACTION);
            intent.setPackage(OEM_PACKAGE);
            context.sendBroadcast(intent);
        } catch (Throwable t) {
            DiagJournal.event(AREA, "kapatma yayini gonderilemedi: " + t.getClass().getSimpleName());
        }
    }

    private static int readDriveMode() {
        try {
            return CarInfoProxy.getInstance().getItemValue(VDEventCarInfo.MODULE_NEW_ENERGY, NewEnergyID.ID_DRIVE_MODE);
        } catch (Throwable t) {
            return -1;
        }
    }

    /** Ekrandaki pencereler arasında OEM animasyon penceresi var mı. */
    static boolean findDialog(AccessibilityService service) {
        List<AccessibilityWindowInfo> windows;
        try {
            windows = service.getWindows();
        } catch (Throwable t) {
            windows = null;
        }
        if (windows != null) {
            for (AccessibilityWindowInfo window : windows) {
                AccessibilityNodeInfo root = null;
                try {
                    root = window.getRoot();
                    if (rootIsDialog(root)) {
                        return true;
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (root != null) {
                        root.recycle();
                    }
                }
            }
        }
        AccessibilityNodeInfo active = null;
        try {
            active = service.getRootInActiveWindow();
            return rootIsDialog(active);
        } catch (Throwable t) {
            return false;
        } finally {
            if (active != null) {
                active.recycle();
            }
        }
    }

    private static boolean rootIsDialog(AccessibilityNodeInfo root) {
        if (root == null || root.getPackageName() == null || !OEM_PACKAGE.contentEquals(root.getPackageName())) {
            return false;
        }
        boolean hasVideo = hasId(root, ID_VIDEO);
        if (hasVideo) {
            return true;
        }
        return isDialogSignature(false, hasId(root, ID_BACK), hasId(root, ID_ITEMS));
    }

    private static boolean hasId(AccessibilityNodeInfo root, String viewId) {
        List<AccessibilityNodeInfo> nodes = null;
        try {
            nodes = root.findAccessibilityNodeInfosByViewId(viewId);
            return nodes != null && !nodes.isEmpty() && nodes.size() < MAX_NODES;
        } catch (Throwable t) {
            return false;
        } finally {
            if (nodes != null) {
                for (AccessibilityNodeInfo n : nodes) {
                    if (n != null) {
                        n.recycle();
                    }
                }
            }
        }
    }
}
