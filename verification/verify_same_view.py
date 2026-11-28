import os
import re
import subprocess
import sys
import time

D = os.environ.get("ADB_SERIAL", "")
A = ["adb"] + (["-s", D] if D else [])
RESULTS = []


def check(name, ok, detail=""):
    RESULTS.append((name, bool(ok)))
    print(("PASS " if ok else "FAIL ") + name + (" | " + detail if detail else ""), flush=True)


def run(*args):
    p = subprocess.run(A + list(args), capture_output=True, text=True)
    return p.stdout + p.stderr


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


def frames_all():
    out = run("shell", "dumpsys", "window", "windows")
    # Overlay window title is bare "u0 com.web2native.fast}, [type=2038]".
    # MainActivity's title has a slash component and must not match.
    pat = r"Window\{[^}]* u0 com\.web2native\.fast\},\s*\[type=2038\].*?frame=\[(\d+),(\d+)\]\[(\d+),(\d+)\]"
    return [tuple(map(int, m)) for m in re.findall(pat, out, re.S)]


def frame():
    fs = frames_all()
    return fs[0] if fs else None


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


def dump():
    for _ in range(3):
        if not focus_app():
            continue
        run("shell", "uiautomator", "dump", "/sdcard/w.xml")
        time.sleep(0.4)
        run("pull", "/sdcard/w.xml", "/data/data/com.termux/files/usr/tmp/opencode/sv.xml")
        text = open("/data/data/com.termux/files/usr/tmp/opencode/sv.xml",
                    encoding="utf-8", errors="replace").read()
        if 'package="com.web2native.fast"' in text:
            return text
        time.sleep(0.8)
    return ""


def trigger_center(xml):
    m = re.search(r'text="\u2197"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
    if not m:
        return None
    a, b, c, d = map(int, m.groups())
    return (a + c) // 2, (b + d) // 2


def open_overlay(center):
    focus_app()
    # After returning from the overlay the task needs a moment to regain focus;
    # tapping too early sends the gesture to the previous app on this device.
    time.sleep(1.5)
    run("shell", "input", "tap", str(center[0]), str(center[1]))
    return stable_frame()


# Start from a clean process so logs are authoritative. Saved chat URL persists.
run("shell", "am", "force-stop", "com.web2native.fast")
time.sleep(1)
run("logcat", "-c")
if not focus_app():
    check("app focused", False)
    sys.exit(1)
time.sleep(4)
xml = dump()
center = trigger_center(xml)
check("floating trigger found", center is not None, str(center))
if not center:
    sys.exit(1)

finished_before = len(logs("finished "))
load_before = len(logs("DIAG loadLastUrl"))
# Clear the noisy device log right before the gesture: comparing absolute counts
# is unreliable when other apps evict older lines from the circular buffer.
run("logcat", "-c")
f = open_overlay(center)
check("overlay opened", f is not None and (f[2] - f[0]) > 200, str(f))
if not f:
    print("FAILED: overlay window never appeared", flush=True)
    sys.exit(1)
focus_line = next((l.strip() for l in run("shell", "dumpsys", "window").splitlines()
                   if "mCurrentFocus=" in l), "")
check("previous task/home visible behind overlay",
      "com.web2native.fast" not in focus_line, focus_line)
check("live WebView adopted by overlay", bool(logs("overlay adopted live WebView")),
      str(logs("overlay adopted live WebView")[-1:]))
# Page-finish events can arrive naturally from Web2Native's own in-page
# navigation; the regressions we care about are loadLastUrl and the old restore.
check("no new Web2Native load on overlay open",
      not logs("DIAG loadLastUrl") and not logs("snapshot applied for "),
      "loadLastUrl=%d finished=%d (before %d/%d)"
      % (len(logs("DIAG loadLastUrl")), len(logs("finished ")),
         load_before, finished_before))
check("responsive fit applied in place", bool(logs("DIAG fit applied")),
      str(logs("DIAG fit applied")[-1:]))
check("page viewport tracked without reload", bool(logs("DIAG page viewport")),
      str(logs("DIAG page viewport")[-1:]))
run("shell", "screencap", "-p", "/sdcard/sv.png")
run("pull", "/sdcard/sv.png", "/data/data/com.termux/files/home/web2native-app/sameview-overlay.png")

# Expand: the same WebView must return to full screen with no reload.
# The refresh control sits before Expand in the title bar, so derive the tap
# point from the measured dp scale instead of the old fixed -191 offset.
run("logcat", "-c")
load_before = len(logs("DIAG loadLastUrl"))
tm = re.search(r'text="\u2197"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
scale = (int(tm.group(3)) - int(tm.group(1))) / 48.0 if tm else 1.875
expand_x = f[2] - int(round(scale * (40 + 40 + 44 + 22)))
run("shell", "input", "tap", str(expand_x), str(f[1] + int(round(scale * 35))))
time.sleep(4)
check("expand logged", bool(logs("expand to full screen")))
check("same WebView reattached", bool(logs("DIAG reattached live WebView from overlay")),
      str(logs("DIAG reattached live WebView from overlay")[-1:]))
check("no reload on expand",
      not logs("DIAG loadLastUrl")
      and not logs("DIAG synced full screen to overlay chat")
      and not logs("snapshot applied for "),
      "loadLastUrl=%d (before %d)" % (len(logs("DIAG loadLastUrl")), load_before))
check("overlay service stopped",
      "OverlayService" not in run("shell", "dumpsys", "activity", "services",
                                  "com.web2native.fast"))
xml2 = dump()
for _ in range(4):
    if 'content-desc="Open floating chat"' in xml2:
        break
    time.sleep(1.5)
    focus_app()
    xml2 = dump()
check("trigger restored", 'content-desc="Open floating chat"' in xml2)

# Regression: minimize / bubble drag / bubble tap with the shared WebView.
run("logcat", "-c")
f = open_overlay(center)
check("overlay reopens", f is not None and (f[2] - f[0]) > 200, str(f))
if not f:
    sys.exit(1)
run("shell", "input", "tap", str(f[2] - 112), str(f[1] + 65))
time.sleep(2)
b2 = frame()
check("bubble is small", b2 is not None and (b2[2] - b2[0]) <= 60, str(b2))
if b2:
    bx, by = (b2[0] + b2[2]) // 2, (b2[1] + b2[3]) // 2
    run("shell", "input", "swipe", str(bx), str(by), str(bx + 80), str(by + 50), "600")
    time.sleep(1)
    check("bubble drag does not open", not logs("bubble tap - restoring overlay"))
    b2 = frame()
    if b2:
        run("shell", "input", "tap", str((b2[0] + b2[2]) // 2),
            str((b2[1] + b2[3]) // 2))
        time.sleep(2)
        check("bubble tap restores", bool(logs("bubble tap - restoring overlay")),
              str(logs("bubble tap - restoring overlay")[-1:]))
check("no reload during bubble cycle",
      not logs("DIAG loadLastUrl") and not logs("snapshot applied for "))

failed = [n for n, ok in RESULTS if not ok]
print("SUMMARY: %d/%d passed" % (len(RESULTS) - len(failed), len(RESULTS)), flush=True)
if failed:
    print("FAILED: " + ", ".join(failed), flush=True)
sys.exit(1 if failed else 0)
