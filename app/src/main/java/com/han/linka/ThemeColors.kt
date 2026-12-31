package com.han.linka

/**
 * Shared dark palette used by the keyboard, toolbar and all panels.
 * Values are intentionally pure constants so the visual system can
 * be regression-tested without Android framework dependencies.
 */
object LinkaDarkColors {
    const val BACKGROUND: Int = 0xFF0E1117.toInt()
    const val SURFACE: Int = 0xFF161B24.toInt()
    const val SURFACE_RAISED: Int = 0xFF1D242F.toInt()
    const val BORDER: Int = 0xFF2F3948.toInt()
    const val TEXT: Int = 0xFFEEF2F8.toInt()
    const val MUTED: Int = 0xFF919DAF.toInt()
    const val ACCENT: Int = 0xFF91ABFF.toInt()
    const val ACCENT_SURFACE: Int = 0xFF263553.toInt()
    const val ACCENT_TEXT: Int = 0xFFDCE6FF.toInt()
    const val ON_ACCENT: Int = 0xFF0D121D.toInt()
}

/**
 * Settings category colours (v2.30, Han picked the colourful
 * "rainbow category" mockup, minus its top rainbow bar): each of
 * the 5 home groups owns one hue used for its header dot/label and
 * the tinted icon chips of its rows. Pure constants so the palette
 * is regression-testable; AMOLED reuses the dark hues on black.
 */
object SettingsCategoryColors {
    data class Category(val foreground: Int, val container: Int)

    val GROUPS = listOf(
        "Keyboard", "Typing & language", "Tools", "Privacy & data", "About")

    // Coral, amber, teal, violet, magenta — dark / light pairs.
    private val DARK = listOf(
        Category(0xFFFF7A72.toInt(), 0xFF3A2329.toInt()),
        Category(0xFFF5A524.toInt(), 0xFF3A2C14.toInt()),
        Category(0xFF2DD4BF.toInt(), 0xFF123B36.toInt()),
        Category(0xFF93A5FF.toInt(), 0xFF262A4A.toInt()),
        Category(0xFFF472B6.toInt(), 0xFF3D2233.toInt())
    )
    private val LIGHT = listOf(
        Category(0xFFE5484D.toInt(), 0xFFFFECEC.toInt()),
        Category(0xFFB7791F.toInt(), 0xFFFEF3C7.toInt()),
        Category(0xFF0F766E.toInt(), 0xFFCCFBF1.toInt()),
        Category(0xFF4F46E5.toInt(), 0xFFE0E7FF.toInt()),
        Category(0xFFDB2777.toInt(), 0xFFFCE7F3.toInt())
    )

    fun forGroup(groupTitle: String, dark: Boolean): Category {
        val i = GROUPS.indexOf(groupTitle)
        val list = if (dark) DARK else LIGHT
        return list[if (i >= 0) i else 0]
    }
}
