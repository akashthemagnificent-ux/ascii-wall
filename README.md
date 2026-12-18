# ASCII Wall

A dark, cinematic live wallpaper for Android. It takes a portrait photo and draws it
with monospace characters. The picture then moves, slowly and quietly.

![Preview](docs/preview.png)

Three portraits are built in, plus one small GIF. You can also use any photo or GIF
from your gallery. The colours are mono, amber, mint and pink.

![Three pictures at the new quality](docs/quality-3up.png)

## Version 2.0.0

ASCII Wall v2.0.0 is the P5 release. It keeps the locked dark theme.

Download the APK: **https://ascii-wall-piex4m.freebuff.site/ascii-wall.apk**
(release build on GitHub: **https://github.com/akashthemagnificent-ux/ascii-wall/releases/download/apk-latest/app-release.apk**).

What v2.0.0 includes:

- An intro on first launch (three pages, Skip or Next, Start on page 3), shown once.
- Library with the Art grid, the Presets tab, rename, duplicate, reorder, delete, a
  playlist with a timer and shuffle, and a day/night schedule.
- Studio with fit FILL/FIT/TOP, five glyph sets, the ink colour, density, dither and
  detail, scanlines, glow and vignette, undo/redo, reset and saved presets.
- Motion DRIFT, WAVE and GLITCH with an intensity slider, a frame-rate cap up to
  60 fps, a 10 fps battery saver, and Reduce motion in Settings.
- Share art as a 1080x1920 PNG through the system chooser, or copy the ASCII text.
- A live wallpaper that applies the same saved style as the app, with a Home
  `Wallpaper active` pill.
- A release APK that is signed with the test key (no minify) and is installed and
  checked on Limrun for every push, next to the JVM screenshot tests.
- A big-file stress check in the emulator run: a 3000x3000 PNG and a 6 s GIF are
  imported through the share path, without a crash or ANR.

The debug APK stays available for the site, and the release APK is attached to the
same GitHub release. Both use the test key, not a store key.

## How the picture is made

The picture is drawn with about 140 characters across, so a face keeps its shape.
Each character is chosen by how much ink it puts on the screen, not by a fixed list
of letters. The app measures every character once, then picks the one whose ink
weight is closest to the brightness of that spot. On an edge, the direction of the
character's stroke breaks the tie, so a jaw line gets a line and a cheek gets dots.

The picture is cropped to the shape of the screen, centred on the subject, and
scaled to cover it. A photo and a GIF use the same rule, so both fill the phone
and neither gets bands at the edges or a stretched shape.

Before that, the photo is auto-levelled, sharpened a little, and given a gentle
contrast curve. The dark background is pushed to empty, so the lit parts of the face
carry the detail. The light end bends over in a soft shoulder instead of clipping,
and ink stops at 85% of the densest character, so a lit cheek keeps its shape instead
of filling in as one bright block. Cell-scale detail is mixed back in, and the light
half of the ramp has extra characters so bright areas step up in small jumps.

---

## 1. Try it right now in your phone browser

Open this link on any phone. No sign-in, no app install:

**https://ascii-wall-piex4m.freebuff.site**

It is the live preview. The same converter and animation as the wallpaper, its own art,
a file picker for your own photos, and all the colour and density options.

The page is also the single file `demo/index.html`. It has no dependencies and works
offline. The hosted copy lives in `site/assets/index.html`.

## 2. Install the app

The ready APK (v2.0.0) is at:

**https://ascii-wall-piex4m.freebuff.site/ascii-wall.apk**

Short link that does the same: **https://ascii-wall-piex4m.freebuff.site/apk**

The release APK is also attached to GitHub:
**https://github.com/akashthemagnificent-ux/ascii-wall/releases/download/apk-latest/app-release.apk**.
The file in this project is [apk/ascii-wall.apk](apk/ascii-wall.apk).

1. Tap one of the links above on your phone. The browser downloads `ascii-wall.apk`.
   The APK is also attached to this chat message, if that is easier.
2. Open your downloads and tap `ascii-wall.apk`. Android asks about installing apps
   from your browser or your file app. Allow it once.
3. If Play Protect shows a warning, choose **Install anyway**. The app is signed with a
   test key, not a store key.
4. Open **ASCII Wall** from your app list.

The app needs Android 8.0 or newer.

## 3. The four screens

A floating bar at the bottom moves between four screens. Each screen keeps its
place when you come back to it. Every screen has the same header: the small line
**ASCII WALL** in mono, then the screen name.

**Home** shows the wallpaper in a rounded card, live, at the size of your screen.
Inside the card are the **LIVE** badge, the art name and the preset with the frame
rate. The button under it opens the system picker: choose **ASCII Wall**, then
**Set wallpaper**. The strip below holds your art; tap a card and the big preview
changes at once, and the last card opens the add sheet. On a fresh phone the
screen starts empty, with **Start with a sample**.

**Library** holds your pictures. The **Art** tab is a grid of two columns, and
every cell is a real mini render. The four built-in samples come first, tagged
**SAMPLE**, then every picture you add; the count on Home is the same number. The
round **+** offers a photo, a GIF, or a sample again. Press and hold a cell: a
sample offers **Duplicate** and **Set as wallpaper**, your own art offers those
and **Rename** and **Delete** as well. A file that is too large says so in plain
words. The **Presets** tab lists the looks with a live mini render; tap one to
apply it, press and hold it to **Rename** or **Delete** it.

**Studio** pins the preview at the top and keeps it drawing while you drag the
controls below. One row of four pills picks the group: **Style**, **Colour**,
**Motion** or **Effect**. Each row shows its value and has a reset arrow, and the
sheet footer has **Reset group** and **Save preset**. **Style** holds the density
sliders, the ink colour, **Fit** (FILL, FIT, TOP), the glyph set (ASCII,
TECHNICAL, BLOCKS, DOTS, BRAILLE), the dither and the detail. **Effect** holds
**Scanlines**, **Glow** and **Vignette**, each with an on/off switch and a 0 to
100 strength. Drag the handle down and the sheet folds to a peek: the pills and
the footer stay, and the preview takes the room. Drag up or tap the handle to
open it again, both ways in 260 ms. The top bar holds **Undo** and **Redo** with
the name of the last step (for example **UNDO FIT**), and **Reset all** is in the
menu at the top right.

Every control in the Studio and the wallpaper read the same saved style, so a
change to the fit, the glyph set or an effect shows on both.

**Settings** has four sections: **Performance** (frame rate, quality),
**Defaults** (start art, default preset), **Backup** (export and import one JSON
file) and **About** (version, sample pack, reset app). Only controls that do
something today are shown.

The design is locked: the colours, radii, gaps and type sizes live in one file,
`app/src/main/java/com/ash/asciiwall/Theme.kt`, and the screens use only those
names.

The look: near-black `#06060A`, off-white text `#F2F2F5` and one accent, lime
`#C8FF4D`. Mono type for names and numbers, a clean sans for controls. Cards have
28 dp corners and sheets 26 dp on the top edge, with 20 dp side margins.

![The four screens](docs/shell.png)

## 4. Use your own photo or GIF

1. In the app, tap the round **+** in the Library. You can also share a picture
   or GIF to the app from another app.
2. Choose a file. Dark pictures with a clear subject and strong light work best.
3. The app turns the photo upright, finds the face, and crops to a portrait shape
   around it. A file over the limit says so and is not loaded.
4. The new art becomes the current art and shows in the Home card at once.
5. Change the density, ink ceiling or dither in the Studio if the picture looks
   too busy.

The app keeps a copy of the permission for that photo, so the wallpaper keeps working
after a restart.

### GIF

An animated GIF plays in the preview and on the wallpaper. Every frame goes through
the same converter at the current density, contrast and brightness, and the GIF keeps
its own frame delays. The intro print-in runs once, then the loop starts.

The app reads GIFs with its own small decoder, so it can keep the real per-frame
delays. Limits, so a wallpaper cannot eat the phone: at most 120 frames, frames are
stored downscaled and all stored frames together stay under 24 MB. The frame that is
on screen is kept as a grid of characters, so scrolling through the loop does no
picture work.

A small GIF ships with the app: pick **SIGNAL LOOP** in the artwork row.

## 5. What the animation does

- **Intro:** a bright scan line prints the picture from top to bottom, then the picture
  settles from bright to its resting brightness.
- **Shimmer:** a soft band travels down the screen and adds a little light to the
  characters it passes. It never changes which character a cell holds, so the picture
  keeps its shape and the band has no visible edge.
- **Glitch:** every few seconds a short tear of three or four slices, then it is gone.
- **Glyph rain:** a few characters fall in the empty, dark parts of the picture.
- **Clock:** a small date and time line at the bottom, on a dark scrim.

Every effect is small. The portrait stays readable at all times.
The frame loop aims at 30 fps and slows itself down when a frame costs too much.

## 6. Get a new APK without a computer

GitHub can build the APK for you. The workflow is already in the project:
`.github/workflows/build-apk.yml`.

Your part:

1. Make an account at [github.com](https://github.com) (free).
2. Make a new repository. Keep it **public** (free) and do not add a README.
3. Add the project files to it. From a phone browser, use
   **Add file → Upload files** on the repository page. Upload the folders
   `app`, `gradle`, `demo`, `.github` and the files `build.gradle.kts`,
   `settings.gradle.kts`, `gradle.properties`, `gradlew`, `gradlew.bat`.
   If the phone uploads no folders, use the GitHub app on a computer later.
4. Open the **Actions** tab. Choose **Build APK**, then **Run workflow**.
5. In about three minutes, open the **Releases** section on the repository page.
   `app-release.apk` (v2.0.0) and `app-debug.apk` are there. Download one on your
   phone and tap it.

The same workflow also puts the APK in the run's **Artifacts** section.

## 7. Build it yourself (for a developer)

```
./gradlew assembleDebug        # APK at app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease      # v2.0.0 release APK at app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest    # draws the preview on the JVM, PNGs in screenshots/
```

Kotlin, Android 8.0 (API 26) minimum, target API 35. The app uses only Android
platform APIs. The tests use Roborazzi and Robolectric with native graphics, so they
run without a phone or an emulator.

The preview tests draw the real `AsciiPreviewView` at 1080x2400 (and 1440x2560) for
each built-in artwork, an imported photo and all four colours. Each test fails when
the frame is blank, too dark, or shows no glyph shapes, and writes a PNG to
`screenshots/`. Look at those PNGs after a change.

| File | Job |
| --- | --- |
| `app/src/main/java/com/ash/asciiwall/AsciiRenderer.kt` | image to characters, plus all animation and drawing |
| `app/src/main/java/com/ash/asciiwall/AsciiWallpaperService.kt` | the live wallpaper engine and its frame loop |
| `app/src/main/java/com/ash/asciiwall/MainActivity.kt` | settings screen |
| `app/src/main/java/com/ash/asciiwall/AsciiPreviewView.kt` | live preview inside the app |
| `app/src/main/java/com/ash/asciiwall/Prefs.kt` | settings, colours, art loading |
| `app/src/main/java/com/ash/asciiwall/FaceFocus.kt` | finds the face, so the crop lands on it |
| `demo/index.html` | offline web preview, the same renderer in JavaScript |
| `site/` | the copy that is hosted: `worker.js`, the manifest and `assets/` (preview page plus APK) |

Tuning lives at the top of `AsciiRenderer.kt`: `glyphPool` (the characters that are
measured and sorted), `columns`, `contrast`, `brightness`, and in the companion object
`LINE_SPACING`, `LOCAL_AMOUNT`, `S_CURVE`, `SHELF`, `DITHER`, `ORIENT_W`,
`REVEAL_SECONDS` and the frame budget in `frameDelayMs`.
`Prefs.DEFAULT_COLUMNS` is 140, the slider runs from 90 to 200.
`Intensity.values` sets how strong every effect is.

The web demo uses the same converter, in `tools/ascii-core.js`. `tools/assemble_demo.py`
puts that file and `tools/demo-app.js` into `demo/index.html`.

The static character picture is rasterised once into a bitmap. Each frame only draws
the moving parts: the reveal edge, the shimmer band rows, the bloom, the glitch slices,
the falling glyphs and the clock. That is what keeps the battery cost low.

## 8. Notes

- The three built-in portraits were generated for this project. They ship inside the
  APK, so the wallpaper never needs the network.
- The app asks for no permissions. It reads only the photo you pick.
- Both the debug APK and the v2.0.0 release APK are signed with the standard
  Android test key. That is fine for installing it yourself. It cannot go to
  Play Store like this.
