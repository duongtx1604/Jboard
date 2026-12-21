package com.jboard.keyboard.audio

import android.content.Context
import android.media.AudioManager
import android.media.SoundPool
import androidx.test.core.app.ApplicationProvider
import com.jboard.keyboard.R
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Key clicks follow the phone's ringer switch: Vibrate / Silent mute them, Normal plays them. */
@RunWith(RobolectricTestRunner::class)
class RingerModeSoundTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private fun pool(f: AudioHapticFeedback): SoundPool {
        val field = AudioHapticFeedback::class.java.getDeclaredField("soundPool").apply { isAccessible = true }
        return field.get(f) as SoundPool
    }

    private fun clickPlayedIn(mode: Int, preview: Boolean = false): Boolean {
        audio.ringerMode = mode
        val f = AudioHapticFeedback(context)
        f.resetRingerCacheForTest()
        if (preview) f.preview(sound = true, haptic = false)
        else f.playKeystrokeSound(SoundType.STANDARD, enabled = true, volumePercent = 80)
        return shadowOf(pool(f)).wasResourcePlayed(R.raw.key_click)
    }

    @Test fun normalModePlaysClicks() = assertTrue(clickPlayedIn(AudioManager.RINGER_MODE_NORMAL))
    @Test fun vibrateModeMutesClicks() = assertFalse(clickPlayedIn(AudioManager.RINGER_MODE_VIBRATE))
    @Test fun silentModeMutesClicks() = assertFalse(clickPlayedIn(AudioManager.RINGER_MODE_SILENT))
    @Test fun settingsPreviewStillPlaysInVibrateMode() = assertTrue(clickPlayedIn(AudioManager.RINGER_MODE_VIBRATE, preview = true))
}
