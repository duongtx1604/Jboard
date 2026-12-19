//! JNI bridge exporting `Java_com_jboard_keyboard_core_JboardCore_*` symbols
//! matching the `JboardCore.kt` specification.

use crate::glide_decoder::{decode_glide as run_glide_decode, GlideContext};
use crate::ko_hangul::KoHangulEngine;
use crate::lexicon_fst::{decompose_ko_jamo, fold_vi_ascii, LexiconFst};
use crate::personal_ngram::{write_bytes_atomic, PersonalNgramStore, PERSONAL_BIGRAMS_FILE};
use crate::spatial_autocorrect::{autocorrect_word as run_spatial_autocorrect, AutocorrectContext};
use crate::spatial_model::SpatialModel;
use crate::text_replacement::TextReplacementEngine;
use crate::vi_telex::{ViInputMethod, ViTelexEngine};

use jni::objects::{JCharArray, JClass, JFloatArray, JObject, JObjectArray, JString};
use jni::sys::{jboolean, jchar, jint, jlong, jobjectArray, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{mpsc, Arc, Mutex, OnceLock, RwLock};
use std::time::Duration;

pub const LANG_EN: i32 = 0;
pub const LANG_VI: i32 = 1;
pub const LANG_KO: i32 = 2;

const OFFSETS_FILE_NAME: &str = "touch_offsets.json";
const MAX_SUGGEST_LIMIT: i32 = 128;
const MAX_GLIDE_TOUCH_POINTS: usize = 256;
/// Hard bound on how many raw trajectory points are copied out of the JVM arrays (memory guard).
/// Anything above `MAX_GLIDE_TOUCH_POINTS` is uniformly resampled, never truncated, so the
/// end key of a long swipe is always preserved.
const MAX_GLIDE_INPUT_POINTS: usize = 16_384;
const PERSIST_DEBOUNCE_OPS: u32 = 16;
const PERSIST_DEBOUNCE_INTERVAL: Duration = Duration::from_secs(5);

enum PersistJob {
    WriteAtomic {
        path: PathBuf,
        bytes: Vec<u8>,
        fallback_name: &'static str,
    },
    Drain(mpsc::Sender<()>),
}

static PERSIST_WORKER: OnceLock<Option<mpsc::Sender<PersistJob>>> = OnceLock::new();

fn persist_worker() -> Option<&'static mpsc::Sender<PersistJob>> {
    PERSIST_WORKER
        .get_or_init(|| {
            let (tx, rx) = mpsc::channel::<PersistJob>();
            match std::thread::Builder::new()
                .name("jboard-persist".to_owned())
                .spawn(move || {
                    for job in rx {
                        match job {
                            PersistJob::WriteAtomic {
                                path,
                                bytes,
                                fallback_name,
                            } => {
                                let _ = write_bytes_atomic(&path, &bytes, fallback_name);
                            }
                            PersistJob::Drain(ack) => {
                                let _ = ack.send(());
                            }
                        }
                    }
                }) {
                Ok(_) => Some(tx),
                Err(_) => None,
            }
        })
        .as_ref()
}

fn enqueue_atomic_write(path: PathBuf, bytes: Vec<u8>, fallback_name: &'static str) {
    if let Some(tx) = persist_worker() {
        if let Err(mpsc::SendError(PersistJob::WriteAtomic {
            path,
            bytes,
            fallback_name,
        })) = tx.send(PersistJob::WriteAtomic {
            path,
            bytes,
            fallback_name,
        }) {
            let _ = write_bytes_atomic(&path, &bytes, fallback_name);
        }
    } else {
        let _ = write_bytes_atomic(&path, &bytes, fallback_name);
    }
}

fn drain_persist_worker() {
    if let Some(Some(tx)) = PERSIST_WORKER.get() {
        let (ack_tx, ack_rx) = mpsc::channel();
        if tx.send(PersistJob::Drain(ack_tx)).is_ok() {
            let _ = ack_rx.recv();
        }
    }
}

/// Native state owned behind the opaque `Long` handle returned by `nativeInit`.
pub struct JboardCoreState {
    pub en_fst: LexiconFst,
    pub vi_fst: LexiconFst,
    pub ko_fst: LexiconFst,
    pub vi_folded_fst: LexiconFst,
    pub ko_jamo_fst: LexiconFst,
    pub vi_ngram_fst: LexiconFst,
    pub ko_ngram_fst: LexiconFst,
    pub en_ngram_fst: LexiconFst,
    pub en_misspellings_fst: LexiconFst,
    pub ko_spacing_fst: LexiconFst,
    pub ko_hanja_fst: LexiconFst,
    pub personal_ngrams: PersonalNgramStore,
    pub spatial: SpatialModel,
    pub vi_telex: ViTelexEngine,
    pub ko_hangul: KoHangulEngine,
    pub text_replacement: TextReplacementEngine,
    pub state_dir: PathBuf,
    pub bilingual_en_vi: bool,
    pub ko_hanja_enabled: bool,
    pub ko_double_tap_tense: bool,
}

impl JboardCoreState {
    fn lexicon_for_lang(&self, lang_code: i32) -> &LexiconFst {
        match lang_code {
            LANG_VI => &self.vi_fst,
            LANG_KO => &self.ko_fst,
            _ => &self.en_fst,
        }
    }

    fn ngram_for_lang(&self, lang_code: i32) -> Option<&LexiconFst> {
        match lang_code {
            LANG_VI => Some(&self.vi_ngram_fst),
            LANG_KO => Some(&self.ko_ngram_fst),
            _ => Some(&self.en_ngram_fst),
        }
    }

