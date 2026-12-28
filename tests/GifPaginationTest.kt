import com.han.linka.GifPaginationLogic
import java.io.File

// v2.22: GIF category/search/trending pagination — 50/page (was a
// single fixed 24), scroll loads more, dedupe, cap.
fun main() {
    var checks = 0; var failures = 0
    fun check(name: String, ok: Boolean) {
        checks++; if (!ok) { failures++; println("FAIL: $name") }
    }
    check("page size 50", GifPaginationLogic.PAGE_SIZE == 50)
    check("next offset", GifPaginationLogic.nextOffset(0, 50) == 50 &&
        GifPaginationLogic.nextOffset(50, 50) == 100)
    check("has more mid", GifPaginationLogic.hasMore(0, 50, 500, 50))
    check("no more at total", !GifPaginationLogic.hasMore(50, 10, 60, 60))
    check("no more empty page", !GifPaginationLogic.hasMore(0, 0, 500, 0))
    check("cap stops loading",
        !GifPaginationLogic.hasMore(150, 50, 5000, GifPaginationLogic.MAX_ITEMS))
    check("unknown total continues", GifPaginationLogic.hasMore(0, 50, 0, 50))
    val merged = GifPaginationLogic.appendUnique(
        listOf("a", "b"), listOf("b", "c", "c", "d")) { it }
    check("append dedupes", merged == listOf("a", "b", "c", "d"))
    val capped = GifPaginationLogic.appendUnique(
        (1..199).map { "g$it" }, (200..260).map { "g$it" }) { it }
    check("append capped", capped.size == GifPaginationLogic.MAX_ITEMS)

    val client = File("app/src/main/java/com/han/linka/GifClient.kt").readText()
    check("no fixed limit 24", !client.contains("limit=24"))
    check("limit + offset params", client.contains("GifPaginationLogic.PAGE_SIZE") &&
        client.contains("\"&offset=\""))
    check("pagination parsed", client.contains("total_count") &&
        client.contains("fun fetchPage"))
    val svc = File("app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    check("scroll triggers load more", svc.contains("remaining < dp(600)) loadMoreGifs()"))
    check("append in place", svc.contains("columns[best].addView(gifCell(item))"))
    check("version 2.25",
        File("app/build.gradle.kts").readText().contains("versionName = \"2.25\""))
    println("$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
