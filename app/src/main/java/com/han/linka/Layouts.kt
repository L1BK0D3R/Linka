package com.han.linka

import android.view.KeyEvent

enum class KeyType {
    CHAR, SHIFT, BACKSPACE, SPACE, ENTER, SWITCH_LANG, SYMBOLS, NUMERIC, MORE_SYMBOLS, LETTERS, EMOJI, NUMPAD, NUMPAD_LANG,
    /** PC layout: sends a real KeyEvent ([KeyDef.keyCode]) with modifiers. */
    FUNCTION,
    /** PC layout: sticky Ctrl / Alt modifier keys. */
    CTRL, ALT,
    /** PC layout: Caps Lock toggle. */
    CAPS_LOCK,
    /** PC layout: toggles the F1-F12 function row. */
    PC_FN
}

/**
 * One key. [output] is the text committed for CHAR keys (defaults to label).
 * [weight] is the relative width inside its row.
 */
data class KeyDef(
    val label: String,
    val type: KeyType = KeyType.CHAR,
    val output: String = label,
    val weight: Float = 1f,
    /** Small hint at the key's top-right; long-press inserts it. */
    val secondary: String? = null,
    /** Extra long-press choices (MBoard compounds / accents), after secondary. */
    val hold: List<String> = emptyList(),
    /** Android keycode for PC-layout keys (0 = none). Lets Ctrl+C, Tab,
     *  Esc, arrows etc. go out as real KeyEvents for terminal/remote apps. */
    val keyCode: Int = 0
)

object Layouts {

    private fun row(chars: String): List<KeyDef> =
        chars.map { KeyDef(it.toString()) }

    private fun rowOf(vararg labels: String): List<KeyDef> =
        labels.map { KeyDef(it) }

    // ------------------------------------------------------------------ EN
    /**
     * Gboard-style English QWERTY: optional number row on top, home row
     * inset, wide shift/backspace, and the Gboard bottom row
     * (?123 , 🌐 space . ⏎). Long-press the top row for digits.
     */
    fun english(shifted: Boolean, numberRow: Boolean): List<List<KeyDef>> {
        fun letters(s: String) = s.map {
            val c = if (shifted) it.uppercaseChar() else it
            KeyDef(c.toString())
        }
        val rows = mutableListOf<List<KeyDef>>()
        if (numberRow) rows += row("1234567890")
        // Secondary hints like Gboard: digits on the top row, symbols below.
        val topSec = "1234567890".map { it.toString() }
        rows += letters("qwertyuiop").mapIndexed { i, k -> k.copy(secondary = topSec[i]) }
        val homeSec = listOf("@", "#", "$", "_", "&", "-", "+", "(", ")")
        rows += letters("asdfghjkl").mapIndexed { i, k -> k.copy(secondary = homeSec[i]) }
        val bottomSec = listOf("*", "\"", "'", ":", ";", "!", "?")
        rows += listOf(KeyDef("⇧", KeyType.SHIFT, weight = BottomRowLogic.ENGLISH_SPECIAL_WEIGHT)) +
            letters("zxcvbnm").mapIndexed { i, k -> k.copy(secondary = bottomSec[i]) } +
            listOf(KeyDef("⌫", KeyType.BACKSPACE, weight = BottomRowLogic.ENGLISH_SPECIAL_WEIGHT))
        rows += bottomRow(myLabel = false)
        return rows
    }

