package com.han.linka

/**
 * Tool registry metadata (WM stage 2). Single source of truth for
 * toolbar tool ids, labels, groups and panel behaviour, so adding a
 * tool is data here + icon/panel wiring in the service — no scattered
 * special cases in Prefs / Settings / overflow code.
 * Android-free for JVM tests. Typing logic untouched.
 */
object ToolRegistry {

    enum class Group { TYPING, TOOLS, CREATE, SYSTEM }

    /** What system Back does while the tool's panel is open. */
    enum class BackBehavior { CLOSE_PANEL, COLLAPSE_KEYS_FIRST, HIDE_IME }

    data class Meta(
        val id: String,
        val label: String,
        val group: Group,
        /** Panel enum name in the service, null for action-only tools. */
        val panel: String?,
        /** Toolbar row stays visible while this panel is open. */
        val keepToolbar: Boolean = true,
        val backBehavior: BackBehavior = BackBehavior.CLOSE_PANEL,
        /** Settings page id for hold-to-open-settings (stage 5). */
        val settingsPage: String = "Toolbar"
    )

    val all: List<Meta> = listOf(
        Meta("clipboard", "Clipboard", Group.TYPING, "CLIPBOARD"),
        Meta("edit", "Text editing", Group.TYPING, "EDIT"),
        Meta("ai", "AI", Group.TOOLS, "AI", settingsPage = "AI (Gemini)"),
        Meta("voice", "Voice input", Group.TYPING, null,
            settingsPage = "Voice"),
        Meta("saved", "Saved", Group.TOOLS, "SAVED",
            settingsPage = "Saved & Shortcuts"),
        Meta("notepad", "Notepad", Group.TOOLS, "NOTEPAD"),
        Meta("dictionary", "Dictionary", Group.TOOLS, "DICTIONARY"),
        Meta("snippets", "Snippets", Group.TOOLS, "SNIPPETS",
            settingsPage = "Saved & Shortcuts"),
        Meta("calculator", "Calculator", Group.TOOLS, "CALCULATOR"),
        Meta("units", "Unit converter", Group.TOOLS, "UNITS"),
        Meta("translate", "Translate", Group.TOOLS, "TRANSLATE",
            settingsPage = "Offline Translation"),
        Meta("password", "Password", Group.CREATE, "PASSWORD"),
        Meta("sticker", "Sticker", Group.CREATE, "STICKER",
            settingsPage = "GIF & Stickers"),
        Meta("emoji", "Emoji", Group.CREATE, "EMOJI",
            backBehavior = BackBehavior.COLLAPSE_KEYS_FIRST,
            settingsPage = "GIF & Stickers"),
        Meta("duck", "Duck email", Group.CREATE, "DUCK",
            settingsPage = "Duck email"),
        Meta(PcToggleLogic.TOOL_ID, "PC layout", Group.SYSTEM, null,
            settingsPage = "Customize keyboard"),
        Meta("settings", "Settings", Group.SYSTEM, null)
    )

    val ids: List<String> get() = all.map { it.id }

    fun byId(id: String): Meta? = all.firstOrNull { it.id == id }

    fun label(id: String): String = byId(id)?.label ?: id

    /** Overflow (⋯) order: catalog order minus pinned. */
    fun overflowIds(pinned: List<String>): List<String> =
        ids.filter { it !in pinned }
}
