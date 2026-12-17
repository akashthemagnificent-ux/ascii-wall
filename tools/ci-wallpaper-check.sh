#!/usr/bin/env bash
# Proves the wallpaper line on API 30, where the AOSP live picker still works.
# The style is applied only when the service logs "applied fit=", and that one
# line is the proof; nothing here counts a picture as proof.
set -uo pipefail
cd "$(dirname "$0")/.."

OUT=ci-output
mkdir -p "$OUT"
LOG="$OUT/wallpaper-log.txt"
: > "$LOG"

say() { echo "$@" | tee -a "$LOG"; }

PKG=com.ash.asciiwall
CLS="$PKG.AsciiWallpaperService"
EXTRA=android.service.wallpaper.extra.LIVE_WALLPAPER_COMPONENT

nodes() { sed 's/<node /\n<node /g' "$1" | grep '^<node '; }

focus() {
  adb shell dumpsys window 2>/dev/null | grep -E 'mCurrentFocus' | head -1 | tr -d '\r'
}

# Prints the text, content-desc and bounds of every node, and saves the tree.
dump_ui() {
  adb shell rm -f /sdcard/ui.xml >/dev/null 2>&1
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb shell cat /sdcard/ui.xml 2>/dev/null | tr -d '\r' > "$OUT/ui-$1.xml"
  say "--- nodes on $1 ---"
  nodes "$OUT/ui-$1.xml" | while read -r line; do
    t=$(printf '%s' "$line" | sed -n 's/.*text="\([^"]*\)".*/\1/p')
    d=$(printf '%s' "$line" | sed -n 's/.*content-desc="\([^"]*\)".*/\1/p')
    b=$(printf '%s' "$line" | sed -n 's/.*bounds="\([^"]*\)".*/\1/p')
    if [ -n "$t$d" ]; then say "node: text=[$t] desc=[$d] bounds=$b"; fi
  done
}

# Prints "x1 y1 x2 y2" of the first node that holds the words, or nothing.
bounds_of() {
  nodes "$OUT/ui-$1.xml" | grep -i -- "$2" | head -1 | \
    sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p'
}

tap_bounds() {
  set -- $1
  x=$(( ($1 + $3) / 2 ))
  y=$(( ($2 + $4) / 2 ))
  say "tap $x $y"
  adb shell input tap "$x" "$y"
}

# Waits up to $1 seconds for the service to say what it drew.
wait_applied() {
  end=$(( $(date +%s) + $1 ))
  while [ "$(date +%s)" -lt "$end" ]; do
    line=$(adb logcat -d -s AsciiWall:I 2>/dev/null | grep 'applied fit=' | tail -1 | tr -d '\r')
    if [ -n "$line" ]; then echo "$line"; return 0; fi
    sleep 3
  done
  return 1
}

say "=== install and start ==="
adb install -r -t app/build/outputs/apk/debug/app-debug.apk 2>&1 | tail -2 | tee -a "$LOG"
adb shell am start -n "$PKG/.MainActivity" 2>&1 | tee -a "$LOG"
sleep 5
adb logcat -c || true

i=0
shown=""
for cmd in \
  "start -n com.android.wallpaper.livepicker/.LiveWallpaperPreview -a android.service.wallpaper.CHANGE_LIVE_WALLPAPER --ecn $EXTRA $PKG $CLS" \
  "start -a android.service.wallpaper.CHANGE_LIVE_WALLPAPER --ecn $EXTRA $PKG $CLS" \
  "start -a android.service.wallpaper.LIVE_WALLPAPER_CHOOSER"
do
  i=$((i + 1))
  say "=== attempt $i: am $cmd ==="
  # shellcheck disable=SC2086
  adb shell am $cmd 2>&1 | tee -a "$LOG"
  sleep 8
  f=$(focus)
  say "focus: $f"
  adb exec-out screencap -p > "$OUT/wallpaper-$i.png" 2>/dev/null
  case "$f" in
    *wallpaper*|*livepicker*) shown="$i"; break ;;
  esac
done

if [ -z "$shown" ]; then
  say "no wallpaper screen came to the front after three attempts"
  exit 1
fi

say "=== the wallpaper screen is attempt $shown ==="
dump_ui "$shown"

# The chooser lists the wallpapers; open our row first if it is there.
row=$(bounds_of "$shown" "ASCII Wall")
if [ -n "$row" ]; then
  say "our row is on the screen"
  tap_bounds "$row"
  sleep 5
  dump_ui "$shown"
fi

button=$(bounds_of "$shown" "Set wallpaper")
if [ -z "$button" ]; then
  button=$(bounds_of "$shown" "SET WALLPAPER")
fi
if [ -z "$button" ]; then
  say "FAIL: no Set wallpaper button on the screen, and no point is guessed"
  exit 1
