package org.iosclone.keyboard

import android.content.Context
import android.view.View
import android.view.inputmethod.EditorInfo
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.ui.TypingHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class JboardUxWave4Test {

    private lateinit var appContext: Context

    @Before
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
        appContext.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        appContext.getSharedPreferences("ios_text_replacements", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private inline fun withHarness(
        noinline configure: KeyboardPreferences.() -> Unit = {},
        inputType: Int = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES,
        block: (TypingHarness) -> Unit
    ) {
        val h = TypingHarness(inputType = inputType, configure = configure)
        try {
            block(h)
        } finally {
            h.service.onDestroy()
        }
    }

    @Test
    fun emojiPickerHidesBottomBarWhenKeysBelowKeyboardDisabledInitiallyAndAfterSearch() {
        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE)
            keysBelowKeyboard = false
            dictationEnabled = true
            showMicKey = true
        }) { h ->
            h.service.onEmojiPickerRequested()
            h.settle()

            val picker = h.service.emojiPickerForTest()
            assertNotNull("EmojiPickerView should be created when opened", picker)
            picker!!
            assertEquals("Emoji picker should be visible", View.VISIBLE, picker.visibility)
            assertFalse("showBottomBar should be false when keysBelowKeyboard is false", picker.showBottomBar)
            assertFalse("showGlobe should be false when keysBelowKeyboard is false", picker.showGlobe)
            assertFalse("showMic should be false when keysBelowKeyboard is false", picker.showMic)
            assertEquals("bottomBar should be GONE initially", View.GONE, picker.bottomBarVisibilityForTest())

            // Enter emoji search
            picker.onSearchRequested?.invoke()
            h.settle()
            assertTrue("Emoji picker should enter search mode", picker.isSearching)
            assertEquals("bottomBar should remain GONE during search", View.GONE, picker.bottomBarVisibilityForTest())

            // Exit emoji search -> must NOT restore bottomBar to VISIBLE
            picker.onSearchClosed?.invoke()
            h.settle()
            assertFalse("Emoji picker should exit search mode", picker.isSearching)
            assertEquals("bottomBar must remain GONE after exiting search", View.GONE, picker.bottomBarVisibilityForTest())
        }
    }

    @Test
    fun emojiPickerShowsBottomBarWhenKeysBelowKeyboardEnabledAndRestoresAfterSearch() {
        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE)
            keysBelowKeyboard = true
            dictationEnabled = true
            showMicKey = true
        }) { h ->
            h.service.onEmojiPickerRequested()
            h.settle()

            val picker = h.service.emojiPickerForTest()
            assertNotNull("EmojiPickerView should be created when opened", picker)
            picker!!
            assertEquals("Emoji picker should be visible", View.VISIBLE, picker.visibility)
            assertTrue("showBottomBar should be true when keysBelowKeyboard is true", picker.showBottomBar)
            assertTrue("showGlobe should be true with multiple languages", picker.showGlobe)
            assertTrue("showMic should be true with dictation + mic key enabled", picker.showMic)
            assertEquals("bottomBar should be VISIBLE initially", View.VISIBLE, picker.bottomBarVisibilityForTest())

            // Enter emoji search -> hides bottomBar while searching
            picker.onSearchRequested?.invoke()
            h.settle()
            assertTrue("Emoji picker should enter search mode", picker.isSearching)
            assertEquals("bottomBar should be GONE during search", View.GONE, picker.bottomBarVisibilityForTest())

            // Exit emoji search -> restores bottomBar to VISIBLE
            picker.onSearchClosed?.invoke()
            h.settle()
            assertFalse("Emoji picker should exit search mode", picker.isSearching)
            assertEquals("bottomBar should be restored to VISIBLE after search", View.VISIBLE, picker.bottomBarVisibilityForTest())
        }
    }

    @Test
    fun emojiPickerSyncsBottomBarLiveWhenKeysBelowKeyboardToggled() {
        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE)
            keysBelowKeyboard = true
            dictationEnabled = true
            showMicKey = true
        }) { h ->
            h.service.onEmojiPickerRequested()
            h.settle()

            val picker = h.service.emojiPickerForTest()!!
            assertEquals(View.VISIBLE, picker.bottomBarVisibilityForTest())

            // Live toggle OFF
            h.prefs.keysBelowKeyboard = false
            h.settle()
            assertFalse(picker.showBottomBar)
            assertFalse(picker.showGlobe)
            assertFalse(picker.showMic)
            assertEquals(View.GONE, picker.bottomBarVisibilityForTest())

            // Live toggle ON while searching must keep bottomBar GONE until search ends
            picker.onSearchRequested?.invoke()
            h.settle()
            h.prefs.keysBelowKeyboard = true
            h.settle()
            assertTrue(picker.showBottomBar)
            assertEquals("bottomBar stays GONE while searching", View.GONE, picker.bottomBarVisibilityForTest())

            // Exiting search restores VISIBLE now that showBottomBar is true
            picker.onSearchClosed?.invoke()
            h.settle()
            assertEquals(View.VISIBLE, picker.bottomBarVisibilityForTest())
        }
    }
}
