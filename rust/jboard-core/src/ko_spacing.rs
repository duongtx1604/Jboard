//! Zero-GC Korean auto-spacing splitter inspired by `soyspacing` cohesion
//! combined with `LexiconFst` (`ko_fst`, `ko_ngram_fst`, `ko_spacing_fst`).
//!
//! Operates strictly on stack-allocated fixed buffers (`MAX_SPACING_SYLLABLES = 8`)
//! so boundary detection incurs zero heap allocations on the typing hot path.

use crate::lexicon_fst::LexiconFst;

/// Minimum Hangul syllable count eligible for auto-spacing.
pub const MIN_SPACING_SYLLABLES: usize = 3;

/// Maximum Hangul syllable count eligible for auto-spacing.
pub const MAX_SPACING_SYLLABLES: usize = 8;

/// Unigram normalization constant (`ln(freq) - LOG_UNIGRAM_NORM` is negative for all
/// dictionary frequencies up to ~9M, naturally penalizing unnecessary extra splits).
const LOG_UNIGRAM_NORM: f64 = 16.0;

/// Unigram log-probability assigned to out-of-vocabulary tokens.
const OOV_WORD_SCORE: f64 = -15.5;

/// Additional penalty for an OOV 1-syllable fragment so rare/unknown single syllables
/// never cause spurious splits.
const OOV_SINGLE_SYL_EXTRA_PENALTY: f64 = -3.0;

/// Mild penalty for a known 1-syllable token unless supported by bigram or cohesion.
const KNOWN_SINGLE_SYL_PENALTY: f64 = -0.65;

/// Penalty for two consecutive 1-syllable tokens (`1 + 1`), preventing over-splitting
/// valid 2-syllable words like `뭐해` into `뭐 해` unless very strong boundary cohesion
/// (such as `할 수`) justifies it.
const CONSECUTIVE_SINGLE_SYL_PENALTY: f64 = -5.5;

/// Smoothing constant for soyspacing boundary cohesion odds ratio.
const COHESION_SMOOTHING: f64 = 200.0;

/// Weight of soyspacing boundary log-odds at each candidate space boundary.
const COHESION_WEIGHT: f64 = 3.0;

/// Weight of bigram log-evidence from `ko_ngram_fst` (`<w1>\t<w2>`).
const BIGRAM_WEIGHT: f64 = 0.38;

/// Log-frequency floor subtracted from bigram weights so low-count incidental bigrams
/// do not overwhelm unigram/cohesion evidence.
const LOG_BIGRAM_FLOOR: f64 = 4.0;

/// Base penalty per inserted space (prevents over-splitting weak candidates).
const SPLIT_BASE_PENALTY: f64 = 0.85;

/// Minimum margin by which the best spaced segmentation must beat the unspaced word.
const MIN_SPLIT_MARGIN: f64 = 0.35;

/// Extra protection bonus for a single dictionary word present in `ko_fst`.
const WHOLE_WORD_PROTECTION: f64 = 1.25;

/// Canonical single-word protection threshold: ultra-high-frequency single dictionary
/// entries (e.g. `안녕하세요`, `감사합니다`, `죄송합니다`) are never split.
const CORE_WORD_PROTECT_FREQ: u64 = 800_000;

/// Result of a Korean auto-spacing split.
#[derive(Debug, Clone, PartialEq)]
pub struct KoSpacingResult {
    /// Spaced Korean phrase (e.g. `"먹고 싶어"`).
    pub spaced: String,
    /// Relative improvement of the spaced segmentation over keeping the input unspaced.
    pub score_gain: f64,
    /// Number of spaces inserted (`>= 1`).
    pub space_count: usize,
    /// Bitmask of space positions (`bit i` means space after syllable `i`).
    pub boundary_mask: u8,
}

#[inline]
fn is_hangul_syllable(ch: char) -> bool {
    ('\u{AC00}'..='\u{D7A3}').contains(&ch)
}

