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

    /**
     * Emoji/GIF search split height: header 46 + chips 40 + results
     * 156 above either the full keyboard or, when the keys are
     * collapsed, a 48dp show-keyboard bar. Results keep their height
     * either way — collapsing shrinks the IME, not the results.
     */
    fun searchContentHeightDp(panelHeightDp: Int, keysCollapsed: Boolean): Int =
        46 + 40 + 156 + if (keysCollapsed) 48 else panelHeightDp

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
