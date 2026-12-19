package com.han.linka

/**
 * Plain-JVM tests for PastePhotoLogic with simulated clipboard
 * clips (the shapes real apps produce when a photo is copied).
 * Run:
 *   kotlinc app/src/main/java/com/han/linka/PastePhotoLogic.kt \
 *           tests/PastePhotoLogicTest.kt -include-runtime -d /tmp/t.jar
 *   java -jar /tmp/t.jar
 * Exits non-zero on the first failure count > 0.
 */
private var failures = 0
private var checks = 0

private fun check(name: String, cond: Boolean) {
    checks++
    if (cond) println("PASS  $name")
    else { failures++; println("FAIL  $name") }
}

private fun imageDecision(
    mimes: List<String>,
    candidates: List<PastePhotoLogic.Candidate>,
    text: String? = null, html: String? = null
): PastePhotoLogic.Decision.Image? =
    PastePhotoLogic.classify(mimes, candidates, text, html)
        as? PastePhotoLogic.Decision.Image

fun main() {
    val media = "content://media/external/images/media/12345"

    // 1. Samsung Gallery / Files: image/jpeg + media URI.
    var d = imageDecision(
        listOf("image/jpeg"),
        listOf(PastePhotoLogic.Candidate(media, "image/jpeg")))
    check("gallery image/jpeg explicit",
        d != null && media in d.explicit && d.ordered.first().uri == media)

    // 2. ClipData.newUri from a gallery: text/uri-list only.
    d = imageDecision(
        listOf("text/uri-list"),
        listOf(PastePhotoLogic.Candidate(media)))
    check("uri-list media URI explicit via path",
        d != null && media in d.explicit)

    // 3. Chrome "Copy image": image/png, provider URI, no ext.
    val chrome = "content://com.android.chrome.FileProvider/images/abc"
    d = imageDecision(
        listOf("image/png"),
        listOf(PastePhotoLogic.Candidate(chrome)))
    check("chrome image/png explicit",
        d != null && chrome in d.explicit)

    // 4. Odd mime (application/octet-stream), URI item present:
    //    speculative candidate, copy-in validation decides.
    val odd = "content://com.example.provider/blob/9"
    d = imageDecision(
        listOf("application/octet-stream"),
        listOf(PastePhotoLogic.Candidate(odd)))
    check("octet-stream URI speculative",
        d != null && d.ordered.map { it.uri } == listOf(odd) &&
            d.explicit.isEmpty())

    // 5. No mime types at all, URI item present.
    d = imageDecision(emptyList(),
        listOf(PastePhotoLogic.Candidate(media)))
    check("no-mime media URI still found", d != null)

    // 6. Photo copied as plain text content:// URI.
    d = imageDecision(listOf("text/plain"), emptyList(), text = media)
    check("text/plain content uri extracted",
        d != null && d.ordered.first().uri == media)

    // 7. Photo copied as HTML <img src>.
    d = imageDecision(
        listOf("text/html"), emptyList(),
        html = "<img src=\"$media\">")
    check("html img src extracted",
        d != null && d.ordered.first().uri == media)

    // 8. File manager copies a filesystem path as text.
    d = imageDecision(
        listOf("text/plain"), emptyList(),
        text = "/storage/emulated/0/DCIM/Camera/IMG_1.jpg")
    check("file path text extracted",
        d != null && d.ordered.first().uri ==
            "file:///storage/emulated/0/DCIM/Camera/IMG_1.jpg" &&
            d.explicit.isNotEmpty())

    // 9. Plain text copy: no photo.
    check("plain text is Text",
        PastePhotoLogic.classify(
            listOf("text/plain"), emptyList(), text = "hello")
            is PastePhotoLogic.Decision.Text)

    // 10. Web link copy: no URI item, no photo.
    check("web link is Text",
        PastePhotoLogic.classify(
            listOf("text/plain"), emptyList(),
            text = "https://example.com/photo.jpg")
            is PastePhotoLogic.Decision.Text)

    // 11. Empty clip.
    check("empty clip is None",
        PastePhotoLogic.classify(emptyList(), emptyList())
            is PastePhotoLogic.Decision.None)

    // 12. Mixed clip: text item + image item (image not item 0);
    //     explicit image ordered first.
    d = imageDecision(
        listOf("text/plain", "image/jpeg"),
        listOf(
            PastePhotoLogic.Candidate("content://x/doc/1"),
            PastePhotoLogic.Candidate(media, "image/jpeg")))
    check("mixed clip image first",
        d != null && d.ordered.first().uri == media)

    // 13. Suppression: legacy (no timestamp) must NOT block —
    //     this was a permanent stuck state pre-v1.85.
    check("legacy suppression expired",
        !PastePhotoLogic.suppressionActive(
            media, media, suppressedAtMs = 0,
            clipTimestampMs = 1_000, nowMs = 2_000))

    // 14. Suppression: fresh delete blocks panel-rebuild capture.
    check("fresh suppression blocks",
        PastePhotoLogic.suppressionActive(
            media, media, suppressedAtMs = 10_000,
            clipTimestampMs = 5_000, nowMs = 11_000))

    // 15. Suppression: re-copy after delete (newer clip) allowed.
    check("re-copy after suppression allowed",
        !PastePhotoLogic.suppressionActive(
            media, media, suppressedAtMs = 10_000,
            clipTimestampMs = 20_000, nowMs = 21_000))

    // 16. Suppression: expires after TTL even without listener.
    check("suppression TTL expiry",
        !PastePhotoLogic.suppressionActive(
            media, media, suppressedAtMs = 10_000,
            clipTimestampMs = 5_000,
            nowMs = 10_000 + PastePhotoLogic.SUPPRESSION_TTL_MS + 1))

    // 17. Consumed (dismissed) same copy: stays hidden.
    check("dismissed same copy hidden",
        !PastePhotoLogic.shouldArm(media, media, 10_000, 5_000))

    // 18. Consumed then genuinely re-copied: chip returns.
    check("re-copied after dismiss arms",
        PastePhotoLogic.shouldArm(media, media, 10_000, 20_000))

    // 19. Different photo after dismiss: arms.
    check("different photo arms",
        PastePhotoLogic.shouldArm(media, "content://other/1", 10_000, 5_000))

    // 20. Chip visibility gates.
    check("chip visible normal",
        PastePhotoLogic.chipVisible(media, 1_000, 2_000,
            panelKeyboard = true, pcMode = false,
            fieldLogin = false, incognito = false))
    check("chip hidden after window",
        !PastePhotoLogic.chipVisible(media, 1_000,
            1_000 + PastePhotoLogic.CHIP_WINDOW_MS + 1,
            true, false, false, false))
    check("chip hidden incognito/login/pc/panel",
        !PastePhotoLogic.chipVisible(media, 1_000, 2_000, true, false, false, true) &&
        !PastePhotoLogic.chipVisible(media, 1_000, 2_000, true, false, true, false) &&
        !PastePhotoLogic.chipVisible(media, 1_000, 2_000, true, true, false, false) &&
        !PastePhotoLogic.chipVisible(media, 1_000, 2_000, false, false, false, false))

    // 21. Recent screenshot, empty clipboard: arms.
    check("recent screenshot arms",
        PastePhotoLogic.recentPhotoShouldArm(
            media, mediaDateMs = 100_000, clipTimestampMs = 0,
            hasTextClip = false, consumedUri = null,
            consumedAtMs = 0, nowMs = 160_000))

    // 22. Recent photo but text copied after it: text wins.
    check("newer text copy wins over recent photo",
        !PastePhotoLogic.recentPhotoShouldArm(
            media, 100_000, clipTimestampMs = 150_000,
            hasTextClip = true, consumedUri = null,
            consumedAtMs = 0, nowMs = 160_000))

    // 23. Old photo: no chip.
    check("old photo no chip",
        !PastePhotoLogic.recentPhotoShouldArm(
            media, 100_000, 0, false, null, 0,
            nowMs = 100_000 + PastePhotoLogic.RECENT_PHOTO_WINDOW_MS + 1))

    // 24. Recent photo already dismissed since taken: no chip;
    //     a newer screenshot after dismissal: chip again.
    check("dismissed recent photo hidden",
        !PastePhotoLogic.recentPhotoShouldArm(
            media, 100_000, 0, false, media, 120_000, 160_000))
    check("newer screenshot after dismiss arms",
        PastePhotoLogic.recentPhotoShouldArm(
            media, 200_000, 0, false, media, 120_000, 260_000))

    // 25. Screenshot with an old text clip of unknown age on the
    //     clipboard (OEM timestamp 0): screenshot must still arm.
    //     This blocked Han's screenshot chip in v1.85.
    check("screenshot arms despite unknown-age text clip",
        PastePhotoLogic.recentPhotoShouldArm(
            media, 100_000, clipTimestampMs = 0,
            hasTextClip = true, consumedUri = null,
            consumedAtMs = 0, nowMs = 160_000))

    // --- Recent-photo picking over simulated MediaStore rows ---
    val now = 1_800_000_000_000L
    fun row(uri: String, addedSecAgo: Long, pending: Boolean = false,
            trashed: Boolean = false, path: String? = null,
            addedRaw: Long? = null, modifiedRaw: Long? = null,
            takenRaw: Long = 0) = PastePhotoLogic.RecentCandidate(
        uri = uri,
        dateAddedRaw = addedRaw ?: (now / 1000 - addedSecAgo),
        dateModifiedRaw = modifiedRaw ?: 0,
        dateTakenRaw = takenRaw,
        pending = pending, trashed = trashed,
        mimeType = "image/png", relativePath = path,
        displayName = uri.substringAfterLast('/'))

    // 26. Plain screenshot row (DATE_ADDED seconds) picked.
    var picks = PastePhotoLogic.eligibleRecentPhotos(
        listOf(row("content://media/1", 30, path = "Pictures/Screenshots")),
        clipTimestampMs = 0, nowMs = now)
    check("screenshot row picked",
        picks.size == 1 && picks[0].candidate.uri == "content://media/1" &&
            now - picks[0].dateMs in 29_000..31_000)

    // 27. Newest row pending (screenshot still saving) must not
    //     block the ready screenshot behind it.
    picks = PastePhotoLogic.eligibleRecentPhotos(
        listOf(row("content://media/pending", 5, pending = true),
               row("content://media/ready", 40, path = "Pictures/Screenshots")),
        0, now)
    check("pending top row skipped, ready screenshot picked",
        picks.map { it.candidate.uri } == listOf("content://media/ready"))

    // 28. Future-dated top row (bad EXIF/DATE_ADDED) skipped.
    picks = PastePhotoLogic.eligibleRecentPhotos(
        listOf(row("content://media/future", -86_400),
               row("content://media/shot", 20, path = "Pictures/Screenshots")),
        0, now)
    check("future-dated top row skipped",
        picks.map { it.candidate.uri } == listOf("content://media/shot"))

    // 29. DATE_ADDED stored in milliseconds by some OEM/app:
    //     normalised, not treated as year-59000 future.
    picks = PastePhotoLogic.eligibleRecentPhotos(
        listOf(row("content://media/ms", 0, addedRaw = now - 45_000)),
        0, now)
    check("millisecond DATE_ADDED normalised",
        picks.size == 1 && now - picks[0].dateMs == 45_000L)

    // 30. DATE_ADDED stale but DATE_MODIFIED/DATE_TAKEN fresh
    //     (screenshot edited/cropped, or added row reused).
    picks = PastePhotoLogic.eligibleRecentPhotos(
        listOf(row("content://media/edited", 86_400,
                   modifiedRaw = now / 1000 - 15)),
        0, now)
    check("fresh DATE_MODIFIED arms",
        picks.size == 1 && now - picks[0].dateMs in 14_000..16_000)
    picks = PastePhotoLogic.eligibleRecentPhotos(
        listOf(row("content://media/taken", 86_400,
                   takenRaw = now - 25_000)),
        0, now)
    check("fresh DATE_TAKEN arms",
        picks.size == 1 && now - picks[0].dateMs == 25_000L)

    // 31. Trashed / old / non-image rows never arm.
    picks = PastePhotoLogic.eligibleRecentPhotos(
        listOf(row("content://media/trash", 10, trashed = true),
               row("content://media/old", 3_600)),
        0, now)
    check("trashed and old rows skipped", picks.isEmpty())

    // 32. Something copied after the screenshot wins; copied
    //     before it (or unknown age) does not block.
    val shot = listOf(row("content://media/shot2", 60,
        path = "Pictures/Screenshots"))
    check("clip copied after screenshot blocks",
        PastePhotoLogic.eligibleRecentPhotos(
            shot, clipTimestampMs = now - 10_000, nowMs = now).isEmpty())
    check("clip copied before screenshot does not block",
        PastePhotoLogic.eligibleRecentPhotos(
            shot, clipTimestampMs = now - 300_000, nowMs = now).size == 1)
    check("unknown-age clip does not block screenshot",
        PastePhotoLogic.eligibleRecentPhotos(
            shot, clipTimestampMs = 0, nowMs = now).size == 1)
    check("second-based clip timestamp normalised",
        PastePhotoLogic.eligibleRecentPhotos(
            shot, clipTimestampMs = now / 1000 - 10, nowMs = now).isEmpty())

    // 33. Newest eligible first; screenshot wins a same-second tie.
    picks = PastePhotoLogic.eligibleRecentPhotos(
        listOf(row("content://media/camera", 30, path = "DCIM/Camera"),
               row("content://media/shot3", 30, path = "Pictures/Screenshots"),
               row("content://media/older", 120)),
        0, now)
    check("newest first, screenshot wins tie",
        picks.map { it.candidate.uri } == listOf(
            "content://media/shot3", "content://media/camera",
            "content://media/older"))

    // 34. Slight clock skew (row dated a few seconds ahead) arms.
    picks = PastePhotoLogic.eligibleRecentPhotos(
        listOf(row("content://media/skew", -5)), 0, now)
    check("small future skew clamped and arms",
        picks.size == 1 && picks[0].dateMs == now)

    // --- Clipboard delete (top/current entry) ---
    // 35. Top photo entry carries Linka's local provider URI while
    //     the system clip carries the source URI: still current.
    check("top photo entry is current via local mapping",
        PastePhotoLogic.deleteMatchesCurrentClip(
            entryText = "", entryImageUri = "content://com.han.linka.clipboardimageprovider/clip-abc.png",
            clipText = null,
            clipUris = listOf(media),
            clipLocalUris = listOf("content://com.han.linka.clipboardimageprovider/clip-abc.png")))
    check("old photo entry is not current",
        !PastePhotoLogic.deleteMatchesCurrentClip(
            "", "content://com.han.linka.clipboardimageprovider/clip-old.png",
            null, listOf(media),
            listOf("content://com.han.linka.clipboardimageprovider/clip-abc.png")))

    // 36. Top text entry matches current clip (trim-insensitive);
    //     a different old entry does not clear the system clip.
    check("top text entry is current",
        PastePhotoLogic.deleteMatchesCurrentClip(
            "hello", null, "  hello\n", emptyList(), emptyList()))
    check("old text entry is not current",
        !PastePhotoLogic.deleteMatchesCurrentClip(
            "older", null, "hello", emptyList(), emptyList()))

    // 37. Entry identity ignores the timestamp: captureClipboard
    //     refreshes the top entry's time on every keyboard open /
    //     recheck, so exact-time matching made Delete a no-op.
    check("same entry despite refreshed timestamp",
        PastePhotoLogic.sameClipEntry("hello", null, "hello", null) &&
        PastePhotoLogic.sameClipEntry("", media, "", media) &&
        !PastePhotoLogic.sameClipEntry("hello", null, "other", null) &&
        !PastePhotoLogic.sameClipEntry("", media, "hello", null))


    println("\n$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
