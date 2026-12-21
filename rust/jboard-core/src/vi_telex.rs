use bamboo_core::{Config, Engine, InputMethod, Mode, OutputOptions, ToneStyle, W2uMode};

/// Vietnamese input method supported by `bamboo-core`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum ViInputMethod {
    #[default]
    Telex,
    Vni,
}

/// Configuration for the Jboard Vietnamese Telex/VNI engine.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ViTelexConfig {
    /// `true` => iOS modern tone placement (`hoà`, `hoá`, `thuỷ`) mapped to `ToneStyle::Traditional`.
    /// `false` => classic tone placement (`hòa`, `hóa`, `thủy`) mapped to `ToneStyle::Modern`.
    pub modern_ios_tone: bool,
    /// `true` => `W2uMode::Everywhere` (`w` -> `ư`, `W` -> `Ư`, `ww` -> `w`).
    /// `false` => `W2uMode::Disabled`.
    pub w_to_u: bool,
    /// `true` => `auto_correct(true)` with `extended_onsets(false)` so English words pass through.
    /// `false` => `auto_correct(false)`.
    pub en_passthrough: bool,
    /// Active Vietnamese input method (`Telex` or `Vni`).
    pub input_method: ViInputMethod,
}

impl Default for ViTelexConfig {
    fn default() -> Self {
        Self {
            modern_ios_tone: true,
            w_to_u: true,
            en_passthrough: true,
            input_method: ViInputMethod::Telex,
        }
    }
}

impl ViTelexConfig {
    /// Converts Jboard's Telex configuration into `bamboo-core`'s [`Config`].
    pub fn to_bamboo_config(self) -> Config {
        let tone_style = if self.modern_ios_tone {
            ToneStyle::Traditional
        } else {
            ToneStyle::Modern
        };
        let w2u_mode = if self.w_to_u {
            W2uMode::Everywhere
        } else {
            W2uMode::Disabled
        };

        Config::builder()
            .free_tone_marking(true)
            .tone_style(tone_style)
            .w2u_mode(w2u_mode)
            .auto_correct(self.en_passthrough)
            .extended_onsets(false)
            .build()
    }
}

/// Snapshot returned after a keystroke, backspace, or rebuild operation.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ViTelexResult {
    pub composed: String,
    pub raw: String,
    pub is_valid_vn: bool,
}

/// Stateful Vietnamese Telex composition engine backed by `bamboo-core` v0.6.1.
///
/// Maintains parallel `raw_buffer` and `composed_text` buffers so downstream
/// Text Replacement can match both raw ASCII shortcuts (e.g. `wfh`) and
/// composed Vietnamese text.
pub struct ViTelexEngine {
    engine: Engine,
    config: ViTelexConfig,
    raw_buffer: String,
    composed_text: String,
    /// `true` while `raw_buffer` holds the literal keystrokes fed to `engine` (normal typing);
    /// `false` after `rebuild_from_text`, where `raw_buffer` intentionally holds the reopened word.
    raw_is_keystrokes: bool,
}

impl Default for ViTelexEngine {
    fn default() -> Self {
        Self::new()
    }
}

impl ViTelexEngine {
    /// Creates a new `ViTelexEngine` with iOS-accurate default Telex settings.
    pub fn new() -> Self {
        Self::with_config(ViTelexConfig::default())
    }

    /// Creates a new `ViTelexEngine` with the given [`ViTelexConfig`].
    pub fn with_config(config: ViTelexConfig) -> Self {
        let method = match config.input_method {
            ViInputMethod::Telex => InputMethod::telex(),
            ViInputMethod::Vni => InputMethod::vni(),
        };
        let engine = Engine::with_config(method, config.to_bamboo_config());
        Self {
            engine,
            config,
            raw_buffer: String::with_capacity(64),
            composed_text: String::with_capacity(64),
            raw_is_keystrokes: true,
        }
    }

    /// Returns the active configuration.
    pub const fn config(&self) -> ViTelexConfig {
        self.config
    }

    /// Updates the engine configuration in place.
    /// Re-initializes the underlying `bamboo-core` engine if `input_method` changed.
    pub fn update_config(&mut self, config: ViTelexConfig) {
        let method_changed = self.config.input_method != config.input_method;
        self.config = config;
        if method_changed {
            let method = match config.input_method {
                ViInputMethod::Telex => InputMethod::telex(),
                ViInputMethod::Vni => InputMethod::vni(),
            };
            self.engine = Engine::with_config(method, config.to_bamboo_config());
            self.raw_buffer.clear();
            self.composed_text.clear();
            self.raw_is_keystrokes = true;
        } else {
            self.engine.set_config(config.to_bamboo_config());
            self.sync_composed();
        }
    }

    /// Convenience helper matching the JNI `nativeViConfig` signature (preserves `input_method`).
    pub fn set_config(&mut self, modern_ios_tone: bool, w_to_u: bool, en_passthrough: bool) {
        self.update_config(ViTelexConfig {
            modern_ios_tone,
            w_to_u,
            en_passthrough,
            input_method: self.config.input_method,
        });
    }

    /// Switches between Vietnamese Telex and VNI input methods at runtime.
    pub fn set_input_method(&mut self, input_method: ViInputMethod) {
        let mut cfg = self.config;
        cfg.input_method = input_method;
        self.update_config(cfg);
    }

    /// Processes a single character keystroke in Vietnamese Telex mode without allocating
    /// a return struct on the hot path.
    pub fn push_char_in_place(&mut self, ch: char) {
        self.raw_buffer.push(ch);
        // Foreign onset guard: Vietnamese syllables never start with 'z', 'f', or 'j'.
        // Keep raw ASCII verbatim so words like "zoom", "zero", "file", "java", "json"
        // are never mangled into "zôm", "zẻo", etc.
        if self.config.en_passthrough && starts_with_foreign_onset(&self.raw_buffer) {
            self.composed_text.clear();
            self.composed_text.push_str(&self.raw_buffer);
            return;
        }
        self.engine.process_key(ch, Mode::Vietnamese);
        self.sync_composed();
    }

    /// Processes a single character keystroke and returns a snapshot of `(composed, raw, is_valid_vn)`.
    pub fn push_char(&mut self, ch: char) -> ViTelexResult {
        self.push_char_in_place(ch);
        self.snapshot()
    }

    /// Processes a sequence of characters one by one.
    pub fn push_str(&mut self, s: &str) -> ViTelexResult {
        for ch in s.chars() {
            self.push_char_in_place(ch);
        }
        self.snapshot()
    }

