package com.supernova.launcher.data

// Resolves a folder's stored open position against its current membership.
// Stored values are 0-based; -1 means the last member. A deleted member or an
// out-of-range setting falls back to the first, never to a broken index.
object FolderOpenTarget {
    fun resolve(stored: Int, count: Int): Int = when {
        count <= 0 -> -1
        stored < 0 -> count - 1
        stored < count -> stored
        else -> 0
    }
}
