package com.han.linka

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * Key-sound packs (v2.55). Every sound is synthesised here from
 * sine/noise maths — no recorded samples, so there is no licence
 * to track and nothing extra in the APK. Pure logic: Tools.kt
 * turns [samples] into a WAV for SoundPool.
 */
object KeySoundLogic {
    enum class Pack(val id: String, val label: String) {
        DEFAULT("default", "Default"),
        MECHANICAL("mechanical", "Mechanical"),
        TYPEWRITER("typewriter", "Typewriter"),
        BUBBLE("bubble", "Bubble pop"),
        WOOD("wood", "Wood tap"),
        THOCK("thock", "Soft thock"),
        // v2.67: many more varieties (all synthesised approximations,
        // no recorded samples). Han disliked only having six.
        IPHONE("iphone", "iPhone"),
        GBOARD("gboard", "Gboard"),
        SAMSUNG("samsung", "Samsung"),
        MX_BLUE("mx_blue", "MX Blue"),
        MX_BROWN("mx_brown", "MX Brown"),
        MX_RED("mx_red", "MX Red"),
        TOPRE("topre", "Topre"),
        ALPS("alps", "Alps"),
        MEMBRANE("membrane", "Membrane"),
        LAPTOP("laptop", "Laptop"),
        CREAMY("creamy", "Creamy"),
        PEBBLE("pebble", "Pebble")
    }

    /** Key family voicing: backspace lower, function softer. */
    enum class Voice { KEY, BACKSPACE, FUNCTION }

    val PACKS: List<Pack> = Pack.values().toList()

    fun fromId(id: String?): Pack =
        PACKS.firstOrNull { it.id == id } ?: Pack.DEFAULT

    const val SAMPLE_RATE = 44100

