//! On-device adaptive personal language model persisted atomically to
//! `state_dir/personal_bigrams.json` (v2 schema, backward-compatible with v1).
//!
//! Learns four complementary signals directly from user commits:
//! 1. **Personal Unigrams** `(lang, word) -> (count, last_seq)` — boosts words you actually use.
//! 2. **Sentence Starters** `(lang, word) -> (count, last_seq)` — predicts words at sentence start.
//! 3. **Personal Bigrams** `(lang, prev1, next) -> (count, last_seq)` — learns word pairs with recency.
//! 4. **Personal Trigrams** `(lang, prev2, prev1, next) -> (count, last_seq)` — learns 3-word phrases.

use serde::{Deserialize, Serialize};
use std::collections::{BTreeMap, BTreeSet};
use std::fs::{self, File};
use std::io::{Read, Write};
use std::path::Path;
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{Duration, Instant};

/// Canonical filename inside `state_dir` for persisted personal language model.
pub const PERSONAL_BIGRAMS_FILE: &str = "personal_bigrams.json";

const MAX_BIGRAM_ENTRIES: usize = 4096;
const MAX_TRIGRAM_ENTRIES: usize = 2048;
const MAX_UNIGRAM_ENTRIES: usize = 4096;
const MAX_STARTER_ENTRIES: usize = 512;
const MAX_BLOCKED_WORDS: usize = 1024;
const DECAY_INTERVAL: u64 = 5000;
const MAX_WORD_CHARS: usize = 48;
const MAX_PERSISTED_FILE_BYTES: u64 = 8 * 1024 * 1024;

static TMP_COUNTER: AtomicU64 = AtomicU64::new(0);

/// Atomically writes `bytes` to `path` via a sibling `.tmp.<pid>.<seq>` file, `sync_all`, and
/// `rename`, removing the temporary file if any step fails.
pub(crate) fn write_bytes_atomic(
    path: &Path,
    bytes: &[u8],
    fallback_name: &str,
) -> std::io::Result<()> {
    let parent = path.parent().unwrap_or_else(|| Path::new("."));
    if !parent.as_os_str().is_empty() {
        fs::create_dir_all(parent)?;
    }

    let seq = TMP_COUNTER.fetch_add(1, Ordering::Relaxed);
    let file_name = path
        .file_name()
        .and_then(|n| n.to_str())
        .unwrap_or(fallback_name);
    let tmp_dir = if parent.as_os_str().is_empty() {
        Path::new(".")
    } else {
        parent
    };
    let tmp_path = tmp_dir.join(format!(".{file_name}.tmp.{}.{seq}", std::process::id()));

    let write_res = (|| -> std::io::Result<()> {
        let mut file = File::create(&tmp_path)?;
        file.write_all(bytes)?;
        file.sync_all()?;
        Ok(())
    })();
    if let Err(e) = write_res {
        let _ = fs::remove_file(&tmp_path);
        return Err(e);
    }

    if let Err(e) = fs::rename(&tmp_path, path) {
        let _ = fs::remove_file(&tmp_path);
        return Err(e);
    }
    Ok(())
}

#[derive(Debug, Default, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
pub struct LearnedStat {
    pub count: u32,
    #[serde(default)]
    pub last_seq: u64,
}

impl LearnedStat {
    /// Recency-aware score: combines frequency with recent usage boost so newly-used phrases
    /// adapt quickly without letting a single one-off typo overwhelm established habits.
    #[inline]
    pub fn score(self, current_seq: u64) -> u64 {
        let age = current_seq.saturating_sub(self.last_seq);
        let recency_bonus = if age <= 20 {
            3
        } else if age <= 100 {
            2
        } else {
            1
        };
        (self.count as u64) * 10 + recency_bonus
    }
}

#[derive(Debug, Default, Serialize, Deserialize)]
struct PersistedModelV2 {
    #[serde(default)]
    version: u32,
    #[serde(default)]
    seq: u64,
    /// v1 compatibility field: `lang -> prev1 -> next -> count`
    #[serde(default)]
    bigrams: BTreeMap<String, BTreeMap<String, BTreeMap<String, u32>>>,
    /// v2 fields
    #[serde(default)]
    bigrams_v2: BTreeMap<String, BTreeMap<String, BTreeMap<String, LearnedStat>>>,
    #[serde(default)]
    trigrams: BTreeMap<String, BTreeMap<String, BTreeMap<String, LearnedStat>>>,
    #[serde(default)]
    unigrams: BTreeMap<String, BTreeMap<String, LearnedStat>>,
    #[serde(default)]
    starters: BTreeMap<String, BTreeMap<String, LearnedStat>>,
    #[serde(default)]
    blocked: BTreeMap<String, BTreeSet<String>>,
}

#[derive(Serialize)]
struct PersistedModelV2Ref<'a> {
    version: u32,
    seq: u64,
    bigrams: &'a BTreeMap<String, BTreeMap<String, BTreeMap<String, u32>>>,
    bigrams_v2: &'a BTreeMap<String, BTreeMap<String, BTreeMap<String, LearnedStat>>>,
    trigrams: &'a BTreeMap<String, BTreeMap<String, BTreeMap<String, LearnedStat>>>,
    unigrams: &'a BTreeMap<String, BTreeMap<String, LearnedStat>>,
    starters: &'a BTreeMap<String, BTreeMap<String, LearnedStat>>,
    blocked: &'a BTreeMap<String, BTreeSet<String>>,
}

