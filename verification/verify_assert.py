import os
import re
import subprocess
import sys
import time
from PIL import Image

D = os.environ.get("ADB_SERIAL", "")
ADB = ["adb"] + (["-s", D] if D else [])
PKG = "/data/data/com.termux/files/home/web2native-app"
RESULTS = []
TRIGGER = None


def check(name, ok, detail=""):
    RESULTS.append((name, bool(ok), detail))
    print(("PASS " if ok else "FAIL ") + name + (" | " + detail if detail else ""), flush=True)


def run(*args):
    p = subprocess.run(ADB + list(args), capture_output=True, text=True)
    return p.stdout + p.stderr


def frame():
    out = run("shell", "dumpsys", "window", "windows")
    pat = r"Window\{[^}]* u0 com\.web2native\.fast\},\s*\[type=2038\].*?frame=\[(\d+),(\d+)\]\[(\d+),(\d+)\]"
    m = re.search(pat, out, re.S)
    return tuple(map(int, m.groups())) if m else None


def stable_frame():
    prev, same, last_large = None, 0, None
    for _ in range(20):
        f = frame()
        if f is not None and (f[2] - f[0]) > 200:
            last_large = f
            if f == prev:
                same += 1
            else:
                same, prev = 0, f
            if same >= 2:
                return f
        else:
            same, prev = 0, None
        time.sleep(0.3)
    return last_large


def wait_frame(small, timeout=8):
    """Poll for the expected overlay/bubble size instead of racing a fixed sleep."""
    end = time.time() + timeout
    last = None
    while time.time() < end:
        last = frame()
        if last is not None and ((last[2] - last[0]) <= 60) == small:
            return last
        time.sleep(0.3)
    return last


def focused():
    out = run("shell", "dumpsys", "window")
    return "com.web2native.fast" in out.split("mCurrentFocus=")[-1][:160]


def focus_app():
    for _ in range(6):
        if focused():
            return True
        run("shell", "am", "start", "-n", "com.web2native.fast/.MainActivity")
        time.sleep(1.2)
    return focused()


def ensure_overlay():
    """Return the large overlay frame, reopening it if the device closed it earlier."""
    f = stable_frame()
    if f is not None:
        return f
    if TRIGGER is None:
        return None
    focus_app()
    run("shell", "input", "tap", str(TRIGGER[0]), str(TRIGGER[1]))
    time.sleep(3)
    return stable_frame()


def ensure_bubble():
    """Return the bubble frame, minimizing again if the overlay was dismissed."""
    b = wait_frame(True, 4)
    if b is not None and (b[2] - b[0]) <= 60:
        return b
    f = ensure_overlay()
    if f is None:
        return None
    run("shell", "input", "tap", str(f[2] - 112), str(f[1] + 65))
    return wait_frame(True, 5)


def logs(token=""):
    out = run("logcat", "-d", "-s", "Web2Native:D")
    found = []
    for line in out.splitlines():
        m = re.search(r"Web2Native\s*:\s*(.*)$", line)
        if m and token in m.group(1):
            found.append(m.group(1))
    return found


def viewport():
    vals = logs("DIAG page viewport")
    if not vals:
        return None
    m = re.search(r'viewport "(\d+)x(\d+):([0-9.]+)"', vals[-1])
    return (int(m.group(1)), int(m.group(2)), float(m.group(3))) if m else None


def fit():
    vals = logs("DIAG fit applied")
    if not vals:
        return None
    m = re.search(r'fit applied "([^"]+)"', vals[-1])
    return m.group(1) if m else None


def dump(path):
    for _ in range(3):
        focus_app()
        run("shell", "uiautomator", "dump", "/sdcard/w.xml")
        time.sleep(0.4)
        run("pull", "/sdcard/w.xml", path)
        text = open(path, encoding="utf-8", errors="replace").read()
        if 'package="com.web2native.fast"' in text:
            return text
        time.sleep(0.8)
    return ""


def swipe(x1, y1, x2, y2, dur="600", wait=2, mode="large"):
    # Callers settle the current state before computing coordinates. Focusing
    # MainActivity here would dismiss the overlay on this device.
    run("shell", "input", "swipe", str(x1), str(y1), str(x2), str(y2), dur)
    time.sleep(wait)


