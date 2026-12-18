@file:Suppress(
    "LongMethod", "CyclomaticComplexMethod", "MagicNumber", "TooManyFunctions",
    "LongParameterList"
)

package com.supernova.launcher.ui.settings

import android.app.TimePickerDialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import com.supernova.launcher.AppFormat
import com.supernova.launcher.R
import com.supernova.launcher.automation.AutomationConflictFinder
import com.supernova.launcher.automation.AutomationSimulator
import com.supernova.launcher.automation.AutomationState
import com.supernova.launcher.automation.AutomationStore
import com.supernova.launcher.automation.SimulationConflictExample
import com.supernova.launcher.automation.SimulationConflictReport
import com.supernova.launcher.automation.SimulationInput
import com.supernova.launcher.automation.SimulationTimelineEntry
import com.supernova.launcher.automation.SimulationTimelineStep
import com.supernova.launcher.data.ChargingCondition
import com.supernova.launcher.data.ContextualDockStore
import com.supernova.launcher.ui.LauncherViewModel
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Calendar
import java.util.Locale

// Settings > Automation > Simulator: step through a day, time and signals
// and watch the real evaluator pick scenes/contexts in a dry run.
object AutomationSimulatorSheet {
    private val GAPS = listOf(1, 5, 10, 15, 30, 60)

    fun show(
        context: Context,
        viewModel: LauncherViewModel,
        startDay: Int? = null,
        startMinute: Int? = null
    ) {
        val sheet = AutomationUi.sheet(
            context,
            R.string.automation_simulator,
            context.getString(R.string.automation_simulator_subtitle)
        )
        val now = Calendar.getInstance()
        val scenes = viewModel.scenes.value
        val contexts = ContextualDockStore.rules(context)
        val groups = AutomationStore.conditionGroups(context)
        val defaults = AutomationStore.hysteresis(context)
        val keywords = AutomationSimulator.calendarKeywords(scenes, contexts, groups)
        val deviceNames = AutomationSimulator.audioDeviceNames(scenes, contexts, groups)
        val usesUsage = AutomationSimulator.usesHourlyUsage(scenes, contexts, groups)
        var input = SimulationInput(
            day = (startDay ?: isoDay(now)).coerceIn(1, 7),
            minute = (startMinute
                ?: (now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)))
                .coerceIn(0, 23 * 60 + 59),
            charging = com.supernova.launcher.data.ChargerProbe.chargingState(context)
                ?: ChargingCondition.NOT_CHARGING
        )
        var timelineMode = false
        val timeline = mutableListOf<SimulationTimelineStep>()
        var selectedStep = -1
        var addAfterMinutes = 5
        var startFromLive = false
        var conflictRunning = false
        var conflictReport: SimulationConflictReport? = null
        var render: () -> Unit = {}

        fun toggleRow(title: CharSequence, on: Boolean, onChange: (Boolean) -> Unit) {
            sheet.row(
                title = title,
                subtitle = if (on) context.getString(R.string.automation_simulator_value_on)
                else context.getString(R.string.automation_simulator_value_off),
                icon = if (on) R.drawable.ic_check else R.drawable.ic_menu_info,
                iconColor = if (on) AutomationUi.okColor(context) else AutomationUi.mutedColor(context),
                end = null,
                onClick = {
                    onChange(!on)
                    render()
                }
            )
        }

        fun cycleRow(title: Int, value: String, onChange: () -> Unit) {
            sheet.row(
                title = context.getString(title),
                icon = R.drawable.ic_settings_labs,
                iconColor = AutomationUi.mutedColor(context),
                value = value,
                end = null,
                onClick = {
                    onChange()
                    render()
                }
            )
        }

