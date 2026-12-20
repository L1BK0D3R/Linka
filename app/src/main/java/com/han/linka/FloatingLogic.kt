package com.han.linka

/**
 * Pure geometry for Gboard-style floating mode (v1.98): where the
 * keyboard card sits inside the (full-screen, transparent) IME
 * window, how wide it is, and how tall its keys are scaled.
 * Kept Android-free so drag/resize/clamp behaviour is unit-tested
 * with simulated gestures before pushing (Han: test properly).
 * All values are dp; -1 / 0 in prefs means "use the default".
 */
object FloatingLogic {
    const val MIN_WIDTH_DP = 240
    const val MAX_WIDTH_DP = 460
    const val MIN_SCALE = 70
    const val MAX_SCALE = 130
    const val MARGIN_DP = 4
    /** Drag-handle bar height shown above the toolbar while floating. */
    const val HANDLE_DP = 30

    data class Frame(
        val xDp: Int, val yDp: Int,
        val widthDp: Int, val scalePercent: Int
    )

    fun clampScale(scale: Int): Int = scale.coerceIn(MIN_SCALE, MAX_SCALE)

    fun clampWidth(widthDp: Int, screenWidthDp: Int): Int {
        val maxW = minOf(MAX_WIDTH_DP, screenWidthDp - MARGIN_DP * 2)
            .coerceAtLeast(120)
        val minW = minOf(MIN_WIDTH_DP, maxW)
        return widthDp.coerceIn(minW, maxW)
    }

    /** First-time width: most of the screen, like Gboard's default. */
    fun defaultWidth(screenWidthDp: Int): Int =
        clampWidth((screenWidthDp * 0.88f).toInt(), screenWidthDp)

    fun clampX(xDp: Int, widthDp: Int, screenWidthDp: Int): Int =
        xDp.coerceIn(MARGIN_DP,
            (screenWidthDp - widthDp - MARGIN_DP).coerceAtLeast(MARGIN_DP))

    fun clampY(yDp: Int, heightDp: Int, screenHeightDp: Int): Int =
        yDp.coerceIn(MARGIN_DP,
            (screenHeightDp - heightDp - MARGIN_DP).coerceAtLeast(MARGIN_DP))

    /**
     * Resolve saved prefs into a concrete frame. Unset width (->
     * 88% of screen), x (-> centred) and y (-> resting just above
     * the bottom, like Gboard) get defaults; everything is clamped
     * so rotation / a smaller screen can never strand the card
     * off-screen where it cannot be dragged back.
     */
    fun resolve(
        screenWidthDp: Int, screenHeightDp: Int, cardHeightDp: Int,
        savedWidthDp: Int, savedXDp: Int, savedYDp: Int, savedScale: Int
    ): Frame {
        val width = if (savedWidthDp > 0) clampWidth(savedWidthDp, screenWidthDp)
            else defaultWidth(screenWidthDp)
        val x = if (savedXDp >= 0) clampX(savedXDp, width, screenWidthDp)
            else clampX((screenWidthDp - width) / 2, width, screenWidthDp)
        val y = if (savedYDp >= 0) clampY(savedYDp, cardHeightDp, screenHeightDp)
            else clampY(screenHeightDp - cardHeightDp - 16,
                cardHeightDp, screenHeightDp)
        return Frame(x, y, width, clampScale(savedScale))
    }

    /** Drag the handle by (dxDp, dyDp); card stays fully on screen. */
    fun moved(
        frame: Frame, dxDp: Int, dyDp: Int,
        screenWidthDp: Int, screenHeightDp: Int, cardHeightDp: Int
    ): Frame = frame.copy(
        xDp = clampX(frame.xDp + dxDp, frame.widthDp, screenWidthDp),
        yDp = clampY(frame.yDp + dyDp, cardHeightDp, screenHeightDp)
    )

    /**
     * Drag the resize grip by (dxDp, dyDp): horizontal drag sets
     * the card width, vertical drag scales key height (2dp of drag
     * = 1%). Growing wider near the right edge shifts the card
     * left instead of pushing it off screen.
     */
    fun resized(
        frame: Frame, dxDp: Int, dyDp: Int,
        screenWidthDp: Int, screenHeightDp: Int, cardHeightDp: Int
    ): Frame {
        val width = clampWidth(frame.widthDp + dxDp, screenWidthDp)
        return Frame(
            xDp = clampX(frame.xDp, width, screenWidthDp),
            yDp = clampY(frame.yDp, cardHeightDp, screenHeightDp),
            widthDp = width,
            scalePercent = clampScale(frame.scalePercent + dyDp / 2)
        )
    }

    /** Panel/key height under the floating scale. */
    fun scaledHeight(baseHeightDp: Int, scalePercent: Int): Int =
        (baseHeightDp * clampScale(scalePercent) / 100f).toInt()
            .coerceAtLeast(120)
}
