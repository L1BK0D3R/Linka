package com.han.linka

/**
 * Pure script detection for the token being typed (Han: Smart
 * Language Detection). Decides which dictionary / autocorrect path
 * a token may use — it NEVER switches the active keyboard layout;
 * globe / space-flick / PC selection stay entirely the user's.
 *
 * Rules:
 *  - Only base letters count. Combining marks (Myanmar vowel signs,
 *    virama, accents), digits, whitespace, punctuation and symbols
 *    are neutral: they cannot create or flip a classification, so a
 *    single stray mark never changes the detected language.
 *  - Script comes from Unicode script data
 *    ([Character.UnicodeScript]), not a hand-rolled code range, so
 *    Myanmar Extended-A/B letters classify correctly too.
 *  - Meaningful letters from both Myanmar and Latin (or either one
 *    plus another script) => [Script.MIXED]: callers must preserve
 *    the typed text verbatim and skip autocorrect/learning for the
 *    whole token rather than guessing a segment to replace.
 *  - No meaningful letters (empty, digits only, punctuation only)
 *    => [Script.NEUTRAL].
 *
 * No Android types and no allocations beyond the result, so it is
 * safe to call on every keystroke and unit-testable on a plain JVM
 * (tests/LanguageDetectionTest.kt).
 */
object LanguageDetection {

    enum class Script { MYANMAR, LATIN, MIXED, NEUTRAL }

    /**
     * [confidence] is the dominant script's share of the meaningful
     * letters: 1.0 for a pure token, < 1.0 for mixed, 0.0 for
     * neutral. Autocorrect requires a pure token, i.e.
     * `script == LATIN && confidence == 1.0` ([isPureLatin]).
     */
    data class Result(
        val script: Script,
        val confidence: Double,
        val myanmarLetters: Int,
        val latinLetters: Int,
        val otherLetters: Int
    ) {
        val isPureLatin: Boolean
            get() = script == Script.LATIN && confidence == 1.0
        val isPureMyanmar: Boolean
            get() = script == Script.MYANMAR && confidence == 1.0
        /** Safe to learn as an ordinary dictionary word. */
        val isLearnable: Boolean get() = isPureLatin || isPureMyanmar
    }

    fun detect(text: String): Result {
        var myanmar = 0
        var latin = 0
        var other = 0
        var i = 0
        while (i < text.length) {
            val cp = Character.codePointAt(text, i)
            i += Character.charCount(cp)
            // Marks attach to a base letter; counting them would let
            // e.g. one Myanmar vowel sign outweigh Latin letters.
            if (!Character.isLetter(cp)) continue
            when (Character.UnicodeScript.of(cp)) {
                Character.UnicodeScript.MYANMAR -> myanmar++
                Character.UnicodeScript.LATIN -> latin++
                else -> other++
            }
        }
        val total = myanmar + latin + other
        if (total == 0) return Result(Script.NEUTRAL, 0.0, 0, 0, 0)
        val dominant = maxOf(myanmar, latin, other)
        val script = when {
            myanmar == total -> Script.MYANMAR
            latin == total -> Script.LATIN
            // Another script alone has no Linka dictionary; treat as
            // neutral (verbatim) rather than mixed.
            other == total -> Script.NEUTRAL
            else -> Script.MIXED
        }
        return Result(
            script,
            if (script == Script.NEUTRAL) 0.0
            else dominant.toDouble() / total,
            myanmar, latin, other
        )
    }
}
