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
    /** Which key family a click belongs to; each is voiced separately. */
    enum class Kind { KEY, BACKSPACE, FUNCTION }

    private var pool: SoundPool? = null
    private val soundIds = mutableMapOf<Kind, Int>()
    private val loadedIds = mutableSetOf<Int>()
    private var pending: Pair<Kind, Float>? = null

    /** [volumePercent] 0..100; squared so the slider feels even. */
    fun play(context: Context, volumePercent: Int = 100, kind: Kind = Kind.KEY) {
        try {
            val pct = volumePercent.coerceIn(0, 100)
            if (pct == 0) return
            val am = context.getSystemService(AudioManager::class.java)
            if (am?.ringerMode == AudioManager.RINGER_MODE_SILENT) return
            val level = pct / 100f
            val volume = level * level
            val p = pool ?: build(context).also { pool = it } ?: return
            val id = soundIds[kind]?.takeIf { it != 0 }
                ?: soundIds[Kind.KEY] ?: 0
            if (id != 0 && id in loadedIds) {
                p.play(id, volume, volume, 1, 0, 1f)
            } else {
                // First tap (e.g. Test) can arrive before loading
                // finishes; play as soon as it does instead of silence.
                pending = kind to volume
            }
        } catch (e: Exception) {
            // Sound is best-effort; never break typing for it.
        }
    }

    /** Drop the pool so the next play reloads the built-in clicks. */
    fun reload() {
        try { pool?.release() } catch (e: Exception) { /* best-effort */ }
        pool = null
        soundIds.clear()
        loadedIds.clear()
        pending = null
    }

    private fun build(context: Context): SoundPool? {
        val p = SoundPool.Builder()
            .setMaxStreams(6)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
        p.setOnLoadCompleteListener { pool, id, status ->
            if (status == 0) {
                loadedIds.add(id)
                val want = pending
                if (want != null) {
                    val wantId = soundIds[want.first]
                        ?.takeIf { it != 0 } ?: soundIds[Kind.KEY]
                    if (wantId == id) {
                        pending = null
                        pool.play(id, want.second, want.second, 1, 0, 1f)
                    }
                }
            }
        }
        // Generated click voiced per family (backspace lower,
        // function keys softer).
        for (kind in Kind.values()) {
            val file = generatedFile(context, kind)
            soundIds[kind] = p.load(file.absolutePath, 1)
        }
        return p
    }

    private fun generatedFile(context: Context, kind: Kind): File {
        val name = when (kind) {
            Kind.KEY -> "keyclick.wav"
            Kind.BACKSPACE -> "keyclick-backspace.wav"
            Kind.FUNCTION -> "keyclick-function.wav"
        }
        val file = File(context.cacheDir, name)
        if (!file.exists() || file.length() == 0L) {
            val (hz, gain) = when (kind) {
                Kind.KEY -> 1800.0 to 0.9
                Kind.BACKSPACE -> 1050.0 to 0.85
                Kind.FUNCTION -> 1350.0 to 0.65
            }
            writeWav(file, hz, gain)
        }
        return file
    }

    private fun writeWav(file: File, baseHz: Double, gain: Double) {
        val rate = 44100
        val frames = rate * 45 / 1000
        val pcm = ByteBuffer.allocate(frames * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val t = i.toDouble() / rate
            val decay = kotlin.math.exp(-t * 140.0)
            val wave = kotlin.math.sin(2.0 * Math.PI * baseHz * t) * 0.7 +
                kotlin.math.sin(2.0 * Math.PI * (baseHz / 2) * t) * 0.3
            pcm.putShort((wave * decay * Short.MAX_VALUE * gain).toInt()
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
     * Supports + - * / × ÷ ^ (power), parentheses, decimals, thousands
     * commas (1,000+500) and percent, in Latin or Myanmar digits.
     * Percent follows phone-calculator rules: after + or - it is a
     * percentage of the left side (200+10% = 220, 50,000-10% = 45,000);
     * after * or / it is a plain fraction (200*10% = 20). A bare "50%"
     * shows no chip — an operator is required, so ordinary prose with a
     * percentage does not take over the suggestion strip.
     */
    fun detect(beforeCursor: String): Hit? {
        val tail = beforeCursor.takeLast(64)
        val match = Regex(
            """(\(*\s*[0-9၀-၉][0-9၀-၉\s.+\-*/×÷()%,^]*[0-9၀-၉)%])\s*=?\s*$"""
        ).find(tail) ?: return null
        val expr = match.groupValues[1].trim()
        if (!expr.any { it in "+-*/×÷^" }) return null
        val digitExpr = expr.map { myDigits[it] ?: it }.joinToString("")
        // "room 3 4+5" is prose, not 34+5: spaces may surround an
        // operator but never join two digits into one number.
        if (Regex("""\d\s+\d""").containsMatchIn(digitExpr)) return null
        // Commas are only thousands separators: every comma must sit in
        // a valid 1,234 grouping, otherwise this is prose (a list like
        // "1, 2+3"), not a number — stripping it would misread the sum.
        if (',' in digitExpr) {
            val ungrouped = digitExpr.replace(
                Regex("""\d{1,3}(,\d{3})+(\.\d+)?"""), "")
            if (',' in ungrouped) return null
        }
        val normalized = digitExpr
            .replace('×', '*').replace('÷', '/')
            .replace(" ", "").replace(",", "")
        val value = try {
            Parser(normalized).parseAll()
        } catch (e: Exception) {
            return null
        }
        if (value.isNaN() || value.isInfinite()) return null
        val result = when {
            value == 0.0 -> "0"
            value == value.toLong().toDouble() &&
                kotlin.math.abs(value) < 1e15 -> value.toLong().toString()
            // Tiny results would round to "0" at 6 decimals; use
            // scientific notation instead of a wrong-looking zero.
            kotlin.math.abs(value) < 0.000001 ->
                "%.6g".format(java.util.Locale.US, value)
            else -> ("%.6f".format(java.util.Locale.US, value)).trimEnd('0').trimEnd('.')
        }
        return Hit(expr, result)
    }

    /** Tiny recursive-descent evaluator; no eval, no code execution. */
    private class Parser(private val s: String) {
        private var i = 0

        /** A term's value; [percent] marks a lone "10%" term so + and -
         *  can take it as a percentage of the running total. */
        private data class Term(val value: Double, val percent: Boolean)

        fun parseAll(): Double {
            val v = expr()
            if (i != s.length) throw IllegalArgumentException("trailing")
            return v
        }
        private fun expr(): Double {
            var v = term().value
            while (i < s.length && (s[i] == '+' || s[i] == '-')) {
                val op = s[i++]
                val rhs = term()
                val amount = if (rhs.percent) v * rhs.value else rhs.value
                v = if (op == '+') v + amount else v - amount
            }
            return v
        }
        private fun term(): Term {
            val first = unary()
            var v = first.value
            var lonePercent = first.percent
            while (i < s.length && (s[i] == '*' || s[i] == '/')) {
                val op = s[i++]
                val rhs = unary().value
                v = if (op == '*') v * rhs else v / rhs
                lonePercent = false
            }
            return Term(v, lonePercent)
        }
        private fun unary(): Term {
            if (i < s.length && s[i] == '-') {
                i++; val t = unary(); return Term(-t.value, t.percent)
            }
            if (i < s.length && s[i] == '+') { i++; return unary() }
            return power()
        }
        /** Power is right-associative and binds tighter than unary
         *  minus, so -2^2 = -4 and 2^-2 = 0.25. */
        private fun power(): Term {
            val base = postfix()
            if (i < s.length && s[i] == '^') {
                i++
                return Term(Math.pow(base.value, unary().value), false)
            }
            return base
        }
        /** A primary with an optional trailing % (10% = 0.1). */
        private fun postfix(): Term {
            var v = primary()
            var percent = false
            if (i < s.length && s[i] == '%') {
                i++; v /= 100.0; percent = true
            }
            return Term(v, percent)
        }
        private fun primary(): Double {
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
