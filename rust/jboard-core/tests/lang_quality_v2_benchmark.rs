//! Unseen 3-Language (VI / EN / KO) Language Quality v2 KPI Regression Benchmark.
//!
//! Evaluates all 11 production KPIs against the real generated FST assets in
//! `app/src/main/assets/fst/`:
//! - VI: Unseen Autocorrect >= 93%, Next-Word Recall@3 >= 85%, Contextual Glide Top-1 >= 85%
//! - EN: Unseen Autocorrect >= 93%, Prefix Recall@3 >= 90%, Next-Word Recall@3 >= 85%, Glide Top-1 >= 93%
//! - KO: Next-Word Recall@3 >= 75%, Unseen Autocorrect >= 95%, Auto-Spacing >= 90%, Hanja Lookup 100%

use jboard_core::jni_bridge::{JboardCoreState, LANG_EN, LANG_KO, LANG_VI};
use jboard_core::{
    auto_space_ko, KoHangulEngine, LexiconFst, PersonalNgramStore, SpatialModel,
    TextReplacementEngine, ViTelexEngine, DEFAULT_HANJA_LIMIT,
};
use std::fs;
use std::path::{Path, PathBuf};

fn fst_dir() -> PathBuf {
    Path::new(env!("CARGO_MANIFEST_DIR")).join("../../app/src/main/assets/fst")
}

fn load_fst(name: &str) -> LexiconFst {
    let path = fst_dir().join(name);
    let bytes = fs::read(&path)
        .unwrap_or_else(|e| panic!("failed to read FST asset {}: {e}", path.display()));
    LexiconFst::from_bytes(bytes)
        .unwrap_or_else(|e| panic!("failed to parse FST asset {}: {e}", path.display()))
}

fn build_qwerty_grid(spatial: &mut SpatialModel, lang_code: i32) -> Vec<(char, f32, f32)> {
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
    spatial.update_key_grid(lang_code, &chars, &cx, &cy, kw, kh);
    map
}

fn build_ko_grid(spatial: &mut SpatialModel) -> Vec<(char, f32, f32)> {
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
    spatial.update_key_grid(LANG_KO, &chars, &cx, &cy, kw, kh);
    map
}

fn load_real_state() -> (JboardCoreState, Vec<(char, f32, f32)>) {
    let mut spatial = SpatialModel::new();
    let qwerty_map = build_qwerty_grid(&mut spatial, LANG_EN);
    build_qwerty_grid(&mut spatial, LANG_VI);
    build_ko_grid(&mut spatial);

    let state = JboardCoreState {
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
    };
    (state, qwerty_map)
}

/// Simulates a realistic finger swipe across the given key sequence by linearly
/// interpolating 6 samples per segment between consecutive key centers.
fn simulate_swipe(keys: &str, key_map: &[(char, f32, f32)]) -> (Vec<f32>, Vec<f32>) {
    let coords: Vec<(f32, f32)> = keys
        .chars()
        .map(|k| {
            key_map
                .iter()
                .find(|(ch, _, _)| *ch == k)
                .map(|(_, x, y)| (*x, *y))
                .unwrap_or_else(|| panic!("key '{k}' not found in key map"))
        })
        .collect();
    let mut xs = Vec::new();
    let mut ys = Vec::new();
    if coords.is_empty() {
        return (xs, ys);
    }
    if coords.len() == 1 {
        xs.push(coords[0].0);
        ys.push(coords[0].1);
        return (xs, ys);
    }
    let steps = 6usize;
    for seg in coords.windows(2) {
        let (x0, y0) = seg[0];
        let (x1, y1) = seg[1];
        for s in 0..steps {
            let t = s as f32 / steps as f32;
            xs.push(x0 + (x1 - x0) * t);
            ys.push(y0 + (y1 - y0) * t);
        }
    }
    let last = *coords.last().unwrap();
    xs.push(last.0);
    ys.push(last.1);
    (xs, ys)
}

/// Deterministic SplitMix64 PRNG so held-out noisy swipe audits are 100% reproducible.
struct DeterministicRng {
    state: u64,
}

impl DeterministicRng {
    fn from_seed_str(seed_label: &str) -> Self {
        let mut h: u64 = 0x9E37_79B9_7F4A_7C15;
        for b in seed_label.as_bytes() {
            h ^= *b as u64;
            h = h.wrapping_mul(0xBF58_476D_1CE4_E5B9);
            h ^= h >> 31;
        }
        Self { state: h.max(1) }
    }

    fn next_u64(&mut self) -> u64 {
        self.state = self.state.wrapping_add(0x9E37_79B9_7F4A_7C15);
        let mut z = self.state;
        z = (z ^ (z >> 30)).wrapping_mul(0xBF58_476D_1CE4_E5B9);
        z = (z ^ (z >> 27)).wrapping_mul(0x94D0_49BB_1331_11EB);
        z ^ (z >> 31)
    }

    fn next_f32_open01(&mut self) -> f32 {
        // Uniform in (0, 1) strictly avoiding 0.0 for ln() in Box-Muller.
        let v = (self.next_u64() >> 40) as f32 + 0.5;
        v / ((1u64 << 24) as f32)
    }

    /// Standard normal N(0, 1) sample via Box-Muller transform.
    fn next_gaussian(&mut self) -> f32 {
        let u1 = self.next_f32_open01();
        let u2 = self.next_f32_open01();
        (-2.0 * u1.ln()).sqrt() * (std::f32::consts::TAU * u2).cos()
    }
}

