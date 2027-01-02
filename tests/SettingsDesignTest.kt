// v2.30: colourful category Settings+Setup (Han's M mockup),
// little rainbow bar on top REMOVED at his request.
import com.han.linka.SettingsCategoryColors
import com.han.linka.SettingsL10n
import java.io.File

var checks = 0
var failures = 0
fun check(name: String, ok: Boolean) {
    checks++
    if (!ok) { failures++; println("FAIL: $name") }
}

fun main() {
    check("5 groups in order", SettingsCategoryColors.GROUPS == listOf(
        "Keyboard", "Typing & language", "Tools", "Privacy & data", "About"))
    val dark = SettingsCategoryColors.GROUPS.map {
        SettingsCategoryColors.forGroup(it, dark = true) }
    val light = SettingsCategoryColors.GROUPS.map {
        SettingsCategoryColors.forGroup(it, dark = false) }
    check("dark hues distinct", dark.map { it.foreground }.toSet().size == 5)
    check("light hues distinct", light.map { it.foreground }.toSet().size == 5)
    check("containers distinct from foregrounds",
        (dark + light).all { it.foreground != it.container })
    check("unknown group falls back",
        SettingsCategoryColors.forGroup("Nope", true) == dark[0])

    val s = File("app/src/main/java/com/han/linka/SettingsActivity.kt").readText()
    check("category chips wired", s.contains("SettingsCategoryColors.forGroup"))
    check("stepper card wired", s.contains("setupStepsCard") &&
        s.contains("of 3 done") && s.contains("Select Linka as keyboard"))
    check("no rainbow bar", !s.contains("rainbowBar") &&
        !s.contains("rainbowStrip") && !s.contains("RainbowBar"))
    check("home header", s.contains("\"Linka\"") && s.contains("\"Settings\""))
    check("myanmar stepper strings",
        SettingsL10n.t("my", "1 of 3 done") != "1 of 3 done" &&
        SettingsL10n.t("my", "Select Linka as keyboard") !=
            "Select Linka as keyboard")
    check("version 2.61",
        File("app/build.gradle.kts").readText()
            .contains("versionName = \"2.61\""))
    println("$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
