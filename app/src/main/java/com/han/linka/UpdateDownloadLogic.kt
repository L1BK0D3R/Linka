package com.han.linka

/**
 * Pure planning/state logic for the multi-thread, resumable update
 * download (v2.31). No Android or network code here so it can be
 * unit-tested on a plain JVM.
 *
 * The APK is split into fixed-size chunks. Several workers download
 * chunks in parallel with HTTP Range requests and write them into a
 * preallocated partial file at their offsets. Per-chunk progress is
 * persisted in a small meta file, so a pause, a network failure or
 * the app being killed can resume exactly where it stopped instead
 * of starting over.
 */
object UpdateDownloadLogic {

    /** Parallel Range connections. 4 is a good phone-friendly cap. */
    const val THREADS = 4

    /** 2 MB chunks: ~26 chunks for the current ~51 MB APK. */
    const val CHUNK_BYTES = 2L * 1024 * 1024

    data class Chunk(val index: Int, val start: Long, val end: Long) {
        /** Inclusive end, like an HTTP Range. */
        val length: Long get() = end - start + 1
    }

    fun plan(total: Long, chunkBytes: Long = CHUNK_BYTES): List<Chunk> {
        if (total <= 0 || chunkBytes <= 0) return emptyList()
        val out = ArrayList<Chunk>()
        var start = 0L
        var index = 0
        while (start < total) {
            val end = minOf(start + chunkBytes - 1, total - 1)
            out.add(Chunk(index++, start, end))
            start = end + 1
        }
        return out
    }

    fun rangeHeader(start: Long, end: Long): String = "bytes=$start-$end"

    /** Parse "bytes 0-1023/50995729" (total may be "*"). */
    fun parseContentRange(header: String?): Triple<Long, Long, Long>? {
        if (header.isNullOrBlank()) return null
        val m = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""")
            .matchEntire(header.trim()) ?: return null
        val start = m.groupValues[1].toLongOrNull() ?: return null
        val end = m.groupValues[2].toLongOrNull() ?: return null
        val total = if (m.groupValues[3] == "*") -1L
            else m.groupValues[3].toLongOrNull() ?: return null
        if (end < start) return null
        return Triple(start, end, total)
    }

    /**
     * Persisted resume state. [done] holds downloaded bytes per
     * chunk index (0..chunk length). A state is only reused when
     * tag, URL, total size and chunk size all still match the
     * release being downloaded — anything else starts fresh.
     */
    class State(
        val tag: String,
        val url: String,
        val total: Long,
        val chunkBytes: Long,
        val done: LongArray
    ) {
        val chunks: List<Chunk> get() = plan(total, chunkBytes)

        fun downloaded(): Long = done.sum()

        fun percent(): Int =
            if (total <= 0) 0
            else (downloaded() * 100 / total).toInt().coerceIn(0, 100)

        fun isComplete(): Boolean {
            val plan = chunks
            if (done.size != plan.size) return false
            return plan.all { done[it.index] >= it.length }
        }

        fun matches(tag: String, url: String, total: Long): Boolean =
            this.tag == tag && this.url == url && this.total == total &&
                chunkBytes == CHUNK_BYTES &&
                done.size == plan(total, chunkBytes).size

        fun encode(): String = buildString {
            append("v1\n")
            append("tag=").append(tag).append('\n')
            append("url=").append(url).append('\n')
            append("total=").append(total).append('\n')
            append("chunk=").append(chunkBytes).append('\n')
            append("done=").append(done.joinToString(",")).append('\n')
        }

        companion object {
            fun fresh(tag: String, url: String, total: Long): State =
                State(tag, url, total, CHUNK_BYTES,
                    LongArray(plan(total).size))

            /** Null on any junk/corruption — caller starts fresh. */
            fun decode(text: String?): State? {
                if (text.isNullOrBlank()) return null
                val lines = text.trim().lines()
                if (lines.firstOrNull() != "v1") return null
                val fields = HashMap<String, String>()
                for (line in lines.drop(1)) {
                    val eq = line.indexOf('=')
                    if (eq <= 0) return null
                    fields[line.substring(0, eq)] =
                        line.substring(eq + 1)
                }
                val tag = fields["tag"]?.takeIf { it.isNotBlank() }
                    ?: return null
                val url = fields["url"]?.takeIf { it.isNotBlank() }
                    ?: return null
                val total = fields["total"]?.toLongOrNull()
                    ?.takeIf { it > 0 } ?: return null
                val chunk = fields["chunk"]?.toLongOrNull()
                    ?.takeIf { it > 0 } ?: return null
                val doneText = fields["done"] ?: return null
                val plan = plan(total, chunk)
                if (plan.isEmpty()) return null
                val parts = if (doneText.isEmpty()) emptyList()
                    else doneText.split(",")
                if (parts.size != plan.size) return null
                val done = LongArray(plan.size)
                for (i in parts.indices) {
                    val v = parts[i].toLongOrNull() ?: return null
                    // Clamp: a corrupt value must never claim more
                    // bytes than the chunk actually holds.
                    done[i] = v.coerceIn(0, plan[i].length)
                }
                return State(tag, url, total, chunk, done)
            }
        }
    }
}
