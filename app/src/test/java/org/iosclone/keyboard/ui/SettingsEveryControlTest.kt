package org.iosclone.keyboard.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.settings.ui.BannerAutoplay
import org.iosclone.keyboard.settings.ui.IOSSettingsScreen
import org.iosclone.keyboard.settings.ui.IOSSettingsTheme
import org.iosclone.keyboard.settings.ui.SettingsTab
import org.iosclone.keyboard.settings.ui.WEBSITE_URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/**
 * 1.6.2 Settings overhaul: every switch in every tab flips and flips back, every row with a
 * chevron does something when tapped, the tab bar opens each category and the banners move
 * by themselves and go where they say.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class SettingsEveryControlTest {
    @get:Rule val compose = createComposeRule()
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var prefs: KeyboardPreferences
    private var generation by mutableIntStateOf(0)

    @Before fun clean() {
        ctx.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        org.iosclone.keyboard.i18n.I18n.load(ctx, "en")
        prefs = KeyboardPreferences(ctx)
        BannerAutoplay.enabled = false
    }
    @org.junit.After fun off() { BannerAutoplay.enabled = false; org.iosclone.keyboard.settings.AppUpdateChecker.checkForTest = null }

    /** Banners move by themselves; the test clock is stepped by hand so Compose can go idle. */
    private fun autoplay() { BannerAutoplay.enabled = true; compose.mainClock.autoAdvance = false }
    private fun step(ms: Long) { compose.mainClock.advanceTimeBy(ms); compose.waitForIdle() }

    private fun show() {
        compose.setContent { key(generation) { IOSSettingsTheme { IOSSettingsScreen(prefs) } } }
        compose.waitForIdle()
    }

    /** Fresh screen (closes any sheet), on [tab]. */
    private fun reset(tab: SettingsTab) {
        generation++
        compose.waitForIdle()
        compose.openTab(tab)
    }

    private fun pageNodes(tab: SettingsTab): List<SemanticsNode> =
        compose.onAllNodes(hasAnyAncestor(hasTestTag("page_${tab.name}")), useUnmergedTree = false).fetchSemanticsNodes()

    private fun label(n: SemanticsNode): String =
        n.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
            ?: n.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() ?: ""

    private fun allTexts(): Set<String> =
        compose.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("any") { true }, useUnmergedTree = true)
            .fetchSemanticsNodes().flatMap { n ->
                (n.config.getOrNull(SemanticsProperties.Text)?.map { it.text } ?: emptyList()) +
                    (n.config.getOrNull(SemanticsProperties.EditableText)?.let { listOf(it.text) } ?: emptyList())
            }.toSet()

    @Test fun everySwitchInEveryTabFlipsAndFlipsBack() {
        show()
        var flipped = 0
        for (tab in SettingsTab.entries) {
            reset(tab)
            val done = HashSet<String>()
            // Some switches show more rows when on, so look again until nothing is new.
            while (true) {
                val next = pageNodes(tab).firstOrNull { n ->
                    n.config.getOrNull(SemanticsProperties.Role) == Role.Switch && label(n).isNotEmpty() && label(n) !in done &&
                        n.config.getOrNull(SemanticsProperties.ToggleableState) != null
                } ?: break
                val name = label(next)
                done += name
                // Starts the emoji font download (covered with a local server in TinyApkTest).
                if (name == "iOS Emoji in Keyboard") continue
                val node = compose.onAllNodes(androidx.compose.ui.test.hasText(name).and(androidx.compose.ui.test.isToggleable()))[0]
                val before = node.fetchSemanticsNode().config[SemanticsProperties.ToggleableState]
                if (node.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Disabled) != null) continue
                node.scrollAndTap(); compose.waitForIdle()
                dismissAnything()
                val after = compose.onAllNodes(androidx.compose.ui.test.hasText(name).and(androidx.compose.ui.test.isToggleable()))[0]
                    .fetchSemanticsNode().config[SemanticsProperties.ToggleableState]
                assertTrue("$name (${tab.name}) should flip: $before -> $after", before != after)
                compose.onAllNodes(androidx.compose.ui.test.hasText(name).and(androidx.compose.ui.test.isToggleable()))[0].scrollAndTap(); compose.waitForIdle()
                dismissAnything()
                val back = compose.onAllNodes(androidx.compose.ui.test.hasText(name).and(androidx.compose.ui.test.isToggleable()))[0]
                    .fetchSemanticsNode().config[SemanticsProperties.ToggleableState]
                assertEquals("$name (${tab.name}) should flip back", before, back)
                flipped++
            }
        }
        println("Switches flipped: $flipped")
        assertTrue("found only $flipped switches", flipped >= 35)
    }

    /** Closes an alert a switch may show (e.g. a download prompt), keeping the choice. */
    private fun dismissAnything() {
        for (b in listOf("OK", "Not Now", "Cancel", "Done", "Later")) {
            val n = compose.onAllNodesWithText(b).fetchSemanticsNodes()
            if (n.isNotEmpty()) { compose.onAllNodesWithText(b)[0].performSemanticsAction(SemanticsActions.OnClick); compose.waitForIdle(); return }
        }
    }

    @Test fun everyRowInEveryTabDoesSomething() {
        show()
        // Software Update and Offline Voice Model go to the network (a running download would
        // outlive the test; both have their own tests); Version and
        // License only show text; Choose opens the system keyboard picker (nothing to see in a test);
        // the Setup steps' numbers and the try-it field are not rows.
        val skip = setOf("Software Update", "Offline Voice Model", "Version", "Open Source License", "Choose", "Try the keyboard here…", "1", "2", "3")
        val dead = ArrayList<String>()
        var tapped = 0
        for (tab in SettingsTab.entries) {
            reset(tab)
            val rows = pageNodes(tab).filter { n ->
                n.config.getOrNull(SemanticsActions.OnClick) != null && n.config.getOrNull(SemanticsProperties.ToggleableState) == null &&
                    n.config.getOrNull(SemanticsProperties.Role) != Role.Switch && label(n).isNotEmpty()
            }.map { label(it) }.distinct()
            for (name in rows) {
                if (name in skip) continue
                reset(tab)
                val app = shadowOf(RuntimeEnvironment.getApplication())
                while (app.nextStartedActivity != null) { }
                ShadowToast.reset()
                val before = allTexts()
                val prefsBefore = ctx.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE).all.toString()
                val node = compose.onAllNodes(androidx.compose.ui.test.hasText(name).and(androidx.compose.ui.test.hasClickAction()))
                if (node.fetchSemanticsNodes().isEmpty()) continue
                node[0].performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
                compose.waitForIdle(); compose.mainClock.advanceTimeBy(600); compose.waitForIdle()
                val changed = allTexts() != before || app.nextStartedActivity != null || ShadowToast.shownToastCount() > 0 ||
                    ctx.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE).all.toString() != prefsBefore
                if (!changed) dead += "${tab.name}: $name"
                tapped++
            }
        }
        println("Rows tapped: $tapped")
        assertTrue("Rows that did nothing: $dead", dead.isEmpty())
        assertTrue("found only $tapped rows", tapped >= 25)
    }

    @Test fun tabsAndLargeTitles() {
        show()
        compose.onNodeWithTag("tabBar").assertIsDisplayed()
        for (tab in SettingsTab.entries) {
            compose.openTab(tab)
            compose.onNodeWithTag("page_${tab.name}").assertIsDisplayed()
            compose.onNodeWithTag("tab_${tab.name}").assertIsDisplayed()
            assertEquals(true, compose.onNodeWithTag("tab_${tab.name}").fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected))
        }
        // Each section is in exactly one tab.
        val where = mapOf(
            "Appearance" to SettingsTab.KEYBOARD, "Keyboard Style" to SettingsTab.KEYBOARD, "Size & Position" to SettingsTab.KEYBOARD,
            "Key Sounds & Haptics" to SettingsTab.KEYBOARD, "Typing & Autocorrect" to SettingsTab.TYPING, "Dictation" to SettingsTab.TYPING,
            "Languages & Layouts" to SettingsTab.LANGUAGES, "Translate" to SettingsTab.LANGUAGES, "Clipboard Manager" to SettingsTab.TOOLS,
            "Share Setup" to SettingsTab.TOOLS, "Software Update" to SettingsTab.ABOUT, "About & Privacy" to SettingsTab.ABOUT,
            "Data Management & Uninstall" to SettingsTab.ABOUT
        )
        for ((section, tab) in where) {
            compose.openTab(tab)
            compose.onAllNodes(androidx.compose.ui.test.hasText(section).and(hasAnyAncestor(hasTestTag("page_${tab.name}"))))[0].performScrollTo().assertIsDisplayed()
        }
        compose.openTab(SettingsTab.TOOLS)
        compose.onNodeWithText("iOS 26.4 Emojis", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test fun bannersMoveByThemselvesAndOpenTheirPlaces() {
        autoplay()
        show()
        step(100)
        compose.onNodeWithTag("banners").assertIsDisplayed()
        compose.onNodeWithTag("banner_website").assertIsDisplayed()
        // Website banner opens the site.
        compose.onNodeWithTag("banner_website").performClick()
        val intent = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertNotNull(intent)
        assertEquals(WEBSITE_URL, intent.dataString)
        assertEquals("https://qxmcu.github.io/ios-keyboard-android/", intent.dataString)
        // After a few seconds the next banner slides in by itself.
        step(BannerAutoplay.intervalMs + 1500)
        compose.onNodeWithTag("banner_customize").assertIsDisplayed()
        compose.onNodeWithTag("banner_customize").performClick()
        step(1500)
        compose.onNodeWithTag("page_KEYBOARD").assertIsDisplayed()
        compose.onNodeWithText("Keyboard Style").assertIsDisplayed()
        // Third banner: up to date (nothing newer known) → Software Update in About.
        generation++; step(500)
        step(2 * (BannerAutoplay.intervalMs + 1500))
        compose.onNodeWithTag("banner_uptodate").assertIsDisplayed().performClick()
        step(1500)
        compose.onNodeWithTag("page_ABOUT").assertIsDisplayed()
        compose.onNodeWithText("Automatic Updates").assertIsDisplayed()
        // Then it loops back to the first.
        generation++; step(500)
        step(3 * (BannerAutoplay.intervalMs + 1500))
        compose.onNodeWithTag("banner_website").assertIsDisplayed()
    }

    @Test fun updateBannerOpensSoftwareUpdateAndChecks() {
        prefs.lastKnownLatestVersion = "v99.0.0"
        org.iosclone.keyboard.settings.AppUpdateChecker.checkForTest = { cur ->
            org.iosclone.keyboard.settings.AppUpdateChecker.UpdateInfo(hasUpdate = false, latestVersion = "v$cur", releaseNotes = "", apkDownloadUrl = null, apkSizeBytes = 0L)
        }
        autoplay()
        show()
        step(100)
        compose.onAllNodes(hasTestTag("banner_uptodate")).fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
        step(2 * (BannerAutoplay.intervalMs + 1500))
        compose.onNodeWithTag("banner_update").assertIsDisplayed().performClick()
        step(400)
        compose.onNodeWithTag("page_ABOUT").assertIsDisplayed()
        // The check started (the row says so) without a tap on the row.
        assertTrue(compose.onAllNodesWithText("Checking", substring = true).fetchSemanticsNodes().isNotEmpty() ||
            compose.onAllNodesWithText("Check failed", substring = true).fetchSemanticsNodes().isNotEmpty() ||
            compose.onAllNodesWithText("Update available", substring = true).fetchSemanticsNodes().isNotEmpty() ||
            compose.onAllNodesWithText("Latest Version Installed", substring = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun anOlderOrSameKnownVersionShowsUpToDate() {
        prefs.lastKnownLatestVersion = "v1.0.0"
        autoplay()
        show()
        step(100)
        step(2 * (BannerAutoplay.intervalMs + 1500))
        compose.onNodeWithTag("banner_uptodate").assertIsDisplayed()
        assertTrue(compose.onAllNodes(hasTestTag("banner_update")).fetchSemanticsNodes().isEmpty())
        compose.onRoot()
    }

    @Test fun tappingTheCurrentTabScrollsToTheTop() {
        show()
        compose.openTab(SettingsTab.TYPING)
        compose.onNodeWithText("Text Replacement", substring = true).performScrollTo()
        compose.onNodeWithTag("largeTitle").assertIsNotDisplayed()
        compose.openTab(SettingsTab.TYPING)
        compose.mainClock.advanceTimeBy(1500); compose.waitForIdle()
        compose.onNodeWithTag("largeTitle").assertIsDisplayed()
    }
}
