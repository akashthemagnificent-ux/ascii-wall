#!/usr/bin/env python3
"""Compare the preview area of two screenshots and print the number of pixels
that changed.

The Studio preview is a fixed rectangle, so the same crop of every walkthrough
picture holds it. Two pictures of the preview must differ after a style change:
the ticker may be stopped, but the style must still reach the screen.

    python3 tools/preview_diff.py before.png after.png

Exit code 0 when the pictures differ enough, 1 when they are the same.

Only the standard library is used, like check_screenshot.py.
"""

import sys

from check_screenshot import load_png

# The preview card inside a 1080 x 2400 device screenshot: x, y, width, height.
CROP = (70, 320, 940, 560)
TOLERANCE = 10        # a pixel counts as changed above this, of 255 levels
MIN_SHARE = 0.01      # at least 1 % of the crop must change


def crop_brightness(path):
    width, height, channels, sample, pixels = load_png(path)
    x0, y0, w, h = CROP
    if x0 + w > width:
        raise SystemExit("%s is %dx%d, too small for the preview crop" % (path, width, height))
    stride = width * channels * sample
    out = []
    for y in range(y0, min(y0 + h, height)):
        row = y * stride
        for x in range(x0, x0 + w):
            base = row + x * channels * sample
            r = pixels[base]
            g = pixels[base + sample]
            b = pixels[base + 2 * sample] if channels >= 3 else r
            out.append((r * 54 + g * 183 + b * 19) // 256)
    return out


def main():
    if len(sys.argv) != 3:
        print("usage: preview_diff.py <before.png> <after.png>")
        return 2
    try:
        before = crop_brightness(sys.argv[1])
        after = crop_brightness(sys.argv[2])
    except Exception as error:      # noqa: BLE001 - any read problem is a failure
        print("FAIL: could not read a screenshot: %s" % error)
        return 1
    if len(before) != len(after):
        print("FAIL: the two crops have different sizes")
        return 1
    changed = 0
    for a, b in zip(before, after):
        if abs(a - b) > TOLERANCE:
            changed += 1
    share = changed / len(before) if before else 0.0
    print("preview crop %dx%d, changed %d pixels, share %.4f" % (
        CROP[2], CROP[3], changed, share))
    if share < MIN_SHARE:
        print("FAIL: the preview did not change (need a share of %.3f or more)" % MIN_SHARE)
        return 1
    print("OK: the preview changed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
