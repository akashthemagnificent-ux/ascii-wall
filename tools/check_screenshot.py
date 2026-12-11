#!/usr/bin/env python3
"""Say whether a device screenshot shows something, or is blank.

Used by .github/workflows/android-emulator.yml after `adb screencap`.
It reads the PNG with the standard library only, so the CI job needs no
extra packages.

    python3 tools/check_screenshot.py ci-output/screen.png

Exit code 0 when the picture is not blank, 1 when it is (or cannot be read).
"""

import struct
import sys
import zlib

# Same idea as the JVM preview tests: a real screen shows a range of
# brightness and enough lit pixels. A black or empty frame does not.
MIN_MEAN = 6.0        # average brightness, 0..255
MIN_LIT = 0.005       # share of pixels brighter than LIT_LEVEL
MIN_MAX = 120         # the brightest pixel on screen
MIN_WIDTH = 400
MIN_HEIGHT = 800
LIT_LEVEL = 40


def load_png(path):
    """Return (width, height, rgbate_rows) for an 8 or 16 bit PNG."""
    with open(path, "rb") as handle:
        data = handle.read()
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError("not a PNG file")

    width = height = depth = colour = interlace = None
    idat = bytearray()
    pos = 8
    while pos < len(data):
        length = struct.unpack(">I", data[pos:pos + 4])[0]
        kind = data[pos + 4:pos + 8]
        body = data[pos + 8:pos + 8 + length]
        pos += 12 + length
        if kind == b"IHDR":
            width, height, depth, colour, _, _, interlace = struct.unpack(">IIBBBBB", body)
        elif kind == b"IDAT":
            idat += body
        elif kind == b"IEND":
            break

    if width is None:
        raise ValueError("no IHDR chunk")
    if interlace != 0:
        raise ValueError("interlaced PNG is not supported")
    if depth not in (8, 16):
        raise ValueError("unsupported bit depth %d" % depth)

    channels = {0: 1, 2: 3, 4: 2, 6: 4}.get(colour)
    if channels is None:
        raise ValueError("unsupported colour type %d" % colour)

    sample_bytes = 2 if depth == 16 else 1
    bpp = channels * sample_bytes
    stride = width * bpp
    raw = zlib.decompress(bytes(idat))

    out = bytearray(height * stride)
    prev = bytearray(stride)
    src = 0
    for y in range(height):
        filter_type = raw[src]
        src += 1
        line = bytearray(raw[src:src + stride])
        src += stride
        if filter_type == 1:      # Sub
            for i in range(bpp, stride):
                line[i] = (line[i] + line[i - bpp]) & 0xFF
        elif filter_type == 2:    # Up
            for i in range(stride):
                line[i] = (line[i] + prev[i]) & 0xFF
        elif filter_type == 3:    # Average
            for i in range(stride):
                left = line[i - bpp] if i >= bpp else 0
                line[i] = (line[i] + ((left + prev[i]) >> 1)) & 0xFF
        elif filter_type == 4:    # Paeth
            for i in range(stride):
                a = line[i - bpp] if i >= bpp else 0
                b = prev[i]
                c = prev[i - bpp] if i >= bpp else 0
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                if pa <= pb and pa <= pc:
                    pred = a
                elif pb <= pc:
                    pred = b
                else:
                    pred = c
                line[i] = (line[i] + pred) & 0xFF
        elif filter_type != 0:
            raise ValueError("bad filter type %d on row %d" % (filter_type, y))
        out[y * stride:(y + 1) * stride] = line
        prev = line

    return width, height, channels, sample_bytes, bytes(out)


def check(path):
    width, height, channels, sample_bytes, pixels = load_png(path)
    stride = width * channels * sample_bytes

    def sample(x, y, channel):
        i = y * stride + (x * channels + channel) * sample_bytes
        return pixels[i]  # high byte is enough for both 8 and 16 bit

    if channels >= 3:
        r_at, g_at, b_at = 0, 1, 2
    else:
        r_at = g_at = b_at = 0      # grey
    alpha_at = channels - 1 if channels in (2, 4) else None

    total = 0
    lit = 0
    brightest = 0
    levels = set()
    count = 0
    step = 3   # every third pixel is plenty and keeps it quick
    for y in range(0, height, step):
        row = y * stride
        for x in range(0, width, step):
            base = row + x * channels * sample_bytes
            a = pixels[base + alpha_at * sample_bytes] if alpha_at is not None else 255
            lum = (pixels[base + r_at * sample_bytes] * 54
                   + pixels[base + g_at * sample_bytes] * 183
                   + pixels[base + b_at * sample_bytes] * 19) // 256
            lum = lum * a // 255
            total += lum
            count += 1
            if lum > LIT_LEVEL:
                lit += 1
            if lum > brightest:
                brightest = lum
            if len(levels) < 64:
                levels.add(lum // 4)

    mean = total / count if count else 0.0
    lit_share = lit / count if count else 0.0

    print("size        %dx%d" % (width, height))
    print("mean        %.2f  (need >= %.1f)" % (mean, MIN_MEAN))
    print("lit share   %.4f  (need >= %.4f)" % (lit_share, MIN_LIT))
    print("brightest   %d  (need >= %d)" % (brightest, MIN_MAX))
    print("levels      %d" % len(levels))

    problems = []
    if width < MIN_WIDTH or height < MIN_HEIGHT:
        problems.append("the screenshot is too small to be a phone screen")
    if mean < MIN_MEAN:
        problems.append("the screen is almost black")
    if lit_share < MIN_LIT:
        problems.append("almost no lit pixels: the picture is blank")
    if brightest < MIN_MAX:
        problems.append("nothing bright on screen")
    if len(levels) < 4:
        problems.append("the frame is a flat colour")

    if problems:
        print("FAIL: " + "; ".join(problems))
        return 1
    print("OK: the screenshot shows the app and its picture")
    return 0


def main():
    if len(sys.argv) != 2:
        print("usage: check_screenshot.py <file.png>")
        return 2
    try:
        return check(sys.argv[1])
    except Exception as error:      # noqa: BLE001 - report anything as a failure
        print("FAIL: could not read the screenshot: %s" % error)
        return 1


if __name__ == "__main__":
    sys.exit(main())
