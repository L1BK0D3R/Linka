package com.han.linka

/**
 * Pure geometry for Gboard-style floating mode (v1.98): where the
 * keyboard card sits inside the (full-screen, transparent) IME
 * window, how wide it is, and how tall its keys are scaled.
 * Kept Android-free so drag/resize/clamp behaviour is unit-tested
 * with simulated gestures before pushing (Han: test properly).
 * All values are dp; -1 / 0 in prefs means "use the default".
 */
import kotlin.math.roundToInt

object FloatingLogic {
    const val MIN_WIDTH_DP = 240
    const val MAX_WIDTH_DP = 460
    const val MIN_SCALE = 70
    const val MAX_SCALE = 130
    const val MARGIN_DP = 4
    /** Drag-handle bar height shown above the toolbar while floating. */
    const val HANDLE_DP = 30
    /** Transparent margin around the card inside its own window so
     *  the card shadow is not clipped (Gboard-like). */
    const val SHADOW_DP = 8

    data class Frame(
        val xDp: Int, val yDp: Int,
        val widthDp: Int, val scalePercent: Int
    )

    fun clampScale(scale: Int): Int = scale.coerceIn(MIN_SCALE, MAX_SCALE)

    fun clampWidth(widthDp: Int, screenWidthDp: Int): Int {
        // Never wider than the (possibly split-screen) window,
        // even on a very narrow multi-window pane.
        val maxW = minOf(MAX_WIDTH_DP,
            (screenWidthDp - MARGIN_DP * 2).coerceAtLeast(1))
        val minW = minOf(MIN_WIDTH_DP, maxW)
        return widthDp.coerceIn(minW, maxW)
    }

    /** First-time width: most of the screen, like Gboard's default. */
    fun defaultWidth(screenWidthDp: Int): Int =
        clampWidth((screenWidthDp * 0.88f).toInt(), screenWidthDp)

    fun clampX(xDp: Int, widthDp: Int, screenWidthDp: Int): Int =
        xDp.coerceIn(MARGIN_DP,
            (screenWidthDp - widthDp - MARGIN_DP).coerceAtLeast(MARGIN_DP))

    fun clampY(yDp: Int, heightDp: Int, screenHeightDp: Int,
               safeTopDp: Int = 0, safeBottomDp: Int = 0): Int {
        val top = safeTopDp + MARGIN_DP
        val bottom = screenHeightDp - safeBottomDp - heightDp - MARGIN_DP
        return yDp.coerceIn(top, bottom.coerceAtLeast(top))
    }

    /**
     * Bottom padding for the docked keyboard so keys never sit
     * under the system navigation/gesture bar. The real inset wins;
     * when the system reports 0 (some OEM/Android-15 IME windows
     * never dispatch it) fall back to the framework nav-bar height,
     * capped so a 3-button bar height cannot leave a huge gap when
     * the IME was already placed above the bar.
     */
    fun dockedBottomPaddingDp(insetDp: Int, resourceNavDp: Int): Int =
        maxOf(insetDp, minOf(resourceNavDp, 28).coerceAtLeast(0))

    /**
     * Resolve saved prefs into a concrete frame. Unset width (->
     * 88% of screen), x (-> centred) and y (-> resting just above
     * the bottom, like Gboard) get defaults; everything is clamped
     * so rotation / a smaller screen can never strand the card
     * off-screen where it cannot be dragged back.
     */
    fun resolve(
        screenWidthDp: Int, screenHeightDp: Int, cardHeightDp: Int,
        savedWidthDp: Int, savedXDp: Int, savedYDp: Int, savedScale: Int,
        safeTopDp: Int = 0, safeBottomDp: Int = 0
    ): Frame {
        val width = if (savedWidthDp > 0) clampWidth(savedWidthDp, screenWidthDp)
            else defaultWidth(screenWidthDp)
        val x = if (savedXDp >= 0) clampX(savedXDp, width, screenWidthDp)
            else clampX((screenWidthDp - width) / 2, width, screenWidthDp)
        val y = if (savedYDp >= 0)
            clampY(savedYDp, cardHeightDp, screenHeightDp, safeTopDp, safeBottomDp)
            else clampY(screenHeightDp - safeBottomDp - cardHeightDp - 16,
                cardHeightDp, screenHeightDp, safeTopDp, safeBottomDp)
        return Frame(x, y, width, clampScale(savedScale))
    }

