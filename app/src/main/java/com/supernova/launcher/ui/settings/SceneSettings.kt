@file:Suppress("LongMethod", "MaxLineLength", "MagicNumber", "ReturnCount", "TooManyFunctions")

package com.supernova.launcher.ui.settings

import android.app.TimePickerDialog
import android.content.Context
import android.content.pm.PackageManager
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.supernova.launcher.data.ChargingCondition
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.launcher.R
import com.supernova.launcher.data.Scene
import com.supernova.launcher.data.SetupConflicts
import com.supernova.launcher.ui.LauncherViewModel
import com.supernova.launcher.ui.dp

object SceneSettings {
    fun items(context: Context, viewModel: LauncherViewModel): List<SettingItem> {
        val scenes = viewModel.scenes.value
        val conflicts = SetupConflicts.scenes(scenes)
        return buildList {
            add(
                SettingItem.Row(
                    R.string.scene_about,
                    subtitle = { context.getString(R.string.scene_about_summary) },
                    onClick = { showAbout(context) },
                    look = SettingItem.RowLook(end = 0)
                )
            )
            if (viewModel.scenesUnreadable.value) {
                add(
                    SettingItem.Row(
                        R.string.scene_unreadable,
                        subtitle = { context.getString(R.string.scene_unreadable_summary) },
                        onClick = {
                            Toast.makeText(context, R.string.scene_unreadable_summary, Toast.LENGTH_LONG).show()
                        },
                        look = SettingItem.RowLook(end = 0)
                    )
                )
            }
            scenes.forEach { scene ->
                val full = scene.layout != null || scene.layoutId != null
                val mine = SetupConflicts.involving(scene.id, conflicts)
                val row = SettingItem.Row(
                    0,
                    titleText = scene.name,
                    subtitle = {
                        val base = scheduleLabel(context, scene)
                            ?: if (full) {
                                context.getString(R.string.scene_full_layout)
                            } else {
                                context.getString(R.string.scene_setting_count, scene.values.size)
                            }
                        if (mine.isEmpty()) base
                        else base + "\n" + context.getString(R.string.setup_conflicts_row_hint, mine.size)
                    },
                    onClick = { showSceneMenu(context, viewModel, scene) },
                    look = SettingItem.RowLook(
                        icon = if (mine.isEmpty()) R.drawable.ic_menu_save else R.drawable.ic_settings_warn,
                        warn = mine.isNotEmpty()
                    )
                )
                if (mine.isNotEmpty()) row.withWarn { SetupConflictUi.show(context, mine) }
                add(row)
            }
            add(
                SettingItem.Row(
                    R.string.scene_new,
                    subtitle = { context.getString(R.string.scene_new_summary) },
                    onClick = { createScene(context, viewModel) },
                    look = SettingItem.RowLook(icon = R.drawable.ic_menu_add)
                )
            )
        }
    }

    private fun showAbout(context: Context) {
        val message = TextView(context).apply {
            setText(R.string.scene_about_message)
            textSize = 13f
            setLineSpacing(0f, 1.12f)
            setPadding(context.dp(24), context.dp(8), context.dp(24), context.dp(8))
        }
        val scroll = ScrollView(context).apply { addView(message) }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.scene_about)
            .setView(scroll)
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    private fun showSceneMenu(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        val actions = mutableListOf(
            context.getString(R.string.scene_apply),
            context.getString(R.string.scene_test),
            context.getString(R.string.scene_update),
            context.getString(R.string.scene_duplicate),
            context.getString(R.string.scene_rename),
            context.getString(R.string.scene_schedule),
            context.getString(R.string.scene_conditions),
            if (scene.transition.isNullOrBlank()) {
                context.getString(R.string.scene_pin_transition)
            } else {
                context.getString(R.string.scene_clear_transition)
            },
            context.getString(R.string.scene_pick_theme),
            context.getString(R.string.scene_delete)
        )
        MaterialAlertDialogBuilder(context)
            .setTitle(scene.name)
            .setItems(actions.toTypedArray()) { _, which ->
                when (which) {
                    0 -> confirmApply(context, viewModel, scene)
                    1 -> startSceneTrial(context, viewModel, scene)
                    2 -> {
                        viewModel.updateScene(scene.id)
                        Toast.makeText(context, context.getString(R.string.scene_updated, scene.name), Toast.LENGTH_SHORT).show()
                    }
                    3 -> duplicateScene(context, viewModel, scene)
                    4 -> renameScene(context, viewModel, scene)
                    5 -> scheduleScene(context, viewModel, scene)
                    6 -> configureConditions(context, viewModel, scene)
                    7 -> toggleTransitionPin(context, viewModel, scene)
                    8 -> pickSceneTheme(context, viewModel, scene)
                    else -> deleteScene(context, viewModel, scene)
                }
            }
            .show()
    }

