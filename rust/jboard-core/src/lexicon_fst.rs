//! Zero-copy `fst` + `memmap2` lexicon loader, prefix top-k suggestion lookup,
//! next-character probability distribution, and stack-allocated `[f64; 64]`
//! Weighted Damerau-Levenshtein scorer (zero heap allocations).

use fst::automaton::Str;
use fst::{Automaton, IntoStreamer, Map, MapBuilder, Streamer};
use memmap2::{Mmap, MmapOptions};
use std::borrow::Cow;
use std::collections::BTreeMap;
use std::fmt;
use std::fs::File;
use std::mem::ManuallyDrop;

#[cfg(unix)]
use std::os::unix::io::FromRawFd;

/// Maximum word length supported by stack-allocated Weighted Damerau-Levenshtein (`63` chars).
pub const MAX_DL_LEN: usize = 63;
/// Maximum number of FST prefix entries scanned per query.
const MAX_PREFIX_SCAN_SHORT: usize = 1_500;
const MAX_PREFIX_SCAN: usize = 3_500;
/// Maximum number of mapped (`<key>\t<value>`) FST entries scanned per prefix query.
const MAX_MAPPED_PREFIX_SCAN_SHORT: usize = 1_750;
const MAX_MAPPED_PREFIX_SCAN: usize = 3_500;

/// Smoothly ranks prefix matches by frequency while gently boosting exact matches and lightly
/// penalizing overly long tail completions so common base stems surface ahead of obscure compounds
/// without crushing Zipf-scaled English/VI/KO lexicon weights.
#[inline]
fn rank_prefix_score(freq: u64, prefix_chars: usize, candidate_chars: usize) -> u64 {
    let extra = candidate_chars.saturating_sub(prefix_chars);
    if extra == 0 {
        freq.saturating_add(freq / 16)
    } else if extra <= 8 {
        freq
    } else {
        // Gentle ~1% penalty per extra char beyond +8 (capped at +20).
        let over = (extra - 8).min(20) as u128;
        ((freq as u128 * 100) / (100 + over)) as u64
    }
}

/// Checks whether an ASCII candidate is an inflected/plural/possessive variant of a strong base
/// stem already present in `map`, returning a gently demoted score so base stems surface in Top-3.
/// Zero heap allocations (operates directly on byte slices and a stack buffer).
#[inline]
fn demote_ascii_inflection(
    map: &Map<BackingBytes>,
    key_bytes: &[u8],
    raw_freq: u64,
    score: u64,
) -> u64 {
    let len = key_bytes.len();
    if len < 4 || !key_bytes.is_ascii() {
        return score;
    }

    // Possessives / contractions (e.g., "tomorrow's", "keyboard's", "clip's").
    if key_bytes.contains(&b'\'') {
        return ((score as u128 * 88) / 100) as u64;
    }

    // Require the base stem to have peer/primary frequency (>= 90% of raw_freq on Zipf scale)
    // so dominant plural/canonical words like "congratulations" or "morning" are not demoted.
    let min_stem_freq = raw_freq.saturating_sub(raw_freq / 10);
    let has_strong_stem = |stem: &[u8]| -> bool {
        stem.len() >= 3 && map.get(stem).is_some_and(|f| f >= min_stem_freq)
    };
    let demoted = ((score as u128 * 92) / 100) as u64;

    // Past / participial "-ed" (e.g., "developed", "defined", "scheduled", "delivered").
    if len >= 5 && key_bytes.ends_with(b"ed") {
        if has_strong_stem(&key_bytes[..len - 2]) || has_strong_stem(&key_bytes[..len - 1]) {
            return demoted;
        }
    }

    // Progressive / gerund "-ing" (e.g., "developing", "screening", "delivering", "scheduling").
    if len >= 7 && key_bytes.ends_with(b"ing") {
        let stem = &key_bytes[..len - 3];
        if stem.len() >= 4 && has_strong_stem(stem) {
            return demoted;
        }
        if stem.len() >= 3 && stem.len() < 63 {
            let mut buf = [0u8; 64];
            buf[..stem.len()].copy_from_slice(stem);
            buf[stem.len()] = b'e';
            if has_strong_stem(&buf[..=stem.len()]) {
                return demoted;
            }
        }
    }

    // Plural / 3rd-person "-s" / "-es" (e.g., "restaurants", "clips", "definitions", "screens").
    if key_bytes[len - 1] == b's'
        && !key_bytes.ends_with(b"ss")
        && !key_bytes.ends_with(b"us")
        && !key_bytes.ends_with(b"is")
    {
        if has_strong_stem(&key_bytes[..len - 1])
            || (len >= 5 && key_bytes.ends_with(b"es") && has_strong_stem(&key_bytes[..len - 2]))
        {
            return demoted;
        }
    }

    score
}

const HANGUL_BASE: u32 = 0xAC00;
const HANGUL_END: u32 = 0xD7A3;

const CHOSEONG_COMPAT: [char; 19] = [
    'ㄱ', 'ㄲ', 'ㄴ', 'ㄷ', 'ㄸ', 'ㄹ', 'ㅁ', 'ㅂ', 'ㅃ', 'ㅅ', 'ㅆ', 'ㅇ', 'ㅈ', 'ㅉ', 'ㅊ', 'ㅋ',
    'ㅌ', 'ㅍ', 'ㅎ',
];

const JUNGSEONG_COMPAT: [char; 21] = [
    'ㅏ', 'ㅐ', 'ㅑ', 'ㅒ', 'ㅓ', 'ㅔ', 'ㅕ', 'ㅖ', 'ㅗ', 'ㅘ', 'ㅙ', 'ㅚ', 'ㅛ', 'ㅜ', 'ㅝ', 'ㅞ',
    'ㅟ', 'ㅠ', 'ㅡ', 'ㅢ', 'ㅣ',
];

const JONGSEONG_COMPAT: [char; 28] = [
    '\0', 'ㄱ', 'ㄲ', 'ㄳ', 'ㄴ', 'ㄵ', 'ㄶ', 'ㄷ', 'ㄹ', 'ㄺ', 'ㄻ', 'ㄼ', 'ㄽ', 'ㄾ', 'ㄿ', 'ㅀ',
    'ㅁ', 'ㅂ', 'ㅄ', 'ㅅ', 'ㅆ', 'ㅇ', 'ㅈ', 'ㅊ', 'ㅋ', 'ㅌ', 'ㅍ', 'ㅎ',
];

#[inline]
fn fold_vi_char(lc: char) -> Option<char> {
    if ('\u{0300}'..='\u{036F}').contains(&lc) {
        return None;
    }
    let mapped = match lc {
        'a' | 'à' | 'á' | 'ả' | 'ã' | 'ạ' | 'ă' | 'ằ' | 'ắ' | 'ẳ' | 'ẵ' | 'ặ' | 'â' | 'ầ'
        | 'ấ' | 'ẩ' | 'ẫ' | 'ậ' => 'a',
        'e' | 'è' | 'é' | 'ẻ' | 'ẽ' | 'ẹ' | 'ê' | 'ề' | 'ế' | 'ể' | 'ễ' | 'ệ' => 'e',
        'i' | 'ì' | 'í' | 'ỉ' | 'ĩ' | 'ị' => 'i',
        'o' | 'ò' | 'ó' | 'ỏ' | 'õ' | 'ọ' | 'ô' | 'ồ' | 'ố' | 'ổ' | 'ỗ' | 'ộ' | 'ơ' | 'ờ'
        | 'ớ' | 'ở' | 'ỡ' | 'ợ' => 'o',
        'u' | 'ù' | 'ú' | 'ủ' | 'ũ' | 'ụ' | 'ư' | 'ừ' | 'ứ' | 'ử' | 'ữ' | 'ự' => 'u',
        'y' | 'ỳ' | 'ý' | 'ỷ' | 'ỹ' | 'ỵ' => 'y',
        'đ' => 'd',
        other => other,
    };
    Some(mapped)
}

