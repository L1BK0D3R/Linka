package com.han.linka

import java.io.File

fun main() {
    var n = 0
    fun check(cond: Boolean, msg: String) {
        n++; if (!cond) error("FAIL: $msg")
    }
    val d = KeyboardCustomizerLogic.Metrics()
    check(d.isDefault, "defaults are default")
    check(d.heightPercent == 100 && d.keyHeightDp == 54 &&
        d.spacingHDp == 2 && d.spacingVDp == 3 && d.widthPercent == 100,
        "defaults match pre-customizer keyboard")
    // Validation clamps every field.
    val wild = KeyboardCustomizerLogic.Metrics(500, 5, -3, 99, 10).validated()
    check(wild.heightPercent == 115 && wild.keyHeightDp == 44 &&
        wild.spacingHDp == 0 && wild.spacingVDp == 6 &&
        wild.widthPercent == 85, "min/max validation")
    check(!wild.isDefault, "clamped non-default")
    // Panel height: docked scales, floating untouched.
    check(KeyboardCustomizerLogic.panelHeightDp(280, d, false) == 280,
        "default height unchanged")
    check(KeyboardCustomizerLogic.panelHeightDp(
        280, d.copy(heightPercent = 110), false) == 308, "110% height")
    check(KeyboardCustomizerLogic.panelHeightDp(
        280, d.copy(heightPercent = 110), true) == 280,
        "floating height untouched")
    check(KeyboardCustomizerLogic.panelHeightDp(0, d, false) == 0,
        "zero base safe")
    // Width: side padding docked only.
    check(KeyboardCustomizerLogic.sidePaddingDp(400, d, false) == 0,
        "full width no padding")
    check(KeyboardCustomizerLogic.sidePaddingDp(
        400, d.copy(widthPercent = 90), false) == 20, "90% width padding")
    check(KeyboardCustomizerLogic.sidePaddingDp(
        400, d.copy(widthPercent = 90), true) == 0,
        "floating width untouched")
    check(KeyboardCustomizerLogic.sidePaddingDp(0, d, false) == 0,
        "zero screen safe")
    // Preview height grows with key height / height percent.
    check(KeyboardCustomizerLogic.previewHeightDp(d, 5) ==
        5 * (54 + 6), "preview default")
    check(KeyboardCustomizerLogic.previewHeightDp(
        d.copy(keyHeightDp = 72), 5) >
        KeyboardCustomizerLogic.previewHeightDp(d, 5),
        "preview taller keys")
    // Wiring: prefs persist, service applies, settings page exists.
    fun src(name: String) =
        File("app/src/main/java/com/han/linka/$name").readText()
    val prefs = src("Prefs.kt"); val service = src("LinkaKeyboardService.kt")
    val settings = src("SettingsActivity.kt")
    for (key in listOf("keyboard_height_percent", "key_spacing_h_dp",
        "key_spacing_v_dp", "keyboard_width_percent"))
        check(key in prefs, "pref $key persisted")
    check("customizerMetrics" in prefs, "metrics accessor")
    check("KeyboardCustomizerLogic.panelHeightDp" in service,
        "service applies height")
    check("KeyboardCustomizerLogic.sidePaddingDp" in service,
        "service applies width")
    check("prefs.keySpacingHDp" in service &&
        "prefs.keySpacingVDp" in service, "service applies spacing")
    check("Customize keyboard" in settings, "customizer page")
    check("customizerCard" in settings, "customizer card")
    check("Apply" in settings && "Cancel" in settings,
        "apply/cancel")
    check("Reset to default" in settings, "reset default")
    println("KeyboardCustomizerTest: $n/$n PASS")
}
