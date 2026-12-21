package com.han.linka

import java.io.File

/** Simulates the service's commitChar Myanmar-ေ path on a plain
 *  string editor (cursor at end), mirroring MyanmarEInputLogic
 *  decisions exactly as LinkaKeyboardService applies them.
 *  [smart] = Myanmar Smart Input Mode ON (pre-vowel); OFF is
 *  canonical consonant-first plain commits. */
private class Editor(var text: String = "", val smart: Boolean = true) {
    var state = MyanmarEInputLogic.State()
    fun type(output: String) {
        val d = MyanmarEInputLogic.decide(output, text, state, smartMode = smart)
        state = d.state
        when (d.action) {
            MyanmarEInputLogic.Action.IGNORE -> Unit
            MyanmarEInputLogic.Action.REORDER_PENDING_E,
            MyanmarEInputLogic.Action.MEDIAL_BEFORE_E -> {
                text = text.dropLast(1) + output + "ေ"
            }
            MyanmarEInputLogic.Action.DROP_PROVISIONAL_THEN_COMMIT -> {
                text = text.dropLast(1) + output
            }
            MyanmarEInputLogic.Action.REORDER_TRAILING -> {
                text = text.dropLast(1) + output + d.trailing
            }
            MyanmarEInputLogic.Action.COMMIT -> text += output
        }
    }
    fun typeAll(vararg outputs: String) = outputs.forEach(::type)
    fun otherAction(suffix: String = "") {
        if (MyanmarEInputLogic.dropProvisionalOnOtherAction(text, state)) {
            text = text.dropLast(1)
        }
        state = MyanmarEInputLogic.State()
        text += suffix
    }
    fun backspace() {
        if (state.pendingE && text.lastOrNull() == 'ေ') {
            state = MyanmarEInputLogic.State()
            text = text.dropLast(1)
        } else if (text.isNotEmpty()) {
            state = MyanmarEInputLogic.State()
            text = text.dropLast(1)
        }
    }
}

