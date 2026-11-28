# Web2Native design

## Intent

Build a brand-new Android APK called **Web2Native**. It is a single installed app that turns a
pasted website URL into a native-style WebView experience with the same behavior already proven
in the wrapper series: restore state, a same-WebView floating overlay, manual refresh, uploads,
and process keep-alive.

The user supplies any website URL at runtime. Web2Native is not a rename of BybitFast,
ChatGPTFast, Claude, or any other wrapper, and it is not tied to one site.

## Binding decisions

- Project directory: `/data/data/com.termux/files/home/web2native-app`
- GitHub repository: `GhazalyAbiodun/Web2Native`
- Package: `com.web2native.fast`
- Visible label: `Web2Native`
- Developer / author: `Ghazaly Abdulwaheed Abiodun`
- Signing DN: `CN=Ghazaly Abdulwaheed Abiodun, OU=Personal, O=Personal, L=NA, ST=NA, C=US`
- APK: `Web2Native.apk`
- Log tag: `Web2Native`
- Preference namespace: `web2native_state`
- Last-URL key: `last_url`
- WebView state key: `web2native_webview`
- Snapshot key prefix: `web2native_page_snapshot:`
- Keep-alive channel: `web2native_keepalive`
- Overlay channel: `web2native_overlay`
- Close-overlay action: `com.web2native.fast.CLOSE_OVERLAY`
- Expand-overlay action: `com.web2native.fast.EXPAND_OVERLAY`
- Version: `versionCode=1`, `versionName=1.0`; release tag/title `v1.0` / `Web2Native v1.0`.
- Brand colors remain the neutral wrapper chrome already used in the template:
  `brand/page #131722`, controls white on dark. No site-specific brand color is introduced.

## Goals

- Paste any `http` or `https` URL into the app and open it immediately in the WebView.
- Reopen the app and restore the last URL, WebView navigation state, form fields, and scroll
  position without an automatic network retry.
- Keep one live WebView that moves between full screen and the floating overlay with no reload.
- Preserve the overlay controls already used: drag, resize, minimize bubble, expand, refresh,
  close, and the foreground notification actions.
- Preserve file/image/video/audio upload through the system content picker.
- Publish a signed, verifiable APK with a hash file and release notes.

## Non-goals

- No per-URL APK generation on the device.
- No official branding from any pasted website; the app has its own neutral Web2Native mark.
- No reverse engineering of any target app, no user-agent spoofing, no Chrome custom tabs.
- No automatic retry loop; recovery is always the explicit refresh control.
- No account, backend, telemetry, or analytics service.

## Constraints

- Build only with tools already present in Termux: `aapt2`, `javac`, `dx`, `keytool`,
  `apksigner`, `zip`, `python3`.
- `android.jar` is expected at `./toolchain/android.jar` or `~/popup/android.jar`.
- Minimum SDK 21, target SDK 33.
- Static guards must be written and seen failing before wrapper source files are created.
- Never overwrite or delete an existing GitHub release asset.
- No device verification claim unless an ADB endpoint is actually attached.

## Approaches considered

### 1. Standalone app with a URL-entry launcher (chosen)

Add one new launcher `UrlEntryActivity` that accepts pasted text and launches the existing
WebView `MainActivity`. The wrapper engine is copied from the latest clean template and
generalized. This produces one new APK and keeps the familiar behavior intact. It is the smallest
change that satisfies “convert any website URL I pasted into native app.”

### 2. Per-URL APK generator (rejected)

Web2Native would compile and sign a separate APK for each pasted URL. This would require shipping
a compiler/signer pipeline inside the app, be much slower, and changes the product from “one app”
to “a build tool.” It does not fit the request for one completely new APK.

### 3. Always-visible URL bar (rejected)

A persistent address bar inside the WebView shell avoids an entry screen, but it adds browser
chrome to every site, competes with the overlay controls, and weakens the native-app feel.

