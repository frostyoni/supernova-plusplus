@file:Suppress(
    "LongMethod", "MagicNumber", "MaxLineLength", "ReturnCount",
    "CyclomaticComplexMethod", "TooManyFunctions"
)

package com.supernova.launcher.ui.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.launcher.R
import com.supernova.launcher.SupernovaApp
import com.supernova.launcher.automation.AutomationEvent
import com.supernova.launcher.automation.AutomationEventSource
import com.supernova.launcher.automation.AutomationEventType
import com.supernova.launcher.automation.AutomationHistory
import com.supernova.launcher.automation.AutomationMacros
import com.supernova.launcher.automation.AutomationStore
import com.supernova.launcher.automation.HysteresisDefaults
import com.supernova.launcher.automation.HysteresisDelays
import com.supernova.launcher.automation.PerformanceHistory
import com.supernova.launcher.data.ContextualDockStore
import com.supernova.launcher.data.SetupConflicts
import com.supernova.launcher.ui.DialogField
import com.supernova.launcher.ui.LauncherViewModel
import com.supernova.launcher.ui.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Settings → Automation: active override, diagnostics, history and access
// controls. Every screen reads the shared evaluator/hub state; mutations
// refresh the settings rows through SettingsCatalogue.Actions.refreshSettings.
object AutomationSettings {

    private fun hub(context: Context) =
        (context.applicationContext as? SupernovaApp)?.automation

