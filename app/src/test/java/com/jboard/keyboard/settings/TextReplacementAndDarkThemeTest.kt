package com.jboard.keyboard.settings

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.jboard.keyboard.dictionary.TextReplacementManager
import com.jboard.keyboard.settings.ui.IOSSettingsTheme
import com.jboard.keyboard.settings.ui.SettingsDialogs
import com.jboard.keyboard.settings.ui.TextReplacementSheet
import com.jboard.keyboard.settings.ui.glassAccent
import com.jboard.keyboard.settings.ui.glassOnAccent
import com.jboard.keyboard.settings.ui.matchesShortcutQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.math.max
import kotlin.math.min

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TextReplacementAndDarkThemeTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = RuntimeEnvironment.getApplication()
        ctx.getSharedPreferences("jboard_text_replacements", Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun contrastRatio(a: Color, b: Color): Double {
        val la = a.luminance().toDouble()
        val lb = b.luminance().toDouble()
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    @Test
    fun darkAndLightAccentContrastMeetsAAA() {
        val darkRatio = contrastRatio(glassOnAccent(true), glassAccent(true))
        val lightRatio = contrastRatio(glassOnAccent(false), glassAccent(false))
        assertTrue("Dark mode onAccent vs accent contrast must be >= 7.0, got $darkRatio", darkRatio >= 7.0)
        assertTrue("Light mode onAccent vs accent contrast must be >= 7.0, got $lightRatio", lightRatio >= 7.0)

        var darkSchemeRatio = 0.0
        var lightSchemeRatio = 0.0
        compose.setContent {
            IOSSettingsTheme(darkTheme = true) {
                darkSchemeRatio = contrastRatio(MaterialTheme.colorScheme.onPrimary, MaterialTheme.colorScheme.primary)
            }
            IOSSettingsTheme(darkTheme = false) {
                lightSchemeRatio = contrastRatio(MaterialTheme.colorScheme.onPrimary, MaterialTheme.colorScheme.primary)
            }
        }
        compose.waitForIdle()
        assertTrue("DarkColorScheme onPrimary vs primary must be >= 7.0, got $darkSchemeRatio", darkSchemeRatio >= 7.0)
        assertTrue("LightColorScheme onPrimary vs primary must be >= 7.0, got $lightSchemeRatio", lightSchemeRatio >= 7.0)
    }

    @Test
    fun freshInstallStartsWithZeroShortcutsAndPresetLoadsOnDemand() {
        val trm = TextReplacementManager(ctx)
        assertTrue("Expected zero default shortcuts on fresh install", trm.getAllEntries().isEmpty())
        assertNull(trm.getEntry("omw"))
        assertNull(trm.getEntry("k"))

        assertEquals(100, trm.importVietnamesePreset())
        assertEquals(100, trm.getAllEntries().size)
        assertEquals("không", trm.getEntry("k")?.phrase)
        assertNull("English 'omw' must remain absent after loading VI preset", trm.getEntry("omw"))
    }

    @Test
    fun matchesShortcutQuerySupportsExactAndVietnameseDiacriticFolding() {
        val khong = TextReplacementManager.ShortcutEntry("k", "không", instant = false, lang = "vi")
        val dt = TextReplacementManager.ShortcutEntry("đt", "điện thoại", instant = false, lang = "vi")
        val gio = TextReplacementManager.ShortcutEntry("h", "giờ", instant = false, lang = "vi")

        assertTrue(matchesShortcutQuery(khong, ""))
        assertTrue(matchesShortcutQuery(khong, "k"))
        assertTrue(matchesShortcutQuery(khong, "không"))
        assertTrue(matchesShortcutQuery(khong, "KHONG"))
        assertTrue(matchesShortcutQuery(dt, "dt"))
        assertTrue(matchesShortcutQuery(dt, "dien thoai"))
        assertTrue(matchesShortcutQuery(gio, "gio"))
        assertFalse(matchesShortcutQuery(gio, "zzzzz"))
    }

    @Test
    @Config(qualifiers = "+night")
    fun textReplacementSheetSearchFiltersAndClearsInDarkMode() {
        val trm = TextReplacementManager(ctx)
        trm.addOrUpdateShortcut("k", "không", instant = false, lang = "vi")
        trm.addOrUpdateShortcut("đt", "điện thoại", instant = true, lang = "vi")
        trm.addOrUpdateShortcut("wfh", "Work from home", instant = false, lang = "en")

        val dialogs = SettingsDialogs(sheet = {}, alert = {})
        compose.setContent {
            IOSSettingsTheme(darkTheme = true) {
                TextReplacementSheet(
                    replacements = trm,
                    dialogs = dialogs,
                    onChanged = {},
                    onDone = {}
                )
            }
        }
        compose.onNodeWithTag("shortcut_search_field").assertIsDisplayed()
        compose.onNodeWithText("không").assertIsDisplayed()
        compose.onNodeWithText("điện thoại").assertIsDisplayed()
        compose.onNodeWithText("Work from home").assertIsDisplayed()

        // Diacritic-insensitive phrase search
        compose.onNodeWithTag("shortcut_search_field").performTextInput("dien thoai")
        compose.onNodeWithText("điện thoại").assertIsDisplayed()
        compose.onNodeWithText("Work from home").assertDoesNotExist()
        compose.onNodeWithText("không").assertDoesNotExist()

        // Clear search restores full list
        compose.onNodeWithTag("shortcut_search_clear").performClick()
        compose.onNodeWithText("Work from home").assertIsDisplayed()
        compose.onNodeWithText("không").assertIsDisplayed()

        // No matching shortcut state
        compose.onNodeWithTag("shortcut_search_field").performTextInput("no-such-shortcut")
        compose.onNodeWithText("No matching shortcuts").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "+night")
    fun textReplacementSheetEmptyStateShowsOptionalVietnamesePresetButton() {
        val trm = TextReplacementManager(ctx)
        val dialogs = SettingsDialogs(sheet = {}, alert = {})
        compose.setContent {
            IOSSettingsTheme(darkTheme = true) {
                TextReplacementSheet(
                    replacements = trm,
                    dialogs = dialogs,
                    onChanged = {},
                    onDone = {}
                )
            }
        }
        compose.onNodeWithText("No shortcuts yet. Tap Add to create one.").assertIsDisplayed()
        compose.onNodeWithText("Load 100 Vietnamese Shortcuts").assertIsDisplayed()
    }
}
