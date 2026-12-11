#!/usr/bin/env python3
"""Builds the sample GIF that ships inside the app, and two GIFs for the tests.

The shipped GIF is drawn in the shape of the screen (9 : 19.5), and its art
reaches the top and bottom edges, so a wallpaper made from it fills the phone
the same way a portrait photo does.

Run from the repo root:

    python3 tools/make_sample_gif.py

Writes:
  app/src/main/res/raw/sample_loop.gif      the art that ships in the app
  app/src/test/resources/gif_square.gif     a square source, art to every edge
  app/src/test/resources/gif_landscape.gif  a 16 : 9 source, art to every edge
  app/src/test/resources/sample_loop_luma.txt  reference for the decoder test
"""
import math
import os

from PIL import Image, ImageDraw, ImageFilter

W, H = 200, 440           # 9 : 19.8, close to a phone screen
SS = 3                    # supersample while drawing, then shrink
FRAMES = 16
DELAY_MS = 90
OUT_GIF = "app/src/main/res/raw/sample_loop.gif"
OUT_LUMA = "app/src/test/resources/sample_loop_luma.txt"
SQUARE_GIF = "app/src/test/resources/gif_square.gif"
LANDSCAPE_GIF = "app/src/test/resources/gif_landscape.gif"


def draw_frame(index: int) -> Image.Image:
    """A double helix of dots, full height, slowly turning."""
    w, h = W * SS, H * SS
    img = Image.new("RGB", (w, h), (4, 7, 10))

    # Soft light behind the helix, so the background is not pure black.
    glow = Image.new("RGB", (w, h), (0, 0, 0))
    gd = ImageDraw.Draw(glow)
    for k in range(5, 0, -1):
        r = w * (0.35 + 0.12 * k)
        gd.ellipse([w * 0.5 - r, h * 0.5 - r * 1.6, w * 0.5 + r, h * 0.5 + r * 1.6],
                   fill=(3, 6, 10 + k))
    glow = glow.filter(ImageFilter.GaussianBlur(w * 0.09))
    img = Image.blend(img, glow, 1.0)

    d = ImageDraw.Draw(img)
    phase = index / FRAMES * 2 * math.pi
    amp = w * 0.32
    turns = 3.6
    dots = []
    for step in range(260):
        t = step / 259.0                      # 0 at the top, 1 at the bottom
        y = t * (h - 1)
        ang = phase + t * turns * 2 * math.pi
        for strand in (0, math.pi):
            z = math.sin(ang + strand)        # depth, -1..1
            x = w * 0.5 + amp * math.cos(ang + strand)
            depth = (z + 1) / 2
            luma = int(26 + 224 * depth ** 1.4)
            rr = (1.6 + 2.6 * depth) * SS
            dots.append((x, y, rr, luma, depth))
    dots.sort(key=lambda q: q[4])             # back dots first
    for x, y, rr, luma, depth in dots:
        d.ellipse([x - rr, y - rr, x + rr, y + rr],
                  fill=(luma, luma, int(luma * 0.86)))

    # A scan line travelling down: motion the eye can follow.
    scan_y = (index / FRAMES) * (h * 1.2) - h * 0.1
    for k in range(30):
        y = scan_y - k * SS * 1.7
        if 0 <= y < h:
            a = (1.0 - k / 30.0) ** 2 * 0.55
            d.line([0, y, w, y], fill=(int(12 * a), int(30 * a), int(34 * a)), width=SS)

    return img.resize((W, H), Image.LANCZOS)


def draw_edge_frame(index: int, w: int, h: int) -> Image.Image:
    """A test picture whose art touches all four edges: a bright border band,
    a turning cross and a pulsing disc in the middle."""
    sw, sh = w * SS, h * SS
    img = Image.new("RGB", (sw, sh), (10, 14, 18))
    d = ImageDraw.Draw(img)
    phase = index / 8 * 2 * math.pi
    # border band, 6% of the short side, clearly lit
    band = int(min(sw, sh) * 0.06)
    d.rectangle([0, 0, sw - 1, sh - 1], outline=(235, 235, 235), width=band)
    # turning cross
    cx, cy = sw * 0.5, sh * 0.5
    r = min(sw, sh) * 0.34
    for k in range(2):
        a = phase + k * math.pi / 2
        d.line([cx - math.cos(a) * r, cy - math.sin(a) * r,
                cx + math.cos(a) * r, cy + math.sin(a) * r],
               fill=(200, 200, 200), width=int(band * 0.8))
    # pulsing disc
    rr = min(sw, sh) * (0.12 + 0.05 * math.sin(phase))
    d.ellipse([cx - rr, cy - rr, cx + rr, cy + rr], fill=(255, 255, 255))
    return img.resize((w, h), Image.LANCZOS)


def save_gif(frames, path: str, delay: int, colours: int) -> None:
    quantized = [f.quantize(colors=colours, method=Image.MEDIANCUT).convert("P") for f in frames]
    os.makedirs(os.path.dirname(path), exist_ok=True)
    quantized[0].save(
        path, save_all=True, append_images=quantized[1:],
        duration=delay, loop=0, optimize=True, disposal=2,
    )
    print(f"{path}: {os.path.getsize(path)} bytes, {len(frames)} frames, {delay} ms")


def main() -> None:
    frames = [draw_frame(i) for i in range(FRAMES)]
    save_gif(frames, OUT_GIF, DELAY_MS, 16)

    # Reference luminance for the decoder test: an 8 x 8 block mean per frame,
    # read back from the file we just wrote, so it is the real GIF content.
    saved = Image.open(OUT_GIF)
    with open(OUT_LUMA, "w", encoding="utf-8") as fh:
        fh.write(f"frames {saved.n_frames}\n")
        fh.write(f"delay {DELAY_MS}\n")
        for i in range(saved.n_frames):
            saved.seek(i)
            small = saved.convert("RGB").convert("L").resize((8, 8), Image.BOX)
            vals = ["%d" % v for v in small.getdata()]
            fh.write(f"frame {i} " + " ".join(vals) + "\n")
    print(f"{OUT_LUMA}: written")

    save_gif([draw_edge_frame(i, 240, 240) for i in range(8)], SQUARE_GIF, 100, 16)
    save_gif([draw_edge_frame(i, 320, 180) for i in range(8)], LANDSCAPE_GIF, 100, 16)


if __name__ == "__main__":
    main()