/// Formats `"{left}{sep as char}{right}"` into a stack buffer without heap allocation.
#[inline]
fn format_joined_key<'a>(
    buf: &'a mut [u8; 64],
    left: &str,
    sep: u8,
    right: &str,
) -> Option<&'a str> {
    let lb = left.as_bytes();
    let rb = right.as_bytes();
    let total = lb.len() + 1 + rb.len();
    if total > buf.len() {
        return None;
    }
    buf[..lb.len()].copy_from_slice(lb);
    buf[lb.len()] = sep;
    buf[lb.len() + 1..total].copy_from_slice(rb);
    std::str::from_utf8(&buf[..total]).ok()
}

/// Computes the soyspacing boundary cohesion log-odds at boundary `b` (between syllable
/// `b - 1` and syllable `b`) using `ko_spacing_fst`.
///
/// Positive values favor inserting a space at `b`; negative values favor keeping
/// syllables `b - 1` and `b` joined inside a single eojeol.
#[inline]
fn boundary_cohesion_log_odds(
    input: &str,
    offsets: &[usize; MAX_SPACING_SYLLABLES + 1],
    n: usize,
    b: usize,
    ko_spacing_fst: &LexiconFst,
) -> (f64, f64, f64) {
    if ko_spacing_fst.is_empty() || b == 0 || b >= n {
        return (0.0, 0.0, 0.0);
    }

    let mut key_buf = [0u8; 64];
    let mut space_ev = 0.0f64;
    let mut join_ev = 0.0f64;

    // 1+1 boundary window: "<c[b-1]> <c[b]>"
    let l1 = &input[offsets[b - 1]..offsets[b]];
    let r1 = &input[offsets[b]..offsets[b + 1]];
    if let Some(k) = format_joined_key(&mut key_buf, l1, b' ', r1) {
        if let Some(cnt) = ko_spacing_fst.get_exact(k) {
            space_ev += (cnt as f64) * 1.0;
        }
    }

    // 2+1 boundary window: "<c[b-2..b]> <c[b]>"
    if b >= 2 {
        let l2 = &input[offsets[b - 2]..offsets[b]];
        if let Some(k) = format_joined_key(&mut key_buf, l2, b' ', r1) {
            if let Some(cnt) = ko_spacing_fst.get_exact(k) {
                space_ev += (cnt as f64) * 3.0;
            }
        }
    }

    // 1+2 boundary window: "<c[b-1]> <c[b..b+2]>"
    if b + 2 <= n {
        let r2 = &input[offsets[b]..offsets[b + 2]];
        if let Some(k) = format_joined_key(&mut key_buf, l1, b' ', r2) {
            if let Some(cnt) = ko_spacing_fst.get_exact(k) {
                space_ev += (cnt as f64) * 3.0;
            }
        }
    }

    // In-word 2-syllable substring straddling b: "<c[b-1..b+1]>"
    let j2 = &input[offsets[b - 1]..offsets[b + 1]];
    if let Some(cnt) = ko_spacing_fst.get_exact(j2) {
        join_ev += (cnt as f64) * 1.5;
    }

    // In-word 3-syllable substring straddling b on the left: "<c[b-2..b+1]>"
    if b >= 2 {
        let j3l = &input[offsets[b - 2]..offsets[b + 1]];
        if let Some(cnt) = ko_spacing_fst.get_exact(j3l) {
            join_ev += (cnt as f64) * 3.0;
        }
    }

    // In-word 3-syllable substring straddling b on the right: "<c[b-1..b+2]>"
    if b + 2 <= n {
        let j3r = &input[offsets[b - 1]..offsets[b + 2]];
        if let Some(cnt) = ko_spacing_fst.get_exact(j3r) {
            join_ev += (cnt as f64) * 3.0;
        }
    }

    let total = space_ev + join_ev;
    if total <= 0.0 {
        return (0.0, 0.0, 0.0);
    }

    let p_space = (space_ev + COHESION_SMOOTHING) / (total + 2.0 * COHESION_SMOOTHING);
    let log_odds = (p_space / (1.0 - p_space)).ln().clamp(-4.0, 4.0);
    (log_odds, space_ev, join_ev)
}

