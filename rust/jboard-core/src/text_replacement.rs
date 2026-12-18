//! Text Replacement & Personal Dictionary engine with dual `(raw, composed)` lookup,
//! Space/punctuation boundary mode, optional Instant Expand mode, and JSON sync.

use serde::{Deserialize, Serialize};
use std::collections::HashMap;

fn default_lang() -> String {
    "all".to_string()
}

fn normalize_lang(lang: &str) -> String {
    let trimmed = lang.trim();
    if trimmed.is_empty() || trimmed.eq_ignore_ascii_case("all") {
        return "all".to_string();
    }
    match trimmed.to_ascii_lowercase().as_str() {
        "vi" | "vi_vn" | "vi-vn" => "vi".to_string(),
        "en" | "en_us" | "en-us" => "en".to_string(),
        "ko" | "ko_kr" | "ko-kr" => "ko".to_string(),
        other => other.to_string(),
    }
}

#[inline]
fn lang_matches(entry_lang: &str, active_lang: &str) -> bool {
    let e = entry_lang.trim();
    if e.is_empty() || e.eq_ignore_ascii_case("all") {
        return true;
    }
    let a = active_lang.trim();
    if a.is_empty() || a.eq_ignore_ascii_case("all") {
        return true;
    }
    let e_base = e.split(['-', '_']).next().unwrap_or(e);
    let a_base = a.split(['-', '_']).next().unwrap_or(a);
    e_base.eq_ignore_ascii_case(a_base)
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ShortcutEntry {
    pub key: String,
    pub phrase: String,
    #[serde(default)]
    pub instant: bool,
    #[serde(default = "default_lang")]
    pub lang: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PersonalWordEntry {
    pub word: String,
    #[serde(default)]
    pub lang: String,
    #[serde(default = "default_freq")]
    pub freq: u64,
}

const fn default_freq() -> u64 {
    255
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TextReplacementPayload {
    #[serde(default = "default_version")]
    pub version: u32,
    #[serde(default)]
    pub global_instant_expand: bool,
    #[serde(default)]
    pub shortcuts: Vec<ShortcutEntry>,
    #[serde(default)]
    pub personal_words: Vec<PersonalWordEntry>,
}

const fn default_version() -> u32 {
    1
}

/// Manages text replacement shortcuts and personal dictionary entries synced from Kotlin JSON.
#[derive(Debug, Default)]
pub struct TextReplacementEngine {
    global_instant_expand: bool,
    /// Lowercased shortcut key -> `ShortcutEntry`
    shortcuts: HashMap<String, ShortcutEntry>,
    /// Personal dictionary entries for suggestion strip augmentation
    personal_words: Vec<PersonalWordEntry>,
}

impl TextReplacementEngine {
    pub fn new() -> Self {
        Self::default()
    }

    /// Replaces all shortcuts and personal words from a JSON payload matching the Jboard schema.
    pub fn sync_from_json(&mut self, json: &str) -> Result<(), serde_json::Error> {
        let payload: TextReplacementPayload = serde_json::from_str(json)?;
        self.apply_payload(payload);
        Ok(())
    }

    /// Applies a parsed [`TextReplacementPayload`].
    pub fn apply_payload(&mut self, payload: TextReplacementPayload) {
        self.global_instant_expand = payload.global_instant_expand;
        self.shortcuts.clear();
        for mut entry in payload.shortcuts {
            let norm_key = entry.key.trim().to_lowercase();
            if !norm_key.is_empty() && !entry.phrase.is_empty() {
                entry.lang = normalize_lang(&entry.lang);
                self.shortcuts.insert(norm_key, entry);
            }
        }
        self.personal_words = payload.personal_words;
    }

    /// Exports the current shortcuts and personal words back to JSON.
    pub fn export_json(&self) -> Result<String, serde_json::Error> {
        let mut shortcuts: Vec<ShortcutEntry> = self.shortcuts.values().cloned().collect();
        shortcuts.sort_by(|a, b| a.key.cmp(&b.key));
        let payload = TextReplacementPayload {
            version: 1,
            global_instant_expand: self.global_instant_expand,
            shortcuts,
            personal_words: self.personal_words.clone(),
        };
        serde_json::to_string(&payload)
    }

    /// Dual lookup matching `raw` first (e.g. `wfh` even when Vietnamese Telex displays `ưfh`),
    /// then `composed` (e.g. Korean `ㅇㅇ` or accented Vietnamese shortcuts).
    ///
    /// - Delegates to [`Self::match_shortcut_for_lang`] with `active_lang = "all"` for backwards compatibility.
    /// - When `trigger_is_boundary == true` (Space / Enter / punctuation), matches any shortcut.
    /// - When `trigger_is_boundary == false` (mid-typing), matches ONLY if
    ///   `global_instant_expand || entry.instant`.
    pub fn match_shortcut(
        &self,
        raw: &str,
        composed: &str,
        trigger_is_boundary: bool,
    ) -> Option<&str> {
        self.match_shortcut_for_lang(raw, composed, trigger_is_boundary, "all")
    }

    /// Language-scoped dual `(raw, composed)` lookup.
    ///
    /// An entry matches when `entry.lang == "all"` (or empty), `active_lang == "all"` (or empty),
    /// or `entry.lang` matches `active_lang` (case-insensitive, supporting locale tags like `vi-VN`).
    pub fn match_shortcut_for_lang(
        &self,
        raw: &str,
        composed: &str,
        trigger_is_boundary: bool,
        active_lang: &str,
    ) -> Option<&str> {
        let entry = self.lookup_entry(raw, composed)?;
        if !lang_matches(&entry.lang, active_lang) {
            return None;
        }
        if trigger_is_boundary || self.global_instant_expand || entry.instant {
            Some(entry.phrase.as_str())
        } else {
            None
        }
    }

    /// Previews a matching shortcut phrase for the suggestion strip regardless of trigger mode.
    pub fn preview_shortcut(&self, raw: &str, composed: &str) -> Option<&str> {
        self.lookup_entry(raw, composed).map(|e| e.phrase.as_str())
    }

    /// Returns matching personal dictionary words for `(lang, prefix)` sorted by descending freq.
    pub fn suggest_personal_words(&self, lang: &str, prefix: &str, limit: usize) -> Vec<String> {
        if prefix.is_empty() || limit == 0 {
            return Vec::new();
        }
        let prefix_lower = prefix.to_lowercase();
        let mut matches: Vec<(&str, u64)> = self
            .personal_words
            .iter()
            .filter(|pw| {
                (pw.lang.is_empty() || pw.lang.eq_ignore_ascii_case(lang))
                    && pw.word.to_lowercase().starts_with(&prefix_lower)
            })
            .map(|pw| (pw.word.as_str(), pw.freq))
            .collect();

        matches.sort_unstable_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(b.0)));
        matches
            .into_iter()
            .take(limit)
            .map(|(w, _)| w.to_owned())
            .collect()
    }

    pub fn shortcut_count(&self) -> usize {
        self.shortcuts.len()
    }

    pub const fn global_instant_expand(&self) -> bool {
        self.global_instant_expand
    }

    fn lookup_entry(&self, raw: &str, composed: &str) -> Option<&ShortcutEntry> {
        if !raw.is_empty() {
            let raw_lower = raw.to_lowercase();
            if let Some(entry) = self.shortcuts.get(&raw_lower) {
                return Some(entry);
            }
        }
        if !composed.is_empty() {
            let composed_lower = composed.to_lowercase();
            if let Some(entry) = self.shortcuts.get(&composed_lower) {
                return Some(entry);
            }
        }
        // Vietnamese Telex fallback: when bamboo-core reverts an invalid syllable like "đc" -> "ddc",
        // normalize Telex "dd" -> "đ" so shortcuts like "đc" -> "được" still expand reliably.
        if raw.contains("dd") || raw.contains("DD") || raw.contains("Dd") {
            let telex_d = raw.to_lowercase().replace("dd", "đ");
            if let Some(entry) = self.shortcuts.get(&telex_d) {
                return Some(entry);
            }
        }
        if composed.contains("dd") || composed.contains("DD") || composed.contains("Dd") {
            let telex_d = composed.to_lowercase().replace("dd", "đ");
            if let Some(entry) = self.shortcuts.get(&telex_d) {
                return Some(entry);
            }
        }
        None
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const SAMPLE_JSON: &str = r#"{
        "version": 1,
        "globalInstantExpand": false,
        "shortcuts": [
            { "key": "omw", "phrase": "On my way!", "instant": false },
            { "key": "wfh", "phrase": "Work from home", "instant": false },
            { "key": ";mail", "phrase": "jack@example.com", "instant": true },
            { "key": "dc", "phrase": "123 Đường ABC\nQuận 1, TP.HCM", "instant": false },
            { "key": "ㅇㅇ", "phrase": "응응 알겠어!", "instant": false },
            { "key": "đc", "phrase": "được rồi", "instant": false }
        ],
        "personalWords": [
            { "word": "Kapydo", "lang": "en", "freq": 255 },
            { "word": "Jboard", "lang": "vi", "freq": 255 },
            { "word": "JboardPro", "lang": "vi", "freq": 120 }
        ]
    }"#;

    fn loaded_engine() -> TextReplacementEngine {
        let mut engine = TextReplacementEngine::new();
        engine.sync_from_json(SAMPLE_JSON).unwrap();
        engine
    }

    #[test]
    fn test_sync_from_json_loads_shortcuts_and_flags() {
        let engine = loaded_engine();
        assert_eq!(engine.shortcut_count(), 6);
        assert!(!engine.global_instant_expand());
    }

    #[test]
    fn test_boundary_mode_matches_regular_shortcut() {
        let engine = loaded_engine();
        assert_eq!(engine.match_shortcut("omw", "omw", true), Some("On my way!"));
        assert_eq!(engine.match_shortcut("omw", "omw", false), None);
    }

    #[test]
    fn test_dual_lookup_matches_raw_wfh_when_telex_composed_is_ufh() {
        let engine = loaded_engine();
        // In Vietnamese Telex, typing "wfh" produces composed "ưfh" while raw is "wfh".
        assert_eq!(
            engine.match_shortcut("wfh", "ưfh", true),
            Some("Work from home")
        );
    }

    #[test]
    fn test_dual_lookup_falls_back_to_composed_for_korean_and_vietnamese() {
        let engine = loaded_engine();
        assert_eq!(
            engine.match_shortcut("", "ㅇㅇ", true),
            Some("응응 알겠어!")
        );
        assert_eq!(
            engine.match_shortcut("ddc", "đc", true),
            Some("được rồi")
        );
    }

    #[test]
    fn test_per_entry_instant_expand_triggers_without_boundary() {
        let engine = loaded_engine();
        assert_eq!(
            engine.match_shortcut(";mail", ";mail", false),
            Some("jack@example.com")
        );
        assert_eq!(
            engine.match_shortcut(";mail", ";mail", true),
            Some("jack@example.com")
        );
    }

    #[test]
    fn test_global_instant_expand_triggers_all_shortcuts_mid_typing() {
        let mut engine = TextReplacementEngine::new();
        let json = r#"{
            "version": 1,
            "globalInstantExpand": true,
            "shortcuts": [
                { "key": "omw", "phrase": "On my way!", "instant": false }
            ],
            "personalWords": []
        }"#;
        engine.sync_from_json(json).unwrap();
        assert!(engine.global_instant_expand());
        assert_eq!(engine.match_shortcut("omw", "omw", false), Some("On my way!"));
    }

    #[test]
    fn test_case_insensitive_shortcut_matching() {
        let engine = loaded_engine();
        assert_eq!(engine.match_shortcut("OMW", "OMW", true), Some("On my way!"));
        assert_eq!(
            engine.match_shortcut("WFH", "ƯFH", true),
            Some("Work from home")
        );
    }

    #[test]
    fn test_multiline_phrase_preserved() {
        let engine = loaded_engine();
        assert_eq!(
            engine.match_shortcut("dc", "dc", true),
            Some("123 Đường ABC\nQuận 1, TP.HCM")
        );
    }

    #[test]
    fn test_preview_shortcut_works_before_boundary() {
        let engine = loaded_engine();
        assert_eq!(engine.preview_shortcut("wfh", "ưfh"), Some("Work from home"));
        assert_eq!(engine.preview_shortcut("unknown", "unknown"), None);
    }

    #[test]
    fn test_personal_words_filtered_by_lang_and_prefix() {
        let engine = loaded_engine();
        assert_eq!(
            engine.suggest_personal_words("en", "kap", 3),
            vec!["Kapydo".to_string()]
        );
        assert_eq!(
            engine.suggest_personal_words("vi", "jb", 3),
            vec!["Jboard".to_string(), "JboardPro".to_string()]
        );
        assert!(engine.suggest_personal_words("en", "jb", 3).is_empty());
    }

    #[test]
    fn test_export_and_reimport_json_roundtrip() {
        let engine = loaded_engine();
        let exported = engine.export_json().unwrap();
        let mut reloaded = TextReplacementEngine::new();
        reloaded.sync_from_json(&exported).unwrap();
        assert_eq!(reloaded.shortcut_count(), engine.shortcut_count());
        assert_eq!(
            reloaded.match_shortcut("wfh", "ưfh", true),
            Some("Work from home")
        );
    }

    #[test]
    fn test_invalid_json_returns_error_without_corrupting_existing_state() {
        let mut engine = loaded_engine();
        assert!(engine.sync_from_json("{bad json").is_err());
        assert_eq!(engine.shortcut_count(), 6);
    }

    #[test]
    fn test_lang_scoped_vi_only_vs_global_shortcuts() {
        let mut engine = TextReplacementEngine::new();
        let json = r#"{
            "version": 1,
            "globalInstantExpand": false,
            "shortcuts": [
                { "key": "ko", "phrase": "không", "instant": false, "lang": "vi" },
                { "key": "dc", "phrase": "được", "instant": true, "lang": "VI" },
                { "key": "omw", "phrase": "On my way!", "instant": false, "lang": "en" },
                { "key": "wfh", "phrase": "Work from home", "instant": false },
                { "key": ";sig", "phrase": "Best regards", "instant": true, "lang": "all" }
            ],
            "personalWords": []
        }"#;
        engine.sync_from_json(json).unwrap();

        // VI-only shortcut matches in VI and "all" (backwards-compatible match_shortcut), but not EN/KO.
        assert_eq!(
            engine.match_shortcut_for_lang("ko", "ko", true, "vi"),
            Some("không")
        );
        assert_eq!(
            engine.match_shortcut_for_lang("ko", "ko", true, "vi-VN"),
            Some("không")
        );
        assert_eq!(engine.match_shortcut_for_lang("ko", "ko", true, "en"), None);
        assert_eq!(engine.match_shortcut_for_lang("ko", "ko", true, "ko"), None);
        assert_eq!(
            engine.match_shortcut_for_lang("ko", "ko", true, "all"),
            Some("không")
        );
        assert_eq!(engine.match_shortcut("ko", "ko", true), Some("không"));

        // VI-only instant shortcut must not expand mid-typing in EN.
        assert_eq!(
            engine.match_shortcut_for_lang("dc", "dc", false, "vi"),
            Some("được")
        );
        assert_eq!(engine.match_shortcut_for_lang("dc", "dc", false, "en"), None);

        // EN-only shortcut matches in EN, not VI.
        assert_eq!(
            engine.match_shortcut_for_lang("omw", "omw", true, "en"),
            Some("On my way!")
        );
        assert_eq!(engine.match_shortcut_for_lang("omw", "omw", true, "vi"), None);

        // Global shortcuts (default omitted lang or explicit "all") match in every language.
        for active in ["en", "vi", "ko", "all"] {
            assert_eq!(
                engine.match_shortcut_for_lang("wfh", "ưfh", true, active),
                Some("Work from home")
            );
            assert_eq!(
                engine.match_shortcut_for_lang(";sig", ";sig", false, active),
                Some("Best regards")
            );
        }

        // Export/reimport roundtrip preserves lang scoping.
        let exported = engine.export_json().unwrap();
        let mut reloaded = TextReplacementEngine::new();
        reloaded.sync_from_json(&exported).unwrap();
        assert_eq!(
            reloaded.match_shortcut_for_lang("ko", "ko", true, "vi"),
            Some("không")
        );
        assert_eq!(
            reloaded.match_shortcut_for_lang("ko", "ko", true, "en"),
            None
        );
    }
}
