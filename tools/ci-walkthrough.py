#!/usr/bin/env python3
"""Walks the app on the emulator and saves a picture of each step.

The adb driver, the screen reads, the taps and the step pictures live in
tools/ci_screen.py. This file holds the app's own flow: Home, Library, the
Studio style steps, the preset, the wallpaper and the video.

Usage: python3 tools/ci-walkthrough.py <output-dir>
"""

import os
import re
import subprocess
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from ci_screen import *          # noqa: F401,F403 - the shared driver
from ci_library import library_depth   # P2: the Library depth steps
from ci_motion import motion_depth     # P3: motion engine and performance
from ci_p4 import p4_onboarding, p4_still_steps, p4_after_wallpaper  # P4
from ci_stress import stress_check     # P5 big-file stress


def preview_diff(before, after, label, live=False):
    """Compares the preview area of two pictures and fails when it is the same.
    A vignette must darken the ring and leave the middle alone."""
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
    launch_app(still=still)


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


def dump_once():
    """One try, no retry, so a screen that never goes idle cannot cost three
    timeouts."""
    return dump_ui(1)


def tap_confirm(label, seconds=24):
    """Waits for the confirm button of a wallpaper screen and taps it. The
    button is the proof that a wallpaper screen is in front."""
    end = time.time() + seconds
    while time.time() < end:
        for node in dump_once().iter("node"):
            words = ((node.get("text") or "") + " " + (node.get("content-desc") or "")).lower()
            b = bounds_of(node)
            if node.get("package") != PACKAGE and "set" in words and "wallpaper" in words and b and b[3] - b[1] > 10:
                print("wallpaper: the confirm button is on " + label)
                tap_node(node, "Set wallpaper")
                return True
        time.sleep(1.0)
    return False


def live_wallpaper_check():
    """Shows our live wallpaper, taps its confirm button, then reads the style
    the service really applied. The confirm button proves the screen, not
    `dumpsys window`: on this emulator that command outran its limit and
    printed nothing, so the run moved on while a picker was open. Only the
    chooser comes up here, and its one row is drawn under the action bar.
    """
    print("wallpaper: asking the system to show the live wallpaper")
    intent = "shell am start -a android.service.wallpaper.CHANGE_LIVE_WALLPAPER "
    extra = "--es android.service.wallpaper.extra.LIVE_WALLPAPER_COMPONENT " + WALLPAPER
    tries = [
        ("the picker for our service", intent + extra),
        ("the live picker screen",
         "shell am start -n com.android.wallpaper.livepicker/.LiveWallpaperPreview "
         "-a android.service.wallpaper.CHANGE_LIVE_WALLPAPER " + extra),
        ("the live wallpaper chooser",
         "shell am start -a android.service.wallpaper.LIVE_WALLPAPER_CHOOSER"),
    ]

    done = False
    # First: the app's own button. On API 35 the bare intent from the shell
    # does not always draw the picker, but the app's button does.
    print("wallpaper: opening the picker from the app's own button")
    ensure_app(still=True)
    go("Home", marker_text="Set as wallpaper")
    node = find(text="Set as wallpaper")
    if node is not None:
        tap_node(node, "Set as wallpaper")
        done = tap_confirm("the app's own button")
    else:
        print("wallpaper: the app has no Set as wallpaper button")

    for name, cmd in tries:
        if done:
            break
        print("wallpaper: opening " + name)
        print("wallpaper: am said: " + " ".join(adb(cmd).split())[:160])
        if tap_confirm(name):
            done = True
            break
        shot("wallpaper-%s.png" % name.replace(" ", "-"))
        print("wallpaper: no confirm button on " + name)

    if not done:
        # The picker, not the app, may hold the screen now. Say who answers the
        # intent and what the screen holds, then bring the app back.
        print("wallpaper: handler: " + " ".join(adb(
            "shell cmd package resolve-activity --brief -a "
            "android.service.wallpaper.CHANGE_LIVE_WALLPAPER | tail -1").split()))
        print("wallpaper: picker packages: " + " ".join(
            adb("shell pm list packages | grep -i wallpaper").split()))
        texts = [n.get("text") + " " + n.get("bounds") for n in dump_once().iter("node")
                 if (n.get("text") or "").strip()]
        print("wallpaper: texts on the screen: " + " | ".join(texts[:8]))
        for _ in range(3):
            if any(n.get("content-desc") == "Home" for n in dump_once().iter("node")):
                break
            adb("shell input keyevent 4")
            time.sleep(2)
        ensure_app(still=True)

    # Some builds then ask where the wallpaper goes, in a small menu
    # ("Home screen" or "Home screen and lock screen"). Pick the option.
    if done:
        picked = None
        end = time.time() + 8
        while time.time() < end:
            picked = None
            for node in dump_once().iter("node"):
                text = (node.get("text") or "").strip()
                if text in ("Home screen and lock screen", "Home screen"):
                    picked = node
                    break
            if picked is not None:
                break
            time.sleep(0.8)
        for _ in range(3):
            if picked is None:
                break
            tap_node(picked, "wallpaper destination")
            time.sleep(0.5)
            picked = None
            for node in dump_once().iter("node"):
                text = (node.get("text") or "").strip()
                if text in ("Home screen and lock screen", "Home screen"):
                    picked = node
                    break
    # A numbered picture, last of all: the run keeps its 39 steps and this
    # picture shows what the picker looked like.
    shot(step("wallpaper"))
    log = ""
    tail = []
    for _ in range(15):
        log = logcat_tag(600)
        tail = [line for line in log.splitlines() if "applied" in line][-3:]
        if tail:
            break
        time.sleep(2)

    print("wallpaper: dumpsys wallpaper: " + " ".join(
        adb("shell dumpsys wallpaper | grep -i asciiwall | head -3").split())[:240])
    with open(os.path.join(SHOTS["dir"], "wallpaper-log.txt"), "w") as f:
        f.write(log)
    # The checks after the walkthrough grep the full log for the style, and it
    # is only written now, so keep that copy current too.
    with open(os.path.join(SHOTS["dir"], "logcat.txt"), "w") as f:
        f.write(adb("shell logcat -d"))
    if tail:
        for line in tail:
            print("wallpaper log: " + line.strip())
    else:
        print("WARNING: the wallpaper service logged no applied style")

    # Bring the app to the front by starting it, with no force-stop: stopping
    # the app that owns the live wallpaper can drop the wallpaper service.
    for _ in range(3):
        if any((n.get("content-desc") or "") in ("Show Style", "Current art")
               for n in dump_once().iter("node")):
            break
        adb("shell am start -n " + ACTIVITY + " --ez still true")
        wait_app(still=True, timeout=10)
    here = any((n.get("content-desc") or "") in ("Show Style", "Current art")
               for n in dump_once().iter("node"))
    if not here:
        print("wallpaper: the app is not in front after starting it")
        ensure_app(still=True)
    return bool(tail)


