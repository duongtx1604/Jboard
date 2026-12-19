//! Offline Zero-GC Glide / Swipe Path Decoder for English (`LANG_EN = 0`),
//! Vietnamese (`LANG_VI = 1`), and Korean 2-beolsik (`LANG_KO = 2`).
//!
//! Decodes a continuous touch path `(xs, ys)` against [`SpatialModel`]'s active key grid
//! into top-N candidate words using:
//! - EN: `en.fst`
//! - VI: `vi_folded.fst` -> verified against `vi.fst`
//! - KO: `ko_jamo.fst` -> verified against `ko.fst`

use crate::jni_bridge::{LANG_KO, LANG_VI};
use crate::lexicon_fst::{decompose_ko_jamo, fold_vi_ascii, LexiconFst};
use crate::personal_ngram::PersonalNgramStore;
use crate::spatial_model::SpatialModel;
use std::collections::HashSet;

/// Maximum resampled points processed per swipe gesture.
const MAX_SAMPLE_POINTS: usize = 256;
/// Maximum run-length encoded key segments kept for DP alignment.
const MAX_PATH_RUNS: usize = 40;
/// Maximum deduplicated key sequence length for candidate alignment.
const MAX_CAND_KEYS: usize = 32;

/// Immutable context for a single glide-typing decode query.
pub struct GlideContext<'a> {
    pub lang_code: i32,
    pub prev1: &'a str,
    pub spatial: &'a SpatialModel,
    pub en_fst: &'a LexiconFst,
    pub vi_fst: &'a LexiconFst,
    pub ko_fst: &'a LexiconFst,
    pub vi_folded_fst: &'a LexiconFst,
    pub ko_jamo_fst: &'a LexiconFst,
    pub en_ngram_fst: &'a LexiconFst,
    pub vi_ngram_fst: &'a LexiconFst,
    pub ko_ngram_fst: &'a LexiconFst,
    pub personal_ngrams: &'a PersonalNgramStore,
}

#[derive(Debug, Clone, Copy)]
struct KeyRun {
    ch: char,
    count: usize,
    mean_x: f64,
    mean_y: f64,
    is_pivot: bool,
}

#[derive(Debug, Clone)]
struct ScoredCandidate {
    word: String,
    score: f64,
}

/// Decodes a swipe path `(xs, ys)` into up to `max_items` ranked word candidates.
pub fn decode_glide(
    ctx: &GlideContext<'_>,
    xs: &[f32],
    ys: &[f32],
    max_items: usize,
) -> Vec<String> {
    let n_pts = xs.len().min(ys.len());
    if n_pts < 2 || max_items == 0 {
        return Vec::new();
    }

    // 1. Extract run-length encoded key sequence and detect geometric pivots (corners/dwells).
    let runs = extract_key_runs(ctx.spatial, ctx.lang_code, &xs[..n_pts], &ys[..n_pts]);
    if runs.is_empty() {
        return Vec::new();
    }

    // 2. Build candidate pool from language-specific FSTs.
    let mut raw_candidates: Vec<(String, u64)> = Vec::with_capacity(128);
    collect_glide_candidates(ctx, &runs, &mut raw_candidates);
    if raw_candidates.is_empty() {
        return Vec::new();
    }

    // 3. Score candidates with stack-allocated DP path alignment + start/end anchors + frequency
    //    + prev1 contextual bigram rescoring (static n-gram FST + personal n-grams).
    let start_key = runs[0].ch;
    let end_key = runs[runs.len() - 1].ch;
    let prev1_norm = ctx.prev1.trim().to_lowercase();
    let lang_tag = match ctx.lang_code {
        LANG_VI => "vi",
        LANG_KO => "ko",
        _ => "en",
    };
    let ngram_fst = match ctx.lang_code {
        LANG_VI => ctx.vi_ngram_fst,
        LANG_KO => ctx.ko_ngram_fst,
        _ => ctx.en_ngram_fst,
    };
    let personal_ctx = if !prev1_norm.is_empty() {
        ctx.personal_ngrams
            .predict_with_context(lang_tag, "", &prev1_norm, 24)
    } else {
        Vec::new()
    };

    let mut scored: Vec<ScoredCandidate> = Vec::with_capacity(raw_candidates.len());
    let mut bi_key = String::with_capacity(prev1_norm.len() + 32);
    let mut dedup_buf = ['\0'; MAX_CAND_KEYS];
    for (word, freq) in raw_candidates {
        let key_len = extract_dedup_key_seq(ctx.lang_code, &word, &mut dedup_buf);
        if key_len == 0 {
            continue;
        }
        let cand_keys = &dedup_buf[..key_len];

        let start_cost = ctx
            .spatial
            .substitution_cost(ctx.lang_code, cand_keys[0], start_key);
        if start_cost > 0.65 {
            continue;
        }
        let end_cost = ctx
            .spatial
            .substitution_cost(ctx.lang_code, cand_keys[key_len - 1], end_key);
        if end_cost > 0.65 {
            continue;
        }

        let align_cost = align_candidate_to_runs(ctx.spatial, ctx.lang_code, cand_keys, &runs);
        let max_align = if key_len > 10 {
            2.60 + (key_len - 10) as f64 * 0.25
        } else {
            2.60
        };
        if align_cost > max_align {
            continue;
        }

        let freq_term = ((freq as f64) + 1.0).ln();
        let word_lower = word.to_lowercase();
        let mut ctx_bonus = 0.0f64;
        if !prev1_norm.is_empty() {
            if !ngram_fst.is_empty() {
                bi_key.clear();
                bi_key.push_str(&prev1_norm);
                bi_key.push('\t');
                bi_key.push_str(&word_lower);
                if let Some(bi_weight) = ngram_fst.get(&bi_key) {
                    if bi_weight > 0 {
                        ctx_bonus += 2.2 + 0.35 * ((bi_weight as f64) + 1.0).ln();
                    }
                }
            }
            if let Some((_, cnt)) = personal_ctx.iter().find(|(w, _)| w == &word_lower) {
                ctx_bonus += 2.6 + 0.45 * ((*cnt as f64) + 1.0).ln();
            }
        }
        let uni_cnt = ctx.personal_ngrams.unigram_count(lang_tag, &word_lower);
        if uni_cnt > 0 {
            ctx_bonus += 0.45 + 0.15 * ((uni_cnt as f64) + 1.0).ln();
        }

        let score =
            freq_term * 0.45 - align_cost * 3.2 - start_cost * 3.0 - end_cost * 3.0 + ctx_bonus;
        scored.push(ScoredCandidate { word, score });
    }

    scored.sort_unstable_by(|a, b| {
        b.score
            .total_cmp(&a.score)
            .then_with(|| a.word.cmp(&b.word))
    });

    let mut out: Vec<String> = Vec::with_capacity(max_items);
    for item in scored {
        if out.len() >= max_items {
            break;
        }
        if !out.iter().any(|e| e.eq_ignore_ascii_case(&item.word)) {
            out.push(item.word);
        }
    }
    out
}

