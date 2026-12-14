#!/usr/bin/env python3
"""Patches the restored walkthrough, so the sheet scrolls both ways.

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

# The old tap_scrolled only ever scrolled one way, so a control that sat above
# the open group could never be reached.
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

new_tap = '''def tap_scrolled(desc, tries=8):
    """Taps a control that may sit above or below the open group."""
    last = "up"
    for i in range(tries):
        node = find(desc=desc)
        b = bounds_of(node) if node is not None else None
        if b and b[1] > 1080 and b[3] < 2360 and b[3] - b[1] > 10:
            tap_node(node, desc)
            return True
        if b and b[3] <= 1080:
            last = "down"
        elif b is None:
            # Not on the screen at all: try one way, then the other.
            last = "up" if i % 2 == 0 else "down"
        else:
            last = "up"
        scroll_sheet(last)
    fail("could not reach the control: " + desc)
'''

# The nav bar always shows the word "Studio", so the title text proved nothing.
# The pill row of the open sheet is the real proof that Studio is showing.
old_tab = '''    if find(text="Studio") is None:
        video_tap("studio", "the Studio tab")
        time.sleep(2)
    expect(text="Studio", label="the Studio screen title")
'''

new_tab = '''    for _ in range(4):
        if find(desc="Show Style") is not None:
            break
        # A sleeping screen eats the first tap.
        adb("shell input keyevent KEYCODE_WAKEUP")
        time.sleep(0.5)
        node = find(desc="Studio")
        if node is not None:
            tap_node(node, "the Studio tab")
        else:
            video_tap("studio", "the Studio tab")
        time.sleep(3)
    if find(desc="Show Style") is None:
        # The sheet may be folded, so the pill row is below the fold.
        handle = find(desc="Sheet handle")
        if handle is not None:
            tap_node(handle, "Sheet handle")
            time.sleep(2)
        scroll_sheet("down", 2)
    expect(desc="Show Style", label="the Studio pill row")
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
    for _ in range(6):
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

pairs = [
    (old_dump, new_dump),
    (old_tap, new_tap),
    (old_tab, new_tab),
    (old_footer, new_footer),
    ('EFFECT_LABELS = ("scanlines", "glow")\n',
     'EFFECT_LABELS = ("scanlines", "glow")\n' + helpers),
    ('    tap_desc("Show Effect")\n    time.sleep(1.5)\n',
     '    tap_desc("Show Effect")\n    time.sleep(1.5)\n    start_state = effect_state()\n    print("effects at start: " + describe(start_state))\n'),
    ('    effect("vignette", "Vignette On", "Vignette strength slider")\n    return taken\n',
     '    effect("vignette", "Vignette On", "Vignette strength slider")\n    print("effects at end: " + describe(effect_state()))\n    return taken, start_state\n'),
    ('    still_taken = style_steps()\n',
     '    still_taken, start_state = style_steps()\n'),
    ('    print("--- the same steps with the preview live ---")\n',
     '    print("--- put the effects back to the start state ---")\n    restore_effects(start_state)\n    print("effects before the live replay: " + describe(effect_state()))\n\n    print("--- the same steps with the preview live ---")\n'),
]

for old, new in pairs:
    if old not in s:
        print("MISSING anchor: " + old.strip()[:60])
        raise SystemExit(1)
    s = s.replace(old, new, 1)

io.open(path, "w", encoding="utf-8").write(s)
print("patched, lines: %d" % (s.count("\n") + 1))
