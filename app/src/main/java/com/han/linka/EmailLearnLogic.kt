package com.han.linka

/** Which email addresses may be learned for email-field suggestions.
 *  Generated Duck addresses are one-off forwarding aliases: never
 *  remember them, and never suggest ones learned before this rule. */
object EmailLearnLogic {
    fun isDuckAddress(address: String): Boolean {
        val domain = address.trim().lowercase(java.util.Locale.ROOT)
            .substringAfterLast('@', "")
        return domain == "duck.com" || domain.endsWith(".duck.com")
    }

    fun shouldLearn(address: String): Boolean = !isDuckAddress(address)

    fun suggestible(addresses: List<String>): List<String> =
        addresses.filter { shouldLearn(it) }
}
