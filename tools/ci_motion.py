#!/usr/bin/env python3
"""P3 motion engine and performance steps for the emulator walkthrough.

The controls are found and recorded while the preview is still. Then the app is
started live and the recorded taps are used, because a view dump waits for the
moving preview and never returns. Each motion step saves a numbered picture and
measures the pixel diff inside the preview crop between two screenshots 400 ms
apart. Battery saver is turned on from Settings, measured the same way, and the
log lines are read back. Two short clips show DRIFT and WAVE on Home.
"""

import os
import re
import subprocess
import time

from ci_screen import *          # noqa: F401,F403 - the shared driver
from preview_diff import CROP
from check_screenshot import load_png

TOLERANCE = 10


def start_still():
    """Starts the app still, so the preview draws one frame."""
    launch_app(still=True)


def start_live():
    """Starts the app live. The wait asks the activity manager, not a dump."""
    launch_app(still=False)


def preview_brightness(path):
    """Brightness of the Studio preview crop, same crop as preview_diff.py."""
    width, height, channels, sample, pixels = load_png(path)
    x0, y0, w, h = CROP
    if x0 + w > width or y0 + h > height:
        fail("the picture is too small for the preview crop: " + path)
    stride = width * channels * sample
    out = []
    for y in range(y0, y0 + h):
        row = y * stride
        for x in range(x0, x0 + w):
            base = row + x * channels * sample
            r = pixels[base]
            g = pixels[base + sample]
            b = pixels[base + 2 * sample] if channels >= 3 else r
            out.append((r * 54 + g * 183 + b * 19) // 256)
    return out


def preview_share(a_path, b_path):
    pa = preview_brightness(a_path)
    pb = preview_brightness(b_path)
    if len(pa) != len(pb):
        fail("the two preview crops have different sizes")
    changed = 0
    for a, b in zip(pa, pb):
        if abs(a - b) > TOLERANCE:
            changed += 1
    return changed / len(pa)


def preview_mean_change(a_path, b_path):
    """Mean brightness change over the preview crop, in levels of 255."""
    pa = preview_brightness(a_path)
    pb = preview_brightness(b_path)
    if len(pa) != len(pb):
        fail("the two preview crops have different sizes")
    return sum(abs(a - b) for a, b in zip(pa, pb)) / float(len(pa))


def preview_stats(path):
    """Mean brightness and lit share of the preview crop of one screenshot.

    WAVE lifts a band of glyphs by one level, so a wider band at a higher
    intensity lights more of the preview. The frame diff only sees the band
    edges move, which is almost the same at any intensity, so intensity is
    checked on the lit picture itself.
    """
    vals = preview_brightness(path)
    mean = sum(vals) / float(len(vals))
    lit = sum(1 for v in vals if v > 40) / float(len(vals))
    return mean, lit


def _reach(desc, scrolls, low=1180, high=2080, contains=False):
    """Scrolls the open Studio sheet until the control sits inside it."""
    for i in range(10):
        node = find(desc=desc, contains=contains)
        b = bounds_of(node) if node is not None else None
        if b and b[1] >= low and b[3] <= high and b[3] - b[1] > 10:
            return node
        if b and b[1] < low:
            direction = "down"
        elif b and b[3] > high:
            direction = "up"
        else:
            direction = "up" if i % 2 == 0 else "down"
        x, y = sheet_anchor()
        dy = 420 if y > 1400 else 300
        y2 = max(y - dy, 1120) if direction == "up" else min(y + dy, 2120)
        print("scroll the sheet %s from %d to %d" % (direction, y, y2))
        adb("shell input swipe %d %d %d %d 900" % (x, y, x, y2))
        scrolls.append((x, y, x, y2))
        time.sleep(1.0)
    fail("could not reach the control: " + desc)


def record_points():
    """Still pass: finds every control once and records its centre."""
    start_still()
    go("Studio", marker_desc="Show Style")
    for key, desc in (("m_home", "Home"), ("m_studio", "Studio"),
                      ("m_settings", "Settings"), ("m_showmotion", "Show Motion")):
        node = expect(desc=desc, label=desc)
        VIDEO[key] = centre(node)
        print("record %s at %s" % (desc, VIDEO[key]))
    tap_desc("Show Motion")
    for _ in range(5):
        root = dump()
        if find_in(root, desc="Motion: Off") or find_in(root, desc="Motion: Drift"):
            break
        scroll_sheet("up")

    pills_scrolls = []
    for opt in ("Off", "Drift", "Wave", "Glitch"):
        desc = "Motion: " + opt
        node = _reach(desc, pills_scrolls, low=1030, high=1930)
        VIDEO["m_" + opt.lower()] = centre(node)
        print("record %s at %s" % (desc, VIDEO["m_" + opt.lower()]))

    slider_scrolls = []
    node = _reach("Intensity ", slider_scrolls, low=1030, high=1930, contains=True)
    bounds = bounds_of(node)
    VIDEO["m_slider"] = bounds
    print("record Intensity slider at %s" % (bounds,))

    # Settings -> Performance -> Battery saver row and its sheet.
    go("Settings", marker_text="PERFORMANCE")
    row = expect(desc="Battery saver", label="the Battery saver row")
    VIDEO["m_bs_row"] = centre(row)
    print("record Battery saver row at %s" % (VIDEO["m_bs_row"],))
    tap_node(row, "Battery saver")
    for opt in ("Off", "On"):
        node = expect(desc="Battery saver " + opt, label="Battery saver " + opt)
        VIDEO["m_bs_" + opt.lower()] = centre(node)
        print("record Battery saver %s at %s" % (opt, VIDEO["m_bs_" + opt.lower()]))
    close = expect(desc="Close", label="Close")
    VIDEO["m_close"] = centre(close)
    tap_desc("Close")
    return pills_scrolls, slider_scrolls


def tap_point(key, label):
    p = VIDEO.get(key)
    if p is None:
        fail("no recorded point for " + label)
    print("tap %s at %s" % (label, p))
    adb("shell input tap %d %d" % p)


def replay_swipes(scrolls):
    for x, y, x2, y2 in scrolls:
        print("replay sheet swipe %d %d to %d %d" % (x, y, x2, y2))
        adb("shell input swipe %d %d %d %d 900" % (x, y, x2, y2))
        time.sleep(1.0)


def measure_pair(label, step_name=None, idx=0):
    """Takes a picture now and another 400 ms later, then prints the diff."""
    a_name = step(step_name) if step_name else "p3-%s-a.png" % label
    a = shot(a_name)
    time.sleep(0.4)
    b = shot("p3-%s-b%d.png" % (label, idx))
    share = preview_share(a, b)
    print("motion diff %s: share=%.4f (%.2f%%)" % (label, share, share * 100))
    return share, a


def measure_full(label, step_name=None, idx=0):
    """Takes a picture now and another 400 ms later: share and mean change."""
    a_name = step(step_name) if step_name else "p3-%s-a.png" % label
    a = shot(a_name)
    time.sleep(0.4)
    b = shot("p3-%s-b%d.png" % (label, idx))
    share = preview_share(a, b)
    mean = preview_mean_change(a, b)
    print("motion diff %s: share=%.4f (%.2f%%) mean=%.3f" % (label, share, share * 100, mean))
    return share, mean, a


def log_lines(pattern):
    out = logcat_tag(800)
    return [line.strip() for line in out.splitlines() if re.search(pattern, line)]


def wait_new_line(pattern, before, seconds=10):
    """Polls the log until a new line matches; returns it or None."""
    end = time.time() + seconds
    while time.time() < end:
        lines = log_lines(pattern)
        if len(lines) > before:
            return lines[-1]
        time.sleep(0.5)
    return None


def wait_for_log(pattern, seconds=8):
    end = time.time() + seconds
    while time.time() < end:
        lines = log_lines(pattern)
        if lines:
            return lines
        time.sleep(1.0)
    return []


def saver_preview_fps():
    """Waits for two steady 10 fps lines, so the last is not the transition."""
    end = time.time() + 16
    steady = []
    while time.time() < end:
        lines = log_lines(r"preview fps=")
        steady = []
        for line in lines:
            m = re.search(r"preview fps=([0-9.]+) cap=(\d+)", line)
            if m and int(m.group(2)) == 10 and float(m.group(1)) >= 5.0:
                steady.append((float(m.group(1)), line))
        if len(steady) >= 2:
            break
        time.sleep(1.5)
    if not steady:
        fail("no steady preview fps line with cap 10 after battery saver On")
    fps, last = steady[-1]
    print("battery saver preview log: " + last.split("AsciiWall: ")[-1])
    if fps > 11.0:
        fail("battery saver preview fps is %.1f, above 10" % fps)
    return fps, 10


def record_clip(name, seconds=12):
    remote = "/sdcard/%s.mp4" % name
    adb("shell rm -f " + remote)
    rec = subprocess.Popen(
        "timeout 40 adb shell screenrecord --time-limit %d --bit-rate 6000000 %s"
        % (seconds, remote),
        shell=True,
    )
    time.sleep(2)
    tap_point("m_home", "the Home tab")
    time.sleep(max(1, seconds - 4))
    rec.wait(timeout=60)
    time.sleep(1)
    local = os.path.join(SHOTS["dir"], name + ".mp4")
    adb("pull %s %s" % (remote, local))
    if not os.path.exists(local) or os.path.getsize(local) < 10000:
        fail("the clip was not recorded: " + local)
    dur = sh("ffprobe -v error -show_entries format=duration -of csv=p=0 " + local).stdout.strip()
    print("clip %s: %s s, %d bytes" % (name, dur, os.path.getsize(local)))
    try:
        if float(dur) > 20.0:
            fail("the clip is longer than 20 s: " + name)
    except ValueError:
        pass
    return local


def motion_depth():
    print("=== P3 motion and performance, preview still: record the controls ===")
    pills_scrolls, slider_scrolls = record_points()

    print("=== P3 motion and performance, preview live ===")
    start_live()
    tap_point("m_studio", "the Studio tab")
    time.sleep(2.0)
    tap_point("m_showmotion", "Show Motion")
    time.sleep(1.5)
    replay_swipes(pills_scrolls)
    time.sleep(0.4)

    # ---- OFF must stay still
    before = len(log_lines(r"motion=off "))
    tap_point("m_off", "Motion Off")
    wait_new_line(r"motion=off ", before, 8)
    off_share, _ = measure_pair("motion-off")
    if off_share >= 0.002:
        fail("OFF moved: diff %.4f is not under 0.002" % off_share)
    print("motion OFF diff %.4f < 0.002" % off_share)

    # ---- DRIFT
    before = len(log_lines(r"motion=drift "))
    tap_point("m_drift", "Motion Drift")
    wait_new_line(r"motion=drift ", before, 8)
    drift_share, _ = measure_pair("motion-drift", "motion-drift")
    if drift_share <= 0.02:
        fail("DRIFT did not move: diff %.4f is not over 0.02" % drift_share)
    print("motion DRIFT diff %.4f > 0.02" % drift_share)

    # ---- WAVE
    before = len(log_lines(r"motion=wave "))
    tap_point("m_wave", "Motion Wave")
    wait_new_line(r"motion=wave ", before, 8)
    wave_share, _ = measure_pair("motion-wave", "motion-wave")
    if wave_share <= 0.02:
        fail("WAVE did not move: diff %.4f is not over 0.02" % wave_share)
    print("motion WAVE diff %.4f > 0.02" % wave_share)

    # ---- GLITCH is a short block every 250 ms, so take up to eight pairs and
    # keep the best real measurement. The first pair is the numbered picture.
    before = len(log_lines(r"motion=glitch "))
    tap_point("m_glitch", "Motion Glitch")
    wait_new_line(r"motion=glitch ", before, 8)
    glitch_share, _ = measure_pair("motion-glitch", "motion-glitch", 0)
    best = glitch_share
    for i in range(1, 8):
        if best > 0.01:
            break
        share, _ = measure_pair("motion-glitch", None, i)
        if share > best:
            best = share
    # The still frame sits near 0.0007, so 0.01 is still ten times the noise.
    # On a slower emulator the glitch block covers fewer changed pixels per
    # screenshot, so the bar is 0.01.
    if best <= 0.01:
        fail("GLITCH did not move: best diff %.4f is not over 0.01" % best)
    print("motion GLITCH best diff %.4f > 0.01" % best)

    # ---- short clips: DRIFT on Home, then WAVE on Home
    before = len(log_lines(r"motion=drift "))
    tap_point("m_drift", "Motion Drift")
    wait_new_line(r"motion=drift ", before, 8)
    record_clip("motion-drift-home")
    tap_point("m_studio", "the Studio tab")
    time.sleep(1.0)

    before = len(log_lines(r"motion=wave "))
    tap_point("m_wave", "Motion Wave")
    wait_new_line(r"motion=wave ", before, 8)
    record_clip("motion-wave")
    tap_point("m_studio", "the Studio tab")
    time.sleep(1.0)

    # ---- Intensity: WAVE low, then high
    replay_swipes(slider_scrolls)
    time.sleep(0.5)
    left, top, right, bottom = VIDEO["m_slider"]
    y = (top + bottom) // 2
    mid_x = left + (right - left) // 2
    low_x = left + int((right - left) * 0.10)
    high_x = left + int((right - left) * 0.90)

    print("slider low swipe to x=%d" % low_x)
    before = len(log_lines(r"motion=wave intensity="))
    adb("shell input swipe %d %d %d %d 700" % (mid_x, y, low_x, y))
    end = time.time() + 12
    while time.time() < end:
        lines = log_lines(r"motion=wave intensity=")
        if len(lines) > before:
            try:
                if int(lines[-1].split("intensity=")[-1].strip()) <= 20:
                    break
            except ValueError:
                pass
        time.sleep(0.5)
    low_shares, low_means, low_luma, low_lit = [], [], [], []
    for i in range(3):
        ls, lm, a = measure_full("intensity-low", None, i)
        low_shares.append(ls)
        low_means.append(lm)
        bmean, blit = preview_stats(a)
        low_luma.append(bmean)
        low_lit.append(blit)
    low_shares.sort()
    low_means.sort()
    low_luma.sort()
    low_lit.sort()
    low_share = low_shares[1]
    low_mean = low_means[1]
    low_luma_med = low_luma[1]
    low_lit_med = low_lit[1]
    low_lines = log_lines(r"motion=wave intensity=")
    if not low_lines:
        fail("no 'motion=wave intensity=' line in logcat after the low slider swipe")
    low_value = int(low_lines[-1].split("intensity=")[-1].strip())

    print("slider high swipe to x=%d" % high_x)
    before = len(log_lines(r"motion=wave intensity="))
    adb("shell input swipe %d %d %d %d 700" % (mid_x, y, high_x, y))
    end = time.time() + 15
    while time.time() < end:
        lines = log_lines(r"motion=wave intensity=")
        if len(lines) > before:
            try:
                if int(lines[-1].split("intensity=")[-1].strip()) >= 70:
                    break
            except ValueError:
                pass
        time.sleep(0.5)
    high_shares, high_means, high_luma, high_lit = [], [], [], []
    for i in range(3):
        name = "motion-intensity" if i == 0 else None
        hs, hm, a = measure_full("intensity-high", name, i)
        high_shares.append(hs)
        high_means.append(hm)
        bmean, blit = preview_stats(a)
        high_luma.append(bmean)
        high_lit.append(blit)
    high_shares.sort()
    high_means.sort()
    high_luma.sort()
    high_lit.sort()
    high_share = high_shares[1]
    high_mean = high_means[1]
    high_luma_med = high_luma[1]
    high_lit_med = high_lit[1]
    high_lines = log_lines(r"motion=wave intensity=")
    high_value = int(high_lines[-1].split("intensity=")[-1].strip())

    print("motion intensity low: share=%.4f mean=%.3f logged=%d" % (low_share, low_mean, low_value))
    print("motion intensity high: share=%.4f mean=%.3f logged=%d" % (high_share, high_mean, high_value))
    if low_value > 20:
        fail("the low slider position did not set a low intensity: logged %d" % low_value)
    if high_value < 70:
        fail("the high slider position did not set a high intensity: logged %d" % high_value)
    if high_value - low_value < 50:
        fail("the slider barely changed the intensity: %d then %d" % (low_value, high_value))
    print("motion intensity preview: brightness %.3f low -> %.3f high, lit share %.4f -> %.4f"
          % (low_luma_med, high_luma_med, low_lit_med, high_lit_med))
    # WAVE lifts a band of glyphs by one level, and intensity sets the band
    # width. A higher intensity must light more of the preview (brighter crop
    # or more lit pixels). The frame diff at 400 ms only sees the band edge
    # move, so it is almost equal at both settings and is not used here.
    if not (high_luma_med > low_luma_med * 1.03 or high_lit_med > low_lit_med * 1.10):
        fail("the Wave band did not grow with intensity: brightness %.3f vs %.3f, lit share %.4f vs %.4f"
             % (low_luma_med, high_luma_med, low_lit_med, high_lit_med))
    print("motion intensity differs: brightness %.3f low -> %.3f high (%.0f%% more), lit share %.4f -> %.4f, logged %d -> %d"
          % (low_luma_med, high_luma_med, (high_luma_med / low_luma_med - 1.0) * 100.0,
             low_lit_med, high_lit_med, low_value, high_value))

    # ---- Battery saver: turn it on in Settings, then go back to Studio so
    # the live preview shows the frozen picture and logs its 10 fps cap.
    tap_point("m_settings", "the Settings tab")
    time.sleep(1.0)
    expect(desc="Battery saver", label="the Battery saver row", timeout=20)
    tap_point("m_bs_row", "Battery saver row")
    expect(desc="Battery saver On", label="Battery saver On", timeout=15)
    tap_point("m_bs_on", "Battery saver On")
    time.sleep(0.4)
    tap_point("m_close", "Close")
    time.sleep(0.3)
    tap_point("m_studio", "the Studio tab")
    time.sleep(1.2)
    saver_share, _ = measure_pair("battery-saver", "battery-saver")
    if saver_share >= 0.002:
        fail("battery saver did not freeze the preview: diff %.4f" % saver_share)
    print("battery saver diff %.4f < 0.002" % saver_share)

    saver_log = wait_for_log(r"battery saver on cap=10", 8)
    if not saver_log:
        fail("no 'battery saver on cap=10' line in logcat")
    print("battery saver log: " + saver_log[-1].split("AsciiWall: ")[-1])
    fps, cap = saver_preview_fps()
    print("battery saver preview fps=%.1f cap=%d (<= 10)" % (fps, cap))

    # Put battery saver back to Off, then leave the app still on Home.
    tap_point("m_settings", "the Settings tab")
    time.sleep(1.0)
    expect(desc="Battery saver", label="the Battery saver row", timeout=20)
    tap_point("m_bs_row", "Battery saver row")
    expect(desc="Battery saver Off", label="Battery saver Off", timeout=15)
    tap_point("m_bs_off", "Battery saver Off")
    time.sleep(0.4)
    tap_point("m_close", "Close")
    time.sleep(0.3)
    off_log = wait_for_log(r"battery saver off cap=", 5)
    if off_log:
        print("battery saver log: " + off_log[-1].split("AsciiWall: ")[-1])

    # Leave the app still on Home, so the wallpaper step can read the screen.
    start_still()
    print("motion depth done")
