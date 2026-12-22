package com.han.linka

import java.util.Locale

/** Language routing for Linka's NLLB-200 offline translator. */
object TranslationLogic {
    private val iso3Aliases = mapOf(
        "am" to "amh", "ar" to "arb", "as" to "asm", "az" to "azj",
        "bo" to "bod", "dz" to "dzo", "fa" to "pes", "ff" to "fuv",
        "fil" to "tgl", "gu" to "guj", "hy" to "hye", "ka" to "kat",
        "km" to "khm", "kn" to "kan", "ks" to "kas", "ku" to "kmr",
        "lo" to "lao", "ml" to "mal", "mn" to "khk", "ne" to "npi",
        "no" to "nob", "or" to "ory", "pa" to "pan", "ps" to "pbt",
        "rn" to "run", "sd" to "snd", "si" to "sin", "sq" to "als",
        "sw" to "swh", "ti" to "tir", "tl" to "tgl", "ug" to "uig",
        "uz" to "uzn", "yi" to "ydd"
    )

    /**
     * Resolve a Linka language-picker code to an exact language token
     * present in the downloaded NLLB tokenizer. Returns null rather than
     * advertising a language that the installed model cannot encode.
     */
    fun nllbTag(code: String, availableTags: Set<String>): String? {
        val normalized = code.trim().replace('_', '-').lowercase()
        if (normalized.isEmpty()) return null

        val exact = when (normalized) {
            "zh-cn" -> "zho_Hans"
            "zh-tw" -> "zho_Hant"
            "pt-br" -> "por_Latn"
            "yue" -> "yue_Hant"
            else -> null
        }
        if (exact != null) return exact.takeIf { it in availableTags }

        val language = normalized.substringBefore('-')
        val candidatesFor = { prefix: String ->
            availableTags.filter {
                it.substringBefore('_').equals(prefix, ignoreCase = true)
            }
        }
        // NLLB-only languages can be represented directly by their ISO-639-3
        // code (for example ace, bjn or min), even if Android has no ISO-639-1 alias.
        val directCandidates = if (language.length == 3) candidatesFor(language)
            else emptyList()
        val candidates = if (directCandidates.isNotEmpty()) directCandidates else {
            val iso3 = iso3Aliases[language] ?: runCatching {
                Locale.forLanguageTag(language).isO3Language
            }.getOrNull()?.takeIf { it.length == 3 } ?: return null
            candidatesFor(iso3)
        }
        if (candidates.isEmpty()) return null

        val preferredScripts = when (language) {
            "zh" -> listOf("Hans", "Hant")
            "sr", "mn" -> listOf("Cyrl", "Latn")
            "pa" -> listOf("Guru", "Arab")
            "sd", "ks" -> listOf("Arab", "Deva")
            "az", "uz", "ku" -> listOf("Latn", "Cyrl", "Arab")
            else -> emptyList()
        }
        for (script in preferredScripts) {
            candidates.firstOrNull { it.substringAfter('_') == script }?.let { return it }
        }
        return candidates.firstOrNull { it.substringAfter('_') == "Latn" }
            ?: candidates.sorted().first()
    }

    fun supportedLanguages(availableTags: Set<String>): List<TranslateLanguage> {
        val supported = LinkedHashMap<String, TranslateLanguage>()
        val representedTags = HashSet<String>()
        // Prefer explicit region variants (zh-CN, zh-TW, pt-BR) over a
        // generic entry when both resolve to the same tokenizer token.
        val candidates = TranslateLanguages.all.sortedWith(
            compareBy<TranslateLanguage> { if ('-' in it.code) 0 else 1 }
                .thenBy { it.english.lowercase() }
        )
        candidates.forEach { language ->
            val tag = nllbTag(language.code, availableTags)
            if (tag != null && representedTags.add(tag)) {
                supported[language.code] = language
            }
        }
        val representedPrefixes = supported.values.mapNotNull { language ->
            nllbTag(language.code, availableTags)?.substringBefore('_')
        }.toSet()
        // Include every remaining language token from the model as a selectable
        // ISO-639-3 entry. Android may not have a localized name for rare languages.
        availableTags.map { it.substringBefore('_') }.distinct().sorted()
            .filter { it !in representedPrefixes }
            .forEach { code ->
                val locale = Locale.forLanguageTag(code)
                val english = locale.getDisplayLanguage(Locale.ENGLISH)
                    .takeIf { it.isNotBlank() && !it.equals(code, ignoreCase = true) }
                    ?: "NLLB language ($code)"
                val native = locale.getDisplayLanguage(locale)
                    .takeIf { it.isNotBlank() && !it.equals(code, ignoreCase = true) }
                    ?: english
                supported[code] = TranslateLanguage(code, english, native)
            }
        return supported.values.sortedBy { it.english.lowercase() }
    }

    /** Current lightweight auto-detection distinguishes Burmese from English only. */
    fun detectSource(text: String): String =
        if (text.any { it.code in 0x1000..0x109F }) "my" else "en"

    fun resolveSource(requested: String, text: String): String =
        if (requested == "auto") detectSource(text) else requested

    fun isValidInput(text: String): Boolean =
        text.isNotBlank() && text.length <= 2_000
}