/// Computes unigram log-score for a candidate token `word` of `syl_len` syllables.
#[inline]
fn word_unigram_score(word: &str, syl_len: usize, ko_fst: &LexiconFst) -> f64 {
    if let Some(freq) = ko_fst.get_exact(word) {
        if freq > 0 {
            let mut s = (freq as f64).ln() - LOG_UNIGRAM_NORM;
            if syl_len == 1 {
                s += KNOWN_SINGLE_SYL_PENALTY;
            }
            return s;
        }
    }
    if syl_len == 1 {
        OOV_WORD_SCORE + OOV_SINGLE_SYL_EXTRA_PENALTY
    } else {
        OOV_WORD_SCORE
    }
}

/// Computes bigram bonus for adjacent tokens `(w1, w2)` using `ko_ngram_fst`.
#[inline]
fn bigram_transition_score(w1: &str, w2: &str, ko_ngram_fst: &LexiconFst) -> f64 {
    if ko_ngram_fst.is_empty() {
        return 0.0;
    }
    let mut key_buf = [0u8; 64];
    if let Some(k) = format_joined_key(&mut key_buf, w1, b'\t', w2) {
        if let Some(weight) = ko_ngram_fst.get_exact(k) {
            if weight > 0 {
                return BIGRAM_WEIGHT * ((weight as f64).ln() - LOG_BIGRAM_FLOOR).max(0.0);
            }
        }
    }
    0.0
}

