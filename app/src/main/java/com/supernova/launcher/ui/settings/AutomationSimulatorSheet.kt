@file:Suppress("LongMethod", "CyclomaticComplexMethod", "MagicNumber")

package com.supernova.launcher.ui.settings

import android.app.TimePickerDialog
import android.content.Context
import android.text.format.DateFormat
import com.supernova.launcher.AppFormat
import com.supernova.launcher.R
import com.supernova.launcher.automation.AutomationSimulator
import com.supernova.launcher.automation.AutomationStore
import com.supernova.launcher.automation.SimulationInput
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

    fun show(context: Context, viewModel: LauncherViewModel) {
        val sheet = AutomationUi.sheet(
            context,
            R.string.automation_simulator,
            context.getString(R.string.automation_simulator_subtitle)
        )
        val now = Calendar.getInstance()
        val scenes = viewModel.scenes.value
        val contexts = ContextualDockStore.rules(context)
        val groups = AutomationStore.conditionGroups(context)
        val keywords = AutomationSimulator.calendarKeywords(scenes, contexts, groups)
        val deviceNames = AutomationSimulator.audioDeviceNames(scenes, contexts, groups)
        val usesUsage = AutomationSimulator.usesHourlyUsage(scenes, contexts, groups)
        var input = SimulationInput(
            day = isoDay(now),
            minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE),
            charging = com.supernova.launcher.data.ChargerProbe.chargingState(context)
                ?: ChargingCondition.NOT_CHARGING
        )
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
            val result = AutomationSimulator.simulate(
                scenes, contexts, groups, input, keywords
            )
            sheet.section(R.string.automation_simulator_result)
            sheet.note(context.getString(R.string.automation_simulator_result_note))
            AutomationDiagnostics.addDecisionResults(
                sheet, context, result.sceneDecision, result.contextDecision
            )
            sheet.primaryButton(R.string.ok) { sheet.dialog.dismiss() }
            sheet.refit()
        }

        render()
        sheet.show()
    }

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
