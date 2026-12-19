//! Zero-GC Spatial Autocorrect Engine for English (`LANG_EN = 0`),
//! Vietnamese Telex (`LANG_VI = 1`), and Korean 2-beolsik (`LANG_KO = 2`).
//!
//! Supports 4 error classes scored by real [`SpatialModel`] physical key geometry,
//! learned EMA touch offsets, and QWERTY / 2-beolsik adjacency fallback:
//! 1. Adjacent-key 1-1 substitution
//! 2. Adjacent transposition
//! 3. Single adjacent insertion / deletion
//! 4. Vietnamese Telex slip repair (raw keystroke replay via [`ViTelexEngine`] +
//!    folded ASCII [`LexiconFst`] lookup + exact `vi.fst` verification + n-gram re-ranking)

use crate::jni_bridge::{LANG_EN, LANG_KO, LANG_VI};
use crate::ko_hangul::KoHangulEngine;
use crate::lexicon_fst::{decompose_ko_jamo, fold_vi_ascii, LexiconFst};
use crate::personal_ngram::PersonalNgramStore;
use crate::spatial_model::SpatialModel;
use crate::text_replacement::TextReplacementEngine;
use crate::vi_telex::{ViInputMethod, ViTelexConfig, ViTelexEngine};

/// Maximum word length (in Unicode scalar values) considered for autocorrection.
const MAX_WORD_CHARS: usize = 32;
/// Maximum raw keystroke length considered for Telex replay.
const MAX_RAW_CHARS: usize = 20;
/// Maximum edit cost allowed for an autocorrect candidate to be accepted.
const MAX_EDIT_COST: f64 = 1.20;
/// Maximum candidate pool size kept in stack/small vec before final ranking.
const MAX_CANDIDATES: usize = 48;
/// Valid `vi.fst` words with frequency >= 15_000 are protected from being treated as
/// low-frequency corpus noise and will not be overwritten by 1-edit neighbors.
const VI_LOW_FREQ_NOISE_THRESHOLD: u64 = 15_000;

/// Immutable borrowed context for a single autocorrection query.
pub struct AutocorrectContext<'a> {
    pub lang_code: i32,
    pub prev2: &'a str,
    pub prev1: &'a str,
    pub typed_word: &'a str,
    pub raw_word: &'a str,
    pub touch_x: &'a [f32],
    pub touch_y: &'a [f32],
    pub en_fst: &'a LexiconFst,
    pub vi_fst: &'a LexiconFst,
    pub ko_fst: &'a LexiconFst,
    pub vi_folded_fst: &'a LexiconFst,
    pub ko_jamo_fst: &'a LexiconFst,
    pub vi_ngram_fst: &'a LexiconFst,
    pub ko_ngram_fst: &'a LexiconFst,
    pub en_ngram_fst: &'a LexiconFst,
    pub en_misspellings_fst: &'a LexiconFst,
    pub ko_spacing_fst: &'a LexiconFst,
    pub ko_hanja_fst: &'a LexiconFst,
    pub personal_ngrams: &'a PersonalNgramStore,
    pub text_replacement: &'a TextReplacementEngine,
    pub spatial: &'a SpatialModel,
    pub vi_telex_config: ViTelexConfig,
    pub bilingual_en_vi: bool,
    pub ko_hanja_enabled: bool,
    pub ko_double_tap_tense: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum Casing {
    Lower,
    Title,
}

#[derive(Debug, Clone, Copy)]
enum ViExistingGuard {
    InvalidSyllable(u64),
    LowFreqNoise(u64),
    UntonedAccented(u64),
}

#[derive(Debug, Clone)]
struct Candidate {
    word: String,
    freq: u64,
    edit_cost: f64,
    is_split: bool,
    from_en: bool,
}

/// Runs zero-GC spatial autocorrection on `ctx.typed_word`.
/// Returns `Some(corrected)` with original casing preserved when a high-confidence
/// correction is found, or `None` when guardrails apply or no valid candidate wins.
pub fn autocorrect_word(ctx: &AutocorrectContext<'_>) -> Option<String> {
    let typed = ctx.typed_word;
    if typed.is_empty() || typed != typed.trim() {
        return None;
    }

    // 1. Character-level guardrails (length, digits/symbols, ALL-CAPS, camelCase).
    let allow_vni_digits =
        ctx.lang_code == LANG_VI && ctx.vi_telex_config.input_method == ViInputMethod::Vni;
    let mut char_count = 0usize;
    let mut upper_count = 0usize;
    let mut first_is_upper = false;
    let mut has_internal_upper = false;
    let mut has_alpha = false;

    for (idx, ch) in typed.chars().enumerate() {
        let is_alpha = ch.is_alphabetic();
        let is_vni_digit = allow_vni_digits && ch.is_ascii_digit();
        if !is_alpha && !is_vni_digit {
            // Reject any word containing digits (except VNI 0..=9), underscores, hyphens, punctuation, or symbols.
            return None;
        }
        has_alpha |= is_alpha;
        let is_up = ch.is_uppercase();
        if idx == 0 {
            first_is_upper = is_up;
        } else if is_up {
            has_internal_upper = true;
        }
        if is_up {
            upper_count += 1;
        }
        char_count += 1;
        if char_count > MAX_WORD_CHARS {
            return None;
        }
    }
    if !has_alpha {
        return None;
    }

    // Strict length guardrails:
    // - NEVER correct <=2 char words in VI.
    // - NEVER correct <=1 char words in EN or KO (2-syllable KO is strictly limited
    //   to high-frequency missing-batchim repair like 안녀 -> 안녕 inside generate_ko_candidates).
    match ctx.lang_code {
        LANG_VI => {
            if char_count <= 2 {
                return None;
            }
        }
        _ => {
            if char_count <= 1 {
                return None;
            }
        }
    }

    // NEVER correct ALL-CAPS words (e.g. ASAP, NASA, TPHCM, HTML).
    if char_count >= 2 && upper_count == char_count {
        return None;
    }

    // NEVER correct camelCase / mixedCase words (e.g. myVar, gitHub, MyVar, iPhone).
    if upper_count > 0 && upper_count < char_count && (!first_is_upper || has_internal_upper) {
        return None;
    }

    let casing = if first_is_upper {
        Casing::Title
    } else {
        Casing::Lower
    };

    let lang_tag = match ctx.lang_code {
        LANG_VI => "vi",
        LANG_KO => "ko",
        _ => "en",
    };

    // NEVER correct blocked words.
    if ctx.personal_ngrams.is_blocked(lang_tag, typed) {
        return None;
    }

    let lower_typed = typed.to_lowercase();

    // NEVER correct words already learned in personal_ngrams or personal dictionary.
    if ctx.personal_ngrams.unigram_count(lang_tag, &lower_typed) > 0 {
        return None;
    }
    if is_in_personal_dict(ctx.text_replacement, lang_tag, &lower_typed) {
        return None;
    }
    if ctx.lang_code == LANG_VI && ctx.bilingual_en_vi {
        if ctx.personal_ngrams.unigram_count("en", &lower_typed) > 0 {
            return None;
        }
        if is_in_personal_dict(ctx.text_replacement, "en", &lower_typed) {
            return None;
        }
    }

    // O(1) curated English misspellings FST fast-path (`tommorow->tomorrow`, `definately->definitely`,
    // `seperate->separate`, `calender->calendar`, `accomodate->accommodate`, `occured->occurred`).
    // Runs after ALL-CAPS / camelCase / blocked / personal-dictionary guardrails.
    if (ctx.lang_code == LANG_EN || (ctx.lang_code == LANG_VI && ctx.bilingual_en_vi))
        && lower_typed.is_ascii()
        && !ctx.en_misspellings_fst.is_empty()
        && !ctx.personal_ngrams.is_blocked("en", typed)
    {
        if let Some((correction, _)) = ctx
            .en_misspellings_fst
            .lookup_mapped_exact(&lower_typed, 1)
            .into_iter()
            .next()
        {
            if correction != lower_typed
                && !ctx.personal_ngrams.is_blocked("en", &correction)
                && (lang_tag == "en" || !ctx.personal_ngrams.is_blocked(lang_tag, &correction))
            {
                return Some(apply_casing(&correction, casing));
            }
        }
    }

    // NEVER correct valid words in active FST.
    // In VI mode, web-scraped FST corpora can contain low-frequency phonotactically invalid typos
    // (e.g. "khômg", "đưọc", "ngưòi", "viêt"). Valid Vietnamese syllables (`is_valid_vi_syllable`)
    // are ALWAYS protected immediately; phonotactically invalid entries in vi.fst may only be
    // corrected to a valid Vietnamese syllable with significantly higher frequency (>= 5x).
    let active_fst = match ctx.lang_code {
        LANG_VI => ctx.vi_fst,
        LANG_KO => ctx.ko_fst,
        _ => ctx.en_fst,
    };
    if active_fst.is_empty() {
        return None;
    }
    let mut vi_engine = if ctx.lang_code == LANG_VI {
        Some(ViTelexEngine::with_config(ctx.vi_telex_config))
    } else {
        None
    };
    let mut vi_existing_guard: Option<ViExistingGuard> = None;
    if let Some(existing_freq) = active_fst.get(&lower_typed) {
        if let Some(ref mut eng) = vi_engine {
            if !is_valid_vi_syllable(eng, &lower_typed) {
                vi_existing_guard = Some(ViExistingGuard::InvalidSyllable(existing_freq));
            } else if existing_freq < VI_LOW_FREQ_NOISE_THRESHOLD {
                // Rare corpus-noise entry in vi.fst (freq < 15_000, e.g. "nau"): may only be
                // corrected to a much higher-frequency 1-edit sibling or strong bigram match.
                vi_existing_guard = Some(ViExistingGuard::LowFreqNoise(existing_freq));
            } else if existing_freq < 250_000
                && !lower_typed.is_ascii()
                && vi_word_tone(&lower_typed) == 0
                && !ctx.prev1.trim().is_empty()
                && !ctx.vi_ngram_fst.is_empty()
            {
                // Valid untoned accented Vietnamese words (e.g. "hiên", "thê", "xuôi", "trêu",
                // "nghiên") are protected unless a strong context bigram `(prev1, candidate)`
                // confirms the toned form AND `(prev1, typed)` has no context bigram support.
                vi_existing_guard = Some(ViExistingGuard::UntonedAccented(existing_freq));
            } else {
                return None;
            }
        } else if ctx.lang_code == LANG_KO
            && !ctx.ko_spacing_fst.is_empty()
            && char_count >= crate::ko_spacing::MIN_SPACING_SYLLABLES
        {
            // Unspaced Korean chat phrases (e.g. "먹고싶어", "오늘뭐해") can appear in web-scraped
            // ko.fst; delegate to ko_spacing::split_ko_phrase which strictly protects canonical
            // single words (e.g. 안녕하세요, 감사합니다) via WHOLE_WORD_PROTECTION & CORE_WORD_PROTECT_FREQ.
            if let Some(res) = crate::ko_spacing::split_ko_phrase(
                &lower_typed,
                ctx.ko_fst,
                ctx.ko_ngram_fst,
                ctx.ko_spacing_fst,
            ) {
                let any_blocked = res
                    .spaced
                    .split_whitespace()
                    .any(|tok| ctx.personal_ngrams.is_blocked("ko", tok));
                if !any_blocked {
                    return Some(res.spaced);
                }
            }
            return None;
        } else {
            return None;
        }
    }

    // NEVER correct valid English words (en.fst) when in VI mode.
    if ctx.lang_code == LANG_VI
        && lower_typed.is_ascii()
        && !ctx.en_fst.is_empty()
        && ctx.en_fst.get(&lower_typed).is_some()
    {
        return None;
    }

    // 2. Generate candidates for the active language across all 4 error classes
    //    + Context-Driven Candidate Generation (mining n-gram FST & personal habits).
    let prev1_norm = ctx.prev1.trim().to_lowercase();
    let prev2_norm = ctx.prev2.trim().to_lowercase();
    let personal_ctx = if !prev1_norm.is_empty() {
        ctx.personal_ngrams
            .predict_with_context(lang_tag, &prev2_norm, &prev1_norm, 16)
    } else {
        Vec::new()
    };
    let en_personal_ctx = if ctx.lang_code == LANG_VI && ctx.bilingual_en_vi && !prev1_norm.is_empty()
    {
        ctx.personal_ngrams
            .predict_with_context("en", &prev2_norm, &prev1_norm, 16)
    } else {
        Vec::new()
    };
    let ngram_fst = match ctx.lang_code {
        LANG_VI => Some(ctx.vi_ngram_fst),
        LANG_KO => Some(ctx.ko_ngram_fst),
        _ => Some(ctx.en_ngram_fst),
    };

    let mut candidates: Vec<Candidate> = Vec::with_capacity(24);
    match ctx.lang_code {
        LANG_VI => {
            if let Some(ref mut eng) = vi_engine {
                generate_vi_candidates(ctx, eng, &lower_typed, &mut candidates);
                if vi_existing_guard.is_none()
                    && !has_strong_single_word_vi_candidate(ctx, eng, char_count, &candidates)
                {
                    generate_vi_space_miss_candidates(ctx, eng, &lower_typed, &mut candidates);
                }
            }
            if ctx.bilingual_en_vi
                && lower_typed.is_ascii()
                && !ctx.en_fst.is_empty()
                && !ctx.personal_ngrams.is_blocked("en", typed)
            {
                generate_en_candidates_tagged(ctx, &lower_typed, &mut candidates, true);
                let best_single_en = best_strong_single_word_en_freq(ctx, &candidates);
                if best_single_en == 0
                    || (lower_typed.starts_with('i') && lower_typed.len() <= 4)
                {
                    generate_en_space_miss_candidates(
                        ctx,
                        &lower_typed,
                        &mut candidates,
                        true,
                        best_single_en,
                    );
                }
            }
        }
        LANG_KO => {
            generate_ko_candidates(ctx, &lower_typed, &mut candidates);
            // Unspaced Korean phrase fallback via ko_spacing.fst (e.g. 먹고싶어->먹고 싶어,
            // 오늘뭐해->오늘 뭐해), only when no strong single-word KO typo candidate exists.
            if !ctx.ko_spacing_fst.is_empty()
                && !candidates.iter().any(|c| {
                    !c.is_split
                        && c.edit_cost <= 0.85
                        && !ctx.personal_ngrams.is_blocked("ko", &c.word)
                })
            {
                if let Some(res) = crate::ko_spacing::split_ko_phrase(
                    &lower_typed,
                    ctx.ko_fst,
                    ctx.ko_ngram_fst,
                    ctx.ko_spacing_fst,
                ) {
                    let any_blocked = res
                        .spaced
                        .split_whitespace()
                        .any(|tok| ctx.personal_ngrams.is_blocked("ko", tok));
                    if !any_blocked {
                        push_candidate_ext(&mut candidates, &res.spaced, 800_000, 0.45, true, false);
                    }
                }
            }
        }
        _ => {
            generate_en_candidates_tagged(ctx, &lower_typed, &mut candidates, false);
            let best_single_en = best_strong_single_word_en_freq(ctx, &candidates);
            if best_single_en == 0
                || (lower_typed.starts_with('i') && lower_typed.len() <= 4)
            {
                generate_en_space_miss_candidates(
                    ctx,
                    &lower_typed,
                    &mut candidates,
                    false,
                    best_single_en,
                );
            }
        }
    }

    // Mine context-expected words from n-gram FST + personal n-grams using spatial weighted DL.
    // This leverages the full suggestion lexicon so contextually expected words within 1-2 close
    // spatial/diacritic edits are always proposed and prioritized (e.g. "tiếng viêt" -> "việt",
    // "hôm nau" -> "nay", user's custom project names after habitual preceding words).
    // Skip for 2-syllable KO to preserve strict 2-char KO guardrails.
    if !prev1_norm.is_empty() && !(ctx.lang_code == LANG_KO && char_count <= 2) {
        generate_context_candidates(
            ctx,
            active_fst,
            ngram_fst,
            &prev2_norm,
            &prev1_norm,
            &personal_ctx,
            &lower_typed,
            &mut candidates,
        );
    }

    if candidates.is_empty() {
        return None;
    }

    // 3. Score and context re-rank candidates via n-gram FST + personal_ngrams.
    let mut best_idx: Option<usize> = None;
    let mut best_score = f64::NEG_INFINITY;

    for (idx, cand) in candidates.iter().enumerate() {
        if cand.edit_cost > MAX_EDIT_COST {
            continue;
        }
        if cand.word == lower_typed {
            continue;
        }
        if ctx.personal_ngrams.is_blocked(lang_tag, &cand.word) {
            continue;
        }
        if cand.from_en && ctx.personal_ngrams.is_blocked("en", &cand.word) {
            continue;
        }
        if cand.is_split {
            if let Some((w1, w2)) = cand.word.split_once(' ') {
                let check_lang = if cand.from_en { "en" } else { lang_tag };
                if ctx.personal_ngrams.is_blocked(check_lang, w1)
                    || ctx.personal_ngrams.is_blocked(check_lang, w2)
                {
                    continue;
                }
            }
        }
        if let Some(ref mut eng) = vi_engine {
            if let Some(guard) = vi_existing_guard {
                if !matches!(guard, ViExistingGuard::InvalidSyllable(_))
                    && (cand.is_split || cand.from_en)
                {
                    continue;
                }
            }
            if !cand.from_en && !cand.is_split {
                let is_personal_habit = ctx.personal_ngrams.unigram_count(lang_tag, &cand.word) >= 2;
                if !is_personal_habit && !is_valid_vi_syllable(eng, &cand.word) {
                    continue;
                }
                if let Some(guard) = vi_existing_guard {
                    match guard {
                        ViExistingGuard::InvalidSyllable(noise_freq) => {
                            // lower_typed is phonotactically IMPOSSIBLE in Vietnamese (e.g. "chúgn", "đag",
                            // "khômg"), so any valid Vietnamese candidate strictly more frequent than the
                            // web-corpus typo entry is eligible.
                            if !is_personal_habit && cand.freq <= noise_freq {
                                continue;
                            }
                        }
                        ViExistingGuard::LowFreqNoise(existing_freq) => {
                            let typed_in_ctx = !prev1_norm.is_empty()
                                && !ctx.vi_ngram_fst.is_empty()
                                && ctx
                                    .vi_ngram_fst
                                    .get(&format!("{prev1_norm}\t{lower_typed}"))
                                    .is_some();
                            if typed_in_ctx {
                                continue;
                            }
                            let cand_in_ctx = !prev1_norm.is_empty()
                                && !ctx.vi_ngram_fst.is_empty()
                                && ctx
                                    .vi_ngram_fst
                                    .get(&format!("{prev1_norm}\t{}", cand.word))
                                    .is_some();
                            let strong_unigram_upgrade = cand.edit_cost <= 0.65
                                && cand.freq >= existing_freq.saturating_mul(5);
                            if !is_personal_habit && !strong_unigram_upgrade && !(cand_in_ctx && cand.edit_cost <= 0.85) {
                                continue;
                            }
                        }
                        ViExistingGuard::UntonedAccented(existing_freq) => {
                            if prev1_norm.is_empty() || ctx.vi_ngram_fst.is_empty() {
                                continue;
                            }
                            let typed_in_ctx = ctx
                                .vi_ngram_fst
                                .get(&format!("{prev1_norm}\t{lower_typed}"))
                                .is_some()
                                || personal_ctx.iter().any(|(w, _)| w == &lower_typed);
                            if typed_in_ctx {
                                continue;
                            }
                            let cand_ctx_weight = ctx
                                .vi_ngram_fst
                                .get(&format!("{prev1_norm}\t{}", cand.word))
                                .unwrap_or(0);
                            let vi_ref = ctx.vi_fst.get("không").unwrap_or(0);
                            let min_strong_ctx = if vi_ref >= 100_000 { 50_000 } else { 1 };
                            let freq_upgrade = if existing_freq >= 100_000 {
                                cand.freq >= existing_freq.saturating_add(150_000)
                            } else {
                                cand.freq >= existing_freq.saturating_mul(2)
                            };
                            let is_strong_ctx_tone_sibling = cand_ctx_weight >= min_strong_ctx
                                && cand.edit_cost <= 0.22
                                && freq_upgrade
                                && vi_word_tone(&cand.word) != 0
                                && is_vi_tone_only_diff(&lower_typed, &cand.word);
                            if !is_strong_ctx_tone_sibling {
                                continue;
                            }
                        }
                    }
                }
            }
        }

        let freq_term = ((cand.freq as f64) + 1.0).ln();
        let ctx_word = if cand.is_split {
            cand.word.split_once(' ').map(|(w1, _)| w1).unwrap_or(&cand.word)
        } else {
            &cand.word
        };
        let ctx_bonus = if cand.from_en && ctx.lang_code == LANG_VI {
            context_score_bonus(
                Some(ctx.en_ngram_fst),
                ctx.personal_ngrams,
                "en",
                &prev2_norm,
                &prev1_norm,
                &en_personal_ctx,
                ctx_word,
            )
        } else {
            context_score_bonus(
                ngram_fst,
                ctx.personal_ngrams,
                lang_tag,
                &prev2_norm,
                &prev1_norm,
                &personal_ctx,
                ctx_word,
            )
        };
        let score = freq_term * 1.15 - cand.edit_cost * 4.2 + ctx_bonus;

        if score > best_score {
            best_score = score;
            best_idx = Some(idx);
        }
    }

    let winner = &candidates[best_idx?].word;
    Some(apply_casing(winner, casing))
}

