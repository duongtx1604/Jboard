package com.jboard.keyboard.settings

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.jboard.keyboard.i18n.I18n
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.layout.OneHandedMode
import com.jboard.keyboard.settings.ui.BottomBarMenusSheet
import com.jboard.keyboard.settings.ui.IOSAlertDialog
import com.jboard.keyboard.settings.ui.IOSAlertSpec
import com.jboard.keyboard.settings.ui.IOSSettingsTheme
import com.jboard.keyboard.settings.ui.JboardActionSheet
import com.jboard.keyboard.settings.ui.JboardActionSheetSpec
import com.jboard.keyboard.settings.ui.KeysContentSheet
import com.jboard.keyboard.settings.ui.SPLIT_NARROW_CHEONJIIN_NOTE
import com.jboard.keyboard.settings.ui.SettingsDialogs
import com.jboard.keyboard.settings.ui.SizePositionStudioSheet
import com.jboard.keyboard.settings.ui.SizeStudioMode
import com.jboard.keyboard.settings.ui.TopBarSlotWarningKind
import com.jboard.keyboard.settings.ui.TopBarStudioSheet
import com.jboard.keyboard.settings.ui.applyNumbersAndSymbolsPreset
import com.jboard.keyboard.settings.ui.applySizeStudioMode
import com.jboard.keyboard.settings.ui.computeTopBarSlotWarnings
import com.jboard.keyboard.settings.ui.dockedWidthPositionInterlockSubtitle
import com.jboard.keyboard.settings.ui.effectiveEmojiKeyInKeyboardChecked
import com.jboard.keyboard.settings.ui.effectiveToolsKeyChecked
import com.jboard.keyboard.settings.ui.emojiKeyInKeyboardSubtitle
import com.jboard.keyboard.settings.ui.isDockedWidthPositionEnabled
import com.jboard.keyboard.settings.ui.isEmojiKeyInKeyboardEnabled
import com.jboard.keyboard.settings.ui.isToolsKeyEnabled
import com.jboard.keyboard.settings.ui.isTopPaddingEnabled
import com.jboard.keyboard.settings.ui.linkAndEmailKeysSubtitle
import com.jboard.keyboard.settings.ui.longPressNumbersSubtitle
import com.jboard.keyboard.settings.ui.quickEnableTopBarSlotRequirement
import com.jboard.keyboard.settings.ui.resetSizePositionPrefs
import com.jboard.keyboard.settings.ui.resolveSizeStudioMode
import com.jboard.keyboard.settings.ui.shouldShowCornerClipWarning
import com.jboard.keyboard.settings.ui.toolsKeySubtitle
import com.jboard.keyboard.theme.AppearanceConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class SettingsInterlockAndStudiosTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var appContext: Context
    private lateinit var prefs: KeyboardPreferences

    @Before
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
        appContext.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        I18n.load(appContext, "en")
        prefs = KeyboardPreferences(appContext)
    }

    @Composable
    private fun StudioTestHost(content: @Composable (SettingsDialogs) -> Unit) {
        var sheetSpec by remember { mutableStateOf<JboardActionSheetSpec?>(null) }
        var alertSpec by remember { mutableStateOf<IOSAlertSpec?>(null) }
        val dialogs = remember {
            SettingsDialogs(
                sheet = { sheetSpec = it },
                alert = { alertSpec = it }
            )
        }
        IOSSettingsTheme {
            Box(Modifier.fillMaxSize()) {
                content(dialogs)
                sheetSpec?.let { spec ->
                    JboardActionSheet(spec) { sheetSpec = null }
                }
                alertSpec?.let { spec ->
                    IOSAlertDialog(spec) { if (alertSpec === spec) alertSpec = null }
                }
            }
        }
    }

    private fun scrollAndClickTag(tag: String) {
        val node = compose.onNodeWithTag(tag, useUnmergedTree = false)
        try {
            node.performScrollTo()
        } catch (_: Throwable) {}
        node.performClick()
        compose.waitForIdle()
    }

    private fun scrollAndClickText(text: String) {
        val matches = compose.onAllNodesWithText(text)
        val count = matches.fetchSemanticsNodes().size
        assertTrue("Expected at least one node with text '$text'", count > 0)
        val node = matches[count - 1]
        try {
            node.performScrollTo()
        } catch (_: Throwable) {}
        node.performClick()
        compose.waitForIdle()
    }

    // ------------------------------------------------------------------ 1. Size & Position Studio

    @Test
    fun sizeStudioExclusiveOneOfFourModeSelectorClearsConflictsAndInterlocksDockedControls() {
        // Pure exclusivity check: applying any mode clears all other modes.
        prefs.floatingKeyboard = true
        prefs.splitKeyboard = true
        prefs.oneHandedMode = OneHandedMode.LEFT_DOCKED
        assertEquals(SizeStudioMode.FLOATING, resolveSizeStudioMode(prefs))

        applySizeStudioMode(prefs, SizeStudioMode.ONE_HANDED, OneHandedMode.LEFT_DOCKED)
        assertEquals(OneHandedMode.LEFT_DOCKED, prefs.oneHandedMode)
        assertFalse(prefs.splitKeyboard)
        assertFalse(prefs.floatingKeyboard)
        assertFalse(isDockedWidthPositionEnabled(SizeStudioMode.ONE_HANDED))
        assertTrue(dockedWidthPositionInterlockSubtitle(SizeStudioMode.ONE_HANDED)!!.contains("One-Handed"))

        applySizeStudioMode(prefs, SizeStudioMode.SPLIT)
        assertTrue(prefs.splitKeyboard)
        assertEquals(OneHandedMode.NORMAL, prefs.oneHandedMode)
        assertFalse(prefs.floatingKeyboard)
        assertFalse(isDockedWidthPositionEnabled(SizeStudioMode.SPLIT))

        applySizeStudioMode(prefs, SizeStudioMode.FLOATING)
        assertTrue(prefs.floatingKeyboard)
        assertFalse(prefs.splitKeyboard)
        assertEquals(OneHandedMode.NORMAL, prefs.oneHandedMode)
        assertFalse(isDockedWidthPositionEnabled(SizeStudioMode.FLOATING))

        applySizeStudioMode(prefs, SizeStudioMode.NORMAL)
        assertFalse(prefs.floatingKeyboard)
        assertFalse(prefs.splitKeyboard)
        assertEquals(OneHandedMode.NORMAL, prefs.oneHandedMode)
        assertTrue(isDockedWidthPositionEnabled(SizeStudioMode.NORMAL))
        assertNull(dockedWidthPositionInterlockSubtitle(SizeStudioMode.NORMAL))

        // UI verification inside SizePositionStudioSheet
        compose.setContent {
            StudioTestHost {
                SizePositionStudioSheet(prefs = prefs, appearance = AppearanceConfig(), onDone = {})
            }
        }
        compose.waitForIdle()

        // Normal mode: Keyboard Width enabled, mode-specific sliders hidden.
        compose.onNodeWithTag("slider_keyboard_width").assertIsEnabled()
        compose.onNodeWithText("One-Handed Width").assertDoesNotExist()
        compose.onNodeWithText("Split Center Gap").assertDoesNotExist()
        compose.onNodeWithText("Floating Width").assertDoesNotExist()

        // Switch to One-Handed: clears conflicts, shows One-Handed controls ONLY, disables docked width & position.
        scrollAndClickTag("mode_pill_one_handed")
        assertTrue(prefs.oneHandedMode != OneHandedMode.NORMAL)
        assertFalse(prefs.splitKeyboard)
        assertFalse(prefs.floatingKeyboard)
        compose.onNodeWithText("One-Handed Width").assertExists()
        compose.onNodeWithText("Split Center Gap").assertDoesNotExist()
        compose.onNodeWithText("Floating Width").assertDoesNotExist()
        compose.onNodeWithTag("slider_keyboard_width").assertIsNotEnabled()
        compose.onNodeWithTag("slider_horizontal_position").assertIsNotEnabled()

        scrollAndClickTag("one_handed_side_left")
        assertEquals(OneHandedMode.LEFT_DOCKED, prefs.oneHandedMode)

        // Switch to Split: clears One-Handed, shows Split controls + narrow-phone/Cheonjiin note ONLY.
        scrollAndClickTag("mode_pill_split")
        assertTrue(prefs.splitKeyboard)
        assertEquals(OneHandedMode.NORMAL, prefs.oneHandedMode)
        assertFalse(prefs.floatingKeyboard)
        compose.onNodeWithText("Split in Phone Landscape").assertExists()
        compose.onNodeWithText("Split Center Gap").assertExists()
        compose.onNodeWithTag("split_mode_note").assertExists()
        assertTrue(SPLIT_NARROW_CHEONJIIN_NOTE.contains("Cheonjiin"))
        compose.onNodeWithText("One-Handed Width").assertDoesNotExist()
        compose.onNodeWithText("Floating Width").assertDoesNotExist()
        compose.onNodeWithTag("slider_keyboard_width").assertIsNotEnabled()
        compose.onNodeWithTag("slider_horizontal_position").assertIsNotEnabled()

        // Switch to Floating: clears Split, shows Floating Width / Landscape Floating Width / Floating Opacity ONLY.
        scrollAndClickTag("mode_pill_floating")
        assertTrue(prefs.floatingKeyboard)
        assertFalse(prefs.splitKeyboard)
        assertEquals(OneHandedMode.NORMAL, prefs.oneHandedMode)
        compose.onNodeWithText("Floating Width").assertExists()
        compose.onNodeWithText("Landscape Floating Width").assertExists()
        compose.onNodeWithText("Floating Opacity").assertExists()
        compose.onNodeWithText("Split Center Gap").assertDoesNotExist()
        compose.onNodeWithTag("slider_keyboard_width").assertIsNotEnabled()
        compose.onNodeWithTag("slider_horizontal_position").assertIsNotEnabled()

        // Switch back to Normal: all ergonomic modes cleared, Keyboard Width re-enabled.
        scrollAndClickTag("mode_pill_normal")
        assertFalse(prefs.floatingKeyboard)
        assertFalse(prefs.splitKeyboard)
        assertEquals(OneHandedMode.NORMAL, prefs.oneHandedMode)
        compose.onNodeWithTag("slider_keyboard_width").assertIsEnabled()
    }

    @Test
    fun sizeStudioTopPaddingInterlockDisabledWhenTopBarShown() {
        prefs.showTopBar = true
        prefs.topCornerRadiusDp = 26
        prefs.topSpacingDp = 4

        assertFalse(isTopPaddingEnabled(showTopBar = true))
        assertFalse(shouldShowCornerClipWarning(showTopBar = true, topCornerRadiusDp = 26, topSpacingDp = 4))

        compose.setContent {
            StudioTestHost {
                SizePositionStudioSheet(prefs = prefs, appearance = AppearanceConfig(), onDone = {})
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag("slider_top_corner_radius").assertExists().assertIsEnabled()
        compose.onNodeWithTag("slider_top_padding").assertExists().assertIsNotEnabled()
        compose.onNodeWithTag("corner_clip_warning").assertDoesNotExist()
    }

    @Test
    fun sizeStudioCornerClipWarningOneTapFixAndResetDefaults() {
        prefs.showTopBar = false
        prefs.topCornerRadiusDp = 24
        prefs.topSpacingDp = 4
        prefs.floatingKeyboard = true
        prefs.floatingWidthPercent = 70
        prefs.keyboardHeightFactor = 1.25f
        prefs.landscapeHeightFactor = 1.15f
        prefs.landscapeTopSpacingDp = 18

        assertTrue(isTopPaddingEnabled(showTopBar = false))
        assertTrue(shouldShowCornerClipWarning(showTopBar = false, topCornerRadiusDp = 24, topSpacingDp = 4))
        assertFalse(shouldShowCornerClipWarning(showTopBar = false, topCornerRadiusDp = 19, topSpacingDp = 4))
        assertFalse(shouldShowCornerClipWarning(showTopBar = false, topCornerRadiusDp = 24, topSpacingDp = 8))

        compose.setContent {
            StudioTestHost {
                SizePositionStudioSheet(prefs = prefs, appearance = AppearanceConfig(), onDone = {})
            }
        }
        compose.waitForIdle()

        // Top Padding is enabled and corner-clip warning appears with 1-tap fix button.
        compose.onNodeWithTag("slider_top_padding").assertIsEnabled()
        compose.onNodeWithTag("corner_clip_warning").assertExists()
        scrollAndClickTag("fix_top_padding_14dp")
        assertEquals("1-tap fix must set topSpacingDp to 14dp", 14, prefs.topSpacingDp)
        compose.onNodeWithTag("corner_clip_warning").assertDoesNotExist()

        // Mutate corner radius & top padding again, then tap Reset in header.
        prefs.topCornerRadiusDp = 8
        prefs.topSpacingDp = 2
        scrollAndClickTag("size_studio_reset")

        assertEquals("Reset must restore topCornerRadiusDp to 26", 26, prefs.topCornerRadiusDp)
        assertEquals("Reset must restore topSpacingDp to 14", 14, prefs.topSpacingDp)
        assertEquals("Reset must restore floatingWidthPercent to 92", 92, prefs.floatingWidthPercent)
        assertFalse(prefs.floatingKeyboard)
        assertFalse(prefs.splitKeyboard)
        assertEquals(OneHandedMode.NORMAL, prefs.oneHandedMode)
        assertEquals(1.0f, prefs.keyboardHeightFactor, 0.001f)
        assertEquals(0f, prefs.landscapeHeightFactor, 0.001f)
        assertEquals(-1, prefs.landscapeTopSpacingDp)

        // Direct helper check
        prefs.topCornerRadiusDp = 0
        prefs.topSpacingDp = 30
        prefs.floatingWidthPercent = 60
        resetSizePositionPrefs(prefs)
        assertEquals(26, prefs.topCornerRadiusDp)
        assertEquals(14, prefs.topSpacingDp)
        assertEquals(92, prefs.floatingWidthPercent)
    }

    // ------------------------------------------------------------------ 2. Top Bar Studio

    @Test
    fun topBarStudioFourSlotPickerAll18ActionsAutoSwapAndToolbarTools() {
        compose.setContent {
            StudioTestHost { dialogs ->
                TopBarStudioSheet(prefs = prefs, dialogs = dialogs, onDone = {})
            }
        }
        compose.waitForIdle()

        // Visual schematic + all 4 slot tiles & rows rendered.
        compose.onNodeWithTag("top_bar_visual_strip").assertExists()
        for (i in 0 until TopBarSlotCatalog.SLOT_COUNT) {
            compose.onNodeWithTag("top_bar_slot_tile_$i").assertExists()
            compose.onNodeWithTag("top_bar_slot_row_$i").assertExists()
        }

        // Open slot picker for Left 2 (index 1, currently "none")
        scrollAndClickTag("top_bar_slot_row_1")
        compose.onNodeWithTag("top_bar_slot_picker").assertExists()
        assertEquals("Catalog must expose all 18 actions", 18, TopBarSlotCatalog.ACTIONS.size)
        compose.onNodeWithTag("slot_action_none").assertExists()
        compose.onNodeWithTag("slot_action_clipboard").assertExists()
        compose.onNodeWithTag("slot_action_copy").assertExists()

        // Pick "clipboard" (currently in Right 1 / index 3) -> auto-swaps with Left 2's previous "none".
        scrollAndClickTag("slot_action_clipboard")
        assertEquals(
            listOf(
                TopBarSlotCatalog.ACTION_DICTATION,
                TopBarSlotCatalog.ACTION_CLIPBOARD,
                TopBarSlotCatalog.ACTION_NONE,
                TopBarSlotCatalog.ACTION_NONE
            ),
            prefs.topBarSlots
        )

        // Open Left 1 (index 0, currently "dictation") and pick "clipboard" (in index 1) -> auto-swaps!
        scrollAndClickTag("top_bar_slot_row_0")
        scrollAndClickTag("slot_action_clipboard")
        assertEquals(
            listOf(
                TopBarSlotCatalog.ACTION_CLIPBOARD,
                TopBarSlotCatalog.ACTION_DICTATION,
                TopBarSlotCatalog.ACTION_NONE,
                TopBarSlotCatalog.ACTION_NONE
            ),
            prefs.topBarSlots
        )

        // Open Toolbar Tools (⋮)
        scrollAndClickText("Toolbar Tools (⋮)")
        compose.onNodeWithTag("toolbar_sheet").assertExists()
        scrollAndClickText("Done")
        compose.onNodeWithTag("toolbar_sheet").assertDoesNotExist()
    }

    @Test
    fun topBarStudioShowTopBarMasterInterlockDimsSlotsAndOffersSizeStudioShortcut() {
        var openedSizeStudio = false
        compose.setContent {
            StudioTestHost { dialogs ->
                TopBarStudioSheet(
                    prefs = prefs,
                    dialogs = dialogs,
                    onOpenSizeStudio = { openedSizeStudio = true },
                    onDone = {}
                )
            }
        }
        compose.waitForIdle()

        // Initially Show Top Bar is ON: Predictive Text and 4 slots are enabled.
        assertTrue(prefs.showTopBar)
        compose.onNodeWithText("Predictive Text").assertIsEnabled()
        compose.onNodeWithTag("top_bar_slot_row_0").assertIsEnabled()
        compose.onNodeWithTag("top_bar_hidden_note").assertDoesNotExist()

        // Toggle Show Top Bar OFF -> Predictive Text & 4 corner slots disabled; hidden note + Size Studio button appear.
        scrollAndClickText("Show Top Bar")
        assertFalse(prefs.showTopBar)
        compose.onNodeWithText("Predictive Text").assertIsNotEnabled()
        for (i in 0 until TopBarSlotCatalog.SLOT_COUNT) {
            compose.onNodeWithTag("top_bar_slot_row_$i").assertIsNotEnabled()
        }
        compose.onNodeWithTag("top_bar_hidden_note").assertExists()
        scrollAndClickTag("open_size_studio_from_top_bar")
        assertTrue("Adjust Top Padding button must invoke onOpenSizeStudio", openedSizeStudio)
    }

    @Test
    fun topBarStudioFeatureDisabledWarningsAndOneTapQuickEnable() {
        prefs.topBarSlots = listOf(
            TopBarSlotCatalog.ACTION_DICTATION,
            TopBarSlotCatalog.ACTION_LANGUAGE,
            TopBarSlotCatalog.ACTION_NONE,
            TopBarSlotCatalog.ACTION_CLIPBOARD
        )
        prefs.dictationEnabled = false
        prefs.clipboardHistoryEnabled = false
        prefs.enabledLanguages = listOf(LanguageLayout.QWERTY)

        val initialWarnings = computeTopBarSlotWarnings(
            slots = prefs.topBarSlots,
            dictationEnabled = prefs.dictationEnabled,
            clipboardHistoryEnabled = prefs.clipboardHistoryEnabled,
            enabledLanguageCount = prefs.enabledLanguages.size
        )
        assertEquals(3, initialWarnings.size)
        assertEquals(
            setOf(
                TopBarSlotWarningKind.DICTATION_DISABLED,
                TopBarSlotWarningKind.CLIPBOARD_DISABLED,
                TopBarSlotWarningKind.SINGLE_LANGUAGE
            ),
            initialWarnings.map { it.kind }.toSet()
        )

        compose.setContent {
            StudioTestHost { dialogs ->
                TopBarStudioSheet(prefs = prefs, dialogs = dialogs, onDone = {})
            }
        }
        compose.waitForIdle()

        // All 3 warning badges & quick-fix banners appear.
        compose.onNodeWithTag("top_bar_warning_badge_dictation_disabled", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("top_bar_warning_badge_clipboard_disabled", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("top_bar_warning_badge_single_language", useUnmergedTree = true).assertExists()

        // 1-tap quick-enable Dictation
        scrollAndClickTag("top_bar_quick_fix_dictation_disabled")
        assertTrue(prefs.dictationEnabled)
        compose.onNodeWithTag("top_bar_warning_dictation_disabled").assertDoesNotExist()

        // 1-tap quick-enable Clipboard
        scrollAndClickTag("top_bar_quick_fix_clipboard_disabled")
        assertTrue(prefs.clipboardHistoryEnabled)
        compose.onNodeWithTag("top_bar_warning_clipboard_disabled").assertDoesNotExist()

        // 1-tap quick-enable 2nd Language
        scrollAndClickTag("top_bar_quick_fix_single_language")
        assertTrue("1-tap fix must enable at least 2 languages", prefs.enabledLanguages.size >= 2)
        compose.onNodeWithTag("top_bar_warning_single_language").assertDoesNotExist()

        // Pure helper sanity check when already enabled
        quickEnableTopBarSlotRequirement(prefs, TopBarSlotWarningKind.SINGLE_LANGUAGE)
        assertTrue(prefs.enabledLanguages.size >= 2)
    }

    // ------------------------------------------------------------------ 3. Bottom Bar & Menus Studio

    @Test
    fun bottomBarMenusSheetInterlocksAndQuickMenuEditors() {
        // Pure interlock truth table
        assertTrue(isEmojiKeyInKeyboardEnabled(keysBelow = true))
        assertFalse(isToolsKeyEnabled(keysBelow = true))
        assertFalse(isEmojiKeyInKeyboardEnabled(keysBelow = false))
        assertTrue(isToolsKeyEnabled(keysBelow = false))
        assertTrue(effectiveEmojiKeyInKeyboardChecked(keysBelow = false, emojiKeyInRow = false, toolsKey = false))
        assertFalse(effectiveEmojiKeyInKeyboardChecked(keysBelow = false, emojiKeyInRow = true, toolsKey = true))
        assertFalse(effectiveToolsKeyChecked(keysBelow = true, toolsKey = true))
        assertTrue(effectiveToolsKeyChecked(keysBelow = false, toolsKey = true))
        assertTrue(emojiKeyInKeyboardSubtitle(keysBelow = true, emojiKeyInRow = true, toolsKey = false, languageCount = 3).contains("Globe"))
        assertTrue(toolsKeySubtitle(keysBelow = true, toolsKey = false).contains("Turn off Keys Below"))

        prefs.keysBelowKeyboard = true
        prefs.emojiKeyInRow = false
        prefs.toolsKey = false

        compose.setContent {
            StudioTestHost { dialogs ->
                BottomBarMenusSheet(prefs = prefs, dialogs = dialogs, onDone = {})
            }
        }
        compose.waitForIdle()

        // With Keys Below ON: Emoji Key in Keyboard is enabled, Tools Key (⋮) is disabled.
        compose.onNodeWithText("Emoji Key in Keyboard").assertIsEnabled()
        compose.onNodeWithText("Tools Key (⋮)").assertIsNotEnabled()

        scrollAndClickText("Emoji Key in Keyboard")
        assertTrue(prefs.emojiKeyInRow)

        // Turn Keys Below OFF: Emoji Key in Keyboard becomes disabled, Tools Key (⋮) becomes enabled!
        scrollAndClickText("Keys Below the Keyboard")
        assertFalse(prefs.keysBelowKeyboard)
        compose.onNodeWithText("Emoji Key in Keyboard").assertIsNotEnabled()
        compose.onNodeWithText("Tools Key (⋮)").assertIsEnabled()

        scrollAndClickText("Tools Key (⋮)")
        assertTrue(prefs.toolsKey)

        // Open Globe Quick Menu Editor
        scrollAndClickText("Quick Menu (Hold Emoji / Globe)")
        compose.onNodeWithTag("globe_menu_sheet").assertExists()
        scrollAndClickText("Done")
        compose.onNodeWithTag("globe_menu_sheet").assertDoesNotExist()

        // Open Period Quick Menu Editor
        scrollAndClickText("Quick Menu (Hold Period .)")
        compose.onNodeWithTag("period_menu_sheet").assertExists()
        scrollAndClickText("Done")
        compose.onNodeWithTag("period_menu_sheet").assertDoesNotExist()
    }

    // ------------------------------------------------------------------ 4. Keys & Content Studio

    @Test
    fun keysContentSheetControlsInterlocksPresetAndLayoutEditors() {
        // Pure interlock & preset checks
        assertTrue(
            linkAndEmailKeysSubtitle(webKeys = true, showCommaKey = true, showPeriodKey = false)
                .contains("Overrides Comma")
        )
        assertTrue(
            longPressNumbersSubtitle(showNumberRow = true, longPressNumbers = true)
                .contains("Dedicated Number Row")
        )

        compose.setContent {
            StudioTestHost { dialogs ->
                KeysContentSheet(prefs = prefs, dialogs = dialogs, onDone = {})
            }
        }
        compose.waitForIdle()

        // Toggle Dedicated Number Row, Comma Key, Period Key, Gboard-Style Symbols
        scrollAndClickText("Dedicated Number Row")
        assertTrue(prefs.showNumberRow)
        scrollAndClickText("Comma Key (,)")
        assertTrue(prefs.showCommaKey)
        scrollAndClickText("Period Key (.)")
        assertTrue(prefs.showPeriodKey)
        scrollAndClickText("Gboard-Style Symbols")
        assertTrue(prefs.gboardSymbols)

        // Verify Space Bar Text, Your Symbols (#+=), Long-Press Delay, Remap & Custom Keys exist.
        compose.onNodeWithText("Space Bar Text").assertExists()
        compose.onNodeWithText("Your Symbols (#+=)").assertExists()
        compose.onNodeWithTag("slider_long_press_delay").assertExists()
        compose.onNodeWithText("Remap & Custom Keys").assertExists()

        // 1-tap Numbers & Symbols on Letters preset
        scrollAndClickText("Numbers & Symbols on Letters")
        assertTrue(prefs.longPressNumbers)
        assertTrue(prefs.symbolHints)
        assertEquals(200, prefs.longPressDelayMs)
        compose.onNodeWithText("200 ms").assertExists()

        // Toggle Symbol Hints & Long-Press for Numbers
        scrollAndClickText("Symbol Hints")
        assertFalse(prefs.symbolHints)
        scrollAndClickText("Long-Press for Numbers")
        assertFalse(prefs.longPressNumbers)

        // Popup Order sheet
        scrollAndClickText("Popup Order")
        scrollAndClickText("Yours First")
        assertEquals("mine", prefs.popupOrder)

        // Layout Editor nested sheet
        scrollAndClickText("Layout Editor")
        compose.onNodeWithTag("layoutPreview").assertExists()
        scrollAndClickText("Done")
        compose.onNodeWithTag("layoutPreview").assertDoesNotExist()

        // Custom Layouts nested sheet
        scrollAndClickText("Custom Layouts")
        compose.onNodeWithTag("custom_layouts").assertExists()
        scrollAndClickText("Done")
        compose.onNodeWithTag("custom_layouts").assertDoesNotExist()

        // Pure preset helper verification
        prefs.longPressNumbers = false
        prefs.symbolHints = false
        prefs.longPressDelayMs = 450
        applyNumbersAndSymbolsPreset(prefs)
        assertTrue(prefs.longPressNumbers)
        assertTrue(prefs.symbolHints)
        assertEquals(200, prefs.longPressDelayMs)
        assertNotNull(prefs.customSymbols)
    }
}
