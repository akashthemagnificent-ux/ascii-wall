# Checks that run on GitHub

Repository: https://github.com/akashthemagnificent-ux/ascii-wall

The emulator check has run on a real Android emulator and passed: run
48804926515, 11 December 2026, commit `1e37fa8`. The screenshot shows the app
with the ASCII portrait, the artwork row and the three sliders. The crash
buffer was empty.

## Piece 3b: the preview repaints by itself

The Studio preview used to wait for the ticker. A style change now goes through
`AsciiPreviewView.showStyle(style)`, which applies the style, restarts the
animation and calls `invalidate()`. Studio and Home both call it.

Pixel numbers from `StylePixelTest` (`./gradlew testDebugUnitTest`, 29 tests,
0 failed), on a fixed 540x900 frame, share of pixels that changed by more than
10 of 255:

| Change | Share |
| --- | --- |
| Fit FILL to FIT | 0.2030 |
| Fit FIT to TOP | 0.1187 |
| Fit FILL to TOP | 0.1505 |
| Glyph ramp, ASCII to BRAILLE | 0.0455 to 0.5540 |
| Scanlines off to on (strength 90) | 0.0346 |
| Glow off to on (strength 20) | 0.1247 |
| Vignette off to on | 0.0492 |

The vignette was too weak to see (0.02% of the frame). Its gradient now uses a
radius of `max(w, h) * 0.62` and stops at 0.25, 0.55 and 1.0, so it reads 4.9%.

On the emulator, `tools/preview_diff.py` compares the preview crop
(70, 320, 940, 560) between steps and fails when it is under 1%. The same
comparison on the old build (run 49044793285) read 0.0004 for FILL to FIT and
0 for FIT to TOP, the other ramp and every effect: the preview never repainted.
After the fix, still-mode runs read FILL to FIT 0.1562, FIT to TOP 0.0370 and
the five ramps 0.0175, 0.0173, 0.0490, 0.0452 and 0.0167 (runs 49155618400,
49157290469, 49158855679, 49160346227).

The effect steps are the open item: scanlines at their default strength change
only 0.16% of the crop, under the 1% gate. The walkthrough now drags each
strength up before it takes the shot, and checks that every switch and pill
shows as chosen after the tap. That change is in `tools/ci-walkthrough.py` but
the emulator run that proves it has not finished yet.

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

## The four-screen shell (piece 1 of v2)

The emulator job now also walks the app with real taps:

- `tools/ci-walkthrough.py` reads the view tree with `uiautomator dump`, finds a
  control by its text or its content description, and taps its centre. No
  coordinates are written down by hand, so a moved control is still found.
- It saves `step1-home.png`, `step2-library.png`, `step3-studio.png`,
  `step4-studio-changed.png` and `step5-settings.png`.
- On the Studio screen it drags the first slider (Density) with `input swipe`
  and then taps the **Colour MINT** chip.
- It records 12 s of the Home screen with `screenrecord`, pulls the file as
  `home-motion.mp4`, and cuts three stills: `motion-frame1..3.png`.
- The script fails when a picture is missing, when a picture is blank
  (`tools/check_screenshot.py`), or when `logcat.txt` holds a `FATAL EXCEPTION`.
- All of it is in the `ascii-wall-emulator-check` artifact.

The JVM screenshots of the same screens come from
`AppShellScreenshotTest`: `screenshots/app-home.png`, `app-home-empty.png`,
`app-library.png`, `app-library-empty.png`, `app-library-presets.png`,
`app-library-sheet.png`, `app-add-sheet.png`, `app-library-error.png`,
`app-studio.png`, `app-studio-changed.png` and `app-settings.png`.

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

## The run that checked the four-screen shell