/// Resolves touch points along `(xs, ys)` to consecutive key runs and marks corner/dwell pivots.
fn extract_key_runs(spatial: &SpatialModel, lang_code: i32, xs: &[f32], ys: &[f32]) -> Vec<KeyRun> {
    let n = xs.len().min(ys.len());
    let stride = if n > MAX_SAMPLE_POINTS {
        (n + MAX_SAMPLE_POINTS - 1) / MAX_SAMPLE_POINTS
    } else {
        1
    };

    let mut runs: Vec<KeyRun> = Vec::with_capacity(MAX_PATH_RUNS);
    let mut i = 0usize;
    while i < n {
        let x = xs[i] as f64;
        let y = ys[i] as f64;
        if let Some(raw_ch) = spatial.resolve_touch(lang_code, "", x, y, false, |_| 0.5) {
            let ch = if lang_code == LANG_KO {
                raw_ch
            } else {
                raw_ch.to_lowercase().next().unwrap_or(raw_ch)
            };
            let at_cap = runs.len() >= MAX_PATH_RUNS;
            if let Some(last) = runs.last_mut() {
                if last.ch == ch {
                    let prev_cnt = last.count as f64;
                    let new_cnt = prev_cnt + 1.0;
                    last.mean_x = (last.mean_x * prev_cnt + x) / new_cnt;
                    last.mean_y = (last.mean_y * prev_cnt + y) / new_cnt;
                    last.count += 1;
                } else if !at_cap {
                    runs.push(KeyRun {
                        ch,
                        count: 1,
                        mean_x: x,
                        mean_y: y,
                        is_pivot: false,
                    });
                } else {
                    // Replace the final run so the true end_key anchor is preserved.
                    *last = KeyRun {
                        ch,
                        count: 1,
                        mean_x: x,
                        mean_y: y,
                        is_pivot: false,
                    };
                }
            } else {
                runs.push(KeyRun {
                    ch,
                    count: 1,
                    mean_x: x,
                    mean_y: y,
                    is_pivot: false,
                });
            }
        }
        if i + stride >= n && i != n - 1 {
            i = n - 1;
        } else {
            i += stride;
        }
    }

    if runs.is_empty() {
        return runs;
    }

    let len = runs.len();
    runs[0].is_pivot = true;
    runs[len - 1].is_pivot = true;

    for idx in 1..len.saturating_sub(1) {
        let vx1 = runs[idx].mean_x - runs[idx - 1].mean_x;
        let vy1 = runs[idx].mean_y - runs[idx - 1].mean_y;
        let vx2 = runs[idx + 1].mean_x - runs[idx].mean_x;
        let vy2 = runs[idx + 1].mean_y - runs[idx].mean_y;
        let norm1 = (vx1 * vx1 + vy1 * vy1).sqrt();
        let norm2 = (vx2 * vx2 + vy2 * vy2).sqrt();
        let is_corner = if norm1 > 1e-3 && norm2 > 1e-3 {
            let cos_theta = (vx1 * vx2 + vy1 * vy2) / (norm1 * norm2);
            cos_theta < 0.72
        } else {
            false
        };
        let is_dwell = runs[idx].count >= 3;
        runs[idx].is_pivot = is_corner || is_dwell;
    }

    runs
}

