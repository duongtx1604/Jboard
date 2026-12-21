package com.jboard.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.jboard.keyboard.clipboard.ClipboardDatabase
import com.jboard.keyboard.dictionary.TextReplacementManager
import com.jboard.keyboard.dictionary.Trie
import com.jboard.keyboard.layout.KeyDefinition
import com.jboard.keyboard.layout.KeyType
import com.jboard.keyboard.layout.KeyboardLayoutFactory
import com.jboard.keyboard.layout.KeyboardMode
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.layout.OneHandedMode
import com.jboard.keyboard.service.KeyboardActionListener
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.ui.TouchOffsetResetter
import com.jboard.keyboard.ui.TypingHarness
import com.jboard.keyboard.view.JboardKeyboardView
import com.jboard.keyboard.view.SuggestionStripView
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class JboardV110AuditTest {

    private lateinit var appContext: Context

    @Before
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
        appContext.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        appContext.getSharedPreferences("jboard_text_replacements", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private inline fun withHarness(
        noinline configure: KeyboardPreferences.() -> Unit = {},
        block: (TypingHarness) -> Unit
    ) {
        val h = TypingHarness(configure = configure)
        try {
            block(h)
        } finally {
            h.service.onDestroy()
        }
    }

    private fun TypingHarness.raw(s: String) {
        for (c in s) {
            service.onText(c.toString(), -1f, -1f)
            idle(5)
        }
    }

    private fun TypingHarness.space() {
        val sp = keyboard.layout!!.rows.flatten().first { it.keyType == KeyType.SPACE }
        service.onKey(sp)
        idle(20)
    }

    private fun touchEvent(action: Int, x: Float, y: Float, downTime: Long, eventTime: Long = downTime): MotionEvent {
        return MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
    }

    // (1) vi_shortcuts_100.json loads 100 unique entries all scoped to lang='vi'
    @Test
    fun viShortcuts100PresetLoads100UniqueViScopedEntries() {
        val raw = appContext.assets.open(TextReplacementManager.VI_PRESET_ASSET)
            .bufferedReader()
            .use { it.readText() }
        val root = JSONObject(raw)
        val arr = root.getJSONArray("shortcuts")
        assertEquals("Preset JSON must contain exactly 100 shortcuts", 100, arr.length())

        val seenKeys = linkedSetOf<String>()
        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            val key = item.optString("key", "").ifBlank { item.optString("shortcut", "") }.trim().lowercase()
            val phrase = item.optString("phrase", "").trim()
            val lang = item.optString("lang", "")

            assertTrue("Entry #$i key must not be blank", key.isNotEmpty())
            assertTrue("Entry #$i phrase must not be blank for key '$key'", phrase.isNotEmpty())
            assertEquals("Entry '$key' must be scoped to lang='vi'", "vi", lang)
            assertTrue("Duplicate shortcut key '$key' in vi_shortcuts_100.json", seenKeys.add(key))
        }
        assertEquals(100, seenKeys.size)

        val trm = TextReplacementManager(appContext)
        assertTrue(
            "TextReplacementManager must start empty with no auto-loaded default shortcuts",
            trm.getAllEntries().isEmpty()
        )
        assertNull("Default English shortcut 'omw' must not be preloaded", trm.getEntry("omw"))
        assertEquals(100, trm.importVietnamesePreset())
        val loadedVi = trm.getAllEntries().filter { it.lang == "vi" }
        assertEquals("importVietnamesePreset must load all 100 bundled VI entries", 100, loadedVi.size)
        for (key in seenKeys) {
            val entry = trm.getEntry(key)
            assertNotNull("Expected bundled VI shortcut '$key' to be loaded", entry)
            assertEquals("Expected lang='vi' for '$key'", "vi", entry!!.lang)
        }
    }

    // (2) 'k'->'không' and 'v'->'vậy' expand in VIETNAMESE mode and do NOT expand in QWERTY or KOREAN
    @Test
    fun viShortcutsKAndVExpandOnlyInVietnameseNotInQwertyOrKorean() {
        val trm = TextReplacementManager(appContext)
        assertEquals(100, trm.importVietnamesePreset())
        assertEquals("không", trm.findReplacement("k", "k", triggerIsBoundary = true, activeLang = "vi"))
        assertEquals("vậy", trm.findReplacement("v", "v", triggerIsBoundary = true, activeLang = "vi"))
        assertNull(trm.findReplacement("k", "k", triggerIsBoundary = true, activeLang = "en"))
        assertNull(trm.findReplacement("v", "v", triggerIsBoundary = true, activeLang = "en"))
        assertNull(trm.findReplacement("k", "k", triggerIsBoundary = true, activeLang = "ko"))
        assertNull(trm.findReplacement("v", "v", triggerIsBoundary = true, activeLang = "ko"))

        // End-to-end IME verification across VIETNAMESE, QWERTY, and KOREAN
        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.VIETNAMESE
            autocorrectEnabled = false
        }) { h ->
            h.forceCase = true
            h.service.syncCoreShortcutsForTest()

            // VIETNAMESE: 'k' -> 'không', 'v' -> 'vậy'
            assertEquals(LanguageLayout.VIETNAMESE, h.service.activeLanguageForTest())
            h.raw("k")
            h.space()
            h.raw("v")
            h.space()
            assertEquals("không vậy ", h.text)

            // QWERTY: 'k' and 'v' stay literal
            h.service.onLanguageSelected(LanguageLayout.QWERTY)
            h.idle(20)
            assertEquals(LanguageLayout.QWERTY, h.service.activeLanguageForTest())
            val beforeEn = h.text
            h.raw("k")
            h.space()
            h.raw("v")
            h.space()
            assertEquals(beforeEn + "k v ", h.text)

            // KOREAN: 'k' and 'v' do NOT expand to Vietnamese phrases
            h.service.onLanguageSelected(LanguageLayout.KOREAN)
            h.idle(20)
            assertEquals(LanguageLayout.KOREAN, h.service.activeLanguageForTest())
            val beforeKo = h.text
            h.raw("k")
            h.space()
            h.raw("v")
            h.space()
            val koAdded = h.text.removePrefix(beforeKo)
            assertFalse("KOREAN mode must not expand 'k' to 'không', got: $koAdded", koAdded.contains("không"))
            assertFalse("KOREAN mode must not expand 'v' to 'vậy', got: $koAdded", koAdded.contains("vậy"))
            assertEquals("k v ", koAdded)
        }
    }

    // (3) SuggestionStripView top-left Mic button visibility, active state, and onMicRequested callback
    @Test
    fun suggestionStripTopLeftMicVisibilityActiveStateAndCallback() {
        val strip = SuggestionStripView(appContext)
        val d = appContext.resources.displayMetrics.density
        val widthPx = (393f * d).toInt()
        val heightPx = (44f * d).toInt()
        strip.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY)
        )
        strip.layout(0, 0, widthPx, heightPx)

        assertTrue("Mic button should be visible by default", strip.showMicButton)
        assertFalse("Mic button should be inactive by default", strip.micActive)

        var micRequests = 0
        strip.onMicRequested = { micRequests++ }

        // Top-left Mic hit rect starts at 6dp with width 44dp -> center is around 28dp
        val micX = 28f * d
        val micY = heightPx / 2f
        val t1 = SystemClock.uptimeMillis()
        assertTrue(strip.onTouchEvent(touchEvent(MotionEvent.ACTION_DOWN, micX, micY, t1)))
        assertTrue(strip.onTouchEvent(touchEvent(MotionEvent.ACTION_UP, micX, micY, t1, t1 + 30)))
        assertEquals("Tapping top-left Mic button must invoke onMicRequested", 1, micRequests)

        // Active state toggles cleanly and draws without error
        strip.micActive = true
        assertTrue(strip.micActive)
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        strip.draw(Canvas(bmp))
        strip.micActive = false
        assertFalse(strip.micActive)
        strip.draw(Canvas(bmp))
        bmp.recycle()

        // Hiding Mic button disables hit-testing on the top-left slot
        strip.showMicButton = false
        assertFalse(strip.showMicButton)
        val t2 = t1 + 100
        strip.onTouchEvent(touchEvent(MotionEvent.ACTION_DOWN, micX, micY, t2))
        strip.onTouchEvent(touchEvent(MotionEvent.ACTION_UP, micX, micY, t2, t2 + 30))
        assertEquals("Hidden Mic button must not fire onMicRequested", 1, micRequests)
    }

    // (4) keysBelowKeyboard=false omits Globe/Mic from bottom row giving a wide Spacebar
    @Test
    fun keysBelowKeyboardFalseOmitsGlobeAndMicKeepingWideSpacebar() {
        var spaceFractionWhenBelowFalse = 0f
        var spaceWidthRatioWhenBelowFalse = 0f

        withHarness({
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE, LanguageLayout.KOREAN)
            activeLanguage = LanguageLayout.QWERTY
            keysBelowKeyboard = false
            toolsKey = false
            dictationEnabled = true
            emojiKeyInRow = false
            showPeriodKey = false
            showCommaKey = false
        }) { h ->
            val layout = h.keyboard.layout!!
            val bottomRow = layout.rows.last()
            assertTrue(
                "Bottom row must omit Globe when keysBelowKeyboard=false",
                bottomRow.none { it.keyType == KeyType.GLOBE }
            )
            assertTrue(
                "Bottom row must omit Dictation/Mic when keysBelowKeyboard=false",
                bottomRow.none { it.keyType == KeyType.DICTATION }
            )
            assertNull("Bottom bar left key must be null when keysBelowKeyboard=false", layout.barLeftKey)
            assertFalse("Bottom bar mic must be disabled", layout.barShowsMic)

            val spaceKey = bottomRow.first { it.keyType == KeyType.SPACE }
            val totalRowWeight = bottomRow.sumOf { it.weight.toDouble() }.toFloat()
            spaceFractionWhenBelowFalse = spaceKey.weight / totalRowWeight
            spaceWidthRatioWhenBelowFalse = spaceKey.bounds.width() / h.keyboard.width.toFloat()
            assertTrue(
                "Spacebar must remain wide (>= 40% of keyboard width), got ratio=$spaceWidthRatioWhenBelowFalse",
                spaceWidthRatioWhenBelowFalse >= 0.40f
            )
            assertTrue(
                "Spacebar weight fraction must be wide (>= 45% of bottom row), got fraction=$spaceFractionWhenBelowFalse",
                spaceFractionWhenBelowFalse >= 0.45f
            )
        }

        // Compare against a layout that includes both Globe and Dictation in the bottom row
        val crowdedLayout = KeyboardLayoutFactory.createLayout(
            language = LanguageLayout.QWERTY,
            mode = KeyboardMode.LOWERCASE,
            emojiInRow = true,
            dictationInRow = true,
            globeInRow = true
        )
        val crowdedBottomRow = crowdedLayout.rows.last()
        val crowdedSpaceFraction = crowdedBottomRow.first { it.keyType == KeyType.SPACE }.weight /
            crowdedBottomRow.sumOf { it.weight.toDouble() }.toFloat()
        assertTrue(
            "keysBelowKeyboard=false spacebar share ($spaceFractionWhenBelowFalse) must exceed crowded bottom row ($crowdedSpaceFraction)",
            spaceFractionWhenBelowFalse > crowdedSpaceFraction
        )
    }

    // (5) horizontal swipe on Spacebar fires onLanguageSwipe(+1/-1) without emitting Space and resets spaceLanguageSwiped on next ACTION_DOWN
    @Test
    fun spacebarHorizontalSwipeFiresOnLanguageSwipeWithoutSpaceAndResetsOnNextDown() {
        val prefs = KeyboardPreferences(appContext)
        prefs.spaceSwipeCursor = false

        val view = JboardKeyboardView(appContext)
        view.preferences = prefs
        val d = appContext.resources.displayMetrics.density
        val widthPx = (393f * d).toInt()
        val heightPx = (260f * d).toInt()

        val layout = KeyboardLayoutFactory.createLayout(
            language = LanguageLayout.QWERTY,
            mode = KeyboardMode.LOWERCASE
        )
        view.layout = layout
        view.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, widthPx, heightPx)

        val languageSwipes = mutableListOf<Int>()
        val emittedKeys = mutableListOf<KeyType>()
        view.actionListener = object : KeyboardActionListener {
            override fun onKey(key: KeyDefinition) { emittedKeys += key.keyType }
            override fun onText(text: String, touchX: Float, touchY: Float) {}
            override fun onDelete() {}
            override fun onShiftToggle() {}
            override fun onModeChange(mode: KeyboardMode) {}
            override fun onLanguageSwitch() {}
            override fun onLanguageSwipe(direction: Int) { languageSwipes += direction }
            override fun onLanguageSelected(language: LanguageLayout) {}
            override fun onOneHandedModeChange(oneHandedMode: OneHandedMode) {}
            override fun onEmojiPickerRequested() {}
            override fun onCursorMoved(deltaSteps: Int) {}
            override fun onGlideTypingCompleted(candidates: List<String>) {}
            override fun getDictionaryTrie(): Trie? = null
        }

        val spaceKey = view.layout!!.rows.flatten().first { it.keyType == KeyType.SPACE }
        val cx = spaceKey.bounds.centerX()
        val cy = spaceKey.bounds.centerY()
        val swipeDist = 55f * d

        // Swipe right -> +1, no SPACE key emitted
        val t1 = SystemClock.uptimeMillis()
        view.onTouchEvent(touchEvent(MotionEvent.ACTION_DOWN, cx, cy, t1))
        view.onTouchEvent(touchEvent(MotionEvent.ACTION_MOVE, cx + swipeDist, cy, t1, t1 + 20))
        view.onTouchEvent(touchEvent(MotionEvent.ACTION_UP, cx + swipeDist, cy, t1, t1 + 40))
        assertEquals(listOf(1), languageSwipes)
        assertTrue("Swipe right must not emit SPACE", emittedKeys.none { it == KeyType.SPACE })

        // Swipe left -> -1, no SPACE key emitted
        val t2 = t1 + 100
        view.onTouchEvent(touchEvent(MotionEvent.ACTION_DOWN, cx, cy, t2))
        view.onTouchEvent(touchEvent(MotionEvent.ACTION_MOVE, cx - swipeDist, cy, t2, t2 + 20))
        view.onTouchEvent(touchEvent(MotionEvent.ACTION_UP, cx - swipeDist, cy, t2, t2 + 40))
        assertEquals(listOf(1, -1), languageSwipes)
        assertTrue("Swipe left must not emit SPACE", emittedKeys.none { it == KeyType.SPACE })

        // Interrupted swipe (no ACTION_UP) followed by a fresh ACTION_DOWN resets spaceLanguageSwiped
        val t3 = t2 + 100
        view.onTouchEvent(touchEvent(MotionEvent.ACTION_DOWN, cx, cy, t3))
        view.onTouchEvent(touchEvent(MotionEvent.ACTION_MOVE, cx + swipeDist, cy, t3, t3 + 20))
        assertEquals(listOf(1, -1, 1), languageSwipes)

        // Next ACTION_DOWN must clear spaceLanguageSwiped so a normal Space tap emits SPACE
        val t4 = t3 + 100
        view.onTouchEvent(touchEvent(MotionEvent.ACTION_DOWN, cx, cy, t4))
        view.onTouchEvent(touchEvent(MotionEvent.ACTION_UP, cx, cy, t4, t4 + 25))
        assertEquals(listOf(KeyType.SPACE), emittedKeys)
    }

    // (6) ClipboardDatabase v2 addMediaClip + ClipboardEntry.isImage round-trip
    @Test
    fun clipboardDatabaseV2AddMediaClipAndIsImageRoundTrip() {
        appContext.deleteDatabase("jboard_clipboard.db")
        val db = ClipboardDatabase(appContext)
        try {
            val imageId = db.addMediaClip(
                label = "Photo clip",
                mimeType = "image/png",
                mediaPath = "/data/user/0/com.jboard.keyboard/cache/clip_01.png",
                uriString = "content://media/external/images/media/101"
            )
            assertTrue("addMediaClip must return positive row id", imageId > 0L)

            val uriOnlyId = db.addMediaClip(
                label = "Remote image ref",
                mimeType = "image/jpeg",
                mediaPath = null,
                uriString = "content://media/external/images/media/102"
            )
            assertTrue(uriOnlyId > 0L)

            val textId = db.addClip("Plain text clip")
            assertTrue(textId > 0L)

            val clips = db.getAllClips()
            val imageEntry = clips.firstOrNull { it.id == imageId }
            assertNotNull("Persisted image clip must be returned by getAllClips()", imageEntry)
            assertEquals("Photo clip", imageEntry!!.text)
            assertEquals("image/png", imageEntry.mimeType)
            assertEquals("/data/user/0/com.jboard.keyboard/cache/clip_01.png", imageEntry.mediaPath)
            assertEquals("content://media/external/images/media/101", imageEntry.uriString)
            assertTrue("Image clip with mediaPath must report isImage=true", imageEntry.isImage)

            val uriOnlyEntry = clips.firstOrNull { it.id == uriOnlyId }
            assertNotNull(uriOnlyEntry)
            assertFalse("Image clip without cached mediaPath must report isImage=false", uriOnlyEntry!!.isImage)

            val textEntry = clips.firstOrNull { it.id == textId }
            assertNotNull(textEntry)
            assertEquals("text/plain", textEntry!!.mimeType)
            assertFalse("Plain text clip must report isImage=false", textEntry.isImage)
        } finally {
            db.close()
        }
    }

    // (7) TouchOffsetResetter triggers PREF_RESET_AT and resets offsets cleanly
    @Test
    fun touchOffsetResetterTriggersPrefResetAtAndResetsOffsetsCleanly() {
        val rootOffsets = File(appContext.filesDir, "touch_offsets.json").apply {
            parentFile?.mkdirs()
            writeText("""{"a":[1.5,-0.5]}""")
        }
        val coreOffsets = File(File(appContext.filesDir, "jboard_core"), "touch_offsets.json").apply {
            parentFile?.mkdirs()
            writeText("""{"e":[-2.0,1.0]}""")
        }
        assertTrue(rootOffsets.exists())
        assertTrue(coreOffsets.exists())

        val prefs = appContext.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)
        assertEquals(0L, prefs.getLong(TouchOffsetResetter.PREF_RESET_AT, 0L))

        withHarness { h ->
            assertEquals(0, h.service.touchOffsetResetCountForTest)

            val resetTimestamp = TouchOffsetResetter.reset(appContext)
            assertTrue("TouchOffsetResetter.reset must return a positive timestamp", resetTimestamp > 0L)
            assertEquals(
                "PREF_RESET_AT must record the returned reset timestamp",
                resetTimestamp,
                prefs.getLong(TouchOffsetResetter.PREF_RESET_AT, 0L)
            )
            assertFalse("Root touch_offsets.json must be deleted", rootOffsets.exists())
            assertFalse("jboard_core/touch_offsets.json must be deleted", coreOffsets.exists())
            assertEquals(
                "IME listener must react to PREF_RESET_AT and reset core offsets",
                1,
                h.service.touchOffsetResetCountForTest
            )
        }
    }

    // (8) app/src/main/assets/i18n/vi.json covers all keys in keys.txt with no empty values
    @Test
    fun viI18nJsonCoversAllKeysInKeysTxtWithNoEmptyValues() {
        val keys = appContext.assets.open("i18n/keys.txt")
            .bufferedReader()
            .useLines { seq -> seq.filter { it.isNotEmpty() }.map { it.replace("\\n", "\n") }.toList() }
        assertTrue("i18n/keys.txt must not be empty", keys.isNotEmpty())

        val viRaw = appContext.assets.open("i18n/vi.json")
            .bufferedReader()
            .use { it.readText() }
        val viJson = JSONObject(viRaw)

        val missingKeys = mutableListOf<String>()
        val emptyValueKeys = mutableListOf<String>()
        for (key in keys) {
            if (!viJson.has(key)) {
                missingKeys += key
            } else if (viJson.optString(key, "").isBlank()) {
                emptyValueKeys += key
            }
        }

        assertTrue(
            "vi.json is missing ${missingKeys.size} keys from keys.txt: ${missingKeys.take(10)}",
            missingKeys.isEmpty()
        )
        assertTrue(
            "vi.json has ${emptyValueKeys.size} empty/blank values for keys.txt entries: ${emptyValueKeys.take(10)}",
            emptyValueKeys.isEmpty()
        )
    }
}