    fun items(
        context: Context,
        viewModel: LauncherViewModel,
        actions: SettingsCatalogue.Actions = SettingsCatalogue.Actions()
    ): List<SettingItem> = buildList {
        add(
            SettingItem.Row(
                R.string.guides_hub_title,
                subtitle = { context.getString(R.string.guides_hub_subtitle) },
                onClick = { AutomationGuides.showHub(context, viewModel, actions.refreshSettings) },
                look = SettingItem.RowLook(icon = R.drawable.ic_settings_labs)
            ).describedBy(R.string.guides_hub_subtitle)
        )
        add(SettingItem.Header(R.string.automation_group_now))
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
                onClick = { manualOverrideAction(context, viewModel, actions) },
                look = SettingItem.RowLook(icon = R.drawable.ic_settings_scenes)
            ).describedBy(R.string.automation_manual_override_summary)
        )
        add(
            SettingItem.Row(
                R.string.automation_diagnostics,
                subtitle = { context.getString(R.string.automation_diagnostics_summary) },
                onClick = { AutomationDiagnostics.show(context, viewModel) },
                look = SettingItem.RowLook(icon = R.drawable.ic_menu_info)
            ).describedBy(R.string.automation_diagnostics_summary)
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
                look = SettingItem.RowLook(icon = R.drawable.ic_settings_warn)
            )
        )

        add(SettingItem.Header(R.string.automation_group_rules))
        add(
            SettingItem.Row(
                R.string.automation_macros,
                subtitle = {
                    val count = AutomationMacros.list(context).size
                    if (count == 0) context.getString(R.string.automation_macros_summary)
                    else context.resources.getQuantityString(R.plurals.automation_macros_count, count, count)
                },
                onClick = { MacroSettings.show(context, viewModel, actions.refreshSettings) },
                look = SettingItem.RowLook(icon = R.drawable.ic_menu_edit)
            ).describedBy(R.string.automation_macros_summary)
        )
        add(
            SettingItem.Row(
                R.string.automation_hysteresis_defaults,
                subtitle = { hysteresisSummary(context) },
                onClick = { showHysteresisDefaults(context, actions) },
                look = SettingItem.RowLook(icon = R.drawable.ic_settings_labs)
            ).describedBy(R.string.automation_hysteresis_defaults_summary)
        )
        add(
            SettingItem.Row(
                R.string.automation_widget_refresh,
                subtitle = { widgetRefreshSummary(context) },
                onClick = { showWidgetRefreshPolicy(context, actions) },
                look = SettingItem.RowLook(icon = R.drawable.ic_menu_widgets)
            ).describedBy(R.string.automation_widget_refresh_summary)
        )

        add(SettingItem.Header(R.string.automation_group_diagnostics))
        add(
            SettingItem.Row(
                R.string.automation_history,
                subtitle = {
                    val events = AutomationHistory.events(context)
                    context.resources.getQuantityString(R.plurals.automation_history_count, events.size, events.size)
                },
                onClick = { showHistory(context, actions) },
                look = SettingItem.RowLook(icon = R.drawable.ic_history)
            )
        )
        add(
            SettingItem.Row(
                R.string.automation_permission_health,
                subtitle = { permissionSummary(context) },
                onClick = { showPermissionHealth(context, actions) },
                look = SettingItem.RowLook(icon = R.drawable.ic_settings_permissions)
            )
        )
        add(
            SettingItem.Row(
                R.string.automation_widget_lifecycle,
                subtitle = { context.getString(R.string.automation_widget_lifecycle_summary) },
                onClick = { WidgetLifecyclePanel.show(context, viewModel) },
                look = SettingItem.RowLook(icon = R.drawable.ic_menu_widgets)
            )
        )
        add(
            SettingItem.Row(
                R.string.automation_feature_map,
                subtitle = { context.getString(R.string.automation_feature_map_summary) },
                onClick = { FeatureDependencyPanel.show(context, actions) },
                look = SettingItem.RowLook(icon = R.drawable.ic_menu_info)
            )
        )
        add(
            SettingItem.Row(
                R.string.automation_perf_history,
                subtitle = {
                    val count = PerformanceHistory.samples(context).size
                    context.resources.getQuantityString(R.plurals.automation_perf_samples, count, count)
                },
                onClick = { PerformanceHistoryPanel.show(context, actions) },
                look = SettingItem.RowLook(icon = R.drawable.ic_settings_labs)
            )
        )
    }

    private fun manualOverrideAction(
        context: Context,
        viewModel: LauncherViewModel,
        actions: SettingsCatalogue.Actions
    ) {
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
                    actions.refreshSettings()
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

    private fun showConflicts(context: Context, viewModel: LauncherViewModel) {
        val items = SetupConflicts.scenes(viewModel.scenes.value) +
            SetupConflicts.contexts(ContextualDockStore.rules(context))
        val sheet = AutomationUi.sheet(
            context,
            R.string.automation_conflicts,
            if (items.isEmpty()) null else context.resources.getQuantityString(
                R.plurals.automation_conflicts_count, items.size, items.size
            )
        )
        if (items.isEmpty()) {
            sheet.row(
                title = context.getString(R.string.automation_conflicts_none),
                icon = R.drawable.ic_check,
                iconColor = AutomationUi.okColor(context),
                end = null
            )
            sheet.note(context.getString(R.string.setup_conflicts_note))
        } else {
            items.forEach { item ->
                sheet.row(
                    title = item.title,
                    subtitle = item.detail,
                    icon = R.drawable.ic_settings_warn,
                    iconColor = AutomationUi.warnColor(context),
                    end = null
                )
            }
        }
        sheet.primaryButton(R.string.ok) { sheet.dialog.dismiss() }
        sheet.show()
    }

    private fun showHistory(context: Context, actions: SettingsCatalogue.Actions) {
        val sheet = AutomationUi.sheet(context, R.string.automation_history)
        fun rebuild() {
            sheet.clear()
            val all = AutomationHistory.events(context)
            sheet.setSubtitle(
                if (all.isEmpty()) context.getString(R.string.automation_history_empty)
                else context.resources.getQuantityString(R.plurals.automation_history_count, all.size, all.size)
            )
            val events = all.takeLast(200).reversed()
            if (events.isEmpty()) {
                sheet.note(context.getString(R.string.automation_history_retention))
            } else {
                sheet.section(R.string.automation_history_events)
                events.forEach { event -> addHistoryRow(sheet, context, event) }
                sheet.note(context.getString(R.string.automation_history_retention))
            }
            sheet.refit()
        }
        rebuild()
        sheet.secondaryButton(R.string.automation_history_clear) {
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.automation_clear_history_title)
                .setMessage(R.string.automation_clear_history_confirm)
                .setPositiveButton(R.string.automation_history_clear) { _, _ ->
                    AutomationHistory.clear(context)
                    actions.refreshSettings()
                    Toast.makeText(context, R.string.automation_history_cleared, Toast.LENGTH_SHORT).show()
                    rebuild()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        if (AutomationHistory.events(context).isNotEmpty()) {
            sheet.primaryButton(R.string.automation_history_export) { exportHistory(context) }
        } else {
            sheet.primaryButton(R.string.ok) { sheet.dialog.dismiss() }
        }
        sheet.show()
    }

    private fun addHistoryRow(
        sheet: AutomationUi.Sheet,
        context: Context,
        event: AutomationEvent
    ) {
        val typeLabel = eventTypeLabel(context, event.type)
        val sourceLabel = eventSourceLabel(context, event.source)
        val icon = when (event.type) {
            AutomationEventType.APPLIED -> R.drawable.ic_check
            AutomationEventType.FAILED, AutomationEventType.SUPPRESSED -> R.drawable.ic_settings_warn
            else -> R.drawable.ic_menu_info
        }
        val color = when (event.type) {
            AutomationEventType.APPLIED -> AutomationUi.okColor(context)
            AutomationEventType.FAILED, AutomationEventType.SUPPRESSED -> AutomationUi.warnColor(context)
            else -> AutomationUi.mutedColor(context)
        }
        val subtitle = buildList {
            event.detail.takeIf { it.isNotBlank() }?.let(::add)
            add("$sourceLabel · ${formatEventTime(event.atMs)}")
        }.joinToString("\n")
        sheet.row(
            title = event.title.ifBlank { typeLabel },
            subtitle = subtitle,
            icon = icon,
            iconColor = color,
            value = typeLabel,
            valueColor = color,
            end = null
        )
    }

    private fun exportHistory(context: Context) {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, AutomationHistory.exportText(context))
        val chooser = Intent.createChooser(send, context.getString(R.string.automation_history_export))
        if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(chooser) }
            .onFailure { Toast.makeText(context, R.string.automation_history_empty, Toast.LENGTH_SHORT).show() }
    }

    private fun eventTypeLabel(context: Context, type: AutomationEventType): String = context.getString(
        when (type) {
            AutomationEventType.TRIGGERED -> R.string.automation_event_triggered
            AutomationEventType.EVALUATED -> R.string.automation_event_evaluated
            AutomationEventType.QUALIFIED -> R.string.automation_event_qualified
            AutomationEventType.SELECTED -> R.string.automation_event_selected
            AutomationEventType.APPLIED -> R.string.automation_event_applied
            AutomationEventType.FAILED -> R.string.automation_event_failed
            AutomationEventType.SUPPRESSED -> R.string.automation_event_suppressed
        }
    )

    private fun eventSourceLabel(context: Context, source: AutomationEventSource): String = context.getString(
        when (source) {
            AutomationEventSource.SCENE -> R.string.automation_event_source_scene
            AutomationEventSource.CONTEXT -> R.string.automation_event_source_context
            AutomationEventSource.DOCK -> R.string.automation_event_source_dock
            AutomationEventSource.WIDGET -> R.string.automation_event_source_widget
            AutomationEventSource.MACRO -> R.string.automation_event_source_macro
            AutomationEventSource.SYSTEM -> R.string.automation_event_source_system
        }
    )

    private fun formatEventTime(atMs: Long): String {
        val now = System.currentTimeMillis()
        val day = SimpleDateFormat("yyyyMMdd", Locale.getDefault())
        return if (day.format(Date(atMs)) == day.format(Date(now))) {
            SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(atMs))
        } else {
            SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(atMs))
        }
    }

    private fun showHysteresisDefaults(context: Context, actions: SettingsCatalogue.Actions) {
        val current = AutomationStore.hysteresis(context)
        fun field(ms: Long, hint: Int): EditText = EditText(context).apply {
            setSingleLine()
            inputType = InputType.TYPE_CLASS_NUMBER
            setText((ms / 1000L).toString())
            this.hint = context.getString(hint)
        }
        val btEntry = field(current.bluetooth.entryMs, R.string.automation_entry_short)
        val btExit = field(current.bluetooth.exitMs, R.string.automation_exit_short)
        val chEntry = field(current.charging.entryMs, R.string.automation_entry_short)
        val chExit = field(current.charging.exitMs, R.string.automation_exit_short)
        val otherEntry = field(current.other.entryMs, R.string.automation_entry_short)
        val otherExit = field(current.other.exitMs, R.string.automation_exit_short)
        val sheet = AutomationUi.sheet(context, R.string.automation_hysteresis_defaults)
        fun group(label: Int, entry: EditText, exit: EditText) {
            sheet.addView(TextView(context).apply {
                setText(label)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(context.dp(24), context.dp(12), context.dp(24), 0)
            })
            sheet.addView(DialogField.wrap(entry))
            sheet.addView(DialogField.wrap(exit))
        }
        group(R.string.automation_hysteresis_bluetooth, btEntry, btExit)
        group(R.string.automation_hysteresis_charging, chEntry, chExit)
        group(R.string.automation_hysteresis_other, otherEntry, otherExit)
        sheet.note(context.getString(R.string.automation_hysteresis_help))
        sheet.secondaryButton(R.string.automation_hysteresis_presets) {
            fun fill(field: EditText, ms: Long) = field.setText((ms / 1000L).toString())
            fill(btEntry, 5_000L)
            fill(btExit, 15_000L)
            fill(chEntry, 10_000L)
            fill(chExit, 10_000L)
            fill(otherEntry, 0L)
            fill(otherExit, 0L)
            Toast.makeText(context, R.string.automation_hysteresis_presets_filled, Toast.LENGTH_SHORT).show()
        }
        sheet.primaryButton(R.string.save) {
            fun ms(field: EditText): Long =
                (field.text?.toString()?.trim()?.toLongOrNull() ?: 0L).coerceIn(0L, 86_400L) * 1000L
            val next = HysteresisDefaults(
                bluetooth = HysteresisDelays(ms(btEntry), ms(btExit)),
                charging = HysteresisDelays(ms(chEntry), ms(chExit)),
                other = HysteresisDelays(ms(otherEntry), ms(otherExit))
            )
            AutomationStore.saveHysteresis(context, next)
            hub(context)?.reloadConfig()
            actions.refreshSettings()
            sheet.dialog.dismiss()
            Toast.makeText(context, R.string.automation_hysteresis_saved, Toast.LENGTH_SHORT).show()
        }
        sheet.show()
    }

    private fun hysteresisSummary(context: Context): String {
        val d = AutomationStore.hysteresis(context)
        val allOff = d.bluetooth.entryMs == 0L && d.bluetooth.exitMs == 0L &&
            d.charging.entryMs == 0L && d.charging.exitMs == 0L &&
            d.other.entryMs == 0L && d.other.exitMs == 0L
        if (allOff) return context.getString(R.string.automation_hysteresis_summary_all_off)
        fun s(ms: Long): String = (ms / 1000L).toString()
        return context.getString(
            R.string.automation_hysteresis_summary_values,
            s(d.bluetooth.entryMs), s(d.bluetooth.exitMs),
            s(d.charging.entryMs), s(d.charging.exitMs),
            s(d.other.entryMs), s(d.other.exitMs)
        )
    }

    private fun showWidgetRefreshPolicy(context: Context, actions: SettingsCatalogue.Actions) {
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
            .setMessage(R.string.automation_widget_refresh_summary)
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
                actions.refreshSettings()
                Toast.makeText(context, R.string.automation_widget_refresh_saved, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun widgetRefreshSummary(context: Context): String {
        val policy = AutomationStore.widgetRefreshPolicy(context)
        val parts = buildList {
            if (policy.refreshOnVisibility) add(context.getString(R.string.widget_refresh_visibility_short))
            if (policy.refreshOnSceneChange) add(context.getString(R.string.widget_refresh_scene_short))
            if (policy.refreshOnSystemEvents) add(context.getString(R.string.widget_refresh_system_short))
        }
        return if (parts.isEmpty()) {
            context.getString(R.string.widget_refresh_summary_off)
        } else {
            context.getString(R.string.widget_refresh_summary_on, parts.joinToString(", "))
        }
    }

    // Permissions that actually gate automation conditions. Contacts,
    // accessibility, device admin and notification posting belong to other
    // launcher features and live in a separate section below.
    private fun automationPermissions(): List<LabsPermission> = listOf(
        LabsPermission.NEARBY_DEVICES,
        LabsPermission.CALENDAR,
        LabsPermission.NOTIFICATIONS
    ).filter { it.applies }

    private fun permissionSummary(context: Context): String {
        val missing = automationPermissions().count { !it.granted(context) }
        return if (missing == 0) context.getString(R.string.automation_permission_all_good)
        else context.resources.getQuantityString(R.plurals.automation_permission_missing, missing, missing)
    }

    private fun showPermissionHealth(context: Context, actions: SettingsCatalogue.Actions) {
        val sheet = AutomationUi.sheet(
            context,
            R.string.automation_permission_health,
            permissionSummary(context)
        )
        val relevant = automationPermissions()
        val other = LabsPermission.entries.filter { it.applies && it !in relevant }
        sheet.section(R.string.automation_permission_section_automation)
        sheet.note(context.getString(R.string.automation_permission_why))
        relevant.sortedBy { it.granted(context) }.forEach { permission ->
            addPermissionRow(sheet, context, permission, actions)
        }
        if (other.isNotEmpty()) {
            sheet.section(R.string.automation_permission_section_other)
            other.forEach { permission ->
                addPermissionRow(sheet, context, permission, actions)
            }
        }
        sheet.note(context.getString(R.string.automation_permission_health_note))
        sheet.primaryButton(R.string.ok) { sheet.dialog.dismiss() }
        sheet.show()
    }

    private fun addPermissionRow(
        sheet: AutomationUi.Sheet,
        context: Context,
        permission: LabsPermission,
        actions: SettingsCatalogue.Actions
    ) {
        val granted = permission.granted(context)
        sheet.row(
            title = context.getString(permission.title),
            subtitle = permission.status(context),
            icon = if (granted) R.drawable.ic_check else R.drawable.ic_settings_warn,
            iconColor = if (granted) AutomationUi.okColor(context) else AutomationUi.warnColor(context),
            value = context.getString(
                if (granted) R.string.automation_permission_granted else R.string.automation_permission_needed
            ),
            valueColor = if (granted) AutomationUi.okColor(context) else AutomationUi.warnColor(context),
            onClick = {
                sheet.dialog.dismiss()
                actions.managePermission(permission)
                actions.refreshSettings()
            }
        )
    }
}
