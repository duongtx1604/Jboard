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
        val tf = android.graphics.Typeface.createFromFile(org.iosclone.keyboard.settings.Packs.file(ctx, org.iosclone.keyboard.settings.Packs.EMOJI_FONT)!!)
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

    /** Two thumbs, overlapping: the second lands before the first lifts (fast typing). */
    private fun rollingTaps(h: TypingHarness, word: String, firstLiftsFirst: Boolean) {
        val kb = h.keyboard
        var t = 1000L
        fun ev(action: Int, pts: List<Pair<Int, android.graphics.PointF>>): android.view.MotionEvent {
            val props = pts.map { (id, _) -> android.view.MotionEvent.PointerProperties().apply { this.id = id; toolType = android.view.MotionEvent.TOOL_TYPE_FINGER } }.toTypedArray()
            val coords = pts.map { (_, pt) -> android.view.MotionEvent.PointerCoords().apply { x = pt.x; y = pt.y; pressure = 1f; size = 1f } }.toTypedArray()
            return android.view.MotionEvent.obtain(t, t, action, pts.size, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        }
        fun at(c: Char) = h.keyLabeled(c.toString()).bounds.let { android.graphics.PointF(it.centerX(), it.centerY()) }
        if (firstLiftsFirst) {
            // Rolling: each thumb lands before the other lifts, all the way through the word.
            var prev: Pair<Int, android.graphics.PointF>? = null
            for ((i, c) in word.withIndex()) {
                val cur = (i % 2) to at(c)
                if (prev == null) kb.dispatchTouchEvent(ev(android.view.MotionEvent.ACTION_DOWN, listOf(cur)))
                else {
                    val both = listOf(prev, cur)
                    kb.dispatchTouchEvent(ev(android.view.MotionEvent.ACTION_POINTER_DOWN or (1 shl android.view.MotionEvent.ACTION_POINTER_INDEX_SHIFT), both))
                    t += 30; h.idle(30)
                    kb.dispatchTouchEvent(ev(android.view.MotionEvent.ACTION_MOVE, both.map { (id, p) -> id to android.graphics.PointF(p.x + 4, p.y + 3) }))
                    // The earlier thumb lifts; Android now reports the later one as pointer 0.
                    kb.dispatchTouchEvent(ev(android.view.MotionEvent.ACTION_POINTER_UP or (0 shl android.view.MotionEvent.ACTION_POINTER_INDEX_SHIFT), both))
                    kb.dispatchTouchEvent(ev(android.view.MotionEvent.ACTION_MOVE, listOf(cur.first to android.graphics.PointF(cur.second.x + 3, cur.second.y + 2))))
                }
                t += 40; h.idle(40)
                prev = cur
            }
            kb.dispatchTouchEvent(ev(android.view.MotionEvent.ACTION_UP, listOf(prev!!)))
        } else {
            // Pairs: second thumb lands and lifts while the first is still down.
            var i = 0
            while (i < word.length) {
                val a = 0 to at(word[i])
                kb.dispatchTouchEvent(ev(android.view.MotionEvent.ACTION_DOWN, listOf(a)))
                t += 30; h.idle(30)
                if (i + 1 < word.length) {
                    val b = 1 to at(word[i + 1])
                    val both = listOf(a, b)
                    kb.dispatchTouchEvent(ev(android.view.MotionEvent.ACTION_POINTER_DOWN or (1 shl android.view.MotionEvent.ACTION_POINTER_INDEX_SHIFT), both))
                    t += 30; h.idle(30)
                    kb.dispatchTouchEvent(ev(android.view.MotionEvent.ACTION_POINTER_UP or (1 shl android.view.MotionEvent.ACTION_POINTER_INDEX_SHIFT), both))
                    t += 20; h.idle(20)
                }
                kb.dispatchTouchEvent(ev(android.view.MotionEvent.ACTION_UP, listOf(a)))
                t += 40; h.idle(40)
                i += 2
            }
        }
        h.idle(100)
    }

    /** GMAERS_07: glide typing on, typing normally sometimes glides. Overlapping thumbs must type letters. */
    @Test fun fastTwoThumbTypingNeverGlides() {
        for (firstLiftsFirst in listOf(true, false)) {
            val h = TypingHarness { gestureTypingEnabled = true; autocorrectEnabled = false }
            rollingTaps(h, "typing", firstLiftsFirst)
            assertEquals("lifting ${if (firstLiftsFirst) "first" else "second"} thumb first", "Typing", h.text)
        }
    }

    /** A tap whose thumb slides 20 dp is still that letter, not a glide. */
    @Test fun aSlidingTapIsNotAGlide() {
        val h = TypingHarness { gestureTypingEnabled = true; autocorrectEnabled = false }
        h.forceCase = true
        h.gesture(h.keyLabeled("g"), listOf(4f to 2f, 8f to 3f, 10f to 4f))
        assertEquals("g", h.text.lowercase())
        // Sliding onto the next key types that key on release (iOS), still not a glide.
        h.gesture(h.keyLabeled("g"), listOf(8f to 2f, 16f to 4f, 22f to 5f))
        assertEquals(2, h.text.trim().length)
        // A real swipe still glides.
        val h2 = TypingHarness { gestureTypingEnabled = true }
        val hk = h2.keyLabeled("h"); val ek = h2.keyLabeled("e"); val lk = h2.keyLabeled("l"); val ok = h2.keyLabeled("o")
        val dpx = h2.root.resources.displayMetrics.density
        fun rel(k: org.iosclone.keyboard.layout.KeyDefinition) = ((k.bounds.centerX() - hk.bounds.centerX()) / dpx) to ((k.bounds.centerY() - hk.bounds.centerY()) / dpx)
        val path = ArrayList<Pair<Float, Float>>()
        var last = 0f to 0f
        for (k in listOf(ek, lk, ok)) { val r = rel(k); for (s in 1..6) path += (last.first + (r.first - last.first) * s / 6f) to (last.second + (r.second - last.second) * s / 6f); last = r }
        h2.gesture(hk, path)
        assertTrue(h2.text, h2.text.trim().equals("hello", true))
    }

    /** Reddit: the empty chin under the space bar can be shrunk away (Space Below the Keys). */
    @Test fun spaceBelowTheKeysShrinksTheChin() {
        org.iosclone.keyboard.service.IOSInputMethodService.gestureNavigationForTest = true
        try {
            val normal = TypingHarness { keysBelowKeyboard = false; spaceBelowPercent = 100 }
            normal.settle()
            val hNormal = normal.keyboard.measuredHeight
            assertEquals(14f, normal.keyboard.layout!!.barHeightDp, 0.01f)
            assertEquals(1f, normal.service.gestureAreaKept(), 0.001f)

            val none = TypingHarness { keysBelowKeyboard = false; spaceBelowPercent = 0 }
            none.settle()
            assertEquals(0f, none.keyboard.layout!!.barHeightDp, 0.01f)
            assertEquals(0f, none.service.gestureAreaKept(), 0.001f)
            assertTrue("keyboard got shorter: $hNormal -> ${none.keyboard.measuredHeight}", none.keyboard.measuredHeight < hNormal)
            // The space bar still works right at the bottom.
            none.tapType("hi ")
            assertEquals("Hi ", none.text)

            // Three navigation buttons: their space is never taken.
            org.iosclone.keyboard.service.IOSInputMethodService.gestureNavigationForTest = false
            assertEquals(1f, none.service.gestureAreaKept(), 0.001f)
        } finally {
            org.iosclone.keyboard.service.IOSInputMethodService.gestureNavigationForTest = null
        }
    }

    /** A shrunk keyboard (lower height, narrower width) keeps keys you can actually hit. */
    @Test fun smallKeyboardStaysEasyToHit() {
        val big = TypingHarness(); big.settle()
        val small = TypingHarness { keyboardHeightFactor = 0.7f; keyboardWidthPercent = 60 }
        small.settle()
        val bq = big.keyLabeled("q").bounds; val sq = small.keyLabeled("q").bounds
        // Keys keep most of their row: the gaps shrink with the keyboard instead of staying full size.
        val bigRowShare = bq.height() / (big.keyLabeled("a").bounds.top - bq.top)
        val smallRowShare = sq.height() / (small.keyLabeled("a").bounds.top - sq.top)
        assertTrue("row share $smallRowShare vs $bigRowShare", smallRowShare >= bigRowShare - 0.02f)
        val bigColShare = bq.width() / (big.keyLabeled("w").bounds.left - bq.left)
        val smallColShare = sq.width() / (small.keyLabeled("w").bounds.left - sq.left)
        assertTrue("column share $smallColShare vs $bigColShare", smallColShare >= bigColShare - 0.02f)
        // A tap just outside the left edge of q (or below the a row's side margin) still types.
        val l = small.keyboard.layout!!
        assertEquals("q", l.findKeyAt(sq.left - 6f, sq.centerY())?.label?.lowercase())
        val a = small.keyLabeled("a").bounds
        assertEquals("a", l.findKeyAt(a.left - 8f, a.centerY())?.label?.lowercase())
        // …but not from far away.
        assertEquals(null, l.findKeyAt(sq.left - l.rowHeight * 2f, sq.centerY() - l.rowHeight * 3f))
        small.forceCase = true
        small.tapType("hi")
        assertEquals("hi", small.text.lowercase())
    }
}
