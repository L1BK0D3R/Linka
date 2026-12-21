package com.han.linka

/**
 * Bottom alphabet row geometry (pure, JVM-testable):
 * Shift | Z X C V B N M | Backspace, Gboard-balanced.
 *
 * Rows are LinearLayout weight rows: every key gets
 * weight/totalWeight of the width left after horizontal key
 * margins, so widths scale with the actual board width (screen,
 * customizer width percent, floating frame) with no clipping
 * and no device-specific offsets. Shift/Backspace are wider
 * than a letter; letters stay equal to each other.
 */
object BottomRowLogic {

    /** Root side padding (dp); edge gap = this + key spacing. */
    const val ROOT_SIDE_PAD_DP = 4

    /** English Shift/Backspace weight (letters 1.0). 1.8 is a
     *  clearly visible Gboard-like proportion; 1.6 was not. */
    const val ENGLISH_SPECIAL_WEIGHT = 1.8f

    /** Myanmar Shift/Backspace weight (8 letters 1.0). */
    const val MYANMAR_SPECIAL_WEIGHT = 1.5f

    /** Symbols-row left key (=< / ?123) and Backspace weights. */
    const val SYMBOLS_LEFT_WEIGHT = 1.7f
    const val SYMBOLS_BACKSPACE_WEIGHT = 1.8f

    /**
     * Only the 9-letter home row (asdfghjkl) gets the half-key
     * side inset. The EN bottom row is also 9 keys
     * (Shift+7 letters+Backspace) and the symbols row likewise;
     * insetting those stole a full key width from the row and
     * made the previous weight change invisible on device.
     */
    fun homeRowInset(keyCount: Int, allCharKeys: Boolean): Boolean =
        keyCount == 9 && allCharKeys

    fun englishWeights(): List<Float> =
        listOf(ENGLISH_SPECIAL_WEIGHT) + List(7) { 1f } +
            listOf(ENGLISH_SPECIAL_WEIGHT)

    fun myanmarWeights(): List<Float> =
        listOf(MYANMAR_SPECIAL_WEIGHT) + List(8) { 1f } +
            listOf(MYANMAR_SPECIAL_WEIGHT)

    /**
     * Board width (dp) available to a row: screen width minus
     * root side padding and the customizer's docked side padding
     * (0 in floating mode, whose frame width is the board width).
     */
    fun availableBoardDp(boardWidthDp: Float, customizerSidePadDp: Int): Float =
        (boardWidthDp - ROOT_SIDE_PAD_DP * 2 - customizerSidePadDp * 2)
            .coerceAtLeast(0f)

    /**
     * Visual key widths (dp) for [weights] inside [availableDp],
     * mirroring LinearLayout: each key carries [spacingHDp]
     * margin on both sides, the rest is split by weight.
     * Sum of widths + margins == availableDp (nothing clipped).
     */
    fun visualWidthsDp(availableDp: Float, weights: List<Float>,
                       spacingHDp: Int): List<Float> {
        if (weights.isEmpty() || availableDp <= 0f) return weights.map { 0f }
        val margins = spacingHDp.coerceAtLeast(0) * 2f * weights.size
        val unit = (availableDp - margins).coerceAtLeast(0f) / weights.sum()
        return weights.map { it * unit }
    }
}
