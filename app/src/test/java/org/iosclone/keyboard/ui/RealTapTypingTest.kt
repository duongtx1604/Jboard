package org.iosclone.keyboard.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Typing only by tapping keys on the keyboard view (real touch events, 123 for
 * punctuation), the way the tester's checklist was typed on a phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
class RealTapTypingTest {
    private val cases = listOf(
        "teh " to "The ",
        "helo, how are you " to "Hello, how are you ",
        "i dont know. " to "I don't know. ",
        "im going home " to "I'm going home ",
        "your welcome " to "You're welcome ",
        "could of " to "Could of ".let { "Could have " },
        "alot " to "A lot ",
        "i love my iphone " to "I love my iPhone ",
        "hello  " to "Hello. ",
        "whats up? " to "What's up? ",
        "i cant wait!" to "I can't wait!",
        "see you in new york " to "See you in New York ",
        "thsi is great. it works " to "This is great. It works "
    )

    @Test fun checklistPhrasesTypedByTapping() {
        val wrong = cases.mapNotNull { (typed, want) ->
            val h = TypingHarness()
            h.tapType(typed)
            if (h.text != want) "'$typed' → '${h.text}' (want '$want')" else null
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun keyboardReturnsToLettersAfterPunctuationAndSpace() {
        val h = TypingHarness()
        h.tapType("hi, ")
        assertEquals(org.iosclone.keyboard.layout.KeyboardMode.LOWERCASE, h.keyboard.layout!!.mode)
    }

    /** Sloppy thumbs: every tap lands somewhere on its key, not the centre. 5 tries each. */
    @Test fun checklistPhrasesWithSloppyThumbs() {
        val wrong = ArrayList<String>()
        for (seed in 1L..5L) for ((typed, want) in cases) {
            val h = TypingHarness()
            h.thumb = java.util.Random(seed * 31 + typed.hashCode())
            h.tapType(typed)
            if (h.text != want) wrong += "seed $seed '$typed' → '${h.text}' (want '$want')"
        }
        assertTrue("${wrong.size} wrong:\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }

    /** Tester: "Long-Press for Numbers" failed. Hold q → 1, hold p → 0, and q's own accents stay. */
    @Test fun longPressForNumbers() {
        val h = TypingHarness { longPressNumbers = true; showNumberRow = false }
        h.settle()
        val q = h.keyLabeled("q")
        assertEquals("1", q.secondaryLabel)
        h.gesture(q, emptyList(), holdMs = 700)
        assertEquals("1", h.text)
        h.gesture(h.keyLabeled("p"), emptyList(), holdMs = 700)
        assertEquals("10", h.text)
        // e still has its accents after the number.
        h.gesture(h.keyLabeled("e"), listOf(12f to 0f, 24f to 0f), holdMs = 700)
        assertTrue(h.text, h.text.length == 3 && h.text[2] != '3')
        // Works with the number row on too (it used to silently do nothing then).
        val h2 = TypingHarness { longPressNumbers = true; showNumberRow = true }
        h2.settle()
        h2.gesture(h2.keyLabeled("w"), emptyList(), holdMs = 700)
        assertEquals("2", h2.text)
    }

    /** A typo that slipped through once must not be learned and block autocorrect forever. */
    @Test fun aTypoTypedOnceIsNotLearned() {
        val h = TypingHarness { autocorrectEnabled = false }
        h.tapType("helo ")
        assertEquals("Helo ", h.text)
        h.prefs.autocorrectEnabled = true
        h.idle(100)
        h.tapType("helo ")
        assertEquals("Helo hello ", h.text)
    }

    /** …but a word you keep typing (a name, slang) is learned after a few times, like iOS. */
    @Test fun aWordTypedThreeTimesIsLearned() {
        val h = TypingHarness()
        val e = org.iosclone.keyboard.dictionary.DictionaryEngine.shared(h.service)
        repeat(3) { e.onWordCommitted("zorbly") }
        assertEquals(0, e.timesUntilLearnedForTest("zorbly"))
        assertTrue(e.isKnownWord("zorbly"))
    }

    /**
     * Tester: "use several emoji, close and reopen → white page". Real taps: emoji key,
     * tap emoji cells, ABC, emoji key again: the page must show emoji (cells with a real
     * size), with the used ones first.
     */
    @Test fun emojiPageAfterUsingEmojiAndReopening() {
        val h = TypingHarness()
        fun picker() = h.root.let { r ->
            fun find(v: android.view.View): org.iosclone.keyboard.view.EmojiPickerView? =
                v as? org.iosclone.keyboard.view.EmojiPickerView ?: (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
            find(r)!!
        }
        fun grid(): androidx.recyclerview.widget.RecyclerView {
            fun find(v: android.view.View): androidx.recyclerview.widget.RecyclerView? =
                v as? androidx.recyclerview.widget.RecyclerView ?: (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
            return find(picker())!!
        }
        h.service.onEmojiPickerRequested(); h.settle()
        assertTrue("picker shown", picker().isShown)
        val g = grid()
        assertTrue("cells on first open: ${g.childCount}", g.childCount > 8)
        val used = (0 until 3).map { i -> (g.getChildAt(i) as android.widget.TextView).text.toString().also { g.getChildAt(i).performClick(); h.idle(50) } }
        assertEquals(used.joinToString(""), h.text)
        // Browse further along (like scrolling to Animals) before leaving: the old code
        // reopened right there, with Frequently Used off-screen to the left.
        g.scrollToPosition(400); h.settle()
        // Back to letters, then emoji again.
        h.service.onModeChange(org.iosclone.keyboard.layout.KeyboardMode.LOWERCASE); h.settle()
        h.service.onEmojiPickerRequested(); h.settle()
        val g2 = grid()
        assertTrue("picker shown again", picker().isShown && g2.isShown)
        assertTrue("cells after reopening: ${g2.childCount}", g2.childCount > 8)
        for (i in 0 until g2.childCount) {
            val c = g2.getChildAt(i)
            assertTrue("cell $i is ${c.width}x${c.height}", c.width > 10 && c.height > 10)
        }
        val lm = g2.layoutManager as androidx.recyclerview.widget.GridLayoutManager
        assertEquals("reopens at the start", 0, lm.findFirstVisibleItemPosition())
        val firstShown = (0 until 3).map { (g2.getChildAt(it) as android.widget.TextView).text.toString() }
        assertTrue("frequently used first: $firstShown vs $used", firstShown.toSet() == used.toSet())
        assertEquals("FREQUENTLY USED", picker().sectionTitleForTest())
    }

    @Test fun bundledEmojiFontReallyDraws() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val tf = android.graphics.Typeface.createFromAsset(ctx.assets, "fonts/AppleColorEmoji.ttf")
        assertTrue(org.iosclone.keyboard.emoji.EmojiTextView.drawsEmoji(tf))
    }

    /** Tester: saying "delete word" while dictating did nothing. */
    @Test fun dictationDeleteWord() {
        val h = TypingHarness()
        h.service.dictateForTest("see you soon", "see you soon")
        h.idle(50)
        assertEquals("See you soon", h.text.trimEnd())
        h.service.dictateForTest("delete word", "delete word")
        h.idle(50)
        assertEquals("See you", h.text.trimEnd())
        // Inside a phrase: "tomorrow at five delete word six" → "tomorrow at six".
        h.service.dictateForTest("tomorrow at five delete word six", "tomorrow at five delete word six")
        h.idle(50)
        assertEquals("See you tomorrow at six", h.text.trimEnd())
    }
}
