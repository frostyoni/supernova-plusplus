package com.supernova.launcher.data

import android.content.Context
import java.io.File

object SceneLayoutStore {
    private const val MAX_LAYOUT_BYTES = 8L * 1024L * 1024L
    private const val MAX_BASE64_CHARS = (MAX_LAYOUT_BYTES * 4L / 3L).toInt() + 8

    private fun dir(context: Context): File = File(context.filesDir, "scene_layouts").apply { mkdirs() }

    @Suppress("ReturnCount")
    private fun safeId(id: String?): String? {
        if (id.isNullOrBlank() || id == "." || id == "..") return null
        if (id.contains('/') || id.contains('\\')) return null
        if (File(id).name != id) return null
        return id
    }

    private fun file(context: Context, id: String?): File? =
        safeId(id)?.let { File(dir(context), it) }

    fun write(context: Context, id: String, layout: String): Boolean = runCatching {
        val target = file(context, id) ?: return@runCatching false
        val bytes = layout.toByteArray(Charsets.UTF_8)
        if (bytes.isEmpty() || bytes.size > MAX_LAYOUT_BYTES) return@runCatching false
        val partial = File(target.parentFile, "${target.name}.part")
        partial.writeBytes(bytes)
        if (!partial.renameTo(target)) {
            partial.delete()
            return@runCatching false
        }
        true
    }.getOrDefault(false)

    fun read(context: Context, id: String?): String? = runCatching {
        val source = file(context, id)?.takeIf { it.isFile } ?: return@runCatching null
        if (source.length() !in 1..MAX_LAYOUT_BYTES) return@runCatching null
        source.readText()
    }.getOrNull()

    fun delete(context: Context, id: String?) {
        file(context, id)?.delete()
    }

    fun export(context: Context, ids: Iterable<String?>): Map<String, String> = buildMap {
        ids.filterNotNull().distinct().forEach { id ->
            val source = file(context, id)?.takeIf { it.isFile } ?: return@forEach
            if (source.length() !in 1..MAX_LAYOUT_BYTES) return@forEach
            put(id, source.readText())
        }
    }

    fun restore(context: Context, layouts: Map<String, String>?) {
        layouts?.forEach { (id, layout) ->
            if (layout.length !in 1..MAX_BASE64_CHARS) return@forEach
            write(context, id, layout)
        }
    }
}
