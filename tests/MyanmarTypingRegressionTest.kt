package com.han.linka

import java.io.File

/**
 * End-to-end Myanmar typing regression suite (v2.82).
 *
 * Simulates the service pipeline on a plain string editor:
 * commitChar (MyanmarEInputLogic.decide + auto ာ/ါ) and the
 * double-tap secondary swap (KeyDoubleTapLogic), exactly as
 * LinkaKeyboardService applies them. Covers every Myanmar key
 * on both layers, Smart Input on/off, auto ာ/ါ, backspace,
 * dotted-circle labels and whole-word typing, so a change to
 * one path cannot silently break another (ကွ -> ကွာ, v2.82).
 * Run in CI by tests/run-myanmar-tests.sh.
 */
private class MmEditor(
    var text: String = "",
    val smart: Boolean = false,
    val autoAa: Boolean = true,
) {
    var state = MyanmarEInputLogic.State()

    fun type(output: String) {
        val before = text
        val d = MyanmarEInputLogic.decide(
            output, before, state, smartMode = smart, autoAa = autoAa)
        state = d.state
        when (d.action) {
            MyanmarEInputLogic.Action.IGNORE -> Unit
            MyanmarEInputLogic.Action.REORDER_PENDING_E ->
                text = text.dropLast(1) + output + "ေ"
            MyanmarEInputLogic.Action.DROP_PROVISIONAL_THEN_COMMIT ->
                text = text.dropLast(1) + output
            MyanmarEInputLogic.Action.REORDER_SUFFIX ->
                text = text.dropLast(d.deleteCount) + (d.commit ?: output)
            MyanmarEInputLogic.Action.COMMIT ->
                text += d.commit
                    ?: MyanmarEInputLogic.resolveAutoAa(before, output, autoAa)
        }
    }

    fun typeAll(vararg outputs: String) = outputs.forEach(::type)
    fun typeChars(s: String) = s.forEach { type(it.toString()) }

    /** Second quick tap on the same key: [output] was the first
     *  tap's key output, [secondary] its hint. Mirrors the
     *  service: co-occurring plan, else plain swap. */
    fun doubleTap(output: String, secondary: String) {
        val replacement = KeyDoubleTapLogic.replacementFor(
            output, output, secondary, samePosition = true)
            ?: error("no replacement for $output/$secondary")
        check(KeyDoubleTapLogic.insertedMatches(text, output, autoAa)) {
            "first tap $output not in text $text"
        }
        val plan = KeyDoubleTapLogic.coOccurringPlan(
            text, output, replacement, autoAa)
        if (plan != null) {
            text = text.dropLast(plan.deleteCount)
            if (plan.commit.isNotEmpty()) {
                if (plan.viaCommitChar) type(plan.commit)
                else text += plan.commit
            }
            return
        }
        val reordered = KeyDoubleTapLogic.reorderedMedialReplacement(
            text, output, replacement)
        val deleteCount = KeyDoubleTapLogic.replacementDeleteCount(
            text, output, autoAa).coerceAtLeast(1)
        text = text.dropLast(deleteCount)
        if (reordered != null) text += reordered else type(replacement)
    }

    fun backspace() {
        when (MyanmarEInputLogic.backspaceAction(text, state)) {
            MyanmarEInputLogic.BackspaceAction.CANCEL_HELD_E ->
                state = MyanmarEInputLogic.State()
            MyanmarEInputLogic.BackspaceAction.DELETE_E_ONLY -> {
                state = MyanmarEInputLogic.State(); text = text.dropLast(1)
            }
            MyanmarEInputLogic.BackspaceAction.NORMAL -> {
                state = MyanmarEInputLogic.State()
                if (text.isNotEmpty()) text = text.dropLast(1)
            }
        }
    }
}

private var checks = 0
private fun expect(actual: String, expected: String, msg: String) {
    checks++
    if (actual != expected) error(
        "FAIL $msg: expected '$expected' " +
            expected.map { it.code } + " got '$actual' " +
            actual.map { it.code })
}
private fun expectTrue(cond: Boolean, msg: String) {
    checks++; if (!cond) error("FAIL $msg")
}

