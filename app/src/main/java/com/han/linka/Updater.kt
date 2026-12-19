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
 * In-app update from GitHub Releases (L1BK0D3R/Linka).
 *
 * The repo is PRIVATE, so GitHub's API returns 404 to unauthenticated
 * requests and release assets cannot be downloaded without auth. Two ways
 * this works:
 *  1. Han pastes a fine-grained GitHub token (Contents: read-only, this
 *     repo only) into Settings -> App update. It is stored only in private
 *     SharedPreferences, like the Gemini key. No token is ever embedded.
 *  2. The repo is made public — then no token is needed.
 *
 * Version comparison: the workflow tags releases "v1.1.<run_number>" and
 * the APK versionCode is run_number + 100, so a tag v1.1.21 means
 * versionCode 121. If the tag scheme ever changes to a real semver
 * (v1.18), that is compared against versionName instead. The downloaded
 * APK is verified before install: package name, versionCode newer than
 * installed, and signing certificate identical to the installed app.
 */
object Updater {
    private const val REPO = "L1BK0D3R/Linka"
    private const val LATEST_URL =
        "https://api.github.com/repos/$REPO/releases/latest"
    private const val MAX_APK_BYTES = 256L * 1024 * 1024

    data class Release(
        val tag: String,
        val name: String,
        val notes: String,
        val assetApiUrl: String,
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
    fun checkLatest(context: Context, token: String): Release {
        val conn = open(LATEST_URL, token, "application/vnd.github+json")
        val code = conn.responseCode
        if (code == 404 || code == 401 || code == 403) {
            conn.disconnect()
            throw UpdateException(
                if (token.isBlank())
                    "GitHub returned $code. The repo is private, so update " +
                        "check needs a GitHub token below (Contents " +
                        "read-only), or make the repo public."
                else
                    "GitHub returned $code. The token may be expired or " +
                        "missing Contents read permission for this repo."
            )
        }
        if (code !in 200..299) {
            conn.disconnect()
            throw UpdateException("GitHub returned HTTP $code")
        }
        val json = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        val root = JSONObject(json)
        val tag = root.optString("tag_name")
        val assets = root.optJSONArray("assets")
            ?: throw UpdateException("Latest release has no assets")
        var asset: JSONObject? = null
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            if (a.optString("name").endsWith(".apk", ignoreCase = true)) {
                asset = a
                break
            }
        }
        val apk = asset ?: throw UpdateException("Latest release has no APK asset")
        val (installedName, installedCode) = installedVersion(context)
        val candidate = candidateCode(tag)
        val newer = when {
            candidate > 0 -> candidate > installedCode
            else -> compareSemver(tag.removePrefix("v"), installedName) > 0
        }
        // The CI workflow publishes releases with no body, so "What's
        // new" was empty. Fall back to the tagged commit's message,
        // then to a generic line — notes are never blank.
        var notes = cleanNotes(
            if (root.isNull("body")) "" else root.optString("body"))
        if (notes.isBlank()) {
            notes = cleanNotes(commitMessageForTag(
                tag, root.optString("target_commitish"), token))
        }
        if (notes.isBlank()) {
            val label = if (candidate > 100) "build ${candidate - 100}"
                else tag.removePrefix("v")
            notes = "Bug fixes and improvements in $label."
        }
        return Release(
            tag = tag,
            name = root.optString("name", tag),
            notes = notes,
            assetApiUrl = apk.optString("url"),
            assetName = apk.optString("name", "Linka.apk"),
            assetSize = apk.optLong("size"),
            candidateCode = candidate,
            newerThanInstalled = newer
        )
    }

    /** Normalise release notes / commit message for the dialog:
     *  drop JSON "null", strip a conventional-commit prefix and the
     *  version tag, keep the human-readable summary. */
    private fun cleanNotes(raw: String): String {
        var text = raw.trim()
        if (text.equals("null", ignoreCase = true)) return ""
        // First paragraph only for commit messages (subject + body
        // details are too long for the dialog); release bodies keep
        // their lines for the dialog's own trimming.
        text = text.replace(
            Regex("""^(feat|fix|chore|refactor|perf|docs|style|test)(\([^)]*\))?!?:\s*"""),
            "")
        text = text.replace(Regex("""^v\d+\.\d+(\.\d+)?\s+"""), "")
        return text.trim().replaceFirstChar { it.uppercase() }
    }

    /** Commit message the release tag points at, or "" on any
     *  failure (notes then fall back to a generic line). */
    private fun commitMessageForTag(
        tag: String, targetCommitish: String, token: String
    ): String {
        return try {
            var sha = targetCommitish.trim()
                .takeIf { it.matches(Regex("[0-9a-fA-F]{40}")) } ?: ""
            if (sha.isBlank() && tag.isNotBlank()) {
                val encoded = tag.replace("/", "%2F")
                val ref = getJson(
                    "https://api.github.com/repos/$REPO/git/ref/tags/$encoded",
                    token) ?: return ""
                val obj = ref.optJSONObject("object") ?: return ""
                sha = obj.optString("sha")
                if (obj.optString("type") == "tag" && sha.isNotBlank()) {
                    // Annotated tag: dereference to the commit.
                    val tagObj = getJson(
                        "https://api.github.com/repos/$REPO/git/tags/$sha",
                        token) ?: return ""
                    sha = tagObj.optJSONObject("object")
                        ?.optString("sha") ?: return ""
                }
            }
            if (sha.isBlank()) return ""
            val commit = getJson(
                "https://api.github.com/repos/$REPO/commits/$sha", token)
                ?: return ""
            commit.optJSONObject("commit")?.optString("message") ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun getJson(url: String, token: String): JSONObject? {
        val conn = open(url, token, "application/vnd.github+json")
        return try {
            if (conn.responseCode !in 200..299) null
            else JSONObject(
                conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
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
        context: Context, release: Release, token: String,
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
        val conn = open(release.assetApiUrl, token, "application/octet-stream")
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw UpdateException(
                    "Download failed: GitHub returned HTTP $code" +
                        if (token.isBlank()) " (private repo needs a token)"
                        else ""
                )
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

    private fun open(url: String, token: String, accept: String): HttpURLConnection {
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", accept)
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "Linka-Keyboard-Updater")
            if (token.isNotBlank()) {
                setRequestProperty("Authorization", "Bearer ${token.trim()}")
            }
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
