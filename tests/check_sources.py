#!/usr/bin/env python3
"""Static guards for the Web2Native standalone WebView wrapper."""
import os
import re
import sys

from PIL import Image

WORK = "/data/data/com.termux/files/home/web2native-app"
MAIN = os.path.join(WORK, "src/com/web2native/fast/MainActivity.java")
ENTRY = os.path.join(WORK, "src/com/web2native/fast/UrlEntryActivity.java")
SERVICE = os.path.join(WORK, "src/com/web2native/fast/KeepAliveService.java")
OVERLAY_SERVICE = os.path.join(WORK, "src/com/web2native/fast/OverlayService.java")
OVERLAY_STATE = os.path.join(WORK, "src/com/web2native/fast/OverlayState.java")
FILE_PICKER = os.path.join(WORK, "src/com/web2native/fast/FilePickerActivity.java")
MANIFEST = os.path.join(WORK, "AndroidManifest.xml")
BUILD = os.path.join(WORK, "build.sh")
EXPAND_ICON = os.path.join(WORK, "res/drawable/ic_expand.xml")
REFRESH_ICON = os.path.join(WORK, "res/drawable/ic_refresh.xml")
LAUNCHER = os.path.join(WORK, "assets/ic_launcher.png")
NOTIFY_ICON = os.path.join(WORK, "assets/ic_stat_notify.png")
MARK_SVG = os.path.join(WORK, "assets/web2native-mark.svg")
MARK_PNG = os.path.join(WORK, "assets/web2native-mark.png")
VERIFY_DIR = os.path.join(WORK, "verification")
COLORS = os.path.join(WORK, "res/values/colors.xml")
STYLES = os.path.join(WORK, "res/values/styles.xml")
README = os.path.join(WORK, "README.md")


def read(path):
    try:
        with open(path, "r") as handle:
            return handle.read()
    except OSError:
        return ""


main = read(MAIN)
entry = read(ENTRY)
service = read(SERVICE)
overlay_service = read(OVERLAY_SERVICE)
overlay_state = read(OVERLAY_STATE)
picker = read(FILE_PICKER)
manifest = read(MANIFEST)
build = read(BUILD)
colors = read(COLORS)
styles = read(STYLES)
readme = read(README)
expand_icon = read(EXPAND_ICON)
refresh_icon = read(REFRESH_ICON)
verification_text = "\n".join(
    read(os.path.join(VERIFY_DIR, name))
    for name in sorted(os.listdir(VERIFY_DIR))
    if name.endswith(".py")) if os.path.isdir(VERIFY_DIR) else ""

checks = []


def add(name, ok):
    checks.append((name, bool(ok)))


def body(text, signature):
    i = text.find(signature)
    if i < 0:
        return ""
    j = text.find("\n    }", i)
    return text[i:j] if j > 0 else text[i:]


def image_properties(path):
    if not os.path.isfile(path):
        return {"aspect": 0.0, "white": False, "black": False, "colored": False}
    image = Image.open(path).convert("RGBA")
    box = image.getbbox() or (0, 0, 0, 1)
    pixels = list(image.get_flattened_data())
    return {
        "aspect": (box[2] - box[0]) / max(1, box[3] - box[1]),
        "white": any(r >= 245 and g >= 245 and b >= 245 and a > 128
                     for r, g, b, a in pixels),
        "black": any(r <= 10 and g <= 10 and b <= 10 and a > 128
                     for r, g, b, a in pixels),
        "colored": any(max(r, g, b) - min(r, g, b) > 30 and a > 128
                       for r, g, b, a in pixels),
    }


launcher_image = image_properties(LAUNCHER)
notify_image = image_properties(NOTIFY_ICON)
mark_image = image_properties(MARK_PNG)
wrapper_text = (main, entry, service, overlay_service, overlay_state,
                picker, manifest, build, colors, styles, readme, verification_text)
all_source = (main, entry, service, overlay_service, overlay_state, picker,
              manifest, build, colors, readme, verification_text)

# Identity and build ---------------------------------------------------------
add("manifest_package", 'package="com.web2native.fast"' in manifest)
add("manifest_label", 'android:label="Web2Native"' in manifest)
add("manifest_version_code", 'android:versionCode="2"' in manifest)
add("manifest_version_name", 'android:versionName="1.1"' in manifest)
add("build_version", "--version-code 2" in build and '--version-name "1.1"' in build)
add("manifest_internet", 'android.permission.INTERNET' in manifest)
add("manifest_network_state", 'android.permission.ACCESS_NETWORK_STATE' in manifest)
add("manifest_foreground_service", "android.permission.FOREGROUND_SERVICE" in manifest
    and 'android:name=".KeepAliveService"' in manifest)
