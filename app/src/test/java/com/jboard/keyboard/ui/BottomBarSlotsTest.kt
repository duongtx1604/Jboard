package com.jboard.keyboard.ui

import android.view.View
import com.jboard.keyboard.layout.KeyType
import com.jboard.keyboard.layout.KeyboardMode
import com.jboard.keyboard.settings.BottomBarSlotCatalog
import com.jboard.keyboard.settings.TopBarSlotCatalog
import com.jboard.keyboard.view.ClipboardDrawerView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings › Bottom Bar: the globe / mic buttons under the keys take any Top Bar action. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class BottomBarSlotsTest {

    private fun resolve(left: String, right: String, emojiInRowPref: Boolean = false, keysBelow: Boolean = true) =
        BottomBarSlotCatalog.resolve(left, right, keysBelow, shortLandscape = false, emojiInRowPref = emojiInRowPref,
            toolsKey = false, multiLanguage = true)

    @Test fun defaultSlotsKeepTheClassicBar() {
        val auto = BottomBarSlotCatalog.ACTION_AUTO
        // Emoji bottom-left, globe in the key row.
        resolve(auto, auto).let {
            assertEquals(KeyType.EMOJI, it.barLeftKey)
            assertNull(it.barLeftAction); assertNull(it.barRightAction)
            assertFalse(it.emojiInRow); assertTrue(it.globeInRow)
        }
        // Emoji moved into the row: the globe keeps the corner.
        resolve(auto, auto, emojiInRowPref = true).let {
            assertEquals(KeyType.GLOBE, it.barLeftKey)
            assertTrue(it.emojiInRow); assertFalse(it.globeInRow)
        }
        // Keys Below the Keyboard off: no bar, emoji in the row.
        resolve(auto, auto, keysBelow = false).let {
            assertNull(it.barLeftKey); assertNull(it.barRightAction); assertTrue(it.emojiInRow); assertFalse(it.globeInRow)
        }
        assertEquals(BottomBarSlotCatalog.DEFAULT_SLOTS, listOf(auto, auto))
    }

    @Test fun customSlotsReplaceTheButtonsAndEmojiFallsBackIntoTheRow() {
        resolve(TopBarSlotCatalog.ACTION_CLIPBOARD, TopBarSlotCatalog.ACTION_UNDO).let {
            assertNull(it.barLeftKey)
            assertEquals(TopBarSlotCatalog.ACTION_CLIPBOARD, it.barLeftAction)
            assertEquals(TopBarSlotCatalog.ACTION_UNDO, it.barRightAction)
            assertTrue("the bar no longer holds Emoji: it goes into the row", it.emojiInRow)
            assertFalse(it.globeInRow)
        }
        // Globe on the left keeps its own key (hold for the language menu); the mic on the right.
        resolve(TopBarSlotCatalog.ACTION_LANGUAGE, TopBarSlotCatalog.ACTION_DICTATION).let {
            assertEquals(KeyType.GLOBE, it.barLeftKey)
            assertNull(it.barLeftAction)
            assertEquals(TopBarSlotCatalog.ACTION_DICTATION, it.barRightAction)
            assertTrue(it.emojiInRow); assertFalse(it.globeInRow)
        }
        // Emoji on the right: it stays out of the row.
        resolve(TopBarSlotCatalog.ACTION_NONE, TopBarSlotCatalog.ACTION_EMOJI).let {
            assertNull(it.barLeftKey); assertNull(it.barLeftAction)
            assertFalse(it.emojiInRow)
        }
    }

    @Test fun pickingTheOtherSidesActionSwapsAndUnknownIdsFallBackToDefault() {
        val slots = listOf(TopBarSlotCatalog.ACTION_LANGUAGE, TopBarSlotCatalog.ACTION_DICTATION)
        assertEquals(listOf(TopBarSlotCatalog.ACTION_DICTATION, TopBarSlotCatalog.ACTION_LANGUAGE),
            BottomBarSlotCatalog.assignSlotWithSwap(slots, BottomBarSlotCatalog.LEFT, TopBarSlotCatalog.ACTION_DICTATION))
        assertEquals(listOf(TopBarSlotCatalog.ACTION_NONE, TopBarSlotCatalog.ACTION_NONE),
            BottomBarSlotCatalog.assignSlotWithSwap(listOf("none", "none"), BottomBarSlotCatalog.RIGHT, TopBarSlotCatalog.ACTION_NONE))
        assertEquals(BottomBarSlotCatalog.ACTION_AUTO, BottomBarSlotCatalog.normalizeAction("bogus"))
        assertEquals(BottomBarSlotCatalog.ACTION_AUTO, BottomBarSlotCatalog.normalizeAction(null))
        assertEquals(TopBarSlotCatalog.ACTION_COPY, BottomBarSlotCatalog.normalizeAction(" Copy "))
        assertEquals(TopBarSlotCatalog.ACTIONS.size + 1, BottomBarSlotCatalog.actionsFor(BottomBarSlotCatalog.LEFT).size)
    }

    @Test fun barButtonsRunTheirActionsOnTheKeyboard() {
        val h = TypingHarness {
            keysBelowKeyboard = true
            emojiKeyInRow = false
            bottomBarSlots = listOf(TopBarSlotCatalog.ACTION_TEXT_EDIT, TopBarSlotCatalog.ACTION_CLIPBOARD)
        }
        try {
            h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
            val l = h.keyboard.layout!!
            assertEquals(TopBarSlotCatalog.ACTION_TEXT_EDIT, l.barLeftAction)
            assertEquals(TopBarSlotCatalog.ACTION_CLIPBOARD, l.barRightAction)
            assertFalse(l.globeButtonBounds.isEmpty)
            assertFalse(l.dictationButtonBounds.isEmpty)
            assertTrue("emoji moved into the row", l.rows.flatten().any { it.keyType == KeyType.EMOJI })
            assertEquals(KeyType.BAR_ACTION, l.findKeyAt(l.dictationButtonBounds.centerX(), l.dictationButtonBounds.centerY())?.keyType)

            h.tapKey(l.barRightKeyDefinition)
            assertEquals("right button opens the clipboard", View.VISIBLE, h.find(ClipboardDrawerView::class.java)?.visibility)

            h.service.openMainKeyboardForTest(); h.settle()
            val l2 = h.keyboard.layout!!
            h.tapKey(l2.barLeftKeyDefinition)
            assertEquals("left button opens Text Editing", View.VISIBLE, h.service.textEditPanelForTest()?.visibility)
        } finally {
            h.service.onDestroy()
        }
    }

    @Test fun emojiPanelBarFollowsTheSlots() {
        val h = TypingHarness {
            keysBelowKeyboard = true
            dictationEnabled = true
            bottomBarSlots = listOf(TopBarSlotCatalog.ACTION_UNDO, TopBarSlotCatalog.ACTION_EMOJI)
        }
        try {
            val picker = h.service.openEmojiPickerForTest(); h.settle()
            assertEquals(TopBarSlotCatalog.ACTION_UNDO, picker.leftBarAction)
            assertTrue(picker.showGlobe)
            assertFalse("Emoji inside the Emoji panel stays empty", picker.showMic)

            h.prefs.bottomBarSlots = BottomBarSlotCatalog.DEFAULT_SLOTS
            h.idle(200); h.settle()
            assertNull(picker.leftBarAction)
            assertNull(picker.rightBarAction)
        } finally {
            h.service.onDestroy()
        }
    }

    /** A copied clip must not bring a Top Bar the user hid back (Settings already says so). */
    @Test fun clipboardOfferNeverRevealsAHiddenTopBar() {
        val h = TypingHarness { clipboardAutoSuggest = true; showTopBar = false }
        try {
            h.service.onModeChange(KeyboardMode.LOWERCASE); h.settle()
            val cm = org.robolectric.RuntimeEnvironment.getApplication().getSystemService(android.content.ClipboardManager::class.java)
            cm.setPrimaryClip(android.content.ClipData.newPlainText("t", "see you at 8"))
            h.idle(200); h.settle()
            assertEquals(View.GONE, h.service.topBarVisibilityForTest())
            assertNull(h.service.quickPasteForTest())

            // Top Bar back on: the next clip is offered again.
            h.prefs.showTopBar = true
            h.idle(200); h.settle()
            cm.setPrimaryClip(android.content.ClipData.newPlainText("t", "call me later"))
            h.idle(200); h.settle()
            assertEquals(View.VISIBLE, h.service.topBarVisibilityForTest())
            assertEquals("call me later", h.service.quickPasteForTest())
        } finally {
            h.service.onDestroy()
        }
    }
}
