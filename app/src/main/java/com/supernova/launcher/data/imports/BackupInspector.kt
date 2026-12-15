package com.supernova.launcher.data.imports

import com.supernova.launcher.data.BackupPayload
import com.supernova.launcher.data.LauncherPrefs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Read-only compatibility check for a Supernova backup before it is
// restored: which top-level/pref fields this build understands, which it
// would silently ignore (written by a newer build or another launcher), and
// how many recognized settings it carries.
object BackupInspector {

    data class Report(
        val version: Int,
        val unknownTopLevel: List<String>,
        val unknownPrefs: List<String>,
        val recognizedTopLevel: Int,
        val recognizedPrefs: Int
    ) {
        val clean: Boolean get() = unknownTopLevel.isEmpty() && unknownPrefs.isEmpty()
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private fun names(descriptor: kotlinx.serialization.descriptors.SerialDescriptor): Set<String> =
        (0 until descriptor.elementsCount).mapTo(HashSet()) { descriptor.getElementName(it) }

    private val knownTop: Set<String> by lazy { names(BackupPayload.serializer().descriptor) }
    private val knownPrefs: Set<String> by lazy { names(LauncherPrefs.serializer().descriptor) }

    fun inspect(raw: String): Report? = runCatching {
        val root = json.parseToJsonElement(raw).jsonObject
        val version = root["version"]?.jsonPrimitive?.content?.toIntOrNull() ?: 1
        val prefs: JsonObject? = root["prefs"]?.let { runCatching { it.jsonObject }.getOrNull() }
        val unknownTop = root.keys.filter { it !in knownTop }.sorted()
        val unknownPrefs = prefs?.keys?.filter { it !in knownPrefs }?.sorted().orEmpty()
        Report(
            version = version,
            unknownTopLevel = unknownTop,
            unknownPrefs = unknownPrefs,
            recognizedTopLevel = root.keys.count { it in knownTop },
            recognizedPrefs = prefs?.keys?.count { it in knownPrefs } ?: 0
        )
    }.getOrNull()
}
