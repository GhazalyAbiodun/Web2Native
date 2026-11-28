package com.web2native.fast;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Foreground service that owns the floating overlay window. */
public class OverlayService extends Service {

    private static final String TAG = "Web2Native";
    private static final String PREFS = "web2native_state";
    private static final String KEY_LAST_URL = "last_url";
    private static final String JS_SNAPSHOT_KEY = "web2native_page_snapshot:";
    private static final String CHANNEL_ID = "web2native_overlay";
    private static final int NOTIFICATION_ID = 1003;
    private static final String ACTION_CLOSE = "com.web2native.fast.CLOSE_OVERLAY";
    private static final String ACTION_EXPAND = "com.web2native.fast.EXPAND_OVERLAY";
    /* Compact, icon-sized collapsed state. */
    private static final int BUBBLE_DP = 28;
    private static final int MIN_SIZE_DP = 48;
    /* Web fit modes: full chrome, compact controls, and minimal page chrome. */
    private static final int FIT_FULL_DP = 240;
    private static final int FIT_COMPACT_DP = 120;
    /* Mid-tone outline: darker than light wallpapers, lighter than dark ones. */
    private static final int BORDER_COLOR = Color.rgb(160, 174, 192);
    private static final int BRAND_COLOR = Color.rgb(19, 23, 34);
    private static final int BORDER_WIDTH_DP = 2;
    private static final int WINDOW_RADIUS_DP = 12;
    private static final int CONTROL_RADIUS_DP = 9;
    private static final int TITLE_H_DP = 52;
    private static final int GRIP_W_DP = 56;
    private static final int DRAG_SLOP_DP = 4;
    private static final int HANDLE_EDGE_DP = 12;
    private static final int HANDLE_CORNER_DP = 20;
    private static final int RESIZE_LEFT = 1;
    private static final int RESIZE_TOP = 2;
    private static final int RESIZE_RIGHT = 4;
    private static final int RESIZE_BOTTOM = 8;

    /* Site-agnostic fit rule. Web2Native supplies its own responsive layout; we only
       provide a hook for elements explicitly marked as overlay-secondary. */
    private static final String WEB2NATIVE_FIT_CSS =
            "html[data-web2native-fit=\"compact\"] [data-overlay-hide=\"secondary\"],"
            + "html[data-web2native-fit=\"minimal\"] [data-overlay-hide=\"secondary\"]"
            + "{display:none!important;}";

    private static final List<String> BLOCKED_HOSTS = Arrays.asList(
            "r.wdfl.co", "google-analytics.com",
            "doubleclick.net", "hotjar.com", "segment.io",
            "mixpanel.com", "amplitude.com");

    private WindowManager windowManager;
    private FrameLayout overlayRoot;
    private LinearLayout chrome;
    private View titleBar;
    private FrameLayout contentView;
    private ImageView chatBubble;
    private View windowBorder;
    private View moveGrip;
    private View dragZone;
    private View expandButton;
    private View minimizeButton;
    private View closeButton;
    private final List<View> resizeHandles = new ArrayList<View>();
    private WindowManager.LayoutParams params;
    private int savedWidth;
    private int savedHeight;
    private boolean minimized;
    private boolean bubbleMoved;
    private boolean closing;
    private int fitMode = -1;
    private int lastFitWidth = -1;

    private float dragStartX;
    private float dragStartY;
    private boolean dragMoved;
    private int dragStartParamX;
    private int dragStartParamY;
    private float resizeStartX;
    private float resizeStartY;
    private int resizeStartWidth;
    private int resizeStartHeight;
    private int resizeStartParamX;
    private int resizeStartParamY;

    private WebView web;
    private final Handler handler = new Handler();
    private final Handler restoreHandler = new Handler();
    private final Handler pollHandler = new Handler();
    private boolean restoring;
    private String expectedUrl;

