package com.han.linka

import kotlin.math.roundToInt

/** Pure floating-card geometry (dp). No Android deps; JVM-tested. */
object FloatingLogic {
    const val MIN_WIDTH_DP = 240
    const val MIN_SCALE = 70
    const val MAX_SCALE = 110
    const val EDGE_DP = 8

    data class Frame(val xDp: Int, val yDp: Int, val widthDp: Int, val scalePercent: Int)

    fun maxWidthDp(screenWDp: Int) = (screenWDp - EDGE_DP * 2).coerceAtLeast(120)

    fun defaultFrame(screenWDp: Int, screenHDp: Int, cardHDp: Int, navBottomDp: Int): Frame {
        val w = (screenWDp * 0.86f).roundToInt().coerceIn(minOf(MIN_WIDTH_DP, maxWidthDp(screenWDp)), maxWidthDp(screenWDp))
        return clamp(Frame((screenWDp - w) / 2, screenHDp - navBottomDp - cardHDp - 24, w, 100),
            screenWDp, screenHDp, cardHDp, navBottomDp)
    }

    fun clamp(f: Frame, screenWDp: Int, screenHDp: Int, cardHDp: Int, navBottomDp: Int, statusTopDp: Int = 0): Frame {
        val w = f.widthDp.coerceIn(minOf(MIN_WIDTH_DP, maxWidthDp(screenWDp)), maxWidthDp(screenWDp))
        val maxX = (screenWDp - w - EDGE_DP).coerceAtLeast(EDGE_DP)
        val maxY = (screenHDp - navBottomDp - cardHDp - EDGE_DP).coerceAtLeast(statusTopDp + EDGE_DP)
        return Frame(f.xDp.coerceIn(EDGE_DP, maxX), f.yDp.coerceIn(statusTopDp + EDGE_DP, maxY),
            w, f.scalePercent.coerceIn(MIN_SCALE, MAX_SCALE))
    }

    fun dragged(f: Frame, dxDp: Int, dyDp: Int, screenWDp: Int, screenHDp: Int, cardHDp: Int, navBottomDp: Int, statusTopDp: Int = 0) =
        clamp(f.copy(xDp = f.xDp + dxDp, yDp = f.yDp + dyDp), screenWDp, screenHDp, cardHDp, navBottomDp, statusTopDp)

    /** Corner resize: dx drives WIDTH only, dy drives key-height SCALE
     *  only — independent, so hitting the scale cap can never freeze
     *  horizontal resizing (the v1.98 bug: width was pulled back to
     *  keep proportion, so at scale 110/70 width stopped moving).
     *  Left grip anchors the right edge; right grip anchors the left. */
    fun resized(f: Frame, dxDp: Int, leftGrip: Boolean, screenWDp: Int, screenHDp: Int, cardHDp: Int, navBottomDp: Int, statusTopDp: Int = 0, dyDp: Int = 0): Frame {
        val wantW = f.widthDp + if (leftGrip) -dxDp else dxDp
        val w = wantW.coerceIn(minOf(MIN_WIDTH_DP, maxWidthDp(screenWDp)), maxWidthDp(screenWDp))
        val scale = if (dyDp == 0 || cardHDp <= 0) f.scalePercent
            else (f.scalePercent * (cardHDp + dyDp).toFloat() / cardHDp)
                .roundToInt().coerceIn(MIN_SCALE, MAX_SCALE)
        val x = if (leftGrip) f.xDp + (f.widthDp - w) else f.xDp
        return clamp(Frame(x, f.yDp, w, scale), screenWDp, screenHDp, cardHDp, navBottomDp, statusTopDp)
    }

}
