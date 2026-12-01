package org.iosclone.keyboard.dictation

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Offline speech recognition with Vosk (https://alphacephei.com/vosk, Apache 2.0):
 * Kaldi-based models of ~40 MB per language that run fully on the phone, no Google
 * services or internet needed once the model is downloaded.
 */
object VoskModels {
    data class Info(val url: String, val sizeMb: Int)

    /** Small mobile models published by Alpha Cephei. */
    private val models = mapOf(
        "en" to Info("https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip", 40),
        "es" to Info("https://alphacephei.com/vosk/models/vosk-model-small-es-0.42.zip", 39),
        "fr" to Info("https://alphacephei.com/vosk/models/vosk-model-small-fr-0.22.zip", 41),
        "de" to Info("https://alphacephei.com/vosk/models/vosk-model-small-de-0.15.zip", 45),
        "ru" to Info("https://alphacephei.com/vosk/models/vosk-model-small-ru-0.22.zip", 45),
        "hi" to Info("https://alphacephei.com/vosk/models/vosk-model-small-hi-0.22.zip", 42),
        "ja" to Info("https://alphacephei.com/vosk/models/vosk-model-small-ja-0.22.zip", 48),
        "ko" to Info("https://alphacephei.com/vosk/models/vosk-model-small-ko-0.22.zip", 82),
        "zh" to Info("https://alphacephei.com/vosk/models/vosk-model-small-cn-0.22.zip", 42),
        "it" to Info("https://alphacephei.com/vosk/models/vosk-model-small-it-0.22.zip", 48),
        "pt" to Info("https://alphacephei.com/vosk/models/vosk-model-small-pt-0.3.zip", 31),
        "nl" to Info("https://alphacephei.com/vosk/models/vosk-model-small-nl-0.22.zip", 39),
        "pl" to Info("https://alphacephei.com/vosk/models/vosk-model-small-pl-0.22.zip", 51),
        "tr" to Info("https://alphacephei.com/vosk/models/vosk-model-small-tr-0.3.zip", 35),
        "uk" to Info("https://alphacephei.com/vosk/models/vosk-model-small-uk-v3-nano.zip", 74)
    )

    /** Larger, more accurate models (more storage and memory). */
    private val highAccuracy = mapOf(
        "en" to Info("https://alphacephei.com/vosk/models/vosk-model-en-us-0.22-lgraph.zip", 128)
    )

    /** Set from Settings: use the high-accuracy model where one exists. */
    @Volatile var preferHighAccuracy: Boolean = false

    fun langOf(locale: String) = locale.substringBefore('_').substringBefore('-').lowercase()
    fun hasHighAccuracy(locale: String) = highAccuracy.containsKey(langOf(locale))
    private fun useHq(locale: String) = preferHighAccuracy && hasHighAccuracy(locale)
    fun info(locale: String): Info? = if (useHq(locale)) highAccuracy[langOf(locale)] else models[langOf(locale)]

    fun dir(context: Context, locale: String) =
        File(context.filesDir, "vosk/${langOf(locale)}${if (useHq(locale)) "-hq" else ""}")

    /** Folder that actually holds the model (zip files contain one top-level folder). */
    fun modelRoot(context: Context, locale: String): File? {
        val d = dir(context, locale)
        if (!d.isDirectory) return null
        if (File(d, "am").exists() || File(d, "conf").exists()) return d
        return d.listFiles()?.firstOrNull { File(it, "am").exists() || File(it, "conf").exists() }
    }

    fun isReady(context: Context, locale: String) = modelRoot(context, locale) != null

    fun delete(context: Context, locale: String) { dir(context, locale).deleteRecursively() }

    /** Downloads and unpacks the model for [locale]. Blocking; call off the main thread. */
    fun download(context: Context, locale: String, onProgress: (Int) -> Unit = {}): Boolean {
        val info = info(locale) ?: return false
        val target = dir(context, locale)
        val tmp = File(target.parentFile, "${target.name}.part").apply { deleteRecursively(); mkdirs() }
        return try {
            var conn = URL(info.url).openConnection() as HttpURLConnection
            var redirects = 0
            while (conn.responseCode in 300..399 && redirects++ < 5) {
                val next = conn.getHeaderField("Location") ?: break
                conn.disconnect()
                conn = URL(URL(info.url), next).openConnection() as HttpURLConnection
            }
            if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: (info.sizeMb * 1_000_000L)
            var read = 0L
            var lastPct = -1
            val counting = object : java.io.FilterInputStream(conn.inputStream) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    val n = super.read(b, off, len)
                    if (n > 0) {
                        read += n
                        val pct = (read * 100 / total).toInt().coerceAtMost(99)
                        if (pct != lastPct) { lastPct = pct; onProgress(pct) }
                    }
                    return n
                }
            }
            ZipInputStream(counting.buffered(64 * 1024)).use { zip ->
                val base = tmp.canonicalPath
                while (true) {
                    val e = zip.nextEntry ?: break
                    val out = File(tmp, e.name)
                    if (!out.canonicalPath.startsWith(base)) continue // zip-slip guard
                    if (e.isDirectory) out.mkdirs() else { out.parentFile?.mkdirs(); out.outputStream().use { zip.copyTo(it) } }
                }
            }
            target.deleteRecursively()
            if (!tmp.renameTo(target)) error("could not move model")
            onProgress(100)
            isReady(context, locale)
        } catch (e: Exception) {
            Log.e("VoskModels", "Model download failed", e)
            tmp.deleteRecursively()
            false
        }
    }
}

