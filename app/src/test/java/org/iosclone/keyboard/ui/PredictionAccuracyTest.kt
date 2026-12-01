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
        assertTrue("$r", r.nextRate >= 47.0)
        assertTrue("$r", r.ksr >= 53.0)
    }

    @Test fun learnsTheUsersPhrases() {
        val e = AutocorrectReport.engine()
        e.resetPersonalForTest()
        val before = e.getSuggestions("", listOf("meet", "me", "at", "the")).centerCandidate
        repeat(4) {
            val s = listOf("meet", "me", "at", "the", "gym")
            for (i in s.indices) e.onWordCommitted(s[i], previousWords = s.subList(0, i))
        }
        val after = e.getSuggestions("", listOf("meet", "me", "at", "the"))
        assertTrue("before=$before after=${after.centerCandidate}", after.centerCandidate == "gym" && before != "gym")
        // …and finishing the word uses it too.
        assertTrue(e.getSuggestions("g", listOf("meet", "me", "at", "the")).let { listOf(it.centerCandidate, it.rightCandidate) }.contains("gym"))
    }
}
