package com.han.linka

import java.io.File

/**
 * Plain-JVM tests for the toolbar PC-layout toggle (v1.91;
 * normal pin-able tool since v1.95: on = PC layout showing,
 * off = normal keyboard). Simulates tap sequences from English /
 * မြန်မာ / PC (incl. the layout-disabled and restart states),
 * the pin/unpin row rules, and the wiring: the "pc" id in
 * Prefs' tool ids, the service catalog and the Settings list,
 * with exactly one PC entry (row if pinned, else ⋯ overflow).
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

    // 8. The overflow control stays fixed; all pinned tools are
    //    controlled together by the separate left-side toggle.
    check("more stays available",
        PcToggleLogic.staysVisibleWhileTyping("more"))
    for (id in listOf("edit", "clipboard", "ai", "voice", "settings", "pc", null)) {
        check("${id ?: "null"} is not an exempt pinned tool",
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
    check("Settings list labels PC layout on/off (no always-on)",
        settings.contains(
            "PcToggleLogic.TOOL_ID to \"PC layout\"") &&
            !settings.contains("always on toolbar"))
    check("no duplicate PC overflow mode tile",
        !service.contains("OverflowItem(Icon.MONITOR"))
    check("exactly one MONITOR toolbar entry",
        service.split("Icon.MONITOR").size - 1 == 1)
    check("separate left-side toggle only exists while typing",
        service.contains("if (typing) {") &&
            service.contains("row.addView(visibilityToggle)") &&
            service.contains("visibilityToggle.tag = \"toolbar_visibility\""))
    check("Text Edit keeps its original pinned tool action",
        service.contains("toolbarButton(tool.icon, tool.label, tool.panel,"))
    check("pinned tools animate instead of rebuilding on toggle",
        service.contains("animateToolbarToolsVisibility(toolbarToolsHidden)") &&
            service.contains("refreshAfterClick = false") &&
            service.contains(".translationX(-dp(10).toFloat())"))
    check("typing transition adds/removes separate toggle",
        service.contains("if (toolbarTypingState != typing)") &&
            service.contains("toolbarTypingState = typing") &&
            service.contains("refreshToolbar()"))
    check("photo chip alone does not activate Hide/Unhide",
        !service.contains("val typing = isTypingToken() || pastePhotoChipActive()"))
    check("pinned tools list excludes the fixed more button",
        !service.contains("toolViews.add(more)"))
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

    // 11. v1.95 (Han: "pc layout on off button
    //     pin not always he'll move it" —
    //     don't keep it always pinned, he'll move it himself):
    //     PC is a normal pin-able tool. Unpinned -> not on the
    //     row, in overflow overflow. Pinned -> chosen position kept.
    val catalog = listOf("clipboard", "edit", "ai", "voice", "saved",
        "translate", "password", "read", "sticker", "emoji", "duck",
        "pc", "settings")
    check("empty pinned -> empty row, pc in overflow",
        PcToggleLogic.mainRowToolIds(emptyList(), 8).isEmpty() &&
            "pc" in PcToggleLogic.overflowToolIds(catalog, emptyList()))
    check("default pinned has no pc forced in",
        PcToggleLogic.mainRowToolIds(
            listOf("clipboard", "edit", "ai", "voice"), 8) ==
            listOf("clipboard", "edit", "ai", "voice"))
    check("unpinned pc lands in overflow",
        "pc" in PcToggleLogic.overflowToolIds(catalog,
            PcToggleLogic.mainRowToolIds(
                listOf("clipboard", "edit", "ai", "voice"), 8)))
    // Pinned by Han: chosen position kept, no duplicate, and
    // then it is not in overflow.
    check("pinned pc keeps position",
        PcToggleLogic.mainRowToolIds(listOf("edit", "pc", "ai"), 8) ==
            listOf("edit", "pc", "ai"))
    check("duplicate pc deduped",
        PcToggleLogic.mainRowToolIds(listOf("pc", "pc", "edit"), 8) ==
            listOf("pc", "edit"))
    check("pinned pc not in overflow",
        "pc" !in PcToggleLogic.overflowToolIds(catalog,
            PcToggleLogic.mainRowToolIds(listOf("edit", "pc"), 8)))
    // Max-8 rule applies to everyone equally now: 8 others
    // pinned -> row is those 8, PC stays in overflow (not
    // forced in by dropping someone else).
    val eight = listOf("clipboard", "edit", "ai", "voice", "saved",
        "translate", "password", "read")
    val row8 = PcToggleLogic.mainRowToolIds(eight, 8)
    check("8 others -> row is those 8, no pc forced",
        row8 == eight && "pc" !in row8)
    check("pc + dropped tools in overflow",
        PcToggleLogic.overflowToolIds(catalog, row8).let {
            "pc" in it && "saved" !in it })
    check("9 pinned incl pc last -> capped at 8 in order",
        PcToggleLogic.mainRowToolIds(eight + "pc", 8) == eight)
    // Every pinned subset: row = pinned (deduped, capped),
    // PC on row iff pinned within cap, exactly one PC total,
    // row+overflow = catalog.
    var subsetsOk = true
    for (mask in 0 until (1 shl catalog.size)) {
        val pinned = catalog.filterIndexed { i, _ -> mask shr i and 1 == 1 }
        val row = PcToggleLogic.mainRowToolIds(pinned, 8)
        val over = PcToggleLogic.overflowToolIds(catalog, row)
        if (row != pinned.take(8) || row.size > 8 ||
            ("pc" in row) != ("pc" in pinned.take(8)) ||
            ("pc" in over) == ("pc" in row) ||
            (row + over).sorted() != catalog.sorted() ||
            row.distinct().size != row.size) subsetsOk = false
    }
    check("all 8192 pinned subsets: pc only if pinned, max 8, one pc total",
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
    // Wiring: service builds row/overflow from pinned tools,
    // PC renders solid-accent when on, Settings switch is free
    // (no lock), and the default toolbar does not pin it.
    for (needle in listOf(
        "PcToggleLogic.mainRowToolIds(",
        "PcToggleLogic.overflowToolIds(",
        "solidActive = tool.id == PcToggleLogic.TOOL_ID",
        "prefs.pcLayoutEnabled = PcToggleLogic.layoutEnabledAfter(next)",
        "active && solidActive -> rounded(palette.accent")) {
        check("pin-able wiring: $needle", service.contains(needle))
    }
    check("Settings PC switch not locked",
        !settings.contains("val isPc") &&
            !settings.contains("!isPc"))
    check("Settings shows pinned row as-is",
        settings.contains("val chosen = PcToggleLogic.mainRowToolIds("))
    check("default toolbar does not pin pc",
        prefs.contains("listOf(\"clipboard\", \"edit\", \"ai\", \"voice\")") &&
            prefs.contains("DEFAULT_TOOLBAR_TOOLS"))
    // v2.12 (Han): PC layout default OFF on fresh install; stored
    // value kept for existing users; globe skips PC while off.
    check("pc_layout default false (fresh install off)",
        prefs.contains("sp.getBoolean(\"pc_layout\", false)"))
    check("globe cycle skips pc when disabled",
        service.contains("\"my\" -> if (prefs.pcLayoutEnabled) \"pc\" else \"en\""))
    check("no always-pinned wording left in service/settings",
        !service.contains("always on the") &&
            !settings.contains("always on the"))

    println()
    println("$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