#[inline]
fn is_in_personal_dict(tr: &TextReplacementEngine, lang_tag: &str, lower_word: &str) -> bool {
    tr.contains_personal_word(lang_tag, lower_word)
}

#[inline]
fn apply_casing(word: &str, casing: Casing) -> String {
    match casing {
        Casing::Lower => word.to_owned(),
        Casing::Title => {
            let mut chars = word.chars();
            let Some(first) = chars.next() else {
                return String::new();
            };
            let mut out = String::with_capacity(word.len() + 2);
            for uc in first.to_uppercase() {
                out.push(uc);
            }
            out.push_str(chars.as_str());
            out
        }
    }
}

fn push_candidate(candidates: &mut Vec<Candidate>, word: &str, freq: u64, edit_cost: f64) {
    push_candidate_ext(candidates, word, freq, edit_cost, false, false);
}

fn push_candidate_ext(
    candidates: &mut Vec<Candidate>,
    word: &str,
    freq: u64,
    edit_cost: f64,
    is_split: bool,
    from_en: bool,
) {
    if edit_cost > MAX_EDIT_COST || word.is_empty() {
        return;
    }
    if let Some(existing) = candidates.iter_mut().find(|c| c.word == word) {
        if edit_cost < existing.edit_cost {
            existing.edit_cost = edit_cost;
        }
        if freq > existing.freq {
            existing.freq = freq;
        }
        existing.is_split |= is_split;
        existing.from_en |= from_en;
        return;
    }
    if candidates.len() < MAX_CANDIDATES {
        candidates.push(Candidate {
            word: word.to_owned(),
            freq,
            edit_cost,
            is_split,
            from_en,
        });
    } else if let Some((worst_i, worst)) = candidates
        .iter()
        .enumerate()
        .max_by(|(_, a), (_, b)| a.edit_cost.total_cmp(&b.edit_cost))
    {
        if edit_cost < worst.edit_cost {
            candidates[worst_i] = Candidate {
                word: word.to_owned(),
                freq,
                edit_cost,
                is_split,
                from_en,
            };
        }
    }
}

fn context_score_bonus(
    ngram_fst: Option<&LexiconFst>,
    personal: &PersonalNgramStore,
    lang_tag: &str,
    prev2: &str,
    prev1: &str,
    personal_ctx: &[(String, u32)],
    cand: &str,
) -> f64 {
    let mut bonus = 0.0f64;

    if !prev1.is_empty() {
        if let Some(nfst) = ngram_fst {
            if !nfst.is_empty() {
                if !prev2.is_empty() {
                    let tri_key = format!("{prev2} {prev1}\t{cand}");
                    if let Some(w) = nfst.get(&tri_key) {
                        bonus += 5.5 + 0.50 * ((w as f64) + 1.0).ln();
                    }
                }
                let bi_key = format!("{prev1}\t{cand}");
                if let Some(w) = nfst.get(&bi_key) {
                    bonus += 4.2 + 0.45 * ((w as f64) + 1.0).ln();
                }
            }
        }
        if let Some((_, cnt)) = personal_ctx.iter().find(|(w, _)| w == cand) {
            bonus += 4.5 + 0.60 * ((*cnt as f64) + 1.0).ln();
        }
    }

    let uni_cnt = personal.unigram_count(lang_tag, cand);
    if uni_cnt > 0 {
        bonus += 0.85 + 0.25 * ((uni_cnt as f64) + 1.0).ln();
    }

    bonus
}

