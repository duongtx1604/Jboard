//! Offline Sino-Korean Hanja lookup backed by `ko_hanja.fst` (`<hangul>\t<hanja> -> weight`).
//!
//! Queries the memory-mapped Unihan/Sino-Korean FST without network access and returns
//! ranked Hanja candidates for valid Hangul syllable inputs.

use crate::lexicon_fst::LexiconFst;

/// Default maximum number of Hanja candidates returned per query.
pub const DEFAULT_HANJA_LIMIT: usize = 8;

/// Ranked Hanja candidate for a Hangul reading.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HanjaCandidate {
    /// Sino-Korean Hanja string (e.g. `"韓國"`, `"時間"`).
    pub hanja: String,
    /// Matched Hangul reading (e.g. `"한국"`, `"시간"`).
    pub reading: String,
    /// Corpus / Unihan priority weight from `ko_hanja.fst`.
    pub weight: u64,
}

#[inline]
fn is_hangul_syllable(ch: char) -> bool {
    ('\u{AC00}'..='\u{D7A3}').contains(&ch)
}

/// Returns `true` if `s` is non-empty and consists exclusively of composed Hangul syllables
/// (`U+AC00..=U+D7A3`).
#[inline]
pub fn is_valid_hanja_query(s: &str) -> bool {
    !s.is_empty() && s.chars().all(is_hangul_syllable)
}

/// Looks up exact Sino-Korean Hanja candidates for `hangul` in `ko_hanja_fst`,
/// returning up to `limit` candidates sorted by descending priority weight.
///
/// Non-Hangul inputs (ASCII, punctuation, compatibility jamo, mixed text) or empty
/// strings return an empty `Vec`.
pub fn lookup_hanja(
    hangul: &str,
    ko_hanja_fst: &LexiconFst,
    limit: usize,
) -> Vec<HanjaCandidate> {
    if limit == 0 || ko_hanja_fst.is_empty() {
        return Vec::new();
    }
    let trimmed = hangul.trim();
    if !is_valid_hanja_query(trimmed) {
        return Vec::new();
    }

    ko_hanja_fst
        .lookup_mapped_exact(trimmed, limit)
        .into_iter()
        .map(|(hanja, weight)| HanjaCandidate {
            hanja,
            reading: trimmed.to_owned(),
            weight,
        })
        .collect()
}

