package com.han.linka

/**
 * Pure decision logic for the "Paste photo" chip, split out of the
 * IME service so it can be unit-tested on a plain JVM with simulated
 * clipboard clips (tests/PastePhotoLogicTest.kt). No Android types:
 * the service feeds in mime types / URI strings / timestamps.
 *
 * Why this exists: earlier versions could suppress the chip because
 * several independent conditions were evaluated incorrectly. The old inline logic had several gates that
 * could each silently kill it forever:
 *  - a deleted/cleared photo entry suppressed that URI in
 *    SharedPreferences with no expiry — re-copying the same photo
 *    only cleared it if the clipboard listener fired while the
 *    keyboard process was alive, which OEMs often don't deliver;
 *  - a dismissed/pasted photo stayed "consumed" for the same
 *    deterministic local URI, same listener dependency;
 *  - the chip was gated on the Quick Paste (text) preference;
 *  - clips carrying the photo only as text/html (content:// URI,
 *    file path, <img src>) were treated as plain text;
 *  - a screenshot / just-saved photo (Gboard shows the chip for
 *    these too) never produced a clipboard clip at all.
 */
object PastePhotoLogic {

    /** One URI found in a clip, with the resolver-reported type. */
    data class Candidate(val uri: String, val resolverType: String? = null)

    sealed class Decision {
        /** Try these URIs in order; [explicit] ones may be shown even
         *  if copying the bytes in fails, speculative ones only if
         *  the bytes really decode as an image. */
        data class Image(
            val ordered: List<Candidate>,
            val explicit: Set<String>
        ) : Decision()

        object Text : Decision()
        object None : Decision()
    }

    private val IMAGE_EXTENSIONS = listOf(
        ".jpg", ".jpeg", ".png", ".webp", ".gif",
        ".heic", ".heif", ".avif", ".bmp"
    )

    private fun isExplicit(
        mimeTypes: List<String>, candidate: Candidate,
        candidateCount: Int
    ): Boolean {
        // A clip-level image mime only identifies the URI when it
        // is the only candidate; in a mixed clip it must not make
        // every URI (e.g. a document link) "explicit".
        if (candidateCount == 1 && mimeTypes.any {
                it.startsWith("image/")
            }) return true
        if (candidate.resolverType?.startsWith("image/") == true) return true
        val path = candidate.uri.lowercase()
            .substringBefore('?').substringBefore('#')
        if ("/images/" in path || "/image/" in path) return true
        return IMAGE_EXTENSIONS.any { path.endsWith(it) }
    }

    /**
     * Extract image URIs hiding in plain-text / HTML clips: some
     * apps copy a photo as text/plain "content://media/…" or
     * text/html '<img src="content://…">', and file managers copy
     * a /storage/…/photo.jpg path.
     */
    fun urisInText(text: String?, html: String?): List<String> {
        val haystacks = listOfNotNull(html, text)
        val out = LinkedHashSet<String>()
        val uriRegex = Regex("""(content|file)://[^\s"'<>]+""")
        val pathRegex = Regex(
            """/(?:storage|sdcard|data)/[^\s"'<>]+?\.(?:jpg|jpeg|png|webp|gif|heic|heif|avif|bmp)""",
            RegexOption.IGNORE_CASE
        )
        for (h in haystacks) {
            uriRegex.findAll(h).forEach { out.add(it.value) }
            pathRegex.findAll(h).forEach { out.add("file://" + it.value) }
        }
        return out.toList()
    }

    /**
     * Classify a simulated/real clip. Any URI item in a clip is at
     * least a speculative image candidate — copying the bytes in
     * validates that it really decodes as an image, so a link/file
     * clip can never produce a bogus photo chip, while a photo
     * copied with an odd mime type (text/plain, application/…,
     * no mime at all) is no longer missed.
     */
    fun classify(
        mimeTypes: List<String>,
        candidates: List<Candidate>,
        text: String? = null,
        html: String? = null
    ): Decision {
        val all = (candidates +
            urisInText(text, html).map { Candidate(it) })
            .distinctBy { it.uri }
        if (all.isEmpty()) {
            return if (!text.isNullOrBlank() || !html.isNullOrBlank())
                Decision.Text else Decision.None
        }
        val explicit = all.filter { isExplicit(mimeTypes, it, all.size) }
            .map { it.uri }.toSet()
        // Explicit image URIs first, speculative ones after.
        val ordered = all.sortedByDescending { it.uri in explicit }
        return Decision.Image(ordered, explicit)
    }

