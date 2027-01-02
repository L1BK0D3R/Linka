package com.han.linka

import java.security.MessageDigest

/**
 * Pure decision logic for the Quick Paste text chip dismiss (v2.58).
 *
 * Tapping the chip's ✕ dismisses that exact clip permanently:
 * it never shows in the toolbar strip again, however often the
 * keyboard reopens, the clipboard is re-read, or the IME process
 * restarts. A different (new) clip shows as usual. (v2.58 kept
 * the dismissal in memory only, so a process restart forgot it
 * and the same clip re-armed the chip — Han reported the ✕ not
 * sticking. v2.78 persists the fingerprints.)
 *
 * Only SHA-256 fingerprints of dismissed texts are kept (in
 * Prefs), so clip text itself is never stored anywhere new.
 */
object QuickPasteLogic {

    /** How long the chip stays up after copying. */
    const val WINDOW_MS = 60_000L

    /** Dismissed clips remembered, newest first. */
    const val MAX_DISMISSED = 50

    fun fingerprint(text: String): String {
        // Trim first: the same clip can come back with different
        // surrounding whitespace depending on the source app, and
        // that must not defeat the dismissal.
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(text.trim().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** True when [text] is a clip the user dismissed with ✕. */
    fun isDismissed(
        text: String,
        dismissedFingerprints: Collection<String>
    ): Boolean = fingerprint(text) in dismissedFingerprints

    /** New dismissed list with [text] first, capped. */
    fun addDismissed(
        existing: List<String>,
        text: String
    ): List<String> {
        val fp = fingerprint(text)
        return (listOf(fp) + existing.filter { it != fp })
            .take(MAX_DISMISSED)
    }

    fun chipVisible(
        text: String?,
        armedAtMs: Long,
        nowMs: Long,
        dismissedFingerprints: Collection<String>
    ): Boolean {
        if (text.isNullOrBlank()) return false
        if (nowMs - armedAtMs !in 0 until WINDOW_MS) return false
        return !isDismissed(text, dismissedFingerprints)
    }
}
