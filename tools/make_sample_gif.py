#!/usr/bin/env python3
"""Builds the sample GIF that ships inside the app.

A slowly turning globe of dots, drawn with depth shading so the ASCII pass has
real light and dark to work with. Run from the repo root:

    python3 tools/make_sample_gif.py

Writes app/src/main/res/raw/sample_loop.gif and, for the JVM test that checks
the decoder, app/src/test/resources/sample_loop_luma.txt.
"""
import math
import os

from PIL import Image, ImageDraw, ImageFilter

W, H = 160, 260          # stored size of one frame
SS = 3                   # supersample while drawing, then shrink
FRAMES = 16
DELAY_MS = 90
OUT_GIF = "app/src/main/res/raw/sample_loop.gif"
OUT_LUMA = "app/src/test/resources/sample_loop_luma.txt"


def draw_frame(index: int) -> Image.Image:
    w, h = W * SS, H * SS
    img = Image.new("RGB", (w, h), (4, 7, 10))
    glow = Image.new("RGB", (w, h), (0, 0, 0))
    gd = ImageDraw.Draw(glow)
    cy, cx = h * 0.42, w * 0.5
    radius = min(w, h) * 0.34

    # Soft light behind the globe, so the background is not pure black.
    for k in range(6, 0, -1):
        r = radius * (1.0 + 0.22 * k)
        gd.ellipse([cx - r, cy - r, cx + r, cy + r], fill=(3, 6, 9 + k))
    glow = glow.filter(ImageFilter.GaussianBlur(radius * 0.25))
    img = Image.blend(img, glow, 0.85)

    d = ImageDraw.Draw(img)
    ang = index / FRAMES * 2 * math.pi
    tilt = 0.42
    dots = []
    for lat_deg in range(-84, 85, 12):
        lat = math.radians(lat_deg)
        for lon_deg in range(0, 360, 12):
            lon = math.radians(lon_deg) + ang
            # sphere point, then a small tilt about x
            x = math.cos(lat) * math.sin(lon)
            y0 = math.sin(lat)
            z0 = math.cos(lat) * math.cos(lon)
            y = y0 * math.cos(tilt) - z0 * math.sin(tilt)
            z = y0 * math.sin(tilt) + z0 * math.cos(tilt)
            if z < -0.55:
                continue
            depth = (z + 0.55) / 1.55          # 0 back .. 1 front
            luma = int(30 + 215 * depth ** 1.5)
            px = cx + x * radius
            py = cy - y * radius
            rr = (1.0 + 1.8 * depth) * SS
            d.ellipse([px - rr, py - rr, px + rr, py + rr], fill=(luma, luma, int(luma * 0.86)))

    # A scan line travelling down: motion the eye can follow.
    scan_y = (index / FRAMES) * (h * 1.2) - h * 0.1
    for k in range(28):
        y = scan_y - k * SS * 1.6
        if 0 <= y < h:
            a = (1.0 - k / 28.0) ** 2 * 0.5
            d.line([0, y, w, y], fill=(int(10 * a), int(26 * a), int(30 * a)), width=SS)

    return img.resize((W, H), Image.LANCZOS)


def main() -> None:
    frames = [draw_frame(i) for i in range(FRAMES)]
    os.makedirs(os.path.dirname(OUT_GIF), exist_ok=True)
    # Only 32 colours: the app reads luminance, and this keeps the file small.
    quantized = [f.quantize(colors=16, method=Image.MEDIANCUT).convert("P") for f in frames]
    quantized[0].save(
        OUT_GIF,
        save_all=True,
        append_images=quantized[1:],
        duration=DELAY_MS,
        loop=0,
        optimize=True,
        disposal=2,
    )
    print(f"{OUT_GIF}: {os.path.getsize(OUT_GIF)} bytes, {FRAMES} frames, {DELAY_MS} ms")

    # Reference luminance for the decoder test: an 8 x 8 block mean per frame,
    # read back from the file we just wrote, so it is the real GIF content.
    saved = Image.open(OUT_GIF)
    with open(OUT_LUMA, "w", encoding="utf-8") as fh:
        fh.write(f"frames {saved.n_frames}\n")
        fh.write(f"delay {DELAY_MS}\n")
        for i in range(saved.n_frames):
            saved.seek(i)
            fr = saved.convert("RGB")
            small = fr.convert("L").resize((8, 8), Image.BOX)
            vals = ["%d" % v for v in small.getdata()]
            fh.write(f"frame {i} " + " ".join(vals) + "\n")
    print(f"{OUT_LUMA}: written")


if __name__ == "__main__":
    main()
