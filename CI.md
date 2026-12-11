# Checks that run on GitHub

Repository: https://github.com/akashthemagnificent-ux/ascii-wall

The emulator check has run on a real Android emulator and passed: run
48804926515, 11 December 2026, commit `1e37fa8`. The screenshot shows the app
with the ASCII portrait, the artwork row and the three sliders. The crash
buffer was empty.

## What each check does

| Check | Where | What it proves |
| --- | --- | --- |
| `./gradlew assembleDebug` | any computer | the app compiles and the APK is built |
| `./gradlew testDebugUnitTest` | any computer | the preview view draws a real picture on the JVM; PNGs land in `screenshots/` |
| `.github/workflows/android-emulator.yml` | GitHub | the APK installs on Android 15, the app opens in front, and a real device screenshot is not blank |

## What the emulator workflow does

File: `.github/workflows/android-emulator.yml`

Job 1, `emulator`:

1. Runs on `ubuntu-latest`, on every push to `main`, or by hand.
2. Sets up Java 17 and Gradle. It uses the Android SDK that the runner already
   has; a separate SDK setup step is not needed.
3. Opens `/dev/kvm` (the udev rule), so the emulator runs fast.
4. Builds the APK with `./gradlew assembleDebug` and keeps `build.log`.
5. Boots one emulator: API 35, x86_64, `google_apis`, profile `pixel_6`,
   animations off, no window, headless GPU `swiftshader_indirect`.
6. Runs `tools/ci-emulator-check.sh` on that emulator. The script installs the
   APK, closes dialogs left by other apps, opens `MainActivity`, waits until the
   app window is in front, takes the screenshot with `adb exec-out screencap`,
   and saves `logcat.txt` and the crash buffer.
7. Runs `tools/check_screenshot.py` on that screenshot. The job fails when the
   screen is almost black, has almost no lit pixels, or has nothing bright.
8. Runs the instrumented tests only if `app/src/androidTest` has any test file.
   Today it does not, so that step prints a skip message.
9. Uploads the APK, `screen.png`, `logcat.txt`, `crash.txt` and `status.txt` as
   the artifact `ascii-wall-emulator-check`, even when a step fails.

Job 2, `collect`:

1. Runs after job 1, even when job 1 fails.
2. Downloads the artifact and the log of each job of the run.
3. Pushes both to the branch `ci-artifacts`.

One device, one API level, no matrix. One run takes about 6 to 10 minutes.

## How to read a run

On GitHub:

1. Open the repository.
2. Tap **Actions**.
3. Tap **Android emulator check**.
4. Open the newest run and read the log.

Without a login, get the same files from the branch `ci-artifacts`:

```
git clone -b ci-artifacts https://github.com/akashthemagnificent-ux/ascii-wall.git ci-result
```

- `ci-output/screen.png` — the real device screenshot; look at it
- `ci-output/logcat.txt` — the device log
- `ci-output/crash.txt` — the crash buffer; empty means no crash
- `ci-output/status.txt` — the result of every step
- `logs/` — the full log of each job

## Notes from the first runs

- `android-actions/setup-android@v3` failed on the runner. The runner has the
  SDK already, so the workflow only prints `ANDROID_HOME`.
- The emulator action runs each line of `script:` as its own command. A
  multi-line block with `{ ... }` fails. All the work is in
  `tools/ci-emulator-check.sh`, and `script:` calls that one file.
- The first good screenshot had a "Pixel Launcher isn't responding" dialog over
  the picture. It came from the launcher, not from this app. The script now
  presses Back on such a dialog and fails when the app window is not in front,
  so the screenshot always shows the app.

## Runs after the ramp and GIF update

- Run `48833448655` on commit `61cc07f`: every step succeeded (checkout, java,
  gradle, sdk, kvm, build, emulator).
- `screen.png` shows the app with the new **IMPORT PHOTO OR GIF** button and four
  artwork tiles (the fourth is the built-in GIF). The picture is the built-in
  portrait at 140 columns. No dialog, no blank screen.
- `crash.txt` is empty and `logcat.txt` has no `FATAL EXCEPTION` line.
- The update reached `main` through a one-time workflow, because the machine that
  built it has no git credential. That workflow is deleted again.

## Run after the GIF fill fix

- Run `48840971672` on commit `63d3f94`: every step succeeded.
- `screen.png` shows the app in front with the portrait filling the preview, the
  new helix GIF tile in the artwork row and the **IMPORT PHOTO OR GIF** button.
- `crash.txt` is empty and `logcat.txt` has no `FATAL EXCEPTION` line.
- The fix: the crop now uses the shape of the screen, not the shape of the
  sample grid. A grid cell is about 1 : 1.53, so the old crop stretched every
  picture downwards and left bands at the top and bottom of a GIF.

## How to run it by hand

On GitHub: **Actions → Android emulator check → Run workflow**.

On a Linux computer with `/dev/kvm`:

```
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -W -n com.ash.asciiwall/.MainActivity
adb exec-out screencap -p > screen.png
python3 tools/check_screenshot.py screen.png
```
