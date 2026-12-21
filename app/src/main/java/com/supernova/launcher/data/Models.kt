package com.supernova.launcher.data

import com.supernova.launcher.search.WebProvider
import com.supernova.launcher.ui.AnimationSpeed
import com.supernova.launcher.ui.BadgePosition
import com.supernova.launcher.ui.DockBgStyle
import com.supernova.launcher.ui.DrawerSort
import com.supernova.launcher.ui.DrawerStyle
import com.supernova.launcher.ui.DrawerTabAlign
import com.supernova.launcher.ui.DrawerTabBar
import com.supernova.launcher.ui.DrawerTabContent
import com.supernova.launcher.ui.DrawerTabStyle
import com.supernova.launcher.ui.DrawerTransition
import com.supernova.launcher.ui.FolderMode
import com.supernova.launcher.ui.FolderPreviewStyle
import com.supernova.launcher.ui.FolderScroll
import com.supernova.launcher.ui.IndicatorStyle
import com.supernova.launcher.ui.LabelFont
import com.supernova.launcher.ui.LaunchAnimation
import com.supernova.launcher.ui.PopupMenuStyle
import com.supernova.launcher.ui.ScrollEffect
import com.supernova.launcher.ui.NavBarButtons
import com.supernova.launcher.ui.StatusBarIcons
import com.supernova.launcher.ui.theme.AccentColor
import com.supernova.launcher.ui.theme.PaletteSourceMode
import com.supernova.launcher.ui.theme.ThemeMode
import kotlinx.serialization.Serializable

@Serializable
enum class ItemType {
    APP,
    FOLDER,
    WIDGET,
    SHORTCUT
}

@Serializable
enum class ContainerType {
    WORKSPACE,
    DOCK,
    FOLDER
}

// One member of a workspace widget stack. Defaults keep old JSON decoding.
@Serializable
data class WidgetStackMember(
    val appWidgetId: Int? = null,
    val provider: String = "",
    val userSerial: Long = 0L
)