/// On-device adaptive personal language model (unigrams, starters, bigrams, trigrams, blocklist).
#[derive(Debug, Default, Clone)]
pub struct PersonalNgramStore {
    seq: u64,
    bigrams: BTreeMap<String, BTreeMap<String, BTreeMap<String, LearnedStat>>>,
    trigrams: BTreeMap<String, BTreeMap<String, BTreeMap<String, LearnedStat>>>,
    unigrams: BTreeMap<String, BTreeMap<String, LearnedStat>>,
    starters: BTreeMap<String, BTreeMap<String, LearnedStat>>,
    blocked: BTreeMap<String, BTreeSet<String>>,
    bigram_count: usize,
    trigram_count: usize,
    unigram_count: usize,
    starter_count: usize,
    blocked_count: usize,
    dirty: bool,
    dirty_ops: u32,
    last_persist: Option<Instant>,
}

impl PersonalNgramStore {
    pub fn new() -> Self {
        Self::default()
    }

    /// Total number of distinct learned bigram entries (kept for backward compatibility).
    pub fn len(&self) -> usize {
        self.bigram_count
    }

    pub fn is_empty(&self) -> bool {
        self.bigram_count == 0 && self.unigram_count == 0
    }

    pub fn clear(&mut self) {
        self.seq = 0;
        self.bigrams.clear();
        self.trigrams.clear();
        self.unigrams.clear();
        self.starters.clear();
        self.blocked.clear();
        self.bigram_count = 0;
        self.trigram_count = 0;
        self.unigram_count = 0;
        self.starter_count = 0;
        self.blocked_count = 0;
    }

    /// Returns `(unigrams, starters, bigrams, trigrams, blocked)` counts for diagnostics & stress tests.
    pub fn memory_counts(&self) -> (usize, usize, usize, usize, usize) {
        (
            self.unigram_count,
            self.starter_count,
            self.bigram_count,
            self.trigram_count,
            self.blocked_count,
        )
    }

    #[inline]
    pub(crate) fn is_dirty(&self) -> bool {
        self.dirty
    }

    #[inline]
    pub(crate) fn mark_dirty(&mut self) {
        if !self.dirty && self.last_persist.is_none() {
            self.last_persist = Some(Instant::now());
        }
        self.dirty = true;
        self.dirty_ops = self.dirty_ops.saturating_add(1);
    }

    #[inline]
    pub(crate) fn should_debounce_flush(&self, max_ops: u32, min_interval: Duration) -> bool {
        self.dirty
            && (self.dirty_ops >= max_ops
                || self
                    .last_persist
                    .map(|t| t.elapsed() >= min_interval)
                    .unwrap_or(false))
    }

    #[inline]
    pub(crate) fn mark_persisted(&mut self) {
        self.dirty = false;
        self.dirty_ops = 0;
        self.last_persist = Some(Instant::now());
    }

    /// Permanently hides `word` from suggestions for `lang` and purges it from all learned tables.
    pub fn block_word(&mut self, lang: &str, word: &str) -> bool {
        let lang_norm = lang.trim().to_lowercase();
        let word_norm = word.trim().to_lowercase();
        if lang_norm.is_empty() || word_norm.is_empty() || word_norm.chars().count() > MAX_WORD_CHARS {
            return false;
        }

        // Purge from unigrams & starters
        if let Some(m) = self.unigrams.get_mut(&lang_norm) {
            if m.remove(&word_norm).is_some() {
                self.unigram_count = self.unigram_count.saturating_sub(1);
            }
        }
        if let Some(m) = self.starters.get_mut(&lang_norm) {
            if m.remove(&word_norm).is_some() {
                self.starter_count = self.starter_count.saturating_sub(1);
            }
        }
        // Purge from bigrams (as next or prev)
        if let Some(prev_map) = self.bigrams.get_mut(&lang_norm) {
            if let Some(removed) = prev_map.remove(&word_norm) {
                self.bigram_count = self.bigram_count.saturating_sub(removed.len());
            }
            for next_map in prev_map.values_mut() {
                if next_map.remove(&word_norm).is_some() {
                    self.bigram_count = self.bigram_count.saturating_sub(1);
                }
            }
            prev_map.retain(|_, v| !v.is_empty());
        }
        // Purge from trigrams (as prev2, prev1, or next)
        if let Some(tri_map) = self.trigrams.get_mut(&lang_norm) {
            let mut removed_tri = 0usize;
            tri_map.retain(|tri_key, next_map| {
                if let Some((p2, p1)) = tri_key.split_once(' ') {
                    if p2 == word_norm || p1 == word_norm {
                        removed_tri += next_map.len();
                        return false;
                    }
                }
                if next_map.remove(&word_norm).is_some() {
                    removed_tri += 1;
                }
                !next_map.is_empty()
            });
            self.trigram_count = self.trigram_count.saturating_sub(removed_tri);
        }

        let inserted = self
            .blocked
            .entry(lang_norm.clone())
            .or_default()
            .insert(word_norm.clone());
        if inserted {
            self.blocked_count += 1;
            while self.blocked_count > MAX_BLOCKED_WORDS {
                let victim = self.blocked.iter().find_map(|(l, s)| {
                    s.iter()
                        .find(|w| !(l == &lang_norm && w.as_str() == word_norm.as_str()))
                        .map(|w| (l.clone(), w.clone()))
                });
                let Some((drop_lang, drop_word)) = victim else {
                    break;
                };
                let mut now_empty = false;
                if let Some(s) = self.blocked.get_mut(&drop_lang) {
                    if s.remove(&drop_word) {
                        self.blocked_count = self.blocked_count.saturating_sub(1);
                    }
                    now_empty = s.is_empty();
                }
                if now_empty {
                    self.blocked.remove(&drop_lang);
                }
            }
        }
        true
    }

