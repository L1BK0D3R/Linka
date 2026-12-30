package com.han.linka

import java.util.Locale

/**
 * Currency converter (v2.23): typing "100 USD" offers a suggestion
 * chip with the converted amount. Rate precedence (v2.26): a manual
 * per-pair rate set in Settings wins, then Han's shared Google Sheet
 * (From/To/Rate rows, edited by hand so MMK pairs can follow the
 * street rate), then open.er-api.com (no key, daily). All cached.
 * Pure logic — network and storage live in the service / Prefs.
 */
object CurrencyLogic {

    /** Shared rates sheet (v2.26). CSV fetch only works once the
     *  sheet is shared "Anyone with the link can view"; until then
     *  the fetch fails and the chip falls back to manual/API. */
    const val SHARED_SHEET_ID =
        "11JILkP7zxGWxi-uEF0Q8RI4qCkaWYGEz28aPUJCm8QA"
    const val SHARED_SHEET_URL =
        "https://docs.google.com/spreadsheets/d/$SHARED_SHEET_ID/edit"
    const val SHARED_CSV_URL =
        "https://docs.google.com/spreadsheets/d/$SHARED_SHEET_ID" +
            "/gviz/tq?tqx=out:csv"

    /** Picker list: Han's common currencies first. */
    val COMMON = listOf(
        "USD", "QAR", "MMK", "THB", "EUR", "GBP", "JPY", "CNY",
        "SGD", "AED", "SAR", "KWD", "INR", "MYR", "KRW"
    )

    val NAMES = mapOf(
        "USD" to "US dollar", "QAR" to "Qatari riyal",
        "MMK" to "Myanmar kyat", "THB" to "Thai baht",
        "EUR" to "Euro", "GBP" to "British pound",
        "JPY" to "Japanese yen", "CNY" to "Chinese yuan",
        "SGD" to "Singapore dollar", "AED" to "UAE dirham",
        "SAR" to "Saudi riyal", "KWD" to "Kuwaiti dinar",
        "INR" to "Indian rupee", "MYR" to "Malaysian ringgit",
        "KRW" to "Korean won"
    )

    /** Every code the API serves (166) — typed codes validate
     *  against this so prose like "100 XYZ" never shows a chip. */
    val ALL_CODES: Set<String> = (
        "AED AFN ALL AMD ANG AOA ARS AUD AWG AZN BAM BBD BDT BGN BHD " +
        "BIF BMD BND BOB BRL BSD BTN BWP BYN BZD CAD CDF CHF CLF CLP " +
        "CNH CNY COP CRC CUP CVE CZK DJF DKK DOP DZD EGP ERN ETB EUR " +
        "FJD FKP FOK GBP GEL GGP GHS GIP GMD GNF GTQ GYD HKD HNL HRK " +
        "HTG HUF IDR ILS IMP INR IQD IRR ISK JEP JMD JOD JPY KES KGS " +
        "KHR KID KMF KRW KWD KYD KZT LAK LBP LKR LRD LSL LYD MAD MDL " +
        "MGA MKD MMK MNT MOP MRU MUR MVR MWK MXN MYR MZN NAD NGN NIO " +
        "NOK NPR NZD OMR PAB PEN PGK PHP PKR PLN PYG QAR RON RSD RUB " +
        "RWF SAR SBD SCR SDG SEK SGD SHP SLE SLL SOS SRD SSP STN SYP " +
        "SZL THB TJS TMT TND TOP TRY TTD TVD TWD TZS UAH UGX USD UYU " +
        "UZS VES VND VUV WST XAF XCD XCG XDR XOF XPF YER ZAR ZMW ZWG ZWL"
    ).split(" ").toSet()

    /** Typed words / symbols that mean a currency. */
    private val WORDS = mapOf(
        "dollar" to "USD", "dollars" to "USD", "ဒေါ်လာ" to "USD",
        "riyal" to "QAR", "riyals" to "QAR", "ရီယယ်" to "QAR",
        "kyat" to "MMK", "kyats" to "MMK", "ကျပ်" to "MMK",
        "baht" to "THB", "ဘတ်" to "THB",
        "euro" to "EUR", "euros" to "EUR", "ယူရို" to "EUR",
        "pound" to "GBP", "pounds" to "GBP",
        "yen" to "JPY", "ယန်း" to "JPY",
        "yuan" to "CNY", "ယွမ်" to "CNY",
        "won" to "KRW", "rupee" to "INR", "rupees" to "INR",
        "ringgit" to "MYR", "dinar" to "KWD", "dirham" to "AED"
    )

