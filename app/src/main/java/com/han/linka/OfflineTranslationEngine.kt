package com.han.linka

import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer
import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.nio.ByteOrder

/**
 * SMaLL-100 INT8 encoder/decoder translator.
 * Model files stay in app-private storage and inference is fully on-device.
 */
class OfflineTranslationEngine(context: android.content.Context) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val encoder = env.createSession(
        TranslationModelManager.encoderFile(context).absolutePath
    )
    private val decoder = env.createSession(
        TranslationModelManager.decoderFile(context).absolutePath
    )
    private val tokenizer = HuggingFaceTokenizer.newInstance(
        TranslationModelManager.tokenizerFile(context).inputStream(), null
    )
    private val langToId: Map<String, Long> = run {
        val json = JSONObject(TranslationModelManager.languageFile(context).readText())
        val map = json.optJSONObject("lang_to_id")
            ?: json.optJSONObject("language_to_id")
            ?: throw IllegalStateException("Invalid translation language map")
        buildMap {
            val keys = map.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                put(key, map.getLong(key))
            }
        }
    }

    @Synchronized
    fun translate(text: String, sourceCode: String, targetCode: String): String {
        require(TranslationLogic.isValidInput(text)) {
            "Enter text up to 2,000 characters."
        }
        val source = TranslationLogic.modelCode(sourceCode)
            ?: throw IllegalArgumentException("Unsupported source language: " + sourceCode)
        val target = TranslationLogic.modelCode(targetCode)
            ?: throw IllegalArgumentException("Unsupported target language: " + targetCode)
        require(source in langToId && target in langToId) {
            "This language pair is not available in the offline model."
        }
        val targetToken = langToId[target]
            ?: throw IllegalArgumentException("Unsupported target language: " + target)

        // SMaLL-100 selects the target by prepending its language token
        // to the source token sequence. The tokenizer appends EOS itself.
        val encoded = tokenizer.encode(text).ids
        require(encoded.isNotEmpty()) { "Could not tokenize the input." }
        val inputIds = LongArray(encoded.size + 1)
        inputIds[0] = targetToken
        for (i in encoded.indices) inputIds[i + 1] = encoded[i]
        require(inputIds.size <= 512) {
            "Text is too long for offline translation. Try a shorter sentence."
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
            var currentToken = DECODER_START
            var useCache = false

            for (step in 0 until MAX_OUTPUT_TOKENS) {
                val tokenTensor = long2d(longArrayOf(currentToken))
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

                val nextToken = argmaxLast(result[0] as OnnxTensor)
                val nextPast = rollPast(result, useCache, currentPast)
                previousDecoderResult?.close()
                previousDecoderResult = result
                currentPast = nextPast
                if (nextToken == EOS) break
                outputIds.add(nextToken)
                currentToken = nextToken
                useCache = true
            }
            return tokenizer.decode(outputIds.toLongArray(), true).trim()
        } finally {
            previousDecoderResult?.close()
            // Encoder KV tensors are copied out of the first decoder result,
            // so they must be closed separately from the result-owned decoder KV.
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

    private fun long2d(values: LongArray): OnnxTensor =
        OnnxTensor.createTensor(
            env, LongBuffer.wrap(values), longArrayOf(1, values.size.toLong())
        )

    private fun emptyPast(): Map<String, OnnxTensor> {
        val result = HashMap<String, OnnxTensor>()
        for (layer in 0 until LAYERS) {
            for (kind in listOf("decoder", "encoder")) {
                for (kv in listOf("key", "value")) {
                    result["past_key_values." + layer + "." + kind + "." + kv] =
                        OnnxTensor.createTensor(
                            env,
                            FloatBuffer.allocate(0),
                            longArrayOf(1, HEADS, 0, HEAD_DIM)
                        )
                }
            }
        }
        return result
    }

    private fun rollPast(
        result: OrtSession.Result,
        wasCached: Boolean,
        previous: Map<String, OnnxTensor>
    ): Map<String, OnnxTensor> {
        val names = decoder.outputNames.toList()
        val next = HashMap<String, OnnxTensor>()
        for (layer in 0 until LAYERS) {
            for (kv in listOf("key", "value")) {
                val decoderName = "present." + layer + ".decoder." + kv
                val encoderName = "present." + layer + ".encoder." + kv
                val decoderIndex = names.indexOf(decoderName)
                val encoderIndex = names.indexOf(encoderName)
                check(decoderIndex >= 0 && encoderIndex >= 0) {
                    "Unexpected decoder output layout."
                }
                next["past_key_values." + layer + ".decoder." + kv] =
                    result[decoderIndex] as OnnxTensor
                next["past_key_values." + layer + ".encoder." + kv] =
                    if (!wasCached) copyTensor(result[encoderIndex] as OnnxTensor)
                    else previous.getValue(
                        "past_key_values." + layer + ".encoder." + kv
                    )
            }
        }
        return next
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

    private fun argmaxLast(tensor: OnnxTensor): Long {
        val shape = tensor.info.shape
        val vocab = shape.last().toInt()
        val sequence = shape[shape.size - 2].toInt()
        val buffer = tensor.floatBuffer
        val start = (sequence - 1) * vocab
        var bestIndex = 0
        var bestValue = buffer.get(start)
        for (i in 1 until vocab) {
            val value = buffer.get(start + i)
            if (value > bestValue) {
                bestValue = value
                bestIndex = i
            }
        }
        return bestIndex.toLong()
    }

    override fun close() {
        tokenizer.close()
        encoder.close()
        decoder.close()
    }

    companion object {
        private const val LAYERS = 3
        private const val HEADS = 16L
        private const val HEAD_DIM = 64L
        private const val EOS = 2L
        private const val DECODER_START = 2L
        private const val MAX_OUTPUT_TOKENS = 160
    }
}