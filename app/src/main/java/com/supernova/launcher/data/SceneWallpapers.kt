@file:Suppress("MagicNumber", "MaxLineLength", "ReturnCount", "TooManyFunctions")

package com.supernova.launcher.data

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.min

object SceneWallpapers {
    const val AUTOMATION_BASELINE_SLOT = "__automation_baseline__"
    const val SCENE_APPLIED_SLOT = "__scene_applied__"
    const val SCENE_TRIAL_SLOT = "__scene_trial__"
    const val SCENE_TRIAL_APPLIED_SLOT = "__scene_trial_applied__"
    const val SCENE_END_UNDO_SLOT = "__scene_end_undo__"
    private const val MAX_SOURCE_BYTES = 64L * 1024L * 1024L
    private const val MAX_BASE64_CHARS = (MAX_SOURCE_BYTES * 4L / 3L).toInt() + 8
    private const val JPEG_QUALITY = 92
    private const val STORED_FINGERPRINT_SAMPLE_TARGET = WallpaperFingerprint.SIZE * 4

    data class Captured(val name: String, val fingerprint: String?)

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

    fun capture(context: Context, id: String): String? =
        captureWallpaper(context, id, fingerprint = false)?.name

    fun captureWithFingerprint(context: Context, id: String): Captured? =
        captureWallpaper(context, id, fingerprint = true)

    private fun captureWallpaper(context: Context, id: String, fingerprint: Boolean): Captured? =
        runCatching {
            val manager = WallpaperManager.getInstance(context)
            val drawable = manager.drawable ?: return@runCatching null
            val name = safeName("$id.jpg") ?: return@runCatching null
            val bytes = encodeCurrent(context, drawable) ?: return@runCatching null
            val print = if (fingerprint) fingerprintOf(drawable) else null
            File(dir(context), name).outputStream().use { it.write(bytes) }
            Captured(name, print)
        }.getOrNull()

    private fun encodeCurrent(context: Context, drawable: Drawable): ByteArray? {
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
            return out.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    private fun fingerprintOf(drawable: Drawable): String? = runCatching {
        val size = WallpaperFingerprint.SIZE
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        try {
            drawable.setBounds(0, 0, size, size)
            drawable.draw(Canvas(bitmap))
            val pixels = IntArray(size * size)
            bitmap.getPixels(pixels, 0, size, 0, 0, size, size)
            WallpaperFingerprint.encode(pixels)
        } finally {
            bitmap.recycle()
        }
    }.getOrNull()

    // Cheap downscaled hash of the live wallpaper. WallpaperManager.drawable
    // still decodes the wallpaper, but only an 8x8 bitmap is drawn and no JPEG
    // is encoded.
    fun currentFingerprint(context: Context): String? = runCatching {
        val drawable = WallpaperManager.getInstance(context).drawable ?: return@runCatching null
        fingerprintOf(drawable)
    }.getOrNull()

    // Fingerprint for an old snapshot's stored JPEG, decoded at a small
    // sampled size so legacy snapshots need no full-size bitmap either.
    fun storedFingerprint(context: Context, name: String?): String? = runCatching {
        val source = file(context, name)?.takeIf { it.isFile && it.length() > 0 }
            ?: return@runCatching null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= STORED_FINGERPRINT_SAMPLE_TARGET &&
            bounds.outHeight / (sample * 2) >= STORED_FINGERPRINT_SAMPLE_TARGET
        ) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeFile(source.path, options) ?: return@runCatching null
        try {
            val scaled = Bitmap.createScaledBitmap(
                decoded, WallpaperFingerprint.SIZE, WallpaperFingerprint.SIZE, true
            )
            try {
                val pixels = IntArray(WallpaperFingerprint.SIZE * WallpaperFingerprint.SIZE)
                scaled.getPixels(
                    pixels, 0, WallpaperFingerprint.SIZE, 0, 0,
                    WallpaperFingerprint.SIZE, WallpaperFingerprint.SIZE
                )
                WallpaperFingerprint.encode(pixels)
            } finally {
                if (scaled !== decoded) scaled.recycle()
            }
        } finally {
            decoded.recycle()
        }
    }.getOrNull()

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
