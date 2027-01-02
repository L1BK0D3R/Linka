package com.han.linka

/**
 * Settings UI language (v2.24): English or မြန်မာ.
 *
 * Deliberately NOT a word-for-word translation. Technical and
 * everyday terms Myanmar users already say in English stay English
 * (Clipboard, Emoji, GIF, AI, Backup, Floating, Toolbar, PC,
 * API key, Settings/page names, Theme, Suggestion, Sticker,
 * Notepad, Translate, Model, Privacy, Permissions, Voice...).
 * Only natural UI sentences, summaries, statuses and action
 * phrases are translated, in colloquial Burmese. Anything not in
 * the map stays exactly as written in English.
 */
object SettingsL10n {

    const val EN = "en"
    const val MY = "my"

    fun normalize(lang: String?): String = if (lang == MY) MY else EN

    fun t(lang: String, text: String): String {
        if (normalize(lang) != MY || text.isEmpty()) return text
        MY_MAP[text]?.let { return it }
        for ((regex, template) in PATTERNS) {
            val m = regex.matchEntire(text) ?: continue
            var out = template
            for (i in 1..m.groupValues.lastIndex) {
                out = out.replace("{$i}", m.groupValues[i])
            }
            return out
        }
        return text
    }

    /** Dynamic strings (counts, versions, percents...). */
    private val PATTERNS: List<Pair<Regex, String>> = listOf(
        Regex("""(\d+) tools pinned""") to "tool {1} ခု pin လုပ်ထား",
        Regex("""(\d+)% height • (\d+)dp keys • (\d+)% width""") to
            "အမြင့် {1}% • key {2}dp • အကျယ် {3}%",
        Regex("""(\d+) custom • (\d+) words""") to
            "custom {1} လုံး • စုစုပေါင်း {2} လုံး",
        Regex("""Convert to ([A-Z]{3})""") to "{1} ကို ပြောင်းမယ်",
        Regex("""GIF search • (\d+) sticker\(s\)""") to
            "GIF search • sticker {1} ခု",
        Regex("""(\d+) saved • (\d+) shortcuts""") to
            "saved {1} ခု • shortcut {2} ခု",
        Regex("""Linka (.+) · website""") to "Linka {1} · website",
        Regex("""(\d+) / (\d+) selected""") to "{1} / {2} ရွေးထား",
        Regex("""On toolbar · position (\d+)""") to
            "Toolbar မှာ ရှိ • နေရာ {1}",
        Regex("""Download & install (.+)""") to
            "{1} download လုပ်ပြီး install လုပ်မယ်",
        Regex("""Download & install (.+) \((\d+) MB\)""") to
            "{1} download လုပ်ပြီး install လုပ်မယ် ({2} MB)",
        Regex("""Update available \((.+)\)\.""") to
            "Update အသစ် ရှိတယ် ({1})။",
        Regex("""You are up to date \(latest (.+)\)\.""") to
            "နောက်ဆုံးဗားရှင်း သုံးနေတာပါ ({1})။",
        Regex("""Bug fixes and improvements in (.+)\.""") to
            "{1} မှာ bug ပြင်ထားပြီး ပိုကောင်းအောင် လုပ်ထားတယ်။",
        Regex("""Downloading… (\d+)%""") to "Download လုပ်နေတယ်… {1}%",
        Regex("""Downloading (.+)… (\d+)%""") to
            "{1} download လုပ်နေတယ်… {2}%",
        Regex("""Resuming (.+)… (\d+)%""") to
            "{1} ဆက်ပြီး download လုပ်နေတယ်… {2}%",
        Regex("""Paused at (\d+)%\. Tap Download to resume\.""") to
            "{1}% မှာ ရပ်ထားတယ်။ ဆက်လုပ်ဖို့ Download ကို နှိပ်ပါ။",
        Regex("""Downloaded and verified (.+)\. Tap Install update\.""") to
            "{1} download ပြီးပြီး စစ်ပြီးပြီ။ Install update ကို နှိပ်ပါ။",
        Regex("""(\d+) custom • (\d+) learned( • (\d+) match)?""") to
            "custom {1} လုံး • learned {2} လုံး",
        Regex("""Remove "(.+)" from your personal dictionary\?""") to
            "\"{1}\" ကို personal dictionary ကနေ ဖျက်မလား?",
        Regex("""Deleted "(.+)" """.trim()) to "\"{1}\" ဖျက်ပြီးပြီ",
        Regex("""Added "(.+)"""") to "\"{1}\" ထည့်ပြီးပြီ",
        Regex("""Saved "(.+)"""") to "\"{1}\" သိမ်းပြီးပြီ",
        Regex("""(\d+) sticker\(s\) saved""") to "sticker {1} ခု သိမ်းထား",
        Regex("""Unpinned clips expire after (\d+) hours""") to
            "pin မလုပ်ထားတဲ့ clip တွေ {1} နာရီကြာရင် ပျက်မယ်",
        Regex("""On-device learning data: (\d+) words and (\d+) context groups\.""") to
            "ဖုန်းထဲမှာ သင်ထားတာ: စာလုံး {1} လုံး၊ context {2} ခု။",
        Regex("""Imported (\d+) saved text, (\d+) shortcuts, (\d+) notes, (\d+) learned words(.*)""") to
            "saved text {1} ခု၊ shortcut {2} ခု၊ note {3} ခု၊ learned word {4} လုံး import လုပ်ပြီးပြီ{5}",
        Regex("""Rates from open\.er-api\.com, updated (.+)\. Offline, the last rates are used and the chip says "old rate"\.""") to
            "Rate တွေက open.er-api.com ကနေ ရတာ၊ {1} မှာ update လုပ်ထားတယ်။ Offline ဆိုရင် နောက်ဆုံး rate ကို သုံးပြီး chip မှာ \"old rate\" လို့ ပြမယ်။",
        Regex("""Your own rate for a pair always wins over shared and API rates — for example if you exchange QAR to MMK at a different rate\. ?(.*)""") to
            "ကိုယ်ထည့်ထားတဲ့ rate က shared နဲ့ API rate ထက် အရင် အသုံးခံမယ် — ဥပမာ QAR ကနေ MMK လဲတဲ့ rate မတူရင်ပေါ့။ {1}",
        Regex("""Shared rates from GitHub Gist, updated (.+)\. They win over API rates; your manual rate still wins over shared\. Edit the gist and the chip picks it up within an hour\.""") to
            "Shared rate တွေက GitHub Gist ကနေ ရတာ၊ {1} မှာ update လုပ်ထားတယ်။ API rate ထက် အရင် အသုံးခံမယ်၊ ကိုယ်ထည့်ထားတဲ့ manual rate ကတော့ shared ထက်လည်း အရင် အသုံးခံမယ်။ Gist ကို ပြင်ရင် တစ်နာရီအတွင်း chip မှာ ပြောင်းမယ်။",
        Regex("""Downloading and verifying (.+) \((\d+)%\)""") to
            "{1} download လုပ်ပြီး စစ်နေတယ် ({2}%)",
        Regex("""Last PC button tap: (.+)""") to
            "PC button နောက်ဆုံးနှိပ်တာ: {1}",
        Regex("""From: ([A-Z]{3})""") to "From: {1}",
        Regex("""To: ([A-Z]{3})""") to "To: {1}",
        Regex("""(.+) theme""") to "{1} theme",
        Regex("""Internet \(AI panel only\) and vibration need no prompt\.\\nLast clipboard check: (.+)""") to
            "Internet (AI panel \u1021\u1010\u103d\u1000\u103a\u1015\u1032) \u1014\u1032\u1037 vibration \u1000 \u1001\u103d\u1004\u103a\u1037\u1015\u103c\u102f\u1001\u103b\u1000\u103a \u1010\u1031\u102c\u1004\u103a\u1038\u1005\u101b\u102c \u1019\u101c\u102d\u102f\u1018\u1030\u1038\u104b\\nClipboard \u1014\u1031\u102c\u1000\u103a\u1006\u102f\u1036\u1038 \u1005\u1005\u103a\u1010\u102c: {1}",
        Regex("""Model: (.+)\\nMicrophone permission: (.+)\\nSystem voice recognition: (.+)\\nEnglish voice service: (.+) \\(on-device: (.+)\\)\\nLast voice event: (.+)""") to
            "Model: {1}\\nMicrophone \u1001\u103d\u1004\u103a\u1037\u1015\u103c\u102f\u1001\u103b\u1000\u103a: {2}\\nSystem voice recognition: {3}\\nEnglish voice service: {4} (on-device: {5})\\nVoice \u1014\u1031\u102c\u1000\u103a\u1006\u102f\u1036\u1038 event: {6}",
        Regex("""Downloaded ✓ \((\d+) MB\)""") to "Download ပြီးပြီ ✓ ({1} MB)",
        Regex("""Incomplete/corrupt \(model (.+) of (.+) bytes\) — download again""") to "မပြည့်စုံဘူး/ပျက်နေတယ် (model {1} / {2} bytes) — ပြန် download လုပ်ပါ",
        Regex("""Incomplete NLLB model • (.+)""") to "NLLB model မပြည့်စုံဘူး • {1}",
        Regex("""(\\d+) of 3 done""") to "3 ဆင့်မှာ {1} ဆင့် ပြီးပြီ",
        Regex("""✓ (.+)""") to "✓ {1}"
    )

    private val MY_MAP: Map<String, String> = mapOf(
        // ---- summaries / statuses ----
        "Enabled • မြန်မာ & English" to "ဖွင့်ထား • မြန်မာ & English",
        "Enabled • switch to use it" to "ဖွင့်ထား • သုံးဖို့ ပြောင်းလိုက်ပါ",
        "Not enabled yet" to "မဖွင့်ရသေးဘူး",
        "All off" to "အကုန် ပိတ်ထား",
        "Keyboard ready • optional features" to
            "Keyboard သုံးလို့ရပြီ • လိုချင်မှ ဖွင့်ရမယ့် feature တွေ",
        "Complete your keyboard setup" to "Keyboard setup အရင် ပြီးအောင်လုပ်ပါ",
        "On • drag pill to move" to "ဖွင့်ထား • pill ကို ဆွဲပြီး ရွှေ့လို့ရတယ်",
        "Off • docked keyboard" to "ပိတ်ထား • ပုံမှန် keyboard",
        "Off" to "ပိတ်ထား",
        "Offline မြန်မာ • ready" to "Offline မြန်မာ • အဆင်သင့်",
        "Voice input • model not downloaded" to
            "Voice input • model download မလုပ်ရသေးဘူး",
        "Ready • NLLB-200" to "အဆင်သင့် • NLLB-200",
        "Download NLLB-200 • about 658 MB" to
            "NLLB-200 download လုပ်ရန် • 658 MB လောက်",
        "Add your free API key" to "Free API key ထည့်ပါ",
        "Add your DuckDuckGo token" to "DuckDuckGo token ထည့်ပါ",
        "Token saved • generate @duck.com addresses" to
            "Token သိမ်းထား • @duck.com address ထုတ်လို့ရတယ်",
        "Export / import your data" to "Data ကို export / import လုပ်ရန်",
        "On-device processing" to "ဖုန်းထဲမှာပဲ လုပ်ဆောင်တယ်",
        "Personalize your Linka keyboard" to "Linka keyboard ကို ကိုယ်ကြိုက် ပြင်ပါ",
        "Your keyboard, your way" to "ကိုယ့် keyboard၊ ကိုယ့်စိတ်ကြိုက်",
        "No settings match your search." to "ရှာတာနဲ့ ကိုက်တဲ့ setting မရှိဘူး။",
        "Clear search" to "Search ရှင်းရန်",
        "Quick access" to "အမြန်သွားရန်",
        "Set up AI" to "AI setup လုပ်ရန်",
        "AI ready" to "AI အဆင်သင့်",
        "Suggestions on" to "Suggestion ဖွင့်ထား",
        "Typing options" to "စာရိုက်တဲ့ option တွေ",
        "Search settings" to "Settings ရှာရန်",
        "Back" to "နောက်သို့",

        // ---- getting started / setup ----
        "Welcome to Linka" to "Linka မှ ကြိုဆိုပါတယ်",
        "Let’s get your keyboard ready. Complete the first two steps to start typing. The other steps unlock optional features." to
            "Keyboard သုံးလို့ရအောင် အရင် လုပ်ကြရအောင်။ ပထမ ၂ ဆင့် ပြီးရင် စာရိုက်လို့ရပြီ။ ကျန်တာတွေက လိုချင်မှ ဖွင့်ရမယ့် feature တွေပါ။",
        "Enable Linka" to "Linka ဖွင့်ရန်",
        "Allow Linka in Android’s keyboard settings." to
            "Android keyboard settings ထဲမှာ Linka ကို ခွင့်ပြုပေးပါ။",
        "Completed" to "ပြီးပြီ",
        "Required" to "လိုအပ်တယ်",
        "Enabled" to "ဖွင့်ထား",
        "Open settings" to "Settings ဖွင့်ရန်",
        "Choose Linka as your keyboard" to "Linka ကို keyboard အဖြစ် ရွေးပါ",
        "Select Linka as keyboard" to "Linka ကို keyboard အဖြစ် ရွေးပါ",
        "Choose Linka as your current keyboard" to
            "Linka ကို အခု သုံးမယ့် keyboard အဖြစ် ရွေးပါ",
        "Select Linka from the keyboard picker." to
            "Keyboard picker ထဲက Linka ကို ရွေးပါ။",
        "After step 1" to "အဆင့် ၁ ပြီးမှ",
        "Selected" to "ရွေးထား",
        "Choose keyboard" to "Keyboard ရွေးရန်",
        "Enable Linka first, then choose it here" to
            "Linka အရင် ဖွင့်ပြီးမှ ဒီမှာ ရွေးပါ",
        "Microphone permission" to "Microphone ခွင့်ပြုချက်",
        "SMS OTP codes" to "SMS OTP code",
        "Email OTP codes" to "Email OTP code",
        "Update notifications" to "Update notification",
        "Update alerts ✓" to "Update alert ✓",
        "Update alerts ✗" to "Update alert ✗",
        "OTP paste chip" to "OTP paste chip",
        "Show SMS/email one-time codes on the toolbar" to
            "SMS/email code ကို toolbar မှာ ပြမယ်",
        "Allow SMS" to "SMS ခွင့်ပြုရန်",
        "Allow notifications" to "Notification ခွင့်ပြုရန်",
        "SMS OTP permission granted" to "SMS OTP ခွင့်ပြုပြီးပြီ",
        "SMS OTP permission denied — OTP chip stays off for SMS" to
            "SMS OTP ငြင်းလိုက်တယ် — SMS chip မပေါ်ဘူး",
        "Only needed for voice typing. Linka does not record in the background." to
            "Voice နဲ့ စာရိုက်ဖို့ပဲ လိုတာ။ Linka က နောက်ကွယ်မှာ အသံ မဖမ်းဘူး။",
        "Granted" to "ခွင့်ပြုထား",
        "Not downloaded" to "Download မလုပ်ရသေးဘူး",
        "Downloaded • NLLB files present" to "Download ပြီးပြီ • NLLB file တွေ ရှိတယ်",
        "Not downloaded • about 658 MB" to "Download မလုပ်ရသေးဘူး • 658 MB လောက်",
        "Optional" to "လိုချင်မှ",
        "Allow microphone" to "Microphone ခွင့်ပြုရန်",
        "Offline Myanmar voice" to "Offline မြန်မာ voice",
        "Download the speech model (about 18 MB) to dictate Burmese offline." to
            "မြန်မာစာ offline အသံနဲ့ ရိုက်ဖို့ speech model (18 MB လောက်) download လုပ်ပါ။",
        "Ready" to "အဆင်သင့်",
        "Optional download" to "လိုချင်မှ download လုပ်ရန်",
        "Set up voice" to "Voice setup လုပ်ရန်",
        "Offline translation" to "Offline Translate",
        "NLLB-200 model • about 658 MB. Download only if you want offline English ↔ Burmese translation." to
            "NLLB-200 model • 658 MB လောက်။ Offline English ↔ မြန်မာ Translate လိုချင်မှပဲ download လုပ်ပါ။",
        "Optional • large download" to "လိုချင်မှ • download ကြီးတယ်",
        "Set up translation" to "Translate setup လုပ်ရန်",
        "Photos access" to "Photos ခွင့်ပြုချက်",
        "Optional: paste gallery photos and create stickers from images." to
            "လိုချင်မှ: gallery ပုံတွေ paste လုပ်ဖို့နဲ့ ပုံကနေ sticker လုပ်ဖို့။",
        "Allow photos" to "Photos ခွင့်ပြုရန်",
        "Optional: add your own Gemini API key to use AI rewrite and AI voice features." to
            "လိုချင်မှ: AI rewrite နဲ့ AI voice သုံးဖို့ ကိုယ့် Gemini API key ထည့်ပါ။",
        "Configured" to "ထည့်ထား",
        "Privacy: microphone and photos are requested only for the features that use them. Offline models stay on this device. Internet access is used for downloads and online features." to
            "Privacy: microphone နဲ့ photos ကို သုံးတဲ့ feature တွေအတွက်ပဲ တောင်းတာ။ Offline model တွေက ဒီဖုန်းထဲမှာပဲ ရှိတယ်။ Internet ကို download နဲ့ online feature တွေအတွက်ပဲ သုံးတယ်။",
        "Finish setup" to "Setup ပြီးပြီ",
        "Complete steps 1 and 2 first" to "အဆင့် ၁ နဲ့ ၂ အရင် ပြီးအောင်လုပ်ပါ",
        "Enable Linka in keyboard settings first" to
            "Keyboard settings ထဲမှာ Linka အရင် ဖွင့်ပါ",
        "Choose Linka as your keyboard first" to
            "Linka ကို keyboard အဖြစ် အရင် ရွေးပါ",
        "This setup stays here until Linka is enabled and chosen as your keyboard." to
            "Linka ဖွင့်ပြီး keyboard အဖြစ် ရွေးပြီးတဲ့အထိ ဒီ setup က ဒီမှာပဲ ရှိနေမယ်။",
        "Step 1 of 2: enable Linka in Android’s keyboard settings, then choose it as your keyboard." to
            "အဆင့် ၁/၂: Android keyboard settings ထဲမှာ Linka ဖွင့်ပြီး keyboard အဖြစ် ရွေးပါ။",
        "Step 2 of 2: Linka is enabled — now choose it as your current keyboard." to
            "အဆင့် ၂/၂: Linka ဖွင့်ထားပြီ — အခု keyboard အဖြစ် ရွေးလိုက်ပါ။",
        "Open setup" to "Setup ဖွင့်ရန်",
        "Linka is ready to use" to "Linka သုံးလို့ရပြီ",
        "You can finish keyboard setup anytime from Setup" to
            "Keyboard setup ကို Setup ကနေ အချိန်မရွေး ပြီးအောင်လုပ်လို့ရတယ်",
        "You can come back to this checklist anytime from Settings → Setup." to
            "ဒီ checklist ကို Settings → Setup ကနေ အချိန်မရွေး ပြန်လာလို့ရတယ်။",
        "Enable keyboard" to "Keyboard ဖွင့်ရန်",
        "Switch keyboard" to "Keyboard ပြောင်းရန်",
        "3. Try typing" to "3. စာရိုက်ကြည့်ပါ",
        "Type here to test keyboard…" to "Keyboard စမ်းဖို့ ဒီမှာ ရိုက်ကြည့်ပါ…",
        "Globe key cycles EN / မြန်မာ / PC." to
            "Globe key နှိပ်ရင် EN / မြန်မာ / PC ပြောင်းတယ်။",
        "Done" to "ပြီးပြီ",
        "Open ›" to "ဖွင့်ရန် ›",

        // ---- about / update ----
        " · Myanmar, English & PC keyboard" to " · မြန်မာ၊ English & PC keyboard",
        "Open Linka website in browser" to "Linka website ကို browser မှာ ဖွင့်ရန်",
        "No browser found" to "Browser မတွေ့ဘူး",
        "l1bk0d3r.github.io/Linka · features & download" to
            "l1bk0d3r.github.io/Linka · feature တွေနဲ့ download",
        "Updates come from public GitHub Releases — no account or token needed. Downloads are verified before installing." to
            "Update တွေက public GitHub Releases ကနေ လာတာ — account/token မလိုဘူး။ Install မလုပ်ခင် download ကို စစ်ပေးတယ်။",
        "Not checked yet." to "မစစ်ရသေးဘူး။",
        "Working…" to "လုပ်နေတယ်…",
        "Install update" to "Update install လုပ်ရန်",
        "Allow install, then update" to "Install ခွင့်ပြုပြီးမှ update လုပ်ပါ",
        "Allow installs from this app, then tap Install again" to
            "ဒီ app ကနေ install လုပ်ခွင့် ပေးပြီးရင် Install ကို ထပ်နှိပ်ပါ",
        "Check for update" to "Update စစ်ရန်",
        "Check again" to "ထပ်စစ်ရန်",
        "Checking GitHub Releases…" to "GitHub Releases စစ်နေတယ်…",
        "Update check failed. Try again later." to
            "Update စစ်တာ မရဘူး။ နောက်မှ ထပ်ကြိုးစားပါ။",
        "Update available" to "Update အသစ် ရှိတယ်",
        "A new version is ready" to "ဗားရှင်းအသစ် အဆင်သင့်ဖြစ်ပြီ",
        "What's new" to "အသစ်ပါတာတွေ",
        "Later" to "နောက်မှ",
        "Download" to "Download လုပ်ရန်",
        "Allow installs from this app, then tap Install" to
            "ဒီ app ကနေ install လုပ်ခွင့် ပေးပြီးရင် Install ကို နှိပ်ပါ",
        "Download failed. Check your connection and storage, then retry." to
            "Download မရဘူး။ Connection နဲ့ storage စစ်ပြီး ထပ်ကြိုးစားပါ။",

        // ---- appearance / customize / floating ----
        "Settings language" to "Settings ဘာသာစကား",
        "Language for this Settings screen" to
            "ဒီ Settings screen မှာ ပြမယ့် ဘာသာစကား",
        "Keyboard accent color" to "Keyboard accent အရောင်",
        "English key label size" to "English key စာလုံးအရွယ်",
        "မြန်မာ key label size" to "မြန်မာ key စာလုံးအရွယ်",
        "Show dedicated row above letters" to
            "စာလုံးတန်းအပေါ်မှာ သီးသန့်တန်း ပြမယ်",
        "Suggestion text size" to "Suggestion စာလုံးအရွယ်",
        "Suggestion animation" to "Suggestion animation",
        "Soft wave when suggestions change" to
            "Suggestion ပြောင်းရင် ညင်ညင်သာသာ လှုပ်ပြမယ်",
        "Key press effect" to "Key နှိပ်တဲ့ effect",
        "Key dips with a soft accent ring" to
            "Key က နည်းနည်း နစ်ဝင်ပြီး accent အဝိုင်း ပြမယ်",
        "Emoji size" to "Emoji အရွယ်",
        "Computer (PC) layout" to "Computer (PC) layout",
        "Full PC QWERTY in the globe-key cycle (EN → မြန်မာ → PC); the PC button (toolbar if pinned, else ⋯) toggles it: on shows the PC layout, off shows the normal keyboard and turns this off" to
            "Globe key ပြောင်းတဲ့အထဲမှာ PC QWERTY အပြည့် ပါမယ် (EN → မြန်မာ → PC)။ PC button (pin လုပ်ထားရင် toolbar မှာ၊ မဟုတ်ရင် ⋯ ထဲမှာ) ကို နှိပ်ရင် ဖွင့်/ပိတ် ရတယ်: ဖွင့်ရင် PC layout ပြမယ်၊ ပိတ်ရင် ပုံမှန် keyboard ပြပြီး ဒါကိုပါ ပိတ်လိုက်မယ်",
        "Ctrl/Alt: tap to latch, again to lock, again for off." to
            "Ctrl/Alt: တစ်ခါနှိပ်ရင် latch၊ ထပ်နှိပ်ရင် lock၊ ထပ်နှိပ်ရင် ပိတ်မယ်။",
        "Choose which tools appear above your keyboard. Pin your favorites, then drag or use the arrows to arrange them." to
            "Keyboard အပေါ်မှာ ဘယ် tool တွေ ပြမလဲ ရွေးပါ။ ကြိုက်တာတွေ pin လုပ်ပြီး ဆွဲပြီးဖြစ်ဖြစ် မြားနဲ့ဖြစ်ဖြစ် စီပါ။",
        "Toolbar icon size (incl. ⋯ tools)" to
            "Toolbar icon အရွယ် (⋯ tool တွေပါ)",
        "Choose what appears on your keyboard toolbar. Turn tools on or off, then arrange your favorites." to
            "Keyboard toolbar မှာ ဘာပြမလဲ ရွေးပါ။ Tool တွေ ဖွင့်/ပိတ် လုပ်ပြီး ကြိုက်သလို စီပါ။",
        "Available in More" to "More ထဲမှာ ရှိတယ်",
        "Drag to reorder" to "ဆွဲပြီး အစီအစဉ် ပြောင်းရန်",
        "Move up" to "အပေါ်ရွှေ့ရန်",
        "Move down" to "အောက်ရွှေ့ရန်",
        "These tools appear directly above your keyboard." to
            "ဒီ tool တွေက keyboard အပေါ်မှာ တန်း ပေါ်မယ်။",
        "No pinned tools yet. Enable a tool below to add it." to
            "Pin လုပ်ထားတဲ့ tool မရှိသေးဘူး။ အောက်က tool တစ်ခု ဖွင့်လိုက်ရင် ထည့်ပြီးသား ဖြစ်မယ်။",
        "Enable a tool to add it to the toolbar. Maximum 8." to
            "Tool ဖွင့်လိုက်ရင် toolbar ထဲ ဝင်မယ်။ အများဆုံး 8 ခု။",
        "Reset toolbar tools" to "Toolbar tool တွေ မူရင်း ပြန်ထားရန်",
        "Keyboard height" to "Keyboard အမြင့်",
        "Key height" to "Key အမြင့်",
        "Horizontal key spacing" to "Key အလျားလိုက် အကွာအဝေး",
        "Vertical key spacing" to "Key ဒေါင်လိုက် အကွာအဝေး",
        "Keyboard width (docked)" to "Keyboard အကျယ် (docked)",
        "Height and width apply to the docked keyboard. Floating keeps its own dragged size." to
            "အမြင့်နဲ့ အကျယ်က docked keyboard အတွက်ပဲ။ Floating က ကိုယ်ဆွဲထားတဲ့ အရွယ်အတိုင်း ရှိမယ်။",
        "Apply" to "အသုံးချရန်",
        "Keyboard size applied" to "Keyboard အရွယ် ပြောင်းပြီးပြီ",
        "Reset to default" to "မူရင်း ပြန်ထားရန်",
        "Smaller movable keyboard card (drag the pill handle, resize from the bottom corners, double-tap handle to reset). Also in the keyboard ⋯ menu." to
            "ရွှေ့လို့ရတဲ့ keyboard card အသေး (pill handle ကို ဆွဲရွှေ့၊ အောက်ထောင့်တွေကနေ အရွယ်ချိန်၊ handle ကို double-tap လုပ်ရင် မူရင်း ပြန်ရောက်)။ Keyboard ⋯ menu ထဲမှာလည်း ရှိတယ်။",
        "Saved floating position and size are kept while floating is off. Reset returns the card to its default place and size." to
            "Floating ပိတ်ထားလည်း သိမ်းထားတဲ့ နေရာနဲ့ အရွယ် ကျန်နေမယ်။ Reset လုပ်ရင် card က မူရင်းနေရာနဲ့ အရွယ် ပြန်ရောက်မယ်။",
        "Reset floating position" to "Floating နေရာ မူရင်း ပြန်ထားရန်",
        "Floating position reset" to "Floating နေရာ မူရင်း ပြန်ရောက်ပြီ",

        // ---- typing ----
        "Keyboard gestures" to "Keyboard gesture တွေ",
        "• Drag on the spacebar to move the cursor\n• Swipe left on Backspace to delete a word\n• Double-tap Myanmar keys for hints\n• Press Backspace after auto-correct to undo" to
            "• Spacebar ပေါ် ဆွဲရင် cursor ရွှေ့မယ်\n• Backspace ကို ဘယ်ဘက် swipe လုပ်ရင် စာလုံးတစ်လုံး ဖျက်မယ်\n• မြန်မာ key တွေ double-tap လုပ်ရင် hint စာလုံး ရမယ်\n• Auto-correct ပြီးရင် Backspace နှိပ်ရင် မူရင်း ပြန်ရမယ်",
        "Dismiss" to "ပိတ်ရန်",
        "Word suggestions above the keys" to "Key တွေအပေါ်မှာ စာလုံး suggestion ပြမယ်",
        "Next-word prediction" to "နောက်စာလုံး ခန့်မှန်းတာ",
        "Rank completions by the previous word (learned on-device)" to
            "ရှေ့စာလုံးပေါ် မူတည်ပြီး suggestion စီပေးမယ် (ဖုန်းထဲမှာပဲ သင်ထားတာ)",
        "Emoji suggestions" to "Emoji suggestion",
        "Show an emoji for exact words like hello or ကျေးဇူး" to
            "hello ဒါမှမဟုတ် ကျေးဇူး လို စာလုံးအတိအကျဆိုရင် emoji ပြမယ်",
        "On key press" to "Key နှိပ်တဲ့အခါ",
        "Vibration intensity" to "Vibration အား",
        "Sound on keypress" to "Key နှိပ်ရင် အသံထွက်တာ",
        "Key click — tap Test to hear it" to
            "Key click အသံ — Test နှိပ်ပြီး နားထောင်ကြည့်",
        "Key sound volume" to "Key အသံ volume",
        "Test key sound" to "Key အသံ စမ်းရန်",
        "Key sound" to "Key အသံ",
        "Tap a sound to hear it — Monkeytype recordings (GPL-3.0)" to "အသံကို နှိပ်ပြီး နားထောင်ကြည့် — Monkeytype recordings (GPL-3.0)",
        "Auto-capitalize sentences" to "စာကြောင်းအစ စာလုံးကြီး အလိုအလျောက်",
        "Double-space for period" to "Space နှစ်ခါနှိပ်ရင် period",
        "Auto space after punctuation" to "Punctuation နောက်မှာ space အလိုအလျောက်",
        "English: add a space after . , ! ? ; :" to
            "English: . , ! ? ; : နောက်မှာ space ထည့်ပေးမယ်",
        "Enter inserts a line break in WhatsApp instead of sending" to
            "WhatsApp မှာ Enter က ပို့မယ့်အစား စာကြောင်းအသစ် ဆင်းပေးမယ်",
        "After copying" to "Copy လုပ်ပြီးတဲ့အခါ",
        "Tall ါ after ခ ဂ င ဒ ပ ဝ, short ာ otherwise (incl. ော/ေါ)" to
            "ခ ဂ င ဒ ပ ဝ နောက်မှာ ါ အရှည်၊ ကျန်တာမှာ ာ အတို (ော/ေါ ပါ)",
        "Choose how to type ေ and automatically arrange Myanmar characters correctly. Off: consonant first, then ေ. On: ေ before the consonant." to
            "ေ ကို ဘယ်လိုရိုက်မလဲ ရွေးပါ၊ မြန်မာစာလုံးတွေ အလိုအလျောက် မှန်အောင် စီပေးမယ်။ ပိတ်ထားရင်: ဗျည်းအရင်၊ ပြီးမှ ေ။ ဖွင့်ထားရင်: ေ ကို ဗျည်းရှေ့မှာ ရိုက်။",
        "Long-press delay" to "Long-press ကြာချိန်",
        "Myanmar key double-tap window" to "မြန်မာ key double-tap အချိန်",
        "Hold a key and slide for its alternate. Flick Space to switch language; hold Space and drag in any direction for the 2D cursor." to
            "Key ကို ဖိပြီး ဆွဲရင် alternate စာလုံး ရမယ်။ Space ကို flick လုပ်ရင် ဘာသာစကား ပြောင်းမယ်၊ Space ကို ဖိပြီး ဆွဲရင် cursor ကို ကြိုက်တဲ့ဘက် ရွှေ့လို့ရတယ်။",
        "Clear learned words & predictions" to
            "သင်ထားတဲ့ စာလုံးနဲ့ ခန့်မှန်းတာတွေ ရှင်းရန်",
        "Clear typing data?" to "စာရိုက်တဲ့ data ရှင်းမလား?",
        "This removes learned words and on-device next-word predictions. Your saved text and shortcuts will stay." to
            "သင်ထားတဲ့ စာလုံးနဲ့ ဖုန်းထဲက နောက်စာလုံး ခန့်မှန်းတာတွေ ပျက်မယ်။ Saved text နဲ့ shortcut တွေတော့ ကျန်မယ်။",
        "Clear" to "ရှင်းရန်",
        "Learned typing data cleared" to "သင်ထားတဲ့ data ရှင်းပြီးပြီ",

        // ---- currency ----
        "Type an amount like \"100 USD\" or \"၁၀၀ ဒေါ်လာ\" and tap the chip to insert the converted amount. \"100 USD to MMK\" picks the target. Long-press the chip to change the default currency." to
            "\"100 USD\" ဒါမှမဟုတ် \"၁၀၀ ဒေါ်လာ\" လို ရိုက်ပြီး chip ကို နှိပ်ရင် ပြောင်းပြီးသား ပမာဏ ထည့်ပေးမယ်။ \"100 USD to MMK\" ဆိုရင် ပြောင်းမယ့် currency ရွေးပြီးသား။ Chip ကို long-press လုပ်ရင် default currency ပြောင်းလို့ရတယ်။",
        "Show converter chip" to "Converter chip ပြရန်",
        "Convert to (default)" to "ပြောင်းမယ့် currency (default)",
        "Convert to" to "ပြောင်းမယ့် currency",
        "Rates from open.er-api.com (free, no key) download the first time you type an amount." to
            "Rate တွေက open.er-api.com (free၊ key မလို) ကနေ ပမာဏ ပထမဆုံး ရိုက်တဲ့အခါ download လုပ်မယ်။",
        "No manual rates yet." to "Manual rate မရှိသေးဘူး။",
        "Add manual rate" to "Manual rate ထည့်ရန်",
        "Clear manual rates" to "Manual rate တွေ ရှင်းရန်",
        "Manual rates cleared — shared/API rates apply" to
            "Manual rate တွေ ရှင်းပြီးပြီ — shared/API rate သုံးမယ်",
        "Shared rates" to "Shared rate တွေ",
        "Shared rates from GitHub Gist download when you type an amount. They win over API rates; your manual rate still wins over shared. No account needed to read them." to
            "Shared rate တွေက GitHub Gist ကနေ ပမာဏ ရိုက်တဲ့အခါ download လုပ်မယ်။ API rate ထက် အရင် အသုံးခံမယ်၊ ကိုယ်ထည့်ထားတဲ့ manual rate ကတော့ shared ထက်လည်း အရင် အသုံးခံမယ်။ ဖတ်ဖို့ account မလိုဘူး။",
        "Manual rate removed" to "Manual rate ဖျက်ပြီးပြီ",
        "From currency" to "From currency ရွေးရန်",
        "To currency" to "To currency ရွေးရန်",
        "Example: if 1 QAR exchanges for 600 MMK, pick QAR → MMK and enter 600." to
            "ဥပမာ: 1 QAR ကို 600 MMK နဲ့ လဲရရင် QAR → MMK ရွေးပြီး 600 ထည့်ပါ။",
        "Pick two different currencies" to "Currency နှစ်မျိုး မတူတာ ရွေးပါ",
        "Enter a rate above 0" to "0 ထက် ကြီးတဲ့ rate ထည့်ပါ",

        // ---- personal dictionary ----
        "Your words" to "ကိုယ့်စာလုံးတွေ",
        "Custom words you add here rank first in suggestions. Learned words are picked up as you type — delete any that were learned by mistake. Words are included in Backup export/import." to
            "ဒီမှာ ထည့်ထားတဲ့ custom စာလုံးတွေက suggestion မှာ အရင်ဆုံး ပေါ်မယ်။ Learned စာလုံးတွေက စာရိုက်ရင်း သင်သွားတာ — မှားသင်ထားတာရှိရင် ဖျက်လိုက်ပါ။ စာလုံးတွေက Backup export/import ထဲမှာ ပါမယ်။",
        "No words match your search." to "ရှာတာနဲ့ ကိုက်တဲ့ စာလုံး မရှိဘူး။",
        "No words yet. Add a name or word you use often." to
            "စာလုံး မရှိသေးဘူး။ မကြာခဏ သုံးတဲ့ နာမည် ဒါမှမဟုတ် စာလုံး ထည့်ပါ။",
        "Delete word?" to "စာလုံး ဖျက်မလား?",
        "Showing first 150 — search to narrow down." to
            "ပထမ 150 လုံးပဲ ပြထားတယ် — ရှာပြီး ကျဉ်းလိုက်ပါ။",
        "Search words" to "စာလုံး ရှာရန်",
        "Add a custom word" to "Custom စာလုံး ထည့်ရန်",
        "Enter one word (2–40 characters)" to
            "စာလုံးတစ်လုံးပဲ ထည့်ပါ (2–40 လုံး)",
        "Export / import via Backup" to "Backup ကနေ export / import လုပ်ရန်",
        "One word" to "စာလုံးတစ်လုံး",
        "Edit word" to "စာလုံး ပြင်ရန်",
        "Could not save. Please try again." to
            "သိမ်းလို့ မရဘူး။ ထပ်ကြိုးစားပါ။",

        // ---- voice / NLLB ----
        "Model downloaded. Tap the mic on the Myanmar layout and speak — works offline, audio never leaves this device." to
            "Model download ပြီးပြီ။ မြန်မာ layout မှာ mic နှိပ်ပြီး ပြောပါ — offline ရတယ်၊ အသံက ဒီဖုန်းကနေ မထွက်ဘူး။",
        "Download the Myanmar speech model once (about 18 MB) to dictate Burmese offline with the mic button. Without it, voice is transcribed by Gemini with your API key (English voice always uses Gemini; audio is sent to Google only while dictating)." to
            "Mic button နဲ့ မြန်မာစာ offline အသံရိုက်ဖို့ speech model (18 MB လောက်) တစ်ခါ download လုပ်ပါ။ မရှိရင် voice ကို ကိုယ့် API key နဲ့ Gemini က စာပြောင်းပေးမယ် (English voice က အမြဲ Gemini ပဲ၊ အသံက ပြောနေတုန်းပဲ Google ကို ပို့တာ)။",
        "Test voice setup" to "Voice setup စမ်းရန်",
        "Testing model…" to "Model စမ်းနေတယ်…",
        "Test failed. Check microphone permission and model setup." to
            "စမ်းတာ မရဘူး။ Microphone ခွင့်ပြုချက်နဲ့ model setup စစ်ပါ။",
        "Grant microphone permission" to "Microphone ခွင့်ပြုရန်",
        "Downloading…" to "Download လုပ်နေတယ်…",
        "Pause download" to "Download ရပ်ထားမယ်",
        "Download / re-download voice model (18 MB)" to
            "Voice model download / ပြန် download လုပ်ရန် (18 MB)",
        "Voice model ready — tap mic on Myanmar layout" to
            "Voice model အဆင်သင့် — မြန်မာ layout မှာ mic နှိပ်ပါ",
        "Model download failed. Check your connection and available storage." to
            "Model download မရဘူး။ Connection နဲ့ storage စစ်ပါ။",
        "Download failed: Check your internet connection and retry. — tap Download to retry" to
            "Download မရဘူး: internet connection စစ်ပြီး ထပ်ကြိုးစားပါ။ — Download နှိပ်ပြီး ထပ်လုပ်ပါ",
        "Delete voice model" to "Voice model ဖျက်ရန်",
        "Voice model deleted" to "Voice model ဖျက်ပြီးပြီ",
        "Download the NLLB-200 distilled 600M INT8 model once (about 658 MB). Translation runs on this device without Internet or a Gemini API key. The current Linka integration supports English ↔ Burmese." to
            "NLLB-200 distilled 600M INT8 model (658 MB လောက်) တစ်ခါ download လုပ်ပါ။ Translate က Internet ရော Gemini API key ရော မလိုဘဲ ဒီဖုန်းထဲမှာပဲ လုပ်တယ်။ အခု Linka မှာ English ↔ မြန်မာ ရတယ်။",
        "Non-commercial use only · CC-BY-NC-4.0. Attribution: Meta AI / NLLB Team, Xenova, and boat1603. Downloads are SHA-256 verified." to
            "Non-commercial သုံးဖို့ပဲ · CC-BY-NC-4.0။ Attribution: Meta AI / NLLB Team, Xenova, boat1603။ Download တွေကို SHA-256 နဲ့ စစ်တယ်။",
        "Downloading NLLB-200…" to "NLLB-200 download လုပ်နေတယ်…",
        "Download NLLB-200 (about 658 MB)" to
            "NLLB-200 download လုပ်ရန် (658 MB လောက်)",
        "Preparing NLLB download…" to "NLLB download ပြင်နေတယ်…",
        "NLLB-200 is ready for offline translation" to
            "NLLB-200 offline Translate အတွက် အဆင်သင့်",
        "NLLB download cancelled." to "NLLB download ရပ်လိုက်ပြီ။",
        "NLLB download failed. Check your connection and retry." to
            "NLLB download မရဘူး။ Connection စစ်ပြီး ထပ်ကြိုးစားပါ။",
        "Cancel download" to "Download ရပ်ရန်",
        "Cancelling NLLB download…" to "NLLB download ရပ်နေတယ်…",
        "Test NLLB · English → Myanmar" to "NLLB စမ်းရန် · English → မြန်မာ",
        "Loading NLLB and translating a test sentence…" to
            "NLLB တင်ပြီး စမ်းစာကြောင်း Translate လုပ်နေတယ်…",
        "NLLB test failed: Check model files and available storage, then retry." to
            "NLLB စမ်းတာ မရဘူး: model file တွေနဲ့ storage စစ်ပြီး ထပ်ကြိုးစားပါ။",
        "Delete NLLB model" to "NLLB model ဖျက်ရန်",
        "Delete NLLB model?" to "NLLB model ဖျက်မလား?",
        "This removes about 658 MB of downloaded NLLB model files." to
            "Download လုပ်ထားတဲ့ NLLB model file 658 MB လောက် ပျက်မယ်။",
        "NLLB model deleted" to "NLLB model ဖျက်ပြီးပြီ",

        // ---- permissions / saved / shortcuts ----
        "Only for the voice button." to "Voice button အတွက်ပဲ။",
        "Grant ›" to "ခွင့်ပြုရန် ›",
        "Selected photos only — new screenshots are not visible. Allow all photos for the screenshot Paste photo chip." to
            "ရွေးထားတဲ့ ပုံတွေပဲ — screenshot အသစ်တွေ မမြင်ရဘူး။ Screenshot Paste photo chip အတွက် ပုံအကုန် ခွင့်ပြုပါ။",
        "For the screenshot Paste photo chip, pasting copied photos and making stickers from gallery images." to
            "Screenshot Paste photo chip၊ copy လုပ်ထားတဲ့ ပုံ paste လုပ်ဖို့နဲ့ gallery ပုံကနေ sticker လုပ်ဖို့အတွက်ပါ။",
        "Allow all ›" to "အကုန် ခွင့်ပြုရန် ›",
        "Reusable replies, address, links — insert from the bookmark button on the keyboard." to
            "ပြန်သုံးတဲ့ reply တွေ၊ လိပ်စာ၊ link တွေ — keyboard က bookmark button ကနေ ထည့်ပါ။",
        "Add saved text…" to "Saved text ထည့်ရန်…",
        "Add saved text" to "Saved text ထည့်ရန်",
        "Delete saved text" to "Saved text ဖျက်ရန်",
        "Type the shortcut then Space to expand it (case-sensitive; Backspace right after undoes it). Example: omw → On my way!" to
            "Shortcut ရိုက်ပြီး Space နှိပ်ရင် အပြည့် ပေါ်လာမယ် (case-sensitive၊ ချက်ချင်း Backspace နှိပ်ရင် မူရင်း ပြန်ရ)။ ဥပမာ: omw → On my way!",
        "Shortcut (e.g. omw)" to "Shortcut (ဥပမာ omw)",
        "Expands to…" to "အပြည့်ပေါ်မယ့်စာ…",
        "Add shortcut" to "Shortcut ထည့်ရန်",
        "Delete shortcut" to "Shortcut ဖျက်ရန်",

        // ---- AI / Duck / GIF ----
        "Your own key, stored on this device only. Free key: aistudio.google.com" to
            "ကိုယ့် key၊ ဒီဖုန်းထဲမှာပဲ သိမ်းထားတယ်။ Free key: aistudio.google.com",
        "Model (default: gemini-3.5-flash-lite, free tier)" to
            "Model (default: gemini-3.5-flash-lite, free tier)",
        "AI settings saved" to "AI settings သိမ်းပြီးပြီ",
        "Generate private @duck.com forwarding addresses from the keyboard toolbar (Duck email tool). Paste your own DuckDuckGo Email token; it is stored on this device only and never built into the app." to
            "Keyboard toolbar (Duck email tool) ကနေ private @duck.com forwarding address ထုတ်ပါ။ ကိုယ့် DuckDuckGo Email token ကို paste လုပ်ပါ၊ ဒီဖုန်းထဲမှာပဲ သိမ်းထားပြီး app ထဲမှာ ထည့်ဆောက်ထားတာ မဟုတ်ဘူး။",
        "Duck email token saved" to "Duck email token သိမ်းပြီးပြီ",
        "GIF search uses GIPHY — no setup needed. Optionally enter your own GIPHY key to override; it is stored on this device only. Leave the key blank to use the built-in GIPHY key." to
            "GIF search က GIPHY သုံးတာ — setup မလိုဘူး။ ကိုယ့် GIPHY key ထည့်ချင်ရင် ထည့်လို့ရတယ်၊ ဒီဖုန်းထဲမှာပဲ သိမ်းထားမယ်။ Key ကို အလွတ်ထားရင် built-in GIPHY key သုံးမယ်။",
        "GIPHY API key (optional)" to "GIPHY API key (လိုချင်မှ)",
        "GIF settings saved" to "GIF settings သိမ်းပြီးပြီ",

        // ---- backup / sticker / privacy ----
        "Export everything — settings, saved text, shortcuts, notes and learned words — to a JSON file. API keys are included only encrypted with a password you set in the popup (or Skip to leave them out). Import merges your data and replaces settings." to
            "အကုန်လုံး — settings, saved text, shortcut, note, learned word — ကို JSON file အဖြစ် export လုပ်ပါ။ API key တွေက popup မှာ ထားတဲ့ password နဲ့ encrypt လုပ်ပြီးမှပဲ ပါမယ် (မပါချင်ရင် Skip)။ Import လုပ်ရင် data တွေ ပေါင်းပြီး settings က အစားထိုးမယ်။",
        "Export backup" to "Backup export လုပ်ရန်",
        "Import backup" to "Backup import လုပ်ရန်",
        "Backup password" to "Backup password",
        "Encrypt API keys?" to "API key တွေ encrypt လုပ်မလား?",
        "Set a password to include your API keys encrypted in the backup. You will need the same password to restore them. Skip to export without keys." to
            "API key တွေကို encrypt လုပ်ပြီး backup ထဲ ထည့်ဖို့ password ထားပါ။ ပြန်ယူတဲ့အခါ အဲဒီ password ပဲ လိုမယ်။ Key မပါဘဲ export လုပ်ချင်ရင် Skip လုပ်ပါ။",
        "Skip" to "ကျော်ရန်",
        "Use at least 8 characters, or Skip" to
            "အနည်းဆုံး 8 လုံး ထည့်ပါ၊ ဒါမှမဟုတ် Skip လုပ်ပါ",
        "Encrypted API keys" to "Encrypt လုပ်ထားတဲ့ API key တွေ",
        "This backup contains API keys encrypted with a password. Enter it to restore them, or Skip to restore everything else." to
            "ဒီ backup ထဲမှာ password နဲ့ encrypt လုပ်ထားတဲ့ API key တွေ ပါတယ်။ ပြန်ယူဖို့ password ထည့်ပါ၊ ဒါမှမဟုတ် Skip လုပ်ပြီး ကျန်တာ အကုန် ပြန်ယူပါ။",
        "Skip keys" to "Key တွေ ကျော်ရန်",
        "Enter the password, or Skip keys" to
            "Password ထည့်ပါ၊ ဒါမှမဟုတ် key တွေ ကျော်ပါ",
        "Turn a photo into a sticker (square crop, rounded corners, white border). Stickers appear in the keyboard's Sticker panel — tap to send, long-press to delete." to
            "ပုံကို sticker လုပ်ပါ (စတုရန်း crop၊ ထောင့်ဝိုင်း၊ အဖြူဘောင်)။ Sticker တွေက keyboard ရဲ့ Sticker panel မှာ ပေါ်မယ် — နှိပ်ရင် ပို့မယ်၊ long-press လုပ်ရင် ဖျက်မယ်။",
        "Create sticker from photo" to "ပုံကနေ sticker လုပ်ရန်",
        "Sticker — long-press to delete" to "Sticker — long-press လုပ်ရင် ဖျက်မယ်",
        "Sticker deleted" to "Sticker ဖျက်ပြီးပြီ",
        "Auto-expire unpinned clipboard items" to
            "Pin မလုပ်ထားတဲ့ Clipboard item တွေ အလိုအလျောက် ပျက်တာ",
        "Never" to "ဘယ်တော့မှ မပျက်",
        "1 hour" to "1 နာရီ",
        "24 hours" to "24 နာရီ",
        "Clipboard expiry disabled" to "Clipboard သက်တမ်းကုန်တာ ပိတ်ထား",
        "Clear learned typing data" to "သင်ထားတဲ့ စာရိုက် data ရှင်းရန်",
        "This removes learned words and next-word predictions stored on this device. Saved text, shortcuts and clipboard history are not affected." to
            "ဒီဖုန်းထဲ သိမ်းထားတဲ့ learned word နဲ့ နောက်စာလုံး ခန့်မှန်းတာတွေ ပျက်မယ်။ Saved text၊ shortcut နဲ့ Clipboard history ကို မထိဘူး။",
        "Open autofill settings" to "Autofill settings ဖွင့်ရန်",

        // ---- permission dialogs / toasts ----
        "Microphone permission granted" to "Microphone ခွင့်ပြုပြီးပြီ",
        "Microphone permission denied — voice input stays off" to
            "Microphone ခွင့် မရဘူး — voice input ပိတ်ထားမယ်",
        "Photos permission granted" to "Photos ခွင့်ပြုပြီးပြီ",
        "Photos permission denied — photo paste still works from clipboard" to
            "Photos ခွင့် မရဘူး — Clipboard ကနေ ပုံ paste လုပ်တာတော့ ရတယ်",
        "Backup exported (API keys not included)" to
            "Backup export ပြီးပြီ (API key မပါ)",
        "Backup exported (API keys encrypted)" to
            "Backup export ပြီးပြီ (API key encrypt လုပ်ထား)",
        "Backup export failed — check available storage and try again." to
            "Backup export မရဘူး — storage စစ်ပြီး ထပ်ကြိုးစားပါ။",
        "Invalid backup file — choose a Linka JSON export." to
            "Backup file မမှန်ဘူး — Linka JSON export ကို ရွေးပါ။",
        "Sticker created — open the Sticker panel on the keyboard" to
            "Sticker လုပ်ပြီးပြီ — keyboard က Sticker panel ဖွင့်ပါ",
        "Could not create sticker — choose a valid image and try again." to
            "Sticker လုပ်လို့ မရဘူး — ပုံမှန်တစ်ပုံ ရွေးပြီး ထပ်ကြိုးစားပါ။",
        "Microphone is blocked for this app. Open Android app settings and allow Microphone, then come back." to
            "ဒီ app အတွက် Microphone ပိတ်ထားတယ်။ Android app settings ဖွင့်ပြီး Microphone ခွင့်ပြုပြီးမှ ပြန်လာပါ။",
        "Open app settings" to "App settings ဖွင့်ရန်",
        "Not now" to "အခုမဟုတ်သေးဘူး",
        "The microphone is used only when you tap the mic button, to turn speech into text with Android speech recognition. Nothing is recorded or stored." to
            "Microphone ကို mic button နှိပ်တဲ့အခါပဲ သုံးတာ၊ Android speech recognition နဲ့ အသံကို စာပြောင်းဖို့ပါ။ ဘာမှ record မလုပ်ဘူး၊ မသိမ်းဘူး။",
        "Continue" to "ဆက်လုပ်ရန်",
        "Select photos" to "ပုံ ရွေးရန်",
        "Photos permission" to "Photos ခွင့်ပြုချက်",
        "Photos is blocked for this app. Open Android app settings and allow Photos, then come back." to
            "ဒီ app အတွက် Photos ပိတ်ထားတယ်။ Android app settings ဖွင့်ပြီး Photos ခွင့်ပြုပြီးမှ ပြန်လာပါ။",
        "Photos access is used only for pasting copied photos and making stickers from gallery images. Nothing is uploaded." to
            "Photos ကို copy လုပ်ထားတဲ့ ပုံ paste လုပ်ဖို့နဲ့ gallery ပုံကနေ sticker လုပ်ဖို့ပဲ သုံးတာ။ ဘာမှ upload မလုပ်ဘူး။"        ,
        "Typing, learned words and clipboard stay on this device. Network is used only for AI and GIF search (your keys), the voice model download, and update checks.\n\nPassword autofill: on login fields this keyboard shows inline suggestions from your chosen autofill service (e.g. Bitwarden). The keyboard cannot read your vault \u2014 Android hands it opaque chips, and tapping one fills the field. Set Bitwarden as the autofill service and set Bitwarden \u2192 Settings \u2192 Autofill \u2192 Display autofill suggestions = Inline for the chips to appear here.\n\nIn Chrome, also enable third-party autofill (Chrome \u2192 Settings \u2192 Autofill services \u2192 Autofill using another provider), or test in an app login instead." to
            "\u1005\u102c\u101b\u102d\u102f\u1000\u103a\u1010\u102c\u104a learned word \u1014\u1032\u1037 Clipboard \u1000 \u1012\u102e\u1016\u102f\u1014\u103a\u1038\u1011\u1032\u103a\u1019\u103e\u102c\u1015\u1032 \u101b\u103e\u102d\u1010\u101a\u103a\u104b Network \u1000\u102d\u102f AI \u1014\u1032\u1037 GIF search (\u1000\u102d\u102f\u101a\u103a\u1037 key \u1010\u103d\u1031)\u104a voice model download \u1014\u1032\u1037 update \u1005\u1005\u103a\u1016\u102d\u102f\u1015\u1032 \u101e\u102f\u1036\u1038\u1010\u101a\u103a\u104b\n\nPassword autofill: login field \u1010\u103d\u1031\u1019\u103e\u102c \u1012\u102e keyboard \u1000 \u1000\u102d\u102f\u101a\u103a\u101b\u103d\u1031\u1038\u1011\u102c\u1038\u1010\u1032\u1037 autofill service (\u1025\u1015\u1019\u102c Bitwarden) \u1000 inline suggestion \u1015\u103c\u1015\u1031\u1038\u1019\u101a\u103a\u104b Keyboard \u1000 vault \u1000\u102d\u102f \u1016\u1010\u103a\u101c\u102d\u102f\u1037 \u1019\u101b\u1018\u1030\u1038 \u2014 Android \u1000 chip \u1010\u103d\u1031\u1015\u1032 \u1015\u1031\u1038\u1010\u102c\u104a \u1014\u103e\u102d\u1015\u103a\u101c\u102d\u102f\u1000\u103a\u101b\u1004\u103a field \u1011\u1032 \u1016\u103c\u100a\u103a\u1037\u1015\u1031\u1038\u1019\u101a\u103a\u104b Bitwarden \u1000\u102d\u102f autofill service \u1011\u102c\u1038\u1015\u103c\u102e\u1038 Bitwarden \u2192 Settings \u2192 Autofill \u2192 Display autofill suggestions = Inline \u1011\u102c\u1038\u1019\u103e chip \u1010\u103d\u1031 \u1012\u102e\u1019\u103e\u102c \u1015\u1031\u103a\u1019\u101a\u103a\u104b\n\nChrome \u1019\u103e\u102c\u1006\u102d\u102f\u101b\u1004\u103a third-party autofill \u1000\u102d\u102f\u1015\u102b \u1016\u103d\u1004\u103a\u1015\u102b (Chrome \u2192 Settings \u2192 Autofill services \u2192 Autofill using another provider)\u104a \u1012\u102b\u1019\u103e\u1019\u101f\u102f\u1010\u103a app login \u1010\u1005\u103a\u1001\u102f\u1001\u102f\u1019\u103e\u102c \u1005\u1019\u103a\u1038\u1015\u102b\u104b"

    )
}
