import com.han.linka.Dictionary
import com.han.linka.LanguageDetection
import com.han.linka.MyDictionary
import com.han.linka.EmojiKeywords
import com.han.linka.NGramLogic
import com.han.linka.SmartSuggestionLogic
import com.han.linka.SortedWordIndex
import java.io.File

// Bilingual dictionary engine tests. Loads the real bundled assets
// (run from repo root by tests/run-tests.sh).
var failures = 0
var checks = 0
fun check(name: String, cond: Boolean) {
    checks++
    if (!cond) { failures++; println("FAIL: $name") }
}

fun main() {
    val en = File("app/src/main/assets/dict/en.txt").readLines()
    val my = File("app/src/main/assets/dict/my.txt").readLines()
    check("en asset sorted+deduped", en == en.distinct().sorted())
    check("my asset sorted+deduped", my == my.distinct().sorted())
    check("en size >150k (AOSP merged v2.70)", en.size > 150_000)
    check("my size >20k", my.size > 20_000)
    val enFreq = File("app/src/main/assets/dict/en_freq.txt").readLines()
    check("en_freq size >40k", enFreq.size > 40_000)
    check("en_freq most frequent first", enFreq.take(3) ==
        listOf("you", "i", "the"))
    Dictionary.installEnglish(en)
    Dictionary.installFrequency(enFreq)
    check("frequency installed", Dictionary.frequencySize == enFreq.size)
    MyDictionary.install(my)
    check("imported sizes", Dictionary.importedSize == en.size &&
        MyDictionary.importedSize == my.size)

    // English completion + ranking (learned first, then built-in).
    val hel = Dictionary.suggest("hel", emptyList()); println("hel=$hel")
    check("hel -> hello/help/helpful", hel.containsAll(
        listOf("hello", "help", "helpful")))
    check("learned wins", Dictionary.suggest("hel", listOf("heliumx"))
        .first() == "heliumx")
    check("capitalization preserved",
        Dictionary.suggest("Hel", emptyList()).first()
            .first().isUpperCase() &&
            "Hello" in Dictionary.suggest("Hel", emptyList()))
    check("no self-repeat", "hello" !in Dictionary.suggest("hello", emptyList()))
    check("GB+US variants", Dictionary.isKnownEnglish("organise") &&
        Dictionary.isKnownEnglish("organize"))
    check("contraction known", Dictionary.isKnownEnglish("don't"))

    // Correction: conservative, valid words never corrected.
    check("thak correction offered",
        "thank" in Dictionary.corrections("thak"))
    check("valid word not corrected",
        Dictionary.autoCorrect("hello", emptyList()) == null &&
        Dictionary.autoCorrect("organise", emptyList()) == null)
    check("known typo autocorrects",
        Dictionary.autoCorrect("teh", emptyList()) == "the")

    // v2.22 keyboard-aware autocorrect corpus: adjacent-key slips,
    // transpositions, missing/extra letters.
    val corpus = mapOf(
        "heaf" to "head", "gead" to "head", "teh" to "the",
        "recieve" to "receive", "seperate" to "separate",
        "definately" to "definitely", "becuase" to "because",
        "freind" to "friend", "keybaord" to "keyboard",
        "mesage" to "message", "tomorow" to "tomorrow",
        "moring" to "morning", "nigth" to "night",
        "hapy" to "happy", "birhtday" to "birthday",
        "thak" to "thank", "helllo" to "hello",
        "wrld" to "world", "peple" to "people",
        "langauge" to "language", "goverment" to "government",
        "yesteday" to "yesterday", "addres" to "address",
        "libary" to "library", "enviroment" to "environment"
    )
    for ((typo, want) in corpus) {
        val got = Dictionary.autoCorrect(typo, emptyList())
        println("autocorrect $typo -> $got (want $want)")
        check("autocorrect $typo", got == want)
    }
    check("capitalized typo", Dictionary.autoCorrect("Heaf", emptyList()) == "Head")
    check("custom word never corrected",
        Dictionary.autoCorrect("heaf", listOf("heaf")) == null)
    check("gibberish not corrected",
        Dictionary.autoCorrect("xqzwkj", emptyList()) == null)
    check("corrections rank head first",
        Dictionary.corrections("heaf").firstOrNull() == "head")

    // Myanmar correction: missing final sign still suggests the word.
    check("myanmar missing-sign correction",
        MyDictionary.suggest("ကျေးဇူ", emptyList())
            .any { it.startsWith("ကျေးဇူး") })

    // v2.48: inflections/places/apps SCOWL base forms lacked are
    // suggested, known, and never autocorrected away.
    for (w in listOf("worked", "works", "helping", "settings",
            "qatar", "facebook", "quickly", "learning", "updates")) {
        check("everyday known $w", Dictionary.isKnownEnglish(w))
        check("everyday not corrected $w",
            Dictionary.autoCorrect(w, emptyList()) == null)
    }
    check("worki -> working", "working" in
        Dictionary.suggest("worki", emptyList()))
    check("helpi -> helping", "helping" in
        Dictionary.suggest("helpi", emptyList()))
    check("qa -> qatar", "qatar" in Dictionary.suggest("qa", emptyList()))
    check("faceb -> facebook", "facebook" in
        Dictionary.suggest("faceb", emptyList()))
    check("more than six candidates scroll",
        Dictionary.suggest("th", emptyList()).size > 6)
    check("myanmar colloquial completion",
        MyDictionary.suggest("တိုင်ပ", emptyList()).any { it == "တိုင်ပတ်" })

    // v2.70 AOSP LatinIME merge: inflections/forms SCOWL lacked
    // are known; deep-alphabet corrections still found (bucket
    // index, no 4k scan cap).
    for (w in listOf("dialogues", "haha", "worked", "organise",
            "message", "birthday")) {
        check("aosp known $w", Dictionary.isKnownEnglish(w))
    }
    check("deep correction mesage", Dictionary.autoCorrect(
        "mesage", emptyList()) == "message")
    check("deep correction birhtday", Dictionary.autoCorrect(
        "birhtday", emptyList()) == "birthday")
    val notices = File("app/src/main/assets/dict/NOTICES.txt").readText()
    check("aosp attribution", notices.contains("AOSP LatinIME") &&
        notices.contains("Apache License"))

    // Context next-word.
    check("i am context", Dictionary.nextWord("am", emptyList())
        .contains("fine"))
    check("thank context", Dictionary.nextWord("thank", emptyList())
        .first() == "you")

    // Myanmar completion from authored + imported.
    check("myanmar greeting completion",
        MyDictionary.suggest("မင်္ဂလာ", emptyList()).any { it.startsWith("မင်္ဂလာ") })
    check("myanmar thanks completion",
        MyDictionary.suggest("ကျေးဇူး", emptyList()).isNotEmpty())
    check("myanmar phrase completion",
        MyDictionary.suggest("နေကောင်း", emptyList()).isNotEmpty())
    check("myanmar next-word",
        MyDictionary.nextWord("ကျေးဇူး", emptyList()).isNotEmpty())
    check("myanmar no self-repeat",
        "ကျေးဇူး" !in MyDictionary.suggest("ကျေးဇူး", emptyList()))

    // v2.48 frequency ranking: common beats rare same-prefix.
    check("freq the > theatre-ish rare",
        Dictionary.frequencyScore("the") >
            Dictionary.frequencyScore("theatre"))
    check("freq thank > thanks-giving rare",
        Dictionary.frequencyScore("thank") > 0)
    val th = Dictionary.suggest("th", emptyList()); println("th=$th")
    check("th starts with the/that/thank family",
        th.first() in listOf("the", "that", "thank", "thanks", "this"))
    val wo = Dictionary.suggest("wo", emptyList()); println("wo=$wo")
    check("wo has work/working", wo.containsAll(listOf("work", "working")))
    check("my freq particle high",
        MyDictionary.frequencyScore("တယ်") >
            MyDictionary.frequencyScore("တက္ကသိုလ်"))
    // v2.48 n-grams: trigram beats bigram, EN + MY.
    check("trigram thank you -> so",
        Dictionary.nextWord("you", emptyList(), "thank").first() == "so")
    check("trigram how are -> you",
        Dictionary.nextWord("are", emptyList(), "how").first() == "you")
    check("bigram thank -> you",
        Dictionary.nextWord("thank", emptyList()).first() == "you")
    check("bigram expanded call -> me",
        Dictionary.nextWord("call", emptyList()).first() == "me")
    check("ngram tables sized",
        NGramLogic.enBigramCount > 100 && NGramLogic.enTrigramCount > 50)
    check("my trigram",
        MyDictionary.nextWord("ရှုပ်", emptyList(), prevPrev = "အလုပ်")
            .contains("နေလို့"))
    check("previousWords two",
        SmartSuggestionLogic.previousWords("thank you ", "", 2) ==
            listOf("thank", "you"))
    check("previousWords with prefix",
        SmartSuggestionLogic.previousWords("how are yo", "yo", 2) ==
            listOf("how", "are"))

    // v2.48 CLDR emoji keywords EN + MY, all emoji.
    val kwLines = File("app/src/main/assets/dict/emoji_keywords.txt")
        .readLines()
    EmojiKeywords.install(kwLines)
    check("emoji keywords cover all", EmojiKeywords.size > 1900)
    check("emoji keyword words", EmojiKeywords.wordCount > 3000)
    check("emojiForWord coffee", EmojiKeywords.emojiForWord("coffee") == "☕")
    check("emojiForWord myanmar cat",
        EmojiKeywords.emojiForWord("ကြောင်") != null)
    check("emoji search myanmar",
        EmojiKeywords.search(listOf("ကြောင်")).isNotEmpty())
    check("emoji search en",
        EmojiKeywords.search(listOf("rocket")).contains("🚀"))

    // Mixed/neutral safety via detector (engine never autocorrects).
    check("mixed detected", LanguageDetection.detect("helloမင်္ဂလာ").script ==
        LanguageDetection.Script.MIXED)
    check("mixed not learnable",
        !LanguageDetection.detect("ABCက").isLearnable)
    check("digits neutral", LanguageDetection.detect("123abc").script !=
        LanguageDetection.Script.MYANMAR)

    // Index mechanics + lookup speed (no full scans).
    val idx = SortedWordIndex(listOf("banana", "band", "apple", "band"))
    check("index dedupe+prefix", idx.size == 3 &&
        idx.prefix("ban", 5) == listOf("band", "banana"))
    val t0 = System.nanoTime()
    repeat(1000) { Dictionary.suggest("hel", emptyList())
        MyDictionary.suggest("ကျေး", emptyList()) }
    val ms = (System.nanoTime() - t0) / 1_000_000
    println("2000 lookups: ${ms}ms")
    check("lookup fast (<2s/2000)", ms < 2000)

    println("DictionaryTest: ${checks - failures}/$checks passed")
    if (failures > 0) kotlin.system.exitProcess(1)
}
