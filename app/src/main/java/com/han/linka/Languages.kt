package com.han.linka

import java.util.Locale

/** One translate language: ISO code + English name + native name. */
data class TranslateLanguage(
    val code: String,
    val english: String,
    val native: String
) {
    /** Name handed to the translation model (unambiguous). */
    val promptName: String
        get() = if (code == AUTO_CODE) "the detected language"
        else "$english ($native)"

    companion object {
        const val AUTO_CODE = "auto"
        val AUTO = TranslateLanguage(AUTO_CODE, "Detect language", "Auto")
    }
}

/**
 * Full language list for Translate, Gboard-style.
 *
 * Built from the platform's ISO 639 list ([Locale.getISOLanguages],
 * 180+ codes) so every language Android knows is offered with its
 * English and native names — no hand-maintained shortlist. A few
 * script/region variants people actually pick (Simplified/Traditional
 * Chinese, Brazilian Portuguese) are added on top, and legacy codes
 * (iw/in/ji) are folded into their modern forms (he/id/yi).
 */
object TranslateLanguages {

    val all: List<TranslateLanguage> by lazy {
        val byCode = LinkedHashMap<String, TranslateLanguage>()
        // Variants first so they survive de-duplication by English name.
        listOf(
            TranslateLanguage("zh-CN", "Chinese (Simplified)", "简体中文"),
            TranslateLanguage("zh-TW", "Chinese (Traditional)", "繁體中文"),
            TranslateLanguage("pt-BR", "Portuguese (Brazil)", "Português (Brasil)"),
            TranslateLanguage("fil", "Filipino", "Filipino"),
            TranslateLanguage("ace", "Acehnese", "Bahsa Acèh"),
            TranslateLanguage("acm", "Mesopotamian Arabic", "Iraqi Arabic"),
            TranslateLanguage("acq", "Ta'izzi-Adeni Arabic", "Yemeni Arabic"),
            TranslateLanguage("aeb", "Tunisian Arabic", "Tunisian Arabic"),
            TranslateLanguage("ajp", "South Levantine Arabic", "Levantine Arabic"),
            TranslateLanguage("als", "Tosk Albanian", "Tosk Albanian"),
            TranslateLanguage("awa", "Awadhi", "Awadhi"),
            TranslateLanguage("ayr", "Central Aymara", "Aymara"),
            TranslateLanguage("azb", "South Azerbaijani", "Azerbaijani"),
            TranslateLanguage("bak", "Bashkir", "Bashkir"),
            TranslateLanguage("bam", "Bambara", "Bamanankan"),
            TranslateLanguage("ban", "Balinese", "Basa Bali"),
            TranslateLanguage("bjn", "Banjarese", "Bahasa Banjar"),
            TranslateLanguage("bho", "Bhojpuri", "Bhojpuri"),
            TranslateLanguage("ceb", "Cebuano", "Cebuano"),
            TranslateLanguage("cjk", "Chokwe", "Chokwe"),
            TranslateLanguage("ckb", "Central Kurdish", "کوردیی ناوەندی"),
            TranslateLanguage("dik", "Southwestern Dinka", "Dinka"),
            TranslateLanguage("dyu", "Dyula", "Julakan"),
            TranslateLanguage("fon", "Fon", "Fon"),
            TranslateLanguage("fuv", "Nigerian Fulfulde", "Fulfulde"),
            TranslateLanguage("gaz", "West Central Oromo", "Afaan Oromoo"),
            TranslateLanguage("hne", "Chhattisgarhi", "Chhattisgarhi"),
            TranslateLanguage("kab", "Kabyle", "Taqbaylit"),
            TranslateLanguage("kac", "Jingpho", "Jingpho"),
            TranslateLanguage("kam", "Kamba", "Kikamba"),
            TranslateLanguage("kbp", "Kabiyè", "Kabiyè"),
            TranslateLanguage("kea", "Kabuverdianu", "Kriolu"),
            TranslateLanguage("khk", "Halh Mongolian", "Монгол"),
            TranslateLanguage("kmb", "Kimbundu", "Kimbundu"),
            TranslateLanguage("knc", "Central Kanuri", "Kanuri"),
            TranslateLanguage("kon", "Kikongo", "Kikongo"),
            TranslateLanguage("lij", "Ligurian", "Ligure"),
            TranslateLanguage("lim", "Limburgish", "Limburgs"),
            TranslateLanguage("lmo", "Lombard", "Lombard"),
            TranslateLanguage("ltg", "Latgalian", "Latgalīšu"),
            TranslateLanguage("lua", "Luba-Kasai", "Tshiluba"),
            TranslateLanguage("luo", "Dholuo", "Dholuo"),
            TranslateLanguage("lus", "Mizo", "Mizo"),
            TranslateLanguage("mag", "Magahi", "Magahi"),
            TranslateLanguage("mai", "Maithili", "मैथिली"),
            TranslateLanguage("mni", "Meitei", "মৈতৈলোন্"),
            TranslateLanguage("min", "Minangkabau", "Baso Minangkabau"),
            TranslateLanguage("mos", "Mossi", "Mooré"),
            TranslateLanguage("nus", "Nuer", "Thok Nath"),
            TranslateLanguage("pag", "Pangasinan", "Pangasinan"),
            TranslateLanguage("pap", "Papiamento", "Papiamentu"),
            TranslateLanguage("pbt", "Southern Pashto", "پښتو"),
            TranslateLanguage("plt", "Plateau Malagasy", "Malagasy"),
            TranslateLanguage("prs", "Dari", "دری"),
            TranslateLanguage("quy", "Ayacucho Quechua", "Runasimi"),
            TranslateLanguage("run", "Kirundi", "Ikirundi"),
            TranslateLanguage("sag", "Sango", "Sängö"),
            TranslateLanguage("sat", "Santali", "ᱥᱟᱱᱛᱟᱲᱤ"),
            TranslateLanguage("taq", "Tamasheq", "Tamasheq"),
            TranslateLanguage("tpi", "Tok Pisin", "Tok Pisin"),
            TranslateLanguage("tum", "Tumbuka", "Chitumbuka"),
            TranslateLanguage("umb", "Umbundu", "Umbundu"),
            TranslateLanguage("war", "Waray", "Winaray"),
            TranslateLanguage("wol", "Wolof", "Wolof"),
            TranslateLanguage("ydd", "Eastern Yiddish", "ייִדיש"),
            TranslateLanguage("yue", "Cantonese", "粵語"),
            TranslateLanguage("my", "Burmese", "မြန်မာ")
        ).forEach { byCode[it.code] = it }

        val legacy = mapOf("iw" to "he", "in" to "id", "ji" to "yi", "tl" to "fil")
        for (raw in Locale.getISOLanguages()) {
            val code = legacy[raw] ?: raw
            if (code in byCode) continue
            val locale = Locale.forLanguageTag(code)
            val english = locale.getDisplayLanguage(Locale.ENGLISH)
                .replaceFirstChar { it.uppercaseChar() }
            if (english.isBlank() || english.equals(code, ignoreCase = true)) continue
            val native = locale.getDisplayLanguage(locale)
                .replaceFirstChar { it.uppercaseChar() }
                .ifBlank { english }
            byCode[code] = TranslateLanguage(code, english, native)
        }
        byCode.values.sortedBy { it.english.lowercase() }
    }

    fun byCode(code: String): TranslateLanguage =
        if (code == TranslateLanguage.AUTO_CODE) TranslateLanguage.AUTO
        else all.firstOrNull { it.code == code } ?: run {
            val locale = Locale.forLanguageTag(code)
            val english = locale.getDisplayLanguage(Locale.ENGLISH)
                .takeIf { it.isNotBlank() && !it.equals(code, ignoreCase = true) }
                ?: "NLLB language ($code)"
            val native = locale.getDisplayLanguage(locale)
                .takeIf { it.isNotBlank() && !it.equals(code, ignoreCase = true) }
                ?: english
            TranslateLanguage(code, english, native)
        }

    /** Case-insensitive match on English name, native name, or code. */
    fun filter(query: String): List<TranslateLanguage> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return all
        return all.filter {
            it.english.lowercase().contains(q) ||
                it.native.lowercase().contains(q) ||
                it.code.lowercase() == q ||
                it.code.lowercase().startsWith(q)
        }.sortedWith(
            compareBy(
                { lang ->
                    when {
                        lang.english.lowercase().startsWith(q) -> 0
                        lang.native.lowercase().startsWith(q) -> 1
                        else -> 2
                    }
                },
                { it.english.lowercase() }
            )
        )
    }
}