/// Simulates a realistic noisy finger swipe with deterministic Gaussian waypoint jitter
/// (`sigma = 0.20 * key_width`, where `key_width = 100.0`), slight corner overshoot along the
/// incoming finger direction, and mild per-sample hand tremor along each segment.
fn simulate_noisy_swipe(
    keys: &str,
    key_map: &[(char, f32, f32)],
    key_width: f32,
    seed_salt: &str,
) -> (Vec<f32>, Vec<f32>) {
    let base_coords: Vec<(f32, f32)> = keys
        .chars()
        .map(|k| {
            key_map
                .iter()
                .find(|(ch, _, _)| *ch == k)
                .map(|(_, x, y)| (*x, *y))
                .unwrap_or_else(|| panic!("key '{k}' not found in key map"))
        })
        .collect();
    if base_coords.is_empty() {
        return (Vec::new(), Vec::new());
    }

    let mut rng = DeterministicRng::from_seed_str(&format!("{seed_salt}:{keys}"));
    let sigma = 0.20 * key_width;
    let max_jitter = 2.5 * sigma;
    let overshoot_frac = 0.12f32;
    let max_overshoot = 0.22 * key_width;
    let tremor_sigma = 0.04 * key_width;

    let mut waypoints: Vec<(f32, f32)> = Vec::with_capacity(base_coords.len());
    for (i, &(x, y)) in base_coords.iter().enumerate() {
        let jx = (rng.next_gaussian() * sigma).clamp(-max_jitter, max_jitter);
        let jy = (rng.next_gaussian() * sigma).clamp(-max_jitter, max_jitter);

        // Slight finger momentum overshoot at interior corners (and final lift-off).
        let (ox, oy) = if i > 0 {
            let (px, py) = base_coords[i - 1];
            let dx = x - px;
            let dy = y - py;
            let dist = (dx * dx + dy * dy).sqrt();
            if dist > 1e-3 {
                let mag = (dist * overshoot_frac).min(max_overshoot);
                (dx / dist * mag, dy / dist * mag)
            } else {
                (0.0, 0.0)
            }
        } else {
            (0.0, 0.0)
        };

        waypoints.push((x + jx + ox, y + jy + oy));
    }

    let mut xs = Vec::new();
    let mut ys = Vec::new();
    if waypoints.len() == 1 {
        xs.push(waypoints[0].0);
        ys.push(waypoints[0].1);
        return (xs, ys);
    }

    let steps = 6usize;
    for seg in waypoints.windows(2) {
        let (x0, y0) = seg[0];
        let (x1, y1) = seg[1];
        for s in 0..steps {
            let t = s as f32 / steps as f32;
            let (tx, ty) = if s == 0 {
                (0.0, 0.0)
            } else {
                (
                    (rng.next_gaussian() * tremor_sigma).clamp(-tremor_sigma * 2.0, tremor_sigma * 2.0),
                    (rng.next_gaussian() * tremor_sigma).clamp(-tremor_sigma * 2.0, tremor_sigma * 2.0),
                )
            };
            xs.push(x0 + (x1 - x0) * t + tx);
            ys.push(y0 + (y1 - y0) * t + ty);
        }
    }
    let last = *waypoints.last().unwrap();
    xs.push(last.0);
    ys.push(last.1);
    (xs, ys)
}

fn pct(passed: usize, total: usize) -> f64 {
    if total == 0 {
        0.0
    } else {
        (passed as f64) * 100.0 / (total as f64)
    }
}

// =============================================================================
// VIETNAMESE KPIs
// =============================================================================

#[test]
fn kpi_vi_unseen_autocorrect_ge_93_pct() {
    let (state, _) = load_real_state();

    // Unseen everyday Vietnamese typos: adjacent-key slips, transpositions,
    // missing/extra chars, and contextual disambiguation.
    // (prev2, prev1, typed_word, raw_word, expected)
    let cases: &[(&str, &str, &str, &str, &str)] = &[
        ("", "", "chuyệb", "chuyeenjb", "chuyện"),
        ("", "", "ngàt", "ngayf", "ngày"),
        ("", "", "thábg", "thangsb", "tháng"),
        ("", "", "năb", "nawmb", "năm"),
        ("", "", "côbg", "coongb", "công"),
        ("", "", "việcj", "vieecjj", "việc"),
        ("", "", "cuộv", "cuoocjv", "cuộc"),
        ("", "", "sốbg", "soongsb", "sống"),
        ("", "", "thứv", "thuwcsv", "thức"),
        ("", "", "đìnb", "dinbhf", "đình"),
        ("", "", "nhiềi", "nhieefui", "nhiều"),
        ("", "", "cũbg", "cungxb", "cũng"),
        ("", "", "đầuu", "daaufu", "đầu"),
        ("", "", "cuốu", "cuooisu", "cuối"),
        ("", "", "phươbg", "phuwowngb", "phương"),
        ("", "", "chươbg", "chuwowngb", "chương"),
        ("", "", "trìnb", "trinhfb", "trình"),
        ("", "", "khoảbg", "khoangrb", "khoảng"),
        ("", "", "trướv", "truwowcsv", "trước"),
        ("", "", "ngànb", "nganhfb", "ngành"),
        ("", "", "đúbg", "dungsb", "đúng"),
        ("", "", "bìnb", "binhfb", "bình"),
        ("", "", "làmh", "lamfh", "làm"),
        ("", "", "nóu", "noisu", "nói"),
        ("", "", "biếy", "bieetsy", "biết"),
        ("", "", "hiểi", "hieeur", "hiểu"),
        ("", "", "nghĩi", "nghixi", "nghĩ"),
        ("", "", "thấyy", "thaaysy", "thấy"),
        ("", "", "muốb", "muoonsb", "muốn"),
        ("", "", "cầb", "caanfb", "cần"),
        ("", "hôm", "naay", "naay", "nay"),
        ("", "tình", "hìnb", "hinhfb", "hình"),
        ("", "xin", "lỗu", "looixu", "lỗi"),
        ("", "phát", "triểb", "trieenrb", "triển"),
        ("", "tiếng", "việy", "vieety", "việt"),
    ];

    let mut passed = 0usize;
    let mut misses = Vec::new();
    for &(p2, p1, typed, raw, expected) in cases {
        let got = state.autocorrect_word(LANG_VI, p2, p1, typed, raw, &[], &[]);
        if got.as_deref() == Some(expected) {
            passed += 1;
        } else {
            misses.push(format!("({p1}, '{typed}') -> {got:?}, expected '{expected}'"));
        }
    }

    let rate = pct(passed, cases.len());
    println!(
        "[KPI] VI Unseen Autocorrect: {passed}/{} ({rate:.1}%) [target >= 93.0%]",
        cases.len()
    );
    if !misses.is_empty() {
        println!("  misses: {misses:?}");
    }
    assert!(
        rate >= 93.0,
        "VI Unseen Autocorrect {rate:.1}% < 93.0% ({passed}/{}). Misses: {misses:?}",
        cases.len()
    );
}