/// Mines contextually expected next words from `ngram_fst` and `personal_ctx` and scores
/// them against `lower_typed` via spatial weighted Damerau-Levenshtein (plus folded VI
/// diacritic distance), bringing suggestion-grade intelligence into autocorrection.
#[allow(clippy::too_many_arguments)]
fn generate_context_candidates(
    ctx: &AutocorrectContext<'_>,
    active_fst: &LexiconFst,
    ngram_fst: Option<&LexiconFst>,
    prev2: &str,
    prev1: &str,
    personal_ctx: &[(String, u32)],
    lower_typed: &str,
    candidates: &mut Vec<Candidate>,
) {
    let typed_len = lower_typed.chars().count();
    let typed_folded = if ctx.lang_code == LANG_VI {
        fold_vi_ascii(lower_typed)
    } else {
        String::new()
    };

    let mut consider = |pred_raw: &str, personal_boost: bool| {
        let pred = pred_raw.trim().to_lowercase();
        if pred.is_empty() || pred == lower_typed {
            return;
        }
        let pred_len = pred.chars().count();
        if pred_len < 2 || pred_len.abs_diff(typed_len) > 2 {
            return;
        }
        let dist = if ctx.lang_code == LANG_VI {
            let pred_folded = fold_vi_ascii(&pred);
            let folded_dl = crate::lexicon_fst::weighted_damerau_levenshtein(
                &typed_folded,
                &pred_folded,
                |a, b| spatial_key_sub_cost(ctx.spatial, LANG_VI, a, b, None),
            );
            let dia = vi_diacritic_distance(lower_typed, &pred);
            folded_dl + dia
        } else if ctx.lang_code == LANG_KO {
            let typed_jamo = decompose_ko_jamo(lower_typed);
            let pred_jamo = decompose_ko_jamo(&pred);
            crate::lexicon_fst::weighted_damerau_levenshtein(&typed_jamo, &pred_jamo, |a, b| {
                if a == b {
                    0.0
                } else {
                    (ko_2beolsik_distance(a, b) * 0.45).min(1.0)
                }
            })
        } else {
            crate::lexicon_fst::weighted_damerau_levenshtein(lower_typed, &pred, |a, b| {
                spatial_key_sub_cost(ctx.spatial, LANG_EN, a, b, None)
            })
        };

        if dist <= 1.15 {
            let freq = active_fst
                .get(&pred)
                .unwrap_or(if personal_boost { 5_000 } else { 0 });
            if freq > 0 {
                push_candidate(candidates, &pred, freq, (dist * 0.85).min(MAX_EDIT_COST));
            }
        }
    };

    if let Some(nfst) = ngram_fst {
        if !nfst.is_empty() {
            for (word, _) in nfst.predict_ngram(prev2, prev1, 24) {
                consider(&word, false);
            }
        }
    }
    for (word, _) in personal_ctx.iter().take(12) {
        consider(word, true);
    }
}

// ============================================================================
// English Autocorrect (LANG_EN = 0)
// ============================================================================

fn generate_en_candidates_tagged(
    ctx: &AutocorrectContext<'_>,
    lower_typed: &str,
    candidates: &mut Vec<Candidate>,
    from_en_in_vi: bool,
) {
    let mut chars = ['\0'; MAX_WORD_CHARS];
    let mut m = 0usize;
    for ch in lower_typed.chars().take(MAX_WORD_CHARS) {
        chars[m] = ch;
        m += 1;
    }
    if m < 2 {
        return;
    }

    let bilingual_bias = if from_en_in_vi { 0.08 } else { 0.0 };
    let mut buf = String::with_capacity(lower_typed.len() + 4);

    // 1. Adjacent-key 1-1 substitution.
    for i in 0..m {
        let orig = chars[i];
        let touch_pt = touch_at(ctx.touch_x, ctx.touch_y, i);
        for &nb in qwerty_neighbors(orig) {
            buf.clear();
            for &c in &chars[..i] {
                buf.push(c);
            }
            buf.push(nb);
            for &c in &chars[i + 1..m] {
                buf.push(c);
            }
            if let Some(freq) = ctx.en_fst.get(&buf) {
                let cost = spatial_key_sub_cost(ctx.spatial, LANG_EN, orig, nb, touch_pt)
                    + bilingual_bias;
                push_candidate_ext(candidates, &buf, freq, cost, false, from_en_in_vi);
            }
        }
    }

    // 2. Adjacent transposition.
    for i in 0..m.saturating_sub(1) {
        if chars[i] == chars[i + 1] {
            continue;
        }
        buf.clear();
        for &c in &chars[..i] {
            buf.push(c);
        }
        buf.push(chars[i + 1]);
        buf.push(chars[i]);
        for &c in &chars[i + 2..m] {
            buf.push(c);
        }
        if let Some(freq) = ctx.en_fst.get(&buf) {
            push_candidate_ext(
                candidates,
                &buf,
                freq,
                0.50 + bilingual_bias,
                false,
                from_en_in_vi,
            );
        }
    }

    // 2b. Shifted double-letter slip (e.g. metting -> meeting, felling -> feeling, nedded -> needed).
    if m >= 4 {
        for i in 0..m.saturating_sub(1) {
            if chars[i] != chars[i + 1] {
                continue;
            }
            if i > 0 && chars[i - 1] != chars[i] {
                buf.clear();
                for &c in &chars[..i] {
                    buf.push(c);
                }
                buf.push(chars[i - 1]);
                for &c in &chars[i + 1..m] {
                    buf.push(c);
                }
                if let Some(freq) = ctx.en_fst.get(&buf) {
                    push_candidate_ext(
                        candidates,
                        &buf,
                        freq,
                        0.50 + bilingual_bias,
                        false,
                        from_en_in_vi,
                    );
                }
            }
            if i + 2 < m && chars[i + 2] != chars[i + 1] {
                buf.clear();
                for &c in &chars[..=i] {
                    buf.push(c);
                }
                buf.push(chars[i + 2]);
                for &c in &chars[i + 2..m] {
                    buf.push(c);
                }
                if let Some(freq) = ctx.en_fst.get(&buf) {
                    push_candidate_ext(
                        candidates,
                        &buf,
                        freq,
                        0.50 + bilingual_bias,
                        false,
                        from_en_in_vi,
                    );
                }
            }
        }
    }

    // 3a. Single deletion (extra typed char, e.g. helllo -> hello, thhe -> the).
    if m >= 3 {
        for i in 0..m {
            let ch = chars[i];
            let is_doubled = (i > 0 && chars[i - 1] == ch) || (i + 1 < m && chars[i + 1] == ch);
            let is_adj_neighbor = (i > 0 && is_qwerty_adjacent(chars[i - 1], ch))
                || (i + 1 < m && is_qwerty_adjacent(chars[i + 1], ch));
            let del_cost = if is_doubled {
                0.42
            } else if is_adj_neighbor {
                0.68
            } else if m >= 4 {
                0.88
            } else {
                continue;
            };
            buf.clear();
            for &c in &chars[..i] {
                buf.push(c);
            }
            for &c in &chars[i + 1..m] {
                buf.push(c);
            }
            if let Some(freq) = ctx.en_fst.get(&buf) {
                push_candidate_ext(
                    candidates,
                    &buf,
                    freq,
                    del_cost + bilingual_bias,
                    false,
                    from_en_in_vi,
                );
            }
        }
    }

    // 3b. Single insertion (missing char, e.g. helo -> hello, thnk -> think).
    if m >= 3 {
        for i in 0..=m {
            for b in b'a'..=b'z' {
                let ins_ch = b as char;
                buf.clear();
                for &c in &chars[..i] {
                    buf.push(c);
                }
                buf.push(ins_ch);
                for &c in &chars[i..m] {
                    buf.push(c);
                }
                if let Some(freq) = ctx.en_fst.get(&buf) {
                    let is_dup = (i > 0 && chars[i - 1] == ins_ch)
                        || (i < m && chars[i] == ins_ch);
                    let ins_cost = if is_dup { 0.52 } else { 0.78 };
                    push_candidate_ext(
                        candidates,
                        &buf,
                        freq,
                        ins_cost + bilingual_bias,
                        false,
                        from_en_in_vi,
                    );
                }
            }
        }
    }
}

/// Returns the highest frequency among valid, non-blocked, 1-edit single-word EN candidates
/// that exceed the high-frequency threshold, or `0` if none exists.
fn best_strong_single_word_en_freq(ctx: &AutocorrectContext<'_>, candidates: &[Candidate]) -> u64 {
    let ref_freq = ctx.en_fst.get("the").unwrap_or(0);
    let min_strong = if ref_freq >= 100_000 {
        500_000
    } else if ref_freq > 0 {
        (ref_freq / 2).max(1)
    } else {
        1
    };
    candidates
        .iter()
        .filter(|c| {
            !c.is_split
                && c.edit_cost <= 0.85
                && c.freq >= min_strong
                && !ctx.personal_ngrams.is_blocked("en", &c.word)
        })
        .map(|c| c.freq)
        .max()
        .unwrap_or(0)
}

/// Space-Miss 2-word splitting for English (`iam -> I am`, `thankyou -> thank you`,
/// `goodmorning -> good morning`, `inthe -> in the`, `onthe -> on the`).
/// Strictly verified against `en.fst`; valid single words are already returned early before this runs.
/// When `best_single_en > 0`, only a higher-frequency `"i" + word` split (like `iam -> I am`) may compete.
fn generate_en_space_miss_candidates(
    ctx: &AutocorrectContext<'_>,
    lower_typed: &str,
    candidates: &mut Vec<Candidate>,
    from_en_in_vi: bool,
    best_single_en: u64,
) {
    if !lower_typed.is_ascii() || ctx.en_fst.is_empty() {
        return;
    }
    let len = lower_typed.len();
    if !(3..=24).contains(&len) {
        return;
    }

    // Adaptive minimum unigram frequency threshold relative to top word "the" so
    // obscure accidental splits (e.g. "me"+"sage", "he"+"lo") never beat real typos.
    let ref_freq = ctx.en_fst.get("the").unwrap_or(0);
    let min_word_freq = if ref_freq >= 100_000 {
        (ref_freq / 20_000).max(50)
    } else if ref_freq >= 1_000 {
        (ref_freq / 200).max(5)
    } else {
        1
    };

    let bilingual_bias = if from_en_in_vi { 0.08 } else { 0.0 };
    let mut split_buf = String::with_capacity(len + 2);

    for k in 1..len {
        let left = &lower_typed[..k];
        let right = &lower_typed[k..];

        // 1-char guardrails: only allow real 1-letter English words ("i", "a"), never both 1-char.
        if left.len() == 1 && left != "i" && left != "a" {
            continue;
        }
        if right.len() == 1 && right != "a" && right != "i" {
            continue;
        }
        if left.len() == 1 && right.len() == 1 {
            continue;
        }

        let (Some(f1), Some(f2)) = (ctx.en_fst.get(left), ctx.en_fst.get(right)) else {
            continue;
        };
        if f1 < min_word_freq || f2 < min_word_freq {
            continue;
        }

        let pair_freq = ((f1 as f64) * (f2 as f64)).sqrt() as u64;
        if best_single_en > 0 && !(left == "i" && right.len() >= 2 && pair_freq > best_single_en) {
            continue;
        }
        // "i" + common verb/word (e.g. "iam" -> "I am") gets slightly lower cost so it beats
        // lower-frequency 1-edit neighbors like "aim"/"jam", while general splits stay at 0.62
        // so clear 1-edit single-word typos (e.g. "godo" -> "good") still win.
        let base_cost = if left == "i" && right.len() >= 2 {
            0.46
        } else {
            0.62
        };

        split_buf.clear();
        if left == "i" {
            split_buf.push('I');
        } else {
            split_buf.push_str(left);
        }
        split_buf.push(' ');
        if right == "i" {
            split_buf.push('I');
        } else {
            split_buf.push_str(right);
        }

        push_candidate_ext(
            candidates,
            &split_buf,
            pair_freq,
            base_cost + bilingual_bias,
            true,
            from_en_in_vi,
        );
    }
}

// ============================================================================
// Vietnamese Autocorrect (LANG_VI = 1)
// ============================================================================

/// Returns true if `candidates` already has a valid, non-blocked, high-frequency 1-edit
/// single-word Vietnamese candidate so Space-Miss splitting must not override it.
fn has_strong_single_word_vi_candidate(
    ctx: &AutocorrectContext<'_>,
    engine: &mut ViTelexEngine,
    typed_char_count: usize,
    candidates: &[Candidate],
) -> bool {
    let ref_freq = ctx.vi_fst.get("không").unwrap_or(0);
    let min_strong = if ref_freq >= 100_000 {
        100_000
    } else if ref_freq > 0 {
        (ref_freq / 2).max(1)
    } else {
        1
    };
    candidates.iter().any(|c| {
        !c.is_split
            && !c.from_en
            && c.edit_cost <= 0.85
            && c.word.chars().count().abs_diff(typed_char_count) <= 1
            && c.freq >= min_strong
            && !ctx.personal_ngrams.is_blocked("vi", &c.word)
            && is_valid_vi_syllable(engine, &c.word)
    })
}

#[inline]
fn vi_word_tone(word: &str) -> u8 {
    for ch in word.chars() {
        let (_, _, t) = decompose_vi_char(ch);
        if t != 0 {
            return t;
        }
    }
    0
}

