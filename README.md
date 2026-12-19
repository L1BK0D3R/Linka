# Linka လင်္ကာ

An all-in-one Android keyboard: **English + မြန်မာ (Myanmar Unicode)** in one
keyboard, with clipboard history, emoji, voice input, themes, and optional
Gemini AI actions.

- Package: `com.han.linka`
- Language: Kotlin, classic Views inside an `InputMethodService`
  (no Compose/AndroidX — fewer moving parts inside an IME, tiny APK)
- Min Android: 8.0 (API 26) · Target/compile SDK: 34

## Features (v1.51)

- **Auto update check on app entry + polished dialog (v1.51)** —
  entering the app (fresh open, or returning after being away)
  always checks GitHub Releases, no more 6-hour throttle or
  once-per-build prompt suppression; Later is respected only for
  that session. The dialog is a custom rounded card matching the
  pastel-blue/dark Settings theme: app icon, current -> new
  version pill with download size, release notes, Later/Download
  actions. Download keeps the dialog open and turns its action
  area into the progress button (fill + %); failure shows the
  error in the dialog with retry, success closes it and opens
  the installer.

## Features (v1.49)

- **Auto update prompt + progress download button (v1.49)** — the
  auto update check (every 6 hours, now on open and on resume)
  shows an update prompt dialog when a newer release exists, once
  per build (Later dismisses it; manual check prompts every time).
  Download opens the App update page and the download button itself
  becomes the progress button: accent fill grows with the download
  and the label shows the percentage, instead of a plain
  "Working…" button with progress only in the status text. Failed
  auto-checks are throttled too, so a missing token does not retry
  on every open.

## Features (v1.48)

- **No Autofill button; data chips reappear for re-selection
  (v1.48)** — Han: don't show the Autofill button, and login data
  chips could be chosen only once, then they were gone. Chip
  surfaces/PendingIntents are single-use: after a fill the system
  ends the autofill session, so the v1.45–v1.47 cached-chip
  re-inflation and IME hide/show re-trigger only produced blank,
  dead chips. The pill/button is removed entirely, along with the
  dead-chip cache. Now, when a fill ends the session (empty
  response) while still on a login field in the same app, Linka
  cycles focus away and back (Tab, then Shift-Tab): the host app
  starts a fresh autofill session when the field gains focus, so
  brand-new data chips appear and another login can be picked.
  Guarded to one cycle per fill (re-armed by the next chip set),
  only on login fields with the keyboard showing; empty responses
  also return false so the system dropdown menu can show as a
  fallback.

## Features (v1.47)

- **Autofill data chips come back after a fill (v1.47)** — Han:
  the Autofill button showed but the credential data chips were
  gone after selecting once, so a wrong pick could not be replaced.
  Chip surfaces/PendingIntents are effectively single-use once the
  system ends the autofill session. Now: the Autofill pill is
  always visible on login fields (and briefly after a fill in the
  same app, next to normal suggestions); data chips are restored
  on login fields from the fresh cached set; cached chips are
  re-inflated with fresh surfaces instead of just re-showing the
  dead row; and after a fill (empty response) Linka automatically
  re-triggers a fresh autofill session (IME hide/show cycle, which
  makes the framework resend inline suggestions, plus best-effort
  requestAutofill) so new data chips reappear without tapping.
  Auto re-trigger is guarded: once per fresh chip set (no loop),
  and never reopens a keyboard that was already closed. Tapping
  the pill does the same re-trigger manually.

## Features (v1.44)

- **Autofill chips in a dedicated row (v1.44)** — chips still did not
  show after the v1.43 width fix. Root cause: a chip is a
  SurfaceControlViewHost surface; detaching it destroys the surface
  and re-attaching the same view shows blank, and
  `updateSuggestions()` removed/re-added chip views on every strip
  rebuild. Chips now live in a dedicated row between toolbar and
  keyboard, attached exactly once and never re-parented; any chip
  detached by a full rebuild is discarded and re-inflated fresh.
  Tool icons stay visible in the toolbar.

