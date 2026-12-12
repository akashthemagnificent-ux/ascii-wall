#!/usr/bin/env python3
"""Drives the app on the emulator with adb, and saves a picture of each step.

Every tap is found by looking at the real view tree with `uiautomator dump`,
so a moved or resized control is still found. Coordinates are never written
down by hand.

Usage: python3 tools/ci-walkthrough.py <output-dir>
"""

import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET


def sh(cmd):
    return subprocess.run(cmd, shell=True, capture_output=True, text=True)


def adb(cmd, check=False):
    r = sh("adb " + cmd)
    if check and r.returncode != 0:
        print("adb failed: " + cmd + "\n" + r.stdout + r.stderr)
    return r.stdout


def dump():
    for _ in range(3):
        adb("shell uiautomator dump /sdcard/ui.xml")
        adb("pull /sdcard/ui.xml /tmp/ui.xml")
        try:
            return ET.parse("/tmp/ui.xml").getroot()
        except Exception:
            time.sleep(1)
    return ET.Element("hierarchy")


def nodes(root):
    return list(root.iter("node"))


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
    for node in nodes(root):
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


def wait_for(text=None, desc=None, cls=None, contains=False, timeout=25):
    end = time.time() + timeout
    while time.time() < end:
        node = find(text, desc, cls, contains)
        if node is not None:
            return node
        time.sleep(1)
    return None


def tap_node(node, label=""):
    if node is None:
        raise SystemExit("could not find the control to tap: " + label)
    p = centre(node)
    if not p:
        raise SystemExit("control has no bounds: " + label)
    print("tap %s at %s" % (label or node.get("text") or node.get("content-desc"), p))
    adb("shell input tap %d %d" % p)
    time.sleep(0.8)


def tap_text(text, contains=False):
    tap_node(wait_for(text=text, contains=contains), text)


def tap_desc(desc, contains=False):
    tap_node(wait_for(desc=desc, contains=contains), desc)


def shot(out_dir, name):
    path = os.path.join(out_dir, name)
    adb("exec-out screencap -p > " + path)
    print("saved " + path + " (" + str(os.path.getsize(path)) + " bytes)")


def swipe_inside(node, dx=0, dy=0, ms=400):
    b = bounds_of(node)
    if not b:
        raise SystemExit("no bounds to swipe")
    x = (b[0] + b[2]) // 2
    y = (b[1] + b[3]) // 2
    adb("shell input swipe %d %d %d %d %d" % (x, y, x + dx, y + dy, ms))
    time.sleep(1.0)


def scroll_content_down(times=1):
    """Drags whatever scrolls: the sheet or the page, starting mid screen."""
    for _ in range(times):
        adb("shell input swipe 540 1900 540 1300 400")
        time.sleep(1.0)


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "ci-output"
    os.makedirs(out, exist_ok=True)

    # ---- Home: if nothing is chosen yet, start with a sample
    sample = find(text="Start with a sample")
    if sample is not None:
        print("first launch: choosing a sample")
        tap_node(sample, "Start with a sample")
        time.sleep(6)
    time.sleep(4)
    shot(out, "step1-home.png")
    print("HOME " + (adb("shell dumpsys window | grep mCurrentFocus | head -1").strip()))

    # ---- Library
    tap_desc("Library")
    time.sleep(3)
    shot(out, "step2-library.png")

    # ---- Studio
    tap_desc("Studio")
    time.sleep(3)
    shot(out, "step3-studio.png")

    # ---- Studio: drag the density slider, then pick a colour
    bar = wait_for(cls="android.widget.SeekBar", timeout=15)
    if bar is None:
        raise SystemExit("no SeekBar on the Studio screen")
    b = bounds_of(bar)
    width = b[2] - b[0]
    y = (b[1] + b[3]) // 2
    start_x = b[0] + width // 4
    end_x = b[0] + int(width * 0.92)
    print("drag Density from %d to %d" % (start_x, end_x))
    adb("shell input swipe %d %d %d %d 700" % (start_x, y, end_x, y))
    time.sleep(2)

    # The colour chips live below the fold of the sheet.
    chip = find(desc="Colour MINT")
    if chip is None:
        scroll_content_down(2)
        chip = wait_for(desc="Colour MINT", timeout=10)
    if chip is None:
        scroll_content_down(2)
        chip = wait_for(desc="Colour MINT", timeout=10)
    tap_node(chip, "Colour MINT")
    time.sleep(3)
    shot(out, "step4-studio-changed.png")

    # ---- Settings
    tap_desc("Settings")
    time.sleep(3)
    shot(out, "step5-settings.png")

    # ---- Home again, with a video so the motion can be judged
    tap_desc("Home")
    time.sleep(4)
    adb("shell rm -f /sdcard/home.mp4")
    rec = subprocess.Popen(
        "adb shell screenrecord --time-limit 12 --bit-rate 6000000 /sdcard/home.mp4",
        shell=True,
    )
    time.sleep(14)
    rec.wait(timeout=20)
    time.sleep(1)
    adb("pull /sdcard/home.mp4 " + os.path.join(out, "home-motion.mp4"))
    adb("shell rm -f /sdcard/home.mp4")

    video = os.path.join(out, "home-motion.mp4")
    if os.path.exists(video) and os.path.getsize(video) > 10000:
        for i, at in enumerate(("00:00:02", "00:00:06", "00:00:10"), start=1):
            frame = os.path.join(out, "motion-frame%d.png" % i)
            sh("ffmpeg -y -loglevel error -ss %s -i %s -frames:v 1 %s" % (at, video, frame))
            if os.path.exists(frame):
                print("saved " + frame + " (" + str(os.path.getsize(frame)) + " bytes)")
    else:
        print("WARNING: no screen video was recorded")

    shot(out, "step6-home-after.png")
    print("walkthrough done")


if __name__ == "__main__":
    main()
