use jboard_core::vi_telex::{ViTelexConfig, ViTelexEngine};

fn commit(input: &str) -> String {
    let mut e = ViTelexEngine::new();
    e.push_str(input);
    e.commit_word()
}

fn commit_cfg(input: &str, cfg: ViTelexConfig) -> String {
    let mut e = ViTelexEngine::with_config(cfg);
    e.push_str(input);
    e.commit_word()
}

#[test]
fn audit_telex_exhaustive_edge_cases() {
    let cases: &[(&str, &str, &str)] = &[
        // 1. Compound uo/uơ/ươ
        ("compound_uo", "dduwocj", "được"),
        ("compound_uo", "dduowcj", "được"),
        ("compound_uo", "duocwdj", "được"),
        ("compound_uo", "thuowng", "thương"),
        ("compound_uo", "thuwong", "thương"),
        ("compound_uo", "thuongw", "thương"),
        ("compound_uo", "nuowcs", "nước"),
        ("compound_uo", "nuwocs", "nước"),
        ("compound_uo", "nuocws", "nước"),
        ("compound_uo", "huowu", "hươu"),
        ("compound_uo", "huwou", "hươu"),
        ("compound_uo", "nguowif", "người"),
        ("compound_uo", "nguwowif", "người"),
        ("compound_uo", "nguoifw", "người"),
        ("compound_uo", "huow", "huơ"),
        ("compound_uo", "quow", "quơ"),
        ("compound_uo", "thuowr", "thuở"),
        ("compound_uo", "luwu", "lưu"),
        ("compound_uo", "cuwowif", "cười"),
        ("compound_uo", "muwowif", "mười"),
        // 2. gi / qu / oa / oe / uy (modern iOS tone)
        ("gi_qu", "giaf", "già"),
        ("gi_qu", "gias", "giá"),
        ("gi_qu", "gif", "gì"),
        ("gi_qu", "ginf", "gìn"),
        ("gi_qu", "giuwx", "giữ"),
        ("gi_qu", "giups", "giúp"),
        ("gi_qu", "giuowngf", "giường"),
        ("gi_qu", "quaf", "quà"),
        ("gi_qu", "quas", "quá"),
        ("gi_qu", "quyr", "quỷ"),
        ("gi_qu", "quys", "quý"),
        ("gi_qu", "quyeenr", "quyển"),
        ("gi_qu", "hoaf", "hoà"),
        ("gi_qu", "khoer", "khoẻ"),
        ("gi_qu", "thuyr", "thuỷ"),
        ("gi_qu", "hoanf", "hoàn"),
        ("gi_qu", "nguyeenx", "nguyễn"),
        // 3. Double-key escapes (undo mark / tone)
        ("escape", "aaa", "aa"),
        ("escape", "eee", "ee"),
        ("escape", "ooo", "oo"),
        ("escape", "ddd", "dd"),
        ("escape", "ww", "w"),
        ("escape", "www", "ww"),
        ("escape", "aww", "aw"),
        ("escape", "oww", "ow"),
        ("escape", "uww", "uw"),
        ("escape", "ass", "as"),
        ("escape", "aff", "af"),
        ("escape", "arr", "ar"),
        ("escape", "axx", "ax"),
        ("escape", "ajj", "aj"),
        // 4. 'z' tone removal & literal 'z'
        ("z_tone", "tooisz", "tôi"),
        ("z_tone", "dduwocjz", "đươc"),
        ("z_tone", "ddaxz", "đa"),
        ("z_tone", "zalo", "zalo"),
        ("z_tone", "zoom", "zoom"),
        ("z_tone", "zero", "zero"),
        // 5. ALL-CAPS & Title Case
        ("caps", "VIEETJ", "VIỆT"),
        ("caps", "DDUOWCJ", "ĐƯỢC"),
        ("caps", "NGUOWIF", "NGƯỜI"),
        ("caps", "THUOWNG", "THƯƠNG"),
        ("caps", "DDAU", "ĐAU"),
        ("caps", "DAUD", "ĐAU"),
        ("caps", "W", "Ư"),
        ("caps", "WW", "W"),
        ("caps", "Vieetj", "Việt"),
        ("caps", "Dduowcj", "Được"),
        // 6. Common English words in VI mode (en_passthrough)
        ("en_pass", "word", "word"),
        ("en_pass", "work", "work"),
        ("en_pass", "web", "web"),
        ("en_pass", "wifi", "wifi"),
        ("en_pass", "window", "window"),
        ("en_pass", "world", "world"),
        ("en_pass", "write", "write"),
        ("en_pass", "pass", "pass"),
        ("en_pass", "class", "class"),
        ("en_pass", "boss", "boss"),
        ("en_pass", "error", "error"),
        ("en_pass", "sorry", "sorry"),
        ("en_pass", "server", "server"),
        ("en_pass", "browser", "browser"),
        ("en_pass", "docker", "docker"),
        ("en_pass", "buffer", "buffer"),
        ("en_pass", "coffee", "coffee"),
        ("en_pass", "google", "google"),
        ("en_pass", "good", "good"),
        ("en_pass", "book", "book"),
        ("en_pass", "free", "free"),
        ("en_pass", "screen", "screen"),
        ("en_pass", "reddit", "reddit"),
        ("en_pass", "middle", "middle"),
        ("en_pass", "text", "text"),
        ("en_pass", "next", "next"),
        ("en_pass", "linux", "linux"),
        ("en_pass", "proxy", "proxy"),
        ("en_pass", "java", "java"),
        ("en_pass", "json", "json"),
        ("en_pass", "just", "just"),
        ("en_pass", "project", "project"),
        ("en_pass", "view", "view"),
        ("en_pass", "review", "review"),
        ("en_pass", "show", "show"),
        ("en_pass", "flow", "flow"),
        ("en_pass", "know", "know"),
        ("en_pass", "yes", "yes"),
        ("en_pass", "staff", "staff"),
        ("en_pass", "arrow", "arrow"),
        ("en_pass", "array", "array"),
        ("en_pass", "mirror", "mirror"),
        ("en_pass", "access", "access"),
        ("en_pass", "address", "address"),
        ("en_pass", "success", "success"),
        ("en_pass", "status", "status"),
        ("en_pass", "android", "android"),
        ("en_pass", "github", "github"),
    ];

    let mut failures = Vec::new();
    for &(cat, input, expected) in cases {
        let actual = commit(input);
        if actual != expected {
            failures.push(format!("[{cat}] '{input}': expected '{expected}', got '{actual}'"));
        }
    }

    // 7. Rebuild & inline edit audit (including ALL-CAPS & compound vowels)
    let rebuild_cases: &[(&str, &str, &str)] = &[
        ("dau", "d", "đau"),
        ("dau", "a", "dâu"),
        ("dau", "as", "dấu"),
        ("đau", "s", "đáu"),
        ("đau", "d", "daud"),
        ("sữa", "r", "sửa"),
        ("sữa", "z", "sưa"),
        ("được", "z", "đươc"),
        ("người", "s", "ngưới"),
        ("nước", "j", "nược"),
        ("tiếng", "f", "tiềng"),
        ("thuở", "s", "thuớ"),
        ("ĐƯỢC", "z", "ĐƯƠC"),
        ("DAU", "D", "ĐAU"),
        ("SỮA", "R", "SỬA"),
    ];
    for &(word, extra, expected) in rebuild_cases {
        let mut e = ViTelexEngine::new();
        let rebuilt = e.rebuild_from_text(word);
        if rebuilt.composed != word {
            failures.push(format!("[rebuild] '{word}': rebuilt as '{}'", rebuilt.composed));
            continue;
        }
        let after = e.push_str(extra);
        if after.composed != expected {
            failures.push(format!("[rebuild+edit] '{word}' + '{extra}': expected '{expected}', got '{}'", after.composed));
        }
    }

    // Also check classic tone style
    let classic = ViTelexConfig { modern_ios_tone: false, w_to_u: true, en_passthrough: true, ..Default::default() };
    for &(input, expected) in &[("hoaf", "hòa"), ("khoer", "khỏe"), ("thuyr", "thủy")] {
        let actual = commit_cfg(input, classic);
        if actual != expected {
            failures.push(format!("[classic] '{input}': expected '{expected}', got '{actual}'"));
        }
    }

    if !failures.is_empty() {
        eprintln!("=== TELEX AUDIT FAILURES ({}) ===", failures.len());
        for f in &failures {
            eprintln!("  {f}");
        }
    }
    assert!(failures.is_empty(), "{} Telex audit cases failed", failures.len());
}
