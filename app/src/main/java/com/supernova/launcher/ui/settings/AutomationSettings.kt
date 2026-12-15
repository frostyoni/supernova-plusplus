@file:Suppress(
    "LongMethod", "MagicNumber", "MaxLineLength", "ReturnCount",
    "CyclomaticComplexMethod", "TooManyFunctions"
)

package com.supernova.launcher.ui.settings

import android.content.Context
import android.content.Intent
import android.text.InputType
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.launcher.R
import com.supernova.launcher.SupernovaApp
import com.supernova.launcher.automation.AutomationEvent
import com.supernova.launcher.automation.AutomationEventSource
import com.supernova.launcher.automation.AutomationEventType
import com.supernova.launcher.automation.AutomationHistory
import com.supernova.launcher.automation.AutomationStore
import com.supernova.launcher.automation.HysteresisDefaults
import com.supernova.launcher.automation.HysteresisDelays
import com.supernova.launcher.automation.SceneStatus
import com.supernova.launcher.automation.SuppressionReason
import com.supernova.launcher.data.ContextualDockStore
import com.supernova.launcher.data.SetupConflicts
import com.supernova.launcher.ui.LauncherViewModel
import com.supernova.launcher.ui.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Settings → Automation: the diagnostics and arbitration controls that sit
// on top of the shared evaluator/event/history infrastructure.
object AutomationSettings {

    private fun hub(context: Context) =
        (context.applicationContext as? SupernovaApp)?.automation

    fun items(context: Context, viewModel: LauncherViewModel): List<SettingItem> = buildList {
        add(
            SettingItem.Row(
                R.string.automation_manual_override,
                subtitle = {
                    val state = hub(context)?.automationState()
                    if (state?.manualOverride == true) {
                        val name = state.manualBaselineSceneId?.let { id ->
                            viewModel.scenes.value.firstOrNull { it.id == id }?.name ?: id
                        } ?: context.getString(R.string.automation_baseline_snapshot)
                        context.getString(R.string.automation_manual_override_on, name)
                    } else {
                        context.getString(R.string.automation_manual_override_off)
                    }
                },
                onClick = { manualOverrideAction(context, viewModel) },
                look = SettingItem.RowLook(
                    icon = R.drawable.ic_settings_scenes,
                    end = 0
                )
            ).describedBy(R.string.automation_manual_override_summary)
        )
        add(
            SettingItem.Row(
                R.string.automation_diagnostics,
                subtitle = { context.getString(R.string.automation_diagnostics_summary) },
                onClick = { showDiagnostics(context) },
                look = SettingItem.RowLook(icon = R.drawable.ic_menu_info, end = 0)
            )
        )
        add(
            SettingItem.Row(
                R.string.automation_conflicts,
                subtitle = {
                    val scenes = SetupConflicts.scenes(viewModel.scenes.value)
                    val contexts = SetupConflicts.contexts(ContextualDockStore.rules(context))
                    val total = scenes.size + contexts.size
                    if (total == 0) context.getString(R.string.automation_conflicts_none)
                    else context.resources.getQuantityString(R.plurals.automation_conflicts_count, total, total)
                },
                onClick = { showConflicts(context, viewModel) },
                look = SettingItem.RowLook(icon = R.drawable.ic_settings_warn, end = 0)
            )
        )
        add(
            SettingItem.Row(
                R.string.automation_history,
                subtitle = {
                    val events = AutomationHistory.events(context)
                    context.resources.getQuantityString(R.plurals.automation_history_count, events.size, events.size)
                },
                onClick = { showHistory(context) },
                look = SettingItem.RowLook(icon = R.drawable.ic_menu_info, end = 0)
            )
        )
        add(
            SettingItem.Row(
                R.string.automation_hysteresis_defaults,
                subtitle = { context.getString(R.string.automation_hysteresis_defaults_summary) },
                onClick = { showHysteresisDefaults(context) },
                look = SettingItem.RowLook(icon = R.drawable.ic_settings_labs, end = 0)
            )
        )
        add(
            SettingItem.Row(
                R.string.automation_macros,
                subtitle = { context.getString(R.string.automation_macros_summary) },
                onClick = { MacroSettings.show(context, viewModel) },
                look = SettingItem.RowLook(icon = R.drawable.ic_menu_edit)
            )
        )
        add(
            SettingItem.Row(
                R.string.automation_permission_health,
                subtitle = { permissionSummary(context) },
                onClick = { showPermissionHealth(context) },
                look = SettingItem.RowLook(icon = R.drawable.ic_settings_default, end = 0)
            )
        )
        add(
            SettingItem.Row(
                R.string.automation_widget_refresh,
                subtitle = { context.getString(R.string.automation_widget_refresh_summary) },
                onClick = { showWidgetRefreshPolicy(context) },
                look = SettingItem.RowLook(icon = R.drawable.ic_menu_widgets, end = 0)
            )
        )
        add(
            SettingItem.Row(
                R.string.automation_widget_lifecycle,
                subtitle = { context.getString(R.string.automation_widget_lifecycle_summary) },
                onClick = { showWidgetLifecycle(context, viewModel) },
                look = SettingItem.RowLook(icon = R.drawable.ic_menu_widgets, end = 0)
            )
        )
        add(
            SettingItem.Row(
                R.string.automation_feature_map,
                subtitle = { context.getString(R.string.automation_feature_map_summary) },
                onClick = { showFeatureMap(context) },
                look = SettingItem.RowLook(icon = R.drawable.ic_menu_info, end = 0)
            )
        )
        add(
            SettingItem.Row(
                R.string.automation_perf_history,
                subtitle = {
                    val count = com.supernova.launcher.automation.PerformanceHistory.samples(context).size
                    context.resources.getQuantityString(R.plurals.automation_perf_samples, count, count)
                },
                onClick = { showPerfHistory(context) },
                look = SettingItem.RowLook(icon = R.drawable.ic_settings_labs, end = 0)
            )
        )
    }

