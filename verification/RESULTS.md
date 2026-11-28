# Web2Native verification results

Date: 2026-11-28

The sections through "Publication" record the original v1.0 release. The final
section records the post-review v1.1 fixes. No published asset was replaced.

## v1.0 static guards

Command: `python3 tests/check_sources.py`

Result: `TOTAL: 174/174 passed` (exit 0). Guards cover identity, manifest,
URL validation and handoff, restore state, overlay same-WebView behavior,
manual refresh, upload chooser, neutral artwork, build/signing settings, and
absence of template/site-specific identity.

## Build

Command: `bash build.sh`

Result: completed all 7 stages (resource compile, APK link, Java compile, DEX,
signing, `apksigner verify --verbose`). Output: `Web2Native.apk` (41 KB).

## Identity inspection

`aapt2 dump badging Web2Native.apk` (note: `aapt` is not installed in this
Termux environment, so `aapt2` was used):

- package: `com.web2native.fast`
- versionCode `1`, versionName `1.0`
- application label: `Web2Native`
- minSdkVersion `21`, targetSdkVersion `33`

`apksigner verify --print-certs Web2Native.apk`:

- Signer certificate DN: `CN=Ghazaly Abdulwaheed Abiodun, OU=Personal, O=Personal, L=NA, ST=NA, C=US`

## Hash

`sha256sum Web2Native.apk`:

```
b75d83c0329f4bae6be43e90edc0c1f2fd477c3cbd1d9580e53bb5f3fa900038  Web2Native.apk
```

Recorded identically in `SHA256SUMS` and `README.md`.

## Device verification

`adb devices` output:

```
List of devices attached

```

No ADB device is attached. Therefore **no on-device install, launch, screenshot,
or runtime behavior verification was performed, and none is claimed**. The
`verification/verify_*.py` scripts are included for use when a device is
available; they were not run here.

## Publication

- Repository: https://github.com/GhazalyAbiodun/Web2Native
- Release: https://github.com/GhazalyAbiodun/Web2Native/releases/tag/v1.0
- Release commit: `7e7bc77841e7b0a358f39e1444ab22d742834635`
- Branch pushed: `master`

Release assets and their hashes:

```
b75d83c0329f4bae6be43e90edc0c1f2fd477c3cbd1d9580e53bb5f3fa900038  Web2Native.apk
da062ea1520ddd215c3bd66f83cb0d8d060df73f6088f341f372dc1c0bf44b24  SHA256SUMS
```

Download verification: `gh release download v1.0 --repo GhazalyAbiodun/Web2Native`
followed by `sha256sum -c SHA256SUMS` produced `Web2Native.apk: OK`.

The repository was confirmed absent before creation; no previously published
release or asset was deleted or overwritten.

## v1.1 post-review fixes

A whole-branch code review found two requirement violations in v1.0: an inherited
automatic redirect-retry loop (the spec requires manual refresh only) and
`usesCleartextTraffic="false"` while `http://` URLs were accepted. It also found
weak scheme validation, an overlay window that could not accept text input,
unvalidated final URLs being persisted, uppercase template residue, a false
wake-lock claim in the README, and a hardcoded ADB serial in device scripts.

Fixes, each driven by guard changes that were confirmed RED before the source
edit and GREEN after:

- Removed `navRepeat`/`loopFixTried` auto-retry from `shouldOverrideUrlLoading`;
  added guards `no_redirect_auto_retry` and `should_override_never_loads`, and
  strengthened `no_auto_retry`.
- Allowed cleartext traffic for user-supplied `http(s)` URLs; updated the guard
  to `cleartext_http_allowed`.
- `UrlEntryActivity.normalizeUrl` now parses the scheme first, prepends
  `https://` only when absent, and rejects non-`http(s)` schemes case-insensitively.
- Overlay window is focusable so WebView text fields can use the input method,
  while `FLAG_NOT_TOUCH_MODAL` still passes outside taps through.
- `saveLastUrl` in both the Activity and the service revalidates URLs through
  `UrlEntryActivity.normalizeUrl` before persisting.
- Renamed `CHATGPT_FIT_CSS` to `WEB2NATIVE_FIT_CSS` and replaced remaining
  "chat" user-facing strings/comments with neutral wording; made
  `no_template_identity` case-insensitive.
- Removed the false device-awake claim from the README; device scripts now
  require `ADB_SERIAL` explicitly instead of a hardcoded address.

Guard result after fixes: `TOTAL: 182/182 passed` (exit 0).

Rebuild: `bash build.sh` completed all 7 stages. Identity rechecked with
`aapt2 dump badging`: package `com.web2native.fast`, versionCode `2`,
versionName `1.1`, label `Web2Native`; signer DN unchanged.

New hash:

```
fb03675ed7322de7ea229253464df4df3155a4265719d9c75e627e305565034c  Web2Native.apk
```

Recorded in `SHA256SUMS` and `README.md`. No ADB device was attached for this
round either; no on-device claim is made. v1.0 assets remain published and
unchanged; v1.1 is a new release/tag.

v1.1 publication:

- Release: https://github.com/GhazalyAbiodun/Web2Native/releases/tag/v1.1
- Guard-fix commit: `00ef434`
- Assets: `Web2Native.apk`, `SHA256SUMS`

`gh release download v1.1 --repo GhazalyAbiodun/Web2Native` followed by
`sha256sum -c SHA256SUMS` produced `Web2Native.apk: OK`; the downloaded APK's
hash is `fb03675ed7322de7ea229253464df4df3155a4265719d9c75e627e305565034c`.
`gh release view v1.0` still lists both of its original assets.
