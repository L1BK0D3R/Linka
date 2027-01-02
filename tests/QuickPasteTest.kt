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

    // Dismissed clip never shows again (v2.78: persisted list,
    // survives process restart; whitespace variants match too).
    val dismissed = QuickPasteLogic.addDismissed(emptyList(), clip)
    check("same clip dismissed",
        QuickPasteLogic.isDismissed(clip, dismissed))
    check("whitespace variant dismissed",
        QuickPasteLogic.isDismissed("  $clip\n", dismissed))
    check("new clip shows",
        !QuickPasteLogic.isDismissed("new text", dismissed))
    check("no dismissal recorded",
        !QuickPasteLogic.isDismissed(clip, emptyList()))
    val two = QuickPasteLogic.addDismissed(dismissed, "second")
    check("both dismissed remembered",
        QuickPasteLogic.isDismissed(clip, two) &&
            QuickPasteLogic.isDismissed("second", two))
    check("re-dismiss dedupes",
        QuickPasteLogic.addDismissed(two, clip).size == 2)
    var many = emptyList<String>()
    for (i in 1..80) many = QuickPasteLogic.addDismissed(many, "clip$i")
    check("dismissed capped",
        many.size == QuickPasteLogic.MAX_DISMISSED &&
            QuickPasteLogic.isDismissed("clip80", many) &&
            !QuickPasteLogic.isDismissed("clip1", many))

    // Chip visibility window + dismissal.
    check("chip visible fresh",
        QuickPasteLogic.chipVisible(clip, 9_000, 20_000, emptyList()))
    check("chip hidden after window",
        !QuickPasteLogic.chipVisible(clip, 9_000, 90_000, emptyList()))
    check("chip hidden once dismissed",
        !QuickPasteLogic.chipVisible(clip, 9_000, 20_000, dismissed))
    check("chip visible for new clip after dismiss",
        QuickPasteLogic.chipVisible("new text", 11_000, 20_000, dismissed))
    check("chip hidden blank",
        !QuickPasteLogic.chipVisible("  ", 9_000, 20_000, emptyList()))

    // Wiring: ✕ chip + dismiss + capture guard in the service.
    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt"
    ).readText()
    check("dismiss X chip", svc.contains("\"Dismiss paste\""))
    check("dismiss handler", svc.contains("fun dismissQuickPaste"))
    check("capture guard", svc.contains("QuickPasteLogic.isDismissed"))
    check("visibility guard", svc.contains("QuickPasteLogic.chipVisible"))
    check("dismissal persisted in prefs",
        svc.contains("prefs.dismissQuickPaste(text)") &&
            svc.contains("prefs.dismissedQuickPaste"))
    check("no in-memory-only dismissal",
        !svc.contains("dismissedQuickPasteFingerprint"))
    check("recheck does not re-arm known clip",
        svc.contains("fromListener || !known"))
    val prefs = File(
        "app/src/main/java/com/han/linka/Prefs.kt").readText()
    check("prefs stores fingerprints",
        prefs.contains("\"dismissed_quick_paste\""))
    check("version 2.78", File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.78\""))

    if (failures > 0) throw AssertionError("$failures failures")
    println("QuickPasteTest PASS")
}