    // ------------------------------------------------------------------ MY
    /**
     * Myanmar layout from Han's screenshots (4 rows + bottom row, Gboard
     * Myanmar arrangement). Secondary hints ARE shown (faint, top-right;
     * long-press inserts them) but they are Myanmar only — no English /
     * ASCII letters, digits or symbols. Mapping:
     *  - normal top row: Myanmar digits ၁-၀
     *  - other normal rows: the shift-layer counterpart of each key
     *    (e.g. ဆ→ဍ, တ→ဏ္ဍ, ေ→ဗ, ဖ→ဇ), i.e. what long-press gives first
     *  - shift layer: the normal-layer counterpart of each key
     *    (digits row → normal top row, e.g. ၁→ဈ, ဍ→ဆ, ဗ→ေ, ဇ→ဖ)
     *   ဈ ဝ ဋ ို ော ဪ ရ ဂ ဟ ၏   (hints ၁ ၂ ၃ ၄ ၅ ၆ ၇ ၈ ၉ ၀)
     *   ဆ တ န မ အ ပ က င သ စ
     *   ေ ျ ိ ် ါ ့ ြ ု ူ း
     *   ⇧ ဖ ထ ခ လ ဘ ည ါ ယ ⌫
     * Shift: Myanmar digits on top, then
     *   ဍ တ္တ ဣ ရင်း ဤ ၌ ဥ ၍ ဿ ဏ
     *   ဗ ှ ီ ္ ွ ံ ဲ ဒ ဓ ဏ္ဏ
     *   ⇧ ဇ ဃ ယ ဠ ဎ ဉ ဦ ဧ ⌫
     * Bottom row: ?၁၂၃ ၊ 🌐 မြန်မာ ။ ⏎ (၊/။ hint each other).
     */
    fun myanmar(shifted: Boolean, numberRow: Boolean): List<List<KeyDef>> {
        fun hinted(labels: List<String>, hints: List<String>): List<KeyDef> =
            labels.mapIndexed { i, label -> KeyDef(label, secondary = hints[i]) }
        val topNormal = listOf("ဈ", "ဝ", "ဋ", "ုံ", "ော", "ဪ", "ရ", "ဂ", "ဟ", "၏")
        val digits = listOf("၁", "၂", "၃", "၄", "၅", "၆", "၇", "၈", "၉", "၀")
        val row2Normal = listOf("ဆ", "တ", "န", "မ", "အ", "ပ", "က", "င", "သ", "စ")
        val row2Shift = listOf("ဍ", "ဏ္ဍ", "ဣ", "၎င်း", "ဤ", "၌", "ဥ", "၍", "ဿ", "ဏ")
        val row3Normal = listOf("ေ", "ျ", "ိ", "်", "ါ", "့", "ြ", "ု", "ူ", "း")
        val row3Shift = listOf("ဗ", "ှ", "ီ", "္", "ွ", "ံ", "ဲ", "ဒ", "ဓ", "ဏ္ဌ")
        val row4Normal = listOf("ဖ", "ထ", "ခ", "လ", "ဘ", "ည", "ာ", "ယ")
        val row4Shift = listOf("ဇ", "ဌ", "ဃ", "ဠ", "ဎ", "ဉ", "ဦ", "ဧ")
        val rows = mutableListOf<List<KeyDef>>()
        // Optional number row: Myanmar digits, hint = normal top row.
        if (numberRow) rows += hinted(digits, topNormal)
        if (!shifted) {
            rows += hinted(topNormal, digits)
            rows += hinted(row2Normal, row2Shift)
            rows += hinted(row3Normal, row3Shift)
            rows += listOf(KeyDef("⇧", KeyType.SHIFT, weight = BottomRowLogic.MYANMAR_SPECIAL_WEIGHT)) +
                hinted(row4Normal, row4Shift) +
                listOf(KeyDef("⌫", KeyType.BACKSPACE, weight = BottomRowLogic.MYANMAR_SPECIAL_WEIGHT))
        } else {
            rows += hinted(digits, topNormal)
            rows += hinted(row2Shift, row2Normal)
            rows += hinted(row3Shift, row3Normal)
            rows += listOf(KeyDef("⇧", KeyType.SHIFT, weight = BottomRowLogic.MYANMAR_SPECIAL_WEIGHT)) +
                hinted(row4Shift, row4Normal) +
                listOf(KeyDef("⌫", KeyType.BACKSPACE, weight = BottomRowLogic.MYANMAR_SPECIAL_WEIGHT))
        }
        rows += bottomRow(myLabel = true)
        return rows
    }


