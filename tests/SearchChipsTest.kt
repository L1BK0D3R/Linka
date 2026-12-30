import com.han.linka.SearchChips
import java.io.File

// v2.19: more GIF/emoji quick-search chips — existing chips kept
// once, only new terms added, no duplicates in either row.
fun main() {
    var checks = 0; var failures = 0
    fun check(name: String, ok: Boolean) {
        checks++; if (!ok) { failures++; println("FAIL: $name") }
    }
    val oldGif = listOf("trending", "funny", "love", "happy", "sad",
        "wow", "thanks", "good morning", "cat", "dance")
    val oldEmoji = listOf("love", "happy", "cat", "dog", "fire",
        "star", "heart", "food", "money", "party")
    check("gif existing kept", SearchChips.gif.containsAll(oldGif))
    check("emoji existing kept", SearchChips.emoji.containsAll(oldEmoji))
    check("gif no duplicates",
        SearchChips.gif.size == SearchChips.gif.distinct().size)
    check("emoji no duplicates",
        SearchChips.emoji.size == SearchChips.emoji.distinct().size)
    check("gif expanded 10 -> 30", SearchChips.gif.size == 30)
    check("emoji expanded 10 -> 27", SearchChips.emoji.size == 27)
    check("gif new reactions/greetings",
        SearchChips.gif.containsAll(listOf("good night", "hello",
            "congratulations", "facepalm", "hug")))
    check("emoji new alias-backed",
        SearchChips.emoji.containsAll(listOf("laugh", "cry", "kiss",
            "coffee", "flower", "gift")))
    check("no myanmar/thingyan/qatar chips",
        (SearchChips.gif + SearchChips.emoji).none {
            it in setOf("myanmar", "thingyan", "qatar")
        })
    check("terms tidy lowercase",
        (SearchChips.gif + SearchChips.emoji).all {
            it == it.lowercase() && it.isNotBlank()
        })

    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    check("gif row uses SearchChips.gif",
        svc.contains("for (term in SearchChips.gif)"))
    check("emoji row uses SearchChips.emoji",
        svc.contains("(recent + SearchChips.emoji).distinct()"))
    check("old inline lists gone",
        !svc.contains("\"good morning\", \"cat\", \"dance\"") &&
            !svc.contains("\"star\", \"heart\", \"food\", \"money\", \"party\""))
    check("version 2.26",
        File("app/build.gradle.kts").readText()
            .contains("versionName = \"2.26\""))
    println("$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
