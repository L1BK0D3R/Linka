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
        THOCK("thock", "Soft thock")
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
