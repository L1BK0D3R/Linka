package com.han.linka

/**
 * How much bottom padding the DOCKED keyboard wrapper actually needs
 * for the navigation bar.
 *
 * The reported navigation-bar inset is the height of the nav-bar
 * region, NOT proof that the IME window overlaps it. Linka never
 * opts into drawing behind the nav bar (no decorFitsSystemWindows
 * = false, no LAYOUT_HIDE_NAVIGATION), so on a normal docked IME
 * window the system already places the window ABOVE the nav bar
 * (AOSP ThemedNavBarKeyboard's SYSTEM_OWNED mode). Padding by the
 * full reported inset there double-counts the nav bar and leaves a
 * blank band between the keys and the nav bar.
 *
 * On devices/versions where the IME window really does extend
 * behind the nav bar, the overlap is the full inset and the padding
 * is still applied in full. Measuring the real overlap handles
 * gesture and 3-button navigation, split-screen (window bottom
 * above the nav region -> 0) and both window placements without a
 * device-specific offset.
 */
object NavInsetLogic {
    fun dockedBottomPaddingPx(
        navInsetPx: Int,
        windowBottomOnScreenPx: Int,
        displayHeightPx: Int
    ): Int {
        if (navInsetPx <= 0 || displayHeightPx <= 0 ||
            windowBottomOnScreenPx <= 0) return 0
        val navRegionTopPx = displayHeightPx - navInsetPx
        val overlapPx = windowBottomOnScreenPx - navRegionTopPx
        return overlapPx.coerceIn(0, navInsetPx)
    }
}
