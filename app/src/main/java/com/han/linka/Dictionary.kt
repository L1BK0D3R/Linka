package com.han.linka

/**
 * Small built-in English dictionary for the suggestion strip.
 * Suggestions = recent words first, then dictionary prefix matches.
 * This is intentionally simple (no n-gram model) for v1.
 */
object Dictionary {

    /** Imported SCOWL word index, installed async at startup. */
    @Volatile private var index: SortedWordIndex? = null
    val importedSize: Int get() = index?.size ?: 0
    fun installEnglish(words: List<String>) { index = SortedWordIndex(words) }
    // Everyday words the frequency-ordered built-in list lacks
    // (mostly inflections); they outrank generic imported matches.
    private val commonBoost: Set<String> = (
        "help hello thank thanks please good morning night today " +
        "helpful helpless goodness happiness kindness friendly lovely " +
        "quickly slowly carefully really already always never often " +
        "sometimes together alone ready sorry busy free happy " +
        "working talking calling typing meeting cleaning cooking " +
        "washing shopping travelling traveling learning teaching " +
        "reading writing speaking listening watching waiting " +
        "morning evening afternoon tonight tomorrow yesterday " +
        "birthday holiday weekend weather raining sunny cloudy " +
        "hungry thirsty tired sleepy beautiful wonderful amazing " +
        "important different difficult easy simple problem question " +
        "answer message phone computer keyboard language english " +
        "myanmar hotel guest room towel breakfast dinner lunch " +
        "head hand hands face eye eyes ear mouth hair body foot feet " +
        "day week month year time place thing things way man woman " +
        "child children people world life point government system " +
        "program work night point home water room mother area money " +
        "story fact month lot right study book word business issue " +
        "side kind head house service friend father power hour game " +
        "line end member law car city community name team minute idea " +
        "kid body information back parent face others level office " +
        "door health person art war history party result change " +
        "morning reason research girl boy moment air teacher force " +
        // Inflections SCOWL base-form list lacks (worked/works/helping
        // were neither suggested nor known, so autocorrect could
        // change them), plus places/apps Han actually types.
        "worked works helping helps helped cleaned cleans cleaning " +
        "cooked cooks shopping shopped travelled travels learned " +
        "teaches taught reads reading writes wrote speaks spoke " +
        "listens watched watches waits waited makes made takes took " +
        "comes came sees saw knows knew thinks thought feels felt " +
        "leaves left meets met pays paid sends sent receives " +
        "typing typed types updates updated updating installs " +
        "installed installing downloads downloaded downloading " +
        "settings setting suggestions accounts payments prices " +
        "markets shops buying bought selling sold holidays " +
        "birthdays congratulations rooms guests towels phones " +
        "computers keyboards words messages emails passwords " +
        "qatar doha yangon mandalay myanmar burmese facebook " +
        "messenger whatsapp youtube instagram tiktok telegram " +
        "viber iphone android samsung honor google gmail wifi " +
        "internet online offline salary salaries breakfasts " +
        "running runs stopped stopping swimming driving drives " +
        "drove flying flies flew sleeping sleeps slept eating " +
        "eats ate drinking drinks drank playing plays played " +
        "calling calls called talking talks talked asking asks " +
        "asked answering answers answered opening opens opened " +
        "closing closes closed starting starts started finishing " +
        "finishes finished checking checks checked fixing fixes " +
        "fixed building builds built testing tests tested " +
        "changing changes changed moving moves moved living " +
        "lives lived staying stays stayed visiting visits " +
        "visited arriving arrives arrived leaving departing"
        ).split(" ").toSet()

    fun isKnownEnglish(word: String): Boolean =
        word.lowercase() in words || word.lowercase() in commonBoost ||
            index?.contains(word.lowercase()) == true

    private val words: List<String> = (
        "the of and a to in is you that it he was for on are as with his they " +
        "at be this have from or one had by word but not what all were we when " +
        "your can said there use an each which she do how their if will up other " +
        "about out many then them these so some her would make like him into time " +
        "has look two more write go see number no way could people my than first " +
        "water been call who oil its now find long down day did get come made may " +
        "part hello thanks thank please sorry yes okay good morning night today " +
        "tomorrow yesterday home work office meeting money price buy sell send " +
        "receive message phone call later soon busy free happy love family friend " +
        "food water coffee tea rice chicken fish market shop road city country " +
        "myanmar qatar doha yangon mandalay english burmese language learn speak " +
        "read book music movie song photo video computer keyboard android app " +
        "project design develop build test release update version feature bug fix " +
        "code data server client user account password email address number " +
        "really very much more most other some such only also back after use two " +
        "how our work first well way even new want because any these give day " +
        "most us great between need large under often hand high place hold free " +
        "real life few north open seem together next white children begin got " +
        "walk example ease paper group always music those both mark book letter " +
        "until mile river car feet care second enough plain girl usual young ready " +
        "birthday welcome congratulations sorry excuse hello goodbye morning evening " +
        "afternoon tonight weekend holiday travel flight hotel ticket weather raining " +
        "sunny cloudy hungry thirsty tired sleepy busy meeting schedule calendar " +
        "address location direction near far left right straight turn stop wait " +
        "quick slow easy difficult important different beautiful wonderful amazing " +
        "question answer problem solution idea story picture camera battery charger"
        ).split(" ").distinct()

