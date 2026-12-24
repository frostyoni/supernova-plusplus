@file:Suppress(
    "LongMethod", "ReturnCount", "MagicNumber", "MaxLineLength", "TooManyFunctions",
    "LargeClass", "UnusedPrivateMember", "CyclomaticComplexMethod"
)

package com.supernova.launcher.ui.settings

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.TimePickerDialog
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.launcher.AppFormat
import com.supernova.launcher.R
import com.supernova.launcher.automation.AutomationStore
import com.supernova.launcher.data.AutoSurfaceStore
import com.supernova.launcher.data.ChargerProbe
import com.supernova.launcher.data.ConditionTrees
import com.supernova.launcher.data.ContextCondition
import com.supernova.launcher.data.ContextFeedMode
import com.supernova.launcher.data.ContextNeed
import com.supernova.launcher.data.ContextRule
import com.supernova.launcher.data.ContextTrigger
import com.supernova.launcher.data.ContextualDockStore
import com.supernova.launcher.data.LauncherPrefs
import com.supernova.launcher.data.SetupConflicts
import com.supernova.launcher.ui.DialogField
import com.supernova.launcher.ui.LauncherViewModel
import com.supernova.launcher.ui.dp
import java.util.Calendar
import java.util.UUID

// Settings → Contexts: author live situations once; dock and widget stacks
// consume them. Dock keeps only auto-turn (dockItems).
object ContextualDockSettings {

    private const val REQUEST_PERMISSION = 712

    private data class PairedDevice(val name: String, val address: String)

    // Full Contexts page (peer of Scenes).
    fun items(
        context: Context,
        viewModel: LauncherViewModel,
        actions: SettingsCatalogue.Actions = SettingsCatalogue.Actions()
    ): List<SettingItem> {
        val rules = ContextualDockStore.rules(context)
        val conflicts = SetupConflicts.contexts(rules, AutomationStore.conditionGroups(context))
        val dockPages = viewModel.state.value.prefs.dockPages.coerceAtLeast(1)
        val masterOff: (LauncherPrefs) -> Boolean = { !ContextualDockStore.isEnabled(context) }
        return buildList {
            if (!AutomationStore.isEnabled(context)) {
                add(
                    SettingItem.Row(
                        R.string.automation_off_row,
                        subtitle = { context.getString(R.string.automation_master_off) },
                        onClick = { actions.openSection(R.string.settings_section_automation) },
                        look = SettingItem.RowLook(icon = R.drawable.ic_settings_warn, warn = true)
                    ).describedBy(R.string.automation_master_off)
                )
            }
            add(
                SettingItem.Toggle(
                    R.string.settings_section_contexts,
                    get = { ContextualDockStore.isEnabled(context) },
                    set = { ContextualDockStore.setEnabled(context, it) },
                    subtitle = R.string.contexts_summary
                )
            )
            add(
                SettingItem.Row(
                    R.string.contextual_dock_how,
                    subtitle = { context.getString(R.string.contexts_how_summary) },
                    onClick = { showHowItWorks(context) },
                    look = SettingItem.RowLook(end = 0)
                )
            )
            add(
                SettingItem.Row(
                    R.string.guides_context_entry,
                    subtitle = { context.getString(R.string.guides_context_entry_subtitle) },
                    onClick = { AutomationGuides.showContextWizard(context, viewModel, actions = actions) },
                    look = SettingItem.RowLook(icon = R.drawable.ic_settings_labs)
                )
            )
            add(SettingItem.Header(R.string.contextual_dock_contexts))
            if (rules.isEmpty()) {
                add(
                    SettingItem.Row(
                        R.string.contextual_dock_none,
                        subtitle = { context.getString(R.string.contexts_none_summary) },
                        onClick = {},
                        look = SettingItem.RowLook(end = 0, tappable = false)
                    ).waitsOn(R.string.settings_section_contexts, masterOff)
                )
            }
            rules.forEach { rule ->
                val mine = SetupConflicts.involving(rule.id, conflicts)
                val row = SettingItem.Row(
                    0,
                    titleText = ruleTitle(context, rule),
                    subtitle = {
                        val groups = AutomationStore.conditionGroups(context)
                        val conditions = ConditionTreeUi.summary(
                            context, ConditionTrees.contextRoot(rule), groups
                        )
                        buildString {
                            append(conditions)
                            append(" · ")
                            append(
                                if (rule.enabled) ruleStatus(context, rule, dockPages)
                                else context.getString(R.string.contexts_disabled)
                            )
                            if (rule.feedMode != ContextFeedMode.LEAVE) {
                                append(" · ")
                                append(context.getString(feedModeLabel(rule.feedMode)))
                            }
                            panelBindingSummary(
                                context, viewModel.state.value.prefs, rule
                            )?.let {
                                append(" · ")
                                append(it)
                            }
                            if (mine.isNotEmpty()) {
                                append('\n')
                                append(context.getString(R.string.setup_conflicts_row_hint, mine.size))
                            }
                        }
                    },
                    onClick = { editRule(context, viewModel, rule) },
                    look = SettingItem.RowLook(
                        icon = if (mine.isEmpty()) 0 else R.drawable.ic_settings_warn,
                        warn = mine.isNotEmpty()
                    )
                ).waitsOn(R.string.settings_section_contexts, masterOff)
                if (mine.isNotEmpty()) row.withWarn { SetupConflictUi.show(context, mine) }
                add(row)
            }
            add(
                SettingItem.Row(
                    R.string.contexts_add,
                    subtitle = { context.getString(R.string.contexts_add_summary) },
                    onClick = { editRule(context, viewModel, null) },
                    look = SettingItem.RowLook(icon = R.drawable.ic_menu_add)
                ).waitsOn(R.string.settings_section_contexts, masterOff)
            )
        }
    }

