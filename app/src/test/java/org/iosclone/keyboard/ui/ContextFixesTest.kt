package org.iosclone.keyboard.ui

import org.iosclone.keyboard.dictionary.ContextFixes
import org.junit.Assert.assertEquals
import org.junit.Test

class ContextFixesTest {
    private fun apply(s: String): String = ContextFixes.fix(s)?.let { (n, r) -> s.dropLast(n) + r } ?: s

    @Test fun fixesSlips() {
        assertEquals("You're welcome ", apply("Your welcome "))
        assertEquals("I could have ", apply("I could of "))
        assertEquals("they're going ", apply("their going "))
        assertEquals("that's too much!", apply("that's to much!"))
        assertEquals("a lot ", apply("alot "))
        assertEquals("better than ", apply("better then "))
    }

    @Test fun leavesCorrectTextAlone() {
        for (s in listOf("Your phone ", "I went to many ", "looking forward to much ", "there is ", "their house ",
                "and then ", "what then ", "your own ", "of course ", "see you then "))
            assertEquals(s, apply(s))
    }
}