@Serializable
data class LauncherItem(
    val id: String,
    val itemType: ItemType,
    val container: ContainerType = ContainerType.WORKSPACE,
    val page: Int = 0,
    val cellX: Int = 0,
    val cellY: Int = 0,
    val workspaceX: Float? = null,
    val workspaceY: Float? = null,
    val spanX: Int = 1,
    val spanY: Int = 1,
    val rank: Int = 0,
    val label: String = "",
    val packageName: String? = null,
    val className: String? = null,
    val folderId: String? = null,
    val appWidgetId: Int? = null,
    val widgetProvider: String? = null,
    val shortcutId: String? = null,
    // UserManager serial; 0 = primary user, so legacy persisted items resolve correctly
    val userSerial: Long = 0L,
    // Swipe-up action bound to this icon, as "pkg/cls" of the app to launch
    val swipeAction: String? = null,
    val swipeLabel: String? = null,
    // Swipe-down twin of swipeAction/swipeLabel; same encoding.
    val swipeActionDown: String? = null,
    val swipeLabelDown: String? = null,
    // Folders only, "Swipe to open folder": a tap launches the first
    // app in the folder and a swipe up opens it. A swipe-up action the folder
    // holds is kept, unused, until this goes off again.
    val swipeToOpen: Boolean = false,
    // Widgets only, per-widget padding: this widget's inset in dp
    // inside its cells. Null follows the Widget padding setting.
    val widgetPadding: Int? = null,
    val widgetCornerRadius: Int? = null,
    val widgetBorderWidth: Int? = null,
    val widgetBorderColor: String? = null,
    val widgetShadow: Int? = null,
    val widgetShadowColor: String? = null,
    // Widgets only: the additional widgets in a stack and which one is in front.
    // widgetStackFront is 0 for the primary appWidgetId, or 1..n for
    // widgetStack[index - 1]. Defaults keep pre-stack JSON intact.
    val widgetStack: List<WidgetStackMember> = emptyList(),
    val widgetStackFront: Int = 0,
    // Widgets only: a launcher-drawn widget ("vitals") instead of an
    // AppWidgetProvider host. Empty on every external widget.
    val nativeWidgetKind: String = "",
    // Any item: a widget peeked at by swiping the icon, in a pop-up anchored
    // at it. The same member shape as a stack's, so restore, backup and
    // release treat it alike; null when the icon has none.
    val popupWidget: WidgetStackMember? = null,
    // Any item: the pop-up's own card size, in dp. Null opens at the
    // widget's minimum size.
    val popupWidthDp: Int? = null,
    val popupHeightDp: Int? = null,
    // Widgets only: cellX/cellY/spanX/spanY count half cells, for a widget
    // placed or sized with subgrid positioning on. WorkspaceGeometry.itemRect
    // reads it; nothing else should use those four fields raw.
    val halfCells: Boolean = false,
    // Custom icon override for folders: a drawable inside an icon pack.
    val customIconPack: String? = null,
    val customIconName: String? = null,
    // Set on SHORTCUT items that are not app shortcuts: a launcher action
    // ("supernova://action/..." - see gesture/ActionShortcut) or an explicit
    // intent to fire (Intent.toUri(URI_INTENT_SCHEME), e.g. an activity or a
    // legacy created shortcut). Default-supplied so older items and backups
    // decode unchanged; launchItem routes on it before the app-shortcut path.
    val intentUri: String? = null,
    // Inline base64 PNG icon (GalleryIconCodec) for items with no app to draw
    // an icon from - activities and legacy shortcuts snapshot theirs here so
    // backups stay self-contained. Launcher actions use a built-in vector.
    val iconBase64: String? = null,
    // Folders only: this folder's own icon rotation; null follows the global.
    val folderIconRotation: Int? = null,
    // Folders (and action shortcuts edited via FolderEditSheet): hides the
    // label under the icon while reserving its slot so the row stays aligned.
    val folderHideLabel: Boolean = false,
    // Folders only, Edit's Reshape switched off: the custom icon (a pack
    // drawable or a photo) is drawn as it is, not fitted to the icon shape.
    val iconRaw: Boolean = false,
    // Shortcuts that aren't launcher actions: what the item's own Edit
    // changed - hidden label, a custom icon (pack drawable, app icon or
    // photo), shape and style. Its label stays in `label`; the shortcut's
    // own picture stays in iconBase64 and comes back when the custom icon
    // is reset.
    val shortcutEdit: AppOverride? = null,
    // APP items only: this copy's own edit from its Edit on the home screen,
    // the dock or a folder. Its name and hidden label are the copy's own; an
    // icon, shape or style set here is too, and with none set the copy draws
    // the drawer's (appOverrides) - see AppItemEdits.
    val appEdit: AppOverride? = null
)

// Per-app customization, keyed "userSerial/pkg/cls" in LauncherModel: the
// drawer entry's. A placed copy of the app draws its icon too unless it has
// an icon of its own (LauncherItem.appEdit); names and hidden labels are each
// copy's own.
@Serializable(with = IconShadowLight.Names::class)
enum class IconShadowLight {
    TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, CENTER;

    object Names : SettingEnumSerializer<IconShadowLight>(
        "IconShadowLight", entries, BOTTOM_RIGHT
    )
}

@Serializable
data class AppOverride(
    val customLabel: String? = null,
    val hideLabel: Boolean = false,
    // IconShape name; null = follow the global shape.
    val iconShape: String? = null,
    // A drawable inside an installed icon pack; both or neither.
    val iconPackPackage: String? = null,
    val iconDrawableName: String? = null,
    // A user-picked gallery image, center-cropped and stored as base64 PNG so
    // backups carry it. Mutually exclusive with the pack icon fields.
    val iconBase64: String? = null,
    // Per-app icon variant when no explicit icon is set: THEMED (system
    // monochrome) or ORIGINAL (the app's own icon, unshaped); null = default.
    val iconVariant: String? = null,
    val iconRotation: Int? = null
) {
    fun isEmpty(): Boolean =
        customLabel == null && !hideLabel && iconShape == null &&
            iconPackPackage == null && iconDrawableName == null && iconBase64 == null &&
            iconVariant == null && iconRotation == null
}

