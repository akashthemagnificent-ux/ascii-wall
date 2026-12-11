package com.ash.asciiwall

import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

class MainActivity : Activity() {

    private val prefs by lazy { getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE) }
    private lateinit var preview: AsciiPreviewView
    private lateinit var artStrip: LinearLayout
    private lateinit var colorRow: LinearLayout
    private lateinit var intensityRow: LinearLayout
    private lateinit var confirmRow: LinearLayout

    private var artSpec = Prefs.DEFAULT_ART
    private var colorIdx = 0
    private var intensityIdx = 1
    private var columns = Prefs.DEFAULT_COLUMNS
    private var contrast = Prefs.DEFAULT_CONTRAST
    private var brightness = Prefs.DEFAULT_BRIGHTNESS
    private var focusX = Prefs.DEFAULT_FOCUS_X
    private var focusY = Prefs.DEFAULT_FOCUS_Y

    private var pendingSpec: String? = null
    private var pendingFocusX = Prefs.DEFAULT_FOCUS_X
    private var pendingFocusY = Prefs.DEFAULT_FOCUS_Y

    private val bgColor = Color.rgb(5, 7, 10)
    private val panelColor = Color.rgb(12, 17, 23)
    private val strokeColor = Color.rgb(30, 42, 51)
    private val textColor = Color.rgb(232, 238, 244)
    private val dimColor = Color.rgb(122, 136, 148)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadSettings()
        setContentView(buildUi())
        // A picture or GIF shared from another app opens straight here.
        handleShare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShare(intent)
    }

    /** Takes a shared or opened image, if this launch is one. */
    private fun handleShare(intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_VIEW) return
        val uri: Uri? = if (action == Intent.ACTION_SEND) {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        } else {
            intent.data
        }
        if (uri != null) prepareImport(uri)
    }

    override fun onResume() {
        super.onResume()
        preview.start()
        preview.restartAnimation()
    }

    override fun onPause() {
        preview.stop()
        super.onPause()
    }

    private fun loadSettings() {
        artSpec = prefs.getString(Prefs.KEY_ART, Prefs.DEFAULT_ART) ?: Prefs.DEFAULT_ART
        colorIdx = prefs.getInt(Prefs.KEY_COLOR, 0)
        intensityIdx = prefs.getInt(Prefs.KEY_INTENSITY, 1)
        columns = prefs.getInt(Prefs.KEY_COLUMNS, Prefs.DEFAULT_COLUMNS)
        contrast = prefs.getFloat(Prefs.KEY_CONTRAST, Prefs.DEFAULT_CONTRAST)
        brightness = prefs.getFloat(Prefs.KEY_BRIGHTNESS, Prefs.DEFAULT_BRIGHTNESS)
        focusX = prefs.getFloat(Prefs.KEY_FOCUS_X, Prefs.DEFAULT_FOCUS_X)
        focusY = prefs.getFloat(Prefs.KEY_FOCUS_Y, Prefs.DEFAULT_FOCUS_Y)
    }

    // ------------------------------------------------------------------- UI

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics)
            .toInt()

    private fun rounded(fill: Int, stroke: Int? = null, radius: Int = 14): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radius).toFloat()
            setColor(fill)
            if (stroke != null) setStroke(dp(1), stroke)
        }

    private fun label(text: String, top: Int = 22): TextView = TextView(this).apply {
        this.text = text
        setTextColor(dimColor)
        textSize = 11f
        letterSpacing = 0.18f
        typeface = Typeface.MONOSPACE
        setPadding(0, dp(top), 0, dp(8))
    }

    private fun buildUi(): View {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(bgColor)
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(36))
        }
        scroll.addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        root.addView(TextView(this).apply {
            text = "ASCII WALL"
            setTextColor(textColor)
            textSize = 26f
            letterSpacing = 0.24f
            typeface = Typeface.MONOSPACE
        })
        root.addView(TextView(this).apply {
            text = "portrait // live wallpaper"
            setTextColor(dimColor)
            textSize = 12f
            letterSpacing = 0.12f
            typeface = Typeface.MONOSPACE
        })

        // ---- live preview
        val previewHeight = (resources.displayMetrics.heightPixels * 0.44f).toInt().coerceIn(dp(230), dp(420))
        val frame = FrameLayout(this).apply {
            setPadding(dp(1), dp(1), dp(1), dp(1))
            background = rounded(panelColor, strokeColor, 18)
            clipToOutline = true
        }
        preview = AsciiPreviewView(this).apply {
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(17).toFloat())
                }
            }
            clipToOutline = true
        }
        frame.addView(preview, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, previewHeight))
        val frameParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, previewHeight)
        frameParams.topMargin = dp(18)
        root.addView(frame, frameParams)

        // ---- import confirmation
        confirmRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
        }
        val useBtn = button("USE THIS PICTURE", accent = true) { acceptPending() }
        val cancelBtn = button("CANCEL") { cancelPending() }
        val lp1 = LinearLayout.LayoutParams(0, dp(44), 1.6f).apply { topMargin = dp(10); rightMargin = dp(8) }
        val lp2 = LinearLayout.LayoutParams(0, dp(44), 1f).apply { topMargin = dp(10) }
        confirmRow.addView(useBtn, lp1)
        confirmRow.addView(cancelBtn, lp2)
        root.addView(confirmRow)

        // ---- artwork
        root.addView(label("ARTWORK"))
        artStrip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        root.addView(artStrip)
        rebuildArtStrip()

        root.addView(button("IMPORT PHOTO OR GIF") { pickImage() }.apply {
            val p = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48))
            p.topMargin = dp(12)
            layoutParams = p
        })

        // ---- the three sliders that matter
        root.addView(slider("DENSITY", Prefs.MIN_COLUMNS, Prefs.MAX_COLUMNS, columns) { value, label ->
            columns = value
            label.text = "$value COLUMNS"
            prefs.edit().putInt(Prefs.KEY_COLUMNS, value).apply()
            preview.renderer.columns = value
        })
        root.addView(slider("CONTRAST", 60, 180, (contrast * 100).roundToInt()) { value, label ->
            contrast = value / 100f
            label.text = "$value%"
            prefs.edit().putFloat(Prefs.KEY_CONTRAST, contrast).apply()
            preview.renderer.contrast = contrast
        })
        root.addView(slider("BRIGHTNESS", 70, 140, (brightness * 100).roundToInt()) { value, label ->
            brightness = value / 100f
            label.text = "$value%"
            prefs.edit().putFloat(Prefs.KEY_BRIGHTNESS, brightness).apply()
            preview.renderer.brightness = brightness
        })

        // ---- colour
        root.addView(label("COLOUR"))
        colorRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        root.addView(colorRow)
        rebuildColorRow()

        // ---- intensity
        root.addView(label("ANIMATION"))
        intensityRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        root.addView(intensityRow)
        rebuildIntensityRow()

        // ---- clock toggle
        root.addView(label("CLOCK LINE"))
        val clockToggle = chip(if (prefs.getBoolean(Prefs.KEY_CLOCK, true)) "ON" else "OFF", true)
        clockToggle.setOnClickListener {
            val next = !prefs.getBoolean(Prefs.KEY_CLOCK, true)
            prefs.edit().putBoolean(Prefs.KEY_CLOCK, next).apply()
            preview.renderer.showClock = next
            clockToggle.text = if (next) "ON" else "OFF"
        }
        preview.renderer.showClock = prefs.getBoolean(Prefs.KEY_CLOCK, true)
        val clockRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        clockRow.addView(clockToggle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(clockRow)

        // ---- set wallpaper
        root.addView(button("SET LIVE WALLPAPER", accent = true) { openWallpaperPicker() }.apply {
            val p = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56))
            p.topMargin = dp(30)
            layoutParams = p
        })

        root.addView(TextView(this).apply {
            text = "The system picker opens. Choose \"ASCII Wall\" and tap Set wallpaper. " +
                "Your choices here are saved and used straight away."
            setTextColor(dimColor)
            textSize = 12f
            setLineSpacing(dp(3).toFloat(), 1f)
            setPadding(0, dp(14), 0, 0)
        })

        // apply saved state to the preview
        preview.renderer.columns = columns
        preview.renderer.contrast = contrast
        preview.renderer.brightness = brightness
        preview.renderer.color = AsciiColor.of(colorIdx).rgb
        preview.renderer.intensity = Intensity.of(intensityIdx)
        preview.loadArt(artSpec, focusX, focusY)
        return scroll
    }

    /** One slider with its name on the left and its value on the right. */
    private fun slider(
        name: String,
        min: Int,
        max: Int,
        value: Int,
        onChange: (Int, TextView) -> Unit
    ): LinearLayout {
        val holder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(20), 0, dp(2))
        }
        val valueLabel = TextView(this).apply {
            text = ""
            setTextColor(AsciiColor.AMBER.rgb)
            textSize = 11f
            letterSpacing = 0.14f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.END
        }
        head.addView(TextView(this).apply {
            text = name
            setTextColor(dimColor)
            textSize = 11f
            letterSpacing = 0.18f
            typeface = Typeface.MONOSPACE
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(valueLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        holder.addView(head)

        val bar = SeekBar(this).apply {
            this.max = max - min
            progress = (value - min).coerceIn(0, max - min)
            progressTintList = ColorStateList.valueOf(AsciiColor.AMBER.rgb)
            thumbTintList = ColorStateList.valueOf(AsciiColor.AMBER.rgb)
            setPadding(0, dp(4), 0, dp(4))
        }
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                onChange(progress + min, valueLabel)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        holder.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // paint the initial value text
        onChange(value.coerceIn(min, max), valueLabel)
        return holder
    }

    private fun button(text: String, accent: Boolean = false, onClick: () -> Unit): TextView =
        TextView(this).apply {
            this.text = text
            gravity = Gravity.CENTER
            textSize = 13f
            letterSpacing = 0.16f
            typeface = Typeface.MONOSPACE
            setTextColor(if (accent) Color.rgb(8, 10, 12) else textColor)
            background = rounded(if (accent) AsciiColor.AMBER.rgb else panelColor, strokeColor, 14)
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun chip(text: String, selected: Boolean): TextView = TextView(this).apply {
        this.text = text
        gravity = Gravity.CENTER
        textSize = 11f
        letterSpacing = 0.12f
        typeface = Typeface.MONOSPACE
        setTextColor(if (selected) Color.rgb(8, 10, 12) else dimColor)
        background = rounded(if (selected) AsciiColor.AMBER.rgb else panelColor, strokeColor, 12)
        setPadding(dp(10), dp(9), dp(10), dp(9))
        isClickable = true
        isFocusable = true
    }

    private fun chipParams(marginEnd: Int = 8): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            rightMargin = dp(marginEnd)
        }

    private fun rebuildArtStrip() {
        artStrip.removeAllViews()
        Art.builtIn.forEachIndexed { index, art ->
            val item = FrameLayout(this).apply {
                background = rounded(
                    if (artSpec == Art.specFor(index)) Color.rgb(24, 18, 10) else panelColor,
                    if (artSpec == Art.specFor(index)) AsciiColor.AMBER.rgb else strokeColor,
                    12
                )
                setPadding(dp(3), dp(3), dp(3), dp(3))
                clipToOutline = true
            }
            val image = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(thumbnail(art.resId))
                alpha = if (artSpec == Art.specFor(index)) 1f else 0.62f
            }
            item.addView(
                image,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(118))
            )
            item.setOnClickListener { selectArt(Art.specFor(index)) }
            val params = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(8)
            }
            artStrip.addView(item, params)
        }
        val imported = TextView(this).apply {
            text = if (artSpec.startsWith("uri:")) "YOUR\nIMAGE" else "+"
            gravity = Gravity.CENTER
            textSize = if (artSpec.startsWith("uri:")) 11f else 22f
            letterSpacing = 0.1f
            typeface = Typeface.MONOSPACE
            setTextColor(if (artSpec.startsWith("uri:")) Color.rgb(8, 10, 12) else dimColor)
            background = rounded(
                if (artSpec.startsWith("uri:")) AsciiColor.AMBER.rgb else panelColor,
                if (artSpec.startsWith("uri:")) AsciiColor.AMBER.rgb else strokeColor,
                12
            )
            isClickable = true
            setOnClickListener { pickImage() }
        }
        artStrip.addView(imported, LinearLayout.LayoutParams(0, dp(118), 1f))
    }

    private fun thumbnail(resId: Int) = try {
        BitmapFactory.decodeResource(resources, resId, BitmapFactory.Options().apply { inSampleSize = 3 })
    } catch (t: Throwable) {
        null
    }

    private fun rebuildColorRow() {
        colorRow.removeAllViews()
        AsciiColor.entries.forEachIndexed { index, option ->
            val item = chip(option.label, index == colorIdx)
            item.setOnClickListener {
                colorIdx = index
                prefs.edit().putInt(Prefs.KEY_COLOR, index).apply()
                preview.renderer.color = option.rgb
                rebuildColorRow()
            }
            colorRow.addView(item, chipParams())
        }
    }

    private fun rebuildIntensityRow() {
        intensityRow.removeAllViews()
        Intensity.labels.forEachIndexed { index, name ->
            val item = chip(name, index == intensityIdx)
            item.setOnClickListener {
                intensityIdx = index
                prefs.edit().putInt(Prefs.KEY_INTENSITY, index).apply()
                preview.renderer.intensity = Intensity.of(index)
                rebuildIntensityRow()
            }
            intensityRow.addView(item, chipParams())
        }
    }

    private fun selectArt(spec: String) {
        artSpec = spec
        focusX = Prefs.DEFAULT_FOCUS_X
        focusY = Prefs.DEFAULT_FOCUS_Y
        if (spec.startsWith("uri:")) {
            focusX = prefs.getFloat(Prefs.KEY_FOCUS_X, Prefs.DEFAULT_FOCUS_X)
            focusY = prefs.getFloat(Prefs.KEY_FOCUS_Y, Prefs.DEFAULT_FOCUS_Y)
        }
        prefs.edit()
            .putString(Prefs.KEY_ART, spec)
            .putFloat(Prefs.KEY_FOCUS_X, focusX)
            .putFloat(Prefs.KEY_FOCUS_Y, focusY)
            .apply()
        preview.loadArt(spec, focusX, focusY)
        preview.restartAnimation()
        hideConfirm()
        rebuildArtStrip()
    }

    // -------------------------------------------------------------- actions

    private fun pickImage() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try {
            startActivityForResult(intent, REQUEST_IMAGE)
        } catch (t: Throwable) {
            Toast.makeText(this, "No gallery app found on this phone.", Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_IMAGE || resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Throwable) {
        }
        prepareImport(uri)
    }

    /**
     * Reads the photo, finds the face, and shows the result in the preview.
     * The photo is only kept when the user taps USE THIS PHOTO.
     */
    private fun prepareImport(uri: Uri) {
        Toast.makeText(this, "Preparing your picture…", Toast.LENGTH_SHORT).show()
        Thread {
            val source = Art.loadSource(applicationContext, "uri:$uri")
            if (source == null) {
                runOnUiThread {
                    Toast.makeText(this, "That picture could not be read.", Toast.LENGTH_LONG).show()
                }
                return@Thread
            }
            // The crop looks at the first frame; every frame uses the same one,
            // so the subject does not drift while the GIF plays.
            val probe = when (source) {
                is ArtSource.Still -> source.bitmap
                is ArtSource.Anim -> source.frames.firstOrNull()
            }
            if (probe == null) {
                runOnUiThread {
                    Toast.makeText(this, "That picture could not be read.", Toast.LENGTH_LONG).show()
                }
                return@Thread
            }
            val face = FaceFocus.biggestFace(probe)
            val focus = FaceFocus.focusFor(probe, face?.first ?: 0f, face?.second ?: 0f, face != null)
            runOnUiThread {
                pendingSpec = "uri:$uri"
                pendingFocusX = focus.first
                pendingFocusY = focus.second
                when (source) {
                    is ArtSource.Still -> preview.showImage(source.bitmap, focus.first, focus.second)
                    is ArtSource.Anim -> preview.showAnimation(
                        source.frames, source.delays, focus.first, focus.second
                    )
                }
                confirmRow.visibility = View.VISIBLE
            }
        }.start()
    }

    private fun acceptPending() {
        val spec = pendingSpec ?: return
        artSpec = spec
        focusX = pendingFocusX
        focusY = pendingFocusY
        prefs.edit()
            .putString(Prefs.KEY_ART, spec)
            .putFloat(Prefs.KEY_FOCUS_X, focusX)
            .putFloat(Prefs.KEY_FOCUS_Y, focusY)
            .apply()
        pendingSpec = null
        hideConfirm()
        rebuildArtStrip()
        preview.restartAnimation()
        Toast.makeText(this, "Picture set. Tap SET LIVE WALLPAPER when you are ready.", Toast.LENGTH_LONG).show()
    }

    private fun cancelPending() {
        pendingSpec = null
        hideConfirm()
        preview.loadArt(artSpec, focusX, focusY)
        preview.restartAnimation()
    }

    private fun hideConfirm() {
        confirmRow.visibility = View.GONE
    }

    private fun openWallpaperPicker() {
        val component = ComponentName(this, AsciiWallpaperService::class.java)
        val direct = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
            putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component)
        }
        try {
            startActivity(direct)
            return
        } catch (_: Throwable) {
        }
        try {
            startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
        } catch (t: Throwable) {
            Toast.makeText(this, "This phone has no live wallpaper picker.", Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        private const val REQUEST_IMAGE = 41
    }
}
