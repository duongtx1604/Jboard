//! On-device personal bigram store (`(lang, prev_word, next_word) -> count`)
//! persisted atomically to `state_dir/personal_bigrams.json`.

use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;
use std::fs::{self, File};
use std::io::Write;
use std::path::Path;
use std::sync::atomic::{AtomicU64, Ordering};

/// Canonical filename inside `state_dir` for persisted personal bigrams.
pub const PERSONAL_BIGRAMS_FILE: &str = "personal_bigrams.json";

/// Maximum total `(lang, prev_word, next_word)` entries retained on-device.
const MAX_TOTAL_ENTRIES: usize = 4096;
/// Maximum word length (in Unicode scalar values) accepted for personal learning.
const MAX_WORD_CHARS: usize = 48;

static TMP_COUNTER: AtomicU64 = AtomicU64::new(0);

#[derive(Debug, Default, Serialize, Deserialize)]
struct PersistedBigrams {
    version: u32,
    /// `lang` -> `prev_word` -> `next_word` -> count
    bigrams: BTreeMap<String, BTreeMap<String, BTreeMap<String, u32>>>,
}

/// On-device learned bigram frequencies per language, with atomic JSON persistence.
#[derive(Debug, Default, Clone)]
pub struct PersonalNgramStore {
    /// `lang` -> `prev_word` -> `next_word` -> count
    bigrams: BTreeMap<String, BTreeMap<String, BTreeMap<String, u32>>>,
    total_entries: usize,
}

impl PersonalNgramStore {
    /// Creates an empty personal bigram store.
    pub fn new() -> Self {
        Self::default()
    }

    /// Returns the total number of distinct `(lang, prev_word, next_word)` entries stored.
    pub fn len(&self) -> usize {
        self.total_entries
    }

    /// Returns `true` if no bigrams have been recorded yet.
    pub fn is_empty(&self) -> bool {
        self.total_entries == 0
    }

    /// Clears all learned personal bigrams.
    pub fn clear(&mut self) {
        self.bigrams.clear();
        self.total_entries = 0;
    }

    /// Records a committed `(prev_word, next_word)` transition for `lang`.
    /// Returns `true` if the transition was valid and recorded.
    pub fn record(&mut self, lang: &str, prev_word: &str, next_word: &str) -> bool {
        let lang_norm = lang.trim().to_lowercase();
        let prev_norm = prev_word.trim().to_lowercase();
        let next_norm = next_word.trim().to_lowercase();

        if lang_norm.is_empty()
            || prev_norm.is_empty()
            || next_norm.is_empty()
            || prev_norm.chars().count() > MAX_WORD_CHARS
            || next_norm.chars().count() > MAX_WORD_CHARS
        {
            return false;
        }

        let next_map = self
            .bigrams
            .entry(lang_norm)
            .or_default()
            .entry(prev_norm)
            .or_default();

        let is_new = !next_map.contains_key(&next_norm);
        let entry = next_map.entry(next_norm).or_insert(0);
        *entry = entry.saturating_add(1);
        if is_new {
            self.total_entries += 1;
            if self.total_entries > MAX_TOTAL_ENTRIES {
                self.evict_lowest();
            }
        }
        true
    }

