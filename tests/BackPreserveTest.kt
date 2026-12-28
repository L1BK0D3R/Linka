package com.han.linka

import java.io.File

/** Back collapses search keys first; then hides IME preserving; ✕/‹ exits. */
private var failures = 0
private var checks = 0
private fun check(name: String, cond: Boolean) {
    checks++
    if (cond) println("PASS  $name") else { failures++; println("FAIL  $name") }
}

fun main() {
    val A = BackPreserveLogic.Action.HIDE_IME_PRESERVE
    // Search/panel/capture open -> back hides IME only, state kept.
    check("emoji/gif search back preserves",
        BackPreserveLogic.backAction(false, true) == A)
    check("overlay back closes overlay first",
        BackPreserveLogic.backAction(true, true) ==
            BackPreserveLogic.Action.HIDE_OVERLAY)
    // v2.15: back in emoji/GIF search collapses keys only.
    check("search keys visible back collapses keys",
        BackPreserveLogic.backAction(false, true, true) ==
            BackPreserveLogic.Action.COLLAPSE_SEARCH_KEYS)
    check("search keys collapsed back hides preserving",
        BackPreserveLogic.backAction(false, true, false) == A)
    check("overlay wins over collapse",
        BackPreserveLogic.backAction(true, true, true) ==
            BackPreserveLogic.Action.HIDE_OVERLAY)
    check("collapsed height keeps results, drops keys",
        BackPreserveLogic.searchContentHeightDp(280, true) ==
            24 + 46 + 40 + 156 + 48)
    check("expanded height is split with full keyboard",
        BackPreserveLogic.searchContentHeightDp(280, false) ==
            280 + 24 + 46 + 40 + 156)
    // v2.16: adjustable search results height.
    check("custom results height expanded",
        BackPreserveLogic.searchContentHeightDp(280, false, 300) ==
            280 + 24 + 46 + 40 + 300)
    check("custom results height collapsed",
        BackPreserveLogic.searchContentHeightDp(280, true, 300) ==
            48 + 24 + 46 + 40 + 300)
    check("results default when unsaved",
        BackPreserveLogic.clampedSearchResultsHeightDp(0, 400) == 156)
    check("results clamped to min",
        BackPreserveLogic.clampedSearchResultsHeightDp(40, 400) == 104)
    check("results clamped to fit max",
        BackPreserveLogic.clampedSearchResultsHeightDp(500, 300) == 300)
    check("results default clamped on tiny screen",
        BackPreserveLogic.clampedSearchResultsHeightDp(0, 104) == 104)
    check("expanded max reserves full keyboard",
        BackPreserveLogic.searchResultsMaxDp(800, 48, 280, false) ==
            800 - 48 - 24 - 46 - 40 - 280)
    check("collapsed max frees keyboard room",
        BackPreserveLogic.searchResultsMaxDp(700, 48, 280, true) ==
            700 - 48 - 24 - 46 - 40 - 48)
    check("results max never below min",
        BackPreserveLogic.searchResultsMaxDp(400, 48, 280, false) == 104)
    check("results max capped",
        BackPreserveLogic.searchResultsMaxDp(2000, 48, 280, true) == 560)
    check("plain keyboard back is system hide",
        BackPreserveLogic.backAction(false, false) ==
            BackPreserveLogic.Action.SYSTEM_HIDE)

    // Restore gating.
    val key = BackPreserveLogic.editorKey("com.example.chat", 7, 1)
    check("editor key built", key == "com.example.chat|7|1")
    check("editor key null pkg", BackPreserveLogic.editorKey(null, 7, 1) == null)
    check("editor key ignores input flags",
        BackPreserveLogic.editorKey("com.example.chat", 7, 0x8001) == key)
    check("editor key blank pkg", BackPreserveLogic.editorKey(" ", 7, 1) == null)
    check("restore same field",
        BackPreserveLogic.shouldRestore(key, key, false, false))
    check("restore restarting session",
        BackPreserveLogic.shouldRestore(key, "other|1|1", true, false))
    check("no restore different field",
        !BackPreserveLogic.shouldRestore(key, "other|1|1", false, false))
    check("no restore nothing preserved",
        !BackPreserveLogic.shouldRestore(null, key, true, false))
    check("no restore into incognito field",
        !BackPreserveLogic.shouldRestore(key, key, true, true))

    // Wiring: back handler must not exit search/panels any more.
    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    val onKeyDown = svc.substringAfter("override fun onKeyDown")
        .substringBefore("override fun onKeyUp")
    check("back does not exit emoji search", !onKeyDown.contains("exitEmojiSearch"))
    check("back does not exit gif search", !onKeyDown.contains("exitGifSearch"))
    check("back does not close panel", !onKeyDown.contains("showPanel(Panel.KEYBOARD)"))
    check("back hides preserving", onKeyDown.contains("hideImePreservingPanel()"))
    check("back collapses search keys", onKeyDown.contains("collapseSearchKeys()"))
    check("collapsed shows show-keyboard bar",
        svc.contains("buildShowKeyboardBar()"))
    check("tap field expands keys",
        svc.contains("if (searchKeysCollapsed) expandSearchKeys()"))
    check("collapse does not hide IME",
        svc.substringAfter("private fun collapseSearchKeys()")
            .substringBefore("private fun expandSearchKeys()")
            .let { !it.contains("requestHideSelf") && it.contains("showPanel(Panel.EMOJI)") })
    check("explicit chevron still exits search",
        svc.contains("if (forGif) exitGifSearch() else exitEmojiSearch()"))
    check("onStart restores preserved",
        svc.contains("BackPreserveLogic.shouldRestore("))
    check("onStart reset clears gif search flags",
        svc.contains("gifSearchMode = false; gifSearchCapture = false\n        langPickerSide = null") ||
            svc.contains("gifSearchMode = false; gifSearchCapture = false"))
    check("search drag handle in both search branches",
        svc.split("buildPanelDragHandle(searchResults = true)").size == 3)
    check("search results height persisted",
        svc.contains("prefs.searchResultsHeightDp = heightDp - overhead"))
    check("search results double-tap reset",
        svc.contains("prefs.searchResultsHeightDp = 0"))
    check("search results pref shared",
        File("app/src/main/java/com/han/linka/Prefs.kt").readText()
            .contains("\"search_results_height_dp\""))
    check("version 2.25",
        File("app/build.gradle.kts").readText().contains("versionName = \"2.25\""))

    println("$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
