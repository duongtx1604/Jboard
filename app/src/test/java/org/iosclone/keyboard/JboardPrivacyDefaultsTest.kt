package org.iosclone.keyboard

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import org.iosclone.keyboard.dictation.VoiceDictationEngine
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.settings.ui.BannerAutoplay
import org.iosclone.keyboard.settings.ui.IOSSettingsScreen
import org.iosclone.keyboard.settings.ui.IOSSettingsTheme
import org.iosclone.keyboard.settings.ui.SettingsTab
import org.iosclone.keyboard.theme.ThemeColors
import org.iosclone.keyboard.theme.ThemeMode
import org.iosclone.keyboard.view.ToolsBar
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JboardPrivacyDefaultsTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        org.iosclone.keyboard.i18n.I18n.load(context, "en")
        BannerAutoplay.enabled = false
    }

    @After
    fun tearDown() {
        BannerAutoplay.enabled = false
    }

    @Test
    fun manifestDeclaresOnlyOfflinePermittedPermissions() {
        val manifestFile = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml")
        ).firstOrNull { it.exists() }
            ?: error("Could not locate AndroidManifest.xml from ${File(".").absolutePath}")

        val doc = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }.newDocumentBuilder().parse(manifestFile)

        val nodes = doc.getElementsByTagName("uses-permission")
        val permissions = mutableSetOf<String>()
        val removedPermissions = mutableSetOf<String>()
        for (i in 0 until nodes.length) {
            val attrs = nodes.item(i).attributes
            val nameAttr = attrs.getNamedItemNS("http://schemas.android.com/apk/res/android", "name")
                ?: attrs.getNamedItem("android:name")
            val toolsNode = attrs.getNamedItemNS("http://schemas.android.com/tools", "node")
                ?: attrs.getNamedItem("tools:node")
            if (nameAttr != null) {
                if (toolsNode?.nodeValue == "remove") {
                    removedPermissions += nameAttr.nodeValue
                } else {
                    permissions += nameAttr.nodeValue
                }
            }
        }
        assertTrue("INTERNET must be explicitly stripped from transitive libs", "android.permission.INTERNET" in removedPermissions)
        assertTrue("ACCESS_NETWORK_STATE must be explicitly stripped from transitive libs", "android.permission.ACCESS_NETWORK_STATE" in removedPermissions)

        val forbidden = setOf(
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.REQUEST_INSTALL_PACKAGES",
            "android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION",
            "android.permission.REQUEST_DELETE_PACKAGES",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.RECEIVE_BOOT_COMPLETED"
        )
        for (perm in forbidden) {
            assertFalse("Forbidden permission must not be declared: $perm", perm in permissions)
        }

        assertEquals(
            setOf("android.permission.VIBRATE", "android.permission.RECORD_AUDIO"),
            permissions
        )
    }

    @Test
    fun appBrandingIsJboard() {
        assertEquals("Jboard", context.getString(R.string.app_name))
        assertEquals("Jboard", context.getString(R.string.ime_name))
        assertEquals("Jboard Settings", context.getString(R.string.settings_title))
    }

    @Test
    fun preferencesDefaultToIosClassicAndOfflinePrivacy() {
        val prefs = KeyboardPreferences(context)

        assertEquals(ThemeMode.SYSTEM, prefs.themeMode)
        assertFalse(prefs.liquidGlass)
        assertFalse(prefs.translationEnabled)
        assertFalse(prefs.writingToolsEnabled)
        assertEquals(60, prefs.clipboardExpiryMinutes)
        assertTrue(prefs.viModernIosTone)
        assertTrue(prefs.dynamicHitTarget)
        assertTrue(prefs.adaptiveTouchOffset)
        assertFalse(prefs.globalInstantExpand)
        assertFalse("translate" in KeyboardPreferences.DEFAULT_TOOLS)
    }

    @Test
    fun jboardPreferencesPersistAcrossInstances() {
        val writer = KeyboardPreferences(context)
        writer.liquidGlass = true
        writer.viModernIosTone = false
        writer.dynamicHitTarget = false
        writer.adaptiveTouchOffset = false
        writer.globalInstantExpand = true
        writer.clipboardExpiryMinutes = 30

        val reader = KeyboardPreferences(context)
        assertTrue(reader.liquidGlass)
        assertFalse(reader.viModernIosTone)
        assertFalse(reader.dynamicHitTarget)
        assertFalse(reader.adaptiveTouchOffset)
        assertTrue(reader.globalInstantExpand)
        assertEquals(30, reader.clipboardExpiryMinutes)
    }

    @Test
    fun toolsBarHidesWritingToolsAndOnlineTranslate() {
        val bar = ToolsBar(context, ThemeColors.Light)
            .tool("ic_emoji", "Emoji") {}
            .tool("ic_translate", "Translate") {}
            .tool("ic_wt_rewrite", "Writing Tools") {}
            .tool("ic_clipboard", "Clipboard") {}
            .tool("ic_settings", "Keyboard Settings…", keepOpen = false) {}

        val descriptions = bar.descriptionsForTest()
        assertEquals(listOf("Emoji", "Clipboard", "Keyboard Settings…"), descriptions)
        assertFalse(descriptions.any { it.contains("Translate", ignoreCase = true) })
        assertFalse(descriptions.any { it.contains("Writing Tools", ignoreCase = true) })

        val content = bar.buildContent(1080)
        assertEquals(3, content.childCount)
    }

    @Test
    fun dictationSettingsDisplaysSystemSpeechRecognitionWithoutVoskOptions() {
        val prefs = KeyboardPreferences(context)
        prefs.dictationEngine = VoiceDictationEngine.Engine.OFFLINE

        compose.setContent {
            IOSSettingsTheme {
                IOSSettingsScreen(prefs)
            }
        }
        compose.waitForIdle()

        // Legacy OFFLINE (Vosk) selection is migrated away on open.
        assertEquals(VoiceDictationEngine.Engine.AUTO, prefs.dictationEngine)

        // Open Typing tab where the Dictation section lives.
        compose.onNodeWithTag("tab_${SettingsTab.TYPING.name}")
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()

        compose.onNodeWithText("System Speech Recognition")
            .performScrollTo()
            .assertIsDisplayed()

        // Dead Vosk options and rows must be completely absent.
        assertTrue(compose.onAllNodesWithText("Vosk", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("High-Accuracy Model", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("Offline Voice Model", substring = true).fetchSemanticsNodes().isEmpty())

        // Opening the Dictation Engine sheet shows System Speech Recognition and no Vosk option.
        compose.onNode(hasText("Engine").and(hasClickAction()))
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()

        compose.onNodeWithText("Dictation Engine").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("Vosk", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())
    }
}
