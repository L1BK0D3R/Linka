package com.han.linka

/**
 * Built-in Myanmar dictionary for the suggestion strip.
 *
 * Myanmar is written without spaces between words, so suggestions work
 * three ways:
 *  1. Prefix completion of the current token (ကျေး -> ကျေးဇူးတင်ပါတယ်).
 *  2. Segmentation: if the token is a known word + the start of another
 *     (ငါသွား -> ငါသွားမယ်), complete the tail and return the whole
 *     token as the replacement.
 *  3. Next-word prediction after a space / ။ / ၊ from a bundled bigram
 *     table (learned bigrams from the user rank first, in the service).
 *
 * The word list is authored in frequency order and bucketed by first
 * character, so a lookup only scans one small bucket. Verb stems are
 * expanded with common sentence particles at first use, which keeps the
 * bundled text small while covering thousands of natural forms.
 */
object MyDictionary {

    /** Imported Myanmar word index (myanmar-words MIT + MOW CC-BY),
     *  installed async at startup; authored forms always rank first. */
    @Volatile private var index: SortedWordIndex? = null
    val importedSize: Int get() = index?.size ?: 0
    fun install(words: List<String>) { index = SortedWordIndex(words) }

    // ------------------------------------------------------------- words
    // Frequency-ordered common words and set phrases (no spaces inside,
    // matching how Myanmar is typed). Grouped loosely by topic.
    private val baseWords: List<String> = (
        // greetings / polite / chat staples
        "မင်္ဂလာပါ ကျေးဇူးတင်ပါတယ် ကျေးဇူးပါ ကျေးဇူး ဟုတ်ကဲ့ ဟုတ်တယ် မဟုတ်ဘူး " +
        "ရပါတယ် ရတယ် မရဘူး ကောင်းပါတယ် ကောင်းတယ် မကောင်းဘူး အဆင်ပြေတယ် " +
        "အဆင်မပြေဘူး နေကောင်းလား နေကောင်းပါတယ် ခင်ဗျာ ရှင် နော် ပါ ဗျာ " +
        "စိတ်မရှိပါနဲ့ တောင်းပန်ပါတယ် ခွင့်ပြုပါ ခဏလေး ခဏ စောင့်ပါ စောင့်နော် " +
        "ပြောပါ ပြောပြ ပြောပြပါ နားထောင်ပါ ကြည့်ပါ ကြည့်ကြည့် လာပါ သွားပါ " +
        "ထိုင်ပါ ဝင်ပါ ထွက်ပါ ယူပါ ပေးပါ ပို့ပါ ဖတ်ပါ ရေးပါ " +
        // pronouns / people words
        "ကျွန်တော် ကျွန်မ ကျနော် ငါ နင် မင်း သူ သူမ သူတို့ ငါတို့ " +
        "ကျွန်တော်တို့ ကျွန်မတို့ ခင်ဗျား အစ်ကို အစ်မ ညီ ညီမ မောင် " +
        "အဖေ အမေ ဖခင် မိခင် သား သမီး ကလေး လူ လူတွေ သူငယ်ချင်း " +
        "မိတ်ဆွေ မိသားစု ဆရာ ဆရာမ ကျောင်းသား ကျောင်းသူ ဝန်ထမ်း အလုပ်သမား " +
        "မန်နေဂျာ သူဌေး ဧည့်သည် ဖောက်သည် လူနာ ဆရာဝန် သူနာပြု ရဲ " +
        "ယာဉ်မောင်း အရောင်းသမား စားဖိုမှူး အင်ဂျင်နီယာ ပရိုဂရမ်မာ ဒီဇိုင်နာ " +
        // question / function words
        "ဘာလဲ ဘယ်မှာလဲ ဘယ်လောက်လဲ ဘယ်တော့လဲ ဘာကြောင့်လဲ ဘယ်သူလဲ " +
        "ဘယ်လိုလဲ ဘယ်နှစ်ခု ဘယ်နှစ် ဘယ် ဘာ ဘယ်မှာ ဘယ်တော့ " +
        "ဘာကြောင့် ဘယ်သူ ဘယ်လို ဒီ ဒါ ဒီမှာ ဒီလို ဒီလောက် " +
        "အဲဒီ အဲဒါ အဲဒီမှာ အဲဒီလို ဟို ဟိုမှာ ဘယ်ဘက် ညာဘက် " +
        "အပေါ် အောက် ရှေ့ နောက် အထဲ အပြင် အနား အဝေး အနီး " +
        "နဲ့ နှင့် ကို က မှာ မှ အတွက် ကြောင့် လို့ ဆိုရင် " +
        "ရင် တော့ လည်း ပဲ ဘဲ သာ တောင် မှ ရော လား " +
        "မလား မှာလား သလား နိုင်မလား ရမလား ဟုတ်လား မှန်လား " +
        "အားလုံး တချို့ တစ်ချို့ တစ်ခုခု ဘာမှ ဘယ်သူမှ ဘယ်တော့မှ " +
        "အမြဲ တစ်ခါတလေ တခါတလေ မကြာခဏ ချက်ချင်း ဖြည်းဖြည်း မြန်မြန် " +
        "အများကြီး နည်းနည်း များများ နည်းနည်း လုံလောက်တယ် အရမ်း " +
        "အလွန် သိပ် တော်တော် အတော်လေး နည်းနည်း ခန့်မှန်း လောက်တယ် " +
        // time
        "ဒီနေ့ မနက်ဖြန် မနေ့က တနေ့က အခု အခုပဲ နောက်မှ နောက်တော့ " +
        "မနက် မနက်စာ နေ့လယ် နေ့လယ်စာ ညနေ ည ညစာ သန်းခေါင် " +
        "မနက်ခင်း ညခင်း နေ့ ရက် အပတ် လ နှစ် အချိန် နာရီ " +
        "မိနစ် စက္ကန့် တနင်္လာ အင်္ဂါ ဗုဒ္ဓဟူး ကြာသပတေး သောကြာ စနေ တနင်္ဂနွေ " +
        "ဇန်နဝါရီ ဖေဖော်ဝါရီ မတ် ဧပြီ မေ ဇွန် ဇူလိုင် ဩဂုတ် စက်တင်ဘာ " +
        "အောက်တိုဘာ နိုဝင်ဘာ ဒီဇင်ဘာ သင်္ကြန် ပွဲတော် အားလပ်ရက် ပိတ်ရက် " +
        "ရုံးပိတ်ရက် အလုပ်ချိန် နောက်ကျတယ် စောတယ် အချိန်မီ နောက်တစ်ခါ " +
        "နောက်တစ်ပတ် နောက်လ နောက်နှစ် ဒီအပတ် ဒီလ ဒီနှစ် ပြီးခဲ့တဲ့ " +
        // numbers / quantity
        "တစ် နှစ် သုံး လေး ငါး ခြောက် ခုနစ် ရှစ် ကိုး ဆယ် " +
        "ဆယ့်တစ် ဆယ့်နှစ် နှစ်ဆယ် သုံးဆယ် လေးဆယ် ငါးဆယ် တစ်ရာ တစ်ထောင် " +
        "တစ်သောင်း တစ်သိန်း ပထမ ဒုတိယ တတိယ နောက်ဆုံး အကုန် " +
        "တစ်ခု နှစ်ခု သုံးခု တစ်ယောက် နှစ်ယောက် တစ်ခါ နှစ်ခါ " +
        "တစ်ရက် နှစ်ရက် တစ်ပတ် တစ်လ တစ်နှစ် တစ်နာရီ တစ်မိနစ် " +
        // places
        "အိမ် အခန်း အလုပ်ရုံ ရုံး ကျောင်း တက္ကသိုလ် ဆေးရုံ ဆေးခန်း " +
        "ဈေး ဆိုင် ကုန်တိုက် စားသောက်ဆိုင် လက်ဖက်ရည်ဆိုင် ဟိုတယ် တည်းခိုခန်း " +
        "လေဆိပ် ဘူတာ ကားဂိတ် ဆိပ်ကမ်း လမ်း တံတား မြို့ ရွာ " +
        "နိုင်ငံ ပြည်နယ် တိုင်း ခရိုင် မြို့နယ် ရပ်ကွက် ရန်ကုန် မန္တလေး " +
        "နေပြည်တော် မြန်မာ ကာတာ ဒိုဟာ ထိုင်း စင်ကာပူ မလေးရှား " +
        "ဗလီ ဘုရား ဘုန်းကြီးကျောင်း ချာ့ခ်ျ ပန်းခြံ ကမ်းခြေ တောင် မြစ် " +
        "ပင်လယ် ကျွန်း ရေ ကမ်းနား ဈေးကြီး ဆေးဆိုင် ဘဏ် စာတိုက် " +
        "ရဲစခန်း မီးသတ် စာကြည့်တိုက် ပြတိုက် ရုပ်ရှင်ရုံ အားကစားကွင်း " +
        // food / drink
        "ထမင်း ဟင်း ဟင်းချို အသုပ် အကြော် အကင် မုန့် မုန့်ဟင်းခါး " +
        "ခေါက်ဆွဲ ရှမ်းခေါက်ဆွဲ နန်းကြီးသုပ် လက်ဖက်သုပ် ထမင်းကြော် ကြက်သား " +
        "ဝက်သား အမဲသား ဆိတ်သား ငါး ပုစွန် ကြက်ဥ ဘဲဥ နို့ " +
        "ရေ ရေနွေး ကော်ဖီ လက်ဖက်ရည် အအေး ဖျော်ရည် ဘီယာ အရက် " +
        "သကြား ဆား ဆီ ငရုတ်သီး ကြက်သွန် ဂျင်း သံပရာ ခရမ်းချဉ်သီး " +
        "အာလူး မုန်လာဥ အသီးအရွက် သစ်သီး ငှက်ပျောသီး လိမ္မော်သီး ပန်းသီး " +
        "သရက်သီး ဖရဲသီး နာနတ်သီး စပျစ်သီး မနက်စာ နေ့လယ်စာ ညစာ " +
        "ဆာတယ် ဗိုက်ဆာတယ် ရေငတ်တယ် စားချင်တယ် သောက်ချင်တယ် အရသာ " +
        "ချိုတယ် ချဉ်တယ် စပ်တယ် ခါးတယ် ငန်တယ် မွှေးတယ် " +
        // body / health
        "ခေါင်း မျက်နှာ မျက်လုံး နား နှာခေါင်း ပါးစပ် သွား လျှာ " +
        "လည်ပင်း ပခုံး လက် လက်ချောင်း ခြေ ခြေချောင်း ရင်ဘတ် ဗိုက် " +
        "ကျော နှလုံး အသည်း အဆုတ် ဦးနှောက် အရိုး သွေး အရေပြား " +
        "ဖျားတယ် နာတယ် ကိုက်တယ် ခေါင်းကိုက်တယ် ဗိုက်နာတယ် ချောင်းဆိုးတယ် " +
        "နှာစေးတယ် အဖျား ဆေး ဆေးဝါး ဗီတာမင် ကာကွယ်ဆေး ခွဲစိတ်တယ် " +
        "ကျန်းမာရေး ကျန်းမာတယ် နေမကောင်းဘူး ပင်ပန်းတယ် အိပ်ချင်တယ် " +
        "အားနည်းတယ် မူးတယ် အန်တယ် ဝမ်းလျှောတယ် ဒဏ်ရာ သွေးထွက်တယ် " +
        // home / daily objects
        "တံခါး ပြတင်းပေါက် နံရံ ကြမ်းပြင် မျက်နှာကြက် မီး ပန်ကာ " +
        "အဲယားကွန်း ရေခဲသေတ္တာ တီဗီ ကွန်ပျူတာ ဖုန်း အားသွင်းကြိုး ဘက်ထရီ " +
        "စားပွဲ ကုလားထိုင် ကုတင် မွေ့ရာ ခေါင်းအုံး စောင် အဝတ် အင်္ကျီ " +
        "ဘောင်းဘီ ဖိနပ် ဦးထုပ် အိတ် ပိုက်ဆံအိတ် သော့ မျက်မှန် နာရီ " +
        "စာအုပ် ဘောပင် ခဲတံ စာရွက် ကတ်ကြေး ဓား ဇွန်း ခက်ရင်း " +
        "ပန်းကန် ခွက် ရေနွေးအိုး အိုး ဒယ်အိုး ဆပ်ပြာ သွားတိုက်ဆေး " +
        "သွားပွတ်တံ ခေါင်းလျှော်ရည် မျက်နှာသုတ်ပဝါ မှန် ဘီး ရေချိုးခန်း " +
        "အိမ်သာ မီးဖိုချောင် အိပ်ခန်း ဧည့်ခန်း လှေကား ဓာတ်လှေကား ကားပါကင် " +
        // money / shopping
        "ပိုက်ဆံ ငွေ ကျပ် ဒေါ်လာ ရီယယ် ဈေး ဈေးနှုန်း ဈေးကြီးတယ် " +
        "ဈေးပေါတယ် လျှော့ဈေး အလကား ဝယ်တယ် ရောင်းတယ် ငှားတယ် " +
        "လစာ ဘောနပ်စ် အကြွေး ချေးငွေ အတိုး ဘဏ်အကောင့် ကတ် " +
        "ငွေလွှဲ လွှဲတယ် ပို့တယ် လက်ခံတယ် ပေးချေတယ် ပြေစာ " +
        "အခွန် အာမခံ စာချုပ် လက်မှတ် လက်မှတ်ထိုးတယ် အာမခံချက် " +
        // transport / travel
        "ကား တက္ကစီ ဘတ်စ်ကား ရထား လေယာဉ် သင်္ဘော စက်ဘီး ဆိုင်ကယ် " +
        "လက်မှတ် ခရီး ခရီးသွား ခရီးသည် ပတ်စပို့ ဗီဇာ လေဆိပ် " +
        "ထွက်ခွာ ဆိုက်ရောက် နောက်ကျတယ် ပျက်တယ် ယာဉ်ကြော ပိတ်တယ် " +
        "မောင်းတယ် စီးတယ် လမ်းလျှောက်တယ် ပြေးတယ် ရပ်တယ် လှည့်တယ် " +
        "တည့်တည့်သွား ဘယ်ကွေ့ ညာကွေ့ ရပ်ပါ ဆီဆိုင် ဆီ တာယာ " +
        // work / school / tech
        "အလုပ် အလုပ်လုပ် အစည်းအဝေး အစီရင်ခံစာ အစီအစဉ် ပရောဂျက် " +
        "တာဝန် အချိန်ဇယား ခွင့် ခွင့်ရက် အချိန်ပို ညဆိုင်း နေ့ဆိုင်း " +
        "စာမေးပွဲ သင်ခန်းစာ အိမ်စာ သင်တယ် လေ့လာတယ် လေ့ကျင့်တယ် " +
        "အင်္ဂလိပ် မြန်မာစာ သင်္ချာ သိပ္ပံ သမိုင်း ပထဝီ ကွန်ပျူတာ " +
        "အင်တာနက် ဝက်ဘ်ဆိုက် အက်ပ် ဆော့ဖ်ဝဲ ဖုန်းနံပါတ် အီးမေးလ် " +
        "စကားဝှက် အကောင့် မက်ဆေ့ချ် စာတို ဓာတ်ပုံ ဗီဒီယို သီချင်း " +
        "ရုပ်ရှင် ဂိမ်း ကီးဘုတ် မျက်နှာပြင် ခလုတ် ဖိုင် ဒေါင်းလုပ် " +
        "အပ်လုပ် အပ်ဒိတ် ဗားရှင်း အမှား ပြဿနာ အဖြေ နည်းလမ်း " +
        "အကြံဉာဏ် အတွေ့အကြုံ ကျွမ်းကျင် အောင်မြင်တယ် ကျရှုံးတယ် ကြိုးစားတယ် " +
        // nature / weather
        "နေ့ နေရောင် လ ကြယ် မိုးကောင်း မိုးရွာတယ် မိုးရွာ လေ " +
        "လေတိုက်တယ် ပူတယ် အေးတယ် နွေးတယ် စိုထိုင်းတယ် ခြောက်တယ် " +
        "မိုးတိမ် လျှပ်စီး မိုးကြိုး နှင်း ရေခဲ သစ်ပင် ပန်း မြက် " +
        "တောင် မြစ် ပင်လယ် ကမ်းခြေ ကျွန်း သဲ ကျောက် မြေ " +
        "ခွေး ကြောင် ငှက် ငါး မြင်း နွား ဆိတ် ကြက် ဘဲ " +
        // adjectives / feelings
        "ကြီးတယ် သေးတယ် ရှည်တယ် တိုတယ် မြင့်တယ် နိမ့်တယ် ကျယ်တယ် " +
        "ကျဉ်းတယ် လေးတယ် ပေါ့တယ် မာတယ် ပျော့တယ် ခိုင်တယ် အားကောင်းတယ် " +
        "မြန်တယ် နှေးတယ် လွယ်တယ် ခက်တယ် အရေးကြီးတယ် အရေးမကြီးဘူး " +
        "လှတယ် ချောတယ် ကြည့်ကောင်းတယ် သန့်တယ် ညစ်ပတ်တယ် အသစ် အဟောင်း " +
        "ကောင်းတယ် ဆိုးတယ် မှန်တယ် မှားတယ် တူတယ် ကွာတယ် ထူးခြားတယ် " +
        "ပျော်တယ် ဝမ်းသာတယ် ဝမ်းနည်းတယ် စိတ်ညစ်တယ် စိတ်ဆိုးတယ် ကြောက်တယ် " +
        "စိတ်ပူတယ် စိတ်ချတယ် ချစ်တယ် မုန်းတယ် သတိရတယ် လွမ်းတယ် " +
        "ရှက်တယ် အံ့ဩတယ် စိတ်ဝင်စားတယ် ပျင်းတယ် စိတ်လှုပ်ရှားတယ် " +
        "အနီရောင် အပြာရောင် အစိမ်းရောင် အဝါရောင် အဖြူရောင် အမည်းရောင် " +
        "ခရမ်းရောင် ပန်းရောင် လိမ္မော်ရောင် အညိုရောင် မီးခိုးရောင် ရွှေရောင် " +
        // common verbs as full forms
        "ရှိတယ် မရှိဘူး သိတယ် မသိဘူး နားလည်တယ် နားမလည်ဘူး " +
        "လိုတယ် မလိုဘူး လိုချင်တယ် ရချင်တယ် ဖြစ်တယ် ဖြစ်မယ် " +
        "လုပ်တယ် လုပ်မယ် သွားတယ် သွားမယ် လာတယ် လာမယ် ရောက်တယ် " +
        "ပြန်တယ် ပြန်လာမယ် နေတယ် နေမယ် ထိုင်တယ် ထတယ် အိပ်တယ် " +
        "နိုးတယ် စားတယ် သောက်တယ် ကြည့်တယ် နားထောင်တယ် ပြောတယ် " +
        "မေးတယ် ဖြေတယ် ဖတ်တယ် ရေးတယ် သင်တယ် စဉ်းစားတယ် " +
        "မှတ်မိတယ် မေ့တယ် ယုံကြည်တယ် မျှော်လင့်တယ် စောင့်တယ် ရှာတယ် " +
        "တွေ့တယ် ပျောက်တယ် ယူတယ် ပေးတယ် ပို့တယ် လက်ခံတယ် " +
        "ဖွင့်တယ် ပိတ်တယ် စတယ် ပြီးတယ် ရပ်တယ် ဆက်လုပ်တယ် " +
        "ပြောင်းတယ် ပြင်တယ် ဖျက်တယ် ထည့်တယ် ထုတ်တယ် ရွေးတယ် " +
        "သုံးတယ် အသုံးပြုတယ် စမ်းတယ် စစ်တယ် စစ်ဆေးတယ် ကူညီတယ် " +
        "တောင်းတယ် ခွင့်ပြုတယ် တားတယ် ခေါ်တယ် ဖိတ်တယ် နှုတ်ဆက်တယ် " +
        // set phrases people actually type
        "ဘာလုပ်နေလဲ ဘာလုပ်နေတာလဲ ဘယ်သွားမလဲ ဘယ်ကလာတာလဲ ဘယ်မှာနေလဲ " +
        "စားပြီးပြီလား စားပြီးပြီ မစားရသေးဘူး သွားတော့မယ် လာတော့မယ် " +
        "ရောက်ပြီ ရောက်တော့မယ် ပြန်လာပြီ အိမ်ရောက်ပြီ အလုပ်မှာရှိတယ် " +
        "အလုပ်ရှုပ်နေတယ် အလုပ်ရှုပ်လို့ ခဏနေမှ ပြန်ပြောမယ် နောက်မှပြောမယ် " +
        "ဖုန်းဆက်ပါ ဖုန်းခေါ်ပါ မက်ဆေ့ချ်ပို့ပါ ပုံပို့ပါ လိပ်စာပို့ပါ " +
        "ဘယ်လောက်ကျလဲ ဘယ်လောက်ပေးရမလဲ လျှော့ပေးပါ ဈေးလျှော့ပါ " +
        "သတိထားပါ ဂရုစိုက်ပါ ကျန်းမာပါစေ ပျော်ရွှင်ပါစေ မွေးနေ့ပျော်ရွှင်ပါစေ " +
        "နှစ်သစ်ကူးပျော်ရွှင်ပါစေ အောင်မြင်ပါစေ ကံကောင်းပါစေ အဆင်ပြေပါစေ " +
        "မနက်ဖြန်တွေ့မယ် နောက်တွေ့မယ် ပြန်တွေ့ကြမယ် နှုတ်ဆက်ပါတယ် သွားတော့မယ်နော် " +
        "ချစ်တယ် အရမ်းချစ်တယ် သတိရတယ် လွမ်းတယ် တွေ့ချင်တယ် " +
        "ဟုတ်လား တကယ်လား တကယ်ပါ မယုံဘူး ယုံတယ် စိတ်ချပါ " +
        "ပြဿနာမရှိဘူး ကိစ္စမရှိဘူး အရေးမကြီးဘူး ရပါတယ်နော် ဟုတ်ကဲ့ပါ " +
        // Colloquial chat words the imported lists lack.
        "တိုင်ပတ် ဒစ်လည် ချစ်သူ မိန်းမ ကိုကို ညီမလေး မောင်လေး " +
        "အစ်ကိုကြီး အစ်မကြီး ဟုတ်ပြီ ရပြီ သိပြီ တွေ့ပြီ ပို့ပြီ " +
        "ပြီးသွားပြီ မရသေးဘူး မပြီးသေးဘူး အဆင်ပြေရဲ့လား"
        ).split(" ").distinct()

