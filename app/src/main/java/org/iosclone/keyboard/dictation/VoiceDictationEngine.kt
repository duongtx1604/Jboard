package org.iosclone.keyboard.dictation

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.content.ContextCompat
import java.util.Locale

/**
 * Dictation powered by Android's System [SpeechRecognizer] (with optional pre-installed
 * offline Vosk fallback).
 *
 * System [SpeechRecognizer] runs inside the device's speech service (Google Speech Services
 * or Samsung Voice Input) and supports `en-US`, `vi-VN`, and `ko-KR` cleanly without
 * requiring Jboard itself to declare or hold the `INTERNET` permission.
 *
 * Text goes through [DictationCommandProcessor] (iOS punctuation / formatting
 * commands). Dictation stops on mic tap, "stop dictation", or 30 s of silence.
 */
class VoiceDictationEngine(private val context: Context) {

    enum class Engine { AUTO, OFFLINE, GOOGLE }
    enum class VoiceCommand { DELETE_LAST_WORD, SELECT_ALL, CLEAR_ALL, NEW_LINE, NEW_PARAGRAPH, STOP }

    private val tag = "VoiceDictation"
    private val main = Handler(Looper.getMainLooper())
    private var locale = LOCALE_EN_US
    private var speechRecognizer: SpeechRecognizer? = null
    private var vosk: VoskSession? = null
    private val commandProcessor = DictationCommandProcessor()
    private var lastSpeechAt = 0L

    var isDictationActive = false
        private set

    /** Normalized BCP-47 locale currently targeted by dictation (e.g. `en-US`, `vi-VN`, `ko-KR`). */
    val activeLocale: String
        get() = locale

    /** Which engine the user picked (Settings › Dictation › Engine). */
    var enginePreference: () -> Engine = { Engine.AUTO }
    var textBeforeProvider: (() -> String)? = null
    var autoCapitalize = true

    var onTextRecognized: ((String) -> Unit)? = null
    var onPartialTextRecognized: ((String) -> Unit)? = null
    var onCommandRecognized: ((VoiceCommand) -> Unit)? = null
    var onDictationStateChanged: ((Boolean) -> Unit)? = null
    var onStatusChanged: ((String) -> Unit)? = null
    var onPermissionNeeded: (() -> Unit)? = null
    /** No engine can run; [message] explains what to do (e.g. download the offline model). */
    var onUnavailable: ((String) -> Unit)? = null

    private val spokenEmojis = mapOf(
        "smile emoji" to "😊", "smiley emoji" to "😊", "heart emoji" to "❤️", "love emoji" to "❤️",
        "laughing emoji" to "😂", "crying laughing emoji" to "😂", "fire emoji" to "🔥", "thumbs up emoji" to "👍",
        "thumbs down emoji" to "👎", "crying emoji" to "😭", "skull emoji" to "💀", "star emoji" to "⭐",
        "party emoji" to "🎉", "rocket emoji" to "🚀", "pray emoji" to "🙏", "eyes emoji" to "👀"
    )

    fun hasAudioPermission() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** System SpeechRecognizer runs in the OS speech service; Jboard never needs INTERNET. */
    fun requiresInternetPermission(): Boolean = false

    fun googleAvailable(): Boolean = try { SpeechRecognizer.isRecognitionAvailable(context) } catch (_: Throwable) { false }

    /**
     * Engine that would run right now for [localeCode], or null when none can.
     * In [Engine.AUTO], prefers Android's System [SpeechRecognizer] (`Engine.GOOGLE`) so
     * `en-US`, `vi-VN`, and `ko-KR` work cleanly with zero INTERNET permission in Jboard.
     */
    fun resolveEngine(localeCode: String): Engine? {
        val normalized = normalizeLocale(localeCode)
        val systemReady = googleAvailable()
        val offlineReady = VoskModels.isReady(context, normalized)
        return when (enginePreference()) {
            Engine.OFFLINE -> if (offlineReady) Engine.OFFLINE else null
            Engine.GOOGLE -> if (systemReady) Engine.GOOGLE else null
            Engine.AUTO -> when {
                systemReady -> Engine.GOOGLE
                offlineReady -> Engine.OFFLINE
                else -> null
            }
        }
    }

