package com.han.linka

import java.io.File

/**
 * Plain-JVM tests for the toolbar PC-layout toggle (v1.91).
 * Simulates tap sequences from English / မြန်မာ / PC (incl. the
 * layout-disabled and restart states) and checks the wiring that
 * makes the button pin-able: the "pc" id must exist in Prefs'
 * tool ids, the service catalog and the Settings pin list, with
 * no duplicate PC tile left in the ⋯ mode buttons.
 * Run from the repo root:
 *   kotlinc app/src/main/java/com/han/linka/PcToggleLogic.kt \
 *           tests/PcToggleLogicTest.kt -include-runtime -d /tmp/t.jar
 *   java -jar /tmp/t.jar
 */
private var failures = 0
private var checks = 0

private fun check(name: String, cond: Boolean) {
    checks++
    if (cond) println("PASS  $name")
    else { failures++; println("FAIL  $name") }
}

/** One simulated session: language + enabled flag + remembered return. */
private class Session(var language: String, var enabled: Boolean,
                      var returnLanguage: String) {
    fun tapPc() {
        val next = PcToggleLogic.toggledLanguage(
            language, enabled, returnLanguage)
        if (next == "pc") {
            PcToggleLogic.rememberReturn(language)?.let { returnLanguage = it }
            enabled = true
        }
        language = next
    }
    val pcOn: Boolean get() = PcToggleLogic.isOn(language, enabled)
}

