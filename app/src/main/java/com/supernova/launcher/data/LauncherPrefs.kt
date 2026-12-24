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
import com.supernova.launcher.ui.NavBarButtons
import com.supernova.launcher.ui.PopupMenuStyle
import com.supernova.launcher.ui.ScrollEffect
import com.supernova.launcher.ui.StatusBarIcons
import com.supernova.launcher.ui.theme.AccentColor
import com.supernova.launcher.ui.theme.PaletteSourceMode
import com.supernova.launcher.ui.theme.ThemeMode
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

// Settings are split into domain sub-data-classes so no single data class
// approaches the JVM 255-parameter-slot limit on synthetic copy$default /
// default constructors. LauncherPrefsSerializer keeps the JSON wire format
// flat (identical to prior backups and Scenes), and read delegates on
// LauncherPrefs keep every call site reading `prefs.<field>` unchanged.

@Serializable
data class DesktopPrefs(
    val gridRows: Int = 6,
    val gridCols: Int = 5,
    val subgrid: Boolean = false,
    val desktopPaddingH: Int = 0,
    val desktopPaddingV: Int = 12,
    val desktopLocked: Boolean = false,
    val desktopAutoRelock: Boolean = true,
    val infiniteScroll: Boolean = false,
    val removeEmptyPages: Boolean = true,
    val autoAddApps: Boolean = true,
    val dropTargets: Boolean = false,
    val undoRemove: Boolean = true,
    val homeRotation: Boolean = false,
    val homeOrientation: String = "",
    val wallpaperScroll: Boolean = true,
    val wallpaperScrollMode: String = "",
    val wallpaperZoom: Boolean = true,
    val showScrims: Boolean = false,
    val scrollEffect: ScrollEffect = ScrollEffect.NONE,
    val pageIndicatorStyle: IndicatorStyle = IndicatorStyle.LINE,
    val pageIndicatorAutoHide: Boolean = true,
    val pageIndicatorColor: String = "",
    val gestureBindings: Set<String> = emptySet(),
    val homeSearch: Boolean = false,
    val homeButtonAction: String = "OPEN_DRAWER",
    val homeButtonOnMainPage: Boolean = true,
    val homeReturnToDefaultPage: Boolean = true,
    val swipeDownHaptic: Boolean = true,
    val lockMethod: LockMethod = LockMethod.ACCESSIBILITY,
    val widgetOverlap: Boolean = false,
    val overlapWhenPlacing: Boolean = false,
    val widgetPadding: Int = 0,
    val widgetCornerRadius: Int = 16,
    val widgetBorderWidth: Int = 0,
    val widgetBorderColor: String = "",
    val widgetShadow: Int = 0,
    val widgetShadowColor: String = "",
    val iconScale: Float = 1f,
    val showLabels: Boolean = true,
    val iconPack: String = "",
    val iconShape: IconShape = IconShape.SYSTEM,
    val iconShapeCustom: String = "",
    val iconNormalize: Boolean = false,
    val reshapeLegacy: String = "ON",
    val iconNormalization: Boolean = true,
    val iconShadow: Boolean = true,
    val iconRotation: Int = 0,
    val allowIconResize: Boolean = false,
    val iconShadowLight: IconShadowLight = IconShadowLight.BOTTOM_RIGHT,
    val iconGlass: IconGlass = IconGlass.OFF,
    val iconGlassFrost: Int = 0,
    val iconGlassTint: String = "",
    val iconSwipeIndicator: Boolean = true,
    val themedIcons: Boolean = false,
    val themedIconsAutogen: Boolean = true,
    val labelSize: Int = 12,
    val labelConfig: String = "",
    val labelColor: String = "",
    val labelShadow: Boolean = false,
    val labelFont: LabelFont = LabelFont.DEFAULT,
    val labelSingleLine: Boolean = true,
    val labelEvenRows: Boolean = false
)

@Serializable
data class DockPrefs(
    val dockCount: Int = 5,
    val dockEnabled: Boolean = true,
    val dockSuggestions: Boolean = false,
    val dockPages: Int = 1,
    val dockBgStyle: DockBgStyle = DockBgStyle.NONE,
    val dockBgOpacity: Float = 0.3f,
    val dockBgBlur: Int = 0,
    val dockBgRadius: Int = 14,
    val dockBgBehindNav: Boolean = false,
    val dockBgPadding: Boolean = false,
    val dockLabels: Boolean = false,
    val dockIconScale: Float = 1f,
    val dockInfiniteScroll: Boolean = false,
    val dockMatchDesktop: Boolean = true,
    val dockOverlay: Boolean = false,
    val dockAutoClose: Boolean = false,
    val dockRememberPosition: Boolean = false,
    val dockPaddingH: Int = 0,
    val dockPaddingV: Int = 0
)

