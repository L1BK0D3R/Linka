package com.han.linka

import java.io.File

/**
 * Plain-JVM tests for the toolbar PC-layout toggle (v1.91,
 * always on the toolbar since v1.93: on = PC layout showing,
 * off = normal keyboard). Simulates tap sequences from English /
 * မြန်မာ / PC (incl. the layout-disabled and restart states),
 * the always-on-toolbar row guarantee, and the wiring: the "pc"
 * id in Prefs' tool ids, the service catalog and the Settings
 * list, with no PC entry in the ⋯ overflow.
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
        }
        enabled = PcToggleLogic.layoutEnabledAfter(next)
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
        service.contains("ToolbarTool(PcToggleLogic.TOOL_ID,") &&
            service.contains("PcToggleLogic.buttonDescription(pcMode())") &&
            service.contains("togglePcLayout()"))
    check("catalog PC tool highlights while pc on",
        service.contains("active = { pcMode() }"))
    check("Settings list labels PC layout always on toolbar",
        settings.contains(
            "PcToggleLogic.TOOL_ID to \"PC layout (on/off, always on toolbar)\""))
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

    // 11. v1.93 (Han: "pc button on toolbar is on show pc layout
    //     and off [normal]"): the button is ALWAYS on the main
    //     toolbar row — never only in ⋯ — within the max-8 row,
    //     and its state description names on/off + tap result.
    val catalog = listOf("clipboard", "edit", "ai", "voice", "saved",
        "translate", "password", "read", "sticker", "emoji", "duck",
        "pc", "settings")
    // Default / typical pinned sets gain PC at the end.
    check("empty pinned -> pc alone on toolbar",
        PcToggleLogic.mainRowToolIds(emptyList(), 8) == listOf("pc"))
    check("default pinned gains pc last",
        PcToggleLogic.mainRowToolIds(
            listOf("clipboard", "edit", "ai", "voice"), 8) ==
            listOf("clipboard", "edit", "ai", "voice", "pc"))
    // Already pinned: chosen position is kept, no duplicate.
    check("pinned pc keeps position",
        PcToggleLogic.mainRowToolIds(listOf("edit", "pc", "ai"), 8) ==
            listOf("edit", "pc", "ai"))
    check("duplicate pc deduped",
        PcToggleLogic.mainRowToolIds(listOf("pc", "pc", "edit"), 8) ==
            listOf("pc", "edit"))
    // Max-8 rule: 8 others pinned -> last other drops to overflow,
    // row stays 8 and PC is present.
    val eight = listOf("clipboard", "edit", "ai", "voice", "saved",
        "translate", "password", "read")
    val row8 = PcToggleLogic.mainRowToolIds(eight, 8)
    check("8 others -> row still 8 with pc",
        row8.size == 8 && "pc" in row8 && "read" !in row8)
    check("dropped tool lands in overflow, pc never does",
        PcToggleLogic.overflowToolIds(catalog, row8).let {
            "read" in it && "pc" !in it })
    // Every pinned subset of the catalog: PC on the row, size
    // capped, overflow never contains PC, row+overflow = catalog.
    var subsetsOk = true
    for (mask in 0 until (1 shl catalog.size)) {
        val pinned = catalog.filterIndexed { i, _ -> mask shr i and 1 == 1 }
        val row = PcToggleLogic.mainRowToolIds(pinned, 8)
        val over = PcToggleLogic.overflowToolIds(catalog, row)
        if ("pc" !in row || row.size > 8 || "pc" in over ||
            (row + over).sorted() != catalog.sorted() ||
            row.distinct().size != row.size) subsetsOk = false
    }
    check("all 8192 pinned subsets: pc on toolbar, max 8, no overflow pc",
        subsetsOk)
    // On/off semantics end to end: on shows pc, off normal, and
    // the button description matches the state.
    s = Session("my", true, "en")
    check("off state described as off",
        PcToggleLogic.buttonDescription(s.pcOn)
            .startsWith("PC layout off"))
    s.tapPc()
    check("on state: pc layout showing + described on",
        s.language == "pc" && s.pcOn &&
            PcToggleLogic.buttonDescription(s.pcOn)
                .startsWith("PC layout on"))
    s.tapPc()
    check("off again: normal my keyboard showing",
        s.language == "my" && !s.pcOn)
    // v1.94 (Han: button off -> layout active removed too): off
    // disables the layout entirely (globe cycle skips PC, Settings
    // switch off), on re-enables it.
    check("off removes layout active state (enabled=false)",
        !s.enabled)
    check("layoutEnabledAfter: pc on, en/my off",
        PcToggleLogic.layoutEnabledAfter("pc") &&
            !PcToggleLogic.layoutEnabledAfter("en") &&
            !PcToggleLogic.layoutEnabledAfter("my"))
    s.tapPc()
    check("on again re-enables layout",
        s.language == "pc" && s.enabled && s.pcOn)
    s.tapPc()
    check("off again disables again, back to my",
        s.language == "my" && !s.enabled && !s.pcOn)
    // Wiring: service builds the row/overflow from the guarantee,
    // PC renders solid-accent when on, Settings locks it on, and
    // the default toolbar includes it.
    for (needle in listOf(
        "PcToggleLogic.mainRowToolIds(",
        "PcToggleLogic.overflowToolIds(",
        "solidActive = tool.id == PcToggleLogic.TOOL_ID",
        "prefs.pcLayoutEnabled = PcToggleLogic.layoutEnabledAfter(next)",
        "active && solidActive -> rounded(palette.accent")) {
        check("always-on-toolbar wiring: $needle", service.contains(needle))
    }
    check("Settings locks PC switch on",
        settings.contains("val isPc = id == PcToggleLogic.TOOL_ID") &&
            settings.contains("!isPc &&"))
    check("Settings shows normalized row",
        settings.contains("val chosen = PcToggleLogic.mainRowToolIds("))
    check("default toolbar includes pc",
        prefs.contains("PcToggleLogic.TOOL_ID)") &&
            prefs.contains("DEFAULT_TOOLBAR_TOOLS"))

    println()
    println("$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
