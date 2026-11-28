# Web2Native

**Developer: Ghazaly Abdulwaheed Abiodun**

Web2Native is a standalone Android app that turns any website URL you paste into a
native-style WebView app. It uses the system WebView already on your device — no
bundled browser engine, no per-URL APK generation.

## Download

Get the signed APK from the latest release:

[Download Web2Native.apk](https://github.com/GhazalyAbiodun/Web2Native/releases/latest/download/Web2Native.apk)

Verify the download with:

```bash
sha256sum Web2Native.apk
```

Expected SHA256:

```
fb03675ed7322de7ea229253464df4df3155a4265719d9c75e627e305565034c  Web2Native.apk
```

The same value is in `SHA256SUMS` and in the release assets.

## How to use

1. Open Web2Native. The launcher asks for a URL.
2. Paste a link with the **Paste** button or type it yourself, then tap **Open**.
   A scheme is optional — `example.com` is opened as `https://example.com`.
3. The site opens in a full-screen WebView. Your last valid URL is remembered.

## Features

- **RestoreState** — WebView state and a JS page snapshot (form fields and scroll
  position) are saved and restored after process death or a page mismatch.
- **Floating overlay** — a drag-and-resize overlay keeps the *same live WebView*;
  no second view or reload is created. Minimize to a bubble, expand back to full
  screen, or close it. A newly pasted URL while the overlay is open is handed off
  to full screen without duplicating the view.
- **Manual refresh** — a visible refresh button reloads the page. There is no
  automatic retry loop; recovery is always under your control.
- **Uploads** — the WebView file chooser opens the system media picker and
  delivers the selected file exactly once.
- **Keep-alive** — a foreground service keeps the session alive, with a
  notification for quick return/close actions.
- Tracker hosts are blocked to reduce network and JS cost.

Both `http://` and `https://` links are accepted. Cleartext traffic is allowed
because the app opens user-supplied URLs; use HTTPS for sensitive sites.

## Build from source

Requires Termux with `aapt2`, `javac`, `dx`, `keytool`, `apksigner`, and `zip`,
plus an `android.jar` at `./toolchain/android.jar` or `~/popup/android.jar`.

```bash
bash build.sh
python3 tests/check_sources.py
```

The APK is signed with a development key whose DN is
`CN=Ghazaly Abdulwaheed Abiodun, OU=Personal, O=Personal, L=NA, ST=NA, C=US`.
