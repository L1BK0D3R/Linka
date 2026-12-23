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

    // --- AI assistant redesign ---
    val panel = svc.substringAfter("private fun buildAiPanel()")
        .substringBefore("private fun runAi")
    check("dedicated dark assistant surface",
        panel.contains("val aiBg = if (palette.dark) palette.background") &&
        panel.contains("setBackgroundColor(aiBg)"))
    check("compact header with settings and close",
        panel.contains("AI_HEADER_H_DP") &&
        panel.contains("AI Settings") &&
        panel.contains("Back to keyboard"))
    check("single horizontal action rail",
        panel.contains("actionRail") &&
        panel.contains("HorizontalScrollView(this)") &&
        !panel.contains("actions.chunked(3)"))
    check("all six AI actions retained",
        listOf("rewrite", "grammar", "translate", "shorten", "summarize", "emoji")
            .all { panel.contains("\"$it\" to") })
    check("context preview remains non-selectable",
        panel.contains("setTextIsSelectable(false)") &&
        panel.contains("SELECTED TEXT"))
    check("tone picker collapsed and expandable",
        panel.contains("aiToneExpanded") &&
        panel.contains("Expand tone choices") &&
        panel.contains("for (tone in AiClient.tones)"))
    check("tone picker collapses when leaving AI",
        svc.contains("if (target != Panel.AI) aiToneExpanded = false"))
    check("all tone chips remain text-labelled",
        panel.contains("text = tone.label") &&
        panel.contains("prefs.aiTone = tone.id"))
    check("selected tone remains visible after expansion",
        panel.contains("scrollTo(maxOf(0, chip.left - dp(12)), 0)"))
    check("offline emoji fallback and result actions remain wired",
        panel.contains("Insert all emoji") &&
        panel.contains("runAi(action)") &&
        panel.contains("replaceWithAiResult(result)") &&
        panel.contains("Discard"))
    check("AI status and Gemini setup remain available",
        panel.contains("Gemini key needed") &&
        panel.contains("openSettings()"))
    fun constInt(name: String): Int =
        Regex("$name = (\\d+)").find(metrics)
            ?.groupValues?.get(1)?.toInt() ?: -1
    check("AI compact header metric", constInt("AI_HEADER_H_DP") == 52)
    check("AI action rail touch height", constInt("AI_ACTION_H_DP") >= 38)
    check("AI tone chips compact", constInt("AI_TONE_CHIP_H_DP") == 30)
    check("AI tone header metric", constInt("AI_TONE_HEADER_H_DP") == 40)

    // --- Toolbar overflow while composing ---
    val typingToolbar = svc.substringAfter("private fun updateToolbarToolsForTyping()")
        .substringBefore("private fun refreshToolbar()")
    check("typing does not forcibly collapse the More tools overflow",
        !typingToolbar.contains("if (typing && toolbarExpanded)") &&
        typingToolbar.contains("toolbarToolsHidden = typing && !toolbarUserUnhidden"))
    check("More tools button can still expand overflow while typing",
        svc.substringAfter("private fun moreButton()")
            .substringBefore("private data class OverflowItem")
            .contains("toolbarExpanded = !toolbarExpanded") &&
        svc.substringAfter("private fun buildToolbar()")
            .substringBefore("private fun buildVoiceToolbar()")
            .contains("if (toolbarExpanded)"))

    // --- Version / docs ---
    check("versionName 2.12", gradle.contains("versionName = \"2.12\""))
    check("README version 2.12", readme.contains("Current version: **2.12**"))
    check("README no Formal action",
        !readme.contains("Translate / Formal / Shorten"))
    check("README seamless nav note",
        readme.contains("Seamless navigation bar"))

    println("\n$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
