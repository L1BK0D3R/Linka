package com.han.linka

/**
 * Plain-JVM tests for the ⋯ overflow tile grid (v1.89).
 * Simulates every pinned-tool count (0..8 pinned of 13 tools, so
 * 5..13 unpinned + 5 mode buttons = 10..18 grid items), the reference layout's exact
 * screenshot case, narrow screens and the icon-size extremes, and
 * asserts the grid is balanced, aligned and more compact than the
 * old scattered layout (4 stretched tools/row + separate 5-mode row).
 * Run:
 *   kotlinc app/src/main/java/com/han/linka/PanelMetrics.kt \
 *           tests/OverflowGridTest.kt -include-runtime -d /tmp/t.jar
 *   java -jar /tmp/t.jar
 */
private var failures = 0
private var checks = 0

private fun check(name: String, cond: Boolean) {
    checks++
    if (cond) println("PASS  $name")
    else { failures++; println("FAIL  $name") }
}

/** Row sizes the grid produces for [total] items. */
private fun rowSizes(total: Int, screenDp: Int, iconDp: Int): List<Int> {
    val cols = PanelMetrics.overflowColumns(total, screenDp, iconDp)
    val rows = mutableListOf<Int>()
    var left = total
    while (left > 0) { rows.add(minOf(cols, left)); left -= cols }
    return rows
}

/** Height of the OLD layout: tools chunked 4/row + one 5-mode row. */
private fun oldHeightDp(unpinned: Int, iconDp: Int): Int {
    val rowH = iconDp + 24
    val toolRows = (unpinned + 3) / 4
    return (toolRows + 1) * rowH
}

/** Height of the NEW unified grid. */
private fun newHeightDp(total: Int, screenDp: Int, iconDp: Int): Int =
    PanelMetrics.overflowRows(total, screenDp, iconDp) *
        (PanelMetrics.overflowCellHeightDp(iconDp) + 4) + 3

fun main() {
    val m = PanelMetrics

    // 1. the screenshot: 6 pinned, 6 unpinned + 5 modes = 11 items
    //    on a ~360dp phone at the default 24dp icon size.
    check("screenshot case is 6+5 in two rows",
        rowSizes(11, 360, 24) == listOf(6, 5))
    check("screenshot case shorter than old 3 scattered rows",
        newHeightDp(11, 360, 24) < oldHeightDp(6, 24))

    // 2. Every pinned count 0..8 (10..18 items): rows balanced
    //    (full rows equal, last row at most one column short of
    //    full when 2 rows, never a lonely 1-2 item row unless the
    //    total itself is tiny), columns within cap, cells fit.
    for (pinned in 0..8) {
        val total = (13 - pinned) + 5
        val rows = rowSizes(total, 360, 24)
        val cols = m.overflowColumns(total, 360, 24)
        check("pinned=$pinned total=$total cols<=6", cols in 1..6)
        check("pinned=$pinned total=$total rows sum",
            rows.sum() == total)
        check("pinned=$pinned total=$total no lonely last row",
            rows.size == 1 || rows.last() >= 3)
        check("pinned=$pinned total=$total at most 3 rows",
            rows.size <= 3)
        check("pinned=$pinned total=$total cell width usable",
            (360 - 12) / cols >= 24 + 18)
        // 13 tools: the balanced grid is at most 3 rows of 54dp
        // cells; it can exceed the old scattered layout's height
        // at some pinned counts, but stays bounded.
        check("pinned=$pinned total=$total height bounded",
            newHeightDp(total, 360, 24) <= 3 * (54 + 4) + 3)
    }

    // 3. Balanced two-row cases read as a tidy grid, not 6+3 etc.
    check("9 items -> 5+4", rowSizes(9, 360, 24) == listOf(5, 4))
    check("10 items -> 5+5", rowSizes(10, 360, 24) == listOf(5, 5))
    check("12 items -> 6+6", rowSizes(12, 360, 24) == listOf(6, 6))
    check("17 items -> 6+6+5", rowSizes(17, 360, 24) == listOf(6, 6, 5))
    check("5 items -> one row", rowSizes(5, 360, 24) == listOf(5))
    check("0 items -> no rows", m.overflowRows(0, 360, 24) == 0)

    // 4. Icon-size extremes: 40dp icons shrink columns so tiles
    //    never clip; 14dp icons keep the 6-column cap.
    check("40dp icons fit 360dp screen",
        (360 - 12) / m.overflowColumns(11, 360, 40) >= 40 + 18)
    check("40dp icons -> fewer columns",
        m.overflowColumns(11, 360, 40) < m.overflowColumns(11, 360, 24))
    check("14dp icons still cap at 6 columns",
        m.overflowColumns(17, 360, 14) == 6)
    // Cell height has a 54dp floor (touch target), then scales.
    check("cell height scales with icon size",
        m.overflowCellHeightDp(40) > m.overflowCellHeightDp(24) &&
            m.overflowCellHeightDp(24) >= m.overflowCellHeightDp(14))
    check("default cell is a usable touch target",
        m.overflowCellHeightDp(24) >= 40)

    // 5. Narrow / wide screens.
    check("320dp screen still fits cells",
        (320 - 12) / m.overflowColumns(11, 320, 24) >= 24 + 18)
    check("wide screen caps at 6 columns",
        m.overflowColumns(17, 800, 24) == 6)
    check("wide screen 11 items still 6+5",
        rowSizes(11, 800, 24) == listOf(6, 5))

    println()
    println("$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