    /// Returns `true` if `word` was explicitly hidden/removed by the user for `lang`.
    #[inline]
    pub fn is_blocked(&self, lang: &str, word: &str) -> bool {
        if self.blocked.is_empty() {
            return false;
        }
        let lang_trim = lang.trim();
        let set = if let Some(s) = self.blocked.get(lang_trim) {
            s
        } else if lang_trim.is_ascii() && !lang_trim.bytes().any(|b| b.is_ascii_uppercase()) {
            return false;
        } else {
            let lang_norm = lang_trim.to_lowercase();
            match self.blocked.get(&lang_norm) {
                Some(s) => s,
                None => return false,
            }
        };
        let word_trim = word.trim();
        if word_trim.is_ascii() && !word_trim.bytes().any(|b| b.is_ascii_uppercase()) {
            set.contains(word_trim)
        } else {
            set.contains(&word_trim.to_lowercase())
        }
    }

    /// Lists all blocked/hidden suggestion words for `lang` in deterministic sorted order.
    pub fn list_blocked(&self, lang: &str) -> Vec<String> {
        let lang_norm = lang.trim().to_lowercase();
        if lang_norm.is_empty() {
            return Vec::new();
        }
        self.blocked
            .get(&lang_norm)
            .map(|s| s.iter().cloned().collect())
            .unwrap_or_default()
    }

    /// Removes `word` from the blocklist for `lang` so it can be suggested and learned again.
    /// Returns `true` if the word was present and removed, `false` otherwise.
    pub fn unblock_word(&mut self, lang: &str, word: &str) -> bool {
        let lang_norm = lang.trim().to_lowercase();
        let word_norm = word.trim().to_lowercase();
        if lang_norm.is_empty() || word_norm.is_empty() {
            return false;
        }
        let mut removed = false;
        let mut now_empty = false;
        if let Some(set) = self.blocked.get_mut(&lang_norm) {
            if set.remove(&word_norm) {
                self.blocked_count = self.blocked_count.saturating_sub(1);
                removed = true;
                now_empty = set.is_empty();
            }
        }
        if now_empty {
            self.blocked.remove(&lang_norm);
        }
        removed
    }

    /// Periodic aging decay so stale habits fade smoothly while active vocabulary stays sharp
    /// and memory stays strictly bounded over 100k+ typed words.
    fn apply_aging_decay(&mut self) {
        let cutoff = self.seq.saturating_sub(2000);
        let decay_flat = |map: &mut BTreeMap<String, BTreeMap<String, LearnedStat>>, count: &mut usize| {
            for words in map.values_mut() {
                words.retain(|_, st| {
                    if st.last_seq < cutoff {
                        st.count /= 2;
                        st.count > 0
                    } else {
                        true
                    }
                });
            }
            map.retain(|_, v| !v.is_empty());
            *count = map.values().map(|m| m.len()).sum();
        };
        let decay_nested = |map: &mut BTreeMap<String, BTreeMap<String, BTreeMap<String, LearnedStat>>>, count: &mut usize| {
            for prev_map in map.values_mut() {
                for next_map in prev_map.values_mut() {
                    next_map.retain(|_, st| {
                        if st.last_seq < cutoff {
                            st.count /= 2;
                            st.count > 0
                        } else {
                            true
                        }
                    });
                }
                prev_map.retain(|_, v| !v.is_empty());
            }
            map.retain(|_, v| !v.is_empty());
            *count = map.values().flat_map(|m| m.values()).map(|m| m.len()).sum();
        };
        decay_flat(&mut self.unigrams, &mut self.unigram_count);
        decay_flat(&mut self.starters, &mut self.starter_count);
        decay_nested(&mut self.bigrams, &mut self.bigram_count);
        decay_nested(&mut self.trigrams, &mut self.trigram_count);
    }

    /// Records a committed transition `(prev_word, next_word)` for `lang`.
    /// Also learns `next_word` as a personal unigram (and sentence starter when `prev_word` is empty).
    pub fn record(&mut self, lang: &str, prev_word: &str, next_word: &str) -> bool {
        self.record_with_context(lang, "", prev_word, next_word)
    }

