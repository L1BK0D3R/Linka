package com.han.linka
// Wiring test: kotlinc tests/SettingsCleanupTest.kt -include-runtime -d /tmp/sc.jar && java -jar /tmp/sc.jar (run from repo root)
import java.io.File
fun main() {
    var n = 0
    fun check(cond: Boolean, msg: String) { n++; if (!cond) error("FAIL: $msg") }
    fun src(name: String) =
        File("app/src/main/java/com/han/linka/$name").readText()
    val updater = src("Updater.kt"); val prefs = src("Prefs.kt")
    val settings = src("SettingsActivity.kt")
    val service = src("LinkaKeyboardService.kt")
    check("fun checkLatest(context: Context): Release" in updater, "no-token checkLatest")
    check("token" !in updater.lowercase(), "no token in updater")
    check("Authorization" !in updater, "no auth header")
    check("rate limit" in updater, "rate-limit message")
    check("githubToken" !in prefs, "githubToken pref removed")
    check("remove(\"github_token\")" in prefs, "old token cleared once")
    check("ExtensionStore" !in prefs + settings + service, "no extension runtime refs")
    check(!File("app/src/main/java/com/han/linka/Extensions.kt").exists(), "Extensions.kt deleted")
    check("REQ_EXT" !in settings, "no extension request codes")
    check("extensionsCard" !in settings, "no extensions card")
    check("Save token" !in settings && "GitHub token" !in settings, "no token UI")
    check("6L * 60 * 60 * 1000" in settings, "6h auto-check throttle")
    check("checkForUpdate(manual = true)" in settings, "manual check bypasses")
    check("fun of(prefs: Prefs, context: Context): Palette =\n            builtin(prefs, context)" in prefs, "palette is builtin only")
    check("Layouts.english(shift != Shift.OFF, prefs.numberRow)" in service, "builtin English layout")
    for (g in listOf("Keyboard", "Appearance", "Typing & Suggestions", "Keyboard Layout", "Tools", "Floating Keyboard", "Advanced", "About & Privacy"))
        check("\"$g\"" in settings, "group $g")
    check("Clear search" in settings && "clearSearch" in settings, "clear search")
    check("No settings match" in settings, "no-results state")
    check("Icon.CHEVRON_RIGHT" in settings, "row chevron")
    check("installedDisplay" in settings, "identity header version")
    println("SettingsCleanupTest: $n/$n PASS")
}
