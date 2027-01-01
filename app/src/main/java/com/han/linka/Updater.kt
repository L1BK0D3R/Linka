package com.han.linka

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * In-app update from public GitHub Releases (L1BK0D3R/Linka) —
 * no authentication. Downloaded APK is verified before install:
 * package, newer versionCode, identical signing certificate.
 */
object Updater {
    private const val REPO = "L1BK0D3R/Linka"
    // Static GitHub Release asset — no GitHub REST API or API rate limit.
    private const val MANIFEST_URL =
        "https://github.com/$REPO/releases/latest/download/update.json"
    private const val RELEASE_DOWNLOAD_PREFIX =
        "https://github.com/$REPO/releases/download/"
    private const val MAX_APK_BYTES = 256L * 1024 * 1024

    data class Release(
        val tag: String,
        val name: String,
        val notes: String,
        val assetUrl: String,
        val assetName: String,
        val assetSize: Long,
        /** versionCode implied by the tag, or -1 when unknown. */
        val candidateCode: Long,
        val newerThanInstalled: Boolean
    ) {
        val displayVersion: String
            get() = if (candidateCode > 100) "build ${candidateCode - 100}"
                    else tag.removePrefix("v")
    }

    open class UpdateException(message: String) : Exception(message)

    fun installedDisplay(context: Context): String {
        val (name, code) = installedVersion(context)
        return if (code > 100) "Version $name (build ${code - 100})"
               else "Version $name"
    }

    fun installedVersion(context: Context): Pair<String, Long> {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode
            else @Suppress("DEPRECATION") info.versionCode.toLong()
        return (info.versionName ?: "?") to code
    }

    /** Blocking network call — run on a background thread. */
    fun checkLatest(context: Context): Release {
        val conn = open(MANIFEST_URL, "application/json")
        val code = conn.responseCode
        if (code == 404) {
            conn.disconnect()
            throw UpdateException("No update manifest found yet. Please try again later.")
        }
        if (code !in 200..299) {
            conn.disconnect()
            throw UpdateException("Update manifest unavailable (HTTP $code). Please try again.")
        }
        val json = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()

        val root = JSONObject(json)
        val tag = root.optString("tag").trim()
        if (!Regex("""^v1\.1\.\d+$""").matches(tag)) {
            throw UpdateException("Update manifest has an invalid version tag")
        }
        val assetName = root.optString("asset_name", "Linka.apk")
        if (assetName != "Linka.apk") {
            throw UpdateException("Update manifest has an invalid APK name")
        }
        val assetUrl = root.optString("asset_url").trim()
        val expectedPrefix = "$RELEASE_DOWNLOAD_PREFIX$tag/"
        if (!assetUrl.startsWith(expectedPrefix) || assetUrl.substringAfterLast('/') != assetName) {
            throw UpdateException("Update manifest has an invalid APK URL")
        }

        val (installedName, installedCode) = installedVersion(context)
        val tagCode = candidateCode(tag)
        val candidate = root.optLong("version_code", tagCode)
        if (candidate <= 100 || candidate != tagCode) {
            throw UpdateException("Update manifest has an invalid version code")
        }
        val newer = candidate > installedCode
        val label = "build " + (candidate - 100)
        val notes = cleanNotes(root.optString("notes"))
            .ifBlank { "Bug fixes and improvements in $label." }

        return Release(
            tag = tag,
            name = root.optString("name", tag),
            notes = notes,
            assetUrl = assetUrl,
            assetName = assetName,
            assetSize = root.optLong("asset_size"),
            candidateCode = candidate,
            newerThanInstalled = newer
        )
    }

    /** Normalise release notes for the update dialog. */
    private fun cleanNotes(raw: String): String {
        var text = raw.trim()
        if (text.equals("null", ignoreCase = true)) return ""
        text = text.replace(
            Regex("""^(feat|fix|chore|refactor|perf|docs|style|test)(\([^)]*\))?!?:\s*"""),
            "")
        text = text.replace(Regex("""^v\d+\.\d+(\.\d+)?\s+"""), "")
        return text.trim().replaceFirstChar { it.uppercase() }
    }

