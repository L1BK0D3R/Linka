package com.han.linka

/**
 * Adjustable panel heights (v2.61): every tool panel gets the same
 * drag handle the emoji/GIF panel and search results already had —
 * drag to resize, double-tap to reset — with the height persisted
 * per panel. The main keyboard deliberately has NO handle (the
 * docked drag bar was removed in v2.44 at Han's direction), and the
 * emoji panel keeps its existing absolute-height pref.
 *
 * Stored value is a delta in dp on top of each panel's default
 * content height (0 = default), so panels whose default already
 * includes keys underneath (dictionary, translate, notepad editor)
 * or extra rows (calculator) keep their tuned default and only
 * grow/shrink from there.
 */
object PanelHeightLogic {
    /** Drag handle strip height, same as emoji search (v2.16). */
    const val HANDLE_DP = BackPreserveLogic.SEARCH_HANDLE_DP

    /** How far a panel may shrink/grow from its default. Shrinking
     *  is capped so split panels never crush the keys under them. */
    const val MIN_DELTA_DP = -160
    const val MAX_DELTA_DP = 320

    /** Absolute floor for any panel's total content height. */
    const val MIN_TOTAL_DP = 180

    /** Panels with a drag handle. KEYBOARD excluded (no docked
     *  drag bar, v2.44); EMOJI excluded (own height pref, and its
     *  search mode resizes results separately, v2.16). */
    val ADJUSTABLE: List<Panel> = listOf(
        Panel.TOOLS, Panel.CLIPBOARD, Panel.AI, Panel.SAVED,
        Panel.EDIT, Panel.TRANSLATE, Panel.STICKER, Panel.PASSWORD,
        Panel.DUCK, Panel.NOTEPAD, Panel.DICTIONARY,
        Panel.SNIPPETS, Panel.CALCULATOR, Panel.UNITS
    )

    fun isAdjustable(panel: Panel): Boolean = panel in ADJUSTABLE

    /** SharedPreferences / backup key for a panel's height delta. */
    fun prefKey(panel: Panel): String =
        "panel_height_delta_${panel.name.lowercase()}_dp"

    /** All backup keys, in panel order. */
    val PREF_KEYS: List<String> = ADJUSTABLE.map { prefKey(it) }

    fun isPrefKey(key: String): Boolean = key in PREF_KEYS

    /** Sanitise a stored/imported delta. */
    fun clampedDelta(deltaDp: Int): Int =
        deltaDp.coerceIn(MIN_DELTA_DP, MAX_DELTA_DP)

    /**
     * Total content height for a panel: default + handle strip +
     * saved delta, clamped so it never goes below [MIN_TOTAL_DP]
     * and never above [maxTotalDp] — except the default itself is
     * never shrunk by the max clamp (landscape defaults can exceed
     * a portrait-derived cap; only a negative delta shrinks).
     */
    fun totalHeightDp(defaultDp: Int, savedDeltaDp: Int, maxTotalDp: Int): Int {
        val base = defaultDp + HANDLE_DP
        val max = maxOf(base, maxTotalDp)
        val min = minOf(base, maxOf(MIN_TOTAL_DP, base + MIN_DELTA_DP))
        return (base + clampedDelta(savedDeltaDp)).coerceIn(min, max)
    }

    /** Smallest total the drag may reach for this default. */
    fun minTotalDp(defaultDp: Int): Int =
        totalHeightDp(defaultDp, MIN_DELTA_DP, Int.MAX_VALUE)

    /** Largest total the drag may reach for this default/screen. */
    fun maxTotalDp(defaultDp: Int, screenMaxDp: Int): Int =
        totalHeightDp(defaultDp, MAX_DELTA_DP, screenMaxDp)

    /** Delta to persist for a dragged [totalDp]. */
    fun deltaForTotal(defaultDp: Int, totalDp: Int): Int =
        clampedDelta(totalDp - defaultDp - HANDLE_DP)
}
