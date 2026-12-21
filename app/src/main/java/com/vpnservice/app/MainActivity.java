package com.vpnservice.app;

import android.Manifest;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import android.provider.Settings;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.net.InetSocketAddress;
import java.net.Socket;

public class MainActivity extends Activity {
    private WebView web;
    private String pending;

    @SuppressLint({"SetJavaScriptEnabled", "JavascriptInterface"})
    @Override
    protected void onCreate(Bundle s) {
        super.onCreate(s);
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
        }
        web = new WebView(this);
        setContentView(web);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.setBackgroundColor(0xFF0F1226);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                String sc = u.getScheme();
                if ("http".equals(sc) || "https".equals(sc)) {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
                    return true;
                }
                return false;
            }
        });
        web.addJavascriptInterface(new Bridge(), "Android");
        VpnSvc.listener = new VpnSvc.Listener() {
            @Override
            public void on(final String st, final String m) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        web.evaluateJavascript("window.onVpn&&window.onVpn(" + JSONObject.quote(st)
                                + "," + JSONObject.quote(m) + ")", null);
                    }
                });
            }
        };
        web.loadUrl("file:///android_asset/index.html");
    }

    private void go() {
        if (pending == null) return;
        startForegroundService(new Intent(this, VpnSvc.class).putExtra("link", pending));
    }

    @SuppressWarnings("deprecation")
    @Override
    protected void onActivityResult(int r, int c, Intent d) {
        super.onActivityResult(r, c, d);
        if (r == 1) {
            if (c == RESULT_OK) go(); else VpnSvc.emit("off", "");
        }
    }

    @Override
    protected void onDestroy() {
        VpnSvc.listener = null;
        super.onDestroy();
    }

    public class Bridge {
        @JavascriptInterface
        public void connect(final String link) {
            runOnUiThread(new Runnable() {
                @SuppressWarnings("deprecation")
                @Override public void run() {
                    pending = link;
                    Intent i = VpnService.prepare(MainActivity.this);
                    if (i != null) startActivityForResult(i, 1); else go();
                }
            });
        }

        @JavascriptInterface
        public void disconnect() {
            startService(new Intent(MainActivity.this, VpnSvc.class).setAction("stop"));
        }

        @JavascriptInterface
        public void share(final String text) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType("text/plain");
                    i.putExtra(Intent.EXTRA_TEXT, text);
                    startActivity(Intent.createChooser(i, "مشاركة"));
                }
            });
        }

        @JavascriptInterface
        public void copy(final String text) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText("vless", text));
                }
            });
        }

        @JavascriptInterface
        public String paste() {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm.hasPrimaryClip()) {
                    ClipData d = cm.getPrimaryClip();
                    if (d != null && d.getItemCount() > 0) {
                        CharSequence c = d.getItemAt(0).coerceToText(MainActivity.this);
                        return c == null ? "" : c.toString();
                    }
                }
            } catch (Exception ignored) { }
            return "";
        }

        @JavascriptInterface
        public String deviceId() {
            try {
                String id = Settings.Secure.getString(getContentResolver(), Settings.Secure.ANDROID_ID);
                java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
                byte[] h = md.digest((id + "|vpnservice").getBytes("UTF-8"));
                StringBuilder sb = new StringBuilder("a");
                for (int i = 0; i < 12; i++) sb.append(String.format("%02x", h[i]));
                return sb.toString();
            } catch (Exception e) { return ""; }
        }

        @JavascriptInterface
        public void post(final String id, final String url, final String key, final String body) {
            new Thread(new Runnable() {
                @Override public void run() {
                    int st = 0;
                    String tx = "";
                    try {
                        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                        c.setConnectTimeout(8000);
                        c.setReadTimeout(10000);
                        c.setRequestMethod("POST");
                        c.setRequestProperty("Content-Type", "application/json");
                        c.setRequestProperty("apikey", key);
                        if (key.startsWith("eyJ")) c.setRequestProperty("Authorization", "Bearer " + key);
                        c.setDoOutput(true);
                        OutputStream o = c.getOutputStream();
                        o.write(body.getBytes("UTF-8"));
                        o.close();
                        st = c.getResponseCode();
                        InputStream is = st >= 400 ? c.getErrorStream() : c.getInputStream();
                        ByteArrayOutputStream bo = new ByteArrayOutputStream();
                        if (is != null) {
                            byte[] buf = new byte[4096];
                            int n;
                            while ((n = is.read(buf)) != -1) bo.write(buf, 0, n);
                            is.close();
                        }
                        tx = bo.toString("UTF-8");
                    } catch (Exception e) { st = 0; tx = String.valueOf(e); }
                    StringBuilder sb = new StringBuilder();
                    for (char ch : id.toCharArray()) if (Character.isLetterOrDigit(ch)) sb.append(ch);
                    final String k = sb.toString();
                    final int fst = st;
                    final String ftx = tx;
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            web.evaluateJavascript("window.__ht&&window.__ht['" + k + "']&&window.__ht['" + k + "'](" + fst + "," + JSONObject.quote(ftx) + ")", null);
                        }
                    });
                }
            }).start();
        }

        @JavascriptInterface
        public boolean isConnected() { return VpnSvc.running; }

        @JavascriptInterface
        public void ping(final String id, final String host, final int port) {
            new Thread(new Runnable() {
                @Override public void run() {
                    int ms = -1;
                    try {
                        Socket so = new Socket();
                        long t = System.nanoTime();
                        so.connect(new InetSocketAddress(host, port), 4000);
                        ms = (int) Math.max(1, (System.nanoTime() - t) / 1000000);
                        so.close();
                    } catch (Exception ignored) { }
                    StringBuilder sb = new StringBuilder();
                    for (char ch : id.toCharArray()) if (Character.isLetterOrDigit(ch)) sb.append(ch);
                    final String k = sb.toString();
                    final int fms = ms;
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            web.evaluateJavascript("window.__pg&&window.__pg['" + k + "']&&window.__pg['" + k + "'](" + fms + ")", null);
                        }
                    });
                }
            }).start();
        }
    }
}
