package org.iosclone.keyboard.settings

import android.content.Context
import android.content.SharedPreferences
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.theme.ThemeMode

class KeyboardPreferences(context: Context) {

    private companion object {
        val RETIRED_MODELS = setOf("gemini-2.0-flash-lite", "gemini-1.5-flash", "gemini-1.5-flash-8b", "gemini-pro")
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE)

    var themeMode: ThemeMode
        get() {
            val name = prefs.getString("theme_mode", ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name
            return try { ThemeMode.valueOf(name) } catch (e: Exception) { ThemeMode.SYSTEM }
        }
        set(value) = prefs.edit().putString("theme_mode", value.name).apply()

    var keyboardHeightFactor: Float
        get() = prefs.getFloat("keyboard_height_factor", 1.0f)
        set(value) = prefs.edit().putFloat("keyboard_height_factor", value).apply()

    var bottomSpacingDp: Int
        get() = prefs.getInt("bottom_spacing_dp", 0)
        set(value) = prefs.edit().putInt("bottom_spacing_dp", value).apply()

    /** Automatically check GitHub releases for updates and download/install them. */
    var autoUpdateEnabled: Boolean
        get() = prefs.getBoolean("auto_update_enabled", true)
        set(value) = prefs.edit().putBoolean("auto_update_enabled", value).apply()

    /** Only auto-download updates on Wi-Fi / unmetered networks. */
    var autoUpdateWifiOnly: Boolean
        get() = prefs.getBoolean("auto_update_wifi_only", true)
        set(value) = prefs.edit().putBoolean("auto_update_wifi_only", value).apply()

    var keyPopupsEnabled: Boolean
        get() = prefs.getBoolean("key_popups_enabled", true)
        set(value) = prefs.edit().putBoolean("key_popups_enabled", value).apply()

    var soundEnabled: Boolean
        get() = prefs.getBoolean("sound_enabled", true)
        set(value) = prefs.edit().putBoolean("sound_enabled", value).apply()

    var soundVolume: Int
        get() = prefs.getInt("sound_volume", 75)
        set(value) = prefs.edit().putInt("sound_volume", value).apply()

    var hapticsEnabled: Boolean
        get() = prefs.getBoolean("haptics_enabled", true)
        set(value) = prefs.edit().putBoolean("haptics_enabled", value).apply()

    var hapticsIntensity: Int
        get() = prefs.getInt("haptics_intensity", 65)
        set(value) = prefs.edit().putInt("haptics_intensity", value).apply()

    var autocorrectEnabled: Boolean
        get() = prefs.getBoolean("autocorrect_enabled", true)
        set(value) = prefs.edit().putBoolean("autocorrect_enabled", value).apply()

    /** Capitalize the first word of each sentence while typing (like iOS/Gboard). */
    var autoCapitalizationEnabled: Boolean
        get() = prefs.getBoolean("auto_capitalization_enabled", true)
        set(value) = prefs.edit().putBoolean("auto_capitalization_enabled", value).apply()

    var predictiveTextEnabled: Boolean
        get() = prefs.getBoolean("predictive_text_enabled", true)
        set(value) = prefs.edit().putBoolean("predictive_text_enabled", value).apply()

    var gestureTypingEnabled: Boolean
        get() = prefs.getBoolean("gesture_typing_enabled", true)
        set(value) = prefs.edit().putBoolean("gesture_typing_enabled", value).apply()

    var doubleSpacePeriodEnabled: Boolean
        get() = prefs.getBoolean("double_space_period", true)
        set(value) = prefs.edit().putBoolean("double_space_period", value).apply()

    var spacebarTrackpadEnabled: Boolean
        get() = prefs.getBoolean("spacebar_trackpad", true)
        set(value) = prefs.edit().putBoolean("spacebar_trackpad", value).apply()

    var activeLanguage: LanguageLayout
        get() {
            val name = prefs.getString("active_language", LanguageLayout.QWERTY.name) ?: LanguageLayout.QWERTY.name
            return try { LanguageLayout.valueOf(name) } catch (e: Exception) { LanguageLayout.QWERTY }
        }
        set(value) = prefs.edit().putString("active_language", value.name).apply()

    var clipboardHistoryEnabled: Boolean
        get() = prefs.getBoolean("clipboard_history_enabled", true)
        set(value) = prefs.edit().putBoolean("clipboard_history_enabled", value).apply()

    var clipboardAutoSuggest: Boolean
        get() = prefs.getBoolean("clipboard_auto_suggest", true)
        set(value) = prefs.edit().putBoolean("clipboard_auto_suggest", value).apply()

    var translationEnabled: Boolean
        get() = prefs.getBoolean("translation_enabled", false)
        set(value) = prefs.edit().putBoolean("translation_enabled", value).apply()

    var translationTargetLang: String
        get() = prefs.getString("translation_target_lang", "es") ?: "es"
        set(value) = prefs.edit().putString("translation_target_lang", value).apply()

    var writingToolsEnabled: Boolean
        get() = prefs.getBoolean("writing_tools_enabled", true)
        set(value) = prefs.edit().putBoolean("writing_tools_enabled", value).apply()

    var dictationAutoPunctuation: Boolean
        get() = prefs.getBoolean("dictation_auto_punctuation", true)
        set(value) = prefs.edit().putBoolean("dictation_auto_punctuation", value).apply()

    var inlinePredictionsEnabled: Boolean
        get() = prefs.getBoolean("inline_predictions_enabled", true)
        set(value) = prefs.edit().putBoolean("inline_predictions_enabled", value).apply()

    var showNumberRow: Boolean
        get() = prefs.getBoolean("show_number_row", false)
        set(value) = prefs.edit().putBoolean("show_number_row", value).apply()

    /** iOS multilingual typing: words from the other added keyboards aren't corrected, and are suggested. */
    var multilingualTyping: Boolean
        get() = prefs.getBoolean("multilingual_typing", true)
        set(value) = prefs.edit().putBoolean("multilingual_typing", value).apply()

    /** iOS: globe / emoji / mic sit in a bar below the keys. Off: they move into the bottom row. */
    var keysBelowKeyboard: Boolean
        get() = prefs.getBoolean("keys_below_keyboard", true)
        set(value) = prefs.edit().putBoolean("keys_below_keyboard", value).apply()

    /** Drag left from ⌫ to select whole words, release to delete them. */
    var swipeToDeleteWords: Boolean
        get() = prefs.getBoolean("swipe_delete_words", true)
        set(value) = prefs.edit().putBoolean("swipe_delete_words", value).apply()

    /** Swipe along the space bar to move the cursor straight away (no hold). */
    var spaceSwipeCursor: Boolean
        get() = prefs.getBoolean("space_swipe_cursor", true)
        set(value) = prefs.edit().putBoolean("space_swipe_cursor", value).apply()

    /** Hold a top-row letter for its number (1–0), with small hints on the keys. */
    var longPressNumbers: Boolean
        get() = prefs.getBoolean("long_press_numbers", false)
        set(value) = prefs.edit().putBoolean("long_press_numbers", value).apply()

    /** Microphone key in the bar under the keys (dictation stays available from the menu when hidden). */
    var showMicKey: Boolean
        get() = prefs.getBoolean("show_mic_key", true)
        set(value) = prefs.edit().putBoolean("show_mic_key", value).apply()

    /** Emoji key next to 123 in the bottom row instead of the bar under the keys. */
    var emojiKeyInRow: Boolean
        get() = prefs.getBoolean("emoji_key_in_row", false)
        set(value) = prefs.edit().putBoolean("emoji_key_in_row", value).apply()

    var showPeriodKey: Boolean
        get() = prefs.getBoolean("show_period_key", false)
        set(value) = prefs.edit().putBoolean("show_period_key", value).apply()

    var geminiApiKey: String
        get() = prefs.getString("gemini_api_key", "") ?: ""
        set(value) = prefs.edit().putString("gemini_api_key", value.trim()).apply()

    var geminiModel: String
        get() = prefs.getString("gemini_model", null)?.takeIf { it.isNotBlank() && it !in RETIRED_MODELS }
            ?: org.iosclone.keyboard.writingtools.GeminiWritingToolsClient.DEFAULT_MODEL
        set(value) = prefs.edit().putString("gemini_model", value.trim()).apply()

    var writingToolsSetupDeclined: Boolean
        get() = prefs.getBoolean("writing_tools_setup_declined", false)
        set(value) = prefs.edit().putBoolean("writing_tools_setup_declined", value).apply()

    /** Show the mic in the bar under the keys and allow dictation. */
    var dictationEnabled: Boolean
        get() = prefs.getBoolean("dictation_enabled", true)
        set(value) = prefs.edit().putBoolean("dictation_enabled", value).apply()

    /** AUTO / OFFLINE (Vosk) / GOOGLE. */
    var dictationEngine: org.iosclone.keyboard.dictation.VoiceDictationEngine.Engine
        get() = runCatching {
            org.iosclone.keyboard.dictation.VoiceDictationEngine.Engine.valueOf(prefs.getString("dictation_engine", "AUTO")!!)
        }.getOrDefault(org.iosclone.keyboard.dictation.VoiceDictationEngine.Engine.AUTO)
        set(value) = prefs.edit().putString("dictation_engine", value.name).apply()

    /** Use Vosk's large high-accuracy model (English, 128 MB) instead of the 40 MB one. */
    var voskHighAccuracy: Boolean
        get() = prefs.getBoolean("vosk_high_accuracy", false)
        set(value) = prefs.edit().putBoolean("vosk_high_accuracy", value).apply()

    /** Show the clipboard button at the right end of the prediction bar. */
    var showClipboardButton: Boolean
        get() = prefs.getBoolean("show_clipboard_button", true)
        set(value) = prefs.edit().putBoolean("show_clipboard_button", value).apply()

    /**
     * Keyboards the user has added (like iOS Settings > Keyboards). With more than one,
     * the globe key appears and tapping it cycles through them.
     */
    var enabledLanguages: List<LanguageLayout>
        get() {
            val raw = prefs.getString("enabled_languages", null)
            val list = raw?.split(',')?.mapNotNull { n -> LanguageLayout.entries.firstOrNull { it.name == n } }
            return if (list.isNullOrEmpty()) listOf(activeLanguage) else list
        }
        set(value) = prefs.edit().putString("enabled_languages", value.distinct().joinToString(",") { it.name }).apply()

    /** NORMAL / LEFT_DOCKED / RIGHT_DOCKED, remembered between sessions like on iOS. */
    var oneHandedMode: org.iosclone.keyboard.layout.OneHandedMode
        get() = runCatching {
            org.iosclone.keyboard.layout.OneHandedMode.valueOf(prefs.getString("one_handed_mode", "NORMAL")!!)
        }.getOrDefault(org.iosclone.keyboard.layout.OneHandedMode.NORMAL)
        set(value) = prefs.edit().putString("one_handed_mode", value.name).apply()

    /** Split keyboard on wide screens (foldables open, tablets, landscape). */
    var splitKeyboard: Boolean
        get() = prefs.getBoolean("split_keyboard", false)
        set(value) = prefs.edit().putBoolean("split_keyboard", value).apply()

    /** Width of the key area, in percent of the screen (wide screens default to ~75%). */
    var keyboardWidthPercent: Int
        get() = prefs.getInt("keyboard_width_percent", 100)
        set(value) = prefs.edit().putInt("keyboard_width_percent", value.coerceIn(50, 100)).apply()

    /** Horizontal position of a narrowed keyboard: -100 = left edge, 0 = centre, 100 = right edge. */
    var keyboardHorizontalBias: Int
        get() = prefs.getInt("keyboard_horizontal_bias", 0)
        set(value) = prefs.edit().putInt("keyboard_horizontal_bias", value.coerceIn(-100, 100)).apply()

    /** How often each emoji was used (for the Frequently Used section). */
    var emojiCounts: Map<String, Int>
        get() = prefs.getString("emoji_counts", "")!!.split('\u0001').mapNotNull {
            val i = it.lastIndexOf('\u0002'); if (i <= 0) null else it.substring(0, i) to (it.substring(i + 1).toIntOrNull() ?: 0)
        }.toMap()
        set(value) = prefs.edit().putString("emoji_counts", value.entries.sortedByDescending { it.value }.take(80)
            .joinToString("\u0001") { "${it.key}\u0002${it.value}" }).apply()

    /** Records an emoji the user sent; returns the Frequently Used order (most used, then most recent). */
    fun recordEmojiUse(emoji: String): List<String> {
        val counts = emojiCounts.toMutableMap()
        counts[emoji] = (counts[emoji] ?: 0) + 1
        emojiCounts = counts
        val recency = (listOf(emoji) + recentEmojis.filter { it != emoji })
        // Frequency first, recency breaks ties and lets new favourites rise quickly.
        val ordered = recency.withIndex().sortedByDescending { (i, e) -> (counts[e] ?: 1) / (1.0 + i * 0.08) }.map { it.value }
        recentEmojis = ordered
        return ordered
    }

    var recentEmojis: List<String>
        get() = prefs.getString("recent_emojis", "")!!.split('\u0001').filter { it.isNotEmpty() }
        set(value) = prefs.edit().putString("recent_emojis", value.take(40).joinToString("\u0001")).apply()
}
