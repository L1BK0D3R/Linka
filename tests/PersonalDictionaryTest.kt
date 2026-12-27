import com.han.linka.PersonalDictionaryLogic
import java.io.File

private var failures = 0
private fun check(name: String, cond: Boolean) {
    if (!cond) { failures++; println("FAIL: $name") }
}

fun main() {
    // Validation
    check("valid word", PersonalDictionaryLogic.validate("  Linka ") == "Linka")
    check("myanmar word", PersonalDictionaryLogic.validate("လင်္ကာ") == "လင်္ကာ")
    check("too short", PersonalDictionaryLogic.validate("a") == null)
    check("space rejected", PersonalDictionaryLogic.validate("two words") == null)
    check("blank rejected", PersonalDictionaryLogic.validate("  ") == null)

    // Entries: custom first, dedupe, search
    val e = PersonalDictionaryLogic.entries(
        learned = listOf("apple", "Banana", "custom1"),
        custom = listOf("Custom1", "zebra"))
    check("custom first", e.map { it.word } ==
        listOf("Custom1", "zebra", "apple", "Banana"))
    check("custom flags", e.map { it.custom } ==
        listOf(true, true, false, false))
    check("search filter", PersonalDictionaryLogic.entries(
        listOf("apple", "apricot"), listOf("banana"), "ap")
        .map { it.word } == listOf("apple", "apricot"))
    check("search case-insensitive", PersonalDictionaryLogic.entries(
        listOf("Apple"), emptyList(), "APP").size == 1)
    check("search no match", PersonalDictionaryLogic.entries(
        listOf("apple"), emptyList(), "zz").isEmpty())

    // Rename keeps position, drops duplicates
    check("rename in place", PersonalDictionaryLogic.renamed(
        listOf("a1", "b2", "c3"), "b2", "bb") == listOf("a1", "bb", "c3"))
    check("rename dedupes", PersonalDictionaryLogic.renamed(
        listOf("a1", "b2"), "a1", "b2") == listOf("b2"))
    check("rename missing prepends", PersonalDictionaryLogic.renamed(
        listOf("a1"), "zz", "new") == listOf("new", "a1"))

    // Wiring
    val settings = File(
        "app/src/main/java/com/han/linka/SettingsActivity.kt").readText()
    check("settings page", "\"Personal dictionary\"" in settings &&
        "personalDictionaryCard()" in settings)
    check("search field", "Search words" in settings)
    check("edit dialog", "showEditPersonalWordDialog" in settings)
    check("old dialog gone", "showPersonalDictionaryDialog" !in settings)
    val stores = File(
        "app/src/main/java/com/han/linka/Stores.kt").readText()
    check("custom store", "custom_words" in stores &&
        "fun addCustom" in stores && "fun rename" in stores)
    val features = File(
        "app/src/main/java/com/han/linka/Features.kt").readText()
    check("backup custom words", "\"customWords\"" in features)
    check("version 2.22", File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.22\""))

    if (failures > 0) {
        println("PersonalDictionaryTest: $failures FAILURES")
        kotlin.system.exitProcess(1)
    }
    println("PersonalDictionaryTest: ALL PASS")
}
