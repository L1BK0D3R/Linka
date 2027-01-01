package com.han.linka

import android.content.Context
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Loads the bundled dictionary assets (assets/dict text files, sorted
 * UTF-8 word lists; sources/licenses in assets/dict/NOTICES.txt)
 * once, off the main thread. Until loading finishes, suggestions use
 * the built-in authored lists only — first keyboard launch never
 * blocks on dictionary I/O.
 */
object DictionaryAssets {
    private val started = AtomicBoolean(false)

    fun loadAsync(context: Context) {
        if (!started.compareAndSet(false, true)) return
        val assets = context.applicationContext.assets
        Thread {
            try {
                val en = assets.open("dict/en.txt").bufferedReader()
                    .use { it.readLines() }
                Dictionary.installEnglish(en)
            } catch (e: Exception) { /* built-in list still works */ }
            try {
                val freq = assets.open("dict/en_freq.txt").bufferedReader()
                    .use { it.readLines() }
                Dictionary.installFrequency(freq)
            } catch (e: Exception) { /* authored ranking still works */ }
            try {
                val kw = assets.open("dict/emoji_keywords.txt")
                    .bufferedReader().use { it.readLines() }
                EmojiKeywords.install(kw)
            } catch (e: Exception) { /* authored aliases still work */ }
            try {
                val my = assets.open("dict/my.txt").bufferedReader()
                    .use { it.readLines() }
                MyDictionary.install(my)
            } catch (e: Exception) { /* built-in list still works */ }
        }.apply { isDaemon = true; name = "linka-dict-load" }.start()
    }
}
