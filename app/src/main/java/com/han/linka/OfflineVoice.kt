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
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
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
/** Last voice outcome, persisted so Settings can show why voice failed. */
object VoiceDiag {
    private fun sp(context: Context) =
        context.getSharedPreferences("linka", Context.MODE_PRIVATE)
    fun record(context: Context, event: String) {
        val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
            .format(java.util.Date())
        sp(context).edit().putString("voice_last_event", "$time  $event").apply()
    }
    fun last(context: Context): String =
        sp(context).getString("voice_last_event", "") ?: ""
}

object VoiceModel {
    private const val BASE =
        "https://raw.githubusercontent.com/eimg/mboard/main/android/app/src/main/assets/speech/"
    const val MODEL_BYTES = 17_073_528L

    fun dir(context: Context): File = File(context.filesDir, "voice")
    fun modelFile(context: Context): File = File(dir(context), "speech.ort")
    fun vocabFile(context: Context): File = File(dir(context), "vocab.json")

    /** Strict: a partial/corrupt download must not count as installed,
     *  otherwise every mic tap fails inside ONNX with no way to retry. */
    fun isInstalled(context: Context): Boolean =
        modelFile(context).length() == MODEL_BYTES && vocabFile(context).length() > 1_000

    fun state(context: Context): String {
        val m = modelFile(context).length(); val v = vocabFile(context).length()
        return when {
            m == MODEL_BYTES && v > 1_000 -> "Downloaded ✓ (${m / 1_000_000} MB)"
            m == 0L && v == 0L -> "Not downloaded"
            else -> "Incomplete/corrupt (model $m of $MODEL_BYTES bytes) — download again"
        }
    }

