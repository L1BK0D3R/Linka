package com.han.linka

import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.ImageDecoder
import android.graphics.Typeface
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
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
import android.net.Uri
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.UnderlineSpan
import android.view.inputmethod.InputContentInfo
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.provider.Settings
import android.util.Size
import android.view.autofill.AutofillManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InlineSuggestion
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.widget.inline.InlinePresentationSpec
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.common.ImageViewStyle
import androidx.autofill.inline.common.TextViewStyle
import androidx.autofill.inline.common.ViewStyle
import androidx.autofill.inline.v1.InlineSuggestionUi
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import android.content.res.ColorStateList
import java.io.File
import java.security.SecureRandom
import java.nio.ByteBuffer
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
/**
 * Gboard-style voice waveform: animated bars driven by mic level,
 * shown in the toolbar while listening.
 */
private class VoiceWaveView(context: Context) : View(context) {
    var level = 0f
    var barColor = Color.GRAY
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val bars = FloatArray(56)
    private var tick = 0
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        tick++
        // Shift history, newest bar from current level + gentle idle wave.
        System.arraycopy(bars, 1, bars, 0, bars.size - 1)
        val idle = 0.12f + 0.08f * kotlin.math.sin(tick * 0.35).toFloat()
        bars[bars.size - 1] = maxOf(level, idle).coerceIn(0.05f, 1f)
        paint.color = barColor
        val w = width.toFloat(); val h = height.toFloat()
        val step = w / bars.size
        val barW = step * 0.55f
        for (i in bars.indices) {
            val bh = maxOf(h * 0.12f, h * bars[i])
            val x = i * step + (step - barW) / 2
            canvas.drawRoundRect(x, (h - bh) / 2, x + barW, (h + bh) / 2,
                barW / 2, barW / 2, paint)
        }
        if (isShown) postInvalidateDelayed(70)
    }
}

class LinkaKeyboardService : InputMethodService() {

    private lateinit var prefs: Prefs
    private lateinit var clipboardStore: ClipboardStore
    private var clipboardUndoEntries: List<ClipEntry>? = null
    private lateinit var recentWords: RecentWords
    private lateinit var savedStore: SavedTextStore
    private lateinit var palette: Palette

    private var root: LinearLayout? = null
    private var wrapper: FrameLayout? = null
    private var gripLeft: View? = null
    private var gripRight: View? = null
    private var resizing = false
    private var appliedFloating: Boolean? = null
    private var navInsetPx = 0
    private var gestureInsetPx = 0
    private var tappableInsetPx = 0
    private var lastGeometryLog = ""
    private var transientFrame: FloatingLogic.Frame? = null
    private var overlay: FrameLayout? = null
    private val keyViews = mutableListOf<Pair<View, KeyDef>>()
    private lateinit var bigrams: BigramStore
    private lateinit var emojiRecents: EmojiRecents
    private lateinit var gifRecents: GifRecents
    private lateinit var shortcuts: ShortcutStore
    private lateinit var noteStore: NoteStore
    private lateinit var snippetStore: SnippetStore
    @Volatile private var incognitoSession = false
    @Volatile private var fieldIncognito = false
    private var fieldNoCorrect = false
    private var voicePartial = ""
    private var voiceStatus = ""
    private var voiceLevel = 0f
    private var voiceActive = false
    private var richContentFallbackMessage: String? = null

    /** Flips voice state and rebuilds the toolbar so the other tools
     *  hide while listening and come back when it stops. */
    private fun setVoiceActive(active: Boolean) {
        if (voiceActive == active) return
        voiceActive = active

        refreshToolbar()
    }
    private var voiceWave: VoiceWaveView? = null
    private var voiceTranscript: TextView? = null
    private var offlineVoice: OfflineVoice? = null
    private var voiceLangTried = ""
    // System-voice attempt chain: (language, useOnDeviceRecognizer).
    // Default recognizer first; on-device only as fallback because
    // isOnDeviceRecognitionAvailable() does NOT mean the en-US pack
    // is downloaded — preferring it blindly (v1.30) made English
    // voice fail with LANGUAGE_UNAVAILABLE and no fallback.
    private var voiceAttempts: List<Pair<String, Boolean>> = emptyList()
    private var voiceAttemptIndex = 0
    private var voiceStopRequested = false
    private var lastSpaceAt = 0L
    private var lastTapOutput = ""
    private var lastTapSecondary: String? = null
    private var lastTapPosition = -1
    private var lastTapAt = 0L
    private var suggestionBar: LinearLayout? = null
    // Only the user-pinned tool buttons. The separate Hide/Unhide
    // control and ⋯ button are fixed controls outside this list.
    private var toolbarToolViews: List<View> = emptyList()
    // The ONE toolbar container currently in root (v2.00). Floating
    // mode puts the drag handle at root index 0 and the toolbar at 1,
    // so refreshToolbar() must never assume index 0: removing child 0
    // deleted the handle and stacked a second toolbar.
    private var toolbarView: View? = null
    private val toolbarTag = "linka_toolbar"
    private var toolbarToolsHidden = false
    // Tracks whether the current toolbar was built for a typed token;
    // the Edit slot must be rebuilt when this changes.
    private var toolbarTypingState: Boolean? = null
    // Only while a typed token is active, the former Edit slot controls pinned-tool visibility.
    private var toolbarUserUnhidden = false
    // True while the selection-action bar owns the strip (v2.46):
    // pinned tools are not built at all then, so the actions get
    // the full strip width like suggestion text does while typing.
    private var selectionBarActive = false
    private var suggestionScroll: HorizontalScrollView? = null
    /** Main-row tool button width; shrinks when many tools (up to 8) are pinned. */
    private var toolbarButtonDp = 44
    private var lastSuggestionSignature: String = ""
    private var contentFrame: FrameLayout? = null

    // Single UI state (v2.42); old names delegate onto it.
    @Volatile private var uiState = KeyboardUiState()
    private var panel: Panel
        get() = uiState.panel
        set(v) { uiState = uiState.copy(panel = v) }
    // Field identity for state preserved across a back-hide (v2.14).
    private var preservedEditorKey: String? = null
    private var backConsumed = false
    private var emojiTypeface: Typeface? = null
    private var emojiTypefaceTried = false
    private var language: String
        get() = uiState.language
        set(v) { uiState = uiState.copy(language = v) }
    private var capsLock: Boolean
        get() = uiState.capsLock
        set(v) { uiState = uiState.copy(capsLock = v) }
    private var ctrlState: Int
        get() = uiState.ctrlState
        set(v) { uiState = uiState.copy(ctrlState = v) }
    private var altState: Int
        get() = uiState.altState
        set(v) { uiState = uiState.copy(altState = v) }
    private var symbolsLayer: Boolean
        get() = uiState.symbolsLayer
        set(v) { uiState = uiState.copy(symbolsLayer = v) }
    private var shift: Shift
        get() = uiState.shift
        set(v) { uiState = uiState.copy(shift = v) }
    private var lastShiftTap = 0L
    private var emojiCategory = 0
    // Emoji Mix tab state (emojiCategory == -6, v2.76): Gboard-style
    // Emoji Kitchen. Pick an emoji, then tap a mashup sticker.
    // v2.77 two-pick: tap + in the header to pick a second emoji and
    // get that pair's mashup big; clearing it returns to all mixes.
    private var mixIndex: EmojiMixLogic.Index? = null
    private var mixFirst: String? = null
    private var mixSecond: String? = null
    private var mixPickingSecond = false
    private var mixShown = 0
    private val mixBitmapCache =
        LinkedHashMap<String, android.graphics.Bitmap>()
    // GIF tab state (emojiCategory == -4). Items are cached per
    // provider+query so panel rebuilds do not refetch.
    private var gifItems: List<GifClient.GifItem> = emptyList()
    private var gifQuery = ""
    private var gifSelStart = 0
    private var gifSelEnd = 0
    private var gifLoadedFor: String? = null
    private var gifLoading = false
    private var gifLoadingFor: String? = null
    private var gifRequestId = 0
    private var gifError = ""
    // v2.21 pagination: 50/page, scroll near bottom loads the next
    // page in place (no panel rebuild, so scroll position is kept).
    private var gifNextOffset = 0
    private var gifTotalCount = 0
    private var gifLastCount = 0
    private var gifLoadingMore = false
    private var gifColumns: List<LinearLayout>? = null
    private var gifColumnLoads = FloatArray(3)
    private var gifFooter: TextView? = null
    private var gifSearchCapture = false
    private var gifSearchMode = false
    private val gifSearchDebounce = Runnable { gifLoadedFor = null; if (panel == Panel.EMOJI && emojiCategory == -4 && gifSearchMode) showPanel(Panel.EMOJI) }
    private var emojiSearchCapture = false
    private var emojiQuery = ""
    private var emojiSelStart = 0
    private var emojiSelEnd = 0
    // Gboard-style emoji search (v1.36): search field on top of the
    // emoji panel; tapping it keeps the panel and shows the keyboard
    // under live results instead of leaving for a capture screen.
    private var emojiSearchMode = false
    // v2.15: back in emoji/GIF search collapses only the keys;
    // field + results stay. Tap field / show-keyboard bar to expand.
    private var searchKeysCollapsed = false
    /** Keys under a split panel collapsed by back (v2.54). */
    private var panelKeysCollapsed = false
    private var emojiSearchField: EditText? = null
    private var emojiResultsBox: LinearLayout? = null
    private var emojiChipsBox: LinearLayout? = null
    private val emojiSearchDebounce = Runnable { refreshEmojiResults() }
    @Volatile private var generatedPassword = ""
    private var translateCapture = false
    // Mini notepad: list panel + capture editor over the keys.
    private var noteCapture = false
    private var noteDraft = ""
    private var noteEditingId: Long? = null
    private var noteCursorPosition: Int? = null
    private var notePreview: EditText? = null
    // Dictionary (v2.35): capture search field over the keys,
    // auto-lookup selection/word before cursor on open.
    private var dictCapture = false
    private var dictQuery = ""
    private var dictSelStart = 0
    private var dictSelEnd = 0
    private var dictField: EditText? = null
    private var dictEntry: DictionaryLogic.Entry? = null
    private var dictStatus = ""
    private var dictBusy = false
    private var dictLookedUp = ""
    private var dictGeneration = 0
    private val dictDebounce = Runnable { lookupDictionary(dictQuery) }
    // Clipboard search (v2.73): tap the search row in the clipboard
    // panel, keys come up under the filtered list (emoji-search
    // style). Language is NOT forced to English: clipboard text is
    // often Myanmar, so the user searches in the current language
    // and can globe-switch with the panel staying open (v2.37).
    private var clipSearchMode = false
    private var clipSearchCapture = false
    private var clipQuery = ""
    private var clipSelStart = 0
    private var clipSelEnd = 0
    private var clipSearchField: EditText? = null
    private var clipSearchClear: View? = null
    private var clipboardListBox: LinearLayout? = null
    private val clipSearchDebounce = Runnable { refreshClipboardResults() }
    private var translateInput = ""
    private var translateCursorPosition: Int? = null
    private var translateMyanmarEPreviewAt: Int? = null
    private var translateCapturePreview: EditText? = null
    private var translateCaptureCount: TextView? = null
    private var translateResult: String? = null
    private var translateStatus = ""
    private var translateBusy = false
    private var translateRequestGeneration = 0
    private var translateThread: Thread? = null
    // Language picker sheet: null = closed, 0 = source, 1 = target.
    private var langPickerSide: Int? = null
    private var langQuery = ""
    private var langSelStart = 0
    private var langSelEnd = 0
    private var langListBox: LinearLayout? = null
    private var langSearchField: EditText? = null
    private val langSearchDebounce = Runnable { refreshLangList() }
    // Language to restore after emoji/language search forced English
    // keys (search terms are English; Myanmar keys can't type them).
    private var splitPrevLanguage: String? = null

    private fun forceEnglishForSearch() {
        if (language != "en") {
            splitPrevLanguage = language
            language = "en"
            symbolsLayer = false; numpadLayer = false; moreSymbolsLayer = false
            shift = Shift.OFF
        }
    }

    private fun restoreSplitLanguage() {
        val prev = splitPrevLanguage
        splitPrevLanguage = null
        if (prev != null && language == "en") {
            language = prev
            shift = Shift.OFF
        }
    }
    private val gifPreviewCache = LinkedHashMap<String, ByteArray>()
    private var numpadLayer = false
    private var moreSymbolsLayer = false
    private var numpadMyanmar = false
    @Volatile private var quickPasteText: String? = null
    @Volatile private var quickPasteAt = 0L
    // Clips dismissed via the Quick Paste chip's ✕: fingerprints
    // persisted in Prefs (v2.78) so that exact clip never re-arms
    // the chip, even after the IME process restarts. A different
    // clip shows again. See QuickPasteLogic.
    // Freshly copied photo: "Paste photo" chip in the strip (v1.82).
    @Volatile private var quickPasteImageUri: String? = null
    @Volatile private var quickPasteImageAt = 0L
    // Photo already pasted/dismissed from the chip: don't re-arm it
    // on every keyboard open while it is still the system clip.
    // A genuine re-copy (clipboard listener) clears this.
    @Volatile private var consumedPasteImageUri: String? = null
    @Volatile private var consumedPasteImageAt = 0L
    private val clipThumbCache = HashMap<String, android.graphics.Bitmap?>()
    private var undoInsert: String? = null
    // Undo/redo history (v2.51): own in-memory edit stack, never
    // recorded in password/no-learning/manual-incognito fields and
    // cleared when the field changes. See UndoRedoLogic.
    private val undoStack = UndoRedoLogic.Stack()
    private var undoEditorKey: String? = null
    private val undoChipExpiry = Runnable { updateSuggestionsSoon() }
    private var selecting = false
    // Last host selection range seen (v2.38 selection actions bar):
    // onUpdateSelection only refreshes the strip when the range
    // actually changes, not on every cursor move while typing.
    private var lastSelStart = -1
    private var lastSelEnd = -1
    // OTP chip (v2.50): code arrives via OtpStore (SMS receiver /
    // email notification listener / recent-SMS re-check).
    private val otpListener: () -> Unit = {
        handler.post {
            scheduleOtpExpiryRefresh()
            updateSuggestionsSoon()
        }
    }
    private val otpExpiryRunnable = Runnable { updateSuggestionsSoon() }
    @Volatile private var lastOtpSmsCheckAt = 0L
    private var duckAddress = ""
    private val forgottenEmails = mutableSetOf<String>()
    // Learned word/phrase -> emoji (v2.62), parsed once, kept in sync.
    private var learnedEmojiCache: List<LearnedEmojiLogic.Entry>? = null
    private fun learnedEmoji(): List<LearnedEmojiLogic.Entry> =
        learnedEmojiCache ?: LearnedEmojiLogic.parse(prefs.learnedEmojiRaw)
            .also { learnedEmojiCache = it }
    private fun learnEmoji(word: String, previous: List<String>, emoji: String) {
        if (incognito() || fieldLogin) return
        var entries = learnedEmoji()
        for (key in LearnedEmojiLogic.learnKeys(word, previous)) {
            entries = LearnedEmojiLogic.record(entries, key, emoji)
        }
        if (entries != learnedEmojiCache) {
            learnedEmojiCache = entries
            prefs.learnedEmojiRaw = LearnedEmojiLogic.serialize(entries)
        }
    }
    private fun forgetLearnedEmoji(
        word: String, previous: List<String>, emoji: String
    ): Boolean {
        val before = learnedEmoji()
        val after = LearnedEmojiLogic.forget(before, word, previous, emoji)
        if (after.size == before.size) return false
        learnedEmojiCache = after
        prefs.learnedEmojiRaw = LearnedEmojiLogic.serialize(after)
        return true
    }
    private var duckStatus = ""
    private var duckBusy = false

    private val handler = Handler(Looper.getMainLooper())
    // v2.20: clipboard capture (MediaStore query, image copy/decode,
    // history store) runs off the main thread so keyboard open never
    // waits on disk. Single thread + lock serialise captures; queued
    // requests coalesce, upgrading to listener semantics if needed.
    private val clipboardExecutor =
        java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread(r, "linka-clipboard").apply { isDaemon = true }
        }
    private val captureLock = Any()
    // Separate from captureLock: queueing must never block the main
    // thread behind an in-flight capture holding captureLock.
    private val captureQueueLock = Any()
    private var captureQueued = false
    private var captureQueuedFromListener = false
    private var backspaceRepeating = false
    private var swipeConsumed = false

    private var speechRecognizer: SpeechRecognizer? = null
    private var listening = false

    private var aiStatus = ""
    private var aiBusy = false
    private var aiRequestGeneration = 0
    private var aiRequestThread: Thread? = null
    private var aiResult: String? = null
    private var aiEmojis: List<String> = emptyList()
    private var aiReplySuggestions: List<String> = emptyList()
    // Inline autofill (Bitwarden / Google Password Manager / ...):
    // the system + the user's autofill service own the vault; the
    // keyboard only renders the opaque suggestion chips it is handed
    // and can never read the credentials inside them.
    @Volatile private var fieldLogin = false
    private var fieldEmail = false
    private var inlineSuggestions: List<InlineSuggestion> = emptyList()
    private var inlineGeneration = 0
    // Inflated chip views. A chip is a SurfaceControlViewHost
    // surface: detaching it (removeAllViews / re-parenting, which
    // updateSuggestions() did on every strip rebuild) destroys the
    // surface and re-attaching the same view shows blank — that is
    // why v1.43 chips inflated 2/2 yet never appeared. Chips now
    // live in a dedicated row, are attached exactly once, and any
    // chip that has been detached is discarded and re-inflated
    // fresh instead of being re-attached.
    private var inlineViews: List<View> = emptyList()
    private var autofillRow: HorizontalScrollView? = null
    private var autofillRowInner: LinearLayout? = null
    private var inlineInflatedFor = -1
    private var inlineShownLoggedFor = -1
    private var inlineResponseAtMs = 0L
    // Inline suggestion chips are owned by Android's Autofill service.
    // Never move editor focus or synthesize navigation keys in response
    // to an Autofill update: an empty response can simply mean that the
    // typed value no longer matches a saved credential.
    private var aiSourceText = ""
    private var aiHadSelection = false
    private var aiToneExpanded = false

    // Screenshot / just-saved photo detection (v1.86): taking a
    // screenshot produces no clipboard clip and often no keyboard
    // re-show either, so watch MediaStore directly (Gboard does
    // the same). Debounced; captureClipboard decides if it arms.
    private val mediaObserver = object : android.database.ContentObserver(
        Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            handler.removeCallbacks(mediaChangeRunnable)
            handler.postDelayed(mediaChangeRunnable, 700)
        }
    }
    private val mediaChangeRunnable = Runnable {
        if (!incognito()) captureClipboard()
    }

    private val clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
        // A genuine new copy (even of a just-deleted text) is captured;
        // panel rebuilds / keyboard starts must not resurrect deletions.
        captureClipboard(fromListener = true)
    }

    // ------------------------------------------------------------- lifecycle
    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        // Keep saved language choices. Offline availability is resolved from
        // the downloaded NLLB tokenizer instead of hard-coding two languages.
        // User selected NLLB as the only offline translator; remove the legacy SMaLL-100 files.
        Thread { NllbModelManager.removeLegacySmallModel(applicationContext) }.start()
        clipboardStore = ClipboardStore(this)
        recentWords = RecentWords(this)
        savedStore = SavedTextStore(this)
        bigrams = BigramStore(this)
        emojiRecents = EmojiRecents(this)
        gifRecents = GifRecents(this)
        shortcuts = ShortcutStore(this)
        noteStore = NoteStore(this)
        snippetStore = SnippetStore(this)
        language = prefs.language
        DictionaryAssets.loadAsync(this)
        OtpStore.addListener(otpListener)
        val cm = getSystemService(ClipboardManager::class.java)
        cm?.addPrimaryClipChangedListener(clipboardListener)
        try {
            contentResolver.registerContentObserver(
                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                true, mediaObserver)
        } catch (e: Exception) {
            // No media access: copied-photo paste still works, and
            // the on-show query still runs when permission allows.
        }
    }

    override fun onDestroy() {
        OtpStore.removeListener(otpListener)
        getSystemService(ClipboardManager::class.java)
            ?.removePrimaryClipChangedListener(clipboardListener)
        try { contentResolver.unregisterContentObserver(mediaObserver) }
        catch (e: Exception) { /* already gone */ }
        offlineVoice?.close(); offlineVoice = null
        speechRecognizer?.destroy()
        speechRecognizer = null
        handler.removeCallbacksAndMessages(null)
        clipboardExecutor.shutdownNow()
        super.onDestroy()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    /**
     * System back (v2.54, all panels): first back hides the keys
     * under a split panel (dictionary, translate, notepad editor,
     * language picker, emoji/GIF search) and keeps the panel;
     * second back closes the panel to the main keyboard. Full
     * panels (no keys under them) close on the first back. A
     * transient overlay still closes in place first.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && event?.repeatCount == 0) {
            val panelOrCaptureOpen = panel != Panel.KEYBOARD ||
                emojiSearchMode || gifSearchMode || emojiSearchCapture ||
                gifSearchCapture || translateCapture || noteCapture ||
                dictCapture || clipSearchCapture || langPickerSide != null
            when (BackPreserveLogic.backAction(
                (overlay?.childCount ?: 0) > 0, panelOrCaptureOpen,
                keysUnderPanelVisible())) {
                BackPreserveLogic.Action.HIDE_OVERLAY -> hideOverlay()
                BackPreserveLogic.Action.COLLAPSE_PANEL_KEYS ->
                    collapsePanelKeys()
                BackPreserveLogic.Action.CLOSE_PANEL ->
                    closePanelOnBack()
                BackPreserveLogic.Action.SYSTEM_HIDE ->
                    return super.onKeyDown(keyCode, event)
            }
            backConsumed = true
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    /** True when letter keys are showing under a split panel. */
    private fun keysUnderPanelVisible(): Boolean =
        !panelKeysCollapsed && when {
            panel == Panel.EMOJI && (emojiSearchMode || gifSearchMode) ->
                !searchKeysCollapsed
            panel == Panel.DICTIONARY -> true
            panel == Panel.CLIPBOARD && clipSearchMode -> true
            panel == Panel.TRANSLATE ->
                langPickerSide != null || translateCapture
            panel == Panel.NOTEPAD -> noteCapture
            else -> false
        }

    /** First back: hide keys, keep the panel (v2.54). */
    private fun collapsePanelKeys() {
        panelKeysCollapsed = true
        if (panel == Panel.EMOJI) searchKeysCollapsed = true
        showPanel(panel)
    }

    /** Show-keyboard bar: keys back under the panel (v2.54). */
    private fun expandPanelKeys() {
        panelKeysCollapsed = false
        searchKeysCollapsed = false
        showPanel(panel)
        updateSuggestionsSoon()
    }

    /** Second back: close the panel to the main keyboard. */
    private fun closePanelOnBack() {
        panelKeysCollapsed = false
        searchKeysCollapsed = false
        if (noteCapture) {
            saveNoteDraft()
            noteCapture = false
            notePreview = null
        }
        translateCapture = false
        translateCursorPosition = null
        clearTranslateMyanmarState()
        translateCapturePreview = null
        translateCaptureCount = null
        // Clipboard search ends with the panel; the query is kept
        // so reopening shows the same filtered list (emoji-style).
        clipSearchMode = false
        clipSearchCapture = false
        handler.removeCallbacks(clipSearchDebounce)
        refreshToolbar()
        showPanel(Panel.KEYBOARD)
    }

    /** Hide without touching panel/search/capture state (v2.14). */
    private fun hideImePreservingPanel() {
        preservedEditorKey = BackPreserveLogic.editorKey(
            currentInputEditorInfo?.packageName,
            currentInputEditorInfo?.fieldId ?: 0,
            currentInputEditorInfo?.inputType ?: 0)
        // Autosave the note draft without clearing the editor, so a
        // process death while hidden cannot lose it.
        if (noteCapture && noteDraft.isNotBlank()) {
            val saved = noteStore.upsert(noteEditingId, noteDraft)
            if (noteEditingId == null) {
                noteEditingId = saved.firstOrNull {
                    it.text == noteDraft.trim() }?.id
            }
        }
        requestHideSelf(0)
    }

    /** Back in search: hide only the keys, keep field+results (v2.15). */
    private fun collapseSearchKeys() = collapsePanelKeys()

    /** Tap search field / show-keyboard bar: keys back (v2.15). */
    private fun expandSearchKeys() {
        if (!searchKeysCollapsed && !panelKeysCollapsed) return
        expandPanelKeys()
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        // Swallow the matching key-up so the app behind the keyboard
        // does not also receive a back press.
        if (keyCode == KeyEvent.KEYCODE_BACK && backConsumed) {
            backConsumed = false
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    /**
     * Bundled Noto Color Emoji (COLRv1, Unicode 18.0) so the newest
     * emoji render in the panel even when the phone's system emoji font
     * is older and would show boxes. COLRv1 rendering needs Android 13+;
     * on older versions return null and let the system font handle it
     * (a COLRv1 font there would draw flat/monochrome glyphs).
     * Note: emoji inserted into other apps still render with those
     * apps'/the system's font — this only fixes Linka's own panel.
     */
    private fun emojiTypeface(): Typeface? {
        if (Build.VERSION.SDK_INT < 33) return null
        if (!emojiTypefaceTried) {
            emojiTypefaceTried = true
            emojiTypeface = try {
                Typeface.createFromAsset(assets, "fonts/NotoColorEmoji.ttf")
            } catch (e: Exception) {
                null
            }
        }
        return emojiTypeface
    }

    /** Display text matching the bundled emoji font (see EmojiDisplay). */
    private fun emojiDisplayText(text: String): String =
        EmojiDisplay.text(text, emojiTypeface() != null)

    /** True for emoji / symbol text that should use the emoji font. */
    private fun isEmojiText(text: String): Boolean =
        text.codePoints().anyMatch { cp ->
            cp >= 0x1F000 || cp in 0x2600..0x27BF || cp == 0xFE0F ||
                cp in 0x2194..0x21AA || cp in 0x2934..0x2935 ||
                cp in 0x3030..0x303D || cp == 0x3297 || cp == 0x3299
        }

    override fun onCreateInputView(): View {
        palette = Palette.of(prefs, this)
        val view = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
        }
        root = view
        // Grips must follow the card's MEASURED size. After a resize
        // refresh() the new key-height scale changes root height only
        // on the next layout pass; positioning grips before that used
        // the stale height and left them outside the touchable card
        // (dead until a drag repositioned them). Reposition on every
        // actual bounds change instead.
        view.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, orr, ob ->
            if (prefs.floatingMode && !resizing &&
                (r - l != orr - ol || b - t != ob - ot)) {
                ensureGrips()
            }
        }
        applyRootPadding(view)
        buildInto(view)
        // Overlay for key preview / long-press alternates.
        // It lives INSIDE the IME window and is not focusable or clickable,
        // so it can never steal input focus (the old focusable PopupWindow
        // did exactly that and the keyboard vanished on long-press).
        val over = FrameLayout(this).apply {
            isClickable = false
            isFocusable = false
            isFocusableInTouchMode = false
            // The floating card has its own elevation (12dp). Keep the
            // sibling overlay above that card so key previews and
            // long-press alternates are not drawn underneath it.
            elevation = dp(24).toFloat()
        }
        overlay = over
        applyNavigationBarColor()
        return FrameLayout(this).apply {
            // Same background as the keyboard all the way down, so
            // the area behind/around the phone navigation bar reads
            // as one continuous surface (v1.97).
            setBackgroundColor(palette.background)
            // Docked does NOT draw behind the nav bar: decorFits
            // stays true (applyFloatingPresentation), so the
            // system itself places the IME window above the nav
            // bar (v1.97 placement). Wrapper padding is only a
            // measured safety net for OEMs that still extend the
            // window behind the bar: pad the actual overlap so
            // keys end ~10dp (root pad + key margin) above
            // nav-bar top, never underneath it, and pad 0 when
            // the window is already adjacent (no double-count,
            // the original excessive-gap bug).
            // Effective inset = max(navigationBars,
            // mandatorySystemGestures, tappableElement), read
            // ignoring visibility: navigationBars alone can
            // under-report (or report 0 while the bar is
            // transiently hidden) the gesture area the bottom
            // row must stay above. Wrapper bg +
            // navigationBarColor keep the v1.97 surface.
            setOnApplyWindowInsetsListener { v, insets ->
                val previousNavInsetPx = navInsetPx
                val bottom = if (Build.VERSION.SDK_INT >= 30)
                    insets.getInsetsIgnoringVisibility(
                        WindowInsets.Type.navigationBars()).bottom
                else @Suppress("DEPRECATION") insets.systemWindowInsetBottom
                if (Build.VERSION.SDK_INT >= 30) {
                    gestureInsetPx = insets.getInsetsIgnoringVisibility(
                        WindowInsets.Type.mandatorySystemGestures()).bottom
                    tappableInsetPx = insets.getInsetsIgnoringVisibility(
                        WindowInsets.Type.tappableElement()).bottom
                } else { gestureInsetPx = 0; tappableInsetPx = bottom }
                navInsetPx = NavInsetLogic.effectiveNavInsetPx(
                    bottom, gestureInsetPx, tappableInsetPx)
                // Floating: card is margin-positioned inside a
                // full-screen window, wrapper padding would shift it.
                v.setPadding(0, 0, 0,
                    if (prefs.floatingMode) 0 else dockedNavPaddingPx(v))
                logGeometry("insets")
                if (!prefs.floatingMode && translateCapture &&
                    panel == Panel.TRANSLATE && previousNavInsetPx != navInsetPx) {
                    v.post {
                        if (translateCapture && panel == Panel.TRANSLATE) {
                            showPanel(Panel.TRANSLATE)
                        }
                    }
                }
                insets
            }
            // Insets can arrive before first layout (no bounds yet)
            // and the window bottom moves when switching
            // floating<->docked; recompute from real bounds on every
            // layout. Bottom-anchored docked window: padding changes
            // height upward, bottom stays put, so this converges.
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                if (!prefs.floatingMode) {
                    val pad = dockedNavPaddingPx(v)
                    if (v.paddingBottom != pad) v.setPadding(0, 0, 0, pad)
                    logGeometry("layout")
                }
            }
            addView(view, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(over, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }.also { wrapper = it; applyFloatingPresentation(force = true) }
    }

    // ---------- floating keyboard (isolated presentation layer) ----------
    // Docked = exact v1.97. Floating = same root card inside a
    // full-screen TRANSLUCENT IME window; only the card is painted,
    // onComputeInsets makes only the card touchable. Window attrs are
    // written ONLY when the mode actually changes (rewriting them on
    // every refresh caused the v2.10 flicker).
    private fun screenWDp() = (resources.displayMetrics.widthPixels / resources.displayMetrics.density).toInt()
    private fun screenHDp() = (resources.displayMetrics.heightPixels / resources.displayMetrics.density).toInt()
    private fun navBottomDp() = (navInsetPx / resources.displayMetrics.density).toInt()

    /**
     * True screen bottom (px, screen coords): max of every
     * source that can report it, so a source that excludes
     * system bars cannot shrink it. Visible display frame is
     * deliberately NOT used: with decorFits=false its bottom
     * can include the nav area, which read overlap as 0 while
     * the window was behind the bar (keys underneath it).
     */
    private fun screenBottomPx(decorBottomPx: Int): Int {
        var bottom = maxOf(decorBottomPx,
            resources.displayMetrics.heightPixels)
        try {
            val wm = window?.window?.windowManager
            if (Build.VERSION.SDK_INT >= 30 && wm != null)
                bottom = maxOf(bottom,
                    wm.maximumWindowMetrics.bounds.height())
            @Suppress("DEPRECATION")
            val display = wm?.defaultDisplay
            if (display != null) {
                val size = android.graphics.Point()
                @Suppress("DEPRECATION") display.getRealSize(size)
                bottom = maxOf(bottom, size.y)
            }
        } catch (e: Exception) { /* fall back to metrics above */ }
        return bottom
    }

    /**
     * Docked wrapper bottom padding = measured overlap of the
     * IME window bottom with the nav-bar region, for gesture
     * AND 3-button nav alike (see NavInsetLogic). Independent
     * of wrapper padding; bottom-anchored window grows upward
     * when padded, so repeated inset/layout callbacks converge.
     */
    private fun dockedNavPaddingPx(wrap: View): Int {
        val decor = window?.window?.decorView
        // Geometry is only trustworthy once decor+wrapper are
        // attached AND laid out. Before that getLocationOnScreen
        // can return (0,0) with a measured keyboard height, so
        // windowBottom reads as mid-screen, overlap reads 0 and
        // pad stuck at 0 even though the window later sits at
        // the screen bottom behind the nav bar — and no later
        // callback recomputed it (onWindowShown/refresh called
        // applyFloatingPresentation, a no-op when the mode had
        // not changed). Unknown geometry pads the full
        // effective inset provisionally; layout/insets/
        // windowShown recompute from real bounds.
        val known = decor != null && decor.height > 0 &&
            decor.isAttachedToWindow && decor.isLaidOut &&
            wrap.isAttachedToWindow && wrap.isLaidOut
        if (!known) {
            return NavInsetLogic.dockedBottomPaddingPx(
                navInsetPx, 0, 0, geometryKnown = false)
        }
        val loc = IntArray(2); decor!!.getLocationOnScreen(loc)
        val windowBottom = loc[1] + decor.height
        return NavInsetLogic.dockedBottomPaddingPx(
            navInsetPx, windowBottom, screenBottomPx(windowBottom),
            geometryKnown = true)
    }

    /**
     * Recompute docked wrapper pad from current geometry.
     * Called on every applyFloatingPresentation (not only mode
     * changes), posted from onWindowShown and on configuration
     * change — the moments window placement is final. Docked
     * only; floating pad stays 0 and is never touched here.
     * Idempotent: same geometry -> same pad, no accumulation.
     */
    private fun reapplyDockedNavPadding() {
        if (prefs.floatingMode) return
        val wrap = wrapper ?: return
        val pad = dockedNavPaddingPx(wrap)
        if (wrap.paddingBottom != pad) wrap.setPadding(0, 0, 0, pad)
    }

    /**
     * Debug-only IME geometry diagnostics (tag LinkaImeGeometry).
     * Gated on FLAG_DEBUGGABLE so release builds stay silent;
     * deduped by value signature; never logs typed content.
     */
    private fun logGeometry(reason: String) {
        if (applicationInfo.flags and
            android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        val wrap = wrapper ?: return
        wrap.post {
            try {
                val decor = window?.window?.decorView ?: return@post
                val dLoc = IntArray(2); decor.getLocationOnScreen(dLoc)
                val frame = Rect(); decor.getWindowVisibleDisplayFrame(frame)
                val wLoc = IntArray(2); wrap.getLocationOnScreen(wLoc)
                val view = root
                val rLoc = IntArray(2); view?.getLocationOnScreen(rLoc)
                val rootPad = view?.paddingBottom ?: 0
                val lastRowBottom = if (view != null)
                    rLoc[1] + view.height - rootPad - dp(3) else 0
                val density = resources.displayMetrics.density
                fun dpv(px: Int) = "%.1f".format(px / density)
                val lp = window?.window?.attributes
                val screenBottom = screenBottomPx(dLoc[1] + decor.height)
                val navTop = NavInsetLogic.navTopPx(screenBottom, navInsetPx)
                val sig = listOf(prefs.floatingMode, decor.height,
                    dLoc[1], frame.bottom, navInsetPx, gestureInsetPx,
                    tappableInsetPx, wrap.height, wrap.paddingBottom,
                    rootPad, lastRowBottom, screenBottom).joinToString(",")
                if (sig == lastGeometryLog) return@post
                lastGeometryLog = sig
                android.util.Log.d("LinkaImeGeometry",
                    "reason=$reason floating=${prefs.floatingMode} " +
                    "winH=${decor.height} winY=${dLoc[1]} " +
                    "winBottom=${dLoc[1] + decor.height} " +
                    "gravity=${lp?.gravity} flags=${lp?.flags} " +
                    "visibleFrame=$frame navInset=$navInsetPx " +
                    "gestureInset=$gestureInsetPx " +
                    "tappableInset=$tappableInsetPx " +
                    "screenBottom=$screenBottom navTop=$navTop " +
                    "wrapH=${wrap.height} wrapY=${wLoc[1]} " +
                    "wrapPadBottom=${wrap.paddingBottom} " +
                    "rootH=${view?.height} rootY=${rLoc[1]} " +
                    "rootPadBottom=$rootPad " +
                    "lastRowBottom=$lastRowBottom " +
                    "gapToNavTopPx=${NavInsetLogic.gapPx(navTop, lastRowBottom)} " +
                    "gapToNavTopDp=${dpv(NavInsetLogic.gapPx(navTop, lastRowBottom))} " +
                    "gapRootToNavTopPx=${navTop - (rLoc[1] + (view?.height ?: 0))}")
            } catch (e: Exception) { /* diagnostics only */ }
        }
    }
    private fun cardHeightDp(): Int {
        val h = root?.height ?: 0
        return if (h > 0) (h / resources.displayMetrics.density).toInt()
            else contentHeightDp() + 44 + 48
    }
    private fun currentFrame(): FloatingLogic.Frame {
        val saved = transientFrame ?: prefs.floatingFrame
        val base = if (saved == null || saved.widthDp <= 0)
            FloatingLogic.defaultFrame(screenWDp(), screenHDp(), cardHeightDp(), navBottomDp())
        else saved
        return FloatingLogic.clamp(base, screenWDp(), screenHDp(), cardHeightDp(), navBottomDp())
    }

    private fun applyFloatingPresentation(force: Boolean = false) {
        val floating = prefs.floatingMode
        val wrap = wrapper ?: return
        val view = root ?: return
        if (force || appliedFloating != floating) {
            try {
                val win = window?.window
                if (win == null) {
                    // Settings can flip the pref while the IME window
                    // does not exist yet (onCreateInputView runs before
                    // the window is attached). Marking it applied here
                    // left the window docked-sized around a floating
                    // card and onWindowShown never re-applied it — the
                    // Settings-toggle error (toolbar toggle worked
                    // because the window already existed). Stay
                    // pending; onWindowShown syncs it.
                    appliedFloating = null
                } else {
                    appliedFloating = floating
                    if (floating) {
                        if (Build.VERSION.SDK_INT >= 30)
                            win.setDecorFitsSystemWindows(true)
                        else @Suppress("DEPRECATION")
                            win.decorView.systemUiVisibility =
                                win.decorView.systemUiVisibility and
                                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION.inv()
                        win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT)
                        win.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                        win.decorView.setBackgroundColor(Color.TRANSPARENT)
                        @Suppress("DEPRECATION") win.navigationBarColor = Color.TRANSPARENT
                        val lp = win.attributes
                        lp.format = PixelFormat.TRANSLUCENT
                        lp.gravity = Gravity.TOP or Gravity.START
                        lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND.inv()
                        lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
                        lp.dimAmount = 0f
                        win.attributes = lp
                    } else {
                        // Do NOT draw behind the nav bar. With
                        // decorFits=true the system places the
                        // docked IME window above the nav bar
                        // (v1.97 placement; the original gap was
                        // padding the inset on top of that), so
                        // keys end ~10dp above nav-bar top with
                        // pad 0. decorFits=false (v2 gap fix)
                        // moved the window behind the bar and
                        // made correctness depend entirely on
                        // pad timing/inset reporting — bottom
                        // row overlapped the bar on device.
                        // Measured-overlap pad remains as a
                        // safety net if an OEM extends the
                        // window behind the bar anyway.
                        if (Build.VERSION.SDK_INT >= 30)
                            win.setDecorFitsSystemWindows(true)
                        else @Suppress("DEPRECATION")
                            win.decorView.systemUiVisibility =
                                win.decorView.systemUiVisibility and
                                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION.inv()
                        win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT)
                        win.setBackgroundDrawable(ColorDrawable(palette.background))
                        val lp = win.attributes
                        lp.format = PixelFormat.OPAQUE
                        lp.gravity = Gravity.BOTTOM
                        lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL.inv()
                        win.attributes = lp
                        applyNavigationBarColor()
                    }
                }
            } catch (e: Exception) { appliedFloating = null }
            wrap.setPadding(0, 0, 0,
                if (floating) 0 else dockedNavPaddingPx(wrap))
            logGeometry("modeSwitch")
        }
        wrap.setBackgroundColor(if (floating) Color.TRANSPARENT else palette.background)
        if (floating) {
            view.background = rounded(palette.background, 20)
            view.elevation = dp(12).toFloat()
            view.clipToOutline = true
            positionCard(currentFrame())
            ensureGrips()
        } else {
            view.setBackgroundColor(palette.background)
            view.elevation = 0f
            view.clipToOutline = false
            view.layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            gripLeft?.visibility = View.GONE; gripRight?.visibility = View.GONE
            // Every call, not only mode changes: refresh() and
            // onWindowShown reach here with the mode unchanged,
            // and pad must still be recomputed once placement
            // is final. Posted so bounds are post-layout.
            reapplyDockedNavPadding()
            wrap.post { reapplyDockedNavPadding(); logGeometry("reapply") }
        }
    }

    private fun positionCard(f: FloatingLogic.Frame,
                             heightDp: Int = cardHeightDp()) {
        val view = root ?: return
        view.layoutParams = FrameLayout.LayoutParams(dp(f.widthDp),
            ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply {
            leftMargin = dp(f.xDp); topMargin = dp(f.yDp)
        }
        positionGrips(f, heightDp)
    }

    private fun ensureGrips() {
        val wrap = wrapper ?: return
        if (gripLeft == null) gripLeft = makeGrip(left = true)
        if (gripRight == null) gripRight = makeGrip(left = false)
        // Re-attach if the wrapper was recreated (new input view):
        // grips left on the old wrapper are invisible/untouchable.
        for (g in listOf(gripLeft, gripRight)) {
            if (g != null && g.parent !== wrap) {
                (g.parent as? ViewGroup)?.removeView(g)
                wrap.addView(g)
            }
            g?.visibility = View.VISIBLE
            g?.invalidate() // repaint with current palette
            g?.bringToFront()
        }
        positionGrips(currentFrame())
    }

    private fun positionGrips(f: FloatingLogic.Frame, heightDp: Int = cardHeightDp()) {
        // 40dp touch target, offset 8dp outside the card so key
        // overlap stays at the old 32dp; still inside the +16dp
        // touchable-region padding.
        val top = dp(f.yDp + heightDp - 32)
        fun place(g: View?, leftDp: Int) {
            val lp = g?.layoutParams as? FrameLayout.LayoutParams
            if (lp != null && lp.width == dp(40) && lp.leftMargin == dp(leftDp) &&
                lp.topMargin == top) return // idempotent: no layout loop
            g?.layoutParams = FrameLayout.LayoutParams(dp(40), dp(40),
                Gravity.TOP or Gravity.START).apply {
                leftMargin = dp(leftDp); topMargin = top }
        }
        place(gripLeft, f.xDp - 8)
        place(gripRight, f.xDp + f.widthDp - 32)
    }

    private fun predictedCardHeightDp(): Int = contentHeightDp() + 44 + 48

    /**
     * True live resize: mutate the EXISTING layout in place on every
     * MOVE — content-frame height plus each keyboard row height
     * (same formula buildKeyboard uses, so the refresh on release
     * lands on identical dimensions: no jump). No rebuild, so the
     * grip touch stream is never interrupted; keys are MATCH_PARENT
     * inside their rows and grow/shrink with them. Width is applied
     * by positionCard. No outline, no size label — the keyboard
     * itself is the feedback.
     */
    private fun applyLiveResize(f: FloatingLogic.Frame) {
        positionCard(f, predictedCardHeightDp())
        val frame = contentFrame ?: return
        val h = dp(contentHeightDp())
        if (frame.layoutParams.height != h) {
            frame.layoutParams = frame.layoutParams.apply { height = h }
        }
        if (panel != Panel.KEYBOARD) return // panels fill the frame height
        val board = frame.getChildAt(0) as? LinearLayout ?: return
        if (board.orientation != LinearLayout.VERTICAL || board.childCount == 0) return
        val rowH = dp((panelHeightDp() / board.childCount).coerceAtLeast(38))
        for (i in 0 until board.childCount) {
            val row = board.getChildAt(i)
            val lp = row.layoutParams
            if (lp != null && lp.height != rowH) {
                row.layoutParams = lp.apply { height = rowH }
            }
        }
    }

    private fun makeGrip(left: Boolean): View {
        var startX = 0f; var startY = 0f; var start: FloatingLogic.Frame? = null
        var startCardH = 0
        return object : View(this) {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                val d = resources.displayMetrics.density
                // Small rounded surface tucked into the card corner
                // (grip extends 8dp outside), diagonal lines mirrored.
                val inset = 8f * d; val size = 24f * d
                val l = if (left) inset else width - inset - size
                val t = height - inset - size
                paint.style = Paint.Style.FILL
                paint.color = palette.specialKeyBackground
                canvas.drawRoundRect(l, t, l + size, t + size, 7f * d, 7f * d, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1f * d; paint.color = palette.outline
                canvas.drawRoundRect(l, t, l + size, t + size, 7f * d, 7f * d, paint)
                paint.strokeWidth = 2f * d; paint.strokeCap = Paint.Cap.ROUND
                paint.color = palette.accent
                for (i in 0..2) {
                    val o = (6 + i * 5) * d
                    if (left) canvas.drawLine(l + o, t + size - 5f * d,
                        l + 5f * d, t + size - o, paint)
                    else canvas.drawLine(l + size - o, t + size - 5f * d,
                        l + size - 5f * d, t + size - o, paint)
                }
            }
        }.apply {
            contentDescription = "Resize keyboard"
            setOnTouchListener { v, e ->
                val density = resources.displayMetrics.density
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = e.rawX; startY = e.rawY; start = currentFrame()
                        startCardH = cardHeightDp()
                        resizing = true
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        true }
                    MotionEvent.ACTION_MOVE -> {
                        val from = start ?: return@setOnTouchListener false
                        val dx = kotlin.math.round((e.rawX - startX) / density).toInt()
                        val dy = kotlin.math.round((e.rawY - startY) / density).toInt()
                        // Both axes live on the real keyboard. Scale
                        // math uses the height captured at DOWN: the
                        // card now grows during the gesture, so the
                        // live height would feed back into dy.
                        val f = FloatingLogic.resized(from, dx, left, screenWDp(),
                            screenHDp(), startCardH, navBottomDp(), dyDp = dy)
                        transientFrame = f; applyLiveResize(f); true
                    }
                    MotionEvent.ACTION_UP -> {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        resizing = false
                        val f = transientFrame
                        if (f != null && f != start) { prefs.floatingFrame = f; feedback() }
                        transientFrame = null; start = null
                        refresh() // applies new scale
                        // Reposition AFTER the rebuilt card is measured;
                        // the layout-change listener also covers this.
                        root?.post { if (prefs.floatingMode) ensureGrips() }
                        true
                    }
                    MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        resizing = false
                        transientFrame = null; start = null
                        // Restore original size live, no persist.
                        applyLiveResize(currentFrame()); true
                    }
                    else -> false
                }
            }
        }
    }

    private fun buildFloatingHandle(): View {
        var startX = 0f; var startY = 0f
        var start: FloatingLogic.Frame? = null; var lastTap = 0L
        var dragging = false
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop.toFloat()
        return FrameLayout(this).apply {
            // 44dp touch target (was 24dp — hard to grab); the visible
            // pill stays small and centred, whole strip drags.
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44))
            contentDescription = "Drag to move keyboard. Double tap to reset."
            addView(View(this@LinkaKeyboardService).apply {
                background = rounded(palette.mutedText, 3)
                layoutParams = FrameLayout.LayoutParams(dp(48), dp(5)).apply {
                    gravity = Gravity.CENTER }
            })
            setOnTouchListener { v, e ->
                val density = resources.displayMetrics.density
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = e.rawX; startY = e.rawY; start = currentFrame()
                        dragging = false
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        true }
                    MotionEvent.ACTION_MOVE -> {
                        val from = start ?: return@setOnTouchListener false
                        val dxPx = e.rawX - startX; val dyPx = e.rawY - startY
                        val dist = kotlin.math.hypot(dxPx, dyPx)
                        if (!dragging && dist <= touchSlop) return@setOnTouchListener true
                        dragging = true
                        // Subtract the slop along the drag direction so the
                        // card starts moving from where it sits (no jump),
                        // then tracks the finger 1:1. Position-only update:
                        // no refresh/rebuild during drag.
                        val k = if (dist > 0f) (dist - touchSlop) / dist else 0f
                        val f = FloatingLogic.dragged(from,
                            kotlin.math.round(dxPx * k / density).toInt(),
                            kotlin.math.round(dyPx * k / density).toInt(),
                            screenWDp(), screenHDp(), cardHeightDp(), navBottomDp())
                        transientFrame = f; positionCard(f); true
                    }
                    MotionEvent.ACTION_UP -> {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        val f = transientFrame
                        if (dragging && f != null && f != start) {
                            prefs.floatingFrame = f; feedback()
                        } else if (start != null && !dragging) {
                            val now = System.currentTimeMillis()
                            if (now - lastTap < 350) {
                                prefs.floatingFrame = null; feedback(); refresh()
                                lastTap = 0L
                            } else lastTap = now
                        }
                        transientFrame = null; start = null; dragging = false; true
                    }
                    MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        transientFrame = null; start = null; dragging = false
                        positionCard(currentFrame()); true
                    }
                    else -> false
                }
            }
        }
    }

    private fun toggleFloating() {
        prefs.floatingMode = !prefs.floatingMode
        transientFrame = null

        refresh()
        Toast.makeText(this,
            if (prefs.floatingMode) "Floating keyboard on" else "Floating keyboard off",
            Toast.LENGTH_SHORT).show()
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        if (!prefs.floatingMode) return
        val view = root ?: return
        val winH = window?.window?.decorView?.height?.takeIf { it > 0 }
            ?: resources.displayMetrics.heightPixels
        // App is never resized by the floating card.
        outInsets.contentTopInsets = winH
        outInsets.visibleTopInsets = winH
        val loc = IntArray(2); view.getLocationInWindow(loc)
        val pad = dp(16)
        val rect = if (view.width > 0 && view.height > 0)
            Rect(loc[0] - pad, loc[1] - pad, loc[0] + view.width + pad, loc[1] + view.height + pad)
        else currentFrame().let { Rect(dp(it.xDp) - pad, dp(it.yDp) - pad,
            dp(it.xDp + it.widthDp) + pad, dp(it.yDp + cardHeightDp()) + pad) }
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(rect)
        // In floating mode, long-press alternates are drawn in the
        // full-window overlay and can extend well above the card.
        // Include visible overlay children in the touch region so the
        // user can slide-select options outside the card bounds.
        overlay?.let { over ->
            for (i in 0 until over.childCount) {
                val child = over.getChildAt(i)
                if (child.visibility != View.VISIBLE ||
                    child.width <= 0 || child.height <= 0) continue
                val childLoc = IntArray(2)
                child.getLocationInWindow(childLoc)
                outInsets.touchableRegion.union(Rect(
                    childLoc[0], childLoc[1],
                    childLoc[0] + child.width, childLoc[1] + child.height
                ))
            }
        }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (prefs.floatingMode) {
            transientFrame = null
            refresh()
        } else if (translateCapture && panel == Panel.TRANSLATE) {
            // Recompute the split layout against the new orientation/
            // display bounds while preserving the typed translation text.
            refresh()
        } else wrapper?.post {
            reapplyDockedNavPadding(); logGeometry("configChange")
        }
        logGeometry("configChange")
    }

    /**
     * Paint the phone navigation-bar area with the keyboard
     * background so keyboard + nav bar look like one surface
     * (Gboard-style), in every theme incl. AMOLED/light. Icon
     * contrast follows the palette: light background -> dark nav
     * icons, dark background -> light icons.
     */
    private fun applyNavigationBarColor() {
        try {
            val win = window?.window ?: return
            win.addFlags(WindowManager.LayoutParams
                .FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            win.clearFlags(WindowManager.LayoutParams
                .FLAG_TRANSLUCENT_NAVIGATION)
            @Suppress("DEPRECATION")
            win.navigationBarColor = palette.background
            if (Build.VERSION.SDK_INT >= 29)
                win.isNavigationBarContrastEnforced = false
            win.decorView.setBackgroundColor(palette.background)
            if (Build.VERSION.SDK_INT >= 30) {
                win.insetsController?.setSystemBarsAppearance(
                    if (palette.dark) 0
                    else WindowInsetsController
                        .APPEARANCE_LIGHT_NAVIGATION_BARS,
                    WindowInsetsController
                        .APPEARANCE_LIGHT_NAVIGATION_BARS)
            } else {
                @Suppress("DEPRECATION")
                win.decorView.systemUiVisibility =
                    if (palette.dark)
                        win.decorView.systemUiVisibility and
                            View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
                    else win.decorView.systemUiVisibility or
                        View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
        } catch (e: Exception) { /* nav colour is cosmetic */ }
    }

    private fun applyRootPadding(view: LinearLayout) {
        view.setPadding(dp(BottomRowLogic.ROOT_SIDE_PAD_DP), dp(3),
            dp(BottomRowLogic.ROOT_SIDE_PAD_DP), dp(7))
    }

    private fun incognito(): Boolean = incognitoSession || fieldIncognito

    /** Hourly update check (v2.53): when the keyboard opens and
     *  the last check is over an hour old, check in the background
     *  and post the update notification (Download action) if a
     *  newer build exists. Silent on failure; never blocks typing. */
    private fun maybeHourlyUpdateCheck() {
        // Keep the persisted hourly job alive (no-op if pending)
        // and check now if the hour is up. Stamp-on-success and
        // the in-flight guard live in UpdateNotifier (v2.56).
        UpdateNotifier.scheduleHourly(this)
        FcmUpdates.subscribe(this)
        UpdateNotifier.checkInBackground(this)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        maybeHourlyUpdateCheck()
        // Reopening after a back-hide in the same field restores the
        // preserved panel/search/capture (v2.14); a different field
        // (or a password field) resets as before.
        val startInputType = info?.inputType ?: 0
        val startVariation = startInputType and InputType.TYPE_MASK_VARIATION
        val startIncognito = startVariation ==
                InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            startVariation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            startVariation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            startVariation == InputType.TYPE_NUMBER_VARIATION_PASSWORD ||
            (info?.imeOptions ?: 0) and
                EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        val restorePreserved = BackPreserveLogic.shouldRestore(
            preservedEditorKey,
            BackPreserveLogic.editorKey(
                info?.packageName, info?.fieldId ?: 0, startInputType),
            restarting, startIncognito)
        preservedEditorKey = null
        capsLock = false; ctrlState = 0; altState = 0
        selecting = false
        if (restorePreserved) {
            // Keep panel, emoji/GIF query+results+tab, note/translate
            // capture, language picker and the language they forced.
            shift = Shift.OFF
        } else {
            language = prefs.language
            if (language == "pc" && !prefs.pcLayoutEnabled) language = "en"
            myanmarEState = MyanmarEInputLogic.State()
            myanmarEPreviewActive = false
            emojiSearchMode = false; emojiSearchCapture = false; dictCapture = false
            gifSearchMode = false; gifSearchCapture = false
            clipSearchMode = false; clipSearchCapture = false
            searchKeysCollapsed = false
            panelKeysCollapsed = false
            splitPrevLanguage = null
            langPickerSide = null; setSearchQuery(SearchField.LANG, "")
            panel = Panel.KEYBOARD
            if (noteCapture) saveNoteDraft()
            translateCapture = false
            translateCursorPosition = null
            clearTranslateMyanmarState()
            translateCapturePreview = null
            translateCaptureCount = null
            symbolsLayer = false
            numpadLayer = false
            shift = Shift.OFF
        }
        // Field-aware behaviour (Gboard): password / no-learning fields are
        // incognito; number/phone fields open the pad; email/URL skip
        // autocorrect.
        val inputType = info?.inputType ?: 0
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        val klass = inputType and InputType.TYPE_MASK_CLASS
        fieldIncognito = variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD ||
            (info?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        // Undo history belongs to one field only: a different field
        // (or a password/no-learning field) starts with a clean stack.
        val undoKey = BackPreserveLogic.editorKey(
            info?.packageName, info?.fieldId ?: 0, inputType)
        if (undoKey != undoEditorKey || fieldIncognito) {
            undoStack.clear()
            undoEditorKey = undoKey
        }
        // Some apps expose email fields as plain text input types, so
        // also inspect Android's hint/label/field name. This keeps email
        // fields from receiving sentence capitalization or auto-spacing.
        val fieldText = listOfNotNull(
            info?.hintText?.toString(), info?.label?.toString(),
            info?.fieldName
        ).joinToString(" ").lowercase()
        val emailOrUrlField = Regex("e-?mail|url|web.?address|website")
            .containsMatchIn(fieldText)
        fieldEmail =
            variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
            Regex("e-?mail").containsMatchIn(fieldText)
        fieldNoCorrect = fieldIncognito ||
            variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_URI ||
            emailOrUrlField
        // Login fields: password/email variations, or a hint/label/
        // field name that says so (many apps use plain text fields
        // for usernames). Drives the focus-cycle re-request; the actual
        // credential chips arrive via onInlineSuggestionsResponse.
        fieldLogin = fieldIncognito ||
            variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
            Regex("password|passwd|username|user name|login|sign.in|e-?mail|otp|one.time")
                .containsMatchIn(fieldText)
        // Clear stale chips only when moving to a non-login field.
        // Never age-clear here: the autofill response can arrive
        // before onStartInputView for the same field, and wiping a
        // >3s-old response left the strip empty (v1.40 bug).
        if (!restarting && !fieldLogin && inlineSuggestions.isNotEmpty()) {
            clearInlineChips()
        }
        if (fieldLogin) {
            noteAutofillEvent(
                "login field focused (restarting=" + restarting + ")")
        }
        if (!restorePreserved && language != "pc" &&
            (klass == InputType.TYPE_CLASS_NUMBER ||
            klass == InputType.TYPE_CLASS_PHONE ||
            klass == InputType.TYPE_CLASS_DATETIME)) {
            numpadLayer = true
        }
        if (!incognito()) captureClipboard()
        scheduleClipboardRecheck()
        checkRecentSmsOtp()
        refresh()
        // Show the English Shift state immediately when a new sentence
        // starts, including the first word in an empty text field.
        maybeAutoShift()
    }

    override fun onWindowShown() {
        super.onWindowShown()
        // Window placement is final now; recompute docked pad
        // post-layout even if mode/insets/layout did not change
        // since an early (stale-geometry) pad computation.
        wrapper?.post {
            reapplyDockedNavPadding(); logGeometry("windowShown")
        }
        logGeometry("windowShown")
        if (appliedFloating != prefs.floatingMode) refresh()
        else applyFloatingPresentation()
        // Re-showing for the same field does not re-run
        // onStartInputView, so a photo copied while the keyboard
        // was hidden was never re-checked and no chip appeared.
        if (!incognito()) captureClipboard()
        scheduleClipboardRecheck()
        checkRecentSmsOtp()
        updateSuggestionsSoon()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        hideOverlay()
        stopBackspaceRepeat()
        stopPcRepeat()
        if (listening) speechRecognizer?.cancel()
        listening = false
        offlineVoice?.cancel()
        clearInlineChips()
        fieldLogin = false
        fieldEmail = false
        voiceActive = false
        voicePartial = ""
        lastSelStart = -1; lastSelEnd = -1
        super.onFinishInputView(finishingInput)
    }

    /**
     * Selection actions (v2.38): the host reports every selection
     * change here — selecting text raises the action bar in the
     * suggestion strip, clearing it brings suggestions back. Only a
     * changed range refreshes, so plain cursor moves while typing
     * cost nothing extra.
     */
    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int,
        newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd,
            newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (newSelStart == lastSelStart && newSelEnd == lastSelEnd) return
        val hadSelection = lastSelStart >= 0 && lastSelStart != lastSelEnd
        lastSelStart = newSelStart; lastSelEnd = newSelEnd
        val hasSelection = newSelStart >= 0 && newSelStart != newSelEnd
        // Refresh when a selection appears, moves, or clears. A
        // caret-only move (typing) already refreshes via commit.
        if (hasSelection || hadSelection) updateSuggestionsSoon()
    }

    // ------------------------------------------------- inline autofill
    /**
     * Android 11+ inline autofill: when a login field is focused, the
     * platform asks the keyboard for a request, then hands it chips
     * from the user's chosen autofill service (Bitwarden, Google
     * Password Manager, ...). Linka cannot read any vault itself —
     * it only displays these opaque chips in the suggestion strip;
     * tapping one lets the system fill the field.
     */
    override fun onCreateInlineSuggestionsRequest(
        uiExtras: Bundle
    ): InlineSuggestionsRequest? {
        if (Build.VERSION.SDK_INT < 30) return null
        return try {
            createInlineSuggestionsRequest(uiExtras)
        } catch (e: Exception) {
            // A crash here returns null to the platform, which
            // silently disables inline chips — fall back to a
            // minimal default-style request instead.
            noteAutofillEvent("request FAILED (" + e.message +
                "), using minimal fallback")
            try {
                val height = dp(40)
                val style = UiVersions.newStylesBuilder()
                    .addStyle(InlineSuggestionUi.newStyleBuilder().build())
                    .build()
                val specs = List(6) {
                    InlinePresentationSpec.Builder(
                        Size(0, height),
                        Size(resources.displayMetrics.widthPixels, height)
                    ).setStyle(style).build()
                }
                InlineSuggestionsRequest.Builder(specs)
                    .setMaxSuggestionCount(6).build()
            } catch (e2: Exception) {
                noteAutofillEvent("fallback FAILED (" + e2.message + ")")
                null
            }
        }
    }

    private fun createInlineSuggestionsRequest(
        uiExtras: Bundle
    ): InlineSuggestionsRequest? {
        // Gboard-style request: one presentation spec per suggestion
        // (first spec is used for the pinned password-manager chip),
        // chip height matching the 48dp toolbar strip. Sizes are
        // pixels. The style uses plain colors (no cross-process
        // drawable icon) so every autofill service can render it;
        // any style failure falls back to the default style instead
        // of killing inline suggestions entirely.
        val height = dp(40)
        val maxWidth = resources.displayMetrics.widthPixels
        // Official sample shape: min Size(0, height), max full width.
        fun spec(style: Bundle) = InlinePresentationSpec.Builder(
            Size(0, height), Size(maxWidth, height)
        ).setStyle(style).build()
        val styles = try {
            if (!::prefs.isInitialized) prefs = Prefs(this)
            val pal = Palette.of(prefs, this)
            val chipStyle = ViewStyle.Builder()
                .setBackgroundColor(pal.specialKeyBackground)
                .setPadding(dp(12), 0, dp(12), 0)
                .setLayoutMargin(dp(3), dp(4), dp(3), dp(4))
                .build()
            val style = InlineSuggestionUi.newStyleBuilder()
                .setSingleIconChipStyle(chipStyle)
                .setChipStyle(chipStyle)
                .setTitleStyle(
                    TextViewStyle.Builder()
                        .setTextColor(pal.keyText)
                        .setTextSize(14f).build()
                )
                .setSubtitleStyle(
                    TextViewStyle.Builder()
                        .setTextColor(pal.mutedText)
                        .setTextSize(12f).build()
                )
                .setStartIconStyle(
                    ImageViewStyle.Builder()
                        .setLayoutMargin(0, 0, dp(6), 0).build()
                )
                .setEndIconStyle(
                    ImageViewStyle.Builder()
                        .setLayoutMargin(dp(6), 0, 0, 0).build()
                )
                .build()
            UiVersions.newStylesBuilder().addStyle(style).build()
        } catch (e: Exception) {
            UiVersions.newStylesBuilder()
                .addStyle(InlineSuggestionUi.newStyleBuilder().build())
                .build()
        }
        val specs = List(6) { spec(styles) }
        val serviceOn = try {
            getSystemService(AutofillManager::class.java)
                ?.hasEnabledAutofillServices() == true
        } catch (e: Exception) { false }
        noteAutofillEvent(
            "request created (max 6, autofill service " +
                (if (serviceOn) "enabled" else "NOT enabled") +
                ", uiExtras=" + uiExtras.keySet().joinToString(",") + ")")
        return InlineSuggestionsRequest.Builder(specs)
            .setMaxSuggestionCount(6)
            .build()
    }

    override fun onInlineSuggestionsResponse(
        response: InlineSuggestionsResponse
    ): Boolean {
        if (Build.VERSION.SDK_INT < 30) return false
        // Pinned (e.g. the password-manager action chip) first.
        val incoming = response.inlineSuggestions
            .sortedByDescending { it.info.isPinned }
        inlineSuggestions = incoming
        inlineViews = emptyList()
        inlineGeneration++
        inlineResponseAtMs = System.currentTimeMillis()
        noteAutofillEvent(
            "response: " + inlineSuggestions.size + " chip(s), pinned=" +
                inlineSuggestions.count { it.info.isPinned })
        if (incoming.isEmpty()) {
            // Empty responses are normal while the user edits a login
            // field and no saved credential matches the current value.
            // Remove only our stale chip row. Never send Tab/Shift+Tab
            // or otherwise change the editor's selection/focus here.
            removeAutofillRow()
            updateSuggestions()
            // Returning false lets Android show its standard Autofill
            // dropdown when the service has one.
            return false
        }
        // Dedicated row above the keyboard. Do NOT rebuild the
        // toolbar / suggestion strip around the chips: rebuilding
        // detached and re-attached the chip surfaces, blanking them.
        // Drop the old row first: reusing its inner layout left the
        // previous chips attached and the new ones were added on
        // top of them (duplicates, stale surfaces).
        removeAutofillRow()
        ensureAutofillRow()
        inflateInlineChips()
        updateSuggestions()
        return true
    }

    /** Remove chips + row (field change / empty response / finish). */
    private fun clearInlineChips() {
        inlineSuggestions = emptyList()
        inlineViews = emptyList()
        inlineGeneration++
        removeAutofillRow()
    }

    private fun removeAutofillRow() {
        autofillRow?.let { (it.parent as? ViewGroup)?.removeView(it) }
        autofillRow = null
        autofillRowInner = null
    }

    /**
     * Dedicated autofill row between toolbar and keyboard, present
     * only while chips exist. It is inserted once and never rebuilt
     * by refreshToolbar()/updateSuggestions(), so chip surfaces are
     * never detached while showing.
     */
    private fun ensureAutofillRow(): LinearLayout? {
        val view = root ?: return null
        val existing = autofillRow
        if (existing != null && existing.parent === view) {
            existing.visibility = View.VISIBLE
            return autofillRowInner
        }
        // Row was detached by a full refresh(): its chip views are
        // stale surfaces, discard them so they re-inflate fresh.
        if (existing != null) {
            inlineViews = emptyList()
            inlineInflatedFor = -1
        }
        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), 0)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val row = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(palette.background)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48))
            addView(inner)
        }
        autofillRow = row
        autofillRowInner = inner
        // Directly under the toolbar, above the keyboard: index 1
        // docked, index 2 floating (drag handle sits above the
        // toolbar there) — v2.45 audit.
        view.addView(row, minOf(
            ToolbarStripLogic.autofillRowIndex(prefs.floatingMode),
            view.childCount))
        return inner
    }

    /** Inflate each chip once and attach it to the dedicated row. */
    private fun inflateInlineChips() {
        if (Build.VERSION.SDK_INT < 30) return
        if (inlineInflatedFor == inlineGeneration) return
        val inner = ensureAutofillRow() ?: return
        inlineInflatedFor = inlineGeneration
        val generation = inlineGeneration
        val views = arrayOfNulls<View>(inlineSuggestions.size)
        inlineSuggestions.forEachIndexed { index, suggestion ->
            // Exact size: the surface has no intrinsic size, so
            // WRAP_CONTENT measures 0px (v1.42 bug).
            val chipWidth = if (suggestion.info.isPinned) dp(72)
                else minOf(dp(280),
                    (resources.displayMetrics.widthPixels * 0.62f).toInt())
            try {
                suggestion.inflate(
                    this,
                    Size(chipWidth, dp(40)),
                    mainExecutor
                ) { view ->
                    if (generation != inlineGeneration) return@inflate
                    val target = autofillRowInner ?: return@inflate
                    if (target !== inner) return@inflate
                    view.visibility = View.VISIBLE
                    view.minimumWidth = chipWidth
                    view.minimumHeight = dp(40)
                    view.layoutParams = LinearLayout.LayoutParams(
                        chipWidth, dp(40)
                    ).apply { setMargins(dp(3), dp(4), dp(3), dp(4)) }
                    // Attach exactly once, in response order. Never
                    // remove/re-add this view afterwards.
                    target.addView(view, minOf(index, target.childCount))
                    views[index] = view
                    inlineViews = views.filterNotNull()
                    noteAutofillEvent(
                        "chip inflated " + inlineViews.size + "/" +
                            inlineSuggestions.size)
                    if (inlineShownLoggedFor != generation) {
                        inlineShownLoggedFor = generation
                        view.post {
                            noteAutofillEvent(
                                "chip shown " + view.width + "x" +
                                    view.height + "px attached=" +
                                    view.isAttachedToWindow +
                                    " rowChildren=" + target.childCount)
                        }
                    }
                }
            } catch (e: Exception) {
                noteAutofillEvent("chip inflate failed: " + e.message)
            }
        }
    }

    /** Diagnostic shown in Settings → Privacy (no credential data).
     *  Keeps the last 8 timestamped events so users can share one
     *  screenshot that shows exactly where the flow stops:
     *  login field -> request created -> response N chips ->
     *  chip inflated. */
    private fun noteAutofillEvent(event: String) {
        try {
            val prefs = getSharedPreferences("linka", MODE_PRIVATE)
            val time = java.text.SimpleDateFormat(
                "HH:mm:ss", java.util.Locale.US
            ).format(java.util.Date())
            val old = prefs.getString("autofill_log", "") ?: ""
            val lines = (old.split("\n").filter { it.isNotBlank() } +
                "$time $event").takeLast(8)
            prefs.edit()
                .putString("autofill_event", event)
                .putString("autofill_log", lines.joinToString("\n"))
                .apply()
        } catch (e: Exception) { /* diagnostics only */ }
    }

    /** Rebuilds toolbar + current panel (theme/prefs may have changed). */
    private fun refresh() {
        val view = root ?: return
        palette = Palette.of(prefs, this)
        view.setBackgroundColor(palette.background)
        (view.parent as? View)?.setBackgroundColor(
            if (prefs.floatingMode) Color.TRANSPARENT else palette.background)
        if (!prefs.floatingMode) applyNavigationBarColor()
        applyRootPadding(view)
        hideOverlay()
        // Never detach the autofill row: chip views are
        // SurfaceControlViewHost surfaces and detaching one kills it
        // for good (re-attaching shows blank, re-inflating the same
        // InlineSuggestion does not revive it). Language/layout
        // switches go through refresh(), so removeAllViews() here
        // made password chips vanish on every language switch.
        // Remove everything EXCEPT the row; buildInto() inserts the
        // new toolbar above it and the content frame below it.
        val row = autofillRow
        for (i in view.childCount - 1 downTo 0) {
            if (view.getChildAt(i) !== row) view.removeViewAt(i)
        }
        if (row != null && row.parent === view) {
            row.setBackgroundColor(palette.background)
            noteAutofillEvent("refresh kept chips (language/layout switch)")
        }
        buildInto(view)
        applyFloatingPresentation()
    }

    private fun buildInto(view: LinearLayout) {
        // Index 0: above a preserved autofill row, if any.
        val toolbar = buildToolbar()
        toolbarView = toolbar
        view.addView(toolbar, 0)
        if (prefs.floatingMode) view.addView(buildFloatingHandle(), 0)
        if (inlineSuggestions.isNotEmpty() &&
            Build.VERSION.SDK_INT >= 30) {
            // Full rebuild detached the old row/chips; ensureAutofillRow
            // discards stale surfaces and inflate creates fresh ones.
            ensureAutofillRow()
            inflateInlineChips()
        }
        val frame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(contentHeightDp())
            )
        }
        contentFrame = frame
        view.addView(frame)
        showPanel(panel)
        updateSuggestions()
    }

    private fun pcMode(): Boolean =
        PcToggleLogic.isOn(language, prefs.pcLayoutEnabled)

    /**
     * Toolbar PC button (v1.91): one tap turns the PC board on/off
     * from wherever the button lives (pinned main row or ⋯).
     * Turning on enables the layout even if the globe cycle had it
     * switched off in Settings; turning off returns to the language
     * in use before PC (English or မြန်မာ, remembered in Prefs so it
     * survives a keyboard restart while PC is up).
     */
    private fun togglePcLayout() {
        val from = language
        val next = PcToggleLogic.toggledLanguage(
            language, prefs.pcLayoutEnabled, prefs.pcReturnLanguage)
        if (next == "pc") {
            PcToggleLogic.rememberReturn(language)?.let {
                prefs.pcReturnLanguage = it
            }
        }
        // Off removes the layout's active state entirely (v1.94,
        // ): pcLayoutEnabled=false, so PC also leaves the globe
        // cycle and the Settings switch shows off. On re-enables.
        prefs.pcLayoutEnabled = PcToggleLogic.layoutEnabledAfter(next)
        language = next
        prefs.language = language
        symbolsLayer = false; numpadLayer = false; moreSymbolsLayer = false
        shift = Shift.OFF; capsLock = false; ctrlState = 0; altState = 0
        // The open tool panel stays open (v2.37, same rule as the
        // globe/flick language switch): refresh() rebuilds it with
        // the PC/normal keys under it, capture modes (emoji/GIF
        // search, dictionary, notepad editor, translate, language
        // picker) and their queries/drafts survive. Two guards from
        // the v1.92 "PC button did nothing" fix remain: the explicit
        // toggle wins over the forced-English search restore, and
        // collapsed search keys expand so the new board is visible.
        splitPrevLanguage = null
        searchKeysCollapsed = false
        if (panel != Panel.EDIT) selecting = false

        // Diagnostic (Settings -> Appearance) + visible feedback, so
        // a tap that registers can never look like a dead button.
        prefs.lastPcEvent = PcToggleLogic.eventLabel(from, next)
        refresh()
        Toast.makeText(this,
            if (next == "pc") "PC layout on" else "PC layout off",
            Toast.LENGTH_SHORT).show()
    }

    private fun panelHeightDp(): Int {
        if (pcMode()) {
            // 6 rows, or 7 with the F1-F12 row. Keys are smaller than the
            // phone layouts so the full PC board fits portrait, and
            // shorter still in landscape where vertical space is tight.
            val rows = if (prefs.pcFunctionRow) 7 else 6
            val landscape = resources.configuration.orientation ==
                android.content.res.Configuration.ORIENTATION_LANDSCAPE
            val rowDp = if (landscape) 36
                else (prefs.keyHeightDp * 0.78f).toInt().coerceIn(40, 48)
            return KeyboardCustomizerLogic.panelHeightDp(
                rows * rowDp, prefs.customizerMetrics, prefs.floatingMode)
        }
        // Myanmar is 4 letter rows + bottom row; English gains its 5th
        // row only with the number-row setting.
        val base = (prefs.keyHeightDp *
            if (prefs.numberRow || language == "my") 5.25f else 4.35f)
        // Floating keeps its frame scale; the customizer overall
        // height percent is docked-only (never resizes the card).
        return if (prefs.floatingMode)
            (base * currentFrame().scalePercent / 100f).toInt()
        else KeyboardCustomizerLogic.panelHeightDp(
            base.toInt(), prefs.customizerMetrics, floating = false)
    }

    // Emoji/GIF panel height: user-resizable via the drag handle at the
    // top of the panel (persisted); 0 pref = same height as keyboard.
    private fun emojiPanelMinDp(): Int = 180

    private fun emojiPanelMaxDp(): Int {
        val screenDp = (resources.displayMetrics.heightPixels /
            resources.displayMetrics.density).toInt()
        return (screenDp * 0.78f).toInt().coerceIn(320, 700)
    }

    private fun emojiPanelHeightDp(): Int {
        val saved = prefs.emojiPanelHeightDp
        return if (saved <= 0) panelHeightDp()
            else saved.coerceIn(emojiPanelMinDp(), emojiPanelMaxDp())
    }

    /**
     * Safe vertical space available to a docked IME, in dp. Use the
     * maximum display bounds rather than the app's visible frame: the
     * latter changes as the IME opens and would feed back into sizing.
     */
    private fun dockedSafeHeightDp(): Int {
        val density = resources.displayMetrics.density
        var screenHeightPx = resources.displayMetrics.heightPixels
        var statusTopPx = 0
        var bottomInsetPx = navInsetPx
        val insets = window?.window?.decorView?.rootWindowInsets
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val wm = getSystemService(WindowManager::class.java)
                if (wm != null) {
                    screenHeightPx = maxOf(
                        screenHeightPx, wm.maximumWindowMetrics.bounds.height())
                }
                if (insets != null) {
                    statusTopPx = insets.getInsetsIgnoringVisibility(
                        WindowInsets.Type.statusBars()).top
                    val nav = insets.getInsetsIgnoringVisibility(
                        WindowInsets.Type.navigationBars()).bottom
                    val gestures = insets.getInsetsIgnoringVisibility(
                        WindowInsets.Type.mandatorySystemGestures()).bottom
                    val tappable = insets.getInsetsIgnoringVisibility(
                        WindowInsets.Type.tappableElement()).bottom
                    bottomInsetPx = maxOf(bottomInsetPx, nav, gestures, tappable)
                }
            } catch (e: Exception) {
                // Display metrics and the last applied inset remain safe fallbacks.
            }
        } else if (insets != null) {
            @Suppress("DEPRECATION")
            statusTopPx = insets.systemWindowInsetTop
            @Suppress("DEPRECATION")
            bottomInsetPx = maxOf(bottomInsetPx, insets.systemWindowInsetBottom)
        }
        if (bottomInsetPx <= 0) {
            val id = resources.getIdentifier(
                "navigation_bar_height", "dimen", "android")
            if (id != 0) bottomInsetPx = resources.getDimensionPixelSize(id)
        }
        return ((screenHeightPx - statusTopPx - bottomInsetPx) / density)
            .toInt().coerceAtLeast(0)
    }

    /**
     * The unified Translate composer reserves its header, provider selector,
     * language row and input editor above the keyboard.
     */
    private fun translateCaptureKeyboardHeightDp(): Int {
        val preferred = panelHeightDp()
        if (prefs.floatingMode) return preferred
        val autofillHeight = if (autofillRow?.parent === root &&
            autofillRow?.visibility == View.VISIBLE) 48 else 0
        // Reserve the unified Translate composer above the keyboard.
        val available = dockedSafeHeightDp() - 10 - autofillHeight - 340
        val minimum = currentRows().size * 24
        return minOf(preferred, available.coerceAtLeast(minimum))
    }

    /**
     * Largest emoji/GIF search results height that fits the screen
     * in the current state (v2.16): expanded keys leave less room
     * than the collapsed show-keyboard bar.
     */
    private fun searchResultsMaxDp(): Int {
        val screenDp = (resources.displayMetrics.heightPixels /
            resources.displayMetrics.density).toInt()
        val available = if (prefs.floatingMode)
            (screenDp * 0.86f).toInt() - 44
        else dockedSafeHeightDp()
        val autofillHeight = if (autofillRow?.parent === root &&
            autofillRow?.visibility == View.VISIBLE) 48 else 0
        return BackPreserveLogic.searchResultsMaxDp(
            available - autofillHeight, toolbarStripHeightDp(),
            panelHeightDp(), searchKeysCollapsed)
    }

    /** Persisted search results height, clamped to what fits now. */
    private fun searchResultsHeightDp(): Int =
        BackPreserveLogic.clampedSearchResultsHeightDp(
            prefs.searchResultsHeightDp, searchResultsMaxDp())

    /**
     * Height of the content frame for the currently shown panel.
     * Adjustable tool panels (v2.61) add their drag-handle strip
     * plus the per-panel saved height delta on top of the default;
     * the main keyboard and emoji panel are unchanged.
     */
    private fun contentHeightDp(): Int {
        val default = defaultContentHeightDp()
        if (!PanelHeightLogic.isAdjustable(panel)) return default
        return PanelHeightLogic.totalHeightDp(
            default, prefs.panelHeightDeltaDp(panel),
            emojiPanelMaxDp())
    }

    /** Default (pre-drag) content height for the current panel. */
    private fun defaultContentHeightDp(): Int = when {
        // Emoji/GIF search split: drag handle + field + chips +
        // adjustable results above a full keyboard (or, collapsed,
        // a slim show-keyboard bar).
        panel == Panel.EMOJI && (emojiSearchMode || gifSearchMode) ->
            BackPreserveLogic.searchContentHeightDp(
                panelHeightDp(), searchKeysCollapsed,
                searchResultsHeightDp())
        // Language picker split: field + list above a full keyboard.
        panel == Panel.TRANSLATE && langPickerSide != null ->
            (if (panelKeysCollapsed)
                BackPreserveLogic.SEARCH_SHOW_BAR_DP
             else panelHeightDp()) + 46 + 252
        // One Translate composer above the keyboard.
        panel == Panel.TRANSLATE && translateCapture ->
            (if (panelKeysCollapsed)
                BackPreserveLogic.SEARCH_SHOW_BAR_DP
             else translateCaptureKeyboardHeightDp()) + 340
        panel == Panel.EMOJI -> emojiPanelHeightDp()
        // Notepad editor: header + preview + actions above the keys.
        panel == Panel.NOTEPAD && noteCapture ->
            (if (panelKeysCollapsed)
                BackPreserveLogic.SEARCH_SHOW_BAR_DP
             else panelHeightDp()) + 176
        // Dictionary: search + entry above the keys.
        panel == Panel.DICTIONARY ->
            (if (panelKeysCollapsed)
                BackPreserveLogic.SEARCH_SHOW_BAR_DP
             else panelHeightDp()) + 264
        // Clipboard search: header + field + filtered list above
        // the keys (v2.73). Without search it is a full panel.
        panel == Panel.CLIPBOARD && clipSearchMode ->
            (if (panelKeysCollapsed)
                BackPreserveLogic.SEARCH_SHOW_BAR_DP
             else panelHeightDp()) + 300
        // Calculator: header + expression + preview sit above 5 key
        // rows; at plain keyboard height each row shrank to ~35dp
        // (keys looked squashed, v2.51 screenshot). Extra height
        // brings rows back to normal key height; less in landscape
        // where vertical space is tight.
        panel == Panel.CALCULATOR -> panelHeightDp() +
            if (resources.configuration.orientation ==
                android.content.res.Configuration.ORIENTATION_LANDSCAPE)
                28 else 84
        // Unit converter: header + 3 chip rows + value/result sit
        // above 4 keypad rows; same extra-height treatment.
        panel == Panel.UNITS -> panelHeightDp() +
            if (resources.configuration.orientation ==
                android.content.res.Configuration.ORIENTATION_LANDSCAPE)
                28 else 84
        else -> panelHeightDp()
    }

    /**
     * Drag handle at the top of a panel: drag up/down to resize
     * (height persists), double-tap to reset. Three modes: emoji
     * panel (absolute height pref), emoji/GIF search
     * ([searchResults] — only the results area grows/shrinks,
     * header/chips/keys keep their height), and any adjustable
     * tool panel ([panel] — per-panel height delta, v2.61). The
     * main keyboard never gets one (docked drag bar removed v2.44).
     */
    private fun buildPanelDragHandle(
        searchResults: Boolean = false,
        panel: Panel? = null
    ): View {
        val handle = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(BackPreserveLogic.SEARCH_HANDLE_DP)
            )
            contentDescription = if (searchResults)
                "Drag to resize search results. Double tap to reset height."
            else "Drag to resize panel. Double tap to reset height."
            // WMKeyboard bar look (v2.62): short 36x4 pill, muted
            // at half alpha, centred in a slim 16dp band; the whole
            // band is the drag target.
            addView(View(this@LinkaKeyboardService).apply {
                background = rounded(
                    Color.argb(128, Color.red(palette.mutedText),
                        Color.green(palette.mutedText),
                        Color.blue(palette.mutedText)), 2)
                layoutParams = FrameLayout.LayoutParams(dp(36), dp(4)).apply {
                    gravity = Gravity.CENTER
                }
            })
        }
        var startRawY = 0f
        var startHeightPx = 0
        var lastHeightPx = 0
        var minHeightPx = 0
        var maxHeightPx = 0
        var lastTapMs = 0L
        var moved = false
        // Shared bounds/persist for drag + TalkBack step actions.
        fun minTotalDp(): Int = when {
            searchResults -> {
                val overhead = BackPreserveLogic.SEARCH_HANDLE_DP +
                    BackPreserveLogic.SEARCH_HEADER_DP +
                    BackPreserveLogic.SEARCH_CHIPS_DP +
                    if (searchKeysCollapsed)
                        BackPreserveLogic.SEARCH_SHOW_BAR_DP
                    else panelHeightDp()
                overhead + BackPreserveLogic.SEARCH_RESULTS_MIN_DP
            }
            panel != null ->
                PanelHeightLogic.minTotalDp(defaultContentHeightDp())
            else -> emojiPanelMinDp()
        }
        fun maxTotalDp(): Int = when {
            searchResults -> {
                val overhead = BackPreserveLogic.SEARCH_HANDLE_DP +
                    BackPreserveLogic.SEARCH_HEADER_DP +
                    BackPreserveLogic.SEARCH_CHIPS_DP +
                    if (searchKeysCollapsed)
                        BackPreserveLogic.SEARCH_SHOW_BAR_DP
                    else panelHeightDp()
                overhead + searchResultsMaxDp()
            }
            panel != null -> PanelHeightLogic.maxTotalDp(
                defaultContentHeightDp(), emojiPanelMaxDp())
            else -> emojiPanelMaxDp()
        }
        fun persistTotal(heightDp: Int) {
            when {
                searchResults -> {
                    val overhead = BackPreserveLogic.SEARCH_HANDLE_DP +
                        BackPreserveLogic.SEARCH_HEADER_DP +
                        BackPreserveLogic.SEARCH_CHIPS_DP +
                        if (searchKeysCollapsed)
                            BackPreserveLogic.SEARCH_SHOW_BAR_DP
                        else panelHeightDp()
                    prefs.searchResultsHeightDp = heightDp - overhead
                }
                panel != null -> prefs.setPanelHeightDeltaDp(panel,
                    PanelHeightLogic.deltaForTotal(
                        defaultContentHeightDp(), heightDp))
                else -> prefs.emojiPanelHeightDp = heightDp
            }
        }
        // TalkBack (WM style): Make taller / Make shorter, a
        // 48dp step at a time, in place of the drag.
        handle.accessibilityDelegate =
            object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(
                    host: View, info: AccessibilityNodeInfo
                ) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.addAction(AccessibilityNodeInfo
                        .AccessibilityAction(
                            R.id.panel_make_taller,
                            "Make the panel taller"))
                    info.addAction(AccessibilityNodeInfo
                        .AccessibilityAction(
                            R.id.panel_make_shorter,
                            "Make the panel shorter"))
                }
                override fun performAccessibilityAction(
                    host: View, action: Int, args: Bundle?
                ): Boolean {
                    val step = when (action) {
                        R.id.panel_make_taller -> 48
                        R.id.panel_make_shorter -> -48
                        else -> return super.performAccessibilityAction(
                            host, action, args)
                    }
                    val total = (contentHeightDp() + step)
                        .coerceIn(minTotalDp(), maxTotalDp())
                    persistTotal(total)
                    contentFrame?.let { frame ->
                        frame.layoutParams = frame.layoutParams.apply {
                            height = dp(contentHeightDp())
                        }
                        frame.requestLayout()
                    }
                    feedback()
                    return true
                }
            }
        handle.setOnTouchListener { view, event ->
            val frame = contentFrame ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.parent?.requestDisallowInterceptTouchEvent(true)
                    startRawY = event.rawY
                    startHeightPx = frame.height.takeIf { it > 0 }
                        ?: dp(contentHeightDp())
                    lastHeightPx = startHeightPx
                    minHeightPx = dp(minTotalDp())
                    maxHeightPx = dp(maxTotalDp())
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val deltaPx = (startRawY - event.rawY).toInt()
                    if (kotlin.math.abs(deltaPx) > dp(4)) moved = true
                    lastHeightPx = (startHeightPx + deltaPx)
                        .coerceIn(minHeightPx, maxHeightPx)
                    frame.layoutParams = frame.layoutParams.apply {
                        height = lastHeightPx
                    }
                    frame.requestLayout()
                    true
                }
                MotionEvent.ACTION_UP -> {
                    view.parent?.requestDisallowInterceptTouchEvent(false)
                    if (moved) {
                        // Persist in dp so it survives rotation/reopen.
                        val heightDp = (lastHeightPx /
                            resources.displayMetrics.density).toInt()
                        persistTotal(heightDp)
                        feedback()
                    } else {
                        val now = System.currentTimeMillis()
                        if (now - lastTapMs < 350) {
                            // Double-tap: back to the default height.
                            if (searchResults)
                                prefs.searchResultsHeightDp = 0
                            else if (panel != null)
                                prefs.setPanelHeightDeltaDp(panel, 0)
                            else prefs.emojiPanelHeightDp = 0
                            frame.layoutParams = frame.layoutParams.apply {
                                height = dp(contentHeightDp())
                            }
                            frame.requestLayout()
                            feedback()
                            lastTapMs = 0L
                        } else {
                            lastTapMs = now
                        }
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    view.parent?.requestDisallowInterceptTouchEvent(false)
                    // Cancelled drag: restore, persist nothing.
                    frame.layoutParams = frame.layoutParams.apply {
                        height = startHeightPx
                    }
                    frame.requestLayout()
                    true
                }
                else -> false
            }
        }
        return handle
    }

    // --------------------------------------------------------------- toolbar
    /**
     * Gboard-style toolbar: only the everyday tools stay visible
     * (Clipboard / Edit / AI / Voice) so the suggestion strip — and the
     * Quick Paste chip inside it — always has room and never clips.
     * Everything else (Saved, Read aloud, Settings, Hide) lives
     * (Emoji is NOT here: the bottom-row emoji key already opens it,
     * so an overflow copy was a duplicate button.)
     * behind the ⋯ button in a labeled expanded row, shown only while
     * expanded so keyboard height is unchanged the rest of the time.
     */
    /** Fixed strip height for BOTH states (tools / suggestions) so
     *  the toolbar never changes size when typing starts or ends,
     *  whatever the icon size or pinned-tool count (8 included). */
    private fun toolbarStripHeightDp(): Int =
        // Keep the toolbar comfortable to tap at the default icon size.
        // Icon + vertical breathing room + margins fit without clipping.
        maxOf(48, prefs.toolbarIconSizeDp + 24)

    private fun buildToolbar(): View {
        // The live Translate editor has its own Done/Cancel controls.
        // Hide the normal toolbar while composing so the editor and
        // keyboard can fit inside the docked safe display area.
        if (translateCapture || noteCapture) {
            // No strip in capture: drop stale references to the
            // previous toolbar's suggestion bar / tool views so
            // updateSuggestions() and the hide animation can never
            // act on detached views (v2.45 audit).
            suggestionBar = null
            suggestionScroll = null
            selectionBarActive = false
            toolbarToolViews = emptyList()
            toolbarTypingState = false
            toolbarToolsHidden = false
            toolbarUserUnhidden = false
            return View(this).apply {
            tag = toolbarTag
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0)
            }
        }
        val container = LinearLayout(this).apply {
            tag = toolbarTag
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), 0, dp(6), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(toolbarStripHeightDp())
            )
        }
        // While voice typing, every other toolbar item hides — the
        // waveform fills the whole toolbar width with Stop pinned at
        // the right over it (Gboard-style), so nothing else can be
        // tapped by accident mid-dictation.
        if (voiceActive) {
            suggestionBar = null
            suggestionScroll = null
            selectionBarActive = false
            toolbarToolViews = emptyList()
            toolbarTypingState = false
            toolbarToolsHidden = false
            toolbarUserUnhidden = false
            container.addView(buildVoiceToolbar())
            return container
        }
        // Autofill chips live in their own dedicated row below the
        // toolbar, so tool icons stay visible here.
        // Up to 8 pinned tools + ⋯ must fit one row: shrink each
        // button slot when needed (44dp default, ~36dp at 8 tools
        // on a 360dp screen) instead of clipping the last tools.
        // Main row = exactly the pinned tools (v1.95): PC is a
        // normal pin-able tool, in ⋯ until the user pins it.
        val mainRowIds = PcToggleLogic.mainRowToolIds(
            prefs.toolbarTools, Prefs.MAX_TOOLBAR_TOOLS)
        val pinnedCount = mainRowIds.size
        val screenDp = resources.displayMetrics.widthPixels /
            resources.displayMetrics.density
        // Fit the width actually available: the floating card is
        // narrower than the screen, and sizing from the screen
        // clipped ⋯ / squeezed suggestions there (v2.45 audit).
        val availableDp = if (prefs.floatingMode)
            currentFrame().widthDp.toFloat() else screenDp
        val typing = isTypingToken()
        // Selection actions own the whole strip (v2.46, Han: show
        // the full action items like suggestion text): pinned
        // tools used to stay visible and squeeze the action chips
        // into the leftover width, hiding most of them off-scroll.
        val selectionBar = selectionActionsWillShow()
        selectionBarActive = selectionBar
        toolbarButtonDp = ToolbarStripLogic.buttonDp(
            availableDp.toInt(), pinnedCount, typing,
            prefs.toolbarIconSizeDp)
        val toolViews = mutableListOf<View>()
        if (typing) {
            lateinit var visibilityToggle: View
            visibilityToggle = toolbarButton(
                if (toolbarUserUnhidden) Icon.CHEVRONS_LEFT else Icon.CHEVRONS_RIGHT,
                if (toolbarUserUnhidden) "Hide pinned tools" else "Unhide pinned tools",
                null, false,
                onClick = {
                    toolbarUserUnhidden = !toolbarUserUnhidden
                    toolbarToolsHidden = !toolbarUserUnhidden
                    animateToolbarToolsVisibility(toolbarToolsHidden)
                    (visibilityToggle as? IconView)?.setIcon(
                        if (toolbarUserUnhidden) Icon.CHEVRONS_LEFT else Icon.CHEVRONS_RIGHT,
                        palette.keyText)
                    visibilityToggle.contentDescription =
                        if (toolbarUserUnhidden) "Hide pinned tools" else "Unhide pinned tools"
                },
                refreshAfterClick = false
            )
            visibilityToggle.tag = "toolbar_visibility"
            row.addView(visibilityToggle)
        }
        for (tool in if (selectionBar) emptyList()
            else toolbarCatalog().filter { it.id in mainRowIds }
            .sortedBy { mainRowIds.indexOf(it.id) }) {
            val button = toolbarButton(tool.icon, tool.label, tool.panel,
                tool.isActive(panel), tool.action,
                solidActive = tool.id == PcToggleLogic.TOOL_ID,
                toolId = tool.id)
            button.tag = tool.id
            toolViews.add(button)
            row.addView(button)
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        suggestionBar = bar
        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            // Fading edge hints there are more chips to scroll to.
            isHorizontalFadingEdgeEnabled = true
            setFadingEdgeLength(dp(24))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            addView(bar)
        }
        suggestionScroll = scroll
        row.addView(scroll)
        val more = moreButton()
        more.tag = "more"
        row.addView(more)
        toolbarToolViews = toolViews
        // Keep the state in sync with the separate left-side control
        // built above; typing transitions rebuild only to add/remove it.
        toolbarTypingState = typing
        if (!typing) toolbarUserUnhidden = false
        toolbarToolsHidden = typing && !toolbarUserUnhidden
        applyToolbarToolsVisibility()
        container.addView(row)
        // More tools open inside the keyboard content frame, never here.
        return container
    }

    /**
     * Voice toolbar: waveform spans the full toolbar width, the live
     * transcript overlays it (never shrinking the wave), and Stop is
     * pinned fixed at the right edge on top of the wave.
     */
    private fun buildVoiceToolbar(): View {
        val frame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(toolbarStripHeightDp())
            )
        }
        val providerLabel = when {
            language == "my" && prefs.geminiApiKey.isBlank() ->
                "ON-DEVICE · MYANMAR"
            prefs.geminiApiKey.isNotBlank() ->
                "CLOUD · GOOGLE GEMINI"
            else -> "SYSTEM SPEECH SERVICE"
        }
        val providerBadge = TextView(this).apply {
            text = providerLabel
            textSize = 9f
            letterSpacing = 0.04f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(palette.onAccentContainer)
            background = rounded(palette.accentContainer, 8)
            setPadding(dp(7), dp(3), dp(7), dp(3))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply { setMargins(dp(10), dp(2), 0, 0) }
        }
        val wave = VoiceWaveView(this).apply {
            barColor = palette.accent
            level = voiceLevel
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        voiceWave = wave
        frame.addView(wave)
        val transcript = TextView(this).apply {
            text = voicePartial.ifEmpty { voiceStatus.ifEmpty { "Listening…" } }
            contentDescription = voicePartial.ifEmpty { voiceStatus.ifEmpty { "Voice input is listening" } }
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(palette.keyText)
            gravity = Gravity.CENTER_VERTICAL
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.START
            // Translucent band so text stays readable over the wave
            // while the wave still shows above/below it, full width.
            background = rounded(
                (palette.background and 0x00FFFFFF) or (0xC8 shl 24), 12
            )
            setPadding(dp(16), dp(4), dp(100), dp(4))
            visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL or Gravity.START
            ).apply { setMargins(dp(8), 0, dp(8), 0) }
        }
        voiceTranscript = transcript
        frame.addView(transcript)
        frame.addView(providerBadge)
        val stop = IconView(
            this, Icon.STOP, palette.onAccentContainer,
            PanelMetrics.PANEL_ICON_DP
        ).apply {
            contentDescription = "Stop voice input"
            background = rounded(palette.accentContainer, 18)
            elevation = dp(2).toFloat()
            layoutParams = FrameLayout.LayoutParams(
                dp(52), dp(36),
                Gravity.END or Gravity.CENTER_VERTICAL
            ).apply { setMargins(0, 0, dp(8), 0) }
            attachPressEffect(this)
            setOnClickListener { feedback(); startVoice() }
        }
        frame.addView(stop)
        return frame
    }

    private data class ToolbarTool(
        val id: String, val label: String, val icon: Icon,
        val panel: Panel?, val active: (() -> Boolean)? = null,
        val action: (() -> Unit)? = null) {

        /** Highlighted in the main row / ⋯ grid / ⋯ button. */
        fun isActive(currentPanel: Panel): Boolean =
            active?.invoke() ?: (panel != null && panel == currentPanel)
    }

    /** Every customizable toolbar tool (Settings → Appearance picks/order). */
    private fun toolbarCatalog(): List<ToolbarTool> = listOf(
        ToolbarTool("clipboard", "Clipboard", Icon.CLIPBOARD, Panel.CLIPBOARD),
        ToolbarTool("edit", "Text editing", Icon.EDIT, Panel.EDIT),
        ToolbarTool("ai", "AI", Icon.SPARKLE, Panel.AI),
        ToolbarTool("voice", "Voice input", Icon.MIC, null) { startVoice() },
        ToolbarTool("saved", "Saved", Icon.BOOKMARK, Panel.SAVED),
        ToolbarTool("notepad", "Notepad", Icon.NOTE, Panel.NOTEPAD),
        ToolbarTool("dictionary", "Dictionary", Icon.BOOK, Panel.DICTIONARY) {
            openDictionary()
        },
        ToolbarTool("snippets", "Snippets", Icon.SNIPPET, Panel.SNIPPETS),
        ToolbarTool("calculator", "Calculator", Icon.CALCULATOR, Panel.CALCULATOR),
        ToolbarTool("units", "Unit converter", Icon.RULER, Panel.UNITS),
        ToolbarTool("translate", "Translate", Icon.GLOBE, Panel.TRANSLATE),
        ToolbarTool("password", "Password", Icon.LOCK, Panel.PASSWORD) { openPasswordPanel() },
                ToolbarTool("sticker", "Sticker", Icon.STICKER, Panel.STICKER),
        ToolbarTool("emoji", "Emoji", Icon.EMOJI, Panel.EMOJI),
        ToolbarTool("duck", "Duck email", Icon.MAIL, Panel.DUCK) {
            openDuckPanel()
        },
        // PC layout on/off (v1.91; normal pin-able tool since
        // v1.95, in ⋯ until pinned): ON = PC board showing (solid
        // accent), OFF = normal keyboard. Description names state.
        ToolbarTool(PcToggleLogic.TOOL_ID,
            PcToggleLogic.buttonDescription(pcMode()), Icon.MONITOR, null,
            active = { pcMode() }) { togglePcLayout() },
        ToolbarTool("settings", "Settings", Icon.GEAR, null) { openSettings() })

    /** Active tool lives in overflow (not on the main row), so
     *  the ⋯ button itself carries the highlight — including PC
     *  on while unpinned (v1.95). */
    private fun overflowPanelActive(): Boolean {
        val mainRowIds = PcToggleLogic.mainRowToolIds(
            prefs.toolbarTools, Prefs.MAX_TOOLBAR_TOOLS)
        // Incognito lives only in ⋯ extras; highlight ⋯ while it
        // is on so the privacy state is never invisible.
        if (incognito()) return true
        return toolbarCatalog().any {
            it.isActive(panel) && it.id !in mainRowIds }
    }

    /** Toolbar chip corner radius: round-chip mode is fully pill. */
    private fun toolbarRadius(): Int = (prefs.toolbarIconSizeDp + 16) / 2

    private fun moreButton(): View {
        // Highlighted while expanded, and also when the open panel is one
        // that lives in the overflow row, so the active state is never lost.
        val active = panel == Panel.TOOLS || overflowPanelActive()
        return IconView(
            this, Icon.MORE,
            if (active) palette.onAccentContainer else palette.keyText,
            prefs.toolbarIconSizeDp.toFloat()
        ).apply {
            contentDescription = if (panel == Panel.TOOLS) "Back to keyboard" else "More tools"
            background = if (active) rounded(palette.accentContainer, toolbarRadius())
                else if (prefs.toolbarRoundChips)
                    keyBackground(palette.specialKeyBackground, toolbarRadius())
                else null
            layoutParams = LinearLayout.LayoutParams(
                dp(toolbarButtonDp), dp(maxOf(48, prefs.toolbarIconSizeDp + 20))).apply {
                setMargins(dp(1), dp(2), dp(1), dp(2))
            }
            attachPressEffect(this)
            setOnClickListener {
                feedback()
                if (panel == Panel.TOOLS) showPanel(Panel.KEYBOARD)
                else showPanel(Panel.TOOLS)
            }
        }
    }

    /** One cell of the ⋯ overflow grid. */
    private data class OverflowItem(
        val icon: Icon, val label: String, val active: Boolean,
        /** Catalog tool id when this cell can be drag-arranged. */
        val toolId: String? = null, val pinned: Boolean = false,
        val action: () -> Unit)

    /**
     * More tools occupy the keyboard's own content frame. The toolbar
     * remains a single compact row; no second strip or extra height is
     * introduced above the keys.
     */
    private fun buildToolsPanel(): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
        }
        // Compact section heading; the More toolbar button is the only
        // way back to the keys, so this panel needs no redundant close control.
        container.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40))
            setPadding(dp(12), 0, dp(12), 0)
            addView(IconView(this@LinkaKeyboardService, Icon.MORE, palette.accent,
                PanelMetrics.PANEL_ICON_DP).apply {
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
            })
            addView(TextView(this@LinkaKeyboardService).apply {
                text = "More tools"
                textSize = 13f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(palette.keyText)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { leftMargin = dp(7) }
            })
        })
        val mainRowIds = PcToggleLogic.mainRowToolIds(
            prefs.toolbarTools, Prefs.MAX_TOOLBAR_TOOLS)
        val overflowIds = PcToggleLogic.overflowToolIds(
            toolbarCatalog().map { it.id }, mainRowIds)
        fun toolItem(tool: ToolbarTool, pinned: Boolean) = OverflowItem(
            tool.icon, tool.label, tool.isActive(panel),
            toolId = tool.id, pinned = pinned, action = {
                recordRecentTool(tool.id)
                when {
                    tool.action != null -> {
                        if (tool.id != PcToggleLogic.TOOL_ID)
                            showPanel(Panel.KEYBOARD)
                        tool.action.invoke()
                    }
                    tool.panel == Panel.TRANSLATE -> {
                        showPanel(Panel.KEYBOARD)
                        openTranslateComposer()
                    }
                    tool.panel != null -> showPanel(tool.panel)
                }
            })
        val catalog = toolbarCatalog()
        val pinnedItems = mainRowIds.mapNotNull { id ->
            catalog.firstOrNull { it.id == id }?.let { toolItem(it, true) } }
        val moreItems = RecentToolsLogic.order(overflowIds, prefs.recentTools)
            .mapNotNull { id -> catalog.firstOrNull { it.id == id } }
            .map { toolItem(it, false) }
        val extraItems = mutableListOf<OverflowItem>()
        extraItems.add(OverflowItem(Icon.INCOGNITO, "Incognito", incognito()) {
            incognitoSession = !incognitoSession
            if (incognitoSession) undoStack.clear()
            refresh()
        })
        extraItems.add(OverflowItem(Icon.COMPRESS_VERTICAL, "Keyboard smaller", false) {
            prefs.keyHeightDp -= 4
            refresh()
        })
        extraItems.add(OverflowItem(Icon.EXPAND_VERTICAL, "Keyboard bigger", false) {
            prefs.keyHeightDp += 4
            refresh()
        })
        extraItems.add(OverflowItem(Icon.FLOATING, "Floating keyboard", prefs.floatingMode) {
            showPanel(Panel.KEYBOARD)
            toggleFloating()
        })
        extraItems.add(OverflowItem(Icon.HIDE_KEYBOARD, "Hide keyboard", false) {
            if (keysUnderPanelVisible()) collapsePanelKeys()
            else hideImePreservingPanel()
        })

        val grid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(7), dp(3), dp(7), dp(8))
        }
        fun sectionTitle(
            text: String, pinnedSection: Boolean,
            dropTarget: Boolean = true
        ) {
            grid.addView(TextView(this).apply {
                this.text = text
                textSize = 11f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(palette.mutedText)
                setPadding(dp(6), dp(8), dp(6), dp(2))
                // Drop on the header = pin to end / unpin.
                if (dropTarget) setOnDragListener { _, event ->
                    when (event.action) {
                        android.view.DragEvent.ACTION_DRAG_STARTED ->
                            event.localState is String
                        android.view.DragEvent.ACTION_DROP -> {
                            val dragged = event.localState as? String
                            if (dragged != null) applyToolbarDrop(
                                ToolbarArrangeLogic.dropOnSection(
                                    prefs.toolbarTools, dragged,
                                    pinnedSection, Prefs.MAX_TOOLBAR_TOOLS),
                                fullRejection = pinnedSection &&
                                    dragged !in prefs.toolbarTools &&
                                    prefs.toolbarTools.size >=
                                        Prefs.MAX_TOOLBAR_TOOLS)
                            true
                        }
                        else -> true
                    }
                }
            })
        }
        fun addGrid(items: List<OverflowItem>) {
            items.chunked(4).forEach { rowItems ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(68))
                }
                rowItems.forEach { item ->
                    row.addView(overflowGridCell(item),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                            setMargins(dp(3), dp(3), dp(3), dp(3))
                        })
                }
                repeat(4 - rowItems.size) {
                    row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                }
                grid.addView(row)
            }
        }
        grid.addView(TextView(this).apply {
            text = "Hold and drag tools to pin, unpin or reorder"
            textSize = 11f
            setTextColor(palette.mutedText)
            setPadding(dp(6), dp(2), dp(6), dp(0))
        })
        sectionTitle("ON TOOLBAR (${pinnedItems.size}/${Prefs.MAX_TOOLBAR_TOOLS})", true)
        if (pinnedItems.isEmpty()) grid.addView(TextView(this).apply {
            text = "Nothing pinned — drag a tool here"
            textSize = 12f; setTextColor(palette.mutedText)
            setPadding(dp(6), dp(4), dp(6), dp(4))
        }) else addGrid(pinnedItems)
        sectionTitle("MORE TOOLS", false)
        addGrid(moreItems)
        // Extras are actions, not pinnable tools — separate them
        // so they don't look drag-arrangeable (v2.45 audit).
        sectionTitle("ACTIONS", false, dropTarget = false)
        addGrid(extraItems)
        container.addView(ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(grid)
        })
        return container
    }

    /** Compact rounded tool key, styled to feel like part of the keyboard. */
    private fun overflowGridCell(item: OverflowItem): View {
        val tint = if (item.active) palette.onAccentContainer else palette.keyText
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            contentDescription = item.label
            background = if (item.active)
                rounded(palette.accentContainer, 12, palette.accent)
            else keyBackground(palette.specialKeyBackground, 12)
            setPadding(dp(3), dp(4), dp(3), dp(4))
            addView(IconView(this@LinkaKeyboardService, item.icon, tint,
                PanelMetrics.PANEL_ICON_DP).apply {
                isClickable = false
                isFocusable = false
                layoutParams = LinearLayout.LayoutParams(dp(25), dp(25))
            })
            addView(TextView(this@LinkaKeyboardService).apply {
                text = item.label
                textSize = 10.5f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(if (item.active) palette.onAccentContainer else palette.keyText)
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(3) }
            })
            isClickable = true
            isFocusable = true
            attachPressEffect(this)
            setOnClickListener { feedback(); item.action() }
            if (item.toolId != null) {
                isLongClickable = true
                setOnLongClickListener { source ->
                    feedback()
                    val clip = android.content.ClipData.newPlainText(
                        "toolbar_tool", item.toolId)
                    val shadow = View.DragShadowBuilder(source)
                    if (android.os.Build.VERSION.SDK_INT >= 24)
                        source.startDragAndDrop(clip, shadow, item.toolId, 0)
                    else @Suppress("DEPRECATION")
                        source.startDrag(clip, shadow, item.toolId, 0)
                    true
                }
                setOnDragListener { target, event ->
                    when (event.action) {
                        android.view.DragEvent.ACTION_DRAG_STARTED ->
                            event.localState is String
                        android.view.DragEvent.ACTION_DRAG_ENTERED -> {
                            target.alpha = 0.6f; true }
                        android.view.DragEvent.ACTION_DRAG_EXITED -> {
                            target.alpha = 1f; true }
                        android.view.DragEvent.ACTION_DROP -> {
                            target.alpha = 1f
                            val dragged = event.localState as? String
                            if (dragged != null && item.toolId != null)
                                applyToolbarDrop(ToolbarArrangeLogic.drop(
                                    prefs.toolbarTools, dragged, item.toolId,
                                    item.pinned, Prefs.MAX_TOOLBAR_TOOLS),
                                    fullRejection = item.pinned &&
                                        dragged !in prefs.toolbarTools &&
                                        prefs.toolbarTools.size >=
                                            Prefs.MAX_TOOLBAR_TOOLS)
                            true
                        }
                        android.view.DragEvent.ACTION_DRAG_ENDED -> {
                            target.alpha = 1f; true }
                        else -> true
                    }
                }
            }
        }
    }

    /** Persist a drag-arrange result; toast only when a pin was
     *  actually rejected because the toolbar is full — a no-change
     *  drop (same tool, overflow on overflow) is silent even at
     *  8 pinned (v2.45 audit). */
    private fun applyToolbarDrop(
        result: List<String>?, fullRejection: Boolean = false
    ) {
        if (result == null) {
            if (fullRejection)
                Toast.makeText(this,
                    "Toolbar full (${Prefs.MAX_TOOLBAR_TOOLS} max) — drag one down first",
                    Toast.LENGTH_SHORT).show()
            return
        }
        prefs.toolbarTools = result
        feedback()
        refresh()
    }

    private fun recordRecentTool(id: String) {
        prefs.recentTools = RecentToolsLogic.record(prefs.recentTools, id)
    }

    private fun toolbarButton(
        icon: Icon, desc: String, target: Panel?, active: Boolean,
        onClick: (() -> Unit)? = null, solidActive: Boolean = false,
        refreshAfterClick: Boolean = true, toolId: String? = null
    ): View {
        // solidActive (PC on/off, v1.93): ON is a solid accent chip
        // so the switch state reads at a glance; OFF is plain.
        return IconView(
            this, icon,
            when {
                active && solidActive -> palette.onAccent
                active -> palette.onAccentContainer
                else -> palette.keyText
            },
            prefs.toolbarIconSizeDp.toFloat()
        ).apply {
            contentDescription = desc
            // Hold a tool = its Settings page (WM stage 5); tools
            // without a page fall back to the name toast.
            setOnLongClickListener {
                feedback()
                val page = toolId?.let { ToolRegistry.byId(it)?.settingsPage }
                if (page != null) openSettings(page)
                else Toast.makeText(this@LinkaKeyboardService, desc,
                    Toast.LENGTH_SHORT).show()
                true
            }
            background = when {
                active && solidActive -> rounded(palette.accent, toolbarRadius())
                active -> rounded(palette.accentContainer, toolbarRadius())
                prefs.toolbarRoundChips ->
                    keyBackground(palette.specialKeyBackground, toolbarRadius())
                else -> null
            }
            layoutParams = LinearLayout.LayoutParams(
                dp(toolbarButtonDp), dp(maxOf(48, prefs.toolbarIconSizeDp + 20))).apply {
                setMargins(dp(1), dp(2), dp(1), dp(2))
            }
            isClickable = true
            attachPressEffect(this)
            setOnClickListener {
                feedback()
                if (toolId != null) recordRecentTool(toolId)
                if (onClick != null) onClick()
                else if (target == Panel.TRANSLATE) openTranslateComposer()
                else if (target != null) togglePanel(target)
                if (refreshAfterClick) refreshToolbar()
            }
        }
    }

    /** Applies the initial pinned-tool state when the toolbar is built. */
    private fun applyToolbarToolsVisibility() {
        for (view in toolbarToolViews) {
            view.visibility = if (toolbarToolsHidden) View.GONE else View.VISIBLE
            view.alpha = 1f
            view.translationX = 0f
            view.scaleX = 1f
        }
    }

    /**
     * Animate pinned buttons in/out without rebuilding the row.
     * A short stagger gives the row a smooth cascading motion while
     * the suggestion strip and its fixed controls stay in place.
     */
    private fun animateToolbarToolsVisibility(hidden: Boolean) {
        toolbarToolViews.forEachIndexed { index, view ->
            view.animate().cancel()
            if (hidden) {
                if (view.visibility != View.VISIBLE) return@forEachIndexed
                view.animate()
                    .alpha(0f)
                    .translationX(-dp(10).toFloat())
                    .scaleX(0.88f)
                    .setStartDelay(index * 18L)
                    .setDuration(160)
                    .withEndAction {
                        view.visibility = View.GONE
                        view.alpha = 1f
                        view.translationX = 0f
                        view.scaleX = 1f
                    }
                    .start()
            } else {
                if (view.visibility != View.VISIBLE) {
                    view.visibility = View.VISIBLE
                    view.alpha = 0f
                    view.translationX = -dp(10).toFloat()
                    view.scaleX = 0.88f
                }
                view.animate()
                    .alpha(1f)
                    .translationX(0f)
                    .scaleX(1f)
                    .setStartDelay(index * 18L)
                    .setDuration(190)
                    .start()
            }
        }
    }

    /**
     * While a token is being typed, a separate left-side Hide/Unhide
     * control appears. It hides/restores only the user-pinned buttons;
     * Text Edit keeps its normal action and the ⋯ control stays fixed.
     * When the token ends, the control disappears and pinned tools return.
     * Numbers count exactly like text (v1.90): the old gate
     * used the letters-only currentWord(), so "123" / "၁၂၃" /
     * "abc123" never hid the tools. Decision logic (incl. every
     * gate) lives in TypingTokenLogic, unit-tested with simulated
     * keystroke sequences.
     */
    private fun isTypingToken(): Boolean =
        TypingTokenLogic.toolsHidden(
            before = textBeforeCursor(),
            panelKeyboard = panel == Panel.KEYBOARD,
            pcMode = pcMode(),
            fieldLogin = fieldLogin,
            voiceActive = voiceActive,
            suggestionsEnabled = prefs.suggestions,
            captureActive = emojiSearchMode || langPickerSide != null ||
                gifSearchCapture || emojiSearchCapture || translateCapture ||
                noteCapture || dictCapture || clipSearchCapture,
            // A selection means the user is editing, not composing.
            // The action bar replaces the strip instead (v2.46):
            // pinned tools hide so every action is reachable.
            hasSelection =
                !currentInputConnection?.getSelectedText(0).isNullOrEmpty())

    /** Paste-photo chip is up and needs strip room (tools yield).
     *  Not gated on the Quick Paste text preference (v1.85): the user
     *  asked for this chip explicitly, and that toggle silently
     *  killed it. */
    private fun pastePhotoChipActive(): Boolean =
        PastePhotoLogic.chipVisible(
            quickPasteImageUri, quickPasteImageAt,
            System.currentTimeMillis(),
            panel == Panel.KEYBOARD, pcMode(), fieldLogin, incognito())

    /**
     * Will updateSuggestions() raise the selection-action bar?
     * Mirrors its gates exactly (search/capture/autofill strips
     * keep priority; password/login/incognito never raise it), so
     * the toolbar only yields its width when actions will show.
     */
    private fun selectionActionsWillShow(): Boolean {
        if (voiceActive || panel != Panel.KEYBOARD) return false
        if (fieldLogin || incognito()) return false
        if (emojiSearchMode || gifSearchMode || langPickerSide != null) return false
        if (translateCapture || noteCapture) return false
        if (gifSearchCapture || emojiSearchCapture) return false
        if (inlineSuggestions.isNotEmpty() &&
            Build.VERSION.SDK_INT >= 30) return false
        val selected = currentInputConnection
            ?.getSelectedText(0)?.toString()
        return SelectionActionsLogic.cleaned(selected).isNotEmpty()
    }

    private fun updateToolbarToolsForTyping() {
        // Selection boundary: rebuild the row so pinned tools
        // leave (full-width action strip) or return (suggestions).
        if (selectionActionsWillShow() != selectionBarActive) {
            refreshToolbar()
            return
        }
        // Only an actual typed token activates the Hide/Unhide control.
        // A Paste photo chip by itself must not replace Text Edit or
        // hide the tools the user pinned in Settings.
        val typing = isTypingToken()
        if (toolbarTypingState != typing) {
            // The separate left-side Hide/Unhide control is added or
            // removed at the typing boundary; pinned tools then follow
            // the default hidden/visible state for that new token.
            toolbarTypingState = typing
            if (!typing) toolbarUserUnhidden = false
            toolbarToolsHidden = typing && !toolbarUserUnhidden

            refreshToolbar()
            return
        }
        // Keep the ⋯ overflow grid usable while composing. Pinned toolbar
        // buttons remain hidden by default, but users must still be able
        // to open overflow and launch any tool without clearing their text.
        if (!typing) toolbarUserUnhidden = false
        toolbarToolsHidden = typing && !toolbarUserUnhidden
        // Do not re-apply visibility on every suggestion update:
        // that would cancel an in-flight hide/unhide animation.
    }

    /** Rebuilds just the toolbar row so active-panel highlighting updates. */
    private fun refreshToolbar() {
        val view = root ?: return
        if (view.childCount == 0) return
        // Remove the tracked toolbar wherever it sits (index 1 in
        // floating mode, under the drag handle; 0 docked), plus any
        // stale tagged copy, so exactly one toolbar can exist and
        // show/hide (⋯) is idempotent however often it is tapped.
        var index = toolbarView?.let { view.indexOfChild(it) } ?: -1
        for (i in view.childCount - 1 downTo 0) {
            val child = view.getChildAt(i)
            if (child === toolbarView || child.tag == toolbarTag) {
                if (index < 0) index = i
                view.removeViewAt(i)
            }
        }
        if (index < 0) index = if (prefs.floatingMode) 1 else 0
        val toolbar = buildToolbar()
        toolbarView = toolbar
        view.addView(toolbar, index.coerceIn(0, view.childCount))
        updateSuggestions()
    }

    /** Small round icon button used inside panels. */
    private fun iconButton(
        icon: Icon, desc: String, tint: Int = palette.mutedText,
        sizeDp: Int = PanelMetrics.ICON_BG_DP, onClick: () -> Unit
    ): View = IconView(this, icon, tint,
        PanelMetrics.PANEL_ICON_DP).apply {
        contentDescription = desc
        background = keyBackground(palette.background,
            PanelMetrics.ICON_BG_RADIUS_DP)
        minimumWidth = dp(sizeDp)
        minimumHeight = dp(sizeDp)
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        attachPressEffect(this)
        setOnClickListener { feedback(); onClick() }
    }

    private fun togglePanel(target: Panel) {
        panel = if (panel == target) Panel.KEYBOARD else target
        showPanel(panel)
    }

    private fun showPanel(target: Panel) {
        // Explicit ✕ / tool tap back to the keyboard ends any
        // preserved panel/search state (v2.14).
        if (target == Panel.KEYBOARD) {
            preservedEditorKey = null; searchKeysCollapsed = false
        }
        if (target != Panel.AI) aiToneExpanded = false
        // Leaving the notepad editor any other way (header ✕, tool
        // tap) saves the draft first — capture must never stay on
        // over the plain keyboard, swallowing typing invisibly.
        if (target != Panel.NOTEPAD && noteCapture) saveNoteDraft()
        if (target != Panel.DICTIONARY && dictCapture) {
            dictCapture = false
            handler.removeCallbacks(dictDebounce)
        }
        if (target != Panel.CLIPBOARD && clipSearchCapture) {
            clipSearchCapture = false
            clipSearchMode = false
            handler.removeCallbacks(clipSearchDebounce)
        }
        val changed = panel != target
        if (changed && target == Panel.EMOJI && !emojiSearchMode) {
            setSearchQuery(SearchField.EMOJI, "")
        }
        if (changed && target != Panel.TRANSLATE && langPickerSide != null) {
            langPickerSide = null
            setSearchQuery(SearchField.LANG, "")
            restoreSplitLanguage()
        }
        if (changed && target != Panel.EMOJI && emojiSearchMode) {
            emojiSearchMode = false
            emojiSearchCapture = false
            restoreSplitLanguage()
        }
        if (target != Panel.EMOJI) searchKeysCollapsed = false
        if (changed) panelKeysCollapsed = false
        panel = target
        if (changed && root != null && contentFrame != null) refreshToolbar()
        val frame = contentFrame ?: return
        // Panels may be taller/shorter than the keyboard
        // (drag-resized per panel, v2.61).
        frame.layoutParams = frame.layoutParams.apply {
            height = dp(contentHeightDp())
        }
        frame.removeAllViews()
        val panelView =
            when (target) {
                Panel.KEYBOARD -> buildKeyboard()
                Panel.TOOLS -> buildToolsPanel()
                Panel.CLIPBOARD -> buildClipboardPanel()
                Panel.EMOJI -> buildEmojiPanel()
                Panel.AI -> buildAiPanel()
                Panel.SAVED -> buildSavedPanel()
                Panel.EDIT -> buildEditPanel()
                Panel.TRANSLATE -> buildTranslatePanel()
                Panel.STICKER -> buildStickerPanel()
                Panel.PASSWORD -> buildPasswordPanel()
                Panel.DUCK -> buildDuckPanel()
                Panel.NOTEPAD -> buildNotepadPanel()
                Panel.DICTIONARY -> buildDictionaryPanel()
                Panel.SNIPPETS -> buildSnippetsPanel()
                Panel.CALCULATOR -> buildCalculatorPanel()
                Panel.UNITS -> buildUnitConverterPanel()
            }
        // Adjustable tool panels (v2.61) get a drag handle on top;
        // the panel itself fills the rest, so dragging grows/shrinks
        // its list/grid area. Main keyboard: no handle (v2.44);
        // emoji panel builds its own.
        if (PanelHeightLogic.isAdjustable(target)) {
            val wrapper = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT)
            }
            wrapper.addView(buildPanelDragHandle(panel = target))
            panelView.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            wrapper.addView(panelView)
            frame.addView(wrapper)
        } else {
            frame.addView(panelView)
        }
    }

    /**
     * Rebuilds the keyboard in place. In split modes (emoji search /
     * language picker) the keyboard lives inside another panel, so
     * rebuilding must stay on that panel — jumping to Panel.KEYBOARD
     * would kick the user out of search on Shift/language switch.
     */
    private fun rebuildKeyboard() = showPanel(panel)

    private fun openSettings(page: String? = null, requestMic: Boolean = false) {
        startActivity(
            Intent(this, SettingsActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("request_mic", requestMic)
                .putExtra("settings_page", page)
        )
    }

    // -------------------------------------------------------------- keyboard
    private fun currentRows(): List<List<KeyDef>> = when {
        pcMode() -> Layouts.computer(
            shift != Shift.OFF, capsLock, prefs.pcFunctionRow)
        numpadLayer -> Layouts.numpad(numpadMyanmar, language == "my")
        moreSymbolsLayer -> Layouts.moreSymbols()
        symbolsLayer -> Layouts.symbols(if (language == "my") "မြန်မာ" else "English")
        language == "my" -> Layouts.myanmar(shift != Shift.OFF, numberRow = false) // Myanmar: no number row (English keeps prefs.numberRow)
        else -> Layouts.english(shift != Shift.OFF, prefs.numberRow)
    }

    /** Debug-only rendered bottom-row widths (tag LinkaBottomRow). */
    private fun logBottomRow(row: LinearLayout?, keys: List<KeyDef>) {
        if (row == null || applicationInfo.flags and
            android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        row.post {
            try {
                val density = resources.displayMetrics.density
                fun dpv(px: Int) = "%.1f".format(px / density)
                val widths = (0 until row.childCount).map {
                    row.getChildAt(it).width }
                android.util.Log.d("LinkaBottomRow",
                    "lang=$language floating=${prefs.floatingMode} " +
                    "rowW=${row.width}px/${dpv(row.width)}dp " +
                    "shift=${widths.firstOrNull()}px/" +
                    "${dpv(widths.firstOrNull() ?: 0)}dp " +
                    "letters=${widths.drop(1).dropLast(1)} " +
                    "backspace=${widths.lastOrNull()}px/" +
                    "${dpv(widths.lastOrNull() ?: 0)}dp " +
                    "weights=${keys.map { it.weight }} " +
                    "spacingH=${prefs.keySpacingHDp}dp")
            } catch (e: Exception) { /* diagnostics only */ }
        }
    }

    private fun buildKeyboard(heightDp: Int = panelHeightDp()): View {
        keyViews.clear()
        val rows = currentRows()
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        // Docked width percent: symmetric side padding narrows the
        // board; floating width is its dragged frame, untouched.
        val sidePad = KeyboardCustomizerLogic.sidePaddingDp(
            (resources.displayMetrics.widthPixels /
                resources.displayMetrics.density).toInt(),
            prefs.customizerMetrics, prefs.floatingMode)
        if (sidePad > 0) container.setPadding(dp(sidePad), 0, dp(sidePad), 0)
        val minimumRowHeight = if (panel == Panel.TRANSLATE && translateCapture) 24 else 38
        val rowHeight = (heightDp / rows.size).coerceAtLeast(minimumRowHeight)
        var bottomRowView: LinearLayout? = null
        var bottomRowKeys: List<KeyDef> = emptyList()
        for ((rowIndex, rowKeys) in rows.withIndex()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(rowHeight)
                )
            }
            // Gboard insets the 9-LETTER home row by half a key on
            // each side (never PC). The bottom alphabet row is
            // also 9 keys but contains Shift/Backspace: it must
            // span the full board width, not be inset.
            val inset = !pcMode() && BottomRowLogic.homeRowInset(
                rowKeys.size, rowKeys.all { it.type == KeyType.CHAR })
            if (inset) row.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, 1, 0.5f)
            })
            for ((colIndex, key) in rowKeys.withIndex())
                row.addView(buildKey(key, rowIndex * 100 + colIndex))
            if (inset) row.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, 1, 0.5f)
            })
            container.addView(row)
            if (!pcMode() && rowKeys.any { it.type == KeyType.SHIFT } &&
                rowKeys.any { it.type == KeyType.BACKSPACE }) {
                bottomRowView = row; bottomRowKeys = rowKeys
            }
        }
        logBottomRow(bottomRowView, bottomRowKeys)
        return container
    }

    /**
     * Myanmar combining marks are shown on a dotted circle (◌ာ ◌်)
     * on the key, hint, long-press popup and preview. Display only:
     * committed output never contains the dotted circle.
     */
    private fun displayLabel(label: String): String =
        KeyLabelLogic.display(label)

    /** Faint colour for secondary hints: muted text, slightly softened,
     *  so the hint reads dimmer than the main label but stays readable
     *  (Gboard-style) in light and dark. */
    private fun faintHintColor(): Int {
        val m = palette.mutedText
        return Color.argb(210, Color.red(m), Color.green(m), Color.blue(m))
    }

    private fun buildKey(key: KeyDef, position: Int = -1): View {
        val pc = pcMode()
        val isSpecial = key.type != KeyType.CHAR
        val label = when {
            key.type == KeyType.SPACE -> when {
                pc && incognito() -> "PC · Private"
                pc -> "PC"
                incognito() -> "Incognito"
                language == "my" -> "မြန်မာ"
                else -> "English"
            }
            else -> key.label
        }
        // Sticky-modifier / toggle states on the PC layout:
        // latched = soft tint, locked/on = solid accent.
        val modState = when (key.type) {
            KeyType.CTRL -> ctrlState
            KeyType.ALT -> altState
            KeyType.CAPS_LOCK -> if (capsLock) 2 else 0
            KeyType.PC_FN -> if (prefs.pcFunctionRow) 1 else 0
            else -> 0
        }
        val baseColor = when {
            key.type == KeyType.SPACE && (pc || incognito()) -> palette.accentContainer
            key.type == KeyType.ENTER && !pc -> palette.accent
            key.type == KeyType.SHIFT && shift == Shift.CAPS -> palette.accent
            key.type == KeyType.SHIFT && shift == Shift.ONCE -> palette.accentContainer
            modState == 2 -> palette.accent
            modState == 1 -> palette.accentContainer
            isSpecial -> palette.specialKeyBackground
            !prefs.keyBorders -> palette.background
            else -> palette.keyBackground
        }
        val fgColor = when {
            key.type == KeyType.SPACE && (pc || incognito()) -> palette.onAccentContainer
            key.type == KeyType.ENTER && !pc -> palette.onAccent
            key.type == KeyType.SHIFT && shift == Shift.CAPS -> palette.onAccent
            key.type == KeyType.SHIFT && shift == Shift.ONCE -> palette.onAccentContainer
            modState == 2 -> palette.onAccent
            modState == 1 -> palette.onAccentContainer
            else -> palette.keyText
        }
        val params = LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.MATCH_PARENT, key.weight
        ).apply {
            if (pc) setMargins(dp(1), dp(2), dp(1), dp(2))
            else setMargins(dp(prefs.keySpacingHDp), dp(prefs.keySpacingVDp),
                dp(prefs.keySpacingHDp), dp(prefs.keySpacingVDp))
        }

        // Gboard-style drawn icons for the function keys, text for the rest.
        // PC keys keep their text legends (Shift / Enter / ⌫), globe aside.
        val icon = when {
            pc && key.type != KeyType.SWITCH_LANG && key.type != KeyType.EMOJI -> null
            key.type == KeyType.SHIFT -> Icon.SHIFT
            key.type == KeyType.BACKSPACE -> Icon.BACKSPACE
            key.type == KeyType.SWITCH_LANG -> Icon.GLOBE
            key.type == KeyType.EMOJI -> Icon.EMOJI
            key.type == KeyType.ENTER -> Icon.ENTER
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
                    KeyType.SWITCH_LANG -> "Switch language. Long press to choose keyboard"
                    KeyType.EMOJI -> "Emoji"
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
                    pc && key.type == KeyType.SPACE -> 12f
                    pc && label.length == 1 -> 15f
                    pc && label.length == 2 -> 12f
                    pc && label.length == 3 -> 11f
                    pc -> 10f
                    key.type == KeyType.SPACE -> 12.5f
                    label.length > 2 -> 14f * labelScale
                    else -> 18f * labelScale
                }
                if (pc) {
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(1), 0, dp(1), 0)
                }
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                if (key.type == KeyType.SPACE) letterSpacing = 0.04f
                setTextColor(
                    if (key.type == KeyType.SPACE && !pc)
                        palette.mutedText else fgColor)
            }
        }
        // Myanmar layout: hints are shown, but Myanmar only — no
        // English/ASCII letters, digits or symbols. Layouts.myanmar
        // secondaries are Myanmar digits/counterparts; this guards any
        // other key shown while in Myanmar.
        val secondary = key.secondary?.takeUnless {
            language == "my" && it.any { c -> c.code < 128 }
        }
        // Give text keys meaningful TalkBack labels as well as the visual
        // legends. Secondary characters are announced as long-press actions.
        if (icon == null) {
            val spoken = when (key.type) {
                KeyType.CHAR -> "$label key"
                KeyType.SPACE -> "Space"
                KeyType.SYMBOLS -> "Symbols"
                KeyType.MORE_SYMBOLS -> "More symbols"
                KeyType.LETTERS -> "Letters"
                KeyType.NUMPAD -> "Number pad"
                KeyType.NUMPAD_LANG -> "Switch number language"
                else -> label
            }
            view.contentDescription = if (secondary != null)
                "$spoken. Long press for $secondary."
            else spoken
        }
        if (secondary == null || icon != null) {
            view.background = keyBackground(
                baseColor, if (pc) 6 else KeyboardVisualMetrics.KEY_RADIUS_DP)
            view.elevation = dp(KeyboardVisualMetrics.KEY_ELEVATION_DP.toInt()).toFloat()
            view.layoutParams = params
            attachKeyHandlers(view, key, position)
            keyViews.add(view to key)
            return view
        }
        // Secondary hint, small and faint at the key's top-right like
        // Gboard; long-press inserts it (see alternatesFor). On the PC
        // layout it is the key's other legend (e.g. ! on the 1 key).
        // The background + elevation live on the FRAME, not the label:
        // an elevated label view is drawn above its siblings regardless
        // of add order, which hid the hint behind the key face (and the
        // frame receiving touches meant the pressed state never showed).
        val frame = FrameLayout(this)
        frame.background = keyBackground(
            baseColor, if (pc) 6 else KeyboardVisualMetrics.KEY_RADIUS_DP)
        frame.elevation = dp(KeyboardVisualMetrics.KEY_ELEVATION_DP.toInt()).toFloat()
        view.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        )
        frame.addView(view)
        frame.addView(TextView(this).apply {
            text = displayLabel(secondary)
            textSize = if (pc) 9f else 10.5f
            // Faint vs the main label, but clearly readable.
            setTextColor(faintHintColor())
            isSingleLine = true
            isClickable = false
            isFocusable = false
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply { setMargins(0, dp(2), if (pc) dp(3) else dp(6), 0) }
        })
        frame.layoutParams = params
        attachKeyHandlers(frame, key, position)
        keyViews.add(frame to key)
        return frame
    }

    /**
     * Unified key touch handling (Gboard/MBoard behaviour):
     * - press shows a key preview bubble (in-IME overlay, never a window)
     * - hold opens alternates above the key; slide to choose, release inserts
     * - backspace deletes on press, repeats on hold, swipe-left deletes word
     * - Space: tap inserts, hold+drag moves cursor, quick flick
     *   switches language; no long-press action (removed v2.34)
     */
    private fun attachKeyHandlers(view: View, key: KeyDef, position: Int = -1) {
        var downX = 0f; var downY = 0f; var downAt = 0L
        var longPressed = false
        var spaceDragSteps = 0
        var spaceDragStepsY = 0
        var backspaceSwipeChunks = 0
        var altViews: List<TextView> = emptyList()
        var altValues: List<String> = emptyList()
        var altIndex = 0

        val longPressRunnable = Runnable {
            longPressed = true
            if (pcMode() && key.type in listOf(
                    KeyType.FUNCTION, KeyType.ENTER, KeyType.BACKSPACE)) {
                // PC function keys repeat while held (arrows, Tab, Del,
                // Enter, Backspace…), like a real keyboard. Character
                // keys do NOT repeat: holding them opens the alternates /
                // shifted-symbol bar below, same as EN/မြန်မာ. (This branch
                // used to swallow CHAR too, so PC long-press never showed
                // alternates — it just repeated the character.)
                // Modifiers/Caps/Fn/globe don't repeat either.
                feedback()
                pcRepeatAction(key)
                startPcRepeat(key, view)
            } else when (key.type) {
                KeyType.BACKSPACE -> startBackspaceRepeat(view)
                KeyType.SHIFT -> {
                    // Hold Shift = Caps Lock (Gboard); double-tap also works.
                    if (!pcMode() && shift != Shift.CAPS) {
                        feedback()
                        shift = Shift.CAPS
                        rebuildKeyboard()
                    }
                }
                KeyType.SWITCH_LANG -> {
                    // Hold globe = Android's input method picker
                    // (Gboard); tap still cycles EN/မြန်မာ/PC.
                    feedback(ClickSound.Kind.FUNCTION)
                    showInputMethodPicker()
                }
                KeyType.SYMBOLS -> {
                    // Hold ?123 / ?၁၂၃ = MBoard numpad (same pad as
                    // the 1234 key beside space on symbols).
                    if (key.label.startsWith("?")) {
                        numpadLayer = true
                        symbolsLayer = false; moreSymbolsLayer = false
                        hideOverlay(); rebuildKeyboard()
                    }
                }
                KeyType.ENTER -> commit("\n")
                KeyType.CHAR -> {
                    // Hold , for emoji is a phone-layout gesture; on the
                    // PC board , is a dual-legend key (secondary <), so it
                    // gets the alternates bar like every other PC character.
                    if (!pcMode() && key.label == ",") {
                        hideOverlay(); showPanel(Panel.EMOJI)
                    } else {
                        val alts = alternatesFor(key)
                        if (alts.isNotEmpty()) {
                            feedback()
                            val shown = showAlternatesOverlay(view, alts)
                            altViews = shown.first; altValues = alts; altIndex = 0
                            highlightAlt(altViews, 0)
                        } else if (pcMode()) {
                            // No alternates to show: fall back to PC repeat.
                            feedback()
                            pcRepeatAction(key)
                            startPcRepeat(key, view)
                        }
                    }
                }
                else -> {}
            }
        }

        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x; downY = event.y
                    downAt = System.currentTimeMillis()
                    longPressed = false
                    spaceDragSteps = 0; spaceDragStepsY = 0; backspaceSwipeChunks = 0
                    swipeConsumed = false
                    view.isPressed = true
                    // Haptic/sound + preview fire on touch-down, like
                    // SwiftKey/Gboard — waiting for release felt laggy.
                    // onKey() skips its own feedback for these keys.
                    if (key.type == KeyType.CHAR) {
                        feedback(ClickSound.Kind.KEY)
                    } else if (key.type == KeyType.SPACE ||
                        key.type == KeyType.ENTER || key.type == KeyType.SHIFT) {
                        feedback(ClickSound.Kind.FUNCTION)
                    }
                    pressEffect(view)
                    if (prefs.keyPreview && key.type == KeyType.CHAR) {
                        showKeyPreview(view, key.output)
                    }
                    if (key.type == KeyType.BACKSPACE) {
                        feedback(ClickSound.Kind.BACKSPACE)
                        // Ctrl/Alt+Backspace goes out as a KeyEvent on
                        // release instead of a plain delete.
                        if (!(pcMode() && (ctrlState > 0 || altState > 0))) deleteOne()
                    }
                    // Space has no long-press action: hold+release
                    // inserts a space, hold+drag moves the cursor.
                    if (key.type != KeyType.SPACE) {
                        handler.postDelayed(longPressRunnable,
                            if (key.type == KeyType.BACKSPACE) 300L
                            else prefs.longPressMs.toLong())
                    }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.x - downX; val dy = event.y - downY
                    if (altViews.isNotEmpty()) {
                        // Slide to choose among alternates. Selection is
                        // 2D (nearest cell centre): the old X-only test
                        // tied every row to the same column centres, so
                        // on multi-row popups — '.' has 19 alternates in
                        // 3 rows — rows 2+ could never be chosen and the
                        // highlight stuck to row 1. Multi-row popups only
                        // start tracking once the finger slides up into
                        // the popup, so hold-and-release without sliding
                        // still inserts the default (first) alternate
                        // instead of whichever cell is nearest the key.
                        // Single-row popups keep Gboard behaviour: slide
                        // left/right at key level to choose.
                        val loc = IntArray(2); view.getLocationOnScreen(loc)
                        val touchX = loc[0] + event.x
                        val touchY = loc[1] + event.y
                        var popupBottom = Int.MIN_VALUE
                        var multiRow = false
                        var firstTop = Int.MAX_VALUE
                        for (tv in altViews) {
                            if (tv.width == 0 || tv.height == 0) continue
                            val l = IntArray(2); tv.getLocationOnScreen(l)
                            if (l[1] < firstTop) firstTop = l[1]
                            if (l[1] > firstTop + dp(4)) multiRow = true
                            popupBottom = maxOf(popupBottom, l[1] + tv.height)
                        }
                        val tracking = !multiRow ||
                            touchY <= popupBottom + dp(16)
                        if (tracking) {
                            var best = altIndex; var bestDist = Float.MAX_VALUE
                            altViews.forEachIndexed { i, tv ->
                                if (tv.width == 0 || tv.height == 0) {
                                    return@forEachIndexed
                                }
                                val l = IntArray(2); tv.getLocationOnScreen(l)
                                val dx = touchX - (l[0] + tv.width / 2f)
                                val dy = if (multiRow) {
                                    touchY - (l[1] + tv.height / 2f)
                                } else 0f
                                val d = dx * dx + dy * dy
                                if (d < bestDist) { bestDist = d; best = i }
                            }
                            if (best != altIndex) {
                                altIndex = best
                                highlightAlt(altViews, best)
                                altViews.getOrNull(best)?.let { pressEffect(it) }
                                feedback()
                            }
                        }
                    } else if (key.type == KeyType.BACKSPACE && !pcMode() &&
                        dx < -dp(36)) {
                        // Swipe-left on Backspace (SwiftKey): delete a
                        // word per swipe chunk, live as the finger moves
                        // — not one word on release plus the first char.
                        val chunks = ((-dx) / dp(36)).toInt()
                        while (backspaceSwipeChunks < chunks) {
                            backspaceSwipeChunks++
                            swipeConsumed = true
                            handler.removeCallbacks(longPressRunnable)
                            stopBackspaceRepeat()
                            feedback()
                            deleteWord()
                        }
                    } else if (key.type == KeyType.SPACE) {
                        val held = System.currentTimeMillis() - downAt
                        // 2D cursor drag (Samsung-style, via
                        // GboardSamsung): horizontal moves left/right,
                        // vertical moves up/down a line. Starts on real
                        // movement, not after a hold; a fast short flick
                        // still switches language on release because no
                        // drag step has consumed it yet.
                        if (spaceDragSteps != 0 ||
                            (kotlin.math.abs(dx) > dp(30) && held > 120)) {
                            handler.removeCallbacks(longPressRunnable)
                            val steps = (dx / dp(18)).toInt()
                            while (spaceDragSteps < steps) {
                                moveCursor(1); spaceDragSteps++; swipeConsumed = true
                            }
                            while (spaceDragSteps > steps) {
                                moveCursor(-1); spaceDragSteps--; swipeConsumed = true
                            }
                        }
                        if (spaceDragStepsY != 0 ||
                            (kotlin.math.abs(dy) > dp(30) && held > 120)) {
                            handler.removeCallbacks(longPressRunnable)
                            val stepsY = (dy / dp(24)).toInt()
                            while (spaceDragStepsY < stepsY) {
                                moveCursorVertical(1); spaceDragStepsY++
                                swipeConsumed = true
                            }
                            while (spaceDragStepsY > stepsY) {
                                moveCursorVertical(-1); spaceDragStepsY--
                                swipeConsumed = true
                            }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRunnable)
                    view.isPressed = false
                    // Key-release sound (v2.69 switch packs): the
                    // up-tick waits for the finger, like a real
                    // board. Only keys that sounded on the way
                    // down, and not when an alternate was chosen
                    // (that press sounds on release already).
                    if (event.actionMasked == MotionEvent.ACTION_UP &&
                        altViews.isEmpty() &&
                        key.type in listOf(KeyType.CHAR, KeyType.SPACE,
                            KeyType.ENTER, KeyType.SHIFT,
                            KeyType.BACKSPACE)) {
                        releaseFeedback()
                    }
                    // No scale reset here: pressEffect self-restores,
                    // and resetting on release cancelled the dip on
                    // quick taps before it was visible.
                    val cancelled = event.actionMasked == MotionEvent.ACTION_CANCEL
                    val dx = event.x - downX
                    val heldMs = System.currentTimeMillis() - downAt
                    when {
                        cancelled -> {}
                        altViews.isNotEmpty() -> {
                            val chosen = altValues.getOrNull(altIndex)
                            if (chosen != null) {
                                feedback()
                                quickPasteText = null; undoInsert = null; undoStack.dismissChip()
                                if (pcMode()) {
                                    // Plain commit + consume the sticky
                                    // Ctrl/Alt/Shift latch once, like a PC
                                    // character tap; no autocorrect/reorder.
                                    commit(chosen)
                                    consumePcLatch()
                                    updateSuggestionsSoon()
                                } else {
                                    commitChar(chosen)
                                    afterCharCommitted()
                                }
                            }
                        }
                        longPressed -> {
                            // PC hold-repeat already fired; consume the
                            // latched modifiers/shift once, on release.
                            if (pcMode()) consumePcLatch()
                        }
                        key.type == KeyType.BACKSPACE -> {
                            stopBackspaceRepeat()
                            if (swipeConsumed) {
                                // Word(s) already deleted during the swipe.
                            } else if (dx < -dp(40) && !pcMode()) {
                                feedback(); deleteWord()
                            } else if (pcMode() && (ctrlState > 0 || altState > 0)) {
                                onKey(key)
                            }
                        }
                        key.type == KeyType.SPACE && !swipeConsumed &&
                            kotlin.math.abs(dx) > dp(56) && heldMs < 350 -> {
                            // Quick flick on Space switches language (MBoard).
                            feedback(); switchLanguage()
                        }
                        swipeConsumed -> {}
                        else -> {
                            // Double-tap selects the secondary hint: EVERY
                            // Myanmar-layout key with a hint swaps to
                            // that hint on a quick second tap at the
                            // same position — consonants/digits too
                            // (ဈဈ -> ၁, မမ quick -> အ), not just the
                            // sign toggles (ါ⇄ွ, ြ⇄ဲ, ျ⇄ှ …). A pause
                            // over the window repeats the base char
                            // normally. Only the exact text the first
                            // tap inserted is deleted (never a whole
                            // grapheme cluster), then the secondary
                            // goes through commitChar so Smart Input
                            // held-ေ / auto ာါ / suggestions all see
                            // it. Works in host apps and capture panels
                            // (note/translate/search); English/PC never swap.
                            val now = System.currentTimeMillis()
                            val inCapture = captureActive()
                            val replacement = if (key.type == KeyType.CHAR &&
                                language == "my" && !pcMode() &&
                                !symbolsLayer && !moreSymbolsLayer &&
                                !numpadLayer)
                                KeyDoubleTapLogic.replacementFor(
                                    key.output, lastTapOutput,
                                    lastTapSecondary,
                                    samePosition = position >= 0 &&
                                        position == lastTapPosition)
                            else null
                            val ic = currentInputConnection
                            // Read enough preceding context to recognize a
                            // Myanmar medial that was reordered before its vowel.
                            val before = if (inCapture) {
                                captureTextBeforeCursor(16)
                            } else {
                                ic?.getTextBeforeCursor(16, 0)?.toString()
                            }
                            // Held-ေ preview is composing text, not a
                            // committed character: clear it instead of
                            // deleting, then insert the secondary (ဗ).
                            val heldPreview = (if (inCapture) {
                                translateCapture && translateMyanmarEPreviewAt != null
                            } else {
                                myanmarEPreviewActive
                            }) && lastTapOutput == "\u1031"
                            val previousMatches = heldPreview ||
                                KeyDoubleTapLogic.insertedMatches(
                                    before, lastTapOutput, prefs.autoAa)
                            if (KeyDoubleTapLogic.shouldSwap(
                                    isMyanmarLayout = language == "my" &&
                                        !pcMode(),
                                    hasSecondary = replacement != null,
                                    previousMatches = previousMatches,
                                    withinWindow = now - lastTapAt <
                                        prefs.doubleTapWindowMs
                                )) {
                                // Co-occurring sign pairs keep the base
                                // sign and add the secondary (ပြ +
                                // double-ြ -> ပြဲ, not ပဲ; ကျ -> ကျှ,
                                // ကွ -> ကွာ, ကံ -> ကံ့). The reverse
                                // direction plain-swaps (ကာ +
                                // double-ါ -> ကွ, not ကွာ; v2.80).
                                val coPlan = if (heldPreview) null else
                                    KeyDoubleTapLogic.coOccurringPlan(
                                        before, lastTapOutput,
                                        replacement!!, prefs.autoAa)
                                if (coPlan != null) {
                                    if (coPlan.deleteCount > 0) {
                                        if (inCapture) {
                                            captureDeleteBeforeCursor(
                                                coPlan.deleteCount)
                                        } else {
                                            ic?.deleteSurroundingText(
                                                coPlan.deleteCount, 0)
                                        }
                                    }
                                    if (coPlan.commit.isNotEmpty()) {
                                        when {
                                            coPlan.viaCommitChar ->
                                                commitChar(coPlan.commit)
                                            inCapture ->
                                                captureCommitRaw(coPlan.commit)
                                            else -> ic?.commitText(
                                                coPlan.commit, 1)
                                        }
                                    }
                                } else if (heldPreview) {
                                    resolveMyanmarEPending()
                                    commitChar(replacement!!)
                                } else {
                                    val reorderedReplacement =
                                        KeyDoubleTapLogic.reorderedMedialReplacement(
                                            before, lastTapOutput, replacement!!)
                                    val deleteCount =
                                        KeyDoubleTapLogic.replacementDeleteCount(
                                            before, lastTapOutput, prefs.autoAa
                                        ).coerceAtLeast(1)
                                    if (inCapture) {
                                        captureDeleteBeforeCursor(deleteCount)
                                        if (reorderedReplacement != null) {
                                            captureCommitRaw(reorderedReplacement)
                                        } else {
                                            commitChar(replacement)
                                        }
                                    } else {
                                        ic?.deleteSurroundingText(deleteCount, 0)
                                        if (reorderedReplacement != null) {
                                            // Replace only the reordered medial and
                                            // restore every suffix sign (ေ, ့, etc.).
                                            ic?.commitText(reorderedReplacement, 1)
                                        } else {
                                            commitChar(replacement)
                                        }
                                    }
                                }
                                afterCharCommitted()
                                lastTapOutput = ""; lastTapSecondary = null
                                lastTapPosition = -1; lastTapAt = 0
                            } else {
                                onKey(key)
                                val secondary = key.secondary
                                if (key.type == KeyType.CHAR &&
                                    language == "my" && !pcMode() &&
                                    !symbolsLayer && !moreSymbolsLayer &&
                                    !numpadLayer &&
                                    !secondary.isNullOrEmpty() &&
                                    secondary != key.output) {
                                    lastTapOutput = key.output
                                    lastTapSecondary = secondary
                                    lastTapPosition = position
                                    lastTapAt = now
                                } else {
                                    lastTapOutput = ""
                                    lastTapSecondary = null
                                    lastTapPosition = -1; lastTapAt = 0
                                }
                            }
                        }
                    }
                    if (key.type == KeyType.BACKSPACE) stopBackspaceRepeat()
                    stopPcRepeat()
                    altViews = emptyList(); altValues = emptyList()
                    hideOverlay()
                    true
                }
                else -> true
            }
        }
    }

    private fun alternatesFor(key: KeyDef): List<String> {
        if (pcMode() && key.type == KeyType.CHAR) {
            // PC long-press: shifted legend (the faint secondary hint)
            // first, so release-without-slide inserts it; letters also
            // offer the opposite case, then accented variants. The
            // Gboard phone hints baked into Layouts.alternates for a few
            // letters (q→1, p→0, v→[, b→], m→=, x→}) are dropped here —
            // those characters have their own keys on the PC board.
            val out = LinkedHashSet<String>()
            key.secondary?.let { out.add(it) }
            val single = key.output.singleOrNull()
            if (single != null && single.isLetter()) {
                out.add(
                    if (single.isUpperCase()) single.lowercase()
                    else single.uppercase()
                )
            }
            val accents = Layouts.alternates[key.output.lowercase()]
                .orEmpty()
                .filterNot { it.length == 1 && it[0] in "0123456789[]{}=" }
            out.addAll(
                if (single?.isUpperCase() == true) accents.map { it.uppercase() }
                else accents
            )
            out.addAll(key.hold)
            out.remove(key.output)
            return out.toList()
        }
        val base = key.output.lowercase()
        val alts = Layouts.alternates[base] ?: emptyList()
        val cased = if (key.output.firstOrNull()?.isUpperCase() == true) {
            alts.map { it.uppercase() }
        } else alts
        // Gboard hint (secondary) first so release-without-slide inserts
        // what the hint shows, then MBoard shifted/compounds, then holds.
        val out = LinkedHashSet<String>()
        key.secondary?.let { out.add(it) }
        out.addAll(cased)
        out.addAll(key.hold)
        out.remove(key.output)
        // Myanmar layout: long-press offers Myanmar alternates/compounds
        // only — drop anything that is not purely Myanmar-block text
        // (English letters, ASCII digits/symbols like ! [ ] , . / ?,
        // and ÷ × from the shared alternates map).
        if (language == "my" && !numpadLayer) {
            out.removeAll { s ->
                s.isEmpty() || !s.all { c -> c.code in 0x1000..0x109F }
            }
        }
        return out.toList()
    }

    // ------------------------------------------------- overlay (no window)
    /** Clears overlay content but keeps press-effect rings: they
     *  finish their fade on their own. showKeyPreview used to call
     *  removeAllViews() right after pressEffect() on character keys,
     *  deleting the ring before it was ever seen — that is why the
     *  effect appeared to work on some keys and not others. */
    private fun clearOverlayExceptRings() {
        overlay?.let {
            for (i in it.childCount - 1 downTo 0) {
                if (it.getChildAt(i).tag != "press_ring") it.removeViewAt(i)
            }
        }
    }

    private fun hideOverlay() {
        overlay?.let {
            clearOverlayExceptRings()
            it.setOnClickListener(null)
            it.isClickable = false
            it.isFocusable = false
        }
    }

    private fun overlayPos(anchor: View, width: Int, height: Int): Pair<Int, Int> {
        val over = overlay ?: return 0 to 0
        val a = IntArray(2); anchor.getLocationOnScreen(a)
        val o = IntArray(2); over.getLocationOnScreen(o)
        val x = (a[0] - o[0] + anchor.width / 2 - width / 2)
            .coerceIn(dp(2), (over.width - width - dp(2)).coerceAtLeast(dp(2)))
        val top = dp(2)
        val bottom = (over.height - height - dp(2)).coerceAtLeast(top)
        val above = a[1] - o[1] - height - dp(6)
        // Prefer the usual Gboard position above the key. If there is
        // not enough room (e.g. the floating card is near the top),
        // place the popup below the key instead of clipping it offscreen.
        val below = a[1] - o[1] + anchor.height + dp(6)
        val y = (if (above >= top) above else below).coerceIn(top, bottom)
        return x to y
    }

    /** Gboard key-preview bubble above the pressed key. */
    private fun showKeyPreview(anchor: View, label: String) {
        val over = overlay ?: return
        clearOverlayExceptRings()
        val w = dp(54); val h = dp(64)
        val (x, y) = overlayPos(anchor, w, h)
        over.addView(TextView(this).apply {
            text = emojiDisplayText(displayLabel(label))
            textSize = 27f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            if (isEmojiText(label)) emojiTypeface()?.let { typeface = it }
            setTextColor(palette.keyText)
            background = rounded(palette.keyBackground, 14, palette.outline)
            elevation = dp(6).toFloat()
            layoutParams = FrameLayout.LayoutParams(w, h).apply {
                leftMargin = x; topMargin = y
            }
        })
    }

    /**
     * Long-press alternates bar inside the IME window. Returns the option
     * views so the touch handler can slide-select; release inserts.
     * Wraps to a second row when there are many choices.
     */
    private fun showAlternatesOverlay(
        anchor: View, alternates: List<String>
    ): Pair<List<TextView>, View> {
        val over = overlay ?: return emptyList<TextView>() to anchor
        clearOverlayExceptRings()
        // Fit the alternate picker inside narrow phone screens too.
        // Keep at most 8 columns, shrinking cells to a usable 32dp
        // minimum before wrapping additional choices onto another row.
        val perRow = PanelMetrics.alternatePopupColumns(screenWDp())
        val cellW = dp(PanelMetrics.alternatePopupCellWidthDp(screenWDp(), perRow))
        val cellH = dp(52)
        val rows = (alternates.size + perRow - 1) / perRow
        val cols = minOf(alternates.size, perRow)
        val w = cols * cellW + dp(10)
        val h = rows * cellH + dp(10)
        val (x, y) = overlayPos(anchor, w, h)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(palette.keyBackground, 14, palette.outline)
            setPadding(dp(5), dp(5), dp(5), dp(5))
            elevation = dp(8).toFloat()
            layoutParams = FrameLayout.LayoutParams(w, h).apply {
                leftMargin = x; topMargin = y
            }
        }
        val views = mutableListOf<TextView>()
        var i = 0
        while (i < alternates.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (j in 0 until perRow) {
                val alt = alternates.getOrNull(i + j) ?: break
                val tv = TextView(this).apply {
                    text = emojiDisplayText(displayLabel(alt))
                    if (isEmojiText(alt)) emojiTypeface()?.let { typeface = it }
                    textSize = if (alt.length > 2 && !isEmojiText(alt)) 15f else 19f
                    gravity = Gravity.CENTER
                    isSingleLine = true
                    setTextColor(palette.keyText)
                    background = rounded(palette.specialKeyBackground, 10)
                    layoutParams = LinearLayout.LayoutParams(cellW - dp(4), cellH - dp(4))
                        .apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
                }
                views.add(tv)
                row.addView(tv)
            }
            box.addView(row)
            i += perRow
        }
        over.addView(box)
        return views to box
    }

    private fun highlightAlt(views: List<TextView>, index: Int) {
        views.forEachIndexed { i, tv ->
            if (i == index) {
                tv.background = rounded(palette.accent, 10)
                tv.setTextColor(palette.onAccent)
            } else {
                tv.background = rounded(palette.specialKeyBackground, 10)
                tv.setTextColor(palette.keyText)
            }
        }
    }

    /** Tap-to-choose alternates (emoji skin tones): overlay, no window. */
    private fun showAlternates(anchor: View, alternates: List<String>) {
        val (views, _) = showAlternatesOverlay(anchor, alternates)
        views.forEachIndexed { i, tv ->
            tv.isClickable = true
            attachPressEffect(tv)
            tv.setOnClickListener {
                feedback()
                val wasCapture = emojiSearchCapture
                emojiSearchCapture = false
                commit(alternates[i])
                emojiSearchCapture = wasCapture
                emojiRecents.add(alternates[i])
                hideOverlay()
            }
        }
        // Tap elsewhere on the overlay dismisses it.
        overlay?.setOnClickListener { hideOverlay() }
    }

    private fun onKey(key: KeyDef) {
        if (key.type == KeyType.ENTER || key.type == KeyType.SPACE) {
            resolveMyanmarEPending()
        }
        // CHAR/SPACE/ENTER/SHIFT/BACKSPACE already buzzed on touch-down.
        if (key.type !in listOf(KeyType.CHAR, KeyType.SPACE,
                KeyType.ENTER, KeyType.SHIFT, KeyType.BACKSPACE)) {
            feedback()
        }
        when (key.type) {
            KeyType.CHAR -> {
                quickPasteText = null
                undoInsert = null
                undoStack.dismissChip()
                if (pcMode()) {
                    // Ctrl/Alt held: real KeyEvent (Ctrl+C in terminals);
                    // otherwise commit the legend as text. No autocorrect,
                    // auto-capitalize or Myanmar reordering on the PC board.
                    if ((ctrlState > 0 || altState > 0) && key.keyCode != 0) {
                        sendPcKeyEvent(key.keyCode)
                    } else {
                        commit(key.output)
                    }
                    consumePcLatch()
                    updateSuggestionsSoon()
                } else {
                    commitChar(key.output)
                    afterCharCommitted()
                }
            }
            KeyType.FUNCTION -> {
                // Esc / Tab / F1-F12 / arrows / Home / End / PgUp / PgDn /
                // Del: always real KeyEvents with the modifier meta state.
                // Inside capture fields arrows/Home/End/Del edit that
                // field instead of the host app.
                if (captureActive()) {
                    when (key.keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> moveCaptureCursor(-1)
                        KeyEvent.KEYCODE_DPAD_RIGHT -> moveCaptureCursor(1)
                        KeyEvent.KEYCODE_DPAD_UP ->
                            moveCaptureCursorVertical(-1)
                        KeyEvent.KEYCODE_DPAD_DOWN ->
                            moveCaptureCursorVertical(1)
                        KeyEvent.KEYCODE_MOVE_HOME -> captureHomeEnd(false)
                        KeyEvent.KEYCODE_MOVE_END -> captureHomeEnd(true)
                        KeyEvent.KEYCODE_FORWARD_DEL -> captureForwardDelete()
                        else -> if (key.keyCode != 0) sendPcKeyEvent(key.keyCode)
                    }
                } else if (key.keyCode != 0) sendPcKeyEvent(key.keyCode)
                consumePcLatch()
                updateSuggestionsSoon()
            }
            KeyType.CTRL -> {
                ctrlState = (ctrlState + 1) % 3 // off -> latch -> lock -> off
                rebuildKeyboard(); updateSuggestionsSoon()
            }
            KeyType.ALT -> {
                altState = (altState + 1) % 3
                rebuildKeyboard(); updateSuggestionsSoon()
            }
            KeyType.CAPS_LOCK -> {
                capsLock = !capsLock
                rebuildKeyboard(); updateSuggestionsSoon()
            }
            KeyType.PC_FN -> {
                prefs.pcFunctionRow = !prefs.pcFunctionRow
                refresh() // keyboard height changes with the F-row
            }
            KeyType.NUMPAD -> {
                // 1234 beside space (symbols / more-symbols) opens
                // the MBoard numpad.
                numpadLayer = true
                symbolsLayer = false
                moreSymbolsLayer = false
                rebuildKeyboard()
            }
            KeyType.NUMPAD_LANG -> {
                numpadMyanmar = !numpadMyanmar
                rebuildKeyboard()
            }
            KeyType.SPACE -> {
                if (captureActive()) {
                    when {
                        gifSearchCapture ->
                            insertIntoSearch(SearchField.GIF, " ", false)
                        emojiSearchCapture ->
                            insertIntoSearch(SearchField.EMOJI, " ", false)
                        langPickerSide != null ->
                            insertIntoSearch(SearchField.LANG, " ", false)
                        dictCapture ->
                            insertIntoSearch(SearchField.DICT, " ", false)
                        clipSearchCapture ->
                            insertIntoSearch(SearchField.CLIP, " ", false)
                        noteCapture -> appendNoteDraft(" ")
                        else -> appendTranslateInput(" ")
                    }
                    onCaptureChanged()
                } else if (pcMode()) {
                    if (ctrlState > 0 || altState > 0) {
                        sendPcKeyEvent(KeyEvent.KEYCODE_SPACE)
                    } else commit(" ")
                    consumePcLatch()
                    updateSuggestionsSoon()
                } else if (numpadLayer) {
                    // MBoard pad: space is a plain space and the
                    // pad stays up (no shortcut/autocorrect).
                    commit(" "); updateSuggestionsSoon()
                } else handleSpace()
            }
            KeyType.ENTER -> {
                if (clipSearchCapture) {
                    // Enter = done searching: full panel, filtered
                    // list and query stay (emoji-search style).
                    exitClipboardSearch(keepQuery = true)
                    return
                }
                if (dictCapture) {
                    handler.removeCallbacks(dictDebounce)
                    lookupDictionary(dictQuery)
                    return
                }
                if (gifSearchCapture) {
                    submitGifSearch()
                    return
                }
                if (emojiSearchMode) {
                    // Enter = done searching: remember the term and
                    // drop back to the full emoji panel (results stay).
                    prefs.rememberEmojiSearch(emojiQuery)
                    exitEmojiSearch(keepQuery = true)
                    return
                }
                if (langPickerSide != null) {
                    // Enter picks the first match, Gboard-style.
                    val first = langPickerItems().firstOrNull {
                        it.code != TranslateLanguage.AUTO_CODE ||
                            langPickerSide == 0
                    }
                    if (first != null) pickLanguage(first) else closeLangPicker()
                    return
                }
                if (emojiSearchCapture) {
                    emojiSearchCapture = false
                    showPanel(Panel.EMOJI)
                    return
                }
                if (translateCapture) {
                    // Enter inserts a line break while composing; translation is
                    // started only from the explicit Translate action.
                    appendTranslateInput("\n")
                    return
                }
                if (noteCapture) {
                    appendNoteDraft("\n")
                    return
                }
                if (pcMode() && (ctrlState > 0 || altState > 0)) {
                    sendPcKeyEvent(KeyEvent.KEYCODE_ENTER)
                    consumePcLatch()
                    updateSuggestionsSoon()
                    return
                }
                if (pcMode()) consumePcLatch()
                learnCurrentWord()
                // WhatsApp Enter = new line (opt-in, GboardSamsung idea):
                // commit a line break instead of the editor Send action.
                val pkg = currentInputEditorInfo?.packageName
                if (prefs.whatsappEnterNewline &&
                    (pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b")) {
                    commit("\n")
                    updateSuggestionsSoon()
                    return
                }
                val action = currentInputEditorInfo?.imeOptions
                    ?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
                val sent = action != EditorInfo.IME_ACTION_NONE &&
                    action != EditorInfo.IME_ACTION_UNSPECIFIED &&
                    sendDefaultEditorAction(true)
                if (!sent) commit("\n")
                updateSuggestionsSoon()
            }
            KeyType.BACKSPACE -> {
                if (pcMode() && (ctrlState > 0 || altState > 0)) {
                    sendPcKeyEvent(KeyEvent.KEYCODE_DEL)
                    consumePcLatch()
                    updateSuggestionsSoon()
                } else deleteOne()
            }
            KeyType.SHIFT -> {
                if (pcMode()) {
                    // PC Shift is a one-shot latch; Caps is its own key.
                    shift = if (shift == Shift.ONCE) Shift.OFF else Shift.ONCE
                } else {
                    val now = System.currentTimeMillis()
                    shift = when {
                        shift == Shift.CAPS -> Shift.OFF
                        shift == Shift.ONCE && now - lastShiftTap < 350 -> Shift.CAPS
                        shift == Shift.ONCE -> Shift.OFF
                        else -> Shift.ONCE
                    }
                    lastShiftTap = now
                }
                rebuildKeyboard()
            }
            KeyType.SWITCH_LANG -> switchLanguage()
            KeyType.SYMBOLS -> {
                symbolsLayer = true
                moreSymbolsLayer = false
                numpadLayer = false
                rebuildKeyboard()
            }
            KeyType.MORE_SYMBOLS -> {
                moreSymbolsLayer = true
                symbolsLayer = false
                numpadLayer = false
                rebuildKeyboard()
            }
            KeyType.LETTERS -> {
                symbolsLayer = false
                moreSymbolsLayer = false
                numpadLayer = false
                rebuildKeyboard()
            }
            KeyType.EMOJI -> showPanel(Panel.EMOJI)
        }
    }

    /**
     * Space key: shortcut expansion, autocorrect, double-space period,
     * next-word learning — Gboard/MBoard behaviour.
     */
    private fun handleSpace() {
        resolveMyanmarEPending()
        val ic = currentInputConnection ?: return
        val now = System.currentTimeMillis()
        val before = ic.getTextBeforeCursor(64, 0)?.toString() ?: ""
        // Double-space -> ". " (or "။ " in Myanmar).
        if (!fieldNoCorrect && prefs.doubleSpacePeriod &&
            now - lastSpaceAt < 650 &&
            before.endsWith(" ") && before.length >= 2 &&
            !before[before.length - 2].isWhitespace() &&
            before[before.length - 2] !in ".!?။၊") {
            ic.deleteSurroundingText(1, 0)
            commit(if (language == "my") "။ " else ". ")
            lastSpaceAt = 0
            maybeAutoShift()
            updateSuggestionsSoon()
            return
        }
        lastSpaceAt = now
        val word = currentWord()
        // A token containing a digit ("123abc", amount, phone) is
        // never shortcut-expanded, autocorrected or learned.
        val wordAction = TypingTokenLogic.wordActionAllowed(before)
        // Personal shortcut expansion (case-sensitive). A shortcut
        // just reverted with Backspace is exempt once, so Space again
        // keeps the trigger as typed.
        val shortcutExemptNow = shortcutExempt == word && word.isNotEmpty()
        if (shortcutExemptNow) shortcutExempt = null
        val expansion = if (wordAction && !incognito() &&
            !shortcutExemptNow) shortcuts.get(word) else null
        if (expansion != null) {
            val expanded = expansion
            ic.deleteSurroundingText(word.length, 0)
            commit("$expanded ")
            // Backspace right after reverts to the trigger (same
            // mechanism as the autocorrect revert below).
            autocorrectRevert = expanded to word
            updateSuggestionsSoon()
            return
        }
        // Autocorrect (conservative) with Undo chip. A word the user
        // just reverted with Backspace is exempt once, so pressing
        // Space again keeps their original instead of re-fixing it.
        var typed = word
        val exempt = autocorrectExempt == word && word.isNotEmpty()
        if (exempt) autocorrectExempt = null
        // Script-aware, not layout-aware: only a confidently pure
        // Latin word may be English-autocorrected — never Myanmar
        // or mixed-script text, whatever layout typed it. This also
        // matches the correction previewed in the suggestion strip.
        if (!exempt && prefs.autoCorrect && !fieldNoCorrect && wordAction &&
            LanguageDetection.detect(word).isPureLatin) {
            val fixed = Dictionary.autoCorrect(word, recentWords.all())
            if (fixed != null && fixed != word) {
                ic.deleteSurroundingText(word.length, 0)
                commit(fixed)
                typed = fixed
                undoInsert = null
                // Offer revert via suggestion chip.
                autocorrectRevert = fixed to word
            }
        }
        // Learn word + bigram for next-word suggestions. Mixed-script
        // tokens are never learned as ordinary dictionary words.
        if (!incognito() && wordAction && typed.length >= 2 &&
            LanguageDetection.detect(typed).isLearnable) {
            val prev = Regex("[A-Za-z']+|\\S+").findAll(
                before.dropLast(word.length).trimEnd()).lastOrNull()?.value
            recentWords.learn(typed)
            if (prev != null &&
                LanguageDetection.detect(prev).script !=
                    LanguageDetection.Script.MIXED) {
                bigrams.learn(prev, typed)
            }
        }
        commit(" ")
        maybeAutoShift()
        updateSuggestionsSoon()
    }

    /**
     * After ". " / "! " / "? " (or a newline) light Shift for the next
     * letter, Gboard-style — auto-capitalize used to happen invisibly
     * with Shift unlit, which read as a bug. Typing the letter (or
     * tapping Shift) consumes it as usual.
     */
    private fun maybeAutoShift() {
        if (!prefs.autoCapitalize || language != "en" || fieldNoCorrect ||
            shift != Shift.OFF || captureActive()) return
        val before = currentInputConnection
            ?.getTextBeforeCursor(8, 0)?.toString() ?: return
        val atSentenceStart = before.isEmpty() ||
            Regex("[.!?]\\s$").containsMatchIn(before) ||
            Regex("\\n\\s*$").containsMatchIn(before)
        if (atSentenceStart) {
            shift = Shift.ONCE
            rebuildKeyboard()
        }
    }

    /** (corrected, original) from the last Space autocorrect, while
     *  the corrected word + trailing space is still at the cursor.
     *  Backspace reverts it (Gboard/SwiftKey); the undo chip does too. */
    private var autocorrectRevert: Pair<String, String>? = null

    /** Trigger just reverted from a shortcut expansion; exempt once. */
    private var shortcutExempt: String? = null

    /** Original word reverted via Backspace: skip autocorrect for it
     *  on the next Space so the user's spelling sticks. */
    private var autocorrectExempt: String? = null

    /** Myanmar Smart Input pending \u1031 state (see MyanmarEInputLogic). */
    private var myanmarEState = MyanmarEInputLogic.State()
    /** Separate Smart Input state for keyboard-owned panel editors. */
    private var captureMyanmarEState = MyanmarEInputLogic.State()
    // held-ေ is shown immediately as composing text, then replaced by
    // the resolved canonical sequence when the next key is typed.
    private var myanmarEPreviewActive = false

    /** Drop a provisional pending \u1031 before a non-character
     *  action; always clears the pending state. */
    private fun resolveMyanmarEPending() {
        val st = myanmarEState
        myanmarEState = MyanmarEInputLogic.State()
        if (captureActive()) {
            resolveTranslateMyanmarEPending()
            return
        }
        val ic = currentInputConnection ?: return
        if (myanmarEPreviewActive) {
            myanmarEPreviewActive = false
            ic.setComposingText("", 1)
            ic.finishComposingText()
            return
        }
        val before = ic.getTextBeforeCursor(2, 0)?.toString() ?: return
        if (MyanmarEInputLogic.dropProvisionalOnOtherAction(before, st)) {
            ic.deleteSurroundingText(1, 0)
        }
    }

    private fun clearTranslateMyanmarState() {
        captureMyanmarEState = MyanmarEInputLogic.State()
        translateMyanmarEPreviewAt = null
    }

    private fun translateDisplayText(): CharSequence {
        val at = translateMyanmarEPreviewAt?.coerceIn(0, translateInput.length)
            ?: return translateInput
        return SpannableStringBuilder(translateInput).apply {
            insert(at, "\u1031")
            setSpan(
                UnderlineSpan(), at, at + 1,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
    }

    private fun translateLogicalIndex(displayIndex: Int): Int {
        val at = translateMyanmarEPreviewAt?.coerceIn(0, translateInput.length)
        val adjusted = if (at != null && displayIndex > at) displayIndex - 1
            else displayIndex
        return adjusted.coerceIn(0, translateInput.length)
    }

    private fun translateDisplayCursor(logicalCursor: Int): Int {
        val clamped = logicalCursor.coerceIn(0, translateInput.length)
        val at = translateMyanmarEPreviewAt?.coerceIn(0, translateInput.length)
        return if (at != null && clamped >= at) clamped + 1 else clamped
    }

    private fun resolveTranslateMyanmarEPending() {
        val st = captureMyanmarEState
        val previewAt = translateMyanmarEPreviewAt
        clearTranslateMyanmarState()
        if (!translateCapture) return
        val editor = translateCapturePreview
        if (previewAt != null) {
            val rawStart = editor?.selectionStart?.takeIf { it >= 0 }
                ?: (previewAt + 1)
            val rawEnd = editor?.selectionEnd?.takeIf { it >= 0 } ?: rawStart
            if (rawStart == rawEnd) {
                val adjusted = if (rawStart > previewAt) rawStart - 1 else rawStart
                translateCursorPosition = adjusted.coerceIn(0, translateInput.length)
            }
            onCaptureChanged()
            return
        }
        if (editor == null) return
        val rawStart = editor.selectionStart.takeIf { it >= 0 } ?: return
        val rawEnd = editor.selectionEnd.takeIf { it >= 0 } ?: rawStart
        if (rawStart != rawEnd) return
        val cursor = rawStart.coerceIn(0, translateInput.length)
        if (MyanmarEInputLogic.dropProvisionalOnOtherAction(
                translateInput.substring(0, cursor), st)
        ) {
            translateInput = translateInput.removeRange(cursor - 1, cursor)
            translateCursorPosition = cursor - 1
            onCaptureChanged()
        }
    }

    private fun resolveMyanmarAutoAa(before: String, output: String): String {
        if (!prefs.autoAa ||
            (output != "ာ" && output != "ါ" && output != "ော" && output != "ေါ")) {
            return output
        }
        val consonants = "ကခဂဃငစဆနဇဈဉဋဌဍဎဏတထဒဓနပဖဗဘမယရလဝသဟဠအ"
        var medial = false
        var base: Char? = null
        var i = before.length - 1
        while (i >= 0) {
            val c = before[i]
            when {
                c in "ျြွှ" -> medial = true
                c == 'ေ' -> Unit
                c in consonants -> { base = c; break }
                else -> break
            }
            i--
        }
        if (base == null) return output
        val tall = !medial && base in "ခဂငဒပဝ"
        return when (output) {
            "ာ", "ါ" -> if (tall) "ါ" else "ာ"
            else -> if (tall) "ေါ" else "ော"
        }
    }

    /** Android's system input method picker (globe long-press).
     *  Never throws into the touch handler. */
    private fun showInputMethodPicker() {
        resolveMyanmarEPending()
        try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE)
                as? InputMethodManager
            imm?.showInputMethodPicker()
        } catch (e: Exception) {
            // Picker unavailable on this device/ROM: stay on Linka.
        }
    }

    private fun afterCharCommitted() {
        if (shift == Shift.ONCE) {
            shift = Shift.OFF
            rebuildKeyboard()
        }
        updateSuggestionsSoon()
    }

    private fun switchLanguage() {
        resolveMyanmarEPending()
        // Globe key / Space flick cycle:
        // English -> မြန်မာ -> Computer (PC) -> English …
        PcToggleLogic.rememberReturn(language)?.let {
            prefs.pcReturnLanguage = it
        }
        language = PcToggleLogic.nextLanguage(
            language, prefs.pcLayoutEnabled)
        prefs.language = language
        symbolsLayer = false
        numpadLayer = false
        moreSymbolsLayer = false
        shift = Shift.OFF
        capsLock = false; ctrlState = 0; altState = 0
        // An explicit switch wins over the forced-English restore
        // remembered for emoji/GIF/language search: exiting search
        // must not undo the language the user just picked (v2.37).
        splitPrevLanguage = null
        // Every tool panel stays open on a language switch (v2.37,
        // Han: panel အကုန်): refresh() rebuilds the current panel,
        // so panels with keys under them (dictionary, notepad
        // editor, emoji/GIF search, translate, language picker)
        // just change language under the panel, and panels without
        // keys keep showing until closed onto the new language.
        // Panel/capture state (queries, drafts, cursors) lives in
        // fields, so the rebuild preserves it.
        refresh()
    }

    // -------------------------------------------------- computer layout
    /** Meta state for PC KeyEvents from the sticky modifiers. */
    private fun pcMetaState(): Int {
        var meta = 0
        if (ctrlState > 0) meta = meta or KeyEvent.META_CTRL_ON or
            KeyEvent.META_CTRL_LEFT_ON
        if (altState > 0) meta = meta or KeyEvent.META_ALT_ON or
            KeyEvent.META_ALT_LEFT_ON
        if (shift != Shift.OFF) meta = meta or KeyEvent.META_SHIFT_ON or
            KeyEvent.META_SHIFT_LEFT_ON
        if (capsLock) meta = meta or KeyEvent.META_CAPS_LOCK_ON
        return meta
    }

    /** Sends a real key down/up pair, so terminal/remote apps see
     *  Tab, Esc, arrows, F-keys and Ctrl/Alt combos as hardware keys. */
    private fun sendPcKeyEvent(code: Int) {
        val ic = currentInputConnection ?: return
        val now = System.currentTimeMillis()
        val meta = pcMetaState()
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, meta))
    }

    /** After a key uses them, latched (not locked) Ctrl/Alt and the
     *  one-shot Shift turn off and the board redraws its legends. */
    private fun consumePcLatch() {
        var changed = false
        if (ctrlState == 1) { ctrlState = 0; changed = true }
        if (altState == 1) { altState = 0; changed = true }
        if (shift == Shift.ONCE) { shift = Shift.OFF; changed = true }
        if (changed) rebuildKeyboard()
    }

    private var pcRepeatKey: KeyDef? = null
    private var pcRepeatView: View? = null
    private val pcRepeatRunnable = object : Runnable {
        override fun run() {
            val key = pcRepeatKey ?: return
            pcRepeatView?.let { pressEffect(it) }
            pcRepeatAction(key)
            handler.postDelayed(this, 70)
        }
    }

    private fun startPcRepeat(key: KeyDef, view: View? = null) {
        pcRepeatKey = key
        pcRepeatView = view
        handler.postDelayed(pcRepeatRunnable, 70)
    }

    private fun stopPcRepeat() {
        pcRepeatKey = null
        pcRepeatView = null
        handler.removeCallbacks(pcRepeatRunnable)
    }

    /** One repeat tick while a PC key is held. Does not consume the
     *  latch — that happens once, when the finger lifts. */
    private fun pcRepeatAction(key: KeyDef) {
        when (key.type) {
            KeyType.CHAR -> {
                if ((ctrlState > 0 || altState > 0) && key.keyCode != 0) {
                    sendPcKeyEvent(key.keyCode)
                } else commit(key.output)
            }
            KeyType.FUNCTION -> if (key.keyCode != 0) sendPcKeyEvent(key.keyCode)
            KeyType.ENTER -> {
                if (ctrlState > 0 || altState > 0) {
                    sendPcKeyEvent(KeyEvent.KEYCODE_ENTER)
                } else commit("\n")
            }
            KeyType.BACKSPACE -> {
                if (ctrlState > 0 || altState > 0) {
                    sendPcKeyEvent(KeyEvent.KEYCODE_DEL)
                } else deleteOne()
            }
            else -> {}
        }
    }

    // ------------------------------------------------------------ text input
    /** Typing is being captured by a search/translate field. */
    private fun captureActive(): Boolean =
        gifSearchCapture || emojiSearchCapture || translateCapture ||
            noteCapture || dictCapture || clipSearchCapture ||
            langPickerSide != null


    // ------------------------------------------------ capture cursor
    /** Which of Linka's own search fields is capturing typing. */
    private enum class SearchField { EMOJI, GIF, LANG, DICT, CLIP }

    private fun activeSearchField(): SearchField? = when {
        gifSearchCapture -> SearchField.GIF
        emojiSearchCapture -> SearchField.EMOJI
        dictCapture -> SearchField.DICT
        clipSearchCapture -> SearchField.CLIP
        langPickerSide != null -> SearchField.LANG
        else -> null
    }

    private fun searchQuery(f: SearchField): String = when (f) {
        SearchField.EMOJI -> emojiQuery
        SearchField.GIF -> gifQuery
        SearchField.LANG -> langQuery
        SearchField.DICT -> dictQuery
        SearchField.CLIP -> clipQuery
    }

    private fun searchSelection(f: SearchField): Pair<Int, Int> =
        CaptureCursorLogic.bounds(searchQuery(f), when (f) {
            SearchField.EMOJI -> emojiSelStart
            SearchField.GIF -> gifSelStart
            SearchField.LANG -> langSelStart
            SearchField.DICT -> dictSelStart
            SearchField.CLIP -> clipSelStart
        }, when (f) {
            SearchField.EMOJI -> emojiSelEnd
            SearchField.GIF -> gifSelEnd
            SearchField.LANG -> langSelEnd
            SearchField.DICT -> dictSelEnd
            SearchField.CLIP -> clipSelEnd
        })

    private fun setSearchEdit(f: SearchField, edit: CaptureCursorLogic.Edit) {
        when (f) {
            SearchField.EMOJI -> {
                emojiQuery = edit.text
                emojiSelStart = edit.selStart; emojiSelEnd = edit.selEnd
            }
            SearchField.GIF -> {
                gifQuery = edit.text
                gifSelStart = edit.selStart; gifSelEnd = edit.selEnd
            }
            SearchField.LANG -> {
                langQuery = edit.text
                langSelStart = edit.selStart; langSelEnd = edit.selEnd
            }
            SearchField.DICT -> {
                dictQuery = edit.text
                dictSelStart = edit.selStart; dictSelEnd = edit.selEnd
            }
            SearchField.CLIP -> {
                clipQuery = edit.text
                clipSelStart = edit.selStart; clipSelEnd = edit.selEnd
            }
        }
    }

    private fun setSearchQuery(f: SearchField, value: String) {
        setSearchEdit(f, CaptureCursorLogic.Edit(value, value.length, value.length))
    }

    /** Adopt the field's live selection (tap / drag handle) as state. */
    private fun syncSearchSelection(f: SearchField) {
        val field = when (f) {
            SearchField.LANG -> langSearchField
            SearchField.DICT -> dictField
            SearchField.CLIP -> clipSearchField
            else -> emojiSearchField
        }
        val start = field?.selectionStart?.takeIf { it >= 0 } ?: return
        val end = field?.selectionEnd?.takeIf { it >= 0 } ?: start
        val (from, to) = CaptureCursorLogic.bounds(searchQuery(f), start, end)
        setSearchEdit(f, CaptureCursorLogic.Edit(searchQuery(f), from, to))
    }

    private fun deleteSearchWord(f: SearchField) {
        syncSearchSelection(f)
        val (from, to) = searchSelection(f)
        setSearchEdit(f, CaptureCursorLogic.deleteWordBefore(
            searchQuery(f), from, to))
    }

    private fun deleteSearchOne(f: SearchField) {
        syncSearchSelection(f)
        val (from, to) = searchSelection(f)
        val query = searchQuery(f)
        if (from == to && from > 0 &&
            query.getOrNull(from - 1) == MyanmarEInputLogic.E) {
            setSearchEdit(f, CaptureCursorLogic.Edit(
                query.removeRange(from - 1, from), from - 1, from - 1))
            return
        }
        setSearchEdit(f, CaptureCursorLogic.deleteBefore(query, from, to))
    }

    private fun deleteSearchCount(f: SearchField, count: Int) {
        syncSearchSelection(f)
        val (from, to) = searchSelection(f)
        setSearchEdit(f, CaptureCursorLogic.deleteCountBefore(
            searchQuery(f), from, to, count))
    }

    private fun searchBeforeCursor(f: SearchField, maxLen: Int): String {
        syncSearchSelection(f)
        val cursor = searchSelection(f).first
        return searchQuery(f).substring(
            (cursor - maxLen).coerceAtLeast(0), cursor)
    }

    /**
     * Insert [value] at the search cursor, replacing any selection.
     * [smartChar] runs the Myanmar ordering rules on the text before
     * the cursor (single key taps); otherwise the search space rules.
     */
    private fun insertIntoSearch(
        f: SearchField, value: String, smartChar: Boolean
    ) {
        syncSearchSelection(f)
        val query = searchQuery(f)
        val (from, to) = searchSelection(f)
        val prefix = query.substring(0, from)
        val nextPrefix = if (smartChar) appendCaptureChar(prefix, value)
            else appendSearchCapture(prefix, value)
        setSearchEdit(f, CaptureCursorLogic.Edit(
            nextPrefix + query.substring(to),
            nextPrefix.length, nextPrefix.length))
    }

    /**
     * Tap-to-place cursor for Linka's own EditTexts. The IME window
     * does not reliably focus/place on tap, so compute the offset
     * from the tap point ourselves. Short taps only: long-press
     * selection and handle drags keep the platform behaviour.
     * The touch is never consumed.
     */
    private fun attachTapCursor(editor: EditText, onMoved: (Int) -> Unit) {
        var downAt = 0L
        var downX = 0f
        var downY = 0f
        editor.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pressEffect(v)
                    downAt = event.eventTime
                    downX = event.x; downY = event.y
                }
                MotionEvent.ACTION_UP -> {
                    val moved = kotlin.math.abs(event.x - downX) +
                        kotlin.math.abs(event.y - downY)
                    if (event.eventTime - downAt < 400 && moved < dp(24)) {
                        val layout = editor.layout
                        if (layout != null) {
                            val x = (event.x - editor.paddingLeft +
                                editor.scrollX).toInt()
                            val y = (event.y - editor.paddingTop +
                                editor.scrollY).toInt()
                            val line = layout.getLineForVertical(y)
                            val offset = layout
                                .getOffsetForHorizontal(line, x.toFloat())
                                .coerceIn(0, editor.text?.length ?: 0)
                            editor.post {
                                editor.requestFocus()
                                editor.setSelection(offset)
                                onMoved(offset)
                            }
                        }
                    }
                }
            }
            false
        }
    }

    /** Move the capture field cursor; false when not capturing. */
    private fun moveCaptureCursor(direction: Int): Boolean {
        val f = activeSearchField()
        if (f != null) {
            syncSearchSelection(f)
            val (from, to) = searchSelection(f)
            setSearchEdit(f, CaptureCursorLogic.move(
                searchQuery(f), from, to, direction))
            onCaptureChanged()
            return true
        }
        if (noteCapture) {
            val editor = notePreview ?: return true
            val start = editor.selectionStart.takeIf { it >= 0 }
                ?: noteDraft.length
            val end = editor.selectionEnd.takeIf { it >= 0 } ?: start
            val edit = CaptureCursorLogic.move(noteDraft, start, end, direction)
            noteCursorPosition = edit.selStart
            editor.requestFocus()
            editor.setSelection(edit.selStart, edit.selEnd)
            return true
        }
        if (translateCapture) {
            val editor = translateCapturePreview ?: return true
            val rawStart = editor.selectionStart.takeIf { it >= 0 }
                ?: translateDisplayCursor(translateInput.length)
            val rawEnd = editor.selectionEnd.takeIf { it >= 0 } ?: rawStart
            val edit = CaptureCursorLogic.move(translateInput,
                translateLogicalIndex(rawStart),
                translateLogicalIndex(rawEnd), direction)
            translateCursorPosition = edit.selStart
            editor.requestFocus()
            editor.setSelection(translateDisplayCursor(edit.selStart),
                translateDisplayCursor(edit.selEnd))
            return true
        }
        return false
    }

    /** Vertical cursor move inside capture fields (spacebar drag). */
    private fun moveCaptureCursorVertical(direction: Int): Boolean {
        val f = activeSearchField()
        if (f != null) {
            // Single-line search: up = start, down = end.
            val pos = if (direction < 0) 0 else searchQuery(f).length
            setSearchEdit(f, CaptureCursorLogic.Edit(searchQuery(f), pos, pos))
            onCaptureChanged()
            return true
        }
        val editor = when {
            noteCapture -> notePreview
            translateCapture -> translateCapturePreview
            else -> return false
        } ?: return true
        val layout = editor.layout ?: return true
        val cursor = editor.selectionStart.takeIf { it >= 0 }
            ?: editor.text?.length ?: 0
        val line = layout.getLineForOffset(cursor)
        val target = (line + direction).coerceIn(0, layout.lineCount - 1)
        val offset = if (target == line) {
            if (direction < 0) 0 else editor.text?.length ?: 0
        } else {
            layout.getOffsetForHorizontal(
                target, layout.getPrimaryHorizontal(cursor))
        }.coerceIn(0, editor.text?.length ?: 0)
        editor.requestFocus()
        editor.setSelection(offset)
        if (noteCapture) noteCursorPosition = offset
        if (translateCapture)
            translateCursorPosition = translateLogicalIndex(offset)
        return true
    }

    /** PC Home/End/Del inside capture fields. */
    private fun captureHomeEnd(toEnd: Boolean) {
        val f = activeSearchField()
        if (f != null) {
            val pos = if (toEnd) searchQuery(f).length else 0
            setSearchEdit(f, CaptureCursorLogic.Edit(searchQuery(f), pos, pos))
            onCaptureChanged()
            return
        }
        val editor = when {
            noteCapture -> notePreview
            translateCapture -> translateCapturePreview
            else -> null
        } ?: return
        val pos = if (toEnd) editor.text?.length ?: 0 else 0
        editor.requestFocus()
        editor.setSelection(pos)
        if (noteCapture) noteCursorPosition = pos
        if (translateCapture)
            translateCursorPosition = translateLogicalIndex(pos)
    }

    private fun captureForwardDelete() {
        val f = activeSearchField()
        if (f != null) {
            syncSearchSelection(f)
            val (from, to) = searchSelection(f)
            setSearchEdit(f, CaptureCursorLogic.deleteAfter(
                searchQuery(f), from, to))
            onCaptureChanged()
            return
        }
        if (noteCapture) {
            val editor = notePreview
            val start = editor?.selectionStart?.takeIf { it >= 0 }
                ?: noteDraft.length
            val end = editor?.selectionEnd?.takeIf { it >= 0 } ?: start
            val edit = CaptureCursorLogic.deleteAfter(noteDraft, start, end)
            noteDraft = edit.text
            noteCursorPosition = edit.selStart
            onCaptureChanged()
            return
        }
        if (translateCapture && !translateBusy) {
            val editor = translateCapturePreview
            val rawStart = editor?.selectionStart?.takeIf { it >= 0 }
                ?: translateDisplayCursor(translateInput.length)
            val rawEnd = editor?.selectionEnd?.takeIf { it >= 0 } ?: rawStart
            val edit = CaptureCursorLogic.deleteAfter(translateInput,
                translateLogicalIndex(rawStart),
                translateLogicalIndex(rawEnd))
            translateInput = edit.text
            translateCursorPosition = edit.selStart
            translateResult = null
            translateStatus = ""
            onCaptureChanged()
        }
    }

    /** A captured field changed: live-update its UI in place. */
    private fun onCaptureChanged() {
        when {
            gifSearchMode -> { updateGifSearchField(); handler.removeCallbacks(gifSearchDebounce); handler.postDelayed(gifSearchDebounce, 180) }
            emojiSearchMode -> {
                updateEmojiSearchField()
                handler.removeCallbacks(emojiSearchDebounce)
                handler.postDelayed(emojiSearchDebounce, 90)
            }
            clipSearchCapture -> {
                updateClipboardSearchField()
                handler.removeCallbacks(clipSearchDebounce)
                handler.postDelayed(clipSearchDebounce, 90)
            }
            dictCapture -> {
                updateDictField()
                handler.removeCallbacks(dictDebounce)
                handler.postDelayed(dictDebounce, 400)
            }
            langPickerSide != null -> {
                updateLangSearchField()
                handler.removeCallbacks(langSearchDebounce)
                handler.postDelayed(langSearchDebounce, 80)
            }
            noteCapture -> {
                notePreview?.let { editor ->
                    val display = noteDraft
                    if (editor.text.toString() != display) {
                        val cursor = noteCursorPosition
                            ?: editor.selectionStart.takeIf { it >= 0 }
                            ?: display.length
                        editor.setText(display)
                        editor.setSelection(cursor.coerceIn(0, display.length))
                        noteCursorPosition = null
                    }
                    editor.hint = "Type your note…"
                }
                updateSuggestionsSoon()
            }
            translateCapture -> {
                translateCapturePreview?.let { editor ->
                    val display = translateDisplayText()
                    if (editor.text.toString() != display.toString()) {
                        val cursor = translateCursorPosition
                            ?: translateLogicalIndex(
                                editor.selectionStart.takeIf { it >= 0 }
                                    ?: display.length
                            )
                        editor.setText(display)
                        editor.setSelection(translateDisplayCursor(cursor))
                        translateCursorPosition = null
                    }
                    editor.hint = "Type or paste text to translate…"
                    editor.isCursorVisible = !translateBusy
                }
                translateCaptureCount?.text = "${translateInput.length} / 2,000"
                updateSuggestionsSoon()
            }
            else -> updateSuggestionsSoon()
        }
    }

    /** Inserts only within the translation limit and refreshes the live editor. */
    private fun appendTranslateInput(value: String) {
        if (value.isEmpty() || translateBusy) return
        val editor = translateCapturePreview
        val previewAt = translateMyanmarEPreviewAt
        val prevState = captureMyanmarEState
        val rawStart = editor?.selectionStart?.takeIf { it >= 0 }
            ?: translateDisplayCursor(translateInput.length)
        val rawEnd = editor?.selectionEnd?.takeIf { it >= 0 } ?: rawStart
        val start = translateLogicalIndex(rawStart)
        val end = translateLogicalIndex(rawEnd)
        clearTranslateMyanmarState()
        var insertAt = minOf(start, end).coerceIn(0, translateInput.length)
        val replaceEnd = maxOf(start, end).coerceIn(insertAt, translateInput.length)
        var base = translateInput
        if (insertAt == replaceEnd && previewAt == null &&
            MyanmarEInputLogic.dropProvisionalOnOtherAction(
                base.substring(0, insertAt), prevState)
        ) {
            base = base.removeRange(insertAt - 1, insertAt)
            insertAt -= 1
            val remaining = 2_000 - base.length
            val accepted = if (remaining > 0) value.take(remaining) else ""
            translateInput = base.substring(0, insertAt) + accepted +
                base.substring(insertAt)
            translateCursorPosition = insertAt + accepted.length
            translateResult = null
            translateStatus = ""
            onCaptureChanged()
            return
        }
        val remaining = 2_000 - (base.length - (replaceEnd - insertAt))
        if (remaining <= 0) {
            if (previewAt != null) {
                translateCursorPosition = insertAt
                onCaptureChanged()
            }
            return
        }
        val accepted = value.take(remaining)
        translateInput = base.substring(0, insertAt) + accepted +
            base.substring(replaceEnd)
        translateCursorPosition = insertAt + accepted.length
        translateResult = null
        translateStatus = ""
        onCaptureChanged()
    }

    /** Applies Myanmar ordering rules to Translate text before the cursor. */
    private fun appendTranslateCaptureChar(output: String) {
        if (output.isEmpty() || translateBusy) return
        val editor = translateCapturePreview
        val previewAt = translateMyanmarEPreviewAt?.coerceIn(0, translateInput.length)
        val rawStart = editor?.selectionStart?.takeIf { it >= 0 }
            ?: translateDisplayCursor(translateInput.length)
        val rawEnd = editor?.selectionEnd?.takeIf { it >= 0 } ?: rawStart
        val fromLogical = translateLogicalIndex(rawStart)
        val toLogical = translateLogicalIndex(rawEnd)
        val from = minOf(fromLogical, toLogical)
        val to = maxOf(fromLogical, toLogical)
        val previewStillAtCursor =
            previewAt != null && rawStart == previewAt + 1 && rawEnd == previewAt + 1
        var state = captureMyanmarEState
        val hadPreview = previewAt != null
        if (hadPreview && !previewStillAtCursor) {
            // Cursor moved away or text was selected while held-ေ was shown.
            clearTranslateMyanmarState()
            state = MyanmarEInputLogic.State()
        }
        val prefix = translateInput.substring(0, from)
        val suffix = translateInput.substring(to)
        val hasSelection = from != to

        // Mirror the InputConnection path: type ံ and ု in either order -> ုံ.
        if (!hasSelection && output == "ု" && prefix.endsWith("ံ")) {
            clearTranslateMyanmarState()
            val nextPrefix = prefix.dropLast(1) + "ုံ"
            val allowedPrefixLength = (2_000 - suffix.length).coerceAtLeast(0)
            val clampedPrefix = nextPrefix.take(allowedPrefixLength)
            translateInput = clampedPrefix + suffix
            translateCursorPosition = clampedPrefix.length
            translateResult = null
            translateStatus = ""
            onCaptureChanged()
            return
        }

        val decision = MyanmarEInputLogic.decide(
            output, prefix, state,
            hasSelection = hasSelection,
            smartMode = prefs.myanmarSmartInput,
            autoAa = prefs.autoAa
        )
        captureMyanmarEState = decision.state

        val nextPrefixRaw = when (decision.action) {
            MyanmarEInputLogic.Action.IGNORE -> {
                if (decision.state.heldE && !hasSelection &&
                    translateInput.length < 2_000
                ) {
                    translateMyanmarEPreviewAt = from
                    translateCursorPosition = from
                    onCaptureChanged()
                    return
                }
                if (!decision.state.heldE) {
                    translateMyanmarEPreviewAt = null
                    if (hadPreview) {
                        translateCursorPosition = from
                        onCaptureChanged()
                    }
                }
                return
            }
            MyanmarEInputLogic.Action.REORDER_PENDING_E ->
                prefix.dropLast(1) + output + MyanmarEInputLogic.E
            MyanmarEInputLogic.Action.REORDER_SUFFIX ->
                prefix.dropLast(decision.deleteCount) + (decision.commit ?: output)
            MyanmarEInputLogic.Action.DROP_PROVISIONAL_THEN_COMMIT -> {
                val base = prefix.dropLast(1)
                base + resolveMyanmarAutoAa(base, output)
            }
            MyanmarEInputLogic.Action.COMMIT -> {
                val committed = decision.commit
                    ?: if (hasSelection) output else resolveMyanmarAutoAa(prefix, output)
                prefix + committed
            }
        }
        translateMyanmarEPreviewAt = null
        val allowedPrefixLength = (2_000 - suffix.length).coerceAtLeast(0)
        val nextPrefix = nextPrefixRaw.take(allowedPrefixLength)
        translateInput = nextPrefix + suffix
        translateCursorPosition = nextPrefix.length
        translateResult = null
        translateStatus = ""
        onCaptureChanged()
    }

    /** Preserve spaces in search terms while avoiding leading/repeated spaces. */
    private fun appendSearchCapture(current: String, text: String): String {
        if (text.isEmpty()) return current
        if (text.all { it.isWhitespace() }) {
            return if (current.isEmpty() || current.last().isWhitespace())
                current else "$current "
        }
        return current + text
    }

    private fun commit(text: String) {
        if (captureActive()) {
            // Typing goes to the capture field, not the host app.
            when {
                gifSearchCapture -> insertIntoSearch(SearchField.GIF, text, false)
                emojiSearchCapture -> insertIntoSearch(SearchField.EMOJI, text, false)
                langPickerSide != null -> insertIntoSearch(SearchField.LANG, text, false)
            dictCapture -> insertIntoSearch(SearchField.DICT, text, false)
                clipSearchCapture -> insertIntoSearch(SearchField.CLIP, text, false)
                noteCapture -> { appendNoteDraft(text); return }
                else -> {
                    appendTranslateInput(text)
                    return
                }
            }
            onCaptureChanged()
            return
        }
        currentInputConnection?.commitText(text, 1)
    }

    /**
     * Commits one key's text with two smart fixes:
     * - Myanmar visual order: typing ေ then a consonant becomes consonant+ေ
     *   (correct Unicode order), like MBoard/Gboard.
     * - English auto-capitalize at the start of a sentence.
     */
    /**
     * Applies the same Myanmar ordering rules to text owned by Linka panels.
     * These fields do not have an Android InputConnection, so they must edit
     * their backing string instead of bypassing MyanmarEInputLogic.
     */
    private fun appendCaptureChar(current: String, output: String): String {
        val decision = MyanmarEInputLogic.decide(
            output, current, captureMyanmarEState,
            smartMode = prefs.myanmarSmartInput,
            autoAa = prefs.autoAa)
        captureMyanmarEState = decision.state
        return when (decision.action) {
            MyanmarEInputLogic.Action.IGNORE -> current
            MyanmarEInputLogic.Action.REORDER_PENDING_E ->
                current.dropLast(1) + output + MyanmarEInputLogic.E
            MyanmarEInputLogic.Action.REORDER_SUFFIX ->
                current.dropLast(decision.deleteCount) + (decision.commit ?: output)
            MyanmarEInputLogic.Action.DROP_PROVISIONAL_THEN_COMMIT ->
                current.dropLast(1) + output
            MyanmarEInputLogic.Action.COMMIT ->
                current + (decision.commit ?: output)
        }
    }

    private fun commitChar(output: String) {
        if (captureActive()) {
            when {
                gifSearchCapture -> insertIntoSearch(SearchField.GIF, output, true)
                emojiSearchCapture -> insertIntoSearch(SearchField.EMOJI, output, true)
                langPickerSide != null -> insertIntoSearch(SearchField.LANG, output, true)
                dictCapture -> insertIntoSearch(SearchField.DICT, output, true)
                clipSearchCapture -> insertIntoSearch(SearchField.CLIP, output, true)
                noteCapture -> {
                    appendNoteCaptureChar(output)
                    return
                }
                else -> {
                    appendTranslateCaptureChar(output)
                    return
                }
            }
            onCaptureChanged()
            return
        }
        autocorrectRevert = null
        autocorrectExempt = null
        val ic = currentInputConnection ?: return
        // MBoard: type ံ and ု in either order -> ကုံ (ု before ံ).
        val beforeAll = ic.getTextBeforeCursor(4, 0)?.toString() ?: ""
        if (output == "ု" && beforeAll.endsWith("ံ")) {
            ic.deleteSurroundingText(1, 0)
            ic.commitText("ုံ", 1)
            return
        }
        val beforeRaw = ic.getTextBeforeCursor(16, 0)?.toString() ?: ""
        // Android editors generally include composing text in the text
        // before cursor. Remove only our one-character preview before
        // asking the pure Myanmar ordering logic to resolve held-ေ.
        val before = if (myanmarEPreviewActive && beforeRaw.endsWith("\u1031"))
            beforeRaw.dropLast(1) else beforeRaw
        run {
            val hasSelection = !ic.getSelectedText(0).isNullOrEmpty()
            val hadPreview = myanmarEPreviewActive
            val decision = MyanmarEInputLogic.decide(
                output, before, myanmarEState, hasSelection,
                smartMode = prefs.myanmarSmartInput,
                autoAa = prefs.autoAa)
            myanmarEState = decision.state

            if (hadPreview) {
                when (decision.action) {
                    // Keep the live preview visible while held-ေ waits
                    // for its resolving key (including a duplicate ေ).
                    MyanmarEInputLogic.Action.IGNORE -> return
                    MyanmarEInputLogic.Action.COMMIT -> {
                        val resolved = decision.commit
                        myanmarEPreviewActive = false
                        if (resolved != null) {
                            ic.setComposingText(resolved, 1)
                            ic.finishComposingText()
                            return
                        }
                        // The next key does not complete held-ေ. Remove
                        // its preview, then process that key normally.
                        ic.setComposingText("", 1)
                        ic.finishComposingText()
                    }
                    else -> {
                        myanmarEPreviewActive = false
                        ic.setComposingText("", 1)
                        ic.finishComposingText()
                    }
                }
            }

            when (decision.action) {
                // Show held-ေ immediately as an editor-owned composing
                // preview; the following key resolves/replaces it.
                MyanmarEInputLogic.Action.IGNORE -> {
                    if (decision.state.heldE && !myanmarEPreviewActive) {
                        ic.setComposingText("\u1031", 1)
                        myanmarEPreviewActive = true
                    }
                    return
                }
                MyanmarEInputLogic.Action.REORDER_PENDING_E -> {
                    ic.deleteSurroundingText(1, 0)
                    ic.commitText(output + "\u1031", 1)
                    return
                }
                // Late medial / vowel reorder: delete exactly the
                // active syllable suffix (may be several chars,
                // e.g. ော) and commit the reordered sequence once.
                MyanmarEInputLogic.Action.REORDER_SUFFIX -> {
                    ic.deleteSurroundingText(decision.deleteCount, 0)
                    ic.commitText(decision.commit ?: output, 1)
                    return
                }
                MyanmarEInputLogic.Action.DROP_PROVISIONAL_THEN_COMMIT ->
                    ic.deleteSurroundingText(1, 0)
                MyanmarEInputLogic.Action.COMMIT -> {
                    // Held-ေ completion is handled above when previewed.
                    decision.commit?.let {
                        ic.commitText(it, 1)
                        return
                    }
                }
            }
            // COMMIT falls through to the normal path below (auto
            // \u102c/\u102b, punctuation spacing, auto-capitalize).
        }
        val consonants = "ကခဂဃငစဆနဇဈဉဋဌဍဎဏတထဒဓနပဖဗဘမယရလဝသဟဠအ"
        // Punctuation auto-spacing (SwiftKey/Gboard): "hello ." ->
        // "hello." (drop the space before closing punctuation), and
        // "hello.World" -> "hello. World" (space after sentence end
        // before a capital). Skipped in email/URL/password fields.
        if (!fieldNoCorrect && output.length == 1) {
            val punct = output[0]
            if (punct in ".,!?;:%)]}" && before.length >= 2 &&
                before.endsWith(" ") &&
                !before[before.length - 2].isWhitespace()) {
                ic.deleteSurroundingText(1, 0)
            } else if (punct.isUpperCase() && before.length >= 2 &&
                before.last() in ".!?" &&
                before[before.length - 2].isLowerCase()) {
                ic.commitText(" ", 1)
            }
        }
        val text = resolveMyanmarAutoAa(before, output)
        ic.commitText(text, 1)
        // Keep English sentences flowing: after sentence/list punctuation,
        // add one trailing space unless the editor already has whitespace
        // there. Skip decimals, selected text, and sensitive/no-correct fields.
        if (prefs.autoSpaceAfterPunctuation && language == "en" &&
            !fieldNoCorrect && ic.getSelectedText(0).isNullOrEmpty() &&
            output.length == 1 && output[0] in ".,!?;:" &&
            !(output == "." && before.lastOrNull()?.isDigit() == true &&
                ic.getTextAfterCursor(1, 0)?.firstOrNull()?.isDigit() == true)
        ) {
            val after = ic.getTextAfterCursor(1, 0)?.toString().orEmpty()
            if (after.isEmpty() ||
                (!after.first().isWhitespace() && after.first() !in ")]}»’" && after.first() != '"' )) {
                ic.commitText(" ", 1)
            }
        }
    }

    // ------------------------------------------------------------ undo/redo
    /** Anchors around an edit about to happen: text before the
     *  deleted range / insertion point and after it. Extracted text
     *  gives exact selection bounds; fall back to cursor context. */
    private fun editAnchors(
        deletedBeforeCursor: Int, deletedSelection: Boolean
    ): Pair<String, String> {
        val ic = currentInputConnection ?: return "" to ""
        val n = UndoRedoLogic.ANCHOR_CHARS
        try {
            val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
            val full = extracted?.text?.toString()
            if (extracted != null && full != null) {
                val selStart = extracted.selectionStart.coerceIn(0, full.length)
                val selEnd = extracted.selectionEnd.coerceIn(selStart, full.length)
                val from = if (deletedSelection) selStart
                    else (selStart - deletedBeforeCursor).coerceAtLeast(0)
                val to = if (deletedSelection) selEnd else selStart
                return full.substring((from - n).coerceAtLeast(0), from) to
                    full.substring(to, (to + n).coerceAtMost(full.length))
            }
        } catch (e: Exception) {
            // Fall through to cursor context.
        }
        val before = ic.getTextBeforeCursor(n + deletedBeforeCursor, 0)
            ?.toString().orEmpty()
        val anchorBefore = if (deletedSelection) {
            // getTextBeforeCursor excludes the selection in most
            // editors; keep only the anchor tail either way.
            before.takeLast(n)
        } else {
            before.dropLast(deletedBeforeCursor.coerceAtMost(before.length))
                .takeLast(n)
        }
        val anchorAfter = ic.getTextAfterCursor(n, 0)?.toString().orEmpty()
        return anchorBefore to anchorAfter
    }

    /** Record a host edit for undo/redo + toolbar chip. Never in
     *  password/no-learning/manual-incognito fields, never for
     *  Linka's own capture fields. */
    private fun recordEdit(
        deleted: String, inserted: String,
        anchors: Pair<String, String>
    ) {
        if (incognito() || captureActive()) return
        if (undoStack.record(UndoRedoLogic.Edit(
                deleted, inserted, anchors.first, anchors.second,
                System.currentTimeMillis()))) {
            handler.removeCallbacks(undoChipExpiry)
            handler.postDelayed(undoChipExpiry,
                UndoRedoLogic.CHIP_MS + 300)
        }
    }

    private fun undoContext(): Pair<String, String> {
        val ic = currentInputConnection ?: return "" to ""
        return (ic.getTextBeforeCursor(80, 0)?.toString().orEmpty()) to
            (ic.getTextAfterCursor(UndoRedoLogic.ANCHOR_CHARS, 0)
                ?.toString().orEmpty())
    }

    /** Apply own undo when the cursor still sits at the edit;
     *  otherwise fall back to the host's Ctrl+Z. */
    private fun performUndo() {
        val edit = undoStack.undoTop
        val ic = currentInputConnection
        if (edit != null && ic != null && !incognito()) {
            val (before, after) = undoContext()
            if (UndoRedoLogic.canUndo(edit, before, after)) {
                undoStack.popUndo(System.currentTimeMillis())
                if (edit.inserted.isNotEmpty()) {
                    ic.deleteSurroundingText(edit.inserted.length, 0)
                }
                if (edit.deleted.isNotEmpty()) {
                    ic.commitText(edit.deleted, 1)
                }
                handler.removeCallbacks(undoChipExpiry)
                handler.postDelayed(undoChipExpiry,
                    UndoRedoLogic.CHIP_MS + 300)
                updateSuggestionsSoon()
                return
            }
        }
        undoStack.dismissChip()
        sendCtrlKey(KeyEvent.KEYCODE_Z)
        updateSuggestionsSoon()
    }

    private fun performRedo() {
        val edit = undoStack.redoTop
        val ic = currentInputConnection
        if (edit != null && ic != null && !incognito()) {
            val (before, after) = undoContext()
            if (UndoRedoLogic.canRedo(edit, before, after)) {
                undoStack.popRedo(System.currentTimeMillis())
                if (edit.deleted.isNotEmpty()) {
                    ic.deleteSurroundingText(edit.deleted.length, 0)
                }
                if (edit.inserted.isNotEmpty()) {
                    ic.commitText(edit.inserted, 1)
                }
                handler.removeCallbacks(undoChipExpiry)
                handler.postDelayed(undoChipExpiry,
                    UndoRedoLogic.CHIP_MS + 300)
                updateSuggestionsSoon()
                return
            }
        }
        undoStack.dismissChip()
        sendCtrlKey(KeyEvent.KEYCODE_Y)
        updateSuggestionsSoon()
    }

    /** Undo/Redo toolbar chip after a delete/edit (v2.51), or null.
     *  Shown on the plain keyboard only, never in password /
     *  no-learning / manual-incognito fields, and only while the
     *  cursor still sits at the edit it would revert. */
    private fun addUndoChip(bar: LinearLayout) {
        if (incognito() || panel != Panel.KEYBOARD) return
        val kind = undoStack.chipLive(System.currentTimeMillis())
        if (kind == UndoRedoLogic.Chip.NONE) return
        val (before, after) = undoContext()
        val valid = when (kind) {
            UndoRedoLogic.Chip.UNDO -> undoStack.undoTop?.let {
                UndoRedoLogic.canUndo(it, before, after) } == true
            UndoRedoLogic.Chip.REDO -> undoStack.redoTop?.let {
                UndoRedoLogic.canRedo(it, before, after) } == true
            UndoRedoLogic.Chip.NONE -> false
        }
        if (!valid) return
        val label = if (kind == UndoRedoLogic.Chip.UNDO) "Undo" else "Redo"
        bar.addView(iconChip(
            if (kind == UndoRedoLogic.Chip.UNDO) Icon.UNDO else Icon.REDO,
            label) {
            if (kind == UndoRedoLogic.Chip.UNDO) performUndo()
            else performRedo()
        })
        bar.addView(chip(label) {
            if (kind == UndoRedoLogic.Chip.UNDO) performUndo()
            else performRedo()
        })
        bar.addView(iconChip(Icon.CLOSE, "Dismiss $label") {
            undoStack.dismissChip()
            updateSuggestionsSoon()
        })
    }

    /** Inserts text and offers one-tap Undo in the suggestion strip. */
    /** ✕ on the Quick Paste chip: hide this clip permanently —
     *  persisted fingerprint, so it never shows in the strip
     *  again; a different clip shows as usual. */
    private fun dismissQuickPaste(text: String) {
        prefs.dismissQuickPaste(text)
        if (quickPasteText?.let {
                QuickPasteLogic.fingerprint(it) ==
                    QuickPasteLogic.fingerprint(text)
            } == true) quickPasteText = null
        updateSuggestions()
    }

    private fun insertWithUndo(text: String) {
        val selected = if (captureActive()) null else
            currentInputConnection?.getSelectedText(0)?.toString()
        val anchors = editAnchors(0, !selected.isNullOrEmpty())
        commit(text)
        undoInsert = text
        recordEdit(selected.orEmpty(), text, anchors)
        quickPasteText = null
        updateSuggestionsSoon()
    }

    /** Vertical counterpart of [moveCursor] for 2D spacebar drag. */
    private fun moveCursorVertical(direction: Int) {
        if (captureActive() && moveCaptureCursorVertical(direction)) return
        val ic = currentInputConnection ?: return
        val code = if (direction > 0) KeyEvent.KEYCODE_DPAD_DOWN
            else KeyEvent.KEYCODE_DPAD_UP
        val meta = if (selecting) KeyEvent.META_SHIFT_ON else 0
        ic.sendKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, 0, meta))
        ic.sendKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_UP, code, 0, meta))
    }

    private fun moveCursor(direction: Int) {
        resolveMyanmarEPending()
        // Spacebar drag / D-pad inside Linka's own fields moves that
        // field's cursor, not the host app's behind the panel.
        if (captureActive() && moveCaptureCursor(direction)) return
        val ic = currentInputConnection ?: return
        val code = if (direction > 0) KeyEvent.KEYCODE_DPAD_RIGHT
            else KeyEvent.KEYCODE_DPAD_LEFT
        val meta = if (selecting) KeyEvent.META_SHIFT_ON else 0
        ic.sendKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, 0, meta))
        ic.sendKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_UP, code, 0, meta))
    }

    private fun deleteLastCaptureGrapheme(value: String): String =
        SmartSuggestionLogic.dropLastGrapheme(value)

    private fun captureTextBeforeCursor(maxLen: Int): String? = when {
        gifSearchCapture -> searchBeforeCursor(SearchField.GIF, maxLen)
        emojiSearchCapture -> searchBeforeCursor(SearchField.EMOJI, maxLen)
        langPickerSide != null -> searchBeforeCursor(SearchField.LANG, maxLen)
        dictCapture -> searchBeforeCursor(SearchField.DICT, maxLen)
        clipSearchCapture -> searchBeforeCursor(SearchField.CLIP, maxLen)
        noteCapture -> {
            val cursor = (notePreview?.selectionStart?.takeIf { it >= 0 }
                ?: noteDraft.length).coerceIn(0, noteDraft.length)
            noteDraft.substring((cursor - maxLen).coerceAtLeast(0), cursor)
        }
        translateCapture -> {
            val rawCursor = translateCapturePreview?.selectionStart?.takeIf { it >= 0 }
                ?: translateDisplayCursor(translateInput.length)
            val cursor = translateLogicalIndex(rawCursor)
            translateInput.substring((cursor - maxLen).coerceAtLeast(0), cursor)
        }
        else -> null
    }

    private fun captureDeleteBeforeCursor(count: Int) {
        if (count <= 0) return
        clearTranslateMyanmarState()
        when {
            gifSearchCapture -> deleteSearchCount(SearchField.GIF, count)
            emojiSearchCapture -> deleteSearchCount(SearchField.EMOJI, count)
            langPickerSide != null -> deleteSearchCount(SearchField.LANG, count)
            dictCapture -> deleteSearchCount(SearchField.DICT, count)
            clipSearchCapture -> deleteSearchCount(SearchField.CLIP, count)
            noteCapture -> {
                val cursor = (notePreview?.selectionStart?.takeIf { it >= 0 }
                    ?: noteDraft.length).coerceIn(0, noteDraft.length)
                val from = (cursor - count).coerceAtLeast(0)
                noteDraft = noteDraft.removeRange(from, cursor)
                noteCursorPosition = from
            }
            translateCapture -> {
                if (translateBusy) return
                val rawCursor = translateCapturePreview?.selectionStart?.takeIf { it >= 0 }
                    ?: translateDisplayCursor(translateInput.length)
                val cursor = translateLogicalIndex(rawCursor)
                val from = (cursor - count).coerceAtLeast(0)
                translateInput = translateInput.removeRange(from, cursor)
                translateCursorPosition = from
                translateResult = null
                translateStatus = ""
            }
        }
        onCaptureChanged()
    }

    private fun captureCommitRaw(text: String) {
        if (text.isEmpty()) return
        when {
            gifSearchCapture -> insertIntoSearch(SearchField.GIF, text, false)
            emojiSearchCapture -> insertIntoSearch(SearchField.EMOJI, text, false)
            langPickerSide != null -> insertIntoSearch(SearchField.LANG, text, false)
            clipSearchCapture -> insertIntoSearch(SearchField.CLIP, text, false)
            noteCapture -> { appendNoteDraft(text); return }
            translateCapture -> { appendTranslateInput(text); return }
        }
        onCaptureChanged()
    }

    private fun deleteOne() {
        if (captureActive()) {
            val previousCaptureState = captureMyanmarEState
            captureMyanmarEState = MyanmarEInputLogic.State()
            // Held-\u1031 in a panel: Backspace cancels it alone,
            // never deletes the consonant before it. Translate
            // falls through: it clears its visible preview below.
            if (previousCaptureState.heldE && !translateCapture) {
                onCaptureChanged()
                return
            }
            when {
                gifSearchCapture -> deleteSearchOne(SearchField.GIF)
                emojiSearchCapture -> deleteSearchOne(SearchField.EMOJI)
                langPickerSide != null -> deleteSearchOne(SearchField.LANG)
                dictCapture -> deleteSearchOne(SearchField.DICT)
                clipSearchCapture -> deleteSearchOne(SearchField.CLIP)
                noteCapture -> {
                    val editor = notePreview
                    val start = editor?.selectionStart?.takeIf { it >= 0 } ?: noteDraft.length
                    val end = editor?.selectionEnd?.takeIf { it >= 0 } ?: start
                    if (start != end) {
                        val from = minOf(start, end).coerceIn(0, noteDraft.length)
                        val to = maxOf(start, end).coerceIn(from, noteDraft.length)
                        noteDraft = noteDraft.removeRange(from, to)
                        noteCursorPosition = from
                    } else if (start > 0 && noteDraft.isNotEmpty()) {
                        val cursor = start.coerceAtMost(noteDraft.length)
                        val before = noteDraft.substring(0, cursor)
                        if (before.lastOrNull() == MyanmarEInputLogic.E) {
                            noteDraft = before.dropLast(1) +
                                noteDraft.substring(cursor)
                            noteCursorPosition = cursor - 1
                            onCaptureChanged()
                            return
                        }
                        val it = BreakIterator.getCharacterInstance()
                        it.setText(before)
                        val previous = it.preceding(before.length)
                        val from = if (previous == BreakIterator.DONE) cursor - 1 else previous
                        noteDraft = noteDraft.removeRange(from, cursor)
                        noteCursorPosition = from
                    }
                }
                else -> {
                    if (!translateBusy) {
                        val editor = translateCapturePreview
                        val previewAt = translateMyanmarEPreviewAt
                            ?.coerceIn(0, translateInput.length)
                        val rawStart = editor?.selectionStart?.takeIf { it >= 0 }
                            ?: translateDisplayCursor(translateInput.length)
                        val rawEnd = editor?.selectionEnd?.takeIf { it >= 0 }
                            ?: rawStart
                        val previewStillAtCursor = previewAt != null &&
                            rawStart == previewAt + 1 && rawEnd == previewAt + 1
                        val start = translateLogicalIndex(rawStart)
                        val end = translateLogicalIndex(rawEnd)
                        translateMyanmarEPreviewAt = null
                        if (previewStillAtCursor) {
                            translateCursorPosition = previewAt
                            onCaptureChanged()
                            return
                        }
                        if (start != end) {
                            val from = minOf(start, end).coerceIn(0, translateInput.length)
                            val to = maxOf(start, end).coerceIn(from, translateInput.length)
                            translateInput = translateInput.removeRange(from, to)
                            translateCursorPosition = from
                            translateResult = null
                            translateStatus = ""
                        } else if (start > 0 && translateInput.isNotEmpty()) {
                            val cursor = start.coerceAtMost(translateInput.length)
                            val before = translateInput.substring(0, cursor)
                            val after = translateInput.substring(cursor)
                            // Cancel pending \u1031 alone so grapheme delete
                            // does not remove the preceding character.
                            val updatedBefore = if (before.endsWith("\u1031")) {
                                before.dropLast(1)
                            } else {
                                deleteLastCaptureGrapheme(before)
                            }
                            translateInput = updatedBefore + after
                            translateCursorPosition = updatedBefore.length
                            translateResult = null
                            translateStatus = ""
                        } else if (previewAt != null) {
                            translateCursorPosition = start
                        }
                    }
                }
            }
            onCaptureChanged()
            return
        }
        val ic = currentInputConnection ?: return
        // \u1031 backspace (all modes): held/preview \u1031 is
        // cancelled alone -- deleting surrounding text here took
        // the consonant and left the composing preview \u1031
        // shifting onto neighbouring text. A committed trailing
        // \u1031 deletes exactly 1 char, keeping its consonant.
        val eBackspace = MyanmarEInputLogic.backspaceAction(
            ic.getTextBeforeCursor(16, 0)?.toString() ?: "",
            myanmarEState,
            previewActive = myanmarEPreviewActive,
            hasSelection = !ic.getSelectedText(0).isNullOrEmpty())
        if (eBackspace != MyanmarEInputLogic.BackspaceAction.NORMAL) {
            myanmarEState = MyanmarEInputLogic.State()
            if (eBackspace ==
                MyanmarEInputLogic.BackspaceAction.CANCEL_HELD_E) {
                if (myanmarEPreviewActive) {
                    myanmarEPreviewActive = false
                    ic.setComposingText("", 1)
                    ic.finishComposingText()
                }
            } else {
                val anchors = editAnchors(1, false)
                ic.deleteSurroundingText(1, 0)
                recordEdit(MyanmarEInputLogic.E.toString(), "", anchors)
            }
            updateSuggestionsSoon()
            return
        }
        myanmarEState = MyanmarEInputLogic.State()
        val selected = ic.getSelectedText(0)
        // Backspace right after an autocorrect reverts to the word as
        // typed (trailing space goes too, cursor lands at its end) —
        // Gboard/SwiftKey behaviour. The next Backspace then deletes
        // normally. Only while "corrected " is exactly at the cursor,
        // so a stale revert can never fire elsewhere in the text.
        if (selected.isNullOrEmpty()) {
            autocorrectRevert?.let { (fixed, original) ->
                val tail = ic.getTextBeforeCursor(fixed.length + 1, 0)?.toString() ?: ""
                if (tail == "$fixed ") {
                    ic.deleteSurroundingText(fixed.length + 1, 0)
                    ic.commitText(original, 1)
                    autocorrectRevert = null
                    autocorrectExempt = original
                    shortcutExempt = original
                    updateSuggestionsSoon()
                    return
                }
                // Cursor/text moved on — the revert offer is stale.
                autocorrectRevert = null
            }
        }
        if (!selected.isNullOrEmpty()) {
            val anchors = editAnchors(0, true)
            ic.commitText("", 1)
            recordEdit(selected.toString(), "", anchors)
        } else {
            val before = ic.getTextBeforeCursor(16, 0)?.toString() ?: return
            if (before.isEmpty()) return
            // Delete one grapheme cluster so Myanmar combining signs and
            // emoji are removed cleanly instead of leaving broken pieces.
            val it = BreakIterator.getCharacterInstance()
            it.setText(before)
            val end = it.last()
            val start = it.previous()
            val count = (if (start == BreakIterator.DONE) 1 else end - start)
                .coerceAtLeast(1)
            val anchors = editAnchors(count, false)
            ic.deleteSurroundingText(count, 0)
            recordEdit(before.takeLast(count), "", anchors)
        }
        updateSuggestionsSoon()
        // If Backspace removes the first character (or returns to a
        // sentence boundary), restore the one-shot English auto-cap state.
        maybeAutoShift()
    }

    private fun deleteWord() {
        if (captureActive()) {
            fun trimWord(v: String): String {
                var i = v.length
                while (i > 0 && v[i - 1].isWhitespace()) i--
                while (i > 0 && !v[i - 1].isWhitespace()) i--
                return v.substring(0, i)
            }
            when {
                gifSearchCapture -> deleteSearchWord(SearchField.GIF)
                emojiSearchCapture -> deleteSearchWord(SearchField.EMOJI)
                langPickerSide != null -> deleteSearchWord(SearchField.LANG)
                dictCapture -> deleteSearchWord(SearchField.DICT)
                clipSearchCapture -> deleteSearchWord(SearchField.CLIP)
                noteCapture -> {
                    val editor = notePreview
                    val start = editor?.selectionStart?.takeIf { it >= 0 }
                        ?: noteDraft.length
                    val end = editor?.selectionEnd?.takeIf { it >= 0 } ?: start
                    val edit = CaptureCursorLogic.deleteWordBefore(
                        noteDraft, start, end)
                    noteDraft = edit.text
                    noteCursorPosition = edit.selStart
                }
                else -> {
                    if (!translateBusy) {
                        val editor = translateCapturePreview
                        val hadPreview = translateMyanmarEPreviewAt != null
                        val rawStart = editor?.selectionStart?.takeIf { it >= 0 }
                            ?: translateDisplayCursor(translateInput.length)
                        val rawEnd = editor?.selectionEnd?.takeIf { it >= 0 } ?: rawStart
                        val start = translateLogicalIndex(rawStart)
                        val end = translateLogicalIndex(rawEnd)
                        clearTranslateMyanmarState()
                        if (start != end) {
                            val from = minOf(start, end).coerceIn(0, translateInput.length)
                            val to = maxOf(start, end).coerceIn(from, translateInput.length)
                            translateInput = translateInput.removeRange(from, to)
                            translateCursorPosition = from
                            translateResult = null
                            translateStatus = ""
                        } else if (start > 0 && translateInput.isNotEmpty()) {
                            val cursor = start.coerceIn(0, translateInput.length)
                            val updatedBefore = trimWord(translateInput.substring(0, cursor))
                            translateInput = updatedBefore + translateInput.substring(cursor)
                            translateCursorPosition = updatedBefore.length
                            translateResult = null
                            translateStatus = ""
                        } else if (hadPreview) {
                            translateCursorPosition = start
                        }
                    }
                }
            }
            onCaptureChanged()
            return
        }
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(64, 0)?.toString() ?: return
        if (before.isEmpty()) return
        var i = before.length
        while (i > 0 && before[i - 1].isWhitespace()) i--
        while (i > 0 && !before[i - 1].isWhitespace()) i--
        val count = before.length - i
        if (count > 0) {
            val anchors = editAnchors(count, false)
            ic.deleteSurroundingText(count, 0)
            recordEdit(before.takeLast(count), "", anchors)
        }
        updateSuggestionsSoon()
    }

    private var backspaceRepeatTicks = 0
    private var backspaceRepeatView: View? = null
    private val backspaceRunnable = object : Runnable {
        override fun run() {
            if (!backspaceRepeating) return
            backspaceRepeatTicks++
            // Accelerate like Gboard/SwiftKey: chars get faster, then
            // whole words go — clearing a long line no longer crawls
            // at a flat 60ms/char.
            backspaceRepeatView?.let { pressEffect(it) }
            if (backspaceRepeatTicks > 22) deleteWord() else deleteOne()
            val delay = when {
                backspaceRepeatTicks < 6 -> 28L
                backspaceRepeatTicks < 14 -> 20L
                backspaceRepeatTicks < 22 -> 15L
                else -> 45L // fastest practical word-at-a-time pace
            }
            handler.postDelayed(this, delay)
        }
    }

    private fun startBackspaceRepeat(view: View? = null) {
        backspaceRepeatView = view
        if (backspaceRepeating) return
        backspaceRepeating = true
        backspaceRepeatTicks = 0
        feedback()
        handler.postDelayed(backspaceRunnable, 25)
    }

    private fun stopBackspaceRepeat() {
        backspaceRepeating = false
        backspaceRepeatView = null
        handler.removeCallbacks(backspaceRunnable)
    }

    // ------------------------------------------------------------ suggestions
    private fun textBeforeCursor(): String =
        currentInputConnection
            ?.getTextBeforeCursor(64, 0)?.toString() ?: ""

    /** Letters-only word at the cursor (dictionary/autocorrect/
     *  learning). Script-agnostic, any layout — see
     *  TypingTokenLogic for why digits are excluded here but
     *  included in the toolbar typing state. */
    private fun currentWord(): String =
        TypingTokenLogic.currentWord(textBeforeCursor())

    private fun learnCurrentWord() {
        if (incognito()) return
        val before = textBeforeCursor()
        // Never learn a number/mixed token as a word.
        if (!TypingTokenLogic.wordActionAllowed(before)) return
        val word = TypingTokenLogic.currentWord(before)
        if (word.length >= 2 &&
            LanguageDetection.detect(word).isLearnable) {
            recentWords.learn(word)
        }
    }

    // Generation guard: a scheduled strip update that was
    // superseded by newer typing never overwrites fresher results.
    private var suggestionGeneration = 0
    private val suggestionsRunnable = Runnable { updateSuggestions() }

    private fun updateSuggestionsSoon() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post { updateSuggestionsSoon() }
            return
        }
        val generation = ++suggestionGeneration
        handler.removeCallbacks(suggestionsRunnable)
        handler.postDelayed({
            if (generation == suggestionGeneration) updateSuggestions()
        }, 16)
    }

    private fun showRichContentFallback(message: String) {
        richContentFallbackMessage = message
        updateSuggestions()
        handler.postDelayed({
            if (richContentFallbackMessage == message) {
                richContentFallbackMessage = null
                updateSuggestions()
            }
        }, 6_000L)
    }

    /** Re-check the SMS inbox for a code from the last 10 minutes
     *  (covers the keyboard process not running when the SMS
     *  arrived). READ_SMS only; throttled; off the main thread;
     *  the message text is dropped after extraction. */
    private fun checkRecentSmsOtp() {
        if (!::prefs.isInitialized || !prefs.otpChip) return
        if (checkSelfPermission(Manifest.permission.READ_SMS) !=
            PackageManager.PERMISSION_GRANTED) return
        val now = System.currentTimeMillis()
        if (now - lastOtpSmsCheckAt < 20_000) return
        lastOtpSmsCheckAt = now
        try {
            clipboardExecutor.execute {
                try {
                    val since = now - OtpLogic.EXPIRY_MS
                    contentResolver.query(
                        android.provider.Telephony.Sms.Inbox.CONTENT_URI,
                        arrayOf(
                            android.provider.Telephony.Sms.BODY,
                            android.provider.Telephony.Sms.DATE),
                        android.provider.Telephony.Sms.DATE + " > ?",
                        arrayOf(since.toString()),
                        android.provider.Telephony.Sms.DATE + " DESC"
                    )?.use { cursor ->
                        var scanned = 0
                        while (cursor.moveToNext() && scanned < 20) {
                            scanned++
                            val body = cursor.getString(0) ?: continue
                            val date = cursor.getLong(1)
                            if (OtpStore.offerText(
                                    body, OtpLogic.Source.SMS, date, now)) {
                                break
                            }
                        }
                    }
                } catch (e: Exception) {
                    // No SMS access / provider gone: live receiver
                    // path still works. Nothing logged.
                }
            }
        } catch (e: Exception) {
            // Executor shut down during destroy.
        }
    }

    private fun scheduleOtpExpiryRefresh() {
        handler.removeCallbacks(otpExpiryRunnable)
        val entry = OtpStore.current() ?: return
        val remaining = entry.atMs + OtpLogic.EXPIRY_MS -
            System.currentTimeMillis()
        if (remaining > 0) {
            handler.postDelayed(otpExpiryRunnable, remaining + 500)
        }
    }

    /** OTP paste chip + dismiss, or null. Shown on the plain
     *  keyboard even in password/OTP fields (that is the point);
     *  hidden in manual incognito and tool panels. */
    private fun otpChipEntry(): OtpLogic.Entry? {
        if (!prefs.otpChip || incognitoSession) return null
        if (panel != Panel.KEYBOARD) return null
        return OtpStore.current()
    }

    private fun addOtpChips(bar: LinearLayout, entry: OtpLogic.Entry) {
        bar.addView(chip(entry.label()) {
            val ic = currentInputConnection ?: return@chip
            // Replace a partially typed copy of the same code.
            val before = ic.getTextBeforeCursor(entry.code.length, 0)
                ?.toString().orEmpty()
            var partial = 0
            for (len in entry.code.length - 1 downTo 1) {
                if (before.endsWith(entry.code.substring(0, len))) {
                    partial = len; break
                }
            }
            if (partial > 0) ic.deleteSurroundingText(partial, 0)
            ic.commitText(entry.code, 1)
            OtpStore.consume(entry.code)
            updateSuggestionsSoon()
        }.apply {
            contentDescription = "Paste " + entry.label()
            setOnLongClickListener {
                OtpStore.consume(entry.code)
                updateSuggestionsSoon()
                true
            }
        })
        bar.addView(iconChip(Icon.CLOSE, "Dismiss OTP code") {
            OtpStore.consume(entry.code)
            updateSuggestionsSoon()
        })
    }

    private fun updateSuggestions() {
        if (voiceActive) {
            // Waveform + Stop live in buildVoiceToolbar; only the
            // transcript overlay text changes here.
            voiceTranscript?.apply {
                text = voicePartial
                visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
            }
            return
        }
        updateToolbarToolsForTyping()
        val bar = suggestionBar ?: return
        bar.removeAllViews()
        richContentFallbackMessage?.let { message ->
            bar.addView(iconChip(Icon.COPY, message) {
                richContentFallbackMessage = null
                updateSuggestions()
            })
        }
        if (emojiSearchMode || gifSearchMode || langPickerSide != null) {
            bar.addView(TextView(this).apply {
                text = when { emojiSearchMode -> "Search emoji"; gifSearchMode -> "Search GIFs"; else -> "Search language" }
                textSize = 13.5f; setTextColor(palette.mutedText)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), 0, dp(4), 0)
                layoutParams = LinearLayout.LayoutParams(0, dp(toolbarStripHeightDp()), 1f)
            })
            bar.addView(iconChip(Icon.CHECK, "Done") {
                when { emojiSearchMode -> { prefs.rememberEmojiSearch(emojiQuery); exitEmojiSearch(keepQuery = true) }; gifSearchMode -> submitGifSearch(); else -> closeLangPicker() }
            })
            return
        }
        // Translation has its own visible editor and Done/Cancel actions
        // above the keyboard. Do not show the legacy one-line toolbar editor.
        if (translateCapture || noteCapture) return

        if (gifSearchCapture || emojiSearchCapture) {
            bar.addView(TextView(this).apply {
                text = if (gifSearchCapture)
                    "GIF: " + gifQuery.ifEmpty { "type to search…" }
                else "Emoji: " + emojiQuery.ifEmpty { "type a name…" }
                textSize = 13f; setTextColor(palette.keyText)
                gravity = Gravity.CENTER_VERTICAL
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.START
                setPadding(dp(8), 0, dp(4), 0)
                layoutParams = LinearLayout.LayoutParams(0, dp(toolbarStripHeightDp()), 1f)
            })
            bar.addView(iconChip(Icon.SEARCH, "Search") {
                if (gifSearchCapture) submitGifSearch()
                else {
                    emojiSearchCapture = false
                    showPanel(Panel.EMOJI)
                }
            })
            bar.addView(iconChip(Icon.CLOSE, "Cancel") {
                if (gifSearchCapture) {
                    gifSearchCapture = false
                    emojiCategory = -4
                    showPanel(Panel.EMOJI)
                } else {
                    emojiSearchCapture = false
                    showPanel(Panel.EMOJI)
                }
            })
            return
        }
        // OTP chip (v2.50) first in the strip: it must show in
        // password/OTP fields and alongside autofill chips, so it
        // is added before the returns below. Later sections append
        // after it (selection actions, PC state chips); the
        // fieldLogin/incognito returns keep just the OTP chip.
        otpChipEntry()?.let { addOtpChips(bar, it) }
        // Inline autofill chips live in the dedicated row; the
        // suggestion strip must never add/remove/re-parent them
        // (detaching a chip surface blanks it). Just make sure the
        // row exists and leave the strip empty on login fields.
        if (inlineSuggestions.isNotEmpty() && Build.VERSION.SDK_INT >= 30) {
            ensureAutofillRow()
            inflateInlineChips()
            return
        }
        // Tool panels keep an empty strip (v2.45 audit): word
        // suggestions / paste / calculator / currency / email / PC
        // state chips belong to the plain keyboard. They used to
        // leak above open panels — and tapping a PC state chip
        // there kicked the user out of the panel. Search, capture
        // and autofill strips above are unaffected; closing the
        // panel rebuilds the strip via refreshToolbar().
        if (!ToolbarStripLogic.stripSuggestionsAllowed(
                panel == Panel.KEYBOARD)) return
        // Selection actions (v2.38): text selected in the host app
        // turns the strip into an action bar (Copy/Cut/Paste/
        // Translate/AI/Dictionary + context actions). Keyboard
        // panel only — tool panels keep their own strip; password/
        // login/incognito fields never raise it, so selected
        // secrets are never read, shared or sent to AI/Translate.
        if (panel == Panel.KEYBOARD && !fieldLogin && !incognito()) {
            val selected = currentInputConnection
                ?.getSelectedText(0)?.toString()
            val actions = SelectionActionsLogic.actionsFor(
                selected, hasClipboardText())
            if (actions.isNotEmpty()) {
                // Always start at the first action, never mid-scroll
                // left over from suggestions (v2.46).
                suggestionScroll?.post {
                    suggestionScroll?.scrollTo(0, 0)
                }
                for (action in actions) {
                    bar.addView(selectionActionChip(
                        action,
                        SelectionActionsLogic.cleaned(selected)))
                }
                return
            }
        }
        // Undo/Redo chip (v2.51) after a delete/edit: before the
        // email/PC/login/incognito returns so it shows there too
        // (addUndoChip itself excludes incognito/password fields),
        // and before the suggestions-off return below.
        addUndoChip(bar)
        if (fieldEmail) {
            // Learn only a complete address typed into an email field.
            // Duck aliases are excluded in Prefs (EmailLearnLogic).
            // Password/no-learning fields are excluded by incognito().
            val emailText = currentInputConnection
                ?.getTextBeforeCursor(128, 0)?.toString().orEmpty()
            val trimmedEmailText = emailText.trimEnd()
            val emailPattern = Regex(
                """(?i)[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}"""
            )
            val completedEmail = emailPattern.findAll(trimmedEmailText)
                .lastOrNull()
                ?.takeIf {
                    it.range.last == trimmedEmailText.lastIndex &&
                        (it.range.first == 0 ||
                            !trimmedEmailText[it.range.first - 1].isLetterOrDigit())
                }?.value
            if (completedEmail != null && !incognito() &&
                completedEmail.lowercase(java.util.Locale.ROOT)
                    !in forgottenEmails) {
                prefs.rememberEmailAddress(completedEmail)
            }
            // Duck email chip (v2.62): tapping an email field offers
            // inline @duck.com generation without opening the panel.
            // Shows even with suggestions off; generation only ever
            // starts from this explicit tap.
            bar.addView(chip(when {
                prefs.duckEmailToken.isBlank() -> "🦆 Set up Duck email"
                duckBusy -> "🦆 Generating…"
                duckAddress.isNotEmpty() -> "🦆 $duckAddress"
                else -> "🦆 Generate Duck email"
            }) {
                when {
                    prefs.duckEmailToken.isBlank() ->
                        openSettings("Duck email")
                    duckBusy -> Unit
                    duckAddress.isNotEmpty() ->
                        insertEmailAddress(duckAddress)
                    else -> {
                        generateDuckAddress { address ->
                            insertEmailAddress(address)
                        }
                        updateSuggestionsSoon()
                    }
                }
            }.apply {
                contentDescription =
                    "Generate a private Duck email address"
            })
            if (incognito() || !prefs.suggestions) return

            // Show previously learned addresses on an empty field, or
            // narrow them as the user starts typing an address.
            val token = trimmedEmailText.takeLastWhile {
                !it.isWhitespace() && it !in ",;<>" && it != '"' && it != 39.toChar()
            }
            val emailCandidates = prefs.learnedEmailAddresses
                .filter {
                    it.startsWith(token, ignoreCase = true) &&
                        !it.equals(token, ignoreCase = true)
                }.take(4)
            emailCandidates.forEach { address ->
                bar.addView(chip(address) {
                    val ic = currentInputConnection ?: return@chip
                    val current = ic.getTextBeforeCursor(128, 0)?.toString().orEmpty()
                    val currentToken = current.trimEnd().takeLastWhile {
                        !it.isWhitespace() && it !in ",;<>" && it != '"' && it != 39.toChar()
                    }
                    if (currentToken.isNotEmpty()) {
                        ic.deleteSurroundingText(currentToken.length, 0)
                    }
                    ic.commitText(address, 1)
                    updateSuggestionsSoon()
                }.apply {
                    contentDescription =
                        "$address. Long-press to delete."
                    setOnLongClickListener {
                        feedback()
                        forgottenEmails +=
                            address.lowercase(java.util.Locale.ROOT)
                        prefs.forgetEmailAddress(address)
                        Toast.makeText(this@LinkaKeyboardService,
                            "Deleted $address",
                            Toast.LENGTH_SHORT).show()
                        updateSuggestionsSoon()
                        true
                    }
                })
            }
            return
        }
        if (pcMode()) {
            // Status/toggle chips instead of word suggestions on the PC
            // board: modifier state is always visible, Fn/Caps one tap away.
            fun stateChip(label: String, state: Int, action: () -> Unit) {
                bar.addView(chip(
                    label + when (state) { 1 -> " •"; 2 -> " ✓"; else -> "" }
                ) { action() })
            }
            stateChip("Ctrl", ctrlState) {
                ctrlState = (ctrlState + 1) % 3
                showPanel(Panel.KEYBOARD); updateSuggestions()
            }
            stateChip("Alt", altState) {
                altState = (altState + 1) % 3
                showPanel(Panel.KEYBOARD); updateSuggestions()
            }
            stateChip("Caps", if (capsLock) 2 else 0) {
                capsLock = !capsLock
                showPanel(Panel.KEYBOARD); updateSuggestions()
            }
            stateChip("F1–F12", if (prefs.pcFunctionRow) 2 else 0) {
                prefs.pcFunctionRow = !prefs.pcFunctionRow
                refresh()
            }
            return
        }
        if (fieldLogin) {
            // No separate Autofill button: data chips appear in
            // their row when the system delivers them, and come
            // back after a fill via the focus cycle. Strip stays
            // empty here.
            return
        }
        if (incognito()) {
            bar.addView(TextView(this).apply {
                text = "Incognito — nothing is learned"
                textSize = 13f; setTextColor(palette.mutedText)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), 0, dp(8), 0)
            })
            return
        }
        autocorrectRevert?.let { (fixed, original) ->
            bar.addView(chip("$original (undo fix)") {
                val ic = currentInputConnection
                val tail = ic?.getTextBeforeCursor(fixed.length + 1, 0)?.toString() ?: ""
                if (tail == "$fixed ") {
                    ic?.deleteSurroundingText(fixed.length + 1, 0)
                    commit("$original ")
                }
                autocorrectRevert = null
                updateSuggestions()
            })
        }
        // Paste-photo chip: a photo was just copied — one tap pastes
        // it here via commitContent, no need to open Clipboard.
        val quickImage = quickPasteImageUri
        if (quickImage != null &&
            System.currentTimeMillis() - quickPasteImageAt <
                PastePhotoLogic.CHIP_WINDOW_MS
        ) {
            bar.addView(pastePhotoChip(quickImage))
        }
        if (!prefs.suggestions) return
        // Undo / Quick Paste / calculator chips come first. The
        // v2.51 undo chip above already covers recorded inserts.
        undoInsert?.takeIf {
            undoStack.chipLive(System.currentTimeMillis()) ==
                UndoRedoLogic.Chip.NONE
        }?.let { inserted ->
            bar.addView(iconChip(Icon.UNDO, "Undo") {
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
            QuickPasteLogic.chipVisible(
                quick, quickPasteAt, System.currentTimeMillis(),
                prefs.dismissedQuickPaste)
        ) {
            bar.addView(chip("Paste: " + quick.replace("\n", " ").trim().take(18)) {
                insertWithUndo(quick)
            }.apply {
                contentDescription = "Paste copied text"
                setOnLongClickListener {
                    dismissQuickPaste(quick)
                    true
                }
            })
            // ✕ dismisses this clip for good; a new copy shows again.
            bar.addView(iconChip(Icon.CLOSE, "Dismiss paste") {
                dismissQuickPaste(quick)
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
        // Currency converter (v2.23): "100 USD" -> "= 364 QAR" chip.
        // Tap inserts the result; long-press picks the target
        // currency and makes it the default.
        if (prefs.currencyEnabled) {
            CurrencyLogic.detect(beforeText)?.let { hit ->
                bar.addView(currencyChip(hit))
            }
        }
        val prefix = currentWord()
        // Number/mixed token ("123", "၁၂၃", "12.5", "abc123"): no
        // dictionary word is being typed, but the strip behaves
        // exactly like text typing — the typed token itself in the
        // verbatim centre slot, tools hidden (v1.90).
        val verbatim = TypingTokenLogic.verbatimToken(beforeText)
        val afterSpace = prefix.isEmpty() &&
            beforeText.lastOrNull()?.isWhitespace() == true
        val previousWord = if (afterSpace)
            SmartSuggestionLogic.previousWord(beforeText, prefix) else null
        val lastNonSpace = beforeText.trimEnd().lastOrNull()
        // Keep the strip quiet after sentence-ending punctuation, even
        // when the user has already typed the following space.
        val sentenceEnded = lastNonSpace == '.' || lastNonSpace == '။' ||
            lastNonSpace == '!' || lastNonSpace == '?'
        if (prefix.isEmpty() && verbatim == null) {
            // After a space the strip shows next-word predictions
            // (first position) and/or the finished word's emoji
            // (centre slot, v2.49) — either alone keeps it alive.
            val emojiAfterSpace = prefs.emojiSuggestions &&
                previousWord != null &&
                SmartSuggestionLogic.emojisFor(previousWord,
                    learned = learnedEmoji()).isNotEmpty()
            if (!afterSpace || sentenceEnded || previousWord == null ||
                (!prefs.nextWordPrediction && !emojiAfterSpace)) return
        }
        // Script of the active word (or the preceding word after a
        // space) picks the dictionary and contextual predictions.
        val detection = LanguageDetection.detect(previousWord ?: prefix)
        val suggestions = when {
            afterSpace && previousWord != null &&
                !prefs.nextWordPrediction -> emptyList()
            afterSpace && previousWord != null -> {
                val prevPrev = SmartSuggestionLogic
                    .previousWords(beforeText, prefix, 2)
                    .let { if (it.size >= 2) it[it.size - 2] else null }
                (bigrams.nextFor(previousWord) +
                    Dictionary.nextWord(previousWord, emptyList(), prevPrev))
                    .distinct().take(8)
            }
            verbatim != null -> listOf(verbatim)
            detection.script == LanguageDetection.Script.MYANMAR ->
                Dictionary.suggestMyanmar(prefix, recentWords.all())
            detection.script == LanguageDetection.Script.LATIN ->
                Dictionary.suggest(prefix, recentWords.all())
            else -> listOf(prefix)
        }
        // Smart ranking: context-predicted completions (learned
        // bigrams + bundled next-word table for the previous word),
        // then personal learned words, then dictionary order. At an
        // empty prefix after a space, show the contextual candidates
        // directly; punctuation and sentence endings stay suppressed.
        val ranked = if (afterSpace) {
            suggestions.distinct().take(8)
        } else if (verbatim == null &&
            (detection.script == LanguageDetection.Script.LATIN ||
                detection.script == LanguageDetection.Script.MYANMAR)) {
            val contextNext = if (prefs.nextWordPrediction) {
                if (detection.script == LanguageDetection.Script.MYANMAR &&
                    SmartSuggestionLogic.hasSentenceBoundaryBefore(
                        beforeText, prefix)) {
                    MyDictionary.starters
                } else {
                    val prevs = SmartSuggestionLogic
                        .previousWords(beforeText, prefix, 2)
                    val prev = prevs.lastOrNull()
                    if (prev == null) emptyList()
                    else bigrams.nextFor(prev) +
                        Dictionary.nextWord(prev, emptyList(),
                            if (prevs.size >= 2) prevs[prevs.size - 2] else null)
                }
            } else emptyList()
            SmartSuggestionLogic.rank(
                suggestions, prefix, recentWords.all(), contextNext)
                .ifEmpty { suggestions }
        } else suggestions
        // While typing with no dictionary match, show the typed word
        // itself (Gboard verbatim slot) instead of a blank strip —
        // the toolbar buttons are hidden in this state.
        val effectiveSuggestions =
            if (ranked.isEmpty() && prefix.isNotEmpty()) listOf(prefix)
            else ranked
        // Emoji suggestions (v2.49 expansion): phrase / exact /
        // inflection / while-typing prefix, and after a space the
        // just-finished word still offers its emoji. Tapping one
        // appends it, keeping the typed word.
        val emojiSuggestions = if (prefs.emojiSuggestions &&
            verbatim == null) {
            val context = SmartSuggestionLogic
                .previousWords(beforeText, prefix, 3)
            if (prefix.isNotEmpty()) {
                SmartSuggestionLogic.emojisFor(prefix, context,
                    learned = learnedEmoji())
            } else if (context.isNotEmpty()) {
                SmartSuggestionLogic.emojisFor(
                    context.last(), context.dropLast(1),
                    learned = learnedEmoji())
            } else emptyList()
        } else emptyList()
        if (effectiveSuggestions.isEmpty() && emojiSuggestions.isEmpty() &&
            bar.childCount == 0) return
        // Scrollable candidate strip: show every ranked word (up to the
        // dictionary's six candidates) instead of limiting the row to
        // three fixed slots. The next-word/correction candidate
        // stays first/bold; emoji chips sit in the centre slot.
        val correction = if (prefs.autoCorrect && detection.isPureLatin &&
            !fieldNoCorrect &&
            TypingTokenLogic.wordActionAllowed(beforeText)) {
            Dictionary.autoCorrect(prefix, recentWords.all())
        } else null
        val center = correction ?: effectiveSuggestions.firstOrNull()
        val wordCandidates = buildList {
            if (correction != null) add(correction)
            addAll(effectiveSuggestions.filterNot { it == correction })
        }
        // Placement (v2.49, Han): next-word suggestion FIRST,
        // emoji chips in the middle/centre slot (3rd position,
        // Gboard-style) — never first, never last.
        val visibleSuggestions = SmartSuggestionLogic
            .interleaveEmoji(wordCandidates, emojiSuggestions)
        // Soft wave: candidates rise/fade in with a small stagger, but
        // only when the strip content actually changed.
        val signature = visibleSuggestions.joinToString("|") +
            "#" + bar.childCount
        val waveIn = prefs.suggestionAnimation &&
            signature != lastSuggestionSignature
        lastSuggestionSignature = signature
        for ((index, suggestion) in visibleSuggestions.withIndex()) {
            if (index > 0) bar.addView(View(this).apply {
                setBackgroundColor(palette.specialKeyBackground)
                layoutParams = LinearLayout.LayoutParams(dp(1), dp(20)).apply {
                    gravity = Gravity.CENTER_VERTICAL
                }
            })
            val isEmojiSuggestion = suggestion in emojiSuggestions
            bar.addView(TextView(this).apply {
                text = suggestion
                textSize = prefs.suggestionTextSizeSp.toFloat() +
                    if (!isEmojiSuggestion && suggestion == center) 0.5f else 0f
                typeface = if (!isEmojiSuggestion && suggestion == center) {
                    Typeface.create("sans-serif", Typeface.BOLD)
                } else {
                    Typeface.create("sans-serif-medium", Typeface.NORMAL)
                }
                setTextColor(
                    if (!isEmojiSuggestion && suggestion == center)
                        palette.keyText else palette.mutedText)
                gravity = Gravity.CENTER
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = dp(168)
                minWidth = dp(48)
                setPadding(dp(12), 0, dp(12), 0)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    dp(toolbarStripHeightDp()))
                attachPressEffect(this)
                setOnClickListener {
                    feedback()
                    if (isEmojiSuggestion) {
                        // Learn word/phrase -> this emoji (v2.62).
                        val ctx = SmartSuggestionLogic.previousWords(
                            beforeText, prefix, 3)
                        if (prefix.isNotEmpty())
                            learnEmoji(prefix, ctx, suggestion)
                        else if (ctx.isNotEmpty())
                            learnEmoji(ctx.last(), ctx.dropLast(1), suggestion)
                        commit(suggestion)
                        updateSuggestionsSoon()
                    } else insertSuggestion(suggestion)
                }
                // MBoard: hold a learned suggestion to forget it.
                setOnLongClickListener {
                    if (isEmojiSuggestion) {
                        val ctx = SmartSuggestionLogic.previousWords(
                            beforeText, prefix, 3)
                        val forgot = if (prefix.isNotEmpty())
                            forgetLearnedEmoji(prefix, ctx, suggestion)
                        else if (ctx.isNotEmpty())
                            forgetLearnedEmoji(
                                ctx.last(), ctx.dropLast(1), suggestion)
                        else false
                        if (forgot) {
                            feedback()
                            Toast.makeText(this@LinkaKeyboardService,
                                "Forgot learned emoji",
                                Toast.LENGTH_SHORT).show()
                            updateSuggestions()
                            true
                        } else false
                    } else if (recentWords.forget(suggestion)) {
                        feedback()
                        Toast.makeText(this@LinkaKeyboardService,
                            "Forgot \"$suggestion\"",
                            Toast.LENGTH_SHORT).show()
                        updateSuggestions()
                        true
                    } else false
                }
                if (waveIn) {
                    alpha = 0f
                    translationY = dp(7).toFloat()
                    animate().alpha(1f).translationY(0f)
                        .setStartDelay(index * 35L)
                        .setDuration(190L)
                        .start()
                }
            })
        }
    }

    // ---- Currency converter (v2.23, shared gist v2.27) ----
    @Volatile private var currencyFetchInFlight = false
    @Volatile private var currencyFetchFailedAt = 0L
    @Volatile private var currencySharedFailedAt = 0L

    /** GET [url] as text, or null on any failure. Callers parse
     *  strictly, so an error page counts as failure and the cache
     *  keeps serving. */
    private fun fetchText(url: String, accept: String): String? = try {
        val conn = (java.net.URL(url).openConnection()
            as java.net.HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("Accept", accept)
        }
        try {
            if (conn.responseCode == 200) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else null
        } finally {
            conn.disconnect()
        }
    } catch (e: Exception) {
        null
    }

    /** Refresh cached rates in the background when due: shared
     *  gist hourly (hand-edited), API every 12h. Each fails on its
     *  own 10-minute backoff — a gist failure must not block
     *  API rates, and vice versa. The chip renders from cache
     *  meanwhile; a fresh fetch re-renders it. Called when the
     *  currency chip appears. */
    private fun maybeFetchCurrencyRates() {
        val now = System.currentTimeMillis()
        if (currencyFetchInFlight) return
        val wantShared = CurrencyLogic.needsSharedFetch(
            prefs.currencySharedAt, now) &&
            now - currencySharedFailedAt >= 10 * 60 * 1000
        val wantApi = CurrencyLogic.needsFetch(
            prefs.currencyRatesAt, now) &&
            now - currencyFetchFailedAt >= 10 * 60 * 1000
        if (!wantShared && !wantApi) return
        currencyFetchInFlight = true
        Thread {
            var changed = false
            if (wantShared) {
                val parsed = fetchText(
                    CurrencyLogic.SHARED_RAW_URL, "application/json")
                    ?.let { CurrencyLogic.parseSharedJson(it) }
                if (parsed != null) {
                    prefs.currencySharedCache =
                        CurrencyLogic.encodeShared(parsed)
                    prefs.currencySharedAt = System.currentTimeMillis()
                    changed = true
                } else {
                    currencySharedFailedAt = System.currentTimeMillis()
                }
            }
            if (wantApi) {
                val parsed = fetchText(
                    "https://open.er-api.com/v6/latest/USD",
                    "application/json")
                    ?.let { CurrencyLogic.parseApiResponse(it) }
                if (parsed != null) {
                    prefs.currencyRatesCache =
                        CurrencyLogic.encodeRates(parsed.rates)
                    prefs.currencyRatesAt = System.currentTimeMillis()
                    changed = true
                } else {
                    currencyFetchFailedAt = System.currentTimeMillis()
                }
            }
            currencyFetchInFlight = false
            if (changed) updateSuggestionsSoon()
        }.apply { isDaemon = true; name = "linka-currency" }.start()
    }

    private fun currencyChip(hit: CurrencyLogic.Hit): TextView {
        maybeFetchCurrencyRates()
        val target = CurrencyLogic.resolveTarget(
            hit, prefs.currencyDefaultTarget)
        val rates = CurrencyLogic.decodeRates(prefs.currencyRatesCache)
        val overrides =
            CurrencyLogic.decodeOverrides(prefs.currencyOverrides)
        val shared =
            CurrencyLogic.decodeShared(prefs.currencySharedCache)
        val converted = CurrencyLogic.convert(
            hit.amount, hit.from, target, rates, overrides, shared)
        // "old rate" only when the source that priced it is old:
        // manual never, shared/API by their own fetch time.
        val stale = converted != null && when (
            CurrencyLogic.source(hit.from, target, rates, overrides,
                shared)) {
            CurrencyLogic.Source.SHARED -> CurrencyLogic.isStale(
                prefs.currencySharedAt, System.currentTimeMillis())
            CurrencyLogic.Source.API -> CurrencyLogic.isStale(
                prefs.currencyRatesAt, System.currentTimeMillis())
            else -> false
        }
        val label = when {
            converted == null ->
                "${CurrencyLogic.format(hit.amount)} ${hit.from} → $target …"
            stale ->
                "= ${CurrencyLogic.format(converted)} $target · old rate"
            else -> "= ${CurrencyLogic.format(converted)} $target"
        }
        return chip(label) {
            if (converted != null) {
                val tail = currentInputConnection
                    ?.getTextBeforeCursor(64, 0)?.toString() ?: ""
                val insert = "${CurrencyLogic.format(converted)} $target"
                commit(if (tail.endsWith(" ") || tail.endsWith("="))
                    "= $insert" else " = $insert")
                updateSuggestionsSoon()
            } else {
                Toast.makeText(this,
                    "No exchange rate yet — check internet",
                    Toast.LENGTH_SHORT).show()
            }
        }.apply {
            maxWidth = dp(240)
            setOnLongClickListener {
                feedback()
                showCurrencyPicker(this, hit)
                true
            }
        }
    }

    /** Long-press on the currency chip: pick target, set as default. */
    private fun showCurrencyPicker(anchor: View, hit: CurrencyLogic.Hit) {
        val over = overlay ?: return
        clearOverlayExceptRings()
        val codes = CurrencyLogic.COMMON.filter { it != hit.from }
        val perRow = 5
        val cellW = dp(64)
        val cellH = dp(48)
        val rows = (codes.size + perRow - 1) / perRow
        val w = perRow * cellW + dp(10)
        val h = rows * cellH + dp(10)
        val (x, y) = overlayPos(anchor, w, h)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(palette.keyBackground, 14, palette.outline)
            setPadding(dp(5), dp(5), dp(5), dp(5))
            elevation = dp(8).toFloat()
            layoutParams = FrameLayout.LayoutParams(w, h).apply {
                leftMargin = x; topMargin = y
            }
        }
        var i = 0
        while (i < codes.size) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            for (j in 0 until perRow) {
                val code = codes.getOrNull(i + j) ?: break
                val isDefault = code == prefs.currencyDefaultTarget
                row.addView(TextView(this).apply {
                    text = code
                    textSize = 14f
                    gravity = Gravity.CENTER
                    typeface = Typeface.create(
                        "sans-serif-medium",
                        if (isDefault) Typeface.BOLD else Typeface.NORMAL)
                    setTextColor(
                        if (isDefault) palette.onAccent else palette.keyText)
                    background = rounded(
                        if (isDefault) palette.accent
                        else palette.specialKeyBackground, 10)
                    layoutParams = LinearLayout.LayoutParams(
                        cellW - dp(4), cellH - dp(4)
                    ).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
                    attachPressEffect(this)
                    setOnClickListener {
                        feedback()
                        prefs.currencyDefaultTarget = code
                        hideOverlay()
                        updateSuggestions()
                    }
                })
            }
            box.addView(row)
            i += perRow
        }
        over.addView(box)
        over.setOnClickListener { hideOverlay() }
    }

    private fun chip(label: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 13.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(palette.keyText)
            background = rounded(palette.specialKeyBackground, 18)
            gravity = Gravity.CENTER
            // Never let a long paste preview run off the strip: one line,
            // capped width, ellipsized (the full text still pastes).
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(176)
            setPadding(dp(12), 0, dp(12), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(toolbarStripHeightDp() - 10)
            ).apply { setMargins(dp(3), dp(5), dp(3), dp(5)) }
            attachPressEffect(this)
            setOnClickListener { feedback(); onClick() }
        }

    /** Icon-only strip chip (Done / Cancel / Undo / Search …). */
    private fun iconChip(
        icon: Icon, desc: String, onClick: () -> Unit
    ): View = IconView(this, icon, palette.keyText, PanelMetrics.PANEL_ICON_DP).apply {
        contentDescription = desc
        background = rounded(palette.specialKeyBackground,
            PanelMetrics.ICON_BG_RADIUS_DP)
        layoutParams = LinearLayout.LayoutParams(
            dp(PanelMetrics.ICON_BG_DP),
            dp(minOf(PanelMetrics.ICON_BG_DP,
                toolbarStripHeightDp() - 10)))
            .apply { setMargins(dp(3), dp(5), dp(3), dp(5)) }
        attachPressEffect(this)
        setOnClickListener { feedback(); onClick() }
    }

    /** Clipboard holds something Paste could insert. */
    private fun hasClipboardText(): Boolean = try {
        val cm = getSystemService(ClipboardManager::class.java)
        cm?.hasPrimaryClip() == true &&
            (cm.primaryClip?.itemCount ?: 0) > 0
    } catch (e: Exception) {
        false
    }

    /** Plain text on the clipboard, or null (image / empty). */
    private fun clipboardText(): String? = try {
        val cm = getSystemService(ClipboardManager::class.java)
        val clip = cm?.primaryClip
        if (clip == null || clip.itemCount == 0) null
        else clip.getItemAt(0).coerceToText(this)?.toString()
            ?.takeIf { it.isNotEmpty() }
    } catch (e: Exception) {
        null
    }

    /** One selection-action chip: icon + label, like WM's bar. */
    private fun selectionActionChip(
        action: SelectionActionsLogic.Action, selected: String
    ): View {
        val label = SelectionActionsLogic.label(action)
        val icon = when (action) {
            SelectionActionsLogic.Action.SELECT_ALL -> Icon.SELECT_ALL
            SelectionActionsLogic.Action.CALL -> Icon.SPEAKER
            SelectionActionsLogic.Action.MESSAGE -> Icon.MAIL
            SelectionActionsLogic.Action.EMAIL -> Icon.MAIL
            SelectionActionsLogic.Action.OPEN -> Icon.GLOBE
            SelectionActionsLogic.Action.COPY -> Icon.COPY
            SelectionActionsLogic.Action.CUT -> Icon.CUT
            SelectionActionsLogic.Action.PASTE -> Icon.PASTE
            SelectionActionsLogic.Action.DELETE -> Icon.BACKSPACE
            SelectionActionsLogic.Action.SHARE -> Icon.INSERT
            SelectionActionsLogic.Action.TRANSLATE -> Icon.TRANSLATE
            SelectionActionsLogic.Action.AI -> Icon.SPARKLE
            SelectionActionsLogic.Action.DICTIONARY -> Icon.BOOK
            SelectionActionsLogic.Action.SAVE_NOTE -> Icon.NOTE
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            contentDescription = label
            background = rounded(palette.specialKeyBackground, 18)
            setPadding(dp(10), 0, dp(12), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(toolbarStripHeightDp() - 10)
            ).apply { setMargins(dp(3), dp(5), dp(3), dp(5)) }
        }
        row.addView(IconView(this, icon, palette.keyText,
            PanelMetrics.PANEL_ICON_DP).apply {
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
        })
        row.addView(TextView(this).apply {
            text = label
            textSize = 13.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(palette.keyText)
            isSingleLine = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(5) }
        })
        row.isClickable = true
        attachPressEffect(row)
        row.setOnClickListener {
            feedback()
            runSelectionAction(action, selected)
        }
        return row
    }

    /** Runs one selection action against the live host selection. */
    private fun runSelectionAction(
        action: SelectionActionsLogic.Action, selected: String
    ) {
        val ic = currentInputConnection
        fun contextMenu(id: Int) {
            ic?.performContextMenuAction(id)
        }
        fun openIntent(intent: Intent, fail: String) {
            try {
                startActivity(intent.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) {
                Toast.makeText(this, fail, Toast.LENGTH_SHORT).show()
            }
        }
        when (action) {
            SelectionActionsLogic.Action.SELECT_ALL ->
                contextMenu(android.R.id.selectAll)
            SelectionActionsLogic.Action.COPY ->
                contextMenu(android.R.id.copy)
            SelectionActionsLogic.Action.CUT -> {
                val anchors = editAnchors(0, true)
                contextMenu(android.R.id.cut); selecting = false
                recordEdit(selected, "", anchors)
                updateSuggestionsSoon()
            }
            SelectionActionsLogic.Action.PASTE -> {
                val anchors = editAnchors(0, true)
                val pasted = clipboardText()
                contextMenu(android.R.id.paste); selecting = false
                if (pasted != null) recordEdit(selected, pasted, anchors)
                updateSuggestionsSoon()
            }
            SelectionActionsLogic.Action.DELETE -> {
                val anchors = editAnchors(0, true)
                // Empty commit replaces the selection.
                ic?.commitText("", 1); selecting = false
                recordEdit(selected, "", anchors)
                updateSuggestionsSoon()
            }
            SelectionActionsLogic.Action.CALL -> openIntent(
                Intent(Intent.ACTION_DIAL, Uri.parse(
                    "tel:" + SelectionActionsLogic.phoneDigits(selected))),
                "No dialer found")
            SelectionActionsLogic.Action.MESSAGE -> openIntent(
                Intent(Intent.ACTION_SENDTO, Uri.parse(
                    "smsto:" + SelectionActionsLogic.phoneDigits(selected))),
                "No messaging app found")
            SelectionActionsLogic.Action.EMAIL -> openIntent(
                Intent(Intent.ACTION_SENDTO,
                    Uri.parse("mailto:$selected")),
                "No email app found")
            SelectionActionsLogic.Action.OPEN -> openIntent(
                Intent(Intent.ACTION_VIEW, Uri.parse(
                    SelectionActionsLogic.openUrl(selected))),
                "No browser found")
            SelectionActionsLogic.Action.SHARE -> openIntent(
                Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, selected)
                }, "Share"),
                "Nothing to share with")
            // Translate composer / AI panel / Dictionary all read
            // the live selection themselves on open.
            SelectionActionsLogic.Action.TRANSLATE ->
                openTranslateComposer()
            SelectionActionsLogic.Action.AI -> showPanel(Panel.AI)
            SelectionActionsLogic.Action.DICTIONARY -> openDictionary()
            SelectionActionsLogic.Action.SAVE_NOTE -> {
                noteStore.upsert(null, selected)
                Toast.makeText(this, "Saved to Notepad",
                    Toast.LENGTH_SHORT).show()
            }
        }
        updateSuggestionsSoon()
    }

    /** Icon-only panel action button (Insert / Copy / Play …). */
    private fun iconActionButton(
        icon: Icon, desc: String, primary: Boolean = false,
        onClick: () -> Unit
    ): View = IconView(
        this, icon,
        if (primary) palette.onAccent else palette.onAccentContainer,
        PanelMetrics.PANEL_ICON_DP
    ).apply {
        contentDescription = desc
        background = rounded(
            if (primary) palette.accent else palette.accentContainer,
            PanelMetrics.ICON_BG_RADIUS_DP)
        minimumWidth = dp(PanelMetrics.ICON_BG_DP)
        minimumHeight = dp(PanelMetrics.ICON_BG_DP)
        layoutParams = LinearLayout.LayoutParams(
            dp(PanelMetrics.ICON_BG_DP), dp(PanelMetrics.ICON_BG_DP))
            .apply { setMargins(dp(3), dp(2), dp(3), dp(2)) }
        attachPressEffect(this)
        setOnClickListener { feedback(); onClick() }
    }

    private fun insertSuggestion(suggestion: String) {
        val ic = currentInputConnection ?: return
        val prefix = currentWord()
        val before = ic.getTextBeforeCursor(64, 0)?.toString() ?: ""
        // Verbatim number/mixed token: replace the WHOLE token
        // ("abc123"), not just the letters-only prefix (empty
        // there) — otherwise tapping it would duplicate the token.
        val token = TypingTokenLogic.currentToken(before)
        val deleteLen = if (suggestion == token &&
            token.length > prefix.length) token.length else prefix.length
        val prev = Regex("[A-Za-z']+|\\S+").findAll(
            before.dropLast(deleteLen).trimEnd()).lastOrNull()?.value
        if (deleteLen > 0) ic.deleteSurroundingText(deleteLen, 0)
        ic.commitText("$suggestion ", 1)
        // Numbers and mixed-script tokens are never learned as words.
        if (!incognito() && !TypingTokenLogic.containsDigit(suggestion) &&
            LanguageDetection.detect(suggestion).isLearnable) {
            recentWords.learn(suggestion)
            // Learn the pair to improve next-word prediction.
            if (prev != null && prev != suggestion &&
                LanguageDetection.detect(prev).script !=
                    LanguageDetection.Script.MIXED) {
                bigrams.learn(prev, suggestion)
            }
        }
        updateSuggestionsSoon()
    }

    // -------------------------------------------------------------- clipboard
    private val captureClipboardRunnable = Runnable {
        if (!incognito()) captureClipboard()
    }

    /** Clipboard reads can return null in the first moments after
     *  the IME window shows (focus/OEM timing) and the change
     *  listener often does not fire while the keyboard is hidden,
     *  so re-check shortly after showing (v1.85). */
    private fun scheduleClipboardRecheck() {
        handler.removeCallbacks(captureClipboardRunnable)
        handler.postDelayed(captureClipboardRunnable, 350)
        handler.postDelayed(captureClipboardRunnable, 1200)
    }

    /** Last clipboard check, shown in Settings → Permissions so a
     *  missing chip is diagnosable from a screenshot. */
    private fun noteClipEvent(event: String) {
        try {
            val time = java.text.SimpleDateFormat(
                "HH:mm:ss", java.util.Locale.US
            ).format(java.util.Date())
            getSharedPreferences("linka", MODE_PRIVATE).edit()
                .putString("clip_event", "$time $event").apply()
        } catch (e: Exception) { /* diagnostics only */ }
    }

    /**
     * Queue a clipboard capture on the background thread (keyboard
     * open / recheck / listener / MediaStore observer paths).
     * [immediate] is only for explicit panel actions that read the
     * store right after capturing (clipboard panel, saved-text add);
     * it still serialises behind any in-flight background capture.
     */
    private fun captureClipboard(
        fromListener: Boolean = false, immediate: Boolean = false
    ) {
        if (incognito()) return
        if (immediate) {
            synchronized(captureLock) { captureClipboardNow(fromListener) }
            return
        }
        synchronized(captureQueueLock) {
            if (captureQueued) {
                if (fromListener) captureQueuedFromListener = true
                return
            }
            captureQueued = true
            captureQueuedFromListener = fromListener
        }
        try {
            clipboardExecutor.execute {
                val listener: Boolean
                synchronized(captureQueueLock) {
                    listener = captureQueuedFromListener
                    captureQueued = false
                    captureQueuedFromListener = false
                }
                synchronized(captureLock) { captureClipboardNow(listener) }
            }
        } catch (e: Exception) {
            synchronized(captureQueueLock) {
                captureQueued = false
                captureQueuedFromListener = false
            }
        }
    }

    private fun captureClipboardNow(fromListener: Boolean = false) {
        if (incognito()) return
        try {
            val cm = getSystemService(ClipboardManager::class.java) ?: return
            val clip = cm.primaryClip
            if (clip == null || clip.itemCount == 0) {
                // No readable clip (empty, or access not yet granted
                // in the first moments after showing): a fresh
                // screenshot/photo can still arm the chip.
                noteClipEvent("clip=null/empty listener=$fromListener")
                armRecentPhotoIfFresh(clipTimestampMs = 0, hasTextClip = false)
                return
            }
            if (fromListener) clipboardStore.clearSuppression()
            // Respect the sensitive-content flag (password managers set it).
            if (Build.VERSION.SDK_INT >= 33) {
                val sensitive = clip.description.extras
                    ?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) == true
                if (sensitive) return
            }
            val clipTimestampMs = try { clip.description.timestamp }
                catch (e: Exception) { 0L }
            val mimeTypes = (0 until clip.description.mimeTypeCount)
                .map { clip.description.getMimeType(it) }
            // Candidate URIs: item.uri, intent EXTRA_STREAM / data
            // (some gallery/share apps copy the photo that way).
            // Text/HTML payloads are passed to the logic too: some
            // apps copy a photo as text "content://…" or <img src>.
            val uriCandidates = (0 until clip.itemCount).flatMap { i ->
                val item = clip.getItemAt(i)
                val stream = try {
                    @Suppress("DEPRECATION")
                    item.intent?.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                } catch (e: Exception) { null }
                listOfNotNull(item.uri, stream, item.intent?.data)
            }.distinctBy { it.toString() }
            val rawText = try {
                (0 until clip.itemCount).firstNotNullOfOrNull {
                    clip.getItemAt(it).text?.toString()
                }
            } catch (e: Exception) { null }
            val rawHtml = try {
                (0 until clip.itemCount).firstNotNullOfOrNull {
                    clip.getItemAt(it).htmlText
                }
            } catch (e: Exception) { null }
            val decision = PastePhotoLogic.classify(
                mimeTypes,
                uriCandidates.map { u ->
                    PastePhotoLogic.Candidate(
                        u.toString(),
                        try { contentResolver.getType(u) }
                        catch (e: Exception) { null })
                },
                rawText, rawHtml)
            if (decision is PastePhotoLogic.Decision.Image) {
                val hint = mimeTypes.firstOrNull {
                    it.startsWith("image/") && it != "image/*"
                }
                var imageUri: Uri? = null
                var localImage: Uri? = null
                for (candidate in decision.ordered) {
                    val u = try { Uri.parse(candidate.uri) }
                        catch (e: Exception) { continue }
                    // copyIn validates the bytes really decode as
                    // an image, so speculative candidates are safe.
                    val copied = ClipboardImages.copyIn(this, u, hint)
                    if (copied != null ||
                        candidate.uri in decision.explicit) {
                        imageUri = u
                        localImage = copied ?: u
                        break
                    }
                }
                if (imageUri != null && localImage != null) {
                    val now = System.currentTimeMillis()
                    val suppressed = clipboardStore.suppressedImage()
                    val suppressedAt = clipboardStore.suppressedAt()
                    if (PastePhotoLogic.suppressionActive(
                            suppressed, imageUri.toString(),
                            suppressedAt, clipTimestampMs, now) ||
                        PastePhotoLogic.suppressionActive(
                            suppressed, localImage.toString(),
                            suppressedAt, clipTimestampMs, now)) {
                        noteClipEvent("photo suppressed mimes=$mimeTypes")
                        armRecentPhotoIfFresh(
                            clipTimestampMs, hasTextClip = false,
                            quietIfNoPick = true)
                        return
                    }
                    clipboardStore.clearSuppression()
                    clipboardStore.addImage(localImage.toString())
                    // Arm on every capture of the current clip, not
                    // only when it first reaches the top of history.
                    // A dismissed/pasted photo re-arms when the clip
                    // timestamp shows a genuine re-copy, without
                    // depending on the listener having fired.
                    if (fromListener) {
                        consumedPasteImageUri = null
                        consumedPasteImageAt = 0L
                    }
                    val arm = PastePhotoLogic.shouldArm(
                        localImage.toString(), consumedPasteImageUri,
                        consumedPasteImageAt, clipTimestampMs)
                    noteClipEvent(
                        "photo clip mimes=$mimeTypes arm=$arm " +
                            "listener=$fromListener")
                    if (arm) {
                        quickPasteImageUri = localImage.toString()
                        quickPasteImageAt = now
                        quickPasteText = null
                        updateSuggestionsSoon()
                    }
                    // A screenshot taken after this copy is newer
                    // and should own the chip instead (v1.86: this
                    // path used to return before ever checking).
                    armRecentPhotoIfFresh(
                        clipTimestampMs, hasTextClip = false,
                        quietIfNoPick = true)
                    return
                }
                // URI candidates existed but none decoded as an
                // image: fall through to text handling below.
                noteClipEvent(
                    "uri clip not image mimes=$mimeTypes " +
                        "candidates=${decision.ordered.size}")
            }
            val text = clip.getItemAt(0).coerceToText(this)?.toString()
            if (text.isNullOrBlank()) {
                noteClipEvent("clip no text/photo mimes=$mimeTypes")
                armRecentPhotoIfFresh(clipTimestampMs, hasTextClip = false)
                return
            }
            // A password generated here must never enter clipboard history.
            if (generatedPassword.isNotEmpty() && text == generatedPassword) return
            // Skip the clip the user just deleted/cleared; it is still the
            // system clipboard, so without this it reappears immediately.
            // Suppression expires (see PastePhotoLogic) so it can
            // never permanently block a genuine re-copy.
            val now = System.currentTimeMillis()
            if (text.trim() == clipboardStore.suppressedText() &&
                now - clipboardStore.suppressedAt() in
                    0 until PastePhotoLogic.SUPPRESSION_TTL_MS &&
                clipTimestampMs <= clipboardStore.suppressedAt()) {
                armRecentPhotoIfFresh(clipTimestampMs, hasTextClip = true)
                return
            }
            clipboardStore.clearSuppression()
            // A text copy replaced the photo on the clipboard —
            // unless a screenshot/photo is newer than that text.
            if (quickPasteImageUri != null) {
                quickPasteImageUri = null
                updateSuggestionsSoon()
            }
            // Known = already in history anywhere. (The old check
            // compared only the top entry, but all() sorts pinned
            // first — with any pinned clip the current clip was
            // never "top", so every keyboard-open recheck looked
            // new and re-armed the chip for an old clip.)
            val known = clipboardStore.all().any { it.text == text.trim() }
            clipboardStore.add(text)
            noteClipEvent("text clip mimes=$mimeTypes known=$known")
            // Arm on a genuine copy event (listener) or a clip we
            // have never seen; a mere recheck on keyboard open
            // must not resurrect the chip. Dismissed clips (✕)
            // never arm again.
            if ((fromListener || !known) && prefs.quickPaste &&
                text.isNotBlank() &&
                !QuickPasteLogic.isDismissed(
                    text, prefs.dismissedQuickPaste)
            ) {
                quickPasteText = text
                quickPasteAt = now
                updateSuggestionsSoon()
            }
            armRecentPhotoIfFresh(clipTimestampMs, hasTextClip = true)
        } catch (e: Exception) {
            noteClipEvent("clip check failed: ${e.javaClass.simpleName}")
        }
    }

    /**
     * Gboard-style: a screenshot or just-saved photo arms the
     * Paste photo chip even though nothing was copied. Needs the
     * Photos permission (Settings → Permissions); without it this
     * is a no-op and copied-photo paste still works.
     *
     * v1.86 rewrite: v1.85 read only the single newest MediaStore
     * row and silently gave up on any mismatch, so the user's
     * screenshot chip never appeared. Now up to 30 rows are
     * evaluated by PastePhotoLogic.eligibleRecentPhotos (pending/
     * trashed/future-dated rows skipped, seconds-vs-milliseconds
     * normalised, DATE_MODIFIED/DATE_TAKEN considered, unknown-age
     * text clips no longer block), a MediaStore ContentObserver
     * triggers this when a screenshot lands, and every outcome is
     * noted in Settings → Permissions → "Last clipboard check".
     */
    private fun armRecentPhotoIfFresh(
        clipTimestampMs: Long, hasTextClip: Boolean,
        quietIfNoPick: Boolean = false
    ) {
        try {
            if (panel != Panel.KEYBOARD || pcMode() || fieldLogin) return
            val fullGranted = (if (Build.VERSION.SDK_INT >= 33)
                Manifest.permission.READ_MEDIA_IMAGES
            else Manifest.permission.READ_EXTERNAL_STORAGE).let {
                checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
            }
            val partialGranted = Build.VERSION.SDK_INT >= 34 &&
                checkSelfPermission(
                    Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
                ) == PackageManager.PERMISSION_GRANTED
            if (!fullGranted && !partialGranted) {
                if (!quietIfNoPick) noteClipEvent(
                    "screenshot chip: no Photos permission")
                return
            }
            val uri = android.provider.MediaStore.Images.Media
                .EXTERNAL_CONTENT_URI
            // Columns added in API 29/30 are only requested there;
            // minSdk is 26 and an unknown column fails the query.
            val projection = mutableListOf(
                android.provider.MediaStore.Images.Media._ID, android.provider.MediaStore.Images.Media.DATE_ADDED, android.provider.MediaStore.Images.Media.DATE_MODIFIED,
                android.provider.MediaStore.Images.Media.MIME_TYPE, android.provider.MediaStore.Images.Media.DISPLAY_NAME)
            if (Build.VERSION.SDK_INT >= 29) {
                projection += android.provider.MediaStore.Images.Media.DATE_TAKEN
                projection += android.provider.MediaStore.Images.Media.RELATIVE_PATH
                projection += android.provider.MediaStore.Images.Media.IS_PENDING
            }
            if (Build.VERSION.SDK_INT >= 30) projection += android.provider.MediaStore.Images.Media.IS_TRASHED
            val rows = ArrayList<PastePhotoLogic.RecentCandidate>()
            val rowUris = HashMap<String, Uri>()
            contentResolver.query(
                uri, projection.toTypedArray(), null, null,
                android.provider.MediaStore.Images.Media.DATE_ADDED + " DESC, " + android.provider.MediaStore.Images.Media.DATE_MODIFIED + " DESC"
            )?.use { cursor ->
                fun col(name: String) = cursor.getColumnIndex(name)
                val idC = col(android.provider.MediaStore.Images.Media._ID)
                val addedC = col(android.provider.MediaStore.Images.Media.DATE_ADDED)
                val modifiedC = col(android.provider.MediaStore.Images.Media.DATE_MODIFIED)
                val mimeC = col(android.provider.MediaStore.Images.Media.MIME_TYPE)
                val nameC = col(android.provider.MediaStore.Images.Media.DISPLAY_NAME)
                val takenC = col(android.provider.MediaStore.Images.Media.DATE_TAKEN)
                val pathC = col(android.provider.MediaStore.Images.Media.RELATIVE_PATH)
                val pendingC = col(android.provider.MediaStore.Images.Media.IS_PENDING)
                val trashedC = col(android.provider.MediaStore.Images.Media.IS_TRASHED)
                while (cursor.moveToNext() && rows.size < 30) {
                    val mediaUri = android.content.ContentUris
                        .withAppendedId(uri, cursor.getLong(idC))
                    rowUris[mediaUri.toString()] = mediaUri
                    rows.add(PastePhotoLogic.RecentCandidate(
                        uri = mediaUri.toString(),
                        dateAddedRaw = if (addedC >= 0)
                            cursor.getLong(addedC) else 0,
                        dateModifiedRaw = if (modifiedC >= 0)
                            cursor.getLong(modifiedC) else 0,
                        dateTakenRaw = if (takenC >= 0 &&
                            !cursor.isNull(takenC))
                            cursor.getLong(takenC) else 0,
                        pending = pendingC >= 0 &&
                            cursor.getInt(pendingC) != 0,
                        trashed = trashedC >= 0 &&
                            cursor.getInt(trashedC) != 0,
                        mimeType = if (mimeC >= 0)
                            cursor.getString(mimeC) else null,
                        relativePath = if (pathC >= 0)
                            cursor.getString(pathC) else null,
                        displayName = if (nameC >= 0)
                            cursor.getString(nameC) else null))
                }
            }
            val now = System.currentTimeMillis()
            val picks = PastePhotoLogic.eligibleRecentPhotos(
                rows, clipTimestampMs, now)
            if (picks.isEmpty()) {
                if (!quietIfNoPick) {
                    val newestAgeSec = rows.mapNotNull {
                        PastePhotoLogic.effectiveDateMs(it, now)
                    }.maxOrNull()?.let { (now - it) / 1000 }
                    noteClipEvent(
                        "screenshot chip: no fresh photo rows=" +
                            rows.size + " newestAgeSec=" + newestAgeSec +
                            " clipTs=" + clipTimestampMs +
                            if (partialGranted && !fullGranted)
                                " partialPhotosOnly" else "")
                }
                return
            }
            for (pick in picks) {
                val mediaUri = rowUris[pick.candidate.uri] ?: continue
                val local = ClipboardImages.copyIn(
                    this, mediaUri, pick.candidate.mimeType)
                val chipUri = (local ?: mediaUri).toString()
                // Dismissed/pasted since taken: stop — an older
                // photo must not pop up in its place.
                if (!PastePhotoLogic.shouldArm(
                        chipUri, consumedPasteImageUri,
                        consumedPasteImageAt, pick.dateMs)) {
                    if (!quietIfNoPick) noteClipEvent(
                        "screenshot chip: already dismissed")
                    return
                }
                if (local == null && !fullGranted) continue
                quickPasteImageUri = chipUri
                quickPasteImageAt = now
                quickPasteText = null
                noteClipEvent(
                    "screenshot chip armed ageSec=" +
                        (now - pick.dateMs) / 1000 +
                        if (pick.candidate.isScreenshot)
                            " screenshot" else " recentPhoto")
                updateSuggestionsSoon()
                return
            }
            if (!quietIfNoPick) noteClipEvent(
                "screenshot chip: fresh photo unreadable")
        } catch (e: Exception) {
            if (!quietIfNoPick) noteClipEvent(
                "screenshot chip check failed: " +
                    e.javaClass.simpleName)
        }
    }

    private fun panelHeader(
        title: String, icon: Icon?, actionIcon: Icon?,
        actionDesc: String = "", onClose: (() -> Unit)? = null,
        onAction: () -> Unit
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(PanelMetrics.HEADER_HEIGHT_DP)
            )
            setPadding(dp(6), 0, dp(6), 0)
            contentDescription = "$title panel header"
        }
        if (icon != null) {
            row.addView(IconView(this, icon, palette.accent,
                PanelMetrics.PANEL_ICON_DP).apply {
                layoutParams = LinearLayout.LayoutParams(
                    dp(PanelMetrics.HEADER_ICON_W_DP),
                    dp(PanelMetrics.HEADER_ICON_H_DP))
            })
        }
        row.addView(TextView(this).apply {
            text = title
            textSize = PanelMetrics.HEADER_TITLE_SP
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(palette.keyText)
            contentDescription = title
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(2), 0, 0, 0)
        })
        if (actionIcon != null) {
            // Icon-only header action; name in contentDescription.
            row.addView(IconView(this, actionIcon, palette.accent,
                PanelMetrics.PANEL_ICON_DP).apply {
                contentDescription = actionDesc
                background = rounded(palette.accentContainer,
                    PanelMetrics.ICON_BG_RADIUS_DP)
                layoutParams = LinearLayout.LayoutParams(
                    dp(PanelMetrics.HEADER_ACTION_W_DP),
                    dp(PanelMetrics.HEADER_ACTION_H_DP))
                    .apply { setMargins(dp(3), 0, dp(3), 0) }
                attachPressEffect(this)
                setOnClickListener { feedback(); onAction() }
            })
        }
        row.addView(iconButton(Icon.CLOSE, "Back to keyboard") {
            (onClose ?: { showPanel(Panel.KEYBOARD) }).invoke()
        })
        return row
    }

    private fun smallButton(label: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            contentDescription = label
            textSize = 13.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setTextColor(palette.onAccentContainer)
            background = rounded(palette.accentContainer, 16)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            minHeight = dp(40)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)
            ).apply { setMargins(dp(3), 0, dp(3), 0) }
            attachPressEffect(this)
            setOnClickListener { feedback(); onClick() }
        }

    /**
     * True when [entry] is what the system clipboard currently
     * holds. A top photo entry carries Linka's local provider URI
     * while the clip carries the source URI (v1.86: comparing them
     * directly never matched, so Delete never suppressed/cleared
     * and the entry resurrected) — map clip URIs through the
     * deterministic local copy before comparing.
     */
    private fun isCurrentClip(entry: ClipEntry): Boolean = try {
        val clip = getSystemService(ClipboardManager::class.java)?.primaryClip
        if (clip == null || clip.itemCount == 0) false
        else {
            val clipUris = (0 until clip.itemCount).flatMap { i ->
                val item = clip.getItemAt(i)
                val stream = try {
                    @Suppress("DEPRECATION")
                    item.intent?.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                } catch (e: Exception) { null }
                listOfNotNull(item.uri, stream, item.intent?.data)
            }.distinctBy { it.toString() }
            val clipLocalUris = if (entry.imageUri == null) emptyList()
                else clipUris.mapNotNull { u ->
                    ClipboardImages.copyIn(this, u)?.toString()
                }
            val clipText = try {
                clip.getItemAt(0).coerceToText(this)?.toString()
            } catch (e: Exception) { null }
            PastePhotoLogic.deleteMatchesCurrentClip(
                entry.text, entry.imageUri, clipText,
                clipUris.map { it.toString() }, clipLocalUris)
        }
    } catch (e: Exception) { false }

    /**
     * Actually empty the system clipboard. Suppression alone
     * expires after 60s and the still-current clip then
     * resurrects in history (v1.86 top-item delete bug).
     */
    private fun clearSystemClipboard() {
        try {
            val cm = getSystemService(ClipboardManager::class.java)
                ?: return
            if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip()
            else cm.setPrimaryClip(
                android.content.ClipData.newPlainText("", ""))
        } catch (e: Exception) { /* suppression still applies */ }
    }

    /** Stops the current system clip being re-captured after a clear. */
    private fun suppressCurrentClip() {
        try {
            val clip = getSystemService(ClipboardManager::class.java)?.primaryClip
                ?: return
            if (clip.itemCount == 0) return
            val uri = (0 until clip.itemCount)
                .firstNotNullOfOrNull { clip.getItemAt(it).uri }
            if (uri != null && (clip.description.hasMimeType("image/*") ||
                    clip.description.hasMimeType("text/uri-list"))) {
                clipboardStore.suppress(null, uri.toString())
                quickPasteImageUri = null
                consumedPasteImageUri = uri.toString()
                consumedPasteImageAt = System.currentTimeMillis()
            } else {
                val text = clip.getItemAt(0).coerceToText(this)?.toString()
                if (!text.isNullOrBlank()) clipboardStore.suppress(text, null)
            }
            if (quickPasteText?.trim() ==
                clipboardStore.suppressedText()) quickPasteText = null
            clearSystemClipboard()
        } catch (e: Exception) { /* clipboard restricted; nothing to do */ }
    }

    private fun buildClipboardPanel(): View {
        captureClipboard(immediate = true)
        if (prefs.clipboardExpiryHours > 0) {
            clipboardStore.expireUnpinned(prefs.clipboardExpiryHours * 60L * 60L * 1000L)
        }
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val entries = clipboardStore.all()
        val hasUnpinned = entries.any { !it.pinned }
        // Clear removes unpinned first (pinned are kept, Gboard-style);
        // when only pinned remain the same button clears those too, so
        // the history can always be emptied completely.
        container.addView(panelHeader(
            "Clipboard", Icon.CLIPBOARD,
            // While a search filter is on, Clear would delete
            // entries the user cannot see — hide it until the
            // query is cleared.
            if (entries.isEmpty() || clipQuery.isNotBlank()) null else Icon.TRASH,
            if (hasUnpinned) "Clear clipboard" else "Clear pinned"
        ) {
            clipboardUndoEntries = entries
            suppressCurrentClip()
            if (hasUnpinned) clipboardStore.clearUnpinned()
            else clipboardStore.clearAll()
            showPanel(Panel.CLIPBOARD)
        })
        clipboardUndoEntries?.let { snapshot ->
            container.addView(smallButton("Undo clear") {
                clipboardStore.restore(snapshot)
                clipboardStore.clearSuppression()
                clipboardUndoEntries = null
                showPanel(Panel.CLIPBOARD)
            })
        }
        container.addView(buildClipboardSearchRow(entries.isNotEmpty()))
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        clipboardListBox = list
        fillClipboardList(list)
        container.addView(ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(list)
        })
        if (clipSearchMode) {
            container.addView(
                if (panelKeysCollapsed) buildShowKeyboardBar()
                else buildKeyboard())
        }
        return container
    }

    /** Fill (or refill, on each search keystroke) the entry list. */
    private fun fillClipboardList(list: LinearLayout) {
        val all = clipboardStore.all()
        val entries = ClipboardSearchLogic.filter(
            all, clipQuery, { it.text }, { it.imageUri })
        if (all.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "Copied text and photos will appear here. Tap an entry to paste it."
                textSize = 14f
                setTextColor(palette.mutedText)
                setPadding(dp(12), dp(PanelMetrics.LIST_EMPTY_PAD_V_DP), dp(12), dp(PanelMetrics.LIST_EMPTY_PAD_V_DP))
            })
        }
        if (all.isNotEmpty() && entries.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "No clipboard entries match \"$clipQuery\"."
                textSize = 14f
                setTextColor(palette.mutedText)
                setPadding(dp(12), dp(PanelMetrics.LIST_EMPTY_PAD_V_DP), dp(12), dp(PanelMetrics.LIST_EMPTY_PAD_V_DP))
            })
        }
        for (entry in entries) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(palette.keyBackground,
                    PanelMetrics.LIST_ROW_RADIUS_DP, palette.outline)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(dp(PanelMetrics.LIST_ROW_MARGIN_H_DP),
                    dp(PanelMetrics.LIST_ROW_MARGIN_V_DP),
                    dp(PanelMetrics.LIST_ROW_MARGIN_H_DP),
                    dp(PanelMetrics.LIST_ROW_MARGIN_V_DP)) }
                setPadding(dp(PanelMetrics.LIST_ROW_PAD_L_DP),
                    dp(PanelMetrics.LIST_ROW_PAD_V_DP),
                    dp(PanelMetrics.LIST_ROW_PAD_R_DP),
                    dp(PanelMetrics.LIST_ROW_PAD_V_DP))
            }
            if (entry.imageUri != null) {
                row.addView(android.widget.ImageView(this).apply {
                    // Sampled thumbnail: setImageURI decoded the full
                    // photo (slow / OOM-prone) and blanked on URIs
                    // whose grant had expired.
                    val thumb = clipboardThumb(entry.imageUri, dp(PanelMetrics.LIST_PHOTO_THUMB_DP))
                    if (thumb != null) setImageBitmap(thumb)
                    else setImageURI(Uri.parse(entry.imageUri))
                    scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                    background = rounded(palette.specialKeyBackground, 8)
                    clipToOutline = true
                    layoutParams = LinearLayout.LayoutParams(
                        dp(PanelMetrics.LIST_PHOTO_THUMB_DP),
                        dp(PanelMetrics.LIST_PHOTO_THUMB_DP))
                    attachPressEffect(this)
                    setOnClickListener { feedback(); insertClipboardImage(entry.imageUri) }
                })
                row.addView(TextView(this).apply {
                    text = "Photo — tap to paste"
                    textSize = PanelMetrics.LIST_TEXT_SP
                    setTextColor(palette.keyText)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    setPadding(dp(8), 0, 0, 0)
                    attachPressEffect(this)
                    setOnClickListener { feedback(); insertClipboardImage(entry.imageUri) }
                })
            } else {
            row.addView(TextView(this).apply {
                text = entry.text
                contentDescription = "Text entry. Tap to insert or paste."
                textSize = PanelMetrics.LIST_TEXT_SP
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(palette.keyText)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                attachPressEffect(this)
                setOnClickListener {
                    feedback()
                    insertWithUndo(entry.text)
                    showPanel(Panel.KEYBOARD)
                }
            })
            }
            if (entry.imageUri == null) {
                row.addView(iconButton(Icon.BOOKMARK, "Save text",
                    sizeDp = PanelMetrics.LIST_ROW_BUTTON_DP) {
                    savedStore.add(entry.text)
                    Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
                })
            }
            row.addView(iconButton(
                Icon.PUSH_PIN, if (entry.pinned) "Unpin" else "Pin",
                if (entry.pinned) palette.accent else palette.mutedText,
                PanelMetrics.LIST_ROW_BUTTON_DP
            ) {
                clipboardStore.togglePinEntry(entry)
                showPanel(Panel.CLIPBOARD)
            })
            row.addView(iconButton(Icon.CLOSE, "Delete",
                sizeDp = PanelMetrics.LIST_ROW_BUTTON_DP) {
                // Deleting the top/current entry (v1.86): suppress
                // unconditionally (60s TTL + clip-timestamp guard
                // makes it safe for old entries) and, when it is
                // still the system clipboard, clear that too —
                // otherwise capture resurrects it, immediately for
                // photos (local-vs-source URI mismatch) or after
                // the suppression TTL for text.
                val wasCurrent = isCurrentClip(entry)
                clipboardStore.suppress(entry.text, entry.imageUri)
                if (quickPasteText?.trim() == entry.text) quickPasteText = null
                if (wasCurrent) clearSystemClipboard()
                clipboardStore.removeEntry(entry)
                entry.imageUri?.let {
                    if (clipboardStore.all().none { e -> e.imageUri == it }) {
                        ClipboardImages.delete(this, Uri.parse(it))
                        clipThumbCache.remove(it)
                    }
                    if (quickPasteImageUri == it) {
                        quickPasteImageUri = null
                        consumedPasteImageUri = it
                        consumedPasteImageAt = System.currentTimeMillis()
                    }
                }
                showPanel(Panel.CLIPBOARD)
            })
            list.addView(row)
        }
    }

    /**
     * Search row on top of the clipboard list (v2.73). Tapping it
     * enters search: keys come up under the filtered list and
     * typing filters live. Enter / header ✕ leave search; the
     * query stays until the ✕ in the row clears it.
     */
    private fun buildClipboardSearchRow(hasEntries: Boolean): View {
        if (!hasEntries && clipQuery.isBlank()) {
            return View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0)
            }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }
        row.addView(IconView(this, Icon.SEARCH, palette.mutedText,
            PanelMetrics.PANEL_ICON_DP).apply {
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(42))
        })
        val field = EditText(this).apply {
            hint = "Search clipboard"
            setTextColor(palette.keyText)
            setHintTextColor(palette.mutedText)
            gravity = Gravity.CENTER_VERTICAL
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            textSize = 15f
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            showSoftInputOnFocus = false
            isFocusable = clipSearchMode
            isFocusableInTouchMode = clipSearchMode
            isCursorVisible = clipSearchMode
            setText(clipQuery)
            val (selFrom, selTo) = searchSelection(SearchField.CLIP)
            setSelection(selFrom, selTo)
            background = rounded(palette.keyBackground, 21, palette.outline)
            setPadding(dp(14), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
            contentDescription = "Search clipboard"
        }
        clipSearchField = field
        if (clipSearchMode) {
            attachTapCursor(field) { offset ->
                setSearchEdit(SearchField.CLIP,
                    CaptureCursorLogic.Edit(clipQuery, offset, offset))
            }
            field.setOnClickListener {
                if (panelKeysCollapsed) expandPanelKeys()
            }
            field.requestFocus()
        } else {
            field.setOnClickListener { feedback(); enterClipboardSearch() }
        }
        row.addView(field)
        val clear = IconView(
            this, Icon.CLOSE, palette.mutedText, PanelMetrics.PANEL_ICON_DP).apply {
            contentDescription = "Clear search"
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(42))
            visibility = if (clipQuery.isEmpty()) View.INVISIBLE
                else View.VISIBLE
            attachPressEffect(this)
            setOnClickListener {
                feedback()
                setSearchQuery(SearchField.CLIP, "")
                if (clipSearchMode) {
                    updateClipboardSearchField()
                    refreshClipboardResults()
                } else showPanel(Panel.CLIPBOARD)
            }
        }
        clipSearchClear = clear
        row.addView(clear)
        return row
    }

    private fun enterClipboardSearch() {
        searchKeysCollapsed = false
        panelKeysCollapsed = false
        clipSearchMode = true
        clipSearchCapture = true
        setSearchQuery(SearchField.CLIP, clipQuery)
        showPanel(Panel.CLIPBOARD)
        updateSuggestionsSoon()
    }

    private fun exitClipboardSearch(keepQuery: Boolean = false) {
        searchKeysCollapsed = false
        panelKeysCollapsed = false
        preservedEditorKey = null
        clipSearchMode = false
        clipSearchCapture = false
        handler.removeCallbacks(clipSearchDebounce)
        if (!keepQuery) setSearchQuery(SearchField.CLIP, "")
        showPanel(Panel.CLIPBOARD)
        updateSuggestionsSoon()
    }

    private fun updateClipboardSearchField() {
        clipSearchField?.apply {
            setTextColor(palette.keyText)
            setHintTextColor(palette.mutedText)
            if (text.toString() != clipQuery) setText(clipQuery)
            val (from, to) = searchSelection(SearchField.CLIP)
            if (selectionStart != from || selectionEnd != to)
                setSelection(from, to)
        }
        clipSearchClear?.visibility =
            if (clipQuery.isEmpty()) View.INVISIBLE else View.VISIBLE
    }

    /** Re-filter the list in place; keys and field stay untouched. */
    private fun refreshClipboardResults() {
        val box = clipboardListBox ?: return
        if (panel != Panel.CLIPBOARD) return
        box.removeAllViews()
        fillClipboardList(box)
    }

    /** Sampled thumbnail for a clipboard photo (cached, max ~112px). */
    private fun clipboardThumb(uriString: String, sizePx: Int): android.graphics.Bitmap? {
        clipThumbCache[uriString]?.let { return it }
        val bmp = try {
            val uri = Uri.parse(uriString)
            val bounds = android.graphics.BitmapFactory.Options()
                .apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use {
                android.graphics.BitmapFactory.decodeStream(it, null, bounds)
            }
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= sizePx &&
                bounds.outHeight / (sample * 2) >= sizePx) sample *= 2
            val opts = android.graphics.BitmapFactory.Options()
                .apply { inSampleSize = sample }
            contentResolver.openInputStream(uri)?.use {
                android.graphics.BitmapFactory.decodeStream(it, null, opts)
            }
        } catch (e: Exception) { null }
        if (clipThumbCache.size > 24) clipThumbCache.clear()
        clipThumbCache[uriString] = bmp
        return bmp
    }

    /** Strip chip: thumbnail + "Paste photo", tap pastes the copy. */
    private fun pastePhotoChip(uriString: String): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(palette.specialKeyBackground, 18)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(toolbarStripHeightDp() - 10)
            ).apply { setMargins(dp(3), dp(5), dp(3), dp(5)) }
            setPadding(dp(4), dp(3), dp(12), dp(3))
            addView(android.widget.ImageView(this@LinkaKeyboardService).apply {
                val thumb = clipboardThumb(uriString, dp(28))
                if (thumb != null) setImageBitmap(thumb)
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                background = rounded(palette.keyBackground, 8)
                clipToOutline = true
                layoutParams = LinearLayout.LayoutParams(
                    dp(28), dp(toolbarStripHeightDp() - 16))
            })
            addView(TextView(this@LinkaKeyboardService).apply {
                text = "Paste photo"
                textSize = 13.5f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(palette.keyText)
                setPadding(dp(8), 0, 0, 0)
            })
            // Dismiss: tools come back without pasting.
            addView(IconView(this@LinkaKeyboardService, Icon.CLOSE,
                palette.mutedText, 16f).apply {
                contentDescription = "Dismiss paste photo"
                layoutParams = LinearLayout.LayoutParams(
                    dp(28), dp(toolbarStripHeightDp() - 16))
                setOnClickListener {
                    feedback()
                    consumedPasteImageUri = uriString
                    consumedPasteImageAt = System.currentTimeMillis()
                    quickPasteImageUri = null
                    updateSuggestions()
                }
            })
            attachPressEffect(this)
            setOnClickListener {
                feedback()
                if (insertClipboardImage(uriString)) {
                    consumedPasteImageUri = uriString
                    consumedPasteImageAt = System.currentTimeMillis()
                    quickPasteImageUri = null
                    updateSuggestionsSoon()
                }
            }
        }

    /**
     * Pastes a copied photo into the editor via commitContent.
     * Returns true when the editor accepted it. Editors that do not
     * accept rich content get the photo on the system clipboard
     * instead, so a long-press Paste still works there.
     */
    private fun insertClipboardImage(uriString: String): Boolean {
        val ic = currentInputConnection ?: return false
        // Old history entries hold foreign URIs; copy in first so the
        // editor receives a URI we can actually grant read access to.
        val uri = ClipboardImages.copyIn(this, Uri.parse(uriString))
            ?: Uri.parse(uriString)
        val mime = try { contentResolver.getType(uri) } catch (e: Exception) { null }
            ?: "image/jpeg"
        val mimeTypes = currentInputEditorInfo?.contentMimeTypes ?: emptyArray()
        val supported = mimeTypes.any {
            it == "*/*" || it == "image/*" || it.equals(mime, ignoreCase = true)
        }
        if (supported) {
            try {
                currentInputEditorInfo?.packageName?.let { pkg ->
                    grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            } catch (e: Exception) { /* flag below still grants */ }
            val content = InputContentInfo(
                uri, ClipDescription("Photo", arrayOf(mime)), null)
            val flags = if (Build.VERSION.SDK_INT >= 25)
                android.view.inputmethod.InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION
                else 0
            if (ic.commitContent(content, flags, null)) {
                if (panel != Panel.KEYBOARD) showPanel(Panel.KEYBOARD)
                return true
            }
        }
        // Fallback: put the photo itself on the system clipboard.
        return try {
            getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
                ClipData.newUri(contentResolver, "Photo", uri))
            Toast.makeText(this,
                "Photo copied — long-press the field and tap Paste",
                Toast.LENGTH_LONG).show()
            if (panel != Panel.KEYBOARD) showPanel(Panel.KEYBOARD)
            true
        } catch (e: Exception) {
            Toast.makeText(this, "Could not paste photo", Toast.LENGTH_SHORT).show()
            false
        }
    }

    // ------------------------------------------------------------- saved text
    private fun buildSavedPanel(): View {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(panelHeader("Saved text", Icon.BOOKMARK, Icon.PLUS,
            "Add latest clipboard text") {
            captureClipboard(immediate = true)
            clipboardStore.all().firstOrNull()?.let { savedStore.add(it.text) }
            showPanel(Panel.SAVED)
        })
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val entries = savedStore.all()
        if (entries.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "Reusable replies, address, links. Save from clipboard " +
                    "with the bookmark button, or add in Settings. Tap to insert."
                textSize = 14f
                setTextColor(palette.mutedText)
                setPadding(dp(12), dp(PanelMetrics.LIST_EMPTY_PAD_V_DP), dp(12), dp(PanelMetrics.LIST_EMPTY_PAD_V_DP))
            })
        }
        for (entry in entries) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(palette.keyBackground,
                    PanelMetrics.LIST_ROW_RADIUS_DP, palette.outline)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(dp(PanelMetrics.LIST_ROW_MARGIN_H_DP),
                    dp(PanelMetrics.LIST_ROW_MARGIN_V_DP),
                    dp(PanelMetrics.LIST_ROW_MARGIN_H_DP),
                    dp(PanelMetrics.LIST_ROW_MARGIN_V_DP)) }
                setPadding(dp(PanelMetrics.LIST_ROW_PAD_L_DP),
                    dp(PanelMetrics.LIST_ROW_PAD_V_DP),
                    dp(PanelMetrics.LIST_ROW_PAD_R_DP),
                    dp(PanelMetrics.LIST_ROW_PAD_V_DP))
            }
            row.addView(TextView(this).apply {
                text = entry.text
                contentDescription = "Text entry. Tap to insert or paste."
                textSize = PanelMetrics.LIST_TEXT_SP
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(palette.keyText)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                attachPressEffect(this)
                setOnClickListener {
                    feedback()
                    insertWithUndo(entry.text)
                    showPanel(Panel.KEYBOARD)
                }
            })
            row.addView(iconButton(
                Icon.PUSH_PIN, if (entry.pinned) "Unpin" else "Pin",
                if (entry.pinned) palette.accent else palette.mutedText,
                PanelMetrics.LIST_ROW_BUTTON_DP
            ) {
                savedStore.togglePin(entry.text)
                showPanel(Panel.SAVED)
            })
            row.addView(iconButton(Icon.CLOSE, "Delete",
                sizeDp = PanelMetrics.LIST_ROW_BUTTON_DP) {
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


    // ------------------------------------------------------------ notepad
    /**
     * Applies Myanmar character-order rules to the text before the
     * current selection, preserving the text after it and advancing
     * the editor cursor to the end of the inserted character.
     */
    private fun appendNoteCaptureChar(output: String) {
        if (output.isEmpty()) return
        val start = notePreview?.selectionStart?.takeIf { it >= 0 }
            ?: noteDraft.length
        val end = notePreview?.selectionEnd?.takeIf { it >= 0 } ?: start
        val from = minOf(start, end).coerceIn(0, noteDraft.length)
        val to = maxOf(start, end).coerceIn(from, noteDraft.length)
        val prefix = noteDraft.substring(0, from)
        val suffix = noteDraft.substring(to)
        val transformedPrefix = appendCaptureChar(prefix, output)
        val allowedPrefixLength =
            (NotepadLogic.MAX_LENGTH - suffix.length).coerceAtLeast(0)
        val nextPrefix = transformedPrefix.take(allowedPrefixLength)
        noteDraft = nextPrefix + suffix
        noteCursorPosition = nextPrefix.length
        onCaptureChanged()
    }

    private fun appendNoteDraft(value: String) {
        if (value.isEmpty()) return
        val remaining = NotepadLogic.MAX_LENGTH - noteDraft.length
        if (remaining <= 0) return
        val editor = notePreview
        val start = editor?.selectionStart?.takeIf { it >= 0 } ?: noteDraft.length
        val end = editor?.selectionEnd?.takeIf { it >= 0 } ?: start
        val insertAt = minOf(start, end).coerceIn(0, noteDraft.length)
        val replaceEnd = maxOf(start, end).coerceIn(insertAt, noteDraft.length)
        val accepted = value.take(remaining)
        noteDraft = noteDraft.substring(0, insertAt) + accepted +
            noteDraft.substring(replaceEnd)
        noteCursorPosition = insertAt + accepted.length
        onCaptureChanged()
    }

    /** Saves the editor draft (blank drafts store nothing) and exits capture. */
    private fun saveNoteDraft() {
        if (noteDraft.isNotBlank()) noteStore.upsert(noteEditingId, noteDraft)
        noteCapture = false
        noteDraft = ""
        noteEditingId = null
        noteCursorPosition = null
        notePreview = null
    }

    private fun openNoteEditor(note: Note?) {
        noteEditingId = note?.id
        noteDraft = note?.text ?: ""
        noteCursorPosition = noteDraft.length
        noteCapture = true

        refreshToolbar()
        showPanel(Panel.NOTEPAD)
    }

    /**
     * Mini notepad : notes written inside the keyboard, kept
     * on-device across apps. List: tap inserts, pencil edits, copy
     * and delete on the row. Editor captures typing over the keys
     * (same mechanism as Translate); Save/Back/✕ keep the draft,
     * Insert also drops it into the current field.
     */
    private fun buildNotepadPanel(): View {
        if (noteCapture) return buildNoteEditor()
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(panelHeader("Notepad", Icon.NOTE, Icon.PLUS,
            "New note") { openNoteEditor(null) })
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val notes = noteStore.all()
        if (notes.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "Notes you write here stay on this phone and are " +
                    "available in every app. Tap + to write one; tap a " +
                    "note to insert it."
                textSize = 14f
                setTextColor(palette.mutedText)
                setPadding(dp(12), dp(PanelMetrics.LIST_EMPTY_PAD_V_DP),
                    dp(12), dp(PanelMetrics.LIST_EMPTY_PAD_V_DP))
            })
        }
        for (note in notes) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(palette.keyBackground,
                    PanelMetrics.LIST_ROW_RADIUS_DP, palette.outline)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(dp(PanelMetrics.LIST_ROW_MARGIN_H_DP),
                    dp(PanelMetrics.LIST_ROW_MARGIN_V_DP),
                    dp(PanelMetrics.LIST_ROW_MARGIN_H_DP),
                    dp(PanelMetrics.LIST_ROW_MARGIN_V_DP)) }
                setPadding(dp(PanelMetrics.LIST_ROW_PAD_L_DP),
                    dp(PanelMetrics.LIST_ROW_PAD_V_DP),
                    dp(PanelMetrics.LIST_ROW_PAD_R_DP),
                    dp(PanelMetrics.LIST_ROW_PAD_V_DP))
            }
            row.addView(TextView(this).apply {
                text = note.text
                contentDescription = "Note. Tap to insert."
                textSize = PanelMetrics.LIST_TEXT_SP
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(palette.keyText)
                layoutParams = LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                attachPressEffect(this)
                setOnClickListener {
                    feedback()
                    insertWithUndo(note.text)
                    showPanel(Panel.KEYBOARD)
                }
            })
            row.addView(iconButton(Icon.EDIT, "Edit note",
                sizeDp = PanelMetrics.LIST_ROW_BUTTON_DP) {
                openNoteEditor(note)
            })
            row.addView(iconButton(Icon.COPY, "Copy note",
                sizeDp = PanelMetrics.LIST_ROW_BUTTON_DP) {
                getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText("note", note.text))
                Toast.makeText(this@LinkaKeyboardService,
                    "Note copied", Toast.LENGTH_SHORT).show()
            })
            row.addView(iconButton(Icon.TRASH, "Delete note",
                sizeDp = PanelMetrics.LIST_ROW_BUTTON_DP) {
                noteStore.remove(note.id)
                showPanel(Panel.NOTEPAD)
            })
            list.addView(row)
        }
        container.addView(ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(list)
        })
        return container
    }

    private fun buildNoteEditor(): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        container.addView(panelHeader(
            if (noteEditingId == null) "New note" else "Edit note",
            Icon.NOTE, null, "") {})
        val editor = EditText(this).apply {
            setText(noteDraft)
            hint = "Type your note…"
            textSize = 15f
            setLineSpacing(0f, 1.15f)
            setTextColor(palette.keyText)
            setHintTextColor(palette.mutedText)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            isSingleLine = false
            isFocusable = true
            isFocusableInTouchMode = true
            isCursorVisible = true
            if (Build.VERSION.SDK_INT >= 21) showSoftInputOnFocus = false
            background = null
            val initialCursor = (noteCursorPosition
                ?: notePreview?.selectionStart?.takeIf { it >= 0 }
                ?: noteDraft.length).coerceIn(0, noteDraft.length)
            setSelection(initialCursor)
        }
        attachTapCursor(editor) { offset -> noteCursorPosition = offset }
        notePreview = editor
        container.addView(ScrollView(this).apply {
            background = rounded(palette.keyBackground, 13, palette.outline)
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ).apply { setMargins(dp(8), dp(2), dp(8), dp(6)) }
            addView(editor, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT))
        })
        editor.post {
            if (noteCapture && notePreview === editor) {
                editor.requestFocus()
                val cursor = (noteCursorPosition
                    ?: editor.selectionStart.takeIf { it >= 0 }
                    ?: editor.text?.length ?: 0)
                    .coerceIn(0, editor.text?.length ?: 0)
                editor.setSelection(cursor)
            }
        }
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(dp(8), 0, dp(8), dp(6))
        }
        actions.addView(smallButton("Cancel") {
            noteCapture = false
            noteDraft = ""
            noteEditingId = null
            noteCursorPosition = null
            notePreview = null
            refreshToolbar()
            showPanel(Panel.NOTEPAD)
        })
        actions.addView(smallButton("Copy") {
            if (noteDraft.isNotBlank()) {
                getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText("note", noteDraft))
                Toast.makeText(this@LinkaKeyboardService,
                    "Note copied", Toast.LENGTH_SHORT).show()
            }
        })
        actions.addView(smallButton("Save") {
            saveNoteDraft()
            refreshToolbar()
            showPanel(Panel.NOTEPAD)
        })
        actions.addView(smallButton("Insert") {
            val text = noteDraft.trim()
            saveNoteDraft()
            refreshToolbar()
            if (text.isNotEmpty()) insertWithUndo(text)
            showPanel(Panel.KEYBOARD)
        })
        container.addView(actions)
        container.addView(
            if (panelKeysCollapsed) buildShowKeyboardBar()
            else buildKeyboard())
        return container
    }

    // ------------------------------------------------------------ text editing
    private fun buildEditPanel(): View {
        // Gboard-style text editing: big D-pad cross on the left
        // (up / left / Select / right / down) with jump-to-start/end
        // under it, and the action stack on the right (Select all /
        // Cut / Copy / Paste / Backspace). A slim bottom row keeps the
        // extra Linka actions (undo/redo/word/page) Gboard lacks.
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT)
            setPadding(dp(8), 0, dp(8), dp(8))
        }
        container.addView(panelHeader("Text editing", Icon.EDIT, null, "") {})

        fun editButton(
            icon: Icon, weight: Float = 1f,
            primary: Boolean = false, active: Boolean = false,
            repeat: Boolean = false, description: String,
            action: () -> Unit
        ): View = IconView(
            this, icon, when {
                primary -> palette.onAccent
                active -> palette.onAccentContainer
                else -> palette.keyText
            }, PanelMetrics.EDIT_ICON_DP
        ).apply {
            contentDescription = description
            background = keyBackground(when {
                primary -> palette.accent
                active -> palette.accentContainer
                else -> palette.keyBackground
            }, 14)
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, weight)
                .apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }
            if (repeat) {
                // Hold to repeat (D-pad arrows / Backspace): act on
                // touch-down, then repeat until release.
                val handler = android.os.Handler(android.os.Looper.getMainLooper())
                lateinit var tick: Runnable
                tick = Runnable { action(); handler.postDelayed(tick, 55) }
                setOnTouchListener { v, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            pressEffect(v); feedback(); action()
                            handler.postDelayed(tick, 380); true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            handler.removeCallbacks(tick); true
                        }
                        else -> true
                    }
                }
            } else {
                attachPressEffect(this)
                setOnClickListener { feedback(); action() }
            }
        }

        // Right-stack action: icon + label, like Gboard's side buttons.
        fun actionButton(
            icon: Icon, label: String, weight: Float = 1f,
            primary: Boolean = false, repeat: Boolean = false,
            action: () -> Unit
        ): View {
            val fg = if (primary) palette.onAccent else palette.keyText
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                contentDescription = label
                background = keyBackground(
                    if (primary) palette.accent else palette.keyBackground, 14)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, weight)
                    .apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }
            }
            row.addView(IconView(this, icon, fg,
                PanelMetrics.PANEL_ICON_DP).apply {
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            })
            row.addView(TextView(this).apply {
                text = label
                textSize = 14f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(fg)
            })
            if (repeat) {
                val handler = android.os.Handler(android.os.Looper.getMainLooper())
                lateinit var tick: Runnable
                tick = Runnable { action(); handler.postDelayed(tick, 55) }
                row.setOnTouchListener { v, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            pressEffect(v); feedback(); action()
                            handler.postDelayed(tick, 380); true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            handler.removeCallbacks(tick); true
                        }
                        else -> true
                    }
                }
            } else {
                attachPressEffect(row)
                row.setOnClickListener { feedback(); action() }
            }
            return row
        }

        fun editRow(weight: Float, vararg buttons: View): View =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, weight)
                buttons.forEach { addView(it) }
            }

        fun spacer(weight: Float = 1f): View = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, weight)
        }

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 4f)
        }

        // Left: D-pad cross around the central Select toggle.
        val dpad = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 3f)
        }
        dpad.addView(editRow(1f,
            spacer(),
            editButton(Icon.CHEVRON_UP, repeat = true,
                description = "Cursor up") { moveCursorVertical(-1) },
            spacer()
        ))
        dpad.addView(editRow(1f,
            editButton(Icon.CHEVRON_LEFT, repeat = true,
                description = "Cursor left") { moveCursor(-1) },
            TextView(this).apply {
                // Gboard's centre "Select" pill (text, like Gboard).
                text = "Select"
                textSize = 14f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                contentDescription = "Toggle text selection"
                setTextColor(
                    if (selecting) palette.onAccent else palette.keyText)
                background = keyBackground(
                    if (selecting) palette.accent else palette.accentContainer, 14)
                layoutParams = LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                    .apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }
                attachPressEffect(this)
                setOnClickListener {
                    feedback()
                    selecting = !selecting
                    showPanel(Panel.EDIT)
                }
            },
            editButton(Icon.CHEVRON_RIGHT, repeat = true,
                description = "Cursor right") { moveCursor(1) }
        ))
        dpad.addView(editRow(1f,
            spacer(),
            editButton(Icon.CHEVRON_DOWN, repeat = true,
                description = "Cursor down") { moveCursorVertical(1) },
            spacer()
        ))
        // Jump to start / end of text, under the D-pad like Gboard.
        dpad.addView(editRow(0.85f,
            editButton(Icon.CHEVRONS_LEFT,
                description = "Jump to start of text") { jumpToTextEdge(false) },
            editButton(Icon.CHEVRONS_RIGHT,
                description = "Jump to end of text") { jumpToTextEdge(true) }
        ))
        body.addView(dpad)

        // Right: Gboard action stack.
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 2f)
        }
        actions.addView(actionButton(Icon.SELECT_ALL, "Select all") {
            currentInputConnection
                ?.performContextMenuAction(android.R.id.selectAll)
        })
        actions.addView(actionButton(Icon.CUT, "Cut") {
            val selected = currentInputConnection
                ?.getSelectedText(0)?.toString().orEmpty()
            val anchors = editAnchors(0, selected.isNotEmpty())
            currentInputConnection
                ?.performContextMenuAction(android.R.id.cut)
            selecting = false
            if (selected.isNotEmpty()) {
                recordEdit(selected, "", anchors)
            }
        })
        actions.addView(actionButton(Icon.COPY, "Copy") {
            currentInputConnection
                ?.performContextMenuAction(android.R.id.copy)
        })
        actions.addView(actionButton(Icon.PASTE, "Paste", primary = true) {
            val selected = currentInputConnection
                ?.getSelectedText(0)?.toString().orEmpty()
            val anchors = editAnchors(0, selected.isNotEmpty())
            val pasted = clipboardText()
            currentInputConnection
                ?.performContextMenuAction(android.R.id.paste)
            selecting = false
            if (pasted != null) recordEdit(selected, pasted, anchors)
        })
        actions.addView(actionButton(Icon.BACKSPACE, "Delete",
            weight = 1.15f, repeat = true) { deleteOne() })
        body.addView(actions)
        container.addView(body)

        // Slim extra row: Undo/Redo first (own history stack,
        // Ctrl+Z/Y fallback), then Linka's extra actions.
        container.addView(editRow(0.62f,
            editButton(Icon.UNDO, weight = 1.4f, description = "Undo") {
                performUndo()
            },
            editButton(Icon.REDO, weight = 1.4f, description = "Redo") {
                performRedo()
            },
            editButton(Icon.WORD, description = "Select current word") {
                selectCurrentWord()
            },
            editButton(Icon.HOME, description = "Line start") {
                sendKey(KeyEvent.KEYCODE_MOVE_HOME)
            },
            editButton(Icon.END, description = "Line end") {
                sendKey(KeyEvent.KEYCODE_MOVE_END)
            },
            editButton(Icon.PAGE_UP, description = "Page up") {
                sendKey(KeyEvent.KEYCODE_PAGE_UP)
            },
            editButton(Icon.PAGE_DOWN, description = "Page down") {
                sendKey(KeyEvent.KEYCODE_PAGE_DOWN)
            }
        ))
        return container
    }

    private fun jumpToTextEdge(end: Boolean) {
        val ic = currentInputConnection ?: return
        val code = if (end) KeyEvent.KEYCODE_MOVE_END
            else KeyEvent.KEYCODE_MOVE_HOME
        var meta = KeyEvent.META_CTRL_ON
        if (selecting) meta = meta or KeyEvent.META_SHIFT_ON
        ic.sendKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, 0, meta))
        ic.sendKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_UP, code, 0, meta))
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

    private fun sendKey(code: Int) {
        val ic = currentInputConnection ?: return
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    private fun selectCurrentWord() {
        val ic = currentInputConnection ?: return
        // Word characters include combining marks so Myanmar syllables
        // (consonant + vowel signs / virama stacks) stay one word, and
        // punctuation/space act as boundaries instead of being selected.
        fun isWordChar(ch: Char): Boolean {
            if (ch.isLetterOrDigit() || ch == '_' || ch == '\u200D' || ch == '\u200C') {
                return true
            }
            return when (Character.getType(ch).toByte()) {
                Character.NON_SPACING_MARK,
                Character.COMBINING_SPACING_MARK,
                Character.ENCLOSING_MARK -> true
                else -> false
            }
        }
        // Preferred path: read the field text + absolute cursor position
        // and set the selection directly. The old approach sent synthetic
        // Shift+DPAD key events, which many apps ignore for selection, so
        // the button appeared to do nothing.
        val extracted = try {
            ic.getExtractedText(ExtractedTextRequest(), 0)
        } catch (e: Exception) {
            null
        }
        val full = extracted?.text?.toString()
        if (extracted != null && !full.isNullOrEmpty()) {
            // selectionStart/End are relative to the extracted text;
            // startOffset is where that text begins in the field.
            var cursor = extracted.selectionEnd
                .coerceIn(0, full.length)
            // Cursor on a boundary (space/punctuation or end of a word):
            // prefer the word before it, else the word after it.
            if (cursor >= full.length || !isWordChar(full[cursor])) {
                if (cursor > 0 && isWordChar(full[cursor - 1])) cursor--
            }
            if (cursor < full.length && isWordChar(full[cursor])) {
                var start = cursor
                while (start > 0 && isWordChar(full[start - 1])) start--
                var end = cursor
                while (end < full.length && isWordChar(full[end])) end++
                if (end > start) {
                    ic.beginBatchEdit()
                    try {
                        // A composing region would override the new
                        // selection in many editors; commit it first.
                        ic.finishComposingText()
                        ic.setSelection(
                            extracted.startOffset + start,
                            extracted.startOffset + end)
                    } finally {
                        ic.endBatchEdit()
                    }
                    selecting = false
                    return
                }
            }
            return
        }
        // Fallback for editors that return no extracted text: walk with
        // Shift+DPAD as before, batched, restoring the Select toggle.
        val before = ic.getTextBeforeCursor(256, 0)?.toString() ?: return
        val after = ic.getTextAfterCursor(256, 0)?.toString() ?: ""
        var start = before.length
        while (start > 0 && isWordChar(before[start - 1])) start--
        var end = 0
        while (end < after.length && isWordChar(after[end])) end++
        if (before.length - start + end == 0) return
        val wasSelecting = selecting
        ic.beginBatchEdit()
        try {
            ic.finishComposingText()
            selecting = false
            repeat(before.length - start) { moveCursor(-1) }
            selecting = true
            repeat((before.length - start) + end) { moveCursor(1) }
        } finally {
            selecting = wasSelecting
            ic.endBatchEdit()
        }
    }

    private fun sendCtrlKey(code: Int) {
        val ic = currentInputConnection ?: return
        val meta = KeyEvent.META_CTRL_ON
        ic.sendKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, 0, meta))
        ic.sendKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_UP, code, 0, meta))
    }

    // ------------------------------------------------------------------ emoji
    /**
     * Emoji panel, Gboard-style (v1.36): a search field sits on top of
     * the panel at all times. Tapping it does NOT leave the panel —
     * the keyboard slides in under the results and typing filters the
     * grid live (debounced, capped). Clear (✕) empties the query,
     * ‹ / Done / Back leave search; recent searches and popular terms
     * are one-tap chips. The old 🔍 tab + capture screen are gone.
     */
    private fun buildEmojiPanel(): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        if (gifSearchMode) {
            container.addView(buildPanelDragHandle(searchResults = true))
            container.addView(buildEmojiSearchHeader(forGif = true))
            container.addView(buildGifSearchChipsRow())
            container.addView(buildGifContent(searchMode = true))
            container.addView(
                if (searchKeysCollapsed) buildShowKeyboardBar()
                else buildKeyboard())
            return container
        }
        if (emojiSearchMode) {
            container.addView(buildPanelDragHandle(searchResults = true))
            container.addView(buildEmojiSearchHeader())
            container.addView(buildEmojiChipsRow())
            val results = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }
            emojiResultsBox = results
            container.addView(ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                addView(results)
            })
            fillEmojiResults(results)
            container.addView(
                if (searchKeysCollapsed) buildShowKeyboardBar()
                else buildKeyboard())
            return container
        }
        container.addView(buildPanelDragHandle())
        // Mix tab has its own header (no emoji search field).
        if (emojiCategory != -6) {
            container.addView(buildEmojiSearchHeader(forGif = emojiCategory == -4 || emojiCategory == -5))
        }
        // A kept query (after Done/Enter) shows its results full-panel
        // until cleared or a category tab is tapped.
        if (emojiQuery.isNotBlank() && emojiCategory >= 0) {
            container.addView(buildEmojiChipsRow())
            val results = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }
            emojiResultsBox = results
            container.addView(ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                addView(results)
            })
            fillEmojiResults(results)
            return container
        }
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        // GIF, recent GIFs, recent emoji, kaomoji and special tabs before categories.
        for ((index, icon) in listOf(
            -4 to "GIF", -6 to "MIX", -5 to "HISTORY", -1 to "🕐", -2 to "(^^)", -3 to "★"
        )) {
            val tab = if (index == -5) {
                IconView(this, Icon.HISTORY, palette.keyText, PanelMetrics.PANEL_ICON_DP)
            } else {
                TextView(this).apply {
                    text = emojiDisplayText(icon)
                    setTextColor(palette.keyText)
                    if (index == -1) emojiTypeface()?.let { typeface = it }
                    textSize = if (index == -4 || index == -6) 14f else if (index == -2) 13f else if (index == -3) 22f else 20f
                    gravity = Gravity.CENTER
                }
            }
            tab.contentDescription = when (index) {
                -4 -> "GIFs"
                -6 -> "Emoji Mix"
                -5 -> "Recent GIFs"
                -1 -> "Recent emoji"
                -2 -> "Kaomoji"
                -3 -> "Special characters"
                else -> "Emoji tools"
            }
            tab.layoutParams = LinearLayout.LayoutParams(
                dp(PanelMetrics.EMOJI_TAB_W_DP), dp(PanelMetrics.EMOJI_TAB_H_DP))
            tab.background = rounded(
                if (index == emojiCategory) palette.accentContainer
                else palette.background,
                PanelMetrics.ICON_BG_RADIUS_DP)
            attachPressEffect(tab)
            tab.setOnClickListener {
                feedback()
                emojiCategory = index
                showPanel(Panel.EMOJI)
            }
            tabs.addView(tab)
        }
        EmojiData.categories.forEachIndexed { index, (icon, _) ->
            tabs.addView(TextView(this).apply {
                text = emojiDisplayText(icon)
                contentDescription = EmojiData.categories[index].first
                emojiTypeface()?.let { typeface = it }
                textSize = 20f
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    dp(PanelMetrics.EMOJI_TAB_W_DP),
                    dp(PanelMetrics.EMOJI_TAB_H_DP))
                background = rounded(
                    if (index == emojiCategory) palette.accentContainer
                    else palette.background, 12
                )
                attachPressEffect(this)
                setOnClickListener {
                    feedback()
                    emojiCategory = index
                    showPanel(Panel.EMOJI)
                }
            })
        }
        // Backspace + close stay fixed at the right edge, always visible:
        // inside the scrolling tab row they were pushed off-screen.
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tabRow.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                0, dp(PanelMetrics.EMOJI_TAB_H_DP), 1f)
            addView(tabs)
        })
        tabRow.addView(iconButton(Icon.BACKSPACE, "Backspace") { deleteOne() })
        tabRow.addView(iconButton(Icon.CLOSE, "Back to keyboard") {
            showPanel(Panel.KEYBOARD)
        })
        container.addView(tabRow)
        if (emojiCategory == -4) {
            container.addView(buildGifSearchChipsRow())
            container.addView(buildGifContent(searchMode = true))
            return container
        }
        if (emojiCategory == -5) {
            container.addView(buildRecentGifContent())
            return container
        }
        if (emojiCategory == -6) {
            container.addView(buildEmojiMixContent())
            return container
        }

        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val emojis = when (emojiCategory) {
            -1 -> emojiRecents.all()
            -2 -> KaomojiData.items
            -3 -> EmojiData.SpecialData.items
            else -> EmojiData.categories[emojiCategory].second
        }
        if (emojiCategory == -1 && emojis.isEmpty()) {
            container.addView(gifStatus("No recently used emoji yet. Tap any emoji to add it here."))
            return container
        }
        val cols = if (emojiCategory == -2) 3 else 8
        var i = 0
        while (i < emojis.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (j in 0 until cols) {
                val emoji = emojis.getOrNull(i + j)
                row.addView(emojiCell(emoji, emojiCategory))
            }
            grid.addView(row)
            i += cols
        }
        container.addView(ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            addView(grid)
        })
        return container
    }

    /** One emoji grid cell (category -2 kaomoji / -3 special differ). */
    private fun emojiCell(emoji: String?, category: Int): TextView =
        TextView(this).apply {
            text = when {
                emoji == null -> ""
                category == -2 || category == -3 -> emoji
                else -> emojiDisplayText(emoji)
            }
            contentDescription = emoji?.let {
                "Emoji $it. Tap to insert; long-press for variants."
            }
            setTextColor(palette.keyText)
            // Special characters are text glyphs: normal font, not the
            // color emoji font, so they stay crisp.
            if (category != -2 && category != -3) {
                emojiTypeface()?.let { typeface = it }
            }
            val emojiScale = prefs.emojiSizePercent / 100f
            textSize = when (category) {
                -2 -> PanelMetrics.EMOJI_KAOMOJI_SP * emojiScale
                -3 -> PanelMetrics.EMOJI_SPECIAL_SP * emojiScale
                else -> PanelMetrics.EMOJI_GLYPH_SP * emojiScale
            }
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                0, dp(PanelMetrics.emojiCellDp(prefs.emojiSizePercent)), 1f)
            if (emoji != null) {
                attachPressEffect(this)
                setOnClickListener {
                    feedback()
                    // Insert into the host app even while searching:
                    // capture routing must not swallow the emoji.
                    val wasCapture = emojiSearchCapture
                    emojiSearchCapture = false
                    // Learn (v2.62): search query -> emoji, else the
                    // word before the cursor -> emoji.
                    if (emojiSearchMode && emojiQuery.isNotBlank()) {
                        learnEmoji(emojiQuery.trim(), emptyList(), emoji)
                    } else {
                        val before = currentInputConnection
                            ?.getTextBeforeCursor(64, 0)?.toString()
                            .orEmpty()
                        val words = SmartSuggestionLogic
                            .previousWords(before, "", 3)
                        if (words.isNotEmpty())
                            learnEmoji(words.last(),
                                words.dropLast(1), emoji)
                    }
                    commit(emoji)
                    emojiSearchCapture = wasCapture
                    if (category != -2) emojiRecents.add(emoji)
                    if (emojiSearchMode) prefs.rememberEmojiSearch(emojiQuery)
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
        }

    /** Slim bar replacing the keys while search keys are collapsed. */
    private fun buildShowKeyboardBar(): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            contentDescription = "Show keyboard"
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48))
            addView(IconView(
                this@LinkaKeyboardService, Icon.KEYBOARD,
                palette.keyText, PanelMetrics.PANEL_ICON_DP).apply {
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            })
            addView(TextView(this@LinkaKeyboardService).apply {
                text = "Show keyboard"
                textSize = 14f
                setTextColor(palette.keyText)
            })
            attachPressEffect(this)
            setOnClickListener { feedback(); expandSearchKeys() }
        }

    /** Search field row on top of the emoji panel (always visible). */
    private fun buildEmojiSearchHeader(forGif: Boolean = false): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(PanelMetrics.EMOJI_SEARCH_HEADER_DP))
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }
        if (emojiSearchMode || (forGif && gifSearchMode)) {
            row.addView(IconView(
                this, Icon.CHEVRON_LEFT, palette.keyText,
                PanelMetrics.PANEL_ICON_DP
            ).apply {
                contentDescription = if (forGif) "Back to GIFs" else "Back to emoji"
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(42))
                attachPressEffect(this)
                setOnClickListener { feedback(); if (forGif) exitGifSearch() else exitEmojiSearch() }
            })
        }
        val searching = if (forGif) gifSearchMode else emojiSearchMode
        val field = EditText(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            textSize = 14.5f
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            showSoftInputOnFocus = false
            isFocusable = searching
            isFocusableInTouchMode = searching
            isCursorVisible = searching
            setText(if (forGif) gifQuery else emojiQuery)
            val (selFrom, selTo) = searchSelection(
                if (forGif) SearchField.GIF else SearchField.EMOJI)
            setSelection(selFrom, selTo)
            background = rounded(palette.keyBackground, 21, palette.outline)
            setPadding(dp(14), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(
                0, dp(PanelMetrics.EMOJI_SEARCH_FIELD_DP), 1f)
            setOnClickListener {
                feedback()
                if (forGif) { if (!gifSearchMode) enterGifSearch() }
                else if (!emojiSearchMode) enterEmojiSearch()
            }
        }
        attachTapCursor(field) { offset ->
            if (forGif && gifSearchMode)
                setSearchEdit(SearchField.GIF,
                    CaptureCursorLogic.Edit(gifQuery, offset, offset))
            if (!forGif && emojiSearchMode)
                setSearchEdit(SearchField.EMOJI,
                    CaptureCursorLogic.Edit(emojiQuery, offset, offset))
            // Tapping the field brings collapsed keys back, cursor
            // already saved above so the rebuild keeps it (v2.15).
            if (searchKeysCollapsed) expandSearchKeys()
        }
        emojiSearchField = field
        row.addView(field)
        if (searching) {
            field.requestFocus()
        }
        // Clear button: only meaningful with a query; kept in the tree
        // (invisible when empty) so the field width never jumps.
        row.addView(IconView(
            this, Icon.CLOSE, palette.mutedText,
                PanelMetrics.PANEL_ICON_DP
        ).apply {
            contentDescription = "Clear search"
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(42))
            visibility = if ((if (forGif) gifQuery else emojiQuery).isEmpty()) View.INVISIBLE else View.VISIBLE
            attachPressEffect(this)
            setOnClickListener {
                feedback()
                if (forGif) { setSearchQuery(SearchField.GIF, ""); gifLoadedFor = null; updateGifSearchField(); handler.removeCallbacks(gifSearchDebounce); showPanel(Panel.EMOJI) }
                else { setSearchQuery(SearchField.EMOJI, ""); updateEmojiSearchField(); refreshEmojiResults(); refreshEmojiChips(); if (!emojiSearchMode) showPanel(Panel.EMOJI) }
            }
        }.also { it.tag = "emoji_clear" })
        if (forGif) updateGifSearchField() else updateEmojiSearchField()
        return row
    }

    private fun updateGifSearchField() {
        emojiSearchField?.apply {
            if (text.toString() != gifQuery) {
                setText(gifQuery)
                val (from, to) = searchSelection(SearchField.GIF)
                setSelection(from, to)
            }
            hint = "Search GIFs"
            setHintTextColor(palette.mutedText)
            setTextColor(palette.keyText)
            isCursorVisible = gifSearchMode
            (parent as? ViewGroup)?.let { row -> for (i in 0 until row.childCount) { val child = row.getChildAt(i); if (child.tag == "emoji_clear") child.visibility = if (gifQuery.isEmpty()) View.INVISIBLE else View.VISIBLE } }
        }
    }

    private fun updateEmojiSearchField() {
        emojiSearchField?.apply {
            if (text.toString() != emojiQuery) {
                setText(emojiQuery)
                val (from, to) = searchSelection(SearchField.EMOJI)
                setSelection(from, to)
            }
            hint = "Search emoji"
            setHintTextColor(palette.mutedText)
            setTextColor(palette.keyText)
            isCursorVisible = emojiSearchMode
            // Clear ✕ sibling visibility follows the query.
            (parent as? ViewGroup)?.let { row ->
                for (i in 0 until row.childCount) {
                    val child = row.getChildAt(i)
                    if (child.tag == "emoji_clear") {
                        child.visibility =
                            if (emojiQuery.isEmpty()) View.INVISIBLE else View.VISIBLE
                    }
                }
            }
        }
    }

    private fun enterGifSearch() { searchKeysCollapsed = false; gifSearchMode = true; gifSearchCapture = true; emojiCategory = -4; setSearchQuery(SearchField.GIF, gifQuery); forceEnglishForSearch(); showPanel(Panel.EMOJI); updateSuggestionsSoon() }

    private fun exitGifSearch(keepQuery: Boolean = false) { searchKeysCollapsed = false; preservedEditorKey = null; gifSearchMode = false; gifSearchCapture = false; handler.removeCallbacks(gifSearchDebounce); restoreSplitLanguage(); if (!keepQuery) setSearchQuery(SearchField.GIF, ""); emojiCategory = -4; showPanel(Panel.EMOJI); updateSuggestionsSoon() }

    private fun enterEmojiSearch() {
        searchKeysCollapsed = false
        emojiSearchMode = true
        emojiSearchCapture = true
        setSearchQuery(SearchField.EMOJI, emojiQuery)
        forceEnglishForSearch()
        showPanel(Panel.EMOJI)
        updateSuggestionsSoon()
    }

    private fun exitEmojiSearch(keepQuery: Boolean = false) {
        searchKeysCollapsed = false
        preservedEditorKey = null
        emojiSearchMode = false
        emojiSearchCapture = false
        restoreSplitLanguage()
        if (!keepQuery) setSearchQuery(SearchField.EMOJI, "")
        handler.removeCallbacks(emojiSearchDebounce)
        showPanel(Panel.EMOJI)
        updateSuggestionsSoon()
    }

    private fun buildGifSearchChipsRow(): View {
        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, dp(2), 0)
        }
        for (term in SearchChips.gif) {
            val selected = (term == "trending" && gifQuery.isBlank()) ||
                (term != "trending" && gifQuery.equals(term, ignoreCase = true))
            val label = if (term == "trending") "Trending" else term.replaceFirstChar {
                if (it.isLowerCase()) it.titlecase() else it.toString()
            }
            chips.addView(TextView(this).apply {
                text = label
                textSize = 12.5f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(if (selected) palette.onAccent else palette.keyText)
                background = rounded(
                    if (selected) palette.accent else palette.specialKeyBackground,
                    16)
                gravity = Gravity.CENTER
                isSingleLine = true
                includeFontPadding = false
                setPadding(dp(11), 0, dp(11), 0)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(30)
                ).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }
                attachPressEffect(this)
                setOnClickListener {
                    feedback()
                    setSearchQuery(SearchField.GIF,
                        if (term == "trending") "" else term)
                    gifLoadedFor = null
                    updateGifSearchField()
                    handler.removeCallbacks(gifSearchDebounce)
                    showPanel(Panel.EMOJI)
                }
            })
        }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            setPadding(0, dp(1), 0, dp(1))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40)
            ).apply { bottomMargin = dp(4) }
            addView(chips)
        }
    }

    /** Recent searches first, then popular terms; tap = live search. */
    private fun buildEmojiChipsRow(): View {
        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        emojiChipsBox = chips
        fillEmojiChips(chips)
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(PanelMetrics.EMOJI_CHIPS_ROW_DP))
            addView(chips)
        }
    }

    private fun fillEmojiChips(chips: LinearLayout) {
        chips.removeAllViews()
        val recent = prefs.emojiRecentSearches
        for (term in (recent + SearchChips.emoji).distinct().take(34)) {
            chips.addView(chip(
                if (term in recent) "🕐 $term" else term) {
                setSearchQuery(SearchField.EMOJI, term)
                if (!emojiSearchMode) enterEmojiSearch() else {
                    updateEmojiSearchField()
                    refreshEmojiResults()
                }
            })
        }
    }

    private fun refreshEmojiChips() {
        emojiChipsBox?.let { fillEmojiChips(it) }
    }

    /** Debounced live filter: rebuild only the results grid. */
    private fun refreshEmojiResults() {
        val box = emojiResultsBox ?: return
        if (!emojiSearchMode && emojiQuery.isBlank()) return
        fillEmojiResults(box)
    }

    private fun fillEmojiResults(box: LinearLayout) {
        box.removeAllViews()
        val results = if (emojiQuery.isBlank()) emojiRecents.all()
            else EmojiSearch.search(emojiQuery, limit = 96)
        if (results.isEmpty()) {
            box.addView(gifStatus(
                if (emojiQuery.isBlank())
                    "Type a name — love, cat, fire, happy…"
                else "No emoji found for \"$emojiQuery\"."))
            return
        }
        var i = 0
        while (i < results.size) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            for (j in 0 until 8) {
                row.addView(emojiCell(results.getOrNull(i + j), -1))
            }
            box.addView(row)
            i += 8
        }
    }

    // ------------------------------------------------------------ emoji mix
    /**
     * Emoji Mix tab (v2.76), Gboard-style: pick one emoji, then a grid
     * of Emoji Kitchen mashup stickers for it (downloaded online from
     * Google's CDN); tap a mashup to insert it as a sticker image.
     * Tapping the chosen emoji in the header picks a different one.
     * v2.77 two-pick: the header + picks a second emoji (only partners
     * with a mashup are offered, so the pair always exists) and shows
     * that one mashup big; "All mixes" clears the second pick.
     */
    private fun buildEmojiMixContent(): View {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val index = mixIndex ?: try {
            assets.open("emoji/kitchen_index.txt").bufferedReader()
                .use { EmojiMixLogic.parse(it.readText()) }
                .also { mixIndex = it }
        } catch (e: Exception) {
            null
        }
        if (index == null) {
            content.addView(gifStatus("Emoji Mix is unavailable."))
            return content
        }
        val first = mixFirst
        val second = mixSecond
        // Header: [first] + [second / +] slots, or the pick prompt.
        // Tapping first restarts; tapping + (or second) picks/changes
        // the second emoji for two-pick mode (v2.77).
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        fun slot(cp: String?, desc: String, onTap: () -> Unit) =
            TextView(this).apply {
                text = if (cp != null) emojiDisplayText(
                    EmojiMixLogic.emojiString(cp)) else "＋"
                if (cp != null) emojiTypeface()?.let { typeface = it }
                textSize = if (cp != null) 28f else 22f
                setTextColor(palette.mutedText)
                gravity = Gravity.CENTER
                contentDescription = desc
                background = rounded(
                    if (cp != null) palette.accentContainer
                    else palette.keyBackground, 14)
                layoutParams = LinearLayout.LayoutParams(dp(52), dp(52))
                attachPressEffect(this)
                setOnClickListener { feedback(); onTap() }
            }
        if (first != null) {
            header.addView(slot(first, "Change first emoji") {
                mixFirst = null; mixSecond = null
                mixPickingSecond = false; showPanel(Panel.EMOJI)
            })
            header.addView(TextView(this).apply {
                text = "＋"
                textSize = 18f
                setTextColor(palette.mutedText)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(32), dp(52))
            })
            header.addView(slot(second,
                if (second == null) "Pick a second emoji"
                else "Change second emoji") {
                mixPickingSecond = true; showPanel(Panel.EMOJI)
            })
            if (second != null && !mixPickingSecond) {
                header.addView(TextView(this).apply {
                    text = "All mixes"
                    textSize = 13.5f
                    setTextColor(palette.accent)
                    gravity = Gravity.CENTER
                    contentDescription = "Clear second emoji, show all mixes"
                    background = rounded(palette.keyBackground, 14)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)
                    ).apply { setMargins(dp(8), 0, 0, 0) }
                    setPadding(dp(12), 0, dp(12), 0)
                    attachPressEffect(this)
                    setOnClickListener {
                        feedback(); mixSecond = null
                        showPanel(Panel.EMOJI)
                    }
                })
            }
        }
        header.addView(TextView(this).apply {
            text = when {
                first == null -> "Pick an emoji to mix"
                mixPickingSecond -> "Pick a second emoji"
                second != null -> "Tap the mix to send it"
                else -> "Tap a mix, or ＋ to pick two"
            }
            textSize = 13.5f
            setTextColor(palette.mutedText)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { setMargins(dp(8), 0, 0, 0) }
        })
        content.addView(header)

        // Picker grid: all supported emoji for the first pick; only
        // partners with a mashup for the second pick, so a picked
        // pair always has a result.
        if (first == null || mixPickingSecond) {
            val choices = if (first == null) index.emoji
                else index.partnersFor(first)
            val grid = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }
            var i = 0
            while (i < choices.size) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
                for (j in 0 until 8) {
                    val cp = choices.getOrNull(i + j)
                    row.addView(TextView(this).apply {
                        if (cp != null) {
                            text = emojiDisplayText(
                                EmojiMixLogic.emojiString(cp))
                            emojiTypeface()?.let { typeface = it }
                            contentDescription =
                                "Mix ${EmojiMixLogic.emojiString(cp)}"
                            if (cp == second) background = rounded(
                                palette.accentContainer, 12)
                            attachPressEffect(this)
                            setOnClickListener {
                                feedback()
                                if (first == null) {
                                    mixFirst = cp; mixSecond = null
                                } else {
                                    mixSecond = cp
                                    mixPickingSecond = false
                                }
                                mixShown = 0
                                showPanel(Panel.EMOJI)
                            }
                        }
                        textSize = PanelMetrics.EMOJI_GLYPH_SP *
                            (prefs.emojiSizePercent / 100f)
                        gravity = Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(
                            0, dp(PanelMetrics.emojiCellDp(
                                prefs.emojiSizePercent)), 1f)
                    })
                }
                grid.addView(row)
                i += 8
            }
            content.addView(ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                addView(grid)
            })
            return content
        }

        // Two-pick result: the one mashup for the picked pair, big.
        if (second != null) {
            val mix = index.mixFor(first, second)
            if (mix == null) {
                content.addView(gifStatus(
                    "No mix for this pair yet. Tap All mixes."))
                return content
            }
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            }
            box.addView(ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                background = rounded(palette.keyBackground, 16)
                contentDescription = "Emoji mix " +
                    EmojiMixLogic.emojiString(first) + " " +
                    EmojiMixLogic.emojiString(second) +
                    ". Tap to send as sticker."
                layoutParams = LinearLayout.LayoutParams(dp(168), dp(168))
                    .apply { setMargins(0, dp(10), 0, dp(6)) }
                loadMixPreview(this, mix.url)
                attachPressEffect(this)
                setOnClickListener { feedback(); insertEmojiMix(mix) }
            })
            box.addView(TextView(this).apply {
                text = "Tap to send as sticker"
                textSize = 13f
                setTextColor(palette.mutedText)
                gravity = Gravity.CENTER
            })
            content.addView(box)
            content.addView(TextView(this).apply {
                text = "Emoji Kitchen · needs internet"
                textSize = 11f
                setTextColor(palette.mutedText)
                gravity = Gravity.CENTER
                setPadding(0, dp(3), 0, dp(3))
            })
            return content
        }

        val mixes = index.mixesFor(first)
        if (mixes.isEmpty()) {
            content.addView(gifStatus("No mixes for this emoji yet."))
            return content
        }
        // Mashup sticker grid, appended in pages on scroll so opening
        // the tab never builds hundreds of image cells at once.
        val grid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        mixShown = 0
        fun appendPage() {
            val end = minOf(mixShown + 48, mixes.size)
            var i = mixShown
            while (i < end) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
                for (j in 0 until 4) {
                    val mix = mixes.getOrNull(i + j)
                    row.addView(if (mix == null) View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            0, dp(PanelMetrics.STICKER_CELL_DP), 1f)
                    } else mixCell(first, mix))
                }
                grid.addView(row)
                i += 4
            }
            mixShown = end
        }
        appendPage()
        content.addView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(grid)
            setOnScrollChangeListener { _, _, scrollY, _, _ ->
                val child = getChildAt(0) ?: return@setOnScrollChangeListener
                if (mixShown < mixes.size &&
                    child.height - (scrollY + height) < dp(600)) {
                    appendPage()
                }
            }
        })
        content.addView(TextView(this).apply {
            text = "Emoji Kitchen · tap to send · needs internet"
            textSize = 11f
            setTextColor(palette.mutedText)
            gravity = Gravity.CENTER
            setPadding(0, dp(3), 0, dp(3))
        })
        return content
    }
    private fun mixCell(first: String, mix: EmojiMixLogic.Mix): ImageView =
        ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = rounded(palette.keyBackground, 12)
            contentDescription = "Emoji mix " +
                EmojiMixLogic.emojiString(first) + " " +
                EmojiMixLogic.emojiString(mix.partner) +
                ". Tap to send as sticker."
            layoutParams = LinearLayout.LayoutParams(
                0, dp(PanelMetrics.STICKER_CELL_DP), 1f
            ).apply {
                val m = dp(PanelMetrics.GRID_CELL_MARGIN_DP)
                setMargins(m, m, m, m)
            }
            loadMixPreview(this, mix.url)
            attachPressEffect(this)
            setOnClickListener { feedback(); insertEmojiMix(mix) }
        }

    private fun loadMixPreview(view: ImageView, url: String) {
        val cached = synchronized(mixBitmapCache) { mixBitmapCache[url] }
        if (cached != null) {
            view.setImageBitmap(cached)
            return
        }
        Thread {
            try {
                val bytes = GifClient.downloadBytes(url)
                val bitmap = android.graphics.BitmapFactory
                    .decodeByteArray(bytes, 0, bytes.size) ?: return@Thread
                synchronized(mixBitmapCache) {
                    mixBitmapCache[url] = bitmap
                    while (mixBitmapCache.size > 60) {
                        mixBitmapCache.remove(mixBitmapCache.keys.first())
                    }
                }
                handler.post { view.setImageBitmap(bitmap) }
            } catch (e: Exception) {
                // Preview is best-effort; the cell stays blank offline.
            }
        }.start()
    }

    /** Downloads the mashup PNG and inserts it via the sticker path. */
    private fun insertEmojiMix(mix: EmojiMixLogic.Mix) {
        Toast.makeText(this, "Downloading mix…", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val bytes = GifClient.downloadBytes(mix.url)
                val dir = StickerStore.dir(this)
                // Keep only the newest few mix files; they are not
                // user stickers (StickerStore.all excludes mix_*).
                dir.listFiles { f -> f.name.startsWith("mix_") }
                    ?.sortedBy { it.lastModified() }
                    ?.dropLast(10)?.forEach { it.delete() }
                val file = java.io.File(
                    dir, "mix_${System.currentTimeMillis()}.png")
                file.writeBytes(bytes)
                handler.post { insertSticker(file) }
            } catch (e: Exception) {
                handler.post {
                    Toast.makeText(this,
                        "Could not download the mix. Check your connection.",
                        Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    // --------------------------------------------------------------- sticker
    private fun buildStickerPanel(): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        container.addView(panelHeader("Stickers", Icon.STICKER, Icon.GEAR, "Sticker settings") {
            openSettings("GIF & Stickers")
        })
        val stickers = StickerStore.all(this)
        if (stickers.isEmpty()) {
            container.addView(TextView(this).apply {
                text = "No stickers yet. Open Settings → GIF & Stickers " +
                    "to create one from a photo."
                textSize = 14f
                setTextColor(palette.mutedText)
                setPadding(dp(14), dp(PanelMetrics.LIST_EMPTY_PAD_V_DP), dp(14), dp(6))
            })
            return container
        }
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var i = 0
        while (i < stickers.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (j in 0 until 4) {
                val file = stickers.getOrNull(i + j)
                row.addView(ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = rounded(palette.keyBackground, 12)
                    contentDescription = "Sticker. Tap to insert; long-press to delete."
                    layoutParams = LinearLayout.LayoutParams(
                        0, dp(PanelMetrics.STICKER_CELL_DP), 1f)
                        .apply { setMargins(dp(PanelMetrics.GRID_CELL_MARGIN_DP),
                            dp(PanelMetrics.GRID_CELL_MARGIN_DP),
                            dp(PanelMetrics.GRID_CELL_MARGIN_DP),
                            dp(PanelMetrics.GRID_CELL_MARGIN_DP)) }
                    if (file != null) {
                        setImageBitmap(
                            android.graphics.BitmapFactory.decodeFile(file.absolutePath))
                        attachPressEffect(this)
                        setOnClickListener { feedback(); insertSticker(file) }
                        setOnLongClickListener {
                            feedback()
                            file.delete()
                            Toast.makeText(this@LinkaKeyboardService,
                                "Sticker deleted", Toast.LENGTH_SHORT).show()
                            showPanel(Panel.STICKER)
                            true
                        }
                    }
                })
            }
            grid.addView(row)
            i += 4
        }
        container.addView(ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(grid)
        })
        container.addView(TextView(this).apply {
            text = "Tap to send · long-press to delete"
            textSize = 11f
            setTextColor(palette.mutedText)
            gravity = Gravity.CENTER
            setPadding(0, dp(3), 0, dp(3))
        })
        return container
    }

    private fun insertSticker(file: java.io.File) {
        val uri = StickerStore.uriFor(this, file)
        val ic = currentInputConnection
        val mimeTypes = currentInputEditorInfo?.contentMimeTypes ?: emptyArray()
        val supported = mimeTypes.any {
            it == "image/png" || it == "image/*" || it == "*/*"
        }
        currentInputEditorInfo?.packageName?.let { pkg ->
            runCatching {
                grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        val inserted = supported && ic != null && ic.commitContent(
            InputContentInfo(uri,
                ClipDescription("Sticker", arrayOf("image/png")), null),
            if (Build.VERSION.SDK_INT >= 25)
                android.view.inputmethod.InputConnection
                    .INPUT_CONTENT_GRANT_READ_URI_PERMISSION
            else 0,
            null
        )
        if (inserted) {
            showPanel(Panel.KEYBOARD)
        } else {
            val cm = getSystemService(ClipboardManager::class.java)
            cm?.setPrimaryClip(ClipData.newUri(contentResolver, "Sticker", uri))
            showRichContentFallback("Copied sticker — paste manually")
        }
    }


    // ------------------------------------------------- password generator
    /**
     * Password generator in the keyboard (v1.52): SecureRandom,
     * length 8–64, numbers / symbols / uppercase toggles (lowercase
     * always on), at least one character from every enabled class.
     * Copy marks the clip sensitive and it is never captured into
     * clipboard history; Insert types it into the current field.
     */
    private fun openPasswordPanel() {
        if (panel == Panel.PASSWORD) { showPanel(Panel.KEYBOARD); return }
        showPanel(Panel.PASSWORD)
    }

    private fun passwordClasses(): List<String> {
        val classes = mutableListOf("abcdefghijklmnopqrstuvwxyz")
        if (prefs.passwordUppercase) {
            classes.add("ABCDEFGHIJKLMNOPQRSTUVWXYZ")
        }
        if (prefs.passwordNumbers) classes.add("0123456789")
        if (prefs.passwordSymbols) classes.add("!@#\$%^&*()-_=+[]{}<>?")
        return classes
    }

    private fun generatePassword(): String {
        val random = SecureRandom()
        val classes = passwordClasses()
        val pool = classes.joinToString("")
        val length = prefs.passwordLength.coerceIn(8, 64)
        val chars = ArrayList<Char>(length)
        // Guarantee every enabled class appears at least once.
        for (cls in classes) chars.add(cls[random.nextInt(cls.length)])
        while (chars.size < length) {
            chars.add(pool[random.nextInt(pool.length)])
        }
        // Fisher–Yates shuffle with the same secure source.
        for (i in chars.size - 1 downTo 1) {
            val j = random.nextInt(i + 1)
            val tmp = chars[i]; chars[i] = chars[j]; chars[j] = tmp
        }
        return chars.joinToString("")
    }

    private fun passwordStrength(): String {
        val poolSize = passwordClasses().sumOf { it.length }
        val bits = (prefs.passwordLength *
            (kotlin.math.ln(poolSize.toDouble()) / kotlin.math.ln(2.0)))
            .toInt()
        val label = when {
            bits < 50 -> "Weak"
            bits < 75 -> "Fair"
            bits < 110 -> "Strong"
            else -> "Very strong"
        }
        return "$label · ~$bits bits"
    }

    private fun buildPasswordPanel(): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        container.addView(panelHeader("Password generator", Icon.LOCK,
            Icon.REFRESH, "New password") {
            generatedPassword = generatePassword()
            showPanel(Panel.PASSWORD)
        })
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        body.addView(TextView(this).apply {
            text = generatedPassword.ifEmpty { "Tap Generate to create a password" }
            textSize = 17f
            typeface = Typeface.MONOSPACE
            setTextColor(palette.keyText)
            gravity = Gravity.CENTER
            background = rounded(palette.keyBackground, 12, palette.outline)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(6), dp(4), dp(6), dp(2)) }
            contentDescription = if (generatedPassword.isEmpty())
                "No password generated yet" else "Generated password"
            isClickable = true
            isFocusable = true
            attachPressEffect(this)
            setOnClickListener {
                feedback()
                generatedPassword = generatePassword()
                showPanel(Panel.PASSWORD)
            }
        })
        body.addView(TextView(this).apply {
            text = if (generatedPassword.isEmpty()) "Tap the password area to generate"
                else "Tap password to generate another"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(palette.mutedText)
            setPadding(dp(8), dp(3), dp(8), dp(5))
        })
        body.addView(TextView(this).apply {
            text = passwordStrength()
            textSize = 12.5f
            gravity = Gravity.CENTER
            setTextColor(palette.mutedText)
            setPadding(dp(10), dp(2), dp(10), dp(4))
        })
        // Length slider 8..64 with live label; regenerate on release.
        val lengthLabel = TextView(this).apply {
            text = "Length: ${prefs.passwordLength}"
            textSize = 14f
            setTextColor(palette.keyText)
            setPadding(dp(10), dp(4), dp(10), 0)
        }
        body.addView(lengthLabel)
        body.addView(SeekBar(this).apply {
            max = 56 // 8..64
            progress = prefs.passwordLength - 8
            progressTintList = ColorStateList.valueOf(palette.accent)
            thumbTintList = ColorStateList.valueOf(palette.accent)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40)
            ).apply { setMargins(dp(8), 0, dp(8), 0) }
            setOnSeekBarChangeListener(
                object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(
                        bar: SeekBar?, value: Int, fromUser: Boolean
                    ) {
                        if (fromUser) {
                            prefs.passwordLength = value + 8
                            lengthLabel.text =
                                "Length: ${prefs.passwordLength}"
                        }
                    }
                    override fun onStartTrackingTouch(bar: SeekBar?) {}
                    override fun onStopTrackingTouch(bar: SeekBar?) {
                        // Settings only change the next manual generation.
                    }
                })
        })
        // Option toggles; changes apply to the next manual generation.
        val toggles = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(2), dp(4), dp(2))
        }
        fun toggle(
            glyph: String, desc: String, checked: Boolean, flip: () -> Unit
        ) {
            toggles.addView(TextView(this).apply {
                text = "$glyph\n$desc"
                contentDescription = desc
                textSize = 11.5f
                maxLines = 2
                gravity = Gravity.CENTER
                ellipsize = TextUtils.TruncateAt.END
                typeface = Typeface.create(
                    "sans-serif-medium", Typeface.NORMAL)
                setTextColor(
                    if (checked) palette.onAccentContainer
                    else palette.keyText)
                background = if (checked)
                    rounded(palette.accentContainer, 16)
                else keyBackground(palette.specialKeyBackground, 16)
                layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f)
                    .apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
                attachPressEffect(this)
                setOnClickListener {
                    flip()
                    showPanel(Panel.PASSWORD)
                }
            })
        }
        toggle("123", "Numbers", prefs.passwordNumbers) {
            prefs.passwordNumbers = !prefs.passwordNumbers
        }
        toggle("#@!", "Symbols", prefs.passwordSymbols) {
            prefs.passwordSymbols = !prefs.passwordSymbols
        }
        toggle("Aa", "Uppercase", prefs.passwordUppercase) {
            prefs.passwordUppercase = !prefs.passwordUppercase
        }
        body.addView(toggles)
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(2))
        }
        buttons.addView(iconActionButton(Icon.INSERT, "Insert password",
            primary = true) {
            if (generatedPassword.isNotEmpty()) {
                currentInputConnection?.commitText(generatedPassword, 1)
                showPanel(Panel.KEYBOARD)
            } else {
                Toast.makeText(this@LinkaKeyboardService,
                    "Generate a password first", Toast.LENGTH_SHORT).show()
            }
        })
        buttons.addView(iconActionButton(Icon.COPY, "Copy password") {
            val clip = ClipData.newPlainText(
                "password", generatedPassword)
            if (Build.VERSION.SDK_INT >= 33) {
                clip.description.extras =
                    android.os.PersistableBundle().apply {
                        putBoolean(
                            ClipDescription.EXTRA_IS_SENSITIVE, true)
                    }
            }
            // Belt and braces: also suppress history capture here.
            clipboardStore.suppress(generatedPassword, null)
            getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(clip)
            Toast.makeText(this@LinkaKeyboardService,
                "Copied — not saved in clipboard history",
                Toast.LENGTH_SHORT).show()
        })

        body.addView(buttons)
        container.addView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(body)
        })
        return container
    }

    // ---------------------------------------------------------- duck email
    /** DuckDuckGo Email generator : uses configured token from
     *  Settings -> Duck email (private storage, never hardcoded)
     *  to mint a private @duck.com forwarding address. */
    private fun openDuckPanel() {
        if (panel == Panel.DUCK) { showPanel(Panel.KEYBOARD); return }
        showPanel(Panel.DUCK)
        if (prefs.duckEmailToken.isBlank()) {
            duckStatus = "Add your DuckDuckGo Email token in " +
                "Settings -> Duck email first."
            showPanel(Panel.DUCK)
        } else {
            // Opening the panel must never create an address automatically.
            // Generation is only started by the user's explicit Generate action.
            duckStatus = if (duckAddress.isEmpty()) "Tap Generate to create an address."
                else ""
            showPanel(Panel.DUCK)
        }
    }

    private fun generateDuckAddress(onDone: ((String) -> Unit)? = null) {
        val token = prefs.duckEmailToken
        if (token.isBlank()) {
            duckStatus = "Add your DuckDuckGo Email token in " +
                "Settings -> Duck email first."
            showPanel(Panel.DUCK)
            return
        }
        if (duckBusy) return
        duckBusy = true
        duckStatus = "Generating..."
        Thread {
            var result = ""
            var error = ""
            var conn: java.net.HttpURLConnection? = null
            try {
                conn = (java.net.URL(
                    "https://quack.duckduckgo.com/api/email/addresses"
                ).openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 15000
                    setRequestProperty("Authorization", "Bearer $token")
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent",
                        "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 " +
                            "(KHTML, like Gecko) Chrome/131.0 Safari/537.36")
                    doOutput = true
                    outputStream.use { it.write(ByteArray(0)) }
                }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream
                    else conn.errorStream)
                    ?.bufferedReader()?.readText() ?: ""
                if (code in 200..299) {
                    val name = org.json.JSONObject(body)
                        .optString("address")
                    if (name.isNotBlank()) result = "$name@duck.com"
                    else error = "Unexpected response from DuckDuckGo."
                } else {
                    error = "DuckDuckGo returned $code. " +
                        "Check the token in Settings."
                }
            } catch (e: Exception) {
                error = "Could not reach DuckDuckGo. Check connection."
            } finally {
                conn?.disconnect()
            }
            handler.post {
                duckBusy = false
                if (result.isNotEmpty()) {
                    duckAddress = result
                    duckStatus = ""
                } else {
                    duckStatus = error
                }
                if (panel == Panel.DUCK) showPanel(Panel.DUCK)
                else updateSuggestionsSoon()
                if (result.isNotEmpty()) onDone?.invoke(result)
                else if (error.isNotEmpty() && onDone != null)
                    Toast.makeText(this@LinkaKeyboardService, error,
                        Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    /** Replace the partial email token before the cursor. */
    private fun insertEmailAddress(address: String) {
        val ic = currentInputConnection ?: return
        val current = ic.getTextBeforeCursor(128, 0)?.toString().orEmpty()
        val token = current.trimEnd().takeLastWhile {
            !it.isWhitespace() && it !in ",;<>" && it != '"' &&
                it != 39.toChar()
        }
        if (token.isNotEmpty())
            ic.deleteSurroundingText(token.length, 0)
        ic.commitText(address, 1)
        updateSuggestionsSoon()
    }

    private fun buildDuckPanel(): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        container.addView(panelHeader("Duck email", Icon.MAIL,
            Icon.REFRESH, "Generate new address") {
            generateDuckAddress()
            showPanel(Panel.DUCK)
        })
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        body.addView(TextView(this).apply {
            text = when {
                duckBusy -> "Generating..."
                duckAddress.isNotEmpty() -> duckAddress
                else -> "No address yet"
            }
            contentDescription = when {
                duckBusy -> "Generating Duck email address"
                duckAddress.isNotEmpty() -> "Generated Duck email address: $duckAddress"
                else -> "No Duck email address generated"
            }
            textSize = 17f
            typeface = Typeface.MONOSPACE
            setTextColor(palette.keyText)
            gravity = Gravity.CENTER
            background = rounded(palette.keyBackground, 12, palette.outline)
            setPadding(dp(12), dp(14), dp(12), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(6), dp(4), dp(6), dp(2)) }
            contentDescription = when {
                duckBusy -> "Generating DuckDuckGo email address"
                duckAddress.isNotEmpty() -> "Generated DuckDuckGo address. Tap to insert."
                else -> "No DuckDuckGo address generated yet"
            }
            attachPressEffect(this)
            setOnClickListener {
                if (duckAddress.isNotEmpty()) {
                    feedback()
                    commit(duckAddress)
                    showPanel(Panel.KEYBOARD)
                }
            }
        })
        if (duckStatus.isNotEmpty() && !duckBusy) {
            body.addView(TextView(this).apply {
                text = duckStatus
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(palette.mutedText)
                setPadding(dp(12), dp(4), dp(12), dp(4))
            })
        }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(2))
        }
        buttons.addView(iconActionButton(Icon.INSERT, "Insert address",
            primary = true) {
            if (duckAddress.isNotEmpty()) {
                commit(duckAddress)
                showPanel(Panel.KEYBOARD)
            }
        })
        buttons.addView(iconActionButton(Icon.COPY, "Copy address") {
            if (duckAddress.isNotEmpty()) {
                getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(
                        ClipData.newPlainText("duck email", duckAddress))
                Toast.makeText(this@LinkaKeyboardService,
                    "Copied $duckAddress", Toast.LENGTH_SHORT).show()
            }
        })
        if (prefs.duckEmailToken.isBlank()) {
            buttons.addView(iconActionButton(Icon.GEAR, "Set up Duck email") {
                openSettings("Duck email")
            })
        }
        body.addView(buttons)
        container.addView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(body)
        })
        return container
    }

    // ------------------------------------------------------------ dictionary
    /** Open dictionary: auto-lookup selection / word before cursor. */
    private fun openDictionary() {
        if (panel == Panel.DICTIONARY) {
            dictCapture = false
            handler.removeCallbacks(dictDebounce)
            showPanel(Panel.KEYBOARD)
            return
        }
        dictCapture = true
        val ic = currentInputConnection
        val word = DictionaryLogic.wordAtCursor(
            ic?.getTextBeforeCursor(80, 0)?.toString() ?: "",
            ic?.getSelectedText(0)?.toString())
        if (word.isNotEmpty()) {
            setSearchQuery(SearchField.DICT, word)
            showPanel(Panel.DICTIONARY)
            lookupDictionary(word)
        } else {
            showPanel(Panel.DICTIONARY)
        }
        updateSuggestionsSoon()
    }

    private fun updateDictField() {
        dictField?.apply {
            if (text.toString() != dictQuery) {
                setText(dictQuery)
                val (from, to) = searchSelection(SearchField.DICT)
                setSelection(from, to)
            }
            hint = "Search word…"
            setHintTextColor(palette.mutedText)
            setTextColor(palette.keyText)
            isCursorVisible = dictCapture
        }
    }

    private fun lookupDictionary(raw: String) {
        val word = DictionaryLogic.normalize(raw)
        if (word.isEmpty()) {
            dictEntry = null; dictStatus = ""; dictBusy = false
            dictLookedUp = ""
            if (panel == Panel.DICTIONARY) showPanel(Panel.DICTIONARY)
            return
        }
        if (word == dictLookedUp && (dictBusy || dictEntry != null)) return
        dictLookedUp = word
        dictBusy = true
        dictStatus = "Looking up \"$word\"…"
        val generation = ++dictGeneration
        if (panel == Panel.DICTIONARY) showPanel(Panel.DICTIONARY)
        Thread {
            val result = fetchDictionary(word)
            handler.post {
                if (generation != dictGeneration) return@post
                dictBusy = false
                dictEntry = result
                dictStatus = if (result == null) {
                    "No definition found for \"$word\". " +
                        "Check spelling or connection."
                } else ""
                if (panel == Panel.DICTIONARY) showPanel(Panel.DICTIONARY)
            }
        }.apply { isDaemon = true }.start()
    }

    /** Cache -> Free Dictionary API (EN) -> Wiktionary (EN + MY). */
    private fun fetchDictionary(
        word: String
    ): DictionaryLogic.Entry? {
        val cacheFile = java.io.File(
            java.io.File(filesDir, "dict-cache"),
            word.hashCode().toUInt().toString(16) + ".json")
        try {
            if (cacheFile.isFile) {
                val cached = cacheFile.readText()
                val entry = DictionaryLogic.parseFreeDictionary(cached, word)
                    ?: DictionaryLogic.parseWiktionary(cached, word)
                if (entry != null) return entry
            }
        } catch (e: Exception) { /* cache is best-effort */ }
        val urls = if (DictionaryLogic.isMyanmar(word)) {
            listOf(DictionaryLogic.wiktionaryUrl(word))
        } else {
            listOf(DictionaryLogic.freeDictionaryUrl(word),
                DictionaryLogic.wiktionaryUrl(word))
        }
        for (url in urls) {
            val json = httpGet(url) ?: continue
            val entry = DictionaryLogic.parseFreeDictionary(json, word)
                ?: DictionaryLogic.parseWiktionary(json, word)
            if (entry != null) {
                try {
                    cacheFile.parentFile?.mkdirs()
                    cacheFile.writeText(json)
                } catch (e: Exception) { /* best-effort */ }
                return entry
            }
        }
        return null
    }

    private fun httpGet(url: String): String? {
        var conn: java.net.HttpURLConnection? = null
        return try {
            conn = (java.net.URL(url).openConnection()
                as java.net.HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("User-Agent", "Linka keyboard")
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode !in 200..299) null
            else conn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun buildDictionaryPanel(): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        container.addView(panelHeader("Dictionary", Icon.BOOK,
            Icon.SEARCH, "Look up") {
            handler.removeCallbacks(dictDebounce)
            lookupDictionary(dictQuery)
        })
        // Search field (capture: typing goes here, keys stay up).
        val fieldRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }
        val field = EditText(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            textSize = 15f
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            showSoftInputOnFocus = false
            isFocusable = true
            isFocusableInTouchMode = true
            isCursorVisible = true
            setText(dictQuery)
            val (selFrom, selTo) = searchSelection(SearchField.DICT)
            setSelection(selFrom, selTo)
            background = rounded(palette.keyBackground, 21, palette.outline)
            setPadding(dp(14), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
        }
        attachTapCursor(field) { offset ->
            setSearchEdit(SearchField.DICT,
                CaptureCursorLogic.Edit(dictQuery, offset, offset))
        }
        dictField = field
        fieldRow.addView(field)
        fieldRow.addView(IconView(
            this, Icon.CLOSE, palette.mutedText, PanelMetrics.PANEL_ICON_DP).apply {
            contentDescription = "Clear search"
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(42))
            visibility = if (dictQuery.isEmpty()) View.INVISIBLE
                else View.VISIBLE
            attachPressEffect(this)
            setOnClickListener {
                feedback()
                setSearchQuery(SearchField.DICT, "")
                dictEntry = null; dictStatus = ""; dictLookedUp = ""
                showPanel(Panel.DICTIONARY)
            }
        })
        container.addView(fieldRow)
        updateDictField()
        field.requestFocus()

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(4), dp(12), dp(8))
        }
        val entry = dictEntry
        if (entry == null) {
            body.addView(TextView(this).apply {
                text = dictStatus.ifBlank {
                    "Type a word, or select a word and open Dictionary. " +
                        "English definitions + Burmese headwords."
                }
                textSize = 14f
                setTextColor(palette.mutedText)
                setPadding(0, dp(10), 0, dp(10))
            })
        } else {
            body.addView(TextView(this).apply {
                text = entry.word + if (entry.phonetic.isNotBlank())
                    "  ${entry.phonetic}" else ""
                textSize = 20f
                typeface = Typeface.create(
                    "sans-serif-medium", Typeface.NORMAL)
                setTextColor(palette.keyText)
            })
            val actions = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(4), 0, dp(2))
            }
            actions.addView(iconActionButton(Icon.INSERT,
                "Insert word", primary = true) {
                dictCapture = false
                handler.removeCallbacks(dictDebounce)
                insertWithUndo(entry.word)
                showPanel(Panel.KEYBOARD)
            })
            actions.addView(iconActionButton(Icon.COPY, "Copy entry") {
                getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText(
                        "dictionary", DictionaryLogic.formatEntry(entry)))
                Toast.makeText(this@LinkaKeyboardService,
                    "Copied", Toast.LENGTH_SHORT).show()
            })
            body.addView(actions)
            for (meaning in entry.meanings) {
                body.addView(TextView(this).apply {
                    text = meaning.partOfSpeech
                    textSize = 13f
                    typeface = Typeface.create(
                        "sans-serif-medium", Typeface.ITALIC)
                    setTextColor(palette.accent)
                    setPadding(0, dp(8), 0, dp(2))
                })
                meaning.definitions.forEachIndexed { i, def ->
                    body.addView(TextView(this).apply {
                        text = "${i + 1}. ${def.text}" +
                            if (def.example.isNotBlank())
                                "\n\"${def.example}\"" else ""
                        textSize = 14.5f
                        setTextColor(palette.keyText)
                        setPadding(dp(4), dp(2), 0, dp(2))
                    })
                }
                val chips = (meaning.synonyms.map { it to "Synonym" } +
                    meaning.antonyms.map { it to "Antonym" })
                if (chips.isNotEmpty()) {
                    val chipRow = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                    }
                    val scroll = HorizontalScrollView(this).apply {
                        isHorizontalScrollBarEnabled = false
                        addView(chipRow)
                    }
                    for ((word, kind) in chips) {
                        chipRow.addView(chip(word) {
                            setSearchQuery(SearchField.DICT, word)
                            dictLookedUp = ""
                            showPanel(Panel.DICTIONARY)
                            lookupDictionary(word)
                        }.apply {
                            contentDescription = "$kind: $word. Tap to look up."
                        })
                    }
                    body.addView(scroll)
                }
            }
            body.addView(TextView(this).apply {
                text = entry.source
                textSize = 11f
                setTextColor(palette.mutedText)
                setPadding(0, dp(10), 0, 0)
            })
        }
        container.addView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(body)
        })
        container.addView(
            if (panelKeysCollapsed) buildShowKeyboardBar()
            else buildKeyboard())
        return container
    }

    // ------------------------------------------------------------ snippets
    private fun buildSnippetsPanel(): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        container.addView(panelHeader("Snippets", Icon.SNIPPET,
            Icon.PLUS, "Add selected or clipboard text as snippet") {
            val selected = currentInputConnection
                ?.getSelectedText(0)?.toString()?.trim().orEmpty()
            val text = selected.ifBlank {
                captureClipboard(immediate = true)
                clipboardStore.all().firstOrNull()?.text.orEmpty()
            }
            if (text.isNotBlank()) {
                snippetStore.upsert(null, "", text)
                Toast.makeText(this@LinkaKeyboardService,
                    "Snippet saved", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this@LinkaKeyboardService,
                    "Select or copy text first, or add in Settings",
                    Toast.LENGTH_SHORT).show()
            }
            showPanel(Panel.SNIPPETS)
        })
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val entries = snippetStore.all()
        if (entries.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "Named text blocks — tap to insert. Variables " +
                    "{date} {time} {day} {clipboard} expand on insert. " +
                    "Add from selected/clipboard text with +, " +
                    "or add and edit in Settings → Saved & Shortcuts."
                textSize = 14f
                setTextColor(palette.mutedText)
                setPadding(dp(12), dp(PanelMetrics.LIST_EMPTY_PAD_V_DP),
                    dp(12), dp(PanelMetrics.LIST_EMPTY_PAD_V_DP))
            })
        }
        for (entry in entries) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(palette.keyBackground,
                    PanelMetrics.LIST_ROW_RADIUS_DP, palette.outline)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(dp(PanelMetrics.LIST_ROW_MARGIN_H_DP),
                    dp(PanelMetrics.LIST_ROW_MARGIN_V_DP),
                    dp(PanelMetrics.LIST_ROW_MARGIN_H_DP),
                    dp(PanelMetrics.LIST_ROW_MARGIN_V_DP)) }
                setPadding(dp(PanelMetrics.LIST_ROW_PAD_L_DP),
                    dp(PanelMetrics.LIST_ROW_PAD_V_DP),
                    dp(PanelMetrics.LIST_ROW_PAD_R_DP),
                    dp(PanelMetrics.LIST_ROW_PAD_V_DP))
            }
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                attachPressEffect(this)
                setOnClickListener {
                    feedback()
                    // Variables expand on insert ({date} etc).
                    captureClipboard(immediate = true)
                    insertWithUndo(SnippetLogic.expand(
                        entry.body, System.currentTimeMillis(),
                        clipboardStore.all().firstOrNull()?.text ?: ""))
                    showPanel(Panel.KEYBOARD)
                }
            }
            texts.addView(TextView(this).apply {
                text = entry.title
                contentDescription = "Snippet ${entry.title}. Tap to insert."
                textSize = PanelMetrics.LIST_TEXT_SP
                typeface = Typeface.create(
                    "sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(palette.keyText)
            })
            texts.addView(TextView(this).apply {
                text = entry.body
                textSize = 13f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(palette.mutedText)
            })
            row.addView(texts)
            row.addView(iconButton(Icon.EDIT, "Edit snippet",
                sizeDp = PanelMetrics.LIST_ROW_BUTTON_DP) {
                openSettings("Saved & Shortcuts")
            })
            row.addView(iconButton(Icon.CLOSE, "Delete snippet",
                sizeDp = PanelMetrics.LIST_ROW_BUTTON_DP) {
                snippetStore.remove(entry.id)
                showPanel(Panel.SNIPPETS)
            })
            list.addView(row)
        }
        container.addView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(list)
        })
        return container
    }

    // ------------------------------------------------------------ calculator
    private val calcState = com.han.linka.panels.CalculatorPanel.State()

    private fun buildCalculatorPanel(): View =
        com.han.linka.panels.CalculatorPanel.build(
            object : com.han.linka.panels.CalculatorPanel.Host {
                override val context: android.content.Context
                    get() = this@LinkaKeyboardService
                override val palette: Palette
                    get() = this@LinkaKeyboardService.palette
                override fun dp(value: Int) =
                    this@LinkaKeyboardService.dp(value)
                override fun rounded(color: Int, radiusDp: Int, stroke: Int?) =
                    this@LinkaKeyboardService.rounded(color, radiusDp, stroke)
                override fun chip(label: String, onClick: () -> Unit) =
                    this@LinkaKeyboardService.chip(label, onClick)
                override fun panelHeader(title: String, icon: Icon?,
                    actionIcon: Icon?, actionDesc: String,
                    onAction: () -> Unit) =
                    this@LinkaKeyboardService.panelHeader(
                        title, icon, actionIcon, actionDesc, null, onAction)
                override fun attachPressEffect(view: View) =
                    this@LinkaKeyboardService.attachPressEffect(view)
                override fun feedback() =
                    this@LinkaKeyboardService.feedback()
                override fun insert(text: String) = insertWithUndo(text)
                override fun close() = showPanel(Panel.KEYBOARD)
                override fun rebuild() = showPanel(Panel.CALCULATOR)
            }, calcState)

    // ---------------------------------------------------------- unit converter
    private val unitState =
        com.han.linka.panels.UnitConverterPanel.State()

    private fun buildUnitConverterPanel(): View =
        com.han.linka.panels.UnitConverterPanel.build(
            object : com.han.linka.panels.UnitConverterPanel.Host {
                override val context: android.content.Context
                    get() = this@LinkaKeyboardService
                override val palette: Palette
                    get() = this@LinkaKeyboardService.palette
                override fun dp(value: Int) =
                    this@LinkaKeyboardService.dp(value)
                override fun rounded(color: Int, radiusDp: Int, stroke: Int?) =
                    this@LinkaKeyboardService.rounded(color, radiusDp, stroke)
                override fun panelHeader(title: String, icon: Icon?,
                    actionIcon: Icon?, actionDesc: String,
                    onAction: () -> Unit) =
                    this@LinkaKeyboardService.panelHeader(
                        title, icon, actionIcon, actionDesc, null, onAction)
                override fun attachPressEffect(view: View) =
                    this@LinkaKeyboardService.attachPressEffect(view)
                override fun feedback() =
                    this@LinkaKeyboardService.feedback()
                override fun insert(text: String) = insertWithUndo(text)
                override fun close() = showPanel(Panel.KEYBOARD)
                override fun rebuild() = showPanel(Panel.UNITS)
            }, unitState)

    // -------------------------------------------------------------- translate
    /**
     * Translate, Gboard-style (v1.36): [source] ⇄ [target] pills open
     * a language picker sheet — search field on top, keyboard under
     * the list, typing filters live. Pinned languages (📌, persisted)
     * sit at the top, then recents, then ALL languages A–Z (full ISO
     * list with native names, see TranslateLanguages). Source also
     * offers Detect language. ⇄ swaps the pair (and input/result).
     */
    private fun translateSource(): TranslateLanguage =
        TranslateLanguages.byCode(prefs.translateSource)

    private fun translateTarget(): TranslateLanguage =
        TranslateLanguages.byCode(prefs.translateTarget)

    private fun buildTranslatePanel(): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        if (langPickerSide != null) {
            container.addView(buildLangPickerHeader())
            val list = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }
            langListBox = list
            container.addView(ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                addView(list)
            })
            fillLangList(list)
            container.addView(
                if (panelKeysCollapsed) buildShowKeyboardBar()
                else buildKeyboard())
            return container
        }

        // One composer replaces the former capture popup and separate
        // Translate panel. Input, language selection and results stay here.
        container.addView(panelHeader(
            "Translate", Icon.GLOBE, Icon.GEAR, "Translation settings",
            onClose = {
                translateCapture = false
                translateCursorPosition = null
                clearTranslateMyanmarState()
                translateCapturePreview = null
                translateCaptureCount = null
                refreshToolbar()
                showPanel(Panel.KEYBOARD)
            }
        ) { openTranslateSettings() })

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(1), dp(8), dp(6))
        }
        val modelReady = NllbModelManager.isInstalled(this)
        val onlineMode = prefs.translateMode == "online"
        if (!onlineMode) {
            val supported = offlineLanguageCodes()
            if (prefs.translateSource != TranslateLanguage.AUTO_CODE &&
                prefs.translateSource !in supported) {
                prefs.translateSource = "en".takeIf { it in supported }
                    ?: TranslateLanguage.AUTO_CODE
            }
            if (prefs.translateTarget !in supported) {
                prefs.translateTarget = "my".takeIf { it in supported }
                    ?: supported.firstOrNull { it != prefs.translateSource } ?: "en"
            }
            if (prefs.translateSource == prefs.translateTarget) {
                prefs.translateSource = TranslateLanguage.AUTO_CODE
            }
        }

        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, dp(2), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(38))
        }
        fun modeOption(label: String, mode: String): TextView =
            TextView(this).apply {
                text = label
                textSize = 12f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                setTextColor(if (prefs.translateMode == mode)
                    palette.onAccentContainer else palette.mutedText)
                background = rounded(
                    if (prefs.translateMode == mode) palette.accentContainer
                    else palette.keyBackground, 10, palette.outline)
                layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply {
                    marginEnd = dp(4)
                }
                attachPressEffect(this)
                setOnClickListener {
                    if (!translateBusy && prefs.translateMode != mode) {
                        feedback()
                        prefs.translateMode = mode
                        if (mode == "offline") {
                            val supported = offlineLanguageCodes()
                            if (prefs.translateSource != TranslateLanguage.AUTO_CODE &&
                                prefs.translateSource !in supported) {
                                prefs.translateSource = "en".takeIf { it in supported }
                                    ?: TranslateLanguage.AUTO_CODE
                            }
                            if (prefs.translateTarget !in supported) {
                                prefs.translateTarget = "my".takeIf { it in supported }
                                    ?: supported.firstOrNull { it != prefs.translateSource }
                                    ?: "en"
                            }
                            if (prefs.translateSource == prefs.translateTarget) {
                                prefs.translateSource = TranslateLanguage.AUTO_CODE
                            }
                        }
                        translateResult = null
                        translateStatus = ""
                        showPanel(Panel.TRANSLATE)
                    }
                }
            }
        modeRow.addView(modeOption("Offline · NLLB", "offline"))
        modeRow.addView(modeOption("Online · Gemini", "online"))
        body.addView(modeRow)

        body.addView(TextView(this).apply {
            text = when {
                onlineMode && prefs.geminiApiKey.isBlank() ->
                    "CLOUD · Google Gemini. Add your API key to enable online translation."
                onlineMode ->
                    "CLOUD · Text is sent to Google Gemini when you translate. Internet required."
                !modelReady ->
                    "OFFLINE · Translation stays on this device. Download NLLB-200 (about 658 MB) in Settings."
                prefs.translateSource == TranslateLanguage.AUTO_CODE ->
                    "OFFLINE · NLLB-200 runs on this device. Auto detects Burmese; other text defaults to English."
                else ->
                    "OFFLINE · NLLB-200 ready. Text stays on this device."
            }
            textSize = 10.5f
            setTextColor(palette.mutedText)
            setPadding(dp(5), 0, dp(5), dp(3))
            if (!onlineMode && !modelReady) setOnClickListener { openTranslateSettings() }
        })

        body.addView(buildTranslateLangBar())

        val initialCursor = (translateCursorPosition
            ?: translateCapturePreview?.selectionStart?.takeIf { it >= 0 }
                ?.let { translateLogicalIndex(it) }
            ?: translateInput.length).coerceIn(0, translateInput.length)
        translateCapturePreview = null
        translateCaptureCount = null
        val editor = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(112))
            setPadding(dp(8), dp(2), dp(8), dp(2))
        }
        val editorHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(16))
        }
        editorHeader.addView(TextView(this).apply {
            text = "TEXT TO TRANSLATE"
            textSize = 10.5f
            letterSpacing = 0.07f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(palette.mutedText)
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val count = TextView(this).apply {
            text = "${translateInput.length} / 2,000"
            textSize = 10.5f
            setTextColor(palette.mutedText)
        }
        translateCaptureCount = count
        editorHeader.addView(count)
        editor.addView(editorHeader)

        val preview = EditText(this).apply {
            setText(translateDisplayText())
            hint = "Type or paste text to translate…"
            textSize = 15f
            setLineSpacing(0f, 1.12f)
            setTextColor(palette.keyText)
            setHintTextColor(palette.mutedText)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isSingleLine = false
            isFocusable = !translateBusy
            isFocusableInTouchMode = !translateBusy
            isCursorVisible = !translateBusy
            if (Build.VERSION.SDK_INT >= 21) showSoftInputOnFocus = false
            if (Build.VERSION.SDK_INT >= 29) {
                textCursorDrawable = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    setSize(dp(2), 0)
                    setColor(palette.accent)
                }
            }
            background = null
            setSelection(translateDisplayCursor(initialCursor))
        }
        attachTapCursor(preview) { offset ->
            translateCursorPosition = translateLogicalIndex(offset)
        }
        translateCapturePreview = preview
        editor.addView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = true
            isFillViewport = true
            background = rounded(palette.keyBackground, 11, palette.outline)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)
            ).apply { setMargins(0, dp(3), 0, dp(3)) }
            addView(preview, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT))
        })
        preview.post {
            if (translateCapture && translateCapturePreview === preview &&
                !translateBusy) {
                preview.requestFocus()
                val cursor = translateCursorPosition
                    ?: translateLogicalIndex(
                        preview.selectionStart.takeIf { it >= 0 }
                            ?: (preview.text?.length ?: 0)
                    )
                preview.setSelection(translateDisplayCursor(cursor))
                translateCursorPosition = null
            }
        }

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(34))
        }
        actions.addView(smallButton("Paste") {
            val clip = getSystemService(ClipboardManager::class.java)
                ?.primaryClip?.takeIf { it.itemCount > 0 }
            val pasted = clip?.getItemAt(0)?.coerceToText(this@LinkaKeyboardService)
                ?.toString().orEmpty()
            if (pasted.isNotBlank()) appendTranslateInput(pasted)
            else Toast.makeText(this@LinkaKeyboardService,
                "Clipboard is empty.", Toast.LENGTH_SHORT).show()
        })
        actions.addView(smallButton("Selected") {
            if (!translateBusy) {
                val selected = currentInputConnection
                    ?.getSelectedText(0)?.toString()?.trim().orEmpty()
                if (selected.isEmpty()) {
                    Toast.makeText(this@LinkaKeyboardService,
                        "Select text in the app first.", Toast.LENGTH_SHORT).show()
                } else {
                    clearTranslateMyanmarState()
                    translateInput = selected.take(2_000)
                    translateCursorPosition = translateInput.length
                    translateResult = null
                    translateStatus = ""
                    onCaptureChanged()
                }
            }
        })
        if (translateInput.isNotEmpty()) {
            actions.addView(smallButton("Clear") {
                if (!translateBusy) {
                    clearTranslateMyanmarState()
                    translateInput = ""
                    translateCursorPosition = 0
                    translateResult = null
                    translateStatus = ""
                    onCaptureChanged()
                }
            })
        }
        editor.addView(actions)
        body.addView(editor)

        val translateButton = TextView(this).apply {
            text = when {
                translateBusy && onlineMode -> "Translating online…"
                translateBusy -> "Translating offline…"
                else -> "Translate"
            }
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setTextColor(palette.onAccent)
            background = rounded(palette.accent, 13)
            minHeight = dp(42)
            isEnabled = !translateBusy
            alpha = if (isEnabled) 1f else 0.65f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42)
            ).apply { setMargins(dp(2), dp(1), dp(2), dp(5)) }
            attachPressEffect(this)
            setOnClickListener {
                feedback()
                translateCapture = true
                runTranslate()
            }
        }
        body.addView(translateButton)

        if (translateBusy) {
            body.addView(smallButton("Cancel translation") {
                translateRequestGeneration++
                translateThread?.interrupt()
                translateThread = null
                translateBusy = false
                translateStatus = "Translation cancelled."
                showPanel(Panel.TRANSLATE)
            })
        }
        if (translateStatus.isNotEmpty()) {
            body.addView(TextView(this).apply {
                text = translateStatus
                textSize = 11.5f
                setTextColor(palette.mutedText)
                setPadding(dp(4), dp(2), dp(4), dp(5))
            })
        }
        if (onlineMode && prefs.geminiApiKey.isBlank()) {
            body.addView(smallButton("Set up Gemini key") {
                openSettings("AI (Gemini)")
            })
        }

        translateResult?.let { result ->
            val resultCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(palette.accentContainer, 13, palette.outline)
                setPadding(dp(11), dp(8), dp(11), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(dp(2), dp(2), dp(2), dp(5)) }
            }
            resultCard.addView(TextView(this).apply {
                text = "TRANSLATION  ·  ${if (onlineMode) "ONLINE" else "NLLB-200 OFFLINE"}"
                textSize = 10f
                letterSpacing = 0.06f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(palette.onAccentContainer)
            })
            resultCard.addView(TextView(this).apply {
                text = result
                contentDescription = "Translation result: $result"
                textSize = 15f
                setLineSpacing(0f, 1.15f)
                setTextColor(palette.keyText)
                setPadding(0, dp(7), 0, dp(8))
                setTextIsSelectable(true)
            })
            val resultActions = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.START
            }
            resultActions.addView(smallButton("Insert") {
                translateCapture = false
                translateCursorPosition = null
                clearTranslateMyanmarState()
                commit(result)
                translateInput = ""
                translateResult = null
                translateStatus = ""
                refreshToolbar()
                showPanel(Panel.KEYBOARD)
            })
            resultActions.addView(smallButton("Copy") {
                getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText("translation", result))
                Toast.makeText(this@LinkaKeyboardService,
                    "Translation copied", Toast.LENGTH_SHORT).show()
            })
            resultCard.addView(resultActions)
            body.addView(resultCard)
        }

        container.addView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(body)
        })
        container.addView(
            if (panelKeysCollapsed) buildShowKeyboardBar()
            else buildKeyboard(
                heightDp = translateCaptureKeyboardHeightDp()))
        return container
    }

    /** Compact two-language selector with readable language names. */
    private fun buildTranslateLangBar(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(66))
            setPadding(dp(2), dp(2), dp(2), dp(2))
        }
        fun languageCard(lang: TranslateLanguage, side: Int): View =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(palette.accentContainer, 13)
                setPadding(dp(10), dp(5), dp(7), dp(5))
                layoutParams = LinearLayout.LayoutParams(0, dp(56), 1f)
                contentDescription = if (side == 0)
                    "Choose source language: ${lang.english}"
                else "Choose target language: ${lang.english}"
                attachPressEffect(this)
                setOnClickListener {
                    if (!translateBusy) {
                        feedback()
                        openLangPicker(side)
                    }
                }
                addView(TextView(this@LinkaKeyboardService).apply {
                    text = if (side == 0) "FROM" else "TO"
                    textSize = 9.5f
                    letterSpacing = 0.08f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setTextColor(palette.onAccentContainer)
                })
                addView(TextView(this@LinkaKeyboardService).apply {
                    text = lang.native + "  ▾"
                    textSize = 14f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setTextColor(palette.onAccentContainer)
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, dp(2), 0, 0)
                })
                addView(TextView(this@LinkaKeyboardService).apply {
                    text = lang.english
                    textSize = 10f
                    setTextColor(palette.onAccentContainer)
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                })
            }

        row.addView(languageCard(translateSource(), 0))
        row.addView(IconView(this, Icon.SWAP, palette.accent,
                PanelMetrics.PANEL_ICON_DP).apply {
            contentDescription = "Swap source and target languages"
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(48))
            attachPressEffect(this)
            isEnabled = !translateBusy
            alpha = if (isEnabled) 1f else 0.4f
            setOnClickListener {
                if (!translateBusy) {
                    feedback()
                    swapTranslateLanguages()
                }
            }
        })
        row.addView(languageCard(translateTarget(), 1))
        return row
    }

    private fun swapTranslateLanguages() {
        resolveTranslateMyanmarEPending()
        val source = prefs.translateSource
        val target = prefs.translateTarget
        if (source == TranslateLanguage.AUTO_CODE) {
            // Detect has no concrete language to swap into: source
            // becomes the old target, target falls back to English
            // (or Burmese when the old target already was English).
            prefs.translateSource = target
            prefs.translateTarget = if (target == "en") "my" else "en"
        } else {
            prefs.translateSource = target
            prefs.translateTarget = source
        }
        // Swap the texts too, so ⇄ immediately re-translates back.
        val result = translateResult
        if (!result.isNullOrEmpty()) {
            translateResult = translateInput.ifEmpty { null }
            translateInput = result
            translateCursorPosition = translateInput.length
        }
        showPanel(Panel.TRANSLATE)
    }

    private fun openLangPicker(side: Int) {
        resolveTranslateMyanmarEPending()
        translateCursorPosition = translateCapturePreview?.selectionStart
            ?.takeIf { it >= 0 }
        translateCapturePreview = null
        langPickerSide = side
        setSearchQuery(SearchField.LANG, "")
        forceEnglishForSearch()
        showPanel(Panel.TRANSLATE)
        updateSuggestionsSoon()
    }

    private fun closeLangPicker() {
        langPickerSide = null
        setSearchQuery(SearchField.LANG, "")
        restoreSplitLanguage()
        handler.removeCallbacks(langSearchDebounce)
        showPanel(Panel.TRANSLATE)
        updateSuggestionsSoon()
    }

    private fun pickLanguage(lang: TranslateLanguage) {
        if (langPickerSide == 0) {
            prefs.translateSource = lang.code
            // Same language both sides is useless: flip the target.
            if (lang.code != TranslateLanguage.AUTO_CODE &&
                prefs.translateTarget == lang.code) {
                prefs.translateTarget = if (lang.code == "en") "my" else "en"
            }
        } else {
            if (lang.code == TranslateLanguage.AUTO_CODE) return
            prefs.translateTarget = lang.code
            if (prefs.translateSource == lang.code) {
                prefs.translateSource = TranslateLanguage.AUTO_CODE
            }
        }
        prefs.rememberTranslateLanguage(lang.code)
        closeLangPicker()
    }

    private fun togglePinLanguage(lang: TranslateLanguage) {
        if (lang.code == TranslateLanguage.AUTO_CODE) return
        val pinned = prefs.translatePinned
        prefs.translatePinned = if (lang.code in pinned) {
            pinned.filter { it != lang.code }
        } else {
            pinned + lang.code
        }
        refreshLangList()
    }

    /** Picker search header: ‹ + field + clear. */
    private fun buildLangPickerHeader(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46))
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }
        row.addView(IconView(
            this, Icon.CHEVRON_LEFT, palette.keyText,
                PanelMetrics.PANEL_ICON_DP
        ).apply {
            contentDescription = "Back to Translate"
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(42))
            attachPressEffect(this)
            setOnClickListener { feedback(); closeLangPicker() }
        })
        val field = EditText(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            textSize = 14.5f
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            showSoftInputOnFocus = false
            isFocusable = true
            isFocusableInTouchMode = true
            isCursorVisible = true
            background = rounded(palette.keyBackground, 21, palette.outline)
            setPadding(dp(14), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
        }
        attachTapCursor(field) { offset ->
            setSearchEdit(SearchField.LANG,
                CaptureCursorLogic.Edit(langQuery, offset, offset))
        }
        langSearchField = field
        field.requestFocus()
        row.addView(field)
        row.addView(IconView(
            this, Icon.CLOSE, palette.mutedText,
                PanelMetrics.PANEL_ICON_DP
        ).apply {
            contentDescription = "Clear search"
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(42))
            visibility = View.INVISIBLE
            attachPressEffect(this)
            setOnClickListener {
                feedback()
                setSearchQuery(SearchField.LANG, "")
                updateLangSearchField()
                refreshLangList()
            }
        }.also { it.tag = "lang_clear" })
        updateLangSearchField()
        return row
    }

    private fun updateLangSearchField() {
        langSearchField?.apply {
            val sideName = if (langPickerSide == 0) "from" else "to"
            hint = "Translate $sideName…"
            setHintTextColor(palette.mutedText)
            if (text.toString() != langQuery) {
                setText(langQuery)
                val (from, to) = searchSelection(SearchField.LANG)
                setSelection(from, to)
            }
            setTextColor(palette.keyText)
            (parent as? ViewGroup)?.let { row ->
                for (i in 0 until row.childCount) {
                    val child = row.getChildAt(i)
                    if (child.tag == "lang_clear") {
                        child.visibility =
                            if (langQuery.isEmpty()) View.INVISIBLE else View.VISIBLE
                    }
                }
            }
        }
    }

    private fun openTranslateSettings() {
        translateCapture = false
        translateCursorPosition = null
        clearTranslateMyanmarState()
        translateCapturePreview = null
        translateCaptureCount = null
        refreshToolbar()
        showPanel(Panel.KEYBOARD)
        openSettings("Offline Translation")
    }

    private fun offlineLanguages(): List<TranslateLanguage> {
        if (!NllbModelManager.isInstalled(this)) {
            return listOf(TranslateLanguages.byCode("en"), TranslateLanguages.byCode("my"))
        }
        return try {
            TranslationLogic.supportedLanguages(
                NllbOfflineTranslationEngine.supportedLanguageTags(this)
            ).ifEmpty {
                listOf(TranslateLanguages.byCode("en"), TranslateLanguages.byCode("my"))
            }
        } catch (_: Exception) {
            listOf(TranslateLanguages.byCode("en"), TranslateLanguages.byCode("my"))
        }
    }

    private fun offlineLanguageCodes(): Set<String> =
        offlineLanguages().map { it.code }.toSet()

    /**
     * Ordered picker items for the current query. Searching: flat
     * matches, pinned first. Not searching: Detect (source only),
     * pinned, recent, then all — de-duplicated (sections are drawn
     * by [fillLangList] using the same ordering rules).
     */
    private fun langPickerItems(): List<TranslateLanguage> {
        val side = langPickerSide ?: return emptyList()
        val offline = prefs.translateMode != "online"
        // When NLLB is installed, this list includes every language token
        // discovered in tokenizer.json, including NLLB-only ISO-639-3 codes.
        val languages = if (offline) offlineLanguages() else TranslateLanguages.all
        if (langQuery.isNotBlank()) {
            val query = langQuery.trim().lowercase()
            val pinned = prefs.translatePinned.toSet()
            return languages.filter {
                it.english.lowercase().contains(query) ||
                    it.native.lowercase().contains(query) ||
                    it.code.lowercase() == query ||
                    it.code.lowercase().startsWith(query)
            }.sortedWith(
                compareByDescending<TranslateLanguage> { it.code in pinned }
                    .thenBy { it.english.lowercase() }
            )
        }
        val out = LinkedHashMap<String, TranslateLanguage>()
        if (side == 0) out[TranslateLanguage.AUTO_CODE] = TranslateLanguage.AUTO
        prefs.translatePinned.forEach { code ->
            languages.firstOrNull { it.code == code }?.let { out[code] = it }
        }
        prefs.translateRecent.forEach { code ->
            if (code !in out) {
                languages.firstOrNull { it.code == code }?.let { out[code] = it }
            }
        }
        languages.forEach {
            if (it.code !in out) out[it.code] = it
        }
        return out.values.toList()
    }

    private fun refreshLangList() {
        val box = langListBox ?: return
        if (langPickerSide == null) return
        val scroll = box.parent as? ScrollView
        val y = scroll?.scrollY ?: 0
        fillLangList(box)
        if (y > 0) scroll?.post { scroll.scrollTo(0, y) }
    }

    private fun fillLangList(box: LinearLayout) {
        box.removeAllViews()
        val side = langPickerSide ?: return
        val selectedCode = if (side == 0) prefs.translateSource
            else prefs.translateTarget
        val pinned = prefs.translatePinned
        val recent = prefs.translateRecent
        val searching = langQuery.isNotBlank()
        val items = langPickerItems()
        if (items.isEmpty()) {
            box.addView(gifStatus("No language found for \"$langQuery\"."))
            return
        }
        var section = ""
        for (lang in items) {
            val langSection = when {
                searching -> ""
                lang.code == TranslateLanguage.AUTO_CODE -> ""
                lang.code in pinned -> "Pinned"
                lang.code in recent -> "Recent"
                else -> "All languages"
            }
            if (langSection.isNotEmpty() && langSection != section) {
                section = langSection
                box.addView(TextView(this).apply {
                    text = section
                    textSize = 12f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setTextColor(palette.mutedText)
                    setPadding(dp(14), dp(PanelMetrics.LANG_SECTION_PAD_TOP_DP), dp(14), dp(1))
                })
            }
            box.addView(langRow(lang, lang.code == selectedCode,
                lang.code in pinned))
        }
    }

    private fun langRow(
        lang: TranslateLanguage, selected: Boolean, pinned: Boolean
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(PanelMetrics.LANG_ROW_DP))
            setPadding(dp(14), 0, dp(2), 0)
            if (selected) background = rounded(palette.accentContainer, 12)
            attachPressEffect(this)
            setOnClickListener { feedback(); pickLanguage(lang) }
        }
        val labels = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        labels.addView(TextView(this).apply {
            text = lang.native + if (selected) "  ✓" else ""
            textSize = PanelMetrics.LANG_TITLE_SP
            setTextColor(palette.keyText)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        })
        labels.addView(TextView(this).apply {
            text = if (lang.code == TranslateLanguage.AUTO_CODE)
                "Detect language" else "${lang.english} · ${lang.code}"
            textSize = PanelMetrics.LANG_SUB_SP
            setTextColor(palette.mutedText)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        })
        row.addView(labels)
        if (lang.code != TranslateLanguage.AUTO_CODE) {
            row.addView(IconView(
                this, Icon.PUSH_PIN,
                if (pinned) palette.accent else palette.mutedText,
                PanelMetrics.PANEL_ICON_DP
            ).apply {
                // Unpinned pin is faded; pinned is full-strength.
                alpha = if (pinned) 1f else 0.4f
                contentDescription =
                    if (pinned) "Unpin ${lang.english}" else "Pin ${lang.english}"
                layoutParams = LinearLayout.LayoutParams(
                    dp(PanelMetrics.LANG_PIN_DP),
                    dp(PanelMetrics.LANG_PIN_DP))
                attachPressEffect(this)
                setOnClickListener { feedback(); togglePinLanguage(lang) }
            })
        }
        return row
    }

    /** Opens a focused Gboard-style composer; selected host text is prefilled. */
    private fun openTranslateComposer() {
        if (translateBusy) return
        val selected = currentInputConnection?.getSelectedText(0)?.toString()
        clearTranslateMyanmarState()
        translateInput = selected?.takeIf { it.isNotBlank() }?.take(2_000) ?: ""
        translateCursorPosition = translateInput.length
        translateResult = null
        translateStatus = ""
        translateCapture = true
        translateCapturePreview = null
        translateCaptureCount = null
        refreshToolbar()
        showPanel(Panel.TRANSLATE)
        updateSuggestionsSoon()
    }

    private fun runTranslate() {
        if (translateBusy) return
        resolveTranslateMyanmarEPending()
        val text = translateInput.trim()
        if (!TranslationLogic.isValidInput(text)) {
            translateStatus = if (text.isBlank()) "Type some text first."
                else "Text is too long. Keep it under 2,000 characters."
            showPanel(Panel.TRANSLATE)
            return
        }

        val onlineMode = prefs.translateMode == "online"
        if (onlineMode && prefs.geminiApiKey.isBlank()) {
            translateResult = null
            translateStatus = "Gemini API key is missing. Open Settings → AI (Gemini) and add your key."
            showPanel(Panel.TRANSLATE)
            return
        }
        if (!onlineMode && !NllbModelManager.isInstalled(this)) {
            translateResult = null
            translateStatus =
                "NLLB-200 is not installed. Open Settings → Offline Translation " +
                "and download the model (about 658 MB), or switch to Online · Gemini."
            showPanel(Panel.TRANSLATE)
            return
        }

        // Resolve the selected languages against the exact tokens in the
        // installed NLLB tokenizer; never guess a model token from an ISO code.
        val sourceCode = if (prefs.translateSource == TranslateLanguage.AUTO_CODE) {
            TranslationLogic.detectSource(text)
        } else prefs.translateSource
        val targetCode = prefs.translateTarget
        val source = TranslateLanguages.byCode(sourceCode).promptName
        val target = TranslateLanguages.byCode(targetCode).promptName
        val tokenizerTags = if (onlineMode) emptySet() else try {
            NllbOfflineTranslationEngine.supportedLanguageTags(this)
        } catch (e: Exception) {
            translateResult = null
            translateStatus = "Could not read the NLLB language list: " +
                (e.message ?: e.javaClass.simpleName)
            showPanel(Panel.TRANSLATE)
            return
        }
        val sourceTag = if (onlineMode) null
            else TranslationLogic.nllbTag(sourceCode, tokenizerTags)
        val targetTag = if (onlineMode) null
            else TranslationLogic.nllbTag(targetCode, tokenizerTags)

        if (!onlineMode && (sourceTag == null || targetTag == null)) {
            translateResult = null
            translateStatus = "This language is not included in the installed NLLB tokenizer. Choose another offline language."
            showPanel(Panel.TRANSLATE)
            return
        }

        translateBusy = true
        translateStatus = if (onlineMode) "Connecting to Google Gemini…" else "Translating offline…"
        translateResult = null
        showPanel(Panel.TRANSLATE)
        val apiKey = prefs.geminiApiKey
        val model = prefs.geminiModel
        val prompt = if (onlineMode) AiClient.translatePrompt(text, source, target) else ""
        val requestId = ++translateRequestGeneration
        val worker = Thread {
            val result = try {
                if (onlineMode) {
                    when (val response = AiClient.generate(apiKey, model, prompt)) {
                        is AiClient.Result.Ok -> response.text
                        is AiClient.Result.Error -> "ERROR:" + response.message
                    }
                } else {
                    NllbOfflineTranslationEngine(this).use { engine ->
                        engine.translate(text, sourceTag!!, targetTag!!)
                    }
                }
            } catch (e: Throwable) {
                "ERROR:" + (e.message ?: e.javaClass.simpleName)
            }
            handler.post {
                if (requestId != translateRequestGeneration) return@post
                translateThread = null
                translateBusy = false
                if (result.startsWith("ERROR:")) {
                    translateResult = null
                    translateStatus = result.removePrefix("ERROR:")
                } else if (result.isBlank()) {
                    translateResult = null
                    translateStatus = "No translation was returned. Try a shorter sentence."
                } else {
                    translateResult = result
                    translateStatus = if (onlineMode)
                        "Google Gemini · Online"
                    else "NLLB-200 · On this device"
                }
                if (panel == Panel.TRANSLATE && langPickerSide == null) {
                    showPanel(Panel.TRANSLATE)
                }
            }
        }
        translateThread = worker
        worker.start()
    }

    // -------------------------------------------------------------------- GIF
    /**
     * GIF tab inside the emoji panel: trending + search via GIPHY
     * (built-in key; Settings → GIF can override). Tap inserts the
     * GIF with commitContent when the editor accepts image/gif; otherwise
     * it is copied to the clipboard (paste where supported) and a
     * long-press shares it.
     */
    private fun buildGifContent(searchMode: Boolean = false): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = true
            clipToPadding = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = dp(2)
            }
        }
        if (prefs.effectiveGifApiKey.isBlank()) {
            container.addView(TextView(this).apply {
                text = "GIF search needs a GIPHY API key. Add it in " +
                    "Settings → GIF."
                textSize = 14f
                setTextColor(palette.mutedText)
                setPadding(dp(14), dp(16), dp(14), dp(8))
            })
            container.addView(iconChip(Icon.GEAR, "Open Settings") { openSettings() })
            return container
        }

        val cacheKey = gifQuery.trim().lowercase()
        if (gifLoadedFor != cacheKey && gifLoadingFor != cacheKey) loadGifs(cacheKey)
        when {
            gifLoading && gifLoadedFor != cacheKey ->
                container.addView(gifStatus("Loading GIFs…"))
            gifError.isNotEmpty() && gifItems.isEmpty() -> {
                container.addView(gifStatus(gifError))
                container.addView(iconChip(Icon.REFRESH, "Retry") {
                    gifError = ""
                    gifLoadedFor = null
                    showPanel(Panel.EMOJI)
                })
            }
            gifItems.isEmpty() ->
                container.addView(gifStatus("No GIFs found."))
            else -> {
                container.addView(buildGifMasonry(gifItems, paginate = true))
            }
        }
        container.addView(TextView(this).apply {
            gifFooter = this
            text = gifFooterText()
            tag = "gif_footer"
            textSize = 11f
            setTextColor(palette.mutedText)
            gravity = Gravity.CENTER
            setPadding(0, dp(3), 0, dp(3))
        })
        return container
    }

    private fun buildRecentGifContent(): View {
        val items = gifRecents.all()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        if (items.isEmpty()) {
            content.addView(gifStatus("No recently used GIFs yet. Insert a GIF and it will appear here."))
            return content
        }
        content.addView(buildGifMasonry(items))
        content.addView(TextView(this).apply {
            text = GifClient.attribution() + " · tap to insert · long-press to share"
            textSize = 11f
            setTextColor(palette.mutedText)
            gravity = Gravity.CENTER
            setPadding(0, dp(3), 0, dp(3))
        })
        return content
    }

    /**
     * v2.18 masonry: 3 columns, each cell height = column width x the
     * GIF's own aspect ratio, so the GIF fills its cell exactly — no
     * letterbox space, no crop. Height is set from the measured width
     * (exact in docked and floating), and re-set if the width changes.
     */
    private fun buildGifMasonry(items: List<GifClient.GifItem>, paginate: Boolean = false): View {
        val columnsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val ratios = items.map { GifMasonryLogic.ratio(it.width, it.height) }
        val assignment = GifMasonryLogic.assignColumns(ratios)
        val columns = mutableListOf<LinearLayout>()
        for (columnItems in assignment) {
            val column = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            for (index in columnItems) column.addView(gifCell(items[index]))
            columns.add(column)
            columnsRow.addView(column)
        }
        if (paginate) {
            gifColumns = columns
            gifColumnLoads = FloatArray(columns.size) { c ->
                assignment[c].sumOf { ratios[it].toDouble() }.toFloat()
            }
        }
        return ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = true
            setPadding(0, dp(4), 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(columnsRow)
            if (paginate) {
                setOnScrollChangeListener { _, _, scrollY, _, _ ->
                    val child = getChildAt(0) ?: return@setOnScrollChangeListener
                    val remaining = child.height - (scrollY + height)
                    if (remaining < dp(600)) loadMoreGifs()
                }
                // Short content that fits without scrolling still
                // loads the next page until it can scroll / ends.
                post {
                    val child = getChildAt(0)
                    if (child != null && child.height <= height) loadMoreGifs()
                }
            }
        }
    }

    private fun gifCell(item: GifClient.GifItem): ImageView =
        ImageView(this).apply {
            // Cell aspect == GIF aspect, so FIT_CENTER fills it fully.
            scaleType = ImageView.ScaleType.FIT_CENTER
            clipToOutline = true
            background = rounded(palette.keyBackground, 10, palette.outline)
            contentDescription =
                "${item.title}. Tap to insert; long-press to share."
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(PanelMetrics.GIF_CELL_DP)
            ).apply {
                val m = dp(PanelMetrics.GRID_CELL_MARGIN_DP)
                setMargins(m, m, m, m)
            }
            addOnLayoutChangeListener { view, left, _, right, _, oldLeft, _, oldRight, _ ->
                val w = right - left
                if (w > 0 && w != oldRight - oldLeft) {
                    val h = GifMasonryLogic.cellHeightPx(w, item.width, item.height)
                    if (h > 0 && view.layoutParams.height != h) {
                        view.layoutParams = view.layoutParams.apply { height = h }
                    }
                }
            }
            loadGifPreview(this, item)
            attachPressEffect(this)
            setOnClickListener {
                feedback()
                insertGif(item)
            }
            setOnLongClickListener {
                feedback()
                shareGif(item)
                true
            }
        }

    private fun gifStatus(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 14f
        setTextColor(palette.mutedText)
        setPadding(dp(14), dp(16), dp(14), dp(8))
    }

    private fun submitGifSearch() {
        gifSearchMode = false
        gifSearchCapture = false
        setSearchQuery(SearchField.GIF, gifQuery.trim())
        gifLoadedFor = null
        handler.removeCallbacks(gifSearchDebounce)
        emojiCategory = -4
        showPanel(Panel.EMOJI)
    }

    private fun gifHasMore(): Boolean = GifPaginationLogic.hasMore(
        gifNextOffset - gifLastCount, gifLastCount,
        gifTotalCount, gifItems.size)

    private fun gifFooterText(): String = when {
        gifLoadingMore -> "Loading more GIFs…"
        gifHasMore() -> GifClient.attribution() +
            " · scroll for more · tap to insert"
        else -> GifClient.attribution() +
            " · tap to insert · long-press to share"
    }

    private fun loadMoreGifs() {
        val cacheKey = gifLoadedFor ?: return
        if (gifLoading || gifLoadingMore || !gifHasMore()) return
        if (cacheKey != gifQuery.trim().lowercase()) return
        val requestId = gifRequestId
        val offset = gifNextOffset
        gifLoadingMore = true
        gifFooter?.text = gifFooterText()
        val key = prefs.effectiveGifApiKey
        val query = gifQuery
        Thread {
            try {
                val page = GifClient.fetchPage(key, query, offset)
                handler.post {
                    if (requestId != gifRequestId) return@post
                    gifLoadingMore = false
                    val before = gifItems.size
                    gifItems = GifPaginationLogic.appendUnique(
                        gifItems, page.items) { it.id }
                    gifTotalCount = page.totalCount
                    gifLastCount = page.count
                    gifNextOffset = GifPaginationLogic.nextOffset(
                        page.offset, page.count)
                    val added = gifItems.drop(before)
                    val columns = gifColumns
                    if (added.isNotEmpty() && columns != null &&
                        columns.all { it.parent != null }) {
                        // Append in place: scroll position untouched.
                        for (item in added) {
                            var best = 0
                            for (c in columns.indices) {
                                if (gifColumnLoads[c] < gifColumnLoads[best]) best = c
                            }
                            columns[best].addView(gifCell(item))
                            gifColumnLoads[best] +=
                                GifMasonryLogic.ratio(item.width, item.height)
                        }
                        gifFooter?.text = gifFooterText()
                    } else if (panel == Panel.EMOJI && emojiCategory == -4) {
                        showPanel(Panel.EMOJI)
                    }
                }
            } catch (e: Exception) {
                handler.post {
                    if (requestId != gifRequestId) return@post
                    gifLoadingMore = false
                    // Keep shown GIFs; scrolling again retries.
                    gifFooter?.text = gifFooterText()
                }
            }
        }.start()
    }

    private fun loadGifs(cacheKey: String) {
        val requestId = ++gifRequestId
        gifLoading = true
        gifLoadingFor = cacheKey
        gifLoadingMore = false
        gifNextOffset = 0
        gifTotalCount = 0
        gifLastCount = 0
        gifError = ""
        val key = prefs.effectiveGifApiKey
        val query = gifQuery
        Thread {
            try {
                val page = GifClient.fetchPage(key, query, offset = 0)
                handler.post {
                    if (requestId != gifRequestId) return@post
                    gifLoading = false
                    gifLoadingFor = null
                    gifItems = page.items
                    gifTotalCount = page.totalCount
                    gifLastCount = page.count
                    gifNextOffset = GifPaginationLogic.nextOffset(
                        page.offset, page.count)
                    gifLoadedFor = cacheKey
                    if (panel == Panel.EMOJI && emojiCategory == -4) {
                        showPanel(Panel.EMOJI)
                    }
                }
            } catch (e: Exception) {
                handler.post {
                    if (requestId != gifRequestId) return@post
                    gifLoading = false
                    gifLoadingFor = null
                    gifItems = emptyList()
                    gifError = e.message ?: "GIF load failed."
                    gifLoadedFor = cacheKey
                    if (panel == Panel.EMOJI && emojiCategory == -4) {
                        showPanel(Panel.EMOJI)
                    }
                }
            }
        }.start()
    }

    /** Animated preview (API 28+), static first frame below that. */
    private fun loadGifPreview(view: ImageView, item: GifClient.GifItem) {
        val cached = synchronized(gifPreviewCache) { gifPreviewCache[item.previewUrl] }
        if (cached != null) {
            setGifDrawable(view, cached)
            return
        }
        Thread {
            try {
                val bytes = GifClient.downloadBytes(item.previewUrl)
                synchronized(gifPreviewCache) {
                    gifPreviewCache[item.previewUrl] = bytes
                    while (gifPreviewCache.size > 30) {
                        gifPreviewCache.remove(gifPreviewCache.keys.first())
                    }
                }
                handler.post { setGifDrawable(view, bytes) }
            } catch (e: Exception) {
                // Preview is best-effort; the cell stays blank.
            }
        }.start()
    }

    private fun setGifDrawable(view: ImageView, bytes: ByteArray) {
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                val drawable = ImageDecoder.decodeDrawable(
                    ImageDecoder.createSource(ByteBuffer.wrap(bytes)))
                view.setImageDrawable(drawable)
                (drawable as? AnimatedImageDrawable)?.start()
            } else {
                view.setImageBitmap(
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
            }
        } catch (e: Exception) {
            // Corrupt preview: leave the placeholder background.
        }
    }

    private fun gifFile(item: GifClient.GifItem): File {
        val safeId = item.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
        // Unique name per send + filesDir: reusing one cacheDir URI let
        // receiving apps serve a cached still frame / lose the file.
        val dir = File(filesDir, "gifs").apply { mkdirs() }
        dir.listFiles()?.sortedBy { it.lastModified() }
            ?.dropLast(20)?.forEach { it.delete() }
        return File(dir, "${safeId}_${System.currentTimeMillis()}.gif")
    }

    private fun gifUri(file: File): Uri = Uri.Builder()
        .scheme("content")
        .authority("$packageName.gifprovider")
        .appendPath(file.name)
        .build()

    /**
     * Downloads the full GIF, then commitContent(image/gif) when the
     * editor advertises image support; otherwise copies the GIF URI to
     * the clipboard so it can be pasted where supported.
     */
    private fun insertGif(item: GifClient.GifItem) {
        Toast.makeText(this, "Downloading GIF…", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val file = GifClient.downloadAnimated(item, gifFile(item))
                handler.post {
                    gifRecents.add(item)
                    val uri = gifUri(file)
                    val ic = currentInputConnection
                    val mimeTypes = currentInputEditorInfo?.contentMimeTypes
                        ?: emptyArray()
                    val supported = mimeTypes.any {
                        it == "image/gif" || it == "image/*" || it == "*/*"
                    }
                    // Explicit read grant for the editor app, on top of
                    // the commitContent flag.
                    currentInputEditorInfo?.packageName?.let { pkg ->
                        runCatching {
                            grantUriPermission(pkg, uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    }
                    val inserted = supported && ic != null && ic.commitContent(
                        InputContentInfo(
                            uri,
                            ClipDescription(item.title, arrayOf("image/gif")),
                            null
                        ),
                        if (Build.VERSION.SDK_INT >= 25)
                            android.view.inputmethod.InputConnection
                                .INPUT_CONTENT_GRANT_READ_URI_PERMISSION
                        else 0,
                        null
                    )
                    if (inserted) {
                        showPanel(Panel.KEYBOARD)
                    } else {
                        val cm = getSystemService(ClipboardManager::class.java)
                        cm?.setPrimaryClip(
                            ClipData.newUri(contentResolver, item.title, uri))
                        showRichContentFallback("Copied GIF — paste manually")
                    }
                }
            } catch (e: Exception) {
                handler.post {
                    Toast.makeText(
                        this, e.message ?: "GIF download failed",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }.start()
    }

    private fun shareGif(item: GifClient.GifItem) {
        Toast.makeText(this, "Downloading GIF…", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val file = GifClient.downloadAnimated(item, gifFile(item))
                handler.post {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "image/gif"
                        putExtra(Intent.EXTRA_STREAM, gifUri(file))
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(Intent.createChooser(intent, "Share GIF")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            } catch (e: Exception) {
                handler.post {
                    Toast.makeText(
                        this, e.message ?: "GIF download failed",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }.start()
    }

    // --------------------------------------------------------------------- AI
    private fun buildAiPanel(): View {
        // In dark themes the AI panel consumes the same shared palette
        // as every other toolbar surface. In light mode it keeps its
        // intentionally dark standalone appearance.
        val aiBg = if (palette.dark) palette.background else LinkaDarkColors.BACKGROUND
        val aiSurface = if (palette.dark) palette.keyBackground else LinkaDarkColors.SURFACE
        val aiSurfaceRaised = if (palette.dark) palette.specialKeyBackground
            else LinkaDarkColors.SURFACE_RAISED
        val aiBorder = if (palette.dark) palette.outline else LinkaDarkColors.BORDER
        val aiText = if (palette.dark) palette.keyText else LinkaDarkColors.TEXT
        val aiMuted = if (palette.dark) palette.mutedText else LinkaDarkColors.MUTED
        val aiAccent = if (palette.dark) palette.accent else LinkaDarkColors.ACCENT
        val aiAccentSurface = if (palette.dark) palette.accentContainer
            else LinkaDarkColors.ACCENT_SURFACE
        val aiAccentText = if (palette.dark) palette.onAccentContainer
            else LinkaDarkColors.ACCENT_TEXT
        val aiOnAccent = if (palette.dark) palette.onAccent else LinkaDarkColors.ON_ACCENT

        fun aiIconButton(icon: Icon, description: String, onClick: () -> Unit): View =
            IconView(this, icon, aiText, PanelMetrics.PANEL_ICON_DP).apply {
                contentDescription = description
                background = rounded(aiSurfaceRaised, 14, aiBorder)
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
                    .apply { setMargins(dp(3), 0, dp(3), 0) }
                attachPressEffect(this)
                setOnClickListener { feedback(); onClick() }
            }

        fun aiTextButton(label: String, primary: Boolean = false,
                         onClick: () -> Unit): TextView = TextView(this).apply {
            text = label
            contentDescription = label
            textSize = 13f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(if (primary) aiOnAccent else aiText)
            background = rounded(if (primary) aiAccent else aiSurfaceRaised, 13,
                if (primary) aiAccent else aiBorder)
            minHeight = dp(42)
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
                .apply { setMargins(dp(3), dp(2), dp(3), dp(2)) }
            isEnabled = !aiBusy
            alpha = if (isEnabled) 1f else 0.55f
            attachPressEffect(this)
            setOnClickListener { feedback(); onClick() }
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(aiBg)
        }

        // Compact top bar: title, provider state, Settings and close.
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(4), dp(8), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(PanelMetrics.AI_HEADER_H_DP))
            contentDescription = "AI Assistant panel header"
        }
        header.addView(IconView(this, Icon.SPARKLE, aiAccent,
                PanelMetrics.PANEL_ICON_DP).apply {
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(36))
        })
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                .apply { setMargins(dp(4), 0, dp(4), 0) }
        }
        heading.addView(TextView(this).apply {
            text = "AI Assistant"
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(aiText)
        })
        heading.addView(TextView(this).apply {
            text = if (prefs.geminiApiKey.isBlank())
                "Emoji works offline · Gemini setup needed"
            else "CLOUD · Google Gemini · text sent when an AI action runs"
            textSize = 10.5f
            setTextColor(aiMuted)
        })
        header.addView(heading)
        header.addView(aiIconButton(Icon.GEAR, "AI Settings") { openSettings("AI (Gemini)") })
        header.addView(aiIconButton(Icon.CLOSE, "Back to keyboard") {
            aiToneExpanded = false
            showPanel(Panel.KEYBOARD)
        })
        container.addView(header)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(PanelMetrics.AI_CONTENT_PAD_DP), dp(2),
                dp(PanelMetrics.AI_CONTENT_PAD_DP), dp(8))
        }

        val editor = currentInputConnection
        val selectedPreview = editor?.getSelectedText(0)?.toString()?.trim().orEmpty()
        val typedPreview = editor?.getTextBeforeCursor(180, 0)?.toString()
            ?.trim()?.takeLast(180).orEmpty()
        val previewText = selectedPreview.ifEmpty { typedPreview }

        // Small context card instead of the old large preview block.
        val contextCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(aiSurface, 14, aiBorder)
            setPadding(dp(11), dp(8), dp(11), dp(9))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { setMargins(dp(2), dp(3), dp(2), dp(7)) }
        }
        val contextHeading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        contextHeading.addView(TextView(this).apply {
            text = if (selectedPreview.isNotEmpty()) "SELECTED TEXT" else "TEXT CONTEXT"
            textSize = 10f
            letterSpacing = 0.08f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(aiAccent)
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        contextHeading.addView(TextView(this).apply {
            text = if (previewText.isEmpty()) "WAITING FOR TEXT"
                else if (selectedPreview.isNotEmpty()) "SELECTION" else "BEFORE CURSOR"
            textSize = 9f
            letterSpacing = 0.04f
            setTextColor(aiMuted)
        })
        contextCard.addView(contextHeading)
        contextCard.addView(TextView(this).apply {
            text = previewText.ifEmpty {
                "Select text or place the cursor after a message in the app."
            }
            textSize = 13f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(if (previewText.isEmpty()) aiMuted else aiText)
            setPadding(0, dp(5), 0, 0)
            isFocusable = false
            isClickable = false
            isLongClickable = false
            setTextIsSelectable(false)
        })
        content.addView(contextCard)

        // Horizontal action rail: one compact row, no bulky 2x3 grid.
        content.addView(TextView(this).apply {
            text = "TOOLS"
            textSize = 10f
            letterSpacing = 0.1f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(aiMuted)
            setPadding(dp(4), dp(2), dp(4), dp(4))
        })
        val actions = listOf(
            "reply_suggestion" to "Reply suggestions",
            "enhance_prompt" to "Enhance prompt ✨",
            "rewrite" to "Rewrite",
            "professional" to "Professional",
            "grammar" to "Fix grammar",
            "shorten" to "Shorten",
            "translate" to "Translate",
            "summarize" to "Summarize",
            "emoji" to "Emoji ✨"
        )
        val actionRail = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        for ((action, label) in actions) {
            actionRail.addView(TextView(this).apply {
                text = label
                contentDescription = label
                isSingleLine = true
                textSize = PanelMetrics.AI_ACTION_SP
                gravity = Gravity.CENTER
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(aiText)
                background = rounded(aiSurfaceRaised,
                    PanelMetrics.AI_ACTION_RADIUS_DP, aiBorder)
                minimumWidth = dp(PanelMetrics.AI_ACTION_MIN_W_DP)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(PanelMetrics.AI_ACTION_H_DP))
                    .apply { setMargins(dp(3), 0, dp(3), 0) }
                isEnabled = !aiBusy
                alpha = if (isEnabled) 1f else 0.5f
                attachPressEffect(this)
                setOnClickListener { feedback(); runAi(action) }
            })
        }
        content.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(dp(1), 0, dp(1), dp(5))
            addView(actionRail)
        })

        // Tone picker is collapsed by default; expand only when needed.
        val selectedTone = AiClient.toneById(prefs.aiTone)
        val toneHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(aiSurface, 12, aiBorder)
            setPadding(dp(11), 0, dp(10), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(PanelMetrics.AI_TONE_HEADER_H_DP))
                .apply { setMargins(dp(2), dp(2), dp(2), dp(5)) }
            isEnabled = !aiBusy
            alpha = if (isEnabled) 1f else 0.55f
            attachPressEffect(this)
            setOnClickListener {
                if (!aiBusy) {
                    feedback()
                    aiToneExpanded = !aiToneExpanded
                    showPanel(Panel.AI)
                }
            }
        }
        toneHeader.addView(TextView(this).apply {
            text = "Tone"
            textSize = 12f
            setTextColor(aiMuted)
        })
        toneHeader.addView(TextView(this).apply {
            text = selectedTone.label
            textSize = 12.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(aiAccent)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                .apply { setMargins(dp(8), 0, dp(8), 0) }
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        toneHeader.addView(TextView(this).apply {
            text = if (aiToneExpanded) "−" else "+"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(aiAccent)
            contentDescription = if (aiToneExpanded)
                "Collapse tone choices" else "Expand tone choices"
        })
        content.addView(toneHeader)

        if (aiToneExpanded) {
            val toneRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            var selectedChip: View? = null
            for (tone in AiClient.tones) {
                val selected = tone.id == prefs.aiTone
                toneRow.addView(TextView(this).apply {
                    text = tone.label
                    contentDescription = "Tone: ${tone.label}"
                    isSingleLine = true
                    textSize = PanelMetrics.AI_TONE_CHIP_SP
                    gravity = Gravity.CENTER
                    setPadding(dp(PanelMetrics.AI_TONE_CHIP_PAD_H_DP), 0,
                        dp(PanelMetrics.AI_TONE_CHIP_PAD_H_DP), 0)
                    setTextColor(if (selected) aiOnAccent else aiText)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    background = rounded(if (selected) aiAccent else aiSurfaceRaised,
                        PanelMetrics.AI_TONE_CHIP_RADIUS_DP,
                        if (selected) aiAccent else aiBorder)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(PanelMetrics.AI_TONE_CHIP_H_DP))
                        .apply { setMargins(dp(2), dp(2), dp(2), dp(4)) }
                    isEnabled = !aiBusy
                    alpha = if (isEnabled) 1f else 0.5f
                    attachPressEffect(this)
                    setOnClickListener {
                        feedback()
                        prefs.aiTone = tone.id
                        aiToneExpanded = false
                        showPanel(Panel.AI)
                    }
                    if (selected) selectedChip = this
                })
            }
            content.addView(HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                setPadding(dp(2), 0, dp(2), 0)
                addView(toneRow)
                post {
                    selectedChip?.let { chip ->
                        scrollTo(maxOf(0, chip.left - dp(12)), 0)
                    }
                }
            })
        }

        val statusText = when {
            aiStatus.isNotEmpty() -> aiStatus
            prefs.geminiApiKey.isBlank() ->
                "Gemini key needed for writing tools. Emoji suggestions work offline."
            else -> "Select text, then choose a tool above."
        }
        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(if (aiBusy) aiAccentSurface else aiSurface,
                PanelMetrics.AI_STATUS_RADIUS_DP,
                if (aiBusy) aiAccentSurface else aiBorder)
            setPadding(dp(11), dp(8), dp(8), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { setMargins(dp(2), dp(3), dp(2), dp(5)) }
        }
        statusCard.addView(TextView(this).apply {
            text = statusText
            textSize = PanelMetrics.AI_STATUS_SP
            setTextColor(if (aiBusy) aiAccentText else aiMuted)
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (prefs.geminiApiKey.isBlank()) {
            statusCard.addView(TextView(this).apply {
                text = "SET UP"
                textSize = 10f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(aiAccent)
                background = rounded(aiAccentSurface, 10)
                setPadding(dp(9), dp(7), dp(9), dp(7))
                attachPressEffect(this)
                setOnClickListener { feedback(); openSettings("AI (Gemini)") }
            })
        }
        if (aiBusy) {
            statusCard.addView(TextView(this).apply {
                text = "CANCEL"
                textSize = 10f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(aiAccent)
                background = rounded(aiAccentSurface, 10)
                setPadding(dp(9), dp(7), dp(9), dp(7))
                isClickable = true
                setOnClickListener {
                    aiRequestGeneration++
                    aiRequestThread?.interrupt()
                    aiRequestThread = null
                    aiBusy = false
                    aiStatus = "Request cancelled."
                    showPanel(Panel.AI)
                }
            })
        }
        content.addView(statusCard)

        if (aiEmojis.isNotEmpty()) {
            val emojiRail = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            for (emoji in aiEmojis) {
                emojiRail.addView(TextView(this).apply {
                    text = emojiDisplayText(emoji)
                    textSize = 23f
                    typeface = emojiTypeface() ?: Typeface.DEFAULT
                    gravity = Gravity.CENTER
                    background = rounded(aiSurfaceRaised, 12, aiBorder)
                    layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
                        .apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }
                    attachPressEffect(this)
                    setOnClickListener {
                        feedback()
                        commit(emoji)
                        emojiRecents.add(emoji)
                    }
                })
            }
            content.addView(HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(emojiRail)
            })
            val insertAll = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            insertAll.addView(aiTextButton("Insert all emoji", primary = true) {
                commit(aiEmojis.joinToString(" "))
                aiEmojis.forEach { emojiRecents.add(it) }
            })
            content.addView(insertAll)
        }

        if (aiReplySuggestions.isNotEmpty()) {
            content.addView(TextView(this).apply {
                text = "CHOOSE A REPLY"
                textSize = 10f
                letterSpacing = 0.1f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(aiAccent)
                setPadding(dp(4), dp(8), dp(4), dp(3))
            })
            aiReplySuggestions.forEachIndexed { index, suggestion ->
                content.addView(TextView(this).apply {
                    text = suggestion
                    textSize = 14f
                    setLineSpacing(dp(2).toFloat(), 1f)
                    setTextColor(aiText)
                    background = rounded(aiSurface, 14, aiBorder)
                    setPadding(dp(12), dp(11), dp(12), dp(11))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { setMargins(dp(2), dp(3), dp(2), dp(3)) }
                    contentDescription = "Insert reply option ${index + 1}"
                    isEnabled = !aiBusy
                    attachPressEffect(this)
                    setOnClickListener {
                        feedback()
                        commit(suggestion)
                        aiReplySuggestions = emptyList()
                        aiStatus = "Reply inserted."
                        aiResult = null
                        showPanel(Panel.KEYBOARD)
                    }
                })
            }
            content.addView(TextView(this).apply {
                text = "Tap a reply to insert it into the message field."
                textSize = 11f
                setTextColor(aiMuted)
                setPadding(dp(4), dp(3), dp(4), dp(5))
            })
        }

        aiResult?.let { result ->
            content.addView(TextView(this).apply {
                text = "RESULT"
                textSize = 10f
                letterSpacing = 0.1f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(aiAccent)
                setPadding(dp(4), dp(8), dp(4), dp(3))
            })
            content.addView(TextView(this).apply {
                text = result
                textSize = 14.5f
                setLineSpacing(dp(2).toFloat(), 1f)
                setTextColor(aiText)
                background = rounded(aiSurface, 14, aiBorder)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { setMargins(dp(2), dp(2), dp(2), dp(5)) }
            })
            val resultActions = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            resultActions.addView(aiTextButton("Insert", primary = true) {
                commit(result)
                aiResult = null
                aiToneExpanded = false
                showPanel(Panel.KEYBOARD)
            })
            resultActions.addView(aiTextButton("Replace") {
                replaceWithAiResult(result)
            })
            resultActions.addView(aiTextButton("Discard") {
                aiResult = null
                aiStatus = ""
                showPanel(Panel.AI)
            })
            content.addView(resultActions)
        }

        container.addView(ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isFillViewport = true
            isSmoothScrollingEnabled = true
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            addView(content)
        })
        return container
    }

    private fun runAi(action: String) {
        if (aiBusy) return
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
        if (action == "emoji" && prefs.geminiApiKey.isBlank()) {
            // Offline keyword fallback — emoji suggest works with no key.
            aiEmojis = AiClient.localEmojis(aiSourceText)
            aiResult = null
            aiStatus = "Emoji for your text (offline) — tap to insert:"
            showPanel(Panel.AI)
            return
        }
        if (prefs.geminiApiKey.isBlank()) {
            aiStatus = "No API key yet — tap Settings above and paste your Gemini key."
            showPanel(Panel.AI)
            return
        }
        aiBusy = true
        aiStatus = if (action == "reply_suggestion") "Writing reply options…" else "Thinking…"
        aiResult = null
        aiEmojis = emptyList()
        aiReplySuggestions = emptyList()
        showPanel(Panel.AI)
        val apiKey = prefs.geminiApiKey
        val model = prefs.geminiModel
        val prompt = AiClient.promptFor(action, aiSourceText, prefs.aiTone)
        val requestId = ++aiRequestGeneration
        val worker = Thread {
            val result = AiClient.generate(apiKey, model, prompt)
            handler.post {
                if (requestId != aiRequestGeneration) return@post
                aiRequestThread = null
                aiBusy = false
                when (result) {
                    is AiClient.Result.Ok -> {
                        if (action == "reply_suggestion") {
                            val options = result.text.lines()
                                .map { it.trim().replace(Regex("""^[-*•\d.)]+\s*"""), "") }
                                .filter { it.isNotBlank() }
                                .distinct()
                                .take(3)
                            aiReplySuggestions = options
                            aiResult = null
                            aiStatus = if (options.isEmpty()) "No reply suggestions returned."
                                else "Choose a reply to insert:"
                        } else if (action == "emoji") {
                            val parsed = AiClient.parseEmojis(result.text)
                            aiEmojis = parsed.ifEmpty {
                                AiClient.localEmojis(aiSourceText)
                            }
                            aiResult = null
                            aiStatus = "Emoji for your text — tap to insert:"
                        } else {
                            aiResult = result.text
                            aiStatus = if (action == "enhance_prompt")
                                "Prompt enhanced — insert or replace:"
                            else "Done — insert or replace:"
                        }
                    }
                    is AiClient.Result.Error -> {
                        aiResult = null
                        aiReplySuggestions = emptyList()
                        if (action == "emoji") {
                            aiEmojis = AiClient.localEmojis(aiSourceText)
                            aiStatus = "Emoji for your text (offline) — " +
                                "tap to insert:"
                        } else {
                            aiStatus = result.message
                        }
                    }
                }
                if (panel == Panel.AI) showPanel(Panel.AI)
            }
        }
        aiRequestThread = worker
        worker.start()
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
    /**
     * Voice typing. Myanmar requires the offline MBoard/Freococo model
     * from Settings -> Voice; if it is missing, setup opens before
     * recording. English continues through its existing voice pipeline.
     */
    private fun startVoice() {
        if (offlineVoice?.isRunning == true) {
            offlineVoice?.stop()
            return
        }
        if (listening) {
            voiceStopRequested = true
            speechRecognizer?.stopListening()
            return
        }
        if (language == "my" && !VoiceModel.isInstalled(this)) {
            VoiceDiag.record(this,
                "Myanmar voice blocked: model missing (" + VoiceModel.state(this) + ")")
            Toast.makeText(this,
                "Download the Myanmar voice model in Settings → Voice first.",
                Toast.LENGTH_LONG).show()
            openSettings(page = "Voice")
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            voiceStatus = "Microphone permission needed — opening Settings to grant it"
            updateSuggestionsSoon()
            openSettings(requestMic = true)
            return
        }
        if (language == "my") {
            startOfflineVoice()
            return
        }
        // English voice: Android SpeechRecognizer kept failing on this
        // device (recognizer/language-pack errors, no working fallback),
        // so record with the same pipeline as offline Myanmar voice and
        // transcribe with Gemini using the user's own key. Same for
        // Myanmar before the offline model is downloaded. System
        // recognizer remains only when no Gemini key is set.
        if (prefs.geminiApiKey.isNotBlank()) {
            startOfflineVoice(OfflineVoice.GeminiVoice(
                prefs.geminiApiKey, prefs.geminiModel,
                if (language == "my") "my" else "en"))
            return
        }
        if (language == "my") {
            VoiceDiag.record(this,
                "Mic tapped, model missing (${VoiceModel.state(this)}), " +
                "no Gemini key, system voice fallback")
        }
        startSystemVoice(if (language == "my") "my-MM" else "en-US")
    }

    private fun startOfflineVoice(gemini: OfflineVoice.GeminiVoice? = null) {
        voicePartial = ""
        setVoiceActive(true)
        voiceStatus = ""
        updateSuggestionsSoon()
        val voice = OfflineVoice(this, gemini) { event ->
            when (event) {
                is VoiceEvent.Status -> {
                    voiceStatus = event.text
                    updateSuggestionsSoon()
                }
                is VoiceEvent.Draft -> {
                    voicePartial = event.text
                    updateSuggestionsSoon()
                }
                is VoiceEvent.Level -> {
                    voiceLevel = event.level
                    voiceWave?.level = event.level
                }
                is VoiceEvent.Result -> {
                    offlineVoice?.close(); offlineVoice = null
                    setVoiceActive(false)
                    voiceStatus = ""
                    voicePartial = ""
                    commit(event.text + " ")
                    updateSuggestionsSoon()
                }
                is VoiceEvent.Problem -> {
                    offlineVoice?.close(); offlineVoice = null
                    setVoiceActive(false)
                    voiceStatus = event.text
                    voicePartial = ""
                    VoiceDiag.record(this@LinkaKeyboardService, event.text)
                    Toast.makeText(this@LinkaKeyboardService,
                        event.text, Toast.LENGTH_LONG).show()
                    updateSuggestionsSoon()
                    if (event.text.contains("permission", ignoreCase = true)) {
                        openSettings(requestMic = true)
                    }
                }
            }
        }
        offlineVoice?.close()
        offlineVoice = voice
        voice.start()
    }

    private fun startSystemVoice(lang: String) {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            voiceStatus = "Voice recognition not available on this device"
            VoiceDiag.record(this,
                "System voice unavailable: isRecognitionAvailable=false")
            Toast.makeText(this, voiceStatus, Toast.LENGTH_LONG).show()
            return
        }
        val onDevice = android.os.Build.VERSION.SDK_INT >= 31 &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
        // Default (usually Google) recognizer FIRST — it handles en-US
        // out of the box. On-device only as a later attempt: its
        // presence does not guarantee the language pack is downloaded,
        // which is exactly why English voice kept failing.
        voiceAttempts = buildList {
            add(lang to false)
            if (onDevice) add(lang to true)
            if (lang != "en-US") {
                add("en-US" to false)
                if (onDevice) add("en-US" to true)
            }
        }
        voiceAttemptIndex = 0
        voiceStopRequested = false
        startSystemVoiceAttempt()
    }

    private fun startSystemVoiceAttempt() {
        val (lang, useOnDevice) = voiceAttempts[voiceAttemptIndex]
        voiceLangTried = lang
        // Fresh recognizer each attempt: a stale one is a common cause
        // of ERROR_CLIENT / ERROR_RECOGNIZER_BUSY on the second tap.
        speechRecognizer?.destroy()
        val recognizer = try {
            (if (useOnDevice && android.os.Build.VERSION.SDK_INT >= 31)
                SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
            else SpeechRecognizer.createSpeechRecognizer(this)).also {
                it.setRecognitionListener(recognitionListener)
                speechRecognizer = it
            }
        } catch (e: Exception) {
            VoiceDiag.record(this, "Recognizer create failed " +
                "(${if (useOnDevice) "on-device" else "default"} $lang): " +
                "${e.javaClass.simpleName}: ${e.message}")
            if (!tryNextVoiceAttempt()) {
                voiceStatus = "Voice could not start: ${e.message ?: "unknown error"}"
                Toast.makeText(this, voiceStatus, Toast.LENGTH_LONG).show()
            }
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, useOnDevice)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1000L)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        }
        listening = true
        setVoiceActive(true)
        voicePartial = ""
        voiceStatus = ""
        updateSuggestionsSoon()
        VoiceDiag.record(this, "System voice attempt " +
            "${voiceAttemptIndex + 1}/${voiceAttempts.size}: " +
            "${if (useOnDevice) "on-device" else "default"} $lang")
        try {
            recognizer.startListening(intent)
        } catch (e: Exception) {
            listening = false
            VoiceDiag.record(this, "startListening failed " +
                "(${if (useOnDevice) "on-device" else "default"} $lang): " +
                "${e.javaClass.simpleName}: ${e.message}")
            if (!tryNextVoiceAttempt()) {
                setVoiceActive(false)
                voiceStatus = "Voice could not start: ${e.message ?: "unknown error"}"
                Toast.makeText(this, voiceStatus, Toast.LENGTH_LONG).show()
            }
        }
    }

    /** Advances to the next recognizer/language attempt, if any. */
    private fun tryNextVoiceAttempt(): Boolean {
        if (voiceStopRequested) return false
        if (voiceAttemptIndex + 1 >= voiceAttempts.size) return false
        voiceAttemptIndex++
        startSystemVoiceAttempt()
        return true
    }

    private fun voiceErrorName(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "NETWORK_TIMEOUT"
        SpeechRecognizer.ERROR_NETWORK -> "NETWORK"
        SpeechRecognizer.ERROR_AUDIO -> "AUDIO"
        SpeechRecognizer.ERROR_SERVER -> "SERVER"
        SpeechRecognizer.ERROR_CLIENT -> "CLIENT"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "SPEECH_TIMEOUT"
        SpeechRecognizer.ERROR_NO_MATCH -> "NO_MATCH"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "RECOGNIZER_BUSY"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "INSUFFICIENT_PERMISSIONS"
        SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "TOO_MANY_REQUESTS"
        SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> "SERVER_DISCONNECTED"
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "LANGUAGE_NOT_SUPPORTED"
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "LANGUAGE_UNAVAILABLE"
        SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT -> "CANNOT_CHECK_SUPPORT"
        SpeechRecognizer.ERROR_CANNOT_LISTEN_TO_DOWNLOAD_EVENTS ->
            "CANNOT_LISTEN_TO_DOWNLOAD_EVENTS"
        else -> "UNKNOWN"
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onResults(results: Bundle?) {
            listening = false
            setVoiceActive(false)
            voicePartial = ""
            voiceStatus = ""
            val text = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
            if (!text.isNullOrBlank()) {
                VoiceDiag.record(this@LinkaKeyboardService,
                    "System voice OK ($voiceLangTried): ${text.take(40)}")
                commit("$text ")
            } else {
                voiceStatus = "Didn't hear anything — tap mic and speak"
            }
            updateSuggestionsSoon()
        }

        override fun onError(error: Int) {
            listening = false
            val attempt = voiceAttempts.getOrNull(voiceAttemptIndex)
            VoiceDiag.record(this@LinkaKeyboardService,
                "System voice error $error ${voiceErrorName(error)} " +
                "(lang $voiceLangTried, " +
                "${if (attempt?.second == true) "on-device" else "default"}, " +
                "attempt ${voiceAttemptIndex + 1}/${voiceAttempts.size})")
            voicePartial = ""
            // User pressed Stop: the recognizer often answers with
            // ERROR_CLIENT — that is not a failure, show nothing.
            if (voiceStopRequested) {
                voiceStopRequested = false
                setVoiceActive(false)
                voiceStatus = ""
                updateSuggestionsSoon()
                return
            }
            // Recognizer/language-level failures (not "user said
            // nothing"): fall through to the next attempt — e.g.
            // on-device en-US pack missing -> default recognizer,
            // or my-MM unsupported -> English.
            val retryable = error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ||
                error == SpeechRecognizer.ERROR_SERVER ||
                error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED ||
                error == SpeechRecognizer.ERROR_CLIENT ||
                error == SpeechRecognizer.ERROR_NETWORK ||
                error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                error == SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT
            if (retryable && tryNextVoiceAttempt()) return
            setVoiceActive(false)
            voiceStatus = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                    "Didn't hear anything — tap mic and speak"
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                    "Microphone permission needed — opening Settings to grant it"
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                SpeechRecognizer.ERROR_SERVER ->
                    "Voice needs internet on this device — check connection, " +
                        "or download the offline Myanmar model (Settings -> Voice)"
                SpeechRecognizer.ERROR_AUDIO ->
                    "Microphone error — another app may be using it"
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                    "Voice busy — wait a moment and tap mic again"
                SpeechRecognizer.ERROR_CLIENT ->
                    "Voice stopped — tap mic to try again"
                else -> "Voice input error $error ${voiceErrorName(error)} — tap mic to retry"
            }
            updateSuggestionsSoon()
            Toast.makeText(this@LinkaKeyboardService, voiceStatus,
                Toast.LENGTH_LONG).show()
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                openSettings(requestMic = true)
            }
        }

        override fun onReadyForSpeech(params: Bundle?) {
            VoiceDiag.record(this@LinkaKeyboardService,
                "System voice listening ($voiceLangTried)")
            voiceStatus = ""
            updateSuggestionsSoon()
        }
        override fun onBeginningOfSpeech() {
            voiceStatus = ""
            updateSuggestionsSoon()
        }
        override fun onRmsChanged(rmsdB: Float) {
            voiceLevel = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            voiceWave?.level = voiceLevel
        }
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {
            voiceStatus = ""
            updateSuggestionsSoon()
        }
        override fun onPartialResults(partialResults: Bundle?) {
            voicePartial = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull() ?: ""
            updateSuggestionsSoon()
        }
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    // ---------------------------------------------------------------- helpers
    /**
     * Tasteful Keys Cafe-style press effect: the key dips slightly
     * and a soft accent ring blooms from its centre on the overlay
     * (never a window), fading out in ~260 ms. Toggle in
     * Settings → Appearance.
     */
    private fun pressEffect(anchor: View) {
        if (!prefs.keyPressEffect) return
        anchor.animate().cancel()
        anchor.animate()
            .scaleX(KeyboardVisualMetrics.PRESS_SCALE)
            .scaleY(KeyboardVisualMetrics.PRESS_SCALE)
            .setDuration(KeyboardVisualMetrics.PRESS_IN_MS)
            .withEndAction {
                // A restrained dip keeps repeated typing calm while
                // still giving clear tactile feedback.
                anchor.animate().scaleX(1f).scaleY(1f)
                    .setDuration(KeyboardVisualMetrics.PRESS_OUT_MS).start()
            }
            .start()
        val over = overlay ?: return
        if (over.width == 0) return
        val a = IntArray(2); anchor.getLocationOnScreen(a)
        val o = IntArray(2); over.getLocationOnScreen(o)
        val size = dp(KeyboardVisualMetrics.PRESS_RING_SIZE_DP)
        val ring = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(KeyboardVisualMetrics.PRESS_RING_STROKE_DP), palette.accent)
            }
            alpha = KeyboardVisualMetrics.PRESS_RING_ALPHA
            // Above the keys' own elevation, or the ring hides
            // behind the key faces.
            elevation = dp(12).toFloat()
            tag = "press_ring"
            isClickable = false
            isFocusable = false
            layoutParams = FrameLayout.LayoutParams(size, size).apply {
                leftMargin = a[0] - o[0] + anchor.width / 2 - size / 2
                topMargin = a[1] - o[1] + anchor.height / 2 - size / 2
            }
        }
        over.addView(ring)
        ring.bringToFront()
        ring.animate()
            .scaleX(KeyboardVisualMetrics.PRESS_RING_SCALE)
            .scaleY(KeyboardVisualMetrics.PRESS_RING_SCALE)
            .alpha(0f)
            .setDuration(KeyboardVisualMetrics.PRESS_RING_DURATION_MS)
            .withEndAction { over.removeView(ring) }
            .start()
    }

    /**
     * Press effect for click-only key-like views (toolbar tools,
     * chips, panel buttons, suggestions, emoji cells): dip + ring
     * on touch-down, without consuming the touch, so the existing
     * click/long-click listeners still fire exactly as before.
     * Main keyboard keys get the effect in attachKeyHandlers.
     */
    private fun attachPressEffect(view: View) {
        view.setOnTouchListener { v, event ->
            // pressEffect self-restores; resetting scale on release
            // cancelled the dip on quick taps.
            if (event.actionMasked == MotionEvent.ACTION_DOWN) pressEffect(v)
            false
        }
    }

    private fun feedback(kind: ClickSound.Kind = ClickSound.Kind.KEY) {
        if (prefs.vibration) {
            try {
                // Intensity slider (10..100%) maps onto the effect
                // amplitude; devices without amplitude control just
                // use their default strength.
                val amplitude = (prefs.vibrationIntensity * 255 / 100)
                    .coerceIn(1, 255)
                getSystemService(Vibrator::class.java)?.vibrate(
                    VibrationEffect.createOneShot(12, amplitude)
                )
            } catch (e: Exception) {
                // Vibration is best-effort.
            }
        }
        if (prefs.sound) ClickSound.play(this, prefs.soundVolume, kind,
            KeySoundLogic.fromId(prefs.keySoundPack))
    }

    /** Key-release sound only — no vibration on the way up. */
    private fun releaseFeedback() {
        if (prefs.sound) ClickSound.playRelease(
            this, prefs.soundVolume,
            KeySoundLogic.fromId(prefs.keySoundPack))
    }

    private fun rounded(
        color: Int, radiusDp: Int = 10, outlineColor: Int? = null
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radiusDp).toFloat()
        setColor(color)
        if (outlineColor != null) setStroke(dp(1), outlineColor)
    }

    /** Gboard-style key surface: soft press shade plus a restrained ripple. */
    private fun keyBackground(
        color: Int,
        radiusDp: Int = KeyboardVisualMetrics.KEY_RADIUS_DP
    ): RippleDrawable {
        val pressed = shade(color, if (palette.dark) 1.38f else 0.80f)
        val states = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), rounded(pressed, radiusDp))
            addState(intArrayOf(), rounded(color, radiusDp))
        }
        val rippleColor = ColorStateList.valueOf(
            Color.argb(42, Color.red(palette.keyText),
                Color.green(palette.keyText), Color.blue(palette.keyText))
        )
        return RippleDrawable(rippleColor, states, rounded(Color.WHITE, radiusDp))
    }

    private fun shade(color: Int, factor: Float): Int = Color.rgb(
        (Color.red(color) * factor).toInt().coerceIn(0, 255),
        (Color.green(color) * factor).toInt().coerceIn(0, 255),
        (Color.blue(color) * factor).toInt().coerceIn(0, 255)
    )

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
