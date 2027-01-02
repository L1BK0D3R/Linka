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
    // Medial first tap is reordered before ေ, so the typed key is no
    // longer the final code point. Double-tap must remove both chars.
    check("reordered ျ before ေ still matches first tap",
        KeyDoubleTapLogic.insertedMatches("အရျေ", "ျ", autoAa = true))
    check("reordered medial deletes complete medial + suffix tail",
        KeyDoubleTapLogic.replacementDeleteCount("အရျေ့", "ျ", true) == 3)
    check("reordered medial replacement preserves ေ and ့",
        KeyDoubleTapLogic.reorderedMedialReplacement("အရျေ့", "ျ", "ှ") == "ှေ့")
    check("reordered medial replacement preserves ေ alone",
        KeyDoubleTapLogic.reorderedMedialReplacement("အရျေ", "ျ", "ှ") == "ှေ")
    check("ordinary medial deletes only itself",
        KeyDoubleTapLogic.replacementDeleteCount("အရျ", "ျ", true) == 1)
    check("different text has no replacement delete count",
        KeyDoubleTapLogic.replacementDeleteCount("အရ", "ျ", true) == 0)
    check("null before no match",
        !KeyDoubleTapLogic.insertedMatches(null, "မ", autoAa = true))

    // Co-occurring sign pairs (v2.79): base + secondary both belong
    // to the syllable, so double tap ADDS the secondary instead of
    // replacing the base. Han's case: ပြ + double-ြ -> ပြဲ, not ပဲ.
    fun plan(before: String, output: String, secondary: String) =
        KeyDoubleTapLogic.coOccurringPlan(before, output, secondary, true)
    check("ပြ double-ြ adds ဲ (ပြဲ)",
        plan("ပြ", "ြ", "ဲ") ==
            KeyDoubleTapLogic.CoOccurringPlan(0, "ဲ", true))
    check("ပြြ duplicate medial deleted then ဲ (ပြဲ, Smart off)",
        plan("ပြြ", "ြ", "ဲ") ==
            KeyDoubleTapLogic.CoOccurringPlan(1, "ဲ", true))
    check("ကျ double-ျ adds ှ (ကျှ)",
        plan("ကျ", "ျ", "ှ") ==
            KeyDoubleTapLogic.CoOccurringPlan(0, "ှ", true))
    check("ကွ double-ွ adds ါ via commitChar (ကွာ auto)",
        plan("ကွ", "ွ", "ါ") ==
            KeyDoubleTapLogic.CoOccurringPlan(0, "ါ", true))
    check("ကံ double-ံ adds ့ (ကံ့)",
        plan("ကံ", "ံ", "့") ==
            KeyDoubleTapLogic.CoOccurringPlan(0, "့", true))
    check("ကုံ double-ံ adds ့ (ကုံ့)",
        plan("ကုံ", "ံ", "့")?.commit == "့")
    // Same pairs typed in reverse order: secondary goes in front.
    check("ကဲ double-ဲ inserts ြ before (ကြဲ)",
        plan("ကဲ", "ဲ", "ြ") ==
            KeyDoubleTapLogic.CoOccurringPlan(1, "ြဲ"))
    check("ကှ double-ှ inserts ျ before (ကျှ)",
        plan("ကှ", "ှ", "ျ") ==
            KeyDoubleTapLogic.CoOccurringPlan(1, "ျှ"))
    check("ကာ double-ါ inserts ွ before, short ာ (ကွာ)",
        plan("ကာ", "ါ", "ွ") ==
            KeyDoubleTapLogic.CoOccurringPlan(1, "ွာ"))
    check("ပါ tall double-ါ still ကွာ-style short (ပွာ)",
        plan("ပါ", "ါ", "ွ")?.commit == "ွာ")
    check("က့ double-့ inserts ံ before (ကံ့)",
        plan("က့", "့", "ံ") ==
            KeyDoubleTapLogic.CoOccurringPlan(1, "ံ့"))
    check("ကု့ double-့ inserts ံ before (ကုံ့)",
        plan("ကု့", "့", "ံ")?.commit == "ံ့")
    // Already complete syllable: no-op, never duplicate/delete.
    check("ပြဲ double-ြ no-op",
        plan("ပြဲ", "ြ", "ဲ") == KeyDoubleTapLogic.CoOccurringPlan(0, ""))
    check("ပြဲ double-ဲ no-op",
        plan("ပြဲ", "ဲ", "ြ") == KeyDoubleTapLogic.CoOccurringPlan(0, ""))
    check("ကွာ double-ွ no-op",
        plan("ကွာ", "ွ", "ါ") == KeyDoubleTapLogic.CoOccurringPlan(0, ""))
    check("ကွာ double-ါ no-op",
        plan("ကွာ", "ါ", "ွ") == KeyDoubleTapLogic.CoOccurringPlan(0, ""))
    check("ကံ့ double-့ no-op",
        plan("ကံ့", "့", "ံ") == KeyDoubleTapLogic.CoOccurringPlan(0, ""))
    check("ကျှ double-ှ no-op",
        plan("ကျှ", "ှ", "ျ") == KeyDoubleTapLogic.CoOccurringPlan(0, ""))
    check("earlier syllable does not block (ကွာကာ -> ကွာကွာ)",
        plan("ကွာကာ", "ါ", "ွ")?.commit == "ွာ")
    // Reordered medial before ေ keeps both medials.
    check("ကျေ double-ျ adds ှ before ေ (ကျှေ)",
        plan("ကျေ", "ျ", "ှ") ==
            KeyDoubleTapLogic.CoOccurringPlan(2, "ျှေ"))
    check("ကှေ double-ှ inserts ျ before ှေ (ကျှေ)",
        plan("ကှေ", "ှ", "ျ") ==
            KeyDoubleTapLogic.CoOccurringPlan(2, "ျှေ"))
    // Standalone sign / occupied vowel / mutual pairs: plain toggle.
    check("standalone ြ toggles (no plan)", plan("ြ", "ြ", "ဲ") == null)
    check("standalone after space toggles", plan("က ြ", "ြ", "ဲ") == null)
    check("ကြော vowel occupied, no plan", plan("ကြော", "ြ", "ဲ") == null)
    check("ကာြ vowel before medial, no plan", plan("ကာြ", "ြ", "ဲ") == null)
    check("ိ/ီ mutual, no plan", plan("ကိ", "ိ", "ီ") == null)
    check("်/္ mutual, no plan", plan("ကျ်", "်", "္") == null)
    check("consonant pair, no plan", plan("မ", "မ", "၎င်း") == null)
    check("ေ/ဗ pair, no plan", plan("ကေ", "ေ", "ဗ") == null)
    check("ု/ဒ pair, no plan", plan("ကု", "ု", "ဒ") == null)
    check("ာ/ဦ row4 pair, no plan", plan("ကာ", "ာ", "ဦ") == null)
    check("version 2.79",
        File("app/build.gradle.kts").readText()
            .contains("versionName = \"2.79\""))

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
    check("double-tap reads context for reordered medials",
        "getTextBeforeCursor(\n                                16, 0)" in service)
    check("double-tap restores reordered vowel/tone suffix",
        "reorderedMedialReplacement(" in service &&
        "ic?.commitText(reorderedReplacement, 1)" in service)
    check("service applies co-occurring sign plan",
        "KeyDoubleTapLogic.coOccurringPlan(" in service &&
        "coPlan.viaCommitChar" in service)

    println("KeyDoubleTapLogicTest: ${checks - failures}/$checks passed")
    if (failures > 0) kotlin.system.exitProcess(1)
}
