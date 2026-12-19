package com.jboard.keyboard.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * First-principles tests for [TextReplacementManager.isValidTokenLeftBoundary] and
 * [TextReplacementManager.hasStandaloneLeftBoundary], ensuring shortcuts and autocorrect
 * NEVER fire on currency/units (`200k`, `1.5m`, `2h`, `1000mah`), filenames (`file.h`),
 * domains (`example.vn`), identifiers (`foo_k`, `foo-k`), URLs, hashtags, or mentions.
 */
class ShortcutBoundaryGuardTest {

    @Test
    fun blocksVietnameseCurrencyUnitsAndNumbers() {
        val blocked = listOf(
            "200k" to "k",
            "50k" to "k",
            "1000k" to "k",
            "1.5k" to "k",
            "2,5m" to "m",
            "2h" to "h",
            "30p" to "p",
            "10s" to "s",
            "24v" to "v",
            "100w" to "w",
            "4k" to "k",
            "1080p" to "p",
            "200kh" to "kh",
            "1000mah" to "mah",
            "200vnd" to "vnd",
            "giá 200k" to "k",
            "mua hết 50k" to "k",
            "hẹn lúc 8h" to "h"
        )
        for ((beforeCursor, token) in blocked) {
            assertFalse(
                "Must NOT expand '$token' inside '$beforeCursor'",
                TextReplacementManager.hasStandaloneLeftBoundary(beforeCursor, token)
            )
        }
    }

    @Test
    fun blocksUrlsFilenamesDomainsIdentifiersAndSymbols() {
        val blocked = listOf(
            "file.h" to "h",
            "example.vn" to "vn",
            "index.k" to "k",
            "foo_k" to "k",
            "foo-k" to "k",
            "https://example.com/k" to "k",
            "/home/jack/k" to "k",
            "#k" to "k",
            "@k" to "k",
            "\$k" to "k",
            "a'k" to "k",
            "foo\"k" to "k",
            "abc" to "c",
            "2v" to "v",
            "100/k" to "k"
        )
        for ((beforeCursor, token) in blocked) {
            assertFalse(
                "Must NOT expand '$token' inside '$beforeCursor'",
                TextReplacementManager.hasStandaloneLeftBoundary(beforeCursor, token)
            )
        }
    }

    @Test
    fun allowsTrueStandaloneLeftBoundaries() {
        val allowed = listOf(
            "k" to "k",
            " k" to "k",
            "em k" to "k",
            "giá 200k nhưng k" to "k",
            "dòng 1\nk" to "k",
            "tab\tk" to "k",
            "(k" to "k",
            "em (k" to "k",
            "[h" to "h",
            "{v" to "v",
            "\"k" to "k",
            "nói \"k" to "k",
            "'k" to "k",
            "nói 'k" to "k",
            "“k" to "k",
            "«v" to "v",
            // Fallback case when textBeforeCursor already excludes composing token
            "em " to "k",
            "" to "k"
        )
        for ((beforeCursor, token) in allowed) {
            assertTrue(
                "MUST allow standalone '$token' in '$beforeCursor'",
                TextReplacementManager.hasStandaloneLeftBoundary(beforeCursor, token)
            )
        }
    }

    @Test
    fun bilateralRightBoundaryBlocksMidWordEditing() {
        assertFalse(TextReplacementManager.hasBilateralWordBoundary("em k", "ết", "k"))
        assertFalse(TextReplacementManager.hasBilateralWordBoundary("em k", "123", "k"))
        assertFalse(TextReplacementManager.hasBilateralWordBoundary("omw", "s", "omw"))
        assertTrue(TextReplacementManager.hasBilateralWordBoundary("em k", "", "k"))
        assertTrue(TextReplacementManager.hasBilateralWordBoundary("em k", " đi", "k"))
        assertTrue(TextReplacementManager.hasBilateralWordBoundary("em k", ")", "k"))
        assertTrue(TextReplacementManager.hasBilateralWordBoundary("em k", ",", "k"))
        assertTrue(TextReplacementManager.hasBilateralWordBoundary("em k", "!", "k"))
        assertTrue(TextReplacementManager.hasBilateralWordBoundary("em k", "?", "k"))
    }

    @Test
    fun rightBoundaryRejectsConnectorCharsCombiningMarksAndSurrogateLetters() {
        val blockedRight = listOf(
            "_bar",
            "-bar",
            "/path",
            ".com",
            "@host",
            "'s",
            "\u0301",      // COMBINING ACUTE ACCENT (NON_SPACING_MARK)
            "\u0323",      // COMBINING DOT BELOW (NON_SPACING_MARK)
            "\uD835\uDC1A", // Mathematical Bold Small A (U+1D41A, surrogate letter)
            "\uD840\uDC00"  // CJK Extension B ideograph 𠀀 (U+20000, surrogate letter)
        )
        for (after in blockedRight) {
            assertFalse(
                "Right boundary must reject '$after'",
                TextReplacementManager.isStandaloneRightBoundary(after)
            )
            assertFalse(
                "Bilateral boundary must reject after='$after'",
                TextReplacementManager.hasBilateralWordBoundary("em k", after, "k")
            )
        }

        val allowedRight = listOf(
            "",
            " ",
            "\n",
            "\u00A0",
            ")",
            "]",
            ",",
            "!",
            "?",
            ";",
            ":",
            "\uD83D\uDE00" // 😀 (U+1F600, surrogate emoji symbol)
        )
        for (after in allowedRight) {
            assertTrue(
                "Right boundary must allow '$after'",
                TextReplacementManager.isStandaloneRightBoundary(after)
            )
            assertTrue(
                "Bilateral boundary must allow after='$after'",
                TextReplacementManager.hasBilateralWordBoundary("em k", after, "k")
            )
        }
    }

    @Test
    fun espansoCursorMarkerSplitsCleanly() {
        val (clean1, back1) = TextReplacementManager.splitCursorMarker("「\$|\$」")
        assertEquals("「」", clean1)
        assertEquals(1, back1)

        val (clean2, back2) = TextReplacementManager.splitCursorMarker("[\$|\$]()")
        assertEquals("[]()", clean2)
        assertEquals(3, back2)

        val (clean3, back3) = TextReplacementManager.splitCursorMarker("không")
        assertEquals("không", clean3)
        assertNull(back3)

        // Multiple $|$ markers: split at first and strip subsequent markers from after
        val (clean4, back4) = TextReplacementManager.splitCursorMarker("a\$|\$b\$|\$c\$|\$d")
        assertEquals("abcd", clean4)
        assertEquals(3, back4)
    }
}
