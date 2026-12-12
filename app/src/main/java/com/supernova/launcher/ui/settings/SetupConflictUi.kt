package com.supernova.launcher.ui.settings

import android.content.Context
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.launcher.R
import com.supernova.launcher.data.SetupConflicts
import com.supernova.launcher.ui.dp

object SetupConflictUi {

    fun show(context: Context, conflicts: List<SetupConflicts.Item>) {
        if (conflicts.isEmpty()) {
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.setup_conflicts_title)
                .setMessage(R.string.setup_conflicts_none)
                .setPositiveButton(R.string.ok, null)
                .show()
            return
        }
        val pad = context.dp(24)
        val gap = context.dp(12)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, context.dp(8), pad, context.dp(8))
        }
        conflicts.forEachIndexed { index, item ->
            column.addView(
                TextView(context).apply {
                    text = item.title
                    textSize = 14f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    if (index > 0) {
                        (layoutParams as? LinearLayout.LayoutParams)?.topMargin
                        setPadding(0, gap, 0, 0)
                    }
                }
            )
            column.addView(
                TextView(context).apply {
                    text = item.detail
                    textSize = 13.5f
                    alpha = 0.85f
                    setLineSpacing(0f, 1.2f)
                    setPadding(0, context.dp(4), 0, 0)
                }
            )
        }
        val note = TextView(context).apply {
            setText(R.string.setup_conflicts_note)
            textSize = 12.5f
            alpha = 0.7f
            setPadding(0, gap, 0, 0)
        }
        column.addView(note)
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.setup_conflicts_title)
            .setView(ScrollView(context).apply { addView(column) })
            .setPositiveButton(R.string.ok, null)
            .show()
    }
}
