package com.jboard.keyboard.ui

import com.jboard.keyboard.translate.KeyboardTranslator

/** A stand-in translation engine for tests (the offline build ships none, so Translate is hidden by default). */
class FakeTranslator : KeyboardTranslator {
    override suspend fun prepare(from: String, to: String) {}
    override suspend fun translate(text: String, from: String, to: String) = "[$to] $text"
}