/**
 * Feeds 16 kHz mono PCM into a Vosk recognizer and reports partial / final text.
 * No Android dependencies, so it is tested on the JVM with real audio.
 */
class VoskStream(model: Model, sampleRate: Float = 16_000f) : AutoCloseable {
    private val recognizer = Recognizer(model, sampleRate)

    sealed class Event {
        data class Partial(val text: String) : Event()
        data class Final(val text: String) : Event()
    }

    fun feed(pcm: ByteArray, len: Int): Event? =
        if (recognizer.acceptWaveForm(pcm, len)) {
            JSONObject(recognizer.result).optString("text").takeIf { it.isNotBlank() }?.let { Event.Final(it) }
        } else {
            JSONObject(recognizer.partialResult).optString("partial").takeIf { it.isNotBlank() }?.let { Event.Partial(it) }
        }

    /** Flushes whatever was said last. */
    fun finish(): String = JSONObject(recognizer.finalResult).optString("text")

    override fun close() = recognizer.close()
}

/**
 * Records from the microphone on a background thread while dictation is on and streams
 * it through [VoskStream]. Callbacks arrive on the main thread.
 */
class VoskSession(
    private val context: Context,
    private val locale: String,
    private val onPartial: (String) -> Unit,
    private val onFinal: (String) -> Unit,
    private val onError: (String) -> Unit,
    private val onReady: () -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = false
    private var thread: Thread? = null

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "vosk-dictation").apply { start() }
    }

    fun stop() {
        running = false
        thread?.interrupt()
        thread = null
    }

    @SuppressLint("MissingPermission")
    private fun loop() {
        var record: AudioRecord? = null
        try {
            val root = VoskModels.modelRoot(context, locale) ?: run { post { onError("Offline voice model not downloaded") }; return }
            val model = cachedModel(root)
            VoskStream(model).use { stream ->
                val rate = 16_000
                val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                record = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, 8192))
                if (record!!.state != AudioRecord.STATE_INITIALIZED) { post { onError("Microphone is busy or unavailable") }; return }
                record!!.startRecording()
                post { onReady() }
                val buf = ByteArray(4096)
                while (running) {
                    val n = record!!.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    when (val e = stream.feed(buf, n)) {
                        is VoskStream.Event.Partial -> post { onPartial(e.text) }
                        is VoskStream.Event.Final -> post { onFinal(e.text) }
                        null -> Unit
                    }
                }
                val last = stream.finish()
                if (last.isNotBlank()) post { onFinal(last) }
            }
        } catch (t: Throwable) {
            Log.e("VoskSession", "Dictation failed", t)
            post { onError("Offline dictation failed: ${t.message}") }
        } finally {
            try { record?.stop() } catch (_: Exception) {}
            record?.release()
        }
    }

    private fun post(r: () -> Unit) = main.post { r() }

    companion object {
        // Keep one model loaded (~40-60 MB) while the keyboard process lives; loading
        // takes a second, so re-using it makes the mic start instantly next time.
        private var model: Model? = null
        private var modelPath: String? = null

        @Synchronized
        fun cachedModel(root: File): Model {
            if (modelPath != root.absolutePath) {
                model?.close()
                model = Model(root.absolutePath)
                modelPath = root.absolutePath
            }
            return model!!
        }

        /** Frees the model (keyboard closed for good / memory pressure). */
        @Synchronized
        fun release() { model?.close(); model = null; modelPath = null }
    }
}