/// Checks if replacing any single character in `chars` with a QWERTY neighbor yields
/// a valid Vietnamese syllable in `vi_fst`.
fn has_any_valid_vi_qwerty_sub(
    ctx: &AutocorrectContext<'_>,
    engine: &mut ViTelexEngine,
    chars: &[char],
    buf: &mut String,
) -> bool {
    let m = chars.len();
    for i in 0..m {
        let base = fold_vi_char(chars[i]);
        for &nb in qwerty_neighbors(base) {
            buf.clear();
            for &c in &chars[..i] {
                buf.push(c);
            }
            buf.push(nb);
            for &c in &chars[i + 1..m] {
                buf.push(c);
            }
            if ctx.vi_fst.get(buf).is_some() && is_valid_vi_syllable(engine, buf) {
                return true;
            }
        }
    }
    false
}

fn generate_vi_candidates(
    ctx: &AutocorrectContext<'_>,
    engine: &mut ViTelexEngine,
    lower_typed: &str,
    candidates: &mut Vec<Candidate>,
) {
    let mut chars = ['\0'; MAX_WORD_CHARS];
    let mut m = 0usize;
    for ch in lower_typed.chars().take(MAX_WORD_CHARS) {
        chars[m] = ch;
        m += 1;
    }
    if m < 3 {
        return;
    }

    let folded = fold_vi_ascii(lower_typed);
    let mut buf = String::with_capacity(lower_typed.len() + 8);

    // Fast-path (`trailing_extra_char`): accidental trailing ASCII letter on an already-valid
    // accented Vietnamese word (e.g. điệnt->điện, máyf->máy, nhắnz->nhắn, ngàya->ngày, quảa->quả).
    // Guarded so genuine 1-1 QWERTY substitutions (chàl->chào, tiếnh->tiếng, chúmg->chúng,
    // gắmg->gắng, phảu->phải) and untoned Telex tone-key slips (ngươid->người, tiênga->tiếng)
    // still flow through full candidate generation.
    if m >= 4 && chars[m - 1].is_ascii_alphabetic() {
        let last_ch = chars[m - 1];
        let last_byte = lower_typed.len() - last_ch.len_utf8();
        let prefix = &lower_typed[..last_byte];
        let prefix_is_accented = !prefix.is_ascii();
        let prefix_has_tone_or_dup =
            vi_word_tone(prefix) != 0 || fold_vi_char(chars[m - 2]) == last_ch;
        if prefix_is_accented && prefix_has_tone_or_dup {
            if let Some(prefix_freq) = ctx.vi_fst.get(prefix) {
                if is_valid_vi_syllable(engine, prefix)
                    && !has_any_valid_vi_qwerty_sub(ctx, engine, &chars[..m], &mut buf)
                {
                    push_candidate(candidates, prefix, prefix_freq, 0.15);
                    return;
                }
            }
        }
    }

    // Class 4a: Exact folded ASCII lookup via vi_folded.fst -> verify in vi.fst.
    // Catches all Telex diacritic/tone/horn/circumflex slips: đưọc->được, ngưòi->người, ngươì->người.
    if !folded.is_empty() && !ctx.vi_folded_fst.is_empty() {
        collect_vi_folded_matches(ctx, lower_typed, &folded, 0.0, candidates);
    }

    // Class 1 (surface): Adjacent-key 1-1 substitution on lower_typed.
    for i in 0..m {
        let orig = chars[i];
        let base = fold_vi_char(orig);
        let touch_pt = touch_at(ctx.touch_x, ctx.touch_y, i);
        for &nb in qwerty_neighbors(base) {
            buf.clear();
            for &c in &chars[..i] {
                buf.push(c);
            }
            buf.push(nb);
            for &c in &chars[i + 1..m] {
                buf.push(c);
            }
            if let Some(freq) = ctx.vi_fst.get(&buf) {
                let cost = spatial_key_sub_cost(ctx.spatial, LANG_VI, base, nb, touch_pt);
                push_candidate(candidates, &buf, freq, cost);
            }
        }
    }

    // Class 2 (surface): Adjacent transposition on lower_typed (e.g. khôgn->không, tiếgn->tiếng).
    for i in 0..m.saturating_sub(1) {
        if chars[i] == chars[i + 1] {
            continue;
        }
        buf.clear();
        for &c in &chars[..i] {
            buf.push(c);
        }
        buf.push(chars[i + 1]);
        buf.push(chars[i]);
        for &c in &chars[i + 2..m] {
            buf.push(c);
        }
        if let Some(freq) = ctx.vi_fst.get(&buf) {
            push_candidate(candidates, &buf, freq, 0.45);
        }
    }

    // Class 3a (surface): Single deletion on lower_typed (e.g. khônng->không, đượcc->được).
    if m >= 4 {
        for i in 0..m {
            let ch = chars[i];
            let base = fold_vi_char(ch);
            let is_doubled = (i > 0 && fold_vi_char(chars[i - 1]) == base)
                || (i + 1 < m && fold_vi_char(chars[i + 1]) == base);
            let is_adj = (i > 0 && is_qwerty_adjacent(fold_vi_char(chars[i - 1]), base))
                || (i + 1 < m && is_qwerty_adjacent(fold_vi_char(chars[i + 1]), base));
            let del_cost = if is_doubled {
                0.40
            } else if is_adj {
                0.68
            } else {
                0.88
            };
            buf.clear();
            for &c in &chars[..i] {
                buf.push(c);
            }
            for &c in &chars[i + 1..m] {
                buf.push(c);
            }
            if let Some(freq) = ctx.vi_fst.get(&buf) {
                push_candidate(candidates, &buf, freq, del_cost);
            }
        }
    }

    // Class 3b (surface): Single insertion on lower_typed (e.g. khôg->không, thàh->thành).
    for i in 0..=m {
        for &ins_ch in VI_INSERT_CHARS {
            buf.clear();
            for &c in &chars[..i] {
                buf.push(c);
            }
            buf.push(ins_ch);
            for &c in &chars[i..m] {
                buf.push(c);
            }
            if let Some(freq) = ctx.vi_fst.get(&buf) {
                let ins_cost = if i == m || i == m.saturating_sub(1) {
                    0.50
                } else {
                    0.65
                };
                push_candidate(candidates, &buf, freq, ins_cost);
            }
        }
    }

    // Class 4c: Raw Telex keystroke replay via reusable ViTelexEngine (fast ~30µs).
    let raw_lower = ctx.raw_word.trim().to_lowercase();
    if !raw_lower.is_empty()
        && raw_lower.is_ascii()
        && raw_lower.len() >= 3
        && raw_lower.len() <= MAX_RAW_CHARS
    {
        generate_vi_telex_replay_candidates(ctx, engine, &raw_lower, candidates);
    }

    // Class 4b: Folded ASCII 1-edit repair via vi_folded.fst -> verify in vi.fst.
    // Only invoked when exact folded, surface edits, and raw Telex replay have not yet
    // found a strong candidate (< 0.62), keeping hot-path latency sub-millisecond.
    let has_strong_candidate = candidates.iter().any(|c| c.edit_cost < 0.62);
    if !has_strong_candidate && !folded.is_empty() && !ctx.vi_folded_fst.is_empty() {
        let mut fchars = ['\0'; MAX_WORD_CHARS];
        let mut fm = 0usize;
        for ch in folded.chars().take(MAX_WORD_CHARS) {
            fchars[fm] = ch;
            fm += 1;
        }
        let mut fbuf = String::with_capacity(fm + 4);

        // Folded adjacent-key 1-1 substitution.
        for i in 0..fm {
            let orig = fchars[i];
            let touch_pt = touch_at(ctx.touch_x, ctx.touch_y, i);
            for &nb in qwerty_neighbors(orig) {
                fbuf.clear();
                for &c in &fchars[..i] {
                    fbuf.push(c);
                }
                fbuf.push(nb);
                for &c in &fchars[i + 1..fm] {
                    fbuf.push(c);
                }
                let base_cost = spatial_key_sub_cost(ctx.spatial, LANG_VI, orig, nb, touch_pt);
                collect_vi_folded_matches(ctx, lower_typed, &fbuf, base_cost, candidates);
            }
        }

        // Folded adjacent transposition.
        for i in 0..fm.saturating_sub(1) {
            if fchars[i] == fchars[i + 1] {
                continue;
            }
            fbuf.clear();
            for &c in &fchars[..i] {
                fbuf.push(c);
            }
            fbuf.push(fchars[i + 1]);
            fbuf.push(fchars[i]);
            for &c in &fchars[i + 2..fm] {
                fbuf.push(c);
            }
            collect_vi_folded_matches(ctx, lower_typed, &fbuf, 0.48, candidates);
        }

        // Folded single deletion (extra char).
        if fm >= 4 {
            for i in 0..fm {
                let ch = fchars[i];
                let is_doubled =
                    (i > 0 && fchars[i - 1] == ch) || (i + 1 < fm && fchars[i + 1] == ch);
                let is_adj = (i > 0 && is_qwerty_adjacent(fchars[i - 1], ch))
                    || (i + 1 < fm && is_qwerty_adjacent(fchars[i + 1], ch));
                let del_cost = if is_doubled {
                    0.42
                } else if is_adj {
                    0.65
                } else {
                    0.82
                };
                fbuf.clear();
                for &c in &fchars[..i] {
                    fbuf.push(c);
                }
                for &c in &fchars[i + 1..fm] {
                    fbuf.push(c);
                }
                collect_vi_folded_matches(ctx, lower_typed, &fbuf, del_cost, candidates);
            }
        }

        // Folded single insertion (missing char).
        for i in 0..=fm {
            for &ins_ch in VI_FOLDED_INSERT_CHARS {
                fbuf.clear();
                for &c in &fchars[..i] {
                    fbuf.push(c);
                }
                fbuf.push(ins_ch);
                for &c in &fchars[i..fm] {
                    fbuf.push(c);
                }
                collect_vi_folded_matches(ctx, lower_typed, &fbuf, 0.65, candidates);
            }
        }
    }
}

/// Space-Miss 2-word splitting for Vietnamese (`toikhong -> tôi không`, `khongco -> không có`,
/// `emdang -> em đang`, `homnay -> hôm nay`, `camon -> cảm ơn`, `duocroi -> được rồi`).
/// Strictly verifies each syllable in `vi.fst` (with phonotactic validity) AND the bigram pair
/// in `vi_ngrams.fst`. Valid single words are already returned early before this runs.
fn generate_vi_space_miss_candidates(
    ctx: &AutocorrectContext<'_>,
    engine: &mut ViTelexEngine,
    lower_typed: &str,
    candidates: &mut Vec<Candidate>,
) {
    if ctx.vi_fst.is_empty() || ctx.vi_ngram_fst.is_empty() {
        return;
    }

    let mut char_offsets = [0usize; MAX_WORD_CHARS + 1];
    let mut m = 0usize;
    for (byte_idx, _) in lower_typed.char_indices() {
        if m >= MAX_WORD_CHARS {
            return;
        }
        char_offsets[m] = byte_idx;
        m += 1;
    }
    char_offsets[m] = lower_typed.len();

    if !(4..=20).contains(&m) {
        return;
    }

    let mut resolve_vi_part = |part: &str, out: &mut Vec<(String, u64, f64)>| {
        out.clear();
        if let Some(freq) = ctx.vi_fst.get(part) {
            if is_valid_vi_syllable(engine, part) {
                out.push((part.to_owned(), freq, 0.0));
            }
        }
        let folded = fold_vi_ascii(part);
        if folded.len() >= 2 && !ctx.vi_folded_fst.is_empty() {
            for (w, _) in ctx.vi_folded_fst.lookup_mapped_exact(&folded, 32) {
                if out.iter().any(|(ew, _, _)| ew == &w) {
                    continue;
                }
                if let Some(freq) = ctx.vi_fst.get(&w) {
                    if is_valid_vi_syllable(engine, &w) {
                        let dia = vi_diacritic_distance(part, &w);
                        out.push((w, freq, dia));
                    }
                }
            }
        }
        out.sort_unstable_by(|a, b| {
            a.2.total_cmp(&b.2).then_with(|| b.1.cmp(&a.1))
        });
        out.truncate(10);
    };

    let mut left_cands: Vec<(String, u64, f64)> = Vec::with_capacity(12);
    let mut right_cands: Vec<(String, u64, f64)> = Vec::with_capacity(12);
    let mut bi_key = String::with_capacity(lower_typed.len() + 4);
    let mut split_buf = String::with_capacity(lower_typed.len() + 4);

    for k in 2..=(m - 2) {
        let split_byte = char_offsets[k];
        let left = &lower_typed[..split_byte];
        let right = &lower_typed[split_byte..];

        resolve_vi_part(left, &mut left_cands);
        if left_cands.is_empty() {
            continue;
        }
        resolve_vi_part(right, &mut right_cands);
        if right_cands.is_empty() {
            continue;
        }

        for (w1, f1, d1) in &left_cands {
            for (w2, f2, d2) in &right_cands {
                bi_key.clear();
                bi_key.push_str(w1);
                bi_key.push('\t');
                bi_key.push_str(w2);

                if let Some(bi_weight) = ctx.vi_ngram_fst.get(&bi_key) {
                    if bi_weight == 0 {
                        continue;
                    }
                    let edit_cost = (0.48 + (d1 + d2) * 0.25).min(MAX_EDIT_COST);
                    // Scale bigram weight so strong Vietnamese collocations (e.g. "tôi không",
                    // "cảm ơn", "hôm nay", "được rồi") cleanly beat weaker tone combinations.
                    let pair_freq = bi_weight.saturating_mul(256).max((*f1).min(*f2));
                    split_buf.clear();
                    split_buf.push_str(w1);
                    split_buf.push(' ');
                    split_buf.push_str(w2);
                    push_candidate_ext(candidates, &split_buf, pair_freq, edit_cost, true, false);
                }
            }
        }
    }
}

