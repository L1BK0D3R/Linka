package com.han.linka

import java.io.File

/**
 * Plain-JVM tests for v1.97 (Han's AI-panel screenshot):
 *  1. Keyboard background continues seamlessly into the phone
 *     navigation-bar area (nav colour = palette background, no
 *     contrast scrim, icon contrast flips with theme, bottom
 *     inset padding so keys stay above the gesture bar).
 *  2. AI panel dedupe + compact: "Formal" was both a top action
 *     and a tone chip — the action is gone (Summarize instead),
 *     actions/chips are smaller, selected tone scrolls into view.
 * Run from the repo root:
 *   kotlinc tests/AiPanelNavTest.kt -include-runtime -d /tmp/t.jar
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
    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    val ai = File("app/src/main/java/com/han/linka/AiClient.kt").readText()
    val metrics = File(
        "app/src/main/java/com/han/linka/PanelMetrics.kt").readText()
    val readme = File("README.md").readText()
    val gradle = File("app/build.gradle.kts").readText()

    // --- Navigation bar seamless ---
    check("nav colour = palette background",
        svc.contains("win.navigationBarColor = palette.background"))
    check("no translucent nav flag",
        svc.contains("FLAG_TRANSLUCENT_NAVIGATION"))
    check("draws system bar backgrounds",
        svc.contains("FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS"))
    check("contrast scrim off (API 29+)",
        svc.contains("isNavigationBarContrastEnforced = false"))
    check("decor background = keyboard background",
        svc.contains("win.decorView.setBackgroundColor(palette.background)"))
    check("light-nav appearance follows palette.dark (API 30+)",
        svc.contains("APPEARANCE_LIGHT_NAVIGATION_BARS") &&
            svc.contains("if (palette.dark) 0"))
    check("light-nav flag fallback pre-API 30",
        svc.contains("SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR"))
    check("applied on create input view",
        svc.contains("overlay = over\n        applyNavigationBarColor()"))
    check("re-applied on window shown",
        svc.substringAfter("override fun onWindowShown()")
            .substringBefore("override fun").contains("applyFloatingPresentation"))
    check("re-applied on refresh (theme change)",
        svc.contains("if (!prefs.floatingMode) applyNavigationBarColor()"))
    check("outer frame background = keyboard background",
        svc.contains("setBackgroundColor(palette.background)\n" +
            "            // Docked does NOT draw behind the nav bar: decorFits"))
    check("bottom nav inset pads content (API 30 type)",
        svc.contains("WindowInsets.Type.navigationBars()).bottom"))
    check("bottom nav inset fallback pre-API 30",
        svc.contains("insets.systemWindowInsetBottom"))
    check("inset applied as bottom padding only",
        svc.contains("if (prefs.floatingMode) 0 else dockedNavPaddingPx(v)"))
    check("docked padding is measured overlap, not raw inset",
        svc.contains("NavInsetLogic.dockedBottomPaddingPx("))
    check("effective inset covers gesture area",
        svc.contains("NavInsetLogic.effectiveNavInsetPx(") &&
        svc.contains("getInsetsIgnoringVisibility"))
    check("docked pad recomputed on window shown",
        svc.substringAfter("override fun onWindowShown()")
            .substringBefore("override fun")
            .contains("reapplyDockedNavPadding()"))
    check("no decorFits=false anywhere (docked+floating fit)",
        !svc.contains("setDecorFitsSystemWindows(false)"))

    // --- AI panel dedupe ---
    val panel = svc.substringAfter("private fun buildAiPanel()")
        .substringBefore("private fun runAi")
    check("no Formal top action (tone chip covers it)",
        !panel.contains("\"formal\" to \"Formal\""))
    check("Summarize action present",
        panel.contains("\"summarize\" to \"Summarize\""))
    check("six actions, two rows of three",
        panel.contains("actions.chunked(3)") &&
            listOf("rewrite", "grammar", "translate",
                   "shorten", "summarize", "emoji")
                .all { panel.contains("\"$it\" to") })
    check("Formal tone chip still exists",
        ai.contains("Tone(\"formal\", \"Formal\""))
    check("summarize prompt present, formal prompt gone",
        ai.contains("\"summarize\" -> \"Summarize") &&
            !ai.contains("\"formal\" ->"))
    check("action labels stay text (Han)",
        panel.contains("text = label") &&
            panel.contains("text = tone.label"))

    // --- AI panel compact metrics ---
    fun constInt(name: String): Int =
        Regex("$name = (\\d+)").find(metrics)
            ?.groupValues?.get(1)?.toInt() ?: -1
    check("AI action height compact 36dp (was 40)",
        constInt("AI_ACTION_H_DP") == 36)
    check("AI tone chip height compact 32dp (was 36)",
        constInt("AI_TONE_CHIP_H_DP") == 32)
    check("AI action radius 10dp (was 12)",
        constInt("AI_ACTION_RADIUS_DP") == 10)
    check("panel uses action metric",
        panel.contains("dp(PanelMetrics.AI_ACTION_H_DP)"))
    check("panel uses chip metric",
        panel.contains("dp(PanelMetrics.AI_TONE_CHIP_H_DP)"))
    check("two action rows total 80dp (was 88)",
        (constInt("AI_ACTION_H_DP") + 4) * 2 == 80)
    check("tone label shortened",
        panel.contains("\"Tone · \${AiClient.toneById(prefs.aiTone).label}\""))
    check("selected tone chip scrolls into view",
        panel.contains("selectedChip = this") &&
            panel.contains("scrollTo(maxOf(0, chip.left - dp(12)), 0)"))

    // --- Version / docs ---
    check("versionName 2.03", gradle.contains("versionName = \"2.03\""))
    check("README version 2.03", readme.contains("Current version: **2.03**"))
    check("README no Formal action",
        !readme.contains("Translate / Formal / Shorten"))
    check("README seamless nav note",
        readme.contains("Seamless navigation bar"))

    println("\n$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
