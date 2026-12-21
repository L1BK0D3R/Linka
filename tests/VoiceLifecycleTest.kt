package com.han.linka
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

// Real lifecycle semantics (VoiceLifecycle.kt) + wiring checks.
fun main() {
    var n = 0
    fun check(c: Boolean, m: String) { n++; if (!c) error("FAIL: $m") }

    class Fake : AutoCloseable {
        val closes = AtomicInteger(0)
        override fun close() { closes.incrementAndGet() }
    }

    // LockedResource: close before create never invokes factory (no-speech
    // path where preload never ran / Gemini path).
    var made = 0
    val r1 = LockedResource { made++; Fake() }
    r1.close(); r1.close()
    check(made == 0, "close before create does not create")

    // Use after close fails fast; reset re-arms with a fresh instance.
    check(runCatching { r1.use { } }.isFailure, "use after close fails")
    r1.reset()
    val first = r1.use { it }
    check(made == 1 && r1.use { it } === first, "lazy create once, reused")
    r1.close(); r1.close()
    check(first.closes.get() == 1, "close exactly once")
    r1.reset()
    val second = r1.use { it }
    check(second !== first && made == 2, "reset creates fresh instance")
    r1.close()

    // Exception during use still allows deterministic close (decode error).
    val r2 = LockedResource { Fake() }
    var held: Fake? = null
    runCatching { r2.use { held = it; error("decode boom") } }
    r2.close()
    check(held!!.closes.get() == 1, "close after use-exception")

    // Close waits for in-flight use (preview decode vs worker finish):
    // resource must not be closed while block is running.
    val r3 = LockedResource { Fake() }
    val inUse = CountDownLatch(1); val releaseUse = CountDownLatch(1)
    val user = Thread {
        r3.use { inUse.countDown(); releaseUse.await(5, TimeUnit.SECONDS) }
    }
    user.start(); check(inUse.await(5, TimeUnit.SECONDS), "use started")
    val closer = Thread { r3.close() }; closer.start()
    closer.join(300)
    check(closer.isAlive, "close blocks during in-flight use")
    releaseUse.countDown(); user.join(5000); closer.join(5000)
    check(!closer.isAlive, "close completes after use")

    // tryExecute: shutdown executor -> false, no RejectedExecutionException.
    val exec = Executors.newSingleThreadExecutor()
    check(tryExecute(exec) { }, "tryExecute on live executor")
    exec.shutdownNow()
    check(!tryExecute(exec) { }, "tryExecute after shutdown returns false")

    // OnceCloser + closeAllReverse order/exception isolation (audio effects).
    val order = mutableListOf<Int>()
    closeAllReverse(listOf(
        AutoCloseable { order += 1 },
        AutoCloseable { order += 2; error("release boom") },
        AutoCloseable { order += 3 },
    ))
    check(order == listOf(3, 2, 1), "closeAllReverse reverse + continues")
    var once = 0; val oc = OnceCloser { once++ }
    check(oc.close() && !oc.close() && once == 1, "OnceCloser once")

    // Wiring: OfflineVoice actually uses these on every path.
    val voice = File("app/src/main/java/com/han/linka/OfflineVoice.kt").readText()
    val svc = File("app/src/main/java/com/han/linka/LinkaKeyboardService.kt").readText()
    check(voice.contains("worker.shutdownNow()"), "worker shutdown")
    check(voice.contains("previewWorker.shutdownNow()"), "preview shutdown")
    check(voice.contains("closed.compareAndSet(false, true)"), "close idempotent")
    check(voice.contains("runCatching { model.close() }"), "model closed in finally")
    check(!voice.contains("model.value.close()"), "no bypassable manual model close")
    check(voice.contains("closeAllReverse(effects)"), "audio effects released")
    check(voice.split("it.release()").size == 4, "AGC+NS+AEC release wrappers")
    check(voice.split("tryExecute(").size >= 4, "all executor submits guarded")
    check(!voice.contains("environment.close"), "shared ONNX env not closed")
    check(svc.contains("offlineVoice?.close(); offlineVoice = null\n        tts"), "onDestroy closes voice")
    check(svc.split("offlineVoice?.close()").size >= 4, "terminal + replace + destroy close paths")
    println("VoiceLifecycleTest $n/$n PASS")
}