    // Verb stems expanded with particles below.
    private val verbStems: List<String> = (
        "သွား လာ ပြန် နေ ထိုင် အိပ် စား သောက် ကြည့် နားထောင် ပြော မေး ဖြေ " +
        "ဖတ် ရေး သင် လုပ် ကစား ပြေး လမ်းလျှောက် မောင်း စီး ဝယ် ရောင်း ငှား " +
        "ပေး ယူ ပို့ ဖွင့် ပိတ် စဉ်းစား မှတ်မိ မေ့ ယုံကြည် စောင့် ရှာ တွေ့ " +
        "ခေါ် ဖိတ် ကူညီ တောင်း ပြင် ဖျက် ထည့် ထုတ် ရွေး သုံး စမ်း စစ် " +
        "စ လုပ် ပြီး ရပ် ပြောင်း ရောက် ထွက် ဝင် တက် ဆင်း ကူး ဖြတ် " +
        "ချက် ကြော် ကင် ပြုတ် လှီး ဆေး လျှော် သန့်ရှင်း သိမ်း ဝတ် ချွတ် " +
        "ရိုက် ဆွဲ တွန်း ကိုင် လွှတ် ပစ် ဖမ်း ချ ချိတ် ချုပ် ယက် " +
        "ဆောက် ဖြို တူး စိုက် ရိတ် ခူး ခြွေ သွေး မှုတ် ဖုတ် " +
        "သီ ဆို က ခုန် အော် ရယ် ငို ပြုံး နမ်း ဖက် နှုတ်ဆက် " +
        "လေ့လာ လေ့ကျင့် သင်ယူ မှတ် ကျက် ဖြေဆို အောင် ကျ ရှုံး နိုင် " +
        "အိပ်ပျော် နိုးထ အိပ်ယာထ ရေချိုး သွားတိုက် မျက်နှာသစ် အဝတ်လဲ " +
        "အလုပ်လုပ် အစည်းအဝေးလုပ် ဖုန်းဆက် ဖုန်းပြော စာပို့ ပုံရိုက် " +
        "ဒေါင်းလုပ် အပ်လုပ် အပ်ဒိတ် ထည့်သွင်း ဖယ်ရှား သိမ်းဆည်း " +
        "ရှာဖွေ ရွေးချယ် ဆုံးဖြတ် အတည်ပြု ငြင်းပယ် လက်ခံ သဘောတူ " +
        "စိတ်ပူ စိတ်ဆိုး ပျော် ဝမ်းသာ ဝမ်းနည်း ကြောက် ရှက် အံ့ဩ " +
        "ချစ် မုန်း သတိရ လွမ်း မျှော်လင့် ယုံကြည် သံသယဖြစ်"
        ).split(" ").distinct()