    fn lang_tag(lang_code: i32) -> &'static str {
        match lang_code {
            LANG_VI => "vi",
            LANG_KO => "ko",
            _ => "en",
        }
    }

    fn offsets_path(&self) -> PathBuf {
        self.state_dir.join(OFFSETS_FILE_NAME)
    }

    fn personal_bigrams_path(&self) -> PathBuf {
        self.state_dir.join(PERSONAL_BIGRAMS_FILE)
    }

    /// Reloads `personal_bigrams.json` from `state_dir`.
    /// If `state_dir` is unset or the file does not exist, clears in-memory personal n-grams
    /// and returns `Ok(())`. On read/parse error, preserves previous in-memory data.
    pub fn reload_personal_ngrams(&mut self) -> std::io::Result<()> {
        drain_persist_worker();
        if self.state_dir.as_os_str().is_empty() {
            self.personal_ngrams.clear();
            self.personal_ngrams.mark_persisted();
            return Ok(());
        }
        let path = self.personal_bigrams_path();
        if !path.exists() {
            self.personal_ngrams.clear();
            self.personal_ngrams.mark_persisted();
            return Ok(());
        }
        self.personal_ngrams.load_from_file(&path)?;
        self.personal_ngrams.mark_persisted();
        Ok(())
    }

    fn maybe_schedule_personal_ngrams_save(&mut self) {
        if self.state_dir.as_os_str().is_empty() {
            return;
        }
        self.personal_ngrams.mark_dirty();
        if self
            .personal_ngrams
            .should_debounce_flush(PERSIST_DEBOUNCE_OPS, PERSIST_DEBOUNCE_INTERVAL)
        {
            if let Ok(json) = self.personal_ngrams.serialize_json() {
                enqueue_atomic_write(
                    self.personal_bigrams_path(),
                    json.into_bytes(),
                    PERSONAL_BIGRAMS_FILE,
                );
                self.personal_ngrams.mark_persisted();
            }
        }
    }

    fn maybe_schedule_offsets_save(&mut self) {
        if self.state_dir.as_os_str().is_empty() {
            return;
        }
        self.spatial.mark_dirty();
        if self
            .spatial
            .should_debounce_flush(PERSIST_DEBOUNCE_OPS, PERSIST_DEBOUNCE_INTERVAL)
        {
            if let Ok(json) = self.spatial.serialize_offsets_json() {
                enqueue_atomic_write(self.offsets_path(), json.into_bytes(), OFFSETS_FILE_NAME);
                self.spatial.mark_persisted();
            }
        }
    }

    fn flush_personal_ngrams_now(&mut self) {
        if self.state_dir.as_os_str().is_empty() {
            return;
        }
        drain_persist_worker();
        let path = self.personal_bigrams_path();
        if self.personal_ngrams.save_atomic(&path).is_ok() {
            self.personal_ngrams.mark_persisted();
        }
    }

    /// Drains any pending background writes and synchronously flushes dirty personal n-grams
    /// and touch offsets when `state_dir` is configured.
    pub fn flush_persistence(&mut self) {
        if self.state_dir.as_os_str().is_empty() {
            return;
        }
        drain_persist_worker();
        if self.personal_ngrams.is_dirty() {
            let path = self.personal_bigrams_path();
            if self.personal_ngrams.save_atomic(&path).is_ok() {
                self.personal_ngrams.mark_persisted();
            }
        }
        if self.spatial.is_dirty() {
            let path = self.offsets_path();
            if self.spatial.save_offsets_to_file(&path).is_ok() {
                self.spatial.mark_persisted();
            }
        }
    }

    /// Prefix suggestions merging personal dictionary + language FSTs:
    /// - `LANG_VI`: personal + exact `vi.fst` + tone-insensitive `vi_folded.fst`
    /// - `LANG_KO`: personal + Jamo-NFD `ko_jamo.fst` + `ko.fst`
    /// Checks whether `candidate` matches `prefix` for `lang_code` (exact, VI tone-folded, or KO Jamo-NFD).
    fn candidate_matches_prefix(lang_code: i32, candidate: &str, prefix: &str) -> bool {
        let cand_lower = candidate.to_lowercase();
        let pref_lower = prefix.to_lowercase();
        if cand_lower.starts_with(&pref_lower) {
            return true;
        }
        match lang_code {
            LANG_VI => {
                let p_fold = fold_vi_ascii(&pref_lower);
                !p_fold.is_empty() && fold_vi_ascii(&cand_lower).starts_with(&p_fold)
            }
            LANG_KO => {
                let p_jamo = decompose_ko_jamo(&pref_lower);
                !p_jamo.is_empty() && decompose_ko_jamo(&cand_lower).starts_with(&p_jamo)
            }
            _ => false,
        }
    }

    /// Exact O(1) dictionary membership check across the active language FST
    /// (`en_fst` / `vi_fst` / `ko_fst`) and the personal dictionary (`text_replacement`).
    /// In bilingual EN+VI mode, also checks `en_fst` and `"en"` personal words.
    pub fn is_known_word(&self, lang_code: i32, word: &str) -> bool {
        let trimmed = word.trim();
        if trimmed.is_empty() {
            return false;
        }
        let lang_tag = Self::lang_tag(lang_code);
        if self.lexicon_for_lang(lang_code).get(trimmed).is_some()
            || self
                .text_replacement
                .contains_personal_word(lang_tag, trimmed)
        {
            return true;
        }
        if lang_code == LANG_VI
            && self.bilingual_en_vi
            && (self.en_fst.get(trimmed).is_some()
                || self.text_replacement.contains_personal_word("en", trimmed))
        {
            return true;
        }
        false
    }

    /// Bilateral (left + right boundary) text-replacement lookup delegating to
    /// [`TextReplacementEngine::match_shortcut_bilateral`].
    /// Accepts `before_cursor` either with the current token still attached (as returned by
    /// `InputConnection.getTextBeforeCursor`) or already trimmed to text preceding the token.
    pub fn match_shortcut_bilateral(
        &self,
        lang_code: i32,
        raw: &str,
        composed: &str,
        before_cursor: &str,
        after_cursor: &str,
        trigger_is_boundary: bool,
    ) -> Option<&str> {
        let active_lang = Self::lang_tag(lang_code);
        let text_before_token = if !composed.is_empty() && before_cursor.ends_with(composed) {
            &before_cursor[..before_cursor.len() - composed.len()]
        } else if !raw.is_empty() && before_cursor.ends_with(raw) {
            &before_cursor[..before_cursor.len() - raw.len()]
        } else {
            before_cursor
        };
        self.text_replacement.match_shortcut_bilateral(
            text_before_token,
            after_cursor,
            raw,
            composed,
            trigger_is_boundary,
            active_lang,
        )
    }

    /// Context-aware current-word suggestion:
    /// 1. Context candidates from `(prev2, prev1)` n-grams (personal + static) filtered by `prefix`
    ///    (exact, VI tone-folded, or KO Jamo-NFD) — e.g. `"xin c"` -> `"chào"`, `"안녕 ㅎ"` -> `"하세요"`.
    /// 1b. LQ-06 Vietnamese 2-syllable compound continuations via `vi_fst.suggest_vi_compounds`
    ///     when `lang_code == LANG_VI` and `prev1` is non-empty (e.g. `"bàn"` + `"ph"` -> `"phím"`).
    /// 2. Explicit Personal Dictionary words.
    /// 3. Learned Personal Unigrams (`count >= 2`).
    /// 4. Language-specific FST lexicon (`vi.fst`/`vi_folded.fst`, `ko_jamo.fst`/`ko.fst`, `en.fst`).
    pub fn suggest_in_context(
        &self,
        lang_code: i32,
        prev2: &str,
        prev1: &str,
        prefix: &str,
        max_items: usize,
    ) -> Vec<String> {
        let max_items = max_items.min(MAX_SUGGEST_LIMIT as usize);
        if prefix.is_empty() || max_items == 0 {
            return Vec::new();
        }
        let mut merged: Vec<String> = Vec::with_capacity(max_items);
        let lang_tag = Self::lang_tag(lang_code);

        // 1. Context-aware prefix matches from `(prev2, prev1)` next-word predictions!
        if !prev1.trim().is_empty() {
            let ctx_candidates = self.predict_next(lang_code, prev2, prev1, 16);
            for w in ctx_candidates {
                if merged.len() >= max_items {
                    break;
                }
                if !self.personal_ngrams.is_blocked(lang_tag, &w)
                    && Self::candidate_matches_prefix(lang_code, &w, prefix)
                    && !merged.iter().any(|e| e.eq_ignore_ascii_case(&w))
                {
                    merged.push(w);
                }
            }

            // 1b. LQ-06: Direct prefix-filtered VI 2-syllable compound continuations
            // (catches compounds outside top-16 unprefixed followers & vi.fst-only compounds).
            if lang_code == LANG_VI && merged.len() < max_items {
                let compound_hits = self.vi_fst.suggest_vi_compounds(
                    prefix,
                    prev1,
                    &self.vi_ngram_fst,
                    max_items.saturating_add(4),
                );
                for (w, _) in compound_hits {
                    if merged.len() >= max_items {
                        break;
                    }
                    if !self.personal_ngrams.is_blocked(lang_tag, &w)
                        && !merged.iter().any(|e| e.eq_ignore_ascii_case(&w))
                    {
                        merged.push(w);
                    }
                }
            }
        }

        // 2. Explicit Personal Dictionary words.
        if merged.len() < max_items {
            let personal = self
                .text_replacement
                .suggest_personal_words(lang_tag, prefix, max_items.saturating_add(4));
            for w in personal {
                if merged.len() >= max_items {
                    break;
                }
                if !self.personal_ngrams.is_blocked(lang_tag, &w)
                    && !merged.iter().any(|e| e.eq_ignore_ascii_case(&w))
                {
                    merged.push(w);
                }
            }
        }

        // 3. Learned Personal Unigrams (words the user has actually committed >= 2 times).
        if merged.len() < max_items {
            let learned = self.personal_ngrams.suggest_unigrams(lang_tag, max_items.saturating_add(4), |w| {
                Self::candidate_matches_prefix(lang_code, w, prefix)
            });
            for (w, cnt) in learned {
                if merged.len() >= max_items {
                    break;
                }
                if cnt >= 2
                    && !self.personal_ngrams.is_blocked(lang_tag, &w)
                    && !merged.iter().any(|e| e.eq_ignore_ascii_case(&w))
                {
                    merged.push(w);
                }
            }
        }

        // 4. Fill remaining slots from FST lexicons.
        if merged.len() < max_items {
            let base = self.suggest(lang_code, prefix, max_items.saturating_add(4));
            for w in base {
                if merged.len() >= max_items {
                    break;
                }
                if !self.personal_ngrams.is_blocked(lang_tag, &w)
                    && !merged.iter().any(|e| e.eq_ignore_ascii_case(&w))
                {
                    merged.push(w);
                }
            }
        }

        merged
    }

    /// - `LANG_EN`: personal + `en.fst`
    pub fn suggest(&self, lang_code: i32, prefix: &str, max_items: usize) -> Vec<String> {
        let max_items = max_items.min(MAX_SUGGEST_LIMIT as usize);
        if prefix.is_empty() || max_items == 0 {
            return Vec::new();
        }

        let mut merged: Vec<String> = Vec::with_capacity(max_items);
        let lang_tag = Self::lang_tag(lang_code);
        let fetch_k = max_items.saturating_add(6);

        // 1. Personal dictionary words take priority for exact/prefix matches.
        let personal = self.text_replacement.suggest_personal_words(
            lang_tag,
            prefix,
            fetch_k,
        );
        for w in personal {
            if merged.len() >= max_items {
                break;
            }
            if !self.personal_ngrams.is_blocked(lang_tag, &w)
                && !merged.iter().any(|e| e.eq_ignore_ascii_case(&w))
            {
                merged.push(w);
            }
        }
        if lang_code == LANG_VI
            && self.bilingual_en_vi
            && prefix.is_ascii()
            && merged.len() < max_items
        {
            let en_personal = self
                .text_replacement
                .suggest_personal_words("en", prefix, fetch_k);
            for w in en_personal {
                if merged.len() >= max_items {
                    break;
                }
                if !self.personal_ngrams.is_blocked("en", &w)
                    && !self.personal_ngrams.is_blocked(lang_tag, &w)
                    && !merged.iter().any(|e| e.eq_ignore_ascii_case(&w))
                {
                    merged.push(w);
                }
            }
        }

        if merged.len() >= max_items {
            return merged;
        }

        // 2. Fill remaining slots from language-specific zero-copy FSTs (filtering blocked words).
        match lang_code {
            LANG_VI => {
                let folded = fold_vi_ascii(prefix);
                let has_diacritics = prefix.to_lowercase() != folded;
                let mut vi_candidates: Vec<(String, u64)> = Vec::with_capacity(fetch_k);
                if !has_diacritics && !self.vi_folded_fst.is_empty() && !folded.is_empty() {
                    // Pure ASCII VI prefix: vi_folded.fst already indexes ALL Vietnamese words
                    // (both accented and unaccented) — single FST scan cuts latency in half!
                    let folded_hits = self.vi_folded_fst.suggest_mapped_prefix(&folded, fetch_k);
                    for (w, f) in folded_hits {
                        if !self.personal_ngrams.is_blocked(lang_tag, &w)
                            && !merged.iter().any(|e| e.eq_ignore_ascii_case(&w))
                            && !vi_candidates.iter().any(|(e, _)| e.eq_ignore_ascii_case(&w))
                        {
                            vi_candidates.push((w, f));
                        }
                    }
                } else {
                    let exact_hits = self.vi_fst.suggest_prefix(prefix, fetch_k);
                    for (w, f) in exact_hits {
                        if !self.personal_ngrams.is_blocked(lang_tag, &w)
                            && !merged.iter().any(|e| e.eq_ignore_ascii_case(&w))
                            && !vi_candidates.iter().any(|(e, _)| e.eq_ignore_ascii_case(&w))
                        {
                            vi_candidates.push((w, f));
                        }
                    }
                    if vi_candidates.len() < fetch_k
                        && !self.vi_folded_fst.is_empty()
                        && !folded.is_empty()
                    {
                        let folded_hits = self.vi_folded_fst.suggest_mapped_prefix(&folded, fetch_k);
                        for (w, f) in folded_hits {
                            if !self.personal_ngrams.is_blocked(lang_tag, &w)
                                && !merged.iter().any(|e| e.eq_ignore_ascii_case(&w))
                                && !vi_candidates.iter().any(|(e, _)| e.eq_ignore_ascii_case(&w))
                            {
                                vi_candidates.push((w, f));
                            }
                        }
                    }
                }

                if self.bilingual_en_vi && !has_diacritics && prefix.is_ascii() && !self.en_fst.is_empty() {
                    let mut en_candidates: Vec<(String, u64)> = Vec::with_capacity(fetch_k);
                    for (w, f) in self.en_fst.suggest_prefix(prefix, fetch_k) {
                        if !self.personal_ngrams.is_blocked("en", &w)
                            && !self.personal_ngrams.is_blocked(lang_tag, &w)
                            && !merged.iter().any(|e| e.eq_ignore_ascii_case(&w))
                            && !en_candidates.iter().any(|(e, _)| e.eq_ignore_ascii_case(&w))
                        {
                            en_candidates.push((w, f));
                        }
                    }

                    let vi_top_freq = vi_candidates.first().map_or(0, |(_, f)| *f);
                    let en_top_freq = en_candidates.first().map_or(0, |(_, f)| *f);

                    let mut vi_i = 0usize;
                    let mut en_i = 0usize;
                    if vi_top_freq.saturating_mul(2) < en_top_freq {
                        // English prefix with weak/foreign-only VI matches (e.g. "hel", "serv"):
                        // merge by descending frequency so top EN words (e.g. "hello") aren't
                        // crowded out by low-frequency foreign words in vi_folded.fst.
                        while merged.len() < max_items
                            && (vi_i < vi_candidates.len() || en_i < en_candidates.len())
                        {
                            let pick_en = match (en_candidates.get(en_i), vi_candidates.get(vi_i)) {
                                (Some((_, ef)), Some((_, vf))) => *ef >= *vf,
                                (Some(_), None) => true,
                                (None, Some(_)) => false,
                                (None, None) => break,
                            };
                            let w = if pick_en {
                                let w = en_candidates[en_i].0.clone();
                                en_i += 1;
                                w
                            } else {
                                let w = vi_candidates[vi_i].0.clone();
                                vi_i += 1;
                                w
                            };
                            if !merged.iter().any(|e| e.eq_ignore_ascii_case(&w)) {
                                merged.push(w);
                            }
                        }
                    } else {
                        // Interleave top VI + EN suggestions: keep primary VI slots first,
                        // ensuring top EN matches always surface in the suggestion strip.
                        let remaining = max_items.saturating_sub(merged.len());
                        let initial_vi = if remaining >= 3 { 2 } else { 1 };
                        for _ in 0..initial_vi {
                            if merged.len() >= max_items || vi_i >= vi_candidates.len() {
                                break;
                            }
                            let w = vi_candidates[vi_i].0.clone();
                            vi_i += 1;
                            if !merged.iter().any(|e| e.eq_ignore_ascii_case(&w)) {
                                merged.push(w);
                            }
                        }
                        while merged.len() < max_items
                            && (vi_i < vi_candidates.len() || en_i < en_candidates.len())
                        {
                            if en_i < en_candidates.len() && merged.len() < max_items {
                                let w = en_candidates[en_i].0.clone();
                                en_i += 1;
                                if !merged.iter().any(|e| e.eq_ignore_ascii_case(&w)) {
                                    merged.push(w);
                                }
                            }
                            if vi_i < vi_candidates.len() && merged.len() < max_items {
                                let w = vi_candidates[vi_i].0.clone();
                                vi_i += 1;
                                if !merged.iter().any(|e| e.eq_ignore_ascii_case(&w)) {
                                    merged.push(w);
                                }
                            }
                        }
                    }
                } else {
                    for (w, _) in vi_candidates {
                        if merged.len() >= max_items {
                            break;
                        }
                        merged.push(w);
                    }
                }
            }
            LANG_KO => {
                if !self.ko_jamo_fst.is_empty() {
                    let jamo_prefix = decompose_ko_jamo(prefix);
                    if !jamo_prefix.is_empty() {
                        let jamo_hits = self
                            .ko_jamo_fst
                            .suggest_mapped_prefix(&jamo_prefix, fetch_k);
                        for (w, _) in jamo_hits {
                            if merged.len() >= max_items {
                                break;
                            }
                            if !self.personal_ngrams.is_blocked(lang_tag, &w)
                                && !merged.iter().any(|e| e.eq_ignore_ascii_case(&w))
                            {
                                merged.push(w);
                            }
                        }
                    }
                }
                if merged.len() < max_items {
                    let exact_hits = self.ko_fst.suggest_prefix(prefix, fetch_k);
                    for (w, _) in exact_hits {
                        if merged.len() >= max_items {
                            break;
                        }
                        if !self.personal_ngrams.is_blocked(lang_tag, &w)
                            && !merged.iter().any(|e| e.eq_ignore_ascii_case(&w))
                        {
                            merged.push(w);
                        }
                    }
                }
            }
            _ => {
                let fst_hits = self.en_fst.suggest_prefix(prefix, fetch_k);
                for (w, _) in fst_hits {
                    if merged.len() >= max_items {
                        break;
                    }
                    if !self.personal_ngrams.is_blocked(lang_tag, &w)
                        && !merged.iter().any(|e| e.eq_ignore_ascii_case(&w))
                    {
                        merged.push(w);
                    }
                }
            }
        }

        merged
    }

    fn default_sentence_starters(lang_code: i32) -> &'static [&'static str] {
        match lang_code {
            LANG_VI => &["tôi", "mình", "không"],
            LANG_KO => &["안녕", "오늘", "지금"],
            _ => &["I", "The", "We"],
        }
    }

    /// Predicts up to `max_items` next words given `(prev2, prev1)`:
    /// - At sentence start (`prev1` empty): learned personal sentence starters -> natural defaults.
    /// - Mid-sentence: blends personal trigrams/bigrams (`count >= 2` prioritized; `count == 1`
    ///   backed off behind top-1 static n-gram so one-off typos never hijack common phrases).
    pub fn predict_next(
        &self,
        lang_code: i32,
        prev2: &str,
        prev1: &str,
        max_items: usize,
    ) -> Vec<String> {
        let max_items = max_items.min(MAX_SUGGEST_LIMIT as usize);
        if max_items == 0 {
            return Vec::new();
        }
        let lang_tag = Self::lang_tag(lang_code);
        let mut merged: Vec<String> = Vec::with_capacity(max_items);

        // Start of sentence (`prev1` empty): personal starters first, then natural language defaults.
        if prev1.trim().is_empty() {
            let personal_starters =
                self.personal_ngrams
                    .predict_with_context(lang_tag, "", "", max_items.saturating_add(6));
            for (w, _) in personal_starters {
                if merged.len() >= max_items {
                    break;
                }
                if !self.personal_ngrams.is_blocked(lang_tag, &w)
                    && !merged.iter().any(|e| e.eq_ignore_ascii_case(&w))
                {
                    merged.push(w);
                }
            }
            for &def in Self::default_sentence_starters(lang_code) {
                if merged.len() >= max_items {
                    break;
                }
                if !self.personal_ngrams.is_blocked(lang_tag, def)
                    && !merged.iter().any(|e| e.eq_ignore_ascii_case(def))
                {
                    merged.push(def.to_owned());
                }
            }
            return merged;
        }

        let fetch_k = max_items.saturating_add(6);
        let personal_hits =
            self.personal_ngrams
                .predict_with_context(lang_tag, prev2, prev1, fetch_k);
        let static_hits: Vec<(String, u64)> = if lang_code == LANG_VI {
            // LQ-06: Use compound-aware Vietnamese continuation ranking (`vi_fst.suggest_vi_compounds`)
            // which boosts confirmed 2-syllable compounds in `vi.fst` and backfills `<prev1> <next>`
            // entries even when `vi_ngram_fst` lacks the pair, while preserving trigram hits first.
            let compound_hits = self
                .vi_fst
                .suggest_vi_compounds("", prev1, &self.vi_ngram_fst, fetch_k);
            let p2 = prev2.trim().to_lowercase();
            let p1 = prev1.trim().to_lowercase();
            if p2.is_empty() || self.vi_ngram_fst.is_empty() {
                compound_hits
                    .into_iter()
                    .filter(|(w, _)| !self.personal_ngrams.is_blocked(lang_tag, w))
                    .collect()
            } else {
                let ngram_hits = self.vi_ngram_fst.predict_ngram(prev2, prev1, fetch_k);
                let mut combined: Vec<(String, u64)> = Vec::with_capacity(fetch_k);
                // True trigram hits from `(prev2, prev1)` stay on top.
                for (w, weight) in &ngram_hits {
                    if self.personal_ngrams.is_blocked(lang_tag, w) {
                        continue;
                    }
                    let tri_key = format!("{p2} {p1}\t{w}");
                    if self.vi_ngram_fst.get(&tri_key).is_some()
                        && !combined.iter().any(|(e, _)| e.eq_ignore_ascii_case(w))
                    {
                        combined.push((w.clone(), *weight));
                    }
                }
                // Then compound-boosted bigram + vi.fst compound continuations.
                for (w, weight) in compound_hits {
                    if !self.personal_ngrams.is_blocked(lang_tag, &w)
                        && !combined.iter().any(|(e, _)| e.eq_ignore_ascii_case(&w))
                    {
                        combined.push((w, weight));
                    }
                }
                // Finally any remaining static n-gram hits.
                for (w, weight) in ngram_hits {
                    if !self.personal_ngrams.is_blocked(lang_tag, &w)
                        && !combined.iter().any(|(e, _)| e.eq_ignore_ascii_case(&w))
                    {
                        combined.push((w, weight));
                    }
                }
                combined
            }
        } else {
            self.ngram_for_lang(lang_code)
                .map(|fst| fst.predict_ngram(prev2, prev1, fetch_k))
                .unwrap_or_default()
                .into_iter()
                .filter(|(w, _)| !self.personal_ngrams.is_blocked(lang_tag, w))
                .collect()
        };

        // 1. Established personal habits (`count >= 2`) take top priority.
        for (w, cnt) in &personal_hits {
            if merged.len() >= max_items {
                break;
            }
            if *cnt >= 2
                && !self.personal_ngrams.is_blocked(lang_tag, w)
                && !merged.iter().any(|e| e.eq_ignore_ascii_case(w))
            {
                merged.push(w.clone());
            }
        }

        // 2. Top static n-gram candidate (prevents a single accidental typo from hijacking slot #1).
        if merged.len() < max_items {
            if let Some((w, _)) = static_hits.first() {
                if !merged.iter().any(|e| e.eq_ignore_ascii_case(w)) {
                    merged.push(w.clone());
                }
            }
        }

        // 3. Remaining personal hits (`count == 1`).
        for (w, _) in &personal_hits {
            if merged.len() >= max_items {
                break;
            }
            if !self.personal_ngrams.is_blocked(lang_tag, w)
                && !merged.iter().any(|e| e.eq_ignore_ascii_case(w))
            {
                merged.push(w.clone());
            }
        }

        // 4. Remaining static n-gram hits.
        for (w, _) in static_hits {
            if merged.len() >= max_items {
                break;
            }
            if !merged.iter().any(|e| e.eq_ignore_ascii_case(&w)) {
                merged.push(w);
            }
        }

        merged
    }

    /// Records a committed `(prev_word, word)` transition into on-device personal language model
    /// and atomically persists `personal_bigrams.json` when `state_dir` is configured.
    pub fn record_committed_word(&mut self, lang_code: i32, prev_word: &str, word: &str) {
        self.record_committed_context(lang_code, "", prev_word, word);
    }

    /// Records full `(prev2, prev1, word)` context into on-device personal unigrams, starters,
    /// bigrams, and trigrams.
    pub fn record_committed_context(
        &mut self,
        lang_code: i32,
        prev2: &str,
        prev1: &str,
        word: &str,
    ) {
        let recorded = self.personal_ngrams.record_with_context(
            Self::lang_tag(lang_code),
            prev2,
            prev1,
            word,
        );
        if recorded && !self.state_dir.as_os_str().is_empty() {
            self.maybe_schedule_personal_ngrams_save();
        }
    }

    /// Blocks/hides `word` from future suggestions for `lang_code` and persists atomically.
    pub fn block_suggestion(&mut self, lang_code: i32, word: &str) {
        let blocked = self
            .personal_ngrams
            .block_word(Self::lang_tag(lang_code), word);
        if blocked && !self.state_dir.as_os_str().is_empty() {
            self.flush_personal_ngrams_now();
        }
    }

    /// Lists all blocked/hidden suggestion words for `lang_code` in sorted order.
    pub fn list_blocked_suggestions(&self, lang_code: i32) -> Vec<String> {
        self.personal_ngrams.list_blocked(Self::lang_tag(lang_code))
    }

    /// Unblocks a previously hidden suggestion word for `lang_code` and persists atomically.
    pub fn unblock_suggestion(&mut self, lang_code: i32, word: &str) -> bool {
        let removed = self
            .personal_ngrams
            .unblock_word(Self::lang_tag(lang_code), word);
        if removed && !self.state_dir.as_os_str().is_empty() {
            self.flush_personal_ngrams_now();
        }
        removed
    }

    /// Enables or disables bilingual EN+VI mode (merges EN+VI suggestions and autocorrects EN typos in VI mode).
    pub fn set_bilingual_en_vi(&mut self, enabled: bool) {
        self.bilingual_en_vi = enabled;
    }

    /// Configures Korean 2-beolsik double-tap tense consonant conversion and Hanja suggestions.
    pub fn set_ko_config(&mut self, double_tap_tense: bool, hanja_enabled: bool) {
        self.ko_double_tap_tense = double_tap_tense;
        self.ko_hanja_enabled = hanja_enabled;
        self.ko_hangul.set_double_tap_tense(double_tap_tense);
    }

    /// Returns ranked Sino-Korean Hanja candidates for `hangul` from `ko_hanja_fst`
    /// when `ko_hanja_enabled` is true.
    pub fn suggest_hanja(&self, hangul: &str, max_items: usize) -> Vec<String> {
        if !self.ko_hanja_enabled || self.ko_hanja_fst.is_empty() || max_items == 0 {
            return Vec::new();
        }
        let limit = max_items.min(MAX_SUGGEST_LIMIT as usize);
        crate::ko_hanja::lookup_hanja_words(hangul, &self.ko_hanja_fst, limit)
    }

    /// Runs zero-GC spatial autocorrection for `typed_word` in `(lang_code, prev2, prev1)` context,
    /// using physical key coordinates, learned EMA touch offsets, QWERTY/2-beolsik adjacency,
    /// Vietnamese Telex replay/folding, FST verification, and n-gram context re-ranking.
    #[allow(clippy::too_many_arguments)]
    pub fn autocorrect_word(
        &self,
        lang_code: i32,
        prev2: &str,
        prev1: &str,
        typed_word: &str,
        raw_word: &str,
        touch_x: &[f32],
        touch_y: &[f32],
    ) -> Option<String> {
        let ctx = AutocorrectContext {
            lang_code,
            prev2,
            prev1,
            typed_word,
            raw_word,
            touch_x,
            touch_y,
            en_fst: &self.en_fst,
            vi_fst: &self.vi_fst,
            ko_fst: &self.ko_fst,
            vi_folded_fst: &self.vi_folded_fst,
            ko_jamo_fst: &self.ko_jamo_fst,
            vi_ngram_fst: &self.vi_ngram_fst,
            ko_ngram_fst: &self.ko_ngram_fst,
            en_ngram_fst: &self.en_ngram_fst,
            en_misspellings_fst: &self.en_misspellings_fst,
            ko_spacing_fst: &self.ko_spacing_fst,
            ko_hanja_fst: &self.ko_hanja_fst,
            personal_ngrams: &self.personal_ngrams,
            text_replacement: &self.text_replacement,
            spatial: &self.spatial,
            vi_telex_config: self.vi_telex.config(),
            bilingual_en_vi: self.bilingual_en_vi,
            ko_hanja_enabled: self.ko_hanja_enabled,
            ko_double_tap_tense: self.ko_double_tap_tense,
        };
        run_spatial_autocorrect(&ctx)
    }

    /// Decodes a continuous swipe/glide touch path `(xs, ys)` against the active key grid
    /// into top `max_items` candidate words for EN (`en.fst`), VI (`vi_folded.fst -> vi.fst`),
    /// or KO (`ko_jamo.fst -> ko.fst`), filtering out any blocked words.
    pub fn decode_glide(
        &self,
        lang_code: i32,
        xs: &[f32],
        ys: &[f32],
        max_items: usize,
    ) -> Vec<String> {
        self.decode_glide_in_context(lang_code, "", xs, ys, max_items)
    }

    /// Context-aware glide decoding with `prev1` bigram rescoring against static n-gram FSTs
    /// and `personal_ngrams`.
    pub fn decode_glide_in_context(
        &self,
        lang_code: i32,
        prev1: &str,
        xs: &[f32],
        ys: &[f32],
        max_items: usize,
    ) -> Vec<String> {
        let max_items = max_items.min(MAX_SUGGEST_LIMIT as usize);
        if max_items == 0 {
            return Vec::new();
        }
        let ctx = GlideContext {
            lang_code,
            prev1,
            spatial: &self.spatial,
            en_fst: &self.en_fst,
            vi_fst: &self.vi_fst,
            ko_fst: &self.ko_fst,
            vi_folded_fst: &self.vi_folded_fst,
            ko_jamo_fst: &self.ko_jamo_fst,
            en_ngram_fst: &self.en_ngram_fst,
            vi_ngram_fst: &self.vi_ngram_fst,
            ko_ngram_fst: &self.ko_ngram_fst,
            personal_ngrams: &self.personal_ngrams,
        };
        let lang_tag = Self::lang_tag(lang_code);
        run_glide_decode(&ctx, xs, ys, max_items.saturating_add(4))
            .into_iter()
            .filter(|w| !self.personal_ngrams.is_blocked(lang_tag, w))
            .take(max_items)
            .collect()
    }
}

