// v2.25: Settings regroup — 5 groups / 18 rows, no duplicate
// Quick-access tiles, Getting started merged into Setup,
// App update merged into About, nothing lost.
import java.io.File

var checks = 0
var failures = 0
fun check(name: String, ok: Boolean) {
    checks++
    if (!ok) { failures++; println("FAIL: $name") }
}

fun main() {
    val s = File("app/src/main/java/com/han/linka/SettingsActivity.kt").readText()
    val groups = listOf(
        "\"Keyboard\" to listOf(",
        "\"Typing & language\" to listOf(",
        "\"Tools\" to listOf(",
        "\"Privacy & data\" to listOf(",
        "\"About\" to listOf(\"About\")"
    )
    check("5 groups", groups.all { s.contains(it) })
    check("old groups gone",
        !s.contains("\"Keyboard setup\" to") &&
        !s.contains("\"Personalization\" to") &&
        !s.contains("\"AI & language\" to") &&
        !s.contains("\"Tools & shortcuts\" to") &&
        !s.contains("\"Toolbar\" to listOf(\"Toolbar\")"))
    check("no quick access duplicates",
        !s.contains("Quick access") && !s.contains("quickAccessTile"))
    check("19 pages (18 home rows + keyboard test)", Regex("Page\\(\\\"").findAll(s).count() == 19)
    // Every pre-v2.25 card still reachable.
    val cards = listOf(
        "setupWizardCard()", "appearanceCard()",
        "toolbarCard()", "customizerCard()", "typingCard()",
        "personalDictionaryCard()", "currencyCard()", "floatingCard()",
        "voiceCard()", "nllbOfflineTranslationCard()", "aiCard()",
        "duckCard()", "gifCard()", "stickersCard()", "savedTextCard()",
        "shortcutsCard()", "permissionsCard()", "aboutCard()",
        "websiteCard()", "updateCard()", "backupCard()", "privacyCard()"
    )
    check("all cards kept", cards.all { s.contains(it) })
    check("setup no duplicated bottom card",
        s.contains("listOf(setupWizardCard())") &&
            !s.contains("setupCard()"))
    check("about merged",
        s.contains("listOf(aboutCard(), websiteCard(), updateCard())"))
    check("old page aliases resolve",
        s.contains("\"Getting started\" -> \"Setup\"") &&
        s.contains("\"App update\" -> \"About\"") &&
        s.contains("resolveSettingsPage"))
    check("search matches group title",
        s.contains("entry.groupTitle"))
    val groupsBlock = s.substring(s.indexOf("val groups = listOf("))
    check("currency under Tools, voice under Typing",
        groupsBlock.indexOf("\"Tools\"") < groupsBlock.indexOf("\"Currency converter\"") &&
        groupsBlock.indexOf("\"Typing & language\"") < groupsBlock.indexOf("\"Voice\"") &&
        groupsBlock.indexOf("\"Voice\"") < groupsBlock.indexOf("\"Tools\""))
    check("version 2.81",
        File("app/build.gradle.kts").readText().contains("versionName = \"2.81\""))
    // v2.68: keyboard test FAB + page with every input type.
    check("test FAB", s.contains("Keyboard test FAB") &&
        s.contains("currentPage = \"Keyboard test\""))
    check("test fields", listOf(
        "TYPE_TEXT_VARIATION_EMAIL_ADDRESS",
        "TYPE_TEXT_VARIATION_PASSWORD",
        "TYPE_CLASS_NUMBER", "TYPE_CLASS_PHONE",
        "smsOTPCode", "TYPE_TEXT_FLAG_MULTI_LINE",
        "IME_ACTION_SEARCH", "TYPE_TEXT_VARIATION_URI"
    ).all { s.contains(it) })
    println("$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