const val CURRENT_MODEL_VERSION = 6

@Serializable
data class LauncherModel(
    // Default stays 1: legacy persisted JSON omits the field entirely, so an
    // absent version must decode as v1 for migrations to run.
    val version: Int = 1,
    val items: List<LauncherItem> = emptyList(),
    val pageCount: Int = 1,
    val defaultPage: Int = 0,
    // Real page indices skipped by swipe / the page indicator; still openable
    // via !p and the Pages sheet (PageAccess).
    val swipeHiddenPages: List<Int> = emptyList(),
    val appOverrides: Map<String, AppOverride> = emptyMap(),
    // v5: custom feed-page cards (see feed/FeedCards.kt).
    val feedCards: List<com.supernova.launcher.feed.FeedCard> = emptyList(),
    // The feed's card order, built-in cards included (feed/FeedOrder.kt);
    // empty = the order it always had. Default-supplied, so no migration.
    val feedOrder: List<String> = emptyList()
)

object BadgeLimits {
    // badgeCornerRadius at its roundest: a circle, the look before the
    // setting existed.
    const val CORNER_ROUND = 100
}

// How a drawer group renders: a filter tab (the original behavior) or a
// folder icon inside the drawer grid.
enum class DrawerGroupType {
    TAB,
    FOLDER;

    companion object {
        fun fromName(name: String?): DrawerGroupType =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: TAB
    }
}