    /// Deletes the last composed output character while preserving marks/tones on
    /// remaining vowels (e.g. `tiếng` -> `tiến`), keeping `raw_buffer` synchronized.
    pub fn backspace_in_place(&mut self) {
        if self.composed_text.is_empty() && self.raw_buffer.is_empty() {
            return;
        }
        if self.config.en_passthrough && starts_with_foreign_onset(&self.raw_buffer) {
            self.raw_buffer.pop();
            self.composed_text.clear();
            self.composed_text.push_str(&self.raw_buffer);
            return;
        }
        if self.is_d_stroke_abbreviation()
            || (self.raw_is_keystrokes && self.composed_text == self.raw_buffer)
        {
            // bamboo-core shows the raw keys of an invalid syllable (`ddii`, or `ddc` kept as `đc`):
            // dropping its last output char would leave literal keys (`ddi`, `dd`). Replay the keys
            // minus the last one instead, so what's left reads as Telex again (`đi`, `đ`).
            self.raw_buffer.pop();
            self.engine.reset();
            for ch in self.raw_buffer.chars() {
                self.engine.process_key(ch, Mode::Vietnamese);
            }
            self.sync_composed();
            return;
        }
        self.engine.remove_last_output_char();
        self.sync_composed();
        if self.composed_text.is_empty() {
            self.raw_buffer.clear();
            self.raw_is_keystrokes = true;
        } else if self.raw_is_keystrokes {
            // One output char can be several keystrokes (`ệ` = e,e,j). Re-derive the raw buffer
            // from the keys still backing the composition instead of popping a single keystroke,
            // so `vieetj` + Backspace gives raw `vieej` (not `vieet`) for composed `việ`.
            let remaining = self.engine.get_processed_str(OutputOptions::RAW);
            self.raw_buffer.clear();
            self.raw_buffer.push_str(&remaining);
        } else {
            self.raw_buffer.pop();
        }
    }

    /// Deletes the last composed output character and returns the updated snapshot.
    pub fn backspace(&mut self) -> ViTelexResult {
        self.backspace_in_place();
        self.snapshot()
    }

    /// Rebuilds the engine state from an existing word (e.g. when reopening the word
    /// before the cursor after deleting a space or moving the cursor) so subsequent
    /// Telex keys (including `d` -> `đ`, `a/e/o/w` vowel mods, and tones `s/f/r/x/j/z`)
    /// edit it identically to iOS Vietnamese Telex.
    pub fn rebuild_from_text(&mut self, word: &str) -> ViTelexResult {
        self.engine.reset();
        self.raw_buffer.clear();
        self.raw_is_keystrokes = false;
        let replay_keys = match self.config.input_method {
            ViInputMethod::Telex => word_to_telex_keys(word),
            ViInputMethod::Vni => word_to_vni_keys(word),
        };
        if !replay_keys.is_empty() {
            for ch in replay_keys.chars() {
                self.engine.process_key(ch, Mode::Vietnamese);
            }
            // Keep the replayed keystrokes as the raw buffer (not the shown text): Backspace and
            // further keys then edit the reopened word exactly like one typed just now
            // (`ddii` reopened, Backspace -> `đi`, not the literal `ddi`).
            self.raw_buffer.push_str(&replay_keys);
            self.raw_is_keystrokes = true;
            self.sync_composed();
            if self.composed_text == word {
                return self.snapshot();
            }
            self.raw_buffer.clear();
            self.raw_is_keystrokes = false;
        }
        // Fallback for non-standard/mixed text that cannot round-trip through keystroke replay.
        self.engine.reset();
        self.engine.rebuild_from_text(word);
        self.raw_buffer.push_str(word);
        self.sync_composed();
        self.snapshot()
    }

    /// Finalizes the current word on a word boundary (Space / Enter / punctuation)
    /// and resets the engine for the next word.
    pub fn commit_word(&mut self) -> String {
        self.commit_word_with_en_fst(None)
    }

    /// Finalizes the current word using an optional English FST lexicon to distinguish
    /// mangled English double-consonant words (`pass` -> `pas`, `error` -> `eror`, `coffee` -> `cofee`)
    /// from intentional Vietnamese Telex escapes (`tesst` -> `test`, `firsst` -> `first`, `userss` -> `users`).
    pub fn commit_word_with_en_fst(&mut self, en_fst: Option<&crate::lexicon_fst::LexiconFst>) -> String {
        let should_restore_raw = if self.config.en_passthrough
            && !self.raw_buffer.is_empty()
            && self.composed_text != self.raw_buffer
        {
            if starts_with_foreign_onset(&self.raw_buffer)
                || (!self.composed_text.is_ascii()
                    && !self.engine.is_valid_word()
                    && !self.is_d_stroke_abbreviation())
            {
                true
            } else if self.raw_buffer.len() >= 4
                && self.raw_buffer.is_ascii()
                && self.composed_text.is_ascii()
                && self.composed_text.len() < self.raw_buffer.len()
            {
                match en_fst {
                    Some(fst) if !fst.is_empty() => {
                        let raw_lower = self.raw_buffer.to_ascii_lowercase();
                        let comp_lower = self.composed_text.to_ascii_lowercase();
                        match fst.get(&raw_lower) {
                            Some(raw_freq) => {
                                let comp_freq = fst.get(&comp_lower).unwrap_or(0);
                                raw_freq > comp_freq
                            }
                            None => false,
                        }
                    }
                    _ => {
                        is_mangled_english_double_consonant(&self.raw_buffer, &self.composed_text)
                            && !is_telex_escaped_double_s_before_consonant(&self.raw_buffer)
                    }
                }
            } else {
                false
            }
        } else {
            false
        };

        let result = if should_restore_raw {
            self.raw_buffer.clone()
        } else {
            self.composed_text.clone()
        };
        self.reset();
        result
    }

    /// Clears the active composition and raw keystroke buffers.
    pub fn reset(&mut self) {
        self.engine.reset();
        self.raw_buffer.clear();
        self.composed_text.clear();
        self.raw_is_keystrokes = true;
    }

    /// Returns the current composed Vietnamese text without allocating.
    pub fn composed_text(&self) -> &str {
        &self.composed_text
    }

    /// Returns the parallel raw keystroke buffer without allocating.
    pub fn raw_buffer(&self) -> &str {
        &self.raw_buffer
    }