fun main() {
    var n = 0
    fun check(cond: Boolean, msg: String) {
        n++; if (!cond) error("FAIL: $msg")
    }
    fun codes(s: String) = s.map { it.code }

    // ON: pre-vowel order -> canonical က(U+1000) ေ(U+1031).
    val beforeFirst = Editor().apply { typeAll("ေ", "က") }
    check(beforeFirst.text == "ကေ", "ON e+ka = ${beforeFirst.text}")
    check(codes(beforeFirst.text) == listOf(0x1000, 0x1031),
        "ON canonical order ${codes(beforeFirst.text)}")
    // ON: after-consonant reading disabled — က ေ က is က + ကေ,
    // never ကေက. (Bare က ေ alone is pending; kept if nothing
    // follows, stored ကေ.)
    check(Editor().apply { typeAll("က", "ေ", "က") }.text == "ကကေ",
        "ON after-order disabled")
    // OFF (default): consonant first, then ေ -> canonical ကေ.
    val off = Editor(smart = false).apply { typeAll("က", "ေ") }
    check(off.text == "ကေ" && codes(off.text) == listOf(0x1000, 0x1031),
        "OFF ka+e canonical")
    // OFF: ေ before consonant left exactly as typed, no reorder.
    val offPre = Editor(smart = false).apply { typeAll("ေ", "က") }
    check(offPre.text == "ေက" && codes(offPre.text) == listOf(0x1031, 0x1000),
        "OFF e+ka as typed")
    check(Editor(smart = false).apply { typeAll("က", "ေ", "ျ") }.text == "ကေျ",
        "OFF no medial reorder")
    check(Editor(smart = false).apply { typeAll("က", "ြ", "ေ") }.text == "ကြေ",
        "OFF canonical medial+e")

    // ON mid-word visual order: ေ မ ေ မ -> မေမေ.
    check(Editor().apply { typeAll("ေ", "မ", "ေ", "မ") }.text == "မေမေ",
        "ON mid-word visual order")
    // After another vowel: ကာကေ visual second syllable.
    check(Editor().apply { typeAll("က", "ာ", "ေ", "က") }.text == "ကာကေ",
        "pending after aa")
    // After space / punctuation.
    check(Editor("hi ").apply { typeAll("ေ", "က") }.text == "hi ကေ",
        "after space")
    check(Editor("က။").apply { typeAll("ေ", "က") }.text == "က။ကေ",
        "after punctuation")

    // No stealing: completed ကေ (ေ က) then next consonant ကေက.
    check(Editor().apply { typeAll("ေ", "က", "က") }.text == "ကေက",
        "previous syllable e not stolen")

    // Duplicates: pending ေ+ေ, and ကေ+ေ then space/other.
    check(Editor().apply { typeAll("ေ", "ေ", "က") }.text == "ကေ",
        "double pending e ignored")
    check(Editor().apply { typeAll("ေ", "က", "ေ"); otherAction(" ") }.text == "ကေ ",
        "provisional duplicate dropped on space")
    check(Editor().apply { typeAll("ေ", "က", "ေ", "ာ") }.text == "ကော",
        "provisional dropped before aa")
    // Medials land before ေ: ေ က ျ -> ကျေ; က ေ ျ -> ကျေ; ကျွေ.
    check(Editor().apply { typeAll("ေ", "က", "ျ") }.text == "ကျေ",
        "medial after pending reorder")
    check(Editor().apply { typeAll("က", "ေ", "ျ") }.text == "ကျေ",
        "late medial")
    check(Editor().apply { typeAll("ေ", "က", "ျ", "ွ") }.text == "ကျွေ",
        "two medials canonical")
    check(codes(Editor().apply { typeAll("ေ", "က", "ျ") }.text) ==
        listOf(0x1000, 0x103B, 0x1031), "medial code order")
    // Canonical medial order unchanged: က ျ ေ.
    check(Editor().apply { typeAll("က", "ျ", "ေ") }.text == "ကျေ",
        "canonical medial+e attaches")

    // Backspace cancels pending ေ only, syllable survives.
    check(Editor().apply { typeAll("ေ", "က", "ေ"); backspace() }.text == "ကေ",
        "backspace provisional only")
    check(Editor().apply { typeAll("ေ"); backspace(); type("က") }.text == "က",
        "backspace pending then consonant plain")

    // Mixed Myanmar-English untouched apart from the syllable.
    check(Editor().apply { typeAll("h", "i", " ", "ေ", "က", " ", "o", "k") }
        .text == "hi ကေ ok", "mixed text")
    // Other combining marks unaffected: ကိ ကုံ ကျ က် sequences plain.
    check(Editor().apply { typeAll("က", "ိ") }.text == "ကိ", "i sign")
    check(Editor().apply { typeAll("က", "ု", "ံ") }.text == "ကုံ", "u+anusvara")
    check(Editor().apply { typeAll("က", "်") }.text == "က်", "asat")
    // Selection forces plain commit, no reorder.
    val sel = MyanmarEInputLogic.decide("က", "ေ",
        MyanmarEInputLogic.State(pendingE = true), hasSelection = true,
        smartMode = true)
    check(sel.action == MyanmarEInputLogic.Action.COMMIT &&
        !sel.state.pendingE, "selection plain commit")
    // Stale pending (cursor moved, text no longer ends with ေ):
    val stale = MyanmarEInputLogic.decide("က", "abc",
        MyanmarEInputLogic.State(pendingE = true), smartMode = true)
    check(stale.action == MyanmarEInputLogic.Action.COMMIT, "stale pending no steal")

    // ON smart reordering: က+ြ+ေ and ေ+က+ြ both -> ကြေ canonical.
    val krae1 = Editor().apply { typeAll("က", "ြ", "ေ") }
    val krae2 = Editor().apply { typeAll("ေ", "က", "ြ") }
    check(krae1.text == "ကြေ" && krae2.text == "ကြေ", "krae both sequences")
    check(codes(krae1.text) == listOf(0x1000, 0x103C, 0x1031) &&
        codes(krae1.text) == codes(krae2.text), "krae code order")
    // ကြော် both sequences, canonical [1000 103C 1031 102C 103A].
    val kraw1 = Editor().apply { typeAll("က", "ြ", "ေ", "ာ", "်") }
    val kraw2 = Editor().apply { typeAll("ေ", "က", "ြ", "ာ", "်") }
    check(kraw1.text == "ကြော်" && kraw2.text == "ကြော်", "kraw both sequences")
    check(codes(kraw1.text) == listOf(0x1000, 0x103C, 0x1031, 0x102C, 0x103A) &&
        codes(kraw1.text) == codes(kraw2.text), "kraw code order")
    // Late medial before vowel, vowel before anusvara, duplicates.
    check(Editor().apply { typeAll("က", "ာ", "ျ") }.text == "ကျာ",
        "medial before aa")
    check(Editor().apply { typeAll("က", "ံ", "ု") }.text == "ကုံ",
        "u before anusvara")
    check(Editor().apply { typeAll("က", "ာ", "ာ") }.text == "ကာ",
        "duplicate vowel ignored")
    check(Editor().apply { typeAll("က", "ျ", "ျ") }.text == "ကျ",
        "duplicate medial ignored")
    check(Editor().apply { typeAll("က", "်", "်") }.text == "က်",
        "duplicate asat ignored")
    // Existing text outside the active sequence never modified:
    // cursor moved (stale state) into old text, consonant plain.
    check(Editor("ကေ").apply { type("က") }.text == "ကေက",
        "existing e-syllable untouched")

    // Language key: tap switches once, long-press picker only.
    check(LanguageKeyLogic.onRelease(false, false) ==
        LanguageKeyLogic.Action.SWITCH_LANGUAGE, "tap switches")
    check(LanguageKeyLogic.onRelease(true, false) ==
        LanguageKeyLogic.Action.NONE, "long-press release no switch")
    check(LanguageKeyLogic.onRelease(false, true) ==
        LanguageKeyLogic.Action.NONE, "cancelled no switch")
    check(LanguageKeyLogic.onLongPress(false) ==
        LanguageKeyLogic.Action.SHOW_INPUT_METHOD_PICKER, "hold shows picker")
    check(LanguageKeyLogic.onLongPress(true) ==
        LanguageKeyLogic.Action.NONE, "repeated hold no duplicate picker")

    // Wiring checks: picker API; Smart Input toggle, default OFF.
    val svc = File("app/src/main/java/com/han/linka/LinkaKeyboardService.kt")
        .readText()
    check("imm?.showInputMethodPicker()" in svc, "system picker API used")
    check("KeyType.SWITCH_LANG -> switchLanguage()" in svc,
        "tap still cycles language")
    check("smartMode = prefs.myanmarSmartInput" in svc,
        "service reads smart input pref per keypress")
    val prefs = File("app/src/main/java/com/han/linka/Prefs.kt").readText()
    check("myanmar_smart_input\", false" in prefs,
        "smart input pref defaults OFF")
    check("flexible_myanmar_e" !in prefs && "flexibleMyanmarE" !in svc,
        "old flexible toggle gone")
    val settings = File("app/src/main/java/com/han/linka/SettingsActivity.kt")
        .readText()
    check("Myanmar Smart Input Mode" in settings, "settings toggle present")
    check("Choose how to type ေ and automatically arrange" in settings,
        "settings description")
    check("myanmar smart input mode" in settings, "settings search keywords")
    check("prefs.myanmarSmartInput" in settings, "toggle wired to pref")

    println("MyanmarEInputTest: $n checks PASS")
}
