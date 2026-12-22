package com.han.linka

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** One-time private-storage downloader for the SMaLL-100 INT8 model. */
object TranslationModelManager {
    private const val BASE =
        "https://huggingface.co/casawolice/small100-onnx/resolve/main/"

    private data class Asset(
        val name: String,
        val remote: String,
        val minimumBytes: Long
    )

    private val assets = listOf(
        Asset("encoder_model.onnx", "onnx/encoder_model.onnx", 200_000_000L),
        Asset("decoder_model_merged.onnx", "onnx/decoder_model_merged.onnx", 250_000_000L),
        Asset("tokenizer.json", "tokenizer.json", 1_000_000L),
        Asset("lang_tokens.json", "lang_tokens.json", 1_000L)
    )

    fun dir(context: Context) = File(context.filesDir, "translation")
    fun encoderFile(context: Context) = File(dir(context), assets[0].name)
    fun decoderFile(context: Context) = File(dir(context), assets[1].name)
    fun tokenizerFile(context: Context) = File(dir(context), assets[2].name)
    fun languageFile(context: Context) = File(dir(context), assets[3].name)

    fun isInstalled(context: Context): Boolean =
        assets.all { File(dir(context), it.name).length() >= it.minimumBytes }

    fun state(context: Context): String {
        val missing = assets.filter {
            File(dir(context), it.name).length() < it.minimumBytes
        }
        return if (missing.isEmpty()) "Downloaded • ready for offline use"
        else if (missing.size == assets.size) "Not downloaded"
        else "Incomplete model • " + missing.joinToString { it.name } +
            " missing or damaged"
    }

    /** Blocking: call from a worker thread. Progress is (filename, percent). */
    @Synchronized
    fun download(context: Context, progress: (String, Int) -> Unit) {
        dir(context).mkdirs()
        for (asset in assets) {
            val destination = File(dir(context), asset.name)
            if (destination.length() >= asset.minimumBytes) {
                progress(asset.name, 100)
                continue
            }
            downloadOne(BASE + asset.remote + "?download=true", destination) {
                progress(asset.name, it)
            }
            check(destination.length() >= asset.minimumBytes) {
                "Downloaded " + asset.name + " is incomplete. Please retry."
            }
        }
        check(isInstalled(context)) { "Offline translation model is incomplete." }
    }

    private fun downloadOne(
        address: String,
        destination: File,
        progress: (Int) -> Unit
    ) {
        val temporary = File(destination.parentFile, destination.name + ".part")
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 30_000
        connection.readTimeout = 120_000
        connection.instanceFollowRedirects = true
        try {
            connection.connect()
            check(connection.responseCode in 200..299) {
                "Download failed: HTTP " + connection.responseCode
            }
            val total = connection.contentLengthLong
            var copied = 0L
            connection.inputStream.use { input ->
                temporary.outputStream().buffered().use { output ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        copied += count
                        if (total > 0) {
                            progress((copied * 100 / total).toInt().coerceIn(0, 100))
                        }
                    }
                }
            }
            check(temporary.length() > 0L) {
                "Empty download: " + destination.name
            }
            destination.delete()
            check(temporary.renameTo(destination)) {
                "Could not save " + destination.name
            }
            progress(100)
        } finally {
            connection.disconnect()
            temporary.delete()
        }
    }

    fun delete(context: Context) {
        dir(context).deleteRecursively()
    }
}