@Serializable
data class DrawerPrefs(
    val hiddenApps: Set<String> = emptySet(),
    val drawerGroups: Set<String> = emptySet(),
    val drawerBottomShift: Boolean = false,
    val drawerStyle: DrawerStyle = DrawerStyle.VERTICAL_GRID,
    val drawerColumns: Int = 0,
    val drawerRows: Int = 0,
    val drawerColumnsLand: Int = 0,
    val drawerRowsLand: Int = 0,
    val drawerAutoKeyboard: Boolean = true,
    val drawerInfiniteScroll: Boolean = false,
    val drawerPageEffect: ScrollEffect = ScrollEffect.NONE,
    val drawerTransition: DrawerTransition = DrawerTransition.SLIDE_UP,
    val drawerTabBar: DrawerTabBar = DrawerTabBar.TOP,
    val drawerTabStyle: DrawerTabStyle = DrawerTabStyle.CLASSIC,
    val drawerTabContent: DrawerTabContent = DrawerTabContent.LABEL,
    val drawerTabAlign: DrawerTabAlign = DrawerTabAlign.START,
    val drawerTabsNoSwipe: Boolean = false,
    val drawerTabsLoop: Boolean = false,
    val drawerFrequentRow: Boolean = true,
    val drawerRememberPosition: Boolean = false,
    val drawerAutoClose: Boolean = true,
    val drawerFoldersFirst: Boolean = true,
    val smartFolders: Boolean = true,
    val smartFoldersDismissed: Set<String> = emptySet(),
    val drawerIconScale: Float = 1f,
    val drawerPaddingH: Int = 0,
    val drawerPaddingV: Int = 0,
    val drawerMatchDesktop: Boolean = true,
    val drawerBgOpacity: Float = 1f,
    val drawerBgBlur: Int = 0,
    val drawerBgColor: String = "",
    val drawerFastScroller: Boolean = true,
    val drawerAlphabetIndex: Boolean = false,
    val drawerPullToSearch: Boolean = false,
    val drawerSwipeIndicator: Boolean = false,
    val drawerSwipeHaptic: Boolean = true,
    val drawerScrubberColor: String = "",
    val drawerActionButtons: String = "PLAY_STORE",
    val drawerIsolateTabs: Boolean = false,
    val drawerSort: DrawerSort = DrawerSort.ALPHA,
    val drawerSortButtons: Boolean = false,
    val drawerWorkTab: Boolean = true,
    val drawerDefaultTab: String = "",
    val drawerHideAllTab: Boolean = false,
    val drawerLabels: Boolean = true,
    val drawerEvenRows: Boolean = false,
    val hideSuspendedApps: Boolean = false,
    val allowLaunchSuspended: Boolean = false,
    val hideSystemApps: Boolean = false
)

@Serializable
data class FolderPrefs(
    val folderLabels: Boolean = true,
    val folderEvenRows: Boolean = false,
    val folderPreviewStyle: FolderPreviewStyle = FolderPreviewStyle.GRID,
    val folderPrioritizeFirst: Boolean = false,
    val folderColumns: Int = 0,
    val folderCloseOnLaunch: Boolean = true,
    val folderIconScale: Float = 1f,
    val folderMatchDesktop: Boolean = false,
    val folderShowName: Boolean = true,
    val folderShowCount: Boolean = false,
    val folderMode: FolderMode = FolderMode.WINDOW,
    val folderShadow: Boolean = true,
    val folderGlass: IconGlass = IconGlass.OFF,
    val folderGlassFrost: Int = 0,
    val folderGlassTint: String = "",
    val folderGlassBlur: Int = 0,
    val folderShadowSpread: Int = 8,
    val folderShadowColor: String = "",
    val folderBorderWidth: Int = 0,
    val folderBorderColor: String = "",
    val subfolderDistinct: Boolean = false,
    val subfolderShadowSpread: Int = 8,
    val subfolderShadowColor: String = "",
    val subfolderBorderWidth: Int = 0,
    val subfolderBorderColor: String = "",
    val nestedFolderZoom: Int = 6,
    val nestedFolderDim: Int = 20,
    val nestedFolderTilt: Int = 0,
    val nestedFolderBlur: Int = 0,
    val folderScroll: FolderScroll = FolderScroll.HORIZONTAL,
    val folderIconShape: String = "",
    val folderIconOutline: Boolean = false,
    val folderMatchWindowColor: Boolean = false,
    val folderPlateColor: String = "",
    val folderBadges: Boolean = false,
    val folderBgColor: String = ""
)

@Serializable
data class SearchPrefs(
    val searchWebProvider: WebProvider = WebProvider.GOOGLE,
    val searchWebCustomUrl: String = "",
    val searchBangs: Boolean = false,
    val searchFuzzy: Boolean = false,
    val searchContacts: Boolean = false,
    val searchShortcuts: Boolean = true,
    val searchFolders: Boolean = false,
    val searchWindowMode: SearchWindowMode = SearchWindowMode.IMMERSIVE,
    val searchAppsOneRow: Boolean = true,
    val searchContactCards: Boolean = true,
    val searchCards: Boolean = true,
    val searchCalculator: Boolean = true,
    val searchHiddenApps: Boolean = false,
    val searchHistory: Boolean = true,
    val searchRecentApps: Boolean = true,
    val searchPrivateKeyboard: Boolean = true,
    val searchWindowHint: Boolean = true,
    val searchQueryShortcuts: Boolean = true,
    val searchBarWidgetId: Int = 0,
    val searchBarWidgetProvider: String = "",
    val searchChips: String = "",
    val searchBarConfig: String = ""
)

