package com.supernova.launcher.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

@Serializable
enum class ChargingCondition { CHARGING, FULL, NOT_CHARGING }

@Serializable
data class Scene(
    val id: String,
    val name: String,
    val values: Map<String, JsonElement> = emptyMap(),
    val layout: String? = null,
    val layoutId: String? = null,
    val wallpaper: String? = null,
    // Optional custom transition JSON applied with the scene (local pin).
    val transition: String? = null,
    // How the home moves during a scene change. CUSTOM uses transition.
    val applyAnimation: SceneApplyAnimation = SceneApplyAnimation.AUTO,
    // Optional custom motion JSON specs bundled with the scene.
    val drawerMotion: String? = null,
    val folderOpenMotion: String? = null,
    val folderMotion: String? = null,
    val unlockMotionSpec: String? = null,
    // Folder open animation and offset names, captured with the scene.
    val folderOpenAnimation: String? = null,
    val folderOpenOffset: String? = null,
    // Custom global animation speed percent, captured with the scene.
    val animationSpeedPercent: Int? = null,
    // Optional SavedTheme id applied with the scene.
    val themeId: String? = null,
    val triggerMinute: Int? = null,
    val days: Set<Int> = emptySet(),
    val charging: ChargingCondition? = null,
    val calendarKeyword: String? = null,
    // Automatic arbitration: explicit priority, extra activation conditions
    // (AND with the legacy schedule/charging/calendar fields above),
    // deactivation conditions (any match ends it), expiry / minimum hold in
    // minutes, and optional macros run on activation/deactivation.
    val priority: Int = 0,
    // Flat lists stay for compatibility and simple edits; the optional trees
    // hold grouped AND/OR/NOT logic when the user builds one.
    val conditions: List<ContextCondition> = emptyList(),
    val deactivateOn: List<ContextCondition> = emptyList(),
    val activationTree: ConditionNode? = null,
    val deactivationTree: ConditionNode? = null,
    val expiresAfterMinutes: Int? = null,
    val minDurationMinutes: Int? = null,
    val activateMacroId: String? = null,
    val deactivateMacroId: String? = null,
    val updatedAt: Long = 0L
)

object Scenes {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val excluded = setOf(
        "scenes", "gridRows", "gridCols", "subgrid", "dockCount", "dockPages",
        "desktopPaddingH", "dockPaddingH", "dockPaddingV", "drawerGroups", "hiddenApps",
        "searchBarWidgetId", "searchBarWidgetProvider", "lowSpec", "lowRam",
        "widgetMemorySaver", "iconCacheKb", "vitalsCpu", "vitalsRefreshSec",
        "seenPopupWidgetHint", "onboardingDone", "homePromptShown", "labsEnabled",
        "labsShowComponent", "labsExportPng", "labsBigGrid", "iconPack", "labelFont"
    )

    fun decodeResult(raw: String): Result<List<Scene>> =
        if (raw.isBlank()) Result.success(emptyList()) else runCatching {
            json.decodeFromString<List<Scene>>(raw)
        }

    fun decode(raw: String): List<Scene> = decodeResult(raw).getOrDefault(emptyList())

    fun encode(scenes: List<Scene>): String = json.encodeToString(scenes)

    fun capture(prefs: LauncherPrefs): Map<String, JsonElement> {
        val root = json.encodeToJsonElement(LauncherPrefs.serializer(), prefs).jsonObject
        return root.filterKeys(::captured)
    }

    fun apply(prefs: LauncherPrefs, scene: Scene): LauncherPrefs {
        val root = json.encodeToJsonElement(LauncherPrefs.serializer(), prefs).jsonObject
        val merged = buildJsonObject {
            root.forEach { (key, value) -> put(key, value) }
            scene.values.forEach { (key, value) ->
                if (key != "scenes" && Pref.forField(key) != null) put(key, value)
            }
        }
        return json.decodeFromJsonElement(LauncherPrefs.serializer(), merged)
    }

    fun stripSceneState(raw: String): String = runCatching {
        val root = json.parseToJsonElement(raw).jsonObject
        val prefs = root["prefs"]?.jsonObject ?: return@runCatching raw
        val nextPrefs = buildJsonObject {
            prefs.forEach { (key, value) -> put(key, value) }
            put("scenes", kotlinx.serialization.json.JsonPrimitive(""))
        }
        val next = buildJsonObject {
            root.forEach { (key, value) ->
                if (key != "sceneWallpapers" && key != "sceneLayouts") put(key, value)
            }
            put("prefs", nextPrefs)
        }
        json.encodeToString(JsonObject.serializer(), next)
    }.getOrDefault(raw)

    fun cleanAll(scenes: List<Scene>): List<Scene> = scenes.map { scene ->
        val layout = scene.layout?.let(::stripSceneState)
        val full = layout != null || scene.layoutId != null
        scene.copy(
            layout = layout,
            values = if (full) emptyMap() else scene.values
        )
    }

    fun withCurrentScenes(raw: String, current: String): String = runCatching {
        val root = json.parseToJsonElement(raw).jsonObject
        val prefs = root["prefs"]?.jsonObject ?: return@runCatching raw
        val nextPrefs = buildJsonObject {
            prefs.forEach { (key, value) -> put(key, value) }
            put("scenes", kotlinx.serialization.json.JsonPrimitive(current))
        }
        val next = buildJsonObject {
            root.forEach { (key, value) -> put(key, value) }
            put("prefs", nextPrefs)
        }
        json.encodeToString(JsonObject.serializer(), next)
    }.getOrDefault(raw)

    fun matches(prefs: LauncherPrefs, scene: Scene): Boolean {
        val root = json.encodeToJsonElement(LauncherPrefs.serializer(), prefs).jsonObject
        return scene.values.all { (key, value) -> root[key] == value }
    }

    private fun captured(field: String): Boolean =
        field !in excluded && !field.endsWith("Action") && !field.contains("Gesture") &&
            !field.startsWith("private") && !field.startsWith("first") && !field.startsWith("custom") &&
            !field.startsWith("widget") && !field.startsWith("folder") && !field.startsWith("vitals") &&
            !field.startsWith("labs") && !field.startsWith("seen") && !field.startsWith("onboarding") &&
            !field.startsWith("homePrompt")
}
