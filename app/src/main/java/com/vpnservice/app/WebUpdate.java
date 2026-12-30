package com.vpnservice.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import android.webkit.ValueCallback;
import android.webkit.WebView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;

/** تحديث داخلي للواجهة: ملف موقع من الأدمن فقط */
final class WebUpdate {
    private static final String KEY = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEDDDP1FD20KYhEFQfRmyMdXvoe/R1+tdBP5xUy9OBEvF0WSKDP4rYAkLwlaQba14kdhPaoAgQ4TfZY1Ij7ZlTCw==";
    private static final String BASE = "file:///android_asset/index.html";

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("webup", 0); }
    private static File file(Context c) { return new File(c.getFilesDir(), "web.html"); }

    @SuppressWarnings("deprecation")
    private static int apk(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode; }
        catch (Exception e) { return 0; }
    }

    static void load(Context c, WebView web) {
        SharedPreferences p = prefs(c);
        if (p.getBoolean("trying", false)) drop(c);
        File f = file(c);
        if (f.exists() && p.getInt("apk", 0) == apk(c)) {
            try {
                String html = new String(read(new FileInputStream(f)), "UTF-8");
                p.edit().putBoolean("trying", true).commit();
                web.loadDataWithBaseURL(BASE, html, "text/html", "utf-8", BASE);
                return;
            } catch (Exception e) { drop(c); }
        }
        web.loadUrl(BASE);
    }

    /** إذا الصفحة الجديدة خربانة نرجع للأصلية */
    static void check(final Context c, final WebView web) {
        if (!prefs(c).getBoolean("trying", false)) return;
        web.evaluateJavascript("typeof applyStatus==='function'&&!!document.getElementById('cb')",
                new ValueCallback<String>() {
                    @Override public void onReceiveValue(String v) {
                        if ("true".equals(v)) prefs(c).edit().putBoolean("trying", false).apply();
                        else { drop(c); web.loadUrl(BASE); }
                    }
                });
    }

    private static void drop(Context c) {
        SharedPreferences p = prefs(c);
        file(c).delete();
        p.edit().putLong("bad", p.getLong("v", 0)).putBoolean("trying", false).commit();
    }

    /** ينزل النسخة الجديدة بالخلفية، وتشتغل بالفتحة الجاية */
    static void fetch(final Context c) {
        new Thread() {
            @Override public void run() {
                HttpURLConnection h = null;
                try {
                    String u = Cfg.STATUS_URL.replace("status.json", "web.json") + "?t=" + System.currentTimeMillis();
                    h = (HttpURLConnection) new URL(u).openConnection();
                    h.setConnectTimeout(8000);
                    h.setReadTimeout(15000);
                    if (h.getResponseCode() != 200) return;
                    JSONObject j = new JSONObject(new String(read(h.getInputStream()), "UTF-8"));
                    long v = j.getLong("v");
                    int target = j.getInt("apk");
                    SharedPreferences p = prefs(c);
                    if (target != apk(c) || v == p.getLong("bad", 0)) return;
                    if (v <= p.getLong("v", 0) && p.getInt("apk", 0) == target) return;
                    byte[] html = Base64.decode(j.getString("html"), Base64.DEFAULT);
                    Signature s = Signature.getInstance("SHA256withECDSA");
                    s.initVerify(KeyFactory.getInstance("EC").generatePublic(
                            new X509EncodedKeySpec(Base64.decode(KEY, Base64.DEFAULT))));
                    s.update((target + "\n" + v + "\n").getBytes("UTF-8"));
                    s.update(html);
                    if (!s.verify(Base64.decode(j.getString("sig"), Base64.DEFAULT))) return;
                    File tmp = new File(c.getFilesDir(), "web.tmp");
                    FileOutputStream o = new FileOutputStream(tmp);
                    o.write(html);
                    o.close();
                    if (tmp.renameTo(file(c))) p.edit().putLong("v", v).putInt("apk", target).apply();
                } catch (Exception ignored) {
                } finally {
                    if (h != null) h.disconnect();
                }
            }
        }.start();
    }

    private static byte[] read(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) {
            b.write(buf, 0, n);
            if (b.size() > 2000000) throw new Exception("big");
        }
        in.close();
        return b.toByteArray();
    }
}
