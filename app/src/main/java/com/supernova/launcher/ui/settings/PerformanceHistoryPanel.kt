@file:Suppress("LongMethod", "MaxLineLength", "MagicNumber")

package com.supernova.launcher.ui.settings

import android.content.Context
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.launcher.R
import com.supernova.launcher.automation.PerformanceHistory
import com.supernova.launcher.automation.PerformanceStats
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Phase B performance history: local, bounded PSS/startup samples displayed
// with a short summary rather than a raw log dump.
object PerformanceHistoryPanel {

    private fun mb(kb: Int): String =
        String.format(Locale.getDefault(), "%.1f MB", kb / 1024f)

    fun show(context: Context, actions: SettingsCatalogue.Actions) {
        val sheet = AutomationUi.sheet(context, R.string.automation_perf_history)
        fun rebuild() {
            sheet.clear()
            val samples = PerformanceHistory.samples(context)
            sheet.setSubtitle(
                context.resources.getQuantityString(
                    R.plurals.automation_perf_samples, samples.size, samples.size
                )
            )
            val stats = PerformanceHistory.stats(samples)
            sheet.section(R.string.automation_perf_section_summary)
            if (stats == null) {
                sheet.note(context.getString(R.string.automation_perf_empty))
                return
            }
            addStats(sheet, context, stats, samples.last())
            sheet.section(R.string.automation_perf_summary)
            val format = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
            samples.takeLast(30).reversed().forEach { sample ->
                val startup = PerformanceHistory.validStartupMs(sample.startupMs)?.let {
                    context.getString(R.string.automation_perf_sample_startup, it)
                }
                sheet.row(
                    title = format.format(Date(sample.atMs)),
                    subtitle = startup,
                    icon = R.drawable.ic_settings_labs,
                    iconColor = AutomationUi.mutedColor(context),
                    value = mb(sample.pssKb),
                    end = null
                )
            }
        }
        rebuild()
        sheet.secondaryButton(R.string.automation_history_clear) {
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.automation_history_clear)
                .setMessage(R.string.automation_perf_clear_confirm)
                .setPositiveButton(R.string.automation_history_clear) { _, _ ->
                    PerformanceHistory.clear(context)
                    actions.refreshSettings()
                    android.widget.Toast.makeText(context, R.string.automation_perf_cleared, android.widget.Toast.LENGTH_SHORT).show()
                    rebuild()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        sheet.primaryButton(R.string.ok) { sheet.dialog.dismiss() }
        sheet.show()
    }

    private fun addStats(
        sheet: AutomationUi.Sheet,
        context: Context,
        stats: PerformanceStats,
        latest: com.supernova.launcher.automation.PerformanceSample
    ) {
        val format = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
        sheet.row(
            title = context.getString(R.string.automation_perf_latest),
            subtitle = format.format(Date(latest.atMs)),
            icon = R.drawable.ic_settings_labs,
            iconColor = AutomationUi.mutedColor(context),
            value = mb(stats.latestPssKb),
            end = null
        )
        sheet.row(
            title = context.getString(R.string.automation_perf_average),
            subtitle = buildString {
                append(
                    context.resources.getQuantityString(
                        R.plurals.automation_perf_samples, stats.count, stats.count
                    )
                )
                append(" · ")
                append(context.getString(R.string.automation_perf_range, mb(stats.minPssKb), mb(stats.maxPssKb)))
            },
            icon = R.drawable.ic_menu_info,
            iconColor = AutomationUi.mutedColor(context),
            value = mb(stats.avgPssKb),
            end = null
        )
        stats.latestStartupMs?.let { startup ->
            sheet.row(
                title = context.getString(R.string.automation_perf_startup_latest),
                subtitle = context.getString(R.string.automation_perf_latest_startup_detail),
                icon = R.drawable.ic_menu_info,
                iconColor = AutomationUi.mutedColor(context),
                value = context.getString(R.string.automation_perf_startup_value, startup),
                end = null
            )
        }
    }
}