    /// Returns `true` if the current buffer forms a valid Vietnamese syllable.
    pub fn is_valid_vn(&self) -> bool {
        self.engine.is_valid_word()
    }

    /// Returns `true` when both composed and raw buffers are empty.
    pub fn is_empty(&self) -> bool {
        self.composed_text.is_empty() && self.raw_buffer.is_empty()
    }

    /// Returns an owned snapshot of the current engine state.
    pub fn snapshot(&self) -> ViTelexResult {
        ViTelexResult {
            composed: self.composed_text.clone(),
            raw: self.raw_buffer.clone(),
            is_valid_vn: self.is_valid_vn(),
        }
    }

    #[inline]
    fn sync_composed(&mut self) {
        self.composed_text.clear();
        self.composed_text.push_str(self.engine.output_str());
        // bamboo-core reverts an invalid syllable to its raw keys, so the common `đ`-abbreviations
        // (`đc`, `đt`, `đg`, `đk` …) flashed as `ddc` until Space expanded them. Keep the `đ`.
        if self.raw_is_keystrokes && self.composed_text == self.raw_buffer {
            if let Some(abbr) = d_stroke_abbreviation(&self.raw_buffer, self.config.input_method) {
                self.composed_text.clear();
                self.composed_text.push_str(&abbr);
            }
        }
    }

    /// `true` while the composition is a kept `đ` + consonants abbreviation (see [`d_stroke_abbreviation`]).
    fn is_d_stroke_abbreviation(&self) -> bool {
        self.raw_is_keystrokes
            && d_stroke_abbreviation(&self.raw_buffer, self.config.input_method)
                .is_some_and(|abbr| abbr == self.composed_text)
    }
}

/// Maps raw keys `dd` (Telex) / `d9` (VNI) followed only by consonant letters to `đ` + those
/// consonants (`ddc` -> `đc`, `DDT` -> `ĐT`). Returns `None` for anything containing a vowel (or a
/// Telex `w`/`d` modifier key), which bamboo-core handles itself.
fn d_stroke_abbreviation(raw: &str, method: ViInputMethod) -> Option<String> {
    let mut chars = raw.chars();
    let first = chars.next()?;
    let second = chars.next()?;
    if !first.eq_ignore_ascii_case(&'d') {
        return None;
    }
    let stroke_key_ok = match method {
        ViInputMethod::Telex => second.eq_ignore_ascii_case(&'d'),
        ViInputMethod::Vni => second == '9',
    };
    if !stroke_key_ok {
        return None;
    }
    let rest = chars.as_str();
    if rest.is_empty()
        || !rest.chars().all(|c| {
            c.is_ascii_alphabetic()
                && !matches!(c.to_ascii_lowercase(), 'a' | 'e' | 'i' | 'o' | 'u' | 'y' | 'w' | 'd')
        })
    {
        return None;
    }
    let mut out = String::with_capacity(rest.len() + 2);
    out.push(if first.is_ascii_uppercase() { 'Đ' } else { 'đ' });
    out.push_str(rest);
    Some(out)
}

/// Converts a Vietnamese word into its canonical Telex keystroke sequence so
/// replaying it into `bamboo-core` restores full live Telex editing state
/// (e.g. `"dau"` -> `"dau"` so next `'d'` -> `"đau"`, `"sữa"` -> `"suwax"` so next `'r'` -> `"sửa"`).
fn word_to_telex_keys(word: &str) -> String {
    let mut out = String::with_capacity(word.len() + 4);
    let mut tone_key: Option<char> = None;

    for ch in word.chars() {
        let is_upper = ch.is_uppercase();
        let lower = ch.to_lowercase().next().unwrap_or(ch);
        let (base, mod_key, tone): (char, Option<char>, Option<char>) = match lower {
            'đ' => ('d', Some('d'), None),
            'a' => ('a', None, None),
            'á' => ('a', None, Some('s')),
            'à' => ('a', None, Some('f')),
            'ả' => ('a', None, Some('r')),
            'ã' => ('a', None, Some('x')),
            'ạ' => ('a', None, Some('j')),
            'ă' => ('a', Some('w'), None),
            'ắ' => ('a', Some('w'), Some('s')),
            'ằ' => ('a', Some('w'), Some('f')),
            'ẳ' => ('a', Some('w'), Some('r')),
            'ẵ' => ('a', Some('w'), Some('x')),
            'ặ' => ('a', Some('w'), Some('j')),
            'â' => ('a', Some('a'), None),
            'ấ' => ('a', Some('a'), Some('s')),
            'ầ' => ('a', Some('a'), Some('f')),
            'ẩ' => ('a', Some('a'), Some('r')),
            'ẫ' => ('a', Some('a'), Some('x')),
            'ậ' => ('a', Some('a'), Some('j')),
            'e' => ('e', None, None),
            'é' => ('e', None, Some('s')),
            'è' => ('e', None, Some('f')),
            'ẻ' => ('e', None, Some('r')),
            'ẽ' => ('e', None, Some('x')),
            'ẹ' => ('e', None, Some('j')),
            'ê' => ('e', Some('e'), None),
            'ế' => ('e', Some('e'), Some('s')),
            'ề' => ('e', Some('e'), Some('f')),
            'ể' => ('e', Some('e'), Some('r')),
            'ễ' => ('e', Some('e'), Some('x')),
            'ệ' => ('e', Some('e'), Some('j')),
            'i' => ('i', None, None),
            'í' => ('i', None, Some('s')),
            'ì' => ('i', None, Some('f')),
            'ỉ' => ('i', None, Some('r')),
            'ĩ' => ('i', None, Some('x')),
            'ị' => ('i', None, Some('j')),
            'o' => ('o', None, None),
            'ó' => ('o', None, Some('s')),
            'ò' => ('o', None, Some('f')),
            'ỏ' => ('o', None, Some('r')),
            'õ' => ('o', None, Some('x')),
            'ọ' => ('o', None, Some('j')),
            'ô' => ('o', Some('o'), None),
            'ố' => ('o', Some('o'), Some('s')),
            'ồ' => ('o', Some('o'), Some('f')),
            'ổ' => ('o', Some('o'), Some('r')),
            'ỗ' => ('o', Some('o'), Some('x')),
            'ộ' => ('o', Some('o'), Some('j')),
            'ơ' => ('o', Some('w'), None),
            'ớ' => ('o', Some('w'), Some('s')),
            'ờ' => ('o', Some('w'), Some('f')),
            'ở' => ('o', Some('w'), Some('r')),
            'ỡ' => ('o', Some('w'), Some('x')),
            'ợ' => ('o', Some('w'), Some('j')),
            'u' => ('u', None, None),
            'ú' => ('u', None, Some('s')),
            'ù' => ('u', None, Some('f')),
            'ủ' => ('u', None, Some('r')),
            'ũ' => ('u', None, Some('x')),
            'ụ' => ('u', None, Some('j')),
            'ư' => ('u', Some('w'), None),
            'ứ' => ('u', Some('w'), Some('s')),
            'ừ' => ('u', Some('w'), Some('f')),
            'ử' => ('u', Some('w'), Some('r')),
            'ữ' => ('u', Some('w'), Some('x')),
            'ự' => ('u', Some('w'), Some('j')),
            'y' => ('y', None, None),
            'ý' => ('y', None, Some('s')),
            'ỳ' => ('y', None, Some('f')),
            'ỷ' => ('y', None, Some('r')),
            'ỹ' => ('y', None, Some('x')),
            'ỵ' => ('y', None, Some('j')),
            _ => (lower, None, None),
        };
        if is_upper {
            out.push(base.to_ascii_uppercase());
        } else {
            out.push(base);
        }
        if let Some(m) = mod_key {
            out.push(m);
        }
        if let Some(t) = tone {
            tone_key = Some(t);
        }
    }

    if let Some(t) = tone_key {
        out.push(t);
    }
    out
}