## Features (v1.43)

- **Autofill chips actually render (v1.43)** — Han's log proved the
  flow worked end to end ("response: 2 chip(s)", "chip inflated
  2/2") yet the strip stayed empty. Root cause: the inflated inline
  chip is a SurfaceControlViewHost surface with no intrinsic size,
  and it was laid out with `WRAP_CONTENT` width, so it measured 0px
  wide — added to the strip but invisible. Chips are now inflated
  and laid out at an exact width (pinned icon chip 72dp, credential
  chips up to 280dp / 62% of screen, strip scrolls), forced
  VISIBLE with minimum size, and the autofill log now records the
  measured "chip shown WxHpx attached=…" once per response.

## Features (v1.42)

- **Backspace reverts autocorrect (v1.42)** — pressing Backspace
  immediately after Space autocorrected a word restores the word
  exactly as typed (trailing space removed, cursor at its end),
  Gboard/SwiftKey-style; the next Backspace deletes normally.
  Pressing Space again after a revert keeps the original spelling
  (one-time autocorrect exemption) instead of re-fixing it. The
  existing "(undo fix)" suggestion chip still works too.
- **Autofill deep check (v1.42)** — verified with aapt2 that the
  built APK's `res/xml/method.xml` really contains
  `supportsInlineSuggestions=true` (0x0101060d), the IME service is
  exported with `BIND_INPUT_METHOD`, subtypes en_US/my_MM, and
  targetSdk 34 — nothing was missing there. Remaining code risks
  closed: inline chips now show even in PC layout (the PC strip
  previously hid them), and request creation can never crash to a
  null return (minimal default-style fallback + log). Settings →
  Privacy now also shows whether this keyboard is selected, the
  Chrome third-party-autofill requirement, and how to read the
  autofill log (no "request created" = Android/Bitwarden never
  asked; "response: 0" = no matching credential).

## Features (v1.41)

- **Autofill deep fix (v1.41)** — compared against the official
  Android inline-autofill sample: presentation specs now use the
  sample shape (min Size(0, height), full-width max, identical
  specs), the touch-exploration attribute is removed (docs say
  most IMEs should not set it), and chips are no longer age-cleared
  in `onStartInputView` — a response arriving before/with the
  input view could be wiped, leaving an empty strip. Settings →
  Privacy now shows whether an autofill service is enabled, a
  timestamped autofill log (login field → request → response →
  chip inflated), and an "Open autofill settings" button. If the
  log shows no "request created", the system/autofill service is
  not offering inline suggestions (check Bitwarden is the autofill
  service and Display = Inline); if it shows "response: 0", the
  service returned no credential for that field/app.

## Features (v1.40)

- **Autofill chips, Gboard-style (v1.40)** — inline autofill reworked
  after chips did not show: one presentation spec per suggestion
  (pinned chip first), plain-color chip style with default-style
  fallback, chip views inflated once on the main executor and
  cached, a just-arrived response is no longer wiped by
  `onStartInputView`, and while chips show they own the full
  suggestion-strip width (tool icons hide, like Gboard). Empty
  responses return false so the system dropdown menu can show.
  Settings → Privacy shows the last autofill event for diagnosis.
  Bitwarden must be the autofill service with Display autofill
  suggestions = Inline.

- **AI emoji suggest + inline autofill (v1.39)** — AI panel gains an
  "Emoji ✨" action: Gemini suggests emojis matching the typed/selected
  text (tap a chip to insert, or Insert all); with no API key or on
  Gemini failure an offline English+Myanmar keyword fallback answers
  instead. Login fields now support Android 11+ inline autofill
  (`supportsInlineSuggestions` + `onCreateInlineSuggestionsRequest` /
  `onInlineSuggestionsResponse`, AndroidX autofill chip styles): chips
  from the user's autofill service (Bitwarden, Google Password
  Manager, ...) render in the suggestion strip and fill the field on
  tap. The keyboard cannot read any vault — Android hands it opaque
  chips. Password/email/username-looking fields show a "🔐 Autofill"
  chip when no inline chips arrived yet; tapping it opens the system
  autofill-service picker if none is set, or explains the Bitwarden
  inline-suggestions setting. Settings → Privacy explains this too.
