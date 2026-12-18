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
use std::io::Write;
use std::path::Path;
use std::sync::atomic::{AtomicU64, Ordering};

/// Canonical filename inside `state_dir` for persisted personal language model.
pub const PERSONAL_BIGRAMS_FILE: &str = "personal_bigrams.json";

const MAX_BIGRAM_ENTRIES: usize = 4096;
const MAX_TRIGRAM_ENTRIES: usize = 2048;
const MAX_UNIGRAM_ENTRIES: usize = 4096;
const MAX_STARTER_ENTRIES: usize = 512;
const MAX_BLOCKED_WORDS: usize = 1024;
const DECAY_INTERVAL: u64 = 5000;
const MAX_WORD_CHARS: usize = 48;

static TMP_COUNTER: AtomicU64 = AtomicU64::new(0);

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
        // Purge from trigrams (as next)
        if let Some(tri_map) = self.trigrams.get_mut(&lang_norm) {
            for next_map in tri_map.values_mut() {
                if next_map.remove(&word_norm).is_some() {
                    self.trigram_count = self.trigram_count.saturating_sub(1);
                }
            }
            tri_map.retain(|_, v| !v.is_empty());
        }

        let set = self.blocked.entry(lang_norm).or_default();
        if set.insert(word_norm) {
            self.blocked_count += 1;
            if self.blocked_count > MAX_BLOCKED_WORDS {
                if let Some((drop_lang, drop_word)) = self
                    .blocked
                    .iter()
                    .find_map(|(l, s)| s.iter().next().map(|w| (l.clone(), w.clone())))
                {
                    if let Some(s) = self.blocked.get_mut(&drop_lang) {
                        if s.remove(&drop_word) {
                            self.blocked_count = self.blocked_count.saturating_sub(1);
                        }
                    }
                }
            }
        }
        true
    }

    /// Returns `true` if `word` was explicitly hidden/removed by the user for `lang`.
    #[inline]
    pub fn is_blocked(&self, lang: &str, word: &str) -> bool {
        let lang_norm = lang.trim().to_lowercase();
        let word_norm = word.trim().to_lowercase();
        self.blocked
            .get(&lang_norm)
            .map(|s| s.contains(&word_norm))
            .unwrap_or(false)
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
                    self.evict_lowest_flat(&mut self.unigrams.clone());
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

    /// Persists learned model atomically to `path` (write temp file in same directory + rename).
    pub fn save_atomic(&self, path: &Path) -> std::io::Result<()> {
        let persisted = PersistedModelV2 {
            version: 2,
            seq: self.seq,
            bigrams: BTreeMap::new(),
            bigrams_v2: self.bigrams.clone(),
            trigrams: self.trigrams.clone(),
            unigrams: self.unigrams.clone(),
            starters: self.starters.clone(),
            blocked: self.blocked.clone(),
        };
        let json = serde_json::to_string(&persisted)
            .map_err(|e| std::io::Error::new(std::io::ErrorKind::InvalidData, e))?;

        let parent = path.parent().unwrap_or_else(|| Path::new("."));
        if !parent.as_os_str().is_empty() {
            fs::create_dir_all(parent)?;
        }

        let seq = TMP_COUNTER.fetch_add(1, Ordering::Relaxed);
        let file_name = path
            .file_name()
            .and_then(|n| n.to_str())
            .unwrap_or(PERSONAL_BIGRAMS_FILE);
        let tmp_path = parent.join(format!(".{file_name}.tmp.{}.{seq}", std::process::id()));

        {
            let mut file = File::create(&tmp_path)?;
            file.write_all(json.as_bytes())?;
            file.sync_all()?;
        }

        fs::rename(&tmp_path, path)
    }

    /// Loads previously persisted personal model from `path` (supports both v1 and v2 JSON).
    pub fn load_from_file(&mut self, path: &Path) -> std::io::Result<()> {
        if !path.exists() {
            return Ok(());
        }
        let data = fs::read_to_string(path)?;
        let persisted: PersistedModelV2 = serde_json::from_str(&data)
            .map_err(|e| std::io::Error::new(std::io::ErrorKind::InvalidData, e))?;

        self.clear();
        self.seq = persisted.seq;

        if persisted.version >= 2 || !persisted.bigrams_v2.is_empty() {
            self.bigrams = persisted.bigrams_v2;
            self.trigrams = persisted.trigrams;
            self.unigrams = persisted.unigrams;
            self.starters = persisted.starters;
            self.blocked = persisted.blocked;
        } else {
            // Migrate v1 bigrams cleanly.
            for (lang, prev_map) in persisted.bigrams {
                for (prev, next_map) in prev_map {
                    for (next, cnt) in next_map {
                        self.bigrams
                            .entry(lang.clone())
                            .or_default()
                            .entry(prev.clone())
                            .or_default()
                            .insert(next, LearnedStat { count: cnt, last_seq: 0 });
                    }
                }
            }
        }

        self.bigram_count = self
            .bigrams
            .values()
            .flat_map(|m| m.values())
            .map(|m| m.len())
            .sum();
        self.trigram_count = self
            .trigrams
            .values()
            .flat_map(|m| m.values())
            .map(|m| m.len())
            .sum();
        self.unigram_count = self.unigrams.values().map(|m| m.len()).sum();
        self.starter_count = self.starters.values().map(|m| m.len()).sum();
        self.blocked_count = self.blocked.values().map(|s| s.len()).sum();
        Ok(())
    }

    fn evict_lowest_flat(&mut self, _unused: &mut BTreeMap<String, BTreeMap<String, LearnedStat>>) {
        Self::evict_lowest_map(&mut self.unigrams, &mut self.unigram_count);
    }

    fn evict_lowest_map(
        map: &mut BTreeMap<String, BTreeMap<String, LearnedStat>>,
        total: &mut usize,
    ) {
        let mut victim: Option<(String, String, u32, u64)> = None;
        for (lang, words) in map.iter() {
            for (w, &st) in words {
                let replace = match &victim {
                    None => true,
                    Some((_, _, mc, ms)) => st.count < *mc || (st.count == *mc && st.last_seq < *ms),
                };
                if replace {
                    victim = Some((lang.clone(), w.clone(), st.count, st.last_seq));
                    if st.count <= 1 && st.last_seq == 0 {
                        break;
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
        for (lang, prev_map) in map.iter() {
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
                            break;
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
}
