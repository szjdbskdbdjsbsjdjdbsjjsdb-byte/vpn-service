package com.vpnservice.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.PowerManager;
import android.content.SharedPreferences;
import android.net.TrafficStats;
import android.net.VpnService;
import android.os.ParcelFileDescriptor;
import android.util.Base64;

import java.security.SecureRandom;

import libv2ray.CoreCallbackHandler;
import libv2ray.CoreController;
import libv2ray.Libv2ray;

public class VpnSvc extends VpnService {
    public interface Listener { void on(String state, String msg); }

    public static volatile boolean running = false;
    public static volatile Listener listener = null;

    public static void emit(String s, String m) {
        Listener l = listener;
        if (l != null) l.on(s, m);
    }

    public static volatile long sRx = 0, sTx = 0;
    public static volatile boolean usageOk = true;
    private volatile boolean metering = false;
    private Thread meter;
    private int myUid;
    private long lastRx, lastTx;

    private synchronized void sample() {
        long r = TrafficStats.getUidRxBytes(myUid), t = TrafficStats.getUidTxBytes(myUid);
        if (r < 0 || t < 0) return;
        long dr = Math.max(0, r - lastRx), dt = Math.max(0, t - lastTx);
        lastRx = r; lastTx = t;
        sRx += dr; sTx += dt;
        Report.add(dr + dt);
        SharedPreferences up = getSharedPreferences("usage", 0);
        up.edit().putLong("rx", up.getLong("rx", 0) + dr).putLong("tx", up.getLong("tx", 0) + dt).apply();
    }

    // نسخة الدخول المباشر: ماكو أكواد ولا انتهاء اشتراك
    private boolean actValid() {
        return true;
    }

    private void startMeter() {
        myUid = android.os.Process.myUid();
        lastRx = TrafficStats.getUidRxBytes(myUid);
        lastTx = TrafficStats.getUidTxBytes(myUid);
        usageOk = lastRx >= 0 && lastTx >= 0;
        sRx = 0; sTx = 0; metering = true;
        Report.begin(this);
        meter = new Thread(new Runnable() {
            @Override public void run() {
                int tick = 0;
                while (metering) {
                    try { Thread.sleep(1500); } catch (InterruptedException e) { break; }
                    if (usageOk) sample();
                    if (++tick % 40 == 0) {
                        String sj = StatusPoll.run(VpnSvc.this);
                        if (sj != null && StatusClient.maintenance(sj)) {
                            emit("error", "التطبيق تحت الصيانة");
                            stopAll();
                            break;
                        }
                    }
                    if (tick % 200 == 0) Report.send(VpnSvc.this, false);
                    if (!actValid()) {
                        emit("error", "انتهى الاشتراك");
                        stopAll();
                        break;
                    }
                }
            }
        });
        meter.start();
    }

    private void stopMeter() {
        if (metering) { sample(); Report.send(this, true); }
        metering = false;
        if (meter != null) { meter.interrupt(); meter = null; }
    }

    private ParcelFileDescriptor pfd;
    private CoreController ctl;

    private final CoreCallbackHandler cb = new CoreCallbackHandler() {
        @Override public long startup() { return 0; }
        @Override public long shutdown() { return 0; }
        @Override public long onEmitStatus(long code, String msg) { return 0; }
    };