    private fun showWidgetLifecycle(context: Context, viewModel: LauncherViewModel) {
        val widgets = viewModel.state.value.model.items.filter {
            it.itemType == com.supernova.launcher.data.ItemType.WIDGET
        }
        val events = AutomationHistory.events(context)
            .filter { it.source == AutomationEventSource.WIDGET }
            .takeLast(20)
            .reversed()
        val format = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        val text = buildString {
            append(context.getString(R.string.widget_lifecycle_current)).append("\n")
            if (widgets.isEmpty()) {
                append("  ").append(context.getString(R.string.widget_lifecycle_none)).append("\n")
            } else {
                for (item in widgets) {
                    val kind = when {
                        item.nativeWidgetKind.isNotEmpty() -> "native:${item.nativeWidgetKind}"
                        item.widgetStack.isNotEmpty() -> "stack:${item.widgetStack.size}"
                        item.appWidgetId != null -> "appwidget:${item.appWidgetId}"
                        else -> "unbound"
                    }
                    val provider = item.widgetProvider.orEmpty()
                        .substringAfterLast('/').ifBlank { item.widgetProvider.orEmpty() }
                    append("• ${item.label.ifBlank { item.id }} — $kind")
                    if (provider.isNotBlank()) append(" · $provider")
                    append("\n")
                }
            }
            append("\n").append(context.getString(R.string.widget_lifecycle_events)).append("\n")
            if (events.isEmpty()) {
                append("  ").append(context.getString(R.string.automation_history_empty))
            } else {
                events.forEach { event ->
                    append("  ${format.format(Date(event.atMs))}  ${event.type}  ${event.title}: ${event.detail}\n")
                }
            }
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.automation_widget_lifecycle)
            .setMessage(text.trimEnd())
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    private fun showFeatureMap(context: Context) {
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.automation_feature_map)
            .setMessage(R.string.feature_dependency_map_text)
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    private fun showPerfHistory(context: Context) {
        val text = com.supernova.launcher.automation.PerformanceHistory.exportText(context)
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.automation_perf_history)
            .setMessage(text.ifBlank { context.getString(R.string.automation_perf_empty) })
            .setPositiveButton(R.string.ok, null)
            .setNeutralButton(R.string.automation_history_clear) { _, _ ->
                com.supernova.launcher.automation.PerformanceHistory.clear(context)
            }
            .show()
    }

