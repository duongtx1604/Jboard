package com.jboard.keyboard.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContextFixesTest {
    private fun apply(s: String): String =
        ContextFixes.fix(s)?.let { (n, r) -> s.dropLast(n) + r } ?: s

    @Test
    fun existingRulesStillFixUnambiguousSlips() {
        assertEquals("You're welcome ", apply("Your welcome "))
        assertEquals("I could have ", apply("I could of "))
        assertEquals("they're going ", apply("their going "))
        assertEquals("that's too much!", apply("that's to much!"))
        assertEquals("a lot ", apply("alot "))
        assertEquals("better than ", apply("better then "))
    }

    @Test
    fun wereFixesToWereContractionBeforeUnambiguousWords() {
        val triggers = listOf(
            "going", "coming", "gonna", "here", "there",
            "ready", "not", "having", "trying", "getting"
        )
        for (word in triggers) {
            assertEquals("we're $word ", apply("were $word "))
            assertEquals("We're $word ", apply("Were $word "))
            assertEquals("I think we're $word ", apply("I think were $word "))
        }
        assertEquals("We're here.", apply("Were here."))
        assertEquals("we're ready!", apply("were ready!"))
        assertEquals("we're going,", apply("were going,"))
        // Punctuation ends the previous clause so a blocked word in the prior sentence does not block.
        assertEquals("I saw they. We're going ", apply("I saw they. Were going "))
    }

    @Test
    fun wereDoesNotFireWhenPrecededByBlockedWordsOrNonTriggers() {
        val blockedPrev = listOf("they", "you", "there", "who", "what", "people")
        for (prev in blockedPrev) {
            assertNull("Expected no fix for '$prev were going '", ContextFixes.fix("$prev were going "))
            val capitalized = prev.replaceFirstChar { it.uppercaseChar() }
            assertNull("Expected no fix for '$capitalized were here '", ContextFixes.fix("$capitalized were here "))
            assertNull("Expected no fix for 'I know $prev were ready '", ContextFixes.fix("I know $prev were ready "))
            assertNull("Expected no fix for '$prev  were not '", ContextFixes.fix("$prev  were not "))
        }
        for (safe in listOf(
            "were happy ",
            "were done ",
            "were at ",
            "we're going ",
            "were going" // no trailing delimiter yet
        )) {
            assertNull("Expected no fix for '$safe'", ContextFixes.fix(safe))
        }
    }

    @Test
    fun wellFixesToWellContractionBeforeUnambiguousWords() {
        val triggers = listOf("see", "be", "have", "get", "go", "do", "try", "make", "let")
        for (word in triggers) {
            assertEquals("we'll $word ", apply("well $word "))
            assertEquals("We'll $word ", apply("Well $word "))
            assertEquals("tomorrow we'll $word ", apply("tomorrow well $word "))
        }
        assertEquals("We'll see.", apply("Well see."))
        assertEquals("we'll try!", apply("well try!"))
        assertEquals("I'm fine, we'll see ", apply("I'm fine, well see "))
    }

    @Test
    fun wellDoesNotFireWhenPrecededByBlockedWordsOrNonTriggers() {
        val blockedPrev = listOf("very", "as", "all", "so", "too", "pretty")
        for (prev in blockedPrev) {
            assertNull("Expected no fix for '$prev well see '", ContextFixes.fix("$prev well see "))
            val capitalized = prev.replaceFirstChar { it.uppercaseChar() }
            assertNull("Expected no fix for '$capitalized well be '", ContextFixes.fix("$capitalized well be "))
            assertNull("Expected no fix for 'doing $prev well go '", ContextFixes.fix("doing $prev well go "))
        }
        for (safe in listOf(
            "well done ",
            "well known ",
            "well enough ",
            "well played ",
            "dwell see ",
            "swell go ",
            "unwell be ",
            "we'll see ",
            "well see" // no trailing delimiter yet
        )) {
            assertNull("Expected no fix for '$safe'", ContextFixes.fix(safe))
        }
    }

    @Test
    fun itsFixesToItsContractionBeforeUnambiguousWords() {
        val triggers = listOf(
            "a", "an", "the", "not", "been", "so", "very", "really",
            "too", "just", "okay", "ok", "fine", "good", "great", "time"
        )
        for (word in triggers) {
            assertEquals("it's $word ", apply("its $word "))
            assertEquals("It's $word ", apply("Its $word "))
            assertEquals("honestly it's $word ", apply("honestly its $word "))
        }
        assertEquals("It's fine.", apply("Its fine."))
        assertEquals("it's ok!", apply("its ok!"))
        assertEquals("it's great,", apply("its great,"))
        assertEquals("It's time.", apply("Its time."))
    }

    @Test
    fun itsDoesNotFireOnPossessivePhrasesOrSubstrings() {
        for (safe in listOf(
            "its own ",
            "its color ",
            "its tail ",
            "its name ",
            "its way ",
            "its place ",
            "its value ",
            "its best ",
            "bits a ",
            "fits the ",
            "hits great ",
            "units time ",
            "it's fine ",
            "its fine" // no trailing delimiter yet
        )) {
            assertNull("Expected no fix for '$safe'", ContextFixes.fix(safe))
        }
    }

    @Test
    fun illFixesToIllContractionBeforeUnambiguousWords() {
        val triggers = listOf(
            "be", "let", "get", "go", "do", "see",
            "have", "try", "send", "call", "check", "make"
        )
        for (word in triggers) {
            assertEquals("I'll $word ", apply("ill $word "))
            assertEquals("I'll $word ", apply("Ill $word "))
            assertEquals("okay I'll $word ", apply("okay ill $word "))
        }
        assertEquals("I'll see.", apply("ill see."))
        assertEquals("I'll try!", apply("Ill try!"))
        assertEquals("sure, I'll check ", apply("sure, ill check "))
    }

    @Test
    fun illDoesNotFireWhenPrecededByBlockedWordsOrNonTriggers() {
        val blockedPrev = listOf(
            "feel", "felt", "am", "is", "was", "are",
            "were", "get", "getting", "mentally", "seriously", "very"
        )
        for (prev in blockedPrev) {
            assertNull("Expected no fix for '$prev ill be '", ContextFixes.fix("$prev ill be "))
            val capitalized = prev.replaceFirstChar { it.uppercaseChar() }
            assertNull("Expected no fix for '$capitalized ill go '", ContextFixes.fix("$capitalized ill go "))
            assertNull("Expected no fix for 'he $prev ill see '", ContextFixes.fix("he $prev ill see "))
        }
        for (safe in listOf(
            "ill advised ",
            "ill effects ",
            "ill will ",
            "ill equipped ",
            "will be ",
            "still go ",
            "bill make ",
            "skill check ",
            "I'll be ",
            "ill be" // no trailing delimiter yet
        )) {
            assertNull("Expected no fix for '$safe'", ContextFixes.fix(safe))
        }
    }
}
