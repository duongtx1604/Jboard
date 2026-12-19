package com.jboard.keyboard.settings

import android.content.Context
import com.jboard.keyboard.i18n.I18n
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KoreanSettingsPreferencesTest {

    private lateinit var appContext: Context
    private lateinit var prefs: KeyboardPreferences

    @Before
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
        appContext.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        prefs = KeyboardPreferences(appContext)
        I18n.load(appContext, "en")
    }

    @Test
    fun koHanjaSuggestionsDefaultsTrueAndPersists() {
        assertTrue("koHanjaSuggestions must default to true", prefs.koHanjaSuggestions)

        prefs.koHanjaSuggestions = false
        assertFalse("koHanjaSuggestions must read back false", prefs.koHanjaSuggestions)
        assertFalse(
            "koHanjaSuggestions=false must persist across KeyboardPreferences instances",
            KeyboardPreferences(appContext).koHanjaSuggestions
        )

        prefs.koHanjaSuggestions = true
        assertTrue("koHanjaSuggestions must read back true", prefs.koHanjaSuggestions)
        assertTrue(
            "koHanjaSuggestions=true must persist across KeyboardPreferences instances",
            KeyboardPreferences(appContext).koHanjaSuggestions
        )
    }

    @Test
    fun koDoubleTapTenseDefaultsFalseAndPersistsInSync() {
        assertFalse("koDoubleTapTense must default to false", prefs.koDoubleTapTense)
        assertFalse("koreanDoubleTapTense must default to false", prefs.koreanDoubleTapTense)

        prefs.koDoubleTapTense = true
        assertTrue("koDoubleTapTense must read back true", prefs.koDoubleTapTense)
        assertTrue("koreanDoubleTapTense must stay in sync with koDoubleTapTense", prefs.koreanDoubleTapTense)
        assertTrue(
            "koDoubleTapTense=true must persist across KeyboardPreferences instances",
            KeyboardPreferences(appContext).koDoubleTapTense
        )

        prefs.koDoubleTapTense = false
        assertFalse("koDoubleTapTense must read back false", prefs.koDoubleTapTense)
        assertFalse("koreanDoubleTapTense must stay in sync when turned off", prefs.koreanDoubleTapTense)
        assertFalse(
            "koDoubleTapTense=false must persist across KeyboardPreferences instances",
            KeyboardPreferences(appContext).koDoubleTapTense
        )
    }

    @Test
    fun localizedLabelsExistForEnglishVietnameseAndKorean() {
        val keys = listOf(
            "Korean Hanja Suggestions",
            "Suggest Hanja characters (漢字) for Korean words in the suggestion strip",
            "Double-Tap for Tense Consonants",
            "Tap ㅂ ㅈ ㄷ ㄱ ㅅ twice quickly to type ㅃ ㅉ ㄸ ㄲ ㅆ"
        )

        I18n.load(appContext, "en")
        for (key in keys) {
            assertEquals("English default must match key", key, I18n.tr(key))
        }

        I18n.load(appContext, "vi")
        for (key in keys) {
            val translated = I18n.tr(key)
            assertTrue("vi.json translation for '$key' must be non-blank", translated.isNotBlank())
            assertNotEquals("vi.json must localize '$key'", key, translated)
        }

        I18n.load(appContext, "ko")
        for (key in keys) {
            val translated = I18n.tr(key)
            assertTrue("ko.json translation for '$key' must be non-blank", translated.isNotBlank())
            assertNotEquals("ko.json must localize '$key'", key, translated)
        }
    }
}
