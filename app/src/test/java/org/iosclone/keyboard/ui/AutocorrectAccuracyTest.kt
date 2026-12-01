package org.iosclone.keyboard.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Random

/** Autocorrect on 600 synthetic typos (TypoBenchmark): fixes, wrong fixes, and words it must leave alone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AutocorrectAccuracyTest {
    @Test fun accuracy() {
        val e = AutocorrectReport.engine()
        val set = AutocorrectReport.typos(21, 600)
        val s = AutocorrectReport.score(e, set, touches = true)
        assertTrue("fixed $s", s.fixed >= s.n * 0.92)
        assertTrue("right word in the bar $s", s.inBar >= s.n * 0.95)
        assertTrue("wrong fixes $s", s.wrong <= s.n * 0.04)
        val noTouch = AutocorrectReport.score(e, set, touches = false)
        assertTrue("letters only $noTouch", noTouch.fixed >= noTouch.n * 0.88)
        val split = AutocorrectReport.score(e, AutocorrectReport.splitTypos(5, 150), touches = true)
        assertTrue("missed spaces $split", split.fixed >= split.n * 0.8)
    }

    @Test fun leavesRealAndSlangWordsAlone() {
        val e = AutocorrectReport.engine()
        val real = TypoBenchmark.sampleWords(Random(3), 800, 2)
        val changed = real.filter { w -> e.getSuggestions(w).let { it.isAutocorrectCandidate && !it.centerCandidate.equals(w, true) } }
        assertTrue("changed real words: $changed", changed.isEmpty())
        // "omw" is a default text replacement, so it does expand.
        val slang = (TypoBenchmark.validUnknown - "omw").filter { w -> e.getSuggestions(w).let { it.isAutocorrectCandidate && !it.centerCandidate.equals(w, true) } }
        assertTrue("changed slang/brands: $slang", slang.isEmpty())
    }

    @Test fun splitsRunTogetherWords() {
        val e = AutocorrectReport.engine()
        for ((typed, want) in listOf("ofthe" to "of the", "inthe" to "in the", "iam" to "I am", "thankyou" to "thank you", "seeyou" to "see you"))
            e.getSuggestions(typed).let { assertTrue("$typed → ${it.centerCandidate}", it.isAutocorrectCandidate && it.centerCandidate == want) }
    }
}
