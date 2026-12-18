package com.han.linka

/**
 * Small built-in English dictionary for the suggestion strip.
 * Suggestions = recent words first, then dictionary prefix matches.
 * This is intentionally simple (no n-gram model) for v1.
 */
object Dictionary {

    private val words: List<String> = (
        "the of and a to in is you that it he was for on are as with his they " +
        "at be this have from or one had by word but not what all were we when " +
        "your can said there use an each which she do how their if will up other " +
        "about out many then them these so some her would make like him into time " +
        "has look two more write go see number no way could people my than first " +
        "water been call who oil its now find long down day did get come made may " +
        "part hello thanks thank please sorry yes okay good morning night today " +
        "tomorrow yesterday home work office meeting money price buy sell send " +
        "receive message phone call later soon busy free happy love family friend " +
        "food water coffee tea rice chicken fish market shop road city country " +
        "myanmar qatar doha yangon mandalay english burmese language learn speak " +
        "read book music movie song photo video computer keyboard android app " +
        "project design develop build test release update version feature bug fix " +
        "code data server client user account password email address number " +
        "really very much more most other some such only also back after use two " +
        "how our work first well way even new want because any these give day " +
        "most us great between need large under often hand high place hold free " +
        "real life few north open seem together next white children begin got " +
        "walk example ease paper group always music those both mark book letter " +
        "until mile river car feet care second enough plain girl usual young ready"
        ).split(" ").distinct()

    /**
     * Up to [limit] completions for [prefix]. Recent words win; matching is
     * case-insensitive and the typed capitalization is preserved.
     */
    fun suggest(prefix: String, recent: List<String>, limit: Int = 6): List<String> {
        if (prefix.isEmpty()) return recent.take(limit)
        val lower = prefix.lowercase()
        val out = LinkedHashSet<String>()
        for (w in recent) {
            if (w.lowercase().startsWith(lower) && !w.equals(prefix, ignoreCase = true)) {
                out.add(matchCase(prefix, w))
            }
            if (out.size >= limit) return out.toList()
        }
        for (w in words) {
            if (w.startsWith(lower) && w != lower) out.add(matchCase(prefix, w))
            if (out.size >= limit) break
        }
        return out.toList()
    }

    private fun matchCase(prefix: String, word: String): String =
        if (prefix.firstOrNull()?.isUpperCase() == true) {
            word.replaceFirstChar { it.uppercaseChar() }
        } else word
}