    /// Full context recorder: learns unigram, sentence starter (if `prev1` empty), bigram, and trigram.
    pub fn record_with_context(
        &mut self,
        lang: &str,
        prev2: &str,
        prev1: &str,
        word: &str,
    ) -> bool {
        let lang_norm = lang.trim().to_lowercase();
        let word_norm = word.trim().to_lowercase();
        if lang_norm.is_empty()
            || word_norm.is_empty()
            || word_norm.chars().count() > MAX_WORD_CHARS
        {
            return false;
        }
        // Ignore pure punctuation/digits or explicitly blocked words.
        if !word_norm.chars().any(|c| c.is_alphabetic()) || self.is_blocked(&lang_norm, &word_norm) {
            return false;
        }

        self.seq = self.seq.saturating_add(1);
        if self.seq % DECAY_INTERVAL == 0 {
            self.apply_aging_decay();
        }
        let now = self.seq;

        // 1. Always learn personal unigram.
        {
            let lang_uni = self.unigrams.entry(lang_norm.clone()).or_default();
            let is_new = !lang_uni.contains_key(&word_norm);
            let stat = lang_uni.entry(word_norm.clone()).or_default();
            stat.count = stat.count.saturating_add(1);
            stat.last_seq = now;
            if is_new {
                self.unigram_count += 1;
                if self.unigram_count > MAX_UNIGRAM_ENTRIES {
                    self.evict_lowest_flat();
                }
            }
        }

        let prev1_norm = prev1.trim().to_lowercase();
        let prev2_norm = prev2.trim().to_lowercase();

        // 2. If no previous word, learn as a personal sentence starter.
        if prev1_norm.is_empty() {
            let lang_st = self.starters.entry(lang_norm).or_default();
            let is_new = !lang_st.contains_key(&word_norm);
            let stat = lang_st.entry(word_norm).or_default();
            stat.count = stat.count.saturating_add(1);
            stat.last_seq = now;
            if is_new {
                self.starter_count += 1;
                if self.starter_count > MAX_STARTER_ENTRIES {
                    Self::evict_lowest_map(&mut self.starters, &mut self.starter_count);
                }
            }
            return true;
        }

        if prev1_norm.chars().count() > MAX_WORD_CHARS {
            return true;
        }

        // 3. Learn personal bigram `(prev1 -> word)`.
        {
            let next_map = self
                .bigrams
                .entry(lang_norm.clone())
                .or_default()
                .entry(prev1_norm.clone())
                .or_default();
            let is_new = !next_map.contains_key(&word_norm);
            let stat = next_map.entry(word_norm.clone()).or_default();
            stat.count = stat.count.saturating_add(1);
            stat.last_seq = now;
            if is_new {
                self.bigram_count += 1;
                if self.bigram_count > MAX_BIGRAM_ENTRIES {
                    Self::evict_lowest_nested(&mut self.bigrams, &mut self.bigram_count);
                }
            }
        }

        // 4. Learn personal trigram `(prev2 prev1 -> word)`.
        if !prev2_norm.is_empty() && prev2_norm.chars().count() <= MAX_WORD_CHARS {
            let tri_key = format!("{prev2_norm} {prev1_norm}");
            let next_map = self
                .trigrams
                .entry(lang_norm)
                .or_default()
                .entry(tri_key)
                .or_default();
            let is_new = !next_map.contains_key(&word_norm);
            let stat = next_map.entry(word_norm).or_default();
            stat.count = stat.count.saturating_add(1);
            stat.last_seq = now;
            if is_new {
                self.trigram_count += 1;
                if self.trigram_count > MAX_TRIGRAM_ENTRIES {
                    Self::evict_lowest_nested(&mut self.trigrams, &mut self.trigram_count);
                }
            }
        }

        true
    }

    /// Predicts up to `limit` next words for `(lang, prev1)` sorted by descending recency-weighted score.
    pub fn predict(&self, lang: &str, prev_word: &str, limit: usize) -> Vec<(String, u32)> {
        self.predict_with_context(lang, "", prev_word, limit)
    }

