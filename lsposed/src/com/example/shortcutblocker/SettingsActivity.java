package com.example.shortcutblocker;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ComponentName;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URLDecoder;

/**
 * ShortcutBlocker 设置：直接复用原 KernelSU WebUI 的 index.html（assets/index.html），
 * 用 WebView + 一个 js bridge 模拟原 KernelSU 的 window.ksu 对象。
 */
public class SettingsActivity extends Activity {
    private WebView web;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window window = getWindow();
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.setStatusBarColor(Color.parseColor("#0a0f14"));
        window.setNavigationBarColor(Color.parseColor("#0a0f14"));
        if (Build.VERSION.SDK_INT >= 29) window.setNavigationBarContrastEnforced(false);
        window.getDecorView().setSystemUiVisibility(
                window.getDecorView().getSystemUiVisibility()
                        & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                        & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        web = new WebView(this);
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(true);
        web.addJavascriptInterface(new KsuBridge(), "ksu");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                try {
                    String url = request.getUrl().toString();
                    if (url.startsWith("ksu://icon/")) {
                        String pkg = URLDecoder.decode(url.substring("ksu://icon/".length()), "UTF-8");
                        return iconResponse(pkg);
                    }
                } catch (Throwable t) { }
                return null;
            }
        });
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }

    private WebResourceResponse iconResponse(String pkg) {
        try {
            Drawable d = getPackageManager().getApplicationIcon(pkg);
            int sz = 144;
            Bitmap bm = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bm);
            d.setBounds(0, 0, sz, sz);
            d.draw(c);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            bm.compress(Bitmap.CompressFormat.PNG, 100, bos);
            return new WebResourceResponse("image/png", "utf-8", new ByteArrayInputStream(bos.toByteArray()));
        } catch (Throwable t) {
            return null;
        }
    }

    private class KsuBridge {
        @JavascriptInterface
        public void exec(final String command, final String options, final String callbackName) {
            new Thread(new Runnable() {
                public void run() {
                    int code = -1;
                    String out = "";
                    String err = "";
                    try {
                        Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", command});
                        BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = r.readLine()) != null) sb.append(line).append('\n');
                        out = sb.toString();
                        BufferedReader e = new BufferedReader(new InputStreamReader(p.getErrorStream(), "UTF-8"));
                        StringBuilder eb = new StringBuilder();
                        while ((line = e.readLine()) != null) eb.append(line).append('\n');
                        err = eb.toString();
                        code = p.waitFor();
                    } catch (Throwable t) {
                        err = String.valueOf(t);
                    }
                    evaluateCallback(callbackName, code, out, err);
                }
            }).start();
        }

        @JavascriptInterface
        public String getPackagesInfo(String namesJson) {
            try {
                JSONArray names = new JSONArray(namesJson);
                JSONArray res = new JSONArray();
                PackageManager pm = getPackageManager();
                for (int i = 0; i < names.length(); i++) {
                    String pkg = names.getString(i);
                    try {
                        PackageInfo pi = pm.getPackageInfo(pkg, 0);
                        ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                        JSONObject o = new JSONObject();
                        o.put("packageName", pkg);
                        o.put("appLabel", String.valueOf(ai.loadLabel(pm)));
                        o.put("versionName", pi.versionName == null ? "" : pi.versionName);
                        res.put(o);
                    } catch (Throwable t) { }
                }
                return res.toString();
            } catch (Throwable t) { return "[]"; }
        }

        @JavascriptInterface
        public void toast(final String text) {
            runOnUiThread(new Runnable() { public void run() { Toast.makeText(SettingsActivity.this, text, Toast.LENGTH_SHORT).show(); } });
        }

        @JavascriptInterface
        public boolean isDesktopVisible() {
            int st = getPackageManager().getComponentEnabledSetting(new ComponentName(getPackageName(), getPackageName() + ".SettingsLauncher"));
            return st != PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        }

        @JavascriptInterface
        public void setDesktopVisible(boolean visible) {
            getPackageManager().setComponentEnabledSetting(
                    new ComponentName(getPackageName(), getPackageName() + ".SettingsLauncher"),
                    visible ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP);
            toast(visible ? "桌面图标已显示" : "已隐藏桌面图标（可从系统设置→应用→ShortcutBlocker 设置→打开）");
        }
    }

    private void evaluateCallback(final String callbackName, final int code, final String out, final String err) {
        final String js = "window[" + JSONObject.quote(callbackName) + "](" + code + "," + JSONObject.quote(out) + "," + JSONObject.quote(err) + ")";
        runOnUiThread(new Runnable() {
            public void run() { web.evaluateJavascript(js, null); }
        });
    }
}
