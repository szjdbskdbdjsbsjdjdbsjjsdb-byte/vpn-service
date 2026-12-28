package com.vpnservice.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

/** إعدادات صفحة الضبط */
final class Opts {
    private Opts() { }

    static SharedPreferences get(Context c) { return c.getSharedPreferences("opt", 0); }

    static String[] dns(Context c) {
        String d = get(c).getString("dns", "cloudflare");
        if (d.equals("google")) return new String[]{"8.8.8.8", "8.8.4.4"};
        if (d.equals("adguard")) return new String[]{"94.140.14.14", "94.140.15.15"};
        if (d.equals("quad9")) return new String[]{"9.9.9.9", "149.112.112.112"};
        return new String[]{"1.1.1.1", "8.8.8.8"};
    }

    static String[] excluded(Context c) {
        SharedPreferences p = get(c);
        String a = p.getString("apps", "");
        return !p.getBoolean("exclude", false) || a.isEmpty() ? new String[0] : a.split(",");
    }

    /** منع QUIC: يحجب UDP 443 حتى يرجع يوتيوب وغيره إلى TCP */
    static String blockQuic(String cfg) throws Exception {
        JSONObject c = new JSONObject(cfg);
        c.getJSONArray("outbounds").put(new JSONObject().put("tag", "no-quic").put("protocol", "blackhole"));
        JSONObject r = c.optJSONObject("routing");
        if (r == null) { r = new JSONObject(); c.put("routing", r); }
        JSONArray rules = new JSONArray().put(new JSONObject().put("type", "field")
                .put("network", "udp").put("port", "443").put("outboundTag", "no-quic"));
        JSONArray old = r.optJSONArray("rules");
        if (old != null) for (int i = 0; i < old.length(); i++) rules.put(old.get(i));
        r.put("rules", rules);
        return c.toString();
    }
}
