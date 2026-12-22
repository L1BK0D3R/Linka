package com.han.linka

import android.text.Html
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Online translation through MyMemory's public REST endpoint.
 *
 * Requests are sent only when the user explicitly selects Online. The
 * provider accepts at most 500 UTF-8 bytes per segment and has a published
 * anonymous daily quota, so paragraphs are split into small safe segments.
 */
object OnlineTranslationEngine {
    private const val ENDPOINT = "https://api.mymemory.translated.net/get"
    private const val MAX_SEGMENT_BYTES = 450

    fun translate(text: String, sourceCode: String, targetCode: String): String {
        require(text.isNotBlank()) { "Enter text to translate." }
        val source = apiCode(sourceCode)
            ?: throw IllegalArgumentException("Online translation does not support this source language.")
        val target = apiCode(targetCode)
            ?: throw IllegalArgumentException("Online translation does not support this target language.")
        require(source != target) { "Choose two different languages." }

        val paragraphs = text.split('\n')
        val output = ArrayList<String>()
        for (paragraph in paragraphs) {
            if (paragraph.isBlank()) {
                output.add("")
                continue
            }
            val translated = StringBuilder()
            for (segment in splitUtf8(paragraph, MAX_SEGMENT_BYTES)) {
                if (translated.isNotEmpty()) translated.append(' ')
                translated.append(request(segment, source, target))
            }
            output.add(translated.toString())
        }
        return output.joinToString("\n").trim()
    }

    private fun apiCode(code: String): String? {
        val normalized = when (code.lowercase()) {
            "my" -> "my-MM"
            "zh", "zh-cn", "zh-hans", "zh-sg" -> "zh-CN"
            "zh-tw", "zh-hant", "zh-hk" -> "zh-TW"
            "pt" -> "pt-PT"
            else -> code.lowercase()
        }
        return normalized.takeIf {
            it != "auto" && it.matches(Regex("[a-z]{2,3}(-[a-z]{2,4})?"))
        }
    }

    /** Split on Unicode code points, preferring a nearby whitespace boundary. */
    private fun splitUtf8(value: String, maxBytes: Int): List<String> {
        val result = ArrayList<String>()
        var remaining = value.trim()
        while (remaining.isNotEmpty()) {
            if (remaining.toByteArray(Charsets.UTF_8).size <= maxBytes) {
                result.add(remaining)
                break
            }
            var end = 0
            var bytes = 0
            while (end < remaining.length) {
                val cp = remaining.codePointAt(end)
                val width = String(Character.toChars(cp)).toByteArray(Charsets.UTF_8).size
                if (bytes + width > maxBytes) break
                bytes += width
                end += Character.charCount(cp)
            }
            if (end == 0) throw IllegalArgumentException("Unable to split text for online translation.")
            val boundary = remaining.lastIndexOf(' ', end - 1)
            if (boundary > end / 2) end = boundary
            result.add(remaining.substring(0, end).trim())
            remaining = remaining.substring(end).trim()
        }
        return result.filter { it.isNotEmpty() }
    }

    private fun request(segment: String, source: String, target: String): String {
        val query = "q=" + URLEncoder.encode(segment, "UTF-8") +
            "&langpair=" + URLEncoder.encode("$source|$target", "UTF-8") +
            "&mt=1"
        val connection = URL("$ENDPOINT?$query").openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 15_000
        connection.readTimeout = 25_000
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("User-Agent", "Linka-Android")
        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                throw IllegalStateException("Online service error (HTTP $status). Try again later.")
            }
            val json = JSONObject(body)
            if (json.optBoolean("quotaFinished", false)) {
                throw IllegalStateException("Online daily free limit reached. Switch to Offline or try tomorrow.")
            }
            if (json.optInt("responseStatus", 200) != 200) {
                val details = json.optString("responseDetails")
                throw IllegalStateException(details.ifBlank { "Online translation failed. Try again." })
            }
            val raw = json.optJSONObject("responseData")?.optString("translatedText").orEmpty()
            val translated = Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString().trim()
            if (translated.isBlank() || translated.contains("MYMEMORY WARNING", true)) {
                throw IllegalStateException("No online translation was returned for this language pair.")
            }
            return translated
        } finally {
            connection.disconnect()
        }
    }
}
