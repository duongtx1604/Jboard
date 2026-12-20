package com.jboard.keyboard.ui

import com.jboard.keyboard.dictionary.TextReplacementManager
import com.jboard.keyboard.layout.LanguageLayout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Text Replacement keys win over Telex while composing: "dd" "c" is the key "đc", so the field shows
 * "đc" (never the raw "ddc" bamboo-core falls back to for the invalid syllable) until Space expands it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi")
class ShortcutPriorityTelexTest {

    @Test fun shortcutKeyIsShownWhileTypingThenExpands() {
        TextReplacementManager(RuntimeEnvironment.getApplication()).apply {
            addOrUpdateShortcut("đc", "được", instant = false, lang = "vi")
        }
        val h = TypingHarness {
            enabledLanguages = listOf(LanguageLayout.QWERTY, LanguageLayout.VIETNAMESE)
            activeLanguage = LanguageLayout.VIETNAMESE
            autoCapitalizationEnabled = false
        }
        try {
            h.service.syncCoreShortcutsForTest()
            h.forceCase = true
            // (JVM tests run without the native Telex core, so "dd" alone stays "dd" here; the Rust
            // tests cover "dd" -> "đ". The key match below is the Kotlin shortcut-priority layer.)
            h.type("ddc")
            assertEquals("the shortcut key, not the raw Telex keys", "đc", h.text)
            h.type(" ")
            assertEquals("được ", h.text)
        } finally {
            h.service.onDestroy()
        }
    }
}
