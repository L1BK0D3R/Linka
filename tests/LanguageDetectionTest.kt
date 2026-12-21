package com.han.linka

import com.han.linka.LanguageDetection.Script

/** Plain-JVM tests for LanguageDetection + its contract with
 *  TypingTokenLogic token boundaries. Run via tests/run-tests.sh. */
private var failures = 0
private var checks = 0

private fun check(name: String, cond: Boolean) {
    checks++
    if (cond) println("PASS  $name")
    else { failures++; println("FAIL  $name") }
}

private fun script(name: String, text: String, want: Script) =
    check("$name -> $want", LanguageDetection.detect(text).script == want)

fun main() {
    // Pure Myanmar (combining marks must not dilute confidence).
    script("mingalaba", "မင်္ဂလာပါ", Script.MYANMAR)
    script("kyezu", "ကျေးဇူး", Script.MYANMAR)
    script("aloke", "အလုပ်", Script.MYANMAR)
    check("myanmar pure confidence 1.0",
        LanguageDetection.detect("မင်္ဂလာပါ").let {
            it.isPureMyanmar && it.confidence == 1.0 && it.isLearnable
        })
    // Pure Latin, incl. accented Latin and apostrophe.
    script("hello", "hello", Script.LATIN)
    script("thank", "thank", Script.LATIN)
    script("cafe", "café", Script.LATIN)
    script("dont", "don't", Script.LATIN)
    check("latin pure flags",
        LanguageDetection.detect("hello").let {
            it.isPureLatin && it.confidence == 1.0 && it.isLearnable
        })

    // Mixed: meaningful letters from both scripts, any ratio.
    script("hello+mingala", "helloမင်္ဂလာ", Script.MIXED)
    script("ABC+ka", "ABCက", Script.MIXED)
    script("ka+ABC", "ကABC", Script.MIXED)
    script("one latin in myanmar", "မင်္ဂလာa", Script.MIXED)
    val mixed = LanguageDetection.detect("helloမင်္ဂလာ")
    check("mixed not pure/learnable, confidence < 1",
        !mixed.isPureLatin && !mixed.isPureMyanmar &&
            !mixed.isLearnable && mixed.confidence < 1.0 &&
            mixed.latinLetters == 5 && mixed.myanmarLetters > 0)

    // Neutral: empty, digits (Latin + Myanmar), punctuation, marks.
    script("empty", "", Script.NEUTRAL)
    script("digits", "12345", Script.NEUTRAL)
    script("decimal", "12.5", Script.NEUTRAL)
    script("myanmar digits", "၁၂၃", Script.NEUTRAL)
    script("punctuation", ".,!?။၊", Script.NEUTRAL)
    script("spaces", "   ", Script.NEUTRAL)
    script("lone combining mark", "်", Script.NEUTRAL)
    check("neutral confidence 0",
        LanguageDetection.detect("123").confidence == 0.0)

    // Neutral characters never flip a pure token.
    script("latin+digits", "abc123", Script.LATIN)
    script("digits+latin", "123abc", Script.LATIN)
    script("myanmar+digits", "မင်္ဂလာ123", Script.MYANMAR)
    script("latin+myanmar mark", "hello်", Script.LATIN)
    script("myanmar+latin mark", "ကျေး́", Script.MYANMAR)
    script("latin+punct", "hello!", Script.LATIN)

    // Other script alone: verbatim/neutral; with Latin: mixed.
    script("chinese alone", "你好", Script.NEUTRAL)
    script("latin+chinese", "hello你", Script.MIXED)

    // Token boundaries: spaces/punctuation split, detector sees the
    // current word only — switching languages mid-sentence works.
    fun currentScript(before: String) =
        LanguageDetection.detect(TypingTokenLogic.currentWord(before)).script
    check("Hello mingalaba: current MYANMAR",
        currentScript("Hello မင်္ဂလာပါ") == Script.MYANMAR)
    check("kyezu thank you: current LATIN",
        currentScript("ကျေးဇူး thank you") == Script.LATIN)
    check("I am aloke: current MYANMAR",
        currentScript("I am အလုပ်") == Script.MYANMAR)
    check("mingala hello123: word empty (digit token, verbatim path)",
        TypingTokenLogic.currentWord("မင်္ဂလာ hello123").isEmpty() &&
            TypingTokenLogic.verbatimToken("မင်္ဂလာ hello123") == "hello123")
    check("hello+mingala one mixed word",
        currentScript("helloမင်္ဂလာ") == Script.MIXED)
    check("123abc autocorrect blocked by digit token",
        !TypingTokenLogic.wordActionAllowed("123abc"))
    check("abc123 autocorrect blocked by digit token",
        !TypingTokenLogic.wordActionAllowed("abc123"))
    check("pure latin word action allowed",
        TypingTokenLogic.wordActionAllowed("hello") &&
            LanguageDetection.detect("hello").isPureLatin)
    check("mixed word action gated by detector",
        TypingTokenLogic.wordActionAllowed("helloမင်္ဂလာ") &&
            !LanguageDetection.detect("helloမင်္ဂလာ").isPureLatin)

    println("LanguageDetectionTest: $checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
