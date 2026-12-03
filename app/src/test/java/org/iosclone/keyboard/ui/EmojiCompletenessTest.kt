package org.iosclone.keyboard.ui

import android.content.Context
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import org.iosclone.keyboard.emoji.EmojiCategory
import org.iosclone.keyboard.emoji.EmojiData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every Unicode 16.0 emoji is in the keyboard (tones and mixed pairs included) and draws with the Apple font. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class EmojiCompletenessTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Test fun everyEmojiIsThereAndDraws() {
        EmojiData.init(ctx)
        val all = EmojiData.allEmojis
        val everything = all.flatMap { listOf(it.unicode) + it.toneVariants }
        // emoji-test.txt 16.0: 3,781 fully-qualified emoji (components excluded).
        assertEquals(3781, everything.size)
        assertEquals(everything.size, everything.toSet().size)
        val flags = all.filter { it.category == EmojiCategory.FLAGS }
        assertTrue("flags: ${flags.size}", flags.size >= 258)
        for (f in listOf("🇮🇳", "🇳🇬", "🇵🇸", "🇮🇱", "🇵🇰", "🇧🇩", "🇰🇪", "🇯🇲", "🇺🇦", "🇹🇼", "🏴󠁧󠁢󠁳󠁣󠁴󠁿", "🏳️‍⚧️"))
            assertTrue("missing $f", flags.any { it.unicode == f })

        val tf = android.graphics.Typeface.createFromFile(org.iosclone.keyboard.settings.Packs.file(ctx, org.iosclone.keyboard.settings.Packs.EMOJI_FONT)!!)
        val p = Paint().apply { typeface = tf; textSize = 40f }
        val missing = everything.filter { !p.hasGlyph(it) }
        assertTrue("${missing.size} emoji the font can't draw: ${missing.take(40)}", missing.isEmpty())
    }

    @Test fun mixedSkinTonePairsAreReachable() {
        EmojiData.init(ctx)
        val hands = EmojiData.allEmojis.first { it.unicode == "🧑‍🤝‍🧑" }
        assertEquals(25, hands.toneVariants.size)
        assertTrue("🧑🏻‍🤝‍🧑🏿" in hands.toneVariants)
        val thumbs = EmojiData.allEmojis.first { it.unicode == "👍" }
        assertEquals(listOf("👍🏻", "👍🏼", "👍🏽", "👍🏾", "👍🏿"), thumbs.toneVariants)
        assertTrue(EmojiData.search("fire").first().unicode == "🔥")
    }
}
