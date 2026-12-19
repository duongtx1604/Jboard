package com.jboard.keyboard.settings

import android.content.Context
import android.content.SharedPreferences
import com.jboard.keyboard.layout.LanguageLayout
import com.jboard.keyboard.theme.ThemeMode

class KeyboardPreferences(context: Context) {

    companion object {
        private val RETIRED_MODELS = setOf("gemini-2.0-flash-lite", "gemini-1.5-flash", "gemini-1.5-flash-8b", "gemini-pro")
        val DEFAULT_TOOLS = listOf("globe", "emoji", "dictation", "clipboard", "float", "settings")
        val DEFAULT_ENABLED_LANGUAGES = listOf(
            LanguageLayout.QWERTY,
            LanguageLayout.VIETNAMESE,
            LanguageLayout.KOREAN
        )
        val ALL_GLOBE_MENU_ITEMS = listOf(
            "languages",
            "settings",
            "one_handed",
            "clipboard",
            "floating",
            "incognito",
            "dictation",
            "top_bar",
            "undo",
            "emoji",
            "text_edit"
        )
        val DEFAULT_GLOBE_MENU_ITEMS = listOf("languages", "settings", "one_handed")
        val ALL_PERIOD_MENU_ITEMS = listOf(
            "punctuation",
            "clipboard",
            "text_edit",
            "numpad",
            "dictation",
            "undo",
            "top_bar",
            "incognito",
            "settings",
            "floating",
            "one_handed",
            "languages"
        )
        val DEFAULT_PERIOD_MENU_ITEMS = listOf(
            "punctuation",
            "clipboard",
            "text_edit",
            "numpad",
            "dictation",
            "undo",
            "top_bar",
            "incognito"
        )
        const val SPACE_SWIPE_LANGUAGE = "language"
        const val SPACE_SWIPE_CURSOR = "cursor"
        const val SPACE_SWIPE_OFF = "off"
        const val VI_INPUT_TELEX = "telex"
        const val VI_INPUT_VNI = "vni"
        const val KO_LAYOUT_2BEOLSIK = "2beolsik"
        const val KO_LAYOUT_CHEONJIIN = "cheonjiin"
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences("jboard_prefs", Context.MODE_PRIVATE)

    var themeMode: ThemeMode
        get() {
            val name = prefs.getString("theme_mode", ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name
            return try { ThemeMode.valueOf(name) } catch (e: Exception) { ThemeMode.SYSTEM }
        }
        set(value) = prefs.edit().putString("theme_mode", value.name).apply()

    /** Optional iOS 26 Liquid Glass look (false = iOS 17-18 Classic default). */
    var liquidGlass: Boolean
        get() = prefs.getBoolean("liquid_glass", false)
        set(value) = prefs.edit().putBoolean("liquid_glass", value).apply()

    var keyboardHeightFactor: Float
        get() = prefs.getFloat("keyboard_height_factor", 1.0f)
        set(value) = prefs.edit().putFloat("keyboard_height_factor", value).apply()

    var bottomSpacingDp: Int
        get() = prefs.getInt("bottom_spacing_dp", 0)
        set(value) = prefs.edit().putInt("bottom_spacing_dp", value).apply()

    /** Extra padding above the top key row when the Top Bar is hidden (prevents rounded corners clipping Q/P). */
    var topSpacingDp: Int
        get() = prefs.getInt("top_spacing_dp", 14)
        set(value) = prefs.edit().putInt("top_spacing_dp", value.coerceIn(0, 32)).apply()

    /** Top corner radius of the keyboard panel in dp (0 = completely square flush with edges, default 26). */
    var topCornerRadiusDp: Int
        get() = prefs.getInt("top_corner_radius_dp", 26)
        set(value) = prefs.edit().putInt("top_corner_radius_dp", value.coerceIn(0, 32)).apply()

    /** Automatically check GitHub releases for updates and download/install them. */
    var autoUpdateEnabled: Boolean
        get() = prefs.getBoolean("auto_update_enabled", false)
        set(value) = prefs.edit().putBoolean("auto_update_enabled", value).apply()

    /** Only auto-download updates on Wi-Fi / unmetered networks. */
    /** Newest version GitHub had at the last check (for the Settings banner), and when that was. */
    var lastKnownLatestVersion: String?
        get() = prefs.getString("last_known_latest_version", null)
        set(value) = prefs.edit().putString("last_known_latest_version", value).apply()

    var lastUpdateCheckAt: Long
        get() = prefs.getLong("last_update_check_at", 0L)
        set(value) = prefs.edit().putLong("last_update_check_at", value).apply()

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

    /** High-confidence spatial adjacent-key autocorrect for Vietnamese & Korean. */
    var viKoSpatialAutocorrectEnabled: Boolean
        get() = prefs.getBoolean("vi_ko_spatial_autocorrect", true)
        set(value) = prefs.edit().putBoolean("vi_ko_spatial_autocorrect", value).apply()

    /** Capitalize the first word of each sentence while typing (like iOS/Gboard). */
    var autoCapitalizationEnabled: Boolean
        get() = prefs.getBoolean("auto_capitalization_enabled", true)
        set(value) = prefs.edit().putBoolean("auto_capitalization_enabled", value).apply()

    var predictiveTextEnabled: Boolean
        get() = prefs.getBoolean("predictive_text_enabled", true)
        set(value) = prefs.edit().putBoolean("predictive_text_enabled", value).apply()

    var gestureTypingEnabled: Boolean
        get() = prefs.getBoolean("gesture_typing_enabled", false)
        set(value) = prefs.edit().putBoolean("gesture_typing_enabled", value).apply()

    var doubleSpacePeriodEnabled: Boolean
        get() = prefs.getBoolean("double_space_period", true)
        set(value) = prefs.edit().putBoolean("double_space_period", value).apply()

    /** Automatically insert a space after punctuation (,.!?;:) typed right after a letter. */
    var autoSpaceAfterPunctuation: Boolean
        get() = prefs.getBoolean("auto_space_after_punctuation", false)
        set(value) = prefs.edit().putBoolean("auto_space_after_punctuation", value).apply()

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

    /** The saved Translate To: a code, "app" (follow App Language), or null if never chosen. */
    val translationTargetChoice: String? get() = prefs.getString("translation_target_lang", null)

    /** Translate From: "auto" (the language being typed) or a code. */
    var translationSourceLang: String
        get() = prefs.getString("translation_source_lang", "auto") ?: "auto"
        set(value) = prefs.edit().putString("translation_source_lang", value).apply()

    /** The mic key becomes a Translate key (Translate on). Off = iOS. */
    var translateKey: Boolean
        get() = prefs.getBoolean("translate_key", false)
        set(value) = prefs.edit().putBoolean("translate_key", value).apply()

    var writingToolsEnabled: Boolean
        get() = prefs.getBoolean("writing_tools_enabled", false)
        set(value) = prefs.edit().putBoolean("writing_tools_enabled", value).apply()

    var dictationAutoPunctuation: Boolean
        get() = prefs.getBoolean("dictation_auto_punctuation", true)
        set(value) = prefs.edit().putBoolean("dictation_auto_punctuation", value).apply()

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

    /**
     * Tools Key (1.6.0, off by default): with Keys Below the Keyboard off, one ⋮ key replaces the
     * globe, emoji and mic in the bottom row; it opens a small glass bar with all of them.
     */
    var toolsKey: Boolean
        get() = prefs.getBoolean("tools_key", false)
        set(value) = prefs.edit().putBoolean("tools_key", value).apply()

    /** Floating keyboard: a smaller keyboard you can drag anywhere on the screen. */
    var floatingKeyboard: Boolean
        get() = prefs.getBoolean("floating_keyboard", false)
        set(value) = prefs.edit().putBoolean("floating_keyboard", value).apply()

    /** Floating keyboard width, % of the screen width. */
    var floatingWidthPercent: Int
        get() = prefs.getInt("floating_width_percent", 92)
        set(value) = prefs.edit().putInt("floating_width_percent", value.coerceIn(55, 100)).apply()

    /** Where the floating keyboard sits: 0 = left edge … 1 = right edge. */
    var floatingX: Float
        get() = prefs.getFloat("floating_x", 0.5f)
        set(value) = prefs.edit().putFloat("floating_x", value.coerceIn(0f, 1f)).apply()

    /** Floating keyboard's distance from the bottom of the screen, in dp. */
    var floatingBottomDp: Int
        get() = prefs.getInt("floating_bottom_dp", 96)
        set(value) = prefs.edit().putInt("floating_bottom_dp", value.coerceAtLeast(0)).apply()

    /** How long to hold a key before its accents / numbers / trackpad appear, in ms. */
    var longPressDelayMs: Int
        get() = prefs.getInt("long_press_delay_ms", 450)
        set(value) = prefs.edit().putInt("long_press_delay_ms", value.coerceIn(100, 900)).apply()

    /** Draw the trail behind your finger while glide typing. */
    var showGlideTrail: Boolean
        get() = prefs.getBoolean("show_glide_trail", true)
        set(value) = prefs.edit().putBoolean("show_glide_trail", value).apply()

    /** Customize Keys › Long-Press Characters: key id ("e") → extra characters ("€£"). */
    var customLongPress: Map<String, String>
        get() = try {
            val o = org.json.JSONObject(prefs.getString("custom_long_press", "{}") ?: "{}")
            o.keys().asSequence().associateWith { o.getString(it) }
        } catch (_: Exception) { emptyMap() }
        set(value) = prefs.edit().putString("custom_long_press",
            org.json.JSONObject(value.filterValues { it.isNotEmpty() }).toString()).apply()

    /** App Language: "system" (the phone's language when the app has it) or a code like "fr". */
    var appLanguage: String
        get() = prefs.getString("app_language", "system") ?: "system"
        set(value) = prefs.edit().putString("app_language", value).apply()

    /**
     * Picking an App Language also switches the keyboard to that language (added to the
     * front of the Keyboards list, the others kept). Changing keyboards afterwards stays
     * independent of the app language.
     */
    /**
     * First setup: the keyboard starts in the phone's (or app's) language instead of always
     * English, e.g. AZERTY on a French phone. Runs once, and only if the user never picked
     * keyboards themselves.
     */
    fun setUpKeyboardLanguageOnce() {
        if (prefs.getBoolean("keyboard_language_set_up", false)) return
        if (!prefs.contains("enabled_languages") && !prefs.contains("active_language"))
            followAppLanguage(com.jboard.keyboard.i18n.I18n.resolve(appLanguage))
        prefs.edit().putBoolean("keyboard_language_set_up", true).apply()
    }

    fun followAppLanguage(code: String) {
        val layout = LanguageLayout.fromLocale(code)
        enabledLanguages = listOf(layout) + enabledLanguages.filter { it != layout }
        activeLanguage = layout
    }

    /**
     * Space Below the Keys (Size & Position): how much of the empty chin under the space-bar
     * row to keep, 100 = normal, 0 = the keys sit right at the bottom edge. It shrinks the
     * empty strip under the keys and, with gesture navigation, the gesture-bar area too.
     * (1.5.6 test builds had an on/off "Use the Space Below": on means 0 here.)
     */
    var spaceBelowPercent: Int
        get() = if (prefs.contains("space_below_percent")) prefs.getInt("space_below_percent", 100)
            else if (prefs.getBoolean("use_space_below", false)) 0 else 100
        set(value) = prefs.edit().putInt("space_below_percent", value.coerceIn(0, 100)).apply()

    /** Drag left from ⌫ to select whole words, release to delete them. */
    var swipeToDeleteWords: Boolean
        get() = prefs.getBoolean("swipe_delete_words", true)
        set(value) = prefs.edit().putBoolean("swipe_delete_words", value).apply()

    /** What swiping horizontally along the space bar does: "language", "cursor", or "off". */
    var spaceSwipeAction: String
        get() {
            val saved = prefs.getString("space_swipe_action", null)
            return when (saved) {
                SPACE_SWIPE_LANGUAGE, SPACE_SWIPE_CURSOR, SPACE_SWIPE_OFF -> saved
                else -> if (prefs.getBoolean("space_swipe_cursor", true)) SPACE_SWIPE_CURSOR else SPACE_SWIPE_LANGUAGE
            }
        }
        set(value) {
            val normalized = when (value) {
                SPACE_SWIPE_LANGUAGE, SPACE_SWIPE_CURSOR, SPACE_SWIPE_OFF -> value
                else -> SPACE_SWIPE_LANGUAGE
            }
            prefs.edit()
                .putString("space_swipe_action", normalized)
                .putBoolean("space_swipe_cursor", normalized == SPACE_SWIPE_CURSOR)
                .apply()
        }

    /** Swipe along the space bar to move the cursor straight away (no hold). */
    var spaceSwipeCursor: Boolean
        get() = spaceSwipeAction == SPACE_SWIPE_CURSOR
        set(value) {
            prefs.edit()
                .putBoolean("space_swipe_cursor", value)
                .putString("space_swipe_action", if (value) SPACE_SWIPE_CURSOR else SPACE_SWIPE_LANGUAGE)
                .apply()
        }

    /** Hold a top-row letter for its number (1–0), with small hints on the keys. */
    var longPressNumbers: Boolean
        get() = prefs.getBoolean("long_press_numbers", false)
        set(value) = prefs.edit().putBoolean("long_press_numbers", value).apply()

    /** Microphone key in the bar under the keys (dictation stays available from the menu when hidden). */
    var showMicKey: Boolean
        get() = prefs.getBoolean("show_mic_key", true)
        set(value) {
            ensureTopBarSlotsMigrated()
            prefs.edit().putBoolean("show_mic_key", value).apply()
            syncSlotFromLegacyToggle(TopBarSlotCatalog.LEFT_OUTER, TopBarSlotCatalog.ACTION_DICTATION, value)
        }

    /**
     * Emoji key next to 123 in the bottom row instead of the bar under the keys. Until the user
     * picks, it follows iOS: in the row with two or more keyboards (the globe takes the corner),
     * under the keys with one.
     */
    var emojiKeyInRow: Boolean
        get() {
            // 1.5.8 and before always put it in the row with 2+ keyboards, whatever this said:
            // forget a value saved then, so nobody's keyboard changes on update.
            if (!prefs.getBoolean("emoji_row_v160", false)) {
                val e = prefs.edit().putBoolean("emoji_row_v160", true)
                if (enabledLanguages.size > 1) e.remove("emoji_key_in_row")
                e.apply()
            }
            return if (prefs.contains("emoji_key_in_row")) prefs.getBoolean("emoji_key_in_row", false) else enabledLanguages.size > 1
        }
        set(value) = prefs.edit().putBoolean("emoji_row_v160", true).putBoolean("emoji_key_in_row", value).apply()

    /** Key size as in 1.5.6 and before: narrower keys with more space between them. */
    var originalKeySize: Boolean
        get() = prefs.getBoolean("original_key_size", false)
        set(value) = prefs.edit().putBoolean("original_key_size", value).apply()

    /** Blue accents like classic iOS instead of graphite (action key, Translate, Writing Tools, trail). */
    var blueAccents: Boolean
        get() = prefs.getBoolean("blue_accents", false)
        set(value) = prefs.edit().putBoolean("blue_accents", value).apply()

    /** Key sounds: "ios" (built-in) or a pack: soft, typewriter, mechanical, bubble. */
    var soundPack: String
        get() = prefs.getString("sound_pack", "ios") ?: "ios"
        set(value) = prefs.edit().putString("sound_pack", value).apply()

    /** Vibration: "ios", "crisp", "soft", "strong" or "double". */
    var hapticPattern: String
        get() = prefs.getString("haptic_pattern", "ios") ?: "ios"
        set(value) = prefs.edit().putString("haptic_pattern", value).apply()

    /** Vibration Pattern "Custom": pulse length, 4–60 ms. */
    var hapticCustomMs: Int
        get() = prefs.getInt("haptic_custom_ms", 14)
        set(value) = prefs.edit().putInt("haptic_custom_ms", value.coerceIn(4, 60)).apply()

    /** What a key does when pressed: "ios" (letter preview only), "bounce" or "glow". */
    var keyPressAnimation: String
        get() = prefs.getString("key_press_animation", "ios") ?: "ios"
        set(value) = prefs.edit().putString("key_press_animation", value).apply()

    /** Swipe left / right across the prediction bar = undo / redo. Off = iOS. */
    var swipeUndoRedo: Boolean
        get() = prefs.getBoolean("swipe_undo_redo", false)
        set(value) = prefs.edit().putBoolean("swipe_undo_redo", value).apply()

    /** Trackpad with text selected drags the selected text (no copy or cut). Off = iOS. */
    var dragSelectedText: Boolean
        get() = prefs.getBoolean("drag_selected_text", false)
        set(value) = prefs.edit().putBoolean("drag_selected_text", value).apply()

    /** off / slow / normal (iOS) / fast. */
    var animationSpeed: String
        get() = prefs.getString("animation_speed", "normal") ?: "normal"
        set(value) = prefs.edit().putString("animation_speed", value).apply()

    /** Key label font: system (iOS-like default), light, medium, bold, condensed, serif, mono, rounded. */
    var keyFont: String
        get() = prefs.getString("key_font", "system") ?: "system"
        set(value) = prefs.edit().putString("key_font", value).apply()

    /** A comma key left of the space bar (letters page). */
    var showCommaKey: Boolean
        get() = prefs.getBoolean("show_comma_key", false)
        set(value) = prefs.edit().putBoolean("show_comma_key", value).apply()

    /** iOS emoji font inside the keyboard (used once downloaded). */
    var iosEmojiFont: Boolean
        get() = prefs.getBoolean("ios_emoji_font", true)
        set(value) = prefs.edit().putBoolean("ios_emoji_font", value).apply()

    /** 1.6.0 first-run: "" = not decided yet, "fresh" (setup popup shown) or "upgrade". */
    var setupV160: String
        get() = prefs.getString("setup_v160", "") ?: ""
        set(value) = prefs.edit().putString("setup_v160", value).apply()

    /** Any setting stored before (an update from 1.5.x rather than a new install). */
    fun hasEarlierSettings(): Boolean = prefs.all.keys.any { it != "setup_v160" && !it.endsWith("_v160") }

    /** Gboard-style ?123 / =\< pages instead of the iOS 123 / #+= ones. Off = iOS. */
    var gboardSymbols: Boolean
        get() = prefs.getBoolean("gboard_symbols", false)
        set(value) = prefs.edit().putBoolean("gboard_symbols", value).apply()

    var showPeriodKey: Boolean
        get() = prefs.getBoolean("show_period_key", false)
        set(value) = prefs.edit().putBoolean("show_period_key", value).apply()

    var geminiApiKey: String
        get() = prefs.getString("gemini_api_key", "") ?: ""
        set(value) = prefs.edit().putString("gemini_api_key", value.trim()).apply()

    /** Writing Tools service: "gemini" (Google Gemini) or "custom" (any OpenAI-compatible server). */
    var aiProvider: String
        get() = prefs.getString("ai_provider", "gemini") ?: "gemini"
        set(value) = prefs.edit().putString("ai_provider", value).apply()

    /** Your own AI service: base URL up to /v1 (OpenAI, OpenRouter, Groq, LM Studio, Ollama…). */
    var customAiBaseUrl: String
        get() = prefs.getString("custom_ai_base_url", "") ?: ""
        set(value) = prefs.edit().putString("custom_ai_base_url", value.trim().trimEnd('/')).apply()

    var customAiModel: String
        get() = prefs.getString("custom_ai_model", "") ?: ""
        set(value) = prefs.edit().putString("custom_ai_model", value.trim()).apply()

    /** Optional (local servers usually need none). */
    var customAiKey: String
        get() = prefs.getString("custom_ai_key", "") ?: ""
        set(value) = prefs.edit().putString("custom_ai_key", value.trim()).apply()

    /** Writing Tools has a service it can use. */
    /** Keys remapped to type something else: key id ("q") → what it types ("@"). */
    var keyRemap: Map<String, String>
        get() = try {
            val o = org.json.JSONObject(prefs.getString("key_remap", "{}") ?: "{}")
            o.keys().asSequence().associateWith { o.getString(it) }.filterValues { it.isNotBlank() }
        } catch (_: Exception) { emptyMap() }
        set(value) = prefs.edit().putString("key_remap", org.json.JSONObject(value.filterValues { it.isNotBlank() }).toString()).apply()

    /** Layout Editor: your own letter arrangement for a keyboard (rows of letters), or null for the standard one. */
    fun customLetterRows(language: com.jboard.keyboard.layout.LanguageLayout): List<String>? =
        prefs.getString("layout_rows_" + language.name, null)?.split('|')?.takeIf { it.isNotEmpty() }

    fun setCustomLetterRows(language: com.jboard.keyboard.layout.LanguageLayout, rows: List<String>?) {
        if (rows == null) prefs.edit().remove("layout_rows_" + language.name).apply()
        else prefs.edit().putString("layout_rows_" + language.name, rows.joinToString("|")).apply()
    }

    /** Your own row of symbols at the top of the #+= page (up to 10). */
    var customSymbols: String
        get() = prefs.getString("custom_symbols", "") ?: ""
        set(value) = prefs.edit().putString("custom_symbols", value.replace(" ", "")).apply()

    /** Which ready-made service "Your Own" was set up from (AiPresets id). */
    var aiPreset: String
        get() = prefs.getString("ai_preset", "other") ?: "other"
        set(value) = prefs.edit().putString("ai_preset", value).apply()

    val aiConfigured: Boolean get() = if (aiProvider == "custom") customAiBaseUrl.isNotBlank() && customAiModel.isNotBlank() else geminiApiKey.isNotBlank()

    var geminiModel: String
        get() = prefs.getString("gemini_model", null)?.takeIf { it.isNotBlank() && it !in RETIRED_MODELS }
            ?: com.jboard.keyboard.writingtools.GeminiWritingToolsClient.DEFAULT_MODEL
        set(value) = prefs.edit().putString("gemini_model", value.trim()).apply()

    var writingToolsSetupDeclined: Boolean
        get() = prefs.getBoolean("writing_tools_setup_declined", false)
        set(value) = prefs.edit().putBoolean("writing_tools_setup_declined", value).apply()

    /** Show the mic in the bar under the keys and allow dictation. */
    var dictationEnabled: Boolean
        get() = prefs.getBoolean("dictation_enabled", true)
        set(value) = prefs.edit().putBoolean("dictation_enabled", value).apply()

    /** AUTO / OFFLINE (Vosk) / GOOGLE. */
    var dictationEngine: com.jboard.keyboard.dictation.VoiceDictationEngine.Engine
        get() = runCatching {
            com.jboard.keyboard.dictation.VoiceDictationEngine.Engine.valueOf(prefs.getString("dictation_engine", "AUTO")!!)
        }.getOrDefault(com.jboard.keyboard.dictation.VoiceDictationEngine.Engine.AUTO)
        set(value) = prefs.edit().putString("dictation_engine", value.name).apply()

    /** Use Vosk's large high-accuracy model (English, 128 MB) instead of the 40 MB one. */
    var voskHighAccuracy: Boolean
        get() = prefs.getBoolean("vosk_high_accuracy", false)
        set(value) = prefs.edit().putBoolean("vosk_high_accuracy", value).apply()

    /** Show the clipboard button at the right end of the prediction bar. */
    var showClipboardButton: Boolean
        get() = prefs.getBoolean("show_clipboard_button", true)
        set(value) {
            ensureTopBarSlotsMigrated()
            prefs.edit().putBoolean("show_clipboard_button", value).apply()
            syncSlotFromLegacyToggle(TopBarSlotCatalog.RIGHT_OUTER, TopBarSlotCatalog.ACTION_CLIPBOARD, value)
        }

    /**
     * Keyboards the user has added (like iOS Settings > Keyboards). With more than one,
     * the globe key appears and tapping it cycles through them.
     */
    var enabledLanguages: List<LanguageLayout>
        get() {
            val raw = prefs.getString("enabled_languages", null)
            val list = raw?.split(',')?.mapNotNull { n -> LanguageLayout.entries.firstOrNull { it.name == n } }
            if (!list.isNullOrEmpty()) return list
            val active = activeLanguage
            return if (active in DEFAULT_ENABLED_LANGUAGES) DEFAULT_ENABLED_LANGUAGES
            else listOf(active) + DEFAULT_ENABLED_LANGUAGES
        }
        set(value) = prefs.edit().putString("enabled_languages", value.distinct().joinToString(",") { it.name }).apply()

    /** NORMAL / LEFT_DOCKED / RIGHT_DOCKED, remembered between sessions like on iOS. */
    var oneHandedMode: com.jboard.keyboard.layout.OneHandedMode
        get() = runCatching {
            com.jboard.keyboard.layout.OneHandedMode.valueOf(prefs.getString("one_handed_mode", "NORMAL")!!)
        }.getOrDefault(com.jboard.keyboard.layout.OneHandedMode.NORMAL)
        set(value) = prefs.edit().putString("one_handed_mode", value.name).apply()

    /** Split keyboard on wide screens (foldables open, tablets, landscape). */
    var splitKeyboard: Boolean
        get() = prefs.getBoolean("split_keyboard", false)
        set(value) = prefs.edit().putBoolean("split_keyboard", value).apply()

    /** Width of the key area, in percent of the screen (wide screens default to ~75%). */
    var keyboardWidthPercent: Int
        get() = prefs.getInt("keyboard_width_percent", 100)
        set(value) = prefs.edit().putInt("keyboard_width_percent", value.coerceIn(50, 100)).putBoolean("keyboard_width_manual", true).apply()

    /**
     * False until the user moves the Width slider: on wide screens (foldables, tablets,
     * landscape) the keyboard then narrows itself to a comfortable width ("Auto"). Once the
     * user picks a width, 100% means really full width.
     */
    val keyboardWidthManual: Boolean get() = prefs.getBoolean("keyboard_width_manual", false)

    fun resetKeyboardWidth() = prefs.edit().putInt("keyboard_width_percent", 100).putBoolean("keyboard_width_manual", false).apply()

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

    // ---- 1.6.3: HeliBoard-style extras (all off / unchanged by default) ----

    /** Incognito: nothing typed is learned (words, next-word history, emoji history). */
    var incognitoMode: Boolean
        get() = prefs.getBoolean("incognito_mode", false)
        set(value) = prefs.edit().putBoolean("incognito_mode", value).apply()

    /** Go incognito by itself in fields that ask for it (private browser tabs and similar). */
    var autoIncognito: Boolean
        get() = prefs.getBoolean("auto_incognito", true)
        set(value) = prefs.edit().putBoolean("auto_incognito", value).apply()

    /** Link and email fields get "/" "@" and ".com" keys like iOS. */
    var webKeys: Boolean
        get() = prefs.getBoolean("web_keys", true)
        set(value) = prefs.edit().putBoolean("web_keys", value).apply()

    /** The tools in the ⋮ bar, in order (ToolIds). */
    var toolbarTools: List<String>
        get() = prefs.getString("toolbar_tools", null)?.split(',')?.filter { it.isNotBlank() } ?: DEFAULT_TOOLS
        set(value) = prefs.edit().putString("toolbar_tools", value.distinct().joinToString(",")).apply()

    /** Ordered items shown in the Globe long-press menu (IDs from [ALL_GLOBE_MENU_ITEMS]). */
    var globeMenuItems: List<String>
        get() {
            val raw = prefs.getString("globe_menu_items", null) ?: return DEFAULT_GLOBE_MENU_ITEMS
            return raw.split(',')
                .map { it.trim() }
                .filter { it in ALL_GLOBE_MENU_ITEMS }
                .distinct()
                .ifEmpty { listOf("languages") }
        }
        set(value) {
            val cleaned = value
                .map { it.trim() }
                .filter { it in ALL_GLOBE_MENU_ITEMS }
                .distinct()
                .ifEmpty { listOf("languages") }
            prefs.edit().putString("globe_menu_items", cleaned.joinToString(",")).apply()
        }

    /** Ordered items shown in the Period (.) long-press menu (IDs from [ALL_PERIOD_MENU_ITEMS]). */
    var periodMenuItems: List<String>
        get() {
            val raw = prefs.getString("period_menu_items", null) ?: return DEFAULT_PERIOD_MENU_ITEMS
            return raw.split(',')
                .map { it.trim() }
                .filter { it in ALL_PERIOD_MENU_ITEMS }
                .distinct()
                .ifEmpty { listOf("punctuation") }
        }
        set(value) {
            val cleaned = value
                .map { it.trim() }
                .filter { it in ALL_PERIOD_MENU_ITEMS }
                .distinct()
                .ifEmpty { listOf("punctuation") }
            prefs.edit().putString("period_menu_items", cleaned.joinToString(",")).apply()
        }

    /** A ⋮ button in the prediction bar that opens the tools bar. */
    var toolsButtonInBar: Boolean
        get() = prefs.getBoolean("tools_button_in_bar", false)
        set(value) {
            ensureTopBarSlotsMigrated()
            prefs.edit().putBoolean("tools_button_in_bar", value).apply()
            syncSlotFromLegacyToggle(TopBarSlotCatalog.RIGHT_INNER, TopBarSlotCatalog.ACTION_TOOLS, value)
        }

    /** Clipboard items older than this many minutes are removed (pinned stay). 0 = never. */
    var clipboardExpiryMinutes: Int
        get() = prefs.getInt("clipboard_expiry_minutes", 60)
        set(value) = prefs.edit().putInt("clipboard_expiry_minutes", value.coerceAtLeast(0)).apply()

    /** Your own text on the space bar (empty = none, like iOS). */
    var spaceBarText: String
        get() = prefs.getString("space_bar_text", "") ?: ""
        set(value) = prefs.edit().putString("space_bar_text", value.take(24)).apply()

    /** Keyboard height in landscape, as a factor; 0 = same as portrait. */
    var landscapeHeightFactor: Float
        get() = prefs.getFloat("landscape_height_factor", 0f)
        set(value) = prefs.edit().putFloat("landscape_height_factor", if (value <= 0f) 0f else value.coerceIn(0.5f, 1.4f)).apply()

    /** Keyboard width in landscape (50..100 %); 0 = same as portrait. */
    var landscapeWidthPercent: Int
        get() = prefs.getInt("landscape_width_percent", 0)
        set(value) = prefs.edit().putInt("landscape_width_percent", if (value <= 0) 0 else value.coerceIn(50, 100)).apply()

    /** Horizontal alignment in landscape (-100 left .. 0 center .. +100 right); -101 = same as portrait. */
    var landscapeHorizontalBias: Int
        get() = prefs.getInt("landscape_horizontal_bias", -101)
        set(value) = prefs.edit().putInt("landscape_horizontal_bias", if (value < -100) -101 else value.coerceIn(-100, 100)).apply()

    /** Extra empty space at the left and right of the keys, in dp. */
    var sidePaddingDp: Int
        get() = prefs.getInt("side_padding_dp", 0)
        set(value) = prefs.edit().putInt("side_padding_dp", value.coerceIn(0, 60)).apply()

    /** Same in landscape; -1 = same as portrait. */
    var landscapeSidePaddingDp: Int
        get() = prefs.getInt("landscape_side_padding_dp", -1)
        set(value) = prefs.edit().putInt("landscape_side_padding_dp", value.coerceIn(-1, 160)).apply()

    /** Bottom spacing in landscape (dp); -1 = same as portrait. */
    var landscapeBottomSpacingDp: Int
        get() = prefs.getInt("landscape_bottom_spacing_dp", -1)
        set(value) = prefs.edit().putInt("landscape_bottom_spacing_dp", value.coerceIn(-1, 60)).apply()

    /** Top padding when Top Bar is hidden in landscape (dp); -1 = same as portrait. */
    var landscapeTopSpacingDp: Int
        get() = prefs.getInt("landscape_top_spacing_dp", -1)
        set(value) = prefs.edit().putInt("landscape_top_spacing_dp", value.coerceIn(-1, 24)).apply()

    /** Floating keyboard width in landscape (45..95 %). */
    var landscapeFloatingWidthPercent: Int
        get() = prefs.getInt("landscape_floating_width_percent", 60)
        set(value) = prefs.edit().putInt("landscape_floating_width_percent", value.coerceIn(45, 95)).apply()

    /** Floating keyboard horizontal position in landscape (0..1). */
    var landscapeFloatingX: Float
        get() = prefs.getFloat("landscape_floating_x", 0.5f)
        set(value) = prefs.edit().putFloat("landscape_floating_x", value.coerceIn(0f, 1f)).apply()

    /** Floating keyboard bottom offset in landscape (dp). */
    var landscapeFloatingBottomDp: Int
        get() = prefs.getInt("landscape_floating_bottom_dp", 18)
        set(value) = prefs.edit().putInt("landscape_floating_bottom_dp", value.coerceIn(0, 400)).apply()

    /** Floating keyboard opacity (55..100 %; Samsung-style translucent floating keyboard). */
    var floatingAlphaPercent: Int
        get() = prefs.getInt("floating_alpha_percent", 100)
        set(value) = prefs.edit().putInt("floating_alpha_percent", value.coerceIn(55, 100)).apply()

    /** Center thumb gap for Split Keyboard (10..40 % of usable width). */
    var splitGapPercent: Int
        get() = prefs.getInt("split_gap_percent", 24)
        set(value) = prefs.edit().putInt("split_gap_percent", value.coerceIn(10, 40)).apply()

    /** Allow Split Keyboard in wide phone landscape (screenWidthDp >= 600) in addition to tablets/foldables. */
    var splitInLandscape: Boolean
        get() = prefs.getBoolean("split_in_landscape", true)
        set(value) = prefs.edit().putBoolean("split_in_landscape", value).apply()

    /** One-handed docked keyboard width (70..92 % of key area). */
    var oneHandedWidthPercent: Int
        get() = prefs.getInt("one_handed_width_percent", 84)
        set(value) = prefs.edit().putInt("one_handed_width_percent", value.coerceIn(70, 92)).apply()

    /** How much the background image is dimmed, 0..80 %. */
    var backgroundDim: Int
        get() = prefs.getInt("background_dim", 25)
        set(value) = prefs.edit().putInt("background_dim", value.coerceIn(0, 80)).apply()

    /** Bumped whenever a background image changes, so the keyboard reloads it. */
    var backgroundStamp: Long
        get() = prefs.getLong("background_stamp", 0L)
        set(value) = prefs.edit().putLong("background_stamp", value).apply()

    /** Small symbol hints on letter keys, held for that symbol (Gboard style). */
    var symbolHints: Boolean
        get() = prefs.getBoolean("symbol_hints", false)
        set(value) = prefs.edit().putBoolean("symbol_hints", value).apply()

    /** Customize Keys › Hint: key id ("q") → the one character shown and typed on hold. */
    var customHints: Map<String, String>
        get() = try {
            val o = org.json.JSONObject(prefs.getString("custom_hints", "{}") ?: "{}")
            o.keys().asSequence().associateWith { o.getString(it) }.filterValues { it.isNotEmpty() }
        } catch (_: Exception) { emptyMap() }
        set(value) = prefs.edit().putString("custom_hints", org.json.JSONObject(value.filterValues { it.isNotEmpty() }).toString()).apply()

    /** Order of a key's hold popup: "hint" (number/symbol first), "accents" (accents first) or "mine" (your characters first). */
    var popupOrder: String
        get() = prefs.getString("popup_order", "hint") ?: "hint"
        set(value) = prefs.edit().putString("popup_order", value).apply()

    /** Modern iOS Vietnamese tone placement (hoà, thuỷ) when true; classic (hòa, thủy) when false. */
    var viModernIosTone: Boolean
        get() = prefs.getBoolean("vi_modern_ios_tone", true)
        set(value) = prefs.edit().putBoolean("vi_modern_ios_tone", value).apply()

    /** Hold ㅂㅈㄷㄱㅅㅐㅔ on Korean 2-beolsik to type ㅃㅉㄸㄲㅆㅒㅖ (with corner hints). */
    var koreanLongPressTense: Boolean
        get() = prefs.getBoolean("korean_long_press_tense", true)
        set(value) = prefs.edit().putBoolean("korean_long_press_tense", value).apply()

    /** Double-tap a bare Korean consonant (ㅂㅈㄷㄱㅅ) within 320 ms to convert it to tense (ㅃㅉㄸㄲㅆ). */
    var koreanDoubleTapTense: Boolean
        get() = prefs.getBoolean("korean_double_tap_tense", false)
        set(value) = prefs.edit().putBoolean("korean_double_tap_tense", value).apply()

    /** Alias for [koreanDoubleTapTense]: double-tap a bare Korean consonant (ㅂㅈㄷㄱㅅ) to type tense (ㅃㅉㄸㄲㅆ). */
    var koDoubleTapTense: Boolean
        get() = koreanDoubleTapTense
        set(value) {
            koreanDoubleTapTense = value
        }

    /** Show Korean Hanja (漢字) conversion suggestions in the suggestion strip. */
    var koHanjaSuggestions: Boolean
        get() = prefs.getBoolean("ko_hanja_suggestions", true)
        set(value) = prefs.edit().putBoolean("ko_hanja_suggestions", value).apply()

    /** Invisible dynamic hit-target expansion toward likely next keys. */
    var dynamicHitTarget: Boolean
        get() = prefs.getBoolean("dynamic_hit_target", true)
        set(value) = prefs.edit().putBoolean("dynamic_hit_target", value).apply()

    /** Adaptive per-key touch centroid offset learning. */
    var adaptiveTouchOffset: Boolean
        get() = prefs.getBoolean("adaptive_touch_offset", true)
        set(value) = prefs.edit().putBoolean("adaptive_touch_offset", value).apply()

    /** Show the top bar above the keys (suggestions, mic, clipboard, tools). When off, hides the bar cleanly except temporarily while holding a key for accents. */
    var showTopBar: Boolean
        get() = prefs.getBoolean("show_top_bar", true)
        set(value) = prefs.edit().putBoolean("show_top_bar", value).apply()

    // ---- Top Bar 4-Corner Configurable Slots ----

    private fun ensureTopBarSlotsMigrated() {
        val hasAnySlot =
            prefs.contains("top_bar_slot_left_outer") ||
            prefs.contains("top_bar_slot_left_inner") ||
            prefs.contains("top_bar_slot_right_inner") ||
            prefs.contains("top_bar_slot_right_outer")
        if (prefs.getBoolean("top_bar_slots_v1", false) && hasAnySlot) return
        val leftOuter = if (prefs.contains("top_bar_slot_left_outer")) {
            TopBarSlotCatalog.normalizeAction(prefs.getString("top_bar_slot_left_outer", TopBarSlotCatalog.ACTION_NONE))
        } else if (prefs.getBoolean("show_mic_key", true)) {
            TopBarSlotCatalog.ACTION_DICTATION
        } else {
            TopBarSlotCatalog.ACTION_NONE
        }
        val leftInner = if (prefs.contains("top_bar_slot_left_inner")) {
            TopBarSlotCatalog.normalizeAction(prefs.getString("top_bar_slot_left_inner", TopBarSlotCatalog.ACTION_NONE))
        } else {
            TopBarSlotCatalog.ACTION_NONE
        }
        val rightInner = if (prefs.contains("top_bar_slot_right_inner")) {
            TopBarSlotCatalog.normalizeAction(prefs.getString("top_bar_slot_right_inner", TopBarSlotCatalog.ACTION_NONE))
        } else if (prefs.getBoolean("tools_button_in_bar", false)) {
            TopBarSlotCatalog.ACTION_TOOLS
        } else {
            TopBarSlotCatalog.ACTION_NONE
        }
        val rightOuter = if (prefs.contains("top_bar_slot_right_outer")) {
            TopBarSlotCatalog.normalizeAction(prefs.getString("top_bar_slot_right_outer", TopBarSlotCatalog.ACTION_NONE))
        } else if (prefs.getBoolean("show_clipboard_button", true)) {
            TopBarSlotCatalog.ACTION_CLIPBOARD
        } else {
            TopBarSlotCatalog.ACTION_NONE
        }
        val migrated = listOf(leftOuter, leftInner, rightInner, rightOuter)
        val editor = prefs.edit()
            .putString("top_bar_slot_left_outer", leftOuter)
            .putString("top_bar_slot_left_inner", leftInner)
            .putString("top_bar_slot_right_inner", rightInner)
            .putString("top_bar_slot_right_outer", rightOuter)
            .putBoolean("top_bar_slots_v1", true)
        if (hasAnySlot) {
            syncLegacyTopBarPrefsFromSlots(migrated, editor)
        }
        editor.apply()
    }

    private fun syncLegacyTopBarPrefsFromSlots(slots: List<String>, editor: SharedPreferences.Editor) {
        editor
            .putBoolean("show_mic_key", TopBarSlotCatalog.ACTION_DICTATION in slots)
            .putBoolean("tools_button_in_bar", TopBarSlotCatalog.ACTION_TOOLS in slots)
            .putBoolean("show_clipboard_button", TopBarSlotCatalog.ACTION_CLIPBOARD in slots)
    }

    private fun writeTopBarSlots(slots: List<String>) {
        val normalized = List(TopBarSlotCatalog.SLOT_COUNT) { i ->
            TopBarSlotCatalog.normalizeAction(slots.getOrNull(i))
        }
        val editor = prefs.edit()
            .putString("top_bar_slot_left_outer", normalized[TopBarSlotCatalog.LEFT_OUTER])
            .putString("top_bar_slot_left_inner", normalized[TopBarSlotCatalog.LEFT_INNER])
            .putString("top_bar_slot_right_inner", normalized[TopBarSlotCatalog.RIGHT_INNER])
            .putString("top_bar_slot_right_outer", normalized[TopBarSlotCatalog.RIGHT_OUTER])
            .putBoolean("top_bar_slots_v1", true)
        syncLegacyTopBarPrefsFromSlots(normalized, editor)
        editor.apply()
    }

    private fun syncSlotFromLegacyToggle(defaultSlotIndex: Int, actionId: String, enabled: Boolean) {
        val current = topBarSlots.toMutableList()
        if (enabled) {
            if (actionId !in current) {
                val updated = TopBarSlotCatalog.assignSlotWithSwap(current, defaultSlotIndex, actionId)
                writeTopBarSlots(updated)
            }
        } else {
            var changed = false
            for (i in current.indices) {
                if (current[i] == actionId) {
                    current[i] = TopBarSlotCatalog.ACTION_NONE
                    changed = true
                }
            }
            if (changed) {
                writeTopBarSlots(current)
            }
        }
    }

    var topBarSlotLeftOuter: String
        get() {
            ensureTopBarSlotsMigrated()
            return TopBarSlotCatalog.normalizeAction(prefs.getString("top_bar_slot_left_outer", TopBarSlotCatalog.ACTION_NONE))
        }
        set(value) {
            val updated = topBarSlots.toMutableList()
            updated[TopBarSlotCatalog.LEFT_OUTER] = TopBarSlotCatalog.normalizeAction(value)
            writeTopBarSlots(updated)
        }

    var topBarSlotLeftInner: String
        get() {
            ensureTopBarSlotsMigrated()
            return TopBarSlotCatalog.normalizeAction(prefs.getString("top_bar_slot_left_inner", TopBarSlotCatalog.ACTION_NONE))
        }
        set(value) {
            val updated = topBarSlots.toMutableList()
            updated[TopBarSlotCatalog.LEFT_INNER] = TopBarSlotCatalog.normalizeAction(value)
            writeTopBarSlots(updated)
        }

    var topBarSlotRightInner: String
        get() {
            ensureTopBarSlotsMigrated()
            return TopBarSlotCatalog.normalizeAction(prefs.getString("top_bar_slot_right_inner", TopBarSlotCatalog.ACTION_NONE))
        }
        set(value) {
            val updated = topBarSlots.toMutableList()
            updated[TopBarSlotCatalog.RIGHT_INNER] = TopBarSlotCatalog.normalizeAction(value)
            writeTopBarSlots(updated)
        }

    var topBarSlotRightOuter: String
        get() {
            ensureTopBarSlotsMigrated()
            return TopBarSlotCatalog.normalizeAction(prefs.getString("top_bar_slot_right_outer", TopBarSlotCatalog.ACTION_NONE))
        }
        set(value) {
            val updated = topBarSlots.toMutableList()
            updated[TopBarSlotCatalog.RIGHT_OUTER] = TopBarSlotCatalog.normalizeAction(value)
            writeTopBarSlots(updated)
        }

    /** All 4 corner top-bar slots in order `[leftOuter, leftInner, rightInner, rightOuter]`. */
    var topBarSlots: List<String>
        get() {
            ensureTopBarSlotsMigrated()
            return listOf(
                TopBarSlotCatalog.normalizeAction(prefs.getString("top_bar_slot_left_outer", TopBarSlotCatalog.ACTION_NONE)),
                TopBarSlotCatalog.normalizeAction(prefs.getString("top_bar_slot_left_inner", TopBarSlotCatalog.ACTION_NONE)),
                TopBarSlotCatalog.normalizeAction(prefs.getString("top_bar_slot_right_inner", TopBarSlotCatalog.ACTION_NONE)),
                TopBarSlotCatalog.normalizeAction(prefs.getString("top_bar_slot_right_outer", TopBarSlotCatalog.ACTION_NONE))
            )
        }
        set(value) {
            writeTopBarSlots(value)
        }

    /** Assigns [actionId] to [slotIndex], swapping if [actionId] is already placed in another slot. */
    fun setTopBarSlotWithSwap(slotIndex: Int, actionId: String): List<String> {
        val updated = TopBarSlotCatalog.assignSlotWithSwap(topBarSlots, slotIndex, actionId)
        writeTopBarSlots(updated)
        return updated
    }

    /** Expand Text Replacement shortcuts immediately without waiting for Space/punctuation. */
    var globalInstantExpand: Boolean
        get() = prefs.getBoolean("global_instant_expand", false)
        set(value) = prefs.edit().putBoolean("global_instant_expand", value).apply()

    /** Bilingual English + Vietnamese mode: merges EN+VI suggestions and autocorrects EN typos in VI mode. */
    var bilingualEnViEnabled: Boolean
        get() = prefs.getBoolean("bilingual_en_vi_enabled", false)
        set(value) = prefs.edit().putBoolean("bilingual_en_vi_enabled", value).apply()

    /** Vietnamese input method: "telex" (default) or "vni". */
    var viInputMethod: String
        get() = when (val saved = prefs.getString("vi_input_method", VI_INPUT_TELEX)) {
            VI_INPUT_TELEX, VI_INPUT_VNI -> saved
            else -> VI_INPUT_TELEX
        }
        set(value) {
            val normalized = if (value == VI_INPUT_VNI) VI_INPUT_VNI else VI_INPUT_TELEX
            prefs.edit().putString("vi_input_method", normalized).apply()
        }

    /** Korean keyboard layout style: "2beolsik" (default) or "cheonjiin". */
    var koLayoutStyle: String
        get() = when (val saved = prefs.getString("ko_layout_style", KO_LAYOUT_2BEOLSIK)) {
            KO_LAYOUT_2BEOLSIK, KO_LAYOUT_CHEONJIIN -> saved
            else -> KO_LAYOUT_2BEOLSIK
        }
        set(value) {
            val normalized = if (value == KO_LAYOUT_CHEONJIIN) KO_LAYOUT_CHEONJIIN else KO_LAYOUT_2BEOLSIK
            prefs.edit().putString("ko_layout_style", normalized).apply()
        }

    /** Signals the running IME to reload personal n-grams and blocked words from disk. */
    fun notifyPersonalNgramsChanged() {
        prefs.edit().putLong("personal_ngrams_reload_at", System.currentTimeMillis()).apply()
    }

    /** Fully custom page (Custom Layouts): "letters_<LANG>", "numbers", "symbols" → layout text, or null. */
    fun customPage(page: String): String? = prefs.getString("custom_page_$page", null)?.takeIf { it.isNotBlank() }

    fun setCustomPage(page: String, text: String?) {
        if (text.isNullOrBlank()) prefs.edit().remove("custom_page_$page").apply()
        else prefs.edit().putString("custom_page_$page", text).apply()
    }
}
