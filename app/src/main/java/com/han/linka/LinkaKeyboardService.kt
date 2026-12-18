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
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.KeyEvent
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
import java.util.Locale

/**
 * Linka (လင်္ကာ) input method.
 *
 * UI is built with classic Views (no Compose): inside an IME window that is
 * the most reliable option and avoids lifecycle-owner plumbing. Panels
 * (keyboard / clipboard / emoji / AI) swap inside one container so the
 * keyboard height never jumps.
 */
class LinkaKeyboardService : InputMethodService() {

    private enum class Panel { KEYBOARD, CLIPBOARD, EMOJI, AI, SAVED, EDIT, READ }
    private enum class Shift { OFF, ONCE, CAPS }

    private lateinit var prefs: Prefs
    private lateinit var clipboardStore: ClipboardStore
    private lateinit var recentWords: RecentWords
    private lateinit var savedStore: SavedTextStore
    private lateinit var palette: Palette

    private var root: LinearLayout? = null
    private var suggestionBar: LinearLayout? = null
    private var contentFrame: FrameLayout? = null

    private var panel = Panel.KEYBOARD
    private var toolbarExpanded = false
    private var language = "en" // "en" or "my"
    private var symbolsLayer = false
    private var shift = Shift.OFF
    private var lastShiftTap = 0L
    private var emojiCategory = 0
    private var numpadLayer = false
    private var numpadMyanmar = false
    private var quickPasteText: String? = null
    private var quickPasteAt = 0L
    private var undoInsert: String? = null
    private var selecting = false
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsSpeed = 1.0f
    private var readText = "" 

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
        savedStore = SavedTextStore(this)
        language = prefs.language
        val cm = getSystemService(ClipboardManager::class.java)
        cm?.addPrimaryClipChangedListener(clipboardListener)
    }

    override fun onDestroy() {
        getSystemService(ClipboardManager::class.java)
            ?.removePrimaryClipChangedListener(clipboardListener)
        tts?.stop(); tts?.shutdown(); tts = null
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
            setPadding(dp(5), dp(3), dp(5), dp(7))
        }
        root = view
        buildInto(view)
        return view
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        language = prefs.language
        panel = Panel.KEYBOARD
        toolbarExpanded = false
        symbolsLayer = false
        numpadLayer = false
        selecting = false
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
        // Myanmar is 4 letter rows + bottom row; English gains its 5th
        // row only with the number-row setting.
        (prefs.keyHeightDp * if (prefs.numberRow || language == "my") 5.25f else 4.35f).toInt()

    // --------------------------------------------------------------- toolbar
    /**
     * Gboard-style toolbar: only the everyday tools stay visible
     * (Clipboard / Edit / AI / Voice) so the suggestion strip — and the
     * Quick Paste chip inside it — always has room and never clips.
     * Everything else (Saved, Emoji, Read aloud, Settings, Hide) lives
     * behind the ⋯ button in a labeled expanded row, shown only while
     * expanded so keyboard height is unchanged the rest of the time.
     */
    private fun buildToolbar(): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)
            )
        }
        row.addView(toolbarButton(Icon.CLIPBOARD, "Clipboard", Panel.CLIPBOARD))
        row.addView(toolbarButton(Icon.EDIT, "Text editing", Panel.EDIT))
        row.addView(toolbarButton(Icon.SPARKLE, "AI", Panel.AI))
        row.addView(toolbarButton(Icon.MIC, "Voice input", null) { startVoice() })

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
        row.addView(moreButton())
        container.addView(row)
        if (toolbarExpanded) container.addView(buildExpandedToolbar())
        return container
    }

    /** Panels reachable only from the expanded row. */
    private fun overflowPanelActive(): Boolean =
        panel == Panel.SAVED || panel == Panel.EMOJI || panel == Panel.READ

    private fun moreButton(): View {
        // Highlighted while expanded, and also when the open panel is one
        // that lives in the overflow row, so the active state is never lost.
        val active = toolbarExpanded || overflowPanelActive()
        return IconView(
            this, Icon.MORE,
            if (active) palette.onAccentContainer else palette.mutedText
        ).apply {
            contentDescription = if (toolbarExpanded) "Fewer tools" else "More tools"
            background = if (active) rounded(palette.accentContainer, 12)
                else keyBackground(palette.background, 12)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply {
                setMargins(dp(2), dp(3), dp(2), dp(3))
            }
            setOnClickListener {
                feedback()
                toolbarExpanded = !toolbarExpanded
                refreshToolbar()
            }
        }
    }

    /** Second row with the overflow tools, labeled so nothing is a mystery icon. */
    private fun buildExpandedToolbar(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46)
            )
            setPadding(dp(2), 0, dp(2), dp(4))
        }
        row.addView(expandedTool(Icon.BOOKMARK, "Saved", Panel.SAVED))
        row.addView(expandedTool(Icon.EMOJI, "Emoji", Panel.EMOJI))
        row.addView(expandedTool(Icon.SPEAKER, "Read", Panel.READ) { openReadPanel() })
        row.addView(expandedTool(Icon.GEAR, "Settings", null) { openSettings() })
        row.addView(expandedTool(Icon.CHEVRON_DOWN, "Hide", null) { requestHideSelf(0) })
        return row
    }

    private fun expandedTool(
        icon: Icon, label: String, target: Panel?, onClick: (() -> Unit)? = null
    ): View {
        val active = target != null && panel == target
        val tint = if (active) palette.onAccentContainer else palette.mutedText
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            contentDescription = label
            background = if (active) rounded(palette.accentContainer, 12)
                else keyBackground(palette.specialKeyBackground, 12)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply {
                setMargins(dp(2), dp(2), dp(2), dp(2))
            }
            addView(IconView(this@LinkaKeyboardService, icon, tint, 20f).apply {
                layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
            })
            addView(TextView(this@LinkaKeyboardService).apply {
                text = label
                textSize = 12.5f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(if (active) palette.onAccentContainer else palette.keyText)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(3), 0, dp(2), 0)
            })
            setOnClickListener {
                feedback()
                // Picking a tool collapses the row again, giving the
                // height back to the keyboard/panel.
                toolbarExpanded = false
                if (onClick != null) onClick()
                else if (target != null) togglePanel(target)
                refreshToolbar()
            }
        }
    }

    private fun toolbarButton(
        icon: Icon, desc: String, target: Panel?, onClick: (() -> Unit)? = null
    ): View {
        val active = target != null && panel == target
        return IconView(
            this, icon,
            if (active) palette.onAccentContainer else palette.mutedText
        ).apply {
            contentDescription = desc
            background = if (active) rounded(palette.accentContainer, 12)
                else keyBackground(palette.background, 12)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply {
                setMargins(dp(2), dp(3), dp(2), dp(3))
            }
            setOnClickListener {
                feedback()
                toolbarExpanded = false
                if (onClick != null) onClick()
                else if (target != null) togglePanel(target)
                refreshToolbar()
            }
        }
    }

    /** Rebuilds just the toolbar row so active-panel highlighting updates. */
    private fun refreshToolbar() {
        val view = root ?: return
        if (view.childCount == 0) return
        view.removeViewAt(0)
        view.addView(buildToolbar(), 0)
        updateSuggestions()
    }

    /** Small round icon button used inside panels. */
    private fun iconButton(
        icon: Icon, desc: String, tint: Int = palette.mutedText, onClick: () -> Unit
    ): View = IconView(this, icon, tint).apply {
        contentDescription = desc
        background = keyBackground(palette.background, 10)
        layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
        setOnClickListener { feedback(); onClick() }
    }

    private fun togglePanel(target: Panel) {
        panel = if (panel == target) Panel.KEYBOARD else target
        showPanel(panel)
    }

    private fun showPanel(target: Panel) {
        val changed = panel != target
        panel = target
        if (changed && root != null && contentFrame != null) refreshToolbar()
        val frame = contentFrame ?: return
        frame.removeAllViews()
        frame.addView(
            when (target) {
                Panel.KEYBOARD -> buildKeyboard()
                Panel.CLIPBOARD -> buildClipboardPanel()
                Panel.EMOJI -> buildEmojiPanel()
                Panel.AI -> buildAiPanel()
                Panel.SAVED -> buildSavedPanel()
                Panel.EDIT -> buildEditPanel()
                Panel.READ -> buildReadPanel()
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
        numpadLayer -> Layouts.numpad(numpadMyanmar)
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

    /**
     * Myanmar vowel/medial signs are combining marks: shown alone, Android
     * renders them on a dotted circle (◌ေ) which looks broken on a key.
     * Prefixing a no-break space gives the mark a base to attach to, so the
     * key shows just the sign, Gboard-style. Output text is unaffected.
     */
    private fun displayLabel(label: String): String {
        if (label.length != 1) return label
        val type = Character.getType(label[0])
        return if (type == Character.NON_SPACING_MARK.toInt() ||
            type == Character.COMBINING_SPACING_MARK.toInt()
        ) "\u00A0" + label else label
    }

    private fun buildKey(key: KeyDef): View {
        val isSpecial = key.type != KeyType.CHAR
        val label = when {
            key.type == KeyType.SPACE -> if (language == "my") "မြန်မာ" else "English"
            else -> key.label
        }
        val baseColor = when {
            key.type == KeyType.ENTER -> palette.accent
            key.type == KeyType.SHIFT && shift == Shift.CAPS -> palette.accent
            key.type == KeyType.SHIFT && shift == Shift.ONCE -> palette.accentContainer
            isSpecial -> palette.specialKeyBackground
            else -> palette.keyBackground
        }
        val fgColor = when {
            key.type == KeyType.ENTER -> palette.onAccent
            key.type == KeyType.SHIFT && shift == Shift.CAPS -> palette.onAccent
            key.type == KeyType.SHIFT && shift == Shift.ONCE -> palette.onAccentContainer
            else -> palette.keyText
        }
        val params = LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.MATCH_PARENT, key.weight
        ).apply { setMargins(dp(2), dp(3), dp(2), dp(3)) }

        // Gboard-style drawn icons for the function keys, text for the rest.
        val icon = when (key.type) {
            KeyType.SHIFT -> Icon.SHIFT
            KeyType.BACKSPACE -> Icon.BACKSPACE
            KeyType.SWITCH_LANG -> Icon.GLOBE
            KeyType.ENTER -> Icon.ENTER
            else -> null
        }
        val view: View = if (icon != null) {
            IconView(
                this, icon, fgColor,
                iconSizeDp = if (key.type == KeyType.BACKSPACE) 26f else 24f
            ).apply {
                contentDescription = when (key.type) {
                    KeyType.SHIFT -> if (shift == Shift.CAPS) "Caps lock on" else "Shift"
                    KeyType.BACKSPACE -> "Backspace"
                    KeyType.SWITCH_LANG -> "Switch language"
                    else -> "Enter"
                }
            }
        } else {
            TextView(this).apply {
                text = displayLabel(label)
                gravity = Gravity.CENTER
                val labelScale = (if (language == "my") prefs.labelSizeMy
                    else prefs.labelSizeEn) / 100f
                textSize = when {
                    key.type == KeyType.SPACE -> 12.5f
                    label.length > 2 -> 14f * labelScale
                    else -> 18f * labelScale
                }
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                if (key.type == KeyType.SPACE) letterSpacing = 0.04f
                setTextColor(fgColor)
            }
        }
        view.background = keyBackground(baseColor, 8)
        view.elevation = dp(1).toFloat()
        view.layoutParams = params
        val secondary = key.secondary
        if (secondary == null || icon != null) {
            attachKeyHandlers(view, key)
            return view
        }
        // Secondary hint, small at the key's top-right like Gboard;
        // long-press inserts it (see alternatesFor).
        val frame = FrameLayout(this)
        view.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        )
        frame.addView(view)
        frame.addView(TextView(this).apply {
            text = secondary
            textSize = 10f
            setTextColor(palette.mutedText)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply { setMargins(0, dp(2), dp(5), 0) }
        })
        frame.layoutParams = params
        attachKeyHandlers(frame, key)
        return frame
    }

    private fun attachKeyHandlers(view: View, key: KeyDef) {
        var downX = 0f
        var spaceDragSteps = 0
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    spaceDragSteps = 0
                    swipeConsumed = false
                }
                MotionEvent.ACTION_MOVE -> {
                    // Hold Space and drag to move the cursor (MBoard-style).
                    if (key.type == KeyType.SPACE) {
                        val steps = ((event.x - downX) / dp(24)).toInt()
                        while (spaceDragSteps < steps) {
                            moveCursor(1); spaceDragSteps++; swipeConsumed = true
                        }
                        while (spaceDragSteps > steps) {
                            moveCursor(-1); spaceDragSteps--; swipeConsumed = true
                        }
                    }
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
        view.setOnClickListener {
            if (swipeConsumed) {
                swipeConsumed = false
            } else {
                onKey(key)
            }
        }
        view.setOnLongClickListener {
            when (key.type) {
                KeyType.BACKSPACE -> {
                    startBackspaceRepeat()
                    true
                }
                KeyType.SPACE -> {
                    switchLanguage()
                    true
                }
                KeyType.SYMBOLS -> {
                    // Hold ?123 for the number pad.
                    numpadLayer = true
                    symbolsLayer = false
                    showPanel(Panel.KEYBOARD)
                    true
                }
                KeyType.ENTER -> {
                    commit("\n")
                    true
                }
                KeyType.CHAR -> {
                    if (key.label == "," || key.label == "၊") {
                        // Hold comma for emoji.
                        showPanel(Panel.EMOJI)
                        return@setOnLongClickListener true
                    }
                    val alts = alternatesFor(key)
                    if (alts.isEmpty()) false else {
                        feedback()
                        showAlternates(view, alts)
                        true
                    }
                }
                else -> false
            }
        }
    }

    private fun alternatesFor(key: KeyDef): List<String> {
        val base = key.output.lowercase()
        val alts = Layouts.alternates[base] ?: emptyList()
        val cased = if (key.output.firstOrNull()?.isUpperCase() == true) {
            alts.map { it.uppercase() }
        } else alts
        // The key's secondary character leads the long-press popup.
        val secondary = key.secondary
        return if (secondary != null) {
            listOf(secondary) + cased.filter { it != secondary }
        } else cased
    }

    private fun showAlternates(anchor: View, alternates: List<String>) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(palette.keyBackground, 14, palette.outline)
            setPadding(dp(5), dp(5), dp(5), dp(5))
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
                text = displayLabel(alt)
                textSize = 20f
                gravity = Gravity.CENTER
                setTextColor(palette.keyText)
                background = keyBackground(palette.specialKeyBackground, 10)
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(52))
                    .apply { setMargins(dp(2), 0, dp(2), 0) }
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
                quickPasteText = null
                undoInsert = null
                commitChar(key.output)
                afterCharCommitted()
            }
            KeyType.NUMPAD -> {
                numpadLayer = true
                symbolsLayer = false
                showPanel(Panel.KEYBOARD)
            }
            KeyType.NUMPAD_LANG -> {
                numpadMyanmar = !numpadMyanmar
                showPanel(Panel.KEYBOARD)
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
                numpadLayer = false
                showPanel(Panel.KEYBOARD)
            }
            KeyType.LETTERS -> {
                symbolsLayer = false
                numpadLayer = false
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
        numpadLayer = false
        shift = Shift.OFF
        panel = Panel.KEYBOARD
        refresh()
    }

    // ------------------------------------------------------------ text input
    private fun commit(text: String) {
        currentInputConnection?.commitText(text, 1)
    }

    /**
     * Commits one key's text with two smart fixes:
     * - Myanmar visual order: typing ေ then a consonant becomes consonant+ေ
     *   (correct Unicode order), like MBoard/Gboard.
     * - English auto-capitalize at the start of a sentence.
     */
    private fun commitChar(output: String) {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(8, 0)?.toString() ?: ""
        val consonants = "ကခဂဃငစဆနဇဈဉဋဌဍဎဏတထဒဓနပဖဗဘမယရလဝသဟဠအ"
        if (output.length == 1 && output[0] in consonants && before.endsWith("ေ")) {
            val head = before.dropLast(1)
            if (head.isEmpty() || head.last().isWhitespace() || head.last() in "။၊.!?") {
                ic.deleteSurroundingText(1, 0)
                ic.commitText(output + "ေ", 1)
                return
            }
        }
        var text = output
        if (prefs.autoCapitalize && language == "en" && shift == Shift.OFF &&
            text.length == 1 && text[0].isLowerCase()
        ) {
            val sentenceStart = before.isEmpty() ||
                Regex("[.!?]\\s$").containsMatchIn(before) ||
                Regex("\\n\\s*$").containsMatchIn(before)
            if (sentenceStart) text = text.uppercase()
        }
        ic.commitText(text, 1)
    }

    /** Inserts text and offers one-tap Undo in the suggestion strip. */
    private fun insertWithUndo(text: String) {
        commit(text)
        undoInsert = text
        quickPasteText = null
        updateSuggestionsSoon()
    }

    private fun moveCursor(direction: Int) {
        val ic = currentInputConnection ?: return
        val code = if (direction > 0) KeyEvent.KEYCODE_DPAD_RIGHT
            else KeyEvent.KEYCODE_DPAD_LEFT
        val meta = if (selecting) KeyEvent.META_SHIFT_ON else 0
        ic.sendKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, 0, meta))
        ic.sendKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_UP, code, 0, meta))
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
        // Undo / Quick Paste / calculator chips come first.
        undoInsert?.let { inserted ->
            bar.addView(chip("Undo") {
                val ic = currentInputConnection
                val before = ic?.getTextBeforeCursor(inserted.length, 0)?.toString()
                if (before == inserted) ic.deleteSurroundingText(inserted.length, 0)
                undoInsert = null
                updateSuggestions()
            })
            return
        }
        val quick = quickPasteText
        if (quick != null && prefs.quickPaste &&
            System.currentTimeMillis() - quickPasteAt < 60_000
        ) {
            bar.addView(chip("Paste: " + quick.replace("\n", " ").trim().take(18)) {
                insertWithUndo(quick)
            })
        }
        val beforeText = currentInputConnection
            ?.getTextBeforeCursor(64, 0)?.toString() ?: ""
        Calculator.detect(beforeText)?.let { hit ->
            bar.addView(chip("= ${hit.result}") {
                val ic = currentInputConnection
                val tail = ic?.getTextBeforeCursor(64, 0)?.toString() ?: ""
                if (tail.trimEnd().endsWith("=")) {
                    commit(" ${hit.result}")
                } else {
                    commit(" = ${hit.result}")
                }
                updateSuggestionsSoon()
            })
        }
        val prefix = currentWord()
        val suggestions = if (language == "my") {
            Dictionary.suggestMyanmar(prefix, recentWords.all())
        } else {
            Dictionary.suggest(prefix, recentWords.all())
        }
        if (suggestions.isEmpty() && bar.childCount == 0) {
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
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(palette.keyText)
                gravity = Gravity.CENTER
                isSingleLine = true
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

    private fun chip(label: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 13.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(palette.onAccentContainer)
            background = rounded(palette.accentContainer, 16)
            gravity = Gravity.CENTER
            // Never let a long paste preview run off the strip: one line,
            // capped width, ellipsized (the full text still pastes).
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(176)
            setPadding(dp(12), 0, dp(12), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)
            ).apply { setMargins(dp(3), dp(6), dp(3), dp(6)) }
            setOnClickListener { feedback(); onClick() }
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
            val isNew = clipboardStore.all().firstOrNull()?.text != text.trim()
            clipboardStore.add(text)
            if (isNew && prefs.quickPaste && text.isNotBlank()) {
                quickPasteText = text
                quickPasteAt = System.currentTimeMillis()
                updateSuggestionsSoon()
            }
        } catch (e: Exception) {
            // Clipboard access is restricted when the IME is not active; ignore.
        }
    }

    private fun panelHeader(
        title: String, icon: Icon?, actionLabel: String?, onAction: () -> Unit
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46)
            )
        }
        if (icon != null) {
            row.addView(IconView(this, icon, palette.accent).apply {
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(38))
            })
        }
        row.addView(TextView(this).apply {
            text = title
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(palette.keyText)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(2), 0, 0, 0)
        })
        if (actionLabel != null) {
            row.addView(smallButton(actionLabel, onAction))
        }
        row.addView(iconButton(Icon.CLOSE, "Close panel") { showPanel(Panel.KEYBOARD) })
        return row
    }

    private fun smallButton(label: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 13.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setTextColor(palette.onAccentContainer)
            background = rounded(palette.accentContainer, 16)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(3), 0, dp(3), 0) }
            setOnClickListener { feedback(); onClick() }
        }

    private fun buildClipboardPanel(): View {
        captureClipboard()
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(panelHeader("Clipboard", Icon.CLIPBOARD, "Clear") {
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
                background = rounded(palette.keyBackground, 12, palette.outline)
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
                    insertWithUndo(entry.text)
                    showPanel(Panel.KEYBOARD)
                }
            })
            row.addView(iconButton(Icon.BOOKMARK, "Save text") {
                savedStore.add(entry.text)
                Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
            })
            row.addView(iconButton(
                Icon.PIN, if (entry.pinned) "Unpin" else "Pin",
                if (entry.pinned) palette.accent else palette.mutedText
            ) {
                clipboardStore.togglePin(entry.text)
                showPanel(Panel.CLIPBOARD)
            })
            row.addView(iconButton(Icon.CLOSE, "Delete") {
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


    // ------------------------------------------------------------- saved text
    private fun buildSavedPanel(): View {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(panelHeader("Saved text", Icon.BOOKMARK, "+ Clipboard") {
            captureClipboard()
            clipboardStore.all().firstOrNull()?.let { savedStore.add(it.text) }
            showPanel(Panel.SAVED)
        })
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val entries = savedStore.all()
        if (entries.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "Reusable replies, address, links. Save from clipboard " +
                    "with the bookmark button, or add in Linka Settings. Tap to insert."
                textSize = 14f
                setTextColor(palette.mutedText)
                setPadding(dp(12), dp(16), dp(12), dp(16))
            })
        }
        for (entry in entries) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(palette.keyBackground, 12, palette.outline)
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
                    insertWithUndo(entry.text)
                    showPanel(Panel.KEYBOARD)
                }
            })
            row.addView(iconButton(
                Icon.PIN, if (entry.pinned) "Unpin" else "Pin",
                if (entry.pinned) palette.accent else palette.mutedText
            ) {
                savedStore.togglePin(entry.text)
                showPanel(Panel.SAVED)
            })
            row.addView(iconButton(Icon.CLOSE, "Delete") {
                savedStore.remove(entry.text)
                showPanel(Panel.SAVED)
            })
            list.addView(row)
        }
        container.addView(ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(list)
        })
        return container
    }

    // ------------------------------------------------------------ text editing
    private fun buildEditPanel(): View {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(panelHeader("Text editing", Icon.EDIT, null) {})
        fun editRow(vararg buttons: Pair<String, () -> Unit>): View {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for ((label, action) in buttons) {
                row.addView(TextView(this).apply {
                    text = label
                    textSize = 15f
                    gravity = Gravity.CENTER
                    setTextColor(palette.keyText)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    background = keyBackground(palette.keyBackground, 12)
                    layoutParams = LinearLayout.LayoutParams(0, dp(52), 1f)
                        .apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }
                    setOnClickListener { feedback(); action() }
                })
            }
            return row
        }
        container.addView(editRow(
            "«" to { moveWord(-1) },
            "‹" to { moveCursor(-1) },
            (if (selecting) "Select ✓" else "Select") to {
                selecting = !selecting
                showPanel(Panel.EDIT)
            },
            "›" to { moveCursor(1) },
            "»" to { moveWord(1) }
        ))
        container.addView(editRow(
            "Select all" to {
                currentInputConnection?.performContextMenuAction(android.R.id.selectAll)
            },
            "Copy" to {
                currentInputConnection?.performContextMenuAction(android.R.id.copy)
            },
            "Cut" to {
                currentInputConnection?.performContextMenuAction(android.R.id.cut)
                selecting = false
            },
            "Paste" to {
                currentInputConnection?.performContextMenuAction(android.R.id.paste)
                selecting = false
            }
        ))
        container.addView(editRow(
            "Undo" to { sendCtrlKey(KeyEvent.KEYCODE_Z) },
            "Redo" to { sendCtrlKey(KeyEvent.KEYCODE_Y) },
            "Delete" to { deleteOne() },
            "Keys" to { showPanel(Panel.KEYBOARD) }
        ))
        container.addView(TextView(this).apply {
            text = "Tip: hold Space and drag to move the cursor. " +
                "Select + arrows highlights text."
            textSize = 13f
            setTextColor(palette.mutedText)
            setPadding(dp(10), dp(8), dp(10), dp(4))
        })
        return container
    }

    private fun moveWord(direction: Int) {
        val ic = currentInputConnection ?: return
        val text = if (direction < 0) {
            ic.getTextBeforeCursor(128, 0)?.toString() ?: return
        } else {
            ic.getTextAfterCursor(128, 0)?.toString() ?: return
        }
        var steps = 0
        var i = if (direction < 0) text.length - 1 else 0
        fun at(k: Int) = text.getOrElse(k) { ' ' }
        if (direction < 0) {
            while (i >= 0 && at(i).isWhitespace()) { i--; steps++ }
            while (i >= 0 && !at(i).isWhitespace()) { i--; steps++ }
        } else {
            while (i < text.length && at(i).isWhitespace()) { i++; steps++ }
            while (i < text.length && !at(i).isWhitespace()) { i++; steps++ }
        }
        repeat(steps.coerceAtLeast(1)) { moveCursor(direction) }
    }

    private fun sendCtrlKey(code: Int) {
        val ic = currentInputConnection ?: return
        val meta = KeyEvent.META_CTRL_ON
        ic.sendKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, 0, meta))
        ic.sendKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_UP, code, 0, meta))
    }

    // -------------------------------------------------------------- read aloud
    private fun openReadPanel() {
        val ic = currentInputConnection
        val selected = ic?.getSelectedText(0)?.toString()
        readText = (selected?.takeIf { it.isNotBlank() }
            ?: ic?.getTextBeforeCursor(2000, 0)?.toString()
            ?: "").trim()
        showPanel(Panel.READ)
    }

    private fun buildReadPanel(): View {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(panelHeader("Read aloud", Icon.SPEAKER, "Clipboard") {
            captureClipboard()
            readText = clipboardStore.all().firstOrNull()?.text ?: readText
            showPanel(Panel.READ)
        })
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(TextView(this).apply {
            text = readText.ifBlank {
                "Nothing to read yet. Type or select text, or tap Clipboard."
            }
            textSize = 15f
            maxLines = 6
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(palette.keyText)
            background = rounded(palette.keyBackground, 12, palette.outline)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(6), dp(4), dp(6), dp(4)) }
        })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(smallButton("Play") { speakReadText() })
        row.addView(smallButton("Stop") { tts?.stop() })
        for (speed in listOf(0.8f, 1.0f, 1.2f)) {
            row.addView(smallButton(
                (if (ttsSpeed == speed) "● " else "") + speed + "×"
            ) {
                ttsSpeed = speed
                showPanel(Panel.READ)
            })
        }
        body.addView(row)
        body.addView(TextView(this).apply {
            text = "Uses Android text-to-speech on this device. " +
                "Burmese needs a my-MM voice installed."
            textSize = 13f
            setTextColor(palette.mutedText)
            setPadding(dp(10), dp(6), dp(10), dp(4))
        })
        container.addView(ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(body)
        })
        return container
    }

    private fun speakReadText() {
        if (readText.isBlank()) return
        val speak = {
            val engine = tts
            if (engine != null) {
            val burmese = readText.any { it.code in 0x1000..0x109F }
            engine.language = if (burmese) Locale("my", "MM") else Locale.US
            engine.setSpeechRate(ttsSpeed)
            engine.speak(readText.take(2000), TextToSpeech.QUEUE_FLUSH, null, "linka-read")
            }
        }
        if (ttsReady && tts != null) {
            speak()
        } else {
            tts = TextToSpeech(this) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                if (ttsReady) speak() else Toast.makeText(
                    this, "Text-to-speech not available", Toast.LENGTH_SHORT
                ).show()
            }
        }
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
                    if (index == emojiCategory) palette.accentContainer
                    else palette.background, 12
                )
                setOnClickListener {
                    feedback()
                    emojiCategory = index
                    showPanel(Panel.EMOJI)
                }
            })
        }
        tabs.addView(iconButton(Icon.BACKSPACE, "Backspace") { deleteOne() })
        tabs.addView(iconButton(Icon.CLOSE, "Close panel") { showPanel(Panel.KEYBOARD) })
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
                        setOnLongClickListener {
                            val variants = EmojiTones.variants(emoji)
                            if (variants.isEmpty()) false else {
                                feedback()
                                showAlternates(this, variants)
                                true
                            }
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
        container.addView(panelHeader("AI · ${prefs.geminiModel}", Icon.SPARKLE, "Settings") { openSettings() })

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
                setTextColor(palette.onAccentContainer)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                background = rounded(palette.accentContainer, 12)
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
                background = rounded(palette.keyBackground, 12, palette.outline)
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
        Toast.makeText(this, "Listening…", Toast.LENGTH_SHORT).show()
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

    private fun rounded(
        color: Int, radiusDp: Int = 10, outlineColor: Int? = null
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radiusDp).toFloat()
        setColor(color)
        if (outlineColor != null) setStroke(dp(1), outlineColor)
    }

    /** Gboard-style key surface: soft corners, subtle press shade. */
    private fun keyBackground(color: Int, radiusDp: Int = 8): StateListDrawable {
        val pressed = shade(color, if (palette.dark) 1.22f else 0.88f)
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), rounded(pressed, radiusDp))
            addState(intArrayOf(), rounded(color, radiusDp))
        }
    }

    private fun shade(color: Int, factor: Float): Int = Color.rgb(
        (Color.red(color) * factor).toInt().coerceIn(0, 255),
        (Color.green(color) * factor).toInt().coerceIn(0, 255),
        (Color.blue(color) * factor).toInt().coerceIn(0, 255)
    )

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
