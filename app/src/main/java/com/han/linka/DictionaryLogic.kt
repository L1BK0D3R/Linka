package com.han.linka

/**
 * Pure dictionary-lookup rules (v2.35), modelled on WMKeyboard's
 * dictionary tool: auto-lookup the selection / word before the
 * cursor, type to search, synonym chips re-lookup, insert headword.
 *
 * Data: Free Dictionary API (api.dictionaryapi.dev, Wiktionary
 * content, CC BY-SA 3.0) for English, falling back to Wiktionary's
 * definition endpoint (en.wiktionary.org, CC BY-SA) which also
 * covers Burmese headwords (English glosses). Looked-up entries are
 * cached on device by the service, so repeats work offline.
 * No offline pack yet (WMKeyboard downloads WordNet/Wiktionary
 * packs; Linka keeps the APK lean and caches instead).
 */
object DictionaryLogic {

    data class Def(val text: String, val example: String = "")
    data class Meaning(
        val partOfSpeech: String,
        val definitions: List<Def>,
        val synonyms: List<String> = emptyList(),
        val antonyms: List<String> = emptyList()
    )
    data class Entry(
        val word: String,
        val phonetic: String,
        val meanings: List<Meaning>,
        val source: String
    )

    const val MAX_WORD_LENGTH = 40
    const val MAX_DEFINITIONS_PER_MEANING = 6

    /** Trim, drop surrounding punctuation/quotes, collapse spaces. */
    fun normalize(raw: String): String {
        var s = raw.trim().replace(Regex("\\s+"), " ")
        s = s.trim { it in " \t\"'“”‘’.,;:!?()[]{}<>|/\\*_~`" }
        if (s.length > MAX_WORD_LENGTH) s = s.take(MAX_WORD_LENGTH).trim()
        // Latin words look up lowercase; Myanmar has no case.
        return if (s.any { it in '\u1000'..'\u109F' }) s else s.lowercase()
    }

    fun isMyanmar(word: String): Boolean =
        word.any { it in '\u1000'..'\u109F' }

    /**
     * Word to auto-look-up on opening the panel: the selection if
     * any, else the word ending at/just before the cursor (English
     * letters/apostrophe/hyphen, or a Myanmar run). "" if none.
     */
    fun wordAtCursor(beforeCursor: String, selected: String?): String {
        val sel = normalize(selected ?: "")
        if (sel.isNotEmpty()) return sel
        val tail = beforeCursor.takeLast(80).trimEnd()
        if (tail.isEmpty()) return ""
        val en = Regex("[A-Za-z][A-Za-z'’-]*$").find(tail)?.value
        if (en != null) return normalize(en)
        val my = Regex("[\u1000-\u109F]+$").find(tail)?.value
        return if (my != null) normalize(my) else ""
    }

    fun freeDictionaryUrl(word: String): String =
        "https://api.dictionaryapi.dev/api/v2/entries/en/" + urlEncode(word)

    fun wiktionaryUrl(word: String): String =
        "https://en.wiktionary.org/api/rest_v1/page/definition/" +
            urlEncode(word)

    private fun urlEncode(s: String): String =
        java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** Parse api.dictionaryapi.dev v2 array response; null if none. */
    fun parseFreeDictionary(json: String, word: String): Entry? {
        val root = MiniJson.parse(json) as? List<*> ?: return null
        val first = root.firstOrNull() as? Map<*, *> ?: return null
        val headword = (first["word"] as? String)?.ifBlank { word } ?: word
        var phonetic = (first["phonetic"] as? String) ?: ""
        if (phonetic.isBlank()) {
            val phonetics = first["phonetics"] as? List<*>
            phonetic = phonetics?.firstNotNullOfOrNull {
                ((it as? Map<*, *>)?.get("text") as? String)
                    ?.takeIf { t -> t.isNotBlank() }
            } ?: ""
        }
        val meanings = ArrayList<Meaning>()
        for (entryAny in root) {
            val entry = entryAny as? Map<*, *> ?: continue
            for (mAny in (entry["meanings"] as? List<*> ?: emptyList<Any>())) {
                val m = mAny as? Map<*, *> ?: continue
                val defs = ArrayList<Def>()
                for (dAny in (m["definitions"] as? List<*> ?: emptyList<Any>())) {
                    val d = dAny as? Map<*, *> ?: continue
                    val text = (d["definition"] as? String)?.trim().orEmpty()
                    if (text.isEmpty()) continue
                    defs.add(Def(text,
                        (d["example"] as? String)?.trim().orEmpty()))
                    if (defs.size >= MAX_DEFINITIONS_PER_MEANING) break
                }
                if (defs.isEmpty()) continue
                meanings.add(Meaning(
                    (m["partOfSpeech"] as? String)?.trim().orEmpty()
                        .ifBlank { "meaning" },
                    defs,
                    stringList(m["synonyms"]).take(12),
                    stringList(m["antonyms"]).take(12)))
            }
        }
        if (meanings.isEmpty()) return null
        return Entry(headword, phonetic, meanings,
            "Wiktionary via dictionaryapi.dev · CC BY-SA 3.0")
    }