/// Zero-allocation Korean boundary finder.
///
/// Returns `Some((boundary_mask, score_gain))` when splitting `input` improves the
/// combined unigram + bigram + soyspacing cohesion objective over keeping `input`
/// unspaced. Bit `i` in `boundary_mask` (`0 <= i < n - 1`) indicates inserting a space
/// immediately after syllable `i`.
///
/// Returns `None` if `input` is not pure Hangul syllables, outside `3..=8` syllables,
/// or best kept unspaced (e.g. valid single dictionary words).
pub fn find_ko_space_boundaries(
    input: &str,
    ko_fst: &LexiconFst,
    ko_ngram_fst: &LexiconFst,
    ko_spacing_fst: &LexiconFst,
) -> Option<(u8, f64)> {
    let mut offsets = [0usize; MAX_SPACING_SYLLABLES + 1];
    let mut n = 0usize;

    for (byte_idx, ch) in input.char_indices() {
        if !is_hangul_syllable(ch) {
            return None;
        }
        if n >= MAX_SPACING_SYLLABLES {
            return None;
        }
        offsets[n] = byte_idx;
        n += 1;
    }
    if n < MIN_SPACING_SYLLABLES {
        return None;
    }
    offsets[n] = input.len();

    // Fast-path protection for canonical ultra-high-frequency single dictionary words
    // (e.g. `안녕하세요`, `감사합니다`, `죄송합니다`).
    let whole_freq = ko_fst.get_exact(input).unwrap_or(0);
    if whole_freq >= CORE_WORD_PROTECT_FREQ {
        return None;
    }

    // Precompute soyspacing boundary cohesion log-odds for each internal gap b in 1..n.
    let mut cohesion = [0.0f64; MAX_SPACING_SYLLABLES];
    for b in 1..n {
        let (log_odds, _, _) =
            boundary_cohesion_log_odds(input, &offsets, n, b, ko_spacing_fst);
        cohesion[b] = log_odds;
    }

    // Precompute unigram scores for all substrings s[i..j] (0 <= i < j <= n).
    let mut unigram = [[f64::NEG_INFINITY; MAX_SPACING_SYLLABLES + 1]; MAX_SPACING_SYLLABLES + 1];
    for i in 0..n {
        for j in (i + 1)..=n {
            let slice = &input[offsets[i]..offsets[j]];
            unigram[i][j] = word_unigram_score(slice, j - i, ko_fst);
        }
    }

    // 2D Viterbi DP:
    // dp[start][end] = best score for segmenting input[0..end] whose last token is input[start..end].
    let mut dp = [[f64::NEG_INFINITY; MAX_SPACING_SYLLABLES + 1]; MAX_SPACING_SYLLABLES + 1];
    let mut back_prev_start = [[0u8; MAX_SPACING_SYLLABLES + 1]; MAX_SPACING_SYLLABLES + 1];

    // Base cases: single unspaced prefix token input[0..end].
    for end in 1..=n {
        dp[0][end] = unigram[0][end];
    }

    // Transitions: append token w2 = input[start..end] after w1 = input[prev_s..start].
    for end in 2..=n {
        for start in 1..end {
            let w2 = &input[offsets[start]..offsets[end]];
            let w2_score = unigram[start][end];
            let coh_bonus = COHESION_WEIGHT * cohesion[start];

            let mut best = f64::NEG_INFINITY;
            let mut best_ps = 0u8;

            for prev_s in 0..start {
                let prev_dp = dp[prev_s][start];
                if !prev_dp.is_finite() {
                    continue;
                }
                let w1 = &input[offsets[prev_s]..offsets[start]];
                let bg = bigram_transition_score(w1, w2, ko_ngram_fst);
                let single_pair_penalty = if (start - prev_s) == 1 && (end - start) == 1 {
                    CONSECUTIVE_SINGLE_SYL_PENALTY
                } else {
                    0.0
                };
                let cand = prev_dp + w2_score + bg + coh_bonus + single_pair_penalty
                    - SPLIT_BASE_PENALTY;
                if cand > best {
                    best = cand;
                    best_ps = prev_s as u8;
                }
            }

            dp[start][end] = best;
            back_prev_start[start][end] = best_ps;
        }
    }

    // Compare best spaced segmentation (start >= 1) against unspaced whole word (start == 0).
    let unspaced_score = dp[0][n] + if whole_freq > 0 { WHOLE_WORD_PROTECTION } else { 0.0 };

    let mut best_spaced_score = f64::NEG_INFINITY;
    let mut best_last_start = 0usize;
    for start in 1..n {
        if dp[start][n] > best_spaced_score {
            best_spaced_score = dp[start][n];
            best_last_start = start;
        }
    }

    let gain = best_spaced_score - unspaced_score;
    if best_last_start == 0 || !gain.is_finite() || gain < MIN_SPLIT_MARGIN {
        return None;
    }

    // Reconstruct boundary bitmask (bit i => space after syllable i, i.e., before syllable i+1).
    let mut mask = 0u8;
    let mut cur_end = n;
    let mut cur_start = best_last_start;
    while cur_start > 0 {
        mask |= 1u8 << (cur_start - 1);
        let ps = back_prev_start[cur_start][cur_end] as usize;
        cur_end = cur_start;
        cur_start = ps;
    }

    if mask == 0 {
        return None;
    }

    Some((mask, gain))
}

/// Splits an unspaced Korean Hangul phrase into a spaced phrase with full metadata,
/// returning `None` if no split is warranted.
pub fn split_ko_phrase(
    input: &str,
    ko_fst: &LexiconFst,
    ko_ngram_fst: &LexiconFst,
    ko_spacing_fst: &LexiconFst,
) -> Option<KoSpacingResult> {
    let (mask, score_gain) =
        find_ko_space_boundaries(input, ko_fst, ko_ngram_fst, ko_spacing_fst)?;
    let space_count = mask.count_ones() as usize;
    let mut spaced = String::with_capacity(input.len() + space_count);

    for (idx, ch) in input.chars().enumerate() {
        spaced.push(ch);
        if idx < MAX_SPACING_SYLLABLES && (mask & (1u8 << idx)) != 0 {
            spaced.push(' ');
        }
    }

    Some(KoSpacingResult {
        spaced,
        score_gain,
        space_count,
        boundary_mask: mask,
    })
}

