package com.supernova.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperFingerprintTest {

    private fun pixels(offset: Int): IntArray = IntArray(WallpaperFingerprint.SIZE * WallpaperFingerprint.SIZE) { i ->
        val r = (i * 37 + offset) and 0xFF
        val g = (i * 71 + offset * 2) and 0xFF
        val b = (i * 113 + offset * 3) and 0xFF
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    @Test
    fun recompressionNoiseStillMatchesTheSameWallpaper() {
        val base = pixels(0)
        // Shift channels across quantisation boundaries as a lossy re-encode can.
        val shifted = IntArray(base.size) { i ->
            val p = base[i]
            val r = ((p shr 16) and 0xFF).let { (it + 3).coerceAtMost(255) }
            val g = ((p shr 8) and 0xFF).let { (it - 3).coerceAtLeast(0) }
            val b = (p and 0xFF).let { (it + 3).coerceAtMost(255) }
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val first = WallpaperFingerprint.encode(base)
        val second = WallpaperFingerprint.encode(shifted)
        assertTrue(first != null)
        assertTrue(second != null)
        assertNotEquals(first, second)
        assertTrue(WallpaperFingerprint.matches(first, second))
    }

    @Test
    fun differentWallpapersDoNotMatch() {
        val first = WallpaperFingerprint.encode(pixels(0))
        val second = WallpaperFingerprint.encode(pixels(40))
        assertFalse(WallpaperFingerprint.matches(first, second))
        assertFalse(
            WallpaperFingerprint.matches(
                WallpaperFingerprint.encode(pixels(0)),
                WallpaperFingerprint.encode(pixels(90))
            )
        )
    }

    @Test
    fun malformedOrMissingFingerprintsNeverMatch() {
        val valid = WallpaperFingerprint.encode(pixels(0))
        assertNull(WallpaperFingerprint.encode(IntArray(3)))
        assertFalse(WallpaperFingerprint.matches(null, valid))
        assertFalse(WallpaperFingerprint.matches(valid, ""))
        assertFalse(WallpaperFingerprint.matches(valid, "short"))
        assertFalse(WallpaperFingerprint.matches(valid, "z".repeat(valid!!.length)))
        assertEquals(valid, WallpaperFingerprint.encode(pixels(0)))
    }
}
