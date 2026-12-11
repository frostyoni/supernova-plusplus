@file:Suppress("LongMethod", "ReturnCount", "MagicNumber", "MaxLineLength", "TooManyFunctions")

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
import com.supernova.launcher.data.ContextCondition
import com.supernova.launcher.data.ContextNeed
import com.supernova.launcher.data.ContextRule
import com.supernova.launcher.data.ContextTrigger
import com.supernova.launcher.data.ContextualDockStore
import com.supernova.launcher.data.LauncherPrefs
import com.supernova.launcher.ui.LauncherViewModel
import com.supernova.launcher.ui.dp
import java.util.Calendar
import java.util.UUID

// The Dock section's contextual rows: the switch, how it works, auto-turn,
// and the contexts themselves. Each context is a switch that opens its
// editor on a tap: trigger, then what the trigger needs, then the page.
object ContextualDockSettings {

    private const val REQUEST_PERMISSION = 712

    private data class PairedDevice(val name: String, val address: String)

    fun items(context: Context, viewModel: LauncherViewModel): List<SettingItem> {
        val rules = ContextualDockStore.rules(context)
        // Greyed while the dock or the switch is off; the switch itself waits on the dock.
        val masterOff: (LauncherPrefs) -> Boolean = { !it.dockEnabled || !ContextualDockStore.isEnabled(context) }
        val notEnoughPages: (LauncherPrefs) -> Int? = {
            if (it.dockPages < 2) R.string.contextual_dock_needs_pages else null
        }
        return buildList {
            add(
                SettingItem.Toggle(
                    R.string.contextual_dock,
                    get = { ContextualDockStore.isEnabled(context) },
                    set = { ContextualDockStore.setEnabled(context, it) },
                    subtitle = R.string.contextual_dock_summary
                ).waitsOn(R.string.dock_enabled) { !it.dockEnabled }
            )
            add(
                SettingItem.Row(
                    R.string.contextual_dock_how,
                    subtitle = { context.getString(R.string.contextual_dock_how_summary) },
                    onClick = { showHowItWorks(context) },
                    look = SettingItem.RowLook(end = 0)
                ).waitsOn(R.string.dock_enabled) { !it.dockEnabled }
            )
            add(
                SettingItem.Toggle(
                    R.string.contextual_dock_auto_turn,
                    get = { ContextualDockStore.autoTurn(context) },
                    set = { ContextualDockStore.setAutoTurn(context, it) },
                    subtitle = R.string.contextual_dock_auto_turn_summary
                ).waitsOn(R.string.contextual_dock, masterOff)
            )
            add(SettingItem.Header(R.string.contextual_dock_contexts))
            if (rules.isEmpty()) {
                add(
                    SettingItem.Row(
                        R.string.contextual_dock_none,
                        subtitle = { context.getString(R.string.contextual_dock_none_summary) },
                        onClick = {},
                        look = SettingItem.RowLook(end = 0, tappable = false)
                    ).waitsOn(R.string.contextual_dock, masterOff)
                )
            }
            rules.forEach { rule ->
                add(
                    SettingItem.Toggle(
                        0,
                        get = { ContextualDockStore.rules(context).firstOrNull { it.id == rule.id }?.enabled == true },
                        set = { on -> update(context, rule.id) { it.copy(enabled = on) } },
                        titleText = ruleTitle(context, rule),
                        subtitleText = { ruleStatus(context, rule) },
                        onOpen = { editRule(context, viewModel, rule) }
                    ).waitsOn(R.string.contextual_dock, masterOff)
                )
            }
            add(
                SettingItem.Row(
                    R.string.contextual_dock_add,
                    subtitle = { context.getString(R.string.contextual_dock_add_summary) },
                    onClick = { editRule(context, viewModel, null) },
                    look = SettingItem.RowLook(icon = R.drawable.ic_menu_add)
                ).blockedWhen(notEnoughPages).waitsOn(R.string.contextual_dock, masterOff)
            )
        }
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
        val triggers = rule.allConditions().joinToString(" + ") { conditionLabel(context, it) }
        return context.getString(R.string.contextual_dock_rule_title, pageLabel(context, rule.page), triggers)
    }

