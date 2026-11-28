package com.web2native.fast;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.Window;
import android.webkit.CookieManager;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.ValueCallback;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.util.Arrays;
import java.util.List;

/**
 * Minimal, low-overhead Android shell for a pasted website URL.
 * There is no bundled browser engine: it uses the System WebView already on the device.
 */
public class MainActivity extends Activity {

    private static final String TAG = "Web2Native";

    private static final String PREFS = "web2native_state";
    private static final String KEY_LAST_URL = "last_url";
    private static final String STATE_KEY = "web2native_webview";
    private static final String JS_SNAPSHOT_KEY = "web2native_page_snapshot:";
    private static final int BORDER_COLOR = Color.rgb(160, 174, 192);
    private static final int BRAND_COLOR = Color.rgb(19, 23, 34);
    private static final int BORDER_WIDTH_DP = 2;
    /* Short splash fallback: a stalled Web2Native request must not hold the app open. */
    private static final int SPLASH_FALLBACK_MS = 1200;

    /* Analytics / affiliate trackers. Blocking them removes network work and JS cost. */
    private static final List<String> BLOCKED_HOSTS = Arrays.asList(
            "r.wdfl.co",
            "google-analytics.com",
            "doubleclick.net",
            "hotjar.com",
            "segment.io",
            "mixpanel.com",
            "amplitude.com"
    );

    private WebView web;
    private FrameLayout rootView;
    private FrameLayout splash;
    private View floatingTrigger;
    private ImageButton refreshButton;
    private float triggerDownX;
    private float triggerDownY;
    private int triggerStartX;
    private int triggerStartY;
    private boolean triggerMoved;
    private boolean splashHidden = false;
    private final Handler handler = new Handler();
    /* Separate handler: hideSplash() clears the other one. */
    private final Handler restoreHandler = new Handler();

    private String lastNav = "";
    private int navRepeat = 0;
    private boolean loopFixTried = false;

    private boolean restoring = false;
    private String pageKey = null;

