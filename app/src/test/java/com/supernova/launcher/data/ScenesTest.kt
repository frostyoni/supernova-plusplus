package com.supernova.launcher.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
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
