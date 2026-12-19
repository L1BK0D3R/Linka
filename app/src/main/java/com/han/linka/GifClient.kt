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
 * GIF search/trending via Tenor or GIPHY, using the user's own free API
 * key (Settings → GIF), the same pattern as the Gemini key. There is no
 * legitimate no-key GIF API: Tenor and GIPHY both require a key (free
 * tier), and scraping their websites would break their terms and stop
 * working without notice, so the key is required and never embedded.
 *
 * Tenor key: developers.google.com/tenor (Google Cloud project, enable
 * the Tenor API, create an API key). GIPHY key: developers.giphy.com
 * (create an app, copy the API key; the free beta key is rate-limited).
 */
object GifClient {

    data class GifItem(
        val id: String,
        val title: String,
        /** Small animated preview shown in the grid. */
        val previewUrl: String,
        /** Full GIF inserted into the editor. */
        val fullUrl: String,
        /** Provider page, for attribution / share fallback. */
        val pageUrl: String
    )

    fun attribution(provider: String): String =
        if (provider == "giphy") "Powered by GIPHY" else "Via Tenor"

    /**
     * Trending when [query] is blank, otherwise search. Blocking network
     * call — run on a background thread. Throws with a readable message.
     */
    fun fetch(provider: String, apiKey: String, query: String): List<GifItem> {
        val q = query.trim()
        return if (provider == "giphy") fetchGiphy(apiKey, q)
        else fetchTenor(apiKey, q)
    }

    private fun fetchTenor(apiKey: String, query: String): List<GifItem> {
        val base = if (query.isEmpty())
            "https://tenor.googleapis.com/v2/featured"
        else
            "https://tenor.googleapis.com/v2/search?q=" + enc(query)
        val url = base + (if (query.isEmpty()) "?" else "&") +
            "key=" + enc(apiKey) +
            "&client_key=linka_keyboard&limit=24" +
            "&media_filter=tinygif,gif&contentfilter=medium"
        val root = JSONObject(get(url))
        val results = root.optJSONArray("results") ?: return emptyList()
        val out = mutableListOf<GifItem>()
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            val formats = item.optJSONObject("media_formats") ?: continue
            val preview = formats.optJSONObject("tinygif")?.optString("url").orEmpty()
            val full = formats.optJSONObject("gif")?.optString("url")
                ?.ifEmpty { preview } ?: preview
            if (preview.isEmpty() || full.isEmpty()) continue
            out.add(
                GifItem(
                    id = item.optString("id", "tenor$i"),
                    title = item.optString("content_description", "GIF"),
                    previewUrl = preview,
                    fullUrl = full,
                    pageUrl = item.optString("itemurl", "https://tenor.com")
                )
            )
        }
        return out
    }

    private fun fetchGiphy(apiKey: String, query: String): List<GifItem> {
        val base = if (query.isEmpty())
            "https://api.giphy.com/v1/gifs/trending"
        else
            "https://api.giphy.com/v1/gifs/search?q=" + enc(query)
        val url = base + (if (query.isEmpty()) "?" else "&") +
            "api_key=" + enc(apiKey) + "&limit=24&rating=pg-13"
        val root = JSONObject(get(url))
        val data = root.optJSONArray("data") ?: return emptyList()
        val out = mutableListOf<GifItem>()
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val images = item.optJSONObject("images") ?: continue
            val preview = images.optJSONObject("fixed_width")?.optString("url").orEmpty()
            val full = images.optJSONObject("original")?.optString("url")
                ?.ifEmpty { preview } ?: preview
            if (preview.isEmpty() || full.isEmpty()) continue
            out.add(
                GifItem(
                    id = item.optString("id", "giphy$i"),
                    title = item.optString("title", "GIF"),
                    previewUrl = preview,
                    fullUrl = full,
                    pageUrl = item.optString("url", "https://giphy.com")
                )
            )
        }
        return out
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
        val file = File(File(ctx.cacheDir, "gifs"), safe)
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
