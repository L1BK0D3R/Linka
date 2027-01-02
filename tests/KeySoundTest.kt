package com.han.linka

import java.io.File
import kotlin.math.abs

private var failures = 0
private fun check(name: String, cond: Boolean) {
    if (!cond) { failures++; println("FAIL: $name") }
}

fun main() {
    // The six packs Han picked, in picker order.
    check("18 packs", KeySoundLogic.PACKS.map { it.label } == listOf(
        "Default", "Mechanical", "Typewriter",
        "Bubble pop", "Wood tap", "Soft thock",
        "iPhone", "Gboard", "Samsung", "MX Blue", "MX Brown",
        "MX Red", "Topre", "Alps", "Membrane", "Laptop",
        "Creamy", "Pebble"))
    check("ids unique",
        KeySoundLogic.PACKS.map { it.id }.toSet().size == 18)
    check("fromId roundtrip", KeySoundLogic.PACKS.all {
        KeySoundLogic.fromId(it.id) == it })
    check("fromId fallback",
        KeySoundLogic.fromId(null) == KeySoundLogic.Pack.DEFAULT &&
            KeySoundLogic.fromId("nope") == KeySoundLogic.Pack.DEFAULT)

    // Synthesis: bounded, audible, deterministic, distinct, and
    // ending at silence (no click artefact).
    val hashes = mutableSetOf<Int>()
    for (pack in KeySoundLogic.PACKS) {
        for (voice in KeySoundLogic.Voice.values()) {
            val s = KeySoundLogic.samples(pack, voice)
            check("$pack/$voice length",
                s.size in 1500..5000)
            check("$pack/$voice bounded",
                s.all { it in -1.0..1.0 })
            val peak = s.maxOf { abs(it) }
            check("$pack/$voice audible not clipping",
                peak in 0.5..0.93)
            check("$pack/$voice ends silent", abs(s.last()) < 0.01)
            check("$pack/$voice deterministic",
                s.contentEquals(KeySoundLogic.samples(pack, voice)))
            if (voice == KeySoundLogic.Voice.KEY) {
                hashes.add(s.contentHashCode())
            }
        }
    }
    check("packs sound different", hashes.size == 18)
    check("function softer than key",
        KeySoundLogic.samples(
            KeySoundLogic.Pack.MECHANICAL,
            KeySoundLogic.Voice.FUNCTION).maxOf { abs(it) } <
            KeySoundLogic.samples(
                KeySoundLogic.Pack.MECHANICAL,
                KeySoundLogic.Voice.KEY).maxOf { abs(it) })

    // Backup: pack travels, unknown id sanitised to default.
    check("backup allowlist",
        BackupLogic.SETTINGS_ALLOWLIST["key_sound_pack"] == 's')
    check("backup keeps pack",
        BackupLogic.filterSettings(
            mapOf("key_sound_pack" to "thock"))["key_sound_pack"] == "thock")
    check("backup sanitises pack",
        BackupLogic.filterSettings(
            mapOf("key_sound_pack" to "evil"))["key_sound_pack"] == "default")

    // Wiring: picker + preview, pref, keyboard feedback.
    val settings = File(
        "app/src/main/java/com/han/linka/SettingsActivity.kt").readText()
    check("picker", settings.contains("KeySoundLogic.PACKS.chunked(3)") &&
        settings.contains("prefs.keySoundPack = id"))
    check("preview on tap",
        settings.contains("Tap a sound to hear it"))
    val prefs = File(
        "app/src/main/java/com/han/linka/Prefs.kt").readText()
    check("pref", prefs.contains("\"key_sound_pack\""))
    val service = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    check("keyboard uses pack",
        service.contains("KeySoundLogic.fromId(prefs.keySoundPack)"))
    val tools = File(
        "app/src/main/java/com/han/linka/Tools.kt").readText()
    check("pool reloads on pack change",
        tools.contains("loadedPack != pack"))
    check("version 2.68", File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.68\""))

    if (failures > 0) {
        println("KeySoundTest: $failures FAILURES")
        kotlin.system.exitProcess(1)
    }
    println("KeySoundTest PASS")
}