    /**
     * Up to [limit] completions for [prefix]. Recent words win; matching is
     * case-insensitive and the typed capitalization is preserved.
     */
    fun suggest(prefix: String, recent: List<String>, limit: Int = 12,
                extra: List<String> = emptyList()): List<String> {
        if (prefix.isEmpty()) return recent.take(limit)
        val lower = prefix.lowercase()
        val out = LinkedHashSet<String>()
        for (w in recent) {
            if (w.lowercase().startsWith(lower) && !w.equals(prefix, ignoreCase = true)) {
                out.add(matchCase(prefix, w))
            }
            if (out.size >= limit) return out.toList()
        }
        // Extra dictionary words rank above the built-in list.
        for (w in extra) {
            if (w.lowercase().startsWith(lower) &&
                !w.equals(prefix, ignoreCase = true)) {
                out.add(matchCase(prefix, w))
            }
            if (out.size >= limit) return out.toList()
        }
        for (w in words) {
            if (w.startsWith(lower) && w != lower) out.add(matchCase(prefix, w))
            if (out.size >= limit) break
        }
        // Everyday forms (inflections/places/apps) — a real source,
        // not just a ranking boost for imported words.
        if (out.size < limit) {
            commonBoost.filter { it.startsWith(lower) && it != lower }
                .sortedWith(compareBy({ it.length }, { it }))
                .forEach { if (out.size < limit) out.add(matchCase(prefix, it)) }
        }
        // Imported dictionary (SCOWL): exact-prefix, shortest first.
        if (out.size < limit) {
            val imported = index?.prefix(lower, 400, scanCap = 4000) ?: emptyList()
            imported.sortedWith(compareBy(
                { if (it in commonBoost) 0 else 1 }, { it.length }, { it }))
                .forEach {
                    if (out.size < limit) out.add(matchCase(prefix, it))
                }
        }
        if (out.size < limit) out.addAll(corrections(prefix, limit - out.size))
        return out.toList()
    }

    /**
     * Myanmar completions from the bundled dictionary (prefix,
     * segmentation and correction — see [MyDictionary]).
     */
    fun suggestMyanmar(prefix: String, recent: List<String>, limit: Int = 12): List<String> =
        MyDictionary.suggest(prefix, recent, limit)


    /** Common next words (small offline bigram table, Gboard-style). */
    private val nextWords: Map<String, List<String>> = mapOf(
        "thank" to listOf("you", "you!", "so"), "thanks" to listOf("for", "a", "so"),
        "good" to listOf("morning", "night", "luck", "job"), "how" to listOf("are", "is", "much", "about"),
        "i" to listOf("am", "will", "have", "think", "love", "need", "want"),
        "see" to listOf("you", "it", "the"), "let" to listOf("me", "us", "know"),
        "happy" to listOf("birthday", "to", "new"), "please" to listOf("let", "send", "wait", "help"),
        "are" to listOf("you", "we", "they"), "is" to listOf("it", "there", "this"),
        "the" to listOf("best", "first", "same", "other"), "in" to listOf("the", "a", "my"),
        "on" to listOf("the", "my", "it"), "of" to listOf("the", "course", "my"),
        "to" to listOf("the", "be", "you", "me", "do"), "for" to listOf("the", "you", "me", "your"),
        "you" to listOf("are", "can", "have", "will", "too"), "we" to listOf("are", "can", "will", "have"),
        "it" to listOf("is", "was", "will"), "this" to listOf("is", "was", "will"),
        "that" to listOf("is", "was", "sounds"), "what" to listOf("is", "are", "do", "time"),
        "where" to listOf("are", "is", "do"), "when" to listOf("is", "are", "will", "do"),
        "will" to listOf("be", "you", "do"), "can" to listOf("you", "i", "we"),
        "do" to listOf("you", "we", "it"), "have" to listOf("a", "to", "you", "the"),
        "my" to listOf("name", "friend", "family", "phone"), "your" to listOf("name", "phone", "message"),
        "very" to listOf("much", "good", "happy"), "so" to listOf("much", "sorry", "happy"),
        "a" to listOf("lot", "little", "good", "few"), "be" to listOf("there", "careful", "happy"),
        "am" to listOf("fine", "busy", "working", "here", "sorry", "ready"),
        "going" to listOf("to", "home", "out"), "need" to listOf("to", "help", "you"),
        "want" to listOf("to", "you"), "happy" to listOf("birthday", "to", "new"),
        "sorry" to listOf("for", "about"), "welcome" to listOf("to", "back")
    )