    /**
     * Mono samples in -1..1 for one key press. Deterministic (the
     * noise is a seeded LCG), peak-normalised below clipping, and
     * faded at both ends so there is no click artefact.
     */
    fun samples(pack: Pack, voice: Voice): DoubleArray {
        val pitch = when (voice) {
            Voice.KEY -> 1.0
            Voice.BACKSPACE -> 0.72
            Voice.FUNCTION -> 0.88
        }
        val gain = when (voice) {
            Voice.KEY -> 0.92
            Voice.BACKSPACE -> 0.88
            Voice.FUNCTION -> 0.62
        }
        val durationMs = when (pack) {
            Pack.DEFAULT -> 45
            Pack.MECHANICAL -> 75
            Pack.TYPEWRITER -> 95
            Pack.BUBBLE -> 85
            Pack.WOOD -> 70
            Pack.THOCK -> 95
            Pack.IPHONE -> 40
            Pack.GBOARD -> 50
            Pack.SAMSUNG -> 55
            Pack.MX_BLUE -> 85
            Pack.MX_BROWN -> 70
            Pack.MX_RED -> 65
            Pack.TOPRE -> 90
            Pack.ALPS -> 80
            Pack.MEMBRANE -> 75
            Pack.LAPTOP -> 55
            Pack.CREAMY -> 95
            Pack.PEBBLE -> 80
        }
        val frames = SAMPLE_RATE * durationMs / 1000
        val out = DoubleArray(frames)
        var seed = 0x2545F491L + pack.ordinal * 7919L + voice.ordinal * 104729L
        fun noise(): Double {
            seed = seed * 6364136223846793005L + 1442695040888963407L
            return ((seed ushr 33) and 0xFFFF).toDouble() / 32768.0 - 1.0
        }
        var phase = 0.0
        for (i in 0 until frames) {
            val t = i.toDouble() / SAMPLE_RATE
            val n = noise()
            val v = when (pack) {
                Pack.DEFAULT -> {
                    val hz = 1800.0 * pitch
                    (sin(2.0 * PI * hz * t) * 0.7 +
                        sin(2.0 * PI * (hz / 2) * t) * 0.3) * exp(-t * 140.0)
                }
                Pack.MECHANICAL -> {
                    // Switch click: sharp noise transient, plastic
                    // resonance, then a softer bottom-out clack.
                    val clack = if (t > 0.018) {
                        n * 0.45 * exp(-(t - 0.018) * 260.0)
                    } else 0.0
                    n * 0.85 * exp(-t * 420.0) +
                        sin(2.0 * PI * 2350.0 * pitch * t) * 0.5 * exp(-t * 180.0) +
                        sin(2.0 * PI * 920.0 * pitch * t) * 0.35 * exp(-t * 120.0) +
                        clack
                }
                Pack.TYPEWRITER -> {
                    // Metal typebar strike: inharmonic partials + noise.
                    n * 0.55 * exp(-t * 300.0) +
                        sin(2.0 * PI * 3150.0 * pitch * t) * 0.45 * exp(-t * 95.0) +
                        sin(2.0 * PI * 4720.0 * pitch * t) * 0.30 * exp(-t * 140.0) +
                        sin(2.0 * PI * 2080.0 * pitch * t) * 0.35 * exp(-t * 75.0) +
                        sin(2.0 * PI * 640.0 * pitch * t) * 0.25 * exp(-t * 60.0)
                }
                Pack.BUBBLE -> {
                    // Pitch sweeps up like a bubble pop.
                    val hz = (480.0 + 720.0 * (t / 0.085)) * pitch
                    phase += 2.0 * PI * hz / SAMPLE_RATE
                    sin(phase) * exp(-t * 55.0) * (1.0 - exp(-t * 500.0))
                }
                Pack.WOOD -> {
                    // Short hollow knock.
                    sin(2.0 * PI * 430.0 * pitch * t) * 0.85 * exp(-t * 95.0) +
                        sin(2.0 * PI * 860.0 * pitch * t) * 0.30 * exp(-t * 160.0) +
                        n * 0.12 * exp(-t * 500.0)
                }
                Pack.THOCK -> {
                    // Deep soft thock: low pitch dropping away.
                    val hz = (190.0 - 95.0 * (t / 0.095)) * pitch
                    phase += 2.0 * PI * hz / SAMPLE_RATE
                    (sin(phase) * 0.9 +
                        sin(phase * 2.0) * 0.18) *
                        exp(-t * 48.0) * (1.0 - exp(-t * 260.0))
                }
                else -> {
                    // noiseAmt, noiseDecay, resHz, resAmt, bodyHz,
                    // bodyAmt, bodyDecay, clackAt, clackAmt
                    val spec = when (pack) {
                        Pack.IPHONE -> doubleArrayOf(
                            0.25, 600.0, 2600.0, 0.55, 1300.0, 0.35, 220.0, 0.0, 0.0)
                        Pack.GBOARD -> doubleArrayOf(
                            0.35, 500.0, 1900.0, 0.45, 950.0, 0.35, 180.0, 0.0, 0.0)
                        Pack.SAMSUNG -> doubleArrayOf(
                            0.30, 450.0, 2200.0, 0.40, 1100.0, 0.40, 160.0, 0.012, 0.20)
                        Pack.MX_BLUE -> doubleArrayOf(
                            1.0, 380.0, 3400.0, 0.65, 1500.0, 0.40, 140.0, 0.016, 0.55)
                        Pack.MX_BROWN -> doubleArrayOf(
                            0.55, 420.0, 2100.0, 0.45, 880.0, 0.40, 130.0, 0.020, 0.35)
                        Pack.MX_RED -> doubleArrayOf(
                            0.35, 400.0, 1600.0, 0.35, 720.0, 0.45, 110.0, 0.022, 0.40)
                        Pack.TOPRE -> doubleArrayOf(
                            0.20, 350.0, 900.0, 0.35, 380.0, 0.80, 70.0, 0.024, 0.25)
                        Pack.ALPS -> doubleArrayOf(
                            0.80, 360.0, 2900.0, 0.55, 1250.0, 0.45, 120.0, 0.014, 0.50)
                        Pack.MEMBRANE -> doubleArrayOf(
                            0.15, 300.0, 700.0, 0.25, 320.0, 0.70, 90.0, 0.020, 0.15)
                        Pack.LAPTOP -> doubleArrayOf(
                            0.45, 520.0, 2400.0, 0.40, 1050.0, 0.30, 190.0, 0.010, 0.25)
                        Pack.CREAMY -> doubleArrayOf(
                            0.12, 280.0, 650.0, 0.30, 290.0, 0.85, 55.0, 0.026, 0.20)
                        else -> doubleArrayOf( // PEBBLE
                            0.18, 320.0, 1100.0, 0.30, 520.0, 0.65, 80.0, 0.018, 0.18)
                    }
                    val clack = if (spec[7] > 0.0 && t > spec[7]) {
                        n * spec[8] * exp(-(t - spec[7]) * 240.0)
                    } else 0.0
                    n * spec[0] * exp(-t * spec[1]) +
                        sin(2.0 * PI * spec[2] * pitch * t) *
                            spec[3] * exp(-t * 170.0) +
                        sin(2.0 * PI * spec[4] * pitch * t) *
                            spec[5] * exp(-t * spec[6]) +
                        clack
                }
            }
            out[i] = v
        }
        // Peak-normalise to the voice gain, then fade the tail so
        // the sample ends at silence.
        var peak = 0.0
        for (v in out) peak = maxOf(peak, abs(v))
        val scale = if (peak > 0.0) gain / peak else 0.0
        val fade = minOf(frames, SAMPLE_RATE * 6 / 1000)
        for (i in 0 until frames) {
            var v = out[i] * scale
            if (i >= frames - fade) {
                v *= (frames - i).toDouble() / fade
            }
            out[i] = v.coerceIn(-1.0, 1.0)
        }
        return out
    }
}
