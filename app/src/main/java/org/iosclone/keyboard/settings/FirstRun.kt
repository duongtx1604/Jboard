package org.iosclone.keyboard.settings

import android.content.Context
import org.iosclone.keyboard.dictionary.DictionaryEngine

/**
 * 1.6.0 first run, with the tiny APK.
 * - New install: the Settings app shows the setup card (iOS emoji, word lists, Translate),
 *   nothing is downloaded until the user says yes.
 * - Update from 1.5.x: nothing about the setup changes. The emoji font used to be inside
 *   the app, so it comes back by itself (on Wi-Fi). Every language's word list and
 *   predictions download only when the user switches to that language.
 */
object FirstRun {
    const val FRESH = "fresh"
    const val FRESH_DONE = "fresh_done"
    const val UPGRADE = "upgrade"

    /** Call before anything writes settings (IME and Settings onCreate). */
    fun decide(context: Context, prefs: KeyboardPreferences = KeyboardPreferences(context)): String {
        prefs.setupV160.takeIf { it.isNotEmpty() }?.let { return it }
        val kind = if (prefs.hasEarlierSettings()) UPGRADE else FRESH
        prefs.setupV160 = kind
        return kind
    }

    /** Jboard bundles iOS Emoji & offline FST packs directly in the APK — never prompt for online downloads. */
    fun needsSetup(@Suppress("UNUSED_PARAMETER") prefs: KeyboardPreferences) = false

    /** Packs the keyboards in use need. */
    fun languagePacks(prefs: KeyboardPreferences): List<String> =
        prefs.enabledLanguages.flatMap { DictionaryEngine.packsFor(it) }.distinct()

    /**
     * Brings back what an updated install had built in. Cheap to call often (keyboard
     * shown): only missing files are fetched.
     */
    fun restoreAfterUpdate(context: Context, prefs: KeyboardPreferences = KeyboardPreferences(context)) {
        if (prefs.setupV160 != UPGRADE) return
        // Language data is not restored here: it downloads when the user switches to the
        // language (the keyboard shows "Downloading…" then).
        if (prefs.iosEmojiFont && !Packs.isAvailable(context, Packs.EMOJI_FONT) && Packs.unmetered(context))
            Packs.download(context, Packs.EMOJI_FONT) { ok -> if (ok) org.iosclone.keyboard.emoji.EmojiTextView.reset() }
    }

    /** The setup card's answer. */
    fun applySetup(context: Context, prefs: KeyboardPreferences, iosEmoji: Boolean, wordLists: Boolean, translate: Boolean,
                   done: (Boolean) -> Unit = {}) {
        prefs.iosEmojiFont = iosEmoji
        prefs.translationEnabled = translate
        prefs.setupV160 = FRESH_DONE
        val wanted = (if (wordLists) languagePacks(prefs) else emptyList()) + (if (iosEmoji) listOf(Packs.EMOJI_FONT) else emptyList())
        if (wanted.isEmpty()) { done(true); return }
        var left = wanted.size
        var allOk = true
        for (p in wanted) Packs.download(context, p) { ok ->
            if (!ok) allOk = false
            if (p == Packs.EMOJI_FONT && ok) org.iosclone.keyboard.emoji.EmojiTextView.reset()
            if (--left == 0) done(allOk)
        }
    }
}
