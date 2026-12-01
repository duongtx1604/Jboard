package org.iosclone.keyboard.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Next-word prediction and keystroke savings on held-out everyday messages. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PredictionAccuracyTest {
    @Test fun predictsEverydayMessages() {
        val r = PredictionReport.measure(AutocorrectReport.engine())
        assertTrue("$r", r.nextRate >= 38.0)
        assertTrue("$r", r.ksr >= 48.0)
    }
}
