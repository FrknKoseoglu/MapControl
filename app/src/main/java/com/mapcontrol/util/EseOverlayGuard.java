package com.mapcontrol.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;

import com.desaysv.ivi.extra.project.carinfo.NewEnergyID;
import com.desaysv.ivi.extra.project.carinfo.proxy.CarInfoProxy;
import com.desaysv.ivi.vdb.client.VDBus;
import com.desaysv.ivi.vdb.client.bind.VDServiceDef;
import com.desaysv.ivi.vdb.client.listener.VDBindListener;
import com.desaysv.ivi.vdb.client.listener.VDNotifyListener;
import com.desaysv.ivi.vdb.event.VDEvent;
import com.desaysv.ivi.vdb.event.id.cabin.VDEventCabinLan;
import com.desaysv.ivi.vdb.event.id.cabin.bean.VDCLCommonMessage;
import com.desaysv.ivi.vdb.event.id.carinfo.VDEventCarInfo;
import com.desaysv.ivi.vdb.event.id.carlan.VDEventCarLan;
import com.mapcontrol.BuildConfig;

import org.json.JSONObject;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Super Mode'un tam ekran "pist" ekranı (ESE: Engine Sound Enhancement; yapay motor sesi + ilerleyen araba
 * animasyonu, solda X, sağda ses) Android penceresi değil: SVVehicleSetting {@code AvasManager} Super Mode tuşunda
 * CABIN_LAN üzerinden {@code {"EseEnterExitState":1}} gönderiyor, ekranı başka bir alan (QNX) çiziyor. Bu yüzden
 * erişilebilirlik onu göremiyor ve her şeyin üstünde kalıyor.
 *
 * <p>Bu sınıf ESE durumunu dinler ({@code EseState}) ve ESE açılınca OEM'in kendi "ESE'den çık" mesajını gönderir;
 * sürüş modu komutu yazmaz. OEM bu çıkış mesajını klima/koku açılır ekranı gelince de kendisi gönderiyor; X'ten farkı
 * modu Normal'e çekmemesi umuluyor. Hangi yolun ve zamanlamanın Sport'u koruduğu araçta denenecek, bu yüzden yöntem
 * seçilebilir ({@link #PREF_METHOD}); her olay ve 3 sn sonraki sürüş modu {@link DiagJournal}'a ({@code supermode})
 * yazılır.
 */
public final class EseOverlayGuard {

    public static final String PREF_METHOD = "superModeEseMethod";

    /** Yalnız kayıt: ESE'ye dokunmaz. */
    public static final int METHOD_OBSERVE = 0;
    /** ESE açılır açılmaz CABIN_LAN ile çık (SVVehicleSetting AvasManager yolu). */
    public static final int METHOD_CABIN_NOW = 1;
    /** ESE açılır açılmaz CAR_LAN ile çık (sesli komut "simüle motor sesini kapat" yolu). */
    public static final int METHOD_CARLAN_NOW = 2;
    /** 1,5 sn bekle (Sport otursun), CABIN_LAN ile çık; hâlâ açıksa bir kez daha dene. */
    public static final int METHOD_CABIN_DELAYED = 3;
    /** 4 sn bekle, iki yoldan birden çık. */
    public static final int METHOD_BOTH_LATE = 4;
    public static final int METHOD_COUNT = 5;

    static final int CABIN_COMMON_EVENT = VDEventCabinLan.CABIN_LAN_MSG_COMMON; // 0x110001
    static final int MSG_TYPE_SEND = 4103;   // 0x1007, HU → ses alanı
    static final int MSG_TYPE_NOTIFY = 8199; // 0x2007, ses alanı → HU
    static final int SUBTYPE_ESE = 2;
    static final String KEY_ESE_STATE = "EseState";

    private static final String TAG = "EseOverlayGuard";
    private static final String AREA = "supermode";
    private static final long DELAY_SHORT_MS = 1500L;
    private static final long DELAY_LATE_MS = 4000L;
    private static final long VERIFY_MS = 1500L;
    private static final long MODE_CHECK_MS = 3000L;
    private static final int MAX_SENDS_PER_SESSION = 2;

    private static final ScheduledExecutorService EXEC = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "ese-guard");
        t.setDaemon(true);
        return t;
    });

    private static volatile Context app;
    private static volatile boolean started;
    private static volatile int eseState = -1;
    private static volatile int session;
    private static volatile int sendsThisSession;
    private static volatile long lastSendMs;

    private EseOverlayGuard() {
    }

    public static int method(Context context) {
        int fallback = clampMethod(BuildConfig.SUPER_MODE_DEFAULT_METHOD);
        if (context == null) {
            return fallback;
        }
        SharedPreferences prefs = context.getSharedPreferences("MapControlPrefs", Context.MODE_PRIVATE);
        return clampMethod(prefs.getInt(PREF_METHOD, fallback));
    }

    static int clampMethod(int m) {
        return m >= 0 && m < METHOD_COUNT ? m : METHOD_CABIN_NOW;
    }

    public static int nextMethod(int method) {
        return (clampMethod(method) + 1) % METHOD_COUNT;
    }

    public static String methodLabel(int method) {
        switch (method) {
            case METHOD_OBSERVE: return "Yöntem 0: yalnız kayıt";
            case METHOD_CABIN_NOW: return "Yöntem 1: hemen kapat (CABIN)";
            case METHOD_CARLAN_NOW: return "Yöntem 2: hemen kapat (sesli komut yolu)";
            case METHOD_CABIN_DELAYED: return "Yöntem 3: 1,5 sn sonra kapat";
            case METHOD_BOTH_LATE: return "Yöntem 4: 4 sn sonra kapat";
            default: return "Yöntem ?";
        }
    }

    /** ESE çıkış mesajının içeriği; OEM AvasManager ile aynı biçim. */
    static String exitJson() {
        return "{\"EseEnterExitState\":0}";
    }

    /** CABIN_LAN ortak mesajından EseState; ESE bildirimi değilse -1. */
    static int parseEseState(int msgType, int subtype, String content) {
        if (msgType != MSG_TYPE_NOTIFY || subtype != SUBTYPE_ESE || content == null || content.isEmpty()) {
            return -1;
        }
        try {
            JSONObject o = new JSONObject(content);
            return o.has(KEY_ESE_STATE) ? o.getInt(KEY_ESE_STATE) : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    static long delayFor(int method) {
        switch (method) {
            case METHOD_CABIN_DELAYED: return DELAY_SHORT_MS;
            case METHOD_BOTH_LATE: return DELAY_LATE_MS;
            default: return 0L;
        }
    }

    /** Süreç başında ve özellik açılınca çağrılır; birden çok çağrı zararsız. */
    public static void start(Context context) {
        if (context == null || started) {
            return;
        }
        app = context.getApplicationContext();
        started = true;
        EXEC.execute(EseOverlayGuard::subscribe);
    }

    private static boolean featureOn() {
        Context c = app;
        return c != null && SuperModeAnimationBlocker.isEnabled(c);
    }

    private static final VDBindListener BIND_LISTENER = new VDBindListener() {
        @Override
        public void onVDConnected(VDServiceDef.ServiceType type) {
            if (type == VDServiceDef.ServiceType.CABIN_LAN || type == VDServiceDef.ServiceType.CAR_LAN) {
                EXEC.execute(() -> {
                    addSubscriptions();
                    Log.i(TAG, "connected " + type);
                });
            }
        }

        @Override
        public void onVDDisconnected(VDServiceDef.ServiceType type) {
        }
    };

    private static final VDNotifyListener NOTIFY_LISTENER = (event, threadType) -> {
        if (event == null) {
            return;
        }
        int id = event.getId();
        if (id == CABIN_COMMON_EVENT) {
            VDCLCommonMessage m = VDCLCommonMessage.getValue(event);
            if (m == null) {
                return;
            }
            int s = parseEseState(m.getMsgType(), m.getSubtype(), m.getContent());
            if (s >= 0) {
                EXEC.execute(() -> onEseState(s, "cabin"));
            }
        } else if (id == VDEventCarLan.SOUND_CURRENT_ESE_OPEN_STATUS) {
            Bundle b = event.getPayload();
            if (b != null && b.containsKey("info")) {
                int s = b.getInt("info", -1);
                EXEC.execute(() -> onEseState(s, "carlan"));
            }
        }
    };

    private static void subscribe() {
        try {
            VDBus bus = VDBus.getDefault();
            bus.init(app);
            bus.registerVDBindListener(BIND_LISTENER);
            bus.registerVDNotifyListener(NOTIFY_LISTENER);
            addSubscriptions();
            if (!bus.isServiceConnected(VDServiceDef.ServiceType.CABIN_LAN)) {
                bus.bindService(VDServiceDef.ServiceType.CABIN_LAN);
            }
            if (!bus.isServiceConnected(VDServiceDef.ServiceType.CAR_LAN)) {
                bus.bindService(VDServiceDef.ServiceType.CAR_LAN);
            }
            DiagJournal.event(AREA, "ESE dinleyici basladi, " + methodLabel(method(app)));
        } catch (Throwable t) {
            DiagJournal.event(AREA, "ESE dinleyici baslatilamadi: " + t.getClass().getSimpleName());
        }
    }

    private static void addSubscriptions() {
        try {
            VDBus bus = VDBus.getDefault();
            bus.addSubscribe(CABIN_COMMON_EVENT);
            bus.addSubscribe(VDEventCarLan.SOUND_CURRENT_ESE_OPEN_STATUS);
            bus.subscribeCommit();
        } catch (Throwable t) {
            Log.w(TAG, "subscribe: " + t.getClass().getSimpleName());
        }
    }

    /** EXEC üzerinde. */
    private static void onEseState(int state, String source) {
        int previous = eseState;
        eseState = state;
        if (previous == state) {
            return;
        }
        long sinceSend = lastSendMs == 0 ? -1 : SystemClock.uptimeMillis() - lastSendMs;
        DiagJournal.event(AREA, "EseState " + previous + "->" + state + " (" + source + "), mod=" + readDriveMode()
                + (sinceSend >= 0 && sinceSend < 10_000 ? ", cikis gonderileli " + sinceSend + " ms" : ""));
        if (state == 1) {
            session++;
            sendsThisSession = 0;
            if (!featureOn()) {
                return;
            }
            int m = method(app);
            if (m == METHOD_OBSERVE) {
                return;
            }
            final int mySession = session;
            EXEC.schedule(() -> exitIfStillOn(mySession, m, false), delayFor(m), TimeUnit.MILLISECONDS);
        } else if (state == 0 && sinceSend >= 0 && sinceSend < 10_000) {
            EXEC.schedule(() -> DiagJournal.event(AREA, "ESE kapandiktan " + MODE_CHECK_MS + " ms sonra mod="
                    + readDriveMode()), MODE_CHECK_MS, TimeUnit.MILLISECONDS);
        }
    }

    private static void exitIfStillOn(int mySession, int m, boolean retry) {
        if (mySession != session || eseState == 0 || !featureOn()) {
            return;
        }
        if (sendsThisSession >= MAX_SENDS_PER_SESSION) {
            DiagJournal.event(AREA, "ESE hala acik, deneme siniri doldu");
            return;
        }
        sendsThisSession++;
        lastSendMs = SystemClock.uptimeMillis();
        String how;
        switch (m) {
            case METHOD_CARLAN_NOW:
                how = sendCarLan() ? "carlan" : "carlan-hata";
                break;
            case METHOD_BOTH_LATE:
                how = (sendCabin() ? "cabin" : "cabin-hata") + "+" + (sendCarLan() ? "carlan" : "carlan-hata");
                break;
            default:
                how = sendCabin() ? "cabin" : "cabin-hata";
                break;
        }
        DiagJournal.event(AREA, "ESE cikis gonderildi (" + how + (retry ? ", tekrar" : "") + "), mod=" + readDriveMode());
        EXEC.schedule(() -> {
            if (mySession != session) {
                return;
            }
            DiagJournal.event(AREA, "cikistan " + VERIFY_MS + " ms sonra EseState=" + eseState + ", mod=" + readDriveMode());
            if (eseState == 1 && !retry) {
                exitIfStillOn(mySession, m, true);
            }
        }, VERIFY_MS, TimeUnit.MILLISECONDS);
        EXEC.schedule(() -> DiagJournal.event(AREA, "cikistan " + MODE_CHECK_MS + " ms sonra mod=" + readDriveMode()
                + ", EseState=" + eseState), MODE_CHECK_MS, TimeUnit.MILLISECONDS);
    }

    private static boolean sendCabin() {
        try {
            VDCLCommonMessage msg = new VDCLCommonMessage();
            msg.setMsgType(MSG_TYPE_SEND);
            msg.setSubtype(SUBTYPE_ESE);
            msg.setMessage(exitJson());
            VDBus.getDefault().set(VDCLCommonMessage.createEvent(CABIN_COMMON_EVENT, msg));
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "cabin: " + t.getClass().getSimpleName());
            return false;
        }
    }

    private static boolean sendCarLan() {
        try {
            Bundle b = new Bundle();
            b.putInt("info", 0);
            VDBus.getDefault().set(new VDEvent(VDEventCarLan.SOUND_SEND_ESE_TO_EXIT_MESSAGE, b));
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "carlan: " + t.getClass().getSimpleName());
            return false;
        }
    }

    private static int readDriveMode() {
        try {
            return CarInfoProxy.getInstance().getItemValue(VDEventCarInfo.MODULE_NEW_ENERGY, NewEnergyID.ID_DRIVE_MODE);
        } catch (Throwable t) {
            return -99;
        }
    }
}