#[test]
fn kpi_vi_next_word_recall_at_3_ge_85_pct() {
    let (state, _) = load_real_state();

    // Unseen everyday Vietnamese phrases: (prev2, prev1, acceptable_next_words)
    let cases: &[(&str, &str, &[&str])] = &[
        ("", "xin", &["chào", "lỗi", "cảm"]),
        ("", "cảm", &["ơn", "thấy", "giác"]),
        ("", "việt", &["nam"]),
        ("", "tiếng", &["việt", "anh", "hàn"]),
        ("", "hôm", &["nay", "qua", "kia"]),
        ("", "ngày", &["mai", "nay", "hôm", "xưa", "càng"]),
        ("", "không", &["có", "thể", "phải", "biết", "được"]),
        ("", "có", &["thể", "một", "những", "nhiều", "người", "vẻ"]),
        ("", "đang", &["làm", "có", "đi", "ở", "được", "rất"]),
        ("", "rất", &["nhiều", "tốt", "vui", "đẹp", "quan", "hay"]),
        ("", "chúng", &["ta", "tôi", "mình"]),
        ("", "mọi", &["người", "thứ", "việc", "nơi"]),
        ("", "gia", &["đình", "tăng", "nhập"]),
        ("", "công", &["việc", "ty", "nghệ", "dân", "tác"]),
        ("", "cuộc", &["sống", "đời", "họp", "thi"]),
        ("", "thời", &["gian", "điểm", "tiết", "kỳ"]),
        ("", "phát", &["triển", "hiện", "biểu", "sinh"]),
        ("", "thành", &["phố", "công", "viên", "lập"]),
        ("", "học", &["sinh", "tập", "viện", "phí"]),
        ("", "bệnh", &["viện", "nhân", "tật"]),
        ("", "nhà", &["nước", "hàng", "cửa", "máy", "báo"]),
        ("", "kinh", &["tế", "nghiệm", "doanh", "điển"]),
        ("", "giáo", &["dục", "viên", "sư"]),
        ("", "chương", &["trình"]),
        ("", "điện", &["thoại", "tử", "lực"]),
        ("hôm", "nay", &["tôi", "trời", "là", "có", "mình", "em", "anh"]),
        ("cảm", "ơn", &["bạn", "rất", "anh", "em", "nhiều", "cô", "chú"]),
        ("không", "thể", &["nào", "không", "tin", "chấp", "tránh", "thiếu", "được"]),
    ];

    let mut passed = 0usize;
    let mut misses = Vec::new();
    for &(p2, p1, expected_any) in cases {
        let preds = state.predict_next(LANG_VI, p2, p1, 3);
        if preds.iter().any(|w| expected_any.contains(&w.as_str())) {
            passed += 1;
        } else {
            misses.push(format!("('{p2}', '{p1}') -> {preds:?}, expected any of {expected_any:?}"));
        }
    }

    let rate = pct(passed, cases.len());
    println!(
        "[KPI] VI Next-Word Recall@3: {passed}/{} ({rate:.1}%) [target >= 85.0%]",
        cases.len()
    );
    if !misses.is_empty() {
        println!("  misses: {misses:?}");
    }
    assert!(
        rate >= 85.0,
        "VI Next-Word Recall@3 {rate:.1}% < 85.0% ({passed}/{}). Misses: {misses:?}",
        cases.len()
    );
}

#[test]
fn kpi_vi_contextual_glide_top1_ge_85_pct() {
    let (state, qwerty_map) = load_real_state();

    // (prev1, swipe_ascii_keys, expected_top1_vi_word)
    let cases: &[(&str, &str, &str)] = &[
        ("tiếng", "viet", "việt"),
        ("xin", "chao", "chào"),
        ("xin", "loi", "lỗi"),
        ("cảm", "on", "ơn"),
        ("việt", "nam", "nam"),
        ("hôm", "nay", "nay"),
        ("hôm", "qua", "qua"),
        ("chúng", "ta", "ta"),
        ("mọi", "nguoi", "người"),
        ("gia", "dinh", "đình"),
        ("công", "viec", "việc"),
        ("cuộc", "song", "sống"),
        ("thời", "gian", "gian"),
        ("phát", "trien", "triển"),
        ("thành", "pho", "phố"),
        ("chương", "trinh", "trình"),
        ("điện", "thoai", "thoại"),
        ("không", "the", "thể"),
        ("rất", "nhieu", "nhiều"),
        ("nhà", "nuoc", "nước"),
        ("học", "sinh", "sinh"),
        ("giáo", "duc", "dục"),
        ("bệnh", "vien", "viện"),
        ("kinh", "te", "tế"),
    ];

    let mut passed = 0usize;
    let mut misses = Vec::new();
    for &(prev1, swipe_keys, expected) in cases {
        let (xs, ys) = simulate_swipe(swipe_keys, &qwerty_map);
        let top = state.decode_glide_in_context(LANG_VI, prev1, &xs, &ys, 3);
        if top.first().map(String::as_str) == Some(expected) {
            passed += 1;
        } else {
            misses.push(format!("('{prev1}' + swipe '{swipe_keys}') -> {top:?}, expected '{expected}'"));
        }
    }

    let rate = pct(passed, cases.len());
    println!(
        "[KPI] VI Contextual Glide Top-1: {passed}/{} ({rate:.1}%) [target >= 85.0%]",
        cases.len()
    );
    if !misses.is_empty() {
        println!("  misses: {misses:?}");
    }
    assert!(
        rate >= 85.0,
        "VI Contextual Glide Top-1 {rate:.1}% < 85.0% ({passed}/{}). Misses: {misses:?}",
        cases.len()
    );
}

// =============================================================================
// ENGLISH KPIs
// =============================================================================

#[test]
fn kpi_en_unseen_autocorrect_ge_93_pct() {
    let (state, _) = load_real_state();

    // Unseen English typos: misspellings, transpositions, adjacent-key slips,
    // insertions/deletions, and common contractions.
    // (prev2, prev1, typed_word, expected)
    let cases: &[(&str, &str, &str, &str)] = &[
        ("", "", "accomodate", "accommodate"),
        ("", "", "achievment", "achievement"),
        ("", "", "agressive", "aggressive"),
        ("", "", "apparantly", "apparently"),
        ("", "", "argumnet", "argument"),
        ("", "", "begining", "beginning"),
        ("", "", "beleive", "believe"),
        ("", "", "buisness", "business"),
        ("", "", "calender", "calendar"),
        ("", "", "camoflage", "camouflage"),
        ("", "", "cemetary", "cemetery"),
        ("", "", "colleage", "colleague"),
        ("", "", "comming", "coming"),
        ("", "", "commitee", "committee"),
        ("", "", "completly", "completely"),
        ("", "", "concious", "conscious"),
        ("", "", "definately", "definitely"),
        ("", "", "dilema", "dilemma"),
        ("", "", "disapear", "disappear"),
        ("", "", "dissapoint", "disappoint"),
        ("", "", "embarass", "embarrass"),
        ("", "", "enviroment", "environment"),
        ("", "", "existance", "existence"),
        ("", "", "experiance", "experience"),
        ("", "", "familar", "familiar"),
        ("", "", "finaly", "finally"),
        ("", "", "foriegn", "foreign"),
        ("", "", "freind", "friend"),
        ("", "", "goverment", "government"),
        ("", "", "grammer", "grammar"),
        ("", "", "guarentee", "guarantee"),
        ("", "", "happend", "happened"),
        ("", "", "immediatly", "immediately"),
        ("", "", "independant", "independent"),
        ("", "", "knowlege", "knowledge"),
        ("", "", "maintainance", "maintenance"),
        ("", "", "neccessary", "necessary"),
        ("", "", "occured", "occurred"),
        ("", "", "recieve", "receive"),
        ("", "", "seperate", "separate"),
    ];

    let mut passed = 0usize;
    let mut misses = Vec::new();
    for &(p2, p1, typed, expected) in cases {
        let got = state.autocorrect_word(LANG_EN, p2, p1, typed, typed, &[], &[]);
        if got.as_deref() == Some(expected) {
            passed += 1;
        } else {
            misses.push(format!("'{typed}' -> {got:?}, expected '{expected}'"));
        }
    }

    let rate = pct(passed, cases.len());
    println!(
        "[KPI] EN Unseen Autocorrect: {passed}/{} ({rate:.1}%) [target >= 93.0%]",
        cases.len()
    );
    if !misses.is_empty() {
        println!("  misses: {misses:?}");
    }
    assert!(
        rate >= 93.0,
        "EN Unseen Autocorrect {rate:.1}% < 93.0% ({passed}/{}). Misses: {misses:?}",
        cases.len()
    );
}