@Serializable
data class FeedPrefs(
    val feedEnabled: Boolean = true,
    val feedEdgeSwipe: Boolean = true,
    val feedShowSearch: Boolean = true,
    val feedBgBlur: Int = 0,
    val feedShadeColor: String = "",
    val feedBarButtons: String = "DATE,SETTINGS",
    val feedShowFrequent: Boolean = true,
    val feedShowShortcuts: Boolean = true,
    val feedShowMedia: Boolean = true,
    val feedShowCalendar: Boolean = false,
    val feedShowContacts: Boolean = false,
    val feedShowUsage: Boolean = false,
    val feedShowNotifications: Boolean = false,
    val feedShortcutRows: Int = 1,
    val feedEdgeSide: FeedEdgeSide = FeedEdgeSide.LEFT,
    // Encoded GestureBinding run from the chosen edge when the feed and
    // shortcut panel are not using the edge.
    val feedEdgeAction: String = "",
    val feedShortcutPanel: Boolean = false,
    val feedShortcutPages: Int = 1,
    val feedShortcutApps: Set<String> = emptySet(),
    val feedShortcutAppPages: Set<String> = emptySet(),
    // Base64 JPEG for the feed background picture; blank uses the wallpaper.
    val feedBgImage: String = "",
    // Shortcut panel background: its own picture, blur and tint/opacity.
    val feedPanelBgImage: String = "",
    val feedPanelBgBlur: Int = 0,
    val feedPanelShadeColor: String = ""
)

@Serializable
data class AppearancePrefs(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val themeScheduleStart: Int = 1140,
    val themeScheduleEnd: Int = 420,
    val accentColor: AccentColor = AccentColor.BLUE,
    val paletteSource: PaletteSourceMode = PaletteSourceMode.SYSTEM,
    val paletteSeed: String = "",
    val styleConfig: String = "",
    val scenes: String = "",
    val glassTone: com.supernova.launcher.ui.GlassTone = com.supernova.launcher.ui.GlassTone.AUTO,
    val glassBackdrop: com.supernova.launcher.ui.GlassBackdrop =
        com.supernova.launcher.ui.GlassBackdrop.AUTO,
    val glassThickness: Int = 14,
    val glassBlur: Int = 9,
    val glassDensity: Int = 28,
    val glassSpecular: Int = 40,
    val glassFresnel: Int = 55,
    val glassDispersion: Int = 2,
    val glassLight: Int = 225,
    val badges: Boolean = false,
    val badgeCounts: Boolean = false,
    val badgeStyle: String = "",
    val badgeApps: Set<String> = emptySet(),
    val badgeColor: String = "",
    val badgePosition: BadgePosition = BadgePosition.TOP_RIGHT,
    val badgeScale: Float = 1f,
    val badgeTextColor: String = "",
    val badgeCornerRadius: Int = BadgeLimits.CORNER_ROUND,
    val badgeOutline: Boolean = true,
    val badgeOnCorner: Boolean = false,
    val popupNotifications: Boolean = true,
    val popupCardBg: Boolean = true,
    val popupGroupShortcuts: Boolean = false,
    val popupActionIcons: Boolean = false,
    val popupStyle: PopupMenuStyle = PopupMenuStyle.BLOCK,
    val popupItemsHome: String = "",
    val popupItemsDrawer: String = "",
    val seenPopupWidgetHint: Boolean = false,
    val disableAnimations: Boolean = false,
    val animationSpeed: AnimationSpeed = AnimationSpeed.RELAXED,
    val launchAnimation: LaunchAnimation = LaunchAnimation.ADAPTIVE_ICON,
    val unlockMotion: Boolean = false,
    val unlockBlurQuality: com.supernova.launcher.ui.UnlockBlurQuality =
        com.supernova.launcher.ui.UnlockBlurQuality.CHEAP,
    val leftHanded: Boolean = false,
    val hideStatusBar: Boolean = false,
    val darkStatusIcons: StatusBarIcons = StatusBarIcons.AUTO,
    val transparentNav: Boolean = true,
    val navBarButtons: NavBarButtons = NavBarButtons.AUTO,
    val transparentStatus: Boolean = true
)

@Serializable
data class LabsPrefs(
    val lowSpec: Boolean = false,
    val lowRam: Boolean = false,
    val widgetMemorySaver: Boolean = true,
    val iconCacheKb: Int = 0,
    val vitalsCpu: Boolean = false,
    val vitalsRefreshSec: Int = 15,
    val labsEnabled: Boolean = false,
    val labsShowComponent: Boolean = false,
    val labsExportPng: Boolean = false,
    val labsBigGrid: Boolean = false
)