fun main() {
    // 1. English -> PC -> back to English.
    var s = Session("en", true, "en")
    s.tapPc(); check("en tap -> pc on", s.language == "pc" && s.pcOn)
    s.tapPc(); check("pc tap -> back to en", s.language == "en" && !s.pcOn)

    // 2. မြန်မာ -> PC -> back to မြန်မာ (not always English).
    s = Session("my", true, "en")
    s.tapPc(); check("my tap -> pc on", s.language == "pc" && s.pcOn)
    check("my remembered as return", s.returnLanguage == "my")
    s.tapPc(); check("pc tap -> back to my", s.language == "my")

    // 3. Repeated toggling is stable from both languages.
    for (start in listOf("en", "my")) {
        s = Session(start, true, "en")
        repeat(6) { s.tapPc() }
        check("6 taps from $start end back at $start", s.language == start)
        s.tapPc()
        check("7th tap from $start is pc", s.language == "pc" && s.pcOn)
    }

    // 4. PC layout switched off in Settings: button still turns it
    //    on (and re-enables it), off returns correctly.
    s = Session("my", false, "en")
    check("disabled my is not pc-on", !s.pcOn)
    s.tapPc()
    check("tap with layout disabled -> pc on + enabled",
        s.language == "pc" && s.enabled && s.pcOn)
    s.tapPc(); check("then off -> my", s.language == "my")

    // 5. Inconsistent state language=="pc" but disabled (e.g. the
    //    Settings switch was turned off under it): tap turns PC
    //    properly on instead of "off" to a stale language.
    s = Session("pc", false, "my")
    check("pc+disabled reads as off", !s.pcOn)
    s.tapPc()
    check("tap in pc+disabled -> pc on, return kept",
        s.language == "pc" && s.pcOn && s.returnLanguage == "my")
    s.tapPc(); check("then off -> remembered my", s.language == "my")

    // 6. Restart while PC is up: remembered return language is the
    //    only state that survives, and off still lands right.
    s = Session("pc", true, "my")
    s.tapPc(); check("restart in pc, off -> my", s.language == "my")
    s = Session("pc", true, "en")
    s.tapPc(); check("restart in pc, off -> en", s.language == "en")

    // 7. Corrupt/unknown remembered values fall back to English,
    //    never to "pc" (which would make off a no-op).
    for (bad in listOf<String?>(null, "", "pc", "fr", "EN")) {
        check("return ${bad ?: "null"} normalizes to en",
            PcToggleLogic.normalizeReturn(bad) == "en")
        check("off with return ${bad ?: "null"} -> en",
            PcToggleLogic.toggledLanguage("pc", true, bad) == "en")
    }
    check("remember en", PcToggleLogic.rememberReturn("en") == "en")
    check("remember my", PcToggleLogic.rememberReturn("my") == "my")
    check("remember pc is null", PcToggleLogic.rememberReturn("pc") == null)
    check("remember unknown is null",
        PcToggleLogic.rememberReturn("fr") == null)

    // 8. While typing, PC stays visible like Edit + ⋯; other tools hide.
    check("pc stays while typing",
        PcToggleLogic.staysVisibleWhileTyping(PcToggleLogic.TOOL_ID))
    check("edit stays while typing",
        PcToggleLogic.staysVisibleWhileTyping("edit"))
    check("more stays while typing",
        PcToggleLogic.staysVisibleWhileTyping("more"))
    for (id in listOf("clipboard", "ai", "voice", "settings", null)) {
        check("${id ?: "null"} hides while typing",
            !PcToggleLogic.staysVisibleWhileTyping(id))
    }

    // 9. Wiring: pin-able means the id is in Prefs' allowed ids
    //    (else pinning is filtered out), in the service catalog
    //    with the monitor icon + toggle action, and labelled in
    //    Settings → Appearance → Toolbar tools. The old duplicate
    //    PC mode tile in the ⋯ grid must be gone (unpinned PC now
    //    arrives via the catalog), so exactly one PC entry exists.
    val base = "app/src/main/java/com/han/linka"
    val prefs = File("$base/Prefs.kt").readText()
    val service = File("$base/LinkaKeyboardService.kt").readText()
    val settings = File("$base/SettingsActivity.kt").readText()
    check("Prefs TOOLBAR_TOOL_IDS contains pc id",
        prefs.contains("PcToggleLogic.TOOL_ID"))
    check("catalog has PC tool with toggle action",
        service.contains("ToolbarTool(PcToggleLogic.TOOL_ID, \"PC layout\"") &&
            service.contains("togglePcLayout()"))
    check("catalog PC tool highlights while pc on",
        service.contains("active = { pcMode() }"))
    check("Settings pin list labels PC layout",
        settings.contains("PcToggleLogic.TOOL_ID to \"PC layout"))
    check("no duplicate PC overflow mode tile",
        !service.contains("OverflowItem(Icon.MONITOR"))
    check("exactly one MONITOR toolbar entry",
        service.split("Icon.MONITOR").size - 1 == 1)
    check("typing visibility uses staysVisibleWhileTyping",
        service.contains("PcToggleLogic.staysVisibleWhileTyping"))
    // Catalog size: 13 tools now; unpinned + 4 mode buttons keeps
    // the ⋯ grid total identical to v1.90 (17 - pinned).
    // 13 catalog entries + the ToolbarTool data-class declaration.
    val catalogTools = service.split("ToolbarTool(").size - 1
    check("catalog has 13 tools (was 12 + pc)", catalogTools == 14)

    // 10. v1.92 (Han: PC button did nothing on device): toggle
    //     clears capture/split modes that could cover/undo it,
    //     records a diagnostic, toasts, and click targets are
    //     explicit (overflow icon child cannot eat the tile tap).
    check("event label en->pc",
        PcToggleLogic.eventLabel("en", "pc") == "en -> pc")
    check("event label pc->my",
        PcToggleLogic.eventLabel("pc", "my") == "pc -> my")
    for (needle in listOf(
        "emojiSearchMode = false; emojiSearchCapture = false",
        "gifSearchCapture = false; translateCapture = false",
        "langPickerSide = null", "splitPrevLanguage = null",
        "prefs.lastPcEvent = PcToggleLogic.eventLabel(from, next)",
        "\"PC layout on\"", "\"PC layout off\"",
        "isClickable = false; isFocusable = false")) {
        check("toggle/click wiring: $needle", service.contains(needle))
    }
    check("Prefs stores lastPcEvent", prefs.contains("lastPcEvent"))
    check("Settings shows last PC tap",
        settings.contains("Last PC button tap"))

    println()
    println("$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