def style_steps():
    """Fit, the five glyph sets and the three effects. The taps are recorded
    while this runs, so the same steps can be played back on a live screen.
    Returns the list of (label, picture) pairs, in order."""
    taken = []

    def change(label, action, name):
        action()
        time.sleep(0.3)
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
    start_state = effect_state()
    print("effects at start: " + describe(start_state))
    # Scanlines and glow are on by default, so both go off first: every effect
    # after the baseline is then a real change.
    tap_switch("Scanlines Off")
    remember("scan", "Scanlines Off")
    tap_switch("Glow Off")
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
            time.sleep(0.8)
        else:
            adb("shell input swipe %d %d %d %d %d" % (
                action[1], action[2], action[3], action[4], action[5]))
            time.sleep(1.2)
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
    log = logcat_tag(2000)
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


def walk_steps(out):
    """The main part: onboarding, Home, Library, Studio style, preset, sheet,
    settings, live replay, fps check and the screen video."""
    # ---- P4 onboarding: first launch shows the three intro pages.
    p4_onboarding()

    # ---- Home. A fresh phone shows the empty state first.
    STEP["name"] = "home"
    start_app(still=True)
    sample = find(text="Start with a sample")
    if sample is not None:
        print("first launch: choosing a sample")
        tap_node(sample, "Start with a sample")
        wait_for(desc="Current art", timeout=15)
    else:
        print("art is already chosen")
    shot(step("home"))

    # ---- Library
    go("Library", marker_desc="Show Art")
    shot(step("library"))

    # ---- Long press on a built-in sample: Duplicate and Set only.
    cell = expect(desc="Art: AFTER HOURS", label="the built-in sample tile")
    p = centre(cell)
    print("long press on the built-in sample %s" % (p,))
    adb("shell input swipe %d %d %d %d 900" % (p[0], p[1], p[0], p[1]))
    expect(text="Duplicate", label="the built-in long-press sheet")
    shot(step("sheet-builtin"))
    # The accent Close button keeps the app in front. Back would close the app.
    tap_expect("Close", then_desc="Show Art", label="Close")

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
        time.sleep(0.4)
    scroll_sheet("down", 3)
    if find(text="Save preset") is None and find(desc="Save preset") is None:
        fail("the Save preset button is not on the sheet")
    tap_expect("Save preset", then_desc="Preset name", label="Save preset")
    field = expect(desc="Preset name")
    tap_node(field, "Preset name")
    adb("shell input keyevent KEYCODE_MOVE_END")
    for _ in range(16):
        adb("shell input keyevent KEYCODE_DEL")
    adb("shell input text LOOK1")
    for _ in range(10):
        field = find(desc="Preset name")
        if field is not None and field.get("text") == "LOOK1":
            break
        time.sleep(0.3)
    if field is None or field.get("text") != "LOOK1":
        fail("the preset name field does not read LOOK1")
    print("the preset name field reads LOOK1")
    shot(step("name-preset"))
    # Put the keyboard away first: it used to cover the Save button.
    adb("shell input keyevent KEYCODE_ESCAPE")
    save = expect(desc="Confirm save preset", label="the Save button")
    tap_node(save, "Confirm save preset")
    if not wait_absent(desc="Preset name", timeout=15):
        fail("the save sheet is still open after Save")
    print("the save sheet closed")

    # Bring the Style group and its Fit row into view after the save sheet.
    if find(desc="Show Style") is None:
        scroll_sheet("up")
    tap_scrolled("Show Style")
    time.sleep(0.4)
    scroll_sheet("up")

    # Read the Fit cell the preset keeps, so the next step moves away from
    # it and the applied preset can be checked by name as well as by pixels.
    preset_fit = None
    root = dump()
    for fit_name in ("FILL", "FIT", "TOP"):
        cell = find_in(root, desc="Fit " + fit_name)
        if cell is not None and cell.get("selected") == "true":
            preset_fit = "Fit " + fit_name
    if preset_fit is None:
        fail("no Fit cell shows as chosen after the preset is saved")
    print("the preset keeps " + preset_fit)
    away_fit = "Fit FIT" if preset_fit == "Fit FILL" else "Fit FILL"

    # Move the look away from the preset, so applying it must change pixels.
    # A tap can be lost on the emulator ("Input event injection failed"), so
    # the chosen cell is checked and the tap is sent again when it did not take.
    moved = False
    for attempt in range(5):
        tap_scrolled(away_fit)
        for _ in range(4):
            cell = find(desc=away_fit)
            if cell is not None and cell.get("selected") == "true":
                moved = True
                break
            time.sleep(0.4)
        if moved:
            break
        print("the tap on %s did not take, trying again" % away_fit)
        time.sleep(0.4)
    if not moved:
        fail("the control did not take the tap: " + away_fit)
    print("selected: " + away_fit)
    changed = shot(step("fit-away-from-preset"))

    go("Library", marker_desc="Show Art")
    tap_expect("Show Presets", then_desc="LOOK1", label="Show Presets")
    shot(step("library-presets"))
    applied = None
    for attempt in range(5):
        go("Library", marker_desc="Show Art")
        if find(desc="LOOK1") is None:
            tap_expect("Show Presets", then_desc="LOOK1", label="Show Presets")
        tap_node(expect(desc="LOOK1", label="the saved preset"), "LOOK1")
        go("Studio", marker_desc="Show Style")
        cell = None
        for _ in range(8):
            cell = find(desc=preset_fit)
            if cell is not None and cell.get("selected") == "true":
                break
            time.sleep(0.5)
        if cell is not None and cell.get("selected") == "true":
            applied = shot(step("preset-applied"))
            break
        print("the tap on LOOK1 did not apply the preset, trying again")
        time.sleep(0.5)
    if applied is None:
        fail("the saved preset did not put " + preset_fit + " back")
    preview_diff(changed, applied, "applying the saved preset")

    # ---- Undo and redo, with the label of what moved. A tap can be lost on
    # the emulator, so the label proves the tap and the tap is sent again.
    label = None
    for attempt in range(5):
        undo = expect(desc="Undo")
        if undo.get("enabled") != "true":
            fail("Undo is not enabled after a style change")
        tap_node(undo, "Undo")
        label = None
        for _ in range(6):
            label = find(text="UNDO", contains=True)
            if label is not None:
                break
            time.sleep(0.4)
        if label is not None:
            break
        print("the Undo tap did not take, trying again")
        time.sleep(0.4)
    if label is None:
        fail("no undo label next to the buttons")
    print("undo label: " + label.get("text", ""))
    shot(step("undo"))
    label = None
    for attempt in range(5):
        redo = expect(desc="Redo")
        if redo.get("enabled") != "true":
            fail("Redo is not enabled after an undo")
        tap_node(redo, "Redo")
        label = None
        for _ in range(6):
            label = find(text="REDO", contains=True)
            if label is not None:
                break
            time.sleep(0.4)
        if label is not None:
            break
        print("the Redo tap did not take, trying again")
        time.sleep(0.4)
    if label is None:
        fail("no redo label next to the buttons")
    print("redo label: " + label.get("text", ""))
    shot(step("redo"))

    # ---- Fold the sheet down and open it again with the handle.
    before = caption_top()
    tap_expect("Sheet handle", label="Sheet handle")
    after = None
    for _ in range(10):
        after = caption_top()
        if before is not None and after is not None and after > before:
            break
        time.sleep(0.4)
    if before is None or after is None:
        fail("the preview caption was not found")
    if after <= before:
        fail("the preview did not grow when the sheet folded (caption %s -> %s)" % (before, after))
    print("preview caption moved from y=%d to y=%d when folded" % (before, after))
    shot(step("sheet-collapsed"))
    tap_expect("Sheet handle", label="Sheet handle")
    back = None
    for _ in range(10):
        back = caption_top()
        if back is not None and back < after:
            break
        time.sleep(0.4)
    if back is None or back >= after:
        fail("the preview did not shrink when the sheet opened again")
    print("preview caption moved back to y=%d" % back)
    shot(step("sheet-expanded"))

    # ---- Settings chevrons
    go("Settings", marker_text="PERFORMANCE")
    shot(step("settings"))

    # The wallpaper line runs last of all, after home-after, so a picker that
    # refuses cannot take the live steps, the fps line or the video with it.

    # Leave Studio with the sheet open at its top, so the live replay starts
    # where the still pass did.
    print("--- open the sheet at its top for the live replay ---")
    go("Studio", marker_desc="Show Style")
    scroll_sheet("down", 3)

    # ---- Now the preview moves: the same style taps are played back with the
    # preview live, and the pixels are checked after each one.
    print("--- the same steps with the preview live ---")
    start_app(still=False)
    time.sleep(1.0)
    # No dump may run here, so Home is reached with a tap on its tab.
    video_tap("home", "the Home tab")
    time.sleep(2)
    replay_live(REC["marks"])
    measure_live_fps()

    # ---- Home again, live. The clip shows the effects changing and the
    # sheet folding, so both are in the video.
    start_app(still=False)
    time.sleep(2.0)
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