    // ------------------------------------------------------- Computer (PC)
    /**
     * Full PC QWERTY layout (like Hacker's Keyboard): optional F1-F12 row,
     * number row with shifted symbols, Tab, Caps Lock, Ctrl/Alt, Esc,
     * arrows, Home/End/PgUp/PgDn and Del.
     * Dual-legend keys show the other legend as a faint secondary hint
     * (top-right); [shifted] swaps which legend is the main label.
     * Letters honour Caps XOR Shift, symbols honour Shift only, as on a PC.
     * Every key carries its Android keycode so the service can send real
     * KeyEvents (with Ctrl/Alt/Shift meta) instead of committed text.
     */
    fun computer(shifted: Boolean, caps: Boolean, functionRow: Boolean): List<List<KeyDef>> {
        fun dual(base: String, shiftChar: String, code: Int, weight: Float = 1f) =
            if (shifted) KeyDef(shiftChar, output = shiftChar, weight = weight,
                secondary = base, keyCode = code)
            else KeyDef(base, output = base, weight = weight,
                secondary = shiftChar, keyCode = code)
        fun fn(label: String, code: Int, weight: Float = 1f) =
            KeyDef(label, KeyType.FUNCTION, weight = weight, keyCode = code)
        fun letter(c: Char): KeyDef {
            val upper = caps xor shifted
            val ch = if (upper) c.uppercaseChar() else c
            return KeyDef(ch.toString(), output = ch.toString(),
                keyCode = KeyEvent.KEYCODE_A + (c - 'a'))
        }
        fun letters(s: String) = s.map { letter(it) }

        val rows = mutableListOf<List<KeyDef>>()
        if (functionRow) {
            rows += listOf(fn("Esc", KeyEvent.KEYCODE_ESCAPE, 1.2f)) +
                (1..12).map { fn("F$it", KeyEvent.KEYCODE_F1 + (it - 1)) } +
                listOf(fn("Del", KeyEvent.KEYCODE_FORWARD_DEL, 1.2f))
        }
        rows += listOf(
            dual("`", "~", KeyEvent.KEYCODE_GRAVE),
            dual("1", "!", KeyEvent.KEYCODE_1), dual("2", "@", KeyEvent.KEYCODE_2),
            dual("3", "#", KeyEvent.KEYCODE_3), dual("4", "$", KeyEvent.KEYCODE_4),
            dual("5", "%", KeyEvent.KEYCODE_5), dual("6", "^", KeyEvent.KEYCODE_6),
            dual("7", "&", KeyEvent.KEYCODE_7), dual("8", "*", KeyEvent.KEYCODE_8),
            dual("9", "(", KeyEvent.KEYCODE_9), dual("0", ")", KeyEvent.KEYCODE_0),
            dual("-", "_", KeyEvent.KEYCODE_MINUS),
            dual("=", "+", KeyEvent.KEYCODE_EQUALS),
            KeyDef("⌫", KeyType.BACKSPACE, weight = 1.6f, keyCode = KeyEvent.KEYCODE_DEL)
        )
        rows += listOf(fn("Tab", KeyEvent.KEYCODE_TAB, 1.5f)) +
            letters("qwertyuiop") +
            listOf(
                dual("[", "{", KeyEvent.KEYCODE_LEFT_BRACKET),
                dual("]", "}", KeyEvent.KEYCODE_RIGHT_BRACKET),
                dual("\\", "|", KeyEvent.KEYCODE_BACKSLASH, 1.5f)
            )
        rows += listOf(KeyDef("Caps", KeyType.CAPS_LOCK, weight = 1.7f,
                keyCode = KeyEvent.KEYCODE_CAPS_LOCK)) +
            letters("asdfghjkl") +
            listOf(
                dual(";", ":", KeyEvent.KEYCODE_SEMICOLON),
                dual("'", "\"", KeyEvent.KEYCODE_APOSTROPHE),
                KeyDef("Enter", KeyType.ENTER, weight = 2.0f,
                    keyCode = KeyEvent.KEYCODE_ENTER)
            )
        rows += listOf(KeyDef("Shift", KeyType.SHIFT, weight = 1.9f,
                keyCode = KeyEvent.KEYCODE_SHIFT_LEFT)) +
            letters("zxcvbnm") +
            listOf(
                dual(",", "<", KeyEvent.KEYCODE_COMMA),
                dual(".", ">", KeyEvent.KEYCODE_PERIOD),
                dual("/", "?", KeyEvent.KEYCODE_SLASH),
                KeyDef("Shift", KeyType.SHIFT, weight = 1.3f,
                    keyCode = KeyEvent.KEYCODE_SHIFT_RIGHT),
                fn("↑", KeyEvent.KEYCODE_DPAD_UP)
            )
        rows += listOf(
            KeyDef("Ctrl", KeyType.CTRL, weight = 1.25f,
                keyCode = KeyEvent.KEYCODE_CTRL_LEFT),
            KeyDef("Alt", KeyType.ALT, weight = 1.25f,
                keyCode = KeyEvent.KEYCODE_ALT_LEFT),
            KeyDef("Fn", KeyType.PC_FN, weight = 1.0f, secondary = "F1"),
            KeyDef("🌐", KeyType.SWITCH_LANG, weight = 1.0f),
            KeyDef("😀", KeyType.EMOJI, weight = 1.0f),
            KeyDef("space", KeyType.SPACE, weight = 3.0f,
                keyCode = KeyEvent.KEYCODE_SPACE),
            fn("Home", KeyEvent.KEYCODE_MOVE_HOME),
            fn("End", KeyEvent.KEYCODE_MOVE_END),
            fn("PgUp", KeyEvent.KEYCODE_PAGE_UP),
            fn("PgDn", KeyEvent.KEYCODE_PAGE_DOWN),
            fn("←", KeyEvent.KEYCODE_DPAD_LEFT),
            fn("↓", KeyEvent.KEYCODE_DPAD_DOWN),
            fn("→", KeyEvent.KEYCODE_DPAD_RIGHT)
        )
        return rows
    }

