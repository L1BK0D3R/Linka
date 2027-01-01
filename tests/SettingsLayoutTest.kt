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
    check("18 pages", Regex("Page\\(\\\"").findAll(s).count() == 18)
    // Every pre-v2.25 card still reachable.
    val cards = listOf(
        "setupWizardCard()", "setupCard()", "appearanceCard()",
        "toolbarCard()", "customizerCard()", "typingCard()",
        "personalDictionaryCard()", "currencyCard()", "floatingCard()",
        "voiceCard()", "nllbOfflineTranslationCard()", "aiCard()",
        "duckCard()", "gifCard()", "stickersCard()", "savedTextCard()",
        "shortcutsCard()", "permissionsCard()", "aboutCard()",
        "websiteCard()", "updateCard()", "backupCard()", "privacyCard()"
    )
    check("all cards kept", cards.all { s.contains(it) })
    check("setup merged",
        s.contains("listOf(setupWizardCard(), setupCard())"))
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
    check("version 2.54",
        File("app/build.gradle.kts").readText().contains("versionName = \"2.54\""))
    println("$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
