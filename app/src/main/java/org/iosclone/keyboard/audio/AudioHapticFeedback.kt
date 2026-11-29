package org.iosclone.keyboard.audio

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
import org.iosclone.keyboard.R

/**
 * Ultra-low latency Audio and Haptic feedback pipeline mimicking the Apple Taptic Engine.
 * Fully optimized for Nothing OS (Nothing Phone), Samsung One UI, and Pixel haptic engines.
 */
class AudioHapticFeedback(private val context: Context) {

    private val tag = "AudioHapticFeedback"

    private var soundPool: SoundPool? = null
    private var standardSoundId: Int = 0
    private var deleteSoundId: Int = 0
    private var returnSoundId: Int = 0
    private val loadedSoundIds = mutableSetOf<Int>()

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
    fun playKeystrokeSound(type: SoundType, enabled: Boolean, volumePercent: Int, view: View? = null) {
        if (!enabled || volumePercent <= 0) return

        val pool = soundPool
        val volume = (volumePercent.coerceIn(1, 100) / 100f)

        val soundId = when (type) {
            SoundType.STANDARD -> standardSoundId
            SoundType.DELETE -> deleteSoundId
            SoundType.RETURN_SPACE -> returnSoundId
        }

        var played = false
        if (pool != null && soundId != 0) {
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
        // Battery: previously every key fired BOTH a view haptic AND a 26-32ms high-amplitude
        // one-shot on the motor (a double buzz). Now we fire exactly one short, crisp pulse.
        val vib = vibrator
        if (vib != null && vib.hasVibrator()) {
            try {
                val scale = intensityPercent.coerceIn(1, 100) / 100f
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && supportsClickPrimitive) {
                    val primitive = when (type) {
                        SoundType.STANDARD -> VibrationEffect.Composition.PRIMITIVE_TICK
                        SoundType.DELETE, SoundType.RETURN_SPACE -> VibrationEffect.Composition.PRIMITIVE_CLICK
                    }
                    val effect = VibrationEffect.startComposition()
                        .addPrimitive(primitive, (0.35f + 0.65f * scale).coerceIn(0f, 1f))
                        .compose()
                    vib.vibrate(effect)
                    return
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val durationMs = when (type) {
                        SoundType.STANDARD -> 8L
                        SoundType.DELETE -> 10L
                        SoundType.RETURN_SPACE -> 12L
                    }
                    val amplitude = if (vib.hasAmplitudeControl()) (60 + 195 * scale).toInt().coerceIn(1, 255)
                    else VibrationEffect.DEFAULT_AMPLITUDE
                    vib.vibrate(VibrationEffect.createOneShot(durationMs, amplitude))
                    return
                }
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
        soundPool?.release()
        soundPool = null
        loadedSoundIds.clear()
    }
}