    // Dock page: auto-turn + jump to Contexts authoring.
    fun dockItems(context: Context, openContexts: () -> Unit): List<SettingItem> {
        val masterOff: (LauncherPrefs) -> Boolean = {
            !it.dockEnabled || !ContextualDockStore.isEnabled(context)
        }
        return listOf(
            SettingItem.Row(
                R.string.contexts_open_from_dock,
                subtitle = { context.getString(R.string.contexts_open_from_dock_summary) },
                onClick = openContexts
            ).waitsOn(R.string.dock_enabled) { !it.dockEnabled },
            SettingItem.Toggle(
                R.string.contextual_dock_auto_turn,
                get = { ContextualDockStore.autoTurn(context) },
                set = { ContextualDockStore.setAutoTurn(context, it) },
                subtitle = R.string.contextual_dock_auto_turn_summary
            ).waitsOn(R.string.settings_section_contexts, masterOff)
        )
    }

    private fun showHowItWorks(context: Context) {
        val padH = context.dp(24)
        val padTop = context.dp(12)
        val sectionGap = context.dp(14)
        val bodyGap = context.dp(4)
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padH, padTop, padH, context.dp(8))
        }
        fun addText(text: String, sizeSp: Float, bold: Boolean = false, topMargin: Int = 0, alpha: Float = 1f) {
            val tv = TextView(context).apply {
                this.text = text
                textSize = sizeSp
                if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
                this.alpha = alpha
                setLineSpacing(0f, 1.25f)
            }
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { this.topMargin = topMargin }
            container.addView(tv, lp)
        }
        addText(context.getString(R.string.contextual_dock_how_message), 14f, alpha = 0.9f)
        val sections = listOf(
            R.string.contextual_dock_how_triggers_title to R.string.contextual_dock_how_triggers_body,
            R.string.contextual_dock_how_multiple_title to R.string.contextual_dock_how_multiple_body,
            R.string.contextual_dock_how_control_title to R.string.contextual_dock_how_control_body,
            R.string.contextual_dock_how_privacy_title to R.string.contextual_dock_how_privacy_body
        )
        sections.forEach { (titleRes, bodyRes) ->
            addText(context.getString(titleRes), 14f, bold = true, topMargin = sectionGap)
            addText(context.getString(bodyRes), 13.5f, topMargin = bodyGap, alpha = 0.85f)
        }
        val scroll = android.widget.ScrollView(context).apply { addView(container) }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.contextual_dock_how)
            .setView(scroll)
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    // ---- Labels -----------------------------------------------------------

    fun ruleTitle(context: Context, rule: ContextRule): String {
        val named = rule.name.trim()
        if (named.isNotEmpty()) return named
        return context.getString(R.string.contexts_unnamed)
    }

    // Stack picker / link rows: append conditions when the name is blank or shared.
    fun rulePickerLabel(context: Context, rule: ContextRule, among: List<ContextRule>): String {
        val title = ruleTitle(context, rule)
        val name = rule.name.trim()
        val ambiguous = name.isEmpty() ||
            among.count { it.name.trim().equals(name, ignoreCase = true) } > 1
        if (!ambiguous) return title
        val groups = AutomationStore.conditionGroups(context)
        val conditions = ConditionTreeUi.summary(context, ConditionTrees.contextRoot(rule), groups)
        return "$title · $conditions"
    }

    private fun ruleStatus(context: Context, rule: ContextRule, dockPages: Int): String {
        val leaves = ConditionTrees.contextLeaves(rule, AutomationStore.conditionGroups(context))
        val missing = leaves.firstNotNullOfOrNull { missing(context, it.trigger) }
        val charger = ChargerProbe.peek(context)
        val ready = when {
            missing != null ->
                context.getString(R.string.contextual_dock_waiting, context.getString(missing.title))
            leaves.any { ChargerProbe.needsPowerReading(it.trigger) } &&
                charger != null && charger.watts == null ->
                context.getString(R.string.contexts_watts_unavailable)
            else -> context.getString(R.string.contextual_dock_ready)
        }
        val page = rule.page ?: return ready
        val pageBit = when {
            page !in 0 until dockPages -> context.getString(R.string.contexts_page_missing)
            dockPages <= 1 -> context.getString(R.string.contexts_dock_needs_pages)
            else -> pageLabel(context, page)
        }
        return context.getString(R.string.contextual_dock_rule_title, pageBit, ready)
    }

    private fun pageLabel(context: Context, page: Int): String {
        val number = AppFormat.number(context, page + 1)
        return if (page == 0) {
            context.getString(R.string.contextual_dock_page_main, number)
        } else {
            context.getString(R.string.contextual_dock_page, number)
        }
    }

    private fun pageRowLabel(context: Context, page: Int?): String =
        if (page == null) context.getString(R.string.contexts_no_dock_page)
        else context.getString(R.string.contextual_dock_page_row, pageLabel(context, page))

    private fun panelPageLabel(context: Context, page: Int): String {
        val number = AppFormat.number(context, page + 1)
        return if (page == 0) {
            context.getString(R.string.contextual_panel_page_main, number)
        } else {
            context.getString(R.string.contextual_panel_page, number)
        }
    }

    private fun panelPageRowLabel(context: Context, page: Int?): String =
        if (page == null) context.getString(R.string.contexts_no_panel_page)
        else context.getString(R.string.contexts_panel_page_row, panelPageLabel(context, page))

    private fun panelBindingSummary(context: Context, prefs: LauncherPrefs, rule: ContextRule): String? {
        val page = rule.panelPage ?: return null
        val pages = prefs.feedShortcutPages.coerceAtLeast(1)
        return when {
            !prefs.feedShortcutPanel -> context.getString(R.string.contexts_panel_needs_panel)
            pages <= 1 -> context.getString(R.string.contexts_panel_needs_pages)
            page !in 0 until pages -> context.getString(R.string.contexts_panel_page_missing)
            else -> panelPageRowLabel(context, page)
        }
    }

    fun conditionLabel(context: Context, condition: ContextCondition): String = when (condition.trigger) {
        ContextTrigger.AUDIO_DEVICE -> {
            val name = condition.deviceName?.takeIf { it.isNotBlank() }
            val address = condition.deviceAddress?.takeIf { it.isNotBlank() }
            when {
                name != null && address != null -> context.getString(
                    R.string.contextual_dock_trigger_device_named_mac, name, address
                )
                name != null -> context.getString(R.string.contextual_dock_trigger_device_named, name)
                address != null -> address
                else -> context.getString(R.string.contextual_dock_device_unnamed)
            }
        }
        ContextTrigger.CALENDAR_KEYWORD -> context.getString(
            R.string.contextual_dock_trigger_calendar_named, condition.keyword.orEmpty()
        )
        ContextTrigger.TIME_WINDOW -> context.getString(
            R.string.contextual_dock_window,
            daysLabel(context, condition.days),
            clock(context, condition.fromMinute),
            clock(context, condition.toMinute)
        )
        ContextTrigger.HOURLY_USAGE -> context.getString(
            R.string.contextual_dock_trigger_hourly_usage_named,
            condition.minLaunches.coerceAtLeast(1)
        )
        else -> context.getString(triggerName(condition.trigger))
    }

    // Human summary of the entry/exit delays a condition actually uses,
    // resolving blank per-condition values against the global defaults.
    fun conditionDelaySummary(context: Context, condition: ContextCondition): String {
        val defaults = com.supernova.launcher.automation.AutomationStore.hysteresis(context)
            .forTrigger(condition.trigger)
        val entry = condition.entryDelayMs ?: defaults.entryMs
        val exit = condition.exitDelayMs ?: defaults.exitMs
        if (entry <= 0L && exit <= 0L) return context.getString(R.string.context_delay_summary_none)
        fun seconds(ms: Long): String = context.getString(
            R.string.automation_seconds_value, (ms / 1000L).toString()
        )
        return context.getString(R.string.context_delay_summary, seconds(entry), seconds(exit))
    }

    @StringRes
    private fun triggerName(trigger: ContextTrigger): Int = when (trigger) {
        ContextTrigger.WIRED_HEADPHONES -> R.string.contextual_dock_trigger_wired
        ContextTrigger.BLUETOOTH_AUDIO -> R.string.contextual_dock_trigger_bluetooth
        ContextTrigger.AUDIO_DEVICE -> R.string.contextual_dock_trigger_device
        ContextTrigger.MEDIA_PLAYING -> R.string.contextual_dock_trigger_media
        ContextTrigger.CHARGING_CABLE -> R.string.contextual_dock_trigger_cable
        ContextTrigger.CHARGING_WIRELESS -> R.string.contextual_dock_trigger_wireless
        ContextTrigger.CHARGING_FAST -> R.string.contextual_dock_trigger_fast
        ContextTrigger.CHARGING_SLOW -> R.string.contextual_dock_trigger_slow
        ContextTrigger.CHARGING_ANY -> R.string.contextual_dock_trigger_charging_any
        ContextTrigger.CHARGING_FULL -> R.string.contextual_dock_trigger_charging_full
        ContextTrigger.NOT_CHARGING -> R.string.contextual_dock_trigger_not_charging
        ContextTrigger.CALENDAR_KEYWORD -> R.string.contextual_dock_trigger_calendar
        ContextTrigger.TIME_WINDOW -> R.string.contextual_dock_trigger_time
        ContextTrigger.HOURLY_USAGE -> R.string.contextual_dock_trigger_hourly_usage
    }

    private fun daysLabel(context: Context, days: Set<Int>): String =
        if (days.isEmpty() || days.size == 7) {
            context.getString(R.string.contextual_dock_every_day)
        } else {
            days.sorted().joinToString(", ") { weekdayName(context, it) }
        }

    // A clock time, in the phone's own 12- or 24-hour style.
    private fun clock(context: Context, minute: Int): String {
        val time = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, minute / 60)
            set(Calendar.MINUTE, minute % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return AppFormat.time(context, time.timeInMillis)
    }

    // A localized short weekday name for an ISO day (1 = Mon .. 7 = Sun).
    private fun weekdayName(context: Context, isoDay: Int): String {
        val day = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, isoDay - 1)
        }
        return AppFormat.date(context, day.timeInMillis, AppFormat.WEEKDAY)
    }

    // ---- Permissions ------------------------------------------------------

    private fun permissionFor(need: ContextNeed): LabsPermission? = when (need) {
        ContextNeed.NONE -> null
        ContextNeed.NEARBY_DEVICES -> LabsPermission.NEARBY_DEVICES
        ContextNeed.CALENDAR -> LabsPermission.CALENDAR
        ContextNeed.NOTIFICATION_ACCESS -> LabsPermission.NOTIFICATIONS
    }

    // The permission a trigger needs that the phone does not have yet.
    private fun missing(context: Context, trigger: ContextTrigger): LabsPermission? =
        permissionFor(trigger.need(Build.VERSION.SDK_INT))?.takeUnless { it.granted(context) }

    // Explains the permission a trigger needs; allowing it asks now, and the
    // context is kept either way. A context waits until its permission exists.
    private fun askPermission(context: Context, trigger: ContextTrigger, then: () -> Unit) {
        val permission = missing(context, trigger)
        if (permission == null) {
            then()
            return
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(permission.title)
            .setMessage(context.getString(R.string.contextual_dock_permission_body, context.getString(permission.use)))
            .setPositiveButton(R.string.contextual_dock_allow) { _, _ ->
                requestPermission(context, permission)
                then()
            }
            .setNegativeButton(R.string.contextual_dock_not_now) { _, _ -> then() }
            .show()
    }

    private fun requestPermission(context: Context, permission: LabsPermission) {
        if (permission.runtime.isNotEmpty()) {
            (context as? Activity)?.let { ActivityCompat.requestPermissions(it, permission.runtime, REQUEST_PERMISSION) }
        } else {
            runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        }
    }

    // ---- Editor -----------------------------------------------------------

    private fun editRule(context: Context, viewModel: LauncherViewModel, existing: ContextRule?) {
        if (existing == null) {
            pickCondition(context, current = null, allowRemove = false) { condition ->
                val draft = ContextRule(
                    id = UUID.randomUUID().toString(),
                    page = null,
                    trigger = condition.trigger
                ).withConditions(listOf(condition))
                askName(context, draft, required = true) { named ->
                    choosePage(context, viewModel, existing = null, draft = named) { saved ->
                        save(context, saved)
                    }
                }
            }
            return
        }
        if (existing.name.isBlank()) {
            askName(
                context,
                existing,
                required = true,
                onCancel = { showRuleSummary(context, viewModel, existing) }
            ) { named ->
                save(context, named)
                showRuleSummary(context, viewModel, named)
            }
            return
        }
        showRuleSummary(context, viewModel, existing)
    }

    private fun askName(
        context: Context,
        rule: ContextRule,
        required: Boolean = true,
        onCancel: (() -> Unit)? = null,
        then: (ContextRule) -> Unit
    ) {
        val groups = AutomationStore.conditionGroups(context)
        val conditions = ConditionTreeUi.summary(context, ConditionTrees.contextRoot(rule), groups)
        val input = EditText(context).apply {
            // Prefill only a name the user already chose — never the condition text.
            setText(rule.name.trim())
            hint = context.getString(R.string.contexts_name_hint)
            setSingleLine()
            setSelectAllOnFocus(true)
        }
        var finished = false
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.contexts_name)
            .setMessage(context.getString(R.string.contexts_name_message, conditions))
            .setView(input)
            .setPositiveButton(R.string.ok, null)
            .setNegativeButton(R.string.cancel) { _, _ ->
                if (!finished) {
                    finished = true
                    onCancel?.invoke()
                }
            }
            .create()
        dialog.setOnCancelListener {
            if (!finished) {
                finished = true
                onCancel?.invoke()
            }
        }
        dialog.setOnShowListener {
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val typed = input.text?.toString().orEmpty().trim()
                if (required && typed.isEmpty()) {
                    Toast.makeText(context, R.string.contexts_name_required, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                finished = true
                dialog.dismiss()
                then(rule.copy(name = typed))
            }
        }
        dialog.show()
    }

    private fun showRuleSummary(context: Context, viewModel: LauncherViewModel, rule: ContextRule) {
        val allRules = ContextualDockStore.rules(context)
        val index = allRules.indexOfFirst { it.id == rule.id }
        val dockPages = viewModel.state.value.prefs.dockPages.coerceAtLeast(1)
        val sheet = AutomationUi.sheetText(
            context,
            ruleTitle(context, rule),
            ruleStatus(context, rule, dockPages)
        )
        fun reopen(updated: ContextRule) = showRuleSummary(context, viewModel, updated)
        fun saveAndReopen(updated: ContextRule) {
            save(context, updated)
            reopen(updated)
        }

        sheet.section(R.string.context_menu_section_use)
        sheet.row(
            title = context.getString(
                if (rule.enabled) R.string.contexts_turn_off else R.string.contexts_turn_on
            ),
            subtitle = context.getString(
                if (rule.enabled) R.string.context_menu_enabled_subtitle
                else R.string.context_menu_disabled_subtitle
            ),
            icon = if (rule.enabled) R.drawable.ic_check else R.drawable.ic_menu_close_app,
            iconColor = if (rule.enabled) AutomationUi.okColor(context) else AutomationUi.mutedColor(context),
            value = context.getString(if (rule.enabled) R.string.permission_on else R.string.permission_off),
            valueColor = if (rule.enabled) AutomationUi.okColor(context) else AutomationUi.mutedColor(context),
            end = null,
            onClick = {
                sheet.dialog.dismiss()
                saveAndReopen(rule.copy(enabled = !rule.enabled))
            }
        )
        sheet.row(
            title = context.getString(R.string.contexts_test),
            subtitle = context.getString(R.string.contexts_test_summary),
            icon = R.drawable.ic_media_play,
            iconColor = AutomationUi.mutedColor(context),
            end = null,
            onClick = {
                sheet.dialog.dismiss()
                startContextTrial(context, rule)
            }
        )
        sheet.row(
            title = context.getString(R.string.contexts_name),
            subtitle = ruleTitle(context, rule),
            icon = R.drawable.ic_menu_edit,
            iconColor = AutomationUi.mutedColor(context),
            onClick = {
                sheet.dialog.dismiss()
                askName(
                    context,
                    rule,
                    required = true,
                    onCancel = { reopen(rule) }
                ) { updated ->
                    save(context, updated)
                    reopen(updated)
                }
            }
        )
        sheet.row(
            title = context.getString(R.string.contexts_dock_binding),
            subtitle = pageRowLabel(context, rule.page),
            icon = R.drawable.ic_settings_dock,
            iconColor = AutomationUi.mutedColor(context),
            onClick = {
                sheet.dialog.dismiss()
                choosePage(context, viewModel, existing = rule, draft = rule) { updated ->
                    save(context, updated)
                    reopen(updated)
                }
            }
        )

        sheet.row(
            title = context.getString(R.string.contexts_panel_binding),
            subtitle = panelPageRowLabel(context, rule.panelPage),
            icon = R.drawable.ic_settings_feed,
            iconColor = AutomationUi.mutedColor(context),
            onClick = {
                sheet.dialog.dismiss()
                choosePanelPage(context, viewModel, draft = rule) { updated ->
                    save(context, updated)
                    reopen(updated)
                }
            }
        )

        sheet.row(
            title = context.getString(R.string.contexts_feed_binding),
            subtitle = context.getString(feedModeLabel(rule.feedMode)),
            icon = R.drawable.ic_settings_feed,
            iconColor = AutomationUi.mutedColor(context),
            onClick = {
                sheet.dialog.dismiss()
                chooseFeedMode(context, draft = rule) { updated ->
                    save(context, updated)
                    reopen(updated)
                }
            }
        )

        sheet.section(R.string.context_menu_section_conditions)
        val groups = AutomationStore.conditionGroups(context)
        sheet.row(
            title = context.getString(R.string.context_menu_section_conditions),
            subtitle = ConditionTreeUi.summary(context, ConditionTrees.contextRoot(rule), groups),
            icon = R.drawable.ic_settings_contexts,
            iconColor = AutomationUi.mutedColor(context),
            onClick = {
                sheet.dialog.dismiss()
                ConditionTreeUi.edit(
                    context = context,
                    title = ruleTitle(context, rule),
                    initial = ConditionTrees.contextRoot(rule),
                    groups = groups,
                    allowEmpty = false,
                    onSave = { tree ->
                        val updated = rule.withConditionTree(tree)
                        save(context, updated)
                        reopen(updated)
                    },
                    onCancel = { reopen(rule) }
                )
            }
        )

        sheet.section(R.string.context_menu_section_manage)
        sheet.row(
            title = context.getString(R.string.scene_duplicate),
            subtitle = context.getString(R.string.context_duplicate_subtitle),
            icon = R.drawable.ic_menu_paste,
            iconColor = AutomationUi.mutedColor(context),
            onClick = {
                sheet.dialog.dismiss()
                val copyName = uniqueContextCopyName(context, ruleTitle(context, rule))
                val copy = rule.copy(
                    id = UUID.randomUUID().toString(),
                    name = copyName,
                    enabled = false
                )
                save(context, copy)
                Toast.makeText(
                    context,
                    context.getString(R.string.context_duplicated, copyName),
                    Toast.LENGTH_SHORT
                ).show()
                showRuleSummary(context, viewModel, copy)
            }
        )
        if (index > 0) {
            sheet.row(
                title = context.getString(R.string.contextual_dock_move_up),
                icon = R.drawable.ic_stack_up,
                iconColor = AutomationUi.mutedColor(context),
                end = null,
                onClick = {
                    sheet.dialog.dismiss()
                    moveRule(context, rule.id, -1)
                    reopen(rule)
                }
            )
        }
        if (index in 0 until allRules.lastIndex) {
            sheet.row(
                title = context.getString(R.string.contextual_dock_move_down),
                icon = R.drawable.ic_stack_down,
                iconColor = AutomationUi.mutedColor(context),
                end = null,
                onClick = {
                    sheet.dialog.dismiss()
                    moveRule(context, rule.id, +1)
                    reopen(rule)
                }
            )
        }
        sheet.row(
            title = context.getString(R.string.contextual_dock_delete),
            icon = R.drawable.ic_menu_remove,
            iconColor = AutomationUi.warnColor(context),
            end = null,
            onClick = {
                sheet.dialog.dismiss()
                confirmDeleteRule(context, rule.id)
            }
        )
        sheet.primaryButton(R.string.ok) { sheet.dialog.dismiss() }
        sheet.show()
    }

    private fun uniqueContextCopyName(context: Context, original: String): String {
        val base = original.ifBlank { context.getString(R.string.contexts_unnamed) }
        return com.supernova.launcher.data.CopyNames.unique(
            context.getString(R.string.context_copy_name, base),
            ContextualDockStore.rules(context).map { it.name }
        )
    }

    private fun moveRule(context: Context, id: String, delta: Int) {
        val rules = ContextualDockStore.rules(context).toMutableList()
        val idx = rules.indexOfFirst { it.id == id }
        val target = idx + delta
        if (idx < 0 || target !in rules.indices) return
        val item = rules.removeAt(idx)
        rules.add(target, item)
        ContextualDockStore.saveRules(context, rules)
    }

    fun pickCondition(
        context: Context,
        current: ContextCondition?,
        allowRemove: Boolean,
        onRemove: (() -> Unit)? = null,
        then: (ContextCondition) -> Unit
    ) {
        // Scrollable bottom sheet instead of a fixed list dialog: with all
        // trigger types the list is taller than a phone dialog and the last
        // rows (hourly usage, time window) were getting clipped.
        val sheet = AutomationUi.sheet(
            context,
            R.string.contextual_dock_step_trigger,
            context.getString(
                if (current == null) R.string.contextual_dock_step_trigger_add
                else R.string.contextual_dock_step_trigger_edit
            )
        )
        ContextTrigger.entries.forEach { trigger ->
            val selected = current?.trigger == trigger
            sheet.row(
                title = context.getString(triggerName(trigger)),
                icon = if (selected) R.drawable.ic_check else null,
                iconColor = if (selected) AutomationUi.okColor(context) else null,
                value = if (selected) context.getString(R.string.context_menu_current) else null,
                onClick = {
                    sheet.dialog.dismiss()
                    configureCondition(context, current, trigger, then)
                }
            )
        }
        if (allowRemove && onRemove != null) {
            sheet.secondaryButton(R.string.contextual_dock_remove_condition) {
                sheet.dialog.dismiss()
                onRemove()
            }
        }
        sheet.primaryButton(R.string.cancel) { sheet.dialog.dismiss() }
        sheet.show()
    }

    private fun configureCondition(
        context: Context,
        existing: ContextCondition?,
        trigger: ContextTrigger,
        then: (ContextCondition) -> Unit
    ) {
        val keep = existing?.takeIf { it.trigger == trigger }
        val draft = ContextCondition(
            trigger = trigger,
            deviceAddress = keep?.deviceAddress,
            deviceName = keep?.deviceName,
            keyword = keep?.keyword,
            days = keep?.days.orEmpty(),
            fromMinute = keep?.fromMinute ?: 0,
            toMinute = keep?.toMinute ?: 0,
            entryDelayMs = keep?.entryDelayMs,
            exitDelayMs = keep?.exitDelayMs,
            minLaunches = keep?.minLaunches ?: 1
        )
        // Existing condition flows stay the same; delays are edited from the
        // condition list / "Condition delays" entry instead of adding a step
        // to every condition creation.
        val finish: (ContextCondition) -> Unit = { cond ->
            askPermission(context, cond.trigger) { then(cond) }
        }
        val timeSeed = if (trigger == ContextTrigger.TIME_WINDOW && keep == null) {
            draft.copy(fromMinute = 9 * 60, toMinute = 17 * 60)
        } else {
            draft
        }
        when (trigger) {
            ContextTrigger.AUDIO_DEVICE -> pickDevice(context, draft, finish)
            ContextTrigger.CALENDAR_KEYWORD -> askKeyword(context, draft, finish)
            ContextTrigger.TIME_WINDOW -> askDays(context, timeSeed, finish)
            ContextTrigger.HOURLY_USAGE -> askLaunchThreshold(context, draft, finish)
            ContextTrigger.CHARGING_FAST, ContextTrigger.CHARGING_SLOW -> warnWatts(context) {
                finish(draft)
            }
            else -> finish(draft)
        }
    }

    private fun askLaunchThreshold(
        context: Context,
        draft: ContextCondition,
        then: (ContextCondition) -> Unit
    ) {
        val input = EditText(context).apply {
            setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(draft.minLaunches.coerceAtLeast(1).toString())
            hint = context.getString(R.string.contextual_dock_hourly_usage_hint)
        }
        val help = TextView(context).apply {
            setText(R.string.contextual_dock_hourly_usage_help)
            textSize = 12f
            setPadding(context.dp(24), context.dp(8), context.dp(24), 0)
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(DialogField.wrap(input))
            addView(help)
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.contextual_dock_trigger_hourly_usage)
            .setView(column)
            .setPositiveButton(R.string.save) { _, _ ->
                val count = (input.text?.toString()?.trim()?.toIntOrNull() ?: 1).coerceIn(1, 999)
                then(draft.copy(minLaunches = count))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // Fast/slow need the battery wattage extras; many phones never send them.
    private fun warnWatts(context: Context, then: () -> Unit) {
        val plugged = ChargerProbe.peek(context)
        val body = when {
            plugged != null && plugged.watts == null ->
                context.getString(R.string.contexts_watts_needed_now)
            else -> context.getString(R.string.contexts_watts_needed)
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.contexts_watts_title)
            .setMessage(body)
            .setPositiveButton(R.string.ok) { _, _ -> then() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // Per-condition hysteresis: blank means use the trigger's global default;
    // 0 means explicitly no delay; otherwise seconds. Entry and exit are
    // independent.
    fun askDelays(context: Context, condition: ContextCondition, then: (ContextCondition) -> Unit) {
        val defaults = com.supernova.launcher.automation.AutomationStore.hysteresis(context)
            .forTrigger(condition.trigger)
        fun secondsText(ms: Long?): String = ms?.let { (it / 1000L).toString() }.orEmpty()
        val entry = EditText(context).apply {
            setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(secondsText(condition.entryDelayMs))
            hint = context.getString(
                R.string.context_delay_default_hint, (defaults.entryMs / 1000L).toString()
            )
        }
        val exit = EditText(context).apply {
            setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(secondsText(condition.exitDelayMs))
            hint = context.getString(
                R.string.context_delay_default_hint, (defaults.exitMs / 1000L).toString()
            )
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, context.dp(4), 0, 0)
            addView(DialogField.wrap(entry))
            addView(DialogField.wrap(exit))
            addView(TextView(context).apply {
                setText(R.string.context_delay_help)
                textSize = 12f
                setPadding(context.dp(24), context.dp(8), context.dp(24), 0)
            })
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.context_delays_title)
            .setMessage(context.getString(R.string.context_delays_for, conditionLabel(context, condition)))
            .setView(column)
            .setPositiveButton(R.string.save) { _, _ ->
                fun parse(field: EditText): Long? {
                    val raw = field.text?.toString()?.trim().orEmpty()
                    if (raw.isEmpty()) return null
                    return (raw.toLongOrNull()?.coerceIn(0L, 86_400L) ?: 0L) * 1000L
                }
                then(condition.copy(entryDelayMs = parse(entry), exitDelayMs = parse(exit)))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    @SuppressLint("MissingPermission")
    private fun pickDevice(context: Context, draft: ContextCondition, then: (ContextCondition) -> Unit) {
        val devices = if (missing(context, ContextTrigger.AUDIO_DEVICE) == null) {
            pairedAudioDevices(context)
        } else {
            emptyList()
        }
        val labels = buildList {
            devices.forEach { device -> add("${device.name} · ${device.address}") }
            add(context.getString(R.string.contextual_dock_device_manual_mac))
            add(context.getString(R.string.contextual_dock_device_manual_name))
        }.toTypedArray()
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.contextual_dock_device_pick)
            .setItems(labels) { _, which ->
                when {
                    which < devices.size -> {
                        val device = devices[which]
                        then(draft.copy(deviceAddress = device.address, deviceName = device.name))
                    }
                    which == devices.size -> {
                        val input = EditText(context).apply { setSingleLine() }
                        MaterialAlertDialogBuilder(context)
                            .setTitle(R.string.contextual_dock_device_mac_title)
                            .setMessage(R.string.contextual_dock_device_mac_help)
                            .setView(input)
                            .setPositiveButton(R.string.save) { _, _ ->
                                val mac = input.text?.toString()?.trim().orEmpty()
                                if (mac.isNotBlank()) {
                                    then(draft.copy(deviceAddress = mac, deviceName = null))
                                }
                            }
                            .setNegativeButton(R.string.cancel, null)
                            .show()
                    }
                    else -> {
                        val input = EditText(context).apply { setSingleLine() }
                        MaterialAlertDialogBuilder(context)
                            .setTitle(R.string.contextual_dock_device_name_title)
                            .setView(input)
                            .setPositiveButton(R.string.save) { _, _ ->
                                val name = input.text?.toString()?.trim().orEmpty()
                                if (name.isNotBlank()) {
                                    then(draft.copy(deviceAddress = null, deviceName = name))
                                }
                            }
                            .setNegativeButton(R.string.cancel, null)
                            .show()
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // Paired devices that say they are audio: headphones, earbuds, speakers, car kits.
    @SuppressLint("MissingPermission")
    private fun pairedAudioDevices(context: Context): List<PairedDevice> {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return emptyList()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return emptyList()
        }
        return runCatching { adapter.bondedDevices.orEmpty().toList() }.getOrDefault(emptyList())
            .filter { device ->
                val major = device.bluetoothClass?.majorDeviceClass
                major == BluetoothClass.Device.Major.AUDIO_VIDEO || major == BluetoothClass.Device.Major.UNCATEGORIZED
            }
            .map { PairedDevice(name = it.name.orEmpty().ifBlank { it.address }, address = it.address) }
            .sortedBy { it.name }
    }

    private fun askKeyword(context: Context, draft: ContextCondition, then: (ContextCondition) -> Unit) {
        val input = EditText(context).apply {
            setSingleLine()
            hint = context.getString(R.string.contextual_dock_keyword_hint)
            setText(draft.keyword.orEmpty())
        }
        val help = TextView(context).apply {
            setText(R.string.contextual_dock_keyword_help)
            textSize = 12f
            setPadding(0, context.dp(8), 0, 0)
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(24), context.dp(8), context.dp(24), 0)
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(help)
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.contextual_dock_trigger_calendar)
            .setView(column)
            .setPositiveButton(R.string.save) { _, _ ->
                val word = input.text.toString().trim()
                if (word.isBlank()) {
                    Toast.makeText(context, R.string.contextual_dock_keyword_required, Toast.LENGTH_SHORT).show()
                } else {
                    then(draft.copy(keyword = word))
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun askDays(context: Context, draft: ContextCondition, then: (ContextCondition) -> Unit) {
        val chosen = BooleanArray(7) { draft.days.isEmpty() || (it + 1) in draft.days }
        val labels = (1..7).map { weekdayName(context, it) }.toTypedArray()
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.contextual_dock_days)
            .setMultiChoiceItems(labels, chosen) { _, which, checked -> chosen[which] = checked }
            .setPositiveButton(R.string.save) { _, _ ->
                val days = chosen.indices.filter { chosen[it] }.map { it + 1 }.toSet()
                if (days.isEmpty()) {
                    Toast.makeText(context, R.string.contextual_dock_days_required, Toast.LENGTH_SHORT).show()
                } else {
                    askTimes(context, draft.copy(days = if (days.size == 7) emptySet() else days), then)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // From, then Until. The same time for both means all day.
    private fun askTimes(context: Context, draft: ContextCondition, then: (ContextCondition) -> Unit) {
        val is24 = DateFormat.is24HourFormat(context)
        // Keep 00:00–00:00 as all day; new windows were seeded to 09:00–17:00.
        val fromMinute = draft.fromMinute
        val untilMinute = draft.toMinute
        TimePickerDialog(
            context,
            { _, hour, minute ->
                val from = hour * 60 + minute
                TimePickerDialog(
                    context,
                    { _, untilHour, untilMin ->
                        then(draft.copy(fromMinute = from, toMinute = untilHour * 60 + untilMin))
                    },
                    untilMinute / 60,
                    untilMinute % 60,
                    is24
                ).apply { setTitle(R.string.contextual_dock_until) }.show()
            },
            fromMinute / 60,
            fromMinute % 60,
            is24
        ).apply { setTitle(R.string.contextual_dock_from) }.show()
    }

    private fun feedModeLabel(mode: ContextFeedMode): Int = when (mode) {
        ContextFeedMode.LEAVE -> R.string.contexts_feed_leave
        ContextFeedMode.SHOW -> R.string.contexts_feed_show
        ContextFeedMode.HIDE -> R.string.contexts_feed_hide
    }

    private fun chooseFeedMode(
        context: Context,
        draft: ContextRule,
        onPicked: (ContextRule) -> Unit
    ) {
        val values = ContextFeedMode.entries
        val labels = values.map { context.getString(feedModeLabel(it)) }.toTypedArray()
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.contexts_feed_binding)
            .setSingleChoiceItems(labels, values.indexOf(draft.feedMode)) { picked, which ->
                picked.dismiss()
                onPicked(draft.copy(feedMode = values[which]))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun choosePage(
        context: Context,
        viewModel: LauncherViewModel,
        existing: ContextRule?,
        draft: ContextRule,
        onPicked: (ContextRule) -> Unit
    ) {
        val pages = viewModel.state.value.prefs.dockPages.coerceAtLeast(1)
        val labels = buildList {
            add(context.getString(R.string.contexts_no_dock_page))
            for (i in 0 until pages) add(pageLabel(context, i))
        }.toTypedArray()
        val selected = when (val page = draft.page) {
            null -> 0
            else -> (page + 1).coerceIn(1, labels.lastIndex)
        }
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.contexts_dock_binding)
            .setSingleChoiceItems(labels, selected) { picked, which ->
                picked.dismiss()
                onPicked(draft.copy(page = if (which == 0) null else which - 1))
            }
            .setNegativeButton(R.string.cancel, null)
        if (existing != null) {
            dialog.setNeutralButton(R.string.contextual_dock_delete) { _, _ ->
                deleteRule(context, existing.id)
            }
        }
        dialog.show()
    }

    private fun choosePanelPage(
        context: Context,
        viewModel: LauncherViewModel,
        draft: ContextRule,
        onPicked: (ContextRule) -> Unit
    ) {
        val pages = viewModel.state.value.prefs.feedShortcutPages
            .coerceIn(1, com.supernova.launcher.data.ShortcutPanelPages.MAX_PAGES)
        val labels = buildList {
            add(context.getString(R.string.contexts_no_panel_page))
            for (i in 0 until pages) add(panelPageLabel(context, i))
        }.toTypedArray()
        val selected = when (val page = draft.panelPage) {
            null -> 0
            else -> (page + 1).coerceIn(1, labels.lastIndex)
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.contexts_panel_binding)
            .setSingleChoiceItems(labels, selected) { picked, which ->
                picked.dismiss()
                onPicked(draft.copy(panelPage = if (which == 0) null else which - 1))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun startContextTrial(context: Context, rule: ContextRule) {
        if (com.supernova.launcher.data.TrialStore.isActive(context)) {
            Toast.makeText(context, R.string.trial_already_active, Toast.LENGTH_SHORT).show()
            return
        }
        val launcher = com.supernova.launcher.LauncherActivity.live()
        if (launcher == null) {
            Toast.makeText(context, R.string.trial_home_needed, Toast.LENGTH_SHORT).show()
            return
        }
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        if (nm != null && !nm.areNotificationsEnabled()) {
            Toast.makeText(context, R.string.trial_need_notifications, Toast.LENGTH_LONG).show()
        }
        launcher.startContextTrial(rule)
        Toast.makeText(context, R.string.trial_started, Toast.LENGTH_SHORT).show()
    }

    private fun save(context: Context, rule: ContextRule) {
        val rules = ContextualDockStore.rules(context)
        val next = if (rules.any { it.id == rule.id }) {
            rules.map { if (it.id == rule.id) rule else it }
        } else {
            rules + rule
        }
        ContextualDockStore.saveRules(context, next)
        val name = rule.name.trim()
        if (name.isNotEmpty() && next.count { it.name.trim().equals(name, ignoreCase = true) } > 1) {
            Toast.makeText(context, R.string.contexts_name_duplicate, Toast.LENGTH_LONG).show()
        }
    }

    private fun confirmDeleteRule(context: Context, id: String) {
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.context_delete_confirm_title)
            .setMessage(R.string.context_delete_confirm_message)
            .setPositiveButton(R.string.contextual_dock_delete) { _, _ -> deleteRule(context, id) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun deleteRule(context: Context, id: String) {
        ContextualDockStore.saveRules(
            context,
            ContextualDockStore.rules(context).filterNot { it.id == id }
        )
        AutoSurfaceStore.unlinkRule(context, id)
    }

    private fun update(context: Context, id: String, change: (ContextRule) -> ContextRule) {
        val rules = ContextualDockStore.rules(context)
        ContextualDockStore.saveRules(context, rules.map { if (it.id == id) change(it) else it })
    }
}
