package com.han.linka

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * Keyboard setup + settings. Programmatic framework Views (dependency-free).
 * Grouped-card layout: near-black background, section labels above cards,
 * hairline dividers between rows, accent segmented control / switches /
 * sliders. Light theme uses the same layout with a light palette.
 */
class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    // In-app update state (kept across buildUi() rebuilds on resume).
    private var updateStatus: String? = null
    private var updateRelease: Updater.Release? = null
    private var updateBusy = false
    private var downloadedApk: java.io.File? = null
    private var updateStatusView: TextView? = null
    private var dark = false
    private var bg = 0
    private var card = 0
    private var field = 0
    private var fg = 0
    private var muted = 0
    private var divider = 0
    private var scrollView: ScrollView? = null
    private var savedScrollY = 0
    // Only Appearance starts open; the rest are one tap away, so the
    // first screen is setup + theme, not every control at once.
    private val expandedSections = mutableSetOf("Appearance")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        buildUi()
        maybeRequestMic()
        // Quiet auto-check at most every 6 hours; result shows in the
        // App update card. Failures (e.g. private repo, no token) stay
        // in the card only, no toast.
        if (System.currentTimeMillis() - prefs.lastUpdateCheck > 6 * 3600_000L) {
            checkForUpdate(manual = false)
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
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
        if (::prefs.isInitialized) buildUi()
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
    }

    // ------------------------------------------------------------------ UI
    private fun buildUi() {
        dark = prefs.isDark(this)
        bg = if (dark) 0xFF0E1116.toInt() else 0xFFF2F4F7.toInt()
        card = if (dark) 0xFF1A1F27.toInt() else Color.WHITE
        field = if (dark) 0xFF12161D.toInt() else 0xFFEEF1F5.toInt()
        fg = if (dark) 0xFFF4F4F6.toInt() else 0xFF17181C.toInt()
        muted = if (dark) 0xFFA7ABB8.toInt() else 0xFF5F6672.toInt()
        divider = if (dark) 0xFF2A3038.toInt() else 0xFFE2E6EC.toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
        }
        // Top bar
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(10), dp(16), dp(10))
            addView(TextView(this@SettingsActivity).apply {
                text = "←"
                textSize = 22f
                setTextColor(fg)
                gravity = Gravity.CENTER
                contentDescription = "Back"
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
                setOnClickListener { finish() }
            })
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@SettingsActivity).apply {
                    text = "Keyboard Settings"
                    textSize = 21f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(fg)
                })
            })
        })
        root.addView(dividerView())

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(36))
        }
        // Search filters whole sections by title + keywords, so a long
        // settings list stays quick to scan. Typing never rebuilds the
        // screen (no focus/scroll loss); it only toggles visibility.
        // label -> (header, card, search haystack, chevron)
        val sections = mutableListOf<SectionEntry>()
        fun addSection(label: String, icon: Icon, keywords: String, card: View) {
            val chevron = TextView(this@SettingsActivity).apply {
                textSize = 16f
                setTextColor(muted)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            }
            val header = sectionLabel(label, icon, chevron)
            fun applyExpanded() {
                val open = label in expandedSections
                card.visibility = if (open) View.VISIBLE else View.GONE
                chevron.text = if (open) "⌄" else "›"
            }
            header.isClickable = true
            header.contentDescription = label
            header.setOnClickListener {
                if (label in expandedSections) expandedSections.remove(label)
                else expandedSections.add(label)
                applyExpanded()
            }
            applyExpanded()
            sections.add(SectionEntry(label, header, card,
                (label + " " + keywords).lowercase(), chevron))
            content.addView(header)
            content.addView(card)
        }
        val noResults = body("No settings match your search.").apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(28), 0, 0)
            visibility = View.GONE
        }
        val searchField = EditText(this).apply {
            hint = "Search settings…"
            textSize = 15f
            setTextColor(fg)
            setHintTextColor(muted)
            background = bordered(field, 14)
            setPadding(dp(16), dp(13), dp(16), dp(13))
            isSingleLine = true
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(c: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun onTextChanged(c: CharSequence?, a: Int, b: Int, d: Int) {
                    val q = c?.toString()?.trim()?.lowercase().orEmpty()
                    var anyVisible = false
                    for (entry in sections) {
                        val match = q.isEmpty() || q.split(" ")
                            .all { it.isEmpty() || entry.haystack.contains(it) }
                        entry.header.visibility =
                            if (match) View.VISIBLE else View.GONE
                        // Searching opens matching sections; clearing the
                        // search restores the collapsed/expanded state.
                        val open = q.isNotEmpty() ||
                            entry.label in expandedSections ||
                            entry.label.isEmpty()
                        entry.card.visibility =
                            if (match && open) View.VISIBLE else View.GONE
                        entry.chevron?.text =
                            if (open) "⌄" else "›"
                        if (match) anyVisible = true
                    }
                    noResults.visibility =
                        if (anyVisible) View.GONE else View.VISIBLE
                }
                override fun afterTextChanged(e: Editable?) {}
            })
        }
        content.addView(searchField)
        content.addView(noResults)
        // Setup has no section label (it is the first thing to do).
        val setup = setupCard()
        sections.add(SectionEntry("", View(this), setup,
            "setup enable switch keyboard try typing", null))
        content.addView(setup.apply {
            layoutParams = matchWrap(top = 14)
        })
        addSection("App update", Icon.UNDO,
            "update version github release download install token", updateCard())
        addSection("Appearance", Icon.EMOJI,
            "theme light dark accent color key height label size number row borders pc layout function",
            appearanceCard())
        addSection("Typing", Icon.KEYBOARD,
            "auto correct suggestions vibration sound volume glide preview capitalize double space paste long press learned",
            typingCard())
        addSection("Permissions", Icon.CHECK,
            "microphone mic permission internet vibration", permissionsCard())
        addSection("Voice", Icon.MIC,
            "voice offline myanmar speech model download mic dictate", voiceCard())
        addSection("Saved text", Icon.BOOKMARK,
            "saved text replies address links bookmark", savedTextCard())
        addSection("Text shortcuts", Icon.EDIT,
            "shortcuts expand abbreviation omw", shortcutsCard())
        addSection("AI (Gemini)", Icon.SPARKLE,
            "ai gemini api key model rewrite grammar translate tone", aiCard())
        addSection("GIF", Icon.EMOJI,
            "gif giphy api key search trending sticker animation", gifCard())
        addSection("Privacy", Icon.PIN,
            "privacy data clipboard learned local", privacyCard())

        savedScrollY = scrollView?.scrollY ?: savedScrollY
        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            isFillViewport = true
            addView(content)
        }
        scrollView = scroll
        root.addView(scroll)
        setContentView(root)
        // Restore position after rebuilds (theme/accent/resume) and
        // fade the content in gently instead of a hard swap.
        if (savedScrollY > 0) scroll.post { scroll.scrollTo(0, savedScrollY) }
        content.alpha = 0f
        content.animate().alpha(1f).setDuration(180).start()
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
                background = bordered(field, 10)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = matchWrap(top = 12)
            })
            addView(body("Globe key or long-press space cycles " +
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
                setTextColor(prefs.accent)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(2), prefs.accent)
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
                setTextColor(prefs.accent)
            })
        }

    private fun updateCard(): View = cardView {
        val versionDisplay = Updater.installedDisplay(this@SettingsActivity)
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(rowLabel(versionDisplay))
            addView(body("From GitHub Releases. Private repo: add a " +
                "read-only token below (stays on this device)."))
            val status = body(updateStatus ?: "Not checked yet.")
                .apply { setPadding(0, dp(8), 0, 0) }
            updateStatusView = status
            addView(status)

            val release = updateRelease
            val apk = downloadedApk
            when {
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

            addView(fieldLabel("GitHub token (private repo only)")
                .apply { setPadding(0, dp(16), 0, dp(6)) })
            val tokenField = inputField("github_pat_…").apply {
                setText(prefs.githubToken)
                inputType = InputType.TYPE_CLASS_TEXT or
                    InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            addView(tokenField)
            addView(secondaryButton("Save token") {
                prefs.githubToken = tokenField.text.toString()
                toast(if (prefs.githubToken.isBlank()) "Token cleared"
                      else "Token saved on this device")
                checkForUpdate(manual = true)
            }.apply { layoutParams = matchWrap(top = 8) })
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
                val release = Updater.checkLatest(this, prefs.githubToken)
                prefs.lastUpdateCheck = System.currentTimeMillis()
                runOnUiThread {
                    updateBusy = false
                    updateRelease = release
                    updateStatus = if (release.newerThanInstalled)
                        "Update available (${release.displayVersion})."
                    else
                        "You are up to date (latest ${release.displayVersion})."
                    if (manual && release.newerThanInstalled)
                        toast("Update available: ${release.displayVersion}")
                    buildUi()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    updateBusy = false
                    updateStatus = e.message ?: "Update check failed"
                    buildUi()
                }
            }
        }.start()
    }

    private fun downloadUpdate(release: Updater.Release) {
        if (updateBusy) return
        updateBusy = true
        updateStatus = "Downloading ${release.displayVersion}… 0%"
        buildUi()
        Thread {
            try {
                val apk = Updater.download(this, release, prefs.githubToken) { pct ->
                    runOnUiThread {
                        updateStatus = "Downloading ${release.displayVersion}… $pct%"
                        updateStatusView?.text = updateStatus
                    }
                }
                runOnUiThread {
                    updateBusy = false
                    downloadedApk = apk
                    updateStatus = "Downloaded and verified ${release.displayVersion}. " +
                        "Tap Install update."
                    buildUi()
                    if (Updater.canInstall(this)) {
                        Updater.install(this, apk)
                    } else {
                        toast("Allow installs from this app, then tap Install")
                        Updater.requestInstallPermission(this)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    updateBusy = false
                    updateStatus = e.message ?: "Download failed"
                    buildUi()
                }
            }
        }.start()
    }

    private fun appearanceCard(): View = cardView {
        // Theme segmented control
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(rowLabel("Theme"))
            addView(segmented(
                listOf("system" to "System", "light" to "Light", "dark" to "Dark"),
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
            addView(rowLabel("Accent color").apply {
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
        addView(sliderRow("Key height", "${prefs.keyHeightDp * 100 / 54}%",
            prefs.keyHeightDp - 44, 28) { value, label ->
            prefs.keyHeightDp = 44 + value
            label.text = "${prefs.keyHeightDp * 100 / 54}%"
        })
        addView(dividerView())
        addView(sliderRow("English key label size", "${prefs.labelSizeEn}%",
            prefs.labelSizeEn - 75, 75) { value, label ->
            prefs.labelSizeEn = 75 + value
            label.text = "${prefs.labelSizeEn}%"
        })
        addView(dividerView())
        addView(sliderRow("မြန်မာ key label size", "${prefs.labelSizeMy}%",
            prefs.labelSizeMy - 75, 75) { value, label ->
            prefs.labelSizeMy = 75 + value
            label.text = "${prefs.labelSizeMy}%"
        })
        addView(dividerView())
        addView(switchRow("Number row", "Show dedicated row above letters",
            prefs.numberRow) { prefs.numberRow = it })
        addView(dividerView())
        addView(switchRow("Key borders", null, prefs.keyBorders) { prefs.keyBorders = it })
        addView(dividerView())
        addView(switchRow("Computer (PC) layout",
            "Full PC QWERTY in the globe-key cycle (EN → မြန်မာ → PC)",
            prefs.pcLayoutEnabled) {
            prefs.pcLayoutEnabled = it
            if (!it && prefs.language == "pc") prefs.language = "en"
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

    private fun typingCard(): View = cardView {
        addView(switchRow("Auto-correct", "English", prefs.autoCorrect) {
            prefs.autoCorrect = it
        })
        addView(dividerView())
        addView(switchRow("Suggestions", "Word suggestions above the keys",
            prefs.suggestions) { prefs.suggestions = it })
        addView(dividerView())
        addView(switchRow("Vibration", "On key press", prefs.vibration) {
            prefs.vibration = it
        })
        addView(dividerView())
        addView(switchRow("Sound on keypress", "Key click — tap Test to hear it", prefs.sound) { prefs.sound = it })
        addView(sliderRow("Key sound volume", "${prefs.soundVolume}%",
            prefs.soundVolume, 100,
            onChange = { value, label ->
                prefs.soundVolume = value
                label.text = "$value%"
            },
            onStop = {
                ClickSound.play(this@SettingsActivity, prefs.soundVolume)
            }))
        addView(LinearLayout(this@SettingsActivity).apply {
            setPadding(dp(16), 0, dp(16), dp(12))
            addView(secondaryButton("Test key sound") {
                ClickSound.play(this@SettingsActivity, prefs.soundVolume)
            })
        })
        addView(dividerView())
        addView(switchRow("Glide typing", "Swipe across English letters",
            prefs.glideTyping) { prefs.glideTyping = it })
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
        addView(switchRow("Quick Paste chip", "After copying", prefs.quickPaste) {
            prefs.quickPaste = it
        })
        addView(dividerView())
        addView(switchRow("Double-tap key for alternate",
            "English keys; မြန်မာ ျြွှိီဲ့ံ်္ always toggles",
            prefs.doubleTapAlternate) { prefs.doubleTapAlternate = it })
        addView(dividerView())
        addView(sliderRow("Long-press delay", "${prefs.longPressMs} ms",
            (prefs.longPressMs - 200) / 10, 40) { value, label ->
            prefs.longPressMs = 200 + value * 10
            label.text = "${prefs.longPressMs} ms"
        })
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(16))
            addView(body("Hold a key and slide for its alternate. " +
                "Flick Space to switch language; hold Space and drag " +
                "for the cursor."))
            addView(secondaryButton("Clear learned words") {
                RecentWords(this@SettingsActivity).clear()
                toast("Learned words cleared")
            }.apply { layoutParams = matchWrap(top = 8) })
        })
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
                status.text = "Testing model…"
                Thread {
                    val result = try {
                        VoiceModel.selfTest(this@SettingsActivity)
                    } catch (e: Throwable) {
                        "Test failed: ${e.message ?: e.javaClass.simpleName}"
                    }
                    VoiceDiag.record(this@SettingsActivity, result)
                    runOnUiThread { status.text = result }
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
                    status.text = "Downloading… 0%"
                    Thread {
                        try {
                            VoiceModel.download(this@SettingsActivity) { pct ->
                                runOnUiThread { status.text = "Downloading… $pct%" }
                            }
                            runOnUiThread {
                                voiceDownloading = false
                                toast("Voice model ready — tap mic on Myanmar layout")
                                buildUi()
                            }
                        } catch (e: Exception) {
                            VoiceDiag.record(this@SettingsActivity,
                                "Model download failed: ${e.message}")
                            runOnUiThread {
                                voiceDownloading = false
                                // Do NOT rebuild UI here: that wiped the
                                // error message before it could be read.
                                status.visibility = android.view.View.VISIBLE
                                status.text = "Download failed: " +
                                    (e.message ?: "check internet and retry") +
                                    " — tap Download to retry"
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
                setTextColor(prefs.accent)
                setPadding(dp(12), dp(8), 0, dp(8))
                if (!micGranted) setOnClickListener { requestMic() }
            })
        })
        addView(dividerView())
        addView(LinearLayout(this@SettingsActivity).apply {
            setPadding(dp(16), dp(10), dp(16), dp(14))
            addView(body("Internet (AI panel only) and vibration " +
                "need no prompt."))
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

    private fun shortcutsCard(): View = cardView {
        val store = ShortcutStore(this@SettingsActivity)
        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(body("Type the shortcut then Space to expand it. " +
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
                    setTextColor(Color.WHITE)
                    background = rounded(prefs.accent, 10)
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
                    setTextColor(Color.WHITE)
                    background = rounded(prefs.accent, 10)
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

    private fun privacyCard(): View = cardView {
        addView(LinearLayout(this@SettingsActivity).apply {
            setPadding(dp(16), dp(14), dp(16), dp(16))
            addView(TextView(this@SettingsActivity).apply {
                text = "Typing, learned words and clipboard stay on " +
                    "this device. Network is used only for AI and GIF " +
                    "search (your keys), the voice model download, and " +
                    "update checks."
                textSize = 14.5f
                setLineSpacing(0f, 1.25f)
                setTextColor(muted)
            })
        })
    }

    // -------------------------------------------------------------- status
    private fun isKeyboardEnabled(): Boolean =
        getSystemService(InputMethodManager::class.java)
            ?.enabledInputMethodList
            ?.any { it.packageName == packageName } == true

    private fun isKeyboardSelected(): Boolean =
        Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.startsWith(packageName) == true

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
                .show()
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
                .show()
        } else {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
        }
    }

    // ------------------------------------------------------------- helpers
    private data class SectionEntry(
        val label: String, val header: View, val card: View,
        val haystack: String, val chevron: TextView?
    )

    private fun sectionLabel(title: String, icon: Icon, chevron: TextView): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(18), 0, dp(6))
            addView(IconView(this@SettingsActivity, icon, prefs.accent, 17f).apply {
                layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
            })
            addView(TextView(this@SettingsActivity).apply {
                text = title.uppercase()
                textSize = 12.5f
                letterSpacing = 0.1f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(muted)
                setPadding(dp(7), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(chevron)
        }

    private fun cardView(fill: LinearLayout.() -> Unit): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bordered(card, 20)
            clipToOutline = true
            fill()
        }

    private fun dividerView() = View(this).apply {
        setBackgroundColor(divider)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, dp(1) / 2))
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

    private fun inputField(hintText: String) = EditText(this).apply {
        hint = hintText
        textSize = 15f
        setTextColor(fg)
        setHintTextColor(muted)
        background = bordered(field, 10)
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }

    private fun segmented(
        options: List<Pair<String, String>>, current: String,
        onPick: (String) -> Unit
    ): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        background = bordered(field, 12)
        setPadding(dp(4), dp(4), dp(4), dp(4))
        for ((value, label) in options) {
            val active = current == value
            addView(TextView(this@SettingsActivity).apply {
                text = label
                textSize = 15f
                gravity = Gravity.CENTER
                typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (active) Color.WHITE else muted)
                background = if (active) rounded(prefs.accent, 9) else null
                layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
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
        setPadding(dp(16), dp(12), dp(12), dp(12))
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
        addView(Switch(this@SettingsActivity).apply {
            isChecked = initial
            showText = false
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(Color.WHITE, if (dark) 0xFFC9CDD6.toInt() else Color.WHITE)
            )
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(prefs.accent, divider)
            )
            setOnCheckedChangeListener { _, checked -> onChange(checked) }
        })
    }

    private fun sliderRow(
        label: String, valueText: String, progress: Int, max: Int,
        onStop: (() -> Unit)? = null,
        onChange: (Int, TextView) -> Unit
    ): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(8))
        val valueLabel = TextView(this@SettingsActivity).apply {
            text = valueText
            textSize = 14f
            setTextColor(prefs.accent)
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
        addView(SeekBar(this@SettingsActivity).apply {
            this.max = max
            this.progress = progress
            progressTintList = ColorStateList.valueOf(prefs.accent)
            thumbTintList = ColorStateList.valueOf(prefs.accent)
            progressBackgroundTintList = ColorStateList.valueOf(divider)
            setPadding(0, dp(8), 0, dp(4))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    onChange(value, valueLabel)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) { onStop?.invoke() }
            })
        })
    }

    private fun primaryButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        textSize = 15f
        isAllCaps = false
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.WHITE)
        background = rounded(prefs.accent, 10)
        minHeight = dp(48)
        setOnClickListener { onClick() }
    }

    private fun secondaryButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        textSize = 14.5f
        isAllCaps = false
        setTextColor(fg)
        background = bordered(field, 10)
        minHeight = dp(46)
        setOnClickListener { onClick() }
    }

    private fun rounded(color: Int, radiusDp: Int) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radiusDp).toFloat()
        setColor(color)
    }

    private fun bordered(color: Int, radiusDp: Int) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radiusDp).toFloat()
        setColor(color)
        setStroke(maxOf(1, dp(1)), divider)
    }

    private fun matchWrap(top: Int = 0, bottom: Int = 0) =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, dp(top), 0, dp(bottom)) }

    private fun toast(message: String) =
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQ_MIC = 1
    }
}
