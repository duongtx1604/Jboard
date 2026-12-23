package com.jboard.keyboard.settings

/**
 * Which `jboard_prefs` keys a restored backup is allowed to write.
 *
 * A backup file comes from outside the app (Storage Access Framework), so restore is an
 * allowlist, not "every key in the file": only user-facing settings that this build actually
 * reads ([ALLOWED_KEYS] / [ALLOWED_PREFIXES]) are applied. Internal bookkeeping, timestamps,
 * legacy online-feature keys and secrets ([DENIED_KEYS]) are never written, whatever the file
 * says. `BackupPrefPolicyTest` scans the preference sources so the list cannot drift silently.
 */
object BackupPrefPolicy {

    /** Plain keys read by KeyboardPreferences / KeyboardAppearance / I18n (generated, sorted). */
    val ALLOWED_KEYS: Set<String> = setOf(
        "active_language", "adaptive_touch_offset", "animation_speed", "app_language",
        "appearance_colors_dark", "appearance_colors_light", "appearance_custom", "appearance_glass_keys",
        "appearance_key_tint", "appearance_key_tint_strength", "appearance_panel_tint",
        "appearance_panel_tint_strength", "appearance_per_key", "appearance_preset",
        "auto_capitalization_enabled", "auto_incognito", "auto_space_after_punctuation",
        "autocorrect_enabled", "background_dim", "background_hidden", "color_set", "color_sets", "background_stamp", "bilingual_en_vi_enabled",
        "blue_accents", "bottom_spacing_dp", "clipboard_auto_suggest", "clipboard_expiry_minutes",
        "clipboard_history_enabled", "custom_hints", "custom_long_press", "custom_symbols",
        "dictation_auto_punctuation", "dictation_enabled", "dictation_engine", "double_space_period",
        "drag_selected_text", "dynamic_hit_target", "emoji_counts", "emoji_key_in_row", "emoji_row_v160",
        "enabled_languages", "floating_alpha_percent", "floating_bottom_dp", "floating_keyboard",
        "floating_width_percent", "floating_x", "gboard_symbols", "gesture_typing_enabled",
        "glass_background", "glass_blur", "glass_tint", "glass_tint_strength", "glass_transparency",
        "global_instant_expand", "globe_menu_items", "haptic_custom_ms", "haptic_pattern", "haptics_enabled",
        "haptics_intensity", "incognito_mode", "ios_emoji_font", "key_font", "key_popups_enabled",
        "key_press_animation", "key_remap", "keyboard_height_factor", "keyboard_horizontal_bias",
        "keyboard_language_set_up", "keyboard_theme", "keyboard_theme_base", "keyboard_width_manual", "keyboard_width_percent", "keys_below_keyboard",
        "ko_hanja_suggestions", "ko_layout_style", "korean_double_tap_tense", "korean_long_press_tense",
        "landscape_bottom_spacing_dp", "landscape_floating_bottom_dp", "landscape_floating_width_percent",
        "landscape_floating_x", "landscape_height_factor", "landscape_horizontal_bias",
        "landscape_side_padding_dp", "landscape_top_spacing_dp", "landscape_width_percent", "liquid_glass",
        "long_press_delay_ms", "long_press_numbers", "multilingual_typing", "one_handed_mode",
        "one_handed_width_percent", "original_key_size", "period_menu_items", "popup_order",
        "predictive_text_enabled", "recent_emojis", "setup_v160", "show_clipboard_button", "show_comma_key",
        "show_glide_trail", "show_mic_key", "show_number_row", "show_period_key", "show_top_bar",
        "side_padding_dp", "sound_enabled", "sound_pack", "sound_volume", "space_bar_text",
        "space_below_percent", "space_swipe_action", "space_swipe_cursor", "spacebar_trackpad",
        "split_gap_percent", "split_in_landscape", "split_keyboard", "swipe_delete_words", "swipe_undo_redo",
        "symbol_hints", "theme_mode", "toolbar_tools", "tools_button_in_bar", "tools_key",
        "bottom_bar_slot_left", "bottom_bar_slot_right",
        "top_bar_slot_left_inner", "top_bar_slot_left_outer", "top_bar_slot_right_inner", "top_bar_slot_right_outer",
        "top_corner_radius_dp", "top_spacing_dp", "translate_key", "translation_enabled",
        "translation_source_lang", "translation_target_lang", "use_space_below", "vi_input_method",
        "vi_ko_spatial_autocorrect", "vi_modern_ios_tone", "vosk_high_accuracy", "web_keys",
        "writing_tools_enabled"
    )

    /** Per-language / per-page keys (`layout_rows_QWERTY`, `custom_page_numbers`, …). */
    val ALLOWED_PREFIXES: List<String> = listOf("layout_rows_", "custom_page_")

    /** Never restored: internal state, timestamps, removed online features and secrets. */
    val DENIED_KEYS: Set<String> = setOf(
        FullBackupManager.KEY_FULL_BACKUP_RESTORED_AT,
        "personal_ngrams_reload_at",
        "top_bar_slots_v1",
        "touch_offsets_reset_at"
    ) + KeyboardPreferences.LEGACY_NETWORK_PREF_KEYS

    private val KEY_SHAPE = Regex("^[A-Za-z0-9_]{1,96}$")

    fun isRestorable(key: String): Boolean {
        if (!KEY_SHAPE.matches(key) || key in DENIED_KEYS) return false
        return key in ALLOWED_KEYS || ALLOWED_PREFIXES.any { key.startsWith(it) && key.length > it.length }
    }
}
