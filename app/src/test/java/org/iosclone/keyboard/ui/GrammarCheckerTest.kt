package org.iosclone.keyboard.ui

import org.iosclone.keyboard.writingtools.GrammarChecker
import org.iosclone.keyboard.writingtools.WritingToolsEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Offline Proofread on two sets of everyday mistakes and on text it must not touch. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GrammarCheckerTest {
    private val proof by lazy { WritingToolsEngine(AutocorrectReport.engine().proofreadSpeller()) }

    @Test fun fixesEverydayMistakes() {
        GrammarCases.file = "grammar_cases.tsv"
        val s = GrammarCases.score { proof.proofread(it).correctedText }
        assertTrue("$s ${s.misses}", s.fixed == s.nErr && s.broken == 0)
    }

    @Test fun generalisesToUnseenSentences() {
        GrammarCases.file = "grammar_holdout.tsv"
        val s = GrammarCases.score { proof.proofread(it).correctedText }
        assertTrue("$s ${s.misses}", s.fixed >= 27 && s.broken == 0)
    }

    @Test fun aOrAnByPronunciation() {
        val g = GrammarChecker()
        for (w in listOf("apple", "hour", "honest", "FBI", "MRI", "umbrella", "uninstall", "unimportant", "egg"))
            assertTrue(w, g.startsWithVowelSound(w))
        for (w in listOf("university", "user", "one", "European", "UFO", "NASA", "car", "unicorn", "usual"))
            assertFalse(w, g.startsWithVowelSound(w))
    }

    @Test fun explainsWhatChanged() {
        val r = proof.proofread("i dont think its ready")
        assertEquals("I don't think it's ready.", r.correctedText)
        assertTrue(r.changes.toString(), r.changes.any { "apostrophe" in it } && r.changes.any { "its" in it })
    }
}
