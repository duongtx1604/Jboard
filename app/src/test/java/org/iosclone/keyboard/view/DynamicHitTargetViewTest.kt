package org.iosclone.keyboard.view

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import org.iosclone.keyboard.dictionary.TextReplacementManager
import org.iosclone.keyboard.dictionary.Trie
import org.iosclone.keyboard.dictionary.UserDictionaryDb
import org.iosclone.keyboard.layout.KeyDefinition
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardLayout
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.layout.OneHandedMode
import org.iosclone.keyboard.service.KeyboardActionListener
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.settings.ui.SettingsTab
import org.iosclone.keyboard.settings.ui.TouchOffsetResetter
import org.iosclone.keyboard.settings.ui.rowIconFor
import org.iosclone.keyboard.settings.ui.tabOfSection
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DynamicHitTargetViewTest {

    private lateinit var context: Context
    private lateinit var prefs: KeyboardPreferences
    private lateinit var view: IOSKeyboardView
    private lateinit var qwerty: KeyboardLayout
    private lateinit var listener: RecordingActionListener

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("ios_text_replacements", Context.MODE_PRIVATE).edit().clear().commit()
        prefs = KeyboardPreferences(context)
        listener = RecordingActionListener()

        view = IOSKeyboardView(context)
        view.preferences = prefs
        view.actionListener = listener

        qwerty = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE)
        view.layout = qwerty
        layoutView(view, 1080, 720)
    }

    private fun layoutView(v: View, w: Int, h: Int) {
        val wSpec = View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY)
        val hSpec = View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.AT_MOST)
        v.measure(wSpec, hSpec)
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
    }

    private fun findLetter(layout: KeyboardLayout, ch: Char): KeyDefinition =
        layout.rows.flatten().first {
            it.keyType == KeyType.CHARACTER && it.label.equals(ch.toString(), ignoreCase = true)
        }

    private fun findKeyByType(layout: KeyboardLayout, type: KeyType): KeyDefinition =
        layout.rows.flatten().first { it.keyType == type }

    private fun motionEvent(action: Int, x: Float, y: Float, downTime: Long, eventTime: Long = downTime): MotionEvent =
        MotionEvent.obtain(downTime, eventTime, action, x, y, 0)

    @Test
    fun measureExportsLetterKeyCenterGridToCallback() {
        val freshView = IOSKeyboardView(context)
        freshView.preferences = prefs
        var captured: IOSKeyboardView.KeyGridSnapshot? = null
        freshView.onKeyGridMeasured = { captured = it }

        val layout = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE)
        freshView.layout = layout
        layoutView(freshView, 1080, 720)

        val grid = captured
        assertNotNull("onKeyGridMeasured must fire after measure/layout", grid)
        grid!!
        assertEquals(LanguageLayout.QWERTY, grid.language)
        assertEquals(26, grid.chars.size)
        assertEquals(26, grid.centerX.size)
        assertEquals(26, grid.centerY.size)
        assertTrue("keyWidth must be positive", grid.keyWidth > 20f)
        assertTrue("keyHeight must be positive", grid.keyHeight > 20f)

        val keyE = findLetter(layout, 'e')
        val idxE = grid.chars.indexOf('e')
        assertTrue("Letter 'e' must be in exported grid", idxE >= 0)
        assertEquals(keyE.bounds.centerX(), grid.centerX[idxE], 0.01f)
        assertEquals(keyE.bounds.centerY(), grid.centerY[idxE], 0.01f)
        assertEquals(grid, freshView.exportKeyGrid())
    }

    @Test
    fun numericLayoutDoesNotOverwriteLetterKeyGrid() {
        var callbackCount = 0
        view.onKeyGridMeasured = { callbackCount++ }
        // Setting onKeyGridMeasured immediately replays the existing letter grid once.
        assertEquals(1, callbackCount)

        val numeric = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.NUMERIC)
        view.layout = numeric
        layoutView(view, 1080, 720)

        assertEquals("Numeric page must not emit a letter key grid", 1, callbackCount)
    }

    @Test
    fun touchResolverNudgesLetterTapAndUpdatesMagnifierAndDispatchesResolvedChar() {
        val keyR = findLetter(qwerty, 'r')
        var resolverCalls = 0
        var seenDynamic = false
        var seenAdaptive = false
        var seenRawLabel: String? = null

        view.touchResolver = { _, _, rawKey, dynamicOn, adaptiveOn ->
            resolverCalls++
            seenRawLabel = rawKey.label
            seenDynamic = dynamicOn
            seenAdaptive = adaptiveOn
            'e'
        }

        val tapX = keyR.bounds.left + 2f
        val tapY = keyR.bounds.centerY()
        val t0 = SystemClock.uptimeMillis()

        val down = motionEvent(MotionEvent.ACTION_DOWN, tapX, tapY, t0)
        view.onTouchEvent(down)
        down.recycle()

        assertEquals(1, resolverCalls)
        assertEquals("r", seenRawLabel)
        assertTrue(seenDynamic)
        assertTrue(seenAdaptive)
        assertEquals("Magnifier/pressed key should reflect resolved key", "e", view.pressedKeyForTest?.label)

        val up = motionEvent(MotionEvent.ACTION_UP, tapX, tapY, t0, t0 + 40L)
        view.onTouchEvent(up)
        up.recycle()

        assertEquals(listOf("e"), listener.texts)
    }

    @Test
    fun touchResolverSkippedWhenBothDynamicAndAdaptivePrefsDisabled() {
        prefs.dynamicHitTarget = false
        prefs.adaptiveTouchOffset = false

        var called = false
        view.touchResolver = { _, _, _, _, _ ->
            called = true
            'e'
        }

        val keyR = findLetter(qwerty, 'r')
        val t0 = SystemClock.uptimeMillis()
        val down = motionEvent(MotionEvent.ACTION_DOWN, keyR.bounds.centerX(), keyR.bounds.centerY(), t0)
        val up = motionEvent(MotionEvent.ACTION_UP, keyR.bounds.centerX(), keyR.bounds.centerY(), t0, t0 + 30L)
        view.onTouchEvent(down)
        view.onTouchEvent(up)
        down.recycle()
        up.recycle()

        assertFalse("touchResolver must not run when both preferences are disabled", called)
        assertEquals(listOf("r"), listener.texts)
    }

    @Test
    fun touchResolverNullOrZeroOrUnknownCharFallsBackToRawKey() {
        val keyT = findLetter(qwerty, 't')

        view.touchResolver = { _, _, _, _, _ -> null }
        assertEquals("t", view.resolveKeyAt(qwerty, keyT.bounds.centerX(), keyT.bounds.centerY())?.label)

        view.touchResolver = { _, _, _, _, _ -> '\u0000' }
        assertEquals("t", view.resolveKeyAt(qwerty, keyT.bounds.centerX(), keyT.bounds.centerY())?.label)

        view.touchResolver = { _, _, _, _, _ -> 'Ж' }
        assertEquals("t", view.resolveKeyAt(qwerty, keyT.bounds.centerX(), keyT.bounds.centerY())?.label)
    }

    @Test
    fun spacebarTrackpadUnaffectedByTouchResolver() {
        var resolverCalled = false
        view.touchResolver = { _, _, _, _, _ ->
            resolverCalled = true
            'e'
        }

        val space = findKeyByType(qwerty, KeyType.SPACE)
        val t0 = SystemClock.uptimeMillis()
        val down = motionEvent(MotionEvent.ACTION_DOWN, space.bounds.centerX(), space.bounds.centerY(), t0)
        view.onTouchEvent(down)
        down.recycle()

        assertFalse("Spacebar must never invoke letter touchResolver", resolverCalled)

        // Advance main looper past long-press delay so trackpad activates
        shadowOf(android.os.Looper.getMainLooper()).idleFor(600, TimeUnit.MILLISECONDS)
        assertTrue("Spacebar long-press must enter trackpad mode", view.isTrackpadMode)

        val move = motionEvent(MotionEvent.ACTION_MOVE, space.bounds.centerX() + 80f, space.bounds.centerY(), t0, t0 + 620L)
        view.onTouchEvent(move)
        move.recycle()
        assertTrue("Trackpad drag must emit cursor movement", listener.cursorSteps.any { it > 0 })

        val up = motionEvent(MotionEvent.ACTION_UP, space.bounds.centerX() + 80f, space.bounds.centerY(), t0, t0 + 650L)
        view.onTouchEvent(up)
        up.recycle()
        assertFalse("Releasing finger must exit trackpad mode", view.isTrackpadMode)
    }

    @Test
    fun glideTypingUnaffectedByTouchResolver() {
        prefs.gestureTypingEnabled = true
        val trie = Trie().apply {
            insert("hello", 1000)
            insert("help", 500)
        }
        listener.trie = trie

        // Even with a touchResolver attached, dragging across keys must still start glide typing.
        view.touchResolver = { _, _, raw, _, _ -> raw.label.firstOrNull() }

        val keyH = findLetter(qwerty, 'h')
        val keyE = findLetter(qwerty, 'e')
        val keyL = findLetter(qwerty, 'l')
        val keyO = findLetter(qwerty, 'o')
        val t0 = SystemClock.uptimeMillis()

        val down = motionEvent(MotionEvent.ACTION_DOWN, keyH.bounds.centerX(), keyH.bounds.centerY(), t0)
        val moveE = motionEvent(MotionEvent.ACTION_MOVE, keyE.bounds.centerX(), keyE.bounds.centerY(), t0, t0 + 80L)
        val moveL = motionEvent(MotionEvent.ACTION_MOVE, keyL.bounds.centerX(), keyL.bounds.centerY(), t0, t0 + 180L)
        val moveO = motionEvent(MotionEvent.ACTION_MOVE, keyO.bounds.centerX(), keyO.bounds.centerY(), t0, t0 + 260L)
        val up = motionEvent(MotionEvent.ACTION_UP, keyO.bounds.centerX(), keyO.bounds.centerY(), t0, t0 + 300L)

        view.onTouchEvent(down)
        view.onTouchEvent(moveE)
        view.onTouchEvent(moveL)
        view.onTouchEvent(moveO)
        view.onTouchEvent(up)
        down.recycle()
        moveE.recycle()
        moveL.recycle()
        moveO.recycle()
        up.recycle()

        assertTrue("Glide typing must complete with candidates", listener.glideResults.isNotEmpty())
        assertTrue("Glide candidates should include 'hello'", listener.glideResults.first().contains("hello"))
    }

    @Test
    fun previewModeBypassesTouchResolver() {
        view.previewMode = true
        var resolverCalled = false
        var picked: KeyDefinition? = null
        view.touchResolver = { _, _, _, _, _ ->
            resolverCalled = true
            'e'
        }
        view.onKeyPicked = { picked = it }

        val keyR = findLetter(qwerty, 'r')
        val t0 = SystemClock.uptimeMillis()
        val down = motionEvent(MotionEvent.ACTION_DOWN, keyR.bounds.centerX(), keyR.bounds.centerY(), t0)
        val up = motionEvent(MotionEvent.ACTION_UP, keyR.bounds.centerX(), keyR.bounds.centerY(), t0, t0 + 30L)
        view.onTouchEvent(down)
        view.onTouchEvent(up)
        down.recycle()
        up.recycle()

        assertFalse("Preview mode must bypass touchResolver", resolverCalled)
        assertEquals("r", picked?.label)
    }

    @Test
    fun touchOffsetResetterDeletesPersistedFilesAndRecordsTimestamp() {
        val rootFile = File(context.filesDir, "touch_offsets.json").apply { writeText("{\"version\":1}") }
        val nestedDir = File(context.filesDir, "jboard_core").apply { mkdirs() }
        val nestedFile = File(nestedDir, "touch_offsets.json").apply { writeText("{\"version\":1}") }

        val ts = TouchOffsetResetter.reset(context)

        assertFalse("Root touch_offsets.json must be deleted", rootFile.exists())
        assertFalse("Nested touch_offsets.json must be deleted", nestedFile.exists())
        assertTrue("Reset timestamp must be positive", ts > 0L)
        val savedTs = context.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE)
            .getLong(TouchOffsetResetter.PREF_RESET_AT, 0L)
        assertEquals(ts, savedTs)
    }

    @Test
    fun textReplacementJsonBackupRoundTripPreservesGlobalAndPerShortcutInstant() {
        val replacements = TextReplacementManager(context)
        val userDb = UserDictionaryDb.getInstance(context)
        prefs.globalInstantExpand = true
        replacements.addOrUpdateShortcut("wfh", "Work from home", instant = false)
        replacements.addOrUpdateShortcut(";mail", "jack@example.com", instant = true)
        replacements.addPersonalWord("jboard")
        userDb.insertOrIncrementWord("telexword", "VIETNAMESE")

        val exported = replacements.exportToJson(userDb)
        val parsed = JSONObject(exported)
        assertEquals(TextReplacementManager.EXPORT_VERSION, parsed.getInt("version"))
        assertTrue(parsed.getBoolean("globalInstantExpand"))
        val shortcutsArr = parsed.getJSONArray("shortcuts")
        val exportedShortcuts = (0 until shortcutsArr.length()).map { shortcutsArr.getJSONObject(it).getString("shortcut") }
        assertTrue("Canonical schema must use 'shortcut' field", "wfh" in exportedShortcuts && ";mail" in exportedShortcuts)

        // Clear state and re-import through TextReplacementManager
        prefs.globalInstantExpand = false
        replacements.deleteShortcut("wfh")
        replacements.deleteShortcut(";mail")
        replacements.removePersonalWord("jboard")

        val summary = replacements.importFromJson(exported, userDb, replaceExisting = true)
        assertTrue("At least 2 shortcuts must be imported", summary.shortcutsImported >= 2)
        assertTrue("Personal words must be imported", summary.personalWordsImported >= 2)
        assertTrue(prefs.globalInstantExpand)
        assertTrue(replacements.globalInstantExpand)
        assertEquals("Work from home", replacements.getReplacement("wfh"))
        assertEquals("jack@example.com", replacements.getReplacement(";mail"))
        assertEquals(true, replacements.getEntry(";mail")?.instant)
        assertEquals(false, replacements.getEntry("wfh")?.instant)
        assertTrue("Personal word 'jboard' must round-trip", "jboard" in replacements.getPersonalWords())
        assertTrue("UserDictionaryDb word 'telexword' must round-trip", "telexword" in replacements.getPersonalWords())

        // With globalInstantExpand disabled, only per-shortcut instant=true expands mid-typing
        prefs.globalInstantExpand = false
        assertEquals(
            "jack@example.com",
            replacements.findReplacement(";mail", ";mail", triggerIsBoundary = false)
        )
        assertNull(
            replacements.findReplacement("wfh", "wfh", triggerIsBoundary = false)
        )
        assertEquals(
            "Work from home",
            replacements.findReplacement("wfh", "ừh", triggerIsBoundary = true)
        )
    }

    @Test
    fun spaceLanguageSwipedResetsOnActionDownSoNextTapAndSwipeWork() {
        prefs.spaceSwipeCursor = false
        val space = findKeyByType(qwerty, KeyType.SPACE)
        val keyE = findLetter(qwerty, 'e')
        val t0 = SystemClock.uptimeMillis()

        // Swipe horizontally across spacebar to trigger a language switch (sets spaceLanguageSwiped = true)
        val downSpace = motionEvent(MotionEvent.ACTION_DOWN, space.bounds.centerX(), space.bounds.centerY(), t0)
        val moveRight = motionEvent(MotionEvent.ACTION_MOVE, space.bounds.centerX() + 200f, space.bounds.centerY(), t0, t0 + 40L)
        view.onTouchEvent(downSpace)
        view.onTouchEvent(moveRight)
        downSpace.recycle()
        moveRight.recycle()
        assertEquals(listOf(1), listener.languageSwipes)

        // Without an intervening ACTION_UP, a new ACTION_DOWN + ACTION_UP on 'e' must reset spaceLanguageSwiped
        val downE = motionEvent(MotionEvent.ACTION_DOWN, keyE.bounds.centerX(), keyE.bounds.centerY(), t0 + 100L)
        val upE = motionEvent(MotionEvent.ACTION_UP, keyE.bounds.centerX(), keyE.bounds.centerY(), t0 + 100L, t0 + 130L)
        view.onTouchEvent(downE)
        view.onTouchEvent(upE)
        downE.recycle()
        upE.recycle()
        assertEquals("Letter tap after interrupted space swipe must dispatch cleanly", listOf("e"), listener.texts)

        // Subsequent spacebar swipe must also work cleanly
        val downSpace2 = motionEvent(MotionEvent.ACTION_DOWN, space.bounds.centerX(), space.bounds.centerY(), t0 + 200L)
        val moveLeft = motionEvent(MotionEvent.ACTION_MOVE, space.bounds.centerX() - 200f, space.bounds.centerY(), t0 + 200L, t0 + 240L)
        val upSpace2 = motionEvent(MotionEvent.ACTION_UP, space.bounds.centerX() - 200f, space.bounds.centerY(), t0 + 200L, t0 + 260L)
        view.onTouchEvent(downSpace2)
        view.onTouchEvent(moveLeft)
        view.onTouchEvent(upSpace2)
        downSpace2.recycle()
        moveLeft.recycle()
        upSpace2.recycle()
        assertEquals(listOf(1, -1), listener.languageSwipes)
    }

    @Test
    fun settingsTabAndIconMappingsCoverJboardSections() {
        assertEquals(SettingsTab.TYPING, tabOfSection("Touch Accuracy"))
        assertEquals(SettingsTab.TYPING, tabOfSection("Text Replacement & Backup"))
        assertEquals(SettingsTab.LANGUAGES, tabOfSection("Vietnamese Telex"))
        assertNotNull(rowIconFor("Vietnamese Tone Style (Modern iOS)"))
        assertNotNull(rowIconFor("Dynamic Hit-Target Resizing"))
        assertNotNull(rowIconFor("Adaptive Touch Offset"))
        assertNotNull(rowIconFor("Instant Expand Shortcuts"))
        assertNotNull(rowIconFor("Export Shortcuts & Dictionary (JSON)"))
        assertNotNull(rowIconFor("Import Shortcuts & Dictionary (JSON)"))
    }

    private class RecordingActionListener : KeyboardActionListener {
        val texts = mutableListOf<String>()
        val cursorSteps = mutableListOf<Int>()
        val glideResults = mutableListOf<List<String>>()
        val languageSwipes = mutableListOf<Int>()
        var trie: Trie? = null

        override fun onKey(key: KeyDefinition) {}
        override fun onText(text: String, touchX: Float, touchY: Float) { texts += text }
        override fun onDelete() {}
        override fun onShiftToggle() {}
        override fun onModeChange(mode: KeyboardMode) {}
        override fun onLanguageSwitch() {}
        override fun onLanguageSwipe(direction: Int) { languageSwipes += direction }
        override fun onLanguageSelected(language: LanguageLayout) {}
        override fun onOneHandedModeChange(oneHandedMode: OneHandedMode) {}
        override fun onEmojiPickerRequested() {}
        override fun onCursorMoved(deltaSteps: Int) { cursorSteps += deltaSteps }
        override fun onGlideTypingCompleted(candidates: List<String>) { glideResults += candidates }
        override fun getDictionaryTrie(): Trie? = trie
    }
}
