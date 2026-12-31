package com.han.linka

/**
 * Selection actions (v2.38, WMKeyboard-style): while text is
 * selected in the host app, the suggestion strip becomes an action
 * bar. The everyday edits always show; context actions (Call /
 * Message for a phone number, Email for an address, Open for a
 * link, Dictionary for a single word) appear only when the
 * selection's shape calls for them. Pure logic, unit-tested.
 */
object SelectionActionsLogic {

    enum class Action {
        SELECT_ALL, CALL, MESSAGE, EMAIL, OPEN,
        COPY, CUT, PASTE, DELETE, SHARE,
        TRANSLATE, AI, DICTIONARY, SAVE_NOTE
    }

    /** Above this the keyboard does not read/act on the text itself;
     *  only the editor-carried edits remain (same cap as WM). */
    const val MAX_READ_CHARS = 4_000

    /** Dictionary lookup only makes sense for a word/short phrase. */
    const val MAX_DICTIONARY_CHARS = 40

    private val EMAIL = Regex(
        """(?i)[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}""")
    private val URL = Regex(
        """(?i)(https?://|www\.)[^\s]+""")
    // Digits with the usual phone punctuation; Myanmar digits count.
    private val PHONE_CHARS = Regex("""^[+()\-.\s0-9၀-၉]+$""")

    /** Trimmed selection, or "" when there is nothing to act on. */
    fun cleaned(selected: String?): String = selected?.trim().orEmpty()

    fun isEmail(text: String): Boolean = EMAIL.matches(text)

    fun isUrl(text: String): Boolean = URL.matches(text)

    private val DATE_LIKE = Regex("""^\d{1,2}[-.]\d{1,2}[-.]\d{2,4}$""")

    /** Phone-shaped: only phone characters and 7–15 digits (ITU max). */
    fun isPhone(text: String): Boolean {
        if (DATE_LIKE.matches(text)) return false
        if (!PHONE_CHARS.matches(text)) return false
        val digits = text.count { it.isDigit() || it in '၀'..'၉' }
        return digits in 7..15
    }

    /** Digits-only form for tel:/smsto: (Myanmar digits → ASCII). */
    fun phoneDigits(text: String): String = buildString {
        for (c in text) {
            when {
                c == '+' && isEmpty() -> append(c)
                c.isDigit() -> append(c)
                c in '၀'..'၉' -> append('0' + (c - '၀'))
            }
        }
    }

    /** Openable URL: www. selections gain a scheme. */
    fun openUrl(text: String): String =
        if (text.startsWith("www.", ignoreCase = true)) "https://$text"
        else text

    /** Single word / short phrase the dictionary can look up. */
    fun dictionaryWord(text: String): Boolean =
        text.isNotEmpty() && text.length <= MAX_DICTIONARY_CHARS &&
            !text.contains('\n') &&
            text.split(Regex("""\s+""")).size <= 2 &&
            text.any { it.isLetter() } &&
            !isEmail(text) && !isUrl(text) && !isPhone(text)

    /**
     * Ordered actions for [selected] (raw, untrimmed). Empty when
     * nothing is selected. [hasClipboard] gates Paste.
     */
    fun actionsFor(selected: String?, hasClipboard: Boolean): List<Action> {
        val text = cleaned(selected)
        if (text.isEmpty()) return emptyList()
        val out = mutableListOf(Action.SELECT_ALL)
        if (text.length > MAX_READ_CHARS) {
            // Too long to read: editor-carried edits only.
            out += Action.COPY
            out += Action.CUT
            if (hasClipboard) out += Action.PASTE
            out += Action.DELETE
            return out
        }
        when {
            isPhone(text) -> { out += Action.CALL; out += Action.MESSAGE }
            isEmail(text) -> out += Action.EMAIL
            isUrl(text) -> out += Action.OPEN
        }
        out += Action.COPY
        out += Action.CUT
        if (hasClipboard) out += Action.PASTE
        out += Action.DELETE
        out += Action.SHARE
        out += Action.TRANSLATE
        out += Action.AI
        if (dictionaryWord(text)) out += Action.DICTIONARY
        out += Action.SAVE_NOTE
        return out
    }

    fun label(action: Action): String = when (action) {
        Action.SELECT_ALL -> "Select all"
        Action.CALL -> "Call"
        Action.MESSAGE -> "Message"
        Action.EMAIL -> "Email"
        Action.OPEN -> "Open"
        Action.COPY -> "Copy"
        Action.CUT -> "Cut"
        Action.PASTE -> "Paste"
        Action.DELETE -> "Delete"
        Action.SHARE -> "Share"
        Action.TRANSLATE -> "Translate"
        Action.AI -> "AI"
        Action.DICTIONARY -> "Dictionary"
        Action.SAVE_NOTE -> "Save note"
    }
}
