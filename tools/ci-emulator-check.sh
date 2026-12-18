#!/usr/bin/env bash
# Runs on the emulator inside the GitHub runner.
set -euo pipefail
cd "$(dirname "$0")/.."

# The run uses tools/ci-walkthrough.py exactly as it is in the repo. Nothing is
# restored and nothing is patched at run time. The file is about 20 KB and
# imports its driver, so a cut copy is caught here. A stub was 558 bytes.
if [ "$(wc -c < tools/ci-walkthrough.py)" -lt 15000 ] || ! grep -q "ci_screen" tools/ci-walkthrough.py; then
  echo "tools/ci-walkthrough.py is a stub ($(wc -c < tools/ci-walkthrough.py) bytes), so the run cannot go ahead"
  exit 1
fi

PART="${CI_PART:-all}"
echo "walkthrough part: $PART"
mkdir -p ci-output

# The check installs the release APK, not the debug one, so the shipped build
# path is what gets proven on the emulator.
APK=app/build/outputs/apk/release/app-release.apk
if [ ! -f "$APK" ]; then
  echo "MISSING release APK: $APK"
  exit 1
fi
echo "installing the release APK: $APK"
adb install -r "$APK"
version=$(timeout 30 adb shell dumpsys package com.ash.asciiwall | grep -m1 versionName | tr -d '\r' || true)
echo "installed package: $version"
case "$version" in
  *versionName=2.0.0*) ;;
  *)
    echo "FAIL: the installed APK is not versionName 2.0.0 ($version)"
    exit 1
    ;;
esac
pkgflags=$(timeout 30 adb shell dumpsys package com.ash.asciiwall | grep -m1 pkgFlags | tr -d '\r' || true)
echo "package flags: $pkgflags"
if echo "$pkgflags" | grep -q DEBUGGABLE; then
  echo "FAIL: the installed APK is debuggable, not a release build"
  exit 1
fi
echo "release APK v2.0.0 installed (not debuggable)"

# Keep the screen awake and past the lock screen.
timeout 30 adb shell wm dismiss-keyguard || true
timeout 30 adb shell input keyevent 82 || true
timeout 30 adb shell svc power stayon true || true

# Close anything another app left open. The launcher sometimes shows an ANR
# dialog, and that dialog would sit on top of our picture.
timeout 30 adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS || true
timeout 30 adb shell input keyevent 4 || true

timeout 30 adb logcat -c || true

# Drop the Sheet peek state: the app starts with the sheet collapsed.
# Open it, then every step of the run works on an open sheet.
timeout 30 adb shell input tap 540 1560 || true
sleep 2

# Plain start, never "am start -W": -W waits for the first frame for ever when
# the app stops drawing, and that hung the whole check for 40 minutes.
echo "--- starting the app ---"
timeout 90 adb shell am start -n com.ash.asciiwall/.MainActivity || true

# Wait until our own window is the focused one. Every adb call has its own
# timeout, because "dumpsys window" can take a minute on a slow emulator.
focus=""
for i in $(seq 1 12); do
  focus=$(timeout 25 adb shell "dumpsys window 2>/dev/null | grep -E 'mCurrentFocus' | head -1; dumpsys activity activities 2>/dev/null | grep -E 'ResumedActivity' | head -1" || true)
  case "$focus" in
    *com.ash.asciiwall*) break ;;
  esac
  if echo "$focus" | grep -qiE 'not responding|Application Not Responding'; then
    echo "Dialog in front, pressing Back: $focus"
    timeout 30 adb shell input keyevent 4 || true
  fi
  sleep 3
done
echo "focus after start: $focus"
if ! echo "$focus" | grep -q com.ash.asciiwall; then
  echo "The app window never came to the front."
  timeout 30 adb shell pidof com.ash.asciiwall || echo "the app process is not running"
  timeout 40 adb logcat -d > ci-output/logcat-start.txt || true
  timeout 40 adb logcat -d -b crash > ci-output/crash-start.txt || true
  grep -A 20 "FATAL EXCEPTION" ci-output/logcat-start.txt || true
  timeout 40 adb exec-out screencap -p > ci-output/screen-not-our-app.png || true
  exit 1
fi

# Give the preview time to build and draw.
sleep 10