fi
tap_bounds "$button"
sleep 4
say "=== wait up to 60 s for the service ==="
line=$(wait_applied 60)
if [ -z "$line" ]; then
  say "FAIL: the wallpaper service logged no applied style in 60 s"
  adb shell dumpsys wallpaper 2>/dev/null | grep -i asciiwall | tee -a "$LOG"
  exit 1
fi

adb exec-out screencap -p > "$OUT/wallpaper-${shown}-after.png" 2>/dev/null
say "dumpsys wallpaper:"
adb shell dumpsys wallpaper 2>/dev/null | grep -i asciiwall | tee -a "$LOG"
say "applied lines:"
adb logcat -d -s AsciiWall:I 2>/dev/null | grep 'applied fit=' | tail -3 | tee -a "$LOG"

# ---- P4: the service reads motion, intensity and battery saver from prefs,
# and it logs that the wallpaper is active.
say "=== P4: service style inputs and wallpaper active ==="
act=""
for i in $(seq 1 10); do
  act=$(adb logcat -d -s AsciiWall:I 2>/dev/null | grep 'wallpaper active' | tail -1 | tr -d '\r')
  [ -n "$act" ] && break
  sleep 2
done
mot=$(adb logcat -d -s AsciiWall:I 2>/dev/null | grep 'motion=.* intensity=' | tail -1 | tr -d '\r')
sav=$(adb logcat -d -s AsciiWall:I 2>/dev/null | grep 'battery saver ' | tail -1 | tr -d '\r')
say "motion line: ${mot:-none}"
say "saver line: ${sav:-none}"
say "active line: ${act:-none}"
if [ -z "$mot" ]; then
  say "FAIL: the wallpaper service logged no motion/intensity line"
  exit 1
fi
if [ -z "$sav" ]; then
  say "FAIL: the wallpaper service logged no battery saver line"
  exit 1
fi
if [ -z "$act" ]; then
  say "FAIL: the wallpaper service logged no 'wallpaper active' line"
  exit 1
fi
printf '%s\n' "$mot" "$sav" "$act" >> "$LOG"
say "SERVICE INPUTS PROVEN: motion/intensity, battery saver, wallpaper active"
say "WALLPAPER PROVEN: $line"

# ---- Screen off: the engine must stop posting frames, then resume on wake.
frames() {
  adb logcat -d -s AsciiWall:I 2>/dev/null | grep 'engine frames=' | tail -1 | tr -d '\r' | \
    sed -n 's/.*engine frames=\([0-9]*\).*/\1/p'
}

say "=== screen off: frame count must stop and then grow again ==="
f0=""
for i in $(seq 1 10); do
  f0=$(frames)
  [ -n "$f0" ] && break
  sleep 2
done
say "engine frames before screen off: ${f0:-none}"
if [ -z "$f0" ]; then
  say "FAIL: no engine frames= line before screen off"
  exit 1
fi
adb shell input keyevent 26
sleep 8
f1=$(frames)
say "engine frames after screen off + 8 s: ${f1:-none}"
if [ -z "$f1" ]; then
  say "FAIL: no engine frames= line after screen off"
  exit 1
fi
sleep 8
f2=$(frames)
say "engine frames after screen off + 16 s: ${f2:-none}"
if [ -z "$f2" ]; then
  say "FAIL: no engine frames= line while screen off"
  exit 1
fi
if [ "$f2" -ne "$f1" ]; then
  say "FAIL: engine frames grew while the screen was off ($f1 -> $f2)"
  exit 1
fi
adb shell input keyevent 224
sleep 8
adb shell wm dismiss-keyguard >/dev/null 2>&1 || true
adb shell input keyevent 82 >/dev/null 2>&1 || true
f3=$(frames)
for i in $(seq 1 6); do
  if [ -n "$f3" ] && [ "$f3" -gt "$f2" ]; then break; fi
  sleep 2
  adb shell wm dismiss-keyguard >/dev/null 2>&1 || true
  f3=$(frames)
done
say "engine frames after wake: ${f3:-none}"
if [ -z "$f3" ]; then
  say "FAIL: no engine frames= line after wake"
  exit 1
fi
if [ "$f3" -le "$f2" ]; then
  say "FAIL: engine frames did not grow after wake ($f2 -> $f3)"
  exit 1
fi
if ! adb logcat -d -s AsciiWall:I 2>/dev/null | grep -q 'engine paused screen off'; then
  say "FAIL: no 'engine paused screen off' line in logcat"
  exit 1
fi
if ! adb logcat -d -s AsciiWall:I 2>/dev/null | grep -q 'engine resumed'; then
  say "FAIL: no 'engine resumed' line in logcat"
  exit 1
fi
say "SCREEN OFF PROVEN: before=$f0 off8=$f1 off16=$f2 wake=$f3"
exit 0
