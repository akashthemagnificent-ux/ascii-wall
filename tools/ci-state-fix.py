#!/usr/bin/env python3
"""Patches the restored walkthrough.

Three things it fixes:
  * the sheet scrolls both ways, so a control above or below the open group
    can be reached;
  * the effect switches are put back before the live replay, so both passes
    measure the same change;
  * every check that reads the screen runs while the preview is still, and the
    live replay comes last. uiautomator waits for a screen to go idle, and a
    live preview never does, so a dump taken after the live replay fails and
    the check goes blind.

Run: python3 tools/ci-state-fix.py tools/ci-walkthrough.py
"""
import io
import sys

path = sys.argv[1] if len(sys.argv) > 1 else "tools/ci-walkthrough.py"
s = io.open(path, encoding="utf-8").read()

if "def restore_effects" in s:
    print("already patched")
    raise SystemExit(0)

helpers = '''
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

'''

# The live replay, and the restart that followed it, move to the end of the
# run. In their place the still pass carries on with the checks that read the
# screen, starting with the Studio tab.
old_middle = '''    print("--- the same steps with the preview live ---")
    # The first recorded action is the tap on the Studio tab, so a fresh live
    # start on Home replays the same path. No dump runs on the live screen.
    start_app(still=False)
    time.sleep(2)
    replay_live(REC["marks"])
    measure_live_fps()

    print("--- back to a still preview for the rest ---")
    start_app(still=True)
    time.sleep(2)
    # The app comes back on the tab it was on, and the sheet keeps its place,
    # so the pill row may be off the sheet. The screen title is the proof.
    if find(text="Studio") is None:
        video_tap("studio", "the Studio tab")
        time.sleep(2)
    expect(text="Studio", label="the Studio screen title")
    print("on the Studio screen")
'''

new_middle = '''    print("--- put the effects back to the start state ---")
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
'''

# uiautomator keeps the old file when it cannot reach an idle screen, so a
# failed dump showed the previous screen and lied about where the app was.
old_dump = '''def dump():
    for _ in range(2):
        adb("shell uiautomator dump /sdcard/ui.xml")
        adb("pull /sdcard/ui.xml /tmp/ui.xml")
        try:
            return ET.parse("/tmp/ui.xml").getroot()
        except Exception:
            time.sleep(1)
    return ET.Element("hierarchy")
'''

new_dump = '''def dump():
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
'''

old_tap = '''def tap_scrolled(desc, tries=8):
    """Taps a control that may sit below the fold of the sheet."""
    for _ in range(tries):
        node = find(desc=desc)
        b = bounds_of(node) if node is not None else None
        if b and b[1] > 1080 and b[3] < 2360 and b[3] - b[1] > 10:
            tap_node(node, desc)
            return True
        scroll_sheet("up")
    fail("could not reach the control: " + desc)
'''

new_tap = '''# The sheet grows taller when a preset is saved, so a pill row that sat at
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
'''

# The sheet footer can be folded away, and one tap on the handle folds it as
# well as opening it. Try both, up to three times, before giving up.
old_footer = '''    if find(text="Save preset") is None:
        handle = find(desc="Sheet handle")
        if handle is not None:
            tap_node(handle, "Sheet handle")
            time.sleep(1.5)
    scroll_sheet("down", 3)
    if find(text="Save preset") is None:
        fail("the Save preset button is not on the sheet")
'''

new_footer = '''    for _ in range(3):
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
'''

# The name field opens with a default name ("Look 1"). Typing after it made
# "Look 1LOOK1", so the saved preset was never found by its name. Clear the
# field first, then type, then read it back.
old_name = '''    adb("shell input keyevent KEYCODE_MOVE_END")
    adb("shell input text LOOK1")
    time.sleep(1)
'''

new_name = '''    adb("shell input keyevent KEYCODE_MOVE_END")
    for _ in range(16):
        adb("shell input keyevent KEYCODE_DEL")
    adb("shell input text LOOK1")
    time.sleep(1)
    field = find(desc="Preset name")
    if field is None or field.get("text") != "LOOK1":
        fail("the preset name field does not read LOOK1")
    print("the preset name field reads LOOK1")
'''

pairs = [
    (old_middle, new_middle),
    (old_name, new_name),
    (old_dump, new_dump),
    (old_tap, new_tap),
    (old_footer, new_footer),
    ('EFFECT_LABELS = ("scanlines", "glow")\n',
     'EFFECT_LABELS = ("scanlines", "glow")\n' + helpers),
    ('    tap_desc("Show Effect")\n    time.sleep(1.5)\n',
     '    tap_desc("Show Effect")\n    time.sleep(1.5)\n    start_state = effect_state()\n    print("effects at start: " + describe(start_state))\n'),
    ('    effect("vignette", "Vignette On", "Vignette strength slider")\n    return taken\n',
     '    effect("vignette", "Vignette On", "Vignette strength slider")\n    print("effects at end: " + describe(effect_state()))\n    return taken, start_state\n'),
    ('    still_taken = style_steps()\n',
     '    still_taken, start_state = style_steps()\n'),
    # The live replay, last of all. It starts on Home and plays the recorded
    # taps back. Nothing after it may read the screen.
    ('''    live_wallpaper_check()
''',
     '''    live_wallpaper_check()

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
'''),
    ('    print("video: to the Studio")\n',
     '    print("video: to Home")\n    video_tap("home", "the Home tab")\n    time.sleep(1.5)\n    print("video: to the Studio")\n'),
    ('    go("Settings", marker_text="Performance")\n',
     '    go("Settings", marker_text="PERFORMANCE")\n'),
]

for old, new in pairs:
    if old not in s:
        print("MISSING anchor: " + old.strip()[:60])
        raise SystemExit(1)
    s = s.replace(old, new, 1)

io.open(path, "w", encoding="utf-8").write(s)
print("patched, lines: %d" % (s.count("\n") + 1))
