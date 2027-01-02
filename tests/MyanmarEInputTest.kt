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
        // Applied generically from the decision (exact delete
        // count + commit text), as the service does — the editor
        // does not re-derive any reordering itself.
        when (d.action) {
            MyanmarEInputLogic.Action.IGNORE -> Unit
            MyanmarEInputLogic.Action.REORDER_PENDING_E -> {
                text = text.dropLast(1) + output + "ေ"
            }
            MyanmarEInputLogic.Action.DROP_PROVISIONAL_THEN_COMMIT -> {
                text = text.dropLast(1) + output
            }
            MyanmarEInputLogic.Action.REORDER_SUFFIX -> {
                text = text.dropLast(d.deleteCount) + (d.commit ?: output)
            }
            MyanmarEInputLogic.Action.COMMIT -> text += d.commit ?: output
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
        when (MyanmarEInputLogic.backspaceAction(text, state)) {
            // Cancel held ေ alone; consonant stays.
            MyanmarEInputLogic.BackspaceAction.CANCEL_HELD_E ->
                state = MyanmarEInputLogic.State()
            MyanmarEInputLogic.BackspaceAction.DELETE_E_ONLY -> {
                state = MyanmarEInputLogic.State()
                text = text.dropLast(1)
            }
            MyanmarEInputLogic.BackspaceAction.NORMAL -> {
                state = MyanmarEInputLogic.State()
                if (text.isNotEmpty()) text = text.dropLast(1)
            }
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
    // ON strict: ေ after a bare consonant is NOT inserted.
    val strict = Editor().apply { typeAll("က", "ေ") }
    check(strict.text == "က" && codes(strict.text) == listOf(0x1000),
        "ON ka+e rejected, not inserted: ${strict.text}")
    check(strict.state.heldE && !strict.state.pendingE,
        "ON rejected e held invisibly only")
    check(Editor().apply { typeAll("က", "ေ"); otherAction(" ") }.text == "က ",
        "ON rejected e dropped on space, no pending left")
    // Held ေ belongs to the NEXT consonant (its pre-vowel),
    // never the previous one: က+ေ+က -> ကကေ, not ကေက.
    val heldNext = Editor().apply { typeAll("က", "ေ", "က") }
    check(heldNext.text == "ကကေ" &&
        codes(heldNext.text) == listOf(0x1000, 0x1000, 0x1031),
        "ON ka+e+ka = ka-kae (e on 2nd): ${heldNext.text}")
    check(!heldNext.state.heldE && !heldNext.state.pendingE,
        "held e cleared after next consonant")
    // Exact reported bug: ရေပြ + ေ + လ -> ရေပြလေ.
    val bug = Editor("ရေပြ").apply { typeAll("ေ", "လ") }
    check(bug.text == "ရေပြလေ",
        "held e after bare cluster + la = yaypya-lay: ${bug.text}")
    check(codes(bug.text) == listOf(0x101B, 0x1031, 0x1015, 0x103C,
        0x101C, 0x1031), "bug code order ${codes(bug.text)}")
    check(Editor().apply { typeAll("ကျ", "ေ") }.text == "ကျ",
        "ON e after bare cluster held, not inserted")
    check(Editor().apply { typeAll("က", "ေ", "ေ", "က") }.text == "ကကေ",
        "ON double held e: one resolves on next consonant")
    // Held ေ + Enter/other action: dropped, nothing inserted.
    check(Editor().apply { typeAll("က", "ေ"); otherAction("\n") }.text == "က\n",
        "held e dropped on enter")
    // Held ေ then English: dropped, mixed text intact.
    check(Editor().apply { typeAll("က", "ေ", "a") }.text == "ကa",
        "held e dropped before english, no leak")
    // Decision-level (service integration): heldE + consonant
    // must be one COMMIT of consonant+ေ, state cleared — the
    // service commits decision.commit verbatim (checked below).
    val heldDecision = MyanmarEInputLogic.decide("လ", "ရေပြ",
        MyanmarEInputLogic.State(heldE = true), smartMode = true)
    check(heldDecision.action == MyanmarEInputLogic.Action.COMMIT &&
        heldDecision.commit == "လေ" &&
        codes(heldDecision.commit!!) == listOf(0x101C, 0x1031) &&
        !heldDecision.state.heldE,
        "heldE+consonant decision commits la+e once: $heldDecision")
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
        "held e completed by late medial")
    check(Editor().apply { typeAll("ေ", "က", "ျ", "ွ") }.text == "ကျွေ",
        "two medials canonical")
    check(codes(Editor().apply { typeAll("ေ", "က", "ျ") }.text) ==
        listOf(0x1000, 0x103B, 0x1031), "medial code order")
    // ON strict: canonical က ျ ေ — trailing ေ rejected.
    check(Editor().apply { typeAll("က", "ျ", "ေ") }.text == "ကျ",
        "ON cluster+e rejected")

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

    // ON: pre-vowel ေ+က+ြ -> ကြေ canonical; က+ြ+ေ rejected.
    val krae2 = Editor().apply { typeAll("ေ", "က", "ြ") }
    check(krae2.text == "ကြေ", "krae pre-vowel sequence")
    check(codes(krae2.text) == listOf(0x1000, 0x103C, 0x1031),
        "krae code order")
    check(Editor().apply { typeAll("က", "ြ", "ေ") }.text == "ကြ",
        "ON kra+e rejected")
    // Late medial before complete ော suffix (mandatory examples):
    // က+ေ+ာ+ြ -> ကြော [1000 103C 1031 102C] (held ေ completed
    // by ာ, then medial moves before the whole ော suffix).
    val kraw0 = Editor().apply { typeAll("က", "ေ", "ာ", "ြ") }
    check(kraw0.text == "ကြော", "ka+e+aa+ra = krao: ${kraw0.text}")
    check(codes(kraw0.text) == listOf(0x1000, 0x103C, 0x1031, 0x102C),
        "krao code order ${codes(kraw0.text)}")
    val pyaw = Editor().apply { typeAll("ပ", "ေ", "ာ", "ျ") }
    check(pyaw.text == "ပျော", "pa+e+aa+ya = pyao: ${pyaw.text}")
    check(codes(pyaw.text) == listOf(0x1015, 0x103B, 0x1031, 0x102C),
        "pyao code order ${codes(pyaw.text)}")
    val kraw1 = Editor().apply { typeAll("က", "ေ", "ာ", "ြ", "်") }
    val kraw2 = Editor().apply { typeAll("ေ", "က", "ြ", "ာ", "်") }
    check(kraw1.text == "ကြော်" && kraw2.text == "ကြော်", "kraw both sequences")
    check(codes(kraw1.text) == listOf(0x1000, 0x103C, 0x1031, 0x102C, 0x103A) &&
        codes(kraw1.text) == codes(kraw2.text), "kraw code order")
    // Same via the one-key ော output, and duplicate late medial.
    check(Editor().apply { typeAll("က", "ော", "ြ") }.text == "ကြော",
        "ka+eo-key+ra = krao")
    check(Editor().apply { typeAll("က", "ော", "ြ", "ြ") }.text == "ကြော",
        "duplicate late medial ignored")
    check(Editor().apply { typeAll("ေ", "က", "ာ", "ြ") }.text == "ကြော",
        "pre-vowel then aa then late medial")
    // Suffix parser: exact suffix only, cluster never included.
    check(MyanmarEInputLogic.activeSyllableSuffix("ကော") == "ော",
        "suffix of ka-eo")
    check(MyanmarEInputLogic.activeSyllableSuffix("ကျာ") == "ာ",
        "suffix of kyaa")
    check(MyanmarEInputLogic.activeSyllableSuffix("က") == null,
        "no suffix bare")
    check(MyanmarEInputLogic.activeSyllableSuffix("ော") == null,
        "no suffix without cluster")
    val late = MyanmarEInputLogic.decide("ြ", "ကော",
        MyanmarEInputLogic.State(), smartMode = true)
    check(late.action == MyanmarEInputLogic.Action.REORDER_SUFFIX &&
        late.deleteCount == 2 && late.commit == "ြော",
        "late medial deletes exact 2-char suffix: $late")
    // Held-ေ backspace cancels held ေ only, consonant stays
    // (v2.32; stale pre-v2.32 expectation fixed v2.81).
    check(Editor().apply { typeAll("က", "ေ"); backspace() }.text == "က",
        "backspace after rejected e cancels e only")
    // Multi-syllable ON visual order with diphthongs.
    check(Editor().apply { typeAll("ေ", "က", "ာ", "ေ", "က", "ာ") }.text == "ကောကော",
        "multi-syllable diphthong visual order")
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
    check("ic.deleteSurroundingText(decision.deleteCount, 0)" in svc,
        "service deletes exact suffix length")
    check("ic.commitText(decision.commit ?: output, 1)" in svc,
        "service commits reordered suffix once")
    check("decision.state.heldE" in svc,
        "service clears held e on backspace")
    check("decision.commit?.let" in svc && "ic.commitText(it, 1)" in svc,
        "service commits held-e decision text verbatim once")
    check("getTextBeforeCursor(16, 0)" in svc,
        "service reads enough context for suffix parse")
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

    // v2.32 backspace \u1031 bug: consonant + \u1031, Backspace
    // must delete \u1031 alone (consonant stays, nothing shifts).
    val heldBs = Editor().apply { typeAll("\u1000", "\u1031") }
    heldBs.backspace()
    check(heldBs.text == "\u1000" && !heldBs.state.heldE,
        "ON ka+e backspace cancels e only: ${heldBs.text}")
    heldBs.backspace()
    check(heldBs.text == "", "ON second backspace deletes consonant")
    val heldWord = Editor().apply { typeAll("\u1019", "\u1000", "\u1031") }
    heldWord.backspace()
    check(heldWord.text == "\u1019\u1000",
        "ON held e backspace keeps word: ${heldWord.text}")
    // OFF canonical: \u1000+\u1031 committed, backspace = \u1031 only.
    val offBs = Editor(smart = false).apply { typeAll("\u1000", "\u1031") }
    check(offBs.text == "\u1000\u1031", "OFF ka+e committed")
    offBs.backspace()
    check(offBs.text == "\u1000", "OFF backspace deletes e only")
    offBs.backspace()
    check(offBs.text == "", "OFF second backspace deletes consonant")
    // ON resolved syllable + pending \u1031 backspace.
    val resolvedBs = Editor().apply { typeAll("\u1031", "\u1000") }
    resolvedBs.backspace()
    check(resolvedBs.text == "\u1000", "ON resolved ka-e backspace e only")
    val pendingBs = Editor().apply { typeAll("\u1031") }
    pendingBs.backspace()
    check(pendingBs.text == "", "ON pending e backspace deletes e")
    // Pure decision table incl. preview + selection.
    check(MyanmarEInputLogic.backspaceAction("\u1000\u1031",
        MyanmarEInputLogic.State(heldE = true), previewActive = true) ==
        MyanmarEInputLogic.BackspaceAction.CANCEL_HELD_E, "preview cancel")
    check(MyanmarEInputLogic.backspaceAction("\u1000\u1031",
        MyanmarEInputLogic.State()) ==
        MyanmarEInputLogic.BackspaceAction.DELETE_E_ONLY, "trailing e only")
    check(MyanmarEInputLogic.backspaceAction("\u1000",
        MyanmarEInputLogic.State()) ==
        MyanmarEInputLogic.BackspaceAction.NORMAL, "consonant normal")
    check(MyanmarEInputLogic.backspaceAction("\u1000\u1031",
        MyanmarEInputLogic.State(heldE = true), hasSelection = true) ==
        MyanmarEInputLogic.BackspaceAction.NORMAL, "selection normal")
    val svcBs = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    check("backspaceAction(" in svcBs && "CANCEL_HELD_E" in svcBs,
        "service wires e backspace")
    check(File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.81\""), "version 2.81")

    println("MyanmarEInputTest: $n checks PASS")
}
