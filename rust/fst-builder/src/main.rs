use fst::{Map, MapBuilder};
use std::collections::{BTreeMap, HashMap, HashSet};
use std::env;
use std::fs::{self, File};
use std::io::{BufRead, BufReader, BufWriter};
use std::path::{Path, PathBuf};
use std::process;

/// Hard budget for all 11 uncompressed FST v2 assets combined (<= 9.5 MB).
const MAX_TOTAL_BYTES: u64 = 9_500_000;
const PROPER_NOUN_DEFAULT_FREQ: u64 = 250;
const VI_COMPOUND_SINGLE_FALLBACK_FREQ: u64 = 12_000;

/// Corpus file names, resolved against the corpus directory: `--corpus-dir <dir>`, else the
/// `JBOARD_CORPUS_DIR` environment variable, else `./corpora`. Every path can still be
/// overridden individually (`--vi-words`, `--ko-ngrams`, ...). No machine-specific absolute paths.
const CORPUS_DIR_ENV: &str = "JBOARD_CORPUS_DIR";
const DEFAULT_CORPUS_DIR: &str = "corpora";

const DEFAULT_VI_WORDS_PATH: &str = "vi_50k.txt";
const DEFAULT_VI_COMPOUNDS_PATH: &str = "vi_compounds.txt";
const DEFAULT_KO_WORDS_PATH: &str = "ko_50k.txt";
const DEFAULT_EN_NGRAMS_PATH: &str = "en_chat_ngrams.txt";
const DEFAULT_EN_MISSPELLINGS_PATH: &str = "en_misspellings.txt";
const DEFAULT_VI_NGRAMS_PATH: &str = "vi_chat_ngrams.txt";
const DEFAULT_KO_NGRAMS_PATH: &str = "ko_chat_ngrams.txt";
const DEFAULT_KO_SPACING_PATH: &str = "ko_spacing_counts.txt";
const DEFAULT_KO_HANJA_PATH: &str = "ko_hanja.txt";

const HANGUL_BASE: u32 = 0xAC00;
const HANGUL_END: u32 = 0xD7A3;

const CHOSEONG_COMPAT: [char; 19] = [
    'ㄱ', 'ㄲ', 'ㄴ', 'ㄷ', 'ㄸ', 'ㄹ', 'ㅁ', 'ㅂ', 'ㅃ', 'ㅅ', 'ㅆ', 'ㅇ', 'ㅈ', 'ㅉ', 'ㅊ', 'ㅋ',
    'ㅌ', 'ㅍ', 'ㅎ',
];

const JUNGSEONG_COMPAT: [char; 21] = [
    'ㅏ', 'ㅐ', 'ㅑ', 'ㅒ', 'ㅓ', 'ㅔ', 'ㅕ', 'ㅖ', 'ㅗ', 'ㅘ', 'ㅙ', 'ㅚ', 'ㅛ', 'ㅜ', 'ㅝ', 'ㅞ',
    'ㅟ', 'ㅠ', 'ㅡ', 'ㅢ', 'ㅣ',
];

const JONGSEONG_COMPAT: [char; 28] = [
    '\0', 'ㄱ', 'ㄲ', 'ㄳ', 'ㄴ', 'ㄵ', 'ㄶ', 'ㄷ', 'ㄹ', 'ㄺ', 'ㄻ', 'ㄼ', 'ㄽ', 'ㄾ', 'ㄿ', 'ㅀ',
    'ㅁ', 'ㅂ', 'ㅄ', 'ㅅ', 'ㅆ', 'ㅇ', 'ㅈ', 'ㅊ', 'ㅋ', 'ㅌ', 'ㅍ', 'ㅎ',
];

fn main() {
    if let Err(err) = run() {
        eprintln!("fst-builder error: {err}");
        process::exit(1);
    }
}

fn resolve_corpus_dir(cli_args: &[String]) -> PathBuf {
    if let Some(pos) = cli_args.iter().position(|a| a == "--corpus-dir") {
        if let Some(dir) = cli_args.get(pos + 1) {
            return PathBuf::from(dir);
        }
    }
    env::var_os(CORPUS_DIR_ENV)
        .map(PathBuf::from)
        .unwrap_or_else(|| PathBuf::from(DEFAULT_CORPUS_DIR))
}

fn run() -> Result<(), Box<dyn std::error::Error>> {
    let cli_args: Vec<String> = env::args().skip(1).collect();
    let corpus_dir = resolve_corpus_dir(&cli_args);
    let mut en_words_path = PathBuf::from("app/src/main/assets/dictionaries/en_words.txt");
    let mut en_proper_path = PathBuf::from("app/src/main/assets/dictionaries/en_proper.txt");
    let mut vi_words_path = corpus_dir.join(DEFAULT_VI_WORDS_PATH);
    let mut vi_compounds_path = corpus_dir.join(DEFAULT_VI_COMPOUNDS_PATH);
    let mut ko_words_path = corpus_dir.join(DEFAULT_KO_WORDS_PATH);
    let mut en_ngrams_path = corpus_dir.join(DEFAULT_EN_NGRAMS_PATH);
    let mut en_misspellings_path = corpus_dir.join(DEFAULT_EN_MISSPELLINGS_PATH);
    let mut vi_ngrams_path = corpus_dir.join(DEFAULT_VI_NGRAMS_PATH);
    let mut ko_ngrams_path = corpus_dir.join(DEFAULT_KO_NGRAMS_PATH);
    let mut ko_spacing_path = corpus_dir.join(DEFAULT_KO_SPACING_PATH);
    let mut ko_hanja_path = corpus_dir.join(DEFAULT_KO_HANJA_PATH);
    let mut out_dir = PathBuf::from("app/src/main/assets/fst");
    let mut max_en_entries: usize = 120_000;
    let mut max_vi_entries: usize = 45_000;
    let mut max_ko_entries: usize = 48_000;
    let mut max_en_ngrams: usize = 120_000;
    let mut max_vi_ngrams: usize = 115_000;
    let mut max_ko_ngrams: usize = 90_000;
    let mut max_ko_spacing: usize = 42_000;
    let mut max_ko_hanja: usize = 7_500;

    let mut args = cli_args.into_iter();
    while let Some(arg) = args.next() {
        match arg.as_str() {
            "--corpus-dir" => {
                // Already resolved by `resolve_corpus_dir`; just consume the value.
                args.next().ok_or("missing --corpus-dir value")?;
            }
            "--en-words" => {
                en_words_path = PathBuf::from(args.next().ok_or("missing --en-words value")?);
            }
            "--en-proper" => {
                en_proper_path = PathBuf::from(args.next().ok_or("missing --en-proper value")?);
            }
            "--vi-words" => {
                vi_words_path = PathBuf::from(args.next().ok_or("missing --vi-words value")?);
            }
            "--vi-compounds" => {
                vi_compounds_path =
                    PathBuf::from(args.next().ok_or("missing --vi-compounds value")?);
            }
            "--ko-words" => {
                ko_words_path = PathBuf::from(args.next().ok_or("missing --ko-words value")?);
            }
            "--en-ngrams" => {
                en_ngrams_path = PathBuf::from(args.next().ok_or("missing --en-ngrams value")?);
            }
            "--en-misspellings" => {
                en_misspellings_path =
                    PathBuf::from(args.next().ok_or("missing --en-misspellings value")?);
            }
            "--vi-ngrams" => {
                vi_ngrams_path = PathBuf::from(args.next().ok_or("missing --vi-ngrams value")?);
            }
            "--ko-ngrams" => {
                ko_ngrams_path = PathBuf::from(args.next().ok_or("missing --ko-ngrams value")?);
            }
            "--ko-spacing" => {
                ko_spacing_path = PathBuf::from(args.next().ok_or("missing --ko-spacing value")?);
            }
            "--ko-hanja" => {
                ko_hanja_path = PathBuf::from(args.next().ok_or("missing --ko-hanja value")?);
            }
            "--out-dir" => {
                out_dir = PathBuf::from(args.next().ok_or("missing --out-dir value")?);
            }
            "--max-en" => {
                max_en_entries = args
                    .next()
                    .ok_or("missing --max-en value")?
                    .parse::<usize>()?;
            }
            "--max-vi" => {
                max_vi_entries = args
                    .next()
                    .ok_or("missing --max-vi value")?
                    .parse::<usize>()?;
            }
            "--max-ko" => {
                max_ko_entries = args
                    .next()
                    .ok_or("missing --max-ko value")?
                    .parse::<usize>()?;
            }
            "--max-en-ngrams" => {
                max_en_ngrams = args
                    .next()
                    .ok_or("missing --max-en-ngrams value")?
                    .parse::<usize>()?;
            }
            "--max-vi-ngrams" => {
                max_vi_ngrams = args
                    .next()
                    .ok_or("missing --max-vi-ngrams value")?
                    .parse::<usize>()?;
            }
            "--max-ko-ngrams" => {
                max_ko_ngrams = args
                    .next()
                    .ok_or("missing --max-ko-ngrams value")?
                    .parse::<usize>()?;
            }
            "--max-ko-spacing" => {
                max_ko_spacing = args
                    .next()
                    .ok_or("missing --max-ko-spacing value")?
                    .parse::<usize>()?;
            }
            "--max-ko-hanja" => {
                max_ko_hanja = args
                    .next()
                    .ok_or("missing --max-ko-hanja value")?
                    .parse::<usize>()?;
            }
            other => {
                return Err(format!("unknown argument: {other}").into());
            }
        }
    }

    fs::create_dir_all(&out_dir)?;

    // 1. English FST (keep existing logic)
    let en_map = load_english_entries(&en_words_path, &en_proper_path, max_en_entries)?;

    // 2. Vietnamese FST (vi_50k + Viet74K single-syllables + curated core VI words)
    let vi_corpus_freqs = load_vi_frequency_table(&vi_words_path)?;
    let vi_map = build_vietnamese_entries(
        &vi_corpus_freqs,
        &vi_compounds_path,
        max_vi_entries,
    )?;

    // 3. Vietnamese tone-folded FST: "<ascii_folded_vi>\t<utf8_vi_word>" -> freq
    let vi_folded_map = build_vi_folded_entries(&vi_map);

    // 4. Korean FST (ko_50k + curated core KO words + conversational compounds)
    let ko_map = build_korean_entries(&ko_words_path, max_ko_entries)?;

    // 5. Korean Jamo-NFD compat FST: "<jamo_nfd_compat>\t<hangul_word>" -> freq
    let ko_jamo_map = build_ko_jamo_entries(&ko_map);

    // 6. English conversational n-gram FST: "<w1>\t<w2>" and "<w1> <w2>\t<w3>" -> weight
    let en_ngrams_map = build_en_ngrams(&en_ngrams_path, max_en_ngrams)?;

    // 7. English common misspellings FST: "<typo>\t<correction>" -> weight
    let en_misspellings_map = build_en_misspellings(&en_misspellings_path)?;

    // 8. Vietnamese conversational n-gram FST: "<w1>\t<w2>" and "<w1> <w2>\t<w3>" -> weight
    let vi_ngrams_map = build_vi_ngrams(
        &vi_ngrams_path,
        &vi_compounds_path,
        &vi_corpus_freqs,
        max_vi_ngrams,
    )?;

    // 9. Korean conversational n-gram FST: "<w1>\t<w2>" and "<w1> <w2>\t<w3>" -> weight
    let ko_ngrams_map = build_ko_ngrams(&ko_ngrams_path, &ko_map, max_ko_ngrams)?;

    // 10. Korean soyspacing cohesion FST
    let ko_spacing_map = build_ko_spacing(&ko_spacing_path, max_ko_spacing)?;

    // 11. Korean Hangul -> Hanja FST: "<hangul>\t<hanja>" -> weight
    let ko_hanja_map = build_ko_hanja(&ko_hanja_path, max_ko_hanja)?;

    let outputs: [(&str, &BTreeMap<String, u64>); 11] = [
        ("en.fst", &en_map),
        ("vi.fst", &vi_map),
        ("vi_folded.fst", &vi_folded_map),
        ("ko.fst", &ko_map),
        ("ko_jamo.fst", &ko_jamo_map),
        ("en_ngrams.fst", &en_ngrams_map),
        ("en_misspellings.fst", &en_misspellings_map),
        ("vi_ngrams.fst", &vi_ngrams_map),
        ("ko_ngrams.fst", &ko_ngrams_map),
        ("ko_spacing.fst", &ko_spacing_map),
        ("ko_hanja.fst", &ko_hanja_map),
    ];

    let mut total_bytes: u64 = 0;
    println!("Built FST v2 dictionaries in {}:", out_dir.display());
    for (filename, map) in &outputs {
        let path = out_dir.join(filename);
        let bytes = write_and_verify_fst(&path, map)?;
        total_bytes += bytes;
        println!(
            "  {:<20} {:>7} entries, {:>9} bytes ({:.2} KB)",
            filename,
            map.len(),
            bytes,
            bytes as f64 / 1024.0
        );
    }

    println!(
        "  {:<20} {:>9} bytes ({:.2} MB / budget {:.2} MB)",
        "TOTAL:",
        total_bytes,
        total_bytes as f64 / 1_000_000.0,
        MAX_TOTAL_BYTES as f64 / 1_000_000.0
    );

    if total_bytes > MAX_TOTAL_BYTES {
        return Err(format!(
            "total FST size ({total_bytes} bytes) exceeds 9.5MB budget ({MAX_TOTAL_BYTES} bytes)"
        )
        .into());
    }

    Ok(())
}

/// Quantize raw English corpus frequencies into `[1, 1_000_000]` using a monotonic
/// log-linear scale so frequency ranking is preserved while keeping FST output
/// encoding compact.
fn scale_en_freq(raw: u64) -> u64 {
    if raw == 0 {
        return 1;
    }
    let scaled = ((raw as f64).ln() * 40_000.0).round() as u64;
    scaled.clamp(1, 1_000_000)
}

/// Quantize raw VI/KO subtitle corpus frequencies into `[1, 600_000]` using a
/// monotonic log-linear scale so high-frequency corpus words rank cleanly alongside
/// curated core vocabulary.
fn scale_corpus_freq(raw: u64) -> u64 {
    if raw == 0 {
        return 1;
    }
    let scaled = (((raw as f64) + 1.0).ln() * 42_000.0).round() as u64;
    scaled.clamp(1, 600_000)
}

fn load_english_entries(
    en_words_path: &Path,
    en_proper_path: &Path,
    max_entries: usize,
) -> Result<BTreeMap<String, u64>, Box<dyn std::error::Error>> {
    let mut ranked: Vec<(String, u64)> = Vec::new();

    let file = File::open(en_words_path)?;
    let reader = BufReader::new(file);
    for line in reader.lines() {
        let line = line?;
        let trimmed = line.trim();
        if trimmed.is_empty() || trimmed.starts_with('#') {
            continue;
        }
        let mut parts = trimmed.split('\t');
        let Some(word_raw) = parts.next() else {
            continue;
        };
        let word = word_raw.trim().to_lowercase();
        if word.is_empty() || word.len() > 48 {
            continue;
        }
        let freq_raw = parts
            .next()
            .and_then(|s| s.trim().parse::<u64>().ok())
            .unwrap_or(1);
        ranked.push((word, scale_en_freq(freq_raw)));
    }

    ranked.sort_unstable_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0)));

    let mut entries: BTreeMap<String, u64> = BTreeMap::new();
    for (word, freq) in ranked.into_iter().take(max_entries) {
        entries
            .entry(word)
            .and_modify(|v| {
                if freq > *v {
                    *v = freq;
                }
            })
            .or_insert(freq);
    }

    if en_proper_path.exists() {
        let proper_file = File::open(en_proper_path)?;
        let proper_reader = BufReader::new(proper_file);
        for line in proper_reader.lines() {
            let line = line?;
            let trimmed = line.trim();
            if trimmed.is_empty() || trimmed.starts_with('#') {
                continue;
            }
            let Some(first_col) = trimmed.split('\t').next() else {
                continue;
            };
            let word = first_col.trim().to_lowercase();
            if word.is_empty() || word.len() > 48 {
                continue;
            }
            entries.entry(word).or_insert(PROPER_NOUN_DEFAULT_FREQ);
        }
    }

    Ok(entries)
}

