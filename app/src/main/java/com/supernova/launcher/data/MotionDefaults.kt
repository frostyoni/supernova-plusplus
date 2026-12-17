package com.supernova.launcher.data

import com.supernova.launcher.ui.AnimationSpeed
import com.supernova.launcher.ui.DrawerTransition
import com.supernova.launcher.ui.FolderOpenAnimation
import com.supernova.launcher.ui.FolderOpenOffset
import com.supernova.launcher.ui.LaunchAnimation
import com.supernova.launcher.ui.ScrollEffect

// The curated default motion style: one smooth feel across launch, drawer,
// folders and scrolling. Builders stay available for custom timelines.
object MotionDefaults {
    const val ANIMATION_SPEED_PERCENT = 100
    const val SCRUBBED_TIMELINES = true
    val FOLDER_OPEN_ANIMATION = FolderOpenAnimation.DEFAULT
    val FOLDER_OPEN_OFFSET = FolderOpenOffset.COVER
    val DRAWER_TRANSITION = DrawerTransition.SLIDE_UP
    val LAUNCH_ANIMATION = LaunchAnimation.ADAPTIVE_ICON
    val SCROLL_EFFECT = ScrollEffect.NONE
    val ANIMATION_SPEED = AnimationSpeed.RELAXED
    const val UNLOCK_MOTION = false
    const val DISABLE_ANIMATIONS = false

    fun matches(
        prefs: LauncherPrefs,
        folderOpenAnimation: FolderOpenAnimation = FOLDER_OPEN_ANIMATION,
        folderOpenOffset: FolderOpenOffset = FOLDER_OPEN_OFFSET,
        animationSpeedPercent: Int = ANIMATION_SPEED_PERCENT,
        scrubbedTimelines: Boolean = SCRUBBED_TIMELINES
    ): Boolean =
        !prefs.disableAnimations &&
            prefs.animationSpeed == ANIMATION_SPEED &&
            prefs.scrollEffect == SCROLL_EFFECT &&
            prefs.launchAnimation == LAUNCH_ANIMATION &&
            prefs.drawerTransition == DRAWER_TRANSITION &&
            !prefs.unlockMotion &&
            folderOpenAnimation == FOLDER_OPEN_ANIMATION &&
            folderOpenOffset == FOLDER_OPEN_OFFSET &&
            animationSpeedPercent == ANIMATION_SPEED_PERCENT &&
            scrubbedTimelines == SCRUBBED_TIMELINES
}