    /** Drag the handle by (dxDp, dyDp); card stays fully on screen. */
    fun moved(
        frame: Frame, dxDp: Int, dyDp: Int,
        screenWidthDp: Int, screenHeightDp: Int, cardHeightDp: Int,
        safeTopDp: Int = 0, safeBottomDp: Int = 0
    ): Frame = frame.copy(
        xDp = clampX(frame.xDp + dxDp, frame.widthDp, screenWidthDp),
        yDp = clampY(frame.yDp + dyDp, cardHeightDp, screenHeightDp,
            safeTopDp, safeBottomDp)
    )

    /**
     * Drag the resize grip by (dxDp, dyDp): horizontal drag sets
     * the card width, vertical drag scales key height (2dp of drag
     * = 1%). Growing wider near the right edge shifts the card
     * left instead of pushing it off screen.
     */
    fun resized(
        frame: Frame, dxDp: Int, dyDp: Int,
        screenWidthDp: Int, screenHeightDp: Int, cardHeightDp: Int,
        safeTopDp: Int = 0, safeBottomDp: Int = 0
    ): Frame {
        val width = clampWidth(frame.widthDp + dxDp, screenWidthDp)
        return Frame(
            xDp = clampX(frame.xDp, width, screenWidthDp),
            yDp = clampY(frame.yDp, cardHeightDp, screenHeightDp,
                safeTopDp, safeBottomDp),
            widthDp = width,
            scalePercent = clampScale(frame.scalePercent + (dyDp / 2f).roundToInt())
        )
    }

    /**
     * Pinch-to-zoom on the drag handle (v2.01): [factor] is the
     * cumulative scale since the pinch began, applied to BOTH card
     * width and key-height scale so aspect ratio is maintained.
     * The card centre stays anchored (clamped to the safe area),
     * so zooming never pushes it off screen or under a system bar.
     */
    fun pinched(
        frame: Frame, factor: Float,
        screenWidthDp: Int, screenHeightDp: Int, cardHeightDp: Int,
        safeTopDp: Int = 0, safeBottomDp: Int = 0
    ): Frame {
        val f = factor.coerceIn(0.5f, 2f)
        val width = clampWidth((frame.widthDp * f).roundToInt(), screenWidthDp)
        val scale = clampScale(
            (frame.scalePercent * f).roundToInt().coerceAtLeast(1))
        val newHeight = cardHeightDp * scale /
            frame.scalePercent.coerceAtLeast(1)
        val centreX = frame.xDp + frame.widthDp / 2
        val centreY = frame.yDp + cardHeightDp / 2
        return Frame(
            xDp = clampX(centreX - width / 2, width, screenWidthDp),
            yDp = clampY(centreY - newHeight / 2, newHeight,
                screenHeightDp, safeTopDp, safeBottomDp),
            widthDp = width, scalePercent = scale)
    }

    /**
     * Touchable region (px, window coords) exactly over the card,
     * drag handle included: left/top/right/bottom. Rounded, not
     * truncated, so it matches the laid-out card at any density;
     * always non-empty so the card can never become untappable.
     */
    fun touchableRegionPx(frame: Frame, cardHeightDp: Int,
                          density: Float): IntArray {
        val left = (frame.xDp * density).roundToInt()
        val top = (frame.yDp * density).roundToInt()
        val right = ((frame.xDp + frame.widthDp) * density).roundToInt()
        val bottom = ((frame.yDp + cardHeightDp) * density).roundToInt()
        return intArrayOf(left, top, maxOf(right, left + 1),
            maxOf(bottom, top + 1))
    }

    /** Panel/key height under the floating scale. */
    fun scaledHeight(baseHeightDp: Int, scalePercent: Int): Int =
        (baseHeightDp * clampScale(scalePercent) / 100f).toInt()
            .coerceAtLeast(120)
}