/// Checks Vietnamese phonotactic validity using a reusable `ViTelexEngine` plus
/// strict stop-coda tone rules (`c`/`ch`/`p`/`t` only allow sắc/nặng) and coda rules.
#[inline]
fn is_valid_vi_syllable(engine: &mut ViTelexEngine, word: &str) -> bool {
    if word.ends_with('g') && !word.ends_with("ng") {
        return false;
    }
    if word.ends_with("gn") || word.ends_with("mg") {
        return false;
    }
    // Vietnamese stop codas (c, ch, p, t) strictly allow only sắc (1) or nặng (5) tone.
    if word.ends_with('c') || word.ends_with("ch") || word.ends_with('p') || word.ends_with('t') {
        let mut tone = 0u8;
        for ch in word.chars() {
            let (_, _, t) = decompose_vi_char(ch);
            if t != 0 {
                tone = t;
            }
        }
        if tone != 1 && tone != 5 {
            return false;
        }
    }
    let res = engine.rebuild_from_text(word);
    res.is_valid_vn && res.composed == word
}

/// Queries `vi_folded_fst` for exact folded matches of `folded_query`, verifies each
/// candidate in `vi_fst`, and scores it using `base_edit_cost + vi_diacritic_distance`.
fn collect_vi_folded_matches(
    ctx: &AutocorrectContext<'_>,
    lower_typed: &str,
    folded_query: &str,
    base_edit_cost: f64,
    candidates: &mut Vec<Candidate>,
) {
    if folded_query.len() < 3 {
        return;
    }
    let hits = ctx.vi_folded_fst.lookup_mapped_exact(folded_query, 16);
    for (cand, _) in hits {
        if let Some(exact_freq) = ctx.vi_fst.get(&cand) {
            let diacritic_cost = vi_diacritic_distance(lower_typed, &cand);
            let total_cost = base_edit_cost + diacritic_cost;
            push_candidate(candidates, &cand, exact_freq, total_cost);
        }
    }
}

#[inline]
fn replay_key_neighbors(ch: char, is_vni: bool) -> &'static [char] {
    if is_vni && ch.is_ascii_digit() {
        return match ch {
            '1' => &['2'],
            '2' => &['1', '3'],
            '3' => &['2', '4'],
            '4' => &['3', '5'],
            '5' => &['4', '6'],
            '6' => &['5', '7'],
            '7' => &['6', '8'],
            '8' => &['7', '9'],
            '9' => &['8', '0'],
            '0' => &['9'],
            _ => &[],
        };
    }
    qwerty_neighbors(ch)
}

/// Re-runs a reusable [`ViTelexEngine`] on 1-edit neighbors of `raw_lower`
/// (adjacent substitution, transposition, deletion, and targeted Telex/VNI modifier insertion).
fn generate_vi_telex_replay_candidates(
    ctx: &AutocorrectContext<'_>,
    engine: &mut ViTelexEngine,
    raw_lower: &str,
    candidates: &mut Vec<Candidate>,
) {
    let raw_bytes = raw_lower.as_bytes();
    let n = raw_bytes.len();
    let is_vni = ctx.vi_telex_config.input_method == ViInputMethod::Vni;

    let mut try_replay = |candidates: &mut Vec<Candidate>, seq: &[u8], cost: f64| {
        engine.reset();
        for &b in seq {
            engine.push_char_in_place(b as char);
        }
        let composed = engine.composed_text();
        if composed.chars().count() >= 3 {
            if let Some(freq) = ctx.vi_fst.get(composed) {
                push_candidate(candidates, composed, freq, cost);
            }
        }
    };

    let mut scratch = [0u8; MAX_RAW_CHARS + 2];

    // 1. Raw adjacent-key 1-1 substitution (e.g. duwock -> duwocj -> được, khoomg -> khoong -> không, khong7 -> khong6 -> không).
    for i in 0..n {
        let orig = raw_bytes[i] as char;
        let touch_pt = touch_at(ctx.touch_x, ctx.touch_y, i);
        scratch[..n].copy_from_slice(raw_bytes);
        for &nb in replay_key_neighbors(orig, is_vni) {
            scratch[i] = nb as u8;
            let cost = if is_vni && orig.is_ascii_digit() && nb.is_ascii_digit() {
                0.48
            } else {
                spatial_key_sub_cost(ctx.spatial, LANG_VI, orig, nb, touch_pt) * 0.85
            };
            try_replay(candidates, &scratch[..n], cost);
        }
    }

    // 2. Raw adjacent transposition (e.g. khoogn -> khoong -> không, nguowfi -> nguowif -> người).
    for i in 0..n.saturating_sub(1) {
        if raw_bytes[i] == raw_bytes[i + 1] {
            continue;
        }
        scratch[..n].copy_from_slice(raw_bytes);
        scratch.swap(i, i + 1);
        try_replay(candidates, &scratch[..n], 0.42);
    }

    // 3. Raw single deletion (e.g. dduwwocj -> dduwocj -> được, khoonng -> khoong -> không).
    if n >= 4 {
        for i in 0..n {
            let b = raw_bytes[i];
            let is_doubled =
                (i > 0 && raw_bytes[i - 1] == b) || (i + 1 < n && raw_bytes[i + 1] == b);
            let del_cost = if is_doubled { 0.36 } else { 0.72 };
            scratch[..i].copy_from_slice(&raw_bytes[..i]);
            scratch[i..n - 1].copy_from_slice(&raw_bytes[i + 1..n]);
            try_replay(candidates, &scratch[..n - 1], del_cost);
        }
    }

    // 4. Raw single insertion of Telex/VNI modifiers & common coda letters (only when no strong match yet).
    if n < MAX_RAW_CHARS && !candidates.iter().any(|c| c.edit_cost < 0.65) {
        // Tone/mark keys use free_tone_marking(true) so appending at end covers all positions.
        const TELEX_TONES: &[u8] = b"sfrxj";
        const VNI_TONES_AND_MARKS: &[u8] = b"123456789";
        let tone_keys = if is_vni {
            VNI_TONES_AND_MARKS
        } else {
            TELEX_TONES
        };
        scratch[..n].copy_from_slice(raw_bytes);
        for &tone in tone_keys {
            scratch[n] = tone;
            try_replay(candidates, &scratch[..n + 1], 0.56);
        }
        // Vowel/coda insertions only when tone-append didn't already find a match.
        if !candidates.iter().any(|c| c.edit_cost < 0.65) {
            const TELEX_NON_TONE_INSERT: &[u8] = b"waeondghtcmp";
            const VNI_NON_TONE_INSERT: &[u8] = b"aeondghtcmp6789";
            let non_tone_keys = if is_vni {
                VNI_NON_TONE_INSERT
            } else {
                TELEX_NON_TONE_INSERT
            };
            for i in 0..=n {
                scratch[..i].copy_from_slice(&raw_bytes[..i]);
                scratch[i + 1..n + 1].copy_from_slice(&raw_bytes[i..n]);
                for &ins in non_tone_keys {
                    scratch[i] = ins;
                    try_replay(candidates, &scratch[..n + 1], 0.56);
                }
            }
        }
    }
}

/// Common ASCII/Vietnamese letters for direct surface insertion in VI mode.
const VI_INSERT_CHARS: &[char] = &[
    'n', 'g', 'h', 'c', 't', 'm', 'p', 'i', 'o', 'u', 'a', 'e', 'y', 'ơ', 'ư', 'ô', 'ê', 'â', 'ă',
    'đ',
];

/// Common ASCII letters for folded VI insertion.
const VI_FOLDED_INSERT_CHARS: &[char] = &[
    'n', 'g', 'h', 'c', 't', 'm', 'p', 'i', 'o', 'u', 'a', 'e', 'y', 'd', 'l', 'r', 's', 'v', 'b',
    'k',
];

/// Decomposes a lowercase Vietnamese character into `(base_ascii, vowel_mod, tone)`.
/// - `vowel_mod`: `0`=plain, `1`=breve(`ă`), `2`=circumflex(`â/ê/ô`), `3`=horn(`ơ/ư`), `4`=d-stroke(`đ`)
/// - `tone`: `0`=ngang, `1`=sắc, `2`=huyền, `3`=hỏi, `4`=ngã, `5`=nặng
#[inline]
fn decompose_vi_char(ch: char) -> (char, u8, u8) {
    match ch {
        'a' => ('a', 0, 0),
        'á' => ('a', 0, 1),
        'à' => ('a', 0, 2),
        'ả' => ('a', 0, 3),
        'ã' => ('a', 0, 4),
        'ạ' => ('a', 0, 5),
        'ă' => ('a', 1, 0),
        'ắ' => ('a', 1, 1),
        'ằ' => ('a', 1, 2),
        'ẳ' => ('a', 1, 3),
        'ẵ' => ('a', 1, 4),
        'ặ' => ('a', 1, 5),
        'â' => ('a', 2, 0),
        'ấ' => ('a', 2, 1),
        'ầ' => ('a', 2, 2),
        'ẩ' => ('a', 2, 3),
        'ẫ' => ('a', 2, 4),
        'ậ' => ('a', 2, 5),

        'e' => ('e', 0, 0),
        'é' => ('e', 0, 1),
        'è' => ('e', 0, 2),
        'ẻ' => ('e', 0, 3),
        'ẽ' => ('e', 0, 4),
        'ẹ' => ('e', 0, 5),
        'ê' => ('e', 2, 0),
        'ế' => ('e', 2, 1),
        'ề' => ('e', 2, 2),
        'ể' => ('e', 2, 3),
        'ễ' => ('e', 2, 4),
        'ệ' => ('e', 2, 5),

        'i' => ('i', 0, 0),
        'í' => ('i', 0, 1),
        'ì' => ('i', 0, 2),
        'ỉ' => ('i', 0, 3),
        'ĩ' => ('i', 0, 4),
        'ị' => ('i', 0, 5),

        'o' => ('o', 0, 0),
        'ó' => ('o', 0, 1),
        'ò' => ('o', 0, 2),
        'ỏ' => ('o', 0, 3),
        'õ' => ('o', 0, 4),
        'ọ' => ('o', 0, 5),
        'ô' => ('o', 2, 0),
        'ố' => ('o', 2, 1),
        'ồ' => ('o', 2, 2),
        'ổ' => ('o', 2, 3),
        'ỗ' => ('o', 2, 4),
        'ộ' => ('o', 2, 5),
        'ơ' => ('o', 3, 0),
        'ớ' => ('o', 3, 1),
        'ờ' => ('o', 3, 2),
        'ở' => ('o', 3, 3),
        'ỡ' => ('o', 3, 4),
        'ợ' => ('o', 3, 5),

        'u' => ('u', 0, 0),
        'ú' => ('u', 0, 1),
        'ù' => ('u', 0, 2),
        'ủ' => ('u', 0, 3),
        'ũ' => ('u', 0, 4),
        'ụ' => ('u', 0, 5),
        'ư' => ('u', 3, 0),
        'ứ' => ('u', 3, 1),
        'ừ' => ('u', 3, 2),
        'ử' => ('u', 3, 3),
        'ữ' => ('u', 3, 4),
        'ự' => ('u', 3, 5),

        'y' => ('y', 0, 0),
        'ý' => ('y', 0, 1),
        'ỳ' => ('y', 0, 2),
        'ỷ' => ('y', 0, 3),
        'ỹ' => ('y', 0, 4),
        'ỵ' => ('y', 0, 5),

        'đ' => ('d', 4, 0),
        other => (other, 0, 0),
    }
}

#[inline]
fn fold_vi_char(ch: char) -> char {
    decompose_vi_char(ch).0
}