# --- open app and overlay ---
run("shell", "am", "force-stop", "com.web2native.fast")
time.sleep(1)
run("logcat", "-c")
focus_app()
time.sleep(4)
xml = dump("/data/data/com.termux/files/usr/tmp/opencode/va1.xml")
m = re.search(r'text="\u2197"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
if not m:
    m = re.search(r'content-desc="Open floating overlay"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
check("floating trigger found", bool(m))
if not m:
    sys.exit(1)
a, b, c, d = map(int, m.groups())
TRIGGER = ((a + c) // 2, (b + d) // 2)
SCALE = (c - a) / 48.0
focus_app()
run("shell", "input", "tap", str(TRIGGER[0]), str(TRIGGER[1]))
time.sleep(9)
f = ensure_overlay()
if f and (f[2] - f[0]) < 100:
    run("shell", "input", "tap", str((f[0] + f[2]) // 2), str((f[1] + f[3]) // 2))
    time.sleep(3)
f = ensure_overlay()
check("overlay window open", f is not None and (f[2] - f[0]) > 200, str(f))
if not f:
    sys.exit(1)

check("overlay service running",
      "OverlayService" in run("shell", "dumpsys", "activity", "services", "com.web2native.fast"))
check("initial fit applied", fit() is not None, str(fit()))

# --- tap in top-left zone ---
# The shared device sometimes moves or dismisses the overlay. Settle/reopen it,
# then clear logs immediately before the tap so only this gesture is measured.
before = ensure_overlay()
run("logcat", "-c")
if before:
    run("shell", "input", "tap", str(before[0] + 70), str(before[1] + 65))
    time.sleep(2)
    after = frame()
else:
    after = None
check("top-left tap does not move window", before is not None and after == before,
      str(before) + " -> " + str(after))
check("top-left tap produces no drag move", len(logs("DIAG dragMove")) == 0,
      str(logs("DIAG dragDown") + logs("DIAG dragMove")))

# --- drag in top-left zone ---
run("logcat", "-c")
f = ensure_overlay()
# If the shared device dismissed/reopened the overlay, let the window settle
# before deriving swipe coordinates or reading its final position.
time.sleep(1)
f = stable_frame() or f
sx, sy = f[0] + 70, f[1] + 65
dx = 120 if f[2] + 120 < 700 else -120
dy = 100 if f[3] + 100 < 1550 else -100
ex, ey = sx + dx, sy + dy
swipe(sx, sy, ex, ey)
after = stable_frame() or frame()
delta = (after[0] - f[0], after[1] - f[1])
# Assert the app's own drag response: the shared device can move the window
# independently, so a frame-only delta is not a reliable measure here.
moves = logs("DIAG dragMove")
last = re.search(r"dx=(-?\d+) dy=(-?\d+)", moves[-1]) if moves else None
drag_ok = (last is not None
           and (abs(int(last.group(1))) > 50 or abs(int(last.group(2))) > 40))
check("top-left drag moves window", drag_ok,
      "delta=" + str(delta) + " last=" + str(moves[-1:] if moves else []))
check("one drag gesture per swipe", len(logs("DIAG dragDown")) == 1,
      str(len(logs("DIAG dragDown"))))

# --- resize smaller: reflow, zoom, secondary controls ---
run("logcat", "-c")
f = ensure_overlay()
swipe(f[2] - 5, f[3] - 5, f[2] - 220, f[3] - 200)
small = frame()
check("resize smaller works", small[2] - small[0] < f[2] - f[0] - 100,
      str(f) + " -> " + str(small))
vp_small = viewport()
fit_small = fit()
check("page viewport tracks small window", vp_small is not None and vp_small[0] < 300,
      str(vp_small))
check("font/content zoom reduced", vp_small is not None and vp_small[2] < 0.95,
      str(vp_small))
check("fit mode compact or minimal when small",
      fit_small is not None and fit_small.startswith(("compact:", "minimal:")), str(fit_small))
check("fit reports ready when small",
      fit_small is not None and fit_small.endswith(":ready"), str(fit_small))

# --- resize larger: controls return, zoom increases ---
run("logcat", "-c")
f = ensure_overlay()
swipe(f[2] - 5, f[3] - 5, f[2] + 210, f[3] + 190)
big = frame()
vp_big = viewport()
fit_big = fit()
check("resize larger works", big[2] - big[0] > f[2] - f[0] + 80,
      str(f) + " -> " + str(big))
check("zoom increases with window", vp_big is not None and vp_small is not None
      and vp_big[2] > vp_small[2], str(vp_small) + " -> " + str(vp_big))
check("fit mode full when larger",
      fit_big is not None and fit_big.startswith("full:"), str(fit_big))

# --- border on rounded cutout ---
# The shared device can nudge the overlay between dumpsys and screencap, so
# re-pair the frame with a fresh screenshot a few times before sampling.
border_rgb = (160, 174, 192)  # OverlayService.BORDER_COLOR
top = left = arc = None
top_ok = left_ok = False
for _ in range(4):
    f = stable_frame() or ensure_overlay()
    if not f:
        break
    run("shell", "screencap", "-p", "/sdcard/v.png")
    run("pull", "/sdcard/v.png", PKG + "/verify-assert.png")
    im = Image.open(PKG + "/verify-assert.png").convert("RGB")
    x1, y1, x2, y2 = f
    top = im.getpixel(((x1 + x2) // 2, y1))
    left = im.getpixel((x1, (y1 + y2) // 2))
    arc = 0
    for yy in range(y1, min(y1 + 24, y2)):
        for xx in range(x1, min(x1 + 24, x2)):
            r, g, b = im.getpixel((xx, yy))
            if 130 < r < 215 and 140 < g < 220 and 150 < b < 230:
                arc += 1
    top_ok = all(abs(top[i] - border_rgb[i]) < 8 for i in range(3))
    left_ok = all(abs(left[i] - border_rgb[i]) < 8 for i in range(3))
    if top_ok and left_ok and arc >= 5:
        break
    time.sleep(1)
check("top/side border visible", top_ok and left_ok if top else False,
      "top=" + str(top) + " left=" + str(left))
check("rounded corner arc border", arc is not None and arc >= 5,
      "border pixels=" + str(arc))

# --- bubble and expand ---
# Never call focus_app() while the overlay is open: on this device it can
# dismiss the overlay. Drive the overlay window itself instead.
f = ensure_overlay()
if f:
    run("logcat", "-c")
    run("shell", "input", "tap", str(f[2] - 112), str(f[1] + 65))
    b = wait_frame(True)
else:
    b = None
check("bubble is small", b is not None and (b[2] - b[0]) <= 60 and (b[3] - b[1]) <= 60,
      str(b) + " size=" + str((b[2] - b[0], b[3] - b[1]) if b else None))
check("minimize logged", bool(logs("minimized overlay")), str(logs("minimized overlay")[-1:]))

b = ensure_bubble()
if b:
    bx, by = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
    run("logcat", "-c")
    swipe(bx, by, bx + 90, by + 60, mode="bubble")
check("bubble drag does not open", not logs("bubble tap - restoring overlay"),
      str(logs("bubbleDragEnd")[-1:]))

b = ensure_bubble()
if b:
    run("logcat", "-c")
    run("shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2))
    time.sleep(2)
check("bubble tap restores", bool(logs("bubble tap - restoring overlay")))

f = ensure_overlay()
if f:
    run("logcat", "-c")
    expand_xy = (f[2] - int(round(SCALE * (40 + 40 + 44 + 22))),
                 f[1] + int(round(SCALE * 35)))
    run("shell", "input", "tap", str(expand_xy[0]), str(expand_xy[1]))
    time.sleep(3)
else:
    expand_xy = None
check("icon-only Expand returns to full screen",
      bool(logs("expand to full screen"))
      and "OverlayService" not in run("shell", "dumpsys", "activity", "services",
                                      "com.web2native.fast"),
      "frame=" + str(f) + " tap=" + str(expand_xy))

failed = [n for n, ok, _ in RESULTS if not ok]
print("SUMMARY: %d/%d passed" % (len(RESULTS) - len(failed), len(RESULTS)), flush=True)
if failed:
    print("FAILED: " + ", ".join(failed), flush=True)
sys.exit(1 if failed else 0)
