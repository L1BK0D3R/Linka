package com.han.linka

import java.io.File

/** v2.54: back collapses panel keys first; second back closes panel. */
private var failures = 0
private var checks = 0
private fun check(name: String, cond: Boolean) {
    checks++
    if (cond) println("PASS  $name") else { failures++; println("FAIL  $name") }
}

fun main() {
    val A = BackPreserveLogic.Action.CLOSE_PANEL
    // Search/panel/capture open -> back hides IME only, state kept.
    check("panel back closes panel",
        BackPreserveLogic.backAction(false, true) == A)
    check("overlay back closes overlay first",
        BackPreserveLogic.backAction(true, true) ==
            BackPreserveLogic.Action.HIDE_OVERLAY)
    // v2.15: back in emoji/GIF search collapses keys only.
    check("search keys visible back collapses keys",
        BackPreserveLogic.backAction(false, true, true) ==
            BackPreserveLogic.Action.COLLAPSE_PANEL_KEYS)
    check("keys collapsed back closes panel",
        BackPreserveLogic.backAction(false, true, false) == A)
    check("overlay wins over collapse",
        BackPreserveLogic.backAction(true, true, true) ==
            BackPreserveLogic.Action.HIDE_OVERLAY)
    check("collapsed height keeps results, drops keys",
        BackPreserveLogic.searchContentHeightDp(280, true) ==
            16 + 46 + 40 + 156 + 48)
    check("expanded height is split with full keyboard",
        BackPreserveLogic.searchContentHeightDp(280, false) ==
            280 + 16 + 46 + 40 + 156)
    // v2.16: adjustable search results height.
    check("custom results height expanded",
        BackPreserveLogic.searchContentHeightDp(280, false, 300) ==
            280 + 16 + 46 + 40 + 300)
    check("custom results height collapsed",
        BackPreserveLogic.searchContentHeightDp(280, true, 300) ==
            48 + 16 + 46 + 40 + 300)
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
            800 - 48 - 16 - 46 - 40 - 280)
    check("collapsed max frees keyboard room",
        BackPreserveLogic.searchResultsMaxDp(700, 48, 280, true) ==
            700 - 48 - 16 - 46 - 40 - 48)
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
    check("second back closes panel", onKeyDown.contains("closePanelOnBack()"))
    check("back collapses panel keys", onKeyDown.contains("collapsePanelKeys()"))
    check("all split panels collapse",
        svc.contains("panel == Panel.DICTIONARY -> true") &&
            svc.contains("panel == Panel.NOTEPAD -> noteCapture"))
    check("collapsed shows show-keyboard bar",
        svc.contains("buildShowKeyboardBar()"))
    check("tap field expands keys",
        svc.contains("if (searchKeysCollapsed) expandSearchKeys()"))
    check("collapse does not hide IME",
        svc.substringAfter("private fun collapsePanelKeys()")
            .substringBefore("private fun expandPanelKeys()")
            .let { !it.contains("requestHideSelf") && it.contains("showPanel(panel)") })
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
    check("version 2.77",
        File("app/build.gradle.kts").readText().contains("versionName = \"2.77\""))

    println("$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