- **Emoji search / translate languages / typing feel (v1.36)** —
  Emoji search is now Gboard-style: a search field sits on top of the
  emoji panel, tapping it keeps the panel and slides the keyboard in
  under live-filtered results (debounced, capped at 96, precomputed
  name index), with a clear ✕ button and recent-search + popular
  chips; Enter/Done keeps the results full-panel. Translate gets
  Gboard-style [source] ⇄ [target] pills opening a picker sheet with
  live search over ALL languages (full ISO list, 180+, native names),
  📌 pin-to-top (persisted), recents, Detect language for the source,
  and ⇄ swap (texts swap too). Typing feel (SwiftKey+Gboard): haptic/
  sound + preview on touch-down, stronger pressed shade, suggestion
  strip with three fixed slots and the best/autocorrect word bold in
  the centre (tap to accept, Space applies the centre correction),
  Backspace repeat that accelerates into word-delete, swipe-left on
  Backspace deleting words live, spacebar cursor-drag on movement,
  punctuation auto-spacing ("hello ." → "hello.", "hello.World" →
  "hello. World"), visible auto-Shift after a sentence, and
  long-press Shift for Caps Lock.
- **IME name / Settings scroll / logo (v1.38)** — the input method
  picker now shows the app name "Linka". Settings remembers the home
  list scroll position when you open a section sub-page and come back
  (per-page scroll is preserved across rebuilds). The app logo shows
  in the Settings top/nav bar next to the title.
- **Settings Layout 1, pastel blue (v1.37)** — Settings home is a
  keyboard preview + search + one row per section (pastel icon chip,
  name, current-value summary, chevron); tapping a row opens that
  section as a sub-page, back returns home. Soft pastel blue in light
  mode, deep-blue variant in dark mode.
- **Preview / backup / emoji search / stickers / translate (v1.35)** —
  Settings → Appearance shows a live keyboard preview (theme, accent,
  key height, label size, borders, number row update it instantly).
  Settings → Backup exports saved text, shortcuts and learned words
  (incl. next-word pairs) to a JSON file and imports/merges a backup.
  The emoji panel has a 🔍 search tab (Unicode names + aliases like
  love/cat/fire). Settings → GIF & Stickers turns a photo into a square
  rounded-corner sticker (white border, transparent corners; no ML
  background removal); the keyboard Sticker panel (⋯ → Sticker) sends
  it via commitContent `image/png` or copies it. The Translate panel
  (⋯ → Translate) translates typed/selected text via Gemini:
  Auto→မြန်မာ, မြန်မာ⇄English, and English/မြန်မာ to Thai, Arabic,
  Japanese, Korean, Chinese.
- **Computer (PC) layout (v1.9)** — full PC QWERTY in the globe-key cycle
  (EN → မြန်မာ → PC, also ⋯ menu → PC, toggle in Settings → Appearance):
  F1–F12 row (Fn key / Settings toggles it), number row with shifted
  symbols, Tab, Caps Lock, sticky Ctrl/Alt (tap = latch for next key,
  tap again = lock, again = off), Esc, arrows, Home/End/PgUp/PgDn, Del,
  punctuation with Shift, hold-to-repeat. Tab/Esc/arrows/F-keys and
  Ctrl/Alt combos go out as real `KeyEvent`s with meta state, so
  terminal/remote-desktop apps see hardware keys. Smaller keys fit
  portrait; landscape rows are shorter. Secondary legends (e.g. `!` on
  `1`) show as a small faint hint at the key's top-right — same faint
  hint style on the English and Myanmar layouts.