#[test]
fn kpi_en_prefix_recall_at_3_ge_90_pct() {
    let (state, _) = load_real_state();

    // Unseen everyday English prefix completions: (prefix, expected_word)
    let cases: &[(&str, &str)] = &[
        ("tomor", "tomorrow"),
        ("importa", "important"),
        ("informa", "information"),
        ("differe", "different"),
        ("governm", "government"),
        ("develop", "development"),
        ("experie", "experience"),
        ("underst", "understand"),
        ("interna", "international"),
        ("communi", "community"),
        ("environ", "environment"),
        ("technol", "technology"),
        ("interes", "interesting"),
        ("beautif", "beautiful"),
        ("remembe", "remember"),
        ("togethe", "together"),
        ("questio", "question"),
        ("busines", "business"),
        ("Univers", "university"),
        ("univers", "university"),
        ("possibl", "possible"),
        ("everyth", "everything"),
        ("somethi", "something"),
        ("absolut", "absolutely"),
        ("definit", "definitely"),
        ("probabl", "probably"),
        ("actuall", "actually"),
        ("especia", "especially"),
        ("necessa", "necessary"),
        ("availab", "available"),
    ];

    let mut passed = 0usize;
    let mut misses = Vec::new();
    for &(prefix, expected) in cases {
        let suggs = state.suggest(LANG_EN, prefix, 3);
        if suggs.iter().any(|w| w.eq_ignore_ascii_case(expected)) {
            passed += 1;
        } else {
            misses.push(format!("'{prefix}' -> {suggs:?}, expected '{expected}'"));
        }
    }

    let rate = pct(passed, cases.len());
    println!(
        "[KPI] EN Prefix Recall@3: {passed}/{} ({rate:.1}%) [target >= 90.0%]",
        cases.len()
    );
    if !misses.is_empty() {
        println!("  misses: {misses:?}");
    }
    assert!(
        rate >= 90.0,
        "EN Prefix Recall@3 {rate:.1}% < 90.0% ({passed}/{}). Misses: {misses:?}",
        cases.len()
    );
}

#[test]
fn kpi_en_next_word_recall_at_3_ge_85_pct() {
    let (state, _) = load_real_state();

    // Unseen everyday English next-word contexts: (prev2, prev1, acceptable_next)
    let cases: &[(&str, &str, &[&str])] = &[
        ("", "thank", &["you"]),
        ("", "good", &["morning", "night", "luck", "job", "idea", "day", "time", "news"]),
        ("", "how", &["are", "to", "much", "many", "do", "long", "about"]),
        ("", "what", &["is", "are", "do", "a", "you", "time", "about", "the"]),
        ("", "where", &["is", "are", "do", "to", "you", "the", "did"]),
        ("", "united", &["states", "kingdom", "nations"]),
        ("", "new", &["york", "year", "zealand", "jersey", "orleans"]),
        ("", "high", &["school", "quality", "level", "speed", "court"]),
        ("", "social", &["media", "security", "network", "services"]),
        ("", "real", &["estate", "time", "world", "life"]),
        ("", "credit", &["card", "cards", "score", "union", "report"]),
        ("", "mobile", &["phone", "app", "device", "phones", "devices"]),
        ("", "machine", &["learning", "gun", "code"]),
        ("", "artificial", &["intelligence"]),
        ("", "climate", &["change"]),
        ("", "health", &["care", "insurance", "services", "system"]),
        ("", "public", &["health", "relations", "school", "schools", "sector", "opinion", "transport"]),
        ("", "human", &["rights", "beings", "resources", "body", "nature"]),
        ("", "open", &["source", "door", "the", "to", "up", "air"]),
        ("", "long", &["time", "term", "term", "way", "ago", "island"]),
        ("thank", "you", &["for", "so", "very", "all", "again"]),
        ("looking", "forward", &["to"]),
        ("as", "soon", &["as"]),
        ("at", "the", &["same", "end", "time", "moment", "top"]),
        ("in", "the", &["world", "same", "first", "future", "past", "middle", "morning", "end"]),
        ("one", "of", &["the", "my", "our", "his", "her", "those", "these"]),
    ];

    let mut passed = 0usize;
    let mut misses = Vec::new();
    for &(p2, p1, expected_any) in cases {
        let preds = state.predict_next(LANG_EN, p2, p1, 3);
        if preds
            .iter()
            .any(|w| expected_any.iter().any(|e| w.eq_ignore_ascii_case(e)))
        {
            passed += 1;
        } else {
            misses.push(format!("('{p2}', '{p1}') -> {preds:?}, expected any of {expected_any:?}"));
        }
    }

    let rate = pct(passed, cases.len());
    println!(
        "[KPI] EN Next-Word Recall@3: {passed}/{} ({rate:.1}%) [target >= 85.0%]",
        cases.len()
    );
    if !misses.is_empty() {
        println!("  misses: {misses:?}");
    }
    assert!(
        rate >= 85.0,
        "EN Next-Word Recall@3 {rate:.1}% < 85.0% ({passed}/{}). Misses: {misses:?}",
        cases.len()
    );
}

