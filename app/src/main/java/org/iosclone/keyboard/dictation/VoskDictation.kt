package org.iosclone.keyboard.dictation

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File

/**
 * Lightweight offline-safe Vosk facade.
 * Jboard removes the 10 MB bundled libvosk.so and uses Android's built-in System SpeechRecognizer
 * (supporting en-US, vi-VN, ko-KR without requiring INTERNET permission on Jboard).
 */
object VoskModels {
    data class Info(val url: String, val sizeMb: Int)

    @Volatile var preferHighAccuracy: Boolean = false

    fun langOf(locale: String) = locale.substringBefore('_').substringBefore('-').lowercase()
    fun hasHighAccuracy(@Suppress("UNUSED_PARAMETER") locale: String) = false
    fun info(@Suppress("UNUSED_PARAMETER") locale: String): Info? = null
    fun dir(context: Context, locale: String) = File(context.filesDir, "vosk/${langOf(locale)}")
    fun modelRoot(@Suppress("UNUSED_PARAMETER") context: Context, @Suppress("UNUSED_PARAMETER") locale: String): File? = null
    fun isReady(@Suppress("UNUSED_PARAMETER") context: Context, @Suppress("UNUSED_PARAMETER") locale: String) = false
    fun delete(context: Context, locale: String) { dir(context, locale).deleteRecursively() }
    fun download(
        @Suppress("UNUSED_PARAMETER") context: Context,
        @Suppress("UNUSED_PARAMETER") locale: String,
        @Suppress("UNUSED_PARAMETER") onProgress: (Int) -> Unit = {}
    ): Boolean = false
}

class VoskSession(
    @Suppress("UNUSED_PARAMETER") private val context: Context,
    @Suppress("UNUSED_PARAMETER") private val locale: String,
    @Suppress("UNUSED_PARAMETER") private val onPartial: (String) -> Unit,
    @Suppress("UNUSED_PARAMETER") private val onFinal: (String) -> Unit,
    private val onError: (String) -> Unit,
    @Suppress("UNUSED_PARAMETER") private val onReady: () -> Unit
) {
    private val main = Handler(Looper.getMainLooper())

    fun start() {
        main.post { onError("System speech recognition is used in Jboard") }
    }

    fun stop() {}

    companion object {
        fun clearCache() {}
        fun release() {}
    }
}