    /** How long a deleted-current-clip suppression may block capture.
     *  It only exists to stop the clipboard panel rebuild (which
     *  happens within a second) resurrecting a just-deleted entry;
     *  beyond that it must never block a genuine re-copy. */
    const val SUPPRESSION_TTL_MS = 60_000L

    fun suppressionActive(
        suppressedUri: String?, uri: String,
        suppressedAtMs: Long, clipTimestampMs: Long, nowMs: Long
    ): Boolean {
        if (suppressedUri == null || suppressedUri != uri) return false
        // Legacy suppressions (pre-v1.85) have no timestamp: expired.
        if (suppressedAtMs <= 0L) return false
        // A clip copied after the suppression is a genuine re-copy.
        if (clipTimestampMs > suppressedAtMs) return false
        return nowMs - suppressedAtMs < SUPPRESSION_TTL_MS
    }

    /**
     * Whether the chip may arm for [uri]. A pasted/dismissed photo
     * stays consumed only for that same copy: if the clip's
     * timestamp is newer than when it was consumed, the user
     * copied it again and the chip must come back — without
     * depending on the clipboard listener having fired.
     */
    fun shouldArm(
        uri: String,
        consumedUri: String?, consumedAtMs: Long,
        clipTimestampMs: Long
    ): Boolean {
        if (consumedUri == null || consumedUri != uri) return true
        if (clipTimestampMs > consumedAtMs && consumedAtMs > 0L) return true
        return false
    }

    /** Chip visibility window after arming (copied photo). */
    const val CHIP_WINDOW_MS = 300_000L

    fun chipVisible(
        armedUri: String?, armedAtMs: Long, nowMs: Long,
        panelKeyboard: Boolean, pcMode: Boolean,
        fieldLogin: Boolean, incognito: Boolean
    ): Boolean =
        armedUri != null && panelKeyboard && !pcMode &&
            !fieldLogin && !incognito &&
            nowMs - armedAtMs in 0 until CHIP_WINDOW_MS

    /** Recent screenshot/photo window (Gboard-style). */
    const val RECENT_PHOTO_WINDOW_MS = 600_000L

    /**
     * Whether the most recent gallery image should arm the chip
     * when the clipboard holds no (newer) copied photo: a
     * screenshot or just-saved photo within the window, newer
     * than whatever is on the clipboard, and not already
     * pasted/dismissed since it was taken.
     */
    fun recentPhotoShouldArm(
        mediaUri: String, mediaDateMs: Long,
        clipTimestampMs: Long, hasTextClip: Boolean,
        consumedUri: String?, consumedAtMs: Long,
        nowMs: Long
    ): Boolean {
        if (mediaDateMs <= 0L) return false
        if (nowMs - mediaDateMs !in 0 until RECENT_PHOTO_WINDOW_MS)
            return false
        // Something copied after the photo wins the strip.
        if (clipTimestampMs > mediaDateMs) return false
        // Unknown-age text on the clipboard must NOT block a fresh
        // screenshot (v1.86): many OEMs report clip timestamp 0, and
        // the text may be days old — this silently killed the user's
        // screenshot chip while copied-photo paste worked.
        return shouldArm(mediaUri, consumedUri, consumedAtMs, mediaDateMs)
    }

    // ---------------------------------------------------------------
    // Recent screenshot / photo picking over MediaStore rows (v1.86).
    //
    // v1.85 queried only the single newest row by DATE_ADDED and
    // silently gave up on any mismatch, so the screenshot chip
    // never appeared for the user while copied-photo paste worked.
    // Failure shapes covered here, all simulated in tests:
    //  - newest row is a still-pending screenshot (IS_PENDING) or
    //    trashed: skip it, consider the next rows;
    //  - newest row future-dated (bad EXIF / OEM clock): skip it;
    //  - DATE_ADDED stored in milliseconds instead of seconds by
    //    some OEMs/apps: normalise by magnitude;
    //  - DATE_ADDED stale but DATE_MODIFIED / DATE_TAKEN fresh
    //    (cropped screenshot, reused row): use the freshest
    //    plausible timestamp;
    //  - clipboard holds old text with timestamp 0: does not block;
    //    a clip genuinely copied after the screenshot does.
    // ---------------------------------------------------------------

