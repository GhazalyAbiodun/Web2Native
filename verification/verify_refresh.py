"""Fresh on-device verification for manual refresh and official Web2Native branding.

Run with: python3 verification/verify_refresh.py
Requires the app installed; set ADB_SERIAL to target a specific device.
"""
import io
import os
import re
import subprocess
import sys
import time
import zipfile

from PIL import Image, ImageChops

D = os.environ.get("ADB_SERIAL", "")
A = ["adb"] + (["-s", D] if D else [])
WORK = "/data/data/com.termux/files/home/web2native-app"
APK = os.path.join(WORK, "Web2Native.apk")
DUMP = "/data/data/com.termux/files/usr/tmp/opencode/refresh-verify.xml"
RESULTS = []


def check(name, ok, detail=""):
    RESULTS.append((name, bool(ok)))
    print(("PASS " if ok else "FAIL ") + name + (" | " + detail if detail else ""), flush=True)


def run(*args):
    p = subprocess.run(A + list(args), capture_output=True, text=True)
    return p.stdout + p.stderr


def wait_until(predicate, seconds=25):
    deadline = time.time() + seconds
    while time.time() < deadline:
        if predicate():
            return True
        time.sleep(0.5)
    return predicate()


def logs(token=""):
    out = run("logcat", "-d", "-s", "Web2Native:D")
    found = []
    for line in out.splitlines():
        m = re.search(r"Web2Native\s*:\s*(.*)$", line)
        if m and token in m.group(1):
            found.append(m.group(1))
    return found


def focused():
    return "com.web2native.fast" in run("shell", "dumpsys", "window").split("mCurrentFocus=")[-1][:160]


def focus_app():
    for _ in range(6):
        if focused():
            return True
        run("shell", "am", "start", "-n", "com.web2native.fast/.MainActivity")
        time.sleep(1.2)
    return focused()


def dump():
    for _ in range(3):
        if not focus_app():
            continue
        run("shell", "uiautomator", "dump", "/sdcard/rv.xml")
        time.sleep(0.4)
        run("pull", "/sdcard/rv.xml", DUMP)
        text = open(DUMP, encoding="utf-8", errors="replace").read()
        if 'package="com.web2native.fast"' in text:
            return text
        time.sleep(0.8)
    return ""


def control(xml, desc):
    m = re.search(
        r'content-desc="' + re.escape(desc) + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',
        xml)
    if not m:
        return None
    a, b, c, d = map(int, m.groups())
    return (a + c) // 2, (b + d) // 2, c - a


def frame():
    out = run("shell", "dumpsys", "window", "windows")
    pat = (r"Window\{[^}]* u0 com\.web2native\.fast\},\s*\[type=2038\].*?"
           r"frame=\[(\d+),(\d+)\]\[(\d+),(\d+)\]")
    m = re.search(pat, out, re.S)
    return tuple(map(int, m.groups())) if m else None


def stable_frame():
    prev, same = None, 0
    for _ in range(30):
        f = frame()
        if f == prev:
            same += 1
        else:
            same, prev = 0, f
        if same >= 4 and f is not None:
            return f
        time.sleep(0.4)
    return prev


# --- Packaging: the official artwork must be inside the installed APK --------
with zipfile.ZipFile(APK) as z:
    names = set(z.namelist())
    packaged = {
        "wordmark": "res/drawable-nodpi-v4/web2native_logo.png",
        "mark": "res/drawable-nodpi-v4/web2native_mark.png",
        "white_mark": "res/drawable-nodpi-v4/web2native_mark_white.png",
        "refresh_icon": "res/drawable/ic_refresh.xml",
    }
    check("official resources packaged",
          all(path in names for path in packaged.values()),
          ", ".join(sorted(p for p in packaged.values() if p in names)))
    for label, asset in (("launcher", "ic_launcher.png"),
                         ("notification", "ic_stat_notify.png")):
        entry = "res/drawable-nodpi-v4/" + asset
        local = os.path.join(WORK, "assets", asset)
        if entry in names:
            # aapt2 recompresses PNGs, so compare decoded pixels, not bytes.
            packaged_image = Image.open(io.BytesIO(z.read(entry))).convert("RGBA")
            local_image = Image.open(local).convert("RGBA")
            same = (packaged_image.size == local_image.size
                    and ImageChops.difference(packaged_image, local_image).getbbox() is None)
        else:
            same = False
        check(label + " icon uses official mark", same)

