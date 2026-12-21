package com.han.linka
import java.io.File
// Wiring test (run from repo root): voice executors must be shut down.
fun main() {
    var n = 0
    fun check(c: Boolean, m: String) { n++; if (!c) error("FAIL: $m") }
    val voice = File("app/src/main/java/com/han/linka/OfflineVoice.kt").readText()
    val svc = File("app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    check(voice.contains("worker.shutdownNow()"), "worker shutdown")
    check(voice.contains("previewWorker.shutdownNow()"), "preview shutdown")
    check(voice.contains("if (closed) return"), "close idempotent / no restart")
    check(svc.contains("offlineVoice?.close(); offlineVoice = null\n        tts"), "onDestroy closes voice")
    check(svc.split("offlineVoice?.close()").size >= 4, "terminal + replace + destroy close paths")
    println("VoiceLifecycleTest $n/$n PASS")
}