        render = {
            sheet.clear()
            sheet.clearButtons()
            sheet.section(R.string.automation_simulator_inputs)
            sheet.row(
                title = context.getString(R.string.automation_simulator_mode),
                icon = R.drawable.ic_settings_labs,
                iconColor = AutomationUi.mutedColor(context),
                value = context.getString(
                    if (timelineMode) R.string.automation_simulator_mode_timeline
                    else R.string.automation_simulator_mode_single
                ),
                end = null,
                onClick = {
                    timelineMode = !timelineMode
                    if (timelineMode && timeline.isEmpty()) {
                        timeline += SimulationTimelineStep(0L, input)
                        selectedStep = 0
                    }
                    render()
                }
            )
            cycleRow(R.string.automation_simulator_day, dayLabel(input.day)) {
                input = input.copy(day = input.day % 7 + 1)
            }
            sheet.row(
                title = context.getString(R.string.automation_simulator_time),
                icon = R.drawable.ic_settings_labs,
                iconColor = AutomationUi.mutedColor(context),
                value = timeLabel(context, input.minute),
                end = null,
                onClick = {
                    val cal = Calendar.getInstance().apply {
                        set(Calendar.HOUR_OF_DAY, input.minute / 60)
                        set(Calendar.MINUTE, input.minute % 60)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    TimePickerDialog(
                        context,
                        { _, hour, minute ->
                            input = input.copy(minute = hour * 60 + minute)
                            render()
                        },
                        cal.get(Calendar.HOUR_OF_DAY),
                        cal.get(Calendar.MINUTE),
                        DateFormat.is24HourFormat(context)
                    ).show()
                }
            )
            cycleRow(R.string.automation_simulator_charging, chargingLabel(context, input.charging)) {
                input = input.copy(
                    charging = when (input.charging) {
                        ChargingCondition.NOT_CHARGING -> ChargingCondition.CHARGING
                        ChargingCondition.CHARGING -> ChargingCondition.FULL
                        ChargingCondition.FULL -> ChargingCondition.NOT_CHARGING
                    }
                )
            }
            if (input.charging != ChargingCondition.NOT_CHARGING) {
                cycleRow(R.string.automation_simulator_charger, chargerLabel(context, input)) {
                    input = when {
                        input.wirelessCharging ->
                            input.copy(wirelessCharging = false, chargerWatts = 20f)
                        (input.chargerWatts ?: 0f) >= 15f ->
                            input.copy(wirelessCharging = false, chargerWatts = 5f)
                        else -> input.copy(wirelessCharging = true, chargerWatts = 10f)
                    }
                }
            }
            toggleRow(context.getString(R.string.automation_simulator_bluetooth), input.bluetoothAudio) {
                input = input.copy(bluetoothAudio = it)
            }
            toggleRow(context.getString(R.string.automation_simulator_wired), input.wiredHeadphones) {
                input = input.copy(wiredHeadphones = it)
            }
            if (deviceNames.isNotEmpty()) {
                sheet.section(R.string.automation_simulator_devices)
                deviceNames.sorted().forEach { name ->
                    toggleRow(name, name in input.audioDeviceNames) { on ->
                        input = input.copy(
                            audioDeviceNames = if (on) input.audioDeviceNames + name
                            else input.audioDeviceNames - name
                        )
                    }
                }
            }
            toggleRow(context.getString(R.string.automation_simulator_media), input.mediaPlaying) {
                input = input.copy(mediaPlaying = it)
            }
            if (keywords.isNotEmpty()) {
                toggleRow(context.getString(R.string.automation_simulator_calendar), input.calendarMatch) {
                    input = input.copy(calendarMatch = it)
                }
            }
            if (usesUsage) {
                toggleRow(context.getString(R.string.automation_simulator_usage), input.hourlyUsageMet) {
                    input = input.copy(hourlyUsageMet = it)
                }
            }
            if (timelineMode) {
                renderTimeline(
                    sheet, context, scenes, contexts, groups, keywords, defaults,
                    timeline, selectedStep, addAfterMinutes, startFromLive,
                    nextGap = GAPS[(GAPS.indexOf(addAfterMinutes).coerceAtLeast(0) + 1) % GAPS.size],
                    onGap = { addAfterMinutes = it },
                    onSelect = { selectedStep = it; render() },
                    onAdd = {
                        val atMs = timeline.lastOrNull()?.atMs?.plus(addAfterMinutes * 60_000L) ?: 0L
                        timeline += SimulationTimelineStep(atMs, input)
                        selectedStep = timeline.lastIndex
                    },
                    onStartLiveChanged = { startFromLive = it; render() },
                    onRender = { render() }
                )
            } else {
                val result = AutomationSimulator.simulate(
                    scenes, contexts, groups, input, keywords, defaults
                )
                sheet.section(R.string.automation_simulator_result)
                sheet.note(context.getString(R.string.automation_simulator_result_note))
                AutomationDiagnostics.addDecisionResults(
                    sheet, context, result.sceneDecision, result.contextDecision
                )
            }
            sheet.section(R.string.automation_conflict_finder)
            sheet.row(
                title = context.getString(R.string.automation_conflict_finder_run),
                subtitle = context.getString(R.string.automation_conflict_finder_subtitle),
                icon = R.drawable.ic_settings_warn,
                iconColor = AutomationUi.warnColor(context),
                value = if (conflictRunning) context.getString(R.string.automation_conflict_finder_running)
                else null,
                end = null,
                onClick = {
                    if (!conflictRunning) {
                        conflictRunning = true
                        render()
                        Thread {
                            val report = runCatching {
                                AutomationConflictFinder.find(scenes, contexts, groups, keywords, defaults)
                            }.getOrNull()
                            Handler(Looper.getMainLooper()).post {
                                conflictRunning = false
                                conflictReport = report
                                if (sheet.dialog.isShowing) render()
                            }
                        }.start()
                    }
                }
            )
            conflictReport?.let { report ->
                addConflictReport(sheet, context, report, scenes)
            }
            sheet.primaryButton(R.string.ok) { sheet.dialog.dismiss() }
            sheet.refit()
        }

        render()
        sheet.show()
    }

