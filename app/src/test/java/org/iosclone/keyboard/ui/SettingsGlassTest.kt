package org.iosclone.keyboard.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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

/** 1.6.0 Settings: the section jump bar takes you there; glass switches still flip with a tap. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class SettingsGlassTest {
    @get:Rule val compose = createComposeRule()
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    @Before fun clean() {
        ctx.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        org.iosclone.keyboard.i18n.I18n.load(ctx, "en")
    }

    @Test fun jumpBar_glidesToEachSection() {
        val prefs = KeyboardPreferences(ctx)
        compose.setContent { IOSSettingsTheme { IOSSettingsScreen(prefs) } }
        compose.waitForIdle()
        for ((header, rowInside) in listOf(
            "Translate" to "Translate Button",
            "Software Update" to "Automatic Updates",
            "Appearance" to "Theme",
            "iOS 26.4 Emojis" to "iOS Emoji in Keyboard",
            "Languages & Layouts" to "Downloaded Languages"
        )) {
            compose.onNodeWithTag("jumpBar").performScrollToNode(hasTestTag("jump_$header"))
            compose.onNodeWithTag("jump_$header").performClick()
            compose.mainClock.advanceTimeBy(1200)
            compose.waitForIdle()
            compose.onNodeWithText(rowInside).assertIsDisplayed()
        }
    }

    @Test fun glassSwitch_rowTapFlipsSetting() {
        val prefs = KeyboardPreferences(ctx)
        val before = prefs.translateKey
        prefs.translationEnabled = true
        compose.setContent { IOSSettingsTheme { IOSSettingsScreen(prefs) } }
        compose.waitForIdle()
        compose.onNodeWithText("Translate Button").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(!before, prefs.translateKey)
        compose.onNodeWithText("Translate Button").performClick()
        compose.waitForIdle()
        assertEquals(before, prefs.translateKey)
        assertTrue(true)
    }
}
