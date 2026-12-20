package com.han.linka

/**
 * Compact sizing for the keyboard's panel lists (v1.87, Han:
 * "make more compact in keyboard panel lists").
 *
 * One place for every list/grid dimension so Clipboard, Saved,
 * emoji/GIF/sticker grids and the translate language picker stay
 * consistently dense: more rows visible per panel, while row
 * action buttons keep a usable (>= 38dp) touch target and list
 * text stays readable (>= 13sp). Pure constants + tiny helpers so
 * tests/PanelMetricsTest.kt can verify the density on the JVM
 * before anything is pushed.
 */
object PanelMetrics {
    // Panel header (was 46dp tall).
    const val HEADER_HEIGHT_DP = 40
    const val HEADER_ICON_W_DP = 30
    const val HEADER_ICON_H_DP = 34
    const val HEADER_ACTION_W_DP = 42
    const val HEADER_ACTION_H_DP = 34
    const val HEADER_TITLE_SP = 14.5f

    // Clipboard / Saved text rows (was ~62dp: 44dp buttons +
    // 8dp vertical padding + 3dp margins each side).
    const val LIST_ROW_MARGIN_H_DP = 4
    const val LIST_ROW_MARGIN_V_DP = 2
    const val LIST_ROW_PAD_L_DP = 9
    const val LIST_ROW_PAD_V_DP = 5
    const val LIST_ROW_PAD_R_DP = 2
    const val LIST_ROW_RADIUS_DP = 10
    const val LIST_TEXT_SP = 13.5f
    const val LIST_ROW_BUTTON_DP = 38
    const val LIST_PHOTO_THUMB_DP = 44
    const val LIST_EMPTY_PAD_V_DP = 10

    /** Full height one clipboard/saved row occupies incl. margins. */
    fun listRowTotalDp(twoLineText: Boolean): Int {
        // Two 13.5sp lines ≈ 36dp; the 38dp action buttons dominate.
        val content = maxOf(LIST_ROW_BUTTON_DP, if (twoLineText) 36 else 20)
        return content + LIST_ROW_PAD_V_DP * 2 + LIST_ROW_MARGIN_V_DP * 2
    }

    // Emoji panel (tabs were 48x44, cells 52dp at 100% size).
    const val EMOJI_TAB_W_DP = 44
    const val EMOJI_TAB_H_DP = 40
    const val EMOJI_SEARCH_HEADER_DP = 42
    const val EMOJI_SEARCH_FIELD_DP = 38
    const val EMOJI_CHIPS_ROW_DP = 36
    const val EMOJI_GLYPH_SP = 22f
    const val EMOJI_SPECIAL_SP = 20f
    const val EMOJI_KAOMOJI_SP = 13.5f

    /** Emoji cell height for the user's emoji-size percent. */
    fun emojiCellDp(sizePercent: Int): Int =
        (46 * sizePercent / 100).coerceIn(36, 68)

    // Sticker / GIF grids (were 84dp / 92dp cells, 3dp margins).
    const val STICKER_CELL_DP = 72
    const val GIF_CELL_DP = 80
    const val GRID_CELL_MARGIN_DP = 2
    const val GIF_SEARCH_DP = 38

    // Translate language picker rows (were 52dp, 48dp pin button).
    const val LANG_ROW_DP = 44
    const val LANG_TITLE_SP = 15f
    const val LANG_SUB_SP = 12f
    const val LANG_PIN_DP = 40
    const val LANG_SECTION_PAD_TOP_DP = 7

    /** Whole rows of [rowDp] that fit in [availableDp]. */
    fun rowsVisible(availableDp: Int, rowDp: Int): Int =
        if (rowDp <= 0) 0 else availableDp / rowDp
}
