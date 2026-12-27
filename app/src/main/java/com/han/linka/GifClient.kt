package com.han.linka

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * GIF search/trending via GIPHY. A built-in GIPHY key (embedded at the
 * owner's direction) makes the GIF tab work out of the box; the user can
 * override it with their own free key in Settings → GIF
 * (developers.giphy.com — create an app, copy the API key; the free
 * beta key is rate-limited). Tenor was removed: its API is no longer
 * issued to new developers.
 */
object GifClient {

    data class GifItem(
        val id: String,
        val title: String,
        /** Small animated preview shown in the grid. */
        val previewUrl: String,
        /** Full GIF inserted into the editor. */
        val fullUrl: String,
        /** Alternate renditions, tried if fullUrl is not animated. */
        val altUrls: List<String> = emptyList(),
        /** Provider page, for attribution / share fallback. */
        val pageUrl: String,
        /** Preview rendition size for masonry cell aspect; 0 = unknown. */
        val width: Int = 0,
        val height: Int = 0
    )

    fun attribution(): String = "Powered by GIPHY"

    /** One GIPHY page plus its pagination counters. */
    data class Page(
        val items: List<GifItem>,
        val totalCount: Int,
        val offset: Int,
        val count: Int
    )

    /**
     * Trending when [query] is blank, otherwise search. Blocking network
     * call — run on a background thread. Throws with a readable message.
     */
    fun fetch(apiKey: String, query: String): List<GifItem> =
        fetchPage(apiKey, query, offset = 0).items

    /**
     * One page of trending/search at [offset] (v2.21: 50 per page —
     * the GIPHY max — instead of a single fixed 24, with offset
     * pagination so scrolling loads more).
     */
    fun fetchPage(apiKey: String, query: String, offset: Int): Page {
        val query = query.trim()
        val base = if (query.isEmpty())
            "https://api.giphy.com/v1/gifs/trending"
        else
            "https://api.giphy.com/v1/gifs/search?q=" + enc(query)
        val url = base + (if (query.isEmpty()) "?" else "&") +
            "api_key=" + enc(apiKey) +
            "&limit=" + GifPaginationLogic.PAGE_SIZE +
            "&offset=" + offset.coerceAtLeast(0) + "&rating=pg-13"
        val root = JSONObject(get(url))
        val pagination = root.optJSONObject("pagination")
        val totalCount = pagination?.optInt("total_count", 0) ?: 0
        val pageOffset = pagination?.optInt("offset", offset) ?: offset
        val data = root.optJSONArray("data")
            ?: return Page(emptyList(), totalCount, pageOffset, 0)
        val out = mutableListOf<GifItem>()
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val images = item.optJSONObject("images") ?: continue
            val previewObj = images.optJSONObject("fixed_width")
            val preview = previewObj?.optString("url").orEmpty()
            val originalObj = images.optJSONObject("original")
            val full = originalObj?.optString("url")
                ?.ifEmpty { preview } ?: preview
            // GIPHY reports rendition size as strings; preview dims drive
            // the masonry cell aspect, original is the fallback.
            val dimObj = previewObj?.takeIf { it.optString("width").toIntOrNull() != null }
                ?: originalObj
            val gifW = dimObj?.optString("width")?.toIntOrNull() ?: 0
            val gifH = dimObj?.optString("height")?.toIntOrNull() ?: 0
            if (preview.isEmpty() || full.isEmpty()) continue
            out.add(
                GifItem(
                    id = item.optString("id", "giphy$i"),
                    title = item.optString("title", "GIF"),
                    previewUrl = preview,
                    fullUrl = full,
                    pageUrl = item.optString("url", "https://giphy.com"),
                    width = gifW,
                    height = gifH
                )
            )
        }
        val count = pagination?.optInt("count", data.length()) ?: data.length()
        return Page(out, totalCount, pageOffset, count)
    }

    /** Downloads [url] to [file] (blocking). Returns the file. */
    fun download(url: String, file: File): File {
        file.parentFile?.mkdirs()
        val conn = open(url)
        try {
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("Download failed (${conn.responseCode})")
            }
            conn.inputStream.use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            }
        } finally {
            conn.disconnect()
        }
        return file
    }

    /** True only for a real multi-frame GIF (header + >=2 frames).
     *  A single-frame/still file is why sent GIFs showed as a static
     *  picture, so insert verifies this before committing. */
    fun isAnimatedGif(bytes: ByteArray): Boolean {
        if (bytes.size < 100) return false
        val header = String(bytes, 0, 6, Charsets.US_ASCII)
        if (header != "GIF87a" && header != "GIF89a") return false
        // Count Graphic Control Extensions (21 F9) = frames.
        var frames = 0
        var i = 0
        while (i < bytes.size - 1) {
            if (bytes[i] == 0x21.toByte() && bytes[i + 1] == 0xF9.toByte()) {
                frames++
                if (frames >= 2) return true
                i += 2
            } else i++
        }
        return false
    }

    /** Downloads the first rendition that is a verified animated GIF. */
    fun downloadAnimated(item: GifItem, file: File): File {
        var lastError: Exception? = null
        for (url in listOf(item.fullUrl) + item.altUrls) {
            try {
                val bytes = downloadBytes(url)
                if (!isAnimatedGif(bytes)) {
                    lastError = IllegalStateException(
                        "Rendition was not animated (${bytes.size} bytes)")
                    continue
                }
                file.parentFile?.mkdirs()
                file.writeBytes(bytes)
                return file
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("GIF download failed")
    }

    fun downloadBytes(url: String): ByteArray {
        val conn = open(url)
        try {
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("Download failed (${conn.responseCode})")
            }
            return conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    private fun get(url: String): String {
        val conn = open(url)
        try {
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                throw IllegalStateException(
                    when (code) {
                        400, 401, 403 ->
                            "GIF API key rejected ($code). Check the key in Settings → GIF."
                        429 -> "GIF rate limit reached. Try again later."
                        else -> "GIF request failed ($code)."
                    }
                )
            }
            return body
        } finally {
            conn.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json, image/gif")
            setRequestProperty("User-Agent", "Linka-Keyboard")
        }

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8")
}

/**
 * Serves downloaded GIFs from cacheDir/gifs to the editor app via
 * commitContent. Framework-only, like ApkProvider.
 */
class GifProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    private fun fileFor(uri: Uri): File {
        val ctx = context ?: throw SecurityException("No context")
        val name = uri.lastPathSegment ?: throw SecurityException("No file")
        // Basename only — no path traversal out of the gifs dir.
        val safe = File(name).name
        // filesDir (not cacheDir): the receiving app may read the GIF
        // after Android has purged cache, which broke animation.
        val file = File(File(ctx.filesDir, "gifs"), safe)
            .takeIf { it.isFile }
            ?: File(File(ctx.cacheDir, "gifs"), safe)
        if (!file.isFile) throw SecurityException("File not found")
        return file
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(fileFor(uri), ParcelFileDescriptor.MODE_READ_ONLY)

    override fun getType(uri: Uri): String = "image/gif"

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
