package com.han.linka

/**
 * Small built-in English dictionary for the suggestion strip.
 * Suggestions = recent words first, then dictionary prefix matches.
 * This is intentionally simple (no n-gram model) for v1.
 */
object Dictionary {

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
    fun suggest(prefix: String, recent: List<String>, limit: Int = 6): List<String> {
        if (prefix.isEmpty()) return recent.take(limit)
        val lower = prefix.lowercase()
        val out = LinkedHashSet<String>()
        for (w in recent) {
            if (w.lowercase().startsWith(lower) && !w.equals(prefix, ignoreCase = true)) {
                out.add(matchCase(prefix, w))
            }
            if (out.size >= limit) return out.toList()
        }
        for (w in words) {
            if (w.startsWith(lower) && w != lower) out.add(matchCase(prefix, w))
            if (out.size >= limit) break
        }
        if (out.size < limit) out.addAll(corrections(prefix, limit - out.size))
        return out.toList()
    }

    /** Common Burmese words for Myanmar suggestions (own small list). */
    private val myWords: List<String> = (
        "မင်္ဂလာပါ ကျေးဇူးတင်ပါတယ် ကျေးဇူးပါ ဟုတ်ကဲ့ မဟုတ်ဘူး ရပါတယ် " +
        "ကောင်းပါတယ် မကောင်းဘူး ဘယ်မှာလဲ ဘယ်လောက်လဲ ဘယ်တော့လဲ ဘာလဲ " +
        "ဘာကြောင့်လဲ ဘယ်သူလဲ ဘယ်လိုလဲ ဒီနေ့ မနက်ဖြန် မနေ့က အခု နောက်မှ " +
        "မနက် နေ့လယ် ညနေ ည အိမ် အလုပ် ကျောင်း ဈေး ဆိုင် လမ်း မြို့ " +
        "နိုင်ငံ မြန်မာ ရန်ကုန် မန္တလေး အင်္ဂလိပ် စကား စာ စာအုပ် ဖုန်း " +
        "ပိုက်ဆံ အစား ထမင်း ရေ ကော်ဖီ လက်ဖက်ရည် သူငယ်ချင်း မိသားစု " +
        "အဖေ အမေ သား သမီး ချစ်တယ် ပျော်တယ် စိတ်ညစ်တယ် ပင်ပန်းတယ် " +
        "အိပ်ချင်တယ် စားချင်တယ် သွားမယ် လာမယ် လုပ်မယ် ပြောမယ် " +
        "ကြည့်မယ် နားထောင်မယ် ဖတ်မယ် ရေးမယ် ပို့မယ် ယူမယ် ပေးမယ် " +
        "ဝယ်မယ် ရောင်းမယ် စောင့်ပါ ခဏလေး ဖြည်းဖြည်း မြန်မြန် " +
        "အများကြီး နည်းနည်း အားလုံး တချို့ တစ်ခုခု ဘာမှ မရှိဘူး ရှိတယ် " +
        "သိတယ် မသိဘူး နားလည်တယ် နားမလည်ဘူး မှန်တယ် မှားတယ် " +
        "အရေးကြီးတယ် အဆင်ပြေတယ် အဆင်မပြေဘူး ကျန်းမာရေး ဆေးရုံ"
        ).split(" ").distinct()

    /**
     * Myanmar completions: recent words first, then the built-in list.
     * Works mid-sentence because the current token is matched by prefix
     * even without spaces before it.
     */
    fun suggestMyanmar(prefix: String, recent: List<String>, limit: Int = 6): List<String> {
        val out = LinkedHashSet<String>()
        for (w in recent) {
            if (prefix.isEmpty() || (w.startsWith(prefix) && w != prefix)) out.add(w)
            if (out.size >= limit) return out.toList()
        }
        if (prefix.isNotEmpty()) {
            for (w in myWords) {
                if (w.startsWith(prefix) && w != prefix) out.add(w)
                if (out.size >= limit) break
            }
        }
        return out.toList()
    }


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
        "မင်္ဂလာပါ" to listOf("ခင်ဗျာ", "ရှင်"), "ကျေးဇူး" to listOf("တင်ပါတယ်", "ပါ"),
        "နေကောင်း" to listOf("လား", "ပါတယ်"), "ဘယ်" to listOf("မှာလဲ", "လောက်လဲ", "တော့လဲ")
    )

    fun nextWord(prev: String, learned: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        out.addAll(learned)
        out.addAll(nextWords[prev.lowercase()] ?: emptyList())
        return out.take(6)
    }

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

    /** Conservative autocorrect: known typos + edit-distance-1 only. */
    fun autoCorrect(word: String, recent: List<String>): String? {
        val lower = word.lowercase()
        if (lower in words || recent.any { it.equals(word, true) }) return null
        typoFixes[lower]?.let { return matchCase(word, it) }
        if (lower.length < 4) return null
        val near = words.filter { editDistance(lower, it) == 1 }
        return if (near.size == 1) matchCase(word, near[0]) else null
    }

    /**
     * Glide typing decode: [path] is the sequence of letters the finger
     * crossed. Candidates share first/last letter and appear as a
     * subsequence of the path; ranked by length closeness.
     */
    fun glideCandidates(path: String, recent: List<String>, limit: Int = 6): List<String> {
        val p = path.lowercase().filter { it.isLetter() }
        if (p.length < 2) return emptyList()
        fun subseq(word: String): Boolean {
            var i = 0
            for (c in p) { if (i < word.length && word[i] == c) i++ }
            return i == word.length
        }
        val pool = (recent + words).distinct()
        return pool.filter { w ->
            w.length >= 2 && w.first() == p.first() && w.last() == p.last() && subseq(w)
        }.sortedWith(compareBy({ kotlin.math.abs(it.length - p.length) }, { -it.length }))
            .take(limit)
    }

    /** Spelling corrections (edit distance 1-2) for a mistyped word. */
    fun corrections(word: String, limit: Int = 3): List<String> {
        val lower = word.lowercase()
        if (lower.length < 3 || lower in words) return emptyList()
        return words
            .map { it to editDistance(lower, it) }
            .filter { it.second in 1..2 }
            .sortedBy { it.second }
            .take(limit)
            .map { matchCase(word, it.first) }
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
