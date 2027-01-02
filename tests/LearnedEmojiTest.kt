package com.han.linka

import java.io.File

private var failures = 0
private fun check(name: String, cond: Boolean) {
    if (!cond) { failures++; println("FAIL: $name") }
}

fun main() {
    // Learn word + phrase, rank by count.
    var entries = emptyList<LearnedEmojiLogic.Entry>()
    for (key in LearnedEmojiLogic.learnKeys("coffee", listOf("morning")))
        entries = LearnedEmojiLogic.record(entries, key, "☕")
    entries = LearnedEmojiLogic.record(entries, "coffee", "🥐")
    entries = LearnedEmojiLogic.record(entries, "coffee", "☕")
    check("word learned, most-picked first",
        LearnedEmojiLogic.forWord(entries, "coffee") ==
            listOf("☕", "🥐"))
    check("phrase learned",
        LearnedEmojiLogic.forWord(entries, "coffee", listOf("morning"))
            .firstOrNull() == "☕")
    check("case/punct normalised",
        LearnedEmojiLogic.forWord(entries, "Coffee,")
            .firstOrNull() == "☕")
    check("unknown word empty",
        LearnedEmojiLogic.forWord(entries, "rocket").isEmpty())

    // Myanmar phrase learning.
    var my = emptyList<LearnedEmojiLogic.Entry>()
    for (key in LearnedEmojiLogic.learnKeys("ချစ်သူ", listOf("ကိုကို")))
        my = LearnedEmojiLogic.record(my, key, "🥰")
    check("myanmar learned",
        LearnedEmojiLogic.forWord(my, "ချစ်သူ", listOf("ကိုကို")) ==
            listOf("🥰"))

    // Learned ranks ahead of authored/CLDR in the strip list.
    val strip = SmartSuggestionLogic.emojisFor(
        "coffee", learned = entries)
    check("learned first in strip", strip.firstOrNull() == "☕")
    val custom = SmartSuggestionLogic.emojisFor(
        "work", learned = listOf(
            LearnedEmojiLogic.Entry("work", "🔥", 3)))
    check("learned beats authored", custom.firstOrNull() == "🔥")

    // Forget + serialise round-trip + cap.
    val forgot = LearnedEmojiLogic.forget(
        entries, "coffee", listOf("morning"), "☕")
    check("forget removes word+phrase",
        LearnedEmojiLogic.forWord(forgot, "coffee", listOf("morning"))
            .none { it == "☕" })
    val round = LearnedEmojiLogic.parse(
        LearnedEmojiLogic.serialize(entries))
    check("serialise round-trip", round == entries)
    check("parse drops junk",
        LearnedEmojiLogic.parse("junk\n\t\t\nx\t😀\t0").isEmpty())
    var many = emptyList<LearnedEmojiLogic.Entry>()
    for (i in 1..250)
        many = LearnedEmojiLogic.record(many, "word$i", "😀")
    check("capped", many.size == LearnedEmojiLogic.MAX_ENTRIES)

    // Backup allowlist.
    check("backup learned_emoji",
        BackupLogic.SETTINGS_ALLOWLIST["learned_emoji"] == 's')

    // gemoji tags merged into the keyword asset (MIT, NOTICES).
    val asset = File("app/src/main/assets/dict/emoji_keywords.txt")
        .readText()
    check("gemoji alias merged (smiley)", asset.contains("smiley"))
    check("gemoji tag merged", asset.lines().any {
        it.startsWith("😃\t") && it.contains("joy") })
    val notices = File("app/src/main/assets/dict/NOTICES.txt").readText()
    check("gemoji MIT notice",
        notices.contains("gemoji") && notices.contains("MIT License") &&
            notices.contains("Copyright (c) 2019 GitHub"))

    // Wiring: strip tap + panel pick learn, long-press forgets,
    // incognito/login gate, Duck chip in email fields.
    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt"
    ).readText()
    check("learn on strip tap", svc.contains("learnEmoji(prefix, ctx, suggestion)"))
    check("learn on panel pick", svc.contains("learnEmoji(emojiQuery.trim()"))
    check("forget learned", svc.contains("forgetLearnedEmoji("))
    check("learn gate", svc.contains("if (incognito() || fieldLogin) return"))
    check("duck chip label", svc.contains("🦆 Generate Duck email"))
    check("duck chip inline generate",
        svc.contains("generateDuckAddress { address ->"))
    check("duck chip setup", svc.contains("🦆 Set up Duck email"))
    check("version 2.69", File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.69\""))

    if (failures > 0) throw AssertionError("$failures failures")
    println("LearnedEmojiTest PASS")
}
