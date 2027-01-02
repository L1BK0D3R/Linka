package com.han.linka

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color

/** All user settings, stored in private SharedPreferences. */
class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.getSharedPreferences("linka", Context.MODE_PRIVATE)

    init {
        // v2.68: purge Duck aliases learned before v2.65 from the
        // store itself on first run after update, not just hide
        // them in the getter.
        val raw = stringList("learned_email_addresses")
        val cleaned = EmailLearnLogic.suggestible(raw)
        if (cleaned != raw) {
            putStringList("learned_email_addresses", cleaned)
        }
    }

    /** "light", "dark", "amoled", or "system". */
    var themeMode: String
        get() = sp.getString(KEY_THEME, "system") ?: "system"
        set(v) = sp.edit().putString(KEY_THEME, v).apply()

    /** Settings UI language: "en" or "my" (v2.24). Settings only;
     *  the keyboard itself is unchanged. */
    var settingsLanguage: String
        get() = SettingsL10n.normalize(sp.getString("settings_language", "en"))
        set(v) = sp.edit().putString(
            "settings_language", SettingsL10n.normalize(v)).apply()

    /** Accent color as an ARGB int. */
    var accent: Int
        get() = sp.getInt(KEY_ACCENT, DEFAULT_ACCENT)
        set(v) = sp.edit().putInt(KEY_ACCENT, v).apply()

    var vibration: Boolean
        get() = sp.getBoolean(KEY_VIBRATION, true)
        set(v) = sp.edit().putBoolean(KEY_VIBRATION, v).apply()

    var sound: Boolean
        // v2 key: the old "sound" pref defaulted to false and got stored
        // for existing users, so the new default-on never reached them.
        get() = sp.getBoolean(KEY_SOUND_V2, true)
        set(v) = sp.edit().putBoolean(KEY_SOUND_V2, v).apply()

    /** Key-click volume percent (0..100). */
    var soundVolume: Int
        get() = sp.getInt(KEY_SOUND_VOLUME, 100).coerceIn(0, 100)
        set(v) = sp.edit().putInt(KEY_SOUND_VOLUME, v.coerceIn(0, 100)).apply()

    /** Key-sound pack id (v2.69, see KeySoundLogic.Pack). */
    var keySoundPack: String
        get() = KeySoundLogic.fromId(sp.getString(KEY_SOUND_PACK, null)).id
        set(v) = sp.edit().putString(
            KEY_SOUND_PACK, KeySoundLogic.fromId(v).id).apply()

    /** Key height in dp (44..72). */
    var keyHeightDp: Int
        get() = sp.getInt(KEY_KEY_HEIGHT, 54).coerceIn(44, 72)
        set(v) = sp.edit().putInt(KEY_KEY_HEIGHT, v.coerceIn(44, 72)).apply()

    /** Overall docked keyboard height percent (85..115). */
    var keyboardHeightPercent: Int
        get() = sp.getInt("keyboard_height_percent", 100).coerceIn(85, 115)
        set(v) = sp.edit().putInt(
            "keyboard_height_percent", v.coerceIn(85, 115)).apply()
    /** Horizontal key margin in dp (0..6, default 2). */
    var keySpacingHDp: Int
        get() = sp.getInt("key_spacing_h_dp", 2).coerceIn(0, 6)
        set(v) = sp.edit().putInt(
            "key_spacing_h_dp", v.coerceIn(0, 6)).apply()
    /** Vertical key margin in dp (0..6, default 3). */
    var keySpacingVDp: Int
        get() = sp.getInt("key_spacing_v_dp", 3).coerceIn(0, 6)
        set(v) = sp.edit().putInt(
            "key_spacing_v_dp", v.coerceIn(0, 6)).apply()
    /** Docked keyboard width percent (85..100). */
    var keyboardWidthPercent: Int
        get() = sp.getInt("keyboard_width_percent", 100).coerceIn(85, 100)
        set(v) = sp.edit().putInt(
            "keyboard_width_percent", v.coerceIn(85, 100)).apply()

    /** All live-customizer metrics as one validated value. */
    var customizerMetrics: KeyboardCustomizerLogic.Metrics
        get() = KeyboardCustomizerLogic.Metrics(
            keyboardHeightPercent, keyHeightDp,
            keySpacingHDp, keySpacingVDp, keyboardWidthPercent)
        set(m) {
            val v = m.validated()
            sp.edit()
                .putInt("keyboard_height_percent", v.heightPercent)
                .putInt(KEY_KEY_HEIGHT, v.keyHeightDp)
                .putInt("key_spacing_h_dp", v.spacingHDp)
                .putInt("key_spacing_v_dp", v.spacingVDp)
                .putInt("keyboard_width_percent", v.widthPercent)
                .apply()
        }

    /** Emoji suggestion for exact known words in the strip. */
    var emojiSuggestions: Boolean
        get() = sp.getBoolean("emoji_suggestions", true)
        set(v) = sp.edit().putBoolean("emoji_suggestions", v).apply()
    /** Context (learned + bundled bigram) ranking of completions. */
    var nextWordPrediction: Boolean
        get() = sp.getBoolean("next_word_prediction", true)
        set(v) = sp.edit().putBoolean("next_word_prediction", v).apply()

    /**
     * Gemini API key, entered by the user in Settings and kept only in this
     * app's private storage. Note: SharedPreferences is not encrypted; anyone
     * with root/unlocked-device access could read it. Use a restricted key.
     */
    var geminiApiKey: String
        get() = sp.getString(KEY_API_KEY, "") ?: ""
        set(v) = sp.edit().putString(KEY_API_KEY, v.trim()).apply()

    /** DuckDuckGo Email token, entered by the user in Settings and
     *  kept only in this app's private storage (not encrypted, like
     *  the Gemini key). Never hardcode a token in the app. */
    var duckEmailToken: String
        get() = sp.getString("duck_email_token", "") ?: ""
        set(v) = sp.edit().putString("duck_email_token", v.trim()).apply()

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

    /** Fingerprints of clips dismissed via the Quick Paste ✕
     *  (v2.78). Persisted so the dismissal survives IME process
     *  restarts; fingerprints only, never clip text. Not backed
     *  up — a dismissal is this device's business. */
    var dismissedQuickPaste: List<String>
        get() = stringList("dismissed_quick_paste")
        private set(v) = putStringList("dismissed_quick_paste",
            v.distinct().take(QuickPasteLogic.MAX_DISMISSED))

    fun dismissQuickPaste(text: String) {
        dismissedQuickPaste =
            QuickPasteLogic.addDismissed(dismissedQuickPaste, text)
    }

    /** OTP paste chip (v2.50): SMS/email one-time code on the
     *  toolbar. Needs SMS permission / notification access; the
     *  code itself is memory-only and never stored. */
    var otpChip: Boolean
        get() = sp.getBoolean("otp_chip", true)
        set(v) = sp.edit().putBoolean("otp_chip", v).apply()

    // ---- Currency converter (v2.23) ----
    var currencyEnabled: Boolean
        get() = sp.getBoolean("currency_enabled", true)
        set(v) = sp.edit().putBoolean("currency_enabled", v).apply()
    /** Currency the chip converts to when none is typed. */
    var currencyDefaultTarget: String
        get() = sp.getString("currency_default_target", "QAR") ?: "QAR"
        set(v) = sp.edit().putString(
            "currency_default_target", v.uppercase()).apply()
    /** Manual per-pair rates, encoded by CurrencyLogic.
     *  Wins over shared gist and API. */
    var currencyOverrides: String
        get() = sp.getString("currency_overrides", "") ?: ""
        set(v) = sp.edit().putString("currency_overrides", v).apply()
    /** Cached shared GitHub Gist rates (v2.27), encoded by
     *  CurrencyLogic. Wins over API, loses to manual. Cache only —
     *  not in Backup, refetched from the gist. */
    var currencySharedCache: String
        get() = sp.getString("currency_shared_cache", "") ?: ""
        set(v) = sp.edit().putString("currency_shared_cache", v).apply()
    /** Epoch ms the shared rates were fetched (0 = never). */
    var currencySharedAt: Long
        get() = sp.getLong("currency_shared_at", 0L)
        set(v) = sp.edit().putLong("currency_shared_at", v).apply()
    /** Cached USD-based API rates, encoded by CurrencyLogic. */
    var currencyRatesCache: String
        get() = sp.getString("currency_rates_cache", "") ?: ""
        set(v) = sp.edit().putString("currency_rates_cache", v).apply()
    /** Epoch ms the cached rates were fetched (0 = never). */
    var currencyRatesAt: Long
        get() = sp.getLong("currency_rates_at", 0L)
        set(v) = sp.edit().putLong("currency_rates_at", v).apply()

    /** Capitalize the first English letter of a sentence. */
    var autoCapitalize: Boolean
        get() = sp.getBoolean(KEY_AUTO_CAP, true)
        set(v) = sp.edit().putBoolean(KEY_AUTO_CAP, v).apply()


    // ---- Gboard/MBoard typing options ----
    var keyPreview: Boolean
        get() = sp.getBoolean("key_preview", true); set(v) = sp.edit().putBoolean("key_preview", v).apply()
    var autoCorrect: Boolean
        get() = sp.getBoolean("autocorrect", true); set(v) = sp.edit().putBoolean("autocorrect", v).apply()
    var doubleSpacePeriod: Boolean
        get() = sp.getBoolean("double_space", true); set(v) = sp.edit().putBoolean("double_space", v).apply()
    /** Add a trailing space after English punctuation. */
    var autoSpaceAfterPunctuation: Boolean
        get() = sp.getBoolean("auto_space_after_punctuation", true)
        set(v) = sp.edit().putBoolean("auto_space_after_punctuation", v).apply()
    var suggestions: Boolean
        get() = sp.getBoolean("suggestions", true); set(v) = sp.edit().putBoolean("suggestions", v).apply()
    var keyBorders: Boolean
        get() = sp.getBoolean("key_borders", true); set(v) = sp.edit().putBoolean("key_borders", v).apply()
    /** Soft wave animation when suggestion strip content changes. */
    var suggestionAnimation: Boolean
        get() = sp.getBoolean("suggestion_animation", true)
        set(v) = sp.edit().putBoolean("suggestion_animation", v).apply()
    /**
     * Toolbar customize (v1.58): ordered ids of the tools shown
     * in the main toolbar row; everything else lives in ⋯ overflow.
     * Validated against the catalog so stale ids can't break the row.
     */
    var toolbarTools: List<String>
        get() {
            if (!sp.contains("toolbar_tools")) return DEFAULT_TOOLBAR_TOOLS
            return stringList("toolbar_tools")
                .filter { it in TOOLBAR_TOOL_IDS }.distinct()
                .take(MAX_TOOLBAR_TOOLS)
        }
        set(v) = putStringList("toolbar_tools",
            v.filter { it in TOOLBAR_TOOL_IDS }.distinct()
                .take(MAX_TOOLBAR_TOOLS))

    /** Recently used toolbar tools, most recent first (v2.43). */
    var recentTools: List<String>
        get() = stringList("recent_tools")
            .filter { it in TOOLBAR_TOOL_IDS }.distinct()
        set(v) = putStringList("recent_tools",
            v.filter { it in TOOLBAR_TOOL_IDS }.distinct()
                .take(RecentToolsLogic.MAX_RECENT))

    /** Toolbar tools as round chips (Samsung-style) instead of plain icons. */
    /** Floating keyboard (default off = v1.97 docked). Frame in dp; -1 = default. */
    var floatingMode: Boolean
        get() = sp.getBoolean("floating_mode", false)
        set(v) = sp.edit().putBoolean("floating_mode", v).apply()
    var floatingFrame: FloatingLogic.Frame?
        get() {
            if (!sp.contains("floating_width_dp")) return null
            return FloatingLogic.Frame(sp.getInt("floating_x_dp", -1),
                sp.getInt("floating_y_dp", -1), sp.getInt("floating_width_dp", -1),
                sp.getInt("floating_scale", 100))
        }
        set(f) {
            if (f == null) sp.edit().remove("floating_x_dp").remove("floating_y_dp")
                .remove("floating_width_dp").remove("floating_scale").apply()
            else sp.edit().putInt("floating_x_dp", f.xDp).putInt("floating_y_dp", f.yDp)
                .putInt("floating_width_dp", f.widthDp)
                .putInt("floating_scale", f.scalePercent).apply()
        }

    var toolbarRoundChips: Boolean
        get() = sp.getBoolean("toolbar_round_chips", false)
        set(v) = sp.edit().putBoolean("toolbar_round_chips", v).apply()
    /** Toolbar tool icon size in dp (14..40, default 24 like Gboard).
     *  Wide range + button/strip scaling so changes are obvious. */
    var toolbarIconSizeDp: Int
        get() = sp.getInt("toolbar_icon_size_dp", 24).coerceIn(14, 40)
        set(v) = sp.edit().putInt(
            "toolbar_icon_size_dp", v.coerceIn(14, 40)).apply()
    /** Tasteful Keys Cafe-style key-press effect (scale + accent ring). */
    var keyPressEffect: Boolean
        get() = sp.getBoolean("key_press_effect", true)
        set(v) = sp.edit().putBoolean("key_press_effect", v).apply()
    /** Suggestion strip text size in sp (12..22, default 15). */
    var suggestionTextSizeSp: Int
        get() = sp.getInt("suggestion_text_size_sp", 15).coerceIn(12, 22)
        set(v) = sp.edit().putInt(
            "suggestion_text_size_sp", v.coerceIn(12, 22)).apply()
    /** Emoji panel cell size percent (75..150). */
    var emojiSizePercent: Int
        get() = sp.getInt("emoji_size_percent", 100).coerceIn(75, 150)
        set(v) = sp.edit().putInt("emoji_size_percent", v.coerceIn(75, 150)).apply()
    /** Key-press vibration strength percent (10..100). */
    var vibrationIntensity: Int
        get() = sp.getInt("vibration_intensity", 50).coerceIn(10, 100)
        set(v) = sp.edit().putInt("vibration_intensity", v.coerceIn(10, 100)).apply()
    /** WhatsApp: Enter inserts a new line instead of sending. */
    var whatsappEnterNewline: Boolean
        get() = sp.getBoolean("whatsapp_enter_newline", false)
        set(v) = sp.edit().putBoolean("whatsapp_enter_newline", v).apply()
    /** Auto ာ/ါ: tall ါ after ခ ဂ င ဒ ပ ဝ, short ာ otherwise. */
    var autoAa: Boolean
        get() = sp.getBoolean("auto_aa", true); set(v) = sp.edit().putBoolean("auto_aa", v).apply()
    /** Myanmar Smart Input Mode: OFF (default) = type consonant
     *  then ေ (canonical order); ON = type ေ before the consonant
     *  with smart Unicode reordering. Read per keypress. */
    var myanmarSmartInput: Boolean
        get() = sp.getBoolean("myanmar_smart_input", false)
        set(v) = sp.edit().putBoolean("myanmar_smart_input", v).apply()
    /** Long-press delay ms (200..600). */
    var longPressMs: Int
        get() = sp.getInt("long_press_ms", 320); set(v) = sp.edit().putInt("long_press_ms", v.coerceIn(200, 600)).apply()
    /** Myanmar key double-tap window in milliseconds (200..600). */
    var doubleTapWindowMs: Int
        get() = sp.getInt("double_tap_window_ms", 250)
        set(v) = sp.edit().putInt("double_tap_window_ms", v.coerceIn(200, 600)).apply()
    /** Selected AI Rewrite tone id (see AiClient.tones). */
    var aiTone: String
        get() = sp.getString("ai_tone", "natural") ?: "natural"
        set(v) = sp.edit().putString("ai_tone", v).apply()

    /** Computer (PC) layout included in the globe-key cycle EN/မြန်မာ/PC.
     *  Default OFF on fresh install (v2.12); a stored value from
     *  an existing install is kept. Toolbar PC button / Settings can
     *  turn it on, which stores true. */
    var pcLayoutEnabled: Boolean
        get() = sp.getBoolean("pc_layout", false); set(v) = sp.edit().putBoolean("pc_layout", v).apply()
    /** Language the toolbar PC button returns to when toggled off
     *  ("en" or "my"; anything else reads back as "en"). */
    var pcReturnLanguage: String
        get() = PcToggleLogic.normalizeReturn(
            sp.getString("pc_return_language", "en"))
        set(v) = sp.edit().putString(
            "pc_return_language", PcToggleLogic.normalizeReturn(v)).apply()
    /** Show the F1-F12 function row on the computer layout (Fn key toggles). */
    /** Last toolbar PC-button tap, for the Settings diagnostic. */
    var lastPcEvent: String
        get() = sp.getString("pc_event", "") ?: ""
        set(v) = sp.edit().putString("pc_event", v).apply()
    var pcFunctionRow: Boolean
        get() = sp.getBoolean("pc_function_row", true); set(v) = sp.edit().putBoolean("pc_function_row", v).apply()

    init {
        // Public repo: old GitHub update token no longer needed.
        if (sp.contains("github_token")) sp.edit().remove("github_token").apply()
        // Tenor was removed (its API is no longer issued). If the old
        // provider setting says Tenor, the stored key is a Tenor key and
        // useless for GIPHY — clear it so the built-in key takes over.
        if (sp.contains("gif_provider")) {
            val edit = sp.edit().remove("gif_provider")
            if (sp.getString("gif_provider", "") == "tenor") {
                edit.remove("gif_api_key")
            }
            edit.apply()
        }
    }

    /**
     * Optional user override for the GIPHY API key, entered in
     * Settings → GIF and kept only in private SharedPreferences.
     * Blank means: use the built-in GIPHY key below.
     */
    var gifApiKey: String
        get() = sp.getString("gif_api_key", "") ?: ""
        set(v) = sp.edit().putString("gif_api_key", v.trim()).apply()

    /** Key actually used: the user's override, else the built-in key. */
    val effectiveGifApiKey: String
        get() = gifApiKey.ifBlank { BUILT_IN_GIPHY_KEY }

    /**
     * Emoji/GIF panel height in dp, set by dragging the handle at the
     * top of the panel. 0 means "same height as the keyboard" (default).
     */
    var emojiPanelHeightDp: Int
        get() = sp.getInt("emoji_panel_height_dp", 0)
        set(v) = sp.edit().putInt(
            "emoji_panel_height_dp", if (v <= 0) 0 else v.coerceIn(180, 700)
        ).apply()

    /**
     * Emoji/GIF search results height in dp, set by dragging the
     * handle at the top of search (v2.16). 0 = default (156dp).
     * Shared by emoji + GIF search, expanded and collapsed keys.
     */
    var searchResultsHeightDp: Int
        get() = sp.getInt("search_results_height_dp", 0)
        set(v) = sp.edit().putInt(
            "search_results_height_dp",
            if (v <= 0) 0 else v.coerceIn(
                BackPreserveLogic.SEARCH_RESULTS_MIN_DP,
                BackPreserveLogic.SEARCH_RESULTS_MAX_DP)
        ).apply()

    /**
     * Per-panel height delta in dp (v2.61), set by dragging the
     * handle at the top of a tool panel. 0 = that panel's default
     * height; double-tapping the handle resets to 0.
     */
    fun panelHeightDeltaDp(panel: Panel): Int =
        PanelHeightLogic.clampedDelta(
            sp.getInt(PanelHeightLogic.prefKey(panel), 0))

    fun setPanelHeightDeltaDp(panel: Panel, deltaDp: Int) {
        sp.edit().putInt(
            PanelHeightLogic.prefKey(panel),
            PanelHeightLogic.clampedDelta(deltaDp)
        ).apply()
    }

    /** Learned word/phrase -> emoji associations (v2.62),
     *  serialised by LearnedEmojiLogic. On device + backup. */
    var learnedEmojiRaw: String
        get() = sp.getString("learned_emoji", "") ?: ""
        set(v) = sp.edit().putString("learned_emoji", v).apply()

    /** Epoch ms of the last update check; auto-checks run at
     *  most once an hour (v2.53), manual checks bypass. */
    var lastUpdateCheck: Long
        get() = sp.getLong("last_update_check", 0L)
        set(v) = sp.edit().putLong("last_update_check", v).apply()

    // ---- Emoji search + Translate (v1.36) ----
    /** Recent emoji search terms, newest first (max 8). */
    var emojiRecentSearches: List<String>
        get() = stringList("emoji_recent_searches")
        set(v) = putStringList("emoji_recent_searches", v.distinct().take(8))

    fun rememberEmojiSearch(term: String) {
        val t = term.trim().lowercase()
        if (t.length < 2) return
        emojiRecentSearches = listOf(t) + emojiRecentSearches.filter { it != t }
    }

    /** Translate source/target ISO codes ("auto" = detect, source only). */
    var translateSource: String
        get() = sp.getString("translate_source", "auto") ?: "auto"
        set(v) = sp.edit().putString("translate_source", v).apply()
    var translateTarget: String
        get() = sp.getString("translate_target", "my") ?: "my"
        set(v) = sp.edit().putString("translate_target", v).apply()

    /** Preferred translation provider: offline (on-device) or online. */
    var translateMode: String
        get() = sp.getString("translate_mode", "offline") ?: "offline"
        set(v) = sp.edit().putString("translate_mode", v).apply()

    /** Pinned translate languages (codes, pin order) — shown first. */
    var translatePinned: List<String>
        get() = stringList("translate_pinned")
        set(v) = putStringList("translate_pinned", v.distinct().take(24))

    /** Recently picked translate languages (codes, newest first). */
    var translateRecent: List<String>
        get() = stringList("translate_recent")
        set(v) = putStringList("translate_recent", v.distinct().take(8))

    fun rememberTranslateLanguage(code: String) {
        if (code == "auto") return
        translateRecent = listOf(code) + translateRecent.filter { it != code }
    }

    /** Email addresses learned only from completed email fields; kept locally. */
    var learnedEmailAddresses: List<String>
        // Filter on read too, so Duck aliases learned before v2.65
        // are never suggested again.
        get() = EmailLearnLogic.suggestible(
            stringList("learned_email_addresses"))
        private set(v) = putStringList("learned_email_addresses",
            EmailLearnLogic.suggestible(v).take(5))

    fun rememberEmailAddress(address: String) {
        val normalized = address.trim().lowercase(java.util.Locale.ROOT)
        if (!EmailLearnLogic.shouldLearn(normalized)) return
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(normalized).matches()) return
        learnedEmailAddresses = listOf(normalized) +
            learnedEmailAddresses.filterNot { it.equals(normalized, ignoreCase = true) }
    }

    /** Long-press on a learned email chip deletes it (v2.66). */
    fun forgetEmailAddress(address: String) {
        learnedEmailAddresses = learnedEmailAddresses.filterNot {
            it.equals(address.trim(), ignoreCase = true)
        }
    }

    private fun stringList(key: String): List<String> =
        (sp.getString(key, "") ?: "").split("\u0001").filter { it.isNotEmpty() }

    private fun putStringList(key: String, values: List<String>) =
        sp.edit().putString(key, values.joinToString("\u0001")).apply()

    // ---- Password generator (v1.52) ----
    var passwordLength: Int
        get() = sp.getInt("password_length", 16)
        set(v) = sp.edit().putInt("password_length", v.coerceIn(8, 64)).apply()
    var passwordNumbers: Boolean
        get() = sp.getBoolean("password_numbers", true)
        set(v) = sp.edit().putBoolean("password_numbers", v).apply()
    var passwordSymbols: Boolean
        get() = sp.getBoolean("password_symbols", true)
        set(v) = sp.edit().putBoolean("password_symbols", v).apply()
    var passwordUppercase: Boolean
        get() = sp.getBoolean("password_uppercase", true)
        set(v) = sp.edit().putBoolean("password_uppercase", v).apply()
    /** Optional age limit for unpinned clipboard entries: 0, 1 or 24 hours. */
    var clipboardExpiryHours: Int
        get() = sp.getInt("clipboard_expiry_hours", 0).let {
            if (it == 1 || it == 24) it else 0
        }
        set(v) = sp.edit().putInt(
            "clipboard_expiry_hours", v.takeIf { it == 1 || it == 24 } ?: 0
        ).apply()

    /** Last used language/layout: "en", "my", or "pc" (computer). */
    var language: String
        get() = sp.getString(KEY_LANGUAGE, "en") ?: "en"
        set(v) = sp.edit().putString(KEY_LANGUAGE, v).apply()

    fun isDark(context: Context): Boolean = when (themeMode) {
        "dark", "amoled" -> true
        "light" -> false
        else -> (context.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    companion object {
        /** Free-tier Gemini model (rate-limited, no billing needed). */
        const val DEFAULT_MODEL: String = "gemini-3.5-flash-lite"

        /**
         * Built-in GIPHY API key, embedded at the app owner's direction
         * so GIF search works out of the box. A user key entered in
         * Settings → GIF overrides it.
         */
        const val BUILT_IN_GIPHY_KEY: String = "QohR9GkuLFxIkfyuFoMCVdzAMenozG4o"
        const val DEFAULT_ACCENT: Int = 0xFF91ABFF.toInt() // muted blue
        /** All customizable toolbar tools, in catalog order. */
        val TOOLBAR_TOOL_IDS: List<String> = ToolRegistry.ids
        // PC is not pinned by default; it remains in the overflow menu
        // until the user pins or reorders it.
        val DEFAULT_TOOLBAR_TOOLS: List<String> =
            listOf("clipboard", "edit", "ai", "voice")
        const val MAX_TOOLBAR_TOOLS = 8
        val ACCENTS: List<Pair<String, Int>> = listOf(
            "Blue" to 0xFF91ABFF.toInt(),
            "Teal" to 0xFF0F766E.toInt(),
            "Purple" to 0xFF7C3AED.toInt(),
            "Orange" to 0xFFEA580C.toInt(),
            "Pink" to 0xFFDB2777.toInt(),
            "Green" to 0xFF16A34A.toInt()
        )
        private const val KEY_THEME = "theme_mode"
        private const val KEY_ACCENT = "accent"
        private const val KEY_VIBRATION = "vibration"
        private const val KEY_SOUND_V2 = "sound_v2"
        private const val KEY_SOUND_VOLUME = "sound_volume"
        private const val KEY_SOUND_PACK = "key_sound_pack"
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
        /** Default accent deepened for light-theme contrast (v2.20). */
        const val LIGHT_DEFAULT_ACCENT: Int = 0xFF3B5BDB.toInt()

        fun of(prefs: Prefs, context: Context): Palette =
            builtin(prefs, context)

        private fun builtin(prefs: Prefs, context: Context): Palette {
            // The same Linka charcoal + periwinkle palette is shared
            // by the keyboard, toolbar and every panel. AMOLED keeps
            // its pure-black base while using the same raised surfaces.
            if (prefs.themeMode == "amoled") return Palette(
                background = Color.BLACK,
                keyBackground = LinkaDarkColors.SURFACE,
                specialKeyBackground = LinkaDarkColors.SURFACE_RAISED,
                keyText = LinkaDarkColors.TEXT,
                mutedText = LinkaDarkColors.MUTED,
                accent = prefs.accent,
                accentContainer = if (prefs.accent == Prefs.DEFAULT_ACCENT)
                    LinkaDarkColors.ACCENT_SURFACE
                    else blend(prefs.accent, Color.BLACK, 0.32f),
                onAccentContainer = if (prefs.accent == Prefs.DEFAULT_ACCENT)
                    LinkaDarkColors.ACCENT_TEXT else LinkaDarkColors.TEXT,
                outline = LinkaDarkColors.BORDER,
                dark = true,
                onAccent = if (prefs.accent == Prefs.DEFAULT_ACCENT)
                    LinkaDarkColors.ON_ACCENT else Color.WHITE
            )
            return if (prefs.isDark(context)) Palette(
                background = LinkaDarkColors.BACKGROUND,
                keyBackground = LinkaDarkColors.SURFACE,
                specialKeyBackground = LinkaDarkColors.SURFACE_RAISED,
                keyText = LinkaDarkColors.TEXT,
                mutedText = LinkaDarkColors.MUTED,
                accent = prefs.accent,
                accentContainer = if (prefs.accent == Prefs.DEFAULT_ACCENT)
                    LinkaDarkColors.ACCENT_SURFACE
                    else blend(prefs.accent, LinkaDarkColors.BACKGROUND, 0.32f),
                onAccentContainer = if (prefs.accent == Prefs.DEFAULT_ACCENT)
                    LinkaDarkColors.ACCENT_TEXT else LinkaDarkColors.TEXT,
                outline = LinkaDarkColors.BORDER,
                dark = true,
                onAccent = if (prefs.accent == Prefs.DEFAULT_ACCENT)
                    LinkaDarkColors.ON_ACCENT else Color.WHITE
            ) else {
                // Light theme (v2.20): the default periwinkle accent
                // (#91ABFF) is only ~1.7:1 on the light background, so
                // active tools/chips washed out. Use a deeper blue of
                // the same hue (~5.7:1 on white keys, ~4.4:1 on the
                // background) for the default accent; user-picked
                // accents are already saturated/dark and stay as-is.
                val lightAccent = if (prefs.accent == Prefs.DEFAULT_ACCENT)
                    LIGHT_DEFAULT_ACCENT else prefs.accent
                Palette(
                    background = 0xFFDDE2E9.toInt(),
                    keyBackground = 0xFFFFFFFF.toInt(),
                    specialKeyBackground = 0xFFC8CFD9.toInt(),
                    keyText = 0xFF1D2129.toInt(),
                    mutedText = 0xFF626A77.toInt(),
                    accent = lightAccent,
                    accentContainer = blend(lightAccent, Color.WHITE, 0.16f),
                    onAccentContainer = lightAccent,
                    outline = 0xFFD8DEE7.toInt(),
                    dark = false
                )
            }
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
