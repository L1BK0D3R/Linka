package com.han.linka

/**
 * Frequency ranking + n-gram next-word prediction (v2.48).
 * English frequency data: FrequencyWords (hermitdave,
 * OpenSubtitles 2018), content CC BY-SA 4.0, bundled as
 * assets/dict/en_freq.txt (see NOTICES.txt). No Myanmar list
 * exists there, so Myanmar ranking stays authored; n-gram
 * tables are authored.
 *
 * 1) Frequency: [enFrequency]/[myFrequency] are authored
 *    most-common-first lists. A word's score falls with its rank,
 *    so "the/that/thank" outrank rare same-prefix dictionary words
 *    instead of the old shortest-first imported order.
 * 2) N-grams: authored bigram table (previous word -> likely next)
 *    plus trigram table (previous two words -> likely next).
 *    Trigram wins over bigram; the user's learned bigrams still
 *    rank above both in the service.
 */
object NGramLogic {

    // ------------------------------------------------------ frequency
    private val enFrequency: List<String> = (
        "the of and a to in is you that it he was for on are as with his they at be this have from or one had by word but not what all were we when your can said there use an each which she do how their if will up other about out many then them these so some her would make like him into time has look two more write go see number no way could people my than first water been call who oil its now find long down day did get come made may part over new sound take only little work know place year live me back give most very after thing our just name good sentence man think say great where help through much before line right too mean old any same tell boy follow came want show also around form three small set put end does another large must big even such because turn here why ask went men read need land different home us move try kind hand picture again change off play spell air away animal house point page letter mother answer found study still learn should world high every near add food between own below country plant last school father keep tree never start city earth eye light thought head under story saw left few while along might close something seem next hard open example begin life always those both paper together got group often run " +
        "hello thanks thank please sorry yes okay good morning night today tomorrow yesterday home office meeting money price buy sell send receive message phone call later soon busy free happy love family friend coffee tea rice chicken fish market shop road city country myanmar qatar doha yangon english burmese language speak read book music movie song photo video computer keyboard android app project design build test release update version feature bug fix code data server user account password email address really much most only also back well way even want because give day great need large under often hand high place hold real life few north open seem together next white children begin walk example ease paper group always music those both mark letter until mile river car feet care second enough plain girl usual young ready birthday welcome congratulations excuse goodbye evening afternoon tonight weekend holiday travel flight hotel ticket weather raining sunny cloudy hungry thirsty tired sleepy schedule calendar location direction near far left right straight turn stop wait quick slow easy difficult important different beautiful wonderful amazing question answer problem solution idea picture camera battery charger working helping settings updates messages phones holidays congratulations facebook whatsapp youtube gmail wifi internet online offline salary breakfast dinner lunch guest room towel"
        ).split(" ").distinct()

    private val enRank: Map<String, Int> =
        enFrequency.withIndex().associate { (i, w) -> w to i }

    /** 0..1000, higher = more frequent. Unknown words score 0. */
    fun enFrequencyScore(word: String): Int {
        val rank = enRank[word.lowercase()] ?: return 0
        return (1000 - rank * 1000 / enFrequency.size).coerceAtLeast(1)
    }

