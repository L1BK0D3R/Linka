package com.han.linka

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.MotionEvent
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.ImageView
import android.widget.Toast
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri

/**
 * Keyboard setup + settings. Programmatic framework Views (dependency-free).
 * Material You / Material 3 settings (Han): dynamic colour from the
 * system tonal palettes on Android 12+ (falling back to the chosen
 * keyboard accent below that), M3 shapes and components built as
 * classic Views — filled/tonal pill buttons, M3 switches and
 * sliders, segmented buttons, outlined text fields, surface-container
 * cards, a search bar and list rows with state-layer ripples.
 * Layout stays Gboard-like: no keyboard preview on top of the app,
 * grouped section rows open preference sub-pages, back returns home
 * to the same scroll position, and the live keyboard preview lives
 * only inside Appearance.
 */
class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    // In-app update state (kept across buildUi() rebuilds on resume).
    private var nllbDownloading = false
    private var nllbDownloadThread: Thread? = null
    private var updateStatus: String? = null
    private var updateRelease: Updater.Release? = null
    private var updateBusy = false
    private var downloadedApk: java.io.File? = null
    private var updateStatusView: TextView? = null
    // Download progress button (v1.49): while downloading, the
    // download button itself fills with progress and shows %.
    private var updateDownloading = false
    private var downloadPct = 0
    private var downloadFillView: View? = null
    private var downloadSpacerView: View? = null
    private var downloadLabelView: TextView? = null
    private var updatePromptShowing = false
    // Avoid a duplicate check on the initial onResume after onCreate.
    // Every later foreground entry triggers a fresh automatic check.
    private var sessionPromptedCode = 0L
    private var hasCompletedInitialResume = false
    // Polished update dialog (v1.51) live views, updated during download.
    private var updateDialog: AlertDialog? = null
    private var dialogStatusView: TextView? = null
    private var dialogActionArea: LinearLayout? = null
    private var dialogFillView: View? = null
    private var dialogSpacerView: View? = null
    private var dialogLabelView: TextView? = null
    private var dark = false
    private var bg = 0
    private var card = 0
    private var field = 0
    private var fg = 0
    private var muted = 0
    private var divider = 0
    // Material 3 colour roles, resolved in buildUi() from the system
    // dynamic-colour tonal palettes (Android 12+) or the accent.
    private var primary = 0
    private var onPrimary = 0
    private var primaryContainer = 0
    private var onPrimaryContainer = 0
    private var secondaryContainer = 0
    private var onSecondaryContainer = 0
    private var outlineColor = 0
    private var scrollView: ScrollView? = null
    // Sub-page navigation: null = home list, else the open section label.
    // Kept across buildUi() rebuilds (resume, theme change, saves).
    private var currentPage: String? = null
    private var snippetEditingId: Long? = null
    // Model/API setup pages opened from the first-run checklist return to it.
    private var returnToWizard = false
    // Scroll position per page ("" = home list), so opening a section
    // and coming back lands where you left the list, not at the top.
    private val scrollPositions = mutableMapOf<String, Int>()
    // Page the current scrollView belongs to (currentPage may already
    // have changed by the time buildUi() captures the old scroll).
    private var builtPage: String? = null
    private var hasBuilt = false
    private var previewView: KeyboardPreviewView? = null
    private var appearancePreviewMode = "en"
    // Live customizer draft (unsaved until Apply).
    private var customizerDraft: KeyboardCustomizerLogic.Metrics? = null
    private var customizerMyanmar = false
    // Backup export password chosen in the popup, used once when
    // the file picker returns, then cleared.
    private var pendingExportPassword: String? = null

    /** Keeps the one-time backup password in memory across picker rotation. */
    private data class BackupExportRetainedState(val password: String?)

    override fun onRetainNonConfigurationInstance(): Any =
        BackupExportRetainedState(pendingExportPassword)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        pendingExportPassword =
            (lastNonConfigurationInstance as? BackupExportRetainedState)?.password
        // Remove the old SMaLL-100 model directory as part of the NLLB-only migration.
        Thread { NllbModelManager.removeLegacySmallModel(applicationContext) }.start()
        currentPage = SetupGateLogic.openingPage(
            enabled = isKeyboardEnabled(),
            selected = isKeyboardSelected(),
            requestedPage = resolveSettingsPage(
                intent.getStringExtra("settings_page")),
            wizardCompleted = getSharedPreferences("linka", MODE_PRIVATE)
                .getBoolean("setup_wizard_completed", false))
        buildUi()
        maybeRequestMic()
        UpdateNotifier.scheduleHourly(this)
        FcmUpdates.subscribe(this)
        maybeAutoCheckUpdate()
    }

    /** Auto-check at most once an hour (v2.53; was every app
     *  entry). Manual checks bypass the throttle, and automatic
     *  failures stay silent. A found update also posts the
     *  notification with its Download action. */
    private fun maybeAutoCheckUpdate() {
        if (UpdateNotifier.dueForCheck(prefs.lastUpdateCheck,
                System.currentTimeMillis())) {
            checkForUpdate(manual = false)
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        currentPage = SetupGateLogic.openingPage(
            enabled = isKeyboardEnabled(),
            selected = isKeyboardSelected(),
            requestedPage = resolveSettingsPage(
                intent.getStringExtra("settings_page")),
            wizardCompleted = getSharedPreferences("linka", MODE_PRIVATE)
                .getBoolean("setup_wizard_completed", false))
        buildUi()
        maybeRequestMic()
    }

    /** Keyboard mic button sends us here when permission is missing. */
    private fun maybeRequestMic() {
        if (intent?.getBooleanExtra("request_mic", false) == true &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            intent.removeExtra("request_mic")
            requestMic()
        }
    }

    override fun onResume() {
        super.onResume()
        // Setup/permission status may have changed in system settings.
        if (::prefs.isInitialized) {
            buildUi()
            if (hasCompletedInitialResume) {
                maybeAutoCheckUpdate()
            } else {
                // onCreate already started the cold-launch check.
                hasCompletedInitialResume = true
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_MIC) {
            val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
            toast(if (granted) "Microphone permission granted"
                  else "Microphone permission denied — voice input stays off")
            buildUi()
        }
        if (requestCode == REQ_SMS_OTP) {
            val granted = smsOtpGranted()
            toast(if (granted) "SMS OTP permission granted"
                  else "SMS OTP permission denied — OTP chip stays off for SMS")
            buildUi()
        }
        if (requestCode == REQ_NOTIFICATIONS) {
            val granted = notificationsGranted()
            toast(if (granted) "Update notifications on"
                  else "Notifications denied — update notices stay off")
            // Granting permission must surface a pending update
            // now, not after the hourly stamp expires (v2.56).
            if (granted) {
                UpdateNotifier.scheduleHourly(this)
                UpdateNotifier.checkInBackground(this, force = true)
            }
            buildUi()
        }
        if (requestCode == REQ_PHOTOS) {
            val granted = grantResults.any { it == PackageManager.PERMISSION_GRANTED }
            toast(if (granted) "Photos permission granted"
                  else "Photos permission denied — photo paste still works from clipboard")
            buildUi()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) {
            if (requestCode == REQ_EXPORT) pendingExportPassword = null
            return
        }
        when (requestCode) {
            REQ_EXPORT -> {
                val password = pendingExportPassword
                pendingExportPassword = null
                Thread {
                    try {
                        contentResolver.openOutputStream(uri)?.use {
                            it.write(Backup.export(this, password)
                                .toByteArray(Charsets.UTF_8))
                        } ?: throw IllegalStateException("Could not open file")
                        runOnUiThread {
                            toast(if (password.isNullOrBlank())
                                "Backup exported (API keys not included)"
                            else "Backup exported (API keys encrypted)")
                        }
                    } catch (e: Exception) {
                        runOnUiThread { toast("Backup export failed — check available storage and try again.") }
                    }
                }.start()
            }
            REQ_IMPORT -> Thread {
                try {
                    val text = contentResolver.openInputStream(uri)?.bufferedReader()
                        ?.use { it.readText() }
                        ?: throw IllegalStateException("Could not read file")
                    if (Backup.hasEncryptedSecrets(text)) {
                        // Popup only when the file has encrypted keys.
                        runOnUiThread { showImportPasswordDialog(text) }
                    } else {
                        val summary = Backup.import(this, text)
                        runOnUiThread { toast(summary); buildUi() }
                    }
                } catch (e: Exception) {
                    runOnUiThread { toast("Invalid backup file — choose a Linka JSON export.") }
                }
            }.start()
            REQ_STICKER -> Thread {
                try {
                    StickerStore.createFromUri(this, uri)
                    runOnUiThread { toast("Sticker created — open the Sticker panel on the keyboard"); buildUi() }
                } catch (e: Exception) {
                    runOnUiThread { toast("Could not create sticker — choose a valid image and try again.") }
                }
            }.start()
        }
    }

    // ------------------------------------------------------------------ UI
    private data class Page(
        val label: String, val icon: Icon, val summary: String,
        val keywords: String, val build: () -> List<View>
    )

    /** Old page names (pre-v2.25 merges) still resolve. */
    private fun resolveSettingsPage(target: String?): String? {
        val mapped = when (target) {
            "Getting started" -> "Setup"
            "App update" -> "About"
            else -> target
        }
        return mapped?.takeIf { t -> pages().any { it.label == t } }
    }

    private fun pages(): List<Page> {
        val setupSummary = when {
            isKeyboardEnabled() && isKeyboardSelected() ->
                "Enabled • မြန်မာ & English"
            isKeyboardEnabled() -> "Enabled • switch to use it"
            else -> "Not enabled yet"
        }
        val themeName = prefs.themeMode.replaceFirstChar { it.uppercase() }
        val accentName = Prefs.ACCENTS.firstOrNull { it.second == prefs.accent }
            ?.first ?: "Custom"
        val typingBits = listOfNotNull(
            if (prefs.autoCorrect) "Auto-correct" else null,
            if (prefs.suggestions) "suggestions" else null
        ).joinToString(", ").ifEmpty { "All off" }
        return listOf(
            Page("Setup", Icon.GLOBE, setupSummary,
                "setup getting started welcome walkthrough first run onboarding enable switch keyboard try typing language permissions microphone photos model download"
            ) { listOf(setupWizardCard(), setupCard()) },
            Page("Appearance", Icon.PALETTE, "$themeName • $accentName accent",
                "theme light dark amoled accent color label size number row borders pc layout function preview round chips suggestion animation key press effect emoji size toolbar icon size settings language myanmar burmese english မြန်မာ ဘာသာ") { listOf(appearanceCard()) },
            Page("Toolbar", Icon.GEAR, "${prefs.toolbarTools.size} tools pinned",
                "toolbar tools pinned more reorder drag position icon size round chips") { listOf(toolbarCard()) },
            Page("Customize keyboard", Icon.KEYBOARD,
                "${prefs.keyboardHeightPercent}% height • " +
                    "${prefs.keyHeightDp}dp keys • ${prefs.keyboardWidthPercent}% width",
                "customize live preview keyboard height key height spacing width layout size reset"
            ) { listOf(customizerCard()) },
            Page("Typing", Icon.EDIT, typingBits,
                "auto correct smart suggestions emoji suggestions next word prediction language detection vibration intensity sound volume key sound pack mechanical typewriter bubble pop wood tap soft thock preview capitalize double space paste long press learned myanmar smart input mode e pre vowel unicode reorder") { listOf(typingCard()) },
            Page("Personal dictionary", Icon.BOOKMARK,
                "${RecentWords(this).customWords().size} custom • " +
                    "${RecentWords(this).all().size} words",
                "personal dictionary learned words custom words add edit delete search vocabulary names"
            ) { listOf(personalDictionaryCard()) },
            Page("Currency converter", Icon.SWAP,
                if (prefs.currencyEnabled)
                    "Convert to ${prefs.currencyDefaultTarget}"
                else "Off",
                "currency converter exchange rate usd qar mmk kyat dollar riyal money convert manual rate"
            ) { listOf(currencyCard()) },
            Page("Floating keyboard", Icon.FLOATING,
                if (prefs.floatingMode) "On • drag pill to move"
                else "Off • docked keyboard",
                "floating movable resize drag position reset docked"
            ) { listOf(floatingCard()) },
            Page("Voice", Icon.MIC,
                if (VoiceModel.isInstalled(this)) "Offline မြန်မာ • ready"
                else "Voice input • model not downloaded",
                "voice offline myanmar speech model download mic dictate english") { listOf(voiceCard()) },
            Page("Offline Translation", Icon.TRANSLATE,
                if (NllbModelManager.isInstalled(this)) "Ready • NLLB-200"
                else "Download NLLB-200 • about 658 MB",
                "offline translate translation english myanmar burmese model download") {
                listOf(nllbOfflineTranslationCard())
            },
            Page("AI (Gemini)", Icon.SPARKLE,
                if (prefs.geminiApiKey.isBlank()) "Add your free API key"
                else prefs.geminiModel,
                "ai gemini api key model rewrite grammar translate tone") { listOf(aiCard()) },
            Page("Duck email", Icon.MAIL,
                if (prefs.duckEmailToken.isBlank()) "Add your DuckDuckGo token"
                else "Token saved • generate @duck.com addresses",
                "duck duckduckgo email token private address generate forwarding"
            ) { listOf(duckCard()) },
            Page("GIF & Stickers", Icon.STICKER,
                "GIF search • ${StickerStore.all(this).size} sticker(s)",
                "gif giphy api key search trending sticker photo image create crop") { listOf(gifCard(), stickersCard()) },
            Page("Saved & Shortcuts", Icon.BOOKMARK,
                "${SavedTextStore(this).all().size} saved • " +
                    "${ShortcutStore(this).all().size} shortcuts",
                "saved text replies address links bookmark shortcuts expand abbreviation omw snippets dictionary calculator") { listOf(savedTextCard(), snippetsCard(), shortcutsCard()) },
            Page("Permissions", Icon.LOCK,
                listOf(
                    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                        PackageManager.PERMISSION_GRANTED) "Microphone ✓"
                    else "Microphone ✗",
                    if (photosGranted()) "Photos ✓" else "Photos ✗",
                    if (smsOtpGranted()) "SMS OTP ✓" else "SMS OTP ✗",
                    if (notificationAccessGranted()) "Email OTP ✓"
                    else "Email OTP ✗",
                    if (notificationsGranted()) "Update alerts ✓"
                    else "Update alerts ✗"
                ).joinToString(" • "),
                "microphone mic photos photo gallery storage permission internet vibration sms otp code verification email notification update alert download"
            ) { listOf(permissionsCard()) },
            Page("About", Icon.GLOBE,
                "Linka ${Updater.installedDisplay(this)} · website · update",
                "about website linka page info version features download app update github release install"
            ) { listOf(aboutCard(), websiteCard(), updateCard()) },
            Page("Backup", Icon.CLIPBOARD, "Export / import your data",
                "backup export import restore saved shortcuts learned words file") { listOf(backupCard()) },
            Page("Keyboard test", Icon.KEYBOARD,
                "Try every input type",
                "keyboard test try typing input type text email password number phone otp code multiline search url field"
            ) { listOf(keyboardTestCard()) },
            Page("Privacy", Icon.INCOGNITO, "On-device processing",
                "privacy data clipboard learned local"
            ) { listOf(privacyCard()) }
        )
    }

    private fun buildUi() {
        // Remember where the outgoing page was scrolled to before the
        // view tree is replaced (home list position survives a trip
        // into a sub-page and back).
        if (hasBuilt) scrollView?.let {
            scrollPositions[builtPage ?: ""] = it.scrollY
        }
        dark = prefs.isDark(this)
        // Material You dynamic colour: on Android 12+ the roles come
        // from the wallpaper-derived system tonal palettes
        // (system_accent1/2, system_neutral1/2), so Settings follows
        // the phone's Material You theme. Below that, primary falls
        // back to the chosen keyboard accent and surfaces to the
        // previous neutral palette. AMOLED keeps a pure-black
        // surface with the dynamic containers on top.
        val amoled = prefs.themeMode == "amoled"
        fun sys(id: Int, fallback: Int) =
            if (Build.VERSION.SDK_INT >= 31) getColor(id) else fallback
        fun mix(a: Int, b: Int, t: Float): Int {
            fun ch(shift: Int) = (((a shr shift) and 0xFF) * (1 - t) +
                ((b shr shift) and 0xFF) * t).toInt()
            return Color.rgb(ch(16), ch(8), ch(0))
        }
        if (dark) {
            bg = if (amoled) Color.BLACK else
                sys(android.R.color.system_neutral1_900, 0xFF17191E.toInt())
            card = sys(android.R.color.system_neutral1_800, 0xFF20232A.toInt())
            field = sys(android.R.color.system_neutral1_700, 0xFF2A2E37.toInt())
            fg = sys(android.R.color.system_neutral1_100, 0xFFE8EAED.toInt())
            muted = sys(android.R.color.system_neutral2_200, 0xFFA8ABB5.toInt())
            divider = sys(android.R.color.system_neutral2_700, 0xFF343943.toInt())
            outlineColor = sys(android.R.color.system_neutral2_400, 0xFF8E939F.toInt())
            primary = sys(android.R.color.system_accent1_200, prefs.accent)
            onPrimary = sys(android.R.color.system_accent1_800, Color.WHITE)
            primaryContainer = sys(android.R.color.system_accent1_700,
                mix(prefs.accent, card, 0.65f))
            onPrimaryContainer = sys(android.R.color.system_accent1_100, fg)
            secondaryContainer = sys(android.R.color.system_accent2_700,
                mix(prefs.accent, card, 0.75f))
            onSecondaryContainer = sys(android.R.color.system_accent2_100, fg)
        } else {
            bg = sys(android.R.color.system_neutral1_100, 0xFFF0F2F8.toInt())
            card = sys(android.R.color.system_neutral1_10, Color.WHITE)
            field = sys(android.R.color.system_neutral1_200, 0xFFE7EAF3.toInt())
            fg = sys(android.R.color.system_neutral1_900, 0xFF1C1E24.toInt())
            muted = sys(android.R.color.system_neutral2_700, 0xFF626775.toInt())
            divider = sys(android.R.color.system_neutral2_200, 0xFFDFE3EE.toInt())
            outlineColor = sys(android.R.color.system_neutral2_500, 0xFF797F8C.toInt())
            // Pre-Android-12 fallback: default accent deepened for
            // light contrast, matching the keyboard palette (v2.20).
            primary = sys(android.R.color.system_accent1_600,
                if (prefs.accent == Prefs.DEFAULT_ACCENT)
                    Palette.LIGHT_DEFAULT_ACCENT else prefs.accent)
            onPrimary = sys(android.R.color.system_accent1_0, Color.WHITE)
            primaryContainer = sys(android.R.color.system_accent1_100,
                mix(prefs.accent, Color.WHITE, 0.82f))
            onPrimaryContainer = sys(android.R.color.system_accent1_900, fg)
            secondaryContainer = sys(android.R.color.system_accent2_100,
                mix(prefs.accent, Color.WHITE, 0.88f))
            onSecondaryContainer = sys(android.R.color.system_accent2_900, fg)
        }
        if (amoled) card = sys(android.R.color.system_neutral1_900, 0xFF101114.toInt())

        val page = pages().firstOrNull { it.label == currentPage }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
        }
        // App bar on sub-pages only; home has its own header.
        if (page != null) root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(14), dp(20), dp(6))
            addView(IconView(this@SettingsActivity, Icon.CHEVRON_LEFT, fg, 24f).apply {
                contentDescription = "Back"
                background = ripple(null, 999)
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
                setOnClickListener {
                    if (currentPage != null) navigateBack()
                    else finish()
                }
            })
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@SettingsActivity).apply {
                    text = page?.label ?: "Settings"
                    textSize = 21f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setTextColor(fg)
                })
                addView(TextView(this@SettingsActivity).apply {
                    text = page?.summary ?: "Personalize your Linka keyboard"
                    textSize = 12.5f
                    setTextColor(muted)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
            })
        })

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(36))
        }
        if (!SetupGateLogic.isComplete(
                isKeyboardEnabled(), isKeyboardSelected()) &&
            currentPage != null && currentPage != "Setup") {
            content.addView(setupNeededBanner().apply {
                layoutParams = matchWrap(top = 6, bottom = 6)
            })
        }
        if (page == null) buildHome(content) else {
            for ((i, view) in page.build().withIndex()) {
                content.addView(view.apply {
                    layoutParams = matchWrap(top = if (i == 0) 6 else 14)
                })
            }
        }

        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            isFillViewport = true
            addView(content)
        }
        scrollView = scroll
        root.addView(scroll)
        translateTree(root)
        // Keyboard test FAB (v2.64): floating button on every
        // Settings page except the test page itself.
        val frame = FrameLayout(this).apply {
            setBackgroundColor(bg)
            addView(root, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT))
            if (currentPage != "Keyboard test") {
                addView(IconView(this@SettingsActivity,
                    Icon.KEYBOARD, onPrimary, 24f).apply {
                    contentDescription = "Keyboard test"
                    background = ripple(rounded(primary, 18), 18)
                    elevation = dp(6).toFloat()
                    layoutParams = FrameLayout.LayoutParams(
                        dp(56), dp(56),
                        Gravity.BOTTOM or Gravity.END).apply {
                        setMargins(0, 0, dp(18), dp(18))
                    }
                    setOnClickListener {
                        currentPage = "Keyboard test"
                        buildUi()
                    }
                })
            }
        }
        setContentView(frame)
        builtPage = currentPage
        hasBuilt = true
        // Restore this page's saved scroll position once laid out.
        val restoreY = scrollPositions[currentPage ?: ""] ?: 0
        if (restoreY > 0) scroll.post { scroll.scrollTo(0, restoreY) }
        content.alpha = 0f
        content.animate().alpha(1f).setDuration(180).start()
    }

    /**
     * Home (Gboard-style): search pill, then grouped cards of
     * section rows. No keyboard preview on top of the app.
     * Search filters rows by title + keywords and hides a group
     * card entirely when none of its rows match.
     */
    private fun buildHome(content: LinearLayout) {
        // Gboard grouping: related sections share one card.
        // v2.25 regroup (Han: layout messy): 8 groups / 20 rows +
        // duplicate Quick-access tiles -> 5 groups / 18 rows.
        // Getting started merged into Setup, App update into About.
        val groups = listOf(
            "Keyboard" to listOf(
                "Setup", "Appearance", "Customize keyboard",
                "Toolbar", "Floating keyboard"),
            "Typing & language" to listOf(
                "Typing", "Personal dictionary", "Voice",
                "Offline Translation"),
            "Tools" to listOf(
                "AI (Gemini)", "Currency converter", "GIF & Stickers",
                "Saved & Shortcuts", "Duck email"),
            "Privacy & data" to listOf("Permissions", "Backup", "Privacy"),
            "About" to listOf("About")
        )
        val allPages = pages().associateBy { it.label }
        // (page, row, divider above it or null, group card)
        data class RowEntry(
            val page: Page, val row: View, val divider: View?,
            val group: View, val groupTitle: String
        )
        val rows = mutableListOf<RowEntry>()
        val noResults = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(28), 0, 0)
            visibility = View.GONE
            addView(body("No settings match your search.").apply {
                gravity = Gravity.CENTER
            })
            addView(secondaryButton("Clear search") {
                // Rebuild home with an empty query.
                buildUi()
            }.apply { layoutParams = matchWrap(top = 12) })
        }
        // v2.30 colourful-modern header (Han's pick): app icon,
        // "Linka / Settings", search icon that focuses the pill.
        var searchField: EditText? = null
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(10), dp(2), dp(8))
            layoutParams = matchWrap()
            addView(ImageView(this@SettingsActivity).apply {
                setImageResource(applicationInfo.icon)
                contentDescription = "Linka app icon"
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
            })
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@SettingsActivity).apply {
                    text = "Linka"
                    textSize = 22f
                    letterSpacing = -0.02f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setTextColor(fg)
                })
                addView(TextView(this@SettingsActivity).apply {
                    text = "Settings"
                    textSize = 13f
                    setTextColor(muted)
                })
            })
            addView(IconView(this@SettingsActivity, Icon.SEARCH, fg, 22f).apply {
                contentDescription = "Search settings"
                background = ripple(null, 999)
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
                setOnClickListener {
                    searchField?.requestFocus()
                    getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                        ?.showSoftInput(searchField, 0)
                }
            })
        })
        // Setup stepper card stays on home until Linka is enabled
        // AND selected (v2.29 gate, v2.30 design; no rainbow bar).
        if (!SetupGateLogic.isComplete(
                isKeyboardEnabled(), isKeyboardSelected())) {
            content.addView(setupStepsCard(showOpenSetup = false).apply {
                layoutParams = matchWrap(top = 6, bottom = 2)
            })
        }
        var clearSearch: View? = null
        // Search pill with a leading magnifier, like Gboard.
        content.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(field, 999)
            elevation = dp(2).toFloat()
            setPadding(dp(18), 0, dp(8), 0)
            layoutParams = matchWrap(top = 6, bottom = 4)
            addView(IconView(this@SettingsActivity, Icon.SEARCH, muted, 20f).apply {
                layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
            })
            addView(EditText(this@SettingsActivity).apply {
                searchField = this
                hint = "Search settings"
                contentDescription = "Search settings"
                textSize = 15.5f
                setTextColor(fg)
                setHintTextColor(muted)
                background = null
                setPadding(dp(10), dp(15), dp(12), dp(15))
                isSingleLine = true
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(c: CharSequence?, a: Int, b: Int, d: Int) {}
                    override fun onTextChanged(c: CharSequence?, a: Int, b: Int, d: Int) {
                        val q = c?.toString()?.trim()?.lowercase().orEmpty()
                        var anyVisible = false
                        val visibleGroups = mutableSetOf<View>()
                        for (entry in rows) {
                            val haystack = (entry.groupTitle + " " +
                                entry.page.label + " " +
                                entry.page.summary + " " +
                                entry.page.keywords).lowercase()
                            val match = q.isEmpty() || q.split(" ")
                                .all { it.isEmpty() || haystack.contains(it) }
                            entry.row.visibility =
                                if (match) View.VISIBLE else View.GONE
                            if (match) {
                                anyVisible = true
                                visibleGroups.add(entry.group)
                            }
                        }
                        // A divider shows only between two visible
                        // rows: above a visible row that is not the
                        // first visible row of its group.
                        val seenGroups = mutableSetOf<View>()
                        for (entry in rows) {
                            val rowVisible =
                                entry.row.visibility == View.VISIBLE
                            entry.divider?.visibility = if (rowVisible &&
                                entry.group in seenGroups
                            ) View.VISIBLE else View.GONE
                            if (rowVisible) seenGroups.add(entry.group)
                        }
                        for (entry in rows) {
                            entry.group.visibility =
                                if (entry.group in visibleGroups)
                                    View.VISIBLE else View.GONE
                        }
                        noResults.visibility =
                            if (anyVisible) View.GONE else View.VISIBLE
                        clearSearch?.visibility =
                            if (q.isEmpty()) View.GONE else View.VISIBLE
                    }
                    override fun afterTextChanged(e: Editable?) {}
                })
                // Clear (x) shown only while a query is present.
                val edit = this
                clearSearch = IconView(
                    this@SettingsActivity, Icon.CLOSE, muted, 18f).apply {
                    contentDescription = "Clear search"
                    visibility = View.GONE
                    background = ripple(null, 999)
                    layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
                    setOnClickListener { edit.setText("") }
                }
            })
            addView(clearSearch)
        })
        content.addView(noResults)

        for ((groupTitle, groupLabels) in groups) {
            val groupWrap = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = matchWrap(top = 18)
            }
            val cat = SettingsCategoryColors.forGroup(groupTitle, dark)
            groupWrap.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(6), 0, 0, dp(7))
                addView(View(this@SettingsActivity).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(cat.foreground)
                    }
                    layoutParams = LinearLayout.LayoutParams(dp(8), dp(8))
                })
                addView(TextView(this@SettingsActivity).apply {
                    text = groupTitle.uppercase()
                    textSize = 12.5f
                    letterSpacing = 0.08f
                    typeface = Typeface.create(
                        "sans-serif-medium", Typeface.NORMAL)
                    setTextColor(cat.foreground)
                    setPadding(dp(8), 0, 0, 0)
                    if (Build.VERSION.SDK_INT >= 28)
                        isAccessibilityHeading = true
                })
            })
            val groupCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(card, 20)
                clipToOutline = true
                layoutParams = matchWrap()
            }
            var first = true
            for (label in groupLabels) {
                val entry = allPages[label] ?: continue
                val divider = if (first) null else dividerView()
                if (divider != null) groupCard.addView(divider)
                val row = sectionRow(entry, groupTitle)
                groupCard.addView(row)
                rows.add(RowEntry(entry, row, divider, groupWrap, groupTitle))
                first = false
            }
            groupWrap.addView(groupCard)
            content.addView(groupWrap)
        }
    }

    /** One section row: category-tinted icon chip, title, summary. */
    private fun sectionRow(page: Page, groupTitle: String): View =
        LinearLayout(this).apply {
        val cat = SettingsCategoryColors.forGroup(groupTitle, dark)
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), dp(10), dp(10), dp(10))
        minimumHeight = dp(60)
        isClickable = true
        background = ripple(null, 0)
        contentDescription = page.label
        setOnClickListener {
            if (page.label == "Customize keyboard") customizerDraft = null
            currentPage = page.label; buildUi()
        }
        addView(FrameLayout(this@SettingsActivity).apply {
            background = rounded(cat.container, 12)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            addView(IconView(this@SettingsActivity, page.icon,
                cat.foreground, 21f).apply {
                layoutParams = FrameLayout.LayoutParams(dp(40), dp(40))
            })
        })
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(this@SettingsActivity).apply {
                text = page.label
                textSize = 15.5f
                typeface = Typeface.create(
                    "sans-serif-medium", Typeface.NORMAL)
                setTextColor(fg)
            })
            addView(TextView(this@SettingsActivity).apply {
                text = page.summary
                textSize = 12.5f
                setTextColor(muted)
                setPadding(0, dp(1), 0, 0)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
        })
        addView(IconView(this@SettingsActivity, Icon.CHEVRON_RIGHT, muted, 19f).apply {
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(44))
        })
    }

    private fun navigateBack() {
        currentPage = if (returnToWizard) "Setup" else null
        returnToWizard = false
        buildUi()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (currentPage != null) navigateBack()
        else super.onBackPressed()
    }

    /**
     * First-run checklist. Core keyboard activation is required;
     * feature permissions and large offline models remain optional.
     * Model download screens reuse the existing verified download flows.
     */
    private fun setupWizardCard(): View = cardView {
        val enabled = isKeyboardEnabled()
        val selected = isKeyboardSelected()
        val micGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val photosOk = photosGranted()
        val voiceReady = VoiceModel.isInstalled(this@SettingsActivity)
        val translationReady = NllbModelManager.isInstalled(this@SettingsActivity)
        val coreReady = enabled && selected

        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            addView(rowLabel("Welcome to Linka"))
            addView(body(
                "Let’s get your keyboard ready. Complete the first two steps " +
                    "to start typing. The other steps unlock optional features."
            ).apply { layoutParams = matchWrap(top = 6, bottom = 12) })

            addView(wizardTask(
                "1", "Enable Linka",
                "Allow Linka in Android’s keyboard settings.",
                if (enabled) "Completed" else "Required",
                if (enabled) "Enabled" else "Open settings"
            ) {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            })
            addView(dividerView())
            addView(wizardTask(
                "2", "Choose Linka as your keyboard",
                "Select Linka from the keyboard picker.",
                if (selected) "Completed" else if (enabled) "Required" else "After step 1",
                if (selected) "Selected" else "Choose keyboard"
            ) {
                if (!isKeyboardEnabled()) {
                    toast("Enable Linka first, then choose it here")
                    startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                } else {
                    getSystemService(InputMethodManager::class.java)
                        ?.showInputMethodPicker()
                }
            })
            addView(dividerView())
            addView(wizardTask(
                "3", "Microphone permission",
                "Only needed for voice typing. Linka does not record in the background.",
                if (micGranted) "Granted" else "Optional",
                if (micGranted) "Granted" else "Allow microphone"
            ) {
                if (!micGranted) requestMic()
            })
            addView(dividerView())
            addView(wizardTask(
                "4", "Offline Myanmar voice",
                "Download the speech model (about 18 MB) to dictate Burmese offline.",
                if (voiceReady) "Ready" else "Optional download",
                if (voiceReady) "Ready" else "Set up voice"
            ) {
                returnToWizard = true
                currentPage = "Voice"
                buildUi()
            })
            addView(dividerView())
            addView(wizardTask(
                "5", "Offline translation",
                "NLLB-200 model • about 658 MB. Download only if you want offline English ↔ Burmese translation.",
                if (translationReady) "Ready" else "Optional • large download",
                if (translationReady) "Ready" else "Set up translation"
            ) {
                returnToWizard = true
                currentPage = "Offline Translation"
                buildUi()
            })
            addView(dividerView())
            addView(wizardTask(
                "6", "Photos access",
                "Optional: paste gallery photos and create stickers from images.",
                if (photosOk) "Granted" else "Optional",
                if (photosOk) "Granted" else "Allow photos"
            ) {
                if (!photosOk) requestPhotos()
            })
            addView(dividerView())
            addView(wizardTask(
                "7", "Gemini AI",
                "Optional: add your own Gemini API key to use AI rewrite and AI voice features.",
                if (prefs.geminiApiKey.isNotBlank()) "Configured" else "Optional",
                if (prefs.geminiApiKey.isNotBlank()) "Configured" else "Set up AI"
            ) {
                returnToWizard = true
                currentPage = "AI (Gemini)"
                buildUi()
            })
            addView(dividerView())
            val smsOtpOk = smsOtpGranted()
            addView(wizardTask(
                "8", "SMS OTP codes",
                "Optional: show a one-time code from SMS as a paste chip " +
                    "on the toolbar. The code stays in memory only and " +
                    "expires in 10 minutes.",
                if (smsOtpOk) "Granted" else "Optional",
                if (smsOtpOk) "Granted" else "Allow SMS"
            ) {
                if (!smsOtpOk) requestSmsOtp()
            })
            addView(dividerView())
            val emailOtpOk = notificationAccessGranted()
            addView(wizardTask(
                "9", "Email OTP codes",
                "Optional: notification access lets Linka spot a code " +
                    "in mail-app notifications (Gmail, Outlook…) and " +
                    "show the same paste chip. Only mail apps are read.",
                if (emailOtpOk) "Granted" else "Optional",
                if (emailOtpOk) "Granted" else "Allow notifications"
            ) {
                if (!emailOtpOk) requestNotificationAccess()
            })
            addView(dividerView())
            val notifPostOk = notificationsGranted()
            addView(wizardTask(
                "10", "Update notifications",
                "Optional: get a notification when a new Linka " +
                    "version is ready, with a Download button. " +
                    "Linka checks for updates once an hour.",
                if (notifPostOk) "Granted" else "Optional",
                if (notifPostOk) "Granted" else "Allow notifications"
            ) {
                if (!notifPostOk) requestNotifications()
            })
            addView(body(
                "Privacy: microphone and photos are requested only for the features " +
                    "that use them. Offline models stay on this device. Internet access " +
                    "is used for downloads and online features."
            ).apply { layoutParams = matchWrap(top = 14) })
            addView(primaryButton(
                if (coreReady) "Finish setup"
                else "Complete steps 1 and 2 first"
            ) {
                if (!coreReady) {
                    // Never mark setup done / hide it while Linka is
                    // not enabled or not the current keyboard.
                    toast(if (!enabled)
                        "Enable Linka in keyboard settings first"
                    else "Choose Linka as your keyboard first")
                    buildUi()
                } else {
                    getSharedPreferences("linka", MODE_PRIVATE).edit()
                        .putBoolean("setup_wizard_completed", true).apply()
                    toast("Linka is ready to use")
                    currentPage = null
                    buildUi()
                }
            }.apply { layoutParams = matchWrap(top = 16) })
            if (!coreReady) {
                addView(body(
                    "This setup stays here until Linka is enabled and " +
                        "chosen as your keyboard."
                ).apply { layoutParams = matchWrap(top = 8) })
            }
        })
    }

    private fun wizardTask(
        number: String, title: String, description: String,
        status: String, actionLabel: String, onClick: () -> Unit
    ): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(12), 0, dp(12))
        val taskDone = status in setOf(
            "Completed", "Granted", "Ready", "Configured")
        addView(TextView(this@SettingsActivity).apply {
            text = if (taskDone) "✓" else number
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(if (taskDone) Color.WHITE else primary)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (taskDone) 0xFF10B981.toInt()
                    else primaryContainer)
            }
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
        })
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(this@SettingsActivity).apply {
                text = title
                textSize = 15f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(fg)
            })
            addView(body(description).apply {
                layoutParams = matchWrap(top = 3)
            })
            addView(TextView(this@SettingsActivity).apply {
                text = status
                textSize = 12f
                setTextColor(primary)
                layoutParams = matchWrap(top = 4)
            })
        })
        addView(TextView(this@SettingsActivity).apply {
            text = actionLabel + " ›"
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(primary)
            setPadding(dp(4), dp(10), 0, dp(10))
            isClickable = true
            setOnClickListener { onClick() }
        })
    }

    private fun setupCard(): View = cardView {
        val enabled = isKeyboardEnabled()
        val selected = isKeyboardSelected()
        addView(setupRow(1, "Enable keyboard", enabled) {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        })
        addView(dividerView())
        addView(setupRow(2, "Switch keyboard", selected) {
            getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
        })
        addView(dividerView())
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(16))
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(IconView(this@SettingsActivity, Icon.KEYBOARD, muted).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
                })
                addView(TextView(this@SettingsActivity).apply {
                    text = "3. Try typing"
                    textSize = 16f
                    setTextColor(fg)
                    setPadding(dp(12), 0, 0, 0)
                })
            })
            addView(EditText(this@SettingsActivity).apply {
                hint = "Type here to test keyboard…"
                setTextColor(fg)
                setHintTextColor(muted)
                textSize = 15f
                background = bordered(card, 12, outlineColor)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = matchWrap(top = 12)
            })
            addView(body("Globe key cycles " +
                "EN / မြန်မာ / PC.").apply { setPadding(0, dp(8), 0, 0) })
        })
    }

    private fun setupRow(num: Int, title: String, done: Boolean, onClick: () -> Unit): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(15))
            isClickable = true
            setOnClickListener { onClick() }
            addView(TextView(this@SettingsActivity).apply {
                text = if (done) "✓" else num.toString()
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(primary)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(2), primary)
                }
                layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
            })
            addView(TextView(this@SettingsActivity).apply {
                text = "$num. $title"
                textSize = 16f
                setTextColor(fg)
                setPadding(dp(12), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(TextView(this@SettingsActivity).apply {
                text = if (done) "Done" else "Open ›"
                textSize = 14f
                setTextColor(primary)
            })
        }


    /** About page identity: app icon, name, version. */
    private fun aboutCard(): View = cardView {
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            addView(ImageView(this@SettingsActivity).apply {
                setImageResource(applicationInfo.icon)
                contentDescription = "Linka app icon"
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams(dp(52), dp(52))
            })
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@SettingsActivity).apply {
                    text = "Linka လင်္ကာ"
                    textSize = 18f
                    typeface = Typeface.create(
                        "sans-serif-medium", Typeface.NORMAL)
                    setTextColor(fg)
                })
                addView(TextView(this@SettingsActivity).apply {
                    text = Updater.installedDisplay(this@SettingsActivity) +
                        " · Myanmar, English & PC keyboard"
                    textSize = 13.5f
                    setTextColor(muted)
                    setPadding(0, dp(3), 0, 0)
                })
            })
        })
    }

    /**
     * About: Linka website. Same Material You row language as the
     * section list — tonal icon container, title + summary, chevron —
     * so it reads as a tappable destination, not a text block.
     */
    private fun websiteCard(): View = cardView {
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(12), dp(14))
            minimumHeight = dp(72)
            isClickable = true
            isFocusable = true
            foreground = ripple(null, 20)
            contentDescription = "Open Linka website in browser"
            setOnClickListener {
                runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://l1bk0d3r.github.io/Linka/")))
                }.onFailure { toast("No browser found") }
            }
            addView(FrameLayout(this@SettingsActivity).apply {
                background = rounded(primaryContainer, 14)
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
                addView(IconView(this@SettingsActivity, Icon.GLOBE,
                    onPrimaryContainer, 24f).apply {
                    layoutParams = FrameLayout.LayoutParams(dp(26), dp(26)).apply {
                        gravity = Gravity.CENTER
                    }
                })
            })
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), 0, dp(8), 0)
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@SettingsActivity).apply {
                    text = "Linka website"
                    textSize = 16f
                    typeface = Typeface.create(
                        "sans-serif-medium", Typeface.NORMAL)
                    setTextColor(fg)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                addView(TextView(this@SettingsActivity).apply {
                    text = "l1bk0d3r.github.io/Linka · features & download"
                    textSize = 13.5f
                    setTextColor(muted)
                    setPadding(0, dp(2), 0, 0)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
            })
            addView(IconView(this@SettingsActivity, Icon.CHEVRON_RIGHT,
                muted, 20f).apply {
                layoutParams = LinearLayout.LayoutParams(dp(28), dp(48))
            })
        })
    }

    private fun updateCard(): View = cardView {
        val versionDisplay = Updater.installedDisplay(this@SettingsActivity)
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(rowLabel(versionDisplay))
            addView(body("Updates come from public GitHub Releases — " +
                "no account or token needed. Downloads are verified " +
                "before installing."))
            val status = body(updateStatus ?: "Not checked yet.")
                .apply { setPadding(0, dp(8), 0, 0) }
            updateStatusView = status
            addView(status)

            val release = updateRelease
            val apk = downloadedApk
            when {
                updateDownloading -> {
                    addView(downloadProgressButton()
                        .apply { layoutParams = matchWrap(top = 10) })
                    addView(secondaryButton("Pause download") {
                        Updater.pauseDownload()
                    }.apply { layoutParams = matchWrap(top = 8) })
                }
                updateBusy -> addView(primaryButton("Working…") {}
                    .apply { layoutParams = matchWrap(top = 10); isEnabled = false })
                apk != null && apk.isFile -> {
                    addView(primaryButton(
                        if (Updater.canInstall(this@SettingsActivity))
                            "Install update" else "Allow install, then update"
                    ) {
                        if (Updater.canInstall(this@SettingsActivity)) {
                            Updater.install(this@SettingsActivity, apk)
                        } else {
                            toast("Allow installs from this app, then tap Install again")
                            Updater.requestInstallPermission(this@SettingsActivity)
                        }
                    }.apply { layoutParams = matchWrap(top = 10) })
                }
                release != null && release.newerThanInstalled -> {
                    addView(primaryButton(
                        "Download & install ${release.displayVersion}" +
                            if (release.assetSize > 0)
                                " (${release.assetSize / 1024 / 1024} MB)" else ""
                    ) { downloadUpdate(release) }
                        .apply { layoutParams = matchWrap(top = 10) })
                }
                else -> addView(primaryButton("Check for update") {
                    checkForUpdate(manual = true)
                }.apply { layoutParams = matchWrap(top = 10) })
            }
            if (release != null && release.newerThanInstalled && apk == null) {
                addView(secondaryButton("Check again") {
                    checkForUpdate(manual = true)
                }.apply { layoutParams = matchWrap(top = 8) })
            }

        })
    }

    private fun checkForUpdate(manual: Boolean) {
        if (updateBusy) return
        updateBusy = true
        if (manual) {
            updateStatus = "Checking GitHub Releases…"
            buildUi()
        }
        Thread {
            try {
                val release = Updater.checkLatest(this)
                prefs.lastUpdateCheck = System.currentTimeMillis()
                runOnUiThread {
                    updateBusy = false
                    updateRelease = release
                    updateStatus = if (release.newerThanInstalled)
                        "Update available (${release.displayVersion})."
                    else
                        "You are up to date (latest ${release.displayVersion})."
                    buildUi()
                    if (release.newerThanInstalled) {
                        UpdateNotifier.showAvailable(this, release)
                    }
                    if (release.newerThanInstalled &&
                        (manual || sessionPromptedCode !=
                            release.candidateCode)
                    ) {
                        showUpdatePrompt(release)
                    }
                }
            } catch (e: Exception) {
                // No stamp on failure (v2.56): retry on next entry
                // instead of silencing checks for an hour.
                runOnUiThread {
                    updateBusy = false
                    updateStatus = "Update check failed. Try again later."
                    buildUi()
                }
            }
        }.start()
    }

    /** Polished update dialog shown when a newer release is found
     *  (auto-check on app entry, manual check every time). App icon,
     *  current -> new version pill, release notes, and Download /
     *  Later actions; tapping Download keeps the dialog open and
     *  turns the action area into a progress button. */
    private fun showUpdatePrompt(release: Updater.Release) {
        if (updatePromptShowing || isFinishing) return
        updatePromptShowing = true
        sessionPromptedCode = release.candidateCode
        val (_, installedCode) = Updater.installedVersion(this)
        val current = if (installedCode > 100) "build ${installedCode - 100}"
            else Updater.installedDisplay(this)
        val size = if (release.assetSize > 0)
            "  •  ${"%.1f".format(release.assetSize / 1024.0 / 1024.0)} MB"
            else ""
        val notes = release.notes.lines()
            .map { it.trim().trimStart('#', '-', '*', ' ') }
            .filter { it.isNotBlank() && !it.equals("null", true) }
            .joinToString("\n")
            .take(600)
            .ifBlank { "Bug fixes and improvements in " +
                "${release.displayVersion}." }

        val status = body("").apply {
            visibility = View.GONE
            setPadding(0, dp(12), 0, 0)
        }
        dialogStatusView = status
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(20), 0, 0)
        }
        dialogActionArea = actions

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBackground()
            setPadding(dp(24), dp(24), dp(24), dp(24))
            // Icon chip + title
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(FrameLayout(this@SettingsActivity).apply {
                    background = rounded(secondaryContainer, 16)
                    layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
                    addView(ImageView(this@SettingsActivity).apply {
                        setImageDrawable(
                            applicationInfo.loadIcon(packageManager))
                        layoutParams = FrameLayout.LayoutParams(dp(40), dp(40))
                            .apply { gravity = Gravity.CENTER }
                    })
                })
                addView(LinearLayout(this@SettingsActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(14), 0, 0, 0)
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(TextView(this@SettingsActivity).apply {
                        text = "Update available"
                        textSize = 20f
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(fg)
                    })
                    addView(TextView(this@SettingsActivity).apply {
                        text = "A new version is ready"
                        textSize = 13.5f
                        setTextColor(muted)
                        setPadding(0, dp(2), 0, 0)
                    })
                })
            })
            // Version pill: current -> new (+ size)
            addView(TextView(this@SettingsActivity).apply {
                text = "$current  →  ${release.displayVersion}$size"
                textSize = 13.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(onPrimaryContainer)
                gravity = Gravity.CENTER
                background = rounded(primaryContainer, 999)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, dp(18), 0, 0) }
            })
            // Release notes
            addView(TextView(this@SettingsActivity).apply {
                text = "What's new"
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(fg)
                setPadding(0, dp(18), 0, dp(6))
            })
            addView(body(notes).apply {
                textSize = 14f
                setTextColor(fg)
                maxLines = 6
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            addView(status)
            addView(actions)
        }
        renderDialogActions(release, downloading = false)
        val dialog = AlertDialog.Builder(this)
            .setView(content)
            .setOnCancelListener { dismissUpdateDialog() }
            .create()
        updateDialog = dialog
        dialog.showTr()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        val width = (resources.displayMetrics.widthPixels * 0.92).toInt()
        dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    /** Dialog action area: Later / Download buttons, or the
     *  progress button while downloading. */
    private fun renderDialogActions(
        release: Updater.Release, downloading: Boolean
    ) {
        val area = dialogActionArea ?: return
        area.removeAllViews()
        if (downloading) {
            area.addView(dialogProgressButton())
            area.addView(Button(this).apply {
                text = "Pause download"
                textSize = 15f
                isAllCaps = false
                setTextColor(onSecondaryContainer)
                background = ripple(rounded(secondaryContainer, 999), 999)
                minHeight = dp(50)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(50)
                ).apply { setMargins(0, dp(10), 0, 0) }
                setOnClickListener { Updater.pauseDownload() }
            })
            translateTree(area)
            return
        }
        area.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(Button(this@SettingsActivity).apply {
                text = "Later"
                textSize = 15f
                isAllCaps = false
                setTextColor(onSecondaryContainer)
                background = ripple(rounded(secondaryContainer, 999), 999)
                minHeight = dp(50)
                layoutParams = LinearLayout.LayoutParams(0, dp(50), 1f)
                setOnClickListener { dismissUpdateDialog() }
            })
            addView(Button(this@SettingsActivity).apply {
                text = "Download"
                textSize = 15f
                isAllCaps = false
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(onPrimary)
                background = ripple(rounded(primary, 999), 999)
                minHeight = dp(50)
                layoutParams = LinearLayout.LayoutParams(0, dp(50), 1.4f)
                    .apply { setMargins(dp(10), 0, 0, 0) }
                setOnClickListener {
                    dialogStatusView?.visibility = View.GONE
                    renderDialogActions(release, downloading = true)
                    downloadUpdate(release)
                }
            })
        })
        translateTree(area)
    }

    private fun dialogProgressButton(): View {
        val fill = View(this).apply {
            background = ripple(rounded(primary, 999), 999)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT,
                downloadPct.coerceIn(0, 100).toFloat())
        }
        val spacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT,
                (100 - downloadPct.coerceIn(0, 100)).toFloat())
        }
        dialogFillView = fill
        dialogSpacerView = spacer
        val label = TextView(this).apply {
            text = "Downloading… $downloadPct%"
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onPrimary)
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT)
        }
        dialogLabelView = label
        return FrameLayout(this).apply {
            background = rounded(secondaryContainer, 999)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50))
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height,
                        dp(999).toFloat())
                }
            }
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT)
                addView(fill)
                addView(spacer)
            })
            addView(label)
        }
    }

    private fun dismissUpdateDialog() {
        updatePromptShowing = false
        updateDialog?.dismiss()
        updateDialog = null
        dialogStatusView = null
        dialogActionArea = null
        dialogFillView = null
        dialogSpacerView = null
        dialogLabelView = null
    }

    /** The download button while downloading: accent fill grows
     *  with progress, label shows the percentage. */
    private fun downloadProgressButton(): View {
        val fill = View(this).apply {
            background = ripple(rounded(primary, 999), 999)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT,
                downloadPct.coerceIn(0, 100).toFloat())
        }
        val spacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT,
                (100 - downloadPct.coerceIn(0, 100)).toFloat())
        }
        downloadFillView = fill
        downloadSpacerView = spacer
        val label = TextView(this).apply {
            text = "Downloading… $downloadPct%"
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onPrimary)
            gravity = Gravity.CENTER
            setPadding(0, dp(13), 0, dp(13))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT)
        }
        downloadLabelView = label
        return FrameLayout(this).apply {
            background = rounded(secondaryContainer, 999)
            minimumHeight = dp(48)
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height,
                        dp(999).toFloat())
                }
            }
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT)
                addView(fill)
                addView(spacer)
            })
            addView(label)
        }
    }

    private fun setDownloadProgress(pct: Int) {
        downloadPct = pct.coerceIn(0, 100)
        downloadLabelView?.text = tr("Downloading… $downloadPct%")
        dialogLabelView?.text = tr("Downloading… $downloadPct%")
        (downloadFillView?.layoutParams as? LinearLayout.LayoutParams)
            ?.weight = downloadPct.toFloat()
        (downloadSpacerView?.layoutParams as? LinearLayout.LayoutParams)
            ?.weight = (100 - downloadPct).toFloat()
        (dialogFillView?.layoutParams as? LinearLayout.LayoutParams)
            ?.weight = downloadPct.toFloat()
        (dialogSpacerView?.layoutParams as? LinearLayout.LayoutParams)
            ?.weight = (100 - downloadPct).toFloat()
        downloadFillView?.requestLayout()
        downloadSpacerView?.requestLayout()
        dialogFillView?.requestLayout()
        dialogSpacerView?.requestLayout()
    }

    private fun downloadUpdate(release: Updater.Release) {
        if (updateBusy) return
        updateBusy = true
        updateDownloading = true
        downloadPct = Updater.partialPercent(this, release)
        updateStatus = if (downloadPct > 0)
            "Resuming ${release.displayVersion}… $downloadPct%"
        else "Downloading ${release.displayVersion}… 0%"
        buildUi()
        Thread {
            try {
                val apk = Updater.download(this, release) { pct ->
                    runOnUiThread {
                        updateStatus = "Downloading ${release.displayVersion}… $pct%"
                        updateStatusView?.text = updateStatus?.let { tr(it) }
                        setDownloadProgress(pct)
                    }
                }
                runOnUiThread {
                    updateBusy = false
                    updateDownloading = false
                    downloadedApk = apk
                    updateStatus = "Downloaded and verified ${release.displayVersion}. " +
                        "Tap Install update."
                    dismissUpdateDialog()
                    buildUi()
                    if (Updater.canInstall(this)) {
                        Updater.install(this, apk)
                    } else {
                        toast("Allow installs from this app, then tap Install")
                        Updater.requestInstallPermission(this)
                    }
                }
            } catch (e: Updater.DownloadPausedException) {
                runOnUiThread {
                    updateBusy = false
                    updateDownloading = false
                    updateStatus = "Paused at $downloadPct%. " +
                        "Tap Download to resume."
                    buildUi()
                    if (updateDialog != null) {
                        dialogStatusView?.text = updateStatus?.let { tr(it) }
                        dialogStatusView?.visibility = View.VISIBLE
                        renderDialogActions(release, downloading = false)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    updateBusy = false
                    updateDownloading = false
                    updateStatus = "Download failed. Check your connection and storage, then retry."
                    buildUi()
                    if (updateDialog != null) {
                        dialogStatusView?.text = updateStatus?.let { tr(it) }
                        dialogStatusView?.visibility = View.VISIBLE
                        renderDialogActions(release, downloading = false)
                    }
                }
            }
        }.start()
    }

    private fun appearanceCard(): View = cardView {
        // Settings language (v2.24): English / မြန်မာ for this
        // Settings screen only; keyboard UI is unchanged.
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(rowLabel("Settings language"))
            addView(body("Language for this Settings screen")
                .apply { setPadding(0, dp(2), 0, 0) })
            addView(segmented(
                listOf("en" to "English", "my" to "မြန်မာ"),
                prefs.settingsLanguage
            ) { prefs.settingsLanguage = it; buildUi() }.apply {
                layoutParams = matchWrap(top = 10)
            })
        })
        addView(dividerView())
        // Live keyboard preview: redraws as theme/accent/height/label
        // size/borders/number-row change, before opening the keyboard.
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(4))
            val preview = KeyboardPreviewView(this@SettingsActivity, prefs).apply {
                previewMyanmar = appearancePreviewMode == "my"
                previewPc = appearancePreviewMode == "pc"
                previewFloating = appearancePreviewMode == "floating"
            }
            previewView = preview
            addView(preview.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(196))
            })
            addView(segmented(
                listOf("en" to "EN", "my" to "မြန်မာ", "pc" to "PC",
                    "floating" to "Floating"),
                appearancePreviewMode
            ) {
                appearancePreviewMode = it
                preview.previewMyanmar = it == "my"
                preview.previewPc = it == "pc"
                preview.previewFloating = it == "floating"
                preview.invalidate()
            }.apply { layoutParams = matchWrap(top = 8) })
        })
        addView(dividerView())
        // Theme segmented control
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(rowLabel("Theme"))
            addView(segmented(
                listOf("system" to "System", "light" to "Light", "dark" to "Dark",
                    "amoled" to "AMOLED"),
                prefs.themeMode
            ) { prefs.themeMode = it; buildUi() }.apply {
                layoutParams = matchWrap(top = 10)
            })
        })
        addView(dividerView())
        // Accent dots
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(12), dp(10))
            addView(rowLabel("Keyboard accent color").apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            for ((name, color) in Prefs.ACCENTS) {
                addView(FrameLayout(this@SettingsActivity).apply {
                    contentDescription = name
                    layoutParams = LinearLayout.LayoutParams(dp(40), dp(44))
                    setOnClickListener { prefs.accent = color; buildUi() }
                    addView(TextView(this@SettingsActivity).apply {
                        text = if (prefs.accent == color) "✓" else ""
                        textSize = 13f
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(Color.WHITE)
                        gravity = Gravity.CENTER
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(color)
                            if (prefs.accent == color) setStroke(dp(2), fg)
                        }
                        layoutParams = FrameLayout.LayoutParams(dp(30), dp(30),
                            Gravity.CENTER)
                    })
                })
            }
        })
        addView(dividerView())
        addView(sliderRow("English key label size", "${prefs.labelSizeEn}%",
            prefs.labelSizeEn - 75, 75) { value, label ->
            prefs.labelSizeEn = 75 + value
            label.text = "${prefs.labelSizeEn}%"
            previewView?.invalidate()
        })
        addView(dividerView())
        addView(sliderRow("မြန်မာ key label size", "${prefs.labelSizeMy}%",
            prefs.labelSizeMy - 75, 75) { value, label ->
            prefs.labelSizeMy = 75 + value
            label.text = "${prefs.labelSizeMy}%"
            previewView?.invalidate()
        })
        addView(dividerView())
        addView(switchRow("Number row", "Show dedicated row above letters",
            prefs.numberRow) { prefs.numberRow = it; previewView?.invalidate() })
        addView(dividerView())
        addView(switchRow("Key borders", null, prefs.keyBorders) {
            prefs.keyBorders = it; previewView?.invalidate()
        })
        addView(dividerView())
        addView(sliderRow("Suggestion text size",
            "${prefs.suggestionTextSizeSp} sp",
            prefs.suggestionTextSizeSp - 12, 10) { value, label ->
            prefs.suggestionTextSizeSp = 12 + value
            label.text = "${prefs.suggestionTextSizeSp} sp"
        })
        addView(dividerView())
        addView(switchRow("Suggestion animation",
            "Soft wave when suggestions change", prefs.suggestionAnimation) {
            prefs.suggestionAnimation = it
        })
        addView(dividerView())
        addView(switchRow("Key press effect",
            "Key dips with a soft accent ring", prefs.keyPressEffect) {
            prefs.keyPressEffect = it
        })
        addView(dividerView())
        addView(sliderRow("Emoji size", "${prefs.emojiSizePercent}%",
            prefs.emojiSizePercent - 75, 75) { value, label ->
            prefs.emojiSizePercent = 75 + value
            label.text = "${prefs.emojiSizePercent}%"
        })
        addView(dividerView())
        addView(switchRow("Computer (PC) layout",
            "Full PC QWERTY in the globe-key cycle (EN → မြန်မာ → PC); " +
                "the PC button (toolbar if pinned, else ⋯) toggles it: on shows the " +
                "PC layout, off shows the normal keyboard and turns this off",
            prefs.pcLayoutEnabled) {
            prefs.pcLayoutEnabled = it
            if (!it && prefs.language == "pc") prefs.language = "en"
        })
        addView(LinearLayout(this@SettingsActivity).apply {
            setPadding(dp(16), 0, dp(16), dp(12))
            addView(body("Last PC button tap: " +
                prefs.lastPcEvent.ifEmpty { "—" }))
        })
        addView(dividerView())
        addView(switchRow("PC function row (F1–F12)", null, prefs.pcFunctionRow) {
            prefs.pcFunctionRow = it
        })
        addView(LinearLayout(this@SettingsActivity).apply {
            setPadding(dp(16), 0, dp(16), dp(12))
            addView(body("Ctrl/Alt: tap to latch, again to lock, " +
                "again for off."))
        })
    }

    /** Dedicated toolbar page: pinned tools, More tools and toolbar sizing. */
    private fun toolbarCard(): View = cardView {
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(10))
            addView(body("Choose which tools appear above your keyboard. " +
                "Pin your favorites, then drag or use the arrows to arrange them."))
        })
        addView(dividerView())
        addView(switchRow("Toolbar round chips",
            "Toolbar tools as round chips", prefs.toolbarRoundChips) {
            prefs.toolbarRoundChips = it
        })
        addView(dividerView())
        // 14..40 dp in 2dp steps: wide enough that each step is
        // clearly visible on the toolbar (button scales too).
        addView(sliderRow("Toolbar icon size (incl. ⋯ tools)",
            "${prefs.toolbarIconSizeDp} dp",
            (prefs.toolbarIconSizeDp - 14) / 2, 13) { value, label ->
            prefs.toolbarIconSizeDp = 14 + value * 2
            label.text = "${prefs.toolbarIconSizeDp} dp"
        })
        addView(dividerView())
        // Toolbar tools: clear separation between pinned and available tools.
        val toolLabels = ToolRegistry.all.associate { it.id to it.label }
        val chosen = PcToggleLogic.mainRowToolIds(
            prefs.toolbarTools, Prefs.MAX_TOOLBAR_TOOLS)
        val available = Prefs.TOOLBAR_TOOL_IDS.filter { it !in chosen }

        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(10))
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(rowLabel("Toolbar tools").apply {
                    layoutParams = LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(TextView(this@SettingsActivity).apply {
                    text = "${chosen.size} / ${Prefs.MAX_TOOLBAR_TOOLS} selected"
                    textSize = 11f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(muted)
                })
            })
            addView(body("Choose what appears on your keyboard toolbar. " +
                "Turn tools on or off, then arrange your favorites.").apply {
                setPadding(0, dp(5), 0, 0)
            })
        })

        fun toolSectionTitle(title: String, subtitle: String) {
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(7))
                addView(rowLabel(title))
                addView(body(subtitle).apply {
                    setPadding(0, dp(3), 0, 0)
                })
            })
        }

        fun toolItem(id: String, position: Int, pinned: Boolean) {
            val label = toolLabels[id] ?: id
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(7), dp(10), dp(7))
                val shape = GradientDrawable().apply {
                    setColor(if (pinned) 0x182F80ED else 0x0FFFFFFF)
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), if (pinned) 0x3A91ABFF else 0x1FFFFFFF)
                }
                background = shape
                val mark = FrameLayout(this@SettingsActivity).apply {
                    background = GradientDrawable().apply {
                        setColor(if (pinned) 0x2291ABFF else 0x18FFFFFF)
                        cornerRadius = dp(11).toFloat()
                    }
                    layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
                    addView(IconView(this@SettingsActivity, when (id) {
                        "clipboard" -> Icon.CLIPBOARD
                        "edit" -> Icon.EDIT
                        "ai" -> Icon.SPARKLE
                        "voice" -> Icon.MIC
                        "saved" -> Icon.BOOKMARK
                        "notepad" -> Icon.NOTE
                        "dictionary" -> Icon.BOOK
                        "snippets" -> Icon.SNIPPET
                        "calculator" -> Icon.CALCULATOR
                        "translate" -> Icon.GLOBE
                        "password" -> Icon.LOCK
                        "sticker" -> Icon.STICKER
                        "emoji" -> Icon.EMOJI
                        "duck" -> Icon.MAIL
                        PcToggleLogic.TOOL_ID -> Icon.MONITOR
                        else -> Icon.GEAR
                    }, if (pinned) prefs.accent else fg, 22f).apply {
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            Gravity.CENTER
                        )
                    })
                }
                addView(mark)
                addView(LinearLayout(this@SettingsActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(11), 0, dp(4), 0)
                    layoutParams = LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(rowLabel(label))
                    addView(body(if (pinned) "On toolbar · position ${position + 1}"
                        else "Available in More"))
                })
                if (pinned) {
                    // Long-press a pinned row, then drag it onto another
                    // pinned row to change the toolbar order.
                    addView(IconView(this@SettingsActivity, Icon.DRAG_HANDLE, muted, 20f).apply {
                        contentDescription = "Drag to reorder"
                        layoutParams = LinearLayout.LayoutParams(dp(34), dp(42))
                    })
                    isLongClickable = true
                    setOnLongClickListener { source ->
                        val clip = android.content.ClipData.newPlainText("toolbar_tool", id)
                        val shadow = View.DragShadowBuilder(source)
                        if (Build.VERSION.SDK_INT >= 24) {
                            source.startDragAndDrop(clip, shadow, id, 0)
                        } else {
                            @Suppress("DEPRECATION")
                            source.startDrag(clip, shadow, id, 0)
                        }
                    }
                    setOnDragListener { target, event ->
                        when (event.action) {
                            android.view.DragEvent.ACTION_DRAG_STARTED -> event.localState is String
                            android.view.DragEvent.ACTION_DRAG_ENTERED -> {
                                target.alpha = 0.65f
                                true
                            }
                            android.view.DragEvent.ACTION_DRAG_EXITED -> {
                                target.alpha = 1f
                                true
                            }
                            android.view.DragEvent.ACTION_DROP -> {
                                target.alpha = 1f
                                val draggedId = event.localState as? String
                                val from = chosen.indexOf(draggedId)
                                if (from >= 0 && position >= 0 && from != position) {
                                    val reordered = chosen.toMutableList()
                                    val moved = reordered.removeAt(from)
                                    reordered.add(position.coerceIn(0, reordered.size), moved)
                                    prefs.toolbarTools = reordered
                                    buildUi()
                                }
                                true
                            }
                            android.view.DragEvent.ACTION_DRAG_ENDED -> {
                                target.alpha = 1f
                                true
                            }
                            else -> true
                        }
                    }
                    fun moveButton(symbol: String, enabled: Boolean, move: () -> Unit) {
                        val moveIcon = if (symbol == "↑") Icon.CHEVRON_UP else Icon.CHEVRON_DOWN
                        addView(IconView(this@SettingsActivity, moveIcon,
                            if (enabled) fg else muted, 18f).apply {
                            alpha = if (enabled) 1f else 0.3f
                            contentDescription = if (symbol == "↑") "Move up" else "Move down"
                            layoutParams = LinearLayout.LayoutParams(dp(34), dp(42))
                            if (enabled) setOnClickListener { move(); buildUi() }
                        })
                    }
                    moveButton("↑", position > 0) {
                        val list = chosen.toMutableList()
                        val item = list.removeAt(position)
                        list.add(position - 1, item)
                        prefs.toolbarTools = list
                    }
                    moveButton("↓", position < chosen.lastIndex) {
                        val list = chosen.toMutableList()
                        val item = list.removeAt(position)
                        list.add(position + 1, item)
                        prefs.toolbarTools = list
                    }
                }
                addView(m3Switch(pinned,
                    pinned || chosen.size < Prefs.MAX_TOOLBAR_TOOLS) { on ->
                    val list = chosen.toMutableList()
                    if (on) {
                        if (id !in list && list.size < Prefs.MAX_TOOLBAR_TOOLS) list.add(id)
                    } else list.remove(id)
                    prefs.toolbarTools = list
                    buildUi()
                })
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).also { it.setMargins(dp(12), dp(3), dp(12), dp(3)) }
            })
        }

        toolSectionTitle("PINNED TO TOOLBAR", "These tools appear directly above your keyboard.")
        if (chosen.isEmpty()) {
            addView(body("No pinned tools yet. Enable a tool below to add it.")
                .apply { setPadding(dp(16), dp(6), dp(16), dp(10)) })
        } else {
            chosen.forEachIndexed { index, id -> toolItem(id, index, true) }
        }

        toolSectionTitle("MORE TOOLS", "Enable a tool to add it to the toolbar. Maximum 8.")
        available.forEach { id -> toolItem(id, -1, false) }

        addView(LinearLayout(this@SettingsActivity).apply {
            setPadding(dp(16), dp(10), dp(16), dp(12))
            addView(secondaryButton("Reset toolbar tools") {
                prefs.toolbarTools = Prefs.DEFAULT_TOOLBAR_TOOLS
                buildUi()
            })
        })
    }

    /**
     * Live keyboard customizer: sliders edit a draft, the preview
     * redraws immediately (English/Myanmar), Apply persists via
     * Prefs, Cancel discards. Docked height/width never resize
     * the floating card.
     */
    private fun customizerCard(): View = cardView {
        if (customizerDraft == null) {
            customizerDraft = prefs.customizerMetrics
        }
        fun draft() = customizerDraft ?: prefs.customizerMetrics
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(4))
            val preview = KeyboardPreviewView(this@SettingsActivity, prefs)
            preview.draftMetrics = draft()
            preview.previewMyanmar = customizerMyanmar
            previewView = preview
            addView(preview.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(216))
            })
            addView(segmented(
                listOf("en" to "English", "my" to "မြန်မာ"),
                if (customizerMyanmar) "my" else "en"
            ) {
                customizerMyanmar = it == "my"
                preview.previewMyanmar = customizerMyanmar
                preview.invalidate()
                buildUi()
            }.apply { layoutParams = matchWrap(top = 10) })
        })
        fun update(m: KeyboardCustomizerLogic.Metrics) {
            customizerDraft = m.validated()
            previewView?.draftMetrics = customizerDraft
            previewView?.invalidate()
        }
        addView(dividerView())
        addView(sliderRow("Keyboard height", "${draft().heightPercent}%",
            draft().heightPercent - 85, 30) { value, label ->
            update(draft().copy(heightPercent = 85 + value))
            label.text = "${draft().heightPercent}%"
        })
        addView(dividerView())
        addView(sliderRow("Key height", "${draft().keyHeightDp} dp",
            draft().keyHeightDp - 44, 28) { value, label ->
            update(draft().copy(keyHeightDp = 44 + value))
            label.text = "${draft().keyHeightDp} dp"
        })
        addView(dividerView())
        addView(sliderRow("Horizontal key spacing",
            "${draft().spacingHDp} dp", draft().spacingHDp, 6) { value, label ->
            update(draft().copy(spacingHDp = value))
            label.text = "${draft().spacingHDp} dp"
        })
        addView(dividerView())
        addView(sliderRow("Vertical key spacing",
            "${draft().spacingVDp} dp", draft().spacingVDp, 6) { value, label ->
            update(draft().copy(spacingVDp = value))
            label.text = "${draft().spacingVDp} dp"
        })
        addView(dividerView())
        addView(sliderRow("Keyboard width (docked)",
            "${draft().widthPercent}%", draft().widthPercent - 85, 15) { value, label ->
            update(draft().copy(widthPercent = 85 + value))
            label.text = "${draft().widthPercent}%"
        })
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(16))
            addView(body("Height and width apply to the docked " +
                "keyboard. Floating keeps its own dragged size."))
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = matchWrap(top = 12)
                addView(primaryButton("Apply") {
                    prefs.customizerMetrics = draft()
                    customizerDraft = prefs.customizerMetrics
                    toast("Keyboard size applied")
                    buildUi()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(secondaryButton("Cancel") {
                    customizerDraft = prefs.customizerMetrics
                    buildUi()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { setMargins(dp(10), 0, 0, 0) }
                })
            })
            addView(secondaryButton("Reset to default") {
                update(KeyboardCustomizerLogic.Metrics())
                buildUi()
            }.apply { layoutParams = matchWrap(top = 10) })
        })
    }

    private fun floatingCard(): View = cardView {
        addView(switchRow("Floating keyboard",
            "Smaller movable keyboard card (drag the pill handle, " +
                "resize from the bottom corners, double-tap handle to reset). " +
                "Also in the keyboard ⋯ menu.",
            prefs.floatingMode) { prefs.floatingMode = it; buildUi() })
        addView(dividerView())
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(16))
            addView(body("Saved floating position and size are kept " +
                "while floating is off. Reset returns the card to " +
                "its default place and size."))
            addView(secondaryButton("Reset floating position") {
                prefs.floatingFrame = null
                toast("Floating position reset")
            }.apply { layoutParams = matchWrap(top = 10) })
        })
    }

    private fun typingCard(): View = cardView {
        if (!getSharedPreferences("linka", MODE_PRIVATE)
                .getBoolean("gesture_guide_dismissed", false)) {
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(12))
                addView(rowLabel("Keyboard gestures"))
                addView(body(
                    "• Drag on the spacebar to move the cursor\n" +
                    "• Swipe left on Backspace to delete a word\n" +
                    "• Double-tap Myanmar keys for hints\n" +
                    "• Press Backspace after auto-correct to undo"
                ).apply { layoutParams = matchWrap(top = 6) })
                addView(secondaryButton("Dismiss") {
                    getSharedPreferences("linka", MODE_PRIVATE).edit()
                        .putBoolean("gesture_guide_dismissed", true).apply()
                    buildUi()
                }.apply {
                    layoutParams = matchWrap(top = 8)
                })
            })
            addView(dividerView())
        }
        addView(switchRow("Auto-correct", "English", prefs.autoCorrect) {
            prefs.autoCorrect = it
        })
        addView(dividerView())
        addView(switchRow("Suggestions", "Word suggestions above the keys",
            prefs.suggestions) { prefs.suggestions = it })
        addView(dividerView())
        addView(switchRow("Next-word prediction",
            "Rank completions by the previous word (learned on-device)",
            prefs.nextWordPrediction) { prefs.nextWordPrediction = it })
        addView(dividerView())
        addView(switchRow("Emoji suggestions",
            "Show an emoji for exact words like hello or ကျေးဇူး",
            prefs.emojiSuggestions) { prefs.emojiSuggestions = it })
        addView(dividerView())
        addView(switchRow("Vibration", "On key press", prefs.vibration) {
            prefs.vibration = it
        })
        addView(sliderRow("Vibration intensity",
            "${prefs.vibrationIntensity}%",
            prefs.vibrationIntensity - 10, 90) { value, label ->
            prefs.vibrationIntensity = 10 + value
            label.text = "${prefs.vibrationIntensity}%"
        })
        addView(dividerView())
        addView(switchRow("Sound on keypress", "Key click — tap Test to hear it", prefs.sound) { prefs.sound = it })
        // Key-sound pack picker (v2.55): tap a pack to select it
        // and hear a preview straight away.
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(8))
            addView(rowLabel("Key sound"))
            addView(body("Tap a sound to hear it"))
            for (row in KeySoundLogic.PACKS.chunked(3)) {
                addView(segmented(
                    row.map { it.id to it.label },
                    prefs.keySoundPack
                ) { id ->
                    prefs.keySoundPack = id
                    ClickSound.play(
                        this@SettingsActivity,
                        prefs.soundVolume.coerceAtLeast(50),
                        ClickSound.Kind.KEY,
                        KeySoundLogic.fromId(id))
                    buildUi()
                }.apply { layoutParams = matchWrap(top = 8) })
            }
        })
        addView(sliderRow("Key sound volume", "${prefs.soundVolume}%",
            prefs.soundVolume, 100,
            onChange = { value, label ->
                prefs.soundVolume = value
                label.text = "$value%"
            },
            onStop = {
                ClickSound.play(this@SettingsActivity, prefs.soundVolume,
                    ClickSound.Kind.KEY,
                    KeySoundLogic.fromId(prefs.keySoundPack))
            }))
        addView(LinearLayout(this@SettingsActivity).apply {
            setPadding(dp(16), 0, dp(16), dp(12))
            addView(secondaryButton("Test key sound") {
                ClickSound.play(this@SettingsActivity, prefs.soundVolume,
                    ClickSound.Kind.KEY,
                    KeySoundLogic.fromId(prefs.keySoundPack))
            })
        })
        addView(dividerView())
        addView(switchRow("Key preview popup", null, prefs.keyPreview) {
            prefs.keyPreview = it
        })
        addView(dividerView())
        addView(switchRow("Auto-capitalize sentences", "English",
            prefs.autoCapitalize) { prefs.autoCapitalize = it })
        addView(dividerView())
        addView(switchRow("Double-space for period", null, prefs.doubleSpacePeriod) {
            prefs.doubleSpacePeriod = it
        })
        addView(dividerView())
        addView(switchRow("Auto space after punctuation",
            "English: add a space after . , ! ? ; :",
            prefs.autoSpaceAfterPunctuation) { prefs.autoSpaceAfterPunctuation = it })
        addView(dividerView())
        addView(switchRow("WhatsApp Enter = new line",
            "Enter inserts a line break in WhatsApp instead of sending",
            prefs.whatsappEnterNewline) { prefs.whatsappEnterNewline = it })
        addView(dividerView())
        addView(switchRow("Quick Paste chip", "After copying", prefs.quickPaste) {
            prefs.quickPaste = it
        })
        addView(dividerView())
        addView(switchRow("Auto ာ/ါ selection",
            "Tall ါ after ခ ဂ င ဒ ပ ဝ, short ာ otherwise (incl. ော/ေါ)",
            prefs.autoAa) { prefs.autoAa = it })
        addView(dividerView())
        addView(switchRow("Myanmar Smart Input Mode",
            "Choose how to type ေ and automatically arrange " +
                "Myanmar characters correctly. Off: consonant " +
                "first, then ေ. On: ေ before the consonant.",
            prefs.myanmarSmartInput) { prefs.myanmarSmartInput = it })
        addView(dividerView())
        addView(sliderRow("Long-press delay", "${prefs.longPressMs} ms",
            (prefs.longPressMs - 200) / 10, 40) { value, label ->
            prefs.longPressMs = 200 + value * 10
            label.text = "${prefs.longPressMs} ms"
        })
        addView(dividerView())
        addView(sliderRow("Myanmar key double-tap window",
            "${prefs.doubleTapWindowMs} ms",
            (prefs.doubleTapWindowMs - 200) / 10, 40) { value, label ->
            prefs.doubleTapWindowMs = 200 + value * 10
            label.text = "${prefs.doubleTapWindowMs} ms"
        })
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(16))
            addView(body("Hold a key and slide for its alternate. " +
                "Flick Space to switch language; hold Space and drag " +
                "in any direction for the 2D cursor."))
            addView(secondaryButton("Personal dictionary") {
                currentPage = "Personal dictionary"
                buildUi()
            }.apply { layoutParams = matchWrap(top = 8) })
            addView(secondaryButton("Currency converter") {
                currentPage = "Currency converter"
                buildUi()
            }.apply { layoutParams = matchWrap(top = 8) })
            addView(secondaryButton("Clear learned words & predictions") {
                AlertDialog.Builder(this@SettingsActivity)
                    .setTitle("Clear typing data?")
                    .setMessage("This removes learned words and on-device next-word predictions. Your saved text and shortcuts will stay.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Clear") { _, _ ->
                        RecentWords(this@SettingsActivity).clear()
                        BigramStore(this@SettingsActivity).clear()
                        toast("Learned typing data cleared")
                        buildUi()
                    }
                    .showTr()
            }.apply { layoutParams = matchWrap(top = 8) })
        })
    }

    /**
     * Currency converter (v2.23): typing "100 USD" shows a chip with
     * the converted amount. Precedence (v2.27): manual per-pair rate
     * set here > shared GitHub Gist > open.er-api.com (no key,
     * daily), all cached for offline. Long-pressing the chip
     * changes the default.
     */
    private fun currencyCard(): View = cardView {
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(4))
            addView(rowLabel("Currency converter"))
            addView(body(
                "Type an amount like \"100 USD\" or \"၁၀၀ ဒေါ်လာ\" and " +
                    "tap the chip to insert the converted amount. " +
                    "\"100 USD to MMK\" picks the target. Long-press " +
                    "the chip to change the default currency."))
        })
        addView(switchRow("Show converter chip", null,
            prefs.currencyEnabled) { prefs.currencyEnabled = it })
        addView(dividerView())

        fun currencyLabel(code: String): String =
            CurrencyLogic.NAMES[code]?.let { "$code — $it" } ?: code

        fun pickCurrency(
            title: String, current: String, onPick: (String) -> Unit
        ) {
            val codes = CurrencyLogic.COMMON
            val labels = codes.map { currencyLabel(it) }.toTypedArray()
            AlertDialog.Builder(this@SettingsActivity)
                .setTitle(title)
                .setSingleChoiceItems(
                    labels, codes.indexOf(current).coerceAtLeast(0)
                ) { dialog, which ->
                    onPick(codes[which])
                    dialog.dismiss()
                }
                .setNegativeButton("Cancel", null)
                .showTr()
        }

        fun valueRow(
            label: String, value: String, onClick: () -> Unit
        ): View = LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(14))
            minimumHeight = dp(56)
            isClickable = true
            background = ripple(null, 0)
            addView(rowLabel(label).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(TextView(this@SettingsActivity).apply {
                text = value
                textSize = 15f
                setTextColor(primary)
                typeface = Typeface.create(
                    "sans-serif-medium", Typeface.NORMAL)
            })
            setOnClickListener { onClick() }
        }

        addView(valueRow("Convert to (default)",
            currencyLabel(prefs.currencyDefaultTarget)) {
            pickCurrency("Convert to", prefs.currencyDefaultTarget) {
                prefs.currencyDefaultTarget = it
                buildUi()
            }
        })
        addView(dividerView())

        val rates = CurrencyLogic.decodeRates(prefs.currencyRatesCache)
        val overrides =
            CurrencyLogic.decodeOverrides(prefs.currencyOverrides)
            .toMutableMap()
        val shared =
            CurrencyLogic.decodeShared(prefs.currencySharedCache)

        // Shared rates (v2.27): Han's GitHub Gist, hand-edited.
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
            addView(rowLabel("Shared rates"))
            addView(body(
                if (prefs.currencySharedAt > 0) {
                    val date = java.text.SimpleDateFormat(
                        "d MMM, HH:mm", java.util.Locale.US)
                        .format(java.util.Date(prefs.currencySharedAt))
                    "Shared rates from GitHub Gist, updated $date. " +
                        "They win over API rates; your manual rate " +
                        "still wins over shared."
                } else {
                    "Shared rates from GitHub Gist download when " +
                        "you type an amount. They win over API " +
                        "rates; your manual rate still wins over " +
                        "shared. No account needed to read them."
                }))
        })
        for ((pair, rate) in shared.entries.sortedBy { it.key }) {
            val (from, to) = pair.split(">", limit = 2)
            addView(body("1 $from = " +
                "${CurrencyLogic.formatRate(rate)} $to").apply {
                setPadding(dp(20), dp(2), dp(20), dp(2))
            })
        }
        addView(dividerView())

        val updatedText = if (prefs.currencyRatesAt > 0) {
            val date = java.text.SimpleDateFormat(
                "d MMM, HH:mm", java.util.Locale.US)
                .format(java.util.Date(prefs.currencyRatesAt))
            "Rates from open.er-api.com, updated $date. " +
                "Offline, the last rates are used and the chip " +
                "says \"old rate\"."
        } else {
            "Rates from open.er-api.com (free, no key) download " +
                "the first time you type an amount."
        }
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
            addView(rowLabel("Manual rates"))
            addView(body(
                "Your own rate for a pair always wins over " +
                    "shared and API rates — for example if you " +
                    "exchange " +
                    "QAR to MMK at a different rate. $updatedText"))
        })

        if (overrides.isEmpty()) {
            addView(body("No manual rates yet.").apply {
                setPadding(dp(20), dp(8), dp(20), dp(8))
            })
        }
        for ((pair, rate) in overrides.entries.sortedBy { it.key }) {
            val (from, to) = pair.split(">", limit = 2)
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(20), dp(6), dp(8), dp(6))
                minimumHeight = dp(52)
                addView(LinearLayout(this@SettingsActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(TextView(this@SettingsActivity).apply {
                        text = "1 $from = " +
                            "${CurrencyLogic.formatRate(rate)} $to"
                        textSize = 16f
                        setTextColor(fg)
                    })
                    val sharedRate = CurrencyLogic.rate(
                        from, to, emptyMap(), emptyMap(), shared)
                    val apiRate = CurrencyLogic.rate(
                        from, to, rates, emptyMap())
                    addView(TextView(this@SettingsActivity).apply {
                        text = when {
                            sharedRate != null ->
                                "Shared: 1 $from = " +
                                    "${CurrencyLogic.formatRate(sharedRate)} $to"
                            apiRate != null ->
                                "API: 1 $from = " +
                                    "${CurrencyLogic.formatRate(apiRate)} $to"
                            else -> "Manual rate"
                        }
                        textSize = 12f
                        setTextColor(muted)
                    })
                })
                addView(secondaryButton("Delete") {
                    overrides.remove(pair)
                    prefs.currencyOverrides =
                        CurrencyLogic.encodeOverrides(overrides)
                    toast("Manual rate removed")
                    buildUi()
                }.apply {
                    minHeight = dp(40)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(40))
                })
            })
            addView(dividerView())
        }

        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(16))
            addView(primaryButton("Add manual rate") {
                showAddManualRateDialog(::pickCurrency)
            }.apply { layoutParams = matchWrap() })
            addView(secondaryButton("Clear manual rates") {
                prefs.currencyOverrides = ""
                prefs.currencyRatesAt = 0L
                prefs.currencySharedAt = 0L
                toast("Manual rates cleared — shared/API rates apply")
                buildUi()
            }.apply { layoutParams = matchWrap(top = 8) })
        })
    }

    private fun showAddManualRateDialog(
        pickCurrency: (String, String, (String) -> Unit) -> Unit
    ) {
        var from = "QAR"
        var to = "MMK"
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        lateinit var fromButton: Button
        lateinit var toButton: Button
        fun refreshButtons() {
            fromButton.text = "From: $from"
            toButton.text = "To: $to"
        }
        fromButton = secondaryButton("From: $from") {
            pickCurrency("From currency", from) {
                from = it; refreshButtons()
            }
        }
        toButton = secondaryButton("To: $to") {
            pickCurrency("To currency", to) {
                to = it; refreshButtons()
            }
        }
        val rateField = inputField("Rate — 1 QAR = ? MMK").apply {
            inputType = InputType.TYPE_CLASS_NUMBER or
                InputType.TYPE_NUMBER_FLAG_DECIMAL
            setSingleLine(true)
            layoutParams = matchWrap(top = 10)
        }
        container.addView(fromButton.apply {
            layoutParams = matchWrap()
        })
        container.addView(toButton.apply {
            layoutParams = matchWrap(top = 8)
        })
        container.addView(rateField)
        container.addView(body(
            "Example: if 1 QAR exchanges for 600 MMK, " +
                "pick QAR → MMK and enter 600.").apply {
            setPadding(0, dp(10), 0, 0)
        })
        val dialog = AlertDialog.Builder(this)
            .setTitle("Add manual rate")
            .setView(container)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener {
                    val rate = rateField.text.toString()
                        .replace(",", "").toDoubleOrNull()
                    when {
                        from == to ->
                            toast("Pick two different currencies")
                        rate == null || rate <= 0 ->
                            toast("Enter a rate above 0")
                        else -> {
                            val overrides = CurrencyLogic
                                .decodeOverrides(prefs.currencyOverrides)
                                .toMutableMap()
                            overrides["$from>$to"] = rate
                            prefs.currencyOverrides =
                                CurrencyLogic.encodeOverrides(overrides)
                            toast("1 $from = " +
                                "${CurrencyLogic.formatRate(rate)} $to")
                            dialog.dismiss()
                            buildUi()
                        }
                    }
                }
        }
        dialog.showTr()
    }

    /**
     * Personal dictionary manager (v2.22): custom words (added on
     * purpose, rank first in suggestions) + auto-learned words, with
     * search, add, edit and delete. Export/import rides on Backup.
     */
    private fun personalDictionaryCard(): View = cardView {
        val store = RecentWords(this@SettingsActivity)
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(4))
            addView(rowLabel("Your words"))
            addView(body(
                "Custom words you add here rank first in suggestions. " +
                    "Learned words are picked up as you type — delete " +
                    "any that were learned by mistake. Words are " +
                    "included in Backup export/import."))
        })

        val listBox = LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
        }
        val countLabel = body("").apply {
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }

        fun rebuild(query: String) {
            listBox.removeAllViews()
            val entries = PersonalDictionaryLogic.entries(
                store.all(), store.customWords(), query)
            val custom = store.customWords().size
            countLabel.text = tr(
                "$custom custom • ${store.all().size - custom} learned" +
                    if (query.isNotBlank()) " • ${entries.size} match" else "")
            if (entries.isEmpty()) {
                listBox.addView(body(
                    if (query.isNotBlank()) "No words match your search."
                    else "No words yet. Add a name or word you use often."
                ).apply { setPadding(dp(20), dp(12), dp(20), dp(16)) })
                translateTree(listBox)
                return
            }
            for ((i, entry) in entries.take(150).withIndex()) {
                if (i > 0) listBox.addView(dividerView())
                listBox.addView(LinearLayout(this@SettingsActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(20), dp(6), dp(8), dp(6))
                    minimumHeight = dp(52)
                    addView(LinearLayout(this@SettingsActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        addView(TextView(this@SettingsActivity).apply {
                            text = entry.word
                            textSize = 16f
                            setTextColor(fg)
                        })
                        addView(TextView(this@SettingsActivity).apply {
                            text = if (entry.custom) "Custom" else "Learned"
                            textSize = 12f
                            setTextColor(if (entry.custom) primary else muted)
                        })
                    })
                    addView(secondaryButton("Edit") {
                        showEditPersonalWordDialog(entry.word) { rebuild(query) }
                    }.apply {
                        minHeight = dp(40)
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, dp(40))
                    })
                    addView(secondaryButton("Delete") {
                        AlertDialog.Builder(this@SettingsActivity)
                            .setTitle("Delete word?")
                            .setMessage(
                                "Remove \"${entry.word}\" from your " +
                                    "personal dictionary?")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Delete") { _, _ ->
                                store.forget(entry.word)
                                toast("Deleted \"${entry.word}\"")
                                rebuild(query)
                            }
                            .showTr()
                    }.apply {
                        minHeight = dp(40)
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)
                        ).apply { marginStart = dp(6) }
                    })
                })
            }
            if (entries.size > 150) {
                listBox.addView(body(
                    "Showing first 150 — search to narrow down."
                ).apply { setPadding(dp(20), dp(10), dp(20), dp(14)) })
            }
            translateTree(listBox)
        }

        val search = inputField("Search words").apply {
            setSingleLine(true)
            layoutParams = matchWrap(top = 10).apply {
                setMargins(dp(16), dp(10), dp(16), 0)
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(
                    c: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun onTextChanged(
                    c: CharSequence?, a: Int, b: Int, d: Int) {
                    rebuild(c?.toString() ?: "")
                }
                override fun afterTextChanged(e: Editable?) {}
            })
        }
        addView(search)
        addView(countLabel)

        val addField = inputField("Add a custom word").apply {
            setSingleLine(true)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(4))
            addView(addField)
            addView(primaryButton("Add") {
                val word = PersonalDictionaryLogic.validate(
                    addField.text.toString())
                if (word == null) {
                    toast("Enter one word (2–40 characters)")
                } else if (store.addCustom(word)) {
                    addField.setText("")
                    toast("Added \"$word\"")
                    rebuild(search.text.toString())
                }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(8) }
            })
        })

        addView(listBox)
        rebuild("")

        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(16))
            addView(secondaryButton("Export / import via Backup") {
                currentPage = "Backup"
                buildUi()
            }.apply { layoutParams = matchWrap() })
        })
    }

    private fun showEditPersonalWordDialog(
        old: String, onSaved: () -> Unit
    ) {
        val edit = EditText(this).apply {
            setText(old)
            setSelection(old.length)
            hint = "One word"
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Edit word")
            .setView(edit)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener {
                    val word = PersonalDictionaryLogic.validate(
                        edit.text.toString())
                    if (word == null) {
                        toast("Enter one word (2–40 characters)")
                        return@setOnClickListener
                    }
                    if (RecentWords(this@SettingsActivity)
                            .rename(old, word)) {
                        dialog.dismiss()
                        toast("Saved \"$word\"")
                        onSaved()
                    } else {
                        toast("Could not save. Please try again.")
                    }
                }
        }
        dialog.showTr()
    }

    private var voiceDownloading = false

    /**
     * Offline Myanmar voice (MBoard/Freococo model, MIT): one-time
     * ~18 MB download into private storage; audio stays on-device.
     */
    private fun voiceCard(): View = cardView {
        val installed = VoiceModel.isInstalled(this@SettingsActivity)
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(rowLabel("Offline Myanmar voice"))
            addView(body(
                if (installed) {
                    "Model downloaded. Tap the mic on the Myanmar layout " +
                        "and speak — works offline, audio never leaves " +
                        "this device."
                } else {
                    "Download the Myanmar speech model once (about 18 MB) " +
                        "to dictate Burmese offline with the mic button. " +
                        "Without it, voice is transcribed by Gemini with " +
                        "your API key (English voice always uses Gemini; " +
                        "audio is sent to Google only while dictating)."
                }
            ))
            val status = body("").apply { visibility = android.view.View.GONE }
            addView(status)
            // Diagnostics: exactly what is ready / missing / last failed,
            // so a broken voice setup is visible instead of silent.
            val micOk = checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            val systemVoice = android.speech.SpeechRecognizer
                .isRecognitionAvailable(this@SettingsActivity)
            val voiceService = android.provider.Settings.Secure.getString(
                contentResolver, "voice_recognition_service")
                ?.substringBefore('/') ?: "—"
            val onDeviceVoice = android.os.Build.VERSION.SDK_INT >= 31 &&
                android.speech.SpeechRecognizer
                    .isOnDeviceRecognitionAvailable(this@SettingsActivity)
            addView(body(
                "Model: ${VoiceModel.state(this@SettingsActivity)}\n" +
                "Microphone permission: ${if (micOk) "Granted ✓" else "NOT granted ✗"}\n" +
                "System voice recognition: ${if (systemVoice) "Available" else "Not available"}\n" +
                "English voice service: $voiceService" +
                " (on-device: ${if (onDeviceVoice) "yes" else "no"})\n" +
                "Last voice event: ${VoiceDiag.last(this@SettingsActivity).ifEmpty { "—" }}"
            ).apply { layoutParams = matchWrap(top = 8) })
            addView(secondaryButton("Test voice setup") {
                status.visibility = android.view.View.VISIBLE
                status.text = tr("Testing model…")
                Thread {
                    val result = try {
                        VoiceModel.selfTest(this@SettingsActivity)
                    } catch (e: Throwable) {
                        "Test failed. Check microphone permission and model setup."
                    }
                    VoiceDiag.record(this@SettingsActivity, result)
                    runOnUiThread { status.text = tr(result) }
                }.start()
            }.apply { layoutParams = matchWrap(top = 8) })
            if (!micOk) {
                addView(secondaryButton("Grant microphone permission") {
                    requestMic()
                }.apply { layoutParams = matchWrap(top = 8) })
            }
            if (!installed) {
                addView(primaryButton(
                    if (voiceDownloading) "Downloading…" else "Download / re-download voice model (18 MB)"
                ) {
                    if (voiceDownloading) return@primaryButton
                    voiceDownloading = true
                    status.visibility = android.view.View.VISIBLE
                    status.text = tr("Downloading… 0%")
                    Thread {
                        try {
                            VoiceModel.download(this@SettingsActivity) { pct ->
                                runOnUiThread { status.text = tr("Downloading… $pct%") }
                            }
                            runOnUiThread {
                                voiceDownloading = false
                                toast("Voice model ready — tap mic on Myanmar layout")
                                buildUi()
                            }
                        } catch (e: Exception) {
                            VoiceDiag.record(this@SettingsActivity,
                                "Model download failed. Check your connection and available storage.")
                            runOnUiThread {
                                voiceDownloading = false
                                // Do NOT rebuild UI here: that wiped the
                                // error message before it could be read.
                                status.visibility = android.view.View.VISIBLE
                                status.text = tr("Download failed: " +
                                    "Check your internet connection and retry." +
                                    " — tap Download to retry")
                            }
                        }
                    }.start()
                }.apply { layoutParams = matchWrap(top = 10) })
            } else {
                addView(secondaryButton("Delete voice model") {
                    VoiceModel.delete(this@SettingsActivity)
                    toast("Voice model deleted")
                    buildUi()
                }.apply { layoutParams = matchWrap(top = 10) })
            }
        })
    }

    /**
     * NLLB-200 INT8 is Linka's only offline translation model.
     * Download and inference run locally; no Gemini key is needed.
     */
    private fun nllbOfflineTranslationCard(): View = cardView {
        val installed = NllbModelManager.isInstalled(this@SettingsActivity)
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(rowLabel("NLLB-200 INT8 · Offline Translation"))
            addView(body(
                "Download the NLLB-200 distilled 600M INT8 model once (about 658 MB). " +
                    "Translation runs on this device without Internet or a Gemini API key. " +
                    "The current Linka integration supports English ↔ Burmese."
            ).apply { layoutParams = matchWrap(top = 6) })
            addView(body(
                "Non-commercial use only · CC-BY-NC-4.0. " +
                    "Attribution: Meta AI / NLLB Team, Xenova, and boat1603. " +
                    "Downloads are SHA-256 verified."
            ).apply { layoutParams = matchWrap(top = 4) })
            val status = body(NllbModelManager.state(this@SettingsActivity))
                .apply { layoutParams = matchWrap(top = 10) }
            addView(status)

            if (!installed) {
                var cancelDownload: View? = null
                addView(primaryButton(
                    if (nllbDownloading) "Downloading NLLB-200…" else
                        "Download NLLB-200 (about 658 MB)"
                ) {
                    if (nllbDownloading) return@primaryButton
                    nllbDownloading = true
                    status.text = tr("Preparing NLLB download…")
                    cancelDownload?.visibility = android.view.View.VISIBLE
                    val worker = Thread {
                        try {
                            NllbModelManager.download(this@SettingsActivity) { file, pct ->
                                runOnUiThread {
                                    status.text = tr("Downloading and verifying " + file +
                                        " (" + pct + "%)")
                                }
                            }
                            runOnUiThread {
                                nllbDownloading = false
                                nllbDownloadThread = null
                                cancelDownload?.visibility = android.view.View.GONE
                                toast("NLLB-200 is ready for offline translation")
                                buildUi()
                            }
                        } catch (e: Exception) {
                            runOnUiThread {
                                nllbDownloading = false
                                nllbDownloadThread = null
                                cancelDownload?.visibility = android.view.View.GONE
                                status.text = tr(if (e is InterruptedException ||
                                    e.message?.contains("cancelled", true) == true)
                                    "NLLB download cancelled."
                                else "NLLB download failed. Check your connection and retry.")
                            }
                        }
                    }
                    nllbDownloadThread = worker
                    worker.start()
                }.apply { layoutParams = matchWrap(top = 10) })
                cancelDownload = secondaryButton("Cancel download") {
                    nllbDownloadThread?.interrupt()
                    status.text = tr("Cancelling NLLB download…")
                }.apply {
                    visibility = android.view.View.GONE
                    layoutParams = matchWrap(top = 8)
                }
                cancelDownload?.let { addView(it) }
            } else {
                addView(secondaryButton("Test NLLB · English → Myanmar") {
                    status.text = tr("Loading NLLB and translating a test sentence…")
                    Thread {
                        val result = try {
                            val started = System.nanoTime()
                            NllbOfflineTranslationEngine(
                                this@SettingsActivity
                            ).use { engine ->
                                val englishToMyanmar = engine.translate(
                                    "Hello, how are you?", "en", "my"
                                )
                                val myanmarToEnglish = engine.translate(
                                    "မင်္ဂလာပါ။ နေကောင်းလား။", "my", "en"
                                )
                                val elapsedMs = (System.nanoTime() - started) / 1_000_000L
                                "NLLB smoke test (" + elapsedMs +
                                    " ms, including model load)\n\nEN → MY:\n" +
                                    englishToMyanmar + "\n\nMY → EN:\n" +
                                    myanmarToEnglish
                            }
                        } catch (e: Throwable) {
                            "NLLB test failed: " +
                                "Check model files and available storage, then retry."
                        }
                        runOnUiThread { status.text = tr(result) }
                    }.start()
                }.apply { layoutParams = matchWrap(top = 10) })

                addView(secondaryButton("Delete NLLB model") {
                    AlertDialog.Builder(this@SettingsActivity)
                        .setTitle("Delete NLLB model?")
                        .setMessage("This removes about 658 MB of downloaded NLLB model files.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Delete") { _, _ ->
                            NllbModelManager.delete(this@SettingsActivity)
                            toast("NLLB model deleted")
                            buildUi()
                        }
                        .showTr()
                }.apply { layoutParams = matchWrap(top = 8) })
            }
        })
    }

    private fun permissionsCard(): View = cardView {
        val micGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(rowLabel("Microphone"))
                addView(body("Only for the voice button."))
            })
            addView(TextView(this@SettingsActivity).apply {
                text = if (micGranted) "Done" else "Grant ›"
                textSize = 14f
                setTextColor(primary)
                setPadding(dp(12), dp(8), 0, dp(8))
                if (!micGranted) setOnClickListener { requestMic() }
            })
        })
        addView(dividerView())
        val photosOk = photosGranted()
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(rowLabel("Photos"))
                addView(body(if (photosPartialOnly())
                    "Selected photos only — new screenshots are " +
                        "not visible. Allow all photos for the " +
                        "screenshot Paste photo chip."
                else "For the screenshot Paste photo chip, " +
                    "pasting copied photos and making stickers " +
                    "from gallery images."))
            })
            addView(TextView(this@SettingsActivity).apply {
                text = when {
                    photosOk -> "Done"
                    photosPartialOnly() -> "Allow all ›"
                    else -> "Grant ›"
                }
                textSize = 14f
                setTextColor(primary)
                setPadding(dp(12), dp(8), 0, dp(8))
                if (!photosOk) setOnClickListener { requestPhotos() }
            })
        })
        addView(dividerView())
        addView(switchRow("OTP paste chip",
            "Show SMS/email one-time codes on the toolbar",
            prefs.otpChip) { prefs.otpChip = it })
        addView(dividerView())
        val smsOk = smsOtpGranted()
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(rowLabel("SMS OTP codes"))
                addView(body("Reads incoming/recent SMS only to find a " +
                    "one-time code for the paste chip. The code is kept " +
                    "in memory only, expires in 10 minutes, and is " +
                    "never stored or logged."))
            })
            addView(TextView(this@SettingsActivity).apply {
                text = if (smsOk) "Done" else "Grant ›"
                textSize = 14f
                setTextColor(primary)
                setPadding(dp(12), dp(8), 0, dp(8))
                if (!smsOk) setOnClickListener { requestSmsOtp() }
            })
        })
        addView(dividerView())
        val notifOk = notificationAccessGranted()
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(rowLabel("Email OTP codes"))
                addView(body("Android has no email permission for " +
                    "keyboards, so this uses notification access: " +
                    "Linka checks mail-app notifications (Gmail, " +
                    "Outlook…) for a code and shows the paste chip. " +
                    "Other apps' notifications are ignored. Optional."))
            })
            addView(TextView(this@SettingsActivity).apply {
                text = if (notifOk) "Done" else "Allow ›"
                textSize = 14f
                setTextColor(primary)
                setPadding(dp(12), dp(8), 0, dp(8))
                if (!notifOk) setOnClickListener {
                    requestNotificationAccess()
                }
            })
        })
        addView(dividerView())
        val updateNotifOk = notificationsGranted()
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(rowLabel("Update notifications"))
                addView(body("When a new version is ready, Linka " +
                    "shows a notification with a Download button. " +
                    "Update checks run once an hour. Optional."))
            })
            addView(TextView(this@SettingsActivity).apply {
                text = if (updateNotifOk) "Done" else "Grant ›"
                textSize = 14f
                setTextColor(primary)
                setPadding(dp(12), dp(8), 0, dp(8))
                if (!updateNotifOk) setOnClickListener {
                    requestNotifications()
                }
            })
        })
        addView(dividerView())
        addView(LinearLayout(this@SettingsActivity).apply {
            setPadding(dp(16), dp(10), dp(16), dp(14))
            addView(body("Internet (AI panel only) and vibration " +
                "need no prompt.\nLast clipboard check: " +
                (getSharedPreferences("linka", MODE_PRIVATE)
                    .getString("clip_event", null) ?: "—")))
        })
    }

    private fun savedTextCard(): View = cardView {
        val store = SavedTextStore(this@SettingsActivity)
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(body("Reusable replies, address, links — insert from " +
                "the bookmark button on the keyboard."))
            val fieldView = inputField("Add saved text…")
            addView(fieldView.apply { layoutParams = matchWrap(top = 8) })
            addView(primaryButton("Add saved text") {
                store.add(fieldView.text.toString())
                buildUi()
            }.apply { layoutParams = matchWrap(top = 10) })
        })
        for (entry in store.all()) {
            addView(dividerView())
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(8), dp(8), dp(8))
                addView(TextView(this@SettingsActivity).apply {
                    text = entry.text
                    textSize = 15f
                    maxLines = 2
                    setTextColor(fg)
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(IconView(this@SettingsActivity, Icon.CLOSE, muted).apply {
                    contentDescription = "Delete saved text"
                    layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
                    setOnClickListener { store.remove(entry.text); buildUi() }
                })
            })
        }
    }

    private fun snippetsCard(): View = cardView {
        val store = SnippetStore(this@SettingsActivity)
        val editing = snippetEditingId?.let { id ->
            store.all().firstOrNull { it.id == id }
        }
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(body("Snippets — named text blocks from the " +
                "Snippets tool. Variables expand on insert: " +
                "{date} {time} {day} {datetime} {year} {clipboard}."))
            val titleField = inputField("Snippet title…").apply {
                setText(editing?.title ?: "")
                layoutParams = matchWrap(top = 8)
            }
            addView(titleField)
            val bodyField = inputField("Snippet text…").apply {
                setText(editing?.body ?: "")
                minLines = 2
                gravity = Gravity.TOP
                layoutParams = matchWrap(top = 8)
            }
            addView(bodyField)
            // Variable picker: tap to append the token to the body.
            val varRow = LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            addView(HorizontalScrollView(this@SettingsActivity).apply {
                isHorizontalScrollBarEnabled = false
                layoutParams = matchWrap(top = 8)
                addView(varRow)
            })
            for (variable in SnippetLogic.VARIABLES) {
                varRow.addView(secondaryButton(variable) {
                    val at = bodyField.selectionStart
                        .takeIf { it >= 0 } ?: bodyField.text.length
                    bodyField.text.insert(at, variable)
                    bodyField.setSelection(at + variable.length)
                    bodyField.requestFocus()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { setMargins(0, 0, dp(6), 0) }
                })
            }
            addView(primaryButton(
                if (editing != null) "Save snippet" else "Add snippet") {
                store.upsert(editing?.id,
                    titleField.text.toString(),
                    bodyField.text.toString())
                snippetEditingId = null
                buildUi()
            }.apply { layoutParams = matchWrap(top = 10) })
            if (editing != null) {
                addView(secondaryButton("Cancel editing") {
                    snippetEditingId = null
                    buildUi()
                }.apply { layoutParams = matchWrap(top = 8) })
            }
        })
        for (entry in store.all()) {
            addView(dividerView())
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(8), dp(8), dp(8))
                addView(LinearLayout(this@SettingsActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(TextView(this@SettingsActivity).apply {
                        text = entry.title
                        textSize = 15f
                        maxLines = 1
                        setTextColor(fg)
                    })
                    addView(TextView(this@SettingsActivity).apply {
                        text = entry.body
                        textSize = 13f
                        maxLines = 2
                        setTextColor(muted)
                    })
                })
                addView(IconView(this@SettingsActivity, Icon.EDIT, muted).apply {
                    contentDescription = "Edit snippet ${entry.title}"
                    layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
                    setOnClickListener {
                        snippetEditingId = entry.id
                        buildUi()
                    }
                })
                addView(IconView(this@SettingsActivity, Icon.CLOSE, muted).apply {
                    contentDescription = "Delete snippet ${entry.title}"
                    layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
                    setOnClickListener {
                        if (snippetEditingId == entry.id) {
                            snippetEditingId = null
                        }
                        store.remove(entry.id)
                        buildUi()
                    }
                })
            })
        }
    }

    private fun shortcutsCard(): View = cardView {
        val store = ShortcutStore(this@SettingsActivity)
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(body("Type the shortcut then Space to expand it " +
                "(case-sensitive; Backspace right after undoes it). " +
                "Example: omw → On my way!"))
            val trigger = inputField("Shortcut (e.g. omw)")
            addView(trigger.apply { layoutParams = matchWrap(top = 8) })
            val expansion = inputField("Expands to…")
            addView(expansion.apply { layoutParams = matchWrap(top = 8) })
            addView(primaryButton("Add shortcut") {
                if (trigger.text.isNotBlank() && expansion.text.isNotBlank()) {
                    store.put(trigger.text.toString(), expansion.text.toString())
                }
                buildUi()
            }.apply { layoutParams = matchWrap(top = 10) })
        })
        for ((k, v) in store.all().entries.sortedBy { it.key }) {
            addView(dividerView())
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(8), dp(8), dp(8))
                addView(TextView(this@SettingsActivity).apply {
                    text = "$k → $v"
                    textSize = 15f
                    setTextColor(fg)
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(IconView(this@SettingsActivity, Icon.CLOSE, muted).apply {
                    contentDescription = "Delete shortcut"
                    layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
                    setOnClickListener { store.remove(k); buildUi() }
                })
            })
        }
    }


    private fun aiCard(): View = cardView {
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            addView(body("Your own key, stored on this device only. " +
                "Free key: aistudio.google.com"))
            addView(fieldLabel("API key").apply {
                layoutParams = matchWrap(top = 12)
            })
            val apiKeyField = inputField("Gemini API key").apply {
                inputType = InputType.TYPE_CLASS_TEXT or
                    InputType.TYPE_TEXT_VARIATION_PASSWORD
                setText(prefs.geminiApiKey)
            }
            addView(apiKeyField.apply { layoutParams = matchWrap(top = 6) })
            addView(fieldLabel("Model").apply { layoutParams = matchWrap(top = 14) })
            val modelField = inputField(
                "Model (default: gemini-3.5-flash-lite, free tier)").apply {
                setText(prefs.geminiModel)
            }
            addView(modelField.apply { layoutParams = matchWrap(top = 6) })
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                layoutParams = matchWrap(top = 14)
                addView(Button(this@SettingsActivity).apply {
                    text = "Save"
                    textSize = 15f
                    isAllCaps = false
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(onPrimary)
                    background = ripple(rounded(primary, 999), 999)
                    minHeight = dp(46)
                    setPadding(dp(28), 0, dp(28), 0)
                    setOnClickListener {
                        prefs.geminiApiKey = apiKeyField.text.toString()
                        prefs.geminiModel = modelField.text.toString()
                        toast("AI settings saved")
                    }
                })
            })
        })
    }

    private fun duckCard(): View = cardView {
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            addView(body("Generate private @duck.com forwarding " +
                "addresses from the keyboard toolbar (Duck email " +
                "tool). Paste your own DuckDuckGo Email token; it " +
                "is stored on this device only and never built " +
                "into the app."))
            addView(fieldLabel("DuckDuckGo Email token").apply {
                layoutParams = matchWrap(top = 14)
            })
            val tokenField = inputField("DuckDuckGo Email token").apply {
                inputType = InputType.TYPE_CLASS_TEXT or
                    InputType.TYPE_TEXT_VARIATION_PASSWORD
                setText(prefs.duckEmailToken)
            }
            addView(tokenField.apply { layoutParams = matchWrap(top = 6) })
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                layoutParams = matchWrap(top = 14)
                addView(Button(this@SettingsActivity).apply {
                    text = "Save"
                    textSize = 15f
                    isAllCaps = false
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(onPrimary)
                    background = ripple(rounded(primary, 999), 999)
                    minHeight = dp(46)
                    setPadding(dp(28), 0, dp(28), 0)
                    setOnClickListener {
                        prefs.duckEmailToken = tokenField.text.toString()
                        toast("Duck email token saved")
                        buildUi()
                    }
                })
            })
        })
    }

    private fun gifCard(): View = cardView {
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            addView(body("GIF search uses GIPHY — no setup needed. " +
                "Optionally enter your own GIPHY key to override; it " +
                "is stored on this device only. Leave the key blank " +
                "to use the built-in GIPHY key."))
            addView(fieldLabel("API key").apply {
                layoutParams = matchWrap(top = 14)
            })
            val gifKeyField = inputField("GIPHY API key (optional)").apply {
                inputType = InputType.TYPE_CLASS_TEXT or
                    InputType.TYPE_TEXT_VARIATION_PASSWORD
                setText(prefs.gifApiKey)
            }
            addView(gifKeyField.apply { layoutParams = matchWrap(top = 6) })
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                layoutParams = matchWrap(top = 14)
                addView(Button(this@SettingsActivity).apply {
                    text = "Save"
                    textSize = 15f
                    isAllCaps = false
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(onPrimary)
                    background = ripple(rounded(primary, 999), 999)
                    minHeight = dp(46)
                    setPadding(dp(28), 0, dp(28), 0)
                    setOnClickListener {
                        prefs.gifApiKey = gifKeyField.text.toString()
                        toast("GIF settings saved")
                    }
                })
            })
        })
    }


    private fun backupCard(): View = cardView {
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(16))
            addView(body("Export everything — settings, saved text, " +
                "shortcuts, notes and learned words — to a JSON file. " +
                "API keys are included only encrypted with a password " +
                "you set in the popup (or Skip to leave them out). " +
                "Import merges your data and replaces settings."))
            addView(primaryButton("Export backup") {
                if (Backup.hasSecrets(this@SettingsActivity)) {
                    showExportPasswordDialog()
                } else {
                    pendingExportPassword = null
                    startExportPicker()
                }
            }.apply { layoutParams = matchWrap(top = 12) })
            addView(secondaryButton("Import backup") {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/json"
                    putExtra(Intent.EXTRA_MIME_TYPES,
                        arrayOf("application/json", "text/plain"))
                }
                startActivityForResult(intent, REQ_IMPORT)
            }.apply { layoutParams = matchWrap(top = 8) })
        })
    }


    private fun startExportPicker() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "keyboard-backup.json")
        }
        startActivityForResult(intent, REQ_EXPORT)
    }

    private fun passwordField(hintText: String) = EditText(this).apply {
        hint = hintText
        inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_VARIATION_PASSWORD
        setSingleLine(true)
        setPadding(dp(16), dp(12), dp(16), dp(12))
    }

    /** Export popup: password encrypts the API keys into the
     *  backup; Skip exports without them. */
    private fun showExportPasswordDialog() {
        val edit = passwordField("Backup password")
        val dialog = AlertDialog.Builder(this)
            .setTitle("Encrypt API keys?")
            .setMessage("Set a password to include your API keys " +
                "encrypted in the backup. You will need the same " +
                "password to restore them. Skip to export without keys.")
            .setView(edit)
            .setNegativeButton("Cancel", null)
            .setNeutralButton("Skip", null)
            .setPositiveButton("Export", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
                .setOnClickListener {
                    dialog.dismiss()
                    pendingExportPassword = null
                    startExportPicker()
                }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener {
                    val password = edit.text.toString()
                    if (password.length < 8) {
                        toast("Use at least 8 characters, or Skip")
                        return@setOnClickListener
                    }
                    dialog.dismiss()
                    pendingExportPassword = password
                    startExportPicker()
                }
        }
        dialog.showTr()
    }

    /** Import popup, shown only for backups with encrypted keys.
     *  Wrong password or Skip restores everything except the keys. */
    private fun showImportPasswordDialog(text: String) {
        val edit = passwordField("Backup password")
        val dialog = AlertDialog.Builder(this)
            .setTitle("Encrypted API keys")
            .setMessage("This backup contains API keys encrypted " +
                "with a password. Enter it to restore them, or " +
                "Skip to restore everything else.")
            .setView(edit)
            .setNegativeButton("Cancel", null)
            .setNeutralButton("Skip keys", null)
            .setPositiveButton("Import", null)
            .create()
        fun runImport(password: String?) {
            Thread {
                try {
                    val summary = Backup.import(this, text, password)
                    runOnUiThread { toast(summary); buildUi() }
                } catch (e: Exception) {
                    runOnUiThread { toast("Invalid backup file — choose a Linka JSON export.") }
                }
            }.start()
        }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
                .setOnClickListener { dialog.dismiss(); runImport(null) }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener {
                    val password = edit.text.toString()
                    if (password.isEmpty()) {
                        toast("Enter the password, or Skip keys")
                        return@setOnClickListener
                    }
                    dialog.dismiss()
                    runImport(password)
                }
        }
        dialog.showTr()
    }

    private fun stickersCard(): View = cardView {
        val stickers = StickerStore.all(this@SettingsActivity)
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(16))
            addView(body("Turn a photo into a sticker (square crop, " +
                "rounded corners, white border). Stickers appear in " +
                "the keyboard's Sticker panel — tap to send, " +
                "long-press to delete."))
            addView(primaryButton("Create sticker from photo") {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                }
                startActivityForResult(intent, REQ_STICKER)
            }.apply { layoutParams = matchWrap(top = 12) })
            if (stickers.isNotEmpty()) {
                addView(body("${stickers.size} sticker(s) saved").apply {
                    layoutParams = matchWrap(top = 10)
                })
                var i = 0
                while (i < stickers.size) {
                    val row = LinearLayout(this@SettingsActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                    }
                    for (j in 0 until 4) {
                        val file = stickers.getOrNull(i + j)
                        row.addView(ImageView(this@SettingsActivity).apply {
                            layoutParams = LinearLayout.LayoutParams(0, dp(72), 1f)
                                .apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            if (file != null) {
                                setImageBitmap(BitmapFactory.decodeFile(file.absolutePath))
                                contentDescription = "Sticker — long-press to delete"
                                setOnLongClickListener {
                                    file.delete()
                                    toast("Sticker deleted")
                                    buildUi()
                                    true
                                }
                            }
                        })
                    }
                    addView(row)
                    i += 4
                }
            }
        })
    }

    private fun privacyCard(): View = cardView {
        addView(LinearLayout(this@SettingsActivity).apply {
            setPadding(dp(16), dp(14), dp(16), dp(16))
            addView(TextView(this@SettingsActivity).apply {
                text = "Typing, learned words and clipboard stay on " +
                    "this device. Network is used only for AI and GIF " +
                    "search (your keys), the voice model download, and " +
                    "update checks.\n\n" +
                    "Password autofill: on login fields this keyboard " +
                    "shows inline suggestions from your chosen autofill " +
                    "service (e.g. Bitwarden). The keyboard cannot read " +
                    "your vault — Android hands it opaque chips, and " +
                    "tapping one fills the field. Set Bitwarden as the " +
                    "autofill service and set Bitwarden → Settings → " +
                    "Autofill → Display autofill suggestions = Inline " +
                    "for the chips to appear here.\n\n" +
                    "In Chrome, also enable third-party autofill " +
                    "(Chrome → Settings → Autofill services → " +
                    "Autofill using another provider), or test in " +
                    "an app login instead."
                textSize = 14.5f
                setLineSpacing(0f, 1.25f)
                setTextColor(muted)
            })
            addView(body(
                "On-device learning data: ${RecentWords(this@SettingsActivity).all().size} words and " +
                    "${BigramStore(this@SettingsActivity).allMap().size} context groups."
            ).apply { layoutParams = matchWrap(top = 12) })
            addView(rowLabel("Auto-expire unpinned clipboard items").apply {
                layoutParams = matchWrap(top = 14)
            })
            addView(segmented(
                listOf("0" to "Never", "1" to "1 hour", "24" to "24 hours"),
                prefs.clipboardExpiryHours.toString()
            ) {
                prefs.clipboardExpiryHours = it.toIntOrNull() ?: 0
                toast(if (prefs.clipboardExpiryHours == 0)
                    "Clipboard expiry disabled"
                else "Unpinned clips expire after ${prefs.clipboardExpiryHours} hours")
            }.apply { layoutParams = matchWrap(top = 8) })
            addView(secondaryButton("Clear learned typing data") {
                AlertDialog.Builder(this@SettingsActivity)
                    .setTitle("Clear typing data?")
                    .setMessage("This removes learned words and next-word predictions stored on this device. Saved text, shortcuts and clipboard history are not affected.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Clear") { _, _ ->
                        RecentWords(this@SettingsActivity).clear()
                        BigramStore(this@SettingsActivity).clear()
                        toast("Learned typing data cleared")
                        buildUi()
                    }
                    .showTr()
            }.apply { layoutParams = matchWrap(top = 8) })
            addView(secondaryButton("Open autofill settings") {
                try {
                    startActivity(
                        Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE)
                            .setData(Uri.parse("package:$packageName"))
                    )
                } catch (e: Exception) {
                    try {
                        startActivity(Intent(Settings.ACTION_SETTINGS))
                    } catch (e2: Exception) { /* nothing else */ }
                }
            }.apply { layoutParams = matchWrap(top = 8) })
        })
    }

    // -------------------------------------------------------------- status
    private fun isKeyboardEnabled(): Boolean =
        getSystemService(InputMethodManager::class.java)
            ?.enabledInputMethodList
            ?.any { it.packageName == packageName } == true

    private fun isKeyboardSelected(): Boolean =
        SetupGateLogic.isSelectedPackage(
            Settings.Secure.getString(
                contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD),
            packageName)

    /**
     * Setup stepper card (v2.30 design): Setup + "x of 3 done",
     * 1 Enable Linka -> 2 Select Linka as keyboard -> 3 Done, with
     * the action button on the current step. Shown on home and as
     * the persistent banner on sub-pages until both steps are done
     * (checked on every rebuild, including onResume). Deliberately
     * NO rainbow bar on top (Han removed it from the mockup).
     */
    private fun setupStepsCard(showOpenSetup: Boolean): View = cardView {
        val enabled = isKeyboardEnabled()
        val selected = isKeyboardSelected()
        val doneCount = (if (enabled) 1 else 0) + (if (selected) 1 else 0)
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(this@SettingsActivity).apply {
                    text = "Setup"
                    textSize = 17f
                    typeface = Typeface.create(
                        "sans-serif-medium", Typeface.NORMAL)
                    setTextColor(fg)
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(TextView(this@SettingsActivity).apply {
                    text = "$doneCount of 3 done"
                    textSize = 12.5f
                    setTextColor(muted)
                })
            })
            addView(setupStep(
                1, "Enable Linka", done = enabled,
                current = !enabled, last = false,
                subtitle = if (enabled) null else
                    "Allow Linka in Android’s keyboard settings.",
                actionLabel = if (enabled) null else "Enable Linka"
            ) {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            }.apply { layoutParams = matchWrap(top = 14) })
            addView(setupStep(
                2, "Select Linka as keyboard", done = selected,
                current = enabled && !selected, last = false,
                subtitle = if (enabled && !selected)
                    "Choose Linka as your current keyboard" else null,
                actionLabel = if (enabled && !selected)
                    "Choose keyboard" else null
            ) {
                getSystemService(InputMethodManager::class.java)
                    ?.showInputMethodPicker()
            })
            addView(setupStep(
                3, "Done", done = enabled && selected,
                current = false, last = true,
                subtitle = null, actionLabel = null
            ) {})
            if (showOpenSetup) {
                addView(secondaryButton("Open setup") {
                    currentPage = "Setup"
                    buildUi()
                }.apply { layoutParams = matchWrap(top = 12) })
            }
        })
    }

    /** One stepper row: check/number circle, connector, label. */
    private fun setupStep(
        num: Int, title: String, done: Boolean, current: Boolean,
        last: Boolean, subtitle: String?, actionLabel: String?,
        onAction: () -> Unit
    ): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        val green = 0xFF10B981.toInt()
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                dp(28), ViewGroup.LayoutParams.MATCH_PARENT)
            addView(TextView(this@SettingsActivity).apply {
                text = if (done) "✓" else num.toString()
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(when {
                    done -> Color.WHITE
                    current -> primary
                    else -> muted
                })
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    if (done) setColor(green) else {
                        setColor(Color.TRANSPARENT)
                        setStroke(maxOf(1, dp(2)),
                            if (current) primary else outlineColor)
                    }
                }
                layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
            })
            if (!last) addView(View(this@SettingsActivity).apply {
                setBackgroundColor(divider)
                layoutParams = LinearLayout.LayoutParams(
                    maxOf(1, dp(2)), 0, 1f).apply {
                    setMargins(0, dp(4), 0, dp(4))
                }
            })
        })
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(3), 0, if (last) 0 else dp(14))
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(this@SettingsActivity).apply {
                text = title
                textSize = 15.5f
                typeface = if (current) Typeface.create(
                    "sans-serif-medium", Typeface.NORMAL)
                    else Typeface.DEFAULT
                setTextColor(if (current) fg else muted)
            })
            if (subtitle != null) addView(body(subtitle).apply {
                layoutParams = matchWrap(top = 3)
            })
            if (actionLabel != null) addView(
                primaryButton(actionLabel, onAction).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { setMargins(0, dp(10), 0, 0) }
                })
        })
    }

    /** Persistent setup banner on sub-pages (stepper card). */
    private fun setupNeededBanner(): View =
        setupStepsCard(showOpenSetup = true)

    private fun requestMic() {
        val askedBefore = getSharedPreferences("linka", MODE_PRIVATE)
            .getBoolean("mic_asked", false)
        if (askedBefore &&
            !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            // Permanently denied: the system dialog will not show again.
            AlertDialog.Builder(this)
                .setTitle("Microphone permission")
                .setMessage("Microphone is blocked for this app. Open Android " +
                    "app settings and allow Microphone, then come back.")
                .setPositiveButton("Open app settings") { _, _ ->
                    startActivity(Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:$packageName")))
                }
                .setNegativeButton("Not now", null)
                .showTr()
            return
        }
        getSharedPreferences("linka", MODE_PRIVATE).edit()
            .putBoolean("mic_asked", true).apply()
        if (shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            AlertDialog.Builder(this)
                .setTitle("Microphone permission")
                .setMessage("The microphone is used only when you tap the mic button, " +
                    "to turn speech into text with Android speech recognition. " +
                    "Nothing is recorded or stored.")
                .setPositiveButton("Continue") { _, _ ->
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
                }
                .setNegativeButton("Not now", null)
                .showTr()
        } else {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
        }
    }

    /** Both halves: RECEIVE_SMS for live codes, READ_SMS for the
     *  recent-inbox re-check when the keyboard opens. */
    private fun smsOtpGranted(): Boolean =
        checkSelfPermission(Manifest.permission.RECEIVE_SMS) ==
            PackageManager.PERMISSION_GRANTED &&
        checkSelfPermission(Manifest.permission.READ_SMS) ==
            PackageManager.PERMISSION_GRANTED

    private fun requestSmsOtp() {
        val perms = arrayOf(
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.READ_SMS)
        val askedBefore = getSharedPreferences("linka", MODE_PRIVATE)
            .getBoolean("sms_otp_asked", false)
        if (askedBefore && !smsOtpGranted() &&
            perms.none { shouldShowRequestPermissionRationale(it) }
        ) {
            AlertDialog.Builder(this)
                .setTitle("SMS OTP codes")
                .setMessage("SMS is blocked for this app. Open Android " +
                    "app settings and allow SMS, then come back.")
                .setPositiveButton("Open app settings") { _, _ ->
                    startActivity(Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:$packageName")))
                }
                .setNegativeButton("Not now", null)
                .showTr()
            return
        }
        getSharedPreferences("linka", MODE_PRIVATE).edit()
            .putBoolean("sms_otp_asked", true).apply()
        if (perms.any { shouldShowRequestPermissionRationale(it) }) {
            AlertDialog.Builder(this)
                .setTitle("SMS OTP codes")
                .setMessage("Linka looks for a one-time code in " +
                    "incoming and recent SMS and shows it as a paste " +
                    "chip on the toolbar. The code is kept in memory " +
                    "only, expires in 10 minutes, and messages are " +
                    "never stored or logged.")
                .setPositiveButton("Continue") { _, _ ->
                    requestPermissions(perms, REQ_SMS_OTP)
                }
                .setNegativeButton("Not now", null)
                .showTr()
        } else {
            requestPermissions(perms, REQ_SMS_OTP)
        }
    }

    /** Notification access (email OTP) is not a runtime
     *  permission: the user toggles it in system settings. */
    private fun notificationAccessGranted(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver, "enabled_notification_listeners")
            ?: return false
        return enabled.split(':').any { flat ->
            val cn = android.content.ComponentName
                .unflattenFromString(flat)
            cn?.packageName == packageName &&
                cn.className == OtpNotificationListener::class.java.name
        }
    }

    private fun requestNotificationAccess() {
        AlertDialog.Builder(this)
            .setTitle("Email OTP codes")
            .setMessage("Android will open Notification access " +
                "settings. Turn on Linka there so it can spot a " +
                "one-time code in mail-app notifications (Gmail, " +
                "Outlook…) and show a paste chip. Only mail apps " +
                "are checked; codes stay in memory only and " +
                "expire in 10 minutes.")
            .setPositiveButton("Open settings") { _, _ ->
                try {
                    startActivity(Intent(
                        Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                } catch (e: Exception) {
                    startActivity(Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:$packageName")))
                }
            }
            .setNegativeButton("Not now", null)
            .showTr()
    }

    /** POST_NOTIFICATIONS (update alerts, v2.53): runtime
     *  permission on Android 13+, always granted before that. */
    private fun notificationsGranted(): Boolean =
        UpdateNotifier.permissionGranted(this)

    private fun requestNotifications() {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        val askedBefore = getSharedPreferences("linka", MODE_PRIVATE)
            .getBoolean("notifications_asked", false)
        if (askedBefore && !notificationsGranted() &&
            !shouldShowRequestPermissionRationale(
                Manifest.permission.POST_NOTIFICATIONS)
        ) {
            AlertDialog.Builder(this)
                .setTitle("Update notifications")
                .setMessage("Notifications are blocked for this app. " +
                    "Open Android app settings and allow " +
                    "Notifications, then come back.")
                .setPositiveButton("Open app settings") { _, _ ->
                    startActivity(Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:$packageName")))
                }
                .setNegativeButton("Not now", null)
                .showTr()
            return
        }
        getSharedPreferences("linka", MODE_PRIVATE).edit()
            .putBoolean("notifications_asked", true).apply()
        if (shouldShowRequestPermissionRationale(
                Manifest.permission.POST_NOTIFICATIONS)) {
            AlertDialog.Builder(this)
                .setTitle("Update notifications")
                .setMessage("Linka checks for a new version once " +
                    "an hour and shows one notification with a " +
                    "Download button when an update is ready. " +
                    "No other notifications.")
                .setPositiveButton("Continue") { _, _ ->
                    requestPermissions(arrayOf(
                        Manifest.permission.POST_NOTIFICATIONS),
                        REQ_NOTIFICATIONS)
                }
                .setNegativeButton("Not now", null)
                .showTr()
        } else {
            requestPermissions(arrayOf(
                Manifest.permission.POST_NOTIFICATIONS),
                REQ_NOTIFICATIONS)
        }
    }

    private fun photoPermissions(): Array<String> =
        if (android.os.Build.VERSION.SDK_INT >= 34) arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        else if (android.os.Build.VERSION.SDK_INT >= 33) arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

    /** Full Photos access. Android 14+ "Select photos" (partial)
     *  does NOT include new screenshots, so it must not read as
     *  Done — the screenshot Paste photo chip cannot see them. */
    private fun photosGranted(): Boolean =
        checkSelfPermission(
            if (android.os.Build.VERSION.SDK_INT >= 33)
                Manifest.permission.READ_MEDIA_IMAGES
            else Manifest.permission.READ_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED

    private fun photosPartialOnly(): Boolean =
        !photosGranted() &&
            android.os.Build.VERSION.SDK_INT >= 34 &&
            checkSelfPermission(
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            ) == PackageManager.PERMISSION_GRANTED

    private fun requestPhotos() {
        val perms = photoPermissions()
        val askedBefore = getSharedPreferences("linka", MODE_PRIVATE)
            .getBoolean("photos_asked", false)
        if (askedBefore && !photosGranted() &&
            perms.none { shouldShowRequestPermissionRationale(it) }
        ) {
            AlertDialog.Builder(this)
                .setTitle("Photos permission")
                .setMessage("Photos is blocked for this app. Open Android " +
                    "app settings and allow Photos, then come back.")
                .setPositiveButton("Open app settings") { _, _ ->
                    startActivity(Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:$packageName")))
                }
                .setNegativeButton("Not now", null)
                .showTr()
            return
        }
        getSharedPreferences("linka", MODE_PRIVATE).edit()
            .putBoolean("photos_asked", true).apply()
        if (perms.any { shouldShowRequestPermissionRationale(it) }) {
            AlertDialog.Builder(this)
                .setTitle("Photos permission")
                .setMessage("Photos access is used only for pasting copied " +
                    "photos and making stickers from gallery images. " +
                    "Nothing is uploaded.")
                .setPositiveButton("Continue") { _, _ ->
                    requestPermissions(perms, REQ_PHOTOS)
                }
                .setNegativeButton("Not now", null)
                .showTr()
        } else {
            requestPermissions(perms, REQ_PHOTOS)
        }
    }

    // ------------------------------------------------------------- helpers
    /** M3 card: surface-container fill, extra-large (28dp) shape,
     *  hairline outline-variant stroke, no shadow. */
    private fun cardBackground() = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(KeyboardVisualMetrics.SETTINGS_CARD_RADIUS_DP).toFloat()
        setColor(card)
        setStroke(maxOf(1, dp(1)), divider)
    }

    /**
     * Keyboard test page (v2.64, FAB): one field per input type so
     * every keyboard behaviour can be tried in one place — Duck
     * chip in email, OTP chip, numpad for number/phone, password
     * privacy, search/URL actions, multiline Enter.
     */
    private fun keyboardTestCard(): View = cardView {
        setPadding(dp(18), dp(16), dp(18), dp(18))
        addView(body(
            "Tap a field and type. Nothing here is saved or sent."))
        val fields = mutableListOf<EditText>()
        fun testField(
            label: String, hint: String, type: Int,
            imeAction: Int = EditorInfo.IME_ACTION_NEXT,
            autofill: String? = null, multiline: Boolean = false
        ) {
            addView(fieldLabel(label).apply {
                setPadding(0, dp(14), 0, dp(6))
            })
            val field = inputField(hint).apply {
                inputType = type
                imeOptions = imeAction
                if (autofill != null && Build.VERSION.SDK_INT >= 26)
                    setAutofillHints(autofill)
                if (multiline) {
                    minLines = 3
                    gravity = Gravity.TOP or Gravity.START
                    isSingleLine = false
                } else isSingleLine = true
            }
            fields.add(field)
            addView(field)
        }
        testField("Text", "Type something…",
            InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        testField("Email", "you@example.com — try the Duck chip",
            InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            autofill = "emailAddress")
        testField("Password", "Password",
            InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_VARIATION_PASSWORD,
            autofill = "password")
        testField("Number", "123.45",
            InputType.TYPE_CLASS_NUMBER or
                InputType.TYPE_NUMBER_FLAG_DECIMAL or
                InputType.TYPE_NUMBER_FLAG_SIGNED)
        testField("Phone", "+974 …",
            InputType.TYPE_CLASS_PHONE, autofill = "phone")
        testField("OTP code", "6-digit code",
            InputType.TYPE_CLASS_NUMBER,
            imeAction = EditorInfo.IME_ACTION_DONE,
            autofill = "smsOTPCode")
        testField("Multiline", "Line one\nLine two…",
            InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
            imeAction = EditorInfo.IME_ACTION_NONE,
            multiline = true)
        testField("Search", "Search…",
            InputType.TYPE_CLASS_TEXT,
            imeAction = EditorInfo.IME_ACTION_SEARCH)
        testField("URL", "https://example.com",
            InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_VARIATION_URI,
            imeAction = EditorInfo.IME_ACTION_GO)
        addView(TextView(this@SettingsActivity).apply {
            text = "Clear all"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(primary)
            background = ripple(
                bordered(Color.TRANSPARENT, 999, outlineColor), 999)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(18)
                gravity = Gravity.CENTER_HORIZONTAL
            }
            setOnClickListener { fields.forEach { it.text.clear() } }
        })
    }

    private fun cardView(fill: LinearLayout.() -> Unit): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBackground()
            clipToOutline = true
            fill()
        }

    /** M3 state layer: primary-tinted ripple over [content]. */
    private fun ripple(content: android.graphics.drawable.Drawable?,
                       radiusDp: Int) = RippleDrawable(
        ColorStateList.valueOf(
            Color.argb(31, Color.red(primary), Color.green(primary),
                Color.blue(primary))),
        content,
        rounded(Color.WHITE, radiusDp)
    )

    private fun m3Switch(initial: Boolean, enabled: Boolean = true,
                         onChange: (Boolean) -> Unit) =
        MaterialSwitchView(this, primary, onPrimary, field,
            outlineColor, muted).apply {
            isChecked = initial
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.38f
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(48))
            setOnCheckedChangeListener { onChange(it) }
        }

    /** Inset hairline, aligned with row text like Gboard. */
    private fun dividerView() = View(this).apply {
        setBackgroundColor(divider)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, dp(1) / 2)
        ).apply { setMargins(dp(20), 0, 0, 0) }
    }

    private fun rowLabel(text: String) = TextView(this).apply {
        this.text = text
        textSize = 16f
        setTextColor(fg)
    }

    private fun fieldLabel(text: String) = TextView(this).apply {
        this.text = text
        textSize = 13.5f
        setTextColor(muted)
    }

    private fun body(text: String) = TextView(this).apply {
        this.text = text
        textSize = 13.5f
        setLineSpacing(0f, 1.25f)
        setTextColor(muted)
    }

    /** M3 outlined text field: surface fill, outline stroke that
     *  thickens and turns primary on focus, 12dp shape. */
    private fun inputField(hintText: String) = EditText(this).apply {
        hint = hintText
        textSize = 15f
        setTextColor(fg)
        setHintTextColor(muted)
        background = bordered(card, 12, outlineColor)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        setOnFocusChangeListener { _, focused ->
            background = if (focused) bordered(card, 12, primary, 2)
                else bordered(card, 12, outlineColor)
        }
    }

    /** M3 segmented button: outlined pill container, divided
     *  segments, selected segment in secondary-container with a
     *  checkmark, state-layer ripple on each segment. */
    private fun segmented(
        options: List<Pair<String, String>>, current: String,
        onPick: (String) -> Unit
    ): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        background = bordered(Color.TRANSPARENT, 999, outlineColor)
        clipToOutline = true
        for ((i, option) in options.withIndex()) {
            val (value, label) = option
            val active = current == value
            if (i > 0) addView(View(this@SettingsActivity).apply {
                setBackgroundColor(outlineColor)
                layoutParams = LinearLayout.LayoutParams(
                    maxOf(1, dp(1)), ViewGroup.LayoutParams.MATCH_PARENT)
            })
            addView(TextView(this@SettingsActivity).apply {
                text = if (active) "✓ $label" else label
                textSize = 14f
                gravity = Gravity.CENTER
                typeface = if (active)
                    Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    else Typeface.DEFAULT
                setTextColor(if (active) onSecondaryContainer else fg)
                background = ripple(
                    if (active) GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        setColor(secondaryContainer)
                        val r = dp(999).toFloat()
                        cornerRadii = floatArrayOf(
                            if (i == 0) r else 0f, if (i == 0) r else 0f,
                            if (i == options.lastIndex) r else 0f,
                            if (i == options.lastIndex) r else 0f,
                            if (i == options.lastIndex) r else 0f,
                            if (i == options.lastIndex) r else 0f,
                            if (i == 0) r else 0f, if (i == 0) r else 0f)
                    } else null, 0)
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
                setOnClickListener { onPick(value) }
            })
        }
    }

    private fun switchRow(
        label: String, subtitle: String?, initial: Boolean,
        onChange: (Boolean) -> Unit
    ): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(20), dp(14), dp(16), dp(14))
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(rowLabel(label))
            if (subtitle != null) addView(TextView(this@SettingsActivity).apply {
                text = subtitle
                textSize = 13.5f
                setTextColor(muted)
                setPadding(0, dp(2), dp(8), 0)
            })
        })
        val toggle = m3Switch(initial) { onChange(it) }
        toggle.contentDescription = label
        addView(toggle)
        // Whole row toggles, like Android Settings list items.
        isClickable = true
        background = ripple(null, 0)
        setOnClickListener { toggle.toggle() }
    }

    private fun sliderRow(
        label: String, valueText: String, progress: Int, max: Int,
        onStop: (() -> Unit)? = null,
        onChange: (Int, TextView) -> Unit
    ): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(14), dp(20), dp(8))
        val valueLabel = TextView(this@SettingsActivity).apply {
            text = valueText
            textSize = 14f
            setTextColor(primary)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(rowLabel(label).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(valueLabel)
        })
        addView(MaterialSliderView(this@SettingsActivity, primary,
            field).apply {
            this.max = max
            this.progress = progress
            contentDescription = label
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48))
            onProgressChanged = { value -> onChange(value, valueLabel) }
            onStopTracking = { onStop?.invoke() }
        })
    }

    /** M3 filled button. */
    private fun primaryButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        textSize = 15f
        isAllCaps = false
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(onPrimary)
        background = ripple(rounded(primary, 999), 999)
        minHeight = dp(48)
        setPadding(dp(24), 0, dp(24), 0)
        setOnClickListener { onClick() }
    }

    /** M3 filled-tonal button. */
    private fun secondaryButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        textSize = 14.5f
        isAllCaps = false
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(onSecondaryContainer)
        background = ripple(rounded(secondaryContainer, 999), 999)
        minHeight = dp(48)
        setPadding(dp(24), 0, dp(24), 0)
        setOnClickListener { onClick() }
    }

    private fun rounded(color: Int, radiusDp: Int) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radiusDp).toFloat()
        setColor(color)
    }

    private fun bordered(color: Int, radiusDp: Int,
                         stroke: Int = divider, strokeDp: Int = 1) =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(color)
            setStroke(maxOf(1, dp(strokeDp)), stroke)
        }

    private fun matchWrap(top: Int = 0, bottom: Int = 0) =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, dp(top), 0, dp(bottom)) }

    /** Settings language (v2.24): translate one UI string. Technical
     *  terms stay English (see SettingsL10n). */
    private fun tr(text: String): String =
        SettingsL10n.t(prefs.settingsLanguage, text)

    /** Translate every label/hint/content-description in a built
     *  view tree. EditText user text is never touched (hint only),
     *  so saved text, dictionary words and keys stay as typed. */
    private fun translateTree(view: View) {
        if (prefs.settingsLanguage != SettingsL10n.MY) return
        view.contentDescription?.toString()?.let {
            view.contentDescription = tr(it)
        }
        if (view is TextView && view !is EditText) {
            view.text?.toString()?.let { view.text = tr(it) }
        }
        if (view is EditText) {
            view.hint?.toString()?.let { view.hint = tr(it) }
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                translateTree(view.getChildAt(i))
            }
        }
    }

    private fun AlertDialog.Builder.showTr(): AlertDialog {
        val dialog = create()
        dialog.showTr()
        dialog.window?.decorView?.let { translateTree(it) }
        return dialog
    }

    private fun AlertDialog.showTr(): AlertDialog {
        show()
        window?.decorView?.let { translateTree(it) }
        return this
    }

    private fun toast(message: String) =
        Toast.makeText(this, tr(message), Toast.LENGTH_SHORT).show()

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQ_MIC = 1
        private const val REQ_EXPORT = 2
        private const val REQ_IMPORT = 3
        private const val REQ_STICKER = 4
        private const val REQ_PHOTOS = 7
        private const val REQ_SMS_OTP = 8
        private const val REQ_NOTIFICATIONS = 9
    }
}