    private val verbParticles = listOf(
        "တယ်", "မယ်", "ပါ", "လား", "နော်", "ပြီး", "နေတယ်", "ခဲ့တယ်",
        "ချင်တယ်", "ရမယ်", "နိုင်တယ်", "တတ်တယ်", "တော့မယ်", "ပါမယ်",
        "လိုက်ပါ", "ပေးပါ", "ကြည့်ပါ", "ပါဦး", "မလား", "သလား"
    )

    // Common nouns that take case particles naturally.
    private val nounStems: List<String> = (
        "အိမ် အလုပ် ကျောင်း ဈေး ဆိုင် မြို့ လမ်း ဖုန်း ပိုက်ဆံ စာ စာအုပ် " +
        "ကား အခန်း ရေ ထမင်း သူငယ်ချင်း မိသားစု အချိန် နေ့ ည " +
        "လက် ခြေ ခေါင်း မျက်လုံး အဝတ် အိတ် သော့ တံခါး မီး " +
        "ဟိုတယ် ဆေးရုံ ဘဏ် လေဆိပ် ဘူတာ ပန်းခြံ ကမ်းခြေ တောင် မြစ်"
        ).split(" ").distinct()

    private val nounParticles = listOf("ကို", "မှာ", "က", "နဲ့", "တွေ", "လေး", "ပဲ", "တော့", "လည်း", "အတွက်")

