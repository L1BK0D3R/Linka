package com.han.linka

/**
 * System-back behaviour (v2.15): in emoji/GIF search, back first
 * collapses only the keys area — the search field, chips and results
 * stay on screen, and tapping the field (or the show-keyboard bar)
 * brings the keys back. Back again (keys already collapsed), or back
 * in any other panel/capture, hides the IME only and keeps the state,
 * so reopening in the same field returns to it. Leaving a
 * panel/search is the explicit ✕ / ‹ inside the panel, never system
 * back. A transient overlay (alternates / skin tones) still closes
 * in place on back.
 */
object BackPreserveLogic {
    enum class Action { HIDE_OVERLAY, COLLAPSE_SEARCH_KEYS, HIDE_IME_PRESERVE, SYSTEM_HIDE }

    fun backAction(
        overlayOpen: Boolean,
        panelOrCaptureOpen: Boolean,
        searchKeysVisible: Boolean = false
    ): Action = when {
        overlayOpen -> Action.HIDE_OVERLAY
        searchKeysVisible -> Action.COLLAPSE_SEARCH_KEYS
        panelOrCaptureOpen -> Action.HIDE_IME_PRESERVE
        else -> Action.SYSTEM_HIDE
    }

    // Emoji/GIF search results height (v2.16): drag the handle at the
    // top of search, same as the emoji panel; double-tap resets.
    const val SEARCH_HANDLE_DP = 24
    const val SEARCH_HEADER_DP = 46
    const val SEARCH_CHIPS_DP = 40
    const val SEARCH_RESULTS_DEFAULT_DP = 156
    const val SEARCH_RESULTS_MIN_DP = 104
    const val SEARCH_RESULTS_MAX_DP = 560
    const val SEARCH_SHOW_BAR_DP = 48

    /** Saved 0 = default; always inside [min, maxDp]. */
    fun clampedSearchResultsHeightDp(savedDp: Int, maxDp: Int): Int {
        val max = maxDp.coerceIn(SEARCH_RESULTS_MIN_DP, SEARCH_RESULTS_MAX_DP)
        return if (savedDp <= 0) SEARCH_RESULTS_DEFAULT_DP.coerceAtMost(max)
            else savedDp.coerceIn(SEARCH_RESULTS_MIN_DP, max)
    }

    /**
     * Largest results height that still fits [availableDp] (safe IME
     * space) once the toolbar, handle/header/chips and the keys (or
     * collapsed show-keyboard bar) are reserved. Collapsed keys free
     * far more room, so results can grow taller there; the saved
     * height itself is shared and simply clamps per state.
     */
    fun searchResultsMaxDp(
        availableDp: Int, toolbarDp: Int,
        panelHeightDp: Int, keysCollapsed: Boolean
    ): Int {
        val keys = if (keysCollapsed) SEARCH_SHOW_BAR_DP else panelHeightDp
        val room = availableDp - toolbarDp - SEARCH_HANDLE_DP -
            SEARCH_HEADER_DP - SEARCH_CHIPS_DP - keys
        return room.coerceIn(SEARCH_RESULTS_MIN_DP, SEARCH_RESULTS_MAX_DP)
    }

    /**
     * Emoji/GIF search split height: drag handle + header + chips +
     * (adjustable) results above either the full keyboard or, when
     * the keys are collapsed, a 48dp show-keyboard bar. Results keep
     * their height either way — collapsing shrinks the IME, not the
     * results.
     */
    fun searchContentHeightDp(
        panelHeightDp: Int, keysCollapsed: Boolean,
        resultsHeightDp: Int = SEARCH_RESULTS_DEFAULT_DP
    ): Int = SEARCH_HANDLE_DP + SEARCH_HEADER_DP + SEARCH_CHIPS_DP +
        resultsHeightDp + if (keysCollapsed) SEARCH_SHOW_BAR_DP else panelHeightDp

    /** Identity of the field the preserved state belongs to. */
    fun editorKey(packageName: String?, fieldId: Int, inputType: Int): String? {
        val pkg = packageName?.takeIf { it.isNotBlank() } ?: return null
        // Class+variation only: apps toggle flags (cap-sentences etc.)
        // between opens of the same field.
        return "$pkg|$fieldId|${inputType and 0x00000fff}"
    }

    /**
     * Restore only into the same field (or a restart of the same input
     * session), and never into a password / no-learning field.
     */
    fun shouldRestore(
        preservedKey: String?,
        currentKey: String?,
        restarting: Boolean,
        incognitoField: Boolean
    ): Boolean {
        if (preservedKey == null || incognitoField) return false
        return restarting || preservedKey == currentKey
    }
}