/// Returns up to 2 closest distinct adjacent keys to `start_key` with `substitution_cost <= 0.65`.
fn closest_adjacent_start_keys(
    spatial: &SpatialModel,
    lang_code: i32,
    start_key: char,
) -> Vec<char> {
    const LATIN_KEYS: &[char] = &[
        'a', 'b', 'c', 'd', 'e', 'f', 'g', 'h', 'i', 'j', 'k', 'l', 'm', 'n', 'o', 'p', 'q', 'r',
        's', 't', 'u', 'v', 'w', 'x', 'y', 'z',
    ];
    const KO_KEYS: &[char] = &[
        'ㅂ', 'ㅃ', 'ㅈ', 'ㅉ', 'ㄷ', 'ㄸ', 'ㄱ', 'ㄲ', 'ㅅ', 'ㅆ', 'ㅛ', 'ㅕ', 'ㅑ', 'ㅐ', 'ㅒ',
        'ㅔ', 'ㅖ', 'ㅁ', 'ㄴ', 'ㅇ', 'ㄹ', 'ㅎ', 'ㅗ', 'ㅓ', 'ㅏ', 'ㅣ', 'ㅋ', 'ㅌ', 'ㅊ', 'ㅍ',
        'ㅠ', 'ㅜ', 'ㅡ',
    ];
    let alphabet = if lang_code == LANG_KO {
        KO_KEYS
    } else {
        LATIN_KEYS
    };
    let mut scored: Vec<(char, f64)> = Vec::new();
    for &k in alphabet {
        if k == start_key {
            continue;
        }
        let cost = spatial.substitution_cost(lang_code, k, start_key);
        if cost <= 0.65 {
            scored.push((k, cost));
        }
    }
    scored.sort_unstable_by(|a, b| a.1.total_cmp(&b.1).then_with(|| a.0.cmp(&b.0)));
    scored.into_iter().take(2).map(|(k, _)| k).collect()
}

/// Queries the active language FSTs using exact pivot/path lookups plus 2-char and 1-char
/// start-key prefixes (including up to 2 closest adjacent start keys) so target words are
/// retrieved in sub-millisecond time.
fn collect_glide_candidates(
    ctx: &GlideContext<'_>,
    runs: &[KeyRun],
    out: &mut Vec<(String, u64)>,
) {
    let start_key = runs[0].ch;

    let mut path_str = String::with_capacity(runs.len() * 3);
    let mut pivot_str = String::with_capacity(runs.len() * 3);
    for r in runs {
        path_str.push(r.ch);
        if r.is_pivot {
            pivot_str.push(r.ch);
        }
    }

    // Build start key set: primary start_key + up to 2 closest adjacent keys within start_cost <= 0.65.
    let mut start_keys: Vec<char> = Vec::with_capacity(3);
    start_keys.push(start_key);
    start_keys.extend(closest_adjacent_start_keys(
        ctx.spatial,
        ctx.lang_code,
        start_key,
    ));

    // Build targeted 2-char prefixes from start keys + early keys along the swipe, plus 1-char fallbacks.
    let mut prefixes: Vec<String> = Vec::with_capacity(24);
    let mut second_chars: Vec<char> = Vec::with_capacity(6);
    for r in runs.iter().skip(1) {
        if !second_chars.contains(&r.ch) {
            second_chars.push(r.ch);
            if second_chars.len() >= 6 {
                break;
            }
        }
    }
    for &sk in &start_keys {
        for &sc in &second_chars {
            let mut p = String::with_capacity(8);
            p.push(sk);
            p.push(sc);
            if !prefixes.contains(&p) {
                prefixes.push(p);
            }
        }
        let mut p1 = String::with_capacity(4);
        p1.push(sk);
        if !prefixes.contains(&p1) {
            prefixes.push(p1);
        }
    }
    // For long swipes (>8 runs), also query 3-char prefixes from early pivot/run keys
    // so long words (e.g. "congratulations", "recommendation") aren't crowded out of 2-char top-K.
    if runs.len() >= 8 {
        let mut third_chars: Vec<char> = Vec::with_capacity(5);
        for r in runs.iter().skip(2) {
            if !third_chars.contains(&r.ch) {
                third_chars.push(r.ch);
                if third_chars.len() >= 5 {
                    break;
                }
            }
        }
        for &sc in second_chars.iter().take(3) {
            for &tc in &third_chars {
                let mut p3 = String::with_capacity(12);
                p3.push(start_key);
                p3.push(sc);
                p3.push(tc);
                if !prefixes.contains(&p3) {
                    prefixes.push(p3);
                }
            }
        }
    }

    let mut seen: HashSet<String> = HashSet::with_capacity(256);
    let mut push_unique = |word: String, freq: u64| {
        if word.is_empty() || freq == 0 {
            return;
        }
        if seen.insert(word.to_lowercase()) {
            out.push((word, freq));
        }
    };

    match ctx.lang_code {
        LANG_VI => {
            if !ctx.vi_folded_fst.is_empty() {
                for exact in [&pivot_str, &path_str] {
                    for (w, f) in ctx.vi_folded_fst.lookup_mapped_exact(exact, 24) {
                        if let Some(vf) = verify_vi_word(ctx.vi_fst, &w, f) {
                            push_unique(w, vf);
                        }
                    }
                }
                for pref in &prefixes {
                    let lim = if pref.chars().count() >= 2 { 120 } else { 180 };
                    for (w, f) in ctx.vi_folded_fst.suggest_mapped_prefix(pref, lim) {
                        if let Some(vf) = verify_vi_word(ctx.vi_fst, &w, f) {
                            push_unique(w, vf);
                        }
                    }
                }
            } else if !ctx.vi_fst.is_empty() {
                for pref in &prefixes {
                    for (w, f) in ctx.vi_fst.suggest_prefix(pref, 120) {
                        push_unique(w, f);
                    }
                }
            }
        }
        LANG_KO => {
            if !ctx.ko_jamo_fst.is_empty() {
                for exact in [&pivot_str, &path_str] {
                    for (w, f) in ctx.ko_jamo_fst.lookup_mapped_exact(exact, 24) {
                        if let Some(kf) = verify_ko_word(ctx.ko_fst, &w, f) {
                            push_unique(w, kf);
                        }
                    }
                }
                for pref in &prefixes {
                    let lim = if pref.chars().count() >= 2 { 120 } else { 180 };
                    for (w, f) in ctx.ko_jamo_fst.suggest_mapped_prefix(pref, lim) {
                        if let Some(kf) = verify_ko_word(ctx.ko_fst, &w, f) {
                            push_unique(w, kf);
                        }
                    }
                }
            } else if !ctx.ko_fst.is_empty() {
                for pref in &prefixes {
                    for (w, f) in ctx.ko_fst.suggest_prefix(pref, 120) {
                        push_unique(w, f);
                    }
                }
            }
        }
        _ => {
            if !ctx.en_fst.is_empty() {
                for exact in [&pivot_str, &path_str] {
                    if let Some(f) = ctx.en_fst.get(exact) {
                        push_unique(exact.clone(), f);
                    }
                }
                for pref in &prefixes {
                    let lim = if pref.len() >= 2 { 120 } else { 180 };
                    for (w, f) in ctx.en_fst.suggest_prefix(pref, lim) {
                        push_unique(w, f);
                    }
                }
            }
        }
    }
}

