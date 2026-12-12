# Emulator tools

Two scripts run inside the GitHub runner, on a Pixel 6 emulator.

- `ci-emulator-check.sh` waits for boot, installs the APK, checks that the app
  window is in front, takes `screen.png`, then calls the walkthrough under a
  ten minute limit and checks every PNG and the logcat.
- `ci-walkthrough.py` taps the real view tree with `uiautomator dump`, so a
  moved or resized control is still found. A slider is found by its content
  description ("Density slider"), a colour chip by "Colour MINT", and the group
  pills by "Show Colour" and the like. It saves `step1-home.png` to
  `step5-settings.png`, records twelve seconds of Home with a tab change in it,
  pulls the clip as `home-motion.mp4`, and cuts `motion-frame1..3.png`.

The clip is about ten seconds long, so the three stills are cut at 2 s, 5 s and
8 s with ffmpeg. Everything lands in the `ascii-wall-emulator-check` artifact
and on the `ci-artifacts` branch.
