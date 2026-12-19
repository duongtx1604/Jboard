//! Comprehensive Accuracy, Guardrail, Spatial EMA, and Latency Stress Test
//! for Jboard's Zero-GC Spatial Autocorrect Engine (`spatial_autocorrect.rs`)
//! against the real mmap/FST assets (`en.fst`, `vi.fst`, `vi_folded.fst`,
//! `vi_ngrams.fst`, `ko.fst`, `ko_jamo.fst`, `ko_ngrams.fst`).

use jboard_core::jni_bridge::{JboardCoreState, LANG_EN, LANG_KO, LANG_VI};
use jboard_core::{
    KoHangulEngine, LexiconFst, PersonalNgramStore, SpatialModel, TextReplacementEngine,
    ViTelexEngine,
};
use std::fs;
use std::path::{Path, PathBuf};
use std::time::Instant;

fn fst_dir() -> PathBuf {
    Path::new(env!("CARGO_MANIFEST_DIR")).join("../../app/src/main/assets/fst")
}

fn load_fst(name: &str) -> LexiconFst {
    let bytes = fs::read(fst_dir().join(name))
        .unwrap_or_else(|e| panic!("failed to read FST asset {name}: {e}"));
    LexiconFst::from_bytes(bytes).unwrap_or_else(|e| panic!("failed to parse FST {name}: {e}"))
}

fn build_qwerty_grid(spatial: &mut SpatialModel, lang_code: i32) {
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
    for (r, row) in rows.iter().enumerate() {
        for (c, &ch) in row.iter().enumerate() {
            chars.push(ch);
            cx.push(50.0 + row_offsets[r] + (c as f32) * kw);
            cy.push(60.0 + (r as f32) * kh);
        }
    }
    spatial.update_key_grid(lang_code, &chars, &cx, &cy, kw, kh);
}

fn build_ko_grid(spatial: &mut SpatialModel) {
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
    for (r, row) in rows.iter().enumerate() {
        for (c, &ch) in row.iter().enumerate() {
            chars.push(ch);
            cx.push(50.0 + row_offsets[r] + (c as f32) * kw);
            cy.push(60.0 + (r as f32) * kh);
        }
    }
    spatial.update_key_grid(LANG_KO, &chars, &cx, &cy, kw, kh);
}

fn load_real_state() -> JboardCoreState {
    let mut spatial = SpatialModel::new();
    build_qwerty_grid(&mut spatial, LANG_EN);
    build_qwerty_grid(&mut spatial, LANG_VI);
    build_ko_grid(&mut spatial);

    JboardCoreState {
        en_fst: load_fst("en.fst"),
        vi_fst: load_fst("vi.fst"),
        ko_fst: load_fst("ko.fst"),
        vi_folded_fst: load_fst("vi_folded.fst"),
        ko_jamo_fst: load_fst("ko_jamo.fst"),
        vi_ngram_fst: load_fst("vi_ngrams.fst"),
        ko_ngram_fst: load_fst("ko_ngrams.fst"),
        en_ngram_fst: load_fst("en_ngrams.fst"),
        en_misspellings_fst: load_fst("en_misspellings.fst"),
        ko_spacing_fst: load_fst("ko_spacing.fst"),
        ko_hanja_fst: load_fst("ko_hanja.fst"),
        personal_ngrams: PersonalNgramStore::new(),
        spatial,
        vi_telex: ViTelexEngine::new(),
        ko_hangul: KoHangulEngine::new(),
        text_replacement: TextReplacementEngine::new(),
        state_dir: PathBuf::new(),
        bilingual_en_vi: false,
        ko_hanja_enabled: true,
        ko_double_tap_tense: false,
    }
}

