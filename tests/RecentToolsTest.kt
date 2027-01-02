// v2.48: recent order + hold settings; docked drag bar removed.
import com.han.linka.RecentToolsLogic
import com.han.linka.ToolRegistry
import java.io.File
var checks = 0
var failures = 0
fun check(name: String, ok: Boolean) {
    checks++; if (!ok) { failures++; println("FAIL: $name") }
}
fun main() {
    check("record front", RecentToolsLogic.record(
        listOf("ai", "edit"), "edit") == listOf("edit", "ai"))
    check("record cap", RecentToolsLogic.record(
        (1..16).map { "t$it" }, "new").size == 16)
    check("order recent first", RecentToolsLogic.order(
        listOf("a", "b", "c", "d"), listOf("c", "a")) ==
        listOf("c", "a", "b", "d"))
    check("order none", RecentToolsLogic.order(
        listOf("a", "b"), emptyList()) == listOf("a", "b"))
    check("ai settings page",
        ToolRegistry.byId("ai")?.settingsPage == "AI (Gemini)")
    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    check("no drag bar", !svc.contains("buildDockedResizeHandle") && !svc.contains("Drag to resize keyboard"))
    check("hold settings", svc.contains("ToolRegistry.byId(it)?.settingsPage"))
    check("recent recorded", svc.contains("recordRecentTool(tool.id)"))
    check("version 2.80", File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.80\""))
    println("RecentToolsTest $checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