    private fun showWidgetRefreshPolicy(context: Context) {
        val current = AutomationStore.widgetRefreshPolicy(context)
        val flags = booleanArrayOf(
            current.refreshOnVisibility,
            current.refreshOnSceneChange,
            current.refreshOnSystemEvents
        )
        val labels = arrayOf(
            context.getString(R.string.widget_refresh_visibility),
            context.getString(R.string.widget_refresh_scene),
            context.getString(R.string.widget_refresh_system)
        )
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.automation_widget_refresh)
            .setMultiChoiceItems(labels, flags) { _, which, checked -> flags[which] = checked }
            .setPositiveButton(R.string.save) { _, _ ->
                AutomationStore.saveWidgetRefreshPolicy(
                    context,
                    AutomationStore.WidgetRefreshPolicy(
                        refreshOnVisibility = flags[0],
                        refreshOnSceneChange = flags[1],
                        refreshOnSystemEvents = flags[2]
                    )
                )
                Toast.makeText(context, R.string.automation_widget_refresh_saved, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun manualOverrideAction(context: Context, viewModel: LauncherViewModel) {
        val hub = hub(context) ?: return
        val state = hub.automationState()
        if (state.manualOverride) {
            val name = state.manualBaselineSceneId?.let { id ->
                viewModel.scenes.value.firstOrNull { it.id == id }?.name ?: id
            } ?: context.getString(R.string.automation_baseline_snapshot)
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.automation_release_override)
                .setMessage(context.getString(R.string.automation_release_override_body, name))
                .setPositiveButton(R.string.automation_release) { _, _ ->
                    hub.releaseManualOverride()
                    Toast.makeText(context, R.string.automation_override_released, Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        } else {
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.automation_manual_override)
                .setMessage(R.string.automation_manual_override_off_body)
                .setPositiveButton(R.string.ok, null)
                .show()
        }
    }

    private fun showDiagnostics(context: Context) {
        val hub = hub(context)
        val text = diagnosticsText(context, hub?.automationState(), hub?.latestSceneDecision(), hub?.latestContextDecision())
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.automation_diagnostics)
            .setMessage(text)
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    private fun diagnosticsText(
        context: Context,
        state: com.supernova.launcher.automation.AutomationState?,
        sceneDecision: com.supernova.launcher.automation.SceneDecision?,
        contextDecision: com.supernova.launcher.automation.ContextDecision?
    ): String = buildString {
        val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
        if (state == null || sceneDecision == null) {
            append(context.getString(R.string.automation_not_evaluated))
            return@buildString
        }
        append(context.getString(R.string.automation_effective_label)).append(": ")
        append(if (state.effectiveSceneKey == com.supernova.launcher.automation.BASELINE_KEY) {
            context.getString(R.string.automation_baseline_snapshot)
        } else {
            sceneDecision.scenes.firstOrNull { it.sceneId == state.effectiveSceneKey }?.name ?: state.effectiveSceneKey
        })
        if (state.manualOverride) {
            append(" (").append(context.getString(R.string.automation_manual_override_short)).append(")")
        }
        append("\n")
        sceneDecision.nextEvaluationMs?.let { next ->
            append(context.getString(R.string.automation_next_evaluation, timeFormat.format(Date(next)))).append("\n")
        }
        append("\n").append(context.getString(R.string.automation_scenes_header)).append("\n")
        for (status in sceneDecision.scenes) {
            append(sceneLine(context, status, sceneDecision))
            append("\n")
        }
        if (contextDecision != null && contextDecision.statuses.isNotEmpty()) {
            append("\n").append(context.getString(R.string.automation_contexts_header)).append("\n")
            for (status in contextDecision.statuses) {
                val label = status.name.ifBlank { status.ruleId.take(8) }
                val stateLabel = when {
                    !status.enabled -> context.getString(R.string.automation_state_disabled)
                    status.qualified && status.suppressedByRuleId == null ->
                        context.getString(R.string.automation_state_active)
                    status.qualified -> context.getString(R.string.automation_state_suppressed)
                    else -> context.getString(R.string.automation_state_inactive)
                }
                append(label).append(" — ").append(stateLabel)
                status.suppressedByRuleId?.let { by ->
                    val winner = contextDecision.statuses.firstOrNull { it.ruleId == by }
                    append(" (").append(context.getString(
                        R.string.automation_suppressed_by,
                        winner?.name?.ifBlank { winner.ruleId.take(8) } ?: by
                    )).append(")")
                }
                append("\n")
            }
        }
    }

    private fun sceneLine(
        context: Context,
        status: SceneStatus,
        decision: com.supernova.launcher.automation.SceneDecision
    ): String = buildString {
        append("${status.name} [${context.getString(R.string.automation_priority_short, status.priority)}] — ")
        val stateLabel = when {
            !status.enabled -> context.getString(R.string.automation_state_disabled)
            status.qualified && status.suppressedBy == null -> context.getString(R.string.automation_state_active)
            status.qualified -> context.getString(R.string.automation_state_suppressed)
            else -> status.inactiveReason?.let { reasonLabel(context, it) }
                ?: context.getString(R.string.automation_state_inactive)
        }
        append(stateLabel)
        if (status.qualified && status.suppressedBy != null) {
            val by = decision.scenes.firstOrNull { it.sceneId == status.suppressedBy }?.name ?: status.suppressedBy
            val reason = when (status.suppressionReason) {
                SuppressionReason.MANUAL_OVERRIDE -> context.getString(R.string.automation_reason_manual)
                SuppressionReason.MIN_DURATION -> context.getString(R.string.automation_reason_min_duration)
                else -> context.getString(R.string.automation_reason_priority)
            }
            append(" (").append(context.getString(R.string.automation_suppressed_by_reason, by, reason)).append(")")
        }
        if (status.qualified || status.activation.isNotEmpty()) {
            for (cond in status.activation) {
                val mark = when {
                    cond.stable -> context.getString(R.string.automation_check)
                    cond.raw -> context.getString(R.string.automation_pending)
                    else -> context.getString(R.string.automation_cross)
                }
                append("\n  ").append(mark).append(" ")
                append(ContextualDockSettings.conditionLabel(context, cond.condition))
                if (!cond.stable && cond.pendingUntilMs != null) {
                    append(" (").append(context.getString(R.string.automation_waiting)).append(")")
                }
            }
            if (status.scheduled) {
                append("\n  ").append(if (status.scheduledFired) {
                    context.getString(R.string.automation_schedule_fired)
                } else {
                    context.getString(R.string.automation_schedule_pending)
                })
            }
            if (status.deactivation.isNotEmpty()) {
                append("\n  ").append(context.getString(R.string.automation_exit_conditions))
                for (cond in status.deactivation) {
                    val mark = if (cond.stable) context.getString(R.string.automation_check) else context.getString(R.string.automation_cross)
                    append("\n    ").append(mark).append(" ")
                    append(ContextualDockSettings.conditionLabel(context, cond.condition))
                }
            }
            status.expiredAtMs?.let { expires ->
                append("\n  ").append(context.getString(
                    R.string.automation_expires_at, SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(expires))
                ))
            }
        }
    }

    private fun reasonLabel(context: Context, reason: com.supernova.launcher.automation.SceneInactiveReason): String =
        when (reason) {
            com.supernova.launcher.automation.SceneInactiveReason.DISABLED -> context.getString(R.string.automation_state_disabled)
            com.supernova.launcher.automation.SceneInactiveReason.CONDITIONS_NOT_MET -> context.getString(R.string.automation_reason_conditions)
            com.supernova.launcher.automation.SceneInactiveReason.DEACTIVATED -> context.getString(R.string.automation_reason_deactivated)
            com.supernova.launcher.automation.SceneInactiveReason.EXPIRED -> context.getString(R.string.automation_state_expired)
            com.supernova.launcher.automation.SceneInactiveReason.SCHEDULE_NOT_REACHED -> context.getString(R.string.automation_reason_schedule_pending)
            com.supernova.launcher.automation.SceneInactiveReason.SCHEDULE_DISMISSED -> context.getString(R.string.automation_reason_schedule_dismissed)
        }

    private fun showConflicts(context: Context, viewModel: LauncherViewModel) {
        val items = SetupConflicts.scenes(viewModel.scenes.value) +
            SetupConflicts.contexts(ContextualDockStore.rules(context))
        val text = if (items.isEmpty()) {
            context.getString(R.string.automation_conflicts_none)
        } else {
            items.joinToString("\n\n") { "• ${it.title}\n  ${it.detail}" }
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.automation_conflicts)
            .setMessage(text)
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    private fun showHistory(context: Context) {
        val events = AutomationHistory.events(context)
        val format = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        val text = if (events.isEmpty()) {
            context.getString(R.string.automation_history_empty)
        } else {
            events.takeLast(200).reversed().joinToString("\n") { event ->
                val detail = if (event.detail.isBlank()) "" else " — ${event.detail}"
                "${format.format(Date(event.atMs))}  ${event.type}  ${event.source}  ${event.title}$detail"
            }
        }
        val view = TextView(context).apply {
            this.text = text
            textSize = 12.5f
            setTextIsSelectable(true)
            setPadding(context.dp(24), context.dp(8), context.dp(24), context.dp(8))
        }
        val scroll = ScrollView(context).apply { addView(view) }
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.automation_history)
            .setView(scroll)
            .setPositiveButton(R.string.ok, null)
            .setNeutralButton(R.string.automation_history_clear) { _, _ ->
                AutomationHistory.clear(context)
                Toast.makeText(context, R.string.automation_history_cleared, Toast.LENGTH_SHORT).show()
            }
        if (events.isNotEmpty()) {
            dialog.setNegativeButton(R.string.automation_history_export) { _, _ ->
                val send = Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, AutomationHistory.exportText(context))
                runCatching { context.startActivity(Intent.createChooser(send, context.getString(R.string.automation_history_export))) }
            }
        }
        dialog.show()
    }