- **Layouts (Gboard-style)** — English QWERTY and Myanmar in the
  Gboard/Bagan arrangement (ဆ တ န မ အ ပ က င သ စ …), optional number row,
  Gboard bottom row (?123 , 🌐 space . ⏎; Myanmar ၊ / ။), shift layer for
  remaining Myanmar consonants/signs, long-press alternates (digits on the
  top row, stacked letters), 🌐 key or long-press space to switch EN ⇄ မြန်မာ.
- **Suggestions** — strip above the keys: built-in English dictionary prefix
  matches plus your recent words (learned locally); tap to insert.
- **Clipboard manager** — 📋 panel with history (max 50), tap to paste,
  pin 📌, delete, clear (unpinned first, then pinned). Deleting the entry
  that is still the system clipboard no longer resurrects it on panel
  rebuild (v1.9 fix). Entries other apps flag as sensitive
  (e.g. password managers) are not stored.
- **Emoji** — 😀 key on the bottom row (EN / မြန်မာ / PC / symbols); full
  Unicode **Emoji 18.0** set (1,923 base emoji, 9 categories, flags,
  ZWJ sequences; long-press for skin tones), plus a ★ special-characters
  tab (~820 text symbols: stars/hearts/music/weather, suits & chess,
  currency, math, arrows, punctuation, Myanmar special). The panel renders with a
  bundled **Noto Color Emoji 2.055** font (COLRv1, Unicode 18.0, SIL
  OFL 1.1 — `app/src/main/assets/fonts/OFL.txt`; font committed
  gzipped+base64 in `fonts/` and decoded at build time, ~+2.9 MB in
  the APK), so the newest emoji show even if the device emoji font is
  older (Android 13+; older versions use the system font). Emoji
  inserted into other apps still render with those apps'/the system's
  font. A **GIF** tab offers trending + search via GIPHY (built-in key,
  so it works out of the box; Settings → GIF & Stickers can override with your own
  free key). Tap a GIF to insert it
  (commitContent `image/gif` where the editor accepts it, otherwise it
  is copied to the clipboard); long-press shares it. Back closes an open panel (emoji/clipboard/saved/AI/edit/read)
  back to the keyboard first; it only hides the keyboard when no panel
  is open.
- **Themes** — light / dark / follow-system, 6 accent colors, adjustable key
  height, vibration and sound toggles (in Settings).
- **Voice** — 🎤 Myanmar: offline dictation with the MBoard/Freococo
  Myanmar ASR model (MIT, github.com/eimg/mboard) — download it once in
  Settings → Voice (~18 MB, stored privately; audio never leaves the
  device; draft preview while speaking, auto-stop on pause). English,
  and Myanmar before the download, use Android `SpeechRecognizer` with
  visible status/errors and an en-US fallback. Microphone permission is
  requested from Settings (the mic button opens it directly).
- **Myanmar suggestions** — bundled dictionary (~4,200 forms: common
  words/phrases + verb/noun particle expansions), prefix + segmentation
  completion (ငါသွား → ငါသွားမယ်), corrections, and next-word prediction
  from bundled bigrams + your learned pairs.
- **AI** — ✨ panel: Rewrite, Fix grammar, EN ⇄ မြန်မာ translate, Formal,
  Shorten. Works on selected text (or text before the cursor) via the
  Gemini `generateContent` API with **your own API key** (Settings →
  AI). Default model is **`gemini-3.5-flash-lite`** (Google free tier,
  rate-limited, no billing needed; editable in Settings). Insert or
  replace the original with the result.
- **Saved text** — 🔖 reusable replies/address/links, separate from
  clipboard history; save from clipboard or add in Settings, pin/delete,
  tap to insert with one-tap Undo.
- **Quick Paste + Undo** — after copying, a paste chip appears for a
  minute; after inserting, ↩ Undo removes it.
- **Text editing** — ✎ panel: cursor/word arrows, Select + arrows,
  select all / copy / cut / paste, undo/redo. Hold Space and drag to
  move the cursor.