    private val myFrequency: List<String> = (
        "တယ် ပါ နော် မယ် လား ပြီး ကို က မှာ နဲ့ လည်း ပဲ တော့ ရင် လို့ အတွက် ကြောင့် " +
        "ဟုတ်ကဲ့ ကျေးဇူး မင်္ဂလာပါ ရပါတယ် ကောင်းတယ် အဆင်ပြေတယ် ဒီနေ့ မနက်ဖြန် အခု နောက်မှ " +
        "ငါ ကျွန်တော် ကျွန်မ မင်း သူ နင် သူတို့ ငါတို့ အစ်ကို အစ်မ ညီ ညီမ " +
        "သွားမယ် လာမယ် ရောက်ပြီ ပြန်မယ် အိမ်မှာရှိတယ် အလုပ်များတယ် အလုပ်ရှုပ်နေတယ် စားပြီးပြီ " +
        "ဘာလဲ ဘယ်မှာလဲ ဘယ်လောက်လဲ ဘယ်တော့လဲ ဘာလုပ်နေလဲ နေကောင်းလား အားလား " +
        "အိမ် အလုပ် ဖုန်း ပိုက်ဆံ စာ ကား အခန်း ရေ ထမင်း အချိန် " +
        "ချစ်တယ် သတိရတယ် လွမ်းတယ် ပျော်တယ် ပင်ပန်းတယ် အိပ်ချင်တယ် စိတ်ညစ်တယ် " +
        "ပို့ပါ ပေးပါ ပြောပါ ကြည့်ပါ စောင့်ပါ ခေါ်ပါ ဆက်ပါ ယူပါ " +
        "ရှိတယ် မရှိဘူး သိတယ် မသိဘူး လိုတယ် မလိုဘူး ရတယ် မရဘူး " +
        "တကယ် အရမ်း နည်းနည်း အများကြီး အားလုံး ချက်ချင်း ခဏလေး"
        ).split(" ").distinct()

    private val myRank: Map<String, Int> =
        myFrequency.withIndex().associate { (i, w) -> w to i }

    fun myFrequencyScore(word: String): Int {
        val rank = myRank[word] ?: return 0
        return (1000 - rank * 1000 / myFrequency.size).coerceAtLeast(1)
    }

