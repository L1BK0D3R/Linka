// v2.53: update notification with Download action, POST_NOTIFICATIONS
// setup/permissions, hourly update check.
import java.io.File

var checks = 0
var failures = 0
fun check(name: String, ok: Boolean) {
    checks++
    if (!ok) { failures++; println("FAIL: $name") }
}

fun main() {
    val manifest = File("app/src/main/AndroidManifest.xml").readText()
    check("POST_NOTIFICATIONS declared",
        manifest.contains("android.permission.POST_NOTIFICATIONS"))
    check("download receiver declared, not exported",
        manifest.contains(".UpdateDownloadReceiver") &&
            manifest.contains("android:exported=\"false\""))

    val notifier = File(
        "app/src/main/java/com/han/linka/UpdateNotifier.kt").readText()
    check("hourly interval", notifier.contains(
        "CHECK_INTERVAL_MS = 60L * 60 * 1000"))
    check("Download action", notifier.contains("\"Download\"") &&
        notifier.contains("ACTION_DOWNLOAD"))
    check("Install action after download",
        notifier.contains("\"Install\"") &&
            notifier.contains("showDownloaded"))
    check("progress notification", notifier.contains("setProgress"))
    check("once per build dedupe",
        notifier.contains("last_notified_update_code"))
    check("permission gate", notifier.contains("POST_NOTIFICATIONS"))

    val settings = File(
        "app/src/main/java/com/han/linka/SettingsActivity.kt").readText()
    check("setup step 10", settings.contains(
        "\"10\", \"Update notifications\""))
    check("permissions row", settings.contains(
        "rowLabel(\"Update notifications\")"))
    check("auto-check throttled hourly",
        settings.contains("UpdateNotifier.dueForCheck"))
    check("found update notifies",
        settings.contains("UpdateNotifier.showAvailable"))
    check("permission request wired",
        settings.contains("REQ_NOTIFICATIONS"))

    val service = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt")
        .readText()
    check("keyboard hourly check",
        service.contains("maybeHourlyUpdateCheck()") &&
            service.contains("UpdateNotifier.dueForCheck"))

    // Calculator keys stay bigger (v2.52).
    check("calculator extra height",
        service.contains("panel == Panel.CALCULATOR -> panelHeightDp() +"))

    check("version 2.55", File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.55\""))

    println("UpdateNotificationTest: $checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
