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
    return state


def describe(state):
    return ", ".join("%s %s" % (k.lower(), v.lower()) for k, v in state.items())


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

pairs = [
    (old_tap, new_tap),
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