/// Returns `true` iff `cand` has identical base ASCII letters and identical vowel/`đ`
/// modifiers (`ă/â/ê/ô/ơ/ư/đ`) at every character position as `untoned`, differing ONLY
/// by adding a non-zero Vietnamese tone (`vi_word_tone(cand) != 0`). Zero heap allocations.
#[inline]
fn is_vi_tone_only_diff(untoned: &str, cand: &str) -> bool {
    let mut u_it = untoned.chars();
    let mut c_it = cand.chars();
    let mut cand_tone = 0u8;
    loop {
        match (u_it.next(), c_it.next()) {
            (Some(u), Some(c)) => {
                let (ub, um, _) = decompose_vi_char(u);
                let (cb, cm, ct) = decompose_vi_char(c);
                if ub != cb || um != cm {
                    return false;
                }
                if ct != 0 {
                    cand_tone = ct;
                }
            }
            (None, None) => return cand_tone != 0,
            _ => return false,
        }
    }
}

/// Computes a lightweight Vietnamese diacritic & tone similarity penalty in `[0.0, 0.85]`
/// between `typed` and `cand` (zero heap allocations).
fn vi_diacritic_distance(typed: &str, cand: &str) -> f64 {
    let mut typed_tone = 0u8;
    let mut cand_tone = 0u8;
    let mut mod_diffs = 0usize;

    let mut t_mods = [0u8; MAX_WORD_CHARS];
    let mut t_len = 0usize;
    for ch in typed.chars().take(MAX_WORD_CHARS) {
        let (_, vm, tone) = decompose_vi_char(ch);
        if tone != 0 {
            typed_tone = tone;
        }
        t_mods[t_len] = vm;
        t_len += 1;
    }

    let mut c_len = 0usize;
    for ch in cand.chars().take(MAX_WORD_CHARS) {
        let (_, vm, tone) = decompose_vi_char(ch);
        if tone != 0 {
            cand_tone = tone;
        }
        if c_len < t_len && t_mods[c_len] != vm {
            mod_diffs += 1;
        }
        c_len += 1;
    }

    let mut cost = 0.0f64;
    // Tone comparison: exact tone match = 0.0; typed had no tone = gentle 0.20; mismatched tone = 0.34.
    if typed_tone != cand_tone {
        if typed_tone == 0 {
            cost += 0.20;
        } else {
            cost += 0.34;
        }
    }
    // Vowel modifier / đ differences (0.14 per diff, capped).
    cost += ((mod_diffs as f64) * 0.14).min(0.45);
    cost
}

// ============================================================================
// Korean 2-Beolsik Autocorrect (LANG_KO = 2)
// ============================================================================

#[inline]
fn is_hangul_without_batchim(ch: char) -> bool {
    let code = ch as u32;
    (0xAC00..=0xD7A3).contains(&code) && (code - 0xAC00) % 28 == 0
}

const KO_BATCHIM_JAMOS: &[char] = &['ㅇ', 'ㄴ', 'ㄱ', 'ㄹ', 'ㅁ', 'ㅂ', 'ㅅ', 'ㅎ'];

fn generate_ko_candidates(
    ctx: &AutocorrectContext<'_>,
    lower_typed: &str,
    candidates: &mut Vec<Candidate>,
) {
    let syllable_count = lower_typed.chars().count();
    // Decompose syllables to atomic 2-beolsik keystrokes (splitting compound vowels & double batchim).
    let raw_jamo = decompose_ko_jamo(lower_typed);
    let mut jamo = ['\0'; MAX_WORD_CHARS * 3];
    let mut n = 0usize;
    for ch in raw_jamo.chars() {
        let (a, b) = split_atomic_ko_jamo(ch);
        if n < jamo.len() {
            jamo[n] = a;
            n += 1;
        }
        if let Some(second) = b {
            if n < jamo.len() {
                jamo[n] = second;
                n += 1;
            }
        }
    }
    if n < 4 {
        return;
    }

    let mut engine = KoHangulEngine::new();
    let mut scratch = ['\0'; MAX_WORD_CHARS * 3 + 2];

    // 2-syllable KO guardrail: ONLY allow high-frequency missing-batchim repair
    // (e.g. 안녀 -> 안녕) when the final syllable has no batchim; never alter
    // 2-syllable words that already end with a batchim (안녇, 한극, 오늗).
    if syllable_count == 2 {
        let Some(last_syl) = lower_typed.chars().last() else {
            return;
        };
        if !is_hangul_without_batchim(last_syl) || n + 1 >= scratch.len() {
            return;
        }
        let ref_freq = ctx
            .ko_fst
            .get("안녕")
            .or_else(|| ctx.ko_fst.get("한국"))
            .unwrap_or(0);
        let min_2syl_freq = if ref_freq >= 100_000 {
            750_000
        } else if ref_freq > 0 {
            (ref_freq / 2).max(1)
        } else {
            1
        };
        scratch[..n].copy_from_slice(&jamo[..n]);
        for &bat in KO_BATCHIM_JAMOS {
            scratch[n] = bat;
            engine.reset();
            for &j in &scratch[..n + 1] {
                engine.push_char_in_place(j);
            }
            let composed = engine.full_word();
            if composed.chars().count() == 2 {
                if let Some(freq) = ctx.ko_fst.get(composed) {
                    if freq >= min_2syl_freq {
                        push_candidate(candidates, composed, freq, 0.58);
                    }
                }
            }
        }
        return;
    }

    let mut try_recompose = |seq: &[char], cost: f64| {
        engine.reset();
        for &j in seq {
            engine.push_char_in_place(j);
        }
        let composed = engine.full_word();
        if composed.chars().count() >= 3 {
            if let Some(freq) = ctx.ko_fst.get(composed) {
                push_candidate(candidates, composed, freq, cost);
            }
        }
    };

    // 1. Adjacent-key 1-1 jamo substitution (2-beolsik physical neighbors + Shift pair).
    for i in 0..n {
        let orig = jamo[i];
        let touch_pt = touch_at(ctx.touch_x, ctx.touch_y, i);
        scratch[..n].copy_from_slice(&jamo[..n]);
        for &nb in ko_2beolsik_neighbors(orig) {
            scratch[i] = nb;
            let cost = spatial_key_sub_cost(ctx.spatial, LANG_KO, orig, nb, touch_pt);
            try_recompose(&scratch[..n], cost);
        }
    }

    // 2. Adjacent jamo transposition.
    for i in 0..n.saturating_sub(1) {
        if jamo[i] == jamo[i + 1] {
            continue;
        }
        scratch[..n].copy_from_slice(&jamo[..n]);
        scratch.swap(i, i + 1);
        try_recompose(&scratch[..n], 0.48);
    }

    // 3a. Single jamo deletion (extra keystroke).
    if n >= 5 {
        for i in 0..n {
            let ch = jamo[i];
            let is_doubled = (i > 0 && jamo[i - 1] == ch) || (i + 1 < n && jamo[i + 1] == ch);
            let del_cost = if is_doubled { 0.42 } else { 0.68 };
            scratch[..i].copy_from_slice(&jamo[..i]);
            scratch[i..n - 1].copy_from_slice(&jamo[i + 1..n]);
            try_recompose(&scratch[..n - 1], del_cost);
        }
    }

    // 3b. Single jamo insertion (missing keystroke, e.g. 괜찬아 -> 괜찮아).
    if n + 1 < scratch.len() {
        for i in 0..=n {
            scratch[..i].copy_from_slice(&jamo[..i]);
            scratch[i + 1..n + 1].copy_from_slice(&jamo[i..n]);
            for &ins in KO_INSERT_JAMOS {
                scratch[i] = ins;
                try_recompose(&scratch[..n + 1], 0.65);
            }
        }
    }

    // 4. Relaxed KO Jamo-DL fallback for high-frequency multi-jamo vowel/batchim slips
    //    (e.g. 화이탐 -> 화이팅) via `ko_jamo_fst` prefix lookup when 1-edit found no strong match.
    if syllable_count >= 3
        && !ctx.ko_jamo_fst.is_empty()
        && !candidates.iter().any(|c| c.edit_cost < 0.75)
    {
        let ref_freq = ctx
            .ko_fst
            .get("안녕")
            .or_else(|| ctx.ko_fst.get("한국"))
            .unwrap_or(0);
        let min_dl_freq = if ref_freq >= 100_000 {
            500_000
        } else if ref_freq > 0 {
            (ref_freq / 2).max(1)
        } else {
            1
        };
        let typed_atomic: String = jamo[..n].iter().collect();
        let rj_chars: Vec<(usize, char)> = raw_jamo.char_indices().collect();
        let rj_len = rj_chars.len();
        let prefix_lens: [usize; 2] = [rj_len.saturating_sub(2), rj_len.saturating_sub(3)];
        let mut cand_atomic = String::with_capacity(n + 4);

        for &plen in &prefix_lens {
            if plen < 3 || plen >= rj_len {
                continue;
            }
            let end_byte = rj_chars[plen].0;
            let prefix_jamo = &raw_jamo[..end_byte];
            for (cand_word, _) in ctx.ko_jamo_fst.suggest_mapped_prefix(prefix_jamo, 24) {
                if cand_word == lower_typed
                    || cand_word.chars().count().abs_diff(syllable_count) > 1
                {
                    continue;
                }
                let Some(freq) = ctx.ko_fst.get(&cand_word) else {
                    continue;
                };
                if freq < min_dl_freq {
                    continue;
                }
                cand_atomic.clear();
                for ch in decompose_ko_jamo(&cand_word).chars() {
                    let (a, b) = split_atomic_ko_jamo(ch);
                    cand_atomic.push(a);
                    if let Some(second) = b {
                        cand_atomic.push(second);
                    }
                }
                let dist = crate::lexicon_fst::weighted_damerau_levenshtein(
                    &typed_atomic,
                    &cand_atomic,
                    |a, b| {
                        if a == b {
                            0.0
                        } else {
                            (ko_2beolsik_distance(a, b) * 0.35).min(0.65)
                        }
                    },
                );
                if dist <= 1.15 {
                    push_candidate(candidates, &cand_word, freq, dist);
                }
            }
            if !candidates.is_empty() {
                break;
            }
        }
    }
}

