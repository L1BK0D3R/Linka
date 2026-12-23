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
        Tone("genz", "Gen Z slang",
            "in Gen Z slang style (natural words like fr, no cap, lowkey, " +
                "highkey, vibe, bet, slay where they fit), keeping the " +
                "meaning clear and not overdoing the slang"),
        Tone("friendly", "Friendly", "in a warm, friendly tone"),
        Tone("professional", "Professional", "in a polished professional tone suitable for work"),
        Tone("polite", "Polite", "in a very polite, courteous tone"),
        Tone("funny", "Funny", "in a funny, light-hearted tone with gentle humour"),
        Tone("romantic", "Romantic", "in a sweet, romantic tone"),
        Tone("flirty", "Flirty",
            "in a playful, flirty, charming tone with light teasing, " +
                "keeping it tasteful and never explicit"),
        Tone("cute", "Cute", "in a cute, playful, affectionate tone"),
        Tone("angry", "Angry", "in a firm, angry tone that clearly shows frustration, " +
            "but with no profanity, threats, or insults"),
        Tone("confident", "Confident", "in a confident, assertive tone"),
        Tone("persuasive", "Persuasive", "in a persuasive, convincing tone"),
        Tone("apology", "Apology", "as a sincere apology, taking responsibility"),
        Tone("business", "Business", "in a concise business tone suitable for email or a report"),
        Tone("social_post", "Social post",
            "as an engaging social media post (Facebook / TikTok / " +
                "Instagram style) with a catchy opening, natural emojis " +
                "and a few fitting hashtags where they help, without " +
                "overdoing them"),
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
        "reply_suggestion" -> "Write exactly 3 distinct, natural replies to the message below. " +
            "Keep each reply concise and suitable for a real conversation. Match the language " +
            "of the original message. Make the options meaningfully different: one friendly, " +
            "one casual, and one polite. Do not assume facts, make promises, or add details " +
            "that the user has not provided. Write replies for the recipient. Return only the " +
            "3 reply options, each on its own line. Do not use numbering, bullets, labels, " +
            "markdown, quotation marks, or explanations:\n\n$text"
        "enhance_prompt" -> "Improve the user's draft prompt so it is clearer, more specific, " +
            "practical, and easier to follow while preserving the original goal, intent, language, " +
            "meaning, and all stated constraints. Improve the wording and flow naturally. Add only " +
            "useful details that are directly implied by the original request; never invent facts, " +
            "requirements, examples, sources, tools, or personal details. Do not assign a role or " +
            "persona, and do not add phrases such as 'You are...' or 'Act as...'. Do not add headings, " +
            "bullet points, numbered lists, labels, markdown syntax, or code fences. Keep the result " +
            "as clean plain text, using normal sentences and paragraphs only. If essential information " +
            "is missing, use a short [placeholder] only when necessary; otherwise keep the prompt " +
            "self-contained. Keep it concise and focused. Return only the improved prompt, with no " +
            "introduction, explanation, or quotation marks:\n\n$text"
        "professional" -> "Rewrite the following text in a clear, polished, " +
            "professional tone suitable for workplace messages and emails. " +
            "Keep it natural, concise, and respectful. Preserve the original " +
            "meaning, names, and numbers. Reply with only the rewritten text, " +
            "no explanation:\n\n$text"
        "grammar" -> "Fix spelling and grammar in the following text. " +
            "Reply with only the corrected text, no explanation:\n\n$text"
        // No "formal" action: Formal is a Rewrite tone chip, so a
        // separate Formal button duplicated the same function (v1.97).
        "summarize" -> "Summarize the following text in one or two " +
            "short sentences, keeping the key points, names, and " +
            "numbers. Reply with only the summary, no explanation:\n\n$text"
        "shorten" -> "Make the following text shorter while keeping the meaning. " +
            "Reply with only the shortened text, no explanation:\n\n$text"
        "translate" -> "Translate the following text: if it is Burmese (Myanmar), " +
            "translate to English; otherwise translate to Burmese (Myanmar Unicode). " +
            "Reply with only the translation, no explanation:\n\n$text"
        "emoji" -> "Suggest 8 emojis that match the mood and meaning of " +
            "the following text. Reply with only the emojis separated by " +
            "spaces, no words, no explanation:\n\n$text"
        else -> text
    }

    /**
     * Extract emoji clusters from a Gemini reply (it sometimes adds
     * words despite instructions). Grapheme-cluster based so ZWJ /
     * skin-tone / flag sequences stay whole; letters, digits, Myanmar
     * and CJK text are dropped.
     */
    fun parseEmojis(reply: String): List<String> {
        val out = mutableListOf<String>()
        val it = java.text.BreakIterator.getCharacterInstance()
        it.setText(reply)
        var start = it.first()
        var end = it.next()
        while (end != java.text.BreakIterator.DONE) {
            val cluster = reply.substring(start, end).trim()
            if (cluster.isNotEmpty()) {
                val cp = cluster.codePointAt(0)
                val isEmoji = cp >= 0x203C && cp !in 0x4E00..0x9FFF &&
                    cp !in 0xAC00..0xD7AF &&
                    !cluster.all { it.isLetterOrDigit() || it.isWhitespace() }
                if (isEmoji && cluster !in out) out.add(cluster)
            }
            start = end; end = it.next()
        }
        return out.take(12)
    }

    /**
     * Offline emoji suggestions (no API key / Gemini failed): keyword
     * matching over English + Myanmar mood/topic words. Always returns
     * something usable.
     */
    fun localEmojis(text: String): List<String> {
        val t = text.lowercase()
        val rules: List<Pair<List<String>, List<String>>> = listOf(
            listOf("love", "ချစ်", "အချစ်") to listOf("❤️", "🥰", "😍", "💕", "😘", "🫶"),
            listOf("happy", "glad", "ပျော်", "ဝမ်းသာ") to listOf("😊", "😄", "🥳", "✨", "🎉", "😁"),
            listOf("sad", "sorry", "ဝမ်းနည်း", "တောင်းပန်") to listOf("😢", "🥺", "🙏", "💙", "😔", "🫂"),
            listOf("angry", "စိတ်ဆိုး", "ဒေါသ") to listOf("😤", "😠", "🔥", "💢", "😡", "🙄"),
            listOf("tired", "sleep", "ပင်ပန်း", "အိပ်") to listOf("😴", "🥱", "💤", "🛌", "😮‍💨", "☕"),
            listOf("thank", "ကျေးဇူး") to listOf("🙏", "😊", "💛", "✨", "🫶", "👍"),
            listOf("birthday", "မွေးနေ့") to listOf("🎂", "🎉", "🎈", "🥳", "🎁", "✨"),
            listOf("food", "eat", "hungry", "စား", "ဗိုက်") to listOf("🍜", "😋", "🍚", "🤤", "🍔", "🥘"),
            listOf("coffee", "tea", "ကော်ဖီ", "လက်ဖက်ရည်") to listOf("☕", "🍵", "😌", "🧋", "✨", "🫖"),
            listOf("money", "pay", "ပိုက်ဆံ", "ငွေ") to listOf("💰", "💸", "🤑", "💳", "🧾", "✨"),
            listOf("work", "busy", "အလုပ်", "အလုပ်ရှုပ်") to listOf("💼", "💻", "😅", "⏰", "💪", "📋"),
            listOf("cat", "ကြောင်") to listOf("🐱", "😺", "🐾", "😻", "🙀", "💛"),
            listOf("dog", "ခွေး") to listOf("🐶", "🐕", "🐾", "🥺", "💛", "🦴"),
            listOf("rain", "မိုး") to listOf("🌧️", "☔", "💧", "🌈", "😌", "⛈️"),
            listOf("hot", "sun", "ပူ", "နေ") to listOf("☀️", "🥵", "🔥", "😎", "🧊", "🌤️"),
            listOf("travel", "trip", "ခရီး") to listOf("✈️", "🧳", "📸", "🌍", "🚗", "✨"),
            listOf("music", "song", "သီချင်း") to listOf("🎵", "🎶", "🎧", "🎤", "💃", "✨"),
            listOf("football", "soccer", "ဘောလုံး") to listOf("⚽", "🏆", "🔥", "💪", "🎉", "😎"),
            listOf("game", "ဂိမ်း") to listOf("🎮", "🕹️", "🔥", "🏆", "😎", "🎲"),
            listOf("good luck", "ကံကောင်း") to listOf("🍀", "✨", "💪", "🙏", "🌟", "👍"),
            listOf("congrat", "ဂုဏ်ယူ") to listOf("🎉", "🥳", "🏆", "👏", "✨", "🎊"),
            listOf("sick", "နေမကောင်း", "ဖျား") to listOf("🤒", "😷", "💊", "🙏", "🍵", "🛌"),
            listOf("funny", "laugh", "ရယ်") to listOf("🤣", "😂", "😆", "🤭", "😜", "💀"),
            listOf("miss", "လွမ်း") to listOf("🥺", "💙", "🫂", "😔", "✨", "💭"),
            listOf("ok", "yes", "ဟုတ်", "ရပြီ", "ကောင်း") to listOf("👍", "✅", "😊", "🙏", "✨", "💪")
        )
        val out = mutableListOf<String>()
        for ((keys, emojis) in rules) {
            if (keys.any { t.contains(it) }) {
                for (e in emojis) if (e !in out) out.add(e)
            }
            if (out.size >= 8) break
        }
        if (out.isEmpty()) out.addAll(listOf("😊", "👍", "✨", "🙏", "💪", "😄", "❤️", "🔥"))
        return out.take(8)
    }

    /** Translate-panel prompt: explicit source/target languages. */
    fun translatePrompt(text: String, from: String, to: String): String =
        "Translate the following text from $from to $to. " +
            "Preserve meaning, tone, names, and numbers. " +
            "Reply with only the translation, no explanation, no quotes:\n\n$text"
}