    /** v1.1.<run> -> run + 100 (matches build.gradle.kts versionCode). */
    private fun candidateCode(tag: String): Long {
        val m = Regex("""^v1\.1\.(\d+)$""").matchEntire(tag.trim())
            ?: return -1
        return (m.groupValues[1].toLongOrNull() ?: return -1) + 100
    }

    private fun compareSemver(a: String, b: String): Int {
        val pa = a.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val pb = b.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val d = (pa.getOrElse(i) { 0 }) - (pb.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    /** Thrown when the user pauses; partial data is kept for resume. */
    class DownloadPausedException : UpdateException("Download paused")

    @Volatile
    private var pauseRequested = false

    /** Ask the running download to stop and keep its progress. */
    fun pauseDownload() {
        pauseRequested = true
    }

    private fun partialDir(context: Context): File =
        File(context.cacheDir, "update-partial").apply { mkdirs() }

    private fun partialFile(context: Context): File =
        File(partialDir(context), "Linka.apk.part")

    private fun partialMeta(context: Context): File =
        File(partialDir(context), "download.meta")

    /**
     * Percent already downloaded for [release] from a previous
     * paused/failed attempt, or 0. Lets the UI start at the resume
     * point instead of 0%.
     */
    fun partialPercent(context: Context, release: Release): Int {
        if (release.assetSize <= 0) return 0
        val state = loadState(context) ?: return 0
        if (!state.matches(release.tag, release.assetUrl,
                release.assetSize)) return 0
        if (partialFile(context).length() != release.assetSize) return 0
        return state.percent()
    }

    private fun loadState(context: Context): UpdateDownloadLogic.State? =
        try {
            UpdateDownloadLogic.State.decode(
                partialMeta(context).takeIf { it.isFile }
                    ?.readText())
        } catch (e: Exception) {
            null
        }

    private val metaLock = Any()

    /** Persist resume state (tmp file + rename, never half-written). */
    private fun saveState(
        context: Context, state: UpdateDownloadLogic.State
    ) {
        synchronized(metaLock) {
            try {
                val meta = partialMeta(context)
                val tmp = File(meta.parentFile, "download.meta.tmp")
                tmp.writeText(state.encode())
                if (!tmp.renameTo(meta)) {
                    meta.writeText(state.encode())
                    tmp.delete()
                }
            } catch (e: Exception) {
                // Resume is best-effort; the download itself goes on.
            }
        }
    }

    private fun clearPartial(context: Context) {
        partialFile(context).delete()
        partialMeta(context).delete()
        File(partialDir(context), "download.meta.tmp").delete()
    }

    /**
     * Blocking download + verification. Returns the verified APK file in
     * cacheDir/updates. Throws UpdateException on any mismatch.
     *
     * Multi-thread + resume (v2.31): the APK is fetched in parallel
     * Range chunks (GitHub release assets answer 206 Partial Content)
     * into a preallocated partial file; per-chunk progress is saved
     * as it goes, so pause / network failure / app restart resumes
     * instead of restarting. If the server ignores Range (answers
     * 200 to a Range request) it falls back to the old single
     * stream. Verification (size, package, newer versionCode,
     * signing certificate) is unchanged and always runs on the
     * finished file before it can be installed.
     */
    fun download(
        context: Context, release: Release,
        onProgress: (Int) -> Unit
    ): File {
        // The asset name/size come from the release JSON: never let a
        // crafted name escape the updates dir, and never stream an
        // unbounded body into cache (a wrong/compromised asset could
        // fill the phone). Linka's APK is tens of MB; 256 MB is ample.
        if (release.assetSize > MAX_APK_BYTES) {
            throw UpdateException(
                "Update asset is unexpectedly large " +
                    "(${release.assetSize / (1024 * 1024)} MB) — refusing")
        }
        pauseRequested = false
        val safeName = File(release.assetName).name
            .takeIf { it.endsWith(".apk", ignoreCase = true) }
            ?: "Linka.apk"

        // Probe with a 1-byte Range request: learns the true total
        // and whether Range is honoured at all. If the server
        // answers 200 it ignored Range — that very response body is
        // the whole file, so stream it single-threaded instead of
        // wasting it.
        val probe = open(release.assetUrl, "application/octet-stream")
        probe.setRequestProperty("Range",
            UpdateDownloadLogic.rangeHeader(0, 0))
        val probeCode = try {
            probe.responseCode
        } catch (e: Exception) {
            probe.disconnect()
            throw UpdateException(
                "Download failed. Check your connection, then retry " +
                    "— progress is kept and will resume.")
        }
        var total = release.assetSize
        when (probeCode) {
            206 -> {
                val range = UpdateDownloadLogic.parseContentRange(
                    probe.getHeaderField("Content-Range"))
                probe.disconnect()
                if (range != null && range.third > 0) {
                    if (total > 0 && range.third != total) {
                        throw UpdateException(
                            "Update size changed on the server — " +
                                "try again")
                    }
                    total = range.third
                }
                if (total <= 0 || total > MAX_APK_BYTES) {
                    throw UpdateException(
                        "Update asset has an unexpected size — refusing")
                }
                downloadParallel(context, release, total, onProgress)
            }
            in 200..299 -> {
                // Range ignored: single-stream fallback.
                try {
                    downloadSingle(context, probe, total, onProgress)
                } finally {
                    probe.disconnect()
                }
                total = partialFile(context).length()
            }
            else -> {
                probe.disconnect()
                throw UpdateException(
                    "Download failed: GitHub returned HTTP " +
                        "$probeCode. Please try again.")
            }
        }

        // Finished: move the partial into the installer dir. Only
        // now replace any older download — a partial file is never
        // visible to the installer provider.
        val part = partialFile(context)
        if (part.length() != total || total <= 0) {
            throw UpdateException(
                "Download incomplete (${part.length()} of $total " +
                    "bytes) — try again, it will resume")
        }
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, safeName)
        if (!part.renameTo(out)) {
            part.copyTo(out, overwrite = true)
            part.delete()
        }
        partialMeta(context).delete()
        onProgress(100)
        verify(context, out)
        return out
    }

    /**
     * Parallel Range download into the partial file, resuming from
     * saved per-chunk progress when it still matches this release.
     * On pause/failure the partial + meta stay on disk for resume.
     */
    private fun downloadParallel(
        context: Context, release: Release, total: Long,
        onProgress: (Int) -> Unit
    ) {
        val part = partialFile(context)
        var state = loadState(context)
        if (state == null ||
            !state.matches(release.tag, release.assetUrl, total) ||
            part.length() != total) {
            // Fresh start: preallocate so workers can write chunks
            // at their offsets in any order.
            clearPartial(context)
            RandomAccessFile(part, "rw").use { it.setLength(total) }
            state = UpdateDownloadLogic.State.fresh(
                release.tag, release.assetUrl, total)
            saveState(context, state)
        }
        val chunks = state.chunks
        onProgress(state.percent())
        if (state.isComplete()) return

        val nextChunk = AtomicInteger(0)
        val failure = AtomicReference<Exception?>(null)
        val progressLock = Any()
        var lastPct = state.percent()

        fun reportProgress() {
            synchronized(progressLock) {
                val pct = state.percent()
                if (pct != lastPct) {
                    lastPct = pct
                    onProgress(pct)
                }
            }
        }

        val pool = Executors.newFixedThreadPool(
            UpdateDownloadLogic.THREADS)
        try {
            val workers = (0 until UpdateDownloadLogic.THREADS).map {
                pool.submit {
                    while (failure.get() == null && !pauseRequested) {
                        val index = nextChunk.getAndIncrement()
                        if (index >= chunks.size) break
                        val chunk = chunks[index]
                        if (state.done[index] >= chunk.length) continue
                        try {
                            downloadChunk(context, release, state,
                                chunk, ::reportProgress)
                        } catch (e: Exception) {
                            failure.compareAndSet(null, e)
                            break
                        }
                    }
                }
            }
            workers.forEach { it.get() }
        } finally {
            pool.shutdownNow()
        }
        // Always persist where we got to — pause, failure or done.
        saveState(context, state)
        if (pauseRequested && !state.isComplete()) {
            throw DownloadPausedException()
        }
        failure.get()?.let { e ->
            if (e is DownloadPausedException) throw e
            throw UpdateException(
                "Download interrupted at ${state.percent()}%. " +
                    "Retry — it will resume where it stopped.")
        }
        if (!state.isComplete()) {
            throw UpdateException(
                "Download incomplete at ${state.percent()}%. " +
                    "Retry — it will resume where it stopped.")
        }
    }

    /** One chunk, with retries; writes at its file offset. */
    private fun downloadChunk(
        context: Context, release: Release,
        state: UpdateDownloadLogic.State,
        chunk: UpdateDownloadLogic.Chunk,
        reportProgress: () -> Unit
    ) {
        var attempt = 0
        while (true) {
            if (pauseRequested) throw DownloadPausedException()
            attempt++
            try {
                val from = chunk.start + state.done[chunk.index]
                if (from > chunk.end) return
                val conn = open(release.assetUrl,
                    "application/octet-stream")
                conn.setRequestProperty("Range",
                    UpdateDownloadLogic.rangeHeader(from, chunk.end))
                try {
                    val code = conn.responseCode
                    if (code == 416) {
                        // Range not satisfiable: only OK if the
                        // chunk is already fully on disk.
                        if (state.done[chunk.index] >= chunk.length) {
                            return
                        }
                        throw UpdateException(
                            "Server rejected the download range")
                    }
                    if (code != 206) {
                        throw UpdateException(
                            "Download failed: GitHub returned " +
                                "HTTP $code")
                    }
                    val range = UpdateDownloadLogic
                        .parseContentRange(
                            conn.getHeaderField("Content-Range"))
                    if (range == null || range.first != from ||
                        (range.third > 0 &&
                            range.third != state.total)) {
                        throw UpdateException(
                            "Server sent the wrong part of the file")
                    }
                    RandomAccessFile(partialFile(context), "rw")
                        .use { raf ->
                            raf.seek(from)
                            conn.inputStream.use { input ->
                                val buf = ByteArray(64 * 1024)
                                var sinceSave = 0L
                                while (true) {
                                    if (pauseRequested) {
                                        throw DownloadPausedException()
                                    }
                                    val remaining = chunk.end + 1 -
                                        (chunk.start +
                                            state.done[chunk.index])
                                    if (remaining <= 0) break
                                    val n = input.read(buf, 0,
                                        minOf(buf.size.toLong(),
                                            remaining).toInt())
                                    if (n < 0) break
                                    raf.write(buf, 0, n)
                                    synchronized(state) {
                                        state.done[chunk.index] += n
                                    }
                                    sinceSave += n
                                    if (sinceSave >= 512 * 1024) {
                                        sinceSave = 0
                                        saveState(context, state)
                                    }
                                    reportProgress()
                                }
                            }
                        }
                } finally {
                    conn.disconnect()
                }
                if (state.done[chunk.index] >= chunk.length) {
                    saveState(context, state)
                    reportProgress()
                    return
                }
                // Short read: treat as a failed attempt and retry
                // the rest of the chunk from where it stopped.
                throw UpdateException("Connection dropped mid-download")
            } catch (e: DownloadPausedException) {
                saveState(context, state)
                throw e
            } catch (e: Exception) {
                saveState(context, state)
                if (attempt >= 3) throw e
                Thread.sleep(1000L * attempt)
            }
        }
    }

    /**
     * Single-stream fallback for servers that ignore Range. No
     * resume is possible then, but pause still stops cleanly and
     * size caps are enforced exactly as before.
     */
    private fun downloadSingle(
        context: Context, conn: HttpURLConnection,
        expectedTotal: Long, onProgress: (Int) -> Unit
    ) {
        val total = if (expectedTotal > 0) expectedTotal
            else conn.contentLengthLong
        if (total > MAX_APK_BYTES) {
            throw UpdateException(
                "Update asset is unexpectedly large — refusing")
        }
        val cap = if (total > 0) total else MAX_APK_BYTES
        val part = partialFile(context)
        clearPartial(context)
        var done = 0L
        var lastPct = -1
        conn.inputStream.use { input ->
            part.outputStream().use { output ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    if (pauseRequested) {
                        throw DownloadPausedException()
                    }
                    val n = input.read(buf)
                    if (n < 0) break
                    done += n
                    if (done > cap) {
                        clearPartial(context)
                        throw UpdateException(
                            "Download exceeded the expected size — " +
                                "aborted")
                    }
                    output.write(buf, 0, n)
                    if (total > 0) {
                        val pct = (done * 100 / total).toInt()
                            .coerceIn(0, 100)
                        if (pct != lastPct) {
                            lastPct = pct
                            onProgress(pct)
                        }
                    }
                }
            }
        }
        if (total > 0 && done != total) {
            throw UpdateException(
                "Download incomplete ($done of $total bytes) — " +
                    "try again")
        }
    }

