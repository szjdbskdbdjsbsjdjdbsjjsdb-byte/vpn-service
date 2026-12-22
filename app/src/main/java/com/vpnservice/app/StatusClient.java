package com.vpnservice.app;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

final class StatusClient {
    private StatusClient() { }

    /** يجيب ملف الحالة (JSON) أو null إذا فشل */
    static String fetch(String base) {
        if (base == null || base.isEmpty()) return null;
        HttpURLConnection c = null;
        try {
            URL u = new URL(base + (base.contains("?") ? "&" : "?") + "t=" + (System.currentTimeMillis() / 60000));
            c = (HttpURLConnection) u.openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setRequestProperty("Cache-Control", "no-cache");
            if (c.getResponseCode() != 200) return null;
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n, total = 0;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > 65536) return null;
                bo.write(buf, 0, n);
            }
            String s = bo.toString("UTF-8");
            new JSONObject(s);
            return s;
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    static boolean maintenance(String json) {
        try {
            JSONObject m = new JSONObject(json).optJSONObject("maintenance");
            return m != null && m.optBoolean("on", false);
        } catch (Exception e) {
            return false;
        }
    }

    static String maintenanceMsg(String json) {
        try {
            JSONObject m = new JSONObject(json).optJSONObject("maintenance");
            return m == null ? "" : m.optString("msg", "");
        } catch (Exception e) {
            return "";
        }
    }
}