add("manifest_overlay_permission", "android.permission.SYSTEM_ALERT_WINDOW" in manifest)
add("overlay_service_registered", 'android:name=".OverlayService"' in manifest)
add("file_picker_registered", 'android:name=".FilePickerActivity"' in manifest)
add("webview_hardware_acceleration", 'android:hardwareAccelerated="true"' in manifest)
add("cleartext_http_allowed", 'android:usesCleartextTraffic="true"' in manifest)
add("launcher_activity", 'android:name=".UrlEntryActivity"' in manifest
    and "android.intent.action.MAIN" in manifest
    and "android.intent.category.LAUNCHER" in manifest
    and "android:exported=\"true\"" in manifest)
add("main_not_exported",
    bool(re.search(r'<activity\s+android:name="\.MainActivity"[\s\S]*?android:exported="false"', manifest))
    or bool(re.search(r'<activity[\s\S]*?android:name="\.MainActivity"[\s\S]*?android:exported="false"', manifest)))
add("main_single_task", bool(re.search(
    r'android:name="\.MainActivity"[\s\S]*?android:launchMode="singleTask"', manifest)))
add("url_entry_activity", "class UrlEntryActivity extends Activity" in entry)
add("url_entry_validation",
    "normalizeUrl" in entry and '"https://"' in entry
    and "uri.getScheme() == null" in entry
    and '"http".equalsIgnoreCase(scheme)' in entry
    and '"https".equalsIgnoreCase(scheme)' in entry
    and "getHost()" in entry and "Toast.makeText" in entry)
add("no_scheme_prepend_for_non_http",
    "startsWith(\"http://\")" not in entry
    and "startsWith(\"https://\")" not in entry)
add("entry_prepends_https_only_without_scheme", '"https://" + value' in entry)
add("url_entry_prefill", "KEY_LAST_URL" in entry and "getString(" in entry
    and "setText(" in entry)
add("url_entry_clipboard", "ClipboardManager" in entry and "getPrimaryClip" in entry
    and "ClipData" in entry and "setOnClickListener" in entry)
add("url_entry_extra",
    'EXTRA_URL = "com.web2native.fast.EXTRA_URL"' in entry
    and "putExtra(EXTRA_URL" in entry
    and "getStringExtra(UrlEntryActivity.EXTRA_URL)" in main)
add("pending_url_handoff", "pendingUrl" in overlay_state
    and "OverlayState.pendingUrl" in overlay_service
    and "OverlayState.pendingUrl" in main)
add("no_home_constant", "private static final String HOME" not in main
    and "private static final String HOME" not in overlay_service
    and "loadUrl(HOME)" not in main and "loadUrl(HOME)" not in overlay_service)
add("log_tag", 'TAG = "Web2Native"' in main and 'TAG = "Web2Native"' in service
    and 'TAG = "Web2Native"' in overlay_service and 'TAG = "Web2Native"' in picker)
add("prefs_identity", 'PREFS = "web2native_state"' in main
    and 'KEY_LAST_URL = "last_url"' in main
    and 'STATE_KEY = "web2native_webview"' in main
    and 'JS_SNAPSHOT_KEY = "web2native_page_snapshot:"' in main)
add("service_identity", 'CHANNEL_ID = "web2native_keepalive"' in service
    and 'setContentTitle("Web2Native")' in service
    and "R.drawable.ic_stat_notify" in service)
add("service_file", os.path.isfile(SERVICE) and "startForeground(" in service
    and "START_STICKY" in service)
add("activity_starts_service", "startForegroundService" in main
    and "KeepAliveService" in main)
add("apk_name", 'OUT="$APP_DIR/Web2Native.apk"' in build)
add("keystore_dn", "CN=Ghazaly Abdulwaheed Abiodun" in build)
add("developer_author", "Ghazaly Abdulwaheed Abiodun" in readme
    and "CN=Ghazaly Abdulwaheed Abiodun" in build)
add("build_min_sdk", "--min-sdk-version 21" in build)
add("build_target_sdk", "--target-sdk-version 33" in build)
add("build_r_path", "com/web2native/fast/R.java" in build)
add("build_source_glob", '$(find "$APP_DIR/src" -name \'*.java\' -type f)' in build)
add("build_signing", "apksigner sign" in build and "apksigner verify" in build)
add("brand_assets_present", all(os.path.isfile(p) for p in (
    MARK_SVG, MARK_PNG, NOTIFY_ICON, LAUNCHER)))
