#!/usr/bin/env python3
"""Adds the effect-state reset to the walkthrough, so the live replay starts
where the still pass started."""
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

pairs = [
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
        print("MISSING anchor: " + old.strip()[:50])
        raise SystemExit(1)
    s = s.replace(old, new, 1)

io.open(path, "w", encoding="utf-8").write(s)
print("patched, lines: %d" % (s.count("\n") + 1))