/// Checks if a character is a valid NFC lowercase Vietnamese letter (excluding f, j, w, z).
#[inline]
fn is_vi_letter(ch: char) -> bool {
    matches!(
        ch,
        'a'..='e'
            | 'g'..='i'
            | 'k'..='v'
            | 'x'
            | 'y'
            | 'à' | 'á' | 'ả' | 'ã' | 'ạ'
            | 'ă' | 'ằ' | 'ắ' | 'ẳ' | 'ẵ' | 'ặ'
            | 'â' | 'ầ' | 'ấ' | 'ẩ' | 'ẫ' | 'ậ'
            | 'đ'
            | 'è' | 'é' | 'ẻ' | 'ẽ' | 'ẹ'
            | 'ê' | 'ề' | 'ế' | 'ể' | 'ễ' | 'ệ'
            | 'ì' | 'í' | 'ỉ' | 'ĩ' | 'ị'
            | 'ò' | 'ó' | 'ỏ' | 'õ' | 'ọ'
            | 'ô' | 'ồ' | 'ố' | 'ổ' | 'ỗ' | 'ộ'
            | 'ơ' | 'ờ' | 'ớ' | 'ở' | 'ỡ' | 'ợ'
            | 'ù' | 'ú' | 'ủ' | 'ũ' | 'ụ'
            | 'ư' | 'ừ' | 'ứ' | 'ử' | 'ữ' | 'ự'
            | 'ỳ' | 'ý' | 'ỷ' | 'ỹ' | 'ỵ'
    )
}

/// Validates a single NFC lowercase Vietnamese word/syllable.
fn is_valid_vi_word(word: &str) -> bool {
    let char_count = word.chars().count();
    char_count >= 1 && char_count <= 24 && word.chars().all(is_vi_letter)
}

/// Non-Vietnamese ASCII consonant clusters and doubled letters common in English/foreign
/// subtitle tokens (`vi_50k.txt`) that never occur in native Vietnamese orthography.
const NON_VI_ASCII_CLUSTERS: &[&str] = &[
    "dl", "bl", "pr", "cr", "dr", "fr", "gr", "pl", "sl", "sp", "st", "sc", "ck", "sh", "ee",
    "oo", "ll", "ss", "tt", "br", "cl", "fl", "gl", "kl", "kr", "sk", "sm", "sn", "sq", "sw",
    "tw", "wh", "wr", "bb", "cc", "dd", "gg", "kk", "mm", "nn", "pp", "rr", "vv",
];

/// Returns `true` when `word` looks like a non-Vietnamese foreign token (e.g. `deepak`,
/// `omnicorp`, `mcmillan`, `hardscrabble`, `sulley`, `gotaland`) that should be excluded
/// from `vi.fst` and `vi_folded.fst`.
///
/// Words present in Viet74K (`in_viet74k == true`) are preserved.
fn is_non_vi_foreign_word(word: &str, in_viet74k: bool) -> bool {
    if in_viet74k {
        return false;
    }
    if word.chars().count() > 7 {
        return true;
    }
    if NON_VI_ASCII_CLUSTERS.iter().any(|cl| word.contains(cl)) {
        return true;
    }
    if let Some(last) = word.chars().last() {
        if matches!(last, 'b' | 'd' | 'đ' | 'k' | 'l' | 'q' | 'r' | 's' | 'v' | 'x') {
            return true;
        }
        if last == 'g' && !word.ends_with("ng") {
            return true;
        }
        if last == 'h' && !(word.ends_with("ch") || word.ends_with("nh")) {
            return true;
        }
    }
    false
}

/// Validates a pure Hangul syllable word (`U+AC00..=U+D7A3`).
fn is_valid_ko_word(word: &str) -> bool {
    let char_count = word.chars().count();
    char_count >= 1
        && char_count <= 20
        && word.chars().all(|c| {
            let cp = c as u32;
            (HANGUL_BASE..=HANGUL_END).contains(&cp)
        })
}

/// Folds a lowercase UTF-8 Vietnamese string into plain ASCII (stripping tones,
/// vowel modifiers, and mapping `đ` -> `d`).
fn fold_vi_to_ascii(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    for ch in input.chars() {
        let mapped = match ch {
            'a' | 'à' | 'á' | 'ả' | 'ã' | 'ạ' | 'ă' | 'ằ' | 'ắ' | 'ẳ' | 'ẵ' | 'ặ' | 'â'
            | 'ầ' | 'ấ' | 'ẩ' | 'ẫ' | 'ậ' => 'a',
            'e' | 'è' | 'é' | 'ẻ' | 'ẽ' | 'ẹ' | 'ê' | 'ề' | 'ế' | 'ể' | 'ễ' | 'ệ' => 'e',
            'i' | 'ì' | 'í' | 'ỉ' | 'ĩ' | 'ị' => 'i',
            'o' | 'ò' | 'ó' | 'ỏ' | 'õ' | 'ọ' | 'ô' | 'ồ' | 'ố' | 'ổ' | 'ỗ' | 'ộ' | 'ơ'
            | 'ờ' | 'ớ' | 'ở' | 'ỡ' | 'ợ' => 'o',
            'u' | 'ù' | 'ú' | 'ủ' | 'ũ' | 'ụ' | 'ư' | 'ừ' | 'ứ' | 'ử' | 'ữ' | 'ự' => 'u',
            'y' | 'ỳ' | 'ý' | 'ỷ' | 'ỹ' | 'ỵ' => 'y',
            'đ' => 'd',
            other => other,
        };
        out.push(mapped);
    }
    out
}

/// Decomposes Hangul syllables (`U+AC00..=U+D7A3`) to Compatibility Jamo (`U+3131..=U+3163`).
/// Non-syllable characters (including standalone Compatibility Jamo) pass through unchanged.
fn decompose_hangul_to_compat_jamo(input: &str) -> String {
    let mut out = String::with_capacity(input.len() * 2);
    for ch in input.chars() {
        let cp = ch as u32;
        if (HANGUL_BASE..=HANGUL_END).contains(&cp) {
            let s = cp - HANGUL_BASE;
            let l = (s / 588) as usize;
            let v = ((s % 588) / 28) as usize;
            let t = (s % 28) as usize;
            out.push(CHOSEONG_COMPAT[l]);
            out.push(JUNGSEONG_COMPAT[v]);
            if t > 0 {
                out.push(JONGSEONG_COMPAT[t]);
            }
        } else {
            out.push(ch);
        }
    }
    out
}

fn insert_max(map: &mut BTreeMap<String, u64>, key: String, freq: u64) {
    if key.is_empty() {
        return;
    }
    map.entry(key)
        .and_modify(|v| {
            if freq > *v {
                *v = freq;
            }
        })
        .or_insert(freq);
}

fn insert_curated(map: &mut BTreeMap<String, u64>, items: &[(&str, u64)]) {
    for &(word, freq) in items {
        let key = word.trim().to_lowercase();
        insert_max(map, key, freq);
    }
}

/// Loads `vi_50k.txt` (`<word> <freq>` or `<word>\t<freq>`) into a lookup map of
/// validated NFC Vietnamese words -> raw corpus frequency.
fn load_vi_frequency_table(
    vi_words_path: &Path,
) -> Result<HashMap<String, u64>, Box<dyn std::error::Error>> {
    let mut table = HashMap::with_capacity(40_000);
    if !vi_words_path.exists() {
        return Ok(table);
    }
    let file = File::open(vi_words_path)?;
    let reader = BufReader::new(file);
    for line in reader.lines() {
        let line = line?;
        let trimmed = line.trim();
        if trimmed.is_empty() || trimmed.starts_with('#') {
            continue;
        }
        let mut parts = trimmed.split_whitespace();
        let Some(word_raw) = parts.next() else {
            continue;
        };
        let word = word_raw.to_lowercase();
        if !is_valid_vi_word(&word) {
            continue;
        }
        let freq_raw = parts
            .next()
            .and_then(|s| s.parse::<u64>().ok())
            .unwrap_or(1);
        table
            .entry(word)
            .and_modify(|v| {
                if freq_raw > *v {
                    *v = freq_raw;
                }
            })
            .or_insert(freq_raw);
    }
    Ok(table)
}

fn build_vietnamese_entries(
    vi_corpus_freqs: &HashMap<String, u64>,
    vi_compounds_path: &Path,
    max_entries: usize,
) -> Result<BTreeMap<String, u64>, Box<dyn std::error::Error>> {
    let mut ranked: HashMap<String, u64> = HashMap::with_capacity(45_000);

    // 1. Load Viet74K syllable whitelist & single-syllable entries from vi_compounds.txt
    let mut viet74k_syllables: HashSet<String> = HashSet::with_capacity(12_000);
    let mut viet74k_singles: Vec<String> = Vec::with_capacity(8_000);
    if vi_compounds_path.exists() {
        let file = File::open(vi_compounds_path)?;
        let reader = BufReader::new(file);
        for line in reader.lines() {
            let line = line?;
            let trimmed = line.trim().to_lowercase();
            if trimmed.is_empty() || trimmed.contains('-') {
                continue;
            }
            let parts: Vec<&str> = trimmed.split_whitespace().collect();
            for &part in &parts {
                if is_valid_vi_word(part) {
                    viet74k_syllables.insert(part.to_string());
                }
            }
            if parts.len() == 1 && is_valid_vi_word(parts[0]) {
                viet74k_singles.push(parts[0].to_string());
            }
        }
    }

    // 2. Add corpus frequency entries from vi_50k.txt, filtering out non-Vietnamese foreign noise
    for (word, &raw_freq) in vi_corpus_freqs {
        if is_non_vi_foreign_word(word, viet74k_syllables.contains(word)) {
            continue;
        }
        let scaled = scale_corpus_freq(raw_freq);
        ranked
            .entry(word.clone())
            .and_modify(|v| {
                if scaled > *v {
                    *v = scaled;
                }
            })
            .or_insert(scaled);
    }

    // 3. Add single-syllable entries from Viet74K (vi_compounds.txt)
    for word in viet74k_singles {
        ranked
            .entry(word)
            .or_insert(VI_COMPOUND_SINGLE_FALLBACK_FREQ);
    }

    // 4. Merge curated core VI syllables & compounds (always preserved at top priority)
    let mut curated = BTreeMap::new();
    insert_curated(&mut curated, CURATED_VI_SYLLABLES);
    insert_curated(&mut curated, CURATED_VI_COMPOUNDS);
    for (word, freq) in &curated {
        ranked
            .entry(word.clone())
            .and_modify(|v| {
                if *freq > *v {
                    *v = *freq;
                }
            })
            .or_insert(*freq);
    }

    // Sort by frequency descending and cap to max_entries while keeping all curated entries
    let mut pairs: Vec<(String, u64)> = ranked.into_iter().collect();
    pairs.sort_unstable_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0)));

    let mut map = BTreeMap::new();
    for (word, freq) in pairs.into_iter().take(max_entries) {
        insert_max(&mut map, word, freq);
    }
    for (word, freq) in curated {
        insert_max(&mut map, word, freq);
    }
    Ok(map)
}

/// Builds `vi_folded.fst` mapping `'<ascii_folded_vi>\t<utf8_vi_word>' -> freq`.
fn build_vi_folded_entries(vi_map: &BTreeMap<String, u64>) -> BTreeMap<String, u64> {
    let mut folded_map = BTreeMap::new();
    for (word, &freq) in vi_map {
        let folded = fold_vi_to_ascii(word);
        let key = format!("{folded}\t{word}");
        insert_max(&mut folded_map, key, freq);
    }
    folded_map
}

fn build_korean_entries(
    ko_words_path: &Path,
    max_entries: usize,
) -> Result<BTreeMap<String, u64>, Box<dyn std::error::Error>> {
    let mut ranked: HashMap<String, u64> = HashMap::with_capacity(50_000);

    // 1. Load ko_50k.txt
    if ko_words_path.exists() {
        let file = File::open(ko_words_path)?;
        let reader = BufReader::new(file);
        for line in reader.lines() {
            let line = line?;
            let trimmed = line.trim();
            if trimmed.is_empty() || trimmed.starts_with('#') {
                continue;
            }
            let mut parts = trimmed.split_whitespace();
            let Some(word) = parts.next() else {
                continue;
            };
            if !is_valid_ko_word(word) {
                continue;
            }
            let freq_raw = parts
                .next()
                .and_then(|s| s.parse::<u64>().ok())
                .unwrap_or(1);
            let scaled = scale_corpus_freq(freq_raw);
            ranked
                .entry(word.to_string())
                .and_modify(|v| {
                    if scaled > *v {
                        *v = scaled;
                    }
                })
                .or_insert(scaled);
        }
    }

    // 2. Merge curated core KO words
    let mut curated = BTreeMap::new();
    insert_curated(&mut curated, CURATED_KO_WORDS);
    for (word, freq) in &curated {
        ranked
            .entry(word.clone())
            .and_modify(|v| {
                if *freq > *v {
                    *v = *freq;
                }
            })
            .or_insert(*freq);
    }

    let mut pairs: Vec<(String, u64)> = ranked.into_iter().collect();
    pairs.sort_unstable_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0)));

    let mut map = BTreeMap::new();
    for (word, freq) in pairs.into_iter().take(max_entries) {
        insert_max(&mut map, word, freq);
    }
    for (word, freq) in curated {
        insert_max(&mut map, word, freq);
    }
    Ok(map)
}

/// Builds `ko_jamo.fst` mapping `'<jamo_nfd_compat>\t<hangul_word>' -> freq`.
fn build_ko_jamo_entries(ko_map: &BTreeMap<String, u64>) -> BTreeMap<String, u64> {
    let mut jamo_map = BTreeMap::new();
    for (word, &freq) in ko_map {
        let jamo = decompose_hangul_to_compat_jamo(word);
        let key = format!("{jamo}\t{word}");
        insert_max(&mut jamo_map, key, freq);
    }
    jamo_map
}

/// Computes a smooth n-gram weight from component syllable corpus frequencies.
fn vi_compound_weight(syllables: &[&str], vi_corpus_freqs: &HashMap<String, u64>) -> u64 {
    let mut log_sum = 0.0_f64;
    for &s in syllables {
        let raw = vi_corpus_freqs.get(s).copied().unwrap_or(2) as f64;
        log_sum += (raw + 1.0).ln();
    }
    let avg_log = log_sum / (syllables.len() as f64);
    let weight = (avg_log * 32_000.0).round() as u64;
    weight.clamp(500, 450_000)
}

/// Validates a plain lowercase English token (allowing internal apostrophes).
fn is_valid_en_token(tok: &str) -> bool {
    let len = tok.len();
    len >= 1
        && len <= 24
        && !tok.starts_with('\'')
        && !tok.ends_with('\'')
        && tok.bytes().all(|b| b.is_ascii_lowercase() || b == b'\'')
}

/// Validates a Hanja string (CJK Unified Ideographs / Compatibility Ideographs).
fn is_valid_hanja(s: &str) -> bool {
    !s.is_empty()
        && s.chars().count() <= 8
        && s.chars().all(|c| {
            let cp = c as u32;
            (0x4E00..=0x9FFF).contains(&cp)
                || (0x3400..=0x4DBF).contains(&cp)
                || (0xF900..=0xFAFF).contains(&cp)
        })
}