    private fun ruleStatus(context: Context, rule: ContextRule): String {
        val missing = rule.allConditions().firstNotNullOfOrNull { missing(context, it.trigger) }
        return if (missing != null) {
            context.getString(R.string.contextual_dock_waiting, context.getString(missing.title))
        } else {
            context.getString(R.string.contextual_dock_ready)
        }
    }

    private fun pageLabel(context: Context, page: Int): String {
        val number = AppFormat.number(context, page + 1)
        return if (page == 0) {
            context.getString(R.string.contextual_dock_page_main, number)
        } else {
            context.getString(R.string.contextual_dock_page, number)
        }
    }

    private fun conditionLabel(context: Context, condition: ContextCondition): String = when (condition.trigger) {
        ContextTrigger.AUDIO_DEVICE -> context.getString(
            R.string.contextual_dock_trigger_device_named,
            condition.deviceName?.takeIf { it.isNotBlank() } ?: context.getString(R.string.contextual_dock_device_unnamed)
        )
        ContextTrigger.CALENDAR_KEYWORD -> context.getString(
            R.string.contextual_dock_trigger_calendar_named, condition.keyword.orEmpty()
        )
        ContextTrigger.TIME_WINDOW -> context.getString(
            R.string.contextual_dock_window,
            daysLabel(context, condition.days),
            clock(context, condition.fromMinute),
            clock(context, condition.toMinute)
        )
        else -> context.getString(triggerName(condition.trigger))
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
        ContextTrigger.CALENDAR_KEYWORD -> R.string.contextual_dock_trigger_calendar
        ContextTrigger.TIME_WINDOW -> R.string.contextual_dock_trigger_time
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
            if (viewModel.state.value.prefs.dockPages < 2) {
                Toast.makeText(context, R.string.contextual_dock_needs_pages, Toast.LENGTH_SHORT).show()
                return
            }
            pickCondition(context, current = null, allowRemove = false) { condition ->
                val draft = ContextRule(
                    id = UUID.randomUUID().toString(),
                    page = 0,
                    trigger = condition.trigger
                ).withConditions(listOf(condition))
                choosePage(context, viewModel, existing = null, draft = draft) { saved ->
                    save(context, saved)
                }
            }
            return
        }
        showRuleSummary(context, viewModel, existing)
    }

    private fun showRuleSummary(context: Context, viewModel: LauncherViewModel, rule: ContextRule) {
        val allRules = ContextualDockStore.rules(context)
        val index = allRules.indexOfFirst { it.id == rule.id }
        val conditions = rule.allConditions()
        val entries = mutableListOf<Pair<String, () -> Unit>>()
        entries += context.getString(R.string.contextual_dock_page_row, pageLabel(context, rule.page)) to {
            choosePage(context, viewModel, existing = rule, draft = rule) { updated ->
                save(context, updated)
                showRuleSummary(context, viewModel, updated)
            }
        }
        conditions.forEachIndexed { idx, cond ->
            entries += context.getString(
                R.string.contextual_dock_condition_n, idx + 1, conditionLabel(context, cond)
            ) to {
                pickCondition(context, current = cond, allowRemove = conditions.size > 1, onRemove = {
                    val updated = rule.withConditions(conditions.filterIndexed { i, _ -> i != idx })
                    save(context, updated)
                    showRuleSummary(context, viewModel, updated)
                }) { nextCond ->
                    val nextList = conditions.mapIndexed { i, c -> if (i == idx) nextCond else c }
                    val updated = rule.withConditions(nextList)
                    save(context, updated)
                    showRuleSummary(context, viewModel, updated)
                }
            }
        }
        entries += "+ " + context.getString(R.string.contextual_dock_add_condition) to {
            pickCondition(context, current = null, allowRemove = false) { extra ->
                val updated = rule.withConditions(conditions + extra)
                save(context, updated)
                showRuleSummary(context, viewModel, updated)
            }
        }
        if (index > 0) {
            entries += context.getString(R.string.contextual_dock_move_up) to {
                moveRule(context, rule.id, -1)
            }
        }
        if (index in 0 until allRules.lastIndex) {
            entries += context.getString(R.string.contextual_dock_move_down) to {
                moveRule(context, rule.id, +1)
            }
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.contextual_dock_edit_title)
            .setItems(entries.map { it.first }.toTypedArray()) { _, which -> entries[which].second() }
            .setNeutralButton(R.string.contextual_dock_delete) { _, _ ->
                ContextualDockStore.saveRules(context, ContextualDockStore.rules(context).filterNot { it.id == rule.id })
            }
            .setPositiveButton(R.string.ok, null)
            .show()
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

    private fun pickCondition(
        context: Context,
        current: ContextCondition?,
        allowRemove: Boolean,
        onRemove: (() -> Unit)? = null,
        then: (ContextCondition) -> Unit
    ) {
        val triggers = ContextTrigger.entries
        val labels = triggers.map { context.getString(triggerName(it)) }.toTypedArray()
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.contextual_dock_step_trigger)
            .setSingleChoiceItems(labels, current?.trigger?.let { triggers.indexOf(it) } ?: -1) { picked, which ->
                picked.dismiss()
                configureCondition(context, current, triggers[which], then)
            }
            .setNegativeButton(R.string.cancel, null)
        if (allowRemove && onRemove != null) {
            dialog.setNeutralButton(R.string.contextual_dock_remove_condition) { _, _ -> onRemove() }
        }
        dialog.show()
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
            toMinute = keep?.toMinute ?: 0
        )
        val finish: (ContextCondition) -> Unit = { cond ->
            askPermission(context, cond.trigger) { then(cond) }
        }
        when (trigger) {
            ContextTrigger.AUDIO_DEVICE -> pickDevice(context, draft, finish)
            ContextTrigger.CALENDAR_KEYWORD -> askKeyword(context, draft, finish)
            ContextTrigger.TIME_WINDOW -> askDays(context, draft, finish)
            else -> finish(draft)
        }
    }

    @SuppressLint("MissingPermission")
    private fun pickDevice(context: Context, draft: ContextCondition, then: (ContextCondition) -> Unit) {
        if (missing(context, ContextTrigger.AUDIO_DEVICE) != null) {
            askPermission(context, ContextTrigger.AUDIO_DEVICE) {}
            return
        }
        val devices = pairedAudioDevices(context)
        if (devices.isEmpty()) {
            Toast.makeText(context, R.string.contextual_dock_device_none, Toast.LENGTH_LONG).show()
            return
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.contextual_dock_device_pick)
            .setItems(devices.map { it.name }.toTypedArray()) { _, which ->
                val device = devices[which]
                then(draft.copy(deviceAddress = device.address, deviceName = device.name))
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
        val fromMinute = if (draft.fromMinute == 0 && draft.toMinute == 0) 9 * 60 else draft.fromMinute
        val untilMinute = if (draft.fromMinute == 0 && draft.toMinute == 0) 17 * 60 else draft.toMinute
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

    private fun choosePage(
        context: Context,
        viewModel: LauncherViewModel,
        existing: ContextRule?,
        draft: ContextRule,
        onPicked: (ContextRule) -> Unit
    ) {
        val pages = viewModel.state.value.prefs.dockPages.coerceAtLeast(1)
        val labels = (0 until pages).map { pageLabel(context, it) }.toTypedArray()
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.contextual_dock_step_page)
            .setSingleChoiceItems(labels, draft.page.coerceIn(0, pages - 1)) { picked, which ->
                picked.dismiss()
                onPicked(draft.copy(page = which))
            }
            .setNegativeButton(R.string.cancel, null)
        if (existing != null) {
            dialog.setNeutralButton(R.string.contextual_dock_delete) { _, _ ->
                ContextualDockStore.saveRules(context, ContextualDockStore.rules(context).filterNot { it.id == existing.id })
            }
        }
        dialog.show()
    }

    private fun save(context: Context, rule: ContextRule) {
        val rules = ContextualDockStore.rules(context)
        val next = if (rules.any { it.id == rule.id }) {
            rules.map { if (it.id == rule.id) rule else it }
        } else {
            rules + rule
        }
        ContextualDockStore.saveRules(context, next)
    }

    private fun update(context: Context, id: String, change: (ContextRule) -> ContextRule) {
        val rules = ContextualDockStore.rules(context)
        ContextualDockStore.saveRules(context, rules.map { if (it.id == id) change(it) else it })
    }
}