add("no_site_brand_assets",
    not any(token in text for token in (
        "play-lh.googleusercontent.com", "openai.com", "twitter.com",
        "bybit.com", "chatgpt.com")
        for text in all_source))
add("launcher_uses_neutral_mark", launcher_image["aspect"] >= 0.98
    and launcher_image["aspect"] <= 1.02 and not launcher_image["colored"])
add("notification_uses_neutral_mark", notify_image["aspect"] >= 0.98
    and notify_image["aspect"] <= 1.02 and notify_image["white"])
add("splash_uses_neutral_mark", mark_image["aspect"] >= 0.98
    and mark_image["aspect"] <= 1.02 and not mark_image["colored"])
add("expand_icon_resource", os.path.isfile(EXPAND_ICON) and "<vector" in expand_icon)
add("refresh_icon_resource", os.path.isfile(REFRESH_ICON) and "<vector" in refresh_icon
    and "ic_refresh.xml" in build)
add("colors_neutral", 'name="brand">#131722' in colors
    and 'name="page">#131722' in colors and "10A37F" not in colors)
add("theme_uses_brand", "@color/brand" in styles and "@color/page" in styles)
add("readme_download_link",
    "https://github.com/GhazalyAbiodun/Web2Native/releases/latest/download/Web2Native.apk" in readme)
add("readme_hash_command", "sha256sum Web2Native.apk" in readme)
add("readme_no_false_wake_lock", "Keep the device awake" not in readme)
add("verification_no_hardcoded_serial", "127.0.0.1:42493" not in verification_text
    and 'os.environ.get("ADB_SERIAL"' in verification_text)
add("no_template_identity",
    not any(token in text.lower() for token in (
        "chatgpt", "bybit", "claude", "tradingview", "chart",
        "chatgpt.com", "bybit.com", "10a37f",
        "data-chatgptfast-fit", "chatgpt-fast-fit-style")
        for text in all_source))
add("verification_uses_real_package",
    "com.chatgpt.app" not in verification_text
    and "com\\.chatgpt\\.app" not in verification_text
    and verification_text.count("com.web2native.fast") >= 3)
add("verification_checks_real_snapshot_log",
    "snapshot applied for " in verification_text
    and "overlay snapshot applied" not in verification_text)
add("controls_visible_on_dark_background",
    "BRAND_COLOR = Color.rgb(19, 23, 34)" in main
    and "BRAND_COLOR = Color.rgb(19, 23, 34)" in overlay_service
    and "setTextColor(Color.WHITE)" in main
    and "#FFFFFFFF" in refresh_icon
    and "R.drawable.web2native_mark_white" in overlay_service)

# URL entry and handoff ------------------------------------------------------
entry_body = body(entry, "protected void onCreate(Bundle savedInstanceState)")
add("entry_field_created", "EditText" in entry and "setInputType" in entry_body)
add("entry_open_button", '"Open"' in entry and "openUrl()" in entry_body)
add("entry_paste_button", '"Paste"' in entry and "pasteUrl()" in entry_body)
add("entry_no_scheme_prepends_https", "uri.getScheme() == null" in entry
    and '"https://" + value' in entry)
add("entry_host_required", "getHost() == null" in entry
    and "getHost().isEmpty()" in entry)
add("entry_rejects_invalid_scheme", "Toast.LENGTH_LONG" in entry
    and "return null" in entry)
add("entry_saves_valid_url", "KEY_LAST_URL" in entry and ".commit()" in entry)
add("entry_clears_task", "FLAG_ACTIVITY_CLEAR_TOP" in entry
    and "FLAG_ACTIVITY_SINGLE_TOP" in entry)
add("main_reads_entry_extra", "getStringExtra(UrlEntryActivity.EXTRA_URL)" in main)
add("main_on_new_intent", "protected void onNewIntent(Intent intent)" in main)
add("main_launch_url_method", "private void launchUrl(String url)" in main)
add("main_launch_url_no_restore", body(main, "private void launchUrl(String url)")
    and "restoring = false" in body(main, "private void launchUrl(String url)")
    and "pageKey = null" in body(main, "private void launchUrl(String url)"))
add("main_no_url_shows_entry", "UrlEntryActivity.class" in main
    and "startActivity" in main)
