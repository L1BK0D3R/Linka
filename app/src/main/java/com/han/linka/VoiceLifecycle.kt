package com.han.linka

import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Pure lifecycle helpers for OfflineVoice resource cleanup.
 * Kept Android/ONNX-free so the semantics are unit-testable on the JVM.
 */

/** Submit [task], returning false instead of throwing if the executor
 *  was already shut down (start/close race). */
fun tryExecute(executor: Executor, task: () -> Unit): Boolean = try {
    executor.execute(task)
    true
} catch (_: RejectedExecutionException) {
    false
}

/** Idempotent close: [action] runs at most once, even under races. */
class OnceCloser(private val action: () -> Unit) {
    private val done = AtomicBoolean(false)
    fun close(): Boolean {
        if (!done.compareAndSet(false, true)) return false
        action()
        return true
    }
}

/** Close every resource in reverse order; one failure never stops the rest. */
fun closeAllReverse(resources: List<AutoCloseable>) {
    for (resource in resources.asReversed()) {
        try {
            resource.close()
        } catch (_: Throwable) {
            // Cleanup must continue for the remaining resources.
        }
    }
}

/**
 * Lazily-created resource whose use and close are serialized on one lock.
 *
 * - [use] creates the resource on first call and holds the lock while
 *   [block] runs, so [close] can never close it mid-use.
 * - [close] waits for any in-flight creation/use, then closes exactly
 *   once. Closing before creation never invokes the factory.
 * - [use] after [close] fails fast instead of touching a closed resource.
 * - [reset] re-arms after close (only valid once no resource is held),
 *   allowing a fresh instance on the next [use].
 */
class LockedResource<T : AutoCloseable>(private val factory: () -> T) {
    private val lock = Any()
    private var ref: T? = null
    private var closed = false

    fun <R> use(block: (T) -> R): R = synchronized(lock) {
        check(!closed) { "resource already closed" }
        val resource = ref ?: factory().also { ref = it }
        block(resource)
    }

    /** Create the resource now (e.g. preload) without using it. */
    fun preload() = use { }

    fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            val resource = ref
            ref = null
            resource?.close()
        }
    }

    fun reset() {
        synchronized(lock) {
            check(ref == null) { "cannot reset while resource is held" }
            closed = false
        }
    }
}
