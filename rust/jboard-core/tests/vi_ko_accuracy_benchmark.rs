//! Integration accuracy & latency tests for Vietnamese tone-insensitive lookup,
//! Korean Jamo-NFD prefix lookup, VI/KO n-gram next-word prediction, and personal
//! bigram learning against the real generated FST assets in `app/src/main/assets/fst/`.

use jboard_core::jni_bridge::{JboardCoreState, LANG_KO, LANG_VI};
use jboard_core::{
    decompose_ko_jamo, fold_vi_ascii, KoHangulEngine, LexiconFst, PersonalNgramStore, SpatialModel,
    TextReplacementEngine, ViTelexEngine, PERSONAL_BIGRAMS_FILE,
};
use std::fs::{self, File};
use std::os::unix::io::AsRawFd;
use std::path::{Path, PathBuf};
use std::time::Instant;

fn fst_assets_dir() -> PathBuf {
    Path::new(env!("CARGO_MANIFEST_DIR")).join("../../app/src/main/assets/fst")
}

fn mmap_asset(name: &str) -> LexiconFst {
    let path = fst_assets_dir().join(name);
    let file = File::open(&path)
        .unwrap_or_else(|e| panic!("failed to open real FST asset {}: {e}", path.display()));
    let len = file
        .metadata()
        .unwrap_or_else(|e| panic!("failed to stat {}: {e}", path.display()))
        .len() as usize;
    assert!(len > 0, "FST asset {} must be non-empty", path.display());
    LexiconFst::from_fd(file.as_raw_fd(), 0, len)
        .unwrap_or_else(|e| panic!("failed to mmap {}: {e}", path.display()))
}

