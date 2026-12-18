package com.han.linka

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * Linka setup + settings. Programmatic framework Views (dependency-free),
 * card-based layout that follows the chosen light/dark theme.
 */
class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    private var dark = false
    private var bg = 0
    private var card = 0
    private var fg = 0
    private var muted = 0
    private var divider = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        buildUi()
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
        bg = if (dark) 0xFF17181C.toInt() else 0xFFF4F5F7.toInt()
        card = if (dark) 0xFF22242A.toInt() else Color.WHITE
        fg = if (dark) 0xFFF2F3F5.toInt() else 0xFF17181C.toInt()
        muted = if (dark) 0xFF9BA1AB.toInt() else 0xFF5F6672.toInt()
        divider = if (dark) 0xFF33363E.toInt() else 0xFFE3E6EB.toInt()

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(36))
            setBackgroundColor(bg)
        }

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            this.text = "လင်"
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(0xFF16324F.toInt())
                setStroke(dp(2), 0xFFC9A227.toInt())
            }
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
        })
        header.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
            addView(TextView(this@SettingsActivity).apply {
                this.text = "Linka လင်္ကာ"
                textSize = 24f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(fg)
            })
            addView(TextView(this@SettingsActivity).apply {
                this.text = "English + မြန်မာ + Computer keyboard · v1.9"
                textSize = 13f
                setTextColor(muted)
            })
        })
        content.addView(header)

        content.addView(setupCard())
        content.addView(permissionsCard())
        content.addView(appearanceCard())
        content.addView(typingCard())
        content.addView(savedTextCard())
        content.addView(shortcutsCard())
        content.addView(aiCard())
        content.addView(privacyCard())

        setContentView(ScrollView(this).apply {
            setBackgroundColor(bg)
            addView(content)
        })
    }

    private fun setupCard(): View = cardView("Setup") {
        val enabled = isLinkaEnabled()
        val selected = isLinkaSelected()
        addView(stepRow(1, "Enable Linka", enabled,
            "Turn on Linka in system keyboard settings"))
        addView(primaryButton("Open keyboard settings") {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        })
        addView(stepRow(2, "Switch to Linka", selected,
            "Pick Linka as your current keyboard"))
        addView(primaryButton("Choose keyboard") {
            getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
        })
        addView(stepRow(3, "Try it", selected,
            "Tap the box and type. Globe key or long-press space cycles EN / မြန်မာ / PC"))
        addView(EditText(this@SettingsActivity).apply {
            hint = "Test typing here… / ဒီမှာ စမ်းရိုက်ကြည့်ပါ…"
            minLines = 2
            setTextColor(fg)
            setHintTextColor(muted)
            background = rounded(if (dark) 0xFF2A2C33.toInt() else 0xFFF0F1F4.toInt(), 10)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = matchWrap(top = 6)
        })
    }

    private fun permissionsCard(): View = cardView("Permissions") {
        val micGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        addView(stepRow(0, "Microphone", micGranted,
            "Only for the voice button. Audio goes to Android speech " +
                "recognition; Linka never records or stores it."))
        if (!micGranted) {
            addView(primaryButton("Grant microphone permission") { requestMic() })
        }
        addView(body("Internet — used only by the AI panel with your own " +
            "Gemini key. Vibration — key-press feedback. These are normal " +
            "permissions, so Android doesn't prompt for them."))
    }

    private fun appearanceCard(): View = cardView("Appearance") {
        addView(body("Theme"))
        val row = LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        for ((value, label) in listOf(
            "system" to "System", "light" to "Light", "dark" to "Dark"
        )) {
            val active = prefs.themeMode == value
            row.addView(TextView(this@SettingsActivity).apply {
                this.text = label
                textSize = 14f
                gravity = Gravity.CENTER
                typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (active) Color.WHITE else fg)
                background = rounded(if (active) prefs.accent else bg, 12)
                layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
                    .apply { setMargins(dp(3), dp(2), dp(3), dp(6)) }
                setOnClickListener { prefs.themeMode = value; buildUi() }
            })
        }
        addView(row)
        addView(body("Accent color"))
        val accentRow = LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        for ((name, color) in Prefs.ACCENTS) {
            accentRow.addView(TextView(this@SettingsActivity).apply {
                this.text = if (prefs.accent == color) "✓" else ""
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                contentDescription = name
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                    if (prefs.accent == color) setStroke(dp(3), fg)
                }
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
                    .apply { setMargins(dp(4), dp(2), dp(4), dp(6)) }
                setOnClickListener { prefs.accent = color; buildUi() }
            })
        }
        addView(accentRow)
        addView(body("Theme preset"))
        val presetRow = LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        for ((value, label) in listOf(
            "default" to "Default", "ocean" to "Ocean", "forest" to "Forest",
            "sunset" to "Sunset", "rose" to "Rose", "mono" to "Mono"
        )) {
            val active = prefs.themePreset == value
            presetRow.addView(TextView(this@SettingsActivity).apply {
                this.text = label
                textSize = 12.5f
                gravity = Gravity.CENTER
                typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (active) Color.WHITE else fg)
                background = rounded(if (active) prefs.accent else bg, 12)
                layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f)
                    .apply { setMargins(dp(2), dp(2), dp(2), dp(6)) }
                setOnClickListener { prefs.themePreset = value; buildUi() }
            })
        }
        addView(presetRow)
        addView(switchRow("Key borders", prefs.keyBorders) { prefs.keyBorders = it })
        addView(switchRow("Number row (Gboard style)", prefs.numberRow) {
            prefs.numberRow = it
        })
        addView(switchRow("Computer (PC) layout", prefs.pcLayoutEnabled) {
            prefs.pcLayoutEnabled = it
            if (!it && prefs.language == "pc") prefs.language = "en"
        })
        addView(body("Full PC QWERTY in the globe-key cycle " +
            "(EN → မြန်မာ → PC), also from the keyboard ⋯ menu → PC. " +
            "Esc, Tab, Caps, Ctrl/Alt, arrows, Home/End/PgUp/PgDn and Del " +
            "send real key events for terminal/remote apps. Tap Ctrl/Alt " +
            "once to latch for the next key, again to lock, again for off."))
        addView(switchRow("PC function row (F1–F12)", prefs.pcFunctionRow) {
            prefs.pcFunctionRow = it
        })
        addView(labelSlider("English key label size",
            { prefs.labelSizeEn }, { prefs.labelSizeEn = it }))
        addView(labelSlider("မြန်မာ key label size",
            { prefs.labelSizeMy }, { prefs.labelSizeMy = it }))
        val heightLabel = body("Key height: ${prefs.keyHeightDp} dp")
        addView(heightLabel)
        addView(SeekBar(this@SettingsActivity).apply {
            max = 28 // 44..72 dp
            progress = prefs.keyHeightDp - 44
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    prefs.keyHeightDp = 44 + value
                    heightLabel.text = "Key height: ${prefs.keyHeightDp} dp"
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
        })
    }

    private fun labelSlider(title: String, get: () -> Int, set: (Int) -> Unit): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val label = body("$title: ${get()}%")
        wrap.addView(label)
        wrap.addView(SeekBar(this).apply {
            max = 75 // 75..150%
            progress = get() - 75
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    set(75 + value)
                    label.text = "$title: ${get()}%"
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
        })
        return wrap
    }

    private fun typingCard(): View = cardView("Typing") {
        addView(switchRow("Vibration on key press", prefs.vibration) { prefs.vibration = it })
        addView(switchRow("Sound on key press", prefs.sound) { prefs.sound = it })
        addView(switchRow("Quick Paste chip after copying", prefs.quickPaste) {
            prefs.quickPaste = it
        })
        addView(switchRow("Auto-capitalize sentences (English)", prefs.autoCapitalize) {
            prefs.autoCapitalize = it
        })
        addView(switchRow("Glide typing (English)", prefs.glideTyping) { prefs.glideTyping = it })
        addView(switchRow("Key preview popup", prefs.keyPreview) { prefs.keyPreview = it })
        addView(switchRow("Auto-correct (English)", prefs.autoCorrect) { prefs.autoCorrect = it })
        addView(switchRow("Double-space for period", prefs.doubleSpacePeriod) {
            prefs.doubleSpacePeriod = it
        })
        addView(switchRow("Word suggestions", prefs.suggestions) { prefs.suggestions = it })
        addView(switchRow("Double-tap key for alternate (MBoard)", prefs.doubleTapAlternate) {
            prefs.doubleTapAlternate = it
        })
        val lpLabel = body("Long-press delay: ${prefs.longPressMs} ms")
        addView(lpLabel)
        addView(SeekBar(this@SettingsActivity).apply {
            max = 40 // 200..600 ms
            progress = (prefs.longPressMs - 200) / 10
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    prefs.longPressMs = 200 + value * 10
                    lpLabel.text = "Long-press delay: ${prefs.longPressMs} ms"
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
        })
        addView(body("Hold a key and slide to choose its secondary / alternate. " +
            "Glide across English letters to type a word. Quick flick on Space " +
            "switches language; hold Space and drag moves the cursor. " +
            "Hold Space and drag to move the cursor. Hold ?123 for " +
            "the number pad (123 / ၁၂၃). Hold , for emoji. Type ေ then a " +
            "consonant and Linka orders it correctly (ကေ). " +
            "Calculator: type 3×4= and tap the result."))
        addView(primaryButton("Clear learned words") {
            RecentWords(this@SettingsActivity).clear()
            toast("Learned words cleared")
        })
    }

    private fun savedTextCard(): View = cardView("Saved text") {
        val store = SavedTextStore(this@SettingsActivity)
        addView(body("Reusable replies, address, links — insert from the " +
            "bookmark button on the keyboard."))
        val field = EditText(this@SettingsActivity).apply {
            hint = "Add saved text…"
            setTextColor(fg); setHintTextColor(muted)
            background = rounded(if (dark) 0xFF2A2C33.toInt() else 0xFFF0F1F4.toInt(), 10)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = matchWrap(top = 4)
        }
        addView(field)
        addView(primaryButton("Add saved text") {
            store.add(field.text.toString())
            buildUi()
        })
        for (entry in store.all()) {
            val row = LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(4))
            }
            row.addView(TextView(this@SettingsActivity).apply {
                text = entry.text
                textSize = 14f
                maxLines = 2
                setTextColor(fg)
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                )
            })
            row.addView(IconView(this@SettingsActivity, Icon.CLOSE, muted).apply {
                contentDescription = "Delete saved text"
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
                setOnClickListener { store.remove(entry.text); buildUi() }
            })
            addView(row)
        }
    }

    private fun shortcutsCard(): View = cardView("Text shortcuts") {
        val store = ShortcutStore(this@SettingsActivity)
        addView(body("Type the shortcut then Space to expand it. " +
            "Example: omw → On my way!"))
        val trigger = EditText(this@SettingsActivity).apply {
            hint = "Shortcut (e.g. omw)"
            setTextColor(fg); setHintTextColor(muted)
            background = rounded(if (dark) 0xFF2A2C33.toInt() else 0xFFF0F1F4.toInt(), 10)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = matchWrap(top = 4)
        }
        addView(trigger)
        val expansion = EditText(this@SettingsActivity).apply {
            hint = "Expands to…"
            setTextColor(fg); setHintTextColor(muted)
            background = rounded(if (dark) 0xFF2A2C33.toInt() else 0xFFF0F1F4.toInt(), 10)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = matchWrap(top = 4)
        }
        addView(expansion)
        addView(primaryButton("Add shortcut") {
            if (trigger.text.isNotBlank() && expansion.text.isNotBlank()) {
                store.put(trigger.text.toString(), expansion.text.toString())
            }
            buildUi()
        })
        for ((k, v) in store.all().entries.sortedBy { it.key }) {
            val row = LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = matchWrap(top = 2)
            }
            row.addView(body("$k → $v").apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(IconView(this@SettingsActivity, Icon.CLOSE, muted).apply {
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
                setOnClickListener { store.remove(k); buildUi() }
            })
            addView(row)
        }
    }

    private fun aiCard(): View = cardView("AI (Gemini)") {
        addView(body("Paste your own Gemini API key to enable Rewrite / Fix " +
            "grammar / EN ⇄ မြန်မာ in the AI panel. Default model " +
            "gemini-3.5-flash-lite is on Google's free tier (rate-limited, " +
            "no billing needed). Stored only on this device (app-private, " +
            "not encrypted), sent only to Google's Gemini API. " +
            "Get a free key at aistudio.google.com."))
        val apiKeyField = EditText(this@SettingsActivity).apply {
            hint = "Gemini API key"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.geminiApiKey)
            setTextColor(fg); setHintTextColor(muted)
            background = rounded(if (dark) 0xFF2A2C33.toInt() else 0xFFF0F1F4.toInt(), 10)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = matchWrap(top = 4)
        }
        addView(apiKeyField)
        val modelField = EditText(this@SettingsActivity).apply {
            hint = "Model (default: gemini-3.5-flash-lite, free tier)"
            setText(prefs.geminiModel)
            setTextColor(fg); setHintTextColor(muted)
            background = rounded(if (dark) 0xFF2A2C33.toInt() else 0xFFF0F1F4.toInt(), 10)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = matchWrap(top = 8)
        }
        addView(modelField)
        addView(primaryButton("Save AI settings") {
            prefs.geminiApiKey = apiKeyField.text.toString()
            prefs.geminiModel = modelField.text.toString()
            toast("AI settings saved")
        })
    }

    private fun privacyCard(): View = cardView("Privacy") {
        addView(body("Typing, clipboard history and recent words never leave " +
            "this device. Clipboard entries flagged sensitive by other apps " +
            "are not stored. The only network use is the AI panel, only when " +
            "you tap an AI action with your own API key."))
    }

    // -------------------------------------------------------------- status
    private fun isLinkaEnabled(): Boolean =
        getSystemService(InputMethodManager::class.java)
            ?.enabledInputMethodList
            ?.any { it.packageName == packageName } == true

    private fun isLinkaSelected(): Boolean =
        Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.startsWith(packageName) == true

    private fun requestMic() {
        if (shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            AlertDialog.Builder(this)
                .setTitle("Microphone permission")
                .setMessage("Linka uses the microphone only when you tap the mic button, " +
                    "to turn speech into text with Android speech recognition. " +
                    "Nothing is recorded or stored by Linka.")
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
    private fun cardView(title: String, fill: LinearLayout.() -> Unit): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(card)
                setStroke(dp(1), divider)
            }
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = matchWrap(top = 14)
            addView(TextView(this@SettingsActivity).apply {
                this.text = title.uppercase()
                textSize = 12.5f
                letterSpacing = 0.08f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(muted)
                setPadding(0, 0, 0, dp(6))
            })
            fill()
        }

    private fun stepRow(num: Int, title: String, done: Boolean, desc: String): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(2))
            addView(TextView(this@SettingsActivity).apply {
                this.text = if (done) "✓" else if (num > 0) num.toString() else "○"
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (done) 0xFF16A34A.toInt() else prefs.accent)
                }
                layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
            })
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), 0, 0, 0)
                addView(TextView(this@SettingsActivity).apply {
                    this.text = title
                    textSize = 15f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(fg)
                })
                addView(TextView(this@SettingsActivity).apply {
                    this.text = desc
                    textSize = 13f
                    setTextColor(muted)
                })
            })
        }

    private fun body(text: String) = TextView(this).apply {
        this.text = text
        textSize = 13.5f
        setTextColor(muted)
        setPadding(0, dp(4), 0, dp(6))
    }

    private fun primaryButton(label: String, onClick: () -> Unit) = Button(this).apply {
        this.text = label
        textSize = 14f
        isAllCaps = false
        setTextColor(Color.WHITE)
        background = rounded(prefs.accent, 12)
        minHeight = dp(48)
        layoutParams = matchWrap(top = 6, bottom = 6)
        setOnClickListener { onClick() }
    }

    private fun switchRow(label: String, initial: Boolean, onChange: (Boolean) -> Unit) =
        Switch(this).apply {
            this.text = label
            textSize = 15f
            setTextColor(fg)
            isChecked = initial
            thumbTintList = android.content.res.ColorStateList.valueOf(prefs.accent)
            trackTintList = android.content.res.ColorStateList.valueOf(divider)
            setPadding(0, dp(8), 0, dp(8))
            layoutParams = matchWrap()
            setOnCheckedChangeListener { _, checked -> onChange(checked) }
        }

    private fun rounded(color: Int, radiusDp: Int) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radiusDp).toFloat()
        setColor(color)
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
