import com.han.linka.CurrencyLogic
import java.io.File
import kotlin.math.abs

// v2.24: currency converter chip — detect, convert, overrides,
// API parse/cache codec, stale logic, wiring.
// v2.26: shared Google Sheet rates — CSV parse, precedence
// manual > shared > API (incl. inverse), hourly shared refresh.
private var failures = 0
private fun check(name: String, cond: Boolean) {
    if (cond) println("PASS $name") else { println("FAIL $name"); failures++ }
}
private fun near(a: Double?, b: Double) = a != null && abs(a - b) < 0.001

fun main() {
    // Detect: amount first
    check("100 USD", CurrencyLogic.detect("100 USD")?.let {
        it.amount == 100.0 && it.from == "USD" && it.to == null } == true)
    check("in prose", CurrencyLogic.detect("pay 100 USD")?.from == "USD")
    check("to target", CurrencyLogic.detect("100 USD to MMK")?.to == "MMK")
    check("bare target", CurrencyLogic.detect("100 USD MMK")?.to == "MMK")
    check("lowercase", CurrencyLogic.detect("100 usd to mmk")?.to == "MMK")
    check("myanmar digits+word",
        CurrencyLogic.detect("၁၀၀ ဒေါ်လာ")?.let {
            it.amount == 100.0 && it.from == "USD" } == true)
    check("kyat word", CurrencyLogic.detect("100 ကျပ်")?.from == "MMK")
    check("dollars word", CurrencyLogic.detect("100 dollars")?.from == "USD")
    check("words both", CurrencyLogic.detect("100 dollars to kyat")?.to == "MMK")
    check("thousands+decimal",
        CurrencyLogic.detect("1,000.50 eur")?.amount == 1000.5)
    check("any api code", CurrencyLogic.detect("100 AUD")?.from == "AUD")
    check("no space", CurrencyLogic.detect("100usd")?.from == "USD")
    // Detect: currency first / symbols
    check("\$100", CurrencyLogic.detect("\$100")?.from == "USD")
    check("USD 100", CurrencyLogic.detect("USD 100")?.amount == 100.0)
    check("50 euro symbol", CurrencyLogic.detect("50€")?.from == "EUR")
    // Detect: prose rejected
    check("bad code", CurrencyLogic.detect("100 XYZ") == null)
    check("bare amount", CurrencyLogic.detect("100") == null)
    check("bare code", CurrencyLogic.detect("hello USD") == null)
    check("trailing prose", CurrencyLogic.detect("100 USD tomorrow") == null)
    check("bad target", CurrencyLogic.detect("100 USD to XYZ") == null)
    check("glued letter", CurrencyLogic.detect("a100 USD") == null)
    check("code suffix", CurrencyLogic.detect("100 USDx") == null)
    check("bad commas", CurrencyLogic.detect("10,00 USD") == null)

    // Default target resolution
    val usd = CurrencyLogic.detect("100 USD")!!
    val qar = CurrencyLogic.detect("100 QAR")!!
    val mmk = CurrencyLogic.detect("100 MMK")!!
    check("default QAR", CurrencyLogic.resolveTarget(usd, "QAR") == "QAR")
    check("QAR falls back MMK",
        CurrencyLogic.resolveTarget(qar, "QAR") == "MMK")
    check("MMK default MMK falls back QAR",
        CurrencyLogic.resolveTarget(mmk, "MMK") == "QAR")
    check("explicit wins",
        CurrencyLogic.resolveTarget(
            CurrencyLogic.detect("100 USD to THB")!!, "QAR") == "THB")

    // Convert with USD-based rates
    val rates = mapOf("USD" to 1.0, "QAR" to 3.64, "MMK" to 2098.32)
    check("100 USD->QAR",
        near(CurrencyLogic.convert(100.0, "USD", "QAR", rates, emptyMap()), 364.0))
    check("100 QAR->MMK", near(
        CurrencyLogic.convert(100.0, "QAR", "MMK", rates, emptyMap()),
        100.0 / 3.64 * 2098.32))
    check("unknown pair null",
        CurrencyLogic.convert(100.0, "USD", "THB", rates, emptyMap()) == null)
    // Manual override wins, both directions
    val ov = mapOf("QAR>MMK" to 600.0)
    check("override wins",
        near(CurrencyLogic.convert(100.0, "QAR", "MMK", rates, ov), 60000.0))
    check("override inverse",
        near(CurrencyLogic.convert(60000.0, "MMK", "QAR", rates, ov), 100.0))
    check("override without api",
        near(CurrencyLogic.convert(2.0, "QAR", "MMK", emptyMap(), ov), 1200.0))

    // Shared sheet CSV parse (v2.26): gviz quotes every field
    val csv = "\"From\",\"To\",\"Rate\"\n" +
        "\"QAR\",\"MMK\",\"600\"\n" +
        "\"USD\",\"MMK\",\"4200\"\n" +
        "\"USD\",\"QAR\",\"3.64\"\n" +
        "\"THB\",\"MMK\",\"120\"\n" +
        "\"SGD\",\"MMK\",\"3200\"\n"
    val shared = CurrencyLogic.parseSharedCsv(csv)
    check("shared csv initial rows", shared == mapOf(
        "QAR>MMK" to 600.0, "USD>MMK" to 4200.0, "USD>QAR" to 3.64,
        "THB>MMK" to 120.0, "SGD>MMK" to 3200.0))
    check("shared csv unquoted + lowercase + spaces",
        CurrencyLogic.parseSharedCsv(
            "From,To,Rate\n qar , mmk , 610 \n") ==
            mapOf("QAR>MMK" to 610.0))
    check("shared csv thousands comma quoted",
        CurrencyLogic.parseSharedCsv(
            "\"USD\",\"MMK\",\"4,200\"") ==
            mapOf("USD>MMK" to 4200.0))
    check("shared csv thousands comma unquoted",
        CurrencyLogic.parseSharedCsv("USD,MMK,4,200") ==
            mapOf("USD>MMK" to 4200.0))
    check("shared csv junk rows skipped, later row wins",
        CurrencyLogic.parseSharedCsv(
            "From,To,Rate\nXX,MMK,5\nQAR,QAR,1\nQAR,MMK,-3\n" +
                "QAR,MMK,abc\nQAR,MMK,600\nQAR,MMK,615\n\n") ==
            mapOf("QAR>MMK" to 615.0))
    check("shared csv login html rejected",
        CurrencyLogic.parseSharedCsv(
            "<!DOCTYPE html><html><head><title>Sign in</title>" +
                "</head><body>Google</body></html>") == null)
    check("shared csv empty rejected",
        CurrencyLogic.parseSharedCsv("") == null &&
            CurrencyLogic.parseSharedCsv("From,To,Rate\n") == null)
    check("shared codec round trip",
        CurrencyLogic.decodeShared(
            CurrencyLogic.encodeShared(shared!!)) == shared)
    check("shared sheet urls",
        CurrencyLogic.SHARED_CSV_URL.endsWith("/gviz/tq?tqx=out:csv") &&
            CurrencyLogic.SHARED_SHEET_URL.endsWith("/edit") &&
            CurrencyLogic.SHARED_CSV_URL.contains(
                CurrencyLogic.SHARED_SHEET_ID))

    // Precedence: manual > shared > API, inverse too
    val apiRates = mapOf("USD" to 1.0, "QAR" to 3.64, "MMK" to 2098.32)
    check("shared beats api",
        near(CurrencyLogic.convert(100.0, "QAR", "MMK",
            apiRates, emptyMap(), shared), 60000.0))
    check("shared inverse beats api",
        near(CurrencyLogic.convert(60000.0, "MMK", "QAR",
            apiRates, emptyMap(), shared), 100.0))
    check("manual beats shared",
        near(CurrencyLogic.convert(100.0, "QAR", "MMK",
            apiRates, mapOf("QAR>MMK" to 650.0), shared), 65000.0))
    check("manual inverse beats shared",
        near(CurrencyLogic.convert(65000.0, "MMK", "QAR",
            apiRates, mapOf("QAR>MMK" to 650.0), shared), 100.0))
    check("api when no shared pair",
        near(CurrencyLogic.convert(100.0, "USD", "MMK",
            apiRates, emptyMap(), mapOf("QAR>MMK" to 600.0)),
            209832.0))
    check("shared without api or manual",
        near(CurrencyLogic.convert(2.0, "THB", "MMK",
            emptyMap(), emptyMap(), shared), 240.0))
    check("source precedence",
        CurrencyLogic.source("QAR", "MMK", apiRates,
            mapOf("QAR>MMK" to 650.0), shared) ==
            CurrencyLogic.Source.MANUAL &&
        CurrencyLogic.source("QAR", "MMK", apiRates,
            emptyMap(), shared) == CurrencyLogic.Source.SHARED &&
        CurrencyLogic.source("MMK", "QAR", apiRates,
            emptyMap(), shared) == CurrencyLogic.Source.SHARED &&
        CurrencyLogic.source("USD", "MMK", apiRates,
            emptyMap(), emptyMap()) == CurrencyLogic.Source.API &&
        CurrencyLogic.source("USD", "THB", apiRates,
            emptyMap(), emptyMap()) == null)

    // Format
    check("format 364", CurrencyLogic.format(364.0) == "364")
    check("format grouped", CurrencyLogic.format(57654.32) == "57,654")
    check("format decimals", CurrencyLogic.format(1234.5) == "1,234.5")
    check("format small", CurrencyLogic.format(0.123456) == "0.1235")

    // API parse + cache codec
    val json = """{"result":"success","time_last_update_unix":1798416151,""" +
        """"base_code":"USD","rates":{"USD":1,"QAR":3.64,"MMK":2098.320629,""" +
        (1..60).joinToString(",") { "\"A${'A' + it % 26}${'A' + it / 26}\":1.5" } +
        "}}"
    val parsed = CurrencyLogic.parseApiResponse(json)
    check("api parse", parsed != null && parsed.rates["QAR"] == 3.64 &&
        parsed.updatedUnix == 1798416151L)
    check("api parse rejects error",
        CurrencyLogic.parseApiResponse("""{"result":"error"}""") == null)
    val roundTrip = CurrencyLogic.decodeRates(
        CurrencyLogic.encodeRates(rates))
    check("rates codec", roundTrip == rates)
    val ovRoundTrip = CurrencyLogic.decodeOverrides(
        CurrencyLogic.encodeOverrides(ov))
    check("overrides codec", ovRoundTrip == ov)
    check("overrides codec rejects junk",
        CurrencyLogic.decodeOverrides("QAR>QAR=2;XX>MMK=3;QAR>MMK=-1")
            .isEmpty())

    // Stale / fetch timing
    val now = 1_800_000_000_000L
    check("never fetched stale", CurrencyLogic.isStale(0, now))
    check("fresh not stale",
        !CurrencyLogic.isStale(now - 60_000, now))
    check("old stale",
        CurrencyLogic.isStale(now - 27L * 3600 * 1000, now))
    check("needs fetch after 12h",
        CurrencyLogic.needsFetch(now - 13L * 3600 * 1000, now))
    check("no fetch when fresh",
        !CurrencyLogic.needsFetch(now - 3600_000, now))
    // Shared refresh: hourly, faster than the API cycle
    check("shared never fetched needs fetch",
        CurrencyLogic.needsSharedFetch(0, now))
    check("shared fresh no fetch",
        !CurrencyLogic.needsSharedFetch(now - 59L * 60 * 1000, now))
    check("shared fetch after 1h",
        CurrencyLogic.needsSharedFetch(now - 61L * 60 * 1000, now))
    check("shared stale for old-rate label",
        CurrencyLogic.isStale(now - 27L * 3600 * 1000, now) &&
            !CurrencyLogic.isStale(now - 2L * 3600 * 1000, now))

    // Common list: exactly Han's 15, no gold
    check("common 15", CurrencyLogic.COMMON == listOf(
        "USD", "QAR", "MMK", "THB", "EUR", "GBP", "JPY", "CNY",
        "SGD", "AED", "SAR", "KWD", "INR", "MYR", "KRW"))
    check("166 codes", CurrencyLogic.ALL_CODES.size == 166)

    // Wiring
    val service = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    check("chip wired", service.contains("CurrencyLogic.detect(beforeText)") &&
        service.contains("showCurrencyPicker") &&
        service.contains("open.er-api.com/v6/latest/USD") &&
        service.contains("old rate"))
    check("shared fetch wired",
        service.contains("CurrencyLogic.SHARED_CSV_URL") &&
            service.contains("parseSharedCsv") &&
            service.contains("needsSharedFetch") &&
            service.contains("currencySharedCache") &&
            service.contains("Source.SHARED"))
    check("long-press sets default",
        service.contains("prefs.currencyDefaultTarget = code"))
    val settings = File(
        "app/src/main/java/com/han/linka/SettingsActivity.kt").readText()
    check("settings page", settings.contains("Currency converter") &&
        settings.contains("Add manual rate") &&
        settings.contains("Clear manual rates"))
    check("settings shared section",
        settings.contains("Shared rates") &&
            settings.contains("Open shared sheet") &&
            settings.contains("SHARED_SHEET_URL") &&
            settings.contains("currencySharedAt"))
    val backup = File(
        "app/src/main/java/com/han/linka/BackupLogic.kt").readText()
    check("backup allowlist", backup.contains("currency_overrides") &&
        !backup.contains("currency_rates_cache") &&
        !backup.contains("currency_shared_cache"))
    check("version 2.26", File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.26\""))

    if (failures > 0) throw AssertionError("$failures failures")
    println("CurrencyTest ALL PASS")
}
