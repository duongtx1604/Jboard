package com.jboard.keyboard.ui

import android.view.View
import android.widget.ImageView
import com.jboard.keyboard.layout.KeyType
import com.jboard.keyboard.layout.KeyboardMode
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.view.EmojiPickerView
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * "Emoji Key in Keyboard" did the opposite of its label with 2+ keyboards (1.5.8).
 * Every combination of keyboards × Keys Below × Emoji Key in Keyboard is pinned here,
 * plus the emoji page showing both ABC and a globe that did the same thing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class EmojiKeyToggleTest {
    @Before fun clean() {
        RuntimeEnvironment.getApplication().getSharedPreferences("jboard_prefs", 0).edit().clear().commit()
    }

    private fun harness(multi: Boolean, below: Boolean, inRow: Boolean) = TypingHarness {
        keysBelowKeyboard = below; emojiKeyInRow = inRow
        enabledLanguages = if (multi) listOf(LanguageLayout.QWERTY, LanguageLayout.SPANISH) else listOf(LanguageLayout.QWERTY)
    }.also { it.service.onModeChange(KeyboardMode.LOWERCASE); it.settle() }

    private fun check(multi: Boolean, below: Boolean, inRow: Boolean, emojiInRow: Boolean, globeInRow: Boolean, barLeft: KeyType?) {
        val l = harness(multi, below, inRow).keyboard.layout!!
        val row = l.rows.last().map { it.keyType }
        val tag = "multi=$multi below=$below inRow=$inRow row=$row bar=${l.barLeftKey}"
        assertEquals(tag, emojiInRow, KeyType.EMOJI in row)
        assertEquals(tag, globeInRow, KeyType.GLOBE in row)
        assertEquals(tag, barLeft, l.barLeftKey)
    }

    @Test fun oneKeyboard_toggleOff() = check(false, true, false, emojiInRow = false, globeInRow = false, barLeft = KeyType.EMOJI)
    @Test fun oneKeyboard_toggleOn() = check(false, true, true, emojiInRow = true, globeInRow = false, barLeft = KeyType.GLOBE)
    @Test fun twoKeyboards_toggleOff_emojiStaysBelow() = check(true, true, false, emojiInRow = false, globeInRow = true, barLeft = KeyType.EMOJI)
    @Test fun twoKeyboards_toggleOn_emojiInRow() = check(true, true, true, emojiInRow = true, globeInRow = false, barLeft = KeyType.GLOBE)
    @Test fun noBar_emojiInRow_spaceSwipeSwitchesLanguage() {
        // No bar: Emoji moves into the row; the Globe stays out so Space keeps its width (swipe
        // Space or hold Emoji to switch languages, since 52dce65).
        check(true, false, false, emojiInRow = true, globeInRow = false, barLeft = null)
        clean(); check(false, false, false, emojiInRow = true, globeInRow = false, barLeft = null)
    }

    @Test fun twoKeyboards_iosDefault_isEmojiInRow() {
        // Untouched setting with 2+ keyboards = iOS (emoji next to 123, globe under the keys).
        val h = TypingHarness { enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.SPANISH) }
        h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
        val l = h.keyboard.layout!!
        assertEquals(true, KeyType.EMOJI in l.rows.last().map { it.keyType })
        assertEquals(KeyType.GLOBE, l.barLeftKey)
    }

    private fun emojiGlobe(multi: Boolean): Int {
        val h = harness(multi, true, false)
        h.service.onEmojiPickerRequested(); h.settle()
        val picker = h.find(EmojiPickerView::class.java)!!
        val f = EmojiPickerView::class.java.getDeclaredField("globeIconView").apply { isAccessible = true }
        return (f.get(picker) as ImageView).visibility
    }

    @Test fun emojiPage_oneKeyboard_onlyAbc() = assertEquals(View.INVISIBLE, emojiGlobe(false))
    @Test fun emojiPage_twoKeyboards_globeSwitchesLanguage() = assertEquals(View.VISIBLE, emojiGlobe(true))
}