@Serializable(with = LauncherPrefsSerializer::class)
data class LauncherPrefs(
    val desktop: DesktopPrefs = DesktopPrefs(),
    val dock: DockPrefs = DockPrefs(),
    val drawer: DrawerPrefs = DrawerPrefs(),
    val folder: FolderPrefs = FolderPrefs(),
    val search: SearchPrefs = SearchPrefs(),
    val feed: FeedPrefs = FeedPrefs(),
    val appearance: AppearancePrefs = AppearancePrefs(),
    val labs: LabsPrefs = LabsPrefs()
) {
    fun withDesktop(block: DesktopPrefs.() -> DesktopPrefs): LauncherPrefs = copy(desktop = desktop.block())
    fun withDock(block: DockPrefs.() -> DockPrefs): LauncherPrefs = copy(dock = dock.block())
    fun withDrawer(block: DrawerPrefs.() -> DrawerPrefs): LauncherPrefs = copy(drawer = drawer.block())
    fun withFolder(block: FolderPrefs.() -> FolderPrefs): LauncherPrefs = copy(folder = folder.block())
    fun withSearch(block: SearchPrefs.() -> SearchPrefs): LauncherPrefs = copy(search = search.block())
    fun withFeed(block: FeedPrefs.() -> FeedPrefs): LauncherPrefs = copy(feed = feed.block())
    fun withAppearance(block: AppearancePrefs.() -> AppearancePrefs): LauncherPrefs = copy(appearance = appearance.block())
    fun withLabs(block: LabsPrefs.() -> LabsPrefs): LauncherPrefs = copy(labs = labs.block())

    val gridRows: Int get() = desktop.gridRows
    val gridCols: Int get() = desktop.gridCols
    val subgrid: Boolean get() = desktop.subgrid
    val desktopPaddingH: Int get() = desktop.desktopPaddingH
    val desktopPaddingV: Int get() = desktop.desktopPaddingV
    val desktopLocked: Boolean get() = desktop.desktopLocked
    val desktopAutoRelock: Boolean get() = desktop.desktopAutoRelock
    val infiniteScroll: Boolean get() = desktop.infiniteScroll
    val removeEmptyPages: Boolean get() = desktop.removeEmptyPages
    val autoAddApps: Boolean get() = desktop.autoAddApps
    val dropTargets: Boolean get() = desktop.dropTargets
    val undoRemove: Boolean get() = desktop.undoRemove
    val homeRotation: Boolean get() = desktop.homeRotation
    val homeOrientation: String get() = desktop.homeOrientation
    val wallpaperScroll: Boolean get() = desktop.wallpaperScroll
    val wallpaperScrollMode: String get() = desktop.wallpaperScrollMode
    val wallpaperZoom: Boolean get() = desktop.wallpaperZoom
    val showScrims: Boolean get() = desktop.showScrims
    val scrollEffect: ScrollEffect get() = desktop.scrollEffect
    val pageIndicatorStyle: IndicatorStyle get() = desktop.pageIndicatorStyle
    val pageIndicatorAutoHide: Boolean get() = desktop.pageIndicatorAutoHide
    val pageIndicatorColor: String get() = desktop.pageIndicatorColor
    val gestureBindings: Set<String> get() = desktop.gestureBindings
    val homeSearch: Boolean get() = desktop.homeSearch
    val homeButtonAction: String get() = desktop.homeButtonAction
    val homeButtonOnMainPage: Boolean get() = desktop.homeButtonOnMainPage
    val homeReturnToDefaultPage: Boolean get() = desktop.homeReturnToDefaultPage
    val swipeDownHaptic: Boolean get() = desktop.swipeDownHaptic
    val lockMethod: LockMethod get() = desktop.lockMethod
    val widgetOverlap: Boolean get() = desktop.widgetOverlap
    val overlapWhenPlacing: Boolean get() = desktop.overlapWhenPlacing
    val widgetPadding: Int get() = desktop.widgetPadding
    val widgetCornerRadius: Int get() = desktop.widgetCornerRadius
    val widgetBorderWidth: Int get() = desktop.widgetBorderWidth
    val widgetBorderColor: String get() = desktop.widgetBorderColor
    val widgetShadow: Int get() = desktop.widgetShadow
    val widgetShadowColor: String get() = desktop.widgetShadowColor
    val iconScale: Float get() = desktop.iconScale
    val showLabels: Boolean get() = desktop.showLabels
    val iconPack: String get() = desktop.iconPack
    val iconShape: IconShape get() = desktop.iconShape
    val iconShapeCustom: String get() = desktop.iconShapeCustom
    val iconNormalize: Boolean get() = desktop.iconNormalize
    val reshapeLegacy: String get() = desktop.reshapeLegacy
    val iconNormalization: Boolean get() = desktop.iconNormalization
    val iconShadow: Boolean get() = desktop.iconShadow
    val iconRotation: Int get() = desktop.iconRotation
    val allowIconResize: Boolean get() = desktop.allowIconResize
    val iconShadowLight: IconShadowLight get() = desktop.iconShadowLight
    val iconGlass: IconGlass get() = desktop.iconGlass
    val iconGlassFrost: Int get() = desktop.iconGlassFrost
    val iconGlassTint: String get() = desktop.iconGlassTint
    val iconSwipeIndicator: Boolean get() = desktop.iconSwipeIndicator
    val themedIcons: Boolean get() = desktop.themedIcons
    val themedIconsAutogen: Boolean get() = desktop.themedIconsAutogen
    val labelSize: Int get() = desktop.labelSize
    val labelConfig: String get() = desktop.labelConfig
    val labelColor: String get() = desktop.labelColor
    val labelShadow: Boolean get() = desktop.labelShadow
    val labelFont: LabelFont get() = desktop.labelFont
    val labelSingleLine: Boolean get() = desktop.labelSingleLine
    val labelEvenRows: Boolean get() = desktop.labelEvenRows
    val dockCount: Int get() = dock.dockCount
    val dockEnabled: Boolean get() = dock.dockEnabled
    val dockSuggestions: Boolean get() = dock.dockSuggestions
    val dockPages: Int get() = dock.dockPages
    val dockBgStyle: DockBgStyle get() = dock.dockBgStyle
    val dockBgOpacity: Float get() = dock.dockBgOpacity
    val dockBgBlur: Int get() = dock.dockBgBlur
    val dockBgRadius: Int get() = dock.dockBgRadius
    val dockBgBehindNav: Boolean get() = dock.dockBgBehindNav
    val dockBgPadding: Boolean get() = dock.dockBgPadding
    val dockLabels: Boolean get() = dock.dockLabels
    val dockIconScale: Float get() = dock.dockIconScale
    val dockInfiniteScroll: Boolean get() = dock.dockInfiniteScroll
    val dockMatchDesktop: Boolean get() = dock.dockMatchDesktop
    val dockOverlay: Boolean get() = dock.dockOverlay
    val dockAutoClose: Boolean get() = dock.dockAutoClose
    val dockRememberPosition: Boolean get() = dock.dockRememberPosition
    val dockPaddingH: Int get() = dock.dockPaddingH
    val dockPaddingV: Int get() = dock.dockPaddingV
    val hiddenApps: Set<String> get() = drawer.hiddenApps
    val drawerGroups: Set<String> get() = drawer.drawerGroups
    val drawerBottomShift: Boolean get() = drawer.drawerBottomShift
    val drawerStyle: DrawerStyle get() = drawer.drawerStyle
    val drawerColumns: Int get() = drawer.drawerColumns
    val drawerRows: Int get() = drawer.drawerRows
    val drawerColumnsLand: Int get() = drawer.drawerColumnsLand
    val drawerRowsLand: Int get() = drawer.drawerRowsLand
    val drawerAutoKeyboard: Boolean get() = drawer.drawerAutoKeyboard
    val drawerInfiniteScroll: Boolean get() = drawer.drawerInfiniteScroll
    val drawerPageEffect: ScrollEffect get() = drawer.drawerPageEffect
    val drawerTransition: DrawerTransition get() = drawer.drawerTransition
    val drawerTabBar: DrawerTabBar get() = drawer.drawerTabBar
    val drawerTabStyle: DrawerTabStyle get() = drawer.drawerTabStyle
    val drawerTabContent: DrawerTabContent get() = drawer.drawerTabContent
    val drawerTabAlign: DrawerTabAlign get() = drawer.drawerTabAlign
    val drawerTabsNoSwipe: Boolean get() = drawer.drawerTabsNoSwipe
    val drawerTabsLoop: Boolean get() = drawer.drawerTabsLoop
    val drawerFrequentRow: Boolean get() = drawer.drawerFrequentRow
    val drawerRememberPosition: Boolean get() = drawer.drawerRememberPosition
    val drawerAutoClose: Boolean get() = drawer.drawerAutoClose
    val drawerFoldersFirst: Boolean get() = drawer.drawerFoldersFirst
    val smartFolders: Boolean get() = drawer.smartFolders
    val smartFoldersDismissed: Set<String> get() = drawer.smartFoldersDismissed
    val drawerIconScale: Float get() = drawer.drawerIconScale
    val drawerPaddingH: Int get() = drawer.drawerPaddingH
    val drawerPaddingV: Int get() = drawer.drawerPaddingV
    val drawerMatchDesktop: Boolean get() = drawer.drawerMatchDesktop
    val drawerBgOpacity: Float get() = drawer.drawerBgOpacity
    val drawerBgBlur: Int get() = drawer.drawerBgBlur
    val drawerBgColor: String get() = drawer.drawerBgColor
    val drawerFastScroller: Boolean get() = drawer.drawerFastScroller
    val drawerAlphabetIndex: Boolean get() = drawer.drawerAlphabetIndex
    val drawerPullToSearch: Boolean get() = drawer.drawerPullToSearch
    val drawerSwipeIndicator: Boolean get() = drawer.drawerSwipeIndicator
    val drawerSwipeHaptic: Boolean get() = drawer.drawerSwipeHaptic
    val drawerScrubberColor: String get() = drawer.drawerScrubberColor
    val drawerActionButtons: String get() = drawer.drawerActionButtons
    val drawerIsolateTabs: Boolean get() = drawer.drawerIsolateTabs
    val drawerSort: DrawerSort get() = drawer.drawerSort
    val drawerSortButtons: Boolean get() = drawer.drawerSortButtons
    val drawerWorkTab: Boolean get() = drawer.drawerWorkTab
    val drawerDefaultTab: String get() = drawer.drawerDefaultTab
    val drawerHideAllTab: Boolean get() = drawer.drawerHideAllTab
    val drawerLabels: Boolean get() = drawer.drawerLabels
    val drawerEvenRows: Boolean get() = drawer.drawerEvenRows
    val hideSuspendedApps: Boolean get() = drawer.hideSuspendedApps
    val allowLaunchSuspended: Boolean get() = drawer.allowLaunchSuspended
    val hideSystemApps: Boolean get() = drawer.hideSystemApps
    val folderLabels: Boolean get() = folder.folderLabels
    val folderEvenRows: Boolean get() = folder.folderEvenRows
    val folderPreviewStyle: FolderPreviewStyle get() = folder.folderPreviewStyle
    val folderPrioritizeFirst: Boolean get() = folder.folderPrioritizeFirst
    val folderColumns: Int get() = folder.folderColumns
    val folderCloseOnLaunch: Boolean get() = folder.folderCloseOnLaunch
    val folderIconScale: Float get() = folder.folderIconScale
    val folderMatchDesktop: Boolean get() = folder.folderMatchDesktop
    val folderShowName: Boolean get() = folder.folderShowName
    val folderShowCount: Boolean get() = folder.folderShowCount
    val folderMode: FolderMode get() = folder.folderMode
    val folderShadow: Boolean get() = folder.folderShadow
    val folderGlass: IconGlass get() = folder.folderGlass
    val folderGlassFrost: Int get() = folder.folderGlassFrost
    val folderGlassTint: String get() = folder.folderGlassTint
    val folderGlassBlur: Int get() = folder.folderGlassBlur
    val folderShadowSpread: Int get() = folder.folderShadowSpread
    val folderShadowColor: String get() = folder.folderShadowColor
    val folderBorderWidth: Int get() = folder.folderBorderWidth
    val folderBorderColor: String get() = folder.folderBorderColor
    val subfolderDistinct: Boolean get() = folder.subfolderDistinct
    val subfolderShadowSpread: Int get() = folder.subfolderShadowSpread
    val subfolderShadowColor: String get() = folder.subfolderShadowColor
    val subfolderBorderWidth: Int get() = folder.subfolderBorderWidth
    val subfolderBorderColor: String get() = folder.subfolderBorderColor
    val nestedFolderZoom: Int get() = folder.nestedFolderZoom
    val nestedFolderDim: Int get() = folder.nestedFolderDim
    val nestedFolderTilt: Int get() = folder.nestedFolderTilt
    val nestedFolderBlur: Int get() = folder.nestedFolderBlur
    val folderScroll: FolderScroll get() = folder.folderScroll
    val folderIconShape: String get() = folder.folderIconShape
    val folderIconOutline: Boolean get() = folder.folderIconOutline
    val folderMatchWindowColor: Boolean get() = folder.folderMatchWindowColor
    val folderPlateColor: String get() = folder.folderPlateColor
    val folderBadges: Boolean get() = folder.folderBadges
    val folderBgColor: String get() = folder.folderBgColor
    val searchWebProvider: WebProvider get() = search.searchWebProvider
    val searchWebCustomUrl: String get() = search.searchWebCustomUrl
    val searchBangs: Boolean get() = search.searchBangs
    val searchFuzzy: Boolean get() = search.searchFuzzy
    val searchContacts: Boolean get() = search.searchContacts
    val searchShortcuts: Boolean get() = search.searchShortcuts
    val searchFolders: Boolean get() = search.searchFolders
    val searchWindowMode: SearchWindowMode get() = search.searchWindowMode
    val searchAppsOneRow: Boolean get() = search.searchAppsOneRow
    val searchContactCards: Boolean get() = search.searchContactCards
    val searchCards: Boolean get() = search.searchCards
    val searchCalculator: Boolean get() = search.searchCalculator
    val searchHiddenApps: Boolean get() = search.searchHiddenApps
    val searchHistory: Boolean get() = search.searchHistory
    val searchRecentApps: Boolean get() = search.searchRecentApps
    val searchPrivateKeyboard: Boolean get() = search.searchPrivateKeyboard
    val searchWindowHint: Boolean get() = search.searchWindowHint
    val searchQueryShortcuts: Boolean get() = search.searchQueryShortcuts
    val searchBarWidgetId: Int get() = search.searchBarWidgetId
    val searchBarWidgetProvider: String get() = search.searchBarWidgetProvider
    val searchChips: String get() = search.searchChips
    val searchBarConfig: String get() = search.searchBarConfig
    val feedEnabled: Boolean get() = feed.feedEnabled
    val feedEdgeSwipe: Boolean get() = feed.feedEdgeSwipe
    val feedShowSearch: Boolean get() = feed.feedShowSearch
    val feedBgBlur: Int get() = feed.feedBgBlur
    val feedShadeColor: String get() = feed.feedShadeColor
    val feedBarButtons: String get() = feed.feedBarButtons
    val feedShowFrequent: Boolean get() = feed.feedShowFrequent
    val feedShowShortcuts: Boolean get() = feed.feedShowShortcuts
    val feedShowMedia: Boolean get() = feed.feedShowMedia
    val feedShowCalendar: Boolean get() = feed.feedShowCalendar
    val feedShowContacts: Boolean get() = feed.feedShowContacts
    val feedShowUsage: Boolean get() = feed.feedShowUsage
    val feedShowNotifications: Boolean get() = feed.feedShowNotifications
    val feedShortcutRows: Int get() = feed.feedShortcutRows
    val feedEdgeSide: FeedEdgeSide get() = feed.feedEdgeSide
    val feedEdgeAction: String get() = feed.feedEdgeAction
    val feedShortcutPanel: Boolean get() = feed.feedShortcutPanel
    val feedShortcutPages: Int get() = feed.feedShortcutPages
    val feedShortcutApps: Set<String> get() = feed.feedShortcutApps
    val feedShortcutAppPages: Set<String> get() = feed.feedShortcutAppPages
    val feedBgImage: String get() = feed.feedBgImage
    val feedPanelBgImage: String get() = feed.feedPanelBgImage
    val feedPanelBgBlur: Int get() = feed.feedPanelBgBlur
    val feedPanelShadeColor: String get() = feed.feedPanelShadeColor
    val themeMode: ThemeMode get() = appearance.themeMode
    val themeScheduleStart: Int get() = appearance.themeScheduleStart
    val themeScheduleEnd: Int get() = appearance.themeScheduleEnd
    val accentColor: AccentColor get() = appearance.accentColor
    val paletteSource: PaletteSourceMode get() = appearance.paletteSource
    val paletteSeed: String get() = appearance.paletteSeed
    val styleConfig: String get() = appearance.styleConfig
    val scenes: String get() = appearance.scenes
    val glassTone: com.supernova.launcher.ui.GlassTone get() = appearance.glassTone
    val glassBackdrop: com.supernova.launcher.ui.GlassBackdrop get() = appearance.glassBackdrop
    val glassThickness: Int get() = appearance.glassThickness
    val glassBlur: Int get() = appearance.glassBlur
    val glassDensity: Int get() = appearance.glassDensity
    val glassSpecular: Int get() = appearance.glassSpecular
    val glassFresnel: Int get() = appearance.glassFresnel
    val glassDispersion: Int get() = appearance.glassDispersion
    val glassLight: Int get() = appearance.glassLight
    val badges: Boolean get() = appearance.badges
    val badgeCounts: Boolean get() = appearance.badgeCounts
    val badgeStyle: String get() = appearance.badgeStyle
    val badgeApps: Set<String> get() = appearance.badgeApps
    val badgeColor: String get() = appearance.badgeColor
    val badgePosition: BadgePosition get() = appearance.badgePosition
    val badgeScale: Float get() = appearance.badgeScale
    val badgeTextColor: String get() = appearance.badgeTextColor
    val badgeCornerRadius: Int get() = appearance.badgeCornerRadius
    val badgeOutline: Boolean get() = appearance.badgeOutline
    val badgeOnCorner: Boolean get() = appearance.badgeOnCorner
    val popupNotifications: Boolean get() = appearance.popupNotifications
    val popupCardBg: Boolean get() = appearance.popupCardBg
    val popupGroupShortcuts: Boolean get() = appearance.popupGroupShortcuts
    val popupActionIcons: Boolean get() = appearance.popupActionIcons
    val popupStyle: PopupMenuStyle get() = appearance.popupStyle
    val popupItemsHome: String get() = appearance.popupItemsHome
    val popupItemsDrawer: String get() = appearance.popupItemsDrawer
    val seenPopupWidgetHint: Boolean get() = appearance.seenPopupWidgetHint
    val disableAnimations: Boolean get() = appearance.disableAnimations
    val animationSpeed: AnimationSpeed get() = appearance.animationSpeed
    val launchAnimation: LaunchAnimation get() = appearance.launchAnimation
    val unlockMotion: Boolean get() = appearance.unlockMotion
    val unlockBlurQuality: com.supernova.launcher.ui.UnlockBlurQuality get() = appearance.unlockBlurQuality
    val leftHanded: Boolean get() = appearance.leftHanded
    val hideStatusBar: Boolean get() = appearance.hideStatusBar
    val darkStatusIcons: StatusBarIcons get() = appearance.darkStatusIcons
    val transparentNav: Boolean get() = appearance.transparentNav
    val navBarButtons: NavBarButtons get() = appearance.navBarButtons
    val transparentStatus: Boolean get() = appearance.transparentStatus
    val lowSpec: Boolean get() = labs.lowSpec
    val lowRam: Boolean get() = labs.lowRam
    val widgetMemorySaver: Boolean get() = labs.widgetMemorySaver
    val iconCacheKb: Int get() = labs.iconCacheKb
    val vitalsCpu: Boolean get() = labs.vitalsCpu
    val vitalsRefreshSec: Int get() = labs.vitalsRefreshSec
    val labsEnabled: Boolean get() = labs.labsEnabled
    val labsShowComponent: Boolean get() = labs.labsShowComponent
    val labsExportPng: Boolean get() = labs.labsExportPng
    val labsBigGrid: Boolean get() = labs.labsBigGrid
}

