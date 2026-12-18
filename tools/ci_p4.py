#!/usr/bin/env python3
"""P4 emulator steps: onboarding, share, copy text, wallpaper pill and reduce
motion. No soft passes: every check reads the real view tree or the logcat.

The step numbers are explicit so the existing steps 1-56 keep their pictures
and names, and the new P4 pictures are 57 and up.
"""

import os
import time

from ci_screen import *          # noqa: F401,F403 - the shared driver
from ci_motion import preview_share, start_live, start_still, log_lines, wait_for_log
from ci_library import settings_row


def _shot_n(number, name):
    return "step%d-%s.png" % (number, name)


def _log_count(pattern):
    return len(log_lines(pattern))


def _wait_log_new(pattern, before, seconds=10):
    end = time.time() + seconds
    while time.time() < end:
        lines = log_lines(pattern)
        if len(lines) > before:
            return lines[-1]
        time.sleep(1.0)
    return None


def _tap_recorded(key, label):
    p = VIDEO.get(key)
    if p is None:
        fail("no recorded point for " + label)
    print("tap %s at %s" % (label, p))
    adb("shell input tap %d %d" % p)


def _focus():
    out = adb("shell \"dumpsys window 2>/dev/null | grep -E 'mCurrentFocus' | head -1; dumpsys activity activities 2>/dev/null | grep -E 'ResumedActivity' | head -1\"")
    print("current focus: " + " ".join(out.split())[:180])
    return out


def _relaunch_still():
    launch_app(still=True)


def p4_onboarding():
    print("=== P4 onboarding: first launch shows three pages ===")
    adb("shell am force-stop " + PACKAGE)
    time.sleep(0.3)
    adb("shell logcat -c")
    out = adb("shell am start -n " + ACTIVITY + " --ez still true")
    print(out.strip().splitlines()[-1] if out.strip() else "started")

    expect(text="Your photos, as live ASCII art.", label="onboarding page 1", timeout=30)
    expect(desc="Next onboarding page", label="Next on page 1")
    expect(desc="Skip intro", label="Skip on page 1")
    shot(_shot_n(57, "onboarding-1"))
    if not wait_for_log(r"onboard page=1", 6):
        fail("no onboard page=1 line in logcat")

    tap_desc("Next onboarding page")
    expect(text="Studio: fit, colour, glyphs, effects, motion.", label="onboarding page 2")
    expect(desc="Next onboarding page", label="Next on page 2")
    expect(desc="Skip intro", label="Skip on page 2")
    shot(_shot_n(58, "onboarding-2"))
    if not wait_for_log(r"onboard page=2", 6):
        fail("no onboard page=2 line in logcat")

    tap_desc("Next onboarding page")
    expect(text="Set it as your live wallpaper. It runs on your home and lock screen.",
           label="onboarding page 3")
    expect(desc="Start onboarding", label="Start on page 3")
    if find(desc="Skip intro") is not None and find(desc="Skip intro").get("visible-to-user") == "true":
        fail("Skip is still visible on page 3")
    shot(_shot_n(59, "onboarding-3"))
    if not wait_for_log(r"onboard page=3", 6):
        fail("no onboard page=3 line in logcat")

    tap_desc("Start onboarding")
    expect(desc="Current art", label="Home after Start")
    if not wait_for_log(r"onboard done", 6):
        fail("no onboard done line in logcat")
    print("onboarding finished on Home")

    # Second launch must not show the intro again.
    _relaunch_still()
    if find(desc="Next onboarding page") is not None:
        fail("onboarding showed again on the second launch")
    if find(text="Your photos, as live ASCII art.") is not None:
        fail("the onboarding title showed again on the second launch")
    print("second launch: no onboarding")


def _reach_home():
    if find(desc="Current art") is not None:
        return
    go("Home", marker_desc="Current art")


