import re, sys

SRC = "demo/index.html"
core = open("tools/ascii-core.js").read()
app = open("tools/demo-app.js").read()

old = open(SRC).read()
arts = re.findall(r'"data:image/[^"]+"', old)
if len(arts) < 3:
    sys.exit("no art found in demo/index.html")
# Keep the GIF that shipped in the app as the fourth artwork, as a data URL so
# the demo runs offline. Take it from the old page if it is there, else encode
# the GIF resource.
import base64
if len(arts) >= 4:
    gif = arts[3]
else:
    raw = open("app/src/main/res/raw/sample_loop.gif", "rb").read()
    gif = '"data:image/gif;base64,' + base64.b64encode(raw).decode("ascii") + '"'
arts = arts[:3]

for i, a in enumerate(arts):
    app = app.replace("__ART%d__" % i, a)
app = app.replace("__ART3__", gif)

head_end = old.index('<div class="panel">')
script_start = old.index("<script>")
head = old[:head_end]

css_extra = """  .sliderRow { display: flex; justify-content: space-between; align-items: baseline;
    font-size: 10px; letter-spacing: .2em; color: var(--dim); margin: 14px 2px 4px; }
  .sliderRow .sv { color: var(--amber); letter-spacing: .1em; }
  input.range { -webkit-appearance: none; appearance: none; width: 100%; height: 26px;
    background: transparent; margin: 0; }
  input.range::-webkit-slider-runnable-track { height: 3px; background: #1e2a33; border-radius: 2px; }
  input.range::-moz-range-track { height: 3px; background: #1e2a33; border-radius: 2px; }
  input.range::-webkit-slider-thumb { -webkit-appearance: none; appearance: none;
    width: 16px; height: 16px; margin-top: -6.5px; border-radius: 50%;
    background: var(--amber); border: none; }
  input.range::-moz-range-thumb { width: 16px; height: 16px; border-radius: 50%;
    background: var(--amber); border: none; }
  .gridinfo { font-size: 10px; letter-spacing: .08em; color: #46525c; margin: 2px 2px 0; }
</style>"""

head = head.replace("</style>", css_extra)

panel = """<div class="panel">
    <div class="label">ARTWORK</div>
    <div class="row" id="artRow"></div>

    <div class="row" style="margin-top:8px">
      <button class="wide" id="importBtn">IMPORT FROM PHONE</button>
    </div>
    <input type="file" id="fileInput" accept="image/*" hidden>

    <div class="label">PICTURE</div>
    <div class="sliderRow"><span>DENSITY</span><span class="sv" id="densityOut"></span></div>
    <input type="range" id="density" class="range">
    <div class="sliderRow"><span>CONTRAST</span><span class="sv" id="contrastOut"></span></div>
    <input type="range" id="contrast" class="range">
    <div class="sliderRow"><span>BRIGHTNESS</span><span class="sv" id="brightnessOut"></span></div>
    <input type="range" id="brightness" class="range">
    <div class="gridinfo" id="gridInfo"></div>

    <div class="label">COLOUR</div>
    <div class="row" id="colorRow"></div>

    <div class="label">ANIMATION</div>
    <div class="row" id="intensityRow"></div>

    <div class="label">CLOCK LINE</div>
    <div class="row"><button id="clockBtn">ON</button></div>

    <div class="row" style="margin-top:10px">
      <button class="wide" id="replayBtn">REPLAY INTRO</button>
    </div>

    <p class="note">
      The same converter as the Android live wallpaper. It runs offline in your browser.
    </p>
  </div>
</div>

<script>
"""

out = head + panel + core + "\n</script>\n<script>\n" + app + "\n</script>\n</body>\n</html>\n"
open(SRC, "w").write(out)
print("wrote", SRC, len(out), "bytes")