    private final Object lock = new Object();
    private volatile int generation = 0; // يتغير عند القطع حتى ما يرجع التجديد يشغل الاتصال
    private volatile String currentLink = null;
    private PowerManager.WakeLock wake;
    private BroadcastReceiver screen;
    private long offAt;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if ("stop".equals(action)) {
            stopAll();
            return START_NOT_STICKY;
        }
        if ("apply".equals(action)) {
            if (running) restart(); else stopSelf();
            return START_NOT_STICKY;
        }
        String extra = intent == null ? null : intent.getStringExtra("link");
        // «VPN دائم التشغيل» من النظام يشغّل الخدمة بدون كود: نستخدم آخر سيرفر
        if (extra == null && SERVICE_INTERFACE.equals(action)) extra = Opts.get(this).getString("last", null);
        if (extra == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        final String link = extra;
        final int gen = ++generation;
        startFg();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    if (!begin(link, gen)) return;
                    running = true;
                    Opts.get(VpnSvc.this).edit().putString("last", link).apply();
                    emit("on", "");
                } catch (Throwable e) {
                    String m = e.getMessage();
                    emit("error", m == null ? e.toString() : m);
                    stopAll();
                }
            }
        }).start();
        return START_NOT_STICKY;
    }

    /** يبني الاتصال، وإذا كان شغال يستبدله بدون ما يمر النت خارج الـ VPN */
    private boolean begin(String link, int gen) throws Exception {
        if (!actValid()) throw new Exception("انتهى الاشتراك أو التطبيق غير مفعّل");
        if (StatusPoll.storedMaintenance(this)) throw new Exception("التطبيق تحت الصيانة");
        String cfg = ConfigBuilder.build(link);
        if (Opts.get(this).getBoolean("quic", false)) cfg = Opts.blockQuic(cfg);
        SharedPreferences sp = getSharedPreferences("v", 0);
        String key = sp.getString("k", null);
        if (key == null) {
            byte[] b = new byte[32];
            new SecureRandom().nextBytes(b);
            key = Base64.encodeToString(b, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
            sp.edit().putString("k", key).apply();
        }
        try { go.Seq.setContext(getApplicationContext()); } catch (Throwable ignored) { }
        Libv2ray.initCoreEnv(getFilesDir().getAbsolutePath(), key);
        synchronized (lock) {
            if (gen != generation) return false;
            Builder b = new Builder().setSession("VPN service").setMtu(1500)
                    .addAddress("172.19.0.1", 30).addRoute("0.0.0.0", 0);
            for (String d : Opts.dns(this)) b.addDnsServer(d);
            b.addDisallowedApplication(getPackageName());
            for (String app : Opts.excluded(this)) {
                try { b.addDisallowedApplication(app); } catch (Exception ignored) { } // تطبيق انمسح
            }
            ParcelFileDescriptor p = b.establish();
            if (p == null) throw new Exception("تم رفض صلاحية VPN");
            ParcelFileDescriptor oldPfd = pfd;
            CoreController oldCtl = ctl;
            pfd = p;
            try { if (oldCtl != null) oldCtl.stopLoop(); } catch (Throwable ignored) { }
            CoreController c = Libv2ray.newCoreController(cb);
            ctl = c;
            c.startLoop(cfg, p.getFd());
            try { if (oldPfd != null) oldPfd.close(); } catch (Throwable ignored) { }
            currentLink = link;
            holdCpu(Opts.get(this).getBoolean("wake", false));
            watchScreen();
            if (!metering) startMeter();
        }
        return true;
    }

    private void restart() {
        final String link = currentLink;
        final int gen = generation;
        if (link == null) return;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    begin(link, gen);
                } catch (Throwable e) {
                    // إذا ما تأسس الاتصال الجديد يبقى القديم، وإلا نقطع
                    if (ctl == null) {
                        emit("error", "فشل تجديد الاتصال");
                        stopAll();
                    }
                }
            }
        }).start();
    }

    private void holdCpu(boolean on) {
        if (on && wake == null) {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vpnservice:core");
            wake.acquire();
        } else if (!on && wake != null) {
            if (wake.isHeld()) wake.release();
            wake = null;
        }
    }

    // تجديد الاتصال بعد فتح القفل (إذا الشاشة انطفت دقيقة أو أكثر)
    private void watchScreen() {
        if (screen != null) return;
        screen = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                    offAt = System.currentTimeMillis();
                } else if (running && offAt > 0 && System.currentTimeMillis() - offAt >= 60000
                        && Opts.get(c).getBoolean("reconnect", false)) {
                    offAt = 0;
                    restart();
                }
            }
        };
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_USER_PRESENT);
        registerReceiver(screen, f);
    }

    private void stopCore() {
        stopMeter();
        holdCpu(false);
        if (screen != null) {
            try { unregisterReceiver(screen); } catch (Throwable ignored) { }
            screen = null;
        }
        try { if (ctl != null) ctl.stopLoop(); } catch (Throwable ignored) { }
        ctl = null;
        try { if (pfd != null) pfd.close(); } catch (Throwable ignored) { }
        pfd = null;
        currentLink = null;
    }

    private void stopAll() {
        synchronized (lock) {
            generation++;
            stopCore();
        }
        running = false;
        emit("off", "");
        try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Throwable ignored) { }
        stopSelf();
    }

    private void startFg() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("vpn", "VPN", NotificationManager.IMPORTANCE_LOW));
        PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "vpn").setContentTitle("VPN service")
                .setContentText("VPN شغال").setSmallIcon(android.R.drawable.ic_lock_lock)
                .setContentIntent(pi).setOngoing(true).build();
        startForeground(1, n);
    }

    @Override public void onRevoke() { stopAll(); }

    @Override
    public void onDestroy() {
        stopCore();
        running = false;
        super.onDestroy();
    }
}
