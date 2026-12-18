package com.han.linka

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * Minimal Gemini generateContent client (no SDK dependency).
 * Call [generate] from a background thread; it blocks on network I/O.
 */
object AiClient {

    sealed class Result {
        data class Ok(val text: String) : Result()
        data class Error(val message: String) : Result()
    }

    fun generate(apiKey: String, model: String, prompt: String): Result {
        if (apiKey.isBlank()) return Result.Error("No API key set. Add one in Settings.")
        val safeModel = model.ifBlank { Prefs.DEFAULT_MODEL }
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(
                "https://generativelanguage.googleapis.com/v1beta/models/" +
                    "$safeModel:generateContent"
            )
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 30_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                // Header auth keeps the key out of URLs/logs.
                setRequestProperty("x-goog-api-key", apiKey)
            }
            val body = JSONObject()
                .put(
                    "contents", JSONArray().put(
                        JSONObject().put(
                            "parts", JSONArray().put(JSONObject().put("text", prompt))
                        )
                    )
                )
                .toString()
            conn.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val response = BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8))
                .use { it.readText() }
            if (code !in 200..299) {
                val msg = try {
                    JSONObject(response).optJSONObject("error")?.optString("message")
                } catch (e: Exception) {
                    null
                }
                return Result.Error("Gemini error $code: ${msg ?: "request failed"}")
            }
            val text = JSONObject(response)
                .optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts")
                ?.optJSONObject(0)?.optString("text")
                ?.trim()
            if (text.isNullOrEmpty()) Result.Error("Gemini returned no text.")
            else Result.Ok(text)
        } catch (e: Exception) {
            Result.Error("Network error: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn?.disconnect()
        }
    }

    /** Prompt builders for the AI panel actions. */
    fun promptFor(action: String, text: String): String = when (action) {
        "rewrite" -> "Rewrite the following text more clearly and naturally. " +
            "Reply with only the rewritten text, no explanation:\n\n$text"
        "grammar" -> "Fix spelling and grammar in the following text. " +
            "Reply with only the corrected text, no explanation:\n\n$text"
        "formal" -> "Rewrite the following text in a polite, formal tone. " +
            "Reply with only the rewritten text, no explanation:\n\n$text"
        "shorten" -> "Make the following text shorter while keeping the meaning. " +
            "Reply with only the shortened text, no explanation:\n\n$text"
        "translate" -> "Translate the following text: if it is Burmese (Myanmar), " +
            "translate to English; otherwise translate to Burmese (Myanmar Unicode). " +
            "Reply with only the translation, no explanation:\n\n$text"
        else -> text
    }
}
