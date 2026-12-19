package com.han.linka

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color

/** All user settings, stored in private SharedPreferences. */
class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.getSharedPreferences("linka", Context.MODE_PRIVATE)

    /** "light", "dark", or "system". */
    var themeMode: String
        get() = sp.getString(KEY_THEME, "system") ?: "system"
        set(v) = sp.edit().putString(KEY_THEME, v).apply()

    /** Accent color as an ARGB int. */
    var accent: Int
        get() = sp.getInt(KEY_ACCENT, DEFAULT_ACCENT)
        set(v) = sp.edit().putInt(KEY_ACCENT, v).apply()

    var vibration: Boolean
        get() = sp.getBoolean(KEY_VIBRATION, true)
        set(v) = sp.edit().putBoolean(KEY_VIBRATION, v).apply()

    var sound: Boolean
        get() = sp.getBoolean(KEY_SOUND, false)
        set(v) = sp.edit().putBoolean(KEY_SOUND, v).apply()

    /** Key height in dp (44..72). */
    var keyHeightDp: Int
        get() = sp.getInt(KEY_KEY_HEIGHT, 54)
        set(v) = sp.edit().putInt(KEY_KEY_HEIGHT, v.coerceIn(44, 72)).apply()

    /**
     * Gemini API key, entered by the user in Settings and kept only in this
     * app's private storage. Note: SharedPreferences is not encrypted; anyone
     * with root/unlocked-device access could read it. Use a restricted key.
     */
    var geminiApiKey: String
        get() = sp.getString(KEY_API_KEY, "") ?: ""
        set(v) = sp.edit().putString(KEY_API_KEY, v.trim()).apply()

    var geminiModel: String
        get() {
            val saved = sp.getString(KEY_MODEL, DEFAULT_MODEL) ?: DEFAULT_MODEL
            // Migrate the old built-in default to the free-tier flash-lite.
            return if (saved == "gemini-2.0-flash") DEFAULT_MODEL else saved
        }
        set(v) = sp.edit().putString(KEY_MODEL, v.trim()).apply()

    /** Gboard-style number row on top of the letter rows. */
    var numberRow: Boolean
        get() = sp.getBoolean(KEY_NUMBER_ROW, false)
        set(v) = sp.edit().putBoolean(KEY_NUMBER_ROW, v).apply()

    /** Key label size percent per language (75..150), like MBoard. */
    var labelSizeEn: Int
        get() = sp.getInt(KEY_LABEL_EN, 100)
        set(v) = sp.edit().putInt(KEY_LABEL_EN, v.coerceIn(75, 150)).apply()
    var labelSizeMy: Int
        get() = sp.getInt(KEY_LABEL_MY, 100)
        set(v) = sp.edit().putInt(KEY_LABEL_MY, v.coerceIn(75, 150)).apply()

    /** Show a one-tap Quick Paste chip for a minute after copying. */
    var quickPaste: Boolean
        get() = sp.getBoolean(KEY_QUICK_PASTE, true)
        set(v) = sp.edit().putBoolean(KEY_QUICK_PASTE, v).apply()

    /** Capitalize the first English letter of a sentence. */
    var autoCapitalize: Boolean
        get() = sp.getBoolean(KEY_AUTO_CAP, true)
        set(v) = sp.edit().putBoolean(KEY_AUTO_CAP, v).apply()


    // ---- Gboard/MBoard typing options ----
    var glideTyping: Boolean
        get() = sp.getBoolean("glide", true); set(v) = sp.edit().putBoolean("glide", v).apply()
    var keyPreview: Boolean
        get() = sp.getBoolean("key_preview", true); set(v) = sp.edit().putBoolean("key_preview", v).apply()
    var autoCorrect: Boolean
        get() = sp.getBoolean("autocorrect", true); set(v) = sp.edit().putBoolean("autocorrect", v).apply()
    var doubleSpacePeriod: Boolean
        get() = sp.getBoolean("double_space", true); set(v) = sp.edit().putBoolean("double_space", v).apply()
    var suggestions: Boolean
        get() = sp.getBoolean("suggestions", true); set(v) = sp.edit().putBoolean("suggestions", v).apply()
    var keyBorders: Boolean
        get() = sp.getBoolean("key_borders", true); set(v) = sp.edit().putBoolean("key_borders", v).apply()
    var doubleTapAlternate: Boolean
        get() = sp.getBoolean("double_tap_alt", false); set(v) = sp.edit().putBoolean("double_tap_alt", v).apply()
    /** Long-press delay ms (200..600). */
    var longPressMs: Int
        get() = sp.getInt("long_press_ms", 320); set(v) = sp.edit().putInt("long_press_ms", v.coerceIn(200, 600)).apply()
    /** 0 off, 1 left, 2 right. */
    var oneHanded: Int
        get() = sp.getInt("one_handed", 0); set(v) = sp.edit().putInt("one_handed", v.coerceIn(0, 2)).apply()
    /** Theme preset name; "default" follows light/dark + accent. */
    var themePreset: String
        get() = sp.getString("theme_preset", "default") ?: "default"
        set(v) = sp.edit().putString("theme_preset", v).apply()

    /** Selected AI Rewrite tone id (see AiClient.tones). */
    var aiTone: String
        get() = sp.getString("ai_tone", "natural") ?: "natural"
        set(v) = sp.edit().putString("ai_tone", v).apply()

    /** Computer (PC) layout included in the globe-key cycle EN/မြန်မာ/PC. */
    var pcLayoutEnabled: Boolean
        get() = sp.getBoolean("pc_layout", true); set(v) = sp.edit().putBoolean("pc_layout", v).apply()
    /** Show the F1-F12 function row on the computer layout (Fn key toggles). */
    var pcFunctionRow: Boolean
        get() = sp.getBoolean("pc_function_row", true); set(v) = sp.edit().putBoolean("pc_function_row", v).apply()

    /** Last used language/layout: "en", "my", or "pc" (computer). */
    var language: String
        get() = sp.getString(KEY_LANGUAGE, "en") ?: "en"
        set(v) = sp.edit().putString(KEY_LANGUAGE, v).apply()

    fun isDark(context: Context): Boolean = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> (context.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    companion object {
        /** Free-tier Gemini model (rate-limited, no billing needed). */
        const val DEFAULT_MODEL: String = "gemini-3.5-flash-lite"
        const val DEFAULT_ACCENT: Int = 0xFF2563EB.toInt() // muted blue
        val ACCENTS: List<Pair<String, Int>> = listOf(
            "Blue" to 0xFF2563EB.toInt(),
            "Teal" to 0xFF0F766E.toInt(),
            "Purple" to 0xFF7C3AED.toInt(),
            "Orange" to 0xFFEA580C.toInt(),
            "Pink" to 0xFFDB2777.toInt(),
            "Green" to 0xFF16A34A.toInt()
        )
        private const val KEY_THEME = "theme_mode"
        private const val KEY_ACCENT = "accent"
        private const val KEY_VIBRATION = "vibration"
        private const val KEY_SOUND = "sound"
        private const val KEY_KEY_HEIGHT = "key_height_dp"
        private const val KEY_API_KEY = "gemini_api_key"
        private const val KEY_MODEL = "gemini_model"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_NUMBER_ROW = "number_row"
        private const val KEY_LABEL_EN = "label_size_en"
        private const val KEY_LABEL_MY = "label_size_my"
        private const val KEY_QUICK_PASTE = "quick_paste"
        private const val KEY_AUTO_CAP = "auto_capitalize"
    }
}

