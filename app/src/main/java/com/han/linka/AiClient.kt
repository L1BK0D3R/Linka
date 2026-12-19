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

    /**
     * Transcribe recorded speech (16 kHz mono WAV) with Gemini.
     * Used for English voice typing: the Android SpeechRecognizer chain
     * proved unreliable on the owner's device (language-pack / service
     * failures with no usable fallback), while his Gemini key already
     * works for the AI panel. Blocking; call off-main.
     */
    fun transcribe(apiKey: String, model: String, wav: ByteArray, language: String): Result {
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
                readTimeout = 60_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-goog-api-key", apiKey)
            }
            val langName = if (language == "my") "Burmese (Myanmar Unicode)" else "English"
            val body = JSONObject()
                .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray()
                    .put(JSONObject().put("text",
                        "Transcribe this $langName speech exactly as spoken. " +
                        "Reply with only the transcript, no quotes, no explanation. " +
                        "If there is no speech, reply with nothing."))
                    .put(JSONObject().put("inline_data", JSONObject()
                        .put("mime_type", "audio/wav")
                        .put("data", android.util.Base64.encodeToString(
                            wav, android.util.Base64.NO_WRAP)))))))
                .toString()
            conn.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val response = BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8))
                .use { it.readText() }
            if (code !in 200..299) {
                val msg = try {
                    JSONObject(response).optJSONObject("error")?.optString("message")
                } catch (e: Exception) { null }
                return Result.Error("Gemini voice error $code: ${msg ?: "request failed"}")
            }
            val text = JSONObject(response)
                .optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts")
                ?.optJSONObject(0)?.optString("text")?.trim()
            if (text.isNullOrEmpty()) Result.Error("No speech recognized.")
            else Result.Ok(text)
        } catch (e: Exception) {
            Result.Error("Voice network error: ${e.message ?: e.javaClass.simpleName}")
        } finally { conn?.disconnect() }
    }

    /** One Rewrite tone: chip label + the style instruction for the prompt. */
    data class Tone(val id: String, val label: String, val instruction: String)

    /** Rewrite tones shown as scrollable chips in the AI panel. */
    val tones: List<Tone> = listOf(
        Tone("natural", "Natural", "clearly and naturally, like a fluent native speaker"),
        Tone("formal", "Formal", "in a formal, respectful tone"),
        Tone("casual", "Casual", "in a relaxed, casual, everyday tone"),
        Tone("friendly", "Friendly", "in a warm, friendly tone"),
        Tone("professional", "Professional", "in a polished professional tone suitable for work"),
        Tone("polite", "Polite", "in a very polite, courteous tone"),
        Tone("funny", "Funny", "in a funny, light-hearted tone with gentle humour"),
        Tone("romantic", "Romantic", "in a sweet, romantic tone"),
        Tone("cute", "Cute", "in a cute, playful, affectionate tone"),
        Tone("angry", "Angry", "in a firm, angry tone that clearly shows frustration, " +
            "but with no profanity, threats, or insults"),
        Tone("confident", "Confident", "in a confident, assertive tone"),
        Tone("persuasive", "Persuasive", "in a persuasive, convincing tone"),
        Tone("apology", "Apology", "as a sincere apology, taking responsibility"),
        Tone("business", "Business", "in a concise business tone suitable for email or a report"),
        Tone("simple", "Simple", "in very simple, easy-to-understand words"),
        Tone("short", "Short", "as short as possible while keeping the full meaning"),
        Tone("detailed", "Detailed", "in more detail, expanding the points clearly " +
            "without inventing new facts"),
        Tone("poetic", "Poetic", "in a poetic, expressive, literary style"),
        Tone("excited", "Excited", "in an excited, energetic tone"),
        Tone("sad", "Sad", "in a sad, emotional tone"),
        Tone("my_formal", "မြန်မာ ရုံးသုံး",
            "in formal written Burmese (ရုံးသုံးစာရေးဟန်, using ပါသည်/ဖြစ်ပါသည် style), " +
                "in Myanmar Unicode, even if the original is casual or English"),
        Tone("my_literary", "မြန်မာ စာပေဟန်",
            "in elegant literary Burmese (စာပေဟန်), in Myanmar Unicode, " +
                "even if the original is casual or English"),
        Tone("my_casual", "မြန်မာ စကားပြော",
            "in natural spoken Burmese (စကားပြောဟန်), in Myanmar Unicode, " +
                "even if the original is English")
    )

    fun toneById(id: String): Tone = tones.firstOrNull { it.id == id } ?: tones[0]

    /** Prompt builders for the AI panel actions. [toneId] applies to Rewrite. */
    fun promptFor(action: String, text: String, toneId: String = "natural"): String =
        when (action) {
        "rewrite" -> "Rewrite the following text ${toneById(toneId).instruction}. " +
            "Keep the same language as the original unless the style above says " +
            "otherwise, and preserve the meaning, names, and numbers. " +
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

    /** Translate-panel prompt: explicit source/target languages. */
    fun translatePrompt(text: String, from: String, to: String): String =
        "Translate the following text from $from to $to. " +
            "Preserve meaning, tone, names, and numbers. " +
            "Reply with only the translation, no explanation, no quotes:\n\n$text"
}