fun main() {
    // ---- Consonant inventory: all 33 + ဉ, no duplicates (ည bug).
    val consonants = MyanmarEInputLogic.CONSONANTS
    expectTrue(consonants.size == 34, "34 consonants incl ဉ: $consonants")
    for (c in "ကခဂဃငစဆဇဈညဉဋဌဍဎဏတထဒဓနပဖဗဘမယရလဝသဟဠအ") {
        expectTrue(c in consonants, "consonant $c present")
    }
    val tall = "ခဂငဒပဝ"
    for (c in consonants) {
        // Smart ON: pre-vowel ေ + consonant -> consonant + ေ.
        expect(MmEditor(smart = true).apply { typeAll("ေ", "$c") }.text,
            "${c}ေ", "smart e+$c")
        // Smart OFF (default): consonant + ေ canonical.
        expect(MmEditor().apply { typeAll("$c", "ေ") }.text,
            "${c}ေ", "off $c+e")
        // Auto ာ/ါ form per consonant, both key variants.
        val aa = if (c in tall) "ါ" else "ာ"
        expect(MmEditor().apply { typeAll("$c", "ါ") }.text, "$c$aa",
            "autoAa $c+ါ")
        expect(MmEditor().apply { typeAll("$c", "ာ") }.text, "$c$aa",
            "autoAa $c+ာ")
        val eo = if (c in tall) "ေါ" else "ော"
        expect(MmEditor().apply { typeAll("$c", "ော") }.text, "$c$eo",
            "autoAa $c+ော")
        // Auto off: exactly as typed.
        expect(MmEditor(autoAa = false).apply { typeAll("$c", "ါ") }.text,
            "${c}ါ", "autoAa off $c")
    }
    // Medial makes ာ short even after a tall consonant.
    expect(MmEditor().apply { typeAll("ပ", "ျ", "ါ") }.text, "ပျာ", "ပျာ short")
    expect(MmEditor().apply { typeAll("ခ", "ွ", "ါ") }.text, "ခွာ", "ခွာ short")
    // Typing ကွ alone never gains a ာ (v2.82 regression).
    expect(MmEditor().apply { typeAll("က", "ွ") }.text, "ကွ", "ကွ stays")
    expect(MmEditor(smart = true).apply { typeAll("က", "ွ") }.text, "ကွ",
        "smart ကွ stays")

    // ---- Layout: parse both layers from source, pair every key.
    val layouts = File(
        "app/src/main/java/com/han/linka/Layouts.kt").readText()
    fun row(name: String): List<String> {
        val m = Regex("""val $name = listOf\(([^)]*)\)""").find(layouts)
            ?: error("row $name not found")
        return Regex(""""([^"]*)"""").findAll(m.groupValues[1])
            .map { it.groupValues[1] }.toList()
    }
    val layers = listOf(
        row("topNormal") to row("digits"),
        row("digits") to row("topNormal"),
        row("row2Normal") to row("row2Shift"),
        row("row2Shift") to row("row2Normal"),
        row("row3Normal") to row("row3Shift"),
        row("row3Shift") to row("row3Normal"),
        row("row4Normal") to row("row4Shift"),
        row("row4Shift") to row("row4Normal"),
    )
    expectTrue(row("row4Normal").contains("ည"), "ည on layout")
    expectTrue("if (numberRow) rows += hinted(digits, topNormal)" in layouts,
        "number row optional")
    // Double-tap EVERY Myanmar key (both layers) after က:
    // plain swap to the hint, except append pairs keep the base.
    val append = mapOf("ြ" to "ဲ", "ျ" to "ှ", "ွ" to "ာ", "ံ" to "့")
    for ((outputs, hints) in layers) {
        expectTrue(outputs.size == hints.size, "row/hint size $outputs")
        for ((output, hint) in outputs.zip(hints)) {
            val ed = MmEditor()
            ed.type("က"); ed.type(output)
            val firstTap = ed.text
            ed.doubleTap(output, hint)
            val expected = if (output in append && hint ==
                mapOf("ြ" to "ဲ", "ျ" to "ှ", "ွ" to "ါ", "ံ" to "့")[output])
                "က$output${append[output]}" else "က$hint"
            expect(ed.text, expected,
                "double-tap $output->$hint (first '$firstTap')")
        }
    }
    // Bottom-row punctuation pair.
    expect(MmEditor().apply {
        type("က"); type("၊"); doubleTap("၊", "။")
    }.text, "က။", "double-tap ၊->။")
    // Named regressions.
    expect(MmEditor().apply {
        typeAll("ပ", "ြ"); doubleTap("ြ", "ဲ")
    }.text, "ပြဲ", "ပြဲ not ပဲ")
    expect(MmEditor().apply {
        typeAll("က", "ါ"); doubleTap("ါ", "ွ")
    }.text, "ကွ", "ကွ not ကွာ")
    expect(MmEditor().apply {
        typeAll("က", "့"); doubleTap("့", "ံ")
    }.text, "ကံ", "ကံ not ကံ့")
    expect(MmEditor().apply {
        typeAll("က", "ျ"); doubleTap("ျ", "ှ")
    }.text, "ကျှ", "ကျှ append")
    expect(MmEditor().apply {
        typeAll("က", "ွ"); doubleTap("ွ", "ါ")
    }.text, "ကွာ", "ကွာ via double-ွ")
    expect(MmEditor().apply {
        typeAll("က", "ံ"); doubleTap("ံ", "့")
    }.text, "ကံ့", "ကံ့ via double-ံ")
    // Already-complete syllables never corrupt on another double tap.
    expect(MmEditor("ကွာ").apply { doubleTap("ါ", "ွ") }.text, "ကွာ",
        "ကွာ double-ါ no-op")
    expect(MmEditor("ပြဲ").apply { doubleTap("ဲ", "ြ") }.text, "ပြဲ",
        "ပြဲ double-ဲ no-op")
    expect(MmEditor("ကံ့").apply { doubleTap("့", "ံ") }.text, "ကံ့",
        "ကံ့ double-့ no-op")
    expect(MmEditor("ကျှ").apply { doubleTap("ှ", "ျ") }.text, "ကျှ",
        "ကျှ double-ှ no-op")
    // Vowel-present / invalid-cluster double taps (v2.82).
    expect(MmEditor("ရျေ").apply { doubleTap("ျ", "ှ") }.text, "ရှေ",
        "ရျေ double-ျ swaps ရှေ not ရျှေ")
    expect(MmEditor().apply {
        typeAll("ရ", "ျ"); doubleTap("ျ", "ှ"); type("ေ")
    }.text, "ရှေ", "type ရှေ via double-ျ")
    expect(MmEditor().apply {
        typeAll("လ", "ြ"); doubleTap("ြ", "ဲ")
    }.text, "လဲ", "လြ double-ြ swaps လဲ not လြဲ")
    expect(MmEditor("လိုက်").apply { doubleTap("်", "္") }.text, "လိုက်",
        "လိုက် double-် no-op")
    expect(MmEditor("ကြော").apply { doubleTap("ြ", "ဲ") }.text, "ကြော",
        "ကြော double-ြ no-op")
    expect(MmEditor("ကွေ").apply { doubleTap("ွ", "ါ") }.text, "ကွေ",
        "ကွေ double-ွ no-op")
    expect(MmEditor().apply {
        typeAll("က", "ျ"); doubleTap("ျ", "ှ")
    }.text, "ကျှ", "ကျှ append still valid")
    // Pause repeats base: no swap outside the window (policy).
    expectTrue(!KeyDoubleTapLogic.shouldSwap(true, true, true, false),
        "pause repeats base")
    expectTrue(KeyDoubleTapLogic.WINDOW_MS == 320L, "window 320ms")

    // ---- Whole words, canonical typing, Smart OFF: identity.
    val words = listOf(
        "မြန်မာ", "ကျေးဇူး", "မင်္ဂလာပါ", "သူငယ်ချင်း", "ပြဲ", "ကွာ",
        "ကျှ", "ကံ့", "ညာ", "ညှာ", "ကျောင်း", "စာအုပ်", "ထမင်း",
        "ရေ", "ကော်ဖီ", "ချစ်သူ", "မိန်းမ", "ကိုကို", "ဟုတ်ပြီ",
        "အဆင်ပြေရဲ့လား", "တိုင်ပတ်", "ဒစ်လည်", "ကျပ်", "ပိဿာ",
        "ရန်ကုန်", "မန္တလေး", "နေပြည်တော်", "ရှမ်းပြည်", "ကချင်",
    )
    for (w in words) {
        expect(MmEditor().apply { typeChars(w) }.text, w, "word $w")
        expectTrue('◌' !in w, "no dotted circle in $w")
    }
    // Smart ON visual-order sequences.
    expect(MmEditor(smart = true).apply {
        typeAll("ေ", "က", "ျ", "း")
    }.text, "ကျေး", "smart ကျေး")
    expect(MmEditor(smart = true).apply {
        typeAll("ေ", "ည")
    }.text, "ညေ", "smart ေ+ည")
    expect(MmEditor(smart = true).apply {
        typeAll("က", "ေ", "ာ", "ြ")
    }.text, "ကြော", "smart ကြော late medial")
    expect(MmEditor(smart = true).apply {
        typeAll("ေ", "မ", "ေ", "မ")
    }.text, "မေမေ", "smart မေမေ")
    // Smart ON strict: canonical က+ေ held, next consonant owns it.
    expect(MmEditor(smart = true).apply {
        typeAll("က", "ေ", "က")
    }.text, "ကကေ", "smart held e next consonant")

    // ---- Backspace paths.
    expect(MmEditor().apply {
        typeAll("က", "ေ"); backspace()
    }.text, "က", "backspace e only")
    expect(MmEditor(smart = true).apply {
        typeAll("က", "ေ"); backspace()
    }.text, "က", "smart backspace cancels held e")
    expect(MmEditor().apply {
        typeChars("မြန်မာ"); backspace()
    }.text, "မြန်မ", "backspace last sign")
    expect(MmEditor("").apply { backspace() }.text, "", "backspace empty")

    // ---- Dotted-circle labels: display only, all 17 marks.
    for (mark in listOf("ာ", "ါ", "ိ", "ီ", "ု", "ူ", "ေ", "ဲ", "ံ",
        "့", "း", "်", "ျ", "ြ", "ွ", "ှ", "္")) {
        expect(KeyLabelLogic.display(mark), "◌$mark", "label $mark")
    }
    expect(KeyLabelLogic.display("က"), "က", "label consonant plain")
    expect(KeyLabelLogic.display("◌ာ"), "◌ာ", "label idempotent")

    // ---- Long-press alternates for the sign keys (source).
    for (pair in listOf("\"ါ\" to listOf(\"ွ\"", "\"ြ\" to listOf(\"ဲ\"",
        "\"ျ\" to listOf(\"ှ\"", "\"့\" to listOf(\"ံ\"",
        "\"ည\" to listOf(\"ဉ\"")) {
        expectTrue(pair in layouts, "alternate $pair")
    }
    // Service wiring: autoAa + double-tap go through pure logic.
    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    expectTrue("MyanmarEInputLogic.resolveAutoAa(" in svc,
        "service autoAa delegates")
    expectTrue("KeyDoubleTapLogic.coOccurringPlan(" in svc,
        "service double-tap plan")
    expectTrue(File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.82\""), "version 2.82")

    println("MyanmarTypingRegressionTest: $checks checks PASS")
}