    // -------------------------------------------------------------- Symbols
    fun symbols(spaceLabel: String = "English"): List<List<KeyDef>> = listOf(
        row("1234567890"),
        rowOf("@", "#", "$", "%", "&", "−", "+", "(", ")", "/"),
        listOf(KeyDef("⊞", KeyType.NUMPAD, weight = 1.15f),
            KeyDef("=\\<", KeyType.MORE_SYMBOLS, weight = 1.15f)) +
            rowOf("*", "\"", "'", ":", ";", "!", "?", "[", "]") +
            listOf(KeyDef("⌫", KeyType.BACKSPACE, weight = 1.15f)),
        listOf(
            KeyDef("ABC", KeyType.LETTERS, weight = 1.0f),
            KeyDef(",", weight = 0.8f),
            KeyDef("1234", KeyType.NUMERIC, weight = 1.0f),
            KeyDef(spaceLabel, KeyType.SPACE, weight = 3.2f),
            KeyDef(".", weight = 0.8f),
            KeyDef("↵", KeyType.ENTER, weight = 1.0f)
        )
    )

    /**
     * Dedicated Gboard-inspired numeric layer opened by ?123.
     * The calculator/phone numpad remains separate for numeric fields.
     */
    fun numeric(): List<List<KeyDef>> = listOf(
        listOf(KeyDef("+"), KeyDef("7"), KeyDef("8"), KeyDef("9"), KeyDef("%")),
        listOf(KeyDef("−"), KeyDef("4"), KeyDef("5"), KeyDef("6"), KeyDef("space", KeyType.SPACE)),
        listOf(KeyDef("*"), KeyDef("1"), KeyDef("2"), KeyDef("3"), KeyDef("⌫", KeyType.BACKSPACE)),
        listOf(KeyDef("/"), KeyDef("√"), KeyDef("("), KeyDef(")"), KeyDef("^")),
        listOf(
            KeyDef("ABC", KeyType.LETTERS, weight = 1.0f),
            KeyDef(",", weight = 0.8f),
            KeyDef("!?#", KeyType.SYMBOLS, weight = 1.0f),
            KeyDef("0", weight = 1.7f),
            KeyDef("=", weight = 0.9f),
            KeyDef(".", weight = 0.8f),
            KeyDef("↵", KeyType.ENTER, weight = 1.0f)
        )
    )

