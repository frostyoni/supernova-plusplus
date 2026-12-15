package com.supernova.launcher.search

// Label matching shared by the drawer filter, the search window and card
// search. It is forgiving in three ways beyond a plain prefix, and the
// bolding shows each: a query may start at any
// word ("cal" finds Google Calendar), may run across word starts ("pla"
// finds Pro Launcher as P + La, "ym" YouTube Music), and may be one typo
// off ("pla" finds Olauncher). Tiers rank the results; ranges say which
// letters to embolden.
object AppMatcher {

    // Lower tier = better. Ranges are char indices into the label.
    class Match(val tier: Int, val ranges: List<IntRange>)

    const val TIER_PREFIX = 0
    const val TIER_WORD_PREFIX = 1
    const val TIER_SUBSTRING = 2
    // A run across word starts.
    const val TIER_LOOSE = 3
    // One typo off a word start.
    const val TIER_TYPO = 4
    // Letters in order with gaps (sptf → Spotify); only when [fuzzy] is on.
    const val TIER_SUBSEQUENCE = 5

    fun matches(label: String, query: String, fuzzy: Boolean = false): Boolean =
        match(label, query, fuzzy) != null

    // A filtered list (drawer, Select apps): typo / fuzzy matches only when
    // nothing matches better, so "calc" lists Calculator without Calendar.
    fun <T> filter(items: List<T>, query: String, fuzzy: Boolean = false, label: (T) -> String): List<T> =
        filterAny(items, query, fuzzy) { listOf(label(it)) }

    // The same, for items with more than one name (a shortcut screen and its
    // app): an item ranks by its best-matching name.
    fun <T> filterAny(
        items: List<T>,
        query: String,
        fuzzy: Boolean = false,
        labels: (T) -> List<String>
    ): List<T> {
        val found = items.mapNotNull { item ->
            labels(item).mapNotNull { match(it, query, fuzzy)?.tier }.minOrNull()?.let { item to it }
        }
        val exact = found.filter { it.second < TIER_TYPO }
        return (exact.ifEmpty { found }).map { it.first }
    }

    fun match(label: String, query: String, fuzzy: Boolean = false): Match? {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return null
        val l = label.lowercase()
        if (l.startsWith(q)) return Match(TIER_PREFIX, listOf(0 until q.length))
        val starts = wordStarts(l)
        for (s in starts) {
            if (s > 0 && l.startsWith(q, s)) return Match(TIER_WORD_PREFIX, listOf(s until s + q.length))
        }
        val at = l.indexOf(q)
        if (at >= 0) return Match(TIER_SUBSTRING, listOf(at until at + q.length))
        runsFrom(l, starts, 0, q, 0)?.let { return Match(TIER_LOOSE, it) }
        if (q.length >= TYPO_MIN_CHARS) oneTypo(l, starts, q)?.let { return Match(TIER_TYPO, listOf(it)) }
        if (fuzzy && q.length >= FUZZY_MIN_CHARS) {
            subsequence(l, q)?.let { return Match(TIER_SUBSEQUENCE, it) }
            skeletonSubsequence(l, q)?.let { return Match(TIER_SUBSEQUENCE, it) }
        }
        return null
    }

    private fun isSeparator(c: Char): Boolean = c == ' ' || c == '-' || c == '_' || c == '.' || c == '&' || c == '+' || c == '/'

    private fun wordStarts(l: String): List<Int> {
        val starts = ArrayList<Int>(4)
        for (i in l.indices) {
            if (!isSeparator(l[i]) && (i == 0 || isSeparator(l[i - 1]))) starts.add(i)
        }
        return starts
    }