@OptIn(ExperimentalSerializationApi::class)
object LauncherPrefsSerializer : KSerializer<LauncherPrefs> {

    private val subSerializers: List<KSerializer<*>> = listOf(
        DesktopPrefs.serializer(),
        DockPrefs.serializer(),
        DrawerPrefs.serializer(),
        FolderPrefs.serializer(),
        SearchPrefs.serializer(),
        FeedPrefs.serializer(),
        AppearancePrefs.serializer(),
        LabsPrefs.serializer()
    )

    private fun keysOf(serializer: KSerializer<*>): Set<String> =
        serializer.descriptor.let { d -> (0 until d.elementsCount).mapTo(HashSet(), d::getElementName) }

    private val desktopKeys = keysOf(DesktopPrefs.serializer())
    private val dockKeys = keysOf(DockPrefs.serializer())
    private val drawerKeys = keysOf(DrawerPrefs.serializer())
    private val folderKeys = keysOf(FolderPrefs.serializer())
    private val searchKeys = keysOf(SearchPrefs.serializer())
    private val feedKeys = keysOf(FeedPrefs.serializer())
    private val appearanceKeys = keysOf(AppearancePrefs.serializer())
    private val labsKeys = keysOf(LabsPrefs.serializer())

    override val descriptor: SerialDescriptor =
        buildClassSerialDescriptor("com.supernova.launcher.data.LauncherPrefs") {
            for (sub in subSerializers) {
                val d = sub.descriptor
                for (i in 0 until d.elementsCount) {
                    element(d.getElementName(i), d.getElementDescriptor(i), isOptional = true)
                }
            }
        }

