# Linka လင်္ကာ

**One keyboard. More possibilities.**  
**မြန်မာ၊ English နဲ့ PC layout — keyboard တစ်ခုတည်းနဲ့ အလုပ်များစွာလုပ်နိုင်ပါပြီ။**

Linka is an all-in-one Android keyboard built for people who switch between Myanmar Unicode, English and PC-style typing. It brings typing tools, on-device features, translation, voice input and optional AI assistance together in one keyboard.

<p align="center">
  <a href="https://l1bk0d3r.github.io/Linka/"><strong>🌐 Official Website</strong></a>
  ·
  <a href="https://github.com/L1BK0D3R/Linka/releases/latest/download/Linka.apk"><strong>⬇ Download APK</strong></a>
  ·
  <a href="https://github.com/L1BK0D3R/Linka/releases"><strong>All Releases</strong></a>
</p>

<p align="center">
  <img src="docs/icon.png" alt="Linka app icon" width="104">
</p>

---

## About Linka

| Item | Details |
|---|---|
| App | Linka (လင်္ကာ) |
| Android package | `com.han.linka` |
| Current app version | `2.26` |
| Platform | Android |
| Development language | Kotlin |
| UI technology | Classic Android Views / custom IME views |
| Minimum Android | Android 8.0 (API 26) |
| Compile / target SDK | 34 |
| Supported ABIs | `arm64-v8a`, `x86_64` |
| Repository | [L1BK0D3R/Linka](https://github.com/L1BK0D3R/Linka) |
| Website | [l1bk0d3r.github.io/Linka](https://l1bk0d3r.github.io/Linka/) |

Linka uses the Android Input Method Framework. The keyboard interface is built with classic Android Views; Jetpack Compose is not used.

## မြန်မာလို အကျဉ်းချုပ်

**Linka (လင်္ကာ)** က Android အတွက် မြန်မာ Unicode၊ English နဲ့ PC layout သုံးမျိုးကို keyboard တစ်ခုတည်းမှာ အသုံးပြုနိုင်တဲ့ keyboard app ဖြစ်ပါတယ်။ Kotlin နဲ့ Classic Android Views ကို အသုံးပြုထားပြီး Jetpack Compose မသုံးထားပါဘူး။

### အဓိက လုပ်ဆောင်ချက်များ

- **Keyboard layouts** — English QWERTY၊ မြန်မာ Unicode၊ PC keyboard၊ သီးသန့် Symbols နဲ့ Number Pad ပါဝင်ပါတယ်။
- **စာရိုက်အကူအညီ** — မြန်မာ/English suggestions၊ autocorrect၊ learned words၊ shortcuts၊ auto-capitalization နဲ့ clipboard tools ပါဝင်ပါတယ်။
- **Currency converter** — "100 USD" လို ရိုက်ရင် converted amount chip ပေါ်ပါတယ်။ Rate က manual rate > shared GitHub Gist > open.er-api.com အစဉ်လိုက် ယူပြီး cache သိမ်းထားလို့ offline လည်း ရပါတယ်။
- **Toolbar နဲ့ Floating mode** — အသုံးများတဲ့ tools တွေကို pin လုပ်ပြီး အစီအစဉ်ပြောင်းနိုင်သလို keyboard ကို floating အနေနဲ့ ရွှေ့/အရွယ်ပြောင်းနိုင်ပါတယ်။
- **Emoji / GIF / Stickers** — Emoji ရှာဖွေခြင်း၊ GIPHY GIF ရှာဖွေခြင်းနဲ့ ဓာတ်ပုံမှ sticker ပြုလုပ်ခြင်းတို့ ပါဝင်ပါတယ်။
- **Voice typing** — မြန်မာ voice typing က model ကို download လုပ်ပြီးနောက် ဖုန်းထဲမှာပဲ offline အလုပ်လုပ်ပါတယ်။ English voice transcription က Gemini ကို အသုံးပြုတဲ့အခါ အသံကို Google ထံ ပေးပို့ပါတယ်။
- **ဘာသာပြန်ခြင်း** — Offline mode က NLLB-200 model ကို ဖုန်းထဲမှာ run လုပ်ပြီး Online mode က Gemini ကို သီးခြားအသုံးပြုပါတယ်။ Mode နှစ်ခုဟာ တစ်ခုနဲ့တစ်ခု အလိုအလျောက် အစားထိုးမလုပ်ပါဘူး။
- **AI assistance** — Gemini API key ကို ကိုယ်တိုင်ထည့်သွင်းပြီး စာပြင်ခြင်း၊ အတိုချုံးခြင်း၊ ဘာသာပြန်ခြင်း၊ Prompt ပြင်ဆင်ခြင်းနဲ့ reply အကြံပြုချက်များ အသုံးပြုနိုင်ပါတယ်။
- **Password autofill** — Android ရဲ့ autofill service က ပေးတဲ့ credential suggestions တွေကို keyboard ပေါ်မှာ ပြသပေးပါတယ်။ Linka က password manager vault ကို တိုက်ရိုက်မဖတ်ပါဘူး။

### Privacy အကြောင်း

ပုံမှန်စာရိုက်ခြင်း၊ clipboard history၊ learned words နဲ့ settings တွေကို ဖုန်းထဲမှာပဲ သိမ်းဆည်းပါတယ်။ မြန်မာ offline voice နဲ့ NLLB offline translation တို့ဟာ model download ပြီးနောက် စက်ပေါ်မှာပဲ အလုပ်လုပ်ပါတယ်။ Gemini AI/Online Translate/English voice ကို သုံးတဲ့အခါ သင်ရွေးချယ်ပေးပို့တဲ့ စာသား သို့မဟုတ် အသံကို Google ထံ ပေးပို့ပါတယ်။ GIF ရှာဖွေမှုအတွက် GIPHY ကို request ပို့ပါတယ်။

### Install လုပ်နည်း

1. [နောက်ဆုံးထွက် Linka APK ကို ဒီမှာ Download လုပ်ပါ](https://github.com/L1BK0D3R/Linka/releases/latest/download/Linka.apk)။
2. Android က ခွင့်ပြုချက်တောင်းလာပါက browser သို့မဟုတ် file manager မှ APK install လုပ်ခွင့်ပေးပါ။
3. Linka ကိုဖွင့်ပြီး System Settings ထဲမှာ keyboard ကို Enable လုပ်ပါ။
4. Default keyboard အဖြစ် Linka ကို ရွေးပါ။
5. Voice၊ Offline Translation နဲ့ Photos permission တို့ကို သက်ဆိုင်ရာ feature သုံးချင်မှသာ ဖွင့်ပါ။

**မှတ်ချက်:** Offline Myanmar voice model က ခန့်မှန်း 18 MB၊ Offline Translation NLLB-200 model က ခန့်မှန်း 658 MB ရှိပါတယ်။ Model များကို မသုံးလိုပါက download လုပ်ရန် မလိုပါ။

---

## Features

### 1. Three keyboard layouts

- **English QWERTY** — familiar layout, optional number row, autocorrect, word suggestions and punctuation helpers.
- **Myanmar Unicode** — Myanmar-focused key arrangement, shift layer, alternate characters, visual-order vowel input, grapheme-aware deletion and smart `ာ / ါ` selection.
- **PC layout** — full computer-style QWERTY with function keys, navigation keys, Caps Lock, Ctrl and Alt support. Enable or disable PC mode from the toolbar or More menu.
- **Symbols and number pads** — dedicated symbol pages and a separate numeric pad for numbers and common operators.
- **Language switching** — switch between English, Myanmar and the optional PC layout from the keyboard.

### 2. Smart typing

- English and Myanmar suggestions, dictionary completion and corrections.
- Learned words and personal text shortcuts.
- Autocorrect with an undo option.
- Automatic capitalization, punctuation spacing and double-space period.
- Long-press alternate characters and configurable key feedback.
- Number-aware suggestions for amounts, calculations and mixed text.
- Incognito mode to avoid saving typing activity in supported fields.
- Adjustable keyboard height, key size, borders, sounds and vibration.
- Every tool panel (clipboard, AI, translate, dictionary, calculator and the rest) has a short drag bar across its top edge (WMKeyboard style): drag to resize that panel, double-tap to reset; each panel remembers its own height.
- 26 Monkeytype key-sound packs (real recordings — CherryMX, NK Creams, Akko Lavenders, Typewriter and more; Settings → Typing, tap to preview). A random variant plays per press, and switch packs play a release sound when the finger lifts.

### 3. Customizable toolbar

- Pin the tools you use most often and reorder them.
- Keep up to eight tools on the main toolbar; other tools remain in the More menu.
- Adjust toolbar icon size and appearance.
- Access clipboard, text editing, AI, voice, translation, saved text, notepad, emoji, stickers and other tools from the keyboard.
- When typing, the suggestion strip can take priority over toolbar tools; the editing and More controls remain available.

### 4. Floating keyboard

Use Linka as a movable floating keyboard instead of the standard docked layout.

- Drag the handle to reposition the keyboard.
- Resize it from its resize controls.
- Double-tap the handle to reset its position and size.
- Switch between floating and docked modes in the keyboard or Appearance settings.

### 5. Clipboard and text tools

- Clipboard history with search, pin, delete and clear controls.
- Sensitive clipboard entries are excluded from clipboard history.
- Paste copied photos into compatible apps when the required photo permission is granted.
- Text editing panel with cursor navigation, selection, cut, copy, paste, delete, undo and redo.
- Saved text snippets with quick insert and undo.
- Mini notepad for notes that stay on the device.
- Password generator with configurable length and character groups. Generated passwords are treated as sensitive clipboard content.
- Unit converter panel (⋯ More tools, pinnable): length, weight (incl. viss/tical), temperature, volume, area, speed, time and data, with swap and one-tap insert of the result line.

### 6. Emoji, GIFs and stickers

- Unicode emoji, recent emoji, skin-tone variants and kaomoji.
- Search emoji by English or Burmese words.
- Special-character and symbol collection.
- GIF search and discovery powered by GIPHY.
- Emoji Mix (MIX tab in the emoji panel, Gboard-style): pick an emoji, then tap an Emoji Kitchen mashup to send it as a sticker image — or tap ＋ to pick two emoji and get that pair's mashup. Mashup images download online from Google's CDN; the pair index is bundled.
- Create simple stickers from gallery photos with a rounded shape and border.
- Insert GIFs and stickers into apps that support Android rich-content input.

Some apps accept only static images or do not support rich-content insertion. In those apps, GIF or sticker behavior depends on the receiving app.

### 7. Voice typing

**Myanmar offline voice typing**

- Uses an on-device Myanmar speech-recognition model.
- Download the model once from Settings → Voice (approximately 18 MB).
- Audio processing and transcription happen on the device; Myanmar voice audio is not sent to a server.
- Linka checks that the model is installed before starting offline Myanmar voice typing.
- Microphone permission is required only when you use voice input.

**English voice typing**

- Uses Gemini speech transcription when configured.
- Audio is sent to Google for transcription when this online feature is used.
- An internet connection and your Gemini API key are required for Gemini voice transcription.

### 8. Translation: offline and online are separate

Linka provides two translation modes. They use different engines and have separate model and network requirements.

**Offline translation — NLLB-200**

- Runs on the device with the NLLB-200 distilled 600M INT8 model.
- Download the model from Settings → Offline Translation (approximately 658 MB).
- No internet connection is needed after the model has been downloaded.
- Available language choices are limited to the languages supported by the installed NLLB tokenizer.
- The lightweight Auto source option distinguishes Burmese from English; it is not a universal language detector.

**Online translation — Gemini**

- Uses Linka's existing Gemini integration.
- Requires an internet connection and your own Gemini API key.
- Offers the broader language picker, with 180+ language entries.
- Text submitted for online translation is sent to Google's Gemini service.

Choosing Offline does not silently switch to Gemini, and choosing Online does not use the downloaded NLLB model.

### 9. AI assistance

Optional AI tools powered by Google Gemini:

- Rewrite text in a selected tone.
- Fix spelling and grammar.
- Translate between Burmese and English.
- Shorten or summarize text.
- Suggest emoji.
- Enhance a draft prompt while preserving its original intent and constraints.
- Generate concise reply suggestions.
- Choose from 26 writing tones, including natural, formal, friendly, professional and Burmese writing styles.

AI features require your own Gemini API key. Add it in Settings → AI (Gemini). The key is stored in the app's private preferences and is not embedded as your personal key in the APK. Use a restricted API key and review Google's Gemini terms and privacy information before sending text.

### 10. Inline password autofill

On supported Android versions, Linka can display credential suggestions supplied by the Android autofill service, such as Bitwarden or Google Password Manager.

- Android and your selected password manager provide the credential suggestions.
- Linka displays the opaque suggestions supplied by Android; it does not read your password manager vault.
- Select a credential chip to fill the relevant field.
- Configure your preferred autofill service in Android Settings.

Inline suggestions depend on Android version, the password manager and the app or browser where you sign in.

### 11. Settings and personalization

Linka's settings use Material 3 styling implemented with classic Android Views.

- System, light, dark and AMOLED themes.
- Accent colors and dynamic color support where available.
- Keyboard height, key size, label size and key borders.
- Toolbar customization and icon sizing.
- Typing, suggestions, sounds and vibration controls.
- Voice and offline translation model management.
- AI, GIF and sticker settings.
- Permissions, backup and restore, and update controls.

## Privacy

Linka is designed to keep ordinary keyboard data on your device.

### Stored on your device

- Keyboard preferences and personalization.
- Clipboard history and saved text.
- Learned words and text shortcuts.
- Notepad content and emoji recents.
- Downloaded offline voice and translation models.
- API keys and optional service tokens entered in settings.

App data is stored in private app storage. Android backup is disabled for the app.

### When an internet connection is used

Network access is used for features that need it:

| Feature | Data sent / downloaded |
|---|---|
| Gemini AI and online translation | Text you choose to submit to Gemini; your API key is sent in the request header |
| Gemini English voice typing | Recorded audio submitted for transcription |
| GIPHY | Search terms and requests needed to find GIFs |
| Offline model setup | The model files you choose to download |
| App update check | Public release metadata from GitHub |
| Instant update push (FCM) | Topic subscription (`linka_updates`) with Google Firebase; the push only triggers an update check, no typing data is sent |
| APK update | The release APK you choose to download |

Myanmar offline voice recognition and NLLB offline translation run locally after their models are installed.

### Permissions

- **Microphone** — requested for voice typing only.
- **Photos / media** — used for photo paste and sticker creation.
- **Internet** — used by online features, model downloads and update checks.
- **Vibration** — used for optional key haptic feedback.
- **Install unknown apps** — Android may ask you to allow Linka to open a downloaded update APK.

Linka does not need microphone access to type normally. You can leave optional permissions disabled if you do not use the related features.

**Privacy note:** Online AI and voice features send the content you choose to process to Google. GIF search sends requests to GIPHY. Do not submit passwords, private messages or other sensitive information to online services unless you understand and accept their policies.

## Download and install

The official distribution channel is the Linka website and GitHub Releases.

1. Open the [latest Linka APK](https://github.com/L1BK0D3R/Linka/releases/latest/download/Linka.apk).
2. Download `Linka.apk` to your Android device.
3. If Android asks, allow your browser or file manager to install unknown apps.
4. Install the APK and open Linka.
5. Follow the setup steps:
   - Enable Linka in Android's keyboard settings.
   - Select Linka as the current keyboard.
   - Grant optional permissions only for the features you want.
6. Open any text field and switch to Linka.

For updates, open Linka and use its update checker, or download the newest APK from [GitHub Releases](https://github.com/L1BK0D3R/Linka/releases). Updates are verified against the installed package, version and signing certificate before Android's installer is opened.

> Android may display a security warning when installing an APK downloaded outside Google Play. Only download Linka from the official website or this repository's Releases page.

## Updating Linka

- A new release sends an instant FCM push (topic `linka_updates`) that triggers an update check and notification; an hourly background check is the fallback.
- You can also check manually in the app.
- The update dialog displays release information and lets you download the APK.
- The downloaded APK is checked for package name, version and signing-certificate match before installation.
- A normal update should install over the existing Linka installation when the signing certificate matches. Do not uninstall Linka first, or Android may remove its local app data.

### GitHub Actions build behavior

The APK workflow runs for app/build-related pushes to `main` or `master`, and for pull requests that include relevant changes.

Documentation-only changes are ignored by the APK workflow when they are limited to:
- `README.md` and other Markdown files.
- `docs/**`.
- `LICENSE` and `LICENSE.*`.
- `.github/workflows/build.yml` itself.

If the same commit also changes app or build source files, the APK workflow still runs. A manual build is available from **GitHub → Actions → Build Linka APKs → Run workflow**.

Successful non-pull-request builds publish `Linka.apk` and `update.json` to GitHub Releases.

## Build from source

### Requirements

- Android Studio or a compatible Gradle environment.
- JDK 17.
- Android SDK 34.
- Android NDK `27.2.12479018`.
- Gradle 8.7.
- GitHub Actions signing secrets or your own local signing configuration.

The repository does not include the Gradle wrapper JAR. The project currently builds the debug and release APKs through the GitHub Actions workflow.

### GitHub Actions

The recommended build method is:

1. Open the [Actions tab](https://github.com/L1BK0D3R/Linka/actions).
2. Select **Build Linka APKs**.
3. Select **Run workflow**.
4. Download the generated APK artifact or use the published release after a successful non-PR build.

The workflow uses JDK 17, Android SDK/NDK and Gradle 8.7. It builds debug and release APKs, verifies that their signing certificates match, uploads the release APK artifact and publishes releases for non-PR builds.

### Local build

Open the repository in Android Studio and configure the signing environment required by `app/build.gradle.kts` before building. The build expects:

- `LINKA_KEYSTORE_PATH`
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`
- Android SDK environment variable `ANDROID_SDK_ROOT` or `ANDROID_HOME`

Then run:

```bash
gradle assembleDebug
gradle assembleRelease
```

Do not commit keystores, signing passwords, API keys or other credentials to the repository. Use GitHub Actions Secrets for CI signing credentials.

## Distribution status

- The current public APK is distributed through the Linka website and GitHub Releases.
- Google Play distribution is not currently provided.
- The current Gradle configuration publishes one APK build; separate F-Droid and advertising build variants are not yet configured.
- The current app build does not include an AdMob integration. Any future advertising build should remain separate from a privacy-focused F-Droid build.

## Project structure

```
app/
  src/main/
    AndroidManifest.xml
    res/
      xml/method.xml
    java/com/han/linka/
      LinkaKeyboardService.kt
      Layouts.kt
      SettingsActivity.kt
      AiClient.kt
      Languages.kt
      TranslationLogic.kt
      NllbOfflineTranslationEngine.kt
      OfflineVoice.kt
      Updater.kt
      Prefs.kt
      Stores.kt
      Tools.kt
      Icons.kt
.github/workflows/
  build.yml
docs/
  index.html
```

## Credits and licenses

- **Myanmar offline speech recognition:** Freococo Myanmar ASR model and the related MBoard approach, from [eimg/mboard](https://github.com/eimg/mboard), MIT License. Linka downloads the model separately; see the upstream project for its license and attribution.
- **English dictionary:** AOSP LatinIME `en_US` + `en_GB` word lists (The Android Open Source Project, Apache License 2.0) merged with SCOWL; see `app/src/main/assets/dict/NOTICES.txt`.
- **English word frequency:** FrequencyWords by Hermit Dave (OpenSubtitles 2018), content CC BY-SA 4.0; see `app/src/main/assets/dict/NOTICES.txt`.
- **Emoji keywords:** Unicode CLDR annotations (EN + MY), Unicode License v3, plus gemoji aliases/tags (GitHub, MIT); see `app/src/main/assets/dict/NOTICES.txt`.
- **Key sounds:** recordings from [Monkeytype](https://github.com/monkeytypegame/monkeytype) (`frontend/static/sounds`, commit `d7eb4b76f3b3`), packaged by [wmkeyboard-monkeytype-sounds](https://github.com/wasi-master/wmkeyboard-monkeytype-sounds) — trimmed, downmixed to mono, levelled per set, switch sets cut into press/release samples. Monkeytype is **GPL-3.0**; the recordings are redistributed under GPL-3.0-or-later. See `app/src/main/assets/keysounds/NOTICE.txt` and `licenses/GPL-3.0.txt`.
- **Emoji font:** Noto Color Emoji, SIL Open Font License 1.1. The bundled font license is included in the app assets.
- **GIF search:** GIPHY.
- **Emoji Mix:** mashup images are Google Emoji Kitchen artwork served from Google's CDN at runtime; the bundled pair index (`app/src/main/assets/emoji/kitchen_index.txt`) was compacted from the community metadata at [xsalazar/emoji-kitchen-backend](https://github.com/xsalazar/emoji-kitchen-backend).
- **AI and online voice transcription:** Google Gemini.
- **Offline translation:** Meta NLLB-200 model. Review the model's upstream license and usage terms before redistributing model files.

Linka's application code and third-party components may have different licenses. Check the relevant license files and upstream terms before redistributing modified builds.

## Known limitations

- Offline translation requires a large model download (approximately 658 MB); supported languages depend on the installed tokenizer.
- Offline Myanmar voice typing requires its separate model download (approximately 18 MB).
- English voice transcription through Gemini requires an internet connection and sends the selected recording to Google.
- GIF and sticker insertion depends on support in the receiving app.
- Inline autofill depends on Android's autofill framework and the selected password manager.
- The public APK is currently distributed as a sideloaded GitHub release, not through Google Play.

## Contributing

Issues and suggestions are welcome. Before submitting a change, please:
- Preserve existing keyboard features unless the change explicitly requires otherwise.
- Keep the Android UI on classic Views; do not introduce Jetpack Compose.
- Keep offline and online translation behavior separate.
- Do not add gesture typing or handwriting recognition.
- Avoid adding network access or collecting user data without a clear user-facing need.

---

<p align="center">
  <strong>Linka လင်္ကာ</strong><br>
  Made for Myanmar, built for everyday typing.
</p>
