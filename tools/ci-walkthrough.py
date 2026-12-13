#!/usr/bin/env python3
"""Drives the app on the emulator with adb, and saves a picture of each step.

Every tap is found by looking at the real view tree with `uiautomator dump`,
so a moved or resized control is still found. Coordinates are never written
down by hand.

The app is opened with the extra `still`, which makes the two previews draw one
frame and stop. A screen that keeps animating never lets `uiautomator dump`
finish, and the walkthrough would hang. The video at the end is recorded from a
normal start, so the motion is real.

Usage: python3 tools/ci-walkthrough.py <output-dir>
"""

import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PACKAGE = "com.ash.asciiwall"
ACTIVITY = PACKAGE + "/.MainActivity"
WALLPAPER = PACKAGE + "/.AsciiWallpaperService"


def sh(cmd):
    return subprocess.run(cmd, shell=True, capture_output=True, text=True)


def adb(cmd):
    """Every call has a hard limit, so a stuck command cannot hang the job."""
    r = sh("timeout 30 adb " + cmd)
    return r.stdout


def dump():
    for _ in range(2):
        adb("shell uiautomator dump /sdcard/ui.xml")
        adb("pull /sdcard/ui.xml /tmp/ui.xml")
        try:
            return ET.parse("/tmp/ui.xml").getroot()
        except Exception:
            time.sleep(1)
    return ET.Element("hierarchy")


def bounds_of(node):
    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
    if not m:
        return None
    x1, y1, x2, y2 = (int(v) for v in m.groups())
    return x1, y1, x2, y2


def centre(node):
    b = bounds_of(node)
    if not b:
        return None
    return (b[0] + b[2]) // 2, (b[1] + b[3]) // 2


def find(text=None, desc=None, cls=None, contains=False):
    root = dump()
    for node in root.iter("node"):
        t = node.get("text", "")
        d = node.get("content-desc", "")
        c = node.get("class", "")
        if text is not None:
            if (contains and text.lower() in t.lower()) or t == text:
                return node
        elif desc is not None:
            if (contains and desc.lower() in d.lower()) or d == desc:
                return node
        elif cls is not None and c == cls:
            return node
    return None


def wait_for(text=None, desc=None, cls=None, contains=False, timeout=20):
    end = time.time() + timeout
    while time.time() < end:
        node = find(text, desc, cls, contains)
        if node is not None:
            return node
        time.sleep(1.5)
    return None


def tap_node(node, label=""):
    if node is None:
        raise SystemExit("could not find the control to tap: " + label)
    p = centre(node)
    if not p:
        raise SystemExit("control has no bounds: " + label)
    print("tap %s at %s" % (label or node.get("text") or node.get("content-desc"), p))
    adb("shell input tap %d %d" % p)
    time.sleep(1.2)


def tap_desc(desc):
    tap_node(wait_for(desc=desc), desc)


SHEET_LABELS = ("Scanlines", "Glow", "Vignette", "Density", "Dither",
                "Detail", "Glyphs", "Ink ceiling")


