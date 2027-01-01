package com.han.linka

import java.text.BreakIterator

/**
 * Smart suggestion-bar ranking helpers (pure, JVM-testable).
 *
 * The dictionaries still produce candidates; this only re-ranks
 * them with user/context signals and maps exact typed words to an
 * emoji suggestion. Mixed-script and digit tokens never reach
 * here (the service keeps those verbatim), and nothing here
 * autocorrects or learns.
 */
object SmartSuggestionLogic {

    /**
     * Re-rank [candidates] for the typed [prefix]:
     * context-predicted completions first, then learned words
     * matching the prefix (recency order as given), then dictionary
     * order. Context wins when the current phrase strongly points
     * to a completion; personal vocabulary remains the next signal.
     * case-insensitively, typed word itself dropped.
     */
    fun rank(
        candidates: List<String>,
        prefix: String,
        learned: List<String>,
        contextNext: List<String>,
        limit: Int = 12
    ): List<String> {
        if (prefix.isEmpty() || limit <= 0) return emptyList()
        val lower = prefix.lowercase()
        val byLower = LinkedHashMap<String, String>()
        for (c in candidates) {
            val k = c.lowercase()
            if (k != lower && k !in byLower) byLower[k] = c
        }
        val out = LinkedHashSet<String>()
        fun take(words: List<String>) {
            for (w in words) {
                val hit = byLower[w.lowercase()] ?: continue
                if (out.size < limit) out.add(hit)
            }
        }
        take(contextNext)
        take(learned.filter { it.lowercase().startsWith(lower) })
        for (c in byLower.values) {
            if (out.size >= limit) break
            out.add(c)
        }
        return out.toList()
    }

    /** Removes the final Unicode character cluster for capture-field Backspace. */
    fun dropLastGrapheme(value: String): String {
        if (value.isEmpty()) return value
        val iterator = BreakIterator.getCharacterInstance()
        iterator.setText(value)
        val start = iterator.preceding(value.length)
        return value.substring(0, if (start == BreakIterator.DONE) 0 else start)
    }

    /** True when the text immediately before [prefix] starts a new sentence. */
    fun hasSentenceBoundaryBefore(
        beforeText: String, prefix: String
    ): Boolean {
        val head = if (prefix.isNotEmpty() && beforeText.endsWith(prefix)) {
            beforeText.dropLast(prefix.length)
        } else beforeText
        val trimmed = head.trimEnd()
        val last = trimmed.lastOrNull()
        return last == '။' || last == '၊' || last == '.' ||
            last == '!' || last == '?' || head.endsWith("\n")
    }

    /** Word before the current [prefix] in [beforeText], or null. */
    fun previousWord(beforeText: String, prefix: String): String? {
        val head = if (prefix.isNotEmpty() && beforeText.endsWith(prefix)) {
            beforeText.dropLast(prefix.length)
        } else beforeText
        return Regex("[^\\s]+").findAll(head.trimEnd())
            .lastOrNull()?.value
            ?.trim('.', ',', '!', '?', '။', '၊', '"', '\'', '(', ')')
            ?.ifEmpty { null }
    }

    /** Up to [count] words before [prefix], oldest first. */
    fun previousWords(
        beforeText: String, prefix: String, count: Int = 2
    ): List<String> {
        val head = if (prefix.isNotEmpty() && beforeText.endsWith(prefix)) {
            beforeText.dropLast(prefix.length)
        } else beforeText
        return Regex("[^\\s]+").findAll(head.trimEnd())
            .map { it.value.trim('.', ',', '!', '?', '။', '၊', '"', '\'', '(', ')') }
            .filter { it.isNotEmpty() }
            .toList().takeLast(count)
    }

    private val emojiByWord: Map<String, String> = mapOf(
        "hello" to "👋", "hi" to "👋", "thank" to "🙏", "thanks" to "🙏",
        "love" to "❤️", "happy" to "😊", "birthday" to "🎂",
        "coffee" to "☕", "food" to "🍔", "cat" to "🐱", "dog" to "🐶",
        "fire" to "🔥", "ok" to "👌", "good" to "👍", "morning" to "🌅",
        "night" to "🌙", "rain" to "🌧️", "sun" to "☀️", "money" to "💰",
        "work" to "💼", "home" to "🏠", "phone" to "📱", "music" to "🎵",
        "football" to "⚽", "sorry" to "🙏", "please" to "🙏",
        "မင်္ဂလာပါ" to "🙏", "ကျေးဇူး" to "🙏", "ချစ်" to "❤️",
        "ပျော်" to "😊", "ကော်ဖီ" to "☕", "အိမ်" to "🏠",
        "အလုပ်" to "💼", "ပိုက်ဆံ" to "💰", "ဖုန်း" to "📱",
        "မိုး" to "🌧️", "နေ" to "☀️", "ကြောင်" to "🐱", "ခွေး" to "🐶"
    )

    /**
     * Emoji for an exactly-typed known word, else null. Exact
     * match only, so emoji never displaces word completion while
     * a word is still being typed.
     */
    fun emojiFor(word: String): String? =
        emojiByWord[word.lowercase()] ?: EmojiKeywords.emojiForWord(word)
}
