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
| last | Home again, the 15 s effects clip, and the P3 clips `motion-drift-home.mp4` and `motion-wave.mp4` |

The P3 motion controls are found once with the preview still, then the app is
started live and the recorded taps and sheet swipes are replayed, because a
view dump never returns on a moving preview. The P3 clips record DRIFT on Home
and WAVE on Home, 12 s each, saved in `ci-output`.
