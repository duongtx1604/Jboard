package com.jboard.keyboard.ui

import android.content.Context
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.semantics.SemanticsActions
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.TopBarSlotCatalog
import com.jboard.keyboard.settings.ui.BannerAutoplay
import com.jboard.keyboard.settings.ui.JboardSettingsScreen
import com.jboard.keyboard.settings.ui.IOSSettingsTheme
import com.jboard.keyboard.settings.ui.SettingsTab
import com.jboard.keyboard.theme.AppearanceStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Settings v3 feature rows inside Studios & tabs: each one changes what it says. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class SettingsNewFeaturesTest {
    @get:Rule val compose = createComposeRule()
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var prefs: KeyboardPreferences

    @Before fun clean() {
        ctx.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        com.jboard.keyboard.i18n.I18n.load(ctx, "en")
        prefs = KeyboardPreferences(ctx)
        BannerAutoplay.enabled = false
        compose.setContent { IOSSettingsTheme { JboardSettingsScreen(prefs) } }
        compose.waitForIdle()
    }

    private fun tap(text: String) { compose.inTabs(text).scrollAndTap(); compose.waitForIdle() }
    private fun tapInOverlay(tag: String, text: String) {
        val node = compose.onNode(hasAnyAncestor(hasTestTag(tag)).and(hasText(text)).and(hasClickAction()))
        try { node.performScrollTo() } catch (_: Throwable) {}
        node.performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }
    private fun tapTagInOverlay(tag: String) {
        val node = compose.onNodeWithTag(tag)
        try { node.performScrollTo() } catch (_: Throwable) {}
        node.performClick()
        compose.waitForIdle()
    }
    private fun tapInSheet(text: String) { compose.onAllNodesWithText(text).fetchSemanticsNodes().let { assertTrue("$text shown", it.isNotEmpty()) }
        val node = compose.onAllNodesWithText(text)[compose.onAllNodesWithText(text).fetchSemanticsNodes().size - 1]
        try { node.performScrollTo() } catch (_: Throwable) {}
        node.performClick(); compose.waitForIdle() }

    @Test fun incognitoSwitches() {
        compose.openTab(SettingsTab.TYPING)
        tap("Incognito Mode")
        assertTrue(prefs.incognitoMode)
        tap("Private Fields Go Incognito")
        assertFalse(prefs.autoIncognito)
        tap("Incognito Mode")
        assertFalse(prefs.incognitoMode)
    }

    @Test fun toolbarAndClipboard() {
        compose.openTab(SettingsTab.LANGUAGES)
        tap("Top Bar & 4 Corner Buttons")
        compose.onNodeWithTag("top_bar_studio").assertExists()
        tapInOverlay("top_bar_studio", "Toolbar Tools (⋮)")
        compose.onNodeWithTag("toolbar_sheet").assertExists()
        tapInSheet("Cut")
        tapInSheet("Select All")
        tapInSheet("Emoji")          // take one away
        tapInSheet("Done")
        assertEquals(KeyboardPreferences.DEFAULT_TOOLS - "emoji" + listOf("cut", "select_all"), prefs.toolbarTools)
        // Assign Tools Menu (⋮) into Top Bar Left 2 slot (replaces legacy toolsButtonInBar toggle)
        tapTagInOverlay("top_bar_slot_row_1")
        compose.onNodeWithTag("top_bar_slot_picker").assertExists()
        tapTagInOverlay("slot_action_${TopBarSlotCatalog.ACTION_TOOLS}")
        assertEquals(TopBarSlotCatalog.ACTION_TOOLS, prefs.topBarSlotLeftInner)
        assertTrue(TopBarSlotCatalog.ACTION_TOOLS in prefs.topBarSlots)
        tapInOverlay("top_bar_studio", "Done")
        compose.openTab(SettingsTab.TOOLS)
        tap("Delete Old Clipboard Items")
        tapInSheet("After 1 Hour")
        assertEquals(60, prefs.clipboardExpiryMinutes)
    }

    @Test fun keysAndPopups() {
        compose.openTab(SettingsTab.LANGUAGES)
        tap("Keys, Symbols & Custom Layouts")
        compose.onNodeWithTag("keys_content_studio").assertExists()
        tapInOverlay("keys_content_studio", "Numbers & Symbols on Letters")
        assertTrue(prefs.symbolHints && prefs.longPressNumbers)
        assertEquals(200, prefs.longPressDelayMs)
        compose.onNodeWithText("200 ms").assertExists()
        tapInOverlay("keys_content_studio", "Symbol Hints")
        assertFalse(prefs.symbolHints)
        tapInOverlay("keys_content_studio", "Symbol Hints")
        assertTrue(prefs.symbolHints)
        tapInOverlay("keys_content_studio", "Link & Email Keys")
        assertFalse(prefs.webKeys)
        tapInOverlay("keys_content_studio", "Popup Order")
        tapInSheet("Yours First")
        assertEquals("mine", prefs.popupOrder)
        tapInOverlay("keys_content_studio", "Custom Layouts")
        compose.onNodeWithTag("custom_layouts").assertExists()
        tapInSheet("123 Page")
        tapInSheet("Edit")
        compose.onNodeWithTag("layout_text").performTextReplacement("1 2 3\n4 5 6\n7 8 9 0")
        compose.waitForIdle()
        compose.onNodeWithText("Looks good.").assertExists()
        tapInSheet("Save")
        assertEquals("1 2 3\n4 5 6\n7 8 9 0", prefs.customPage("numbers"))
        // A broken layout can't be saved.
        tapInSheet("#+= Page")
        tapInSheet("Edit")
        compose.onNodeWithTag("layout_text").performTextReplacement((1..20).joinToString(" "))
        compose.waitForIdle()
        compose.onNodeWithText("Use at most 14 keys in a row.").assertExists()
        tapInSheet("Save")
        assertEquals(null, prefs.customPage("symbols"))
    }

    @Test fun colourEditorAndSizes() {
        compose.openTab(SettingsTab.KEYBOARD)
        tap("Keyboard Style & Colours")
        compose.onNodeWithTag("style_studio").assertExists()
        tapInOverlay("style_studio", "Colour Editor")
        compose.onNodeWithTag("color_editor").assertExists()
        tapInSheet("Keys")
        compose.onNodeWithTag("hex_field").performTextReplacement("#FF00AA00")
        compose.waitForIdle()
        tapInSheet("Use Colour")
        val cfg = AppearanceStore(ctx).load()
        assertTrue(cfg.customEnabled)
        val map = if (ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES) cfg.colorsDark else cfg.colorsLight
        assertEquals(0xFF00AA00.toInt(), map["keyBackground"])
        tapInSheet("Reset")
        tapInSheet("Done")
        assertTrue(AppearanceStore(ctx).load().colorsLight.isEmpty() && AppearanceStore(ctx).load().colorsDark.isEmpty())
        compose.onNode(hasAnyAncestor(hasTestTag("style_studio")).and(hasText("Background Picture")).and(hasClickAction())).assertExists()
        tapInOverlay("style_studio", "Done")
        tap("Adjust Keyboard Size & Position")
        compose.onNodeWithTag("size_position_studio").assertExists()
        compose.onNode(hasAnyAncestor(hasTestTag("size_position_studio")).and(hasText("Side Padding"))).assertExists()
        tapInOverlay("size_position_studio", "Landscape")
        compose.onNode(hasAnyAncestor(hasTestTag("size_position_studio")).and(hasText("Landscape Height"))).assertExists()
    }
}
