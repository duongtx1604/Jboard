package org.iosclone.keyboard.ui

import org.iosclone.keyboard.emoji.EmojiData
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Emoji search: what people actually type (CLDR keywords + synonyms), best result early. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EmojiSearchTest {
    @Before fun load() = EmojiData.init(RuntimeEnvironment.getApplication())

    private fun top(q: String, n: Int = 3) = EmojiData.search(q).take(n).map { it.unicode }

    private fun expectTop(q: String, emoji: String, n: Int = 3) =
        assertTrue("$q → ${top(q, 8)}", emoji in top(q, n))

    @Test fun everydayWords() {
        expectTop("hey", "👋"); expectTop("hi", "👋"); expectTop("bye", "👋")
        expectTop("gun", "🔫"); expectTop("lol", "😂"); expectTop("dead", "💀")
        expectTop("love", "❤️", 5); expectTop("party", "🎉"); expectTop("thanks", "🙏")
        expectTop("idk", "🤷"); expectTop("pizza", "🍕"); expectTop("fire", "🔥", 1)
        expectTop("cat", "🐱", 5); expectTop("rocket", "🚀", 1); expectTop("ok", "👌", 5)
    }

    @Test fun cldrKeywordsCoverEveryEmoji() {
        // Unicode's keywords are merged in (only ones already in the name, e.g. "Hole", add nothing).
        val withTags = EmojiData.allEmojis.count { it.tags.isNotEmpty() }
        assertTrue("only $withTags emoji have keywords", withTags > 1500)
        assertTrue("weapon" in EmojiData.allEmojis.first { it.unicode == "🔫" }.tags)
    }

    @Test fun unicode16Searchable() {
        expectTop("fingerprint", "🫆"); expectTop("harp", "🪉"); expectTop("shovel", "🪏")
    }

    @Test fun multiWordAndNoNoise() {
        expectTop("heart eyes", "😍", 5)
        assertFalse("hi must not match 'ship'", "🚢" in top("hi", 40))
        assertTrue(EmojiData.search("zzqqx").isEmpty())
    }
}
