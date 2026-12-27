package com.han.linka

import java.io.File

/** System back hides IME preserving panel/search; explicit ✕/‹ exits. */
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
    check("explicit chevron still exits search",
        svc.contains("if (forGif) exitGifSearch() else exitEmojiSearch()"))
    check("onStart restores preserved",
        svc.contains("BackPreserveLogic.shouldRestore("))
    check("onStart reset clears gif search flags",
        svc.contains("gifSearchMode = false; gifSearchCapture = false\n        langPickerSide = null") ||
            svc.contains("gifSearchMode = false; gifSearchCapture = false"))
    check("version 2.14",
        File("app/build.gradle.kts").readText().contains("versionName = \"2.14\""))

    println("$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
