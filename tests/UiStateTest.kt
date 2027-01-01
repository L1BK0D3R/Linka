// v2.42: single UiState (WM stage 4).
import com.han.linka.KeyboardUiState
import com.han.linka.Panel
import com.han.linka.Shift
import java.io.File
var checks = 0
var failures = 0
fun check(name: String, ok: Boolean) {
    checks++; if (!ok) { failures++; println("FAIL: $name") }
}
fun main() {
    val s0 = KeyboardUiState()
    check("defaults", s0.panel == Panel.KEYBOARD && s0.language == "en" &&
        s0.shift == Shift.OFF && !s0.pcMode && !s0.shifted)
    val s1 = s0.copy(panel = Panel.EMOJI, language = "my")
    check("copy keeps rest", s1.shift == Shift.OFF && s0.panel == Panel.KEYBOARD)
    check("pc mode", s0.copy(language = "pc").pcMode)
    check("shifted", s0.copy(shift = Shift.CAPS).shifted)
    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    check("uiState held", svc.contains("private var uiState = KeyboardUiState()"))
    check("panel delegates", svc.contains("uiState.copy(panel = v)"))
    check("language delegates", svc.contains("uiState.copy(language = v)"))
    check("version 2.60", File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.60\""))
    println("UiStateTest $checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