    private val SYMBOLS = mapOf(
        '$' to "USD", '€' to "EUR", '£' to "GBP", '¥' to "JPY",
        '฿' to "THB"
    )

    data class Hit(
        val amount: Double,
        val from: String,
        /** Explicit target typed by the user, or null = use default. */
        val to: String?,
        /** The matched text, for display. */
        val matched: String
    )

    private val myDigits = mapOf(
        '၀' to '0', '၁' to '1', '၂' to '2', '၃' to '3', '၄' to '4',
        '၅' to '5', '၆' to '6', '၇' to '7', '၈' to '8', '၉' to '9'
    )

    private fun codeOf(token: String): String? {
        val t = token.trim()
        if (t.length == 1) SYMBOLS[t[0]]?.let { return it }
        WORDS[t.lowercase(Locale.US)]?.let { return it }
        val upper = t.uppercase(Locale.US)
        return if (upper in ALL_CODES) upper else null
    }

    /**
     * Detect a trailing amount+currency in [beforeCursor]:
     * "100 USD", "100 USD to MMK", "100 USD MMK", "၁၀၀ ဒေါ်လာ",
     * "$100", "USD 100", "1,000.50 eur". Returns null for prose.
     */
    fun detect(beforeCursor: String): Hit? {
        val tail = beforeCursor.takeLast(48)
        // amount [currency] [(to|in|->) currency]
        val amountFirst = Regex(
            """(?<![\p{L}\p{N}.])(\d[\d,]*(?:\.\d+)?|[၀-၉][၀-၉,]*(?:\.[၀-၉]+)?)\s*([A-Za-z]{3}|[$€£¥฿]|[^\s\d,.;:!?()\[\]{}<>\"']+?)(?:\s+(?:to|in|->|→)\s*([A-Za-z]{3}|[^\s\d,.;:!?()\[\]{}<>\"']+)|\s+([A-Za-z]{3}))?\s*$""",
            RegexOption.IGNORE_CASE
        )
        amountFirst.find(tail)?.let { m ->
            val from = codeOf(m.groupValues[2])
            if (from != null) {
                val amount = parseAmount(m.groupValues[1])
                if (amount != null && amount > 0) {
                    val toToken = m.groupValues[3].ifEmpty { m.groupValues[4] }
                    val to = if (toToken.isEmpty()) null else codeOf(toToken)
                    // A typed target that is not a currency means this
                    // is prose ("100 USD tomorrow" has no match here
                    // because the tail must end at the currency).
                    if (toToken.isEmpty() || to != null) {
                        return Hit(amount, from, to, m.value.trim())
                    }
                }
            }
        }
        // currency amount: "$100", "USD 100"
        val currencyFirst = Regex(
            """(?<![\p{L}\p{N}])([$€£¥฿]|[A-Za-z]{3})\s*(\d[\d,]*(?:\.\d+)?|[၀-၉][၀-၉,]*(?:\.[၀-၉]+)?)\s*$""",
            RegexOption.IGNORE_CASE
        )
        currencyFirst.find(tail)?.let { m ->
            val from = codeOf(m.groupValues[1]) ?: return null
            val amount = parseAmount(m.groupValues[2]) ?: return null
            if (amount <= 0) return null
            return Hit(amount, from, null, m.value.trim())
        }
        return null
    }

    private fun parseAmount(raw: String): Double? {
        val latin = raw.map { myDigits[it] ?: it }.joinToString("")
        // Commas only as thousands separators.
        if (',' in latin &&
            !Regex("""\d{1,3}(,\d{3})+(\.\d+)?""").matches(latin)
        ) return null
        return latin.replace(",", "").toDoubleOrNull()
    }

    /** Target when the user typed none: the default, unless that is
     *  the source itself (QAR with QAR default converts to MMK). */
    fun resolveTarget(hit: Hit, defaultTarget: String): String {
        hit.to?.let { if (it != hit.from) return it }
        val def = defaultTarget.uppercase(Locale.US)
            .takeIf { it in ALL_CODES } ?: "QAR"
        if (def != hit.from) return def
        return if (hit.from == "MMK") "QAR" else "MMK"
    }

