package com.han.linka

import java.io.File

private var failures = 0
private var checks = 0
private fun check(name: String, cond: Boolean) {
    checks++
    if (cond) println("PASS  $name") else { failures++; println("FAIL  $name") }
}

fun main() {
    // Policy: Myanmar layout + secondary + previous match + in window.
    check("english never swaps",
        !KeyDoubleTapLogic.shouldSwap(false, true, true, true))
    check("myanmar consonant swaps",
        KeyDoubleTapLogic.shouldSwap(true, true, true, true))
    check("no secondary no swap",
        !KeyDoubleTapLogic.shouldSwap(true, false, true, true))
    check("previous mismatch no swap",
        !KeyDoubleTapLogic.shouldSwap(true, true, false, true))
    check("pause repeats base (outside window)",
        !KeyDoubleTapLogic.shouldSwap(true, true, true, false))
    check("window is 320ms", KeyDoubleTapLogic.WINDOW_MS == 320L)

    // Same key again -> its secondary, for every kind of key.
    check("consonant မ -> အ",
        KeyDoubleTapLogic.replacementFor("မ", "မ", "အ", true) == "အ")
    check("top row ဈ -> ၁",
        KeyDoubleTapLogic.replacementFor("ဈ", "ဈ", "၁", true) == "၁")
    check("sign toggle ါ -> ွ kept",
        KeyDoubleTapLogic.replacementFor("ါ", "ါ", "ွ", true) == "ွ")
    check("medial ျ -> ှ kept",
        KeyDoubleTapLogic.replacementFor("ျ", "ျ", "ှ", true) == "ှ")
    check("ေ -> ဗ",
        KeyDoubleTapLogic.replacementFor("ေ", "ေ", "ဗ", true) == "ဗ")
    check("multi-char secondary ဆ -> ဍ",
        KeyDoubleTapLogic.replacementFor("ဆ", "ဆ", "ဍ", true) == "ဍ")
    check("bottom ၊ -> ။",
        KeyDoubleTapLogic.replacementFor("၊", "၊", "။", true) == "။")

    // Shift turns off after first tap: same position now shows the
    // normal-layer key, whose output is the shifted key's secondary.
    check("shift ဍ then ဈ at same position -> ဈ",
        KeyDoubleTapLogic.replacementFor("ဈ", "ဍ", "ဈ", true) == "ဈ")
    check("shift ၁ then ဈ at same position -> ဈ",
        KeyDoubleTapLogic.replacementFor("ဈ", "၁", "ဈ", true) == "ဈ")

    // Different physical key must never swap (မ then အ is two chars).
    check("different key no swap",
        KeyDoubleTapLogic.replacementFor("အ", "မ", "အ", false) == null)
    check("unrelated second key no swap",
        KeyDoubleTapLogic.replacementFor("က", "မ", "အ", true) == null)
    check("no secondary recorded no swap",
        KeyDoubleTapLogic.replacementFor("မ", "မ", null, true) == null)
    check("secondary equals base no swap",
        KeyDoubleTapLogic.replacementFor("၏", "၏", "၏", true) == null)

    // Inserted-text matching incl. auto ာ/ါ and ော/ေါ variants.
    check("exact match",
        KeyDoubleTapLogic.insertedMatches("မ", "မ", autoAa = true))
    check("autoAa ါ key inserted ာ",
        KeyDoubleTapLogic.insertedMatches("ာ", "ါ", autoAa = true))
    check("autoAa ာ key inserted ါ",
        KeyDoubleTapLogic.insertedMatches("ါ", "ာ", autoAa = true))
    check("autoAa ော key inserted ေါ",
        KeyDoubleTapLogic.insertedMatches("ေါ", "ော", autoAa = true))
    check("no autoAa no variant match",
        !KeyDoubleTapLogic.insertedMatches("ာ", "ါ", autoAa = false))
    check("different text no match",
        !KeyDoubleTapLogic.insertedMatches("က", "မ", autoAa = true))
    check("null before no match",
        !KeyDoubleTapLogic.insertedMatches(null, "မ", autoAa = true))

    // Wiring: service tracks position+secondary, excludes capture and
    // symbol/numpad layers, clears held-ေ preview instead of deleting.
    val service = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    check("service uses replacementFor with position",
        "KeyDoubleTapLogic.replacementFor(" in service &&
        "position == lastTapPosition" in service)
    check("service excludes capture/symbols/numpad",
        "!captureActive()" in service && "!numpadLayer" in service)
    check("held-e preview cleared not deleted",
        "heldPreview" in service && "resolveMyanmarEPending()" in service)

    println("KeyDoubleTapLogicTest: ${checks - failures}/$checks passed")
    if (failures > 0) kotlin.system.exitProcess(1)
}
