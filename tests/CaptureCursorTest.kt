package com.han.linka

import java.io.File

/** Capture-field cursor logic + wiring (emoji/GIF search, note, translate, lang). */
private var failures = 0
private var checks = 0
private fun check(name: String, cond: Boolean) {
    checks++
    if (cond) println("PASS  $name") else { failures++; println("FAIL  $name") }
}

fun main() {
    // Insert at cursor / replace selection
    var e = CaptureCursorLogic.insert("helo", 3, 3, "l")
    check("insert mid-word", e.text == "hello" && e.selStart == 4)
    e = CaptureCursorLogic.insert("hello world", 6, 11, "Han")
    check("insert replaces selection", e.text == "hello Han" && e.selStart == 9)
    e = CaptureCursorLogic.insert("abc", 99, -5, "x")
    check("insert clamps selection", e.text == "x" || e.text == "abcx")

    // Backspace at cursor, not end
    e = CaptureCursorLogic.deleteBefore("hello", 2, 2)
    check("backspace mid-word", e.text == "hllo" && e.selStart == 1)
    e = CaptureCursorLogic.deleteBefore("hello", 1, 4)
    check("backspace deletes selection", e.text == "ho" && e.selStart == 1)
    e = CaptureCursorLogic.deleteBefore("hello", 0, 0)
    check("backspace at start no-op", e.text == "hello" && e.selStart == 0)
    // Myanmar: BreakIterator splits က + ေ (same as the app's existing
    // grapheme delete), so backspace removes ေ first, leaving က.
    val my = "ကေ"
    e = CaptureCursorLogic.deleteBefore(my, my.length, my.length)
    check("backspace Myanmar sign", e.text == "က" && e.selStart == 1)

    // Forward delete
    e = CaptureCursorLogic.deleteAfter("hello", 1, 1)
    check("forward delete mid-word", e.text == "hllo" && e.selStart == 1)
    e = CaptureCursorLogic.deleteAfter("hello", 5, 5)
    check("forward delete at end no-op", e.text == "hello")

    // Count + word delete keep suffix
    e = CaptureCursorLogic.deleteCountBefore("hello world", 5, 5, 2)
    check("count delete keeps suffix", e.text == "hel world" && e.selStart == 3)
    e = CaptureCursorLogic.deleteWordBefore("hello brave world", 11, 11)
    check("word delete keeps suffix", e.text == "hello  world" && e.selStart == 6)

    // Move: grapheme steps + selection collapse
    e = CaptureCursorLogic.move("hello", 2, 2, -1)
    check("move left", e.selStart == 1 && e.selEnd == 1)
    e = CaptureCursorLogic.move("hello", 2, 2, 1)
    check("move right", e.selStart == 3)
    e = CaptureCursorLogic.move("hello", 1, 4, -1)
    check("move left collapses selection", e.selStart == 1)
    e = CaptureCursorLogic.move("hello", 1, 4, 1)
    check("move right collapses selection", e.selStart == 4)
    e = CaptureCursorLogic.move("hello", 0, 0, -1)
    check("move left at start stays", e.selStart == 0)
    e = CaptureCursorLogic.move(my + "x", 0, 0, 1)
    check("move right over Myanmar consonant", e.selStart == 1)

    // Wiring: cursor state + routing present, end-only edits gone
    val svc = File("app/src/main/java/com/han/linka/LinkaKeyboardService.kt")
        .readText()
    check("emoji selection state", svc.contains("emojiSelStart"))
    check("gif selection state", svc.contains("gifSelStart"))
    check("lang selection state", svc.contains("langSelStart"))
    check("tap cursor attached", svc.contains("attachTapCursor(field)") &&
        svc.contains("attachTapCursor(editor)") &&
        svc.contains("attachTapCursor(preview)"))
    check("spacebar drag routes to capture",
        svc.contains("captureActive() && moveCaptureCursor(direction)"))
    check("vertical drag routes to capture",
        svc.contains("captureActive() && moveCaptureCursorVertical(direction)"))
    check("search insert at cursor",
        svc.contains("insertIntoSearch(SearchField.EMOJI, output, true)") &&
        svc.contains("insertIntoSearch(SearchField.GIF, output, true)"))
    check("no end-only search append",
        !svc.contains("gifQuery += ") && !svc.contains("emojiQuery += ") &&
        !svc.contains("langQuery += "))
    check("no end-only search delete",
        !svc.contains("gifQuery.dropLast") &&
        !svc.contains("emojiQuery.dropLast"))
    check("field selection not forced to end",
        !svc.contains("setSelection(gifQuery.length)") &&
        !svc.contains("setSelection(emojiQuery.length)") &&
        !svc.contains("field.post { field.setSelection(field.text.length) }"))
    check("note cursor preserved on rebuild",
        svc.contains("noteCursorPosition\n                ?: notePreview?.selectionStart"))
    check("PC arrows in capture",
        svc.contains("KeyEvent.KEYCODE_DPAD_LEFT -> moveCaptureCursor(-1)"))
    check("lang field is EditText",
        svc.contains("private var langSearchField: EditText?"))

    println("$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