    private fun renderTimeline(
        sheet: AutomationUi.Sheet,
        context: Context,
        scenes: List<com.supernova.launcher.data.Scene>,
        contexts: List<com.supernova.launcher.data.ContextRule>,
        groups: List<com.supernova.launcher.data.ConditionGroup>,
        keywords: Set<String>,
        defaults: com.supernova.launcher.automation.HysteresisDefaults,
        timeline: MutableList<SimulationTimelineStep>,
        selectedStep: Int,
        addAfterMinutes: Int,
        startFromLive: Boolean,
        nextGap: Int,
        onGap: (Int) -> Unit,
        onSelect: (Int) -> Unit,
        onAdd: () -> Unit,
        onStartLiveChanged: (Boolean) -> Unit,
        onRender: () -> Unit
    ) {
        // A copy of the list so the timeline rows keep a stable snapshot.
        val live = if (startFromLive) {
            AutomationDiagnostics.hub(context)?.automationState() ?: AutomationState()
        } else {
            AutomationState()
        }
        val results = AutomationSimulator.simulateTimeline(
            scenes, contexts, groups, timeline, keywords, defaults, live
        )
        sheet.section(R.string.automation_simulator_timeline)
        sheet.note(context.getString(R.string.automation_simulator_timeline_note))
        sheet.row(
            title = context.getString(R.string.automation_simulator_start_live),
            subtitle = context.getString(R.string.automation_simulator_start_live_subtitle),
            icon = if (startFromLive) R.drawable.ic_check else R.drawable.ic_menu_info,
            iconColor = if (startFromLive) AutomationUi.okColor(context) else AutomationUi.mutedColor(context),
            value = if (startFromLive) context.getString(R.string.automation_simulator_value_on)
            else context.getString(R.string.automation_simulator_value_off),
            end = null,
            onClick = { onStartLiveChanged(!startFromLive) }
        )
        sheet.row(
            title = context.getString(R.string.automation_simulator_gap),
            icon = R.drawable.ic_settings_labs,
            iconColor = AutomationUi.mutedColor(context),
            value = context.getString(R.string.automation_simulator_minutes, addAfterMinutes),
            end = null,
            onClick = { onGap(nextGap) }
        )
        val nextAt = timeline.lastOrNull()?.atMs?.plus(addAfterMinutes * 60_000L) ?: 0L
        sheet.row(
            title = context.getString(R.string.automation_simulator_add_step),
            subtitle = context.getString(
                R.string.automation_simulator_add_step_subtitle, offsetLabel(nextAt)
            ),
            icon = R.drawable.ic_menu_add,
            iconColor = AutomationUi.okColor(context),
            end = null,
            onClick = { onAdd(); onRender() }
        )
        if (timeline.isEmpty()) {
            sheet.note(context.getString(R.string.automation_simulator_timeline_empty))
        } else {
            sheet.note(context.getString(R.string.automation_simulator_timeline_note))
            results.forEachIndexed { index, entry ->
                val selected = index == selectedStep
                sheet.row(
                    title = context.getString(
                        R.string.automation_simulator_step_title, offsetLabel(entry.step.atMs)
                    ),
                    subtitle = inputSummary(context, entry.step.input),
                    icon = if (selected) R.drawable.ic_check else R.drawable.ic_menu_info,
                    iconColor = if (selected) AutomationUi.okColor(context) else AutomationUi.mutedColor(context),
                    value = winnerName(context, scenes, entry.result.sceneDecision.effectiveKey),
                    end = null,
                    onClick = { onSelect(index) }
                )
            }
            sheet.row(
                title = context.getString(R.string.automation_simulator_clear_timeline),
                icon = R.drawable.ic_menu_remove,
                iconColor = AutomationUi.mutedColor(context),
                end = null,
                onClick = {
                    timeline.clear()
                    onSelect(-1)
                }
            )
            val chosen = results.getOrNull(selectedStep)
            if (chosen != null) {
                renderTimelineStep(sheet, context, chosen)
            }
        }
    }

