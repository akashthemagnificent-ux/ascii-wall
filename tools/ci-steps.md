# Walkthrough steps

The emulator walkthrough saves one picture per step and checks the preview
pixels after every style step. A group switch is a baseline, not a change, and
scanlines and glow are turned off first so the effect baseline is plain.

The style steps run twice. First with the app started with `still`, where the
preview draws one frame and stops: the taps are recorded there, and the crop
diffs are strict because nothing moves. Then the same taps are played back on a
live preview, and the frame rate the app logs is read from logcat.

| steps | what they show |
| --- | --- |
| 1-4 | Home, Library, the built-in long-press sheet, Studio |
| 5-19 | Fit FILL/FIT/TOP, the five glyph sets, the three effects, still |
| 20-34 | The same taps played back with the preview live |
| then | Save preset LOOK1, Library Presets, apply it, undo, redo |
| then | Fold and open the sheet by its handle, Settings, the wallpaper |
| last | Home again, and the 15 s clip with three frames |

Every style step prints the number of changed pixels in the preview crop, and
the run fails when that number is too small.
