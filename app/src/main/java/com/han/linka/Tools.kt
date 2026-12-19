package com.han.linka

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Key-press click. Previous attempts were silent for many users:
 * playSoundEffect depends on the system touch-sounds setting, and a
 * MODE_STATIC AudioTrack replay (pause/flush/head-reset) throws or
 * no-ops on several OEM builds, plus USAGE_MEDIA is inaudible when
 * media volume is low. SoundPool on the sonification stream with a
 * generated WAV is the reliable path keyboards use.
 */
object ClickSound {
    private var pool: SoundPool? = null
    private var soundId = 0
    private var loaded = false
    private var pendingVolume: Float? = null

    /** [volumePercent] 0..100; squared so the slider feels even. */
    fun play(context: Context, volumePercent: Int = 100) {
        try {
            val pct = volumePercent.coerceIn(0, 100)
            if (pct == 0) return
            val am = context.getSystemService(AudioManager::class.java)
            if (am?.ringerMode == AudioManager.RINGER_MODE_SILENT) return
            val level = pct / 100f
            val volume = level * level
            val p = pool ?: build(context).also { pool = it } ?: return
            if (loaded && soundId != 0) {
                p.play(soundId, volume, volume, 1, 0, 1f)
            } else {
                // First tap (e.g. Test) can arrive before the WAV loads;
                // play it as soon as loading finishes instead of silence.
                pendingVolume = volume
            }
        } catch (e: Exception) {
            // Sound is best-effort; never break typing for it.
        }
    }

    private fun build(context: Context): SoundPool? {
        val file = File(context.cacheDir, "keyclick.wav")
        if (!file.exists() || file.length() == 0L) writeWav(file)
        val p = SoundPool.Builder()
            .setMaxStreams(4)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
        p.setOnLoadCompleteListener { pool, id, status ->
            loaded = status == 0
            val volume = pendingVolume
            pendingVolume = null
            if (loaded && volume != null) pool.play(id, volume, volume, 1, 0, 1f)
        }
        soundId = p.load(file.absolutePath, 1)
        return p
    }

    private fun writeWav(file: File) {
        val rate = 44100
        val frames = rate * 45 / 1000
        val pcm = ByteBuffer.allocate(frames * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val t = i.toDouble() / rate
            val decay = kotlin.math.exp(-t * 140.0)
            val wave = kotlin.math.sin(2.0 * Math.PI * 1800.0 * t) * 0.7 +
                kotlin.math.sin(2.0 * Math.PI * 900.0 * t) * 0.3
            pcm.putShort((wave * decay * Short.MAX_VALUE * 0.9).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
        }
        val data = pcm.array()
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + data.size)
            put("WAVEfmt ".toByteArray()); putInt(16)
            putShort(1); putShort(1); putInt(rate); putInt(rate * 2)
            putShort(2); putShort(16)
            put("data".toByteArray()); putInt(data.size)
        }
        FileOutputStream(file).use { it.write(header.array()); it.write(data) }
    }
}

/**
 * Small offline helpers inspired by MBoard features (calculator
 * suggestions, emoji skin tones), written independently for Linka.
 */
object Calculator {

    data class Hit(val expression: String, val result: String)

    private val myDigits = mapOf(
        '၀' to '0', '၁' to '1', '၂' to '2', '၃' to '3', '၄' to '4',
        '၅' to '5', '၆' to '6', '၇' to '7', '၈' to '8', '၉' to '9'
    )

    /**
     * If the text before the cursor ends with an arithmetic expression
     * (optionally followed by '='), returns it and its result.
     * Supports + - * / × ÷ parentheses and decimals, Latin or Myanmar digits.
     */
    fun detect(beforeCursor: String): Hit? {
        val tail = beforeCursor.takeLast(48)
        val match = Regex("""([0-9၀-၉][0-9၀-၉\s.+\-*/×÷()]*[0-9၀-၉)])\s*=?\s*$""")
            .find(tail) ?: return null
        val expr = match.groupValues[1].trim()
        if (!expr.any { it in "+-*/×÷" }) return null
        val normalized = expr.map { myDigits[it] ?: it }.joinToString("")
            .replace('×', '*').replace('÷', '/').replace(" ", "")
        val value = try {
            Parser(normalized).parseAll()
        } catch (e: Exception) {
            return null
        }
        if (value.isNaN() || value.isInfinite()) return null
        val result = if (value == value.toLong().toDouble() && kotlin.math.abs(value) < 1e15) {
            value.toLong().toString()
        } else {
            ("%.6f".format(value)).trimEnd('0').trimEnd('.')
        }
        return Hit(expr, result)
    }

    /** Tiny recursive-descent evaluator; no eval, no code execution. */
    private class Parser(private val s: String) {
        private var i = 0
        fun parseAll(): Double {
            val v = expr()
            if (i != s.length) throw IllegalArgumentException("trailing")
            return v
        }
        private fun expr(): Double {
            var v = term()
            while (i < s.length && (s[i] == '+' || s[i] == '-')) {
                val op = s[i++]
                val rhs = term()
                v = if (op == '+') v + rhs else v - rhs
            }
            return v
        }
        private fun term(): Double {
            var v = factor()
            while (i < s.length && (s[i] == '*' || s[i] == '/')) {
                val op = s[i++]
                val rhs = factor()
                v = if (op == '*') v * rhs else v / rhs
            }
            return v
        }
        private fun factor(): Double {
            if (i < s.length && s[i] == '-') { i++; return -factor() }
            if (i < s.length && s[i] == '(') {
                i++
                val v = expr()
                if (i >= s.length || s[i] != ')') throw IllegalArgumentException("paren")
                i++
                return v
            }
            val start = i
            var dot = false
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) {
                if (s[i] == '.') {
                    if (dot) throw IllegalArgumentException("dot")
                    dot = true
                }
                i++
            }
            if (start == i) throw IllegalArgumentException("number")
            return s.substring(start, i).toDouble()
        }
    }
}

/** Skin-tone variants for hand/person emoji (long-press in emoji panel). */
object EmojiTones {
    private val tones = listOf("🏻", "🏼", "🏽", "🏾", "🏿")
    private val toneableBases: Set<String> by lazy {
        EmojiData.toneable.map { it.replace("️", "") }.toSet()
    }

    /** Skin-tone variants for any toneable emoji in the full set. */
    fun variants(emoji: String): List<String> {
        EmojiData.toneVariants[emoji]?.let { return it }
        val base = emoji.replace("️", "")
        if (base !in toneableBases) return emptyList()
        return tones.map { base + it }
    }
}
