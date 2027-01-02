// v2.38: Selection actions bar (WMKeyboard-style).
import com.han.linka.SelectionActionsLogic
import com.han.linka.SelectionActionsLogic.Action
import java.io.File

var checks = 0
var failures = 0
fun check(name: String, ok: Boolean) {
    checks++
    if (!ok) { failures++; println("FAIL: $name") }
}

fun main() {
    // Nothing selected -> no bar.
    check("empty", SelectionActionsLogic.actionsFor(null, true).isEmpty())
    check("blank", SelectionActionsLogic.actionsFor("  \n ", true).isEmpty())

    // Sentence: everyday edits + share/translate/AI/note, no context
    // actions, no dictionary for a long phrase.
    val sentence = SelectionActionsLogic.actionsFor(
        "Hello world, how are you today?", hasClipboard = true)
    check("sentence core", sentence.containsAll(listOf(
        Action.SELECT_ALL, Action.COPY, Action.CUT, Action.PASTE,
        Action.DELETE, Action.SHARE, Action.TRANSLATE, Action.AI,
        Action.SAVE_NOTE)))
    check("sentence no context", !sentence.contains(Action.CALL) &&
        !sentence.contains(Action.EMAIL) && !sentence.contains(Action.OPEN) &&
        !sentence.contains(Action.DICTIONARY))
    check("select all first", sentence.first() == Action.SELECT_ALL)

    // Paste gated on clipboard.
    check("no paste without clip",
        !SelectionActionsLogic.actionsFor("hello", false)
            .contains(Action.PASTE))

    // Single word -> Dictionary; Myanmar word too.
    check("word dictionary",
        SelectionActionsLogic.actionsFor("hello", true)
            .contains(Action.DICTIONARY))
    check("myanmar dictionary",
        SelectionActionsLogic.actionsFor("သကြား", true)
            .contains(Action.DICTIONARY))
    check("two words dictionary",
        SelectionActionsLogic.actionsFor("faux pas", true)
            .contains(Action.DICTIONARY))

    // Phone: Call + Message right after Select all (WM order).
    val phone = SelectionActionsLogic.actionsFor(
        "+974 3382 9652", hasClipboard = false)
    check("phone actions", phone.take(3) == listOf(
        Action.SELECT_ALL, Action.CALL, Action.MESSAGE))
    check("phone no dictionary", !phone.contains(Action.DICTIONARY))
    check("phone digits",
        SelectionActionsLogic.phoneDigits("+974 3382-9652") ==
            "+97433829652")
    check("myanmar phone", SelectionActionsLogic.isPhone("၀၉၇၉၁၂၃၄၅၆") &&
        SelectionActionsLogic.phoneDigits("၀၉၇၉၁၂၃၄၅၆") == "0979123456")
    check("short number not phone", !SelectionActionsLogic.isPhone("12345"))
    check("date not phone", !SelectionActionsLogic.isPhone("01-01-2027") &&
        !SelectionActionsLogic.actionsFor("01-01-2027", true)
            .contains(Action.CALL))

    // Email / URL context actions.
    check("email action",
        SelectionActionsLogic.actionsFor("han@example.com", true)
            .contains(Action.EMAIL))
    check("url open",
        SelectionActionsLogic.actionsFor("https://example.com/x", true)
            .contains(Action.OPEN))
    check("www open url",
        SelectionActionsLogic.openUrl("www.example.com") ==
            "https://www.example.com")
    check("email no dictionary",
        !SelectionActionsLogic.actionsFor("han@example.com", true)
            .contains(Action.DICTIONARY))

    // Over the read cap: editor edits only, nothing reads the text.
    val huge = SelectionActionsLogic.actionsFor(
        "a".repeat(SelectionActionsLogic.MAX_READ_CHARS + 1), true)
    check("huge editor only", huge == listOf(
        Action.SELECT_ALL, Action.COPY, Action.CUT,
        Action.PASTE, Action.DELETE))

    // Labels for every action.
    check("labels", Action.values().all {
        SelectionActionsLogic.label(it).isNotEmpty() })

    // Wiring: selection callback, strip bar, privacy guards, handlers.
    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    check("onUpdateSelection wired", svc.contains("override fun onUpdateSelection("))
    check("bar wired", svc.contains("SelectionActionsLogic.actionsFor(") &&
        svc.contains("selectionActionChip("))
    check("privacy guard", svc.contains(
        "panel == Panel.KEYBOARD && !fieldLogin && !incognito()"))
    check("handlers wired", svc.contains("runSelectionAction(") &&
        svc.contains("Intent.ACTION_DIAL") &&
        svc.contains("openTranslateComposer()") &&
        svc.contains("showPanel(Panel.AI)") &&
        svc.contains("openDictionary()"))
    // v2.48: full-width strip — pinned tools yield to actions.
    check("full strip gate", svc.contains("selectionActionsWillShow()") &&
        svc.contains("selectionBarActive = selectionBar") &&
        svc.contains("if (selectionBar) emptyList()"))
    check("strip scrolls from start", svc.contains(
        "suggestionScroll?.scrollTo(0, 0)") &&
        svc.contains("isHorizontalFadingEdgeEnabled = true"))
    check("version 2.75",
        File("app/build.gradle.kts").readText()
            .contains("versionName = \"2.75\""))

    println("SelectionActionsTest: $checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
