//! Zero-allocation Korean 2-beolsik (두벌식) Hangul composition FSM.
//!
//! Supports:
//! - Full Unicode Hangul syllable composition (19 choseong, 21 jungseong, 28 jongseong)
//! - All 7 compound vowels (`ㅘ`, `ㅙ`, `ㅚ`, `ㅝ`, `ㅞ`, `ㅟ`, `ㅢ`)
//! - All 11 double batchim (`ㄳ`, `ㄵ`, `ㄶ`, `ㄺ`, `ㄻ`, `ㄼ`, `ㄽ`, `ㄾ`, `ㄿ`, `ㅀ`, `ㅄ`)
//! - Independent tense consonants (`ㄲ`, `ㄸ`, `ㅃ`, `ㅆ`, `ㅉ`) and shifted vowels (`ㅒ`, `ㅖ`)
//! - Full Dokkaebibul (도깨비불) syllable splitting for both single and double batchim
//! - Jamo-level Backspace decomposition (`닭` -> `달` -> `다` -> `ㄷ` -> empty)
//! - Multi-syllable `committed_word_prefix` tracking so `full_word()` yields complete
//!   Korean words (e.g. `안녕`) for Text Replacement and prediction strip lookups.

use std::time::Instant;

const HANGUL_BASE: u32 = 0xAC00;

/// Maximum tap interval (ms) for double-tap tense consonant conversion (`ㄱㄱ->ㄲ`, etc.)
/// when `double_tap_tense` is enabled. Slower taps (>320ms) preserve Korean chat slang
/// (`ㄱㄱ`, `ㄷㄷ`, `ㅂㅂ`, `ㅅㅅ`, `ㅈㅈ`) and normal batchim+onset words (`국기`, `밥배`).
pub const DOUBLE_TAP_TENSE_WINDOW_MS: u64 = 320;

const CHOSEONG: [char; 19] = [
    'ㄱ', 'ㄲ', 'ㄴ', 'ㄷ', 'ㄸ', 'ㄹ', 'ㅁ', 'ㅂ', 'ㅃ', 'ㅅ', 'ㅆ', 'ㅇ', 'ㅈ', 'ㅉ', 'ㅊ', 'ㅋ',
    'ㅌ', 'ㅍ', 'ㅎ',
];

const JUNGSEONG: [char; 21] = [
    'ㅏ', 'ㅐ', 'ㅑ', 'ㅒ', 'ㅓ', 'ㅔ', 'ㅕ', 'ㅖ', 'ㅗ', 'ㅘ', 'ㅙ', 'ㅚ', 'ㅛ', 'ㅜ', 'ㅝ', 'ㅞ',
    'ㅟ', 'ㅠ', 'ㅡ', 'ㅢ', 'ㅣ',
];

#[inline]
const fn choseong_index(ch: char) -> Option<u8> {
    match ch {
        'ㄱ' => Some(0),
        'ㄲ' => Some(1),
        'ㄴ' => Some(2),
        'ㄷ' => Some(3),
        'ㄸ' => Some(4),
        'ㄹ' => Some(5),
        'ㅁ' => Some(6),
        'ㅂ' => Some(7),
        'ㅃ' => Some(8),
        'ㅅ' => Some(9),
        'ㅆ' => Some(10),
        'ㅇ' => Some(11),
        'ㅈ' => Some(12),
        'ㅉ' => Some(13),
        'ㅊ' => Some(14),
        'ㅋ' => Some(15),
        'ㅌ' => Some(16),
        'ㅍ' => Some(17),
        'ㅎ' => Some(18),
        _ => None,
    }
}

#[inline]
const fn jungseong_index(ch: char) -> Option<u8> {
    match ch {
        'ㅏ' => Some(0),
        'ㅐ' => Some(1),
        'ㅑ' => Some(2),
        'ㅒ' => Some(3),
        'ㅓ' => Some(4),
        'ㅔ' => Some(5),
        'ㅕ' => Some(6),
        'ㅖ' => Some(7),
        'ㅗ' => Some(8),
        'ㅘ' => Some(9),
        'ㅙ' => Some(10),
        'ㅚ' => Some(11),
        'ㅛ' => Some(12),
        'ㅜ' => Some(13),
        'ㅝ' => Some(14),
        'ㅞ' => Some(15),
        'ㅟ' => Some(16),
        'ㅠ' => Some(17),
        'ㅡ' => Some(18),
        'ㅢ' => Some(19),
        'ㅣ' => Some(20),
        _ => None,
    }
}

/// Maps a single consonant jamo to its jongseong index (1..=27).
/// Note: `ㄸ`, `ㅃ`, `ㅉ` cannot be jongseong and return `None`.
#[inline]
const fn jongseong_index(ch: char) -> Option<u8> {
    match ch {
        'ㄱ' => Some(1),
        'ㄲ' => Some(2),
        'ㄴ' => Some(4),
        'ㄷ' => Some(7),
        'ㄹ' => Some(8),
        'ㅁ' => Some(16),
        'ㅂ' => Some(17),
        'ㅅ' => Some(19),
        'ㅆ' => Some(20),
        'ㅇ' => Some(21),
        'ㅈ' => Some(22),
        'ㅊ' => Some(23),
        'ㅋ' => Some(24),
        'ㅌ' => Some(25),
        'ㅍ' => Some(26),
        'ㅎ' => Some(27),
        _ => None,
    }
}

/// Combines two jungseong indices into one of the 7 compound vowels (복모음).
#[inline]
const fn combine_jungseong(first: u8, second: u8) -> Option<u8> {
    match (first, second) {
        (8, 0) => Some(9),   // ㅗ + ㅏ -> ㅘ
        (8, 1) => Some(10),  // ㅗ + ㅐ -> ㅙ
        (8, 20) => Some(11), // ㅗ + ㅣ -> ㅚ
        (13, 4) => Some(14), // ㅜ + ㅓ -> ㅝ
        (13, 5) => Some(15), // ㅜ + ㅔ -> ㅞ
        (13, 20) => Some(16), // ㅜ + ㅣ -> ㅟ
        (18, 20) => Some(19), // ㅡ + ㅣ -> ㅢ
        _ => None,
    }
}

