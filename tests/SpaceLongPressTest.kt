// v2.34: spacebar long-press removed (it used to cycle language).
// Tap still inserts a space, quick flick still switches language,
// hold+drag still moves the cursor.
import java.io.File

var checks = 0
var failures = 0
fun check(name: String, ok: Boolean) {
    checks++
    if (!ok) { failures++; println("FAIL: $name") }
}

fun main() {
    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt"
    ).readText()
    // Long-press no longer switches language, and no long-press
    // timer is even scheduled for Space (hold+release = space).
    check("no space long-press switch",
        !svc.contains("KeyType.SPACE -> switchLanguage()"))
    check("no long-press timer for space",
        svc.contains("if (key.type != KeyType.SPACE) {\n" +
            "                        handler.postDelayed(longPressRunnable,"))
    // Kept: quick flick switches, drag moves cursor both axes,
    // tap commits a space.
    check("flick still switches",
        svc.contains("Quick flick on Space switches language") &&
            svc.contains("feedback(); switchLanguage()"))
    check("drag cursor kept",
        svc.contains("moveCursor(1)") && svc.contains("moveCursor(-1)") &&
            svc.contains("moveCursorVertical(1)"))
    check("tap space kept", svc.contains("commit(\" \")"))
    // Globe long-press picker untouched.
    check("globe long-press kept",
        svc.contains("showInputMethodPicker()"))
    // Settings copy no longer promises long-press space.
    val settings = File(
        "app/src/main/java/com/han/linka/SettingsActivity.kt").readText()
    val l10n = File(
        "app/src/main/java/com/han/linka/SettingsL10n.kt").readText()
    check("settings copy updated",
        !settings.contains("long-press space") &&
            !l10n.contains("long-press space") &&
            settings.contains("Globe key cycles "))
    check("version 2.80",
        File("app/build.gradle.kts").readText()
            .contains("versionName = \"2.80\""))

    println("SpaceLongPressTest: $checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