#[test]
fn test_spatial_autocorrect_vi_60_plus_realistic_typos_accuracy_and_latency() {
    let state = load_real_state();

    // (prev2, prev1, typed_word, raw_word, expected)
    // Covers all 4 error classes:
    //   1. Adjacent-key 1-1 substitution
    //   2. Adjacent transposition
    //   3. Single insertion / deletion
    //   4. Vietnamese Telex slip repair + context re-ranking + Title Case
    let vi_cases: &[(&str, &str, &str, &str, &str)] = &[
        // --- Class 1: Adjacent-key 1-1 substitution (20 cases) ---
        ("", "", "tôu", "toou", "tôi"),
        ("", "", "khômg", "khoomg", "không"),
        ("", "", "đưọc", "duwocj", "được"),
        ("", "", "ngưòi", "nguowif", "người"),
        ("", "", "nhưmg", "nhuwmg", "nhưng"),
        ("", "", "chàl", "chaol", "chào"),
        ("", "", "tiếnh", "tieengh", "tiếng"),
        ("", "", "mìnb", "minhb", "mình"),
        ("", "", "thànb", "thanhb", "thành"),
        ("", "", "trườmg", "truwowmgf", "trường"),
        ("", "", "củs", "cus", "của"),
        ("", "", "việy", "vieety", "việt"),
        ("", "", "thờu", "thowif", "thời"),
        ("", "", "nàl", "naol", "nào"),
        ("", "", "phảu", "phair", "phải"),
        ("", "", "chúmg", "chungms", "chúng"),
        ("", "", "trobg", "trobg", "trong"),
        ("", "", "đanf", "danf", "đang"),
        ("", "", "cũmg", "cungmx", "cũng"),
        ("", "", "bạb", "babj", "bạn"),
        // --- Class 2: Adjacent transposition (14 cases) ---
        ("", "", "khôgn", "khoogn", "không"),
        ("", "", "ngươì", "nguowfi", "người"),
        ("", "", "tiếgn", "tieegns", "tiếng"),
        ("", "", "mìhn", "mihnf", "mình"),
        ("", "", "thàhn", "thahnf", "thành"),
        ("", "", "trườgn", "truwowgnf", "trường"),
        ("", "", "nhưgn", "nhuwgn", "nhưng"),
        ("", "", "chúgn", "chugns", "chúng"),
        ("", "", "cũgn", "cugnx", "cũng"),
        ("", "", "trogn", "trogn", "trong"),
        ("", "", "đagn", "dagn", "đang"),
        ("", "", "phảỉ", "", "phải"),
        ("", "", "tíeng", "tiengs", "tiếng"),
        ("", "", "chưogn", "chuwogn", "chương"),
        // --- Class 3: Single insertion / deletion (16 cases) ---
        ("", "", "khôg", "khoog", "không"),
        ("", "", "thàh", "thahf", "thành"),
        ("", "", "khônng", "khoonng", "không"),
        ("", "", "đượcc", "duwocjc", "được"),
        ("", "", "tiếnng", "tieenngs", "tiếng"),
        ("", "", "ngườii", "nguowifi", "người"),
        ("", "", "đag", "ddag", "đang"),
        ("", "", "trườg", "truwowgf", "trường"),
        ("", "", "nhưg", "nhuwg", "nhưng"),
        ("", "", "thànnh", "thannhf", "thành"),
        ("", "", "mìnnh", "minnhf", "mình"),
        ("", "", "chúnng", "chunngs", "chúng"),
        ("", "", "tronng", "tronng", "trong"),
        ("", "", "đanng", "ddanng", "đang"),
        ("", "", "tôii", "tooii", "tôi"),
        ("", "", "cũg", "cugx", "cũng"),
        // --- Class 4: Telex slip repair, raw replay, context & Title Case (14 cases) ---
        ("", "", "đuwọc", "dduwwocj", "được"),
        ("", "", "đượk", "dduwock", "được"),
        ("", "", "ngươid", "nguowid", "người"),
        ("", "", "tiênga", "tieenga", "tiếng"),
        ("", "", "viêth", "vieeth", "việt"),
        ("", "", "đưòng", "duwowngf", "đường"),
        ("", "", "trưòng", "truwowngf", "trường"),
        ("", "", "chưong", "chuwong", "chương"),
        ("", "", "thưòng", "thuwowngf", "thường"),
        ("", "tiếng", "viêt", "vieet", "việt"),
        ("", "đang", "viêt", "vieet", "viết"),
        ("", "", "Khômg", "Khoomg", "Không"),
        ("", "", "Đưọc", "Duwocj", "Được"),
        ("", "", "Ngưòi", "Nguowif", "Người"),
    ];

    assert!(
        vi_cases.len() >= 60,
        "expected >= 60 VI cases, got {}",
        vi_cases.len()
    );

    let mut passed = 0usize;
    let mut failures = Vec::new();
    let start = Instant::now();

    for &(p2, p1, typed, raw, expected) in vi_cases {
        let got = state.autocorrect_word(LANG_VI, p2, p1, typed, raw, &[], &[]);
        if got.as_deref() == Some(expected) {
            passed += 1;
        } else {
            failures.push(format!(
                "VI ({p2} {p1}) '{typed}' [raw='{raw}']: expected Some('{expected}'), got {got:?}"
            ));
        }
    }

    let elapsed_us = start.elapsed().as_micros();
    let avg_us = elapsed_us as f64 / vi_cases.len() as f64;
    let accuracy = (passed as f64) * 100.0 / (vi_cases.len() as f64);

    eprintln!(
        "[SC-01 VI] accuracy = {passed}/{} ({accuracy:.1}%), total = {elapsed_us}µs, avg = {avg_us:.1}µs/word",
        vi_cases.len()
    );
    if !failures.is_empty() {
        eprintln!("[SC-01 VI misses]:\n{}", failures.join("\n"));
    }

    assert!(
        accuracy >= 90.0,
        "VI autocorrect accuracy {accuracy:.1}% < 90.0% ({passed}/{}). Failures:\n{}",
        vi_cases.len(),
        failures.join("\n")
    );
    assert!(
        avg_us < 15_000.0,
        "VI autocorrect average latency too slow: {avg_us:.1}µs/word"
    );
}

