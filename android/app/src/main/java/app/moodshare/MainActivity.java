package app.moodshare;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;

/** Shows the bundled web app (docs/) and passes the pairing and moods on to the widget. */
public class MainActivity extends Activity {
    // Reserved by Google for apps' own files; requests to it never leave the phone.
    private static final String HOST = "appassets.androidplatform.net";
    private WebView web;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.setBackgroundColor(getColor(R.color.bg));
        FrameLayout root = new FrameLayout(this);
        root.addView(web);
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        if (BuildConfig.DEBUG) { // for testing against a local server
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
            WebView.setWebContentsDebuggingEnabled(true);
        }
        web.setWebChromeClient(new WebChromeClient()); // needed for confirm()
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return HOST.equals(r.getUrl().getHost()) ? asset(r.getUrl().getPath()) : null;
            }

            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return !HOST.equals(r.getUrl().getHost()); // the bridge is only for our own page
            }

            /** Android may kill the page to free memory; without this the whole app would crash. */
            @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail detail) {
                if (detail.didCrash()) finish(); else recreate();
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "MoodNative");
        web.loadUrl("https://" + HOST + "/index.html");
    }

    @Override protected void onDestroy() {
        web.destroy();
        super.onDestroy();
    }

    private WebResourceResponse asset(String path) {
        String type = path.endsWith(".html") ? "text/html" : path.endsWith(".js") ? "text/javascript"
                : path.endsWith(".css") ? "text/css" : path.endsWith(".png") ? "image/png" : "application/json";
        try {
            return new WebResourceResponse(type, "utf-8", getAssets().open(path.substring(1)));
        } catch (IOException e) {
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, new ByteArrayInputStream(new byte[0]));
        }
    }

    /** Called from docs/app.js as window.MoodNative. */
    public final class Bridge {
        @JavascriptInterface public void pair(String json) throws JSONException {
            Store.savePair(MainActivity.this, new JSONObject(json));
            MoodWidget.render(MainActivity.this);
            RefreshJob.schedule(MainActivity.this);
            LiveService.start(MainActivity.this);
        }

        @JavascriptInterface public void unpair() {
            RefreshJob.cancel(MainActivity.this);
            LiveService.stop(MainActivity.this);
            Store.clear(MainActivity.this);
            MoodWidget.render(MainActivity.this);
        }

        @JavascriptInterface public void showMood(String json) throws JSONException {
            JSONObject pair = Store.pair(MainActivity.this);
            if (pair == null) return;
            Store.saveMood(MainActivity.this, new JSONObject(json), pair);
            MoodWidget.render(MainActivity.this);
        }

        @JavascriptInterface public void share(String text) {
            startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, text), "Send pairing code"));
        }

        /** True while battery saving may still cut off live updates. */
        @JavascriptInterface public boolean batteryLimited() {
            return !getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
        }

        @SuppressLint("BatteryLife") // not a Play Store app, and instant updates are its purpose
        @JavascriptInterface public void allowBackground() {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
        }

        @JavascriptInterface public boolean canAddWidget() {
            return getSystemService(AppWidgetManager.class).isRequestPinAppWidgetSupported();
        }

        @JavascriptInterface public void addWidget() {
            getSystemService(AppWidgetManager.class)
                    .requestPinAppWidget(new ComponentName(MainActivity.this, MoodWidget.class), null, null);
        }
    }
}