add("overlay_close_carries_url",
    "getStringExtra(UrlEntryActivity.EXTRA_URL)" in overlay_service
    and "OverlayState.pendingUrl = newUrl" in overlay_service)
add("main_consumes_pending_url",
    "String pending = OverlayState.pendingUrl" in main
    and "OverlayState.pendingUrl = null" in main
    and "launchUrl(pending)" in main)

# Last-page restore and state ------------------------------------------------
add("state_saved", "protected void onSaveInstanceState" in main
    and "web.saveState(" in main)
add("state_restored", "savedInstanceState.getBundle(" in main
    and "web.restoreState(" in main and "STATE_KEY" in main)
state_branch = re.search(
    r'if \(webState != null\) \{([\s\S]*?)web\.restoreState\(webState\)', main)
state_pre = state_branch.group(1) if state_branch else ""
add("restore_path_sets_cache_first",
    "restoring = true" in state_pre and "applyRestoreCacheMode()" in state_pre)
catch_match = re.search(
    r'web\.restoreState\(webState\)[\s\S]*?\}\s*catch\s*\(Exception error\)\s*\{([\s\S]*?)\}',
    main)
catch_body = catch_match.group(1) if catch_match else ""
add("restore_fallback_preserves_restore", bool(catch_match)
    and "web.loadUrl(" in catch_body and "restoring = false" not in catch_body
    and "applyNormalCacheMode()" not in catch_body)
save_match = re.search(r'private void saveLastUrl\(String url\) \{([\s\S]*?)\n    \}', main)
save_body = save_match.group(1) if save_match else ""
add("last_url_persisted", "getSharedPreferences(PREFS" in main
    and "KEY_LAST_URL" in save_body and main.count("saveLastUrl(") >= 4)
overlay_save_match = re.search(
    r"private void saveLastUrl\(String url\) \{([\s\S]*?)\n    \}", overlay_service)
overlay_save_body = overlay_save_match.group(1) if overlay_save_match else ""
add("saved_urls_revalidated",
    "UrlEntryActivity.normalizeUrl(url)" in save_body
    and "UrlEntryActivity.normalizeUrl(url)" in overlay_save_body)
add("restore_state", "private final Runnable restoreTimeout" in main
    and "restoreHandler.postDelayed(restoreTimeout" in main
    and "restoreHandler.removeCallbacks(restoreTimeout)" in main)
add("save_any_http_url", "isAuthUrl" not in main and "isAuthUrl" not in overlay_service
    and "accounts.google.com" not in main and "accounts.google.com" not in overlay_service
    and "isAuthUrl" not in save_body)
url_branch = re.search(
    r'\} else if \(lastUrl != null\) \{([\s\S]*?)\n        \} else \{', main)
url_body = url_branch.group(1) if url_branch else ""
page_finished = re.search(
    r'public void onPageFinished\(WebView view, String url\) \{([\s\S]*?)\n            \}', main)
page_finished_body = page_finished.group(1) if page_finished else ""
add("cache_scoped", all(token in main for token in (
    "LOAD_CACHE_ELSE_NETWORK", "LOAD_DEFAULT", "applyRestoreCacheMode",
    "applyNormalCacheMode"))
    and "applyRestoreCacheMode()" in url_body
    and url_body.find("applyRestoreCacheMode()") < url_body.find("web.loadUrl(lastUrl)")
    and "applyNormalCacheMode()" in page_finished_body)
capture = re.search(r'private void capturePageState\(\) \{([\s\S]*?)\n    \}', main)
capture_body = capture.group(1) if capture else ""
inject = re.search(r'private void injectSnapshot\(String url\) \{([\s\S]*?)\n    \}', main)
inject_body = inject.group(1) if inject else ""
pause = re.search(r'protected void onPause\(\) \{([\s\S]*?)\n    \}', main)
pause_body = pause.group(1) if pause else ""
restore_block = re.search(
    r'onPageFinished\(WebView view, String url\) \{[\s\S]*?if \(restoring\) \{([\s\S]*?)\n                \}',
    main)
restore_block_body = restore_block.group(1) if restore_block else ""
add("snapshot_capture", all(token in main for token in (
    "evaluateJavascript", "JS_SNAPSHOT_KEY", "capturePageState", "injectSnapshot"))
    and "capturePageState()" in pause_body
    and "JS_SNAPSHOT_KEY +" in capture_body
    and "type!=='password'" in capture_body
    and "localStorage.setItem(k" in capture_body)
