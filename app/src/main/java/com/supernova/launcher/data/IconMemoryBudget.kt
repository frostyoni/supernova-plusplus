package com.supernova.launcher.data

// How much of the active icon cache stays warm as memory pressure rises.
//
// The icon cache is sized for an active launcher (Labs can also set it), but
// a launcher process lives on in the background. Keeping the whole active
// drawer's icons resident there is the largest controllable part of its PSS.
// Trimming drops the cold tail oldest-first and AppCatalog never drops its
// pinned key set (dock, current page, current±1, folder members), so the
// home screen still draws from memory and the drawer refills from disk.
object IconMemoryBudget {

    // Mirrors android.content.ComponentCallbacks2's trim levels so the policy
    // is plain JVM-testable; the platform values are stable since API 14.
    const val RUNNING_MODERATE = 5
    const val RUNNING_LOW = 10
    const val RUNNING_CRITICAL = 15
    const val UI_HIDDEN = 20
    const val BACKGROUND = 40
    const val MODERATE = 60
    const val COMPLETE = 80

    private const val CRITICAL_DIVISOR = 2
    private const val HIDDEN_DIVISOR = 4
    private const val BACKGROUND_DIVISOR = 8
    private const val MIN_CRITICAL_KB = 4 * 1024
    private const val MIN_HIDDEN_KB = 2 * 1024
    private const val MIN_BACKGROUND_KB = 1024

    // Target cache size in KB for [trimLevel], or null when the level asks
    // for nothing (still fully interactive). 0 means pinned keys only.
    fun targetKb(capacityKb: Int, trimLevel: Int): Int? = when {
        trimLevel >= MODERATE -> 0
        trimLevel >= BACKGROUND -> capped(capacityKb, capacityKb / BACKGROUND_DIVISOR, MIN_BACKGROUND_KB)
        trimLevel >= UI_HIDDEN -> capped(capacityKb, capacityKb / HIDDEN_DIVISOR, MIN_HIDDEN_KB)
        trimLevel >= RUNNING_CRITICAL -> capped(capacityKb, capacityKb / CRITICAL_DIVISOR, MIN_CRITICAL_KB)
        else -> null
    }

    private fun capped(capacityKb: Int, shareKb: Int, minKb: Int): Int {
        val cap = capacityKb.coerceAtLeast(0)
        return minOf(cap, maxOf(minKb, shareKb))
    }
}
