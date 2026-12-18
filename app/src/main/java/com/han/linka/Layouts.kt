package com.han.linka

enum class KeyType {
    CHAR, SHIFT, BACKSPACE, SPACE, ENTER, SWITCH_LANG, SYMBOLS, LETTERS, EMOJI
}

/**
 * One key. [output] is the text committed for CHAR keys (defaults to label).
 * [weight] is the relative width inside its row.
 */
data class KeyDef(
    val label: String,
    val type: KeyType = KeyType.CHAR,
    val output: String = label,
    val weight: Float = 1f
)

object Layouts {

    private fun row(chars: String): List<KeyDef> =
        chars.map { KeyDef(it.toString()) }

    private fun rowOf(vararg labels: String): List<KeyDef> =
        labels.map { KeyDef(it) }

    // ------------------------------------------------------------------ EN
    fun english(shifted: Boolean): List<List<KeyDef>> {
        fun letters(s: String) = s.map {
            val c = if (shifted) it.uppercaseChar() else it
            KeyDef(c.toString())
        }
        return listOf(
            letters("qwertyuiop"),
            letters("asdfghjkl"),
            listOf(KeyDef("⇧", KeyType.SHIFT, weight = 1.5f)) +
                letters("zxcvbnm") +
                listOf(KeyDef("⌫", KeyType.BACKSPACE, weight = 1.5f)),
            bottomRow(langLabel = "မြန်မာ")
        )
    }

    // ------------------------------------------------------------------ MY
    /**
     * Myanmar Unicode layout. Consonants in traditional alphabetical order,
     * then vowel signs / medials. Complete set:
     * က ခ ဂ ဃ င စ ဆ ဇ ဈ ည ဋ ဌ ဍ ဎ ဏ တ ထ ဒ ဓ န ပ ဖ ဗ ဘ မ
     * ယ ရ လ ဝ သ ဟ ဠ အ + ာ ိ ီ ု ူ ေ ဲ ံ ့ း ္ ျ ြ ွ ှ ဿ
     * Reorder these rows to taste — the service renders whatever is here.
     */
    fun myanmar(): List<List<KeyDef>> = listOf(
        rowOf("က", "ခ", "ဂ", "ဃ", "င", "စ", "ဆ", "ဇ", "ဈ", "ည"),
        rowOf("ဋ", "ဌ", "ဍ", "ဎ", "ဏ", "တ", "ထ", "ဒ", "ဓ", "န"),
        rowOf("ပ", "ဖ", "ဗ", "ဘ", "မ", "ယ", "ရ", "လ", "ဝ", "သ"),
        listOf(KeyDef("⇧", KeyType.SHIFT, weight = 1.2f)) +
            rowOf("ဟ", "ဠ", "အ", "ာ", "ိ", "ီ", "ု", "ူ") +
            listOf(KeyDef("⌫", KeyType.BACKSPACE, weight = 1.2f)),
        rowOf("ေ", "ဲ", "ံ", "့", "း", "္", "ျ", "ြ", "ွ", "ှ"),
        bottomRow(langLabel = "EN")
    )

    // -------------------------------------------------------------- Symbols
    fun symbols(): List<List<KeyDef>> = listOf(
        row("1234567890"),
        rowOf("@", "#", "$", "%", "&", "-", "+", "(", ")", "/"),
        listOf(KeyDef("ဿ")) + rowOf("*", "\"", "'", ":", ";", "!", "?", ",") +
            listOf(KeyDef("⌫", KeyType.BACKSPACE, weight = 1.5f)),
        listOf(
            KeyDef("ABC", KeyType.LETTERS, weight = 1.6f),
            KeyDef("၀၁၂၃", KeyType.CHAR, output = "၀", weight = 1.2f),
            KeyDef(",", weight = 0.8f),
            KeyDef("space", KeyType.SPACE, weight = 4f),
            KeyDef(".", weight = 0.8f),
            KeyDef("⏎", KeyType.ENTER, weight = 1.6f)
        )
    )

    private fun bottomRow(langLabel: String): List<KeyDef> = listOf(
        KeyDef("?123", KeyType.SYMBOLS, weight = 1.5f),
        KeyDef(",", weight = 0.8f),
        KeyDef(langLabel, KeyType.SWITCH_LANG, weight = 1.4f),
        KeyDef("space", KeyType.SPACE, weight = 3.6f),
        KeyDef(".", weight = 0.8f),
        KeyDef("⏎", KeyType.ENTER, weight = 1.5f)
    )