fn load_real_state(state_dir: PathBuf) -> JboardCoreState {
    let mut personal_ngrams = PersonalNgramStore::new();
    if !state_dir.as_os_str().is_empty() {
        let _ = personal_ngrams.load_from_file(&state_dir.join(PERSONAL_BIGRAMS_FILE));
    }
    JboardCoreState {
        en_fst: mmap_asset("en.fst"),
        vi_fst: mmap_asset("vi.fst"),
        ko_fst: mmap_asset("ko.fst"),
        vi_folded_fst: mmap_asset("vi_folded.fst"),
        ko_jamo_fst: mmap_asset("ko_jamo.fst"),
        vi_ngram_fst: mmap_asset("vi_ngrams.fst"),
        ko_ngram_fst: mmap_asset("ko_ngrams.fst"),
        en_ngram_fst: mmap_asset("en_ngrams.fst"),
        en_misspellings_fst: mmap_asset("en_misspellings.fst"),
        ko_spacing_fst: mmap_asset("ko_spacing.fst"),
        ko_hanja_fst: mmap_asset("ko_hanja.fst"),
        personal_ngrams,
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

#[test]
fn test_real_vi_tone_insensitive_prefix_accuracy() {
    let state = load_real_state(PathBuf::new());

    // Plain ASCII queries (no diacritics) must surface top diacritic Vietnamese words.
    let cases: &[(&str, &str)] = &[
        ("khong", "không"),
        ("tieng", "tiếng"),
        ("viet", "việt"),
        ("nguoi", "người"),
        ("duoc", "được"),
        ("di", "đi"),
        ("chao", "chào"),
        ("cam", "cảm"),
    ];

    for &(ascii_prefix, expected_word) in cases {
        let suggestions = state.suggest(LANG_VI, ascii_prefix, 5);
        assert!(
            suggestions.iter().any(|w| w == expected_word),
            "VI tone-insensitive query '{ascii_prefix}' expected '{expected_word}' in top-5, got {suggestions:?}"
        );
    }

    // Exact diacritic queries must surface exact match (or compound starting with it) at top.
    for exact in &["tiếng", "việt", "không", "người"] {
        let suggestions = state.suggest(LANG_VI, exact, 3);
        assert!(
            suggestions.iter().any(|w| w == *exact),
            "VI exact diacritic query '{exact}' must include '{exact}' in top-3, got {suggestions:?}"
        );
        assert!(
            suggestions
                .first()
                .map(|w| w.starts_with(*exact))
                .unwrap_or(false),
            "VI exact diacritic query '{exact}' top suggestion must start with '{exact}', got {suggestions:?}"
        );
    }

    // Verify fold_vi_ascii matches vi_folded.fst lookup directly.
    let direct = state
        .vi_folded_fst
        .suggest_mapped_prefix(&fold_vi_ascii("Đường"), 5);
    assert!(
        direct.iter().any(|(w, _)| w == "đường"),
        "vi_folded.fst must return 'đường' for folded 'Đường', got {direct:?}"
    );
}

#[test]
fn test_real_ko_jamo_nfd_prefix_accuracy() {
    let state = load_real_state(PathBuf::new());

    // Mid-composition Hangul syllable or trailing Jamo must match full Korean words via ko_jamo.fst.
    let ha_hits = state.suggest(LANG_KO, "하", 8);
    assert!(
        !ha_hits.is_empty(),
        "KO Jamo-NFD query '하' must return suggestions"
    );
    assert!(
        ha_hits.iter().any(|w| w.starts_with('한') || w.starts_with('하') || w.starts_with('학')),
        "KO Jamo-NFD query '하' expected Hangul matches starting with 하/한/학, got {ha_hits:?}"
    );

    // Partial syllable + next consonant ("안ㄴ" -> "ㅇㅏㄴㄴ") must suggest "안녕" / "안녕하세요".
    let an_jamo_hits = state.suggest(LANG_KO, "안ㄴ", 5);
    assert!(
        an_jamo_hits.iter().any(|w| w.starts_with("안녕")),
        "KO Jamo-NFD query '안ㄴ' expected '안녕*' in top-5, got {an_jamo_hits:?}"
    );

    // Pure compatibility Jamo prefix ("ㅎㅏㄴ") must match "한국"/"한글"/etc.
    let pure_jamo_hits = state.suggest(LANG_KO, "ㅎㅏㄴ", 5);
    assert!(
        pure_jamo_hits.iter().any(|w| w.starts_with('한')),
        "KO pure Jamo query 'ㅎㅏㄴ' expected '한*' in top-5, got {pure_jamo_hits:?}"
    );

    // Exact Hangul prefix ("감사") must surface "감사합니다" or "감사해요".
    let gamsa_hits = state.suggest(LANG_KO, "감사", 5);
    assert!(
        gamsa_hits
            .iter()
            .any(|w| w == "감사합니다" || w == "감사해요" || w == "감사"),
        "KO query '감사' expected polite 감사* form, got {gamsa_hits:?}"
    );

    // Verify decompose_ko_jamo matches ko_jamo.fst directly.
    let direct = state
        .ko_jamo_fst
        .suggest_mapped_prefix(&decompose_ko_jamo("안녕"), 5);
    assert!(
        direct.iter().any(|(w, _)| w == "안녕" || w == "안녕하세요"),
        "ko_jamo.fst must return 안녕* for decomposed '안녕', got {direct:?}"
    );
}

#[test]
fn test_real_vi_and_ko_ngram_next_word_prediction() {
    let state = load_real_state(PathBuf::new());

    // Vietnamese n-gram predictions from real vi_ngrams.fst.
    let vi_cases: &[(&str, &str, &[&str])] = &[
        ("", "xin", &["chào", "lỗi"]),
        ("", "cảm", &["ơn"]),
        ("", "việt", &["nam"]),
        ("", "hôm", &["nay", "qua"]),
    ];
    for &(prev2, prev1, expected_any) in vi_cases {
        let preds = state.predict_next(LANG_VI, prev2, prev1, 5);
        assert!(
            !preds.is_empty(),
            "VI predict_next('{prev2}', '{prev1}') must not be empty"
        );
        assert!(
            preds
                .iter()
                .any(|p| expected_any.contains(&p.as_str())),
            "VI predict_next('{prev2}', '{prev1}') expected one of {expected_any:?}, got {preds:?}"
        );
    }

    // Korean n-gram predictions from real ko_ngrams.fst.
    let ko_cases: &[(&str, &str, &[&str])] = &[
        ("", "확인", &["해주세요", "부탁드립니다", "부탁해요", "했습니다", "했어요"]),
        ("", "정말", &["좋아요", "감사합니다", "고마워요", "죄송합니다", "미안해요"]),
        ("", "오늘", &["만나요", "시간", "날씨", "날씨가", "바빠요", "괜찮아요"]),
    ];
    for &(prev2, prev1, expected_any) in ko_cases {
        let preds = state.predict_next(LANG_KO, prev2, prev1, 5);
        assert!(
            !preds.is_empty(),
            "KO predict_next('{prev2}', '{prev1}') must not be empty"
        );
        assert!(
            preds
                .iter()
                .any(|p| expected_any.contains(&p.as_str())),
            "KO predict_next('{prev2}', '{prev1}') expected one of {expected_any:?}, got {preds:?}"
        );
    }
}

#[test]
fn test_personal_bigram_learning_priority_and_atomic_persistence() {
    let tmp_dir = std::env::temp_dir().join(format!(
        "jboard_vi_ko_bench_personal_{}",
        std::process::id()
    ));
    let _ = fs::remove_dir_all(&tmp_dir);

    {
        let mut state = load_real_state(tmp_dir.clone());
        // Record a custom VI bigram and custom KO bigram.
        state.record_committed_word(LANG_VI, "xin", "jboard");
        state.record_committed_word(LANG_VI, "xin", "jboard");
        state.record_committed_word(LANG_KO, "정말", "제이보드");
        state.record_committed_word(LANG_KO, "정말", "제이보드");

        // Personal bigram must rank #1 ahead of static n-gram FST entries,
        // while static n-gram FST fills remaining slots.
        let vi_preds = state.predict_next(LANG_VI, "", "xin", 3);
        assert_eq!(vi_preds.first().map(String::as_str), Some("jboard"));
        assert!(vi_preds.len() >= 2, "static VI n-grams must backfill remaining slots: {vi_preds:?}");

        let ko_preds = state.predict_next(LANG_KO, "", "정말", 3);
        assert_eq!(ko_preds.first().map(String::as_str), Some("제이보드"));
        assert!(ko_preds.len() >= 2, "static KO n-grams must backfill remaining slots: {ko_preds:?}");
    }

    // Confirm atomic persistence file exists and reloads into a fresh JboardCoreState.
    let persisted_file = tmp_dir.join(PERSONAL_BIGRAMS_FILE);
    assert!(
        persisted_file.is_file(),
        "personal_bigrams.json must be persisted at {}",
        persisted_file.display()
    );

    let reloaded_state = load_real_state(tmp_dir.clone());
    assert_eq!(
        reloaded_state
            .predict_next(LANG_VI, "", "xin", 3)
            .first()
            .map(String::as_str),
        Some("jboard")
    );
    assert_eq!(
        reloaded_state
            .predict_next(LANG_KO, "", "정말", 3)
            .first()
            .map(String::as_str),
        Some("제이보드")
    );

    let _ = fs::remove_dir_all(&tmp_dir);
}

#[test]
fn test_context_aware_suggestions_sentence_starters_and_typo_resistance() {
    let mut state = load_real_state(PathBuf::new());

    // 1. Context-aware current-word suggestion (even with 1-letter / unaccented / jamo prefix!)
    let xin_c = state.suggest_in_context(LANG_VI, "", "xin", "c", 3);
    assert_eq!(
        xin_c.first().map(String::as_str),
        Some("chào"),
        "'xin c' must rank 'chào' #1, got {xin_c:?}"
    );
    let hom_n = state.suggest_in_context(LANG_VI, "", "hôm", "n", 3);
    assert_eq!(
        hom_n.first().map(String::as_str),
        Some("nay"),
        "'hôm n' must rank 'nay' #1, got {hom_n:?}"
    );
    let cam_o = state.suggest_in_context(LANG_VI, "", "cảm", "o", 3);
    assert_eq!(
        cam_o.first().map(String::as_str),
        Some("ơn"),
        "'cảm o' must rank 'ơn' #1 via tone-folded context match, got {cam_o:?}"
    );

    // 2. Single-letter 't' in VI must NOT truncate alphabetically before 'tôi' / 'trong'
    let t_hits = state.suggest(LANG_VI, "t", 5);
    assert!(
        t_hits.iter().any(|w| w == "tôi" || w == "trong" || w == "từ" || w == "ta"),
        "VI single-letter 't' must surface high-frequency words, got {t_hits:?}"
    );

    // 3. Sentence starters when prev1 is empty
    let vi_starters = state.predict_next(LANG_VI, "", "", 3);
    assert_eq!(vi_starters.len(), 3, "VI sentence starters must return 3 suggestions");
    let ko_starters = state.predict_next(LANG_KO, "", "", 3);
    assert_eq!(ko_starters.len(), 3, "KO sentence starters must return 3 suggestions");

    // 4. Learning personal sentence starter + unigram + trigram
    state.record_committed_context(LANG_VI, "", "", "Chào");
    state.record_committed_context(LANG_VI, "", "", "Chào");
    let learned_starters = state.predict_next(LANG_VI, "", "", 3);
    assert_eq!(learned_starters.first().map(String::as_str), Some("chào"));

    // 5. One-off typo (count == 1) must NOT hijack established 'xin -> chào' slot #1
    state.record_committed_context(LANG_VI, "", "xin", "xyztypo");
    let after_typo = state.predict_next(LANG_VI, "", "xin", 3);
    assert_eq!(
        after_typo.first().map(String::as_str),
        Some("chào"),
        "Single accidental typo must not hijack 'xin -> chào': {after_typo:?}"
    );
}

#[test]
fn test_vi_ko_query_latency_budget_on_real_fsts() {
    let state = load_real_state(PathBuf::new());

    let start = Instant::now();
    for _ in 0..50 {
        assert!(!state.suggest(LANG_VI, "khong", 5).is_empty());
        assert!(!state.suggest(LANG_KO, "하", 5).is_empty());
        assert!(!state.predict_next(LANG_VI, "xin", "chào", 5).is_empty());
        assert!(!state.predict_next(LANG_KO, "", "정말", 5).is_empty());
    }
    let elapsed = start.elapsed();
    let avg_us = elapsed.as_micros() / 200;
    // Even in unoptimized debug builds, average FST query latency must stay well under 5ms.
    assert!(
        avg_us < 5_000,
        "average VI/KO FST query latency too high: {avg_us}us (total {:?})",
        elapsed
    );
}
