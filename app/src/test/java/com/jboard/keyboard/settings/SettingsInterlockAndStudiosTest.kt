package com.jboard.keyboard.settings

import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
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
import com.jboard.keyboard.i18n.I18n
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.layout.OneHandedMode
import com.jboard.keyboard.settings.ui.BILINGUAL_EN_VI_SUBTITLE
import com.jboard.keyboard.settings.ui.BottomBarMenusSheet
import com.jboard.keyboard.settings.ui.CHEONJIIN_INFO_BANNER_TEXT
import com.jboard.keyboard.settings.ui.EmojiToolsSheet
import com.jboard.keyboard.settings.ui.GesturesSheet
import com.jboard.keyboard.settings.ui.IOSAlertDialog
import com.jboard.keyboard.settings.ui.IOSAlertSpec
import com.jboard.keyboard.settings.ui.IOSSettingsTheme
import com.jboard.keyboard.settings.ui.JboardActionSheet
import com.jboard.keyboard.settings.ui.JboardActionSheetSpec
import com.jboard.keyboard.settings.ui.JboardSettingsScreen
import com.jboard.keyboard.settings.ui.KeysContentSheet
import com.jboard.keyboard.settings.ui.KoreanSettingsSheet
import com.jboard.keyboard.settings.ui.SPLIT_NARROW_CHEONJIIN_NOTE
import com.jboard.keyboard.settings.ui.SettingsDialogs
import com.jboard.keyboard.settings.ui.SettingsTab
import com.jboard.keyboard.settings.ui.SizePositionStudioSheet
import com.jboard.keyboard.settings.ui.SizeStudioMode
import com.jboard.keyboard.settings.ui.TopBarSlotWarningKind
import com.jboard.keyboard.settings.ui.TopBarStudioSheet
import com.jboard.keyboard.settings.ui.TouchAccuracySheet
import com.jboard.keyboard.settings.ui.TouchOffsetResetter
import com.jboard.keyboard.settings.ui.VietnameseSettingsSheet
import com.jboard.keyboard.settings.ui.applyNumbersAndSymbolsPreset
import com.jboard.keyboard.settings.ui.applySizeStudioMode
import com.jboard.keyboard.settings.ui.computeTopBarSlotWarnings
import com.jboard.keyboard.settings.ui.dockedWidthPositionInterlockSubtitle
import com.jboard.keyboard.settings.ui.dragSelectedTextSubtitle
import com.jboard.keyboard.settings.ui.effectiveEmojiKeyInKeyboardChecked
import com.jboard.keyboard.settings.ui.effectiveToolsKeyChecked
import com.jboard.keyboard.settings.ui.emojiKeyInKeyboardSubtitle
import com.jboard.keyboard.settings.ui.enableNumberRowForVni
import com.jboard.keyboard.settings.ui.isCheonjiinLayout
import com.jboard.keyboard.settings.ui.isDockedWidthPositionEnabled
import com.jboard.keyboard.settings.ui.isDragSelectedTextEnabled
import com.jboard.keyboard.settings.ui.isEmojiKeyInKeyboardEnabled
import com.jboard.keyboard.settings.ui.isKoreanTenseShortcutsEnabled
import com.jboard.keyboard.settings.ui.isSwipeUndoRedoEnabled
import com.jboard.keyboard.settings.ui.isToolsKeyEnabled
import com.jboard.keyboard.settings.ui.isTopPaddingEnabled
import com.jboard.keyboard.settings.ui.koreanDoubleTapTenseSubtitle
import com.jboard.keyboard.settings.ui.koreanLongPressTenseSubtitle
import com.jboard.keyboard.settings.ui.linkAndEmailKeysSubtitle
import com.jboard.keyboard.settings.ui.longPressNumbersSubtitle
import com.jboard.keyboard.settings.ui.quickEnableTopBarSlotRequirement
import com.jboard.keyboard.settings.ui.resetSizePositionPrefs
import com.jboard.keyboard.settings.ui.resolveSizeStudioMode
import com.jboard.keyboard.settings.ui.shouldShowCornerClipWarning
import com.jboard.keyboard.settings.ui.shouldShowSpaceSwipeSingleLanguageWarning
import com.jboard.keyboard.settings.ui.shouldShowVniNumberRowBanner
import com.jboard.keyboard.settings.ui.spaceSwipeActionSubtitle
import com.jboard.keyboard.settings.ui.swipeUndoRedoSubtitle
import com.jboard.keyboard.settings.ui.toolsKeySubtitle
import com.jboard.keyboard.settings.ui.vietnameseToneStyleSubtitle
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
import org.robolectric.util.ReflectionHelpers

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

    // ------------------------------------------------------------------ 5. Vietnamese Settings Sheet

    @Test
    fun vietnameseSheetVniNumberRowBannerAndOneTapEnablePlusToneAndBilingualControls() {
        // Pure interlock truth table
        assertFalse(shouldShowVniNumberRowBanner(KeyboardPreferences.VI_INPUT_TELEX, showNumberRow = false, longPressNumbers = false))
        assertTrue(shouldShowVniNumberRowBanner(KeyboardPreferences.VI_INPUT_VNI, showNumberRow = false, longPressNumbers = false))
        assertFalse(shouldShowVniNumberRowBanner(KeyboardPreferences.VI_INPUT_VNI, showNumberRow = true, longPressNumbers = false))
        assertFalse(shouldShowVniNumberRowBanner(KeyboardPreferences.VI_INPUT_VNI, showNumberRow = false, longPressNumbers = true))

        assertTrue(vietnameseToneStyleSubtitle(true).contains("Telex & VNI"))
        assertTrue(vietnameseToneStyleSubtitle(true).contains("hoà"))
        assertTrue(vietnameseToneStyleSubtitle(false).contains("Telex & VNI"))
        assertTrue(vietnameseToneStyleSubtitle(false).contains("hòa"))
        assertTrue(BILINGUAL_EN_VI_SUBTITLE.contains("Latin Multilingual"))

        prefs.viInputMethod = KeyboardPreferences.VI_INPUT_TELEX
        prefs.showNumberRow = false
        prefs.longPressNumbers = false

        compose.setContent {
            StudioTestHost { dialogs ->
                VietnameseSettingsSheet(prefs = prefs, dialogs = dialogs, onDone = {})
            }
        }
        compose.waitForIdle()

        // Default Telex: VNI Number Row banner is hidden.
        compose.onNodeWithTag("vietnamese_settings_sheet").assertExists()
        compose.onNodeWithTag("vni_number_row_banner").assertDoesNotExist()

        // Switch Vietnamese Input Method to VNI -> Number Row interlock banner & 1-tap button appear!
        scrollAndClickText("Vietnamese Input Method")
        scrollAndClickText("VNI")
        assertEquals(KeyboardPreferences.VI_INPUT_VNI, prefs.viInputMethod)
        compose.onNodeWithTag("vni_number_row_banner").assertExists()
        compose.onNodeWithText("Turn on Number Row (1–0)").assertExists()

        // 1-tap button enables Dedicated Number Row and clears the banner.
        scrollAndClickTag("vni_enable_number_row_btn")
        assertTrue("1-tap VNI button must enable showNumberRow", prefs.showNumberRow)
        compose.onNodeWithTag("vni_number_row_banner").assertDoesNotExist()

        // Toggle Vietnamese Tone Style (Modern Jboard) and Bilingual EN + VI
        scrollAndClickText("Vietnamese Tone Style (Modern Jboard)")
        assertFalse(prefs.viModernIosTone)
        scrollAndClickText("Bilingual EN + VI")
        assertTrue(prefs.bilingualEnViEnabled)

        // Pure helper sanity check
        prefs.showNumberRow = false
        enableNumberRowForVni(prefs)
        assertTrue(prefs.showNumberRow)
    }

    // ------------------------------------------------------------------ 6. Korean Settings Sheet

    @Test
    fun koreanSheetCheonjiinDisablesBothTenseTogglesAndShowsInfoBanner() {
        // Pure interlock truth table
        assertFalse(isCheonjiinLayout(KeyboardPreferences.KO_LAYOUT_2BEOLSIK))
        assertTrue(isKoreanTenseShortcutsEnabled(KeyboardPreferences.KO_LAYOUT_2BEOLSIK))
        assertTrue(isCheonjiinLayout(KeyboardPreferences.KO_LAYOUT_CHEONJIIN))
        assertFalse(isKoreanTenseShortcutsEnabled(KeyboardPreferences.KO_LAYOUT_CHEONJIIN))
        assertTrue(koreanLongPressTenseSubtitle(KeyboardPreferences.KO_LAYOUT_CHEONJIIN).contains("Cheonjiin"))
        assertTrue(koreanDoubleTapTenseSubtitle(KeyboardPreferences.KO_LAYOUT_CHEONJIIN).contains("Cheonjiin"))
        assertTrue(CHEONJIIN_INFO_BANNER_TEXT.contains("3×4"))
        assertTrue(CHEONJIIN_INFO_BANNER_TEXT.contains("Number Row"))
        assertTrue(CHEONJIIN_INFO_BANNER_TEXT.contains("Glide"))
        assertTrue(CHEONJIIN_INFO_BANNER_TEXT.contains("Split"))

        prefs.koLayoutStyle = KeyboardPreferences.KO_LAYOUT_2BEOLSIK
        prefs.koHanjaSuggestions = true
        prefs.koreanLongPressTense = true
        prefs.koDoubleTapTense = false

        compose.setContent {
            StudioTestHost { dialogs ->
                KoreanSettingsSheet(prefs = prefs, dialogs = dialogs, onDone = {})
            }
        }
        compose.waitForIdle()

        // In 2-Beolsik: BOTH tense toggles are enabled and Cheonjiin banner is hidden.
        compose.onNodeWithTag("korean_settings_sheet").assertExists()
        compose.onNodeWithTag("cheonjiin_info_banner").assertDoesNotExist()
        compose.onNodeWithText("Long-Press for Tense Consonants").assertIsEnabled()
        compose.onNodeWithText("Double-Tap for Tense Consonants").assertIsEnabled()

        scrollAndClickText("Korean Hanja Suggestions")
        assertFalse(prefs.koHanjaSuggestions)
        scrollAndClickText("Double-Tap for Tense Consonants")
        assertTrue(prefs.koDoubleTapTense)

        // Switch Korean Layout to Cheonjiin -> BOTH tense toggles disable/dim + info banner shows!
        scrollAndClickText("Korean Layout")
        scrollAndClickText("Cheonjiin")
        assertEquals(KeyboardPreferences.KO_LAYOUT_CHEONJIIN, prefs.koLayoutStyle)
        compose.onNodeWithTag("cheonjiin_info_banner").assertExists()
        compose.onNodeWithText("Long-Press for Tense Consonants").assertIsNotEnabled()
        compose.onNodeWithText("Double-Tap for Tense Consonants").assertIsNotEnabled()

        // Switch back to 2-Beolsik -> BOTH tense toggles re-enable and banner hides.
        scrollAndClickText("Korean Layout")
        scrollAndClickText("2-Beolsik")
        assertEquals(KeyboardPreferences.KO_LAYOUT_2BEOLSIK, prefs.koLayoutStyle)
        compose.onNodeWithTag("cheonjiin_info_banner").assertDoesNotExist()
        compose.onNodeWithText("Long-Press for Tense Consonants").assertIsEnabled()
        compose.onNodeWithText("Double-Tap for Tense Consonants").assertIsEnabled()
    }

    // ------------------------------------------------------------------ 7. Gestures Sheet

    @Test
    fun gesturesSheetDragSelectedTextLocksWithoutTrackpadOrCursorAndSingleLangWarningShows() {
        // Pure interlock truth table
        assertTrue(isDragSelectedTextEnabled(spacebarTrackpadEnabled = true, spaceSwipeAction = KeyboardPreferences.SPACE_SWIPE_OFF))
        assertTrue(isDragSelectedTextEnabled(spacebarTrackpadEnabled = false, spaceSwipeAction = KeyboardPreferences.SPACE_SWIPE_CURSOR))
        assertFalse(isDragSelectedTextEnabled(spacebarTrackpadEnabled = false, spaceSwipeAction = KeyboardPreferences.SPACE_SWIPE_LANGUAGE))
        assertFalse(isDragSelectedTextEnabled(spacebarTrackpadEnabled = false, spaceSwipeAction = KeyboardPreferences.SPACE_SWIPE_OFF))
        assertTrue(dragSelectedTextSubtitle(false, KeyboardPreferences.SPACE_SWIPE_OFF).contains("Spacebar Cursor Trackpad"))
        assertTrue(shouldShowSpaceSwipeSingleLanguageWarning(KeyboardPreferences.SPACE_SWIPE_LANGUAGE, 1))
        assertFalse(shouldShowSpaceSwipeSingleLanguageWarning(KeyboardPreferences.SPACE_SWIPE_LANGUAGE, 2))
        assertFalse(shouldShowSpaceSwipeSingleLanguageWarning(KeyboardPreferences.SPACE_SWIPE_CURSOR, 1))
        assertTrue(spaceSwipeActionSubtitle(KeyboardPreferences.SPACE_SWIPE_LANGUAGE, 1).contains("2+"))

        prefs.showTopBar = true
        prefs.gestureTypingEnabled = true
        prefs.spacebarTrackpadEnabled = true
        prefs.spaceSwipeAction = KeyboardPreferences.SPACE_SWIPE_CURSOR
        prefs.enabledLanguages = listOf(LanguageLayout.QWERTY)

        compose.setContent {
            StudioTestHost { dialogs ->
                GesturesSheet(prefs = prefs, dialogs = dialogs, onDone = {})
            }
        }
        compose.waitForIdle()

        // Glide ON shows Show Swipe Trail; toggling Glide OFF hides Show Swipe Trail.
        compose.onNodeWithText("Show Swipe Trail").assertExists()
        scrollAndClickText("Glide / Gesture Typing")
        assertFalse(prefs.gestureTypingEnabled)
        compose.onNodeWithText("Show Swipe Trail").assertDoesNotExist()

        // Drag Selected Text & Swipe Top Bar to Undo and Redo start enabled.
        compose.onNodeWithText("Drag Selected Text").assertIsEnabled()
        compose.onNodeWithText("Swipe Top Bar to Undo and Redo").assertIsEnabled()

        // Switch Spacebar Swipe Action to Switch Language (with 1 language) -> single-lang warning appears.
        scrollAndClickText("Spacebar Swipe Action")
        scrollAndClickText("Switch Language")
        assertEquals(KeyboardPreferences.SPACE_SWIPE_LANGUAGE, prefs.spaceSwipeAction)
        compose.onNodeWithTag("space_swipe_single_lang_warning").assertExists()
        // Trackpad is still ON, so Drag Selected Text stays enabled.
        compose.onNodeWithText("Drag Selected Text").assertIsEnabled()

        // Turn Spacebar Cursor Trackpad OFF -> both trackpad and space-swipe-cursor are off -> Drag Selected Text LOCKS!
        scrollAndClickText("Spacebar Cursor Trackpad")
        assertFalse(prefs.spacebarTrackpadEnabled)
        compose.onNodeWithText("Drag Selected Text").assertIsNotEnabled()

        // Switch Spacebar Swipe Action to Off -> Drag Selected Text remains locked; single-lang warning hides.
        scrollAndClickText("Spacebar Swipe Action")
        scrollAndClickText("Off")
        assertEquals(KeyboardPreferences.SPACE_SWIPE_OFF, prefs.spaceSwipeAction)
        compose.onNodeWithTag("space_swipe_single_lang_warning").assertDoesNotExist()
        compose.onNodeWithText("Drag Selected Text").assertIsNotEnabled()

        // Switch Spacebar Swipe Action back to Move Cursor -> Drag Selected Text unlocks!
        scrollAndClickText("Spacebar Swipe Action")
        scrollAndClickText("Move Cursor")
        assertEquals(KeyboardPreferences.SPACE_SWIPE_CURSOR, prefs.spaceSwipeAction)
        compose.onNodeWithText("Drag Selected Text").assertIsEnabled()

        // Swipe Left on ⌫ to Delete Words persists.
        scrollAndClickText("Swipe Left on ⌫ to Delete Words")
        assertFalse(prefs.swipeToDeleteWords)
    }

    @Test
    fun gesturesSheetSwipeUndoRedoLocksWhenTopBarHidden() {
        assertFalse(isSwipeUndoRedoEnabled(showTopBar = false))
        assertTrue(isSwipeUndoRedoEnabled(showTopBar = true))
        assertTrue(swipeUndoRedoSubtitle(showTopBar = false).contains("Show Top Bar"))

        prefs.showTopBar = false

        compose.setContent {
            StudioTestHost { dialogs ->
                GesturesSheet(prefs = prefs, dialogs = dialogs, onDone = {})
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("Swipe Top Bar to Undo and Redo").assertExists().assertIsNotEnabled()
    }

    // ------------------------------------------------------------------ 8. Touch Accuracy Sheet

    @Test
    fun touchAccuracySheetTogglesAndResetConfirmAlert() {
        prefs.dynamicHitTarget = true
        prefs.adaptiveTouchOffset = true

        compose.setContent {
            StudioTestHost { dialogs ->
                TouchAccuracySheet(prefs = prefs, dialogs = dialogs, onDone = {})
            }
        }
        compose.waitForIdle()

        compose.onNodeWithTag("touch_accuracy_sheet").assertExists()
        scrollAndClickText("Dynamic Hit-Target Resizing")
        assertFalse(prefs.dynamicHitTarget)
        scrollAndClickText("Adaptive Touch Offset")
        assertFalse(prefs.adaptiveTouchOffset)

        // Tap Reset Learned Touch Offsets -> confirm alert -> Reset clears offsets and records timestamp
        scrollAndClickText("Reset Learned Touch Offsets")
        compose.onNodeWithText("Reset Learned Touch Offsets?").assertExists()
        scrollAndClickText("Reset")

        val resetAt = appContext.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)
            .getLong(TouchOffsetResetter.PREF_RESET_AT, 0L)
        assertTrue("Confirming reset must bump touch_offsets_reset_at timestamp", resetAt > 0L)
    }

    // ------------------------------------------------------------------ 9. Emoji Tools Sheet

    @Test
    fun emojiToolsSheetPreservesOemAndNothingOsGuidesAndEmojiToggle() {
        val prevManufacturer = Build.MANUFACTURER
        val prevBrand = Build.BRAND
        val prevModel = Build.MODEL
        try {
            ReflectionHelpers.setStaticField(Build::class.java, "MANUFACTURER", "Samsung")
            ReflectionHelpers.setStaticField(Build::class.java, "BRAND", "samsung")
            ReflectionHelpers.setStaticField(Build::class.java, "MODEL", "SM-G986N")

            var showNothing by mutableStateOf(false)
            prefs.iosEmojiFont = true

            compose.setContent {
                StudioTestHost { dialogs ->
                    if (!showNothing) {
                        EmojiToolsSheet(prefs = prefs, dialogs = dialogs, onDone = {})
                    } else {
                        EmojiToolsSheet(prefs = prefs, dialogs = dialogs, onDone = {})
                    }
                }
            }
            compose.waitForIdle()

            // Non-Nothing OEM mode: toggle, Auto-Apply, OEM guide, Export
            compose.onNodeWithTag("emoji_tools_sheet").assertExists()
            compose.onNodeWithText("Jboard Emoji in Keyboard").assertExists()
            compose.onNodeWithText("🚀 Auto-Apply Jboard Emojis on Samsung").assertExists()
            compose.onNodeWithText("How 1-Tap Jboard Emoji Apply Works on Samsung").assertExists()
            compose.onNodeWithText("Export Jboard Emoji Font").assertExists()

            // Open OEM guide alert
            scrollAndClickText("How 1-Tap Jboard Emoji Apply Works on Samsung")
            compose.onNodeWithText("Samsung Galaxy (One UI) Jboard Emoji Guide").assertExists()
            scrollAndClickText("Got It")

            // Toggle Jboard Emoji in Keyboard OFF
            scrollAndClickText("Jboard Emoji in Keyboard")
            assertFalse(prefs.iosEmojiFont)

            // Switch simulated device to Nothing Phone and verify Nothing OS 3-step guide
            ReflectionHelpers.setStaticField(Build::class.java, "MANUFACTURER", "Nothing")
            ReflectionHelpers.setStaticField(Build::class.java, "BRAND", "Nothing")
            ReflectionHelpers.setStaticField(Build::class.java, "MODEL", "A065")
            showNothing = true
            compose.waitForIdle()

            compose.onNodeWithText("How to Apply Jboard Emojis on Nothing Phone").assertExists()
            compose.onNodeWithText("Export Jboard Emoji Font").assertExists()
            scrollAndClickText("How to Apply Jboard Emojis on Nothing Phone")
            compose.onNodeWithText("Nothing Phone Jboard Emoji Guide (No Root)").assertExists()
            scrollAndClickText("Got It")
        } finally {
            ReflectionHelpers.setStaticField(Build::class.java, "MANUFACTURER", prevManufacturer)
            ReflectionHelpers.setStaticField(Build::class.java, "BRAND", prevBrand)
            ReflectionHelpers.setStaticField(Build::class.java, "MODEL", prevModel)
        }
    }

    // ------------------------------------------------------------------ 10. Settings v3 Completeness & Zero-Duplicate Audit

    @Test
    fun settingsV3CompletenessAndZeroDuplicateAudit() {
        compose.setContent {
            IOSSettingsTheme {
                JboardSettingsScreen(prefs)
            }
        }
        compose.waitForIdle()

        fun openTab(tab: SettingsTab) {
            compose.onNodeWithTag("tab_${tab.name}").performClick()
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(400)
            compose.waitForIdle()
            compose.onNodeWithTag("page_${tab.name}").assertIsDisplayed()
        }

        fun tapInContainer(containerTag: String, text: String) {
            compose.onNode(
                hasAnyAncestor(hasTestTag(containerTag))
                    .and(hasText(text))
                    .and(hasClickAction())
            )
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
        }

        fun closeTopOverlay(overlayTag: String) {
            compose.onNode(
                hasAnyAncestor(hasTestTag(overlayTag))
                    .and(hasText("Done"))
                    .and(hasClickAction())
            )
                .performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
            compose.onNodeWithTag(overlayTag).assertDoesNotExist()
        }

        // (a) All 5 tabs render cleanly with zero crashes + (c) Zero duplicate preference titles across the 5 main tabs
        val nonPrefLabels = setOf("Open Settings", "Choose", "Done", "1", "2", "3", "Try the keyboard here…")
        val titleLocations = LinkedHashMap<String, MutableList<Pair<SettingsTab, String>>>()
        for (tab in SettingsTab.entries) {
            openTab(tab)
            val nodes = compose.onAllNodes(hasAnyAncestor(hasTestTag("page_${tab.name}")), useUnmergedTree = false)
                .fetchSemanticsNodes()
            val tabTitles = ArrayList<String>()
            for (n in nodes) {
                val isInteractiveRow =
                    n.config.getOrNull(SemanticsActions.OnClick) != null ||
                        n.config.getOrNull(SemanticsProperties.Role) == Role.Switch
                if (!isInteractiveRow) continue
                val texts = n.config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty()
                val title = texts.firstOrNull()?.trim().orEmpty()
                if (title.isEmpty() || title in nonPrefLabels) continue
                val subtitle = texts.getOrNull(1)?.trim().orEmpty()
                tabTitles += title
                titleLocations.getOrPut(title) { mutableListOf() }.add(tab to subtitle)
            }
            val intraTabDups = tabTitles.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
            assertTrue("Duplicate preference titles inside ${tab.name}: $intraTabDups", intraTabDups.isEmpty())
        }

        val crossTabDups = titleLocations.filterValues { it.size > 1 }
        // Only known intentional cross-tab homonym: Typing sentence auto-cap vs Dictation voice auto-cap
        // (distinct prefs: autoCapitalizationEnabled vs dictationAutoPunctuation; JboardUxWave4Test asserts exact text).
        val unexpectedCrossTabDups = crossTabDups.filterKeys { it != "Auto-Capitalization" }
        assertTrue("Unexpected duplicate preference titles across the 5 main tabs: $unexpectedCrossTabDups", unexpectedCrossTabDups.isEmpty())
        crossTabDups["Auto-Capitalization"]?.let { occ ->
            assertEquals("Auto-Capitalization should appear only in TYPING and TOOLS (Dictation)", setOf(SettingsTab.TYPING, SettingsTab.TOOLS), occ.map { it.first }.toSet())
            assertEquals("Auto-Capitalization rows must have distinct subtitles", occ.size, occ.map { it.second }.toSet().size)
        }

        // (b) Every Studio & sub-sheet (all 12) opens and closes cleanly + (d) Top Corner Radius placement audit
        val openedSheets = mutableListOf<String>()

        // 1. SizePositionStudioSheet (+ verify Top Corner Radius IS here)
        openTab(SettingsTab.KEYBOARD)
        tapInContainer("page_KEYBOARD", "Adjust Keyboard Size & Position")
        compose.onNodeWithTag("size_position_studio").assertExists()
        compose.onNodeWithTag("slider_top_corner_radius").assertExists()
        assertTrue(
            "Top Corner Radius must exist inside SizePositionStudioSheet",
            compose.onAllNodesWithText("Top Corner Radius").fetchSemanticsNodes().isNotEmpty()
        )
        openedSheets += "SizePositionStudioSheet"
        closeTopOverlay("size_position_studio")

        // 2. StyleStudioSheet & 3. ColorEditorSheet (nested)
        tapInContainer("page_KEYBOARD", "Keyboard Style & Colours")
        compose.onNodeWithTag("style_studio").assertExists()
        openedSheets += "StyleStudioSheet"
        tapInContainer("style_studio", "Colour Editor")
        compose.onNodeWithTag("color_editor").assertExists()
        openedSheets += "ColorEditorSheet"
        closeTopOverlay("color_editor")
        closeTopOverlay("style_studio")

        // 4. FeelStudioSheet & 5. EmojiToolsSheet (nested)
        tapInContainer("page_KEYBOARD", "Fonts, Emoji, Sound & Haptics")
        compose.onNodeWithTag("feel_studio").assertExists()
        openedSheets += "FeelStudioSheet"
        tapInContainer("feel_studio", "Jboard Emoji")
        compose.onNodeWithTag("emoji_tools_sheet").assertExists()
        openedSheets += "EmojiToolsSheet"
        closeTopOverlay("emoji_tools_sheet")
        closeTopOverlay("feel_studio")

        // 6. TopBarStudioSheet (+ verify Top Corner Radius is NOT here)
        openTab(SettingsTab.LANGUAGES)
        tapInContainer("page_LANGUAGES", "Top Bar & 4 Corner Buttons")
        compose.onNodeWithTag("top_bar_studio").assertExists()
        compose.onNodeWithTag("slider_top_corner_radius").assertDoesNotExist()
        assertTrue(
            "Top Corner Radius must NOT appear inside TopBarStudioSheet",
            compose.onAllNodesWithText("Top Corner Radius").fetchSemanticsNodes().isEmpty()
        )
        openedSheets += "TopBarStudioSheet"
        closeTopOverlay("top_bar_studio")

        // 7. BottomBarMenusSheet
        tapInContainer("page_LANGUAGES", "Bottom Bar & Quick Menus")
        compose.onNodeWithTag("bottom_bar_studio").assertExists()
        openedSheets += "BottomBarMenusSheet"
        closeTopOverlay("bottom_bar_studio")

        // 8. KeysContentSheet
        tapInContainer("page_LANGUAGES", "Keys, Symbols & Custom Layouts")
        compose.onNodeWithTag("keys_content_studio").assertExists()
        openedSheets += "KeysContentSheet"
        closeTopOverlay("keys_content_studio")

        // 9. VietnameseSettingsSheet
        tapInContainer("page_LANGUAGES", "Vietnamese")
        compose.onNodeWithTag("vietnamese_settings_sheet").assertExists()
        openedSheets += "VietnameseSettingsSheet"
        closeTopOverlay("vietnamese_settings_sheet")

        // 10. KoreanSettingsSheet
        tapInContainer("page_LANGUAGES", "Korean")
        compose.onNodeWithTag("korean_settings_sheet").assertExists()
        openedSheets += "KoreanSettingsSheet"
        closeTopOverlay("korean_settings_sheet")

        // 11. GesturesSheet
        openTab(SettingsTab.TYPING)
        tapInContainer("page_TYPING", "Swipe & Cursor Gestures")
        compose.onNodeWithTag("gestures_sheet").assertExists()
        openedSheets += "GesturesSheet"
        closeTopOverlay("gestures_sheet")

        // 12. TouchAccuracySheet
        tapInContainer("page_TYPING", "Touch Accuracy")
        compose.onNodeWithTag("touch_accuracy_sheet").assertExists()
        openedSheets += "TouchAccuracySheet"
        closeTopOverlay("touch_accuracy_sheet")

        assertEquals(
            setOf(
                "SizePositionStudioSheet",
                "StyleStudioSheet",
                "ColorEditorSheet",
                "FeelStudioSheet",
                "TopBarStudioSheet",
                "BottomBarMenusSheet",
                "KeysContentSheet",
                "VietnameseSettingsSheet",
                "KoreanSettingsSheet",
                "GesturesSheet",
                "TouchAccuracySheet",
                "EmojiToolsSheet"
            ),
            openedSheets.toSet()
        )

        // (e) vi.json covers every Top Bar slot/action & Studio string (present and non-blank)
        val viJsonText = appContext.assets.open("i18n/vi.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val viJson = org.json.JSONObject(viJsonText)
        val requiredViStrings = buildList {
            for (slot in TopBarSlotCatalog.SLOTS) add(slot.label)
            for (action in TopBarSlotCatalog.ACTIONS) {
                add(action.label)
                add(action.subtitle)
            }
            addAll(
                listOf(
                    "Look & Size", "Layout", "Typing", "Tools", "About",
                    "Size & Position", "Adjust Keyboard Size & Position",
                    "Appearance & Style", "Keyboard Style & Colours",
                    "Fonts, Effects & Sound", "Fonts, Emoji, Sound & Haptics",
                    "Top Bar", "Top Bar & 4 Corner Buttons",
                    "Bottom Bar", "Bottom Bar & Quick Menus", "Bottom Bar & Menus",
                    "Keys & Layouts", "Keys, Symbols & Custom Layouts", "Keys & Content",
                    "Languages & Input Methods", "Vietnamese", "Korean",
                    "Style Studio", "Feel Studio", "Corner Action Slots",
                    "Show Top Bar", "Predictive Text", "Toolbar Tools (⋮)",
                    "Top Corner Radius", "Top Padding (Hidden Bar)",
                    "Left 1", "Left 2", "Right 2", "Right 1",
                    "Left 1 (Outer)", "Left 2 (Inner)", "Right 2 (Inner)", "Right 1 (Outer)",
                    "Vietnamese Input Method", "Vietnamese Tone Style (Modern Jboard)", "Bilingual EN + VI",
                    "Korean Layout", "Korean Hanja Suggestions",
                    "Long-Press for Tense Consonants", "Double-Tap for Tense Consonants",
                    "Swipe & Cursor Gestures", "Gestures", "Touch Accuracy", "Emoji Tools",
                    "Spacebar Swipe Action", "Drag Selected Text", "Swipe Top Bar to Undo and Redo",
                    "Dynamic Hit-Target Resizing", "Adaptive Touch Offset", "Reset Learned Touch Offsets",
                    "Hidden & Ignored Words", "Smart Fix for Vietnamese & Korean",
                    "Incognito & Privacy", "Backup & Share"
                )
            )
        }.distinct()
        val missingVi = requiredViStrings.filter { key -> !viJson.has(key) || viJson.optString(key).isBlank() }
        assertTrue("vi.json missing or blank Top Bar / Studio strings: $missingVi", missingVi.isEmpty())
    }
}