    private fun startSceneTrial(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        if (com.supernova.launcher.data.TrialStore.isActive(context)) {
            Toast.makeText(context, R.string.trial_already_active, Toast.LENGTH_SHORT).show()
            return
        }
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        if (nm != null && !nm.areNotificationsEnabled()) {
            Toast.makeText(context, R.string.trial_need_notifications, Toast.LENGTH_LONG).show()
        }
        viewModel.startSceneTrial(scene.id) { applied ->
            val message = if (applied) {
                context.getString(R.string.trial_started)
            } else {
                context.getString(R.string.scene_apply_failed, scene.name)
            }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun pickSceneTheme(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        val themes = com.supernova.launcher.data.ThemeStore.all(context)
        val labels = listOf(context.getString(R.string.theme_none)) + themes.map { it.name }
        val checked = scene.themeId?.let { id -> themes.indexOfFirst { it.id == id } }?.let { if (it >= 0) it + 1 else 0 } ?: 0
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.scene_pick_theme)
            .setSingleChoiceItems(labels.toTypedArray(), checked) { dialog, which ->
                val chosenId = if (which == 0) null else themes.getOrNull(which - 1)?.id
                val next = scene.copy(themeId = chosenId, updatedAt = System.currentTimeMillis())
                save(viewModel, viewModel.scenes.value.map { if (it.id == scene.id) next else it })
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun sceneSummary(context: Context, scene: Scene): String {
        val parts = mutableListOf<String>()
        if (scene.layout != null || scene.layoutId != null) {
            parts += context.getString(R.string.scene_carries_layout)
        } else if (scene.values.isNotEmpty()) {
            parts += context.getString(R.string.scene_carries_settings, scene.values.size)
        }
        if (!scene.wallpaper.isNullOrBlank()) {
            parts += context.getString(R.string.scene_carries_wallpaper)
        }
        if (!scene.transition.isNullOrBlank()) {
            parts += context.getString(R.string.scene_carries_transition)
        }
        scene.themeId?.let { id ->
            com.supernova.launcher.data.ThemeStore.findById(context, id)?.let { theme ->
                parts += context.getString(R.string.scene_carries_theme, theme.name)
            }
        }
        scheduleLabel(context, scene)?.let { parts += it }
        return parts.joinToString("\n")
    }

    private fun confirmApply(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        MaterialAlertDialogBuilder(context)
            .setTitle(context.getString(R.string.scene_apply_confirm_title, scene.name))
            .setMessage(
                context.getString(
                    R.string.scene_apply_confirm_body,
                    sceneSummary(context, scene).ifBlank {
                        context.getString(R.string.scene_setting_count, scene.values.size)
                    }
                )
            )
            .setPositiveButton(R.string.scene_apply) { _, _ ->
                viewModel.applyScene(scene.id) { applied ->
                    val message = if (applied) R.string.scene_applied else R.string.scene_apply_failed
                    Toast.makeText(context, context.getString(message, scene.name), Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun duplicateScene(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        val id = java.util.UUID.randomUUID().toString()
        // Copy layout bytes under a new id so deleting one scene cannot
        // take the other's file; inline layouts stay inline. Wallpaper is
        // left unset — Update scene captures a fresh one.
        val layoutId = scene.layoutId?.let { old ->
            val raw = com.supernova.launcher.data.SceneLayoutStore.read(context, old) ?: return@let null
            if (com.supernova.launcher.data.SceneLayoutStore.write(context, id, raw)) id else null
        }
        val copy = scene.copy(
            id = id,
            name = "${scene.name} copy",
            layoutId = layoutId,
            layout = if (layoutId != null) null else scene.layout,
            wallpaper = null,
            updatedAt = System.currentTimeMillis()
        )
        save(viewModel, viewModel.scenes.value + copy)
        Toast.makeText(context, context.getString(R.string.scene_saved, copy.values.size), Toast.LENGTH_SHORT).show()
    }

    private fun toggleTransitionPin(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        val next = if (scene.transition.isNullOrBlank()) {
            val raw = com.supernova.launcher.data.CustomTransitionStore.raw(context)
            if (raw.isNullOrBlank()) {
                Toast.makeText(context, R.string.labs_custom_transition_invalid, Toast.LENGTH_SHORT).show()
                return
            }
            scene.copy(transition = raw, updatedAt = System.currentTimeMillis())
        } else {
            scene.copy(transition = null, updatedAt = System.currentTimeMillis())
        }
        save(
            viewModel,
            viewModel.scenes.value.map { if (it.id == scene.id) next else it }
        )
    }

    private fun createScene(context: Context, viewModel: LauncherViewModel) {
        val input = EditText(context).apply { setSingleLine() }
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(24), context.dp(8), context.dp(24), 0)
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.scene_new)
            .setView(wrapper)
            .setPositiveButton(R.string.save) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isBlank()) {
                    Toast.makeText(context, R.string.scene_name_required, Toast.LENGTH_SHORT).show()
                } else {
                    viewModel.createScene(name) { scene ->
                        Toast.makeText(context, context.getString(R.string.scene_saved, scene.values.size), Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun renameScene(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        val input = EditText(context).apply {
            setText(scene.name)
            setSingleLine()
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.scene_rename)
            .setView(input)
            .setPositiveButton(R.string.save) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotBlank()) {
                    save(
                        viewModel,
                        viewModel.scenes.value.map {
                            if (it.id == scene.id) it.copy(name = name, updatedAt = System.currentTimeMillis()) else it
                        }
                    )
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun deleteScene(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.scene_delete)
            .setMessage(context.getString(R.string.scene_delete_message, scene.name))
            .setPositiveButton(R.string.remove) { _, _ ->
                viewModel.deleteScene(scene.id)
                Toast.makeText(context, R.string.scene_deleted, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun scheduleScene(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        val minute = scene.triggerMinute
        TimePickerDialog(
            context,
            { _, hour, min -> chooseDays(context, viewModel, scene, hour * 60 + min) },
            minute?.div(60) ?: 8,
            minute?.rem(60) ?: 0,
            true
        ).show()
    }

    private fun chooseDays(
        context: Context,
        viewModel: LauncherViewModel,
        scene: Scene,
        minute: Int
    ) {
        val labels = arrayOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        val chosen = BooleanArray(7) { scene.days.isEmpty() || (it + 1) in scene.days }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.scene_days)
            .setMultiChoiceItems(labels, chosen) { _, which, checked -> chosen[which] = checked }
            .setPositiveButton(R.string.save) { _, _ ->
                val days = chosen.indices.filter { chosen[it] }.map { it + 1 }.toSet()
                save(
                    viewModel,
                    viewModel.scenes.value.map {
                        if (it.id == scene.id) it.copy(triggerMinute = minute, days = days) else it
                    }
                )
            }
            .setNeutralButton(R.string.scene_schedule_off) { _, _ ->
                save(
                    viewModel,
                    viewModel.scenes.value.map {
                        if (it.id == scene.id) it.copy(triggerMinute = null, days = emptySet()) else it
                    }
                )
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun scheduleLabel(context: Context, scene: Scene): String? {
        val parts = mutableListOf<String>()
        scene.triggerMinute?.let { minute ->
            val time = String.format(java.util.Locale.ROOT, "%02d:%02d", minute / 60, minute % 60)
            parts += if (scene.days.isEmpty() || scene.days.size == 7) {
                context.getString(R.string.scene_schedule_daily, time)
            } else {
                val names = listOf("M", "T", "W", "T", "F", "S", "S")
                val days = scene.days.filter { it in 1..7 }.sorted().joinToString("") { names[it - 1] }
                context.getString(R.string.scene_schedule_value, days, time)
            }
        }
        scene.charging?.let {
            parts += context.getString(
                when (it) {
                    ChargingCondition.CHARGING -> R.string.scene_conditions_charging
                    ChargingCondition.FULL -> R.string.scene_conditions_full
                    ChargingCondition.NOT_CHARGING -> R.string.scene_conditions_not_charging
                }
            )
        }
        scene.calendarKeyword?.takeIf { it.isNotBlank() }?.let {
            parts += context.getString(R.string.scene_calendar_match, it)
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    private fun configureConditions(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        val group = RadioGroup(context).apply { orientation = RadioGroup.VERTICAL }
        val labels = listOf(
            R.string.scene_conditions_any to null,
            R.string.scene_conditions_charging to ChargingCondition.CHARGING,
            R.string.scene_conditions_full to ChargingCondition.FULL,
            R.string.scene_conditions_not_charging to ChargingCondition.NOT_CHARGING
        )
        labels.forEachIndexed { index, (label, condition) ->
            group.addView(RadioButton(context).apply {
                id = index + 100
                setText(label)
                isChecked = scene.charging == condition
            })
        }
        val keyword = EditText(context).apply {
            setSingleLine()
            hint = context.getString(R.string.scene_calendar_keyword_hint)
            setText(scene.calendarKeyword.orEmpty())
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(20), context.dp(8), context.dp(20), context.dp(8))
            addView(group)
            addView(TextView(context).apply {
                text = context.getString(R.string.scene_calendar_keyword)
                setPadding(0, context.dp(12), 0, 0)
            })
            addView(keyword)
            addView(TextView(context).apply {
                text = context.getString(R.string.scene_conditions_help)
                textSize = 12f
                setPadding(0, context.dp(8), 0, 0)
            })
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.scene_conditions)
            .setView(column)
            .setPositiveButton(R.string.save) { _, _ ->
                val selected = labels.getOrNull(group.checkedRadioButtonId - 100)?.second
                val text = keyword.text.toString().trim().ifBlank { null }
                if (text != null &&
                    ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_CALENDAR) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    if (context is android.app.Activity) {
                        ActivityCompat.requestPermissions(
                            context, arrayOf(android.Manifest.permission.READ_CALENDAR), 710
                        )
                    } else {
                        Toast.makeText(context, R.string.scene_calendar_permission, Toast.LENGTH_LONG).show()
                    }
                }
                save(
                    viewModel,
                    viewModel.scenes.value.map {
                        if (it.id == scene.id) {
                            it.copy(charging = selected, calendarKeyword = text, updatedAt = System.currentTimeMillis())
                        } else it
                    }
                )
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun save(viewModel: LauncherViewModel, scenes: List<Scene>) {
        viewModel.saveScenes(scenes)
    }
}
