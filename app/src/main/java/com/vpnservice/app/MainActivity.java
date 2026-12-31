package com.vpnservice.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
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
    private android.webkit.ValueCallback<Uri[]> picker;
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
        web.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, android.webkit.ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (picker != null) picker.onReceiveValue(null);
                picker = cb;
                try { startActivityForResult(params.createIntent(), 77); }
                catch (Exception e) { picker = null; return false; }
                return true;
            }
        });
        web.getSettings().setTextZoom(100); // ما يتأثر بحجم خط التلفون
        web.getSettings().setSupportZoom(false);
        web.getSettings().setBuiltInZoomControls(false);
        web.getSettings().setDisplayZoomControls(false);
        web.setBackgroundColor(0xFF0F1226);
        web.setOverScrollMode(android.view.View.OVER_SCROLL_NEVER);
        web.setVerticalScrollBarEnabled(false);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView v, String url) {
                WebUpdate.check(getApplicationContext(), v);
            }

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
        try {
            JobScheduler js = (JobScheduler) getSystemService(JOB_SCHEDULER_SERVICE);
            if (!Cfg.STATUS_URL.isEmpty() && js.getPendingJob(77) == null) {
                js.schedule(new JobInfo.Builder(77, new ComponentName(this, PollJob.class))
                        .setPeriodic(15 * 60 * 1000L).setPersisted(true)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build());
            }
        } catch (Exception ignored) { }
        WebUpdate.load(this, web);
        WebUpdate.fetch(getApplicationContext());
    }

    private void go() {
        if (pending == null) return;
        startForegroundService(new Intent(this, VpnSvc.class).putExtra("link", pending));
    }

    @SuppressWarnings("deprecation")
    @Override
    protected void onActivityResult(int r, int c, Intent d) {
        super.onActivityResult(r, c, d);
        if (r == 77) { // اختيار صورة للشكوى
            if (picker != null) picker.onReceiveValue(android.webkit.WebChromeClient.FileChooserParams.parseResult(c, d));
            picker = null;
            return;
        }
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
        @SuppressWarnings("deprecation")
        public int version() {
            try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode; }
            catch (Exception e) { return 0; }
        }

        @JavascriptInterface
        public void downloadUpdate(final String url) {
            Updater.download(MainActivity.this, url, (st, v) -> runOnUiThread(() ->
                    web.evaluateJavascript("window.onUpd&&window.onUpd(" + JSONObject.quote(st)
                            + "," + JSONObject.quote(v) + ")", null)));
        }

        @JavascriptInterface
        public void installUpdate() {
            runOnUiThread(() -> Updater.install(MainActivity.this));
        }

        @JavascriptInterface
        public String deviceId() { return Report.deviceId(MainActivity.this); }

        @JavascriptInterface
        public void setReport(String api, String code, String server) {
            getSharedPreferences("report", 0).edit().putString("api", api)
                    .putString("code", code).putString("server", server).apply();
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
        public String usage() {
            SharedPreferences up = getSharedPreferences("usage", 0);
            return "{\"ok\":" + VpnSvc.usageOk + ",\"sRx\":" + VpnSvc.sRx + ",\"sTx\":" + VpnSvc.sTx
                    + ",\"tRx\":" + up.getLong("rx", 0) + ",\"tTx\":" + up.getLong("tx", 0) + "}";
        }

        @JavascriptInterface
        public void resetUsage() {
            getSharedPreferences("usage", 0).edit().clear().apply();
            VpnSvc.sRx = 0;
            VpnSvc.sTx = 0;
        }

        @JavascriptInterface
        public void setActivation(String exp, String ls) {
            try {
                getSharedPreferences("act", 0).edit().putLong("exp", Long.parseLong(exp))
                        .putLong("ls", Math.max(Long.parseLong(ls), getSharedPreferences("act", 0).getLong("ls", 0))).apply();
            } catch (Exception ignored) { }
        }

        @JavascriptInterface
        public String getOpts() {
            try {
                SharedPreferences p = Opts.get(MainActivity.this);
                android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
                return new JSONObject().put("reconnect", p.getBoolean("reconnect", false))
                        .put("wake", p.getBoolean("wake", false)).put("quic", p.getBoolean("quic", false))
                        .put("exclude", p.getBoolean("exclude", false))
                        .put("dns", p.getString("dns", "cloudflare")).put("apps", p.getString("apps", ""))
                        .put("battery", pm.isIgnoringBatteryOptimizations(getPackageName())).toString();
            } catch (Exception e) {
                return "{}";
            }
        }

        @JavascriptInterface
        public void setOpt(String key, String value) {
            SharedPreferences.Editor e = Opts.get(MainActivity.this).edit();
            if (key.equals("dns") || key.equals("apps")) e.putString(key, value);
            else if (key.equals("reconnect") || key.equals("wake") || key.equals("quic") || key.equals("exclude"))
                e.putBoolean(key, value.equals("1"));
            else return;
            e.apply();
        }

        /** يطبق الإعدادات على الاتصال الشغال */
        @JavascriptInterface
        public void applyOpts() {
            if (VpnSvc.running) startService(new Intent(MainActivity.this, VpnSvc.class).setAction("apply"));
        }

        @JavascriptInterface
        public void openBattery() {
            open(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
        }

        @JavascriptInterface
        public void openVpnSettings() { open(android.provider.Settings.ACTION_VPN_SETTINGS); }

        private void open(final String action) {
            runOnUiThread(() -> {
                try { startActivity(new Intent(action)); } catch (Exception ignored) { }
            });
        }

        @JavascriptInterface
        public void listApps() {
            new Thread(() -> {
                org.json.JSONArray out = new org.json.JSONArray();
                try {
                    android.content.pm.PackageManager pm = getPackageManager();
                    Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                    java.util.HashSet<String> seen = new java.util.HashSet<>();
                    for (android.content.pm.ResolveInfo r : pm.queryIntentActivities(q, 0)) {
                        String pkg = r.activityInfo.packageName;
                        if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
                        out.put(new JSONObject().put("p", pkg).put("n", r.loadLabel(pm).toString()));
                    }
                } catch (Exception ignored) { }
                final String json = out.toString();
                runOnUiThread(() -> web.evaluateJavascript("window.onApps&&window.onApps("
                        + JSONObject.quote(json) + ")", null));
            }).start();
        }

        @JavascriptInterface
        public String getStatusUrl() { return Cfg.STATUS_URL; }

        @JavascriptInterface
        public void saveStatus(String json) {
            getSharedPreferences("status", 0).edit().putString("json", json).apply();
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