/// Computes Damerau-Levenshtein edit distance between two ASCII strings.
#[cfg(test)]
fn damerau_levenshtein_ascii(a: &str, b: &str) -> usize {
    let ab = a.as_bytes();
    let bb = b.as_bytes();
    let la = ab.len();
    let lb = bb.len();
    let mut d = vec![vec![0usize; lb + 1]; la + 1];
    for (i, row) in d.iter_mut().enumerate().take(la + 1) {
        row[0] = i;
    }
    for j in 0..=lb {
        d[0][j] = j;
    }
    for i in 1..=la {
        for j in 1..=lb {
            let cost = usize::from(ab[i - 1] != bb[j - 1]);
            let mut best = (d[i - 1][j] + 1)
                .min(d[i][j - 1] + 1)
                .min(d[i - 1][j - 1] + cost);
            if i > 1 && j > 1 && ab[i - 1] == bb[j - 2] && ab[i - 2] == bb[j - 1] {
                best = best.min(d[i - 2][j - 2] + 1);
            }
            d[i][j] = best;
        }
    }
    d[la][lb]
}

/// Caps a candidate map to `max_entries` by descending weight while always preserving `curated`.
fn cap_ngram_map(
    ranked: HashMap<String, u64>,
    curated: &BTreeMap<String, u64>,
    max_entries: usize,
) -> BTreeMap<String, u64> {
    let mut pairs: Vec<(String, u64)> = ranked.into_iter().collect();
    pairs.sort_unstable_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0)));

    let mut map = BTreeMap::new();
    for (k, v) in pairs.into_iter().take(max_entries) {
        insert_max(&mut map, k, v);
    }
    for (k, &v) in curated {
        insert_max(&mut map, k.clone(), v);
    }
    map
}

/// Builds `en_ngrams.fst` mapping `'<w1>\t<w2>'` and `'<w1> <w2>\t<w3>'` -> weight.
/// Reserves dedicated bigram and trigram budgets so high-frequency bigrams never evict
/// conversational corpus trigrams.
fn build_en_ngrams(
    en_ngrams_path: &Path,
    max_entries: usize,
) -> Result<BTreeMap<String, u64>, Box<dyn std::error::Error>> {
    let max_trigrams = (max_entries / 5).min(25_000);
    let max_bigrams = max_entries.saturating_sub(max_trigrams);
    let mut ranked_bigrams: HashMap<String, u64> = HashMap::with_capacity(max_bigrams.min(120_000));
    let mut ranked_trigrams: HashMap<String, u64> = HashMap::with_capacity(max_trigrams);

    if en_ngrams_path.exists() {
        let file = File::open(en_ngrams_path)?;
        let reader = BufReader::new(file);
        for line in reader.lines() {
            let line = line?;
            let trimmed = line.trim();
            if trimmed.is_empty() || trimmed.starts_with('#') {
                continue;
            }
            let mut parts = trimmed.split('\t');
            let Some(ctx_raw) = parts.next() else {
                continue;
            };
            let Some(next_raw) = parts.next() else {
                continue;
            };
            let ctx = ctx_raw.trim().to_ascii_lowercase();
            let next = next_raw.trim().to_ascii_lowercase();
            if !is_valid_en_token(&next) {
                continue;
            }
            let ctx_tokens: Vec<&str> = ctx.split_whitespace().collect();
            let is_trigram = match ctx_tokens.as_slice() {
                [w1] if is_valid_en_token(w1) => false,
                [w1, w2] if is_valid_en_token(w1) && is_valid_en_token(w2) => true,
                _ => continue,
            };
            let raw_cnt = parts
                .next()
                .and_then(|s| s.trim().parse::<u64>().ok())
                .unwrap_or(1);
            let weight = scale_corpus_freq(raw_cnt);
            let key = format!("{}\t{}", ctx_tokens.join(" "), next);
            let target = if is_trigram {
                &mut ranked_trigrams
            } else {
                &mut ranked_bigrams
            };
            target
                .entry(key)
                .and_modify(|v| {
                    if weight > *v {
                        *v = weight;
                    }
                })
                .or_insert(weight);
        }
    }

    let mut curated = BTreeMap::new();
    for &(key, weight) in CURATED_EN_NGRAMS {
        insert_max(&mut curated, key.to_string(), weight);
    }

    let mut map = cap_ngram_map(ranked_bigrams, &BTreeMap::new(), max_bigrams);
    let trigrams_map = cap_ngram_map(ranked_trigrams, &curated, max_trigrams);
    for (k, v) in trigrams_map {
        insert_max(&mut map, k, v);
    }
    Ok(map)
}

/// Builds `en_misspellings.fst` mapping `'<typo>\t<correction>'` -> weight.
fn build_en_misspellings(
    en_misspellings_path: &Path,
) -> Result<BTreeMap<String, u64>, Box<dyn std::error::Error>> {
    let mut map = BTreeMap::new();

    if en_misspellings_path.exists() {
        let file = File::open(en_misspellings_path)?;
        let reader = BufReader::new(file);
        for line in reader.lines() {
            let line = line?;
            let trimmed = line.trim();
            if trimmed.is_empty() || trimmed.starts_with('#') {
                continue;
            }
            let mut parts = trimmed.split('\t');
            let Some(typo_raw) = parts.next() else {
                continue;
            };
            let Some(corr_raw) = parts.next() else {
                continue;
            };
            let typo = typo_raw.trim().to_ascii_lowercase();
            let corr = corr_raw.trim();
            if typo.len() < 2
                || typo.len() > 28
                || !typo.bytes().all(|b| b.is_ascii_lowercase())
                || corr.is_empty()
                || typo == corr.to_ascii_lowercase()
            {
                continue;
            }
            let weight = parts
                .next()
                .and_then(|s| s.trim().parse::<u64>().ok())
                .unwrap_or(500_000);
            insert_max(&mut map, format!("{typo}\t{corr}"), weight);
        }
    }

    for &(typo, corr, weight) in CURATED_EN_MISSPELLINGS {
        insert_max(&mut map, format!("{typo}\t{corr}"), weight);
    }

    Ok(map)
}

/// Builds `vi_ngrams.fst` mapping `'<w1>\t<w2>'` and `'<w1> <w2>\t<w3>'` -> weight.
fn build_vi_ngrams(
    vi_ngrams_path: &Path,
    vi_compounds_path: &Path,
    vi_corpus_freqs: &HashMap<String, u64>,
    max_entries: usize,
) -> Result<BTreeMap<String, u64>, Box<dyn std::error::Error>> {
    let mut ranked: HashMap<String, u64> = HashMap::with_capacity(max_entries.min(150_000));

    // 1. Load conversational VI chat bigrams/trigrams from vi_chat_ngrams.txt
    if vi_ngrams_path.exists() {
        let file = File::open(vi_ngrams_path)?;
        let reader = BufReader::new(file);
        for line in reader.lines() {
            let line = line?;
            let trimmed = line.trim();
            if trimmed.is_empty() || trimmed.starts_with('#') {
                continue;
            }
            let mut parts = trimmed.split('\t');
            let Some(ctx_raw) = parts.next() else {
                continue;
            };
            let Some(next_raw) = parts.next() else {
                continue;
            };
            let ctx = ctx_raw.trim().to_lowercase();
            let next = next_raw.trim().to_lowercase();
            if !is_valid_vi_word(&next) {
                continue;
            }
            let ctx_tokens: Vec<&str> = ctx.split_whitespace().collect();
            let valid_ctx = match ctx_tokens.as_slice() {
                [w1] => is_valid_vi_word(w1),
                [w1, w2] => is_valid_vi_word(w1) && is_valid_vi_word(w2),
                _ => false,
            };
            if !valid_ctx {
                continue;
            }
            let raw_cnt = parts
                .next()
                .and_then(|s| s.trim().parse::<u64>().ok())
                .unwrap_or(1);
            let weight = scale_corpus_freq(raw_cnt);
            let key = format!("{}\t{}", ctx_tokens.join(" "), next);
            ranked
                .entry(key)
                .and_modify(|v| {
                    if weight > *v {
                        *v = weight;
                    }
                })
                .or_insert(weight);
        }
    }

    // 2. Extract 2- and 3-syllable compounds from Viet74K (vi_compounds.txt)
    if vi_compounds_path.exists() {
        let file = File::open(vi_compounds_path)?;
        let reader = BufReader::new(file);
        for line in reader.lines() {
            let line = line?;
            let trimmed = line.trim().to_lowercase();
            if trimmed.is_empty() || trimmed.contains('-') {
                continue;
            }
            let parts: Vec<&str> = trimmed.split_whitespace().collect();
            match parts.as_slice() {
                [w1, w2] if is_valid_vi_word(w1) && is_valid_vi_word(w2) => {
                    let weight = vi_compound_weight(&[w1, w2], vi_corpus_freqs);
                    ranked
                        .entry(format!("{w1}\t{w2}"))
                        .and_modify(|v| {
                            if weight > *v {
                                *v = weight;
                            }
                        })
                        .or_insert(weight);
                }
                [w1, w2, w3]
                    if is_valid_vi_word(w1)
                        && is_valid_vi_word(w2)
                        && is_valid_vi_word(w3) =>
                {
                    let weight = vi_compound_weight(&[w1, w2, w3], vi_corpus_freqs);
                    ranked
                        .entry(format!("{w1} {w2}\t{w3}"))
                        .and_modify(|v| {
                            if weight > *v {
                                *v = weight;
                            }
                        })
                        .or_insert(weight);
                    let lead = (weight / 2).max(500);
                    ranked
                        .entry(format!("{w1}\t{w2}"))
                        .and_modify(|v| {
                            if lead > *v {
                                *v = lead;
                            }
                        })
                        .or_insert(lead);
                }
                _ => {}
            }
        }
    }

    // 3. Curated everyday Vietnamese compounds & conversational n-grams (always preserved)
    let mut curated = BTreeMap::new();
    for &(phrase, freq) in CURATED_VI_COMPOUNDS {
        let parts: Vec<&str> = phrase.split_whitespace().collect();
        match parts.as_slice() {
            [w1, w2] => insert_max(&mut curated, format!("{w1}\t{w2}"), freq),
            [w1, w2, w3] => {
                insert_max(&mut curated, format!("{w1} {w2}\t{w3}"), freq);
                insert_max(&mut curated, format!("{w1}\t{w2}"), (freq * 3) / 4);
            }
            _ => {}
        }
    }
    for &(key, weight) in CURATED_VI_NGRAMS {
        insert_max(&mut curated, key.to_string(), weight);
    }

    Ok(cap_ngram_map(ranked, &curated, max_entries))
}

/// Builds `ko_ngrams.fst` mapping `'<w1>\t<w2>'` and `'<w1> <w2>\t<w3>'` -> weight.
fn build_ko_ngrams(
    ko_ngrams_path: &Path,
    ko_map: &BTreeMap<String, u64>,
    max_entries: usize,
) -> Result<BTreeMap<String, u64>, Box<dyn std::error::Error>> {
    let mut ranked: HashMap<String, u64> = HashMap::with_capacity(max_entries.min(120_000));

    // 1. Load conversational KO chat bigrams/trigrams from ko_chat_ngrams.txt
    if ko_ngrams_path.exists() {
        let file = File::open(ko_ngrams_path)?;
        let reader = BufReader::new(file);
        for line in reader.lines() {
            let line = line?;
            let trimmed = line.trim();
            if trimmed.is_empty() || trimmed.starts_with('#') {
                continue;
            }
            let mut parts = trimmed.split('\t');
            let Some(ctx_raw) = parts.next() else {
                continue;
            };
            let Some(next_raw) = parts.next() else {
                continue;
            };
            let ctx = ctx_raw.trim();
            let next = next_raw.trim();
            if !is_valid_ko_word(next) {
                continue;
            }
            let ctx_tokens: Vec<&str> = ctx.split_whitespace().collect();
            let valid_ctx = match ctx_tokens.as_slice() {
                [w1] => is_valid_ko_word(w1),
                [w1, w2] => is_valid_ko_word(w1) && is_valid_ko_word(w2),
                _ => false,
            };
            if !valid_ctx {
                continue;
            }
            let raw_cnt = parts
                .next()
                .and_then(|s| s.trim().parse::<u64>().ok())
                .unwrap_or(1);
            let weight = scale_corpus_freq(raw_cnt);
            let key = format!("{}\t{}", ctx_tokens.join(" "), next);
            ranked
                .entry(key)
                .and_modify(|v| {
                    if weight > *v {
                        *v = weight;
                    }
                })
                .or_insert(weight);
        }
    }

    // 2. Curated everyday Korean conversational bigrams & trigrams
    let mut curated = BTreeMap::new();
    for &(key, weight) in CURATED_KO_NGRAMS {
        insert_max(&mut curated, key.to_string(), weight);
    }

    // 3. Productive Korean collocations (verified adverb/subject/time/noun + predicate pairs)
    //    Weighted by component frequencies in ko_map when available.
    let collocation_groups: &[(&[&str], &[&str], u64)] = &[
        // Degree adverbs + common predicates
        (
            &[
                "정말", "진짜", "너무", "아주", "많이", "조금", "좀", "완전", "제일", "가장",
                "매우", "참", "엄청", "되게", "굉장히",
            ],
            &[
                "좋아요", "좋아", "좋네요", "좋았어요", "고마워요", "고마워", "감사합니다",
                "감사해요", "죄송합니다", "죄송해요", "미안해요", "미안해", "맛있어요",
                "재미있어요", "예뻐요", "멋져요", "힘들어요", "피곤해요", "바빠요", "심심해요",
                "행복해요", "기뻐요", "슬퍼요", "궁금해요", "어려워요", "쉬워요", "추워요",
                "더워요", "귀여워요", "괜찮아요", "괜찮아", "잘해요", "잘했어요", "멋있어요",
                "신기해요", "놀랐어요", "반가워요", "보고싶어요", "사랑해요", "사랑해",
                "부럽네요", "아쉬워요", "다행이에요", "큰일이에요", "심각해요",
            ],
            180_000,
        ),
        // Frequency/manner adverbs + common actions
        (
            &[
                "잘", "안", "못", "더", "다", "항상", "자주", "가끔", "다시", "계속", "빨리",
                "천천히", "바로", "곧", "먼저", "같이", "함께", "혼자", "이미", "벌써", "아직",
            ],
            &[
                "해요", "했어요", "할게요", "할까요", "하세요", "해주세요", "가요", "갔어요",
                "갈게요", "갈까요", "와요", "왔어요", "올게요", "먹어요", "먹었어요",
                "먹을까요", "봐요", "봤어요", "볼게요", "알아요", "알겠어요", "몰라요",
                "있어요", "없어요", "돼요", "됐어요", "될까요", "보냈어요", "보낼게요",
                "받았어요", "확인했어요", "확인할게요", "연락할게요", "만나요", "만날까요",
                "도착했어요", "출발했어요", "끝났어요", "시작해요", "기다려요", "기다릴게요",
                "부탁해요", "부탁드립니다", "지내요", "지냈어요", "잤어요", "쉬세요",
            ],
            150_000,
        ),
        // Time expressions + common daily predicates
        (
            &[
                "오늘", "내일", "어제", "지금", "나중에", "아까", "방금", "아침에", "점심에",
                "저녁에", "밤에", "주말에", "평일에", "다음에", "이따가", "월요일에", "화요일에",
                "수요일에", "목요일에", "금요일에", "토요일에", "일요일에",
            ],
            &[
                "만나요", "만날까요", "봐요", "볼까요", "가요", "갈게요", "갈까요", "와요",
                "올게요", "해요", "했어요", "할게요", "할까요", "먹어요", "먹었어요", "먹을까요",
                "시간", "약속", "일정", "회의", "날씨", "날씨가", "뭐해요", "어디예요",
                "바빠요", "괜찮아요", "가능해요", "연락할게요", "보낼게요", "확인할게요",
                "도착해요", "출발해요", "끝나요", "시작해요", "쉬어요", "일해요",
            ],
            140_000,
        ),
        // Subjects/pronouns + common predicates
        (
            &[
                "저는", "제가", "나는", "내가", "우리는", "우리가", "너는", "네가", "혹시",
                "아마", "물론", "당연히", "그냥", "그럼", "그러면", "그래서", "그런데", "하지만",
                "그래도", "그리고",
            ],
            &[
                "지금", "오늘", "내일", "여기", "거기", "어디", "언제", "왜", "어떻게", "뭐",
                "할게요", "할까요", "했어요", "해요", "갈게요", "갈까요", "갔어요", "가요",
                "올게요", "왔어요", "있어요", "없어요", "알아요", "알겠어요", "몰라요",
                "좋아요", "괜찮아요", "맞아요", "아니에요", "그래요", "될까요", "가능해요",
                "필요해요", "보낼게요", "확인할게요", "연락할게요", "도와주세요", "알려주세요",
                "부탁드립니다", "감사합니다", "죄송합니다",
            ],
            130_000,
        ),
        // Common nouns + light-verb / polite follow-ups
        (
            &[
                "확인", "연락", "전화", "문자", "메시지", "카톡", "이메일", "사진", "영상",
                "자료", "파일", "일정", "약속", "회의", "예약", "주문", "배달", "결제", "송금",
                "준비", "시작", "완료", "취소", "변경", "수정", "삭제", "저장", "공유", "전달",
                "답장", "회신", "문의", "요청", "지원", "도움", "설명", "안내", "공지",
            ],
            &[
                "해주세요", "부탁드립니다", "부탁해요", "했습니다", "했어요", "할게요",
                "할까요", "감사합니다", "드립니다", "드려요", "주세요", "가능할까요",
                "가능해요", "필요해요", "완료했습니다", "됐어요", "되었습니다",
            ],
            160_000,
        ),
        // Food/drink nouns + eating/ordering predicates
        (
            &[
                "밥", "점심", "저녁", "아침", "커피", "아메리카노", "라떼", "물", "차", "빵",
                "김치", "김밥", "라면", "떡볶이", "삼겹살", "불고기", "비빔밥", "치킨", "피자",
                "과일", "음식", "맥주", "소주", "디저트",
            ],
            &[
                "먹어요", "먹었어요", "먹을까요", "먹자", "먹고", "마셔요", "마실까요",
                "마실래요", "맛있어요", "주문했어요", "시킬까요", "살까요", "주세요",
            ],
            135_000,
        ),
        // Places + movement/location predicates
        (
            &[
                "집에", "회사에", "사무실에", "학교에", "카페에", "식당에", "병원에", "은행에",
                "마트에", "공항에", "호텔에", "여기에", "거기에", "서울에", "부산에", "한국에",
                "베트남에",
            ],
            &[
                "가요", "갔어요", "갈게요", "갈까요", "와요", "왔어요", "있어요", "없어요",
                "도착했어요", "도착해요", "출발했어요", "들어가요", "나가요",
            ],
            125_000,
        ),
    ];

    for &(firsts, seconds, base_weight) in collocation_groups {
        for &w1 in firsts {
            let f1 = ko_map.get(w1).copied().unwrap_or(base_weight);
            for &w2 in seconds {
                if w1 == w2 {
                    continue;
                }
                let f2 = ko_map.get(w2).copied().unwrap_or(base_weight);
                let weight = ((base_weight as f64) * 0.65
                    + ((f1 as f64).min(f2 as f64)) * 0.35)
                    .round() as u64;
                let clamped = weight.clamp(10_000, 450_000);
                ranked
                    .entry(format!("{w1}\t{w2}"))
                    .and_modify(|v| {
                        if clamped > *v {
                            *v = clamped;
                        }
                    })
                    .or_insert(clamped);
            }
        }
    }

    Ok(cap_ngram_map(ranked, &curated, max_entries))
}

