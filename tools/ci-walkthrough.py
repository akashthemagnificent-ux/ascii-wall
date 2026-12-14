#!/usr/bin/env python3
"""Drives the app on the emulator with adb, and saves a picture of each step.

Every tap is found by looking at the real view tree with `uiautomator dump`,
so a moved or resized control is still found. Coordinates are never written
down by hand.

Two things are checked, not just photographed:

* after every style step the preview area of the new picture is compared with
  the one before it (`tools/preview_diff.py`), and the run fails when the
  pixels did not change;
* after every tap the control or screen that should appear is looked for, so a
  stale selector fails on its own step instead of killing a later one.

The style steps run twice: first with the app started with `still`, where the
preview draws one frame and stops, then with the preview live (the ticker is
on). The still run is the strict one: nothing moves, so any change in the crop
comes from the style alone. The live run plays the recorded taps back from a
fresh start, because `uiautomator dump` waits for an animation to stop and
never returns on a moving preview.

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
HERE = os.path.dirname(os.path.abspath(__file__))

STEP = {"name": "start", "n": 0}
SHOTS = {"dir": "ci-output"}

# The style steps are recorded once, with the preview still, and then played
# back with the preview live. A live screen cannot be read with uiautomator
# (the dump waits for the animation to stop), so the taps are replayed from the
# recorded positions instead of being searched for again.
REC = {"on": False, "actions": [], "marks": []}

# Points found while the preview is still. The video phase cannot read the
# screen: uiautomator waits for an animation to stop, and a live preview never
# stops. So every point the video needs is looked up once, with the preview
# still, and kept here.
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
    """Moves to a tab and proves that tab is on the screen. A tap that lands
    while the screen is still being laid out does nothing, so it is retried."""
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
            y2 = max(y - dy, 1120)
        else:
            y2 = min(y + dy, 2120)
        adb("shell input swipe %d %d %d %d 900" % (x, y, x, y2))
        rec_swipe(x, y, x, y2, 900)
        time.sleep(1.8)


# The sheet grows taller when a preset is saved, so a pill row that sat at
# y=985 became "too high" for the old y>1080 test and the tap retried forever.
# A control is reachable when it is fully inside the sheet, wherever the sheet
# top is now.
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
            # Not on the screen at all: try one way, then the other.
            last = "up" if i % 2 == 0 else "down"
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
        y = (fb[1] + fb[3]) // 2 if fb else 1690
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



def preview_diff(before, after, label, live=False):
    """Compares the preview area of two pictures and fails when it is the same.
    A line or glow effect must show on the lit glyph strokes. A vignette must
    darken the ring, and on a still preview it must leave the middle alone; a
    live preview moves by itself, so there only the ring is the proof."""
    step = label.split()[0]
    if step == "vignette":
        extra = " --vignette-ring" if live else " --vignette"
    elif step in EFFECT_LABELS:
        extra = " --lit"
    else:
        extra = ""
    r = sh("python3 %s %s %s%s" % (
        os.path.join(HERE, "preview_diff.py"), before, after, extra))
    out = (r.stdout + r.stderr).strip()
    for line in out.splitlines():
        print("  " + line)
    if r.returncode != 0:
        fail("the preview did not change after " + label)
    return out


def start_app(still):
    adb("shell am force-stop " + PACKAGE)
    time.sleep(1)
    extra = " --ez still true" if still else ""
    out = adb("shell am start -W -n " + ACTIVITY + extra)
    print(out.strip().splitlines()[-1] if out.strip() else "started")
    time.sleep(7)


def ensure_app(still=True):
    """Brings the app back if a step left another window in front."""
    if find(desc="Show Style") is not None:
        return True
    print("the app is not in front, starting it again")
    start_app(still)
    return find(desc="Show Style") is not None


def caption_top():
    node = find(text="frame", contains=True)
    b = bounds_of(node) if node is not None else None
    return b[1] if b else None


def live_wallpaper_check():
    """Asks the system to show our live wallpaper, taps its confirm button,
    then reads the style the service really applied. It tries three ways, so
    a picker that ignores one intent is not read as a broken app. On the
    emulator only the chooser comes to the front, and its list fills late, so
    the card of the wallpaper is tapped before the confirm button is looked
    for."""
    print("wallpaper: asking the system to show the live wallpaper")
    tries = [
        (
            "the picker for our service",
            "shell am start -a android.service.wallpaper.CHANGE_LIVE_WALLPAPER "
            "--es android.service.wallpaper.extra.LIVE_WALLPAPER_COMPONENT " + WALLPAPER,
        ),
        (
            "the live picker screen",
            "shell am start -n com.android.wallpaper.livepicker/.LiveWallpaperPreview "
            "-a android.service.wallpaper.CHANGE_LIVE_WALLPAPER "
            "--es android.service.wallpaper.extra.LIVE_WALLPAPER_COMPONENT " + WALLPAPER,
        ),
        (
            "the live wallpaper chooser",
            "shell am start -a android.service.wallpaper.LIVE_WALLPAPER_CHOOSER",
        ),
    ]

    def front():
        out = adb("shell dumpsys window | grep -E 'mCurrentFocus' | head -1")
        return " ".join(out.split())

    def wait_front(seconds=12):
        """Waits for a wallpaper window to take the focus."""
        where = ""
        for _ in range(max(1, seconds // 3)):
            time.sleep(3)
            where = front()
            if "wallpaper" in where.lower():
                return where
        return ""

    shown = False
    for name, cmd in tries:
        print("wallpaper: opening " + name)
        said = " ".join(adb(cmd).split())
        print("wallpaper: am said: " + said[:160])
        where = wait_front()
        if where:
            print("wallpaper: the picker is in front: " + where)
            shown = True
            break
        print("wallpaper: the picker is not in front: " + where)

    if not shown:
        # Last way: the app's own button on Home.
        print("wallpaper: opening the picker from the app's own button")
        go("Home", marker_desc="Set as wallpaper")
        node = find(desc="Set as wallpaper", contains=True)
        if node is not None:
            tap_node(node, "Set as wallpaper")
            where = wait_front()
            shown = bool(where)
            if shown:
                print("wallpaper: the picker is in front: " + where)
        else:
            print("wallpaper: the app has no Set as wallpaper button")

    if shown:
        confirm = find(text="Set wallpaper", contains=True)
        if confirm is None:
            # The chooser opens empty and fills a few seconds later, so wait
            # for our card and open it before the confirm button is looked for.
            card = wait_for(text="ASCII Wall", contains=True, timeout=24)
            if card is not None:
                tap_node(card, "the ASCII Wall card")
                time.sleep(4)
            else:
                print("wallpaper: the chooser shows no card for this app")
        confirm = wait_for(text="Set wallpaper", contains=True, timeout=20)
        if confirm is not None:
            tap_node(confirm, "Set wallpaper")
            print("wallpaper: tapped Set wallpaper")
            time.sleep(5)
        else:
            print("wallpaper: the wallpaper screen shows no confirm button")
            where = " ".join(adb("shell dumpsys window | grep -E 'mCurrentFocus' | head -1").split())
            print("wallpaper: the screen in front is: " + where)

    shot(step("wallpaper"))

    # Give the service up to 30 s to start and say what it drew.
    log = adb("shell logcat -d -s AsciiWall:I")
    tail = [line for line in log.splitlines() if "applied" in line][-3:]
    for _ in range(9):
        if tail:
            break
        time.sleep(3)
        log = adb("shell logcat -d -s AsciiWall:I")
        tail = [line for line in log.splitlines() if "applied" in line][-3:]

    print("wallpaper: dumpsys wallpaper: " + " ".join(
        adb("shell dumpsys wallpaper | grep -i asciiwall | head -3").split())[:240])
    with open(os.path.join(SHOTS["dir"], "wallpaper-log.txt"), "w") as f:
        f.write(log)
    if tail:
        for line in tail:
            print("wallpaper log: " + line.strip())
    else:
        print("WARNING: the wallpaper service logged no applied style")

    # The picker may still hold the screen, and the next step needs the app.
    for _ in range(3):
        if find(desc="Show Style") is not None:
            return bool(tail)
        print("wallpaper: the app is not in front, pressing Back")
        adb("shell input keyevent 4")
        time.sleep(2)
    ensure_app(still=True)
    return bool(tail)


def style_steps():
    """Fit, the five glyph sets and the three effects. The taps are recorded
    while this runs, so the same steps can be played back on a live screen.
    Returns the list of (label, picture) pairs, in order."""
    taken = []

    def change(label, action, name):
        action()
        time.sleep(1.2)
        path = shot(step(name))
        rec_mark(name)
        taken.append((label, path))

    def pick_fit(value):
        desc = "Fit " + value
        tap_scrolled(desc)
        check_selected(desc)

    def pick_ramp(name):
        tap_ramp(name)
        check_selected("Glyphs " + name)

    scroll_sheet("up")
    for value in ("FILL", "FIT", "TOP"):
        change("fit " + value, lambda v=value: pick_fit(v), "fit-" + value.lower())

    for name in ("ASCII", "TECHNICAL", "BLOCKS", "DOTS", "BRAILLE"):
        change("glyphs " + name, lambda n=name: pick_ramp(n), "ramp-" + name.lower())

    scroll_sheet("down", 3)
    tap_desc("Show Effect")
    time.sleep(1.5)
    start_state = effect_state()
    print("effects at start: " + describe(start_state))
    # Scanlines and glow are on by default, so both are turned off first: the
    # baseline is a plain picture, and every effect after it is a real change.
    tap_switch("Scanlines Off")
    remember("scan", "Scanlines Off")
    tap_switch("Glow Off")
    time.sleep(1.2)
    path = shot(step("effect-off"))
    rec_mark("effect-off")
    taken.append((None, path))

    def effect(name, on_desc, slider):
        def act():
            tap_switch(on_desc)
            drag_slider(slider, 0.95)
        change(name, act, name)

    effect("scanlines", "Scanlines On", "Scanlines strength slider")
    effect("glow", "Glow On", "Glow strength slider")
    effect("vignette", "Vignette On", "Vignette strength slider")
    print("effects at end: " + describe(effect_state()))
    return taken, start_state


def check_changes(taken):
    """Every picture after the first must differ from the one before it."""
    for i in range(1, len(taken)):
        label, path = taken[i]
        if label is None:
            continue
        print("preview check: %s" % label)
        preview_diff(taken[i - 1][1], path, label)


def replay_live(marks):
    """Plays the recorded taps with the preview live, and checks the pixels
    after each step, exactly as the still run did."""
    taken = []
    previous = None
    mark_at = dict((index, name) for index, name in marks)
    for index, action in enumerate(REC["actions"]):
        if action[0] == "tap":
            adb("shell input tap %d %d" % (action[1], action[2]))
            time.sleep(1.2)
        else:
            adb("shell input swipe %d %d %d %d %d" % (
                action[1], action[2], action[3], action[4], action[5]))
            time.sleep(2.0)
        name = mark_at.get(index + 1)
        if name is not None:
            path = shot(step(name))
            if previous is not None and name != "effect-off":
                preview_diff(previous, path, name, live=True)
            previous = path
            taken.append((name, path))
    return taken


def measure_live_fps():
    """Reads the frame rate the preview logged while it was live."""
    log = adb("shell logcat -d -s AsciiWall:I")
    rates = [float(m) for m in re.findall(r"preview fps=([0-9.]+)", log)]
    caps = [int(m) for m in re.findall(r"cap=(\d+)", log)]
    if not rates:
        fail("the preview logged no frame rate while it was live")
    last = rates[-1]
    cap = caps[-1] if caps else 0
    print("preview frame rate on the emulator: %.1f fps (cap %d), %d samples" % (
        last, cap, len(rates)))
    with open(os.path.join(SHOTS["dir"], "fps.txt"), "w") as f:
        f.write("last=%.1f cap=%d samples=%d\n" % (last, cap, len(rates)))
    if last > 40:
        fail("the preview ran at %.1f fps, above the 30 fps cap" % last)
    return last


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "ci-output"
    os.makedirs(out, exist_ok=True)
    SHOTS["dir"] = out

    # ---- Home. A fresh phone shows the empty state first.
    STEP["name"] = "home"
    start_app(still=True)
    sample = find(text="Start with a sample")
    if sample is not None:
        print("first launch: choosing a sample")
        tap_node(sample, "Start with a sample")
        time.sleep(5)
    else:
        print("art is already chosen")
    shot(step("home"))

    # ---- Library
    go("Library", marker_desc="Show Art")
    shot(step("library"))

    # ---- Long press on a built-in sample: Duplicate and Set only.
    cell = expect(desc="AFTER HOURS", label="the built-in sample tile")
    p = centre(cell)
    print("long press on the built-in sample %s" % (p,))
    adb("shell input swipe %d %d %d %d 900" % (p[0], p[1], p[0], p[1]))
    time.sleep(2)
    expect(text="Duplicate", label="the built-in long-press sheet")
    shot(step("sheet-builtin"))
    # The accent Close button closes the sheet and keeps the app in front.
    # Back would close the app itself, and end the walkthrough.
    tap_expect("Close", then_desc="Show Art", label="Close")
    time.sleep(1)

    # ---- Studio, still: the layout, then the strict pixel checks. The taps
    # are recorded here, so the live run can play the same steps back.
    REC.update({"on": True, "actions": [], "marks": []})
    remember("home", "Home")
    remember("studio", "Studio")
    go("Studio", marker_desc="Show Style")
    remember("effect", "Show Effect")
    remember("handle", "Sheet handle")
    shot(step("studio"))

    print("--- style steps, preview still: the strict check ---")
    still_taken, start_state = style_steps()
    REC["on"] = False
    check_changes(still_taken)

    print("--- put the effects back to the start state ---")
    restore_effects(start_state)
    print("effects before the live replay: " + describe(effect_state()))

    # ---- The Studio tab, while the preview is still. The nav bar always
    # shows the word "Studio", so the pill row of the open sheet is the proof
    # that the tab really opened.
    print("--- the Studio tab: to Library and back ---")
    go("Library", marker_desc="Show Art")
    go("Studio", marker_desc="Show Style")
    time.sleep(2)
    print("the Studio tab opened the sheet with its pill row")

    # ---- Save the look as a preset, then apply it from the Library.
    # The sheet may come back folded, so open it before the footer is used.
    for _ in range(3):
        if find(text="Save preset") is not None or find(desc="Save preset") is not None:
            break
        handle = find(desc="Sheet handle")
        if handle is None:
            break
        tap_node(handle, "Sheet handle")
        time.sleep(1.5)
    scroll_sheet("down", 3)
    if find(text="Save preset") is None and find(desc="Save preset") is None:
        fail("the Save preset button is not on the sheet")
    tap_expect("Save preset", then_desc="Preset name", label="Save preset")
    time.sleep(1)
    field = expect(desc="Preset name")
    tap_node(field, "Preset name")
    adb("shell input keyevent KEYCODE_MOVE_END")
    for _ in range(16):
        adb("shell input keyevent KEYCODE_DEL")
    adb("shell input text LOOK1")
    time.sleep(1)
    field = find(desc="Preset name")
    if field is None or field.get("text") != "LOOK1":
        fail("the preset name field does not read LOOK1")
    print("the preset name field reads LOOK1")
    shot(step("name-preset"))
    # Put the keyboard away first: it used to cover the Save button.
    adb("shell input keyevent KEYCODE_ESCAPE")
    time.sleep(1.5)
    save = expect(desc="Confirm save preset", label="the Save button")
    tap_node(save, "Confirm save preset")
    closed = False
    for _ in range(8):
        time.sleep(1.5)
        if find(desc="Preset name") is None:
            closed = True
            break
    if not closed:
        fail("the save sheet is still open after Save")
    print("the save sheet closed")

    # Move the look away from the preset, so applying it must change pixels.
    if find(desc="Show Style") is None:
        scroll_sheet("up")
    tap_scrolled("Show Style")
    time.sleep(1.2)
    scroll_sheet("up")
    tap_scrolled("Fit FILL")
    time.sleep(1.2)
    changed = shot(step("fit-away-from-preset"))

    go("Library", marker_desc="Show Art")
    tap_expect("Show Presets", then_desc="LOOK1", label="Show Presets")
    time.sleep(1.5)
    shot(step("library-presets"))
    tap_node(expect(desc="LOOK1", label="the saved preset"), "LOOK1")
    time.sleep(1.5)
    go("Studio", marker_desc="Show Style")
    time.sleep(1.5)
    applied = shot(step("preset-applied"))
    preview_diff(changed, applied, "applying the saved preset")

    # ---- Undo and redo, with the label of what moved.
    undo = expect(desc="Undo")
    if undo.get("enabled") != "true":
        fail("Undo is not enabled after a style change")
    tap_node(undo, "Undo")
    time.sleep(1.2)
    label = find(text="UNDO", contains=True)
    if label is None:
        fail("no undo label next to the buttons")
    print("undo label: " + label.get("text", ""))
    shot(step("undo"))
    redo = expect(desc="Redo")
    if redo.get("enabled") != "true":
        fail("Redo is not enabled after an undo")
    tap_node(redo, "Redo")
    time.sleep(1.2)
    label = find(text="REDO", contains=True)
    if label is None:
        fail("no redo label next to the buttons")
    print("redo label: " + label.get("text", ""))
    shot(step("redo"))

    # ---- Fold the sheet down and open it again with the handle.
    before = caption_top()
    tap_expect("Sheet handle", label="Sheet handle")
    time.sleep(1.5)
    after = caption_top()
    if before is None or after is None:
        fail("the preview caption was not found")
    if after <= before:
        fail("the preview did not grow when the sheet folded (caption %s -> %s)" % (before, after))
    print("preview caption moved from y=%d to y=%d when folded" % (before, after))
    shot(step("sheet-collapsed"))
    tap_expect("Sheet handle", label="Sheet handle")
    time.sleep(1.5)
    back = caption_top()
    if back is None or back >= after:
        fail("the preview did not shrink when the sheet opened again")
    print("preview caption moved back to y=%d" % back)
    shot(step("sheet-expanded"))

    # ---- Settings chevrons
    go("Settings", marker_text="PERFORMANCE")
    shot(step("settings"))

    # ---- The wallpaper path: set it, then read what the service applied.
    # The step brings the app back to the front when it is done.
    live_wallpaper_check()

    # Leave Studio with the sheet open at its top, so the live replay starts
    # where the still pass did.
    print("--- open the sheet at its top for the live replay ---")
    go("Studio", marker_desc="Show Style")
    scroll_sheet("down", 3)
    time.sleep(1)

    # ---- Now the preview moves: the same style taps are played back with the
    # preview live, and the pixels are checked after each one.
    print("--- the same steps with the preview live ---")
    start_app(still=False)
    time.sleep(3)
    # No dump may run here, so Home is reached with a tap on its tab.
    video_tap("home", "the Home tab")
    time.sleep(2)
    replay_live(REC["marks"])
    measure_live_fps()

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
    print("video: to Home")
    video_tap("home", "the Home tab")
    time.sleep(1.5)
    print("video: to the Studio")
    video_tap("studio", "the Studio tab")
    time.sleep(2)
    print("video: effect group")
    video_tap("effect", "the Show Effect pill")
    time.sleep(1.5)
    print("video: scanlines off and on")
    for _ in range(2):
        video_tap("scan", "the Scanlines switch")
        time.sleep(2)
    print("video: fold the sheet, then open it")
    for _ in range(2):
        video_tap("handle", "the sheet handle")
        time.sleep(2)
    print("video: back Home")
    video_tap("home", "the Home tab")
    time.sleep(3)
    rec.wait(timeout=45)
    time.sleep(1)
    adb("pull /sdcard/home.mp4 " + os.path.join(out, "home-motion.mp4"))
    video = os.path.join(out, "home-motion.mp4")
    if os.path.exists(video) and os.path.getsize(video) > 10000:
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

    shot(step("home-after"))
    print("walkthrough done, %d steps" % STEP["n"])


if __name__ == "__main__":
    main()