    /** Long-press alternates, keyed by the base character. */
    val alternates: Map<String, List<String>> = mapOf(
        "a" to listOf("à", "á", "â", "ä", "ã", "å", "æ"),
        "e" to listOf("è", "é", "ê", "ë"),
        "i" to listOf("ì", "í", "î", "ï"),
        "o" to listOf("ò", "ó", "ô", "ö", "õ", "ø"),
        "u" to listOf("ù", "ú", "û", "ü"),
        "c" to listOf("ç", "ć", "č"),
        "n" to listOf("ñ", "ń"),
        "s" to listOf("ß", "ś", "š"),
        "y" to listOf("ý", "ÿ"),
        "1" to listOf("¹", "½", "¡"),
        "2" to listOf("²", "⅔"),
        "3" to listOf("³", "¾"),
        "0" to listOf("°", "∅"),
        "." to listOf("…", "。", "·"),
        "," to listOf("،", "‚"),
        "?" to listOf("¿", "‽"),
        "!" to listOf("¡", "‼"),
        "-" to listOf("–", "—", "_"),
        "/" to listOf("\\", "|"),
        "$" to listOf("€", "£", "¥", "₹", "฿"),
        "'" to listOf("‘", "’", "`"),
        "\"" to listOf("“", "”", "«", "»"),
        // Myanmar digits on long-press of Latin digits and vice versa.
        "4" to listOf("၄"), "5" to listOf("၅"), "6" to listOf("၆"),
        "7" to listOf("၇"), "8" to listOf("၈"), "9" to listOf("၉")
    )
}

/** Emoji categories for the emoji panel. */
object EmojiData {
    val categories: List<Pair<String, List<String>>> = listOf(
        "😀" to "😀 😁 😂 🤣 😊 😍 😘 😎 🤔 😴 😭 😡 🥳 😇 🤗 🙄 😅 😉 😋 🤩 😏 😌 😔 😷 🤒 🤕 🥴 😵 🤯 🥺 😤 😱".split(" "),
        "👍" to "👍 👎 👌 ✌️ 🤞 🤟 🤘 👏 🙏 💪 🤝 ✋ 🖐️ 👆 👇 👈 👉 ☝️ ✊ 👊 🫶 ❤️ 💔 💯 🔥 ✨ 🎉 🎂 🎁".split(" "),
        "🐶" to "🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🙈 🙉 🙊 🐔 🐧 🐦 🦆 🦅 🦉 🦇 🐺 🐗 🐴 🦄 🐝".split(" "),
        "🍔" to "🍔 🍕 🍟 🌭 🍿 🧂 🥓 🥚 🍳 🧇 🥞 🧈 🍞 🥐 🥖 🧀 🥗 🍜 🍝 🍣 🍱 🍛 🍚 🍙 🍦 🍩 🍪 🎂 🍰 ☕ 🍵 🧋".split(" "),
        "🚗" to "🚗 🚕 🚙 🚌 🚎 🏎️ 🚓 🚑 🚒 🚐 🛻 🚚 🚛 🚜 🏍️ 🛵 🚲 🛴 🚏 🛣️ ⛽ 🚨 🚥 🚦 ✈️ 🛫 🛬 🚀 🛸 🚁 ⛵ 🚢".split(" "),
        "⚽" to "⚽ 🏀 🏈 ⚾ 🎾 🏐 🏉 🎱 🏓 🏸 🥅 🏒 🏑 🥍 🏏 🪃 🥊 🥋 🎽 🛹 🛼 🛷 ⛸️ 🥌 🎿 ⛷️ 🏂 🪂 🏋️ 🤼 🤸".split(" "),
        "💡" to "💡 🔦 🕯️ 🪔 📱 💻 ⌨️ 🖥️ 🖨️ 🖱️ 💾 💿 📷 📸 📹 🎥 📞 ☎️ 📺 📻 ⏰ ⌚ 📟 🔋 🔌 💸 💵 💳 💎 ⚖️ 🔧 🔨".split(" "),
        "❤️" to "❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 ❣️ 💕 💞 💓 💗 💖 💘 💝 💟 ☮️ ✝️ ☪️ 🕉️ ☸️ ✡️ 🔯 🕎 ☯️ ☦️ 🛐 ⛎".split(" ")
    )
}