    // --------------------------------------------------------- n-grams
    private val enBigrams: Map<String, List<String>> = mapOf(
        "thank" to listOf("you", "you!", "so"), "thanks" to listOf("for", "a", "so"),
        "good" to listOf("morning", "night", "luck", "job", "evening"),
        "how" to listOf("are", "is", "much", "about", "many", "long"),
        "i" to listOf("am", "will", "have", "think", "love", "need", "want", "know"),
        "see" to listOf("you", "it", "the", "later"),
        "let" to listOf("me", "us", "know"),
        "happy" to listOf("birthday", "to", "new", "anniversary"),
        "please" to listOf("let", "send", "wait", "help", "call", "check"),
        "are" to listOf("you", "we", "they", "there"),
        "is" to listOf("it", "there", "this", "that", "he", "she"),
        "the" to listOf("best", "first", "same", "other", "last", "next"),
        "in" to listOf("the", "a", "my", "this"),
        "on" to listOf("the", "my", "it", "your"),
        "of" to listOf("the", "course", "my", "them"),
        "to" to listOf("the", "be", "you", "me", "do", "go", "see"),
        "for" to listOf("the", "you", "me", "your", "helping"),
        "you" to listOf("are", "can", "have", "will", "too", "know"),
        "we" to listOf("are", "can", "will", "have", "need"),
        "it" to listOf("is", "was", "will", "does"),
        "this" to listOf("is", "was", "will", "morning"),
        "that" to listOf("is", "was", "sounds", "you"),
        "what" to listOf("is", "are", "do", "time", "about", "happened"),
        "where" to listOf("are", "is", "do", "can"),
        "when" to listOf("is", "are", "will", "do", "can"),
        "will" to listOf("be", "you", "do", "come", "send"),
        "can" to listOf("you", "i", "we", "help"),
        "do" to listOf("you", "we", "it", "not"),
        "have" to listOf("a", "to", "you", "the", "been"),
        "my" to listOf("name", "friend", "family", "phone", "home", "work"),
        "your" to listOf("name", "phone", "message", "help", "family"),
        "very" to listOf("much", "good", "happy", "busy", "tired"),
        "so" to listOf("much", "sorry", "happy", "busy", "tired"),
        "a" to listOf("lot", "little", "good", "few", "minute"),
        "be" to listOf("there", "careful", "happy", "back", "ready"),
        "am" to listOf("fine", "busy", "working", "here", "sorry", "ready", "tired"),
        "going" to listOf("to", "home", "out", "there"),
        "need" to listOf("to", "help", "you", "money", "time"),
        "want" to listOf("to", "you", "it", "more"),
        "sorry" to listOf("for", "about", "to", "i"),
        "welcome" to listOf("to", "back", "home"),
        "call" to listOf("me", "you", "later", "back"),
        "send" to listOf("me", "you", "it", "the", "photo"),
        "wait" to listOf("for", "a", "me", "please"),
        "come" to listOf("here", "home", "back", "tomorrow", "today"),
        "go" to listOf("home", "to", "out", "there", "now"),
        "back" to listOf("home", "to", "soon", "later"),
        "home" to listOf("now", "today", "tomorrow", "safely"),
        "work" to listOf("today", "tomorrow", "now", "hard"),
        "busy" to listOf("today", "now", "working", "at"),
        "tired" to listOf("today", "now", "very", "so"),
        "love" to listOf("you", "it", "this", "so"),
        "miss" to listOf("you", "you!", "so"),
        "take" to listOf("care", "it", "a", "your"),
        "no" to listOf("problem", "worries", "need", "thanks"),
        "not" to listOf("sure", "yet", "now", "good", "bad"),
        "just" to listOf("now", "a", "want", "need", "arrived"),
        "already" to listOf("done", "sent", "home", "there"),
        "still" to listOf("working", "here", "waiting", "busy"),
        "today" to listOf("i", "is", "was", "morning"),
        "tomorrow" to listOf("morning", "i", "we", "is"),
        "yesterday" to listOf("i", "was", "morning", "night"),
        "morning" to listOf("i", "everyone", "bro"),
        "night" to listOf("everyone", "bro", "sleep"),
        "price" to listOf("is", "how", "please"),
        "much" to listOf("is", "money", "better", "love"),
        "many" to listOf("people", "thanks", "times", "days"),
        "long" to listOf("time", "is", "will", "ago"),
        "time" to listOf("is", "to", "for", "now"),
        "day" to listOf("off", "today", "tomorrow", "every"),
        "new" to listOf("year", "phone", "job", "update", "version"),
        "update" to listOf("is", "now", "available", "done"),
        "version" to listOf("is", "now", "update"),
        "room" to listOf("is", "number", "ready", "clean"),
        "guest" to listOf("is", "arrived", "room", "request"),
        "salary" to listOf("is", "day", "today", "received"),
        "money" to listOf("is", "for", "sent", "received"),
        "phone" to listOf("number", "is", "call", "battery"),
        "message" to listOf("me", "you", "sent", "received"),
        "photo" to listOf("send", "sent", "please", "nice"),
        "nice" to listOf("to", "photo", "day", "work"),
        "great" to listOf("job", "work", "day", "news"),
        "best" to listOf("wishes", "friend", "day", "luck"),
        "all" to listOf("the", "good", "done", "right"),
        "right" to listOf("now", "away", "here", "there"),
        "now" to listOf("i", "is", "going", "working"),
        "later" to listOf("today", "tonight", "please", "bro"),
        "soon" to listOf("please", "bro", "today"),
        "again" to listOf("please", "later", "tomorrow"),
        "more" to listOf("time", "money", "please", "than"),
        "first" to listOf("time", "day", "one", "of"),
        "last" to listOf("night", "week", "time", "day"),
        "next" to listOf("week", "time", "day", "month", "update"),
        "every" to listOf("day", "time", "week", "morning"),
        "some" to listOf("time", "money", "people", "help"),
        "any" to listOf("help", "time", "problem", "update"),
        "get" to listOf("home", "ready", "it", "better", "well"),
        "got" to listOf("it", "home", "your", "the"),
        "make" to listOf("sure", "it", "a", "me"),
        "know" to listOf("you", "it", "that", "how"),
        "think" to listOf("so", "about", "i", "it"),
        "feel" to listOf("better", "tired", "happy", "sick"),
        "look" to listOf("good", "at", "like", "nice"),
        "sounds" to listOf("good", "great", "nice", "fun"),
        "wish" to listOf("you", "i", "all"),
        "hope" to listOf("you", "so", "to", "everything"),
        "congratulations" to listOf("bro", "to", "on", "🎉"),
        "bro" to listOf("please", "thanks", "where", "how"),
        "hello" to listOf("bro", "everyone", "how", "there"),
        "hi" to listOf("bro", "everyone", "how", "there"),
        "ok" to listOf("bro", "thanks", "please", "done"),
        "okay" to listOf("bro", "thanks", "please", "done"),
        "yes" to listOf("please", "bro", "sure", "i"),
        "sure" to listOf("bro", "please", "thing"),
        "maybe" to listOf("tomorrow", "later", "next", "not"),
        "really" to listOf("good", "sorry", "happy", "tired", "busy"),
        "always" to listOf("happy", "busy", "working", "here"),
        "never" to listOf("mind", "again", "give"),
        "often" to listOf("busy", "working", "here"),
        "sometimes" to listOf("busy", "tired", "late"),
        "together" to listOf("we", "with", "again"),
        "alone" to listOf("here", "home", "today"),
        "ready" to listOf("now", "to", "for", "please"),
        "free" to listOf("today", "now", "tomorrow", "time"),
        "early" to listOf("morning", "today", "tomorrow"),
        "late" to listOf("today", "night", "again", "sorry"),
        "before" to listOf("work", "lunch", "dinner", "sleep"),
        "after" to listOf("work", "lunch", "dinner", "that")
    )

