# Web2Native verification results

Date: 2026-11-28

## Static guards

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