GitHub Actions run **49019133566**
(https://github.com/akashthemagnificent-ux/ascii-wall/actions/runs/49019133566),
commit `2f25225`, job status **success**. The machine was a Pixel 6 emulator
with Android 15. Every step shows `success`, including `ffmpeg`, `build` and
`emulator`.

| Step | File in `screenshots/` | Mean | Lit | Brightest |
|---|---|---|---|---|
| 1 Home | `emulator-step1-home.png` | 30.0 | 0.144 | 255 |
| 2 Library | `emulator-step2-library.png` | 13.0 | 0.037 | 255 |
| 3 Studio | `emulator-step3-studio.png` | 21.1 | 0.075 | 255 |
| 4 Studio, changed | `emulator-step4-studio-changed.png` | 25.9 | 0.110 | 255 |
| 5 Settings | `emulator-step5-settings.png` | 18.9 | 0.050 | 255 |
| 6 Home, live again | `emulator-step6-home-after.png` | 26.2 | 0.138 | 255 |
| Video frame 1 | `emulator-motion-frame1.png` | 24.6 | 0.137 | 255 |
| Video frame 2 | `emulator-motion-frame2.png` | 24.5 | 0.137 | 255 |
| Video frame 3 | `emulator-motion-frame3.png` | 24.6 | 0.137 | 255 |

Mean is the average brightness of the picture from 0 to 255. Lit is the share
of pixels above 24. Brightest is the brightest pixel.

- The video `home-motion.mp4` is 1,270,576 bytes and 1080x2400.
- Frame 1 and frame 3 differ in 1.59 % of their pixels, so the picture moves.
- `logcat.txt` holds 0 lines with `FATAL EXCEPTION`, and `crash.txt` is empty
  (0 bytes).

### Two problems that this run found, and the fix

1. **A sample picked on Home did not show in the Library.** The button now
   calls `Repo.ensureInLibrary`, so step 2 shows the card `AFTER HOURS`.
2. **A slow launcher put an "Application Not Responding" dialog in front of
   the app.** `tools/ci-emulator-check.sh` now waits for
   `sys.boot_completed`, closes the dialog, and asks for the app window again.

## The run that matched the locked design

GitHub Actions run **49031987705**
(https://github.com/akashthemagnificent-ux/ascii-wall/actions/runs/49031987705),
commit `0bae9cb`, job status **success**. Every step shows `success`, including
`ffmpeg`, `build` and `emulator`.

| Step | File in `screenshots/` | Mean | Lit | Brightest |
|---|---|---|---|---|
| 1 Home | `emulator-step1-home.png` | 28.5 | 0.154 | 255 |
| 2 Library | `emulator-step2-library.png` | 16.0 | 0.061 | 255 |
| 3 Studio | `emulator-step3-studio.png` | 25.3 | 0.108 | 255 |
| 4 Studio, changed | `emulator-step4-studio-changed.png` | 25.6 | 0.108 | 255 |
| 5 Settings | `emulator-step5-settings.png` | 17.6 | 0.050 | 255 |
| 6 Home, live again | `emulator-step6-home-after.png` | 27.1 | 0.147 | 255 |
| Video frame 1 | `emulator-motion-frame1.png` | 25.2 | 0.142 | 255 |
| Video frame 2 | `emulator-motion-frame2.png` | 25.2 | 0.141 | 255 |
| Video frame 3 | `emulator-motion-frame3.png` | 22.5 | 0.105 | 255 |

- The clip `home-motion.mp4` is 1,214,166 bytes. It holds a change from Home to
  Studio and back, so the cross-fade, the preview morph and the nav pill slide
  are all in it.
- `logcat.txt` holds 0 lines with `FATAL EXCEPTION`; `crash.txt` is 0 bytes.

### What this run fixed, by number

1. Home preview is a rounded card (28) with 8 dp art inset and a 22 dp inner
   radius, with the LIVE pill, the art name and the readout inside it.
2. Every screen has the same header: **ASCII WALL** eyebrow and the title.
3. The recent strip is fixed 96 dp cards with the name under the art, plus a
   trailing `+` card.
4. Library grid is two columns, 16 dp gap, 20 dp tiles, 12 dp art inset, name
   and type inside the card, 2 dp accent ring on the current art.
5. Round 48 dp accent `+` at the top right of the Library.
6. Art/Presets is a 40 dp pill, accent fill on the selected part.
7. Hint line under the grid.
8. Studio preview card with the "art name · frame NNNN" caption inside it.
9. Three group pills (Style / Colour / Motion) instead of one long scroll.
10. Sheet is card fill, 26 dp top corners, 40 x 4 handle at 40 % muted, drag to
    dismiss, and the content is clipped, so no row peeks past the fold.
11. Colour chips are 56 dp with a 12 dp radius and a 2 dp accent ring with a
    2 dp gap on the chosen one; the size never changes.
12. Settings scroll ends 96 dp above the nav, so no row hides under it.
13. Floating nav: 20 dp sides, 12 dp above the system bar, 64 dp tall, pill
    radius, accent icon and label on a tinted pill that slides in 200 ms.
14. All colours, radii, spaces and type sizes are in `Theme.kt`.
15. Tab change is a 180 ms cross-fade plus an 8 dp rise, the preview morphs
    between Home and Studio, buttons press to 0.97, slider knobs grow to 1.15
    with a haptic tick in the same frame.
16. Muted text is `#8B8B98`, which is 5.6:1 on the card and 6.0:1 on the page.
