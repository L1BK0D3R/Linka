// v2.37: language switch (globe / Space flick / PC toggle) must
// never close an open tool panel — every panel stays, keys under
// it switch language. Before, switchLanguage() forced
// panel = Panel.KEYBOARD except emoji search / language picker /
// translate, so dictionary, notepad editor and GIF search (and
// every other panel via the PC toggle) vanished on switch.
import com.han.linka.PcToggleLogic
import java.io.File

var checks = 0
var failures = 0
fun check(name: String, ok: Boolean) {
    checks++
    if (!ok) { failures++; println("FAIL: $name") }
}

/** Source of one private fun, up to the next private fun. */
fun funBody(svc: String, marker: String): String {
    val start = svc.indexOf(marker)
    if (start < 0) return ""
    val next = svc.indexOf("\n    private fun ", start + marker.length)
    return svc.substring(start, if (next < 0) svc.length else next)
}

fun main() {
    // Globe/flick cycle, PC enabled and disabled.
    check("en->my pc on", PcToggleLogic.nextLanguage("en", true) == "my")
    check("my->pc pc on", PcToggleLogic.nextLanguage("my", true) == "pc")
    check("pc->en pc on", PcToggleLogic.nextLanguage("pc", true) == "en")
    check("en->my pc off", PcToggleLogic.nextLanguage("en", false) == "my")
    check("my->en pc off", PcToggleLogic.nextLanguage("my", false) == "en")
    check("pc->en pc off", PcToggleLogic.nextLanguage("pc", false) == "en")
    check("unknown->en", PcToggleLogic.nextLanguage("xx", true) == "en")
    // Full cycle returns to start.
    var lang = "en"
    repeat(3) { lang = PcToggleLogic.nextLanguage(lang, true) }
    check("3-cycle back to en", lang == "en")
    repeat(2) { lang = PcToggleLogic.nextLanguage(lang, false) }
    check("2-cycle back to en", lang == "en")

    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt"
    ).readText()

    // switchLanguage: no panel reset, explicit choice beats the
    // forced-English search restore, rebuild via refresh().
    val switch = funBody(svc, "private fun switchLanguage()")
    check("switchLanguage found", switch.isNotEmpty())
    check("switch keeps panel",
        !switch.contains("panel = Panel.KEYBOARD") &&
            !switch.contains("panel ="))
    check("switch clears split restore",
        switch.contains("splitPrevLanguage = null"))
    check("switch uses cycle logic",
        switch.contains("PcToggleLogic.nextLanguage("))
    check("switch rebuilds current panel",
        switch.contains("refresh()"))
    check("switch keeps captures",
        !switch.contains("emojiSearchMode = false") &&
            !switch.contains("gifSearchMode = false") &&
            !switch.contains("dictCapture = false") &&
            !switch.contains("noteCapture") &&
            !switch.contains("translateCapture = false") &&
            !switch.contains("langPickerSide = null"))

    // PC toggle: same rule — panel and captures survive, collapsed
    // search keys expand so the new board is visible.
    val pc = funBody(svc, "private fun togglePcLayout()")
    check("togglePcLayout found", pc.isNotEmpty())
    check("pc toggle keeps panel",
        !pc.contains("panel = Panel.KEYBOARD") &&
            !pc.contains("panel ="))
    check("pc toggle keeps captures",
        !pc.contains("emojiSearchMode = false") &&
            !pc.contains("gifSearchMode = false") &&
            !pc.contains("dictCapture = false") &&
            !pc.contains("saveNoteDraft()") &&
            !pc.contains("translateCapture = false") &&
            !pc.contains("langPickerSide = null"))
    check("pc toggle clears split restore",
        pc.contains("splitPrevLanguage = null"))
    check("pc toggle expands collapsed keys",
        pc.contains("searchKeysCollapsed = false"))

    // Overflow PC cell must not pre-close the tools panel.
    check("overflow pc keeps panel",
        svc.contains("if (tool.id != PcToggleLogic.TOOL_ID)"))

    // refresh() rebuilds whatever panel is open, and showPanel
    // covers every Panel entry, so all panels survive a switch.
    check("refresh rebuilds current panel",
        svc.contains("showPanel(panel)"))
    val panels = listOf("KEYBOARD", "TOOLS", "CLIPBOARD", "EMOJI",
        "AI", "SAVED", "EDIT", "TRANSLATE", "STICKER", "PASSWORD",
        "DUCK", "NOTEPAD", "DICTIONARY", "SNIPPETS", "CALCULATOR", "UNITS")
    for (p in panels) {
        check("showPanel covers $p",
            svc.contains("Panel.$p -> build"))
    }
    // Panels with keys under them embed buildKeyboard(), which
    // reads the (new) language — keys switch, panel stays.
    check("embedded keyboards present",
        svc.split("buildKeyboard()").size - 1 >= 4)

    check("version 2.82",
        File("app/build.gradle.kts").readText()
            .contains("versionName = \"2.82\""))

    println("LanguageSwitchPanelTest: $checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