impl Drop for JboardCoreState {
    fn drop(&mut self) {
        self.flush_persistence();
    }
}

type HandleMap = HashMap<u64, Arc<RwLock<JboardCoreState>>>;

static HANDLE_REGISTRY: OnceLock<Mutex<HandleMap>> = OnceLock::new();
static NEXT_HANDLE_ID: AtomicU64 = AtomicU64::new(1);

const _: () = {
    fn assert_send_sync<T: Send + Sync>() {}
    let _ = assert_send_sync::<JboardCoreState>;
};

#[inline]
fn handle_registry() -> &'static Mutex<HandleMap> {
    HANDLE_REGISTRY.get_or_init(|| Mutex::new(HashMap::new()))
}

fn register_handle(state: JboardCoreState) -> jlong {
    let entry = Arc::new(RwLock::new(state));
    let mut map = handle_registry().lock().unwrap_or_else(|e| e.into_inner());
    loop {
        let id = NEXT_HANDLE_ID.fetch_add(1, Ordering::Relaxed);
        // Reserve 0 and negative jlong values as invalid handles, and avoid collisions on wrap.
        if id == 0 || id > i64::MAX as u64 || map.contains_key(&id) {
            continue;
        }
        map.insert(id, entry);
        return id as jlong;
    }
}

