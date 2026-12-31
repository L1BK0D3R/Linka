// v2.39: drag-to-pin/reorder in ⋯ panel (WM stage 1).
import com.han.linka.ToolbarArrangeLogic
import java.io.File

var checks = 0
var failures = 0
fun check(name: String, ok: Boolean) {
    checks++
    if (!ok) { failures++; println("FAIL: $name") }
}

fun main() {
    val pinned = listOf("clipboard", "edit", "ai", "voice")
    // Reorder pinned.
    check("reorder", ToolbarArrangeLogic.drop(
        pinned, "voice", "edit", true, 8) ==
        listOf("clipboard", "voice", "edit", "ai"))
    check("reorder to front", ToolbarArrangeLogic.drop(
        pinned, "ai", "clipboard", true, 8) ==
        listOf("ai", "clipboard", "edit", "voice"))
    // Pin from overflow at position.
    check("pin insert", ToolbarArrangeLogic.drop(
        pinned, "dictionary", "ai", true, 8) ==
        listOf("clipboard", "edit", "dictionary", "ai", "voice"))
    // Full toolbar rejects pin.
    val full = (1..8).map { "t$it" }
    check("full rejects", ToolbarArrangeLogic.drop(
        full, "dictionary", "t1", true, 8) == null)
    check("full section rejects", ToolbarArrangeLogic.dropOnSection(
        full, "dictionary", true, 8) == null)
    // Unpin by dropping on overflow / section.
    check("unpin", ToolbarArrangeLogic.drop(
        pinned, "ai", "dictionary", false, 8) ==
        listOf("clipboard", "edit", "voice"))
    check("unpin section", ToolbarArrangeLogic.dropOnSection(
        pinned, "ai", false, 8) == listOf("clipboard", "edit", "voice"))
    check("pin section end", ToolbarArrangeLogic.dropOnSection(
        pinned, "saved", true, 8) == pinned + "saved")
    // No-ops.
    check("self", ToolbarArrangeLogic.drop(
        pinned, "ai", "ai", true, 8) == null)
    check("overflow on overflow", ToolbarArrangeLogic.drop(
        pinned, "saved", "dictionary", false, 8) == null)
    check("unknown target", ToolbarArrangeLogic.drop(
        pinned, "saved", "nope", true, 8) == null)
    // Wiring: panel uses logic, typing files untouched marker.
    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    check("wired drop", svc.contains("ToolbarArrangeLogic.drop("))
    check("wired section", svc.contains("ToolbarArrangeLogic.dropOnSection("))
    check("drag start", svc.contains("startDragAndDrop"))
    check("version 2.41", File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.41\""))
    println("ToolbarArrangeTest $checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
