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


def shot(out_dir, name):
    path = os.path.join(out_dir, name)
    adb("exec-out screencap -p > " + path)
    size = os.path.getsize(path) if os.path.exists(path) else 0
    print("saved " + path + " (" + str(size) + " bytes)")
    if size < 10000:
        raise SystemExit("the screenshot is empty: " + path)


def start_app(still):
    adb("shell am force-stop " + PACKAGE)
    time.sleep(1)
    extra = " --ez still true" if still else ""
    out = adb("shell am start -W -n " + ACTIVITY + extra)
    print(out.strip().splitlines()[-1] if out.strip() else "started")
    time.sleep(7)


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

    # ---- Studio
    tap_desc("Studio")
    time.sleep(2)
    shot(out, "step3-studio.png")

    # ---- Studio: drag the density slider, then pick a colour
    bar = wait_for(desc="Density slider", timeout=15)
    if bar is None:
        raise SystemExit("no Density slider on the Studio screen")
    b = bounds_of(bar)
    width = b[2] - b[0]
    y = (b[1] + b[3]) // 2
    start_x = b[0] + width // 4
    end_x = b[0] + int(width * 0.92)
    print("drag Density from %d to %d" % (start_x, end_x))
    adb("shell input swipe %d %d %d %d 700" % (start_x, y, end_x, y))
    time.sleep(2)

    # The colour chips can sit below the fold of the sheet.
    chip = find(desc="Colour MINT")
    for _ in range(3):
        if chip is not None:
            break
        adb("shell input swipe 540 2000 540 1300 400")
        time.sleep(1.5)
        chip = find(desc="Colour MINT")
    tap_node(chip, "Colour MINT")
    time.sleep(2)
    shot(out, "step4-studio-changed.png")

    # ---- Settings
    tap_desc("Settings")
    time.sleep(2)
    shot(out, "step5-settings.png")

    # ---- Home again, live. The video shows a tab change, so the preview
    # morph and the tab cross-fade are in the clip.
    start_app(still=False)
    time.sleep(4)
    adb("shell rm -f /sdcard/home.mp4")
    rec = subprocess.Popen(
        "timeout 60 adb shell screenrecord --time-limit 12 --bit-rate 6000000 /sdcard/home.mp4",
        shell=True,
    )
    time.sleep(3)
    print("video: tap Studio")
    tap_desc("Studio")
    time.sleep(4)
    print("video: tap Home")
    tap_desc("Home")
    time.sleep(6)
    rec.wait(timeout=45)
    time.sleep(1)
    adb("pull /sdcard/home.mp4 " + os.path.join(out, "home-motion.mp4"))
    video = os.path.join(out, "home-motion.mp4")
    if os.path.exists(video) and os.path.getsize(video) > 10000:
        # The clip is about ten seconds long, so the three stills come from
        # the first, middle and late part of it.
        seconds = sh("ffprobe -v error -show_entries format=duration -of csv=p=0 " + video)
        print("video seconds: " + seconds.stdout.strip())
        for i, at in enumerate(("00:00:02", "00:00:05", "00:00:08"), start=1):
            frame = os.path.join(out, "motion-frame%d.png" % i)
            r = sh("ffmpeg -y -loglevel error -ss %s -i %s -frames:v 1 %s" % (at, video, frame))
            if os.path.exists(frame):
                print("saved " + frame + " (" + str(os.path.getsize(frame)) + " bytes)")
            else:
                print("MISSING " + frame)
                print(r.stdout + r.stderr)
    else:
        print("WARNING: no screen video was recorded")

    shot(out, "step6-home-after.png")
    print("walkthrough done")


if __name__ == "__main__":
    main()
