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
     * next-word/context-predicted completions FIRST (v2.49),
     * then learned words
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
        "hello" to "👋", "hi" to "👋", "hey" to "👋",
        "thank" to "🙏", "thanks" to "🙏", "please" to "🙏",
        "sorry" to "🙏", "love" to "❤️", "miss" to "🥺",
        "happy" to "😊", "sad" to "😢", "cry" to "😭",
        "angry" to "😡", "laugh" to "😂", "lol" to "😂",
        "haha" to "😂", "wow" to "😮", "kiss" to "😘",
        "hug" to "🤗", "clap" to "👏", "pray" to "🙏",
        "birthday" to "🎂", "party" to "🎉", "gift" to "🎁",
        "congratulations" to "🎉", "congrats" to "🎉",
        "coffee" to "☕", "tea" to "🍵", "beer" to "🍺",
        "food" to "🍔", "pizza" to "🍕", "rice" to "🍚",
        "hungry" to "🍽️", "eat" to "🍽️", "drink" to "🥤",
        "cat" to "🐱", "dog" to "🐶", "bird" to "🐦",
        "fish" to "🐟", "flower" to "🌸", "rose" to "🌹",
        "fire" to "🔥", "star" to "⭐", "ok" to "👌",
        "good" to "👍", "bad" to "👎", "yes" to "✅",
        "no" to "❌", "morning" to "🌅", "night" to "🌙",
        "rain" to "🌧️", "sun" to "☀️", "moon" to "🌙",
        "money" to "💰", "work" to "💼", "home" to "🏠",
        "phone" to "📱", "music" to "🎵", "song" to "🎵",
        "football" to "⚽", "car" to "🚗", "travel" to "✈️",
        "plane" to "✈️", "beach" to "🏖️", "baby" to "👶",
        "king" to "👑", "queen" to "👸", "tired" to "😩",
        "sleep" to "😴", "sleepy" to "😴", "sick" to "🤒",
        "hot" to "🥵", "cold" to "🥶", "wait" to "⏳",
        "fast" to "⚡", "time" to "⏰", "today" to "📅",
        "tomorrow" to "📅", "photo" to "📸", "game" to "🎮",
        "book" to "📚", "school" to "🏫", "hospital" to "🏥",
        "မင်္ဂလာပါ" to "🙏", "ကျေးဇူး" to "🙏", "ချစ်" to "❤️",
        "ချစ်သူ" to "❤️", "မိန်းမ" to "❤️", "ကိုကို" to "❤️",
        "ညီမလေး" to "🥰", "ပျော်" to "😊", "ဝမ်းနည်း" to "😢",
        "ငို" to "😭", "ရယ်" to "😂", "စိတ်ဆိုး" to "😡",
        "ကော်ဖီ" to "☕", "လက်ဖက်ရည်" to "🍵",
        "ဗိုက်ဆာ" to "🍽️", "စား" to "🍽️", "သောက်" to "🥤",
        "အိမ်" to "🏠", "အလုပ်" to "💼", "ပိုက်ဆံ" to "💰",
        "ဖုန်း" to "📱", "မိုး" to "🌧️", "နေ" to "☀️",
        "လ" to "🌙", "ကြောင်" to "🐱", "ခွေး" to "🐶",
        "ပန်း" to "🌸", "မွေး" to "🎂", "မွေးနေ့" to "🎂",
        "ပင်ပန်း" to "😩", "အိပ်ချင်" to "😴", "အိပ်" to "😴",
        "ဖျား" to "🤒", "ဆေး" to "💊", "ပူ" to "🥵",
        "အေး" to "🥶", "စောင့်" to "⏳", "သွား" to "🚶",
        "လာ" to "👋", "ဟုတ်တယ်" to "👍", "ရတယ်" to "👌",
        "မရဘူး" to "🙅", "တိုင်ပတ်" to "😵", "ဒစ်လည်" to "😵"
    )

    /** Related extra choices shown beside the main emoji (v2.49). */
    private val emojiRelated: Map<String, List<String>> = mapOf(
        "love" to listOf("🥰", "💕"), "happy" to listOf("😄", "🥳"),
        "thanks" to listOf("💐"), "thank" to listOf("💐"),
        "birthday" to listOf("🎉", "🎁"), "cat" to listOf("🐈"),
        "dog" to listOf("🐕"), "coffee" to listOf("🥐"),
        "rain" to listOf("☔"), "money" to listOf("💸"),
        "ချစ်" to listOf("🥰", "💕"), "ပျော်" to listOf("😄", "🥳"),
        "ကျေးဇူး" to listOf("💐"), "မွေးနေ့" to listOf("🎉", "🎁")
    )

    /** Whole-phrase emoji, checked before the single word (v2.49). */
    private val emojiByPhrase: Map<String, List<String>> = mapOf(
        "thank you" to listOf("🙏", "💐"),
        "happy birthday" to listOf("🎂", "🎉", "🎁"),
        "good morning" to listOf("🌅", "☀️"),
        "good night" to listOf("🌙", "😴"),
        "i love you" to listOf("❤️", "🥰"),
        "miss you" to listOf("🥺", "❤️"),
        "see you" to listOf("👋"),
        "take care" to listOf("🤗"),
        "ကျေးဇူး တင်ပါတယ်" to listOf("🙏", "💐")
    )

    /**
     * Emoji for an exactly-typed known word, else null. Exact
     * match only (kept for callers/tests); the strip uses
     * [emojisFor], which also covers phrases, inflections and
     * while-typing prefixes.
     */
    fun emojiFor(word: String): String? =
        emojiByWord[word.lowercase()] ?: EmojiKeywords.emojiForWord(word)

    /** Inflection stems to retry: loves/loving/loved/cats -> base. */
    private fun stems(word: String): List<String> {
        val out = LinkedHashSet<String>()
        fun add(s: String) { if (s.length >= 2) out.add(s) }
        if (word.endsWith("'s")) add(word.dropLast(2))
        if (word.endsWith("ies") && word.length > 4)
            add(word.dropLast(3) + "y")
        if (word.endsWith("ing") && word.length > 5) {
            val base = word.dropLast(3); add(base); add(base + "e")
            if (base.length >= 2 && base.last() == base[base.length - 2])
                add(base.dropLast(1))
        }
        if (word.endsWith("ed") && word.length > 4) {
            val base = word.dropLast(2); add(base); add(base + "e")
            if (base.length >= 2 && base.last() == base[base.length - 2])
                add(base.dropLast(1))
        }
        if (word.endsWith("es") && word.length > 3) add(word.dropLast(2))
        if (word.endsWith("s") && word.length > 3) add(word.dropLast(1))
        if (word.endsWith("ly") && word.length > 4) add(word.dropLast(2))
        if (word.endsWith("est") && word.length > 5) add(word.dropLast(3))
        if (word.endsWith("er") && word.length > 4) add(word.dropLast(2))
        return out.toList()
    }

    /**
     * Emoji choices for the strip (v2.49 expansion): phrase match
     * ([previous] words + [word]), exact authored + related + CLDR
     * ranked choices, inflection stems, then — from 4 letters —
     * keywords the typed prefix is heading toward. Up to [limit]
     * distinct emoji; empty when nothing matches.
     */
    fun emojisFor(
        word: String,
        previous: List<String> = emptyList(),
        limit: Int = 3,
        learned: List<LearnedEmojiLogic.Entry> = emptyList()
    ): List<String> {
        val w = word.lowercase()
            .trim('.', ',', '!', '?', '။', '၊', '"', '\'', '(', ')')
        if (w.isEmpty() || limit <= 0) return emptyList()
        val out = LinkedHashSet<String>()
        // Learned associations rank first (v2.62): the emoji the
        // user actually picked after this word/phrase before.
        out.addAll(LearnedEmojiLogic.forWord(learned, w, previous, limit))
        val prev = previous.map { it.lowercase() }
        for (take in 3 downTo 2) {
            val phrase = (prev + w).takeLast(take).joinToString(" ")
            emojiByPhrase[phrase]?.let { out.addAll(it) }
            if (out.isNotEmpty()) break
        }
        fun collect(key: String) {
            emojiByWord[key]?.let { out.add(it) }
            emojiRelated[key]?.let { out.addAll(it) }
            out.addAll(EmojiKeywords.emojisForWord(key, limit))
        }
        if (out.size < limit) collect(w)
        if (out.isEmpty()) {
            for (stem in stems(w)) {
                collect(stem)
                if (out.isNotEmpty()) break
            }
        }
        if (out.isEmpty() && w.length >= 4) {
            // While-typing: authored keys first, then CLDR keywords.
            emojiByWord.entries.asSequence()
                .filter { it.key.length > w.length && it.key.startsWith(w) }
                .sortedBy { it.key.length }
                .forEach { out.add(it.value) }
            if (out.isEmpty())
                out.addAll(EmojiKeywords.emojisForPrefix(w, limit))
        }
        return out.take(limit)
    }

    /**
     * Strip slot for the emoji chips (v2.49, Han): NOT first, NOT
     * last — the middle/centre slot, 3rd position like Gboard,
     * so the next-word suggestion keeps first position and word
     * candidates still follow the emoji.
     */
    fun emojiSlotIndex(wordCount: Int): Int = when {
        wordCount <= 0 -> 0
        wordCount == 1 -> 1
        else -> 2
    }

    /** [words] with [emojis] inserted at the centre slot. */
    fun interleaveEmoji(
        words: List<String>, emojis: List<String>
    ): List<String> {
        if (emojis.isEmpty()) return words
        val at = emojiSlotIndex(words.size)
        return words.take(at) + emojis + words.drop(at)
    }
}
