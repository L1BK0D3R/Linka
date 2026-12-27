package com.han.linka

/** Pure logic for the personal dictionary manager (v2.22). */
object PersonalDictionaryLogic {
    data class Entry(val word: String, val custom: Boolean)

    /** One word, 2..40 chars, no whitespace. Returns trimmed or null. */
    fun validate(raw: String): String? {
        val w = raw.trim()
        return if (w.length in 2..40 && w.none { it.isWhitespace() }) w else null
    }

    /**
     * Custom words first (in their stored order), then learned words,
     * de-duplicated case-insensitively, filtered by [query].
     */
    fun entries(
        learned: List<String>,
        custom: List<String>,
        query: String = ""
    ): List<Entry> {
        val q = query.trim().lowercase()
        val seen = HashSet<String>()
        val out = ArrayList<Entry>()
        for (w in custom) {
            if (seen.add(w.lowercase()) &&
                (q.isEmpty() || w.lowercase().contains(q))) {
                out.add(Entry(w, true))
            }
        }
        for (w in learned) {
            if (seen.add(w.lowercase()) &&
                (q.isEmpty() || w.lowercase().contains(q))) {
                out.add(Entry(w, false))
            }
        }
        return out
    }

    /** Rename [old] to [new] in a word list, keeping position. */
    fun renamed(words: List<String>, old: String, new: String): List<String> {
        val without = words.filter {
            !it.equals(old, ignoreCase = true) &&
                !it.equals(new, ignoreCase = true)
        }
        val idx = words.indexOfFirst { it.equals(old, ignoreCase = true) }
        if (idx < 0) return listOf(new) + without
        val at = minOf(idx, without.size)
        return without.toMutableList().apply { add(at, new) }
    }
}