    /** Load the ONNX session and decode silence: proves model + runtime work. */
    fun selfTest(context: Context): String {
        check(isInstalled(context)) { "model not downloaded (${state(context)})" }
        FreococoModel(context).use { model ->
            val buf = ByteBuffer.allocateDirect(16_000 * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer()
            buf.position(16_000); buf.flip()
            model.decode(buf)
        }
        return "Model loads and runs ✓"
    }

    fun delete(context: Context) {
        modelFile(context).delete()
        vocabFile(context).delete()
    }

    /** Downloads model + vocab; [progress] gets 0..100. Blocking: call off-main. */
    fun download(context: Context, progress: (Int) -> Unit) {
        dir(context).mkdirs()
        downloadFile(BASE + "vocab.json", vocabFile(context)) { }
        downloadFile(BASE + "speech.ort", modelFile(context), progress)
        check(isInstalled(context)) {
            "Model download incomplete (${state(context)})"
        }
        VoiceDiag.record(context, "Model download OK")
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
            dest.delete()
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

    private val sessionClosed = AtomicBoolean(false)
    // Close only this session; the OrtEnvironment is shared process-wide
    // and must never be closed here.
    override fun close() {
        if (sessionClosed.compareAndSet(false, true)) session.close()
    }
}

sealed interface VoiceEvent {
    data class Status(val text: String) : VoiceEvent
    data class Draft(val text: String) : VoiceEvent
    data class Result(val text: String) : VoiceEvent
    data class Problem(val text: String) : VoiceEvent
    data class Level(val level: Float) : VoiceEvent
}

/**
 * One offline dictation session: tap mic to start, tap again (or pause
 * ~1.7 s after speaking) to finish; max 20 s. Draft previews decode on a
 * second thread while recording continues.
 */
class OfflineVoice(
    private val context: Context,
    /** Non-null: transcribe with Gemini (English voice; Myanmar when the
     *  offline model is missing) instead of the on-device model. */
    private val gemini: GeminiVoice? = null,
    private val report: (VoiceEvent) -> Unit
) {
    data class GeminiVoice(val apiKey: String, val model: String, val language: String)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val previewWorker = Executors.newSingleThreadExecutor()
    @Volatile private var finish = false
    @Volatile private var cancelled = false
    private val closed = AtomicBoolean(false)
    private val running = AtomicBoolean(false)
    // Model creation/use/close serialized: preview thread may create or
    // decode while the worker finishes; close can never race either.
    private val model = LockedResource { FreococoModel(context) }

    val isRunning: Boolean get() = running.get()

    fun start() {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            report(VoiceEvent.Problem("Microphone permission needed"))
            return
        }
        if (gemini == null && !VoiceModel.isInstalled(context)) {
            report(VoiceEvent.Problem("Voice model not downloaded"))
            return
        }
        if (closed.get()) return
        if (!running.compareAndSet(false, true)) return
        finish = false
        cancelled = false
        model.reset()
        val submitted = tryExecute(worker) {
            val event = try {
                capture()
            } catch (e: SecurityException) {
                VoiceEvent.Problem("Microphone permission needed")
            } catch (e: Throwable) {
                VoiceDiag.record(context,
                    "Voice failed: ${e.javaClass.simpleName}: ${e.message}")
                VoiceEvent.Problem("Voice failed: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                running.set(false)
            }
            if (!cancelled) main.post { if (!cancelled) report(event) }
        }
        // close() won the race and shut the worker down first.
        if (!submitted) running.set(false)
    }

    fun stop() { finish = true }
    fun cancel() { cancelled = true; finish = true }

    /** Terminal cleanup: cancel capture and shut down both worker
     *  threads. Idempotent; a closed session cannot restart (the
     *  service creates a fresh OfflineVoice per mic tap). Without
     *  this, every voice session leaked two executor threads. */
    fun close() {
        if (!closed.compareAndSet(false, true)) return
        cancel()
        worker.shutdownNow()
        previewWorker.shutdownNow()
    }

    private fun post(event: VoiceEvent) {
        if (!cancelled) main.post { if (!cancelled) report(event) }
    }

    @SuppressLint("MissingPermission")
    private fun capture(): VoiceEvent {
        // Some devices only open the mic at 48 kHz; fall back and
        // downsample by averaging triples (same approach as MBoard).
        var recorder: AudioRecord? = null
        var rate = 16_000
        for (candidate in listOf(16_000, 48_000)) {
            val minBuf = AudioRecord.getMinBufferSize(
                candidate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT)
            if (minBuf <= 0) continue
            val rec = try {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION, candidate,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuf * 2, candidate / 2))
            } catch (_: IllegalArgumentException) { continue }
            if (rec.state == AudioRecord.STATE_INITIALIZED) {
                recorder = rec; rate = candidate; break
            }
            rec.release()
        }
        val recorder2 = recorder ?: error("Microphone busy or not supported")
        return captureWith(recorder2, rate)
    }

