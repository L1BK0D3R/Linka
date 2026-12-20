package com.han.linka

/**
 * Pure decision logic for the toolbar PC-layout toggle (v1.91, Han:
 * "make pc button in toolbar to on/of pc layout"). Kept Android-free
 * so tests/PcToggleLogicTest.kt can simulate every toggle sequence
 * on the plain JVM before pushing.
 *
 * The PC button always sits on the main toolbar row (v1.93, Han:
 * "pc button on toolbar is on show pc layout and off [normal]"):
 * ON (solid accent) = the PC board is showing, OFF (plain) = the
 * normal English/မြန်မာ keyboard is showing, one tap flips between
 * them, and turning it off returns to the language the user was on
 * before (English or မြန်မာ), not always English. It is never
 * hidden in the ⋯ overflow and cannot be unpinned in Settings.
 */
object PcToggleLogic {

    /** Toolbar tool id; must stay in Prefs.TOOLBAR_TOOL_IDS and the
     *  service toolbar catalog. */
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
     * Whether the PC layout stays enabled/active after a tap lands
     * on [nextLanguage] (v1.94, Han: "button offရင် layout activeပါ
     * ဖယ်လိုက်" — off removes the layout's active state too).
     * ON keeps it enabled; OFF disables it entirely, so the PC
     * board also leaves the globe-key cycle and the Settings
     * "Computer (PC) layout" switch turns off — not just the
     * button highlight. Tapping ON again re-enables it.
     */
    fun layoutEnabledAfter(nextLanguage: String): Boolean =
        nextLanguage == "pc"

    /**
     * Toolbar buttons that stay visible while typing (suggestions
     * own the rest of the strip): Edit, ⋯, and now PC — the toggle
     * must stay one tap away mid-word, and when pinned it is not in
     * the ⋯ overflow to fall back on.
     */
    fun staysVisibleWhileTyping(toolId: String?): Boolean =
        toolId == "edit" || toolId == "more" || toolId == TOOL_ID

    /**
     * Main toolbar row tool ids, in order, with the PC button
     * guaranteed present (v1.93): a pinned PC keeps its chosen
     * position; an unpinned PC is appended. The row still respects
     * [maxTools] (Han's max-8 rule) — if 8 other tools were pinned,
     * the last non-PC tool drops to the ⋯ overflow instead of the
     * row growing to 9. Duplicates are removed.
     */
    fun mainRowToolIds(pinned: List<String>, maxTools: Int): List<String> {
        val max = maxTools.coerceAtLeast(1)
        val ids = pinned.distinct().toMutableList()
        if (TOOL_ID !in ids) ids.add(TOOL_ID)
        while (ids.size > max) {
            val drop = ids.indexOfLast { it != TOOL_ID }
            if (drop < 0) break
            ids.removeAt(drop)
        }
        return ids
    }

    /** ⋯ overflow tool ids: every catalog tool not on the main row.
     *  PC is on the main row by construction, so it never appears
     *  here — exactly one PC button exists, on the toolbar. */
    fun overflowToolIds(
        catalogIds: List<String>, mainRowIds: List<String>
    ): List<String> = catalogIds.filter { it !in mainRowIds }

    /** Button description naming the current state + tap result. */
    fun buttonDescription(pcOn: Boolean): String =
        if (pcOn) "PC layout on — tap for normal keyboard"
        else "PC layout off — tap to show PC layout"

    /** Diagnostic label for the last PC-button tap (Settings). */
    fun eventLabel(from: String, to: String): String =
        "$from -> $to"
}