/// Zero-allocation prefix matcher for Vietnamese continuations:
/// - Empty `lower_prefix` matches everything.
/// - Pure ASCII `lower_prefix` matches tone-insensitively (e.g. `"phim"` / `"ph"` matches `"phím"`).
/// - Diacritic `lower_prefix` matches exact lowercase prefix.
#[inline]
fn vi_continuation_matches_prefix(candidate: &str, lower_prefix: &str) -> bool {
    if lower_prefix.is_empty() {
        return true;
    }
    if candidate.starts_with(lower_prefix) {
        return true;
    }
    if !lower_prefix.is_ascii() {
        return false;
    }
    let mut pref_bytes = lower_prefix.bytes();
    for ch in candidate.chars() {
        for lc in ch.to_lowercase() {
            if let Some(folded) = fold_vi_char(lc) {
                match pref_bytes.next() {
                    Some(pb) if folded as u32 == pb as u32 => {}
                    Some(_) => return false,
                    None => return true,
                }
            }
        }
    }
    pref_bytes.next().is_none()
}

/// Maps all Vietnamese diacritics (including `đ`/`Đ`) to plain lowercase ASCII.
/// Matches `fst-builder`'s `fold_vi_to_ascii` encoding for `vi_folded.fst`.
pub fn fold_vi_ascii(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    for ch in s.chars() {
        for lc in ch.to_lowercase() {
            if let Some(mapped) = fold_vi_char(lc) {
                out.push(mapped);
            }
        }
    }
    out
}

/// Decomposes Hangul syllables (`U+AC00..=U+D7A3`) to Compatibility Jamo (`U+3131..=U+3163`),
/// matching `fst-builder`'s encoding for `ko_jamo.fst`. Non-syllable characters pass through unchanged.
pub fn decompose_ko_jamo(s: &str) -> String {
    let mut out = String::with_capacity(s.len() * 2);
    for ch in s.chars() {
        let cp = ch as u32;
        if (HANGUL_BASE..=HANGUL_END).contains(&cp) {
            let idx = cp - HANGUL_BASE;
            let l = (idx / 588) as usize;
            let v = ((idx % 588) / 28) as usize;
            let t = (idx % 28) as usize;
            out.push(CHOSEONG_COMPAT[l]);
            out.push(JUNGSEONG_COMPAT[v]);
            if t > 0 {
                out.push(JONGSEONG_COMPAT[t]);
            }
        } else {
            out.push(ch);
        }
    }
    out
}

#[derive(Debug)]
pub enum LexiconError {
    Io(std::io::Error),
    Fst(fst::Error),
    InvalidSlice,
}

impl fmt::Display for LexiconError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            LexiconError::Io(e) => write!(f, "IO error: {e}"),
            LexiconError::Fst(e) => write!(f, "FST error: {e}"),
            LexiconError::InvalidSlice => write!(f, "invalid fd/offset/length for FST mmap"),
        }
    }
}

impl std::error::Error for LexiconError {}

impl From<std::io::Error> for LexiconError {
    fn from(e: std::io::Error) -> Self {
        LexiconError::Io(e)
    }
}

impl From<fst::Error> for LexiconError {
    fn from(e: fst::Error) -> Self {
        LexiconError::Fst(e)
    }
}

enum BackingBytes {
    Mmap(Mmap),
    Owned(Vec<u8>),
}

impl AsRef<[u8]> for BackingBytes {
    #[inline]
    fn as_ref(&self) -> &[u8] {
        match self {
            BackingBytes::Mmap(m) => m.as_ref(),
            BackingBytes::Owned(v) => v.as_slice(),
        }
    }
}

/// Zero-copy FST-backed lexicon supporting EN, VI, and KO dictionaries.
pub struct LexiconFst {
    map: Option<Map<BackingBytes>>,
}

impl Default for LexiconFst {
    fn default() -> Self {
        Self::empty()
    }
}

impl LexiconFst {
    /// Creates an empty lexicon (returns no suggestions and 0.0 probabilities).
    pub const fn empty() -> Self {
        Self { map: None }
    }

    /// Loads an FST map from owned bytes (zero-copy over the slice).
    pub fn from_bytes(bytes: Vec<u8>) -> Result<Self, LexiconError> {
        if bytes.is_empty() {
            return Ok(Self::empty());
        }
        let map = Map::new(BackingBytes::Owned(bytes))?;
        Ok(Self { map: Some(map) })
    }

    /// Loads an FST map directly via read-only `mmap` from an Android `AssetFileDescriptor`
    /// `(fd, offset, len)` without taking ownership of (or closing) `fd`.
    #[cfg(unix)]
    pub fn from_fd(fd: i32, offset: u64, len: usize) -> Result<Self, LexiconError> {
        if fd < 0 || len == 0 {
            return Ok(Self::empty());
        }
        // SAFETY: `fd` is an open file descriptor owned by the caller (e.g. Android AssetFileDescriptor).
        // Wrapping in `ManuallyDrop` ensures Rust never closes the caller's descriptor.
        let file = ManuallyDrop::new(unsafe { File::from_raw_fd(fd) });
        // SAFETY: The APK asset slice is immutable and read-only for the lifetime of the process.
        let mmap = unsafe { MmapOptions::new().offset(offset).len(len).map(&*file)? };
        let map = Map::new(BackingBytes::Mmap(mmap))?;
        Ok(Self { map: Some(map) })
    }

    /// Builds an in-memory `LexiconFst` from `(word, frequency)` pairs (handles sorting & dedup).
    pub fn build_from_pairs(entries: &[(&str, u64)]) -> Result<Self, LexiconError> {
        if entries.is_empty() {
            return Ok(Self::empty());
        }
        let mut sorted: BTreeMap<String, u64> = BTreeMap::new();
        for &(word, freq) in entries {
            let key = word.to_lowercase();
            sorted
                .entry(key)
                .and_modify(|v| {
                    if freq > *v {
                        *v = freq;
                    }
                })
                .or_insert(freq);
        }
        let mut builder = MapBuilder::memory();
        for (word, freq) in sorted {
            builder.insert(word.as_bytes(), freq)?;
        }
        let bytes = builder.into_inner()?;
        Self::from_bytes(bytes)
    }

    /// Returns `true` if no dictionary is loaded.
    pub const fn is_empty(&self) -> bool {
        self.map.is_none()
    }

    /// Exact byte-slice lookup of `key` without case folding or heap allocation.
    /// Ideal for caseless scripts (e.g. Hangul) and pre-lowercased keys on hot paths.
    #[inline]
    pub fn get_exact(&self, key: &str) -> Option<u64> {
        self.map.as_ref()?.get(key.as_bytes())
    }

