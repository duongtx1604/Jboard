package com.jboard.keyboard.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.SoundEffectConstants
import android.view.View
import com.jboard.keyboard.R

/**
 * Ultra-low latency Audio and Haptic feedback pipeline mimicking the Apple Taptic Engine.
 * Fully optimized for Nothing OS (Nothing Phone), Samsung One UI, and Pixel haptic engines.
 */
class AudioHapticFeedback(private val context: Context) {

    private val tag = "AudioHapticFeedback"

    private var soundPool: SoundPool? = null

    /**
     * Key clicks are played here, not on the keyboard's main thread: SoundPool.play is a
     * synchronous binder call into audioserver (~4 ms each on the S20), which used to block every
     * key press (S20 trace: 6 ms of each touch event's main-thread time). SoundPool is thread-safe.
     */
    private val audioThread by lazy {
        android.os.HandlerThread("jboard-audio", android.os.Process.THREAD_PRIORITY_URGENT_AUDIO).also { it.start() }
    }
    private val audioHandler by lazy { android.os.Handler(audioThread.looper) }

    /** Tests (Robolectric): play inline so results stay deterministic. */
    internal var playOnCallerThread: Boolean = "robolectric".equals(Build.FINGERPRINT, ignoreCase = true)
    private var standardSoundId: Int = 0
    private var deleteSoundId: Int = 0
    private var returnSoundId: Int = 0
    private val loadedSoundIds = java.util.Collections.synchronizedSet(mutableSetOf<Int>())

    /** Optional sound packs (made by tools/make_key_sounds.py): key, delete, return. */
    private val packRes: Map<String, IntArray> = mapOf(
        "soft" to intArrayOf(R.raw.sp_soft_click, R.raw.sp_soft_delete, R.raw.sp_soft_return),
        "typewriter" to intArrayOf(R.raw.sp_typewriter_click, R.raw.sp_typewriter_delete, R.raw.sp_typewriter_return),
        "mechanical" to intArrayOf(R.raw.sp_mechanical_click, R.raw.sp_mechanical_delete, R.raw.sp_mechanical_return),
        "bubble" to intArrayOf(R.raw.sp_bubble_click, R.raw.sp_bubble_delete, R.raw.sp_bubble_return),
    )
    private val packIds = HashMap<String, IntArray>()

    /** "ios" (the built-in clicks) or one of [packRes]; loaded on first use. */
    var soundPack: String = "ios"
        set(value) { field = value; ensurePack(value) }

    /** "ios", "crisp", "soft", "strong" or "double". */
    var hapticPattern: String = "ios"
    /** Vibration Pattern "Custom": pulse length in ms (Settings slider). */
    var customPulseMs: Int = 14

    private fun ensurePack(name: String) {
        val res = packRes[name] ?: return
        val pool = soundPool ?: return
        if (packIds.containsKey(name)) return
        try { packIds[name] = IntArray(3) { pool.load(context, res[it], 1) } } catch (e: Exception) { Log.w(tag, "Sound pack $name failed", e) }
    }