    private val enTrigrams: Map<String, List<String>> = mapOf(
        "thank you" to listOf("so", "very", "for", "bro"),
        "thank you so" to listOf("much"),
        "thanks for" to listOf("your", "helping", "the"),
        "thanks a" to listOf("lot"),
        "how are" to listOf("you", "you?", "things"),
        "how is" to listOf("it", "work", "your"),
        "how much" to listOf("is", "money", "does"),
        "how many" to listOf("people", "days", "times"),
        "i am" to listOf("fine", "busy", "working", "sorry", "ready", "tired"),
        "i will" to listOf("send", "call", "come", "go", "check"),
        "i have" to listOf("a", "to", "done", "no"),
        "i think" to listOf("so", "it", "i"),
        "i love" to listOf("you", "it", "this"),
        "i need" to listOf("to", "help", "money", "time"),
        "i want" to listOf("to", "you", "it"),
        "i know" to listOf("you", "it", "that"),
        "i miss" to listOf("you", "you!"),
        "see you" to listOf("later", "tomorrow", "soon", "again"),
        "let me" to listOf("know", "check", "see", "help"),
        "let us" to listOf("go", "meet", "know"),
        "good morning" to listOf("bro", "everyone", "how"),
        "good night" to listOf("bro", "everyone", "sleep"),
        "good luck" to listOf("bro", "to", "with"),
        "happy birthday" to listOf("bro", "to", "🎂"),
        "happy new" to listOf("year"),
        "please send" to listOf("me", "it", "photo"),
        "please wait" to listOf("a", "for", "please"),
        "please help" to listOf("me", "us"),
        "are you" to listOf("busy", "free", "home", "ready", "okay"),
        "is it" to listOf("ready", "done", "okay", "good"),
        "is there" to listOf("any", "a", "some"),
        "can you" to listOf("help", "send", "call", "check"),
        "do you" to listOf("know", "have", "want", "need"),
        "will you" to listOf("come", "send", "help"),
        "have a" to listOf("good", "nice", "great", "lot"),
        "have to" to listOf("go", "work", "send", "check"),
        "going to" to listOf("work", "home", "sleep", "send"),
        "need to" to listOf("go", "send", "check", "work"),
        "want to" to listOf("go", "see", "buy", "eat", "sleep"),
        "back home" to listOf("now", "safely", "today"),
        "at home" to listOf("now", "today", "resting"),
        "at work" to listOf("now", "today", "busy"),
        "so much" to listOf("bro", "for", "love"),
        "so sorry" to listOf("bro", "for", "about"),
        "very much" to listOf("bro", "for"),
        "a lot" to listOf("of", "bro", "thanks"),
        "a little" to listOf("bit", "busy", "tired"),
        "no problem" to listOf("bro", "at", "thanks"),
        "take care" to listOf("bro", "of", "yourself"),
        "call me" to listOf("later", "please", "back", "when"),
        "send me" to listOf("photo", "it", "please", "location"),
        "wait for" to listOf("me", "a", "you"),
        "come home" to listOf("now", "today", "safely"),
        "go home" to listOf("now", "today", "safely", "early"),
        "my name" to listOf("is"),
        "your name" to listOf("is", "please"),
        "my phone" to listOf("number", "is", "battery"),
        "phone number" to listOf("is", "please", "send"),
        "new update" to listOf("is", "available", "now"),
        "new version" to listOf("is", "available", "now"),
        "room is" to listOf("ready", "clean", "done"),
        "salary is" to listOf("today", "received", "in"),
        "money sent" to listOf("bro", "already", "please"),
        "i am busy" to listOf("now", "today", "working"),
        "i am working" to listOf("now", "today", "here"),
        "i am tired" to listOf("today", "now", "very"),
        "see you later" to listOf("bro", "today"),
        "see you tomorrow" to listOf("bro", "morning")
    )

