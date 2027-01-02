package com.han.linka

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import android.widget.RemoteViews
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Update-available notification (v2.53) with a Download action.
 * Tapping Download downloads + verifies the APK in the background
 * (progress in the same notification, resumable via [Updater]),
 * then the notification offers Install. Shown once per build;
 * needs POST_NOTIFICATIONS on Android 13+ (setup step 10 /
 * Settings -> Permissions), otherwise silently skipped.
 */
object UpdateNotifier {
    private const val CHANNEL_ID = "linka_updates"
    private const val NOTIFICATION_ID = 4201
    const val ACTION_DOWNLOAD = "com.han.linka.UPDATE_DOWNLOAD"

    /** Auto-check cadence: at most once an hour (Han, v2.53). */
    const val CHECK_INTERVAL_MS = 60L * 60 * 1000
    private const val JOB_ID = 4202
    private val checking = AtomicBoolean(false)

    /**
     * Real hourly background check (v2.56). Before this the check
     * only ran when the keyboard or Settings opened, so a release
     * that landed minutes after the last open (v2.55, ~10 min
     * after Han installed v2.54 and opened Settings) produced no
     * notification until the next open an hour later. A persisted
     * periodic job runs whether or not the keyboard is opened.
     * Scheduling is a no-op while a job is already pending:
     * re-scheduling a periodic job resets its period, which would
     * push the next check out on every keyboard open.
     */
    fun scheduleHourly(context: Context) {
        try {
            val scheduler = context.getSystemService(
                JobScheduler::class.java) ?: return
            if (scheduler.getPendingJob(JOB_ID) != null) return
            val job = JobInfo.Builder(JOB_ID,
                ComponentName(context,
                    UpdateCheckJobService::class.java))
                .setPeriodic(CHECK_INTERVAL_MS, 15L * 60 * 1000)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build()
            scheduler.schedule(job)
        } catch (e: Exception) {
            // Background check is best-effort; the keyboard-open
            // and Settings checks still run.
        }
    }

    /**
     * Check now on a background thread and notify if newer.
     * [force] bypasses the hourly stamp (permission just granted).
     * The stamp is written only on success (v2.56): stamping
     * before the network call meant one offline check silenced
     * update notices for a full hour. An in-flight guard stops
     * repeated opens queueing duplicate checks instead.
     */
    fun checkInBackground(context: Context, force: Boolean = false) {
        val app = context.applicationContext
        val sp = app.getSharedPreferences("linka",
            Context.MODE_PRIVATE)
        if (!force && !dueForCheck(
                sp.getLong("last_update_check", 0L),
                System.currentTimeMillis())) return
        if (!checking.compareAndSet(false, true)) return
        Thread {
            try {
                val release = Updater.checkLatest(app)
                sp.edit().putLong("last_update_check",
                    System.currentTimeMillis()).apply()
                if (release.newerThanInstalled) {
                    showAvailable(app, release)
                }
            } catch (e: Exception) {
                // No stamp: the next open / job retries soon.
            } finally {
                checking.set(false)
            }
        }.start()
    }

    fun dueForCheck(lastCheckMs: Long, nowMs: Long): Boolean =
        nowMs - lastCheckMs >= CHECK_INTERVAL_MS

