package org.gridfield.app.map

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.roundToInt

internal class TerrainControls(
    private val context: Context,
    frame: FrameLayout,
    topStart: LinearLayout,
    changeMode: (Boolean) -> Unit,
    adjustPitch: (Double) -> Unit,
    showSample: () -> Unit
) {
    private val accent = 0xFFCEF591.toInt()
    private val pale = 0xFFF0F4EA.toInt()
    private val muted = 0xFFB6C9BD.toInt()
    private val dark = 0xFF102117.toInt()
    private val density = context.resources.displayMetrics.density
    private val flat = label("2D", 13).apply {
        contentDescription = "2D map"
        setOnClickListener { changeMode(false) }
    }
    private val terrain = label("3D", 13).apply {
        contentDescription = "3D terrain"
        setOnClickListener { changeMode(true) }
    }
    private val mode = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        background = panel(0xEA14241D.toInt(), 14, 0xB8415F4E.toInt())
        setPadding(dp(3), dp(3), dp(3), dp(3))
        addView(flat, LinearLayout.LayoutParams(dp(49), dp(42)))
        addView(terrain, LinearLayout.LayoutParams(dp(49), dp(42)))
    }

    private val previewTitle = label("Mount Rainier", 17).apply {
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        setTextColor(pale)
        setPadding(dp(9), 0, dp(7), 0)
        visibility = View.GONE
        isFocusable = false
    }
    private val sampleLabel = label("Explore Mount Rainier", 13).apply {
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        setTextColor(accent)
        setPadding(dp(10), 0, dp(8), 0)
        setOnClickListener { showSample() }
    }
    private val pitchText = label("56°", 12).apply { setTextColor(accent) }
    private val slider = SeekBar(context).apply {
        contentDescription = "Terrain tilt"
        max = 72
        progress = 56
        thumbTintList = ColorStateList.valueOf(accent)
        progressTintList = ColorStateList.valueOf(accent)
        progressBackgroundTintList = ColorStateList.valueOf(0xFF466052.toInt())
        setPadding(dp(3), 0, dp(3), 0)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, value: Int, fromUser: Boolean) {
                if (fromUser) {
                    pitchText.text = "$value°"
                    adjustPitch(value.toDouble())
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
        })
    }

    private val controls = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(8), dp(7), dp(8), dp(6))
        background = panel(0xED14251D.toInt(), 15, 0xC24F6A58.toInt())
        val pitchRow = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label("Tilt", 12).apply { setTextColor(muted) }, LinearLayout.LayoutParams(dp(36), -1))
            addView(slider, LinearLayout.LayoutParams(0, -1, 1f))
            addView(pitchText, LinearLayout.LayoutParams(dp(33), -1))
        }
        addView(previewTitle, LinearLayout.LayoutParams(-1, dp(33)))
        addView(pitchRow, LinearLayout.LayoutParams(-1, dp(42)))
        addView(View(context).apply { setBackgroundColor(0xCB3D5646.toInt()) }, LinearLayout.LayoutParams(-1, dp(1)))
        addView(sampleLabel, LinearLayout.LayoutParams(-1, dp(45)))
        visibility = View.GONE
    }

    init {
        topStart.addView(mode, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(7) })
        frame.addView(controls, FrameLayout.LayoutParams(dp(192), -2, Gravity.START or Gravity.BOTTOM).apply {
            marginStart = dp(12)
            // Attribution remains readable even on narrow screens with taller notices.
            bottomMargin = dp(45)
        })
        select(false, false)
    }

    fun select(enabled: Boolean, sample: Boolean) {
        styleTab(flat, !enabled)
        styleTab(terrain, enabled)
        controls.visibility = if (enabled) View.VISIBLE else View.GONE
        previewTitle.visibility = if (sample) View.VISIBLE else View.GONE
        sampleLabel.text = if (sample) "Return to map" else "Explore Mount Rainier"
        sampleLabel.contentDescription = sampleLabel.text
    }

    fun setPitch(value: Double) {
        val rounded = value.roundToInt()
        if (slider.progress != rounded) slider.progress = rounded
        if (pitchText.text.toString() != "$rounded°") pitchText.text = "$rounded°"
    }

    private fun styleTab(tab: TextView, selected: Boolean) {
        tab.isSelected = selected
        tab.setTextColor(if (selected) dark else pale)
        val background = if (selected) panel(accent, 11) else panel(0x00000000, 11)
        tab.background = RippleDrawable(ColorStateList.valueOf(if (selected) 0x31121915 else 0x35CCF584),
            background, panel(-1, 11))
    }

    private fun label(value: String, size: Int) = TextView(context).apply {
        text = value
        textSize = size.toFloat()
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER
        isFocusable = true
    }

    private fun panel(color: Int, radius: Int, border: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (border != null) setStroke(dp(1), border)
    }

    private fun dp(value: Int) = (value * density).roundToInt()
}