def sheet_anchor():
    """A text row of the open group. A swipe must start on a label, because a
    slider would take the gesture itself and nothing would scroll."""
    for label in SHEET_LABELS:
        node = find(text=label)
        b = bounds_of(node) if node is not None else None
        if b and b[3] - b[1] > 10 and b[1] > 1150 and b[3] < 2150:
            return (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
    for label in SHEET_LABELS:
        node = find(text=label)
        b = bounds_of(node) if node is not None else None
        if b and b[3] - b[1] > 10:
            return (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
    return 540, 1500


def scroll_sheet(direction="up", times=1):
    """Scrolls the Studio sheet, without leaving the sheet."""
    for _ in range(times):
        x, y = sheet_anchor()
        dy = 420 if y > 1400 else 300
        if direction == "up":
            adb("shell input swipe %d %d %d %d 400" % (x, y, x, max(y - dy, 1120)))
        else:
            adb("shell input swipe %d %d %d %d 400" % (x, y, x, min(y + dy, 2120)))
        time.sleep(1.8)


def tap_scrolled(desc, tries=8):
    """Taps a control that may sit below the fold of the sheet."""
    for _ in range(tries):
        node = find(desc=desc)
        b = bounds_of(node) if node is not None else None
        if b and b[1] > 1080 and b[3] < 2360 and b[3] - b[1] > 10:
            tap_node(node, desc)
            return True
        scroll_sheet("up")
    raise SystemExit("could not reach the control: " + desc)


def tap_ramp(name, tries=4):
    """Taps a glyph pill. BRAILLE sits off the right edge of its row, so the
    row is swiped sideways until the pill is on the screen."""
    label = "Glyphs " + name
    for _ in range(tries):
        node = find(desc=label)
        b = bounds_of(node) if node is not None else None
        if b and 20 <= b[0] and b[2] <= 1060 and b[1] > 1080:
            tap_node(node, label)
            return True
        first = find(desc="Glyphs ASCII") or find(desc="Glyphs BLOCKS")
        fb = bounds_of(first) if first is not None else None
        y = (fb[1] + fb[3]) // 2 if fb else 1690
        print("swipe the glyph row at y=%d" % y)
        adb("shell input swipe 950 %d 260 %d 500" % (y, y))
        time.sleep(1.5)
    raise SystemExit("could not reach the glyph pill: " + label)


def drag_slider(desc, to=0.9, need_scroll=True):
    """Drags a slider to a share of its track, after finding it."""
    node = None
    for _ in range(4):
        node = find(desc=desc)
        b = bounds_of(node) if node is not None else None
        if b and b[1] > 1080 and b[3] < 2360:
            break
        if not need_scroll:
            break
        scroll_sheet("up")
    b = bounds_of(node) if node is not None else None
    if not b:
        raise SystemExit("no slider: " + desc)
    width = b[2] - b[0]
    y = (b[1] + b[3]) // 2
    start_x = b[0] + width // 3
    end_x = b[0] + int(width * to)
    print("drag %s from %d to %d" % (desc, start_x, end_x))
    adb("shell input swipe %d %d %d %d 600" % (start_x, y, end_x, y))
    time.sleep(1.5)


def shot(out_dir, name):
    path = os.path.join(out_dir, name)
    adb("exec-out screencap -p > " + path)
    size = os.path.getsize(path) if os.path.exists(path) else 0
    print("saved " + path + " (" + str(size) + " bytes)")
    if size < 10000:
        raise SystemExit("the screenshot is empty: " + path)


def ensure_app(still=True):
    """Brings the app back if a step left another window in front."""
    if find(desc="Studio") is not None or find(text="Studio") is not None:
        return True
    print("the app is not in front, starting it again")
    start_app(still)
    return find(desc="Studio") is not None


def start_app(still):
    adb("shell am force-stop " + PACKAGE)
    time.sleep(1)
    extra = " --ez still true" if still else ""
    out = adb("shell am start -W -n " + ACTIVITY + extra)
    print(out.strip().splitlines()[-1] if out.strip() else "started")
    time.sleep(7)


def live_wallpaper_check(out):
    """Asks the system to set our live wallpaper, then reads the style the
    service really applied. If the picker cannot be driven, it says so."""
    print("wallpaper: asking the system to show the live wallpaper")
    adb(
        "shell am start -a android.service.wallpaper.CHANGE_LIVE_WALLPAPER "
        "--es android.service.wallpaper.extra.LIVE_WALLPAPER_COMPONENT " + WALLPAPER
    )
    time.sleep(5)
    confirm = find(text="Set wallpaper", contains=True)
    if confirm is None:
        confirm = find(text="SET WALLPAPER", contains=True)
    if confirm is not None:
        tap_node(confirm, "Set wallpaper")
        time.sleep(5)
    else:
        print("wallpaper: no confirm button found, the service may not have started")
    shot(out, "step25-wallpaper.png")
    log = adb("shell logcat -d -s AsciiWall:I")
    with open(os.path.join(out, "wallpaper-log.txt"), "w") as f:
        f.write(log)
    tail = [line for line in log.splitlines() if "applied" in line][-3:]
    if tail:
        for line in tail:
            print("wallpaper log: " + line.strip())
    else:
        print("WARNING: the wallpaper service logged no applied style")


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "ci-output"
    os.makedirs(out, exist_ok=True)

    # ---- Home. A fresh phone shows the empty state first.
    start_app(still=True)
    sample = find(text="Start with a sample")
    if sample is not None:
        print("first launch: choosing a sample")
        tap_node(sample, "Start with a sample")
        time.sleep(5)
    else:
        print("art is already chosen")
    shot(out, "step1-home.png")

    # ---- Library
    tap_desc("Library")
    time.sleep(2)
    shot(out, "step2-library.png")

    # ---- Long press on a built-in sample: Duplicate and Set only.
    cell = wait_for(desc="AFTER HOURS", timeout=10)
    if cell is not None:
        p = centre(cell)
        print("long press on the built-in sample %s" % (p,))
        adb("shell input swipe %d %d %d %d 900" % (p[0], p[1], p[0], p[1]))
        time.sleep(2)
        shot(out, "step3-sheet-builtin.png")
        # The accent Close button closes the sheet and keeps the app in front.
        # Back would close the app itself, and end the walkthrough.
        close = find(desc="Close")
        if close is not None:
            tap_node(close, "Close")
        else:
            adb("shell input tap 540 260")
        time.sleep(1.5)
        ensure_app()
    else:
        print("WARNING: no built-in sample tile to press")

    # ---- Studio
    tap_desc("Studio")
    time.sleep(2)
    shot(out, "step4-studio.png")

    # ---- Fit, all three values. The Fit row sits below the fold at first.
    scroll_sheet("up")
    for i, value in ((5, "FILL"), (6, "FIT"), (7, "TOP")):
        tap_scrolled("Fit " + value)
        shot(out, "step%d-fit-%s.png" % (i, value.lower()))

    # ---- The five glyph sets, on the same picture.
    for i, name in ((8, "ASCII"), (9, "TECHNICAL"), (10, "BLOCKS"), (11, "DOTS"), (12, "BRAILLE")):
        tap_ramp(name)
        shot(out, "step%d-ramp-%s.png" % (i, name.lower()))

    # ---- The Effect group.
    scroll_sheet("down", 3)
    tap_desc("Show Effect")
    time.sleep(1.5)
    shot(out, "step13-effect-off.png")

    tap_scrolled("Scanlines On")
    drag_slider("Scanlines strength slider", 0.95)
    shot(out, "step14-scanlines.png")

    tap_scrolled("Glow On")
    drag_slider("Glow strength slider", 0.9)
    shot(out, "step15-glow.png")

    tap_scrolled("Vignette On")
    drag_slider("Vignette strength slider", 0.95)
    shot(out, "step16-vignette.png")

    # ---- Save the look as a preset, then apply it from the Library.
    scroll_sheet("down", 3)
    tap_desc("Save preset")
    time.sleep(2)
    field = wait_for(desc="Preset name", timeout=10)
    if field is None:
        raise SystemExit("no name field in the save sheet")
    tap_node(field, "Preset name")
    adb("shell input keyevent KEYCODE_MOVE_END")
    adb("shell input text LOOK1")
    time.sleep(1)
    shot(out, "step17-name-preset.png")
    tap_node(find(text="Save"), "Save")
    # Put the keyboard away, so it cannot cover the grid on the next screen.
    adb("shell input keyevent KEYCODE_ESCAPE")
    time.sleep(1)

    tap_desc("Library")
    time.sleep(1.5)
    tap_desc("Show Presets")
    time.sleep(2)
    shot(out, "step18-library-presets.png")
    tap_node(find(desc="LOOK1"), "LOOK1")
    time.sleep(2)
    shot(out, "step19-preset-applied.png")

    # ---- Undo and redo, with the label of what moved.
    tap_desc("Studio")
    time.sleep(1.5)
    tap_desc("Undo")
    time.sleep(1)
    shot(out, "step20-undo.png")
    tap_desc("Redo")
    time.sleep(1)
    shot(out, "step21-redo.png")

    # ---- Fold the sheet down and open it again with the handle.
    handle = wait_for(desc="Sheet handle", timeout=10)
    tap_node(handle, "Sheet handle")
    time.sleep(1)
    shot(out, "step22-sheet-collapsed.png")
    tap_node(wait_for(desc="Sheet handle"), "Sheet handle")
    time.sleep(1)
    shot(out, "step23-sheet-expanded.png")

    # ---- Settings chevrons
    tap_desc("Settings")
    time.sleep(2)
    shot(out, "step24-settings.png")

    # ---- The wallpaper path: set it, then read what the service applied.
    live_wallpaper_check(out)

    # ---- Home again, live. The clip shows the effects changing and the
    # sheet folding, so both are in the video.
    start_app(still=False)
    time.sleep(4)
    adb("shell rm -f /sdcard/home.mp4")
    rec = subprocess.Popen(
        "timeout 60 adb shell screenrecord --time-limit 15 --bit-rate 6000000 /sdcard/home.mp4",
        shell=True,
    )
    time.sleep(2)
    print("video: to the Studio")
    tap_desc("Studio")
    time.sleep(2)
    print("video: effect group")
    tap_desc("Show Effect")
    time.sleep(1)
    print("video: scanlines off and on")
    for _ in range(2):
        node = find(desc="Scanlines Off") or find(desc="Scanlines On")
        if node is not None:
            tap_node(node, "Scanlines")
        time.sleep(1.5)
    print("video: fold the sheet, then open it")
    for _ in range(2):
        node = find(desc="Sheet handle")
        if node is not None:
            tap_node(node, "Sheet handle")
        else:
            adb("shell input tap 540 1560")
        time.sleep(2)
    print("video: back Home")
    tap_desc("Home")
    time.sleep(3)
    rec.wait(timeout=45)
    time.sleep(1)
    adb("pull /sdcard/home.mp4 " + os.path.join(out, "home-motion.mp4"))
    video = os.path.join(out, "home-motion.mp4")
    if os.path.exists(video) and os.path.getsize(video) > 10000:
        # The clip is about fifteen seconds long, so the three stills come from
        # the first, middle and late part of it.
        seconds = sh("ffprobe -v error -show_entries format=duration -of csv=p=0 " + video)
        print("video seconds: " + seconds.stdout.strip())
        for i, at in enumerate(("00:00:03", "00:00:07", "00:00:11"), start=1):
            frame = os.path.join(out, "motion-frame%d.png" % i)
            r = sh("ffmpeg -y -loglevel error -ss %s -i %s -frames:v 1 %s" % (at, video, frame))
            if os.path.exists(frame):
                print("saved " + frame + " (" + str(os.path.getsize(frame)) + " bytes)")
            else:
                print("MISSING " + frame)
                print(r.stdout + r.stderr)
    else:
        print("WARNING: no screen video was recorded")

    shot(out, "step26-home-after.png")
    print("walkthrough done")


if __name__ == "__main__":
    main()