/// Splits compound vowels (`ㅘ` -> `ㅗ`, `ㅏ`) and double batchim (`ㄶ` -> `ㄴ`, `ㅎ`)
/// into atomic 2-beolsik keystrokes.
#[inline]
fn split_atomic_ko_jamo(ch: char) -> (char, Option<char>) {
    match ch {
        // 7 compound vowels
        'ㅘ' => ('ㅗ', Some('ㅏ')),
        'ㅙ' => ('ㅗ', Some('ㅐ')),
        'ㅚ' => ('ㅗ', Some('ㅣ')),
        'ㅝ' => ('ㅜ', Some('ㅓ')),
        'ㅞ' => ('ㅜ', Some('ㅔ')),
        'ㅟ' => ('ㅜ', Some('ㅣ')),
        'ㅢ' => ('ㅡ', Some('ㅣ')),
        // 11 double batchim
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

const KO_INSERT_JAMOS: &[char] = &[
    'ㅇ', 'ㄴ', 'ㄱ', 'ㄹ', 'ㅅ', 'ㅎ', 'ㅁ', 'ㅂ', 'ㄷ', 'ㅈ', 'ㅏ', 'ㅓ', 'ㅗ', 'ㅜ', 'ㅡ', 'ㅣ',
    'ㅕ', 'ㅐ', 'ㅔ',
];

// ============================================================================
// Spatial Cost & Static QWERTY / 2-Beolsik Adjacency Tables
// ============================================================================

#[inline]
fn touch_at(tx: &[f32], ty: &[f32], idx: usize) -> Option<(f32, f32)> {
    if idx < tx.len() && idx < ty.len() {
        Some((tx[idx], ty[idx]))
    } else {
        None
    }
}

/// Computes physical substitution cost in `[0.15, 1.0]` combining:
/// 1. Real [`SpatialModel`] key grid distance (`substitution_cost`) when loaded.
/// 2. Learned EMA touch offset confirmation via [`SpatialModel::resolve_touch`] when
///    touch coordinates `(tx, ty)` are available.
/// 3. Fallback staggered QWERTY / 2-beolsik Euclidean key distance.
fn spatial_key_sub_cost(
    spatial: &SpatialModel,
    lang_code: i32,
    a: char,
    b: char,
    touch_pt: Option<(f32, f32)>,
) -> f64 {
    if a == b {
        return 0.0;
    }

    // Same-key Korean shifted pairs (e.g. ㄱ <-> ㄲ, ㅂ <-> ㅃ, ㅐ <-> ㅒ).
    if lang_code == LANG_KO && is_ko_shift_pair(a, b) {
        return 0.28;
    }

    let model_cost = spatial.substitution_cost(lang_code, a, b);
    let mut cost = if model_cost < 0.999 {
        model_cost
    } else {
        let dist = if lang_code == LANG_KO {
            ko_2beolsik_distance(a, b)
        } else {
            qwerty_distance(a, b)
        };
        (0.55 * dist).clamp(0.22, 1.0)
    };

    // EMA touch offset + real touch coordinate confirmation when available.
    if let Some((tx, ty)) = touch_pt {
        // Pure geometry + EMA offset check.
        if let Some(geom_ch) = spatial.resolve_touch(lang_code, "", tx as f64, ty as f64, false, |_| 0.5) {
            if geom_ch.to_lowercase().next().unwrap_or(geom_ch) == b {
                cost *= 0.35;
            } else if let Some(nudged) = spatial.resolve_touch(
                lang_code,
                "x",
                tx as f64,
                ty as f64,
                true,
                |c| {
                    if c.to_lowercase().next().unwrap_or(c) == b {
                        0.95
                    } else {
                        0.05
                    }
                },
            ) {
                if nudged.to_lowercase().next().unwrap_or(nudged) == b {
                    cost *= 0.50;
                }
            }
        }
    }

    cost.clamp(0.15, 1.0)
}

#[inline]
fn qwerty_coords(ch: char) -> Option<(f64, f64)> {
    match ch {
        'q' => Some((0.0, 0.0)),
        'w' => Some((1.0, 0.0)),
        'e' => Some((2.0, 0.0)),
        'r' => Some((3.0, 0.0)),
        't' => Some((4.0, 0.0)),
        'y' => Some((5.0, 0.0)),
        'u' => Some((6.0, 0.0)),
        'i' => Some((7.0, 0.0)),
        'o' => Some((8.0, 0.0)),
        'p' => Some((9.0, 0.0)),

        'a' => Some((0.35, 1.0)),
        's' => Some((1.35, 1.0)),
        'd' => Some((2.35, 1.0)),
        'f' => Some((3.35, 1.0)),
        'g' => Some((4.35, 1.0)),
        'h' => Some((5.35, 1.0)),
        'j' => Some((6.35, 1.0)),
        'k' => Some((7.35, 1.0)),
        'l' => Some((8.35, 1.0)),

        'z' => Some((1.0, 2.0)),
        'x' => Some((2.0, 2.0)),
        'c' => Some((3.0, 2.0)),
        'v' => Some((4.0, 2.0)),
        'b' => Some((5.0, 2.0)),
        'n' => Some((6.0, 2.0)),
        'm' => Some((7.0, 2.0)),
        _ => None,
    }
}

#[inline]
fn qwerty_distance(a: char, b: char) -> f64 {
    match (qwerty_coords(a), qwerty_coords(b)) {
        (Some((ax, ay)), Some((bx, by))) => {
            let dx = ax - bx;
            let dy = ay - by;
            (dx * dx + dy * dy).sqrt()
        }
        _ => 2.0,
    }
}

#[inline]
fn is_qwerty_adjacent(a: char, b: char) -> bool {
    qwerty_neighbors(a).contains(&b)
}

#[inline]
fn qwerty_neighbors(ch: char) -> &'static [char] {
    match ch {
        'q' => &['w', 'a', 's'],
        'w' => &['q', 'e', 'a', 's', 'd'],
        'e' => &['w', 'r', 's', 'd', 'f'],
        'r' => &['e', 't', 'd', 'f', 'g'],
        't' => &['r', 'y', 'f', 'g', 'h'],
        'y' => &['t', 'u', 'g', 'h', 'j'],
        'u' => &['y', 'i', 'h', 'j', 'k'],
        'i' => &['u', 'o', 'j', 'k', 'l'],
        'o' => &['i', 'p', 'k', 'l'],
        'p' => &['o', 'l'],

        'a' => &['q', 'w', 's', 'z', 'x'],
        's' => &['q', 'w', 'e', 'a', 'd', 'z', 'x', 'c'],
        'd' => &['w', 'e', 'r', 's', 'f', 'x', 'c', 'v'],
        'f' => &['e', 'r', 't', 'd', 'g', 'c', 'v', 'b'],
        'g' => &['r', 't', 'y', 'f', 'h', 'v', 'b', 'n'],
        'h' => &['t', 'y', 'u', 'g', 'j', 'b', 'n', 'm'],
        'j' => &['y', 'u', 'i', 'h', 'k', 'n', 'm'],
        'k' => &['u', 'i', 'o', 'j', 'l', 'm'],
        'l' => &['i', 'o', 'p', 'k'],

        'z' => &['a', 's', 'x'],
        'x' => &['a', 's', 'd', 'z', 'c'],
        'c' => &['s', 'd', 'f', 'x', 'v'],
        'v' => &['d', 'f', 'g', 'c', 'b'],
        'b' => &['f', 'g', 'h', 'v', 'n'],
        'n' => &['g', 'h', 'j', 'b', 'm'],
        'm' => &['h', 'j', 'k', 'n'],
        _ => &[],
    }
}

#[inline]
fn ko_jamo_to_qwerty(ch: char) -> Option<char> {
    match ch {
        'ㅂ' | 'ㅃ' => Some('q'),
        'ㅈ' | 'ㅉ' => Some('w'),
        'ㄷ' | 'ㄸ' => Some('e'),
        'ㄱ' | 'ㄲ' => Some('r'),
        'ㅅ' | 'ㅆ' => Some('t'),
        'ㅛ' => Some('y'),
        'ㅕ' => Some('u'),
        'ㅑ' => Some('i'),
        'ㅐ' | 'ㅒ' => Some('o'),
        'ㅔ' | 'ㅖ' => Some('p'),

        'ㅁ' => Some('a'),
        'ㄴ' => Some('s'),
        'ㅇ' => Some('d'),
        'ㄹ' => Some('f'),
        'ㅎ' => Some('g'),
        'ㅗ' => Some('h'),
        'ㅓ' => Some('j'),
        'ㅏ' => Some('k'),
        'ㅣ' => Some('l'),

        'ㅋ' => Some('z'),
        'ㅌ' => Some('x'),
        'ㅊ' => Some('c'),
        'ㅍ' => Some('v'),
        'ㅠ' => Some('b'),
        'ㅜ' => Some('n'),
        'ㅡ' => Some('m'),
        _ => None,
    }
}

#[inline]
fn is_ko_shift_pair(a: char, b: char) -> bool {
    matches!(
        (a, b),
        ('ㅂ', 'ㅃ')
            | ('ㅃ', 'ㅂ')
            | ('ㅈ', 'ㅉ')
            | ('ㅉ', 'ㅈ')
            | ('ㄷ', 'ㄸ')
            | ('ㄸ', 'ㄷ')
            | ('ㄱ', 'ㄲ')
            | ('ㄲ', 'ㄱ')
            | ('ㅅ', 'ㅆ')
            | ('ㅆ', 'ㅅ')
            | ('ㅐ', 'ㅒ')
            | ('ㅒ', 'ㅐ')
            | ('ㅔ', 'ㅖ')
            | ('ㅖ', 'ㅔ')
    )
}

#[inline]
fn ko_2beolsik_distance(a: char, b: char) -> f64 {
    match (ko_jamo_to_qwerty(a), ko_jamo_to_qwerty(b)) {
        (Some(qa), Some(qb)) => qwerty_distance(qa, qb),
        _ => 2.0,
    }
}

#[inline]
fn ko_2beolsik_neighbors(ch: char) -> &'static [char] {
    match ch {
        'ㅂ' => &['ㅃ', 'ㅈ', 'ㅁ', 'ㄴ'],
        'ㅃ' => &['ㅂ', 'ㅈ', 'ㅁ', 'ㄴ'],
        'ㅈ' => &['ㅉ', 'ㅂ', 'ㄷ', 'ㅁ', 'ㄴ', 'ㅇ'],
        'ㅉ' => &['ㅈ', 'ㅂ', 'ㄷ', 'ㅁ', 'ㄴ', 'ㅇ'],
        'ㄷ' => &['ㄸ', 'ㅈ', 'ㄱ', 'ㄴ', 'ㅇ', 'ㄹ'],
        'ㄸ' => &['ㄷ', 'ㅈ', 'ㄱ', 'ㄴ', 'ㅇ', 'ㄹ'],
        'ㄱ' => &['ㄲ', 'ㄷ', 'ㅅ', 'ㅇ', 'ㄹ', 'ㅎ'],
        'ㄲ' => &['ㄱ', 'ㄷ', 'ㅅ', 'ㅇ', 'ㄹ', 'ㅎ'],
        'ㅅ' => &['ㅆ', 'ㄱ', 'ㅛ', 'ㄹ', 'ㅎ', 'ㅗ'],
        'ㅆ' => &['ㅅ', 'ㄱ', 'ㅛ', 'ㄹ', 'ㅎ', 'ㅗ'],
        'ㅛ' => &['ㅅ', 'ㅕ', 'ㅎ', 'ㅗ', 'ㅓ'],
        'ㅕ' => &['ㅛ', 'ㅑ', 'ㅗ', 'ㅓ', 'ㅏ'],
        'ㅑ' => &['ㅕ', 'ㅐ', 'ㅓ', 'ㅏ', 'ㅣ'],
        'ㅐ' => &['ㅒ', 'ㅑ', 'ㅔ', 'ㅏ', 'ㅣ'],
        'ㅒ' => &['ㅐ', 'ㅑ', 'ㅔ', 'ㅏ', 'ㅣ'],
        'ㅔ' => &['ㅖ', 'ㅐ', 'ㅣ'],
        'ㅖ' => &['ㅔ', 'ㅐ', 'ㅣ'],

        'ㅁ' => &['ㅂ', 'ㅈ', 'ㄴ', 'ㅋ', 'ㅌ'],
        'ㄴ' => &['ㅂ', 'ㅈ', 'ㄷ', 'ㅁ', 'ㅇ', 'ㅋ', 'ㅌ', 'ㅊ'],
        'ㅇ' => &['ㅈ', 'ㄷ', 'ㄱ', 'ㄴ', 'ㄹ', 'ㅌ', 'ㅊ', 'ㅍ'],
        'ㄹ' => &['ㄷ', 'ㄱ', 'ㅅ', 'ㅇ', 'ㅎ', 'ㅊ', 'ㅍ', 'ㅠ'],
        'ㅎ' => &['ㄱ', 'ㅅ', 'ㅛ', 'ㄹ', 'ㅗ', 'ㅍ', 'ㅠ', 'ㅜ'],
        'ㅗ' => &['ㅅ', 'ㅛ', 'ㅕ', 'ㅎ', 'ㅓ', 'ㅠ', 'ㅜ', 'ㅡ'],
        'ㅓ' => &['ㅛ', 'ㅕ', 'ㅑ', 'ㅗ', 'ㅏ', 'ㅜ', 'ㅡ'],
        'ㅏ' => &['ㅕ', 'ㅑ', 'ㅐ', 'ㅓ', 'ㅣ', 'ㅡ'],
        'ㅣ' => &['ㅑ', 'ㅐ', 'ㅔ', 'ㅏ'],

        'ㅋ' => &['ㅁ', 'ㄴ', 'ㅌ'],
        'ㅌ' => &['ㅁ', 'ㄴ', 'ㅇ', 'ㅋ', 'ㅊ'],
        'ㅊ' => &['ㄴ', 'ㅇ', 'ㄹ', 'ㅌ', 'ㅍ'],
        'ㅍ' => &['ㅇ', 'ㄹ', 'ㅎ', 'ㅊ', 'ㅠ'],
        'ㅠ' => &['ㄹ', 'ㅎ', 'ㅗ', 'ㅍ', 'ㅜ'],
        'ㅜ' => &['ㅎ', 'ㅗ', 'ㅓ', 'ㅠ', 'ㅡ'],
        'ㅡ' => &['ㅗ', 'ㅓ', 'ㅏ', 'ㅜ'],
        _ => &[],
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_apply_casing_preserves_vietnamese_and_english_title_case() {
        assert_eq!(apply_casing("không", Casing::Lower), "không");
        assert_eq!(apply_casing("không", Casing::Title), "Không");
        assert_eq!(apply_casing("được", Casing::Title), "Được");
        assert_eq!(apply_casing("hello", Casing::Title), "Hello");
    }

    #[test]
    fn test_vi_diacritic_distance_prefers_matching_tone_and_horns() {
        let d_right = vi_diacritic_distance("ngưòi", "người");
        let d_wrong_tone = vi_diacritic_distance("ngưòi", "nguội");
        assert!(d_right < d_wrong_tone);
    }

    #[test]
    fn test_camelcase_protection_preserves_title_case() {
        let en_fst = LexiconFst::build_from_pairs(&[
            ("hello", 50_000),
            ("github", 50_000),
            ("mycar", 50_000),
            ("iphone", 50_000),
        ])
        .unwrap();
        let empty = LexiconFst::empty();
        let personal = PersonalNgramStore::new();
        let tr = TextReplacementEngine::new();
        let spatial = SpatialModel::new();
        let run = |word: &str| {
            autocorrect_word(&AutocorrectContext {
                lang_code: LANG_EN,
                prev2: "",
                prev1: "",
                typed_word: word,
                raw_word: word,
                touch_x: &[],
                touch_y: &[],
                en_fst: &en_fst,
                vi_fst: &empty,
                ko_fst: &empty,
                vi_folded_fst: &empty,
                ko_jamo_fst: &empty,
                vi_ngram_fst: &empty,
                ko_ngram_fst: &empty,
                en_ngram_fst: &empty,
                en_misspellings_fst: &empty,
                ko_spacing_fst: &empty,
                ko_hanja_fst: &empty,
                personal_ngrams: &personal,
                text_replacement: &tr,
                spatial: &spatial,
                vi_telex_config: ViTelexConfig::default(),
                bilingual_en_vi: false,
                ko_hanja_enabled: true,
                ko_double_tap_tense: false,
            })
        };

        assert_eq!(run("myVar"), None);
        assert_eq!(run("gitHub"), None);
        assert_eq!(run("MyVar"), None);
        assert_eq!(run("heLlo"), None);
        assert_eq!(run("iPhone"), None);
        // Title case is still autocorrected.
        assert_eq!(run("Helo"), Some("Hello".to_string()));
    }

    #[test]
    fn test_vni_digits_allowed_and_replayed() {
        let vi_fst = LexiconFst::build_from_pairs(&[("không", 90_000), ("việt", 80_000)]).unwrap();
        let empty = LexiconFst::empty();
        let personal = PersonalNgramStore::new();
        let tr = TextReplacementEngine::new();
        let spatial = SpatialModel::new();
        let mut vni_cfg = ViTelexConfig::default();
        vni_cfg.input_method = ViInputMethod::Vni;

        let run = |cfg: ViTelexConfig, typed: &str, raw: &str| {
            autocorrect_word(&AutocorrectContext {
                lang_code: LANG_VI,
                prev2: "",
                prev1: "",
                typed_word: typed,
                raw_word: raw,
                touch_x: &[],
                touch_y: &[],
                en_fst: &empty,
                vi_fst: &vi_fst,
                ko_fst: &empty,
                vi_folded_fst: &empty,
                ko_jamo_fst: &empty,
                vi_ngram_fst: &empty,
                ko_ngram_fst: &empty,
                en_ngram_fst: &empty,
                en_misspellings_fst: &empty,
                ko_spacing_fst: &empty,
                ko_hanja_fst: &empty,
                personal_ngrams: &personal,
                text_replacement: &tr,
                spatial: &spatial,
                vi_telex_config: cfg,
                bilingual_en_vi: false,
                ko_hanja_enabled: true,
                ko_double_tap_tense: false,
            })
        };

        // In VNI mode, adjacent digit slip "khong7" -> "khong6" -> "không".
        assert_eq!(run(vni_cfg, "khong7", "khong7"), Some("không".to_string()));
        // Missing VNI mark "khong" -> append "6" -> "không" (even without vi_folded_fst).
        assert_eq!(run(vni_cfg, "khong", "khong"), Some("không".to_string()));
        // Pure digits are still rejected.
        assert_eq!(run(vni_cfg, "1234", "1234"), None);
        // In Telex mode, digits in typed_word remain rejected.
        assert_eq!(run(ViTelexConfig::default(), "khong7", "khong7"), None);
    }

    #[test]
    fn test_bilingual_en_personal_protection_and_context_and_exact_dict() {
        let vi_fst = LexiconFst::build_from_pairs(&[("không", 90_000)]).unwrap();
        let en_fst = LexiconFst::build_from_pairs(&[
            ("hello", 50_000),
            ("kapy", 50_000),
            ("bat", 15_000),
            ("bet", 10_000),
        ])
        .unwrap();
        let empty = LexiconFst::empty();
        let empty_personal = PersonalNgramStore::new();
        let empty_tr = TextReplacementEngine::new();

        let mut personal = PersonalNgramStore::new();
        // Record equal unigram counts for "bat" and "bet" so only en_personal_ctx ("sharp -> bet")
        // can flip "bst" from "bat" to "bet".
        personal.record("en", "other", "bat");
        personal.record("en", "other", "bat");
        personal.record("en", "sharp", "bet");
        personal.record("en", "sharp", "bet");
        // "kapu" is an adjacent-key neighbor of "kapy" ('u' neighbors 'y').
        personal.record("en", "my", "kapu");

        let mut tr = TextReplacementEngine::new();
        // "helo" is a true prefix of "helo1".."helo7" (7 higher-freq entries), so
        // suggest_personal_words("en", "helo", 6) would miss it while exact lookup finds it.
        tr.sync_from_json(
            r#"{
                "version": 1,
                "shortcuts": [],
                "personalWords": [
                    {"word": "helo1", "lang": "en", "freq": 100},
                    {"word": "helo2", "lang": "en", "freq": 99},
                    {"word": "helo3", "lang": "en", "freq": 98},
                    {"word": "helo4", "lang": "en", "freq": 97},
                    {"word": "helo5", "lang": "en", "freq": 96},
                    {"word": "helo6", "lang": "en", "freq": 95},
                    {"word": "helo7", "lang": "en", "freq": 94},
                    {"word": "helo", "lang": "en", "freq": 1}
                ]
            }"#,
        )
        .unwrap();
        let spatial = SpatialModel::new();
        let run_with = |p: &PersonalNgramStore, t: &TextReplacementEngine, prev1: &str, typed: &str| {
            autocorrect_word(&AutocorrectContext {
                lang_code: LANG_VI,
                prev2: "",
                prev1,
                typed_word: typed,
                raw_word: typed,
                touch_x: &[],
                touch_y: &[],
                en_fst: &en_fst,
                vi_fst: &vi_fst,
                ko_fst: &empty,
                vi_folded_fst: &empty,
                ko_jamo_fst: &empty,
                vi_ngram_fst: &empty,
                ko_ngram_fst: &empty,
                en_ngram_fst: &empty,
                en_misspellings_fst: &empty,
                ko_spacing_fst: &empty,
                ko_hanja_fst: &empty,
                personal_ngrams: p,
                text_replacement: t,
                spatial: &spatial,
                vi_telex_config: ViTelexConfig::default(),
                bilingual_en_vi: true,
                ko_hanja_enabled: true,
                ko_double_tap_tense: false,
            })
        };

        // Control: without EN personal n-gram, "kapu" genuinely autocorrects to "kapy".
        assert_eq!(run_with(&empty_personal, &empty_tr, "", "kapu"), Some("kapy".to_string()));
        // With EN personal n-gram, "kapu" is protected in bilingual VI mode.
        assert_eq!(run_with(&personal, &empty_tr, "", "kapu"), None);

        // Control: without EN personal dict, "helo" genuinely autocorrects to "hello".
        assert_eq!(run_with(&empty_personal, &empty_tr, "", "helo"), Some("hello".to_string()));
        // With EN personal dict (>6 higher-freq prefix matches), "helo" is protected via exact lookup.
        assert_eq!(run_with(&empty_personal, &tr, "", "helo"), None);

        // Baseline: "bst" ('s' neighbors both 'a' and 'e') picks higher-freq/closer "bat" without context.
        assert_eq!(run_with(&personal, &empty_tr, "", "bst"), Some("bat".to_string()));
        // With EN personal context "sharp -> bet", "bst" flips to "bet" in bilingual VI mode.
        assert_eq!(run_with(&personal, &empty_tr, "sharp", "bst"), Some("bet".to_string()));
    }

    #[test]
    fn test_vi_existing_guard_protects_untoned_accented_and_15k_words() {
        let vi_fst = LexiconFst::build_from_pairs(&[
            ("không", 900_000),
            ("hiên", 227_848),
            ("hiện", 408_355),
            ("thê", 249_487),
            ("thế", 496_900),
            ("thêm", 600_000),
            ("the", 500_000),
            ("thẻ", 500_000),
            ("xuôi", 249_598),
            ("xuối", 450_000),
            ("trêu", 249_487),
            ("trếu", 450_000),
            ("nghiên", 327_122),
            ("nghiền", 550_000),
            // Valid vi.fst word right at/above 15_000 threshold vs < 15_000 low-freq noise.
            ("phảu", 15_000),
            ("phải", 795_000),
            ("nau", 12_000),
            ("nay", 465_000),
        ])
        .unwrap();
        let vi_folded_fst = LexiconFst::build_from_pairs(&[
            ("hien\thiên", 227_848),
            ("hien\thiện", 408_355),
            ("the\tthê", 249_487),
            ("the\tthế", 496_900),
            ("the\tthe", 500_000),
            ("the\tthẻ", 500_000),
            ("them\tthêm", 600_000),
            ("xuoi\txuôi", 249_598),
            ("xuoi\txuối", 450_000),
            ("treu\ttrêu", 249_487),
            ("treu\ttrếu", 450_000),
            ("nghien\tnghiên", 327_122),
            ("nghien\tnghiền", 550_000),
            ("phau\tphảu", 15_000),
            ("phai\tphải", 795_000),
            ("nau\tnau", 12_000),
            ("nay\tnay", 465_000),
        ])
        .unwrap();
        let vi_ngram_fst = LexiconFst::build_from_pairs(&[
            ("thực\thiện", 315_149),
            ("mái\thiên", 120_000),
            ("mái\thiện", 200_000),
            ("như\tthế", 400_000),
            ("cái\tthe", 400_000),
            ("cái\tthẻ", 400_000),
            ("hôm\tnay", 590_000),
        ])
        .unwrap();
        let empty = LexiconFst::empty();
        let mut personal = PersonalNgramStore::new();
        // Populate bare unigrams with count >= 2 for "hiện", "thế", "thêm" elsewhere.
        for _ in 0..3 {
            personal.record("vi", "đã", "hiện");
            personal.record("vi", "như", "thế");
            personal.record("vi", "cho", "thêm");
        }
        assert!(personal.unigram_count("vi", "hiện") >= 2);
        assert!(personal.unigram_count("vi", "thế") >= 2);
        assert!(personal.unigram_count("vi", "thêm") >= 2);

        let tr = TextReplacementEngine::new();
        let spatial = SpatialModel::new();

        let run = |prev1: &str, typed: &str| {
            autocorrect_word(&AutocorrectContext {
                lang_code: LANG_VI,
                prev2: "",
                prev1,
                typed_word: typed,
                raw_word: "",
                touch_x: &[],
                touch_y: &[],
                en_fst: &empty,
                vi_fst: &vi_fst,
                ko_fst: &empty,
                vi_folded_fst: &vi_folded_fst,
                ko_jamo_fst: &empty,
                vi_ngram_fst: &vi_ngram_fst,
                ko_ngram_fst: &empty,
                en_ngram_fst: &empty,
                en_misspellings_fst: &empty,
                ko_spacing_fst: &empty,
                ko_hanja_fst: &empty,
                personal_ngrams: &personal,
                text_replacement: &tr,
                spatial: &spatial,
                vi_telex_config: ViTelexConfig::default(),
                bilingual_en_vi: false,
                ko_hanja_enabled: true,
                ko_double_tap_tense: false,
            })
        };

        // 1. Valid untoned accented words are protected without strong context bigram support.
        for w in ["hiên", "thê", "xuôi", "trêu", "nghiên"] {
            assert_eq!(
                run("", w),
                None,
                "untoned accented word '{w}' must be protected when prev1 is empty"
            );
        }

        // 2. Populated personal_ngrams unigrams (count >= 2 for "hiện"/"thế"/"thêm") must NOT
        //    bypass context-bigram confirmation after unrelated prev1 ("ngồi hiên", "phu thê").
        assert_eq!(run("ngồi", "hiên"), None);
        assert_eq!(run("phu", "thê"), None);

        // 3. Vowel-modifier drops ("thê" -> "the" untoned, or "thê" -> "thẻ" wrong vowel modifier)
        //    must NEVER pass UntonedAccented even when a strong context bigram exists.
        assert_eq!(run("cái", "thê"), None);

        // 4. When a strong context bigram confirms the exact toned form AND typed has no bigram
        //    support, the missed tone IS repaired.
        assert_eq!(run("thực", "hiên").as_deref(), Some("hiện"));
        assert_eq!(run("như", "thê").as_deref(), Some("thế"));

        // 5. When the typed untoned form itself has context bigram support ("mái hiên"),
        //    it remains protected even if ("mái", "hiện") also exists.
        assert_eq!(run("mái", "hiên"), None);

        // 6. Valid vi.fst words with freq >= 15_000 are NOT overwritten by higher-freq 1-edit neighbors.
        assert_eq!(run("", "phảu"), None);

        // 7. Rare < 15_000 corpus noise ("nau" = 12_000) still repairs with context ("hôm nau" -> "nay").
        assert_eq!(run("hôm", "nau").as_deref(), Some("nay"));
    }
}
