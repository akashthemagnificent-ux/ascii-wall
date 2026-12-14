adb logcat -c || true
# Start the app on the Home screen, so the dynamics handle area is not collapsed
# over the save row when the run begins.
adb shell am start -W -n com.ash.asciiwall/.MainActivity
