package com.jboard.keyboard.layout

import android.content.Context
import android.view.MotionEvent
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.jboard.keyboard.service.FloatHandleView
import com.jboard.keyboard.settings.KeyboardPreferences
import com.jboard.keyboard.theme.ThemeColors
import com.jboard.keyboard.view.JboardContextMenu
import com.jboard.keyboard.view.JboardKeyboardView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LandscapeAndErgonomicsTest {

    @Test
    fun separatePortraitLandscapeAndErgonomicsPreferencesRoundTripAndClamp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = KeyboardPreferences(ctx)

        prefs.landscapeWidthPercent = 82
        assertEquals(82, prefs.landscapeWidthPercent)
        prefs.landscapeWidthPercent = 0
        assertEquals(0, prefs.landscapeWidthPercent)

        prefs.landscapeHorizontalBias = -60
        assertEquals(-60, prefs.landscapeHorizontalBias)
        prefs.landscapeHorizontalBias = -120
        assertEquals(-101, prefs.landscapeHorizontalBias)

        prefs.landscapeBottomSpacingDp = 16
        assertEquals(16, prefs.landscapeBottomSpacingDp)
        prefs.landscapeBottomSpacingDp = -5
        assertEquals(-1, prefs.landscapeBottomSpacingDp)

        prefs.landscapeTopSpacingDp = 8
        assertEquals(8, prefs.landscapeTopSpacingDp)
        prefs.landscapeTopSpacingDp = -2
        assertEquals(-1, prefs.landscapeTopSpacingDp)

        prefs.landscapeFloatingWidthPercent = 58
        assertEquals(58, prefs.landscapeFloatingWidthPercent)
        prefs.landscapeFloatingX = 0.25f
        assertEquals(0.25f, prefs.landscapeFloatingX, 0.001f)
        prefs.landscapeFloatingBottomDp = 40
        assertEquals(40, prefs.landscapeFloatingBottomDp)

        prefs.floatingAlphaPercent = 75
        assertEquals(75, prefs.floatingAlphaPercent)
        prefs.floatingAlphaPercent = 10
        assertEquals(55, prefs.floatingAlphaPercent)

        prefs.splitGapPercent = 32
        assertEquals(32, prefs.splitGapPercent)
        prefs.splitInLandscape = false
        assertFalse(prefs.splitInLandscape)
        prefs.splitInLandscape = true
        assertTrue(prefs.splitInLandscape)

        prefs.oneHandedWidthPercent = 76
        assertEquals(76, prefs.oneHandedWidthPercent)
    }

    @Test
    fun splitLayoutRespectsCustomSplitGapFractionOnLandscapeWidth() {
        val density = 2.8125f
        val viewW = 2400f
        val viewH = 560f

        val narrowGapLayout = KeyboardLayoutFactory.createLayout(
            language = LanguageLayout.QWERTY,
            mode = KeyboardMode.LOWERCASE,
            split = true
        ).apply {
            split = true
            splitGapFraction = 0.14f
            measure(viewW, viewH, density)
        }
        val wideGapLayout = KeyboardLayoutFactory.createLayout(
            language = LanguageLayout.QWERTY,
            mode = KeyboardMode.LOWERCASE,
            split = true
        ).apply {
            split = true
            splitGapFraction = 0.36f
            measure(viewW, viewH, density)
        }

        val narrowRow0 = narrowGapLayout.rows.first()
        val wideRow0 = wideGapLayout.rows.first()
        val narrowGapPx = narrowRow0[5].bounds.left - narrowRow0[4].bounds.right
        val wideGapPx = wideRow0[5].bounds.left - wideRow0[4].bounds.right

        assertTrue("Split keyboard must create a clear center thumb gap", narrowGapPx > 60f)
        assertTrue("Larger splitGapFraction must widen the center thumb gap", wideGapPx > narrowGapPx + 100f)
    }

    @Test
    fun oneHandedLayoutRespectsCustomWidthAndProvidesExpandPlusSwapButtons() {
        val density = 2.8125f
        val viewW = 1080f
        val viewH = 720f

        val leftLayout = KeyboardLayoutFactory.createLayout(
            language = LanguageLayout.QWERTY,
            mode = KeyboardMode.LOWERCASE,
            oneHandedMode = OneHandedMode.LEFT_DOCKED
        ).apply {
            oneHandedWidthFraction = 0.76f
            measure(viewW, viewH, density)
        }
        assertFalse(leftLayout.oneHandedSideButtonBounds.isEmpty)
        assertFalse(leftLayout.oneHandedSwapButtonBounds.isEmpty)
        assertTrue(
            "Expand button sits in top half, Swap button in bottom half",
            leftLayout.oneHandedSideButtonBounds.bottom <= leftLayout.oneHandedSwapButtonBounds.top + 1f
        )
        assertTrue(
            "Left-docked keys occupy ~76% width leaving side strip on the right",
            leftLayout.keyArea.width() < viewW * 0.80f && leftLayout.oneHandedSideButtonBounds.left >= leftLayout.keyArea.right - 1f
        )

        val rightLayout = KeyboardLayoutFactory.createLayout(
            language = LanguageLayout.QWERTY,
            mode = KeyboardMode.LOWERCASE,
            oneHandedMode = OneHandedMode.RIGHT_DOCKED
        ).apply {
            oneHandedWidthFraction = 0.88f
            measure(viewW, viewH, density)
        }
        assertFalse(rightLayout.oneHandedSideButtonBounds.isEmpty)
        assertFalse(rightLayout.oneHandedSwapButtonBounds.isEmpty)
        assertTrue(
            "Right-docked side strip sits on the left of keyArea",
            rightLayout.oneHandedSideButtonBounds.right <= rightLayout.keyArea.left + 1f
        )
        assertTrue(
            "88% one-handed width must be wider than 76%",
            rightLayout.keyArea.width() > leftLayout.keyArea.width() + 50f
        )
    }

    @Test
    fun contextMenuRendersInterleavedEntriesInExactInsertionOrder() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val menu = JboardContextMenu(ctx, ThemeColors.Light)
            .item("First Action") {}
            .chipRow(listOf("," to {}, "?" to {}))
            .iconItem("ic_kb_left", false, "Left") {}
            .iconItem("ic_kb_full", true, "Full") {}
            .iconItem("ic_kb_right", false, "Right") {}
            .item("Last Action") {}

        val content = menu.buildContent()
        var firstIdx = -1
        var chipRowIdx = -1
        var iconRowIdx = -1
        var lastIdx = -1

        for (i in 0 until content.childCount) {
            val child = content.getChildAt(i)
            when (child) {
                is TextView -> {
                    when (child.text.toString()) {
                        "First Action" -> firstIdx = i
                        "Last Action" -> lastIdx = i
                    }
                }
                is LinearLayout -> {
                    val hasChip = (0 until child.childCount).any { j ->
                        (child.getChildAt(j) as? TextView)?.text?.toString() == ","
                    }
                    val hasIcon = (0 until child.childCount).any { j ->
                        (child.getChildAt(j) as? ImageView)?.contentDescription?.toString() == "Left"
                    }
                    if (hasChip) chipRowIdx = i
                    if (hasIcon) iconRowIdx = i
                }
            }
        }

        assertTrue("First text item must exist (idx=$firstIdx)", firstIdx >= 0)
        assertTrue("Chip row must exist (idx=$chipRowIdx)", chipRowIdx >= 0)
        assertTrue("Icon row must exist (idx=$iconRowIdx)", iconRowIdx >= 0)
        assertTrue("Last text item must exist (idx=$lastIdx)", lastIdx >= 0)
        assertTrue(
            "Expected strict insertion order TextItem ($firstIdx) < ChipRow ($chipRowIdx) < IconRow ($iconRowIdx) < TextItem ($lastIdx)",
            firstIdx < chipRowIdx && chipRowIdx < iconRowIdx && iconRowIdx < lastIdx
        )
    }

    @Test
    fun oneHandedBottomBarAlignsUnderRightDockedKeysAndAvoidsDoubleShrink() {
        val density = 3f
        val viewW = 1080f
        val viewH = 780f

        val rightLayout = KeyboardLayoutFactory.createLayout(
            language = LanguageLayout.QWERTY,
            mode = KeyboardMode.LOWERCASE,
            oneHandedMode = OneHandedMode.RIGHT_DOCKED
        ).apply {
            oneHandedWidthFraction = 0.80f
            widthFraction = 0.75f
            barHeightDp = 46f
            barLeftKey = KeyType.GLOBE
            barShowsMic = true
            measure(viewW, viewH, density)
        }

        // Bottom bar globe/emoji must align under the right-docked key area, not under the left strip.
        assertFalse("Globe button must be measured", rightLayout.globeButtonBounds.isEmpty)
        assertFalse("Mic button must be measured", rightLayout.dictationButtonBounds.isEmpty)
        assertTrue(
            "Globe button (${rightLayout.globeButtonBounds.centerX()}) must sit inside right-docked keyArea [${rightLayout.keyArea.left}, ${rightLayout.keyArea.right}]",
            rightLayout.globeButtonBounds.centerX() > rightLayout.keyArea.left &&
                rightLayout.globeButtonBounds.left >= rightLayout.keyArea.left - 1f
        )
        assertTrue(
            "Mic button (${rightLayout.dictationButtonBounds.right}) must sit inside right-docked keyArea right (${rightLayout.keyArea.right})",
            rightLayout.dictationButtonBounds.right <= rightLayout.keyArea.right + 1f
        )

        // Must NOT double-shrink (0.75 * 0.80 = 0.60); width stays ~0.80 * viewW.
        assertEquals(viewW * 0.80f, rightLayout.keyArea.width(), 2f)
        assertEquals(viewW * 0.20f, rightLayout.oneHandedSideButtonBounds.width(), 2f)
    }

    @Test
    fun weightedGridRespectsWidthFractionWhenSplitAndWideTabletSplitGapShiftsHalves() {
        val density = 3f
        val viewW = 1080f
        val viewH = 720f

        val numpad = KeyboardLayoutFactory.createLayout(
            language = LanguageLayout.QWERTY,
            mode = KeyboardMode.NUMPAD,
            split = true
        ).apply {
            split = true
            widthFraction = 0.70f
            measure(viewW, viewH, density)
        }
        assertEquals(
            "Weighted grid (NUMPAD) must respect custom widthFraction even when split is enabled",
            viewW * 0.70f,
            numpad.keyArea.width(),
            2f
        )

        // Wide tablet (usable > 720dp): splitGapFraction must visibly shift the halves across slider range.
        val tabletW = 1280f * density
        val tabletH = 300f * density
        val smallGap = KeyboardLayoutFactory.createLayout(
            language = LanguageLayout.QWERTY,
            mode = KeyboardMode.LOWERCASE,
            split = true
        ).apply {
            split = true
            splitGapFraction = 0.14f
            measure(tabletW, tabletH, density)
        }
        val largeGap = KeyboardLayoutFactory.createLayout(
            language = LanguageLayout.QWERTY,
            mode = KeyboardMode.LOWERCASE,
            split = true
        ).apply {
            split = true
            splitGapFraction = 0.36f
            measure(tabletW, tabletH, density)
        }
        val smallGapPx = smallGap.rows.first()[5].bounds.left - smallGap.rows.first()[4].bounds.right
        val largeGapPx = largeGap.rows.first()[5].bounds.left - largeGap.rows.first()[4].bounds.right
        assertTrue(
            "Wide tablet split gap must grow visibly from 0.14 ($smallGapPx) to 0.36 ($largeGapPx)",
            largeGapPx > smallGapPx + 200f * density
        )
        assertTrue(
            "Left half must shift outward (left) as splitGapFraction increases",
            largeGap.rows.first()[0].bounds.left < smallGap.rows.first()[0].bounds.left - 50f * density
        )
        assertTrue(
            "Right half must shift outward (right) as splitGapFraction increases",
            largeGap.rows.first().last().bounds.right > smallGap.rows.first().last().bounds.right + 50f * density
        )
    }

    @Test
    fun floatHandleInitializesDockRectInOnSizeChangedAndDocksWithoutDraw() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val d = ctx.resources.displayMetrics.density
        val handle = FloatHandleView(ctx)
        var docked = false
        handle.onDockRequested = { docked = true }

        // Size via layout() only — do NOT call onDraw().
        handle.layout(0, 0, (300 * d).roundToInt(), (28 * d).roundToInt())

        val dockRect = handle.dockRectForTest()
        assertFalse("dockRect must be initialized in onSizeChanged without requiring onDraw", dockRect.isEmpty)
        assertTrue("dockRect touch target must be widened (>= 48dp)", dockRect.width() >= 48f * d - 0.5f)

        val down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, dockRect.centerX(), dockRect.centerY(), 0)
        val up = MotionEvent.obtain(0L, 20L, MotionEvent.ACTION_UP, dockRect.centerX(), dockRect.centerY(), 0)
        try {
            handle.onTouchEvent(down)
            handle.onTouchEvent(up)
        } finally {
            down.recycle()
            up.recycle()
        }
        assertTrue("Tapping inside dockRect before first draw must invoke onDockRequested", docked)
    }

    @Test
    fun keyboardViewHonorsPreviewLandscapeHeightAndBottomSpacing() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val d = ctx.resources.displayMetrics.density
        val prefs = KeyboardPreferences(ctx)
        prefs.showNumberRow = false
        prefs.keyboardHeightFactor = 1.0f
        prefs.bottomSpacingDp = 4
        prefs.landscapeHeightFactor = 1.25f
        prefs.landscapeBottomSpacingDp = 8

        val view = JboardKeyboardView(ctx).apply {
            preferences = prefs
            previewMode = true
            layout = KeyboardLayoutFactory.createLayout(LanguageLayout.QWERTY, KeyboardMode.LOWERCASE)
        }

        view.previewLandscape = false
        val portraitBaseH = view.computeFixedKeyboardHeightPx()

        // Changing portrait bottom spacing changes portrait preview height.
        prefs.bottomSpacingDp = 24
        val portraitTallSpacingH = view.computeFixedKeyboardHeightPx()
        assertTrue(
            "Portrait preview must honor portrait bottomSpacingDp (+20dp)",
            abs((portraitTallSpacingH - portraitBaseH) - (20f * d).roundToInt()) <= 1
        )

        // Switching to previewLandscape uses landscape preferences, ignoring portrait bottomSpacingDp.
        view.previewLandscape = true
        val landBaseH = view.computeFixedKeyboardHeightPx()

        prefs.bottomSpacingDp = 0
        assertEquals(
            "Landscape preview must ignore portrait bottomSpacingDp changes",
            landBaseH,
            view.computeFixedKeyboardHeightPx()
        )

        prefs.landscapeBottomSpacingDp = 28
        val landTallSpacingH = view.computeFixedKeyboardHeightPx()
        assertTrue(
            "Landscape preview must honor landscapeBottomSpacingDp (+20dp)",
            abs((landTallSpacingH - landBaseH) - (20f * d).roundToInt()) <= 1
        )

        prefs.landscapeHeightFactor = 0.80f
        val landShortHeightH = view.computeFixedKeyboardHeightPx()
        assertTrue(
            "Landscape preview must honor landscapeHeightFactor (0.80 < 1.25)",
            landShortHeightH < landTallSpacingH - (20f * d).roundToInt()
        )
    }
}