    /** Second symbols page (Gboard =\\<), MBoard MORE layer. */
    fun moreSymbols(): List<List<KeyDef>> = listOf(
        rowOf("~", "`", "±", "•", "√", "π", "÷", "×", "§", "∆"),
        rowOf("£", "¢", "€", "¥", "^", "°", "=", "≠", "…", "_"),
        listOf(KeyDef("1234", KeyType.NUMERIC, weight = BottomRowLogic.SYMBOLS_LEFT_WEIGHT)) +
            rowOf("{", "}", "©", "®", "✓", "\\", "|", "<", ">") +
            listOf(KeyDef("⌫", KeyType.BACKSPACE, weight = BottomRowLogic.SYMBOLS_BACKSPACE_WEIGHT)),
        listOf(
            KeyDef("ABC", KeyType.LETTERS, weight = 1.4f),
            KeyDef("😀", KeyType.EMOJI, weight = 0.9f),
            KeyDef(",", weight = 0.8f),
            KeyDef("🌐", KeyType.SWITCH_LANG, weight = 1.0f),
            KeyDef("space", KeyType.SPACE, weight = 3.2f),
            KeyDef(".", weight = 0.9f),
            KeyDef("⏎", KeyType.ENTER, weight = 1.4f)
        )
    )

    /**
     * Number pad copied from MBoard's Android layout arrangement
     * (eimg/mboard, MIT): operators down the left column, digits
     * 1-2-3 / 4-5-6 / 7-8-9, ကျပ် (hold Ks/MMK/$/฿), comma, equals,
     * then ÷ 00 (hold 000) 0 . ⌫, and a bottom row of
     * ABC/ကခဂ, !?#, 123/၁၂၃ digit switch, wide space, Enter.
     * [myanmarDigits] switches digit script; [myanmar] only changes
     * the letters/space labels. Digit keys are wider (1.55) than the
     * operator/end columns, as in MBoard.
     */
    fun numpad(myanmarDigits: Boolean, myanmar: Boolean = false): List<List<KeyDef>> {
        val d = if (myanmarDigits) listOf("၁","၂","၃","၄","၅","၆","၇","၈","၉","၀")
                else listOf("1","2","3","4","5","6","7","8","9","0")
        fun digit(label: String, hold: List<String> = emptyList()) =
            KeyDef(label, weight = 1.55f, hold = hold)
        fun row(operator: String, first: Int, end: KeyDef) = listOf(
            KeyDef(operator), digit(d[first]), digit(d[first + 1]),
            digit(d[first + 2]), end)
        val zero = d[9]
        return listOf(
            row("+", 0, KeyDef("ကျပ်", hold = listOf("Ks", "MMK", "$", "฿"))),
            row("-", 3, KeyDef(",")),
            row("×", 6, KeyDef("=")),
            listOf(KeyDef("÷"),
                digit(zero + zero, hold = listOf(zero + zero + zero)),
                digit(zero), digit("."),
                KeyDef("⌫", KeyType.BACKSPACE)),
            listOf(
                KeyDef(if (myanmar) "ကခဂ" else "ABC", KeyType.LETTERS, weight = 1.5f),
                KeyDef("!?#", KeyType.SYMBOLS, weight = 1.5f),
                KeyDef(if (myanmarDigits) "123" else "၁၂၃",
                    KeyType.NUMPAD_LANG, weight = 1.5f),
                KeyDef(if (myanmar) "မြန်မာ" else "English",
                    KeyType.SPACE, weight = 4f),
                KeyDef("⏎", KeyType.ENTER, weight = 1.8f)
            )
        )
    }

