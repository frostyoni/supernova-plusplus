package com.supernova.launcher.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ScenesTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun sceneLayoutDoesNotCarryOtherScenesOrTheirFiles() {
        val raw = """
            {
              "exportedAtEpochMs": 1,
              "model": {},
              "prefs": {"scenes": "nested", "gridRows": 5},
              "sceneWallpapers": {"a.jpg": "wallpaper"},
              "sceneLayouts": {"a": "layout"}
            }
        """.trimIndent()

        val cleaned = json.parseToJsonElement(Scenes.stripSceneState(raw)).jsonObject
        val prefs = cleaned["prefs"]!!.jsonObject

        assertEquals("", prefs["scenes"]!!.jsonPrimitive.content)
        assertFalse(cleaned.containsKey("sceneWallpapers"))
        assertFalse(cleaned.containsKey("sceneLayouts"))
    }

    @Test
    fun fullLayoutScenesDoNotKeepADuplicateSettingsMap() {
        val values = mapOf("gridRows" to JsonPrimitive(5))
        val inline = Scene(id = "a", name = "A", values = values, layout = """{"model":{}}""")
        val file = Scene(id = "b", name = "B", values = values, layoutId = "b")

        val cleaned = Scenes.cleanAll(listOf(inline, file))

        assertEquals(emptyMap<String, kotlinx.serialization.json.JsonElement>(), cleaned[0].values)
        assertEquals(emptyMap<String, kotlinx.serialization.json.JsonElement>(), cleaned[1].values)
    }

    @Test
    fun settingsOnlyScenesKeepTheirValues() {
        val values = mapOf("gridRows" to JsonPrimitive(5))
        val scene = Scene(id = "a", name = "A", values = values)

        assertEquals(values, Scenes.cleanAll(listOf(scene)).single().values)
    }

    @Test
    fun malformedScenesAreReportedWithoutThrowing() {
        val result = Scenes.decodeResult("""not json""")

        assertEquals(true, result.isFailure)
        assertEquals(emptyList<Scene>(), Scenes.decodeResult("").getOrThrow())
    }

    @Test
    fun sceneAutomationFieldsSurviveRoundTrip() {
        val scene = Scene(
            id = "car", name = "Car", priority = 100,
            conditions = listOf(
                ContextCondition(
                    ContextTrigger.BLUETOOTH_AUDIO,
                    deviceAddress = "AA:BB:CC:DD:EE:01",
                    entryDelayMs = 5_000,
                    exitDelayMs = 15_000
                )
            ),
            deactivateOn = listOf(ContextCondition(ContextTrigger.CHARGING_FULL)),
            expiresAfterMinutes = 120,
            minDurationMinutes = 2,
            activateMacroId = "macro-1",
            deactivateMacroId = "macro-2"
        )
        val decoded = Scenes.decode(Scenes.encode(listOf(scene))).single()
        assertEquals(scene, decoded)
        assertEquals(100, decoded.priority)
        assertEquals(5_000L, decoded.conditions.single().entryDelayMs)
        assertEquals(120, decoded.expiresAfterMinutes)
        assertEquals("macro-1", decoded.activateMacroId)
    }

    @Test
    fun sceneApplyAnimationAndCustomTransitionSurviveRoundTrip() {
        val spec = CustomTransition.encode(TransitionPresets.flip)
        val scene = Scene(
            id = "cinema",
            name = "Cinema",
            transition = spec,
            applyAnimation = SceneApplyAnimation.FLIP_HORIZONTAL
        )

        val decoded = Scenes.decode(Scenes.encode(listOf(scene))).single()

        assertEquals(SceneApplyAnimation.FLIP_HORIZONTAL, decoded.applyAnimation)
        assertEquals(spec, decoded.transition)
        assertEquals(SceneApplyAnimation.AUTO, Scene(id = "old", name = "Old").applyAnimation)
    }

    @Test
    fun sceneCaptureCarriesShortcutPanelPagesAndAssignments() {
        val key = "0/com.a/com.a.Main"
        val prefs = LauncherPrefs().withFeed {
            copy(
                feedShortcutPanel = true,
                feedShortcutPages = 3,
                feedShortcutApps = setOf(key),
                feedShortcutAppPages = setOf("1|$key")
            )
        }
        val values = Scenes.capture(prefs)

        assertEquals(3, values["feedShortcutPages"]?.jsonPrimitive?.content?.toInt())
        assertEquals(
            listOf("1|$key"),
            values["feedShortcutAppPages"]?.jsonArray?.map { it.jsonPrimitive.content }
        )
    }

    @Test
    fun sceneWithAFileBackedLayoutKeepsItsReference() {
        val scene = Scene(
            id = "work",
            name = "Work",
            layout = null,
            layoutId = "work",
            wallpaper = "work.jpg"
        )

        val decoded = Scenes.decode(Scenes.encode(listOf(scene))).single()

        assertEquals("work", decoded.layoutId)
        assertNull(decoded.layout)
        assertEquals("work.jpg", decoded.wallpaper)
    }
}
