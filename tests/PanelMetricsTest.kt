package com.han.linka

/**
 * Plain-JVM tests for PanelMetrics (v1.87 compact panel lists).
 * Simulates typical panel heights and asserts the compact sizes
 * really show more rows than the old ones, without shrinking
 * touch targets / text below usable floors.
 * Run:
 *   kotlinc app/src/main/java/com/han/linka/PanelMetrics.kt \
 *           tests/PanelMetricsTest.kt -include-runtime -d /tmp/t.jar
 *   java -jar /tmp/t.jar
 */
private var failures = 0
private var checks = 0

private fun check(name: String, cond: Boolean) {
    checks++
    if (cond) println("PASS  $name")
    else { failures++; println("FAIL  $name") }
}

fun main() {
    val m = PanelMetrics
    val colors = LinkaDarkColors

    // Shared dark palette must stay aligned with the redesigned AI panel.
    check("dark background matches AI palette", colors.BACKGROUND == 0xFF0E1117.toInt())
    check("dark card surface matches AI palette", colors.SURFACE == 0xFF161B24.toInt())
    check("dark raised surface matches AI palette", colors.SURFACE_RAISED == 0xFF1D242F.toInt())
    check("dark border matches AI palette", colors.BORDER == 0xFF2F3948.toInt())
    check("dark text and muted text match AI palette",
        colors.TEXT == 0xFFEEF2F8.toInt() && colors.MUTED == 0xFF919DAF.toInt())
    check("dark periwinkle accent matches AI palette",
        colors.ACCENT == 0xFF91ABFF.toInt())
    check("dark accent container and text match AI palette",
        colors.ACCENT_SURFACE == 0xFF263553.toInt() &&
            colors.ACCENT_TEXT == 0xFFDCE6FF.toInt() &&
            colors.ON_ACCENT == 0xFF0D121D.toInt())

    // Old sizes (v1.86) for comparison.
    val oldHeader = 46
    val oldListRow = 44 + 8 * 2 + 3 * 2          // 66dp
    val oldEmojiCell = 52
    val oldSticker = 84 + 3 * 2
    val oldGif = 92 + 3 * 2
    val oldLangRow = 52

    // 1. Everything actually got smaller.
    check("header shorter", m.HEADER_HEIGHT_DP < oldHeader)
    check("list row shorter (2-line)", m.listRowTotalDp(true) < oldListRow)
    check("list row shorter (1-line)", m.listRowTotalDp(false) < oldListRow)
    check("emoji cell shorter at 100%", m.emojiCellDp(100) < oldEmojiCell)
    check("sticker cell shorter",
        m.STICKER_CELL_DP + m.GRID_CELL_MARGIN_DP * 2 < oldSticker)
    check("gif cell shorter",
        m.GIF_CELL_DP + m.GRID_CELL_MARGIN_DP * 2 < oldGif)
    check("language row shorter", m.LANG_ROW_DP < oldLangRow)
    check("emoji tab bg = icon bg", m.EMOJI_TAB_H_DP == m.ICON_BG_DP && m.EMOJI_TAB_W_DP == m.ICON_BG_DP)
    check("header action bg = icon bg", m.HEADER_ACTION_W_DP == m.ICON_BG_DP && m.HEADER_ACTION_H_DP == m.ICON_BG_DP)
    check("list row button bg = icon bg", m.LIST_ROW_BUTTON_DP == m.ICON_BG_DP)
    check("lang pin bg = icon bg", m.LANG_PIN_DP == m.ICON_BG_DP)
    check("photo thumb smaller", m.LIST_PHOTO_THUMB_DP < 56)

    // 2. Usability floors: buttons still tappable, text readable.
    check("row buttons >= 38dp", m.LIST_ROW_BUTTON_DP >= 38)
    check("lang pin >= 38dp", m.LANG_PIN_DP >= 38)
    check("header action >= 34dp tall", m.HEADER_ACTION_H_DP >= 34)
    check("list text >= 13sp", m.LIST_TEXT_SP >= 13f)
    check("lang title >= 14sp", m.LANG_TITLE_SP >= 14f)
    check("emoji glyph >= 20sp at 100%", m.EMOJI_GLYPH_SP >= 20f)

    // 3. Simulated panel: ~260dp of list area under the header
    //    (typical keyboard-height panel) shows more rows now.
    val area = 260
    check("more clipboard rows visible",
        m.rowsVisible(area, m.listRowTotalDp(true)) >
            m.rowsVisible(area, oldListRow))
    // At 260dp the whole-row count ties but a partial next row
    // shows; at a taller 360dp panel whole rows increase too.
    check("emoji partial next row shows at 260dp",
        area % m.emojiCellDp(100) > area % oldEmojiCell ||
            m.rowsVisible(area, m.emojiCellDp(100)) >
            m.rowsVisible(area, oldEmojiCell))
    check("more emoji rows visible at 360dp",
        m.rowsVisible(360, m.emojiCellDp(100)) >
            m.rowsVisible(360, oldEmojiCell))
    check("more language rows visible at 360dp",
        m.rowsVisible(360, m.LANG_ROW_DP) >
            m.rowsVisible(360, oldLangRow))
    check("at least 5 clipboard rows in 260dp",
        m.rowsVisible(area, m.listRowTotalDp(true)) >= 5)
    check("at least 5 emoji rows in 260dp",
        m.rowsVisible(area, m.emojiCellDp(100)) >= 5)

    // 4. Emoji size setting still scales, clamped sanely.
    check("emoji 75% smaller than 100%",
        m.emojiCellDp(75) < m.emojiCellDp(100))
    check("emoji 150% bigger than 100%",
        m.emojiCellDp(150) > m.emojiCellDp(100))
    check("emoji cell floor 36dp", m.emojiCellDp(10) == 36)
    check("emoji cell ceiling 68dp", m.emojiCellDp(400) == 68)
    check("emoji cell monotonic",
        (50..200 step 10).map { m.emojiCellDp(it) }
            .zipWithNext().all { (a, b) -> b >= a })

    // 5. Row math sanity.
    check("rowsVisible exact", m.rowsVisible(220, 44) == 5)
    check("rowsVisible partial dropped", m.rowsVisible(219, 44) == 4)
    check("rowsVisible zero row safe", m.rowsVisible(260, 0) == 0)
    check("photo row fits thumb + padding",
        m.LIST_PHOTO_THUMB_DP + m.LIST_ROW_PAD_V_DP * 2 +
            m.LIST_ROW_MARGIN_V_DP * 2 <= 58)

    // 6. Long-press alternate popup stays inside common phone widths.
    for (screen in listOf(240, 280, 320, 360, 412)) {
        val cols = m.alternatePopupColumns(screen)
        val cell = m.alternatePopupCellWidthDp(screen, cols)
        val popupWidth = cols * cell + m.ALTERNATE_POPUP_PADDING_DP
        check("alternate popup fits ${screen}dp",
            popupWidth <= screen - m.ALTERNATE_SCREEN_MARGIN_DP)
        check("alternate cells usable ${screen}dp",
            cell in m.ALTERNATE_MIN_CELL_DP..m.ALTERNATE_MAX_CELL_DP)
        check("alternate columns capped ${screen}dp",
            cols in 1..m.ALTERNATE_MAX_COLUMNS)
    }

    // v2.63: one panel icon size everywhere (was 16-28dp).
    check("panel icon 20dp", m.PANEL_ICON_DP == 20f)
    check("edit icon 22dp", m.EDIT_ICON_DP == 22f)
    val svc = java.io.File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt"
    ).readText()
    check("panel icons use constant",
        svc.split("PanelMetrics.PANEL_ICON_DP").size > 15)
    check("no oversized panel glyphs left",
        !svc.contains(", 28f") && !svc.contains("palette.accent, 23f"))
    check("version 2.73", java.io.File("app/build.gradle.kts")
        .readText().contains("versionName = \"2.73\""))

    println("\n$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