#[test]
fn kpi_en_glide_top1_ge_93_pct() {
    let (state, qwerty_map) = load_real_state();

    // Unseen English words across varied lengths and keyboard trajectories.
    let words: &[&str] = &[
        "hello",
        "world",
        "keyboard",
        "morning",
        "tomorrow",
        "people",
        "because",
        "through",
        "between",
        "without",
        "another",
        "against",
        "company",
        "program",
        "problem",
        "service",
        "student",
        "country",
        "machine",
        "network",
        "project",
        "message",
        "picture",
        "kitchen",
        "weather",
        "holiday",
        "brother",
        "teacher",
        "history",
        "science",
    ];

    let mut passed = 0usize;
    let mut misses = Vec::new();
    for &word in words {
        let (xs, ys) = simulate_swipe(word, &qwerty_map);
        let top = state.decode_glide(LANG_EN, &xs, &ys, 3);
        if top.first().map(String::as_str) == Some(word) {
            passed += 1;
        } else {
            misses.push(format!("swipe '{word}' -> {top:?}"));
        }
    }

    let rate = pct(passed, words.len());
    println!(
        "[KPI] EN Glide Top-1: {passed}/{} ({rate:.1}%) [target >= 93.0%]",
        words.len()
    );
    if !misses.is_empty() {
        println!("  misses: {misses:?}");
    }
    assert!(
        rate >= 93.0,
        "EN Glide Top-1 {rate:.1}% < 93.0% ({passed}/{}). Misses: {misses:?}",
        words.len()
    );
}

// =============================================================================
// KOREAN KPIs
// =============================================================================

#[test]
fn kpi_ko_next_word_recall_at_3_ge_75_pct() {
    let (state, _) = load_real_state();

    // Unseen everyday Korean next-word contexts: (prev2, prev1, acceptable_next)
    let cases: &[(&str, &str, &[&str])] = &[
        ("", "정말", &["감사합니다", "좋아요", "고마워요", "죄송합니다", "미안해요", "많이", "좋은"]),
        ("", "오늘", &["날씨", "날씨가", "만나요", "시간", "하루", "저녁", "점심", "바빠요", "뭐해"]),
        ("", "내일", &["만나요", "시간", "오전", "아침", "저녁", "날씨", "출근", "봐요"]),
        ("", "확인", &["해주세요", "부탁드립니다", "부탁해요", "했습니다", "했어요", "후"]),
        ("", "잘", &["지내세요", "부탁드립니다", "먹겠습니다", "자요", "가세요", "했어요", "모르겠어요", "됐어요"]),
        ("", "너무", &["좋아요", "감사합니다", "고마워요", "바빠요", "힘들어요", "맛있어요", "많이", "예뻐요"]),
        ("", "지금", &["바로", "가고", "어디", "시간", "뭐", "출발", "집에", "일하고"]),
        ("", "조금", &["늦을", "있다가", "만", "기다려", "피곤해요", "더", "천천히"]),
        ("", "감사", &["드립니다", "합니다", "해요"]),
        ("", "항상", &["감사합니다", "고마워요", "응원", "건강", "행복", "좋은", "열심히"]),
        ("", "수고", &["하셨습니다", "하세요", "많으셨습니다", "많으셨어요"]),
        ("", "좋은", &["하루", "아침", "시간", "밤", "주말", "생각", "소식"]),
        ("", "맛있게", &["드세요", "먹었어요", "먹어", "먹자"]),
        ("", "진짜", &["너무", "많이", "좋아요", "잘", "맛있어요", "감사합니다", "대박"]),
        ("", "오랜만에", &["만나서", "연락", "봐서", "같이", "다시", "본", "보는"]),
        ("", "시간", &["되세요", "있어요", "괜찮아요", "날", "되면", "있으세요"]),
        ("", "연락", &["주세요", "드리겠습니다", "드릴게요", "할게요", "부탁드립니다"]),
        ("", "부탁", &["드립니다", "해요", "할게요", "좀", "하나만"]),
        ("", "건강", &["조심하세요", "챙기세요", "관리", "하세요", "잘"]),
        ("", "행복한", &["하루", "주말", "시간", "연말", "명절"]),
    ];

    let mut passed = 0usize;
    let mut misses = Vec::new();
    for &(p2, p1, expected_any) in cases {
        let preds = state.predict_next(LANG_KO, p2, p1, 3);
        if preds.iter().any(|w| expected_any.contains(&w.as_str())) {
            passed += 1;
        } else {
            misses.push(format!("('{p2}', '{p1}') -> {preds:?}, expected any of {expected_any:?}"));
        }
    }

    let rate = pct(passed, cases.len());
    println!(
        "[KPI] KO Next-Word Recall@3: {passed}/{} ({rate:.1}%) [target >= 75.0%]",
        cases.len()
    );
    if !misses.is_empty() {
        println!("  misses: {misses:?}");
    }
    assert!(
        rate >= 75.0,
        "KO Next-Word Recall@3 {rate:.1}% < 75.0% ({passed}/{}). Misses: {misses:?}",
        cases.len()
    );
}

#[test]
fn kpi_ko_unseen_autocorrect_ge_95_pct() {
    let (state, _) = load_real_state();

    // Unseen Korean 2-beolsik typos (adjacent key slips, missing/swapped jamo)
    // (prev2, prev1, typed_word, expected)
    let cases: &[(&str, &str, &str, &str)] = &[
        ("", "", "안영하세요", "안녕하세요"),
        ("", "", "감사합니나", "감사합니다"),
        ("", "", "죄송합니나", "죄송합니다"),
        ("", "", "고맙습니나", "고맙습니다"),
        ("", "", "괜찬아요", "괜찮아요"),
        ("", "", "반갑습니나", "반갑습니다"),
        ("", "", "안녕히가새요", "안녕히가세요"),
        ("", "", "수고하새요", "수고하세요"),
        ("", "", "부탁드립니나", "부탁드립니다"),
        ("", "", "미안합니나", "미안합니다"),
        ("", "", "모르겠어여", "모르겠어요"),
        ("", "", "사란해요", "사랑해요"),
        ("", "", "미안해여", "미안해요"),
        ("", "", "고마워여", "고마워요"),
        ("", "", "힘드러요", "힘들어요"),
        ("", "", "맛잇어요", "맛있어요"),
        ("", "", "재미잇어요", "재미있어요"),
        ("", "", "알겠습니나", "알겠습니다"),
        ("", "", "기다려주새요", "기다려주세요"),
        ("", "", "연락주새요", "연락주세요"),
    ];

    let mut passed = 0usize;
    let mut misses = Vec::new();
    for &(p2, p1, typed, expected) in cases {
        let got = state.autocorrect_word(LANG_KO, p2, p1, typed, "", &[], &[]);
        if got.as_deref() == Some(expected) {
            passed += 1;
        } else {
            misses.push(format!("'{typed}' -> {got:?}, expected '{expected}'"));
        }
    }

    let rate = pct(passed, cases.len());
    println!(
        "[KPI] KO Unseen Autocorrect: {passed}/{} ({rate:.1}%) [target >= 95.0%]",
        cases.len()
    );
    if !misses.is_empty() {
        println!("  misses: {misses:?}");
    }
    assert!(
        rate >= 95.0,
        "KO Unseen Autocorrect {rate:.1}% < 95.0% ({passed}/{}). Misses: {misses:?}",
        cases.len()
    );
}

