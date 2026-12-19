package com.jboard.keyboard

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import com.jboard.keyboard.i18n.I18n
import com.jboard.keyboard.layout.KeyDefinition
import com.jboard.keyboard.layout.KeyType
import com.jboard.keyboard.layout.KeyboardLayoutFactory
import com.jboard.keyboard.layout.KeyboardMode
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.layout.OneHandedMode
import com.jboard.keyboard.service.KeyboardActionListener
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.ShareSetup
import com.jboard.keyboard.settings.TopBarSlot
import com.jboard.keyboard.settings.TopBarSlotCatalog
import com.jboard.keyboard.settings.ui.BannerAutoplay
import com.jboard.keyboard.settings.ui.GlobeMenuCatalog
import com.jboard.keyboard.settings.ui.INCOGNITO_ACTIVE_BANNER_TEXT
import com.jboard.keyboard.settings.ui.IOSSettingsTheme
import com.jboard.keyboard.settings.ui.JboardSettingsScreen
import com.jboard.keyboard.settings.ui.RowIcon
import com.jboard.keyboard.settings.ui.SettingsStart
import com.jboard.keyboard.settings.ui.SettingsTab
import com.jboard.keyboard.settings.ui.SharedSetupStart
import com.jboard.keyboard.settings.ui.clipboardExpirySubtitle
import com.jboard.keyboard.settings.ui.clipboardSuggestSubtitle
import com.jboard.keyboard.settings.ui.dictationAutoCapSubtitle
import com.jboard.keyboard.settings.ui.formatTopBarSlotsSummary
import com.jboard.keyboard.settings.ui.rowIconFor
import com.jboard.keyboard.settings.ui.smartFixViKoSubtitle
import com.jboard.keyboard.settings.ui.tabOfSection
import com.jboard.keyboard.ui.TypingHarness
import com.jboard.keyboard.view.JboardKeyboardView
import org.json.JSONObject
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class JboardUxWave4Test {

    companion object {
        private var sharedHarness: TypingHarness? = null

        private fun getSharedHarness(configure: KeyboardPreferences.() -> Unit = {}): TypingHarness {
            val h = sharedHarness ?: TypingHarness(
                inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES
            ) {
                enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
                keysBelowKeyboard = true
                dictationEnabled = true
                showMicKey = true
            }.also { sharedHarness = it }
            h.prefs.enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            h.prefs.globeMenuItems = KeyboardPreferences.DEFAULT_GLOBE_MENU_ITEMS
            h.prefs.keysBelowKeyboard = true
            h.prefs.dictationEnabled = true
            h.prefs.showMicKey = true
            h.prefs.floatingKeyboard = false
            h.prefs.incognitoMode = false
            h.prefs.apply(configure)
            h.settle()
            return h
        }

        @AfterClass
        @JvmStatic
        fun tearDownSharedHarness() {
            sharedHarness?.let { h ->
                h.service.onDestroy()
                h.activity.finish()
            }
            sharedHarness = null
            System.gc()
        }
    }

    @get:Rule
    val compose = createComposeRule()

    private lateinit var appContext: Context

    @Before
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
        appContext.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        appContext.getSharedPreferences("jboard_text_replacements", Context.MODE_PRIVATE).edit().clear().commit()
        I18n.load(appContext, "en")
        BannerAutoplay.enabled = false
    }

    private inline fun withHarness(
        noinline configure: KeyboardPreferences.() -> Unit = {},
        inputType: Int = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES,
        block: (TypingHarness) -> Unit
    ) {
        val h = TypingHarness(inputType = inputType, configure = configure)
        try {
            block(h)
        } finally {
            h.service.onDestroy()
            h.activity.finish()
            System.gc()
        }
    }

    @Test
    fun emojiPickerHidesBottomBarWhenKeysBelowKeyboardDisabledInitiallyAndAfterSearch() {
        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE)
            keysBelowKeyboard = false
            dictationEnabled = true
            showMicKey = true
        }) { h ->
            h.service.onEmojiPickerRequested()
            h.settle()

            val picker = h.service.emojiPickerForTest()
            assertNotNull("EmojiPickerView should be created when opened", picker)
            picker!!
            assertEquals("Emoji picker should be visible", View.VISIBLE, picker.visibility)
            assertFalse("showBottomBar should be false when keysBelowKeyboard is false", picker.showBottomBar)
            assertFalse("showGlobe should be false when keysBelowKeyboard is false", picker.showGlobe)
            assertFalse("showMic should be false when keysBelowKeyboard is false", picker.showMic)
            assertEquals("bottomBar should be GONE initially", View.GONE, picker.bottomBarVisibilityForTest())

            // Enter emoji search
            picker.onSearchRequested?.invoke()
            h.settle()
            assertTrue("Emoji picker should enter search mode", picker.isSearching)
            assertEquals("bottomBar should remain GONE during search", View.GONE, picker.bottomBarVisibilityForTest())

            // Exit emoji search -> must NOT restore bottomBar to VISIBLE
            picker.onSearchClosed?.invoke()
            h.settle()
            assertFalse("Emoji picker should exit search mode", picker.isSearching)
            assertEquals("bottomBar must remain GONE after exiting search", View.GONE, picker.bottomBarVisibilityForTest())
        }
    }

    @Test
    fun emojiPickerShowsBottomBarWhenKeysBelowKeyboardEnabledAndRestoresAfterSearch() {
        val h = getSharedHarness {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE)
            keysBelowKeyboard = true
            dictationEnabled = true
            showMicKey = true
        }
        h.service.onEmojiPickerRequested()
        h.settle()

        val picker = h.service.emojiPickerForTest()
        assertNotNull("EmojiPickerView should be created when opened", picker)
        picker!!
        assertEquals("Emoji picker should be visible", View.VISIBLE, picker.visibility)
        assertTrue("showBottomBar should be true when keysBelowKeyboard is true", picker.showBottomBar)
        assertTrue("showGlobe should be true with multiple languages", picker.showGlobe)
        assertTrue("showMic should be true with dictation + mic key enabled", picker.showMic)
        assertEquals("bottomBar should be VISIBLE initially", View.VISIBLE, picker.bottomBarVisibilityForTest())

        // Enter emoji search -> hides bottomBar while searching
        picker.onSearchRequested?.invoke()
        h.settle()
        assertTrue("Emoji picker should enter search mode", picker.isSearching)
        assertEquals("bottomBar should be GONE during search", View.GONE, picker.bottomBarVisibilityForTest())

        // Exit emoji search -> restores bottomBar to VISIBLE
        picker.onSearchClosed?.invoke()
        h.settle()
        assertFalse("Emoji picker should exit search mode", picker.isSearching)
        assertEquals("bottomBar should be restored to VISIBLE after search", View.VISIBLE, picker.bottomBarVisibilityForTest())
    }

    @Test
    fun emojiPickerSyncsBottomBarLiveWhenKeysBelowKeyboardToggled() {
        val h = getSharedHarness {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE)
            keysBelowKeyboard = true
            dictationEnabled = true
            showMicKey = true
        }
        h.service.onEmojiPickerRequested()
        h.settle()

        val picker = h.service.emojiPickerForTest()!!
        assertEquals(View.VISIBLE, picker.bottomBarVisibilityForTest())

        // Live toggle OFF
        h.prefs.keysBelowKeyboard = false
        h.settle()
        assertFalse(picker.showBottomBar)
        assertFalse(picker.showGlobe)
        assertFalse(picker.showMic)
        assertEquals(View.GONE, picker.bottomBarVisibilityForTest())

        // Live toggle ON while searching must keep bottomBar GONE until search ends
        picker.onSearchRequested?.invoke()
        h.settle()
        h.prefs.keysBelowKeyboard = true
        h.settle()
        assertTrue(picker.showBottomBar)
        assertEquals("bottomBar stays GONE while searching", View.GONE, picker.bottomBarVisibilityForTest())

        // Exiting search restores VISIBLE now that showBottomBar is true
        picker.onSearchClosed?.invoke()
        h.settle()
        assertEquals(View.VISIBLE, picker.bottomBarVisibilityForTest())
    }

    private fun collectImageDescriptions(view: View): List<String> {
        val out = mutableListOf<String>()
        if (view is ImageView && view.contentDescription != null) {
            out += view.contentDescription.toString()
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                out += collectImageDescriptions(view.getChildAt(i))
            }
        }
        return out
    }

    private fun findTextView(view: View, label: String): TextView? {
        if (view is TextView && view.text.toString() == label) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findTextView(view.getChildAt(i), label)?.let { return it }
            }
        }
        return null
    }

    @Test
    fun globeMenuDefaultsToCompactLanguageFirstOrderWithoutUpstreamFeedback() {
        assertEquals(
            listOf("languages", "settings", "one_handed", "clipboard", "floating", "incognito", "dictation", "top_bar", "undo", "emoji", "text_edit"),
            KeyboardPreferences.ALL_GLOBE_MENU_ITEMS
        )
        assertEquals(
            listOf("languages", "settings", "one_handed"),
            KeyboardPreferences.DEFAULT_GLOBE_MENU_ITEMS
        )

        val h = getSharedHarness {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
        }
        assertEquals(KeyboardPreferences.DEFAULT_GLOBE_MENU_ITEMS, h.prefs.globeMenuItems)

        val labels = h.service.globeMenuLabelsForTest()
        assertEquals(
            listOf(
                LanguageLayout.QWERTY.localName,
                LanguageLayout.VIETNAMESE.localName,
                LanguageLayout.KOREAN.localName,
                "Keyboard Settings…"
            ),
            labels
        )
        assertFalse("Upstream Keyboard Feedback link must be removed", labels.any { it.contains("Feedback", ignoreCase = true) })

        val content = h.service.buildGlobeContextMenuForTest().buildContent()
        val iconDescriptions = collectImageDescriptions(content)
        assertEquals(
            listOf("Left-handed keyboard", "Full keyboard", "Right-handed keyboard"),
            iconDescriptions
        )
    }

    @Test
    fun globeMenuRespectsCustomReorderingAndFiltering() {
        val prefs = KeyboardPreferences(appContext)
        prefs.globeMenuItems = listOf("settings", "unknown_id", "languages", "settings")
        assertEquals(listOf("settings", "languages"), prefs.globeMenuItems)

        val h = getSharedHarness {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE)
            globeMenuItems = listOf("settings", "languages")
        }
        val labels = h.service.globeMenuLabelsForTest()
        assertEquals(
            listOf(
                "Keyboard Settings…",
                LanguageLayout.QWERTY.localName,
                LanguageLayout.VIETNAMESE.localName
            ),
            labels
        )
        val content = h.service.buildGlobeContextMenuForTest().buildContent()
        assertTrue("one_handed icon row should be omitted when removed", collectImageDescriptions(content).isEmpty())

        // Empty list falls back safely to keeping at least "languages"
        prefs.globeMenuItems = emptyList()
        assertEquals(listOf("languages"), prefs.globeMenuItems)
    }

    @Test
    fun globeMenuSupportsAddingAndRemovingOptionalItemsAndActions() {
        val h = getSharedHarness {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE)
            dictationEnabled = true
            floatingKeyboard = false
            incognitoMode = false
            globeMenuItems = listOf("clipboard", "incognito", "floating", "dictation", "emoji", "languages", "settings")
        }
        val labels = h.service.globeMenuLabelsForTest()
        assertEquals(
            listOf(
                "Clipboard",
                "Incognito Mode",
                "Floating Keyboard",
                "Dictation",
                "Emoji",
                LanguageLayout.QWERTY.localName,
                LanguageLayout.VIETNAMESE.localName,
                "Keyboard Settings…"
            ),
            labels
        )
        assertFalse("Upstream Keyboard Feedback must never appear", labels.any { it.contains("Feedback", ignoreCase = true) })

        // Clicking Incognito Mode toggles incognito state
        val content = h.service.buildGlobeContextMenuForTest().buildContent()
        val incognitoRow = findTextView(content, "Incognito Mode")
        assertNotNull("Incognito Mode row should exist in menu", incognitoRow)
        assertFalse(h.service.isIncognito())
        incognitoRow!!.performClick()
        assertTrue("Clicking Incognito Mode should enable incognito", h.service.isIncognito())

        // Disabling dictation hides Dictation item; enabling floating switches label to Dock Keyboard
        h.prefs.dictationEnabled = false
        h.prefs.floatingKeyboard = true
        val updatedLabels = h.service.globeMenuLabelsForTest()
        assertFalse("Dictation must be hidden when dictationEnabled is false", "Dictation" in updatedLabels)
        assertTrue("Floating label should become Dock Keyboard when floating", "Dock Keyboard" in updatedLabels)
        assertFalse("Floating Keyboard label should be replaced by Dock Keyboard", "Floating Keyboard" in updatedLabels)

        // Removing clipboard & incognito omits them from menu
        h.prefs.globeMenuItems = listOf("languages", "settings")
        val trimmedLabels = h.service.globeMenuLabelsForTest()
        assertFalse("Clipboard should be removed", "Clipboard" in trimmedLabels)
        assertFalse("Incognito Mode should be removed", "Incognito Mode" in trimmedLabels)
    }

    @Test
    fun spaceSwipeActionBackwardCompatibilityWithLegacySpaceSwipeCursor() {
        assertEquals("language", KeyboardPreferences.SPACE_SWIPE_LANGUAGE)
        assertEquals("cursor", KeyboardPreferences.SPACE_SWIPE_CURSOR)
        assertEquals("off", KeyboardPreferences.SPACE_SWIPE_OFF)

        val rawPrefs = appContext.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)
        val prefs = KeyboardPreferences(appContext)

        // Fresh install defaults to legacy space_swipe_cursor=true -> SPACE_SWIPE_CURSOR
        assertEquals(KeyboardPreferences.SPACE_SWIPE_CURSOR, prefs.spaceSwipeAction)
        assertTrue(prefs.spaceSwipeCursor)

        // Legacy space_swipe_cursor=false without space_swipe_action migrates to SPACE_SWIPE_LANGUAGE
        rawPrefs.edit().clear().putBoolean("space_swipe_cursor", false).commit()
        assertEquals(KeyboardPreferences.SPACE_SWIPE_LANGUAGE, prefs.spaceSwipeAction)
        assertFalse(prefs.spaceSwipeCursor)

        // Legacy space_swipe_cursor=true without space_swipe_action migrates to SPACE_SWIPE_CURSOR
        rawPrefs.edit().clear().putBoolean("space_swipe_cursor", true).commit()
        assertEquals(KeyboardPreferences.SPACE_SWIPE_CURSOR, prefs.spaceSwipeAction)
        assertTrue(prefs.spaceSwipeCursor)

        // Legacy boolean setter writes both keys
        prefs.spaceSwipeCursor = false
        assertEquals(KeyboardPreferences.SPACE_SWIPE_LANGUAGE, prefs.spaceSwipeAction)
        assertEquals(KeyboardPreferences.SPACE_SWIPE_LANGUAGE, rawPrefs.getString("space_swipe_action", null))
        assertFalse(rawPrefs.getBoolean("space_swipe_cursor", true))
        assertFalse(prefs.spaceSwipeCursor)

        prefs.spaceSwipeCursor = true
        assertEquals(KeyboardPreferences.SPACE_SWIPE_CURSOR, prefs.spaceSwipeAction)
        assertEquals(KeyboardPreferences.SPACE_SWIPE_CURSOR, rawPrefs.getString("space_swipe_action", null))
        assertTrue(rawPrefs.getBoolean("space_swipe_cursor", false))
        assertTrue(prefs.spaceSwipeCursor)

        // Explicit 'off' mode reports spaceSwipeCursor=false
        prefs.spaceSwipeAction = KeyboardPreferences.SPACE_SWIPE_OFF
        assertEquals(KeyboardPreferences.SPACE_SWIPE_OFF, prefs.spaceSwipeAction)
        assertFalse(prefs.spaceSwipeCursor)
    }

    @Test
    fun spaceSwipeActionThreeModesDecoupledFromLongPressTrackpad() {
        val prefs = KeyboardPreferences(appContext)
        val recorder = object : KeyboardActionListener {
            val languageSwipes = mutableListOf<Int>()
            val cursorSteps = mutableListOf<Int>()
            val trackpadStates = mutableListOf<Boolean>()
            val keys = mutableListOf<KeyType>()
            override fun onKey(key: KeyDefinition) { keys += key.keyType }
            override fun onText(text: String, touchX: Float, touchY: Float) {}
            override fun onDelete() {}
            override fun onShiftToggle() {}
            override fun onModeChange(mode: KeyboardMode) {}
            override fun onLanguageSwitch() {}
            override fun onLanguageSwipe(direction: Int) { languageSwipes += direction }
            override fun onLanguageSelected(language: LanguageLayout) {}
            override fun onOneHandedModeChange(oneHandedMode: OneHandedMode) {}
            override fun onEmojiPickerRequested() {}
            override fun onCursorMoved(deltaSteps: Int) { cursorSteps += deltaSteps }
            override fun onTrackpadStateChanged(active: Boolean) { trackpadStates += active }
            override fun onGlideTypingCompleted(candidates: List<String>) {}
            override fun getDictionaryTrie(): com.jboard.keyboard.dictionary.Trie? = null
            fun reset() {
                languageSwipes.clear()
                cursorSteps.clear()
                trackpadStates.clear()
                keys.clear()
            }
        }

        val view = JboardKeyboardView(appContext)
        view.preferences = prefs
        view.actionListener = recorder
        val qwerty = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE)
        view.layout = qwerty
        val wSpec = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
        val hSpec = View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.AT_MOST)
        view.measure(wSpec, hSpec)
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)

        val space = qwerty.rows.flatten().first { it.keyType == KeyType.SPACE }
        val d = appContext.resources.displayMetrics.density
        var now = SystemClock.uptimeMillis()

        fun swipeSpace(pathDp: List<Pair<Float, Float>>, holdMs: Long = 0L) {
            val x0 = space.bounds.centerX()
            val y0 = space.bounds.centerY()
            val downTime = now
            val down = MotionEvent.obtain(downTime, now, MotionEvent.ACTION_DOWN, x0, y0, 0)
            view.onTouchEvent(down)
            down.recycle()
            if (holdMs > 0L) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(holdMs))
                now += holdMs
            }
            var lastX = x0
            var lastY = y0
            for ((dxDp, dyDp) in pathDp) {
                now += 16L
                lastX = x0 + dxDp * d
                lastY = y0 + dyDp * d
                val move = MotionEvent.obtain(downTime, now, MotionEvent.ACTION_MOVE, lastX, lastY, 0)
                view.onTouchEvent(move)
                move.recycle()
            }
            now += 16L
            val up = MotionEvent.obtain(downTime, now, MotionEvent.ACTION_UP, lastX, lastY, 0)
            view.onTouchEvent(up)
            up.recycle()
            now += 50L
        }

        // 1) 'language' mode: horizontal swipe switches language once without cursor move or space
        prefs.spacebarTrackpadEnabled = true
        prefs.spaceSwipeAction = KeyboardPreferences.SPACE_SWIPE_LANGUAGE
        recorder.reset()

        swipeSpace(listOf(20f to 0f, 50f to 0f, 80f to 0f))
        assertEquals("language mode should fire onLanguageSwipe(+1) once", listOf(1), recorder.languageSwipes)
        assertTrue("language mode must not move cursor", recorder.cursorSteps.isEmpty())
        assertTrue("language mode must not enter trackpad", recorder.trackpadStates.isEmpty())
        assertTrue("language mode must not type Space", recorder.keys.isEmpty())

        recorder.reset()
        swipeSpace(listOf(-20f to 0f, -50f to 0f))
        assertEquals("language mode left swipe fires onLanguageSwipe(-1) once", listOf(-1), recorder.languageSwipes)

        // 2) 'cursor' mode: moves cursor immediately on horizontal drag (>14dp) EVEN WHEN spacebarTrackpadEnabled=false
        prefs.spacebarTrackpadEnabled = false
        prefs.spaceSwipeAction = KeyboardPreferences.SPACE_SWIPE_CURSOR
        recorder.reset()

        swipeSpace(listOf(-20f to 0f, -45f to 0f, -70f to 0f))
        assertTrue("cursor mode must not switch language", recorder.languageSwipes.isEmpty())
        assertEquals("cursor mode enters and exits trackpad even when spacebarTrackpadEnabled=false", listOf(true, false), recorder.trackpadStates)
        assertTrue("cursor mode moves cursor left", recorder.cursorSteps.sum() < 0)
        assertTrue("cursor mode must not type Space", recorder.keys.isEmpty())

        // 3) 'off' mode: ignores horizontal swipe, lets Space tap work, and keeps long-press trackpad when enabled
        prefs.spacebarTrackpadEnabled = true
        prefs.spaceSwipeAction = KeyboardPreferences.SPACE_SWIPE_OFF
        recorder.reset()

        swipeSpace(listOf(20f to 0f, 50f to 0f))
        assertTrue("off mode must not switch language", recorder.languageSwipes.isEmpty())
        assertTrue("off mode must not move cursor", recorder.cursorSteps.isEmpty())
        assertTrue("off mode must not enter trackpad on horizontal swipe", recorder.trackpadStates.isEmpty())
        assertEquals("off mode release still types Space", listOf(KeyType.SPACE), recorder.keys)

        // Explicit Space tap still types Space
        recorder.reset()
        swipeSpace(emptyList())
        assertEquals("off mode tap types Space", listOf(KeyType.SPACE), recorder.keys)

        // Long-press still opens trackpad when spacebarTrackpadEnabled=true
        recorder.reset()
        swipeSpace(emptyList(), holdMs = 700L)
        assertEquals("off mode long-press still opens trackpad when enabled", listOf(true, false), recorder.trackpadStates)
        assertTrue("off mode long-press trackpad does not type Space", recorder.keys.isEmpty())
    }

    @Test
    fun wave4SettingsCatalogRowIconsAndVietnameseI18nAreComplete() {
        // Quick Menu catalog must stay 1:1 with KeyboardPreferences.ALL_GLOBE_MENU_ITEMS
        assertEquals(
            KeyboardPreferences.ALL_GLOBE_MENU_ITEMS,
            GlobeMenuCatalog.ALL.map { it.id }
        )
        for (item in GlobeMenuCatalog.ALL) {
            assertTrue("Catalog item '${item.id}' label must not be blank", item.label.isNotBlank())
            val resId = appContext.resources.getIdentifier(item.icon, "drawable", appContext.packageName)
            assertTrue("Catalog item '${item.id}' drawable '${item.icon}' must exist", resId != 0)
        }

        // Explicit rowIconFor(...) mappings for new Settings rows
        assertEquals(RowIcon.Res(R.drawable.ic_kb_full), rowIconFor("Spacebar Swipe Action"))
        assertEquals(RowIcon.Res(R.drawable.ic_more_vert), rowIconFor("Quick Menu (Hold Emoji / Globe)"))

        // Verify all new Wave 4 i18n keys exist in keys.txt and vi.json with non-empty Vietnamese translations
        val keys = appContext.assets.open("i18n/keys.txt")
            .bufferedReader()
            .useLines { seq -> seq.filter { it.isNotEmpty() }.map { it.replace("\\n", "\n") }.toSet() }
        val viJson = JSONObject(
            appContext.assets.open("i18n/vi.json").bufferedReader().use { it.readText() }
        )

        val requiredWave4Keys = listOf(
            "Spacebar Swipe Action",
            "Switch Language",
            "Move Cursor",
            "Off",
            "Swipe spacebar left/right to switch languages. Hold spacebar still opens cursor trackpad.",
            "Swipe spacebar left/right to switch languages (enable 2+ keyboards in Keyboards). Hold spacebar still opens cursor trackpad.",
            "Slide along the spacebar to move the cursor immediately, without holding first. Hold spacebar also opens trackpad.",
            "Horizontal spacebar swipe is off. Hold spacebar still opens cursor trackpad when enabled.",
            "Quick Menu (Hold Emoji / Globe)",
            "Choose and reorder items shown when holding Emoji or Globe",
            "Quick Menu",
            "Tap to add or remove. ↑ ↓ change the order. At least one item stays active.",
            "One-Handed Mode",
            "Languages",
            "Keyboard Settings…",
            "Clipboard",
            "Floating Keyboard",
            "Incognito Mode",
            "Dictation",
            "Emoji"
        )
        for (k in requiredWave4Keys) {
            assertTrue("keys.txt must include '$k'", k in keys)
            assertTrue("vi.json must include '$k'", viJson.has(k))
            assertTrue("vi.json translation for '$k' must be non-empty", viJson.optString(k, "").isNotBlank())
        }
    }

    @Test
    fun topBarVisibilityTogglesCleanlyAndRevealsTemporarilyForAccentBar() {
        val h = TypingHarness(configure = { showTopBar = false })
        try {
            assertEquals("Top bar must be GONE when showTopBar=false", View.GONE, h.service.topBarVisibilityForTest())

            // Holding a key for accents temporarily reveals the top bar, then hides it again on release.
            h.service.onAccentBar(listOf("à", "á", "â"), 0)
            assertEquals("Top bar must reveal temporarily while accent bar is active", View.VISIBLE, h.service.topBarVisibilityForTest())

            h.service.onAccentBar(null, -1)
            assertEquals("Top bar must hide again once accent bar closes", View.GONE, h.service.topBarVisibilityForTest())

            // Turning showTopBar ON live shows the bar immediately.
            h.prefs.showTopBar = true
            h.settle()
            assertEquals("Top bar must become VISIBLE when showTopBar=true", View.VISIBLE, h.service.topBarVisibilityForTest())

            // Turning showTopBar OFF live hides the bar immediately.
            h.prefs.showTopBar = false
            h.settle()
            assertEquals("Top bar must hide live when showTopBar toggled off", View.GONE, h.service.topBarVisibilityForTest())
        } finally {
            h.service.onDestroy()
        }
    }

    @Test
    fun topBarAndBottomBarSectionsMapToLanguagesTabAndViJson() {
        assertEquals(
            com.jboard.keyboard.settings.ui.SettingsTab.LANGUAGES,
            com.jboard.keyboard.settings.ui.tabOfSection("Top Bar")
        )
        assertEquals(
            com.jboard.keyboard.settings.ui.SettingsTab.LANGUAGES,
            com.jboard.keyboard.settings.ui.tabOfSection("Bottom Bar")
        )
        assertEquals(RowIcon.Res(R.drawable.ic_more_vert), rowIconFor("Show Top Bar"))
        assertEquals(RowIcon.Res(R.drawable.ic_more_vert), rowIconFor("Tools Button (⋮) in Top Bar"))

        val keys = appContext.assets.open("i18n/keys.txt")
            .bufferedReader()
            .useLines { seq -> seq.filter { it.isNotEmpty() }.map { it.replace("\\n", "\n") }.toSet() }
        val viJson = JSONObject(
            appContext.assets.open("i18n/vi.json").bufferedReader().use { it.readText() }
        )
        val requiredTopBottomKeys = listOf(
            "Top Bar",
            "Bottom Bar",
            "Show Top Bar",
            "Show the bar above the keys for suggestions, mic, and clipboard. Off: hides the entire top bar cleanly",
            "Microphone Button",
            "Clipboard Button",
            "Tools Button (⋮) in Top Bar"
        )
        for (k in requiredTopBottomKeys) {
            assertTrue("keys.txt must include '$k'", k in keys)
            assertTrue("vi.json must include '$k'", viJson.has(k))
            assertTrue("vi.json translation for '$k' must be non-empty", viJson.optString(k, "").isNotBlank())
        }
    }

    @Test
    fun emojiAndPeriodLongPressWithThumbJitterNeverTriggersAccidentalTap() {
        val prefs = KeyboardPreferences(appContext).apply {
            keysBelowKeyboard = false
            showPeriodKey = true
            longPressDelayMs = 250
        }
        val recorder = object : KeyboardActionListener {
            var emojiTaps = 0
            var globeLongPresses = 0
            var periodLongPresses = 0
            val texts = mutableListOf<String>()
            override fun onKey(key: KeyDefinition) {}
            override fun onText(text: String, touchX: Float, touchY: Float) { texts += text }
            override fun onDelete() {}
            override fun onShiftToggle() {}
            override fun onModeChange(mode: KeyboardMode) {}
            override fun onLanguageSwitch() {}
            override fun onLanguageSelected(language: LanguageLayout) {}
            override fun onOneHandedModeChange(oneHandedMode: OneHandedMode) {}
            override fun onEmojiPickerRequested() { emojiTaps++ }
            override fun onCursorMoved(deltaSteps: Int) {}
            override fun onGlideTypingCompleted(candidates: List<String>) {}
            override fun getDictionaryTrie(): com.jboard.keyboard.dictionary.Trie? = null
            override fun onGlobeLongPress(anchor: android.graphics.RectF) { globeLongPresses++ }
            override fun onPeriodLongPress(anchor: android.graphics.RectF) { periodLongPresses++ }
        }

        val view = JboardKeyboardView(appContext)
        view.preferences = prefs
        view.actionListener = recorder
        val layout = KeyboardLayoutFactory.createLayout(
            language = LanguageLayout.QWERTY,
            mode = KeyboardMode.LOWERCASE,
            emojiInRow = true,
            showPeriodKey = true
        )
        view.layout = layout
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.AT_MOST)
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)

        val emojiKey = layout.rows.flatten().first { it.keyType == KeyType.EMOJI }
        val periodKey = layout.rows.flatten().first { it.keyType == KeyType.CHARACTER && it.label == "." }

        // 1. Hold Emoji with slight thumb jitter (before AND after long-press fires) -> must NEVER open Emoji page!
        val t0 = SystemClock.uptimeMillis()
        val eDown = MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, emojiKey.bounds.centerX(), emojiKey.bounds.centerY(), 0)
        view.onTouchEvent(eDown); eDown.recycle()
        // Slight thumb wobble while holding
        val eJitter1 = MotionEvent.obtain(t0, t0 + 80L, MotionEvent.ACTION_MOVE, emojiKey.bounds.centerX() + 6f, emojiKey.bounds.centerY() - 5f, 0)
        view.onTouchEvent(eJitter1); eJitter1.recycle()
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(320, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals("Holding Emoji must fire onGlobeLongPress", 1, recorder.globeLongPresses)
        // Slight thumb wobble AFTER popup opened, then finger lifts
        val eJitter2 = MotionEvent.obtain(t0, t0 + 360L, MotionEvent.ACTION_MOVE, emojiKey.bounds.centerX() + 2f, emojiKey.bounds.centerY(), 0)
        view.onTouchEvent(eJitter2); eJitter2.recycle()
        val eUp = MotionEvent.obtain(t0, t0 + 400L, MotionEvent.ACTION_UP, emojiKey.bounds.centerX() + 2f, emojiKey.bounds.centerY(), 0)
        view.onTouchEvent(eUp); eUp.recycle()
        assertEquals("Releasing after Emoji long-press must NEVER trigger Emoji page tap", 0, recorder.emojiTaps)

        // 2. Quick tap on Emoji -> opens Emoji page cleanly
        val t1 = t0 + 500L
        val eTapDown = MotionEvent.obtain(t1, t1, MotionEvent.ACTION_DOWN, emojiKey.bounds.centerX(), emojiKey.bounds.centerY(), 0)
        val eTapUp = MotionEvent.obtain(t1, t1 + 50L, MotionEvent.ACTION_UP, emojiKey.bounds.centerX(), emojiKey.bounds.centerY(), 0)
        view.onTouchEvent(eTapDown); view.onTouchEvent(eTapUp)
        eTapDown.recycle(); eTapUp.recycle()
        assertEquals("Quick tap on Emoji must open Emoji page", 1, recorder.emojiTaps)

        // 3. Hold Period (.) with thumb jitter -> fires onPeriodLongPress and NEVER types '.'
        val t2 = t1 + 200L
        val pDown = MotionEvent.obtain(t2, t2, MotionEvent.ACTION_DOWN, periodKey.bounds.centerX(), periodKey.bounds.centerY(), 0)
        view.onTouchEvent(pDown); pDown.recycle()
        val pJitter = MotionEvent.obtain(t2, t2 + 70L, MotionEvent.ACTION_MOVE, periodKey.bounds.centerX() - 5f, periodKey.bounds.centerY() + 4f, 0)
        view.onTouchEvent(pJitter); pJitter.recycle()
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(320, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals("Holding '.' must fire onPeriodLongPress", 1, recorder.periodLongPresses)
        val pUp = MotionEvent.obtain(t2, t2 + 380L, MotionEvent.ACTION_UP, periodKey.bounds.centerX() - 2f, periodKey.bounds.centerY(), 0)
        view.onTouchEvent(pUp); pUp.recycle()
        assertTrue("Releasing after '.' long-press must NEVER emit '.'", recorder.texts.isEmpty())

        // 4. Quick tap on Period (.) -> types '.' cleanly
        val t3 = t2 + 500L
        val pTapDown = MotionEvent.obtain(t3, t3, MotionEvent.ACTION_DOWN, periodKey.bounds.centerX(), periodKey.bounds.centerY(), 0)
        val pTapUp = MotionEvent.obtain(t3, t3 + 50L, MotionEvent.ACTION_UP, periodKey.bounds.centerX(), periodKey.bounds.centerY(), 0)
        view.onTouchEvent(pTapDown); view.onTouchEvent(pTapUp)
        pTapDown.recycle(); pTapUp.recycle()
        assertEquals(listOf("."), recorder.texts)
    }

    @Test
    fun periodContextMenuProvidesQuickPunctuationChipsAndPowerActions() {
        val h = TypingHarness(configure = {
            showTopBar = false
            keysBelowKeyboard = false
            dictationEnabled = true
        })
        try {
            val menu = h.service.buildPeriodContextMenuForTest()
            val chips = menu.chipsForTest()
            assertTrue("Period popup must include quick punctuation chips", listOf(",", "?", "!", ":", ";", "-", "(", ")", "@", "…").all { it in chips })
            val titles = menu.titlesForTest()
            assertTrue("Period popup must offer Clipboard", "Clipboard" in titles)
            assertTrue("Period popup must offer Dictation", "Dictation" in titles)
            assertTrue("Period popup must offer Undo", "Undo" in titles)
            assertTrue("Period popup must offer Show Top Bar when hidden", "Show Top Bar" in titles)
            assertTrue("Period popup must offer Incognito Mode", "Incognito Mode" in titles)

            // Clicking "Show Top Bar" toggles showTopBar ON immediately
            val content = menu.buildContent()
            val showTopBarRow = findTextView(content, "Show Top Bar")
            assertNotNull(showTopBarRow)
            showTopBarRow!!.performClick()
            assertTrue("Clicking Show Top Bar must enable showTopBar", h.prefs.showTopBar)
            assertEquals("Top bar must become VISIBLE immediately", View.VISIBLE, h.service.topBarVisibilityForTest())
        } finally {
            h.service.onDestroy()
        }
    }

    @Test
    fun rebuiltFiveTabSettingsHasZeroDuplicatesAndCleanMappings() {
        // 5 SettingsTab enum constants preserved in exact order with clean labels
        assertEquals(
            listOf(SettingsTab.KEYBOARD, SettingsTab.TYPING, SettingsTab.LANGUAGES, SettingsTab.TOOLS, SettingsTab.ABOUT),
            SettingsTab.entries
        )
        assertEquals(SettingsTab.KEYBOARD, tabOfSection("Size & Position"))
        assertEquals(SettingsTab.KEYBOARD, tabOfSection("Appearance & Style"))
        assertEquals(SettingsTab.KEYBOARD, tabOfSection("Fonts, Effects & Sound"))
        assertEquals(SettingsTab.LANGUAGES, tabOfSection("Top Bar"))
        assertEquals(SettingsTab.LANGUAGES, tabOfSection("Bottom Bar"))
        assertEquals(SettingsTab.LANGUAGES, tabOfSection("Keys & Layouts"))
        assertEquals(SettingsTab.LANGUAGES, tabOfSection("Languages & Input Methods"))
        assertEquals(SettingsTab.TYPING, tabOfSection("Typing & Autocorrect"))
        assertEquals(SettingsTab.TYPING, tabOfSection("Gestures & Trackpad"))
        assertEquals(SettingsTab.TYPING, tabOfSection("Text Replacement & Dictionaries"))
        assertEquals(SettingsTab.TOOLS, tabOfSection("Clipboard Manager"))
        assertEquals(SettingsTab.TOOLS, tabOfSection("Dictation"))
        assertEquals(SettingsTab.TOOLS, tabOfSection("Incognito & Privacy"))
        assertEquals(SettingsTab.TOOLS, tabOfSection("Backup & Share"))
        assertEquals(SettingsTab.ABOUT, tabOfSection("About & Privacy"))

        // Clean row icons for new Studio/section rows
        assertEquals(RowIcon.Res(R.drawable.ic_s_size), rowIconFor("Adjust Keyboard Size & Position"))
        assertEquals(RowIcon.Res(R.drawable.ic_s_palette), rowIconFor("Keyboard Style & Colours"))
        assertEquals(RowIcon.Res(R.drawable.ic_s_volume), rowIconFor("Fonts, Emoji, Sound & Haptics"))
        assertEquals(RowIcon.Res(R.drawable.ic_more_vert), rowIconFor("Top Bar & 4 Corner Buttons"))
        assertEquals(RowIcon.Res(R.drawable.ic_more_vert), rowIconFor("Bottom Bar & Quick Menus"))
        assertEquals(RowIcon.Res(R.drawable.ic_kb_full), rowIconFor("Keys, Symbols & Custom Layouts"))
        assertEquals(RowIcon.Res(R.drawable.ic_globe), rowIconFor("Vietnamese"))
        assertEquals(RowIcon.Res(R.drawable.ic_globe), rowIconFor("Korean"))
        assertEquals(RowIcon.Res(R.drawable.ic_globe), rowIconFor("Multilingual Typing (Latin)"))

        val prefs = KeyboardPreferences(appContext)
        prefs.topCornerRadiusDp = 12
        compose.setContent {
            IOSSettingsTheme {
                JboardSettingsScreen(prefs)
            }
        }
        compose.waitForIdle()

        // Tab 1: KEYBOARD (Look & Size) -> App Language + Setup + 3 Studio cards with dynamic summaries
        compose.onNodeWithText("Adjust Keyboard Size & Position").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Radius 12dp", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Keyboard Style & Colours").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Fonts, Emoji, Sound & Haptics").performScrollTo().assertIsDisplayed()

        // Tab 2: LANGUAGES (Layout, Bars & Languages) -> live 4-slot Top Bar summary + Bottom Bar + Keys + Languages
        compose.onNodeWithTag("tab_${SettingsTab.LANGUAGES.name}").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("Top Bar & 4 Corner Buttons").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Voice Dictation · — | — · Clipboard").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Bottom Bar & Quick Menus").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Keys, Symbols & Custom Layouts").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Keyboards").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Vietnamese").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Korean").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Multilingual Typing (Latin)").performScrollTo().assertIsDisplayed()

        // Tab 3: TYPING -> Typing & Autocorrect + Gestures & Trackpad + Text Replacement & Dictionaries
        compose.onNodeWithTag("tab_${SettingsTab.TYPING.name}").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("Auto-Correction").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Touch Accuracy").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Swipe & Cursor Gestures").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Text Replacement").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Instant Expand Shortcuts").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Hidden & Ignored Words").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Export/Import Shortcuts & Dictionary").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Word Lists").performScrollTo().assertIsDisplayed()

        // Tab 4: TOOLS -> Clipboard (no duplicate Clipboard Button!), Dictation, Incognito & Privacy, Backup & Share
        compose.onNodeWithTag("tab_${SettingsTab.TOOLS.name}").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("Clipboard History").performScrollTo().assertIsDisplayed()
        assertTrue(
            "TOOLS tab must NOT contain a duplicate 'Clipboard Button' toggle",
            compose.onAllNodesWithText("Clipboard Button").fetchSemanticsNodes().isEmpty()
        )
        compose.onNodeWithText("Enable Dictation").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Incognito Mode").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Export Full Backup (JSON)").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Share My Setup").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Reset Keyboard Dictionary").performScrollTo().assertIsDisplayed()

        // Tab 5: ABOUT -> Privacy, Credits, Legal, Version, Open Source License, Uninstall
        compose.onNodeWithTag("tab_${SettingsTab.ABOUT.name}").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("Privacy").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Credits").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Legal").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Version").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Open Source License").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Uninstall Jboard Keyboard").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun rebuiltSettingsEnforcesAllMainScreenInterlocks() {
        // Verify interlock subtitle helpers directly
        assertTrue(smartFixViKoSubtitle(false).contains("Auto-Correction"))
        assertTrue(clipboardSuggestSubtitle(false, true).contains("Clipboard History"))
        assertTrue(clipboardSuggestSubtitle(true, false).contains("Show Top Bar"))
        assertTrue(clipboardExpirySubtitle(false).contains("Clipboard History"))
        assertTrue(dictationAutoCapSubtitle(false).contains("Enable Dictation"))
        assertTrue(INCOGNITO_ACTIVE_BANNER_TEXT.contains("Clipboard"))
        assertTrue(INCOGNITO_ACTIVE_BANNER_TEXT.contains("Touch Offset"))
        assertEquals(
            "Top Bar Off · Top Padding 14dp",
            formatTopBarSlotsSummary(false, 14, true, TopBarSlotCatalog.DEFAULT_SLOTS)
        )

        val prefs = KeyboardPreferences(appContext).apply {
            autocorrectEnabled = true
            clipboardHistoryEnabled = true
            showTopBar = false
            dictationEnabled = true
            incognitoMode = false
        }
        compose.setContent {
            IOSSettingsTheme {
                JboardSettingsScreen(prefs)
            }
        }
        compose.waitForIdle()

        // 1) TYPING interlock: Auto-Correction OFF disables Smart Fix for Vietnamese & Korean
        compose.onNodeWithTag("tab_${SettingsTab.TYPING.name}").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        val smartFixNode = compose.onNode(hasText("Smart Fix for Vietnamese & Korean").and(isToggleable()))
        smartFixNode.performScrollTo().assertIsEnabled()
        compose.onNode(hasText("Auto-Correction").and(isToggleable())).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertFalse(prefs.autocorrectEnabled)
        smartFixNode.performScrollTo().assertIsNotEnabled()

        // 2) TOOLS interlocks: Clipboard History, !showTopBar note, Dictation, Incognito banner
        compose.onNodeWithTag("tab_${SettingsTab.TOOLS.name}").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()

        // With showTopBar=false and clipboardHistory=true, Suggest Recent Clipboard shows Top Bar off note
        compose.onNodeWithText("Show Top Bar is currently off", substring = true).performScrollTo().assertIsDisplayed()

        // Turning Clipboard History OFF disables BOTH Suggest Recent Clipboard in Strip AND Delete Old Clipboard Items
        val suggestClipNode = compose.onNode(hasText("Suggest Recent Clipboard in Strip").and(isToggleable()))
        val expiryNode = compose.onNodeWithTag("clipboard_expiry_row")
        suggestClipNode.performScrollTo().assertIsEnabled()
        expiryNode.performScrollTo().assertIsEnabled()

        compose.onNode(hasText("Clipboard History").and(isToggleable())).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertFalse(prefs.clipboardHistoryEnabled)
        suggestClipNode.performScrollTo().assertIsNotEnabled()
        expiryNode.performScrollTo().assertIsNotEnabled()

        // Turning Enable Dictation OFF disables Dictation Auto-Capitalization
        val dictAutoCapNode = compose.onNode(hasText("Auto-Capitalization").and(isToggleable()))
        dictAutoCapNode.performScrollTo().assertIsEnabled()
        compose.onNode(hasText("Enable Dictation").and(isToggleable())).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertFalse(prefs.dictationEnabled)
        dictAutoCapNode.performScrollTo().assertIsNotEnabled()

        // Turning Incognito Mode ON displays the active interlock banner
        compose.onNodeWithTag("incognito_active_banner").assertDoesNotExist()
        compose.onNode(hasText("Incognito Mode").and(isToggleable())).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertTrue(prefs.incognitoMode)
        compose.onNodeWithTag("incognito_active_banner").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun rebuiltSettingsOpensStudiosAndWordListsSheetCleanly() {
        val prefs = KeyboardPreferences(appContext)
        compose.setContent {
            IOSSettingsTheme {
                JboardSettingsScreen(prefs)
            }
        }
        compose.waitForIdle()

        // Open Style Studio and close via Done
        compose.onNode(hasText("Keyboard Style & Colours").and(hasClickAction()))
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithTag("style_studio").assertExists()
        compose.onNodeWithText("Done").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithTag("style_studio").assertDoesNotExist()

        // Open Top Bar Studio from LANGUAGES tab and close via Done
        compose.onNodeWithTag("tab_${SettingsTab.LANGUAGES.name}").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNode(hasText("Top Bar & 4 Corner Buttons").and(hasClickAction()))
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithTag("top_bar_studio").assertExists()
        compose.onNodeWithText("Done").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithTag("top_bar_studio").assertDoesNotExist()

        // Open Word Lists Sheet from TYPING tab and close via Done
        compose.onNodeWithTag("tab_${SettingsTab.TYPING.name}").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNode(hasText("Word Lists").and(hasClickAction()))
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithTag("word_lists_sheet").assertExists()
        compose.onNodeWithTag("word_lists_sheet_done").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithTag("word_lists_sheet").assertDoesNotExist()
    }

    @Test
    fun viAndKoI18nCoverAllStudiosTopBarSlotsAndInterlocks() {
        val viJson = JSONObject(appContext.assets.open("i18n/vi.json").bufferedReader().use { it.readText() })
        val koJson = JSONObject(appContext.assets.open("i18n/ko.json").bufferedReader().use { it.readText() })

        val requiredStudioAndInterlockKeys = buildList {
            // New tab labels, Studio titles, and section headers
            addAll(
                listOf(
                    "Look & Size",
                    "Layout",
                    "Appearance & Style",
                    "Fonts, Effects & Sound",
                    "Keyboard Style & Colours",
                    "Fonts, Emoji, Sound & Haptics",
                    "Top Bar & 4 Corner Buttons",
                    "Bottom Bar & Quick Menus",
                    "Keys, Symbols & Custom Layouts",
                    "Languages & Input Methods",
                    "Multilingual Typing (Latin)",
                    "Gestures & Trackpad",
                    "Swipe & Cursor Gestures",
                    "Text Replacement & Dictionaries",
                    "Export/Import Shortcuts & Dictionary",
                    "Incognito & Privacy",
                    "Backup & Share",
                    "Style Studio",
                    "Feel Studio",
                    "Bottom Bar & Menus",
                    "Keys & Content",
                    "Emoji Tools",
                    "Corner Action Slots",
                    "Top Bar Slot",
                    // Interlock badges, banners & subtitles
                    "Dictation Off",
                    "Clipboard Off",
                    "1 Keyboard",
                    "Enable Clipboard",
                    "Add 2nd Language",
                    INCOGNITO_ACTIVE_BANNER_TEXT,
                    smartFixViKoSubtitle(false),
                    clipboardSuggestSubtitle(false, true),
                    clipboardSuggestSubtitle(true, false),
                    clipboardExpirySubtitle(false),
                    dictationAutoCapSubtitle(false),
                    // Live summary templates
                    "Portrait {0}% · Landscape {1} · {2} · Radius {3}dp",
                    "Theme: {0} · Style: {1} · {2}",
                    "Font: {0} · Sound: {1} · Haptics: {2}",
                    "Top Bar Off · Top Padding {0}dp",
                    "{0} · {1} | {2} · {3}",
                    "Glide: {0} · Spacebar: {1} · Trackpad: {2}",
                    // Korean layout names
                    "2-Beolsik",
                    "Cheonjiin"
                )
            )
            // All 4 Top Bar slot labels
            for (slot in TopBarSlot.entries) {
                add(slot.label)
            }
            // All 18 Top Bar slot action labels and subtitles
            for (action in TopBarSlotCatalog.ACTIONS) {
                add(action.label)
                add(action.subtitle)
            }
        }

        for (k in requiredStudioAndInterlockKeys) {
            assertTrue("vi.json missing key: '$k'", viJson.has(k))
            assertTrue("vi.json blank translation for: '$k'", viJson.optString(k, "").isNotBlank())
            assertTrue("ko.json missing key: '$k'", koJson.has(k))
            assertTrue("ko.json blank translation for: '$k'", koJson.optString(k, "").isNotBlank())
        }

        // Verify runtime I18n.tr() resolution is not shadowed by overly-broad wildcard templates
        try {
            I18n.load(appContext, "vi")
            val viSize = I18n.tr("Portrait 100% · Landscape Auto · Full · Radius 12dp")
            assertTrue("vi size summary: $viSize", viSize.contains("Dọc 100%") && viSize.contains("Bo góc 12dp"))
            assertFalse("vi size summary untranslated: $viSize", viSize.contains("Portrait") || viSize.contains("Radius"))
            val viTheme = I18n.tr("Theme: Match System · Style: Liquid Glass · Blue Accents")
            assertTrue("vi theme summary: $viTheme", viTheme.contains("Giao diện:") && viTheme.contains("Kiểu:"))
            val viFeel = I18n.tr("Font: Default · Sound: Jboard · Haptics: Jboard Tick")
            assertTrue("vi feel summary: $viFeel", viFeel.contains("Phông:") && viFeel.contains("Âm:"))
            val viBottom = I18n.tr("Bottom Bar On · Quick Menus: 4 / 5")
            assertTrue("vi bottom summary: $viBottom", viBottom.contains("Bật thanh dưới"))
            val viKeys = I18n.tr("Number Row: On · Long-Press: 250ms")
            assertTrue("vi keys summary: $viKeys", viKeys.contains("Hàng số:"))
            val viTouch = I18n.tr("Hit-Target: On · Touch Offset: Off")
            assertTrue("vi touch summary: $viTouch", viTouch.contains("Vùng chạm:"))
            val viSwap = I18n.tr("Swap · Left 1")
            assertTrue("vi swap label: $viSwap", viSwap.startsWith("Đổi ·"))
            assertEquals("Telex · Dấu hiện đại", I18n.tr("Telex · Modern Tone"))
            assertEquals("VNI · Dấu cổ điển · EN+VI", I18n.tr("VNI · Classic Tone · EN+VI"))
            assertEquals("Xuất thất bại: disk full", I18n.tr("Export failed: {0}").replace("{0}", "disk full"))
            assertEquals("Xuất thất bại: disk full", I18n.tr("Export failed: disk full"))

            I18n.load(appContext, "ko")
            val koSize = I18n.tr("Portrait 100% · Landscape Auto · Full · Radius 12dp")
            assertTrue("ko size summary: $koSize", koSize.contains("세로 100%") && koSize.contains("모서리 12dp"))
            assertFalse("ko size summary untranslated: $koSize", koSize.contains("Portrait") || koSize.contains("Radius"))
            val koTheme = I18n.tr("Theme: Match System · Style: Liquid Glass · Blue Accents")
            assertTrue("ko theme summary: $koTheme", koTheme.contains("테마:") && koTheme.contains("스타일:"))
            val koFeel = I18n.tr("Font: Default · Sound: Jboard · Haptics: Jboard Tick")
            assertTrue("ko feel summary: $koFeel", koFeel.contains("글꼴:") && koFeel.contains("소리:"))
            val koBottom = I18n.tr("Bottom Bar On · Quick Menus: 4 / 5")
            assertTrue("ko bottom summary: $koBottom", koBottom.contains("하단 바 켜짐"))
            val koKeys = I18n.tr("Number Row: On · Long-Press: 250ms")
            assertTrue("ko keys summary: $koKeys", koKeys.contains("숫자 행:"))
            val koTouch = I18n.tr("Hit-Target: On · Touch Offset: Off")
            assertTrue("ko touch summary: $koTouch", koTouch.contains("터치 보정:"))
            val koSwap = I18n.tr("Swap · Left 1")
            assertTrue("ko swap label: $koSwap", koSwap.startsWith("교체 ·"))
            assertEquals("Telex · 현대 성조", I18n.tr("Telex · Modern Tone"))
            assertEquals("VNI · 고전 성조 · EN+VI", I18n.tr("VNI · Classic Tone · EN+VI"))
            assertEquals("내보내기 실패: disk full", I18n.tr("Export failed: {0}").replace("{0}", "disk full"))
            assertEquals("내보내기 실패: disk full", I18n.tr("Export failed: disk full"))
            assertEquals("두벌식", I18n.tr("2-Beolsik"))
            assertEquals("천지인", I18n.tr("Cheonjiin"))
            assertEquals("두벌식 · 한자", I18n.tr("2-Beolsik · Hanja"))
            assertEquals("천지인 3×4 · 한자", I18n.tr("Cheonjiin 3×4 · Hanja"))
        } finally {
            I18n.load(appContext, "en")
        }
    }

    @Test
    fun offerImportRefreshesTab2SummariesOnApplyAndUndo() {
        val prefs = KeyboardPreferences(appContext).apply {
            keysBelowKeyboard = false
            showNumberRow = true
            globeMenuItems = listOf("languages", "settings")
            periodMenuItems = listOf("punctuation", "clipboard")
            viInputMethod = KeyboardPreferences.VI_INPUT_VNI
            bilingualEnViEnabled = true
            koLayoutStyle = KeyboardPreferences.KO_LAYOUT_CHEONJIIN
            koHanjaSuggestions = false
            keyRemap = mapOf("a" to "b")
        }
        val incomingLink = ShareSetup.exportLink(appContext)
        val defaultGlobeCount = KeyboardPreferences.DEFAULT_GLOBE_MENU_ITEMS.size
        val defaultPeriodCount = KeyboardPreferences.DEFAULT_PERIOD_MENU_ITEMS.size

        // Reset to defaults so every Tab 2 summary visibly changes on Apply and reverts on Undo.
        appContext.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        SettingsStart.tab = SettingsTab.LANGUAGES
        SharedSetupStart.pendingCode = ShareSetup.findCode(incomingLink)
        try {
            compose.setContent {
                IOSSettingsTheme {
                    JboardSettingsScreen(prefs)
                }
            }
            compose.waitForIdle()

            // Before Apply: default Tab 2 summaries are shown underneath the import prompt.
            compose.onNodeWithText("Bottom Bar On · Quick Menus: $defaultGlobeCount / $defaultPeriodCount").assertExists()
            compose.onNodeWithText("Number Row: Off", substring = true).assertExists()
            compose.onNodeWithText("Custom").assertDoesNotExist()
            compose.onNodeWithText("Telex · Modern Tone").assertExists()
            compose.onNodeWithText("2-Beolsik · Hanja").assertExists()

            // Apply setup -> all Tab 2 summaries refresh immediately without reopening sheets.
            compose.onNodeWithText("Use Setup").performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
            compose.onNodeWithText("Setup Imported").assertExists()
            compose.onNodeWithText("Bottom Bar Off · Quick Menus: 2 / 2").assertExists()
            compose.onNodeWithText("Number Row: On", substring = true).assertExists()
            compose.onNodeWithText("Custom").assertExists()
            compose.onNodeWithText("VNI · Modern Tone · EN+VI").assertExists()
            compose.onNodeWithText("Cheonjiin 3×4").assertExists()
            compose.onNodeWithText("2-Beolsik · Hanja").assertDoesNotExist()

            // Undo -> all Tab 2 summaries immediately revert back to the prior values.
            compose.onNodeWithText("Undo").performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
            compose.onNodeWithText("Bottom Bar On · Quick Menus: $defaultGlobeCount / $defaultPeriodCount").assertExists()
            compose.onNodeWithText("Number Row: Off", substring = true).assertExists()
            compose.onNodeWithText("Custom").assertDoesNotExist()
            compose.onNodeWithText("Telex · Modern Tone").assertExists()
            compose.onNodeWithText("2-Beolsik · Hanja").assertExists()
        } finally {
            SettingsStart.tab = null
            SharedSetupStart.pendingCode = null
        }
    }
}
