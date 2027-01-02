package com.han.linka

import java.io.File

private var failures = 0
private fun check(name: String, cond: Boolean) {
    if (!cond) { failures++; println("FAIL: $name") }
}

fun main() {
    // Adjustable set: all tool panels, never the main keyboard
    // (docked drag bar removed v2.44) or emoji (own height pref).
    check("keyboard not adjustable",
        !PanelHeightLogic.isAdjustable(Panel.KEYBOARD))
    check("emoji not adjustable (own pref)",
        !PanelHeightLogic.isAdjustable(Panel.EMOJI))
    check("13 adjustable panels",
        PanelHeightLogic.ADJUSTABLE.size == 13)
    for (p in Panel.values()) {
        check("adjustable iff tool panel: $p",
            PanelHeightLogic.isAdjustable(p) ==
                (p != Panel.KEYBOARD && p != Panel.EMOJI))
    }

    // Per-panel pref keys are distinct.
    check("pref keys distinct",
        PanelHeightLogic.PREF_KEYS.distinct().size ==
            PanelHeightLogic.PREF_KEYS.size)
    check("pref key shape",
        PanelHeightLogic.prefKey(Panel.CLIPBOARD) ==
            "panel_height_delta_clipboard_dp")
    check("isPrefKey", PanelHeightLogic.isPrefKey(
        "panel_height_delta_calculator_dp") &&
        !PanelHeightLogic.isPrefKey("emoji_panel_height_dp"))

    // Delta clamping.
    check("delta clamp low",
        PanelHeightLogic.clampedDelta(-999) ==
            PanelHeightLogic.MIN_DELTA_DP)
    check("delta clamp high",
        PanelHeightLogic.clampedDelta(999) ==
            PanelHeightLogic.MAX_DELTA_DP)
    check("delta passthrough", PanelHeightLogic.clampedDelta(42) == 42)

    // Default: panel area unchanged, only the handle strip added.
    val def = 280
    val base = def + PanelHeightLogic.HANDLE_DP
    check("default total = default + handle",
        PanelHeightLogic.totalHeightDp(def, 0, 700) == base)
    check("grow by delta",
        PanelHeightLogic.totalHeightDp(def, 120, 700) == base + 120)
    check("shrink by delta",
        PanelHeightLogic.totalHeightDp(def, -80, 700) == base - 80)

    // Bounds: floor, screen cap, and the default is never shrunk
    // by the cap (landscape split-panel default over the cap).
    check("floor respected",
        PanelHeightLogic.totalHeightDp(def, -999, 700) ==
            PanelHeightLogic.MIN_TOTAL_DP)
    check("screen cap respected",
        PanelHeightLogic.totalHeightDp(def, 999, 500) == 500)
    check("default over cap not shrunk",
        PanelHeightLogic.totalHeightDp(620, 0, 500) ==
            620 + PanelHeightLogic.HANDLE_DP)
    check("negative delta still shrinks over-cap default",
        PanelHeightLogic.totalHeightDp(620, -100, 500) ==
            620 + PanelHeightLogic.HANDLE_DP - 100)
    check("split panel shrink cap keeps keys room",
        PanelHeightLogic.minTotalDp(544) ==
            544 + PanelHeightLogic.HANDLE_DP +
                PanelHeightLogic.MIN_DELTA_DP)
    check("max total capped by screen",
        PanelHeightLogic.maxTotalDp(def, 600) == 600)
    check("max total capped by delta range",
        PanelHeightLogic.maxTotalDp(def, 5000) ==
            base + PanelHeightLogic.MAX_DELTA_DP)

    // Drag round-trip: total -> delta -> total.
    for (total in listOf(base, base + 1, base + 200, base - 100)) {
        val delta = PanelHeightLogic.deltaForTotal(def, total)
        check("round trip $total",
            PanelHeightLogic.totalHeightDp(def, delta, 5000) == total)
    }
    check("double-tap reset delta is 0",
        PanelHeightLogic.deltaForTotal(def, base) == 0)

    // Backup: every panel key allowlisted as Int + clamped.
    for (key in PanelHeightLogic.PREF_KEYS) {
        check("backup allowlist $key",
            BackupLogic.SETTINGS_ALLOWLIST[key] == 'i')
    }
    val filtered = BackupLogic.filterSettings(mapOf(
        "panel_height_delta_clipboard_dp" to 9999,
        "panel_height_delta_ai_dp" to -9999,
        "panel_height_delta_tools_dp" to "tall"
    ))
    check("backup delta clamped high",
        filtered["panel_height_delta_clipboard_dp"] ==
            PanelHeightLogic.MAX_DELTA_DP)
    check("backup delta clamped low",
        filtered["panel_height_delta_ai_dp"] ==
            PanelHeightLogic.MIN_DELTA_DP)
    check("backup wrong type dropped",
        "panel_height_delta_tools_dp" !in filtered)

    // Wiring: handle added in showPanel for adjustable panels only,
    // delta persisted per panel, double-tap resets that panel.
    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt"
    ).readText()
    check("showPanel wraps adjustable",
        svc.contains("PanelHeightLogic.isAdjustable(target)"))
    check("handle built for panel",
        svc.contains("buildPanelDragHandle(panel = target)"))
    check("content height uses delta",
        svc.contains("prefs.panelHeightDeltaDp(panel)"))
    check("drag persists delta",
        svc.contains("PanelHeightLogic.deltaForTotal("))
    check("double-tap resets panel",
        svc.contains("prefs.setPanelHeightDeltaDp(panel, 0)"))
    // WMKeyboard bar look (v2.62): 16dp band, 36x4 pill at half
    // alpha, TalkBack taller/shorter in 48dp steps.
    check("WM bar band 16dp",
        PanelHeightLogic.HANDLE_DP == 16 &&
            BackPreserveLogic.SEARCH_HANDLE_DP == 16)
    check("WM pill 36x4", svc.contains("dp(36), dp(4)"))
    check("WM pill half alpha", svc.contains("Color.argb(128,"))
    check("talkback taller", svc.contains("Make the panel taller"))
    check("talkback shorter", svc.contains("Make the panel shorter"))
    check("talkback 48dp step", svc.contains("R.id.panel_make_taller -> 48"))
    check("main keyboard has no handle path",
        !svc.contains("buildPanelDragHandle(panel = Panel.KEYBOARD)"))
    val prefs = File(
        "app/src/main/java/com/han/linka/Prefs.kt").readText()
    check("prefs per-panel delta",
        prefs.contains("fun panelHeightDeltaDp(panel: Panel)") &&
            prefs.contains("fun setPanelHeightDeltaDp(panel: Panel"))
    check("version 2.70", File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.70\""))

    if (failures > 0) throw AssertionError("$failures failures")
    println("PanelHeightTest PASS")
}
