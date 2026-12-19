package com.vpnservice.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.util.Base64
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import java.security.SecureRandom

class VpnSvc : VpnService() {
    companion object {
        @Volatile var running = false
        @Volatile var listener: ((String, String) -> Unit)? = null
        fun emit(s: String, m: String = "") { listener?.invoke(s, m) }
    }

    private var pfd: ParcelFileDescriptor? = null
    private var ctl: CoreController? = null

    private val cb = object : CoreCallbackHandler {
        override fun startup(): Long = 0
        override fun shutdown(): Long = 0
        override fun onEmitStatus(p0: Long, p1: String?): Long = 0
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") { stopAll(); return START_NOT_STICKY }
        val link = intent?.getStringExtra("link")
        if (link == null) { stopSelf(); return START_NOT_STICKY }
        startFg()
        Thread {
            try { begin(link); running = true; emit("on") }
            catch (e: Throwable) { emit("error", e.message ?: e.toString()); stopAll() }
        }.start()
        return START_NOT_STICKY
    }

    private fun begin(link: String) {
        if (ctl != null) stopCore()
        val cfg = ConfigBuilder.build(link)
        val sp = getSharedPreferences("v", 0)
        var key = sp.getString("k", null)
        if (key == null) {
            val b = ByteArray(32); SecureRandom().nextBytes(b)
            key = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
            sp.edit().putString("k", key).apply()
        }
        try { go.Seq.setContext(applicationContext) } catch (_: Throwable) {}
        Libv2ray.initCoreEnv(filesDir.absolutePath, key)
        val b = Builder().setSession("VPN service").setMtu(1500)
            .addAddress("172.19.0.1", 30).addRoute("0.0.0.0", 0)
            .addDnsServer("1.1.1.1").addDnsServer("8.8.8.8")
        b.addDisallowedApplication(packageName)
        val p = b.establish() ?: throw Exception("تم رفض صلاحية VPN")
        pfd = p
        val c = Libv2ray.newCoreController(cb)
        ctl = c
        c.startLoop(cfg, p.fd)
    }

    private fun stopCore() {
        try { ctl?.stopLoop() } catch (_: Throwable) {}
        ctl = null
        try { pfd?.close() } catch (_: Throwable) {}
        pfd = null
    }

    private fun stopAll() {
        stopCore()
        running = false
        emit("off")
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Throwable) {}
        stopSelf()
    }

    private fun startFg() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("vpn", "VPN", NotificationManager.IMPORTANCE_LOW))
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "vpn").setContentTitle("VPN service")
            .setContentText("VPN شغال").setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentIntent(pi).setOngoing(true).build()
        startForeground(1, n)
    }

    override fun onRevoke() { stopAll() }
    override fun onDestroy() { stopCore(); running = false; super.onDestroy() }
}
