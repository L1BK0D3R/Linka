package com.han.linka

/**
 * Pure decision logic for "is the user typing right now", split out
 * of the IME service so it can be unit-tested on a plain JVM with
 * simulated keystroke sequences (tests/TypingTokenLogicTest.kt).
 * No Android types: the service feeds in the text before the cursor
 * plus its panel/field state.
 *
 * Why this exists (v1.90): Han — typing numbers must change the
 * toolbar exactly like typing text (tools yield, Edit + ⋯ stay,
 * suggestions own the strip). The old gate used [currentWord],
 * whose regex is letters + combining marks only, so "123",
 * "၁၂၃" and even "abc123" produced an empty word: the toolbar
 * buttons stayed up and the strip stayed blank while numbers were
 * being typed, then flipped state the moment a letter followed.
 *
 * Two concepts are kept separate on purpose:
 *  - [currentWord]: letters only. Dictionary suggestions,
 *    autocorrect, shortcuts and learning keep using this, so a
 *    phone number / amount is never learned as a "word" and never
 *    autocorrected.
 *  - [currentToken]: the whole thing being typed, digits included
 *    (Latin + Myanmar digits, decimals, thousands commas, times,
 *    dates, phone "+", calculator expressions). Only the toolbar
 *    state and the verbatim strip slot use this.
 */
object TypingTokenLogic {

    private fun isMark(c: Char): Boolean =
        Character.getType(c).toByte() in listOf(
            Character.NON_SPACING_MARK,
            Character.COMBINING_SPACING_MARK,
            Character.ENCLOSING_MARK
        )

    /** Letters/digits/marks of any script (Myanmar digits are Nd). */
    private fun isCore(c: Char): Boolean =
        c.isLetterOrDigit() || isMark(c) || c == '\'' || c == '_'

    /** Separators that join two halves of one typed token:
     *  12.5 · 1,000 · 12:30 · 2026-12-20 · 12+3 · 12/5 · and/or. */
    private val INTERNAL_SEPARATORS = setOf(
        '.', ',', ':', '/', '-', '+', '*', '×', '÷', '^'
    )

    /** After ။ / ၊ the next word has not started yet. */
    private fun endedSentence(before: String): Boolean {
        val trimmed = before.trimEnd()
        return trimmed.endsWith("။") || trimmed.endsWith("၊")
    }

    /**
     * The letters-only word at the cursor (dictionary/autocorrect/
     * learning). Unchanged from the pre-v1.90 service regex:
     * script-agnostic letters + combining marks + apostrophe.
     */
    fun currentWord(before: String): String {
        if (endedSentence(before)) return ""
        return Regex("[\\p{L}\\p{M}']+$").find(before)?.value ?: ""
    }

    /**
     * The full token being typed at the cursor, digits included.
     * Empty when nothing is being typed (start, after a space, or
     * after sentence punctuation following a word: "hello." /
     * "hello," end the token, exactly like before).
     *
     * A trailing separator only continues the token when it follows
     * a digit — "12." / "12+" / "12:" are mid-number, the toolbar
     * must not flicker back for one keystroke — and a trailing
     * "%" / "=" only after a digit ("50%", "12+3=").
     */
    fun currentToken(before: String): String {
        if (before.isEmpty() || endedSentence(before)) return ""
        var end = before.length
        val last = before[end - 1]
        if (last == '%' || last == '=') {
            // Only a number/expression suffix, never "hello=".
            if (end < 2 || !before[end - 2].isDigit()) return ""
            end--
        } else if (last in INTERNAL_SEPARATORS) {
            // Mid-number separator ("12.", "12+"): token continues.
            // After a letter it ends the token ("hello.").
            if (end < 2 || !before[end - 2].isDigit()) return ""
            end--
        } else if (!isCore(last)) {
            return ""
        }
        var start = end
        while (start > 0) {
            val c = before[start - 1]
            when {
                isCore(c) -> start--
                c in INTERNAL_SEPARATORS && start >= 2 &&
                    isCore(before[start - 2]) -> start--
                else -> break
            }
        }
        // Leading phone/negative sign: "+974…", "-5" — only when it
        // starts the token (start of text, after space or "("),
        // never stealing the minus of "3-5" (already internal).
        if (start > 0 && (before[start - 1] == '+' ||
                before[start - 1] == '-') &&
            start < end && before[start].isDigit() &&
            (start < 2 || before[start - 2].isWhitespace() ||
                before[start - 2] == '(')
        ) {
            start--
        }
        return before.substring(start, before.length)
    }

    fun containsDigit(token: String): Boolean = token.any { it.isDigit() }

    /**
     * The verbatim centre-slot text for a number/mixed token, or
     * null when normal dictionary suggestions apply. Mirrors the
     * text behaviour: while typing, the strip shows the typed
     * token itself (bold centre) instead of a blank strip.
     * "123" / "၁၂၃" / "12.5" / "abc123" -> themselves;
     * "hello" / "123abc" -> null (letters drive suggestions).
     */
    fun verbatimToken(before: String): String? {
        val token = currentToken(before)
        if (token.isEmpty() || !containsDigit(token)) return null
        return if (currentWord(before).isEmpty()) token else null
    }

    /**
     * Whether autocorrect / shortcut expansion / learning may act
     * on the word at the cursor. Never for a token containing a
     * digit: "123abc" must not autocorrect its tail, and amounts /
     * phone numbers must never be learned as words.
     */
    fun wordActionAllowed(before: String): Boolean =
        currentWord(before).isNotEmpty() &&
            !containsDigit(currentToken(before))

    /**
     * Gboard toolbar state: while a token (word OR number) is being
     * typed on the normal keyboard, tool buttons yield to the
     * suggestion strip (Edit + ⋯ stay, handled by the service).
     * The moment the token ends — space, delete to empty, panel,
     * login/PC field, selection, capture mode — tools come back.
     */
    fun toolsHidden(
        before: String,
        panelKeyboard: Boolean,
        pcMode: Boolean,
        fieldLogin: Boolean,
        voiceActive: Boolean,
        suggestionsEnabled: Boolean,
        captureActive: Boolean,
        hasSelection: Boolean
    ): Boolean =
        panelKeyboard && !pcMode && !fieldLogin && !voiceActive &&
            suggestionsEnabled && !captureActive && !hasSelection &&
            currentToken(before).isNotEmpty()
}
