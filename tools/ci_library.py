#!/usr/bin/env python3
"""P2 Library depth steps for the emulator walkthrough.

Creates a generated item, duplicates it, renames the copy, reorders two items,
deletes the generated item, duplicates a built-in sample and proves the copy
sheet says COPY with Rename and Delete, chooses a sample already in the
Library and proves every grid name is unique, turns the playlist on with the
shortest interval and proves two different art names, then sets the schedule
to hour 21 through the debug-only broadcast and reads the log line and the
Home art name. Every tap is found in the real view tree; no coordinate is
written by hand.
"""

import os
import re
import time

from ci_screen import *          # noqa: F401,F403 - the shared driver


def start_still():
    """Starts the app in still mode, so the preview draws one frame."""
    launch_app(still=True)


def long_press(node, label):
    p = centre(node)
    if not p:
        fail("the control has no bounds: " + label)
    print("long press %s at %s" % (label, p))
    adb("shell input swipe %d %d %d %d 900" % (p[0], p[1], p[0], p[1]))
    time.sleep(0.5)


def library_top():
    """Scrolls the Library grid back to the top."""
    for _ in range(4):
        adb("shell input swipe 540 1000 540 1800 500")
        time.sleep(0.4)


def library_tile(name, tries=8):
    """Finds a Library tile, scrolling until it sits fully on the screen."""
    for _ in range(tries):
        node = find(desc="Art: " + name) or find(desc=name)
        b = bounds_of(node) if node is not None else None
        if b and b[1] > 430 and b[3] < 2130 and b[3] - b[1] > 100:
            return node
        if b and b[1] < 430:
            # Too high: pull the content down.
            adb("shell input swipe 540 1100 540 1700 600")
        else:
            # Below the fold or not drawn: push the content up.
            adb("shell input swipe 540 1600 540 1100 600")
        time.sleep(0.8)
    fail("the Library tile is not on the screen: " + name)


def count_line():
    node = find(text="ITEMS", contains=True)
    return (node.get("text") or "") if node is not None else ""


def current_art():
    node = find(desc="Current art")
    return (node.get("text") or "") if node is not None else ""


def log_lines(pattern):
    # No -t limit: an earlier step line can scroll out of the last 800 lines.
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