    private fun showHysteresisDefaults(context: Context) {
        val current = AutomationStore.hysteresis(context)
        fun field(ms: Long): EditText = EditText(context).apply {
            setSingleLine()
            inputType = InputType.TYPE_CLASS_NUMBER
            setText((ms / 1000L).toString())
            hint = context.getString(R.string.automation_seconds)
        }
        val btEntry = field(current.bluetooth.entryMs)
        val btExit = field(current.bluetooth.exitMs)
        val chEntry = field(current.charging.entryMs)
        val chExit = field(current.charging.exitMs)
        val otherEntry = field(current.other.entryMs)
        val otherExit = field(current.other.exitMs)
        fun row(label: Int, entry: EditText, exit: EditText): LinearLayout = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(context.dp(24), context.dp(4), context.dp(24), 0)
            addView(TextView(context).apply { setText(label); layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
            addView(entry, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(exit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, context.dp(8), 0, 0)
            addView(TextView(context).apply {
                setText(R.string.automation_hysteresis_columns)
                textSize = 12f
                setPadding(context.dp(24), 0, context.dp(24), context.dp(4))
            })
            addView(TextView(context).apply {
                setText(R.string.automation_hysteresis_help)
                textSize = 12f
                setPadding(context.dp(24), 0, context.dp(24), context.dp(8))
            })
            addView(row(R.string.automation_hysteresis_bluetooth, btEntry, btExit))
            addView(row(R.string.automation_hysteresis_charging, chEntry, chExit))
            addView(row(R.string.automation_hysteresis_other, otherEntry, otherExit))
        }
        val scroll = ScrollView(context).apply { addView(column) }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.automation_hysteresis_defaults)
            .setView(scroll)
            .setPositiveButton(R.string.save) { _, _ ->
                fun ms(field: EditText): Long =
                    (field.text?.toString()?.trim()?.toLongOrNull() ?: 0L).coerceIn(0L, 86_400L) * 1000L
                val next = HysteresisDefaults(
                    bluetooth = HysteresisDelays(ms(btEntry), ms(btExit)),
                    charging = HysteresisDelays(ms(chEntry), ms(chExit)),
                    other = HysteresisDelays(ms(otherEntry), ms(otherExit))
                )
                AutomationStore.saveHysteresis(context, next)
                hub(context)?.reloadConfig()
                Toast.makeText(context, R.string.automation_hysteresis_saved, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun permissionSummary(context: Context): String {
        val applicable = LabsPermission.entries.filter { it.applies }
        val missing = applicable.count { !it.granted(context) }
        return if (missing == 0) context.getString(R.string.automation_permission_all_good)
        else context.resources.getQuantityString(R.plurals.automation_permission_missing, missing, missing)
    }

    private fun showPermissionHealth(context: Context) {
        val text = LabsPermission.entries.filter { it.applies }.joinToString("\n\n") { permission ->
            val mark = if (permission.granted(context)) "✓" else "!"
            "$mark ${context.getString(permission.title)}\n   ${permission.status(context)}"
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.automation_permission_health)
            .setMessage(text)
            .setPositiveButton(R.string.ok, null)
            .show()
    }
}
