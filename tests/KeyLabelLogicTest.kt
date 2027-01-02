// v2.33: Myanmar combining marks shown on dotted circle, display only.
import com.han.linka.KeyLabelLogic
import java.io.File

var checks = 0
var failures = 0
fun check(name: String, ok: Boolean) {
    checks++
    if (!ok) { failures++; println("FAIL: $name") }
}

fun main() {
    // Every mark Han listed: aa tall/round, i, ii, u, uu, e, ai,
    // anusvara, dot below, visarga, asat, ya pin, ya yit, wa, ha, virama.
    val marks = listOf(
        "ာ", "ါ", "ိ", "ီ", "ု", "ူ", "ေ", "ဲ", "ံ",
        "့", "း", "်", "ျ", "ြ", "ွ", "ှ", "္"
    )
    for (m in marks) {
        check("dotted $m", KeyLabelLogic.display(m) == "◌" + m)
    }
    // Other combining-starting labels in the layout / alternates.
    for (s in listOf("ုံ", "ော", "ေါ", "ို", "ိံ", "ျွ", "ြှ", "ွှ", "ါ်")) {
        check("dotted compound $s", KeyLabelLogic.display(s) == "◌" + s)
    }
    // Base characters / words / digits / symbols unchanged.
    for (s in listOf("က", "ည", "အ", "၁", "၊", "။", "၏", "ဏ္ဍ",
        "၎င်း", "မြန်မာ", "a", "A", "1", "?", "?၁၂၃", "ကခဂ", "")) {
        check("unchanged $s", KeyLabelLogic.display(s) == s)
    }
    check("no double dotted",
        KeyLabelLogic.display("◌ာ") == "◌ာ")

    // Wiring: main label, hint, popup and preview all go through
    // displayLabel; committed output paths never do.
    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt"
    ).readText()
    check("main label dotted", svc.contains("text = displayLabel(label)"))
    check("hint dotted", svc.contains("text = displayLabel(secondary)"))
    check("preview dotted",
        svc.contains("emojiDisplayText(displayLabel(label))"))
    check("popup dotted",
        svc.contains("emojiDisplayText(displayLabel(alt))"))
    check("no NBSP label hack", !svc.contains("\\u00A0\" + label"))
    check("output untouched",
        svc.contains("commitChar(key.output)"))
    val layouts = File(
        "app/src/main/java/com/han/linka/Layouts.kt").readText()
    check("no dotted circle in layout outputs",
        !layouts.contains("◌") && !layouts.contains("\\u25CC"))
    check("version 2.82",
        File("app/build.gradle.kts").readText()
            .contains("versionName = \"2.82\""))

    println("KeyLabelLogicTest: $checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