    private fun renderTimelineStep(
        sheet: AutomationUi.Sheet,
        context: Context,
        entry: SimulationTimelineEntry
    ) {
        sheet.sectionText(
            context.getString(
                R.string.automation_simulator_selected_step, offsetLabel(entry.step.atMs)
            )
        )
        if (entry.result.state.manualOverride) {
            sheet.note(context.getString(R.string.automation_simulator_manual_paused))
        }
        AutomationDiagnostics.addDecisionResults(
            sheet, context, entry.result.sceneDecision, entry.result.contextDecision
        )
    }

    private fun addConflictReport(
        sheet: AutomationUi.Sheet,
        context: Context,
        report: SimulationConflictReport,
        scenes: List<com.supernova.launcher.data.Scene>
    ) {
        val names = scenes.associate { it.id to it.name }
        sheet.note(context.getString(R.string.automation_conflict_finder_tested, report.tested))
        if (report.capped) {
            val limit = com.supernova.launcher.automation.AutomationConflictFinder
                .DEFAULT_MAX_COMBINATIONS
            sheet.note(
                context.resources.getQuantityString(
                    R.plurals.automation_conflict_finder_capped, limit, limit
                )
            )
        }
        if (report.capped) {
            sheet.row(
                title = context.getString(R.string.automation_conflict_finder_never),
                subtitle = context.getString(R.string.automation_conflict_finder_not_checked),
                icon = R.drawable.ic_menu_info,
                iconColor = AutomationUi.mutedColor(context),
                end = null
            )
        } else {
            sheet.row(
                title = context.getString(R.string.automation_conflict_finder_never),
                subtitle = if (report.neverWin.isEmpty()) context.getString(R.string.automation_conflict_finder_none)
                else report.neverWin.joinToString(", ") { names[it] ?: it },
                icon = if (report.neverWin.isEmpty()) R.drawable.ic_check else R.drawable.ic_settings_warn,
                iconColor = if (report.neverWin.isEmpty()) AutomationUi.okColor(context)
                else AutomationUi.warnColor(context),
                value = report.neverWin.size.toString(),
                end = null
            )
        }
        sheet.row(
            title = context.getString(R.string.automation_conflict_finder_ties),
            subtitle = examplesText(context, report.ties, names),
            icon = if (report.tieCount == 0) R.drawable.ic_check else R.drawable.ic_settings_warn,
            iconColor = if (report.tieCount == 0) AutomationUi.okColor(context)
            else AutomationUi.warnColor(context),
            value = report.tieCount.toString(),
            end = null
        )
        sheet.row(
            title = context.getString(R.string.automation_conflict_finder_uncovered),
            subtitle = examplesText(context, report.uncovered, names),
            icon = R.drawable.ic_menu_info,
            iconColor = AutomationUi.mutedColor(context),
            value = report.uncoveredCount.toString(),
            end = null
        )
    }

