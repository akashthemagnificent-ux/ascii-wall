#!/usr/bin/env python3
"""P5 big-file stress check for the depth job.

Imports a 3000 x 3000 PNG and a 6 s GIF through the app's real share intent
(MediaStore content URI, ACTION_VIEW), waits by polling the view tree and
logcat instead of fixed sleeps, and proves:

* both imports finish without a crash or an ANR,
* the preview renders the new art (not blank, and different from the art
  before the import),
* the GIF frames keep changing on the live preview and the preview logs its
  frame-rate line (the frame counter is moving),
* logcat has no FATAL EXCEPTION and no ANR for the app, and the app is still
  in the foreground.

Steps 67-69 are added after the P4 pictures 57-66.
"""

import os
import re
import time

from ci_screen import *          # noqa: F401,F403 - the shared driver
from ci_motion import preview_share, preview_stats, log_lines
from ci_library import settings_row
from make_stress_assets import make as make_assets

PHOTO_NAME = "STRESS-PHOTO"
GIF_NAME = "STRESS-LOOP"
MIN_MEAN = 6.0        # same floor as check_screenshot.py
MIN_LIT = 0.01        # lit share of the preview crop
MIN_CHANGE = 0.01     # new art must differ from the art before the import
GIF_CHANGE = 0.002    # same still-frame floor the motion checks use


def _grab(path):
    adb("exec-out screencap -p > " + path)
    if not os.path.exists(path) or os.path.getsize(path) < 10000:
        fail("the screenshot is empty: " + path)
    return path


def _fatal():
    """FATAL EXCEPTION lines, and an ANR that names our app."""
    out = adb("shell logcat -d -t 2500")
    bad = []
    for line in out.splitlines():
        if "FATAL EXCEPTION" in line:
            bad.append(line.strip())
        elif "ANR in " + PACKAGE in line:
            bad.append(line.strip())
    return bad


def _check_crash(stage):
    bad = _fatal()
    if bad:
        print("logcat:")
        for line in bad[:10]:
            print("  " + line)
        fail("a crash or ANR appeared in logcat " + stage)


def _focused():
    out = adb("shell \"dumpsys activity activities 2>/dev/null | "
              "grep -E 'ResumedActivity' | head -2\"")
    return PACKAGE in out


def _scan(remote_name):
    """Registers a pushed file with MediaStore, so the app can open its
    media URI instead of a SAF document URI it has no permission for."""
    out = adb("shell content call --uri content://media --method scan_file "
              "--arg /sdcard/Download/" + remote_name)
    print("media scan %s: %s" % (remote_name, " ".join(out.split())))


def _media_uri(remote_name, timeout=20):
    """Polls MediaStore for the pushed file and returns its content URI."""
    end = time.time() + timeout
    last = ""
    while time.time() < end:
        out = adb("shell content query --uri content://media/external/images/media "
                  "--projection _id:_display_name")
        last = out
        for line in out.splitlines():
            m_id = re.search(r"_id=(\d+)", line)
            m_name = re.search(r"_display_name=([^,\s]+)", line)
            if m_id and m_name and m_name.group(1) == remote_name:
                return "content://media/external/images/media/" + m_id.group(1)
        time.sleep(0.5)
    fail("MediaStore has no row for %s: %s"
         % (remote_name, " ".join(last.split())[:500]))


def _trigger(remote_name, mime, stage):
    """Force-stops the app and opens the file's MediaStore URI with
    ACTION_VIEW in still mode, so the app starts clean and imports it through
    its real share path. Fails if the app does not come to the front."""
    adb("shell am force-stop " + PACKAGE)
    adb("shell logcat -c")
    uri = _media_uri(remote_name)
    out = adb('shell am start -a android.intent.action.VIEW '
              '-d "%s" -t %s --grant-read-uri-permission '
              '-n %s --ez still true' % (uri, mime, ACTIVITY))
    print("share intent (%s):\n%s" % (stage, out.strip()))
    end = time.time() + 15
    while time.time() < end:
        if _focused():
            return
        time.sleep(0.5)
    fail("the app did not come to the front after the %s share intent; "
         "am start said: %s" % (stage, " ".join(out.split())[:1000] or "(no output)"))