    private fun verify(context: Context, apk: File) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28)
            PackageManager.GET_SIGNING_CERTIFICATES else 0
        @Suppress("DEPRECATION")
        val archive: PackageInfo = pm.getPackageArchiveInfo(apk.absolutePath, flags)
            ?: run {
                apk.delete()
                throw UpdateException("Downloaded file is not a valid APK")
            }
        if (archive.packageName != context.packageName) {
            apk.delete()
            throw UpdateException(
                "APK package ${archive.packageName} does not match this app"
            )
        }
        val (_, installedCode) = installedVersion(context)
        val archiveCode = if (Build.VERSION.SDK_INT >= 28)
            archive.longVersionCode
            else @Suppress("DEPRECATION") archive.versionCode.toLong()
        if (archiveCode <= installedCode) {
            apk.delete()
            throw UpdateException(
                "Downloaded APK (versionCode $archiveCode) is not newer " +
                    "than installed ($installedCode)"
            )
        }
        if (Build.VERSION.SDK_INT >= 28) {
            val installed = pm.getPackageInfo(
                context.packageName, PackageManager.GET_SIGNING_CERTIFICATES
            )
            val a = certDigests(archive)
            val b = certDigests(installed)
            if (a.isEmpty() || a != b) {
                apk.delete()
                throw UpdateException(
                    "APK signing certificate does not match the installed " +
                        "app — refusing to install"
                )
            }
        }
    }

    private fun certDigests(info: PackageInfo): Set<String> {
        val certs = info.signingInfo?.apkContentsSigners ?: return emptySet()
        val md = MessageDigest.getInstance("SHA-256")
        return certs.map { sig ->
            md.reset()
            md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    fun canInstall(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    /** Open system screen to allow installs from this app. */
    fun requestInstallPermission(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /** Installer intent for a verified downloaded APK (also used
     *  as the update notification's Install action, v2.53). */
    fun installIntent(context: Context, apk: File): Intent {
        val uri = Uri.Builder()
            .scheme("content")
            .authority("${context.packageName}.apkprovider")
            .appendPath(apk.name)
            .build()
        context.grantUriPermission(
            "com.google.android.packageinstaller", uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /** Launch the system installer for a verified downloaded APK. */
    fun install(context: Context, apk: File) {
        context.startActivity(installIntent(context, apk))
    }

    private fun open(url: String, accept: String): HttpURLConnection {
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", accept)
            setRequestProperty("User-Agent", "Linka-Keyboard-Updater")
            setRequestProperty("Cache-Control", "no-cache")
        }
    }
}

/**
 * Serves the downloaded APK from cacheDir/updates to the system installer.
 * Framework-only replacement for AndroidX FileProvider.
 */
class ApkProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    private fun fileFor(uri: Uri): File {
        val ctx = context ?: throw SecurityException("No context")
        val name = uri.lastPathSegment ?: throw SecurityException("No file")
        // Basename only — no path traversal out of the updates dir.
        val safe = File(name).name
        val file = File(File(ctx.cacheDir, "updates"), safe)
        if (!file.isFile) throw SecurityException("File not found")
        return file
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(fileFor(uri), ParcelFileDescriptor.MODE_READ_ONLY)

    override fun getType(uri: Uri): String =
        "application/vnd.android.package-archive"

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?
    ): Cursor {
        val file = fileFor(uri)
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(cols)
        cursor.addRow(cols.map { col ->
            when (col) {
                OpenableColumns.DISPLAY_NAME -> file.name
                OpenableColumns.SIZE -> file.length()
                else -> null
            }
        })
        return cursor
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(
        uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?
    ): Int = 0
}