/// Validates a Korean soyspacing cohesion key: either a pure 2..=3 char Hangul in-word
/// substring (`먹고`, `싶어`) or a space-separated Hangul boundary (`다음 주`, `고 싶`).
fn is_valid_ko_spacing_key(key: &str) -> bool {
    if let Some((left, right)) = key.split_once(' ') {
        !right.contains(' ')
            && !left.is_empty()
            && !right.is_empty()
            && left.chars().count() <= 3
            && right.chars().count() <= 3
            && is_valid_ko_word(left)
            && is_valid_ko_word(right)
    } else {
        let len = key.chars().count();
        (2..=4).contains(&len) && is_valid_ko_word(key)
    }
}

/// Builds `ko_spacing.fst` storing soyspacing cohesion counts (in-word substrings vs
/// space-separated boundary windows).
fn build_ko_spacing(
    ko_spacing_path: &Path,
    max_entries: usize,
) -> Result<BTreeMap<String, u64>, Box<dyn std::error::Error>> {
    let mut ranked: HashMap<String, u64> = HashMap::with_capacity(max_entries.min(60_000));

    if ko_spacing_path.exists() {
        let file = File::open(ko_spacing_path)?;
        let reader = BufReader::new(file);
        for line in reader.lines() {
            let line = line?;
            let trimmed = line.trim();
            if trimmed.is_empty() || trimmed.starts_with('#') {
                continue;
            }
            let mut parts = trimmed.split('\t');
            let Some(key_raw) = parts.next() else {
                continue;
            };
            let key = key_raw.trim();
            if !is_valid_ko_spacing_key(key) {
                continue;
            }
            let cnt = parts
                .next()
                .and_then(|s| s.trim().parse::<u64>().ok())
                .unwrap_or(1)
                .clamp(1, 10_000_000);
            ranked
                .entry(key.to_string())
                .and_modify(|v| {
                    if cnt > *v {
                        *v = cnt;
                    }
                })
                .or_insert(cnt);
        }
    }

    let mut curated = BTreeMap::new();
    for &(key, count) in CURATED_KO_SPACING {
        insert_max(&mut curated, key.to_string(), count);
    }

    Ok(cap_ngram_map(ranked, &curated, max_entries))
}

/// Builds `ko_hanja.fst` mapping `'<hangul>\t<hanja>'` -> priority weight.
/// Reserves a dedicated budget (>= 2,000 entries) for single-syllable Hanja so single
/// syllables are never evicted by multi-syllable words.
fn build_ko_hanja(
    ko_hanja_path: &Path,
    max_entries: usize,
) -> Result<BTreeMap<String, u64>, Box<dyn std::error::Error>> {
    let mut single_ranked: HashMap<String, u64> = HashMap::with_capacity(3_000);
    let mut multi_ranked: HashMap<String, u64> = HashMap::with_capacity(max_entries.min(16_000));

    if ko_hanja_path.exists() {
        let file = File::open(ko_hanja_path)?;
        let reader = BufReader::new(file);
        for line in reader.lines() {
            let line = line?;
            let trimmed = line.trim();
            if trimmed.is_empty() || trimmed.starts_with('#') {
                continue;
            }
            let mut parts = trimmed.split('\t');
            let Some(hangul_raw) = parts.next() else {
                continue;
            };
            let Some(hanja_raw) = parts.next() else {
                continue;
            };
            let hangul = hangul_raw.trim();
            let hanja = hanja_raw.trim();
            if !is_valid_ko_word(hangul) || !is_valid_hanja(hanja) {
                continue;
            }
            let weight = parts
                .next()
                .and_then(|s| s.trim().parse::<u64>().ok())
                .unwrap_or(10_000)
                .clamp(1, 1_000_000);
            let target = if hangul.chars().count() == 1 {
                &mut single_ranked
            } else {
                &mut multi_ranked
            };
            target
                .entry(format!("{hangul}\t{hanja}"))
                .and_modify(|v| {
                    if weight > *v {
                        *v = weight;
                    }
                })
                .or_insert(weight);
        }
    }

    let mut curated = BTreeMap::new();
    for &(hangul, hanja, weight) in CURATED_KO_HANJA {
        insert_max(&mut curated, format!("{hangul}\t{hanja}"), weight);
    }

    let single_budget = (max_entries * 30 / 100).max(2_000).min(max_entries);
    let mut map = cap_ngram_map(single_ranked, &BTreeMap::new(), single_budget);
    let multi_budget = max_entries.saturating_sub(map.len());
    let multi_map = cap_ngram_map(multi_ranked, &curated, multi_budget);
    for (k, v) in multi_map {
        insert_max(&mut map, k, v);
    }

    Ok(map)
}

fn write_and_verify_fst(
    path: &Path,
    entries: &BTreeMap<String, u64>,
) -> Result<u64, Box<dyn std::error::Error>> {
    let file = File::create(path)?;
    let writer = BufWriter::new(file);
    let mut builder = MapBuilder::new(writer)?;
    for (word, &freq) in entries {
        builder.insert(word.as_bytes(), freq)?;
    }
    builder.finish()?;

    let bytes = fs::read(path)?;
    let map = Map::new(bytes.as_slice())?;
    if map.len() != entries.len() {
        return Err(format!(
            "FST verification failed for {}: expected {} entries, got {}",
            path.display(),
            entries.len(),
            map.len()
        )
        .into());
    }
    Ok(bytes.len() as u64)
}

// ============================================================================
// Curated Core Lexicons & Conversational N-grams
// ============================================================================

const CURATED_VI_SYLLABLES: &[(&str, u64)] = &[
    ("không", 990_000), ("của", 980_000), ("và", 975_000), ("là", 970_000),
    ("có", 965_000), ("được", 960_000), ("cho", 955_000), ("một", 950_000),
    ("trong", 945_000), ("người", 940_000), ("tôi", 935_000), ("bạn", 930_000),
    ("anh", 925_000), ("em", 920_000), ("chị", 915_000), ("mình", 910_000),
    ("đã", 905_000), ("đang", 900_000), ("sẽ", 895_000), ("với", 890_000),
    ("nhưng", 885_000), ("này", 880_000), ("đó", 875_000), ("đây", 870_000),
    ("rồi", 865_000), ("làm", 860_000), ("đi", 855_000), ("về", 850_000),
    ("đến", 845_000), ("ra", 840_000), ("vào", 835_000), ("lên", 830_000),
    ("xuống", 825_000), ("lại", 820_000), ("nói", 815_000), ("biết", 810_000),
    ("muốn", 805_000), ("cần", 800_000), ("phải", 795_000), ("nên", 790_000),
    ("thì", 785_000), ("mà", 780_000), ("nếu", 775_000), ("vì", 770_000),
    ("tại", 765_000), ("từ", 760_000), ("như", 755_000), ("rất", 750_000),
    ("quá", 745_000), ("nhiều", 740_000), ("ít", 735_000), ("hơn", 730_000),
    ("nhất", 725_000), ("cũng", 720_000), ("vẫn", 715_000), ("chỉ", 710_000),
    ("chưa", 705_000), ("đều", 700_000), ("còn", 695_000), ("mới", 690_000),
    ("cũ", 685_000), ("tốt", 680_000), ("xấu", 675_000), ("đẹp", 670_000),
    ("lớn", 665_000), ("nhỏ", 660_000), ("cao", 655_000), ("thấp", 650_000),
    ("nhanh", 645_000), ("chậm", 640_000), ("dễ", 635_000), ("khó", 630_000),
    ("đúng", 625_000), ("sai", 620_000), ("thật", 615_000), ("hay", 610_000),
    ("vui", 605_000), ("buồn", 600_000), ("mệt", 595_000), ("khoẻ", 590_000),
    ("khỏe", 588_000), ("ăn", 585_000), ("uống", 580_000), ("ngủ", 575_000),
    ("xem", 570_000), ("nghe", 565_000), ("đọc", 560_000), ("viết", 555_000),
    ("học", 550_000), ("chơi", 545_000), ("mua", 540_000), ("bán", 535_000),
    ("gửi", 530_000), ("nhận", 525_000), ("gọi", 520_000), ("nhắn", 515_000),
    ("gặp", 510_000), ("chờ", 505_000), ("đợi", 500_000), ("giúp", 495_000),
    ("hỏi", 490_000), ("trả", 485_000), ("lời", 480_000), ("nghĩ", 475_000),
    ("nhớ", 470_000), ("quên", 465_000), ("yêu", 460_000), ("thích", 455_000),
    ("ghét", 450_000), ("sợ", 445_000), ("lo", 440_000), ("chạy", 435_000),
    ("đứng", 430_000), ("ngồi", 425_000), ("nằm", 420_000), ("mở", 415_000),
    ("đóng", 410_000), ("bật", 405_000), ("tắt", 400_000), ("dùng", 395_000),
    ("lấy", 390_000), ("đặt", 385_000), ("để", 380_000), ("giữ", 375_000),
    ("mang", 370_000), ("đưa", 365_000), ("tìm", 360_000), ("thấy", 355_000),
    ("hiểu", 350_000), ("chọn", 345_000), ("thử", 340_000), ("xong", 335_000),
    ("bắt", 330_000), ("đầu", 325_000), ("cuối", 320_000), ("giữa", 315_000),
    ("trước", 310_000), ("sau", 305_000), ("trên", 300_000), ("dưới", 295_000),
    ("ngoài", 290_000), ("cạnh", 285_000), ("gần", 280_000), ("xa", 275_000),
    ("nhà", 540_000), ("nước", 535_000), ("tiền", 530_000), ("việc", 525_000),
    ("ngày", 520_000), ("đêm", 515_000), ("giờ", 510_000), ("phút", 505_000),
    ("giây", 500_000), ("tuần", 495_000), ("tháng", 490_000), ("năm", 485_000),
    ("hôm", 480_000), ("mai", 475_000), ("qua", 470_000), ("nay", 465_000),
    ("sáng", 460_000), ("trưa", 455_000), ("chiều", 450_000), ("tối", 445_000),
    ("tiếng", 440_000), ("việt", 435_000), ("nam", 430_000), ("bắc", 425_000),
    ("trung", 420_000), ("đông", 415_000), ("tây", 410_000), ("thành", 405_000),
    ("phố", 400_000), ("đường", 395_000), ("xe", 390_000), ("máy", 385_000),
    ("điện", 380_000), ("thoại", 375_000), ("mạng", 370_000), ("phim", 365_000),
    ("nhạc", 360_000), ("ảnh", 355_000), ("sách", 350_000), ("báo", 345_000),
    ("tin", 340_000), ("thư", 335_000), ("tên", 330_000), ("tuổi", 325_000),
    ("mẹ", 320_000), ("bố", 315_000), ("ba", 310_000), ("con", 305_000),
    ("ông", 300_000), ("bà", 295_000), ("vợ", 290_000), ("chồng", 285_000),
    ("thầy", 280_000), ("cô", 275_000), ("chú", 270_000), ("bác", 265_000),
    ("cơm", 260_000), ("phở", 255_000), ("bún", 250_000), ("bánh", 245_000),
    ("trà", 240_000), ("sữa", 235_000), ("thịt", 230_000), ("cá", 225_000),
    ("rau", 220_000), ("quả", 215_000), ("hoa", 210_000), ("cây", 205_000),
    ("trời", 200_000), ("mưa", 195_000), ("nắng", 190_000), ("gió", 185_000),
    ("lạnh", 180_000), ("nóng", 175_000), ("mát", 170_000), ("ấm", 165_000),
    ("hai", 400_000), ("bốn", 390_000), ("sáu", 380_000), ("bảy", 370_000),
    ("tám", 360_000), ("chín", 350_000), ("mười", 340_000), ("trăm", 330_000),
    ("nghìn", 320_000), ("triệu", 310_000), ("tỷ", 300_000), ("trường", 410_000),
    ("trưởng", 395_000), ("thường", 400_000), ("thưởng", 350_000),
    // Modern iOS + Classic tone pairs
    ("hoà", 280_000), ("hòa", 275_000), ("thuỷ", 270_000), ("thủy", 265_000),
    ("toà", 260_000), ("tòa", 255_000), ("hoá", 250_000), ("hóa", 245_000),
    ("quý", 240_000), ("quí", 235_000), ("loà", 230_000), ("lòa", 225_000),
    ("xoá", 220_000), ("xóa", 215_000), ("toán", 210_000), ("thuế", 205_000),
    ("chuyển", 200_000), ("chuyện", 198_000), ("nguyễn", 350_000), ("trần", 340_000),
    ("lê", 330_000), ("phạm", 320_000), ("hoàng", 310_000), ("huỳnh", 300_000),
    ("phan", 290_000), ("vũ", 280_000), ("đặng", 270_000), ("bùi", 260_000),
    ("đỗ", 250_000), ("hồ", 240_000), ("ngô", 230_000), ("dương", 220_000),
    ("lý", 210_000), ("ương", 180_000), ("ư", 160_000), ("ừ", 250_000),
    ("ủa", 240_000), ("ơi", 350_000), ("nhé", 340_000), ("nha", 335_000),
    ("ạ", 420_000), ("vâng", 380_000), ("dạ", 390_000), ("vậy", 370_000),
    ("thế", 365_000), ("sao", 360_000), ("đâu", 355_000), ("nào", 350_000),
    ("ai", 345_000), ("gì", 340_000), ("bao", 335_000), ("nhiêu", 330_000),
    ("mấy", 325_000), ("luôn", 320_000), ("ngay", 315_000), ("liền", 310_000),
    ("thêm", 305_000), ("bớt", 300_000), ("nữa", 295_000), ("khác", 290_000),
    ("giống", 285_000), ("riêng", 280_000), ("chung", 275_000), ("cùng", 270_000),
    ("nhau", 265_000), ("tự", 260_000), ("chính", 255_000), ("phụ", 250_000),
    ("cấp", 245_000), ("phần", 240_000), ("loại", 235_000), ("mức", 230_000),
    ("giá", 225_000), ("số", 220_000), ("lượng", 215_000), ("chất", 210_000),
    ("hàng", 205_000), ("quán", 200_000), ("phòng", 195_000), ("bàn", 190_000),
    ("ghế", 185_000), ("cửa", 180_000), ("sổ", 175_000), ("giường", 170_000),
    ("áo", 165_000), ("quần", 160_000), ("giày", 155_000), ("dép", 150_000),
    ("mũ", 145_000), ("túi", 140_000), ("ví", 135_000), ("kính", 130_000),
    ("tay", 190_000), ("chân", 185_000), ("mắt", 180_000), ("tai", 175_000),
    ("mũi", 170_000), ("miệng", 165_000), ("mặt", 160_000), ("tóc", 155_000),
    ("tim", 150_000), ("bụng", 145_000), ("lưng", 140_000), ("vai", 135_000),
    ("đỏ", 150_000), ("xanh", 148_000), ("vàng", 146_000), ("trắng", 144_000),
    ("đen", 142_000), ("hồng", 140_000), ("tím", 138_000), ("nâu", 136_000),
    ("xám", 134_000), ("cam", 132_000), ("tiện", 180_000), ("lợi", 175_000),
    ("rảnh", 170_000), ("bận", 168_000), ("kịp", 165_000), ("trễ", 162_000),
    ("muộn", 160_000), ("sớm", 158_000), ("lâu", 155_000), ("mau", 152_000),
    ("chắc", 150_000), ("chắn", 148_000), ("rõ", 146_000), ("ràng", 144_000),
    ("đủ", 142_000), ("thiếu", 140_000), ("thừa", 138_000), ("hết", 180_000),
    ("đầy", 136_000), ("trống", 134_000), ("sạch", 132_000), ("bẩn", 130_000),
    ("ngon", 190_000), ("dở", 128_000), ("ngọt", 126_000), ("mặn", 124_000),
    ("chua", 122_000), ("cay", 120_000), ("đắng", 118_000), ("nhạt", 116_000),
    ("gõ", 215_000), ("chữ", 210_000), ("dấu", 205_000),
];