#[test]
fn test_spatial_autocorrect_en_20_plus_realistic_typos() {
    let state = load_real_state();

    let en_cases: &[(&str, &str)] = &[
        // Adjacent substitution
        ("hrllo", "hello"),
        ("wprld", "world"),
        ("thrre", "there"),
        ("thrn", "then"),
        ("godo", "good"),
        ("mornimg", "morning"),
        ("keybiard", "keyboard"),
        ("compiter", "computer"),
        ("prohlem", "problem"),
        ("messsge", "message"),
        // Adjacent transposition
        ("teh", "the"),
        ("hte", "the"),
        ("wrold", "world"),
        ("recieve", "receive"),
        ("freind", "friend"),
        ("peopel", "people"),
        ("shoudl", "should"),
        ("woudl", "would"),
        ("thier", "their"),
        ("whcih", "which"),
        // Single insertion / deletion
        ("helllo", "hello"),
        ("helo", "hello"),
        ("becuse", "because"),
        ("tomorow", "tomorrow"),
        ("mesage", "message"),
        ("thnk", "think"),
        // Title Case preservation
        ("Hrllo", "Hello"),
        ("Teh", "The"),
    ];

    assert!(
        en_cases.len() >= 20,
        "expected >= 20 EN cases, got {}",
        en_cases.len()
    );

    let mut passed = 0usize;
    let mut failures = Vec::new();
    for &(typed, expected) in en_cases {
        let got = state.autocorrect_word(LANG_EN, "", "", typed, typed, &[], &[]);
        if got.as_deref() == Some(expected) {
            passed += 1;
        } else {
            failures.push(format!("EN '{typed}': expected Some('{expected}'), got {got:?}"));
        }
    }

    let accuracy = (passed as f64) * 100.0 / (en_cases.len() as f64);
    eprintln!("[SC-01 EN] accuracy = {passed}/{} ({accuracy:.1}%)", en_cases.len());
    assert!(
        accuracy >= 90.0,
        "EN autocorrect accuracy {accuracy:.1}% < 90.0%. Failures:\n{}",
        failures.join("\n")
    );
}

#[test]
fn test_spatial_autocorrect_ko_10_plus_2beolsik_typos() {
    let state = load_real_state();

    // Realistic Korean 2-beolsik typos (>=3 Hangul syllables, respecting <=2 char KO guardrail).
    let ko_cases: &[(&str, &str)] = &[
        ("안녕하세오", "안녕하세요"), // ㅗ(h) -> ㅛ(y) adjacent substitution
        ("감사함니다", "감사합니다"), // ㅁ(a) -> ㅂ(q) adjacent substitution
        ("죄송함니다", "죄송합니다"), // ㅁ(a) -> ㅂ(q) adjacent substitution
        ("반갑슴니다", "반갑습니다"), // ㅁ(a) -> ㅂ(q) adjacent substitution
        ("고마워오", "고마워요"),     // ㅗ(h) -> ㅛ(y) adjacent substitution
        ("사랑해오", "사랑해요"),     // ㅗ(h) -> ㅛ(y) adjacent substitution
        ("미안해오", "미안해요"),     // ㅗ(h) -> ㅛ(y) adjacent substitution
        ("알겠어오", "알겠어요"),     // ㅗ(h) -> ㅛ(y) adjacent substitution
        ("괜찬아요", "괜찮아요"),     // missing ㅎ in double batchim ㄶ (insertion)
        ("한국오", "한국어"),         // ㅗ(h) -> ㅓ(j) adjacent substitution
        ("선생닌", "선생님"),         // ㄴ(s) -> ㅁ(a) adjacent substitution
        ("안녕하세ㅛ", "안녕하세요"), // missing ㅇ before ㅛ (insertion)
    ];

    assert!(
        ko_cases.len() >= 10,
        "expected >= 10 KO cases, got {}",
        ko_cases.len()
    );

    let mut passed = 0usize;
    let mut failures = Vec::new();
    for &(typed, expected) in ko_cases {
        let got = state.autocorrect_word(LANG_KO, "", "", typed, "", &[], &[]);
        if got.as_deref() == Some(expected) {
            passed += 1;
        } else {
            failures.push(format!("KO '{typed}': expected Some('{expected}'), got {got:?}"));
        }
    }

    let accuracy = (passed as f64) * 100.0 / (ko_cases.len() as f64);
    eprintln!("[SC-01 KO] accuracy = {passed}/{} ({accuracy:.1}%)", ko_cases.len());
    assert!(
        accuracy >= 90.0,
        "KO autocorrect accuracy {accuracy:.1}% < 90.0%. Failures:\n{}",
        failures.join("\n")
    );
}