- **Number pad** — hold ?123 or tap ⌗ on symbols; 123 ⇄ ၁၂၃ toggle,
  operators, 00 (long-press 000), ကျပ် (long-press currencies).
- **Calculator suggestions** — type `3×4=` and tap the result.
- **Read aloud** — 🔊 panel reads selected/typed/clipboard text with
  Android text-to-speech (0.8×/1×/1.2×; Burmese needs a my-MM voice).
- **Myanmar typing help** — visual-order typing (ေ then consonant →
  ကေ), Burmese word suggestions, English spelling corrections,
  auto-capitalize, per-language key label size (75–150%).
- **Emoji** — long-press hand emoji for skin tones, ⌫ in the panel,
  hold `,` / `၊` to open emoji.
- **Editing** — long-press keys for alternates (accents, Myanmar digits,
  currency…), long-press backspace to repeat-delete, swipe left on
  backspace to delete a whole word, grapheme-aware delete (Myanmar combining
  signs and emoji delete cleanly).

- **Long-press (fixed v1.8)** — hold a key, slide to choose, release to
  insert. Alternates render in an overlay inside the IME window (the old
  focusable PopupWindow stole input focus and the keyboard vanished).
  Myanmar keys: Gboard secondary hint first (digits/symbols), then MBoard
  shifted character + stacked compounds (e.g. တ → ဏ္ဍ တ္တ တ္ထ). Layout
  primaries corrected to MBoard/Gboard (ုံ, ါ/ာ positions, ဏ္ဍ, ၎င်း, ဏ္ဌ, ဌ).
- **Glide typing (English)** — swipe across letters, best word inserted,
  alternatives in the suggestion strip. Key preview bubble on press.
- **Smart typing** — autocorrect with undo chip, double-space period
  (. / ။), next-word suggestions (learned bigrams), text shortcuts
  (omw → On my way!), double-tap alternate (option), long-press delay.
- **Modes** — incognito (auto in password/no-learning fields + manual
  toggle; nothing learned), one-handed left/right, height resize from
  the ⋯ menu, field-aware layouts (number/phone pad, email/URL no-correct).
- **Themes** — System/Light/Dark + accent colors, key borders toggle.
- **Emoji** — recents tab, kaomoji/text-sticker tab, skin tones.
  **Clipboard images** insert via commitContent where the app accepts them.
- **Editing** — select word, Home/End/PgUp/PgDn, space flick switches
  language, hold Space drag = cursor, swipe backspace = delete word.
- Second symbols page (=\<), voice partial results in the strip.

### Not included (needs models/services Linka does not bundle)
GIF/sticker search (needs a licensed GIF API + key), handwriting
recognition (needs an ML model, esp. Myanmar), offline translation
model (266 MB), floating window mode, Google
Assistant/Play-services features, Bitmoji/Avatar stickers, grammar
check beyond the Gemini AI panel, multilingual simultaneous typing.

## Privacy

Typing, clipboard history and recent words stay on the device
(app-private storage, backups disabled). The only network call is the AI
panel, only when you tap an AI action, using your key, sent as a header to
`generativelanguage.googleapis.com`. The API key is stored in private
SharedPreferences (not encrypted) — use a restricted key.

## Build

### Option A — GitHub Actions (recommended)

Push this project to a GitHub repo (suggested name: **Linka**). The workflow
in `.github/workflows/build.yml` runs on every push to `main`/`master`
(and manually via *Actions → Build debug APK → Run workflow*):

1. JDK 17 (Temurin) + Android SDK 34 + Gradle 8.7
2. `gradle assembleDebug`
3. Uploads `Linka.apk` as the **linka-debug-apk** artifact and publishes it
   as a **GitHub Release asset** (tag `v1.1.<run>`)

Download **Linka.apk** directly from the repo's Releases page and install —
no unzip needed. (The Actions artifact is still there, but artifacts always
download as a .zip.)

### In-app update

