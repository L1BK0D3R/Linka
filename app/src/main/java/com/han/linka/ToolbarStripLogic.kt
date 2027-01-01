package com.han.linka

/**
 * Pure toolbar placement decisions (v2.45 audit), split out of the
 * IME service so they can be unit-tested on a plain JVM.
 *
 * The audit found three placement inconsistencies:
 *  - Floating mode sized toolbar buttons from the full screen width,
 *    so a narrow floating card clipped the ⋯ button / squeezed the
 *    suggestion strip when many tools were pinned.
 *  - The autofill chip row was always inserted at root index 1,
 *    which in floating mode is between the drag handle and the
 *    toolbar instead of under the toolbar.
 *  - Word suggestions / paste / calculator / PC state chips leaked
 *    into the strip above open tool panels (the selection bar was
 *    already keyboard-only; the rest were not).
 */
object ToolbarStripLogic {

    /**
     * Button slot width so pinned tools + ⋯ (+ the typing
     * hide/unhide chevron) fit the width actually available:
     * the floating card width in floating mode, the screen width
     * docked. Root padding (5+5) + row padding (6+6) = 22dp and
     * each button carries 1+1dp margins.
     */
    fun buttonDp(
        availableWidthDp: Int,
        pinnedCount: Int,
        typing: Boolean,
        iconSizeDp: Int
    ): Int {
        val slots = (pinnedCount + 1 + if (typing) 1 else 0)
            .coerceAtLeast(1)
        return minOf(
            iconSizeDp + 24,
            (availableWidthDp - 22) / slots - 2
        ).coerceAtLeast(28)
    }

    /** Root index for a fresh autofill row: directly under the
     *  toolbar — index 2 floating (drag handle, toolbar, row),
     *  index 1 docked (toolbar, row). */
    fun autofillRowIndex(floating: Boolean): Int =
        if (floating) 2 else 1

    /**
     * Suggestion-strip content (words, paste, calculator, currency,
     * email, PC state, incognito note) belongs to the plain
     * keyboard only. Open tool panels have their own headers and
     * actions; search/capture/autofill strips are handled before
     * this gate in the service.
     */
    fun stripSuggestionsAllowed(panelKeyboard: Boolean): Boolean =
        panelKeyboard
}