def depth_steps(fresh):
    """The second part: P2 Library depth, P3 motion, P4 share/pill/reduce
    motion, the wallpaper line and the Home wallpaper pill. With `fresh` it
    starts its own app state and checks onboarding first; otherwise it follows
    the walk part in the same app on the single-emulator workflow."""
    if fresh:
        p4_onboarding()
        STEP["name"] = "home"
        start_app(still=True)
        sample = find(text="Start with a sample")
        if sample is not None:
            print("first launch: choosing a sample")
            tap_node(sample, "Start with a sample")
            wait_for(desc="Current art", timeout=15)
        else:
            print("art is already chosen")
        STEP["n"] = 38

    # ---- P2 Library depth: create, duplicate, rename, reorder, delete, the
    # playlist and the schedule. All of it runs still, before the wallpaper.
    library_depth()

    # ---- P3 Motion engine and performance: still measurement, clips, battery
    # saver. It leaves the app still on Home for the wallpaper step.
    motion_depth()

    # ---- P4: share sheet, copy text, share chooser, wallpaper pill state and
    # reduce motion. Starts still on Home (motion_depth leaves it there).
    p4_still_steps()

    # ---- P5 big-file stress: a 3000x3000 PNG and a 6 s GIF through the
    # real share path, polled, then the app is left still on Home.
    stress_check()
    print("walkthrough done, %d steps" % STEP["n"])

    # ---- The wallpaper line, last of all and not fatal here. The style can
    # only be applied on this image from the picker that opens here, so a
    # refusal is reported; the wallpaper job checks the same line on API 30.
    # Everything above is already done, and this step only reports what it saw.
    print("--- the wallpaper line: reported, not fatal on this image ---")
    proven = live_wallpaper_check()
    if proven:
        print("wallpaper proven on this device")
    else:
        print("WARNING: wallpaper not proven on API 35 (see the wallpaper job)")
    p4_after_wallpaper(proven)


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "ci-output"
    part = sys.argv[2] if len(sys.argv) > 2 else os.environ.get("CI_PART", "all")
    os.makedirs(out, exist_ok=True)
    SHOTS["dir"] = out

    if part == "walk":
        walk_steps(out)
        print("walk part done, %d steps" % STEP["n"])
    elif part == "depth":
        depth_steps(fresh=True)
    else:
        walk_steps(out)
        depth_steps(fresh=False)


if __name__ == "__main__":
    main()
