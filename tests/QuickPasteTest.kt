package com.han.linka

import java.io.File

private var failures = 0
private fun check(name: String, cond: Boolean) {
    if (!cond) { failures++; println("FAIL: $name") }
}

fun main() {
    val clip = "hello Han"
    val fp = QuickPasteLogic.fingerprint(clip)
    check("fingerprint stable", fp == QuickPasteLogic.fingerprint(clip))
    check("fingerprint differs",
        fp != QuickPasteLogic.fingerprint("hello han"))
    check("fingerprint is hash not text",
        fp.length == 64 && !fp.contains("hello"))

    // Dismissed at t=10_000 for a clip copied at t=9_000.
    check("same clip dismissed",
        QuickPasteLogic.isDismissed(clip, fp, 10_000, 9_000))
    check("same clip unknown ts still dismissed",
        QuickPasteLogic.isDismissed(clip, fp, 10_000, 0))
    check("new clip shows",
        !QuickPasteLogic.isDismissed("new text", fp, 10_000, 11_000))
    check("genuine re-copy shows again",
        !QuickPasteLogic.isDismissed(clip, fp, 10_000, 11_000))
    check("no dismissal recorded",
        !QuickPasteLogic.isDismissed(clip, null, 0, 9_000))

    // Chip visibility window + dismissal.
    check("chip visible fresh",
        QuickPasteLogic.chipVisible(clip, 9_000, 20_000, null, 0))
    check("chip hidden after window",
        !QuickPasteLogic.chipVisible(clip, 9_000, 90_000, null, 0))
    check("chip hidden once dismissed",
        !QuickPasteLogic.chipVisible(clip, 9_000, 20_000, fp, 10_000))
    check("chip visible for new clip after dismiss",
        QuickPasteLogic.chipVisible("new text", 11_000, 20_000, fp, 10_000))
    check("chip visible on re-copy after dismiss",
        QuickPasteLogic.chipVisible(clip, 11_000, 20_000, fp, 10_000))
    check("chip hidden blank",
        !QuickPasteLogic.chipVisible("  ", 9_000, 20_000, null, 0))

    // Wiring: ✕ chip + dismiss + capture guard in the service.
    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt"
    ).readText()
    check("dismiss X chip", svc.contains("\"Dismiss paste\""))
    check("dismiss handler", svc.contains("fun dismissQuickPaste"))
    check("capture guard", svc.contains("QuickPasteLogic.isDismissed"))
    check("visibility guard", svc.contains("QuickPasteLogic.chipVisible"))
    check("version 2.61", File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.61\""))

    if (failures > 0) throw AssertionError("$failures failures")
    println("QuickPasteTest PASS")
}
