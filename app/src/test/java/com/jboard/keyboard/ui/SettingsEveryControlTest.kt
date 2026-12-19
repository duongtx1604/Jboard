package com.jboard.keyboard.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.performTouchInput
import com.jboard.keyboard.R
import com.jboard.keyboard.settings.AppUpdateChecker
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.ui.BannerAutoplay
import com.jboard.keyboard.settings.ui.BannerCarousel
import com.jboard.keyboard.settings.ui.JboardSettingsScreen
import com.jboard.keyboard.settings.ui.IOSSettingsTheme
import com.jboard.keyboard.settings.ui.SettingsBanner
import com.jboard.keyboard.settings.ui.SettingsStart
import com.jboard.keyboard.settings.ui.SettingsTab
import com.jboard.keyboard.settings.ui.WEBSITE_URL
import com.jboard.keyboard.settings.ui.tabOfSection
import com.jboard.keyboard.view.Motion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast
import org.robolectric.util.ReflectionHelpers

/**
 * Settings v3 overhaul: every switch across the 5 tabs and Studios flips and flips back,
 * every row with a chevron does something when tapped, the tab bar opens each category,
 * and BannerCarousel/AppUpdateChecker still route and loop cleanly (while JboardSettingsScreen
 * itself stays 100% offline with no online banners).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class SettingsEveryControlTest {
    @get:Rule val compose = createComposeRule()
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var prefs: KeyboardPreferences
    private var generation by mutableIntStateOf(0)
    private var savedMotionSpeed = 1f

    @Before fun clean() {
        ctx.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        com.jboard.keyboard.i18n.I18n.load(ctx, "en")
        prefs = KeyboardPreferences(ctx)
        savedMotionSpeed = Motion.speed
        Motion.speed = 1f
        BannerAutoplay.enabled = false
        SettingsStart.tab = null
        // Compose 1.7.2 AndroidPrefetchScheduler compares Robolectric virtual frameStartTimeNanos
        // against host System.nanoTime(), making availableTimeNanos() <= 0 forever on HorizontalPager.
        ReflectionHelpers.setStaticField(
            Class.forName("androidx.compose.foundation.lazy.layout.AndroidPrefetchScheduler"),
            "frameIntervalNs",
            System.nanoTime() + 600_000_000_000L
        )
    }
    @org.junit.After fun off() {
        BannerAutoplay.enabled = false
        Motion.speed = savedMotionSpeed
        AppUpdateChecker.checkForTest = null
        SettingsStart.tab = null
        ReflectionHelpers.setStaticField(
            Class.forName("androidx.compose.foundation.lazy.layout.AndroidPrefetchScheduler"),
            "frameIntervalNs",
            0L
        )
    }

    /** Banners move by themselves; the test clock is stepped by hand so Compose can go idle. */
    private fun autoplay() {
        BannerAutoplay.enabled = true
        compose.mainClock.autoAdvance = false
    }

    private fun step(ms: Long) {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    private fun swipeBannersLeft(times: Int = 1) {
        repeat(times) {
            compose.onNodeWithTag("banners").performTouchInput {
                val startX = width * 0.82f
                val endX = width * 0.18f
                val y = centerY
                down(Offset(startX, y))
                val steps = 10
                for (i in 1..steps) {
                    advanceEventTime(20)
                    val x = startX + (endX - startX) * (i.toFloat() / steps)
                    moveTo(Offset(x, y))
                }
                advanceEventTime(200)
                up()
            }
            compose.waitForIdle()
        }
    }

    private fun displayedBanner(tag: String): androidx.compose.ui.test.SemanticsNodeInteraction {
        val rootWidth = compose.onRoot().fetchSemanticsNode().boundsInRoot.width
        val all = compose.onAllNodes(hasTestTag(tag))
        val nodes = all.fetchSemanticsNodes()
        val visibleIndices = nodes.indices.filter { idx ->
            val b = nodes[idx].boundsInRoot
            b.width >= rootWidth * 0.5f && b.height > 0f && b.center.x >= 0f && b.center.x <= rootWidth
        }
        assertTrue(
            "Expected exactly 1 displayed '$tag' banner (found ${visibleIndices.size} of ${nodes.size}: ${nodes.map { it.boundsInRoot }})",
            visibleIndices.size == 1
        )
        return all[visibleIndices.single()]
    }

    private fun show() {
        compose.setContent { key(generation) { IOSSettingsTheme { JboardSettingsScreen(prefs) } } }
        compose.waitForIdle()
    }

    /** Fresh screen (closes any sheet), on [tab]. */
    private fun reset(tab: SettingsTab) {
        generation++
        compose.waitForIdle()
        compose.openTab(tab)
    }

    private fun containerNodes(tag: String): List<SemanticsNode> =
        compose.onAllNodes(hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = false).fetchSemanticsNodes()

    private fun pageNodes(tab: SettingsTab): List<SemanticsNode> = containerNodes("page_${tab.name}")

    private fun label(n: SemanticsNode): String =
        n.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
            ?: n.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() ?: ""

    private fun allTexts(): Set<String> =
        compose.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("any") { true }, useUnmergedTree = true)
            .fetchSemanticsNodes().flatMap { n ->
                (n.config.getOrNull(SemanticsProperties.Text)?.map { it.text } ?: emptyList()) +
                    (n.config.getOrNull(SemanticsProperties.EditableText)?.let { listOf(it.text) } ?: emptyList())
            }.toSet()

    private fun flipSwitchesInContainer(containerTag: String, labelPrefix: String): Int {
        var flipped = 0
        val done = HashSet<String>()
        while (true) {
            val next = containerNodes(containerTag).firstOrNull { n ->
                n.config.getOrNull(SemanticsProperties.Role) == Role.Switch && label(n).isNotEmpty() && label(n) !in done &&
                    n.config.getOrNull(SemanticsProperties.ToggleableState) != null
            } ?: break
            val name = label(next)
            done += name
            // Starts the emoji font download (covered with a local server in TinyApkTest).
            if (name == "iOS Emoji in Keyboard" || name == "Jboard Emoji in Keyboard") continue
            val matcher = hasAnyAncestor(hasTestTag(containerTag))
                .and(androidx.compose.ui.test.hasText(name))
                .and(androidx.compose.ui.test.isToggleable())
            val node = compose.onAllNodes(matcher)[0]
            val before = node.fetchSemanticsNode().config[SemanticsProperties.ToggleableState]
            if (node.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Disabled) != null) continue
            node.scrollAndTap(); compose.waitForIdle()
            dismissAnything()
            val after = compose.onAllNodes(matcher)[0]
                .fetchSemanticsNode().config[SemanticsProperties.ToggleableState]
            assertTrue("$name ($labelPrefix) should flip: $before -> $after", before != after)
            compose.onAllNodes(matcher)[0].scrollAndTap(); compose.waitForIdle()
            dismissAnything()
            val back = compose.onAllNodes(matcher)[0]
                .fetchSemanticsNode().config[SemanticsProperties.ToggleableState]
            assertEquals("$name ($labelPrefix) should flip back", before, back)
            flipped++
        }
        return flipped
    }

    @Test fun everySwitchInEveryTabFlipsAndFlipsBack() {
        show()
        var flipped = 0
        for (tab in SettingsTab.entries) {
            reset(tab)
            flipped += flipSwitchesInContainer("page_${tab.name}", tab.name)
        }
        // Traverse every Settings v3 Studio & sub-sheet that owns switches.
        val studios = listOf(
            Triple(SettingsTab.KEYBOARD, "Adjust Keyboard Size & Position", "size_position_studio"),
            Triple(SettingsTab.KEYBOARD, "Keyboard Style & Colours", "style_studio"),
            Triple(SettingsTab.KEYBOARD, "Fonts, Emoji, Sound & Haptics", "feel_studio"),
            Triple(SettingsTab.LANGUAGES, "Top Bar & 4 Corner Buttons", "top_bar_studio"),
            Triple(SettingsTab.LANGUAGES, "Bottom Bar & Quick Menus", "bottom_bar_studio"),
            Triple(SettingsTab.LANGUAGES, "Keys, Symbols & Custom Layouts", "keys_content_studio"),
            Triple(SettingsTab.LANGUAGES, "Vietnamese", "vietnamese_settings_sheet"),
            Triple(SettingsTab.LANGUAGES, "Korean", "korean_settings_sheet"),
            Triple(SettingsTab.TYPING, "Swipe & Cursor Gestures", "gestures_sheet"),
            Triple(SettingsTab.TYPING, "Touch Accuracy", "touch_accuracy_sheet")
        )
        for ((tab, entryRow, studioTag) in studios) {
            reset(tab)
            compose.inTabs(entryRow).scrollAndTap()
            compose.waitForIdle()
            compose.onNodeWithTag(studioTag).assertExists()
            flipped += flipSwitchesInContainer(studioTag, studioTag)
        }
        println("Switches flipped: $flipped")
        assertTrue("found only $flipped switches", flipped >= 35)
    }

    /** Closes an alert a switch may show (e.g. a download prompt), keeping the choice (never taps Studio header "Done"). */
    private fun dismissAnything() {
        for (b in listOf("OK", "Not Now", "Cancel", "Later")) {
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
                val prefsBefore = ctx.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).all.toString()
                val node = compose.onAllNodes(androidx.compose.ui.test.hasText(name).and(androidx.compose.ui.test.hasClickAction()))
                if (node.fetchSemanticsNodes().isEmpty()) continue
                node[0].performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
                compose.waitForIdle(); compose.mainClock.advanceTimeBy(600); compose.waitForIdle()
                val changed = allTexts() != before || app.nextStartedActivity != null || ShadowToast.shownToastCount() > 0 ||
                    ctx.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).all.toString() != prefsBefore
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
        // Each Settings v3 section is in exactly one tab and matches tabOfSection().
        val where = mapOf(
            "App Language" to SettingsTab.KEYBOARD,
            "Setup" to SettingsTab.KEYBOARD,
            "Size & Position" to SettingsTab.KEYBOARD,
            "Appearance & Style" to SettingsTab.KEYBOARD,
            "Fonts, Effects & Sound" to SettingsTab.KEYBOARD,
            "Top Bar" to SettingsTab.LANGUAGES,
            "Bottom Bar" to SettingsTab.LANGUAGES,
            "Keys & Layouts" to SettingsTab.LANGUAGES,
            "Languages & Input Methods" to SettingsTab.LANGUAGES,
            "Typing & Autocorrect" to SettingsTab.TYPING,
            "Gestures & Trackpad" to SettingsTab.TYPING,
            "Text Replacement & Dictionaries" to SettingsTab.TYPING,
            "Clipboard Manager" to SettingsTab.TOOLS,
            "Dictation" to SettingsTab.TOOLS,
            "Incognito & Privacy" to SettingsTab.TOOLS,
            "Backup & Share" to SettingsTab.TOOLS,
            "About & Privacy" to SettingsTab.ABOUT
        )
        for ((section, tab) in where) {
            assertEquals("tabOfSection($section)", tab, tabOfSection(section))
            compose.openTab(tab)
            compose.onAllNodes(androidx.compose.ui.test.hasText(section).and(hasAnyAncestor(hasTestTag("page_${tab.name}"))))[0].performScrollTo().assertIsDisplayed()
        }
        // Emoji Tools moved into Look & Size -> Fonts, Emoji, Sound & Haptics -> Jboard Emoji
        compose.openTab(SettingsTab.KEYBOARD)
        compose.inTabs("Fonts, Emoji, Sound & Haptics").scrollAndTap()
        compose.waitForIdle()
        compose.onNodeWithText("Jboard Emoji").scrollAndTap()
        compose.waitForIdle()
        // SubSheetScaffold runs outside LocalRowIcons=true, so JboardSectionHeader renders I18n.upper(...).
        compose.onNodeWithText("JBOARD 26.4 EMOJIS (", substring = true).performScrollTo().assertIsDisplayed()
    }

    /** Builds the BannerCarousel entries from preferences + AppUpdateChecker (standalone since v3 keeps JboardSettingsScreen 100% offline). */
    private var bannerTargetTab by mutableStateOf<SettingsTab?>(null)

    private fun buildTestBanners(
        onUpdateResult: (AppUpdateChecker.UpdateInfo) -> Unit = {},
        onUpdateError: (String) -> Unit = {},
        onStatus: (String) -> Unit = {}
    ): List<SettingsBanner> {
        val currentVersion = AppUpdateChecker.currentVersionName(ctx)
        val known = prefs.lastKnownLatestVersion
        val hasUpdate = !known.isNullOrBlank() &&
            AppUpdateChecker.compareVersions(known.removePrefix("v").removePrefix("V"), currentVersion.removePrefix("v").removePrefix("V")) > 0
        return listOf(
            SettingsBanner("website", R.drawable.banner_ios_keyboard, "Website") {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(WEBSITE_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            },
            SettingsBanner("customize", R.drawable.banner_customizable, "Customize") {
                bannerTargetTab = SettingsTab.KEYBOARD
                generation++
            },
            if (hasUpdate) {
                SettingsBanner("update", R.drawable.banner_update, "Update") {
                    onStatus("Checking")
                    AppUpdateChecker.check(
                        currentVersion = currentVersion,
                        onResult = { info ->
                            onUpdateResult(info)
                            onStatus(if (info.hasUpdate) "Update available" else "Latest Version Installed")
                        },
                        onError = { err ->
                            onUpdateError(err)
                            onStatus("Check failed")
                        }
                    )
                }
            } else {
                SettingsBanner("uptodate", R.drawable.banner_up_to_date, "Up to date") {
                    bannerTargetTab = SettingsTab.ABOUT
                    generation++
                }
            }
        )
    }

    private fun showBannerHost(
        onUpdateResult: (AppUpdateChecker.UpdateInfo) -> Unit = {},
        onUpdateError: (String) -> Unit = {}
    ) {
        bannerTargetTab = null
        var statusText by mutableStateOf("")
        compose.setContent {
            key(generation) {
                IOSSettingsTheme {
                    val dest = bannerTargetTab
                    if (dest != null) {
                        SettingsStart.tab = dest
                        JboardSettingsScreen(prefs)
                    } else {
                        Column {
                            BannerCarousel(
                                banners = buildTestBanners(
                                    onUpdateResult = onUpdateResult,
                                    onUpdateError = onUpdateError,
                                    onStatus = { statusText = it }
                                )
                            )
                            if (statusText.isNotEmpty()) {
                                androidx.compose.material3.Text(statusText)
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun bannersMoveByThemselvesAndOpenTheirPlaces() {
        var showOfflineScreen by mutableStateOf(true)
        bannerTargetTab = null
        autoplay()
        compose.setContent {
            key(generation) {
                IOSSettingsTheme {
                    val dest = bannerTargetTab
                    when {
                        dest != null -> {
                            SettingsStart.tab = dest
                            JboardSettingsScreen(prefs)
                        }
                        showOfflineScreen -> JboardSettingsScreen(prefs)
                        else -> Column { BannerCarousel(banners = buildTestBanners()) }
                    }
                }
            }
        }
        step(100)
        // 100% offline invariant: main Settings screen never renders online website/update banners.
        assertTrue(compose.onAllNodes(hasTestTag("banner_website")).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasTestTag("banner_update")).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(hasTestTag("banner_uptodate")).fetchSemanticsNodes().isEmpty())

        // Mount BannerCarousel with genuine autoplay enabled.
        assertTrue("BannerAutoplay.enabled must be true", BannerAutoplay.enabled)
        assertTrue("BannerAutoplay.intervalMs must remain positive", BannerAutoplay.intervalMs > 0L)
        assertTrue("Motion.speed must be non-zero for autoplay", Motion.speed != 0f)
        showOfflineScreen = false
        generation++
        step(100)
        compose.onNodeWithTag("banners").assertIsDisplayed()
        displayedBanner("banner_website").assertIsDisplayed()
        // Website banner opens the site.
        displayedBanner("banner_website").performClick()
        val intent = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertNotNull(intent)
        assertEquals(WEBSITE_URL, intent.dataString)
        assertEquals("https://qxmcu.github.io/ios-keyboard-android/", intent.dataString)
        // After one interval, customize slides in automatically with no manual swipe.
        step(BannerAutoplay.intervalMs + 1500)
        displayedBanner("banner_customize").assertIsDisplayed().performClick()
        step(1500)
        compose.onNodeWithTag("page_KEYBOARD").assertIsDisplayed()
        compose.onNodeWithText("Keyboard Style & Colours").assertIsDisplayed()
        // Third banner: up to date (nothing newer known) → About in Settings v3 via autoplay.
        bannerTargetTab = null; generation++; step(500)
        repeat(2) { step(BannerAutoplay.intervalMs + 1500) }
        displayedBanner("banner_uptodate").assertIsDisplayed().performClick()
        step(1500)
        compose.onNodeWithTag("page_ABOUT").assertIsDisplayed()
        compose.onNodeWithText("About & Privacy").assertIsDisplayed()
        // Autoplay past the last banner loops back to the first.
        bannerTargetTab = null; generation++; step(500)
        repeat(3) { step(BannerAutoplay.intervalMs + 1500) }
        displayedBanner("banner_website").assertIsDisplayed()
        // Manual swipe past the last banner also loops back to the first.
        BannerAutoplay.enabled = false
        compose.mainClock.autoAdvance = true
        bannerTargetTab = null; generation++; compose.waitForIdle()
        swipeBannersLeft(3)
        displayedBanner("banner_website").assertIsDisplayed()
    }

    @Test fun updateBannerOpensSoftwareUpdateAndChecks() {
        prefs.lastKnownLatestVersion = "v99.0.0"
        val expectedVersion = "v${AppUpdateChecker.currentVersionName(ctx)}"
        val checkInvoked = java.util.concurrent.atomic.AtomicBoolean(false)
        val updateResult = java.util.concurrent.atomic.AtomicReference<AppUpdateChecker.UpdateInfo?>(null)
        val updateError = java.util.concurrent.atomic.AtomicReference<String?>(null)
        AppUpdateChecker.checkForTest = { cur ->
            checkInvoked.set(true)
            AppUpdateChecker.UpdateInfo(hasUpdate = false, latestVersion = "v$cur", releaseNotes = "", apkDownloadUrl = null, apkSizeBytes = 0L)
        }
        autoplay()
        showBannerHost(
            onUpdateResult = { updateResult.set(it) },
            onUpdateError = { updateError.set(it) }
        )
        step(100)
        compose.onAllNodes(hasTestTag("banner_uptodate")).fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
        repeat(2) { step(BannerAutoplay.intervalMs + 1500) }
        displayedBanner("banner_update").assertIsDisplayed().performClick()
        val deadline = System.currentTimeMillis() + 3000L
        while (updateResult.get() == null && updateError.get() == null && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            step(50)
            Thread.sleep(20)
        }
        // Flush the final Compose frame after the Dispatchers.Main callback updates statusText.
        ShadowLooper.idleMainLooper()
        step(50)
        assertTrue("Update banner must trigger AppUpdateChecker.check", checkInvoked.get())
        assertNull("AppUpdateChecker.check must not fail: ${updateError.get()}", updateError.get())
        val info = updateResult.get()
        assertNotNull("AppUpdateChecker.check must deliver UpdateInfo callback", info)
        assertEquals(false, info!!.hasUpdate)
        assertEquals(expectedVersion, info.latestVersion)
        compose.onNodeWithText("Latest Version Installed", substring = false).assertIsDisplayed()
    }

    @Test fun anOlderOrSameKnownVersionShowsUpToDate() {
        prefs.lastKnownLatestVersion = "v1.0.0"
        autoplay()
        showBannerHost()
        step(100)
        repeat(2) { step(BannerAutoplay.intervalMs + 1500) }
        displayedBanner("banner_uptodate").assertIsDisplayed()
        assertTrue(compose.onAllNodes(hasTestTag("banner_update")).fetchSemanticsNodes().isEmpty())
        compose.onRoot()
    }

    @Test fun tappingTheCurrentTabScrollsToTheTop() {
        show()
        compose.openTab(SettingsTab.TYPING)
        compose.onNodeWithText("Text Replacement", substring = false).performScrollTo()
        compose.onNodeWithTag("largeTitle").assertIsNotDisplayed()
        compose.openTab(SettingsTab.TYPING)
        compose.mainClock.advanceTimeBy(1500); compose.waitForIdle()
        compose.onNodeWithTag("largeTitle").assertIsDisplayed()
    }
}
