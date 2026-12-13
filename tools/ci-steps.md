# Walkthrough steps

The emulator walkthrough saves one picture per step and checks the preview
pixels after every style step. It runs the style steps twice: once with the
preview live, once with the app started with `still`, where nothing moves.

| steps | what they show |
| --- | --- |
| 1-4 | Home, Library, the built-in long-press sheet, Studio |
| 5-19 | Fit FILL/FIT/TOP, the five glyph sets, the three effects, live |
| 20-34 | The same steps again with the preview still (the strict check) |
| then | Save preset LOOK1, Library Presets, apply it, undo, redo |
| then | Fold and open the sheet by its handle, Settings, the wallpaper |
| last | Home again, and the 15 s clip with three frames |

Every style step prints the number of changed pixels in the preview crop, and
the run fails when that number is too small.