const CURATED_VI_COMPOUNDS: &[(&str, u64)] = &[
    ("việt nam", 650_000), ("tiếng việt", 640_000), ("cảm ơn", 630_000),
    ("xin chào", 620_000), ("xin lỗi", 610_000), ("không sao", 600_000),
    ("hôm nay", 590_000), ("ngày mai", 580_000), ("hôm qua", 570_000),
    ("tuần này", 560_000), ("tháng này", 550_000), ("năm nay", 540_000),
    ("buổi sáng", 530_000), ("buổi trưa", 520_000), ("buổi chiều", 510_000),
    ("buổi tối", 500_000), ("công việc", 495_000), ("gia đình", 490_000),
    ("điện thoại", 485_000), ("máy tính", 480_000), ("bình thường", 475_000),
    ("tuyệt vời", 470_000), ("chúc mừng", 465_000), ("sinh nhật", 460_000),
    ("tạm biệt", 455_000), ("hẹn gặp lại", 450_000), ("không có gì", 445_000),
    ("được rồi", 440_000), ("tất nhiên", 435_000), ("chắc chắn", 430_000),
    ("quan trọng", 425_000), ("cần thiết", 420_000), ("đặc biệt", 415_000),
    ("hạnh phúc", 410_000), ("sức khoẻ", 405_000), ("sức khỏe", 404_000),
    ("thành công", 400_000), ("may mắn", 395_000), ("cố gắng", 390_000),
    ("chuẩn bị", 385_000), ("bắt đầu", 380_000), ("kết thúc", 375_000),
    ("tiếp tục", 370_000), ("hoàn thành", 365_000), ("kiểm tra", 360_000),
    ("xác nhận", 355_000), ("thông báo", 350_000), ("tin nhắn", 345_000),
    ("cuộc gọi", 340_000), ("cuộc họp", 335_000), ("lịch trình", 330_000),
    ("kế hoạch", 325_000), ("dự án", 320_000), ("báo cáo", 315_000),
    ("tài liệu", 310_000), ("hợp đồng", 305_000), ("khách hàng", 300_000),
    ("đối tác", 295_000), ("nhân viên", 290_000), ("công ty", 285_000),
    ("văn phòng", 280_000), ("trường học", 275_000), ("đại học", 270_000),
    ("bệnh viện", 265_000), ("ngân hàng", 260_000), ("nhà hàng", 255_000),
    ("khách sạn", 250_000), ("siêu thị", 245_000), ("sân bay", 240_000),
    ("bến xe", 235_000), ("xe máy", 230_000), ("ô tô", 225_000),
    ("cà phê", 220_000), ("trà sữa", 215_000), ("bánh mì", 210_000),
    ("phở bò", 205_000), ("bún chả", 200_000), ("cơm tấm", 195_000),
    ("thời tiết", 190_000), ("thời gian", 185_000), ("không gian", 180_000),
    ("cuộc sống", 175_000), ("xã hội", 170_000), ("kinh tế", 165_000),
    ("giáo dục", 160_000), ("công nghệ", 155_000), ("phần mềm", 150_000),
    ("phần cứng", 145_000), ("hệ thống", 140_000), ("dữ liệu", 135_000),
    ("màn hình", 130_000), ("kết nối", 125_000), ("cập nhật", 120_000),
    ("hà nội", 350_000), ("sài gòn", 345_000), ("hồ chí minh", 340_000),
    ("đà nẵng", 335_000), ("hải phòng", 330_000), ("cần thơ", 325_000),
    ("nha trang", 320_000), ("đà lạt", 315_000), ("phú quốc", 310_000),
    ("vũng tàu", 305_000), ("hội an", 300_000), ("tiếng anh", 290_000),
    ("tiếng hàn", 285_000), ("hàn quốc", 280_000), ("nhật bản", 275_000),
    ("trung quốc", 270_000), ("châu á", 265_000), ("thứ hai", 260_000),
    ("thứ ba", 255_000), ("thứ tư", 250_000), ("thứ năm", 245_000),
    ("thứ sáu", 240_000), ("thứ bảy", 235_000), ("chủ nhật", 230_000),
    ("cuối tuần", 225_000), ("đầu tuần", 220_000), ("trả lời", 215_000),
    ("nhắn tin", 210_000), ("gọi điện", 205_000), ("chụp ảnh", 200_000),
    ("xem phim", 195_000), ("nghe nhạc", 190_000), ("đọc sách", 185_000),
    ("đi làm", 180_000), ("đi học", 175_000), ("đi chơi", 170_000),
    ("về nhà", 165_000), ("ăn cơm", 160_000), ("uống nước", 155_000),
    ("nghỉ ngơi", 150_000), ("tập thể dục", 145_000), ("mọi người", 360_000),
    ("chúng ta", 355_000), ("chúng tôi", 350_000), ("các bạn", 345_000),
    ("tất cả", 340_000), ("mỗi ngày", 335_000), ("bây giờ", 330_000),
    ("lúc nào", 325_000), ("khi nào", 320_000), ("tại sao", 315_000),
    ("vì sao", 310_000), ("như thế nào", 305_000), ("bao nhiêu", 300_000),
    ("bao lâu", 295_000), ("ở đâu", 290_000), ("có thể", 285_000),
    ("không thể", 280_000), ("phải không", 275_000), ("đúng không", 270_000),
    ("được không", 265_000), ("thật không", 260_000), ("dĩ nhiên", 255_000),
    ("tất yếu", 250_000), ("ngẫu nhiên", 245_000), ("hoà bình", 240_000),
    ("hòa bình", 238_000), ("thuỷ điện", 235_000), ("thủy điện", 233_000),
    ("toà nhà", 230_000), ("tòa nhà", 228_000), ("hoá đơn", 225_000),
    ("hóa đơn", 223_000), ("bàn phím", 220_000), ("từ điển", 200_000),
    ("cài đặt", 250_000), ("ứng dụng", 245_000), ("mật khẩu", 240_000),
    ("tài khoản", 235_000), ("bảo mật", 230_000),
];

const CURATED_VI_NGRAMS: &[(&str, u64)] = &[
    // Everyday conversational bigrams
    ("tôi\tkhông", 920_000), ("tôi\tđang", 900_000), ("tôi\tsẽ", 890_000),
    ("tôi\tmuốn", 880_000), ("tôi\tcần", 870_000), ("tôi\tnghĩ", 860_000),
    ("tôi\tbiết", 850_000), ("tôi\tthích", 840_000), ("tôi\tyêu", 830_000),
    ("tôi\tđã", 825_000), ("mình\tkhông", 895_000), ("mình\tđang", 885_000),
    ("mình\tsẽ", 875_000), ("mình\tmuốn", 865_000), ("mình\tcần", 855_000),
    ("anh\tơi", 910_000), ("em\tơi", 905_000), ("chị\tơi", 895_000),
    ("bạn\tơi", 890_000), ("anh\tđang", 860_000), ("em\tđang", 855_000),
    ("bạn\tđang", 850_000), ("bạn\tcó", 845_000), ("bạn\tkhoẻ", 835_000),
    ("bạn\tkhỏe", 834_000), ("không\tbiết", 915_000), ("không\tphải", 910_000),
    ("không\tđược", 905_000), ("không\tcó", 900_000), ("không\tsao", 895_000),
    ("không\tthể", 890_000), ("không\tcần", 880_000), ("không\tmuốn", 875_000),
    ("không\tgì", 865_000), ("đang\tlàm", 885_000), ("đang\tđi", 870_000),
    ("đang\tở", 865_000), ("đang\tăn", 850_000), ("đang\tngủ", 840_000),
    ("đang\txem", 835_000), ("làm\tgì", 890_000), ("làm\tviệc", 885_000),
    ("làm\tơn", 850_000), ("làm\tsao", 845_000), ("đi\tđâu", 870_000),
    ("đi\tăn", 860_000), ("đi\tngủ", 850_000), ("ăn\tgì", 865_000),
    ("ăn\tsáng", 855_000), ("ăn\ttrưa", 850_000), ("ăn\ttối", 845_000),
    ("ngủ\tngon", 875_000), ("chúc\tngủ", 860_000), ("chào\tbuổi", 855_000),
    ("rất\tvui", 850_000), ("rất\ttốt", 845_000), ("rất\tnhiều", 840_000),
    ("rất\tđẹp", 835_000), ("rất\tngon", 830_000), ("quá\ttrời", 825_000),
    ("nhiều\tlắm", 820_000), ("đẹp\tquá", 815_000), ("ngon\tquá", 810_000),
    ("vui\tquá", 805_000), ("mệt\tquá", 800_000), ("nhanh\tlên", 795_000),
    ("chờ\tmột", 790_000), ("đợi\tmột", 785_000), ("một\tchút", 880_000),
    ("một\txíu", 870_000), ("một\tlát", 860_000), ("một\tngày", 850_000),
    ("về\tđến", 810_000), ("đến\tnơi", 805_000), ("khi\tnào", 840_000),
    ("bao\tgiờ", 835_000), ("thế\tnào", 830_000), ("sao\tvậy", 825_000),
    ("sao\trồi", 820_000), ("được\tchưa", 815_000), ("xong\tchưa", 810_000),
    ("xong\trồi", 805_000), ("biết\trồi", 800_000), ("hiểu\trồi", 795_000),
    ("ok\tnhé", 760_000), ("vâng\tạ", 850_000), ("dạ\tvâng", 845_000),
    ("dạ\tđược", 840_000), ("dạ\tkhông", 835_000), ("cảm\tơn", 950_000),
    ("xin\tchào", 940_000), ("xin\tlỗi", 935_000),
    // Everyday conversational trigrams
    ("cảm ơn\tbạn", 920_000), ("cảm ơn\tanh", 910_000), ("cảm ơn\tem", 905_000),
    ("cảm ơn\tchị", 900_000), ("cảm ơn\tnhiều", 895_000), ("cảm ơn\tmọi", 880_000),
    ("xin lỗi\tbạn", 890_000), ("xin lỗi\tanh", 885_000), ("xin lỗi\tem", 880_000),
    ("xin chào\tmọi", 875_000), ("xin chào\tcác", 870_000), ("chào buổi\tsáng", 885_000),
    ("chúc ngủ\tngon", 880_000), ("chúc mừng\tsinh", 875_000), ("chúc mừng\tnăm", 870_000),
    ("sinh nhật\tvui", 865_000), ("năm mới\tvui", 860_000), ("không có\tgì", 910_000),
    ("không sao\tđâu", 895_000), ("không biết\tnữa", 880_000), ("không phải\tđâu", 875_000),
    ("đang làm\tgì", 900_000), ("làm gì\tđấy", 870_000), ("làm gì\tvậy", 865_000),
    ("tôi không\tbiết", 890_000), ("tôi không\tthể", 880_000), ("tôi đang\tđi", 870_000),
    ("tôi đang\tlàm", 865_000), ("mình không\tbiết", 885_000), ("mình đang\tđi", 860_000),
    ("chờ một\tchút", 875_000), ("đợi một\tchút", 870_000), ("đợi một\txíu", 865_000),
    ("hẹn gặp\tlại", 895_000), ("rất vui\tđược", 860_000), ("vui được\tgặp", 855_000),
    ("ăn cơm\tchưa", 885_000), ("ăn sáng\tchưa", 870_000), ("về nhà\tchưa", 865_000),
    ("đến nơi\tchưa", 860_000), ("đến nơi\trồi", 855_000), ("như thế\tnào", 890_000),
    ("có thể\tgiúp", 850_000), ("bạn có\tthể", 860_000), ("bạn có\trảnh", 855_000),
    ("hôm nay\ttrời", 845_000), ("hôm nay\tmình", 840_000), ("ngày mai\tmình", 835_000),
    ("cuối tuần\tvui", 850_000), ("tất cả\tmọi", 840_000), ("một ngày\tvui", 845_000),
    // Modern Vietnamese office, banking, tech & everyday bigrams
    ("phải\tkhông", 940_000), ("chưa\tcó", 930_000), ("chuyển\ttiền", 935_000),
    ("chuyển\tkhoản", 930_000), ("mật\tkhẩu", 940_000), ("tài\tkhoản", 945_000),
    ("khách\thàng", 945_000), ("nhân\tviên", 935_000), ("ngân\thàng", 940_000),
    ("hóa\tđơn", 920_000), ("giao\thàng", 925_000), ("đặt\thàng", 915_000),
    ("báo\tcáo", 925_000), ("kế\thoạch", 920_000), ("dự\tán", 925_000),
    ("triển\tkhai", 915_000), ("kiểm\ttra", 925_000), ("cập\tnhật", 920_000),
    ("phiên\tbản", 915_000), ("sửa\tlỗi", 910_000), ("họp\tnhóm", 900_000),
    ("tiến\tđộ", 905_000), ("bệnh\tviện", 920_000), ("khách\tsạn", 920_000),
    ("sân\tbay", 915_000), ("màn\thình", 925_000), ("chụp\tảnh", 920_000),
    ("nhắn\ttin", 925_000), ("công\tnghệ", 920_000), ("phần\tmềm", 915_000),
    ("ứng\tdụng", 915_000), ("dữ\tliệu", 915_000), ("bảo\tmật", 915_000),
    ("hệ\tthống", 920_000), ("kết\tnối", 910_000), ("thanh\ttoán", 920_000),
    ("xác\tnhận", 915_000), ("hợp\tđồng", 915_000), ("doanh\tnghiệp", 915_000),
    ("thị\ttrường", 915_000), ("sản\tphẩm", 920_000), ("dịch\tvụ", 920_000),
    ("chất\tlượng", 915_000), ("kinh\ttế", 920_000), ("giáo\tdục", 920_000),
    ("học\tsinh", 925_000), ("nhà\tnước", 920_000), ("nhà\thàng", 915_000),
];

