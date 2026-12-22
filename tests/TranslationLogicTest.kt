package com.han.linka

fun main() {
    val tags = setOf(
        "eng_Latn", "mya_Mymr", "fra_Latn", "deu_Latn",
        "zho_Hans", "zho_Hant", "por_Latn", "arb_Arab",
        "tgl_Latn", "nob_Latn", "nno_Latn", "swh_Latn", "pes_Arab",
        "pbt_Arab", "kmr_Latn", "ace_Latn", "yue_Hant", "als_Latn",
        "xyz_Latn"
    )
    check(TranslationLogic.nllbTag("en", tags) == "eng_Latn")
    check(TranslationLogic.nllbTag("my", tags) == "mya_Mymr")
    check(TranslationLogic.nllbTag("fr", tags) == "fra_Latn")
    check(TranslationLogic.nllbTag("de", tags) == "deu_Latn")
    check(TranslationLogic.nllbTag("zh-CN", tags) == "zho_Hans")
    check(TranslationLogic.nllbTag("zh-TW", tags) == "zho_Hant")
    check(TranslationLogic.nllbTag("pt-BR", tags) == "por_Latn")
    check(TranslationLogic.nllbTag("ar", tags) == "arb_Arab")
    check(TranslationLogic.nllbTag("fil", tags) == "tgl_Latn")
    check(TranslationLogic.nllbTag("no", tags) == "nob_Latn")
    check(TranslationLogic.nllbTag("sw", tags) == "swh_Latn")
    check(TranslationLogic.nllbTag("fa", tags) == "pes_Arab")
    check(TranslationLogic.nllbTag("ps", tags) == "pbt_Arab")
    check(TranslationLogic.nllbTag("ku", tags) == "kmr_Latn")
    check(TranslationLogic.nllbTag("ace", tags) == "ace_Latn")
    check(TranslationLogic.nllbTag("yue", tags) == "yue_Hant")
    check(TranslationLogic.nllbTag("sq", tags) == "als_Latn")
    check(TranslationLogic.nllbTag("xyz", tags) == "xyz_Latn")
    check(TranslationLogic.nllbTag("xx", tags) == null)
    check(TranslationLogic.supportedLanguages(tags).any { it.code == "fr" })
    check(TranslationLogic.supportedLanguages(tags).any { it.code == "zh-CN" })
    check(TranslationLogic.supportedLanguages(tags).any { it.code == "ace" })
    check(TranslationLogic.supportedLanguages(tags).any { it.code == "yue" })
    check(TranslationLogic.supportedLanguages(tags).any { it.code == "xyz" })
    check(TranslateLanguages.byCode("xyz").code == "xyz")
    check(TranslationLogic.resolveSource("auto", "Hello there") == "en")
    check(TranslationLogic.resolveSource("auto", "မင်္ဂလာပါ") == "my")
    check(TranslationLogic.resolveSource("fr", "Bonjour") == "fr")
    check(TranslationLogic.isValidInput("Hello"))
    check(!TranslationLogic.isValidInput("  "))
    check(!TranslationLogic.isValidInput("x".repeat(2_001)))
    println("TranslationLogicTest PASS")
}