#[inline]
fn get_handle(handle: jlong) -> Option<Arc<RwLock<JboardCoreState>>> {
    if handle <= 0 {
        return None;
    }
    let id = handle as u64;
    let map = handle_registry().lock().unwrap_or_else(|e| e.into_inner());
    map.get(&id).cloned()
}

fn remove_handle(handle: jlong) -> Option<Arc<RwLock<JboardCoreState>>> {
    if handle <= 0 {
        return None;
    }
    let id = handle as u64;
    let mut map = handle_registry().lock().unwrap_or_else(|e| e.into_inner());
    map.remove(&id)
}

#[inline]
fn clamp_limit(limit: jint) -> usize {
    limit.clamp(0, MAX_SUGGEST_LIMIT) as usize
}

fn read_jstring(env: &mut JNIEnv, s: &JString) -> String {
    if s.is_null() {
        return String::new();
    }
    match env.get_string(s) {
        Ok(js) => js.into(),
        Err(_) => {
            let _ = env.exception_clear();
            String::new()
        }
    }
}

fn new_jstring_or_null(env: &JNIEnv, s: &str) -> jstring {
    match env.new_string(s) {
        Ok(js) => js.into_raw(),
        Err(_) => {
            let _ = env.exception_clear();
            std::ptr::null_mut()
        }
    }
}

fn new_string_array(env: &mut JNIEnv, items: &[&str]) -> jobjectArray {
    let str_class = match env.find_class("java/lang/String") {
        Ok(c) => c,
        Err(_) => {
            let _ = env.exception_clear();
            return std::ptr::null_mut();
        }
    };
    let empty = match env.new_string("") {
        Ok(s) => s,
        Err(_) => {
            let _ = env.exception_clear();
            let _ = env.delete_local_ref(str_class);
            return std::ptr::null_mut();
        }
    };
    let len = i32::try_from(items.len()).unwrap_or(i32::MAX);
    let arr: JObjectArray = match env.new_object_array(len, &str_class, &empty) {
        Ok(a) => a,
        Err(_) => {
            let _ = env.exception_clear();
            let _ = env.delete_local_ref(empty);
            let _ = env.delete_local_ref(str_class);
            return std::ptr::null_mut();
        }
    };
    let _ = env.delete_local_ref(empty);
    let _ = env.delete_local_ref(str_class);
    for (i, item) in items.iter().take(len as usize).enumerate() {
        match env.new_string(item) {
            Ok(js) => {
                if env.set_object_array_element(&arr, i as i32, &js).is_err() {
                    let _ = env.exception_clear();
                }
                let _ = env.delete_local_ref(js);
            }
            Err(_) => {
                let _ = env.exception_clear();
            }
        }
    }
    arr.into_raw()
}

fn load_fst_from_fd(fd: jint, off: jlong, len: jlong) -> LexiconFst {
    #[cfg(unix)]
    {
        if fd >= 0 && off >= 0 && len > 0 {
            if let Ok(fst) = LexiconFst::from_fd(fd, off as u64, len as usize) {
                return fst;
            }
        }
    }
    #[cfg(not(unix))]
    {
        let _ = (fd, off, len);
    }
    LexiconFst::empty()
}

// ============================================================================
// Lifecycle & FST mmap
// ============================================================================

#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeInit(
    mut env: JNIEnv,
    _class: JClass,
    en_fd: jint,
    en_off: jlong,
    en_len: jlong,
    vi_fd: jint,
    vi_off: jlong,
    vi_len: jlong,
    ko_fd: jint,
    ko_off: jlong,
    ko_len: jlong,
    state_dir: JString,
) -> jlong {
    ffi_guard(move || {
    let dir_str = read_jstring(&mut env, &state_dir);
    let dir_path = PathBuf::from(dir_str);

    let mut spatial = SpatialModel::new();
    let mut personal_ngrams = PersonalNgramStore::new();
    if !dir_path.as_os_str().is_empty() {
        let _ = spatial.load_offsets_from_file(&dir_path.join(OFFSETS_FILE_NAME));
        let _ = personal_ngrams.load_from_file(&dir_path.join(PERSONAL_BIGRAMS_FILE));
    }

    let state = JboardCoreState {
        en_fst: load_fst_from_fd(en_fd, en_off, en_len),
        vi_fst: load_fst_from_fd(vi_fd, vi_off, vi_len),
        ko_fst: load_fst_from_fd(ko_fd, ko_off, ko_len),
        vi_folded_fst: LexiconFst::empty(),
        ko_jamo_fst: LexiconFst::empty(),
        vi_ngram_fst: LexiconFst::empty(),
        ko_ngram_fst: LexiconFst::empty(),
        en_ngram_fst: LexiconFst::empty(),
        en_misspellings_fst: LexiconFst::empty(),
        ko_spacing_fst: LexiconFst::empty(),
        ko_hanja_fst: LexiconFst::empty(),
        personal_ngrams,
        spatial,
        vi_telex: ViTelexEngine::new(),
        ko_hangul: KoHangulEngine::new(),
        text_replacement: TextReplacementEngine::new(),
        state_dir: dir_path,
        bilingual_en_vi: false,
        ko_hanja_enabled: true,
        ko_double_tap_tense: false,
    };

    register_handle(state)
})
}

#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeInitExtraFsts(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    vi_folded_fd: jint,
    vi_folded_off: jlong,
    vi_folded_len: jlong,
    ko_jamo_fd: jint,
    ko_jamo_off: jlong,
    ko_jamo_len: jlong,
    vi_ngram_fd: jint,
    vi_ngram_off: jlong,
    vi_ngram_len: jlong,
    ko_ngram_fd: jint,
    ko_ngram_off: jlong,
    ko_ngram_len: jlong,
) {
    ffi_guard(move || {
    let Some(arc) = get_handle(handle) else {
        return;
    };
    let vi_folded_fst = load_fst_from_fd(vi_folded_fd, vi_folded_off, vi_folded_len);
    let ko_jamo_fst = load_fst_from_fd(ko_jamo_fd, ko_jamo_off, ko_jamo_len);
    let vi_ngram_fst = load_fst_from_fd(vi_ngram_fd, vi_ngram_off, vi_ngram_len);
    let ko_ngram_fst = load_fst_from_fd(ko_ngram_fd, ko_ngram_off, ko_ngram_len);
    let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
    state.vi_folded_fst = vi_folded_fst;
    state.ko_jamo_fst = ko_jamo_fst;
    state.vi_ngram_fst = vi_ngram_fst;
    state.ko_ngram_fst = ko_ngram_fst;
})
}

