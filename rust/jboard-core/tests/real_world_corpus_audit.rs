use std::path::PathBuf;

use jboard_core::ko_hangul::KoHangulEngine;
use jboard_core::lexicon_fst::LexiconFst;
use jboard_core::vi_telex::ViTelexEngine;

fn assets_dir() -> PathBuf {
    PathBuf::from(env!("CARGO_MANIFEST_DIR"))
        .join("../../app/src/main/assets/fst")
}

fn load_fst(name: &str) -> LexiconFst {
    let bytes = std::fs::read(assets_dir().join(name))
        .unwrap_or_else(|e| panic!("failed to read {name}: {e}"));
    LexiconFst::from_bytes(bytes).unwrap_or_else(|e| panic!("failed to parse {name}: {e}"))
}

fn type_vi_with_en_fst(telex_sentence: &str, en_fst: &LexiconFst) -> String {
    let mut engine = ViTelexEngine::new();
    let mut out = String::new();
    for ch in telex_sentence.chars() {
        if ch.is_alphabetic() {
            engine.push_char_in_place(ch);
        } else {
            if !engine.is_empty() {
                out.push_str(&engine.commit_word_with_en_fst(Some(en_fst)));
            }
            out.push(ch);
        }
    }
    if !engine.is_empty() {
        out.push_str(&engine.commit_word_with_en_fst(Some(en_fst)));
    }
    out
}

fn type_ko_sentence(jamo_sentence: &str) -> String {
    let mut ko = KoHangulEngine::new();
    let mut out = String::new();
    for ch in jamo_sentence.chars() {
        if ('ㄱ'..='ㅣ').contains(&ch) {
            let res = ko.push_char(ch);
            out.push_str(&res.committed_delta);
        } else {
            let flushed = ko.flush();
            out.push_str(&flushed.flushed_tail);
            ko.reset();
            out.push(ch);
        }
    }
    let flushed = ko.flush();
    out.push_str(&flushed.flushed_tail);
    out
}

