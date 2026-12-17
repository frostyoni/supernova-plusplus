@file:Suppress("LongMethod", "TooManyFunctions")

package com.supernova.launcher.ui.settings

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.annotation.StringRes
import com.supernova.launcher.R
import com.supernova.launcher.data.AnimationSpeedStore
import com.supernova.launcher.data.FolderOpenMotionStore
import com.supernova.launcher.data.MotionDefaults
import com.supernova.launcher.data.Pref
import com.supernova.launcher.data.PrefWrite
import com.supernova.launcher.data.ScrubbedTimelineStore
import com.supernova.launcher.ui.AnimationSpeed
import com.supernova.launcher.ui.DrawerTransition
import com.supernova.launcher.ui.FolderOpenAnimation
import com.supernova.launcher.ui.FolderOpenOffset
import com.supernova.launcher.ui.LaunchAnimation
import com.supernova.launcher.ui.LauncherViewModel
import com.supernova.launcher.ui.ScrollEffect
import com.supernova.launcher.ui.UnlockBlurQuality

// Settings > Home screen > Motion style: one curated default plus every
// individual motion picker/timeline builder, kept together instead of
// stretching the main settings pages.
object MotionSettings {

    fun items(
        context: Context,
        viewModel: LauncherViewModel,
        actions: SettingsCatalogue.Actions = SettingsCatalogue.Actions()
    ): List<SettingItem> {
        val motionRows = MotionChoiceSheet.Rows(context, viewModel, actions.pickChoice)
        val noAnimations: (com.supernova.launcher.data.LauncherPrefs) -> Boolean = { it.disableAnimations }
        val animationsOff: (com.supernova.launcher.data.LauncherPrefs) -> Int? = {
            R.string.needs_animations.takeIf { _ -> it.disableAnimations }
        }
        val phoneAnimationsOff: (com.supernova.launcher.data.LauncherPrefs) -> Int? = {
            R.string.needs_phone_animations.takeIf { _ ->
                !it.disableAnimations && !android.animation.ValueAnimator.areAnimatorsEnabled()
            }
        }
        fun <T> simpleChoice(
            @StringRes title: Int,
            values: List<T>,
            current: () -> T,
            label: (T) -> Int,
            onPick: (T) -> Unit
        ): SettingItem.Row = SettingItem.Row(
            title,
            subtitle = { context.getString(label(current())) },
            onClick = {
                val selected = values.indexOf(current())
                actions.pickChoice(
                    Choice(
                        title,
                        values.map { context.getString(label(it)) },
                        selected,
                        onPick = { index -> onPick(values[index]) }
                    )
                )
            }
        )
        return buildList {
            add(SettingItem.Header(R.string.motion_group_style))
            add(
                SettingItem.Row(
                    R.string.motion_style_default,
                    subtitle = { prefs ->
                        if (MotionDefaults.matches(
                                prefs,
                                FolderOpenMotionStore.animation(context),
                                FolderOpenMotionStore.offset(context),
                                AnimationSpeedStore.get(context),
                                ScrubbedTimelineStore.isEnabled(context)
                            )
                        ) {
                            context.getString(R.string.motion_style_default_active)
                        } else {
                            context.getString(R.string.motion_style_default_summary)
                        }
                    },
                    onClick = {
                        applyDefaultMotion(context, viewModel)
                        Toast.makeText(context, R.string.motion_style_applied, Toast.LENGTH_SHORT).show()
                    },
                    look = SettingItem.RowLook(
                        icon = R.drawable.ic_check,
                        end = 0
                    )
                ).describedBy(R.string.motion_style_default_summary)
            )
            add(SettingItem.Header(R.string.motion_group_launch))
            add(
                motionRows.choice(
                    R.string.scroll_effect, ChoicePreview.PageEffect,
                    { it.scrollEffect }, { EnumLabels.of(it) }
                ) { viewModel.setScrollEffect(it) }.waitsOn(R.string.disable_animations, noAnimations)
            )
            add(
                SettingItem.Row(
                    R.string.labs_custom_transition_builder,
                    subtitle = { context.getString(R.string.labs_custom_transition_builder_summary) },
                    onClick = {
                        context.startActivity(
                            Intent(context, com.supernova.launcher.ui.CustomTransitionBuilderActivity::class.java)
                        )
                    },
                    look = SettingItem.RowLook()
                ).describedBy(R.string.labs_custom_transition_builder_summary)
            )
            add(
                motionRows.choice(
                    R.string.launch_animation, ChoicePreview.Launch,
                    { it.launchAnimation }, { EnumLabels.of(it) }
                ) { viewModel.set(Pref.launchAnimation, it) }
                    .waitsOn(R.string.disable_animations, noAnimations)
                    .blockedWhen(phoneAnimationsOff)
            )
            add(
                SettingItem.Toggle(
                    R.string.unlock_motion,
                    get = { it.unlockMotion },
                    set = { viewModel.set(Pref.unlockMotion, it) },
                    subtitle = R.string.unlock_motion_summary
                ).waitsOn(R.string.disable_animations, noAnimations)
            )
            add(
                SettingItem.Row(
                    R.string.unlock_motion_builder,
                    subtitle = { context.getString(R.string.unlock_motion_builder_summary) },
                    onClick = {
                        context.startActivity(
                            Intent(context, com.supernova.launcher.ui.UnlockMotionBuilderActivity::class.java)
                        )
                    },
                    look = SettingItem.RowLook()
                ).describedBy(R.string.unlock_motion_builder_summary)
                    .waitsOn(R.string.disable_animations, noAnimations)
                    .hiddenWhen { needsOn(R.string.unlock_motion, !it.unlockMotion) }
                    .nested()
            )
            add(
                simpleChoice(
                    R.string.unlock_blur_quality,
                    UnlockBlurQuality.entries,
                    { viewModel.state.value.prefs.unlockBlurQuality },
                    { EnumLabels.of(it) }
                ) { viewModel.set(Pref.unlockBlurQuality, it) }
                    .waitsOn(R.string.disable_animations, noAnimations)
                    .hiddenWhen { needsOn(R.string.unlock_motion, !it.unlockMotion) }
                    .nested()
            )
            add(SettingItem.Header(R.string.motion_group_drawer))
            add(
                motionRows.choice(
                    R.string.drawer_transition, ChoicePreview.Drawer,
                    { it.drawerTransition }, { EnumLabels.of(it) }
                ) { viewModel.set(Pref.drawerTransition, it) }
                    .blockedWhen { animationsOff(it) ?: phoneAnimationsOff(it) }
            )
            add(
                SettingItem.Row(
                    R.string.drawer_motion_builder,
                    subtitle = { context.getString(R.string.drawer_motion_builder_summary) },
                    onClick = {
                        context.startActivity(
                            Intent(context, com.supernova.launcher.ui.DrawerMotionBuilderActivity::class.java)
                        )
                    },
                    look = SettingItem.RowLook()
                ).hiddenWhen {
                    dependsOn(
                        R.string.drawer_transition,
                        it.drawerTransition != DrawerTransition.CUSTOM
                    )
                }.nested()
            )
            add(SettingItem.Header(R.string.motion_group_folders))
            add(
                simpleChoice(
                    R.string.folder_open_offset,
                    FolderOpenOffset.entries,
                    { FolderOpenMotionStore.offset(context) },
                    { EnumLabels.of(it) }
                ) { FolderOpenMotionStore.setOffset(context, it) }
            )
            add(
                simpleChoice(
                    R.string.folder_open_animation,
                    FolderOpenAnimation.entries,
                    { FolderOpenMotionStore.animation(context) },
                    { EnumLabels.of(it) }
                ) { FolderOpenMotionStore.setAnimation(context, it) }
            )
            add(
                SettingItem.Row(
                    R.string.folder_open_motion_builder,
                    subtitle = { context.getString(R.string.folder_open_motion_builder_summary) },
                    onClick = {
                        context.startActivity(
                            Intent(context, com.supernova.launcher.ui.FolderOpenMotionBuilderActivity::class.java)
                        )
                    },
                    look = SettingItem.RowLook()
                ).hiddenWhen {
                    dependsOn(
                        R.string.folder_open_animation,
                        FolderOpenMotionStore.animation(context) != FolderOpenAnimation.CUSTOM
                    )
                }.nested()
            )
            add(SettingItem.Header(R.string.motion_group_advanced))
            add(
                SettingItem.Toggle(
                    R.string.scrubbed_timelines,
                    get = { ScrubbedTimelineStore.isEnabled(context) },
                    set = { ScrubbedTimelineStore.setEnabled(context, it) },
                    subtitle = R.string.scrubbed_timelines_summary
                ).blockedWhen(animationsOff)
            )
        }
    }

    private fun applyDefaultMotion(context: Context, viewModel: LauncherViewModel) {
        AnimationSpeedStore.set(context, MotionDefaults.ANIMATION_SPEED_PERCENT)
        FolderOpenMotionStore.setAnimation(context, MotionDefaults.FOLDER_OPEN_ANIMATION)
        FolderOpenMotionStore.setOffset(context, MotionDefaults.FOLDER_OPEN_OFFSET)
        ScrubbedTimelineStore.setEnabled(context, MotionDefaults.SCRUBBED_TIMELINES)
        viewModel.setAll(
            listOf(
                PrefWrite(Pref.disableAnimations, MotionDefaults.DISABLE_ANIMATIONS),
                PrefWrite(Pref.animationSpeed, AnimationSpeed.RELAXED),
                PrefWrite(Pref.scrollEffect, ScrollEffect.NONE),
                PrefWrite(Pref.launchAnimation, LaunchAnimation.ADAPTIVE_ICON),
                PrefWrite(Pref.drawerTransition, DrawerTransition.SLIDE_UP),
                PrefWrite(Pref.unlockMotion, MotionDefaults.UNLOCK_MOTION)
            )
        )
    }
}