# --- Full-screen manual refresh ----------------------------------------------
run("shell", "am", "force-stop", "com.web2native.fast")
time.sleep(1)
run("logcat", "-c")
# Startup speed: the splash must not hold the app for the old 6s timeout when
# Web2Native is unreachable. Measure from am start to the app's hideSplash log.
t0 = time.time()
run("shell", "am", "start", "-n", "com.web2native.fast/.MainActivity")
hidden = wait_until(lambda: bool(logs("DIAG hideSplash")), 8)
elapsed_ms = int((time.time() - t0) * 1000) if hidden else -1
check("splash hides quickly on slow network", hidden and elapsed_ms < 3000,
      "%d ms" % elapsed_ms)
if not focus_app():
    check("app focused", False)
    sys.exit(1)
time.sleep(4)
xml = dump()
full_refresh = control(xml, "Refresh page")
trigger = control(xml, "Open floating chat")
check("full-screen refresh control found", full_refresh is not None, str(full_refresh))
check("no automatic refresh on start", not logs("DIAG manual refresh"),
      str(logs("DIAG manual refresh")))
if not full_refresh or not trigger:
    print("FAILED: controls missing", flush=True)
    sys.exit(1)

scale = trigger[2] / 48.0
refresh_before = len(logs("DIAG manual refresh"))
finished_before = len(logs("finished "))
run("shell", "input", "tap", str(full_refresh[0]), str(full_refresh[1]))
time.sleep(5)
check("tap logs manual refresh",
      len(logs("DIAG manual refresh")) == refresh_before + 1,
      str(logs("DIAG manual refresh")))
reloaded = wait_until(lambda: len(logs("finished ")) > finished_before)
check("manual refresh reloads the page", reloaded,
      "finished %d->%d" % (finished_before, len(logs("finished "))))
check("manual refresh does not open overlay",
      not logs("overlay adopted live WebView"))

# --- Overlay manual refresh ---------------------------------------------------
run("shell", "input", "tap", str(trigger[0]), str(trigger[1]))
f = stable_frame()
check("overlay opened", f is not None and (f[2] - f[0]) > 200, str(f))
if not f:
    print("FAILED: overlay window never appeared", flush=True)
    sys.exit(1)
overlay_refresh_before = len(logs("DIAG overlay manual refresh"))
load_before = len(logs("DIAG loadLastUrl"))
# Title controls from the right: close 40dp, minimize 40dp, refresh 44dp (centre).
x = f[2] - int(round(scale * (40 + 40 + 22)))
y = f[1] + int(round(scale * 35))
run("shell", "input", "tap", str(x), str(y))
time.sleep(5)
check("overlay tap logs manual refresh",
      len(logs("DIAG overlay manual refresh")) == overlay_refresh_before + 1,
      str(logs("DIAG overlay manual refresh")))
check("overlay refresh does not expand or reload from saved URL",
      not logs("expand to full screen")
      and len(logs("DIAG loadLastUrl")) == load_before
      and not logs("snapshot applied for "),
      "loadLastUrl %d->%d" % (load_before, len(logs("DIAG loadLastUrl"))))
reloaded_overlay = wait_until(lambda: len(logs("finished ")) > finished_before + 1)
check("overlay refresh page finished", reloaded_overlay,
      str(logs("finished ")[-2:]))

# --- Restore still avoids an automatic refresh --------------------------------
run("shell", "am", "force-stop", "com.web2native.fast")
time.sleep(1)
run("logcat", "-c")
if not focus_app():
    check("app refocused after restart", False)
    sys.exit(1)
time.sleep(5)
check("restore avoids automatic refresh", not logs("DIAG manual refresh"),
      str(logs("DIAG manual refresh")))
check("restore reused last URL", bool(logs("DIAG loadLastUrl")),
      str(logs("DIAG loadLastUrl")[-1:]))

run("shell", "screencap", "-p", "/sdcard/rv.png")
run("pull", "/sdcard/rv.png", os.path.join(WORK, "verification", "refresh-final.png"))

failed = [n for n, ok in RESULTS if not ok]
print("SUMMARY: %d/%d passed" % (len(RESULTS) - len(failed), len(RESULTS)), flush=True)
if failed:
    print("FAILED: " + ", ".join(failed), flush=True)
sys.exit(1 if failed else 0)