    // Each query letter is spent either continuing the current run or at the
    // start of a later word. Runs are tried longest first and backtrack, so
    // "pla" still finds "Plx Launcher" as P + La.
    private fun runsFrom(l: String, starts: List<Int>, from: Int, q: String, qi: Int): List<IntRange>? {
        if (qi == q.length) return emptyList()
        for (k in from until starts.size) {
            val s = starts[k]
            if (l[s] != q[qi]) continue
            var max = 0
            while (s + max < l.length && qi + max < q.length &&
                l[s + max] == q[qi + max] && (max == 0 || !isSeparator(l[s + max]))
            ) {
                max++
            }
            for (len in max downTo 1) {
                val rest = runsFrom(l, starts, k + 1, q, qi + len) ?: continue
                return listOf(s until s + len) + rest
            }
        }
        return null
    }

    // One edit against a word-start prefix: a wrong letter, two letters
    // swapped, one letter too many, or one letter missing.
    private fun oneTypo(l: String, starts: List<Int>, q: String): IntRange? {
        for (s in starts) {
            val n = q.length
            if (l.length - s >= n) {
                var mismatches = 0
                for (i in 0 until n) if (l[s + i] != q[i]) mismatches++
                if (mismatches == 1) return s until s + n
                for (i in 0 until n - 1) {
                    if (q[i] == l[s + i + 1] && q[i + 1] == l[s + i] &&
                        l.regionMatches(s, q, 0, i) && l.regionMatches(s + i + 2, q, i + 2, n - i - 2)
                    ) {
                        return s until s + n
                    }
                }
            }
            // Query has a letter too many - only once what is left is still
            // three letters, or "pla" would find every "La..." word.
            if (n > TYPO_MIN_CHARS) {
                for (i in 0 until n) {
                    if (l.regionMatches(s, q, 0, i) && l.regionMatches(s + i, q, i + 1, n - i - 1)) {
                        return s until s + n - 1
                    }
                }
            }
            // Label has a letter the query skipped.
            if (l.length - s >= n + 1) {
                for (i in 1 until n) {
                    if (l.regionMatches(s, q, 0, i) && l.regionMatches(s + i + 1, q, i, n - i)) {
                        return s until s + n + 1
                    }
                }
            }
        }
        return null
    }

    // Query letters in order through the label; denser (fewer gaps) wins by
    // returning the first left-to-right packing.
    private fun subsequence(l: String, q: String): List<IntRange>? {
        val hits = ArrayList<Int>(q.length)
        var i = 0
        for (c in q) {
            while (i < l.length && l[i] != c) i++
            if (i >= l.length) return null
            hits += i
            i++
        }
        return packRanges(hits)
    }

    // Same as subsequence on the consonant skeleton of the label (and of
    // the query), so "gmn" finds Gemini and "snpa" finds Snapseed.
    private fun skeletonSubsequence(l: String, q: String): List<IntRange>? {
        val qSk = buildString(q.length) {
            for (c in q) if (c !in VOWELS && !isSeparator(c)) append(c)
        }
        if (qSk.length < FUZZY_MIN_CHARS) return null
        val map = IntArray(l.length)
        val sk = StringBuilder(l.length)
        for (i in l.indices) {
            val c = l[i]
            if (c in VOWELS || isSeparator(c)) continue
            map[sk.length] = i
            sk.append(c)
        }
        if (sk.length < qSk.length) return null
        val skHits = ArrayList<Int>(qSk.length)
        var i = 0
        for (c in qSk) {
            while (i < sk.length && sk[i] != c) i++
            if (i >= sk.length) return null
            skHits += map[i]
            i++
        }
        return packRanges(skHits)
    }

    private fun packRanges(indices: List<Int>): List<IntRange> {
        if (indices.isEmpty()) return emptyList()
        val out = ArrayList<IntRange>(indices.size)
        var start = indices[0]
        var end = indices[0]
        for (k in 1 until indices.size) {
            val at = indices[k]
            if (at == end + 1) {
                end = at
            } else {
                out += start..end
                start = at
                end = at
            }
        }
        out += start..end
        return out
    }

    private const val TYPO_MIN_CHARS = 3
    private const val FUZZY_MIN_CHARS = 2
    private val VOWELS = setOf('a', 'e', 'i', 'o', 'u')
}
