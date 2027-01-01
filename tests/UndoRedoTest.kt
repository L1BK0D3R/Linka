import com.han.linka.UndoRedoLogic
import java.io.File

var failures = 0
fun check(name: String, cond: Boolean) {
    if (!cond) { failures++; println("FAIL: $name") }
    else println("ok: $name")
}

fun main() {
    val stack = UndoRedoLogic.Stack()

    // Delete "c" from "abc": undo valid at the edit point only.
    check("record delete", stack.record(UndoRedoLogic.Edit(
        "c", "", "ab", "", 1_000)))
    check("chip undo", stack.chipLive(1_100) == UndoRedoLogic.Chip.UNDO)
    check("chip expires", stack.chipLive(1_000 + UndoRedoLogic.CHIP_MS + 1) ==
        UndoRedoLogic.Chip.NONE)
    val top = stack.undoTop!!
    check("canUndo at point", UndoRedoLogic.canUndo(top, "ab", ""))
    check("canUndo longer before", UndoRedoLogic.canUndo(top, "xxab", ""))
    check("canUndo moved cursor", !UndoRedoLogic.canUndo(top, "a", "b"))
    check("canUndo typed after", !UndoRedoLogic.canUndo(top, "abx", ""))

    // Consecutive backspace coalesces: delete "b" next.
    check("record delete b", stack.record(UndoRedoLogic.Edit(
        "b", "", "a", "", 1_500)))
    check("coalesced depth", stack.undoDepth == 1)
    check("coalesced text", stack.undoTop!!.deleted == "bc")
    check("coalesced anchor", stack.undoTop!!.anchorBefore == "a")

    // Undo -> redo chip; redo valid in undone state.
    val undone = stack.popUndo(2_000)!!
    check("redo chip", stack.chipLive(2_100) == UndoRedoLogic.Chip.REDO)
    check("canRedo", UndoRedoLogic.canRedo(undone, "abc", ""))
    check("canRedo wrong", !UndoRedoLogic.canRedo(undone, "ab", ""))
    val redone = stack.popRedo(2_200)!!
    check("redo back to undo", stack.canUndo && !stack.canRedo)
    check("undo chip again", stack.chipLive(2_300) ==
        UndoRedoLogic.Chip.UNDO)

    // New edit clears redo.
    stack.popUndo(3_000)
    check("redo pending", stack.canRedo)
    stack.record(UndoRedoLogic.Edit("", "hello", "a", "", 3_100))
    check("new edit clears redo", !stack.canRedo)

    // Insert edit: undo needs inserted text at cursor.
    val ins = stack.undoTop!!
    check("canUndo insert", UndoRedoLogic.canUndo(ins, "ahello", ""))
    check("canUndo insert gone", !UndoRedoLogic.canUndo(ins, "a", ""))

    // Replace edit (paste over selection).
    val rep = UndoRedoLogic.Edit("old", "new", "x ", " y", 0)
    check("canUndo replace", UndoRedoLogic.canUndo(rep, "x new", " y"))
    check("canRedo replace", UndoRedoLogic.canRedo(rep, "x old", " y"))
    check("replace wrong after", !UndoRedoLogic.canUndo(rep, "x new", " z"))

    // Delete at field start / delete all.
    val atStart = UndoRedoLogic.Edit("hi ", "", "", "there", 0)
    check("canUndo at start", UndoRedoLogic.canUndo(atStart, "", "there"))
    check("canUndo at start moved", !UndoRedoLogic.canUndo(atStart, "x", "there"))
    val all = UndoRedoLogic.Edit("everything", "", "", "", 0)
    check("canUndo delete all", UndoRedoLogic.canUndo(all, "", ""))
    check("canUndo delete all nonempty", !UndoRedoLogic.canUndo(all, "x", ""))

    // Empty / oversize edits refused; depth capped.
    check("empty refused", !stack.record(UndoRedoLogic.Edit("", "", "", "", 0)))
    check("oversize refused", !stack.record(UndoRedoLogic.Edit(
        "x".repeat(UndoRedoLogic.MAX_EDIT_CHARS + 1), "", "", "", 0)))
    val capped = UndoRedoLogic.Stack()
    repeat(80) { i ->
        capped.record(UndoRedoLogic.Edit("", "w$i", "a$i", "", i * 10_000L))
    }
    check("depth capped", capped.undoDepth <= UndoRedoLogic.MAX_EDITS)

    // Dismiss keeps stack; clear drops it.
    capped.dismissChip()
    check("dismiss keeps stack", capped.canUndo &&
        capped.chipLive(80 * 10_000L) == UndoRedoLogic.Chip.NONE)
    capped.clear()
    check("clear drops stack", !capped.canUndo && !capped.canRedo)

    // Wiring: panel undo/redo, chip, privacy gates.
    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    check("panel undo", svc.contains("performUndo()"))
    check("panel redo", svc.contains("performRedo()"))
    check("chip added", svc.contains("addUndoChip(bar)"))
    check("record gated incognito",
        svc.contains("if (incognito() || captureActive()) return"))
    check("chip gated incognito",
        svc.contains("if (incognito() || panel != Panel.KEYBOARD) return"))
    check("field change clears", svc.contains("undoStack.clear()"))
    check("ctrl fallback", svc.contains("sendCtrlKey(KeyEvent.KEYCODE_Z)"))
    check("version 2.53", File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.53\""))

    if (failures > 0) {
        println("$failures FAILURES")
        kotlin.system.exitProcess(1)
    }
    println("ALL PASS")
}
