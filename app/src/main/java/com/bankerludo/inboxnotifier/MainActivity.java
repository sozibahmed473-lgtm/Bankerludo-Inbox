package com.bankerludo.inboxnotifier;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class MainActivity extends AppCompatActivity {

    public static final String INBOX_URL = "https://shophyfast.com/admin#inbox";
    public static final String PREFS_NAME = "BankerludoInboxPrefs_v4";
    public static boolean isAppInForeground = false;

    private WebView webView;
    private ValueCallback<Uri[]> filePathCallback;

    private final ActivityResultLauncher<Intent> fileChooserLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (filePathCallback == null) return;
                Uri[] results = null;
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    String dataString = result.getData().getDataString();
                    if (dataString != null) {
                        results = new Uri[]{Uri.parse(dataString)};
                    }
                }
                filePathCallback.onReceiveValue(results);
                filePathCallback = null;
            });

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        requestNotificationPermission();

        webView = findViewById(R.id.webView);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        cookieManager.setAcceptThirdPartyCookies(webView, true);

        webView.addJavascriptInterface(new ForegroundBridge(), "AndroidFgBridge");

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                }
                filePathCallback = callback;
                Intent intent = params.createIntent();
                try {
                    fileChooserLauncher.launch(intent);
                } catch (Exception e) {
                    filePathCallback = null;
                    return false;
                }
                return true;
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (url.contains("shophyfast.com")) {
                    return false;
                }
                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                startActivity(intent);
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                cookieManager.flush();
                if (url != null && !url.contains("login")) {
                    if (url.endsWith("/admin") || url.endsWith("/admin/")) {
                        view.evaluateJavascript("if (!window.location.hash) { window.location.hash = '#inbox'; }", null);
                    }
                    injectCustomScript();
                    startWatcherService();
                }
            }
        });

        webView.loadUrl(INBOX_URL);
    }

    private void injectCustomScript() {
        String js =
            "(function() {" +
            "   function hideTopBars() {" +
            "       let allEls = document.querySelectorAll('div, nav, header, section');" +
            "       for (let el of allEls) {" +
            "           if (el.dataset.hiddenByApp) continue;" +
            "           let txt = (el.innerText || '').trim();" +
            "           let rect = el.getBoundingClientRect();" +
            "           if (rect.top >= 0 && rect.top < 180 && rect.height > 28 && rect.height < 85 && rect.width > 250) {" +
            "               let isSafe = !txt.includes('Unread') && !txt.includes('Name, number') && !txt.includes('Banker Ludo');" +
            "               let isHeaderBar = isSafe && txt === 'Inbox';" +
            "               let isFilterBar = isSafe && (txt.includes('Mute:') || txt.includes('Shophy AI:'));" +
            "               if (isHeaderBar || isFilterBar) {" +
            "                   el.style.setProperty('display', 'none', 'important');" +
            "                   el.dataset.hiddenByApp = 'true';" +
            "               }" +
            "           }" +
            "       }" +
            "   }" +
            "   hideTopBars();" +
            "   if (!window.barObserver) {" +
            "       window.barObserver = new MutationObserver(hideTopBars);" +
            "       window.barObserver.observe(document.body, { childList: true, subtree: true });" +
            "   }" +
            "   if (window.fgWatcherStarted) return;" +
            "   window.fgWatcherStarted = true;" +
            "   function scanUnreadOnly() {" +
            "       hideTopBars();" +
            "       let items = document.querySelectorAll('div, li, a');" +
            "       let batch = [];" +
            "       let seenInLoop = new Set();" +
            "       for (let el of items) {" +
            "           let t = (el.innerText || '').trim();" +
            "           if (t.includes('Banker Ludo') && t.split('Banker Ludo').length === 2 && t.length > 12 && t.length < 300) {" +
            "               let lines = t.split('\\n').map(s => s.trim()).filter(s => s.length > 0);" +
            "               let badgeLine = lines.find(l => /^\\d{1,3}$/.test(l) && parseInt(l, 10) > 0);" +
            "               if (!badgeLine) continue;" +
            "               let clean = lines.filter(l => " +
            "                   l !== 'Banker Ludo' && " +
            "                   l !== '• Banker Ludo' && " +
            "                   l !== '● Banker Ludo' && " +
            "                   l !== 'AI Off' && " +
            "                   l !== 'AI On' && " +
            "                   !/^\\d{1,3}$/.test(l) && " +
            "                   !/^\\d{1,2}:\\d{2}(\\s?[AP]M)?$/i.test(l) && " +
            "                   !/^[●•]?\\s*\\d+[smhd](\\s+\\d+[smhd])?$/i.test(l) && " +
            "                   !/^(Just now|Yesterday)$/i.test(l) && " +
            "                   l !== '●' && l !== '•'" +
            "               );" +
            "               if (clean.length >= 2) {" +
            "                   let pair = clean[0] + '|||' + clean[1] + '|||' + badgeLine;" +
            "                   if (!seenInLoop.has(pair)) {" +
            "                       seenInLoop.add(pair);" +
            "                       batch.push(pair);" +
            "                       if (batch.length >= 15) break;" +
            "                   }" +
            "               }" +
            "           }" +
            "       }" +
            "       AndroidFgBridge.onUnreadScanned(batch.join('@@@'));" +
            "   }" +
            "   setInterval(scanUnreadOnly, 1500);" +
            "})();";
        webView.evaluateJavascript(js, null);
    }

    public static synchronized String[] checkUnreadBatch(Context context, String rawBatch) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        boolean wasInitialized = prefs.getBoolean("unread_initialized", false);
        String historyStr = prefs.getString("notified_unread_sigs", "");

        List<String> history = new ArrayList<>();
        if (!historyStr.isEmpty()) {
            history.addAll(Arrays.asList(historyStr.split(";;;")));
        }

        String[] newUnreadResult = null;
        boolean changed = false;

        if (rawBatch != null && !rawBatch.isEmpty()) {
            String[] pairs = rawBatch.split("@@@");
            for (String pair : pairs) {
                String[] parts = pair.split("\\|\\|\\|", 3);
                if (parts.length < 3) continue;

                String sender = parts[0].trim();
                String message = parts[1].trim();
                String badgeCount = parts[2].trim();
                if (sender.isEmpty() || message.isEmpty() || badgeCount.isEmpty()) continue;

                String sig = sender + "|" + message + "|" + badgeCount;
                if (!history.contains(sig)) {
                    history.add(0, sig);
                    changed = true;
                    if (wasInitialized && newUnreadResult == null && !message.startsWith("You:")) {
                        newUnreadResult = new String[]{sender, message};
                    }
                }
            }
        }

        if (changed || !wasInitialized) {
            if (history.size() > 150) {
                history = new ArrayList<>(history.subList(0, 150));
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < history.size(); i++) {
                if (i > 0) sb.append(";;;");
                sb.append(history.get(i));
            }
            prefs.edit()
                 .putString("notified_unread_sigs", sb.toString())
                 .putBoolean("unread_initialized", true)
                 .apply();
        }

        return newUnreadResult;
    }

    public class ForegroundBridge {
        @JavascriptInterface
        public void onUnreadScanned(String rawBatch) {
            String[] newMsg = checkUnreadBatch(MainActivity.this, rawBatch);
            if (newMsg != null) {
                runOnUiThread(() -> playNotificationSound());
            }
        }
    }

    private void playNotificationSound() {
        try {
            Uri notificationUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            Ringtone ringtone = RingtoneManager.getRingtone(getApplicationContext(), notificationUri);
            if (ringtone != null) {
                ringtone.play();
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        isAppInForeground = true;
    }

    @Override
    protected void onPause() {
        super.onPause();
        isAppInForeground = false;
        CookieManager.getInstance().flush();
        startWatcherService();
    }

    private void startWatcherService() {
        Intent serviceIntent = new Intent(this, InboxWatcherService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 101);
            }
        }
    }

    @Override
    public void onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }
}
