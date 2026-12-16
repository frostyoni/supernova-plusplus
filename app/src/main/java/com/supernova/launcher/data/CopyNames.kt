package com.supernova.launcher.data

// Shared unique-name logic for duplicate actions so copies never collide on
// display names (case-insensitive, trimmed). The caller supplies the already
// formatted base copy name (for example "Car mode copy").
object CopyNames {
    fun unique(base: String, existing: Collection<String>): String {
        val taken = existing.mapTo(HashSet()) { it.trim().lowercase() }
        if (base.trim().lowercase() !in taken) return base
        var n = 2
        while ("$base $n".lowercase() in taken) n++
        return "$base $n"
    }
}
