package com.han.linka

/** Double-tap alternate policy for phone keyboard keys. */
object KeyDoubleTapLogic {
    /**
     * Only Myanmar combining/sign keys may swap to their alternate on a
     * quick double tap. Latin letters always repeat; their alternates are
     * available through the long-press popup.
     */
    fun shouldSwap(
        isMyanmarSign: Boolean,
        hasAlternate: Boolean,
        previousMatches: Boolean,
        withinWindow: Boolean
    ): Boolean = isMyanmarSign && hasAlternate && previousMatches && withinWindow
}