    /** EN next words: trigram (prevPrev+prev) first, then bigram. */
    fun enNext(prev: String, prevPrev: String? = null): List<String> {
        val out = LinkedHashSet<String>()
        if (!prevPrev.isNullOrBlank()) {
            enTrigrams["${prevPrev.lowercase()} ${prev.lowercase()}"]
                ?.let { out.addAll(it) }
        }
        enBigrams[prev.lowercase()]?.let { out.addAll(it) }
        return out.toList()
    }

    private val myTrigrams: Map<String, List<String>> = mapOf(
        "ကျေးဇူး တင်" to listOf("ပါတယ်"),
        "နေကောင်း လား" to listOf("ခင်ဗျာ", "ရှင်"),
        "ဘာလုပ် နေ" to listOf("လဲ", "တာလဲ"),
        "အလုပ် ရှုပ်" to listOf("နေလို့", "နေတယ်", "တယ်"),
        "အိမ် ပြန်" to listOf("မယ်", "လာမယ်", "ရောက်ပြီ"),
        "ဖုန်း ဆက်" to listOf("ပါ", "မယ်", "ပေးပါ"),
        "ပိုက်ဆံ လွှဲ" to listOf("မယ်", "ပေးပါ", "ပြီးပြီ"),
        "စား ပြီး" to listOf("ပြီလား", "ပြီ"),
        "သွား တော့" to listOf("မယ်", "မယ်နော်"),
        "လာ တော့" to listOf("မယ်", "မယ်နော်"),
        "နောက် မှ" to listOf("ပြောမယ်", "တွေ့မယ်", "ဆက်မယ်"),
        "ခဏ နေ" to listOf("မှ", "ရင်"),
        "တကယ် လား" to listOf("ဟုတ်တယ်", "ပါ"),
        "အရမ်း ချစ်" to listOf("တယ်", "ပါတယ်"),
        "သတိ ထား" to listOf("ပါ", "နော်"),
        "ဂရု စိုက်" to listOf("ပါ", "နော်")
    )

    /** MY trigram candidates for prevPrev+prev (space-joined). */
    fun myTrigramNext(prev: String, prevPrev: String?): List<String> {
        if (prevPrev.isNullOrBlank()) return emptyList()
        return myTrigrams["$prevPrev $prev"] ?: emptyList()
    }

    val enBigramCount: Int get() = enBigrams.size
    val enTrigramCount: Int get() = enTrigrams.size
    val myTrigramCount: Int get() = myTrigrams.size
}
