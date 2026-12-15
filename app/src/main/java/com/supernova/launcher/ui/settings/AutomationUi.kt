@file:Suppress("LongParameterList", "TooManyFunctions", "MagicNumber")

package com.supernova.launcher.ui.settings

import android.content.Context
import android.util.TypedValue
import android.view.LayoutInflater
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import com.supernova.launcher.R
import com.supernova.launcher.databinding.ItemAutomationConditionRowBinding
import com.supernova.launcher.databinding.ItemAutomationRowBinding
import com.supernova.launcher.databinding.SheetAutomationBinding
import com.supernova.launcher.ui.Sheets
import com.supernova.launcher.ui.dp

// Shared, theme-aware bottom sheet for the automation diagnostics and
// monitors (permission health, history, widget lifecycle, feature map,
// performance, diagnostics, conflict list, macro editor). Keeps the new
// screens consistent with the launcher's existing sheets and settings cards.
object AutomationUi {

    fun sheet(
        context: Context,
        @StringRes title: Int,
        subtitle: CharSequence? = null
    ): Sheet = Sheet(context, context.getString(title), subtitle)

    fun sheetText(
        context: Context,
        title: CharSequence,
        subtitle: CharSequence? = null
    ): Sheet = Sheet(context, title, subtitle)

    fun statusColor(context: Context, ok: Boolean): Int =
        context.getColor(if (ok) R.color.settingsOk else R.color.settingsWarn)

    fun warnColor(context: Context): Int = context.getColor(R.color.settingsWarn)
    fun okColor(context: Context): Int = context.getColor(R.color.settingsOk)
    fun mutedColor(context: Context): Int = context.getColor(R.color.textSecondary)