    override fun serialize(encoder: Encoder, value: LauncherPrefs) {
        val jsonEncoder = encoder as? JsonEncoder
            ?: error("LauncherPrefsSerializer requires JsonEncoder; DataStore uses PrefStoreFormat")
        val json = jsonEncoder.json
        val merged = LinkedHashMap<String, JsonElement>(descriptor.elementsCount)
        merged.putAll(json.encodeToJsonElement(DesktopPrefs.serializer(), value.desktop).jsonObject)
        merged.putAll(json.encodeToJsonElement(DockPrefs.serializer(), value.dock).jsonObject)
        merged.putAll(json.encodeToJsonElement(DrawerPrefs.serializer(), value.drawer).jsonObject)
        merged.putAll(json.encodeToJsonElement(FolderPrefs.serializer(), value.folder).jsonObject)
        merged.putAll(json.encodeToJsonElement(SearchPrefs.serializer(), value.search).jsonObject)
        merged.putAll(json.encodeToJsonElement(FeedPrefs.serializer(), value.feed).jsonObject)
        merged.putAll(json.encodeToJsonElement(AppearancePrefs.serializer(), value.appearance).jsonObject)
        merged.putAll(json.encodeToJsonElement(LabsPrefs.serializer(), value.labs).jsonObject)
        jsonEncoder.encodeJsonElement(JsonObject(merged))
    }

    override fun deserialize(decoder: Decoder): LauncherPrefs {
        val jsonDecoder = decoder as? JsonDecoder
            ?: error("LauncherPrefsSerializer requires JsonDecoder; DataStore uses PrefStoreFormat")
        val json = jsonDecoder.json
        val root = jsonDecoder.decodeJsonElement().jsonObject
        fun <T> decode(serializer: KSerializer<T>, keys: Set<String>): T =
            json.decodeFromJsonElement(serializer, JsonObject(root.filterKeys { it in keys }))
        return LauncherPrefs(
            desktop = decode(DesktopPrefs.serializer(), desktopKeys),
            dock = decode(DockPrefs.serializer(), dockKeys),
            drawer = decode(DrawerPrefs.serializer(), drawerKeys),
            folder = decode(FolderPrefs.serializer(), folderKeys),
            search = decode(SearchPrefs.serializer(), searchKeys),
            feed = decode(FeedPrefs.serializer(), feedKeys),
            appearance = decode(AppearancePrefs.serializer(), appearanceKeys),
            labs = decode(LabsPrefs.serializer(), labsKeys)
        )
    }
}
