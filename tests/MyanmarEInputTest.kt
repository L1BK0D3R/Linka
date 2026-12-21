package com.han.linka

import java.io.File

/** Simulates the service's commitChar flexible-ေ path on a plain
 *  string editor (cursor at end), mirroring MyanmarEInputLogic
 *  decisions exactly as LinkaKeyboardService applies them. */
private class Editor(var text: String = "") {
    var state = MyanmarEInputLogic.State()
    fun type(output: String) {
        val d = MyanmarEInputLogic.decide(output, text, state)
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

    // Both orders -> same canonical code points က(U+1000) ေ(U+1031).
    val beforeFirst = Editor().apply { typeAll("ေ", "က") }
    val afterFirst = Editor().apply { typeAll("က", "ေ") }
    check(beforeFirst.text == "ကေ", "e+ka = ${beforeFirst.text}")
    check(afterFirst.text == "ကေ", "ka+e = ${afterFirst.text}")
    check(codes(beforeFirst.text) == listOf(0x1000, 0x1031),
        "canonical order ${codes(beforeFirst.text)}")
    check(codes(beforeFirst.text) == codes(afterFirst.text),
        "both sequences identical code points")

    // Mid-word visual order: မေမေ typed မ ေ ေ မ and မ ေ မ ေ.
    check(Editor().apply { typeAll("မ", "ေ", "ေ", "မ") }.text == "မေမေ",
        "mid-word visual order")
    check(Editor().apply { typeAll("မ", "ေ", "မ", "ေ") }.text == "မေမေ",
        "mid-word canonical order")
    // After another vowel: ကာကေ visual second syllable.
    check(Editor().apply { typeAll("က", "ာ", "ေ", "က") }.text == "ကာကေ",
        "pending after aa")
    // After space / punctuation.
    check(Editor("hi ").apply { typeAll("ေ", "က") }.text == "hi ကေ",
        "after space")
    check(Editor("က။").apply { typeAll("ေ", "က") }.text == "က။ကေ",
        "after punctuation")

    // No stealing: completed ကေ then next consonant stays ကေက.
    check(Editor().apply { typeAll("က", "ေ", "က") }.text == "ကေက",
        "previous syllable e not stolen")

    // Duplicates: pending ေ+ေ, and ကေ+ေ then space/other.
    check(Editor().apply { typeAll("ေ", "ေ", "က") }.text == "ကေ",
        "double pending e ignored")
    check(Editor().apply { typeAll("က", "ေ", "ေ"); otherAction(" ") }.text == "ကေ ",
        "provisional duplicate dropped on space")
    check(Editor().apply { typeAll("က", "ေ", "ေ", "ာ") }.text == "ကော",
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
    check(Editor().apply { typeAll("က", "ေ", "ေ"); backspace() }.text == "ကေ",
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
        MyanmarEInputLogic.State(pendingE = true), hasSelection = true)
    check(sel.action == MyanmarEInputLogic.Action.COMMIT &&
        !sel.state.pendingE, "selection plain commit")
    // Stale pending (cursor moved, text no longer ends with ေ):
    val stale = MyanmarEInputLogic.decide("က", "abc",
        MyanmarEInputLogic.State(pendingE = true))
    check(stale.action == MyanmarEInputLogic.Action.COMMIT, "stale pending no steal")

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

    // Wiring checks: picker API; flexible e always on, no toggle.
    val svc = File("app/src/main/java/com/han/linka/LinkaKeyboardService.kt")
        .readText()
    check("imm?.showInputMethodPicker()" in svc, "system picker API used")
    check("KeyType.SWITCH_LANG -> switchLanguage()" in svc,
        "tap still cycles language")
    val prefs = File("app/src/main/java/com/han/linka/Prefs.kt").readText()
    check("flexible_myanmar_e" !in prefs && "flexibleMyanmarE" !in prefs,
        "no flexible e preference")
    check("flexibleMyanmarE" !in svc, "service not gated by a setting")
    val settings = File("app/src/main/java/com/han/linka/SettingsActivity.kt")
        .readText()
    check("Flexible Myanmar" !in settings &&
        "flexible myanmar e input" !in settings, "no settings toggle/search")

    println("MyanmarEInputTest: $n checks PASS")
}
