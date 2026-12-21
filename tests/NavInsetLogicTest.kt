package com.han.linka

private var failures = 0
private fun check(name: String, actual: Int, expected: Int) {
    if (actual != expected) {
        failures++
        println("FAIL $name: expected $expected got $actual")
    }
}

fun main() {
    val display = 2400
    val gestureNav = 72   // ~24dp at density 3
    val threeButtonNav = 144 // ~48dp

    // Window placed ABOVE the nav bar (normal docked IME): the
    // reported inset must NOT be padded again (the reported gap).
    check("gesture adjacent", NavInsetLogic.dockedBottomPaddingPx(
        gestureNav, display - gestureNav, display), 0)
    check("3-button adjacent", NavInsetLogic.dockedBottomPaddingPx(
        threeButtonNav, display - threeButtonNav, display), 0)

    // Window extended BEHIND the nav bar: full inset padding.
    check("gesture extended", NavInsetLogic.dockedBottomPaddingPx(
        gestureNav, display, display), gestureNav)
    check("3-button extended", NavInsetLogic.dockedBottomPaddingPx(
        threeButtonNav, display, display), threeButtonNav)

    // Partial overlap pads only the overlapped part.
    check("partial overlap", NavInsetLogic.dockedBottomPaddingPx(
        threeButtonNav, display - 60, display), threeButtonNav - 60)

    // Split-screen / floating-height window ending above nav region.
    check("split screen", NavInsetLogic.dockedBottomPaddingPx(
        gestureNav, display / 2, display), 0)

    // No nav bar / not laid out yet / bad metrics: no padding, the
    // layout-change recompute fixes it once real bounds exist.
    check("no nav inset", NavInsetLogic.dockedBottomPaddingPx(0, display, display), 0)
    check("not laid out", NavInsetLogic.dockedBottomPaddingPx(gestureNav, 0, display), 0)
    check("no display height", NavInsetLogic.dockedBottomPaddingPx(gestureNav, display, 0), 0)

    // Never pad more than the inset itself.
    check("capped at inset", NavInsetLogic.dockedBottomPaddingPx(
        gestureNav, display + 500, display), gestureNav)

    if (failures > 0) { println("NavInsetLogicTest: $failures FAIL"); kotlin.system.exitProcess(1) }
    println("NavInsetLogicTest: 10/10 PASS")
}
