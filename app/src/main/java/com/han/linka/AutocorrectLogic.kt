package com.han.linka

/**
 * Keyboard-aware autocorrect scoring (v2.22).
 *
 * Plain edit distance treats every typo alike, so "heaf" had five
 * equally near candidates (head/heal/heap/hear/heat) and the old
 * unique-candidate rule corrected nothing. Here a substitution by a
 * physically adjacent QWERTY key (f next to d) costs far less than a
 * random letter, transpositions (teh) and missing/extra letters are
 * cheap, and common words get a frequency bonus — so the intended
 * word wins by a clear margin instead of tying.
 */
object AutocorrectLogic {

    // QWERTY rows with a half-key stagger, like the real layout.
    private val rows = listOf(
        "qwertyuiop" to 0.0,
        "asdfghjkl" to 0.25,
        "zxcvbnm" to 0.75
    )
    private val pos: Map<Char, Pair<Double, Double>> = buildMap {
        for ((y, row) in rows.withIndex()) {
            for ((x, c) in row.first.withIndex()) {
                put(c, (x + row.second) to y.toDouble())
            }
        }
    }

    fun adjacent(a: Char, b: Char): Boolean {
        val pa = pos[a.lowercaseChar()] ?: return false
        val pb = pos[b.lowercaseChar()] ?: return false
        if (pa == pb) return false
        return kotlin.math.abs(pa.first - pb.first) <= 1.05 &&
            kotlin.math.abs(pa.second - pb.second) <= 1.0
    }

    /** First letters worth searching when the first key may be a slip. */
    fun firstLetterVariants(word: String): List<Char> {
        val first = word.firstOrNull()?.lowercaseChar() ?: return emptyList()
        val out = ArrayList<Char>()
        out.add(first)
        for (c in 'a'..'z') if (adjacent(first, c)) out.add(c)
        return out
    }

    private fun subCost(a: Char, b: Char, index: Int): Double = when {
        a == b -> 0.0
        adjacent(a, b) -> if (index == 0) 0.55 else 0.35
        index == 0 -> 1.3
        else -> 1.0
    }

    /**
     * Weighted Damerau-Levenshtein: adjacent-key substitution 0.35,
     * transposition 0.45, doubled-letter slip 0.4, missing/extra
     * letter 0.75, random substitution 1.0.
     */
    fun weightedDistance(a: String, b: String): Double {
        val x = a.lowercase(); val y = b.lowercase()
        if (kotlin.math.abs(x.length - y.length) > 2) return 99.0
        val d = Array(x.length + 1) { DoubleArray(y.length + 1) }
        for (i in 0..x.length) d[i][0] = i * 0.75
        for (j in 0..y.length) d[0][j] = j * 0.75
        for (i in 1..x.length) {
            for (j in 1..y.length) {
                val deleteCost =
                    if (i > 1 && x[i - 1] == x[i - 2]) 0.4 else 0.75
                // Missing vowel (wrld -> world) is a very common
                // slip, cheaper than a missing consonant.
                val insertCost = when {
                    j > 1 && y[j - 1] == y[j - 2] -> 0.4
                    y[j - 1] in "aeiou" -> 0.45
                    else -> 0.75
                }
                var best = minOf(
                    d[i - 1][j] + deleteCost,
                    d[i][j - 1] + insertCost,
                    d[i - 1][j - 1] + subCost(x[i - 1], y[j - 1], i - 1)
                )
                if (i > 1 && j > 1 &&
                    x[i - 1] == y[j - 2] && x[i - 2] == y[j - 1]) {
                    best = minOf(best, d[i - 2][j - 2] + 0.45)
                }
                d[i][j] = best
            }
        }
        return d[x.length][y.length]
    }

    data class Scored(val word: String, val score: Double)

    /**
     * Rank [candidates] for [typed]. [bonus] gives a frequency bonus
     * per word (built-in/common/recent words pass a positive value).
     */
    fun rank(
        typed: String,
        candidates: Collection<String>,
        bonus: (String) -> Double = { 0.0 }
    ): List<Scored> {
        val lower = typed.lowercase()
        return candidates.asSequence()
            .map { it.lowercase() }
            .filter { it != lower }
            .distinct()
            .map { Scored(it, weightedDistance(lower, it) - bonus(it)) }
            .filter { it.score <= 1.6 }
            .sortedWith(compareBy({ it.score }, { it.word.length }, { it.word }))
            .toList()
    }

    /**
     * The correction to apply on Space, or null when unsure: the best
     * candidate must be close and clearly ahead of the runner-up
     * (a very close best, e.g. one adjacent-key slip, needs no margin).
     */
    fun pick(typed: String, ranked: List<Scored>): String? {
        val best = ranked.firstOrNull() ?: return null
        val limit = when {
            typed.length <= 4 -> 0.65
            typed.length <= 6 -> 0.95
            else -> 1.25
        }
        if (best.score > limit) return null
        val second = ranked.getOrNull(1)
        if (second != null && best.score > 0.45 &&
            second.score - best.score < 0.18) return null
        return best.word
    }
}
