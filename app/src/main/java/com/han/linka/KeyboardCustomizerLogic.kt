package com.han.linka

/**
 * Live keyboard customizer metrics (pure, JVM-testable).
 *
 * Defaults reproduce the pre-customizer keyboard exactly: 100%
 * height/width, 54dp keys, 2dp horizontal / 3dp vertical key
 * margins. Height and width are docked-only: floating mode keeps
 * its own frame/scale geometry (v2.03) and is never resized by
 * these values.
 */
object KeyboardCustomizerLogic {

    data class Metrics(
        val heightPercent: Int = DEFAULT_HEIGHT_PERCENT,
        val keyHeightDp: Int = DEFAULT_KEY_HEIGHT_DP,
        val spacingHDp: Int = DEFAULT_SPACING_H_DP,
        val spacingVDp: Int = DEFAULT_SPACING_V_DP,
        val widthPercent: Int = DEFAULT_WIDTH_PERCENT
    ) {
        /** Same metrics with every value clamped to its safe range. */
        fun validated(): Metrics = Metrics(
            heightPercent.coerceIn(MIN_HEIGHT_PERCENT, MAX_HEIGHT_PERCENT),
            keyHeightDp.coerceIn(MIN_KEY_HEIGHT_DP, MAX_KEY_HEIGHT_DP),
            spacingHDp.coerceIn(MIN_SPACING_DP, MAX_SPACING_DP),
            spacingVDp.coerceIn(MIN_SPACING_DP, MAX_SPACING_DP),
            widthPercent.coerceIn(MIN_WIDTH_PERCENT, MAX_WIDTH_PERCENT)
        )

        val isDefault: Boolean get() = validated() == Metrics()
    }

    const val DEFAULT_HEIGHT_PERCENT = 100
    const val MIN_HEIGHT_PERCENT = 85
    const val MAX_HEIGHT_PERCENT = 115
    const val DEFAULT_KEY_HEIGHT_DP = 54
    const val MIN_KEY_HEIGHT_DP = 44
    const val MAX_KEY_HEIGHT_DP = 72
    const val DEFAULT_SPACING_H_DP = 2
    const val DEFAULT_SPACING_V_DP = 3
    const val MIN_SPACING_DP = 0
    const val MAX_SPACING_DP = 6
    const val DEFAULT_WIDTH_PERCENT = 100
    const val MIN_WIDTH_PERCENT = 85
    const val MAX_WIDTH_PERCENT = 100

    /**
     * Docked panel height after the overall-height percent.
     * Floating returns [baseDp] untouched (its scale already
     * applied by the caller).
     */
    fun panelHeightDp(baseDp: Int, metrics: Metrics, floating: Boolean): Int {
        if (floating || baseDp <= 0) return baseDp
        val m = metrics.validated()
        return (baseDp * m.heightPercent / 100f).toInt().coerceAtLeast(120)
    }

    /**
     * Side padding (each side, dp) that narrows the docked board
     * to [Metrics.widthPercent] of the screen. Floating: 0, its
     * frame width is user-dragged instead.
     */
    fun sidePaddingDp(screenWidthDp: Int, metrics: Metrics,
                      floating: Boolean): Int {
        if (floating || screenWidthDp <= 0) return 0
        val m = metrics.validated()
        if (m.widthPercent >= 100) return 0
        return screenWidthDp * (100 - m.widthPercent) / 200
    }

    /** Preview board height for [rows] at these metrics (dp). */
    fun previewHeightDp(metrics: Metrics, rows: Int): Int {
        val m = metrics.validated()
        val rowDp = m.keyHeightDp + m.spacingVDp * 2
        return (rows.coerceAtLeast(1) * rowDp * m.heightPercent / 100f)
            .toInt().coerceAtLeast(80)
    }
}