focus=$(timeout 25 adb shell "dumpsys window 2>/dev/null | grep -E 'mCurrentFocus' | head -1; dumpsys activity activities 2>/dev/null | grep -E 'ResumedActivity' | head -1" || true)
echo "focus before screenshot: $focus"
case "$focus" in
  *com.ash.asciiwall*)
    echo "The app window is in front."
    ;;
  *)
    echo "The app window is not in front, so the screenshot would not show it."
    timeout 40 adb exec-out screencap -p > ci-output/screen-not-our-app.png || true
    exit 1
    ;;
esac

adb exec-out screencap -p > ci-output/screen.png
adb logcat -d > ci-output/logcat.txt || true
adb logcat -d -b crash > ci-output/crash.txt || true

echo "--- screenshot ---"
ls -l ci-output/screen.png

python3 tools/check_screenshot.py ci-output/screen.png

# ---- Walk the four tabs with real taps, and record the motion ------------
# The walkthrough reads the screen before every tap, so it needs about 25
# minutes for both passes. It prints as it goes (python3 -u), so a stop still
# shows where it got to.
echo "--- walkthrough ---"
set +e
timeout 2400 python3 -u tools/ci-walkthrough.py ci-output "$PART"
walk=$?
set -e
if [ "$walk" -ne 0 ]; then
  echo "walkthrough failed with code $walk (124 means it ran out of time)"
  timeout 60 adb shell uiautomator dump /sdcard/ui.xml || true
  timeout 60 adb pull /sdcard/ui.xml ci-output/ui-at-fail.txt || true
  timeout 40 adb exec-out screencap -p > ci-output/screen-at-fail.png || true
  timeout 40 adb logcat -d > ci-output/logcat-at-fail.txt || true
  exit 1
fi

steps=$(ls ci-output/step*.png 2>/dev/null | wc -l)
echo "step pictures: $steps"
# The walk part saves steps 1-38 and 57-59; the depth part saves steps 39-56,
# 57-59 (its own onboarding), 60-65, 66 when the wallpaper is proven, and the
# three stress pictures 67-69.
if [ "$PART" = "walk" ]; then
  min_steps=41
elif [ "$PART" = "depth" ]; then
  min_steps=30
else
  min_steps=31
fi
if [ "$steps" -lt "$min_steps" ]; then
  echo "MISSING: only $steps step pictures (need $min_steps for part $PART), the walkthrough did not finish"
  exit 1
fi
for shot in ci-output/step*.png; do
  echo "--- $shot ---"
  python3 tools/check_screenshot.py "$shot"
done

# The service writes the style during the walkthrough, so the logcat taken at
# the start of the run is too old to hold it.
adb logcat -d > ci-output/logcat-after.txt || true
wallpaper_ok=0
if [ "$PART" != "walk" ]; then
  if grep -qh "AsciiWall.*applied fit=" ci-output/logcat-after.txt ci-output/wallpaper-log.txt 2>/dev/null; then
    echo "--- wallpaper style ---"
    grep -h "AsciiWall.*applied fit=" ci-output/logcat-after.txt ci-output/wallpaper-log.txt | tail -3
    wallpaper_ok=1
  else
    echo "WARNING: the wallpaper service logged no applied style"
    [ -s ci-output/wallpaper-log.txt ] && cat ci-output/wallpaper-log.txt
  fi
fi

if [ "$PART" != "depth" ]; then
  for frame in motion-frame1 motion-frame2 motion-frame3; do
    if [ -s "ci-output/$frame.png" ]; then
      echo "--- $frame ---"
      python3 tools/check_screenshot.py "ci-output/$frame.png"
    else
      echo "MISSING: ci-output/$frame.png"
      exit 1
    fi
  done
fi

adb logcat -d > ci-output/logcat.txt || true
adb logcat -d -b crash > ci-output/crash.txt || true
if grep -q "FATAL EXCEPTION" ci-output/logcat.txt; then
  echo "A crash is in the log:"
  grep -A 20 "FATAL EXCEPTION" ci-output/logcat.txt || true
  exit 1
fi
echo "no FATAL EXCEPTION in logcat"

if find app/src/androidTest -name '*.kt' -o -name '*.java' 2>/dev/null | grep -q .; then
  ./gradlew connectedDebugAndroidTest --no-daemon --stacktrace
else
  echo "No instrumented tests in app/src/androidTest, skipping."
fi

# The wallpaper line is part of the check, so a run without it is not green.
if [ "$PART" != "walk" ]; then
  if [ "${wallpaper_ok:-0}" -ne 1 ]; then
    echo "FAIL: the wallpaper service never logged an applied style, so the wallpaper line is not proven"
    exit 1
  fi
  echo "the wallpaper service applied a style"
fi
