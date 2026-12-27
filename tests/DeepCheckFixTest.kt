import java.io.File
import kotlin.math.pow

// v2.20 deep-check items 3/4/7: clipboard capture off main thread,
// arm64-only native libs, light-theme default accent contrast.
fun main() {
    var checks = 0; var failures = 0
    fun check(name: String, ok: Boolean) {
        checks++; if (!ok) { failures++; println("FAIL: $name") }
    }
    val svc = File(
        "app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    val gradle = File("app/build.gradle.kts").readText()
    val prefs = File(
        "app/src/main/java/com/han/linka/Prefs.kt").readText()

    // 3: background capture
    check("clipboard executor exists",
        svc.contains("newSingleThreadExecutor") &&
            svc.contains("\"linka-clipboard\""))
    check("capture queued on executor",
        svc.contains("clipboardExecutor.execute"))
    check("queue coalesces with listener upgrade",
        svc.contains("captureQueuedFromListener = true"))
    check("queue lock separate from capture lock",
        svc.contains("captureQueueLock") &&
            svc.contains("synchronized(captureQueueLock)"))
    check("executor shut down on destroy",
        svc.contains("clipboardExecutor.shutdownNow()"))
    check("panel/saved capture immediate",
        svc.split("captureClipboard(immediate = true)").size - 1 == 2)
    check("suggestions update thread-safe",
        svc.contains("Looper.myLooper() != Looper.getMainLooper()"))
    check("shared chip state volatile",
        svc.contains("@Volatile private var quickPasteImageUri") &&
            svc.contains("@Volatile private var consumedPasteImageUri"))

    // 4: arm64 only
    check("abiFilters arm64 only",
        gradle.contains("abiFilters += listOf(\"arm64-v8a\")") &&
            !gradle.contains("listOf(\"arm64-v8a\", \"x86_64\")"))
    check("no x86_64 libc++ copy",
        !gradle.contains("x86_64-linux-android/libc++_shared.so"))

    // 7: light accent contrast (WCAG relative luminance)
    fun lum(c: Int): Double {
        fun f(v: Int): Double {
            val x = v / 255.0
            return if (x <= 0.03928) x / 12.92
            else ((x + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * f((c shr 16) and 0xFF) +
            0.7152 * f((c shr 8) and 0xFF) +
            0.0722 * f(c and 0xFF)
    }
    fun contrast(a: Int, b: Int): Double {
        val (hi, lo) = if (lum(a) > lum(b)) lum(a) to lum(b)
        else lum(b) to lum(a)
        return (hi + 0.05) / (lo + 0.05)
    }
    val lightAccent = 0xFF3B5BDB.toInt()
    check("light accent constant wired",
        prefs.contains("LIGHT_DEFAULT_ACCENT: Int = 0xFF3B5BDB") &&
            prefs.contains("accent = lightAccent"))
    check("light accent >=4.5 on white keys",
        contrast(lightAccent, 0xFFFFFFFF.toInt()) >= 4.5)
    check("light accent >=4 on light background",
        contrast(lightAccent, 0xFFDDE2E9.toInt()) >= 4.0)
    check("white on light accent >=4.5",
        contrast(0xFFFFFFFF.toInt(), lightAccent) >= 4.5)
    check("old default was washed out (regression guard)",
        contrast(0xFF91ABFF.toInt(), 0xFFDDE2E9.toInt()) < 2.0)

    check("version 2.20",
        gradle.contains("versionName = \"2.20\""))
    println("$checks checks, $failures failures")
    if (failures > 0) kotlin.system.exitProcess(1)
}