/// Converts a Vietnamese word into its canonical VNI keystroke sequence so
/// replaying it into `bamboo-core` in VNI mode restores full live editing state
/// (e.g. `"được"` -> `"d9uo7c5"`, `"tiếng"` -> `"tie6ng1"`).
fn word_to_vni_keys(word: &str) -> String {
    let mut out = String::with_capacity(word.len() + 4);
    let mut tone_key: Option<char> = None;

    for ch in word.chars() {
        let is_upper = ch.is_uppercase();
        let lower = ch.to_lowercase().next().unwrap_or(ch);
        let (base, mod_key, tone): (char, Option<char>, Option<char>) = match lower {
            'đ' => ('d', Some('9'), None),
            'a' => ('a', None, None),
            'á' => ('a', None, Some('1')),
            'à' => ('a', None, Some('2')),
            'ả' => ('a', None, Some('3')),
            'ã' => ('a', None, Some('4')),
            'ạ' => ('a', None, Some('5')),
            'ă' => ('a', Some('8'), None),
            'ắ' => ('a', Some('8'), Some('1')),
            'ằ' => ('a', Some('8'), Some('2')),
            'ẳ' => ('a', Some('8'), Some('3')),
            'ẵ' => ('a', Some('8'), Some('4')),
            'ặ' => ('a', Some('8'), Some('5')),
            'â' => ('a', Some('6'), None),
            'ấ' => ('a', Some('6'), Some('1')),
            'ầ' => ('a', Some('6'), Some('2')),
            'ẩ' => ('a', Some('6'), Some('3')),
            'ẫ' => ('a', Some('6'), Some('4')),
            'ậ' => ('a', Some('6'), Some('5')),
            'e' => ('e', None, None),
            'é' => ('e', None, Some('1')),
            'è' => ('e', None, Some('2')),
            'ẻ' => ('e', None, Some('3')),
            'ẽ' => ('e', None, Some('4')),
            'ẹ' => ('e', None, Some('5')),
            'ê' => ('e', Some('6'), None),
            'ế' => ('e', Some('6'), Some('1')),
            'ề' => ('e', Some('6'), Some('2')),
            'ể' => ('e', Some('6'), Some('3')),
            'ễ' => ('e', Some('6'), Some('4')),
            'ệ' => ('e', Some('6'), Some('5')),
            'i' => ('i', None, None),
            'í' => ('i', None, Some('1')),
            'ì' => ('i', None, Some('2')),
            'ỉ' => ('i', None, Some('3')),
            'ĩ' => ('i', None, Some('4')),
            'ị' => ('i', None, Some('5')),
            'o' => ('o', None, None),
            'ó' => ('o', None, Some('1')),
            'ò' => ('o', None, Some('2')),
            'ỏ' => ('o', None, Some('3')),
            'õ' => ('o', None, Some('4')),
            'ọ' => ('o', None, Some('5')),
            'ô' => ('o', Some('6'), None),
            'ố' => ('o', Some('6'), Some('1')),
            'ồ' => ('o', Some('6'), Some('2')),
            'ổ' => ('o', Some('6'), Some('3')),
            'ỗ' => ('o', Some('6'), Some('4')),
            'ộ' => ('o', Some('6'), Some('5')),
            'ơ' => ('o', Some('7'), None),
            'ớ' => ('o', Some('7'), Some('1')),
            'ờ' => ('o', Some('7'), Some('2')),
            'ở' => ('o', Some('7'), Some('3')),
            'ỡ' => ('o', Some('7'), Some('4')),
            'ợ' => ('o', Some('7'), Some('5')),
            'u' => ('u', None, None),
            'ú' => ('u', None, Some('1')),
            'ù' => ('u', None, Some('2')),
            'ủ' => ('u', None, Some('3')),
            'ũ' => ('u', None, Some('4')),
            'ụ' => ('u', None, Some('5')),
            'ư' => ('u', Some('7'), None),
            'ứ' => ('u', Some('7'), Some('1')),
            'ừ' => ('u', Some('7'), Some('2')),
            'ử' => ('u', Some('7'), Some('3')),
            'ữ' => ('u', Some('7'), Some('4')),
            'ự' => ('u', Some('7'), Some('5')),
            'y' => ('y', None, None),
            'ý' => ('y', None, Some('1')),
            'ỳ' => ('y', None, Some('2')),
            'ỷ' => ('y', None, Some('3')),
            'ỹ' => ('y', None, Some('4')),
            'ỵ' => ('y', None, Some('5')),
            _ => (lower, None, None),
        };
        if is_upper {
            out.push(base.to_ascii_uppercase());
        } else {
            out.push(base);
        }
        if let Some(m) = mod_key {
            out.push(m);
        }
        if let Some(t) = tone {
            tone_key = Some(t);
        }
    }

    if let Some(t) = tone_key {
        out.push(t);
    }
    out
}

/// Returns `true` when `raw` starts with a non-Vietnamese consonant (`z`, `f`, `j`)
/// so words like `zoom`, `zero`, `file`, `free`, `java`, `json` pass through untouched.
#[inline]
fn starts_with_foreign_onset(raw: &str) -> bool {
    matches!(
        raw.as_bytes().first().map(|b| b.to_ascii_lowercase()),
        Some(b'z' | b'f' | b'j')
    )
}

