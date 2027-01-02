package com.han.linka

import kotlin.random.Random

/**
 * Key-sound packs (v2.69): Monkeytype's real key recordings,
 * replacing the synthesised packs (v2.55-v2.68, removed).
 *
 * Each pack is bundled as assets/keysounds/<id>.wmsoundpack (a zip
 * of mono WAVs: sounds/N.wav press variants, sounds/N-up.wav
 * key-release variants where the switch recording has a return).
 * One variant is picked at random per press, never repeating the
 * previous one — the randomisation is what makes it sound like a
 * keyboard instead of a loop, the way Monkeytype plays them.
 *
 * The recordings come from monkeytypegame/monkeytype
 * (frontend/static/sounds, commit d7eb4b76f3b3), packaged by
 * wasi-master/wmkeyboard-monkeytype-sounds (trimmed, downmixed to
 * mono, levelled per set, switch sets cut into press/release).
 * Monkeytype is GPL-3.0; the recordings are redistributed under
 * GPL-3.0-or-later — see assets/keysounds/NOTICE.txt and
 * licenses/GPL-3.0.txt.
 */
object KeySoundLogic {
    enum class Pack(
        val id: String, val label: String,
        val pressCount: Int, val releaseCount: Int
    ) {
        CLICK("click", "Click", 3, 0),
        NK_CREAMS("nk-creams", "NK Creams", 6, 6),
        AKKO_LAVENDERS("akko-lavenders", "Akko Lavenders", 10, 10),
        CHERRYMX_BLUE_ABS("cherrymx-blue-abs", "CherryMX Blue ABS", 10, 10),
        CHERRYMX_BLUE_PBT("cherrymx-blue-pbt", "CherryMX Blue PBT", 9, 9),
        CHERRYMX_BROWN_PBT("cherrymx-brown-pbt", "CherryMX Brown PBT", 9, 9),
        CHERRYMX_BLACK_ABS("cherrymx-black-abs", "CherryMX Black ABS", 9, 9),
        CHERRYMX_BLACK_PBT("cherrymx-black-pbt", "CherryMX Black PBT", 10, 10),
        KALIH_BOX_WHITE("kalih-box-white", "Kalih Box White", 10, 10),
        RAZER_GREEN("razer-green", "Razer Green", 9, 9),
        TEALIOS_V2("tealios-v2", "Tealios V2", 7, 7),
        TYPEWRITER("typewriter", "Typewriter", 6, 6),
        RUBBER_KEYS("rubber-keys", "Rubber Keys", 5, 0),
        TRUST_GXT("trust-gxt", "Trust GXT", 7, 7),
        POP("pop", "Pop", 3, 0),
        BEEP("beep", "Beep", 3, 0),
        OSU("osu", "Osu", 3, 0),
        HITMARKER("hitmarker", "Hitmarker", 3, 0),
        FIST_FIGHT("fist-fight", "Fist Fight", 8, 0),
        FART("fart", "Fart", 8, 0),
        FART_REVERB("fart-reverb", "Fart Reverb", 1, 0),
        ERROR_DAMAGE("error-damage", "Error: Damage", 1, 0),
        ERROR_TRIANGLE("error-triangle", "Error: Triangle", 1, 0),
        ERROR_SQUARE("error-square", "Error: Square", 1, 0),
        ERROR_MISSED_PUNCH("error-missed-punch", "Error: Missed Punch", 2, 0),
        TIME_WARNING("time-warning", "Time Warning", 1, 0)
    }

    val PACKS: List<Pack> = Pack.values().toList()

    val DEFAULT: Pack = Pack.CLICK

    /** Bundled pack archive for [pack] in the app assets. */
    fun assetPath(pack: Pack): String = "keysounds/${pack.id}.wmsoundpack"

    /**
     * Resolve a stored/backup pack id. Ids from the removed
     * synthesised packs (v2.55-v2.68) map to the closest recording
     * so an existing choice does not silently reset to Click.
     */
    fun fromId(id: String?): Pack {
        PACKS.firstOrNull { it.id == id }?.let { return it }
        return when (id) {
            "mechanical", "mx_blue", "alps" -> Pack.CHERRYMX_BLUE_ABS
            "mx_brown" -> Pack.CHERRYMX_BROWN_PBT
            "mx_red", "membrane", "laptop", "iphone", "gboard",
            "samsung" -> Pack.RUBBER_KEYS
            "topre", "thock", "creamy", "pebble", "wood" ->
                Pack.NK_CREAMS
            "bubble" -> Pack.POP
            else -> DEFAULT
        }
    }

    /**
     * Random variant index in 0 until [count], never [last] again
     * when there is a choice (Monkeytype draws uniformly and can
     * repeat; a repeat is the one thing variants exist to avoid).
     */
    fun pickIndex(count: Int, last: Int, random: Random): Int {
        if (count <= 1) return 0
        var next = random.nextInt(count - 1)
        if (next >= last) next++
        return next.coerceIn(0, count - 1)
    }
}
