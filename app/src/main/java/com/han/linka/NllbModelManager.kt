package com.han.linka

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * NLLB-200 INT8 offline model store.
 * Model files are SHA-256 verified before atomic installation.
 */
object NllbModelManager {
    private const val BASE =
        "https://huggingface.co/boat1603/nllb-200-distilled-600M-mobile/resolve/main/"

    private data class Asset(
        val name: String,
        val bytes: Long,
        val sha256: String
    )

    private val assets = listOf(
        Asset("encoder.onnx", 4_590_467L,
            "c776129b906fff1a29cddde26d7f6b1980fba3a91da5963ff759e8aba338f192"),
        Asset("encoder.bin", 155_353_088L,
            "17b46e94fb7bf5cce244356d3a45d4d2c99b22791d82d0a9d3bda937406da85b"),
        Asset("decoder.onnx", 10_115_640L,
            "2ff9baa71ae0ff15f848fc71e7e30c2753afffa4c1481cd42e6bca671f76d6bb"),
        Asset("decoder.bin", 208_437_248L,
            "a5a9a6cfcbb7bcccf09bef86ead95ba0e6e6bfb993b005631e4fc57b72e6f053"),
        Asset("shared.bin", 262_354_944L,
            "db4bec614ad38a9aacbb3c5be9e7dffb55630050b9e3994025759c5668bfd60a"),
        Asset("tokenizer.json", 17_331_224L,
            "8ac789ad7dabea44d41537822d48c516ba358374c51813e2cba78c006e150c94")
    )

    fun dir(context: Context): File =
        File(context.filesDir, "translation_nllb200")

    fun encoderFile(context: Context) = File(dir(context), "encoder.onnx")
    fun decoderFile(context: Context) = File(dir(context), "decoder.onnx")
    fun tokenizerFile(context: Context) = File(dir(context), "tokenizer.json")

    fun isInstalled(context: Context): Boolean =
        assets.all { File(dir(context), it.name).length() == it.bytes }

    fun state(context: Context): String {
        val missing = assets.filter {
            File(dir(context), it.name).length() != it.bytes
        }
        return if (missing.isEmpty()) {
            "Downloaded • NLLB files present"
        } else if (missing.size == assets.size) {
            "Not downloaded • about 658 MB"
        } else {
            "Incomplete NLLB model • " + missing.joinToString { it.name }
        }
    }

    /** Blocking; invoke from a worker thread. Progress is (filename, percent). */
    @Synchronized
    fun download(context: Context, progress: (String, Int) -> Unit) {
        val directory = dir(context)
        check(directory.mkdirs() || directory.isDirectory) {
            "Could not create the NLLB model folder."
        }

        for (asset in assets) {
            check(!Thread.currentThread().isInterrupted) { "NLLB download cancelled." }
            val destination = File(directory, asset.name)
            if (destination.length() == asset.bytes &&
                sha256(destination) == asset.sha256) {
                progress(asset.name, 100)
                continue
            }
            destination.delete()
            downloadOne(asset, destination) {
                progress(asset.name, it)
            }
        }

        check(isInstalled(context)) {
            "NLLB model installation is incomplete. Please retry."
        }
    }

    private fun downloadOne(
        asset: Asset,
        destination: File,
        progress: (Int) -> Unit
    ) {
        val temporary = File(destination.parentFile, destination.name + ".part")
        val connection = URL(BASE + asset.name + "?download=true")
            .openConnection() as HttpURLConnection
        connection.connectTimeout = 30_000
        connection.readTimeout = 180_000
        connection.instanceFollowRedirects = true

        try {
            connection.connect()
            check(connection.responseCode in 200..299) {
                "Download failed for " + asset.name + ": HTTP " +
                    connection.responseCode
            }

            val total = connection.contentLengthLong
            var copied = 0L
            connection.inputStream.use { input ->
                temporary.outputStream().buffered().use { output ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        check(!Thread.currentThread().isInterrupted) {
                            "NLLB download cancelled."
                        }
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        copied += count
                        if (total > 0L) {
                            progress((copied * 100L / total).toInt().coerceIn(0, 100))
                        }
                    }
                }
            }

            check(temporary.length() == asset.bytes) {
                "File size mismatch for " + asset.name
            }
            check(sha256(temporary) == asset.sha256) {
                "SHA-256 verification failed for " + asset.name +
                    ". The file was rejected; please retry."
            }
            check(temporary.renameTo(destination)) {
                "Could not save " + asset.name
            }
            progress(100)
        } finally {
            connection.disconnect()
            temporary.delete()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    fun delete(context: Context) {
        dir(context).deleteRecursively()
    }

    /** Remove the old SMaLL-100 private model directory after the model switch. */
    @Synchronized
    fun removeLegacySmallModel(context: Context) {
        File(context.filesDir, "translation").deleteRecursively()
    }
}