/// Detects English words mangled by Telex double-tone escape dropping one consonant
/// (e.g. `pass` -> `pas`, `boss` -> `bos`, `error` -> `eror`, `sorry` -> `sory`,
/// `buffer` -> `bufer`, `coffee` -> `cofee`, `staff` -> `staf`, `arrow` -> `arow`)
/// while preserving intentional short Telex escapes (`ass`->`as`, `aaa`->`aa`, `ddd`->`dd`, `www`->`ww`).
#[inline]
fn is_mangled_english_double_consonant(raw: &str, composed: &str) -> bool {
    if raw.len() < 4 || !raw.is_ascii() || !composed.is_ascii() || composed.len() >= raw.len() {
        return false;
    }
    let bytes = raw.as_bytes();
    for pair in bytes.windows(2) {
        let a = pair[0].to_ascii_lowercase();
        let b = pair[1].to_ascii_lowercase();
        if a == b && matches!(a, b's' | b'f' | b'r' | b'x' | b'j') {
            return true;
        }
    }
    false
}

/// Fallback heuristic (when `en.fst` is unavailable): `ss` followed by a consonant
/// (`tesst` -> `test`, `firsst` -> `first`, `lasst` -> `last`) or trailing `rss`/`lss`/`nss`
/// (`userss` -> `users`) is an intentional Telex tone escape, NOT an English double-s word.
#[inline]
fn is_telex_escaped_double_s_before_consonant(raw: &str) -> bool {
    let b = raw.as_bytes();
    for i in 0..b.len().saturating_sub(1) {
        if b[i].eq_ignore_ascii_case(&b's') && b[i + 1].eq_ignore_ascii_case(&b's') {
            if i + 2 < b.len() {
                let next = b[i + 2].to_ascii_lowercase();
                if !matches!(next, b'a' | b'e' | b'i' | b'o' | b'u' | b'y') {
                    return true;
                }
            } else if i > 0 {
                let prev = b[i - 1].to_ascii_lowercase();
                if !matches!(prev, b'a' | b'e' | b'i' | b'o' | b'u' | b'y') {
                    return true;
                }
            }
        }
    }
    false
}

#[cfg(test)]
mod tests {
    use super::*;

    fn type_word(input: &str) -> String {
        let mut engine = ViTelexEngine::new();
        engine.push_str(input).composed
    }

    fn type_word_with_config(input: &str, config: ViTelexConfig) -> String {
        let mut engine = ViTelexEngine::with_config(config);
        engine.push_str(input).composed
    }

    // --- đ + consonant abbreviations (đc, đt, đg) never flash raw `ddc` ---

    #[test]
    fn test_d_stroke_abbreviation_keeps_d_stroke_while_typing() {
        let mut engine = ViTelexEngine::new();
        assert_eq!(engine.push_char('d').composed, "d");
        assert_eq!(engine.push_char('d').composed, "đ");
        let res = engine.push_char('c');
        assert_eq!(res.composed, "đc");
        assert_eq!(res.raw, "ddc");
        assert_eq!(engine.commit_word(), "đc");
    }

    #[test]
    fn test_d_stroke_abbreviation_variants() {
        assert_eq!(type_word("ddt"), "đt");
        assert_eq!(type_word("ddg"), "đg");
        assert_eq!(type_word("DDC"), "ĐC");
        assert_eq!(type_word("Ddk"), "Đk");
        // Vowels / modifiers still go through bamboo-core unchanged.
        assert_eq!(type_word("dduowcj"), "được");
        assert_eq!(type_word("ddi"), "đi");
        assert_eq!(type_word("ddd"), "dd");
    }

    #[test]
    fn test_d_stroke_abbreviation_backspace() {
        let mut engine = ViTelexEngine::new();
        engine.push_str("ddc");
        assert_eq!(engine.backspace().composed, "đ");
    }

    #[test]
    fn test_backspace_invalid_syllable_reads_as_telex_again() {
        let mut engine = ViTelexEngine::new();
        engine.push_str("ddii");
        let r = engine.backspace();
        assert_eq!(r.composed, "đi");
        assert_eq!(r.raw, "ddi");
        assert_eq!(engine.backspace().composed, "đ");
    }

    #[test]
    fn test_reopened_word_edits_like_freshly_typed() {
        let mut engine = ViTelexEngine::new();
        // Autocorrect undo / backspace into a word: rebuild from the shown text.
        let r = engine.rebuild_from_text("ddii");
        assert_eq!(r.composed, "ddii");
        assert_eq!(engine.backspace().composed, "đi");

        let r = engine.rebuild_from_text("tiếng");
        assert_eq!(r.composed, "tiếng");
        assert_eq!(engine.backspace().composed, "tiến");
        assert_eq!(engine.backspace().composed, "tiế");
        assert_eq!(engine.push_char('n').composed, "tiến");
        assert_eq!(engine.push_char('g').composed, "tiếng");
        assert_eq!(engine.commit_word(), "tiếng");

        // Reopen and change the tone.
        engine.rebuild_from_text("được");
        assert_eq!(engine.backspace().composed, "đượ");
        assert_eq!(engine.push_char('c').composed, "được");
        assert_eq!(engine.push_char('s').composed, "được".replace('ợ', "ớ"));

        // Reopen a plain/English word: unchanged behaviour.
        engine.rebuild_from_text("test");
        assert_eq!(engine.commit_word(), "test");
        engine.rebuild_from_text("chào");
        assert_eq!(engine.backspace().composed, "chà");
        assert_eq!(engine.push_char('o').composed, "chào");
    }

    #[test]
    fn test_d_stroke_abbreviation_vni() {
        let config = ViTelexConfig { input_method: ViInputMethod::Vni, ..ViTelexConfig::default() };
        assert_eq!(type_word_with_config("d9c", config), "đc");
    }

    // --- w -> ư, W -> Ư, ww -> w, and core Telex diacritics ---

    #[test]
    fn test_w_to_u_horn() {
        assert_eq!(type_word("w"), "ư");
    }

    #[test]
    fn test_upper_w_to_upper_u_horn() {
        assert_eq!(type_word("W"), "Ư");
    }

    #[test]
    fn test_ww_escapes_to_w() {
        assert_eq!(type_word("ww"), "w");
    }