    /// Exact lookup of `word` (case-insensitive) returning its frequency weight.
    pub fn get(&self, word: &str) -> Option<u64> {
        let map = self.map.as_ref()?;
        if word.is_ascii() {
            if word.bytes().all(|b| !b.is_ascii_uppercase()) {
                return map.get(word.as_bytes());
            }
        } else if !word.chars().any(char::is_uppercase) {
            return map.get(word.as_bytes());
        }
        let lower = word.to_lowercase();
        map.get(lower.as_bytes())
    }

    /// Returns up to `limit` prefix completions sorted by descending frequency.
    pub fn suggest_prefix(&self, prefix: &str, limit: usize) -> Vec<(String, u64)> {
        let Some(map) = self.map.as_ref() else {
            return Vec::new();
        };
        if prefix.is_empty() || limit == 0 {
            return Vec::new();
        }

        let lower = prefix.to_lowercase();
        let lower_bytes = lower.as_bytes();
        let prefix_chars = lower.chars().count();
        let scan_limit = if prefix_chars <= 1 { MAX_PREFIX_SCAN_SHORT } else { MAX_PREFIX_SCAN };
        let mut stream = map.range().ge(lower_bytes).into_stream();

        let mut results: Vec<(String, u64)> = Vec::with_capacity(limit.min(32));
        let mut scanned = 0usize;

        while let Some((key_bytes, raw_freq)) = stream.next() {
            if !key_bytes.starts_with(lower_bytes) {
                break;
            }
            scanned += 1;
            if let Ok(word) = std::str::from_utf8(key_bytes) {
                let mut freq = rank_prefix_score(raw_freq, prefix_chars, word.chars().count());
                // Fast reject before inflection lookup or heap allocation when top-k is already full.
                if results.len() == limit && freq < results[limit - 1].1 {
                    if scanned >= scan_limit {
                        break;
                    }
                    continue;
                }
                if key_bytes.len() > lower_bytes.len() {
                    freq = demote_ascii_inflection(map, key_bytes, raw_freq, freq);
                }
                if results.len() < limit {
                    results.push((word.to_owned(), freq));
                    if results.len() == limit {
                        results.sort_unstable_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0)));
                    }
                } else {
                    let last = &results[limit - 1];
                    if freq > last.1 || (freq == last.1 && word < last.0.as_str()) {
                        results.pop();
                        results.push((word.to_owned(), freq));
                        results.sort_unstable_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0)));
                    }
                }
            }
            if scanned >= scan_limit {
                break;
            }
        }

        if results.len() < limit {
            results.sort_unstable_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0)));
        }
        results
    }


    /// Scans mapped `'<key>\t<value>'` FST entries (such as `vi_folded.fst` and `ko_jamo.fst`)
    /// whose `<key>` starts with `folded_prefix`, returning up to `limit` unique `<value>`
    /// candidates sorted by descending frequency.
    pub fn suggest_mapped_prefix(&self, folded_prefix: &str, limit: usize) -> Vec<(String, u64)> {
        let Some(map) = self.map.as_ref() else {
            return Vec::new();
        };
        if folded_prefix.is_empty() || limit == 0 || folded_prefix.contains('\t') {
            return Vec::new();
        }

        let query: Cow<'_, str> = if folded_prefix.bytes().any(|b| b.is_ascii_uppercase()) {
            Cow::Owned(folded_prefix.to_ascii_lowercase())
        } else {
            Cow::Borrowed(folded_prefix)
        };

        let query_bytes = query.as_bytes();
        let query_chars = query.chars().count();
        let scan_limit = if query_chars <= 1 { MAX_MAPPED_PREFIX_SCAN_SHORT } else { MAX_MAPPED_PREFIX_SCAN };
        let mut stream = map.range().ge(query_bytes).into_stream();

        let mut results: Vec<(String, u64)> = Vec::with_capacity(limit.min(32));
        let mut scanned = 0usize;

        while let Some((key_bytes, raw_freq)) = stream.next() {
            if !key_bytes.starts_with(query_bytes) {
                break;
            }
            scanned += 1;
            if let Ok(key_str) = std::str::from_utf8(key_bytes) {
                if let Some((mapped_key, value)) = key_str.split_once('\t') {
                    if !value.is_empty() {
                        // O(1) byte-length fast path (zero per-entry UTF-8 char iteration).
                        let freq = if mapped_key.len() == query_bytes.len() {
                            raw_freq.saturating_mul(3) / 2
                        } else if value.len() <= 12 {
                            raw_freq
                        } else {
                            let denom = 8u64.saturating_add(((value.len() - 12) / 2) as u64);
                            raw_freq.saturating_mul(8) / denom
                        };
                        // Fast reject before heap allocation or dedup scan when top-k is already full.
                        if results.len() == limit && freq < results[limit - 1].1 {
                            if scanned >= scan_limit {
                                break;
                            }
                            continue;
                        }
                        if let Some(existing) = results.iter_mut().find(|(w, _)| w == value) {
                            if freq > existing.1 {
                                existing.1 = freq;
                                results.sort_unstable_by(|a, b| {
                                    b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0))
                                });
                            }
                        } else if results.len() < limit {
                            results.push((value.to_owned(), freq));
                            if results.len() == limit {
                                results.sort_unstable_by(|a, b| {
                                    b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0))
                                });
                            }
                        } else {
                            let last = &results[limit - 1];
                            if freq > last.1 || (freq == last.1 && value < last.0.as_str()) {
                                results.pop();
                                results.push((value.to_owned(), freq));
                                results.sort_unstable_by(|a, b| {
                                    b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0))
                                });
                            }
                        }
                    }
                }
            }
            if scanned >= scan_limit {
                break;
            }
        }

        if results.len() < limit {
            results.sort_unstable_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0)));
        }
        results
    }


    /// Exact-key lookup for mapped FSTs whose keys are `<folded>\t<accented>`.
    /// Scans all entries matching `<exact_key>\t*` and retains the top-`limit` by frequency.
    pub fn lookup_mapped_exact(&self, exact_key: &str, limit: usize) -> Vec<(String, u64)> {
        let Some(map) = self.map.as_ref() else {
            return Vec::new();
        };
        if exact_key.is_empty() || limit == 0 || exact_key.contains('\t') {
            return Vec::new();
        }
        let mut prefix = String::with_capacity(exact_key.len() + 1);
        for ch in exact_key.chars() {
            for lc in ch.to_lowercase() {
                prefix.push(lc);
            }
        }
        prefix.push('\t');
        let prefix_bytes = prefix.as_bytes();
        let mut stream = map.range().ge(prefix_bytes).into_stream();
        let mut results: Vec<(String, u64)> = Vec::with_capacity(limit.min(32));
        while let Some((key_bytes, freq)) = stream.next() {
            if !key_bytes.starts_with(prefix_bytes) {
                break;
            }
            if let Ok(val) = std::str::from_utf8(&key_bytes[prefix_bytes.len()..]) {
                if !val.is_empty() {
                    if results.len() < limit {
                        results.push((val.to_string(), freq));
                        if results.len() == limit {
                            results.sort_unstable_by(|a, b| {
                                b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0))
                            });
                        }
                    } else {
                        let last = &results[limit - 1];
                        if freq > last.1 || (freq == last.1 && val < last.0.as_str()) {
                            results.pop();
                            results.push((val.to_string(), freq));
                            results.sort_unstable_by(|a, b| {
                                b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0))
                            });
                        }
                    }
                }
            }
        }
        if results.len() < limit {
            results.sort_unstable_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0)));
        }
        results
    }


    /// Queries an n-gram FST (`vi_ngrams.fst` / `ko_ngrams.fst`) for next-word predictions:
    /// checks trigram `'<prev2> <prev1>\t'` first, then backs off to bigram `'<prev1>\t'`
    /// to fill remaining slots up to `limit`.
    pub fn predict_ngram(&self, prev2: &str, prev1: &str, limit: usize) -> Vec<(String, u64)> {
        let Some(map) = self.map.as_ref() else {
            return Vec::new();
        };
        if limit == 0 {
            return Vec::new();
        }
        let p1 = prev1.trim().to_lowercase();
        if p1.is_empty() {
            return Vec::new();
        }
        let p2 = prev2.trim().to_lowercase();

        let mut results: Vec<(String, u64)> = Vec::with_capacity(limit.min(32));

        // 1. Trigram context: "<prev2> <prev1>\t<next>"
        if !p2.is_empty() {
            let tri_prefix = format!("{p2} {p1}\t");
            let tri_hits = Self::scan_ngram_prefix(map, &tri_prefix, limit);
            for (word, weight) in tri_hits {
                if results.len() >= limit {
                    break;
                }
                if !results.iter().any(|(w, _)| w == &word) {
                    results.push((word, weight));
                }
            }
        }

        // 2. Bigram backoff: "<prev1>\t<next>"
        if results.len() < limit {
            let bi_prefix = format!("{p1}\t");
            let bi_hits = Self::scan_ngram_prefix(map, &bi_prefix, limit);
            for (word, weight) in bi_hits {
                if results.len() >= limit {
                    break;
                }
                if !results.iter().any(|(w, _)| w == &word) {
                    results.push((word, weight));
                }
            }
        }

        results
    }

    fn scan_ngram_prefix(
        map: &Map<BackingBytes>,
        prefix: &str,
        limit: usize,
    ) -> Vec<(String, u64)> {
        let prefix_bytes = prefix.as_bytes();
        let mut stream = map.range().ge(prefix_bytes).into_stream();
        let prefix_len = prefix_bytes.len();

        let mut results: Vec<(String, u64)> = Vec::with_capacity(limit.min(32));
        let mut scanned = 0usize;

        while let Some((key_bytes, weight)) = stream.next() {
            if !key_bytes.starts_with(prefix_bytes) {
                break;
            }
            scanned += 1;
            if key_bytes.len() > prefix_len {
                if let Ok(key_str) = std::str::from_utf8(key_bytes) {
                    let next_word = &key_str[prefix_len..];
                    if !next_word.is_empty() && !next_word.contains('\t') {
                        if results.len() < limit {
                            results.push((next_word.to_owned(), weight));
                            if results.len() == limit {
                                results.sort_unstable_by(|a, b| {
                                    b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0))
                                });
                            }
                        } else if let Some(last) = results.last() {
                            if weight > last.1 || (weight == last.1 && next_word < last.0.as_str())
                            {
                                results.pop();
                                results.push((next_word.to_owned(), weight));
                                results.sort_unstable_by(|a, b| {
                                    b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0))
                                });
                            }
                        }
                    }
                }
            }
            if scanned >= MAX_PREFIX_SCAN {
                break;
            }
        }

        if results.len() < limit {
            results.sort_unstable_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0)));
        }
        results
    }

    /// Suggests natural Vietnamese 2-syllable compound continuations using `vi_ngram_fst`
    /// (`<syl1>\t<syl2>`) with confirmation/backfill from `self` (`vi.fst` containing `<syl1> <syl2>`).
    ///
    /// - When `prev1` is non-empty (user already committed the first syllable, e.g. `prev1 = "bàn"`),
    ///   returns 2nd-syllable continuations (`"phím"`, `"ghế"`, ...) optionally filtered by `prefix`
    ///   (supporting both diacritic and tone-insensitive ASCII prefixes).
    /// - When `prev1` is empty and `prefix` is non-empty (user is composing the first syllable, e.g.
    ///   `prefix = "bàn"`, or `"bàn ph"`), returns full 2-syllable compounds (`"bàn phím"`, `"bàn ghế"`).
    pub fn suggest_vi_compounds(
        &self,
        prefix: &str,
        prev1: &str,
        vi_ngram_fst: &LexiconFst,
        limit: usize,
    ) -> Vec<(String, u64)> {
        if limit == 0 {
            return Vec::new();
        }

        let p1_trim = prev1.trim();
        let pref_trim = prefix.trim();

        // Determine (first_syllable, second_prefix, emit_full_compound).
        let (first_syl, second_pref, emit_full) = if !p1_trim.is_empty() {
            (p1_trim.to_lowercase(), pref_trim.to_lowercase(), false)
        } else if !pref_trim.is_empty() {
            let lower = pref_trim.to_lowercase();
            if let Some((first, rest)) = lower.rsplit_once(' ') {
                let first_t = first.trim();
                if first_t.is_empty() {
                    return Vec::new();
                }
                (first_t.to_owned(), rest.trim().to_owned(), true)
            } else {
                (lower, String::new(), true)
            }
        } else {
            return Vec::new();
        };

        if first_syl.is_empty() || first_syl.contains('\t') {
            return Vec::new();
        }

        let first_bytes = first_syl.as_bytes();
        // Stack-allocated scratch buffer for zero-alloc FST lookups ("<syl1>\t" / "<syl1> <syl2>").
        let mut key_buf = [0u8; 128];
        if first_bytes.len() + 2 > key_buf.len() {
            return Vec::new();
        }

        let mut results: Vec<(String, u64)> = Vec::with_capacity(limit.min(32));

        // Helper closure to check if "<first_syl> <next>" is a lexicalized compound in `self` (`vi.fst`).
        let lookup_compound_freq = |next_bytes: &[u8]| -> Option<u64> {
            let vi_map = self.map.as_ref()?;
            let total_len = first_bytes.len() + 1 + next_bytes.len();
            if total_len > 128 {
                return None;
            }
            let mut cbuf = [0u8; 128];
            cbuf[..first_bytes.len()].copy_from_slice(first_bytes);
            cbuf[first_bytes.len()] = b' ';
            cbuf[first_bytes.len() + 1..total_len].copy_from_slice(next_bytes);
            vi_map.get(&cbuf[..total_len])
        };

        let mut push_candidate = |next_word: &str, score: u64| {
            // Fast reject before constructing String when top-k is already full.
            if results.len() == limit && score < results[limit - 1].1 {
                return;
            }
            let formatted = if emit_full {
                let mut s = String::with_capacity(first_syl.len() + 1 + next_word.len());
                s.push_str(&first_syl);
                s.push(' ');
                s.push_str(next_word);
                s
            } else {
                next_word.to_owned()
            };

            if let Some(existing) = results.iter_mut().find(|(w, _)| *w == formatted) {
                if score > existing.1 {
                    existing.1 = score;
                    results.sort_unstable_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0)));
                }
            } else if results.len() < limit {
                results.push((formatted, score));
                if results.len() == limit {
                    results.sort_unstable_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0)));
                }
            } else {
                let last = &results[limit - 1];
                if score > last.1 || (score == last.1 && formatted < last.0) {
                    results.pop();
                    results.push((formatted, score));
                    results.sort_unstable_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0)));
                }
            }
        };

        // 1. Primary scan: `vi_ngram_fst` bigram entries "<first_syl>\t<next>".
        if let Some(ngram_map) = vi_ngram_fst.map.as_ref() {
            let tab_len = first_bytes.len() + 1;
            key_buf[..first_bytes.len()].copy_from_slice(first_bytes);
            key_buf[first_bytes.len()] = b'\t';
            let tab_prefix = &key_buf[..tab_len];

            let mut stream = ngram_map.range().ge(tab_prefix).into_stream();
            let mut scanned = 0usize;

            while let Some((k_bytes, weight)) = stream.next() {
                if !k_bytes.starts_with(tab_prefix) {
                    break;
                }
                scanned += 1;
                if k_bytes.len() > tab_len {
                    let next_bytes = &k_bytes[tab_len..];
                    if !next_bytes.contains(&b'\t') && !next_bytes.contains(&b' ') {
                        if let Ok(next_word) = std::str::from_utf8(next_bytes) {
                            if !next_word.is_empty()
                                && vi_continuation_matches_prefix(next_word, &second_pref)
                            {
                                // Combine n-gram weight + `vi.fst` compound frequency when `<syl1> <next>`
                                // is a confirmed lexicalized 2-syllable compound in `vi.fst` so true
                                // compounds (e.g. "bàn phím", "trà sữa") rank ahead of incidental bigrams.
                                let score = if let Some(cfreq) = lookup_compound_freq(next_bytes) {
                                    weight.saturating_add(cfreq)
                                } else {
                                    weight
                                };
                                push_candidate(next_word, score);
                            }
                        }
                    }
                }
                if scanned >= MAX_PREFIX_SCAN {
                    break;
                }
            }
        }

        // 2. Secondary scan/backfill: `self` (`vi.fst`) 2-syllable entries "<first_syl> <next>".
        if let Some(vi_map) = self.map.as_ref() {
            let sp_len = first_bytes.len() + 1;
            key_buf[..first_bytes.len()].copy_from_slice(first_bytes);
            key_buf[first_bytes.len()] = b' ';
            let sp_prefix = &key_buf[..sp_len];

            let mut stream = vi_map.range().ge(sp_prefix).into_stream();
            let mut scanned = 0usize;

            while let Some((k_bytes, freq)) = stream.next() {
                if !k_bytes.starts_with(sp_prefix) {
                    break;
                }
                scanned += 1;
                if k_bytes.len() > sp_len {
                    let next_bytes = &k_bytes[sp_len..];
                    // Only single-syllable 2nd tokens (forming a 2-syllable compound).
                    if !next_bytes.contains(&b' ') && !next_bytes.contains(&b'\t') {
                        if let Ok(next_word) = std::str::from_utf8(next_bytes) {
                            if !next_word.is_empty()
                                && vi_continuation_matches_prefix(next_word, &second_pref)
                            {
                                push_candidate(next_word, freq);
                            }
                        }
                    }
                }
                if scanned >= MAX_PREFIX_SCAN {
                    break;
                }
            }
        }

        if results.len() < limit {
            results.sort_unstable_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0)));
        }
        results
    }

    /// Computes normalized next-character probability distribution `P(next_char | prefix)`
    /// over all words in the FST starting with `prefix`.
    pub fn next_char_distribution(&self, prefix: &str) -> Vec<(char, f64)> {
        let Some(map) = self.map.as_ref() else {
            return Vec::new();
        };
        if prefix.is_empty() {
            return Vec::new();
        }

        let lower = prefix.to_lowercase();
        let prefix_len = lower.len();
        let aut = Str::new(&lower).starts_with();
        let mut stream = map.search(aut).into_stream();

        let mut counts: BTreeMap<char, u64> = BTreeMap::new();
        let mut total: u64 = 0;
        let mut scanned = 0usize;

        while let Some((key_bytes, freq)) = stream.next() {
            scanned += 1;
            if key_bytes.len() > prefix_len {
                if let Ok(rest) = std::str::from_utf8(&key_bytes[prefix_len..]) {
                    if let Some(next_ch) = rest.chars().next() {
                        let weight = freq.max(1);
                        let entry = counts.entry(next_ch).or_insert(0);
                        *entry = entry.saturating_add(weight);
                        total = total.saturating_add(weight);
                    }
                }
            }
            if scanned >= MAX_PREFIX_SCAN {
                break;
            }
        }

        if total == 0 {
            return Vec::new();
        }
        let total_f = total as f64;
        let mut dist: Vec<(char, f64)> = counts
            .into_iter()
            .map(|(ch, w)| (ch, (w as f64) / total_f))
            .collect();
        dist.sort_unstable_by(|a, b| b.1.total_cmp(&a.1).then_with(|| a.0.cmp(&b.0)));
        dist
    }

    /// Returns `P(ch | prefix)` in `[0.0, 1.0]` directly from the FST without allocating
    /// a full map when `ch` is queried during touch resolution.
    pub fn next_char_probability(&self, prefix: &str, ch: char) -> f64 {
        let Some(map) = self.map.as_ref() else {
            return 0.0;
        };
        if prefix.is_empty() {
            return 0.0;
        }

        let target = ch.to_lowercase().next().unwrap_or(ch);
        let lower = prefix.to_lowercase();
        let prefix_len = lower.len();
        let aut = Str::new(&lower).starts_with();
        let mut stream = map.search(aut).into_stream();

        let mut target_mass: u64 = 0;
        let mut total_mass: u64 = 0;
        let mut scanned = 0usize;

        while let Some((key_bytes, freq)) = stream.next() {
            scanned += 1;
            if key_bytes.len() > prefix_len {
                if let Ok(rest) = std::str::from_utf8(&key_bytes[prefix_len..]) {
                    if let Some(next_ch) = rest.chars().next() {
                        let weight = freq.max(1);
                        total_mass = total_mass.saturating_add(weight);
                        if next_ch == target {
                            target_mass = target_mass.saturating_add(weight);
                        }
                    }
                }
            }
            if scanned >= MAX_PREFIX_SCAN {
                break;
            }
        }

        if total_mass == 0 {
            0.0
        } else {
            (target_mass as f64) / (total_mass as f64)
        }
    }
}