    /* Backstop for the case the expected page never fires onPageFinished. */
    private final Runnable restoreTimeout = new Runnable() {
        @Override
        public void run() {
            if (restoring) {
                Log.w(TAG, "restore timeout; reverting cache mode");
                applyNormalCacheMode();
                restoring = false;
                pageKey = null;
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout root = new FrameLayout(this);
        rootView = root;
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.setBackgroundColor(Color.rgb(19, 23, 34));

        /* If the overlay is handing the same WebView back after this Activity was
           recreated, adopt it instead of constructing a second one. */
        boolean liveHandoff = OverlayState.returningWebView
                && OverlayState.liveWebView != null;
        web = liveHandoff ? OverlayState.liveWebView : new WebView(getApplicationContext());
        web.setId(1001);
        web.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        web.setBackgroundColor(Color.rgb(19, 23, 34));
        root.addView(web);

        splash = new FrameLayout(this);
        splash.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        splash.setBackgroundColor(Color.rgb(19, 23, 34));
        /* Neutral Web2Native mark, shown instantly until the page reports back. */
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.web2native_logo);
        logo.setAdjustViewBounds(true);
        logo.setMaxWidth(dp(220));
        logo.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        splash.addView(logo);
        root.addView(splash);

        /* Additive overlay trigger: a small draggable circle above the WebView.
           It has no fixed anchor, so the chat tap under the old button is free. */
        addFloatingTrigger(root);
        /* Explicit retry control: the site can time out from this network, so the
           user needs a visible way to reload the page without restarting the app. */
        addRefreshButton(root);

        setContentView(root);
        if (!liveHandoff) {
            configureWebView();

            String incoming = getIntent() == null
                    ? null : getIntent().getStringExtra(UrlEntryActivity.EXTRA_URL);
            String normalizedIncoming = incoming == null
                    ? null : UrlEntryActivity.normalizeUrl(incoming);
            String lastUrl = loadLastUrl();
            Bundle webState = savedInstanceState == null
                    ? null : savedInstanceState.getBundle(STATE_KEY);

            if (normalizedIncoming != null) {
                launchUrl(normalizedIncoming);
            } else if (webState != null) {
                restoring = true;
                pageKey = lastUrl;
                applyRestoreCacheMode();
                try {
                    web.restoreState(webState);
                    Log.d(TAG, "restored webview state");
                } catch (Exception error) {
                    /* Keep the restore load intact: cache-first stays on and restoring
                       stays true so onPageFinished injects the saved snapshot. */
                    Log.w(TAG, "WebView state restore failed; using saved URL", error);
                    web.loadUrl(lastUrl != null ? lastUrl : "about:blank");
                }
            } else if (lastUrl != null) {
                restoring = true;
                pageKey = lastUrl;
                applyRestoreCacheMode();
                web.loadUrl(lastUrl);
            } else {
                startActivity(new Intent(this, UrlEntryActivity.class));
                finish();
                return;
            }

            if (restoring) {
                restoreHandler.postDelayed(restoreTimeout, 6000);
            }
        } else {
            Log.d(TAG, "DIAG adopted live WebView from overlay; no page load");
        }
        startKeepAlive();

        /* Never leave the user staring at the splash if the network stalls. */
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                hideSplash();
            }
        }, SPLASH_FALLBACK_MS);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String incoming = intent == null
                ? null : intent.getStringExtra(UrlEntryActivity.EXTRA_URL);
        if (incoming != null) {
            launchUrl(incoming);
        }
    }

    /** Open a freshly pasted URL without inheriting the previous page's restore state. */
    private void launchUrl(String url) {
        String normalized = UrlEntryActivity.normalizeUrl(url);
        if (normalized == null) {
            startActivity(new Intent(this, UrlEntryActivity.class));
            finish();
            return;
        }
        saveLastUrl(normalized);
        restoring = false;
        pageKey = null;
        restoreHandler.removeCallbacks(restoreTimeout);
        applyNormalCacheMode();
        hideSplash();
        web.loadUrl(normalized);
    }

    private void configureWebView() {
        /* Auth relies on cookies; WebView keeps its own jar, so enable it
           explicitly and let the server decide caching on normal loads. */
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(web, true);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setMinimumFontSize(8);
        s.setTextZoom(100);

        /* Web2Native's attach/upload button needs a WebChromeClient file chooser.
           Without this the input never opens and nothing happens on tap. */
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view,
                                             ValueCallback<Uri[]> filePathCallback,
                                             FileChooserParams params) {
                Log.d(TAG, "DIAG file chooser requested");
                FilePickerActivity.pick(filePathCallback);
                Intent intent = new Intent(MainActivity.this, FilePickerActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
                return true;
            }
        });

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String host = request.getUrl().getHost();
                if (host != null) {
                    host = host.toLowerCase();
                    for (String blocked : BLOCKED_HOSTS) {
                        if (host.equals(blocked) || host.endsWith("." + blocked)) {
                            return new WebResourceResponse(
                                    "text/plain", "UTF-8",
                                    new ByteArrayInputStream(new byte[0]));
                        }
                    }
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String url = uri.toString();
                Log.d(TAG, "nav " + url);

                if (url.equals(lastNav)) {
                    navRepeat++;
                } else {
                    lastNav = url;
                    navRepeat = 1;
                }

                /* Self-heal: a stale cached redirect can bounce / -> sign-in forever. */
                if (navRepeat >= 6 && !loopFixTried) {
                    loopFixTried = true;
                    Log.w(TAG, "redirect loop detected, clearing WebView cache");
                    view.clearCache(true);
                    view.stopLoading();
                    String retryUrl = loadLastUrl();
                    if (retryUrl != null) {
                        view.loadUrl(retryUrl);
                    }
                    return true;
                }

                /* Keep auth and every other navigation inside the WebView. */
                return false;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                Log.d(TAG, "finished " + url);
                /* The overlay adds its responsive styling through this hook; the
                   page/client/persistence logic below stays exactly as it was. */
                if (OverlayState.active && OverlayState.pageFinishedListener != null) {
                    OverlayState.pageFinishedListener.onPageFinished(url);
                }
                CookieManager.getInstance().flush();
                if (url != null) {
                    loopFixTried = false;
                    navRepeat = 0;
                    lastNav = "";
                }
                if (restoring) {
                    if (!OverlayState.active) {
                        /* WebView can report intermediate finishes after restoreState or
                           for frames. Only the expected page may consume the snapshot;
                           everything else keeps cache-first and the restore flag intact. */
                        if (pageKey == null || samePage(pageKey, url)) {
                            applyNormalCacheMode();
                            injectSnapshot(url);
                            restoring = false;
                            restoreHandler.removeCallbacks(restoreTimeout);
                            Log.d(TAG, "snapshot applied for " + url);
                        } else {
                            Log.d(TAG, "restore waiting for " + pageKey + " (got " + url + ")");
                        }
                    }
                }
                saveLastUrl(url);
                hideSplash();
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                Log.d(TAG, "DIAG visitedHistory url=" + url + " reload=" + isReload);
                super.doUpdateVisitedHistory(view, url, isReload);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                hideSplash();
            }
        });
    }

    private void startKeepAlive() {
        Intent intent = new Intent(this, KeepAliveService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
    }

    private void addFloatingTrigger(final FrameLayout root) {
        floatingTrigger = new TextView(this);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(BRAND_COLOR);
        circle.setStroke(dp(BORDER_WIDTH_DP), BORDER_COLOR);
        ((TextView) floatingTrigger).setBackground(circle);
        ((TextView) floatingTrigger).setText("\u2197");
        ((TextView) floatingTrigger).setTextColor(Color.WHITE);
        ((TextView) floatingTrigger).setTextSize(18f);
        ((TextView) floatingTrigger).setGravity(Gravity.CENTER);
        floatingTrigger.setContentDescription("Open floating chat");
        floatingTrigger.setLayoutParams(new FrameLayout.LayoutParams(dp(48), dp(48)));
        floatingTrigger.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View view, MotionEvent event) {
                int action = event.getAction();
                if (action == MotionEvent.ACTION_DOWN) {
                    triggerDownX = event.getRawX();
                    triggerDownY = event.getRawY();
                    FrameLayout.LayoutParams lp =
                            (FrameLayout.LayoutParams) floatingTrigger.getLayoutParams();
                    triggerStartX = lp.leftMargin;
                    triggerStartY = lp.topMargin;
                    triggerMoved = false;
                    return true;
                }
                if (action == MotionEvent.ACTION_MOVE) {
                    int dx = (int) (event.getRawX() - triggerDownX);
                    int dy = (int) (event.getRawY() - triggerDownY);
                    if (Math.abs(dx) > dp(5) || Math.abs(dy) > dp(5)) {
                        triggerMoved = true;
                    }
                    if (triggerMoved) {
                        int maxX = Math.max(0, root.getWidth() - dp(48));
                        int maxY = Math.max(0, root.getHeight() - dp(48));
                        FrameLayout.LayoutParams lp =
                                (FrameLayout.LayoutParams) floatingTrigger.getLayoutParams();
                        lp.leftMargin = Math.max(0, Math.min(maxX, triggerStartX + dx));
                        lp.topMargin = Math.max(0, Math.min(maxY, triggerStartY + dy));
                        floatingTrigger.setLayoutParams(lp);
                    }
                    return true;
                }
                if (action == MotionEvent.ACTION_UP && !triggerMoved) {
                    openOverlay();
                }
                return false;
            }
        });
        root.addView(floatingTrigger);
        root.post(new Runnable() {
            @Override
            public void run() {
                if (root.getHeight() == 0) {
                    root.post(this);
                    return;
                }
                FrameLayout.LayoutParams lp =
                        (FrameLayout.LayoutParams) floatingTrigger.getLayoutParams();
                lp.leftMargin = dp(12);
                lp.topMargin = Math.max(0, root.getHeight() - dp(150));
                floatingTrigger.setLayoutParams(lp);
            }
        });
    }

    private void addRefreshButton(final FrameLayout root) {
        refreshButton = new ImageButton(this);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(BRAND_COLOR);
        circle.setStroke(dp(BORDER_WIDTH_DP), BORDER_COLOR);
        refreshButton.setBackground(circle);
        refreshButton.setImageResource(R.drawable.ic_refresh);
        refreshButton.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        refreshButton.setPadding(dp(12), dp(12), dp(12), dp(12));
        refreshButton.setContentDescription("Refresh page");
        refreshButton.setLayoutParams(new FrameLayout.LayoutParams(dp(48), dp(48)));
        refreshButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                refreshPage();
            }
        });
        root.addView(refreshButton);
        root.post(new Runnable() {
            @Override
            public void run() {
                if (root.getHeight() == 0 || root.getWidth() == 0) {
                    root.post(this);
                    return;
                }
                FrameLayout.LayoutParams lp =
                        (FrameLayout.LayoutParams) refreshButton.getLayoutParams();
                lp.leftMargin = Math.max(0, root.getWidth() - dp(60));
                lp.topMargin = Math.max(0, root.getHeight() - dp(150));
                refreshButton.setLayoutParams(lp);
            }
        });
    }

    private void refreshPage() {
        if (web == null) {
            return;
        }
        Log.d(TAG, "DIAG manual refresh url=" + web.getUrl());
        hideSplash();
        web.reload();
    }

    private void openOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            Intent settings = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(settings);
            Toast.makeText(this, "Turn on Display over other apps, then tap Overlay again",
                    Toast.LENGTH_LONG).show();
            return;
        }
        /* Hand the current, live WebView to the overlay. Detach it from this
           window first; the service will attach the same instance to its own
           window without creating a WebView or loading any URL. */
        OverlayState.liveWebView = web;
        ViewParent parent = web == null ? null : web.getParent();
        if (parent instanceof ViewGroup) {
            ((ViewGroup) parent).removeView(web);
        }
        Intent intent = new Intent(this, OverlayService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
        /* The service now owns the WebView. Mark the overlay active before
           moving the task back so onPause() does not pause that WebView. */
        OverlayState.active = true;
        moveTaskToBack(true);
        overridePendingTransition(0, 0);
    }

    /* Ignore a trailing fragment or slash: onPageFinished and getUrl() can differ
       by those alone for the same page after a restore. */
    private static String normalizeUrl(String url) {
        if (url == null) {
            return "";
        }
        String value = url.trim();
        int hash = value.indexOf('#');
        if (hash >= 0) {
            value = value.substring(0, hash);
        }
        while (value.length() > 1 && value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    private static boolean samePage(String a, String b) {
        return normalizeUrl(a).equals(normalizeUrl(b));
    }

    private String loadLastUrl() {
        String value = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_LAST_URL, null);
        Log.d(TAG, "DIAG loadLastUrl=" + value);
        return value;
    }

    private void saveLastUrl(String url) {
        if (OverlayState.active) {
            return;
        }
        /* Until the overlay handoff is consumed, the older full-screen chat must
           not overwrite the URL the user last saw in the floating window. */
        if (OverlayState.handoffUrl != null
                && !samePage(OverlayState.handoffUrl, url)) {
            return;
        }
        if (url == null || url.isEmpty()) {
            Log.d(TAG, "DIAG saveLastUrl SKIP url=" + url);
            return;
        }
        Log.d(TAG, "DIAG saveLastUrl WRITE url=" + url);
        /* commit() is deliberate: a process kill right after onPause must not lose this. */
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_LAST_URL, url).commit();
    }

    private void applyRestoreCacheMode() {
        if (web != null) {
            web.getSettings().setCacheMode(WebSettings.LOAD_CACHE_ELSE_NETWORK);
        }
    }

    private void applyNormalCacheMode() {
        if (web != null) {
            web.getSettings().setCacheMode(WebSettings.LOAD_DEFAULT);
        }
    }

    private static String jsQuote(String value) {
        return "'" + value.replace("\\", "\\\\")
                .replace("'", "\\'")
                .replace("\n", "\\n")
                .replace("\r", "\\r") + "'";
    }

    private void capturePageState() {
        if (web == null) {
            return;
        }
        String url = web.getUrl();
        if (url == null || url.isEmpty()) {
            return;
        }
        pageKey = url;
        saveLastUrl(url);
        String key = JS_SNAPSHOT_KEY + url;
        String js = "(function(){"
                + "var k=" + jsQuote(key) + ";"
                + "var v={scroll:(window.scrollY||document.documentElement.scrollTop||0),fields:[]};"
                + "var els=document.querySelectorAll('input,textarea,select');"
                + "for(var i=0;i<els.length;i++){var e=els[i];var val='';"
                + "if(e.type!=='password'&&e.value!=null){val=String(e.value);}"
                + "v.fields.push([i,val]);}"
                + "try{localStorage.setItem(k,JSON.stringify(v));}catch(err){}"
                + "})();";
        web.evaluateJavascript(js, null);
    }

    private void injectSnapshot(String url) {
        if (web == null || url == null) {
            return;
        }
        String key = JS_SNAPSHOT_KEY + url;
        String js = "(function(){"
                + "var k=" + jsQuote(key) + ";"
                + "var raw=null;try{raw=localStorage.getItem(k);}catch(err){return;}"
                + "if(!raw){return;}"
                + "var v;try{v=JSON.parse(raw);}catch(err){return;}"
                + "try{localStorage.removeItem(k);}catch(err){}"
                + "if(v.fields){var els=document.querySelectorAll('input,textarea,select');"
                + "for(var j=0;j<v.fields.length;j++){var f=v.fields[j];var e=els[f[0]];"
                + "if(e&&e.value!==f[1]){try{e.value=f[1];"
                + "e.dispatchEvent(new Event('input',{bubbles:true}));}catch(err){}}}}"
                + "if(typeof v.scroll==='number'){try{window.scrollTo(0,v.scroll);}catch(err){}}"
                + "})();";
        web.evaluateJavascript(js, null);
    }

    private void hideSplash() {
        if (splashHidden || splash == null) {
            return;
        }
        splashHidden = true;
        Log.d(TAG, "DIAG hideSplash");
        handler.removeCallbacksAndMessages(null);
        splash.animate()
                .alpha(0f)
                .setDuration(0)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (splash != null) {
                            splash.setVisibility(View.GONE);
                            splash = null;
                        }
                    }
                });
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) {
            web.goBack();
        } else {
            finish();
        }
    }

    @Override
    protected void onPause() {
        Log.d(TAG, "DIAG onPause");
        super.onPause();
        /* While the live WebView is in the overlay, the service owns it. */
        if (web != null && !OverlayState.active) {
            capturePageState();
            web.onPause();
        }
    }

    @Override
    protected void onStop() {
        Log.d(TAG, "DIAG onStop");
        super.onStop();
    }

    @Override
    protected void onResume() {
        Log.d(TAG, "DIAG onResume");
        super.onResume();
        if (OverlayState.returningWebView) {
            OverlayState.returningWebView = false;
            if (OverlayState.liveWebView != null && web != OverlayState.liveWebView) {
                web = OverlayState.liveWebView;
            }
            if (web != null) {
                if (web.getParent() == null && rootView != null) {
                    /* Keep the chat below the splash and the floating trigger;
                       appending would cover the trigger after the first overlay. */
                    rootView.addView(web, 0);
                }
                OverlayService.restoreFullScreenStyling(web);
                Log.d(TAG, "DIAG reattached live WebView from overlay; no reload");
            }
            OverlayState.liveWebView = null;
        }
        if (web != null) {
            web.onResume();
        }
        String pending = OverlayState.pendingUrl;
        if (pending != null) {
            OverlayState.pendingUrl = null;
            launchUrl(pending);
            return;
        }
        String handoff = OverlayState.handoffUrl;
        if (handoff != null) {
            OverlayState.handoffUrl = null;
            if (web != null && !samePage(web.getUrl(), handoff)) {
                restoring = true;
                pageKey = handoff;
                applyRestoreCacheMode();
                web.loadUrl(handoff);
                restoreHandler.postDelayed(restoreTimeout, 6000);
                Log.d(TAG, "synced full screen to overlay page " + handoff);
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        Log.d(TAG, "DIAG onSaveInstanceState");
        super.onSaveInstanceState(outState);
        if (web != null) {
            Bundle webState = new Bundle();
            try {
                web.saveState(webState);
                outState.putBundle(STATE_KEY, webState);
            } catch (Exception error) {
                Log.w(TAG, "WebView state save failed", error);
            }
            saveLastUrl(web.getUrl());
        }
    }

    @Override
    protected void onDestroy() {
        Log.d(TAG, "DIAG onDestroy");
        handler.removeCallbacksAndMessages(null);
        restoreHandler.removeCallbacksAndMessages(null);
        /* The overlay may own this WebView; never destroy the live view. */
        if (web != null && OverlayState.liveWebView != web && !OverlayState.active) {
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