    private fun examplesText(
        context: Context,
        examples: List<SimulationConflictExample>,
        names: Map<String, String>
    ): String {
        if (examples.isEmpty()) return context.getString(R.string.automation_conflict_finder_none)
        return examples.take(4).joinToString("\n") { example ->
            val scenes = example.sceneIds.takeIf { it.isNotEmpty() }
                ?.joinToString(", ") { names[it] ?: it }
                ?: context.getString(R.string.automation_conflict_finder_none)
            context.getString(
                R.string.automation_conflict_finder_example,
                dayLabel(example.day),
                timeLabel(context, example.minute),
                "$scenes (${inputSummary(context, example.input)})"
            )
        }
    }

    private fun winnerName(
        context: Context,
        scenes: List<com.supernova.launcher.data.Scene>,
        key: String
    ): String {
        if (key == com.supernova.launcher.automation.BASELINE_KEY) {
            return context.getString(R.string.automation_baseline_snapshot)
        }
        return scenes.firstOrNull { it.id == key }?.name ?: key
    }

    private fun offsetLabel(ms: Long): String {
        val minutes = (ms / 60_000L).coerceAtLeast(0L)
        val hours = minutes / 60
        val rest = minutes % 60
        return when {
            hours > 0 && rest > 0 -> "${hours}h ${rest}m"
            hours > 0 -> "${hours}h"
            else -> "${rest}m"
        }
    }

    private fun inputSummary(context: Context, input: SimulationInput): String = buildList {
        add(chargingLabel(context, input.charging))
        if (input.charging != ChargingCondition.NOT_CHARGING) add(chargerLabel(context, input))
        if (input.bluetoothAudio) add(context.getString(R.string.automation_simulator_bluetooth))
        if (input.wiredHeadphones) add(context.getString(R.string.automation_simulator_wired))
        if (input.mediaPlaying) add(context.getString(R.string.automation_simulator_media))
        if (input.calendarMatch) add(context.getString(R.string.automation_simulator_calendar))
        if (input.hourlyUsageMet) add(context.getString(R.string.automation_simulator_usage))
        if (input.audioDeviceNames.isNotEmpty()) {
            add(input.audioDeviceNames.sorted().joinToString(", "))
        }
    }.joinToString(" · ")

    private fun isoDay(cal: Calendar): Int = when (cal.get(Calendar.DAY_OF_WEEK)) {
        Calendar.MONDAY -> 1
        Calendar.TUESDAY -> 2
        Calendar.WEDNESDAY -> 3
        Calendar.THURSDAY -> 4
        Calendar.FRIDAY -> 5
        Calendar.SATURDAY -> 6
        else -> 7
    }

    private fun dayLabel(isoDay: Int): String =
        DayOfWeek.of(isoDay.coerceIn(1, 7)).getDisplayName(TextStyle.FULL, Locale.getDefault())

    private fun timeLabel(context: Context, minute: Int): String {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, minute / 60)
            set(Calendar.MINUTE, minute % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return AppFormat.time(context, cal.timeInMillis)
    }

    private fun chargingLabel(context: Context, state: ChargingCondition): String = context.getString(
        when (state) {
            ChargingCondition.NOT_CHARGING -> R.string.scene_conditions_not_charging
            ChargingCondition.CHARGING -> R.string.scene_conditions_charging
            ChargingCondition.FULL -> R.string.scene_conditions_full
        }
    )

    private fun chargerLabel(context: Context, input: SimulationInput): String = when {
        input.wirelessCharging -> context.getString(R.string.automation_simulator_charger_wireless)
        (input.chargerWatts ?: 0f) >= 15f -> context.getString(R.string.automation_simulator_charger_fast)
        else -> context.getString(R.string.automation_simulator_charger_slow)
    }
}
