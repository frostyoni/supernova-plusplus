@file:Suppress("MagicNumber", "MaxLineLength", "ReturnCount", "TooManyFunctions")

package com.supernova.launcher.data

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.min

object SceneWallpapers {
    const val AUTOMATION_BASELINE_SLOT = "__automation_baseline__"
    const val SCENE_APPLIED_SLOT = "__scene_applied__"
    const val SCENE_TRIAL_SLOT = "__scene_trial__"
    const val SCENE_TRIAL_APPLIED_SLOT = "__scene_trial_applied__"
    private const val MAX_SOURCE_BYTES = 64L * 1024L * 1024L
    private const val MAX_BASE64_CHARS = (MAX_SOURCE_BYTES * 4L / 3L).toInt() + 8
    private const val JPEG_QUALITY = 92

    private fun dir(context: Context): File = File(context.filesDir, "scene_wallpapers").apply { mkdirs() }

    private fun safeName(name: String?): String? {
        if (name.isNullOrBlank() || name == "." || name == "..") return null
        if (name.contains('/') || name.contains('\\')) return null
        val base = File(name).name
        if (base != name) return null
        if (!base.endsWith(".jpg", ignoreCase = true)) return null
        return base
    }

    private fun file(context: Context, name: String?): File? {
        val safe = safeName(name) ?: return null
        return File(dir(context), safe)
    }

    fun capture(context: Context, id: String): String? = runCatching {
        val bytes = captureBytes(context) ?: return@runCatching null
        val name = safeName("$id.jpg") ?: return@runCatching null
        File(dir(context), name).outputStream().use { it.write(bytes) }
        name
    }.getOrNull()

    // The current wallpaper encoded the same way capture() stores shots.
    private fun captureBytes(context: Context): ByteArray? = runCatching {
        val manager = WallpaperManager.getInstance(context)
        val drawable = manager.drawable ?: return@runCatching null
        val sourceWidth = drawable.intrinsicWidth.takeIf { it > 0 } ?: 1080
        val sourceHeight = drawable.intrinsicHeight.takeIf { it > 0 } ?: 2400
        val metrics = context.resources.displayMetrics
        val maxWidth = (metrics.widthPixels.takeIf { it > 0 } ?: 1080) * 2
        val maxHeight = (metrics.heightPixels.takeIf { it > 0 } ?: 2400) * 2
        val scale = min(1f, min(maxWidth.toFloat() / sourceWidth, maxHeight.toFloat() / sourceHeight))
        val width = (sourceWidth * scale).toInt().coerceAtLeast(1)
        val height = (sourceHeight * scale).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            drawable.setBounds(0, 0, width, height)
            drawable.draw(Canvas(bitmap))
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            out.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }.getOrNull()

    fun same(context: Context, first: String?, second: String?): Boolean {
        if (first.isNullOrBlank() || second.isNullOrBlank()) return false
        if (first == second) return true
        val a = file(context, first)?.takeIf { it.isFile && it.length() > 0 } ?: return false
        val b = file(context, second)?.takeIf { it.isFile && it.length() > 0 } ?: return false
        return runCatching { a.readBytes().contentEquals(b.readBytes()) }.getOrDefault(false)
    }

    fun matchesCurrent(context: Context, name: String?): Boolean {
        val stored = file(context, name)?.takeIf { it.isFile && it.length() > 0 } ?: return false
        val current = captureBytes(context) ?: return false
        return runCatching { stored.readBytes().contentEquals(current) }.getOrDefault(false)
    }

    fun apply(context: Context, name: String?): Boolean {
        val source = file(context, name)?.takeIf { it.isFile && it.length() > 0 } ?: return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
        val metrics = context.resources.displayMetrics
        val maxWidth = (metrics.widthPixels.takeIf { it > 0 } ?: 1080) * 2
        val maxHeight = (metrics.heightPixels.takeIf { it > 0 } ?: 2400) * 2
        var sample = 1
        while (bounds.outWidth / sample > maxWidth || bounds.outHeight / sample > maxHeight) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = BitmapFactory.decodeFile(source.path, options) ?: return false
        return try {
            runCatching { WallpaperManager.getInstance(context).setBitmap(bitmap) }.isSuccess
        } finally {
            bitmap.recycle()
        }
    }

    fun delete(context: Context, name: String?) {
        file(context, name)?.delete()
    }

    fun export(context: Context, names: Iterable<String?>): Map<String, String> = buildMap {
        names.filterNotNull().distinct().forEach { name ->
            val source = file(context, name)?.takeIf { it.isFile } ?: return@forEach
            if (source.length() !in 1..MAX_SOURCE_BYTES) return@forEach
            put(name, Base64.encodeToString(source.readBytes(), Base64.NO_WRAP))
        }
    }

    fun restore(context: Context, encoded: Map<String, String>?) {
        encoded?.forEach { (name, data) ->
            val target = file(context, name) ?: return@forEach
            if (data.length !in 1..MAX_BASE64_CHARS) return@forEach
            runCatching {
                target.writeBytes(Base64.decode(data, Base64.NO_WRAP))
            }
        }
    }
}