def _motion_off():
    """Turns Motion Off in Studio, so a frame change on the live preview
    proves the GIF frames move and not the WAVE/DRIFT motion."""
    go("Studio", marker_desc="Show Style")
    tap_desc("Show Motion")
    before = len(log_lines(r"motion=off intensity="))
    node = expect(desc="Motion: Off", label="Motion Off pill")
    if node.get("selected") == "true":
        print("motion is already off")
        return
    for attempt in range(5):
        tap_node(node, "Motion: Off")
        end = time.time() + 6
        while time.time() < end:
            lines = log_lines(r"motion=off intensity=")
            if len(lines) > before:
                print("motion off: " + lines[-1].split("AsciiWall: ")[-1])
                return
            time.sleep(0.3)
        print("the tap on Motion: Off did not take, trying again")
        node = expect(desc="Motion: Off", label="Motion Off pill")
    fail("could not turn Motion Off before the live GIF check")


def _passive():
    """Turns the Schedule and Playlist off. The Schedule applies its night art
    on every app start, so a restart would replace the imported GIF. With both
    off, a restart keeps the GIF and a frame change can only come from it."""
    go("Settings", marker_text="PERFORMANCE")
    for name in ("Playlist", "Schedule"):
        tap_node(settings_row(name), name)
        node = expect(desc=name + " Off", label=name + " Off pill")
        if node.get("selected") != "true":
            tap_node(node, name + " Off")
        check_selected(name + " Off")
        tap_desc("Close")
        time.sleep(0.3)
        print(name.lower() + " off")


def _wait_import(name, timeout, stage):
    """Polls until Home names the imported art, or a crash/refusal shows."""
    end = time.time() + timeout
    while time.time() < end:
        bad = _fatal()
        if bad:
            print("logcat: " + bad[0])
            fail("crash or ANR during the " + stage + " import")
        root = dump_ui(1)
        node = find_in(root, desc="Current art")
        if node is not None and (node.get("text") or "").strip() == name:
            return
        for n in root.iter("node"):
            t = (n.get("text") or "")
            if "could not be read" in t or "The limit is" in t:
                fail("the app refused the " + stage + " file: " + t)
            if "That GIF has" in t and "frames" in t:
                fail("the app refused the " + stage + " file: " + t)
        time.sleep(1.0)
    print("focus at timeout: " + " ".join(adb(
        "shell \"dumpsys activity activities 2>/dev/null | "
        "grep -E 'ResumedActivity' | head -2\"").split())[:200])
    fail("the " + stage + " import did not finish in %d s" % timeout)


def _check_screenshot(path):
    r = sh("python3 %s %s" % (os.path.join(HERE, "check_screenshot.py"), path))
    out = (r.stdout + r.stderr).strip()
    for line in out.splitlines():
        print("  " + line)
    if r.returncode != 0:
        fail("the screenshot check failed: " + path)


def _preview_ready(before, timeout=45):
    """Polls screenshots until the preview shows the new art: bright enough,
    lit enough, and clearly different from the picture before the import."""
    end = time.time() + timeout
    path = os.path.join(SHOTS["dir"], "stress-wait.png")
    last = None
    while time.time() < end:
        _grab(path)
        mean, lit = preview_stats(path)
        share = preview_share(before, path)
        last = (mean, lit, share)
        if mean >= MIN_MEAN and lit >= MIN_LIT and share >= MIN_CHANGE:
            return mean, lit, share
        time.sleep(0.5)
    if last is None:
        fail("the preview did not draw after the import")
    fail("the preview did not render the new art (mean %.2f lit %.4f changed %.4f)"
         % last)


def _wait_fps(timeout=30):
    """Waits for the live preview's frame-rate line and returns (fps, cap)."""
    end = time.time() + timeout
    last = ""
    while time.time() < end:
        lines = log_lines(r"preview fps=")
        if lines:
            last = lines[-1]
            m = re.search(r"preview fps=([0-9.]+) cap=(\d+)", last)
            if m:
                fps = float(m.group(1))
                cap = int(m.group(2))
                if fps > 0:
                    return fps, cap
        time.sleep(1.0)
    fail("the live preview logged no moving frame counter (preview fps=): %r" % last)


