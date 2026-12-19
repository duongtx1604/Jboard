package com.jboard.keyboard.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.ui.JboardSettingsScreen
import com.jboard.keyboard.settings.ui.IOSSettingsTheme
import com.jboard.keyboard.settings.ui.SettingsTab
import com.jboard.keyboard.theme.AppearanceStore
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Settings v3: the tab bar opens each category and Studio; glass switches flip with a tap. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class SettingsGlassTest {
    @get:Rule val compose = createComposeRule()
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    @Before fun clean() {
        ctx.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        com.jboard.keyboard.i18n.I18n.load(ctx, "en")
    }

    @Test fun tabBar_opensEachCategory() {
        val prefs = KeyboardPreferences(ctx)
        compose.setContent { IOSSettingsTheme { JboardSettingsScreen(prefs) } }
        compose.waitForIdle()
        compose.onNodeWithTag("tabBar").assertIsDisplayed()
        for ((tab, rowInside) in listOf(
            SettingsTab.LANGUAGES to "Keyboards",
            SettingsTab.ABOUT to "Privacy",
            SettingsTab.TYPING to "Auto-Correction",
            SettingsTab.TOOLS to "Clipboard History",
            SettingsTab.KEYBOARD to "Keyboard Style & Colours"
        )) {
            compose.openTab(tab)
            compose.onNodeWithTag("page_" + tab.name).assertIsDisplayed()
            compose.onNodeWithText(rowInside).performScrollTo().assertIsDisplayed()
        }

        // Studio-nested rows reached through Settings v3 hierarchy
        compose.openTab(SettingsTab.KEYBOARD)
        compose.inTabs("Keyboard Style & Colours").scrollAndTap()
        compose.waitForIdle()
        compose.onNodeWithTag("style_studio").assertExists()
        compose.onNodeWithText("Blue Accents").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()

        compose.inTabs("Fonts, Emoji, Sound & Haptics").scrollAndTap()
        compose.waitForIdle()
        compose.onNodeWithTag("feel_studio").assertExists()
        compose.onNodeWithText("Jboard Emoji").scrollAndTap()
        compose.waitForIdle()
        compose.onNodeWithTag("emoji_tools_sheet").assertExists()
        compose.onNodeWithText("Jboard Emoji in Keyboard").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()

        compose.openTab(SettingsTab.LANGUAGES)
        compose.inTabs("Keys, Symbols & Custom Layouts").scrollAndTap()
        compose.waitForIdle()
        compose.onNodeWithTag("keys_content_studio").assertExists()
        compose.onNodeWithText("Layout Editor").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Done").performClick()
        compose.waitForIdle()
    }

    @Test fun glassSwitch_rowTapFlipsSetting() {
        val prefs = KeyboardPreferences(ctx)
        val store = AppearanceStore(ctx)
        val before = store.load().glassBackground
        compose.setContent { IOSSettingsTheme { JboardSettingsScreen(prefs) } }
        compose.waitForIdle()
        compose.openTab(SettingsTab.KEYBOARD)
        compose.inTabs("Keyboard Style & Colours").scrollAndTap()
        compose.waitForIdle()
        compose.onNodeWithTag("style_studio").assertExists()
        compose.onNodeWithText("Frosted Glass").scrollAndTap()
        compose.waitForIdle()
        assertEquals(!before, store.load().glassBackground)
        compose.onNodeWithText("Frosted Glass").scrollAndTap()
        compose.waitForIdle()
        assertEquals(before, store.load().glassBackground)
    }

    /** Sheets: a tap on the dimmed area closes, a tap on the card doesn't; controls inside stay separate for screen readers. */
    @Test fun sheets_tapOutsideCloses_insideStays_controlsReachable() {
        val prefs = KeyboardPreferences(ctx)
        compose.setContent { IOSSettingsTheme { JboardSettingsScreen(prefs) } }
        compose.waitForIdle()
        compose.openTab(SettingsTab.KEYBOARD)
        compose.inTabs("Fonts, Emoji, Sound & Haptics").scrollAndTap()
        compose.waitForIdle()
        compose.onNodeWithTag("feel_studio").assertExists()
        compose.onNodeWithText("Key Font").scrollAndTap()
        compose.waitForIdle()
        // Each font row is its own control (not merged into one big button).
        compose.onNodeWithTag("font_serif").assertIsDisplayed()
        compose.onNodeWithTag("fontList").assertExists()
        compose.onNodeWithText("The lettering on the keys. Import your own .ttf or .otf font too.").performClick(); compose.waitForIdle()
        compose.onNodeWithTag("fontList").assertExists()
        compose.onRoot().performTouchInput { click(androidx.compose.ui.geometry.Offset(width / 2f, 40f)) }; compose.waitForIdle()
        compose.onNodeWithTag("fontList").assertDoesNotExist()
    }
}