## Architecture

### Components

- `UrlEntryActivity` — launcher. Shows a URL field with the last URL prefilled, a **Paste**
  button backed by `ClipboardManager`, and an **Open** button. Validates before launching.
- `MainActivity` — WebView host. Loads the URL supplied in its intent, or the saved last URL,
  or shows `UrlEntryActivity` again if no valid URL exists. Handles `onNewIntent()` so a new URL
  can be opened while the task is alive.
- `OverlayService`, `OverlayState`, `KeepAliveService`, `FilePickerActivity` — same roles as the
  proven template, renamed to the Web2Native identity.
- `OverlayState.pendingUrl` — new field used when a new URL is requested while the overlay owns
  the live WebView. `UrlEntryActivity` sends `ACTION_CLOSE` with the new URL; the overlay hands
  the WebView back; `MainActivity.onResume()` consumes and loads `pendingUrl`.

### URL handling

1. Trim the pasted value.
2. If it has no scheme, prepend `https://`.
3. Parse with `android.net.Uri`; accept only `http`/`https` with a non-empty host.
4. Reject anything else with a visible `Toast`; do not save or load invalid text.
5. Save the accepted URL to `web2native_state/last_url`, then launch `MainActivity`.
6. `MainActivity` never derives the home URL from a site brand. There is no `HOME` constant;
   the first-run URL always comes from the entry screen.

### Restore behavior

- `onSaveInstanceState()` stores `WebView.saveState()` under `web2native_webview`.
- `onPause()` captures scroll and non-password form values into site-local `localStorage` under
  `web2native_page_snapshot:<url>` and flushes cookies.
- Launch with saved state: `restoreState()`, cache-first until the expected page finishes, then
  inject the snapshot and return to normal cache mode. A six-second timeout clears the restore
  flag without retrying.
- Launch without saved state but with a saved URL: load that URL cache-first with the same
  snapshot injection.
- Loading a new pasted URL is a fresh navigation: it does not restore the previous page’s
  snapshot.

### Overlay behavior

Same as the template: the live WebView is detached from `MainActivity` and attached to the
overlay window; no second WebView and no reload. Drag zone, eight resize handles, responsive
chrome, minimize bubble, expand, refresh, close, and notification **Full screen** / **Close
overlay** actions are preserved. Generic overlay fit uses viewport reflow and body zoom only;
site-specific fit CSS/selectors are removed.

### Artwork

No third-party or site-branded artwork is used. A neutral Web2Native `W` mark is authored locally
as an SVG and rasterized for:

- `assets/ic_launcher.png` — launcher icon, square.
- `assets/ic_stat_notify.png` — monochrome white notification icon.
- `assets/web2native-mark.png` — splash and overlay bubble.

The build stages these as `web2native_logo`, `web2native_mark`, and `web2native_mark_white`
drawables. The developer name appears in the README and signing DN, not as a fake brand logo.

## Verification

- `python3 tests/check_sources.py` — static guards, written first and confirmed RED, then GREEN.
- `bash build.sh` — build, sign, and `apksigner verify`.
- `aapt dump badging Web2Native.apk` — label `Web2Native`, package `com.web2native.fast`.
- `apksigner verify --print-certs` — signer DN contains `CN=Ghazaly Abdulwaheed Abiodun`.
- `sha256sum Web2Native.apk` — exact hash recorded in `README.md` and `SHA256SUMS`.
- If ADB is attached, install/launch and capture logs; otherwise record the limitation.
- Publish `GhazalyAbiodun/Web2Native` on `master`, then release `v1.0` with `Web2Native.apk`
  and `SHA256SUMS` and notes beginning “What’s new”. Download the assets back and compare hashes.

## Builder latitude

Exact pixel dimensions of the locally authored neutral artwork, the order of buttons in the URL
screen, and the precise wording of user-facing toasts are builder choices as long as the
behavior, identity values, and verification above remain unchanged.