data class DrawerGroup(
    val name: String,
    val members: Set<String>,
    val order: Int = Int.MAX_VALUE,
    val type: DrawerGroupType = DrawerGroupType.TAB,
    // Set on groups generated by Smart Folders so disabling the feature can
    // remove exactly those and leave user-created groups alone.
    val smart: Boolean = false,
    // "Keep apps in main app tab": true leaves the group's apps in the
    // All list as well, false takes them out of it. Null is a group from
    // before the choice existed, which keeps its old behaviour: a folder's
    // apps leave the list, a tab's follow the old global Isolate tabs switch
    // (see LauncherViewModel.leavesMainList).
    val keepInMain: Boolean? = null,
    // A folder's own icon, as a placed folder has: a pack drawable (both or
    // neither) or a picked photo, and Reshape off in iconRaw.
    val iconPack: String? = null,
    val iconName: String? = null,
    val iconBase64: String? = null,
    val iconRaw: Boolean = false,
    // The group's identity: what tabs (folder keys), the default tab and
    // every edit look it up by. The name is only a label, so two groups may
    // share one. A group stored before ids existed has its name as its id,
    // which is what tabs and the default tab already hold for it; a new
    // group gets a fresh one (newId).
    val id: String = name,
    // Keys in manual order after a drag. Unranked members follow in drawer order.
    val memberOrder: List<String> = emptyList()
) {
    val hasCustomIcon: Boolean get() = iconName != null || !iconBase64.isNullOrEmpty()

    // A home or dock folder made from this drawer folder (Add to Home, or
    // a drag) wears the same icon: the pack drawable, else the photo, and
    // Reshape as it was set.
    fun withIconOn(folder: LauncherItem): LauncherItem {
        if (!hasCustomIcon) return folder
        val packIcon = iconName != null
        return folder.copy(
            customIconPack = iconPack.takeIf { packIcon },
            customIconName = iconName,
            iconBase64 = iconBase64.takeIf { !packIcon },
            iconRaw = iconRaw
        )
    }


    // "Name|key1,key2|order|type|smart|keep" - the order segment is absent in
    // pre-v2 entries and decodes as MAX_VALUE, which sorts after explicitly
    // ordered groups. The type (v5) and smart (v5) segments are absent in
    // older entries and decode as TAB/user-created; old builds split('|') and
    // read parts 0..2, so a FOLDER group degrades to a TAB there. The keep
    // segment is "keep", "move" or absent (null). A custom icon adds pack,
    // name, "raw" and photo after it; none of them can hold a "|". An id
    // other than the name comes last; an entry without one has its name as
    // its id, so groups stored before ids keep the identity tabs hold them by.
    fun encode(): String {
        val base = "$name|${members.joinToString(",")}|$order|${type.name}|${if (smart) SMART_MARKER else ""}"
        val keep = when (keepInMain) {
            null -> ""
            true -> KEEP_MARKER
            false -> MOVE_MARKER
        }
        val raw = if (iconRaw) RAW_MARKER else ""
        val icon = "${iconPack.orEmpty()}|${iconName.orEmpty()}|$raw|${iconBase64.orEmpty()}"
        val manual = memberOrder.filter { it in members }.joinToString(",")
        return when {
            // A manual order follows the id; an untouched group keeps the
            // shorter stored form.
            manual.isNotEmpty() -> "$base|$keep|$icon|$id|$manual"
            // An id other than the name follows every other segment.
            id != name -> "$base|$keep|$icon|$id"
            hasCustomIcon -> "$base|$keep|$icon"
            keepInMain == null -> base
            else -> "$base|$keep"
        }
    }

    companion object {
        const val SMART_MARKER = "smart"
        private const val KEEP_FIELD = 5
        private const val KEEP_MARKER = "keep"
        private const val MOVE_MARKER = "move"
        private const val ICON_PACK_FIELD = 6
        private const val ICON_NAME_FIELD = 7
        private const val ICON_RAW_FIELD = 8
        private const val ICON_PHOTO_FIELD = 9
        private const val ID_FIELD = 10
        private const val MEMBER_ORDER_FIELD = 11
        private const val RAW_MARKER = "raw"
        private const val ID_PREFIX = "#"

        // A fresh id: "#" and 12 random hex digits, never a ',' or
        // '|'. A group named exactly that from before ids is not a concern.
        fun newId(): String =
            ID_PREFIX + java.util.UUID.randomUUID().toString().replace("-", "").take(ID_LENGTH)

        private const val ID_LENGTH = 12

        fun decode(raw: String): DrawerGroup? {
            val parts = raw.split('|')
            val name = parts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: return null
            val members = parts.getOrNull(1).orEmpty()
                .split(',')
                .filter { it.isNotBlank() }
                .toSet()
            val order = parts.getOrNull(2)?.toIntOrNull() ?: Int.MAX_VALUE
            val type = DrawerGroupType.fromName(parts.getOrNull(3))
            val smart = parts.getOrNull(4) == SMART_MARKER
            val keepInMain = when (parts.getOrNull(KEEP_FIELD)) {
                KEEP_MARKER -> true
                MOVE_MARKER -> false
                else -> null
            }
            return DrawerGroup(
                name, members, order, type, smart, keepInMain,
                iconPack = parts.getOrNull(ICON_PACK_FIELD)?.ifEmpty { null },
                iconName = parts.getOrNull(ICON_NAME_FIELD)?.ifEmpty { null },
                iconBase64 = parts.getOrNull(ICON_PHOTO_FIELD)?.ifEmpty { null },
                iconRaw = parts.getOrNull(ICON_RAW_FIELD) == RAW_MARKER,
                id = parts.getOrNull(ID_FIELD)?.takeIf { it.isNotBlank() } ?: name,
                memberOrder = parts.getOrNull(MEMBER_ORDER_FIELD)?.split(',')
                    ?.filter { it in members }?.distinct().orEmpty()
            )
        }
    }
}