    private final Runnable restoreTimeout = new Runnable() {
        @Override
        public void run() {
            if (restoring) {
                Log.w(TAG, "overlay restore timeout; reverting cache mode");
                applyNormalCacheMode();
                restoring = false;
            }
        }
    };

    private final Runnable pollUrl = new Runnable() {
        @Override
        public void run() {
            syncPageUrl();
            pollHandler.postDelayed(this, 2000);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        OverlayState.active = true;
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        startForegroundNotification();
        buildWindow();
        attachLiveWebView();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_CLOSE.equals(intent.getAction())) {
            String newUrl = intent.getStringExtra(UrlEntryActivity.EXTRA_URL);
            if (newUrl != null) {
                OverlayState.pendingUrl = newUrl;
            }
            closeOverlay();
        } else if (intent != null && ACTION_EXPAND.equals(intent.getAction())) {
            expandToFullScreen();
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /** Rounded, outlined window shell: the outline stays visible on any wallpaper. */
    private GradientDrawable roundedWindowBackground() {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(WINDOW_RADIUS_DP));
        d.setColor(Color.rgb(19, 23, 34));
        return d;
    }

    /** The single outline of the window cutout, drawn above all content. */
    private GradientDrawable windowOutline() {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(WINDOW_RADIUS_DP));
        d.setStroke(dp(BORDER_WIDTH_DP), BORDER_COLOR);
        return d;
    }

    /** Only the top corners are curved where the title bar meets the window edge. */
    private GradientDrawable roundedTitleBackground() {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        float r = dp(WINDOW_RADIUS_DP);
        d.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        d.setColor(Color.rgb(35, 41, 56));
        return d;
    }

    /** Only the bottom corners are curved where the page meets the window edge. */
    private GradientDrawable roundedContentBackground() {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        float r = dp(WINDOW_RADIUS_DP);
        d.setCornerRadii(new float[]{0, 0, 0, 0, r, r, r, r});
        d.setColor(Color.rgb(19, 23, 34));
        return d;
    }

