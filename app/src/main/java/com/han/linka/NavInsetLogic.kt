package com.han.linka

/**
 * Docked keyboard bottom padding from REAL window geometry.
 *
 * Placement contract (evidence from device iterations):
 * - v1.97: decorFits=true, system placed the IME window ABOVE
 *   the nav bar, but wrapper padded the full nav inset on top
 *   -> excessive gap (inset + ~10dp).
 * - v2 gap fix: decorFits=false + gesture pad 0 -> window
 *   behind the bar, bottom row underneath it.
 * - 27b4d51: decorFits=false + pad = measured overlap. Still
 *   overlapped on device. Why that was insufficient:
 *   1. Pad was computed from geometry that may not be final
 *      (decor not attached/laid out: location (0,0), measured
 *      keyboard height) -> windowBottom read mid-screen,
 *      overlap 0, pad 0. Nothing recomputed it afterwards:
 *      onWindowShown/refresh called
 *      applyFloatingPresentation(), a no-op when the mode had
 *      not changed, and wrapper layout bounds do not change
 *      when the window itself is positioned at the bottom.
 *   2. Inset came from navigationBars() alone via getInsets():
 *      that can under-report the gesture area (mandatory
 *      gestures larger) or report 0 while the bar is
 *      transiently hidden, so even a "correct" overlap pad
 *      could be too small.
 *   Correctness depended entirely on pad timing + inset
 *   reporting because the window drew behind the bar.
 *
 * Fix: belt and braces.
 * - Docked decorFits=true again: the SYSTEM reserves the nav
 *   area and places the window above it (v1.97 placement).
 *   Keys end rootPad+keyMargin (~10dp) above nav-bar top
 *   with pad 0, independent of timing/insets.
 * - Measured-overlap pad stays as a safety net: if an OEM
 *   still extends the window behind the bar, pad the actual
 *   overlap exactly once (wrapper only).
 * - Effective inset = max(navigationBars,
 *   mandatorySystemGestures, tappableElement), read ignoring
 *   visibility, so the gesture handle area is fully covered.
 * - Unknown/stale geometry pads the full effective inset
 *   provisionally; recompute hooks (insets, layout, every
 *   applyFloatingPresentation, posted onWindowShown and
 *   configuration change) settle it from real bounds.
 *
 * Geometry (screen coords, px):
 *   navTop        = screenBottom - effectiveInset
 *   overlap       = windowBottom - navTop, clamped 0..inset
 *   wrapper pad   = overlap (known geometry)
 *   last row      = windowBottom - pad - rootPad - keyMargin
 *   gap to navTop = rootPad + keyMargin (~10dp, both modes,
 *                   adjacent and behind-bar alike)
 * Split-screen (window ends above nav region): pad 0.
 * Repeated updates idempotent: padding grows the
 * bottom-anchored window upward; windowBottom/screenBottom
 * do not move, so the same pad is recomputed.
 */
object NavInsetLogic {
    /** Bottom safe-area inset the keys must stay above. */
    fun effectiveNavInsetPx(
        navigationBarsPx: Int,
        mandatoryGesturesPx: Int,
        tappableElementPx: Int
    ): Int = maxOf(
        navigationBarsPx, mandatoryGesturesPx, tappableElementPx, 0)

    fun dockedBottomPaddingPx(
        navInsetPx: Int,
        windowBottomOnScreenPx: Int,
        screenBottomOnScreenPx: Int,
        geometryKnown: Boolean = true
    ): Int {
        if (navInsetPx <= 0) return 0
        // Unknown/stale geometry: pad the full inset
        // provisionally so keys never render behind the bar;
        // recompute hooks settle it from real bounds.
        if (!geometryKnown || windowBottomOnScreenPx <= 0 ||
            screenBottomOnScreenPx <= 0) return navInsetPx
        val navTopPx = screenBottomOnScreenPx - navInsetPx
        return (windowBottomOnScreenPx - navTopPx)
            .coerceIn(0, navInsetPx)
    }

    fun navTopPx(screenBottomOnScreenPx: Int, navInsetPx: Int): Int =
        screenBottomOnScreenPx - navInsetPx

    fun gapPx(navTopOnScreenPx: Int, lastRowBottomOnScreenPx: Int): Int =
        navTopOnScreenPx - lastRowBottomOnScreenPx

    fun totalBottomSpacingPx(
        wrapperPadPx: Int, rootPadPx: Int, keyMarginPx: Int
    ): Int = wrapperPadPx + rootPadPx + keyMarginPx
}
