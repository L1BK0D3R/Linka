package com.han.linka

private var failures = 0
private fun check(name: String, cond: Boolean) {
    if (!cond) { failures++; println("FAIL: $name") }
}

fun main() {
    // Bundled font: FE0F stripped so GSUB ligatures match (display only).
    check("face in clouds", EmojiDisplay.text("😶‍🌫️", true) == "😶‍🌫")
    check("head shaking horizontal", EmojiDisplay.text("🙂‍↔️", true) == "🙂‍↔")
    check("head shaking vertical", EmojiDisplay.text("🙂‍↕️", true) == "🙂‍↕")
    check("heart on fire", EmojiDisplay.text("❤️‍🔥", true) == "❤‍🔥")
    check("rainbow flag", EmojiDisplay.text("🏳️‍🌈", true) == "🏳‍🌈")
    check("keycap", EmojiDisplay.text("#️⃣", true) == "#⃣")
    check("plain emoji unchanged", EmojiDisplay.text("😀", true) == "😀")
    check("zwj no fe0f unchanged", EmojiDisplay.text("👨‍👩‍👦", true) == "👨‍👩‍👦")
    // System font: FE0F kept for emoji presentation.
    check("system keeps fe0f", EmojiDisplay.text("☺️", false) == "☺️")
    check("system keeps zwj fe0f", EmojiDisplay.text("😶‍🌫️", false) == "😶‍🌫️")
    // No category emoji may still contain FE0F after display transform.
    val all = EmojiData.categories.flatMap { it.second }
    check("categories non-empty", all.size > 1900)
    check("no fe0f in display text",
        all.none { EmojiDisplay.text(it, true).contains('\uFE0F') })
    check("some fe0f in source data", all.any { it.contains('\uFE0F') })
    if (failures > 0) throw AssertionError("$failures failures")
    println("EmojiDisplayTest PASS (${all.size} category emoji)")
}
