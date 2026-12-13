package com.mapcontrol.launcher

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.desaysv.ivi.vdb.IVDBusNotify
import com.desaysv.ivi.vdb.client.VDBus
import com.desaysv.ivi.vdb.client.bind.VDServiceDef
import com.desaysv.ivi.vdb.client.listener.VDBindListener
import com.desaysv.ivi.vdb.event.VDEvent
import com.desaysv.ivi.vdb.event.base.VDKey
import com.desaysv.ivi.vdb.event.id.phonelink.VDEventPhoneLink

/**
 * "Android Auto öncelikli" kuralının saf kararı (JVM testli): ayar açık ve projeksiyon (Android Auto, CarPlay, HiCar,
 * CarLife, CarLink) bağlıyken MapControl aramaya kendiliğinden karışmaz: launcher öne gelmez, arama sayfası kendiliğinden
 * açılmaz, telefon önceliği (BT müzik odağı / MUSIC_PLAY) gönderilmez. Kullanıcının kendi dokunuşları (şerit, kart)
 * etkilenmez.
 */
internal object ProjectionCallPolicy {
    fun yieldToProjection(prefOn: Boolean, projectionConnected: Boolean): Boolean = prefOn && projectionConnected
}

/**
 * Süreç boyu projeksiyon bağlantı izleyicisi: VDBus PHONELINK PHONE_STATE (851970) "status"/"type" ([ProjectionLink]).
 * [PhoneKeys] da aynı olayı izler ama yalnızca "ses tuşu → asistan" ayarı açıkken; arama önceliği o ayardan bağımsız
 * çalışmalı. Bir kez [ensure] edilir, durdurulmaz (tek abonelik, yayın seyrek). Servis yoksa (projeksiyonsuz araç)
 * [connected] false kalır, davranış değişmez.
 */
internal object ProjectionMonitor {
    private const val TAG = "Projection"
    private const val REFRESH_MS = 30_000L

    private val io = LauncherIo.serial()
    private val main = Handler(Looper.getMainLooper())

    /** Projeksiyon bağlı (bildiğimiz kadarıyla). Herhangi bir iş parçacığından okunur. */
    @Volatile var connected = false
        private set

    // Aşağıdakiler yalnızca io kuyruğunda.
    private var bus: VDBus? = null
    private var events: List<VDEvent> = emptyList()
    @Volatile private var started = false

    private val notify = object : IVDBusNotify.Stub() {
        override fun onVDBusNotify(e: VDEvent?) {
            if (e?.id == VDEventPhoneLink.PHONE_STATE) onState(e)
        }
    }

    private fun onState(e: VDEvent) {
        val p = e.payload ?: return
        if (!p.containsKey(VDKey.STATUS)) return
        val on = ProjectionLink.active(p.getInt(VDKey.STATUS, -1), p.getInt(VDKey.TYPE, -1))
        if (on != connected) Log.i(TAG, "projeksiyon: ${if (on) "bağlı" else "yok"} (type=${p.getInt(VDKey.TYPE, -1)})")
        connected = on
    }

    private val bindListener = object : VDBindListener {
        override fun onVDConnected(serviceType: VDServiceDef.ServiceType) {
            if (serviceType == VDServiceDef.ServiceType.PHONELINK) io.execute { subscribe() }
        }

        override fun onVDDisconnected(serviceType: VDServiceDef.ServiceType) {
            if (serviceType != VDServiceDef.ServiceType.PHONELINK) return
            io.execute {
                unsubscribe()
                connected = false
                runCatching { bus?.bindService(VDServiceDef.ServiceType.PHONELINK) }
            }
        }
    }

    /** Abonelik araç uykusunda düşebilir: 30 sn'de bir tazelenir (PhoneKeys ile aynı). */
    private val refreshTick = object : Runnable {
        override fun run() {
            io.execute { resubscribe() }
            main.postDelayed(this, REFRESH_MS)
        }
    }

    /** Ana iş parçacığında (VDBus init'i orada). Tekrar çağrılabilir; başarısızsa sonraki çağrıda yeniden denenir. */
    fun ensure(context: Context) {
        if (started) return
        val b = try {
            VDBus.getDefault().also { it.init(context.applicationContext) }
        } catch (t: Throwable) {
            Log.w(TAG, "VDBus başlatılamadı: ${t.javaClass.simpleName}")
            return
        }
        started = true
        io.execute {
            bus = b
            runCatching { b.registerVDBindListener(bindListener) }
            if (b.isServiceConnected(VDServiceDef.ServiceType.PHONELINK)) subscribe()
            else runCatching { b.bindService(VDServiceDef.ServiceType.PHONELINK) }
                .onFailure { Log.w(TAG, "bindService: ${it.javaClass.simpleName}") }
        }
        main.postDelayed(refreshTick, REFRESH_MS)
    }

    /** Taze okuma (getOnce) ister; sonuç [connected]'a yazılır. Arama başlarken çağrılır (yayın kaçmış olabilir). */
    fun refresh() {
        if (!started) return
        io.execute {
            val b = bus ?: return@execute
            runCatching { b.getOnce(VDEventPhoneLink.PHONE_STATE) }.getOrNull()?.let { onState(it) }
        }
    }

    private fun subscribe() {
        val b = bus ?: return
        if (events.isNotEmpty()) return
        try {
            val e = VDEvent(VDEventPhoneLink.PHONE_STATE, Bundle())
            b.subscribe(e, notify)
            events = listOf(e)
            runCatching { b.getOnce(VDEventPhoneLink.PHONE_STATE) }.getOrNull()?.let { onState(it) }
        } catch (t: Throwable) {
            Log.w(TAG, "subscribe: ${t.javaClass.simpleName}")
        }
    }

    private fun unsubscribe() {
        for (e in events) runCatching { bus?.unsubscribe(e, notify) }
        events = emptyList()
    }

    private fun resubscribe() {
        val b = bus ?: return
        if (b.isServiceConnected(VDServiceDef.ServiceType.PHONELINK)) {
            unsubscribe()
            subscribe()
        } else {
            runCatching { b.bindService(VDServiceDef.ServiceType.PHONELINK) }
        }
    }
}
