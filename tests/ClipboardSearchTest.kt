// v2.74: clipboard panel search.
import com.han.linka.ClipboardSearchLogic
import java.io.File

var checks = 0
var failures = 0
fun check(name: String, ok: Boolean) {
    checks++
    if (!ok) { failures++; println("FAIL: $name") }
}

fun main() {
    val s = ClipboardSearchLogic
    // Matching rules.
    check("blank matches all", s.matches("anything", null, ""))
    check("spaces match all", s.matches("anything", null, "   "))
    check("substring", s.matches("hello world", null, "ell"))
    check("case insensitive", s.matches("Hello World", null, "WORLD"))
    check("no match", !s.matches("hello", null, "bye"))
    check("multi token AND", s.matches("hello big world", null, "hello world"))
    check("multi token one missing",
        !s.matches("hello world", null, "hello mars"))
    check("token order free", s.matches("world hello", null, "hello world"))
    check("extra spaces in query", s.matches("hello world", null, "  hello   world "))
    check("myanmar substring", s.matches("ကျေးဇူး တင်ပါတယ်", null, "ကျေးဇူး"))
    check("url fragment",
        s.matches("https://example.com/path", null, "example.com"))
    check("photo matches photo", s.matches("", "content://x/1", "photo"))
    check("photo matches image", s.matches("", "content://x/1", "image"))
    check("photo no text match", !s.matches("", "content://x/1", "hello"))
    check("text entry not photo", !s.matches("hello", null, "photo"))

    // Filter preserves order (pinned first stays pinned first).
    data class E(val text: String, val img: String? = null)
    val entries = listOf(
        E("pinned hello"), E("bye"), E("", "content://x/1"), E("hello again"))
    check("filter blank identity",
        s.filter(entries, "", { it.text }, { it.img }) == entries)
    check("filter hello",
        s.filter(entries, "hello", { it.text }, { it.img })
            .map { it.text } == listOf("pinned hello", "hello again"))
    check("filter photo",
        s.filter(entries, "photo", { it.text }, { it.img }).size == 1)
    check("filter none",
        s.filter(entries, "zzz", { it.text }, { it.img }).isEmpty())

    // Wiring: search field, capture routing, split keys, back.
    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt")
        .readText()
    check("search field enum", svc.contains("enum class SearchField { EMOJI, GIF, LANG, DICT, CLIP }"))
    check("capture active", svc.contains("noteCapture || dictCapture || clipSearchCapture"))
    check("active field", svc.contains("clipSearchCapture -> SearchField.CLIP"))
    check("commit routes", svc.contains("clipSearchCapture -> insertIntoSearch(SearchField.CLIP, text, false)"))
    check("commitChar routes", svc.contains("clipSearchCapture -> insertIntoSearch(SearchField.CLIP, output, true)"))
    check("space routes", svc.contains("clipSearchCapture ->\n                            insertIntoSearch(SearchField.CLIP, \" \", false)"))
    check("delete routes", svc.contains("clipSearchCapture -> deleteSearchOne(SearchField.CLIP)"))
    check("delete word routes", svc.contains("clipSearchCapture -> deleteSearchWord(SearchField.CLIP)"))
    check("enter exits search", svc.contains("exitClipboardSearch(keepQuery = true)"))
    check("keys under panel", svc.contains("panel == Panel.CLIPBOARD && clipSearchMode -> true"))
    check("search row hint", svc.contains("hint = \"Search clipboard\""))
    // v2.74: field must set palette text/hint colours (default
    // EditText colour was invisible on the dark key background).
    check("search text colour",
        svc.contains("hint = \"Search clipboard\"\n            setTextColor(palette.keyText)\n            setHintTextColor(palette.mutedText)"))
    check("search colour refresh",
        svc.contains("clipSearchField?.apply {\n            setTextColor(palette.keyText)\n            setHintTextColor(palette.mutedText)"))
    check("live filter", svc.contains("ClipboardSearchLogic.filter("))
    check("no results text", svc.contains("No clipboard entries match"))
    check("clear hidden while searching",
        svc.contains("if (entries.isEmpty() || clipQuery.isNotBlank()) null"))
    check("leaving clears capture",
        svc.contains("if (target != Panel.CLIPBOARD && clipSearchCapture)"))
    check("no forced english", !svc.contains("enterClipboardSearch() {\n        searchKeysCollapsed = false\n        clipSearchMode = true\n        clipSearchCapture = true\n        setSearchQuery(SearchField.CLIP, clipQuery)\n        forceEnglishForSearch()"))
    check("version 2.82",
        File("app/build.gradle.kts").readText()
            .contains("versionName = \"2.82\""))

    println("ClipboardSearchTest: $checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
