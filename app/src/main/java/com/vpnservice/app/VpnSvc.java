package com.vpnservice.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.SharedPreferences;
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

    private ParcelFileDescriptor pfd;
    private CoreController ctl;

    private final CoreCallbackHandler cb = new CoreCallbackHandler() {
        @Override public long startup() { return 0; }
        @Override public long shutdown() { return 0; }
        @Override public long onEmitStatus(long code, String msg) { return 0; }
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "stop".equals(intent.getAction())) {
            stopAll();
            return START_NOT_STICKY;
        }
        final String link = intent == null ? null : intent.getStringExtra("link");
        if (link == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startFg();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    begin(link);
                    running = true;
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

    private void begin(String link) throws Exception {
        if (ctl != null) stopCore();
        String cfg = ConfigBuilder.build(link);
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
        Builder b = new Builder().setSession("VPN service").setMtu(1500)
                .addAddress("172.19.0.1", 30).addRoute("0.0.0.0", 0)
                .addDnsServer("1.1.1.1").addDnsServer("8.8.8.8");
        b.addDisallowedApplication(getPackageName());
        ParcelFileDescriptor p = b.establish();
        if (p == null) throw new Exception("تم رفض صلاحية VPN");
        pfd = p;
        CoreController c = Libv2ray.newCoreController(cb);
        ctl = c;
        c.startLoop(cfg, p.getFd());
    }

    private void stopCore() {
        try { if (ctl != null) ctl.stopLoop(); } catch (Throwable ignored) { }
        ctl = null;
        try { if (pfd != null) pfd.close(); } catch (Throwable ignored) { }
        pfd = null;
    }

    private void stopAll() {
        stopCore();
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
