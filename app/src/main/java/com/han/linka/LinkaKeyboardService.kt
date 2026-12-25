Warning: truncated output (original token count: 107897)
Total output lines: 9505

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
import android.text.TextUtils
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

    private enum class Shift { OFF, ONCE, CAPS }
    private enum class Panel { KEYBOARD, TOOLS, CLIPBOARD, EMOJI, AI, SAVED, EDIT, TRANSLATE, STICKER, PASSWORD, DUCK, NOTEPAD }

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
    private var incognitoSession = false
    private var fieldIncognito = false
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
    /** Main-row tool button width; shrinks when many tools (up to 8) are pinned. */
    private var toolbarButtonDp = 44
    private var lastSuggestionSignature: String = ""
    private var contentFrame: FrameLayout? = null

    private var panel = Panel.KEYBOARD
    private var backConsumed = false
    private var emojiTypeface: Typeface? = null
    private var emojiTypefaceTried = false
    private var language = "en" // "en", "my", or "pc" (computer layout)
    // Computer-layout state: Caps Lock + sticky Ctrl/Alt
    // (0 = off, 1 = latched for next key, 2 = locked until tapped off).
    private var capsLock = false
    private var ctrlState = 0
    private var altState = 0
    private var symbolsLayer = false
    private var shift = Shift.OFF
    private var lastShiftTap = 0L
    private var emojiCategory = 0
    // GIF tab state (emojiCategory == -4). Items are cached per
    // provider+query so panel rebuilds do not refetch.
    private var gifItems: List<GifClient.GifItem> = emptyList()
    private var gifQuery = ""
    private var gifLoadedFor: String? = null
    private var gifLoading = false
    private var gifLoadingFor: String? = null
    private var gifRequestId = 0
    private var gifError = ""
    private var gifSearchCapture = false
    private var gifSearchMode = false
    private val gifSearchDebounce = Runnable { gifLoadedFor = null; if (panel == Panel.EMOJI && emojiCategory == -4 && gifSearchMode) showPanel(Panel.EMOJI) }
    private var emojiSearchCapture = false
    private var emojiQuery = ""
    // Gboard-style emoji search (v1.36): search field on top of the
    // emoji panel; tapping it keeps the panel and shows the keyboard
    // under live results instead of leaving for a capture screen.
    private var emojiSearchMode = false
    private var emojiSearchField: EditText? = null
    private var emojiResultsBox: LinearLayout? = null
    private var emojiChipsBox: LinearLayout? = null
    private val emojiSearchDebounce = Runnable { refreshEmojiResults() }
    private var generatedPassword = ""
    private var translateCapture = false
    // Mini notepad: list panel + capture editor over the keys.
    private var noteCapture = false
    private var noteDraft = ""
    private var noteEditingId: Long? = null
    private var noteCursorPosition: Int? = null
    private var notePreview: EditText? = null
    private var translateInput = ""
    private var translateCapturePreview: TextView? = null
    private var translateCaptureCount: TextView? = null
    private var translateResult: String? = null
    private var translateStatus = ""
    private var translateBusy = false
    private var translateRequestGeneration = 0
    private var translateThread: Thread? = null
    // Language picker sheet: null = closed, 0 = source, 1 = target.
    private var langPickerSide: Int? = null
    private var langQuery = ""
    private var langListBox: LinearLayout? = null
    private var langSearchField: TextView? = null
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
    private var quickPasteText: String? = null
    private var quickPasteAt = 0L
    // Freshly copied photo: "Paste photo" chip in the strip (v1.82).
    private var quickPasteImageUri: String? = null
    private var quickPasteImageAt = 0L
    // Photo already pasted/dismissed from the chip: don't re-arm it
    // on every keyboard open while it is still the system clip.
    // A genuine re-copy (clipboard listener) clears this.
    private var consumedPasteImageUri: String? = null
    private var consumedPasteImageAt = 0L
    private val clipThumbCache = HashMap<String, android.graphics.Bitmap?>()
    private var undoInsert: String? = null
    private var selecting = false
    private var duckAddress = ""
    private var duckStatus = ""
    private var duckBusy = false

    private val handler = Handler(Looper.getMainLooper())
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
    private var fieldLogin = false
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
        language = prefs.language
        DictionaryAssets.loadAsync(this)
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
        getSystemService(ClipboardManager::class.java)
            ?.removePrimaryClipChangedListener(clipboardListener)
        try { contentResolver.unregisterContentObserver(mediaObserver) }
        catch (e: Exception) { /* already gone */ }
        offlineVoice?.close(); offlineVoice = null
        speechRecognizer?.destroy()
        speechRecognizer = null
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    /**
     * Back closes things in layers (Gboard behaviour): first any overlay
     * (alternates / skin tones), then an open panel (emoji, clipboard,
     * saved, AI, edit) back to the keyboard, then the expanded
     * toolbar row. Only when nothing is open does back fall through to
     * the system, which hides the keyboard. Panels also keep a visible
     * ✕ button (panelHeader / emoji tab row) doing the same thing.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && event?.repeatCount == 0) {
            when {
                emojiSearchMode -> exitEmojiSearch()
                gifSearchMode -> exitGifSearch()
                langPickerSide != null -> closeLangPicker()
                gifSearchCapture -> {
                    gifSearchCapture = false
                    emojiCategory = -4
                    showPanel(Panel.EMOJI)
                }
                emojiSearchCapture -> {
                    emojiSearchCapture = false
                    showPanel(Panel.EMOJI)
                }
                translateCapture -> {
                    translateCapture = false
                    refreshToolbar()
                    showPanel(Panel.KEYBOARD)
                }
                noteCapture -> {
                    saveNoteDraft()
                    showPanel(Panel.NOTEPAD)
                }
                (overlay?.childCount ?: 0) > 0 -> hideOverlay()
                panel != Panel.KEYBOARD -> showPanel(Panel.KEYBOARD)
                else -> return super.onKeyDown(keyCode, event)
            }
            backConsumed = true
            return true
        }
        return super.onKeyDown(keyCode, event)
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

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        language = prefs.language
        if (language == "pc" && !prefs.pcLayoutEnabled) language = "en"
        capsLock = false; ctrlState = 0; altState = 0
        myanmarEState = MyanmarEInputLogic.State()
        myanmarEPreviewActive = false
        emojiSearchMode = false; emojiSearchCapture = false
        langPickerSide = null; langQuery = ""
        panel = Panel.KEYBOARD
        if (noteCapture) saveNoteDraft()
        translateCapture = false
        translateCapturePreview = null
        translateCaptureCount = null

        symbolsLayer = false
        numpadLayer = false
        selecting = false
        shift = Shift.OFF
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
        if (language != "pc" && (klass == InputType.TYPE_CLASS_NUMBER ||
            klass == InputType.TYPE_CLASS_PHONE ||
            klass == InputType.TYPE_CLASS_D…77897 tokens truncated…
                    gifLoadedFor = null
                    showPanel(Panel.EMOJI)
                })
            }
            gifItems.isEmpty() ->
                container.addView(gifStatus("No GIFs found."))
            else -> {
                val grid = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                }
                var i = 0
                while (i < gifItems.size) {
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                    }
                    for (j in 0 until 3) {
                        val item = gifItems.getOrNull(i + j)
                        row.addView(ImageView(this).apply {
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            background = rounded(palette.keyBackground, 10)
                            contentDescription = item?.title?.let {
                                "$it. Tap to insert; long-press to share."
                            } ?: "GIF preview loading"
                            background = rounded(palette.keyBackground, 10, palette.outline)
                            layoutParams = LinearLayout.LayoutParams(
                                0, dp(PanelMetrics.GIF_CELL_DP), 1f)
                                .apply { setMargins(
                                    dp(PanelMetrics.GRID_CELL_MARGIN_DP),
                                    dp(PanelMetrics.GRID_CELL_MARGIN_DP),
                                    dp(PanelMetrics.GRID_CELL_MARGIN_DP),
                                    dp(PanelMetrics.GRID_CELL_MARGIN_DP)) }
                            if (item != null) {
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
                        })
                    }
                    grid.addView(row)
                    i += 3
                }
                container.addView(ScrollView(this).apply {
                    isVerticalScrollBarEnabled = false
                    clipToPadding = true
                    setPadding(0, dp(4), 0, 0)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                    addView(grid)
                })
            }
        }
        container.addView(TextView(this).apply {
            text = GifClient.attribution() +
                " · tap to insert · long-press to share"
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
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var i = 0
        while (i < items.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (j in 0 until 3) {
                val item = items.getOrNull(i + j)
                row.addView(ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = rounded(palette.keyBackground, 10, palette.outline)
                    contentDescription = item?.title?.let {
                        "$it. Tap to insert; long-press to share."
                    } ?: "Empty recent GIF slot"
                    layoutParams = LinearLayout.LayoutParams(
                        0, dp(PanelMetrics.GIF_CELL_DP), 1f
                    ).apply {
                        setMargins(
                            dp(PanelMetrics.GRID_CELL_MARGIN_DP),
                            dp(PanelMetrics.GRID_CELL_MARGIN_DP),
                            dp(PanelMetrics.GRID_CELL_MARGIN_DP),
                            dp(PanelMetrics.GRID_CELL_MARGIN_DP)
                        )
                    }
                    if (item != null) {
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
                })
            }
            grid.addView(row)
            i += 3
        }
        content.addView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = true
            setPadding(0, dp(4), 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(grid)
        })
        content.addView(TextView(this).apply {
            text = GifClient.attribution() + " · tap to insert · long-press to share"
            textSize = 11f
            setTextColor(palette.mutedText)
            gravity = Gravity.CENTER
            setPadding(0, dp(3), 0, dp(3))
        })
        return content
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
        gifQuery = gifQuery.trim()
        gifLoadedFor = null
        handler.removeCallbacks(gifSearchDebounce)
        emojiCategory = -4
        showPanel(Panel.EMOJI)
    }

    private fun loadGifs(cacheKey: String) {
        val requestId = ++gifRequestId
        gifLoading = true
        gifLoadingFor = cacheKey
        gifError = ""
        val key = prefs.effectiveGifApiKey
        val query = gifQuery
        Thread {
            try {
                val items = GifClient.fetch(key, query)
                handler.post {
                    if (requestId != gifRequestId) return@post
                    gifLoading = false
                    gifLoadingFor = null
                    gifItems = items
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
            IconView(this, icon, aiText, 20f).apply {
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
        header.addView(IconView(this, Icon.SPARKLE, aiAccent, 23f).apply {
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
        if (prefs.sound) ClickSound.play(this, prefs.soundVolume, kind)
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