def p4_still_steps():
    print("=== P4 share sheet, wallpaper pill and reduce motion, preview still ===")
    _reach_home()

    # Home wallpaper state before the wallpaper is set: no pill, primary button.
    if find(desc="Wallpaper active") is not None:
        fail("the Wallpaper active pill shows before the wallpaper is set")
    if find(text="Wallpaper active") is not None:
        fail("the Wallpaper active text shows before the wallpaper is set")
    if find(text="Set as wallpaper") is None:
        fail("Home has no Set as wallpaper button")
    shot(_shot_n(63, "home-wallpaper-pill"))

    # ---- Share sheet
    tap_desc("Share art")
    expect(text="Share image", label="Share image button")
    expect(text="Copy ASCII text", label="Copy ASCII text button")
    expect(desc="Share preview of", contains=True, label="share preview thumbnail")
    shot(_shot_n(60, "share-sheet"))

    # ---- Copy ASCII text
    before = _log_count(r"copied text rows=\d+")
    tap_desc("Copy ASCII text")
    shot(_shot_n(61, "copy-text"))
    line = _wait_log_new(r"copied text rows=\d+", before, 8)
    if line is None:
        fail("no 'copied text rows=' line in logcat")
    print("copy text log: " + line.split("AsciiWall: ")[-1])

    # ---- Share image opens the system chooser
    before = _log_count(r"export png 1080x1920 bytes=\d+")
    tap_desc("Share image")
    line = _wait_log_new(r"export png 1080x1920 bytes=\d+", before, 25)
    if line is None:
        fail("no 'export png 1080x1920 bytes=' line in logcat")
    print("export log: " + line.split("AsciiWall: ")[-1])
    focus = ""
    for _ in range(20):
        focus = _focus()
        if any(k in focus.lower() for k in ("chooser", "resolver", "intent")):
            break
        time.sleep(0.5)
    if not any(k in focus.lower() for k in ("chooser", "resolver", "intent")):
        fail("the system chooser did not open after Share image: " + focus.strip())
    shot(_shot_n(62, "share-chooser"))
    adb("shell input keyevent 4")
    close = wait_for(desc="Close", timeout=8)
    if close is not None:
        tap_node(close, "Close")
    if wait_for(text="Set as wallpaper", timeout=10) is None:
        _relaunch_still()
        _reach_home()
    print("returned to Home after the chooser")

    # ---- Reduce motion on in Settings
    go("Settings", marker_text="PERFORMANCE")
    row = settings_row("Reduce motion")
    if row.get("selected") == "true":
        fail("Reduce motion is already on before the test")
    before = _log_count(r"reduce motion on")
    tap_node(row, "Reduce motion")
    line = _wait_log_new(r"reduce motion on", before, 8)
    if line is None:
        fail("no 'reduce motion on' line in logcat")
    print("reduce motion log: " + line.split("AsciiWall: ")[-1])
    row = settings_row("Reduce motion")
    if row.get("selected") != "true":
        fail("Reduce motion did not turn on")
    shot(_shot_n(64, "reduce-motion-on"))

    # ---- While it is on, the live Studio preview stays on the same pixels.
    start_live()
    _tap_recorded("m_studio", "the Studio tab")
    # The preview is frozen, so the view tree can be read to wait for Studio.
    expect(desc="Show Style", label="Studio with Reduce motion on", timeout=20)
    a = shot("p4-reduce-motion-on-a.png")
    time.sleep(0.4)
    b = shot("p4-reduce-motion-on-b.png")
    share = preview_share(a, b)
    print("reduce motion preview diff %.4f (need < 0.002)" % share)
    if share >= 0.002:
        fail("reduce motion did not freeze the preview: diff %.4f" % share)

    # ---- Switch it back off in Settings (the Studio preview stops when we leave).
    _tap_recorded("m_settings", "the Settings tab")
    expect(desc="Reduce motion", label="Reduce motion row", timeout=15)
    row = settings_row("Reduce motion")
    before = _log_count(r"reduce motion off")
    tap_node(row, "Reduce motion")
    line = _wait_log_new(r"reduce motion off", before, 8)
    if line is None:
        fail("no new 'reduce motion off' line in logcat")
    print("reduce motion log: " + line.split("AsciiWall: ")[-1])
    row = settings_row("Reduce motion")
    if row.get("selected") == "true":
        fail("Reduce motion did not turn off")
    shot(_shot_n(65, "reduce-motion-off"))

    # Leave a still app for the wallpaper line at the end of the walkthrough.
    start_still()
    print("P4 still steps done")


def p4_after_wallpaper(proven):
    if not proven:
        print("wallpaper active pill check skipped: the wallpaper was not proven on this image")
        return
    if find(desc="Current art") is None:
        # Bring the app to the front without a force-stop: stopping the app
        # that owns the live wallpaper can drop the wallpaper service.
        adb("shell am start -n " + ACTIVITY + " --ez still true")
        wait_app(still=True, timeout=30)
    go("Home", marker_desc="Current art")
    node = wait_for(desc="Wallpaper active", timeout=12)
    if node is None:
        node = wait_for(text="Wallpaper active", timeout=5)
    if node is None:
        print("pill check: bringing the app to the front again")
        adb("shell am start -n " + ACTIVITY + " --ez still true")
        wait_app(still=True, timeout=30)
        go("Home", marker_desc="Current art")
        node = wait_for(desc="Wallpaper active", timeout=12)
        if node is None:
            node = wait_for(text="Wallpaper active", timeout=5)
    if node is None:
        print("pill check log: " + " ".join(
            log_lines("wallpaper status")[-3:]).strip()[:240])
        d = adb("shell dumpsys wallpaper | grep -i asciiwall | head -3")
        print("pill check dumpsys: " + " ".join(d.split())[:240])
        fail("the wallpaper was proven but Home shows no Wallpaper active pill")
    print("Home shows the Wallpaper active pill")
    shot(_shot_n(66, "wallpaper-active-pill"))
