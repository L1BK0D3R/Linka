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
    // Screen 2400px, density 3. Gesture nav inset 72px (24dp),
    // 3-button nav inset 144px (48dp). Root pad 21px (7dp) +
    // key margin 9px (3dp) = 30px (10dp) below last key row.
    val screen = 2400
    val rootPad = 21; val keyMargin = 9
    val gNav = 72; val gTop = screen - gNav
    val bNav = 144; val bTop = screen - bNav
    fun pad(nav: Int, winBottom: Int, scr: Int = screen) =
        NavInsetLogic.dockedBottomPaddingPx(nav, winBottom, scr)
    // Last-row bottom + gap to nav-bar top for a given geometry.
    fun gap(nav: Int, winBottom: Int): Int {
        val lastRow = winBottom - pad(nav, winBottom) - rootPad - keyMargin
        return NavInsetLogic.gapPx(NavInsetLogic.navTopPx(screen, nav), lastRow)
    }

    // REGRESSION (keys under nav bar): window behind nav bar
    // (decorFits=false) must pad the FULL overlap in BOTH modes.
    // Previous gesture zero-pad put last row at screen-30,
    // 42px (14dp) BELOW gesture navTop.
    check("gesture behind pad", pad(gNav, screen), gNav)
    check("gesture behind gap 10dp", gap(gNav, screen), 30)
    check("3btn behind pad", pad(bNav, screen), bNav)
    check("3btn behind gap 10dp", gap(bNav, screen), 30)

    // Window kept above nav bar by system: no double-count.
    check("gesture adjacent pad", pad(gNav, gTop), 0)
    check("gesture adjacent gap", gap(gNav, gTop), 30)
    check("3btn adjacent pad", pad(bNav, bTop), 0)
    check("3btn adjacent gap", gap(bNav, bTop), 30)

    // Partial overlap (window bottom inside nav region).
    check("gesture partial pad", pad(gNav, screen - 30), gNav - 30)
    check("gesture partial gap", gap(gNav, screen - 30), 30)
    check("3btn partial pad", pad(bNav, screen - 60), bNav - 60)
    check("3btn partial gap", gap(bNav, screen - 60), 30)

    // Split-screen: window ends well above nav region.
    check("split gesture", pad(gNav, screen / 2), 0)
    check("split 3btn", pad(bNav, screen / 2), 0)

    // Zero inset (landscape side nav / hidden bar): no pad.
    check("zero inset behind", pad(0, screen), 0)
    check("zero inset adjacent", pad(0, screen), 0)

    // Pre-layout / unknown geometry: provisional full inset so
    // keys never start behind the bar; layout recomputes.
    check("pre-layout gesture", pad(gNav, 0, 0), gNav)
    check("pre-layout 3btn", pad(bNav, 0, 0), bNav)
    check("unknown screen", pad(bNav, screen, 0), bNav)
    check("unknown window", pad(gNav, 0), gNav)

    // Capped at inset even if window overshoots screen.
    check("capped", pad(bNav, screen + 500), bNav)
    check("capped gesture", pad(gNav, screen + 500), gNav)

    // Repeated inset/layout updates idempotent: padding grows
    // bottom-anchored window upward; windowBottom/screenBottom
    // unchanged, same pad every time, both modes.
    var p = -1; repeat(5) { p = pad(gNav, screen) }
    check("idempotent gesture x5", p, gNav)
    repeat(5) { p = pad(bNav, screen) }
    check("idempotent 3btn x5", p, bNav)
    repeat(5) { p = pad(bNav, bTop) }
    check("idempotent adjacent x5", p, 0)

    // Gap helper sign: positive = keys above navTop.
    check("gap above", NavInsetLogic.gapPx(gTop, gTop - 30), 30)
    check("gap overlap negative", NavInsetLogic.gapPx(gTop, screen - 30), -42)
    check("navTop gesture", NavInsetLogic.navTopPx(screen, gNav), gTop)
    check("navTop 3btn", NavInsetLogic.navTopPx(screen, bNav), bTop)

    // Total spacing below keys counted once (wrapper+root+margin):
    // behind-bar total = inset + 10dp; gap above navTop = 10dp.
    check("total gesture behind",
        NavInsetLogic.totalBottomSpacingPx(gNav, rootPad, keyMargin), 102)
    check("total 3btn behind",
        NavInsetLogic.totalBottomSpacingPx(bNav, rootPad, keyMargin), 174)
    check("total adjacent",
        NavInsetLogic.totalBottomSpacingPx(0, rootPad, keyMargin), 30)

    // Effective inset: navigationBars can under-report the
    // gesture area or read 0 while transiently hidden;
    // mandatory gestures / tappable element must win.
    check("effective navBars only",
        NavInsetLogic.effectiveNavInsetPx(72, 0, 0), 72)
    check("effective mandatory larger",
        NavInsetLogic.effectiveNavInsetPx(36, 72, 0), 72)
    check("effective navBars zero gesture",
        NavInsetLogic.effectiveNavInsetPx(0, 72, 0), 72)
    check("effective tappable 3btn",
        NavInsetLogic.effectiveNavInsetPx(144, 0, 144), 144)
    check("effective all zero",
        NavInsetLogic.effectiveNavInsetPx(0, 0, 0), 0)
    // With effective inset, behind-bar pad covers full
    // gesture area even if navigationBars reported less.
    val eff = NavInsetLogic.effectiveNavInsetPx(36, 72, 0)
    check("effective behind pad", pad(eff, screen), 72)
    check("effective behind gap", gap(eff, screen), 30)

    // Stale/unknown geometry (decor not attached/laid out,
    // location (0,0), windowBottom = keyboard height):
    // provisional full pad, never the stuck-at-0 overlap.
    check("stale geometry provisional",
        NavInsetLogic.dockedBottomPaddingPx(gNav, 900, screen,
            geometryKnown = false), gNav)
    check("stale geometry 3btn provisional",
        NavInsetLogic.dockedBottomPaddingPx(bNav, 900, screen,
            geometryKnown = false), bNav)
    // Once geometry known: adjacent (system placement,
    // decorFits=true) pad 0; behind-bar pad full overlap.
    check("known adjacent pad",
        NavInsetLogic.dockedBottomPaddingPx(gNav, gTop, screen,
            geometryKnown = true), 0)
    check("known behind pad",
        NavInsetLogic.dockedBottomPaddingPx(gNav, screen, screen,
            geometryKnown = true), gNav)
    // Bottom row bounds above navTop in every known case:
    // gap asserted 30px (10dp) above, never negative.
    check("bottom row above navTop gesture", gap(gNav, screen), 30)
    check("bottom row above navTop 3btn", gap(bNav, screen), 30)
    check("bottom row above navTop adjacent", gap(gNav, gTop), 30)

    if (failures > 0) { println("NavInsetLogicTest: $failures FAIL"); kotlin.system.exitProcess(1) }
    println("NavInsetLogicTest: $total/$total PASS")
}