    /** Rounded, outlined control so no overlay button has sharp edges. */
    private GradientDrawable roundedButton() {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(CONTROL_RADIUS_DP));
        d.setColor(Color.rgb(52, 60, 78));
        return d;
    }

    /** Reflow the title controls so they fit the current window width. */
    private void applyResponsiveChrome(int width) {
        if (minimized || titleBar == null) {
            return;
        }
        /* Only the very smallest floor hides the bar; keep controls reachable
           at every practical size so minimize and Expand never disappear. */
        if (width < dp(90)) {
            titleBar.setVisibility(View.GONE);
            return;
        }
        titleBar.setVisibility(View.VISIBLE);
        boolean tiny = width < dp(120);
        boolean compact = width < dp(170);
        int buttonWidth = tiny ? dp(18) : (compact ? dp(26) : dp(40));
        int expandWidth = tiny ? dp(20) : (compact ? dp(28) : dp(44));
        int gripWidth = tiny ? dp(26) : (compact ? dp(38) : dp(GRIP_W_DP));
        if (expandButton != null) {
            expandButton.setLayoutParams(new LinearLayout.LayoutParams(
                    expandWidth, dp(TITLE_H_DP)));
        }
        if (minimizeButton != null) {
            minimizeButton.setLayoutParams(new LinearLayout.LayoutParams(
                    buttonWidth, dp(TITLE_H_DP)));
        }
        if (closeButton != null) {
            closeButton.setLayoutParams(new LinearLayout.LayoutParams(
                    buttonWidth, dp(TITLE_H_DP)));
        }
        if (moveGrip != null) {
            moveGrip.setLayoutParams(new LinearLayout.LayoutParams(
                    gripWidth, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        if (minimizeButton instanceof TextView) {
            ((TextView) minimizeButton).setTextSize(tiny ? 12f : 16f);
        }
        if (closeButton instanceof TextView) {
            ((TextView) closeButton).setTextSize(tiny ? 11f : 14f);
        }
    }

    /** Apply device-width viewport and our fit stylesheet without reloading. */
    private void applyViewport() {
        if (web == null) {
            return;
        }
        String js = "(function(){var m=document.querySelector('meta[name=viewport]');"
                + "var prev=m?m.getAttribute('content'):null;"
                + "if(!m){m=document.createElement('meta');m.name='viewport';"
                + "document.head.appendChild(m);}"
                + "m.setAttribute('content',"
                + "'width=device-width,initial-scale=1,minimum-scale=1,"
                + "maximum-scale=1,user-scalable=no');"
                + "return prev||'';})()";
        web.evaluateJavascript(js, new ValueCallback<String>() {
            @Override
            public void onReceiveValue(String value) {
                if (OverlayState.fullViewport == null && value != null) {
                    String original = value.replace("\"", "").trim();
                    if (!original.isEmpty() && original.length() < 500) {
                        OverlayState.fullViewport = original;
                    }
                }
            }
        });
    }

    /** Switch the page between full, compact and minimal layouts in place. */
    private void applyFitCss(int width) {
        if (web == null || params == null) {
            return;
        }
        String mode = width >= dp(FIT_FULL_DP) ? "full"
                : (width >= dp(FIT_COMPACT_DP) ? "compact" : "minimal");
        /* Continuous scale: text and chrome shrink with the window,
           so the overlay mirrors full screen instead of showing rigid pixels. */
        float scale = Math.max(0.55f,
                Math.min(1f, (float) width / (float) dp(FIT_FULL_DP)));
        lastFitWidth = width;
        String js = "(function(){var h=document.documentElement;"
                + "h.setAttribute('data-web2native-fit','" + mode + "');"
                + "if(document.body){document.body.style.zoom='" + scale + "';}"
                + "var s=document.getElementById('web2native-fit-style');"
                + "if(!s){s=document.createElement('style');s.id='web2native-fit-style';"
                + "document.head.appendChild(s);}"
                + "s.textContent=" + jsQuote(WEB2NATIVE_FIT_CSS) + ";"
                + "var b=document.body;"
                + "return h.getAttribute('data-web2native-fit')+':'"
                + "+(b?getComputedStyle(b).zoom:'none')+':'"
                + "+(b?'ready':'missing');})()";
        web.evaluateJavascript(js, new ValueCallback<String>() {
            @Override
            public void onReceiveValue(String value) {
                Log.d(TAG, "DIAG fit applied " + value);
            }
        });
        Log.d(TAG, "DIAG fit mode=" + mode + " width=" + width);
    }

    /* Diagnostic: confirm the page viewport tracks the overlay width. */
    private void logPageMetrics() {
        if (web == null) {
            return;
        }
        String js = "(function(){return window.innerWidth+'x'+window.innerHeight"
                + "+':'+(document.body?document.body.style.zoom:'none');})()";
        web.evaluateJavascript(js, new ValueCallback<String>() {
            @Override
            public void onReceiveValue(String value) {
                Log.d(TAG, "DIAG page viewport " + value);
            }
        });
    }

    private void maybeApplyFitCss(int width) {
        int next = width >= dp(FIT_FULL_DP) ? 0
                : (width >= dp(FIT_COMPACT_DP) ? 1 : 2);
        if (next != fitMode || Math.abs(width - lastFitWidth) >= dp(8)) {
            fitMode = next;
            applyFitCss(width);
        }
    }

    private void buildWindow() {
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int screenHeight = getResources().getDisplayMetrics().heightPixels;

        FrameLayout shell = new FrameLayout(this);
        LinearLayout root = new LinearLayout(this);
        chrome = root;
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(roundedWindowBackground());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            root.setClipToOutline(true);
        }

        titleBar = new LinearLayout(this);
        LinearLayout title = (LinearLayout) titleBar;
        title.setOrientation(LinearLayout.HORIZONTAL);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setBackground(roundedTitleBackground());
        title.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(TITLE_H_DP)));

        /* One large top-left zone whose only job is moving the window. No click,
           app action is attached to it or its children. */
        LinearLayout zone = new LinearLayout(this);
        zone.setOrientation(LinearLayout.HORIZONTAL);
        zone.setGravity(Gravity.CENTER_VERTICAL);
        zone.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        dragZone = zone;
        dragZone.setContentDescription("Move overlay");
        dragZone.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View view, MotionEvent event) {
                return dragWindow(event);
            }
        });

        TextView grip = new TextView(this);
        grip.setText("\u2630");
        grip.setTextColor(Color.WHITE);
        grip.setTextSize(18f);
        grip.setGravity(Gravity.CENTER);
        grip.setBackground(roundedButton());
        grip.setLayoutParams(new LinearLayout.LayoutParams(
                dp(GRIP_W_DP), ViewGroup.LayoutParams.MATCH_PARENT));
        moveGrip = grip;
        zone.addView(grip);

        title.addView(zone);

        /* Icon-only full-screen control: no text label. */
        ImageButton expand = new ImageButton(this);
        expand.setImageResource(R.drawable.ic_expand);
        expand.setBackground(roundedButton());
        expand.setContentDescription("Full screen");
        expand.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(TITLE_H_DP)));
        expand.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                expandToFullScreen();
            }
        });
        expandButton = expand;
        title.addView(expand);

        /* Icon-only manual reload of the same live WebView. It is the recovery path
           when Web2Native times out; nothing retries automatically. */
        ImageButton refreshButton = new ImageButton(this);
        refreshButton.setImageResource(R.drawable.ic_refresh);
        refreshButton.setBackground(roundedButton());
        refreshButton.setContentDescription("Refresh page");
        refreshButton.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(TITLE_H_DP)));
        refreshButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                Log.d(TAG, "DIAG overlay manual refresh url="
                        + (web == null ? null : web.getUrl()));
                if (web != null) {
                    web.reload();
                }
            }
        });
        title.addView(refreshButton);

        Button minimize = new Button(this);
        minimize.setText("-");
        minimize.setTextColor(Color.WHITE);
        minimize.setBackground(roundedButton());
        minimize.setTextSize(16f);
        minimize.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(TITLE_H_DP)));
        minimize.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                minimizeOverlay();
            }
        });
        minimizeButton = minimize;
        title.addView(minimize);

        Button close = new Button(this);
        close.setText("X");
        close.setTextColor(Color.WHITE);
        close.setBackground(roundedButton());
        close.setTextSize(14f);
        close.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(TITLE_H_DP)));
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                closeOverlay();
            }
        });
        closeButton = close;
        title.addView(close);
        root.addView(title);

        contentView = new FrameLayout(this);
        contentView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        contentView.setBackground(roundedContentBackground());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            contentView.setClipToOutline(true);
        }
        root.addView(contentView);

        /* Minimized state is the official Web2Native mark in a small round bubble, not a
           blank bar. It is the same window/view, so no reload happens on return. */
        chatBubble = new ImageView(this);
        GradientDrawable bubbleShape = new GradientDrawable();
        bubbleShape.setShape(GradientDrawable.OVAL);
        bubbleShape.setColor(BRAND_COLOR);
        bubbleShape.setStroke(dp(BORDER_WIDTH_DP), BORDER_COLOR);
        chatBubble.setBackground(bubbleShape);
        chatBubble.setImageResource(R.drawable.web2native_mark_white);
        chatBubble.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        chatBubble.setPadding(dp(6), dp(6), dp(6), dp(6));
        chatBubble.setContentDescription("Overlay bubble");
        chatBubble.setLayoutParams(new LinearLayout.LayoutParams(
                dp(BUBBLE_DP), dp(BUBBLE_DP)));
        chatBubble.setVisibility(View.GONE);
        chatBubble.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View view, MotionEvent event) {
                return dragBubble(event);
            }
        });
        root.addView(chatBubble);

        int width = Math.max(dp(240), Math.min(dp(460), (int) (screenWidth * 0.7f)));
        int height = Math.max(dp(320), Math.min(dp(720), (int) (screenHeight * 0.6f)));
        /* The window must be focusable so a page can use the input method in
           the overlay. FLAG_NOT_TOUCH_MODAL still passes outside taps through. */
        params = new WindowManager.LayoutParams(
                width, height,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        params.windowAnimations = 0;
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = Math.max(0, screenWidth - width - dp(8));
        params.y = dp(48);
        shell.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        /* One outline for the whole cutout, above the content and below the handles. */
        windowBorder = new View(this);
        windowBorder.setBackground(windowOutline());
        windowBorder.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        shell.addView(windowBorder);
        addResizeHandles(shell);
        overlayRoot = shell;
        windowManager.addView(overlayRoot, params);
    }

    /** Eight transparent handles: four edges and four corners. */
    private void addResizeHandles(FrameLayout shell) {
        int[] gravities = {
                Gravity.TOP, Gravity.BOTTOM, Gravity.START, Gravity.END,
                Gravity.TOP | Gravity.START, Gravity.TOP | Gravity.END,
                Gravity.BOTTOM | Gravity.START, Gravity.BOTTOM | Gravity.END
        };
        int[] modes = {
                RESIZE_TOP, RESIZE_BOTTOM, RESIZE_LEFT, RESIZE_RIGHT,
                RESIZE_TOP | RESIZE_LEFT, RESIZE_TOP | RESIZE_RIGHT,
                RESIZE_BOTTOM | RESIZE_LEFT, RESIZE_BOTTOM | RESIZE_RIGHT
        };
        for (int i = 0; i < gravities.length; i++) {
            View handle = new View(this);
            handle.setBackgroundColor(Color.TRANSPARENT);
            handle.setClickable(true);
            FrameLayout.LayoutParams lp;
            if (i == 0 || i == 1) {
                lp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(HANDLE_EDGE_DP), gravities[i]);
            } else if (i == 2 || i == 3) {
                lp = new FrameLayout.LayoutParams(
                        dp(HANDLE_EDGE_DP), ViewGroup.LayoutParams.MATCH_PARENT, gravities[i]);
            } else {
                lp = new FrameLayout.LayoutParams(
                        dp(HANDLE_CORNER_DP), dp(HANDLE_CORNER_DP), gravities[i]);
            }
            handle.setLayoutParams(lp);
            final int mode = modes[i];
            handle.setOnTouchListener(new View.OnTouchListener() {
                @Override
                public boolean onTouch(View view, MotionEvent event) {
                    return resizeWindow(event, mode);
                }
            });
            resizeHandles.add(handle);
            shell.addView(handle);
        }
    }

    private boolean dragWindow(MotionEvent event) {
        if (minimized || params == null) {
            return false;
        }
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            dragStartX = event.getRawX();
            dragStartY = event.getRawY();
            dragMoved = false;
            dragStartParamX = params.x;
            dragStartParamY = params.y;
            Log.d(TAG, "DIAG dragDown x=" + params.x + " y=" + params.y
                    + " raw=" + (int) dragStartX + "," + (int) dragStartY);
            return true;
        }
        if (event.getAction() == MotionEvent.ACTION_MOVE) {
            int dx = (int) (event.getRawX() - dragStartX);
            int dy = (int) (event.getRawY() - dragStartY);
            if (!dragMoved && Math.abs(dx) <= dp(DRAG_SLOP_DP)
                    && Math.abs(dy) <= dp(DRAG_SLOP_DP)) {
                return true;
            }
            dragMoved = true;
            params.x = dragStartParamX + dx;
            params.y = dragStartParamY + dy;
            clampPosition();
            windowManager.updateViewLayout(overlayRoot, params);
            Log.d(TAG, "DIAG dragMove dx=" + dx + " dy=" + dy
                    + " x=" + params.x + " y=" + params.y);
            return true;
        }
        if (event.getAction() == MotionEvent.ACTION_UP
                || event.getAction() == MotionEvent.ACTION_CANCEL) {
            Log.d(TAG, "DIAG dragUp x=" + params.x + " y=" + params.y);
            return true;
        }
        return true;
    }

    private boolean dragBubble(MotionEvent event) {
        if (params == null) {
            return false;
        }
        int action = event.getAction();
        if (action == MotionEvent.ACTION_DOWN) {
            dragStartX = event.getRawX();
            dragStartY = event.getRawY();
            dragStartParamX = params.x;
            dragStartParamY = params.y;
            bubbleMoved = false;
            return true;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            int dx = (int) (event.getRawX() - dragStartX);
            int dy = (int) (event.getRawY() - dragStartY);
            if (Math.abs(dx) > dp(4) || Math.abs(dy) > dp(4)) {
                if (!bubbleMoved) {
                    Log.d(TAG, "DIAG bubbleDragStart");
                }
                bubbleMoved = true;
            }
            if (bubbleMoved) {
                params.x = dragStartParamX + dx;
                params.y = dragStartParamY + dy;
                clampPosition();
                windowManager.updateViewLayout(overlayRoot, params);
            }
            return true;
        }
        if (action == MotionEvent.ACTION_CANCEL) {
            bubbleMoved = false;
            return false;
        }
        if (action == MotionEvent.ACTION_UP && minimized && !bubbleMoved) {
            Log.d(TAG, "bubble tap - restoring overlay");
            restoreOverlay();
        }
        if (action == MotionEvent.ACTION_UP && minimized && bubbleMoved) {
            Log.d(TAG, "DIAG bubbleDragEnd movedOnly");
        }
        return false;
    }

    private boolean resizeWindow(MotionEvent event, int mode) {
        if (minimized || params == null) {
            return false;
        }
        int action = event.getAction();
        if (action == MotionEvent.ACTION_DOWN) {
            resizeStartX = event.getRawX();
            resizeStartY = event.getRawY();
            resizeStartWidth = params.width;
            resizeStartHeight = params.height;
            resizeStartParamX = params.x;
            resizeStartParamY = params.y;
            Log.d(TAG, "DIAG resizeDown mode=" + mode
                    + " startW=" + resizeStartWidth + " startH=" + resizeStartHeight
                    + " startX=" + resizeStartParamX + " startY=" + resizeStartParamY);
            return true;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            int screenWidth = getResources().getDisplayMetrics().widthPixels;
            int screenHeight = getResources().getDisplayMetrics().heightPixels;
            int dx = (int) (event.getRawX() - resizeStartX);
            int dy = (int) (event.getRawY() - resizeStartY);
            int left = resizeStartParamX;
            int top = resizeStartParamY;
            int right = left + resizeStartWidth;
            int bottom = top + resizeStartHeight;
            if ((mode & RESIZE_LEFT) != 0) {
                left += dx;
            }
            if ((mode & RESIZE_RIGHT) != 0) {
                right += dx;
            }
            if ((mode & RESIZE_TOP) != 0) {
                top += dy;
            }
            if ((mode & RESIZE_BOTTOM) != 0) {
                bottom += dy;
            }
            int min = dp(MIN_SIZE_DP);
            int width = Math.max(min, Math.min(screenWidth, right - left));
            int height = Math.max(min, Math.min(screenHeight, bottom - top));
            params.width = width;
            params.height = height;
            applyResponsiveChrome(width);
            maybeApplyFitCss(width);
            if (web != null) {
                web.requestLayout();
            }
            params.x = ((mode & RESIZE_LEFT) != 0) ? right - width : left;
            params.y = ((mode & RESIZE_TOP) != 0) ? bottom - height : top;
            clampPosition();
            windowManager.updateViewLayout(overlayRoot, params);
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            Log.d(TAG, "DIAG resizeUp mode=" + mode
                    + " w=" + params.width + " h=" + params.height
                    + " x=" + params.x + " y=" + params.y);
            maybeApplyFitCss(params.width);
            logPageMetrics();
            return true;
        }
        return false;
    }

    private void clampPosition() {
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int screenHeight = getResources().getDisplayMetrics().heightPixels;
        params.x = Math.max(0, Math.min(screenWidth - params.width, params.x));
        params.y = Math.max(0, Math.min(screenHeight - params.height, params.y));
    }

    private void minimizeOverlay() {
        if (minimized || params == null) {
            return;
        }
        savedWidth = params.width;
        savedHeight = params.height;
        captureSnapshot();
        flushCookies();
        titleBar.setVisibility(View.GONE);
        contentView.setVisibility(View.GONE);
        chatBubble.setVisibility(View.VISIBLE);
        chrome.setBackground(null);
        if (windowBorder != null) {
            windowBorder.setVisibility(View.GONE);
        }
        /* The eight resize handles would otherwise cover the whole bubble
           and swallow its drag/tap events. */
        for (View handle : resizeHandles) {
            handle.setVisibility(View.GONE);
        }
        params.width = dp(BUBBLE_DP);
        params.height = dp(BUBBLE_DP);
        minimized = true;
        Log.d(TAG, "minimized overlay to bubble");
        clampPosition();
        windowManager.updateViewLayout(overlayRoot, params);
    }

    private void restoreOverlay() {
        if (!minimized || params == null) {
            return;
        }
        titleBar.setVisibility(View.VISIBLE);
        contentView.setVisibility(View.VISIBLE);
        chatBubble.setVisibility(View.GONE);
        chrome.setBackground(roundedWindowBackground());
        for (View handle : resizeHandles) {
            handle.setVisibility(View.VISIBLE);
        }
        params.width = savedWidth;
        params.height = savedHeight;
        minimized = false;
        if (windowBorder != null) {
            windowBorder.setVisibility(View.VISIBLE);
        }
        applyResponsiveChrome(params.width);
        applyFitCss(params.width);
        Log.d(TAG, "restored overlay window");
        clampPosition();
        windowManager.updateViewLayout(overlayRoot, params);
    }

    private void closeOverlay() {
        if (closing) {
            return;
        }
        closing = true;
        OverlayState.active = false;
        OverlayState.pageFinishedListener = null;
        if (web != null) {
            captureSnapshot();
            flushCookies();
            restoreFullScreenStyling(web);
            ViewParent parent = web.getParent();
            if (parent instanceof ViewGroup) {
                ((ViewGroup) parent).removeView(web);
            }
            OverlayState.liveWebView = web;
            OverlayState.returningWebView = true;
            web = null;
        }
        OverlayState.handoffUrl = null;
        if (overlayRoot != null && windowManager != null) {
            try {
                windowManager.removeView(overlayRoot);
            } catch (Exception error) {
                Log.w(TAG, "overlay view already removed", error);
            }
            overlayRoot = null;
        }
        stopSelf();
        /* The same WebView goes back to MainActivity; no handoff URL reload. */
        Intent full = new Intent(this, MainActivity.class);
        full.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        try {
            startActivity(full);
        } catch (Exception error) {
            Log.w(TAG, "could not return to full screen", error);
        }
    }

    private void expandToFullScreen() {
        Log.d(TAG, "expand to full screen");
        closeOverlay();
    }

    /** Adopt the WebView already showing the page; never create or reload one. */
    private void attachLiveWebView() {
        web = OverlayState.liveWebView;
        if (web == null) {
            Log.w(TAG, "overlay started without a live WebView; stopping");
            stopSelf();
            return;
        }
        ViewParent parent = web.getParent();
        if (parent instanceof ViewGroup) {
            ((ViewGroup) parent).removeView(web);
        }
        web.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        contentView.addView(web);
        OverlayState.pageFinishedListener = new OverlayState.PageFinishedListener() {
            @Override
            public void onPageFinished(String url) {
                applyViewport();
                fitMode = -1;
                applyFitCss(params == null ? dp(FIT_FULL_DP) : params.width);
            }
        };
        web.post(new Runnable() {
            @Override
            public void run() {
                if (web == null) {
                    return;
                }
                applyViewport();
                applyFitCss(params == null ? dp(FIT_FULL_DP) : params.width);
                logPageMetrics();
                pollHandler.postDelayed(pollUrl, 2000);
            }
        });
        Log.d(TAG, "DIAG overlay adopted live WebView url=" + web.getUrl());
    }

    /** Undo only the overlay-only page styling before the WebView returns full screen. */
    public static void restoreFullScreenStyling(WebView view) {
        if (view == null) {
            return;
        }
        String viewport = OverlayState.fullViewport;
        if (viewport == null || viewport.isEmpty()) {
            viewport = "width=device-width, initial-scale=1";
        }
        String js = "(function(){var h=document.documentElement;"
                + "h.removeAttribute('data-web2native-fit');"
                + "var s=document.getElementById('web2native-fit-style');"
                + "if(s&&s.parentNode){s.parentNode.removeChild(s);}"
                + "if(document.body){document.body.style.zoom='';}"
                + "var m=document.querySelector('meta[name=viewport]');"
                + "if(m){m.setAttribute('content'," + jsQuote(viewport) + ");}"
                + "})()";
        view.evaluateJavascript(js, null);
        OverlayState.fullViewport = null;
    }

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

    private static String jsQuote(String value) {
        return "'" + value.replace("\\", "\\\\")
                .replace("'", "\\'")
                .replace("\n", "\\n")
                .replace("\r", "\\r") + "'";
    }

    private void saveLastUrl(String url) {
        String valid = UrlEntryActivity.normalizeUrl(url);
        if (valid == null) {
            return;
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_LAST_URL, valid).commit();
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

    private void flushCookies() {
        CookieManager.getInstance().flush();
    }

    private void syncPageUrl() {
        if (web == null) {
            return;
        }
        String url = web.getUrl();
        if (url == null || url.isEmpty()) {
            return;
        }
        saveLastUrl(url);
        captureSnapshot();
    }

    private void captureSnapshot() {
        if (web == null) {
            return;
        }
        String url = web.getUrl();
        if (url == null || url.isEmpty()) {
            return;
        }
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

    private void startForegroundNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Web2Native overlay", NotificationManager.IMPORTANCE_LOW);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }

        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);

        int pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            pendingFlags |= PendingIntent.FLAG_IMMUTABLE;
        }

        Intent expandIntent = new Intent(this, OverlayService.class);
        expandIntent.setAction(ACTION_EXPAND);
        PendingIntent fullIntent = PendingIntent.getService(this, 1, expandIntent, pendingFlags);
        Intent closeIntent = new Intent(this, OverlayService.class);
        closeIntent.setAction(ACTION_CLOSE);
        PendingIntent closePending = PendingIntent.getService(this, 2, closeIntent, pendingFlags);

        Notification notification = builder
                .setSmallIcon(R.drawable.ic_stat_notify)
                .setContentTitle("Web2Native")
                .setContentText("Floating overlay is on")
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .addAction(R.drawable.ic_stat_notify, "Full screen", fullIntent)
                .addAction(R.drawable.ic_stat_notify, "Close overlay", closePending)
                .build();
        try {
            startForeground(NOTIFICATION_ID, notification);
        } catch (Exception error) {
            Log.w(TAG, "overlay foreground start failed", error);
        }
    }

    @Override
    public void onDestroy() {
        captureSnapshot();
        flushCookies();
        handler.removeCallbacksAndMessages(null);
        restoreHandler.removeCallbacksAndMessages(null);
        pollHandler.removeCallbacksAndMessages(null);
        if (web != null && OverlayState.liveWebView != web) {
            web.destroy();
            web = null;
        }
        closeOverlay();
        super.onDestroy();
    }
}
