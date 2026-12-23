package com.han.linka

import java.io.File

/** Notepad rules + variables-removal / numpad / symbols wiring. */
private var failures = 0
private var checks = 0
private fun check(name: String, cond: Boolean) {
    checks++
    if (cond) println("PASS  $name") else { failures++; println("FAIL  $name") }
}

fun main() {
    var notes = emptyList<Note>()
    notes = NotepadLogic.upsert(notes, null, "first", 1000)
    notes = NotepadLogic.upsert(notes, null, "second", 2000)
    check("newest first", notes.map { it.text } == listOf("second", "first"))
    val firstId = notes.first { it.text == "first" }.id
    notes = NotepadLogic.upsert(notes, firstId, "first edited", 3000)
    check("edit moves to top, keeps id",
        notes.first().text == "first edited" && notes.first().id == firstId && notes.size == 2)
    check("blank note not stored", NotepadLogic.upsert(notes, null, "   ", 4000).size == 2)
    check("oversized note not stored",
        NotepadLogic.upsert(notes, null, "x".repeat(5001), 4000).size == 2)
    check("text trimmed",
        NotepadLogic.upsert(notes, null, "  hi  ", 4000).first().text == "hi")
    val sameMs = NotepadLogic.upsert(
        NotepadLogic.upsert(emptyList(), null, "a", 5000), null, "b", 5000)
    check("same-ms ids distinct", sameMs.size == 2 && sameMs[0].id != sameMs[1].id)
    check("delete removes one",
        NotepadLogic.delete(notes, firstId).map { it.text } == listOf("second"))
    var many = emptyList<Note>()
    for (i in 1..105) many = NotepadLogic.upsert(many, null, "n$i", i.toLong())
    check("capped at 100", many.size == 100 && many.first().text == "n105")

    val base = "app/src/main/java/com/han/linka/"
    val service = File(base + "LinkaKeyboardService.kt").readText()
    val settings = File(base + "SettingsActivity.kt").readText()
    val stores = File(base + "Stores.kt").readText()
    val features = File(base + "Features.kt").readText()
    val layouts = File(base + "Layouts.kt").readText()
    val prefs = File(base + "Prefs.kt").readText()

    check("variables fully removed",
        "TextVariables" !in service && "VariableStore" !in service &&
        "variablesCard" !in settings && "VariableStore" !in settings &&
        "class VariableStore" !in stores && "variables" !in features &&
        !File(base + "TextVariables.kt").exists())
    check("shortcut plain expansion",
        "val expanded = expansion" in service)
    check("notepad kept",
        "Panel.NOTEPAD" in service && "\"notepad\"" in prefs &&
        "class NoteStore" in stores && "\"notes\"" in features)

    // Old numeric layer is gone: 1234 beside space opens the MBoard
    // numpad; its unique keys (√ ^ %) live on the symbols pages.
    check("numeric layer removed",
        "fun numeric()" !in layouts && "numericLayer" !in service &&
        "KeyType.NUMERIC" !in layouts && "KeyType.NUMERIC" !in service)
    val numpad = layouts.substringAfter("fun numpad(")
        .substringBefore("private fun bottomRow")
    check("numpad MBoard digit order 123/456/789",
        numpad.indexOf("row(\"+\", 0") < numpad.indexOf("row(\"-\", 3") &&
        numpad.indexOf("row(\"-\", 3") < numpad.indexOf("row(\"×\", 6"))
    check("numpad MBoard keys",
        listOf("\"+\"", "\"-\"", "\"×\"", "\"÷\"", "\"=\"", "\",\"", "\".\"",
            "\"ကျပ်\"", "\"Ks\"", "\"MMK\"", "\"!?#\"", "\"ကခဂ\"", "\"ABC\"")
            .all { it in numpad } &&
        "zero + zero" in numpad && "zero + zero + zero" in numpad &&
        "KeyType.BACKSPACE" in numpad && "KeyType.ENTER" in numpad &&
        "KeyType.NUMPAD_LANG" in numpad && "KeyType.LETTERS" in numpad &&
        "KeyType.SPACE" in numpad && "weight = 1.55f" in numpad)
    check("numpad access: hold ?123 + 1234 beside space, no grid",
        "key.label.startsWith(\"?\")" in service &&
        "numpadLayer = true" in service &&
        "\"1234\", KeyType.NUMPAD" in layouts &&
        "⊞" !in layouts.substringAfter("fun symbols(")
            .substringBefore("fun moreSymbols()"))

    val symbols = layouts.substringAfter("fun symbols(")
        .substringBefore("fun moreSymbols()")
    val more = layouts.substringAfter("fun moreSymbols()")
        .substringBefore("fun numpad(")
    check("symbols page1 brackets + percent",
        "\"[\"" in symbols && "\"]\"" in symbols && "\"%\"" in symbols)
    check("symbols page2 braces and rest",
        listOf("\"{\"", "\"}\"", "\"\\\\\"", "\"|\"", "\"<\"", "\">\"",
            "\"~\"", "\"`\"", "\"^\"", "\"=\"", "\"_\"",
            "\"$\"", "\"£\"", "\"€\"", "\"¥\"")
            .all { it in symbols + more })
    check("old numeric keys reachable on symbols",
        listOf("\"√\"", "\"^\"", "\"%\"", "\"(\"", "\")\"", "\"+\"",
            "\"−\"", "\"*\"", "\"/\"", "\"=\"")
            .all { it in symbols + more })
    check("pc braces present",
        "dual(\"[\", \"{\"" in layouts && "dual(\"]\", \"}\"" in layouts)

    println("NotepadLayoutTest: ${checks - failures}/$checks passed")
    if (failures > 0) kotlin.system.exitProcess(1)
}
