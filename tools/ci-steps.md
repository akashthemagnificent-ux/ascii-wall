# Walkthrough steps

The emulator walkthrough saves one picture per step. After every style tap it
checks that the switch or pill really took the tap, and it checks the preview
pixels after every style step. Fit and glyph steps must change 1 % of the crop.
An effect draws thin lines or a soft light on the glyph strokes, so it must
change 10 % of the lit pixels. A group switch is a baseline, not a change, and
scanlines and glow are turned off first so the effect baseline is plain. A
control below the fold is scrolled into view before the tap.

The style steps run twice: with the preview still (the strict crop diffs), then
the same taps played back on a live preview, which first goes back to Studio,
where the app's own frame-rate log is read.

| steps | what they show |
| --- | --- |
| 1-4 | Home, Library, the built-in long-press sheet, Studio |
| 5-16 | Fit FILL/FIT/TOP, the five glyph sets, the three effects, still |
| 17-28 | The same taps played back with the preview live |
| then | Save preset LOOK1, Library Presets, apply it, undo, redo |
| then | Fold and open the sheet by its handle, Settings, the wallpaper |
| last | Home again, and the 15 s clip with three frames |