add("snapshot_inject", "injectSnapshot(url)" in restore_block_body
    and "JS_SNAPSHOT_KEY +" in inject_body
    and "localStorage.removeItem(k)" in inject_body
    and "window.scrollTo(0,v.scroll)" in inject_body)
add("restore_url_matched", "static boolean samePage" in main
    and "static String normalizeUrl" in main
    and "pageKey = lastUrl;" in main
    and "samePage(pageKey, url)" in restore_block_body
    and "snapshot applied for " in main)
add("restore_timeout_unchanged", "restoreHandler.postDelayed(restoreTimeout, 6000)" in main)
add("cookies_flushed", "CookieManager.getInstance().flush()" in main
    and "CookieManager.getInstance().flush()" in overlay_service)
add("webview_state_not_saved_while_overlay_active",
    "if (OverlayState.active)" in main and "saveLastUrl" in main)
add("webview_cookie_accept", "setAcceptCookie(true)" in main
    and "setAcceptThirdPartyCookies(web, true)" in main)

# WebView configuration ------------------------------------------------------
add("javascript_enabled", "s.setJavaScriptEnabled(true)" in main)
add("dom_storage_enabled", "s.setDomStorageEnabled(true)" in main)
add("database_enabled", "s.setDatabaseEnabled(true)" in main)
add("cache_default_on_normal_load", "s.setCacheMode(WebSettings.LOAD_DEFAULT)" in main)
add("wide_viewport", "s.setUseWideViewPort(true)" in main
    and "s.setLoadWithOverviewMode(false)" in main)
add("zoom_disabled", "s.setSupportZoom(false)" in main
    and "s.setBuiltInZoomControls(false)" in main
    and "s.setDisplayZoomControls(false)" in main)
add("media_gesture_required", "s.setMediaPlaybackRequiresUserGesture(true)" in main)
add("minimum_font_size", "s.setMinimumFontSize(8)" in main)
add("text_zoom_100", "s.setTextZoom(100)" in main)
add("webview_background_dark", 'web.setBackgroundColor(Color.rgb(19, 23, 34))' in main)
add("root_background_dark", 'root.setBackgroundColor(Color.rgb(19, 23, 34))' in main)
add("webview_id_set", "web.setId(1001)" in main)
add("webview_url_logged", 'Log.d(TAG, "nav " + url)' in main)
add("page_finish_logged", 'Log.d(TAG, "finished " + url)' in main)
add("no_spa_symbol_poll", not any(token in main or token in overlay_service for token in (
    "header-toolbar-symbol-search", "withSymbol(", '"/chart/"', '"?symbol="')))

# Blocking and navigation ----------------------------------------------------
add("tracker_block_list", all(token in main for token in (
    "google-analytics.com", "doubleclick.net", "hotjar.com", "segment.io",
    "mixpanel.com", "amplitude.com")))
add("should_intercept_request", "public WebResourceResponse shouldInterceptRequest" in main)
add("blocked_hosts_lowercase", "host.toLowerCase()" in main)
add("blocked_response_empty", "new ByteArrayInputStream(new byte[0])" in main)
add("navigations_stay_in_webview", "return false;" in body(
    main, "public boolean shouldOverrideUrlLoading"))
add("no_redirect_auto_retry",
    "navRepeat" not in main and "loopFixTried" not in main
    and "clearCache(" not in main and "stopLoading()" not in main)
add("should_override_never_loads",
    not re.search(r"loadUrl\(|reload\(", body(main, "public boolean shouldOverrideUrlLoading")))
error_match = re.search(r"public void onReceivedError\([\s\S]*?\n\s{12}\}", main)
error_body = error_match.group(0) if error_match else ""
add("error_handler_hides_splash", error_match is not None and "hideSplash()" in error_body)

# Floating trigger and overlay shell ----------------------------------------
add("main_floating_trigger", "floatingTrigger" in main
    and "MotionEvent.ACTION_MOVE" in main and "openOverlay()" in main
    and "Settings.ACTION_MANAGE_OVERLAY_PERMISSION" in main
    and "OverlayService.class" in main)
add("main_trigger_bottom_placement", "root.post(" in main and "root.getHeight()" in main)
add("overlay_main_guards", "if (OverlayState.active) {" in main
    and bool(re.search(r'if \(restoring\) \{\s*if \(!OverlayState\.active\) \{', main)))
add("overlay_window_type", "TYPE_APPLICATION_OVERLAY" in overlay_service
    and "TYPE_PHONE" in overlay_service and "Build.VERSION.SDK_INT" in overlay_service)
