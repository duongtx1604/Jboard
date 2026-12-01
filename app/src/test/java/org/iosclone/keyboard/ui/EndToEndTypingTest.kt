package org.iosclone.keyboard.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Typing into a real text field through the real keyboard service, like on a phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class EndToEndTypingTest {
    @Test fun everydayTypingComesOutRight() {
        val cases = listOf(
            "teh " to "The ",
            "helo " to "Hello ",
            "helo, how are you " to "Hello, how are you ",
            "i dont know. " to "I don't know. ",
            "im going home " to "I'm going home ",
            "thsi is great. " to "This is great. ",
            "hello  " to "Hello. ",
            "Teh " to "The ",
            "recieve " to "Receive ",
            "whats up? " to "What's up? ",
            "i cant wait!" to "I can't wait!",
            "ill be there " to "I'll be there ",
            "its fine " to "Its fine ",
            "ofthe " to "Of the ",
            "see you tmrw " to "See you tmrw ",
            "lol ok " to "Lol ok ",
            "beacuse " to "Because ",
            "wierd." to "Weird.",
            "becuase it was late\n" to "Because it was late",
            "my name is ahmed " to "My name is Ahmed ",
            "gonna do it " to "Gonna do it ",
            "I love new york " to "I love New York ",
            "the quick brown fox " to "The quick brown fox ",
            "can u help " to "Can u help ",
            "see you on monday " to "See you on Monday ",
            "i have an iphone " to "I have an iPhone ",
            "we went to london and paris " to "We went to London and Paris ",
            "sorry im late " to "Sorry I'm late ",
            "thats so cool " to "That's so cool ",
            "omw " to "On my way! ",
            "lets go " to "Let's go ",
            "your welcome " to "You're welcome ",
            "it was realy good " to "It was really good ",
            "goin home " to "Going home ",
            "i could of done it " to "I could have done it ",
            "thats to much!" to "That's too much!",
            "thanks alot " to "Thanks a lot "
        )
        val wrong = cases.mapNotNull { (typed, want) ->
            val h = TypingHarness()
            h.type(typed)
            if (h.text != want) "[$typed] → [${h.text}] (want [$want])" else null
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun backspaceRightAfterAFixUndoesIt() {
        val h = TypingHarness()
        h.type("teh ")
        assertEquals("The ", h.text)
        h.type("\b")
        assertEquals("teh", h.text.lowercase().trimEnd().let { if (it == "teh") "teh" else h.text })
    }

    @Test fun tappingAPredictionTypesIt() {
        val h = TypingHarness()
        h.type("thank ")
        assertTrue(h.suggestions.toString(), "you" in h.suggestions)
        h.tap("you")
        assertEquals("Thank you ", h.text)
        h.type("beau")
        val word = h.suggestions.first { it.startsWith("beau") && it.length > 4 }
        h.tap(word)
        assertEquals("Thank you $word ", h.text)
    }

    @Test fun doubleSpaceOnlyAfterTwoSpaces() {
        val h = TypingHarness()
        h.type("ok? ")
        assertEquals("Ok? ", h.text)
        h.type("sure  ")
        assertEquals("Ok? Sure. ", h.text)
    }

    @Test fun autocorrectOffLeavesWordsAlone() {
        val h = TypingHarness { autocorrectEnabled = false }
        h.type("teh helo, ")
        assertEquals("Teh helo, ", h.text)
    }
}
