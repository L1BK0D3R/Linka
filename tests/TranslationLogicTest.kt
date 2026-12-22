package com.han.linka

fun main() {
    check(TranslationLogic.modelCode("en") == "en")
    check(TranslationLogic.modelCode("my") == "my")
    check(TranslationLogic.modelCode("zh-CN") == "zh")
    check(TranslationLogic.modelCode("pt-BR") == "pt")
    check(TranslationLogic.modelCode("xx") == null)
    check(TranslationLogic.resolveSource("auto", "Hello there") == "en")
    check(TranslationLogic.resolveSource("auto", "မင်္ဂလာပါ") == "my")
    check(TranslationLogic.resolveSource("en", "မင်္ဂလာပါ") == "en")
    check(TranslationLogic.supports("my"))
    check(!TranslationLogic.supports("xx"))
    check(TranslationLogic.isValidInput("Hello"))
    check(!TranslationLogic.isValidInput("  "))
    check(!TranslationLogic.isValidInput("x".repeat(2_001)))
    println("TranslationLogicTest PASS")
}