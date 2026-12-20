package com.han.linka

/**
 * Plain-JVM tests for TypingTokenLogic with simulated keystroke
 * sequences (Han, v1.90: typing numbers must change the toolbar
 * exactly like typing text). Run:
 *   kotlinc app/src/main/java/com/han/linka/TypingTokenLogic.kt \
 *           tests/TypingTokenLogicTest.kt -include-runtime -d /tmp/t.jar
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

/** Toolbar tools hidden while typing [before] on the normal board. */
private fun hidden(
    before: String,
    panelKeyboard: Boolean = true,
    pcMode: Boolean = false,
    fieldLogin: Boolean = false,
    voiceActive: Boolean = false,
    suggestionsEnabled: Boolean = true,
    captureActive: Boolean = false,
    hasSelection: Boolean = false
): Boolean = TypingTokenLogic.toolsHidden(
    before, panelKeyboard, pcMode, fieldLogin, voiceActive,
    suggestionsEnabled, captureActive, hasSelection)

fun main() {
    // ---- simulated keystroke sequences: every keystroke after the
    // first character must keep the toolbar in typing state, for
    // numbers exactly as for text (the v1.89 bug: digits never hid).
    fun sequence(name: String, typed: String, fromIndex: Int = 0) {
        for (i in fromIndex until typed.length) {
            val before = typed.substring(0, i + 1)
            check("$name keystroke '${typed[i]}' (\"$before\") hides tools",
                hidden(before))
        }
    }
    sequence("text", "hello")
    sequence("latin digits", "12345")
    sequence("myanmar digits", "၁၂၃၄၅")
    sequence("decimal", "12.5")
    sequence("thousands", "1,000,000")
    sequence("time", "12:30")
    sequence("date", "2026-12-20")
    sequence("phone", "+97455551234", fromIndex = 1)
    sequence("mixed letters-then-digits", "abc123")
    sequence("mixed digits-then-letters", "123abc")
    sequence("calculator", "12+3=")
    sequence("percent", "50%")
    sequence("myanmar word+digits", "ကျပ်၅၀၀")
    sequence("username underscore", "han_123")
    sequence("amount in sentence", "price 2500", fromIndex = 6)
    sequence("myanmar sentence amount", "ဈေး ၅၀၀၀", fromIndex = 4)

    // ---- token extraction
    fun token(before: String) = TypingTokenLogic.currentToken(before)
    check("token digits", token("call 123") == "123")
    check("token myanmar digits", token("၁၂၃") == "၁၂၃")
    check("token decimal", token("12.5") == "12.5")
    check("token trailing dot mid-number", token("12.") == "12.")
    check("token trailing plus mid-expression", token("12+") == "12+")
    check("token phone plus", token("call +974") == "+974")
    check("token negative", token("temp -5") == "-5")
    check("token subtraction stays whole", token("3-5") == "3-5")
    check("token mixed", token("abc123") == "abc123")
    check("token percent", token("50%") == "50%")
    check("token equals", token("12+3=") == "12+3=")
    check("token empty at start", token("") == "")
    check("token empty after space", token("hello ") == "")
    check("token empty after number+space", token("123 ") == "")
    check("token empty after word period", token("hello.") == "")
    check("token empty after word comma", token("hello,") == "")
    check("token empty after myanmar full stop", token("ဟုတ်ကဲ့။") == "")
    check("token empty after myanmar comma", token("ဟုတ်ကဲ့၊") == "")
    check("token empty for lone plus", token("+") == "")
    check("token empty for lone dot", token(".") == "")
    check("token empty after emoji", token("hi 😀") == "")

    // ---- toolbar returns when the token ends / gates apply
    check("tools back after space (text)", !hidden("hello "))
    check("tools back after space (number)", !hidden("123 "))
    check("tools back after delete to empty", !hidden(""))
    check("tools back after period", !hidden("hello."))
    check("tools stay on panel", !hidden("123", panelKeyboard = false))
    check("tools stay in PC mode", !hidden("123", pcMode = true))
    check("tools stay on login field", !hidden("1234", fieldLogin = true))
    check("tools stay while voice", !hidden("123", voiceActive = true))
    check("tools stay suggestions off",
        !hidden("123", suggestionsEnabled = false))
    check("tools stay capture mode", !hidden("123", captureActive = true))
    check("tools stay with selection", !hidden("123", hasSelection = true))
    check("text still hides (regression)", hidden("hel"))
    check("myanmar text still hides (regression)", hidden("ကျေး"))

    // ---- currentWord unchanged: dictionary/learning stay letters-only
    fun word(before: String) = TypingTokenLogic.currentWord(before)
    check("word letters", word("hello") == "hello")
    check("word apostrophe", word("don't") == "don't")
    check("word empty for digits", word("123") == "")
    check("word empty for myanmar digits", word("၁၂၃") == "")
    check("word empty letters-then-digits", word("abc123") == "")
    check("word tail digits-then-letters", word("123abc") == "abc")
    check("word empty after full stop", word("ဟုတ်ကဲ့။") == "")

    // ---- verbatim strip slot for numbers, dictionary for words
    fun verbatim(before: String) = TypingTokenLogic.verbatimToken(before)
    check("verbatim digits", verbatim("123") == "123")
    check("verbatim myanmar digits", verbatim("၁၂၃") == "၁၂၃")
    check("verbatim decimal", verbatim("12.5") == "12.5")
    check("verbatim mixed", verbatim("abc123") == "abc123")
    check("verbatim phone", verbatim("+9745555") == "+9745555")
    check("no verbatim for word", verbatim("hello") == null)
    check("no verbatim digits-then-letters", verbatim("123abc") == null)
    check("no verbatim empty", verbatim("") == null)
    check("no verbatim after space", verbatim("123 ") == null)

    // ---- numbers are never autocorrected / learned / expanded
    check("word action allowed plain word",
        TypingTokenLogic.wordActionAllowed("hello"))
    check("word action blocked digits",
        !TypingTokenLogic.wordActionAllowed("12345"))
    check("word action blocked mixed tail",
        !TypingTokenLogic.wordActionAllowed("123abc"))
    check("word action blocked phone",
        !TypingTokenLogic.wordActionAllowed("+97455551234"))
    check("word action blocked empty",
        !TypingTokenLogic.wordActionAllowed(""))

    println()
    println("$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