/// Splits one of the 7 compound vowels back into `(first_jung, second_jung)`.
#[inline]
const fn split_jungseong(jung: u8) -> Option<(u8, u8)> {
    match jung {
        9 => Some((8, 0)),   // ㅘ -> ㅗ + ㅏ
        10 => Some((8, 1)),  // ㅙ -> ㅗ + ㅐ
        11 => Some((8, 20)), // ㅚ -> ㅗ + ㅣ
        14 => Some((13, 4)), // ㅝ -> ㅜ + ㅓ
        15 => Some((13, 5)), // ㅞ -> ㅜ + ㅔ
        16 => Some((13, 20)), // ㅟ -> ㅜ + ㅣ
        19 => Some((18, 20)), // ㅢ -> ㅡ + ㅣ
        _ => None,
    }
}

/// Combines an existing single jongseong index with an incoming consonant into one of the 11 double batchim.
#[inline]
const fn combine_jongseong(first_jong: u8, second_ch: char) -> Option<u8> {
    match (first_jong, second_ch) {
        (1, 'ㅅ') => Some(3),   // ㄱ + ㅅ -> ㄳ
        (4, 'ㅈ') => Some(5),   // ㄴ + ㅈ -> ㄵ
        (4, 'ㅎ') => Some(6),   // ㄴ + ㅎ -> ㄶ
        (8, 'ㄱ') => Some(9),   // ㄹ + ㄱ -> ㄺ
        (8, 'ㅁ') => Some(10),  // ㄹ + ㅁ -> ㄻ
        (8, 'ㅂ') => Some(11),  // ㄹ + ㅂ -> ㄼ
        (8, 'ㅅ') => Some(12),  // ㄹ + ㅅ -> ㄽ
        (8, 'ㅌ') => Some(13),  // ㄹ + ㅌ -> ㄾ
        (8, 'ㅍ') => Some(14),  // ㄹ + ㅍ -> ㄿ
        (8, 'ㅎ') => Some(15),  // ㄹ + ㅎ -> ㅀ
        (17, 'ㅅ') => Some(18), // ㅂ + ㅅ -> ㅄ
        _ => None,
    }
}

/// Splits one of the 11 double batchim into `(first_jong_idx, second_cho_idx)`.
#[inline]
const fn split_jongseong(jong: u8) -> Option<(u8, u8)> {
    match jong {
        3 => Some((1, 9)),   // ㄳ -> ㄱ + ㅅ
        5 => Some((4, 12)),  // ㄵ -> ㄴ + ㅈ
        6 => Some((4, 18)),  // ㄶ -> ㄴ + ㅎ
        9 => Some((8, 0)),   // ㄺ -> ㄹ + ㄱ
        10 => Some((8, 6)),  // ㄻ -> ㄹ + ㅁ
        11 => Some((8, 7)),  // ㄼ -> ㄹ + ㅂ
        12 => Some((8, 9)),  // ㄽ -> ㄹ + ㅅ
        13 => Some((8, 16)), // ㄾ -> ㄹ + ㅌ
        14 => Some((8, 17)), // ㄿ -> ㄹ + ㅍ
        15 => Some((8, 18)), // ㅀ -> ㄹ + ㅎ
        18 => Some((17, 9)), // ㅄ -> ㅂ + ㅅ
        _ => None,
    }
}

/// Returns `true` if `ch` is one of the 5 plain consonants eligible for double-tap tense.
#[inline]
const fn is_double_tap_tense_consonant(ch: char) -> bool {
    matches!(ch, 'ㄱ' | 'ㄷ' | 'ㅂ' | 'ㅅ' | 'ㅈ')
}

/// Combines a standalone plain choseong with a consecutive identical consonant into
/// its tense counterpart when `double_tap_tense` is enabled (`ㄱㄱ->ㄲ`, `ㄷㄷ->ㄸ`,
/// `ㅂㅂ->ㅃ`, `ㅅㅅ->ㅆ`, `ㅈㅈ->ㅉ`).
#[inline]
const fn double_tense_choseong(cho: u8, incoming: char) -> Option<u8> {
    match (cho, incoming) {
        (0, 'ㄱ') => Some(1),   // ㄱ + ㄱ -> ㄲ
        (3, 'ㄷ') => Some(4),   // ㄷ + ㄷ -> ㄸ
        (7, 'ㅂ') => Some(8),   // ㅂ + ㅂ -> ㅃ
        (9, 'ㅅ') => Some(10),  // ㅅ + ㅅ -> ㅆ
        (12, 'ㅈ') => Some(13), // ㅈ + ㅈ -> ㅉ
        _ => None,
    }
}

/// Maps a single plain jongseong index plus an identical incoming consonant to the
/// corresponding tense choseong index for fast double-tap tense after an open CV syllable
/// (e.g. `ㅇㅏㅂ + ㅂ` within 320ms commits `아` and starts `ㅃ` so `아빠` composes cleanly).
#[inline]
const fn double_tense_from_jongseong(jong: u8, incoming: char) -> Option<u8> {
    match (jong, incoming) {
        (1, 'ㄱ') => Some(1),   // ㄱ + ㄱ -> ㄲ
        (7, 'ㄷ') => Some(4),   // ㄷ + ㄷ -> ㄸ
        (17, 'ㅂ') => Some(8),  // ㅂ + ㅂ -> ㅃ
        (19, 'ㅅ') => Some(10), // ㅅ + ㅅ -> ㅆ
        (22, 'ㅈ') => Some(13), // ㅈ + ㅈ -> ㅉ
        _ => None,
    }
}

/// Converts a single jongseong index to its corresponding choseong index for Dokkaebibul.
#[inline]
const fn jongseong_to_choseong(jong: u8) -> Option<u8> {
    match jong {
        1 => Some(0),   // ㄱ
        2 => Some(1),   // ㄲ
        4 => Some(2),   // ㄴ
        7 => Some(3),   // ㄷ
        8 => Some(5),   // ㄹ
        16 => Some(6),  // ㅁ
        17 => Some(7),  // ㅂ
        19 => Some(9),  // ㅅ
        20 => Some(10), // ㅆ
        21 => Some(11), // ㅇ
        22 => Some(12), // ㅈ
        23 => Some(14), // ㅊ
        24 => Some(15), // ㅋ
        25 => Some(16), // ㅌ
        26 => Some(17), // ㅍ
        27 => Some(18), // ㅎ
        _ => None,
    }
}