const CURATED_KO_WORDS: &[(&str, u64)] = &[
    // Greetings & polite expressions
    ("안녕", 980_000), ("안녕하세요", 970_000), ("안녕히", 820_000),
    ("감사합니다", 960_000), ("감사해요", 910_000), ("고마워요", 900_000),
    ("고맙습니다", 890_000), ("고마워", 880_000), ("죄송합니다", 870_000),
    ("죄송해요", 860_000), ("미안해요", 850_000), ("미안해", 840_000),
    ("괜찮아요", 830_000), ("괜찮아", 820_000), ("반갑습니다", 810_000),
    ("반가워요", 800_000), ("수고하세요", 790_000), ("수고하셨습니다", 785_000),
    ("축하합니다", 780_000), ("축하해요", 775_000), ("사랑해요", 770_000),
    ("사랑해", 765_000), ("좋아해요", 760_000), ("보고싶어요", 755_000),
    ("먹고싶어", 752_000), ("자고싶어", 751_000), ("보고싶어", 754_000),
    ("가고싶어", 750_000), ("하고싶어", 749_000), ("먹고싶어요", 748_000),
    ("자고싶어요", 747_000), ("가고싶어요", 746_000), ("하고싶어요", 745_000),
    ("화이팅", 750_000), ("파이팅", 745_000), ("잘자요", 740_000),
    ("잘자", 735_000), ("다녀오세요", 730_000), ("다녀왔습니다", 725_000),
    // High-frequency pronouns, particles, adverbs & connectors
    ("나", 950_000), ("나는", 940_000), ("내가", 935_000), ("저", 930_000),
    ("저는", 925_000), ("제가", 920_000), ("너", 915_000), ("너는", 910_000),
    ("네가", 905_000), ("우리", 900_000), ("우리는", 895_000), ("우리가", 890_000),
    ("그", 885_000), ("그냥", 880_000), ("그리고", 875_000), ("그래서", 870_000),
    ("그런데", 865_000), ("하지만", 860_000), ("그래도", 855_000), ("그러면", 850_000),
    ("그럼", 845_000), ("정말", 840_000), ("진짜", 835_000), ("너무", 830_000),
    ("아주", 825_000), ("많이", 820_000), ("조금", 815_000), ("좀", 810_000),
    ("매우", 805_000), ("완전", 800_000), ("제일", 795_000), ("가장", 790_000),
    ("항상", 785_000), ("자주", 780_000), ("가끔", 775_000), ("아직", 770_000),
    ("이미", 765_000), ("벌써", 760_000), ("다시", 755_000), ("계속", 750_000),
    ("함께", 745_000), ("같이", 740_000), ("혼자", 735_000), ("먼저", 730_000),
    ("빨리", 725_000), ("천천히", 720_000), ("바로", 715_000), ("곧", 710_000),
    ("혹시", 705_000), ("아마", 700_000), ("물론", 695_000), ("당연히", 690_000),
    ("여기", 685_000), ("거기", 680_000), ("저기", 675_000), ("어디", 670_000),
    ("언제", 665_000), ("누구", 660_000), ("무엇", 655_000), ("뭐", 650_000),
    ("왜", 645_000), ("어떻게", 640_000), ("얼마", 635_000), ("얼마나", 630_000),
    ("네", 955_000), ("예", 945_000), ("아니요", 860_000), ("아니", 855_000),
    ("응", 850_000), ("어", 845_000), ("잘", 840_000), ("못", 835_000),
    ("안", 830_000), ("더", 825_000), ("다", 820_000), ("모두", 815_000),
    // Common verbs, adjectives & conjugated eojeols
    ("있어요", 890_000), ("없어요", 885_000), ("있어", 880_000), ("없어", 875_000),
    ("해요", 870_000), ("했어요", 865_000), ("할게요", 860_000), ("할까요", 855_000),
    ("하고", 850_000), ("하면", 845_000), ("하세요", 840_000), ("해주세요", 835_000),
    ("가요", 830_000), ("갔어요", 825_000), ("갈게요", 820_000), ("갈까요", 815_000),
    ("가자", 810_000), ("와요", 805_000), ("왔어요", 800_000), ("올게요", 795_000),
    ("먹어요", 790_000), ("먹었어요", 785_000), ("먹을까요", 780_000), ("먹자", 775_000),
    ("마셔요", 770_000), ("봐요", 765_000), ("봤어요", 760_000), ("볼게요", 755_000),
    ("알아요", 750_000), ("알겠어요", 745_000), ("알겠습니다", 740_000), ("몰라요", 735_000),
    ("좋아요", 730_000), ("좋아", 725_000), ("싫어요", 720_000), ("맞아요", 715_000),
    ("아니에요", 710_000), ("그래요", 705_000), ("그렇군요", 700_000), ("그렇죠", 695_000),
    ("돼요", 690_000), ("됐어요", 685_000), ("될까요", 680_000), ("가능해요", 675_000),
    ("필요해요", 670_000), ("중요해요", 665_000), ("기다려요", 660_000), ("기다릴게요", 655_000),
    ("도착했어요", 650_000), ("출발했어요", 645_000), ("끝났어요", 640_000), ("시작해요", 635_000),
    ("보냈어요", 630_000), ("보낼게요", 625_000), ("받았어요", 620_000), ("확인했어요", 615_000),
    ("확인할게요", 610_000), ("연락할게요", 605_000), ("전화할게요", 600_000), ("만나요", 595_000),
    ("만날까요", 590_000), ("쉬세요", 585_000), ("조심하세요", 580_000), ("부탁해요", 575_000),
    ("부탁드립니다", 570_000), ("도와주세요", 565_000), ("알려주세요", 560_000),
    ("재미있어요", 555_000), ("맛있어요", 550_000), ("예뻐요", 545_000), ("멋져요", 540_000),
    ("힘들어요", 535_000), ("피곤해요", 530_000), ("바빠요", 525_000), ("심심해요", 520_000),
    ("행복해요", 515_000), ("기뻐요", 510_000), ("슬퍼요", 505_000), ("궁금해요", 500_000),
    // Time, dates, daily life & tech nouns
    ("오늘", 850_000), ("내일", 840_000), ("어제", 830_000), ("모레", 760_000),
    ("지금", 845_000), ("나중에", 780_000), ("아까", 770_000), ("방금", 765_000),
    ("아침", 760_000), ("점심", 755_000), ("저녁", 750_000), ("밤", 745_000),
    ("새벽", 740_000), ("주말", 735_000), ("평일", 730_000), ("휴일", 725_000),
    ("월요일", 720_000), ("화요일", 715_000), ("수요일", 710_000), ("목요일", 705_000),
    ("금요일", 700_000), ("토요일", 695_000), ("일요일", 690_000),
    ("시간", 780_000), ("분", 720_000), ("초", 710_000), ("날짜", 700_000),
    ("약속", 695_000), ("일정", 690_000), ("회의", 685_000), ("업무", 680_000),
    ("회사", 675_000), ("사무실", 670_000), ("학교", 665_000), ("집", 720_000),
    ("방", 660_000), ("카페", 655_000), ("식당", 650_000), ("병원", 645_000),
    ("약국", 640_000), ("은행", 635_000), ("마트", 630_000), ("편의점", 625_000),
    ("공항", 620_000), ("호텔", 615_000), ("지하철", 610_000), ("버스", 605_000),
    ("택시", 600_000), ("기차", 595_000), ("비행기", 590_000), ("자동차", 585_000),
    ("한국", 760_000), ("한국어", 755_000), ("한글", 750_000), ("서울", 745_000),
    ("부산", 740_000), ("인천", 735_000), ("대구", 730_000), ("대전", 725_000),
    ("광주", 720_000), ("제주", 715_000), ("베트남", 710_000), ("영어", 705_000),
    ("사람", 700_000), ("친구", 695_000), ("가족", 690_000), ("부모님", 685_000),
    ("엄마", 680_000), ("아빠", 675_000), ("언니", 670_000), ("오빠", 665_000),
    ("누나", 660_000), ("형", 655_000), ("동생", 650_000), ("선생님", 645_000),
    ("학생", 640_000), ("동료", 635_000), ("사장님", 630_000), ("고객", 625_000),
    ("전화", 690_000), ("전화번호", 685_000), ("문자", 680_000), ("메시지", 675_000),
    ("카톡", 670_000), ("이메일", 665_000), ("사진", 660_000), ("영상", 655_000),
    ("음악", 650_000), ("영화", 645_000), ("책", 640_000), ("뉴스", 635_000),
    ("컴퓨터", 630_000), ("노트북", 625_000), ("스마트폰", 620_000), ("핸드폰", 615_000),
    ("휴대폰", 610_000), ("키보드", 605_000), ("화면", 600_000), ("배터리", 595_000),
    ("인터넷", 590_000), ("와이파이", 585_000), ("비밀번호", 580_000), ("계정", 575_000),
    ("설정", 570_000), ("검색", 565_000), ("저장", 560_000), ("삭제", 555_000),
    ("공유", 550_000), ("복사", 545_000), ("붙여넣기", 540_000), ("취소", 535_000),
    ("확인", 530_000), ("완료", 525_000), ("오류", 520_000), ("업데이트", 515_000),
    ("커피", 680_000), ("아메리카노", 675_000), ("라떼", 670_000), ("물", 665_000),
    ("차", 660_000), ("밥", 655_000), ("빵", 650_000), ("김치", 645_000),
    ("김밥", 640_000), ("라면", 635_000), ("떡볶이", 630_000), ("삼겹살", 625_000),
    ("불고기", 620_000), ("비빔밥", 615_000), ("치킨", 610_000), ("피자", 605_000),
    ("과일", 600_000), ("음식", 595_000), ("맛집", 590_000), ("주문", 585_000),
    ("배달", 580_000), ("결제", 575_000), ("가격", 570_000), ("돈", 565_000),
    ("카드", 560_000), ("계좌", 555_000), ("송금", 550_000), ("영수증", 545_000),
    ("날씨", 640_000), ("비", 635_000), ("눈", 630_000), ("바람", 625_000),
    ("하늘", 620_000), ("바다", 615_000), ("산", 610_000), ("여행", 605_000),
    ("생각", 650_000), ("마음", 645_000), ("기분", 640_000), ("건강", 635_000),
    ("문제", 630_000), ("질문", 625_000), ("답변", 620_000), ("이유", 615_000),
    ("방법", 610_000), ("결과", 605_000), ("계획", 600_000), ("목표", 595_000),
    ("준비", 590_000), ("시작", 585_000), ("끝", 580_000), ("이름", 575_000),
    ("주소", 570_000), ("번호", 565_000), ("내용", 560_000), ("정보", 555_000),
    ("선물", 550_000), ("생일", 545_000), ("축하", 540_000),
    ("사랑", 650_000), ("행복", 645_000), ("희망", 535_000), ("꿈", 530_000),
    ("하나", 525_000), ("둘", 520_000), ("셋", 515_000), ("넷", 510_000),
    ("다섯", 505_000), ("여섯", 500_000), ("일곱", 495_000), ("여덟", 490_000),
    ("아홉", 485_000), ("열", 480_000), ("백", 475_000), ("천", 470_000), ("만", 465_000),
    ("닭", 450_000), ("닭고기", 445_000), ("삶", 440_000), ("값", 435_000),
    ("넓어요", 430_000), ("읽어요", 425_000), ("앉아요", 420_000), ("많아요", 460_000),
    ("괜찮습니다", 500_000), ("회의실", 495_000), ("외국어", 490_000), ("사과", 485_000),
    ("의자", 480_000), ("의사", 475_000), ("귀여워요", 470_000), ("추워요", 465_000),
    ("더워요", 460_000), ("어려워요", 455_000), ("쉬워요", 450_000), ("빨라요", 445_000),
];

const CURATED_KO_NGRAMS: &[(&str, u64)] = &[
    // High-frequency everyday Korean conversational bigrams
    ("안녕\t하세요", 960_000), ("다음\t주", 955_000), ("이번\t주", 952_000),
    ("오늘\t저녁", 948_000), ("너무\t좋아요", 946_000),
    ("안녕히\t가세요", 950_000), ("안녕히\t계세요", 945_000), ("안녕히\t주무세요", 930_000),
    ("정말\t감사합니다", 940_000), ("너무\t감사합니다", 935_000), ("정말\t고마워요", 920_000),
    ("너무\t고마워요", 915_000), ("정말\t죄송합니다", 910_000), ("너무\t죄송해요", 905_000),
    ("잘\t지내요", 900_000), ("잘\t지냈어요", 895_000), ("잘\t부탁드립니다", 890_000),
    ("잘\t부탁해요", 885_000), ("잘\t먹겠습니다", 880_000), ("잘\t먹었습니다", 875_000),
    ("잘\t잤어요", 865_000), ("잘\t다녀오세요", 860_000), ("잘\t다녀왔어요", 855_000),
    ("좋은\t하루", 920_000), ("좋은\t아침", 895_000), ("좋은\t꿈", 875_000),
    ("좋은\t생각이에요", 860_000), ("생일\t축하해요", 915_000), ("생일\t축하합니다", 910_000),
    ("새해\t복", 890_000), ("건강\t조심하세요", 870_000), ("감기\t조심하세요", 865_000),
    ("조심히\t가세요", 880_000), ("조심히\t들어가세요", 875_000), ("조심히\t오세요", 870_000),
    ("잠시만\t기다려주세요", 890_000), ("잠깐만\t기다려주세요", 880_000), ("조금만\t기다려주세요", 875_000),
    ("지금\t가고", 895_000), ("가고\t있어요", 890_000), ("오고\t있어요", 870_000),
    ("하고\t있어요", 885_000), ("먹고\t있어요", 865_000), ("보고\t있어요", 860_000),
    ("쉬고\t있어요", 855_000), ("일하고\t있어요", 850_000), ("기다리고\t있어요", 845_000),
    ("어떻게\t지내요", 875_000), ("어떻게\t해요", 870_000), ("어떻게\t돼요", 865_000),
    ("무슨\t일이에요", 870_000), ("무슨\t뜻이에요", 855_000), ("무슨\t말이에요", 850_000),
    ("어디에\t있어요", 865_000), ("언제\t만날까요", 860_000), ("언제\t시간", 855_000),
    ("얼마나\t걸려요", 850_000), ("몇\t시에", 860_000), ("이거\t얼마예요", 845_000),
    ("시간\t괜찮아요", 865_000), ("시간\t있어요", 860_000), ("시간\t되세요", 855_000),
    ("오늘\t날씨가", 875_000), ("오늘\t하루도", 870_000), ("오늘\t수고하셨습니다", 865_000),
    ("내일\t만나요", 880_000), ("내일\t봐요", 875_000), ("다음에\t봐요", 870_000),
    ("나중에\t연락할게요", 865_000), ("곧\t도착해요", 860_000), ("거의\t다", 855_000),
    ("밥\t먹었어요", 890_000), ("점심\t먹었어요", 885_000), ("저녁\t먹었어요", 880_000),
    ("커피\t한잔", 870_000), ("커피\t마실래요", 865_000), ("물\t한잔", 850_000),
    ("확인\t부탁드립니다", 885_000), ("확인\t했습니다", 880_000), ("답장\t감사합니다", 875_000),
    ("연락\t주세요", 870_000), ("전화\t주세요", 865_000), ("도와\t주세요", 860_000),
    ("알려\t주세요", 855_000), ("보내\t주세요", 850_000), ("걱정\t마세요", 865_000),
    ("신경\t쓰지", 855_000), ("괜찮을\t거예요", 860_000), ("할\t수", 900_000),
    ("수\t있어요", 895_000), ("수\t없어요", 890_000), ("것\t같아요", 910_000),
    ("거\t같아요", 905_000), ("수\t있을까요", 875_000), ("도움이\t필요해요", 850_000),
    ("문제가\t있어요", 845_000), ("질문이\t있어요", 840_000), ("부탁이\t있어요", 835_000),
    // Everyday Korean conversational trigrams
    ("좋은 하루\t되세요", 940_000), ("좋은 하루\t보내세요", 930_000),
    ("좋은 아침\t입니다", 910_000), ("좋은 꿈\t꾸세요", 900_000),
    ("새해 복\t많이", 920_000), ("복 많이\t받으세요", 925_000),
    ("지금 가고\t있어요", 915_000), ("지금 하고\t있어요", 900_000),
    ("지금 먹고\t있어요", 885_000), ("지금 쉬고\t있어요", 880_000),
    ("할 수\t있어요", 935_000), ("할 수\t없어요", 925_000), ("할 수\t있을까요", 915_000),
    ("갈 수\t있어요", 905_000), ("갈 수\t없어요", 895_000),
    ("볼 수\t있어요", 890_000), ("알 수\t있어요", 885_000),
    ("오늘 하루도\t화이팅", 895_000), ("오늘 하루도\t수고하셨습니다", 890_000),
    ("오늘 날씨가\t좋네요", 885_000), ("오늘 날씨가\t추워요", 880_000),
    ("오늘 날씨가\t더워요", 875_000), ("거의 다\t왔어요", 890_000),
    ("거의 다\t됐어요", 885_000), ("거의 다\t끝났어요", 880_000),
    ("신경 쓰지\t마세요", 885_000), ("너무 걱정\t마세요", 880_000),
    ("언제 시간\t괜찮아요", 875_000), ("언제 시간\t되세요", 870_000),
    ("커피 한잔\t할까요", 875_000), ("밥 같이\t먹어요", 870_000),
    ("점심 같이\t먹을까요", 865_000), ("잘 부탁\t드립니다", 910_000),
    ("다시 한번\t확인할게요", 865_000), ("다시 한번\t감사합니다", 860_000),
    ("확인 후\t연락드릴게요", 870_000), ("확인 후\t회신드리겠습니다", 865_000),
    ("빠른 확인\t부탁드립니다", 860_000), ("조금 있다가\t연락할게요", 865_000),
    ("조금 있다가\t봐요", 860_000), ("다음에 또\t만나요", 870_000),
];