    /** All forms, frequency order preserved, bucketed by first char. */
    private val byFirstChar: Map<Char, List<String>> by lazy {
        val all = LinkedHashSet<String>()
        all.addAll(baseWords)
        for (v in verbStems) for (p in verbParticles) all.add(v + p)
        for (n in nounStems) for (p in nounParticles) all.add(n + p)
        all.groupBy { it.first() }
    }

    /** Authored-order rank (frequency proxy) for every form. */
    private val authoredRank: Map<String, Int> by lazy {
        val all = LinkedHashSet<String>()
        all.addAll(baseWords)
        for (v in verbStems) for (p in verbParticles) all.add(v + p)
        for (n in nounStems) for (p in nounParticles) all.add(n + p)
        all.withIndex().associate { (i, w) -> w to i }
    }

    /** Frequency score (v2.48): authored frequency list, then
     *  authored order; imported-only words score low. */
    fun frequencyScore(word: String): Int {
        val f = NGramLogic.myFrequencyScore(word)
        if (f > 0) return f
        authoredRank[word]?.let {
            return (700 - it / 20).coerceAtLeast(50) }
        return 20
    }

    val size: Int get() = byFirstChar.values.sumOf { it.size }

    private fun bucket(prefix: String): List<String> =
        if (prefix.isEmpty()) emptyList() else byFirstChar[prefix.first()] ?: emptyList()

