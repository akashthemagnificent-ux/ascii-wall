#!/usr/bin/env bash
# Runs on the emulator inside the GitHub runner.
# The emulator action runs each line of the script on its own, so keep this
# work in one file and call the file with a single line.
set -euo pipefail
cd "$(dirname "$0")/.."

mkdir -p ci-output

adb install -r app/build/outputs/apk/debug/app-debug.apk

# Keep the screen awake and past the lock screen.
adb shell wm dismiss-keyguard || true
adb shell input keyevent 82 || true
adb shell svc power stayon true || true

adb logcat -c || true
adb shell am start -W -n com.ash.asciiwall/.MainActivity
# Give the preview time to build and draw.
sleep 15

adb shell dumpsys window | grep -E 'mCurrentFocus|mFocusedApp' || true
adb exec-out screencap -p > ci-output/screen.png
adb logcat -d > ci-output/logcat.txt || true
adb logcat -d -b crash > ci-output/crash.txt || true

echo "--- screenshot ---"
ls -l ci-output/screen.png

python3 tools/check_screenshot.py ci-output/screen.png

# Run instrumented tests only if the project has any.
if find app/src/androidTest -name '*.kt' -o -name '*.java' 2>/dev/null | grep -q .; then
  ./gradlew connectedDebugAndroidTest --no-daemon --stacktrace
else
  echo "No instrumented tests in app/src/androidTest, skipping."
fi
