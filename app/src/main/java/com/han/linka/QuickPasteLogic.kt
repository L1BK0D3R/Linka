package com.han.linka

import java.security.MessageDigest

/**
 * Pure decision logic for the Quick Paste text chip dismiss (v2.58).
 *
 * Tapping the chip's ✕ dismisses that exact clip: it never shows
 * again for the same copy, however often the keyboard reopens or
 * the clipboard is re-read. A different (new) clip shows as usual,
 * and a genuine re-copy of the same text (newer clipboard
 * timestamp than the dismissal) also shows again — that is a new
 * copy event, not the dismissed one.
 *
 * Only a SHA-256 fingerprint of the dismissed text is kept, in
 * memory only, so the clip text itself is never stored anywhere new.
 */
object QuickPasteLogic {

    /** How long the chip stays up after copying. */
    const val WINDOW_MS = 60_000L

    fun fingerprint(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * True when [text] is the dismissed clip and this sighting is
     * not a newer re-copy. An unknown clipboard timestamp (0) is
     * treated as the same copy, so dismissal sticks.
     */
    fun isDismissed(
        text: String,
        dismissedFingerprint: String?,
        dismissedAtMs: Long,
        clipTimestampMs: Long
    ): Boolean {
        if (dismissedFingerprint.isNullOrEmpty()) return false
        if (fingerprint(text) != dismissedFingerprint) return false
        return clipTimestampMs <= dismissedAtMs
    }

    fun chipVisible(
        text: String?,
        armedAtMs: Long,
        nowMs: Long,
        dismissedFingerprint: String?,
        dismissedAtMs: Long
    ): Boolean {
        if (text.isNullOrBlank()) return false
        if (nowMs - armedAtMs !in 0 until WINDOW_MS) return false
        return !isDismissed(text, dismissedFingerprint, dismissedAtMs, armedAtMs)
    }
}
