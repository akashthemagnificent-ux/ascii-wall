# Walkthrough steps

The emulator walkthrough saves one picture per step. After every style tap it
checks that the switch or pill really took the tap, and it checks the preview
pixels after every style step.

* Fit and glyph steps must change 1 % of the preview crop.
* Scanlines and glow must change 10 % of the lit pixels, because they draw
  thin lines or a soft light on the glyph strokes.
* The vignette must change 6 % of the lit ring. On a still preview it must
  leave the middle alone; a live preview moves by itself, so there only the
  ring is the proof.

A group switch is a baseline, not a change, and scanlines and glow are turned
off first so the effect baseline is plain. A control below the fold is scrolled
into view before the tap. A swipe takes 900 ms so the sheet does not fling.

The style steps run twice: first with the app started still (the strict crop
diffs), then live. The live run starts on Home and plays the recorded taps
back, the Studio tab tap first, because a dump never returns on a moving
preview. The app's own frame-rate log is read after that.

The 15 s clip taps points that were looked up while the preview was still, for
the same reason: no dump runs on a moving screen.

| steps | what they show |
| --- | --- |
| 1-4 | Home, Library, the built-in long-press sheet, Studio |
| 5-16 | Fit FILL/FIT/TOP, the five glyph sets, the three effects, still |
| 17-28 | The same taps played back with the preview live |
| then | Save preset LOOK1, Library Presets, apply it, undo, redo |
| then | Fold and open the sheet by its handle, Settings |
| 38-50 | P2 Library depth: new, duplicate, rename, reorder, delete, playlist, schedule |
| 51-53 | P3 Motion DRIFT, WAVE, GLITCH: tap the pill, two pictures 400 ms apart, print the diff (OFF is measured first with no step picture and must be under 0.002; each mode must be over 0.02) |
| 54 | P3 Motion intensity: WAVE with the slider low, then high; print both diffs |
| 55 | P3 Battery saver On: frozen diff under 0.002, `battery saver on cap=10` log, preview fps <= 10 |
| 56 | The wallpaper line (the picker picture) |
| 57-59 | P4 onboarding, first launch: pages 1-3, Next, Next, Start; logs `onboard page=1..3` and `onboard done`; a second launch must not show the intro |
| 60 | P4 share sheet: dark sheet with the rendered art thumbnail and accent frame, `Share image` and `Copy ASCII text` |
| 61 | P4 copy text: toast `Copied`, log `copied text rows=<n>` |
| 62 | P4 share image: 1080x1920 PNG in cache through FileProvider `com.ash.asciiwall.files`, log `export png 1080x1920 bytes=<n>`, system chooser in front, then Back |
| 63 | P4 Home before the wallpaper: no `Wallpaper active` pill, primary button `Set as wallpaper` |
| 64 | P4 Settings Accessibility: `Reduce motion` On, log `reduce motion on`; live Studio preview diff under 0.002 |
| 65 | P4 Settings Accessibility: `Reduce motion` Off, log `reduce motion off` |
| 66 | P4 Home after the wallpaper is proven: `Wallpaper active` pill (when the walkthrough proves the wallpaper) |
| 67 | P5 stress: a generated 3000x3000 PNG imported through the share intent; Home shows `STRESS-PHOTO` and the preview renders it (lit crop and changed from the old art); no crash or ANR |
| 68 | P5 stress: a generated 6 s GIF imported through the share intent; Home shows `STRESS-LOOP` and the preview renders it |
| 69 | P5 stress: the same GIF with the preview live and Motion Off; two pictures 400 ms apart differ by over 0.002 (so the GIF frames move, not the motion effect), the frame-rate log line shows the frame counter running, and logcat has no FATAL EXCEPTION or ANR |
| last | Home again, the 15 s effects clip, and the P3 clips `motion-drift-home.mp4` and `motion-wave.mp4` |

The P3 motion controls are found once with the preview still, then the app is
started live and the recorded taps and sheet swipes are replayed, because a
view dump never returns on a moving preview. The P3 clips record DRIFT on Home
and WAVE on Home, 12 s each, saved in `ci-output`.

## Two Limrun emulators

The Limrun workflow runs two parts at the same time, each on its own Android
15 phone with a fresh app install and app state:

* `walk`: onboarding (57-59), Home and Library, the Studio style steps, the
  preset save/apply/undo/redo, the sheet fold, Settings, the live replay, the
  fps check, steps 1-38 and the 15 s home video with its three frames.
* `depth`: onboarding (57-59) on its own emulator, P2 Library depth (39-50),
  P3 motion (51-55), P4 share/copy/chooser and reduce motion (60-65), the
  wallpaper proof (56), the Home wallpaper pill (66) and the P5 big-file
  stress steps (67-69).

Both parts use the release APK (`app/build/outputs/apk/release/app-release.apk`).
The script reads `versionName=2.0.0` and checks that the installed package is
not debuggable. The release build does not listen to the debug-only hour
broadcast, so the schedule step moves the day/night boundaries with the real
Settings controls until the device's own hour is night.

Both parts wait for the UI node or the log line they need instead of sleeping a
fixed time. The view tree is read in one adb call, and the effect state is read
with as few dumps as possible.

## P4: onboarding, share, wallpaper finish and accessibility

The P4 steps run with real taps on the real view tree and logcat:

* Onboarding runs before the sample is chosen. The first launch must show
  page 1 (`Your photos, as live ASCII art.`), page 2
  (`Studio: fit, colour, glyphs, effects, motion.`) and page 3
  (`Set it as your live wallpaper. It runs on your home and lock screen.`).
  Skip is on pages 1-2, Next on 1-2, Start on page 3. A second launch must
  show no intro.
* Home shows no `Wallpaper active` pill before the wallpaper is set and the
  primary button says `Set as wallpaper`. The pill shows after the wallpaper
  is proven on API 35.
* `Share art` opens the sheet. `Copy ASCII text` logs
  `copied text rows=<n>` and shows the `Copied` toast. `Share image` writes
  the 1080x1920 PNG to cache and opens the system chooser; Back returns to
  the app.
* Settings has the Accessibility group: `Reduce motion` starts Off; turning it On logs `reduce motion on`, freezes the live Studio preview
  (two pictures 400 ms apart differ by under 0.002) and turning it Off logs
  `reduce motion off`. `Show intro again` opens the intro again.
* The API 30 wallpaper check also waits for `wallpaper active` and checks the
  service logged its `motion=... intensity=...` and `battery saver ...` lines.
* Every main control has a content description, for example `Share art`,
  `Open Library`, `Art: AFTER HOURS`, `Motion: Drift`,
  `Intensity 40 percent`, `Preview of AFTER HOURS, live, 30 fps`, and the
  `Reduce motion` row.