    class Sheet internal constructor(
        context: Context,
        title: CharSequence,
        subtitle: CharSequence?
    ) {
        private val context = context
        private val inflater = LayoutInflater.from(context)
        val dialog = Sheets.open(context)
        val binding = SheetAutomationBinding.inflate(inflater)

        init {
            dialog.setContentView(binding.root)
            binding.autoTitle.text = title
            setSubtitle(subtitle)
        }

        fun setTitle(text: CharSequence): Sheet = apply { binding.autoTitle.text = text }

        fun setSubtitle(text: CharSequence?): Sheet = apply {
            binding.autoSubtitle.text = text
            binding.autoSubtitle.isVisible = !text.isNullOrBlank()
        }

        fun clear(): Sheet = apply {
            binding.autoContent.removeAllViews()
            refit()
        }

        fun section(@StringRes label: Int): TextView = sectionText(context.getString(label))

        fun sectionText(label: CharSequence): TextView {
            val tv = TextView(context).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_PX, context.resources.getDimension(R.dimen.text_secondary))
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(attrColor(context, R.attr.colorAccentOnRaised))
                setPadding(context.dp(20), context.dp(16), context.dp(20), context.dp(4))
            }
            binding.autoContent.addView(tv)
            return tv
        }

        fun addView(view: android.view.View): android.view.View {
            binding.autoContent.addView(view)
            return view
        }

        fun note(text: CharSequence): TextView {
            val tv = TextView(context).apply {
                this.text = text
                setTextSize(TypedValue.COMPLEX_UNIT_PX, context.resources.getDimension(R.dimen.text_secondary))
                setTextColor(context.getColor(R.color.textSecondary))
                setLineSpacing(0f, 1.15f)
                setPadding(context.dp(20), context.dp(12), context.dp(20), context.dp(12))
            }
            binding.autoContent.addView(tv)
            return tv
        }

        fun row(
            title: CharSequence,
            subtitle: CharSequence? = null,
            @DrawableRes icon: Int? = null,
            iconColor: Int? = null,
            value: CharSequence? = null,
            valueColor: Int? = null,
            @DrawableRes end: Int? = R.drawable.ic_settings_chevron,
            onClick: (() -> Unit)? = null
        ): ItemAutomationRowBinding {
            val row = ItemAutomationRowBinding.inflate(inflater, binding.autoContent, false)
            row.autoRowTitle.text = title
            row.autoRowSubtitle.text = subtitle
            row.autoRowSubtitle.isVisible = !subtitle.isNullOrBlank()
            row.autoRowIcon.isVisible = icon != null
            if (icon != null) {
                row.autoRowIcon.setImageResource(icon)
                iconColor?.let { row.autoRowIcon.setColorFilter(it) }
            }
            row.autoRowValue.text = value
            row.autoRowValue.isVisible = !value.isNullOrBlank()
            valueColor?.let { row.autoRowValue.setTextColor(it) }
            row.autoRowEnd.isVisible = end != null
            if (end != null) row.autoRowEnd.setImageResource(end)
            if (onClick != null) {
                row.root.setOnClickListener { onClick() }
            } else {
                row.root.isClickable = false
                row.root.isFocusable = false
                row.root.background = null
            }
            binding.autoContent.addView(row.root)
            return row
        }

        // Row whose main area opens `onEdit`; the trailing pill opens
        // `onDelays`. Used by the scene condition popups.
        fun conditionRow(
            title: CharSequence,
            delay: CharSequence,
            onEdit: () -> Unit,
            onDelays: () -> Unit
        ): ItemAutomationConditionRowBinding {
            val row = ItemAutomationConditionRowBinding.inflate(inflater, binding.autoContent, false)
            row.autoRowTitle.text = title
            row.autoRowDelay.text = delay
            row.autoRowDelay.contentDescription = context.getString(
                R.string.automation_condition_delays_edit, title
            )
            row.root.setOnClickListener { onEdit() }
            row.autoRowDelay.setOnClickListener { onDelays() }
            binding.autoContent.addView(row.root)
            return row
        }

        fun addRowButton(
            title: CharSequence,
            subtitle: CharSequence? = null,
            @DrawableRes icon: Int = R.drawable.ic_menu_add,
            onClick: () -> Unit
        ): ItemAutomationRowBinding = row(
            title = title,
            subtitle = subtitle,
            icon = icon,
            iconColor = attrColor(context, R.attr.colorAccentOnRaised),
            end = null,
            onClick = onClick
        )

        fun clearButtons(): Sheet = apply {
            binding.autoButtons.isVisible = false
            binding.autoDivider.isVisible = false
            binding.autoPrimary.isVisible = false
            binding.autoSecondary.isVisible = false
            binding.autoPrimary.setOnClickListener(null)
            binding.autoSecondary.setOnClickListener(null)
        }

        fun primaryButton(@StringRes label: Int, onClick: () -> Unit): Sheet = apply {
            binding.autoButtons.isVisible = true
            binding.autoDivider.isVisible = true
            binding.autoPrimary.isVisible = true
            binding.autoPrimary.setText(label)
            binding.autoPrimary.setOnClickListener { onClick() }
        }

        fun secondaryButton(@StringRes label: Int, onClick: () -> Unit): Sheet = apply {
            binding.autoButtons.isVisible = true
            binding.autoDivider.isVisible = true
            binding.autoSecondary.isVisible = true
            binding.autoSecondary.setText(label)
            binding.autoSecondary.setOnClickListener { onClick() }
        }

        fun refit() {
            binding.autoScroll.post {
                val max = (context.resources.displayMetrics.heightPixels * 0.62f).toInt()
                val params = binding.autoScroll.layoutParams
                val target = if (binding.autoContent.height > max) max else LinearLayout.LayoutParams.WRAP_CONTENT
                if (params.height != target) {
                    params.height = target
                    binding.autoScroll.layoutParams = params
                }
            }
        }

        fun show(): Sheet = apply {
            dialog.show()
            refit()
        }
    }

    private fun attrColor(context: Context, attr: Int): Int {
        val typed = context.obtainStyledAttributes(intArrayOf(attr))
        val color = typed.getColor(0, context.getColor(R.color.textSecondary))
        typed.recycle()
        return color
    }
}
