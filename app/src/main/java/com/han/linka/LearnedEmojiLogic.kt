package com.han.linka

/**
 * Learned emoji (v2.62): word/phrase -> emoji associations the
 * user taught by picking an emoji right after typing that word
 * (strip chip tap, emoji-panel pick, or an emoji-search query).
 * Learned choices rank first for that word/phrase, Gboard-style.
 * Stored on device only (backup travels as a plain setting);
 * never recorded in incognito/password fields (service gates).
 */
object LearnedEmojiLogic {
    data class Entry(val key: String, val emoji: String, val count: Int)

    const val MAX_ENTRIES = 200

    /** Normalised key: lowercase words, edge punctuation trimmed. */
    fun normalizeKey(words: List<String>): String =
        words.map {
            it.lowercase().trim('.', ',', '!', '?', '။', '၊', '"', '\'', '(', ')')
        }.filter { it.isNotEmpty() }.takeLast(3).joinToString(" ")

    fun normalizeKey(phrase: String): String =
        normalizeKey(phrase.split(Regex("\\s+")))

    /** Keys to learn for [word] after [previous]: the word itself
     *  plus the 2-word phrase when there is a previous word. */
    fun learnKeys(word: String, previous: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        normalizeKey(listOf(word)).takeIf { it.isNotEmpty() }
            ?.let { out.add(it) }
        if (previous.isNotEmpty()) {
            normalizeKey(previous.takeLast(1) + word)
                .takeIf { it.contains(' ') }?.let { out.add(it) }
        }
        return out.toList()
    }

    /** Record one pick; returns the new capped, count-sorted list. */
    fun record(
        entries: List<Entry>, key: String, emoji: String
    ): List<Entry> {
        val k = normalizeKey(key)
        if (k.isEmpty() || emoji.isBlank()) return entries
        val existing = entries.firstOrNull { it.key == k && it.emoji == emoji }
        val updated = if (existing == null) {
            entries + Entry(k, emoji, 1)
        } else {
            entries.map {
                if (it === existing) it.copy(count = it.count + 1) else it
            }
        }
        return updated.sortedByDescending { it.count }.take(MAX_ENTRIES)
    }

    /** Learned emoji for an exact key, most-picked first. */
    fun forKey(entries: List<Entry>, key: String, limit: Int = 3): List<String> {
        val k = normalizeKey(key)
        if (k.isEmpty()) return emptyList()
        return entries.filter { it.key == k }
            .sortedByDescending { it.count }
            .map { it.emoji }.distinct().take(limit)
    }

    /**
     * Learned emoji for [word] in context: 3-word phrase first,
     * then 2-word phrase, then the word alone.
     */
    fun forWord(
        entries: List<Entry>, word: String,
        previous: List<String> = emptyList(), limit: Int = 3
    ): List<String> {
        if (entries.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        for (take in 2 downTo 1) {
            if (previous.size >= take) {
                out.addAll(forKey(entries,
                    normalizeKey(previous.takeLast(take) + word), limit))
            }
            if (out.isNotEmpty()) break
        }
        if (out.isEmpty()) out.addAll(forKey(entries, word, limit))
        return out.take(limit)
    }

    /** Forget one association (long-press a learned emoji chip). */
    fun forget(
        entries: List<Entry>, word: String,
        previous: List<String>, emoji: String
    ): List<Entry> {
        val keys = learnKeys(word, previous).toSet() +
            normalizeKey(previous.takeLast(2) + word)
        return entries.filterNot { it.key in keys && it.emoji == emoji }
    }

    // Serialised as key<TAB>emoji<TAB>count lines.
    fun serialize(entries: List<Entry>): String =
        entries.joinToString("\n") { "${it.key}\t${it.emoji}\t${it.count}" }

    fun parse(raw: String): List<Entry> =
        raw.split('\n').mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size != 3) null
            else {
                val count = parts[2].toIntOrNull() ?: return@mapNotNull null
                if (parts[0].isBlank() || parts[1].isBlank() || count <= 0) null
                else Entry(parts[0], parts[1], count)
            }
        }.take(MAX_ENTRIES)
}