    fun permissionGranted(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(
                Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED

    private fun manager(context: Context): NotificationManager =
        context.getSystemService(NotificationManager::class.java)

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        manager(context).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "App updates",
                NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Tells you when a new Linka version " +
                    "is ready to download"
            })
    }

    private fun builder(context: Context): Notification.Builder =
        if (Build.VERSION.SDK_INT >= 26)
            Notification.Builder(context, CHANNEL_ID)
        else @Suppress("DEPRECATION") Notification.Builder(context)

    private fun openSettingsIntent(context: Context): PendingIntent {
        val intent = Intent(context, SettingsActivity::class.java)
            .putExtra("settings_page", "About")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(context, 1, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE)
    }

    private fun downloadIntent(
        context: Context, release: Updater.Release
    ): PendingIntent {
        val intent = Intent(context, UpdateDownloadReceiver::class.java)
            .setAction(ACTION_DOWNLOAD)
            .putExtra("tag", release.tag)
            .putExtra("name", release.name)
            .putExtra("notes", release.notes)
            .putExtra("asset_url", release.assetUrl)
            .putExtra("asset_name", release.assetName)
            .putExtra("asset_size", release.assetSize)
            .putExtra("candidate_code", release.candidateCode)
        return PendingIntent.getBroadcast(context, 2, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE)
    }


    /**
     * Big custom button (v2.70, Han): the standard notification
     * action row is small and easy to miss, so Download/Install
     * also get a full-width 56dp RemoteViews button. The standard
     * action stays as fallback for surfaces that drop custom
     * views. DecoratedCustomViewStyle keeps the app header.
     */
    private fun bigButtonViews(
        context: Context, title: String, text: String,
        buttonLabel: String, action: PendingIntent
    ): RemoteViews {
        val views = RemoteViews(context.packageName,
            R.layout.notification_update)
        views.setTextViewText(R.id.update_title, title)
        views.setTextViewText(R.id.update_text, text)
        views.setTextViewText(R.id.update_action_button, buttonLabel)
        views.setOnClickPendingIntent(
            R.id.update_action_button, action)
        return views
    }

    /**
     * Post the update-available notification, once per build.
     * Returns true when actually posted (dedupe is only recorded
     * then, so granting permission later still gets the notice).
     */
    fun showAvailable(
        context: Context, release: Updater.Release
    ): Boolean {
        if (!release.newerThanInstalled) return false
        if (!permissionGranted(context)) return false
        // POST_NOTIFICATIONS granted is not enough: the app-level
        // toggle or this channel can still be off, in which case
        // notify() silently drops the notice. Check before
        // recording the dedupe, or that build is never announced
        // again even after notifications are turned back on.
        if (!manager(context).areNotificationsEnabled()) return false
        ensureChannel(context)
        if (Build.VERSION.SDK_INT >= 26 &&
            manager(context).getNotificationChannel(CHANNEL_ID)
                ?.importance == NotificationManager.IMPORTANCE_NONE) {
            return false
        }
        val sp = context.getSharedPreferences("linka",
            Context.MODE_PRIVATE)
        if (sp.getLong("last_notified_update_code", 0L) >=
            release.candidateCode) return false
        val size = if (release.assetSize > 0)
            " (${release.assetSize / 1024 / 1024} MB)" else ""
        val notification = builder(context)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Linka update available")
            .setContentText(
                "${release.displayVersion} is ready$size. " +
                    release.notes)
            .setStyle(Notification.BigTextStyle().bigText(
                "${release.displayVersion} is ready$size.\n" +
                    release.notes))
            .setContentIntent(openSettingsIntent(context))
            .setCustomContentView(bigButtonViews(context,
                "Linka update available",
                "${release.displayVersion} is ready$size.",
                "Download", downloadIntent(context, release)))
            .setCustomBigContentView(bigButtonViews(context,
                "Linka update available",
                "${release.displayVersion} is ready$size.\n" +
                    release.notes,
                "Download", downloadIntent(context, release)))
            .setStyle(Notification.DecoratedCustomViewStyle())
            .addAction(Notification.Action.Builder(
                null, "Download",
                downloadIntent(context, release)).build())
            .setAutoCancel(true)
            .build()
        manager(context).notify(NOTIFICATION_ID, notification)
        sp.edit().putLong("last_notified_update_code",
            release.candidateCode).apply()
        return true
    }

    fun showProgress(
        context: Context, release: Updater.Release, pct: Int
    ) {
        if (!permissionGranted(context)) return
        ensureChannel(context)
        val notification = builder(context)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Downloading Linka ${release.displayVersion}")
            .setContentText("$pct%")
            .setProgress(100, pct, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openSettingsIntent(context))
            .build()
        manager(context).notify(NOTIFICATION_ID, notification)
    }

    fun showDownloaded(
        context: Context, release: Updater.Release, apk: File
    ) {
        if (!permissionGranted(context)) return
        ensureChannel(context)
        val install = PendingIntent.getActivity(context, 3,
            Updater.installIntent(context, apk),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE)
        val notification = builder(context)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Linka ${release.displayVersion} downloaded")
            .setContentText("Verified and ready — tap Install.")
            .setContentIntent(install)
            .setCustomContentView(bigButtonViews(context,
                "Linka ${release.displayVersion} downloaded",
                "Verified and ready — tap Install.",
                "Install", install))
            .setCustomBigContentView(bigButtonViews(context,
                "Linka ${release.displayVersion} downloaded",
                "Verified and ready — tap Install.",
                "Install", install))
            .setStyle(Notification.DecoratedCustomViewStyle())
            .addAction(Notification.Action.Builder(
                null, "Install", install).build())
            .setAutoCancel(true)
            .build()
        manager(context).notify(NOTIFICATION_ID, notification)
    }

    fun showFailed(context: Context, release: Updater.Release) {
        if (!permissionGranted(context)) return
        ensureChannel(context)
        val notification = builder(context)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Linka update download failed")
            .setContentText(
                "Check your connection — progress is kept and " +
                    "Download will resume.")
            .setContentIntent(openSettingsIntent(context))
            .setCustomContentView(bigButtonViews(context,
                "Linka update download failed",
                "Check your connection — progress is kept and " +
                    "Download will resume.",
                "Download", downloadIntent(context, release)))
            .setCustomBigContentView(bigButtonViews(context,
                "Linka update download failed",
                "Check your connection — progress is kept and " +
                    "Download will resume.",
                "Download", downloadIntent(context, release)))
            .setStyle(Notification.DecoratedCustomViewStyle())
            .addAction(Notification.Action.Builder(
                null, "Download",
                downloadIntent(context, release)).build())
            .setAutoCancel(true)
            .build()
        manager(context).notify(NOTIFICATION_ID, notification)
    }
}

/**
 * Download action from the update notification: background
 * download + verify with progress, then an Install notification.
 * The APK is verified by [Updater.download] exactly as in-app.
 */
class UpdateDownloadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != UpdateNotifier.ACTION_DOWNLOAD) return
        val release = Updater.Release(
            tag = intent.getStringExtra("tag") ?: return,
            name = intent.getStringExtra("name") ?: "",
            notes = intent.getStringExtra("notes") ?: "",
            assetUrl = intent.getStringExtra("asset_url") ?: return,
            assetName = intent.getStringExtra("asset_name")
                ?: "Linka.apk",
            assetSize = intent.getLongExtra("asset_size", 0L),
            candidateCode = intent.getLongExtra("candidate_code", -1L),
            newerThanInstalled = true
        )
        val pending = goAsync()
        Thread {
            try {
                var lastPct = -1
                val apk = Updater.download(context, release) { pct ->
                    if (pct != lastPct) {
                        lastPct = pct
                        UpdateNotifier.showProgress(
                            context, release, pct)
                    }
                }
                UpdateNotifier.showDownloaded(context, release, apk)
            } catch (e: Exception) {
                UpdateNotifier.showFailed(context, release)
            } finally {
                pending.finish()
            }
        }.start()
    }
}

/**
 * Hourly background update check (v2.56), scheduled by
 * [UpdateNotifier.scheduleHourly]. Runs even when the keyboard
 * is never opened; posts the same Download notification.
 */
class UpdateCheckJobService : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        UpdateNotifier.checkInBackground(this)
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean = false
}
