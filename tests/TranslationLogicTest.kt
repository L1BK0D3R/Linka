package com.han.linka

fun main() {
    val tags = setOf(
        "eng_Latn", "mya_Mymr", "fra_Latn", "deu_Latn",
        "zho_Hans", "zho_Hant", "por_Latn", "arb_Arab",
        "tgl_Latn", "nob_Latn", "nno_Latn"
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
    check(TranslationLogic.nllbTag("xx", tags) == null)
    check(TranslationLogic.supportedLanguages(tags).any { it.code == "fr" })
    check(TranslationLogic.supportedLanguages(tags).any { it.code == "zh-CN" })
    check(TranslationLogic.resolveSource("auto", "Hello there") == "en")
    check(TranslationLogic.resolveSource("auto", "မင်္ဂလာပါ") == "my")
    check(TranslationLogic.resolveSource("fr", "Bonjour") == "fr")
    check(TranslationLogic.isValidInput("Hello"))
    check(!TranslationLogic.isValidInput("  "))
    check(!TranslationLogic.isValidInput("x".repeat(2_001)))
    println("TranslationLogicTest PASS")
}