/// Stack-allocated Weighted Damerau-Levenshtein distance using fixed `[f64; 64]` rows
/// (zero heap allocations on the hot path; inputs truncated at [`MAX_DL_LEN`] = 63 chars).
///
/// - Insertion cost: `1.0`
/// - Deletion cost: `1.0`
/// - Substitution cost: `sub_cost(a_char, b_char)` (`0.0` when identical)
/// - Adjacent transposition cost: `0.8`
pub fn weighted_damerau_levenshtein<F>(a: &str, b: &str, sub_cost: F) -> f64
where
    F: Fn(char, char) -> f64,
{
    let mut a_chars = ['\0'; 64];
    let mut b_chars = ['\0'; 64];

    let mut m = 0usize;
    for ch in a.chars().take(MAX_DL_LEN) {
        a_chars[m] = ch;
        m += 1;
    }
    let mut n = 0usize;
    for ch in b.chars().take(MAX_DL_LEN) {
        b_chars[n] = ch;
        n += 1;
    }

    if m == 0 {
        return n as f64;
    }
    if n == 0 {
        return m as f64;
    }

    let mut prev2 = [0.0f64; 64];
    let mut prev1 = [0.0f64; 64];
    let mut curr = [0.0f64; 64];

    for (j, slot) in prev1.iter_mut().enumerate().take(n + 1) {
        *slot = j as f64;
    }

    for i in 1..=m {
        curr[0] = i as f64;
        let ai = a_chars[i - 1];
        for j in 1..=n {
            let bj = b_chars[j - 1];
            let s_cost = if ai == bj { 0.0 } else { sub_cost(ai, bj) };

            let del = prev1[j] + 1.0;
            let ins = curr[j - 1] + 1.0;
            let sub = prev1[j - 1] + s_cost;
            let mut best = del.min(ins).min(sub);

            if i > 1 && j > 1 && ai == b_chars[j - 2] && a_chars[i - 2] == bj {
                let trans = prev2[j - 2] + 0.8;
                if trans < best {
                    best = trans;
                }
            }
            curr[j] = best;
        }
        prev2[..=n].copy_from_slice(&prev1[..=n]);
        prev1[..=n].copy_from_slice(&curr[..=n]);
    }

    prev1[n]
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;
    #[cfg(unix)]
    use std::os::unix::io::AsRawFd;

    fn sample_en_fst() -> LexiconFst {
        LexiconFst::build_from_pairs(&[
            ("the", 1000),
            ("there", 500),
            ("their", 450),
            ("they", 600),
            ("this", 800),
            ("that", 900),
            ("through", 200),
            ("three", 150),
            ("hello", 700),
            ("help", 400),
        ])
        .unwrap()
    }

    #[test]
    fn test_fst_exact_get_case_insensitive() {
        let fst = sample_en_fst();
        assert_eq!(fst.get("the"), Some(1000));
        assert_eq!(fst.get("THE"), Some(1000));
        assert_eq!(fst.get("nonexistent"), None);
    }

    #[test]
    fn test_fst_suggest_prefix_sorted_by_frequency() {
        let fst = sample_en_fst();
        let top3 = fst.suggest_prefix("th", 3);
        assert_eq!(top3.len(), 3);
        assert_eq!(top3[0], ("the".to_string(), 1000));
        assert_eq!(top3[1], ("that".to_string(), 900));
        assert_eq!(top3[2], ("this".to_string(), 800));
    }

    #[test]
    fn test_fst_next_char_distribution_sums_to_one() {
        let fst = sample_en_fst();
        let dist = fst.next_char_distribution("th");
        assert!(!dist.is_empty());
        let sum: f64 = dist.iter().map(|(_, p)| *p).sum();
        assert!((sum - 1.0).abs() < 1e-9);
        // 'e' (the+there+their+they = 2550) should be the highest probability next char.
        assert_eq!(dist[0].0, 'e');
    }

    #[test]
    fn test_fst_next_char_probability_matches_distribution() {
        let fst = sample_en_fst();
        let p_e = fst.next_char_probability("th", 'e');
        let p_r = fst.next_char_probability("th", 'r');
        // 'e' mass = 2550, 'r' mass = 350 -> p_e > 7 * p_r
        assert!(p_e > 4.0 * p_r);
        assert!(p_r > 0.0);
    }

    #[test]
    fn test_fst_unicode_vietnamese_and_korean_prefix() {
        let fst = LexiconFst::build_from_pairs(&[
            ("tiếng", 900),
            ("tiền", 700),
            ("tiện", 300),
            ("안녕", 950),
            ("안녕하세요", 800),
        ])
        .unwrap();

        let vi = fst.suggest_prefix("ti", 2);
        assert_eq!(vi[0].0, "tiếng");
        assert_eq!(vi[1].0, "tiền");

        let ko = fst.suggest_prefix("안", 2);
        assert_eq!(ko[0].0, "안녕");
        assert_eq!(ko[1].0, "안녕하세요");
    }

    #[cfg(unix)]
    #[test]
    fn test_fst_from_fd_with_nonzero_offset_mmap() {
        let mut builder = MapBuilder::memory();
        builder.insert(b"apple", 300).unwrap();
        builder.insert(b"apply", 200).unwrap();
        builder.insert(b"banana", 150).unwrap();
        let fst_bytes = builder.into_inner().unwrap();

        let tmp = std::env::temp_dir().join("jboard_fst_offset_test.bin");
        let padding = vec![0xAAu8; 4096];
        {
            let mut f = File::create(&tmp).unwrap();
            f.write_all(&padding).unwrap();
            f.write_all(&fst_bytes).unwrap();
            f.write_all(&[0xBBu8; 128]).unwrap();
        }

        let file = File::open(&tmp).unwrap();
        let loaded = LexiconFst::from_fd(file.as_raw_fd(), 4096, fst_bytes.len()).unwrap();
        assert_eq!(loaded.get("apple"), Some(300));
        assert_eq!(loaded.get("apply"), Some(200));
        assert_eq!(loaded.suggest_prefix("app", 2)[0].0, "apple");

        // Confirm `from_fd` did NOT close `file` (metadata call still succeeds).
        assert!(file.metadata().is_ok());
        drop(loaded);
        drop(file);
        let _ = std::fs::remove_file(&tmp);
    }

    #[test]
    fn test_weighted_dl_identical_and_empty() {
        assert_eq!(weighted_damerau_levenshtein("hello", "hello", |_, _| 1.0), 0.0);
        assert_eq!(weighted_damerau_levenshtein("", "abc", |_, _| 1.0), 3.0);
        assert_eq!(weighted_damerau_levenshtein("abc", "", |_, _| 1.0), 3.0);
    }

    #[test]
    fn test_weighted_dl_adjacent_transposition_cheaper_than_two_edits() {
        let d = weighted_damerau_levenshtein("teh", "the", |_, _| 1.0);
        assert!((d - 0.8).abs() < 1e-9);
    }

    #[test]
    fn test_weighted_dl_spatial_substitution_weight() {
        // Adjacent key typo ('e' vs 'r') has cost 0.4; distant key ('e' vs 'p') has cost 1.0.
        let sub = |a: char, b: char| {
            if (a == 'e' && b == 'r') || (a == 'r' && b == 'e') {
                0.4
            } else {
                1.0
            }
        };
        let d_adj = weighted_damerau_levenshtein("thr", "the", sub);
        let d_far = weighted_damerau_levenshtein("thp", "the", sub);
        assert!((d_adj - 0.4).abs() < 1e-9);
        assert!((d_far - 1.0).abs() < 1e-9);
        assert!(d_adj < d_far);
    }

    #[test]
    fn test_weighted_dl_handles_long_strings_safely_on_stack() {
        let a = "a".repeat(100);
        let b = "a".repeat(100);
        assert_eq!(weighted_damerau_levenshtein(&a, &b, |_, _| 1.0), 0.0);
    }

    #[test]
    fn test_fold_vi_ascii_all_diacritics_and_d_stroke() {
        assert_eq!(fold_vi_ascii("Tiếng Việt"), "tieng viet");
        assert_eq!(fold_vi_ascii("Đường Đi"), "duong di");
        assert_eq!(fold_vi_ascii("được không"), "duoc khong");
        assert_eq!(fold_vi_ascii("ẮẲẴẶẦẤẨẪẬỜỚỞỠỢỪỨỬỮỰỲÝỶỸỴ"), "aaaaaaaaaooooouuuuuyyyyy");
        assert_eq!(fold_vi_ascii("hello123"), "hello123");
    }

    #[test]
    fn test_decompose_ko_jamo_matches_compat_jamo() {
        assert_eq!(decompose_ko_jamo("한글"), "ㅎㅏㄴㄱㅡㄹ");
        assert_eq!(decompose_ko_jamo("안녕"), "ㅇㅏㄴㄴㅕㅇ");
        assert_eq!(decompose_ko_jamo("하"), "ㅎㅏ");
        assert_eq!(decompose_ko_jamo("안ㄴ"), "ㅇㅏㄴㄴ");
        assert_eq!(decompose_ko_jamo("abc"), "abc");
    }

    #[test]
    fn test_suggest_mapped_prefix_vi_folded_and_ko_jamo() {
        let vi_folded = LexiconFst::build_from_pairs(&[
            ("tieng\ttiếng", 900),
            ("tieng\ttiêng", 100),
            ("tien\ttiền", 700),
            ("di\tđi", 950),
            ("di\tdi", 200),
        ])
        .unwrap();

        let hits = vi_folded.suggest_mapped_prefix("tieng", 3);
        assert_eq!(hits[0].0, "tiếng");
        assert_eq!(hits[1].0, "tiêng");
        assert!(hits[0].1 > hits[1].1);

        let di_hits = vi_folded.suggest_mapped_prefix("di", 2);
        assert_eq!(di_hits[0].0, "đi");
        assert_eq!(di_hits[1].0, "di");
        assert!(di_hits[0].1 > di_hits[1].1);

        let ko_jamo = LexiconFst::build_from_pairs(&[
            ("ㅎㅏㄴㄱㅜㄱ\t한국", 900),
            ("ㅎㅏㄱㄱㅛ\t학교", 700),
            ("ㅎㅏㄷㅏ\t하다", 800),
        ])
        .unwrap();
        let ko_hits = ko_jamo.suggest_mapped_prefix(&decompose_ko_jamo("하"), 3);
        assert_eq!(ko_hits[0].0, "한국");
        assert_eq!(ko_hits[1].0, "하다");
        assert_eq!(ko_hits[2].0, "학교");
    }

    #[test]
    fn test_predict_ngram_trigram_first_then_bigram_backoff() {
        let ngram = LexiconFst::build_from_pairs(&[
            ("xin chào\tbạn", 500),
            ("chào\tem", 900),
            ("chào\tanh", 800),
            ("chào\tbạn", 700),
        ])
        .unwrap();

        // Trigram "xin chào" -> "bạn" ranks first, then bigram "chào" fills "em", "anh" (deduping "bạn").
        let preds = ngram.predict_ngram("xin", "chào", 3);
        assert_eq!(preds.len(), 3);
        assert_eq!(preds[0].0, "bạn");
        assert_eq!(preds[1].0, "em");
        assert_eq!(preds[2].0, "anh");

        // Bigram-only when prev2 is empty.
        let bi = ngram.predict_ngram("", "chào", 2);
        assert_eq!(bi[0].0, "em");
        assert_eq!(bi[1].0, "anh");
    }

    #[test]
    fn test_lookup_mapped_exact_returns_top_k_not_first_lex() {
        // Insert 20 variants under the same folded key where lexicographically later entries
        // have the highest frequencies; limit=3 must return the top 3 by frequency.
        let mut pairs: Vec<(String, u64)> = Vec::new();
        for i in 0..20u64 {
            pairs.push((format!("ma\tvariant_{i:02}"), i + 1));
        }
        let refs: Vec<(&str, u64)> = pairs.iter().map(|(k, v)| (k.as_str(), *v)).collect();
        let fst = LexiconFst::build_from_pairs(&refs).unwrap();

        let top3 = fst.lookup_mapped_exact("ma", 3);
        assert_eq!(top3.len(), 3);
        assert_eq!(top3[0], ("variant_19".to_string(), 20));
        assert_eq!(top3[1], ("variant_18".to_string(), 19));
        assert_eq!(top3[2], ("variant_17".to_string(), 18));
    }

    #[test]
    fn test_next_char_distribution_saturating_add_no_overflow() {
        let fst = LexiconFst::build_from_pairs(&[
            ("aa1", u64::MAX - 5),
            ("aa2", u64::MAX - 5),
            ("ab1", 10),
        ])
        .unwrap();
        let dist = fst.next_char_distribution("a");
        assert_eq!(dist[0].0, 'a');
        assert!(dist[0].1.is_finite());
    }

    #[test]
    fn test_en_prefix_recall_at_3_base_stems_against_real_fst() {
        let path = std::path::Path::new(env!("CARGO_MANIFEST_DIR"))
            .join("../../app/src/main/assets/fst/en.fst");
        let bytes = std::fs::read(&path)
            .unwrap_or_else(|e| panic!("en.fst must exist at {}: {e}", path.display()));
        let fst = LexiconFst::from_bytes(bytes).expect("en.fst must parse");

        let cases: &[(&str, &str)] = &[
            ("tomo", "tomorrow"),
            ("diff", "different"),
            ("impo", "important"),
            ("sche", "schedule"),
            ("deve", "developer"),
            ("keyb", "keyboard"),
            ("scre", "screenshot"),
            ("clip", "clipboard"),
            ("down", "download"),
            ("pass", "password"),
            ("rest", "restaurant"),
            ("deli", "delivery"),
            ("cong", "congratulations"),
            ("defi", "definitely"),
            ("prob", "problem"),
            ("beau", "beautiful"),
            ("comf", "comfortable"),
            ("nece", "necessary"),
            ("avai", "available"),
            ("expe", "experience"),
        ];

        let mut hits_p4 = 0usize;
        let mut misses_p4 = Vec::new();
        let mut hits_p5 = 0usize;
        let mut misses_p5 = Vec::new();

        for &(p4, target) in cases {
            let top3_p4 = fst.suggest_prefix(p4, 3);
            if top3_p4.iter().any(|(w, _)| w == target) {
                hits_p4 += 1;
            } else {
                misses_p4.push(format!("{p4}->{target} got {top3_p4:?}"));
            }

            let p5 = &target[..5.min(target.len())];
            let top3_p5 = fst.suggest_prefix(p5, 3);
            if top3_p5.iter().any(|(w, _)| w == target) {
                hits_p5 += 1;
            } else {
                misses_p5.push(format!("{p5}->{target} got {top3_p5:?}"));
            }
        }

        assert!(
            hits_p4 >= 18,
            "EN 4-char prefix Recall@3 must be >= 18/20 (90%), got {hits_p4}/20; misses={misses_p4:?}"
        );
        assert!(
            hits_p5 >= 18,
            "EN 5-char prefix Recall@3 must be >= 18/20 (90%), got {hits_p5}/20; misses={misses_p5:?}"
        );

        // Verify base stems rank ahead of plural/inflected variants.
        let rest_top = fst.suggest_prefix("resta", 3);
        assert_eq!(rest_top[0].0, "restaurant", "base stem 'restaurant' must rank ahead of 'restaurants': {rest_top:?}");
        let sched_top = fst.suggest_prefix("sched", 3);
        assert_eq!(sched_top[0].0, "schedule", "base stem 'schedule' must rank ahead of 'scheduled'/'schedules': {sched_top:?}");
        let keyb_top = fst.suggest_prefix("keyb", 3);
        assert_eq!(keyb_top[0].0, "keyboard", "base stem 'keyboard' must rank ahead of 'keyboards': {keyb_top:?}");
    }

    #[test]
    fn test_prefix_ranking_demotes_inflections_and_preserves_vi_ko() {
        let en = LexiconFst::build_from_pairs(&[
            ("develop", 713_000),
            ("developed", 718_000),
            ("developing", 703_000),
            ("developer", 696_000),
            ("development", 779_000),
            ("tomorrow", 674_000),
            ("tomorrow's", 680_000),
        ])
        .unwrap();

        let deve = en.suggest_prefix("deve", 3);
        let deve_words: Vec<&str> = deve.iter().map(|(w, _)| w.as_str()).collect();
        assert_eq!(deve_words, vec!["development", "develop", "developer"]);

        let tomo = en.suggest_prefix("tomo", 2);
        assert_eq!(tomo[0].0, "tomorrow");

        // Verify real VI and KO FST exact/prefix lookups remain accurate.
        let assets = std::path::Path::new(env!("CARGO_MANIFEST_DIR"))
            .join("../../app/src/main/assets/fst");
        let vi_fst = LexiconFst::from_bytes(std::fs::read(assets.join("vi.fst")).unwrap()).unwrap();
        let vi_hits = vi_fst.suggest_prefix("tiếng", 3);
        assert!(
            vi_hits.iter().any(|(w, _)| w == "tiếng")
                && vi_hits
                    .first()
                    .is_some_and(|(w, _)| w.starts_with("tiếng")),
            "VI exact prefix 'tiếng' must include 'tiếng' in Top-3 and start with 'tiếng', got {vi_hits:?}"
        );

        let ko_fst = LexiconFst::from_bytes(std::fs::read(assets.join("ko.fst")).unwrap()).unwrap();
        let ko_hits = ko_fst.suggest_prefix("안녕", 3);
        assert!(
            ko_hits.iter().any(|(w, _)| w == "안녕" || w == "안녕하세요"),
            "KO prefix '안녕' must surface 안녕/안녕하세요 in Top-3, got {ko_hits:?}"
        );
    }

    #[test]
    fn test_suggest_vi_compounds_against_real_vi_ngrams_fst() {
        let assets = std::path::Path::new(env!("CARGO_MANIFEST_DIR"))
            .join("../../app/src/main/assets/fst");
        let vi_fst = LexiconFst::from_bytes(std::fs::read(assets.join("vi.fst")).unwrap()).unwrap();
        let vi_ngrams =
            LexiconFst::from_bytes(std::fs::read(assets.join("vi_ngrams.fst")).unwrap()).unwrap();

        // 1. Committed first syllable (`prev1` non-empty, `prefix` empty) -> 2nd-syllable continuations
        let cases: &[(&str, &[&str])] = &[
            ("bàn", &["phím", "ghế"]),
            ("thời", &["gian"]),
            ("điện", &["thoại"]),
            ("trà", &["sữa"]),
            ("cà", &["phê"]),
        ];
        for &(syl1, expected_any) in cases {
            let cont = vi_fst.suggest_vi_compounds("", syl1, &vi_ngrams, 3);
            assert!(
                !cont.is_empty(),
                "suggest_vi_compounds('', '{syl1}') must return continuations"
            );
            assert!(
                cont.iter()
                    .any(|(w, _)| expected_any.contains(&w.as_str())),
                "suggest_vi_compounds('', '{syl1}') expected one of {expected_any:?} in top-3, got {cont:?}"
            );

            // 2. Typing first syllable (`prev1` empty, `prefix` non-empty) -> full 2-syllable compounds
            let full = vi_fst.suggest_vi_compounds(syl1, "", &vi_ngrams, 3);
            assert!(
                full.iter().any(|(w, _)| {
                    expected_any
                        .iter()
                        .any(|exp| w == &format!("{syl1} {exp}"))
                }),
                "suggest_vi_compounds('{syl1}', '') expected '{syl1} <{expected_any:?}>' in top-3, got {full:?}"
            );
        }

        // 3. Committed first syllable + ASCII tone-insensitive second-syllable prefix
        let ban_ph = vi_fst.suggest_vi_compounds("ph", "bàn", &vi_ngrams, 3);
        assert!(
            ban_ph.iter().any(|(w, _)| w == "phím"),
            "suggest_vi_compounds('ph', 'bàn') must surface 'phím', got {ban_ph:?}"
        );
        let tra_sua = vi_fst.suggest_vi_compounds("sua", "trà", &vi_ngrams, 3);
        assert!(
            tra_sua.iter().any(|(w, _)| w == "sữa"),
            "suggest_vi_compounds('sua', 'trà') must surface 'sữa', got {tra_sua:?}"
        );
    }

    #[test]
    fn test_suggest_vi_compounds_boost_filter_backfill_and_edge_cases() {
        let vi_fst = LexiconFst::build_from_pairs(&[
            ("bàn phím", 600_000),
            ("bàn ghế", 550_000),
            ("bàn ăn", 400_000),
            ("bàn làm việc", 500_000), // 3-syllable: must be ignored for 2-syllable helper
        ])
        .unwrap();
        let vi_ngrams = LexiconFst::build_from_pairs(&[
            ("bàn\tvề", 520_000),   // incidental preposition bigram (not in vi_fst)
            ("bàn\tphím", 500_000), // lexicalized compound (confirmed in vi_fst -> boosted)
            ("bàn\tghế", 480_000),  // lexicalized compound (confirmed in vi_fst -> boosted)
        ])
        .unwrap();

        // Confirmed lexicalized compounds rank ahead of incidental bigram "về".
        let hits = vi_fst.suggest_vi_compounds("", "bàn", &vi_ngrams, 3);
        assert_eq!(hits.len(), 3);
        assert_eq!(hits[0].0, "phím");
        assert_eq!(hits[1].0, "ghế");

        // ASCII tone-insensitive filter on 2nd syllable.
        let ghe = vi_fst.suggest_vi_compounds("ghe", "bàn", &vi_ngrams, 3);
        assert_eq!(ghe.len(), 1);
        assert_eq!(ghe[0].0, "ghế");

        // Typing mode with space-separated partial 2nd syllable ("bàn ph" -> "bàn phím").
        let typed = vi_fst.suggest_vi_compounds("bàn ph", "", &vi_ngrams, 3);
        assert_eq!(typed.len(), 1);
        assert_eq!(typed[0].0, "bàn phím");

        // Backfill from `vi_fst` when `vi_ngram_fst` is empty (and 3-syllable entries excluded).
        let empty_ngrams = LexiconFst::empty();
        let backfill = vi_fst.suggest_vi_compounds("", "bàn", &empty_ngrams, 5);
        let words: Vec<&str> = backfill.iter().map(|(w, _)| w.as_str()).collect();
        assert_eq!(words, vec!["phím", "ghế", "ăn"]);

        // Edge cases: empty inputs and limit=0.
        assert!(vi_fst.suggest_vi_compounds("", "", &vi_ngrams, 3).is_empty());
        assert!(vi_fst.suggest_vi_compounds("", "bàn", &vi_ngrams, 0).is_empty());
    }
}
