package com.jboard.keyboard.view

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.jboard.keyboard.dictionary.AutocorrectResult
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.settings.ShareSetup
import com.jboard.keyboard.settings.TopBarSlot
import com.jboard.keyboard.settings.TopBarSlotCatalog
import com.jboard.keyboard.theme.ThemeColors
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class TopBarFourSlotsTest {

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val sp get() = ctx.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)

    @Before
    fun cleanPrefs() {
        sp.edit().clear().commit()
    }

    @Test
    fun catalogDefinesFourSlotsAndEighteenActionsWithVerifiedDrawables() {
        assertEquals(
            listOf(
                TopBarSlot.LEFT_OUTER,
                TopBarSlot.LEFT_INNER,
                TopBarSlot.RIGHT_INNER,
                TopBarSlot.RIGHT_OUTER
            ),
            TopBarSlotCatalog.SLOTS
        )
        assertEquals(listOf(0, 1, 2, 3), TopBarSlotCatalog.SLOTS.map { it.index })
        assertEquals(18, TopBarSlotCatalog.ACTIONS.size)

        val expectedDrawables = mapOf(
            "none" to null,
            "dictation" to "ic_dictation",
            "clipboard" to "ic_clipboard",
            "tools" to "ic_more_vert",
            "emoji" to "ic_emoji",
            "text_edit" to "ic_text_doc",
            "numpad" to "ic_number",
            "undo" to "ic_undo",
            "redo" to "ic_t_redo",
            "incognito" to "ic_t_incognito",
            "one_handed" to "ic_onehand_right",
            "floating" to "ic_float",
            "language" to "ic_globe",
            "settings" to "ic_settings",
            "hide" to "ic_t_down",
            "select_all" to "ic_t_select_all",
            "paste" to "ic_t_paste",
            "copy" to "ic_copy"
        )
        assertEquals(expectedDrawables.keys, TopBarSlotCatalog.ACTION_IDS)

        for (action in TopBarSlotCatalog.ACTIONS) {
            assertTrue("Label must be non-blank for ${action.id}", action.label.isNotBlank())
            assertTrue("Subtitle must be non-blank for ${action.id}", action.subtitle.isNotBlank())
            val expectedDrawable = expectedDrawables[action.id]
            assertEquals("Drawable name mismatch for ${action.id}", expectedDrawable, action.drawableName)
            if (action.id == "none") {
                assertNull(action.drawableName)
            } else {
                val resId = ctx.resources.getIdentifier(action.drawableName!!, "drawable", ctx.packageName)
                assertTrue("Drawable resource missing: ${action.drawableName} for ${action.id}", resId != 0)
                assertNotNull("Drawable failed to load: ${action.drawableName}", ContextCompat.getDrawable(ctx, resId))
            }
        }

        // normalizeAction validation
        assertEquals("dictation", TopBarSlotCatalog.normalizeAction("dictation"))
        assertEquals("text_edit", TopBarSlotCatalog.normalizeAction("  TEXT_EDIT "))
        assertEquals("none", TopBarSlotCatalog.normalizeAction(null))
        assertEquals("none", TopBarSlotCatalog.normalizeAction(""))
        assertEquals("none", TopBarSlotCatalog.normalizeAction("nonexistent_action"))
    }

    @Test
    fun assignSlotWithSwapDeduplicatesActionsAndAllowsMultipleNone() {
        val base = listOf("dictation", "none", "none", "clipboard")

        // Swapping an action already in another slot exchanges the two slots
        assertEquals(
            listOf("clipboard", "none", "none", "dictation"),
            TopBarSlotCatalog.assignSlotWithSwap(base, TopBarSlotCatalog.LEFT_OUTER, "clipboard")
        )

        // Moving an existing action into an empty slot clears its old slot
        assertEquals(
            listOf("dictation", "clipboard", "none", "none"),
            TopBarSlotCatalog.assignSlotWithSwap(base, TopBarSlotCatalog.LEFT_INNER, "clipboard")
        )

        // Assigning a new action replaces only the target slot
        assertEquals(
            listOf("dictation", "none", "emoji", "clipboard"),
            TopBarSlotCatalog.assignSlotWithSwap(base, TopBarSlotCatalog.RIGHT_INNER, "emoji")
        )

        // Assigning "none" allows multiple "none" slots without swapping
        assertEquals(
            listOf("none", "none", "none", "clipboard"),
            TopBarSlotCatalog.assignSlotWithSwap(base, TopBarSlotCatalog.LEFT_OUTER, "none")
        )

        // Unknown action normalizes to "none"
        assertEquals(
            listOf("dictation", "none", "none", "none"),
            TopBarSlotCatalog.assignSlotWithSwap(base, TopBarSlotCatalog.RIGHT_OUTER, "bogus")
        )

        // Out-of-bounds index leaves slots unchanged
        assertEquals(
            base,
            TopBarSlotCatalog.assignSlotWithSwap(base, 99, "emoji")
        )
    }

    @Test
    fun legacyMigrationAndBidirectionalPrefSync() {
        // 1) Clean install migrates to default [dictation, none, none, clipboard]
        val defaultPrefs = KeyboardPreferences(ctx)
        assertFalse(sp.getBoolean("top_bar_slots_v1", false))
        assertEquals(listOf("dictation", "none", "none", "clipboard"), defaultPrefs.topBarSlots)
        assertTrue("Migration must set top_bar_slots_v1", sp.getBoolean("top_bar_slots_v1", false))

        // 2) Legacy prefs with custom toggles migrate cleanly on first read
        sp.edit().clear()
            .putBoolean("show_mic_key", false)
            .putBoolean("tools_button_in_bar", true)
            .putBoolean("show_clipboard_button", false)
            .commit()
        val legacyPrefs = KeyboardPreferences(ctx)
        assertEquals(listOf("none", "none", "tools", "none"), legacyPrefs.topBarSlots)
        assertEquals("none", legacyPrefs.topBarSlotLeftOuter)
        assertEquals("none", legacyPrefs.topBarSlotLeftInner)
        assertEquals("tools", legacyPrefs.topBarSlotRightInner)
        assertEquals("none", legacyPrefs.topBarSlotRightOuter)
        assertTrue(sp.getBoolean("top_bar_slots_v1", false))

        // 3) Legacy setters stay in sync with their corresponding slots
        legacyPrefs.showMicKey = true
        assertEquals("dictation", legacyPrefs.topBarSlotLeftOuter)
        legacyPrefs.showClipboardButton = true
        assertEquals("clipboard", legacyPrefs.topBarSlotRightOuter)
        legacyPrefs.toolsButtonInBar = false
        assertEquals("none", legacyPrefs.topBarSlotRightInner)

        // 4) Slot mutations stay in sync with legacy booleans + swap deduplication works
        legacyPrefs.setTopBarSlotWithSwap(TopBarSlotCatalog.LEFT_OUTER, "clipboard")
        assertEquals(listOf("clipboard", "none", "none", "dictation"), legacyPrefs.topBarSlots)
        assertTrue(legacyPrefs.showMicKey)
        assertTrue(legacyPrefs.showClipboardButton)
        assertFalse(legacyPrefs.toolsButtonInBar)

        legacyPrefs.topBarSlotRightOuter = "emoji"
        assertFalse("Removing dictation from slots syncs showMicKey=false", legacyPrefs.showMicKey)
        legacyPrefs.topBarSlotRightInner = "tools"
        assertTrue("Adding tools to slots syncs toolsButtonInBar=true", legacyPrefs.toolsButtonInBar)
        legacyPrefs.topBarSlotLeftOuter = "undo"
        assertFalse("Removing clipboard from slots syncs showClipboardButton=false", legacyPrefs.showClipboardButton)
    }

    @Test
    fun suggestionStripFourSlotLayoutWidthsHitTestAndLongPress() {
        val d = ctx.resources.displayMetrics.density
        val strip = SuggestionStripView(ctx)
        val widthPx = (393f * d).toInt()
        val heightPx = (44f * d).toInt()
        strip.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY)
        )
        strip.layout(0, 0, widthPx, heightPx)

        // <= 2 active slots => 44dp button width
        strip.setTopBarSlots("dictation", "none", "none", "clipboard")
        assertEquals(44f * d, strip.cornerSlotRectForTest(0).width(), 0.5f)
        assertTrue(strip.cornerSlotRectForTest(1).isEmpty)
        assertTrue(strip.cornerSlotRectForTest(2).isEmpty)
        assertEquals(44f * d, strip.cornerSlotRectForTest(3).width(), 0.5f)

        // 3 active slots => 38dp button width
        strip.setTopBarSlots("dictation", "undo", "none", "clipboard")
        assertEquals(38f * d, strip.cornerSlotRectForTest(0).width(), 0.5f)
        assertEquals(38f * d, strip.cornerSlotRectForTest(1).width(), 0.5f)
        assertTrue(strip.cornerSlotRectForTest(2).isEmpty)
        assertEquals(38f * d, strip.cornerSlotRectForTest(3).width(), 0.5f)

        // 4 active slots => 36dp button width in order [leftOuter, leftInner] ... [rightInner, rightOuter]
        strip.setTopBarSlots("emoji", "undo", "language", "clipboard")
        val r0 = strip.cornerSlotRectForTest(0)
        val r1 = strip.cornerSlotRectForTest(1)
        val r2 = strip.cornerSlotRectForTest(2)
        val r3 = strip.cornerSlotRectForTest(3)
        assertEquals(36f * d, r0.width(), 0.5f)
        assertEquals(36f * d, r1.width(), 0.5f)
        assertEquals(36f * d, r2.width(), 0.5f)
        assertEquals(36f * d, r3.width(), 0.5f)
        assertTrue("leftOuter must be left of leftInner", r0.right <= r1.left + 0.5f)
        assertTrue("rightInner must be left of rightOuter", r2.right <= r3.left + 0.5f)

        // Center 3 suggestion slots keep generous width between leftInner and rightInner
        strip.setSuggestions(
            AutocorrectResult(
                rawTypedWord = "hel",
                leftCandidate = "hel",
                centerCandidate = "hello",
                rightCandidate = "help",
                isAutocorrectCandidate = true,
                isExactMatch = false
            )
        )
        val sug0 = strip.slotRectForTest(0)
        val sug1 = strip.slotRectForTest(1)
        val sug2 = strip.slotRectForTest(2)
        assertEquals(r1.right, sug0.left, 0.5f)
        assertEquals(r2.left, sug2.right, 0.5f)
        assertTrue("Each suggestion slot should remain >= 75dp on 393dp screen", sug1.width() >= 75f * d)

        // Hit-test all 4 slots with onSlotTapped
        val tapped = mutableListOf<String>()
        strip.onSlotTapped = { tapped.add(it) }
        fun tap(rect: RectF) {
            val now = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, rect.centerX(), rect.centerY(), 0)
            val up = MotionEvent.obtain(now, now + 25, MotionEvent.ACTION_UP, rect.centerX(), rect.centerY(), 0)
            strip.onTouchEvent(down)
            strip.onTouchEvent(up)
            down.recycle()
            up.recycle()
        }
        tap(r0); tap(r1); tap(r2); tap(r3)
        assertEquals(listOf("emoji", "undo", "language", "clipboard"), tapped)

        // Edge guard: a thumb aiming at the q…p row that lands in the bottom band of a corner button
        // (S20 benchmark: Clipboard opened and swallowed 29 taps) is not a tap on that button.
        val guardTaps = mutableListOf<String>()
        strip.onSlotTapped = { guardTaps.add(it) }
        fun tapAt(x: Float, y: Float) {
            val now = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
            val up = MotionEvent.obtain(now, now + 25, MotionEvent.ACTION_UP, x, y, 0)
            strip.onTouchEvent(down); strip.onTouchEvent(up); down.recycle(); up.recycle()
        }
        tapAt(r3.centerX(), r3.bottom - 2f * d)
        assertTrue("bottom-edge slip must not open the corner action: $guardTaps", guardTaps.isEmpty())
        tapAt(r3.centerX(), r3.top + r3.height() * 0.5f)
        assertEquals(listOf("clipboard"), guardTaps)
        strip.onSlotTapped = { tapped.add(it) }

        // Long-press (420ms) invokes onSlotLongPressed and suppresses onSlotTapped on release
        var longPressedAction: String? = null
        var longPressedRect: RectF? = null
        strip.onSlotLongPressed = { action, rect ->
            longPressedAction = action
            longPressedRect = rect
        }
        val t0 = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, r2.centerX(), r2.centerY(), 0)
        strip.onTouchEvent(down)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(450, TimeUnit.MILLISECONDS)
        val up = MotionEvent.obtain(t0, t0 + 450, MotionEvent.ACTION_UP, r2.centerX(), r2.centerY(), 0)
        strip.onTouchEvent(up)
        down.recycle()
        up.recycle()
        assertEquals("language", longPressedAction)
        assertNotNull(longPressedRect)
        assertEquals(r2.left, longPressedRect!!.left, 0.5f)
        assertEquals("Long-press must not trigger tap on release", 4, tapped.size)

        // Legacy fallback when onSlotTapped is null
        strip.onSlotTapped = null
        strip.onSlotLongPressed = null
        var micCalls = 0
        var toolsCalls = 0
        var clipCalls = 0
        strip.onMicRequested = { micCalls++ }
        strip.onToolsRequested = { toolsCalls++ }
        strip.onClipboardRequested = { clipCalls++ }
        strip.showMicButton = true
        strip.showToolsButton = true
        strip.showClipboardButton = true
        strip.setTopBarSlots("dictation", "none", "tools", "clipboard")
        assertTrue(strip.showMicButton)
        assertTrue(strip.showToolsButton)
        assertTrue(strip.showClipboardButton)
        tap(strip.cornerSlotRectForTest(0))
        tap(strip.cornerSlotRectForTest(2))
        tap(strip.cornerSlotRectForTest(3))
        assertEquals(1, micCalls)
        assertEquals(1, toolsCalls)
        assertEquals(1, clipCalls)
    }

    @Test
    fun suggestionStripActiveTintAndIncognitoDedup() {
        val d = ctx.resources.displayMetrics.density
        val strip = SuggestionStripView(ctx)
        val theme = ThemeColors.Light
        strip.applyTheme(theme)
        val widthPx = (393f * d).toInt()
        val heightPx = (44f * d).toInt()
        strip.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY)
        )
        strip.layout(0, 0, widthPx, heightPx)

        // 1) Non-interactive incognitoRect appears when incognito=true and no slot has "incognito"
        strip.setTopBarSlots("dictation", "none", "none", "clipboard")
        strip.incognito = true
        assertFalse(
            "Non-interactive incognito indicator should show when incognito is not in any slot",
            strip.incognitoRectForTest().isEmpty
        )

        // 2) Assigning "incognito" to a corner slot suppresses the duplicate non-interactive indicator
        strip.setTopBarSlots("dictation", "incognito", "floating", "clipboard")
        assertTrue(
            "Non-interactive incognito indicator must be suppressed when incognito slot is assigned",
            strip.incognitoRectForTest().isEmpty
        )

        // 3) Active tint highlighting: micActive highlights dictation, activeSlotActions highlights active actions
        assertEquals(theme.textSecondary, strip.cornerSlotTintForTest(0))
        assertEquals(theme.textSecondary, strip.cornerSlotTintForTest(1))
        assertEquals(theme.textSecondary, strip.cornerSlotTintForTest(2))
        assertEquals(theme.textSecondary, strip.cornerSlotTintForTest(3))

        strip.micActive = true
        strip.setActiveSlotActions(setOf("incognito", "floating"))
        assertTrue(strip.isCornerSlotHighlightedForTest(0))
        assertTrue(strip.isCornerSlotHighlightedForTest(1))
        assertTrue(strip.isCornerSlotHighlightedForTest(2))
        assertFalse(strip.isCornerSlotHighlightedForTest(3))
        assertEquals(theme.accentBlue, strip.cornerSlotTintForTest(0))
        assertEquals(theme.accentBlue, strip.cornerSlotTintForTest(1))
        assertEquals(theme.accentBlue, strip.cornerSlotTintForTest(2))
        assertEquals(theme.textSecondary, strip.cornerSlotTintForTest(3))

        // Draw onto a real bitmap canvas to ensure all 4 corner icons render cleanly without error
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        strip.draw(Canvas(bmp))
        bmp.recycle()

        strip.micActive = false
        strip.setActiveSlotActions(emptySet())
        assertEquals(theme.textSecondary, strip.cornerSlotTintForTest(0))
        assertEquals(theme.textSecondary, strip.cornerSlotTintForTest(1))
        assertEquals(theme.textSecondary, strip.cornerSlotTintForTest(2))
    }

    @Test
    fun shareSetupRoundTripsFourSlotsAndTopCornerRadiusDp() {
        val src = KeyboardPreferences(ctx).apply {
            topBarSlots = listOf("emoji", "undo", "language", "incognito")
            topCornerRadiusDp = 16
        }
        assertEquals(listOf("emoji", "undo", "language", "incognito"), src.topBarSlots)
        assertEquals(16, src.topCornerRadiusDp)

        val link = ShareSetup.exportLink(ctx)
        val code = ShareSetup.findCode(link)!!
        val setup = ShareSetup.parse(code)!!

        // Simulate fresh device with cleared preferences
        sp.edit().clear().commit()
        ShareSetup.apply(ctx, setup)

        val dst = KeyboardPreferences(ctx)
        assertEquals(listOf("emoji", "undo", "language", "incognito"), dst.topBarSlots)
        assertEquals("emoji", dst.topBarSlotLeftOuter)
        assertEquals("undo", dst.topBarSlotLeftInner)
        assertEquals("language", dst.topBarSlotRightInner)
        assertEquals("incognito", dst.topBarSlotRightOuter)
        assertEquals(16, dst.topCornerRadiusDp)

        // Hostile setup with unknown slot action normalizes safely to "none"
        val hostile = JSONObject().put("v", 1).put(
            "p",
            JSONObject()
                .put("top_bar_slot_left_outer", "evil_unknown_action")
                .put("top_bar_slot_left_inner", "copy")
                .put("top_bar_slot_right_inner", "paste")
                .put("top_bar_slot_right_outer", "select_all")
                .put("top_corner_radius_dp", 8)
        )
        val parsedHostile = ShareSetup.parse(ShareSetup.encode(hostile.toString()))!!
        sp.edit().clear().commit()
        ShareSetup.apply(ctx, parsedHostile)

        val dst2 = KeyboardPreferences(ctx)
        assertEquals(listOf("none", "copy", "paste", "select_all"), dst2.topBarSlots)
        assertEquals(8, dst2.topCornerRadiusDp)
    }
}
