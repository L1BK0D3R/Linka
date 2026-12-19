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

    println("\n$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
