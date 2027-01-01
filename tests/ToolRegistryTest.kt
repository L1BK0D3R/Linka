// v2.40: tool registry metadata (WM stage 2).
import com.han.linka.ToolRegistry
import java.io.File

var checks = 0
var failures = 0
fun check(name: String, ok: Boolean) {
    checks++
    if (!ok) { failures++; println("FAIL: $name") }
}

fun main() {
    check("16 tools", ToolRegistry.all.size == 16)
    check("unique ids", ToolRegistry.ids.distinct().size == 16)
    check("labels", ToolRegistry.all.all { it.label.isNotBlank() })
    check("pc present", ToolRegistry.byId("pc") != null)
    check("emoji collapse back",
        ToolRegistry.byId("emoji")?.backBehavior ==
            ToolRegistry.BackBehavior.COLLAPSE_KEYS_FIRST)
    check("overflow", ToolRegistry.overflowIds(
        listOf("clipboard", "ai")).let {
        "clipboard" !in it && "ai" !in it && it.size == 14 })
    // Every registry id is wired in the service catalog, and every
    // panel name exists in the Panel enum.
    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    for (meta in ToolRegistry.all) {
        if (meta.id != "pc")
            check("catalog ${meta.id}", svc.contains("\"${meta.id}\""))
        if (meta.panel != null)
            check("panel ${meta.panel}", svc.contains("Panel.${meta.panel}"))
    }
    check("prefs uses registry", File(
        "app/src/main/java/com/han/linka/Prefs.kt").readText()
        .contains("ToolRegistry.ids"))
    check("settings uses registry", File(
        "app/src/main/java/com/han/linka/SettingsActivity.kt").readText()
        .contains("ToolRegistry.all"))
    check("version 2.58", File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.58\""))
    println("ToolRegistryTest $checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
