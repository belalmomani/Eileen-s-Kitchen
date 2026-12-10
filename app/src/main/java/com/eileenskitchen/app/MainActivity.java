package com.eileenskitchen.app;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JsResult;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.browser.customtabs.CustomTabsIntent;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import java.util.concurrent.TimeUnit;

public class MainActivity extends ComponentActivity {
    private static final String HOST = "eileenskitchen.xo.je";
    private static final String BASE = "https://" + HOST + "/";
    private static final String OFFLINE_HTML =
        "<html dir='rtl'><head><meta name='viewport' content='width=device-width,initial-scale=1'></head>"
        + "<body style='font-family:sans-serif;text-align:center;padding:48px 24px;color:#333'>"
        + "<div style='font-size:56px'>📡</div><h2>لا يوجد اتصال بالإنترنت</h2>"
        + "<p>تحقق من الاتصال ثم حاول مرة أخرى.</p>"
        + "<p><a href='" + BASE + "' style='display:inline-block;background:#FF5722;color:#fff;"
        + "padding:12px 28px;border-radius:10px;text-decoration:none;font-size:16px'>إعادة المحاولة</a></p>"
        + "</body></html>";

    private WebView web;
    private final Handler loop = new Handler(Looper.getMainLooper());
    private final Runnable pollLoop = new Runnable() { public void run() {
        new Thread(new Runnable() { public void run() { Notifier.pollOnce(getApplicationContext()); } }).start();
        loop.postDelayed(this, 30000);
    }};
    private ValueCallback<Uri[]> filePathCb;

    private static boolean isOurHost(String h) {
        return h != null && (h.equals(HOST) || h.endsWith("." + HOST));
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);

        // Android 15+ يفرض العرض الحافّي: نعالج الحواف يدوياً حتى لا يتداخل الموقع مع شريط الحالة/التنقل/لوحة المفاتيح
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        web = new WebView(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.WHITE);
        root.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        WindowInsetsControllerCompat wic = WindowCompat.getInsetsController(getWindow(), root);
        wic.setAppearanceLightStatusBars(true);
        wic.setAppearanceLightNavigationBars(true);

        // زر/إيماءة الرجوع (الطريقة المدعومة في Android 16)
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (web.canGoBack()) web.goBack();
                else { setEnabled(false); getOnBackPressedDispatcher().onBackPressed(); }
            }
        });

        Notifier.ensureChannels(this);
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7);
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("poll", ExistingPeriodicWorkPolicy.KEEP,
                new PeriodicWorkRequest.Builder(PollWorker.class, 15, TimeUnit.MINUTES)
                        .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build());
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView v, String url) {
                CookieManager.getInstance().flush();
                if (url != null && url.startsWith(BASE)) Notifier.registerAsync(MainActivity.this);
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                // عند انقطاع الإنترنت نعرض صفحة ودّية بدل صفحة خطأ المتصفح
                if (r != null && r.isForMainFrame()) v.loadDataWithBaseURL(BASE, OFFLINE_HTML, "text/html", "UTF-8", null);
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                String pth = u.getPath() == null ? "" : u.getPath(), q = u.getQuery() == null ? "" : u.getQuery();
                if (HOST.equals(u.getHost()) && (pth.endsWith("/logout.php") || pth.endsWith("/logout") || q.contains("action=logout")))
                    Notifier.revokeAsync(MainActivity.this);
                return null;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                String sc = u.getScheme(), h = u.getHost() == null ? "" : u.getHost();
                if ("http".equals(sc) || "https".equals(sc)) {
                    if (h.equals("accounts.google.com") || (isOurHost(h) && u.getPath() != null && u.getPath().contains("/auth/google_login"))) {
                        // Google يمنع الدخول داخل WebView، فنفتحه في Chrome Custom Tab
                        openTab(Uri.parse(BASE + "auth/google_login.php?app=1"));
                        return true;
                    }
                    if (isOurHost(h)) return false;
                }
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception e) {}
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            // نوافذ JavaScript (confirm/alert) تُعرض بشكل مضمون: مطلوبة لحذف الحساب ولوحة الإدارة
            @Override public boolean onJsAlert(WebView w, String url, String msg, final JsResult r) {
                if (isFinishing()) { r.cancel(); return true; }
                new AlertDialog.Builder(MainActivity.this).setMessage(msg)
                    .setPositiveButton("حسناً", (d, i) -> r.confirm())
                    .setOnCancelListener(d -> r.cancel()).show();
                return true;
            }
            @Override public boolean onJsConfirm(WebView w, String url, String msg, final JsResult r) {
                if (isFinishing()) { r.cancel(); return true; }
                new AlertDialog.Builder(MainActivity.this).setMessage(msg)
                    .setPositiveButton("نعم", (d, i) -> r.confirm())
                    .setNegativeButton("إلغاء", (d, i) -> r.cancel())
                    .setOnCancelListener(d -> r.cancel()).show();
                return true;
            }
            @Override public boolean onShowFileChooser(WebView w, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (filePathCb != null) filePathCb.onReceiveValue(null);
                filePathCb = cb;
                try { startActivityForResult(p.createIntent(), 1); }
                catch (Exception e) { filePathCb = null; return false; }
                return true;
            }
        });
        if (b != null) web.restoreState(b);
        else if (!handleIntent(getIntent())) web.loadUrl(BASE);
    }

    private void openTab(Uri u) {
        try { new CustomTabsIntent.Builder().build().launchUrl(this, u); }
        catch (Exception e) { startActivity(new Intent(Intent.ACTION_VIEW, u)); }
    }

    private boolean handleIntent(Intent i) {
        if (i != null && i.getStringExtra("open_url") != null) {
            String ou = i.getStringExtra("open_url");
            i.removeExtra("open_url");
            if (ou.startsWith(BASE)) { web.loadUrl(ou); return true; }
        }
        Uri d = i == null ? null : i.getData();
        if (d != null && "eileenskitchen".equals(d.getScheme())) {
            String t = d.getQueryParameter("token");
            if (t != null && t.matches("[a-f0-9]{64}")) {
                web.loadUrl(BASE + "auth/app_exchange.php?token=" + t);
                return true;
            }
        }
        return false;
    }

    @Override protected void onResume() { super.onResume(); loop.removeCallbacks(pollLoop); loop.postDelayed(pollLoop, 5000); }
    @Override protected void onPause() { super.onPause(); loop.removeCallbacks(pollLoop); CookieManager.getInstance().flush(); }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); handleIntent(i); }

    @Override protected void onActivityResult(int rq, int rs, Intent d) {
        if (rq == 1) {
            if (filePathCb != null) {
                filePathCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(rs, d));
                filePathCb = null;
            }
            return;
        }
        super.onActivityResult(rq, rs, d);
    }
    @Override protected void onSaveInstanceState(Bundle o) { super.onSaveInstanceState(o); web.saveState(o); }
}
