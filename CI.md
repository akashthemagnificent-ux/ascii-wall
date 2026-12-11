# Checks that run on GitHub

The project has three checks. Two run on a normal computer. One runs on a real
Android emulator. Only GitHub can run the emulator one, because it needs
`/dev/kvm` and a Linux machine with that device. The cloud machine used to write
this code has no `/dev/kvm`, so the emulator check was never started here.

## What each check does

| Check | Where | What it proves |
| --- | --- | --- |
| `./gradlew assembleDebug` | any computer | the app compiles and the APK is built |
| `./gradlew testDebugUnitTest` | any computer | the preview view draws a real picture on the JVM; PNGs land in `screenshots/` |
| `.github/workflows/android-emulator.yml` | GitHub only | the APK installs on Android 15, the settings screen opens, and a real device screenshot is not blank |

## What the emulator workflow does

File: `.github/workflows/android-emulator.yml`

1. Runs on `ubuntu-latest`, when you push to `main` or `master`, or when you
   start it by hand.
2. Sets up Java 17, Gradle and the Android SDK.
3. Opens `/dev/kvm` for the runner user (the udev rule in the workflow), so the
   emulator runs fast.
4. Builds the APK with `./gradlew assembleDebug`.
5. Boots one emulator: API 35, x86_64, `google_apis`, profile `pixel_6`,
   animations off, no window (a headless GPU: `swiftshader_indirect`).
6. Installs the APK, opens `MainActivity`, waits 12 seconds, then takes a real
   device screenshot with `adb exec-out screencap -p` and saves the logcat.
7. Runs `tools/check_screenshot.py` on that screenshot. The job fails when the
   screen is almost black, has almost no lit pixels, or has nothing bright on
   it — the same test as the JVM screenshots, done on pixels of a real device.
8. Runs the instrumented tests (`connectedDebugAndroidTest`) only if
   `app/src/androidTest` holds any test file. Today it does not, so that step
   prints a skip message.
9. Uploads the APK, `screen.png`, `logcat.txt` and any test report as the
   artifact `ascii-wall-emulator-check`. It uploads them even when a step fails.

One device, one API level, no matrix. One run takes about 10 to 15 minutes.

## How to run it by hand

On GitHub:

1. Open the repository.
2. Tap **Actions**.
3. Tap **Android emulator check** in the left list.
4. Tap **Run workflow**, then the green **Run workflow** button.
5. Wait. Then open the finished run and download
   **ascii-wall-emulator-check** at the bottom of the page.

That download gives you:

- `app-debug.apk` — the APK that was tested on the emulator
- `screen.png` — the real device screenshot; look at it
- `logcat.txt` — the device log, for a crash or an error

If `screen.png` looks black, the check fails and the artifact is still there so
you can look at the bad frame.

## What Ash still has to do

The code is not on GitHub yet, so the workflow has never run.

1. Make a free account at [github.com](https://github.com).
2. Make a new **public** repository (free). Do not add a README.
3. Upload the project: the folders `app`, `gradle`, `.github`, `demo` and the
   files `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`,
   `gradlew`, `gradlew.bat`. Keep the `.github` folder: it holds the workflows.
4. Open **Settings → Actions → General** and make sure **Allow all actions and
   reusable workflows** is selected. Actions are on by default for a new public
   repository.
5. Open **Actions**, choose **Android emulator check**, and run it once by hand.

The older workflow `.github/workflows/build-apk.yml` still builds the APK and
puts it in **Releases** on every push.

## Running the same emulator check on your own computer

You need Linux with `/dev/kvm`, the Android SDK and an emulator image:

```
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -W -n com.ash.asciiwall/.MainActivity
adb exec-out screencap -p > screen.png
python3 tools/check_screenshot.py screen.png
```

`python3 tools/check_screenshot.py` needs no extra packages.