    #[test]
    fn test_upper_ww_escapes_to_upper_w() {
        assert_eq!(type_word("WW"), "W");
    }

    #[test]
    fn test_w_after_consonant_nhw() {
        assert_eq!(type_word("nhw"), "như");
    }

    #[test]
    fn test_aw_to_a_breve() {
        assert_eq!(type_word("aw"), "ă");
    }

    #[test]
    fn test_ow_to_o_horn() {
        assert_eq!(type_word("ow"), "ơ");
    }

    #[test]
    fn test_dd_to_d_stroke_and_ddd_escape() {
        assert_eq!(type_word("dd"), "đ");
        assert_eq!(type_word("ddd"), "dd");
    }

    #[test]
    fn test_circumflex_vowels() {
        assert_eq!(type_word("aa"), "â");
        assert_eq!(type_word("ee"), "ê");
        assert_eq!(type_word("oo"), "ô");
    }

    // --- gi / qu edge cases ---

    #[test]
    fn test_gi_gia_sac() {
        assert_eq!(type_word("gias"), "giá");
    }

    #[test]
    fn test_gi_gi_huyen() {
        assert_eq!(type_word("gif"), "gì");
    }

    #[test]
    fn test_gi_giup_sac() {
        assert_eq!(type_word("giups"), "giúp");
    }

    #[test]
    fn test_qu_qua_huyen() {
        assert_eq!(type_word("quaf"), "quà");
    }

    #[test]
    fn test_qu_quy_sac() {
        assert_eq!(type_word("quys"), "quý");
    }

    #[test]
    fn test_qu_quan_sac() {
        assert_eq!(type_word("quans"), "quán");
    }

    // --- uô / ươ compound vowel edge cases ---

    #[test]
    fn test_uow_duoc() {
        assert_eq!(type_word("dduocwj"), "được");
        assert_eq!(type_word("dduowcj"), "được");
    }

    #[test]
    fn test_uow_huou() {
        assert_eq!(type_word("huouw"), "hươu");
    }

    #[test]
    fn test_uw_luu() {
        assert_eq!(type_word("luuw"), "lưu");
    }

    #[test]
    fn test_uow_nguoi() {
        assert_eq!(type_word("nguoiwf"), "người");
    }

    #[test]
    fn test_ie_tieng() {
        assert_eq!(type_word("tieengs"), "tiếng");
    }

    #[test]
    fn test_uo_muon() {
        assert_eq!(type_word("muoons"), "muốn");
    }

    #[test]
    fn test_uow_nuoc() {
        assert_eq!(type_word("nuocws"), "nước");
    }

    // --- Modern iOS tone (ToneStyle::Traditional) vs Classic tone (ToneStyle::Modern) ---

    #[test]
    fn test_modern_ios_tone_hoa_sac() {
        let cfg = ViTelexConfig {
            modern_ios_tone: true,
            ..Default::default()
        };
        assert_eq!(type_word_with_config("hoas", cfg), "hoá");
    }

    #[test]
    fn test_classic_tone_hoa_sac() {
        let cfg = ViTelexConfig {
            modern_ios_tone: false,
            ..Default::default()
        };
        assert_eq!(type_word_with_config("hoas", cfg), "hóa");
    }

    #[test]
    fn test_modern_ios_tone_hoa_huyen() {
        let cfg = ViTelexConfig {
            modern_ios_tone: true,
            ..Default::default()
        };
        assert_eq!(type_word_with_config("hoaf", cfg), "hoà");
    }

    #[test]
    fn test_classic_tone_hoa_huyen() {
        let cfg = ViTelexConfig {
            modern_ios_tone: false,
            ..Default::default()
        };
        assert_eq!(type_word_with_config("hoaf", cfg), "hòa");
    }

    #[test]
    fn test_modern_ios_tone_thuy_hoi() {
        let cfg = ViTelexConfig {
            modern_ios_tone: true,
            ..Default::default()
        };
        assert_eq!(type_word_with_config("thuyr", cfg), "thuỷ");
    }

    #[test]
    fn test_classic_tone_thuy_hoi() {
        let cfg = ViTelexConfig {
            modern_ios_tone: false,
            ..Default::default()
        };
        assert_eq!(type_word_with_config("thuyr", cfg), "thủy");
    }

    #[test]
    fn test_modern_vs_classic_tone_khoe_hoi() {
        let modern = ViTelexConfig {
            modern_ios_tone: true,
            ..Default::default()
        };
        let classic = ViTelexConfig {
            modern_ios_tone: false,
            ..Default::default()
        };
        assert_eq!(type_word_with_config("khoer", modern), "khoẻ");
        assert_eq!(type_word_with_config("khoer", classic), "khỏe");
    }

    // --- Smart English passthrough ---

    #[test]
    fn test_en_passthrough_yes() {
        // While typing, "yes" is a valid Vietnamese prefix (e.g. "yesen" -> "yến"),
        // so it resolves to raw English "yes" when committed at a word boundary.
        let mut engine = ViTelexEngine::new();
        engine.push_str("yes");
        assert!(!engine.is_valid_vn());
        assert_eq!(engine.commit_word(), "yes");

        // Confirm continuing with "en" still forms valid Vietnamese "yến".
        engine.push_str("yesen");
        assert!(engine.is_valid_vn());
        assert_eq!(engine.commit_word(), "yến");
    }

    #[test]
    fn test_commit_word_preserves_ww_and_ddd_escapes() {
        let mut engine = ViTelexEngine::new();
        engine.push_str("ww");
        assert_eq!(engine.commit_word(), "w");

        engine.push_str("ddd");
        assert_eq!(engine.commit_word(), "dd");
    }

    #[test]
    fn test_en_passthrough_word() {
        assert_eq!(type_word("word"), "word");
    }

    #[test]
    fn test_en_passthrough_browser() {
        assert_eq!(type_word("browser"), "browser");
    }

    #[test]
    fn test_en_passthrough_server() {
        assert_eq!(type_word("server"), "server");
    }

    #[test]
    fn test_en_passthrough_focus() {
        assert_eq!(type_word("focus"), "focus");
    }

    #[test]
    fn test_en_passthrough_wifi() {
        assert_eq!(type_word("wifi"), "wifi");
    }

    #[test]
    fn test_en_passthrough_just() {
        assert_eq!(type_word("just"), "just");
    }

    #[test]
    fn test_en_passthrough_ferry() {
        assert_eq!(type_word("ferry"), "ferry");
    }

