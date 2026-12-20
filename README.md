# Linka လင်္ကာ

An all-in-one Android keyboard: **English + မြန်မာ (Myanmar Unicode) + PC**
layouts, with suggestions, clipboard, emoji/GIF/stickers, voice typing,
inline password autofill, translate, and optional Gemini AI actions.

- Package: `com.han.linka` · Current version: **2.06**
- Language: Kotlin, classic Views inside an `InputMethodService`
  (no Compose; small, IME-friendly)
- Min Android: 8.0 (API 26) · Target/compile SDK: 34
- Input method name in the system picker: **Linka**

## Highlights

### Layouts & typing

- **Floating mode** (v1.98; Gboard redo v2.04) — on/off from
  ⋯ More, Settings → Appearance, or the icon on the drag pill.
  Slim pill handle on a rounded shadow card (~82% width default);
  drag the pill to move (edge/centre snap on release, drag hard
  to the bottom to dock with a glide-to-full-width animation),
  pinch on the pill/toolbar strip or drag either bottom corner
  grip to resize proportionally with keys scaling live,
  double-tap the pill to reset. Rotation/multi-window re-clamps
  the card. Position/size/mode persist; touches outside the
  card go to the app behind. One rounded card inside a
  transparent IME window with a touchable region over the card
  only (no overlay permission needed), clamped between the status and
  navigation bars; docked keys are padded above the nav bar
  (geometry in FloatingLogic.kt, tested by
  tests/FloatingLogicTest.kt).
- **Seamless navigation bar** (v1.97) — the keyboard background
  continues into the phone navigation-bar area in every theme
  (nav icons flip light/dark to match), with bottom-inset padding
  so keys never sit under the gesture bar.

- **English** — Gboard-style QWERTY, optional number row, long-press
  alternates with faint secondary hints,
  autocorrect with undo chip, **Backspace immediately after an
  autocorrection reverts it** to what you typed (next Backspace deletes
  normally; Space again keeps your spelling).
- **Myanmar** — Han's Gboard/Bagan-style arrangement, shift layer,
  Myanmar-only faint hints (digits on the top row, shift counterparts),
  long-press alternates incl. stacked compounds, visual-order typing
  (ေ then consonant → ကေ), double-tap sign toggles (ါ⇄ွ, ြ⇄ဲ, ျ⇄ှ,
  ိ⇄ီ, ့⇄ံ, ်⇄္), grapheme-aware delete, **auto ာ/ါ selection**
  (either aa key inserts tall ါ after ခ ဂ င ဒ ပ ဝ, short ာ
  otherwise incl. medials; same for ော/ေါ; toggle in Settings → Typing).
- **PC / computer** — full QWERTY in the globe cycle (EN → မြန်မာ → PC),
  plus a **PC on/off button** (v1.91; a normal pin-able toolbar
  tool since v1.95 — in ⋯ until pinned in Settings): **on**
  (solid accent) shows the PC layout, **off**
  shows the normal keyboard, one tap flips between them and turning
  off returns to the language in use before PC and removes the PC
  layout's active state entirely (v1.94: it leaves the globe cycle
  and the Settings switch turns off; tapping on re-enables it). Pin,
  unpin and reorder it like any tool in Settings → Appearance →
  Toolbar tools (max-8 row); unpinned it lives in ⋯
  (logic in PcToggleLogic.kt, tested by tests/PcToggleLogicTest.kt):
  F1–F12, Tab, Caps Lock, sticky/locking Ctrl & Alt, Esc, arrows,
  Home/End/PgUp/PgDn, Del; function/Ctrl combos are sent as real
  `KeyEvent`s for terminal/remote apps. Autocorrect is off here.
- **Typing feel (Gboard/SwiftKey-style)** — touch-down haptic/sound +
  key preview, three suggestion slots with the best word bold in the
  centre, accelerating Backspace repeat into word-delete, swipe-left
  Backspace deletes words, spacebar drag moves the cursor in 2D (left/right/up/down), space flick
  switches language, punctuation auto-spacing, auto-capitalise,
  double-space period (. / ။), long-press Shift = Caps Lock,
  optional WhatsApp Enter = new line (Settings → Typing).
- **Suggestions** — English dictionary + Myanmar dictionary (~4,200
  forms, prefix/segmentation completion, corrections), learned
  words (shown only while typing a word — before typing the strip
  is empty, tools only), case-sensitive text shortcuts (omw → On my way!; Backspace
  right after expanding undoes it),
  calculator suggestions (`3×4=`, `1,000+500`, `50,000-10%` → 45000,
  `2^10`; percent after +/− is of the left side, phone-calculator style).
