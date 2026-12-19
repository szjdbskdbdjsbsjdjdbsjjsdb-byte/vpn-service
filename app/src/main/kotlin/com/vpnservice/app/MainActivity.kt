package com.vpnservice.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Socket

class MainActivity : Activity() {
    lateinit var web: WebView
    private var pending: String? = null

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        web = WebView(this)
        setContentView(web)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.setBackgroundColor(0xFF0F1226.toInt())
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val u = r.url
                if (u.scheme == "http" || u.scheme == "https") {
                    try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) {}
                    return true
                }
                return false
            }
        }
        web.addJavascriptInterface(Bridge(), "Android")
        VpnSvc.listener = { st, m ->
            runOnUiThread {
                web.evaluateJavascript("window.onVpn&&window.onVpn(" + JSONObject.quote(st) + "," + JSONObject.quote(m) + ")", null)
            }
        }
        web.loadUrl("file:///android_asset/index.html")
    }

    @Suppress("DEPRECATION")
    private fun askVpn(i: Intent) { startActivityForResult(i, 1) }

    private fun go() {
        val l = pending ?: return
        startForegroundService(Intent(this, VpnSvc::class.java).putExtra("link", l))
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(r: Int, c: Int, d: Intent?) {
        super.onActivityResult(r, c, d)
        if (r == 1) { if (c == RESULT_OK) go() else VpnSvc.emit("off") }
    }

    override fun onDestroy() { VpnSvc.listener = null; super.onDestroy() }

    inner class Bridge {
        @JavascriptInterface fun connect(link: String) {
            runOnUiThread {
                pending = link
                val i = VpnService.prepare(this@MainActivity)
                if (i != null) askVpn(i) else go()
            }
        }
        @JavascriptInterface fun disconnect() {
            startService(Intent(this@MainActivity, VpnSvc::class.java).setAction("stop"))
        }
        @JavascriptInterface fun isConnected(): Boolean = VpnSvc.running
        @JavascriptInterface fun ping(id: String, host: String, port: Int) {
            Thread {
                var ms = -1
                try {
                    val so = Socket()
                    val t = System.nanoTime()
                    so.connect(InetSocketAddress(host, port), 4000)
                    ms = ((System.nanoTime() - t) / 1_000_000).toInt().coerceAtLeast(1)
                    so.close()
                } catch (_: Exception) {}
                val k = id.filter { it.isLetterOrDigit() }
                runOnUiThread { web.evaluateJavascript("window.__pg&&window.__pg['$k']&&window.__pg['$k']($ms)", null) }
            }.start()
        }
    }
}
