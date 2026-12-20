package com.han.linka

/**
 * Pure decision logic for the toolbar PC-layout toggle (v1.91, Han:
 * "make pc button in toolbar to on/of pc layout"). Kept Android-free
 * so tests/PcToggleLogicTest.kt can simulate every toggle sequence
 * on the plain JVM before pushing.
 *
 * The PC button is a normal pin-able toolbar tool (v1.95, Han:
 * "pc layout on off ခလုတ်ကို pin မထားနဲ့ always ငါလိုမှရွေ့မယ်" —
 * don't keep it always pinned, he'll move/pin it himself when he
 * needs it): it sits on the main row only if pinned in Settings,
 * otherwise it lives in the ⋯ overflow like every other tool.
 * ON (solid accent) = the PC board is showing, OFF (plain) = the
 * normal English/မြန်မာ keyboard is showing, one tap flips between
 * them, and turning it off returns to the language the user was on
 * before (English or မြန်မာ), not always English.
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
     * own the rest of the strip): Edit, ⋯, and PC when pinned —
     * the toggle stays one tap away mid-word; unpinned it is
     * reachable via ⋯, which itself stays visible.
     */
    fun staysVisibleWhileTyping(toolId: String?): Boolean =
        toolId == "edit" || toolId == "more" || toolId == TOOL_ID

    /**
     * Main toolbar row tool ids, in order: exactly the tools the
     * user pinned, nothing forced in (v1.95). PC is on the row
     * only when pinned (at its chosen position); unpinned it is
     * in the ⋯ overflow. Respects [maxTools] (max-8 rule) and
     * removes duplicates.
     */
    fun mainRowToolIds(pinned: List<String>, maxTools: Int): List<String> =
        pinned.distinct().take(maxTools.coerceAtLeast(0))

    /** ⋯ overflow tool ids: every catalog tool not on the main
     *  row — including PC when it isn't pinned. Exactly one PC
     *  button exists, on the row or in ⋯, never both. */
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