def sheet_texts(title):
    """The texts on screen, plus the subtitle directly under the sheet title."""
    root = dump()
    nodes = list(root.iter("node"))
    close = next((n for n in nodes if n.get("content-desc") == "Close"), None)
    if close is None:
        fail("the open sheet has no Close button")
    cb = bounds_of(close)
    texts = [t for t in ((n.get("text") or "").strip() for n in nodes) if t]
    # The sheet title sits on the Close button row, so match it by that row.
    head = None
    mid = (cb[1] + cb[3]) // 2
    for n in nodes:
        b = bounds_of(n)
        if (n.get("text") or "").strip() != title or not b:
            continue
        # The sheet title is centred on the Close button row; the sheet is
        # drawn last, so take the last match if a tile sits at the same height.
        if abs((b[1] + b[3]) // 2 - mid) <= 30:
            head = b
    if head is None:
        fail("the sheet title is not on screen: " + title)
    # The subtitle is the first text line under that title.
    subtitle = ""
    top = None
    for n in nodes:
        t = (n.get("text") or "").strip()
        b = bounds_of(n)
        if t and b and head[3] - 5 <= b[1] <= head[3] + 140:
            if top is None or b[1] < top:
                top = b[1]
                subtitle = t
    return texts, subtitle


def tap_menu_row(label, hint):
    """Taps a sheet menu row whose clickable parent holds both label and hint."""
    root = dump()
    parent = {}
    for p in root.iter("node"):
        for c in p:
            parent[c] = p
    for n in root.iter("node"):
        if (n.get("text") or "") != label:
            continue
        row = parent.get(n)
        while row is not None and row.get("clickable") != "true":
            row = parent.get(row)
        if row is None:
            continue
        texts = [(c.get("text") or "") for c in row.iter("node")]
        if hint in texts:
            tap_node(row, "%s %s" % (label, hint))
            return
    fail("no menu row for %s with hint %s" % (label, hint))


def library_tile_names():
    """The names of the visible Library tiles: wide clickable grid cards."""
    names = []
    for n in dump().iter("node"):
        if n.get("clickable") != "true":
            continue
        d = (n.get("content-desc") or "").strip()
        if d.startswith("Art: "):
            d = d[len("Art: "):]
        b = bounds_of(n)
        if d and b and b[2] - b[0] >= 300 and b[3] - b[1] >= 200:
            names.append(d)
    return names


def settings_row(desc, tries=8):
    """Finds a Settings row, scrolling the Settings page until it is on screen."""
    for _ in range(tries):
        node = find(desc=desc)
        b = bounds_of(node) if node is not None else None
        if b and b[1] > 260 and b[3] < 2120:
            return node
        if b and b[1] <= 260:
            # Too high: bring it down.
            adb("shell input swipe 540 900 540 1700 600")
        else:
            # Below the fold or not drawn: push the page up.
            adb("shell input swipe 540 1700 540 1000 600")
        time.sleep(0.6)
    fail("the Settings row is not on the screen: " + desc)


def _schedule_row(label):
    """Returns (row, hour) for a 'Day starts' / 'Day ends' row in the open
    Schedule sheet. The row is the clickable parent that holds the label and
    the 'HH:00' hint."""
    root = dump()
    nodes = list(root.iter("node"))
    parent = {}
    for p in nodes:
        for c in p:
            parent[c] = p
    for n in nodes:
        if (n.get("text") or "").strip() != label:
            continue
        row = n
        while row is not None and row.get("clickable") != "true":
            row = parent.get(row)
        if row is None:
            continue
        hour = None
        for c in row.iter("node"):
            m = re.match(r"^(\d{1,2}):00$", (c.get("text") or "").strip())
            if m:
                hour = int(m.group(1))
        return row, hour
    return None, None


def _schedule_hour(label, timeout=10):
    end = time.time() + timeout
    while time.time() < end:
        row, hour = _schedule_row(label)
        if row is not None and hour is not None:
            return row, hour
        time.sleep(0.3)
    fail("the Schedule sheet has no %s row" % label)


def _schedule_set_hour(label, target):
    """Taps one Schedule boundary up until it shows target. A lost tap is
    sent again after the hour on screen did not change."""
    row, hour = _schedule_hour(label)
    for attempt in range(30):
        if hour == target:
            return
        print("tap %s (%02d:00 -> %02d:00)" % (label, hour, target))
        tap_node(row, label)
        end = time.time() + 6
        new_row = new_hour = None
        while time.time() < end:
            new_row, new_hour = _schedule_row(label)
            if new_hour is not None and new_hour != hour:
                break
            time.sleep(0.3)
        if new_hour is None or new_hour == hour:
            print("the tap on %s did not take, trying again" % label)
            continue
        row, hour = new_row, new_hour
    if hour != target:
        fail("could not set %s to %02d:00 (it shows %02d:00)" % (label, target, hour))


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
    for _ in range(10):
        field = find(desc="Art name")
        if field is not None and field.get("text") == "RENAMED":
            break
        time.sleep(0.3)
    if field is None or field.get("text") != "RENAMED":
        fail("the art name field does not read RENAMED")
    adb("shell input keyevent KEYCODE_ESCAPE")
    time.sleep(0.3)
    tap_node(expect(text="Save name", label="Save name"), "Save name")
    library_tile("RENAMED")
    shot(step("library-renamed"))

    # ---- 4. reorder: move AFTER HOURS one place down, then check the grid
    library_top()
    tap_desc("Reorder")
    tap_desc("Move AFTER HOURS down")
    time.sleep(0.5)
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
    time.sleep(0.3)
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
    if not wait_absent(desc="PATTERN 01", timeout=12):
        fail("PATTERN 01 is still in the Library after the confirm")
    print("library count after delete: " + count_line())
    library_top()
    library_tile("RENAMED")
    shot(step("library-deleted"))

    # ---- 5b. duplicate a built-in sample: the copy is a COPY, not a SAMPLE
    library_top()
    long_press(library_tile("AFTER HOURS"), "AFTER HOURS")
    tap_node(expect(text="Duplicate", label="Duplicate"), "Duplicate")
    copy_tile = library_tile("AFTER HOURS COPY")
    long_press(copy_tile, "AFTER HOURS COPY")
    expect(text="Rename", label="the copy sheet", timeout=12)
    texts, subtitle = sheet_texts("AFTER HOURS COPY")
    print("copy sheet subtitle: " + subtitle)
    if "Rename" not in texts or "Delete" not in texts:
        fail("the copy sheet has no Rename and Delete: %s" % texts)
    if subtitle != "COPY":
        fail("the copy sheet badge is %r, not COPY" % subtitle)
    print("the copy sheet has Rename, Delete and the COPY badge (not SAMPLE)")
    shot(step("library-copy-sheet"))
    tap_desc("Close")
    time.sleep(0.3)

    # ---- 5c. choose a sample that is already in the Library; names stay unique
    library_top()
    tap_desc("Add art")
    tap_node(expect(text="Samples", label="Samples"), "Samples")
    time.sleep(0.4)
    tap_menu_row("AFTER HOURS", "SAMPLE")
    time.sleep(0.3)
    go("Library", marker_desc="Show Art")
    library_top()
    seen = []
    for _ in range(4):
        fresh = [n for n in library_tile_names() if n not in seen]
        seen += fresh
        if not fresh:
            break
        adb("shell input swipe 540 1700 540 1000 500")
        time.sleep(1.0)
    print("library names: " + " | ".join(seen))
    if len(seen) < 6:
        fail("too few Library tiles found: %s" % seen)
    if len(seen) != len(set(seen)):
        fail("two Library items share a name: %s" % seen)
    if "AFTER HOURS 2" not in seen:
        fail("the chosen sample has no unique name AFTER HOURS 2: %s" % seen)
    library_top()
    time.sleep(1.2)
    shot(step("library-unique-names"))

    # ---- 7. playlist on, every 15 s, shuffle
    go("Settings", marker_text="PERFORMANCE")
    tap_node(settings_row("Playlist"), "Playlist")
    tap_desc("Playlist On")
    check_selected("Playlist On")
    tap_desc("Every 15 s")
    tap_desc("Mode Shuffle")
    check_selected("Mode Shuffle")
    tap_desc("Close")
    time.sleep(0.3)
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
    tap_node(settings_row("Playlist"), "Playlist")
    tap_desc("Playlist Off")
    check_selected("Playlist Off")
    tap_desc("Close")
    time.sleep(0.3)
    before_sched = len(log_lines(r"schedule hour=\d+ item="))
    tap_node(settings_row("Schedule"), "Schedule")
    tap_desc("Schedule On")
    check_selected("Schedule On")

    flags = adb("shell dumpsys package %s | grep pkgFlags | head -1" % PACKAGE)
    debuggable = "DEBUGGABLE" in flags
    print("schedule check build: " +
          ("debug (debug hour broadcast)" if debuggable else "release (real clock)"))
    if debuggable:
        tap_desc("Close")
        time.sleep(0.3)
        out = adb("shell am broadcast -a com.ash.asciiwall.DEBUG_HOUR --ei hour 21")
        print("debug hour broadcast: " + " ".join(out.split())[:160])
        want_hour = 21
        want_pattern = r"schedule hour=21 item="
    else:
        # The release build does not listen to the debug-only hour broadcast,
        # so the Schedule boundaries are moved with the real controls until
        # the device's own hour falls in the night range. Every tap is read
        # back and retried when it was lost.
        want_hour = int(re.search(r"\d{1,2}", adb("shell date +%H")).group(0))
        start_row, start = _schedule_hour("Day starts")
        end_row, end = _schedule_hour("Day ends")

        def is_day(h, s, e):
            return (s <= h < e) if s <= e else (h >= s or h < e)

        print("schedule: device hour %02d, day range %02d:00-%02d:00"
              % (want_hour, start, end))
        if is_day(want_hour, start, end):
            target_start = (want_hour + 1) % 24
            target_end = want_hour
            taps_start = (target_start - start) % 24
            taps_end = (target_end - end) % 24
            if taps_start <= taps_end:
                _schedule_set_hour("Day starts", target_start)
                start = target_start
            else:
                _schedule_set_hour("Day ends", target_end)
                end = target_end
            if is_day(want_hour, start, end):
                fail("the schedule still puts hour %02d in the day range (%02d:00-%02d:00)"
                     % (want_hour, start, end))
        print("schedule: hour %02d is night (range %02d:00-%02d:00)"
              % (want_hour, start, end))
        tap_desc("Close")
        want_pattern = r"schedule hour=%d item=" % want_hour

    sched = []
    end = time.time() + 15
    while time.time() < end:
        lines = log_lines(want_pattern)
        if len(lines) > before_sched:
            sched = lines
            break
        time.sleep(0.5)
    if not sched:
        fail("no new schedule line for hour %d in logcat" % want_hour)
    print("schedule log: " + sched[-1].split("AsciiWall: ")[-1])
    go("Home", marker_desc="Current art")
    night = ""
    end = time.time() + 12
    while time.time() < end:
        night = current_art()
        if night == "NIGHT SHIFT":
            break
        time.sleep(0.5)
    print("schedule: Home art at hour %d is %s" % (want_hour, night))
    if night != "NIGHT SHIFT":
        fail("Home art at hour %d is %s, not NIGHT SHIFT" % (want_hour, night))
    shot(step("schedule-night"))
    print("library depth done")
