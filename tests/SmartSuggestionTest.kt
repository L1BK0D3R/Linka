package com.han.linka

import java.io.File

fun main() {
    var n = 0
    fun check(cond: Boolean, msg: String) {
        n++; if (!cond) error("FAIL: $msg")
    }
    // Next-word/context first (v2.49), then learned, then dictionary.
    val ranked = SmartSuggestionLogic.rank(
        candidates = listOf("hello", "help", "helpful", "helmet", "Hello"),
        prefix = "hel",
        learned = listOf("helmet", "other"),
        contextNext = listOf("helpful", "missing"))
    check(ranked == listOf("helpful", "helmet", "hello", "help"),
        "next-word first > learned > dictionary, deduped: $ranked")
    // Typed word itself dropped, case preserved from candidate.
    check(SmartSuggestionLogic.rank(
        listOf("Hello", "hello"), "hello", emptyList(), emptyList())
        .isEmpty(), "exact typed word dropped")
    check(SmartSuggestionLogic.rank(
        listOf("Hello"), "hel", emptyList(), emptyList()) == listOf("Hello"),
        "capitalization preserved")
    check(SmartSuggestionLogic.rank(
        listOf("hello"), "", emptyList(), emptyList()).isEmpty(),
        "empty prefix no suggestions")
    check(SmartSuggestionLogic.rank(
        listOf("a1", "a2", "a3"), "a", emptyList(), emptyList(), limit = 2)
        .size == 2, "limit respected")
    check(Dictionary.nextWord("unlistedword", emptyList()).isNotEmpty(),
        "unknown English words still show offline next-word candidates")
    check(MyDictionary.nextWord("မသိသောစကားလုံး", emptyList()).isNotEmpty(),
        "unknown Myanmar words still show offline next-word candidates")
    check(SmartSuggestionLogic.dropLastGrapheme("hello🙂") == "hello",
        "capture Backspace removes a complete supplementary emoji")
    check(SmartSuggestionLogic.dropLastGrapheme("e\u0301") == "",
        "capture Backspace removes a base letter with its combining mark")
    // Previous word extraction across scripts/punctuation.
    check(SmartSuggestionLogic.previousWord("thank yo", "yo") == "thank",
        "prev english")
    check(SmartSuggestionLogic.previousWord("Hello မင်္ဂလာ", "မင်္ဂလာ")
        == "Hello", "prev mixed sentence")
    check(SmartSuggestionLogic.previousWord("ကျေးဇူး thank", "thank")
        == "ကျေးဇူး", "prev myanmar")
    check(SmartSuggestionLogic.previousWord("hello", "hello") == null,
        "no prev word")
    check(SmartSuggestionLogic.previousWord("good. mor", "mor") == "good",
        "prev punctuation trimmed")
    check(SmartSuggestionLogic.hasSentenceBoundaryBefore(
        "မင်္ဂလာပါ။ မ", "မ"), "Myanmar full stop starts a sentence")
    check(SmartSuggestionLogic.hasSentenceBoundaryBefore(
        "hello! h", "h"), "English punctuation boundary recognized")
    check(!SmartSuggestionLogic.hasSentenceBoundaryBefore(
        "hello h", "h"), "ordinary space is not a sentence boundary")
    check(SmartSuggestionLogic.hasSentenceBoundaryBefore(
        "hello\nမ", "မ"), "newline starts a sentence")
    // Emoji: exact known words only, both languages.
    check(SmartSuggestionLogic.emojiFor("hello") == "👋", "emoji hello")
    check(SmartSuggestionLogic.emojiFor("Hello") == "👋", "emoji case")
    check(SmartSuggestionLogic.emojiFor("hel") == null,
        "no emoji mid-word")
    check(SmartSuggestionLogic.emojiFor("ကျေးဇူး") == "🙏", "emoji myanmar")
    check(SmartSuggestionLogic.emojiFor("helloမင်္ဂလာ") == null,
        "no emoji mixed token")
    check(SmartSuggestionLogic.emojiFor("123") == null, "no emoji digits")
    // v2.49 emoji expansion: multiple choices, inflections,
    // phrases, while-typing prefix, Myanmar colloquial.
    check(SmartSuggestionLogic.emojisFor("love").first() == "❤️" &&
        SmartSuggestionLogic.emojisFor("love").size >= 2,
        "love offers related emoji choices")
    check(SmartSuggestionLogic.emojisFor("loves").first() == "❤️",
        "inflection loves -> love emoji")
    check(SmartSuggestionLogic.emojisFor("loving").first() == "❤️",
        "inflection loving -> love emoji")
    check(SmartSuggestionLogic.emojisFor("cats").first() == "🐱",
        "inflection cats -> cat emoji")
    check(SmartSuggestionLogic.emojisFor("coff").first() == "☕",
        "while-typing prefix coff -> coffee emoji")
    check(SmartSuggestionLogic.emojisFor("hel").isEmpty(),
        "short prefix no emoji yet")
    check(SmartSuggestionLogic.emojisFor("you", listOf("thank"))
        .first() == "🙏", "phrase thank you emoji")
    check(SmartSuggestionLogic.emojisFor("birthday", listOf("happy"))
        .first() == "🎂", "phrase happy birthday emoji")
    check(SmartSuggestionLogic.emojisFor("တိုင်ပတ်").isNotEmpty(),
        "myanmar colloquial emoji")
    check(SmartSuggestionLogic.emojisFor("123").isEmpty(),
        "no emoji digits expanded")
    // v2.49 placement: next-word first, emoji centre (3rd slot),
    // never first, never last.
    val strip = SmartSuggestionLogic.interleaveEmoji(
        listOf("you", "so", "very", "for"), listOf("🙏", "💐"))
    check(strip.first() == "you", "next-word suggestion first: $strip")
    check(strip[2] == "🙏", "emoji in centre 3rd slot: $strip")
    check(strip.last() == "for", "emoji not last: $strip")
    check(SmartSuggestionLogic.emojiSlotIndex(8) == 2, "slot index 2")
    check(SmartSuggestionLogic.interleaveEmoji(
        listOf("you"), listOf("🙏")) == listOf("you", "🙏"),
        "single word: emoji after it, word still first")
    // Dictionary behavior the strip relies on still holds.
    // Imported index not installed in this suite (DictionaryTest
    // covers hel -> hello/help/helpful against the real assets).
    check(Dictionary.suggest("hel", emptyList()).firstOrNull() == "hello",
        "hel completions")
    check(Dictionary.nextWord("thank", emptyList()).first() == "you",
        "next word thank->you")
    check("thank" in Dictionary.corrections("thak"),
        "conservative correction offered")
    check(Dictionary.autoCorrect("teh", emptyList()) == "the",
        "known typo autocorrects")
    check(Dictionary.autoCorrect("hello", emptyList()) == null,
        "valid word not autocorrected")
    // Wiring: service ranks with context + emoji, prefs toggles exist.
    fun src(name: String) =
        File("app/src/main/java/com/han/linka/$name").readText()
    val service = src("LinkaKeyboardService.kt")
    val prefs = src("Prefs.kt"); val settings = src("SettingsActivity.kt")
    check("SmartSuggestionLogic.rank" in service, "service ranks")
    check("SmartSuggestionLogic.emojisFor" in service, "service emoji")
    check("interleaveEmoji" in service, "emoji centre slot wiring")
    check("bigrams.nextFor" in service, "learned context used")
    check("appendSearchCapture(gifQuery, text)" in service,
        "GIF search preserves spaces in multiword queries")
    check("deleteLastCaptureGrapheme(translateInput)" in service,
        "capture Backspace deletes whole character clusters")
    check("emoji_suggestions" in prefs && "next_word_prediction" in prefs,
        "suggestion toggles persisted")
    check("Emoji suggestions" in settings &&
        "Next-word prediction" in settings, "suggestion toggles in settings")
    check("Manage learned words" in settings &&
        "showPersonalDictionaryDialog" in settings &&
        "showAddPersonalWordDialog" in settings,
        "personal dictionary can add and remove learned words")
    check("RecentWords(this).learn(word)" in settings &&
        "store.forget(selected)" in settings,
        "personal dictionary uses the local learned-word store")
    check("if (words.isNotEmpty())" in settings &&
        "Do not attach an empty ListView" in settings,
        "empty personal dictionary displays its message instead of a blank list")
    check("BigramStore(this@SettingsActivity).clear()" in settings &&
        "Clear learned typing data" in settings,
        "privacy controls clear both learned words and next-word predictions")
    check("allMap().size" in settings,
        "privacy page shows local prediction data count")
    println("SmartSuggestionTest: $n/$n PASS")
}
