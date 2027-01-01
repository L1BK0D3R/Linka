package com.han.linka

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * OTP sources (v2.50): incoming SMS and email notifications.
 *
 * Both only extract the code into the in-memory [OtpStore]; the
 * message/notification text is never stored or logged. Both are
 * gated on the user's OTP-chip setting, and each needs its own
 * permission the user grants in Settings → Permissions (SMS
 * runtime permission / notification access).
 */
class SmsOtpReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        if (!Prefs(context).otpChip) return
        try {
            val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
                ?: return
            // Multipart SMS arrives as several PDUs; join the bodies
            // so a code split across parts still extracts.
            val body = messages.joinToString("") { it.messageBody ?: "" }
            val at = messages.maxOfOrNull { it.timestampMillis }
                ?.takeIf { it > 0 } ?: System.currentTimeMillis()
            OtpStore.offerText(body, OtpLogic.Source.SMS, at)
        } catch (e: Exception) {
            // Malformed PDU: no chip, nothing logged.
        }
    }
}

/**
 * Email OTPs: Android has no email-read permission for keyboards,
 * so this listens to notifications — but only from known mail
 * apps / the email category (see [OtpLogic.isEmailSource]).
 * Other apps' notifications are ignored unread. Notification
 * access is optional and granted by the user in system settings
 * (Settings → Permissions → Email OTP codes).
 */
class OtpNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        // An email that arrived just before access was granted /
        // the listener (re)connected: scan still-active mail
        // notifications from the last few minutes only.
        try {
            activeNotifications?.forEach { handle(it) }
        } catch (e: Exception) {
            // Not connected yet; live posts still arrive.
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null) handle(sbn)
    }

    private fun handle(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName || sbn.isOngoing) return
        if (!Prefs(this).otpChip) return
        val notification = sbn.notification ?: return
        if (!OtpLogic.isEmailSource(sbn.packageName, notification.category)) {
            return
        }
        val extras = notification.extras ?: return
        val text = listOf(
            extras.getCharSequence(Notification.EXTRA_TITLE),
            extras.getCharSequence(Notification.EXTRA_TEXT),
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT),
            extras.getCharSequence(Notification.EXTRA_SUB_TEXT),
            extras.getCharSequence(Notification.EXTRA_INFO_TEXT)
        ).filterNotNull().joinToString("\n")
        if (text.isBlank()) return
        OtpStore.offerText(text, OtpLogic.Source.EMAIL, sbn.postTime)
    }
}
