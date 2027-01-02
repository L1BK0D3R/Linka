package com.han.linka

import java.io.File
import java.util.zip.ZipFile
import kotlin.random.Random

private var failures = 0
private fun check(name: String, cond: Boolean) {
    if (!cond) { failures++; println("FAIL: $name") }
}

fun main() {
    // The 26 Monkeytype packs (v2.69), in picker order. The
    // synthesised packs (v2.55-v2.68) are gone.
    check("26 packs", KeySoundLogic.PACKS.map { it.label } == listOf(
        "Click", "NK Creams", "Akko Lavenders",
        "CherryMX Blue ABS", "CherryMX Blue PBT",
        "CherryMX Brown PBT", "CherryMX Black ABS",
        "CherryMX Black PBT", "Kalih Box White", "Razer Green",
        "Tealios V2", "Typewriter", "Rubber Keys", "Trust GXT",
        "Pop", "Beep", "Osu", "Hitmarker", "Fist Fight", "Fart",
        "Fart Reverb", "Error: Damage", "Error: Triangle",
        "Error: Square", "Error: Missed Punch", "Time Warning"))
    check("ids unique",
        KeySoundLogic.PACKS.map { it.id }.toSet().size == 26)
    check("fromId roundtrip", KeySoundLogic.PACKS.all {
        KeySoundLogic.fromId(it.id) == it })
    check("fromId fallback",
        KeySoundLogic.fromId(null) == KeySoundLogic.Pack.CLICK &&
            KeySoundLogic.fromId("nope") == KeySoundLogic.Pack.CLICK)
    // Removed synthesised ids map to the closest recording.
    check("legacy ids map",
        KeySoundLogic.fromId("mechanical") ==
            KeySoundLogic.Pack.CHERRYMX_BLUE_ABS &&
            KeySoundLogic.fromId("thock") ==
                KeySoundLogic.Pack.NK_CREAMS &&
            KeySoundLogic.fromId("bubble") == KeySoundLogic.Pack.POP &&
            KeySoundLogic.fromId("typewriter") ==
                KeySoundLogic.Pack.TYPEWRITER)

    // Every pack archive is bundled, and its press/release WAV
    // counts match the enum (extraction order relies on names).
    var totalPress = 0
    var totalRelease = 0
    for (pack in KeySoundLogic.PACKS) {
        val file = File("app/src/main/assets/" +
            KeySoundLogic.assetPath(pack))
        check("$pack bundled", file.exists() && file.length() > 0)
        if (!file.exists()) continue
        ZipFile(file).use { zip ->
            val names = zip.entries().toList().map { it.name }
            val press = names.count {
                it.endsWith(".wav") && !it.endsWith("-up.wav") }
            val release = names.count { it.endsWith("-up.wav") }
            check("$pack press count", press == pack.pressCount)
            check("$pack release count",
                release == pack.releaseCount)
            check("$pack manifest", "pack.json" in names)
        }
        totalPress += pack.pressCount
        totalRelease += pack.releaseCount
    }
    check("145 recordings", totalPress == 145)
    check("102 release variants", totalRelease == 102)

    // Random variant pick: in range, never repeats the previous.
    val random = Random(42)
    for (count in listOf(2, 3, 6, 10)) {
        var last = -1
        var ok = true
        repeat(500) {
            val next = KeySoundLogic.pickIndex(count, last, random)
            if (next !in 0 until count || next == last) ok = false
            last = next
        }
        check("pickIndex count=$count", ok)
    }
    check("pickIndex single",
        KeySoundLogic.pickIndex(1, 0, random) == 0)

    // GPL attribution ships with the recordings.
    val notice = File(
        "app/src/main/assets/keysounds/NOTICE.txt").readText()
    check("notice monkeytype gpl",
        notice.contains("monkeytypegame/monkeytype") &&
            notice.contains("GPL-3.0-or-later"))
    check("gpl licence text",
        File("licenses/GPL-3.0.txt").readText()
            .contains("GNU GENERAL PUBLIC LICENSE"))

    // Backup: pack travels, legacy id maps, unknown -> Click.
    check("backup allowlist",
        BackupLogic.SETTINGS_ALLOWLIST["key_sound_pack"] == 's')
    check("backup keeps pack",
        BackupLogic.filterSettings(
            mapOf("key_sound_pack" to "nk-creams"))["key_sound_pack"] ==
            "nk-creams")
    check("backup maps legacy pack",
        BackupLogic.filterSettings(
            mapOf("key_sound_pack" to "thock"))["key_sound_pack"] ==
            "nk-creams")
    check("backup sanitises pack",
        BackupLogic.filterSettings(
            mapOf("key_sound_pack" to "evil"))["key_sound_pack"] ==
            "click")

    // Wiring: picker + preview, pref, keyboard press/release.
    val settings = File(
        "app/src/main/java/com/han/linka/SettingsActivity.kt").readText()
    check("picker", settings.contains("KeySoundLogic.PACKS.chunked(3)") &&
        settings.contains("prefs.keySoundPack = id"))
    check("preview on tap",
        settings.contains("Tap a sound to hear it") &&
            settings.contains("ClickSound.preview"))
    val prefs = File(
        "app/src/main/java/com/han/linka/Prefs.kt").readText()
    check("pref", prefs.contains("\"key_sound_pack\""))
    val service = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt")
        .readText()
    check("keyboard uses pack",
        service.contains("KeySoundLogic.fromId(prefs.keySoundPack)"))
    check("release on finger lift",
        service.contains("releaseFeedback()") &&
            service.contains("ClickSound.playRelease"))
    val tools = File(
        "app/src/main/java/com/han/linka/Tools.kt").readText()
    check("pool reloads on pack change",
        tools.contains("loadedPack != pack"))
    check("random variant, no repeat",
        tools.contains("KeySoundLogic.pickIndex"))
    check("no synthesis left",
        !File("app/src/main/java/com/han/linka/KeySoundLogic.kt")
            .readText().contains("fun samples") &&
            !tools.contains("writeWav"))
    check("version 2.74", File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.74\""))

    if (failures > 0) {
        println("KeySoundTest: $failures FAILURES")
        kotlin.system.exitProcess(1)
    }
    println("KeySoundTest PASS")
}