/** Resolved colors for one keyboard render. */
data class Palette(
    val background: Int,
    val keyBackground: Int,
    val specialKeyBackground: Int,
    val keyText: Int,
    val mutedText: Int,
    val accent: Int,
    /** Soft tinted surface for active toolbar buttons / chips. */
    val accentContainer: Int,
    val onAccentContainer: Int,
    /** Hairline outline for cards and panels. */
    val outline: Int,
    val dark: Boolean,
    val onAccent: Int = Color.WHITE
) {
    companion object {
        fun of(prefs: Prefs, context: Context): Palette {
            // Named presets (Gboard-style themes); default = light/dark.
            when (prefs.themePreset) {
                "ocean" -> return Palette(0xFF0B2239.toInt(), 0xFF173A5E.toInt(), 0xFF102C49.toInt(),
                    0xFFEAF4FF.toInt(), 0xFF9FC3E8.toInt(), 0xFF38BDF8.toInt(),
                    0xFF164E7A.toInt(), 0xFFEAF4FF.toInt(), 0xFF24507A.toInt(), true)
                "forest" -> return Palette(0xFF12271C.toInt(), 0xFF1E4030.toInt(), 0xFF173325.toInt(),
                    0xFFE9F7EE.toInt(), 0xFFA3C9B2.toInt(), 0xFF34D399.toInt(),
                    0xFF1F5C40.toInt(), 0xFFE9F7EE.toInt(), 0xFF2A5440.toInt(), true)
                "sunset" -> return Palette(0xFF2B1A24.toInt(), 0xFF472A3A.toInt(), 0xFF38202E.toInt(),
                    0xFFFFF1E6.toInt(), 0xFFD9A8B8.toInt(), 0xFFFB923C.toInt(),
                    0xFF6B3249.toInt(), 0xFFFFF1E6.toInt(), 0xFF5A3A4C.toInt(), true)
                "rose" -> return Palette(0xFFF9E8EE.toInt(), 0xFFFFFFFF.toInt(), 0xFFF2CFDD.toInt(),
                    0xFF3A1F2B.toInt(), 0xFF9A6B7D.toInt(), 0xFFDB2777.toInt(),
                    0xFFF7C9DA.toInt(), 0xFF9D174D.toInt(), 0xFFF0CBD9.toInt(), false)
                "mono" -> return Palette(0xFF111111.toInt(), 0xFF2A2A2A.toInt(), 0xFF1C1C1C.toInt(),
                    0xFFF5F5F5.toInt(), 0xFFAAAAAA.toInt(), 0xFFF5F5F5.toInt(),
                    0xFF3D3D3D.toInt(), 0xFFF5F5F5.toInt(), 0xFF383838.toInt(), true,
                    onAccent = 0xFF111111.toInt())
            }
            return if (prefs.isDark(context)) Palette(
                background = 0xFF1B1C1F.toInt(),
                keyBackground = 0xFF34373D.toInt(),
                specialKeyBackground = 0xFF26282D.toInt(),
                keyText = 0xFFF1F3F5.toInt(),
                mutedText = 0xFF9BA1AB.toInt(),
                accent = prefs.accent,
                accentContainer = blend(prefs.accent, 0xFF1B1C1F.toInt(), 0.32f),
                onAccentContainer = 0xFFF1F3F5.toInt(),
                outline = 0xFF3A3D44.toInt(),
                dark = true
            ) else Palette(
                background = 0xFFE8EBF0.toInt(),
                keyBackground = 0xFFFFFFFF.toInt(),
                specialKeyBackground = 0xFFD3D9E2.toInt(),
                keyText = 0xFF1D2129.toInt(),
                mutedText = 0xFF626A77.toInt(),
                accent = prefs.accent,
                accentContainer = blend(prefs.accent, Color.WHITE, 0.16f),
                onAccentContainer = prefs.accent,
                outline = 0xFFD8DEE7.toInt(),
                dark = false
            )
        }

        /** [fg] at [ratio] over [bg], both opaque. */
        private fun blend(fg: Int, bg: Int, ratio: Float): Int {
            fun mix(a: Int, b: Int) = (a * ratio + b * (1f - ratio)).toInt()
            return Color.rgb(
                mix(Color.red(fg), Color.red(bg)),
                mix(Color.green(fg), Color.green(bg)),
                mix(Color.blue(fg), Color.blue(bg))
            )
        }
    }
}