#[test]
fn kpi_ko_auto_spacing_ge_90_pct() {
    let (state, _) = load_real_state();

    // Mix of unspaced Korean phrases (must split accurately) and single canonical words
    // (must NOT be over-split -> None).
    let cases: &[(&str, Option<&str>)] = &[
        // Must split
        ("먹고싶어", Some("먹고 싶어")),
        ("먹고싶어요", Some("먹고 싶어요")),
        ("오늘뭐해", Some("오늘 뭐해")),
        ("잘지내", Some("잘 지내")),
        ("보고싶어", Some("보고 싶어")),
        ("가고싶어", Some("가고 싶어")),
        ("할수있어", Some("할 수 있어")),
        ("할수있어요", Some("할 수 있어요")),
        ("오늘날씨", Some("오늘 날씨")),
        ("정말좋아", Some("정말 좋아")),
        ("너무좋아", Some("너무 좋아")),
        ("지금어디야", Some("지금 어디야")),
        ("내일만나", Some("내일 만나")),
        ("밥먹었어", Some("밥 먹었어")),
        // Must NOT over-split single words
        ("안녕하세요", None),
        ("감사합니다", None),
        ("죄송합니다", None),
        ("대한민국", None),
        ("비밀번호", None),
        ("전화번호", None),
    ];

    let mut passed = 0usize;
    let mut misses = Vec::new();
    for &(input, expected) in cases {
        let got = auto_space_ko(input, &state.ko_fst, &state.ko_ngram_fst, &state.ko_spacing_fst);
        if got.as_deref() == expected {
            passed += 1;
        } else {
            misses.push(format!("'{input}' -> {got:?}, expected {expected:?}"));
        }
    }

    let rate = pct(passed, cases.len());
    println!(
        "[KPI] KO Auto-Spacing: {passed}/{} ({rate:.1}%) [target >= 90.0%]",
        cases.len()
    );
    if !misses.is_empty() {
        println!("  misses: {misses:?}");
    }
    assert!(
        rate >= 90.0,
        "KO Auto-Spacing {rate:.1}% < 90.0% ({passed}/{}). Misses: {misses:?}",
        cases.len()
    );
}

#[test]
fn kpi_ko_hanja_lookup_100_pct() {
    let (state, _) = load_real_state();

    // Common Sino-Korean vocabulary -> expected Hanja must appear in lookup results (100%).
    let cases: &[(&str, &str)] = &[
        ("한국", "韓國"),
        ("시간", "時間"),
        ("자유", "自由"),
        ("문제", "問題"),
        ("대한민국", "大韓民國"),
        ("한자", "漢字"),
        ("경제", "經濟"),
        ("사회", "社會"),
        ("문화", "文化"),
        ("역사", "歷史"),
        ("학교", "學校"),
        ("학생", "學生"),
        ("선생", "先生"),
        ("가족", "家族"),
        ("친구", "親舊"),
        ("우주", "宇宙"),
        ("세계", "世界"),
        ("평화", "平和"),
        ("교육", "敎育"),
        ("과학", "科學"),
        ("기술", "技術"),
        ("정보", "情報"),
        ("정부", "政府"),
        ("민주", "民主"),
        ("건강", "健康"),
    ];

    let mut passed = 0usize;
    let mut misses = Vec::new();
    for &(hangul, expected_hanja) in cases {
        let results = state.suggest_hanja(hangul, DEFAULT_HANJA_LIMIT);
        if results.iter().any(|h| h == expected_hanja) {
            passed += 1;
        } else {
            misses.push(format!("'{hangul}' -> {results:?}, expected '{expected_hanja}'"));
        }
    }

    let rate = pct(passed, cases.len());
    println!(
        "[KPI] KO Hanja Lookup: {passed}/{} ({rate:.1}%) [target == 100.0%]",
        cases.len()
    );
    assert_eq!(
        passed,
        cases.len(),
        "KO Hanja Lookup {rate:.1}% != 100.0% ({passed}/{}). Misses: {misses:?}",
        cases.len()
    );
}

// =============================================================================
// HONEST HELD-OUT, NON-CURATED & NOISY-TRAJECTORY AUDIT (V222-03)
// =============================================================================