    /**
     * Completions for the current [prefix] token. Recent words first,
     * then prefix matches, then segmentation completions, then
     * one-edit corrections when nothing else matched.
     */
    fun suggest(prefix: String, recent: List<String>, limit: Int = 12): List<String> {
        val out = LinkedHashSet<String>()
        for (w in recent) {
            if (!w.any { it.code in 0x1000..0x109F }) continue
            if (prefix.isEmpty() || (w.startsWith(prefix) && w != prefix)) out.add(w)
            if (out.size >= limit) return out.toList()
        }
        if (prefix.isEmpty()) {
            out.addAll(commonStarters)
            return out.take(limit)
        }
        // 1) Direct prefix completion, shortest (most likely) first.
        bucket(prefix)
            .filter { it.startsWith(prefix) && it != prefix }
            .sortedWith(compareByDescending<String> { frequencyScore(it) }
                .thenBy { it.length })
            .forEach { if (out.size < limit) out.add(it) }
        // 1b) Imported dictionary prefix completion.
        if (out.size < limit) {
            index?.prefix(prefix, limit, scanCap = 2000)?.forEach {
                if (out.size < limit) out.add(it)
            }
        }
        // 2) Segmentation: known head + completable tail.
        if (out.size < limit && prefix.length >= 3) {
            var split = prefix.length - 1
            while (split >= 2 && out.size < limit) {
                val head = prefix.substring(0, split)
                val tail = prefix.substring(split)
                if (isKnown(head)) {
                    bucket(tail)
                        .filter { it.startsWith(tail) && it != tail }
                        .sortedWith(compareByDescending<String> {
                            frequencyScore(it) }.thenBy { it.length })
                        .forEach { if (out.size < limit) out.add(head + it) }
                }
                split--
            }
        }
        // 3) Correction: same first letter, keyboard-weighted
        // distance (transposition / missing / extra sign are cheap),
        // authored forms before imported ones.
        if (out.isEmpty() && prefix.length >= 3) {
            val authored = bucket(prefix)
            val pool = authored + (index?.correctionCandidates(prefix)
                ?: emptyList())
            AutocorrectLogic.rank(prefix, pool) { w ->
                if (w in authored) 0.15 + frequencyScore(w) / 5000.0 else 0.0
            }.filter { it.score <= 1.3 }
                .take(limit)
                .forEach { out.add(it.word) }
        }
        return out.take(limit)
    }

