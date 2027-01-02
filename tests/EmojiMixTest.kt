package com.han.linka

import java.io.File

private var failures = 0
private fun check(name: String, cond: Boolean) {
    if (!cond) { failures++; println("FAIL: $name") }
}

fun main() {
    // URL construction matches Google's Emoji Kitchen CDN pattern.
    check("url joy+coffee",
        EmojiMixLogic.url("20230301", "1f602", "2615") ==
            "https://www.gstatic.com/android/keyboard/emojikitchen/" +
            "20230301/u1f602/u1f602_u2615.png")
    check("url multi-codepoint",
        EmojiMixLogic.urlPart("1f642-200d-2195-fe0f") ==
            "u1f642-u200d-u2195-ufe0f")
    check("emojiString", EmojiMixLogic.emojiString("1f602") == "😂")
    check("emojiString coffee", EmojiMixLogic.emojiString("2615") == "☕")

    // Bundled index parses and carries the full supported set.
    val asset = File("app/src/main/assets/emoji/kitchen_index.txt")
    check("index asset exists", asset.isFile)
    val index = EmojiMixLogic.parse(asset.readText())
    check("supported emoji count", index.emoji.size == 619)
    check("dates present", index.dates.size == 45 &&
        index.dates.first() == "20201001")
    val joyMixes = index.mixesFor("1f602")
    check("joy has hundreds of mixes", joyMixes.size > 300)
    check("joy+coffee latest url",
        joyMixes.any { it.partner == "2615" && it.url ==
            "https://www.gstatic.com/android/keyboard/emojikitchen/" +
            "20230301/u1f602/u1f602_u2615.png" })
    check("all mix urls well-formed", joyMixes.all {
        it.url.startsWith(
            "https://www.gstatic.com/android/keyboard/emojikitchen/") &&
            it.url.endsWith(".png")
    })
    check("unknown emoji no mixes", index.mixesFor("ffffff").isEmpty())

    // Two-pick mode (v2.77): pair lookup, order-independent.
    check("mixFor joy+coffee",
        index.mixFor("1f602", "2615")?.url ==
            "https://www.gstatic.com/android/keyboard/emojikitchen/" +
            "20230301/u1f602/u1f602_u2615.png")
    check("mixFor reversed order same url",
        index.mixFor("2615", "1f602")?.url ==
            index.mixFor("1f602", "2615")?.url)
    check("mixFor unknown pair null",
        index.mixFor("1f602", "ffffff") == null)
    check("partnersFor matches mixes",
        index.partnersFor("1f602") == joyMixes.map { it.partner })
    check("every partner pair resolves",
        joyMixes.all { index.mixFor("1f602", it.partner)?.url == it.url })
    // Every supported emoji has at least one mix.
    check("every emoji mixable", index.emoji.all {
        index.mixesFor(it).isNotEmpty()
    })

    // Wiring: MIX tab in the emoji panel, sticker insert path.
    val service = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt")
        .readText()
    check("mix tab", service.contains("-6 to \"MIX\""))
    check("mix content", service.contains("buildEmojiMixContent()"))
    check("mix inserts sticker", service.contains("insertEmojiMix(mix)"))
    check("two-pick state", service.contains("mixSecond") &&
        service.contains("mixPickingSecond"))
    check("two-pick second slot", service.contains("Pick a second emoji"))
    check("two-pick result", service.contains("index.mixFor(first, second)"))
    check("two-pick clear", service.contains("All mixes"))
    val features = File(
        "app/src/main/java/com/han/linka/Features.kt").readText()
    check("mix files not user stickers",
        features.contains("!f.name.startsWith(\"mix_\")"))
    check("version 2.78",
        File("app/build.gradle.kts").readText()
            .contains("versionName = \"2.78\""))

    if (failures > 0) error("$failures EmojiMix checks failed")
    println("EmojiMixTest PASS")
}
