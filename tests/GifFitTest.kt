import java.io.File

// v2.17: GIF thumbnails shrink to fit the whole image inside the
// cell (FIT_CENTER, aspect preserved, letterbox on cell bg) instead
// of CENTER_CROP cutting off wide/tall GIFs.
fun main() {
    var checks = 0; var failures = 0
    fun check(name: String, ok: Boolean) {
        checks++; if (!ok) { failures++; println("FAIL: $name") }
    }
    val svc = File("app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    val gifSection = svc.substring(
        svc.indexOf("private fun buildGifContent"),
        svc.indexOf("private fun gifStatus"))
    check("gif grid + recents both FIT_CENTER",
        gifSection.split("ScaleType.FIT_CENTER").size - 1 == 2)
    check("no CENTER_CROP left in gif cells",
        !gifSection.contains("CENTER_CROP"))
    check("letterbox clipped to rounded cell",
        gifSection.split("clipToOutline = true").size - 1 == 2)
    check("cell bg is placeholder/letterbox",
        gifSection.contains("rounded(palette.keyBackground, 10, palette.outline)"))
    val settings = File("app/src/main/java/com/han/linka/SettingsActivity.kt").readText()
    check("about website card in app update page",
        settings.contains("listOf(updateCard(), websiteCard())"))
    check("website opens browser",
        settings.contains("Intent.ACTION_VIEW") &&
            settings.contains("https://l1bk0d3r.github.io/Linka/"))
    check("version 2.17",
        File("app/build.gradle.kts").readText().contains("versionName = \"2.17\""))
    println("$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
