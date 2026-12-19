package com.jboard.keyboard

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
import com.jboard.keyboard.dictation.VoiceDictationEngine
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.ui.BannerAutoplay
import com.jboard.keyboard.settings.ui.JboardSettingsScreen
import com.jboard.keyboard.settings.ui.IOSSettingsTheme
import com.jboard.keyboard.settings.ui.SettingsTab
import com.jboard.keyboard.theme.ThemeColors
import com.jboard.keyboard.theme.ThemeMode
import com.jboard.keyboard.view.ToolsBar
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
        context.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        com.jboard.keyboard.i18n.I18n.load(context, "en")
        BannerAutoplay.enabled = false
    }

    @After
    fun tearDown() {
        BannerAutoplay.enabled = false
    }

    private fun resolveAppFile(relativePath: String): File = listOf(
        File(relativePath),
        File("app/$relativePath")
    ).firstOrNull { it.exists() }
        ?: error("Could not locate $relativePath from ${File(".").absolutePath}")

    private fun parseXml(relativePath: String) = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
    }.newDocumentBuilder().parse(resolveAppFile(relativePath))

    @Test
    fun manifestDeclaresOnlyOfflinePermittedPermissions() {
        val doc = parseXml("src/main/AndroidManifest.xml")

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
    fun manifestDisablesBackupAndOmitsUpdaterComponents() {
        val doc = parseXml("src/main/AndroidManifest.xml")
        val application = doc.getElementsByTagName("application").item(0)
        val allowBackup = application.attributes.getNamedItemNS("http://schemas.android.com/apk/res/android", "allowBackup")
            ?: application.attributes.getNamedItem("android:allowBackup")
        assertEquals("false", allowBackup?.nodeValue)

        val componentNames = mutableListOf<String>()
        for (tag in listOf("activity", "service", "receiver", "provider")) {
            val nodes = doc.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val attrs = nodes.item(i).attributes
                val nameAttr = attrs.getNamedItemNS("http://schemas.android.com/apk/res/android", "name")
                    ?: attrs.getNamedItem("android:name")
                if (nameAttr != null) componentNames += nameAttr.nodeValue
            }
        }
        assertFalse(
            "UpdateJobService must not be declared in AndroidManifest.xml",
            componentNames.any { it.endsWith("UpdateJobService") }
        )
        assertFalse(
            "UpdateInstallReceiver must not be declared in AndroidManifest.xml",
            componentNames.any { it.endsWith("UpdateInstallReceiver") }
        )
    }

    @Test
    fun manifestDoesNotEnableLargeHeap() {
        val doc = parseXml("src/main/AndroidManifest.xml")
        val application = doc.getElementsByTagName("application").item(0)
        val largeHeap = application.attributes.getNamedItemNS("http://schemas.android.com/apk/res/android", "largeHeap")
            ?: application.attributes.getNamedItem("android:largeHeap")
        assertTrue(
            "AndroidManifest.xml must not enable android:largeHeap (must be absent or false), found: ${largeHeap?.nodeValue}",
            largeHeap == null || largeHeap.nodeValue.equals("false", ignoreCase = true)
        )
    }

    @Test
    fun debugManifestUsesJboardTestScheme() {
        val doc = parseXml("src/debug/AndroidManifest.xml")
        val dataNodes = doc.getElementsByTagName("data")
        val schemes = mutableSetOf<String>()
        for (i in 0 until dataNodes.length) {
            val attrs = dataNodes.item(i).attributes
            val schemeAttr = attrs.getNamedItemNS("http://schemas.android.com/apk/res/android", "scheme")
                ?: attrs.getNamedItem("android:scheme")
            if (schemeAttr != null) schemes += schemeAttr.nodeValue
        }
        assertTrue("Debug manifest should use jboardtest scheme", "jboardtest" in schemes)
        assertFalse("Legacy ioskbtest scheme must be removed", "ioskbtest" in schemes)
    }

    @Test
    fun filePathsHasUniqueNamesAndNoOverlyBroadOrUpdaterRoots() {
        val doc = parseXml("src/main/res/xml/file_paths.xml")
        val children = doc.documentElement.childNodes
        val entries = mutableListOf<Triple<String, String, String>>()
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType != org.w3c.dom.Node.ELEMENT_NODE) continue
            val name = node.attributes.getNamedItem("name")?.nodeValue.orEmpty()
            val path = node.attributes.getNamedItem("path")?.nodeValue.orEmpty()
            assertTrue("file_paths.xml entry <${node.nodeName}> must have a non-blank name", name.isNotBlank())
            entries += Triple(node.nodeName, name, path)
        }

        val names = entries.map { it.second }
        assertEquals("file_paths.xml root names must be unique: $names", names.size, names.toSet().size)
        assertFalse("all_external must be removed from file_paths.xml", "all_external" in names)
        assertFalse("updates must be removed from file_paths.xml", "updates" in names)
        assertFalse("Unqualified fonts entry must be deduplicated", "fonts" in names)
        assertTrue("cache_fonts entry must exist", Triple("cache-path", "cache_fonts", "fonts/") in entries)
        assertTrue("external_fonts entry must exist", Triple("external-files-path", "external_fonts", "fonts/") in entries)
        assertTrue("internal_fonts fallback entry must exist", Triple("files-path", "internal_fonts", "fonts/") in entries)
    }

    @Test
    fun methodAndSpellCheckerIncludeVietnameseAndKoreanSubtypes() {
        val methodDoc = parseXml("src/main/res/xml/method.xml")
        val methodSubtypes = methodDoc.getElementsByTagName("subtype")
        val methodLocales = mutableSetOf<String>()
        for (i in 0 until methodSubtypes.length) {
            val attrs = methodSubtypes.item(i).attributes
            val locale = attrs.getNamedItemNS("http://schemas.android.com/apk/res/android", "imeSubtypeLocale")
                ?: attrs.getNamedItem("android:imeSubtypeLocale")
            if (locale != null) methodLocales += locale.nodeValue
        }
        assertTrue("method.xml must include vi_VN subtype", "vi_VN" in methodLocales)
        assertTrue("method.xml must include ko_KR subtype", "ko_KR" in methodLocales)

        val spellDoc = parseXml("src/main/res/xml/spellchecker.xml")
        val spellSubtypes = spellDoc.getElementsByTagName("subtype")
        val spellLocales = mutableSetOf<String>()
        for (i in 0 until spellSubtypes.length) {
            val attrs = spellSubtypes.item(i).attributes
            val locale = attrs.getNamedItemNS("http://schemas.android.com/apk/res/android", "subtypeLocale")
                ?: attrs.getNamedItem("android:subtypeLocale")
            if (locale != null) spellLocales += locale.nodeValue
        }
        assertTrue("spellchecker.xml must include vi_VN subtype", "vi_VN" in spellLocales)
        assertTrue("spellchecker.xml must include ko_KR subtype", "ko_KR" in spellLocales)

        assertTrue(context.getString(R.string.subtype_vi_vn).isNotBlank())
        assertTrue(context.getString(R.string.subtype_ko_kr).isNotBlank())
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
                JboardSettingsScreen(prefs)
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
