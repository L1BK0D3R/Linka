package com.han.linka

/**
 * Pure decision logic for the toolbar PC-layout toggle (v1.91, Han:
 * "make pc button in toolbar to on/of pc layout"). Kept Android-free
 * so tests/PcToggleLogicTest.kt can simulate every toggle sequence
 * on the plain JVM before pushing.
 *
 * The PC button is a normal pin-able toolbar tool ("pc" in
 * Prefs.TOOLBAR_TOOL_IDS): pinned it sits in the main row, unpinned
 * it lives in the ⋯ overflow — either way one tap toggles the PC
 * board on/off, and turning it off returns to the language the user
 * was on before (English or မြန်မာ), not always English.
 */
object PcToggleLogic {

    /** Toolbar tool id; must stay in Prefs.TOOLBAR_TOOL_IDS and the
     *  service toolbar catalog, or pinning silently drops it. */
    const val TOOL_ID: String = "pc"

    /** Languages the toggle can return to (never "pc" itself). */
    fun normalizeReturn(language: String?): String =
        if (language == "my") "my" else "en"

    /**
     * Language to remember as the return target when leaving
     * [current] for the PC board, or null when [current] is already
     * PC / unknown (keep the previously remembered language).
     */
    fun rememberReturn(current: String): String? =
        if (current == "en" || current == "my") current else null

    /** True while the PC board is the active layout. */
    fun isOn(language: String, pcLayoutEnabled: Boolean): Boolean =
        language == "pc" && pcLayoutEnabled

    /**
     * Next language after one tap of the PC button: on -> the
     * remembered return language; off (incl. the inconsistent
     * language=="pc" but layout disabled state) -> "pc".
     */
    fun toggledLanguage(
        current: String, pcLayoutEnabled: Boolean, returnLanguage: String?
    ): String =
        if (isOn(current, pcLayoutEnabled)) normalizeReturn(returnLanguage)
        else "pc"

    /**
     * Toolbar buttons that stay visible while typing (suggestions
     * own the rest of the strip): Edit, ⋯, and now PC — the toggle
     * must stay one tap away mid-word, and when pinned it is not in
     * the ⋯ overflow to fall back on.
     */
    fun staysVisibleWhileTyping(toolId: String?): Boolean =
        toolId == "edit" || toolId == "more" || toolId == TOOL_ID

    /** Diagnostic label for the last PC-button tap (Settings). */
    fun eventLabel(from: String, to: String): String =
        "$from -> $to"
}