    private fun captureWith(recorder: AudioRecord, rate: Int): VoiceEvent {
        val maxSamples = rate * 20
        val pcm = ShortArray(maxSamples)
        var count = 0
        var voicedSamples = 0
        var lastVoiceAt = 0
        var noise = -1.0
        val previewBusy = AtomicBoolean(false)
        var lastPreviewAt = 0
        var peak = 0
        var run = 0
        var lastLevelAt = 0L
        val effects = mutableListOf<AutoCloseable>()
        try {
          try {
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                "Microphone did not start (another app may be using it)"
            }
            // Hardware AGC/noise suppression when the device offers them:
            // without gain, normal-volume speech reached the ASR model
            // far too quiet and only shouting worked.
            val session = recorder.audioSessionId
            // Keep references so every created effect is explicitly
            // released in the finally below (they hold native resources
            // tied to the audio session).
            if (AutomaticGainControl.isAvailable()) runCatching {
                AutomaticGainControl.create(session)?.let {
                    effects += AutoCloseable { it.release() }; it.enabled = true
                }
            }
            if (NoiseSuppressor.isAvailable()) runCatching {
                NoiseSuppressor.create(session)?.let {
                    effects += AutoCloseable { it.release() }; it.enabled = true
                }
            }
            if (AcousticEchoCanceler.isAvailable()) runCatching {
                AcousticEchoCanceler.create(session)?.let {
                    effects += AutoCloseable { it.release() }; it.enabled = true
                }
            }
            // Preload the model now so a broken model fails immediately,
            // not after the user has finished speaking.
            if (gemini == null) tryExecute(previewWorker) {
                try { model.preload() } catch (e: Throwable) {
                    post(VoiceEvent.Problem(
                        "Voice model failed to load: ${e.message ?: e.javaClass.simpleName} — " +
                        "Settings → Voice → download again"))
                    finish = true
                }
            }
            val chunk = ShortArray(rate / 40) // 25 ms
            val start = SystemClock.elapsedRealtime()
            while (!finish && count < maxSamples) {
                if (SystemClock.elapsedRealtime() - start > 21_000) break
                val read = recorder.read(chunk, 0, chunk.size, AudioRecord.READ_NON_BLOCKING)
                check(read >= 0) { "Microphone read error ($read)" }
                if (read == 0) { SystemClock.sleep(10); continue }
                val n = minOf(read, maxSamples - count)
                chunk.copyInto(pcm, count, 0, n)
                count += n
                // Energy VAD. Noise floor adapts ONLY on quiet frames:
                // adapting during speech raised the threshold above the
                // voice itself, so speech was never detected.
                var power = 0.0
                for (i in 0 until n) {
                    power += chunk[i].toDouble() * chunk[i]
                    val a = kotlin.math.abs(chunk[i].toInt())
                    if (a > peak) peak = a
                }
                val rms = sqrt(power / n)
                val nowMs = SystemClock.elapsedRealtime()
                if (nowMs - lastLevelAt >= 70) {
                    lastLevelAt = nowMs
                    post(VoiceEvent.Level(
                        (sqrt(rms / 1200.0)).toFloat().coerceIn(0f, 1f)))
                }
                if (noise < 0) noise = minOf(rms, 600.0)
                val active = rms > maxOf(55.0, noise * 1.45)
                if (active) {
                    run += n
                    // Confirm a run before crediting, so one transient
                    // click cannot count as speech.
                    if (run >= rate / 25) {
                        voicedSamples += if (run - n < rate / 25) run else n
                        lastVoiceAt = count
                    }
                } else {
                    run = 0
                    val floor = minOf(rms, 600.0)
                    noise += (floor - noise) * 0.08
                }
                val hasSpeech = voicedSamples >= rate * 12 / 100
                // Auto-finish after ~1.7 s of silence following speech.
                if (hasSpeech && count - lastVoiceAt >= rate * 17 / 10) break
                if (!hasSpeech && count >= rate * 6) break
                // Draft preview roughly once a second.
                if (gemini == null && hasSpeech && !previewBusy.get() && count - lastPreviewAt >= rate) {
                    lastPreviewAt = count
                    previewBusy.set(true)
                    val snapshot = downsample(pcm.copyOf(count), rate)
                    val submitted = tryExecute(previewWorker) {
                        try {
                            val text = decode(snapshot)
                            if (text.isNotBlank() && !finish) post(VoiceEvent.Draft(text))
                        } catch (_: Throwable) {
                            // Preview is optional; final pass reports errors.
                        } finally {
                            previewBusy.set(false)
                        }
                    }
                    if (!submitted) previewBusy.set(false)
                }
            }
          } finally {
            closeAllReverse(effects)
            runCatching { recorder.stop() }
            recorder.release()
          }
        // If VAD missed it but the mic clearly captured sound, decode
        // anyway instead of telling the user nothing was heard.
        val heardSound = voicedSamples >= rate * 12 / 100 || peak > 650
        if (!heardSound || count < rate * 45 / 100) {
            VoiceDiag.record(context,
                "No speech detected (peak=$peak, voiced=${voicedSamples * 1000 / rate}ms, rate=$rate)")
            return VoiceEvent.Problem(
                "စကားသံ မကြားရပါ — tap mic, speak closer/louder (peak $peak)")
        }
        runCatching { previewWorker.submit { }.get() }
        val samples16k = downsample(pcm.copyOf(count), rate)
        val text = if (gemini != null) {
            VoiceDiag.record(context,
                "Gemini voice transcribe (${gemini.language}, peak=$peak, rate=$rate)")
            when (val r = AiClient.transcribe(
                gemini.apiKey, gemini.model, wavBytes(samples16k), gemini.language)) {
                is AiClient.Result.Ok -> r.text
                is AiClient.Result.Error -> {
                    VoiceDiag.record(context, "Gemini voice failed: ${r.message}")
                    return VoiceEvent.Problem(r.message)
                }
            }
        } else {
            decode(samples16k)
        }
        VoiceDiag.record(context,
            if (text.isBlank()) "Decoded empty (peak=$peak, rate=$rate)"
            else "Voice OK: ${text.take(40)}")
        return if (text.isBlank()) {
            VoiceEvent.Problem("စကားသံ မကြားရပါ — please try again")
        } else {
            VoiceEvent.Result(text)
        }
        } finally {
            // Deterministic model cleanup on every path: success,
            // no-speech early return, Gemini error, cancellation and
            // decode exceptions. LockedResource serializes this with
            // any in-flight preview creation/decode, and is a no-op
            // if the model was never created.
            runCatching { model.close() }
        }
    }

    private fun downsample(samples: ShortArray, rate: Int): ShortArray {
        if (rate == 16_000) return samples
        val stride = rate / 16_000
        return ShortArray(samples.size / stride) { i ->
            var sum = 0
            for (j in 0 until stride) sum += samples[i * stride + j]
            (sum / stride).toShort()
        }
    }

    /** 16 kHz mono 16-bit WAV with the same peak normalization as ASR. */
    private fun wavBytes(samples: ShortArray): ByteArray {
        var peakAbs = 0
        for (s in samples) {
            val a = kotlin.math.abs(s.toInt())
            if (a > peakAbs) peakAbs = a
        }
        val gain = if (peakAbs in 200 until 26000)
            minOf(26000f / peakAbs, 14f) else 1f
        val dataSize = samples.size * 2
        val out = java.io.ByteArrayOutputStream(44 + dataSize)
        fun ascii(t: String) = out.write(t.toByteArray(Charsets.US_ASCII))
        fun u32(v: Int) { for (i in 0..3) out.write(v shr (8 * i) and 0xFF) }
        fun u16(v: Int) { for (i in 0..1) out.write(v shr (8 * i) and 0xFF) }
        ascii("RIFF"); u32(36 + dataSize); ascii("WAVE")
        ascii("fmt "); u32(16); u16(1); u16(1)
        u32(16_000); u32(32_000); u16(2); u16(16)
        ascii("data"); u32(dataSize)
        for (s in samples) {
            val v = (s * gain).toInt().coerceIn(-32768, 32767)
            out.write(v and 0xFF); out.write(v shr 8 and 0xFF)
        }
        return out.toByteArray()
    }

    private fun decode(samples: ShortArray): String {
        val padded = if (samples.size < 7_200) samples.copyOf(7_200) else samples
        val buffer = ByteBuffer.allocateDirect(padded.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        // Peak-normalize before ASR: quiet speech is amplified toward
        // full scale (capped, so silence/noise is not blown up), loud
        // speech is left alone. This is the main fix for "must shout".
        var peakAbs = 0
        for (s in padded) {
            val a = kotlin.math.abs(s.toInt())
            if (a > peakAbs) peakAbs = a
        }
        val gain = if (peakAbs in 200 until 26000)
            minOf(26000f / peakAbs, 14f) else 1f
        for (s in padded) buffer.put((s * gain / 32768f).coerceIn(-1f, 1f))
        buffer.flip()
        return model.use { it.decode(buffer) }
    }
}