    /// Predicts up to `limit` next words for `(lang, prev_word)` sorted by descending count
    /// then ascending lexicographical order.
    pub fn predict(&self, lang: &str, prev_word: &str, limit: usize) -> Vec<(String, u32)> {
        if limit == 0 {
            return Vec::new();
        }
        let lang_norm = lang.trim().to_lowercase();
        let prev_norm = prev_word.trim().to_lowercase();
        if lang_norm.is_empty() || prev_norm.is_empty() {
            return Vec::new();
        }

        let Some(next_map) = self.bigrams.get(&lang_norm).and_then(|m| m.get(&prev_norm)) else {
            return Vec::new();
        };

        let mut results: Vec<(String, u32)> = next_map
            .iter()
            .map(|(w, &c)| (w.clone(), c))
            .collect();
        results.sort_unstable_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0)));
        results.truncate(limit);
        results
    }

    /// Persists learned bigrams atomically to `path` (write temp file in same directory + rename).
    pub fn save_atomic(&self, path: &Path) -> std::io::Result<()> {
        let persisted = PersistedBigrams {
            version: 1,
            bigrams: self.bigrams.clone(),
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

    /// Loads previously persisted personal bigrams from `path` if it exists.
    pub fn load_from_file(&mut self, path: &Path) -> std::io::Result<()> {
        if !path.exists() {
            return Ok(());
        }
        let data = fs::read_to_string(path)?;
        let persisted: PersistedBigrams = serde_json::from_str(&data)
            .map_err(|e| std::io::Error::new(std::io::ErrorKind::InvalidData, e))?;

        let mut count = 0usize;
        for lang_map in persisted.bigrams.values() {
            for next_map in lang_map.values() {
                count += next_map.len();
            }
        }
        self.bigrams = persisted.bigrams;
        self.total_entries = count;
        Ok(())
    }

    fn evict_lowest(&mut self) {
        let mut victim: Option<(String, String, String, u32)> = None;
        for (lang, prev_map) in &self.bigrams {
            for (prev, next_map) in prev_map {
                for (next, &cnt) in next_map {
                    let replace = match &victim {
                        None => true,
                        Some((_, _, _, min_cnt)) => cnt < *min_cnt,
                    };
                    if replace {
                        victim = Some((lang.clone(), prev.clone(), next.clone(), cnt));
                        if cnt <= 1 {
                            break;
                        }
                    }
                }
            }
        }

        if let Some((lang, prev, next, _)) = victim {
            if let Some(prev_map) = self.bigrams.get_mut(&lang) {
                if let Some(next_map) = prev_map.get_mut(&prev) {
                    if next_map.remove(&next).is_some() {
                        self.total_entries = self.total_entries.saturating_sub(1);
                    }
                    if next_map.is_empty() {
                        prev_map.remove(&prev);
                    }
                }
                if prev_map.is_empty() {
                    self.bigrams.remove(&lang);
                }
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_record_and_predict_ranked_by_frequency() {
        let mut store = PersonalNgramStore::new();
        assert!(store.record("vi", "xin", "chào"));
        assert!(store.record("vi", "xin", "lỗi"));
        assert!(store.record("vi", "xin", "lỗi"));
        assert!(store.record("vi", "XIN", "LỖI"));

        let preds = store.predict("vi", "xin", 3);
        assert_eq!(preds.len(), 2);
        assert_eq!(preds[0], ("lỗi".to_string(), 3));
        assert_eq!(preds[1], ("chào".to_string(), 1));

        // Language isolation
        assert!(store.predict("ko", "xin", 3).is_empty());
    }

    #[test]
    fn test_atomic_save_and_reload_roundtrip() {
        let tmp_dir = std::env::temp_dir().join(format!(
            "jboard_personal_ngram_test_{}",
            std::process::id()
        ));
        let path = tmp_dir.join(PERSONAL_BIGRAMS_FILE);

        let mut store = PersonalNgramStore::new();
        store.record("vi", "đi", "uống");
        store.record("vi", "đi", "uống");
        store.record("ko", "정말", "좋아요");
        store.save_atomic(&path).unwrap();
        assert!(path.is_file());

        let mut reloaded = PersonalNgramStore::new();
        reloaded.load_from_file(&path).unwrap();
        assert_eq!(reloaded.len(), 2);
        assert_eq!(reloaded.predict("vi", "đi", 2), vec![("uống".to_string(), 2)]);
        assert_eq!(
            reloaded.predict("ko", "정말", 2),
            vec![("좋아요".to_string(), 1)]
        );

        let _ = fs::remove_dir_all(&tmp_dir);
    }

    #[test]
    fn test_ignores_empty_or_overlong_words() {
        let mut store = PersonalNgramStore::new();
        assert!(!store.record("vi", "", "chào"));
        assert!(!store.record("vi", "xin", ""));
        assert!(!store.record("vi", "xin", &"a".repeat(60)));
        assert!(store.is_empty());
    }
}