    /** Gboard bottom row: ?123 😀 , 🌐 [space] . ⏎ (Myanmar: ၊ / ။). */
    private fun bottomRow(myLabel: Boolean): List<KeyDef> = listOf(
        KeyDef(if (myLabel) "?၁၂၃" else "?123", KeyType.SYMBOLS, weight = 1.4f),
        KeyDef("😀", KeyType.EMOJI, weight = 0.9f),
        KeyDef(if (myLabel) "၊" else ",", weight = 0.8f, secondary = if (myLabel) "။" else null, hold = if (myLabel) listOf("။") else listOf(";", ":", "'")),
        KeyDef("🌐", KeyType.SWITCH_LANG, weight = 1.0f),
        KeyDef("space", KeyType.SPACE, weight = 3.2f),
        KeyDef(if (myLabel) "။" else ".", weight = 0.9f, secondary = if (myLabel) "၊" else null, hold = if (myLabel) listOf("၊") else listOf(",", "?", "!", ":", ";", "@", "#", "/", "&", "%", "+", "\"", "-", "'", "(", ")")),
        KeyDef("⏎", KeyType.ENTER, weight = 1.4f)
    )

    /** Long-press alternates, keyed by the base character. */
    val alternates: Map<String, List<String>> = mapOf(
        // Gboard-style: long-press top row for digits, home row for symbols.
        "q" to listOf("1"), "w" to listOf("2"), "r" to listOf("4"),
        "t" to listOf("5"), "p" to listOf("0"),
        "z" to listOf("{"), "x" to listOf("}"), "v" to listOf("["),
        "b" to listOf("]"), "m" to listOf("="),
        // MBoard hold choices: shifted char first (default), then stacked
        // compounds to slide to. Order follows MBoard KeyboardLegends.
        "ဈ" to listOf("ဍ", "ဍ္ဍ", "!"), "ဝ" to listOf("ွ", "ကျပ်"),
        "ဋ" to listOf("ဋ္ဌ", "ဋ္ဋ"), "ုံ" to listOf("င်္", "ိံ"),
        "ော" to listOf("ေါ", "ော်"), "ဪ" to listOf("ဩ"),
        "ရ" to listOf("ၒ"), "ဂ" to listOf("ၔ", "ဂ္ဂ", "ဂ္ဃ"),
        "ဟ" to listOf("ၐ", "ဟ္မ", "ဟ္ဝ"), "၏" to listOf("၏"),
        "ဆ" to listOf("ဍ", "ဍ္ဍ", "ဍ္ဎ"), "တ" to listOf("ဏ္ဍ", "တ္တ", "တ္ထ"),
        "န" to listOf("ဣ", "န္တ", "န္တွ", "န္ထ", "န္ဒ", "န္ဓ", "န္န"),
        "မ" to listOf("၎င်း", "မ္ပ", "မ္ဖ", "မ္ဗ", "မ္ဘ", "မ္မ"),
        "အ" to listOf("ဤ", "÷", "×"), "ပ" to listOf("၌", "ပ္ပ", "ပ္ဖ"),
        "က" to listOf("ဥ", "က္က", "က္ခ", "က္လ"),
        "င" to listOf("၍", "င်္", "င်္က", "င်္ခ", "င်္ဂ", "င်္ဃ"),
        "သ" to listOf("ဿ", "သ္တ", "သ္န", "သ္မ"),
        "စ" to listOf("ဏ", "စ္စ", "စ္ဆ", "ဏ္ဋ", "ဏ္ဌ", "ဏ္ဍ", "ဏ္ဏ"),
        "ေ" to listOf("ဗ", "ဗ္ဗ", "ဗ္ဘ"), "ျ" to listOf("ှ", "ျွ", "ျှ", "ွှ"),
        "ိ" to listOf("ီ", "ို", "ို့", "ိုး", "ိံ"), "်" to listOf("္", "က်", "င်", "စ်", "ည်", "တ်", "န်", "ပ်", "မ်", "ယ်"),
        "ါ" to listOf("ွ", "ါ်"), "့" to listOf("ံ", "င့်", "ည့်", "န့်", "မ့်"),
        "ြ" to listOf("ဲ", "ြွ", "ြှ"), "ု" to listOf("ဒ", "ဒ္ဒ", "ဒ္ဓ", "ဒ္မ"),
        "ူ" to listOf("ဓ"), "း" to listOf("ဏ္ဌ", "င်း", "ည်း", "ဉ်း", "န်း", "မ်း"),
        "ဖ" to listOf("ဇ", "ဇ္ဇ", "ဇ္ဈ"), "ထ" to listOf("ဌ", "[", "]"),
        "ခ" to listOf("ဃ", "{", "}"), "လ" to listOf("ဠ", "လ္လ", "က္လ"),
        "ဘ" to listOf("ဎ"), "ည" to listOf("ဉ", "ဉ္စ", "ဉ္ဆ", "ဉ္ဇ", "ဉ္ဈ"),
        "ာ" to listOf("ဦ", ",", "."), "ယ" to listOf("ဧ", "/", "?"),
        "a" to listOf("à", "á", "â", "ä", "æ", "ã", "å", "ā", "ǎ", "ă", "ą"),
        "e" to listOf("é", "ē", "ê", "ë", "è", "ě", "ẽ", "ė", "ę"),
        "i" to listOf("ì", "í", "î", "ï", "ǐ", "ĩ", "ī", "ı", "į"),
        "o" to listOf("ò", "ó", "ô", "ö", "ǒ", "œ", "ø", "õ", "ō", "ő"),
        "u" to listOf("ù", "ú", "û", "ü", "ǔ", "ũ", "ū", "ű", "ů", "ų"),
        "c" to listOf("ç", "ć", "č", "ċ"),
        "n" to listOf("ñ", "ń", "ņ", "ň"),
        "s" to listOf("ß", "ş", "ș", "ś", "š"),
        "y" to listOf("ý", "ŷ", "ÿ"),
        "d" to listOf("ď", "ð"), "g" to listOf("ğ", "ġ"),
        "h" to listOf("ħ"), "k" to listOf("ķ"), "l" to listOf("ł", "ľ", "ļ"),
        "r" to listOf("ř"), "t" to listOf("ț", "ť", "þ"),
        "w" to listOf("ŵ"), "z" to listOf("ź", "ž", "ż"),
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
        "©" to listOf("®", "™"),
        "'" to listOf("‘", "’", "`"),
        "\"" to listOf("“", "”", "«", "»"),
        // Myanmar digits on long-press of Latin digits and vice versa.
        "4" to listOf("၄"), "5" to listOf("၅"), "6" to listOf("၆"),
        "7" to listOf("၇"), "8" to listOf("၈"), "9" to listOf("၉"),
        "00" to listOf("000"),
        "ကျပ်" to listOf("Ks", "MMK", "$", "฿")
    )
}

