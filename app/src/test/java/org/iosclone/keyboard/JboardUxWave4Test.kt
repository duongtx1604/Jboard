package org.iosclone.keyboard

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.TextView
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

    private fun collectImageDescriptions(view: View): List<String> {
        val out = mutableListOf<String>()
        if (view is ImageView && view.contentDescription != null) {
            out += view.contentDescription.toString()
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                out += collectImageDescriptions(view.getChildAt(i))
            }
        }
        return out
    }

    private fun findTextView(view: View, label: String): TextView? {
        if (view is TextView && view.text.toString() == label) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findTextView(view.getChildAt(i), label)?.let { return it }
            }
        }
        return null
    }

    @Test
    fun globeMenuDefaultsToCompactLanguageFirstOrderWithoutUpstreamFeedback() {
        assertEquals(
            listOf("languages", "settings", "one_handed", "clipboard", "floating", "incognito", "dictation", "emoji"),
            KeyboardPreferences.ALL_GLOBE_MENU_ITEMS
        )
        assertEquals(
            listOf("languages", "settings", "one_handed"),
            KeyboardPreferences.DEFAULT_GLOBE_MENU_ITEMS
        )

        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
        }) { h ->
            assertEquals(KeyboardPreferences.DEFAULT_GLOBE_MENU_ITEMS, h.prefs.globeMenuItems)

            val labels = h.service.globeMenuLabelsForTest()
            assertEquals(
                listOf(
                    LanguageLayout.QWERTY.localName,
                    LanguageLayout.VIETNAMESE.localName,
                    LanguageLayout.KOREAN.localName,
                    "Keyboard Settings…"
                ),
                labels
            )
            assertFalse("Upstream Keyboard Feedback link must be removed", labels.any { it.contains("Feedback", ignoreCase = true) })

            val content = h.service.buildGlobeContextMenuForTest().buildContent()
            val iconDescriptions = collectImageDescriptions(content)
            assertEquals(
                listOf("Left-handed keyboard", "Full keyboard", "Right-handed keyboard"),
                iconDescriptions
            )
        }
    }

    @Test
    fun globeMenuRespectsCustomReorderingAndFiltering() {
        val prefs = KeyboardPreferences(appContext)
        prefs.globeMenuItems = listOf("settings", "unknown_id", "languages", "settings")
        assertEquals(listOf("settings", "languages"), prefs.globeMenuItems)

        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE)
            globeMenuItems = listOf("settings", "languages")
        }) { h ->
            val labels = h.service.globeMenuLabelsForTest()
            assertEquals(
                listOf(
                    "Keyboard Settings…",
                    LanguageLayout.QWERTY.localName,
                    LanguageLayout.VIETNAMESE.localName
                ),
                labels
            )
            val content = h.service.buildGlobeContextMenuForTest().buildContent()
            assertTrue("one_handed icon row should be omitted when removed", collectImageDescriptions(content).isEmpty())
        }

        // Empty list falls back safely to keeping at least "languages"
        prefs.globeMenuItems = emptyList()
        assertEquals(listOf("languages"), prefs.globeMenuItems)
    }

    @Test
    fun globeMenuSupportsAddingAndRemovingOptionalItemsAndActions() {
        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE)
            dictationEnabled = true
            floatingKeyboard = false
            incognitoMode = false
            globeMenuItems = listOf("clipboard", "incognito", "floating", "dictation", "emoji", "languages", "settings")
        }) { h ->
            val labels = h.service.globeMenuLabelsForTest()
            assertEquals(
                listOf(
                    "Clipboard",
                    "Incognito Mode",
                    "Floating Keyboard",
                    "Dictation",
                    "Emoji",
                    LanguageLayout.QWERTY.localName,
                    LanguageLayout.VIETNAMESE.localName,
                    "Keyboard Settings…"
                ),
                labels
            )
            assertFalse("Upstream Keyboard Feedback must never appear", labels.any { it.contains("Feedback", ignoreCase = true) })

            // Clicking Incognito Mode toggles incognito state
            val content = h.service.buildGlobeContextMenuForTest().buildContent()
            val incognitoRow = findTextView(content, "Incognito Mode")
            assertNotNull("Incognito Mode row should exist in menu", incognitoRow)
            assertFalse(h.service.isIncognito())
            incognitoRow!!.performClick()
            assertTrue("Clicking Incognito Mode should enable incognito", h.service.isIncognito())

            // Disabling dictation hides Dictation item; enabling floating switches label to Dock Keyboard
            h.prefs.dictationEnabled = false
            h.prefs.floatingKeyboard = true
            val updatedLabels = h.service.globeMenuLabelsForTest()
            assertFalse("Dictation must be hidden when dictationEnabled is false", "Dictation" in updatedLabels)
            assertTrue("Floating label should become Dock Keyboard when floating", "Dock Keyboard" in updatedLabels)
            assertFalse("Floating Keyboard label should be replaced by Dock Keyboard", "Floating Keyboard" in updatedLabels)

            // Removing clipboard & incognito omits them from menu
            h.prefs.globeMenuItems = listOf("languages", "settings")
            val trimmedLabels = h.service.globeMenuLabelsForTest()
            assertFalse("Clipboard should be removed", "Clipboard" in trimmedLabels)
            assertFalse("Incognito Mode should be removed", "Incognito Mode" in trimmedLabels)
        }
    }
}
