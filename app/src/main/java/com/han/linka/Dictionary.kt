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
        "until mile river car feet care second enough plain girl usual young ready"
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
