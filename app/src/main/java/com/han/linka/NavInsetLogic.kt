package com.han.linka

/**
 * Docked keyboard bottom padding from REAL window geometry.
 *
 * Regression this fixes: docked mode opts into drawing behind
 * the navigation bar (setDecorFitsSystemWindows(false)), so the
 * IME window bottom is the screen bottom — but the previous
 * logic returned ZERO padding whenever the insets classified as
 * gesture navigation (mandatorySystemGestures > 0,
 * tappableElement == 0). With no wrapper pad, the last key row
 * sat only root padding (7dp) + key margin (3dp) above the
 * screen bottom, i.e. BELOW nav-bar top by
 * (navInset - 10dp): keys visibly underneath the navigation
 * bar. Gesture nav does NOT mean zero padding once the window
 * draws behind the bar; Gboard-like spacing is keys ending a
 * small gap ABOVE nav-bar top, not inside the pill area.
 * The same zero-pad path also fired if an OEM reported
 * tappableElement == 0 in 3-button mode, burying keys deeper.
 *
 * Correct geometry (all screen coords, px):
 *   navTop       = screenBottom - navInset
 *   overlap      = windowBottom - navTop, clamped 0..navInset
 *   wrapper pad  = overlap
 *   last row     = windowBottom - pad - rootPad - keyMargin
 *   gap to navTop = rootPad + keyMargin  (~10dp, both nav modes)
 *
 * - Window behind nav bar (decorFits=false took effect):
 *   overlap == navInset, pad == navInset, keys ~10dp above
 *   nav-bar top. This is the canonical edge-to-edge inset pad,
 *   applied exactly once (wrapper only; root 7dp is the gap).
 * - Window kept above nav bar by the system (decorFits ignored
 *   / OEM IME placement): windowBottom == navTop, overlap 0,
 *   pad 0 — no double-count, same ~10dp gap. This was the
 *   original v1.97 excessive-gap case and stays fixed.
 * - Split-screen / window ending above nav region: pad 0.
 * - Pre-layout / unknown geometry: provisional pad = navInset
 *   (keys can never start behind the bar); the layout listener
 *   recomputes from real bounds and converges, because padding
 *   grows the bottom-anchored window upward — windowBottom and
 *   screenBottom do not move, so repeated updates idempotent.
 *
 * navTop is derived from screenBottom - navInset, NOT from
 * getWindowVisibleDisplayFrame().bottom: that frame's bottom
 * is not guaranteed to be nav-bar top once decorFits=false
 * (it can include the nav area, which made overlap read 0
 * while the window was behind the bar). Screen bottom is
 * measured in the service as the max of real display size,
 * maximum window metrics, display metrics and decor bottom,
 * so an under-reporting source cannot shrink it below the
 * true screen bottom; the cap at navInset bounds any error.
 */
object NavInsetLogic {
    fun dockedBottomPaddingPx(
        navInsetPx: Int,
        windowBottomOnScreenPx: Int,
        screenBottomOnScreenPx: Int
    ): Int {
        if (navInsetPx <= 0) return 0
        // Unknown geometry: pad the full inset provisionally so
        // keys never render behind the bar; layout recomputes.
        if (windowBottomOnScreenPx <= 0 ||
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