#[test]
fn test_spatial_autocorrect_30_plus_guardrails_zero_false_positives() {
    let mut state = load_real_state();

    // Learn a custom slang/name in personal_ngrams so it must NEVER be corrected.
    state.record_committed_word(LANG_VI, "", "jboardx");
    state.record_committed_word(LANG_EN, "", "kapydo");

    // Block a word so it is NEVER corrected and NEVER returned as a correction.
    state.block_suggestion(LANG_EN, "teh");
    state.block_suggestion(LANG_VI, "không");

    let negative_cases: &[(i32, &str, &str)] = &[
        // 1. Valid VI words in vi.fst (must NEVER be altered)
        (LANG_VI, "tôi", "tooi"),
        (LANG_VI, "được", "duwocj"),
        (LANG_VI, "người", "nguowif"),
        (LANG_VI, "tiếng", "tieengs"),
        (LANG_VI, "việt", "vieetj"),
        (LANG_VI, "thành", "thanhf"),
        // 2. Valid EN words in en.fst (must NEVER be altered)
        (LANG_EN, "hello", "hello"),
        (LANG_EN, "world", "world"),
        (LANG_EN, "keyboard", "keyboard"),
        (LANG_EN, "receive", "receive"),
        // 3. Valid EN words typed while in VI mode (en.fst passthrough guardrail)
        (LANG_VI, "hello", "hello"),
        (LANG_VI, "meeting", "meeting"),
        (LANG_VI, "server", "server"),
        (LANG_VI, "project", "project"),
        (LANG_VI, "android", "android"),
        (LANG_VI, "code", "code"),
        (LANG_VI, "system", "system"),
        // 4. Valid KO words in ko.fst
        (LANG_KO, "안녕하세요", ""),
        (LANG_KO, "감사합니다", ""),
        // 5. <= 2 char words in VI & KO (strict length guardrail)
        (LANG_VI, "ok", "ok"),
        (LANG_VI, "ko", "ko"),
        (LANG_VI, "dc", "dc"),
        (LANG_VI, "đi", "ddi"),
        (LANG_KO, "안녇", ""),
        (LANG_KO, "한극", ""),
        (LANG_KO, "오늗", ""),
        // 6. ALL-CAPS words (acronyms)
        (LANG_EN, "ASAP", "ASAP"),
        (LANG_EN, "NASA", "NASA"),
        (LANG_VI, "TPHCM", "TPHCM"),
        (LANG_VI, "HTML", "HTML"),
        (LANG_EN, "JSON", "JSON"),
        // 7. Words containing digits or symbols
        (LANG_EN, "s20", "s20"),
        (LANG_VI, "v2", "v2"),
        (LANG_EN, "user_1", "user_1"),
        (LANG_EN, "a@b", "a@b"),
        (LANG_VI, "covid-19", "covid-19"),
        (LANG_EN, "100%", "100%"),
        // 8. Learned personal_ngrams unigrams
        (LANG_VI, "jboardx", "jboardx"),
        (LANG_EN, "kapydo", "kapydo"),
        // 9. Blocked words (blocked input 'teh' must not be corrected)
        (LANG_EN, "teh", "teh"),
    ];

    assert!(
        negative_cases.len() >= 30,
        "expected >= 30 guardrail cases, got {}",
        negative_cases.len()
    );

    let mut false_positives = Vec::new();
    for &(lang, typed, raw) in negative_cases {
        let got = state.autocorrect_word(lang, "", "", typed, raw, &[], &[]);
        if got.is_some() {
            false_positives.push(format!(
                "Guardrail FP lang={lang} '{typed}' [raw='{raw}'] -> {got:?}"
            ));
        }
    }

    // Also verify blocked candidate 'không' is NEVER returned for 'khômg'.
    let blocked_cand = state.autocorrect_word(LANG_VI, "", "", "khômg", "khoomg", &[], &[]);
    if blocked_cand.as_deref() == Some("không") {
        false_positives.push("Blocked candidate 'không' was returned for 'khômg'".to_string());
    }

    assert!(
        false_positives.is_empty(),
        "Guardrail false positives must be 0%, got {}:\n{}",
        false_positives.len(),
        false_positives.join("\n")
    );
}

#[test]
fn test_spatial_model_touch_coords_and_ema_offset_steer_ambiguous_typo() {
    let mut state = load_real_state();
    // Use a controlled small EN FST with two equal-frequency candidates: "cat" and "bat"
    // for ambiguous typed word "vat" (where 'v' is adjacent to both 'c' and 'b' on QWERTY).
    // Row 2: z(150), x(250), c(350), v(450), b(550), n(650), m(750), y = 300.
    state.en_fst = LexiconFst::build_from_pairs(&[("cat", 1000), ("bat", 1000)]).unwrap();

    // Tap near the left edge of 'v' (x=405, closer to 'c'=350) -> should prefer "cat".
    let res_left = state.autocorrect_word(
        LANG_EN,
        "",
        "",
        "vat",
        "vat",
        &[405.0, 85.0, 450.0],
        &[300.0, 180.0, 60.0],
    );
    assert_eq!(res_left.as_deref(), Some("cat"));

    // Tap near the right edge of 'v' (x=495, closer to 'b'=550) -> should prefer "bat".
    let res_right = state.autocorrect_word(
        LANG_EN,
        "",
        "",
        "vat",
        "vat",
        &[495.0, 85.0, 450.0],
        &[300.0, 180.0, 60.0],
    );
    assert_eq!(res_right.as_deref(), Some("bat"));

    // Now train EMA offset on 'c' rightward (+15px) and verify SpatialModel offset is active.
    for _ in 0..80 {
        state.spatial.record_accepted_touches(LANG_EN, &['c'], &[380.0], &[300.0]);
    }
    assert!(state.spatial.get_offset(LANG_EN, 'c').dx > 10.0);
}

