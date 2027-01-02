package com.han.linka

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import java.io.File

/**
 * Key-press click. Previous attempts were silent for many users:
 * playSoundEffect depends on the system touch-sounds setting, and a
 * MODE_STATIC AudioTrack replay (pause/flush/head-reset) throws or
 * no-ops on several OEM builds, plus USAGE_MEDIA is inaudible when
 * media volume is low. SoundPool on the sonification stream is the
 * reliable path keyboards use.
 *
 * Sounds are Monkeytype's real key recordings (v2.69, GPL-3.0 —
 * see KeySoundLogic): the chosen pack archive is extracted from
 * assets to cache once, every press variant is loaded, and one is
 * picked at random per press (never the same twice in a row).
 * Switch packs also carry key-release variants, played on finger
 * lift via [playRelease].
 */
object ClickSound {
    /** Which key family a click belongs to; voiced by rate/volume. */
    enum class Kind { KEY, BACKSPACE, FUNCTION }

    private var pool: SoundPool? = null
    private var loadedPack: KeySoundLogic.Pack? = null
    private var pressIds: List<Int> = emptyList()
    private var releaseIds: List<Int> = emptyList()
    private val loadedIds = mutableSetOf<Int>()
    private var lastPress = -1
    private var lastRelease = -1
    private var pending: Triple<Int, Float, Float>? = null

    /** [volumePercent] 0..100; squared so the slider feels even. */
    fun play(
        context: Context, volumePercent: Int = 100,
        kind: Kind = Kind.KEY,
        pack: KeySoundLogic.Pack = KeySoundLogic.DEFAULT
    ) {
        val (volume, rate) = level(context, volumePercent, kind)
            ?: return
        val p = ensurePool(context, pack) ?: return
        if (pressIds.isEmpty()) return
        lastPress = KeySoundLogic.pickIndex(
            pressIds.size, lastPress, kotlin.random.Random)
        playId(p, pressIds[lastPress], volume, rate)
    }

    /** Key-release ("up") sound, for packs that carry one. */
    fun playRelease(
        context: Context, volumePercent: Int = 100,
        pack: KeySoundLogic.Pack = KeySoundLogic.DEFAULT
    ) {
        val (volume, rate) = level(context, volumePercent, Kind.KEY)
            ?: return
        val p = ensurePool(context, pack) ?: return
        if (releaseIds.isEmpty()) return
        lastRelease = KeySoundLogic.pickIndex(
            releaseIds.size, lastRelease, kotlin.random.Random)
        // The return tick is quieter than the press on a real board.
        playId(p, releaseIds[lastRelease], volume * 0.8f, rate)
    }

    /** Settings preview: a press, then its release shortly after. */
    fun preview(
        context: Context, volumePercent: Int,
        pack: KeySoundLogic.Pack
    ) {
        play(context, volumePercent, Kind.KEY, pack)
        android.os.Handler(android.os.Looper.getMainLooper())
            .postDelayed({
                playRelease(context, volumePercent, pack)
            }, 180)
    }

    /** Drop the pool so the next play reloads the chosen pack. */
    fun reload() {
        try { pool?.release() } catch (e: Exception) { /* best-effort */ }
        pool = null
        loadedPack = null
        pressIds = emptyList()
        releaseIds = emptyList()
        loadedIds.clear()
        lastPress = -1
        lastRelease = -1
        pending = null
    }

    /** Volume/rate for a kind, or null when sound must stay silent. */
    private fun level(
        context: Context, volumePercent: Int, kind: Kind
    ): Pair<Float, Float>? {
        val pct = volumePercent.coerceIn(0, 100)
        if (pct == 0) return null
        val am = context.getSystemService(AudioManager::class.java)
        if (am?.ringerMode == AudioManager.RINGER_MODE_SILENT) {
            return null
        }
        val f = pct / 100f
        // Backspace a touch lower, function keys softer — the same
        // voicing the synthesised packs had, now via playback rate.
        return when (kind) {
            Kind.KEY -> (f * f) to 1f
            Kind.BACKSPACE -> (f * f * 0.95f) to 0.92f
            Kind.FUNCTION -> (f * f * 0.7f) to 0.97f
        }
    }

    private fun ensurePool(
        context: Context, pack: KeySoundLogic.Pack
    ): SoundPool? {
        return try {
            if (pool != null && loadedPack != pack) reload()
            pool ?: build(context, pack).also {
                pool = it
                loadedPack = pack
            }
        } catch (e: Exception) {
            // Sound is best-effort; never break typing for it.
            null
        }
    }

    private fun playId(
        p: SoundPool, id: Int, volume: Float, rate: Float
    ) {
        if (id != 0 && id in loadedIds) {
            p.play(id, volume, volume, 1, 0, rate)
        } else if (id != 0) {
            // First tap (e.g. Test / pack preview) can arrive
            // before loading finishes; play as soon as it does
            // instead of silence.
            pending = Triple(id, volume, rate)
        }
    }

    private fun build(
        context: Context, pack: KeySoundLogic.Pack
    ): SoundPool {
        val p = SoundPool.Builder()
            // Press + release of fast typing overlap; 8 streams
            // keeps the up-tick from cutting the next press.
            .setMaxStreams(8)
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
                if (want != null && want.first == id) {
                    pending = null
                    pool.play(id, want.second, want.second, 1, 0,
                        want.third)
                }
            }
        }
        val (press, release) = extractPack(context, pack)
        pressIds = press.map { p.load(it.absolutePath, 1) }
        releaseIds = release.map { p.load(it.absolutePath, 1) }
        return p
    }

    /**
     * Extract the pack archive from assets to cache (once; the
     * marker file is written last so a killed extraction retries).
     * Returns press and release WAVs in variant order. Some sets
     * skip numbers (recordings with no return were dropped
     * upstream), so order by the number in the file name.
     */
    private fun extractPack(
        context: Context, pack: KeySoundLogic.Pack
    ): Pair<List<File>, List<File>> {
        val dir = File(context.cacheDir, "keysounds-v269/${pack.id}")
        val marker = File(dir, ".complete")
        if (!marker.exists()) {
            dir.mkdirs()
            context.assets.open(KeySoundLogic.assetPath(pack)).use {
                input ->
                java.util.zip.ZipInputStream(input).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        val name = entry.name.substringAfterLast('/')
                        if (name.endsWith(".wav")) {
                            File(dir, name).outputStream().use { out ->
                                zip.copyTo(out)
                            }
                        }
                        entry = zip.nextEntry
                    }
                }
            }
            marker.writeText(pack.id)
        }
        val wavs = dir.listFiles { f -> f.name.endsWith(".wav") }
            ?.toList() ?: emptyList()
        fun number(f: File) =
            f.name.removeSuffix("-up.wav").removeSuffix(".wav")
                .toIntOrNull() ?: Int.MAX_VALUE
        val press = wavs.filter { !it.name.endsWith("-up.wav") }
            .sortedBy { number(it) }
        val release = wavs.filter { it.name.endsWith("-up.wav") }
            .sortedBy { number(it) }
        return press to release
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