/// Convenience wrapper returning only the ranked Hanja strings for `hangul`
/// (e.g. `"한국"` -> `["韓國", ...]`).
pub fn lookup_hanja_words(
    hangul: &str,
    ko_hanja_fst: &LexiconFst,
    limit: usize,
) -> Vec<String> {
    if limit == 0 || ko_hanja_fst.is_empty() {
        return Vec::new();
    }
    let trimmed = hangul.trim();
    if !is_valid_hanja_query(trimmed) {
        return Vec::new();
    }

    ko_hanja_fst
        .lookup_mapped_exact(trimmed, limit)
        .into_iter()
        .map(|(hanja, _)| hanja)
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::path::Path;

    fn load_real_hanja_fst() -> LexiconFst {
        let path = Path::new(env!("CARGO_MANIFEST_DIR"))
            .join("../../app/src/main/assets/fst/ko_hanja.fst");
        let bytes = std::fs::read(&path).expect("ko_hanja.fst asset must exist");
        LexiconFst::from_bytes(bytes).expect("ko_hanja.fst must parse cleanly")
    }

    #[test]
    fn test_real_fst_core_sino_korean_words() {
        let fst = load_real_hanja_fst();

        let cases = [
            ("한국", "韓國"),
            ("시간", "時間"),
            ("자유", "自由"),
            ("문제", "問題"),
            ("대한민국", "大韓民國"),
            ("한자", "漢字"),
        ];

        for (hangul, expected_hanja) in cases {
            let results = lookup_hanja(hangul, &fst, DEFAULT_HANJA_LIMIT);
            assert!(
                results.iter().any(|c| c.hanja == expected_hanja),
                "expected `{expected_hanja}` for `{hangul}`, got: {results:?}"
            );
            assert!(results.iter().all(|c| c.reading == hangul));
        }
    }

    #[test]
    fn test_real_fst_top_candidate_priority() {
        let fst = load_real_hanja_fst();

        let kr = lookup_hanja("한국", &fst, 3);
        assert_eq!(kr.first().map(|c| c.hanja.as_str()), Some("韓國"));

        let time = lookup_hanja("시간", &fst, 3);
        assert_eq!(time.first().map(|c| c.hanja.as_str()), Some("時間"));
    }

    #[test]
    fn test_real_fst_homophone_ranking_and_taboo_filtering() {
        let fst = load_real_hanja_fst();

        // 시간 returns 時間 and NEVER contains 屍姦
        let sigan = lookup_hanja_words("시간", &fst, DEFAULT_HANJA_LIMIT);
        assert_eq!(sigan.first().map(String::as_str), Some("時間"));
        assert!(
            !sigan.iter().any(|h| h == "屍姦"),
            "시간 must never suggest taboo 屍姦, got: {sigan:?}"
        );

        // 수도 top-2 contains 首都
        let sudo = lookup_hanja_words("수도", &fst, 2);
        assert!(
            sudo.iter().any(|h| h == "首都"),
            "expected 수도 top-2 to contain 首都, got: {sudo:?}"
        );

        // 의사 top-2 contains 醫師
        let uisa = lookup_hanja_words("의사", &fst, 2);
        assert!(
            uisa.iter().any(|h| h == "醫師"),
            "expected 의사 top-2 to contain 醫師, got: {uisa:?}"
        );

        // 사과 top-2 contains 沙果 or 謝過
        let sagwa = lookup_hanja_words("사과", &fst, 2);
        assert!(
            sagwa.iter().any(|h| h == "沙果" || h == "謝過"),
            "expected 사과 top-2 to contain 沙果 or 謝過, got: {sagwa:?}"
        );

        // 대화 #1 is 對話
        let daehwa = lookup_hanja_words("대화", &fst, DEFAULT_HANJA_LIMIT);
        assert_eq!(
            daehwa.first().map(String::as_str),
            Some("對話"),
            "expected 대화 #1 to be 對話, got: {daehwa:?}"
        );

        // 기자 #1 is 記者
        let gija = lookup_hanja_words("기자", &fst, DEFAULT_HANJA_LIMIT);
        assert_eq!(
            gija.first().map(String::as_str),
            Some("記者"),
            "expected 기자 #1 to be 記者, got: {gija:?}"
        );

        // 은행 top-2 contains 銀行
        let eunhaeng = lookup_hanja_words("은행", &fst, 2);
        assert!(
            eunhaeng.iter().any(|h| h == "銀行"),
            "expected 은행 top-2 to contain 銀行, got: {eunhaeng:?}"
        );

        // 도착 #1 is 到着 and never 倒錯
        let dochak = lookup_hanja_words("도착", &fst, DEFAULT_HANJA_LIMIT);
        assert_eq!(
            dochak.first().map(String::as_str),
            Some("到着"),
            "expected 도착 #1 to be 到着, got: {dochak:?}"
        );
        assert!(
            !dochak.iter().any(|h| h == "倒錯"),
            "도착 must never suggest 倒錯, got: {dochak:?}"
        );

        // Pure-Korean 사랑 should not return obscure 舍廊
        let sarang = lookup_hanja_words("사랑", &fst, DEFAULT_HANJA_LIMIT);
        assert!(
            !sarang.iter().any(|h| h == "舍廊"),
            "사랑 must not suggest obscure 舍廊, got: {sarang:?}"
        );
    }

    #[test]
    fn test_real_fst_single_syllable_hanja_budget() {
        let fst = load_real_hanja_fst();

        // Core single-syllable Hanja must never be evicted by multi-syllable words
        let core_singles = [
            ("한", "韓"),
            ("국", "國"),
            ("대", "大"),
            ("인", "人"),
            ("일", "一"),
            ("월", "月"),
            ("화", "火"),
            ("수", "水"),
            ("목", "目"),
            ("금", "金"),
            ("토", "土"),
            ("년", "年"),
            ("시", "時"),
            ("분", "分"),
            ("중", "中"),
            ("상", "上"),
            ("하", "下"),
        ];

        for (syl, expected) in core_singles {
            let results = lookup_hanja_words(syl, &fst, DEFAULT_HANJA_LIMIT);
            assert!(
                !results.is_empty(),
                "single syllable `{syl}` must return valid Hanja"
            );
            assert!(
                results.iter().any(|h| h == expected),
                "expected `{expected}` in single-syllable results for `{syl}`, got: {results:?}"
            );
        }
    }

    #[test]
    fn test_real_fst_native_word_sarang_lookup() {
        let fst = load_real_hanja_fst();
        // Native Korean word `사랑` should not panic or crash; verify clean deterministic output.
        let results = lookup_hanja("사랑", &fst, DEFAULT_HANJA_LIMIT);
        for cand in &results {
            assert_eq!(cand.reading, "사랑");
            assert!(!cand.hanja.is_empty());
            assert!(cand.weight > 0);
        }
    }

    #[test]
    fn test_lookup_hanja_words_convenience_and_limit() {
        let fst = LexiconFst::build_from_pairs(&[
            ("수도\t首都", 900_000),
            ("수도\t水道", 700_000),
            ("수도\t修道", 500_000),
        ])
        .unwrap();

        let top2 = lookup_hanja_words("수도", &fst, 2);
        assert_eq!(top2, vec!["首都".to_owned(), "水道".to_owned()]);

        let top0 = lookup_hanja_words("수도", &fst, 0);
        assert!(top0.is_empty());
    }

    #[test]
    fn test_lookup_hanja_rejects_invalid_and_empty_inputs() {
        let fst = load_real_hanja_fst();
        for invalid in ["", "   ", "korea", "한국1", "ㅎㄱ", "한국\t韓國", "한국!"] {
            assert!(
                lookup_hanja(invalid, &fst, 5).is_empty(),
                "expected empty result for invalid query `{invalid}`"
            );
            assert!(lookup_hanja_words(invalid, &fst, 5).is_empty());
        }
    }

    #[test]
    fn test_lookup_hanja_empty_fst_and_trimmed_input() {
        let empty = LexiconFst::empty();
        assert!(lookup_hanja("한국", &empty, 5).is_empty());
        assert!(lookup_hanja_words("한국", &empty, 5).is_empty());

        let fst = LexiconFst::build_from_pairs(&[("자유\t自由", 850_000)]).unwrap();
        let trimmed = lookup_hanja(" 자유 ", &fst, 5);
        assert_eq!(trimmed.len(), 1);
        assert_eq!(trimmed[0].hanja, "自由");
        assert_eq!(trimmed[0].reading, "자유");
        assert_eq!(trimmed[0].weight, 850_000);
    }

    #[test]
    fn test_is_valid_hanja_query() {
        assert!(is_valid_hanja_query("한국"));
        assert!(is_valid_hanja_query("대한민국"));
        assert!(!is_valid_hanja_query(""));
        assert!(!is_valid_hanja_query("ㄱㄴ"));
        assert!(!is_valid_hanja_query("한국A"));
        assert!(!is_valid_hanja_query("韓國"));
    }
}