    private fun isKnown(word: String): Boolean =
        bucket(word).any { it == word } || index?.contains(word) == true

    private val commonStarters = listOf(
        "မင်္ဂလာပါ", "ကျေးဇူး", "ဟုတ်ကဲ့", "ဒီနေ့", "အခု", "နောက်မှ"
    )

    // ---------------------------------------------------------- next word
    /**
     * Bundled Myanmar bigrams: previous word (or phrase ending) to the
     * words that most often follow it in chat. Matching is by suffix so
     * "ငါကျေးဇူး" still finds the ကျေးဇူး row.
     */
    private val bigrams: Map<String, List<String>> = mapOf(
        "မင်္ဂလာပါ" to listOf("ခင်ဗျာ", "ရှင်", "နေကောင်းလား"),
        "ကျေးဇူး" to listOf("တင်ပါတယ်", "ပါ", "အများကြီး"),
        "ကျေးဇူးတင်ပါတယ်" to listOf("ခင်ဗျာ", "နော်"),
        "နေကောင်း" to listOf("လား", "ပါတယ်", "ရဲ့လား"),
        "ဘယ်" to listOf("မှာလဲ", "လောက်လဲ", "တော့လဲ", "သူလဲ"),
        "ဘာ" to listOf("လဲ", "လုပ်နေလဲ", "ကြောင့်လဲ", "ဖြစ်တာလဲ"),
        "ဒီနေ့" to listOf("အလုပ်များတယ်", "ဘာလုပ်မလဲ", "မိုးရွာတယ်", "အဆင်ပြေလား"),
        "မနက်ဖြန်" to listOf("တွေ့မယ်", "သွားမယ်", "အလုပ်ရှိတယ်", "အားလား"),
        "အခု" to listOf("ဘယ်မှာလဲ", "ဘာလုပ်နေလဲ", "လာမယ်", "သွားတော့မယ်"),
        "နောက်မှ" to listOf("ပြောမယ်", "တွေ့မယ်", "ဆက်မယ်"),
        "ခဏ" to listOf("စောင့်ပါ", "နေမှ", "လေး"),
        "ငါ" to listOf("သွားမယ်", "လာမယ်", "အိမ်မှာရှိတယ်", "အလုပ်များတယ်"),
        "ကျွန်တော်" to listOf("သွားမယ်", "လာမယ်", "အလုပ်မှာပါ", "နားလည်ပါတယ်"),
        "ကျွန်မ" to listOf("သွားမယ်", "လာမယ်", "အလုပ်မှာပါ"),
        "မင်း" to listOf("ဘယ်မှာလဲ", "ဘာလုပ်နေလဲ", "နေကောင်းလား", "အားလား"),
        "သူ" to listOf("လာမယ်", "သွားပြီ", "ပြောတယ်", "ရှိတယ်"),
        "အလုပ်" to listOf("ရှုပ်နေတယ်", "များတယ်", "ပြီးပြီ", "သွားမယ်"),
        "အလုပ်ရှုပ်" to listOf("နေလို့", "တယ်", "နေတယ်"),
        "အိမ်" to listOf("ပြန်မယ်", "ရောက်ပြီ", "မှာရှိတယ်", "သွားမယ်"),
        "ဖုန်း" to listOf("ဆက်ပါ", "ခေါ်ပါ", "နံပါတ်", "ဆက်မယ်"),
        "ပိုက်ဆံ" to listOf("လွှဲမယ်", "ပို့မယ်", "ရှိတယ်", "လိုတယ်"),
        "ဈေး" to listOf("ဘယ်လောက်လဲ", "ကြီးတယ်", "ပေါတယ်", "လျှော့ပါ"),
        "စား" to listOf("ပြီးပြီလား", "ပြီးပြီ", "ချင်တယ်", "မယ်"),
        "သောက်" to listOf("ချင်တယ်", "မယ်", "ပြီးပြီ"),
        "သွား" to listOf("မယ်", "တော့မယ်", "ပြီ", "ချင်တယ်"),
        "လာ" to listOf("မယ်", "ပါ", "တော့မယ်", "ပြီ"),
        "ပြန်" to listOf("လာမယ်", "သွားမယ်", "ပြောမယ်", "တွေ့မယ်"),
        "ရောက်" to listOf("ပြီ", "တော့မယ်", "ပြီလား"),
        "ပြော" to listOf("ပါ", "ပြပါ", "မယ်", "ချင်တယ်"),
        "ကြည့်" to listOf("ပါ", "ကြည့်", "မယ်", "ချင်တယ်"),
        "လုပ်" to listOf("မယ်", "ပါ", "နေတယ်", "ပြီးပြီ"),
        "လိုချင်" to listOf("တယ်", "လား", "ပါတယ်"),
        "ချစ်" to listOf("တယ်", "ပါတယ်", "လား"),
        "သတိရ" to listOf("တယ်", "ပါတယ်", "နေတယ်"),
        "ပျော်" to listOf("တယ်", "ပါတယ်", "ရွှင်ပါစေ"),
        "စိတ်ညစ်" to listOf("တယ်", "နေတယ်", "စရာ"),
        "ပင်ပန်း" to listOf("တယ်", "နေပြီ", "လိုက်တာ"),
        "အိပ်ချင်" to listOf("တယ်", "နေပြီ", "လိုက်တာ"),
        "ဟုတ်" to listOf("ကဲ့", "တယ်", "လား", "ကဲ့ပါ"),
        "ရ" to listOf("ပါတယ်", "တယ်", "မလား", "ပြီ"),
        "ရှိ" to listOf("တယ်", "လား", "ပါတယ်", "သေးလား"),
        "သိ" to listOf("တယ်", "လား", "ပါတယ်", "ချင်တယ်"),
        "နားလည်" to listOf("တယ်", "ပါတယ်", "လား"),
        "အဆင်ပြေ" to listOf("တယ်", "ပါတယ်", "လား", "ပါစေ"),
        "ကောင်း" to listOf("တယ်", "ပါတယ်", "လား", "ပါတယ်"),
        "မကောင်း" to listOf("ဘူး", "ပါဘူး"),
        "စောင့်" to listOf("ပါ", "နော်", "နေတယ်", "မယ်"),
        "ပို့" to listOf("ပါ", "မယ်", "ပေးပါ", "ပြီးပြီ"),
        "ပေး" to listOf("ပါ", "မယ်", "လိုက်ပါ"),
        "ယူ" to listOf("ပါ", "မယ်", "လိုက်ပါ"),
        "ဝယ်" to listOf("မယ်", "ချင်တယ်", "ပြီးပြီ", "ပါ"),
        "တွေ့" to listOf("မယ်", "ကြမယ်", "ချင်တယ်", "ပြီ"),
        "အား" to listOf("လား", "တယ်", "ပါတယ်"),
        "မအား" to listOf("ဘူး", "သေးဘူး", "လို့ပါ"),
        "ပြီး" to listOf("ပြီ", "ရင်", "တော့"),
        "ပြီးပြီ" to listOf("နော်", "လား"),
        "မနက်" to listOf("ဖြန်", "စာ", "ခင်း"),
        "ည" to listOf("နေ", "စာ", "ကျရင်", "အိပ်မယ်"),
        "နေ့" to listOf("လယ်", "တိုင်း", "ကောင်းလား"),
        "တကယ်" to listOf("လား", "ပါ", "ပြောတာ"),
        "အရမ်း" to listOf("ကောင်းတယ်", "ပျော်တယ်", "ချစ်တယ်", "ပင်ပန်းတယ်"),
        "နည်းနည်း" to listOf("စောင့်ပါ", "နောက်ကျမယ်", "လေး"),
        "အများကြီး" to listOf("ကျေးဇူးတင်ပါတယ်", "ရှိတယ်", "လိုတယ်"),
        "အားလုံး" to listOf("အဆင်ပြေပါတယ်", "ကောင်းပါတယ်", "ပြီးပြီ"),
        "ပြဿနာ" to listOf("မရှိဘူး", "ရှိတယ်", "ဖြစ်နေတယ်"),
        "ကိစ္စ" to listOf("မရှိဘူး", "ရှိတယ်", "မရှိပါဘူး"),
        "သတိ" to listOf("ထားပါ", "ရတယ်", "ထားနော်"),
        "ဂရု" to listOf("စိုက်ပါ", "စိုက်နော်"),
        "မွေးနေ့" to listOf("ပျော်ရွှင်ပါစေ", "မင်္ဂလာပါ"),
        "နှစ်သစ်" to listOf("ကူးပျော်ရွှင်ပါစေ", "မင်္ဂလာပါ"),
        "အောင်မြင်" to listOf("ပါစေ", "တယ်", "ပါတယ်"),
        "ကံကောင်း" to listOf("ပါစေ", "တယ်"),
        "ကျန်းမာ" to listOf("ပါစေ", "ရေး", "တယ်"),
        "မိုး" to listOf("ရွာတယ်", "ရွာနေတယ်", "ကောင်းတယ်"),
        "နေ" to listOf("ပူတယ်", "ကောင်းလား", "ထွက်တယ်"),
        "လေ" to listOf("တိုက်တယ်", "ကောင်းတယ်"),
        "ကား" to listOf("ပိတ်တယ်", "မောင်းမယ်", "စီးမယ်", "ရောက်ပြီ"),
        "လေယာဉ်" to listOf("ထွက်မယ်", "ဆိုက်မယ်", "နောက်ကျတယ်"),
        "ဟိုတယ်" to listOf("ရောက်ပြီ", "မှာ", "ဘွတ်ကင်လုပ်မယ်"),
        "အခန်း" to listOf("နံပါတ်", "မှာ", "သန့်ရှင်းပြီးပြီ", "အဆင်သင့်ဖြစ်ပြီ"),
        "ဧည့်သည်" to listOf("ရောက်ပြီ", "လာမယ်", "စောင့်နေတယ်"),
        "မန်နေဂျာ" to listOf("ပြောတယ်", "ခေါ်တယ်", "ဆီ"),
        "လစာ" to listOf("ရပြီ", "ဝင်ပြီ", "ဘယ်လောက်လဲ"),
        "ခွင့်" to listOf("ယူမယ်", "ရက်", "တောင်းမယ်"),
        "စာမေးပွဲ" to listOf("ရှိတယ်", "ဖြေမယ်", "အောင်တယ်"),
        "အင်္ဂလိပ်" to listOf("စကား", "လို", "သင်မယ်"),
        "မြန်မာ" to listOf("စာ", "လို", "နိုင်ငံ", "စကား"),
        "ဖုန်းနံပါတ်" to listOf("ပေးပါ", "ပို့ပါ", "ဘယ်လောက်လဲ"),
        "လိပ်စာ" to listOf("ပို့ပါ", "ပေးပါ", "ဘယ်မှာလဲ"),
        "ပုံ" to listOf("ပို့ပါ", "ရိုက်မယ်", "ကောင်းတယ်"),
        "ဗီဒီယို" to listOf("ပို့ပါ", "ကြည့်မယ်", "ကောင်းတယ်"),
        "သီချင်း" to listOf("နားထောင်မယ်", "ကောင်းတယ်", "ဆိုမယ်"),
        "ရုပ်ရှင်" to listOf("ကြည့်မယ်", "ကောင်းတယ်", "သွားကြည့်မယ်"),
        "ဂိမ်း" to listOf("ကစားမယ်", "နိုင်တယ်", "ရှုံးတယ်")
    )

