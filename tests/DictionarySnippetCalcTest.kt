// v2.35: Dictionary + Snippets + Calculator panels (WMKeyboard-style).
import com.han.linka.CalculatorLogic
import com.han.linka.DictionaryLogic
import com.han.linka.SnippetLogic
import java.io.File
import kotlin.math.abs

var checks = 0
var failures = 0
fun check(name: String, ok: Boolean) {
    checks++
    if (!ok) { failures++; println("FAIL: $name") }
}
fun near(name: String, actual: Double?, expected: Double) =
    check(name, actual != null && abs(actual - expected) < 1e-9)

fun main() {
    // Dictionary: normalize + word at cursor (EN + MY + selection).
    check("normalize", DictionaryLogic.normalize("  \"Hello,\" ") == "hello")
    check("normalize phrase", DictionaryLogic.normalize("faux   pas") == "faux pas")
    check("word before cursor",
        DictionaryLogic.wordAtCursor("say hello", null) == "hello")
    check("word before cursor space",
        DictionaryLogic.wordAtCursor("say hello ", null) == "hello")
    check("selection wins",
        DictionaryLogic.wordAtCursor("say hello", "world!") == "world")
    check("myanmar word",
        DictionaryLogic.wordAtCursor("ဒါ သကြား", null) == "သကြား")
    check("no word", DictionaryLogic.wordAtCursor("123 ", null) == "")

    val freeJson = """[{"word":"hello","phonetic":"/həˈləʊ/",
      "phonetics":[{"text":"/həˈloʊ/"}],
      "meanings":[{"partOfSpeech":"noun","definitions":[
        {"definition":"A greeting.","example":"Hello, everyone."}],
        "synonyms":["greeting"],"antonyms":["bye"]}],
      "license":{"name":"CC BY-SA 3.0"}}]"""
    val entry = DictionaryLogic.parseFreeDictionary(freeJson, "hello")
    check("free parse", entry != null && entry.word == "hello" &&
        entry.phonetic == "/həˈləʊ/" &&
        entry.meanings[0].definitions[0].text == "A greeting." &&
        entry.meanings[0].synonyms == listOf("greeting"))
    check("free parse junk",
        DictionaryLogic.parseFreeDictionary("{\"title\":\"No\"}", "x") == null)

    val wikiJson = """{"my":[{"partOfSpeech":"Noun","language":"Burmese",
      "definitions":[{"definition":"<a href=\"/wiki/sugar\">sugar</a>",
      "examples":["sweet"]}]}],
      "en":[{"partOfSpeech":"Noun","definitions":[
      {"definition":"English sense"}]}]}"""
    val myEntry = DictionaryLogic.parseWiktionary(wikiJson, "သကြား")
    check("wiktionary my", myEntry != null &&
        myEntry.meanings[0].definitions[0].text == "sugar")
    val enEntry = DictionaryLogic.parseWiktionary(wikiJson, "sugar")
    check("wiktionary en", enEntry != null &&
        enEntry.meanings[0].definitions[0].text == "English sense")
    check("format entry", entry != null &&
        DictionaryLogic.formatEntry(entry).contains("1. A greeting."))

    // Snippets: variables expand on insert (Han override).
    var snippets = SnippetLogic.upsert(
        emptyList(), null, "", "Hello {date} {clip}", 1000)
    check("snippet create", snippets.size == 1 &&
        snippets[0].body == "Hello {date} {clip}" &&
        snippets[0].title == "Hello {date} {clip}")
    val id = snippets[0].id
    snippets = SnippetLogic.upsert(snippets, id, "Greeting", "Hi there", 2000)
    check("snippet edit", snippets.size == 1 &&
        snippets[0].title == "Greeting" && snippets[0].body == "Hi there")
    snippets = SnippetLogic.upsert(snippets, null, "Addr", "Doha", 3000)
    check("snippet newest first", snippets[0].title == "Addr")
    check("snippet blank rejected",
        SnippetLogic.upsert(snippets, null, "x", "  ", 4000).size == 2)
    check("snippet delete",
        SnippetLogic.delete(snippets, id).size == 1)
    // 2027-01-01T00:00:00Z is a Friday.
    val expanded = SnippetLogic.expand(
        "{date} {datetime} {time} {day} {year} {clipboard} {clip} {unknown} {{date}}",
        1798761600000L, "COPIED",
        java.util.TimeZone.getTimeZone("UTC"))
    check("expand variables",
        expanded == "01-01-2027 01-01-2027 00:00 00:00 Friday 2027 COPIED COPIED " +
            "{unknown} {date}")

    // Calculator.
    near("add mul precedence", CalculatorLogic.evaluate("2+3×4"), 14.0)
    near("parens", CalculatorLogic.evaluate("(2+3)×4"), 20.0)
    near("divide", CalculatorLogic.evaluate("10÷4"), 2.5)
    near("percent", CalculatorLogic.evaluate("200×10%"), 20.0)
    near("power", CalculatorLogic.evaluate("2^10"), 1024.0)
    near("sqrt", CalculatorLogic.evaluate("√(9)+1"), 4.0)
    near("myanmar digits", CalculatorLogic.evaluate("၁၂+၃"), 15.0)
    near("unary", CalculatorLogic.evaluate("-5+3"), -2.0)
    check("div zero null", CalculatorLogic.evaluate("1÷0") == null)
    check("incomplete null", CalculatorLogic.evaluate("2+") == null)
    check("format group", CalculatorLogic.format(1234567.5) == "1,234,567.5")
    check("format int", CalculatorLogic.format(42.0) == "42")
    check("append operator replace",
        CalculatorLogic.appendKey("2+", "×") == "2×")
    check("append sqrt", CalculatorLogic.appendKey("2+", "√") == "2+√(")
    check("append square", CalculatorLogic.appendKey("9", "x²") == "9^2")
    check("append dot once", CalculatorLogic.appendKey("1.2", ".") == "1.2")
    check("negate", CalculatorLogic.appendKey("5", "+/-") == "-5")
    // v2.59: history entry must be the expression, not the State
    // object's toString ("$state.expr" template bug).
    check("history entry",
        CalculatorLogic.historyEntry("2+3", "5") == "2+3 = 5")
    check("history label normal",
        CalculatorLogic.historyLabel("2+3 = 5") == "2+3 = 5")
    check("history label legacy object entry",
        CalculatorLogic.historyLabel(
            "com.han.linka.panels.CalculatorPanel\$State@1a2b.expr = 5"
        ) == "= 5")

    // Wiring.
    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    check("panels wired", svc.contains("Panel.DICTIONARY -> buildDictionaryPanel()") &&
        svc.contains("Panel.SNIPPETS -> buildSnippetsPanel()") &&
        svc.contains("Panel.CALCULATOR -> buildCalculatorPanel()"))
    check("tools wired", svc.contains("ToolbarTool(\"dictionary\"") &&
        svc.contains("ToolbarTool(\"snippets\"") &&
        svc.contains("ToolbarTool(\"calculator\""))
    check("variable expansion wired",
        svc.contains("SnippetLogic.expand("))
    // v2.52: calculator gets extra panel height so its 5 key rows
    // are normal key height, not squashed under header+display.
    check("calculator extra height",
        svc.contains("panel == Panel.CALCULATOR -> panelHeightDp() +"))
    val calcPanel = File(
        "app/src/main/java/com/han/linka/panels/CalculatorPanel.kt").readText()
    check("calculator number keys bigger",
        calcPanel.contains("else 22f"))
    check("calculator history uses historyEntry",
        calcPanel.contains("historyEntry(state.expr, result)") &&
            !calcPanel.contains("\"\$state.expr"))
    // v2.60: clear-all button pinned beside history chips, and
    // long-press deletes a single history entry.
    check("calculator clear history button",
        calcPanel.contains("host.chip(\"Clear history\")") &&
            calcPanel.contains("state.history = emptyList()"))
    check("calculator delete single history entry",
        calcPanel.contains("setOnLongClickListener") &&
            calcPanel.contains(
                "state.history = state.history.filter { it != item }"))
    check("version 2.74",
        File("app/build.gradle.kts").readText()
            .contains("versionName = \"2.74\""))

    println("DictionarySnippetCalcTest: $checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