    // --- Backspace (remove_last_output_char keeping remaining marks) ---

    #[test]
    fn test_backspace_keeps_remaining_marks_tieng_to_tien() {
        let mut engine = ViTelexEngine::new();
        engine.push_str("tieengs");
        assert_eq!(engine.composed_text(), "tiếng");

        let res = engine.backspace();
        assert_eq!(res.composed, "tiến");
    }

    #[test]
    fn test_backspace_multiple_steps_to_empty() {
        let mut engine = ViTelexEngine::new();
        engine.push_str("tieengs");
        assert_eq!(engine.composed_text(), "tiếng");

        assert_eq!(engine.backspace().composed, "tiến");
        assert_eq!(engine.backspace().composed, "tiế");
        assert_eq!(engine.backspace().composed, "ti");
        assert_eq!(engine.backspace().composed, "t");

        let final_res = engine.backspace();
        assert_eq!(final_res.composed, "");
        assert_eq!(final_res.raw, "");
        assert!(engine.is_empty());
    }

    #[test]
    fn test_backspace_keeps_raw_in_sync_with_composed() {
        let mut engine = ViTelexEngine::new();
        engine.push_str("vieetj");
        assert_eq!(engine.composed_text(), "việt");
        let res = engine.backspace();
        assert_eq!(res.composed, "việ");
        // Old behaviour popped one keystroke and left raw `vieet` (a `t` no longer on screen).
        assert_eq!(res.raw, "vieej");
        // Replaying the raw buffer must reproduce exactly what is on screen.
        let mut replay = ViTelexEngine::new();
        assert_eq!(replay.push_str(&res.raw).composed, res.composed);
    }

    #[test]
    fn test_backspace_raw_replays_to_composed_for_every_prefix() {
        for word in ["dduwowcj", "nguwowif", "tieengs", "hoaf", "thuyr", "quaf", "gias"] {
            let mut engine = ViTelexEngine::new();
            engine.push_str(word);
            while !engine.is_empty() {
                let res = engine.backspace();
                let mut replay = ViTelexEngine::new();
                assert_eq!(
                    replay.push_str(&res.raw).composed,
                    res.composed,
                    "raw `{}` must replay to composed `{}` (from `{}`)",
                    res.raw,
                    res.composed,
                    word
                );
            }
        }
    }

    #[test]
    fn test_backspace_on_empty_is_noop() {
        let mut engine = ViTelexEngine::new();
        let res = engine.backspace();
        assert_eq!(res.composed, "");
        assert_eq!(res.raw, "");
        assert!(engine.is_empty());
    }

    // --- rebuild_from_text ---

    #[test]
    fn test_rebuild_from_text_add_tone() {
        let mut engine = ViTelexEngine::new();
        let rebuilt = engine.rebuild_from_text("tiêng");
        assert_eq!(rebuilt.composed, "tiêng");
        // The raw buffer holds keystrokes, like a word typed just now.
        assert_eq!(rebuilt.raw, "tieeng");

        let after_tone = engine.push_char('s');
        assert_eq!(after_tone.composed, "tiếng");
    }

    #[test]
    fn test_rebuild_from_text_plain_ascii_then_circumflex_and_tone() {
        let mut engine = ViTelexEngine::new();
        engine.rebuild_from_text("tieng");
        engine.push_char('e');
        let after_tone = engine.push_char('s');
        assert_eq!(after_tone.composed, "tiếng");
    }

    #[test]
    fn test_rebuild_from_text_reopen_accented_word_and_backspace() {
        let mut engine = ViTelexEngine::new();
        let rebuilt = engine.rebuild_from_text("tiếng");
        assert_eq!(rebuilt.composed, "tiếng");

        let after_bs = engine.backspace();
        assert_eq!(after_bs.composed, "tiến");
    }

    #[test]
    fn test_rebuild_from_text_respects_tone_style() {
        let mut engine = ViTelexEngine::new();
        engine.rebuild_from_text("hoa");
        assert_eq!(engine.push_char('s').composed, "hoá");

        engine.set_config(false, true, true);
        engine.rebuild_from_text("hoa");
        assert_eq!(engine.push_char('s').composed, "hóa");
    }

    #[test]
    fn test_rebuild_from_text_replace_tone_and_backspace_repair() {
        let mut engine = ViTelexEngine::new();
        // Direct tone replacement on already-committed word: "sữa" + 'r' -> "sửa"
        assert_eq!(engine.rebuild_from_text("sữa").composed, "sữa");
        assert_eq!(engine.push_char('r').composed, "sửa");

        // Remove tone on already-committed word: "sữa" + 'z' -> "sưa"
        assert_eq!(engine.rebuild_from_text("sữa").composed, "sữa");
        assert_eq!(engine.push_char('z').composed, "sưa");

        // Backspace last char of "sữa" -> "sữ" (tone stays on ư), then re-type 'a' + 'r' -> "sửa"
        assert_eq!(engine.rebuild_from_text("sữa").composed, "sữa");
        assert_eq!(engine.backspace().composed, "sữ");
        assert_eq!(engine.push_char('a').composed, "sữa");
        assert_eq!(engine.push_char('r').composed, "sửa");

        // Change tone on multi-char word: "tiếng" + 'f' -> "tiềng"
        assert_eq!(engine.rebuild_from_text("tiếng").composed, "tiếng");
        assert_eq!(engine.push_char('f').composed, "tiềng");

        // Reopen plain word and apply Telex 'd' -> 'đ' and vowel mod 'a' -> 'â':
        // "dau" + 'd' -> "đau", "dau" + 'a' -> "dâu", "dau" + 'a' + 's' -> "dấu"
        assert_eq!(engine.rebuild_from_text("dau").composed, "dau");
        assert_eq!(engine.push_char('d').composed, "đau");

        assert_eq!(engine.rebuild_from_text("dau").composed, "dau");
        assert_eq!(engine.push_char('a').composed, "dâu");
        assert_eq!(engine.push_char('s').composed, "dấu");
    }

    // --- Parallel raw_buffer, reset, and runtime config updates ---

    #[test]
    fn test_parallel_raw_buffer_preserves_wfh_shortcut() {
        let mut engine = ViTelexEngine::new();
        let res = engine.push_str("wfh");
        assert_eq!(res.raw, "wfh");
        assert_eq!(engine.raw_buffer(), "wfh");
    }

