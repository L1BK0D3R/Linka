// v2.29: setup stays visible until Linka is enabled AND selected.
import com.han.linka.SetupGateLogic
import java.io.File

var checks = 0
var failures = 0
fun check(name: String, ok: Boolean) {
    checks++
    if (!ok) { failures++; println("FAIL: $name") }
}

fun main() {
    check("neither -> needs enable",
        SetupGateLogic.state(false, false) ==
            SetupGateLogic.State.NEEDS_ENABLE)
    check("selected but not enabled -> needs enable",
        SetupGateLogic.state(false, true) ==
            SetupGateLogic.State.NEEDS_ENABLE)
    check("enabled not selected -> needs select",
        SetupGateLogic.state(true, false) ==
            SetupGateLogic.State.NEEDS_SELECT)
    check("both -> ready",
        SetupGateLogic.state(true, true) == SetupGateLogic.State.READY)
    check("complete only when both",
        SetupGateLogic.isComplete(true, true) &&
            !SetupGateLogic.isComplete(true, false) &&
            !SetupGateLogic.isComplete(false, true) &&
            !SetupGateLogic.isComplete(false, false))

    // Opening page: incomplete always Setup, even if wizard was
    // previously "finished" or a deep link asked for another page.
    check("incomplete + wizard done -> Setup",
        SetupGateLogic.openingPage(false, false, null, true) == "Setup")
    check("enabled only + deep link -> Setup",
        SetupGateLogic.openingPage(true, false, "Voice", true) == "Setup")
    check("not enabled + deep link -> Setup",
        SetupGateLogic.openingPage(false, true, "Appearance", true) ==
            "Setup")
    check("ready + deep link -> deep link",
        SetupGateLogic.openingPage(true, true, "Voice", true) == "Voice")
    check("ready + wizard not done -> Setup",
        SetupGateLogic.openingPage(true, true, null, false) == "Setup")
    check("ready + wizard done -> home",
        SetupGateLogic.openingPage(true, true, null, true) == null)

    check("selected exact package",
        SetupGateLogic.isSelectedPackage(
            "com.han.linka/.LinkaKeyboardService", "com.han.linka"))
    check("selected rejects prefix package",
        !SetupGateLogic.isSelectedPackage(
            "com.han.linka2/.Service", "com.han.linka"))
    check("selected null",
        !SetupGateLogic.isSelectedPackage(null, "com.han.linka"))

    val s = File(
        "app/src/main/java/com/han/linka/SettingsActivity.kt").readText()
    check("gate wired on open + new intent",
        s.split("SetupGateLogic.openingPage").size - 1 == 2)
    check("banner on non-setup pages while incomplete",
        s.contains("setupNeededBanner()") &&
            s.contains("currentPage != \"Setup\""))
    check("banner has enable + choose + open setup",
        s.contains("\"Enable Linka\"") &&
            s.contains("showInputMethodPicker()") &&
            s.contains("\"Open setup\""))
    check("no finish-for-now escape",
        !s.contains("Finish for now") &&
            s.contains("Complete steps 1 and 2 first"))
    check("version 2.75",
        File("app/build.gradle.kts").readText()
            .contains("versionName = \"2.75\""))
    println("$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