    private val vibrator: Vibrator? by lazy {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vibratorManager?.defaultVibrator ?: (context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        } catch (e: Exception) {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private val audioManager: AudioManager? by lazy {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    init {
        initializeAudio()
    }

    /**
     * Key clicks play on the media stream (so they work with system "Touch sounds" off), which
     * Android does not mute in Vibrate or Silent mode. Follow the phone's ringer switch like the
     * stock keyboards: no click sounds unless the ringer is Normal. Vibration still follows the
     * keyboard's own Vibration setting. Cached briefly: getRingerMode is a binder call.
     */
    @Volatile private var ringerCheckedAt = 0L
    @Volatile private var ringerAllowsSound = true

    internal fun ringerAllowsSound(): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        if (ringerCheckedAt == 0L || now - ringerCheckedAt > 1000L) {
            ringerAllowsSound = try {
                audioManager?.ringerMode?.let { it == AudioManager.RINGER_MODE_NORMAL } ?: true
            } catch (_: Exception) { true }
            ringerCheckedAt = now
        }
        return ringerAllowsSound
    }

    /** Tests: forget the cached ringer mode. */
    internal fun resetRingerCacheForTest() { ringerCheckedAt = 0L }

    private fun initializeAudio() {
        try {
            // USAGE_MEDIA routes through STREAM_MUSIC, ensuring clicks play even when system UI "Touch sounds" is off
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            soundPool = SoundPool.Builder()
                .setMaxStreams(12)
                .setAudioAttributes(attributes)
                .build().apply {
                    setOnLoadCompleteListener { _, sampleId, status ->
                        if (status == 0) {
                            loadedSoundIds.add(sampleId)
                        }
                    }
                }

            loadSounds()
        } catch (e: Exception) {
            Log.e(tag, "Failed to initialize SoundPool", e)
        }
    }

    private fun loadSounds() {
        val pool = soundPool ?: return

        try {
            // Direct static R.raw reference to guarantee fast loading without reflection
            standardSoundId = pool.load(context, R.raw.key_click, 1)
            deleteSoundId = pool.load(context, R.raw.key_delete, 1)
            returnSoundId = pool.load(context, R.raw.key_return, 1)
        } catch (e: Exception) {
            Log.w(tag, "Failed to load audio from raw resources: ${e.message}")
            try {
                val clickFd = context.assets.openFd("sounds/key_click.wav")
                standardSoundId = pool.load(clickFd, 1)
                val deleteFd = context.assets.openFd("sounds/key_delete.wav")
                deleteSoundId = pool.load(deleteFd, 1)
                val returnFd = context.assets.openFd("sounds/key_return.wav")
                returnSoundId = pool.load(returnFd, 1)
            } catch (e2: Exception) {
                Log.w(tag, "Failed to load audio from assets: ${e2.message}")
            }
        }
    }

    /**
     * Plays authentic iOS keystroke sound with low-latency SoundPool, View, or AudioManager.
     */
    fun playKeystrokeSound(type: SoundType, enabled: Boolean, volumePercent: Int, view: View? = null, respectRinger: Boolean = true) {
        if (!enabled || volumePercent <= 0) return
        if (respectRinger && !ringerAllowsSound()) return

        val pool = soundPool
        val volume = (volumePercent.coerceIn(1, 100) / 100f)

        val idx = when (type) { SoundType.STANDARD -> 0; SoundType.DELETE -> 1; SoundType.RETURN_SPACE -> 2 }
        // The chosen pack once it has loaded, else the built-in iOS clicks.
        val packId = packIds[soundPack]?.get(idx)?.takeIf { it != 0 && it in loadedSoundIds }
        val soundId = packId ?: when (type) {
            SoundType.STANDARD -> standardSoundId
            SoundType.DELETE -> deleteSoundId
            SoundType.RETURN_SPACE -> returnSoundId
        }

        var played = false
        if (pool != null && soundId != 0) {
            if (!playOnCallerThread) {
                audioHandler.post {
                    // Released meanwhile (keyboard closing): nothing to play.
                    if (soundPool === pool) try { pool.play(soundId, volume, volume, 1, 0, 1.0f) } catch (_: Exception) {}
                }
                return
            }
            try {
                val streamId = pool.play(soundId, volume, volume, 1, 0, 1.0f)
                if (streamId != 0) played = true
            } catch (e: Exception) {
                played = false
            }
        }

        if (!played) {
            // View sound effect fallback
            try {
                view?.playSoundEffect(SoundEffectConstants.CLICK)
            } catch (ignored: Exception) {}

            // AudioManager fallback
            try {
                val effect = when (type) {
                    SoundType.STANDARD -> AudioManager.FX_KEYPRESS_STANDARD
                    SoundType.DELETE -> AudioManager.FX_KEYPRESS_DELETE
                    SoundType.RETURN_SPACE -> AudioManager.FX_KEYPRESS_RETURN
                }
                audioManager?.playSoundEffect(effect, volume)
            } catch (ignored: Exception) {}
        }
    }

    /**
     * Replicates the Apple Taptic Engine micro-click tactile sensation.
     * Calibrated specifically for Nothing OS AAC LRA motors, Pixel, and Galaxy haptic hardware.
     */
    fun performHapticFeedback(type: SoundType, enabled: Boolean, intensityPercent: Int, view: View? = null) {
        if (!enabled || intensityPercent <= 0) return
        // One pulse per key. The standard predefined effects (click, tick, heavy click, double
        // click) are what phone makers tune for their own motors, so they work on Xiaomi,
        // Samsung, Pixel… alike; the finer "primitives" are reported but play weakly or not at
        // all on some phones. A short one-shot pulse is the fallback.
        val vib = vibrator
        if (vib != null && vib.hasVibrator()) {
            try {
                val scale = intensityPercent.coerceIn(1, 100) / 100f
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    // Soft: an even gentler pulse than iOS's tick where the motor can do it.
                    if (hapticPattern == "soft" && vib.hasAmplitudeControl()) { vib.vibrate(oneShotFor(vib, type, scale)); return }
                    // Custom: exactly the pulse the user set (length + intensity), no predefined effect.
                    if (hapticPattern == "custom") { vib.vibrate(oneShotFor(vib, type, scale)); return }
                    val id = effectFor(type, scale)
                    if (effectSupported(vib, id)) { vib.vibrate(VibrationEffect.createPredefined(id)); return }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) { vib.vibrate(oneShotFor(vib, type, scale)); return }
                @Suppress("DEPRECATION") vib.vibrate(12L)
                return
            } catch (e: Exception) {
                Log.w(tag, "Vibration failed, falling back to view haptics", e)
            }
        }
        // Fallback: system keyboard haptic via the view.
        if (view != null) {
            try {
                val flag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                } else {
                    HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                }
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, flag)
            } catch (ignored: Exception) {}
        }
    }

    /** The predefined effect for the chosen Vibration Pattern. */
    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun effectFor(type: SoundType, scale: Float): Int = when (hapticPattern) {
        "crisp" -> VibrationEffect.EFFECT_CLICK
        "soft" -> VibrationEffect.EFFECT_TICK
        "strong" -> VibrationEffect.EFFECT_HEAVY_CLICK
        "double" -> VibrationEffect.EFFECT_DOUBLE_CLICK
        // iOS: a light tick like the iPhone keyboard (a full click only above 80% intensity),
        // so typing doesn't buzz at every key.
        else -> if (scale < 0.8f) VibrationEffect.EFFECT_TICK else VibrationEffect.EFFECT_CLICK
    }

    /** "No" only when the phone says it can't; "unknown" phones still get the effect (they map it). */
    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun effectSupported(vib: Vibrator, id: Int): Boolean =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) true
        else try { vib.areEffectsSupported(id)[0] != Vibrator.VIBRATION_EFFECT_SUPPORT_NO } catch (_: Throwable) { true }

    /** Plain pulse per pattern for phones without the predefined effects. */
    @androidx.annotation.RequiresApi(Build.VERSION_CODES.O)
    private fun oneShotFor(vib: Vibrator, type: SoundType, scale: Float): VibrationEffect {
        fun amp(a: Float) = if (vib.hasAmplitudeControl()) (a * 255).toInt().coerceIn(1, 255) else VibrationEffect.DEFAULT_AMPLITUDE
        val strongKey = type != SoundType.STANDARD
        return when (hapticPattern) {
            "crisp" -> VibrationEffect.createOneShot(8, amp(0.6f + 0.4f * scale))
            "soft" -> VibrationEffect.createOneShot(if (strongKey) 12 else 10, amp(0.12f + 0.25f * scale))
            "strong" -> VibrationEffect.createOneShot(if (strongKey) 28 else 22, amp(0.8f + 0.2f * scale))
            "custom" -> VibrationEffect.createOneShot(customPulseForTest(type).toLong(), amp(0.15f + 0.85f * scale))
            "double" -> VibrationEffect.createWaveform(longArrayOf(0, 9, 50, 9), intArrayOf(0, amp(0.5f + 0.5f * scale), 0, amp(0.5f + 0.5f * scale)), -1)
            else -> VibrationEffect.createOneShot(if (strongKey) 14 else 12, amp(0.45f + 0.55f * scale))
        }
    }

    /** Custom pattern pulse (ms): delete / space / return a little longer, like iOS's heavier modifier tap. */
    fun customPulseForTest(type: SoundType): Int {
        val ms = customPulseMs.coerceIn(4, 60)
        return if (type == SoundType.STANDARD) ms else (ms * 1.3f).toInt()
    }

    /** Settings: play the chosen sound / pattern once so people can hear and feel it. */
    fun preview(sound: Boolean, haptic: Boolean, volumePercent: Int = 80, intensityPercent: Int = 70) {
        if (sound) {
            ensurePack(soundPack)
            // A just-loaded pack needs a moment; play it once it's in.
            val handler = android.os.Handler(android.os.Looper.getMainLooper())
            var tries = 0
            val r = object : Runnable { override fun run() {
                val ids = packIds[soundPack]
                if (soundPack == "ios" || ids == null || ids[0] in loadedSoundIds || tries++ > 10) playKeystrokeSound(SoundType.STANDARD, true, volumePercent, respectRinger = false)
                else handler.postDelayed(this, 40)
            } }
            r.run()
        }
        if (haptic) performHapticFeedback(SoundType.STANDARD, true, intensityPercent)
    }

    /** Tests: the pack sound that would play for [type], or 0 for the built-in one. */
    fun packSoundIdForTest(type: SoundType): Int {
        val idx = when (type) { SoundType.STANDARD -> 0; SoundType.DELETE -> 1; SoundType.RETURN_SPACE -> 2 }
        return packIds[soundPack]?.get(idx) ?: 0
    }

    private val supportsClickPrimitive: Boolean by lazy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return@lazy false
        try {
            vibrator?.areAllPrimitivesSupported(
                VibrationEffect.Composition.PRIMITIVE_TICK,
                VibrationEffect.Composition.PRIMITIVE_CLICK
            ) == true
        } catch (_: Throwable) { false }
    }

    /**
     * Firm bump for long-press trigger.
     */
    fun performLongPressHaptic(enabled: Boolean, intensityPercent: Int, view: View? = null) {
        if (!enabled || intensityPercent <= 0) return

        if (view != null) {
            try {
                val flag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING or HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                } else {
                    HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
                }
                // One pulse only (was view haptic + 45ms motor buzz on top).
                if (view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS, flag)) return
            } catch (ignored: Exception) {}
        }

        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return

        try {
            val scale = intensityPercent.coerceIn(1, 100) / 100f
            val amplitude = (200 + (55 * scale)).toInt().coerceIn(1, 255)
            val durationMs = 45L

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = VibrationEffect.createOneShot(durationMs, amplitude)
                vib.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(durationMs)
            }
        } catch (e: Exception) {
            Log.e(tag, "Long press vibration failed", e)
        }
    }

    fun release() {
        val pool = soundPool
        soundPool = null
        loadedSoundIds.clear()
        if (pool == null) return
        // Release on the audio thread too, after any click still queued there.
        if (!playOnCallerThread) audioHandler.post { pool.release(); audioThread.quitSafely() } else pool.release()
    }
}
