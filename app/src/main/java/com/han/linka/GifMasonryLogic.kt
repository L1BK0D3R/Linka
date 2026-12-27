package com.han.linka

/**
 * v2.18: GIF masonry layout. Each cell's height follows the GIF's own
 * aspect ratio, so the whole GIF fills its cell — no letterbox space
 * (v2.17 FIT_CENTER in fixed square cells) and no crop. Items are
 * dealt into the currently shortest column to keep columns balanced.
 */
object GifMasonryLogic {
    const val COLUMNS = 3
    // Clamp only pathological ratios so one very tall/wide GIF cannot
    // dominate a column; normal GIFs keep their exact ratio.
    const val MIN_RATIO = 0.35f // height / width
    const val MAX_RATIO = 2.8f

    /** Height/width for a GIF; unknown dimensions fall back to square. */
    fun ratio(width: Int, height: Int): Float =
        if (width <= 0 || height <= 0) 1f
        else (height.toFloat() / width.toFloat()).coerceIn(MIN_RATIO, MAX_RATIO)

    /** Cell height in px for a measured column width in px. */
    fun cellHeightPx(columnWidthPx: Int, width: Int, height: Int): Int =
        if (columnWidthPx <= 0) 0
        else (columnWidthPx * ratio(width, height)).toInt().coerceAtLeast(1)

    /**
     * Greedy shortest-column assignment. Returns, per column, the item
     * indices in display order. Column load is the sum of ratios
     * (height in column-width units), so it is width-independent.
     */
    fun assignColumns(ratios: List<Float>, columns: Int = COLUMNS): List<List<Int>> {
        val cols = List(columns.coerceAtLeast(1)) { mutableListOf<Int>() }
        val loads = FloatArray(cols.size)
        ratios.forEachIndexed { index, r ->
            var shortest = 0
            for (c in 1 until cols.size) if (loads[c] < loads[shortest]) shortest = c
            cols[shortest].add(index)
            loads[shortest] += r
        }
        return cols
    }
}
