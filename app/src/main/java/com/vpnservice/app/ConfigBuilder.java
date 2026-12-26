package com.vpnservice.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URLDecoder;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ConfigBuilder {
    private static String g(Map<String, String> q, String k, String d) {
        String v = q.get(k);
        return (v == null || v.isEmpty()) ? d : v;
    }

    private static JSONObject tunIn() throws Exception {
        return new JSONObject().put("tag", "tun-in").put("protocol", "tun")
                .put("settings", new JSONObject().put("name", "xray0").put("MTU", 1500).put("userLevel", 0))
                .put("sniffing", new JSONObject().put("enabled", true).put("routeOnly", true)
                        .put("destOverride", new JSONArray(Arrays.asList("http", "tls", "quic"))));
    }

    private static JSONObject child(JSONObject o, String k) throws Exception {
        JSONObject c = o.optJSONObject(k);
        if (c == null) { c = new JSONObject(); o.put(k, c); }
        return c;
    }

    // resolve a server domain to an IP, keeping the domain for TLS / Host
    private static void resolve(JSONObject server, JSONObject out) throws Exception {
        String host = server.optString("address", "");
        if (host.isEmpty() || host.contains(":") || host.matches("[0-9.]+")) return;
        InetAddress[] all = InetAddress.getAllByName(host);
        InetAddress pick = all[0];
        for (InetAddress a : all) {
            if (a instanceof Inet4Address) { pick = a; break; }
        }
        server.put("address", pick.getHostAddress());
        JSONObject ss = out.optJSONObject("streamSettings");
        if (ss == null) return;
        if ("tls".equals(ss.optString("security"))) {
            JSONObject t = child(ss, "tlsSettings");
            if (t.optString("serverName", "").isEmpty()) t.put("serverName", host);
        }
        String net = ss.optString("network");
        if (net.equals("ws") || net.equals("httpupgrade") || net.equals("xhttp")) {
            JSONObject w = child(ss, net + "Settings");
            JSONObject h = w.optJSONObject("headers");
            if (w.optString("host", "").isEmpty() && (h == null || h.optString("Host", "").isEmpty())) w.put("host", host);
        }
    }

    // raw Xray/V2Ray JSON: keep its outbounds and routing, use our own TUN inbound
    private static String raw(String text) throws Exception {
        JSONObject c = new JSONObject(text);
        JSONArray obs = c.optJSONArray("outbounds");
        if (obs == null || obs.length() == 0) throw new Exception("كود JSON غير صحيح");
        JSONArray keep = new JSONArray();
        java.util.Set<String> dnsTags = new java.util.HashSet<>();
        for (int i = 0; i < obs.length(); i++) {
            JSONObject o = obs.getJSONObject(i);
            if ("dns".equals(o.optString("protocol"))) { dnsTags.add(o.optString("tag")); continue; }
            keep.put(o);
            JSONObject st = o.optJSONObject("settings");
            if (st == null) continue;
            JSONArray list = st.optJSONArray("vnext");
            if (list == null) list = st.optJSONArray("servers");
            if (list == null) resolve(st, o);
            else for (int j = 0; j < list.length(); j++) resolve(list.getJSONObject(j), o);
        }
        JSONObject routing = c.optJSONObject("routing");
        JSONArray rules = routing == null ? null : routing.optJSONArray("rules");
        if (rules != null) {
            JSONArray ok = new JSONArray();
            for (int i = 0; i < rules.length(); i++) {
                JSONObject r = rules.getJSONObject(i);
                String s = r.toString();
                // the app ships no geo files
                if (s.contains("geoip:") || s.contains("geosite:") || s.contains("ext:")
                        || dnsTags.contains(r.optString("outboundTag"))) continue;
                ok.put(r);
            }
            routing.put("rules", ok);
        }
        for (String k : new String[]{"remarks", "dns", "fakedns", "api", "stats", "metrics"}) c.remove(k);
        c.put("outbounds", keep);
        c.put("inbounds", new JSONArray().put(tunIn()));
        c.put("log", new JSONObject().put("loglevel", "warning"));
        return c.toString();
    }

    public static String build(String link) throws Exception {
        if (link.trim().startsWith("{")) return raw(link.trim());
        Matcher m = Pattern.compile(
                "^vless://([^@\\s]+)@(\\[[^\\]]+\\]|[^:/?#\\s]+):(\\d+)/?\\??([^#\\s]*)#?(.*)$",
                Pattern.CASE_INSENSITIVE).matcher(link.trim());
        if (!m.find()) throw new Exception("كود VLESS غير صحيح");
        String uuid = m.group(1);
        String host = m.group(2);
        if (host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length() - 1);
        int port = Integer.parseInt(m.group(3));
        Map<String, String> q = new HashMap<>();
        for (String part : m.group(4).split("&")) {
            if (part.isEmpty()) continue;
            String[] kv = part.split("=", 2);
            q.put(kv[0], kv.length > 1 ? URLDecoder.decode(kv[1], "UTF-8") : "");
        }
        String net = g(q, "type", "tcp");
        if (net.equals("splithttp")) net = "xhttp";
        String sec = g(q, "security", "none");
        String sni = g(q, "sni", g(q, "host", host));

        // resolve server address here (app is excluded from the VPN, so DNS goes direct)
        String ip;
        try {
            InetAddress[] all = InetAddress.getAllByName(host);
            InetAddress pick = all[0];
            for (InetAddress a : all) {
                if (a instanceof Inet4Address) { pick = a; break; }
            }
            ip = pick.getHostAddress();
        } catch (Exception e) {
            throw new Exception("ما كدرت أحول اسم السيرفر: " + host);
        }

        JSONObject user = new JSONObject().put("id", uuid).put("encryption", g(q, "encryption", "none"));
        String flow = g(q, "flow", "");
        if (!flow.isEmpty()) user.put("flow", flow);
        JSONObject vnext = new JSONObject().put("address", ip).put("port", port)
                .put("users", new JSONArray().put(user));

        JSONObject ss = new JSONObject().put("network", net);
        if (net.equals("ws")) {
            ss.put("wsSettings", new JSONObject().put("path", g(q, "path", "/"))
                    .put("headers", new JSONObject().put("Host", g(q, "host", sni))));
        } else if (net.equals("grpc")) {
            ss.put("grpcSettings", new JSONObject().put("serviceName", g(q, "serviceName", ""))
                    .put("multiMode", "multi".equals(q.get("mode"))));
        } else if (net.equals("httpupgrade")) {
            ss.put("httpupgradeSettings", new JSONObject().put("path", g(q, "path", "/"))
                    .put("host", g(q, "host", sni)));
        } else if (net.equals("xhttp")) {
            ss.put("xhttpSettings", new JSONObject().put("path", g(q, "path", "/"))
                    .put("host", g(q, "host", sni)).put("mode", g(q, "mode", "auto")));
        }
        ss.put("security", sec);
        if (sec.equals("tls")) {
            JSONObject t = new JSONObject().put("serverName", sni).put("fingerprint", g(q, "fp", "chrome"))
                    .put("allowInsecure", "1".equals(q.get("allowInsecure")));
            String alpn = g(q, "alpn", "");
            if (!alpn.isEmpty()) t.put("alpn", new JSONArray(Arrays.asList(alpn.split(","))));
            ss.put("tlsSettings", t);
        } else if (sec.equals("reality")) {
            ss.put("realitySettings", new JSONObject().put("serverName", sni)
                    .put("fingerprint", g(q, "fp", "chrome")).put("publicKey", g(q, "pbk", ""))
                    .put("shortId", g(q, "sid", "")).put("spiderX", g(q, "spx", "")));
        }

        JSONObject proxy = new JSONObject().put("tag", "proxy").put("protocol", "vless")
                .put("settings", new JSONObject().put("vnext", new JSONArray().put(vnext)))
                .put("streamSettings", ss);
        JSONObject tun = new JSONObject().put("tag", "tun-in").put("protocol", "tun")
                .put("settings", new JSONObject().put("name", "xray0").put("MTU", 1500).put("userLevel", 0))
                .put("sniffing", new JSONObject().put("enabled", true).put("routeOnly", true)
                        .put("destOverride", new JSONArray(Arrays.asList("http", "tls", "quic"))));

        return new JSONObject()
                .put("log", new JSONObject().put("loglevel", "warning"))
                .put("inbounds", new JSONArray().put(tun))
                .put("outbounds", new JSONArray().put(proxy)
                        .put(new JSONObject().put("tag", "direct").put("protocol", "freedom"))
                        .put(new JSONObject().put("tag", "block").put("protocol", "blackhole")))
                .toString();
    }
}