    /** One MediaStore image row, raw column values as stored. */
    data class RecentCandidate(
        val uri: String,
        val dateAddedRaw: Long = 0,
        val dateModifiedRaw: Long = 0,
        val dateTakenRaw: Long = 0,
        val pending: Boolean = false,
        val trashed: Boolean = false,
        val mimeType: String? = null,
        val relativePath: String? = null,
        val displayName: String? = null
    ) {
        val isScreenshot: Boolean
            get() = (relativePath?.contains("screenshot", true) == true) ||
                (displayName?.contains("screenshot", true) == true)
    }

    data class RecentPick(val candidate: RecentCandidate, val dateMs: Long)

    /** Rows dated further than this into the future are bogus. */
    const val FUTURE_SKEW_MS = 120_000L

    /**
     * Normalise a MediaStore/clip timestamp that may be seconds or
     * milliseconds. Returns null for unset or implausibly future
     * values; small clock skew is clamped to [nowMs].
     */
    fun normalizeEpochMs(raw: Long, nowMs: Long): Long? {
        if (raw <= 0L) return null
        // Seconds today are ~1.8e9, milliseconds ~1.8e12.
        val ms = if (raw >= 100_000_000_000L) raw else raw * 1000L
        if (ms > nowMs + FUTURE_SKEW_MS) return null
        return minOf(ms, nowMs)
    }

    /** Freshest plausible timestamp for a row, or null. */
    fun effectiveDateMs(c: RecentCandidate, nowMs: Long): Long? =
        listOf(c.dateAddedRaw, c.dateModifiedRaw, c.dateTakenRaw)
            .mapNotNull { normalizeEpochMs(it, nowMs) }
            .maxOrNull()

    /**
     * Eligible recent photos, newest first (screenshot wins a
     * same-second tie). Empty when nothing fresh, or when the
     * clipboard clip was genuinely copied after the newest photo.
     * An unknown-age clip (timestamp 0) never blocks.
     */
    fun eligibleRecentPhotos(
        candidates: List<RecentCandidate>,
        clipTimestampMs: Long,
        nowMs: Long
    ): List<RecentPick> {
        val clipMs = normalizeEpochMs(clipTimestampMs, nowMs) ?: 0L
        return candidates
            .filter { !it.pending && !it.trashed }
            .filter {
                it.mimeType == null || it.mimeType.startsWith("image/")
            }
            .mapNotNull { c ->
                effectiveDateMs(c, nowMs)?.let { RecentPick(c, it) }
            }
            .filter { nowMs - it.dateMs in 0 until RECENT_PHOTO_WINDOW_MS }
            .filter { clipMs <= it.dateMs }
            .sortedWith(
                compareByDescending<RecentPick> { it.dateMs }
                    .thenByDescending { it.candidate.isScreenshot })
    }

    // ---------------------------------------------------------------
    // Clipboard delete of the top/current entry (v1.86).
    //
    // The current clipboard entry could not be deleted. Three interacting
    // causes: (1) removeEntry matched the entry timestamp exactly,
    // but captureClipboard refreshes the top entry's time on every
    // keyboard open/recheck, so Delete matched nothing; (2) a top
    // photo entry carries Linka's local provider URI while the
    // system clip carries the source URI, so isCurrentClip never
    // matched and no suppression was set; (3) suppression expires
    // after 60s, so the still-current system clip resurrected on
    // the next capture. Fix: identity ignores timestamp, current
    // detection maps clip URIs through the local copy, and the
    // service clears the system clipboard when the deleted entry
    // is the current clip.
    // ---------------------------------------------------------------

    /** Entry identity for delete/pin: text + image, never time. */
    fun sameClipEntry(
        text1: String, imageUri1: String?,
        text2: String, imageUri2: String?
    ): Boolean = text1 == text2 && imageUri1 == imageUri2

    /**
     * Whether the entry being deleted is what the system clipboard
     * currently holds. [clipLocalUris] are the clip's URIs mapped
     * through Linka's private copy (deterministic), which is how a
     * top photo entry (local URI) matches its source clip.
     */
    fun deleteMatchesCurrentClip(
        entryText: String, entryImageUri: String?,
        clipText: String?,
        clipUris: List<String>,
        clipLocalUris: List<String>
    ): Boolean {
        if (entryImageUri != null) {
            return entryImageUri in clipUris ||
                entryImageUri in clipLocalUris
        }
        val entry = entryText.trim()
        return entry.isNotEmpty() && clipText?.trim() == entry
    }
}
