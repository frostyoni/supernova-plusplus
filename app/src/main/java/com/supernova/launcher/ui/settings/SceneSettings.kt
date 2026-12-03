@file:Suppress("MaxLineLength", "MagicNumber", "ReturnCount")

package com.supernova.launcher.ui.settings

import android.app.TimePickerDialog
import android.content.Context
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.launcher.R
import com.supernova.launcher.data.Scene
import com.supernova.launcher.ui.LauncherViewModel
import com.supernova.launcher.ui.dp

object SceneSettings {
    fun items(context: Context, viewModel: LauncherViewModel): List<SettingItem> {
        val scenes = viewModel.scenes.value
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
                add(
                    SettingItem.Row(
                        0,
                        titleText = scene.name,
                        subtitle = {
                            scheduleLabel(context, scene)
                                ?: if (full) {
                                    context.getString(R.string.scene_full_layout)
                                } else {
                                    context.getString(R.string.scene_setting_count, scene.values.size)
                                }
                        },
                        onClick = { showSceneMenu(context, viewModel, scene) },
                        look = SettingItem.RowLook(icon = R.drawable.ic_menu_save)
                    )
                )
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
        val actions = arrayOf(
            context.getString(R.string.scene_apply),
            context.getString(R.string.scene_update),
            context.getString(R.string.scene_rename),
            context.getString(R.string.scene_schedule),
            context.getString(R.string.scene_delete)
        )
        MaterialAlertDialogBuilder(context)
            .setTitle(scene.name)
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> {
                        viewModel.applyScene(scene.id) { applied ->
                            val message = if (applied) R.string.scene_applied else R.string.scene_apply_failed
                            Toast.makeText(context, context.getString(message, scene.name), Toast.LENGTH_SHORT).show()
                        }
                    }
                    1 -> {
                        viewModel.updateScene(scene.id)
                        Toast.makeText(context, context.getString(R.string.scene_updated, scene.name), Toast.LENGTH_SHORT).show()
                    }
                    2 -> renameScene(context, viewModel, scene)
                    3 -> scheduleScene(context, viewModel, scene)
                    else -> deleteScene(context, viewModel, scene)
                }
            }
            .show()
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
        val minute = scene.triggerMinute ?: return null
        val time = String.format(java.util.Locale.ROOT, "%02d:%02d", minute / 60, minute % 60)
        if (scene.days.isEmpty() || scene.days.size == 7) {
            return context.getString(R.string.scene_schedule_daily, time)
        }
        val names = listOf("M", "T", "W", "T", "F", "S", "S")
        val days = scene.days.sorted().joinToString("") { names[it - 1] }
        return context.getString(R.string.scene_schedule_value, days, time)
    }

    private fun save(viewModel: LauncherViewModel, scenes: List<Scene>) {
        viewModel.saveScenes(scenes)
    }
}
