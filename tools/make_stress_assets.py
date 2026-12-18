#!/usr/bin/env python3
"""Makes the two big files for the P5 stress check.

Writes a 3000 x 3000 PNG and a 6 s animated GIF (10 fps, 60 frames) with
ffmpeg. Both stay far under the app's 64 MB file limit, so the check proves
the decoder and renderer path, not the size-limit message.

Usage: python3 tools/make_stress_assets.py <output-dir>

Prints one line per file and returns (photo_path, gif_path, seconds) from
make(). The files are generated on the runner for each run, not stored in
the repo.
"""

import os
import subprocess
import sys

PHOTO = "stress-photo.png"
GIF = "stress-loop.gif"
GIF_SECONDS = 6
GIF_FPS = 10
LIMIT = 64 * 1024 * 1024


def _run(cmd):
    r = subprocess.run(cmd, shell=True, capture_output=True, text=True)
    if r.returncode != 0:
        raise SystemExit("command failed: %s\n%s%s" % (cmd, r.stdout, r.stderr))
    return (r.stdout + r.stderr).strip()


def make(out):
    os.makedirs(out, exist_ok=True)
    photo = os.path.join(out, PHOTO)
    gif = os.path.join(out, GIF)

    _run('ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=3000x3000:rate=1" '
         '-frames:v 1 "%s"' % photo)
    _run('ffmpeg -y -loglevel error -f lavfi -i '
         '"testsrc2=size=180x240:rate=%d:duration=%d" '
         '-vf "split[s0][s1];[s0]palettegen=max_colors=32[p];'
         '[s1][p]paletteuse" -loop 0 "%s"' % (GIF_FPS, GIF_SECONDS, gif))

    for path in (photo, gif):
        if not os.path.exists(path) or os.path.getsize(path) < 5000:
            raise SystemExit("the stress asset was not written: " + path)
        if os.path.getsize(path) > LIMIT:
            raise SystemExit("the stress asset is over the app limit: " + path)

    dur = _run('ffprobe -v error -show_entries format=duration -of csv=p=0 "%s"' % gif)
    try:
        seconds = float(dur.splitlines()[-1].strip())
    except (ValueError, IndexError):
        raise SystemExit("could not read the GIF duration: %r" % dur)
    if seconds < 5.0 or seconds > 10.0:
        raise SystemExit("the GIF is %.1f s, not 5-10 s" % seconds)

    print("stress photo: %s (%d bytes)" % (photo, os.path.getsize(photo)))
    print("stress GIF: %s (%d bytes, %.1f s)" % (gif, os.path.getsize(gif), seconds))
    return photo, gif, seconds


if __name__ == "__main__":
    make(sys.argv[1] if len(sys.argv) > 1 else "ci-output/stress-assets")
