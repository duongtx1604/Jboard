//! Text Replacement & Personal Dictionary engine with dual `(raw, composed)` lookup,
//! Space/punctuation boundary mode, optional Instant Expand mode, and JSON sync.

use serde::{Deserialize, Serialize};
use std::collections::HashMap;

fn default_lang() -> String {
    "all".to_string()
}

fn normalize_lang_key(lang: &str) -> String {
    let trimmed = lang.trim();
    if trimmed.is_empty() || trimmed.eq_ignore_ascii_case("all") {
        return String::new();
    }
    trimmed
        .split(['-', '_'])
        .next()
        .unwrap_or(trimmed)
        .to_ascii_lowercase()
}

fn normalize_lang(lang: &str) -> String {
    let key = normalize_lang_key(lang);
    if key.is_empty() {
        "all".to_string()
    } else {
        key
    }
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

/// Returns `true` when `text_before_token` ends at a valid standalone left word boundary
/// where a text-replacement shortcut or autocorrection may safely fire.
///
/// Rejects tokens glued directly to preceding digits (`200k`, `1.5m`, `2h`), letters,
/// dots (`file.h`, `example.vn`), hyphens/underscores (`foo-k`, `foo_k`), slashes/paths
/// (`https://x.com/k`), hashtags/mentions/currency (`#k`, `@k`, `$k`), or internal apostrophes (`a'k`).
pub fn is_valid_shortcut_left_boundary(text_before_token: &str) -> bool {
    let mut chars = text_before_token.chars().rev();
    let Some(prev) = chars.next() else {
        return true;
    };
    if prev.is_whitespace() || prev == '\u{00A0}' || prev == '\u{200B}' {
        return true;
    }
    if matches!(
        prev,
        '(' | '[' | '{' | '“' | '‘' | '«' | '「' | '『' | '（' | '【' | '《'
    ) {
        return true;
    }
    if prev == '"' || prev == '\'' {
        return match chars.next() {
            None => true,
            Some(before_quote) => {
                before_quote.is_whitespace()
                    || before_quote == '\u{00A0}'
                    || before_quote == '\u{200B}'
                    || matches!(
                        before_quote,
                        '(' | '[' | '{' | '“' | '‘' | '«' | '「' | '『' | '（' | '【' | '《'
                    )
            }
        };
    }
    false
}

/// Returns `true` when `text_after_token` begins at a valid standalone right word boundary
/// (empty, whitespace, closing bracket/quote, or safe punctuation — NOT a letter, digit,
/// joiner `_ - / . @ '`, or Unicode combining mark `U+0300..=U+036F`).
/// Prevents expanding shortcuts when editing mid-word, identifiers, paths, domains, or NFD marks
/// (e.g. cursor in `k|ết`, `omw|s`, `k|_id`, `k|-bar`, `k|/path`, `k|.com`, `k|@mail`, `k|'s`).
pub fn is_valid_shortcut_right_boundary(text_after_token: &str) -> bool {
    let Some(next) = text_after_token.chars().next() else {
        return true;
    };
    if next.is_whitespace() || next == '\u{00A0}' || next == '\u{200B}' {
        return true;
    }
    if next.is_alphanumeric() {
        return false;
    }
    if matches!(
        next,
        '_' | '-' | '/' | '.' | '@' | '\'' | '\u{0300}'..='\u{036F}'
    ) {
        return false;
    }
    true
}

/// Alias for [`is_valid_shortcut_right_boundary`].
#[inline]
pub fn is_standalone_right_boundary(text_after_token: &str) -> bool {
    is_valid_shortcut_right_boundary(text_after_token)
}

/// Parses an Espanso-style cursor marker (`$|$`) inside a replacement phrase.
/// Returns `(clean_phrase, chars_after_cursor)` where `chars_after_cursor` is the number of
/// UTF-16 code units to move the cursor left after committing `clean_phrase`.
pub fn split_cursor_marker(phrase: &str) -> (String, Option<usize>) {
    const MARKER: &str = "$|$";
    if let Some(idx) = phrase.find(MARKER) {
        let before = &phrase[..idx];
        let after = &phrase[idx + MARKER.len()..];
        let mut clean = String::with_capacity(phrase.len() - MARKER.len());
        clean.push_str(before);
        clean.push_str(after);
        let utf16_after = after.encode_utf16().count();
        (clean, Some(utf16_after))
    } else {
        (phrase.to_string(), None)
    }
}

/// Manages text replacement shortcuts and personal dictionary entries synced from Kotlin JSON.
#[derive(Debug, Default)]
pub struct TextReplacementEngine {
    global_instant_expand: bool,
    /// `(norm_lang, norm_key)` -> `ShortcutEntry`, where global entries use `norm_lang = ""`.
    shortcuts: HashMap<(String, String), ShortcutEntry>,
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
                let norm_lang = normalize_lang_key(&entry.lang);
                entry.lang = normalize_lang(&entry.lang);
                self.shortcuts.insert((norm_lang, norm_key), entry);
            }
        }
        self.personal_words = payload.personal_words;
    }

    /// Exports the current shortcuts and personal words back to JSON.
    pub fn export_json(&self) -> Result<String, serde_json::Error> {
        let mut shortcuts: Vec<ShortcutEntry> = self.shortcuts.values().cloned().collect();
        shortcuts.sort_by(|a, b| a.key.cmp(&b.key).then_with(|| a.lang.cmp(&b.lang)));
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
        let entry = self.lookup_entry(raw, composed, active_lang)?;
        if trigger_is_boundary || self.global_instant_expand || entry.instant {
            Some(entry.phrase.as_str())
        } else {
            None
        }
    }

    /// Context-aware language-scoped dual `(raw, composed)` lookup that enforces a valid
    /// standalone left boundary before expanding (preventing `200k` -> `200không`, `file.h` -> `file.giờ`).
    pub fn match_shortcut_with_left_context(
        &self,
        text_before_token: &str,
        raw: &str,
        composed: &str,
        trigger_is_boundary: bool,
        active_lang: &str,
    ) -> Option<&str> {
        if !is_valid_shortcut_left_boundary(text_before_token) {
            return None;
        }
        self.match_shortcut_for_lang(raw, composed, trigger_is_boundary, active_lang)
    }

    /// Full bilateral (Left + Right boundary) lookup with optional multi-word reverse-suffix
    /// matching (Espanso-style) when `text_before_cursor` ends with a multi-word shortcut key.
    pub fn match_shortcut_bilateral(
        &self,
        text_before_token: &str,
        text_after_token: &str,
        raw: &str,
        composed: &str,
        trigger_is_boundary: bool,
        active_lang: &str,
    ) -> Option<&str> {
        if !is_valid_shortcut_left_boundary(text_before_token)
            || !is_valid_shortcut_right_boundary(text_after_token)
        {
            return None;
        }
        self.match_shortcut_for_lang(raw, composed, trigger_is_boundary, active_lang)
    }

    /// Reverse-suffix multi-word shortcut matcher: inspects `text_before_cursor` for any
    /// multi-word shortcut (containing whitespace) ending at the cursor on a valid left boundary.
    /// Returns `(matched_key_utf16_len, phrase)` choosing the longest match.
    pub fn match_multiword_suffix(
        &self,
        text_before_cursor: &str,
        text_after_cursor: &str,
        trigger_is_boundary: bool,
        active_lang: &str,
    ) -> Option<(usize, &str)> {
        if !is_valid_shortcut_right_boundary(text_after_cursor) {
            return None;
        }
        let lower_before = text_before_cursor.to_lowercase();
        let norm_active = normalize_lang_key(active_lang);
        let mut best: Option<(usize, &str)> = None;
        for ((entry_lang, key), entry) in &self.shortcuts {
            if !key.contains(char::is_whitespace) {
                continue;
            }
            if !entry_lang.is_empty() && !norm_active.is_empty() && entry_lang != &norm_active {
                continue;
            }
            if !(trigger_is_boundary || self.global_instant_expand || entry.instant) {
                continue;
            }
            if lower_before.ends_with(key.as_str()) {
                let prefix_len = lower_before.len() - key.len();
                let left_prefix = &lower_before[..prefix_len];
                if is_valid_shortcut_left_boundary(left_prefix) {
                    let key_utf16_len = key.encode_utf16().count();
                    if best.map_or(true, |(b_len, _)| key_utf16_len > b_len) {
                        best = Some((key_utf16_len, entry.phrase.as_str()));
                    }
                }
            }
        }
        best
    }

    /// Previews a matching shortcut phrase for the suggestion strip regardless of trigger mode.
    pub fn preview_shortcut(&self, raw: &str, composed: &str) -> Option<&str> {
        self.lookup_entry(raw, composed, "all")
            .map(|e| e.phrase.as_str())
    }

    /// Exact (case-insensitive) membership test for `word` in the personal dictionary for `lang`.
    pub fn contains_personal_word(&self, lang: &str, word: &str) -> bool {
        if self.personal_words.is_empty() {
            return false;
        }
        let target = word.trim();
        if target.is_empty() {
            return false;
        }
        let target_lower = target.to_lowercase();
        self.personal_words.iter().any(|pw| {
            (pw.lang.is_empty() || pw.lang.eq_ignore_ascii_case(lang))
                && pw.word.trim().to_lowercase() == target_lower
        })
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

    fn get_shortcut_for_lang(&self, norm_key: &str, active_lang_key: &str) -> Option<&ShortcutEntry> {
        if norm_key.is_empty() {
            return None;
        }
        if !active_lang_key.is_empty() {
            if let Some(entry) = self
                .shortcuts
                .get(&(active_lang_key.to_owned(), norm_key.to_owned()))
            {
                return Some(entry);
            }
            return self
                .shortcuts
                .get(&(String::new(), norm_key.to_owned()));
        }
        // Wildcard lookup ("all" / ""): prefer global entry first, else deterministic language-scoped entry.
        if let Some(entry) = self.shortcuts.get(&(String::new(), norm_key.to_owned())) {
            return Some(entry);
        }
        self.shortcuts
            .iter()
            .filter(|((_, k), _)| k == norm_key)
            .min_by(|((la, _), _), ((lb, _), _)| la.cmp(lb))
            .map(|(_, entry)| entry)
    }

    fn lookup_entry(&self, raw: &str, composed: &str, active_lang: &str) -> Option<&ShortcutEntry> {
        let raw_trimmed = raw.trim();
        let composed_trimmed = composed.trim();
        let active_lang_key = normalize_lang_key(active_lang);

        let raw_lower = if !raw_trimmed.is_empty() {
            let rl = raw_trimmed.to_lowercase();
            if let Some(entry) = self.get_shortcut_for_lang(&rl, &active_lang_key) {
                return Some(entry);
            }
            Some(rl)
        } else {
            None
        };
        let composed_lower = if !composed_trimmed.is_empty() {
            let cl = composed_trimmed.to_lowercase();
            if let Some(entry) = self.get_shortcut_for_lang(&cl, &active_lang_key) {
                return Some(entry);
            }
            Some(cl)
        } else {
            None
        };
        // Vietnamese Telex fallback: when bamboo-core reverts an invalid syllable like "đc" -> "ddc",
        // normalize Telex "dd" -> "đ" (covering dd/DD/Dd/dD) so shortcuts expand reliably.
        if let Some(rl) = raw_lower {
            if rl.contains("dd") {
                let telex_d = rl.replace("dd", "đ");
                if let Some(entry) = self.get_shortcut_for_lang(&telex_d, &active_lang_key) {
                    return Some(entry);
                }
            }
        }
        if let Some(cl) = composed_lower {
            if cl.contains("dd") {
                let telex_d = cl.replace("dd", "đ");
                if let Some(entry) = self.get_shortcut_for_lang(&telex_d, &active_lang_key) {
                    return Some(entry);
                }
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

    #[test]
    fn test_same_shortcut_across_languages_trim_and_mixed_dd() {
        let mut engine = TextReplacementEngine::new();
        let json = r#"{
            "version": 1,
            "globalInstantExpand": false,
            "shortcuts": [
                { "key": "dc", "phrase": "Washington DC", "lang": "en" },
                { "key": "dc", "phrase": "được", "lang": "vi" },
                { "key": "dc", "phrase": "global-dc", "lang": "all" },
                { "key": "đc", "phrase": "được rồi", "lang": "vi" }
            ],
            "personalWords": [
                { "word": "a1", "lang": "en", "freq": 100 },
                { "word": "a2", "lang": "en", "freq": 99 },
                { "word": "a3", "lang": "en", "freq": 98 },
                { "word": "a4", "lang": "en", "freq": 97 },
                { "word": "a5", "lang": "en", "freq": 96 },
                { "word": "a6", "lang": "en", "freq": 95 },
                { "word": "a7", "lang": "en", "freq": 94 },
                { "word": "a", "lang": "en", "freq": 1 }
            ]
        }"#;
        engine.sync_from_json(json).unwrap();
        assert_eq!(engine.shortcut_count(), 4);

        // Exact active language takes priority over global; missing lang falls back to global.
        assert_eq!(
            engine.match_shortcut_for_lang(" dc ", " dc ", true, "en"),
            Some("Washington DC")
        );
        assert_eq!(
            engine.match_shortcut_for_lang("dc", "dc", true, "vi-VN"),
            Some("được")
        );
        assert_eq!(
            engine.match_shortcut_for_lang("dc", "dc", true, "ko"),
            Some("global-dc")
        );
        assert_eq!(
            engine.match_shortcut_for_lang("dc", "dc", true, "all"),
            Some("global-dc")
        );

        // Mixed-case "dD" Telex fallback works with trimming.
        assert_eq!(
            engine.match_shortcut_for_lang(" dDc ", " dDc ", true, "vi"),
            Some("được rồi")
        );

        // Exact personal word lookup finds low-freq word even when >6 higher-freq prefix matches exist.
        assert!(engine.contains_personal_word("en", "a"));
        assert!(engine.contains_personal_word("en", "A"));
        assert!(!engine.contains_personal_word("en", "a9"));
    }

    #[test]
    fn test_left_boundary_blocks_currency_units_paths_and_identifiers() {
        let mut engine = TextReplacementEngine::new();
        let json = r#"{
            "version": 1,
            "globalInstantExpand": false,
            "shortcuts": [
                { "key": "k", "phrase": "không", "lang": "vi" },
                { "key": "kh", "phrase": "không", "lang": "vi" },
                { "key": "h", "phrase": "giờ", "lang": "vi" },
                { "key": "m", "phrase": "mình", "lang": "vi" },
                { "key": "v", "phrase": "vậy", "lang": "vi" },
                { "key": "p", "phrase": "phút", "lang": "vi" },
                { "key": "vn", "phrase": "Việt Nam", "lang": "vi" }
            ],
            "personalWords": []
        }"#;
        engine.sync_from_json(json).unwrap();

        // Must NOT expand when glued to digits, decimals, letters, dots, slashes, symbols, or apostrophes.
        let blocked_cases = [
            ("200", "k"),        // 200k (VND currency)
            ("50", "k"),         // 50k
            ("1.5", "m"),        // 1.5m
            ("2", "h"),          // 2h
            ("30", "p"),         // 30p
            ("24", "v"),         // 24v
            ("4", "k"),          // 4k resolution
            ("1080", "p"),       // 1080p
            ("file.", "h"),      // C header file.h
            ("example.", "vn"),  // domain example.vn
            ("foo_", "k"),       // snake_case identifier
            ("foo-", "k"),       // kebab-case identifier
            ("https://a.com/", "k"), // URL path
            ("/home/", "k"),     // filesystem path
            ("#", "k"),          // hashtag
            ("@", "k"),          // mention
            ("$", "k"),          // currency/var
            ("a'", "k"),         // internal apostrophe
            ("foo\"", "k"),      // closing quote before letter
            ("abc", "k"),        // attached to letter
            ("200", "kh"),       // 200kh
        ];
        for (before, key) in blocked_cases {
            assert_eq!(
                engine.match_shortcut_with_left_context(before, key, key, true, "vi"),
                None,
                "Expected NO expansion for '{before}{key}'"
            );
        }

        // MUST expand on true standalone left boundaries.
        let allowed_cases = [
            ("", "k", "không"),
            (" ", "k", "không"),
            ("em ", "k", "không"),
            ("giá 200k nhưng ", "k", "không"),
            ("dòng 1\n", "k", "không"),
            ("tab\t", "k", "không"),
            ("(", "k", "không"),
            ("em (", "k", "không"),
            ("[", "h", "giờ"),
            ("\"", "k", "không"),
            ("nói \"", "k", "không"),
            ("'", "k", "không"),
            ("nói '", "k", "không"),
            ("“", "k", "không"),
            ("«", "v", "vậy"),
        ];
        for (before, key, expected) in allowed_cases {
            assert_eq!(
                engine.match_shortcut_with_left_context(before, key, key, true, "vi"),
                Some(expected),
                "Expected expansion for '{before}{key}' -> '{expected}'"
            );
        }
    }

    #[test]
    fn test_right_boundary_cursor_marker_and_multiword_suffix() {
        let mut engine = TextReplacementEngine::new();
        let json = r#"{
            "version": 1,
            "globalInstantExpand": false,
            "shortcuts": [
                { "key": "k", "phrase": "không", "lang": "vi" },
                { "key": "dc roi", "phrase": "được rồi nhé!", "lang": "vi" },
                { "key": "ngoac", "phrase": "「$|$」", "lang": "all" }
            ],
            "personalWords": []
        }"#;
        engine.sync_from_json(json).unwrap();

        // Right-boundary blocks mid-word cursor (e.g. k|ết, k|1) and joiners (_ - / . @ ' combining),
        // while allowing empty, whitespace, closing delimiters, and standalone punctuation (, ! ?).
        assert_eq!(engine.match_shortcut_bilateral("em ", "ết", "k", "k", true, "vi"), None);
        assert_eq!(engine.match_shortcut_bilateral("em ", "123", "k", "k", true, "vi"), None);
        assert_eq!(engine.match_shortcut_bilateral("em ", ".", "k", "k", true, "vi"), None);
        assert_eq!(engine.match_shortcut_bilateral("em ", "", "k", "k", true, "vi"), Some("không"));
        assert_eq!(engine.match_shortcut_bilateral("em ", " đi", "k", "k", true, "vi"), Some("không"));
        assert_eq!(engine.match_shortcut_bilateral("em ", ")", "k", "k", true, "vi"), Some("không"));
        assert_eq!(engine.match_shortcut_bilateral("em ", ",", "k", "k", true, "vi"), Some("không"));
        assert_eq!(engine.match_shortcut_bilateral("em ", "!", "k", "k", true, "vi"), Some("không"));

        // Multi-word reverse-suffix matching.
        assert_eq!(
            engine.match_multiword_suffix("ok dc roi", "", true, "vi"),
            Some((6, "được rồi nhé!"))
        );
        assert_eq!(
            engine.match_multiword_suffix("200dc roi", "", true, "vi"),
            None
        );
        assert_eq!(
            engine.match_multiword_suffix("ok dc roi", "abc", true, "vi"),
            None
        );

        // Espanso-style $|$ cursor marker.
        assert_eq!(split_cursor_marker("「$|$」"), ("「」".to_string(), Some(1)));
        assert_eq!(split_cursor_marker("[$|$]()"), ("[]()".to_string(), Some(3)));
        assert_eq!(split_cursor_marker("không"), ("không".to_string(), None));
    }

    #[test]
    fn test_multiword_suffix_utf16_surrogate_emoji_and_strict_right_boundary() {
        let mut engine = TextReplacementEngine::new();
        let json = r#"{
            "version": 1,
            "globalInstantExpand": false,
            "shortcuts": [
                { "key": "ok 🚀", "phrase": "launched!", "lang": "all" },
                { "key": "🚀 🎉", "phrase": "celebration!", "lang": "all" },
                { "key": "k", "phrase": "không", "lang": "vi" }
            ],
            "personalWords": []
        }"#;
        engine.sync_from_json(json).unwrap();

        // "ok 🚀" has 4 Unicode scalars but 5 UTF-16 code units ('o','k',' ', high-surrogate, low-surrogate).
        assert_eq!("ok 🚀".chars().count(), 4);
        assert_eq!("ok 🚀".encode_utf16().count(), 5);
        assert_eq!(
            engine.match_multiword_suffix("ship ok 🚀", "", true, "en"),
            Some((5, "launched!"))
        );

        // "🚀 🎉" has 3 Unicode scalars but 5 UTF-16 code units (2 + 1 + 2).
        assert_eq!("🚀 🎉".chars().count(), 3);
        assert_eq!("🚀 🎉".encode_utf16().count(), 5);
        assert_eq!(
            engine.match_multiword_suffix("yay 🚀 🎉", " ", true, "en"),
            Some((5, "celebration!"))
        );

        // Strict right-boundary rejects '_', '-', '/', '.', '@', '\'' and Unicode combining marks 0x0300..=0x036F.
        for blocked_after in [
            "_id",
            "-bar",
            "/path",
            ".com",
            "@example.com",
            "'s",
            "\u{0300}",
            "\u{0301}",
            "\u{036F}",
        ] {
            assert!(
                !is_standalone_right_boundary(blocked_after),
                "right boundary must reject '{blocked_after:?}'"
            );
            assert_eq!(
                engine.match_shortcut_bilateral("em ", blocked_after, "k", "k", true, "vi"),
                None,
                "bilateral shortcut must NOT expand before '{blocked_after:?}'"
            );
            assert_eq!(
                engine.match_multiword_suffix("ship ok 🚀", blocked_after, true, "en"),
                None,
                "multiword suffix must NOT expand before '{blocked_after:?}'"
            );
        }

        // Valid right boundaries remain allowed.
        for allowed_after in ["", " ", "\n", ",", "!", "?", ")", "]", "}", "」"] {
            assert!(
                is_standalone_right_boundary(allowed_after),
                "right boundary should allow '{allowed_after:?}'"
            );
        }
    }
}
