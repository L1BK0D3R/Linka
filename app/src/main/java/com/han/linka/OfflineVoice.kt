package com.han.linka

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtLoggingLevel
import ai.onnxruntime.OrtSession
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Offline Myanmar voice typing, adapted from MBoard's approach
 * (github.com/eimg/mboard, MIT): the Freococo Myanmar ASR model
 * (speech.ort, ~17 MB) + vocab.json run on-device with ONNX Runtime.
 * The model is downloaded once from the MBoard repository into private
 * storage instead of being bundled, so the APK stays small and Han
 * chooses when to spend the ~18 MB. Audio never leaves the device.
 * Recording/VAD/decode code here is our own simplified implementation:
 * 16 kHz mono capture, energy-based silence stop, CTC greedy decode.
 */
object VoiceModel {
    private const val BASE =
        "https://raw.githubusercontent.com/eimg/mboard/main/android/app/src/main/assets/speech/"
    const val MODEL_BYTES = 17_073_528L

    fun dir(context: Context): File = File(context.filesDir, "voice")
    fun modelFile(context: Context): File = File(dir(context), "speech.ort")
    fun vocabFile(context: Context): File = File(dir(context), "vocab.json")

    fun isInstalled(context: Context): Boolean =
        modelFile(context).length() > 1_000_000 && vocabFile(context).length() > 1_000

    fun delete(context: Context) {
        modelFile(context).delete()
        vocabFile(context).delete()
    }

    /** Downloads model + vocab; [progress] gets 0..100. Blocking: call off-main. */
    fun download(context: Context, progress: (Int) -> Unit) {
        dir(context).mkdirs()
        downloadFile(BASE + "vocab.json", vocabFile(context)) { }
        downloadFile(BASE + "speech.ort", modelFile(context), progress)
        check(isInstalled(context)) { "Model download incomplete" }
    }

    private fun downloadFile(url: String, dest: File, progress: (Int) -> Unit) {
        val tmp = File(dest.parentFile, dest.name + ".part")
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000
        conn.readTimeout = 60_000
        conn.instanceFollowRedirects = true
        try {
            check(conn.responseCode in 200..299) { "HTTP ${conn.responseCode}" }
            val total = conn.contentLengthLong
            var done = 0L
            conn.inputStream.use { input ->
                tmp.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (total > 0) progress((done * 100 / total).toInt())
                    }
                }
            }
            check(tmp.renameTo(dest)) { "Could not save model" }
        } finally {
            conn.disconnect()
            tmp.delete()
        }
    }
}

/** Freococo CTC model session (input "audio" float PCM, output "ids"). */
private class FreococoModel(context: Context) : AutoCloseable {
    private val vocabulary: List<String> = run {
        val tokens = JSONObject(VoiceModel.vocabFile(context).readText())
        val map = MutableList(tokens.length()) { "" }
        for (token in tokens.keys()) map[tokens.getInt(token)] = token
        map
    }
    private val environment =
        OrtEnvironment.getEnvironment(OrtLoggingLevel.ORT_LOGGING_LEVEL_FATAL, "Linka")
    private val session: OrtSession = OrtSession.SessionOptions().use { settings ->
        val file = VoiceModel.modelFile(context)
        val graph = file.inputStream().use { stream ->
            stream.channel.map(FileChannel.MapMode.READ_ONLY, 0, file.length())
        }
        settings.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.NO_OPT)
        settings.setIntraOpNumThreads(2)
        settings.setInterOpNumThreads(1)
        settings.setCPUArenaAllocator(false)
        settings.setMemoryPatternOptimization(false)
        settings.addConfigEntry("session.load_model_format", "ORT")
        settings.addConfigEntry("session.intra_op.allow_spinning", "0")
        environment.createSession(graph, settings)
    }

    fun decode(audio: FloatBuffer): String {
        val shape = longArrayOf(1, audio.remaining().toLong())
        OnnxTensor.createTensor(environment, audio, shape).use { input ->
            session.run(mapOf("audio" to input), setOf("ids")).use { results ->
                val frames = (results[0] as OnnxTensor).longBuffer
                // CTC greedy collapse; blank (0) resets the repeat gate.
                var previous = -1
                return buildString {
                    while (frames.hasRemaining()) {
                        val token = frames.get().toInt()
                        if (token != previous && token != 0 &&
                            token in vocabulary.indices
                        ) {
                            append(if (token == 1) "�" else vocabulary[token])
                        }
                        previous = token
                    }
                }.trim()
            }
        }
    }

    override fun close() = session.close()
}

sealed interface VoiceEvent {
    data class Status(val text: String) : VoiceEvent
    data class Draft(val text: String) : VoiceEvent
    data class Result(val text: String) : VoiceEvent
    data class Problem(val text: String) : VoiceEvent
}

/**
 * One offline dictation session: tap mic to start, tap again (or pause
 * ~1.7 s after speaking) to finish; max 20 s. Draft previews decode on a
 * second thread while recording continues.
 */