/// Convenience wrapper returning the spaced Korean phrase `Some(String)` or `None`
/// when `input` should remain unspaced.
#[inline]
pub fn auto_space_ko(
    input: &str,
    ko_fst: &LexiconFst,
    ko_ngram_fst: &LexiconFst,
    ko_spacing_fst: &LexiconFst,
) -> Option<String> {
    split_ko_phrase(input, ko_fst, ko_ngram_fst, ko_spacing_fst).map(|r| r.spaced)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::path::Path;

    fn load_real_fsts() -> (LexiconFst, LexiconFst, LexiconFst) {
        let fst_dir = Path::new(env!("CARGO_MANIFEST_DIR")).join("../../app/src/main/assets/fst");
        let ko = LexiconFst::from_bytes(std::fs::read(fst_dir.join("ko.fst")).unwrap()).unwrap();
        let ngram =
            LexiconFst::from_bytes(std::fs::read(fst_dir.join("ko_ngrams.fst")).unwrap()).unwrap();
        let spacing =
            LexiconFst::from_bytes(std::fs::read(fst_dir.join("ko_spacing.fst")).unwrap()).unwrap();
        (ko, ngram, spacing)
    }

    #[test]
    fn test_real_fst_required_phrases_split() {
        let (ko, ngram, spacing) = load_real_fsts();
        let cases = [
            ("먹고싶어", "먹고 싶어"),
            ("자고싶어", "자고 싶어"),
            ("오늘뭐해", "오늘 뭐해"),
            ("잘지내", "잘 지내"),
            ("보고싶어", "보고 싶어"),
            ("가고싶어", "가고 싶어"),
        ];
        for (inp, expected) in cases {
            assert_eq!(
                auto_space_ko(inp, &ko, &ngram, &spacing).as_deref(),
                Some(expected),
                "expected `{inp}` -> `{expected}`"
            );
        }
    }

    #[test]
    fn test_real_fst_required_single_words_never_oversplit() {
        let (ko, ngram, spacing) = load_real_fsts();
        let single_words = [
            "안녕하세요",
            "감사합니다",
            "대한민국",
            "비밀번호",
            "죄송합니다",
            "반갑습니다",
            "축하합니다",
            "고맙습니다",
            "사랑해요",
            "괜찮아요",
            "수고하세요",
            "알겠습니다",
            "도착했어요",
            "출발했어요",
            "한국어",
            "화이팅",
            "다녀오세요",
            "확인했어요",
            "기다릴게요",
        ];
        for word in single_words {
            assert_eq!(
                auto_space_ko(word, &ko, &ngram, &spacing),
                None,
                "must not over-split valid single dictionary word `{word}`"
            );
        }
    }

    #[test]
    fn test_real_fst_polite_and_conversational_phrases() {
        let (ko, ngram, spacing) = load_real_fsts();
        let cases = [
            ("하고싶어", "하고 싶어"),
            ("먹고싶어요", "먹고 싶어요"),
            ("보고싶어요", "보고 싶어요"),
            ("가고싶어요", "가고 싶어요"),
            ("자고싶어요", "자고 싶어요"),
            ("오늘저녁", "오늘 저녁"),
            ("다음주에", "다음 주에"),
            ("너무좋아", "너무 좋아"),
        ];
        for (inp, expected) in cases {
            assert_eq!(
                auto_space_ko(inp, &ko, &ngram, &spacing).as_deref(),
                Some(expected),
                "expected `{inp}` -> `{expected}`"
            );
        }
    }

    #[test]
    fn test_real_fst_three_word_split_metadata() {
        let (ko, ngram, spacing) = load_real_fsts();
        let res = split_ko_phrase("할수있어", &ko, &ngram, &spacing)
            .expect("expected 3-word split for 할수있어");
        assert_eq!(res.spaced, "할 수 있어");
        assert_eq!(res.space_count, 2);
        // Space after syllable 0 ('할') and syllable 1 ('수') => bits 0 and 1.
        assert_eq!(res.boundary_mask, 0b0011);
        assert!(res.score_gain >= MIN_SPLIT_MARGIN);
    }

    #[test]
    fn test_zero_alloc_boundary_mask_api() {
        let (ko, ngram, spacing) = load_real_fsts();
        let (mask, gain) = find_ko_space_boundaries("먹고싶어", &ko, &ngram, &spacing)
            .expect("expected boundary for 먹고싶어");
        // Space after syllable 1 ('고') => bit 1.
        assert_eq!(mask, 1u8 << 1);
        assert!(gain >= MIN_SPLIT_MARGIN);
    }

    #[test]
    fn test_max_length_8_syllables_supported() {
        let (ko, ngram, spacing) = load_real_fsts();
        let res = split_ko_phrase("오늘저녁너무좋아", &ko, &ngram, &spacing)
            .expect("expected 8-syllable phrase to split");
        assert_eq!(res.spaced, "오늘 저녁 너무 좋아");
        assert_eq!(res.space_count, 3);
    }

    #[test]
    fn test_short_inputs_below_min_syllables_return_none() {
        let (ko, ngram, spacing) = load_real_fsts();
        for inp in ["", "안", "잘", "먹고", "오늘", "안녕"] {
            assert_eq!(
                auto_space_ko(inp, &ko, &ngram, &spacing),
                None,
                "input `{inp}` (< 3 syllables) must return None"
            );
        }
    }

    #[test]
    fn test_long_inputs_above_max_syllables_return_none() {
        let (ko, ngram, spacing) = load_real_fsts();
        // 9 syllables exceeds MAX_SPACING_SYLLABLES (8).
        assert_eq!(
            auto_space_ko("오늘저녁에뭐먹을까", &ko, &ngram, &spacing),
            None
        );
    }

    #[test]
    fn test_non_hangul_and_mixed_inputs_return_none() {
        let (ko, ngram, spacing) = load_real_fsts();
        let invalid = [
            "hello",
            "먹고 싶어",
            "먹고싶어!",
            "먹고싶어1",
            "ㅋㅋㅋ",
            "ㅎㅎㅎㅎ",
            "먹고싶ㅇ",
            "a먹고싶어",
            "1234",
        ];
        for inp in invalid {
            assert_eq!(
                auto_space_ko(inp, &ko, &ngram, &spacing),
                None,
                "non-pure-Hangul input `{inp}` must return None"
            );
        }
    }

    #[test]
    fn test_empty_fsts_never_hallucinate_spaces() {
        let empty = LexiconFst::empty();
        for inp in ["먹고싶어", "오늘뭐해", "잘지내", "안녕하세요"] {
            assert_eq!(auto_space_ko(inp, &empty, &empty, &empty), None);
        }
    }

    #[test]
    fn test_synthetic_soyspacing_cohesion_drives_split_without_ngrams() {
        let ko = LexiconFst::build_from_pairs(&[
            ("먹고싶어", 500_000),
            ("먹고", 300_000),
            ("싶어", 320_000),
        ])
        .unwrap();
        let ngram = LexiconFst::empty();
        let spacing = LexiconFst::build_from_pairs(&[
            ("고 싶", 150_000),
            ("먹고 싶", 145_000),
            ("고 싶어", 140_000),
            ("먹고", 180_000),
            ("싶어", 180_000),
            ("고싶", 2_000),
        ])
        .unwrap();

        assert_eq!(
            auto_space_ko("먹고싶어", &ko, &ngram, &spacing).as_deref(),
            Some("먹고 싶어")
        );
    }

    #[test]
    fn test_synthetic_in_word_cohesion_prevents_oversplit() {
        let ko = LexiconFst::build_from_pairs(&[
            ("비밀번호", 500_000),
            ("비밀", 400_000),
            ("번호", 400_000),
        ])
        .unwrap();
        let ngram = LexiconFst::empty();
        let spacing = LexiconFst::build_from_pairs(&[
            ("밀번", 50_000),
            ("비밀번", 45_000),
            ("밀번호", 45_000),
            ("밀 번", 100),
        ])
        .unwrap();

        assert_eq!(auto_space_ko("비밀번호", &ko, &ngram, &spacing), None);
    }

    #[test]
    fn test_synthetic_bigram_splits_oov_compound_without_spacing_fst() {
        let ko = LexiconFst::build_from_pairs(&[("오늘", 800_000), ("뭐해", 250_000)]).unwrap();
        let ngram = LexiconFst::build_from_pairs(&[("오늘\t뭐해", 120_000)]).unwrap();
        let spacing = LexiconFst::empty();

        assert_eq!(
            auto_space_ko("오늘뭐해", &ko, &ngram, &spacing).as_deref(),
            Some("오늘 뭐해")
        );
    }

    #[test]
    fn test_synthetic_core_word_protection_blocks_noisy_split() {
        let ko = LexiconFst::build_from_pairs(&[
            ("안녕하세요", 950_000),
            ("안녕", 980_000),
            ("하세요", 840_000),
        ])
        .unwrap();
        let ngram = LexiconFst::build_from_pairs(&[("안녕\t하세요", 900_000)]).unwrap();
        let spacing = LexiconFst::build_from_pairs(&[("안녕 하", 120_000)]).unwrap();

        assert_eq!(auto_space_ko("안녕하세요", &ko, &ngram, &spacing), None);
    }

    #[test]
    fn test_synthetic_oov_gibberish_not_split() {
        let ko = LexiconFst::build_from_pairs(&[("오늘", 800_000), ("먹고", 300_000)]).unwrap();
        let ngram = LexiconFst::empty();
        let spacing = LexiconFst::empty();

        assert_eq!(auto_space_ko("뷁궭뛟쉚", &ko, &ngram, &spacing), None);
    }

    #[test]
    fn test_synthetic_consecutive_single_syllable_guard() {
        let ko = LexiconFst::build_from_pairs(&[
            ("오늘", 850_000),
            ("뭐해", 250_000),
            ("뭐", 650_000),
            ("해", 400_000),
        ])
        .unwrap();
        let ngram =
            LexiconFst::build_from_pairs(&[("오늘\t뭐", 200_000), ("뭐\t해", 190_000)]).unwrap();
        let spacing = LexiconFst::build_from_pairs(&[("뭐해", 250), ("뭐 해", 150)]).unwrap();

        assert_eq!(
            auto_space_ko("오늘뭐해", &ko, &ngram, &spacing).as_deref(),
            Some("오늘 뭐해")
        );
    }

    #[test]
    fn test_synthetic_valid_one_plus_two_split_allowed() {
        let ko = LexiconFst::build_from_pairs(&[
            ("잘지내", 120_000),
            ("잘", 840_000),
            ("지내", 230_000),
        ])
        .unwrap();
        let ngram = LexiconFst::build_from_pairs(&[("잘\t지내", 180_000)]).unwrap();
        let spacing = LexiconFst::build_from_pairs(&[("잘 지", 2_000), ("잘지", 150)]).unwrap();

        assert_eq!(
            auto_space_ko("잘지내", &ko, &ngram, &spacing).as_deref(),
            Some("잘 지내")
        );
    }

    #[test]
    fn test_format_joined_key_stack_buffer_bounds() {
        let mut buf = [0u8; 64];
        assert_eq!(
            format_joined_key(&mut buf, "먹고", b'\t', "싶어"),
            Some("먹고\t싶어")
        );
        assert_eq!(
            format_joined_key(&mut buf, "고", b' ', "싶"),
            Some("고 싶")
        );
        // Oversized inputs (> 64 bytes combined) safely return None without panicking.
        let long = "가".repeat(15); // 45 bytes
        assert_eq!(format_joined_key(&mut buf, &long, b' ', &long), None);
    }
}