#[test]
fn test_context_primed_and_personal_habit_autocorrect_hard_cases() {
    let mut state = load_real_state();

    // 1. Vietnamese context-primed realistic typos (20 hard cases)
    let vi_ctx_cases: &[(&str, &str, &str, &str, &str)] = &[
        ("", "tiếng", "viêt", "vieet", "việt"),
        ("", "đang", "viêt", "vieet", "viết"),
        ("", "hôm", "nau", "nau", "nay"),
        ("", "không", "đươcj", "dduowcj", "được"),
        ("", "không", "biét", "biets", "biết"),
        ("", "rất", "nhièu", "nhieuf", "nhiều"),
        ("", "một", "chut", "chut", "chút"),
        ("", "một", "ngưòi", "nguowif", "người"),
        ("", "em", "đag", "ddag", "đang"),
        ("", "tôi", "khôgn", "khoogn", "không"),
        ("", "uống", "nuowcs", "nuowcs", "nước"),
        ("", "làm", "viêcj", "vieecj", "việc"),
        ("", "nói", "chuyệb", "chuyeebj", "chuyện"),
        ("", "thời", "giab", "giab", "gian"),
        ("", "điện", "thoạu", "thoauj", "thoại"),
        ("", "máy", "tínhh", "tinhsh", "tính"),
        ("", "bàn", "phímm", "phimsm", "phím"),
        ("", "chúc", "mừmg", "muwmgf", "mừng"),
        ("", "xin", "chàl", "chaol", "chào"),
        ("", "cố", "gắmg", "gawmgs", "gắng"),
    ];
    let mut vi_hits = 0usize;
    let mut vi_misses = Vec::new();
    for &(p2, p1, typed, raw, expected) in vi_ctx_cases {
        let got = state.autocorrect_word(LANG_VI, p2, p1, typed, raw, &[], &[]);
        if got.as_deref() == Some(expected) {
            vi_hits += 1;
        } else {
            vi_misses.push(format!("VI ({p1}) '{typed}' -> expected '{expected}', got {got:?}"));
        }
    }
    println!(
        "[HARD VI CTX] accuracy = {vi_hits}/{} ({:.1}%)",
        vi_ctx_cases.len(),
        100.0 * vi_hits as f64 / vi_ctx_cases.len() as f64
    );
    if !vi_misses.is_empty() {
        println!("[HARD VI CTX misses]:\n{}", vi_misses.join("\n"));
    }
    assert!(vi_hits >= 18, "Expected >= 18/20 VI context autocorrect hits, got {vi_hits}/20");

    // 2. Personal habit autocorrection: user repeatedly types custom project words -> typos auto-fix to custom words!
    for _ in 0..4 {
        state.record_committed_context(LANG_VI, "em", "deploy", "kapydo");
        state.record_committed_context(LANG_EN, "check", "server", "homelab");
    }
    let custom_vi = state.autocorrect_word(LANG_VI, "em", "deploy", "kapydp", "kapydp", &[], &[]);
    assert_eq!(custom_vi.as_deref(), Some("kapydo"), "Personal habit context must autocorrect 'kapydp' -> 'kapydo'");
    let custom_en = state.autocorrect_word(LANG_EN, "check", "server", "homelav", "homelav", &[], &[]);
    assert_eq!(custom_en.as_deref(), Some("homelab"), "Personal habit context must autocorrect 'homelav' -> 'homelab'");

    // 3. Hard English common typos (transpositions, missing/extra letters, adjacent slips)
    let en_hard: &[(&str, &str, &str, &str)] = &[
        ("", "thank", "yuo", "you"),
        ("", "how", "aer", "are"),
        ("", "good", "mornign", "morning"),
        ("", "please", "chekc", "check"),
        ("", "", "wroking", "working"),
        ("", "", "mesage", "message"),
        ("", "", "recieve", "receive"),
        ("", "", "becuase", "because"),
        ("", "", "diffrent", "different"),
        ("", "", "tomorow", "tomorrow"),
    ];
    let mut en_hits = 0usize;
    for &(p2, p1, typed, expected) in en_hard {
        let got = state.autocorrect_word(LANG_EN, p2, p1, typed, typed, &[], &[]);
        if got.as_deref() == Some(expected) {
            en_hits += 1;
        } else {
            println!("[HARD EN miss] ({p1}) '{typed}' -> expected '{expected}', got {got:?}");
        }
    }
    println!("[HARD EN] accuracy = {en_hits}/{}", en_hard.len());
    assert!(en_hits >= 9, "Expected >= 9/10 hard EN autocorrect hits, got {en_hits}/10");
}

#[test]
fn test_space_miss_two_word_splitting_vi_and_en_with_single_word_guardrails() {
    let state = load_real_state();

    // 1. Vietnamese Space-Miss 2-word splitting (ASCII, accented, and Title Case).
    let vi_splits: &[(&str, &str)] = &[
        ("toikhong", "tôi không"),
        ("khongco", "không có"),
        ("emdang", "em đang"),
        ("homnay", "hôm nay"),
        ("camon", "cảm ơn"),
        ("duocroi", "được rồi"),
        ("tôikhông", "tôi không"),
        ("khôngcó", "không có"),
        ("Toikhong", "Tôi không"),
        ("Homnay", "Hôm nay"),
    ];
    for &(typed, expected) in vi_splits {
        let got = state.autocorrect_word(LANG_VI, "", "", typed, typed, &[], &[]);
        assert_eq!(
            got.as_deref(),
            Some(expected),
            "VI space-miss split failed for '{typed}': expected Some('{expected}'), got {got:?}"
        );
    }

    // 2. English Space-Miss 2-word splitting (including pronoun 'I' capitalization).
    let en_splits: &[(&str, &str)] = &[
        ("iam", "I am"),
        ("thankyou", "thank you"),
        ("goodmorning", "good morning"),
        ("inthe", "in the"),
        ("onthe", "on the"),
        ("Thankyou", "Thank you"),
    ];
    for &(typed, expected) in en_splits {
        let got = state.autocorrect_word(LANG_EN, "", "", typed, typed, &[], &[]);
        assert_eq!(
            got.as_deref(),
            Some(expected),
            "EN space-miss split failed for '{typed}': expected Some('{expected}'), got {got:?}"
        );
    }

    // 3. Valid single words MUST NEVER be split.
    let valid_single_words: &[(i32, &str)] = &[
        (LANG_EN, "into"),
        (LANG_EN, "onto"),
        (LANG_EN, "today"),
        (LANG_EN, "tonight"),
        (LANG_EN, "together"),
        (LANG_EN, "something"),
        (LANG_EN, "everyone"),
        (LANG_EN, "without"),
        (LANG_EN, "another"),
        (LANG_EN, "keyboard"),
        (LANG_VI, "không"),
        (LANG_VI, "người"),
        (LANG_VI, "trong"),
        (LANG_VI, "thành"),
        (LANG_VI, "trường"),
    ];
    for &(lang, word) in valid_single_words {
        let got = state.autocorrect_word(lang, "", "", word, word, &[], &[]);
        assert_eq!(
            got, None,
            "Valid single word '{word}' (lang={lang}) must NEVER be split or altered, got {got:?}"
        );
    }
}

