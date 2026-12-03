package org.iosclone.keyboard.ui

import org.iosclone.keyboard.service.MoveTidy
import org.junit.Assert.assertEquals
import org.junit.Test

/** Drag Selected Text: the spaces around moved words (1.6.0 cloud-phone finding). */
class MoveTidyTest {
    private fun tidy(text: String, at: Int, len: Int, from: Int) = MoveTidy.applied(text, MoveTidy.edits(text, at, len, from))

    @Test fun wordMovedToTheEnd() {
        // "Hi there friend": "there" dragged after "friend" (what the cloud phone showed).
        assertEquals("Hi friend there", tidy("Hi  friendthere", 10, 5, 3))
    }

    @Test fun wordMovedToTheStart() {
        // "Hi there friend": "friend" dragged before "Hi".
        assertEquals("friend Hi there", tidy("friendHi there ", 0, 6, 9))
    }

    @Test fun wordMovedLeftInTheMiddle() {
        // "one two three": "three" dragged between "one" and "two".
        assertEquals("one three two", tidy("one threetwo ", 4, 5, 8))
    }

    @Test fun beforePunctuation() {
        // "Hi there friend.": "friend" dragged to the start leaves "there ." → "there."
        assertEquals("friend Hi there.", tidy("friendHi there .", 0, 6, 9))
    }

    @Test fun alreadyTidyOrNotWords_noChange() {
        assertEquals(emptyList<MoveTidy.Edit>(), MoveTidy.edits("Hi friend there", 10, 5, 3))
        assertEquals(emptyList<MoveTidy.Edit>(), MoveTidy.edits("ab  cd", 2, 1, 0))
    }
}