#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeInitExtraFstsV2(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    en_ngram_fd: jint,
    en_ngram_off: jlong,
    en_ngram_len: jlong,
    en_misspellings_fd: jint,
    en_misspellings_off: jlong,
    en_misspellings_len: jlong,
    ko_spacing_fd: jint,
    ko_spacing_off: jlong,
    ko_spacing_len: jlong,
    ko_hanja_fd: jint,
    ko_hanja_off: jlong,
    ko_hanja_len: jlong,
) {
    ffi_guard(move || {
    let Some(arc) = get_handle(handle) else {
        return;
    };
    let en_ngram_fst = load_fst_from_fd(en_ngram_fd, en_ngram_off, en_ngram_len);
    let en_misspellings_fst =
        load_fst_from_fd(en_misspellings_fd, en_misspellings_off, en_misspellings_len);
    let ko_spacing_fst = load_fst_from_fd(ko_spacing_fd, ko_spacing_off, ko_spacing_len);
    let ko_hanja_fst = load_fst_from_fd(ko_hanja_fd, ko_hanja_off, ko_hanja_len);
    let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
    state.en_ngram_fst = en_ngram_fst;
    state.en_misspellings_fst = en_misspellings_fst;
    state.ko_spacing_fst = ko_spacing_fst;
    state.ko_hanja_fst = ko_hanja_fst;
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeDestroy(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    ffi_guard(move || {
    if let Some(arc) = remove_handle(handle) {
        let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
        state.flush_persistence();
    }
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeReloadPersonalNgrams(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jboolean {
    ffi_guard(move || {
    let Some(arc) = get_handle(handle) else {
        return JNI_FALSE;
    };
    let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
    match state.reload_personal_ngrams() {
        Ok(()) => JNI_TRUE,
        Err(_) => JNI_FALSE,
    }
})
}

// ============================================================================
// Spatial & Dynamic Hit-Target
// ============================================================================

#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeUpdateKeyGrid(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lang_code: jint,
    chars: JCharArray,
    cx: JFloatArray,
    cy: JFloatArray,
    kw: f32,
    kh: f32,
) {
    ffi_guard(move || {
    if chars.is_null() || cx.is_null() || cy.is_null() {
        return;
    }
    let Some(arc) = get_handle(handle) else {
        return;
    };
    let Ok(char_len) = env.get_array_length(&chars) else {
        let _ = env.exception_clear();
        return;
    };
    let Ok(cx_len) = env.get_array_length(&cx) else {
        let _ = env.exception_clear();
        return;
    };
    let Ok(cy_len) = env.get_array_length(&cy) else {
        let _ = env.exception_clear();
        return;
    };
    let n = char_len.min(cx_len).min(cy_len).max(0) as usize;
    if n == 0 {
        return;
    }

    let mut raw_chars = vec![0u16; n];
    let mut cx_vec = vec![0f32; n];
    let mut cy_vec = vec![0f32; n];
    if env.get_char_array_region(&chars, 0, &mut raw_chars).is_err()
        || env.get_float_array_region(&cx, 0, &mut cx_vec).is_err()
        || env.get_float_array_region(&cy, 0, &mut cy_vec).is_err()
    {
        let _ = env.exception_clear();
        return;
    }

    let rust_chars: Vec<char> = raw_chars
        .into_iter()
        .map(|u| char::from_u32(u as u32).unwrap_or('\0'))
        .collect();
    let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
    state
        .spatial
        .update_key_grid(lang_code, &rust_chars, &cx_vec, &cy_vec, kw, kh);
})
}

#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeResolveTouch(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lang_code: jint,
    prefix: JString,
    x: f32,
    y: f32,
    dynamic_enabled: jboolean,
) -> jchar {
    ffi_guard(move || {
    let Some(arc) = get_handle(handle) else {
        return 0;
    };
    let prefix_str = read_jstring(&mut env, &prefix);
    let state = arc.read().unwrap_or_else(|e| e.into_inner());
    let lexicon = state.lexicon_for_lang(lang_code);
    let resolved = state.spatial.resolve_touch(
        lang_code,
        &prefix_str,
        x as f64,
        y as f64,
        dynamic_enabled != JNI_FALSE,
        |ch| lexicon.next_char_probability(&prefix_str, ch),
    );
    resolved.map(|c| c as jchar).unwrap_or(0)
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeRecordAcceptedTouches(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lang_code: jint,
    chars: JCharArray,
    tx: JFloatArray,
    ty: JFloatArray,
) {
    ffi_guard(move || {
    if chars.is_null() || tx.is_null() || ty.is_null() {
        return;
    }
    let Some(arc) = get_handle(handle) else {
        return;
    };
    let Ok(char_len) = env.get_array_length(&chars) else {
        let _ = env.exception_clear();
        return;
    };
    let Ok(tx_len) = env.get_array_length(&tx) else {
        let _ = env.exception_clear();
        return;
    };
    let Ok(ty_len) = env.get_array_length(&ty) else {
        let _ = env.exception_clear();
        return;
    };
    let n = char_len.min(tx_len).min(ty_len).max(0) as usize;
    if n == 0 {
        return;
    }

    let mut raw_chars = vec![0u16; n];
    let mut tx_vec = vec![0f32; n];
    let mut ty_vec = vec![0f32; n];
    if env.get_char_array_region(&chars, 0, &mut raw_chars).is_err()
        || env.get_float_array_region(&tx, 0, &mut tx_vec).is_err()
        || env.get_float_array_region(&ty, 0, &mut ty_vec).is_err()
    {
        let _ = env.exception_clear();
        return;
    }
    let rust_chars: Vec<char> = raw_chars
        .into_iter()
        .map(|u| char::from_u32(u as u32).unwrap_or('\0'))
        .collect();

    let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
    state
        .spatial
        .record_accepted_touches(lang_code, &rust_chars, &tx_vec, &ty_vec);

    state.maybe_schedule_offsets_save();
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeResetTouchOffsets(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    ffi_guard(move || {
    let Some(arc) = get_handle(handle) else {
        return;
    };
    let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
    drain_persist_worker();
    state.spatial.reset_offsets();
    if !state.state_dir.as_os_str().is_empty() {
        let _ = std::fs::remove_file(state.offsets_path());
    }
    state.spatial.mark_persisted();
})
}

// ============================================================================
// Vietnamese Telex (bamboo-core)
// ============================================================================

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeViConfig(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    modern_ios_tone: jboolean,
    w_to_u: jboolean,
    en_passthrough: jboolean,
) {
    ffi_guard(move || {
    let Some(arc) = get_handle(handle) else {
        return;
    };
    let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
    state.vi_telex.set_config(
        modern_ios_tone != JNI_FALSE,
        w_to_u != JNI_FALSE,
        en_passthrough != JNI_FALSE,
    );
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeViInputMethod(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    is_vni: jboolean,
) {
    ffi_guard(move || {
    let Some(arc) = get_handle(handle) else {
        return;
    };
    let method = if is_vni != JNI_FALSE {
        ViInputMethod::Vni
    } else {
        ViInputMethod::Telex
    };
    let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
    state.vi_telex.set_input_method(method);
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeViPush(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    ch: jchar,
) -> jobjectArray {
    // SAFETY: the clone is only used on the panic path, after the closure (and its env) is gone.
    let mut guard_env = unsafe { env.unsafe_clone() };
    ffi_guard_string_array(&mut guard_env, move || {
    let Some(arc) = get_handle(handle) else {
        return new_string_array(&mut env, &["", ""]);
    };
    let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
    if let Some(c) = char::from_u32(ch as u32) {
        state.vi_telex.push_char_in_place(c);
    }
    let composed = state.vi_telex.composed_text();
    let raw = state.vi_telex.raw_buffer();
    new_string_array(&mut env, &[composed, raw])
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeViBackspace(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jobjectArray {
    // SAFETY: the clone is only used on the panic path, after the closure (and its env) is gone.
    let mut guard_env = unsafe { env.unsafe_clone() };
    ffi_guard_string_array(&mut guard_env, move || {
    let Some(arc) = get_handle(handle) else {
        return new_string_array(&mut env, &["", ""]);
    };
    let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
    state.vi_telex.backspace_in_place();
    let composed = state.vi_telex.composed_text();
    let raw = state.vi_telex.raw_buffer();
    new_string_array(&mut env, &[composed, raw])
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeViRebuild(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    existing_word: JString,
) -> jobjectArray {
    // SAFETY: the clone is only used on the panic path, after the closure (and its env) is gone.
    let mut guard_env = unsafe { env.unsafe_clone() };
    ffi_guard_string_array(&mut guard_env, move || {
    let Some(arc) = get_handle(handle) else {
        return new_string_array(&mut env, &["", ""]);
    };
    let word = read_jstring(&mut env, &existing_word);
    let res = {
        let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
        state.vi_telex.rebuild_from_text(&word)
    };
    new_string_array(&mut env, &[&res.composed, &res.raw])
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeViCommitWord(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jstring {
    // SAFETY: the clone is only used on the panic path, after the closure (and its env) is gone.
    let mut guard_env = unsafe { env.unsafe_clone() };
    ffi_guard_empty_string(&mut guard_env, move || {
    let Some(arc) = get_handle(handle) else {
        return new_jstring_or_null(&env, "");
    };
    let committed = {
        let mut guard = arc.write().unwrap_or_else(|e| e.into_inner());
        let state = &mut *guard;
        state.vi_telex.commit_word_with_en_fst(Some(&state.en_fst))
    };
    new_jstring_or_null(&env, &committed)
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeViReset(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    ffi_guard(move || {
    if let Some(arc) = get_handle(handle) {
        let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
        state.vi_telex.reset();
    }
})
}

// ============================================================================
// Korean 2-beolsik Hangul
// ============================================================================

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeKoConfig(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    double_tap_tense: jboolean,
    hanja_enabled: jboolean,
) {
    ffi_guard(move || {
    let Some(arc) = get_handle(handle) else {
        return;
    };
    let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
    state.set_ko_config(double_tap_tense != JNI_FALSE, hanja_enabled != JNI_FALSE);
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeSuggestHanja(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    hangul: JString,
    limit: jint,
) -> jobjectArray {
    // SAFETY: the clone is only used on the panic path, after the closure (and its env) is gone.
    let mut guard_env = unsafe { env.unsafe_clone() };
    ffi_guard_string_array(&mut guard_env, move || {
    let Some(arc) = get_handle(handle) else {
        return new_string_array(&mut env, &[]);
    };
    let max_items = clamp_limit(limit);
    let hangul_str = read_jstring(&mut env, &hangul);
    let results = {
        let state = arc.read().unwrap_or_else(|e| e.into_inner());
        state.suggest_hanja(&hangul_str, max_items)
    };
    let refs: Vec<&str> = results.iter().map(String::as_str).collect();
    new_string_array(&mut env, &refs)
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeKoPush(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    ch: jchar,
) -> jobjectArray {
    // SAFETY: the clone is only used on the panic path, after the closure (and its env) is gone.
    let mut guard_env = unsafe { env.unsafe_clone() };
    ffi_guard_string_array(&mut guard_env, move || {
    let Some(arc) = get_handle(handle) else {
        return new_string_array(&mut env, &["", "", ""]);
    };
    let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
    if let Some(c) = char::from_u32(ch as u32) {
        state.ko_hangul.push_char_in_place(c);
    }
    let delta = state.ko_hangul.committed_delta();
    let composing = state.ko_hangul.composing();
    let full = state.ko_hangul.full_word();
    new_string_array(&mut env, &[delta, composing, full])
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeKoBackspace(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jobjectArray {
    // SAFETY: the clone is only used on the panic path, after the closure (and its env) is gone.
    let mut guard_env = unsafe { env.unsafe_clone() };
    ffi_guard_string_array(&mut guard_env, move || {
    let Some(arc) = get_handle(handle) else {
        return new_string_array(&mut env, &["", "", "0"]);
    };
    let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
    let handled = state.ko_hangul.backspace_in_place();
    let composing = state.ko_hangul.composing();
    let full = state.ko_hangul.full_word();
    let flag = if handled { "1" } else { "0" };
    new_string_array(&mut env, &[composing, full, flag])
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeKoFlush(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jobjectArray {
    // SAFETY: the clone is only used on the panic path, after the closure (and its env) is gone.
    let mut guard_env = unsafe { env.unsafe_clone() };
    ffi_guard_string_array(&mut guard_env, move || {
    let Some(arc) = get_handle(handle) else {
        return new_string_array(&mut env, &["", ""]);
    };
    let res = {
        let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
        state.ko_hangul.flush()
    };
    new_string_array(&mut env, &[&res.flushed_tail, &res.full_word])
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeKoReset(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    ffi_guard(move || {
    if let Some(arc) = get_handle(handle) {
        let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
        state.ko_hangul.reset();
    }
})
}

// ============================================================================
// FST Suggestions & Text Replacement
// ============================================================================

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeSuggest(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lang_code: jint,
    prefix: JString,
    limit: jint,
) -> jobjectArray {
    // SAFETY: the clone is only used on the panic path, after the closure (and its env) is gone.
    let mut guard_env = unsafe { env.unsafe_clone() };
    ffi_guard_string_array(&mut guard_env, move || {
    let Some(arc) = get_handle(handle) else {
        return new_string_array(&mut env, &[]);
    };
    let max_items = clamp_limit(limit);
    let prefix_str = read_jstring(&mut env, &prefix);
    let merged = {
        let state = arc.read().unwrap_or_else(|e| e.into_inner());
        state.suggest(lang_code, &prefix_str, max_items)
    };
    let refs: Vec<&str> = merged.iter().map(String::as_str).collect();
    new_string_array(&mut env, &refs)
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeSuggestInContext(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lang_code: jint,
    prev2: JString,
    prev1: JString,
    prefix: JString,
    limit: jint,
) -> jobjectArray {
    // SAFETY: the clone is only used on the panic path, after the closure (and its env) is gone.
    let mut guard_env = unsafe { env.unsafe_clone() };
    ffi_guard_string_array(&mut guard_env, move || {
    let Some(arc) = get_handle(handle) else {
        return new_string_array(&mut env, &[]);
    };
    let max_items = clamp_limit(limit);
    let prev2_str = read_jstring(&mut env, &prev2);
    let prev1_str = read_jstring(&mut env, &prev1);
    let prefix_str = read_jstring(&mut env, &prefix);
    let merged = {
        let state = arc.read().unwrap_or_else(|e| e.into_inner());
        state.suggest_in_context(lang_code, &prev2_str, &prev1_str, &prefix_str, max_items)
    };
    let refs: Vec<&str> = merged.iter().map(String::as_str).collect();
    new_string_array(&mut env, &refs)
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeRecordCommittedContext(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lang_code: jint,
    prev2: JString,
    prev1: JString,
    word: JString,
) {
    ffi_guard(move || {
    let Some(arc) = get_handle(handle) else {
        return;
    };
    let prev2_str = read_jstring(&mut env, &prev2);
    let prev1_str = read_jstring(&mut env, &prev1);
    let word_str = read_jstring(&mut env, &word);
    let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
    state.record_committed_context(lang_code, &prev2_str, &prev1_str, &word_str);
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeBlockSuggestion(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lang_code: jint,
    word: JString,
) {
    ffi_guard(move || {
    let Some(arc) = get_handle(handle) else {
        return;
    };
    let word_str = read_jstring(&mut env, &word);
    let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
    state.block_suggestion(lang_code, &word_str);
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeListBlockedSuggestions(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lang_code: jint,
) -> jobjectArray {
    // SAFETY: the clone is only used on the panic path, after the closure (and its env) is gone.
    let mut guard_env = unsafe { env.unsafe_clone() };
    ffi_guard_string_array(&mut guard_env, move || {
    let Some(arc) = get_handle(handle) else {
        return new_string_array(&mut env, &[]);
    };
    let blocked = {
        let state = arc.read().unwrap_or_else(|e| e.into_inner());
        state.list_blocked_suggestions(lang_code)
    };
    let refs: Vec<&str> = blocked.iter().map(String::as_str).collect();
    new_string_array(&mut env, &refs)
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeUnblockSuggestion(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lang_code: jint,
    word: JString,
) -> jboolean {
    ffi_guard(move || {
    let Some(arc) = get_handle(handle) else {
        return JNI_FALSE;
    };
    let word_str = read_jstring(&mut env, &word);
    let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
    if state.unblock_suggestion(lang_code, &word_str) {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeSetBilingualEnVi(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    enabled: jboolean,
) {
    ffi_guard(move || {
    let Some(arc) = get_handle(handle) else {
        return;
    };
    let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
    state.set_bilingual_en_vi(enabled != JNI_FALSE);
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativePredictNext(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lang_code: jint,
    prev2: JString,
    prev1: JString,
    limit: jint,
) -> jobjectArray {
    // SAFETY: the clone is only used on the panic path, after the closure (and its env) is gone.
    let mut guard_env = unsafe { env.unsafe_clone() };
    ffi_guard_string_array(&mut guard_env, move || {
    let Some(arc) = get_handle(handle) else {
        return new_string_array(&mut env, &[]);
    };
    let max_items = clamp_limit(limit);
    let prev2_str = read_jstring(&mut env, &prev2);
    let prev1_str = read_jstring(&mut env, &prev1);
    let predicted = {
        let state = arc.read().unwrap_or_else(|e| e.into_inner());
        state.predict_next(lang_code, &prev2_str, &prev1_str, max_items)
    };
    let refs: Vec<&str> = predicted.iter().map(String::as_str).collect();
    new_string_array(&mut env, &refs)
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeRecordCommittedWord(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lang_code: jint,
    prev_word: JString,
    word: JString,
) {
    ffi_guard(move || {
    let Some(arc) = get_handle(handle) else {
        return;
    };
    let prev_str = read_jstring(&mut env, &prev_word);
    let word_str = read_jstring(&mut env, &word);
    let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
    state.record_committed_word(lang_code, &prev_str, &word_str);
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeSyncShortcuts(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    json: JString,
) {
    ffi_guard(move || {
    let Some(arc) = get_handle(handle) else {
        return;
    };
    let json_str = read_jstring(&mut env, &json);
    let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
    let _ = state.text_replacement.sync_from_json(&json_str);
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeIsKnownWord(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lang_code: jint,
    word: JString,
) -> jboolean {
    ffi_guard(move || {
    let Some(arc) = get_handle(handle) else {
        return JNI_FALSE;
    };
    let word_str = read_jstring(&mut env, &word);
    let state = arc.read().unwrap_or_else(|e| e.into_inner());
    if state.is_known_word(lang_code, &word_str) {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeMatchShortcut(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    raw: JString,
    composed: JString,
    trigger_is_boundary: jboolean,
    active_lang: JString,
) -> jstring {
    ffi_guard_null(move || {
    let Some(arc) = get_handle(handle) else {
        return JObject::null().into_raw();
    };
    let raw_str = read_jstring(&mut env, &raw);
    let composed_str = read_jstring(&mut env, &composed);
    let active_lang_str = read_jstring(&mut env, &active_lang);
    let state = arc.read().unwrap_or_else(|e| e.into_inner());
    match state.text_replacement.match_shortcut_for_lang(
        &raw_str,
        &composed_str,
        trigger_is_boundary != JNI_FALSE,
        &active_lang_str,
    ) {
        Some(phrase) => new_jstring_or_null(&env, phrase),
        None => JObject::null().into_raw(),
    }
})
}

#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeMatchShortcutBilateral(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lang_code: jint,
    raw: JString,
    composed: JString,
    before_cursor: JString,
    after_cursor: JString,
    trigger_is_boundary: jboolean,
) -> jstring {
    ffi_guard_null(move || {
    let Some(arc) = get_handle(handle) else {
        return JObject::null().into_raw();
    };
    let raw_str = read_jstring(&mut env, &raw);
    let composed_str = read_jstring(&mut env, &composed);
    let before_str = read_jstring(&mut env, &before_cursor);
    let after_str = read_jstring(&mut env, &after_cursor);
    let state = arc.read().unwrap_or_else(|e| e.into_inner());
    match state.match_shortcut_bilateral(
        lang_code,
        &raw_str,
        &composed_str,
        &before_str,
        &after_str,
        trigger_is_boundary != JNI_FALSE,
    ) {
        Some(phrase) => new_jstring_or_null(&env, phrase),
        None => JObject::null().into_raw(),
    }
})
}

#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeAutocorrectWord(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lang_code: jint,
    prev2: JString,
    prev1: JString,
    typed_word: JString,
    raw_word: JString,
    touch_x: JFloatArray,
    touch_y: JFloatArray,
) -> jstring {
    ffi_guard_null(move || {
    let Some(arc) = get_handle(handle) else {
        return JObject::null().into_raw();
    };
    let prev2_str = read_jstring(&mut env, &prev2);
    let prev1_str = read_jstring(&mut env, &prev1);
    let typed_str = read_jstring(&mut env, &typed_word);
    let raw_str = read_jstring(&mut env, &raw_word);

    let mut tx_buf = [0f32; 64];
    let mut ty_buf = [0f32; 64];
    let mut n_touches = 0usize;

    if !touch_x.is_null() && !touch_y.is_null() {
        match env.get_array_length(&touch_x) {
            Ok(lx) => match env.get_array_length(&touch_y) {
                Ok(ly) => {
                    let n = lx.min(ly).clamp(0, 64) as usize;
                    if n > 0 {
                        if env.get_float_array_region(&touch_x, 0, &mut tx_buf[..n]).is_ok()
                            && env.get_float_array_region(&touch_y, 0, &mut ty_buf[..n]).is_ok()
                        {
                            n_touches = n;
                        } else {
                            let _ = env.exception_clear();
                        }
                    }
                }
                Err(_) => {
                    let _ = env.exception_clear();
                }
            },
            Err(_) => {
                let _ = env.exception_clear();
            }
        }
    }

    let corrected = {
        let state = arc.read().unwrap_or_else(|e| e.into_inner());
        state.autocorrect_word(
            lang_code,
            &prev2_str,
            &prev1_str,
            &typed_str,
            &raw_str,
            &tx_buf[..n_touches],
            &ty_buf[..n_touches],
        )
    };
    match corrected {
        Some(corrected) => new_jstring_or_null(&env, &corrected),
        None => JObject::null().into_raw(),
    }
})
}

/// Uniformly resamples a touch trajectory down to at most `max_points`, always keeping the first
/// and the last point (start/end key anchors). Shorter trajectories are returned unchanged.
fn resample_glide_points(xs: &[f32], ys: &[f32], max_points: usize) -> (Vec<f32>, Vec<f32>) {
    let n = xs.len().min(ys.len());
    if n <= max_points || max_points < 2 {
        return (xs[..n].to_vec(), ys[..n].to_vec());
    }
    let mut out_x = Vec::with_capacity(max_points);
    let mut out_y = Vec::with_capacity(max_points);
    let span = (n - 1) as f64;
    let steps = (max_points - 1) as f64;
    for k in 0..max_points {
        let idx = ((k as f64) * span / steps).round() as usize;
        let idx = idx.min(n - 1);
        out_x.push(xs[idx]);
        out_y.push(ys[idx]);
    }
    (out_x, out_y)
}

fn decode_glide_jni(
    mut env: JNIEnv,
    handle: jlong,
    lang_code: jint,
    prev1: &str,
    xs: JFloatArray,
    ys: JFloatArray,
    max_items: jint,
) -> jobjectArray {
    let Some(arc) = get_handle(handle) else {
        return new_string_array(&mut env, &[]);
    };
    let max_items = clamp_limit(max_items);
    if xs.is_null() || ys.is_null() || max_items == 0 {
        return new_string_array(&mut env, &[]);
    }
    let Ok(lx) = env.get_array_length(&xs) else {
        let _ = env.exception_clear();
        return new_string_array(&mut env, &[]);
    };
    let Ok(ly) = env.get_array_length(&ys) else {
        let _ = env.exception_clear();
        return new_string_array(&mut env, &[]);
    };
    let total = lx.min(ly).max(0) as usize;
    if total < 2 {
        return new_string_array(&mut env, &[]);
    }
    // Copy the trajectory (bounded); if the JVM sent more than the memory guard, keep the
    // head and always the true final point so the end key survives.
    let read_n = total.min(MAX_GLIDE_INPUT_POINTS);
    let mut xs_vec = vec![0f32; read_n];
    let mut ys_vec = vec![0f32; read_n];
    if env.get_float_array_region(&xs, 0, &mut xs_vec).is_err()
        || env.get_float_array_region(&ys, 0, &mut ys_vec).is_err()
    {
        let _ = env.exception_clear();
        return new_string_array(&mut env, &[]);
    }
    if total > read_n {
        let mut last_x = [0f32; 1];
        let mut last_y = [0f32; 1];
        let last = (total - 1) as i32;
        if env.get_float_array_region(&xs, last, &mut last_x).is_err()
            || env.get_float_array_region(&ys, last, &mut last_y).is_err()
        {
            let _ = env.exception_clear();
            return new_string_array(&mut env, &[]);
        }
        xs_vec[read_n - 1] = last_x[0];
        ys_vec[read_n - 1] = last_y[0];
    }
    let (xs_vec, ys_vec) = resample_glide_points(&xs_vec, &ys_vec, MAX_GLIDE_TOUCH_POINTS);

    let decoded = {
        let state = arc.read().unwrap_or_else(|e| e.into_inner());
        state.decode_glide_in_context(lang_code, prev1, &xs_vec, &ys_vec, max_items)
    };
    let refs: Vec<&str> = decoded.iter().map(String::as_str).collect();
    new_string_array(&mut env, &refs)
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeDecodeGlide(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lang_code: jint,
    xs: JFloatArray,
    ys: JFloatArray,
    max_items: jint,
) -> jobjectArray {
    // SAFETY: the clone is only used on the panic path, after the closure (and its env) is gone.
    let mut guard_env = unsafe { env.unsafe_clone() };
    ffi_guard_string_array(&mut guard_env, move || {
    decode_glide_jni(env, handle, lang_code, "", xs, ys, max_items)
})
}

#[no_mangle]
pub extern "system" fn Java_com_jboard_keyboard_core_JboardCore_nativeDecodeGlideInContext(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lang_code: jint,
    prev1: JString,
    xs: JFloatArray,
    ys: JFloatArray,
    max_items: jint,
) -> jobjectArray {
    // SAFETY: the clone is only used on the panic path, after the closure (and its env) is gone.
    let mut guard_env = unsafe { env.unsafe_clone() };
    ffi_guard_string_array(&mut guard_env, move || {
    let prev1_str = read_jstring(&mut env, &prev1);
    decode_glide_jni(env, handle, lang_code, &prev1_str, xs, ys, max_items)
})
}

// ---------------------------------------------------------------------------------------------
// FFI panic guard: a panic must never unwind into the JVM (UB) nor abort the whole IME process.
// Every exported `Java_*` entry point runs its body inside `catch_unwind` and returns a safe
// fallback (0 / false / void / empty String[] / "" / null) instead. Requires `panic = "unwind"`.
// ---------------------------------------------------------------------------------------------

fn ffi_guard<R: Default>(f: impl FnOnce() -> R) -> R {
    std::panic::catch_unwind(std::panic::AssertUnwindSafe(f)).unwrap_or_default()
}

fn ffi_guard_null(f: impl FnOnce() -> jni::sys::jobject) -> jni::sys::jobject {
    std::panic::catch_unwind(std::panic::AssertUnwindSafe(f)).unwrap_or(std::ptr::null_mut())
}

fn ffi_guard_string_array(
    env: &mut JNIEnv,
    f: impl FnOnce() -> jobjectArray,
) -> jobjectArray {
    match std::panic::catch_unwind(std::panic::AssertUnwindSafe(f)) {
        Ok(v) => v,
        Err(_) => {
            let _ = env.exception_clear();
            new_string_array(env, &[])
        }
    }
}

fn ffi_guard_empty_string(env: &mut JNIEnv, f: impl FnOnce() -> jstring) -> jstring {
    match std::panic::catch_unwind(std::panic::AssertUnwindSafe(f)) {
        Ok(v) => v,
        Err(_) => {
            let _ = env.exception_clear();
            new_jstring_or_null(env, "")
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ffi_guard_returns_default_instead_of_propagating_panic() {
        let v: jlong = ffi_guard(|| -> jlong { panic!("simulated core panic") });
        assert_eq!(v, 0);
        let b: jboolean = ffi_guard(|| -> jboolean { panic!("simulated core panic") });
        assert_eq!(b, 0);
        let unit: () = ffi_guard(|| panic!("simulated core panic"));
        assert_eq!(unit, ());
        let p = ffi_guard_null(|| -> jni::sys::jobject { panic!("simulated core panic") });
        assert!(p.is_null());
        // Normal path is untouched.
        assert_eq!(ffi_guard(|| 42i64), 42);
    }

    #[test]
    fn resample_glide_points_keeps_short_paths_unchanged() {
        let xs: Vec<f32> = (0..10).map(|i| i as f32).collect();
        let ys: Vec<f32> = (0..10).map(|i| (i * 2) as f32).collect();
        let (rx, ry) = resample_glide_points(&xs, &ys, MAX_GLIDE_TOUCH_POINTS);
        assert_eq!(rx, xs);
        assert_eq!(ry, ys);
    }

    #[test]
    fn resample_glide_points_preserves_end_key_of_long_swipe() {
        // 1000-point swipe: the old JNI clamp kept only points 0..255 and dropped the end key.
        let xs: Vec<f32> = (0..1000).map(|i| i as f32).collect();
        let ys: Vec<f32> = (0..1000).map(|i| 1000.0 - i as f32).collect();
        let (rx, ry) = resample_glide_points(&xs, &ys, MAX_GLIDE_TOUCH_POINTS);
        assert_eq!(rx.len(), MAX_GLIDE_TOUCH_POINTS);
        assert_eq!(ry.len(), MAX_GLIDE_TOUCH_POINTS);
        assert_eq!(rx[0], 0.0);
        assert_eq!(*rx.last().unwrap(), 999.0);
        assert_eq!(*ry.last().unwrap(), 1.0);
        assert!(rx.windows(2).all(|w| w[0] <= w[1]), "resampling must stay monotonic");
        // Points are spread over the whole path, not bunched at the start.
        assert!(rx[MAX_GLIDE_TOUCH_POINTS / 2] > 400.0 && rx[MAX_GLIDE_TOUCH_POINTS / 2] < 600.0);
    }
    use std::sync::Barrier;
    use std::thread;
    use std::time::{SystemTime, UNIX_EPOCH};

    fn make_empty_state(state_dir: PathBuf) -> JboardCoreState {
        JboardCoreState {
            en_fst: LexiconFst::empty(),
            vi_fst: LexiconFst::empty(),
            ko_fst: LexiconFst::empty(),
            vi_folded_fst: LexiconFst::empty(),
            ko_jamo_fst: LexiconFst::empty(),
            vi_ngram_fst: LexiconFst::empty(),
            ko_ngram_fst: LexiconFst::empty(),
            en_ngram_fst: LexiconFst::empty(),
            en_misspellings_fst: LexiconFst::empty(),
            ko_spacing_fst: LexiconFst::empty(),
            ko_hanja_fst: LexiconFst::empty(),
            personal_ngrams: PersonalNgramStore::new(),
            spatial: SpatialModel::new(),
            vi_telex: ViTelexEngine::new(),
            ko_hangul: KoHangulEngine::new(),
            text_replacement: TextReplacementEngine::new(),
            state_dir,
            bilingual_en_vi: false,
            ko_hanja_enabled: true,
            ko_double_tap_tense: false,
        }
    }

    fn unique_temp_dir(label: &str) -> PathBuf {
        static COUNTER: AtomicU64 = AtomicU64::new(0);
        let nanos = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default()
            .as_nanos();
        let seq = COUNTER.fetch_add(1, Ordering::Relaxed);
        let dir = std::env::temp_dir().join(format!(
            "jboard_jni_test_{}_{}_{}_{}",
            label,
            std::process::id(),
            nanos,
            seq
        ));
        let _ = std::fs::create_dir_all(&dir);
        dir
    }

    #[test]
    fn test_handle_registry_create_and_lookup() {
        let h1 = register_handle(make_empty_state(PathBuf::new()));
        let h2 = register_handle(make_empty_state(PathBuf::new()));
        assert!(h1 > 0);
        assert!(h2 > 0);
        assert_ne!(h1, h2);
        assert!(get_handle(h1).is_some());
        assert!(get_handle(h2).is_some());

        assert!(remove_handle(h1).is_some());
        assert!(remove_handle(h2).is_some());
    }

    #[test]
    fn test_handle_registry_invalid_and_forged_handles() {
        for bad in [0, -1, i64::MIN, i64::MAX, 0x0123_4567_89ab_cdef_i64] {
            assert!(get_handle(bad).is_none());
            assert!(remove_handle(bad).is_none());
        }
    }

    #[test]
    fn test_handle_registry_double_destroy_and_inflight_arc() {
        let handle = register_handle(make_empty_state(PathBuf::new()));
        let inflight = get_handle(handle).expect("handle should exist");

        // First destroy removes the entry from the registry.
        assert!(remove_handle(handle).is_some());
        assert!(get_handle(handle).is_none());

        // Second destroy is a harmless no-op (no double-free).
        assert!(remove_handle(handle).is_none());

        // In-flight Arc clone remains completely valid until dropped.
        {
            let mut guard = inflight.write().unwrap_or_else(|e| e.into_inner());
            guard.set_bilingual_en_vi(true);
            assert!(guard.bilingual_en_vi);
        }
        drop(inflight);
    }

    #[test]
    fn test_handle_registry_concurrent_read_write_and_destroy() {
        let handle = register_handle(make_empty_state(PathBuf::new()));
        let readers = 4;
        let writers = 2;
        let barrier = Arc::new(Barrier::new(readers + writers + 1));
        let mut threads = Vec::with_capacity(readers + writers);

        for _ in 0..readers {
            let b = Arc::clone(&barrier);
            threads.push(thread::spawn(move || {
                b.wait();
                for _ in 0..200 {
                    if let Some(arc) = get_handle(handle) {
                        let guard = arc.read().unwrap_or_else(|e| e.into_inner());
                        let _ = guard.bilingual_en_vi;
                        let _ = guard.suggest(LANG_EN, "he", 4);
                        let _ = guard.predict_next(LANG_EN, "", "hello", 4);
                    } else {
                        break;
                    }
                }
            }));
        }

        for w in 0..writers {
            let b = Arc::clone(&barrier);
            threads.push(thread::spawn(move || {
                b.wait();
                for i in 0..200 {
                    if let Some(arc) = get_handle(handle) {
                        let mut guard = arc.write().unwrap_or_else(|e| e.into_inner());
                        guard.set_bilingual_en_vi((i + w) % 2 == 0);
                        guard.vi_telex.push_char_in_place('w');
                        if i % 5 == 0 {
                            guard.vi_telex.reset();
                        }
                    } else {
                        break;
                    }
                }
            }));
        }

        // Release all workers concurrently, then destroy the handle mid-flight.
        barrier.wait();
        for _ in 0..20 {
            thread::yield_now();
        }
        assert!(remove_handle(handle).is_some());
        assert!(remove_handle(handle).is_none());

        for t in threads {
            t.join().expect("worker thread must not panic");
        }
        assert!(get_handle(handle).is_none());
    }

    #[test]
    fn test_reload_personal_ngrams_round_trip() {
        let dir = unique_temp_dir("reload_ngrams");
        let file_path = dir.join(PERSONAL_BIGRAMS_FILE);

        // 1. Writer state persists a learned bigram to disk on flush/drop.
        {
            let mut writer = make_empty_state(dir.clone());
            writer.record_committed_word(LANG_EN, "hello", "world");
            writer.record_committed_word(LANG_EN, "hello", "world");
        }
        assert!(file_path.exists());

        // 2. Reader state starts empty, then reloads via the handle registry.
        let handle = register_handle(make_empty_state(dir.clone()));
        {
            let arc = get_handle(handle).unwrap();
            let state = arc.read().unwrap_or_else(|e| e.into_inner());
            assert!(!state
                .predict_next(LANG_EN, "", "hello", 5)
                .iter()
                .any(|w| w == "world"));
        }
        {
            let arc = get_handle(handle).unwrap();
            let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
            state.reload_personal_ngrams().expect("reload should succeed");
            assert!(state
                .predict_next(LANG_EN, "", "hello", 5)
                .iter()
                .any(|w| w == "world"));
        }

        // 3. Corrupt file returns Err and preserves existing in-memory data.
        std::fs::write(&file_path, "{not valid json").expect("write corrupt file");
        {
            let arc = get_handle(handle).unwrap();
            let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
            assert!(state.reload_personal_ngrams().is_err());
            assert!(state
                .predict_next(LANG_EN, "", "hello", 5)
                .iter()
                .any(|w| w == "world"));
        }

        // 4. Missing file clears in-memory personal n-grams and returns Ok(()).
        std::fs::remove_file(&file_path).expect("remove file");
        {
            let arc = get_handle(handle).unwrap();
            let mut state = arc.write().unwrap_or_else(|e| e.into_inner());
            state
                .reload_personal_ngrams()
                .expect("missing file should clear cleanly");
            assert!(state.personal_ngrams.is_empty());
        }

        // 5. Empty state_dir clears in-memory state cleanly without touching CWD.
        let mut ephemeral = make_empty_state(PathBuf::new());
        ephemeral.record_committed_word(LANG_EN, "foo", "bar");
        assert!(!ephemeral.personal_ngrams.is_empty());
        ephemeral.reload_personal_ngrams().expect("empty dir clears cleanly");
        assert!(ephemeral.personal_ngrams.is_empty());

        let _ = remove_handle(handle);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn test_limit_clamping_and_saturating_math() {
        assert_eq!(clamp_limit(-100), 0);
        assert_eq!(clamp_limit(0), 0);
        assert_eq!(clamp_limit(10), 10);
        assert_eq!(clamp_limit(128), 128);
        assert_eq!(clamp_limit(i32::MAX), 128);

        let state = make_empty_state(PathBuf::new());
        assert!(state.suggest(LANG_EN, "a", usize::MAX).is_empty());
        assert!(state
            .suggest_in_context(LANG_EN, "a", "b", "c", usize::MAX)
            .is_empty());
        assert!(state.predict_next(LANG_EN, "a", "b", usize::MAX).is_empty());
        assert!(state
            .decode_glide(LANG_EN, &[0.0, 1.0], &[0.0, 1.0], usize::MAX)
            .is_empty());
    }

    #[test]
    fn test_debounced_persistence_flushes_on_drop_block_and_background_batch() {
        let dir = unique_temp_dir("debounce_persist");
        let file_path = dir.join(PERSONAL_BIGRAMS_FILE);

        // Single commit is debounced (not synchronously written yet), then flushed on Drop.
        {
            let mut state = make_empty_state(dir.clone());
            state.record_committed_word(LANG_EN, "good", "morning");
            assert!(!file_path.exists(), "single commit should be debounced");
        }
        assert!(file_path.exists(), "Drop must flush dirty personal n-grams");
        let _ = std::fs::remove_file(&file_path);

        // block_suggestion flushes immediately without waiting for Drop or debounce threshold.
        {
            let mut state = make_empty_state(dir.clone());
            state.block_suggestion(LANG_EN, "spam");
            assert!(file_path.exists(), "block_suggestion must flush immediately");
        }
        let _ = std::fs::remove_file(&file_path);

        // Batch exceeding PERSIST_DEBOUNCE_OPS triggers background mpsc write drained on Drop.
        {
            let mut state = make_empty_state(dir.clone());
            for i in 0..(PERSIST_DEBOUNCE_OPS + 2) {
                state.record_committed_word(LANG_EN, "batch", &format!("w{i}"));
            }
        }
        assert!(file_path.exists(), "batched writes must be drained on Drop");
        let mut check = PersonalNgramStore::new();
        check.load_from_file(&file_path).unwrap();
        assert_eq!(check.len(), (PERSIST_DEBOUNCE_OPS + 2) as usize);

        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn test_lq02_en_ngram_ko_config_and_suggest_hanja() {
        let mut state = make_empty_state(PathBuf::new());
        state.en_ngram_fst = LexiconFst::build_from_pairs(&[
            ("good\tmorning", 500_000),
            ("thank\tyou", 600_000),
        ])
        .unwrap();
        state.ko_hanja_fst = LexiconFst::build_from_pairs(&[
            ("한국\t韓國", 900_000),
            ("시간\t時間", 850_000),
        ])
        .unwrap();

        // ngram_for_lang(LANG_EN) returns en_ngram_fst and drives predict_next.
        assert!(state.ngram_for_lang(LANG_EN).is_some());
        let preds = state.predict_next(LANG_EN, "", "good", 3);
        assert!(
            preds.iter().any(|w| w == "morning"),
            "EN predict_next must use en_ngram_fst, got {preds:?}"
        );

        // Hanja suggestions enabled by default.
        assert!(state.ko_hanja_enabled);
        assert!(!state.ko_double_tap_tense);
        assert_eq!(state.suggest_hanja("한국", 3), vec!["韓國".to_string()]);
        assert_eq!(state.suggest_hanja("시간", 3), vec!["時間".to_string()]);

        // set_ko_config updates both ko_double_tap_tense (propagated to ko_hangul) and ko_hanja_enabled.
        state.set_ko_config(true, false);
        assert!(state.ko_double_tap_tense);
        assert!(state.ko_hangul.double_tap_tense());
        assert!(!state.ko_hanja_enabled);
        assert!(state.suggest_hanja("한국", 3).is_empty());

        // Double-tap tense active on ko_hangul: ㄱ + ㄱ -> ㄲ.
        state.ko_hangul.reset();
        state.ko_hangul.push_char_in_place('ㄱ');
        state.ko_hangul.push_char_in_place('ㄱ');
        assert_eq!(state.ko_hangul.composing(), "ㄲ");
    }

    #[test]
    fn test_is_known_word_exact_fst_personal_dict_and_bilingual() {
        let mut state = make_empty_state(PathBuf::new());
        state.en_fst = LexiconFst::build_from_pairs(&[("hello", 500_000)]).unwrap();
        state.vi_fst = LexiconFst::build_from_pairs(&[("không", 900_000)]).unwrap();
        state.ko_fst = LexiconFst::build_from_pairs(&[("안녕", 800_000)]).unwrap();
        state
            .text_replacement
            .sync_from_json(
                r#"{
                    "version": 1,
                    "shortcuts": [],
                    "personalWords": [
                        { "word": "Kapydo", "lang": "en", "freq": 255 },
                        { "word": "JboardVN", "lang": "vi", "freq": 255 }
                    ]
                }"#,
            )
            .unwrap();

        // Exact O(1) FST lookups per language (case-insensitive & trimmed).
        assert!(state.is_known_word(LANG_EN, "hello"));
        assert!(state.is_known_word(LANG_EN, "Hello"));
        assert!(state.is_known_word(LANG_VI, "không"));
        assert!(state.is_known_word(LANG_VI, "Không"));
        assert!(state.is_known_word(LANG_KO, "안녕"));

        // Personal dictionary words are recognized in their language.
        assert!(state.is_known_word(LANG_EN, "kapydo"));
        assert!(state.is_known_word(LANG_VI, "jboardvn"));
        assert!(!state.is_known_word(LANG_EN, "jboardvn"));

        // Unknown / empty words return false.
        assert!(!state.is_known_word(LANG_EN, ""));
        assert!(!state.is_known_word(LANG_EN, "   "));
        assert!(!state.is_known_word(LANG_EN, "zorblax"));
        assert!(!state.is_known_word(LANG_VI, "hello"));

        // Bilingual EN+VI recognizes EN FST & personal words in VI mode.
        state.set_bilingual_en_vi(true);
        assert!(state.is_known_word(LANG_VI, "hello"));
        assert!(state.is_known_word(LANG_VI, "kapydo"));
    }

    #[test]
    fn test_lq06_suggest_vi_compounds_wired_into_predict_next_and_suggest_in_context() {
        let mut state = make_empty_state(PathBuf::new());
        // vi.fst confirms lexicalized compounds ("bàn phím", "bàn ghế", "trà sữa", "máy lạnh").
        // Notice "bàn là" has a higher raw bigram than "bàn phím", but "bàn phím" is confirmed in vi.fst
        // so LQ-06 compound boost lifts "phím" above "là"!
        state.vi_fst = LexiconFst::build_from_pairs(&[
            ("bàn", 200_000),
            ("phím", 180_000),
            ("ghế", 150_000),
            ("bàn phím", 300_000),
            ("bàn ghế", 250_000),
            ("trà sữa", 350_000),
            ("máy lạnh", 280_000),
        ])
        .unwrap();
        state.vi_ngram_fst = LexiconFst::build_from_pairs(&[
            ("bàn\tlà", 120_000),
            ("bàn\tphím", 90_000),
            ("gõ bàn\tphím", 500_000),
            ("gõ bàn\tcờ", 600_000),
        ])
        .unwrap();

        // 1. predict_next(LANG_VI, "", "bàn") uses suggest_vi_compounds:
        //    "phím" (90k + 300k compound boost) & "ghế" (250k vi.fst backfill) beat unboosted "là" (120k)!
        let preds = state.predict_next(LANG_VI, "", "bàn", 3);
        assert_eq!(preds.first().map(String::as_str), Some("phím"));
        assert!(
            preds.iter().any(|w| w == "ghế"),
            "vi.fst-only compound backfill 'bàn ghế' must surface in predict_next, got {preds:?}"
        );

        // 2. predict_next(LANG_VI) backfills purely from vi.fst even when vi_ngram_fst has no entry.
        let tra_preds = state.predict_next(LANG_VI, "", "trà", 3);
        assert_eq!(tra_preds, vec!["sữa".to_string()]);
        let may_preds = state.predict_next(LANG_VI, "", "máy", 3);
        assert_eq!(may_preds, vec!["lạnh".to_string()]);

        // 3. True trigram context (`prev2 = "gõ"`, `prev1 = "bàn"`) stays prioritized before bigrams.
        let tri_preds = state.predict_next(LANG_VI, "gõ", "bàn", 3);
        assert_eq!(tri_preds.first().map(String::as_str), Some("cờ"));
        assert!(tri_preds.iter().any(|w| w == "phím"));

        // 4. suggest_in_context(LANG_VI) surfaces tone-folded compound continuations directly.
        let ctx_ph = state.suggest_in_context(LANG_VI, "", "bàn", "ph", 3);
        assert_eq!(ctx_ph.first().map(String::as_str), Some("phím"));
        let ctx_ghe = state.suggest_in_context(LANG_VI, "", "bàn", "ghe", 3);
        assert_eq!(ctx_ghe.first().map(String::as_str), Some("ghế"));
        let ctx_sua = state.suggest_in_context(LANG_VI, "", "trà", "sua", 3);
        assert_eq!(ctx_sua.first().map(String::as_str), Some("sữa"));
    }

    #[test]
    fn test_match_shortcut_bilateral_wired_in_jni_bridge() {
        let mut state = make_empty_state(PathBuf::new());
        state
            .text_replacement
            .sync_from_json(
                r#"{
                    "version": 1,
                    "globalInstantExpand": false,
                    "shortcuts": [
                        { "key": "k", "phrase": "không", "instant": false, "lang": "vi" },
                        { "key": "wfh", "phrase": "Work from home", "instant": false, "lang": "all" },
                        { "key": ";sig", "phrase": "Best regards", "instant": true, "lang": "all" }
                    ],
                    "personalWords": []
                }"#,
            )
            .unwrap();

        // Standalone bilateral match (works whether before_cursor includes the token or not).
        assert_eq!(
            state.match_shortcut_bilateral(LANG_VI, "k", "k", "em ", "", true),
            Some("không")
        );
        assert_eq!(
            state.match_shortcut_bilateral(LANG_VI, "k", "k", "em k", " đi", true),
            Some("không")
        );
        // Dual (raw, composed) lookup in VI Telex mode.
        assert_eq!(
            state.match_shortcut_bilateral(LANG_VI, "wfh", "ưfh", "em ưfh", "", true),
            Some("Work from home")
        );
        // Language scoping: VI-only shortcut does not expand in EN.
        assert_eq!(
            state.match_shortcut_bilateral(LANG_EN, "k", "k", "hello ", "", true),
            None
        );
        // Left-boundary rejection (200k, file.k).
        assert_eq!(
            state.match_shortcut_bilateral(LANG_VI, "k", "k", "200k", "", true),
            None
        );
        assert_eq!(
            state.match_shortcut_bilateral(LANG_VI, "k", "k", "200", "", true),
            None
        );
        // Right-boundary rejection (mid-word, domain, underscore, combining mark).
        assert_eq!(
            state.match_shortcut_bilateral(LANG_VI, "k", "k", "em k", "ết", true),
            None
        );
        assert_eq!(
            state.match_shortcut_bilateral(LANG_VI, "k", "k", "em k", ".com", true),
            None
        );
        assert_eq!(
            state.match_shortcut_bilateral(LANG_VI, "k", "k", "em k", "_id", true),
            None
        );
        assert_eq!(
            state.match_shortcut_bilateral(LANG_VI, "k", "k", "em k", "\u{0301}", true),
            None
        );
        // Instant vs boundary trigger behavior.
        assert_eq!(
            state.match_shortcut_bilateral(LANG_VI, "k", "k", "em k", "", false),
            None
        );
        assert_eq!(
            state.match_shortcut_bilateral(LANG_EN, ";sig", ";sig", "hi ;sig", "", false),
            Some("Best regards")
        );
    }
}
