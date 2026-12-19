package com.vpnservice.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URLDecoder

object ConfigBuilder {
    fun build(link: String): String {
        val m = Regex("^vless://([^@\\s]+)@(\\[[^\\]]+\\]|[^:/?#\\s]+):(\\d+)/?\\??([^#\\s]*)#?(.*)$", RegexOption.IGNORE_CASE)
            .find(link.trim()) ?: throw Exception("كود VLESS غير صحيح")
        val uuid = m.groupValues[1]
        val host = m.groupValues[2].removeSurrounding("[", "]")
        val port = m.groupValues[3].toInt()
        val q = HashMap<String, String>()
        m.groupValues[4].split("&").forEach {
            if (it.isNotEmpty()) {
                val kv = it.split("=", limit = 2)
                q[kv[0]] = URLDecoder.decode(kv.getOrElse(1) { "" }, "UTF-8")
            }
        }
        val net = (q["type"] ?: "tcp").let { if (it == "splithttp") "xhttp" else it }
        val sec = q["security"] ?: "none"
        val sni = q["sni"] ?: q["host"] ?: host

        // resolve server address here (app is excluded from the VPN, so DNS goes direct)
        val ip = try {
            val all = InetAddress.getAllByName(host)
            (all.firstOrNull { it is Inet4Address } ?: all[0]).hostAddress ?: host
        } catch (e: Exception) { throw Exception("ما كدرت أحول اسم السيرفر: $host") }

        val user = JSONObject().put("id", uuid).put("encryption", q["encryption"] ?: "none")
        q["flow"]?.takeIf { it.isNotEmpty() }?.let { user.put("flow", it) }
        val vnext = JSONObject().put("address", ip).put("port", port).put("users", JSONArray().put(user))

        val ss = JSONObject().put("network", net)
        when (net) {
            "ws" -> ss.put("wsSettings", JSONObject().put("path", q["path"] ?: "/")
                .put("headers", JSONObject().put("Host", q["host"] ?: sni)))
            "grpc" -> ss.put("grpcSettings", JSONObject().put("serviceName", q["serviceName"] ?: "")
                .put("multiMode", q["mode"] == "multi"))
            "httpupgrade" -> ss.put("httpupgradeSettings", JSONObject().put("path", q["path"] ?: "/")
                .put("host", q["host"] ?: sni))
            "xhttp" -> ss.put("xhttpSettings", JSONObject().put("path", q["path"] ?: "/")
                .put("host", q["host"] ?: sni).put("mode", q["mode"] ?: "auto"))
        }
        ss.put("security", sec)
        when (sec) {
            "tls" -> {
                val t = JSONObject().put("serverName", sni).put("fingerprint", q["fp"] ?: "chrome")
                    .put("allowInsecure", q["allowInsecure"] == "1")
                q["alpn"]?.takeIf { it.isNotEmpty() }?.let { a ->
                    t.put("alpn", JSONArray(a.split(",")))
                }
                ss.put("tlsSettings", t)
            }
            "reality" -> ss.put("realitySettings", JSONObject().put("serverName", sni)
                .put("fingerprint", q["fp"] ?: "chrome").put("publicKey", q["pbk"] ?: "")
                .put("shortId", q["sid"] ?: "").put("spiderX", q["spx"] ?: ""))
        }

        val proxy = JSONObject().put("tag", "proxy").put("protocol", "vless")
            .put("settings", JSONObject().put("vnext", JSONArray().put(vnext)))
            .put("streamSettings", ss)
        val tun = JSONObject().put("tag", "tun-in").put("protocol", "tun")
            .put("settings", JSONObject().put("name", "xray0").put("MTU", 1500).put("userLevel", 0))
            .put("sniffing", JSONObject().put("enabled", true).put("routeOnly", true)
                .put("destOverride", JSONArray(listOf("http", "tls", "quic"))))

        return JSONObject()
            .put("log", JSONObject().put("loglevel", "warning"))
            .put("inbounds", JSONArray().put(tun))
            .put("outbounds", JSONArray().put(proxy)
                .put(JSONObject().put("tag", "direct").put("protocol", "freedom"))
                .put(JSONObject().put("tag", "block").put("protocol", "blackhole")))
            .toString()
    }
}
