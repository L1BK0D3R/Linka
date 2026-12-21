package com.han.linka

/**
 * Docked keyboard bottom padding from REAL window geometry.
 *
 * Why the first fix changed nothing on device: it derived the
 * nav-region top from maximumWindowMetrics.bounds.height()
 * (not guaranteed to be full display height; it can exclude
 * system bars) and the window bottom from the wrapper, whose
 * height already includes the padding being computed. If the
 * metrics height excluded the nav bar, navTop was computed one
 * nav-height too high, overlap always equalled the full inset,
 * and full padding re-applied itself forever — a self-sustaining
 * double-count unit tests with hand-fed display height missed.
 *
 * This version takes nav-bar top from the decor view's visible
 * display frame and window bottom from the decor view (screen
 * coords, system-measured, independent of wrapper padding).
 * Padding grows the bottom-anchored window upward; its bottom
 * does not move, so repeated callbacks are idempotent.
 *
 * Gesture vs 3-button: gesture nav is a transparent pill —
 * Gboard draws the bottom row into it, leaving only root padding
 * below the keys; padding the full gesture inset is exactly the
 * reported gap. 3-button nav buttons are tappable elements keys
 * must never overlap, so full measured overlap is padded.
 * Classification uses mandatorySystemGestures/tappableElement
 * insets, not a hardcoded height threshold.
 */
object NavInsetLogic {
    fun isGestureNav(gestureInsetPx: Int, tappableInsetPx: Int): Boolean =
        gestureInsetPx > 0 && tappableInsetPx <= 0

    fun dockedBottomPaddingPx(
        navInsetPx: Int,
        windowBottomOnScreenPx: Int,
        navTopOnScreenPx: Int,
        gestureInsetPx: Int,
        tappableInsetPx: Int
    ): Int {
        if (navInsetPx <= 0 || windowBottomOnScreenPx <= 0 ||
            navTopOnScreenPx <= 0) return 0
        if (isGestureNav(gestureInsetPx, tappableInsetPx)) return 0
        // Ambiguous frame (visible frame includes nav area, or
        // window docked exactly adjacent): never risk covering
        // 3-button nav buttons; pad full inset as safe fallback.
        if (tappableInsetPx > 0 &&
            navTopOnScreenPx == windowBottomOnScreenPx) return navInsetPx
        return (windowBottomOnScreenPx - navTopOnScreenPx)
            .coerceIn(0, navInsetPx)
    }

    fun gapPx(navTopOnScreenPx: Int, lastRowBottomOnScreenPx: Int): Int =
        navTopOnScreenPx - lastRowBottomOnScreenPx

    fun totalBottomSpacingPx(
        wrapperPadPx: Int, rootPadPx: Int, keyMarginPx: Int
    ): Int = wrapperPadPx + rootPadPx + keyMarginPx
}
