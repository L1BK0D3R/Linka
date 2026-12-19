package com.han.linka

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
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
    /** Which key family a click belongs to — packs can voice each. */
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

    /** Drop the pool so the next play reloads (pack imported/removed). */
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
        // Custom pack file wins per kind; otherwise a generated click
        // voiced per family (backspace lower, function keys softer).
        for (kind in Kind.values()) {
            val custom = SoundPack.fileFor(context, kind)
            val file = custom ?: generatedFile(context, kind)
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
 * Custom key-sound packs (idea from GboardSamsung): a .zip holding up
 * to three short sounds, voiced separately for character keys,
 * Backspace, and function keys (Space/Enter/Shift). Entry names are
 * matched loosely, e.g. key.wav / click.ogg, backspace.wav /
 * delete.mp3, function.wav / space.wav / enter.wav. Files live in
 * private storage; anything missing falls back to the built-in click.
 */
object SoundPack {
    private val extensions = setOf("wav", "mp3", "ogg", "m4a", "aac")
    private const val MAX_ENTRY_BYTES = 2 * 1024 * 1024

    private fun dir(context: Context): File =
        File(context.filesDir, "soundpack").apply { mkdirs() }

    fun fileFor(context: Context, kind: ClickSound.Kind): File? {
        val base = kind.name.lowercase()
        return extensions.firstNotNullOfOrNull { ext ->
            File(dir(context), "$base.$ext").takeIf { it.length() > 0 }
        }
    }

    fun installedKinds(context: Context): List<ClickSound.Kind> =
        ClickSound.Kind.values().filter { fileFor(context, it) != null }

    fun clear(context: Context) {
        dir(context).listFiles()?.forEach { it.delete() }
        ClickSound.reload()
    }

    /**
     * Imports a pack zip. Returns the kinds found; throws with a
     * user-readable message when the zip has no usable sounds.
     */
    fun importZip(context: Context, input: InputStream): List<ClickSound.Kind> {
        val found = mutableMapOf<ClickSound.Kind, Pair<String, ByteArray>>()
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            var scanned = 0
            while (entry != null && scanned < 64) {
                scanned++
                if (!entry.isDirectory) {
                    val base = entry.name.substringAfterLast('/').lowercase()
                    val ext = base.substringAfterLast('.', "")
                    val stem = base.substringBeforeLast('.')
                    val kind = when {
                        ext !in extensions -> null
                        "backspace" in stem || "delete" in stem ->
                            ClickSound.Kind.BACKSPACE
                        "function" in stem || "space" in stem ||
                            "enter" in stem || "shift" in stem ->
                            ClickSound.Kind.FUNCTION
                        "key" in stem || "click" in stem ||
                            "press" in stem || "default" in stem ->
                            ClickSound.Kind.KEY
                        else -> null
                    }
                    if (kind != null && kind !in found) {
                        val bytes = zip.readBytesCapped(MAX_ENTRY_BYTES)
                        if (bytes != null && bytes.isNotEmpty()) {
                            found[kind] = ext to bytes
                        }
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        if (found.isEmpty()) {
            throw IllegalArgumentException(
                "No key sounds found — name files key, backspace, " +
                    "function (.wav/.mp3/.ogg) inside the zip")
        }
        // Replace the old pack only once the new one is known good.
        dir(context).listFiles()?.forEach { it.delete() }
        for ((kind, extAndBytes) in found) {
            File(dir(context), kind.name.lowercase() + "." + extAndBytes.first)
                .writeBytes(extAndBytes.second)
        }
        ClickSound.reload()
        return found.keys.toList()
    }

    private fun InputStream.readBytesCapped(cap: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            total += read
            if (total > cap) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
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