    /** Which source would price a pair, in precedence order. */
    enum class Source { MANUAL, SHARED, API }

    fun source(
        from: String, to: String,
        rates: Map<String, Double>, overrides: Map<String, Double>,
        shared: Map<String, Double> = emptyMap()
    ): Source? {
        if (from == to) return null
        if ((overrides["$from>$to"] ?: 0.0) > 0 ||
            (overrides["$to>$from"] ?: 0.0) > 0) return Source.MANUAL
        if ((shared["$from>$to"] ?: 0.0) > 0 ||
            (shared["$to>$from"] ?: 0.0) > 0) return Source.SHARED
        val f = rates[from] ?: return null
        val t = rates[to] ?: return null
        return if (f > 0 && t > 0) Source.API else null
    }

    /**
     * Convert [amount] from→to. [rates] are USD-based (1 USD = rate).
     * [overrides] (manual, Settings) and [shared] (Google Sheet) map
     * "FROM>TO" to a per-pair rate (1 FROM = rate TO). Precedence:
     * manual > shared > API, each including via its inverse — so a
     * sheet row QAR>MMK also prices MMK→QAR, and beats the API even
     * when the API could cross-rate the pair. Null when no source
     * knows the pair.
     */
    fun convert(
        amount: Double, from: String, to: String,
        rates: Map<String, Double>, overrides: Map<String, Double>,
        shared: Map<String, Double> = emptyMap()
    ): Double? {
        if (from == to) return amount
        overrides["$from>$to"]?.let { if (it > 0) return amount * it }
        overrides["$to>$from"]?.let { if (it > 0) return amount / it }
        shared["$from>$to"]?.let { if (it > 0) return amount * it }
        shared["$to>$from"]?.let { if (it > 0) return amount / it }
        val fromRate = rates[from] ?: return null
        val toRate = rates[to] ?: return null
        if (fromRate <= 0 || toRate <= 0) return null
        return amount / fromRate * toRate
    }

    /** Effective 1-from rate in to, for Settings display. */
    fun rate(
        from: String, to: String,
        rates: Map<String, Double>, overrides: Map<String, Double>,
        shared: Map<String, Double> = emptyMap()
    ): Double? = convert(1.0, from, to, rates, overrides, shared)

    /** Human amount: grouped, decimals only when they matter. */
    fun format(value: Double): String {
        if (value.isNaN() || value.isInfinite()) return "—"
        val abs = kotlin.math.abs(value)
        val decimals = when {
            abs >= 10000 -> 0
            abs >= 100 -> 2
            abs >= 1 -> 2
            abs >= 0.01 -> 4
            else -> 6
        }
        var s = String.format(Locale.US, "%,.${decimals}f", value)
        if ('.' in s) s = s.trimEnd('0').trimEnd('.')
        return s
    }

    fun formatRate(value: Double): String {
        if (value.isNaN() || value.isInfinite() || value <= 0) return "—"
        val abs = kotlin.math.abs(value)
        val decimals = when {
            abs >= 1000 -> 2
            abs >= 1 -> 4
            abs >= 0.01 -> 6
            else -> 8
        }
        var s = String.format(Locale.US, "%,.${decimals}f", value)
        if ('.' in s) s = s.trimEnd('0').trimEnd('.')
        return s
    }

    // ---- API response / cache codec (pure, testable) ----

    data class Rates(val rates: Map<String, Double>, val updatedUnix: Long)

    /** Parse open.er-api.com /v6/latest/USD JSON without org.json. */
    fun parseApiResponse(json: String): Rates? {
        if (!json.contains("\"result\":\"success\"") &&
            !json.contains("\"result\": \"success\"")) return null
        val updated = Regex(""""time_last_update_unix"\s*:\s*(\d+)""")
            .find(json)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val ratesStart = json.indexOf("\"rates\"")
        if (ratesStart < 0) return null
        val body = json.substring(ratesStart)
        val rates = mutableMapOf<String, Double>()
        for (m in Regex(""""([A-Z]{3})"\s*:\s*([0-9]+(?:\.[0-9]+)?(?:[eE][+-]?[0-9]+)?)""")
            .findAll(body)) {
            val v = m.groupValues[2].toDoubleOrNull() ?: continue
            if (v > 0) rates[m.groupValues[1]] = v
        }
        if (rates.size < 50 || "USD" !in rates) return null
        return Rates(rates, updated)
    }