    #[test]
    fn test_parallel_raw_buffer_tracks_vietnamese_keystrokes() {
        let mut engine = ViTelexEngine::new();
        let res = engine.push_str("tieengs");
        assert_eq!(res.composed, "tiếng");
        assert_eq!(res.raw, "tieengs");
        assert!(res.is_valid_vn);
    }

    #[test]
    fn test_reset_clears_all_state() {
        let mut engine = ViTelexEngine::new();
        engine.push_str("vieetj");
        assert_eq!(engine.composed_text(), "việt");
        assert_eq!(engine.raw_buffer(), "vieetj");

        engine.reset();
        assert!(engine.is_empty());
        assert_eq!(engine.composed_text(), "");
        assert_eq!(engine.raw_buffer(), "");

        // Engine remains usable after reset.
        assert_eq!(engine.push_str("nam").composed, "nam");
    }

    #[test]
    fn test_runtime_config_update_switches_tone_and_w_to_u() {
        let mut engine = ViTelexEngine::new();
        assert_eq!(engine.push_str("thuyr").composed, "thuỷ");

        engine.reset();
        engine.set_config(false, false, true);
        assert_eq!(engine.push_str("thuyr").composed, "thủy");

        engine.reset();
        assert_eq!(engine.push_str("w").composed, "w");
    }

    // ========================================================================
    // VNI Input Method Tests (>= 15 unit tests)
    // ========================================================================

    fn type_vni(input: &str) -> String {
        let cfg = ViTelexConfig {
            input_method: ViInputMethod::Vni,
            ..Default::default()
        };
        type_word_with_config(input, cfg)
    }

    #[test]
    fn test_vni_tone_sac_1() {
        assert_eq!(type_vni("a1"), "á");
    }

    #[test]
    fn test_vni_tone_huyen_2() {
        assert_eq!(type_vni("a2"), "à");
    }

    #[test]
    fn test_vni_tone_hoi_3() {
        assert_eq!(type_vni("a3"), "ả");
    }

    #[test]
    fn test_vni_tone_nga_4() {
        assert_eq!(type_vni("a4"), "ã");
    }

    #[test]
    fn test_vni_tone_nang_5() {
        assert_eq!(type_vni("a5"), "ạ");
    }

    #[test]
    fn test_vni_circumflex_6_a_e_o() {
        assert_eq!(type_vni("a6"), "â");
        assert_eq!(type_vni("e6"), "ê");
        assert_eq!(type_vni("o6"), "ô");
    }

    #[test]
    fn test_vni_breve_8_a() {
        assert_eq!(type_vni("a8"), "ă");
    }

    #[test]
    fn test_vni_horn_7_o_and_u() {
        assert_eq!(type_vni("o7"), "ơ");
        assert_eq!(type_vni("u7"), "ư");
    }

    #[test]
    fn test_vni_d_stroke_9() {
        assert_eq!(type_vni("d9"), "đ");
        assert_eq!(type_vni("D9"), "Đ");
    }

    #[test]
    fn test_vni_compound_word_tieng_viet() {
        assert_eq!(type_vni("tie6ng1"), "tiếng");
        assert_eq!(type_vni("vie6t5"), "việt");
    }

    #[test]
    fn test_vni_compound_word_nguoi_duoc_khong() {
        assert_eq!(type_vni("nguo7i2"), "người");
        assert_eq!(type_vni("d9uo7c5"), "được");
        assert_eq!(type_vni("kho6ng"), "không");
    }

    #[test]
    fn test_vni_modern_vs_classic_tone_placement() {
        let modern = ViTelexConfig {
            modern_ios_tone: true,
            input_method: ViInputMethod::Vni,
            ..Default::default()
        };
        let classic = ViTelexConfig {
            modern_ios_tone: false,
            input_method: ViInputMethod::Vni,
            ..Default::default()
        };
        assert_eq!(type_word_with_config("hoa2", modern), "hoà");
        assert_eq!(type_word_with_config("hoa2", classic), "hòa");
        assert_eq!(type_word_with_config("thuy3", modern), "thuỷ");
        assert_eq!(type_word_with_config("thuy3", classic), "thủy");
    }

    #[test]
    fn test_vni_remove_tone_with_0() {
        assert_eq!(type_vni("a10"), "a");
        assert_eq!(type_vni("kho6ng10"), "không");
    }

    #[test]
    fn test_vni_double_digit_escape() {
        assert_eq!(type_vni("a11"), "a1");
        assert_eq!(type_vni("d99"), "d9");
    }

    #[test]
    fn test_vni_backspace_preserves_remaining_marks() {
        let mut engine = ViTelexEngine::with_config(ViTelexConfig {
            input_method: ViInputMethod::Vni,
            ..Default::default()
        });
        engine.push_str("tie6ng1");
        assert_eq!(engine.composed_text(), "tiếng");
        let after = engine.backspace();
        assert_eq!(after.composed, "tiến");
    }

    #[test]
    fn test_vni_rebuild_from_text_and_edit_tone() {
        let mut engine = ViTelexEngine::with_config(ViTelexConfig {
            input_method: ViInputMethod::Vni,
            ..Default::default()
        });
        let res = engine.rebuild_from_text("hoa");
        assert_eq!(res.composed, "hoa");
        let with_tone = engine.push_char('2');
        assert_eq!(with_tone.composed, "hoà");
    }

    #[test]
    fn test_vni_english_passthrough_no_telex_interference() {
        // In VNI mode, Telex letters like 's', 'f', 'w', 'r' never corrupt English words!
        assert_eq!(type_vni("server"), "server");
        assert_eq!(type_vni("wifi"), "wifi");
        assert_eq!(type_vni("hello"), "hello");
    }

    #[test]
    fn test_vni_runtime_switch_between_telex_and_vni_preserves_config() {
        let mut engine = ViTelexEngine::new();
        assert_eq!(engine.config().input_method, ViInputMethod::Telex);
        assert_eq!(engine.push_str("as").composed, "á");

        engine.set_input_method(ViInputMethod::Vni);
        assert_eq!(engine.config().input_method, ViInputMethod::Vni);
        assert_eq!(engine.push_str("a1").composed, "á");

        // Updating tone config must preserve VNI input method.
        engine.reset();
        engine.set_config(false, true, true);
        assert_eq!(engine.config().input_method, ViInputMethod::Vni);
        assert_eq!(engine.push_str("hoa2").composed, "hòa");

        // Switch back to Telex.
        engine.set_input_method(ViInputMethod::Telex);
        assert_eq!(engine.push_str("hoaf").composed, "hòa");
    }
}
