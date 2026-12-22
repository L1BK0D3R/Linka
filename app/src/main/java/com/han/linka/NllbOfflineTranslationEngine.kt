package com.han.linka

import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer
import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.io.File

/**
 * Experimental NLLB-200 distilled 600M INT8 mobile ONNX engine.
 *
 * This is deliberately independent from OfflineTranslationEngine (SMaLL-100).
 * The first benchmark build exposes only English <-> Burmese so that the
 * language-token convention can be validated before widening language support.
 */
class NllbOfflineTranslationEngine(
    context: android.content.Context
) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val encoder = env.createSession(
        NllbModelManager.encoderFile(context).absolutePath
    )
    private val decoder = env.createSession(
        NllbModelManager.decoderFile(context).absolutePath
    )
    private val tokenizer = HuggingFaceTokenizer.newInstance(
        NllbModelManager.tokenizerFile(context).inputStream(), null
    )
    private val languageIds: Map<String, Long> = loadLanguageIds(
        NllbModelManager.tokenizerFile(context)
    )
    private val decoderInputs = decoder.inputNames.toSet()
    private val decoderOutputs = decoder.outputNames.toList()
    private val pastInputNames = decoder.inputNames
        .filter { it.startsWith("past_key_values.") }

    init {
        check("input_ids" in encoder.inputNames &&
            "attention_mask" in encoder.inputNames) {
            "Unexpected NLLB encoder input layout."
        }
        check("input_ids" in decoderInputs &&
            "encoder_hidden_states" in decoderInputs &&
            "encoder_attention_mask" in decoderInputs &&
            "use_cache_branch" in decoderInputs) {
            "Unexpected NLLB decoder input layout."
        }
        check("next_token" in decoderOutputs) {
            "NLLB decoder does not expose the expected next_token output."
        }
        check(pastInputNames.isNotEmpty()) {
            "NLLB decoder KV-cache inputs are missing."
        }
        require(languageIds.containsKey("eng_Latn") &&
            languageIds.containsKey("mya_Mymr")) {
            "NLLB tokenizer is missing English or Burmese language tokens."
        }
    }

    @Synchronized
    fun translate(text: String, sourceCode: String, targetCode: String): String {
        require(TranslationLogic.isValidInput(text)) {
            "Enter text up to 2,000 characters."
        }
        val sourceTokenName = nllbLanguageCode(sourceCode)
            ?: throw IllegalArgumentException("This source language is not supported by the installed NLLB model.")
        val targetTokenName = nllbLanguageCode(targetCode)
            ?: throw IllegalArgumentException("This target language is not supported by the installed NLLB model.")
        require(sourceTokenName != targetTokenName) {
            "Choose two different languages."
        }
        val sourceToken = languageIds[sourceTokenName]
            ?: throw IllegalArgumentException("Missing NLLB source language token.")
        val targetToken = languageIds[targetTokenName]
            ?: throw IllegalArgumentException("Missing NLLB target language token.")

        // NLLB uses the source language token before the source text and
        // [EOS, target-language] as the initial decoder sequence.
        val encoded = tokenizer.encode(text).ids
        require(encoded.isNotEmpty()) { "Could not tokenize the input." }
        val inputIds = LongArray(encoded.size + 1)
        inputIds[0] = sourceToken
        for (i in encoded.indices) inputIds[i + 1] = encoded[i]
        require(inputIds.size <= MAX_INPUT_TOKENS) {
            "Text is too long for the experimental NLLB model."
        }

        val attentionMask = LongArray(inputIds.size) { 1L }
        val inputTensor = long2d(inputIds)
        val maskTensor = long2d(attentionMask)
        var encoderResult: OrtSession.Result? = null
        var previousDecoderResult: OrtSession.Result? = null
        var currentPast = emptyPast()

        try {
            encoderResult = encoder.run(
                mapOf("input_ids" to inputTensor, "attention_mask" to maskTensor)
            )
            val encoderHidden = encoderResult[0] as OnnxTensor
            val outputIds = ArrayList<Long>()
            var decoderInputIds = longArrayOf(DECODER_START, targetToken)
            var useCache = false

            for (step in 0 until MAX_OUTPUT_TOKENS) {
                val tokenTensor = long2d(decoderInputIds)
                val cacheTensor = OnnxTensor.createTensor(
                    env,
                    ByteBuffer.wrap(byteArrayOf(if (useCache) 1 else 0)),
                    longArrayOf(1),
                    OnnxJavaType.BOOL
                )
                val feeds = HashMap<String, OnnxTensor>()
                feeds["input_ids"] = tokenTensor
                feeds["encoder_hidden_states"] = encoderHidden
                feeds["encoder_attention_mask"] = maskTensor
                feeds["use_cache_branch"] = cacheTensor
                feeds.putAll(currentPast)

                val result = try {
                    decoder.run(feeds)
                } finally {
                    tokenTensor.close()
                    cacheTensor.close()
                    if (!useCache) currentPast.values.forEach { it.close() }
                }

                val nextToken = nextToken(result)
                val nextPast = rollPast(result, useCache, currentPast)
                previousDecoderResult?.close()
                previousDecoderResult = result
                currentPast = nextPast

                if (nextToken == EOS) break
                outputIds.add(nextToken)
                decoderInputIds = longArrayOf(nextToken)
                useCache = true
            }

            return tokenizer.decode(outputIds.toLongArray(), true).trim()
        } finally {
            previousDecoderResult?.close()
            // Encoder cache tensors are independent copies; decoder cache
            // tensors belong to the last decoder result and close with it.
            currentPast.filterKeys { it.contains(".encoder.") }.values.forEach {
                try { it.close() } catch (_: Exception) { }
            }
            if (previousDecoderResult == null) {
                currentPast.filterKeys { it.contains(".decoder.") }.values.forEach {
                    try { it.close() } catch (_: Exception) { }
                }
            }
            encoderResult?.close()
            inputTensor.close()
            maskTensor.close()
        }
    }

    private fun nllbLanguageCode(code: String): String? {
        val direct = code.removePrefix("__").removeSuffix("__")
        return direct.takeIf { it in languageIds }
            ?: TranslationLogic.nllbTag(code, languageIds.keys)
    }

    private fun emptyPast(): Map<String, OnnxTensor> {
        val result = HashMap<String, OnnxTensor>()
        for (name in pastInputNames) {
            result[name] = OnnxTensor.createTensor(
                env,
                FloatBuffer.allocate(0),
                longArrayOf(1, HEADS, 0, HEAD_DIM)
            )
        }
        return result
    }

    private fun rollPast(
        result: OrtSession.Result,
        wasCached: Boolean,
        previous: Map<String, OnnxTensor>
    ): Map<String, OnnxTensor> {
        val next = HashMap<String, OnnxTensor>()
        for (inputName in pastInputNames) {
            val outputName = inputName.replaceFirst(
                "past_key_values.", "present."
            )
            val outputIndex = decoderOutputs.indexOf(outputName)
            check(outputIndex >= 0) {
                "NLLB decoder cache output is missing: " + outputName
            }

            next[inputName] = if (wasCached && inputName.contains(".encoder.")) {
                previous[inputName]
                    ?: throw IllegalStateException("NLLB encoder cache was lost.")
            } else {
                val output = result[outputIndex] as OnnxTensor
                if (inputName.contains(".encoder.")) copyTensor(output) else output
            }
        }
        return next
    }

    private fun nextToken(result: OrtSession.Result): Long {
        val index = decoderOutputs.indexOf("next_token")
        check(index >= 0) { "NLLB next_token output is missing." }
        val tensor = result[index] as OnnxTensor
        val values = tensor.longBuffer
        check(values.hasRemaining()) { "NLLB returned an empty token sequence." }
        return values.get(values.limit() - 1)
    }

    private fun copyTensor(source: OnnxTensor): OnnxTensor {
        val shape = source.info.shape
        val values = source.floatBuffer.duplicate()
        val copy = ByteBuffer.allocateDirect(values.remaining() * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        copy.put(values)
        copy.flip()
        return OnnxTensor.createTensor(env, copy, shape)
    }

    private fun long2d(values: LongArray): OnnxTensor =
        OnnxTensor.createTensor(
            env, LongBuffer.wrap(values), longArrayOf(1, values.size.toLong())
        )

    override fun close() {
        tokenizer.close()
        encoder.close()
        decoder.close()
    }

    companion object {
        private const val EOS = 2L
        private const val DECODER_START = 2L
        private const val HEADS = 16L
        private const val HEAD_DIM = 64L
        private const val MAX_INPUT_TOKENS = 1024
        private const val MAX_OUTPUT_TOKENS = 200

        private val LANGUAGE_TAG = Regex("^[a-z]{3}_[A-Z][a-z]{3}$")

        @Volatile private var cachedTokenizerPath = ""
        @Volatile private var cachedTokenizerLength = -1L
        @Volatile private var cachedTokenizerModified = -1L
        @Volatile private var cachedLanguageIds: Map<String, Long>? = null

        /** Exposes only language tags actually present in the installed tokenizer. */
        fun supportedLanguageTags(context: android.content.Context): Set<String> =
            loadLanguageIds(NllbModelManager.tokenizerFile(context)).keys

        @Synchronized
        private fun loadLanguageIds(file: File): Map<String, Long> {
            val path = file.absolutePath
            val length = file.length()
            val modified = file.lastModified()
            cachedLanguageIds?.let {
                if (cachedTokenizerPath == path &&
                    cachedTokenizerLength == length &&
                    cachedTokenizerModified == modified) return it
            }

            val root = JSONObject(file.readText())
            val result = HashMap<String, Long>()
            val vocab = root.optJSONObject("model")?.optJSONObject("vocab")
            if (vocab != null) {
                val keys = vocab.keys()
                while (keys.hasNext()) {
                    val token = keys.next()
                    val normalized = token.removePrefix("__").removeSuffix("__")
                    if (LANGUAGE_TAG.matches(normalized)) {
                        val id = vocab.optLong(token, -1L)
                        if (id >= 0L) result[normalized] = id
                    }
                }
            }

            val addedTokens: JSONArray? = root.optJSONArray("added_tokens")
            if (addedTokens != null) {
                for (i in 0 until addedTokens.length()) {
                    val item = addedTokens.optJSONObject(i) ?: continue
                    val token = item.optString("content")
                    val id = item.optLong("id", -1L)
                    val normalized = token.removePrefix("__").removeSuffix("__")
                    if (id >= 0L && LANGUAGE_TAG.matches(normalized)) {
                        result[normalized] = id
                    }
                }
            }

            check(result.containsKey("eng_Latn") && result.containsKey("mya_Mymr")) {
                "NLLB tokenizer is missing required English or Burmese language tokens."
            }
            cachedTokenizerPath = path
            cachedTokenizerLength = length
            cachedTokenizerModified = modified
            cachedLanguageIds = result.toMap()
            return cachedLanguageIds!!
        }
    }
}
