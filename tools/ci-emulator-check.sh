#!/usr/bin/env bash
# Runs on the emulator inside the GitHub runner.
# The emulator action runs each line of the script on its own, so keep this
# work in one file and call the file with a single line.
set -euo pipefail
cd "$(dirname "$0")/.."

mkdir -p ci-output

# ---- Wait until the system has really finished booting, then install ----
adb wait-for-device
booted=""
for i in $(seq 1 60); do
  booted=$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)
  [ "$booted" = "1" ] && break
  sleep 3
done
echo "boot completed: ${booted:-no}"

adb install -r app/build/outputs/apk/debug/app-debug.apk

# Keep the screen awake and past the lock screen.
adb shell wm dismiss-keyguard || true
adb shell input keyevent 82 || true
adb shell svc power stayon true || true

# Close anything another app left open. The launcher sometimes shows an ANR
# dialog, and that dialog would sit on top of our picture.
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS || true
adb shell input keyevent 4 || true

adb logcat -c || true
adb shell am start -W -n com.ash.asciiwall/.MainActivity || true

# Wait until our own window is the focused one. A slow launcher can put an
# "Application Not Responding" dialog in front, so close it and ask for our
# window again until it is the one in front.
focus=""
for i in $(seq 1 45); do
  focus=$(adb shell dumpsys window | grep -E 'mCurrentFocus' | head -1 || true)
  case "$focus" in
    *com.ash.asciiwall*) break ;;
  esac
  if echo "$focus" | grep -qiE 'not responding|Application Not Responding'; then
    echo "Dialog in front, closing it: $focus"
    adb shell input keyevent 4 || true
    sleep 2
    adb shell input keyevent 4 || true
    sleep 2
  fi
  if [ $((i % 5)) -eq 0 ]; then
    echo "asking for the app again (try $i)"
    adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS || true
    adb shell am start -n com.ash.asciiwall/.MainActivity || true
  fi
  sleep 2
done
echo "focus after start: $focus"

# Give the preview time to build and draw.
sleep 10

focus=$(adb shell dumpsys window | grep -E 'mCurrentFocus' | head -1 || true)
echo "focus before screenshot: $focus"
case "$focus" in
  *com.ash.asciiwall*)
    echo "The app window is in front."
    ;;
  *)
    echo "The app window is not in front, so the screenshot would not show it."
    adb exec-out screencap -p > ci-output/screen-not-our-app.png || true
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
echo "--- walkthrough ---"
timeout 600 python3 tools/ci-walkthrough.py ci-output

for shot in step1-home step2-library step3-studio step4-studio-changed step5-settings; do
  if [ ! -s "ci-output/$shot.png" ]; then
    echo "MISSING: ci-output/$shot.png"
    exit 1
  fi
  echo "--- $shot ---"
  python3 tools/check_screenshot.py "ci-output/$shot.png"
done

for frame in motion-frame1 motion-frame2 motion-frame3; do
  if [ -s "ci-output/$frame.png" ]; then
    echo "--- $frame ---"
    python3 tools/check_screenshot.py "ci-output/$frame.png"
  else
    echo "MISSING: ci-output/$frame.png"
    exit 1
  fi
done

adb logcat -d > ci-output/logcat.txt || true
adb logcat -d -b crash > ci-output/crash.txt || true
if grep -q "FATAL EXCEPTION" ci-output/logcat.txt; then
  echo "A crash is in the log:"
  grep -A 20 "FATAL EXCEPTION" ci-output/logcat.txt || true
  exit 1
fi
echo "no FATAL EXCEPTION in logcat"

# Run instrumented tests only if the project has any.
if find app/src/androidTest -name '*.kt' -o -name '*.java' 2>/dev/null | grep -q .; then
  ./gradlew connectedDebugAndroidTest --no-daemon --stacktrace
else
  echo "No instrumented tests in app/src/androidTest, skipping."
fi
