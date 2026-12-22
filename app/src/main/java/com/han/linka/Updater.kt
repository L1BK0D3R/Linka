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
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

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

    class UpdateException(message: String) : Exception(message)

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

    /**
     * Blocking download + verification. Returns the verified APK file in
     * cacheDir/updates. Throws UpdateException on any mismatch.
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
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        // Keep only the newest download.
        dir.listFiles()?.forEach { it.delete() }
        val safeName = File(release.assetName).name
            .takeIf { it.endsWith(".apk", ignoreCase = true) }
            ?: "Linka.apk"
        val out = File(dir, safeName)
        val conn = open(release.assetUrl, "application/octet-stream")
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw UpdateException(
                    "Download failed: GitHub returned HTTP $code. Please try again.")
            }
            val total = if (release.assetSize > 0) release.assetSize
                else conn.contentLengthLong
            val cap = if (total > 0) total else MAX_APK_BYTES
            var done = 0L
            conn.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var lastPct = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        done += n
                        if (done > cap) {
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
        } catch (e: Exception) {
            // Never leave a partial APK behind for the installer.
            out.delete()
            throw e
        } finally {
            conn.disconnect()
        }
        verify(context, out)
        return out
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

    /** Launch the system installer for a verified downloaded APK. */
    fun install(context: Context, apk: File) {
        val uri = Uri.Builder()
            .scheme("content")
            .authority("${context.packageName}.apkprovider")
            .appendPath(apk.name)
            .build()
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.grantUriPermission(
            "com.google.android.packageinstaller", uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION
        )
        context.startActivity(intent)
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
