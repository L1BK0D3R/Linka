package com.han.linka

import java.util.Locale

/** Language routing for Linka's NLLB-200 offline translator. */
object TranslationLogic {
    private val iso3Aliases = mapOf(
        "ar" to "arb",
        "fil" to "tgl",
        "tl" to "tgl",
        "no" to "nob"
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
            "ar" -> "arb_Arab"
            "fil", "tl" -> "tgl_Latn"
            "no", "nb" -> "nob_Latn"
            "nn" -> "nno_Latn"
            else -> null
        }
        if (exact != null) return exact.takeIf { it in availableTags }

        val language = normalized.substringBefore('-')
        val iso3 = iso3Aliases[language] ?: runCatching {
            Locale.forLanguageTag(language).isO3Language
        }.getOrNull()?.takeIf { it.length == 3 } ?: return null

        val candidates = availableTags.filter {
            it.substringBefore('_').equals(iso3, ignoreCase = true)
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

    fun supportedLanguages(availableTags: Set<String>): List<TranslateLanguage> =
        TranslateLanguages.all.filter { nllbTag(it.code, availableTags) != null }

    /** Current lightweight auto-detection distinguishes Burmese from English only. */
    fun detectSource(text: String): String =
        if (text.any { it.code in 0x1000..0x109F }) "my" else "en"

    fun resolveSource(requested: String, text: String): String =
        if (requested == "auto") detectSource(text) else requested

    fun isValidInput(text: String): Boolean =
        text.isNotBlank() && text.length <= 2_000
}