#[test]
fn test_bilingual_en_vi_suggestions_and_autocorrect() {
    let mut state = load_real_state();
    assert!(!state.bilingual_en_vi);

    // With bilingual OFF, EN typos in VI mode should NOT autocorrect to EN words.
    assert_ne!(
        state.autocorrect_word(LANG_VI, "", "em", "hrllo", "hrllo", &[], &[]).as_deref(),
        Some("hello")
    );
    assert_ne!(
        state.autocorrect_word(LANG_VI, "", "check", "srever", "srever", &[], &[]).as_deref(),
        Some("server")
    );

    // Enable bilingual EN+VI mode.
    state.set_bilingual_en_vi(true);
    assert!(state.bilingual_en_vi);

    // 1. Suggestions in VI mode merge top VI + EN matches.
    let serv_sugg = state.suggest(LANG_VI, "serv", 5);
    assert!(
        serv_sugg.iter().any(|w| w.eq_ignore_ascii_case("server") || w.eq_ignore_ascii_case("service")),
        "Bilingual VI+EN suggest('serv') must include EN matches ('server'/'service'), got {serv_sugg:?}"
    );
    let ser_sugg = state.suggest(LANG_VI, "ser", 5);
    assert!(
        ser_sugg.iter().any(|w| w.eq_ignore_ascii_case("series") || w.eq_ignore_ascii_case("serve")),
        "Bilingual VI+EN suggest('ser') must merge EN matches, got {ser_sugg:?}"
    );
    let hel_sugg = state.suggest(LANG_VI, "hel", 5);
    assert!(
        hel_sugg.iter().any(|w| w.eq_ignore_ascii_case("hello")),
        "Bilingual VI+EN suggest('hel') must include 'hello', got {hel_sugg:?}"
    );
    let con_sugg = state.suggest(LANG_VI, "con", 5);
    assert!(
        con_sugg.iter().any(|w| w == "con" || w == "còn" || w == "công"),
        "Bilingual VI+EN suggest('con') must still keep top VI words, got {con_sugg:?}"
    );
    assert!(
        con_sugg.iter().any(|w| w.len() >= 4 && w.is_ascii() && state.en_fst.get(w).is_some()),
        "Bilingual VI+EN suggest('con') must merge EN matches, got {con_sugg:?}"
    );

    // 2. EN typos mixed into VI sentences autocorrect cleanly.
    let bilingual_en_typos: &[(&str, &str, &str)] = &[
        ("em", "hrllo", "hello"),
        ("check", "srever", "server"),
        ("trong", "wprld", "world"),
        ("đã", "recieve", "receive"),
        ("", "Hrllo", "Hello"),
    ];
    for &(prev1, typed, expected) in bilingual_en_typos {
        let got = state.autocorrect_word(LANG_VI, "", prev1, typed, typed, &[], &[]);
        assert_eq!(
            got.as_deref(),
            Some(expected),
            "Bilingual VI+EN autocorrect failed for ({prev1}) '{typed}': expected Some('{expected}'), got {got:?}"
        );
    }

    // 3. Vietnamese typos still autocorrect to Vietnamese cleanly in bilingual mode.
    assert_eq!(
        state.autocorrect_word(LANG_VI, "", "", "khômg", "khoomg", &[], &[]).as_deref(),
        Some("không")
    );
    assert_eq!(
        state.autocorrect_word(LANG_VI, "", "", "đưọc", "duwocj", &[], &[]).as_deref(),
        Some("được")
    );
    assert_eq!(
        state.autocorrect_word(LANG_VI, "", "", "toikhong", "toikhong", &[], &[]).as_deref(),
        Some("tôi không")
    );

    // 4. Valid EN words remain untouched in bilingual VI mode.
    assert_eq!(state.autocorrect_word(LANG_VI, "", "", "hello", "hello", &[], &[]), None);
    assert_eq!(state.autocorrect_word(LANG_VI, "", "", "server", "server", &[], &[]), None);
}

