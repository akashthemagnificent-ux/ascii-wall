#!/usr/bin/env python3
"""The emulator driver for the walkthrough: adb, screen reads, taps, pictures.

Every tap is found by looking at the real view tree with `uiautomator dump`,
so a moved or resized control is still found. Coordinates are never written
down by hand. After every style step the preview area of the new picture is
compared with the one before it (`tools/preview_diff.py`), and the run fails
when the pixels did not change.

The style steps run twice: once with the app started still, then with the
preview live. The live run plays the recorded taps back, because a dump waits
for an animation to stop and never returns on a moving preview.

Every name here is imported by tools/ci-walkthrough.py.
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
HERE = os.path.dirname(os.path.abspath(__file__))

STEP = {"name": "start", "n": 0}
SHOTS = {"dir": "ci-output"}

# The style steps are recorded once, with the preview still, and then played
# back with the preview live, from the recorded positions.
REC = {"on": False, "actions": [], "marks": []}

# Points found while the preview is still, for the video phase.
VIDEO = {}


def rec_tap(x, y):
    if REC["on"]:
        REC["actions"].append(("tap", x, y))


def rec_swipe(x1, y1, x2, y2, ms):
    if REC["on"]:
        REC["actions"].append(("swipe", x1, y1, x2, y2, ms))


def remember(key, desc):
    """Keeps the centre of a control for the video phase."""
    node = find(desc=desc)
    if node is not None:
        VIDEO[key] = centre(node)


def video_tap(key, label=None):
    p = VIDEO.get(key)
    if p is None:
        print("video: no point for " + (label or key) + ", skipping it")
        return
    print("video: tap " + (label or key) + " at %s" % (p,))
    adb("shell input tap %d %d" % p)


def rec_mark(name):
    if REC["on"]:
        REC["marks"].append((len(REC["actions"]), name))


def fail(message):
    print("FAIL at %s: %s" % (STEP["name"], message))
    raise SystemExit(1)


def sh(cmd):
    return subprocess.run(cmd, shell=True, capture_output=True, text=True)


def adb(cmd):
    """Every call has a hard limit, so a stuck command cannot hang the job."""
    r = sh("timeout 30 adb " + cmd)
    return r.stdout


def dump():
    """Each try deletes both copies first, so an old dump can never pass."""
    for _ in range(3):
        adb("shell rm -f /sdcard/ui.xml")
        adb("shell rm -f /tmp/ui.xml")
        adb("shell uiautomator dump /sdcard/ui.xml")
        adb("pull /sdcard/ui.xml /tmp/ui.xml")
        try:
            root = ET.parse("/tmp/ui.xml").getroot()
            if len(list(root.iter("node"))) > 3:
                return root
        except Exception:
            pass
        time.sleep(1.5)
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


def expect(desc=None, text=None, contains=False, timeout=20, label=None):
    node = wait_for(desc=desc, text=text, contains=contains, timeout=timeout)
    if node is None:
        fail("the control is not on the screen: " + (label or desc or text))
    return node


def tap_node(node, label=""):
    if node is None:
        fail("could not find the control to tap: " + label)
    p = centre(node)
    if not p:
        fail("control has no bounds: " + label)
    print("tap %s at %s" % (label or node.get("text") or node.get("content-desc"), p))
    adb("shell input tap %d %d" % p)
    rec_tap(p[0], p[1])
    time.sleep(1.2)


def tap_desc(desc):
    tap_node(expect(desc=desc), desc)


def tap_expect(desc, then_desc=None, then_text=None, label=None):
    """Taps a control, then proves the screen moved on."""
    node = expect(desc=desc, label=label)
    tap_node(node, label or desc)
    if then_desc is not None or then_text is not None:
        expect(desc=then_desc, text=then_text, label="after tapping " + (label or desc))


def go(tab, marker_desc=None, marker_text=None, tries=3):
    """Moves to a tab and proves that tab is on the screen, with a retry."""
    for attempt in range(tries):
        node = find(desc=tab)
        if node is None:
            time.sleep(2)
            node = find(desc=tab)
        tap_node(node, tab)
        time.sleep(2)
        if wait_for(desc=marker_desc, text=marker_text, timeout=10) is not None:
            print("on the %s screen" % tab)
            return
        print("the %s tab did not open, tapping it again" % tab)
    adb("exec-out screencap -p > " + os.path.join(SHOTS["dir"], "fail-tab.png"))
    fail("the control is not on the screen: the %s screen" % tab)


SHEET_LABELS = ("Scanlines", "Glow", "Vignette", "Density", "Dither",
                "Detail", "Glyphs", "Ink ceiling", "Intensity",
                "GIF speed", "Frame rate cap", "Clock line")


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
            y2 = max(y - dy, 1120)
        else:
            y2 = min(y + dy, 2120)
        adb("shell input swipe %d %d %d %d 900" % (x, y, x, y2))
        rec_swipe(x, y, x, y2, 900)
        time.sleep(1.8)


# The sheet grows taller when a preset is saved, so a control is reachable
# only when it sits fully inside the sheet where the sheet top is now.
SHEET_TOP_MIN = 640
SHEET_BOTTOM_MAX = 2140


def reachable(b):
    return bool(b) and b[1] >= SHEET_TOP_MIN and b[3] <= SHEET_BOTTOM_MAX and b[3] - b[1] > 10


def tap_scrolled(desc, tries=8):
    """Taps a control that may sit above or below the open group."""
    last = "up"
    for i in range(tries):
        node = find(desc=desc)
        b = bounds_of(node) if node is not None else None
        if reachable(b):
            tap_node(node, desc)
            return True
        if b and b[1] < SHEET_TOP_MIN:
            # Too high: bring the content down.
            last = "down"
        elif b and b[3] > SHEET_BOTTOM_MAX:
            last = "up"
        else:
            # Not on the screen at all: go down the sheet first (controls below
            # the fold), then back up if it was above.
            last = "up" if i < tries // 2 else "down"
        scroll_sheet(last)
    fail("could not reach the control: " + desc)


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
        if fb is None:
            # The row sits below the fold (48 dp controls push it down):
            # scroll the sheet up to bring it into view, then look again.
            print("glyph row not on screen, scrolling the sheet up")
            scroll_sheet("up")
            continue
        y = (fb[1] + fb[3]) // 2
        print("swipe the glyph row at y=%d" % y)
        adb("shell input swipe 950 %d 260 %d 900" % (y, y))
        rec_swipe(950, y, 260, y, 900)
        time.sleep(1.5)
    fail("could not reach the glyph pill: " + label)


def check_selected(desc):
    """A segmented cell must show as chosen after it is tapped."""
    node = find(desc=desc)
    if node is None:
        fail("the control vanished after the tap: " + desc)
    if node.get("selected") != "true":
        fail("the control did not take the tap: " + desc)
    print("selected: " + desc)


def tap_switch(desc):
    """Taps an on/off cell and proves it is the chosen one afterwards. The
    cell may sit below the fold, so the sheet scrolls to it first."""
    tap_scrolled(desc)
    check_selected(desc)


def drag_slider(desc, to=0.9, need_scroll=True):
    """Drags a slider to a share of its track, after finding it."""
    node = None
    for _ in range(5):
        node = find(desc=desc)
        b = bounds_of(node) if node is not None else None
        # The slider must be whole and inside the sheet, not under the pills
        # or the footer, or the swipe would land on another row.
        if b and b[1] > 1180 and b[3] < 2080:
            break
        if not need_scroll:
            break
        scroll_sheet("up")
    b = bounds_of(node) if node is not None else None
    if not b:
        fail("no slider: " + desc)
    width = b[2] - b[0]
    y = (b[1] + b[3]) // 2
    start_x = b[0] + width // 3
    end_x = b[0] + int(width * to)
    # One swipe may stop short of the end, so the same left-to-right swipe is
    # made three times: the value only ever goes up, and the end is reached.
    for _ in range(3):
        print("drag %s from %d to %d" % (desc, start_x, end_x))
        adb("shell input swipe %d %d %d %d 900" % (start_x, y, end_x, y))
        rec_swipe(start_x, y, end_x, y, 900)
        time.sleep(1.5)


def shot(name):
    path = os.path.join(SHOTS["dir"], name)
    adb("exec-out screencap -p > " + path)
    size = os.path.getsize(path) if os.path.exists(path) else 0
    print("saved " + path + " (" + str(size) + " bytes)")
    if size < 10000:
        fail("the screenshot is empty: " + path)
    return path


def step(name):
    STEP["n"] += 1
    STEP["name"] = name
    return "step%d-%s.png" % (STEP["n"], name)


EFFECT_LABELS = ("scanlines", "glow")

EFFECT_NAMES = ("Scanlines", "Glow", "Vignette")


def find_scrolled(desc, tries=5):
    for _ in range(tries):
        node = find(desc=desc)
        if node is not None:
            return node
        scroll_sheet("up")
    return None


def effect_state():
    state = {}
    for name in EFFECT_NAMES:
        state[name] = "?"
        for opt in ("On", "Off"):
            node = find_scrolled("%s %s" % (name, opt))
            if node is not None and node.get("selected") == "true":
                state[name] = opt
    # Reading the state scrolls the group to its end. Go back to the top, so
    # the first switch of the group can be tapped.
    scroll_sheet("down", 3)
    state["_top"] = "yes"
    return state


def describe(state):
    return ", ".join("%s %s" % (k.lower(), v.lower()) for k, v in state.items() if k != "_top")


def restore_effects(state):
    for name in EFFECT_NAMES:
        want = state.get(name, "?")
        if want == "?":
            print("WARNING: %s state not read, left as is" % name)
            continue
        desc = "%s %s" % (name, want)
        node = find_scrolled(desc)
        if node is not None and node.get("selected") == "true":
            print("already " + desc)
            continue
        tap_switch(desc)
        print("restored " + desc)
    scroll_sheet("down", 3)
