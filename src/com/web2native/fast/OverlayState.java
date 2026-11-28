package com.web2native.fast;

import android.webkit.WebView;

/** Shared state for the one live WebView that moves between full screen and overlay. */
public final class OverlayState {
    public static volatile boolean active = false;

    /** URL the overlay was showing when it closed; used only if the live view was lost. */
    public static volatile String handoffUrl = null;

    /** New URL pasted while the overlay owns the live WebView. */
    public static volatile String pendingUrl = null;

    /** Non-null while the live WebView is handed to the overlay service. */
    public static volatile WebView liveWebView = null;

    /** Set when the overlay gives that same WebView back to MainActivity. */
    public static volatile boolean returningWebView = false;

    /** Original page viewport, restored when the WebView returns to full screen. */
    public static volatile String fullViewport = null;

    public interface PageFinishedListener {
        void onPageFinished(String url);
    }

    /** Hook used by MainActivity's existing WebViewClient; never replaces that client. */
    public static volatile PageFinishedListener pageFinishedListener = null;

    private OverlayState() {
    }
}