/**
 * Material 3 switch (52x32 track): checked = primary track with a
 * 24dp on-primary thumb and checkmark; unchecked = surface-variant
 * track, outline stroke, 16dp outline thumb. Animated thumb.
 * Classic View, no Material library dependency.
 */
class MaterialSwitchView(
    context: android.content.Context,
    private val primary: Int, private val onPrimary: Int,
    private val trackOff: Int, private val outline: Int,
    private val thumbOff: Int
) : View(context) {
    var isChecked: Boolean = false
        set(value) { field = value; fraction = if (value) 1f else 0f; invalidate() }
    private var fraction = 0f
    private var listener: ((Boolean) -> Unit)? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init { isClickable = true }

    fun setOnCheckedChangeListener(l: (Boolean) -> Unit) { listener = l }

    fun toggle() {
        if (!isEnabled) return
        val target = !isChecked
        // Set without snapping the animation, then animate to it.
        val from = fraction
        isChecked = target
        fraction = from
        android.animation.ValueAnimator.ofFloat(from, if (target) 1f else 0f)
            .apply {
                duration = 180
                addUpdateListener {
                    fraction = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        listener?.invoke(target)
    }

    override fun performClick(): Boolean {
        toggle()
        return super.performClick()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val d = resources.displayMetrics.density
        fun dp(v: Float) = v * d
        val trackW = dp(52f); val trackH = dp(32f)
        val left = (width - trackW) / 2f
        val top = (height - trackH) / 2f
        val rect = RectF(left, top, left + trackW, top + trackH)
        fun blend(a: Int, b: Int, t: Float): Int {
            fun ch(shift: Int) = (((a shr shift) and 0xFF) * (1 - t) +
                ((b shr shift) and 0xFF) * t).toInt()
            return Color.rgb(ch(16), ch(8), ch(0))
        }
        paint.style = Paint.Style.FILL
        paint.color = blend(trackOff, primary, fraction)
        canvas.drawRoundRect(rect, trackH / 2, trackH / 2, paint)
        if (fraction < 1f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(2f)
            paint.color = outline
            paint.alpha = ((1f - fraction) * 255).toInt()
            canvas.drawRoundRect(rect, trackH / 2, trackH / 2, paint)
            paint.alpha = 255
            paint.style = Paint.Style.FILL
        }
        val cx = left + dp(16f) + fraction * dp(20f)
        val cy = top + trackH / 2
        val r = dp(8f) + fraction * dp(4f)
        paint.color = blend(thumbOff, onPrimary, fraction)
        canvas.drawCircle(cx, cy, r, paint)
        if (fraction > 0.5f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(2.2f)
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = primary
            paint.alpha = ((fraction - 0.5f) * 2 * 255).toInt()
            val path = android.graphics.Path().apply {
                moveTo(cx - dp(5f), cy)
                lineTo(cx - dp(1.5f), cy + dp(3.5f))
                lineTo(cx + dp(5.5f), cy - dp(4f))
            }
            canvas.drawPath(path, paint)
            paint.alpha = 255
            paint.style = Paint.Style.FILL
        }
    }
}

/**
 * Material 3 slider: thick rounded active track in primary,
 * surface-container inactive track with an end stop, and the
 * vertical pill handle with a gap in the track around it.
 * Classic View, touch + accessibility friendly.
 */
class MaterialSliderView(
    context: android.content.Context,
    private val primary: Int, private val trackOff: Int
) : View(context) {
    var max: Int = 100
    var progress: Int = 0
        set(value) { field = value.coerceIn(0, max); invalidate() }
    var onProgressChanged: ((Int) -> Unit)? = null
    var onStopTracking: (() -> Unit)? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val d = resources.displayMetrics.density
                val pad = 12f * d
                val usable = (width - pad * 2).coerceAtLeast(1f)
                val value = (((event.x - pad) / usable) * max)
                    .toInt().coerceIn(0, max)
                if (value != progress) {
                    progress = value
                    onProgressChanged?.invoke(value)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                onStopTracking?.invoke()
                performClick()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val d = resources.displayMetrics.density
        fun dp(v: Float) = v * d
        val pad = dp(12f)
        val cy = height / 2f
        val trackH = dp(16f)
        val left = pad
        val right = width - pad
        val frac = if (max == 0) 0f else progress.toFloat() / max
        val hx = left + (right - left) * frac
        val gap = dp(8f)
        paint.style = Paint.Style.FILL
        // Inactive track (right of handle, with gap).
        if (hx + gap < right) {
            paint.color = trackOff
            canvas.drawRoundRect(
                RectF(hx + gap, cy - trackH / 2, right, cy + trackH / 2),
                trackH / 2, trackH / 2, paint)
            // End stop dot.
            paint.color = primary
            canvas.drawCircle(right - dp(8f), cy, dp(2f), paint)
        }
        // Active track (left of handle, with gap).
        if (hx - gap > left) {
            paint.color = primary
            canvas.drawRoundRect(
                RectF(left, cy - trackH / 2, hx - gap, cy + trackH / 2),
                trackH / 2, trackH / 2, paint)
        } else if (frac > 0f) {
            paint.color = primary
            canvas.drawRoundRect(
                RectF(left, cy - trackH / 2, hx, cy + trackH / 2),
                trackH / 2, trackH / 2, paint)
        }
        // Vertical pill handle.
        paint.color = primary
        canvas.drawRoundRect(
            RectF(hx - dp(2f), cy - dp(22f), hx + dp(2f), cy + dp(22f)),
            dp(2f), dp(2f), paint)
    }
}

/**
 * Live miniature of the keyboard for Settings → Appearance. Reads
 * Prefs on every draw, so theme/accent/key-height/label-size/borders/
 * number-row changes show immediately (invalidate on slider/switch).
 */
class KeyboardPreviewView(context: android.content.Context, private val prefs: Prefs) :
    View(context) {

    /** Unsaved customizer draft; null = saved prefs metrics. */
    var draftMetrics: KeyboardCustomizerLogic.Metrics? = null
    /** Preview the Myanmar board instead of English. */
    var previewMyanmar: Boolean = false
    /** Preview the PC layout without changing the saved keyboard mode. */
    var previewPc: Boolean = false
    /** Narrow the board to mimic the floating keyboard footprint. */
    var previewFloating: Boolean = false

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val palette = Palette.of(prefs, context)
        val density = resources.displayMetrics.density
        fun dp(v: Float) = v * density
        paint.style = Paint.Style.FILL
        paint.color = palette.background
        canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()),
            dp(16f), dp(16f), paint)

        val metrics = (draftMetrics ?: prefs.customizerMetrics).validated()
        val rows = mutableListOf<List<String>>()
        if (previewPc) {
            rows.add("Esc F1 F2 F3 F4 F5 F6 F7 F8 F9 F10 F11 F12".split(" "))
            rows.add("` 1 2 3 4 5 6 7 8 9 0 - =".split(" "))
            rows.add("Tab q w e r t y u i o p [ ]".split(" "))
            rows.add("Caps a s d f g h j k l ; ' Enter".split(" "))
            rows.add("Shift z x c v b n m , . / Shift".split(" "))
        } else if (previewMyanmar) {
            rows.add("ဆ တ န မ အ ပ က င သ စ".split(" "))
            rows.add("ေ ျ ိ ် ာ ့ ြ ု ူ း".split(" "))
            rows.add("ဖ ထ ခ လ ဘ ည ာ ရ".split(" "))
            rows.add(listOf("⇧") + "ဇ ဈ ဉ ဋ ဌ ဍ ဎ".split(" ") + listOf("⌫"))
        } else {
            if (prefs.numberRow) rows.add("1 2 3 4 5 6 7 8 9 0".split(" "))
            rows.add("q w e r t y u i o p".split(" "))
            rows.add("a s d f g h j k l".split(" "))
            rows.add(listOf("⇧") + "z x c v b n m".split(" ") + listOf("⌫"))
        }
        // Width percent narrows the board inside the preview.
        val sidePad = maxOf(
            width * (100 - metrics.widthPercent) / 200f,
            if (previewFloating) width * 0.13f else 0f
        )
        val pad = dp(8f) + sidePad
        val gap = dp(metrics.spacingHDp * 2f)
        val bottomH = dp(34f)
        val availH = height - dp(8f) * 2 - bottomH - gap
        // Key height + overall height scale rows in the preview.
        val rowH = (availH / rows.size) *
            (0.72f + 0.28f * (metrics.keyHeightDp - 44) / 28f) *
            (metrics.heightPercent / 100f)
        val labelScale = (if (previewMyanmar) prefs.labelSizeMy
            else prefs.labelSizeEn) / 100f
        var y = dp(8f)
        for (row in rows) {
            // Bottom alphabet row uses the real Shift/Backspace
            // weights so the preview matches the keyboard.
            val specialWeight = if (previewMyanmar)
                BottomRowLogic.MYANMAR_SPECIAL_WEIGHT
            else BottomRowLogic.ENGLISH_SPECIAL_WEIGHT
            val weights = row.map {
                if (it == "⇧" || it == "⌫") specialWeight else 1f
            }
            val unitW = (width - pad * 2 - gap * (row.size - 1)) /
                weights.sum()
            var x = pad
            if (row.size == 9 && "⇧" !in row) x += unitW / 2
            for ((index, label) in row.withIndex()) {
                val keyW = unitW * weights[index]
                val special = label == "⇧" || label == "⌫"
                paint.color = if (special) palette.specialKeyBackground
                    else palette.keyBackground
                val rect = RectF(x, y, x + keyW,
                    y + rowH - dp(metrics.spacingVDp * 2f))
                canvas.drawRoundRect(rect, dp(7f), dp(7f), paint)
                if (prefs.keyBorders) {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = maxOf(1f, dp(0.7f))
                    paint.color = palette.outline
                    canvas.drawRoundRect(rect, dp(7f), dp(7f), paint)
                    paint.style = Paint.Style.FILL
                }
                textPaint.color = palette.keyText
                textPaint.textSize = dp(15f) * labelScale
                val ty = rect.centerY() -
                    (textPaint.descent() + textPaint.ascent()) / 2
                canvas.drawText(label, rect.centerX(), ty, textPaint)
                x += keyW + gap
            }
            y += rowH
        }
        // Bottom row: ?123 · globe · space · enter (accent).
        val by = height - dp(8f) - bottomH
        val widths = listOf(0.16f, 0.11f, 0.52f, 0.21f)
        val labels = if (previewPc) listOf("Ctrl", "Alt", "Space", "Enter")
            else listOf("?123", "🌐",
                if (previewMyanmar) "မြန်မာ" else "English", "⏎")
        var x = pad
        val totalW = width - pad * 2 - gap * 3
        widths.forEachIndexed { i, frac ->
            val w = totalW * frac
            paint.color = if (i == 3) palette.accent
                else palette.specialKeyBackground
            val rect = RectF(x, by, x + w, by + bottomH)
            canvas.drawRoundRect(rect, dp(9f), dp(9f), paint)
            textPaint.color = if (i == 3) palette.onAccent else palette.keyText
            textPaint.textSize = dp(13f)
            val ty = rect.centerY() -
                (textPaint.descent() + textPaint.ascent()) / 2
            canvas.drawText(labels[i], rect.centerX(), ty, textPaint)
            x += w + gap
        }
    }
}
