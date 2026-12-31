// v2.43: recent order + drag resize + hold settings (WM stage 5).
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
    check("drag up grows", RecentToolsLogic.heightPercentAfterDrag(
        100, -30f) == 110)
    check("drag clamp hi", RecentToolsLogic.heightPercentAfterDrag(
        110, -90f) == 115)
    check("drag clamp lo", RecentToolsLogic.heightPercentAfterDrag(
        90, 90f) == 85)
    check("ai settings page",
        ToolRegistry.byId("ai")?.settingsPage == "AI (Gemini)")
    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    check("resize handle", svc.contains("buildDockedResizeHandle"))
    check("hold settings", svc.contains("ToolRegistry.byId(it)?.settingsPage"))
    check("recent recorded", svc.contains("recordRecentTool(tool.id)"))
    check("version 2.43", File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.43\""))
    println("RecentToolsTest $checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