    /**
     * Parse Wiktionary REST definition response. English words use
     * the "en" section; Burmese headwords use "my" (English glosses
     * on en.wiktionary). Definition text carries HTML — stripped.
     */
    fun parseWiktionary(json: String, word: String): Entry? {
        val root = MiniJson.parse(json) as? Map<*, *> ?: return null
        val keys = if (isMyanmar(word)) listOf("my", "en")
            else listOf("en", "my")
        for (key in keys) {
            val sections = root[key] as? List<*> ?: continue
            val meanings = ArrayList<Meaning>()
            for (sAny in sections) {
                val s = sAny as? Map<*, *> ?: continue
                val defs = ArrayList<Def>()
                for (dAny in (s["definitions"] as? List<*> ?: emptyList<Any>())) {
                    val d = dAny as? Map<*, *> ?: continue
                    val text = stripHtml(
                        (d["definition"] as? String).orEmpty()).trim()
                    if (text.isEmpty()) continue
                    val example = stringList(d["examples"])
                        .firstOrNull()?.let { stripHtml(it).trim() } ?: ""
                    defs.add(Def(text, example))
                    if (defs.size >= MAX_DEFINITIONS_PER_MEANING) break
                }
                if (defs.isEmpty()) continue
                meanings.add(Meaning(
                    (s["partOfSpeech"] as? String)?.trim()?.lowercase()
                        .orEmpty().ifBlank { "meaning" }, defs))
            }
            if (meanings.isNotEmpty()) {
                return Entry(word, "", meanings,
                    "Wiktionary · CC BY-SA")
            }
        }
        return null
    }

    fun stripHtml(s: String): String = s
        .replace(Regex("<[^>]+>"), "")
        .replace("&amp;", "&").replace("&lt;", "<")
        .replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&#39;", "'").replace("&nbsp;", " ")
        .replace(Regex("\\s+"), " ")

    /** Plain-text entry for Copy. */
    fun formatEntry(entry: Entry): String {
        val sb = StringBuilder(entry.word)
        if (entry.phonetic.isNotBlank()) sb.append("  ").append(entry.phonetic)
        for (m in entry.meanings) {
            sb.append("\n").append(m.partOfSpeech)
            m.definitions.forEachIndexed { i, d ->
                sb.append("\n").append(i + 1).append(". ").append(d.text)
                if (d.example.isNotBlank()) {
                    sb.append("\n   \"").append(d.example).append("\"")
                }
            }
            if (m.synonyms.isNotEmpty()) {
                sb.append("\nSynonyms: ").append(m.synonyms.joinToString(", "))
            }
        }
        return sb.toString()
    }

    private fun stringList(v: Any?): List<String> =
        (v as? List<*>)?.mapNotNull {
            (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() }
        } ?: emptyList()
}

/** Tiny JSON parser (objects/arrays/strings/numbers/bools/null). */
object MiniJson {
    fun parse(text: String): Any? {
        val p = Parser(text)
        val v = p.value()
        p.ws()
        return if (p.atEnd()) v else null
    }

    private class Parser(private val s: String) {
        private var i = 0
        fun atEnd(): Boolean = i >= s.length
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }

        fun value(): Any? {
            ws()
            if (i >= s.length) return null
            return when (s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> number()
            }
        }

        private fun literal(word: String, v: Any?): Any? {
            if (s.startsWith(word, i)) { i += word.length; return v }
            i = s.length; return null
        }

        private fun obj(): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            i++ // {
            ws()
            if (i < s.length && s[i] == '}') { i++; return out }
            while (i < s.length) {
                ws()
                val key = str() ?: break
                ws()
                if (i < s.length && s[i] == ':') i++
                out[key] = value()
                ws()
                if (i < s.length && s[i] == ',') { i++; continue }
                if (i < s.length && s[i] == '}') i++
                break
            }
            return out
        }

        private fun arr(): List<Any?> {
            val out = ArrayList<Any?>()
            i++ // [
            ws()
            if (i < s.length && s[i] == ']') { i++; return out }
            while (i < s.length) {
                out.add(value())
                ws()
                if (i < s.length && s[i] == ',') { i++; continue }
                if (i < s.length && s[i] == ']') i++
                break
            }
            return out
        }

        private fun str(): String? {
            if (i >= s.length || s[i] != '"') return null
            i++
            val sb = StringBuilder()
            while (i < s.length) {
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (i >= s.length) break
                        when (val e = s[i++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (i + 4 <= s.length) {
                                    val hex = s.substring(i, i + 4)
                                    i += 4
                                    val code = hex.toIntOrNull(16)
                                    if (code != null) {
                                        // Surrogate pair?
                                        if (code in 0xD800..0xDBFF &&
                                            i + 6 <= s.length &&
                                            s[i] == '\\' && s[i + 1] == 'u') {
                                            val lo = s.substring(i + 2, i + 6)
                                                .toIntOrNull(16)
                                            if (lo != null &&
                                                lo in 0xDC00..0xDFFF) {
                                                i += 6
                                                sb.appendCodePoint(
                                                    0x10000 +
                                                        ((code - 0xD800) shl 10) +
                                                        (lo - 0xDC00))
                                            } else sb.append(code.toChar())
                                        } else sb.append(code.toChar())
                                    }
                                }
                            }
                            else -> sb.append(e)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            return sb.toString()
        }

        private fun number(): Any? {
            val start = i
            while (i < s.length && s[i] in "-+0123456789.eE") i++
            return s.substring(start, i).toDoubleOrNull()
        }
    }
}
