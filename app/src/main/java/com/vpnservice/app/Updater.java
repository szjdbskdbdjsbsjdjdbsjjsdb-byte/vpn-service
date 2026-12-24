package com.vpnservice.app;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

final class Updater {
    interface Listener { void on(String state, String value); }

    private static volatile boolean busy;

    private static File apk(Activity a) { return new File(a.getCacheDir(), "update.apk"); }

    static void download(final Activity a, final String url, final Listener l) {
        if (busy) return;
        busy = true;
        new Thread(() -> {
            try {
                if (!url.startsWith("https://")) throw new Exception("الرابط لازم يبدأ بـ https");
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                if (c.getResponseCode() != 200) throw new Exception("الرابط رجع خطأ " + c.getResponseCode());
                long total = c.getContentLengthLong(), done = 0;
                int last = -1;
                try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(apk(a))) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        out.write(buf, 0, n);
                        done += n;
                        int p = total > 0 ? (int) (done * 100 / total) : -1;
                        if (p != last) { last = p; l.on("p", String.valueOf(p)); }
                    }
                }
                check(a);
                l.on("ok", "");
            } catch (Exception e) {
                l.on("err", String.valueOf(e.getMessage()));
            } finally {
                busy = false;
            }
        }).start();
    }

    @SuppressWarnings("deprecation")
    private static void check(Activity a) throws Exception {
        PackageInfo p = a.getPackageManager().getPackageArchiveInfo(apk(a).getPath(), 0);
        if (p == null) {
            try (InputStream in = new FileInputStream(apk(a))) {
                if (in.read() != 'P' || in.read() != 'K') throw new Exception("الرابط ما ينزل ملف APK، يمكن رابط صفحة");
            }
            throw new Exception("الملف مو APK صالح (ملف zip أو تنزيل ناقص أو يحتاج أندرويد أحدث)");
        }
        if (!a.getPackageName().equals(p.packageName)) throw new Exception("هذا الملف لتطبيق ثاني");
        int now = a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionCode;
        if (p.versionCode <= now) throw new Exception("الملف رقمه " + p.versionCode + " ومو أحدث من المنصب");
    }

    static void install(final Activity a) {
        if (!a.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(a, "اسمح للتطبيق بالتثبيت، ثم ارجع واضغط تثبيت", Toast.LENGTH_LONG).show();
            a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + a.getPackageName())));
            return;
        }
        new Thread(() -> {
            try {
                PackageInstaller pi = a.getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams sp =
                        new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                sp.setAppPackageName(a.getPackageName());
                int id = pi.createSession(sp);
                try (PackageInstaller.Session s = pi.openSession(id)) {
                    try (InputStream in = new FileInputStream(apk(a));
                         OutputStream out = s.openWrite("apk", 0, apk(a).length())) {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                        s.fsync(out);
                    }
                    int flags = PendingIntent.FLAG_UPDATE_CURRENT
                            | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                    PendingIntent done = PendingIntent.getBroadcast(a, id, new Intent(a, InstallReceiver.class), flags);
                    s.commit(done.getIntentSender());
                }
            } catch (Exception e) {
                a.runOnUiThread(() -> Toast.makeText(a, "فشل التثبيت: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }
}
