package com.han.linka

/** Pure language routing for SMaLL-100 offline translation. */
object TranslationLogic {
    private val supported = setOf(
        "af","am","ar","ast","az","ba","be","bg","bn","br","bs","ca","ceb",
        "cs","cy","da","de","el","en","es","et","fa","ff","fi","fr","fy","ga",
        "gd","gl","gu","ha","he","hi","hr","ht","hu","hy","id","ig","ilo","is",
        "it","ja","jv","ka","kk","km","kn","ko","lb","lg","ln","lo","lt","lv",
        "mg","mk","ml","mn","mr","ms","my","ne","nl","no","ns","oc","or","pa",
        "pl","ps","pt","ro","ru","sd","si","sk","sl","so","sq","sr","ss","su",
        "sv","sw","ta","th","tl","tn","tr","uk","ur","uz","vi","wo","xh","yi",
        "yo","zh","zu"
    )

    fun modelCode(code: String): String? {
        val normalized = when (code.lowercase()) {
            "zh-cn", "zh-hans", "zh-sg", "zh-tw", "zh-hant", "zh-hk" -> "zh"
            "pt-br", "pt-pt" -> "pt"
            else -> code.lowercase().substringBefore('-')
        }
        return normalized.takeIf { it in supported }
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