#[inline]
fn verify_vi_word(vi_fst: &LexiconFst, word: &str, fallback_freq: u64) -> Option<u64> {
    if vi_fst.is_empty() {
        Some(fallback_freq)
    } else {
        vi_fst.get(word)
    }
}

#[inline]
fn verify_ko_word(ko_fst: &LexiconFst, word: &str, fallback_freq: u64) -> Option<u64> {
    if ko_fst.is_empty() {
        Some(fallback_freq)
    } else {
        ko_fst.get(word)
    }
}

/// Extracts the deduplicated keystroke sequence for `word` into stack buffer `buf`.
/// - EN: lowercase ASCII letters
/// - VI: ASCII-folded letters (`không` -> `khong`)
/// - KO: atomic 2-beolsik Jamo (`안녕` -> `ㅇㅏㄴㅕㅇ`, compound vowels/double batchim split)
fn extract_dedup_key_seq(lang_code: i32, word: &str, buf: &mut [char; MAX_CAND_KEYS]) -> usize {
    let mut len = 0usize;
    let mut push_dedup = |ch: char| {
        if len > 0 && buf[len - 1] == ch {
            return;
        }
        if len < MAX_CAND_KEYS {
            buf[len] = ch;
            len += 1;
        }
    };

    match lang_code {
        LANG_VI => {
            let folded = fold_vi_ascii(word);
            for ch in folded.chars() {
                push_dedup(ch);
            }
        }
        LANG_KO => {
            let jamo = decompose_ko_jamo(word);
            for ch in jamo.chars() {
                let (a, b) = split_atomic_ko_jamo(ch);
                push_dedup(a);
                if let Some(second) = b {
                    push_dedup(second);
                }
            }
        }
        _ => {
            for ch in word.chars() {
                let lc = ch.to_lowercase().next().unwrap_or(ch);
                push_dedup(lc);
            }
        }
    }
    len
}

/// Stack-allocated two-row DP computing minimum ordered alignment cost of `cand_keys`
/// onto the swipe `runs` sequence (zero heap allocations).
fn align_candidate_to_runs(
    spatial: &SpatialModel,
    lang_code: i32,
    cand_keys: &[char],
    runs: &[KeyRun],
) -> f64 {
    let m = cand_keys.len();
    let n = runs.len();
    if m == 0 || n == 0 {
        return 10.0;
    }

    let mut prev = [0.0f64; MAX_PATH_RUNS + 1];
    let mut curr = [0.0f64; MAX_PATH_RUNS + 1];

    // Base row: skipping leading runs before cand_keys[0].
    prev[0] = 0.0;
    for j in 1..=n {
        let skip_pen = if runs[j - 1].is_pivot { 0.35 } else { 0.0 };
        prev[j] = prev[j - 1] + skip_pen;
    }

    for i in 1..=m {
        curr[0] = prev[0] + 1.10;
        let ck = cand_keys[i - 1];
        for j in 1..=n {
            let run = runs[j - 1];
            let sub = spatial.substitution_cost(lang_code, ck, run.ch);
            let skip_run_pen = if run.is_pivot { 0.35 } else { 0.0 };

            let c_match = prev[j - 1] + sub;
            let c_skip_run = curr[j - 1] + skip_run_pen;
            let c_skip_cand = prev[j] + 1.10;
            curr[j] = c_match.min(c_skip_run).min(c_skip_cand);
        }
        prev[..=n].copy_from_slice(&curr[..=n]);
    }

    prev[n]
}

