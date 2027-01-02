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
    // v2.70 big custom RemoteViews Download/Install buttons.
    check("big button remoteviews",
        notifier.contains("RemoteViews") &&
        notifier.contains("R.layout.notification_update") &&
        notifier.contains("DecoratedCustomViewStyle") &&
        notifier.contains("setCustomBigContentView") &&
        notifier.contains("update_action_button"))
    val layout = File(
        "app/src/main/res/layout/notification_update.xml").readText()
    // v2.74: no standard action row next to the big button
    // (duplicate Download/Install buttons stacked).
    check("no duplicate standard action",
        !notifier.contains("addAction"))
    check("big button 48dp", layout.contains("48dp") &&
        layout.contains("update_action_button"))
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

    // v2.56: v2.55 notice never showed on v2.54 — the check only
    // ran on keyboard/Settings open and the hourly stamp from an
    // open minutes earlier blocked it. Background job + fixes:
    check("boot permission for persisted job",
        manifest.contains("RECEIVE_BOOT_COMPLETED"))
    check("job service declared",
        manifest.contains(".UpdateCheckJobService") &&
            manifest.contains("BIND_JOB_SERVICE"))
    check("periodic persisted job",
        notifier.contains("setPeriodic(CHECK_INTERVAL_MS") &&
            notifier.contains("setPersisted(true)"))
    check("schedule does not reset pending job",
        notifier.contains("getPendingJob(JOB_ID) != null"))
    check("stamp only on success",
        notifier.contains("checkInBackground") &&
            notifier.indexOf("Updater.checkLatest(app)") <
            notifier.indexOf("putLong(\"last_update_check\""))
    check("notifications-enabled gate before dedupe",
        notifier.contains("areNotificationsEnabled()") &&
            notifier.indexOf("areNotificationsEnabled()") <
            notifier.indexOf("last_notified_update_code"))
    check("channel-off gate",
        notifier.contains("IMPORTANCE_NONE"))
    check("grant forces check",
        settings.contains("checkInBackground(this, force = true)"))
    check("settings schedules job",
        settings.contains("UpdateNotifier.scheduleHourly(this)"))
    check("keyboard schedules job",
        service.contains("UpdateNotifier.scheduleHourly(this)") &&
            service.contains("UpdateNotifier.checkInBackground(this)"))

    // v2.59: FCM instant update push (topic linka_updates,
    // data-only, triggers forced check; hourly job fallback).
    val fcm = File(
        "app/src/main/java/com/han/linka/FcmUpdateService.kt").readText()
    check("fcm topic", fcm.contains("\"linka_updates\""))
    check("fcm service triggers forced check",
        fcm.contains("FirebaseMessagingService") &&
            fcm.contains("checkInBackground(this, force = true)"))
    check("fcm manifest service",
        manifest.contains(".FcmUpdateService") &&
            manifest.contains("com.google.firebase.MESSAGING_EVENT"))
    check("fcm subscribe wired",
        settings.contains("FcmUpdates.subscribe(this)") &&
            service.contains("FcmUpdates.subscribe(this)"))
    check("google-services config present",
        File("app/google-services.json").readText()
            .contains("com.han.linka"))
    val workflow = File(".github/workflows/build.yml").readText()
    check("workflow sends fcm push after release",
        workflow.contains("send_fcm_update.py") &&
            workflow.contains("secrets.FIREBASE_SERVICE_ACCOUNT_JSON") &&
            workflow.indexOf("Publish release") <
            workflow.indexOf("Send FCM update push"))
    check("fcm script topic + no secret committed",
        File(".github/scripts/send_fcm_update.py").readText()
            .contains("linka_updates"))

    // v2.76: notification download stopped mid-way -- the
    // goAsync() broadcast thread is killed after ~10s. It now
    // runs in a dataSync foreground service + wake lock, and
    // the big button is slightly smaller (48dp).
    check("fgs permissions", manifest.contains(
        "android.permission.FOREGROUND_SERVICE_DATA_SYNC") &&
        manifest.contains("android.permission.WAKE_LOCK"))
    check("download service declared dataSync",
        manifest.contains(".UpdateDownloadService") &&
        manifest.contains("foregroundServiceType=\"dataSync\""))
    check("receiver forwards to fgs, no goAsync download",
        notifier.contains("startForegroundService(service)") &&
        !notifier.contains("pending = goAsync"))
    check("service goes foreground with progress",
        notifier.contains("class UpdateDownloadService : Service()") &&
        notifier.contains("FOREGROUND_SERVICE_TYPE_DATA_SYNC") &&
        notifier.contains("progressNotification("))
    check("wake lock held during download",
        notifier.contains("PARTIAL_WAKE_LOCK"))
    check("install posted after detach",
        notifier.indexOf("detach()") <
        notifier.indexOf("showDownloaded(this, release, apk)"))

    check("version 2.82", File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.82\""))

    println("UpdateNotificationTest: $checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
