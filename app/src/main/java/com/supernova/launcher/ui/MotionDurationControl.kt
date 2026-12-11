package com.supernova.launcher.ui

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.launcher.R
import com.supernova.launcher.data.CustomTransition
import java.util.Locale

// Shared Global-vs-Custom duration picker for motion builders (drawer open,
// folder open, unlock, nested folder). 0 = follow global Animation speed;
// 50..5000 = exact duration in ms. Slider snaps to 100 ms steps; tapping the
// readout opens a numeric dialog for exact millisecond entry.
class MotionDurationControl(
    private val context: Context,
    ink: Int,
    inkSoft: Int,
    accent: Int,
    private val defaultCustomMs: Int = 400,
    private val onChanged: (Int) -> Unit
) {
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private val globalChip = Chip(context, null, com.google.android.material.R.attr.chipStyle).apply {
        id = View.generateViewId()
        text = context.getString(R.string.motion_duration_global)
        isCheckable = true
    }
    private val customChip = Chip(context, null, com.google.android.material.R.attr.chipStyle).apply {
        id = View.generateViewId()
        text = context.getString(R.string.motion_duration_custom)
        isCheckable = true
    }
    private val hintText = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(inkSoft)
        setPadding(0, dp(4), 0, 0)
    }
    private val valueText = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(accent)
        paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG
        setPadding(dp(10), dp(6), dp(4), dp(6))
        isClickable = true
        isFocusable = true
    }
    private val seekBar = SeekBar(context).apply {
        max = CustomTransition.MAX_DURATION_MS - CustomTransition.MIN_DURATION_MS
    }
    private val customRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(8), 0, 0)
        addView(seekBar, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(valueText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    val view: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val group = ChipGroup(context).apply {
            isSingleSelection = true
            isSelectionRequired = true
            addView(globalChip)
            addView(customChip)
        }
        addView(group)
        addView(hintText)
        addView(customRow)
    }

    private var currentMs = 0
    private var lastCustomMs = defaultCustomMs.coerceIn(
        CustomTransition.MIN_DURATION_MS,
        CustomTransition.MAX_DURATION_MS
    )
    private var syncing = false

    init {
        globalChip.setOnClickListener {
            if (syncing) return@setOnClickListener
            apply(0, notify = true)
        }
        customChip.setOnClickListener {
            if (syncing) return@setOnClickListener
            apply(lastCustomMs, notify = true)
        }
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            private fun snapped(progress: Int): Int {
                if (progress <= 0) return CustomTransition.MIN_DURATION_MS
                val raw = CustomTransition.MIN_DURATION_MS + progress
                val rounded = ((raw + SNAP_MS / 2) / SNAP_MS) * SNAP_MS
                return rounded.coerceIn(CustomTransition.MIN_DURATION_MS, CustomTransition.MAX_DURATION_MS)
            }

            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser || syncing) return
                val ms = snapped(progress)
                valueText.text = format(ms)
            }

            override fun onStartTrackingTouch(bar: SeekBar) = Unit

            override fun onStopTrackingTouch(bar: SeekBar) {
                if (syncing) return
                val ms = snapped(bar.progress)
                apply(ms, notify = true)
            }
        })
        valueText.setOnClickListener { showInputDialog() }
        sync(0)
    }

    fun sync(durationMs: Int) {
        val clean = if (durationMs <= 0) 0 else durationMs.coerceIn(
            CustomTransition.MIN_DURATION_MS,
            CustomTransition.MAX_DURATION_MS
        )
        apply(clean, notify = false)
    }

    private fun apply(durationMs: Int, notify: Boolean) {
        syncing = true
        currentMs = durationMs
        val isCustom = durationMs > 0
        if (isCustom) lastCustomMs = durationMs
        globalChip.isChecked = !isCustom
        customChip.isChecked = isCustom
        hintText.setText(if (isCustom) R.string.motion_duration_custom_hint else R.string.motion_duration_global_hint)
        customRow.visibility = if (isCustom) View.VISIBLE else View.GONE
        if (isCustom) {
            seekBar.progress = durationMs - CustomTransition.MIN_DURATION_MS
            valueText.text = format(durationMs)
        }
        syncing = false
        if (notify) onChanged(durationMs)
    }

    private fun showInputDialog() {
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(lastCustomMs.toString())
            setSelection(text.length)
            hint = context.getString(R.string.motion_duration_input_hint)
        }
        val pad = dp(20)
        val wrap = FrameLayout(context).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.motion_duration_title)
            .setView(wrap)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val parsed = input.text?.toString()?.trim()?.toIntOrNull() ?: return@setPositiveButton
                val clamped = parsed.coerceIn(CustomTransition.MIN_DURATION_MS, CustomTransition.MAX_DURATION_MS)
                apply(clamped, notify = true)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    companion object {
        private const val SNAP_MS = 100

        fun format(ms: Int): String =
            if (ms >= 1000 && ms % 1000 == 0) {
                String.format(Locale.US, "%d s (%d ms)", ms / 1000, ms)
            } else if (ms >= 1000) {
                String.format(Locale.US, "%.2f s", ms / 1000f)
            } else {
                "$ms ms"
            }

        // Preview step per 16 ms frame: honors custom duration when set, or
        // defaults to ~800 ms loop when following global speed.
        fun previewStep(durationMs: Int, slowMo: Boolean = false): Float {
            val base = if (durationMs > 0) (16f / durationMs.toFloat()).coerceIn(0.003f, 0.35f) else 0.02f
            return if (slowMo) (base * 0.25f).coerceAtLeast(0.001f) else base
        }
    }
}
