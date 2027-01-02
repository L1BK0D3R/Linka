package com.han.linka

/**
 * Compact sizing for the keyboard's panel lists (v1.87, 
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
    const val HEADER_HEIGHT_DP = 44
    const val HEADER_ICON_W_DP = 30
    const val HEADER_ICON_H_DP = 34
    const val HEADER_ACTION_W_DP = 44
    const val HEADER_ACTION_H_DP = 44
    const val HEADER_TITLE_SP = 14.5f

    // One drawn icon size for every panel tool/header/row icon
    // (v2.63): they ranged 16-28dp and some looked oversized.
    // Touch targets stay as they were; only the glyph shrinks.
    // Keyboard keys and the user-sized toolbar keep their sizes.
    const val PANEL_ICON_DP = 20f
    // One background box for every secondary-panel icon button
    // (v2.66): header action, Insert/Copy, list-row actions,
    // emoji tabs and strip icon chips were 42x48 / 54x44 / 48 /
    // 44x40 / 46 wide. Now all 44x44, same corner radius.
    const val ICON_BG_DP = 44
    const val ICON_BG_RADIUS_DP = 14
    /** Edit-panel D-pad glyphs: a step up, still not oversized. */
    const val EDIT_ICON_DP = 22f

    // Clipboard / Saved text rows (was ~62dp: 44dp buttons +
    // 8dp vertical padding + 3dp margins each side).
    const val LIST_ROW_MARGIN_H_DP = 4
    const val LIST_ROW_MARGIN_V_DP = 2
    const val LIST_ROW_PAD_L_DP = 9
    const val LIST_ROW_PAD_V_DP = 5
    const val LIST_ROW_PAD_R_DP = 2
    const val LIST_ROW_RADIUS_DP = 10
    const val LIST_TEXT_SP = 13.5f
    const val LIST_ROW_BUTTON_DP = 44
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
    const val EMOJI_TAB_H_DP = 44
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
    const val LANG_PIN_DP = 44
    const val LANG_SECTION_PAD_TOP_DP = 7

    // AI assistant (v2.04): fixed dark surface, compact horizontal
    // action rail and collapsed tone picker.
    const val AI_HEADER_H_DP = 52
    const val AI_CONTENT_PAD_DP = 8
    const val AI_ACTION_H_DP = 48
    const val AI_ACTION_MIN_W_DP = 90
    const val AI_ACTION_SP = 13f
    const val AI_ACTION_RADIUS_DP = 12
    const val AI_TONE_HEADER_H_DP = 40
    const val AI_TONE_CHIP_H_DP = 30
    const val AI_TONE_CHIP_SP = 12.5f
    const val AI_TONE_CHIP_PAD_H_DP = 11
    const val AI_TONE_CHIP_RADIUS_DP = 14
    const val AI_STATUS_SP = 12.5f
    const val AI_STATUS_RADIUS_DP = 12

    // Toolbar ⋯ overflow grid (v1.89). One unified grid for the
    // unpinned tools AND the mode buttons (incognito / height /
    // hide / PC): the old layout stretched 4 tools across the full
    // width, left a half-empty second row, then put the 5 modes on
    // different columns again — icons looked scattered. Now every
    // item shares the same columns, rows are balanced (11 items ->
    // 6+5, not 4+4+3 scattered rows), and each cell is a tile.
    const val OVERFLOW_MAX_COLUMNS = 6
    const val OVERFLOW_CELL_MARGIN_DP = 2
    const val OVERFLOW_GRID_PAD_H_DP = 6

    /** Tile height for an overflow cell at [iconDp] icon size. */
    fun overflowCellHeightDp(iconDp: Int): Int = maxOf(54, iconDp + 30)

    /**
     * Columns for [totalItems] overflow items on a [screenDp]-wide
     * screen. Balanced: at most 2 rows while that fits the column
     * cap (ceil(total/2)), never more columns than fit at a usable
     * cell width (icon + 22dp) or than there are items.
     */
    fun overflowColumns(totalItems: Int, screenDp: Int, iconDp: Int): Int {
        if (totalItems <= 0) return 1
        val fit = ((screenDp - OVERFLOW_GRID_PAD_H_DP * 2) /
            (iconDp + 26)).coerceIn(3, OVERFLOW_MAX_COLUMNS)
        // Fewest rows that fit, then spread items evenly over
        // them: 11 -> 6+5, 14 -> 5+5+4 (never 6+6+2).
        val rows = (totalItems + fit - 1) / fit
        return ((totalItems + rows - 1) / rows).coerceAtLeast(1)
    }

    /** Rows the overflow grid occupies for [totalItems]. */
    fun overflowRows(totalItems: Int, screenDp: Int, iconDp: Int): Int {
        if (totalItems <= 0) return 0
        val cols = overflowColumns(totalItems, screenDp, iconDp)
        return (totalItems + cols - 1) / cols
    }

    // Long-press alternate popup. Reserve 24dp outer screen margins and
    // 10dp popup padding; cells may shrink from 46dp to 32dp before
    // the number of columns is reduced. This prevents clipping on
    // compact devices while keeping the hit targets practical.
    const val ALTERNATE_MAX_COLUMNS = 8
    const val ALTERNATE_MIN_CELL_DP = 32
    const val ALTERNATE_MAX_CELL_DP = 46
    const val ALTERNATE_POPUP_PADDING_DP = 10
    const val ALTERNATE_SCREEN_MARGIN_DP = 24

    fun alternatePopupColumns(screenDp: Int): Int {
        val usable = (screenDp - ALTERNATE_SCREEN_MARGIN_DP -
            ALTERNATE_POPUP_PADDING_DP).coerceAtLeast(ALTERNATE_MIN_CELL_DP)
        return (usable / ALTERNATE_MIN_CELL_DP)
            .coerceIn(1, ALTERNATE_MAX_COLUMNS)
    }

    fun alternatePopupCellWidthDp(screenDp: Int, columns: Int): Int {
        val usable = (screenDp - ALTERNATE_SCREEN_MARGIN_DP -
            ALTERNATE_POPUP_PADDING_DP).coerceAtLeast(ALTERNATE_MIN_CELL_DP)
        return minOf(ALTERNATE_MAX_CELL_DP,
            (usable / columns.coerceIn(1, ALTERNATE_MAX_COLUMNS))
                .coerceAtLeast(ALTERNATE_MIN_CELL_DP))
    }

    /** Whole rows of [rowDp] that fit in [availableDp]. */
    fun rowsVisible(availableDp: Int, rowDp: Int): Int =
        if (rowDp <= 0) 0 else availableDp / rowDp
}
