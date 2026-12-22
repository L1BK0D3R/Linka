package com.han.linka

/** Language routing for Linka's NLLB-200 offline translator. */
object TranslationLogic {
    /** Current Linka UI integration is deliberately limited to this validated pair. */
    fun modelCode(code: String): String? = when (code.lowercase()) {
        "en", "eng", "eng_latn" -> "en"
        "my", "mya", "mya_mymr" -> "my"
        else -> null
    }

    fun detectSource(text: String): String =
        if (text.any { it.code in 0x1000..0x109F }) "my" else "en"

    fun resolveSource(requested: String, text: String): String =
        if (requested == "auto") detectSource(text)
        else modelCode(requested) ?: ""

    fun supports(code: String): Boolean = modelCode(code) != null

    fun isValidInput(text: String): Boolean =
        text.isNotBlank() && text.length <= 2_000
}
