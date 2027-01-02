package com.han.linka

/** Panels the keyboard frame can show. */
enum class Panel {
    KEYBOARD, TOOLS, CLIPBOARD, EMOJI, AI, SAVED, EDIT, TRANSLATE,
    STICKER, PASSWORD, DUCK, NOTEPAD, DICTIONARY, SNIPPETS, CALCULATOR, UNITS
}

enum class Shift { OFF, ONCE, CAPS }

/**
 * Single UI state (WM stage 4, gradual): the core keyboard state
 * lives in one immutable data class, updated via copy() — instead
 * of scattered vars. The service exposes the old property names as
 * delegates onto this, so call sites (and typing logic) are
 * unchanged. More fields migrate here stage by stage.
 */
data class KeyboardUiState(
    val panel: Panel = Panel.KEYBOARD,
    /** "en", "my", or "pc". */
    val language: String = "en",
    val shift: Shift = Shift.OFF,
    val symbolsLayer: Boolean = false,
    val capsLock: Boolean = false,
    /** Sticky PC modifiers: 0 off, 1 latched, 2 locked. */
    val ctrlState: Int = 0,
    val altState: Int = 0
) {
    val pcMode: Boolean get() = language == "pc"
    val shifted: Boolean get() = shift != Shift.OFF
}
