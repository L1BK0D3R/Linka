// v2.48: toolbar show/hide/placement audit fixes.
import com.han.linka.ToolbarStripLogic
import java.io.File
var checks = 0
var failures = 0
fun check(name: String, ok: Boolean) {
    checks++; if (!ok) { failures++; println("FAIL: $name") }
}
fun main() {
    // Docked 360dp, default 4 pinned + more: full-size buttons.
    check("docked default", ToolbarStripLogic.buttonDp(360, 4, false, 20) == 44)
    // Docked 360dp, 8 pinned + more: shrunk to fit, not clipped.
    check("docked 8 pinned", ToolbarStripLogic.buttonDp(360, 8, false, 20) == 35)
    // Typing adds the chevron slot.
    check("typing chevron slot", ToolbarStripLogic.buttonDp(360, 8, true, 20) == 31)
    // Narrow floating card (240dp min) with 8 pinned: floor 28.
    check("floating narrow floor", ToolbarStripLogic.buttonDp(240, 8, false, 20) == 28)
    // Floating card wider than screen-based sizing would allow is
    // still capped by icon size.
    check("icon cap", ToolbarStripLogic.buttonDp(800, 2, false, 20) == 44)
    check("autofill docked index", ToolbarStripLogic.autofillRowIndex(false) == 1)
    check("autofill floating index", ToolbarStripLogic.autofillRowIndex(true) == 2)
    check("strip keyboard only",
        ToolbarStripLogic.stripSuggestionsAllowed(true) &&
            !ToolbarStripLogic.stripSuggestionsAllowed(false))

    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    check("floating width sizing", svc.contains("currentFrame().widthDp"))
    check("autofill index logic",
        svc.contains("ToolbarStripLogic.autofillRowIndex(prefs.floatingMode)"))
    check("panel strip gate",
        svc.contains("ToolbarStripLogic.stripSuggestionsAllowed("))
    check("capture stale strip cleared",
        svc.contains("suggestionBar = null"))
    check("full toast only on rejection", svc.contains("fullRejection"))
    check("actions section", svc.contains("sectionTitle(\"ACTIONS\""))
    check("incognito more highlight", svc.contains("if (incognito()) return true"))
    val settings = File(
        "app/src/main/java/com/han/linka/SettingsActivity.kt").readText()
    check("settings translate icon matches toolbar",
        settings.contains("\"translate\" -> Icon.GLOBE"))
    check("version 2.74", File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.74\""))
    println("ToolbarAuditTest $checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