#[inline]
const fn compose_syllable(cho: u8, jung: u8, jong: u8) -> char {
    let code = HANGUL_BASE + (cho as u32) * 588 + (jung as u32) * 28 + (jong as u32);
    // SAFETY: cho < 19, jung < 21, jong < 28 => code is strictly in U+AC00..=U+D7A3.
    match char::from_u32(code) {
        Some(c) => c,
        None => '\u{FFFD}',
    }
}

/// Result returned by [`KoHangulEngine::push_char`].
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct KoPushResult {
    pub committed_delta: String,
    pub composing: String,
    pub full_word: String,
}

/// Result returned by [`KoHangulEngine::backspace`].
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct KoBackspaceResult {
    pub composing: String,
    pub full_word: String,
    pub handled: bool,
}

/// Result returned by [`KoHangulEngine::flush`].
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct KoFlushResult {
    pub flushed_tail: String,
    pub full_word: String,
}

/// Zero-allocation Korean 2-beolsik Hangul composition engine.
pub struct KoHangulEngine {
    cho: Option<u8>,
    jung: Option<u8>,
    jong: Option<u8>,
    /// When `true`, consecutive identical plain consonants (`ㄱㄱ`, `ㄷㄷ`, `ㅂㅂ`,
    /// `ㅅㅅ`, `ㅈㅈ`) tapped within [`DOUBLE_TAP_TENSE_WINDOW_MS`] (320ms) compose into
    /// their tense counterparts (`ㄲ`, `ㄸ`, `ㅃ`, `ㅆ`, `ㅉ`).
    /// Defaults to `false` (standard 2-Beolsik Shift-based tense consonants).
    pub double_tap_tense: bool,
    epoch: Instant,
    last_tense_tap_ms: Option<u64>,
    committed_word_prefix: String,
    committed_delta_buf: String,
    composing_buf: String,
    full_word_buf: String,
}

impl Default for KoHangulEngine {
    fn default() -> Self {
        Self::new()
    }
}

impl KoHangulEngine {
    /// Creates a new `KoHangulEngine` with pre-allocated reusable buffers.
    pub fn new() -> Self {
        Self {
            cho: None,
            jung: None,
            jong: None,
            double_tap_tense: false,
            epoch: Instant::now(),
            last_tense_tap_ms: None,
            committed_word_prefix: String::with_capacity(64),
            committed_delta_buf: String::with_capacity(8),
            composing_buf: String::with_capacity(8),
            full_word_buf: String::with_capacity(64),
        }
    }

    #[inline]
    fn now_ms(&self) -> u64 {
        self.epoch.elapsed().as_millis() as u64
    }

    #[inline]
    fn within_tense_window(&self, now_ms: u64) -> bool {
        self.last_tense_tap_ms
            .and_then(|prev| now_ms.checked_sub(prev))
            .is_some_and(|dt| dt <= DOUBLE_TAP_TENSE_WINDOW_MS)
    }

    /// Builder-style setter for `double_tap_tense`.
    pub fn with_double_tap_tense(mut self, enabled: bool) -> Self {
        self.double_tap_tense = enabled;
        self
    }

    /// Enables or disables double-tap tense consonant composition (`ㄱㄱ->ㄲ`, etc.).
    #[inline]
    pub fn set_double_tap_tense(&mut self, enabled: bool) {
        self.double_tap_tense = enabled;
        if !enabled {
            self.last_tense_tap_ms = None;
        }
    }

    /// Returns whether double-tap tense consonant composition is enabled.
    #[inline]
    pub const fn double_tap_tense(&self) -> bool {
        self.double_tap_tense
    }

    /// Processes a single character in-place at monotonic timestamp `now_ms` without heap
    /// allocation on the hot path.
    pub fn push_char_in_place_at(&mut self, ch: char, now_ms: u64) {
        self.committed_delta_buf.clear();

        if let Some(c_idx) = choseong_index(ch) {
            self.push_consonant_at(ch, c_idx, now_ms);
        } else if let Some(v_idx) = jungseong_index(ch) {
            self.last_tense_tap_ms = None;
            self.push_vowel(v_idx);
        } else {
            // Non-jamo character: flush any composing syllable and emit the character.
            self.last_tense_tap_ms = None;
            self.commit_current_syllable();
            self.committed_delta_buf.push(ch);
            self.committed_word_prefix.clear();
        }

        self.sync_buffers();
    }

    /// Processes a single character in-place without heap allocation on the hot path.
    pub fn push_char_in_place(&mut self, ch: char) {
        let now_ms = self.now_ms();
        self.push_char_in_place_at(ch, now_ms);
    }

    /// Processes a single character at injectable timestamp `now_ms` and returns
    /// `(committed_delta, composing, full_word)`.
    pub fn push_char_at(&mut self, ch: char, now_ms: u64) -> KoPushResult {
        self.push_char_in_place_at(ch, now_ms);
        KoPushResult {
            committed_delta: self.committed_delta_buf.clone(),
            composing: self.composing_buf.clone(),
            full_word: self.full_word_buf.clone(),
        }
    }

    /// Processes a single character and returns `(committed_delta, composing, full_word)`.
    pub fn push_char(&mut self, ch: char) -> KoPushResult {
        let now_ms = self.now_ms();
        self.push_char_at(ch, now_ms)
    }

    /// Processes a single jamo at injectable timestamp `now_ms` (alias of [`Self::push_char_at`]).
    #[inline]
    pub fn push_jamo_at(&mut self, ch: char, now_ms: u64) -> KoPushResult {
        self.push_char_at(ch, now_ms)
    }

    /// Processes a single jamo using the engine's monotonic `Instant` clock
    /// (alias of [`Self::push_char`]).
    #[inline]
    pub fn push_jamo(&mut self, ch: char) -> KoPushResult {
        self.push_char(ch)
    }

    /// Feeds a sequence of jamo characters one by one and returns the final full word.
    pub fn push_str(&mut self, s: &str) -> String {
        for ch in s.chars() {
            self.push_char_in_place(ch);
        }
        self.full_word_buf.clone()
    }