    /// Predicts up to `limit` next words using personal trigrams -> personal bigrams -> sentence starters.
    pub fn predict_with_context(
        &self,
        lang: &str,
        prev2: &str,
        prev1: &str,
        limit: usize,
    ) -> Vec<(String, u32)> {
        if limit == 0 {
            return Vec::new();
        }
        let lang_norm = lang.trim().to_lowercase();
        if lang_norm.is_empty() {
            return Vec::new();
        }
        let prev1_norm = prev1.trim().to_lowercase();
        let prev2_norm = prev2.trim().to_lowercase();

        // Start of sentence: use learned sentence starters.
        if prev1_norm.is_empty() {
            let Some(st_map) = self.starters.get(&lang_norm) else {
                return Vec::new();
            };
            let mut ranked: Vec<(String, u64, u32)> = st_map
                .iter()
                .map(|(w, &st)| (w.clone(), st.score(self.seq), st.count))
                .collect();
            ranked.sort_unstable_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0)));
            return ranked
                .into_iter()
                .take(limit)
                .map(|(w, _, c)| (w, c))
                .collect();
        }

        let mut merged: Vec<(String, u64, u32)> = Vec::new();

        // 1. Personal trigram matches (strongest weight: 2x boost).
        if !prev2_norm.is_empty() {
            let tri_key = format!("{prev2_norm} {prev1_norm}");
            if let Some(next_map) = self
                .trigrams
                .get(&lang_norm)
                .and_then(|m| m.get(&tri_key))
            {
                for (w, &st) in next_map {
                    merged.push((w.clone(), st.score(self.seq) * 2 + 50, st.count));
                }
            }
        }

        // 2. Personal bigram matches.
        if let Some(next_map) = self
            .bigrams
            .get(&lang_norm)
            .and_then(|m| m.get(&prev1_norm))
        {
            for (w, &st) in next_map {
                let sc = st.score(self.seq);
                if let Some(existing) = merged.iter_mut().find(|(ew, _, _)| ew == w) {
                    existing.1 += sc;
                    existing.2 = existing.2.max(st.count);
                } else {
                    merged.push((w.clone(), sc, st.count));
                }
            }
        }

        merged.sort_unstable_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0)));
        merged
            .into_iter()
            .take(limit)
            .map(|(w, _, c)| (w, c))
            .collect()
    }

    /// Returns personal unigram words matching `matcher(word) -> bool`, sorted by recency-weighted score.
    pub fn suggest_unigrams<F>(&self, lang: &str, limit: usize, mut matcher: F) -> Vec<(String, u32)>
    where
        F: FnMut(&str) -> bool,
    {
        if limit == 0 {
            return Vec::new();
        }
        let lang_norm = lang.trim().to_lowercase();
        let Some(uni_map) = self.unigrams.get(&lang_norm) else {
            return Vec::new();
        };
        let mut ranked: Vec<(String, u64, u32)> = uni_map
            .iter()
            .filter(|(w, _)| matcher(w.as_str()))
            .map(|(w, &st)| (w.clone(), st.score(self.seq), st.count))
            .collect();
        ranked.sort_unstable_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0)));
        ranked
            .into_iter()
            .take(limit)
            .map(|(w, _, c)| (w, c))
            .collect()
    }

    /// Returns learned unigram count for `(lang, word)`.
    pub fn unigram_count(&self, lang: &str, word: &str) -> u32 {
        let lang_norm = lang.trim().to_lowercase();
        let word_norm = word.trim().to_lowercase();
        self.unigrams
            .get(&lang_norm)
            .and_then(|m| m.get(&word_norm))
            .map(|s| s.count)
            .unwrap_or(0)
    }

    pub(crate) fn serialize_json(&self) -> std::io::Result<String> {
        let empty_v1 = BTreeMap::new();
        let persisted = PersistedModelV2Ref {
            version: 2,
            seq: self.seq,
            bigrams: &empty_v1,
            bigrams_v2: &self.bigrams,
            trigrams: &self.trigrams,
            unigrams: &self.unigrams,
            starters: &self.starters,
            blocked: &self.blocked,
        };
        serde_json::to_string(&persisted)
            .map_err(|e| std::io::Error::new(std::io::ErrorKind::InvalidData, e))
    }

    /// Persists learned model atomically to `path` (write temp file in same directory + rename).
    pub fn save_atomic(&self, path: &Path) -> std::io::Result<()> {
        let json = self.serialize_json()?;
        write_bytes_atomic(path, json.as_bytes(), PERSONAL_BIGRAMS_FILE)
    }

    fn load_flat_capped(
        src: BTreeMap<String, BTreeMap<String, LearnedStat>>,
        cap: usize,
    ) -> (BTreeMap<String, BTreeMap<String, LearnedStat>>, usize) {
        let mut out = BTreeMap::new();
        let mut count = 0usize;
        for (lang, words) in src {
            if count >= cap {
                break;
            }
            if words.is_empty() {
                continue;
            }
            let rem = cap - count;
            let inner = if words.len() <= rem {
                words
            } else {
                words.into_iter().take(rem).collect()
            };
            count += inner.len();
            out.insert(lang, inner);
        }
        (out, count)
    }

    fn load_nested_capped(
        src: BTreeMap<String, BTreeMap<String, BTreeMap<String, LearnedStat>>>,
        cap: usize,
    ) -> (
        BTreeMap<String, BTreeMap<String, BTreeMap<String, LearnedStat>>>,
        usize,
    ) {
        let mut out = BTreeMap::new();
        let mut count = 0usize;
        for (lang, prev_map) in src {
            if count >= cap {
                break;
            }
            let mut out_prev = BTreeMap::new();
            for (prev, next_map) in prev_map {
                if count >= cap {
                    break;
                }
                if next_map.is_empty() {
                    continue;
                }
                let rem = cap - count;
                let inner = if next_map.len() <= rem {
                    next_map
                } else {
                    next_map.into_iter().take(rem).collect()
                };
                count += inner.len();
                out_prev.insert(prev, inner);
            }
            if !out_prev.is_empty() {
                out.insert(lang, out_prev);
            }
        }
        (out, count)
    }

    fn load_blocked_capped(
        src: BTreeMap<String, BTreeSet<String>>,
        cap: usize,
    ) -> (BTreeMap<String, BTreeSet<String>>, usize) {
        let mut out = BTreeMap::new();
        let mut count = 0usize;
        for (lang, words) in src {
            if count >= cap {
                break;
            }
            if words.is_empty() {
                continue;
            }
            let rem = cap - count;
            let inner = if words.len() <= rem {
                words
            } else {
                words.into_iter().take(rem).collect()
            };
            count += inner.len();
            out.insert(lang, inner);
        }
        (out, count)
    }

    /// Loads previously persisted personal model from `path` (supports both v1 and v2 JSON).
    pub fn load_from_file(&mut self, path: &Path) -> std::io::Result<()> {
        let file = match File::open(path) {
            Ok(f) => f,
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => return Ok(()),
            Err(e) => return Err(e),
        };
        if file.metadata()?.len() > MAX_PERSISTED_FILE_BYTES {
            return Err(std::io::Error::new(
                std::io::ErrorKind::InvalidData,
                "personal ngram file exceeds 8 MB cap",
            ));
        }
        let mut data = String::new();
        file.take(MAX_PERSISTED_FILE_BYTES + 1)
            .read_to_string(&mut data)?;
        if data.len() as u64 > MAX_PERSISTED_FILE_BYTES {
            return Err(std::io::Error::new(
                std::io::ErrorKind::InvalidData,
                "personal ngram file exceeds 8 MB cap",
            ));
        }
        let persisted: PersistedModelV2 = serde_json::from_str(&data)
            .map_err(|e| std::io::Error::new(std::io::ErrorKind::InvalidData, e))?;

        self.clear();
        self.seq = persisted.seq;

        if persisted.version >= 2 || !persisted.bigrams_v2.is_empty() {
            let (bigrams, b_cnt) = Self::load_nested_capped(persisted.bigrams_v2, MAX_BIGRAM_ENTRIES);
            let (trigrams, t_cnt) = Self::load_nested_capped(persisted.trigrams, MAX_TRIGRAM_ENTRIES);
            let (unigrams, u_cnt) = Self::load_flat_capped(persisted.unigrams, MAX_UNIGRAM_ENTRIES);
            let (starters, s_cnt) = Self::load_flat_capped(persisted.starters, MAX_STARTER_ENTRIES);
            let (blocked, blk_cnt) = Self::load_blocked_capped(persisted.blocked, MAX_BLOCKED_WORDS);
            self.bigrams = bigrams;
            self.trigrams = trigrams;
            self.unigrams = unigrams;
            self.starters = starters;
            self.blocked = blocked;
            self.bigram_count = b_cnt;
            self.trigram_count = t_cnt;
            self.unigram_count = u_cnt;
            self.starter_count = s_cnt;
            self.blocked_count = blk_cnt;
        } else {
            // Migrate v1 bigrams cleanly while enforcing MAX_BIGRAM_ENTRIES.
            let mut b_cnt = 0usize;
            for (lang, prev_map) in persisted.bigrams {
                if b_cnt >= MAX_BIGRAM_ENTRIES {
                    break;
                }
                let mut out_prev = BTreeMap::new();
                for (prev, next_map) in prev_map {
                    if b_cnt >= MAX_BIGRAM_ENTRIES {
                        break;
                    }
                    let mut out_next = BTreeMap::new();
                    for (next, cnt) in next_map {
                        if b_cnt >= MAX_BIGRAM_ENTRIES {
                            break;
                        }
                        out_next.insert(next, LearnedStat { count: cnt, last_seq: 0 });
                        b_cnt += 1;
                    }
                    if !out_next.is_empty() {
                        out_prev.insert(prev, out_next);
                    }
                }
                if !out_prev.is_empty() {
                    self.bigrams.insert(lang, out_prev);
                }
            }
            self.bigram_count = b_cnt;
        }
        Ok(())
    }

    fn evict_lowest_flat(&mut self) {
        Self::evict_lowest_map(&mut self.unigrams, &mut self.unigram_count);
    }

    fn evict_lowest_map(
        map: &mut BTreeMap<String, BTreeMap<String, LearnedStat>>,
        total: &mut usize,
    ) {
        let mut victim: Option<(String, String, u32, u64)> = None;
        'outer: for (lang, words) in map.iter() {
            for (w, &st) in words {
                let replace = match &victim {
                    None => true,
                    Some((_, _, mc, ms)) => st.count < *mc || (st.count == *mc && st.last_seq < *ms),
                };
                if replace {
                    victim = Some((lang.clone(), w.clone(), st.count, st.last_seq));
                    if st.count <= 1 && st.last_seq == 0 {
                        break 'outer;
                    }
                }
            }
        }
        if let Some((lang, w, _, _)) = victim {
            if let Some(words) = map.get_mut(&lang) {
                if words.remove(&w).is_some() {
                    *total = total.saturating_sub(1);
                }
                if words.is_empty() {
                    map.remove(&lang);
                }
            }
        }
    }

    fn evict_lowest_nested(
        map: &mut BTreeMap<String, BTreeMap<String, BTreeMap<String, LearnedStat>>>,
        total: &mut usize,
    ) {
        let mut victim: Option<(String, String, String, u32, u64)> = None;
        'outer: for (lang, prev_map) in map.iter() {
            for (prev, next_map) in prev_map {
                for (next, &st) in next_map {
                    let replace = match &victim {
                        None => true,
                        Some((_, _, _, mc, ms)) => {
                            st.count < *mc || (st.count == *mc && st.last_seq < *ms)
                        }
                    };
                    if replace {
                        victim = Some((lang.clone(), prev.clone(), next.clone(), st.count, st.last_seq));
                        if st.count <= 1 && st.last_seq == 0 {
                            break 'outer;
                        }
                    }
                }
            }
        }
        if let Some((lang, prev, next, _, _)) = victim {
            if let Some(prev_map) = map.get_mut(&lang) {
                if let Some(next_map) = prev_map.get_mut(&prev) {
                    if next_map.remove(&next).is_some() {
                        *total = total.saturating_sub(1);
                    }
                    if next_map.is_empty() {
                        prev_map.remove(&prev);
                    }
                }
                if prev_map.is_empty() {
                    map.remove(&lang);
                }
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_record_and_predict_orders_by_frequency_and_recency() {
        let mut store = PersonalNgramStore::new();
        assert!(store.record("vi", "xin", "phép"));
        assert!(store.record("vi", "xin", "chào"));
        assert!(store.record("vi", "xin", "chào"));
        assert!(store.record("vi", "xin", "chào"));
        assert!(store.record("vi", "xin", "lỗi"));
        assert!(store.record("vi", "xin", "lỗi"));

        let top = store.predict("vi", "xin", 3);
        let words: Vec<&str> = top.iter().map(|(w, _)| w.as_str()).collect();
        assert_eq!(words, vec!["chào", "lỗi", "phép"]);
        assert_eq!(top[0].1, 3);
        assert_eq!(store.len(), 3);
    }

    #[test]
    fn test_learns_sentence_starters_unigrams_and_trigrams() {
        let mut store = PersonalNgramStore::new();
        // Sentence starters
        assert!(store.record_with_context("vi", "", "", "Chào"));
        assert!(store.record_with_context("vi", "", "", "Chào"));
        assert!(store.record_with_context("vi", "", "", "Mình"));
        let starters = store.predict_with_context("vi", "", "", 2);
        assert_eq!(starters[0].0, "chào");
        assert_eq!(starters[1].0, "mình");

        // Personal unigram frequency
        assert_eq!(store.unigram_count("vi", "chào"), 2);

        // Personal trigram beats generic bigram
        assert!(store.record_with_context("vi", "hôm", "nay", "mưa"));
        assert!(store.record_with_context("vi", "hôm", "nay", "mưa"));
        assert!(store.record_with_context("vi", "ngày", "nay", "khác"));
        let tri = store.predict_with_context("vi", "hôm", "nay", 2);
        assert_eq!(tri[0].0, "mưa");
    }

    #[test]
    fn test_save_and_reload_atomic_round_trip() {
        let dir = std::env::temp_dir().join(format!(
            "jboard_personal_ngram_test_{}",
            std::process::id()
        ));
        let path = dir.join(PERSONAL_BIGRAMS_FILE);
        let _ = fs::remove_dir_all(&dir);

        let mut writer = PersonalNgramStore::new();
        writer.record_with_context("vi", "", "", "xin");
        writer.record_with_context("vi", "", "xin", "chào");
        writer.record_with_context("vi", "xin", "chào", "bạn");
        writer.record_with_context("ko", "", "안녕", "하세요");
        writer.save_atomic(&path).expect("save_atomic must succeed");

        let mut reader = PersonalNgramStore::new();
        reader.load_from_file(&path).expect("load_from_file must succeed");
        assert_eq!(reader.len(), 3);
        assert_eq!(reader.predict("vi", "xin", 1)[0].0, "chào");
        assert_eq!(reader.predict_with_context("vi", "xin", "chào", 1)[0].0, "bạn");
        assert_eq!(reader.predict_with_context("vi", "", "", 1)[0].0, "xin");
        assert_eq!(reader.predict("ko", "안녕", 1)[0].0, "하세요");

        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn test_block_list_and_unblock_word_lifecycle_and_persistence() {
        let dir = std::env::temp_dir().join(format!(
            "jboard_personal_block_test_{}",
            std::process::id()
        ));
        let path = dir.join(PERSONAL_BIGRAMS_FILE);
        let _ = fs::remove_dir_all(&dir);

        let mut store = PersonalNgramStore::new();
        assert!(store.list_blocked("vi").is_empty());
        assert!(!store.unblock_word("vi", "không"));

        assert!(store.record("vi", "tôi", "spam"));
        assert!(store.block_word("vi", "  Spam "));
        assert!(store.block_word("vi", "abc"));
        assert!(store.block_word("en", "Teh"));

        // Deterministic sorted order per language.
        assert_eq!(store.list_blocked("VI"), vec!["abc", "spam"]);
        assert_eq!(store.list_blocked("en"), vec!["teh"]);
        assert!(store.list_blocked("ko").is_empty());
        assert_eq!(store.memory_counts().4, 3);

        // Blocked word cannot be recorded until unblocked.
        assert!(!store.record("vi", "tôi", "spam"));

        // Unblock works case-insensitively and updates counts.
        assert!(store.unblock_word("vi", "SPAM"));
        assert!(!store.unblock_word("vi", "spam"));
        assert!(!store.is_blocked("vi", "spam"));
        assert_eq!(store.list_blocked("vi"), vec!["abc"]);
        assert_eq!(store.memory_counts().4, 2);

        // Once unblocked, word can be learned again.
        assert!(store.record("vi", "tôi", "spam"));
        assert_eq!(store.unigram_count("vi", "spam"), 1);

        // Persist and reload preserves remaining blocked words.
        store.save_atomic(&path).expect("save_atomic must succeed");
        let mut reloaded = PersonalNgramStore::new();
        reloaded.load_from_file(&path).expect("load_from_file must succeed");
        assert_eq!(reloaded.list_blocked("vi"), vec!["abc"]);
        assert_eq!(reloaded.list_blocked("en"), vec!["teh"]);
        assert_eq!(reloaded.memory_counts().4, 2);

        // Unblocking last word in a language cleans up cleanly.
        assert!(reloaded.unblock_word("en", "teh"));
        assert!(reloaded.list_blocked("en").is_empty());
        assert_eq!(reloaded.memory_counts().4, 1);

        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn test_block_word_purges_trigram_prev1_prev2_and_eviction_keeps_new_word() {
        let mut store = PersonalNgramStore::new();
        assert!(store.record_with_context("en", "bad", "x", "y"));
        assert!(store.record_with_context("en", "x", "bad", "z"));
        assert!(store.record_with_context("en", "x", "y", "bad"));
        assert!(store.record_with_context("en", "good", "x", "y"));
        assert_eq!(store.memory_counts().3, 4);

        assert!(store.block_word("en", "bad"));
        assert_eq!(store.memory_counts().3, 1);
        let en_tri = store.trigrams.get("en").expect("good trigram should remain");
        assert!(!en_tri.contains_key("bad x"), "trigram with blocked prev2 must be purged");
        assert!(!en_tri.contains_key("x bad"), "trigram with blocked prev1 must be purged");
        assert!(!en_tri.contains_key("x y"), "trigram with blocked next must be purged");
        assert_eq!(en_tri.get("good x").and_then(|m| m.get("y")).map(|s| s.count), Some(1));
        assert!(store.predict_with_context("en", "x", "bad", 5).is_empty());
        assert_eq!(store.predict_with_context("en", "good", "x", 5)[0].0, "y");

        // Never immediately evict the word just inserted when over MAX_BLOCKED_WORDS.
        let mut capped = PersonalNgramStore::new();
        for i in 0..MAX_BLOCKED_WORDS {
            assert!(capped.block_word("en", &format!("m{i:04}")));
        }
        assert_eq!(capped.memory_counts().4, MAX_BLOCKED_WORDS);
        assert!(capped.block_word("en", "aaa_just_inserted"));
        assert_eq!(capped.memory_counts().4, MAX_BLOCKED_WORDS);
        assert!(capped.is_blocked("en", "aaa_just_inserted"));

        // Evicting the sole word of a language removes its empty language set.
        let mut empty_lang = PersonalNgramStore::new();
        assert!(empty_lang.block_word("aa", "only"));
        for i in 0..(MAX_BLOCKED_WORDS - 1) {
            assert!(empty_lang.block_word("en", &format!("w{i:04}")));
        }
        assert!(empty_lang.block_word("en", "extra"));
        assert_eq!(empty_lang.memory_counts().4, MAX_BLOCKED_WORDS);
        assert!(!empty_lang.blocked.contains_key("aa"));
        assert!(empty_lang.is_blocked("en", "extra"));
    }

    #[test]
    fn test_is_blocked_missing_lang_and_case_insensitive() {
        let mut store = PersonalNgramStore::new();
        assert!(!store.is_blocked("en", "anything"));
        assert!(store.block_word("en", "secret"));
        assert!(!store.is_blocked("vi", "secret"));
        assert!(!store.is_blocked("VI", "secret"));
        assert!(store.is_blocked("en", "secret"));
        assert!(store.is_blocked("EN", "SECRET"));
    }

    #[test]
    fn test_load_from_file_enforces_size_and_entry_caps() {
        let dir = std::env::temp_dir().join(format!(
            "jboard_personal_caps_test_{}",
            std::process::id()
        ));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();

        // 1. Oversized file (> 8 MB) is rejected without clobbering existing store state.
        let big_path = dir.join("too_big.json");
        let big_file = File::create(&big_path).unwrap();
        big_file.set_len(MAX_PERSISTED_FILE_BYTES + 1).unwrap();
        drop(big_file);

        let mut store = PersonalNgramStore::new();
        store.record("en", "keep", "me");
        assert!(store.load_from_file(&big_path).is_err());
        assert_eq!(store.predict("en", "keep", 1)[0].0, "me");

        // 2. Entry counts exceeding MAX_* are capped on load.
        let mut over = PersonalNgramStore::new();
        let stat = LearnedStat {
            count: 2,
            last_seq: 1,
        };
        for i in 0..(MAX_UNIGRAM_ENTRIES + 25) {
            over.unigrams
                .entry("en".to_owned())
                .or_default()
                .insert(format!("u{i:05}"), stat);
        }
        for i in 0..(MAX_STARTER_ENTRIES + 25) {
            over.starters
                .entry("en".to_owned())
                .or_default()
                .insert(format!("s{i:05}"), stat);
        }
        for i in 0..(MAX_BIGRAM_ENTRIES + 25) {
            over.bigrams
                .entry("en".to_owned())
                .or_default()
                .entry("p".to_owned())
                .or_default()
                .insert(format!("b{i:05}"), stat);
        }
        for i in 0..(MAX_TRIGRAM_ENTRIES + 25) {
            over.trigrams
                .entry("en".to_owned())
                .or_default()
                .entry("p1 p2".to_owned())
                .or_default()
                .insert(format!("t{i:05}"), stat);
        }
        for i in 0..(MAX_BLOCKED_WORDS + 25) {
            over.blocked
                .entry("en".to_owned())
                .or_default()
                .insert(format!("k{i:05}"));
        }
        let over_path = dir.join("over_cap.json");
        over.save_atomic(&over_path).unwrap();

        let mut loaded = PersonalNgramStore::new();
        loaded.load_from_file(&over_path).unwrap();
        let (u, s, b, t, blk) = loaded.memory_counts();
        assert_eq!(u, MAX_UNIGRAM_ENTRIES);
        assert_eq!(s, MAX_STARTER_ENTRIES);
        assert_eq!(b, MAX_BIGRAM_ENTRIES);
        assert_eq!(t, MAX_TRIGRAM_ENTRIES);
        assert_eq!(blk, MAX_BLOCKED_WORDS);

        // 3. save_atomic cleans up temp file when rename fails (target is a directory).
        let target_dir = dir.join("as_dir");
        fs::create_dir_all(&target_dir).unwrap();
        assert!(loaded.save_atomic(&target_dir).is_err());
        let leftovers: Vec<_> = fs::read_dir(&dir)
            .unwrap()
            .filter_map(|e| e.ok())
            .filter(|e| e.file_name().to_string_lossy().contains(".tmp."))
            .collect();
        assert!(leftovers.is_empty(), "leftover tmp files: {leftovers:?}");

        let _ = fs::remove_dir_all(&dir);
    }
}
