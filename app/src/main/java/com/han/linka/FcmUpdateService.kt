package com.han.linka

import android.content.Context
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Instant update push (v2.57): GitHub Actions sends a data-only
 * FCM message to the [TOPIC] topic right after publishing a
 * release, so the update notification appears immediately
 * instead of waiting for the hourly background check (which
 * stays as the fallback). The push carries no download details
 * itself: on receipt we run the normal forced update check,
 * which fetches the release manifest from GitHub and posts the
 * usual notification with its Download action. That keeps one
 * verification path (Updater) and means a stray/forged push can
 * at most trigger a check, never a download.
 */
object FcmUpdates {
    const val TOPIC = "linka_updates"

    /** Subscribe this install to update pushes. Idempotent and
     *  best-effort: FCM keeps the subscription across restarts,
     *  and the hourly job still covers devices where Play
     *  services / FCM is unavailable. */
    fun subscribe(context: Context) {
        try {
            FirebaseMessaging.getInstance().subscribeToTopic(TOPIC)
        } catch (e: Exception) {
            // No Play services etc.: hourly check still runs.
        }
    }
}

class FcmUpdateService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        if (message.data["type"] == "update") {
            UpdateNotifier.checkInBackground(this, force = true)
        }
    }

    override fun onNewToken(token: String) {
        // Topic subscriptions survive token rotation in FCM, but
        // re-subscribing is harmless and covers a fresh install
        // whose first subscribe raced token creation.
        FcmUpdates.subscribe(this)
    }
}