    /** Sentence starters offered after ။ or at an empty field. */
    val starters: List<String> = listOf(
        "မင်္ဂလာပါ", "ဟုတ်ကဲ့", "ကျေးဇူး", "ဒီနေ့", "အခု", "နောက်မှ"
    )

    /**
     * Next-word candidates for [prev] (the token before the space).
     * Learned pairs rank first; bundled bigrams match by suffix so a
     * no-space token like "ငါကျေးဇူး" still predicts "တင်ပါတယ်".
     */
    fun nextWord(prev: String, learned: List<String>, limit: Int = 8,
                 prevPrev: String? = null): List<String> {
        val out = LinkedHashSet<String>()
        out.addAll(learned.filter { it.any { c -> c.code in 0x1000..0x109F } })
        out.addAll(NGramLogic.myTrigramNext(prev.trim(), prevPrev))
        val token = prev.trim().trimEnd('။', '၊', '.', ',', '!', '?')
        bigrams[token]?.let { out.addAll(it) }
        if (out.size < limit) {
            // Longest suffix key wins (most specific context).
            val key = bigrams.keys
                .filter { it.length < token.length && token.endsWith(it) }
                .maxByOrNull { it.length }
            if (key != null) out.addAll(bigrams[key] ?: emptyList())
        }
        if (out.isEmpty() && (prev.endsWith("။") || prev.endsWith("၊"))) {
            out.addAll(starters)
        }
        // Keep next-word prediction visible for ordinary words that do
        // not yet have a bundled or personally learned Myanmar bigram.
        if (out.isEmpty()) {
            out.addAll(listOf("တယ်", "ပါ", "နော်", "မယ်", "လား", "ပြီး"))
        }
        return out.take(limit)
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
}
