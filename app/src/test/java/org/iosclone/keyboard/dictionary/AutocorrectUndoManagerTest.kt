package org.iosclone.keyboard.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutocorrectUndoManagerTest {

    @Test
    fun firstUndoSuppressesOnceWithoutPermanentIgnore() {
        var now = 1_000L
        val undoManager = AutocorrectUndoManager(clock = { now })

        undoManager.recordReplacement("teh", "the")
        val record = undoManager.shouldUndoOnDelete("I saw the ")

        assertNotNull(record)
        assertEquals("teh", record?.originalTyped)
        assertEquals("the", record?.autocorrectedTo)
        assertEquals(" ", record?.separator)
        assertEquals(1, undoManager.undoCountForTest("teh"))
        assertTrue(undoManager.isSuppressedOnce("teh"))
        assertTrue(undoManager.isSuppressedOnce("TEH"))
        assertFalse(undoManager.isIgnored("teh"))

        // Consuming suppress-once returns true once, then false
        assertTrue(undoManager.consumeSuppressedOnce("teh"))
        assertFalse(undoManager.isSuppressedOnce("teh"))
        assertFalse(undoManager.consumeSuppressedOnce("teh"))
    }

    @Test
    fun secondUndoPermanentlyIgnoresWord() {
        var now = 1_000L
        val undoManager = AutocorrectUndoManager(clock = { now })

        // 1st strike
        undoManager.recordReplacement("jboard", "board")
        assertNotNull(undoManager.shouldUndoOnDelete("using board "))
        assertEquals(1, undoManager.undoCountForTest("jboard"))
        assertTrue(undoManager.isSuppressedOnce("jboard"))
        assertFalse(undoManager.isIgnored("jboard"))

        // 2nd strike (case-insensitive)
        now += 1_000L
        undoManager.recordReplacement("Jboard", "Board")
        val secondRecord = undoManager.shouldUndoOnDelete("using Board ")
        assertNotNull(secondRecord)
        assertEquals("Jboard", secondRecord?.originalTyped)
        assertEquals(2, undoManager.undoCountForTest("jboard"))
        assertTrue(undoManager.isIgnored("jboard"))
        assertTrue(undoManager.isIgnored("Jboard"))
        assertFalse(undoManager.isSuppressedOnce("jboard"))
    }

    @Test
    fun punctuationSeparatorsMatchWithAndWithoutSeparator() {
        var now = 10_000L
        val undoManager = AutocorrectUndoManager(clock = { now })

        // Period separator
        undoManager.recordReplacement("teh", "the", separator = ".")
        // Non-matching trailing space should not trigger undo when separator is "."
        assertNull(undoManager.shouldUndoOnDelete("I saw the "))
        val periodRecord = undoManager.shouldUndoOnDelete("I saw the.")
        assertNotNull(periodRecord)
        assertEquals(".", periodRecord?.separator)
        assertEquals("teh", periodRecord?.originalTyped)

        // Comma separator
        now += 500L
        undoManager.recordReplacement("recieve", "receive", separator = ",")
        val commaRecord = undoManager.shouldUndoOnDelete("Please receive,")
        assertNotNull(commaRecord)
        assertEquals(",", commaRecord?.separator)
        assertEquals("recieve", commaRecord?.originalTyped)

        // Matching autocorrectedTo without trailing separator (e.g. separator already deleted)
        now += 500L
        undoManager.recordReplacement("seperate", "separate", separator = ".")
        val bareRecord = undoManager.shouldUndoOnDelete("Keep separate")
        assertNotNull(bareRecord)
        assertEquals(".", bareRecord?.separator)
        assertEquals("seperate", bareRecord?.originalTyped)
    }

    @Test
    fun undoWindowExtendsTo5000msAndExpiresAfterward() {
        var now = 5_000L
        val undoManager = AutocorrectUndoManager(clock = { now })

        // Valid at 4500ms (beyond old 3500ms window) and at exact 5000ms boundary
        undoManager.recordReplacement("teh", "the")
        now += 5_000L
        val atBoundary = undoManager.shouldUndoOnDelete("saw the ")
        assertNotNull(atBoundary)
        assertEquals("teh", atBoundary?.originalTyped)

        // Expired at 5001ms
        undoManager.recordReplacement("adn", "and")
        now += 5_001L
        assertNull(undoManager.shouldUndoOnDelete("cats and "))
        assertEquals(0, undoManager.undoCountForTest("adn"))
        assertFalse(undoManager.isSuppressedOnce("adn"))
        assertFalse(undoManager.isIgnored("adn"))
    }

    @Test
    fun clearSuppressedOnceAndClearIgnoredResetState() {
        val undoManager = AutocorrectUndoManager()

        undoManager.recordReplacement("teh", "the")
        assertNotNull(undoManager.shouldUndoOnDelete("the "))
        assertTrue(undoManager.isSuppressedOnce("teh"))

        undoManager.clearSuppressedOnce()
        assertFalse(undoManager.isSuppressedOnce("teh"))

        // 2nd strike permanently ignores
        undoManager.recordReplacement("teh", "the")
        assertNotNull(undoManager.shouldUndoOnDelete("the "))
        assertTrue(undoManager.isIgnored("teh"))

        // Clearing ignored resets strike count too
        undoManager.clearIgnored("teh")
        assertFalse(undoManager.isIgnored("teh"))
        assertEquals(0, undoManager.undoCountForTest("teh"))
    }
}
