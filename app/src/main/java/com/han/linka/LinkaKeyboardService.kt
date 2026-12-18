package com.han.linka

import android.Manifest
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.SoundEffectConstants
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.BreakIterator

/**
 * Linka (လင်္ကာ) input method.
 *
 * UI is built with classic Views (no Compose): inside an IME window that is
 * the most reliable option and avoids lifecycle-owner plumbing. Panels
 * (keyboard / clipboard / emoji / AI) swap inside one container so the
 * keyboard height never jumps.
 */
class LinkaKeyboardService : InputMethodService() {

    private enum class Panel { KEYBOARD, CLIPBOARD, EMOJI, AI }
    private enum class Shift { OFF, ONCE, CAPS }

    private lateinit var prefs: Prefs
    private lateinit var clipboardStore: ClipboardStore
    private lateinit var recentWords: RecentWords
    private lateinit var palette: Palette

    private var root: LinearLayout? = null
    private var suggestionBar: LinearLayout? = null
    private var contentFrame: FrameLayout? = null

    private var panel = Panel.KEYBOARD
    private var language = "en" // "en" or "my"
    private var symbolsLayer = false
    private var shift = Shift.OFF
    private var lastShiftTap = 0L
    private var emojiCategory = 0

    private val handler = Handler(Looper.getMainLooper())
    private var backspaceRepeating = false
    private var swipeConsumed = false

    private var speechRecognizer: SpeechRecognizer? = null
    private var listening = false

    private var aiStatus = ""
    private var aiResult: String? = null
    private var aiSourceText = ""
    private var aiHadSelection = false

