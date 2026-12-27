import com.han.linka.GifMasonryLogic
import java.io.File
import kotlin.math.abs

// v2.18: GIF masonry — cell height from the GIF's aspect ratio so it
// fills the cell (no letterbox space, no crop), shortest-column deal.
fun main() {
    var checks = 0; var failures = 0
    fun check(name: String, ok: Boolean) {
        checks++; if (!ok) { failures++; println("FAIL: $name") }
    }
    fun near(a: Float, b: Float) = abs(a - b) < 0.001f

    // Ratio math
    check("wide gif ratio", near(GifMasonryLogic.ratio(200, 100), 0.5f))
    check("tall gif ratio", near(GifMasonryLogic.ratio(200, 300), 1.5f))
    check("unknown dims square fallback", near(GifMasonryLogic.ratio(0, 0), 1f))
    check("extreme tall clamped", near(GifMasonryLogic.ratio(100, 1000), GifMasonryLogic.MAX_RATIO))
    check("extreme wide clamped", near(GifMasonryLogic.ratio(1000, 100), GifMasonryLogic.MIN_RATIO))
    check("cell height exact aspect", GifMasonryLogic.cellHeightPx(300, 200, 100) == 150)
    check("cell height unknown square", GifMasonryLogic.cellHeightPx(300, 0, 0) == 300)
    check("cell height zero width", GifMasonryLogic.cellHeightPx(0, 200, 100) == 0)

    // Shortest-column assignment: every item placed once, balanced
    val ratios = listOf(2f, 0.5f, 0.5f, 0.5f, 0.5f, 1f)
    val cols = GifMasonryLogic.assignColumns(ratios)
    check("3 columns", cols.size == 3)
    check("all items placed once", cols.flatten().sorted() == ratios.indices.toList())
    check("tall item alone-ish first column", cols[0] == listOf(0))
    val loads = cols.map { c -> c.sumOf { ratios[it].toDouble() } }
    check("columns balanced", loads.max() - loads.min() <= 1.0)
    check("empty input", GifMasonryLogic.assignColumns(emptyList()).all { it.isEmpty() })

    // Wiring
    val svc = File("app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    val gifSection = svc.substring(
        svc.indexOf("private fun buildGifContent"),
        svc.indexOf("private fun gifStatus"))
    check("search + recents both masonry",
        gifSection.contains("buildGifMasonry(gifItems, paginate = true)") &&
            gifSection.contains("buildGifMasonry(items)"))
    check("no fixed square gif rows left", !gifSection.contains("i += 3"))
    check("cell height from measured width",
        gifSection.contains("GifMasonryLogic.cellHeightPx(w, item.width, item.height)"))
    check("tap insert + long-press share kept",
        gifSection.contains("insertGif(item)") && gifSection.contains("shareGif(item)"))
    check("no CENTER_CROP in gif cells", !gifSection.contains("CENTER_CROP"))

    val client = File("app/src/main/java/com/han/linka/GifClient.kt").readText()
    check("giphy width/height parsed",
        client.contains("optString(\"width\")") && client.contains("optString(\"height\")"))
    val stores = File("app/src/main/java/com/han/linka/Stores.kt").readText()
    check("recents store aspect",
        stores.contains("put(\"w\", gif.width)") && stores.contains("o.optInt(\"w\")"))

    val settings = File("app/src/main/java/com/han/linka/SettingsActivity.kt").readText()
    check("about website card kept",
        settings.contains("listOf(aboutCard(), websiteCard())") &&
            settings.contains("\"About\" to listOf(\"About\", \"App update\")") &&
            !settings.contains("listOf(updateCard(), websiteCard())"))
    val webCard = settings.substring(
        settings.indexOf("private fun websiteCard"),
        settings.indexOf("private fun updateCard"))
    check("website card tonal icon + chevron row",
        webCard.contains("rounded(primaryContainer, 14)") &&
            webCard.contains("Icon.GLOBE") &&
            webCard.contains("Icon.CHEVRON_RIGHT") &&
            webCard.contains("\"Linka website\""))
    check("version 2.22",
        File("app/build.gradle.kts").readText().contains("versionName = \"2.22\""))
    println("$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
