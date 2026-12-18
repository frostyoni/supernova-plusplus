@file:Suppress("MagicNumber", "ReturnCount")

package com.supernova.launcher.data

import kotlin.math.abs

// Small perceptual fingerprint of the wallpaper: an 8x8 grid of 4-bit RGB
// channels. Downscaling averages away compression noise, so a wallpaper that
// is re-encoded by the system still matches the one captured from the same
// image. Compared as text so stored snapshots stay self-contained.
internal object WallpaperFingerprint {
    const val SIZE = 8
    private const val CHANNELS = 3
    private const val LENGTH = SIZE * SIZE * CHANNELS
    private const val MAX_TOTAL_DIFF = 48
    private const val HEX = "0123456789abcdef"

    fun encode(argb: IntArray): String? {
        if (argb.size < SIZE * SIZE) return null
        val chars = CharArray(LENGTH)
        var pos = 0
        for (i in 0 until SIZE * SIZE) {
            val pixel = argb[i]
            chars[pos++] = HEX[((pixel shr 16) and 0xFF).toNibble()]
            chars[pos++] = HEX[((pixel shr 8) and 0xFF).toNibble()]
            chars[pos++] = HEX[(pixel and 0xFF).toNibble()]
        }
        return String(chars)
    }

    fun matches(first: String?, second: String?): Boolean {
        if (first.isNullOrBlank() || second.isNullOrBlank()) return false
        if (first == second) return true
        if (first.length != LENGTH || second.length != LENGTH) return false
        var total = 0
        for (i in 0 until LENGTH) {
            val a = nibble(first[i]) ?: return false
            val b = nibble(second[i]) ?: return false
            total += abs(a - b)
            if (total > MAX_TOTAL_DIFF) return false
        }
        return true
    }

    private fun Int.toNibble(): Int = (this * 15 + 127) / 255

    private fun nibble(c: Char): Int? = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> null
    }
}