@Serializable
data class BackupPayload(
    val version: Int = 1,
    val exportedAtEpochMs: Long,
    val model: LauncherModel,
    val prefs: LauncherPrefs,
    // The Labs custom transition, as its JSON. Null only in a backup written
    // before it existed, which leaves the current one alone; blank means there
    // was none, and a restore clears it. A backup restores a known state, and
    // the transition the home swipes with is part of that state.
    val customTransition: String? = null,
    // The custom label font's file, base64: null in an export taken before
    // it existed and in one taken with no font stored. A restore leaves the
    // installed font alone for null and removes it for a blank string.
    val customFontBase64: String? = null,
    // The Labs saved transition presets, as one JSON array; null in a backup
    // written before them, blank when there were none.
    val customTransitionPresets: String? = null,
    // Local bang macros (!work scene:…); null in older backups, blank clears.
    val bangMacros: String? = null,
    // Structured multi-action macros (AutomationMacros JSON); null in older
    // backups leaves the current macros alone.
    val macros: String? = null,
    // Automation configuration (hysteresis defaults etc.; runtime state is
    // deliberately not in backups). Null in older backups.
    val automation: String? = null,
    // Contextual dock switches and contexts (ContextualDockBackup JSON); null
    // in older backups leaves the current ones alone.
    val contextualDock: String? = null,
    // Auto-surface switch and stack links (AutoSurfaceBackup JSON); null in
    // older backups leaves the current ones alone. Usage counts stay local.
    val autoSurface: String? = null,
    // The feed page's background blur and shade (BackdropStore JSON); null in
    // older backups leaves the current ones alone.
    val backdrop: String? = null,
    // The drawer's landscape grid (DrawerLandscapeStore JSON); null in older
    // backups leaves the current one alone.
    val drawerLandscape: String? = null,
    // Recent apps in the empty search window (SearchRecentsStore); null leaves
    // the current switch alone.
    val searchRecentApps: Boolean? = null,
    // Relock automatically after unlocking in edit mode (DesktopLockStore);
    // null leaves the current switch alone.
    val desktopAutoRelock: Boolean? = null,
    // Nested-folder motion timeline JSON; null leaves the current one alone,
    // blank clears it back to linear peaks from the prefs.
    val folderMotion: String? = null,
    // Unlock cold-open timeline JSON; null leaves it, blank clears to default.
    val unlockMotionSpec: String? = null,
    // Saved visual themes JSON; null leaves current themes alone.
    val savedThemes: String? = null,
    // Custom folder open animation timeline JSON; null leaves current alone.
    val folderOpenMotionSpec: String? = null,
    // Custom drawer open animation timeline JSON; null leaves current alone.
    val drawerMotionSpec: String? = null,
    // Folder open animation and offset names (FolderOpenMotionStore); null leaves current alone.
    val folderOpenAnimation: String? = null,
    val folderOpenOffset: String? = null,
    // Custom global animation speed percent (AnimationSpeedStore); null leaves current alone.
    val animationSpeedPercent: Int? = null,
    val sceneWallpapers: Map<String, String>? = null,
    val sceneLayouts: Map<String, String>? = null
)

// Serializable for AppListCache, the drawer's list kept between runs.
@Serializable
data class LaunchableApp(
    val packageName: String,
    val className: String,
    val label: String,
    val userSerial: Long = 0L,
    val installTime: Long = 0L,
    // When the package was last installed or updated (equal to installTime
    // for one never updated): search's New/Updated tab.
    val updateTime: Long = 0L,
    // Resolved from the app's override so list surfaces can honor it.
    val hideLabel: Boolean = false,
    // In the private space: drawer and search only, never the home screen.
    val privateSpace: Boolean = false,
    // In a work profile: the drawer's Work tab. A clone profile's apps
    // (dual apps) are not work apps and stay on the personal list.
    val work: Boolean = false,
    // Suspended by an administrator or the system; keep the entry visible
    // but muted unless the user hides suspended apps.
    val suspended: Boolean = false,
    val systemApp: Boolean = false
)

data class PrivateSpace(
    val userSerial: Long,
    val locked: Boolean,
    // The system setting that hides the space's entry point while locked.
    val hiddenWhenLocked: Boolean
)
