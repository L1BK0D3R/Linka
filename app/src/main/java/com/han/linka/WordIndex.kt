package com.han.linka

/**
 * Sorted word list with binary-search prefix lookup. The bundled
 * dictionary assets (assets/dict/en.txt, my.txt) are stored sorted, so
 * a prefix lookup touches only the matching range — never a full scan
 * per keystroke. Pure JVM, unit-tested in tests/DictionaryTest.kt.
 */
class SortedWordIndex(words: List<String>) {

    // Defensive copy, sorted + deduped so callers can't break the
    // binary-search invariant.
    private val words: List<String> = words.distinct().sorted()

    val size: Int get() = words.size

    fun contains(word: String): Boolean =
        words.binarySearch(word) >= 0

    /** First index whose word is >= [key]. */
    private fun lowerBound(key: String): Int {
        var lo = 0
        var hi = words.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (words[mid] < key) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /**
     * Words starting with [prefix] (excluding [prefix] itself),
     * shortest first — a frequency proxy for lists without frequency
     * data. Scans at most [scanCap] range entries.
     */
    fun prefix(prefix: String, limit: Int, scanCap: Int = 400): List<String> {
        if (prefix.isEmpty() || limit <= 0) return emptyList()
        val out = ArrayList<String>()
        var i = lowerBound(prefix)
        var scanned = 0
        while (i < words.size && scanned < scanCap) {
            val w = words[i]
            if (!w.startsWith(prefix)) break
            if (w != prefix) out.add(w)
            i++; scanned++
        }
        out.sortWith(compareBy({ it.length }, { it }))
        return out.take(limit)
    }

    /**
     * Same-first-character candidates within [maxLenDiff] length of
     * [word], for conservative edit-distance correction. Bounded scan.
     */
    fun correctionCandidates(word: String, scanCap: Int = 4000): List<String> =
        correctionCandidates(word, listOf(word.firstOrNull() ?: ' '), scanCap)

    /**
     * Candidates under any of [firstLetters] (the typed first letter
     * plus its keyboard neighbours, for first-key slips like
     * "gead" -> "head"), within 2 letters of [word] length.
     */
    // (first char, length) buckets, built once on first correction.
    // v2.70: the AOSP-merged English list is 162k words, so the old
    // alphabetical scan capped at 4,000 entries per letter missed
    // late-alphabet candidates entirely ("message" sits ~4,700 deep
    // under 'm', "birthday" ~4,600 under 'b') and autocorrect would
    // have silently lost them. Buckets reach every candidate whose
    // length is in range, however deep in the alphabet it sits.
    private val byFirstLength: Map<Pair<Char, Int>, List<String>>
        by lazy { words.groupBy { it.first() to it.length } }

    fun correctionCandidates(
        word: String, firstLetters: List<Char>, scanCap: Int = 4000
    ): List<String> {
        if (word.isEmpty()) return emptyList()
        val maxDiff = if (word.length >= 7) 2 else 1
        val out = ArrayList<String>()
        for (first in firstLetters.distinct()) {
            for (len in (word.length - maxDiff)..(word.length + maxDiff)) {
                byFirstLength[first to len]?.let { out.addAll(it) }
            }
        }
        return out
    }
}