#[test]
fn kpi_honest_heldout_non_curated_and_noisy_glide_audit() {
    let (mut state, qwerty_map) = load_real_state();

    // -------------------------------------------------------------------------
    // (1) >= 25 truly unseen EN spatial typos ABSENT from en_misspellings.fst
    // -------------------------------------------------------------------------
    let unseen_en_typos: &[(&str, &str)] = &[
        // Adjacent-key substitutions
        ("mornibg", "morning"),
        ("keyboarf", "keyboard"),
        ("prohram", "program"),
        ("compiter", "computer"),
        ("hospotal", "hospital"),
        ("calemdar", "calendar"),
        ("breakgast", "breakfast"),
        ("weekenf", "weekend"),
        ("elephamt", "elephant"),
        ("umvrella", "umbrella"),
        ("backpqck", "backpack"),
        ("mountqin", "mountain"),
        ("daughrer", "daughter"),
        ("sandwivh", "sandwich"),
        ("traffoc", "traffic"),
        // Adjacent transpositions
        ("weahter", "weather"),
        ("kitcehn", "kitchen"),
        ("togehter", "together"),
        ("brohter", "brother"),
        ("teahcer", "teacher"),
        ("studnet", "student"),
        ("proejct", "project"),
        ("netwrok", "network"),
        // Extra doubled letter (deletion) & missing letter (insertion) slips
        ("morninng", "morning"),
        ("probllem", "problem"),
        ("servvice", "service"),
        ("holidday", "holiday"),
        ("sciennce", "science"),
        ("keybord", "keyboard"),
        ("mornig", "morning"),
        ("problm", "problem"),
        ("servce", "service"),
    ];
    assert!(
        unseen_en_typos.len() >= 25,
        "expected >= 25 unseen EN spatial typos, got {}",
        unseen_en_typos.len()
    );

    let mut en_passed = 0usize;
    let mut en_misses = Vec::new();
    for &(typed, expected) in unseen_en_typos {
        assert!(
            state.en_misspellings_fst.lookup_mapped_exact(typed, 1).is_empty(),
            "AUDIT VIOLATION: EN typo '{typed}' MUST NOT exist in en_misspellings.fst!"
        );
        assert!(
            state.en_fst.get(typed).is_none(),
            "AUDIT VIOLATION: EN typo '{typed}' MUST NOT exist in en.fst!"
        );
        let got = state.autocorrect_word(LANG_EN, "", "", typed, typed, &[], &[]);
        if got.as_deref() == Some(expected) {
            en_passed += 1;
        } else {
            en_misses.push(format!("'{typed}' -> {got:?}, expected '{expected}'"));
        }
    }
    let en_rate = pct(en_passed, unseen_en_typos.len());
    println!(
        "[AUDIT-1] Held-out EN Spatial Typos (0 in en_misspellings.fst): {en_passed}/{} ({en_rate:.1}%)",
        unseen_en_typos.len()
    );
    if !en_misses.is_empty() {
        println!("  misses: {en_misses:?}");
    }
    assert!(
        en_rate >= 90.0,
        "Held-out EN Spatial Typos {en_rate:.1}% < 90.0% ({en_passed}/{}). Misses: {en_misses:?}",
        unseen_en_typos.len()
    );

    // -------------------------------------------------------------------------
    // (2) >= 15 non-curated KO Hanja words + 6 single-syllable Unihan lookups
    //     + explicit taboo guard (시간 must NEVER return 屍姦)
    // -------------------------------------------------------------------------
    let ko_hanja_words: &[(&str, &[&str])] = &[
        ("수도", &["首都", "水道", "修道"]),
        ("의사", &["醫師", "意思", "議事"]),
        ("사과", &["謝過", "沙果"]),
        ("대화", &["對話", "大火"]),
        ("기자", &["記者"]),
        ("은행", &["銀行"]),
        ("도착", &["到着"]),
        ("학교", &["學校"]),
        ("회사", &["會社"]),
        ("병원", &["病院"]),
        ("공항", &["空港"]),
        ("지하철", &["地下鐵"]),
        ("대통령", &["大統領"]),
        ("정부", &["政府"]),
        ("경제", &["經濟"]),
    ];
    assert!(ko_hanja_words.len() >= 15);

    let mut hanja_word_hits = 0usize;
    let mut hanja_word_misses = Vec::new();
    for &(hangul, expected_any) in ko_hanja_words {
        let got = state.suggest_hanja(hangul, DEFAULT_HANJA_LIMIT);
        if got.iter().any(|h| expected_any.contains(&h.as_str())) {
            hanja_word_hits += 1;
        } else {
            hanja_word_misses.push(format!("'{hangul}' -> {got:?}, expected any of {expected_any:?}"));
        }
    }
    let hanja_word_rate = pct(hanja_word_hits, ko_hanja_words.len());
    println!(
        "[AUDIT-2a] Non-curated KO Hanja Words: {hanja_word_hits}/{} ({hanja_word_rate:.1}%)",
        ko_hanja_words.len()
    );
    if !hanja_word_misses.is_empty() {
        println!("  misses: {hanja_word_misses:?}");
    }
    assert_eq!(
        hanja_word_hits,
        ko_hanja_words.len(),
        "Non-curated KO Hanja words {hanja_word_rate:.1}% < 100.0%. Misses: {hanja_word_misses:?}"
    );

    let ko_single_unihan: &[(&str, &[&str])] = &[
        ("한", &["韓", "漢", "限", "恨"]),
        ("국", &["國", "局", "菊"]),
        ("대", &["大", "代", "對", "臺", "隊"]),
        ("인", &["人", "仁", "因", "印", "引"]),
        ("일", &["日", "一", "逸"]),
        ("월", &["月", "越"]),
    ];
    assert_eq!(ko_single_unihan.len(), 6);
    let mut unihan_hits = 0usize;
    let mut unihan_misses = Vec::new();
    for &(syl, expected_any) in ko_single_unihan {
        let got = state.suggest_hanja(syl, DEFAULT_HANJA_LIMIT);
        if got.iter().any(|h| expected_any.contains(&h.as_str())) {
            unihan_hits += 1;
        } else {
            unihan_misses.push(format!("'{syl}' -> {got:?}, expected any of {expected_any:?}"));
        }
    }
    let unihan_rate = pct(unihan_hits, ko_single_unihan.len());
    println!(
        "[AUDIT-2b] Single-Syllable Unihan Lookups: {unihan_hits}/{} ({unihan_rate:.1}%)",
        ko_single_unihan.len()
    );
    assert_eq!(
        unihan_hits,
        ko_single_unihan.len(),
        "Single-syllable Unihan lookups failed: {unihan_misses:?}"
    );

    // Explicit taboo guard: 시간 must return 時間 and NEVER return offensive homophone 屍姦.
    let sigan_all = state.suggest_hanja("시간", 32);
    assert_eq!(
        sigan_all.first().map(String::as_str),
        Some("時間"),
        "시간 top Hanja must be 時間, got {sigan_all:?}"
    );
    assert!(
        !sigan_all.iter().any(|h| h == "屍姦"),
        "TABOO VIOLATION: 시간 must NEVER return 屍姦, got {sigan_all:?}"
    );
    println!("[AUDIT-2c] Taboo Guard 시간 -> {:?} (屍姦 absent: OK)", sigan_all);

    // -------------------------------------------------------------------------
    // (3) >= 15 VI untoned/low-freq real words that must NOT be falsely overwritten
    // -------------------------------------------------------------------------
    // Also populate common personal unigrams to ensure personal habits never trigger
    // false overwrites on valid untoned accented VI words.
    for _ in 0..3 {
        state.record_committed_word(LANG_VI, "đã", "hiện");
        state.record_committed_word(LANG_VI, "như", "thế");
        state.record_committed_word(LANG_VI, "cho", "thêm");
    }

    let protected_vi_words: &[(&str, &str)] = &[
        ("", "hiên"),
        ("ngồi", "hiên"),
        ("", "thê"),
        ("phu", "thê"),
        ("", "xuôi"),
        ("", "trêu"),
        ("", "nghiên"),
        ("", "thêu"),
        ("", "khiên"),
        ("", "phiên"),
        ("", "khuyên"),
        ("", "chuyên"),
        ("", "nguyên"),
        ("", "duyên"),
        ("", "tuyên"),
        ("", "siêu"),
        ("", "tiêu"),
        ("", "kiêu"),
        ("", "khơi"),
        ("", "trôi"),
    ];
    assert!(
        protected_vi_words.len() >= 15,
        "expected >= 15 protected VI words, got {}",
        protected_vi_words.len()
    );

    let mut vi_fp = Vec::new();
    for &(prev1, word) in protected_vi_words {
        assert!(
            word.chars().count() >= 3,
            "protected VI word '{word}' must be >= 3 chars to exercise ViExistingGuard"
        );
        assert!(
            state.vi_fst.get(word).is_some(),
            "protected VI word '{word}' must exist in vi.fst"
        );
        let got = state.autocorrect_word(LANG_VI, "", prev1, word, "", &[], &[]);
        if got.is_some() {
            vi_fp.push(format!("('{prev1}', '{word}') falsely overwritten -> {got:?}"));
        }
    }
    let vi_protected_ok = protected_vi_words.len() - vi_fp.len();
    println!(
        "[AUDIT-3] Protected VI Untoned/Real Words: {vi_protected_ok}/{} ({:.1}%) false_positives={}",
        protected_vi_words.len(),
        pct(vi_protected_ok, protected_vi_words.len()),
        vi_fp.len()
    );
    assert!(
        vi_fp.is_empty(),
        "VI real words must NOT be falsely overwritten: {vi_fp:?}"
    );

    // -------------------------------------------------------------------------
    // (4) Realistic noisy Glide trajectories (Gaussian jitter ~0.20*kw + overshoot)
    // -------------------------------------------------------------------------
    let kw = 100.0f32;
    let en_glide_words: &[&str] = &[
        "hello",
        "world",
        "keyboard",
        "morning",
        "tomorrow",
        "people",
        "because",
        "through",
        "between",
        "without",
        "another",
        "against",
        "company",
        "program",
        "problem",
        "service",
        "student",
        "country",
        "machine",
        "network",
        "project",
        "message",
        "picture",
        "kitchen",
        "weather",
        "holiday",
        "brother",
        "teacher",
        "history",
        "science",
    ];
    let mut en_top1 = 0usize;
    let mut en_top3 = 0usize;
    let mut en_top3_misses = Vec::new();
    for &word in en_glide_words {
        let (xs, ys) = simulate_noisy_swipe(word, &qwerty_map, kw, "v222-en");
        let preds = state.decode_glide(LANG_EN, &xs, &ys, 3);
        if preds.first().map(String::as_str) == Some(word) {
            en_top1 += 1;
        }
        if preds.iter().any(|w| w == word) {
            en_top3 += 1;
        } else {
            en_top3_misses.push(format!("'{word}' -> {preds:?}"));
        }
    }
    let en_top1_rate = pct(en_top1, en_glide_words.len());
    let en_top3_rate = pct(en_top3, en_glide_words.len());
    println!(
        "[AUDIT-4a] Noisy EN Glide (sigma=0.20*kw + overshoot): Top-1 = {en_top1}/{} ({en_top1_rate:.1}%), Top-3 = {en_top3}/{} ({en_top3_rate:.1}%)",
        en_glide_words.len(),
        en_glide_words.len()
    );
    if !en_top3_misses.is_empty() {
        println!("  EN Top-3 misses: {en_top3_misses:?}");
    }

    let vi_glide_cases: &[(&str, &str, &str)] = &[
        ("tiếng", "viet", "việt"),
        ("xin", "chao", "chào"),
        ("xin", "loi", "lỗi"),
        ("cảm", "on", "ơn"),
        ("việt", "nam", "nam"),
        ("hôm", "nay", "nay"),
        ("hôm", "qua", "qua"),
        ("chúng", "ta", "ta"),
        ("mọi", "nguoi", "người"),
        ("gia", "dinh", "đình"),
        ("công", "viec", "việc"),
        ("cuộc", "song", "sống"),
        ("thời", "gian", "gian"),
        ("phát", "trien", "triển"),
        ("thành", "pho", "phố"),
        ("chương", "trinh", "trình"),
        ("điện", "thoai", "thoại"),
        ("không", "the", "thể"),
        ("rất", "nhieu", "nhiều"),
        ("nhà", "nuoc", "nước"),
        ("học", "sinh", "sinh"),
        ("giáo", "duc", "dục"),
        ("bệnh", "vien", "viện"),
        ("kinh", "te", "tế"),
    ];
    let mut vi_top1 = 0usize;
    let mut vi_top3 = 0usize;
    let mut vi_top3_misses = Vec::new();
    for &(prev1, swipe_keys, expected) in vi_glide_cases {
        let (xs, ys) = simulate_noisy_swipe(swipe_keys, &qwerty_map, kw, "v222-vi");
        let preds = state.decode_glide_in_context(LANG_VI, prev1, &xs, &ys, 3);
        if preds.first().map(String::as_str) == Some(expected) {
            vi_top1 += 1;
        }
        if preds.iter().any(|w| w == expected) {
            vi_top3 += 1;
        } else {
            vi_top3_misses.push(format!("('{prev1}' + '{swipe_keys}') -> {preds:?}, expected '{expected}'"));
        }
    }
    let vi_top1_rate = pct(vi_top1, vi_glide_cases.len());
    let vi_top3_rate = pct(vi_top3, vi_glide_cases.len());
    println!(
        "[AUDIT-4b] Noisy VI Contextual Glide (sigma=0.20*kw + overshoot): Top-1 = {vi_top1}/{} ({vi_top1_rate:.1}%), Top-3 = {vi_top3}/{} ({vi_top3_rate:.1}%)",
        vi_glide_cases.len(),
        vi_glide_cases.len()
    );
    if !vi_top3_misses.is_empty() {
        println!("  VI Top-3 misses: {vi_top3_misses:?}");
    }

    // Sanity check: confirm noisy trajectories genuinely deviate from straight lines (>= 10px RMS).
    {
        let (cx, cy) = simulate_swipe("keyboard", &qwerty_map);
        let (nx, ny) = simulate_noisy_swipe("keyboard", &qwerty_map, kw, "v222-en");
        assert_eq!(cx.len(), nx.len());
        let rms = (cx
            .iter()
            .zip(nx.iter())
            .zip(cy.iter().zip(ny.iter()))
            .map(|((x0, x1), (y0, y1))| (x1 - x0).powi(2) + (y1 - y0).powi(2))
            .sum::<f32>()
            / cx.len() as f32)
            .sqrt();
        assert!(
            rms >= 0.12 * kw,
            "simulate_noisy_swipe must apply realistic jitter+overshoot, got RMS={rms:.1}px"
        );
    }

    assert!(
        en_top1_rate >= 80.0 && en_top3_rate >= 88.0,
        "Noisy EN Glide below realistic floor (Top-1 {en_top1_rate:.1}% >= 80%, Top-3 {en_top3_rate:.1}% >= 88%). Top-3 misses: {en_top3_misses:?}"
    );
    assert!(
        vi_top1_rate >= 80.0 && vi_top3_rate >= 90.0,
        "Noisy VI Glide below realistic floor (Top-1 {vi_top1_rate:.1}% >= 80%, Top-3 {vi_top3_rate:.1}% >= 90%). Top-3 misses: {vi_top3_misses:?}"
    );
}