    /// Performs jamo-level backspace in-place.
    ///
    /// Returns `true` if a composing jamo was removed (caller should update composing text
    /// rather than deleting from the host editor), or `false` if nothing was composing
    /// (in which case the last committed syllable is popped from `committed_word_prefix`
    /// to keep `full_word()` synchronized with the host editor).
    pub fn backspace_in_place(&mut self) -> bool {
        self.committed_delta_buf.clear();
        self.last_tense_tap_ms = None;

        let handled = if let Some(j_cur) = self.jong {
            if let Some((j_first, _)) = split_jongseong(j_cur) {
                self.jong = Some(j_first);
            } else {
                self.jong = None;
            }
            true
        } else if let Some(v_cur) = self.jung {
            if let Some((v_first, _)) = split_jungseong(v_cur) {
                self.jung = Some(v_first);
            } else {
                self.jung = None;
            }
            true
        } else if self.cho.is_some() {
            self.cho = None;
            true
        } else {
            self.committed_word_prefix.pop();
            false
        };

        self.sync_buffers();
        handled
    }

    /// Performs jamo-level backspace and returns `(composing, full_word, handled)`.
    pub fn backspace(&mut self) -> KoBackspaceResult {
        let handled = self.backspace_in_place();
        KoBackspaceResult {
            composing: self.composing_buf.clone(),
            full_word: self.full_word_buf.clone(),
            handled,
        }
    }

    /// Flushes any active composing syllable into `committed_word_prefix` without clearing
    /// `full_word()`, returning `(flushed_tail, full_word)`.
    pub fn flush(&mut self) -> KoFlushResult {
        self.committed_delta_buf.clear();
        self.last_tense_tap_ms = None;
        self.commit_current_syllable();
        self.sync_buffers();
        KoFlushResult {
            flushed_tail: self.committed_delta_buf.clone(),
            full_word: self.full_word_buf.clone(),
        }
    }

    /// Clears all composing state and the accumulated multi-syllable word buffer.
    pub fn reset(&mut self) {
        self.cho = None;
        self.jung = None;
        self.jong = None;
        self.last_tense_tap_ms = None;
        self.committed_word_prefix.clear();
        self.committed_delta_buf.clear();
        self.composing_buf.clear();
        self.full_word_buf.clear();
    }

    /// Returns the syllable(s) committed by the most recent `push_char` call.
    pub fn committed_delta(&self) -> &str {
        &self.committed_delta_buf
    }

    /// Returns the currently composing Hangul syllable or standalone jamo.
    pub fn composing(&self) -> &str {
        &self.composing_buf
    }

    /// Returns the accumulated committed syllables since the last reset.
    pub fn committed_word_prefix(&self) -> &str {
        &self.committed_word_prefix
    }

    /// Returns the complete multi-syllable Korean word (`committed_word_prefix + composing`).
    pub fn full_word(&self) -> &str {
        &self.full_word_buf
    }

    /// Returns `true` if a jamo or syllable is currently composing.
    pub const fn is_composing(&self) -> bool {
        self.cho.is_some() || self.jung.is_some()
    }

    #[inline]
    fn push_consonant_at(&mut self, ch: char, c_idx: u8, now_ms: u64) {
        let tap_ms = if is_double_tap_tense_consonant(ch) {
            Some(now_ms)
        } else {
            None
        };

        match (self.cho, self.jung, self.jong) {
            (None, None, None) => {
                self.cho = Some(c_idx);
                self.last_tense_tap_ms = tap_ms;
            }
            (Some(_), Some(_), None) => {
                if let Some(j_idx) = jongseong_index(ch) {
                    self.jong = Some(j_idx);
                    self.last_tense_tap_ms = tap_ms;
                } else {
                    // Tense consonants ㄸ, ㅃ, ㅉ cannot be batchim: commit and start new syllable.
                    self.commit_current_syllable();
                    self.cho = Some(c_idx);
                    self.last_tense_tap_ms = tap_ms;
                }
            }
            (Some(c_cur), Some(v_cur), Some(j_cur)) => {
                if let Some(j_double) = combine_jongseong(j_cur, ch) {
                    self.jong = Some(j_double);
                    self.last_tense_tap_ms = None;
                } else if self.double_tap_tense && self.within_tense_window(now_ms) {
                    if let Some(tense_cho) = double_tense_from_jongseong(j_cur, ch) {
                        // Fast double-tap after an open CV syllable: detach batchim, commit CV,
                        // and start the next syllable with the tense onset (e.g. 압+ㅂ -> 아 + ㅃ).
                        let committed = compose_syllable(c_cur, v_cur, 0);
                        self.emit_committed_char(committed);
                        self.cho = Some(tense_cho);
                        self.jung = None;
                        self.jong = None;
                        self.last_tense_tap_ms = None;
                    } else {
                        self.commit_current_syllable();
                        self.cho = Some(c_idx);
                        self.last_tense_tap_ms = tap_ms;
                    }
                } else {
                    self.commit_current_syllable();
                    self.cho = Some(c_idx);
                    self.last_tense_tap_ms = tap_ms;
                }
            }
            (Some(c_cur), None, None)
                if self.double_tap_tense && self.within_tense_window(now_ms) =>
            {
                if let Some(tense_idx) = double_tense_choseong(c_cur, ch) {
                    self.cho = Some(tense_idx);
                    self.last_tense_tap_ms = None;
                } else {
                    self.commit_current_syllable();
                    self.cho = Some(c_idx);
                    self.last_tense_tap_ms = tap_ms;
                }
            }
            // Standalone consonant or standalone vowel: commit it and begin a new initial consonant.
            _ => {
                self.commit_current_syllable();
                self.cho = Some(c_idx);
                self.last_tense_tap_ms = tap_ms;
            }
        }
    }