class OfflineVoice(private val context: Context, private val report: (VoiceEvent) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val previewWorker = Executors.newSingleThreadExecutor()
    @Volatile private var finish = false
    @Volatile private var cancelled = false
    private val running = AtomicBoolean(false)

    val isRunning: Boolean get() = running.get()

    fun start() {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            report(VoiceEvent.Problem("Microphone permission needed"))
            return
        }
        if (!VoiceModel.isInstalled(context)) {
            report(VoiceEvent.Problem("Voice model not downloaded"))
            return
        }
        if (!running.compareAndSet(false, true)) return
        finish = false
        cancelled = false
        worker.execute {
            val event = try {
                capture()
            } catch (e: SecurityException) {
                VoiceEvent.Problem("Microphone permission needed")
            } catch (e: Throwable) {
                VoiceEvent.Problem("Voice failed: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                running.set(false)
            }
            if (!cancelled) main.post { if (!cancelled) report(event) }
        }
    }

    fun stop() { finish = true }
    fun cancel() { cancelled = true; finish = true }

    private fun post(event: VoiceEvent) {
        if (!cancelled) main.post { if (!cancelled) report(event) }
    }

    @SuppressLint("MissingPermission")
    private fun capture(): VoiceEvent {
        val rate = 16_000
        val minBuf = AudioRecord.getMinBufferSize(
            rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minBuf > 0) { "Microphone not supported" }
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, rate,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuf * 2, rate / 2))
        check(recorder.state == AudioRecord.STATE_INITIALIZED) {
            recorder.release(); "Microphone busy"
        }
        val maxSamples = rate * 20
        val pcm = ShortArray(maxSamples)
        var count = 0
        var voicedSamples = 0
        var lastVoiceAt = 0
        var noise = -1.0
        var previewBusy = false
        var lastPreviewAt = 0
        val model: Lazy<FreococoModel> = lazy { FreococoModel(context) }
        try {
            recorder.startRecording()
            post(VoiceEvent.Status("🎤 Listening… speak Burmese, tap mic to finish"))
            val chunk = ShortArray(rate / 40) // 25 ms
            val start = SystemClock.elapsedRealtime()
            while (!finish && count < maxSamples) {
                if (SystemClock.elapsedRealtime() - start > 21_000) break
                val read = recorder.read(chunk, 0, chunk.size, AudioRecord.READ_NON_BLOCKING)
                if (read < 0) break
                if (read == 0) { SystemClock.sleep(10); continue }
                val n = minOf(read, maxSamples - count)
                chunk.copyInto(pcm, count, 0, n)
                count += n
                // Energy VAD with adaptive noise floor (10 ms frames).
                var power = 0.0
                for (i in 0 until n) power += chunk[i].toDouble() * chunk[i]
                val rms = sqrt(power / n)
                val floor = minOf(rms, 600.0)
                noise = if (noise < 0) floor else noise + (floor - noise) * 0.05
                if (rms > maxOf(0.006 * 32768, noise * 2.2)) {
                    voicedSamples += n
                    lastVoiceAt = count
                }
                val hasSpeech = voicedSamples >= rate * 12 / 100
                // Auto-finish after ~1.7 s of silence following speech.
                if (hasSpeech && count - lastVoiceAt >= rate * 17 / 10) break
                if (!hasSpeech && count >= rate * 6) break
                // Draft preview roughly once a second.
                if (hasSpeech && !previewBusy && count - lastPreviewAt >= rate) {
                    lastPreviewAt = count
                    previewBusy = true
                    val snapshot = pcm.copyOf(count)
                    previewWorker.execute {
                        try {
                            val text = decode(model, snapshot)
                            if (text.isNotBlank() && !finish) post(VoiceEvent.Draft(text))
                        } catch (_: Throwable) {
                            // Preview is optional; final pass reports errors.
                        } finally {
                            previewBusy = false
                        }
                    }
                }
            }
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
        }
        if (voicedSamples < rate * 12 / 100 || count < rate * 45 / 100) {
            return VoiceEvent.Problem("စကားသံ မကြားရပါ — tap mic and speak a bit longer")
        }
        post(VoiceEvent.Status("🎤 Converting speech to text…"))
        // Wait for any preview decode, then run the final pass.
        previewWorker.submit { }.get()
        val text = decode(model, pcm.copyOf(count))
        if (model.isInitialized()) model.value.close()
        return if (text.isBlank()) {
            VoiceEvent.Problem("စကားသံ မကြားရပါ — please try again")
        } else {
            VoiceEvent.Result(text)
        }
    }

    private fun decode(model: Lazy<FreococoModel>, samples: ShortArray): String {
        val buffer = ByteBuffer.allocateDirect(samples.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        for (s in samples) buffer.put(s / 32768f)
        buffer.flip()
        return model.value.decode(buffer)
    }
}
