package com.jboard.keyboard.layout

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.jboard.keyboard.settings.KeyboardPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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
}
