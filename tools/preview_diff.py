#!/usr/bin/env python3
"""Compare the preview area of two screenshots and print the number of pixels
that changed.

The Studio preview is a fixed rectangle, so the same crop of every walkthrough
picture holds it. Two pictures of the preview must differ after a style change:
the ticker may be stopped, but the style must still reach the screen.

    python3 tools/preview_diff.py before.png after.png [--tolerance 3] [--lit]

Exit code 0 when the pictures differ enough, 1 when they are the same.

The tolerance defaults to 10 of 255 levels. A thin dark line over dark art
moves a pixel by only a few levels, so a caller that checks an effect can ask
for a lower tolerance.

With --lit only the pixels that are lit in the first picture are counted. An
effect such as scanlines or glow works on the glyph strokes, so this is where
it must show: at least LIT_SHARE of those pixels must change. On a dark
picture the whole crop can barely move while every stroke does. A lit check
therefore reads with LIT_TOLERANCE, because one scanline over a lit pixel
lowers it by only 5 to 9 levels: with the whole-crop tolerance of 10 that real
change was not counted at all. The bar itself does not move.

With --vignette the crop is split into the outer ring and the middle box. A
vignette darkens the edges and leaves the middle almost alone, so the lit ring
must get clearly darker, and clearly more than the lit middle. The proof is
the mean drop in brightness, not a count of changed pixels: a faint falloff
moves many pixels by only a few levels, and a count then calls a good vignette
a failure. --vignette-ring is accepted for the live pass; it checks the same.

Only the standard library is used, like check_screenshot.py.
"""

import sys

from check_screenshot import load_png

# The preview card inside a 1080 x 2400 device screenshot: x, y, width, height.
CROP = (70, 320, 940, 560)
TOLERANCE = 10        # a pixel counts as changed above this, of 255 levels
MIN_SHARE = 0.01      # at least 1 % of the crop must change
LIT_LEVEL = 18        # a pixel is lit above this level in the first picture
LIT_SHARE = 0.10      # at least 10 % of the lit pixels must change
LIT_TOLERANCE = 5     # a lit check counts a change above this many levels
RING_DROP = 1.0       # the lit ring must get at least this much darker on average
MIDDLE_RATIO = 2.0    # and at least this much more than the lit middle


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
    args = [a for a in sys.argv[1:]]
    lit_only = "--lit" in args
    if lit_only:
        args.remove("--lit")
    # The lit check watches the strokes, where the effect is faint per pixel.
    tolerance = LIT_TOLERANCE if lit_only else TOLERANCE
    vignette = "--vignette" in args
    if vignette:
        args.remove("--vignette")
    if "--vignette-ring" in args:
        args.remove("--vignette-ring")
        vignette = True
    if "--tolerance" in args:
        at = args.index("--tolerance")
        try:
            tolerance = int(args[at + 1])
        except (IndexError, ValueError):
            print("usage: preview_diff.py <before.png> <after.png> [--tolerance N]")
            return 2
        del args[at:at + 2]
    if len(args) != 2:
        print("usage: preview_diff.py <before.png> <after.png> [--tolerance N]")
        return 2
    sys.argv = [sys.argv[0]] + args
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
    total = 0
    for a, b in zip(before, after):
        if lit_only and a <= LIT_LEVEL:
            continue
        total += 1
        if abs(a - b) > tolerance:
            changed += 1
    if vignette:
        ring = middle = 0
        ring_drop = middle_drop = 0.0
        ringc = middlec = 0
        for i, (a, b) in enumerate(zip(before, after)):
            if a <= LIT_LEVEL:
                continue
            x = i % CROP[2]
            y = i // CROP[2]
            inner = abs(x - CROP[2] / 2.0) < CROP[2] * 0.25 and \
                abs(y - CROP[3] / 2.0) < CROP[3] * 0.25
            drop = a - b
            if inner:
                middle += 1
                middle_drop += drop
                middlec += drop > tolerance
            else:
                ring += 1
                ring_drop += drop
                ringc += drop > tolerance
        ring_mean = ring_drop / ring if ring else 0.0
        middle_mean = middle_drop / middle if middle else 0.0
        print("preview crop %dx%d, lit ring %d mean drop %.2f changed %d, lit middle %d mean drop %.2f changed %d" % (
            CROP[2], CROP[3], ring, ring_mean, ringc, middle, middle_mean, middlec))
        if ring_mean < RING_DROP:
            print("FAIL: the vignette did not darken the ring (mean drop %.2f, need %.2f or more)" % (
                ring_mean, RING_DROP))
            return 1
        if ring_mean < middle_mean * MIDDLE_RATIO:
            print("FAIL: the vignette darkened the middle too (ring %.2f, middle %.2f)" % (
                ring_mean, middle_mean))
            return 1
        print("OK: the vignette darkened the ring and left the middle alone")
        return 0
    if lit_only:
        share = changed / total if total else 0.0
        print("preview crop %dx%d, lit pixels %d, tolerance %d, changed %d, share %.4f" % (
            CROP[2], CROP[3], total, tolerance, changed, share))
        if share < LIT_SHARE:
            print("FAIL: the effect did not reach the lit pixels (need %.2f or more)" % LIT_SHARE)
            return 1
        print("OK: the effect reached the lit pixels")
        return 0
    share = changed / total if total else 0.0
    print("preview crop %dx%d, tolerance %d, changed %d pixels, share %.4f" % (
        CROP[2], CROP[3], tolerance, changed, share))
    if share < MIN_SHARE:
        print("FAIL: the preview did not change (need a share of %.3f or more)" % MIN_SHARE)
        return 1
    print("OK: the preview changed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
