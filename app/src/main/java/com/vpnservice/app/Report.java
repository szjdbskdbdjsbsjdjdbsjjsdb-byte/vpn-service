package com.vpnservice.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Scanner;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Tells the backend which server this device uses and how much data it moved. */
final class Report {
    private static final ExecutorService queue = Executors.newSingleThreadExecutor();
    private static long pending;
    private static String server = "", code = "", api = "";

    static String deviceId(Context c) {
        return Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ANDROID_ID);
    }

    static synchronized void add(long bytes) { pending += bytes; }

    static synchronized void begin(Context c) {
        SharedPreferences p = c.getSharedPreferences("report", 0);
        api = p.getString("api", "");
        code = p.getString("code", "");
        server = p.getString("server", "");
        pending = 0;
        send(c, false);
    }

    static synchronized void send(Context context, final boolean off) {
        if (api.isEmpty()) return;
        final Context c = context.getApplicationContext();
        final long bytes = pending;
        final String s = server, k = code, url = api;
        pending = 0;
        queue.execute(() -> {
            try {
                JSONObject body = new JSONObject().put("device", deviceId(c)).put("code", k)
                        .put("server", s).put("bytes", bytes).put("off", off);
                HttpURLConnection h = (HttpURLConnection) new URL(url + "/beat").openConnection();
                h.setConnectTimeout(10000);
                h.setReadTimeout(10000);
                h.setDoOutput(true);
                h.setRequestProperty("content-type", "application/json");
                try (OutputStream out = h.getOutputStream()) { out.write(body.toString().getBytes("UTF-8")); }
                try (InputStream in = h.getInputStream(); Scanner sc = new Scanner(in, "UTF-8").useDelimiter("\\A")) {
                    if (new JSONObject(sc.next()).optBoolean("revoked"))
                        c.getSharedPreferences("act", 0).edit().putLong("exp", 0).apply();
                }
            } catch (Exception e) {
                synchronized (Report.class) { if (s.equals(server)) pending += bytes; }
            }
        });
    }
}
