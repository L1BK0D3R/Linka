// v2.31: multi-thread (parallel Range) update download + resume.
import com.han.linka.UpdateDownloadLogic
import java.io.File

var checks = 0
var failures = 0
fun check(name: String, ok: Boolean) {
    checks++
    if (!ok) { failures++; println("FAIL: $name") }
}

fun main() {
    val mb = 1024L * 1024

    // Chunk plan: exact cover, no gaps/overlaps, last chunk short.
    val plan = UpdateDownloadLogic.plan(51 * mb + 123)
    check("plan chunk count", plan.size == 26)
    check("plan starts at 0", plan.first().start == 0L)
    check("plan ends at total-1", plan.last().end == 51 * mb + 122)
    check("plan contiguous",
        plan.zipWithNext().all { (a, b) -> b.start == a.end + 1 })
    check("plan lengths sum to total",
        plan.sumOf { it.length } == 51 * mb + 123)
    check("plan empty for 0", UpdateDownloadLogic.plan(0).isEmpty())
    check("plan single small",
        UpdateDownloadLogic.plan(10).let {
            it.size == 1 && it[0].length == 10L
        })
    check("threads is 4", UpdateDownloadLogic.THREADS == 4)

    // Range header + Content-Range parsing.
    check("range header",
        UpdateDownloadLogic.rangeHeader(10, 20) == "bytes=10-20")
    check("content-range parse",
        UpdateDownloadLogic.parseContentRange(
            "bytes 0-1023/50995729") ==
            Triple(0L, 1023L, 50995729L))
    check("content-range star total",
        UpdateDownloadLogic.parseContentRange("bytes 5-9/*") ==
            Triple(5L, 9L, -1L))
    check("content-range junk",
        UpdateDownloadLogic.parseContentRange("nonsense") == null &&
            UpdateDownloadLogic.parseContentRange(null) == null &&
            UpdateDownloadLogic.parseContentRange(
                "bytes 9-5/100") == null)

    // Resume state roundtrip.
    val total = 5 * mb
    val state = UpdateDownloadLogic.State.fresh(
        "v1.1.424", "https://example/Linka.apk", total)
    check("fresh chunks", state.done.size == 3)
    state.done[0] = 2 * mb
    state.done[1] = mb
    check("percent", state.percent() == 60)
    check("not complete", !state.isComplete())
    val decoded = UpdateDownloadLogic.State.decode(state.encode())
    check("decode roundtrip", decoded != null &&
        decoded.tag == "v1.1.424" && decoded.total == total &&
        decoded.done.contentEquals(state.done) &&
        decoded.percent() == 60)
    check("matches same release", decoded!!.matches(
        "v1.1.424", "https://example/Linka.apk", total))
    check("rejects other tag", !decoded.matches(
        "v1.1.425", "https://example/Linka.apk", total))
    check("rejects other size", !decoded.matches(
        "v1.1.424", "https://example/Linka.apk", total + 1))
    state.done[1] = 2 * mb
    state.done[2] = mb
    check("complete", state.isComplete() && state.percent() == 100)

    // Corrupt meta never resumes: junk, wrong chunk count, bad
    // numbers; over-claimed chunk bytes are clamped.
    check("decode junk", UpdateDownloadLogic.State.decode(
        "hello") == null)
    check("decode null",
        UpdateDownloadLogic.State.decode(null) == null)
    check("decode wrong chunk count",
        UpdateDownloadLogic.State.decode(
            state.encode().replace(
                Regex("done=.*"), "done=1,2")) == null)
    check("decode bad number",
        UpdateDownloadLogic.State.decode(
            state.encode().replace(
                Regex("done=.*"), "done=a,b,c")) == null)
    val clamped = UpdateDownloadLogic.State.decode(
        state.encode().replace(
            Regex("done=.*"), "done=999999999,0,0"))
    check("decode clamps over-claim", clamped != null &&
        clamped.done[0] == 2 * mb && clamped.percent() == 40)

    // Wiring: parallel workers, Range, pause, fallback, verify kept.
    val u = File(
        "app/src/main/java/com/han/linka/Updater.kt").readText()
    check("parallel pool wired",
        u.contains("newFixedThreadPool") &&
            u.contains("UpdateDownloadLogic.THREADS"))
    check("range requests wired",
        u.contains("rangeHeader") && u.contains("206"))
    check("resume meta wired",
        u.contains("download.meta") && u.contains("partialPercent"))
    check("pause wired", u.contains("pauseDownload") &&
        u.contains("DownloadPausedException"))
    check("single-stream fallback wired",
        u.contains("downloadSingle") && u.contains("Range ignored"))
    check("partial kept out of installer dir",
        u.contains("update-partial") &&
            u.contains("Linka.apk.part"))
    check("verify still runs", u.contains("verify(context, out)"))
    val s = File(
        "app/src/main/java/com/han/linka/SettingsActivity.kt")
        .readText()
    check("pause buttons in dialog + card",
        s.split("Pause download").size - 1 == 2)
    check("resume status wired",
        s.contains("Resuming") && s.contains("Paused at"))
    check("version 2.32",
        File("app/build.gradle.kts").readText()
            .contains("versionName = \"2.32\""))
    println("$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