    #[inline]
    fn push_vowel(&mut self, v_idx: u8) {
        match (self.cho, self.jung, self.jong) {
            (None, None, None) => {
                self.jung = Some(v_idx);
            }
            (Some(_), None, None) => {
                self.jung = Some(v_idx);
            }
            (None, Some(v_cur), None) => {
                if let Some(v_comp) = combine_jungseong(v_cur, v_idx) {
                    self.jung = Some(v_comp);
                } else {
                    self.commit_current_syllable();
                    self.jung = Some(v_idx);
                }
            }
            (Some(_), Some(v_cur), None) => {
                if let Some(v_comp) = combine_jungseong(v_cur, v_idx) {
                    self.jung = Some(v_comp);
                } else {
                    self.commit_current_syllable();
                    self.jung = Some(v_idx);
                }
            }
            // Dokkaebibul (도깨비불): detach batchim (or second part of double batchim) as next onset.
            (Some(c_cur), Some(v_cur), Some(j_cur)) => {
                if let Some((j_first, c_second)) = split_jongseong(j_cur) {
                    let committed = compose_syllable(c_cur, v_cur, j_first);
                    self.emit_committed_char(committed);
                    self.cho = Some(c_second);
                    self.jung = Some(v_idx);
                    self.jong = None;
                } else if let Some(c_next) = jongseong_to_choseong(j_cur) {
                    let committed = compose_syllable(c_cur, v_cur, 0);
                    self.emit_committed_char(committed);
                    self.cho = Some(c_next);
                    self.jung = Some(v_idx);
                    self.jong = None;
                } else {
                    self.commit_current_syllable();
                    self.jung = Some(v_idx);
                }
            }
            _ => {
                self.commit_current_syllable();
                self.jung = Some(v_idx);
            }
        }
    }

    #[inline]
    fn current_char(&self) -> Option<char> {
        match (self.cho, self.jung, self.jong) {
            (Some(c), Some(v), Some(f)) => Some(compose_syllable(c, v, f)),
            (Some(c), Some(v), None) => Some(compose_syllable(c, v, 0)),
            (Some(c), None, None) => Some(CHOSEONG[c as usize]),
            (None, Some(v), None) => Some(JUNGSEONG[v as usize]),
            _ => None,
        }
    }

    #[inline]
    fn emit_committed_char(&mut self, ch: char) {
        self.committed_delta_buf.push(ch);
        self.committed_word_prefix.push(ch);
    }

    #[inline]
    fn commit_current_syllable(&mut self) {
        if let Some(ch) = self.current_char() {
            self.emit_committed_char(ch);
        }
        self.cho = None;
        self.jung = None;
        self.jong = None;
    }

