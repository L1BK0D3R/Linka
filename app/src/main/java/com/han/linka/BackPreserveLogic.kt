package com.han.linka

/**
 * System-back behaviour (v2.14): back hides the IME only and keeps
 * whatever panel/search/capture was open (emoji/GIF search results,
 * note editor, translate, language picker), so reopening in the same
 * field returns to it. Leaving a panel/search is the explicit ✕ / ‹
 * inside the panel, never system back. The only thing back still
 * closes in place is a transient overlay (alternates / skin tones).
 */
object BackPreserveLogic {
    enum class Action { HIDE_OVERLAY, HIDE_IME_PRESERVE, SYSTEM_HIDE }

    fun backAction(overlayOpen: Boolean, panelOrCaptureOpen: Boolean): Action = when {
        overlayOpen -> Action.HIDE_OVERLAY
        panelOrCaptureOpen -> Action.HIDE_IME_PRESERVE
        else -> Action.SYSTEM_HIDE
    }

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