    fun nextWord(prev: String, learned: List<String>): List<String> {
        // Myanmar previous word -> bundled Myanmar bigrams (suffix match).
        if (prev.any { it.code in 0x1000..0x109F }) {
            return MyDictionary.nextWord(prev, learned)
        }
        val out = LinkedHashSet<String>()
        out.addAll(learned)
        out.addAll(nextWords[prev.lowercase()] ?: emptyList())
        // Unknown previous words still get useful offline candidates;
        // otherwise the strip silently stays empty after most words.
        if (out.isEmpty()) out.addAll(genericNextWords)
        return out.take(6)
    }

    private val genericNextWords = listOf("and", "to", "you", "I", "is", "the")

    private val typoFixes: Map<String, String> = mapOf(
        "teh" to "the", "adn" to "and", "taht" to "that", "wiht" to "with",
        "thsi" to "this", "recieve" to "receive", "seperate" to "separate",
        "occured" to "occurred", "definately" to "definitely", "alot" to "a lot",
        "dont" to "don't", "cant" to "can't", "wont" to "won't", "isnt" to "isn't",
        "didnt" to "didn't", "doesnt" to "doesn't", "havent" to "haven't",
        "couldnt" to "couldn't", "shouldnt" to "shouldn't", "wouldnt" to "wouldn't",
        "im" to "I'm", "ive" to "I've", "ill" to "I'll", "id" to "I'd",
        "youre" to "you're", "theyre" to "they're", "thats" to "that's",
        "whats" to "what's", "lets" to "let's", "i" to "I", "u" to "you",
        "pls" to "please", "thx" to "thanks", "tmr" to "tomorrow",
        "becuase" to "because", "freind" to "friend", "goverment" to "government",
        "langauge" to "language", "keybaord" to "keyboard", "mesage" to "message",
        "tomorow" to "tomorrow", "yesteday" to "yesterday", "moring" to "morning",
        "nigth" to "night", "hapy" to "happy", "birhtday" to "birthday"
    )

    private fun correctionPool(lower: String): List<String> =
        words + commonBoost + (index?.correctionCandidates(
            lower, AutocorrectLogic.firstLetterVariants(lower))
            ?: emptyList())

    private fun correctionBonus(
        recent: List<String>, extra: List<String>
    ): (String) -> Double {
        val recentSet = recent.map { it.lowercase() }.toSet()
        val extraSet = extra.map { it.lowercase() }.toSet()
        return { w ->
            when {
                w in extraSet -> 0.45
                w in recentSet -> 0.4
                w in words || w in commonBoost -> 0.25
                else -> 0.0
            }
        }
    }

    /**
     * Keyboard-aware autocorrect (v2.22): adjacent-key slips
     * (heaf -> head), transpositions (teh -> the), missing/extra
     * letters, weighted by [AutocorrectLogic] with a frequency
     * bonus for common words. Valid/recent/custom words never change.
     */
    fun autoCorrect(word: String, recent: List<String>,
                    extra: List<String> = emptyList()): String? {
        val lower = word.lowercase()
        if (lower in words || lower in commonBoost ||
            index?.contains(lower) == true ||
            recent.any { it.equals(word, true) } ||
            extra.any { it.equals(word, true) }) return null
        typoFixes[lower]?.let { return matchCase(word, it) }
        if (lower.length < 3) return null
        val ranked = AutocorrectLogic.rank(
            lower, correctionPool(lower), correctionBonus(recent, extra))
        return AutocorrectLogic.pick(lower, ranked)
            ?.let { matchCase(word, it) }
    }

    /** Spelling corrections, best (keyboard-weighted) first. */
    fun corrections(word: String, limit: Int = 3): List<String> {
        val lower = word.lowercase()
        if (lower.length < 3 || lower in words || lower in commonBoost ||
            index?.contains(lower) == true) return emptyList()
        return AutocorrectLogic.rank(
            lower, correctionPool(lower), correctionBonus(emptyList(), emptyList()))
            .take(limit)
            .map { matchCase(word, it.word) }
    }

    private fun editDistance(a: String, b: String): Int {
        if (kotlin.math.abs(a.length - b.length) > 2) return 99
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                cur[j] = minOf(
                    prev[j] + 1, cur[j - 1] + 1,
                    prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
                )
            }
            prev = cur
        }
        return prev[b.length]
    }

    private fun matchCase(prefix: String, word: String): String =
        if (prefix.firstOrNull()?.isUpperCase() == true) {
            word.replaceFirstChar { it.uppercaseChar() }
        } else word
}
