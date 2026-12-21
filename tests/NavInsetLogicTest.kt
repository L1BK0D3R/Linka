package com.han.linka

private var failures = 0
private var total = 0
private fun check(name: String, actual: Int, expected: Int) {
    total++
    if (actual != expected) {
        failures++
        println("FAIL $name: expected $expected got $actual")
    }
}

fun main() {
    // Screen 2400px. Gesture nav 72px, 3-button nav 144px.
    // navTop = visible frame bottom; windowBottom = decor bottom.
    val display = 2400
    val gNav = 72; val gTop = display - gNav
    val bNav = 144; val bTop = display - bNav

    // Gesture: draw into pill area (Gboard-like), adjacent or behind.
    check("gesture adjacent", NavInsetLogic.dockedBottomPaddingPx(
        gNav, gTop, gTop, gNav, 0), 0)
    check("gesture behind", NavInsetLogic.dockedBottomPaddingPx(
        gNav, display, gTop, gNav, 0), 0)
    // 3-button: pad measured overlap only.
    check("3btn ambiguous safe", NavInsetLogic.dockedBottomPaddingPx(
        bNav, bTop, bTop, 0, bNav), bNav)
    check("3btn behind", NavInsetLogic.dockedBottomPaddingPx(
        bNav, display, bTop, 0, bNav), bNav)
    check("3btn partial", NavInsetLogic.dockedBottomPaddingPx(
        bNav, display - 60, bTop, 0, bNav), bNav - 60)
    // Split-screen window ending above nav region.
    check("split 3btn", NavInsetLogic.dockedBottomPaddingPx(
        bNav, display / 2, bTop, 0, bNav), 0)
    check("split gesture", NavInsetLogic.dockedBottomPaddingPx(
        gNav, display / 2, gTop, gNav, 0), 0)
    // Zero inset / pre-layout / unknown nav top.
    check("zero inset", NavInsetLogic.dockedBottomPaddingPx(
        0, display, display, 0, 0), 0)
    check("pre-layout", NavInsetLogic.dockedBottomPaddingPx(
        bNav, 0, bTop, 0, bNav), 0)
    check("unknown navTop", NavInsetLogic.dockedBottomPaddingPx(
        bNav, display, 0, 0, bNav), 0)
    // Capped at inset even if window overshoots screen.
    check("capped", NavInsetLogic.dockedBottomPaddingPx(
        bNav, display + 500, bTop, 0, bNav), bNav)
    // Repeated updates idempotent: padding grows window upward,
    // decor bottom/navTop unchanged -> same result every time.
    var pad = -1
    repeat(5) {
        pad = NavInsetLogic.dockedBottomPaddingPx(
            bNav, display, bTop, 0, bNav)
    }
    check("idempotent x5", pad, bNav)
    // Gesture classification: tappable present => not gesture.
    check("classify gesture", if (NavInsetLogic.isGestureNav(72, 0)) 1 else 0, 1)
    check("classify buttons", if (NavInsetLogic.isGestureNav(72, 144)) 1 else 0, 0)
    check("classify none", if (NavInsetLogic.isGestureNav(0, 0)) 1 else 0, 0)
    // Gap + total spacing counted once (wrapper+root+margin).
    check("gap", NavInsetLogic.gapPx(gTop, gTop - 30), 30)
    check("gap overlap", NavInsetLogic.gapPx(gTop, display - 30), -42)
    check("total spacing gesture", NavInsetLogic.totalBottomSpacingPx(0, 21, 9), 30)
    check("total spacing 3btn", NavInsetLogic.totalBottomSpacingPx(144, 21, 9), 174)

    if (failures > 0) { println("NavInsetLogicTest: $failures FAIL"); kotlin.system.exitProcess(1) }
    println("NavInsetLogicTest: $total/$total PASS")
}
