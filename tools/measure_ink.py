#!/usr/bin/env python3
"""Measures how much ink a rendered picture puts on screen.

    python3 tools/measure_ink.py screenshots/preview-builtin1-mono-1080x2400.png

Ink density is the share of pixels in the picture area that carry glyph light
(luma over 40/255, which is well above the background). The bright share is the
part of that ink that sits at 200/255 or more: a big bright share means the
light end of the ramp has clipped into a solid block.
"""
import sys

from PIL import Image


def measure(path: str) -> dict:
    im = Image.open(path).convert("L")
    w, h = im.size
    # The clock line sits below 88% of the height; leave it out.
    body = im.crop((0, 0, w, int(h * 0.88)))
    px = list(body.getdata())
    n = len(px)
    lit = [v for v in px if v > 40]
    ink = len(lit) / n
    total = sum(px) / n
    bright = sum(1 for v in lit if v >= 200) / len(lit) if lit else 0.0
    top = sum(1 for v in lit if v >= 240) / len(lit) if lit else 0.0
    # The face: the middle band of the picture, where the subject sits.
    face = im.crop((int(w * 0.2), int(h * 0.18), int(w * 0.8), int(h * 0.5)))
    fp = list(face.getdata())
    flit = [v for v in fp if v > 40]
    return {
        "file": path,
        "size": f"{w}x{h}",
        "mean": round(total, 2),
        "ink": round(ink * 100, 2),
        "face_ink": round(len(flit) / len(fp) * 100, 2),
        "face_mean": round(sum(fp) / len(fp), 1),
        "bright_share": round(bright * 100, 1),
        "top_share": round(top * 100, 1),
        "levels": len({v for v in px if v > 40}),
    }


def main() -> None:
    for path in sys.argv[1:]:
        m = measure(path)
        print(
            f"{m['file']}: size {m['size']} mean {m['mean']} "
            f"ink {m['ink']}% (face {m['face_ink']}%) face-mean {m['face_mean']} "
            f"bright {m['bright_share']}% of ink, near-white {m['top_share']}%, "
            f"levels {m['levels']}"
        )


if __name__ == "__main__":
    main()