#[test]
fn real_world_corpus_vi_telex_en_escape_and_long_paragraphs() {
    let en_fst = load_fst("en.fst");

    // 1. Telex escape words (user intentionally doubles s/f/r/x/j to escape Vietnamese tone on English words)
    // plus foreign-onset English words (typed normally without needing double-s escape!).
    let escape_cases: &[(&str, &str)] = &[
        ("tesst", "test"),
        ("first", "first"),
        ("lasst", "last"),
        ("besst", "best"),
        ("resst", "rest"),
        ("lisst", "list"),
        ("posst", "post"),
        ("cosst", "cost"),
        ("fast", "fast"),
        ("hosst", "host"),
        ("mosst", "most"),
        ("musst", "must"),
        ("just", "just"),
        ("users", "users"),
        ("files", "files"),
        ("tasks", "tasks"),
    ];
    let mut failures = Vec::new();
    for &(raw, expected) in escape_cases {
        let actual = type_vi_with_en_fst(raw, &en_fst);
        if actual != expected {
            failures.push(format!("[escape] '{raw}': expected '{expected}', got '{actual}'"));
        }
    }

    // 2. Real English double-consonant words typed normally inside Vietnamese mode
    let en_double_cases: &[(&str, &str)] = &[
        ("pass", "pass"),
        ("boss", "boss"),
        ("class", "class"),
        ("less", "less"),
        ("miss", "miss"),
        ("press", "press"),
        ("stress", "stress"),
        ("access", "access"),
        ("address", "address"),
        ("success", "success"),
        ("error", "error"),
        ("sorry", "sorry"),
        ("mirror", "mirror"),
        ("borrow", "borrow"),
        ("carry", "carry"),
        ("berry", "berry"),
        ("array", "array"),
        ("arrow", "arrow"),
        ("buffer", "buffer"),
        ("coffee", "coffee"),
        ("staff", "staff"),
        ("offer", "offer"),
        ("diff", "diff"),
        ("suffix", "suffix"),
        ("prefix", "prefix"),
        ("zoom", "zoom"),
        ("zero", "zero"),
        ("zalo", "zalo"),
    ];
    for &(raw, expected) in en_double_cases {
        let actual = type_vi_with_en_fst(raw, &en_fst);
        if actual != expected {
            failures.push(format!("[en_double] '{raw}': expected '{expected}', got '{actual}'"));
        }
    }

    // 3. Long-form Vietnamese + tech mixed paragraphs
    let vi_paragraphs: &[(&str, &str)] = &[
        (
            "Tooi ddang tesst banf phims Jboard treen S20+, chayj pass heets rooif, khoong cos error hay buffer overflow gif ddaau!",
            "Tôi đang test bàn phím Jboard trên S20+, chạy pass hết rồi, không có error hay buffer overflow gì đâu!",
        ),
        (
            "Hoom nay truwowfng ddaij hocj toor chuwcs hooij thaor veef coong ngheej AI taij Haf Nooij, Ddaf Nawngx vaf Caanf Thow.",
            "Hôm nay trường đại học tổ chức hội thảo về công nghệ AI tại Hà Nội, Đà Nẵng và Cần Thơ.",
        ),
        (
            "Nguowif Vieetj Nam thuwowfng uoongs caf phee suwax ddas vaof buooir sangs truwowcs khi ddi lamf.",
            "Người Việt Nam thường uống cà phê sữa đá vào buổi sáng trước khi đi làm.",
        ),
        (
            "Quyeenr sachs nayf vieets raats chi tieets veef thuwowng maij ddieenj tuwr, giups ichs cho nhieeuf doanh nghieepj.",
            "Quyển sách này viết rất chi tiết về thương mại điện tử, giúp ích cho nhiều doanh nghiệp.",
        ),
        (
            "Em owi, toosi nay ddi awn buns char? Nhoows goij thuyr vaf khoer ddi cungf nhes, dduwfng queen!",
            "Em ơi, tối nay đi ăn bún chả? Nhớ gọi thuỷ và khoẻ đi cùng nhé, đừng quên!",
        ),
    ];
    for (idx, &(telex, expected)) in vi_paragraphs.iter().enumerate() {
        let actual = type_vi_with_en_fst(telex, &en_fst);
        if actual != expected {
            failures.push(format!("[vi_para#{idx}]\n  expected: {expected}\n  actual  : {actual}"));
        }
    }

    // 4. Korean 2-beolsik diverse real-world sentences (Dokkaebibul, double batchim, compound vowels, tense consonants)
    let ko_paragraphs: &[(&str, &str)] = &[
        (
            "ㅇㅏㄴㄴㅕㅇㅎㅏㅅㅔㅇㅛ? ㅇㅗㄴㅡㄹ ㅎㅚㅇㅢㄱㅏ ㅇㅓㅂㅅㅇㅓㅅㅓ ㅃㅏㄹㄹㅣ ㄲㅡㅌㄴㅏㅆㅇㅓㅇㅛ!",
            "안녕하세요? 오늘 회의가 없어서 빨리 끝났어요!",
        ),
        (
            "ㅊㅐㄱㅇㅡㄹ ㅇㅣㄹㄱㄱㅗ ㅇㅏㄴㅈㅇㅏㅅㅓ ㄸㅏㄸㅡㅅㅎㅏㄴ ㅋㅓㅍㅣㄹㅡㄹ ㅁㅏㅅㅕㅆㅇㅓㅇㅛ.",
            "책을 읽고 앉아서 따뜻한 커피를 마셨어요.",
        ),
        (
            "ㄱㅙㄴㅊㅏㄴㅎㅇㅏㅇㅛ, ㅎㅘㅇㅛㅇㅣㄹㅇㅔ ㄷㅏㅅㅣ ㅁㅏㄴㄴㅏㅅㅓ ㅇㅣㅇㅑㄱㅣㅎㅐㅇㅛ...",
            "괜찮아요, 화요일에 다시 만나서 이야기해요...",
        ),
    ];
    for (idx, &(jamo, expected)) in ko_paragraphs.iter().enumerate() {
        let actual = type_ko_sentence(jamo);
        if actual != expected {
            failures.push(format!("[ko_para#{idx}]\n  expected: {expected}\n  actual  : {actual}"));
        }
    }

    if !failures.is_empty() {
        eprintln!("=== REAL-WORLD CORPUS AUDIT FAILURES ({}) ===", failures.len());
        for f in &failures {
            eprintln!("  {f}");
        }
    }
    assert!(failures.is_empty(), "{} corpus cases failed", failures.len());
}