#[test]
fn test_state_list_blocked_and_unblock_suggestions() {
    let mut state = load_real_state();

    assert!(state.list_blocked_suggestions(LANG_VI).is_empty());
    state.block_suggestion(LANG_VI, "không");
    state.block_suggestion(LANG_VI, "được");
    state.block_suggestion(LANG_EN, "hello");

    assert_eq!(
        state.list_blocked_suggestions(LANG_VI),
        vec!["không".to_string(), "được".to_string()]
    );
    assert_eq!(
        state.list_blocked_suggestions(LANG_EN),
        vec!["hello".to_string()]
    );

    // Blocked word is hidden from suggestions and autocorrect.
    assert!(!state.suggest(LANG_VI, "khong", 5).iter().any(|w| w == "không"));
    assert_ne!(
        state.autocorrect_word(LANG_VI, "", "", "khômg", "khoomg", &[], &[]).as_deref(),
        Some("không")
    );

    // Unblock restores suggestions and autocorrect.
    assert!(state.unblock_suggestion(LANG_VI, "không"));
    assert!(!state.unblock_suggestion(LANG_VI, "không"));
    assert_eq!(
        state.list_blocked_suggestions(LANG_VI),
        vec!["được".to_string()]
    );
    assert!(state.suggest(LANG_VI, "khong", 5).iter().any(|w| w == "không"));
    assert_eq!(
        state.autocorrect_word(LANG_VI, "", "", "khômg", "khoomg", &[], &[]).as_deref(),
        Some("không")
    );
}

#[test]
fn test_spatial_autocorrect_lq01_vi_trailing_slips_anti_split_en_freq_and_ko_jamo_dl() {
    let state = load_real_state();

    // (1) VI trailing_extra_char fast-path: accidental trailing chars on valid accented VI words
    // must fix cleanly without corrupting the initial consonant or tone (both with raw Telex and empty raw).
    let vi_trailing_cases: &[(&str, &str, &str)] = &[
        ("điệnt", "ddieentjt", "điện"),
        ("điệnt", "", "điện"),
        ("máyf", "maysf", "máy"),
        ("máyf", "", "máy"),
        ("nhắnz", "nhawnsz", "nhắn"),
        ("nhắnz", "", "nhắn"),
        ("ngàya", "ngayfa", "ngày"),
        ("ngàya", "", "ngày"),
        ("quảa", "quara", "quả"),
        ("quảa", "", "quả"),
    ];
    for &(typed, raw, expected) in vi_trailing_cases {
        let got = state.autocorrect_word(LANG_VI, "", "", typed, raw, &[], &[]);
        assert_eq!(
            got.as_deref(),
            Some(expected),
            "LQ-01 (1) VI trailing_extra_char failed for '{typed}' [raw='{raw}']: expected Some('{expected}'), got {got:?}"
        );
    }

    // (2) VI tone / adjacent-vowel slips (with tightened V222-02 ViExistingGuard:
    // untoned accented words like "hiên", "thê", "xuôi", "trêu", "nghiên" are protected
    // without context, and repaired when a strong context bigram confirms the toned form;
    // valid vi.fst words with freq >= 15_000 are never overwritten, while < 15_000 noise
    // like "nau" still repairs with context).
    let vi_slip_cases: &[(&str, &str, &str, &str)] = &[
        ("thực", "hiên", "hieen", "hiện"),
        ("xuất", "hiên", "", "hiện"),
        ("", "tôu", "toou", "tôi"),
        ("", "thờu", "thowif", "thời"),
        ("hôm", "nau", "nau", "nay"),
    ];
    for &(prev1, typed, raw, expected) in vi_slip_cases {
        let got = state.autocorrect_word(LANG_VI, "", prev1, typed, raw, &[], &[]);
        assert_eq!(
            got.as_deref(),
            Some(expected),
            "LQ-01 (2) VI tone/adjacent-vowel slip failed for ({prev1}) '{typed}' [raw='{raw}']: expected Some('{expected}'), got {got:?}"
        );
    }
    for protected in ["hiên", "thê", "xuôi", "trêu", "nghiên"] {
        assert_eq!(
            state.autocorrect_word(LANG_VI, "", "", protected, "", &[], &[]),
            None,
            "V222-02 ViExistingGuard must protect untoned accented word '{protected}' without context"
        );
    }

    // (3) Anti-false-split: Space-Miss auto-split must NEVER override a valid high-freq 1-edit single-word candidate.
    let anti_split_cases: &[(i32, &str, &str, &str)] = &[
        (LANG_VI, "chưong", "chuwong", "chương"),
        (LANG_VI, "thưòng", "thuwowngf", "thường"),
        (LANG_EN, "diffrent", "diffrent", "different"),
        (LANG_EN, "awesme", "awesme", "awesome"),
    ];
    for &(lang, typed, raw, expected) in anti_split_cases {
        let got = state.autocorrect_word(lang, "", "", typed, raw, &[], &[]);
        assert_eq!(
            got.as_deref(),
            Some(expected),
            "LQ-01 (3) Anti-false-split failed for lang={lang} '{typed}': expected Some('{expected}'), got {got:?}"
        );
    }

    // (4) Frequency weighting: common words must beat rare 1-edit words.
    assert_eq!(
        state.autocorrect_word(LANG_EN, "", "", "metting", "metting", &[], &[]).as_deref(),
        Some("meeting"),
        "LQ-01 (4) EN frequency weighting: 'metting' must autocorrect to 'meeting', not 'meting'"
    );

    // (5) Relaxed KO Jamo-DL for high-frequency missing-batchim / vowel+batchim typos,
    // while keeping 2-syllable batchim-ending guardrail words untouched.
    assert_eq!(
        state.autocorrect_word(LANG_KO, "", "", "안녀", "", &[], &[]).as_deref(),
        Some("안녕"),
        "LQ-01 (5) KO missing-batchim: '안녀' must autocorrect to '안녕'"
    );
    assert_eq!(
        state.autocorrect_word(LANG_KO, "", "", "화이탐", "", &[], &[]).as_deref(),
        Some("화이팅"),
        "LQ-01 (5) KO Jamo-DL: '화이탐' must autocorrect to '화이팅'"
    );
    for guarded in ["안녇", "한극", "오늗"] {
        assert_eq!(
            state.autocorrect_word(LANG_KO, "", "", guarded, "", &[], &[]),
            None,
            "LQ-01 (5) KO 2-syllable guardrail must still protect '{guarded}'"
        );
    }
}