    private val clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
        captureClipboard()
    }

    // ------------------------------------------------------------- lifecycle
    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        clipboardStore = ClipboardStore(this)
        recentWords = RecentWords(this)
        language = prefs.language
        val cm = getSystemService(ClipboardManager::class.java)
        cm?.addPrimaryClipChangedListener(clipboardListener)
    }

    override fun onDestroy() {
        getSystemService(ClipboardManager::class.java)
            ?.removePrimaryClipChangedListener(clipboardListener)
        speechRecognizer?.destroy()
        speechRecognizer = null
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onCreateInputView(): View {
        palette = Palette.of(prefs, this)
        val view = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            setPadding(dp(4), dp(2), dp(4), dp(6))
        }
        root = view
        buildInto(view)
        return view
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        language = prefs.language
        panel = Panel.KEYBOARD
        symbolsLayer = false
        shift = Shift.OFF
        captureClipboard()
        refresh()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        stopBackspaceRepeat()
        if (listening) speechRecognizer?.cancel()
        listening = false
        super.onFinishInputView(finishingInput)
    }

    /** Rebuilds toolbar + current panel (theme/prefs may have changed). */
    private fun refresh() {
        val view = root ?: return
        palette = Palette.of(prefs, this)
        view.setBackgroundColor(palette.background)
        view.removeAllViews()
        buildInto(view)
    }

    private fun buildInto(view: LinearLayout) {
        view.addView(buildToolbar())
        val frame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(panelHeightDp())
            )
        }
        contentFrame = frame
        view.addView(frame)
        showPanel(panel)
        updateSuggestions()
    }

    private fun panelHeightDp(): Int =
        (prefs.keyHeightDp * if (prefs.numberRow) 5.25f else 4.35f).toInt()

    // --------------------------------------------------------------- toolbar
    private fun buildToolbar(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46)
            )
        }
        row.addView(toolbarButton("📋", "Clipboard") { togglePanel(Panel.CLIPBOARD) })
        row.addView(toolbarButton("😀", "Emoji") { togglePanel(Panel.EMOJI) })
        row.addView(toolbarButton("✨", "AI") { togglePanel(Panel.AI) })
        row.addView(toolbarButton("🎤", "Voice input") { startVoice() })

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        suggestionBar = bar
        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            addView(bar)
        }
        row.addView(scroll)
        row.addView(toolbarButton("⚙", "Settings") { openSettings() })
        return row
    }

    private fun toolbarButton(label: String, desc: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            contentDescription = desc
            textSize = 17f
            gravity = Gravity.CENTER
            background = keyBackground(palette.background)
            layoutParams = LinearLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.MATCH_PARENT)
            setOnClickListener { feedback(); onClick() }
        }

    private fun togglePanel(target: Panel) {
        panel = if (panel == target) Panel.KEYBOARD else target
        showPanel(panel)
    }

    private fun showPanel(target: Panel) {
        panel = target
        val frame = contentFrame ?: return
        frame.removeAllViews()
        frame.addView(
            when (target) {
                Panel.KEYBOARD -> buildKeyboard()
                Panel.CLIPBOARD -> buildClipboardPanel()
                Panel.EMOJI -> buildEmojiPanel()
                Panel.AI -> buildAiPanel()
            }
        )
    }

    private fun openSettings() {
        startActivity(
            Intent(this, SettingsActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    // -------------------------------------------------------------- keyboard
    private fun currentRows(): List<List<KeyDef>> = when {
        symbolsLayer -> Layouts.symbols()
        language == "my" -> Layouts.myanmar(shift != Shift.OFF, prefs.numberRow)
        else -> Layouts.english(shift != Shift.OFF, prefs.numberRow)
    }

    private fun buildKeyboard(): View {
        val rows = currentRows()
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val rowHeight = (panelHeightDp() / rows.size).coerceAtLeast(38)
        for (rowKeys in rows) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(rowHeight)
                )
            }
            // Gboard insets the 9-key home row by half a key on each side.
            val inset = rowKeys.size == 9
            if (inset) row.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, 1, 0.5f)
            })
            for (key in rowKeys) row.addView(buildKey(key))
            if (inset) row.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, 1, 0.5f)
            })
            container.addView(row)
        }
        return container
    }

    private fun buildKey(key: KeyDef): TextView {
        val isSpecial = key.type != KeyType.CHAR
        val label = when {
            key.type == KeyType.SPACE -> if (language == "my") "မြန်မာ" else "English"
            key.type == KeyType.SHIFT && shift == Shift.CAPS -> "⇪"
            else -> key.label
        }
        return TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = when {
                key.type == KeyType.SPACE -> 13f
                label.length > 2 -> 14f
                else -> 18f
            }
            setTextColor(
                if (key.type == KeyType.ENTER) palette.onAccent else palette.keyText
            )
            val baseColor = when {
                key.type == KeyType.ENTER -> palette.accent
                key.type == KeyType.SHIFT && shift != Shift.OFF -> palette.accent
                isSpecial -> palette.specialKeyBackground
                else -> palette.keyBackground
            }
            background = keyBackground(baseColor)
            elevation = dp(1).toFloat()
            if (key.type == KeyType.SHIFT && shift != Shift.OFF) {
                setTextColor(palette.onAccent)
            }
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, key.weight
            ).apply { setMargins(dp(2), dp(3), dp(2), dp(3)) }

            var downX = 0f
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        swipeConsumed = false
                    }
                    MotionEvent.ACTION_UP -> {
                        stopBackspaceRepeat()
                        // Swipe left on backspace deletes the whole word.
                        if (key.type == KeyType.BACKSPACE && event.x - downX < -dp(40)) {
                            swipeConsumed = true
                            feedback()
                            deleteWord()
                        }
                    }
                    MotionEvent.ACTION_CANCEL -> stopBackspaceRepeat()
                }
                false // let click / long-click still fire
            }
            setOnClickListener {
                if (swipeConsumed) {
                    swipeConsumed = false
                } else {
                    onKey(key)
                }
            }
            setOnLongClickListener {
                when (key.type) {
                    KeyType.BACKSPACE -> {
                        startBackspaceRepeat()
                        true
                    }
                    KeyType.SPACE -> {
                        switchLanguage()
                        true
                    }
                    KeyType.ENTER -> {
                        commit("\n")
                        true
                    }
                    KeyType.CHAR -> {
                        val alts = alternatesFor(key)
                        if (alts.isEmpty()) false else {
                            feedback()
                            showAlternates(this, alts)
                            true
                        }
                    }
                    else -> false
                }
            }
        }
    }

    private fun alternatesFor(key: KeyDef): List<String> {
        val base = key.output.lowercase()
        val alts = Layouts.alternates[base] ?: return emptyList()
        return if (key.output.firstOrNull()?.isUpperCase() == true) {
            alts.map { it.uppercase() }
        } else alts
    }

    private fun showAlternates(anchor: View, alternates: List<String>) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(palette.keyBackground)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        val popup = PopupWindow(
            row,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        )
        popup.elevation = dp(8).toFloat()
        for (alt in alternates) {
            row.addView(TextView(this).apply {
                text = alt
                textSize = 20f
                gravity = Gravity.CENTER
                setTextColor(palette.keyText)
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(52))
                setOnClickListener {
                    feedback()
                    commit(alt)
                    afterCharCommitted()
                    popup.dismiss()
                }
            })
        }
        popup.showAsDropDown(anchor, 0, -(anchor.height + dp(64)))
    }

    private fun onKey(key: KeyDef) {
        feedback()
        when (key.type) {
            KeyType.CHAR -> {
                commit(key.output)
                afterCharCommitted()
            }
            KeyType.SPACE -> {
                learnCurrentWord()
                commit(" ")
                updateSuggestionsSoon()
            }
            KeyType.ENTER -> {
                learnCurrentWord()
                val action = currentInputEditorInfo?.imeOptions
                    ?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
                val sent = action != EditorInfo.IME_ACTION_NONE &&
                    action != EditorInfo.IME_ACTION_UNSPECIFIED &&
                    sendDefaultEditorAction(true)
                if (!sent) commit("\n")
                updateSuggestionsSoon()
            }
            KeyType.BACKSPACE -> deleteOne()
            KeyType.SHIFT -> {
                val now = System.currentTimeMillis()
                shift = when {
                    shift == Shift.CAPS -> Shift.OFF
                    shift == Shift.ONCE && now - lastShiftTap < 350 -> Shift.CAPS
                    shift == Shift.ONCE -> Shift.OFF
                    else -> Shift.ONCE
                }
                lastShiftTap = now
                showPanel(Panel.KEYBOARD)
            }
            KeyType.SWITCH_LANG -> switchLanguage()
            KeyType.SYMBOLS -> {
                symbolsLayer = true
                showPanel(Panel.KEYBOARD)
            }
            KeyType.LETTERS -> {
                symbolsLayer = false
                showPanel(Panel.KEYBOARD)
            }
            KeyType.EMOJI -> showPanel(Panel.EMOJI)
        }
    }

    private fun afterCharCommitted() {
        if (shift == Shift.ONCE) {
            shift = Shift.OFF
            showPanel(Panel.KEYBOARD)
        }
        updateSuggestionsSoon()
    }

    private fun switchLanguage() {
        language = if (language == "my") "en" else "my"
        prefs.language = language
        symbolsLayer = false
        shift = Shift.OFF
        showPanel(Panel.KEYBOARD)
        updateSuggestions()
    }

    // ------------------------------------------------------------ text input
    private fun commit(text: String) {
        currentInputConnection?.commitText(text, 1)
    }

    private fun deleteOne() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            val before = ic.getTextBeforeCursor(16, 0)?.toString() ?: return
            if (before.isEmpty()) return
            // Delete one grapheme cluster so Myanmar combining signs and
            // emoji are removed cleanly instead of leaving broken pieces.
            val it = BreakIterator.getCharacterInstance()
            it.setText(before)
            val end = it.last()
            val start = it.previous()
            val count = if (start == BreakIterator.DONE) 1 else end - start
            ic.deleteSurroundingText(count.coerceAtLeast(1), 0)
        }
        updateSuggestionsSoon()
    }

    private fun deleteWord() {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(64, 0)?.toString() ?: return
        if (before.isEmpty()) return
        var i = before.length
        while (i > 0 && before[i - 1].isWhitespace()) i--
        while (i > 0 && !before[i - 1].isWhitespace()) i--
        val count = before.length - i
        if (count > 0) ic.deleteSurroundingText(count, 0)
        updateSuggestionsSoon()
    }

    private val backspaceRunnable = object : Runnable {
        override fun run() {
            if (!backspaceRepeating) return
            deleteOne()
            handler.postDelayed(this, 60)
        }
    }

    private fun startBackspaceRepeat() {
        if (backspaceRepeating) return
        backspaceRepeating = true
        feedback()
        handler.postDelayed(backspaceRunnable, 120)
    }

    private fun stopBackspaceRepeat() {
        backspaceRepeating = false
        handler.removeCallbacks(backspaceRunnable)
    }

    // ------------------------------------------------------------ suggestions
    private fun currentWord(): String {
        val before = currentInputConnection
            ?.getTextBeforeCursor(64, 0)?.toString() ?: return ""
        return if (language == "my") {
            val token = before.split(Regex("\\s+")).lastOrNull() ?: ""
            if (token.any { it.code in 0x1000..0x109F }) token else ""
        } else {
            Regex("[A-Za-z']+$").find(before)?.value ?: ""
        }
    }

    private fun learnCurrentWord() {
        val word = currentWord()
        if (word.length >= 2) recentWords.learn(word)
    }

    private fun updateSuggestionsSoon() {
        handler.post { updateSuggestions() }
    }

    private fun updateSuggestions() {
        val bar = suggestionBar ?: return
        bar.removeAllViews()
        val prefix = currentWord()
        val suggestions = if (language == "my") {
            recentWords.all()
                .filter { prefix.isEmpty() || (it.startsWith(prefix) && it != prefix) }
                .take(6)
        } else {
            Dictionary.suggest(prefix, recentWords.all())
        }
        if (suggestions.isEmpty()) {
            bar.addView(TextView(this).apply {
                text = "Linka လင်္ကာ"
                textSize = 13f
                setTextColor(palette.mutedText)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), 0, dp(8), 0)
            })
            return
        }
        for ((index, suggestion) in suggestions.withIndex()) {
            if (index > 0) bar.addView(View(this).apply {
                setBackgroundColor(palette.specialKeyBackground)
                layoutParams = LinearLayout.LayoutParams(dp(1), dp(24)).apply {
                    gravity = Gravity.CENTER_VERTICAL
                }
            })
            bar.addView(TextView(this).apply {
                text = suggestion
                textSize = 15f
                setTextColor(palette.keyText)
                gravity = Gravity.CENTER
                setPadding(dp(12), 0, dp(12), 0)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(46)
                )
                setOnClickListener {
                    feedback()
                    insertSuggestion(suggestion)
                }
            })
        }
    }

    private fun insertSuggestion(suggestion: String) {
        val ic = currentInputConnection ?: return
        val prefix = currentWord()
        if (prefix.isNotEmpty()) ic.deleteSurroundingText(prefix.length, 0)
        ic.commitText("$suggestion ", 1)
        recentWords.learn(suggestion)
        updateSuggestionsSoon()
    }

    // -------------------------------------------------------------- clipboard
    private fun captureClipboard() {
        try {
            val cm = getSystemService(ClipboardManager::class.java) ?: return
            val clip = cm.primaryClip ?: return
            if (clip.itemCount == 0) return
            // Respect the sensitive-content flag (password managers set it).
            if (Build.VERSION.SDK_INT >= 33) {
                val sensitive = clip.description.extras
                    ?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) == true
                if (sensitive) return
            }
            val text = clip.getItemAt(0).coerceToText(this)?.toString() ?: return
            clipboardStore.add(text)
        } catch (e: Exception) {
            // Clipboard access is restricted when the IME is not active; ignore.
        }
    }

    private fun panelHeader(title: String, actionLabel: String?, onAction: () -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44)
            )
        }
        row.addView(TextView(this).apply {
            text = title
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(palette.keyText)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(8), 0, 0, 0)
        })
        if (actionLabel != null) {
            row.addView(smallButton(actionLabel, onAction))
        }
        row.addView(smallButton("✕") { showPanel(Panel.KEYBOARD) })
        return row
    }

    private fun smallButton(label: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(palette.accent)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener { feedback(); onClick() }
        }

    private fun buildClipboardPanel(): View {
        captureClipboard()
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(panelHeader("📋 Clipboard", "Clear") {
            clipboardStore.clearUnpinned()
            showPanel(Panel.CLIPBOARD)
        })
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val entries = clipboardStore.all()
        if (entries.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "Copied text will appear here. Tap an entry to paste it."
                textSize = 14f
                setTextColor(palette.mutedText)
                setPadding(dp(12), dp(16), dp(12), dp(16))
            })
        }
        for (entry in entries) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(palette.keyBackground)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(dp(4), dp(3), dp(4), dp(3)) }
                setPadding(dp(10), dp(8), dp(4), dp(8))
            }
            row.addView(TextView(this).apply {
                text = entry.text
                textSize = 14f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(palette.keyText)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    feedback()
                    commit(entry.text)
                    showPanel(Panel.KEYBOARD)
                }
            })
            row.addView(smallButton(if (entry.pinned) "📌" else "📍") {
                clipboardStore.togglePin(entry.text)
                showPanel(Panel.CLIPBOARD)
            })
            row.addView(smallButton("✕") {
                clipboardStore.remove(entry.text)
                showPanel(Panel.CLIPBOARD)
            })
            list.addView(row)
        }
        container.addView(ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            addView(list)
        })
        return container
    }

    // ------------------------------------------------------------------ emoji
    private fun buildEmojiPanel(): View {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        EmojiData.categories.forEachIndexed { index, (icon, _) ->
            tabs.addView(TextView(this).apply {
                text = icon
                textSize = 20f
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(44))
                background = rounded(
                    if (index == emojiCategory) palette.specialKeyBackground
                    else palette.background
                )
                setOnClickListener {
                    feedback()
                    emojiCategory = index
                    showPanel(Panel.EMOJI)
                }
            })
        }
        tabs.addView(smallButton("✕") { showPanel(Panel.KEYBOARD) })
        container.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabs)
        })

        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val emojis = EmojiData.categories[emojiCategory].second
        var i = 0
        while (i < emojis.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (j in 0 until 8) {
                val emoji = emojis.getOrNull(i + j)
                row.addView(TextView(this).apply {
                    text = emoji ?: ""
                    textSize = 24f
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(0, dp(52), 1f)
                    if (emoji != null) {
                        setOnClickListener {
                            feedback()
                            commit(emoji)
                        }
                    }
                })
            }
            grid.addView(row)
            i += 8
        }
        container.addView(ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            addView(grid)
        })
        return container
    }

    // --------------------------------------------------------------------- AI
    private fun buildAiPanel(): View {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(panelHeader("✨ AI (Gemini)", "Settings") { openSettings() })

        val actions = listOf(
            "rewrite" to "Rewrite",
            "grammar" to "Fix grammar",
            "translate" to "EN ⇄ မြန်မာ",
            "formal" to "Formal",
            "shorten" to "Shorten"
        )
        val actionRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((action, label) in actions) {
            actionRow.addView(TextView(this).apply {
                text = label
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(palette.onAccent)
                background = rounded(palette.accent)
                layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f)
                    .apply { setMargins(dp(3), dp(2), dp(3), dp(2)) }
                setOnClickListener { feedback(); runAi(action) }
            })
        }
        container.addView(actionRow)

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val statusText = when {
            prefs.geminiApiKey.isBlank() ->
                "Add your Gemini API key in Settings to use AI actions. " +
                    "Select text (or just type) then tap an action above."
            aiStatus.isNotEmpty() -> aiStatus
            else -> "Select text (or just type), then tap an action above."
        }
        body.addView(TextView(this).apply {
            text = statusText
            textSize = 13f
            setTextColor(palette.mutedText)
            setPadding(dp(10), dp(8), dp(10), dp(4))
        })
        aiResult?.let { result ->
            body.addView(TextView(this).apply {
                text = result
                textSize = 15f
                setTextColor(palette.keyText)
                background = rounded(palette.keyBackground)
                setPadding(dp(10), dp(8), dp(10), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(dp(6), dp(4), dp(6), dp(4)) }
            })
            val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            buttons.addView(smallButton("Insert") {
                commit(result)
                aiResult = null
                showPanel(Panel.KEYBOARD)
            })
            buttons.addView(smallButton("Replace original") {
                replaceWithAiResult(result)
            })
            buttons.addView(smallButton("Discard") {
                aiResult = null
                aiStatus = ""
                showPanel(Panel.AI)
            })
            body.addView(buttons)
        }
        container.addView(ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            addView(body)
        })
        return container
    }

    private fun runAi(action: String) {
        val ic = currentInputConnection
        val selected = ic?.getSelectedText(0)?.toString()
        aiHadSelection = !selected.isNullOrEmpty()
        aiSourceText = (selected
            ?: ic?.getTextBeforeCursor(1000, 0)?.toString()
            ?: "").trim()
        if (aiSourceText.isEmpty()) {
            aiStatus = "Type or select some text first."
            showPanel(Panel.AI)
            return
        }
        if (prefs.geminiApiKey.isBlank()) {
            aiStatus = "No API key yet — tap Settings above and paste your Gemini key."
            showPanel(Panel.AI)
            return
        }
        aiStatus = "Thinking…"
        aiResult = null
        showPanel(Panel.AI)
        val apiKey = prefs.geminiApiKey
        val model = prefs.geminiModel
        val prompt = AiClient.promptFor(action, aiSourceText)
        Thread {
            val result = AiClient.generate(apiKey, model, prompt)
            handler.post {
                when (result) {
                    is AiClient.Result.Ok -> {
                        aiResult = result.text
                        aiStatus = "Done — insert or replace:"
                    }
                    is AiClient.Result.Error -> {
                        aiResult = null
                        aiStatus = result.message
                    }
                }
                if (panel == Panel.AI) showPanel(Panel.AI)
            }
        }.start()
    }

    private fun replaceWithAiResult(result: String) {
        val ic = currentInputConnection ?: return
        if (!aiHadSelection && aiSourceText.isNotEmpty()) {
            // Best effort: remove the text we sent (it may have been edited
            // since; the user can undo in most editors).
            ic.deleteSurroundingText(aiSourceText.length, 0)
        }
        // If there was a selection, commitText replaces it directly.
        ic.commitText(result, 1)
        aiResult = null
        aiStatus = ""
        showPanel(Panel.KEYBOARD)
        updateSuggestionsSoon()
    }

    // ------------------------------------------------------------------ voice
    private fun startVoice() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Toast.makeText(
                this,
                "Microphone permission needed — grant it in Linka settings",
                Toast.LENGTH_LONG
            ).show()
            openSettings()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "Voice recognition is not available", Toast.LENGTH_SHORT)
                .show()
            return
        }
        if (listening) {
            speechRecognizer?.stopListening()
            return
        }
        val recognizer = speechRecognizer ?: SpeechRecognizer
            .createSpeechRecognizer(this).also {
                it.setRecognitionListener(recognitionListener)
                speechRecognizer = it
            }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE,
                if (language == "my") "my-MM" else "en-US"
            )
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        listening = true
        Toast.makeText(this, "🎤 Listening…", Toast.LENGTH_SHORT).show()
        recognizer.startListening(intent)
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onResults(results: Bundle?) {
            listening = false
            val text = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
            if (!text.isNullOrBlank()) {
                commit("$text ")
                updateSuggestionsSoon()
            }
        }

        override fun onError(error: Int) {
            listening = false
            if (error != SpeechRecognizer.ERROR_NO_MATCH &&
                error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT
            ) {
                Toast.makeText(
                    this@LinkaKeyboardService,
                    "Voice input error ($error)",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() { listening = false }
        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    // ---------------------------------------------------------------- helpers
    private fun feedback() {
        if (prefs.vibration) {
            try {
                getSystemService(Vibrator::class.java)?.vibrate(
                    VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } catch (e: Exception) {
                // Vibration is best-effort.
            }
        }
        if (prefs.sound) {
            root?.playSoundEffect(SoundEffectConstants.CLICK)
        }
    }

    private fun rounded(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(7).toFloat()
        setColor(color)
    }

    /** Gboard-style key: soft shadow, darker while pressed. */
    private fun keyBackground(color: Int): StateListDrawable {
        val pressed = Color.rgb(
            (Color.red(color) * 0.82f).toInt(),
            (Color.green(color) * 0.82f).toInt(),
            (Color.blue(color) * 0.82f).toInt()
        )
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), rounded(pressed))
            addState(intArrayOf(), rounded(color))
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
