#!/usr/bin/env python3
"""P2 Library depth steps for the emulator walkthrough.

Creates a generated item, duplicates it, renames the copy, reorders two items,
deletes the generated item, turns the playlist on with the shortest interval
and proves two different art names, then sets the schedule to hour 21 through
the debug-only broadcast and reads the log line and the Home art name.
Every tap is found in the real view tree; no coordinate is written by hand.
"""

import os
import re
import time

from ci_screen import *          # noqa: F401,F403 - the shared driver


def start_still():
    """Starts the app in still mode, so the preview draws one frame."""
    adb("shell am force-stop " + PACKAGE)
    time.sleep(1)
    out = adb("shell am start -W -n " + ACTIVITY + " --ez still true")
    print(out.strip().splitlines()[-1] if out.strip() else "started")
    time.sleep(7)


def long_press(node, label):
    p = centre(node)
    if not p:
        fail("the control has no bounds: " + label)
    print("long press %s at %s" % (label, p))
    adb("shell input swipe %d %d %d %d 900" % (p[0], p[1], p[0], p[1]))
    time.sleep(1.8)


def library_top():
    """Scrolls the Library grid back to the top."""
    for _ in range(4):
        adb("shell input swipe 540 1000 540 1800 500")
        time.sleep(0.8)


def library_tile(name, tries=8):
    """Finds a Library tile, scrolling until it sits fully on the screen."""
    for _ in range(tries):
        node = find(desc=name)
        b = bounds_of(node) if node is not None else None
        if b and b[1] > 430 and b[3] < 2130 and b[3] - b[1] > 100:
            return node
        if b and b[1] < 430:
            # Too high: pull the content down.
            adb("shell input swipe 540 1100 540 1700 600")
        else:
            # Below the fold or not drawn: push the content up.
            adb("shell input swipe 540 1600 540 1100 600")
        time.sleep(1.4)
    fail("the Library tile is not on the screen: " + name)


def count_line():
    node = find(text="ITEMS", contains=True)
    return (node.get("text") or "") if node is not None else ""


def current_art():
    node = find(desc="Current art")
    return (node.get("text") or "") if node is not None else ""


def log_lines(pattern):
    out = adb("shell logcat -d -s AsciiWall:I")
    return [line.strip() for line in out.splitlines() if re.search(pattern, line)]


def wait_for_art(previous, seconds=40):
    """Waits until Home names an art item that is not `previous`."""
    end = time.time() + seconds
    while time.time() < end:
        now = current_art()
        if now and now != previous:
            return now
        time.sleep(1.5)
    return ""