/** Offline kaomoji / text stickers (no network source needed). */
object KaomojiData {
    val items: List<String> = listOf(
        "(^_^)", "(^o^)", "(>_<)", "(T_T)", "(-_-)", "(o_o)", "(^_~)", "(¬_¬)",
        "¯\\_(ツ)_/¯", "(╯°□°)╯︵ ┻━┻", "┬─┬ ノ( ゜-゜ノ)", "(ง'̀-'́)ง",
        "(•_•)", "(•_•)>⌐■-■", "(⌐■_■)", "ʕ•ᴥ•ʔ", "(=^･ω･^=)", "ฅ^•ﻌ•^ฅ",
        "(づ｡◕‿‿◕｡)づ", "(ﾉ◕ヮ◕)ﾉ*:･ﾟ✧", "✧･ﾟ: *✧･ﾟ:*", "( ˘ ³˘)♥",
        "(づ￣ ³￣)づ", "♥‿♥", "(｡♥‿♥｡)", "(╥﹏╥)", "(ಥ﹏ಥ)", "(≧▽≦)",
        "(⌒‿⌒)", "(＾▽＾)", "(─‿─)", "(◕‿◕)", "(¬‿¬)", "(•‿•)",
        "ᕦ(ò_óˇ)ᕤ", "ᕙ(⇀‸↼‶)ᕗ", "(ง ื▿ ื)ว", "♪┏(・o･)┛♪", "♬♪♫",
        "(☞ﾟヮﾟ)☞", "☜(ﾟヮﾟ☜)", "(☞ຈل͜ຈ)☞", "ლ(ಠ益ಠლ)", "(ノಠ益ಠ)ノ",
        "ಠ_ಠ", "(¬_¬)", "(ಠ_ಠ)", "(•_•)", "٩(◕‿◕)۶", "ヽ(•‿•)ノ"
    )
}