add("overlay_window_controls", "updateViewLayout" in overlay_service
    and "MotionEvent.ACTION_MOVE" in overlay_service
    and "minimizeOverlay()" in overlay_service
    and "restoreOverlay()" in overlay_service
    and "closeOverlay()" in overlay_service)
add("overlay_foreground_notification", "startForeground" in overlay_service
    and "web2native_overlay" in overlay_service and "PendingIntent" in overlay_service)
add("overlay_service_identity", 'CHANNEL_ID = "web2native_overlay"' in overlay_service
    and 'ACTION_CLOSE = "com.web2native.fast.CLOSE_OVERLAY"' in overlay_service
    and 'setContentTitle("Web2Native")' in overlay_service)
add("overlay_snapshot_triggers", "captureSnapshot()" in overlay_service
    and "CookieManager.getInstance().flush()" in overlay_service and "pollUrl" in overlay_service)
add("overlay_pip_flags", "FLAG_NOT_TOUCH_MODAL" in overlay_service
    and "FLAG_NOT_FOCUSABLE" not in overlay_service
    and "FLAG_LAYOUT_IN_SCREEN" in overlay_service)
add("overlay_accepts_text_input",
    "FLAG_NOT_FOCUSABLE" not in overlay_service
    and "input method" in overlay_service.lower())
add("overlay_expand_full_screen", "expandToFullScreen()" in overlay_service
    and "MainActivity.class" in overlay_service)
add("overlay_expand_icon_only", '"Expand"' not in overlay_service
    and "ic_expand" in overlay_service and "ImageButton" in overlay_service)
add("overlay_chat_bubble", "chatBubble" in overlay_service
    and "GradientDrawable.OVAL" in overlay_service
    and "restoreOverlay()" in overlay_service and "minimizeOverlay()" in overlay_service)
add("overlay_bubble_tap_vs_drag", "bubbleMoved" in overlay_service
    and "!bubbleMoved" in overlay_service and "ACTION_CANCEL" in overlay_service)
add("overlay_handles_clear_of_bubble", "resizeHandles" in overlay_service
    and bool(re.search(r'private void minimizeOverlay\(\) \{[\s\S]*?setVisibility\(View\.GONE\)',
                       overlay_service))
    and bool(re.search(r'private void restoreOverlay\(\) \{[\s\S]*?setVisibility\(View\.VISIBLE\)',
                       overlay_service)))
add("overlay_small_bubble", "BUBBLE_DP = 28" in overlay_service)
button_bg = re.search(r'private GradientDrawable roundedButton\(\) \{([\s\S]*?)\n    \}',
                      overlay_service)
button_bg_body = button_bg.group(1) if button_bg else ""
add("overlay_outline_on_window_only", "windowOutline()" in overlay_service
    and "windowBorder" in overlay_service
    and "setStroke(dp(BORDER_WIDTH_DP)" in overlay_service
    and "setStroke" not in button_bg_body)
add("overlay_controls_rounded", "roundedButton()" in overlay_service
    and overlay_service.count("setBackground(roundedButton())") >= 3)
add("overlay_drag_grip", 'setContentDescription("Move overlay")' in overlay_service
    and "return dragWindow(event);" in overlay_service)
add("overlay_large_drag_zone", "GRIP_W_DP = 56" in overlay_service
    and "TITLE_H_DP = 52" in overlay_service and "dragZone.setOnTouchListener" in overlay_service)
drag_match = re.search(r'private boolean dragWindow\([\s\S]*?\n    \}', overlay_service)
drag_body = drag_match.group(0) if drag_match else ""
add("overlay_drag_consumes_up", "MotionEvent.ACTION_UP" in drag_body
    and "MotionEvent.ACTION_CANCEL" in drag_body
    and drag_body.rstrip().endswith("return true;\n    }"))
add("overlay_drag_slop", "DRAG_SLOP_DP = 4" in overlay_service
    and "dragMoved" in drag_body and "Math.abs(dx)" in drag_body
    and "Math.abs(dy)" in drag_body)
resize_match = re.search(r'private boolean resizeWindow\([\s\S]*?\n    \}', overlay_service)
resize_body = resize_match.group(0) if resize_match else ""
add("overlay_resize_consumes_up", "MotionEvent.ACTION_CANCEL" in resize_body
    and "ACTION_UP" in resize_body and "return true;" in resize_body)
add("overlay_responsive_chrome", "applyResponsiveChrome(" in overlay_service
    and "web.requestLayout()" in overlay_service)
