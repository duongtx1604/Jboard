package org.iosclone.keyboard.ui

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
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.settings.ui.IOSSettingsScreen
import org.iosclone.keyboard.settings.ui.IOSSettingsTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Settings: the tab bar opens each category; glass switches still flip with a tap. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class SettingsGlassTest {
    @get:Rule val compose = createComposeRule()
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    @Before fun clean() {
        ctx.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        org.iosclone.keyboard.i18n.I18n.load(ctx, "en")
    }

    @Test fun tabBar_opensEachCategory() {
        val prefs = KeyboardPreferences(ctx)
        compose.setContent { IOSSettingsTheme { IOSSettingsScreen(prefs) } }
        compose.waitForIdle()
        compose.onNodeWithTag("tabBar").assertIsDisplayed()
        for ((tab, rowInside) in listOf(
            org.iosclone.keyboard.settings.ui.SettingsTab.LANGUAGES to "Translate Button",
            org.iosclone.keyboard.settings.ui.SettingsTab.ABOUT to "Automatic Updates",
            org.iosclone.keyboard.settings.ui.SettingsTab.KEYBOARD to "Theme",
            org.iosclone.keyboard.settings.ui.SettingsTab.TOOLS to "iOS Emoji in Keyboard",
            org.iosclone.keyboard.settings.ui.SettingsTab.TYPING to "Auto-Correction",
            org.iosclone.keyboard.settings.ui.SettingsTab.LANGUAGES to "Downloaded Languages"
        )) {
            compose.openTab(tab)
            compose.onNodeWithTag("page_" + tab.name).assertIsDisplayed()
            compose.onNodeWithText(rowInside).performScrollTo().assertIsDisplayed()
        }
    }

    @Test fun glassSwitch_rowTapFlipsSetting() {
        val prefs = KeyboardPreferences(ctx)
        val before = prefs.translateKey
        prefs.translationEnabled = true
        compose.setContent { IOSSettingsTheme { IOSSettingsScreen(prefs) } }
        compose.waitForIdle()
        compose.inTabs("Translate Button").scrollAndTap()
        compose.waitForIdle()
        assertEquals(!before, prefs.translateKey)
        compose.onNodeWithText("Translate Button").scrollAndTap()
        compose.waitForIdle()
        assertEquals(before, prefs.translateKey)
        assertTrue(true)
    }

    /** Sheets: a tap on the dimmed area closes, a tap on the card doesn't; controls inside stay separate for screen readers. */
    @Test fun sheets_tapOutsideCloses_insideStays_controlsReachable() {
        val prefs = KeyboardPreferences(ctx)
        compose.setContent { IOSSettingsTheme { IOSSettingsScreen(prefs) } }
        compose.waitForIdle()
        compose.inTabs("Key Font").scrollAndTap(); compose.waitForIdle()
        // Each font row is its own control (not merged into one big button).
        compose.onNodeWithTag("font_serif").assertIsDisplayed()
        compose.onNodeWithTag("fontList").assertExists()
        compose.onNodeWithText("The lettering on the keys. Import your own .ttf or .otf font too.").performClick(); compose.waitForIdle()
        compose.onNodeWithTag("fontList").assertExists()
        compose.onRoot().performTouchInput { click(androidx.compose.ui.geometry.Offset(width / 2f, 40f)) }; compose.waitForIdle()
        compose.onNodeWithTag("fontList").assertDoesNotExist()
    }
}

