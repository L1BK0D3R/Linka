package com.han.linka

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * Linka settings + setup. UI is programmatic (framework Views only) to keep
 * the project dependency-free.
 */
class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(32))
        }
        content.addView(title("Linka လင်္ကာ"))
        content.addView(body("English + မြန်မာ keyboard with clipboard, emoji, voice and AI."))

        // ---------------------------------------------------------- setup
        content.addView(section("Setup"))
        content.addView(button("1. Enable Linka in system settings") {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        })
        content.addView(button("2. Switch to Linka keyboard") {
            getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
        })
        content.addView(body("Then tap the test box below and type. Switch EN / မြန်မာ with the language key (or long-press space)."))
        content.addView(EditText(this).apply {
            hint = "Test typing here… / ဒီမှာ စမ်းရိုက်ကြည့်ပါ…"
            minLines = 2
        })

        // ---------------------------------------------------------- theme
        content.addView(section("Theme"))
        val themeGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val themeOptions = listOf("system" to "System", "light" to "Light", "dark" to "Dark")
        for ((value, label) in themeOptions) {
            themeGroup.addView(RadioButton(this).apply {
                text = label
                isChecked = prefs.themeMode == value
                setOnClickListener { prefs.themeMode = value }
            })
        }
        content.addView(themeGroup)

        content.addView(body("Accent color"))
        val accentRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((name, color) in Prefs.ACCENTS) {
            accentRow.addView(Button(this).apply {
                text = "●"
                textSize = 20f
                setTextColor(color)
                contentDescription = name
                layoutParams = LinearLayout.LayoutParams(0, dp(52), 1f)
                setOnClickListener {
                    prefs.accent = color
                    toast("Accent: $name")
                }
            })
        }
        content.addView(accentRow)

        // ------------------------------------------------------- feel/size
        content.addView(section("Typing feel"))
        content.addView(switchRow("Vibration on key press", prefs.vibration) {
            prefs.vibration = it
        })
        content.addView(switchRow("Sound on key press", prefs.sound) {
            prefs.sound = it
        })

        val heightLabel = body("Key height: ${prefs.keyHeightDp} dp")
        content.addView(heightLabel)
        content.addView(SeekBar(this).apply {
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

        // ------------------------------------------------------------ voice
        content.addView(section("Voice input"))
        content.addView(body("The 🎤 button uses Android speech recognition (English or မြန်မာ, following the current layout). It needs microphone permission:"))
        content.addView(button("Grant microphone permission") {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                toast("Microphone permission already granted")
            } else {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            }
        })

        // --------------------------------------------------------------- AI
        content.addView(section("AI (Gemini)"))
        content.addView(body(
            "Paste your own Gemini API key to enable Rewrite / Fix grammar / " +
                "EN ⇄ မြန်မာ in the ✨ panel. The key is stored only on this " +
                "device (app-private storage, not encrypted) and sent only to " +
                "Google's Gemini API. Get a key at aistudio.google.com."
        ))
        val apiKeyField = EditText(this).apply {
            hint = "Gemini API key"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.geminiApiKey)
        }
        content.addView(apiKeyField)
        val modelField = EditText(this).apply {
            hint = "Model (e.g. gemini-2.0-flash)"
            setText(prefs.geminiModel)
        }
        content.addView(modelField)
        content.addView(button("Save AI settings") {
            prefs.geminiApiKey = apiKeyField.text.toString()
            prefs.geminiModel = modelField.text.toString()
            toast("AI settings saved")
        })

        // ---------------------------------------------------------- privacy
        content.addView(section("Privacy"))
        content.addView(body(
            "Typing, clipboard history and recent words never leave this device. " +
                "Clipboard entries flagged sensitive by other apps are not stored. " +
                "The only network use is the AI panel, and only when you tap an " +
                "AI action with your own API key."
        ))

        setContentView(ScrollView(this).apply { addView(content) })
    }

    // ------------------------------------------------------------- helpers
    private fun title(text: String) = TextView(this).apply {
        this.text = text
        textSize = 28f
        typeface = Typeface.DEFAULT_BOLD
    }

    private fun section(text: String) = TextView(this).apply {
        this.text = text
        textSize = 18f
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(24), 0, dp(8))
    }

    private fun body(text: String) = TextView(this).apply {
        this.text = text
        textSize = 14f
        setPadding(0, dp(4), 0, dp(8))
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, dp(4), 0, dp(4)) }
        setOnClickListener { onClick() }
    }

    private fun switchRow(label: String, initial: Boolean, onChange: (Boolean) -> Unit) =
        Switch(this).apply {
            text = label
            textSize = 15f
            isChecked = initial
            setPadding(0, dp(8), 0, dp(8))
            setOnCheckedChangeListener { _, checked -> onChange(checked) }
        }

    private fun toast(message: String) =
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