const CURATED_EN_NGRAMS: &[(&str, u64)] = &[
    ("good\tmorning", 980_000), ("good\tnight", 970_000), ("good\tafternoon", 950_000),
    ("good\tevening", 945_000), ("good\tluck", 940_000), ("good\tidea", 935_000),
    ("how\tare", 980_000), ("how\tmuch", 955_000), ("how\tmany", 950_000),
    ("how\tabout", 945_000), ("how\tlong", 940_000), ("how\twas", 935_000),
    ("happy\tbirthday", 980_000), ("happy\tnew", 950_000), ("happy\tto", 940_000),
    ("i\tam", 985_000), ("i\thave", 975_000), ("i\twill", 970_000),
    ("i\twould", 965_000), ("i\tdon't", 960_000), ("i\tthink", 955_000),
    ("i\tknow", 950_000), ("i\twant", 945_000), ("i\tneed", 940_000),
    ("i\tlove", 935_000), ("would\tlike", 975_000), ("would\tbe", 965_000),
    ("would\tyou", 960_000), ("thank\tyou", 980_000), ("thanks\ta", 950_000),
    ("see\tyou", 965_000), ("let\tme", 960_000), ("let's\tgo", 950_000),
    ("sounds\tgood", 955_000), ("no\tproblem", 950_000), ("of\tcourse", 945_000),
    ("on\tmy", 940_000), ("be\tright", 935_000), ("what\tare", 960_000),
    ("what\tdo", 955_000), ("where\tare", 950_000), ("when\tare", 940_000),
    // Conversational EN trigrams
    ("how are\tyou", 980_000), ("i would\tlike", 975_000), ("i am\tnot", 960_000),
    ("i am\tgoing", 955_000), ("i don't\tknow", 970_000), ("i don't\tthink", 960_000),
    ("thank you\tso", 965_000), ("you so\tmuch", 960_000), ("see you\tsoon", 955_000),
    ("see you\ttomorrow", 950_000), ("on my\tway", 960_000), ("let me\tknow", 965_000),
    ("happy new\tyear", 950_000), ("have a\tgood", 955_000), ("have a\tnice", 950_000),
    ("have a\tgreat", 945_000), ("what are\tyou", 955_000), ("are you\tdoing", 950_000),
    ("looking forward\tto", 945_000), ("as soon\tas", 940_000), ("talk to\tyou", 945_000),
    ("take\tcare", 955_000), ("as\tsoon", 955_000), ("make\tsure", 960_000),
    ("this\tmorning", 955_000), ("artificial\tintelligence", 940_000),
];

const CURATED_EN_MISSPELLINGS: &[(&str, &str, u64)] = &[
    ("tommorow", "tomorrow", 950_000),
    ("tomorow", "tomorrow", 940_000),
    ("definately", "definitely", 950_000),
    ("definatly", "definitely", 940_000),
    ("seperate", "separate", 950_000),
    ("calender", "calendar", 950_000),
    ("accomodate", "accommodate", 950_000),
    ("occured", "occurred", 950_000),
    ("recieve", "receive", 950_000),
    ("beleive", "believe", 940_000),
    ("wierd", "weird", 930_000),
    ("untill", "until", 940_000),
    ("becuase", "because", 940_000),
    ("thier", "their", 940_000),
    ("freind", "friend", 935_000),
    ("goverment", "government", 930_000),
    ("enviroment", "environment", 925_000),
    ("neccessary", "necessary", 940_000),
    ("recomend", "recommend", 935_000),
    ("restaraunt", "restaurant", 935_000),
    ("teh", "the", 950_000),
    ("garentee", "guarantee", 940_000),
    ("guarentee", "guarantee", 940_000),
    ("garantee", "guarantee", 935_000),
    ("dissapoint", "disappoint", 940_000),
    ("dissapointed", "disappointed", 940_000),
    ("dissapointing", "disappointing", 935_000),
    // Unambiguous everyday English contractions
    ("youre", "you're", 930_000),
    ("ive", "I've", 930_000),
    ("thats", "that's", 930_000),
    ("theres", "there's", 925_000),
    ("heres", "here's", 920_000),
    ("shes", "she's", 925_000),
    ("weve", "we've", 920_000),
    ("youve", "you've", 920_000),
    ("youll", "you'll", 920_000),
    ("theyve", "they've", 920_000),
    ("arent", "aren't", 925_000),
    ("itll", "it'll", 915_000),
    ("aint", "ain't", 915_000),
    ("yall", "y'all", 915_000),
    ("whats", "what's", 925_000),
];

const CURATED_KO_SPACING: &[(&str, u64)] = &[
    ("안녕", 250_000), ("하세", 240_000), ("세요", 240_000), ("감사", 230_000),
    ("합니", 220_000), ("니다", 220_000), ("먹고", 180_000), ("싶어", 180_000),
    ("오늘", 210_000), ("저녁", 190_000), ("다음", 200_000), ("이번", 195_000),
    ("너무", 210_000), ("좋아", 205_000), ("아요", 200_000), ("있어", 200_000),
    ("다음 주", 160_000), ("이번 주", 155_000), ("오늘 저", 140_000),
    ("고 싶", 150_000), ("먹고 싶", 145_000), ("너무 좋", 150_000),
    ("안녕 하", 120_000), ("할 수", 180_000), ("수 있", 175_000),
];

const CURATED_KO_HANJA: &[(&str, &str, u64)] = &[
    ("한국", "韓國", 990_000),
    ("시간", "時間", 985_000),
    ("대한민국", "大韓民國", 980_000),
    ("한자", "漢字", 975_000),
    ("한국어", "韓國語", 970_000),
    ("경제", "經濟", 960_000),
    ("사회", "社會", 955_000),
    ("문화", "文化", 950_000),
    ("정치", "政治", 945_000),
    ("교육", "敎育", 940_000),
    ("교육", "教育", 939_000),
    ("과학", "科學", 935_000),
    ("기술", "技術", 930_000),
    ("역사", "歷史", 925_000),
    ("세계", "世界", 920_000),
    ("국가", "國家", 915_000),
    ("자연", "自然", 965_000),
    ("환경", "環境", 950_000),
    ("건강", "健康", 950_000),
    ("병원", "病院", 945_000),
    ("학교", "學校", 955_000),
    ("회사", "會社", 955_000),
    ("가족", "家族", 955_000),
    ("친구", "親舊", 940_000),
    ("약속", "約束", 945_000),
    ("성공", "成功", 945_000),
    ("법률", "法律", 940_000),
];

#[cfg(test)]
mod tests {
    use super::*;
    use fst::automaton::Str;
    use fst::{Automaton, IntoStreamer, Streamer};

    #[test]
    fn test_fold_vi_to_ascii_diacritics_and_d() {
        assert_eq!(fold_vi_to_ascii("trường"), "truong");
        assert_eq!(fold_vi_to_ascii("trưởng"), "truong");
        assert_eq!(fold_vi_to_ascii("không"), "khong");
        assert_eq!(fold_vi_to_ascii("được"), "duoc");
        assert_eq!(fold_vi_to_ascii("việt nam"), "viet nam");
        assert_eq!(fold_vi_to_ascii("tiếng việt"), "tieng viet");
        assert_eq!(fold_vi_to_ascii("thuỷ"), "thuy");
        assert_eq!(fold_vi_to_ascii("thủy"), "thuy");
        assert_eq!(fold_vi_to_ascii("hoà"), "hoa");
        assert_eq!(fold_vi_to_ascii("sức khỏe"), "suc khoe");
        assert_eq!(fold_vi_to_ascii("anh"), "anh");
    }

    #[test]
    fn test_decompose_hangul_to_compat_jamo() {
        assert_eq!(decompose_hangul_to_compat_jamo("안녕"), "ㅇㅏㄴㄴㅕㅇ");
        assert_eq!(
            decompose_hangul_to_compat_jamo("안녕하세요"),
            "ㅇㅏㄴㄴㅕㅇㅎㅏㅅㅔㅇㅛ"
        );
        // Mid-syllable input '안ㄴ' -> 'ㅇㅏㄴㄴ' is a prefix of '안녕'
        let partial = decompose_hangul_to_compat_jamo("안ㄴ");
        assert_eq!(partial, "ㅇㅏㄴㄴ");
        assert!(decompose_hangul_to_compat_jamo("안녕").starts_with(&partial));
        assert!(decompose_hangul_to_compat_jamo("안녕하세요").starts_with(&partial));
        // Double batchim & compound vowel
        assert_eq!(decompose_hangul_to_compat_jamo("닭"), "ㄷㅏㄺ");
        assert_eq!(decompose_hangul_to_compat_jamo("괜"), "ㄱㅙㄴ");
    }

    #[test]
    fn test_vi_and_ko_word_validators() {
        assert!(is_valid_vi_word("trường"));
        assert!(is_valid_vi_word("được"));
        assert!(is_valid_vi_word("không"));
        assert!(!is_valid_vi_word(""));
        assert!(!is_valid_vi_word("7873u"));
        assert!(!is_valid_vi_word("chúa."));
        assert!(!is_valid_vi_word("ðu")); // Icelandic eth, not Vietnamese đ
        assert!(!is_valid_vi_word("cowboys")); // contains w
        assert!(!is_valid_vi_word("thă\u{0301}c")); // NFD combining mark rejected

        // Foreign noise filter for vi.fst / vi_folded.fst
        for bad in [
            "deepak",
            "omnicorp",
            "mcmillan",
            "hardscrabble",
            "sulley",
            "gotaland",
            "sherlock",
            "chandler",
        ] {
            assert!(
                is_non_vi_foreign_word(bad, false),
                "expected `{bad}` to be filtered as non-Vietnamese foreign noise"
            );
        }
        for good in ["không", "được", "trường", "nghiêng", "nguyễn", "chuyển", "anh"] {
            assert!(
                !is_non_vi_foreign_word(good, false),
                "genuine Vietnamese syllable `{good}` must not be filtered"
            );
        }
        assert!(!is_non_vi_foreign_word("protein", true));

        assert!(is_valid_ko_word("안녕하세요"));
        assert!(is_valid_ko_word("닭고기"));
        assert!(!is_valid_ko_word(""));
        assert!(!is_valid_ko_word("hello"));
        assert!(!is_valid_ko_word("안녕123"));
        assert!(!is_valid_ko_word("ㅇㅏㄴ")); // bare jamo rejected from ko.fst
    }

    #[test]
    fn test_vi_folded_fst_prefix_lookup() {
        let mut vi_map = BTreeMap::new();
        vi_map.insert("trường".to_string(), 410_000);
        vi_map.insert("trưởng".to_string(), 395_000);
        vi_map.insert("không".to_string(), 990_000);

        let folded = build_vi_folded_entries(&vi_map);
        let mut buf = Vec::new();
        {
            let mut builder = MapBuilder::new(&mut buf).unwrap();
            for (k, &v) in &folded {
                builder.insert(k.as_bytes(), v).unwrap();
            }
            builder.finish().unwrap();
        }

        let fst_map = Map::new(buf).unwrap();
        let aut = Str::new("truong\t").starts_with();
        let mut stream = fst_map.search(aut).into_stream();
        let mut hits = Vec::new();
        while let Some((k, v)) = stream.next() {
            let s = std::str::from_utf8(k).unwrap();
            let word = s.split('\t').nth(1).unwrap().to_string();
            hits.push((word, v));
        }
        assert_eq!(hits.len(), 2);
        assert!(hits.iter().any(|(w, _)| w == "trường"));
        assert!(hits.iter().any(|(w, _)| w == "trưởng"));

        let aut_khong = Str::new("khong\t").starts_with();
        let mut stream_k = fst_map.search(aut_khong).into_stream();
        let mut khong_hits = Vec::new();
        while let Some((k, _)) = stream_k.next() {
            let s = std::str::from_utf8(k).unwrap();
            khong_hits.push(s.split('\t').nth(1).unwrap().to_string());
        }
        assert!(khong_hits.contains(&"không".to_string()));
    }

    #[test]
    fn test_ko_jamo_fst_mid_syllable_lookup() {
        let mut ko_map = BTreeMap::new();
        ko_map.insert("안녕".to_string(), 980_000);
        ko_map.insert("안녕하세요".to_string(), 970_000);
        ko_map.insert("감사합니다".to_string(), 960_000);

        let jamo = build_ko_jamo_entries(&ko_map);
        let mut buf = Vec::new();
        {
            let mut builder = MapBuilder::new(&mut buf).unwrap();
            for (k, &v) in &jamo {
                builder.insert(k.as_bytes(), v).unwrap();
            }
            builder.finish().unwrap();
        }

        let fst_map = Map::new(buf).unwrap();
        let query = decompose_hangul_to_compat_jamo("안ㄴ");
        let aut = Str::new(&query).starts_with();
        let mut stream = fst_map.search(aut).into_stream();
        let mut hits = Vec::new();
        while let Some((k, _)) = stream.next() {
            let s = std::str::from_utf8(k).unwrap();
            hits.push(s.split('\t').nth(1).unwrap().to_string());
        }
        assert!(hits.contains(&"안녕".to_string()));
        assert!(hits.contains(&"안녕하세요".to_string()));
        assert!(!hits.contains(&"감사합니다".to_string()));
    }

