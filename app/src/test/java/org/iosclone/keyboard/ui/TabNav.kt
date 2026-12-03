package org.iosclone.keyboard.ui

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import org.iosclone.keyboard.settings.ui.SettingsTab

/** Settings has tabs since 1.6.2: opens the tab that holds [text] and returns that node. */
fun ComposeContentTestRule.inTabs(text: String, substring: Boolean = false): SemanticsNodeInteraction {
    waitForIdle()
    if (onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isEmpty()) {
        for (t in SettingsTab.entries) {
            openTab(t)
            if (onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()) break
        }
    }
    return onNodeWithText(text, substring = substring)
}

fun ComposeContentTestRule.openTab(t: SettingsTab) {
    onNodeWithTag("tab_" + t.name).performClick()
    waitForIdle(); mainClock.advanceTimeBy(500); waitForIdle()
}

/**
 * Scrolls to the row and taps it. The tab bar floats over the bottom of the page, so a
 * row that performScrollTo leaves at the very bottom is tapped through its click action.
 */
fun SemanticsNodeInteraction.scrollAndTap(): SemanticsNodeInteraction =
    performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