add("overlay_reflow_viewport", "meta[name=viewport]" in overlay_service
    and "width=device-width" in overlay_service)
fit_body_match = re.search(r'private void applyFitCss\([\s\S]*?\n    \}', overlay_service)
fit_body = fit_body_match.group(0) if fit_body_match else ""
add("overlay_fit_css", "web2native-fit-style" in overlay_service
    and "data-web2native-fit" in overlay_service and "evaluateJavascript" in fit_body)
add("overlay_fit_modes", "FIT_COMPACT_DP = 120" in overlay_service
    and "FIT_FULL_DP = 240" in overlay_service and "applyFitCss(" in overlay_service)
add("overlay_fit_no_reload", "web.reload()" not in fit_body and "web.loadUrl(" not in fit_body)
add("overlay_content_scales_with_size", "body.style.zoom" in fit_body
    and "FIT_FULL_DP" in fit_body and "Math.max(0.55f" in fit_body)
add("overlay_generic_fit_only", not any(token in overlay_service for token in (
    "header-toolbar", "drawing-toolbar", "chart-toolbar", "dateRangeWrapper",
    "price-axis", "data-tvfast-fit", "tv-fast-fit-style", "data-chatgptfast-fit")))
add("trigger_rounded_border", "circle.setStroke(" in main and "BORDER_COLOR" in main)
add("overlay_edge_resize", "HANDLE_" in overlay_service
    and "resizeWindow(event," in overlay_service
    and "Gravity.BOTTOM" in overlay_service and "Gravity.END" in overlay_service)
add("overlay_min_size_small", "MIN_SIZE_DP = 48" in overlay_service)
add("overlay_window_animations_zero", "params.windowAnimations = 0" in overlay_service)
add("overlay_fullscreen_transition_zero", "FLAG_ACTIVITY_NO_ANIMATION" in overlay_service)
add("main_task_transition_zero", "overridePendingTransition(0, 0)" in main)
add("splash_animation_instant", "setDuration(0)" in main)

# Same-view overlay and underlay ---------------------------------------------
add("overlay_state_active", "public static volatile boolean active" in overlay_state)
add("overlay_state_handoff", "handoffUrl" in overlay_state
    and "OverlayState.handoffUrl" in overlay_service
    and "OverlayState.handoffUrl" in main)
add("overlay_reuses_live_webview", "liveWebView" in overlay_state
    and "OverlayState.liveWebView" in main
    and "OverlayState.liveWebView" in overlay_service
    and "contentView.addView(web)" in overlay_service)
add("overlay_never_creates_or_loads_webview", "new WebView(" not in overlay_service
    and "web.loadUrl(" not in overlay_service)
open_body = body(main, "private void openOverlay()")
add("main_hands_live_webview_to_overlay", "OverlayState.liveWebView = web" in open_body
    and "removeView(web)" in open_body)
add("main_reattaches_returned_webview", "OverlayState.returningWebView" in main
    and "rootView.addView(web" in main)
add("returned_webview_stays_below_trigger", "rootView.addView(web, 0)" in main
    and "rootView.addView(web)" not in main)
add("overlay_restores_fullscreen_styling",
    "removeAttribute('data-web2native-fit')" in overlay_service
    and "body.style.zoom=''" in overlay_service and "fullViewport" in overlay_service)
add("overlay_page_finish_hook", "pageFinishedListener" in overlay_state
    and "pageFinishedListener" in overlay_service and "pageFinishedListener" in main)
add("webview_not_destroyed_while_handed_off", "OverlayState.liveWebView != web" in main
    and "OverlayState.active" in main)
add("overlay_open_reveals_previous_task", "OverlayState.active = true" in open_body
    and "moveTaskToBack(true)" in open_body)
add("overlay_expand_action", 'ACTION_EXPAND = "com.web2native.fast.EXPAND_OVERLAY"' in overlay_service
    and "ACTION_EXPAND.equals(intent.getAction())" in overlay_service
    and "expandToFullScreen();" in overlay_service)
add("notification_expand_action", "expandIntent.setAction(ACTION_EXPAND)" in overlay_service
    and "PendingIntent.getService(" in overlay_service
    and '"Full screen"' in overlay_service)
add("notification_close_action", "closeIntent.setAction(ACTION_CLOSE)" in overlay_service
    and '"Close overlay"' in overlay_service)

# Manual refresh, no auto retry, fast startup --------------------------------
main_refresh = body(main, "private void refreshPage()")
overlay_refresh = re.search(
    r"refreshButton\.setOnClickListener\([\s\S]*?\n        \}\);", overlay_service)