    #[test]
    fn test_vi_and_ko_ngrams_structure() {
        let ko_map: BTreeMap<String, u64> = CURATED_KO_WORDS
            .iter()
            .map(|&(w, f)| (w.to_string(), f))
            .collect();
        let ko_ngrams = build_ko_ngrams(Path::new("/nonexistent"), &ko_map, 90_000).unwrap();
        assert!(ko_ngrams.len() > 500, "expected rich KO n-grams, got {}", ko_ngrams.len());
        assert!(ko_ngrams.contains_key("안녕히\t가세요"));
        assert!(ko_ngrams.contains_key("좋은 하루\t되세요"));
        assert!(ko_ngrams.contains_key("지금 가고\t있어요"));
        assert!(ko_ngrams.contains_key("다음\t주"));
        assert!(ko_ngrams.contains_key("이번\t주"));
        assert!(ko_ngrams.contains_key("안녕\t하세요"));
        assert!(ko_ngrams.contains_key("오늘\t저녁"));
        assert!(ko_ngrams.contains_key("너무\t좋아요"));

        let vi_freqs = HashMap::new();
        let vi_ngrams =
            build_vi_ngrams(Path::new("/nonexistent"), Path::new("/nonexistent"), &vi_freqs, 115_000)
                .unwrap();
        assert!(vi_ngrams.contains_key("cảm\tơn"));
        assert!(vi_ngrams.contains_key("cảm ơn\tbạn"));
        assert!(vi_ngrams.contains_key("không có\tgì"));
        assert!(vi_ngrams.contains_key("đang làm\tgì"));
        assert!(vi_ngrams.contains_key("thời\tgian"));
        assert!(vi_ngrams.contains_key("bàn\tphím"));
        assert!(vi_ngrams.contains_key("không\tcó"));
        assert!(vi_ngrams.contains_key("bao\tnhiêu"));
        assert!(vi_ngrams.contains_key("đi\tlàm"));
    }

    #[test]
    fn test_en_ngrams_and_misspellings_builders() {
        let en_ng = build_en_ngrams(Path::new("/nonexistent"), 120_000).unwrap();
        assert!(en_ng.contains_key("good\tmorning"));
        assert!(en_ng.contains_key("how\tare"));
        assert!(en_ng.contains_key("happy\tbirthday"));
        assert!(en_ng.contains_key("i\tam"));
        assert!(en_ng.contains_key("would\tlike"));
        assert!(en_ng.contains_key("how are\tyou"));

        let en_ms = build_en_misspellings(Path::new("/nonexistent")).unwrap();
        assert!(en_ms.contains_key("tommorow\ttomorrow"));
        assert!(en_ms.contains_key("definately\tdefinitely"));
        assert!(en_ms.contains_key("seperate\tseparate"));
        assert!(en_ms.contains_key("calender\tcalendar"));
        assert!(en_ms.contains_key("accomodate\taccommodate"));
        assert!(en_ms.contains_key("occured\toccurred"));
        for contraction in [
            "youre\tyou're",
            "ive\tI've",
            "thats\tthat's",
            "theres\tthere's",
            "heres\there's",
            "shes\tshe's",
            "weve\twe've",
            "youve\tyou've",
            "youll\tyou'll",
            "theyve\tthey've",
            "arent\taren't",
            "itll\tit'll",
            "aint\tain't",
            "yall\ty'all",
            "whats\twhat's",
        ] {
            assert!(
                en_ms.contains_key(contraction),
                "missing curated English contraction: {contraction}"
            );
        }

        assert_eq!(damerau_levenshtein_ascii("tommorow", "tomorrow"), 2);
        assert_eq!(damerau_levenshtein_ascii("definately", "definitely"), 1);
    }

    #[test]
    fn test_ko_spacing_and_hanja_builders() {
        assert!(is_valid_ko_spacing_key("먹고"));
        assert!(is_valid_ko_spacing_key("다음 주"));
        assert!(is_valid_ko_spacing_key("고 싶"));
        assert!(!is_valid_ko_spacing_key("a b"));
        assert!(!is_valid_ko_spacing_key("a"));
        assert!(!is_valid_ko_spacing_key("다음 주 에"));

        let spacing = build_ko_spacing(Path::new("/nonexistent"), 42_000).unwrap();
        assert!(spacing.contains_key("먹고"));
        assert!(spacing.contains_key("다음 주"));

        assert!(is_valid_hanja("韓國"));
        assert!(is_valid_hanja("時間"));
        assert!(!is_valid_hanja("한국"));
        assert!(!is_valid_hanja(""));

        let hanja = build_ko_hanja(Path::new("/nonexistent"), 7_500).unwrap();
        assert!(hanja.contains_key("한국\t韓國"));
        assert!(hanja.contains_key("시간\t時間"));
    }

    #[test]
    fn test_generated_fst_assets_integrity() {
        let fst_dir = Path::new(env!("CARGO_MANIFEST_DIR")).join("../../app/src/main/assets/fst");
        let required = [
            "en.fst",
            "vi.fst",
            "vi_folded.fst",
            "ko.fst",
            "ko_jamo.fst",
            "en_ngrams.fst",
            "en_misspellings.fst",
            "vi_ngrams.fst",
            "ko_ngrams.fst",
            "ko_spacing.fst",
            "ko_hanja.fst",
        ];

        let mut total_bytes: u64 = 0;
        for name in required {
            let p = fst_dir.join(name);
            assert!(p.exists(), "missing generated FST asset: {}", p.display());
            let sz = fs::metadata(&p).unwrap().len();
            assert!(sz > 10_000, "{name} too small: {sz} bytes");
            total_bytes += sz;
        }
        assert!(
            total_bytes <= MAX_TOTAL_BYTES,
            "total FST size {total_bytes} exceeds 9.5 MB budget ({MAX_TOTAL_BYTES})"
        );

        let vi_bytes = fs::read(fst_dir.join("vi.fst")).unwrap();
        let vi_map = Map::new(vi_bytes).unwrap();
        assert!(
            (15_000..=45_000).contains(&vi_map.len()),
            "vi.fst entry count out of 15k-45k cleaned range: {}",
            vi_map.len()
        );
        assert!(vi_map.get("trường").is_some());
        assert!(vi_map.get("trưởng").is_some());
        assert!(vi_map.get("không").is_some());
        for noise in [
            "deepak",
            "omnicorp",
            "mcmillan",
            "hardscrabble",
            "sulley",
            "gotaland",
        ] {
            assert!(
                vi_map.get(noise).is_none(),
                "vi.fst must not contain foreign noise word `{noise}`"
            );
        }

        let vi_folded_bytes = fs::read(fst_dir.join("vi_folded.fst")).unwrap();
        let vi_folded_map = Map::new(vi_folded_bytes).unwrap();
        assert_eq!(vi_folded_map.len(), vi_map.len());
        for noise in [
            "deepak\tdeepak",
            "omnicorp\tomnicorp",
            "mcmillan\tmcmillan",
            "hardscrabble\thardscrabble",
            "sulley\tsulley",
            "gotaland\tgotaland",
        ] {
            assert!(
                vi_folded_map.get(noise).is_none(),
                "vi_folded.fst must not contain foreign noise `{noise}`"
            );
        }
        let mut stream = vi_folded_map
            .search(Str::new("truong\t").starts_with())
            .into_stream();
        let mut truong_hits = Vec::new();
        while let Some((k, _)) = stream.next() {
            let s = std::str::from_utf8(k).unwrap();
            truong_hits.push(s.split('\t').nth(1).unwrap().to_string());
        }
        assert!(truong_hits.contains(&"trường".to_string()));
        assert!(truong_hits.contains(&"trưởng".to_string()));

        // ko.fst & ko_jamo.fst + conversational compounds
        let ko_bytes = fs::read(fst_dir.join("ko.fst")).unwrap();
        let ko_map = Map::new(ko_bytes).unwrap();
        assert!(
            (35_000..=55_000).contains(&ko_map.len()),
            "ko.fst entry count out of 35k-50k range: {}",
            ko_map.len()
        );
        assert!(ko_map.get("안녕").is_some());
        assert!(ko_map.get("안녕하세요").is_some());
        for compound in ["먹고싶어", "자고싶어", "보고싶어", "가고싶어", "하고싶어"] {
            assert!(
                ko_map.get(compound).is_some(),
                "ko.fst missing conversational compound: {compound}"
            );
        }

        let ko_jamo_bytes = fs::read(fst_dir.join("ko_jamo.fst")).unwrap();
        let ko_jamo_map = Map::new(ko_jamo_bytes).unwrap();
        assert_eq!(ko_jamo_map.len(), ko_map.len());
        let partial = decompose_hangul_to_compat_jamo("안ㄴ");
        let mut ko_stream = ko_jamo_map
            .search(Str::new(&partial).starts_with())
            .into_stream();
        let mut ko_hits = Vec::new();
        while let Some((k, _)) = ko_stream.next() {
            let s = std::str::from_utf8(k).unwrap();
            ko_hits.push(s.split('\t').nth(1).unwrap().to_string());
        }
        assert!(ko_hits.contains(&"안녕".to_string()));
        assert!(ko_hits.contains(&"안녕하세요".to_string()));
        for compound in ["먹고싶어", "자고싶어", "보고싶어", "가고싶어", "하고싶어"] {
            let jamo_key = format!("{}\t{}", decompose_hangul_to_compat_jamo(compound), compound);
            assert!(
                ko_jamo_map.get(&jamo_key).is_some(),
                "ko_jamo.fst missing conversational compound: {compound}"
            );
        }

        // en_ngrams.fst >= 100k, >= 10k corpus trigrams, OPUS contractions, distinct top weights
        let en_ng_bytes = fs::read(fst_dir.join("en_ngrams.fst")).unwrap();
        let en_ng_map = Map::new(en_ng_bytes).unwrap();
        assert!(
            en_ng_map.len() >= 100_000,
            "en_ngrams.fst expected >= 100k entries, got {}",
            en_ng_map.len()
        );
        for key in [
            "good\tmorning",
            "how\tare",
            "happy\tbirthday",
            "i\tam",
            "would\tlike",
            "i'm\tnot",
            "don't\tknow",
            "can't\tbelieve",
            "what's\tgoing",
        ] {
            assert!(en_ng_map.get(key).is_some(), "en_ngrams.fst missing {key}");
        }
        let mut en_trigram_count = 0usize;
        let mut en_contraction_count = 0usize;
        let mut en_clamped_count = 0usize;
        let mut en_stream = en_ng_map.stream();
        while let Some((k, v)) = en_stream.next() {
            let s = std::str::from_utf8(k).unwrap();
            if let Some((ctx, _)) = s.split_once('\t') {
                if ctx.contains(' ') {
                    en_trigram_count += 1;
                }
            }
            if s.contains('\'') {
                en_contraction_count += 1;
            }
            if v == 600_000 {
                en_clamped_count += 1;
            }
        }
        assert!(
            en_trigram_count >= 10_000,
            "en_ngrams.fst expected >= 10,000 corpus trigrams, got {en_trigram_count}"
        );
        assert!(
            en_contraction_count >= 1_000,
            "en_ngrams.fst expected >= 1,000 OPUS contraction entries, got {en_contraction_count}"
        );
        assert!(
            en_clamped_count < 100,
            "en_ngrams.fst has too many clamped (600,000) weights: {en_clamped_count}"
        );
        // Verify top corpus bigrams retain distinct (non-clamped) weights
        let top_weights: Vec<u64> = ["of\tthe", "in\tthe", "to\tthe", "on\tthe", "for\tthe"]
            .iter()
            .map(|k| en_ng_map.get(k).unwrap_or_else(|| panic!("missing {k}")))
            .collect();
        let unique_weights: std::collections::HashSet<u64> = top_weights.iter().copied().collect();
        assert!(
            unique_weights.len() >= 4,
            "expected distinct weights for top EN bigrams, got {:?}",
            top_weights
        );

        // en_misspellings.fst >= 1,200 2-edit pairs
        let en_ms_bytes = fs::read(fst_dir.join("en_misspellings.fst")).unwrap();
        let en_ms_map = Map::new(en_ms_bytes).unwrap();
        let mut two_edit_count = 0usize;
        let mut ms_stream = en_ms_map.stream();
        while let Some((k, _)) = ms_stream.next() {
            let s = std::str::from_utf8(k).unwrap();
            if let Some((typo, corr)) = s.split_once('\t') {
                if damerau_levenshtein_ascii(typo, &corr.to_ascii_lowercase()) == 2 {
                    two_edit_count += 1;
                }
            }
        }
        assert!(
            two_edit_count >= 1_200,
            "en_misspellings.fst expected >= 1,200 2-edit pairs, got {two_edit_count}"
        );
        for key in [
            "tommorow\ttomorrow",
            "definately\tdefinitely",
            "seperate\tseparate",
            "calender\tcalendar",
            "accomodate\taccommodate",
            "occured\toccurred",
            "youre\tyou're",
            "ive\tI've",
            "thats\tthat's",
            "theres\tthere's",
            "heres\there's",
            "shes\tshe's",
            "weve\twe've",
            "youve\tyou've",
            "youll\tyou'll",
            "theyve\tthey've",
            "arent\taren't",
            "itll\tit'll",
            "aint\tain't",
            "yall\ty'all",
            "whats\twhat's",
        ] {
            assert!(
                en_ms_map.get(key).is_some(),
                "en_misspellings.fst missing {key}"
            );
        }

        // vi_ngrams.fst >= 100k
        let vi_ng_bytes = fs::read(fst_dir.join("vi_ngrams.fst")).unwrap();
        let vi_ng_map = Map::new(vi_ng_bytes).unwrap();
        assert!(
            vi_ng_map.len() >= 100_000,
            "vi_ngrams.fst expected >= 100k entries, got {}",
            vi_ng_map.len()
        );
        for key in [
            "thời\tgian",
            "bàn\tphím",
            "không\tcó",
            "bao\tnhiêu",
            "đi\tlàm",
            "cảm\tơn",
            "không có\tgì",
        ] {
            assert!(vi_ng_map.get(key).is_some(), "vi_ngrams.fst missing {key}");
        }

        // ko_ngrams.fst >= 80k
        let ko_ng_bytes = fs::read(fst_dir.join("ko_ngrams.fst")).unwrap();
        let ko_ng_map = Map::new(ko_ng_bytes).unwrap();
        assert!(
            ko_ng_map.len() >= 80_000,
            "ko_ngrams.fst expected >= 80k entries, got {}",
            ko_ng_map.len()
        );
        for key in [
            "다음\t주",
            "이번\t주",
            "안녕\t하세요",
            "오늘\t저녁",
            "너무\t좋아요",
            "안녕히\t가세요",
            "좋은 하루\t되세요",
        ] {
            assert!(ko_ng_map.get(key).is_some(), "ko_ngrams.fst missing {key}");
        }

        // ko_spacing.fst
        let ko_sp_bytes = fs::read(fst_dir.join("ko_spacing.fst")).unwrap();
        let ko_sp_map = Map::new(ko_sp_bytes).unwrap();
        assert!(
            ko_sp_map.len() >= 20_000,
            "ko_spacing.fst expected >= 20k cohesion entries, got {}",
            ko_sp_map.len()
        );
        assert!(ko_sp_map.get("먹고").is_some());
        assert!(ko_sp_map.get("다음 주").is_some());

        // ko_hanja.fst >= 4,000
        let ko_hj_bytes = fs::read(fst_dir.join("ko_hanja.fst")).unwrap();
        let ko_hj_map = Map::new(ko_hj_bytes).unwrap();
        assert!(
            ko_hj_map.len() >= 4_000,
            "ko_hanja.fst expected >= 4,000 entries, got {}",
            ko_hj_map.len()
        );
        assert!(ko_hj_map.get("한국\t韓國").is_some());
        assert!(ko_hj_map.get("시간\t時間").is_some());
    }
}
