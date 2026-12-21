package com.han.linka

import java.io.File
import kotlin.math.abs

fun main() {
    var n = 0
    fun check(cond: Boolean, msg: String) {
        n++; if (!cond) error("FAIL: $msg")
    }
    fun near(a: Float, b: Float) = abs(a - b) < 0.01f

    val en = BottomRowLogic.englishWeights()
    val my = BottomRowLogic.myanmarWeights()
    // Shape: Shift | 7 letters | Backspace, symmetric specials.
    check(en.size == 9 && en.first() == en.last(), "EN row shape")
    check(en.first() > 1f && en.subList(1, 8).all { it == 1f },
        "EN specials wider, Z-M equal")
    check(my.size == 10 && my.first() == my.last() &&
        my.subList(1, 9).all { it == 1f }, "MY row shape")
    check(BottomRowLogic.ENGLISH_SPECIAL_WEIGHT >= 1.8f &&
        BottomRowLogic.MYANMAR_SPECIAL_WEIGHT >= 1.5f,
        "specials noticeably wider")
    // Regression: only the 9-letter home row is inset. The EN
    // bottom row (Shift+7+Backspace) and symbols row are also
    // 9 keys but contain special keys -> full board width.
    check(BottomRowLogic.homeRowInset(9, true), "home row inset")
    check(!BottomRowLogic.homeRowInset(9, false),
        "bottom/symbols row NOT inset")
    check(!BottomRowLogic.homeRowInset(10, true), "10-key no inset")

    // Widths at small / typical / large boards, default spacing 2dp.
    for (screen in listOf(320f, 360f, 412f, 800f)) {
        val avail = BottomRowLogic.availableBoardDp(screen, 0)
        val w = BottomRowLogic.visualWidthsDp(avail, en, 2)
        check(w.all { it > 0f }, "all keys clickable at $screen")
        check(near(w.sum() + 2f * 2 * w.size, avail),
            "row fills board, no clipping at $screen")
        check(w.first() == w.last() && w[1] == w[7],
            "balanced at $screen")
        check(w.first() > w[1] * 1.5f, "shift much wider at $screen")
    }
    // Typical 360dp phone: letter stays comfortable, shift grows
    // vs the old 1.5 weight / 5dp root pad geometry.
    val avail360 = BottomRowLogic.availableBoardDp(360f, 0)
    val now = BottomRowLogic.visualWidthsDp(avail360, en, 2)
    val oldAvail = 360f - 5 * 2
    val old = BottomRowLogic.visualWidthsDp(
        oldAvail, listOf(1.5f) + List(7) { 1f } + listOf(1.5f), 2)
    check(now[1] >= 29f, "letter >=29dp at 360 (${now[1]})")
    check(now.first() > old.first(), "shift wider than before")
    // Actual previous rendered geometry: weight 1.6 PLUS the
    // erroneous 0.5+0.5 home-row spacers (total 11.2, spacers
    // carry no margins). That is why nothing looked different.
    val prevUnit = (avail360 - 36f) / 11.2f
    val prevShift = 1.6f * prevUnit
    val prevLetter = prevUnit
    check(now.first() > prevShift * 1.15f,
        "shift >15% wider than actual previous ($prevShift -> ${now.first()})")
    check(now[1] > prevLetter,
        "letters also wider than actual previous ($prevLetter -> ${now[1]})")

    // Customizer width 85% and spacing extremes stay inside board.
    val side85 = KeyboardCustomizerLogic.sidePaddingDp(
        360, KeyboardCustomizerLogic.Metrics(widthPercent = 85), false)
    for (spacing in listOf(0, 2, 6)) {
        val avail = BottomRowLogic.availableBoardDp(360f, side85)
        val w = BottomRowLogic.visualWidthsDp(avail, en, spacing)
        check(w.all { it > 0f }, "85% width spacing $spacing positive")
        check(near(w.sum() + spacing * 2f * w.size, avail),
            "85% width spacing $spacing fills exactly")
    }
    // Floating: board is the dragged frame (~82% of screen), no
    // customizer side padding; same weights, no clipping.
    val floatAvail = BottomRowLogic.availableBoardDp(360f * 0.82f, 0)
    val fw = BottomRowLogic.visualWidthsDp(floatAvail, en, 2)
    check(fw.all { it > 0f } &&
        near(fw.sum() + 36f, floatAvail), "floating row fits frame")
    // Myanmar row fits too.
    val mw = BottomRowLogic.visualWidthsDp(avail360, my, 2)
    check(mw.all { it > 0f } && mw.first() > mw[1],
        "MY specials wider, keys positive")
    // Degenerate inputs safe.
    check(BottomRowLogic.visualWidthsDp(0f, en, 2).all { it == 0f },
        "zero board safe")
    check(BottomRowLogic.availableBoardDp(4f, 0) == 0f,
        "tiny board clamped")
    // Edge gap at default spacing: root pad + one key margin.
    check(BottomRowLogic.ROOT_SIDE_PAD_DP + 2 == 6, "6dp edge gap")

    // Wiring: layouts, service padding and preview use the logic;
    // PC row weights untouched.
    val layouts = File(
        "app/src/main/java/com/han/linka/Layouts.kt").readText()
    val service = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt")
        .readText()
    val settings = File(
        "app/src/main/java/com/han/linka/SettingsActivity.kt").readText()
    check("BottomRowLogic.ENGLISH_SPECIAL_WEIGHT" in layouts,
        "EN layout uses logic")
    check("BottomRowLogic.MYANMAR_SPECIAL_WEIGHT" in layouts,
        "MY layout uses logic")
    check("BottomRowLogic.SYMBOLS_BACKSPACE_WEIGHT" in layouts,
        "symbols row balanced")
    check("weight = 1.9f" in layouts, "PC shift untouched")
    check("dp(BottomRowLogic.ROOT_SIDE_PAD_DP)" in service,
        "root padding uses logic")
    check("BottomRowLogic.homeRowInset(" in service &&
        "it.type == KeyType.CHAR" in service,
        "real keyboard insets only all-char home row")
    check("LinkaBottomRow" in service, "debug rendered-width log")
    check("BottomRowLogic.ENGLISH_SPECIAL_WEIGHT" in settings,
        "preview matches keyboard")

    println("BottomRowTest: $n/$n PASS")
}
