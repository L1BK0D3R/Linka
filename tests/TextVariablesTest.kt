package com.han.linka

import java.io.File
import java.util.TimeZone

/**
 * Plain-JVM tests for shortcut variables + mini-notepad rules.
 * Expansion is single-pass (no recursion), unknown names stay
 * verbatim, custom names are validated, notes stay newest-first.
 */
private var failures = 0
private var checks = 0

private fun check(name: String, cond: Boolean) {
    checks++
    if (cond) println("PASS  $name")
    else { failures++; println("FAIL  $name") }
}

fun main() {
    val builtIns = mapOf(
        "date" to "23 Dec 2026", "time" to "2:04 PM",
        "day" to "Wednesday", "clipboard" to "copied text")
    val custom = mapOf("phone" to "+974 1234", "name" to "Han")

    // --- expansion -------------------------------------------------
    check("no placeholder unchanged",
        TextVariables.expand("On my way!", custom, builtIns) == "On my way!")
    check("built-ins expand",
        TextVariables.expand("Good morning! {date} {time} {day}",
            custom, builtIns) ==
            "Good morning! 23 Dec 2026 2:04 PM Wednesday")
    check("clipboard expands",
        TextVariables.expand("paste: {clipboard}", custom, builtIns) ==
            "paste: copied text")
    check("custom expands",
        TextVariables.expand("Call me {phone} - {name}", custom, builtIns) ==
            "Call me +974 1234 - Han")
    check("lookup case-insensitive",
        TextVariables.expand("{Phone} {DATE}", custom, builtIns) ==
            "+974 1234 23 Dec 2026")
    check("unknown left as-is",
        TextVariables.expand("hi {unknown} {phone}", custom, builtIns) ==
            "hi {unknown} +974 1234")
    check("malformed braces left as-is",
        TextVariables.expand("{} { phone} {9x} {phone", custom, builtIns) ==
            "{} { phone} {9x} {phone")
    check("repeated placeholder",
        TextVariables.expand("{name} {name}", custom, builtIns) == "Han Han")
    // Single pass: a value containing a placeholder is NOT re-expanded,
    // so a self-referential variable terminates verbatim.
    check("no recursion (self reference)",
        TextVariables.expand("{loop}",
            mapOf("loop" to "{loop} {date}"), builtIns) == "{loop} {date}")
    check("no recursion (chain)",
        TextVariables.expand("{a}",
            mapOf("a" to "{b}", "b" to "final"), builtIns) == "{b}")
    check("built-in wins over custom clash",
        TextVariables.expand("{date}", mapOf("date" to "HACK"), builtIns) ==
            "23 Dec 2026")
    check("empty clipboard expands to empty",
        TextVariables.expand("[{clipboard}]", custom,
            builtIns + ("clipboard" to "")) == "[]")

    // --- name validation -------------------------------------------
    check("normalize plain", TextVariables.normalizeName("phone") == "phone")
    check("normalize case/space/braces",
        TextVariables.normalizeName(" {Phone} ") == "phone")
    check("normalize underscore/digits",
        TextVariables.normalizeName("addr_2") == "addr_2")
    check("reject built-in", TextVariables.normalizeName("date") == null)
    check("reject built-in any case",
        TextVariables.normalizeName("{TIME}") == null)
    check("reject digit start", TextVariables.normalizeName("9phone") == null)
    check("reject space inside",
        TextVariables.normalizeName("my phone") == null)
    check("reject empty", TextVariables.normalizeName("  ") == null)
    check("reject too long",
        TextVariables.normalizeName("a".repeat(33)) == null)
    check("isBuiltIn", TextVariables.isBuiltIn("{Day}") &&
        !TextVariables.isBuiltIn("phone"))

    // --- built-in formatting (fixed instant, UTC) ------------------
    // 2026-12-23T14:04:00Z is a Wednesday.
    val ms = java.time.Instant.parse("2026-12-23T14:04:00Z").toEpochMilli()
    val values = TextVariables.builtInValues(ms, "clip", TimeZone.getTimeZone("UTC"))
    check("date format", values["date"] == "23 Dec 2026")
    check("time format", values["time"] == "2:04 PM")
    check("day format", values["day"] == "Wednesday")
    check("clipboard value", values["clipboard"] == "clip")

    // --- notepad rules ---------------------------------------------
    var notes = emptyList<Note>()
    notes = NotepadLogic.upsert(notes, null, "first", 1000)
    notes = NotepadLogic.upsert(notes, null, "second", 2000)
    check("newest first", notes.map { it.text } == listOf("second", "first"))
    val firstId = notes.first { it.text == "first" }.id
    notes = NotepadLogic.upsert(notes, firstId, "first edited", 3000)
    check("edit moves to top, keeps id",
        notes.first().text == "first edited" && notes.first().id == firstId &&
            notes.size == 2)
    check("blank note not stored",
        NotepadLogic.upsert(notes, null, "   ", 4000).size == 2)
    check("oversized note not stored",
        NotepadLogic.upsert(notes, null, "x".repeat(5001), 4000).size == 2)
    check("text trimmed",
        NotepadLogic.upsert(notes, null, "  hi  ", 4000).first().text == "hi")
    // Same-millisecond creates get distinct ids.
    val sameMs = NotepadLogic.upsert(
        NotepadLogic.upsert(emptyList(), null, "a", 5000), null, "b", 5000)
    check("same-ms ids distinct",
        sameMs.size == 2 && sameMs[0].id != sameMs[1].id)
    check("unknown id creates new",
        NotepadLogic.upsert(notes, 999999L, "new", 6000).size == 3)
    check("delete removes one",
        NotepadLogic.delete(notes, firstId).map { it.text } == listOf("second"))
    var many = emptyList<Note>()
    for (i in 1..105) many = NotepadLogic.upsert(many, null, "n$i", i.toLong())
    check("capped at 100, oldest dropped",
        many.size == 100 && many.first().text == "n105" &&
            many.none { it.text == "n1" })

    // --- wiring (source checks, same style as other suites) --------
    val service = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    val settings = File(
        "app/src/main/java/com/han/linka/SettingsActivity.kt").readText()
    val prefs = File("app/src/main/java/com/han/linka/Prefs.kt").readText()
    val stores = File("app/src/main/java/com/han/linka/Stores.kt").readText()
    check("shortcut expansion applies variables",
        "TextVariables.expand(expansion" in service)
    check("notepad panel + tool wired",
        "Panel.NOTEPAD" in service && "\"notepad\"" in service &&
            "\"notepad\"" in prefs && "\"notepad\"" in settings)
    check("note capture in captureActive",
        "noteCapture" in service.substringAfter("private fun captureActive()")
            .substringBefore("private fun onCaptureChanged"))
    check("stores persist variables + notes",
        "class VariableStore" in stores && "class NoteStore" in stores)
    check("settings variables card",
        "variablesCard()" in settings)

    println("TextVariablesTest: ${checks - failures}/$checks passed")
    if (failures > 0) kotlin.system.exitProcess(1)
}
