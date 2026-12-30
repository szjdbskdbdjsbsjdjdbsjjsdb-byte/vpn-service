package com.vpnservice.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONObject;

/** يجيب ملف الحالة، يحفظه، ويطلع إشعار نظام للإشعارات الجديدة */
final class StatusPoll {
    private StatusPoll() { }

    static String run(Context c) {
        String json = StatusClient.fetch(Cfg.STATUS_URL);
        if (json == null) return null;
        SharedPreferences p = c.getSharedPreferences("status", 0);
        p.edit().putString("json", json).apply();
        try {
            JSONObject n = new JSONObject(json).optJSONObject("notice");
            if (n != null) {
                if (n.optString("title", "").isEmpty() && n.optString("msg", "").isEmpty()) {
                    ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(77);
                }
                int id = n.optInt("id", 0);
                if (id > p.getInt("notified", 0)) {
                    p.edit().putInt("notified", id).apply();
                    String title = n.optString("title", ""), msg = n.optString("msg", "");
                    if (n.optBoolean("push", true) && (!title.isEmpty() || !msg.isEmpty())) {
                        notifyUser(c, title.isEmpty() ? "VPN service" : title, msg);
                    }
                }
            }
        } catch (Exception ignored) { }
        return json;
    }

    static boolean storedMaintenance(Context c) {
        return StatusClient.maintenance(c.getSharedPreferences("status", 0).getString("json", ""));
    }

    static void notifyUser(Context c, String title, String msg) {
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new NotificationChannel("notice", "إشعارات", NotificationManager.IMPORTANCE_DEFAULT));
            PendingIntent pi = PendingIntent.getActivity(c, 1, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
            Notification n = new Notification.Builder(c, "notice").setContentTitle(title).setContentText(msg)
                    .setStyle(new Notification.BigTextStyle().bigText(msg))
                    .setSmallIcon(android.R.drawable.ic_dialog_info).setContentIntent(pi).setAutoCancel(true).build();
            nm.notify(77, n);
        } catch (Exception ignored) { }
    }
}