#[inline]
fn split_atomic_ko_jamo(ch: char) -> (char, Option<char>) {
    match ch {
        'ㅘ' => ('ㅗ', Some('ㅏ')),
        'ㅙ' => ('ㅗ', Some('ㅐ')),
        'ㅚ' => ('ㅗ', Some('ㅣ')),
        'ㅝ' => ('ㅜ', Some('ㅓ')),
        'ㅞ' => ('ㅜ', Some('ㅔ')),
        'ㅟ' => ('ㅜ', Some('ㅣ')),
        'ㅢ' => ('ㅡ', Some('ㅣ')),
        'ㄳ' => ('ㄱ', Some('ㅅ')),
        'ㄵ' => ('ㄴ', Some('ㅈ')),
        'ㄶ' => ('ㄴ', Some('ㅎ')),
        'ㄺ' => ('ㄹ', Some('ㄱ')),
        'ㄻ' => ('ㄹ', Some('ㅁ')),
        'ㄼ' => ('ㄹ', Some('ㅂ')),
        'ㄽ' => ('ㄹ', Some('ㅅ')),
        'ㄾ' => ('ㄹ', Some('ㅌ')),
        'ㄿ' => ('ㄹ', Some('ㅍ')),
        'ㅀ' => ('ㄹ', Some('ㅎ')),
        'ㅄ' => ('ㅂ', Some('ㅅ')),
        other => (other, None),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::jni_bridge::LANG_EN;

    fn build_qwerty_spatial(lang_code: i32) -> (SpatialModel, Vec<(char, f32, f32)>) {
        let rows: [&[char]; 3] = [
            &['q', 'w', 'e', 'r', 't', 'y', 'u', 'i', 'o', 'p'],
            &['a', 's', 'd', 'f', 'g', 'h', 'j', 'k', 'l'],
            &['z', 'x', 'c', 'v', 'b', 'n', 'm'],
        ];
        let row_offsets = [0.0f32, 35.0, 100.0];
        let kw = 100.0f32;
        let kh = 120.0f32;

        let mut chars = Vec::new();
        let mut cx = Vec::new();
        let mut cy = Vec::new();
        let mut map = Vec::new();
        for (r, row) in rows.iter().enumerate() {
            for (c, &ch) in row.iter().enumerate() {
                let x = 50.0 + row_offsets[r] + (c as f32) * kw;
                let y = 60.0 + (r as f32) * kh;
                chars.push(ch);
                cx.push(x);
                cy.push(y);
                map.push((ch, x, y));
            }
        }
        let mut spatial = SpatialModel::new();
        spatial.update_key_grid(lang_code, &chars, &cx, &cy, kw, kh);
        (spatial, map)
    }

    fn build_ko_spatial() -> (SpatialModel, Vec<(char, f32, f32)>) {
        let rows: [&[char]; 3] = [
            &['ㅂ', 'ㅈ', 'ㄷ', 'ㄱ', 'ㅅ', 'ㅛ', 'ㅕ', 'ㅑ', 'ㅐ', 'ㅔ'],
            &['ㅁ', 'ㄴ', 'ㅇ', 'ㄹ', 'ㅎ', 'ㅗ', 'ㅓ', 'ㅏ', 'ㅣ'],
            &['ㅋ', 'ㅌ', 'ㅊ', 'ㅍ', 'ㅠ', 'ㅜ', 'ㅡ'],
        ];
        let row_offsets = [0.0f32, 35.0, 100.0];
        let kw = 100.0f32;
        let kh = 120.0f32;

        let mut chars = Vec::new();
        let mut cx = Vec::new();
        let mut cy = Vec::new();
        let mut map = Vec::new();
        for (r, row) in rows.iter().enumerate() {
            for (c, &ch) in row.iter().enumerate() {
                let x = 50.0 + row_offsets[r] + (c as f32) * kw;
                let y = 60.0 + (r as f32) * kh;
                chars.push(ch);
                cx.push(x);
                cy.push(y);
                map.push((ch, x, y));
            }
        }
        let mut spatial = SpatialModel::new();
        spatial.update_key_grid(LANG_KO, &chars, &cx, &cy, kw, kh);
        (spatial, map)
    }

    /// Generates a realistic interpolated swipe path visiting each key in `keys` in order
    /// with 6 linear samples per segment (so intermediate keys along straight lines are touched).
    fn simulate_swipe(keys: &[char], map: &[(char, f32, f32)]) -> (Vec<f32>, Vec<f32>) {
        let coords: Vec<(f32, f32)> = keys
            .iter()
            .map(|&k| {
                let (_, x, y) = map
                    .iter()
                    .find(|(ch, _, _)| *ch == k)
                    .unwrap_or_else(|| panic!("key '{k}' not in map"));
                (*x, *y)
            })
            .collect();

        let mut xs = Vec::new();
        let mut ys = Vec::new();
        let steps = 6usize;
        for w in coords.windows(2) {
            let (x0, y0) = w[0];
            let (x1, y1) = w[1];
            for s in 0..steps {
                let t = (s as f32) / (steps as f32);
                xs.push(x0 + (x1 - x0) * t);
                ys.push(y0 + (y1 - y0) * t);
            }
        }
        if let Some(&(lx, ly)) = coords.last() {
            xs.push(lx);
            ys.push(ly);
        }
        (xs, ys)
    }

    #[test]
    fn test_glide_decode_en_hello_and_world() {
        let (spatial, map) = build_qwerty_spatial(LANG_EN);
        let en_fst = LexiconFst::build_from_pairs(&[
            ("hello", 50_000),
            ("help", 45_000),
            ("hero", 12_000),
            ("world", 48_000),
            ("word", 40_000),
            ("would", 42_000),
            ("work", 35_000),
            ("home", 30_000),
        ])
        .unwrap();
        let empty = LexiconFst::empty();
        let personal = PersonalNgramStore::new();
        let ctx = GlideContext {
            lang_code: LANG_EN,
            prev1: "",
            spatial: &spatial,
            en_fst: &en_fst,
            vi_fst: &empty,
            ko_fst: &empty,
            vi_folded_fst: &empty,
            ko_jamo_fst: &empty,
            en_ngram_fst: &empty,
            vi_ngram_fst: &empty,
            ko_ngram_fst: &empty,
            personal_ngrams: &personal,
        };

        let (xs, ys) = simulate_swipe(&['h', 'e', 'l', 'o'], &map);
        let top = decode_glide(&ctx, &xs, &ys, 3);
        assert_eq!(top.first().map(String::as_str), Some("hello"));

        let (xs2, ys2) = simulate_swipe(&['w', 'o', 'r', 'l', 'd'], &map);
        let top2 = decode_glide(&ctx, &xs2, &ys2, 3);
        assert_eq!(top2.first().map(String::as_str), Some("world"));
    }

    #[test]
    fn test_glide_decode_vi_folded_to_accented_vi_fst() {
        let (spatial, map) = build_qwerty_spatial(LANG_VI);
        let vi_fst = LexiconFst::build_from_pairs(&[
            ("không", 90_000),
            ("khống", 5_000),
            ("được", 85_000),
            ("người", 88_000),
            ("tiếng", 70_000),
            ("việt", 75_000),
        ])
        .unwrap();
        let vi_folded_fst = LexiconFst::build_from_pairs(&[
            ("khong\tkhông", 90_000),
            ("khong\tkhống", 5_000),
            ("duoc\tđược", 85_000),
            ("nguoi\tngười", 88_000),
            ("tieng\ttiếng", 70_000),
            ("viet\tviệt", 75_000),
        ])
        .unwrap();
        let empty = LexiconFst::empty();
        let personal = PersonalNgramStore::new();
        let ctx = GlideContext {
            lang_code: LANG_VI,
            prev1: "",
            spatial: &spatial,
            en_fst: &empty,
            vi_fst: &vi_fst,
            ko_fst: &empty,
            vi_folded_fst: &vi_folded_fst,
            ko_jamo_fst: &empty,
            en_ngram_fst: &empty,
            vi_ngram_fst: &empty,
            ko_ngram_fst: &empty,
            personal_ngrams: &personal,
        };

        let (xs, ys) = simulate_swipe(&['k', 'h', 'o', 'n', 'g'], &map);
        let top = decode_glide(&ctx, &xs, &ys, 3);
        assert_eq!(top.first().map(String::as_str), Some("không"));

        let (xs2, ys2) = simulate_swipe(&['n', 'g', 'u', 'o', 'i'], &map);
        let top2 = decode_glide(&ctx, &xs2, &ys2, 3);
        assert_eq!(top2.first().map(String::as_str), Some("người"));

        let (xs3, ys3) = simulate_swipe(&['d', 'u', 'o', 'c'], &map);
        let top3 = decode_glide(&ctx, &xs3, &ys3, 3);
        assert_eq!(top3.first().map(String::as_str), Some("được"));
    }

    #[test]
    fn test_glide_decode_ko_2beolsik_jamo_to_ko_fst() {
        let (spatial, map) = build_ko_spatial();
        let ko_fst = LexiconFst::build_from_pairs(&[
            ("안녕", 95_000),
            ("오늘", 80_000),
            ("감사", 70_000),
            ("사랑", 85_000),
            ("한국", 75_000),
        ])
        .unwrap();
        let ko_jamo_fst = LexiconFst::build_from_pairs(&[
            ("ㅇㅏㄴㄴㅕㅇ\t안녕", 95_000),
            ("ㅇㅗㄴㅡㄹ\t오늘", 80_000),
            ("ㄱㅏㅁㅅㅏ\t감사", 70_000),
            ("ㅅㅏㄹㅏㅇ\t사랑", 85_000),
            ("ㅎㅏㄴㄱㅜㄱ\t한국", 75_000),
        ])
        .unwrap();
        let empty = LexiconFst::empty();
        let personal = PersonalNgramStore::new();
        let ctx = GlideContext {
            lang_code: LANG_KO,
            prev1: "",
            spatial: &spatial,
            en_fst: &empty,
            vi_fst: &empty,
            ko_fst: &ko_fst,
            vi_folded_fst: &empty,
            ko_jamo_fst: &ko_jamo_fst,
            en_ngram_fst: &empty,
            vi_ngram_fst: &empty,
            ko_ngram_fst: &empty,
            personal_ngrams: &personal,
        };

        // Swipe "안녕": ㅇ -> ㅏ -> ㄴ -> ㅕ -> ㅇ (double ㄴ collapses cleanly on swipe).
        let (xs, ys) = simulate_swipe(&['ㅇ', 'ㅏ', 'ㄴ', 'ㅕ', 'ㅇ'], &map);
        let top = decode_glide(&ctx, &xs, &ys, 3);
        assert_eq!(top.first().map(String::as_str), Some("안녕"));

        // Swipe "사랑": ㅅ -> ㅏ -> ㄹ -> ㅏ -> ㅇ
        let (xs2, ys2) = simulate_swipe(&['ㅅ', 'ㅏ', 'ㄹ', 'ㅏ', 'ㅇ'], &map);
        let top2 = decode_glide(&ctx, &xs2, &ys2, 3);
        assert_eq!(top2.first().map(String::as_str), Some("사랑"));

        // Swipe "오늘": ㅇ -> ㅗ -> ㄴ -> ㅡ -> ㄹ
        let (xs3, ys3) = simulate_swipe(&['ㅇ', 'ㅗ', 'ㄴ', 'ㅡ', 'ㄹ'], &map);
        let top3 = decode_glide(&ctx, &xs3, &ys3, 3);
        assert_eq!(top3.first().map(String::as_str), Some("오늘"));
    }

    #[test]
    fn test_glide_decode_edge_cases_empty_and_zero_limit() {
        let (spatial, _) = build_qwerty_spatial(LANG_EN);
        let en_fst = LexiconFst::build_from_pairs(&[("hello", 10_000)]).unwrap();
        let empty = LexiconFst::empty();
        let personal = PersonalNgramStore::new();
        let ctx = GlideContext {
            lang_code: LANG_EN,
            prev1: "",
            spatial: &spatial,
            en_fst: &en_fst,
            vi_fst: &empty,
            ko_fst: &empty,
            vi_folded_fst: &empty,
            ko_jamo_fst: &empty,
            en_ngram_fst: &empty,
            vi_ngram_fst: &empty,
            ko_ngram_fst: &empty,
            personal_ngrams: &personal,
        };

        assert!(decode_glide(&ctx, &[], &[], 3).is_empty());
        assert!(decode_glide(&ctx, &[50.0], &[60.0], 3).is_empty());
        assert!(decode_glide(&ctx, &[50.0, 150.0], &[60.0, 60.0], 0).is_empty());
    }

    #[test]
    fn test_glide_preserves_end_key_when_runs_exceed_max_path_runs() {
        let (spatial, map) = build_qwerty_spatial(LANG_EN);
        // Zig-zag across 'a' and 'l' for > MAX_PATH_RUNS distinct runs, ending on 'p'.
        let mut keys = Vec::new();
        for _ in 0..30 {
            keys.push('a');
            keys.push('s');
        }
        keys.push('p');
        let mut xs = Vec::new();
        let mut ys = Vec::new();
        for k in keys {
            let (_, x, y) = map.iter().find(|(ch, _, _)| *ch == k).unwrap();
            xs.push(*x);
            ys.push(*y);
        }
        let runs = extract_key_runs(&spatial, LANG_EN, &xs, &ys);
        assert_eq!(runs.len(), MAX_PATH_RUNS);
        assert_eq!(runs.first().unwrap().ch, 'a');
        assert_eq!(
            runs.last().unwrap().ch,
            'p',
            "final end_key anchor must be preserved when runs exceed MAX_PATH_RUNS"
        );
    }

    #[test]
    fn test_glide_queries_adjacent_start_keys_and_dedups() {
        let (spatial, map) = build_qwerty_spatial(LANG_EN);
        // Start on 'g' (adjacent to 'h', cost ~0.55 <= 0.65) and swipe 'g' -> 'e' -> 'l' -> 'o'.
        let en_fst = LexiconFst::build_from_pairs(&[("hello", 50_000)]).unwrap();
        let empty = LexiconFst::empty();
        let personal = PersonalNgramStore::new();
        let ctx = GlideContext {
            lang_code: LANG_EN,
            prev1: "",
            spatial: &spatial,
            en_fst: &en_fst,
            vi_fst: &empty,
            ko_fst: &empty,
            vi_folded_fst: &empty,
            ko_jamo_fst: &empty,
            en_ngram_fst: &empty,
            vi_ngram_fst: &empty,
            ko_ngram_fst: &empty,
            personal_ngrams: &personal,
        };
        let (xs, ys) = simulate_swipe(&['g', 'e', 'l', 'o'], &map);
        let top = decode_glide(&ctx, &xs, &ys, 3);
        assert_eq!(
            top.first().map(String::as_str),
            Some("hello"),
            "adjacent start key 'g' should still retrieve 'hello'"
        );

        // Directly call collect_glide_candidates with overlapping prefixes ("he", "h") and exact lookup
        // on EN to verify push_unique deduplicates without relying on decode_glide.
        let (xs_h, ys_h) = simulate_swipe(&['h', 'e', 'l', 'o'], &map);
        let runs_h = extract_key_runs(&spatial, LANG_EN, &xs_h, &ys_h);
        let mut raw_en = Vec::new();
        collect_glide_candidates(&ctx, &runs_h, &mut raw_en);
        assert_eq!(raw_en.len(), 1, "overlapping EN prefixes must deduplicate: {raw_en:?}");
        assert_eq!(raw_en[0].0, "hello");

        // Directly call collect_glide_candidates with mixed-case values ("Hello" and "hello") across
        // overlapping folded keys/prefixes to verify HashSet lowercase-key deduplication.
        let mut builder = fst::MapBuilder::memory();
        builder.insert(b"gelo\tHello", 100).unwrap();
        builder.insert(b"gelo\thello", 200).unwrap();
        builder.insert(b"helo\tHello", 300).unwrap();
        builder.insert(b"helo\thello", 400).unwrap();
        let vi_folded_fst = LexiconFst::from_bytes(builder.into_inner().unwrap()).unwrap();
        let (vi_spatial, vi_map) = build_qwerty_spatial(LANG_VI);
        let vi_ctx = GlideContext {
            lang_code: LANG_VI,
            prev1: "",
            spatial: &vi_spatial,
            en_fst: &empty,
            vi_fst: &empty,
            ko_fst: &empty,
            vi_folded_fst: &vi_folded_fst,
            ko_jamo_fst: &empty,
            en_ngram_fst: &empty,
            vi_ngram_fst: &empty,
            ko_ngram_fst: &empty,
            personal_ngrams: &personal,
        };
        let (xs_v, ys_v) = simulate_swipe(&['g', 'e', 'l', 'o'], &vi_map);
        let runs_v = extract_key_runs(&vi_spatial, LANG_VI, &xs_v, &ys_v);
        let mut raw_vi = Vec::new();
        collect_glide_candidates(&vi_ctx, &runs_v, &mut raw_vi);
        assert_eq!(
            raw_vi.len(),
            1,
            "mixed-case values across overlapping prefixes must deduplicate: {raw_vi:?}"
        );
        assert!(raw_vi[0].0.eq_ignore_ascii_case("hello"));
    }

    #[test]
    fn test_glide_decode_vi_contextual_bigram_rescoring_top1() {
        let (spatial, map) = build_qwerty_spatial(LANG_VI);
        // "viết" intentionally has HIGHER unigram freq than "việt" so without context
        // swiping "viet" ranks "viết" #1, while prev1="tiếng" must promote "việt" to #1.
        let vi_fst = LexiconFst::build_from_pairs(&[
            ("viết", 95_000),
            ("việt", 60_000),
            ("tiếng", 80_000),
            ("đang", 85_000),
        ])
        .unwrap();
        let vi_folded_fst = LexiconFst::build_from_pairs(&[
            ("viet\tviết", 95_000),
            ("viet\tviệt", 60_000),
        ])
        .unwrap();
        let vi_ngram_fst = LexiconFst::build_from_pairs(&[
            ("tiếng\tviệt", 500_000),
            ("đang\tviết", 500_000),
        ])
        .unwrap();
        let empty = LexiconFst::empty();
        let mut personal = PersonalNgramStore::new();
        let (xs, ys) = simulate_swipe(&['v', 'i', 'e', 't'], &map);

        // 1. No context -> higher unigram freq "viết" is Top-1.
        let ctx_no_prev = GlideContext {
            lang_code: LANG_VI,
            prev1: "",
            spatial: &spatial,
            en_fst: &empty,
            vi_fst: &vi_fst,
            ko_fst: &empty,
            vi_folded_fst: &vi_folded_fst,
            ko_jamo_fst: &empty,
            en_ngram_fst: &empty,
            vi_ngram_fst: &vi_ngram_fst,
            ko_ngram_fst: &empty,
            personal_ngrams: &personal,
        };
        assert_eq!(
            decode_glide(&ctx_no_prev, &xs, &ys, 3).first().map(String::as_str),
            Some("viết")
        );

        // 2. prev1 = "tiếng" -> vi_ngram_fst boosts "việt" to Top-1 over "viết".
        let ctx_tieng = GlideContext {
            prev1: "tiếng",
            ..ctx_no_prev
        };
        assert_eq!(
            decode_glide(&ctx_tieng, &xs, &ys, 3).first().map(String::as_str),
            Some("việt")
        );

        // 3. prev1 = "đang" -> vi_ngram_fst keeps "viết" at Top-1.
        let ctx_dang = GlideContext {
            prev1: "đang",
            ..ctx_no_prev
        };
        assert_eq!(
            decode_glide(&ctx_dang, &xs, &ys, 3).first().map(String::as_str),
            Some("viết")
        );

        // 4. Personal bigram ("học" -> "việt") promotes "việt" to Top-1 even with empty static n-grams.
        personal.record("vi", "học", "việt");
        let ctx_personal = GlideContext {
            lang_code: LANG_VI,
            prev1: "học",
            spatial: &spatial,
            en_fst: &empty,
            vi_fst: &vi_fst,
            ko_fst: &empty,
            vi_folded_fst: &vi_folded_fst,
            ko_jamo_fst: &empty,
            en_ngram_fst: &empty,
            vi_ngram_fst: &empty,
            ko_ngram_fst: &empty,
            personal_ngrams: &personal,
        };
        assert_eq!(
            decode_glide(&ctx_personal, &xs, &ys, 3).first().map(String::as_str),
            Some("việt")
        );
    }
}