    #[inline]
    fn sync_buffers(&mut self) {
        self.composing_buf.clear();
        if let Some(ch) = self.current_char() {
            self.composing_buf.push(ch);
        }
        self.full_word_buf.clear();
        self.full_word_buf.push_str(&self.committed_word_prefix);
        self.full_word_buf.push_str(&self.composing_buf);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn type_jamo(seq: &str) -> String {
        let mut engine = KoHangulEngine::new();
        engine.push_str(seq)
    }

    // --- Basic syllable composition ---

    #[test]
    fn test_basic_hangul_hangeul() {
        assert_eq!(type_jamo("ㅎㅏㄴㄱㅡㄹ"), "한글");
    }

    #[test]
    fn test_basic_annyeong() {
        let mut engine = KoHangulEngine::new();
        engine.push_str("ㅇㅏㄴㄴㅕㅇ");
        assert_eq!(engine.committed_word_prefix(), "안");
        assert_eq!(engine.composing(), "녕");
        assert_eq!(engine.full_word(), "안녕");
    }

    #[test]
    fn test_basic_single_cv_and_cvc() {
        assert_eq!(type_jamo("ㄱㅏ"), "가");
        assert_eq!(type_jamo("ㄱㅏㄴ"), "간");
    }

    // --- All 7 compound vowels (복모음) ---

    #[test]
    fn test_compound_vowel_wa() {
        assert_eq!(type_jamo("ㄱㅗㅏ"), "과");
        assert_eq!(type_jamo("ㅗㅏ"), "ㅘ");
    }

    #[test]
    fn test_compound_vowel_wae() {
        assert_eq!(type_jamo("ㄱㅗㅐ"), "괘");
        assert_eq!(type_jamo("ㅗㅐ"), "ㅙ");
    }

    #[test]
    fn test_compound_vowel_oe() {
        assert_eq!(type_jamo("ㄱㅗㅣ"), "괴");
        assert_eq!(type_jamo("ㅗㅣ"), "ㅚ");
    }

    #[test]
    fn test_compound_vowel_wo() {
        assert_eq!(type_jamo("ㄱㅜㅓ"), "궈");
        assert_eq!(type_jamo("ㅜㅓ"), "ㅝ");
    }

    #[test]
    fn test_compound_vowel_we() {
        assert_eq!(type_jamo("ㄱㅜㅔ"), "궤");
        assert_eq!(type_jamo("ㅜㅔ"), "ㅞ");
    }

    #[test]
    fn test_compound_vowel_wi() {
        assert_eq!(type_jamo("ㄱㅜㅣ"), "귀");
        assert_eq!(type_jamo("ㅜㅣ"), "ㅟ");
    }

    #[test]
    fn test_compound_vowel_ui() {
        assert_eq!(type_jamo("ㅇㅡㅣ"), "의");
        assert_eq!(type_jamo("ㅡㅣ"), "ㅢ");
    }

    // --- All 11 double batchim (겹받침) ---

    #[test]
    fn test_double_batchim_gs_nj_nh() {
        assert_eq!(type_jamo("ㄴㅓㄱㅅ"), "넋");
        assert_eq!(type_jamo("ㅇㅏㄴㅈ"), "앉");
        assert_eq!(type_jamo("ㅁㅏㄴㅎ"), "많");
    }

    #[test]
    fn test_double_batchim_lg_lm_lb_ls() {
        assert_eq!(type_jamo("ㄷㅏㄹㄱ"), "닭");
        assert_eq!(type_jamo("ㅅㅏㄹㅁ"), "삶");
        assert_eq!(type_jamo("ㄴㅓㄹㅂ"), "넓");
        assert_eq!(type_jamo("ㅇㅗㄹㅅ"), "옰");
    }

    #[test]
    fn test_double_batchim_lt_lp_lh_bs() {
        assert_eq!(type_jamo("ㅎㅏㄹㅌ"), "핥");
        assert_eq!(type_jamo("ㅇㅡㄹㅍ"), "읊");
        assert_eq!(type_jamo("ㅇㅏㄹㅎ"), "앓");
        assert_eq!(type_jamo("ㄱㅏㅂㅅ"), "값");
    }

    // --- Full Dokkaebibul (도깨비불) ---

    #[test]
    fn test_dokkaebibul_single_batchim_sira() {
        let mut engine = KoHangulEngine::new();
        engine.push_str("ㅅㅣㄹ");
        assert_eq!(engine.composing(), "실");

        let res = engine.push_char('ㅏ');
        assert_eq!(res.committed_delta, "시");
        assert_eq!(res.composing, "라");
        assert_eq!(res.full_word, "시라");
    }

    #[test]
    fn test_dokkaebibul_double_batchim_dak_to_dalga() {
        let mut engine = KoHangulEngine::new();
        engine.push_str("ㄷㅏㄹㄱ");
        assert_eq!(engine.composing(), "닭");

        let res = engine.push_char('ㅏ');
        assert_eq!(res.committed_delta, "달");
        assert_eq!(res.composing, "가");
        assert_eq!(res.full_word, "달가");
    }

    #[test]
    fn test_dokkaebibul_double_batchim_anj_to_anja() {
        let mut engine = KoHangulEngine::new();
        engine.push_str("ㅇㅏㄴㅈ");
        assert_eq!(engine.composing(), "앉");

        let res = engine.push_char('ㅏ');
        assert_eq!(res.committed_delta, "안");
        assert_eq!(res.composing, "자");
        assert_eq!(res.full_word, "안자");
    }

    #[test]
    fn test_dokkaebibul_tense_batchim_iss_to_isseo() {
        let mut engine = KoHangulEngine::new();
        engine.push_str("ㅇㅣㅆ");
        assert_eq!(engine.composing(), "있");

        let res = engine.push_char('ㅓ');
        assert_eq!(res.committed_delta, "이");
        assert_eq!(res.composing, "써");
        assert_eq!(res.full_word, "이써");
    }

    #[test]
    fn test_dokkaebibul_double_batchim_bs_to_gabsi() {
        assert_eq!(type_jamo("ㄱㅏㅂㅅㅇㅣ"), "값이");
        assert_eq!(type_jamo("ㄱㅏㅂㅅㅣ"), "갑시");
    }

    // --- Tense consonants (ㄲㄸㅃㅆㅉ) and shifted vowels (ㅒㅖ) ---

    #[test]
    fn test_tense_consonants_as_independent_initial_jamo() {
        assert_eq!(type_jamo("ㄲㅏ"), "까");
        assert_eq!(type_jamo("ㄸㅏ"), "따");
        assert_eq!(type_jamo("ㅃㅏ"), "빠");
        assert_eq!(type_jamo("ㅆㅏ"), "싸");
        assert_eq!(type_jamo("ㅉㅏ"), "짜");
    }

    #[test]
    fn test_repeated_plain_consonant_does_not_merge_into_tense() {
        let mut engine = KoHangulEngine::new();
        let r1 = engine.push_char('ㄱ');
        assert_eq!(r1.composing, "ㄱ");
        let r2 = engine.push_char('ㄱ');
        assert_eq!(r2.committed_delta, "ㄱ");
        assert_eq!(r2.composing, "ㄱ");
        assert_eq!(r2.full_word, "ㄱㄱ");
    }

    #[test]
    fn test_non_batchim_tense_consonants_commit_previous_syllable() {
        // ㄸ, ㅃ, ㅉ cannot be jongseong, so they start a new syllable immediately.
        assert_eq!(type_jamo("ㄱㅏㄸㅏ"), "가따");
        assert_eq!(type_jamo("ㄱㅏㅃㅏ"), "가빠");
        assert_eq!(type_jamo("ㄱㅏㅉㅏ"), "가짜");
    }

    #[test]
    fn test_tense_batchim_kk_and_ss() {
        assert_eq!(type_jamo("ㅂㅏㄲ"), "밖");
        assert_eq!(type_jamo("ㅇㅣㅆ"), "있");
    }

    #[test]
    fn test_shifted_vowels_yae_and_ye() {
        assert_eq!(type_jamo("ㅇㅒ"), "얘");
        assert_eq!(type_jamo("ㅇㅖ"), "예");
        assert_eq!(type_jamo("ㄱㅖ"), "계");
    }

    // --- Jamo-level Backspace ---

    #[test]
    fn test_backspace_double_batchim_dak_step_by_step() {
        let mut engine = KoHangulEngine::new();
        engine.push_str("ㄷㅏㄹㄱ");
        assert_eq!(engine.composing(), "닭");

        let b1 = engine.backspace();
        assert!(b1.handled);
        assert_eq!(b1.composing, "달");
        assert_eq!(b1.full_word, "달");

        let b2 = engine.backspace();
        assert!(b2.handled);
        assert_eq!(b2.composing, "다");
        assert_eq!(b2.full_word, "다");

        let b3 = engine.backspace();
        assert!(b3.handled);
        assert_eq!(b3.composing, "ㄷ");
        assert_eq!(b3.full_word, "ㄷ");

        let b4 = engine.backspace();
        assert!(b4.handled);
        assert_eq!(b4.composing, "");
        assert_eq!(b4.full_word, "");

        let b5 = engine.backspace();
        assert!(!b5.handled);
        assert_eq!(b5.full_word, "");
    }

    #[test]
    fn test_backspace_compound_vowel_splits_before_removing_vowel() {
        let mut engine = KoHangulEngine::new();
        engine.push_str("ㄱㅗㅏㄴ");
        assert_eq!(engine.composing(), "관");

        assert_eq!(engine.backspace().composing, "과");
        assert_eq!(engine.backspace().composing, "고");
        assert_eq!(engine.backspace().composing, "ㄱ");
        assert_eq!(engine.backspace().composing, "");
    }

    #[test]
    fn test_backspace_standalone_compound_vowel() {
        let mut engine = KoHangulEngine::new();
        engine.push_str("ㅗㅏ");
        assert_eq!(engine.composing(), "ㅘ");

        assert_eq!(engine.backspace().composing, "ㅗ");
        assert_eq!(engine.backspace().composing, "");
    }

    #[test]
    fn test_backspace_across_committed_prefix_updates_full_word() {
        let mut engine = KoHangulEngine::new();
        engine.push_str("ㅇㅏㄴㄴㅕㅇ");
        assert_eq!(engine.full_word(), "안녕");

        assert_eq!(engine.backspace().full_word, "안녀");
        assert_eq!(engine.backspace().full_word, "안ㄴ");
        assert_eq!(engine.backspace().full_word, "안");

        // Now composing is empty; next backspace returns handled=false and pops committed prefix.
        let res = engine.backspace();
        assert!(!res.handled);
        assert_eq!(res.composing, "");
        assert_eq!(res.full_word, "");
    }

    // --- Multi-syllable word buffer, flush, reset, and non-jamo boundary ---

    #[test]
    fn test_multi_syllable_word_buffer_annyeonghaseyo() {
        let mut engine = KoHangulEngine::new();
        engine.push_str("ㅇㅏㄴㄴㅕㅇㅎㅏㅅㅔㅇㅛ");
        assert_eq!(engine.committed_word_prefix(), "안녕하세");
        assert_eq!(engine.composing(), "요");
        assert_eq!(engine.full_word(), "안녕하세요");
    }

    #[test]
    fn test_flush_commits_tail_and_preserves_full_word_until_reset() {
        let mut engine = KoHangulEngine::new();
        engine.push_str("ㅇㅏㄴㄴㅕㅇ");
        let flushed = engine.flush();
        assert_eq!(flushed.flushed_tail, "녕");
        assert_eq!(flushed.full_word, "안녕");
        assert!(!engine.is_composing());

        engine.reset();
        assert_eq!(engine.full_word(), "");
        assert_eq!(engine.committed_word_prefix(), "");
        assert_eq!(engine.composing(), "");
    }

    #[test]
    fn test_shortcut_consonant_pair_ieung_ieung_full_word() {
        // Supports Korean text replacement shortcuts like "ㅇㅇ" -> "응응 알겠어!"
        let mut engine = KoHangulEngine::new();
        engine.push_str("ㅇㅇ");
        assert_eq!(engine.full_word(), "ㅇㅇ");
        let flushed = engine.flush();
        assert_eq!(flushed.flushed_tail, "ㅇ");
        assert_eq!(flushed.full_word, "ㅇㅇ");
    }

    #[test]
    fn test_non_jamo_flushes_composing_and_resets_word_prefix() {
        let mut engine = KoHangulEngine::new();
        engine.push_str("ㅇㅏㄴ");
        let res = engine.push_char(' ');
        assert_eq!(res.committed_delta, "안 ");
        assert_eq!(res.composing, "");
        assert_eq!(res.full_word, "");

        engine.push_str("ㄴㅕㅇ");
        assert_eq!(engine.full_word(), "녕");
    }

    #[test]
    fn test_incompatible_vowels_commit_and_start_new_vowel() {
        let mut engine = KoHangulEngine::new();
        engine.push_str("ㄱㅏㅏ");
        assert_eq!(engine.committed_word_prefix(), "가");
        assert_eq!(engine.composing(), "ㅏ");
        assert_eq!(engine.full_word(), "가ㅏ");
    }

    // --- Optional double-tap tense consonants (`double_tap_tense`) ---

    #[test]
    fn test_double_tap_tense_defaults_to_false() {
        let engine = KoHangulEngine::new();
        assert!(!engine.double_tap_tense);
        assert!(!engine.double_tap_tense());
    }

    #[test]
    fn test_double_tap_tense_all_five_consonants_and_syllables() {
        let cases = [
            ("ㄱㄱ", "ㄲ"),
            ("ㄷㄷ", "ㄸ"),
            ("ㅂㅂ", "ㅃ"),
            ("ㅅㅅ", "ㅆ"),
            ("ㅈㅈ", "ㅉ"),
            ("ㄱㄱㅏ", "까"),
            ("ㄷㄷㅏ", "따"),
            ("ㅂㅂㅏ", "빠"),
            ("ㅅㅅㅏ", "싸"),
            ("ㅈㅈㅏ", "짜"),
        ];
        for (input, expected) in cases {
            let mut engine = KoHangulEngine::new().with_double_tap_tense(true);
            assert_eq!(
                engine.push_str(input),
                expected,
                "double_tap_tense failed for `{input}`"
            );
        }
    }

    #[test]
    fn test_double_tap_tense_non_tense_consonants_never_merge() {
        for (input, expected) in [("ㄴㄴ", "ㄴㄴ"), ("ㅁㅁ", "ㅁㅁ"), ("ㄹㄹ", "ㄹㄹ"), ("ㅇㅇ", "ㅇㅇ"), ("ㅎㅎ", "ㅎㅎ")] {
            let mut engine = KoHangulEngine::new().with_double_tap_tense(true);
            assert_eq!(engine.push_str(input), expected);
        }
    }

    #[test]
    fn test_double_tap_tense_triple_tap_commits_tense_and_starts_plain() {
        let mut engine = KoHangulEngine::new().with_double_tap_tense(true);
        let r1 = engine.push_char('ㄱ');
        assert_eq!(r1.composing, "ㄱ");
        let r2 = engine.push_char('ㄱ');
        assert_eq!(r2.committed_delta, "");
        assert_eq!(r2.composing, "ㄲ");
        let r3 = engine.push_char('ㄱ');
        assert_eq!(r3.committed_delta, "ㄲ");
        assert_eq!(r3.composing, "ㄱ");
        assert_eq!(r3.full_word, "ㄲㄱ");
    }

    #[test]
    fn test_double_tap_tense_after_batchim_and_preserves_batchim_words() {
        // After a syllable with a batchim that does not combine with ㄱ, fast ㄱㄱ composes into ㄲ.
        let mut e1 = KoHangulEngine::new().with_double_tap_tense(true);
        assert_eq!(e1.push_str("ㅇㅏㄴㄱㄱㅏ"), "안까");

        // Common words with batchim + identical next onset (학교, 국가, 국기, 밥배)
        // stay normal when tapped slower than DOUBLE_TAP_TENSE_WINDOW_MS (>320ms).
        let type_slow = |seq: &str| -> String {
            let mut eng = KoHangulEngine::new().with_double_tap_tense(true);
            let mut t = 0u64;
            for ch in seq.chars() {
                eng.push_jamo_at(ch, t);
                t += DOUBLE_TAP_TENSE_WINDOW_MS + 80;
            }
            eng.full_word().to_string()
        };
        assert_eq!(type_slow("ㅎㅏㄱㄱㅛ"), "학교");
        assert_eq!(type_slow("ㄱㅜㄱㄱㅏ"), "국가");
        assert_eq!(type_slow("ㄱㅜㄱㄱㅣ"), "국기");
        assert_eq!(type_slow("ㅂㅏㅂㅂㅐ"), "밥배");
    }

    #[test]
    fn test_double_tap_tense_320ms_timeout_preserves_korean_chat_slang() {
        // Slower than 320ms (>320ms) between two identical bare consonants preserves chat slang.
        for (c, expected) in [
            ('ㄱ', "ㄱㄱ"),
            ('ㄷ', "ㄷㄷ"),
            ('ㅂ', "ㅂㅂ"),
            ('ㅅ', "ㅅㅅ"),
            ('ㅈ', "ㅈㅈ"),
        ] {
            let mut engine = KoHangulEngine::new().with_double_tap_tense(true);
            let r1 = engine.push_jamo_at(c, 1_000);
            assert_eq!(r1.composing, c.to_string());
            let r2 = engine.push_jamo_at(c, 1_000 + DOUBLE_TAP_TENSE_WINDOW_MS + 1);
            assert_eq!(r2.committed_delta, c.to_string());
            assert_eq!(r2.composing, c.to_string());
            assert_eq!(r2.full_word, expected);
        }

        // Exact 320ms boundary merges into tense; 321ms does not.
        let mut exact = KoHangulEngine::new().with_double_tap_tense(true);
        exact.push_jamo_at('ㄱ', 1_000);
        let r_exact = exact.push_jamo_at('ㄱ', 1_000 + DOUBLE_TAP_TENSE_WINDOW_MS);
        assert_eq!(r_exact.composing, "ㄲ");
        assert_eq!(r_exact.committed_delta, "");
        assert_eq!(r_exact.full_word, "ㄲ");
    }

    #[test]
    fn test_double_tap_tense_after_open_cv_syllable_within_320ms() {
        let fast_cases = [
            ("ㅇㅏㅂㅂㅏ", "아빠"),
            ("ㅇㅗㅂㅂㅏ", "오빠"),
            ("ㅇㅖㅂㅂㅓ", "예뻐"),
            ("ㅇㅓㄷㄷㅐ", "어때"),
            ("ㅂㅣㅅㅅㅏ", "비싸"),
            ("ㄱㅏㅈㅈㅏ", "가짜"),
            ("ㅇㅏㄱㄱㅏ", "아까"),
        ];
        for (seq, expected) in fast_cases {
            let mut engine = KoHangulEngine::new().with_double_tap_tense(true);
            let mut t = 1_000u64;
            for ch in seq.chars() {
                engine.push_jamo_at(ch, t);
                t += 120; // <= 320ms
            }
            assert_eq!(
                engine.full_word(),
                expected,
                "fast CV+double-tap failed for `{seq}`"
            );
        }

        // Verify exact step-by-step transition for ㅇㅏㅂ + ㅂ -> commit 아, compose ㅃ.
        let mut step = KoHangulEngine::new().with_double_tap_tense(true);
        step.push_jamo_at('ㅇ', 100);
        step.push_jamo_at('ㅏ', 200);
        let r_bat = step.push_jamo_at('ㅂ', 300);
        assert_eq!(r_bat.composing, "압");
        assert_eq!(r_bat.committed_delta, "");
        let r_tense = step.push_jamo_at('ㅂ', 300 + DOUBLE_TAP_TENSE_WINDOW_MS);
        assert_eq!(r_tense.committed_delta, "아");
        assert_eq!(r_tense.composing, "ㅃ");
        assert_eq!(r_tense.full_word, "아ㅃ");
        let r_vowel = step.push_jamo_at('ㅏ', 700);
        assert_eq!(r_vowel.composing, "빠");
        assert_eq!(r_vowel.full_word, "아빠");

        // Slow tap (>320ms) after open CV syllable preserves batchim+onset (`국기`, `밥배`).
        let mut slow = KoHangulEngine::new().with_double_tap_tense(true);
        slow.push_jamo_at('ㄱ', 100);
        slow.push_jamo_at('ㅜ', 200);
        slow.push_jamo_at('ㄱ', 300);
        let r_slow = slow.push_jamo_at('ㄱ', 300 + DOUBLE_TAP_TENSE_WINDOW_MS + 1);
        assert_eq!(r_slow.committed_delta, "국");
        assert_eq!(r_slow.composing, "ㄱ");
        let r_final = slow.push_jamo_at('ㅣ', 750);
        assert_eq!(r_final.full_word, "국기");

        // push_jamo() (wall-clock monotonic Instant) composes fast double-tap cleanly.
        let mut wall = KoHangulEngine::new().with_double_tap_tense(true);
        for ch in "ㅇㅏㅂㅂㅏ".chars() {
            wall.push_jamo(ch);
        }
        assert_eq!(wall.full_word(), "아빠");

        // Backspace clears last_tense_tap_ms so double-tap does not spuriously trigger after delete.
        let mut bs = KoHangulEngine::new().with_double_tap_tense(true);
        bs.push_jamo_at('ㄱ', 100);
        bs.push_jamo_at('ㅏ', 150);
        bs.push_jamo_at('ㅂ', 200);
        bs.push_jamo_at('ㅅ', 250); // 값 (double batchim ㅄ)
        assert_eq!(bs.backspace().composing, "갑");
        let r_after_bs = bs.push_jamo_at('ㅂ', 300);
        assert_eq!(r_after_bs.committed_delta, "갑");
        assert_eq!(r_after_bs.composing, "ㅂ");
    }

    #[test]
    fn test_double_tap_tense_preserves_dokkaebibul_and_backspace() {
        let mut engine = KoHangulEngine::new().with_double_tap_tense(true);
        assert_eq!(engine.push_str("ㅅㅣㄹㅏ"), "시라");

        engine.reset();
        // reset() must preserve the user's double_tap_tense preference.
        assert!(engine.double_tap_tense());
        assert_eq!(engine.push_str("ㄷㅏㄹㄱㅏ"), "달가");

        engine.reset();
        assert_eq!(engine.push_str("ㄱㄱㅏ"), "까");
        assert_eq!(engine.backspace().composing, "ㄲ");
        assert_eq!(engine.backspace().composing, "");

        // Dynamic toggle back to false restores standard 2-Beolsik behavior.
        engine.set_double_tap_tense(false);
        assert_eq!(engine.push_str("ㄱㄱ"), "ㄱㄱ");
    }
}
