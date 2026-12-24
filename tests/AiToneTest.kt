package com.han.linka

import java.io.File

/**
 * Plain-JVM tests for the AI Rewrite tones (v1.96: Gen Z slang +
 * Flirty + Social post added, 23 -> 26 tones). AiClient itself needs org.json /
 * Prefs (Android), so this checks the tone table + wiring in source:
 * ids unique, labels present for every tone, instructions carry
 * the style + guardrails, promptFor uses the selected tone, and the
 * panel renders every tone from AiClient.tones.
 * Run from the repo root:
 *   kotlinc tests/AiToneTest.kt -include-runtime -d /tmp/t.jar
 *   java -jar /tmp/t.jar
 */
private var failures = 0
private var checks = 0

private fun check(name: String, cond: Boolean) {
    checks++
    if (cond) println("PASS  $name")
    else { failures++; println("FAIL  $name") }
}

fun main() {
    val ai = File("app/src/main/java/com/han/linka/AiClient.kt").readText()
    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    val readme = File("README.md").readText()

    // Tone table entries: Tone("id", "Label", ...)
    val entries = Regex("""Tone\("([a-z_]+)",\s*"([^"]+)"""")
        .findAll(ai).map { it.groupValues[1] to it.groupValues[2] }.toList()
    val ids = entries.map { it.first }
    val labels = entries.map { it.second }

    check("26 tones total", entries.size == 26)
    check("tone ids unique", ids.toSet().size == ids.size)
    check("tone labels unique", labels.toSet().size == labels.size)
    check("genz tone present", "genz" in ids)
    check("flirty tone present", "flirty" in ids)
    check("Gen Z slang label (text chip)", "Gen Z slang" in labels)
    check("Flirty label (text chip)", "Flirty" in labels)
    // The tone set also includes Professional, Casual, Polite, Funny, and Social post.
    for (id in listOf("professional", "casual", "polite", "funny",
                      "social_post"))
        check("$id tone present", id in ids)
    for (label in listOf("Professional", "Casual", "Polite", "Funny",
                         "Social post"))
        check("$label label (text chip)", label in labels)

    // Placement: genz near casual, flirty near romantic (chip order).
    check("genz right after casual",
        ids.indexOf("genz") == ids.indexOf("casual") + 1)
    check("flirty right after romantic",
        ids.indexOf("flirty") == ids.indexOf("romantic") + 1)
    check("Myanmar tones still last",
        ids.takeLast(3) == listOf("my_formal", "my_literary", "my_casual"))

    // Instructions: style words + guardrails.
    check("genz instruction mentions slang",
        ai.contains("Gen Z slang style"))
    check("genz instruction keeps meaning clear",
        ai.contains("keeping the") && ai.contains("meaning clear"))
    check("genz instruction not overdone",
        ai.contains("not overdoing the slang"))
    check("flirty instruction playful/teasing",
        ai.contains("playful, flirty, charming tone with light teasing"))
    check("flirty instruction tasteful guardrail",
        ai.contains("keeping it tasteful and never explicit"))
    check("social post instruction social media",
        ai.contains("engaging social media post"))
    check("social post instruction hashtags",
        ai.contains("fitting hashtags"))

    // Wiring: selection persisted, prompt uses it, panel renders all.
    check("toneById falls back to first tone",
        ai.contains("tones.firstOrNull { it.id == id } ?: tones[0]"))
    check("rewrite prompt uses selected tone instruction",
        ai.contains("toneById(toneId).instruction"))
    check("panel iterates AiClient.tones",
        svc.contains("for (tone in AiClient.tones)"))
    check("tone chips show text label", svc.contains("text = tone.label"))
    check("README says 26 tones", readme.contains("**26 tones**"))

    println("\n$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