- **Modes** — incognito (auto in password/no-learning fields + manual),
  adjustable height, field-aware pads
  (number/phone/email/URL), key borders, per-language label size.

### Toolbar & panels

Panel lists are compact (v1.87: denser clipboard/saved rows,
emoji/GIF/sticker grids and language picker via PanelMetrics.kt,
tested by tests/PanelMetricsTest.kt — more rows per panel,
buttons still ≥38dp).
Clipboard history (50, pin/delete/clear, sensitive clips not stored,
**copied-photo paste** — a copied photo (or a fresh screenshot /
just-saved photo, with the Photos permission) shows a Paste photo
chip in the strip and a thumbnail in Clipboard; tap to paste it
into the app (commitContent, clipboard fallback where rich
content is refused; decision logic in PastePhotoLogic.kt, tested
by tests/PastePhotoLogicTest.kt) · text editing (Gboard-style D-pad cross with centre Select,
jump to start/end, Select all/Cut/Copy/Paste/Delete stack,
undo/redo/word/line/page row) · saved text with one-tap Undo · quick-paste chip ·
number pad (123 ⇄ ၁၂၃) · read aloud (TTS) · Duck email
(generate private @duck.com addresses with your own
DuckDuckGo Email token from Settings → Duck email; token
stored on-device only, tap address to insert or copy) · ⋯ More menu
(Saved / Emoji / Translate / Password / Read / Sticker /
Settings, then incognito / height modes; the PC on/off button is
there too until pinned to the main row). Toolbar and panel
actions are **icon-only** (drawn line icons, no text labels —
incognito, height −/+, hide, PC, edit/copy/cut/paste,
insert/copy/discard, …); names remain as accessibility
descriptions. Text stays where it is content: suggestions,
language names, AI action buttons (Rewrite / Fix grammar /
Translate / Shorten / Summarize / Emoji ✨) and AI tones,
GIF categories, paste previews.

- **Password generator** (⋯ → Password) — `SecureRandom`, length
  8–64 slider, Numbers / Symbols / Uppercase toggles (lowercase
  always on, every enabled class guaranteed), strength estimate,
  Insert into the field or Copy. Copies are marked sensitive and
  are never captured into clipboard history.

### Emoji, GIF & stickers

- Full **Unicode Emoji 18.0** set (1,923 base emoji, flags, ZWJ,
  skin-tone long-press), recents, kaomoji, and a ★ special-characters
  tab (~820 symbols). Rendered with a bundled **Noto Color Emoji
  2.055** COLRv1 font (SIL OFL 1.1, `assets/fonts/OFL.txt`; committed
  gzipped+base64 in `fonts/`, decoded at build; Android 13+,
  otherwise the system font).
- **Emoji search** — Gboard-style search field on the panel with live
  filtering, clear button, recent/popular chips; searches in
  **English or Burmese** (ချစ်, ကြောင်, ကျေးဇူး…; MBoard idea).
- **GIF tab** — GIPHY trending/search/categories (built-in key, works
  out of the box; your own key in Settings overrides). Tap inserts an
  animated GIF (`image/gif` commitContent, verified multi-frame,
  unique filename, explicit read grant; clipboard fallback),
  long-press shares. Panel height is drag-adjustable.
- **Sticker maker** — Settings → GIF & Stickers turns a photo into a
  square rounded-corner sticker with a white border (no ML background
  removal); the keyboard sticker panel sends or copies it.

### Voice

- **Myanmar** — offline dictation with the MBoard/Freococo Myanmar ASR
  model (MIT, github.com/eimg/mboard): one-time ~18 MB download in
  Settings → Voice, stored privately, audio stays on the device,
  gain normalisation + VAD, live waveform toolbar with the Stop
  button pinned at the right.
- **English** — recorded with the same pipeline and transcribed via
  **Gemini** with your own key (audio goes to Google while dictating);
  the system `SpeechRecognizer` is the fallback when no key is set.
  Diagnostics (model/mic status, Test voice setup, Last voice event)
  live in Settings → Voice.

### AI & translate (your Gemini key)

- AI panel: Rewrite, Fix grammar, EN ⇄ မြန်မာ, Shorten, Summarize,
  **26 tones** (incl. Gen Z slang, Flirty, Social post), and **Emoji ✨** suggestions for the typed/selected
  text (offline keyword fallback without a key).
- Default model **`gemini-3.5-flash-lite`** (free tier; editable in
  Settings). The key is stored in private SharedPreferences — use a
  restricted key; it is never embedded in the APK.
- **Translate panel** — Gboard-style [source] ⇄ [target] pills,
  searchable picker over **180+ languages** with native names,
  📌 pin-to-top, recents, Detect language, and swap.

### Password autofill (Bitwarden & co.)

Android 11+ **inline autofill**: on login fields, credential chips
from your chosen autofill service (Bitwarden, Google Password
Manager, …) appear in a dedicated row above the keyboard and fill
the field on tap. The keyboard never sees your vault — Android hands
it opaque chips. Chips survive language/layout switches, and after
choosing one, fresh chips reappear so a wrong pick can be replaced.
Setup: pick Bitwarden as the Android autofill service and set
Bitwarden → Settings → Autofill → Display autofill suggestions =
**Inline** (in Chrome, also enable "Autofill using another
provider"). Settings → Privacy has an autofill log for diagnosis.

### Settings

**Material You (Material 3) settings**: dynamic colour from the
system wallpaper tonal palettes on Android 12+ (accent fallback
below), M3 components in classic Views — filled/tonal pill buttons,
M3 switches (whole row toggles) and sliders, segmented buttons,
outlined text fields, surface-container cards, search bar and
state-layer ripples. No keyboard preview on top of the app —
grouped cards of bare-icon rows
(Setup, Appearance, Typing, Voice, AI, GIF & Stickers, Saved &
Shortcuts, Permissions, Extensions, Backup, App update, Privacy)
with a live value summary;
tapping opens that section as a preference sub-page, and Back
returns to the same scroll position. Live keyboard preview inside
Appearance (like Gboard's Theme page), System/Light/Dark/AMOLED (pure
black) +
accent colours, key height/label size/borders, toolbar **round
chips** toggle, **toolbar icon size** slider (14–40 dp, button/strip scale with it; applies to main-row, ⋯ overflow and mode icons alike), **toolbar customize** (Settings → Appearance:
choose up to 8 main-row tools and reorder with ↑/↓; the rest
stay in ⋯ overflow; Gboard-style toolbar strip (bare 24dp icons, pill active highlight, no divider, compact balanced tile grid in ⋯ overflow (v1.89: unpinned tools + mode buttons share aligned columns, e.g. 11 items = 6+5 in two rows)); before typing the strip shows no suggestion text, tools only; while typing a word **or a number** (Latin/Myanmar digits, decimals, amounts, phone numbers, mixed tokens like `abc123` — v1.90) the toolbar buttons disappear (Edit + ⋯ stay) and suggestions take the full strip, Gboard-style, returning when the token ends; numbers show verbatim in the centre slot and are never autocorrected or learned), **suggestion soft-wave animation**, tasteful
**key-press effect on all keys** (key dip + accent ring; main keys, toolbar, chips, suggestions, emoji and panel keys and held-key repeats), **emoji size** slider,
**key-sound volume slider** with a test button (built-in clicks
voiced per key family), vibration
with **intensity** slider, and **backup/restore** of
saved text, shortcuts and learned words (JSON export, merge import).

### Extensions (trial)

FlorisBoard-inspired, data-only (no code): **Settings → Extensions**
imports a `.zip` or `.json` extension — `extension.json` manifest
(id/name/version/author/description) plus optional `theme.json`,
`layout.json` (rows of keys;
replaces the English layout, Shift-aware, standard bottom row added
if no Space key) and `dictionary.json` / `dictionary.txt` (words
joining suggestions and autocorrect). Enable/disable or delete each
extension in the list. A single `.json` file also works: manifest
fields at top level plus `theme` / `layout` / `dictionary` keys.
`theme.json` colours (hex) override the palette field by field, and
a theme can carry **light + dark variants** —
`{ "light": {colours…}, "dark": {colours…} }` — which auto-switch
with the System/Light/Dark/AMOLED theme mode; top-level colours are
shared by both variants, and a flat theme applies in both modes.
**Export sample extension** writes a working teal light+dark theme +
Dvorak-layout + dictionary zip to unzip, edit and re-import.

### Updates

GitHub Actions builds every push and publishes **Linka.apk** as a
Release asset (tag `v1.1.<run>`; the app shows e.g.
"Version 1.66 (build N)"). In-app: **entering the app automatically
checks for updates** and shows a polished dialog (version pill,
release notes, Later/Download); the download button itself becomes
the progress button (fill + %). Downloads verify package, version
and signing certificate before opening the system installer. The
repo is private, so paste a fine-grained read-only token (Contents,
this repo only) in Settings → App update — it stays on the device.

## Privacy

Typing, clipboard history, learned words and settings stay on the
device (app-private storage, backups disabled). Network is used only
for: Gemini AI/translate/English-voice (your key, only when you use
them), GIPHY GIF search, the one-time voice-model download, and
update checks. The Gemini key and update token live in private
SharedPreferences (not encrypted) — use restricted credentials.

## Build

### GitHub Actions (recommended)

`.github/workflows/build.yml` runs on every push to `main`:
JDK 17 + Android SDK 34 + Gradle 8.7 → `assembleDebug` → uploads the
artifact and publishes **Linka.apk** to Releases. Download it from
the Releases page and install — no unzip, and updates install over
the old version (see Signing).

> If the push is made by the Muse GitHub App it may lack the
> `workflows` permission; add/edit `.github/workflows/build.yml` in
> the GitHub web UI in that case.

### Android Studio / command line

Open the folder in Android Studio (Hedgehog+) and Run, or with
JDK 17 + SDK 34 + Gradle 8.7 on PATH (no wrapper jar is shipped):

```bash
export ANDROID_HOME=$HOME/Android/Sdk
gradle assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

### Signing (personal sideloading only)

All builds sign with one dedicated keystore committed as base64 in
`signing/linka.keystore.b64` (password in `app/build.gradle.kts`, in
plain sight on purpose), so every APK has the same signature and
installs as an update; `versionCode` comes from the Actions run
number. **Never publish to the Play Store with this key** — generate
a private key kept out of git for that, and keep the repo private.

## Install & enable

1. Install `Linka.apk` (allow installs from your browser/files app).
2. Open **Linka** → "1. Enable in system settings" → turn Linka on.
3. "2. Switch keyboard" → pick **Linka**.
4. Optional: download the Myanmar voice model, add a Gemini key,
   set Bitwarden autofill to Inline.

## Project structure

```
app/src/main/
  AndroidManifest.xml            IME service + settings activity
  res/xml/method.xml             IME subtypes (en_US, my_MM), inline autofill
  java/com/han/linka/
    LinkaKeyboardService.kt      IME: toolbar, panels, keys, voice, autofill
    Layouts.kt                   EN / MY / PC / symbols layouts, alternates
    Dictionary.kt, MyDictionary.kt   English + Myanmar suggestions
    EmojiData.kt                 Emoji 18.0 data + search names
    GifClient.kt                 GIPHY trending/search
    OfflineVoice.kt              Offline Myanmar ASR (ONNX)
    AiClient.kt                  Gemini client (AI, translate, voice)
    Languages.kt                 180+ translate languages
    Stores.kt, Prefs.kt          Clipboard/saved/learned, settings/themes
    Features.kt, Tools.kt        Panels and helper features
    Updater.kt                   GitHub Releases update check/download
    Extensions.kt                Extension import/apply (theme/layout/dictionary)
    SettingsActivity.kt          Settings UI (Material You / M3, dynamic colour)
    Icons.kt                     Canvas-drawn line icons
.github/workflows/build.yml      CI: build + publish Linka.apk Release
```

## Credits

Some feature ideas (AMOLED theme, case-sensitive shortcuts,
2D spacebar cursor, WhatsApp Enter,
suggestion-strip animation, toolbar round chips, key-press effects, emoji size / vibration intensity) were
inspired by
[GboardSamsung](https://github.com/vortexnode/GboardSamsung)
(GPL-3.0 Morphe patches for Gboard; ideas only, no code taken).
Feature ideas and the offline Myanmar speech model also come from
[MBoard](https://github.com/eimg/mboard) (MIT License); Linka's
implementation is its own. Emoji font: Noto Color Emoji (SIL OFL
1.1). GIFs: GIPHY.

## Known limitations

- Handwriting recognition, offline translation
  and floating-window mode are not included (they need extra models /
  a different IME architecture).
- Some apps convert inserted GIFs/stickers to static images on their
  side; the keyboard cannot prevent that.
- Builds are unminified and use the committed personal signing key
  (see Signing) — personal use, not Play Store ready.