def _gif_moves(timeout=60):
    """Polls pairs of screenshots 400 ms apart until the GIF frames differ."""
    end = time.time() + timeout
    a = os.path.join(SHOTS["dir"], "stress-gif-live-a.png")
    b = os.path.join(SHOTS["dir"], "stress-gif-live-b.png")
    best = 0.0
    last_stats = (0.0, 0.0)
    while time.time() < end:
        _check_crash("during the live GIF preview")
        _grab(a)
        time.sleep(0.4)
        _grab(b)
        mean, lit = preview_stats(a)
        last_stats = (mean, lit)
        share = preview_share(a, b)
        if share > best:
            best = share
        if mean >= MIN_MEAN and lit >= MIN_LIT and share > GIF_CHANGE:
            return a, b, share, mean, lit
    fail("the GIF frames did not change on the live preview "
         "(best diff %.4f, mean %.2f, lit %.4f)" % (best, last_stats[0], last_stats[1]))


def stress_check():
    print("=== P5 big-file stress: 3000x3000 PNG and a 6 s GIF ===")
    # Keep the numbered pictures after the P4 pictures 57-66.
    STEP["n"] = 66
    assets = os.path.join(SHOTS["dir"], "stress-assets")
    photo, gif, seconds = make_assets(assets)
    print("GIF length: %.1f s" % seconds)
    for local, remote in ((photo, os.path.basename(photo)),
                          (gif, os.path.basename(gif))):
        r = sh("timeout 90 adb push %s /sdcard/Download/%s" % (local, remote))
        if r.returncode != 0:
            fail("could not push the stress asset %s: %s" % (remote, (r.stdout + r.stderr).strip()))
        print("pushed %s (%d bytes)" % (remote, os.path.getsize(local)))
        _scan(remote)

    # ---- 3000 x 3000 PNG
    launch_app(still=True)
    expect(desc="Current art", label="Home before the PNG import")
    before = shot("stress-before-png.png")
    _trigger("stress-photo.png", "image/png", "PNG")
    started = time.time()
    _wait_import(PHOTO_NAME, 90, "PNG")
    print("PNG import finished in %.1f s" % (time.time() - started))
    _check_crash("during the PNG import")
    mean, lit, share = _preview_ready(before)
    print("PNG preview: mean %.2f lit %.4f changed %.4f" % (mean, lit, share))
    p_shot = shot(step("stress-photo"))
    _check_screenshot(p_shot)

    # ---- 6 s GIF
    _trigger("stress-loop.gif", "image/gif", "GIF")
    started = time.time()
    _wait_import(GIF_NAME, 120, "GIF")
    print("GIF import finished in %.1f s" % (time.time() - started))
    _check_crash("during the GIF import")
    mean, lit, share = _preview_ready(p_shot)
    print("GIF preview: mean %.2f lit %.4f changed %.4f" % (mean, lit, share))
    g_shot = shot(step("stress-gif"))
    _check_screenshot(g_shot)

    # ---- Live preview: with Motion Off, a frame difference can only come
    # from the GIF frames changing. The preview also logs its frame counter.
    _motion_off()
    _passive()
    adb("shell logcat -c")
    launch_app(still=False)
    node = expect(desc="Current art", label="Home after the restart")
    art = (node.get("text") or "").strip()
    if art != GIF_NAME:
        fail("after the restart Home shows %s, not the imported GIF %s" % (art or "(none)", GIF_NAME))
    print("restart keeps the imported GIF: " + art)
    fps, cap = _wait_fps(30)
    a, b, share, mean, lit = _gif_moves(60)
    print("GIF live: preview fps=%.1f cap=%d, frame diff %.4f, mean %.2f lit %.4f"
          % (fps, cap, share, mean, lit))
    live_shot = shot(step("stress-gif-live"))
    _check_screenshot(live_shot)
    _check_crash("after the live GIF preview")
    if not _focused():
        fail("the app is not in the foreground after the stress check")
    print("stress: no FATAL EXCEPTION and no ANR; the app is still in front")

    # Leave the app still for the wallpaper step that follows.
    launch_app(still=True)
    print("stress check done")