Settings -> **App update** checks GitHub Releases, downloads the APK,
verifies package/version/signing certificate, and opens the system
installer. The repo is **private**, so GitHub returns 404 without auth:
paste a fine-grained token (Contents read-only, this repo only) in the
App update card — it stays in private storage on the device and is never
embedded in the APK — or make the repo public, then no token is needed.
Android also asks once to allow installs from this app.

### Signing (why updates install over the old version)

All builds sign with one dedicated keystore committed as base64 text in
`signing/linka.keystore.b64` and decoded in `app/build.gradle.kts`
(password `***REMOVED***`, in plain sight on purpose). Before
this, each CI runner generated a random debug key, so every APK had a
different signature and Android made you uninstall first. Now the
signature is always the same and `versionCode` comes from the Actions run
number, so new APKs install as updates. **Personal sideloading only** —
never publish to the Play Store with this key; generate a private key
kept out of git for that. Note: the first APK signed with this key still
needs one last uninstall of the old randomly-signed build.

> ⚠️ Note: if the push is made by the Muse GitHub App, it may lack the
> `workflows` permission and reject `.github/workflows/build.yml`. In that
> case, add that one file yourself in the GitHub web UI
> (*Add file → Create new file → `.github/workflows/build.yml`*) and paste
> its contents — everything else can be pushed normally.

### Option B — Android Studio

Open the project folder in Android Studio (Hedgehog or newer), let it sync
(it will fetch Gradle 8.7 / AGP 8.5.2 / Kotlin 2.0.20), then
*Run* or *Build → Build APK(s)*.

### Option C — Command line

Needs JDK 17, Android SDK 34, and Gradle 8.7 on PATH (the repo ships
`gradle/wrapper/gradle-wrapper.properties` but no wrapper jar):

```bash
export ANDROID_HOME=$HOME/Android/Sdk   # adjust to your SDK path
gradle assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

## Install & enable

1. Install `app-debug.apk` (allow "install from unknown sources" if asked).
2. Open **Linka** → tap **“1. Enable Linka in system settings”** → turn
   Linka on (Android will warn that keyboards can see typed text — that is
   the standard warning for every third-party keyboard).
3. Tap **“2. Switch to Linka keyboard”** and pick Linka.
4. Use the test box in Settings, then type anywhere.

## Project structure

```
app/src/main/
  AndroidManifest.xml            IME service + settings activity
  res/xml/method.xml             IME subtypes (en_US, my_MM)
  java/com/han/linka/
    LinkaKeyboardService.kt      IME: toolbar, panels, key handling, voice
    Layouts.kt                   EN / MY / symbols layouts, alternates, emoji
    Dictionary.kt                English suggestion dictionary
    Stores.kt                    Clipboard history + recent words (local)
    Prefs.kt                     Settings + theme palettes
    AiClient.kt                  Gemini generateContent client (HttpURLConnection)
    SettingsActivity.kt          Setup, theme, feel, voice, AI key, privacy
    Icons.kt                     Canvas-drawn line icons (toolbar/panels)
.github/workflows/build.yml      CI: assembleDebug + upload APK artifact
```

## Credits

Some feature ideas (Saved Text, Quick Paste, number pad, read aloud,
key label size) were inspired by
[MBoard](https://github.com/eimg/mboard) (MIT License). No MBoard code
was copied; Linka's implementation is its own. MBoard's offline speech
model, handwriting, downloadable translation model and floating
keyboard are not included (they need large models / a different IME
architecture).

## Known limitations / next steps

- Suggestions are prefix/correction-based with small dictionaries; no
  next-word prediction yet.
- Voice quality/availability depends on the device's speech service;
  my-MM support varies by device.
- Builds use the committed personal signing key (see Signing above) and
  are unminified; use a private key + Play Store privacy policy before
  publishing.
- The build has not been verified on a local SDK — first CI run is the
  real compile check.

# CI: GitHub Actions builds the debug APK (see .github/workflows/build.yml).