    fun encodeRates(rates: Map<String, Double>): String =
        rates.entries.sortedBy { it.key }
            .joinToString(",") { "${it.key}=${it.value}" }

    fun decodeRates(encoded: String): Map<String, Double> {
        if (encoded.isBlank()) return emptyMap()
        val out = mutableMapOf<String, Double>()
        for (part in encoded.split(",")) {
            val kv = part.split("=", limit = 2)
            if (kv.size != 2) continue
            val v = kv[1].toDoubleOrNull() ?: continue
            if (kv[0] in ALL_CODES && v > 0) out[kv[0]] = v
        }
        return out
    }

    fun encodeOverrides(overrides: Map<String, Double>): String =
        overrides.entries.sortedBy { it.key }
            .joinToString(";") { "${it.key}=${it.value}" }

    fun decodeOverrides(encoded: String): Map<String, Double> {
        if (encoded.isBlank()) return emptyMap()
        val out = mutableMapOf<String, Double>()
        for (part in encoded.split(";")) {
            val kv = part.split("=", limit = 2)
            if (kv.size != 2) continue
            val pair = kv[0].split(">", limit = 2)
            if (pair.size != 2) continue
            if (pair[0] !in ALL_CODES || pair[1] !in ALL_CODES) continue
            if (pair[0] == pair[1]) continue
            val v = kv[1].toDoubleOrNull() ?: continue
            if (v > 0) out[kv[0]] = v
        }
        return out
    }

    // ---- Shared Google Sheet CSV (v2.26) ----

    /** One CSV line -> fields, honouring "quoted, fields" and "". */
    private fun csvFields(line: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                quoted && c == '"' && i + 1 < line.length &&
                    line[i + 1] == '"' -> { cur.append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == ',' && !quoted -> {
                    out.add(cur.toString()); cur.clear()
                }
                else -> cur.append(c)
            }
            i++
        }
        out.add(cur.toString())
        return out
    }

    /**
     * Parse the shared sheet CSV: header From,To,Rate then rows like
     * QAR,MMK,600 (gviz quotes every field). Returns "FROM>TO" ->
     * rate, or null when no valid row exists — a private sheet
     * redirects to a Google sign-in HTML page, and that (or an
     * emptied sheet) must never wipe the cached rates. Junk rows
     * (bad codes, same pair, rate <= 0 / not a number) are skipped;
     * a later row for the same pair wins. Rates may carry thousands
     * commas ("4,200" quoted, or unquoted 4,200 splitting fields).
     */
    fun parseSharedCsv(csv: String): Map<String, Double>? {
        val out = mutableMapOf<String, Double>()
        for (rawLine in csv.removePrefix("\uFEFF").lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val fields = csvFields(line)
            if (fields.size < 3) continue
            val from = fields[0].trim().uppercase(Locale.US)
            val to = fields[1].trim().uppercase(Locale.US)
            if (from !in ALL_CODES || to !in ALL_CODES) continue
            if (from == to) continue
            val rateText = fields.drop(2).joinToString(",")
                .replace(",", "").trim()
            val rate = rateText.toDoubleOrNull() ?: continue
            if (rate <= 0 || rate.isNaN() || rate.isInfinite()) continue
            out["$from>$to"] = rate
        }
        return out.ifEmpty { null }
    }

    /** Shared cache codec: same "FROM>TO=rate;…" shape as manual. */
    fun encodeShared(shared: Map<String, Double>): String =
        encodeOverrides(shared)

    fun decodeShared(encoded: String): Map<String, Double> =
        decodeOverrides(encoded)

    /** Cache is stale once it is older than the API's daily cycle. */
    fun isStale(fetchedAtMs: Long, nowMs: Long): Boolean =
        fetchedAtMs <= 0 || nowMs - fetchedAtMs > 26L * 60 * 60 * 1000

    fun needsFetch(fetchedAtMs: Long, nowMs: Long): Boolean =
        fetchedAtMs <= 0 || nowMs - fetchedAtMs > 12L * 60 * 60 * 1000

    /** Shared sheet is hand-edited, so refresh it hourly (when the
     *  chip appears) instead of on the API's 12h cycle. */
    fun needsSharedFetch(fetchedAtMs: Long, nowMs: Long): Boolean =
        fetchedAtMs <= 0 || nowMs - fetchedAtMs > 60L * 60 * 1000
}