def library_depth():
    print("=== P2 Library depth, preview still ===")
    start_still()
    go("Library", marker_desc="Show Art")
    library_top()
    before = count_line()
    print("library count before: " + before)
    if not before.endswith("ITEMS"):
        fail("the Library shows no item count")

    # ---- 1. create a generated item
    tap_desc("Add art")
    tap_node(expect(text="New art", label="the New art row"), "New art")
    library_tile("PATTERN 01")
    after = count_line()
    print("library count after create: " + after)
    if after == before:
        fail("the count did not grow after New art (%s -> %s)" % (before, after))
    shot(step("library-new-art"))

    # ---- 2. duplicate it; the copy sits right after it
    long_press(library_tile("PATTERN 01"), "PATTERN 01")
    tap_node(expect(text="Duplicate", label="Duplicate"), "Duplicate")
    library_tile("PATTERN 01 COPY")
    shot(step("library-duplicated"))

    # ---- 3. rename the copy
    long_press(library_tile("PATTERN 01 COPY"), "PATTERN 01 COPY")
    tap_node(expect(text="Rename", label="Rename"), "Rename")
    field = expect(desc="Art name", label="the art name field")
    tap_node(field, "Art name")
    adb("shell input keyevent KEYCODE_MOVE_END")
    for _ in range(24):
        adb("shell input keyevent KEYCODE_DEL")
    adb("shell input text RENAMED")
    time.sleep(1)
    field = find(desc="Art name")
    if field is None or field.get("text") != "RENAMED":
        fail("the art name field does not read RENAMED")
    adb("shell input keyevent KEYCODE_ESCAPE")
    time.sleep(1.2)
    tap_node(expect(text="Save name", label="Save name"), "Save name")
    library_tile("RENAMED")
    shot(step("library-renamed"))

    # ---- 4. reorder: move AFTER HOURS one place down, then check the grid
    library_top()
    tap_desc("Reorder")
    tap_desc("Move AFTER HOURS down")
    time.sleep(1)
    order = []
    for node in dump().iter("node"):
        text = (node.get("text") or "").strip()
        if re.match(r"^\d+\s{2,}\S", text):
            order.append(text)
    print("order in reorder mode: " + " | ".join(order))
    if not order or "HOODED" not in order[0]:
        fail("the first row is not HOODED after the move: %s" % order)
    shot(step("library-reorder"))
    tap_desc("Done")
    time.sleep(1.2)
    top = bounds_of(library_tile("HOODED"))
    below = bounds_of(library_tile("AFTER HOURS"))
    same_row = abs(top[1] - below[1]) <= 24
    before_below = top[1] < below[1] - 24 or (same_row and top[0] < below[0])
    if not before_below:
        fail("the grid does not show HOODED before AFTER HOURS: %s vs %s" % (top, below))
    print("grid order after Done: HOODED comes before AFTER HOURS (%s vs %s)" % (top, below))
    shot(step("library-reordered"))

    # ---- 5. delete the generated item, with the confirm step
    long_press(library_tile("PATTERN 01"), "PATTERN 01")
    tap_node(expect(text="Delete", label="Delete"), "Delete")
    shot(step("library-delete-confirm"))
    tap_desc("Confirm delete")
    time.sleep(1.5)
    if find(desc="PATTERN 01") is not None:
        fail("PATTERN 01 is still in the Library after the confirm")
    print("library count after delete: " + count_line())
    library_top()
    library_tile("RENAMED")
    shot(step("library-deleted"))

    # ---- 6. playlist on, every 15 s, shuffle
    go("Settings", marker_text="PERFORMANCE")
    tap_desc("Playlist")
    tap_desc("Playlist On")
    check_selected("Playlist On")
    tap_desc("Every 15 s")
    tap_desc("Mode Shuffle")
    check_selected("Mode Shuffle")
    tap_desc("Close")
    time.sleep(1)
    go("Home", marker_desc="Current art")
    first_name = current_art()
    if not first_name:
        fail("Home shows no art name")
    print("playlist: art before the first change: " + first_name)
    first = wait_for_art(first_name)
    if not first:
        fail("the playlist did not change the art within 40 s")
    shot(step("playlist-1"))
    second = wait_for_art(first)
    if not second:
        fail("the playlist did not change the art a second time within 40 s")
    shot(step("playlist-2"))
    print("playlist names: %s -> %s -> %s" % (first_name, first, second))
    if first == second:
        fail("both playlist pictures name the same art: " + first)
    lines = log_lines(r"playlist step=\d+ item=")
    if len(lines) < 2:
        fail("the wallpaper logged fewer than two playlist lines: %s" % lines)
    for line in lines[-2:]:
        print("playlist log: " + line.split("AsciiWall: ")[-1])

    # ---- playlist off again, then the schedule
    go("Settings", marker_text="PERFORMANCE")
    tap_desc("Playlist")
    tap_desc("Playlist Off")
    check_selected("Playlist Off")
    tap_desc("Close")
    time.sleep(0.8)
    tap_desc("Schedule")
    tap_desc("Schedule On")
    check_selected("Schedule On")
    tap_desc("Close")
    time.sleep(0.8)
    out = adb("shell am broadcast -a com.ash.asciiwall.DEBUG_HOUR --ei hour 21")
    print("debug hour broadcast: " + " ".join(out.split())[:160])
    time.sleep(2.5)
    sched = log_lines(r"schedule hour=21 item=")
    if not sched:
        fail("no schedule line for hour 21 in logcat")
    print("schedule log: " + sched[-1].split("AsciiWall: ")[-1])
    go("Home", marker_desc="Current art")
    time.sleep(1.5)
    night = current_art()
    print("schedule: Home art at hour 21 is " + night)
    if night != "NIGHT SHIFT":
        fail("Home art at hour 21 is %s, not NIGHT SHIFT" % night)
    shot(step("schedule-21"))
    print("library depth done")
