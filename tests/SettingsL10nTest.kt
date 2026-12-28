import com.han.linka.SettingsL10n
import java.io.File

// v2.24: Settings language English/မြန်မာ. Technical terms stay
// English; natural sentences translate; unknown stays English.
fun main() {
    var passed = 0
    fun check(name: String, cond: Boolean) {
        if (!cond) throw AssertionError("FAIL: $name")
        passed++
    }
    fun my(s: String) = SettingsL10n.t("my", s)

    check("normalize my", SettingsL10n.normalize("my") == "my")
    check("normalize junk", SettingsL10n.normalize("xx") == "en")
    check("normalize null", SettingsL10n.normalize(null) == "en")
    check("english unchanged",
        SettingsL10n.t("en", "Check for update") == "Check for update")
    check("sentence translated",
        my("Check for update") == "Update စစ်ရန်")
    check("summary translated",
        my("Not enabled yet") == "မဖွင့်ရသေးဘူး")
    // Technical/common terms stay English (Han).
    for (term in listOf("Clipboard", "Emoji", "GIF & Stickers",
        "AI (Gemini)", "Backup", "Floating keyboard", "Toolbar",
        "PC layout", "API key", "Settings", "Appearance", "Theme",
        "Privacy", "Permissions", "About", "App update", "Voice",
        "Personal dictionary", "Currency converter", "Translate",
        "Notepad", "Sticker", "Suggestions", "Auto-correct")) {
        check("keep English: $term", my(term) == term)
    }
    check("embedded terms kept",
        my("Export backup").contains("Backup"))
    check("unknown stays English",
        my("Some brand new label") == "Some brand new label")
    check("empty", my("") == "")
    // Dynamic patterns.
    check("tools pinned", my("5 tools pinned").contains("5"))
    check("convert target", my("Convert to MMK").contains("MMK"))
    check("downloading pct", my("Downloading… 42%").contains("42%"))
    check("update available",
        my("Update available (v2.24).").contains("v2.24"))
    check("delete word keeps word",
        my("Remove \"hello\" from your personal dictionary?")
            .contains("hello"))
    check("import summary",
        my("Imported 1 saved text, 2 shortcuts, 3 notes, " +
            "4 learned words, 5 settings").contains("saved text 1"))
    check("selector label", my("Settings language")
        .contains("Settings"))
    // Wiring.
    val settings = File(
        "app/src/main/java/com/han/linka/SettingsActivity.kt").readText()
    val prefs = File(
        "app/src/main/java/com/han/linka/Prefs.kt").readText()
    val backup = File(
        "app/src/main/java/com/han/linka/BackupLogic.kt").readText()
    check("pref", prefs.contains("settings_language"))
    check("backup allowlist", backup.contains("\"settings_language\""))
    check("selector", settings.contains("Settings language") &&
        settings.contains("\"my\" to \"မြန်မာ\""))
    check("tree walk in buildUi", settings.contains("translateTree(root)"))
    check("dialogs translated", settings.contains("showTr()"))
    check("toast translated", settings.contains("tr(message)"))
    check("edit text untouched",
        settings.contains("view !is EditText"))
    check("version 2.25", File("app/build.gradle.kts").readText()
        .contains("versionName = \"2.25\""))
    println("SettingsL10nTest $passed/$passed PASS")
}
