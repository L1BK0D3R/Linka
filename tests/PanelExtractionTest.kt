// v2.41: panel-per-file extraction (WM stage 3).
import java.io.File
var checks = 0
var failures = 0
fun check(name: String, ok: Boolean) {
    checks++; if (!ok) { failures++; println("FAIL: $name") }
}
fun main() {
    val panel = File(
        "app/src/main/java/com/han/linka/panels/CalculatorPanel.kt")
    check("panel file exists", panel.exists())
    val text = panel.readText()
    check("panel builds", text.contains("object CalculatorPanel"))
    check("state held", text.contains("class State"))
    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    check("service delegates", svc.contains("CalculatorPanel.build("))
    check("calc code moved", !svc.contains("CalculatorLogic.appendKey"))
    check("version 2.41", File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.41\""))
    println("PanelExtractionTest $checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