overlay_refresh_body = overlay_refresh.group(0) if overlay_refresh else ""
add("main_refresh_control", "refreshButton" in main and "addRefreshButton(" in main
    and 'setContentDescription("Refresh page")' in main
    and "DIAG manual refresh" in main and "web.reload()" in main_refresh)
add("overlay_refresh_control", "R.drawable.ic_refresh" in overlay_service
    and 'setContentDescription("Refresh page")' in overlay_service
    and "DIAG overlay manual refresh" in overlay_service
    and "web.reload()" in overlay_refresh_body)
error_handler = re.search(r"public void onReceivedError\([\s\S]*?\n\s{12}\}", main)
error_handler_body = error_handler.group(0) if error_handler else ""
add("no_auto_retry", error_handler is not None
    and main.count("web.reload()") == 1
    and overlay_service.count("web.reload()") == 1
    and "view.loadUrl(" not in main
    and not re.search(r"(web|view)\.(reload|loadUrl)\(", error_handler_body))
add("fast_splash_fallback", "SPLASH_FALLBACK_MS = 1200" in main
    and "}, SPLASH_FALLBACK_MS);" in main and "}, 6000);" not in main)
add("splash_timing_log", 'Log.d(TAG, "DIAG hideSplash")' in main)
add("overlay_pending_url_handoff", bool(re.search(
    r'ACTION_CLOSE\.equals\(intent\.getAction\(\)\)[\s\S]*?OverlayState\.pendingUrl = newUrl[\s\S]*?closeOverlay\(\)',
    overlay_service)))
add("overlay_return_starts_main", "Intent full = new Intent(this, MainActivity.class)" in overlay_service
    and "startActivity(full)" in overlay_service)

# Media upload / file chooser ------------------------------------------------
add("file_picker_activity_source", "class FilePickerActivity extends Activity" in picker
    and "ValueCallback<Uri[]>" in picker and "onReceiveValue" in picker)
add("file_picker_manifest", 'android:name=".FilePickerActivity"' in manifest
    and "Theme.Translucent.NoTitleBar" in manifest)
add("webview_chrome_client", "setWebChromeClient" in main and "onShowFileChooser" in main
    and "FilePickerActivity.pick" in main)
add("picker_accepts_media", 'setType("*/*")' in picker
    and all(t in picker for t in ('"image/*"', '"video/*"', '"audio/*"')))
add("content_uri_access_enabled", "s.setAllowContentAccess(true)" in main
    and "s.setAllowContentAccess(false)" not in main)
add("file_access_enabled_for_uploads", "s.setAllowFileAccess(true)" in main
    and "s.setAllowFileAccess(false)" not in main)
add("selected_file_copied_to_cache", "copyToCache" in picker
    and "resolver.openInputStream(uri)" in picker and "Uri.fromFile(target)" in picker)
add("picker_multiple_and_permissions", "EXTRA_ALLOW_MULTIPLE" in picker
    and "FLAG_GRANT_READ_URI_PERMISSION" in picker and "ACTION_GET_CONTENT" in picker)
add("chooser_result_forwarded", "data.getClipData()" in picker and "data.getData()" in picker)
add("upload_chooser", "FilePickerActivity.pick(filePathCallback)" in main
    and "startActivity(intent)" in main and "deliver(results)" in picker
    and "pending = null" in picker)
chooser_match = re.search(r"public boolean onShowFileChooser\([\s\S]*?\n\s{16}\}", main)
chooser_body = chooser_match.group(0) if chooser_match else ""
add("overlay_upload_supported", "FilePickerActivity.pick" in main
    and "OverlayState.active" not in chooser_body)

# Back navigation and lifecycle ----------------------------------------------
add("back_navigates_webview", "public void onBackPressed()" in main
    and "web.canGoBack()" in main and "web.goBack()" in main)
add("on_pause_saves_state", "capturePageState()" in pause_body and "web.onPause()" in pause_body)
add("on_resume_webview", "protected void onResume()" in main and "web.onResume()" in main)
add("on_destroy_guards_live_webview", "web.destroy()" in main
    and "OverlayState.liveWebView != web" in main)

failed = 0
for name, ok in checks:
    print("Ruling: %s - %s" % ("PASS" if ok else "FAIL", name))
    if not ok:
        failed += 1
print("TOTAL: %d/%d passed" % (len(checks) - failed, len(checks)))
sys.exit(1 if failed else 0)