    /** Builds the System [SpeechRecognizer] intent for [localeCode] (`en-US`, `vi-VN`, `ko-KR`). */
    fun buildRecognitionIntent(localeCode: String): Intent {
        val normalized = normalizeLocale(localeCode)
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, normalized)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, normalized)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
    }

    fun startListening(localeCode: String = LOCALE_EN_US) {
        locale = normalizeLocale(localeCode)
        if (!hasAudioPermission()) { onPermissionNeeded?.invoke(); return }
        val engine = resolveEngine(locale)
        if (engine == null) {
            onUnavailable?.invoke(
                "System speech recognition is unavailable for $locale. Enable Google Speech Services or Samsung Voice Input in Android Settings."
            )
            return
        }
        isDictationActive = true
        commandProcessor.reset()
        noteSpeech()
        onDictationStateChanged?.invoke(true)
        onStatusChanged?.invoke(if (engine == Engine.OFFLINE) "Loading…" else "Listening…")
        if (engine == Engine.OFFLINE) startVosk() else startGoogle()
    }

    fun stopListening() {
        val wasActive = isDictationActive
        isDictationActive = false
        main.removeCallbacksAndMessages(null)
        vosk?.stop(); vosk = null
        try { speechRecognizer?.cancel() } catch (_: Exception) {}
        if (wasActive) onDictationStateChanged?.invoke(false)
    }

    fun destroy() {
        stopListening()
        try { speechRecognizer?.destroy() } catch (_: Exception) {}
        speechRecognizer = null
        VoskSession.release()
    }

    // ------------------------------------------------------------------ Vosk

    private fun startVosk() {
        vosk = VoskSession(
            context, locale,
            onPartial = { if (isDictationActive) { noteSpeech(); onPartialTextRecognized?.invoke(it) } },
            onFinal = { if (isDictationActive) processDictatedSpeech(it) },
            onError = { msg -> fail(msg) },
            onReady = { if (isDictationActive) onStatusChanged?.invoke("Listening…") }
        ).also { it.start() }
    }

    // ------------------------------------------------------------------ Google

    private fun startGoogle() {
        if (!isDictationActive) return
        if (silentTooLong()) { silenceStop.run(); return }
        try {
            if (speechRecognizer == null) {
                // The standard recognizer (cloud or on-device, the phone decides). Forcing the
                // on-device one fails silently on phones without its language pack.
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
                speechRecognizer?.setRecognitionListener(listener)
            }
            val intent = buildRecognitionIntent(locale)
            speechRecognizer?.startListening(intent)
        } catch (e: Exception) {
            Log.e(tag, "System SpeechRecognizer failed to start", e)
            fallbackOrFail("Speech service couldn’t start")
        }
    }

    private fun restartGoogle(delay: Long) = main.postDelayed({ if (isDictationActive) startGoogle() }, delay)

    /** System SpeechRecognizer failed: switch to a pre-installed local Vosk model if present. */
    private fun fallbackOrFail(reason: String) {
        if (VoskModels.isReady(context, locale) && enginePreference() != Engine.GOOGLE) {
            try { speechRecognizer?.cancel() } catch (_: Exception) {}
            onStatusChanged?.invoke("Loading…")
            startVosk()
        } else {
            fail(reason)
        }
    }

    private fun fail(message: String) {
        stopListening()
        onUnavailable?.invoke(message)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) { onStatusChanged?.invoke("Listening…") }
        override fun onBeginningOfSpeech() { noteSpeech() }
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            val p = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (!p.isNullOrBlank()) { noteSpeech(); onPartialTextRecognized?.invoke(p) }
        }

        override fun onResults(results: Bundle?) {
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (!text.isNullOrBlank()) processDictatedSpeech(text)
            restartGoogle(100) // continuous dictation
        }

        override fun onError(error: Int) {
            if (!isDictationActive) return
            Log.w(tag, "SpeechRecognizer error $error")
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> restartGoogle(150)
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> { try { speechRecognizer?.cancel() } catch (_: Exception) {}; restartGoogle(400) }
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> { stopListening(); onPermissionNeeded?.invoke() }
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER ->
                    fallbackOrFail("No connection to the speech service")
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                    fallbackOrFail("The speech service doesn’t support this language here")
                SpeechRecognizer.ERROR_AUDIO -> fail("The microphone is busy or unavailable")
                else -> fallbackOrFail("The speech service stopped (error $error)")
            }
        }
    }

    // ------------------------------------------------------------------ text

    private fun processDictatedSpeech(rawText: String) {
        noteSpeech()
        // Editing commands can come inside a phrase ("see you soon delete word"): the words
        // before are typed, then the command runs, then the rest is typed.
        var rest = rawText
        while (true) {
            val m = EDIT_COMMAND.find(rest) ?: break
            val before = rest.substring(0, m.range.first).trim()
            if (before.isNotEmpty()) typeDictated(before)
            else textBeforeProvider?.invoke() // clears the live (spoken-so-far) words first
            val cmd = m.value.lowercase().replace(Regex("\\s+"), " ")
            onCommandRecognized?.invoke(when {
                cmd.startsWith("select") -> VoiceCommand.SELECT_ALL
                cmd.startsWith("clear") || cmd == "delete all" || cmd == "delete everything" -> VoiceCommand.CLEAR_ALL
                else -> VoiceCommand.DELETE_LAST_WORD
            })
            rest = rest.substring(m.range.last + 1).trim()
        }
        if (rest.isNotBlank()) typeDictated(rest)
    }

    /** Tests: as if the recognizer finished a phrase. */
    fun speakForTest(text: String) = processDictatedSpeech(text)

    private fun typeDictated(rawText: String) {
        var text = rawText
        for ((phrase, emoji) in spokenEmojis) text = text.replace(Regex("\\b$phrase\\b", RegexOption.IGNORE_CASE), emoji)
        val out = commandProcessor.process(text, textBeforeProvider?.invoke() ?: "", autoCapitalize)
        if (out.text.isNotEmpty()) onTextRecognized?.invoke(out.text)
        if (out.stop) {
            onCommandRecognized?.invoke(VoiceCommand.STOP)
            stopListening()
        }
    }

    private fun noteSpeech() {
        lastSpeechAt = SystemClock.elapsedRealtime()
        main.removeCallbacks(silenceStop)
        main.postDelayed(silenceStop, SILENCE_TIMEOUT_MS)
    }

    private val silenceStop = Runnable {
        if (isDictationActive) {
            onCommandRecognized?.invoke(VoiceCommand.STOP)
            stopListening()
        }
    }

    private fun silentTooLong() = SystemClock.elapsedRealtime() - lastSpeechAt >= SILENCE_TIMEOUT_MS

    companion object {
        const val LOCALE_EN_US = "en-US"
        const val LOCALE_VI_VN = "vi-VN"
        const val LOCALE_KO_KR = "ko-KR"

        val SUPPORTED_LOCALES = setOf(LOCALE_EN_US, LOCALE_VI_VN, LOCALE_KO_KR)

        /**
         * Normalizes keyboard language names or locale tags (`QWERTY`, `VIETNAMESE`, `KOREAN`,
         * `en_US`, `vi_VN`, `ko_KR`, etc.) into canonical BCP-47 tags for [SpeechRecognizer].
         */
        fun normalizeLocale(localeOrLanguage: String): String {
            val trimmed = localeOrLanguage.trim()
            if (trimmed.isEmpty()) return LOCALE_EN_US
            return when (trimmed.uppercase(Locale.ROOT).replace('_', '-')) {
                "QWERTY", "EN", "EN-US", "ENGLISH" -> LOCALE_EN_US
                "VIETNAMESE", "VI", "VI-VN" -> LOCALE_VI_VN
                "KOREAN", "KO", "KO-KR" -> LOCALE_KO_KR
                else -> trimmed.replace('_', '-')
            }
        }

        private val EDIT_COMMAND = Regex("""(?i)\b(delete (?:the )?(?:last )?word|delete that|select all|clear all|delete all|delete everything)\b""")

        /** iOS stops dictation after 30 seconds of silence. */
        const val SILENCE_TIMEOUT_MS = 30_000L
    }
}
