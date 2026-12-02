package org.iosclone.keyboard.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.iosclone.keyboard.settings.ui.IOSActionSheet
import org.iosclone.keyboard.settings.ui.IOSActionSheetSpec
import org.iosclone.keyboard.settings.ui.IOSAlertDialog
import org.iosclone.keyboard.settings.ui.IOSAlertSpec
import org.iosclone.keyboard.settings.ui.latestNotes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Dialogs must fit on small screens: buttons visible and tappable, long text scrolls. */
@RunWith(RobolectricTestRunner::class)
// Android 15 sandbox: no other test class uses it, so state left by heavy Compose tests
// (whole Settings screens in 20 languages) can't make these hang.
@Config(sdk = [35], qualifiers = "w360dp-h640dp-xxhdpi")
class DialogFitTest {
    @get:Rule val compose = createComposeRule()

    /** Earlier test classes (whole Settings screens in 20 languages) can leave Compose state un-applied. */
    @org.junit.Before fun cleanSlate() {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    @Test fun hugeUpdateDialogKeepsButtonsOnScreen() {
        var confirmed = false
        val notes = (1..200).joinToString("\n") { "• Release note line number $it with some extra words" }
        compose.setContent {
            IOSAlertDialog(IOSAlertSpec(
                title = "Software Update Available", message = notes,
                confirmText = "Update Now", dismissText = "Later", neutralText = "Browser",
                onConfirm = { confirmed = true }
            )) {}
        }
        val root = compose.onRoot().getBoundsInRoot()
        for (label in listOf("Update Now", "Browser", "Later")) {
            val node = compose.onNodeWithText(label)
            node.assertIsDisplayed()
            val b = node.getBoundsInRoot()
            assertTrue("$label inside the screen: $b vs $root", b.bottom <= root.bottom && b.top >= root.top)
        }
        compose.onNodeWithText("Update Now").performClick()
        assertTrue(confirmed)
    }

    @Test fun longSheetScrollsAndCancelStaysVisible() {
        var picked = -1
        compose.setContent {
            IOSActionSheet(IOSActionSheetSpec(title = "Text Replacement", options = (1..40).map { "shortcut $it  →  phrase $it" }) { picked = it }) {}
        }
        compose.onNodeWithText("Cancel").assertIsDisplayed()
        val root = compose.onRoot().getBoundsInRoot()
        assertTrue(compose.onNodeWithText("Cancel").getBoundsInRoot().bottom <= root.bottom)
        compose.onNodeWithText("shortcut 1  →  phrase 1").performClick()
        assertEquals(0, picked)
    }

    @Test fun updateNotesShowOnlyTheNewestVersion() {
        val body = "## What's new in 1.5.3\n\n### Fixed\n- **Dialogs** fit the screen ([details](https://x))\n\n## What's new in 1.5.2\n- old stuff"
        val out = latestNotes(body)
        assertTrue(out, out.contains("• Dialogs fit the screen (details)") || out.contains("• Dialogs fit the screen details"))
        assertFalse(out.contains("old stuff"))
        assertFalse(out.contains("**"))
    }

    /** iOS-sized even with a large system font: 270dp wide, at most ~3/4 of the screen tall. */
    @Test fun alertStaysCompactWithLargeFonts() {
        org.robolectric.RuntimeEnvironment.setFontScale(1.3f)
        compose.setContent {
            IOSAlertDialog(IOSAlertSpec(
                title = "Dictation Commands",
                message = (1..60).joinToString("\n") { "• Command number $it does something useful" }
            )) {}
        }
        val root = compose.onRoot().getBoundsInRoot()
        val title = compose.onNodeWithText("Dictation Commands").getBoundsInRoot()
        val ok = compose.onNodeWithText("OK").getBoundsInRoot()
        assertTrue("card width ${title.right - title.left}", title.right - title.left <= 270.dp)
        assertTrue("card height ${ok.bottom - title.top} vs ${root.bottom}", ok.bottom - title.top <= (root.bottom - root.top) * 0.8f)
        compose.onNodeWithText("OK").assertIsDisplayed()
    }

    @Test fun updateHighlightsAreShortTitlesFromTheNewestVersion() {
        val body = "## What's new in 1.5.8\n\n- **Huge copies paste whole:** the clipboard keeps big texts.\n" +
            "- **Classic Android** animation, where nothing pops up.\n- **A much smaller update card** that installs by itself, " +
            "with a very long title that keeps going and going.\n- plain line\n\n## What's new in 1.5.7\n- **Old thing**"
        val h = org.iosclone.keyboard.settings.ui.updateHighlights(body)
        assertEquals("Huge copies paste whole", h[0])
        assertEquals("Classic Android", h[1])
        assertEquals(3, h.size)
        assertFalse(h.any { "Old thing" in it || "**" in it })
        assertTrue(h.all { it.length <= 60 })
        assertEquals(listOf("one", "two"), org.iosclone.keyboard.settings.ui.updateHighlights("- one\n- `two`"))
    }

    /** The update card: small, one tap to update, progress while downloading, then the permission step. */
    @Test fun updateCardIsSmallAndWalksThroughTheUpdate() {
        var state by androidx.compose.runtime.mutableStateOf<org.iosclone.keyboard.settings.ui.UpdateState>(
            org.iosclone.keyboard.settings.ui.UpdateState.Available("v1.5.8", 15_400_000, listOf("Huge copies paste whole", "Classic Android")))
        var updates = 0; var laters = 0; var allows = 0
        compose.setContent {
            org.iosclone.keyboard.settings.ui.UpdateSheet(state, onUpdate = { updates++ }, onLater = { laters++ }, onOpenPermission = { allows++ })
        }
        val root = compose.onRoot().getBoundsInRoot()
        val title = compose.onNodeWithText("iOS Keyboard 1.5.8").getBoundsInRoot()
        val button = compose.onNodeWithText("Update").getBoundsInRoot()
        assertTrue("card height ${button.bottom - title.top} vs ${root.bottom}", button.bottom - title.top <= (root.bottom - root.top) * 0.45f)
        assertTrue(button.bottom <= root.bottom)
        compose.onNodeWithText("15 MB · New update").assertIsDisplayed()
        compose.onNodeWithText("Huge copies paste whole").assertIsDisplayed()
        compose.onNodeWithText("Update").performClick()
        assertEquals(1, updates)

        state = org.iosclone.keyboard.settings.ui.UpdateState.Downloading("v1.5.8", 40)
        compose.waitForIdle()
        compose.onNodeWithText("Downloading… 40%").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Later").fetchSemanticsNodes().size)

        state = org.iosclone.keyboard.settings.ui.UpdateState.NeedsPermission("v1.5.8")
        compose.waitForIdle()
        compose.onNodeWithText("One permission needed").assertIsDisplayed()
        compose.onNodeWithText("Allow").performClick()
        assertEquals(1, allows)

        state = org.iosclone.keyboard.settings.ui.UpdateState.Failed("v1.5.8", "No connection")
        compose.waitForIdle()
        compose.onNodeWithText("No connection").assertIsDisplayed()
        compose.onNodeWithText("Try Again").performClick()
        assertEquals(2, updates)
        compose.onNodeWithText("Later").performClick()
        assertEquals(1, laters)
    }
}
