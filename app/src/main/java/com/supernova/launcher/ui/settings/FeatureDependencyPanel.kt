@file:Suppress("LongMethod", "MaxLineLength", "CyclomaticComplexMethod", "ReturnCount", "MagicNumber")

package com.supernova.launcher.ui.settings

import android.app.role.RoleManager
import android.content.Context
import android.os.Build
import com.supernova.launcher.R

// Phase B feature dependency map: every feature area with the permission,
// Android version or role it waits on, showing live state on this phone and
// allowing permission rows to jump straight to the existing permission flow.
object FeatureDependencyPanel {

    private data class Dep(
        val title: Int,
        val detail: Int,
        val permission: LabsPermission? = null,
        val minSdk: Int? = null,
        val needsHomeRole: Boolean = false
    )

    private data class Group(val title: Int, val deps: List<Dep>)

    private val groups = listOf(
        Group(
            R.string.feature_group_automation,
            listOf(
                Dep(R.string.feature_scene_layouts_title, R.string.feature_scene_layouts_detail),
                Dep(R.string.feature_bt_conditions_title, R.string.feature_bt_conditions_detail, LabsPermission.NEARBY_DEVICES),
                Dep(R.string.feature_media_condition_title, R.string.feature_media_condition_detail, LabsPermission.NOTIFICATIONS),
                Dep(R.string.feature_calendar_condition_title, R.string.feature_calendar_condition_detail, LabsPermission.CALENDAR),
                Dep(R.string.feature_usage_condition_title, R.string.feature_usage_condition_detail)
            )
        ),
        Group(
            R.string.feature_group_contexts,
            listOf(
                Dep(R.string.feature_contexts_title, R.string.feature_contexts_detail)
            )
        ),
        Group(
            R.string.feature_group_search_feed,
            listOf(
                Dep(R.string.feature_search_contacts_title, R.string.feature_search_contacts_detail, LabsPermission.CONTACTS),
                Dep(R.string.feature_media_glance_title, R.string.feature_media_glance_detail, LabsPermission.NOTIFICATIONS),
                Dep(R.string.feature_badge_test_title, R.string.feature_badge_test_detail, LabsPermission.POST_NOTIFICATIONS)
            )
        ),
        Group(
            R.string.feature_group_controls,
            listOf(
                Dep(R.string.feature_gestures_title, R.string.feature_gestures_detail, LabsPermission.ACCESSIBILITY),
                Dep(R.string.feature_lock_title, R.string.feature_lock_detail),
                Dep(
                    R.string.feature_private_space_title,
                    R.string.feature_private_space_detail,
                    minSdk = 35,
                    needsHomeRole = true
                )
            )
        ),
        Group(
            R.string.feature_group_extras,
            listOf(
                Dep(R.string.feature_macros_title, R.string.feature_macros_detail)
            )
        )
    )

    fun show(context: Context, actions: SettingsCatalogue.Actions) {
        val sheet = AutomationUi.sheet(
            context,
            R.string.automation_feature_map,
            context.getString(R.string.feature_dependency_note)
        )
        for (group in groups) {
            sheet.section(group.title)
            for (dep in group.deps) {
                val status = statusOf(context, dep)
                val onClick = dep.permission?.let { permission ->
                    {
                        sheet.dialog.dismiss()
                        actions.managePermission(permission)
                        actions.refreshSettings()
                    }
                }
                sheet.row(
                    title = context.getString(dep.title),
                    subtitle = buildString {
                        append(context.getString(dep.detail))
                        append("\n")
                        append(status.text)
                    },
                    icon = if (status.ok) R.drawable.ic_check else R.drawable.ic_settings_warn,
                    iconColor = if (status.ok) AutomationUi.okColor(context) else AutomationUi.warnColor(context),
                    end = if (dep.permission != null) R.drawable.ic_settings_chevron else null,
                    onClick = onClick
                )
            }
        }
        sheet.primaryButton(R.string.ok) { sheet.dialog.dismiss() }
        sheet.show()
    }

    private data class Status(val ok: Boolean, val text: String)

    private fun statusOf(context: Context, dep: Dep): Status {
        if (dep.minSdk != null && Build.VERSION.SDK_INT < dep.minSdk) {
            return Status(false, context.getString(R.string.feature_perm_requires_android, androidVersion(dep.minSdk)))
        }
        if (dep.needsHomeRole && !isDefaultHome(context)) {
            return Status(false, context.getString(R.string.feature_perm_needs_default_home))
        }
        val permission = dep.permission
        if (permission != null && !permission.granted(context)) {
            return Status(
                false,
                context.getString(R.string.feature_perm_needs, context.getString(permission.title))
            )
        }
        return Status(true, context.getString(R.string.feature_perm_ready))
    }

    private fun isDefaultHome(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true
        val roles = context.getSystemService(RoleManager::class.java) ?: return true
        return runCatching { roles.isRoleHeld(RoleManager.ROLE_HOME) }.getOrDefault(true)
    }

    private fun androidVersion(sdk: Int): String = when (sdk) {
        31 -> "12"
        33 -> "13"
        34 -> "14"
        35 -> "15"
        else -> sdk.toString()
    }
}