#[test]
fn test_spatial_autocorrect_lq02_en_misspellings_en_ngrams_ko_spacing_and_hanja() {
    let mut state = load_real_state();

    // 1. O(1) en_misspellings_fst lookup (including Title Case preservation).
    let misspelling_cases: &[(&str, &str)] = &[
        ("tommorow", "tomorrow"),
        ("definately", "definitely"),
        ("seperate", "separate"),
        ("calender", "calendar"),
        ("accomodate", "accommodate"),
        ("occured", "occurred"),
        ("Definately", "Definitely"),
        ("Tommorow", "Tomorrow"),
    ];
    for &(typed, expected) in misspelling_cases {
        let got = state.autocorrect_word(LANG_EN, "", "", typed, typed, &[], &[]);
        assert_eq!(
            got.as_deref(),
            Some(expected),
            "LQ-02 en_misspellings_fst failed for '{typed}': expected Some('{expected}'), got {got:?}"
        );
    }

    // 2. en_misspellings_fst MUST respect ALL-CAPS, camelCase, and blocked guardrails.
    for guarded in ["TOMMOROW", "DEFINATELY", "SEPERATE", "tomMorow", "deFinately", "sePerate"] {
        assert_eq!(
            state.autocorrect_word(LANG_EN, "", "", guarded, guarded, &[], &[]),
            None,
            "LQ-02 en_misspellings_fst must respect ALL-CAPS/camelCase guardrail for '{guarded}'"
        );
    }
    state.block_suggestion(LANG_EN, "seperate");
    assert_eq!(
        state.autocorrect_word(LANG_EN, "", "", "seperate", "seperate", &[], &[]),
        None,
        "LQ-02 en_misspellings_fst must respect blocked input word"
    );
    state.block_suggestion(LANG_EN, "calendar");
    assert_ne!(
        state.autocorrect_word(LANG_EN, "", "", "calender", "calender", &[], &[]).as_deref(),
        Some("calendar"),
        "LQ-02 en_misspellings_fst must respect blocked correction target"
    );

    // 3. en_ngram_fst wired via ngram_for_lang(LANG_EN) drives EN next-word prediction.
    let en_preds = state.predict_next(LANG_EN, "", "thank", 5);
    assert!(
        en_preds.iter().any(|w| w == "you"),
        "LQ-02 EN predict_next('thank') must use en_ngrams.fst and include 'you', got {en_preds:?}"
    );

    // 4. ko_spacing_fst fallback for unspaced KO phrases.
    let ko_spacing_cases: &[(&str, &str)] = &[
        ("먹고싶어", "먹고 싶어"),
        ("오늘뭐해", "오늘 뭐해"),
    ];
    for &(typed, expected) in ko_spacing_cases {
        let got = state.autocorrect_word(LANG_KO, "", "", typed, "", &[], &[]);
        assert_eq!(
            got.as_deref(),
            Some(expected),
            "LQ-02 ko_spacing fallback failed for '{typed}': expected Some('{expected}'), got {got:?}"
        );
    }
    // Single valid KO words must NOT be split.
    assert_eq!(state.autocorrect_word(LANG_KO, "", "", "안녕하세요", "", &[], &[]), None);
    assert_eq!(state.autocorrect_word(LANG_KO, "", "", "감사합니다", "", &[], &[]), None);

    // 5. ko_hanja_fst + ko_hanja_enabled + ko_double_tap_tense config.
    let hanja_kr = state.suggest_hanja("한국", 5);
    assert!(
        hanja_kr.iter().any(|h| h == "韓國"),
        "LQ-02 suggest_hanja('한국') must include '韓國', got {hanja_kr:?}"
    );
    let hanja_time = state.suggest_hanja("시간", 5);
    assert!(
        hanja_time.iter().any(|h| h == "時間"),
        "LQ-02 suggest_hanja('시간') must include '時間', got {hanja_time:?}"
    );
    state.set_ko_config(true, false);
    assert!(state.ko_double_tap_tense);
    assert!(state.ko_hangul.double_tap_tense());
    assert!(state.suggest_hanja("한국", 5).is_empty());
}
