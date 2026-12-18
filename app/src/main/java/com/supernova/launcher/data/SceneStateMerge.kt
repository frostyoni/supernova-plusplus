package com.supernova.launcher.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject

// Three-way merge used when an automatic scene (or Test preview) ends.
// `baseline` is the state before the scene was applied, `applied` is what the
// scene put on screen, and `current` is what is on screen now. Only values the
// scene actually changed are taken from the baseline; anything edited while
// the scene was active stays as the user left it.
object SceneStateMerge {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun merge(
        baseline: SceneStateSnapshot,
        applied: SceneStateSnapshot?,
        current: SceneStateSnapshot,
        liveScenes: String = current.prefs.scenes,
        restoreWallpaper: Boolean = false
    ): SceneStateSnapshot {
        if (applied == null) {
            // Never fall back to overwriting the current home with the
            // baseline; without the applied snapshot there is no safe merge.
            return current.copy(
                prefs = current.prefs.withAppearance { copy(scenes = liveScenes) }
            )
        }
        return baseline.copy(
            model = mergeModel(baseline.model, applied.model, current.model),
            prefs = mergePrefs(baseline.prefs, applied.prefs, current.prefs, liveScenes),
            customFontBase64 = pick(baseline.customFontBase64, applied.customFontBase64, current.customFontBase64),
            customTransition = pick(baseline.customTransition, applied.customTransition, current.customTransition),
            drawerMotion = pick(baseline.drawerMotion, applied.drawerMotion, current.drawerMotion),
            folderOpenMotion = pick(baseline.folderOpenMotion, applied.folderOpenMotion, current.folderOpenMotion),
            folderMotion = pick(baseline.folderMotion, applied.folderMotion, current.folderMotion),
            unlockMotionSpec = pick(baseline.unlockMotionSpec, applied.unlockMotionSpec, current.unlockMotionSpec),
            folderOpenAnimation = pick(
                baseline.folderOpenAnimation, applied.folderOpenAnimation, current.folderOpenAnimation
            ),
            folderOpenOffset = pick(baseline.folderOpenOffset, applied.folderOpenOffset, current.folderOpenOffset),
            animationSpeedPercent = pick(
                baseline.animationSpeedPercent, applied.animationSpeedPercent, current.animationSpeedPercent
            ),
            // Wallpaper needs a fingerprint comparison, so callers decide:
            // only pass true when the scene changed it and the user has not
            // changed it since.
            wallpaper = baseline.wallpaper.takeIf { restoreWallpaper },
            wallpaperFingerprint = baseline.wallpaperFingerprint.takeIf { restoreWallpaper }
        )
    }

    fun mergePrefs(
        baseline: LauncherPrefs,
        applied: LauncherPrefs,
        current: LauncherPrefs,
        liveScenes: String = current.scenes
    ): LauncherPrefs {
        val b = json.encodeToJsonElement(LauncherPrefs.serializer(), baseline).jsonObject
        val a = json.encodeToJsonElement(LauncherPrefs.serializer(), applied).jsonObject
        val c = json.encodeToJsonElement(LauncherPrefs.serializer(), current).jsonObject
        val keys = LinkedHashSet<String>().apply {
            addAll(b.keys)
            addAll(a.keys)
            addAll(c.keys)
        }
        val merged = buildJsonObject {
            for (key in keys) {
                if (key == "scenes") {
                    put(key, c[key] ?: JsonNull)
                    continue
                }
                val bv = b[key] ?: JsonNull
                val av = a[key] ?: JsonNull
                val cv = c[key] ?: JsonNull
                put(key, pick(bv, av, cv))
            }
        }
        val decoded = json.decodeFromJsonElement(LauncherPrefs.serializer(), merged)
        return decoded.withAppearance { copy(scenes = liveScenes) }
    }

    fun mergeModel(
        baseline: LauncherModel,
        applied: LauncherModel,
        current: LauncherModel
    ): LauncherModel {
        val pageCount = pick(baseline.pageCount, applied.pageCount, current.pageCount).coerceAtLeast(1)
        val defaultPage = pick(baseline.defaultPage, applied.defaultPage, current.defaultPage)
            .coerceIn(0, pageCount - 1)
        return current.copy(
            version = maxOf(current.version, baseline.version, applied.version),
            items = mergeKeyed(baseline.items, applied.items, current.items) { it.id },
            pageCount = pageCount,
            defaultPage = defaultPage,
            swipeHiddenPages = pick(
                baseline.swipeHiddenPages, applied.swipeHiddenPages, current.swipeHiddenPages
            ),
            appOverrides = mergeMap(baseline.appOverrides, applied.appOverrides, current.appOverrides),
            feedCards = mergeKeyed(baseline.feedCards, applied.feedCards, current.feedCards) { it.id },
            feedOrder = pick(baseline.feedOrder, applied.feedOrder, current.feedOrder)
        )
    }

    private fun <T> pick(baseline: T, applied: T, current: T): T = when {
        applied == baseline -> current
        current == applied -> baseline
        else -> current
    }

    private fun <T> mergeKeyed(
        baseline: List<T>,
        applied: List<T>,
        current: List<T>,
        key: (T) -> String
    ): List<T> {
        val bMap = baseline.associateBy(key)
        val aMap = applied.associateBy(key)
        val currentIds = current.mapTo(HashSet(), key)
        val out = ArrayList<T>(current.size + baseline.size)
        for (item in current) {
            val id = key(item)
            val b = bMap[id]
            val a = aMap[id]
            val chosen: T? = when {
                a == b -> item
                item == a -> b
                else -> item
            }
            if (chosen != null) out.add(chosen)
        }
        // Items the scene removed, unchanged since, come back in their
        // baseline-relative position.
        baseline.forEachIndexed { index, item ->
            val id = key(item)
            if (id in currentIds) return@forEachIndexed
            if (aMap[id] != null) return@forEachIndexed
            val after = baseline.drop(index + 1).firstOrNull { neighbour ->
                out.any { key(it) == key(neighbour) }
            }
            val before = baseline.take(index).asReversed().firstOrNull { neighbour ->
                out.any { key(it) == key(neighbour) }
            }
            val at = when {
                after != null -> out.indexOfFirst { key(it) == key(after) }
                before != null -> out.indexOfFirst { key(it) == key(before) } + 1
                else -> out.size
            }.coerceIn(0, out.size)
            out.add(at, item)
        }
        return out
    }

    private fun <T : Any> mergeMap(
        baseline: Map<String, T>,
        applied: Map<String, T>,
        current: Map<String, T>
    ): Map<String, T> {
        val keys = LinkedHashSet<String>().apply {
            addAll(current.keys)
            addAll(baseline.keys)
            addAll(applied.keys)
        }
        val out = LinkedHashMap<String, T>()
        for (key in keys) {
            val b = baseline[key]
            val a = applied[key]
            val c = current[key]
            val chosen = when {
                a == b -> c
                c == a -> b
                else -> c
            }
            if (chosen != null) out[key] = chosen
        }
        return out
    }
}
